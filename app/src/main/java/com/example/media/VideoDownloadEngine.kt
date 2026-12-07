package com.example.media

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.example.browser.ImageDownloadFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

import com.example.browser.StreamQualityVariant
import java.util.concurrent.ConcurrentHashMap

data class StreamProbeResult(
    val fileName: String,
    val formatLabel: String,
    val mimeType: String,
    val qualityLabel: String,
    val byteSize: Long,
    val isAudio: Boolean,
    val hlsVariants: List<StreamQualityVariant> = emptyList()
)

data class DownloadedVideoResult(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val localPath: String,
    val mimeType: String,
    val formatLabel: String,
    val qualityLabel: String,
    val byteSize: Long,
    val savedToPublicDownloads: Boolean = false,
    val savedToGallery: Boolean = false
)

/**
 * Universal Streaming HTTP/HTTPS File & Video Downloader with:
 * - WebView Cookie (URL + Referer fallback), Origin, User-Agent, and Referer forwarding
 * - Full HLS (.m3u8) master highest-bandwidth variant selection, fMP4 (#EXT-X-MAP), and AES-128 key decryption
 * - Direct streaming for MP4, WebM, MKV, MOV, PDF, Images, Audio, ZIP, RAR, 7Z, APK, Office Docs & eBooks
 * - Inline Data URI & Blob Base64 download support
 * - Reliable mirroring to Android's public Downloads/Velo folder:
 *   * API 29+ via MediaStore.Downloads with automatic MIME/path fallback (zero permissions required)
 *   * API <= 28 via public Downloads/Velo + MediaScannerConnection when WRITE_EXTERNAL_STORAGE is granted
 * - Strict app-private path confinement
 */
class VideoDownloadEngine(private val context: Context) {

