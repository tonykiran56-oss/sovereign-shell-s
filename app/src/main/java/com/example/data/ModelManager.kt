package com.example.data

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.os.SystemClock
import android.provider.OpenableColumns
import com.example.model.ByteFormatter
import com.example.model.LocalModelInfo
import com.example.model.ModelSpec
import com.example.model.ModelTransferState
import com.example.model.ModelVerificationStatus
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

sealed interface TransferEvent {
  data class StateChanged(val state: ModelTransferState) : TransferEvent
  data class Completed(
    val info: LocalModelInfo,
    val matchedSpecId: String? = null,
  ) : TransferEvent
}

object Sha256Calculator {
  private const val BUFFER_SIZE = 1024 * 1024

  fun computeFileSha256(
    file: File,
    onProgress: (Float) -> Unit = {},
  ): String {
    val totalSize = file.length().coerceAtLeast(1L)
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(BUFFER_SIZE)
    var processed = 0L
    var lastEmitMs = 0L

    FileInputStream(file).use { input ->
      while (true) {
        val read = input.read(buffer)
        if (read <= 0) break
        digest.update(buffer, 0, read)
        processed += read
        val now = System.nanoTime() / 1_000_000L
        if (now - lastEmitMs >= 120L || processed >= totalSize) {
          onProgress((processed.toFloat() / totalSize.toFloat()).coerceIn(0f, 1f))
          lastEmitMs = now
        }
      }
    }
    return digest.digest().toHexStringLower()
  }

  fun computeBytesSha256(bytes: ByteArray): String {
    return MessageDigest.getInstance("SHA-256").digest(bytes).toHexStringLower()
  }

  private fun ByteArray.toHexStringLower(): String {
    val hexChars = CharArray(size * 2)
    val digits = "0123456789abcdef"
    for (i in indices) {
      val v = this[i].toInt() and 0xFF
      hexChars[i * 2] = digits[v ushr 4]
      hexChars[i * 2 + 1] = digits[v and 0x0F]
    }
    return String(hexChars)
  }
}

