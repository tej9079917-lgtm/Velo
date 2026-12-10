package com.example.browser

import java.util.UUID

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Alabaster Light"),
    DARK("Midnight OLED");

    companion object {
        fun fromWire(raw: String?): ThemeMode =
            entries.firstOrNull { it.name == raw } ?: DARK
    }
}

enum class SearchEngine(val label: String, val searchUrlPrefix: String) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q="),
    STARTPAGE("Startpage", "https://www.startpage.com/sp/search?query="),
    BRAVE("Brave Search", "https://search.brave.com/search?q="),
    GOOGLE("Google", "https://www.google.com/search?q=");

    companion object {
        fun fromWire(raw: String?): SearchEngine =
            entries.firstOrNull { it.name == raw } ?: DUCKDUCKGO
    }
}

enum class SplitPane {
    PRIMARY,
    SECONDARY
}

enum class UserAgentMode(val label: String, val shortLabel: String) {
    DEFAULT("Default (Auto)", "Auto"),
    DESKTOP("Desktop (Chrome)", "Desktop"),
    MOBILE("Mobile (Android)", "Android"),
    IPHONE("iPhone (Safari)", "iPhone"),
    FIREFOX("Desktop (Firefox)", "Firefox")
}

data class ClosedTabRecord(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val closedAtMillis: Long = System.currentTimeMillis()
)

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Tab",
    val url: String = "",
    val isPrivate: Boolean = false,
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isSecureHttps: Boolean = true,
    val blockedCount: Int = 0,
    val isDesktopMode: Boolean = false,
    val isPinned: Boolean = false,
    val isMuted: Boolean = false,
    val zoomPercent: Int = 100,
    val userAgentMode: UserAgentMode = UserAgentMode.DEFAULT,
    val autoRefreshSec: Int = 0,
    val autoRefreshRemaining: Int = 0,
    val isShowingOfflineSnapshot: Boolean = false,
    val insecureUpgradeBlockedUrl: String? = null,
    val focusBlockedHost: String? = null
)

data class ShortcutItem(
    val id: String,
    val title: String,
    val url: String,
    val accentHex: String,
    val orderIndex: Int
)

data class VaultCredential(
    val id: String,
    val siteName: String,
    val siteUrl: String,
    val username: String,
    val password: String,
    val notes: String,
    val updatedAtMillis: Long
)

data class ReadingListItem(
    val id: String,
    val urlHash: String,
    val title: String,
    val url: String,
    val excerpt: String,
    val cachedByteSize: Long,
    val archived: Boolean,
    val isCachedLocally: Boolean,
    val savedAtMillis: Long
)

data class BrowserSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val adBlockEnabled: Boolean = true,
    val httpsOnlyEnabled: Boolean = true,
    val darkWebPagesEnabled: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val searchEngine: SearchEngine = SearchEngine.DUCKDUCKGO,
    val trackersBlockedTotal: Long = 0L
)

data class NetworkRequestLog(
    val id: String = UUID.randomUUID().toString(),
    val tabId: String,
    val host: String,
    val url: String,
    val resourceType: String,
    val wasBlocked: Boolean,
    val reason: String,
    val timestampMillis: Long = System.currentTimeMillis()
)

data class ReaderArticle(
    val title: String,
    val host: String,
    val url: String,
    val paragraphs: List<String>,
    val readingMinutes: Int
)

data class ScratchpadClip(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val content: String,
    val tag: String,
    val updatedAtMillis: Long
)

data class FocusSessionState(
    val isActive: Boolean = false,
    val isPaused: Boolean = false,
    val remainingSeconds: Int = 25 * 60,
    val totalSeconds: Int = 25 * 60,
    val blockedAttempts: Int = 0
)

data class FindInPageState(
    val isOpen: Boolean = false,
    val query: String = "",
    val activeMatch: Int = 0,
    val totalMatches: Int = 0
)

// --- NEW MEDIA, PDF, SPEED TEST & SECRET MEDIA VAULT MODELS ---

data class StreamQualityVariant(
    val qualityLabel: String,
    val resolution: String = "",
    val bandwidthBps: Long = 0L,
    val url: String
)

data class DetectedVideoMedia(
    val url: String,
    val title: String,
    val formatLabel: String,
    val qualityLabel: String,
    val fileName: String = "",
    val mimeType: String = "",
    val byteSize: Long = -1L,
    val isAudio: Boolean = false,
    val isPlaying: Boolean = false,
    val hlsVariants: List<StreamQualityVariant> = emptyList(),
    val metadataProbed: Boolean = false,
    val detectedAtMillis: Long = System.currentTimeMillis()
)

