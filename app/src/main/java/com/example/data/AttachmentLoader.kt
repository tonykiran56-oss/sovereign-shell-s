package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.PendingAttachment
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Zero-permission loader using only ContentResolver (Photo Picker & SAF OpenDocument).
 * Never writes attached files or images to disk, memory.db, or chat_history.db.
 */
object AttachmentLoader {
  const val MAX_TEXT_READ_BYTES: Int = 256 * 1024
  const val MAX_PHOTO_DIMENSION_PX: Int = 1024
  const val JPEG_QUALITY: Int = 85

  val ALLOWED_TEXT_EXTENSIONS: Set<String> = setOf(
    "txt", "md", "markdown", "json", "csv", "tsv",
    "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx",
    "xml", "html", "htm", "css", "scss", "yaml", "yml",
    "toml", "ini", "cfg", "conf", "log", "sh", "bash",
    "sql", "c", "cc", "cpp", "h", "hpp", "rs", "go",
    "rb", "php", "swift", "gradle", "properties",
  )

  private val REJECTED_MIME_PREFIXES = listOf("image/", "video/", "audio/")
  private val REJECTED_EXACT_MIMES = setOf(
    "application/pdf",
    "application/zip",
    "application/x-zip-compressed",
    "application/gzip",
    "application/x-tar",
    "application/x-rar-compressed",
    "application/x-7z-compressed",
    "application/vnd.android.package-archive",
    "application/octet-stream",
  )

  fun isAllowedTextFile(displayName: String, mimeType: String?): Boolean {
    val cleanMime = mimeType?.trim()?.lowercase()?.substringBefore(';').orEmpty()
    val ext = displayName.substringAfterLast('.', missingDelimiterValue = "").trim().lowercase()
    if (ext in ALLOWED_TEXT_EXTENSIONS) {
      return REJECTED_MIME_PREFIXES.none { cleanMime.startsWith(it) }
    }
    if (cleanMime.startsWith("text/")) return true
    if (cleanMime in setOf("application/json", "application/xml", "application/javascript")) return true
    if (REJECTED_MIME_PREFIXES.any { cleanMime.startsWith(it) }) return false
    if (cleanMime in REJECTED_EXACT_MIMES) return false
    return false
  }

  /**
   * Computes a safe character budget for an attached text file from the active model's
   * context window (`nCtx`). Reserves ~60% of the context for system prompt, history, and reply.
   */
  fun maxCharsForContext(nCtx: Int): Int {
    return (nCtx * 0.40 * 3.5).toInt().coerceIn(800, 12_000)
  }

  fun loadTextFile(
    context: Context,
    uri: Uri,
    maxChars: Int,
  ): Result<PendingAttachment.TextFile> = runCatching {
    val resolver = context.contentResolver
    val displayName = queryDisplayName(context, uri) ?: "document.txt"
    val mimeType = resolver.getType(uri)
    if (!isAllowedTextFile(displayName, mimeType)) {
      throw IllegalArgumentException(
        "Поддерживаются только текстовые файлы (txt, md, json, csv, код).",
      )
    }

    val rawBytes = resolver.openInputStream(uri)?.use { stream ->
      readBoundedBytes(stream, MAX_TEXT_READ_BYTES)
    } ?: throw IllegalStateException("Не удалось открыть файл.")

    val (bytes, hitByteCap) = rawBytes
    if (bytes.any { it == 0.toByte() }) {
      throw IllegalArgumentException("Файл содержит бинарные данные и не поддерживается.")
    }

    val decoded = String(bytes, StandardCharsets.UTF_8)
      .replace("\r\n", "\n")
      .replace('\r', '\n')
      .trimEnd('\u0000')

    if (decoded.isBlank()) {
      throw IllegalArgumentException("Выбранный файл пуст.")
    }

    val safeMaxChars = maxChars.coerceAtLeast(200)
    val truncated = hitByteCap || decoded.length > safeMaxChars
    val finalContent = if (decoded.length > safeMaxChars) {
      decoded.substring(0, safeMaxChars)
    } else {
      decoded
    }

    PendingAttachment.TextFile(
      displayName = displayName,
      content = finalContent,
      originalLength = decoded.length,
      truncated = truncated,
      maxChars = safeMaxChars,
    )
  }

  fun loadPhoto(
    context: Context,
    uri: Uri,
    maxDimensionPx: Int = MAX_PHOTO_DIMENSION_PX,
  ): Result<PendingAttachment.Photo> = runCatching {
    val resolver = context.contentResolver
    val displayName = queryDisplayName(context, uri) ?: "photo.jpg"

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { stream ->
      BitmapFactory.decodeStream(stream, null, bounds)
    } ?: throw IllegalStateException("Не удалось открыть изображение.")

    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
      throw IllegalArgumentException("Не удалось прочитать изображение.")
    }

    val sampleSize = computeInSampleSize(
      width = bounds.outWidth,
      height = bounds.outHeight,
      reqMaxDim = maxDimensionPx,
    )
    val decodeOptions = BitmapFactory.Options().apply {
      inSampleSize = sampleSize
      inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = resolver.openInputStream(uri)?.use { stream ->
      BitmapFactory.decodeStream(stream, null, decodeOptions)
    } ?: throw IllegalStateException("Не удалось декодировать изображение.")

    val scaled = scaleDownIfNeeded(decoded, maxDimensionPx)
    try {
      val output = ByteArrayOutputStream()
      if (!scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)) {
        throw IllegalStateException("Не удалось сжать изображение.")
      }
      val jpegBytes = output.toByteArray()
      PendingAttachment.Photo(
        displayName = displayName,
        jpegBytes = jpegBytes,
        width = scaled.width,
        height = scaled.height,
      )
    } finally {
      if (scaled !== decoded) {
        scaled.recycle()
      }
      decoded.recycle()
    }
  }

  internal fun computeInSampleSize(width: Int, height: Int, reqMaxDim: Int): Int {
    var sample = 1
    val maxSide = maxOf(width, height)
    while (maxSide / (sample * 2) >= reqMaxDim) {
      sample *= 2
    }
    return sample.coerceAtLeast(1)
  }

  private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
    val maxSide = maxOf(bitmap.width, bitmap.height)
    if (maxSide <= maxDim) return bitmap
    val ratio = maxDim.toFloat() / maxSide.toFloat()
    val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
    val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
  }

  private fun readBoundedBytes(stream: java.io.InputStream, maxBytes: Int): Pair<ByteArray, Boolean> {
    val buffer = ByteArray(4096)
    val out = ByteArrayOutputStream()
    var total = 0
    var hitCap = false
    while (true) {
      val remaining = maxBytes - total
      if (remaining <= 0) {
        val probe = stream.read()
        hitCap = probe != -1
        break
      }
      val read = stream.read(buffer, 0, minOf(buffer.size, remaining))
      if (read <= 0) break
      out.write(buffer, 0, read)
      total += read
    }
    return out.toByteArray() to hitCap
  }

  private fun queryDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
      context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null,
      )?.use { cursor ->
        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (index >= 0 && cursor.moveToFirst()) {
          cursor.getString(index)?.takeIf { it.isNotBlank() }
        } else {
          null
        }
      }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
  }
}