class ModelManager(
  private val context: Context,
  private val spec: ModelSpec = ModelSpec.GEMMA_4_E2B_IT,
) {
  private val modelsDir: File = File(context.filesDir, "models").apply { mkdirs() }
  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private val officialModelFile: File
    get() = File(modelsDir, spec.fileName)

  private val partialModelFile: File
    get() = File(modelsDir, "${spec.fileName}.part")

  fun getAvailableStorageBytes(): Long {
    return try {
      modelsDir.mkdirs()
      val stat = StatFs(modelsDir.absolutePath)
      stat.availableBytes
    } catch (_: Throwable) {
      0L
    }
  }

  private val keyActivePath: String
    get() = "model_${spec.id}_path"

  private val keyActiveSha256: String
    get() = "model_${spec.id}_sha256"

  private val keyActiveImported: String
    get() = "model_${spec.id}_imported"

  private fun readStoredPath(): String? {
    return prefs.getString(keyActivePath, null)
      ?: if (spec.id == ModelSpec.GEMMA_4_E2B_IT.id) prefs.getString(KEY_ACTIVE_PATH, null) else null
  }

  private fun readStoredSha(): String? {
    return prefs.getString(keyActiveSha256, null)
      ?: if (spec.id == ModelSpec.GEMMA_4_E2B_IT.id) prefs.getString(KEY_ACTIVE_SHA256, null) else null
  }

  private fun readStoredImported(): Boolean {
    return if (prefs.contains(keyActiveImported)) {
      prefs.getBoolean(keyActiveImported, false)
    } else if (spec.id == ModelSpec.GEMMA_4_E2B_IT.id) {
      prefs.getBoolean(KEY_ACTIVE_IMPORTED, false)
    } else {
      false
    }
  }

  fun inspectLocalModel(): LocalModelInfo {
    val storedPath = readStoredPath()
    val storedHash = readStoredSha()
    val storedImported = readStoredImported()

    if (!storedPath.isNullOrBlank()) {
      val activeFile = File(storedPath)
      if (activeFile.exists() && activeFile.isFile && activeFile.length() > 0L) {
        val matchesCatalog =
          activeFile.length() == spec.expectedSizeBytes &&
            storedHash.equals(spec.expectedSha256, ignoreCase = true)
        val status = when {
          matchesCatalog -> ModelVerificationStatus.VERIFIED
          !storedHash.isNullOrBlank() && storedImported ->
            ModelVerificationStatus.CUSTOM_HASH_COMPUTED
          !storedHash.isNullOrBlank() ->
            ModelVerificationStatus.HASH_MISMATCH
          else -> ModelVerificationStatus.CUSTOM_HASH_COMPUTED
        }
        return LocalModelInfo(
          fileName = activeFile.name,
          absolutePath = activeFile.absolutePath,
          sizeBytes = activeFile.length(),
          partialBytes = partialModelFile.takeIf { it.exists() }?.length() ?: 0L,
          sha256 = storedHash,
          verificationStatus = status,
          isImported = storedImported,
        )
      }
    }

    val target = officialModelFile
    if (target.exists() && target.isFile && target.length() > 0L) {
      val matchesCatalog =
        target.length() == spec.expectedSizeBytes &&
          storedHash.equals(spec.expectedSha256, ignoreCase = true)
      val status = if (matchesCatalog) {
        ModelVerificationStatus.VERIFIED
      } else {
        ModelVerificationStatus.CUSTOM_HASH_COMPUTED
      }
      return LocalModelInfo(
        fileName = target.name,
        absolutePath = target.absolutePath,
        sizeBytes = target.length(),
        partialBytes = 0L,
        sha256 = storedHash,
        verificationStatus = status,
        isImported = false,
      )
    }

    val partial = partialModelFile
    if (partial.exists() && partial.length() > 0L) {
      return LocalModelInfo(
        fileName = spec.fileName,
        absolutePath = null,
        sizeBytes = spec.expectedSizeBytes,
        partialBytes = partial.length(),
        sha256 = null,
        verificationStatus = ModelVerificationStatus.PARTIAL,
        isImported = false,
      )
    }

    return LocalModelInfo(
      fileName = spec.fileName,
      absolutePath = null,
      sizeBytes = spec.expectedSizeBytes,
      partialBytes = 0L,
      sha256 = null,
      verificationStatus = ModelVerificationStatus.MISSING,
      isImported = false,
    )
  }

  fun downloadModel(forceRestart: Boolean = false): Flow<TransferEvent> = flow {
    emit(TransferEvent.StateChanged(ModelTransferState.CheckingSpace))

    if (forceRestart && partialModelFile.exists()) {
      partialModelFile.delete()
    }

    var existingBytes = if (partialModelFile.exists()) partialModelFile.length() else 0L
    if (existingBytes > spec.expectedSizeBytes) {
      partialModelFile.delete()
      existingBytes = 0L
    }

    val neededBytes = (spec.expectedSizeBytes - existingBytes).coerceAtLeast(0L) + SPACE_MARGIN_BYTES
    val freeBytes = getAvailableStorageBytes()
    if (freeBytes < neededBytes) {
      emit(
        TransferEvent.StateChanged(
          ModelTransferState.Error(
            message = "Недостаточно свободного места: требуется ${ByteFormatter.formatBytes(neededBytes)}, доступно ${ByteFormatter.formatBytes(freeBytes)}.",
          ),
        ),
      )
      return@flow
    }

    var downloaded = existingBytes
    if (downloaded < spec.expectedSizeBytes) {
      var connection: HttpURLConnection? = null
      try {
        val openResult = openConnectionWithRedirects(
          urlString = spec.downloadUrl,
          rangeStart = downloaded,
        )
        connection = openResult.connection
        val code = openResult.responseCode

        if (code == HTTP_RANGE_NOT_SATISFIABLE) {
          if (downloaded == spec.expectedSizeBytes) {
            // Partial file already reached expected length; proceed to verification.
          } else {
            partialModelFile.delete()
            throw IOException("Сервер вернул HTTP 416. Частичный файл сброшен, повторите скачивание.")
          }
        } else if (code != HttpURLConnection.HTTP_PARTIAL && code != HttpURLConnection.HTTP_OK) {
          throw IOException("Ошибка HTTP $code при скачивании модели.")
        } else {
          val appendMode = (code == HttpURLConnection.HTTP_PARTIAL && downloaded > 0L)
          if (!appendMode) {
            downloaded = 0L
          }

          val contentLength = connection.contentLengthLong
          val totalBytes = if (contentLength > 0L) {
            if (appendMode) downloaded + contentLength else contentLength
          } else {
            spec.expectedSizeBytes
          }

          val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
          val startWallMs = SystemClock.elapsedRealtime()
          var sessionBytes = 0L
          var lastEmitMs = 0L

          emit(
            TransferEvent.StateChanged(
              ModelTransferState.Downloading(
                downloadedBytes = downloaded,
                totalBytes = totalBytes,
                bytesPerSecond = 0L,
              ),
            ),
          )

          connection.inputStream.use { input ->
            FileOutputStream(partialModelFile, appendMode).use { output ->
              while (true) {
                coroutineContext.ensureActive()
                val read = input.read(buffer)
                if (read <= 0) break
                output.write(buffer, 0, read)
                downloaded += read
                sessionBytes += read

                val now = SystemClock.elapsedRealtime()
                if (now - lastEmitMs >= PROGRESS_THROTTLE_MS || downloaded >= totalBytes) {
                  val elapsedSec = ((now - startWallMs).coerceAtLeast(1L)) / 1000.0
                  val speed = (sessionBytes / elapsedSec).toLong()
                  emit(
                    TransferEvent.StateChanged(
                      ModelTransferState.Downloading(
                        downloadedBytes = downloaded,
                        totalBytes = totalBytes,
                        bytesPerSecond = speed,
                      ),
                    ),
                  )
                  lastEmitMs = now
                }
              }
              output.fd.sync()
            }
          }
        }
      } catch (ce: CancellationException) {
        emit(
          TransferEvent.StateChanged(
            ModelTransferState.Paused(
              downloadedBytes = partialModelFile.takeIf { it.exists() }?.length() ?: downloaded,
              totalBytes = spec.expectedSizeBytes,
            ),
          ),
        )
        throw ce
      } catch (t: Throwable) {
        emit(
          TransferEvent.StateChanged(
            ModelTransferState.Error(
              message = t.message?.takeIf { it.isNotBlank() } ?: "Ошибка сети при скачивании.",
            ),
          ),
        )
        return@flow
      } finally {
        connection?.disconnect()
      }
    }

    // Verify SHA256 before promoting partial file to active model.
    emit(TransferEvent.StateChanged(ModelTransferState.Verifying(0f)))
    val actualHash = try {
      val totalToHash = partialModelFile.length().coerceAtLeast(1L)
      val digest = MessageDigest.getInstance("SHA-256")
      val hashBuffer = ByteArray(HASH_BUFFER_SIZE)
      var hashedBytes = 0L
      var lastHashEmitMs = 0L

      FileInputStream(partialModelFile).use { input ->
        while (true) {
          coroutineContext.ensureActive()
          val read = input.read(hashBuffer)
          if (read <= 0) break
          digest.update(hashBuffer, 0, read)
          hashedBytes += read
          val now = SystemClock.elapsedRealtime()
          if (now - lastHashEmitMs >= PROGRESS_THROTTLE_MS || hashedBytes >= totalToHash) {
            emit(
              TransferEvent.StateChanged(
                ModelTransferState.Verifying(
                  (hashedBytes.toFloat() / totalToHash.toFloat()).coerceIn(0f, 1f),
                ),
              ),
            )
            lastHashEmitMs = now
          }
        }
      }
      digest.digest().joinToString("") { "%02x".format(it) }
    } catch (ce: CancellationException) {
      emit(
        TransferEvent.StateChanged(
          ModelTransferState.Paused(
            downloadedBytes = partialModelFile.takeIf { it.exists() }?.length() ?: downloaded,
            totalBytes = spec.expectedSizeBytes,
          ),
        ),
      )
      throw ce
    } catch (t: Throwable) {
      emit(
        TransferEvent.StateChanged(
          ModelTransferState.Error(
            message = "Не удалось вычислить SHA256: ${t.message ?: t::class.java.simpleName}",
          ),
        ),
      )
      return@flow
    }

    val hasPinnedHash = spec.expectedSha256.isNotBlank()
    if (hasPinnedHash && !actualHash.equals(spec.expectedSha256, ignoreCase = true)) {
      partialModelFile.delete()
      emit(
        TransferEvent.StateChanged(
          ModelTransferState.Error(
            message = "Несовпадение SHA256!\nОжидался: ${spec.expectedSha256}\nПолучен: $actualHash\nФайл удалён.",
            isHashMismatch = true,
          ),
        ),
      )
      return@flow
    }

    val target = officialModelFile
    if (target.exists()) {
      target.delete()
    }
    if (!partialModelFile.renameTo(target)) {
      partialModelFile.copyTo(target, overwrite = true)
      partialModelFile.delete()
    }

    saveActiveModel(
      path = target.absolutePath,
      sha256 = actualHash,
      imported = !hasPinnedHash,
    )

    emit(TransferEvent.StateChanged(ModelTransferState.Verifying(1f)))
    emit(
      TransferEvent.Completed(
        LocalModelInfo(
          fileName = target.name,
          absolutePath = target.absolutePath,
          sizeBytes = target.length(),
          partialBytes = 0L,
          sha256 = actualHash,
          verificationStatus = if (hasPinnedHash) {
            ModelVerificationStatus.VERIFIED
          } else {
            ModelVerificationStatus.CUSTOM_HASH_COMPUTED
          },
          isImported = !hasPinnedHash,
        ),
      ),
    )
  }.flowOn(Dispatchers.IO)

  fun importModelFromUri(
    uri: Uri,
    catalogSpecs: List<ModelSpec> = listOf(spec),
    knownDisplayName: String? = null,
    knownSizeBytes: Long = -1L,
  ): Flow<TransferEvent> = flow {
    emit(TransferEvent.StateChanged(ModelTransferState.CheckingSpace))

    val metadata = queryUriMetadata(uri)
    val rawName = knownDisplayName?.takeIf { it.isNotBlank() } ?: metadata.first ?: spec.fileName
    val displayName = sanitizeFileName(rawName)
    val expectedSize = if (knownSizeBytes > 0L) knownSizeBytes else metadata.second

    val freeBytes = getAvailableStorageBytes()
    val neededBytes = if (expectedSize > 0L) expectedSize + SPACE_MARGIN_BYTES else SPACE_MARGIN_BYTES
    if (freeBytes > 0L && freeBytes < neededBytes) {
      emit(
        TransferEvent.StateChanged(
          ModelTransferState.Error(
            message = "Недостаточно места для импорта: нужно ${ByteFormatter.formatBytes(neededBytes)}, доступно ${ByteFormatter.formatBytes(freeBytes)}.",
          ),
        ),
      )
      return@flow
    }

    val tempFile = File(modelsDir, "$displayName.import.tmp")
    if (tempFile.exists()) tempFile.delete()

    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
    var copied = 0L
    var lastEmitMs = 0L

    try {
      val inputStream = context.contentResolver.openInputStream(uri)
        ?: throw IOException("Не удалось открыть выбранный файл.")

      emit(TransferEvent.StateChanged(ModelTransferState.Importing(0L, expectedSize)))

      inputStream.use { input ->
        FileOutputStream(tempFile).use { output ->
          while (true) {
            coroutineContext.ensureActive()
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
            digest.update(buffer, 0, read)
            copied += read

            val now = SystemClock.elapsedRealtime()
            if (now - lastEmitMs >= PROGRESS_THROTTLE_MS || (expectedSize > 0L && copied >= expectedSize)) {
              emit(TransferEvent.StateChanged(ModelTransferState.Importing(copied, expectedSize)))
              lastEmitMs = now
            }
          }
          output.fd.sync()
        }
      }

      if (copied <= 0L) {
        tempFile.delete()
        throw IOException("Выбранный файл пуст.")
      }

      val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
      val matchedSpec = matchCatalogSpec(
        sizeBytes = copied,
        sha256 = actualHash,
        catalog = catalogSpecs,
      )
      val targetFileName = matchedSpec?.fileName ?: displayName
      val target = File(modelsDir, targetFileName)
      if (target.exists() && target.absolutePath != tempFile.absolutePath) {
        target.delete()
      }
      if (!tempFile.renameTo(target)) {
        tempFile.copyTo(target, overwrite = true)
        tempFile.delete()
      }

      val saveSpecId = matchedSpec?.id ?: spec.id
      saveActiveModelForSpec(
        specId = saveSpecId,
        path = target.absolutePath,
        sha256 = actualHash,
        imported = true,
      )

      val status = if (matchedSpec != null) {
        ModelVerificationStatus.VERIFIED
      } else {
        ModelVerificationStatus.CUSTOM_HASH_COMPUTED
      }

      emit(
        TransferEvent.Completed(
          info = LocalModelInfo(
            fileName = target.name,
            absolutePath = target.absolutePath,
            sizeBytes = target.length(),
            partialBytes = 0L,
            sha256 = actualHash,
            verificationStatus = status,
            isImported = true,
          ),
          matchedSpecId = matchedSpec?.id,
        ),
      )
    } catch (ce: CancellationException) {
      tempFile.delete()
      throw ce
    } catch (t: Throwable) {
      tempFile.delete()
      emit(
        TransferEvent.StateChanged(
          ModelTransferState.Error(
            message = "Ошибка импорта: ${t.message ?: t::class.java.simpleName}",
          ),
        ),
      )
    }
  }.flowOn(Dispatchers.IO)

  fun deleteActiveModel() {
    val current = inspectLocalModel()
    current.absolutePath?.let { path ->
      File(path).takeIf { it.exists() }?.delete()
    }
    officialModelFile.takeIf { it.exists() }?.delete()
    val editor = prefs.edit()
      .remove(keyActivePath)
      .remove(keyActiveSha256)
      .remove(keyActiveImported)
    if (spec.id == ModelSpec.GEMMA_4_E2B_IT.id) {
      editor
        .remove(KEY_ACTIVE_PATH)
        .remove(KEY_ACTIVE_SHA256)
        .remove(KEY_ACTIVE_IMPORTED)
    }
    editor.apply()
  }

  fun deletePartialFile() {
    partialModelFile.takeIf { it.exists() }?.delete()
  }

  private fun saveActiveModel(path: String, sha256: String, imported: Boolean) {
    saveActiveModelForSpec(spec.id, path, sha256, imported)
  }

  private fun saveActiveModelForSpec(
    specId: String,
    path: String,
    sha256: String,
    imported: Boolean,
  ) {
    prefs.edit()
      .putString("model_${specId}_path", path)
      .putString("model_${specId}_sha256", sha256)
      .putBoolean("model_${specId}_imported", imported)
      .apply()
  }

  private fun queryUriMetadata(uri: Uri): Pair<String?, Long> {
    var name: String? = null
    var size = -1L
    try {
      context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
        null,
        null,
        null,
      )?.use { cursor ->
        if (cursor.moveToFirst()) {
          val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
          if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
          if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
        }
      }
    } catch (_: Throwable) {
      // Fallback to defaults if provider does not expose metadata columns.
    }
    return name to size
  }

  private fun sanitizeFileName(raw: String): String {
    val base = raw.substringAfterLast('/').substringAfterLast('\\')
      .replace(Regex("[^A-Za-z0-9._-]"), "_")
      .trim('_')
    return when {
      base.isBlank() -> spec.fileName
      base.endsWith(".litertlm", ignoreCase = true) -> base
      else -> "$base.litertlm"
    }
  }

  private data class ConnectionResult(
    val connection: HttpURLConnection,
    val responseCode: Int,
  )

  private fun openConnectionWithRedirects(
    urlString: String,
    rangeStart: Long,
    maxRedirects: Int = 10,
  ): ConnectionResult {
    var currentUrl = urlString
    var redirects = 0

    while (true) {
      val connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = CONNECT_TIMEOUT_MS
        readTimeout = READ_TIMEOUT_MS
        requestMethod = "GET"
        setRequestProperty("User-Agent", "SovereignShellS/1.0.0")
        if (rangeStart > 0L) {
          setRequestProperty("Range", "bytes=$rangeStart-")
        }
      }
      val code = connection.responseCode
      val isRedirect = code == HttpURLConnection.HTTP_MOVED_TEMP ||
        code == HttpURLConnection.HTTP_MOVED_PERM ||
        code == HttpURLConnection.HTTP_SEE_OTHER ||
        code == 307 || code == 308

      if (isRedirect) {
        val location = connection.getHeaderField("Location")
        connection.disconnect()
        if (location.isNullOrBlank() || redirects >= maxRedirects) {
          throw IOException("Слишком много перенаправлений (HTTP $code).")
        }
        currentUrl = URL(URL(currentUrl), location).toString()
        redirects++
      } else {
        return ConnectionResult(connection, code)
      }
    }
  }

  companion object {
    private const val PREFS_NAME = "sovereign_shell_s_model_prefs"
    private const val KEY_ACTIVE_PATH = "active_model_path"
    private const val KEY_ACTIVE_SHA256 = "active_model_sha256"
    private const val KEY_ACTIVE_IMPORTED = "active_model_imported"

    private const val DOWNLOAD_BUFFER_SIZE = 256 * 1024
    private const val HASH_BUFFER_SIZE = 1024 * 1024
    private const val PROGRESS_THROTTLE_MS = 150L
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 45_000
    private const val SPACE_MARGIN_BYTES = 64L * 1024L * 1024L
    private const val HTTP_RANGE_NOT_SATISFIABLE = 416

    fun matchCatalogSpec(
      sizeBytes: Long,
      sha256: String,
      catalog: List<ModelSpec>,
    ): ModelSpec? {
      return catalog.firstOrNull { candidate ->
        sizeBytes == candidate.expectedSizeBytes &&
          sha256.equals(candidate.expectedSha256, ignoreCase = true)
      }
    }
  }
}