    private val downloadsDir: File by lazy { File(context.filesDir, "velo_downloads").apply { mkdirs() } }
    private val sharedStorageManager: VeloDownloadManagerWrapper by lazy { VeloDownloadManagerWrapper(context) }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .retryOnConnectionFailure(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val activeCallRef = AtomicReference<Call?>(null)
    private val activeCallsByTransfer = ConcurrentHashMap<String, Call>()
    private val probeCache = ConcurrentHashMap<String, StreamProbeResult>(64)

    fun cancelActiveDownload(transferId: String? = null) {
        if (!transferId.isNullOrBlank()) {
            activeCallsByTransfer.remove(transferId)?.cancel()
        } else {
            activeCallRef.getAndSet(null)?.cancel()
            activeCallsByTransfer.values.forEach { it.cancel() }
            activeCallsByTransfer.clear()
        }
    }

    /**
     * Proves a detected stream URL via lightweight HEAD (or Range: bytes=0-0 fallback)
     * and HLS master playlist inspection to return exact filename, quality, file size, and MIME type.
     */
    suspend fun probeStreamMetadata(
        rawUrl: String,
        referer: String? = null,
        userAgent: String? = null
    ): StreamProbeResult? = withContext(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
            !cleanUrl.startsWith("https://", ignoreCase = true)
        ) return@withContext null
        if (isRestrictedVideoHost(cleanUrl)) return@withContext null
        probeCache[cleanUrl]?.let { return@withContext it }

        val isHlsHint = cleanUrl.substringBefore('?').substringBefore('#').lowercase().endsWith(".m3u8")
        try {
            if (isHlsHint) {
                val text = fetchTextTransient(cleanUrl, referer, userAgent) ?: return@withContext null
                val variants = parseHlsMasterVariants(text, cleanUrl)
                val bestQuality = variants.firstOrNull()?.qualityLabel ?: "HLS Stream"
                val inferredName = deriveTitleFromUrl(cleanUrl) + ".mp4"
                val result = StreamProbeResult(
                    fileName = inferredName,
                    formatLabel = "HLS",
                    mimeType = "application/vnd.apple.mpegurl",
                    qualityLabel = bestQuality,
                    byteSize = -1L,
                    isAudio = false,
                    hlsVariants = variants
                )
                cacheProbeResult(cleanUrl, result)
                return@withContext result
            }

            // Try HEAD first
            val headReq = buildAuthenticatedRequest(cleanUrl, referer, userAgent)
                .newBuilder()
                .head()
                .build()
            var contentType = ""
            var contentLength = -1L
            var disposition = ""
            var finalUrl = cleanUrl
            var headOk = false

            try {
                httpClient.newCall(headReq).execute().use { resp ->
                    finalUrl = resp.request.url.toString()
                    if (resp.isSuccessful) {
                        headOk = true
                        contentType = resp.header("Content-Type").orEmpty().substringBefore(';').trim()
                        disposition = resp.header("Content-Disposition").orEmpty()
                        contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    }
                }
            } catch (_: Exception) {
            }

            // Fallback to Range: bytes=0-0 if HEAD was rejected or didn't expose Content-Length
            if (!headOk || contentLength <= 0L) {
                try {
                    val rangeReq = buildAuthenticatedRequest(cleanUrl, referer, userAgent)
                        .newBuilder()
                        .header("Range", "bytes=0-0")
                        .build()
                    httpClient.newCall(rangeReq).execute().use { resp ->
                        finalUrl = resp.request.url.toString()
                        if (resp.isSuccessful || resp.code == 206) {
                            val ct = resp.header("Content-Type").orEmpty().substringBefore(';').trim()
                            if (ct.isNotBlank()) contentType = ct
                            val disp = resp.header("Content-Disposition").orEmpty()
                            if (disp.isNotBlank()) disposition = disp
                            val cr = resp.header("Content-Range").orEmpty()
                            val rangeTotal = Regex("/(\\d+)$").find(cr)?.groupValues?.getOrNull(1)?.toLongOrNull()
                            val cl = resp.header("Content-Length")?.toLongOrNull()
                            contentLength = when {
                                rangeTotal != null && rangeTotal > 0L -> rangeTotal
                                resp.code == 200 && cl != null && cl > 0L -> cl
                                else -> contentLength
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }

            // If server actually returned an HLS playlist without .m3u8 extension
            if (contentType.lowercase().contains("mpegurl")) {
                val text = fetchTextTransient(finalUrl, referer, userAgent)
                val variants = if (text != null) parseHlsMasterVariants(text, finalUrl) else emptyList()
                return@withContext StreamProbeResult(
                    fileName = deriveTitleFromUrl(finalUrl) + ".mp4",
                    formatLabel = "HLS",
                    mimeType = "application/vnd.apple.mpegurl",
                    qualityLabel = variants.firstOrNull()?.qualityLabel ?: "HLS Stream",
                    byteSize = -1L,
                    isAudio = false,
                    hlsVariants = variants
                )
            }

            val dispName = extractFileNameFromDisposition(disposition)
            val guessed = dispName?.takeIf { it.isNotBlank() } ?: try {
                URLUtil.guessFileName(finalUrl, disposition, contentType)
            } catch (_: Exception) {
                ""
            }
            val (fmtLabel, mime, ext) = inferFormatAndMime(
                urlOrName = if (guessed.contains(".")) guessed else finalUrl,
                contentType = contentType
            )
            val isAudio = mime.startsWith("audio/", ignoreCase = true) ||
                fmtLabel in setOf("MP3", "M4A", "AAC", "OPUS", "WAV", "OGG", "FLAC", "AUDIO")
            val resolvedName = guessed.takeIf { it.isNotBlank() && !it.startsWith("downloadfile", ignoreCase = true) }
                ?: "${deriveTitleFromUrl(finalUrl)}.$ext"
            val urlLow = finalUrl.lowercase()
            val quality = when {
                isAudio -> fmtLabel
                urlLow.contains("2160") || urlLow.contains("4k") -> "4K"
                urlLow.contains("1440") || urlLow.contains("2k") -> "1440p"
                urlLow.contains("1080") -> "1080p"
                urlLow.contains("720") -> "720p"
                urlLow.contains("480") -> "480p"
                urlLow.contains("360") -> "360p"
                else -> if (fmtLabel in setOf("MP4", "WEBM", "MKV", "MOV", "M4V")) "HD" else fmtLabel
            }

            val probed = StreamProbeResult(
                fileName = resolvedName,
                formatLabel = fmtLabel,
                mimeType = mime,
                qualityLabel = quality,
                byteSize = contentLength,
                isAudio = isAudio
            )
            cacheProbeResult(cleanUrl, probed)
            probed
        } catch (_: Exception) {
            null
        }
    }

    private fun cacheProbeResult(url: String, result: StreamProbeResult) {
        if (probeCache.size >= 128) {
            probeCache.clear()
        }
        probeCache[url] = result
    }

    /**
     * Saves a captured video frame bitmap as a PNG snapshot in Downloads/Velo and Pictures/Velo (Gallery).
     */
    suspend fun saveFrameSnapshotBitmap(
        bitmap: Bitmap,
        baseTitle: String
    ): Result<DownloadedVideoResult> = withContext(Dispatchers.IO) {
        try {
            val id = "snap_${UUID.randomUUID().toString().take(8)}"
            val safeFile = createConfinedFile("$id.png")
            FileOutputStream(safeFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
            }
            val friendlyTitle = "${baseTitle.trim().ifBlank { "Velo_Video" }.take(40)}_Snapshot"
            val pubName = sanitizePublicFileName("$friendlyTitle.png")
            val sharedSave = sharedStorageManager.publishToSharedStorage(safeFile, pubName, "image/png")
            Result.success(
                DownloadedVideoResult(
                    id = id,
                    title = friendlyTitle,
                    sourceUrl = "velo://snapshot",
                    localPath = safeFile.canonicalPath,
                    mimeType = "image/png",
                    formatLabel = "PNG",
                    qualityLabel = "${bitmap.width}×${bitmap.height}",
                    byteSize = safeFile.length(),
                    savedToPublicDownloads = sharedSave.savedToDownloads,
                    savedToGallery = sharedSave.savedToGallery
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fetchTextTransient(url: String, referer: String?, userAgent: String?): String? {
        val req = buildAuthenticatedRequest(url, referer, userAgent)
        return try {
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseHlsMasterVariants(text: String, baseUrl: String): List<StreamQualityVariant> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val variants = mutableListOf<StreamQualityVariant>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val bw = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                val res = Regex("RESOLUTION=(\\d+x\\d+)").find(line)?.groupValues?.getOrNull(1).orEmpty()
                val height = res.substringAfter('x', "").toIntOrNull() ?: 0
                val label = when {
                    height >= 2160 -> "4K (${res})"
                    height >= 1440 -> "1440p"
                    height >= 1080 -> "1080p"
                    height >= 720 -> "720p"
                    height >= 480 -> "480p"
                    height > 0 -> "${height}p"
                    bw >= 3_500_000 -> "1080p"
                    bw >= 1_500_000 -> "720p"
                    bw > 0 -> "${bw / 1000} kbps"
                    else -> "HLS Stream"
                }
                var nextIdx = i + 1
                while (nextIdx < lines.size && lines[nextIdx].startsWith("#")) nextIdx++
                if (nextIdx < lines.size) {
                    variants.add(
                        StreamQualityVariant(
                            qualityLabel = label,
                            resolution = res,
                            bandwidthBps = bw,
                            url = resolveRelativeUrl(baseUrl, lines[nextIdx])
                        )
                    )
                }
                i = nextIdx + 1
            } else {
                i++
            }
        }
        return variants.distinctBy { it.url }.sortedByDescending { it.bandwidthBps }
    }

    suspend fun downloadVideo(
        rawUrl: String,
        title: String,
        qualityLabel: String,
        referer: String? = null,
        userAgent: String? = null,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<DownloadedVideoResult> = downloadAnyFile(
        rawUrl = rawUrl,
        suggestedTitle = title,
        qualityLabel = qualityLabel,
        contentDisposition = "",
        hintMimeType = "",
        referer = referer,
        userAgent = userAgent,
        onProgress = onProgress
    )

    suspend fun downloadAnyFile(
        rawUrl: String,
        suggestedTitle: String = "",
        qualityLabel: String = "File",
        contentDisposition: String = "",
        hintMimeType: String = "",
        referer: String? = null,
        userAgent: String? = null,
        transferId: String? = null,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<DownloadedVideoResult> = withContext(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim()
        val uri = try {
            cleanUrl.toUri()
        } catch (_: Exception) {
            return@withContext Result.failure(IllegalArgumentException("Invalid download URL."))
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return@withContext Result.failure(IllegalArgumentException("Only HTTP/HTTPS downloads are supported."))
        }
        if (isRestrictedVideoHost(cleanUrl)) {
            return@withContext Result.failure(
                IllegalStateException(
                    "YouTube restricts third-party video downloads. Use Velo Downloader for direct files, documents, images, and open web streams."
                )
            )
        }

        val id = "dl_${UUID.randomUUID().toString().take(10)}"
        val isHls = cleanUrl.substringBefore('?').substringBefore('#').lowercase().endsWith(".m3u8") ||
            hintMimeType.lowercase().contains("mpegurl")

        try {
            if (isHls) {
                downloadHlsStream(
                    id = id,
                    playlistUrl = cleanUrl,
                    title = suggestedTitle,
                    qualityLabel = qualityLabel,
                    referer = referer,
                    userAgent = userAgent,
                    transferId = transferId,
                    onProgress = onProgress
                )
            } else {
                downloadDirectStream(
                    id = id,
                    url = cleanUrl,
                    suggestedTitle = suggestedTitle,
                    qualityLabel = qualityLabel,
                    contentDisposition = contentDisposition,
                    hintMimeType = hintMimeType,
                    referer = referer,
                    userAgent = userAgent,
                    transferId = transferId,
                    onProgress = onProgress
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            if (!transferId.isNullOrBlank()) {
                activeCallsByTransfer.remove(transferId)
            }
            activeCallRef.set(null)
        }
    }

    suspend fun saveInlineBase64File(
        suggestedName: String,
        mimeType: String,
        base64Payload: String
    ): Result<DownloadedVideoResult> = withContext(Dispatchers.IO) {
        try {
            val cleanBase64 = base64Payload.substringAfter(",", base64Payload).trim()
            if (cleanBase64.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Empty inline file payload."))
            }
            val bytes = Base64.decode(cleanBase64, Base64.DEFAULT)
            if (bytes.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Decoded file is empty."))
            }
            if (bytes.size > MAX_INLINE_BYTES) {
                return@withContext Result.failure(IllegalStateException("Inline file exceeds 30 MB limit."))
            }
            val id = "dl_${UUID.randomUUID().toString().take(10)}"
            val (formatLabel, resolvedMime, ext) = inferFormatAndMime(suggestedName, mimeType)
            val safeFile = createConfinedFile("${id}.$ext")
            FileOutputStream(safeFile).use { out ->
                out.write(bytes)
                out.flush()
            }
            val displayTitle = suggestedName
                .substringBeforeLast('.')
                .trim()
                .ifBlank { "Velo_Download_${id.takeLast(4)}" }
            val publicFileName = sanitizePublicFileName("$displayTitle.$ext")
            val sharedSave = sharedStorageManager.publishToSharedStorage(safeFile, publicFileName, resolvedMime)

            Result.success(
                DownloadedVideoResult(
                    id = id,
                    title = displayTitle,
                    sourceUrl = "inline://download",
                    localPath = safeFile.canonicalPath,
                    mimeType = resolvedMime,
                    formatLabel = formatLabel,
                    qualityLabel = "Saved",
                    byteSize = bytes.size.toLong(),
                    savedToPublicDownloads = sharedSave.savedToDownloads,
                    savedToGallery = sharedSave.savedToGallery
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Downloads any webpage image (HTTP/HTTPS or inline data:image/) in FULL SIZE
     * and converts/exports it to the user's selected format (Original, PNG, JPEG, WEBP, or PDF).
     */
    suspend fun downloadImageInFormat(
        rawUrl: String,
        title: String,
        targetFormat: ImageDownloadFormat,
        referer: String? = null,
        userAgent: String? = null
    ): Result<DownloadedVideoResult> = withContext(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim()
        val id = "img_${UUID.randomUUID().toString().take(10)}"
        val friendlyTitle = title.trim().ifBlank { deriveTitleFromUrl(cleanUrl) }

        val rawBytes: ByteArray
        val sourceMime: String
        try {
            if (cleanUrl.startsWith("data:", ignoreCase = true)) {
                val header = cleanUrl.substringAfter("data:").substringBefore(",", "")
                sourceMime = header.substringBefore(";").ifBlank { "image/png" }
                val payload = cleanUrl.substringAfter(",", "")
                rawBytes = Base64.decode(payload, Base64.DEFAULT)
            } else {
                val req = buildAuthenticatedRequest(cleanUrl, referer, userAgent)
                val call = httpClient.newCall(req)
                activeCallRef.set(call)
                val fetched = call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(IllegalStateException("Image download failed (HTTP ${resp.code})."))
                    }
                    val ct = resp.header("Content-Type").orEmpty().substringBefore(';').trim()
                    val bytes = resp.body?.bytes()
                        ?: return@withContext Result.failure(IllegalStateException("Empty image response."))
                    if (bytes.size > MAX_INLINE_BYTES * 2) {
                        return@withContext Result.failure(IllegalStateException("Image exceeds 60 MB limit."))
                    }
                    bytes to ct
                }
                rawBytes = fetched.first
                sourceMime = fetched.second
            }
            if (rawBytes.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Downloaded image was empty."))
            }

            if (targetFormat == ImageDownloadFormat.ORIGINAL) {
                val (fmtLabel, resolvedMime, ext) = inferFormatAndMime(cleanUrl, sourceMime)
                val safeFile = createConfinedFile("$id.$ext")
                FileOutputStream(safeFile).use { out ->
                    out.write(rawBytes)
                    out.flush()
                }
                val pubName = sanitizePublicFileName("$friendlyTitle.$ext")
                val sharedSave = sharedStorageManager.publishToSharedStorage(safeFile, pubName, resolvedMime)
                return@withContext Result.success(
                    DownloadedVideoResult(
                        id = id,
                        title = friendlyTitle,
                        sourceUrl = cleanUrl,
                        localPath = safeFile.canonicalPath,
                        mimeType = resolvedMime,
                        formatLabel = fmtLabel,
                        qualityLabel = "Full Size",
                        byteSize = rawBytes.size.toLong(),
                        savedToPublicDownloads = sharedSave.savedToDownloads,
                        savedToGallery = sharedSave.savedToGallery
                    )
                )
            }

            // Decode full-size image (inScaled = false; sample only if > 4096px to prevent OOM)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return@withContext Result.failure(IllegalStateException("Unsupported image format for conversion."))
            }
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > 4096 || bounds.outHeight / sampleSize > 4096) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inScaled = false
            }
            val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
                ?: return@withContext Result.failure(IllegalStateException("Could not decode image."))

            val resolutionTag = "${bitmap.width}×${bitmap.height}"
            val safeFile = createConfinedFile("$id.${targetFormat.ext}")
            try {
                if (targetFormat == ImageDownloadFormat.PDF) {
                    val pdfDoc = PdfDocument()
                    try {
                        val pageW = bitmap.width.coerceIn(595, 2400)
                        val pageH = (bitmap.height.toFloat() * (pageW.toFloat() / bitmap.width.toFloat()))
                            .toInt()
                            .coerceIn(400, 3200)
                        val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, 1).create()
                        val page = pdfDoc.startPage(pageInfo)
                        page.canvas.drawColor(Color.WHITE)
                        page.canvas.drawBitmap(
                            bitmap,
                            null,
                            RectF(0f, 0f, pageW.toFloat(), pageH.toFloat()),
                            Paint(Paint.FILTER_BITMAP_FLAG)
                        )
                        pdfDoc.finishPage(page)
                        FileOutputStream(safeFile).use { out ->
                            pdfDoc.writeTo(out)
                            out.flush()
                        }
                    } finally {
                        pdfDoc.close()
                    }
                } else {
                    val compressFormat = when (targetFormat) {
                        ImageDownloadFormat.PNG -> Bitmap.CompressFormat.PNG
                        ImageDownloadFormat.JPEG -> Bitmap.CompressFormat.JPEG
                        ImageDownloadFormat.WEBP -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                Bitmap.CompressFormat.WEBP_LOSSLESS
                            } else {
                                @Suppress("DEPRECATION")
                                Bitmap.CompressFormat.WEBP
                            }
                        }
                        ImageDownloadFormat.ORIGINAL,
                        ImageDownloadFormat.PDF -> Bitmap.CompressFormat.PNG
                    }
                    FileOutputStream(safeFile).use { out ->
                        bitmap.compress(compressFormat, 100, out)
                        out.flush()
                    }
                }
            } finally {
                bitmap.recycle()
            }

            val pubName = sanitizePublicFileName("$friendlyTitle.${targetFormat.ext}")
            val sharedSave = sharedStorageManager.publishToSharedStorage(safeFile, pubName, targetFormat.mimeType)
            Result.success(
                DownloadedVideoResult(
                    id = id,
                    title = friendlyTitle,
                    sourceUrl = cleanUrl,
                    localPath = safeFile.canonicalPath,
                    mimeType = targetFormat.mimeType,
                    formatLabel = targetFormat.label,
                    qualityLabel = "Full $resolutionTag",
                    byteSize = safeFile.length(),
                    savedToPublicDownloads = sharedSave.savedToDownloads,
                    savedToGallery = sharedSave.savedToGallery
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            activeCallRef.set(null)
        }
    }

    private suspend fun downloadDirectStream(
        id: String,
        url: String,
        suggestedTitle: String,
        qualityLabel: String,
        contentDisposition: String,
        hintMimeType: String,
        referer: String?,
        userAgent: String?,
        transferId: String? = null,
        onProgress: (Long, Long) -> Unit
    ): Result<DownloadedVideoResult> {
        val request = buildAuthenticatedRequest(url, referer, userAgent)
        val call = httpClient.newCall(request)
        activeCallRef.set(call)
        if (!transferId.isNullOrBlank()) activeCallsByTransfer[transferId] = call

        var targetFile: File? = null
        return try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("Download failed (HTTP ${response.code})."))
                }
                val body = response.body ?: return Result.failure(IllegalStateException("Empty download response."))
                val respContentType = response.header("Content-Type").orEmpty().substringBefore(';').trim()
                val respDisposition = response.header("Content-Disposition").orEmpty().ifBlank { contentDisposition }
                val effectiveMime = respContentType.ifBlank { hintMimeType }

                // If server returned an HLS playlist even without .m3u8 in URL, redirect to HLS assembler
                if (effectiveMime.lowercase().contains("mpegurl")) {
                    val playlistBody = body.string()
                    return assembleHlsFromText(
                        id = id,
                        playlistUrl = response.request.url.toString(),
                        initialText = playlistBody,
                        title = suggestedTitle,
                        qualityLabel = qualityLabel,
                        referer = referer,
                        userAgent = userAgent,
                        transferId = transferId,
                        onProgress = onProgress
                    )
                }

                val dispName = extractFileNameFromDisposition(respDisposition)
                val guessedName = dispName?.takeIf { it.isNotBlank() } ?: try {
                    URLUtil.guessFileName(response.request.url.toString(), respDisposition, effectiveMime)
                } catch (_: Exception) {
                    ""
                }
                val (formatLabel, mimeType, ext) = inferFormatAndMime(
                    urlOrName = if (guessedName.contains(".")) guessedName else response.request.url.toString(),
                    contentType = effectiveMime
                )
                val totalBytes = body.contentLength()

                val safeFile = createConfinedFile("${id}.$ext")
                targetFile = safeFile

                var downloaded = 0L
                var lastEmit = 0L
                val buffer = ByteArray(64 * 1024)

                body.byteStream().use { input ->
                    BufferedOutputStream(FileOutputStream(safeFile), 64 * 1024).use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (downloaded > MAX_DOWNLOAD_BYTES) {
                                throw IllegalStateException("File exceeds 500 MB safety limit.")
                            }
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 120L) {
                                lastEmit = now
                                onProgress(downloaded, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }
                onProgress(downloaded, if (totalBytes > 0L) totalBytes else downloaded)

                if (downloaded == 0L) {
                    safeFile.delete()
                    return Result.failure(IllegalStateException("Downloaded file was empty."))
                }

                val friendlyTitle = suggestedTitle.trim().ifBlank {
                    guessedName.substringBeforeLast('.').trim().ifBlank { deriveTitleFromUrl(url) }
                }
                val publicFileName = sanitizePublicFileName("$friendlyTitle.$ext")
                val sharedSave = sharedStorageManager.publishToSharedStorage(safeFile, publicFileName, mimeType)

                Result.success(
                    DownloadedVideoResult(
                        id = id,
                        title = friendlyTitle,
                        sourceUrl = url,
                        localPath = safeFile.canonicalPath,
                        mimeType = mimeType,
                        formatLabel = formatLabel,
                        qualityLabel = qualityLabel.ifBlank { formatLabel },
                        byteSize = downloaded,
                        savedToPublicDownloads = sharedSave.savedToDownloads,
                        savedToGallery = sharedSave.savedToGallery
                    )
                )
            }
        } catch (e: Exception) {
            targetFile?.delete()
            Result.failure(e)
        }
    }

    private suspend fun downloadHlsStream(
        id: String,
        playlistUrl: String,
        title: String,
        qualityLabel: String,
        referer: String?,
        userAgent: String?,
        transferId: String? = null,
        onProgress: (Long, Long) -> Unit
    ): Result<DownloadedVideoResult> {
        val text = fetchText(playlistUrl, referer, userAgent)
            ?: return Result.failure(IllegalStateException("Could not load HLS playlist."))
        return assembleHlsFromText(id, playlistUrl, text, title, qualityLabel, referer, userAgent, transferId, onProgress)
    }

    private suspend fun assembleHlsFromText(
        id: String,
        playlistUrl: String,
        initialText: String,
        title: String,
        qualityLabel: String,
        referer: String?,
        userAgent: String?,
        transferId: String? = null,
        onProgress: (Long, Long) -> Unit
    ): Result<DownloadedVideoResult> {
        val lines = initialText.lines().map { it.trim() }.filter { it.isNotEmpty() }

        // Master playlist -> choose highest-bandwidth variant
        val mediaPlaylistUrl = if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
            val bestVariant = selectHighestBandwidthVariant(lines)
                ?: return Result.failure(IllegalStateException("No playable stream found in HLS master playlist."))
            resolveRelativeUrl(playlistUrl, bestVariant)
        } else {
            playlistUrl
        }

        val mediaText = if (mediaPlaylistUrl == playlistUrl) initialText else (
            fetchText(mediaPlaylistUrl, referer ?: playlistUrl, userAgent)
                ?: return Result.failure(IllegalStateException("Could not load HLS media playlist."))
            )

        val mediaLines = mediaText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var mediaSequence = 0L
        var mapInitUrl: String? = null
        var keyMethod = "NONE"
        var keyUri: String? = null
        var keyIvHex: String? = null

        val segmentUrls = mutableListOf<String>()
        for (line in mediaLines) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val uriAttr = extractQuotedAttr(line, "URI")
                    if (!uriAttr.isNullOrBlank()) {
                        mapInitUrl = resolveRelativeUrl(mediaPlaylistUrl, uriAttr)
                    }
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val attrs = line.substringAfter(':')
                    keyMethod = Regex("METHOD=([^,\\s]+)").find(attrs)?.groupValues?.getOrNull(1)?.uppercase() ?: "NONE"
                    val uriAttr = extractQuotedAttr(attrs, "URI")
                    if (!uriAttr.isNullOrBlank()) {
                        keyUri = resolveRelativeUrl(mediaPlaylistUrl, uriAttr)
                    }
                    keyIvHex = Regex("IV=0[xX]([0-9a-fA-F]+)").find(attrs)?.groupValues?.getOrNull(1)
                }
                !line.startsWith("#") -> {
                    segmentUrls.add(resolveRelativeUrl(mediaPlaylistUrl, line))
                    if (segmentUrls.size >= MAX_HLS_SEGMENTS) break
                }
            }
        }

        if (segmentUrls.isEmpty()) {
            return Result.failure(IllegalStateException("HLS playlist has no downloadable media segments."))
        }
        if (keyMethod != "NONE" && keyMethod != "AES-128") {
            return Result.failure(IllegalStateException("Stream uses DRM ($keyMethod) and cannot be downloaded."))
        }

        val aesKeyBytes: ByteArray? = if (keyMethod == "AES-128" && !keyUri.isNullOrBlank()) {
            fetchBytes(keyUri, referer ?: mediaPlaylistUrl, userAgent)
                ?.takeIf { it.size == 16 }
                ?: return Result.failure(IllegalStateException("Could not fetch HLS decryption key."))
        } else {
            null
        }

        val isFmp4 = mapInitUrl != null || segmentUrls.first().substringBefore('?').lowercase().endsWith(".m4s")
        val ext = if (isFmp4) "mp4" else "ts"
        val mimeType = if (isFmp4) "video/mp4" else "video/mp2t"
        val formatLabel = if (isFmp4) "HLS/MP4" else "HLS/TS"

        val safeFile = createConfinedFile("${id}.$ext")
        var totalDownloaded = 0L
        return try {
            BufferedOutputStream(FileOutputStream(safeFile), 64 * 1024).use { output ->
                // Write fMP4 init segment first when present
                if (mapInitUrl != null) {
                    val initBytes = fetchBytes(mapInitUrl, referer ?: mediaPlaylistUrl, userAgent)
                    if (initBytes != null && initBytes.isNotEmpty()) {
                        output.write(initBytes)
                        totalDownloaded += initBytes.size
                    }
                }

                // Download HLS segments in bounded parallel batches of 4 while writing strictly in order
                val batchSize = 4
                var completedSegments = 0
                var startIdx = 0
                while (startIdx < segmentUrls.size) {
                    currentCoroutineContext().ensureActive()
                    val endIdx = minOf(startIdx + batchSize, segmentUrls.size)
                    val batchResults = coroutineScope {
                        (startIdx until endIdx).map { segIndex ->
                            async(Dispatchers.IO) {
                                val segUrl = segmentUrls[segIndex]
                                val req = buildAuthenticatedRequest(segUrl, referer ?: mediaPlaylistUrl, userAgent)
                                val call = httpClient.newCall(req)
                                activeCallRef.set(call)
                                if (!transferId.isNullOrBlank()) activeCallsByTransfer[transferId] = call
                                val rawBytes = call.execute().use { resp ->
                                    if (resp.isSuccessful) resp.body?.bytes() else null
                                }
                                if (rawBytes != null && rawBytes.isNotEmpty()) {
                                    if (aesKeyBytes != null) {
                                        decryptAes128Segment(rawBytes, aesKeyBytes, keyIvHex, mediaSequence + segIndex)
                                    } else {
                                        rawBytes
                                    }
                                } else {
                                    null
                                }
                            }
                        }.awaitAll()
                    }

                    for (data in batchResults) {
                        if (data != null && data.isNotEmpty()) {
                            output.write(data)
                            totalDownloaded += data.size
                            if (totalDownloaded > MAX_DOWNLOAD_BYTES) {
                                throw IllegalStateException("HLS download reached 500 MB limit.")
                            }
                        }
                        completedSegments++
                    }
                    val estimatedTotal = if (completedSegments > 0) {
                        (totalDownloaded.toDouble() / completedSegments * segmentUrls.size).toLong()
                    } else -1L
                    onProgress(totalDownloaded, estimatedTotal)
                    startIdx = endIdx
                }
                output.flush()
            }

            if (totalDownloaded == 0L) {
                safeFile.delete()
                return Result.failure(IllegalStateException("HLS stream produced no playable bytes."))
            }

            val friendlyTitle = title.trim().ifBlank { deriveTitleFromUrl(playlistUrl) }
            val sharedSave = sharedStorageManager.publishToSharedStorage(
                sourceFile = safeFile,
                publicFileName = sanitizePublicFileName("$friendlyTitle.$ext"),
                mimeType = mimeType
            )

            Result.success(
                DownloadedVideoResult(
                    id = id,
                    title = friendlyTitle,
                    sourceUrl = playlistUrl,
                    localPath = safeFile.canonicalPath,
                    mimeType = mimeType,
                    formatLabel = formatLabel,
                    qualityLabel = qualityLabel.ifBlank { "Stream" },
                    byteSize = totalDownloaded,
                    savedToPublicDownloads = sharedSave.savedToDownloads,
                    savedToGallery = sharedSave.savedToGallery
                )
            )
        } catch (e: Exception) {
            safeFile.delete()
            Result.failure(e)
        }
    }

    private fun selectHighestBandwidthVariant(lines: List<String>): String? {
        var bestUrl: String? = null
        var bestBandwidth = -1L
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                val bw = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                var nextIdx = i + 1
                while (nextIdx < lines.size && lines[nextIdx].startsWith("#")) {
                    nextIdx++
                }
                if (nextIdx < lines.size) {
                    val candidate = lines[nextIdx]
                    if (bw >= bestBandwidth) {
                        bestBandwidth = bw
                        bestUrl = candidate
                    }
                }
                i = nextIdx + 1
            } else {
                i++
            }
        }
        return bestUrl ?: lines.firstOrNull { !it.startsWith("#") }
    }

