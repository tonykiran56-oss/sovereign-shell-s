package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.model.FolderModelEntry
import com.example.model.LocalModelInfo
import com.example.model.ModelSpec
import java.io.File

/**
 * Raw document descriptor returned from a SAF document tree query.
 */
data class RawFolderDocument(
  val uriString: String,
  val displayName: String,
  val sizeBytes: Long,
  val mimeType: String,
)

/**
 * Read-only Storage Access Framework (`ACTION_OPEN_DOCUMENT_TREE`) scanner for `.litertlm` files.
 * Never requests `MANAGE_EXTERNAL_STORAGE` and never modifies or deletes source files.
 */
object ModelsFolderScanner {

  fun hasPersistedReadPermission(context: Context, treeUri: Uri): Boolean {
    return runCatching {
      context.contentResolver.persistedUriPermissions.any { perm ->
        perm.uri == treeUri && perm.isReadPermission
      }
    }.getOrDefault(false)
  }

  fun getFolderDisplayName(context: Context, treeUri: Uri): String {
    val queried = runCatching {
      val docId = DocumentsContract.getTreeDocumentId(treeUri)
      val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
      context.contentResolver.query(
        docUri,
        arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
        null,
        null,
        null,
      )?.use { cursor ->
        if (cursor.moveToFirst()) {
          val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
          if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
        } else {
          null
        }
      }
    }.getOrNull()

    return queried?.takeIf { it.isNotBlank() }
      ?: treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
      ?: "Выбранная папка"
  }

  fun scanFolder(
    context: Context,
    treeUri: Uri,
    installedModels: Collection<LocalModelInfo>,
    catalog: List<ModelSpec>,
  ): Result<List<FolderModelEntry>> = runCatching {
    val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
    val projection = arrayOf(
      DocumentsContract.Document.COLUMN_DOCUMENT_ID,
      DocumentsContract.Document.COLUMN_DISPLAY_NAME,
      DocumentsContract.Document.COLUMN_SIZE,
      DocumentsContract.Document.COLUMN_MIME_TYPE,
    )
    val rawDocs = mutableListOf<RawFolderDocument>()
    val cursor = context.contentResolver.query(childrenUri, projection, null, null, null)
      ?: throw IllegalStateException("Не удалось прочитать содержимое папки.")
    cursor.use { c ->
      val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
      val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
      val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
      val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

      while (c.moveToNext()) {
        val docId = if (idIdx >= 0 && !c.isNull(idIdx)) c.getString(idIdx) else continue
        val name = if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else continue
        val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else -1L
        val mime = if (mimeIdx >= 0 && !c.isNull(mimeIdx)) c.getString(mimeIdx) else ""
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        rawDocs += RawFolderDocument(
          uriString = docUri.toString(),
          displayName = name,
          sizeBytes = size,
          mimeType = mime,
        )
      }
    }

    val modelsDirFiles = File(context.filesDir, "models")
      .listFiles()
      ?.filter { it.isFile && it.length() > 0L && it.name.endsWith(".litertlm", ignoreCase = true) }
      ?.map { it.name to it.length() }
      .orEmpty()

    filterAndMarkFiles(
      rawDocs = rawDocs,
      installedModels = installedModels,
      installedDiskFiles = modelsDirFiles,
      catalog = catalog,
    )
  }

  /**
   * Pure filtering/sorting/status-marking logic for `.litertlm` files.
   */
  fun filterAndMarkFiles(
    rawDocs: List<RawFolderDocument>,
    installedModels: Collection<LocalModelInfo>,
    installedDiskFiles: List<Pair<String, Long>> = emptyList(),
    catalog: List<ModelSpec>,
  ): List<FolderModelEntry> {
    val activeInstalled = installedModels.filter { !it.absolutePath.isNullOrBlank() && it.sizeBytes > 0L }
    return rawDocs
      .filter { doc ->
        doc.mimeType != DocumentsContract.Document.MIME_TYPE_DIR &&
          doc.displayName.endsWith(".litertlm", ignoreCase = true)
      }
      .sortedBy { it.displayName.lowercase() }
      .map { doc ->
        val matchedCatalogByName = catalog.firstOrNull { spec ->
          spec.fileName.equals(doc.displayName, ignoreCase = true) &&
            (doc.sizeBytes <= 0L || doc.sizeBytes == spec.expectedSizeBytes)
        }
        val installedMatch = activeInstalled.any { local ->
          local.fileName.equals(doc.displayName, ignoreCase = true) &&
            (doc.sizeBytes <= 0L || local.sizeBytes == doc.sizeBytes)
        } || installedDiskFiles.any { (name, size) ->
          name.equals(doc.displayName, ignoreCase = true) &&
            (doc.sizeBytes <= 0L || size == doc.sizeBytes)
        } || (matchedCatalogByName != null && activeInstalled.any { local ->
          local.fileName.equals(matchedCatalogByName.fileName, ignoreCase = true) &&
            local.sizeBytes == matchedCatalogByName.expectedSizeBytes
        })

        FolderModelEntry(
          uriString = doc.uriString,
          displayName = doc.displayName,
          sizeBytes = doc.sizeBytes,
          isInstalled = installedMatch,
          matchedCatalogName = matchedCatalogByName?.displayName,
        )
      }
  }
}
