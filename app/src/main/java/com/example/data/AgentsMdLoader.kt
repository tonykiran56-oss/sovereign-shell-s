package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Pure truncation result for `AGENTS.md` content.
 */
data class AgentsTruncationResult(
    val text: String,
    val originalLength: Int,
    val truncated: Boolean,
)

/**
 * Result of reading `AGENTS.md` from a user-selected SAF directory (`ACTION_OPEN_DOCUMENT_TREE`).
 */
sealed class AgentsMdLoadResult {
    data object NotConfigured : AgentsMdLoadResult()

    data class Loaded(
        val content: String,
        val originalLength: Int,
        val truncated: Boolean,
        val folderName: String,
    ) : AgentsMdLoadResult()

    data class MissingFile(val folderName: String) : AgentsMdLoadResult()

    data class AccessError(val message: String) : AgentsMdLoadResult()
}

/**
 * Read-only SAF loader for `AGENTS.md` rules.
 * Never requests storage permissions and caps loaded rules at [MAX_AGENTS_CHARS] characters.
 */
object AgentsMdLoader {

    const val AGENTS_FILE_NAME = "AGENTS.md"
    const val MAX_AGENTS_CHARS = 4000
    private const val MAX_READ_BYTES = 256 * 1024 // Bounded read to prevent OOM on unexpected huge files

    fun truncateContent(
        raw: String,
        maxChars: Int = MAX_AGENTS_CHARS,
    ): AgentsTruncationResult {
        val normalized = raw.replace("\r\n", "\n").replace("\r", "\n").trim()
        val originalLength = normalized.length
        if (originalLength <= maxChars) {
            return AgentsTruncationResult(
                text = normalized,
                originalLength = originalLength,
                truncated = false,
            )
        }
        return AgentsTruncationResult(
            text = normalized.take(maxChars).trimEnd(),
            originalLength = originalLength,
            truncated = true,
        )
    }

    fun buildStatusMessage(result: AgentsMdLoadResult): String? = when (result) {
        AgentsMdLoadResult.NotConfigured -> null
        is AgentsMdLoadResult.Loaded -> if (result.truncated) {
            "AGENTS.md загружен, но обрезан до $MAX_AGENTS_CHARS симв. (было ${result.originalLength})."
        } else {
            "AGENTS.md загружен из «${result.folderName}» (${result.content.length} симв.)."
        }
        is AgentsMdLoadResult.MissingFile ->
            "В папке «${result.folderName}» не найден файл AGENTS.md."
        is AgentsMdLoadResult.AccessError -> result.message
    }

    /**
     * Composes the effective system prompt for Phone mode ONLY.
     * PC Agent mode must never call this helper.
     */
    fun composeSystemPrompt(
        baseSystemPrompt: String,
        agentsMdEnabled: Boolean,
        agentsMdContent: String,
    ): String {
        val base = baseSystemPrompt.trim()
        val agents = if (agentsMdEnabled) agentsMdContent.trim() else ""
        return when {
            base.isEmpty() && agents.isEmpty() -> ""
            agents.isEmpty() -> base
            base.isEmpty() -> "Правила из AGENTS.md:\n$agents"
            else -> "Правила из AGENTS.md:\n$agents\n\n$base"
        }
    }

    fun loadFromTreeUri(context: Context, treeUri: Uri): AgentsMdLoadResult {
        val folderName = runCatching {
            ModelsFolderScanner.getFolderDisplayName(context, treeUri)
        }.getOrDefault("Выбранная папка")

        return try {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )

            var matchedDocId: String? = null
            val cursor = context.contentResolver.query(childrenUri, projection, null, null, null)
                ?: return AgentsMdLoadResult.AccessError(
                    "Нет доступа к папке «$folderName». Выберите папку заново."
                )

            cursor.use { c ->
                val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

                while (c.moveToNext()) {
                    val docId = if (idIdx >= 0 && !c.isNull(idIdx)) c.getString(idIdx) else continue
                    val name = if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else continue
                    val mime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else ""
                    if (mime != DocumentsContract.Document.MIME_TYPE_DIR &&
                        name.equals(AGENTS_FILE_NAME, ignoreCase = true)
                    ) {
                        matchedDocId = docId
                        break
                    }
                }
            }

            val docId = matchedDocId ?: return AgentsMdLoadResult.MissingFile(folderName)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val input = context.contentResolver.openInputStream(docUri)
                ?: return AgentsMdLoadResult.AccessError(
                    "Не удалось открыть AGENTS.md в папке «$folderName». Проверьте доступ."
                )

            val rawText = input.use { stream ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                var totalRead = 0
                while (totalRead < MAX_READ_BYTES) {
                    val toRead = minOf(buffer.size, MAX_READ_BYTES - totalRead)
                    val read = stream.read(buffer, 0, toRead)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    totalRead += read
                }
                val hasMore = stream.read() != -1
                val decoded = String(out.toByteArray(), StandardCharsets.UTF_8)
                if (hasMore) "$decoded " else decoded
            }

            val truncatedResult = truncateContent(rawText, MAX_AGENTS_CHARS)
            if (truncatedResult.text.isEmpty()) {
                return AgentsMdLoadResult.AccessError(
                    "Файл AGENTS.md в папке «$folderName» пуст."
                )
            }

            AgentsMdLoadResult.Loaded(
                content = truncatedResult.text,
                originalLength = truncatedResult.originalLength,
                truncated = truncatedResult.truncated,
                folderName = folderName,
            )
        } catch (_: SecurityException) {
            AgentsMdLoadResult.AccessError(
                "Нет доступа к папке «$folderName». Выберите папку заново."
            )
        } catch (_: IllegalArgumentException) {
            AgentsMdLoadResult.AccessError(
                "Недействительный адрес папки AGENTS.md. Выберите папку заново."
            )
        } catch (t: Throwable) {
            val detail = t.message?.takeIf { it.isNotBlank() } ?: t::class.java.simpleName
            AgentsMdLoadResult.AccessError(
                "Не удалось прочитать AGENTS.md: $detail"
            )
        }
    }
}
