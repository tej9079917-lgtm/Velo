package com.example.viewmodel

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.WebView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.browser.ActiveDownloadProgress
import com.example.browser.ActiveOverlay
import com.example.browser.AdBlockerEngine
import com.example.browser.BrowserSettings
import com.example.browser.BrowserTab
import com.example.browser.ClosedTabRecord
import com.example.browser.DetectedImageMedia
import com.example.browser.DetectedVideoMedia
import com.example.browser.DownloadTransferStatus
import com.example.browser.DownloadedMediaItem
import com.example.browser.ExternalOpenRequest
import com.example.browser.FindInPageState
import com.example.browser.FocusSessionState
import com.example.browser.ImageDownloadFormat
import com.example.browser.ImageViewerRequest
import com.example.browser.NetworkRequestLog
import com.example.browser.OfflinePageArchiver
import com.example.browser.PdfDocumentItem
import com.example.browser.ReaderArticle
import com.example.browser.ReadingListItem
import com.example.browser.ScratchpadClip
import com.example.browser.SearchEngine
import com.example.browser.SecretMediaItem
import com.example.browser.SecretMediaType
import com.example.browser.ShortcutItem
import com.example.browser.SpeedTestLiveState
import com.example.browser.SpeedTestPhase
import com.example.browser.SpeedTestRecord
import com.example.browser.SplitPane
import com.example.browser.ThemeMode
import com.example.browser.UserAgentMode
import com.example.browser.VaultCredential
import com.example.browser.VideoPlayerRequest
import com.example.browser.WebAppIntegrationMode
import com.example.browser.WebAppService
import com.example.crypto.E2EECryptoEngine
import com.example.crypto.SecretMediaVaultManager
import com.example.data.local.CachedPageDao
import com.example.data.local.CachedPageEntity
import com.example.data.local.DownloadedMediaDao
import com.example.data.local.DownloadedMediaEntity
import com.example.data.local.LocalPreferencesStore
import com.example.data.local.LocalShortcutDao
import com.example.data.local.LocalShortcutEntity
import com.example.data.local.ScratchpadClipDao
import com.example.data.local.ScratchpadClipEntity
import com.example.data.local.SecretMediaDao
import com.example.data.local.SecretMediaEntity
import com.example.data.local.SecretVaultConfig
import com.example.data.local.SpeedTestHistoryDao
import com.example.data.local.SpeedTestHistoryEntity
import com.example.data.remote.BrowserPreferencesDoc
import com.example.data.remote.ReadingPageDoc
import com.example.data.remote.ShortcutDoc
import com.example.data.remote.VaultConfigDoc
import com.example.data.remote.VaultItemDoc
import com.example.data.remote.VeloSyncRepository
import com.example.media.PdfEngine
import com.example.media.SpeedTestEngine
import com.example.media.VeloDownloadManagerWrapper
import com.example.media.VideoDownloadEngine
import com.example.system.MediaPlaybackForegroundService
import com.example.system.NetworkConnectivityObserver
import com.example.system.VeloFileSharing
import com.example.system.VeloNotificationManager
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKey

sealed interface VaultGateState {
    data object SignedOut : VaultGateState
    data object Loading : VaultGateState
    data object NeedsSetup : VaultGateState
    data class Locked(val config: VaultConfigDoc) : VaultGateState
    data class Unlocked(val keyFingerprint: String) : VaultGateState
    data class Error(val message: String) : VaultGateState
}

data class DecryptedOfflineReaderState(
    val item: ReadingListItem,
    val htmlContent: String,
    val readableText: String
)

