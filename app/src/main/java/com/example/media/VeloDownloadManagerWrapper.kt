package com.example.media

import android.Manifest
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.URLUtil
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.example.browser.DownloadTransferStatus
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class SystemDownloadEnqueued(
    val downloadId: Long,
    val fileName: String,
    val mimeType: String,
    val savedToPublicDownloads: Boolean
)

data class SystemDownloadStatus(
    val downloadId: Long,
    val title: String,
    val mimeType: String,
    val status: DownloadTransferStatus,
    val reasonMessage: String?,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val localUri: String?,
    val contentUri: Uri?
)

data class SharedStorageSaveResult(
    val savedToDownloads: Boolean,
    val savedToGallery: Boolean,
    val downloadsUri: Uri? = null,
    val galleryUri: Uri? = null
)

/**
 * Shared-External-Storage & Android DownloadManager manager for Velo Browser:
 * - Enqueues HTTP/HTTPS transfers via Android DownloadManager with active WebView cookies,
 *   Origin, Referer, and User-Agent forwarding.
 * - Tracks live multi-file transfer progress (bytes, total size, status, pause/error reasons)
 *   via DownloadManager.Query and supports canceling individual transfers.
 * - API 29+ (Android 10+): Uses scoped MediaStore APIs with ZERO broad storage permissions:
 *     * MediaStore.Downloads -> Downloads/Velo/ (every downloaded file)
 *     * MediaStore.Images.Media -> Pictures/Velo/ (downloaded images appear immediately in Gallery)
 *     * MediaStore.Video.Media -> Movies/Velo/ (downloaded videos appear immediately in Gallery)
 * - API <= 28 (Android 9 and below): Checks WRITE_EXTERNAL_STORAGE, saves into shared external
 *   Downloads/Velo, and invokes MediaScannerConnection / allowScanningByMediaScanner() so files
 *   appear immediately in both the system Downloads folder and the Gallery.
 */
class VeloDownloadManagerWrapper(private val context: Context) {

    private val downloadManager: DownloadManager? =
        context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager

