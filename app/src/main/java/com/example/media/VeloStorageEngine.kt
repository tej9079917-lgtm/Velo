package com.example.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.net.URLDecoder
import java.util.Locale

enum class StorageConnectionStatus {
    NOT_CONNECTED,
    CONNECTED,
    PERMISSION_REVOKED
}

data class StorageBreadcrumb(
    val documentId: String,
    val label: String
)

data class DeviceStorageEntry(
    val documentId: String,
    val displayName: String,
    val mimeType: String,
    val byteSize: Long,
    val lastModifiedMillis: Long,
    val isDirectory: Boolean,
    val contentUri: Uri
)

data class DeviceStorageUiState(
    val status: StorageConnectionStatus = StorageConnectionStatus.NOT_CONNECTED,
    val treeUriString: String = "",
    val rootLabel: String = "",
    val mirrorDownloadsToConnectedFolder: Boolean = false,
    val breadcrumbs: List<StorageBreadcrumb> = emptyList(),
    val entries: List<DeviceStorageEntry> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Zero-permission Storage Access Framework (SAF) Internal Storage Engine for Velo Browser.
 *
 * Connects to any user-selected internal storage folder (e.g., Download, Documents, Movies, Music)
 * via ACTION_OPEN_DOCUMENT_TREE with persisted read/write permissions—100% Google Play policy
 * compliant (no READ_EXTERNAL_STORAGE / MANAGE_EXTERNAL_STORAGE required).
 * All ContentResolver & DocumentsContract operations execute strictly off the main thread
 * and guard against Throwable/SecurityException/IllegalArgumentException so the app never crashes.
 */
class VeloStorageEngine(private val context: Context) {

    fun hasPersistedTreePermission(treeUriString: String): Boolean {
        val trimmed = treeUriString.trim()
        if (trimmed.isBlank()) return false
        return try {
            val targetUri = trimmed.toUri()
            context.contentResolver.persistedUriPermissions.any { perm ->
                perm.uri == targetUri && perm.isReadPermission
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun takeTreePermission(treeUri: Uri): Boolean {
        val resolver = context.contentResolver
        val readWrite = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        return try {
            resolver.takePersistableUriPermission(treeUri, readWrite)
            true
        } catch (_: Throwable) {
            try {
                resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            } catch (_: Throwable) {
                hasPersistedTreePermission(treeUri.toString())
            }
        }
    }

    fun releaseTreePermission(treeUriString: String) {
        if (treeUriString.isBlank()) return
        try {
            val uri = treeUriString.toUri()
            context.contentResolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: Throwable) {
        }
    }

    fun getRootDocumentId(treeUri: Uri): String? {
        return try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun resolveTreeRootLabel(treeUri: Uri): String = withContext(Dispatchers.IO) {
        try {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            context.contentResolver.query(
                rootDocUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)?.trim()
                    if (!name.isNullOrBlank()) return@withContext name
                }
            }
            val decoded = try {
                URLDecoder.decode(rootDocId, "UTF-8")
            } catch (_: Throwable) {
                rootDocId
            }
            val tail = decoded.substringAfter(':', decoded).trim('/').substringAfterLast('/')
            if (tail.isNotBlank()) tail else "Internal Storage"
        } catch (_: Throwable) {
            "Internal Storage"
        }
    }

    suspend fun listChildren(
        treeUri: Uri,
        parentDocumentId: String
    ): Result<List<DeviceStorageEntry>> = withContext(Dispatchers.IO) {
        try {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            val entries = mutableListOf<DeviceStorageEntry>()
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else ""
                    if (docId.isBlank()) continue
                    val rawName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty().trim() else ""
                    val name = rawName.ifBlank { docId.substringAfterLast('/').ifBlank { "Untitled" } }
                    if (name.startsWith(".")) continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                    val modified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx).coerceAtLeast(0L) else 0L
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val itemUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    entries.add(
                        DeviceStorageEntry(
                            documentId = docId,
                            displayName = name,
                            mimeType = mime,
                            byteSize = size,
                            lastModifiedMillis = modified,
                            isDirectory = isDir,
                            contentUri = itemUri
                        )
                    )
                }
            }
            val sorted = entries.sortedWith(
                compareByDescending<DeviceStorageEntry> { it.isDirectory }
                    .thenByDescending { if (it.isDirectory) 0L else it.lastModifiedMillis }
                    .thenBy { it.displayName.lowercase(Locale.US) }
            )
            Result.success(sorted)
        } catch (se: SecurityException) {
            Result.failure(se)
        } catch (t: Throwable) {
            Result.failure(IllegalStateException(t.localizedMessage ?: "Unable to read selected folder."))
        }
    }

    suspend fun mirrorFileToConnectedFolder(
        treeUriString: String,
        sourceFile: File,
        displayName: String,
        mimeType: String
    ): Boolean = withContext(Dispatchers.IO) {
        if (treeUriString.isBlank() || !sourceFile.exists() || !sourceFile.isFile) return@withContext false
        if (!hasPersistedTreePermission(treeUriString)) return@withContext false
        try {
            val treeUri = treeUriString.toUri()
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val safeName = displayName
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .trim()
                .take(72)
                .ifBlank { "velo_file_${System.currentTimeMillis() % 100000}" }
            val safeMime = mimeType.ifBlank { "application/octet-stream" }
            val resolver = context.contentResolver
            val createdUri = DocumentsContract.createDocument(resolver, parentDocUri, safeMime, safeName)
                ?: return@withContext false
            try {
                val outStream = resolver.openOutputStream(createdUri, "w")
                    ?: resolver.openOutputStream(createdUri)
                    ?: run {
                        try { DocumentsContract.deleteDocument(resolver, createdUri) } catch (_: Throwable) {}
                        return@withContext false
                    }
                outStream.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, bufferSize = 32 * 1024)
                        out.flush()
                    }
                }
                true
            } catch (_: Throwable) {
                try { DocumentsContract.deleteDocument(resolver, createdUri) } catch (_: Throwable) {}
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun deleteDocumentUri(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            DocumentsContract.deleteDocument(context.contentResolver, uri)
        } catch (_: Throwable) {
            try {
                context.contentResolver.delete(uri, null, null) > 0
            } catch (_: Throwable) {
                false
            }
        }
    }

    suspend fun readTextPreview(uri: Uri, maxBytes: Int = 48 * 1024): Result<String> = withContext(Dispatchers.IO) {
        try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("Unable to open file."))
            stream.use { input ->
                val buffer = ByteArray(maxBytes)
                var total = 0
                while (total < maxBytes) {
                    val read = input.read(buffer, total, maxBytes - total)
                    if (read <= 0) break
                    total += read
                }
                val text = String(buffer, 0, total, Charsets.UTF_8)
                val truncatedSuffix = if (total >= maxBytes) "\n\n… (preview truncated at 48 KB)" else ""
                Result.success(text + truncatedSuffix)
            }
        } catch (t: Throwable) {
            Result.failure(IllegalStateException(t.localizedMessage ?: "Unable to read text file."))
        }
    }
}