data class DetectedImageMedia(
    val url: String,
    val title: String,
    val width: Int = 0,
    val height: Int = 0,
    val formatLabel: String = "IMG"
) {
    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "${width}×${height}" else "Full Size"
}

enum class ImageDownloadFormat(val label: String, val ext: String, val mimeType: String) {
    ORIGINAL("Original", "", ""),
    PNG("PNG", "png", "image/png"),
    JPEG("JPEG", "jpg", "image/jpeg"),
    WEBP("WEBP", "webp", "image/webp"),
    PDF("PDF", "pdf", "application/pdf")
}

enum class DownloadFileFilter(val label: String) {
    ALL("All"),
    VIDEO("Video"),
    IMAGE("Image"),
    PDF("PDF"),
    OTHER("Other")
}

enum class DownloadSortOrder(val label: String) {
    DATE_NEWEST("Newest First"),
    DATE_OLDEST("Oldest First"),
    NAME_ASC("Name (A–Z)"),
    SIZE_DESC("Largest First")
}

data class DownloadedMediaItem(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val localPath: String,
    val mimeType: String,
    val formatLabel: String,
    val qualityLabel: String,
    val byteSize: Long,
    val createdAtMillis: Long
) {
    val fileCategory: DownloadFileFilter
        get() {
            val lowerMime = mimeType.lowercase()
            val fmt = formatLabel.uppercase()
            val pathLower = localPath.lowercase()
            return when {
                lowerMime == "application/pdf" || fmt == "PDF" || pathLower.endsWith(".pdf") -> DownloadFileFilter.PDF
                com.example.media.VideoFormatRegistry.isVideoSource(localPath, mimeType) ||
                    com.example.media.VideoFormatRegistry.isVideoFormatBadge(fmt) -> DownloadFileFilter.VIDEO
                lowerMime.startsWith("image/") || fmt in setOf("PNG", "JPG", "JPEG", "WEBP", "GIF", "BMP", "AVIF", "SVG", "IMAGE") -> DownloadFileFilter.IMAGE
                else -> DownloadFileFilter.OTHER
            }
        }
}

enum class DownloadTransferStatus(val label: String) {
    QUEUED("Queued"),
    RUNNING("Downloading"),
    PAUSED("Paused"),
    SUCCESSFUL("Completed"),
    FAILED("Failed")
}

data class ActiveDownloadProgress(
    val transferId: String,
    val url: String,
    val title: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val mimeType: String = "",
    val systemDownloadId: Long? = null,
    val status: DownloadTransferStatus = DownloadTransferStatus.RUNNING,
    val statusDetail: String? = null,
    val isSystemManaged: Boolean = false
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else -1f

    val progressPercent: Int?
        get() = if (totalBytes > 0L) ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else null
}

data class MediaQueueItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val source: String,
    val isLocalFile: Boolean,
    val isAudioOnly: Boolean = false,
    val mimeType: String = "",
    val qualityVariants: List<Pair<String, String>> = emptyList(),
    val deleteTempFileOnClose: Boolean = false
)

data class VideoPlayerRequest(
    val title: String,
    val primarySource: String,
    val isLocalFile: Boolean,
    val isAudioOnly: Boolean = false,
    val qualityVariants: List<Pair<String, String>> = emptyList(),
    val deleteTempFileOnClose: Boolean = false,
    val queue: List<MediaQueueItem> = emptyList(),
    val initialQueueIndex: Int = 0,
    val initialPositionMs: Int = 0,
    val startAsFloatingMini: Boolean = false
)

data class PdfDocumentItem(
    val id: String,
    val title: String,
    val filePath: String,
    val pageCount: Int,
    val byteSize: Long,
    val createdAtMillis: Long,
    val deleteTempFileOnClose: Boolean = false
)

enum class SpeedTestPhase(val label: String) {
    IDLE("Ready"),
    PING("Measuring Latency"),
    DOWNLOAD("Testing Download"),
    UPLOAD("Testing Upload"),
    COMPLETE("Complete")
}