    fun enqueueSystemDownload(
        url: String,
        suggestedFileName: String = "",
        contentDisposition: String = "",
        mimeType: String = "",
        referer: String? = null,
        userAgent: String? = null
    ): Result<SystemDownloadEnqueued> {
        val dm = downloadManager
            ?: return Result.failure(IllegalStateException("System DownloadManager unavailable on this device."))
        val cleanUrl = url.trim()
        val uri: Uri = try {
            cleanUrl.toUri()
        } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("Invalid download URL."))
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return Result.failure(IllegalArgumentException("DownloadManager supports HTTP/HTTPS links only."))
        }
        if (VideoDownloadEngine.isRestrictedVideoHost(cleanUrl)) {
            return Result.failure(
                IllegalStateException(
                    "YouTube restricts third-party video downloads. Use Velo Downloader for direct files, documents, images, and open web streams."
                )
            )
        }

        val resolvedMime = mimeType.ifBlank {
            VideoDownloadEngine.inferFormatAndMime(cleanUrl, "").second
        }
        val rawName = suggestedFileName.trim().ifBlank {
            try {
                URLUtil.guessFileName(cleanUrl, contentDisposition, resolvedMime)
            } catch (_: Exception) {
                "velo_download.bin"
            }
        }
        val safeFileName = sanitizeFileName(ensureExtension(rawName, cleanUrl, resolvedMime))
        val canWritePublic = hasSharedStorageWriteAccess(context)

        return try {
            val request = DownloadManager.Request(uri).apply {
                setTitle(safeFileName)
                setDescription("Downloading via Velo Browser")
                setMimeType(resolvedMime)
                // Show ongoing system transfer progress while Velo posts the interactive completion alert
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)

                val cookies = try {
                    val direct = CookieManager.getInstance().getCookie(cleanUrl)
                    if (!direct.isNullOrBlank()) direct else referer?.let { CookieManager.getInstance().getCookie(it) }
                } catch (_: Exception) {
                    null
                }
                if (!cookies.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookies)
                }
                val ua = userAgent?.takeIf { it.isNotBlank() }
                    ?: "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                addRequestHeader("User-Agent", ua)
                if (!referer.isNullOrBlank() && (referer.startsWith("http://") || referer.startsWith("https://"))) {
                    addRequestHeader("Referer", referer)
                    try {
                        val refUri = referer.toUri()
                        if (!refUri.scheme.isNullOrBlank() && !refUri.authority.isNullOrBlank()) {
                            addRequestHeader("Origin", "${refUri.scheme}://${refUri.authority}")
                        }
                    } catch (_: Exception) {
                    }
                }

                if (canWritePublic) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        @Suppress("DEPRECATION")
                        allowScanningByMediaScanner()
                        try {
                            @Suppress("DEPRECATION")
                            val pubDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                            File(pubDir, "Velo").mkdirs()
                            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Velo/$safeFileName")
                        } catch (_: Exception) {
                            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeFileName)
                        }
                    } else {
                        // On Android 10+, public DIRECTORY_DOWNLOADS root is always writable by DownloadManager
                        // without risking ERROR_FILE_ERROR on non-existent nested subdirectories.
                        setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeFileName)
                    }
                } else {
                    setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, safeFileName)
                }
            }

            val id = dm.enqueue(request)
            Result.success(
                SystemDownloadEnqueued(
                    downloadId = id,
                    fileName = safeFileName,
                    mimeType = resolvedMime,
                    savedToPublicDownloads = canWritePublic
                )
            )
        } catch (t: Throwable) {
            Result.failure(if (t is Exception) t else IllegalStateException(t.localizedMessage ?: "DownloadManager unavailable."))
        }
    }

    fun cancelSystemDownload(downloadId: Long): Boolean {
        val dm = downloadManager ?: return false
        return try {
            dm.remove(downloadId) > 0
        } catch (_: Throwable) {
            false
        }
    }

    fun getDownloadedContentUri(downloadId: Long): Uri? {
        val dm = downloadManager ?: return null
        return try {
            dm.getUriForDownloadedFile(downloadId)
        } catch (_: Throwable) {
            null
        }
    }

    fun queryDownloadStatus(downloadId: Long): SystemDownloadStatus? =
        queryDownloadStatuses(listOf(downloadId))[downloadId]

    fun queryDownloadStatuses(downloadIds: Collection<Long>): Map<Long, SystemDownloadStatus> {
        val dm = downloadManager ?: return emptyMap()
        if (downloadIds.isEmpty()) return emptyMap()
        val idArray = downloadIds.distinct().toLongArray()
        val query = DownloadManager.Query().setFilterById(*idArray)
        val results = LinkedHashMap<Long, SystemDownloadStatus>()
        return try {
            dm.query(query)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DownloadManager.COLUMN_ID)
                val titleIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val mimeIdx = cursor.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)
                val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val reasonIdx = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)
                val dlIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val uriIdx = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)

                while (cursor.moveToNext()) {
                    val id = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val rawStatus = if (statusIdx >= 0) cursor.getInt(statusIdx) else DownloadManager.STATUS_FAILED
                    val rawReason = if (reasonIdx >= 0) cursor.getInt(reasonIdx) else 0
                    val mappedStatus = mapDownloadManagerStatus(rawStatus)
                    val contentUri = if (mappedStatus == DownloadTransferStatus.SUCCESSFUL) {
                        getDownloadedContentUri(id)
                    } else {
                        null
                    }
                    results[id] = SystemDownloadStatus(
                        downloadId = id,
                        title = if (titleIdx >= 0) cursor.getString(titleIdx).orEmpty() else "",
                        mimeType = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else "",
                        status = mappedStatus,
                        reasonMessage = describeReason(rawStatus, rawReason),
                        bytesDownloaded = if (dlIdx >= 0) cursor.getLong(dlIdx).coerceAtLeast(0L) else 0L,
                        totalBytes = if (totalIdx >= 0) cursor.getLong(totalIdx) else -1L,
                        localUri = if (uriIdx >= 0) cursor.getString(uriIdx) else null,
                        contentUri = contentUri
                    )
                }
            }
            results
        } catch (_: Throwable) {
            results
        }
    }

    /**
     * When Android DownloadManager saves an image or video into Downloads/Velo on API 29+,
     * also mirrors it into MediaStore.Images.Media (Pictures/Velo/) or MediaStore.Video.Media (Movies/Velo/)
     * so it appears immediately in the system Gallery app as well as the Downloads folder.
     */
    fun mirrorContentUriToGalleryIfMedia(
        contentUri: Uri,
        displayName: String,
        mimeType: String
    ): Boolean {
        val lowerMime = mimeType.lowercase()
        val isImage = lowerMime.startsWith("image/") && !lowerMime.contains("svg")
        val isVideo = lowerMime.startsWith("video/")
        if (!isImage && !isVideo) return false

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // Pre-Q files saved via DownloadManager with allowScanningByMediaScanner() are already scanned
            return true
        }
        val safeName = sanitizeFileName(displayName)
        val collection = if (isImage) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val relPath = if (isImage) {
            "${Environment.DIRECTORY_PICTURES}/Velo/"
        } else {
            "${Environment.DIRECTORY_MOVIES}/Velo/"
        }
        return try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val destUri = resolver.insert(collection, values) ?: return false
            try {
                val inputStream = resolver.openInputStream(contentUri)
                val outStream = resolver.openOutputStream(destUri, "w") ?: resolver.openOutputStream(destUri)
                if (inputStream == null || outStream == null) {
                    inputStream?.close()
                    outStream?.close()
                    resolver.delete(destUri, null, null)
                    return false
                }
                inputStream.use { input ->
                    outStream.use { out ->
                        input.copyTo(out, bufferSize = 16 * 1024)
                        out.flush()
                    }
                }
                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(destUri, doneValues, null, null)
                true
            } catch (_: Exception) {
                try {
                    resolver.delete(destUri, null, null)
                } catch (_: Exception) {
                }
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Publishes a completed local file into Android's shared external storage:
     * - API 29+: Inserts into MediaStore.Downloads (Downloads/Velo/) for all files, AND for images/videos
     *   also inserts into MediaStore.Images.Media (Pictures/Velo/) or MediaStore.Video.Media (Movies/Velo/)
     *   so they immediately show up in both the system Downloads folder and the Gallery app.
     * - API <= 28: Writes directly into public Downloads/Velo (and notifies MediaScannerConnection so
     *   images & videos appear in the Gallery immediately) when WRITE_EXTERNAL_STORAGE is granted.
     */
    fun publishToSharedStorage(
        sourceFile: File,
        publicFileName: String,
        mimeType: String
    ): SharedStorageSaveResult {
        if (!sourceFile.exists() || !sourceFile.isFile) {
            return SharedStorageSaveResult(savedToDownloads = false, savedToGallery = false)
        }
        val safeName = sanitizeFileName(publicFileName)
        val resolvedMime = mimeType.ifBlank { "application/octet-stream" }
        val lowerMime = resolvedMime.lowercase()
        val isImage = lowerMime.startsWith("image/") && !lowerMime.contains("svg")
        val isVideo = lowerMime.startsWith("video/")
        val isAudio = lowerMime.startsWith("audio/")

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val downloadsUri = insertIntoMediaStore(
                sourceFile = sourceFile,
                collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                displayName = safeName,
                mimeType = resolvedMime,
                relativePath = "${Environment.DIRECTORY_DOWNLOADS}/Velo/"
            ) ?: insertIntoMediaStore(
                sourceFile = sourceFile,
                collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                displayName = safeName,
                mimeType = "application/octet-stream",
                relativePath = "${Environment.DIRECTORY_DOWNLOADS}/Velo/"
            ) ?: insertIntoMediaStore(
                sourceFile = sourceFile,
                collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                displayName = safeName,
                mimeType = "application/octet-stream",
                relativePath = "${Environment.DIRECTORY_DOWNLOADS}/"
            )

            val galleryUri = when {
                isImage -> insertIntoMediaStore(
                    sourceFile = sourceFile,
                    collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    displayName = safeName,
                    mimeType = resolvedMime,
                    relativePath = "${Environment.DIRECTORY_PICTURES}/Velo/"
                )
                isVideo -> insertIntoMediaStore(
                    sourceFile = sourceFile,
                    collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    displayName = safeName,
                    mimeType = resolvedMime,
                    relativePath = "${Environment.DIRECTORY_MOVIES}/Velo/"
                )
                isAudio -> insertIntoMediaStore(
                    sourceFile = sourceFile,
                    collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    displayName = safeName,
                    mimeType = resolvedMime,
                    relativePath = "${Environment.DIRECTORY_MUSIC}/Velo/"
                )
                else -> null
            }

            SharedStorageSaveResult(
                savedToDownloads = downloadsUri != null,
                savedToGallery = galleryUri != null,
                downloadsUri = downloadsUri,
                galleryUri = galleryUri
            )
        } else {
            if (!hasSharedStorageWriteAccess(context)) {
                return SharedStorageSaveResult(savedToDownloads = false, savedToGallery = false)
            }
            try {
                @Suppress("DEPRECATION")
                val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val veloDir = File(publicDownloads, "Velo").apply { mkdirs() }
                val destDir = if (veloDir.exists() && veloDir.canWrite()) veloDir else publicDownloads.apply { mkdirs() }
                val destFile = resolveUniqueFile(destDir, safeName)
                FileInputStream(sourceFile).use { input ->
                    FileOutputStream(destFile).use { out ->
                        input.copyTo(out, bufferSize = 16 * 1024)
                        out.flush()
                    }
                }
                val savedOk = destFile.exists() && destFile.length() > 0L
                if (savedOk) {
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(destFile.absolutePath),
                        arrayOf(resolvedMime),
                        null
                    )
                }
                SharedStorageSaveResult(
                    savedToDownloads = savedOk,
                    savedToGallery = savedOk && (isImage || isVideo),
                    downloadsUri = if (savedOk) Uri.fromFile(destFile) else null,
                    galleryUri = if (savedOk && (isImage || isVideo)) Uri.fromFile(destFile) else null
                )
            } catch (_: Exception) {
                SharedStorageSaveResult(savedToDownloads = false, savedToGallery = false)
            }
        }
    }

    /**
     * Deletes Velo's mirrored copies from shared Downloads/Velo, Pictures/Velo, and Movies/Velo
     * when a user hides a downloaded item inside the Secret Media Vault so it no longer appears
     * in either the system Downloads folder or the Gallery.
     */
    fun deleteSharedStorageCopies(displayTitle: String) {
        val safePrefix = displayTitle.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(60)
        if (safePrefix.isBlank()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val targets = listOf(
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "%${Environment.DIRECTORY_DOWNLOADS}%",
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "%${Environment.DIRECTORY_PICTURES}/Velo%",
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "%${Environment.DIRECTORY_MOVIES}/Velo%"
            )
            targets.forEach { (collection, relLike) ->
                try {
                    resolver.delete(
                        collection,
                        "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                        arrayOf("$safePrefix%", relLike)
                    )
                } catch (_: Exception) {
                }
            }
        } else if (hasSharedStorageWriteAccess(context)) {
            @Suppress("DEPRECATION")
            val dirs = listOf(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Velo"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Velo"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Velo")
            )
            dirs.forEach { dir ->
                try {
                    dir.listFiles()?.forEach { f ->
                        if (f.isFile && f.name.startsWith(safePrefix, ignoreCase = true)) {
                            f.delete()
                            MediaScannerConnection.scanFile(context, arrayOf(f.absolutePath), null, null)
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun mapDownloadManagerStatus(rawStatus: Int): DownloadTransferStatus = when (rawStatus) {
        DownloadManager.STATUS_PENDING -> DownloadTransferStatus.QUEUED
        DownloadManager.STATUS_RUNNING -> DownloadTransferStatus.RUNNING
        DownloadManager.STATUS_PAUSED -> DownloadTransferStatus.PAUSED
        DownloadManager.STATUS_SUCCESSFUL -> DownloadTransferStatus.SUCCESSFUL
        else -> DownloadTransferStatus.FAILED
    }

    private fun describeReason(rawStatus: Int, rawReason: Int): String? {
        return when (rawStatus) {
            DownloadManager.STATUS_PAUSED -> when (rawReason) {
                DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Waiting for network"
                DownloadManager.PAUSED_WAITING_TO_RETRY -> "Paused — retrying"
                DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Waiting for Wi-Fi"
                else -> "Transfer paused"
            }
            DownloadManager.STATUS_FAILED -> when (rawReason) {
                DownloadManager.ERROR_CANNOT_RESUME -> "Cannot resume transfer"
                DownloadManager.ERROR_DEVICE_NOT_FOUND -> "Storage unavailable"
                DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "File already exists"
                DownloadManager.ERROR_FILE_ERROR -> "Storage write error"
                DownloadManager.ERROR_HTTP_DATA_ERROR -> "Network data error"
                DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough storage space"
                DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "Too many redirects"
                DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "Server returned an error"
                in 400..599 -> "Server error (HTTP $rawReason)"
                else -> "Download failed"
            }
            DownloadManager.STATUS_PENDING -> "Queued in Android DownloadManager"
            else -> null
        }
    }

    private fun ensureExtension(rawName: String, url: String, mimeType: String): String {
        if (rawName.contains('.') && rawName.substringAfterLast('.').length in 1..6) {
            return rawName
        }
        val ext = VideoDownloadEngine.inferFormatAndMime(url, mimeType).third
        return if (ext.isNotBlank()) "$rawName.$ext" else rawName
    }

    private fun insertIntoMediaStore(
        sourceFile: File,
        collection: Uri,
        displayName: String,
        mimeType: String,
        relativePath: String
    ): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: return null
            try {
                val outStream = resolver.openOutputStream(uri, "w") ?: resolver.openOutputStream(uri)
                if (outStream == null) {
                    resolver.delete(uri, null, null)
                    return null
                }
                outStream.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, bufferSize = 16 * 1024)
                        out.flush()
                    }
                }
                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                uri
            } catch (_: Throwable) {
                try {
                    resolver.delete(uri, null, null)
                } catch (_: Throwable) {
                }
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveUniqueFile(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val base = fileName.substringBeforeLast('.', fileName)
        val ext = fileName.substringAfterLast('.', "")
        for (i in 1..999) {
            val name = if (ext.isNotBlank() && ext != fileName) "$base ($i).$ext" else "$base ($i)"
            candidate = File(dir, name)
            if (!candidate.exists()) return candidate
        }
        return File(dir, "${System.currentTimeMillis()}_$fileName")
    }

    private fun sanitizeFileName(raw: String): String {
        return raw
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .take(72)
            .ifBlank { "velo_download_${System.currentTimeMillis() % 100000}.bin" }
    }

    companion object {
        fun requiresLegacyStoragePermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return false
            return !hasSharedStorageWriteAccess(context)
        }

        fun hasSharedStorageWriteAccess(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun openSystemDownloadsFolder(context: Context): Result<Unit> {
            val isActivity = context is android.app.Activity
            val candidates = listOf(
                Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                    if (!isActivity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                Intent.createChooser(
                    Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    },
                    "Open Files"
                ).apply {
                    if (!isActivity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            var lastError: Throwable? = null
            for (intent in candidates) {
                try {
                    val resolvable = intent.resolveActivity(context.packageManager) != null
                    if (resolvable || intent.action == Intent.ACTION_CHOOSER) {
                        context.startActivity(intent)
                        return Result.success(Unit)
                    }
                } catch (t: Throwable) {
                    lastError = t
                }
            }
            return Result.failure(
                (lastError as? Exception)
                    ?: IllegalStateException("Use the Device Storage tab inside Velo to browse your phone's folders.")
            )
        }
    }
}