class BrowserViewModel(
    private val appContext: Context,
    private val syncRepository: VeloSyncRepository?,
    private val cachedPageDao: CachedPageDao,
    private val localShortcutDao: LocalShortcutDao,
    private val scratchpadClipDao: ScratchpadClipDao,
    private val downloadedMediaDao: DownloadedMediaDao,
    private val secretMediaDao: SecretMediaDao,
    private val speedTestHistoryDao: SpeedTestHistoryDao,
    private val localPrefs: LocalPreferencesStore,
    private val offlineArchiver: OfflinePageArchiver,
    private val notificationManager: VeloNotificationManager,
    private val connectivityObserver: NetworkConnectivityObserver,
    private val videoDownloadEngine: VideoDownloadEngine,
    val pdfEngine: PdfEngine,
    private val speedTestEngine: SpeedTestEngine,
    private val secretVaultManager: SecretMediaVaultManager,
    val currentUserId: String?
) : ViewModel() {

    private val localOwnerId: String = currentUserId ?: LOCAL_GUEST_ID

    private val _vaultKey = MutableStateFlow<SecretKey?>(null)
    private val _vaultErrorMessage = MutableStateFlow<String?>(null)
    val vaultErrorMessage: StateFlow<String?> = _vaultErrorMessage.asStateFlow()

    private val _vaultBusy = MutableStateFlow(false)
    val vaultBusy: StateFlow<Boolean> = _vaultBusy.asStateFlow()

    // --- TABS & SPLIT-SCREEN STATE ---
    private val initialTab = BrowserTab(id = "tab_home_${UUID.randomUUID().toString().take(8)}")
    private val _tabs = MutableStateFlow(listOf(initialTab))
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _primaryTabId = MutableStateFlow(initialTab.id)
    private val _secondaryTabId = MutableStateFlow<String?>(null)
    val secondaryTabId: StateFlow<String?> = _secondaryTabId.asStateFlow()

    private val _activePane = MutableStateFlow(SplitPane.PRIMARY)
    val activePane: StateFlow<SplitPane> = _activePane.asStateFlow()

    private val _splitRatio = MutableStateFlow(0.5f)
    val splitRatio: StateFlow<Float> = _splitRatio.asStateFlow()

    val primaryTab: StateFlow<BrowserTab> = combine(_tabs, _primaryTabId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.first()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialTab)

    val secondaryTab: StateFlow<BrowserTab?> = combine(_tabs, _secondaryTabId) { list, secId ->
        if (secId == null) null else list.firstOrNull { it.id == secId }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val activeTab: StateFlow<BrowserTab> = combine(primaryTab, secondaryTab, _activePane) { primary, secondary, pane ->
        if (pane == SplitPane.SECONDARY && secondary != null) secondary else primary
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialTab)

    private val _recentlyClosedTabs = MutableStateFlow<List<ClosedTabRecord>>(emptyList())
    val recentlyClosedTabs: StateFlow<List<ClosedTabRecord>> = _recentlyClosedTabs.asStateFlow()

    private val autoRefreshJobs = ConcurrentHashMap<String, Job>()

    private val _activeOverlay = MutableStateFlow(ActiveOverlay.NONE)
    val activeOverlay: StateFlow<ActiveOverlay> = _activeOverlay.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isSavingOffline = MutableStateFlow(false)
    val isSavingOffline: StateFlow<Boolean> = _isSavingOffline.asStateFlow()

    private val _offlineReaderState = MutableStateFlow<DecryptedOfflineReaderState?>(null)
    val offlineReaderState: StateFlow<DecryptedOfflineReaderState?> = _offlineReaderState.asStateFlow()

    private val _allowlistedVersion = MutableStateFlow(0)
    val allowlistedVersion: StateFlow<Int> = _allowlistedVersion.asStateFlow()

    // --- POWER-USER FEATURES STATE ---
    private val _networkLogs = MutableStateFlow<List<NetworkRequestLog>>(emptyList())
    val networkLogs: StateFlow<List<NetworkRequestLog>> = _networkLogs.asStateFlow()

    val customBlockedHosts: StateFlow<Set<String>> = localPrefs.customBlockedHostsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val focusBlocklist: StateFlow<Set<String>> = localPrefs.focusBlocklistFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LocalPreferencesStore.DEFAULT_FOCUS_DOMAINS)

    private val _focusState = MutableStateFlow(FocusSessionState())
    val focusState: StateFlow<FocusSessionState> = _focusState.asStateFlow()
    private var focusTimerJob: Job? = null

    private val _readerArticle = MutableStateFlow<ReaderArticle?>(null)
    val readerArticle: StateFlow<ReaderArticle?> = _readerArticle.asStateFlow()

    private val _findState = MutableStateFlow(FindInPageState())
    val findState: StateFlow<FindInPageState> = _findState.asStateFlow()

    val scratchpadClips: StateFlow<List<ScratchpadClip>> = scratchpadClipDao.observeClips()
        .map { entities ->
            entities.map { e ->
                ScratchpadClip(
                    id = e.id,
                    title = e.title,
                    sourceUrl = e.sourceUrl,
                    content = e.content,
                    tag = e.tag,
                    updatedAtMillis = e.updatedAtMillis
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- VIDEO & IMAGE DETECTOR, DOWNLOADER & PLAYER STATE ---
    private val systemDownloadManager = VeloDownloadManagerWrapper(appContext)

    private val _detectedVideosByTab = MutableStateFlow<Map<String, List<DetectedVideoMedia>>>(emptyMap())
    val detectedVideosForActiveTab: StateFlow<List<DetectedVideoMedia>> =
        combine(activeTab, _detectedVideosByTab) { tab, map ->
            map[tab.id].orEmpty()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _detectedImagesByTab = MutableStateFlow<Map<String, List<DetectedImageMedia>>>(emptyMap())
    val detectedImagesForActiveTab: StateFlow<List<DetectedImageMedia>> =
        combine(activeTab, _detectedImagesByTab) { tab, map ->
            map[tab.id].orEmpty()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadedMedia: StateFlow<List<DownloadedMediaItem>> = downloadedMediaDao.observeDownloads()
        .map { list ->
            list.map { e ->
                DownloadedMediaItem(
                    id = e.id,
                    title = e.title,
                    sourceUrl = e.sourceUrl,
                    localPath = e.localPath,
                    mimeType = e.mimeType,
                    formatLabel = e.formatLabel,
                    qualityLabel = e.qualityLabel,
                    byteSize = e.byteSize,
                    createdAtMillis = e.createdAtMillis
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private data class TrackedSystemDownload(
        val downloadId: Long,
        val url: String,
        val title: String,
        val mimeType: String,
        val qualityLabel: String,
        val referer: String? = null,
        val userAgent: String = "",
        val contentDisposition: String = "",
        val fallbackToInApp: Boolean = true,
        val autoOpenIfPdf: Boolean,
        val savedToPublicDownloads: Boolean
    )

    private val trackedSystemDownloads = ConcurrentHashMap<Long, TrackedSystemDownload>()
    private val finalizedSystemDownloadIds = ConcurrentHashMap.newKeySet<Long>()
    private val probedStreamUrls = ConcurrentHashMap.newKeySet<String>()

    private val _activeDownloads = MutableStateFlow<List<ActiveDownloadProgress>>(emptyList())
    val activeDownloads: StateFlow<List<ActiveDownloadProgress>> = _activeDownloads.asStateFlow()

    private val inAppDownloadJobs = ConcurrentHashMap<String, Job>()
    private var systemDownloadPollJob: Job? = null
    private var downloadCompleteReceiverRegistered = false

    private val downloadCompleteReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val completedId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (completedId == -1L) return
            val meta = trackedSystemDownloads[completedId] ?: return
            viewModelScope.launch {
                val status = withContext(Dispatchers.IO) {
                    systemDownloadManager.queryDownloadStatus(completedId)
                }
                if (status != null) {
                    when (status.status) {
                        DownloadTransferStatus.SUCCESSFUL -> finalizeSystemDownload(meta, status)
                        DownloadTransferStatus.FAILED -> markSystemDownloadFailed(meta, status.reasonMessage)
                        else -> Unit
                    }
                }
            }
        }
    }

    private val _downloaderInitialTab = MutableStateFlow(0)
    val downloaderInitialTab: StateFlow<Int> = _downloaderInitialTab.asStateFlow()

    fun openDownloadsManager(initialTab: Int = 0) {
        _downloaderInitialTab.value = initialTab.coerceIn(0, 2)
        _activeOverlay.value = ActiveOverlay.VIDEO_DOWNLOADER
    }

    fun hasPublicStorageAccess(): Boolean = VideoDownloadEngine.hasPublicDownloadsAccess(appContext)

    fun hasNotificationPermission(): Boolean = notificationManager.hasNotificationPermission()

    fun openSystemDownloadsFolder() {
        VeloDownloadManagerWrapper.openSystemDownloadsFolder(appContext).onFailure {
            showTransientBanner("Files are saved in your phone's Downloads/Velo folder.")
        }
    }

    private val _videoPlayerRequest = MutableStateFlow<VideoPlayerRequest?>(null)
    val videoPlayerRequest: StateFlow<VideoPlayerRequest?> = _videoPlayerRequest.asStateFlow()

    private val _floatingPipRequest = MutableStateFlow<VideoPlayerRequest?>(null)
    val floatingPipRequest: StateFlow<VideoPlayerRequest?> = _floatingPipRequest.asStateFlow()
    private val _imageViewerRequest = MutableStateFlow<ImageViewerRequest?>(null)
    val imageViewerRequest: StateFlow<ImageViewerRequest?> = _imageViewerRequest.asStateFlow()
    private var returnOverlayAfterMedia: ActiveOverlay = ActiveOverlay.NONE

    // --- PDF VIEWER & CONVERTER STATE ---
    private val _savedPdfs = MutableStateFlow<List<PdfDocumentItem>>(emptyList())
    val savedPdfs: StateFlow<List<PdfDocumentItem>> = _savedPdfs.asStateFlow()

    private val _activePdfDocument = MutableStateFlow<PdfDocumentItem?>(null)
    val activePdfDocument: StateFlow<PdfDocumentItem?> = _activePdfDocument.asStateFlow()

    private val _isPdfBusy = MutableStateFlow(false)
    val isPdfBusy: StateFlow<Boolean> = _isPdfBusy.asStateFlow()

    private val _lastExportedPdfImages = MutableStateFlow<List<DownloadedMediaItem>>(emptyList())
    val lastExportedPdfImages: StateFlow<List<DownloadedMediaItem>> = _lastExportedPdfImages.asStateFlow()

    // --- SPEED TEST METER STATE ---
    private val _speedTestState = MutableStateFlow(SpeedTestLiveState())
    val speedTestState: StateFlow<SpeedTestLiveState> = _speedTestState.asStateFlow()
    private var speedTestJob: Job? = null

    val speedTestHistory: StateFlow<List<SpeedTestRecord>> = speedTestHistoryDao.observeHistory()
        .map { list ->
            list.map { e ->
                SpeedTestRecord(
                    id = e.id,
                    pingMs = e.pingMs,
                    jitterMs = e.jitterMs,
                    downloadMbps = e.downloadMbps,
                    uploadMbps = e.uploadMbps,
                    connectionType = e.connectionType,
                    testedAtMillis = e.testedAtMillis
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- SECRET MEDIA VAULT STATE (UNLOCKED VIA OMNIBOX SECRET CODE) ---
    val secretVaultConfig: StateFlow<SecretVaultConfig?> = localPrefs.secretVaultConfigFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _secretVaultKey = MutableStateFlow<SecretKey?>(null)
    val isSecretVaultUnlocked: StateFlow<Boolean> = _secretVaultKey
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _secretVaultBusy = MutableStateFlow(false)
    val secretVaultBusy: StateFlow<Boolean> = _secretVaultBusy.asStateFlow()

    private val _secretVaultError = MutableStateFlow<String?>(null)
    val secretVaultError: StateFlow<String?> = _secretVaultError.asStateFlow()

    val secretMediaItems: StateFlow<List<SecretMediaItem>> = secretMediaDao.observeSecretMedia()
        .map { list ->
            list.map { e ->
                SecretMediaItem(
                    id = e.id,
                    displayName = e.displayName,
                    type = SecretMediaType.fromWire(e.mediaType),
                    mimeType = e.mimeType,
                    encryptedFileName = e.encryptedFileName,
                    ivBase64 = e.ivBase64,
                    byteSize = e.byteSize,
                    addedAtMillis = e.addedAtMillis
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _secretImagePreview = MutableStateFlow<Pair<SecretMediaItem, ByteArray>?>(null)
    val secretImagePreview: StateFlow<Pair<SecretMediaItem, ByteArray>?> = _secretImagePreview.asStateFlow()

    private val _pendingDeleteOriginalUris = MutableStateFlow<List<Uri>>(emptyList())
    val pendingDeleteOriginalUris: StateFlow<List<Uri>> = _pendingDeleteOriginalUris.asStateFlow()

    // --- ALL-IN-ONE WEB APPS HUB & BACKGROUND AUDIO FOREGROUND SERVICE ---
    private val _backgroundAudioActive = MutableStateFlow(false)
    val backgroundAudioActive: StateFlow<Boolean> = _backgroundAudioActive.asStateFlow()

    // --- CONNECTIVITY ---
    val isOnline: StateFlow<Boolean> = connectivityObserver.observeOnlineStatus()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = connectivityObserver.isCurrentlyOnline()
        )

    // --- OPTIONAL FIRESTORE STREAMS (NEVER STARTED WHEN SIGNED OUT) ---
    private val vaultConfigStream: StateFlow<Result<VaultConfigDoc?>?> =
        if (currentUserId != null && syncRepository != null) {
            syncRepository.observeVaultConfig(currentUserId)
                .map<VaultConfigDoc?, Result<VaultConfigDoc?>?> { Result.success(it) }
                .catch { error ->
                    val fsError = unwrapFirestoreError(error)
                    if (fsError == null && error is CancellationException) throw error
                    emit(Result.failure(fsError ?: error))
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
        } else {
            MutableStateFlow<Result<VaultConfigDoc?>?>(null).asStateFlow()
        }

    val vaultGateState: StateFlow<VaultGateState> = combine(vaultConfigStream, _vaultKey) { configResult, key ->
        if (currentUserId == null || syncRepository == null) {
            VaultGateState.SignedOut
        } else when {
            configResult == null -> VaultGateState.Loading
            configResult.isFailure -> VaultGateState.Error(
                configResult.exceptionOrNull()?.localizedMessage ?: "Failed to sync vault configuration."
            )
            else -> {
                val cfg = configResult.getOrNull()
                when {
                    cfg == null -> VaultGateState.NeedsSetup
                    key == null -> VaultGateState.Locked(cfg)
                    else -> VaultGateState.Unlocked(cfg.keyFingerprint)
                }
            }
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        if (currentUserId == null) VaultGateState.SignedOut else VaultGateState.Loading
    )

    private val rawRemotePreferences: StateFlow<BrowserPreferencesDoc?> =
        if (currentUserId != null && syncRepository != null) {
            syncRepository.observePreferences(currentUserId)
                .catch { error ->
                    val fsError = unwrapFirestoreError(error)
                    if (fsError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing preferences", fsError ?: error)
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
        } else {
            flowOf<BrowserPreferencesDoc?>(null).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
        }

    val settings: StateFlow<BrowserSettings> = combine(localPrefs.settingsFlow, rawRemotePreferences) { local, remote ->
        if (remote == null) {
            local
        } else {
            BrowserSettings(
                themeMode = ThemeMode.fromWire(remote.themeMode),
                adBlockEnabled = remote.adBlockEnabled,
                httpsOnlyEnabled = remote.httpsOnlyEnabled,
                darkWebPagesEnabled = remote.darkWebPagesEnabled,
                notificationsEnabled = remote.notificationsEnabled,
                searchEngine = SearchEngine.fromWire(remote.searchEngine),
                trackersBlockedTotal = maxOf(local.trackersBlockedTotal, remote.trackersBlockedTotal)
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BrowserSettings())

    private val localShortcuts: StateFlow<List<ShortcutItem>> = localShortcutDao.observeShortcuts()
        .map { entities ->
            entities.map { e ->
                ShortcutItem(
                    id = e.id,
                    title = e.title,
                    url = e.url,
                    accentHex = e.accentHex,
                    orderIndex = e.orderIndex
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val rawRemoteShortcuts: StateFlow<List<ShortcutDoc>> =
        if (currentUserId != null && syncRepository != null) {
            syncRepository.observeShortcuts(currentUserId)
                .catch { error ->
                    val fsError = unwrapFirestoreError(error)
                    if (fsError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing shortcuts", fsError ?: error)
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        } else {
            flowOf(emptyList<ShortcutDoc>()).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        }

    val shortcuts: StateFlow<List<ShortcutItem>> = combine(localShortcuts, rawRemoteShortcuts, _vaultKey) { local, remoteDocs, key ->
        if (currentUserId != null && key != null) {
            val decrypted = remoteDocs.mapNotNull { doc -> decryptShortcut(doc, key) }
                .sortedBy { it.orderIndex }
            if (decrypted.isNotEmpty()) decrypted else local
        } else {
            local
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val rawVaultItems: StateFlow<List<VaultItemDoc>> =
        if (currentUserId != null && syncRepository != null) {
            syncRepository.observeVaultItems(currentUserId)
                .catch { error ->
                    val fsError = unwrapFirestoreError(error)
                    if (fsError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing vault items", fsError ?: error)
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        } else {
            flowOf(emptyList<VaultItemDoc>()).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        }

    val vaultCredentials: StateFlow<List<VaultCredential>> = combine(rawVaultItems, _vaultKey) { docs, key ->
        if (key == null) emptyList()
        else docs.mapNotNull { doc -> decryptVaultItem(doc, key) }
            .sortedBy { it.siteName.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val rawReadingPages: StateFlow<List<ReadingPageDoc>> =
        if (currentUserId != null && syncRepository != null) {
            syncRepository.observeReadingList(currentUserId)
                .catch { error ->
                    val fsError = unwrapFirestoreError(error)
                    if (fsError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing reading list", fsError ?: error)
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        } else {
            flowOf(emptyList<ReadingPageDoc>()).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        }

    private val localCachedPages: StateFlow<List<CachedPageEntity>> =
        cachedPageDao.observeCachedPages(localOwnerId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val readingList: StateFlow<List<ReadingListItem>> =
        combine(rawReadingPages, localCachedPages, _vaultKey) { docs, localCache, key ->
            val cachedMap = localCache.associateBy { it.urlHash }
            val result = mutableListOf<ReadingListItem>()
            val seenHashes = mutableSetOf<String>()

            if (currentUserId != null && key != null) {
                docs.forEach { doc ->
                    decryptReadingPage(doc, key, cachedMap[doc.urlHash])?.let { item ->
                        result.add(item)
                        seenHashes.add(item.urlHash)
                    }
                }
            }
            // Include local unencrypted offline pages (available immediately without login or vault unlock)
            localCache.forEach { entity ->
                if (!entity.isEncrypted && entity.urlHash !in seenHashes) {
                    result.add(
                        ReadingListItem(
                            id = entity.urlHash,
                            urlHash = entity.urlHash,
                            title = entity.title,
                            url = entity.url,
                            excerpt = entity.excerpt,
                            cachedByteSize = entity.byteSize,
                            archived = entity.archived,
                            isCachedLocally = true,
                            savedAtMillis = entity.cachedAtMillis
                        )
                    )
                }
            }
            result.sortedByDescending { it.savedAtMillis }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var pendingTrackerSyncCount = 0L

    init {
        viewModelScope.launch {
            seedLocalDefaultShortcutsIfEmpty()
            refreshSavedPdfs()
            if (currentUserId != null && syncRepository != null) {
                syncRepository.ensurePreferencesExist(currentUserId)
            }
        }
        viewModelScope.launch {
            localPrefs.customBlockedHostsFlow.collect { hosts ->
                AdBlockerEngine.setCustomBlockedHosts(hosts)
            }
        }
        try {
            ContextCompat.registerReceiver(
                appContext,
                downloadCompleteReceiver,
                IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                ContextCompat.RECEIVER_EXPORTED
            )
            downloadCompleteReceiverRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to register DownloadManager completion receiver", e)
        }
    }

    private suspend fun seedLocalDefaultShortcutsIfEmpty() {
        if (localShortcutDao.count() > 0) return
        val defaults = DEFAULT_SHORTCUTS.mapIndexed { index, (title, url, accent) ->
            LocalShortcutEntity(
                id = "local_default_$index",
                title = title,
                url = url,
                accentHex = accent,
                orderIndex = index
            )
        }
        localShortcutDao.upsertAll(defaults)
    }

    // --- E2EE VAULT SETUP / UNLOCK / LOCK ---

    fun clearVaultError() {
        _vaultErrorMessage.value = null
    }

    fun setupNewVault(passphrase: String, confirmPassphrase: String) {
        val uid = currentUserId ?: return
        val repo = syncRepository ?: return
        if (passphrase.length < 8) {
            _vaultErrorMessage.value = "Use at least 8 characters for strong AES-256 encryption."
            return
        }
        if (passphrase != confirmPassphrase) {
            _vaultErrorMessage.value = "Passphrases do not match."
            return
        }
        viewModelScope.launch {
            _vaultBusy.value = true
            _vaultErrorMessage.value = null
            try {
                val bundle = withContext(Dispatchers.Default) {
                    E2EECryptoEngine.createNewVault(passphrase)
                }
                val result = repo.createVaultConfig(
                    userId = uid,
                    saltBase64 = bundle.saltBase64,
                    verifierCiphertext = bundle.verifierCiphertext,
                    verifierIv = bundle.verifierIv,
                    kdfIterations = bundle.kdfIterations,
                    keyFingerprint = bundle.keyFingerprint
                )
                if (result.isSuccess) {
                    _vaultKey.value = bundle.derivedKey
                    seedRemoteDefaultShortcutsIfEmpty(uid, repo, bundle.derivedKey)
                    showTransientBanner("E2EE Cloud Vault initialized (${bundle.keyFingerprint}).")
                    if (settings.value.notificationsEnabled) {
                        notificationManager.notifySecurityAlert(
                            title = "E2EE Vault Initialized",
                            body = "AES-256-GCM key active (${bundle.keyFingerprint}). Synced across devices."
                        )
                    }
                } else {
                    _vaultErrorMessage.value = result.exceptionOrNull()?.localizedMessage
                        ?: "Could not save vault configuration."
                }
            } finally {
                _vaultBusy.value = false
            }
        }
    }

    fun unlockExistingVault(passphrase: String, config: VaultConfigDoc) {
        if (passphrase.isBlank()) {
            _vaultErrorMessage.value = "Enter your master passphrase to unlock."
            return
        }
        viewModelScope.launch {
            _vaultBusy.value = true
            _vaultErrorMessage.value = null
            try {
                val key = withContext(Dispatchers.Default) {
                    E2EECryptoEngine.unlockVault(
                        passphrase = passphrase,
                        saltBase64 = config.saltBase64,
                        verifierCiphertext = config.verifierCiphertext,
                        verifierIv = config.verifierIv,
                        iterations = config.kdfIterations.toInt()
                    )
                }
                if (key != null) {
                    _vaultKey.value = key
                    showTransientBanner("Vault unlocked & synced (${config.keyFingerprint}).")
                } else {
                    _vaultErrorMessage.value = "Incorrect master passphrase. Unable to verify decryption key."
                }
            } finally {
                _vaultBusy.value = false
            }
        }
    }

    fun lockVault() {
        _vaultKey.value = null
        _offlineReaderState.value = null
        if (_activeOverlay.value == ActiveOverlay.PASSWORD_VAULT) {
            _activeOverlay.value = ActiveOverlay.NONE
        }
    }

    private suspend fun seedRemoteDefaultShortcutsIfEmpty(uid: String, repo: VeloSyncRepository, key: SecretKey) {
        if (rawRemoteShortcuts.value.isNotEmpty()) return
        DEFAULT_SHORTCUTS.forEachIndexed { index, (title, url, accent) ->
            val json = JSONObject().apply {
                put("title", title)
                put("url", url)
                put("accentHex", accent)
            }.toString()
            val env = E2EECryptoEngine.encrypt(json, key)
            repo.addShortcut(uid, env.ciphertextBase64, env.ivBase64, index)
        }
    }

    // --- NAVIGATION, TABS & SPLIT-SCREEN ---

    fun setOverlay(overlay: ActiveOverlay) {
        _activeOverlay.value = overlay
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun showTransientBanner(message: String) {
        _statusBanner.value = message
    }

    fun createNewTab(isPrivate: Boolean = false, initialUrl: String = ""): BrowserTab {
        val newTab = BrowserTab(
            id = "tab_${UUID.randomUUID().toString().take(10)}",
            title = if (isPrivate) "Private Tab" else "New Tab",
            url = initialUrl,
            isPrivate = isPrivate
        )
        _tabs.update { it + newTab }
        if (_secondaryTabId.value != null && _activePane.value == SplitPane.SECONDARY) {
            _secondaryTabId.value = newTab.id
        } else {
            _primaryTabId.value = newTab.id
        }
        _activeOverlay.value = ActiveOverlay.NONE
        return newTab
    }

    fun selectTab(tabId: String) {
        if (_tabs.value.none { it.id == tabId }) return
        if (_secondaryTabId.value != null && _activePane.value == SplitPane.SECONDARY) {
            if (_primaryTabId.value == tabId) {
                _activePane.value = SplitPane.PRIMARY
            } else {
                _secondaryTabId.value = tabId
            }
        } else {
            if (_secondaryTabId.value == tabId) {
                _activePane.value = SplitPane.SECONDARY
            } else {
                _primaryTabId.value = tabId
            }
        }
        _activeOverlay.value = ActiveOverlay.NONE
    }

    fun toggleSplitView() {
        if (_secondaryTabId.value != null) {
            _secondaryTabId.value = null
            _activePane.value = SplitPane.PRIMARY
            showTransientBanner("Split-Screen closed.")
            return
        }
        val currentPrimary = _primaryTabId.value
        val existingOther = _tabs.value.firstOrNull { it.id != currentPrimary }
        val secondId = if (existingOther != null) {
            existingOther.id
        } else {
            val newSecond = BrowserTab(
                id = "tab_split_${UUID.randomUUID().toString().take(8)}",
                title = "Split Tab"
            )
            _tabs.update { it + newSecond }
            newSecond.id
        }
        _secondaryTabId.value = secondId
        _activePane.value = SplitPane.SECONDARY
        _activeOverlay.value = ActiveOverlay.NONE
        showTransientBanner("Split-Screen active — tap either pane to focus.")
    }

    fun setActivePane(pane: SplitPane) {
        if (pane == SplitPane.SECONDARY && _secondaryTabId.value == null) return
        _activePane.value = pane
    }

    fun swapSplitPanes() {
        val secId = _secondaryTabId.value ?: return
        val primId = _primaryTabId.value
        _primaryTabId.value = secId
        _secondaryTabId.value = primId
    }

    fun updateSplitRatio(deltaFraction: Float) {
        _splitRatio.update { (it + deltaFraction).coerceIn(0.25f, 0.75f) }
    }

    fun closeTab(tabId: String, onWebViewDestroy: (String, Boolean) -> Unit) {
        val target = _tabs.value.firstOrNull { it.id == tabId } ?: return
        if (target.isPinned) {
            showTransientBanner("Tab is pinned. Unpin it first to close.")
            return
        }
        autoRefreshJobs.remove(tabId)?.cancel()
        if (!target.isPrivate && target.url.startsWith("http")) {
            _recentlyClosedTabs.update { prev ->
                (listOf(ClosedTabRecord(title = target.title.ifBlank { target.url }, url = target.url)) +
                    prev.filterNot { it.url == target.url }).take(20)
            }
        }
        onWebViewDestroy(target.id, target.isPrivate)
        val remaining = _tabs.value.filterNot { it.id == tabId }
        if (remaining.isEmpty()) {
            val replacement = BrowserTab(id = "tab_home_${UUID.randomUUID().toString().take(8)}")
            _tabs.value = listOf(replacement)
            _primaryTabId.value = replacement.id
            _secondaryTabId.value = null
            _activePane.value = SplitPane.PRIMARY
        } else {
            _tabs.value = remaining
            if (_secondaryTabId.value == tabId) {
                _secondaryTabId.value = null
                _activePane.value = SplitPane.PRIMARY
            }
            if (_primaryTabId.value == tabId) {
                val fallback = remaining.firstOrNull { it.id != _secondaryTabId.value } ?: remaining.last()
                _primaryTabId.value = fallback.id
                if (_secondaryTabId.value == fallback.id) {
                    _secondaryTabId.value = null
                    _activePane.value = SplitPane.PRIMARY
                }
            }
        }
        _detectedVideosByTab.update { it - tabId }
    }

    fun duplicateTab(tabId: String, onLoadUrlInNewTab: (BrowserTab, String) -> Unit) {
        val src = _tabs.value.firstOrNull { it.id == tabId } ?: return
        val dup = createNewTab(isPrivate = src.isPrivate, initialUrl = src.url)
        _tabs.update { list ->
            list.map {
                if (it.id == dup.id) it.copy(
                    title = src.title,
                    zoomPercent = src.zoomPercent,
                    userAgentMode = src.userAgentMode,
                    isDesktopMode = src.isDesktopMode
                ) else it
            }
        }
        if (src.url.startsWith("http")) {
            onLoadUrlInNewTab(dup, src.url)
        }
        showTransientBanner("Duplicated tab.")
    }

    fun togglePinTab(tabId: String) {
        var nowPinned = false
        _tabs.update { list ->
            val mapped = list.map { tab ->
                if (tab.id == tabId) {
                    nowPinned = !tab.isPinned
                    tab.copy(isPinned = nowPinned)
                } else tab
            }
            mapped.sortedByDescending { it.isPinned }
        }
        showTransientBanner(if (nowPinned) "Tab pinned." else "Tab unpinned.")
    }

    fun toggleMuteTab(tabId: String): Boolean {
        var nowMuted = false
        _tabs.update { list ->
            list.map { tab ->
                if (tab.id == tabId) {
                    nowMuted = !tab.isMuted
                    tab.copy(isMuted = nowMuted)
                } else tab
            }
        }
        showTransientBanner(if (nowMuted) "Tab audio muted." else "Tab audio unmuted.")
        return nowMuted
    }

    fun setTabZoom(tabId: String, zoomPercent: Int): Int {
        val clamped = zoomPercent.coerceIn(50, 200)
        _tabs.update { list ->
            list.map { if (it.id == tabId) it.copy(zoomPercent = clamped) else it }
        }
        return clamped
    }

    fun setTabUserAgent(tabId: String, mode: UserAgentMode) {
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(
                    userAgentMode = mode,
                    isDesktopMode = mode == UserAgentMode.DESKTOP || mode == UserAgentMode.FIREFOX
                ) else it
            }
        }
        showTransientBanner("User-Agent set to ${mode.label}.")
    }

    fun setTabAutoRefresh(tabId: String, intervalSec: Int, onTriggerReload: (String) -> Unit) {
        autoRefreshJobs.remove(tabId)?.cancel()
        val safeSec = intervalSec.coerceIn(0, 3600)
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(
                    autoRefreshSec = safeSec,
                    autoRefreshRemaining = safeSec
                ) else it
            }
        }
        if (safeSec <= 0) {
            showTransientBanner("Auto-Refresh turned off.")
            return
        }
        showTransientBanner("Auto-Refresh set to every ${formatIntervalShort(safeSec)}.")
        autoRefreshJobs[tabId] = viewModelScope.launch {
            var remaining = safeSec
            while (isActive) {
                delay(1000L)
                val tabExists = _tabs.value.any { it.id == tabId && it.autoRefreshSec == safeSec }
                if (!tabExists) break
                remaining -= 1
                if (remaining <= 0) {
                    remaining = safeSec
                    onTriggerReload(tabId)
                }
                _tabs.update { list ->
                    list.map {
                        if (it.id == tabId) it.copy(autoRefreshRemaining = remaining) else it
                    }
                }
            }
        }
    }

    private fun formatIntervalShort(sec: Int): String = when {
        sec >= 60 && sec % 60 == 0 -> "${sec / 60}m"
        else -> "${sec}s"
    }

    fun reopenClosedTab(record: ClosedTabRecord? = null, onLoadUrlInNewTab: (BrowserTab, String) -> Unit) {
        val list = _recentlyClosedTabs.value
        val target = record ?: list.firstOrNull()
        if (target == null) {
            showTransientBanner("No recently closed tabs to reopen.")
            return
        }
        _recentlyClosedTabs.update { prev -> prev.filterNot { it.id == target.id } }
        val created = createNewTab(isPrivate = false, initialUrl = target.url)
        onLoadUrlInNewTab(created, target.url)
        showTransientBanner("Reopened \"${target.title.take(36)}\".")
    }

    fun clearClosedTabs() {
        _recentlyClosedTabs.value = emptyList()
        showTransientBanner("Cleared recently closed tabs.")
    }

    fun toggleBookmarkShortcut(title: String, rawUrl: String) {
        val cleanUrl = rawUrl.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) && !cleanUrl.startsWith("https://", ignoreCase = true)) {
            showTransientBanner("Open a webpage first to bookmark it.")
            return
        }
        val existing = shortcuts.value.firstOrNull {
            it.url.trimEnd('/').equals(cleanUrl.trimEnd('/'), ignoreCase = true)
        }
        if (existing != null) {
            deleteShortcut(existing.id)
            showTransientBanner("Removed bookmark \"${existing.title}\".")
        } else {
            val label = title.trim().ifBlank { cleanUrl.toUri().host?.removePrefix("www.") ?: "Bookmark" }.take(36)
            addShortcut(label, cleanUrl, "#06B6D4")
        }
    }

    fun saveWebpageScreenshot(
        bitmap: android.graphics.Bitmap,
        pageTitle: String,
        fullPage: Boolean,
        useJpeg: Boolean = false,
        openPreview: Boolean = true
    ) {
        viewModelScope.launch {
            val tag = if (fullPage) "FullPage" else "Screenshot"
            val base = "${pageTitle.ifBlank { "Webpage" }.take(36)}_$tag"
            videoDownloadEngine.saveImageBitmapToDownloadsAndGallery(
                bitmap = bitmap,
                baseTitle = base,
                useJpeg = useJpeg,
                sourceTag = "velo://screenshot"
            ).onSuccess { done ->
                handleCompletedDownload(done, autoOpenIfPdf = false)
                showTransientBanner("Saved ${if (fullPage) "full-page " else ""}screenshot to Downloads/Velo & Gallery!")
                if (openPreview) {
                    openImageViewer(
                        ImageViewerRequest(
                            title = done.title,
                            source = done.localPath,
                            isContentUri = false
                        )
                    )
                }
            }.onFailure { err ->
                showTransientBanner(err.localizedMessage ?: "Failed to save screenshot.")
            }
        }
    }

    fun saveQrCodeBitmap(bitmap: android.graphics.Bitmap, label: String) {
        viewModelScope.launch {
            val base = "QR_${label.ifBlank { "Link" }.take(32)}"
            videoDownloadEngine.saveImageBitmapToDownloadsAndGallery(
                bitmap = bitmap,
                baseTitle = base,
                useJpeg = false,
                sourceTag = "velo://qrcode"
            ).onSuccess { done ->
                handleCompletedDownload(done, autoOpenIfPdf = false)
                showTransientBanner("QR Code saved to Downloads/Velo & Gallery!")
            }.onFailure { err ->
                showTransientBanner(err.localizedMessage ?: "Failed to save QR code.")
            }
        }
    }

    fun exportClipToTextFile(title: String, body: String) {
        viewModelScope.launch {
            videoDownloadEngine.saveTextDocumentToDownloads(title, body)
                .onSuccess { done ->
                    handleCompletedDownload(done, autoOpenIfPdf = false)
                    showTransientBanner("Exported \"${done.title}.txt\" to Downloads/Velo.")
                }
                .onFailure { err ->
                    showTransientBanner(err.localizedMessage ?: "Failed to export note.")
                }
        }
    }

    fun wipeAllPrivateTabs(onWipePrivateWebViews: (List<String>) -> Unit) {
        val privateIds = _tabs.value.filter { it.isPrivate }.map { it.id }
        if (privateIds.isEmpty()) return
        onWipePrivateWebViews(privateIds)
        val remaining = _tabs.value.filterNot { it.isPrivate }
        if (remaining.isEmpty()) {
            val fresh = BrowserTab(id = "tab_home_${UUID.randomUUID().toString().take(8)}")
            _tabs.value = listOf(fresh)
            _primaryTabId.value = fresh.id
            _secondaryTabId.value = null
            _activePane.value = SplitPane.PRIMARY
        } else {
            _tabs.value = remaining
            if (_secondaryTabId.value in privateIds) {
                _secondaryTabId.value = null
                _activePane.value = SplitPane.PRIMARY
            }
            if (_primaryTabId.value in privateIds) {
                _primaryTabId.value = remaining.last().id
            }
        }
        showTransientBanner("All private tabs, cookies & session storage wiped.")
    }

    fun navigateToHome(tabId: String) {
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(
                    url = "",
                    title = if (it.isPrivate) "Private Tab" else "New Tab",
                    isLoading = false,
                    progress = 0,
                    isShowingOfflineSnapshot = false,
                    insecureUpgradeBlockedUrl = null,
                    focusBlockedHost = null
                ) else it
            }
        }
        _detectedVideosByTab.update { it - tabId }
    }

    fun resolveInputToUrl(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""
        val lower = trimmed.lowercase()
        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            return if (settings.value.httpsOnlyEnabled && lower.startsWith("http://")) {
                "https://" + trimmed.substring(7)
            } else {
                trimmed
            }
        }
        val looksLikeDomain = !trimmed.contains(" ") && trimmed.contains(".") && trimmed.length >= 4
        return if (looksLikeDomain) {
            "https://$trimmed"
        } else {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            settings.value.searchEngine.searchUrlPrefix + encoded
        }
    }

    fun updateTabOnStart(tabId: String, url: String) {
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(
                    url = url,
                    isLoading = true,
                    progress = 15,
                    isSecureHttps = url.startsWith("https://", ignoreCase = true),
                    insecureUpgradeBlockedUrl = null,
                    focusBlockedHost = null,
                    isShowingOfflineSnapshot = false
                ) else it
            }
        }
        _detectedVideosByTab.update { it - tabId }
    }

    fun updateTabProgress(tabId: String, progress: Int) {
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(
                    progress = progress,
                    isLoading = progress in 1..99
                ) else it
            }
        }
    }

    fun updateTabTitle(tabId: String, title: String) {
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(title = title) else it
            }
        }
    }

    fun updateTabOnFinish(
        tabId: String,
        url: String,
        title: String,
        canGoBack: Boolean,
        canGoForward: Boolean
    ) {
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(
                    url = if (url == "about:blank") it.url else url,
                    title = title.ifBlank { it.title },
                    isLoading = false,
                    progress = 100,
                    canGoBack = canGoBack,
                    canGoForward = canGoForward,
                    isSecureHttps = url.startsWith("https://", ignoreCase = true) || it.isShowingOfflineSnapshot
                ) else it
            }
        }
        flushPendingTrackerCounts()
    }

    fun recordTrackerBlocked(tabId: String) {
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(blockedCount = it.blockedCount + 1) else it
            }
        }
        pendingTrackerSyncCount += 1L
        if (pendingTrackerSyncCount >= 5L) {
            flushPendingTrackerCounts()
        }
    }

    fun recordNetworkLog(log: NetworkRequestLog) {
        _networkLogs.update { current ->
            val updated = ArrayList<NetworkRequestLog>(minOf(current.size + 1, MAX_NETWORK_LOGS))
            updated.add(log)
            val takeCount = (MAX_NETWORK_LOGS - 1).coerceAtMost(current.size)
            for (i in 0 until takeCount) {
                updated.add(current[i])
            }
            updated
        }
    }

    fun clearNetworkLogs() {
        _networkLogs.value = emptyList()
    }

    fun toggleCustomBlockedHost(host: String) {
        val clean = host.trim().lowercase().removePrefix("www.")
        if (clean.isBlank()) return
        val currentlyBlocked = customBlockedHosts.value.contains(clean)
        viewModelScope.launch {
            localPrefs.setCustomBlockedHost(clean, blocked = !currentlyBlocked)
            showTransientBanner(
                if (!currentlyBlocked) "Added custom block rule for $clean"
                else "Removed custom block rule for $clean"
            )
        }
    }

    fun recordInsecureHttpIntercepted(tabId: String, originalHttpUrl: String) {
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(insecureUpgradeBlockedUrl = originalHttpUrl) else it
            }
        }
        if (settings.value.notificationsEnabled) {
            notificationManager.notifySecurityAlert(
                title = "HTTPS-Only Shield Active",
                body = "Blocked unencrypted HTTP request to ${originalHttpUrl.toUri().host ?: originalHttpUrl}"
            )
        }
    }

    fun clearInsecureWarning(tabId: String) {
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(insecureUpgradeBlockedUrl = null) else it
            }
        }
    }

    fun toggleDesktopMode(tabId: String): Boolean {
        var newMode = false
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) {
                    newMode = !it.isDesktopMode
                    it.copy(isDesktopMode = newMode)
                } else it
            }
        }
        return newMode
    }

    fun markTabOfflineSnapshot(tabId: String, url: String, title: String) {
        _tabs.update { list ->
            list.map {
                if (it.id == tabId) it.copy(
                    url = url,
                    title = title,
                    isLoading = false,
                    isSecureHttps = true,
                    isShowingOfflineSnapshot = true,
                    focusBlockedHost = null
                ) else it
            }
        }
    }

    fun toggleAllowlistForHost(host: String) {
        val nowAllowlisted = AdBlockerEngine.toggleSiteAllowlist(host)
        _allowlistedVersion.update { it + 1 }
        showTransientBanner(
            if (nowAllowlisted) "Shield paused for $host" else "Ad & Tracker Shield re-enabled for $host"
        )
    }

    private fun flushPendingTrackerCounts() {
        val delta = pendingTrackerSyncCount
        if (delta <= 0L) return
        pendingTrackerSyncCount = 0L
        viewModelScope.launch {
            localPrefs.incrementTrackersBlocked(delta)
            if (currentUserId != null && syncRepository != null) {
                syncRepository.incrementTrackersBlocked(currentUserId, delta)
            }
        }
    }

    // --- FOCUS TIMER & DISTRACTION BLOCKER ---

    fun startFocusSession(durationMinutes: Int) {
        val totalSec = durationMinutes.coerceIn(1, 120) * 60
        focusTimerJob?.cancel()
        _focusState.value = FocusSessionState(
            isActive = true,
            isPaused = false,
            remainingSeconds = totalSec,
            totalSeconds = totalSec,
            blockedAttempts = 0
        )
        focusTimerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                val state = _focusState.value
                if (!state.isActive) break
                if (state.isPaused) continue
                val next = state.remainingSeconds - 1
                if (next <= 0) {
                    _focusState.value = state.copy(isActive = false, isPaused = false, remainingSeconds = 0)
                    clearAllFocusBlockedTabs()
                    showTransientBanner("Focus session complete! Blocked ${state.blockedAttempts} distractions.")
                    if (settings.value.notificationsEnabled) {
                        notificationManager.notifySecurityAlert(
                            title = "Velo Focus Session Complete",
                            body = "Deep-work sprint finished. ${state.blockedAttempts} distraction visits blocked."
                        )
                    }
                    break
                } else {
                    _focusState.value = state.copy(remainingSeconds = next)
                }
            }
        }
        showTransientBanner("Focus Shield started for ${durationMinutes}m.")
    }

    fun togglePauseFocus() {
        _focusState.update { state ->
            if (!state.isActive) state else state.copy(isPaused = !state.isPaused)
        }
    }

    fun stopFocusSession() {
        focusTimerJob?.cancel()
        focusTimerJob = null
        _focusState.value = FocusSessionState(isActive = false, isPaused = false, remainingSeconds = 25 * 60, totalSeconds = 25 * 60)
        clearAllFocusBlockedTabs()
        showTransientBanner("Focus Shield ended.")
    }

    fun addFocusDomain(domain: String) {
        viewModelScope.launch {
            localPrefs.addFocusDomain(domain)
        }
    }

    fun removeFocusDomain(domain: String) {
        viewModelScope.launch {
            localPrefs.removeFocusDomain(domain)
        }
    }

    fun recordFocusDistractionBlocked(tabId: String, host: String) {
        _focusState.update { it.copy(blockedAttempts = it.blockedAttempts + 1) }
        _tabs.update { list ->
            list.map { tab ->
                if (tab.id == tabId) tab.copy(
                    isLoading = false,
                    progress = 0,
                    focusBlockedHost = host
                ) else tab
            }
        }
    }

    fun clearFocusBlocked(tabId: String) {
        _tabs.update { list ->
            list.map { if (it.id == tabId) it.copy(focusBlockedHost = null) else it }
        }
    }

    private fun clearAllFocusBlockedTabs() {
        _tabs.update { list ->
            list.map { if (it.focusBlockedHost != null) it.copy(focusBlockedHost = null) else it }
        }
    }

    // --- READER MODE ---

    fun setReaderArticle(article: ReaderArticle) {
        _readerArticle.value = article
        _activeOverlay.value = ActiveOverlay.READER_MODE
    }

    fun clearReaderArticle() {
        _readerArticle.value = null
        if (_activeOverlay.value == ActiveOverlay.READER_MODE) {
            _activeOverlay.value = ActiveOverlay.NONE
        }
    }

    // --- FIND IN PAGE ---

    fun openFindInPage() {
        _activeOverlay.value = ActiveOverlay.NONE
        _findState.update { it.copy(isOpen = true) }
    }

    fun updateFindQuery(query: String) {
        _findState.update { it.copy(query = query) }
    }

    fun updateFindResults(activeMatch: Int, totalMatches: Int) {
        _findState.update { it.copy(activeMatch = activeMatch, totalMatches = totalMatches) }
    }

    fun closeFindInPage() {
        _findState.value = FindInPageState()
    }

    // --- PAGE SCRATCHPAD & WEB CLIPPER ---

    fun saveScratchpadClip(
        existingId: String?,
        title: String,
        sourceUrl: String,
        content: String,
        tag: String
    ) {
        val cleanContent = content.trim()
        if (cleanContent.isBlank()) {
            showTransientBanner("Add note content before saving.")
            return
        }
        val cleanTitle = title.trim().ifBlank {
            sourceUrl.toUri().host?.removePrefix("www.") ?: "Quick Note"
        }.take(100)
        val cleanTag = tag.trim().ifBlank { "Research" }.take(28)
        viewModelScope.launch {
            scratchpadClipDao.upsert(
                ScratchpadClipEntity(
                    id = existingId ?: "clip_${UUID.randomUUID().toString().take(10)}",
                    title = cleanTitle,
                    sourceUrl = sourceUrl.trim().take(400),
                    content = cleanContent.take(3000),
                    tag = cleanTag,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            showTransientBanner("Saved clip \"$cleanTitle\" to Scratchpad.")
        }
    }

    fun deleteScratchpadClip(clipId: String) {
        viewModelScope.launch {
            scratchpadClipDao.deleteById(clipId)
            showTransientBanner("Clip deleted from Scratchpad.")
        }
    }

    // --- CUSTOMIZABLE HOMEPAGE SHORTCUTS (LOCAL-FIRST + OPTIONAL E2EE CLOUD SYNC) ---

    fun addShortcut(title: String, rawUrl: String, accentHex: String = "#2DD4BF") {
        val cleanTitle = title.trim().take(48)
        val normalizedUrl = resolveInputToUrl(rawUrl)
        if (cleanTitle.isBlank() || normalizedUrl.isBlank()) {
            showTransientBanner("Enter a valid shortcut title and web address.")
            return
        }
        viewModelScope.launch {
            val nextIndex = (shortcuts.value.maxOfOrNull { it.orderIndex } ?: -1) + 1
            val uid = currentUserId
            val repo = syncRepository
            val key = _vaultKey.value

            if (uid != null && repo != null && key != null) {
                val payloadJson = JSONObject().apply {
                    put("title", cleanTitle)
                    put("url", normalizedUrl)
                    put("accentHex", accentHex)
                }.toString()
                val env = withContext(Dispatchers.Default) {
                    E2EECryptoEngine.encrypt(payloadJson, key)
                }
                val res = repo.addShortcut(uid, env.ciphertextBase64, env.ivBase64, nextIndex)
                if (res.isSuccess) {
                    showTransientBanner("Shortcut \"$cleanTitle\" encrypted & synced.")
                } else {
                    showTransientBanner("Failed to sync shortcut.")
                }
            } else {
                localShortcutDao.upsert(
                    LocalShortcutEntity(
                        id = "local_${UUID.randomUUID().toString().take(10)}",
                        title = cleanTitle,
                        url = normalizedUrl,
                        accentHex = accentHex,
                        orderIndex = nextIndex
                    )
                )
                showTransientBanner("Shortcut \"$cleanTitle\" saved on device.")
            }
        }
    }

    fun deleteShortcut(shortcutId: String) {
        viewModelScope.launch {
            if (currentUserId != null && syncRepository != null && _vaultKey.value != null && !shortcutId.startsWith("local_")) {
                syncRepository.deleteShortcut(currentUserId, shortcutId)
            } else {
                localShortcutDao.deleteById(shortcutId)
            }
        }
    }

    // --- E2EE PASSWORD VAULT (REQUIRES SIGNED-IN & UNLOCKED VAULT) ---

    fun saveVaultCredential(
        existingId: String?,
        siteName: String,
        siteUrl: String,
        username: String,
        password: String,
        notes: String
    ) {
        val uid = currentUserId ?: return
        val repo = syncRepository ?: return
        val key = _vaultKey.value ?: return
        if (siteName.isBlank() || username.isBlank() || password.isBlank()) {
            showTransientBanner("Site name, username, and password are required.")
            return
        }
        viewModelScope.launch {
            val payloadJson = JSONObject().apply {
                put("siteName", siteName.trim().take(120))
                put("siteUrl", siteUrl.trim().take(300))
                put("username", username.trim().take(160))
                put("password", password.take(256))
                put("notes", notes.trim().take(500))
            }.toString()
            val env = withContext(Dispatchers.Default) {
                E2EECryptoEngine.encryptMultiLayer(payloadJson, key)
            }
            val result = if (existingId.isNullOrBlank()) {
                repo.addVaultItem(uid, env.ciphertextBase64, env.ivBase64)
            } else {
                repo.updateVaultItem(uid, existingId, env.ciphertextBase64, env.ivBase64)
            }
            if (result.isSuccess) {
                showTransientBanner("Password sealed with 3-Layer E2EE (AES-GCM + HKDF + HMAC).")
                if (settings.value.notificationsEnabled) {
                    notificationManager.notifySyncUpdate("3-Layer encrypted vault synced for ${siteName.trim()}")
                }
            } else {
                showTransientBanner("Could not sync vault entry.")
            }
        }
    }

    fun deleteVaultCredential(itemId: String) {
        val uid = currentUserId ?: return
        val repo = syncRepository ?: return
        viewModelScope.launch {
            val res = repo.deleteVaultItem(uid, itemId)
            if (res.isSuccess) showTransientBanner("Credential removed from vault.")
        }
    }

    fun matchingCredentialsForUrl(url: String): List<VaultCredential> {
        val currentHost = try {
            url.toUri().host?.lowercase()?.removePrefix("www.").orEmpty()
        } catch (_: Exception) {
            ""
        }
        if (currentHost.isBlank()) return emptyList()
        return vaultCredentials.value.filter { cred ->
            val credHost = try {
                val target = if (cred.siteUrl.startsWith("http")) cred.siteUrl else "https://${cred.siteUrl}"
                target.toUri().host?.lowercase()?.removePrefix("www.").orEmpty()
            } catch (_: Exception) {
                cred.siteUrl.lowercase()
            }
            credHost.isNotBlank() && (currentHost == credHost || currentHost.endsWith(".$credHost") || credHost.endsWith(".$currentHost"))
        }
    }

    // --- OFFLINE READING & CACHED PAGES (WORKS LOCALLY + OPTIONAL E2EE CLOUD SYNC) ---

    fun saveCurrentPageForOffline(url: String, fallbackTitle: String) {
        if (url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
            showTransientBanner("Open a webpage first to save it for offline reading.")
            return
        }
        viewModelScope.launch {
            _isSavingOffline.value = true
            try {
                val archiveResult = offlineArchiver.archiveUrl(url, fallbackTitle)
                val archived = archiveResult.getOrElse { err ->
                    showTransientBanner("Offline save failed: ${err.localizedMessage ?: "Network error"}")
                    return@launch
                }

                val urlHash = E2EECryptoEngine.sha256Hex(archived.normalizedUrl.lowercase())
                val kb = (archived.byteSize / 1024L).coerceAtLeast(1L)
                val uid = currentUserId
                val repo = syncRepository
                val key = _vaultKey.value

                if (uid != null && repo != null && key != null) {
                    val (htmlEnv, metaEnv) = withContext(Dispatchers.Default) {
                        val hEnv = E2EECryptoEngine.encrypt(archived.htmlContent, key)
                        val metaJson = JSONObject().apply {
                            put("title", archived.title)
                            put("url", archived.normalizedUrl)
                            put("excerpt", archived.excerpt)
                            put("cachedByteSize", archived.byteSize)
                        }.toString()
                        val mEnv = E2EECryptoEngine.encrypt(metaJson, key)
                        hEnv to mEnv
                    }
                    cachedPageDao.upsert(
                        CachedPageEntity(
                            urlHash = urlHash,
                            userId = uid,
                            title = archived.title,
                            url = archived.normalizedUrl,
                            excerpt = archived.excerpt,
                            encryptedHtml = htmlEnv.ciphertextBase64,
                            iv = htmlEnv.ivBase64,
                            isEncrypted = true,
                            byteSize = archived.byteSize
                        )
                    )
                    val syncRes = repo.upsertReadingPage(
                        userId = uid,
                        urlHash = urlHash,
                        encryptedPayload = metaEnv.ciphertextBase64,
                        iv = metaEnv.ivBase64
                    )
                    if (syncRes.isSuccess) {
                        showTransientBanner("Cached offline (${kb} KB) & synced across devices.")
                        if (settings.value.notificationsEnabled) {
                            notificationManager.notifyOfflinePageCached(archived.title, kb)
                        }
                    } else {
                        showTransientBanner("Cached locally (${kb} KB). Cloud sync will retry online.")
                    }
                } else {
                    cachedPageDao.upsert(
                        CachedPageEntity(
                            urlHash = urlHash,
                            userId = localOwnerId,
                            title = archived.title,
                            url = archived.normalizedUrl,
                            excerpt = archived.excerpt,
                            encryptedHtml = archived.htmlContent,
                            iv = "",
                            isEncrypted = false,
                            byteSize = archived.byteSize
                        )
                    )
                    showTransientBanner("Saved offline on device (${kb} KB).")
                    if (settings.value.notificationsEnabled) {
                        notificationManager.notifyOfflinePageCached(archived.title, kb)
                    }
                }
            } finally {
                _isSavingOffline.value = false
            }
        }
    }

    fun cacheSyncedPageLocally(item: ReadingListItem) {
        saveCurrentPageForOffline(item.url, item.title)
    }

    fun openOfflineReader(item: ReadingListItem) {
        viewModelScope.launch {
            val cached = cachedPageDao.getByUrlHash(localOwnerId, item.urlHash)
            if (cached == null) {
                showTransientBanner("Not cached on this device yet. Tap Download while online.")
                return@launch
            }
            val html = if (cached.isEncrypted) {
                val key = _vaultKey.value
                if (key == null) {
                    showTransientBanner("Unlock your E2EE Vault in Settings to read encrypted snapshots.")
                    return@launch
                }
                withContext(Dispatchers.Default) {
                    try {
                        E2EECryptoEngine.decrypt(cached.encryptedHtml, cached.iv, key)
                    } catch (_: Exception) {
                        null
                    }
                }
            } else {
                cached.encryptedHtml
            }

            if (html == null) {
                showTransientBanner("Failed to open local cached page.")
                return@launch
            }
            val readableText = withContext(Dispatchers.Default) {
                offlineArchiver.extractReadableExcerpt(html)
            }
            _offlineReaderState.value = DecryptedOfflineReaderState(
                item = item,
                htmlContent = html,
                readableText = readableText
            )
        }
    }

    fun closeOfflineReader() {
        _offlineReaderState.value = null
    }

    fun toggleReadingArchived(item: ReadingListItem) {
        viewModelScope.launch {
            cachedPageDao.updateArchived(localOwnerId, item.urlHash, !item.archived)
            if (currentUserId != null && syncRepository != null && item.id != item.urlHash) {
                syncRepository.toggleReadingArchive(currentUserId, item.id, !item.archived)
            }
        }
    }

    fun deleteReadingPage(item: ReadingListItem) {
        viewModelScope.launch {
            cachedPageDao.deleteByUrlHash(localOwnerId, item.urlHash)
            if (currentUserId != null && syncRepository != null && item.id != item.urlHash) {
                syncRepository.deleteReadingPage(currentUserId, item.id)
            }
            showTransientBanner("Removed \"${item.title}\" from offline reading list.")
        }
    }

    // --- PREFERENCES (LOCAL DATASTORE + OPTIONAL FIRESTORE SYNC) ---

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            localPrefs.setThemeMode(mode)
            if (currentUserId != null && syncRepository != null) {
                syncRepository.updatePreferenceField(currentUserId, "themeMode", mode.name)
            }
        }
    }

    fun setAdBlockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            localPrefs.setAdBlockEnabled(enabled)
            if (currentUserId != null && syncRepository != null) {
                syncRepository.updatePreferenceField(currentUserId, "adBlockEnabled", enabled)
            }
        }
    }

    fun setHttpsOnlyEnabled(enabled: Boolean) {
        viewModelScope.launch {
            localPrefs.setHttpsOnlyEnabled(enabled)
            if (currentUserId != null && syncRepository != null) {
                syncRepository.updatePreferenceField(currentUserId, "httpsOnlyEnabled", enabled)
            }
        }
    }

    fun setDarkWebPagesEnabled(enabled: Boolean) {
        viewModelScope.launch {
            localPrefs.setDarkWebPagesEnabled(enabled)
            if (currentUserId != null && syncRepository != null) {
                syncRepository.updatePreferenceField(currentUserId, "darkWebPagesEnabled", enabled)
            }
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            localPrefs.setNotificationsEnabled(enabled)
            if (currentUserId != null && syncRepository != null) {
                syncRepository.updatePreferenceField(currentUserId, "notificationsEnabled", enabled)
            }
        }
    }

    fun setSearchEngine(engine: SearchEngine) {
        viewModelScope.launch {
            localPrefs.setSearchEngine(engine)
            if (currentUserId != null && syncRepository != null) {
                syncRepository.updatePreferenceField(currentUserId, "searchEngine", engine.name)
            }
        }
    }

    fun sendTestSecurityNotification() {
        notificationManager.notifySecurityAlert(
            title = "Velo Privacy Shield Active",
            body = "Privacy shield verified • ${settings.value.trackersBlockedTotal} trackers blocked."
        )
        showTransientBanner("Real-time security alert dispatched.")
    }

    // --- DECRYPTION HELPERS ---

    private fun decryptShortcut(doc: ShortcutDoc, key: SecretKey): ShortcutItem? {
        return try {
            val json = JSONObject(E2EECryptoEngine.decrypt(doc.encryptedPayload, doc.iv, key))
            ShortcutItem(
                id = doc.id,
                title = json.optString("title", "Shortcut"),
                url = json.optString("url", "https://duckduckgo.com"),
                accentHex = json.optString("accentHex", "#2DD4BF"),
                orderIndex = doc.orderIndex.toInt()
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun decryptVaultItem(doc: VaultItemDoc, key: SecretKey): VaultCredential? {
        return try {
            val json = JSONObject(E2EECryptoEngine.decryptAuto(doc.encryptedPayload, doc.iv, key))
            val ts = (doc.updatedAt ?: doc.createdAt ?: Timestamp.now()).toDate().time
            VaultCredential(
                id = doc.id,
                siteName = json.optString("siteName", "Account"),
                siteUrl = json.optString("siteUrl", ""),
                username = json.optString("username", ""),
                password = json.optString("password", ""),
                notes = json.optString("notes", ""),
                updatedAtMillis = ts
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun decryptReadingPage(
        doc: ReadingPageDoc,
        key: SecretKey,
        localCache: CachedPageEntity?
    ): ReadingListItem? {
        return try {
            val json = JSONObject(E2EECryptoEngine.decrypt(doc.encryptedPayload, doc.iv, key))
            val ts = (doc.updatedAt ?: doc.createdAt ?: Timestamp.now()).toDate().time
            ReadingListItem(
                id = doc.id,
                urlHash = doc.urlHash,
                title = json.optString("title", "Saved Page"),
                url = json.optString("url", ""),
                excerpt = json.optString("excerpt", ""),
                cachedByteSize = localCache?.byteSize ?: json.optLong("cachedByteSize", 0L),
                archived = doc.archived,
                isCachedLocally = localCache != null,
                savedAtMillis = ts
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? {
        return generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
    }

    // --- VIDEO DETECTOR, DOWNLOADER & PLAYER ---

    fun recordDetectedVideo(tabId: String, media: DetectedVideoMedia) {
        val cleanUrl = media.url.trim()
        if (cleanUrl.isBlank()) return
        _detectedVideosByTab.update { currentMap ->
            val list = currentMap[tabId].orEmpty().toMutableList()
            val existingIdx = list.indexOfFirst { it.url == cleanUrl }
            if (existingIdx >= 0) {
                val old = list[existingIdx]
                list[existingIdx] = old.copy(
                    title = media.title.ifBlank { old.title },
                    fileName = media.fileName.ifBlank { old.fileName },
                    mimeType = media.mimeType.ifBlank { old.mimeType },
                    byteSize = if (media.byteSize > 0L) media.byteSize else old.byteSize,
                    qualityLabel = if (media.qualityLabel != "Auto") media.qualityLabel else old.qualityLabel,
                    isAudio = media.isAudio || old.isAudio,
                    isPlaying = media.isPlaying || old.isPlaying,
                    hlsVariants = if (media.hlsVariants.isNotEmpty()) media.hlsVariants else old.hlsVariants,
                    metadataProbed = media.metadataProbed || old.metadataProbed
                )
            } else {
                list.add(0, media)
                if (list.size > 20) {
                    list.removeAt(list.lastIndex)
                }
            }
            currentMap + (tabId to list)
        }

        // Proactively probe filename, exact quality, file size, MIME type, and HLS variants
        val probeKey = "$tabId::$cleanUrl"
        if (!media.metadataProbed && probedStreamUrls.add(probeKey)) {
            val referer = tabs.value.firstOrNull { it.id == tabId }?.url?.takeIf { it.startsWith("http") }
            viewModelScope.launch {
                val probed = videoDownloadEngine.probeStreamMetadata(
                    rawUrl = cleanUrl,
                    referer = referer
                ) ?: return@launch
                _detectedVideosByTab.update { currentMap ->
                    val list = currentMap[tabId].orEmpty().toMutableList()
                    val idx = list.indexOfFirst { it.url == cleanUrl }
                    if (idx >= 0) {
                        val old = list[idx]
                        val cleanTitle = probed.fileName
                            .substringBeforeLast('.')
                            .replace('_', ' ')
                            .trim()
                            .takeIf { it.length >= 3 && !it.equals("master", true) && !it.equals("index", true) && !it.equals("playlist", true) }
                            ?: old.title
                        val resolvedQuality = when {
                            probed.hlsVariants.isNotEmpty() -> probed.hlsVariants.first().qualityLabel
                            old.qualityLabel !in setOf("", "Auto", "Stream") -> old.qualityLabel
                            else -> probed.qualityLabel
                        }
                        list[idx] = old.copy(
                            title = cleanTitle,
                            fileName = probed.fileName.ifBlank { old.fileName },
                            formatLabel = probed.formatLabel.ifBlank { old.formatLabel },
                            mimeType = probed.mimeType.ifBlank { old.mimeType },
                            qualityLabel = resolvedQuality,
                            byteSize = if (probed.byteSize > 0L) probed.byteSize else old.byteSize,
                            isAudio = probed.isAudio || old.isAudio,
                            hlsVariants = probed.hlsVariants.ifEmpty { old.hlsVariants },
                            metadataProbed = true
                        )
                    }
                    currentMap + (tabId to list)
                }
            }
        }
    }

    fun recordDetectedImages(tabId: String, images: List<DetectedImageMedia>) {
        _detectedImagesByTab.update { currentMap ->
            currentMap + (tabId to images)
        }
    }

    fun startVideoDownload(url: String, title: String, qualityLabel: String = "HD") {
        startWebFileDownload(
            url = url,
            suggestedTitle = title,
            qualityLabel = qualityLabel,
            userAgent = "",
            contentDisposition = "",
            mimeType = "",
            referer = activeTab.value.url.takeIf { it.startsWith("http") },
            autoOpenIfPdf = false
        )
    }

    fun enqueueSystemDownload(url: String, title: String = "", mimeType: String = "") {
        enqueueTrackedSystemDownload(
            url = url,
            suggestedTitle = title,
            qualityLabel = "File",
            userAgent = "",
            contentDisposition = "",
            mimeType = mimeType,
            referer = activeTab.value.url.takeIf { it.startsWith("http") },
            autoOpenIfPdf = false,
            fallbackToInApp = false
        )
    }

    fun downloadImageInFormat(
        imageUrl: String,
        title: String,
        format: ImageDownloadFormat,
        referer: String? = null
    ) {
        val cleanUrl = imageUrl.trim()
        if (cleanUrl.isBlank()) return
        val displayTitle = title.trim().ifBlank { VideoDownloadEngine.deriveTitleFromUrl(cleanUrl) }
        val transferId = "img_${UUID.randomUUID().toString().take(8)}"
        upsertActiveDownload(
            ActiveDownloadProgress(
                transferId = transferId,
                url = cleanUrl,
                title = "$displayTitle (${format.label})",
                downloadedBytes = 0L,
                totalBytes = -1L,
                mimeType = format.mimeType,
                status = DownloadTransferStatus.RUNNING,
                statusDetail = "Converting full-size image (${format.label})",
                isSystemManaged = false
            )
        )
        showTransientBanner("Downloading full-size image as ${format.label}...")
        viewModelScope.launch {
            val result = videoDownloadEngine.downloadImageInFormat(
                rawUrl = cleanUrl,
                title = displayTitle,
                targetFormat = format,
                referer = referer ?: activeTab.value.url.takeIf { it.startsWith("http") }
            )
            removeActiveDownload(transferId)
            result.onSuccess { done ->
                handleCompletedDownload(done, autoOpenIfPdf = false)
            }.onFailure { err ->
                showTransientBanner(err.localizedMessage ?: "Image download failed.")
            }
        }
    }

    fun shareDownloadedItem(item: DownloadedMediaItem) {
        val res = if (item.localPath.startsWith("content://", ignoreCase = true)) {
            VeloFileSharing.shareContentUri(
                context = appContext,
                contentUri = item.localPath.toUri(),
                mimeType = item.mimeType,
                title = item.title
            )
        } else {
            val file = java.io.File(item.localPath)
            VeloFileSharing.shareFile(
                context = appContext,
                file = file,
                mimeType = item.mimeType,
                title = item.title
            )
        }
        res.onFailure { err ->
            showTransientBanner(err.localizedMessage ?: "Unable to share \"${item.title}\".")
        }
    }

    fun hideDownloadedItemInVault(item: DownloadedMediaItem) {
        val lowerMime = item.mimeType.lowercase()
        val fmt = item.formatLabel.uppercase()
        val mediaType = when {
            lowerMime == "application/pdf" || fmt == "PDF" -> SecretMediaType.PDF
            lowerMime.startsWith("image/") || fmt in setOf("PNG", "JPG", "JPEG", "WEBP", "GIF", "BMP", "AVIF", "IMAGE") -> SecretMediaType.IMAGE
            lowerMime.startsWith("audio/") || fmt in setOf("MP3", "M4A", "WAV", "OGG", "FLAC", "AAC", "OPUS", "AUDIO") -> SecretMediaType.AUDIO
            else -> SecretMediaType.VIDEO
        }
        if (item.localPath.startsWith("content://", ignoreCase = true)) {
            hideUrisInSecretVault(listOf(item.localPath.toUri()), mediaType)
        } else {
            hideLocalFileInSecretVault(
                filePath = item.localPath,
                displayName = item.title,
                type = mediaType,
                mimeType = item.mimeType,
                onOriginalHidden = { deleteDownloadedMedia(item) }
            )
        }
    }

    fun startWebFileDownload(
        url: String,
        suggestedTitle: String = "",
        qualityLabel: String = "File",
        userAgent: String = "",
        contentDisposition: String = "",
        mimeType: String = "",
        referer: String? = null,
        autoOpenIfPdf: Boolean = true
    ) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) && !cleanUrl.startsWith("https://", ignoreCase = true)) {
            showTransientBanner("Enter a valid HTTP or HTTPS download URL.")
            return
        }
        if (VideoDownloadEngine.isRestrictedVideoHost(cleanUrl)) {
            showTransientBanner("YouTube restricts third-party video downloads. Use Velo Downloader for direct files, images, and open web streams.")
            return
        }

        val isHls = cleanUrl.substringBefore('?').substringBefore('#').lowercase().endsWith(".m3u8") ||
            mimeType.lowercase().contains("mpegurl")

        if (!isHls) {
            enqueueTrackedSystemDownload(
                url = cleanUrl,
                suggestedTitle = suggestedTitle,
                qualityLabel = qualityLabel,
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                mimeType = mimeType,
                referer = referer,
                autoOpenIfPdf = autoOpenIfPdf,
                fallbackToInApp = true
            )
            return
        }

        startInAppStreamingDownload(
            cleanUrl = cleanUrl,
            suggestedTitle = suggestedTitle,
            qualityLabel = qualityLabel,
            userAgent = userAgent,
            contentDisposition = contentDisposition,
            mimeType = mimeType,
            referer = referer,
            autoOpenIfPdf = autoOpenIfPdf
        )
    }

    fun downloadAllDetectedMedia(
        videos: List<DetectedVideoMedia>,
        images: List<DetectedImageMedia> = emptyList(),
        referer: String? = null
    ) {
        val effectiveReferer = referer ?: activeTab.value.url.takeIf { it.startsWith("http") }
        val seenUrls = LinkedHashSet<String>()
        var queuedSystemCount = 0
        var queuedHlsCount = 0
        var skippedRestrictedCount = 0

        // Queue all detected video & audio streams simultaneously (images are intentionally excluded from Video Downloader)
        for (video in videos) {
            val cleanUrl = video.url.trim()
            if (cleanUrl.isBlank() || !seenUrls.add(cleanUrl)) continue
            if (VideoDownloadEngine.isRestrictedVideoHost(cleanUrl)) {
                skippedRestrictedCount++
                continue
            }
            if (!cleanUrl.startsWith("http://", ignoreCase = true) && !cleanUrl.startsWith("https://", ignoreCase = true)) {
                continue
            }
            val isHls = cleanUrl.substringBefore('?').substringBefore('#').lowercase().endsWith(".m3u8") ||
                video.formatLabel.equals("HLS", ignoreCase = true) ||
                video.mimeType.lowercase().contains("mpegurl")
            if (isHls) {
                queuedHlsCount++
                startInAppStreamingDownload(
                    cleanUrl = cleanUrl,
                    suggestedTitle = video.title,
                    qualityLabel = video.qualityLabel.ifBlank { "HLS" },
                    userAgent = "",
                    contentDisposition = "",
                    mimeType = "application/vnd.apple.mpegurl",
                    referer = effectiveReferer,
                    autoOpenIfPdf = false,
                    silentBanner = true
                )
                continue
            }
            val enqueued = enqueueTrackedSystemDownload(
                url = cleanUrl,
                suggestedTitle = video.fileName.ifBlank { video.title },
                qualityLabel = video.qualityLabel.ifBlank { video.formatLabel.ifBlank { if (video.isAudio) "Audio" else "Video" } },
                userAgent = "",
                contentDisposition = "",
                mimeType = video.mimeType.ifBlank { VideoDownloadEngine.inferFormatAndMime(cleanUrl, "").second },
                referer = effectiveReferer,
                autoOpenIfPdf = false,
                fallbackToInApp = true,
                silentBanner = true
            )
            if (enqueued) queuedSystemCount++
        }

        val totalQueued = queuedSystemCount + queuedHlsCount
        when {
            totalQueued > 0 -> {
                val skipNote = if (skippedRestrictedCount > 0) " ($skippedRestrictedCount DRM/restricted skipped)" else ""
                showTransientBanner("Queued $totalQueued video/audio stream(s) simultaneously$skipNote.")
            }
            skippedRestrictedCount > 0 -> {
                showTransientBanner("Detected videos are on DRM-restricted hosts and cannot be downloaded.")
            }
            else -> {
                showTransientBanner("No downloadable video or audio streams detected on this page.")
            }
        }
    }

    private fun enqueueTrackedSystemDownload(
        url: String,
        suggestedTitle: String,
        qualityLabel: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        referer: String?,
        autoOpenIfPdf: Boolean,
        fallbackToInApp: Boolean,
        silentBanner: Boolean = false
    ): Boolean {
        val result = systemDownloadManager.enqueueSystemDownload(
            url = url,
            suggestedFileName = suggestedTitle,
            contentDisposition = contentDisposition,
            mimeType = mimeType,
            referer = referer,
            userAgent = userAgent
        )
        var succeeded = false
        result.onSuccess { enq ->
            succeeded = true
            val transferId = "dm_${enq.downloadId}"
            val meta = TrackedSystemDownload(
                downloadId = enq.downloadId,
                url = url,
                title = enq.fileName.substringBeforeLast('.').ifBlank { enq.fileName },
                mimeType = enq.mimeType,
                qualityLabel = qualityLabel.ifBlank { "File" },
                referer = referer,
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                fallbackToInApp = fallbackToInApp,
                autoOpenIfPdf = autoOpenIfPdf,
                savedToPublicDownloads = enq.savedToPublicDownloads
            )
            trackedSystemDownloads[enq.downloadId] = meta
            upsertActiveDownload(
                ActiveDownloadProgress(
                    transferId = transferId,
                    url = url,
                    title = enq.fileName,
                    downloadedBytes = 0L,
                    totalBytes = -1L,
                    mimeType = enq.mimeType,
                    systemDownloadId = enq.downloadId,
                    status = DownloadTransferStatus.QUEUED,
                    statusDetail = "Queued in Android DownloadManager",
                    isSystemManaged = true
                )
            )
            ensureSystemDownloadPollerRunning()
            if (!silentBanner) {
                val destNote = if (enq.savedToPublicDownloads) "Downloads" else "Velo Downloads"
                showTransientBanner("Downloading \"${enq.fileName}\" to $destNote...")
            }
        }.onFailure { err ->
            if (fallbackToInApp && !VideoDownloadEngine.isRestrictedVideoHost(url)) {
                succeeded = true
                startInAppStreamingDownload(
                    cleanUrl = url,
                    suggestedTitle = suggestedTitle,
                    qualityLabel = qualityLabel,
                    userAgent = userAgent,
                    contentDisposition = contentDisposition,
                    mimeType = mimeType,
                    referer = referer,
                    autoOpenIfPdf = autoOpenIfPdf,
                    silentBanner = silentBanner
                )
            } else if (!silentBanner) {
                showTransientBanner(err.localizedMessage ?: "Unable to start download.")
            }
        }
        return succeeded
    }

    private fun startInAppStreamingDownload(
        cleanUrl: String,
        suggestedTitle: String,
        qualityLabel: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        referer: String?,
        autoOpenIfPdf: Boolean,
        silentBanner: Boolean = false
    ) {
        val transferId = "app_${UUID.randomUUID().toString().take(8)}"
        val displayTitle = suggestedTitle.trim().ifBlank { VideoDownloadEngine.deriveTitleFromUrl(cleanUrl) }
        upsertActiveDownload(
            ActiveDownloadProgress(
                transferId = transferId,
                url = cleanUrl,
                title = displayTitle,
                downloadedBytes = 0L,
                totalBytes = -1L,
                mimeType = mimeType,
                status = DownloadTransferStatus.RUNNING,
                statusDetail = "Downloading via Velo Stream Engine",
                isSystemManaged = false
            )
        )
        if (!silentBanner) {
            showTransientBanner("Downloading \"$displayTitle\"...")
        }
        val job = viewModelScope.launch {
            val result = videoDownloadEngine.downloadAnyFile(
                rawUrl = cleanUrl,
                suggestedTitle = suggestedTitle,
                qualityLabel = qualityLabel,
                contentDisposition = contentDisposition,
                hintMimeType = mimeType,
                referer = referer,
                userAgent = userAgent,
                transferId = transferId,
                onProgress = { downloaded, total ->
                    upsertActiveDownload(
                        ActiveDownloadProgress(
                            transferId = transferId,
                            url = cleanUrl,
                            title = displayTitle,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                            mimeType = mimeType,
                            status = DownloadTransferStatus.RUNNING,
                            statusDetail = "Streaming directly to Downloads/Velo",
                            isSystemManaged = false
                        )
                    )
                }
            )
            inAppDownloadJobs.remove(transferId)
            result.onSuccess { done ->
                removeActiveDownload(transferId)
                handleCompletedDownload(done, autoOpenIfPdf = autoOpenIfPdf)
            }.onFailure { err ->
                if (err is CancellationException) {
                    removeActiveDownload(transferId)
                } else {
                    upsertActiveDownload(
                        ActiveDownloadProgress(
                            transferId = transferId,
                            url = cleanUrl,
                            title = displayTitle,
                            downloadedBytes = 0L,
                            totalBytes = -1L,
                            mimeType = mimeType,
                            status = DownloadTransferStatus.FAILED,
                            statusDetail = err.localizedMessage ?: "Stream download failed",
                            isSystemManaged = false
                        )
                    )
                    showTransientBanner(err.localizedMessage ?: "Download failed.")
                }
            }
        }
        inAppDownloadJobs[transferId] = job
    }

    private fun ensureSystemDownloadPollerRunning() {
        if (systemDownloadPollJob?.isActive == true) return
        systemDownloadPollJob = viewModelScope.launch {
            while (isActive && trackedSystemDownloads.isNotEmpty()) {
                val trackedSnapshot = trackedSystemDownloads.values.toList()
                val ids = trackedSnapshot.map { it.downloadId }
                val statuses = withContext(Dispatchers.IO) {
                    systemDownloadManager.queryDownloadStatuses(ids)
                }

                for (meta in trackedSnapshot) {
                    val st = statuses[meta.downloadId]
                    val transferId = "dm_${meta.downloadId}"
                    if (st == null) {
                        // Removed externally in Android's system UI
                        trackedSystemDownloads.remove(meta.downloadId)
                        removeActiveDownload(transferId)
                        continue
                    }
                    when (st.status) {
                        DownloadTransferStatus.SUCCESSFUL -> {
                            finalizeSystemDownload(meta, st)
                        }
                        DownloadTransferStatus.FAILED -> {
                            markSystemDownloadFailed(meta, st.reasonMessage)
                        }
                        DownloadTransferStatus.QUEUED,
                        DownloadTransferStatus.RUNNING,
                        DownloadTransferStatus.PAUSED -> {
                            upsertActiveDownload(
                                ActiveDownloadProgress(
                                    transferId = transferId,
                                    url = meta.url,
                                    title = st.title.ifBlank { meta.title },
                                    downloadedBytes = st.bytesDownloaded,
                                    totalBytes = st.totalBytes,
                                    mimeType = st.mimeType.ifBlank { meta.mimeType },
                                    systemDownloadId = meta.downloadId,
                                    status = st.status,
                                    statusDetail = st.reasonMessage,
                                    isSystemManaged = true
                                )
                            )
                        }
                    }
                }
                if (trackedSystemDownloads.isNotEmpty()) {
                    delay(500L)
                }
            }
        }
    }

    private suspend fun finalizeSystemDownload(
        meta: TrackedSystemDownload,
        status: com.example.media.SystemDownloadStatus
    ) {
        if (!finalizedSystemDownloadIds.add(meta.downloadId)) return
        trackedSystemDownloads.remove(meta.downloadId)
        removeActiveDownload("dm_${meta.downloadId}")

        val resolvedTitle = status.title.ifBlank { meta.title }
        val cleanDisplayTitle = resolvedTitle.substringBeforeLast('.').trim().ifBlank { resolvedTitle }
        val effectiveMime = status.mimeType.ifBlank { meta.mimeType }.ifBlank {
            VideoDownloadEngine.inferFormatAndMime(resolvedTitle.ifBlank { meta.url }, "").second
        }
        val formatLabel = VideoDownloadEngine.inferFormatAndMime(resolvedTitle.ifBlank { meta.url }, effectiveMime).first
        val contentUri = withContext(Dispatchers.IO) {
            status.contentUri ?: systemDownloadManager.getDownloadedContentUri(meta.downloadId)
        }
        val savedToGallery = if (contentUri != null) {
            withContext(Dispatchers.IO) {
                systemDownloadManager.mirrorContentUriToGalleryIfMedia(contentUri, resolvedTitle, effectiveMime)
            }
        } else {
            false
        }
        val finalSize = maxOf(status.bytesDownloaded, status.totalBytes.coerceAtLeast(0L))
        val storedLocation = contentUri?.toString() ?: status.localUri.orEmpty()

        downloadedMediaDao.upsert(
            DownloadedMediaEntity(
                id = "dm_${meta.downloadId}",
                title = cleanDisplayTitle,
                sourceUrl = meta.url,
                localPath = storedLocation,
                mimeType = effectiveMime,
                formatLabel = formatLabel,
                qualityLabel = meta.qualityLabel.ifBlank { formatLabel },
                byteSize = finalSize
            )
        )

        if (settings.value.notificationsEnabled) {
            notificationManager.notifyDownloadComplete(
                downloadKey = "dm_${meta.downloadId}",
                title = cleanDisplayTitle,
                mimeType = effectiveMime,
                byteSize = finalSize,
                contentUri = contentUri,
                savedToGallery = savedToGallery
            )
        }

        val sizeStr = if (finalSize >= 1024L * 1024L) {
            "${"%.1f".format(finalSize / (1024.0 * 1024.0))} MB"
        } else {
            "${(finalSize / 1024L).coerceAtLeast(1L)} KB"
        }
        val locNote = when {
            meta.savedToPublicDownloads && savedToGallery -> " • Saved in Downloads/Velo & Gallery"
            meta.savedToPublicDownloads -> " • Saved in Downloads/Velo"
            else -> ""
        }

        val isPdf = effectiveMime.equals("application/pdf", ignoreCase = true) || formatLabel.equals("PDF", ignoreCase = true)
        if (isPdf && contentUri != null) {
            pdfEngine.importPdfFromUri(contentUri)
                .onSuccess { pdfDoc ->
                    refreshSavedPdfs()
                    if (meta.autoOpenIfPdf) {
                        _activePdfDocument.value = pdfDoc
                        _activeOverlay.value = ActiveOverlay.PDF_TOOLS
                    }
                    showTransientBanner("Downloaded PDF \"${pdfDoc.title}\" ($sizeStr)$locNote")
                }
                .onFailure {
                    showTransientBanner("Downloaded \"$cleanDisplayTitle\" ($sizeStr)$locNote")
                }
        } else {
            showTransientBanner("Downloaded \"$cleanDisplayTitle\" ($sizeStr)$locNote")
        }
    }

    private fun markSystemDownloadFailed(meta: TrackedSystemDownload, reason: String?) {
        trackedSystemDownloads.remove(meta.downloadId)
        val dmTransferId = "dm_${meta.downloadId}"
        // Automatic resilient fallback: if Android DownloadManager fails (e.g. CDN headers/redirects/storage path),
        // seamlessly restart via Velo's authenticated OkHttp streaming engine + MediaStore publisher!
        if (meta.fallbackToInApp && !VideoDownloadEngine.isRestrictedVideoHost(meta.url)) {
            removeActiveDownload(dmTransferId)
            viewModelScope.launch(Dispatchers.IO) {
                systemDownloadManager.cancelSystemDownload(meta.downloadId)
            }
            startInAppStreamingDownload(
                cleanUrl = meta.url,
                suggestedTitle = meta.title,
                qualityLabel = meta.qualityLabel,
                userAgent = meta.userAgent,
                contentDisposition = meta.contentDisposition,
                mimeType = meta.mimeType,
                referer = meta.referer,
                autoOpenIfPdf = meta.autoOpenIfPdf,
                silentBanner = true
            )
            showTransientBanner("Switching \"${meta.title}\" to Velo Stream Engine...")
            return
        }
        val msg = reason ?: "Download failed"
        upsertActiveDownload(
            ActiveDownloadProgress(
                transferId = dmTransferId,
                url = meta.url,
                title = meta.title,
                downloadedBytes = 0L,
                totalBytes = -1L,
                mimeType = meta.mimeType,
                systemDownloadId = meta.downloadId,
                status = DownloadTransferStatus.FAILED,
                statusDetail = msg,
                isSystemManaged = true
            )
        )
        showTransientBanner("\"${meta.title}\" failed: $msg")
    }

    private fun upsertActiveDownload(entry: ActiveDownloadProgress) {
        _activeDownloads.update { current ->
            val idx = current.indexOfFirst { it.transferId == entry.transferId }
            if (idx >= 0) {
                current.toMutableList().apply { set(idx, entry) }
            } else {
                listOf(entry) + current
            }
        }
    }

    private fun removeActiveDownload(transferId: String) {
        _activeDownloads.update { current -> current.filterNot { it.transferId == transferId } }
    }

    fun saveInlineDataDownload(fileName: String, mimeType: String, base64Data: String) {
        viewModelScope.launch {
            showTransientBanner("Saving \"$fileName\"...")
            val result = videoDownloadEngine.saveInlineBase64File(fileName, mimeType, base64Data)
            result.onSuccess { done ->
                handleCompletedDownload(done, autoOpenIfPdf = true)
            }.onFailure { err ->
                showTransientBanner(err.localizedMessage ?: "Failed to save inline download.")
            }
        }
    }

    private suspend fun handleCompletedDownload(
        done: com.example.media.DownloadedVideoResult,
        autoOpenIfPdf: Boolean
    ) {
        downloadedMediaDao.upsert(
            DownloadedMediaEntity(
                id = done.id,
                title = done.title,
                sourceUrl = done.sourceUrl,
                localPath = done.localPath,
                mimeType = done.mimeType,
                formatLabel = done.formatLabel,
                qualityLabel = done.qualityLabel,
                byteSize = done.byteSize
            )
        )
        if (settings.value.notificationsEnabled) {
            val shareUri = VeloFileSharing.getShareableUri(appContext, java.io.File(done.localPath))
            notificationManager.notifyDownloadComplete(
                downloadKey = done.id,
                title = done.title,
                mimeType = done.mimeType,
                byteSize = done.byteSize,
                contentUri = shareUri,
                savedToGallery = done.savedToGallery
            )
        }
        val sizeStr = if (done.byteSize >= 1024L * 1024L) {
            "${"%.1f".format(done.byteSize / (1024.0 * 1024.0))} MB"
        } else {
            "${(done.byteSize / 1024L).coerceAtLeast(1L)} KB"
        }
        val publicNote = when {
            done.savedToPublicDownloads && done.savedToGallery -> " • Saved in Downloads/Velo & Gallery"
            done.savedToPublicDownloads -> " • Saved in Downloads/Velo"
            done.savedToGallery -> " • Saved in Gallery"
            !hasPublicStorageAccess() -> " • Allow Storage in Downloads to save in Downloads/Velo"
            else -> ""
        }

        if (done.mimeType.equals("application/pdf", ignoreCase = true) ||
            done.formatLabel.equals("PDF", ignoreCase = true)
        ) {
            pdfEngine.importPdfFromFile(java.io.File(done.localPath), done.title)
                .onSuccess { pdfDoc ->
                    refreshSavedPdfs()
                    if (autoOpenIfPdf) {
                        _activePdfDocument.value = pdfDoc
                        _activeOverlay.value = ActiveOverlay.PDF_TOOLS
                    }
                    showTransientBanner("Downloaded PDF \"${pdfDoc.title}\" ($sizeStr)$publicNote")
                }
                .onFailure {
                    showTransientBanner("Downloaded \"${done.title}\" ($sizeStr)$publicNote")
                }
        } else {
            showTransientBanner("Downloaded \"${done.title}\" ($sizeStr)$publicNote")
        }
    }

    fun openDownloadedItem(item: DownloadedMediaItem) {
        val mime = item.mimeType.lowercase()
        val fmt = item.formatLabel.uppercase()
        val isContentUri = item.localPath.startsWith("content://", ignoreCase = true) ||
            item.localPath.startsWith("file://", ignoreCase = true)
        when {
            mime == "application/pdf" || fmt == "PDF" || item.localPath.endsWith(".pdf", ignoreCase = true) -> {
                viewModelScope.launch {
                    val res = if (isContentUri) {
                        pdfEngine.importPdfFromUri(item.localPath.toUri())
                    } else {
                        pdfEngine.importPdfFromFile(java.io.File(item.localPath), item.title)
                    }
                    res.onSuccess { pdfDoc ->
                        refreshSavedPdfs()
                        openPdfDocument(pdfDoc, returnTo = ActiveOverlay.VIDEO_DOWNLOADER)
                    }.onFailure {
                        showTransientBanner("Unable to open PDF file.")
                    }
                }
            }
            mime.startsWith("image/") || fmt in setOf("PNG", "JPG", "JPEG", "WEBP", "GIF", "BMP", "AVIF", "IMAGE") -> {
                openImageViewer(
                    request = ImageViewerRequest(
                        title = item.title,
                        source = item.localPath,
                        isContentUri = isContentUri
                    ),
                    returnTo = ActiveOverlay.VIDEO_DOWNLOADER
                )
            }
            mime.startsWith("audio/") || fmt in setOf("MP3", "M4A", "WAV", "OGG", "FLAC", "AAC", "OPUS", "AUDIO") -> {
                openVideoPlayer(
                    request = VideoPlayerRequest(
                        title = item.title,
                        primarySource = item.localPath,
                        isLocalFile = true,
                        isAudioOnly = true
                    ),
                    returnTo = ActiveOverlay.VIDEO_DOWNLOADER
                )
            }
            mime.startsWith("video/") || fmt in setOf("MP4", "WEBM", "MKV", "MOV", "M4V", "3GP", "TS", "HLS", "HLS/TS", "HLS/MP4", "VIDEO") -> {
                openVideoPlayer(
                    request = VideoPlayerRequest(
                        title = item.title,
                        primarySource = item.localPath,
                        isLocalFile = true,
                        isAudioOnly = false
                    ),
                    returnTo = ActiveOverlay.VIDEO_DOWNLOADER
                )
            }
            else -> {
                val res = if (isContentUri) {
                    VeloFileSharing.openContentUriExternally(
                        context = appContext,
                        contentUri = item.localPath.toUri(),
                        mimeType = item.mimeType,
                        title = item.title
                    )
                } else {
                    VeloFileSharing.openWithExternalApp(
                        context = appContext,
                        file = java.io.File(item.localPath),
                        mimeType = item.mimeType,
                        title = item.title
                    )
                }
                res.onFailure {
                    showTransientBanner("Saved in Downloads/Velo (${item.title}). Use Share to send it to another app.")
                }
            }
        }
    }

    fun openExternalFile(request: ExternalOpenRequest) {
        val uri = try {
            request.uriString.toUri()
        } catch (_: Exception) {
            showTransientBanner("Unable to open selected file.")
            return
        }
        val scheme = uri.scheme?.lowercase().orEmpty()
        val rawMime = request.mimeType?.lowercase().orEmpty()
        val displayName = resolveUriDisplayName(uri)
            ?: uri.lastPathSegment?.substringAfterLast('/')?.take(64)
            ?: "External File"
        val nameLower = displayName.lowercase()
        val pathLower = uri.path?.lowercase().orEmpty()

        val isPdf = rawMime == "application/pdf" || nameLower.endsWith(".pdf") || pathLower.endsWith(".pdf")
        val isVideo = com.example.media.VideoFormatRegistry.isVideoSource(displayName, rawMime) ||
            com.example.media.VideoFormatRegistry.isVideoSource(uri.toString(), rawMime)
        val isImage = rawMime.startsWith("image/") ||
            listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".heic").any { nameLower.endsWith(it) || pathLower.endsWith(it) }
        val isAudio = !isVideo && (rawMime.startsWith("audio/") ||
            listOf(".mp3", ".m4a", ".wav", ".ogg", ".flac", ".aac", ".opus").any { nameLower.endsWith(it) || pathLower.endsWith(it) })

        when {
            isPdf -> {
                if (scheme == "http" || scheme == "https") {
                    startWebFileDownload(
                        url = uri.toString(),
                        suggestedTitle = displayName.removeSuffix(".pdf"),
                        mimeType = "application/pdf",
                        autoOpenIfPdf = true
                    )
                } else {
                    _activeOverlay.value = ActiveOverlay.PDF_TOOLS
                    importPdfFromUri(uri)
                }
            }
            isVideo -> {
                openVideoPlayer(
                    request = VideoPlayerRequest(
                        title = displayName,
                        primarySource = uri.toString(),
                        isLocalFile = scheme != "http" && scheme != "https",
                        isAudioOnly = false
                    ),
                    returnTo = ActiveOverlay.NONE
                )
            }
            isAudio -> {
                openVideoPlayer(
                    request = VideoPlayerRequest(
                        title = displayName,
                        primarySource = uri.toString(),
                        isLocalFile = scheme != "http" && scheme != "https",
                        isAudioOnly = true
                    ),
                    returnTo = ActiveOverlay.NONE
                )
            }
            isImage -> {
                openImageViewer(
                    request = ImageViewerRequest(
                        title = displayName,
                        source = uri.toString(),
                        isContentUri = scheme == "content"
                    ),
                    returnTo = ActiveOverlay.NONE
                )
            }
            else -> {
                showTransientBanner("Unsupported external file type ($displayName).")
            }
        }
    }

    fun openImageViewer(
        request: ImageViewerRequest,
        returnTo: ActiveOverlay = ActiveOverlay.NONE
    ) {
        returnOverlayAfterMedia = returnTo
        _imageViewerRequest.value = request
        _activeOverlay.value = ActiveOverlay.IMAGE_VIEWER
    }

    fun closeImageViewer() {
        _imageViewerRequest.value = null
        val target = returnOverlayAfterMedia
        returnOverlayAfterMedia = ActiveOverlay.NONE
        _activeOverlay.value = target
    }

    fun hideImageViewerInSecretVault(request: ImageViewerRequest) {
        if (request.isContentUri || request.source.startsWith("content://") || request.source.startsWith("file://")) {
            hideUrisInSecretVault(listOf(request.source.toUri()), SecretMediaType.IMAGE)
        } else {
            hideLocalFileInSecretVault(
                filePath = request.source,
                displayName = request.title,
                type = SecretMediaType.IMAGE,
                mimeType = "image/jpeg"
            )
        }
    }

    fun cancelDownload(transferId: String) {
        val target = _activeDownloads.value.firstOrNull { it.transferId == transferId }
        val sysId = target?.systemDownloadId
        if (sysId != null) {
            trackedSystemDownloads.remove(sysId)
            viewModelScope.launch(Dispatchers.IO) {
                systemDownloadManager.cancelSystemDownload(sysId)
            }
            removeActiveDownload(transferId)
            showTransientBanner("Canceled \"${target.title}\".")
        } else {
            videoDownloadEngine.cancelActiveDownload(transferId)
            inAppDownloadJobs.remove(transferId)?.cancel()
            removeActiveDownload(transferId)
            showTransientBanner("Download canceled.")
        }
    }

    fun dismissFailedDownload(transferId: String) {
        removeActiveDownload(transferId)
    }

    fun retryFailedDownload(progress: ActiveDownloadProgress) {
        removeActiveDownload(progress.transferId)
        startInAppStreamingDownload(
            cleanUrl = progress.url,
            suggestedTitle = progress.title,
            qualityLabel = "Retry",
            userAgent = "",
            contentDisposition = "",
            mimeType = progress.mimeType,
            referer = activeTab.value.url.takeIf { it.startsWith("http") },
            autoOpenIfPdf = false
        )
    }

    fun deleteDownloadedMedia(item: DownloadedMediaItem) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                if (item.id.startsWith("dm_")) {
                    item.id.removePrefix("dm_").toLongOrNull()?.let { dmId ->
                        systemDownloadManager.cancelSystemDownload(dmId)
                    }
                } else {
                    videoDownloadEngine.deleteLocalFile(item.localPath)
                }
            }
            downloadedMediaDao.deleteById(item.id)
            showTransientBanner("Deleted \"${item.title}\".")
        }
    }

    fun openVideoPlayer(
        request: VideoPlayerRequest,
        returnTo: ActiveOverlay = ActiveOverlay.NONE
    ) {
        _floatingPipRequest.value = null
        returnOverlayAfterMedia = returnTo
        _videoPlayerRequest.value = request
        _activeOverlay.value = ActiveOverlay.VIDEO_PLAYER
    }

    fun minimizePlayerToFloatingPip(request: VideoPlayerRequest, positionMs: Int) {
        _videoPlayerRequest.value = null
        _activeOverlay.value = ActiveOverlay.NONE
        _floatingPipRequest.value = request.copy(
            initialPositionMs = positionMs.coerceAtLeast(0),
            startAsFloatingMini = true
        )
    }

    fun openFloatingPipForWebVideo(url: String, title: String, positionMs: Int) {
        if (url.isBlank()) return
        _floatingPipRequest.value = VideoPlayerRequest(
            title = title.ifBlank { "Web Video" },
            primarySource = url,
            isLocalFile = false,
            isAudioOnly = false,
            initialPositionMs = positionMs.coerceAtLeast(0),
            startAsFloatingMini = true
        )
    }

    fun expandFloatingPipToFullPlayer(currentPositionMs: Int) {
        val pipReq = _floatingPipRequest.value ?: return
        _floatingPipRequest.value = null
        _videoPlayerRequest.value = pipReq.copy(
            initialPositionMs = currentPositionMs.coerceAtLeast(0),
            startAsFloatingMini = false
        )
        _activeOverlay.value = ActiveOverlay.VIDEO_PLAYER
    }

    fun dismissFloatingPip() {
        _floatingPipRequest.value = null
    }

    fun saveVideoFrameSnapshot(bitmap: android.graphics.Bitmap, title: String) {
        viewModelScope.launch {
            val res = videoDownloadEngine.saveFrameSnapshotBitmap(bitmap, title)
            res.onSuccess { done ->
                handleCompletedDownload(done, autoOpenIfPdf = false)
                showTransientBanner("Snapshot saved to Downloads/Velo & Gallery!")
            }.onFailure { err ->
                showTransientBanner(err.localizedMessage ?: "Failed to save frame snapshot.")
            }
        }
    }

    fun setMediaBackgroundAudioRunning(active: Boolean, title: String, subtitle: String) {
        _backgroundAudioActive.value = active
        if (active) {
            MediaPlaybackForegroundService.start(
                context = appContext,
                title = title.ifBlank { "Velo Media Player" },
                subtitle = subtitle.ifBlank { "Playing in background" }
            )
        } else {
            MediaPlaybackForegroundService.stop(appContext)
        }
    }

    fun closeVideoPlayer() {
        val req = _videoPlayerRequest.value
        if (req?.deleteTempFileOnClose == true) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    java.io.File(req.primarySource).delete()
                } catch (_: Exception) {
                }
                secretVaultManager.wipeAllTempPreviews()
            }
        }
        _videoPlayerRequest.value = null
        val target = if (returnOverlayAfterMedia == ActiveOverlay.SECRET_MEDIA_VAULT && _secretVaultKey.value != null) {
            ActiveOverlay.SECRET_MEDIA_VAULT
        } else {
            returnOverlayAfterMedia
        }
        returnOverlayAfterMedia = ActiveOverlay.NONE
        _activeOverlay.value = target
    }

    // --- PDF VIEWER & CONVERTER ---

    fun refreshSavedPdfs() {
        viewModelScope.launch {
            _savedPdfs.value = pdfEngine.listSavedPdfs()
        }
    }

    fun openPdfDocument(
        item: PdfDocumentItem,
        returnTo: ActiveOverlay = ActiveOverlay.PDF_TOOLS
    ) {
        returnOverlayAfterMedia = returnTo
        _activePdfDocument.value = item
        _activeOverlay.value = ActiveOverlay.PDF_TOOLS
    }

    fun closeActivePdfDocument() {
        val active = _activePdfDocument.value
        if (active?.deleteTempFileOnClose == true) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    java.io.File(active.filePath).delete()
                } catch (_: Exception) {
                }
                secretVaultManager.wipeAllTempPreviews()
            }
        }
        _activePdfDocument.value = null
        if (returnOverlayAfterMedia == ActiveOverlay.SECRET_MEDIA_VAULT && _secretVaultKey.value != null) {
            returnOverlayAfterMedia = ActiveOverlay.NONE
            _activeOverlay.value = ActiveOverlay.SECRET_MEDIA_VAULT
        }
    }

    fun importPdfFromUri(uri: Uri) {
        viewModelScope.launch {
            _isPdfBusy.value = true
            try {
                pdfEngine.importPdfFromUri(uri)
                    .onSuccess { doc ->
                        refreshSavedPdfs()
                        _activePdfDocument.value = doc
                        showTransientBanner("Opened PDF \"${doc.title}\" (${doc.pageCount} pages).")
                    }
                    .onFailure { err ->
                        showTransientBanner(err.localizedMessage ?: "Unable to open PDF.")
                    }
            } finally {
                _isPdfBusy.value = false
            }
        }
    }

    fun convertImagesToPdf(uris: List<Uri>, title: String) {
        viewModelScope.launch {
            _isPdfBusy.value = true
            try {
                pdfEngine.convertImagesToPdf(uris, title)
                    .onSuccess { doc ->
                        val savedPublic = withContext(Dispatchers.IO) {
                            videoDownloadEngine.saveFileToPublicDownloads(
                                java.io.File(doc.filePath),
                                "${doc.title}.pdf",
                                "application/pdf"
                            )
                        }
                        refreshSavedPdfs()
                        _activePdfDocument.value = doc
                        val note = if (savedPublic) " • Saved in Downloads/Velo" else ""
                        showTransientBanner("Created PDF \"${doc.title}\" (${doc.pageCount} pages)$note.")
                    }
                    .onFailure { err ->
                        showTransientBanner(err.localizedMessage ?: "Image-to-PDF conversion failed.")
                    }
            } finally {
                _isPdfBusy.value = false
            }
        }
    }

    fun convertTextToPdf(title: String, body: String) {
        viewModelScope.launch {
            _isPdfBusy.value = true
            try {
                pdfEngine.convertTextToPdf(title, body)
                    .onSuccess { doc ->
                        val savedPublic = withContext(Dispatchers.IO) {
                            videoDownloadEngine.saveFileToPublicDownloads(
                                java.io.File(doc.filePath),
                                "${doc.title}.pdf",
                                "application/pdf"
                            )
                        }
                        refreshSavedPdfs()
                        _activePdfDocument.value = doc
                        val note = if (savedPublic) " • Saved in Downloads/Velo" else ""
                        showTransientBanner("Converted text to PDF \"${doc.title}\"$note.")
                    }
                    .onFailure { err ->
                        showTransientBanner(err.localizedMessage ?: "Text-to-PDF conversion failed.")
                    }
            } finally {
                _isPdfBusy.value = false
            }
        }
    }

    fun convertActiveWebViewToPdf(webView: WebView?, title: String) {
        if (webView == null) {
            showTransientBanner("Open a webpage first to save it as a PDF.")
            return
        }
        viewModelScope.launch {
            _isPdfBusy.value = true
            try {
                pdfEngine.convertWebViewToPdf(webView, title)
                    .onSuccess { doc ->
                        val savedPublic = withContext(Dispatchers.IO) {
                            videoDownloadEngine.saveFileToPublicDownloads(
                                java.io.File(doc.filePath),
                                "${doc.title}.pdf",
                                "application/pdf"
                            )
                        }
                        refreshSavedPdfs()
                        _activePdfDocument.value = doc
                        val note = if (savedPublic) " • Saved in Downloads/Velo" else ""
                        showTransientBanner("Saved webpage as PDF (${doc.pageCount} pages)$note.")
                    }
                    .onFailure { err ->
                        showTransientBanner(err.localizedMessage ?: "Webpage-to-PDF failed.")
                    }
            } finally {
                _isPdfBusy.value = false
            }
        }
    }

    fun clearLastExportedPdfImages() {
        _lastExportedPdfImages.value = emptyList()
    }

    fun importPdfFromUriForImages(uri: Uri, onReadyToConfigure: (PdfDocumentItem) -> Unit) {
        viewModelScope.launch {
            _isPdfBusy.value = true
            try {
                pdfEngine.importPdfFromUri(uri)
                    .onSuccess { doc ->
                        refreshSavedPdfs()
                        onReadyToConfigure(doc)
                    }
                    .onFailure { err ->
                        showTransientBanner(err.localizedMessage ?: "Unable to read selected PDF.")
                    }
            } finally {
                _isPdfBusy.value = false
            }
        }
    }

    fun extractPdfPagesToImages(
        item: PdfDocumentItem,
        format: PdfEngine.PdfImageFormat = PdfEngine.PdfImageFormat.PNG,
        selectionMode: String = "all",
        customRange: String = "",
        currentPageOneBased: Int = 1,
        highDpi: Boolean = true
    ) {
        viewModelScope.launch {
            _isPdfBusy.value = true
            try {
                val pageIndices = pdfEngine.parsePageSelectionRange(
                    mode = selectionMode,
                    customRange = customRange,
                    currentPageOneBased = currentPageOneBased,
                    pageCount = item.pageCount
                )
                pdfEngine.convertPdfPagesToImages(
                    pdfFilePath = item.filePath,
                    format = format,
                    pageIndices = pageIndices,
                    highDpi = highDpi
                ).onSuccess { extracted ->
                    val savedItems = mutableListOf<DownloadedMediaItem>()
                    var galleryCount = 0
                    for (img in extracted) {
                        val pageTitle = "${item.title}_page_${img.pageNumber}"
                        val pubRes = videoDownloadEngine.importAndPublishLocalImage(
                            sourceFile = img.file,
                            title = pageTitle,
                            formatLabel = img.format.label,
                            mimeType = img.format.mimeType,
                            qualityLabel = "${img.width}×${img.height}",
                            sourceTag = "velo://pdf-to-image"
                        )
                        pubRes.onSuccess { done ->
                            if (done.savedToGallery || done.savedToPublicDownloads) galleryCount++
                            val now = System.currentTimeMillis()
                            downloadedMediaDao.upsert(
                                DownloadedMediaEntity(
                                    id = done.id,
                                    title = done.title,
                                    sourceUrl = done.sourceUrl,
                                    localPath = done.localPath,
                                    mimeType = done.mimeType,
                                    formatLabel = done.formatLabel,
                                    qualityLabel = done.qualityLabel,
                                    byteSize = done.byteSize,
                                    createdAtMillis = now
                                )
                            )
                            savedItems.add(
                                DownloadedMediaItem(
                                    id = done.id,
                                    title = done.title,
                                    sourceUrl = done.sourceUrl,
                                    localPath = done.localPath,
                                    mimeType = done.mimeType,
                                    formatLabel = done.formatLabel,
                                    qualityLabel = done.qualityLabel,
                                    byteSize = done.byteSize,
                                    createdAtMillis = now
                                )
                            )
                        }
                        try { img.file.delete() } catch (_: Exception) {}
                    }
                    _lastExportedPdfImages.value = savedItems
                    val where = if (galleryCount > 0) "Downloads/Velo & Gallery" else "Velo Downloads"
                    showTransientBanner("Exported ${savedItems.size} ${format.label} page image(s) to $where!")
                }.onFailure { err ->
                    showTransientBanner(err.localizedMessage ?: "PDF-to-Images extraction failed.")
                }
            } finally {
                _isPdfBusy.value = false
            }
        }
    }

    fun extractPdfToPngImages(item: PdfDocumentItem) {
        extractPdfPagesToImages(item = item, format = PdfEngine.PdfImageFormat.PNG, selectionMode = "all")
    }

    fun exportPdfToUri(item: PdfDocumentItem, destUri: Uri) {
        viewModelScope.launch {
            pdfEngine.exportPdfToUri(item.filePath, destUri)
                .onSuccess { showTransientBanner("Exported \"${item.title}.pdf\" successfully.") }
                .onFailure { showTransientBanner(it.localizedMessage ?: "PDF export failed.") }
        }
    }

    fun deletePdfDocument(item: PdfDocumentItem) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { pdfEngine.deletePdf(item.filePath) }
            if (_activePdfDocument.value?.id == item.id) {
                _activePdfDocument.value = null
            }
            refreshSavedPdfs()
            showTransientBanner("Deleted PDF \"${item.title}\".")
        }
    }

    // --- INTERNET SPEED TEST METER ---

    fun startSpeedTest() {
        speedTestJob?.cancel()
        speedTestJob = viewModelScope.launch {
            val result = speedTestEngine.runSpeedTest { liveState ->
                _speedTestState.value = liveState
            }
            result.onSuccess { rec ->
                speedTestHistoryDao.insert(
                    SpeedTestHistoryEntity(
                        id = rec.id,
                        pingMs = rec.pingMs,
                        jitterMs = rec.jitterMs,
                        downloadMbps = rec.downloadMbps,
                        uploadMbps = rec.uploadMbps,
                        connectionType = rec.connectionType,
                        testedAtMillis = rec.testedAtMillis
                    )
                )
            }.onFailure { err ->
                if (err !is CancellationException) {
                    _speedTestState.value = SpeedTestLiveState(
                        phase = SpeedTestPhase.IDLE,
                        errorMessage = err.localizedMessage ?: "Speed test failed."
                    )
                }
            }
        }
    }

    fun stopSpeedTest() {
        speedTestJob?.cancel()
        speedTestJob = null
        _speedTestState.value = SpeedTestLiveState(phase = SpeedTestPhase.IDLE)
    }

    fun clearSpeedTestHistory() {
        viewModelScope.launch {
            speedTestHistoryDao.clearAll()
            showTransientBanner("Speed test history cleared.")
        }
    }

    // --- SECRET MEDIA VAULT (ACCESSED ONLY VIA SEARCH BAR SECRET CODE) ---

    fun clearSecretVaultError() {
        _secretVaultError.value = null
    }

    /**
     * Checks whether raw search-bar input matches the user's Secret Media Vault code.
     * NEVER sends a matched code to the web, search engine, or tab history.
     * If no custom code is configured yet, typing "#0000" opens first-time Secret Code setup.
     */
    fun handleOmniboxInput(
        rawInput: String,
        onSecretVaultTriggered: () -> Unit,
        onProceedToWebNavigation: () -> Unit
    ) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return

        val lower = trimmed.lowercase()
        val isExplicitUrl = lower.startsWith("http://") || lower.startsWith("https://")
        val isCandidateCode = !isExplicitUrl && !trimmed.contains(" ") && trimmed.length in 4..24

        if (!isCandidateCode) {
            onProceedToWebNavigation()
            return
        }

        val existingConfig = secretVaultConfig.value
        if (existingConfig == null) {
            if (trimmed == SecretMediaVaultManager.DEFAULT_SETUP_CODE) {
                onSecretVaultTriggered()
                _secretVaultError.value = null
                _activeOverlay.value = ActiveOverlay.SECRET_VAULT_SETUP
                return
            }
            onProceedToWebNavigation()
            return
        }

        // Verify candidate code against PBKDF2 verifier off the main thread
        viewModelScope.launch {
            val derivedKey = withContext(Dispatchers.Default) {
                secretVaultManager.verifyAndDeriveKey(trimmed, existingConfig)
            }
            if (derivedKey != null) {
                onSecretVaultTriggered()
                _secretVaultKey.value = derivedKey
                _secretVaultError.value = null
                _activeOverlay.value = ActiveOverlay.SECRET_MEDIA_VAULT
            } else {
                onProceedToWebNavigation()
            }
        }
    }

    fun setupOrChangeSecretCode(
        newCode: String,
        confirmCode: String,
        currentCode: String = ""
    ) {
        val cleanNew = newCode.trim()
        if (cleanNew.length !in 4..24 || cleanNew.contains(" ")) {
            _secretVaultError.value = "Secret code must be 4–24 characters with no spaces (e.g. #4829)."
            return
        }
        if (cleanNew != confirmCode.trim()) {
            _secretVaultError.value = "Secret codes do not match."
            return
        }

        viewModelScope.launch {
            _secretVaultBusy.value = true
            _secretVaultError.value = null
            try {
                val existingConfig = secretVaultConfig.value
                val oldKey: SecretKey? = if (existingConfig != null) {
                    _secretVaultKey.value ?: withContext(Dispatchers.Default) {
                        secretVaultManager.verifyAndDeriveKey(currentCode.trim(), existingConfig)
                    }
                } else null

                if (existingConfig != null && oldKey == null) {
                    _secretVaultError.value = "Current secret code is incorrect."
                    return@launch
                }

                val (newConfig, newKey) = withContext(Dispatchers.Default) {
                    secretVaultManager.createVaultConfigForCode(cleanNew)
                }

                // Re-encrypt existing hidden files if changing an existing code
                if (oldKey != null && secretMediaItems.value.isNotEmpty()) {
                    val rekeyRes = secretVaultManager.reEncryptAllFiles(
                        items = secretMediaItems.value,
                        oldKey = oldKey,
                        newKey = newKey
                    )
                    val updatedMap = rekeyRes.getOrElse { err ->
                        _secretVaultError.value = err.localizedMessage ?: "Failed to re-encrypt vault files."
                        return@launch
                    }
                    secretMediaItems.value.forEach { item ->
                        val updated = updatedMap[item.id] ?: return@forEach
                        secretMediaDao.upsert(
                            SecretMediaEntity(
                                id = item.id,
                                displayName = item.displayName,
                                mediaType = item.type.name,
                                mimeType = item.mimeType,
                                encryptedFileName = updated.first,
                                ivBase64 = updated.second,
                                byteSize = item.byteSize,
                                addedAtMillis = item.addedAtMillis
                            )
                        )
                    }
                }

                localPrefs.saveSecretVaultConfig(newConfig)
                _secretVaultKey.value = newKey
                _activeOverlay.value = ActiveOverlay.SECRET_MEDIA_VAULT
                showTransientBanner("Secret Vault active — type your code in the search bar anytime to open.")
            } finally {
                _secretVaultBusy.value = false
            }
        }
    }

    fun clearPendingDeleteOriginalUris() {
        _pendingDeleteOriginalUris.value = emptyList()
    }

    fun onOriginalDeletePromptFinished(removedCount: Int) {
        _pendingDeleteOriginalUris.value = emptyList()
        if (removedCount > 0) {
            showTransientBanner("Removed $removedCount original file(s) from Gallery & Files — now hidden in Velo Vault only.")
        }
    }

    fun hideUrisInSecretVault(
        uris: List<Uri>,
        forcedType: SecretMediaType? = null,
        removeOriginalsFromDevice: Boolean = true
    ) {
        val key = _secretVaultKey.value
        if (key == null) {
            showTransientBanner("Unlock Secret Vault first by typing your code in the search bar.")
            return
        }
        if (uris.isEmpty()) return

        viewModelScope.launch {
            _secretVaultBusy.value = true
            var hiddenCount = 0
            var deletedOriginals = 0
            val needsDeleteConsent = mutableListOf<Uri>()
            try {
                for (uri in uris) {
                    val mime = appContext.contentResolver.getType(uri).orEmpty()
                    val name = resolveUriDisplayName(uri) ?: "Hidden_File_${System.currentTimeMillis() % 10000}"
                    val mediaType = forcedType ?: inferSecretMediaType(mime, name)

                    val encResult = withContext(Dispatchers.IO) {
                        appContext.contentResolver.openInputStream(uri)?.use { input ->
                            secretVaultManager.encryptStreamToVault(input, key)
                        } ?: Result.failure(IllegalStateException("Could not read selected file."))
                    }

                    encResult.onSuccess { enc ->
                        secretMediaDao.upsert(
                            SecretMediaEntity(
                                id = "sec_${UUID.randomUUID().toString().take(10)}",
                                displayName = name.take(80),
                                mediaType = mediaType.name,
                                mimeType = mime.ifBlank { defaultMimeFor(mediaType) },
                                encryptedFileName = enc.encryptedFileName,
                                ivBase64 = enc.ivBase64,
                                byteSize = enc.plaintextByteSize
                            )
                        )
                        hiddenCount++

                        // Permanently remove the unencrypted original from Gallery/Files ONLY after verified encryption
                        if (removeOriginalsFromDevice) {
                            val removed = withContext(Dispatchers.IO) {
                                tryDeleteSourceUri(uri)
                            }
                            if (removed) {
                                deletedOriginals++
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                                uri.authority?.contains("media", ignoreCase = true) == true
                            ) {
                                needsDeleteConsent.add(uri)
                            }
                        }
                    }
                }
                if (needsDeleteConsent.isNotEmpty()) {
                    _pendingDeleteOriginalUris.value = needsDeleteConsent
                }
                when {
                    hiddenCount == 0 -> showTransientBanner("Could not import selected media into Secret Vault.")
                    deletedOriginals == hiddenCount -> showTransientBanner(
                        "Encrypted & moved $hiddenCount item(s) to Secret Vault — removed from Gallery & Files."
                    )
                    needsDeleteConsent.isNotEmpty() -> showTransientBanner(
                        "Encrypted $hiddenCount item(s). Tap Allow to remove original(s) from Gallery & Files."
                    )
                    deletedOriginals > 0 -> showTransientBanner(
                        "Encrypted $hiddenCount item(s) ($deletedOriginals removed from Files/Gallery)."
                    )
                    else -> showTransientBanner(
                        "Encrypted $hiddenCount item(s) in Secret Vault. Select via Files picker to auto-remove originals."
                    )
                }
            } finally {
                _secretVaultBusy.value = false
            }
        }
    }

    private fun tryDeleteSourceUri(uri: Uri): Boolean {
        return try {
            if (DocumentsContract.isDocumentUri(appContext, uri)) {
                if (DocumentsContract.deleteDocument(appContext.contentResolver, uri)) {
                    return true
                }
            }
            val rows = appContext.contentResolver.delete(uri, null, null)
            rows > 0
        } catch (_: Exception) {
            false
        }
    }

    fun hideLocalFileInSecretVault(
        filePath: String,
        displayName: String,
        type: SecretMediaType,
        mimeType: String,
        onOriginalHidden: (() -> Unit)? = null
    ) {
        val key = _secretVaultKey.value
        if (key == null) {
            if (secretVaultConfig.value == null) {
                _activeOverlay.value = ActiveOverlay.SECRET_VAULT_SETUP
                showTransientBanner("Set a Secret Code first to hide files in the Secret Vault.")
            } else {
                showTransientBanner("Type your secret code in the search bar to unlock the Vault first.")
            }
            return
        }
        viewModelScope.launch {
            _secretVaultBusy.value = true
            try {
                val file = java.io.File(filePath)
                if (!file.exists()) {
                    showTransientBanner("File no longer exists on device.")
                    return@launch
                }
                val encResult = withContext(Dispatchers.IO) {
                    file.inputStream().buffered().use { input ->
                        secretVaultManager.encryptStreamToVault(input, key)
                    }
                }
                encResult.onSuccess { enc ->
                    secretMediaDao.upsert(
                        SecretMediaEntity(
                            id = "sec_${UUID.randomUUID().toString().take(10)}",
                            displayName = displayName.take(80),
                            mediaType = type.name,
                            mimeType = mimeType.ifBlank { defaultMimeFor(type) },
                            encryptedFileName = enc.encryptedFileName,
                            ivBase64 = enc.ivBase64,
                            byteSize = enc.plaintextByteSize
                        )
                    )
                    withContext(Dispatchers.IO) {
                        videoDownloadEngine.deletePublicDownloadsCopy(displayName)
                    }
                    onOriginalHidden?.invoke()
                    showTransientBanner("Encrypted & moved \"$displayName\" into Secret Vault (hidden from Gallery & Files).")
                }.onFailure { err ->
                    showTransientBanner(err.localizedMessage ?: "Failed to encrypt file.")
                }
            } finally {
                _secretVaultBusy.value = false
            }
        }
    }

    fun openSecretMediaItem(item: SecretMediaItem) {
        val key = _secretVaultKey.value ?: return
        viewModelScope.launch {
            _secretVaultBusy.value = true
            try {
                when (item.type) {
                    SecretMediaType.IMAGE -> {
                        secretVaultManager.decryptVaultFileToBytes(item.encryptedFileName, item.ivBase64, key)
                            .onSuccess { bytes -> _secretImagePreview.value = item to bytes }
                            .onFailure { showTransientBanner("Unable to decrypt image.") }
                    }
                    SecretMediaType.VIDEO, SecretMediaType.AUDIO -> {
                        val ext = extensionForMime(item.mimeType, item.type)
                        secretVaultManager.decryptVaultFileToTempPreview(item.encryptedFileName, item.ivBase64, ext, key)
                            .onSuccess { tempFile ->
                                openVideoPlayer(
                                    request = VideoPlayerRequest(
                                        title = item.displayName,
                                        primarySource = tempFile.canonicalPath,
                                        isLocalFile = true,
                                        isAudioOnly = item.type == SecretMediaType.AUDIO,
                                        deleteTempFileOnClose = true
                                    ),
                                    returnTo = ActiveOverlay.SECRET_MEDIA_VAULT
                                )
                            }
                            .onFailure { showTransientBanner("Unable to decrypt media for playback.") }
                    }
                    SecretMediaType.PDF -> {
                        secretVaultManager.decryptVaultFileToTempPreview(item.encryptedFileName, item.ivBase64, "pdf", key)
                            .onSuccess { tempFile ->
                                val pages = pdfEngine.getPageCount(tempFile.canonicalPath).coerceAtLeast(1)
                                openPdfDocument(
                                    item = PdfDocumentItem(
                                        id = item.id,
                                        title = item.displayName,
                                        filePath = tempFile.canonicalPath,
                                        pageCount = pages,
                                        byteSize = item.byteSize,
                                        createdAtMillis = item.addedAtMillis,
                                        deleteTempFileOnClose = true
                                    ),
                                    returnTo = ActiveOverlay.SECRET_MEDIA_VAULT
                                )
                            }
                            .onFailure { showTransientBanner("Unable to decrypt PDF document.") }
                    }
                }
            } finally {
                _secretVaultBusy.value = false
            }
        }
    }

    fun closeSecretImagePreview() {
        _secretImagePreview.value = null
    }

    fun exportSecretMediaItem(item: SecretMediaItem, destUri: Uri) {
        val key = _secretVaultKey.value ?: return
        viewModelScope.launch {
            _secretVaultBusy.value = true
            try {
                val res = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(destUri)?.use { out ->
                        secretVaultManager.decryptVaultFileToStream(item.encryptedFileName, item.ivBase64, key, out)
                    } ?: Result.failure(IllegalStateException("Could not open export destination."))
                }
                res.onSuccess { showTransientBanner("Exported \"${item.displayName}\" from Secret Vault.") }
                    .onFailure { showTransientBanner(it.localizedMessage ?: "Export failed.") }
            } finally {
                _secretVaultBusy.value = false
            }
        }
    }

    fun deleteSecretMediaItem(item: SecretMediaItem) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                secretVaultManager.deleteVaultFile(item.encryptedFileName)
            }
            secretMediaDao.deleteById(item.id)
            if (_secretImagePreview.value?.first?.id == item.id) {
                _secretImagePreview.value = null
            }
            showTransientBanner("Permanently erased \"${item.displayName}\" from Secret Vault.")
        }
    }

    fun lockSecretMediaVault() {
        _secretVaultKey.value = null
        _secretImagePreview.value = null
        secretVaultManager.wipeAllTempPreviews()
        if (_activeOverlay.value == ActiveOverlay.SECRET_MEDIA_VAULT ||
            _activeOverlay.value == ActiveOverlay.SECRET_VAULT_SETUP
        ) {
            _activeOverlay.value = ActiveOverlay.NONE
        }
    }

    private fun resolveUriDisplayName(uri: Uri): String? {
        return try {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (_: Exception) {
            null
        }
    }

    private fun inferSecretMediaType(mime: String, name: String): SecretMediaType {
        val m = mime.lowercase()
        val n = name.lowercase()
        return when {
            m.startsWith("video/") || n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".webm") || n.endsWith(".mov") ->
                SecretMediaType.VIDEO
            m.startsWith("audio/") || n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".wav") || n.endsWith(".ogg") || n.endsWith(".flac") ->
                SecretMediaType.AUDIO
            m == "application/pdf" || n.endsWith(".pdf") ->
                SecretMediaType.PDF
            else -> SecretMediaType.IMAGE
        }
    }

    private fun defaultMimeFor(type: SecretMediaType): String = when (type) {
        SecretMediaType.VIDEO -> "video/mp4"
        SecretMediaType.IMAGE -> "image/jpeg"
        SecretMediaType.PDF -> "application/pdf"
        SecretMediaType.AUDIO -> "audio/mpeg"
    }

    private fun extensionForMime(mime: String, type: SecretMediaType): String {
        val m = mime.lowercase()
        return when {
            m.contains("webm") -> "webm"
            m.contains("matroska") -> "mkv"
            m.contains("quicktime") -> "mov"
            m.contains("mp4") && type == SecretMediaType.AUDIO -> "m4a"
            m.contains("mpeg") && type == SecretMediaType.AUDIO -> "mp3"
            m.contains("wav") -> "wav"
            m.contains("ogg") -> "ogg"
            m.contains("flac") -> "flac"
            type == SecretMediaType.AUDIO -> "mp3"
            type == SecretMediaType.PDF -> "pdf"
            else -> "mp4"
        }
    }

    // --- ALL-IN-ONE WEB APPS HUB & BACKGROUND AUDIO SERVICE ---

    fun launchWebApp(
        service: WebAppService,
        preferNativeForHybrid: Boolean = true,
        onOpenUrlInTab: (String) -> Unit
    ) {
        if (preferNativeForHybrid && service.mode == WebAppIntegrationMode.HYBRID_NATIVE) {
            val launchedNative = WebAppService.launchNativeAppIfInstalled(appContext, service)
            if (launchedNative) {
                showTransientBanner("Opened official ${service.label} app for hardware Widevine L1 HD/4K.")
                return
            } else {
                showTransientBanner("${service.label} app not installed — opening desktop web view.")
            }
        }
        onOpenUrlInTab(service.url)
        when (service) {
            WebAppService.WHATSAPP -> showTransientBanner("WhatsApp Web active (Desktop UA + Mobile Single-Column UI).")
            WebAppService.SPOTIFY -> showTransientBanner("Spotify Web active — tap BG Audio to keep playing with screen off.")
            WebAppService.INSTAGRAM -> showTransientBanner("Instagram Web active (app banners hidden).")
            else -> Unit
        }
    }

    fun toggleBackgroundAudio(title: String, subtitle: String) {
        val next = !_backgroundAudioActive.value
        _backgroundAudioActive.value = next
        if (next) {
            MediaPlaybackForegroundService.start(
                context = appContext,
                title = title.ifBlank { "Velo Background Audio" },
                subtitle = subtitle.ifBlank { "Screen-off audio session active" }
            )
            showTransientBanner("Background Audio Foreground Service started.")
        } else {
            MediaPlaybackForegroundService.stop(appContext)
            showTransientBanner("Background Audio stopped.")
        }
    }

    fun stopBackgroundAudio() {
        if (_backgroundAudioActive.value) {
            _backgroundAudioActive.value = false
            MediaPlaybackForegroundService.stop(appContext)
        }
    }

    override fun onCleared() {
        super.onCleared()
        focusTimerJob?.cancel()
        inAppDownloadJobs.values.forEach { it.cancel() }
        inAppDownloadJobs.clear()
        systemDownloadPollJob?.cancel()
        speedTestJob?.cancel()
        if (downloadCompleteReceiverRegistered) {
            try {
                appContext.unregisterReceiver(downloadCompleteReceiver)
            } catch (_: Exception) {
            }
            downloadCompleteReceiverRegistered = false
        }
        videoDownloadEngine.cancelActiveDownload()
        secretVaultManager.wipeAllTempPreviews()
        MediaPlaybackForegroundService.stop(appContext)
    }

    companion object {
        private const val TAG = "BrowserViewModel"
        private const val LOCAL_GUEST_ID = "local_guest"
        private const val MAX_NETWORK_LOGS = 300

        private val DEFAULT_SHORTCUTS = listOf(
            Triple("Wikipedia", "https://en.wikipedia.org", "#38BDF8"),
            Triple("DuckDuckGo", "https://duckduckgo.com", "#F97316"),
            Triple("GitHub", "https://github.com", "#A78BFA"),
            Triple("MDN Docs", "https://developer.mozilla.org", "#2DD4BF"),
            Triple("Hacker News", "https://news.ycombinator.com", "#FB923C"),
            Triple("Reuters", "https://www.reuters.com", "#10B981")
        )
    }
}