data class SpeedTestLiveState(
    val phase: SpeedTestPhase = SpeedTestPhase.IDLE,
    val currentMbps: Double = 0.0,
    val pingMs: Int = 0,
    val jitterMs: Int = 0,
    val downloadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
    val progress: Float = 0f,
    val samples: List<Float> = emptyList(),
    val errorMessage: String? = null
)

data class SpeedTestRecord(
    val id: String,
    val pingMs: Int,
    val jitterMs: Int,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val connectionType: String,
    val testedAtMillis: Long
)

enum class SecretMediaType(val label: String) {
    VIDEO("Videos"),
    IMAGE("Images"),
    PDF("PDFs"),
    AUDIO("Audios");

    companion object {
        fun fromWire(raw: String): SecretMediaType =
            entries.firstOrNull { it.name == raw } ?: IMAGE
    }
}

data class SecretMediaItem(
    val id: String,
    val displayName: String,
    val type: SecretMediaType,
    val mimeType: String,
    val encryptedFileName: String,
    val ivBase64: String,
    val byteSize: Long,
    val addedAtMillis: Long
)

data class ExternalOpenRequest(
    val uriString: String,
    val mimeType: String?
)

data class ImageViewerRequest(
    val title: String,
    val source: String,
    val isContentUri: Boolean = false
)

enum class PageTranslationStatus {
    IDLE,
    EXTRACTING,
    TRANSLATING,
    TRANSLATED,
    SHOWING_ORIGINAL,
    ERROR
}

data class TabTranslationState(
    val isBarOpen: Boolean = false,
    val status: PageTranslationStatus = PageTranslationStatus.IDLE,
    val detectedSourceLanguage: String = "",
    val targetLanguageCode: String = "en",
    val translatedBlocks: Int = 0,
    val totalBlocks: Int = 0,
    val errorMessage: String? = null,
    val hasCachedTranslation: Boolean = false
)

enum class VpnProtocol(val scheme: String, val label: String) {
    HTTP("http", "HTTP"),
    HTTPS("https", "HTTPS"),
    SOCKS5("socks5", "SOCKS5");

    companion object {
        fun fromWire(raw: String?): VpnProtocol =
            entries.firstOrNull { it.scheme.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: HTTP
    }
}

data class VpnServerEndpoint(
    val id: String = UUID.randomUUID().toString(),
    val countryCode: String,
    val countryName: String,
    val city: String = "",
    val label: String = "",
    val protocol: VpnProtocol = VpnProtocol.HTTP,
    val host: String,
    val port: Int,
    val latencyMs: Int? = null,
    val isCustom: Boolean = false,
    val username: String = "",
    val password: String = ""
) {
    fun toProxyRuleUrl(): String {
        val schemePrefix = when (protocol) {
            VpnProtocol.HTTP -> "http"
            VpnProtocol.HTTPS -> "https"
            VpnProtocol.SOCKS5 -> "socks5"
        }
        return "$schemePrefix://$host:$port"
    }
}

enum class VpnConnectionStatus {
    DISCONNECTED,
    FETCHING_SERVERS,
    PROBING,
    CONNECTED,
    ROTATING,
    ERROR
}

data class VpnUiState(
    val status: VpnConnectionStatus = VpnConnectionStatus.DISCONNECTED,
    val isSupportedOnDevice: Boolean = true,
    val activeServer: VpnServerEndpoint? = null,
    val verifiedPublicIp: String? = null,
    val verifiedCountry: String? = null,
    val rotationBufferMinutes: Int = 0,
    val rotationRemainingSec: Int = 0,
    val directoryServers: List<VpnServerEndpoint> = emptyList(),
    val customServers: List<VpnServerEndpoint> = emptyList(),
    val isRefreshingDirectory: Boolean = false,
    val lastUpdatedMillis: Long = 0L,
    val statusDetail: String = "Direct connection (VPN Off)",
    val errorMessage: String? = null
)

enum class ActiveOverlay {
    NONE,
    TAB_SWITCHER,
    PASSWORD_VAULT,
    VPN_PROXY,
    OFFLINE_READING,
    SETTINGS_SHIELD,
    POWER_TOOLS,
    READER_MODE,
    SCRATCHPAD,
    NETWORK_INSPECTOR,
    FOCUS_TIMER,
    VIDEO_DOWNLOADER,
    VIDEO_PLAYER,
    PDF_TOOLS,
    SPEED_TEST,
    SECRET_MEDIA_VAULT,
    SECRET_VAULT_SETUP,
    IMAGE_VIEWER
}