    private fun extractQuotedAttr(line: String, key: String): String? {
        val match = Regex("""$key="([^"]+)"""").find(line)
        return match?.groupValues?.getOrNull(1)
    }

    private fun decryptAes128Segment(
        encrypted: ByteArray,
        key: ByteArray,
        ivHex: String?,
        sequenceNumber: Long
    ): ByteArray {
        val ivBytes = if (!ivHex.isNullOrBlank()) {
            val padded = ivHex.padStart(32, '0').takeLast(32)
            ByteArray(16) { idx -> padded.substring(idx * 2, idx * 2 + 2).toInt(16).toByte() }
        } else {
            ByteBuffer.allocate(16).putLong(0L).putLong(sequenceNumber).array()
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(ivBytes))
        return cipher.doFinal(encrypted)
    }

    private fun buildAuthenticatedRequest(url: String, referer: String?, userAgent: String?): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent?.takeIf { it.isNotBlank() } ?: USER_AGENT)
            .header("Accept", "*/*")
            .header("Accept-Language", "en-US,en;q=0.9")

        val cookies = try {
            val direct = CookieManager.getInstance().getCookie(url)
            if (!direct.isNullOrBlank()) {
                direct
            } else if (!referer.isNullOrBlank()) {
                CookieManager.getInstance().getCookie(referer)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
        if (!cookies.isNullOrBlank()) {
            builder.header("Cookie", cookies)
        }
        if (!referer.isNullOrBlank() && (referer.startsWith("http://") || referer.startsWith("https://"))) {
            builder.header("Referer", referer)
            try {
                val refUri = referer.toUri()
                val scheme = refUri.scheme
                val auth = refUri.authority
                if (!scheme.isNullOrBlank() && !auth.isNullOrBlank()) {
                    builder.header("Origin", "$scheme://$auth")
                }
            } catch (_: Exception) {
            }
        }
        return builder.build()
    }

    fun saveFileToPublicDownloads(sourceFile: File, publicFileName: String, mimeType: String): Boolean {
        val result = sharedStorageManager.publishToSharedStorage(sourceFile, publicFileName, mimeType)
        return result.savedToDownloads || result.savedToGallery
    }

    suspend fun importAndPublishLocalImage(
        sourceFile: File,
        title: String,
        formatLabel: String,
        mimeType: String,
        qualityLabel: String,
        sourceTag: String
    ): Result<DownloadedVideoResult> = withContext(Dispatchers.IO) {
        try {
            val ext = if (formatLabel.equals("JPG", ignoreCase = true) || mimeType.contains("jpeg")) "jpg" else "png"
            val id = "img_${UUID.randomUUID().toString().take(8)}"
            val safeFile = createConfinedFile("$id.$ext")
            FileInputStream(sourceFile).use { input ->
                BufferedOutputStream(FileOutputStream(safeFile), 64 * 1024).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                    output.flush()
                }
            }
            val cleanTitle = title.trim().ifBlank { "Velo_Image" }.take(60)
            val pubName = sanitizePublicFileName("$cleanTitle.$ext")
            val sharedSave = sharedStorageManager.publishToSharedStorage(safeFile, pubName, mimeType)
            Result.success(
                DownloadedVideoResult(
                    id = id,
                    title = cleanTitle,
                    sourceUrl = sourceTag,
                    localPath = safeFile.canonicalPath,
                    mimeType = mimeType,
                    formatLabel = formatLabel.uppercase(),
                    qualityLabel = qualityLabel,
                    byteSize = safeFile.length(),
                    savedToPublicDownloads = sharedSave.savedToDownloads,
                    savedToGallery = sharedSave.savedToGallery
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveImageBitmapToDownloadsAndGallery(
        bitmap: Bitmap,
        baseTitle: String,
        useJpeg: Boolean = false,
        sourceTag: String = "velo://capture"
    ): Result<DownloadedVideoResult> = withContext(Dispatchers.IO) {
        try {
            val ext = if (useJpeg) "jpg" else "png"
            val mime = if (useJpeg) "image/jpeg" else "image/png"
            val fmtLabel = if (useJpeg) "JPG" else "PNG"
            val id = "cap_${UUID.randomUUID().toString().take(8)}"
            val safeFile = createConfinedFile("$id.$ext")
            FileOutputStream(safeFile).use { out ->
                if (useJpeg) {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                } else {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                out.flush()
            }
            val friendlyTitle = baseTitle.trim().ifBlank { "Velo_Capture" }.take(56)
            val pubName = sanitizePublicFileName("$friendlyTitle.$ext")
            val sharedSave = sharedStorageManager.publishToSharedStorage(safeFile, pubName, mime)
            Result.success(
                DownloadedVideoResult(
                    id = id,
                    title = friendlyTitle,
                    sourceUrl = sourceTag,
                    localPath = safeFile.canonicalPath,
                    mimeType = mime,
                    formatLabel = fmtLabel,
                    qualityLabel = "${bitmap.width}×${bitmap.height}",
                    byteSize = safeFile.length(),
                    savedToPublicDownloads = sharedSave.savedToDownloads,
                    savedToGallery = sharedSave.savedToGallery
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveTextDocumentToDownloads(
        title: String,
        body: String
    ): Result<DownloadedVideoResult> = withContext(Dispatchers.IO) {
        try {
            val id = "txt_${UUID.randomUUID().toString().take(8)}"
            val safeFile = createConfinedFile("$id.txt")
            safeFile.writeText(body, Charsets.UTF_8)
            val friendlyTitle = title.trim().ifBlank { "Velo_Note" }.take(56)
            val pubName = sanitizePublicFileName("$friendlyTitle.txt")
            val sharedSave = sharedStorageManager.publishToSharedStorage(safeFile, pubName, "text/plain")
            Result.success(
                DownloadedVideoResult(
                    id = id,
                    title = friendlyTitle,
                    sourceUrl = "velo://notes",
                    localPath = safeFile.canonicalPath,
                    mimeType = "text/plain",
                    formatLabel = "TXT",
                    qualityLabel = "Text Note",
                    byteSize = safeFile.length(),
                    savedToPublicDownloads = sharedSave.savedToDownloads,
                    savedToGallery = false
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fetchText(url: String, referer: String?, userAgent: String?): String? {
        val req = buildAuthenticatedRequest(url, referer, userAgent)
        val call = httpClient.newCall(req)
        activeCallRef.set(call)
        return try {
            call.execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchBytes(url: String, referer: String?, userAgent: String?): ByteArray? {
        val req = buildAuthenticatedRequest(url, referer, userAgent)
        val call = httpClient.newCall(req)
        activeCallRef.set(call)
        return try {
            call.execute().use { resp ->
                if (resp.isSuccessful) resp.body?.bytes() else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveRelativeUrl(baseUrl: String, relative: String): String {
        if (relative.startsWith("http://", ignoreCase = true) || relative.startsWith("https://", ignoreCase = true)) {
            return relative
        }
        val baseUri = baseUrl.toUri()
        return if (relative.startsWith("/")) {
            "${baseUri.scheme}://${baseUri.authority}$relative"
        } else {
            val basePrefix = baseUrl.substringBefore('?').substringBeforeLast('/')
            "$basePrefix/$relative"
        }
    }

    fun deleteLocalFile(path: String): Boolean {
        return try {
            val file = File(path)
            val baseCanonical = downloadsDir.canonicalPath + File.separator
            if (file.canonicalPath.startsWith(baseCanonical) && file.exists()) {
                file.delete()
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Removes Velo's own mirrored copies from public Downloads/Velo, Pictures/Velo, and Movies/Velo
     * when a user hides a downloaded item inside the Secret Vault, so it no longer appears in Files or Gallery.
     */
    fun deletePublicDownloadsCopy(displayTitle: String) {
        sharedStorageManager.deleteSharedStorageCopies(displayTitle)
    }

    private fun createConfinedFile(fileName: String): File {
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val file = File(downloadsDir, safeName)
        val baseCanonical = downloadsDir.canonicalPath + File.separator
        require(file.canonicalPath.startsWith(baseCanonical)) { "Invalid download file path." }
        return file
    }

    private fun sanitizePublicFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(72)
        return cleaned.ifBlank { "velo_file_${System.currentTimeMillis() % 100000}.bin" }
    }

    private fun extractFileNameFromDisposition(disposition: String): String? {
        if (disposition.isBlank()) return null
        val utf8Match = Regex("""filename\*\s*=\s*(?:UTF-8|utf-8)''([^;\r\n]+)""").find(disposition)
        if (utf8Match != null) {
            val encoded = utf8Match.groupValues[1].trim().trim('"')
            return try {
                URLDecoder.decode(encoded, "UTF-8")
            } catch (_: Exception) {
                encoded
            }
        }
        val quotedMatch = Regex("""filename\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE).find(disposition)
        if (quotedMatch != null) return quotedMatch.groupValues[1].trim()
        val bareMatch = Regex("""filename\s*=\s*([^;\r\n]+)""", RegexOption.IGNORE_CASE).find(disposition)
        return bareMatch?.groupValues?.getOrNull(1)?.trim()?.trim('"')
    }

    companion object {
        private const val MAX_DOWNLOAD_BYTES = 500L * 1024L * 1024L
        private const val MAX_INLINE_BYTES = 30 * 1024 * 1024
        private const val MAX_HLS_SEGMENTS = 600
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        fun hasPublicDownloadsAccess(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun isRestrictedVideoHost(url: String): Boolean {
            val host = try {
                url.toUri().host?.lowercase().orEmpty()
            } catch (_: Exception) {
                ""
            }
            if (host.isBlank()) return false
            return host == "youtube.com" ||
                host.endsWith(".youtube.com") ||
                host == "youtu.be" ||
                host.endsWith(".youtu.be") ||
                host == "googlevideo.com" ||
                host.endsWith(".googlevideo.com")
        }

        fun inferFormatAndMime(urlOrName: String, contentType: String = ""): Triple<String, String, String> {
            val path = urlOrName.substringBefore('?').substringBefore('#').lowercase()
            val ct = contentType.lowercase()
            return when {
                path.endsWith(".pdf") || ct.contains("application/pdf") -> Triple("PDF", "application/pdf", "pdf")
                path.endsWith(".png") || ct.contains("image/png") -> Triple("PNG", "image/png", "png")
                path.endsWith(".jpg") || path.endsWith(".jpeg") || ct.contains("image/jpeg") -> Triple("JPG", "image/jpeg", "jpg")
                path.endsWith(".webp") || ct.contains("image/webp") -> Triple("WEBP", "image/webp", "webp")
                path.endsWith(".gif") || ct.contains("image/gif") -> Triple("GIF", "image/gif", "gif")
                path.endsWith(".bmp") || ct.contains("image/bmp") -> Triple("BMP", "image/bmp", "bmp")
                path.endsWith(".svg") || ct.contains("image/svg") -> Triple("SVG", "image/svg+xml", "svg")
                path.endsWith(".avif") || ct.contains("image/avif") -> Triple("AVIF", "image/avif", "avif")
                path.endsWith(".webm") || ct.contains("video/webm") -> Triple("WEBM", "video/webm", "webm")
                path.endsWith(".mkv") || ct.contains("matroska") -> Triple("MKV", "video/x-matroska", "mkv")
                path.endsWith(".mov") || ct.contains("quicktime") -> Triple("MOV", "video/quicktime", "mov")
                path.endsWith(".m4v") -> Triple("M4V", "video/x-m4v", "m4v")
                path.endsWith(".3gp") || ct.contains("3gpp") -> Triple("3GP", "video/3gpp", "3gp")
                path.endsWith(".ts") || ct.contains("video/mp2t") -> Triple("TS", "video/mp2t", "ts")
                path.endsWith(".m3u8") || ct.contains("mpegurl") -> Triple("HLS", "application/vnd.apple.mpegurl", "m3u8")
                path.endsWith(".mp4") || ct.contains("video/mp4") -> Triple("MP4", "video/mp4", "mp4")
                path.endsWith(".mp3") || ct.contains("audio/mpeg") -> Triple("MP3", "audio/mpeg", "mp3")
                path.endsWith(".m4a") || ct.contains("audio/mp4") -> Triple("M4A", "audio/mp4", "m4a")
                path.endsWith(".aac") || ct.contains("audio/aac") -> Triple("AAC", "audio/aac", "aac")
                path.endsWith(".opus") || ct.contains("audio/opus") -> Triple("OPUS", "audio/opus", "opus")
                path.endsWith(".wav") || ct.contains("audio/wav") -> Triple("WAV", "audio/wav", "wav")
                path.endsWith(".ogg") || ct.contains("audio/ogg") -> Triple("OGG", "audio/ogg", "ogg")
                path.endsWith(".flac") || ct.contains("audio/flac") -> Triple("FLAC", "audio/flac", "flac")
                path.endsWith(".zip") || ct.contains("application/zip") -> Triple("ZIP", "application/zip", "zip")
                path.endsWith(".rar") || ct.contains("rar") -> Triple("RAR", "application/vnd.rar", "rar")
                path.endsWith(".7z") || ct.contains("7z") -> Triple("7Z", "application/x-7z-compressed", "7z")
                path.endsWith(".tar") -> Triple("TAR", "application/x-tar", "tar")
                path.endsWith(".gz") || ct.contains("gzip") -> Triple("GZ", "application/gzip", "gz")
                path.endsWith(".apk") || ct.contains("android.package-archive") -> Triple("APK", "application/vnd.android.package-archive", "apk")
                path.endsWith(".epub") || ct.contains("epub") -> Triple("EPUB", "application/epub+zip", "epub")
                path.endsWith(".txt") || ct.contains("text/plain") -> Triple("TXT", "text/plain", "txt")
                path.endsWith(".csv") || ct.contains("text/csv") -> Triple("CSV", "text/csv", "csv")
                path.endsWith(".json") || ct.contains("application/json") -> Triple("JSON", "application/json", "json")
                path.endsWith(".xml") || ct.contains("xml") -> Triple("XML", "application/xml", "xml")
                path.endsWith(".doc") -> Triple("DOC", "application/msword", "doc")
                path.endsWith(".docx") -> Triple("DOCX", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx")
                path.endsWith(".xls") -> Triple("XLS", "application/vnd.ms-excel", "xls")
                path.endsWith(".xlsx") -> Triple("XLSX", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx")
                path.endsWith(".ppt") -> Triple("PPT", "application/vnd.ms-powerpoint", "ppt")
                path.endsWith(".pptx") -> Triple("PPTX", "application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx")
                ct.startsWith("video/") -> Triple("VIDEO", ct, "mp4")
                ct.startsWith("image/") -> Triple("IMAGE", ct, "jpg")
                ct.startsWith("audio/") -> Triple("AUDIO", ct, "mp3")
                else -> {
                    val lastSegment = path.substringAfterLast('/')
                    val rawExt = if (lastSegment.contains('.')) {
                        lastSegment.substringAfterLast('.').replace(Regex("[^a-z0-9]"), "").take(6)
                    } else {
                        ""
                    }
                    val safeExt = rawExt.ifBlank { "bin" }
                    val label = if (safeExt == "bin") "FILE" else safeExt.uppercase()
                    Triple(label, ct.ifBlank { "application/octet-stream" }, safeExt)
                }
            }
        }

        fun deriveTitleFromUrl(url: String): String {
            val uri: Uri = try {
                url.toUri()
            } catch (_: Exception) {
                return "Downloaded File"
            }
            val seg = uri.lastPathSegment
                ?.substringBeforeLast('.')
                ?.replace(Regex("[^a-zA-Z0-9 _-]"), " ")
                ?.trim()
                ?.take(48)
            return if (!seg.isNullOrBlank()) seg else (uri.host?.removePrefix("www.") ?: "Downloaded File")
        }
    }
}
