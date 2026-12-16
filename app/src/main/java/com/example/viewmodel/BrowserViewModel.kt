package com.example.viewmodel

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.WebView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiPageTranslator
import com.example.ai.PageTextSegment
import com.example.browser.ActiveDownloadProgress
import com.example.browser.ActiveOverlay
import com.example.browser.AdBlockerEngine
import com.example.browser.BrowserAppearanceConfig
import com.example.browser.BrowserSettings
import com.example.browser.BrowserTab
import com.example.browser.BrowserUiStyle
import com.example.browser.WallpaperPreset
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
import com.example.browser.MediaQueueItem
import com.example.browser.NetworkRequestLog
import com.example.browser.OfflinePageArchiver
import com.example.browser.PageTranslationStatus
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
import com.example.browser.TabTranslationState
import com.example.browser.ThemeMode
import com.example.browser.UserAgentMode
import com.example.browser.VaultCredential
import com.example.browser.VideoPlayerRequest
import com.example.browser.VpnConnectionStatus
import com.example.browser.VpnProtocol
import com.example.browser.VpnProxyManager
import com.example.browser.VpnServerEndpoint
import com.example.browser.VpnUiState
import com.example.browser.WebAppIntegrationMode
import com.example.browser.WebAppService
import com.example.crypto.BiometricAvailability
import com.example.crypto.BiometricKeyInvalidatedException
import com.example.crypto.BiometricVaultManager
import com.example.crypto.E2EECryptoEngine
import com.example.crypto.SecretMediaVaultManager
import com.example.data.local.BiometricWrappedKey
import com.example.data.local.CachedPageDao
import com.example.data.local.CachedPageEntity
import com.example.data.local.DownloadedMediaDao
import com.example.data.local.DownloadedMediaEntity
import com.example.data.local.LocalPreferencesStore
import com.example.data.local.LocalShortcutDao
import com.example.data.local.LocalShortcutEntity
import com.example.data.local.LocalVaultConfigEntity
import com.example.data.local.LocalVaultCredentialEntity
import com.example.data.local.LocalVaultRepository
import com.example.data.local.ScratchpadClipDao
import com.example.data.local.ScratchpadClipEntity
import com.example.data.local.SecretMediaDao
import com.example.data.local.SecretMediaEntity
import com.example.data.local.SecretVaultConfig
import com.example.data.local.SpeedTestHistoryDao
import com.example.data.local.SpeedTestHistoryEntity
import com.example.media.DeviceStorageEntry
import com.example.media.DeviceStorageUiState
import com.example.media.PdfEngine
import com.example.media.PlaybackOwner
import com.example.media.SpeedTestEngine
import com.example.media.StorageBreadcrumb
import com.example.media.StorageConnectionStatus
import com.example.media.VeloDownloadManagerWrapper
import com.example.media.VeloMediaPlaybackCoordinator
import com.example.media.VeloStorageEngine
import com.example.media.VideoDownloadEngine
import com.example.system.MediaPlaybackForegroundService
import com.example.system.NetworkConnectivityObserver
import com.example.system.VeloFileSharing
import com.example.system.VeloNotificationManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKey

sealed interface VaultGateState {
    data object Loading : VaultGateState
    data object NeedsSetup : VaultGateState
    data class Locked(val config: LocalVaultConfigEntity) : VaultGateState
    data class Unlocked(val keyFingerprint: String) : VaultGateState
    data class Error(val message: String) : VaultGateState
}

enum class VaultLockReason {
    NONE,
    MANUAL,
    INACTIVITY,
    BACKGROUND
}

data class DecryptedOfflineReaderState(
    val item: ReadingListItem,
    val htmlContent: String,
    val readableText: String
)

class BrowserViewModel(
    private val appContext: Context,
    private val localVaultRepository: LocalVaultRepository,
    private val geminiTranslator: GeminiPageTranslator,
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
    private val secretVaultManager: SecretMediaVaultManager
) : ViewModel() {

    private val localOwnerId: String = LOCAL_GUEST_ID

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

    // --- SINGLE-SOURCE MEDIA PLAYBACK ARBITER (PREVENTS VIDEO/AUDIO/PIP/WEBVIEW CLASHES) ---
    val mediaCoordinator = VeloMediaPlaybackCoordinator(appContext)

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

    private val _storageHubInitialTab = MutableStateFlow(0)
    val storageHubInitialTab: StateFlow<Int> = _storageHubInitialTab.asStateFlow()

    fun openDownloadsManager(initialTab: Int = 0) {
        _downloaderInitialTab.value = initialTab.coerceIn(0, 2)
        _activeOverlay.value = ActiveOverlay.VIDEO_DOWNLOADER
    }

    fun openStorageHub(initialTab: Int = 0) {
        _storageHubInitialTab.value = initialTab.coerceIn(0, 1)
        _activeOverlay.value = ActiveOverlay.STORAGE_HUB
        if (_deviceStorageState.value.status == StorageConnectionStatus.CONNECTED) {
            refreshConnectedStorageFolder()
        }
    }

    fun hasPublicStorageAccess(): Boolean = VideoDownloadEngine.hasPublicDownloadsAccess(appContext)

    fun hasNotificationPermission(): Boolean = notificationManager.hasNotificationPermission()

    fun openSystemDownloadsFolder(callerContext: Context = appContext) {
        VeloDownloadManagerWrapper.openSystemDownloadsFolder(callerContext).onFailure {
            showTransientBanner("Files are saved in your phone's Downloads/Velo folder. Use Device Storage to browse folders.")
        }
    }

    // --- CONNECTED INTERNAL STORAGE BROWSER (ZERO-PERMISSION SAF) ---
    private val storageEngine by lazy { VeloStorageEngine(appContext) }
    private val _deviceStorageState = MutableStateFlow(DeviceStorageUiState())
    val deviceStorageState: StateFlow<DeviceStorageUiState> = _deviceStorageState.asStateFlow()
    private val _textFilePreview = MutableStateFlow<Pair<String, String>?>(null)
    val textFilePreview: StateFlow<Pair<String, String>?> = _textFilePreview.asStateFlow()
    private var storageLoadJob: Job? = null

    fun closeTextFilePreview() {
        _textFilePreview.value = null
    }

    fun connectStorageFolder(treeUri: Uri) {
        viewModelScope.launch {
            _deviceStorageState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = withContext(Dispatchers.IO) {
                val granted = storageEngine.takeTreePermission(treeUri)
                if (!granted) {
                    return@withContext Result.failure<Pair<String, String>>(
                        IllegalStateException("Android did not grant persistent access to that folder. Try choosing Downloads, Documents, Movies, or a subfolder.")
                    )
                }
                val rootDocId = storageEngine.getRootDocumentId(treeUri)
                    ?: return@withContext Result.failure(
                        IllegalStateException("Selected location is not a browsable storage folder.")
                    )
                val label = storageEngine.resolveTreeRootLabel(treeUri)
                Result.success(rootDocId to label)
            }
            result.onSuccess { (rootDocId, label) ->
                val uriStr = treeUri.toString()
                localPrefs.saveConnectedStorageFolder(uriStr, label)
                val crumbs = listOf(StorageBreadcrumb(documentId = rootDocId, label = label))
                loadStorageDirectory(
                    treeUriString = uriStr,
                    breadcrumbs = crumbs,
                    rootLabel = label,
                    mirrorEnabled = _deviceStorageState.value.mirrorDownloadsToConnectedFolder
                )
                showTransientBanner("Connected internal storage folder: $label")
            }.onFailure { err ->
                _deviceStorageState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.localizedMessage ?: "Unable to connect folder."
                    )
                }
                showTransientBanner(err.localizedMessage ?: "Unable to connect selected folder.")
            }
        }
    }

    fun disconnectStorageFolder() {
        val currentUri = _deviceStorageState.value.treeUriString
        storageLoadJob?.cancel()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                storageEngine.releaseTreePermission(currentUri)
            }
            localPrefs.clearConnectedStorageFolder()
            _deviceStorageState.value = DeviceStorageUiState(
                status = StorageConnectionStatus.NOT_CONNECTED,
                mirrorDownloadsToConnectedFolder = false
            )
            showTransientBanner("Disconnected internal storage folder.")
        }
    }

    fun setMirrorDownloadsToConnectedFolder(enabled: Boolean) {
        viewModelScope.launch {
            localPrefs.setMirrorDownloadsToConnectedFolder(enabled)
            _deviceStorageState.update { it.copy(mirrorDownloadsToConnectedFolder = enabled) }
            showTransientBanner(
                if (enabled) "New downloads will also be mirrored to your connected folder."
                else "Mirroring to connected folder disabled."
            )
        }
    }

    fun openStorageDirectory(entry: DeviceStorageEntry) {
        if (!entry.isDirectory) return
        val cur = _deviceStorageState.value
        if (cur.status != StorageConnectionStatus.CONNECTED || cur.treeUriString.isBlank()) return
        val nextCrumbs = cur.breadcrumbs + StorageBreadcrumb(
            documentId = entry.documentId,
            label = entry.displayName
        )
        loadStorageDirectory(
            treeUriString = cur.treeUriString,
            breadcrumbs = nextCrumbs,
            rootLabel = cur.rootLabel,
            mirrorEnabled = cur.mirrorDownloadsToConnectedFolder
        )
    }

    fun navigateStorageBreadcrumb(index: Int) {
        val cur = _deviceStorageState.value
        if (cur.status != StorageConnectionStatus.CONNECTED || cur.treeUriString.isBlank()) return
        if (index !in cur.breadcrumbs.indices) return
        val nextCrumbs = cur.breadcrumbs.take(index + 1)
        loadStorageDirectory(
            treeUriString = cur.treeUriString,
            breadcrumbs = nextCrumbs,
            rootLabel = cur.rootLabel,
            mirrorEnabled = cur.mirrorDownloadsToConnectedFolder
        )
    }

    fun refreshConnectedStorageFolder() {
        val cur = _deviceStorageState.value
        if (cur.treeUriString.isBlank()) return
        viewModelScope.launch {
            val hasPerm = withContext(Dispatchers.IO) {
                storageEngine.hasPersistedTreePermission(cur.treeUriString)
            }
            if (!hasPerm) {
                _deviceStorageState.update {
                    it.copy(
                        status = StorageConnectionStatus.PERMISSION_REVOKED,
                        entries = emptyList(),
                        isLoading = false,
                        errorMessage = "Folder access expired. Tap Reconnect Folder to restore access."
                    )
                }
                return@launch
            }
            val crumbs = cur.breadcrumbs.ifEmpty {
                val rootId = storageEngine.getRootDocumentId(cur.treeUriString.toUri())
                if (rootId != null) {
                    listOf(StorageBreadcrumb(rootId, cur.rootLabel.ifBlank { "Internal Storage" }))
                } else {
                    emptyList()
                }
            }
            if (crumbs.isEmpty()) return@launch
            loadStorageDirectory(
                treeUriString = cur.treeUriString,
                breadcrumbs = crumbs,
                rootLabel = cur.rootLabel,
                mirrorEnabled = cur.mirrorDownloadsToConnectedFolder
            )
        }
    }

    private fun loadStorageDirectory(
        treeUriString: String,
        breadcrumbs: List<StorageBreadcrumb>,
        rootLabel: String,
        mirrorEnabled: Boolean
    ) {
        val targetCrumb = breadcrumbs.lastOrNull() ?: return
        storageLoadJob?.cancel()
        storageLoadJob = viewModelScope.launch {
            _deviceStorageState.update {
                it.copy(
                    status = StorageConnectionStatus.CONNECTED,
                    treeUriString = treeUriString,
                    rootLabel = rootLabel.ifBlank { "Internal Storage" },
                    mirrorDownloadsToConnectedFolder = mirrorEnabled,
                    breadcrumbs = breadcrumbs,
                    isLoading = true,
                    errorMessage = null
                )
            }
            val listResult = storageEngine.listChildren(treeUriString.toUri(), targetCrumb.documentId)
            listResult.onSuccess { entries ->
                _deviceStorageState.update {
                    it.copy(
                        status = StorageConnectionStatus.CONNECTED,
                        entries = entries,
                        isLoading = false,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                if (err is SecurityException) {
                    _deviceStorageState.update {
                        it.copy(
                            status = StorageConnectionStatus.PERMISSION_REVOKED,
                            entries = emptyList(),
                            isLoading = false,
                            errorMessage = "Folder permission was revoked by Android. Tap Reconnect Folder."
                        )
                    }
                } else {
                    _deviceStorageState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.localizedMessage ?: "Unable to load folder contents."
                        )
                    }
                }
            }
        }
    }

    fun openStorageEntry(
        entry: DeviceStorageEntry,
        returnTo: ActiveOverlay = ActiveOverlay.VIDEO_DOWNLOADER
    ) {
        if (entry.isDirectory) {
            openStorageDirectory(entry)
            return
        }
        openExternalFile(
            request = ExternalOpenRequest(
                uriString = entry.contentUri.toString(),
                mimeType = entry.mimeType.ifBlank { null },
                displayNameHint = entry.displayName
            ),
            returnTo = returnTo
        )
    }

    fun shareStorageEntry(entry: DeviceStorageEntry, callerContext: Context = appContext) {
        if (entry.isDirectory) return
        val res = VeloFileSharing.shareContentUri(
            context = callerContext,
            contentUri = entry.contentUri,
            mimeType = entry.mimeType.ifBlank { "*/*" },
            title = entry.displayName
        )
        res.onFailure { err ->
            showTransientBanner(err.localizedMessage ?: "Unable to share \"${entry.displayName}\".")
        }
    }

    fun hideStorageEntryInVault(entry: DeviceStorageEntry) {
        if (entry.isDirectory) return
        val mediaType = inferSecretMediaType(entry.mimeType, entry.displayName)
        hideUrisInSecretVault(
            uris = listOf(entry.contentUri),
            forcedType = mediaType,
            removeOriginalsFromDevice = false
        )
    }

    fun deleteStorageEntry(entry: DeviceStorageEntry) {
        viewModelScope.launch {
            val deleted = storageEngine.deleteDocumentUri(entry.contentUri)
            if (deleted) {
                showTransientBanner("Deleted \"${entry.displayName}\".")
                refreshConnectedStorageFolder()
            } else {
                showTransientBanner("Could not delete \"${entry.displayName}\". Android may restrict deletion in this folder.")
            }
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

    // --- GEMINI AI INLINE WEBPAGE TRANSLATOR STATE ---
    val preferredTranslateLanguage: StateFlow<String> = localPrefs.preferredTranslateLanguageFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LocalPreferencesStore.DEFAULT_TRANSLATE_LANGUAGE)

    private val _translationByTab = MutableStateFlow<Map<String, TabTranslationState>>(emptyMap())
    val activeTabTranslationState: StateFlow<TabTranslationState> =
        combine(activeTab, _translationByTab, preferredTranslateLanguage) { tab, map, prefLang ->
            map[tab.id] ?: TabTranslationState(targetLanguageCode = prefLang)
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            TabTranslationState(targetLanguageCode = LocalPreferencesStore.DEFAULT_TRANSLATE_LANGUAGE)
        )

    private val translationJobs = ConcurrentHashMap<String, Job>()

    // --- LOCAL ON-DEVICE ROOM VAULT & DATASTORE STREAMS ---
    private val vaultBiometricWrappedKey: StateFlow<BiometricWrappedKey?> =
        localPrefs.biometricWrappedKeyFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val isVaultBiometricEnabled: StateFlow<Boolean> = vaultBiometricWrappedKey
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // --- PASSWORD VAULT AUTO-LOCK STATE ---
    val vaultAutoLockMinutes: StateFlow<Int> = localPrefs.vaultAutoLockMinutesFlow
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            LocalPreferencesStore.DEFAULT_VAULT_AUTOLOCK_MINUTES
        )

    val vaultLockOnBackground: StateFlow<Boolean> = localPrefs.vaultLockOnBackgroundFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    private val _vaultAutoLockRemainingSec = MutableStateFlow(0)
    val vaultAutoLockRemainingSec: StateFlow<Int> = _vaultAutoLockRemainingSec.asStateFlow()
    private var vaultAutoLockJob: Job? = null

    private val _vaultLockReason = MutableStateFlow(VaultLockReason.NONE)
    val vaultLockReason: StateFlow<VaultLockReason> = _vaultLockReason.asStateFlow()

    private val _vaultLockEventId = MutableStateFlow(0)
    val vaultLockEventId: StateFlow<Int> = _vaultLockEventId.asStateFlow()

    private var pendingBiometricReauthOnResume: Boolean = false

    // --- COUNTRY VPN PROXY & RANDOM LOCATION ROTATION BUFFER ---
    private val vpnProxyManager = VpnProxyManager(appContext)
    private var vpnSupportChecked: Boolean = false
    private val _vpnState = MutableStateFlow(VpnUiState(isSupportedOnDevice = true))
    val vpnState: StateFlow<VpnUiState> = _vpnState.asStateFlow()
    private var vpnConnectJob: Job? = null
    private var vpnRotationJob: Job? = null

    private fun ensureVpnDeviceSupportChecked() {
        if (vpnSupportChecked) return
        vpnSupportChecked = true
        val supported = vpnProxyManager.isProxyOverrideSupported()
        _vpnState.update { it.copy(isSupportedOnDevice = supported) }
    }

    private val vaultConfigStream: StateFlow<Result<LocalVaultConfigEntity?>?> =
        localVaultRepository.vaultConfig
            .map<LocalVaultConfigEntity?, Result<LocalVaultConfigEntity?>?> { Result.success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                emit(Result.failure(error))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val vaultGateState: StateFlow<VaultGateState> = combine(vaultConfigStream, _vaultKey) { configResult, key ->
        when {
            configResult == null -> VaultGateState.Loading
            configResult.isFailure -> VaultGateState.Error(
                configResult.exceptionOrNull()?.localizedMessage ?: "Failed to read local vault configuration."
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
        VaultGateState.Loading
    )

    val settings: StateFlow<BrowserSettings> = localPrefs.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BrowserSettings())

    val appearanceConfig: StateFlow<BrowserAppearanceConfig> = localPrefs.appearanceConfigFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BrowserAppearanceConfig())

    val shortcuts: StateFlow<List<ShortcutItem>> = localShortcutDao.observeShortcuts()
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

    private val rawLocalVaultItems: StateFlow<List<LocalVaultCredentialEntity>> =
        localVaultRepository.encryptedCredentials
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing local vault items", error)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vaultCredentials: StateFlow<List<VaultCredential>> = combine(rawLocalVaultItems, _vaultKey) { docs, key ->
        if (key == null) emptyList()
        else docs.mapNotNull { doc -> decryptLocalVaultItem(doc, key) }
            .sortedBy { it.siteName.lowercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val localCachedPages: StateFlow<List<CachedPageEntity>> =
        cachedPageDao.observeCachedPages(localOwnerId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val readingList: StateFlow<List<ReadingListItem>> =
        localCachedPages.map { localCache ->
            localCache.map { entity ->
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
            }.sortedByDescending { it.savedAtMillis }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var pendingTrackerSyncCount = 0L

    init {
        MediaPlaybackForegroundService.onStopRequested = {
            mediaCoordinator.pauseAll()
            _backgroundAudioActive.value = false
        }
        viewModelScope.launch {
            seedLocalDefaultShortcutsIfEmpty()
            refreshSavedPdfs()
        }
        viewModelScope.launch {
            localPrefs.customBlockedHostsFlow.collect { hosts ->
                AdBlockerEngine.setCustomBlockedHosts(hosts)
            }
        }
        viewModelScope.launch {
            localPrefs.vpnRotationBufferMinutesFlow.collect { mins ->
                _vpnState.update { cur ->
                    cur.copy(
                        rotationBufferMinutes = mins,
                        rotationRemainingSec = if (mins > 0 && cur.status == VpnConnectionStatus.CONNECTED) {
                            if (cur.rotationRemainingSec in 1..(mins * 60)) cur.rotationRemainingSec else mins * 60
                        } else {
                            0
                        }
                    )
                }
                if (_vpnState.value.status == VpnConnectionStatus.CONNECTED) {
                    restartVpnRotationTimer(mins)
                } else {
                    vpnRotationJob?.cancel()
                }
            }
        }
        viewModelScope.launch {
            localPrefs.vpnCustomServersJsonFlow.collect { json ->
                val custom = VpnProxyManager.parseCustomServers(json)
                _vpnState.update { it.copy(customServers = custom) }
            }
        }
        viewModelScope.launch {
            combine(
                localPrefs.connectedStorageUriFlow,
                localPrefs.connectedStorageLabelFlow,
                localPrefs.mirrorDownloadsToConnectedFolderFlow
            ) { uriStr, label, mirror ->
                Triple(uriStr, label, mirror)
            }.collect { (uriStr, label, mirror) ->
                if (uriStr.isBlank()) {
                    _deviceStorageState.value = DeviceStorageUiState(
                        status = StorageConnectionStatus.NOT_CONNECTED,
                        mirrorDownloadsToConnectedFolder = mirror
                    )
                } else {
                    val hasPerm = withContext(Dispatchers.IO) {
                        storageEngine.hasPersistedTreePermission(uriStr)
                    }
                    if (!hasPerm) {
                        _deviceStorageState.value = DeviceStorageUiState(
                            status = StorageConnectionStatus.PERMISSION_REVOKED,
                            treeUriString = uriStr,
                            rootLabel = label.ifBlank { "Internal Storage" },
                            mirrorDownloadsToConnectedFolder = mirror,
                            errorMessage = "Folder access expired. Tap Reconnect Folder to restore access."
                        )
                    } else {
                        val cur = _deviceStorageState.value
                        val sameTreeLoaded = cur.status == StorageConnectionStatus.CONNECTED &&
                            cur.treeUriString == uriStr &&
                            cur.breadcrumbs.isNotEmpty()
                        if (sameTreeLoaded) {
                            _deviceStorageState.update {
                                it.copy(
                                    rootLabel = label.ifBlank { it.rootLabel },
                                    mirrorDownloadsToConnectedFolder = mirror
                                )
                            }
                        } else {
                            val rootDocId = storageEngine.getRootDocumentId(uriStr.toUri())
                            if (rootDocId != null) {
                                val resolvedLabel = label.ifBlank {
                                    storageEngine.resolveTreeRootLabel(uriStr.toUri())
                                }
                                loadStorageDirectory(
                                    treeUriString = uriStr,
                                    breadcrumbs = listOf(StorageBreadcrumb(rootDocId, resolvedLabel)),
                                    rootLabel = resolvedLabel,
                                    mirrorEnabled = mirror
                                )
                            }
                        }
                    }
                }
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

    // --- LOCAL 3-LAYER E2EE VAULT SETUP / UNLOCK / LOCK ---

    fun clearVaultError() {
        _vaultErrorMessage.value = null
    }

    fun setupNewVault(passphrase: String, confirmPassphrase: String) {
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
                localVaultRepository.saveVaultConfig(
                    LocalVaultConfigEntity(
                        saltBase64 = bundle.saltBase64,
                        verifierCiphertext = bundle.verifierCiphertext,
                        verifierIv = bundle.verifierIv,
                        kdfIterations = bundle.kdfIterations,
                        keyFingerprint = bundle.keyFingerprint
                    )
                )
                localPrefs.clearBiometricWrappedKey()
                BiometricVaultManager.deleteKeystoreKey()
                _vaultKey.value = bundle.derivedKey
                _vaultLockReason.value = VaultLockReason.NONE
                pendingBiometricReauthOnResume = false
                restartVaultAutoLockTimer()
                showTransientBanner("Local 3-Layer E2EE Vault initialized (${bundle.keyFingerprint}).")
                if (settings.value.notificationsEnabled) {
                    notificationManager.notifySecurityAlert(
                        title = "Local 3-Layer Vault Initialized",
                        body = "AES-256-GCM key active (${bundle.keyFingerprint}). Stored strictly on-device."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _vaultErrorMessage.value = e.localizedMessage ?: "Could not save local vault configuration."
            } finally {
                _vaultBusy.value = false
            }
        }
    }

    fun unlockExistingVault(passphrase: String, config: LocalVaultConfigEntity) {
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
                        iterations = config.kdfIterations
                    )
                }
                if (key != null) {
                    _vaultKey.value = key
                    _vaultLockReason.value = VaultLockReason.NONE
                    pendingBiometricReauthOnResume = false
                    restartVaultAutoLockTimer()
                    showTransientBanner("Local Vault unlocked (${config.keyFingerprint}).")
                } else {
                    _vaultErrorMessage.value = "Incorrect master passphrase. Unable to verify decryption key."
                }
            } finally {
                _vaultBusy.value = false
            }
        }
    }

    fun checkBiometricAvailability(): BiometricAvailability {
        return BiometricVaultManager.checkAvailability(appContext)
    }

    fun enableVaultBiometricUnlockAfterAuth() {
        val currentKey = _vaultKey.value ?: return
        viewModelScope.launch {
            try {
                val (ciphertext, iv) = withContext(Dispatchers.Default) {
                    BiometricVaultManager.wrapMasterKey(currentKey.encoded)
                }
                localPrefs.saveBiometricWrappedKey(ciphertext, iv)
                showTransientBanner("Biometric & PIN quick unlock enabled.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showTransientBanner(e.localizedMessage ?: "Could not enable biometric unlock.")
            }
        }
    }

    fun disableVaultBiometricUnlock() {
        viewModelScope.launch {
            withContext(Dispatchers.Default) {
                BiometricVaultManager.deleteKeystoreKey()
            }
            localPrefs.clearBiometricWrappedKey()
            showTransientBanner("Biometric quick unlock disabled.")
        }
    }

    fun unlockVaultWithBiometricsAfterAuth(config: LocalVaultConfigEntity) {
        viewModelScope.launch {
            _vaultBusy.value = true
            _vaultErrorMessage.value = null
            try {
                val wrapped = vaultBiometricWrappedKey.value ?: localPrefs.biometricWrappedKeyFlow.first()
                if (wrapped == null) {
                    _vaultErrorMessage.value = "Biometric unlock is not configured. Use your Master Passphrase."
                    return@launch
                }
                val verifiedKey = withContext(Dispatchers.Default) {
                    val rawKey = BiometricVaultManager.unwrapMasterKey(wrapped.ciphertextBase64, wrapped.ivBase64)
                    try {
                        E2EECryptoEngine.verifyMasterKeyBytes(
                            rawKeyBytes = rawKey,
                            verifierCiphertext = config.verifierCiphertext,
                            verifierIv = config.verifierIv
                        )
                    } finally {
                        rawKey.fill(0)
                    }
                }
                if (verifiedKey != null) {
                    _vaultKey.value = verifiedKey
                    _vaultLockReason.value = VaultLockReason.NONE
                    pendingBiometricReauthOnResume = false
                    restartVaultAutoLockTimer()
                    showTransientBanner("Local Vault unlocked with Biometrics (${config.keyFingerprint}).")
                } else {
                    localPrefs.clearBiometricWrappedKey()
                    BiometricVaultManager.deleteKeystoreKey()
                    _vaultErrorMessage.value = "Stored biometric key could not verify this vault. Unlock with Master Passphrase."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BiometricKeyInvalidatedException) {
                localPrefs.clearBiometricWrappedKey()
                _vaultErrorMessage.value = e.message ?: "Biometrics changed. Unlock with Master Passphrase to re-enable."
            } catch (e: Exception) {
                _vaultErrorMessage.value = e.localizedMessage ?: "Biometric unlock failed. Use your Master Passphrase."
            } finally {
                _vaultBusy.value = false
            }
        }
    }

    fun reportVaultBiometricError(message: String, isUserCanceled: Boolean) {
        if (!isUserCanceled && message.isNotBlank()) {
            _vaultErrorMessage.value = message
        }
    }

    fun lockVault(
        reasonBanner: String? = null,
        reason: VaultLockReason = VaultLockReason.MANUAL,
        keepModalOpenForReauth: Boolean = false
    ) {
        val wasUnlocked = _vaultKey.value != null
        vaultAutoLockJob?.cancel()
        vaultAutoLockJob = null
        _vaultAutoLockRemainingSec.value = 0
        _vaultKey.value = null
        _offlineReaderState.value = null
        _vaultLockReason.value = reason
        _vaultLockEventId.update { it + 1 }
        if (!keepModalOpenForReauth && _activeOverlay.value == ActiveOverlay.PASSWORD_VAULT) {
            _activeOverlay.value = ActiveOverlay.NONE
        }
        if (wasUnlocked && !reasonBanner.isNullOrBlank()) {
            showTransientBanner(reasonBanner)
        }
    }

    fun setVaultAutoLockMinutes(minutes: Int) {
        val clamped = if (minutes <= 0) 0 else minutes.coerceIn(1, 60)
        viewModelScope.launch {
            localPrefs.setVaultAutoLockMinutes(clamped)
            if (_vaultKey.value != null) {
                restartVaultAutoLockTimer(overrideMinutes = clamped)
            }
            val label = if (clamped == 0) "disabled" else "set to $clamped min"
            showTransientBanner("Vault auto-lock timer $label.")
        }
    }

    fun setVaultLockOnBackground(enabled: Boolean) {
        viewModelScope.launch {
            localPrefs.setVaultLockOnBackground(enabled)
        }
    }

    fun touchVaultActivity() {
        if (_vaultKey.value != null) {
            restartVaultAutoLockTimer()
        }
    }

    @Volatile
    private var awaitingSystemPickerUntilMs: Long = 0L
    private var clearPickerFlagJob: Job? = null

    fun markAwaitingSystemPicker() {
        clearPickerFlagJob?.cancel()
        clearPickerFlagJob = null
        awaitingSystemPickerUntilMs = System.currentTimeMillis() + 120_000L
    }

    fun clearAwaitingSystemPicker() {
        clearPickerFlagJob?.cancel()
        clearPickerFlagJob = null
        awaitingSystemPickerUntilMs = 0L
    }

    fun onAppMovedToBackground() {
        if (System.currentTimeMillis() < awaitingSystemPickerUntilMs) {
            return
        }
        lockSecretMediaVault()
        if (vaultLockOnBackground.value && _vaultKey.value != null) {
            val vaultWasOpen = _activeOverlay.value == ActiveOverlay.PASSWORD_VAULT
            pendingBiometricReauthOnResume = true
            lockVault(
                reasonBanner = "Password Vault auto-locked on app switch.",
                reason = VaultLockReason.BACKGROUND,
                keepModalOpenForReauth = vaultWasOpen
            )
        }
    }

    fun onAppResumedToForeground() {
        if (awaitingSystemPickerUntilMs > 0L) {
            clearPickerFlagJob?.cancel()
            clearPickerFlagJob = viewModelScope.launch {
                delay(1500L)
                awaitingSystemPickerUntilMs = 0L
            }
        }
        if (pendingBiometricReauthOnResume && _vaultKey.value == null) {
            pendingBiometricReauthOnResume = false
            if (_activeOverlay.value == ActiveOverlay.PASSWORD_VAULT) {
                _vaultLockEventId.update { it + 1 }
            }
        }
    }

    private fun restartVaultAutoLockTimer(overrideMinutes: Int? = null) {
        vaultAutoLockJob?.cancel()
        vaultAutoLockJob = null
        if (_vaultKey.value == null) {
            _vaultAutoLockRemainingSec.value = 0
            return
        }
        val minutes = overrideMinutes ?: vaultAutoLockMinutes.value
        if (minutes <= 0) {
            _vaultAutoLockRemainingSec.value = 0
            return
        }
        val totalSeconds = minutes * 60
        _vaultAutoLockRemainingSec.value = totalSeconds
        vaultAutoLockJob = viewModelScope.launch {
            var remaining = totalSeconds
            while (isActive && remaining > 0 && _vaultKey.value != null) {
                delay(1000L)
                remaining -= 1
                _vaultAutoLockRemainingSec.value = remaining.coerceAtLeast(0)
            }
            if (isActive && remaining <= 0 && _vaultKey.value != null) {
                val vaultCurrentlyOpen = _activeOverlay.value == ActiveOverlay.PASSWORD_VAULT
                lockVault(
                    reasonBanner = "Password Vault auto-locked after $minutes min of inactivity.",
                    reason = VaultLockReason.INACTIVITY,
                    keepModalOpenForReauth = vaultCurrentlyOpen
                )
            }
        }
    }

    // --- IN-BROWSER COUNTRY VPN & RANDOM LOCATION ROTATION BUFFER ---

    fun refreshVpnDirectory() {
        ensureVpnDeviceSupportChecked()
        if (_vpnState.value.isRefreshingDirectory) return
        viewModelScope.launch {
            _vpnState.update { cur ->
                cur.copy(
                    isRefreshingDirectory = true,
                    status = if (cur.status == VpnConnectionStatus.DISCONNECTED || cur.status == VpnConnectionStatus.ERROR) {
                        VpnConnectionStatus.FETCHING_SERVERS
                    } else {
                        cur.status
                    },
                    statusDetail = if (cur.activeServer == null) "Fetching live global country servers..." else cur.statusDetail,
                    errorMessage = null
                )
            }
            val result = vpnProxyManager.fetchLiveDirectoryServers()
            result.onSuccess { servers ->
                val countries = servers.map { it.countryCode }.distinct().size
                _vpnState.update { cur ->
                    val nextStatus = if (cur.status == VpnConnectionStatus.FETCHING_SERVERS) {
                        VpnConnectionStatus.DISCONNECTED
                    } else {
                        cur.status
                    }
                    cur.copy(
                        status = nextStatus,
                        directoryServers = servers,
                        isRefreshingDirectory = false,
                        lastUpdatedMillis = System.currentTimeMillis(),
                        statusDetail = if (cur.activeServer == null) {
                            "Loaded ${servers.size} live servers across $countries countries"
                        } else {
                            cur.statusDetail
                        },
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _vpnState.update { cur ->
                    val nextStatus = if (cur.status == VpnConnectionStatus.FETCHING_SERVERS) {
                        VpnConnectionStatus.DISCONNECTED
                    } else {
                        cur.status
                    }
                    cur.copy(
                        status = nextStatus,
                        isRefreshingDirectory = false,
                        errorMessage = err.localizedMessage ?: "Failed to refresh live country servers."
                    )
                }
            }
        }
    }

    fun connectToVpnServer(server: VpnServerEndpoint, isRotationHop: Boolean = false) {
        ensureVpnDeviceSupportChecked()
        vpnConnectJob?.cancel()
        vpnConnectJob = viewModelScope.launch {
            val validationError = VpnProxyManager.validateServerEndpoint(server.protocol, server.host, server.port)
            if (validationError != null) {
                _vpnState.update { it.copy(errorMessage = validationError) }
                return@launch
            }
            _vpnState.update { cur ->
                cur.copy(
                    status = if (isRotationHop) VpnConnectionStatus.ROTATING else VpnConnectionStatus.PROBING,
                    statusDetail = "Probing ${server.countryName} (${server.protocol.label})...",
                    errorMessage = null
                )
            }
            val measuredLatency = vpnProxyManager.probeTcpLatencyMs(server.host, server.port)
            if (measuredLatency == null) {
                _vpnState.update { cur ->
                    cur.copy(
                        status = if (cur.activeServer != null) VpnConnectionStatus.CONNECTED else VpnConnectionStatus.ERROR,
                        statusDetail = if (cur.activeServer != null) {
                            "Still connected to ${cur.activeServer.countryName}"
                        } else {
                            "Relay unreachable"
                        },
                        errorMessage = "${server.countryName} relay (${server.host}:${server.port}) did not respond. Try another server or Refresh."
                    )
                }
                return@launch
            }

            val liveServer = server.copy(latencyMs = measuredLatency)
            val applyResult = vpnProxyManager.applyProxyOverride(liveServer)
            applyResult.onFailure { err ->
                _vpnState.update { cur ->
                    cur.copy(
                        status = VpnConnectionStatus.ERROR,
                        errorMessage = err.localizedMessage ?: "Could not apply WebView proxy override."
                    )
                }
                return@launch
            }

            val bufferMins = _vpnState.value.rotationBufferMinutes
            _vpnState.update { cur ->
                cur.copy(
                    status = VpnConnectionStatus.CONNECTED,
                    activeServer = liveServer,
                    verifiedPublicIp = null,
                    verifiedCountry = null,
                    rotationRemainingSec = if (bufferMins > 0) bufferMins * 60 else 0,
                    statusDetail = "Connected • ${liveServer.countryName} (${liveServer.protocol.label}, ${measuredLatency}ms)",
                    errorMessage = null
                )
            }
            restartVpnRotationTimer(bufferMins)
            showTransientBanner(
                if (isRotationHop) {
                    "VPN rotated to ${liveServer.countryName} (${liveServer.countryCode})."
                } else {
                    "VPN connected to ${liveServer.countryName} (${liveServer.countryCode})."
                }
            )

            // Verify real routed public IP & exit country asynchronously
            val verified = vpnProxyManager.verifyPublicIpAndCountry(liveServer)
            if (verified != null && _vpnState.value.activeServer?.id == liveServer.id) {
                _vpnState.update { cur ->
                    cur.copy(
                        verifiedPublicIp = verified.first,
                        verifiedCountry = verified.second
                    )
                }
            }
        }
    }

    fun connectToVpnCountry(countryCode: String, isRotationHop: Boolean = false) {
        val targetCode = countryCode.trim().uppercase(Locale.US)
        val combined = _vpnState.value.customServers + _vpnState.value.directoryServers
        val candidates = combined.filter { it.countryCode.equals(targetCode, ignoreCase = true) }
        if (candidates.isEmpty()) {
            _vpnState.update { it.copy(errorMessage = "No servers available for $targetCode. Refresh live directory first.") }
            return
        }

        vpnConnectJob?.cancel()
        vpnConnectJob = viewModelScope.launch {
            val countryName = candidates.first().countryName
            _vpnState.update { cur ->
                cur.copy(
                    status = if (isRotationHop) VpnConnectionStatus.ROTATING else VpnConnectionStatus.PROBING,
                    statusDetail = "Finding fastest reachable $countryName server...",
                    errorMessage = null
                )
            }

            var liveMatch: VpnServerEndpoint? = null
            for (candidate in candidates.take(6)) {
                val ms = vpnProxyManager.probeTcpLatencyMs(candidate.host, candidate.port)
                if (ms != null) {
                    liveMatch = candidate.copy(latencyMs = ms)
                    break
                }
            }

            if (liveMatch == null) {
                _vpnState.update { cur ->
                    cur.copy(
                        status = if (cur.activeServer != null) VpnConnectionStatus.CONNECTED else VpnConnectionStatus.ERROR,
                        errorMessage = "No $countryName relay responded in time. Try refreshing live servers or another country."
                    )
                }
                return@launch
            }

            val applyResult = vpnProxyManager.applyProxyOverride(liveMatch)
            applyResult.onFailure { err ->
                _vpnState.update { cur ->
                    cur.copy(
                        status = VpnConnectionStatus.ERROR,
                        errorMessage = err.localizedMessage ?: "Failed to apply proxy rule."
                    )
                }
                return@launch
            }

            val bufferMins = _vpnState.value.rotationBufferMinutes
            _vpnState.update { cur ->
                cur.copy(
                    status = VpnConnectionStatus.CONNECTED,
                    activeServer = liveMatch,
                    verifiedPublicIp = null,
                    verifiedCountry = null,
                    rotationRemainingSec = if (bufferMins > 0) bufferMins * 60 else 0,
                    statusDetail = "Connected • ${liveMatch.countryName} (${liveMatch.protocol.label}, ${liveMatch.latencyMs}ms)",
                    errorMessage = null
                )
            }
            restartVpnRotationTimer(bufferMins)
            showTransientBanner(
                if (isRotationHop) {
                    "VPN rotated to ${liveMatch.countryName} (${liveMatch.countryCode})."
                } else {
                    "VPN connected to ${liveMatch.countryName} (${liveMatch.countryCode})."
                }
            )

            val verified = vpnProxyManager.verifyPublicIpAndCountry(liveMatch)
            if (verified != null && _vpnState.value.activeServer?.id == liveMatch.id) {
                _vpnState.update { cur ->
                    cur.copy(
                        verifiedPublicIp = verified.first,
                        verifiedCountry = verified.second
                    )
                }
            }
        }
    }

    fun disconnectVpn() {
        vpnConnectJob?.cancel()
        vpnRotationJob?.cancel()
        vpnRotationJob = null
        viewModelScope.launch {
            vpnProxyManager.clearProxyOverride()
            _vpnState.update { cur ->
                cur.copy(
                    status = VpnConnectionStatus.DISCONNECTED,
                    activeServer = null,
                    verifiedPublicIp = null,
                    verifiedCountry = null,
                    rotationRemainingSec = 0,
                    statusDetail = "Direct connection (VPN Off)",
                    errorMessage = null
                )
            }
            showTransientBanner("VPN disconnected — direct browser connection restored.")
        }
    }

    fun hopToRandomDifferentCountry() {
        val state = _vpnState.value
        val combined = state.customServers + state.directoryServers
        if (combined.isEmpty()) {
            refreshVpnDirectory()
            showTransientBanner("Loading live country servers first...")
            return
        }
        val currentCode = state.activeServer?.countryCode
        vpnConnectJob?.cancel()
        vpnConnectJob = viewModelScope.launch {
            val triedCountries = mutableSetOf<String>()
            if (!currentCode.isNullOrBlank()) triedCountries += currentCode.uppercase(Locale.US)

            _vpnState.update { cur ->
                cur.copy(
                    status = VpnConnectionStatus.ROTATING,
                    statusDetail = "Hopping to a random different country...",
                    errorMessage = null
                )
            }

            // Try up to 6 distinct random countries to guarantee a live reachable hop
            var connectedServer: VpnServerEndpoint? = null
            repeat(6) {
                if (connectedServer != null) return@repeat
                val pool = combined.filterNot { it.countryCode.uppercase(Locale.US) in triedCountries }
                val nextCode = vpnProxyManager.pickRandomDifferentCountry(
                    servers = pool.ifEmpty { combined },
                    currentCountryCode = currentCode
                ) ?: return@repeat
                triedCountries += nextCode

                val candidates = combined.filter { it.countryCode.equals(nextCode, ignoreCase = true) }.take(3)
                for (cand in candidates) {
                    val ms = vpnProxyManager.probeTcpLatencyMs(cand.host, cand.port)
                    if (ms != null) {
                        connectedServer = cand.copy(latencyMs = ms)
                        break
                    }
                }
            }

            val chosen = connectedServer
            if (chosen == null) {
                _vpnState.update { cur ->
                    cur.copy(
                        status = if (cur.activeServer != null) VpnConnectionStatus.CONNECTED else VpnConnectionStatus.ERROR,
                        errorMessage = "No reachable alternate country relay found. Refresh live directory and retry."
                    )
                }
                if (_vpnState.value.status == VpnConnectionStatus.CONNECTED) {
                    restartVpnRotationTimer(_vpnState.value.rotationBufferMinutes)
                }
                return@launch
            }

            val applyResult = vpnProxyManager.applyProxyOverride(chosen)
            applyResult.onFailure { err ->
                _vpnState.update { cur ->
                    cur.copy(
                        status = if (cur.activeServer != null) VpnConnectionStatus.CONNECTED else VpnConnectionStatus.ERROR,
                        errorMessage = err.localizedMessage ?: "Could not rotate proxy rule."
                    )
                }
                return@launch
            }

            val bufferMins = _vpnState.value.rotationBufferMinutes
            _vpnState.update { cur ->
                cur.copy(
                    status = VpnConnectionStatus.CONNECTED,
                    activeServer = chosen,
                    verifiedPublicIp = null,
                    verifiedCountry = null,
                    rotationRemainingSec = if (bufferMins > 0) bufferMins * 60 else 0,
                    statusDetail = "Rotated • ${chosen.countryName} (${chosen.protocol.label}, ${chosen.latencyMs}ms)",
                    errorMessage = null
                )
            }
            restartVpnRotationTimer(bufferMins)
            showTransientBanner("VPN hopped to ${chosen.countryName} (${chosen.countryCode}).")

            val verified = vpnProxyManager.verifyPublicIpAndCountry(chosen)
            if (verified != null && _vpnState.value.activeServer?.id == chosen.id) {
                _vpnState.update { cur ->
                    cur.copy(
                        verifiedPublicIp = verified.first,
                        verifiedCountry = verified.second
                    )
                }
            }
        }
    }

    fun setVpnRotationBufferMinutes(minutes: Int) {
        val clamped = if (minutes <= 0) 0 else minutes.coerceIn(1, 60)
        viewModelScope.launch {
            localPrefs.setVpnRotationBufferMinutes(clamped)
            showTransientBanner(
                if (clamped == 0) "VPN location rotation buffer turned off."
                else "VPN will hop to a random country every $clamped min."
            )
        }
    }

    fun addCustomVpnServer(
        countryCode: String,
        label: String,
        protocol: VpnProtocol,
        host: String,
        port: Int,
        username: String,
        password: String
    ): String? {
        val cleanCode = countryCode.trim().uppercase(Locale.US)
        if (cleanCode.length != 2 || !cleanCode.all { it in 'A'..'Z' }) {
            return "Enter a valid 2-letter ISO country code (e.g. US, DE, JP)."
        }
        val endpointErr = VpnProxyManager.validateServerEndpoint(protocol, host, port)
        if (endpointErr != null) return endpointErr

        val countryName = VpnProxyManager.countryNameForCode(cleanCode)
        val cleanLabel = label.trim().ifBlank { "$countryName Custom" }.take(60)
        val newServer = VpnServerEndpoint(
            id = "custom_${UUID.randomUUID().toString().take(10)}",
            countryCode = cleanCode,
            countryName = countryName,
            label = cleanLabel,
            protocol = protocol,
            host = host.trim(),
            port = port,
            username = username.trim().take(120),
            password = password.take(200),
            isCustom = true
        )
        val updated = (_vpnState.value.customServers.filterNot {
            it.host == newServer.host && it.port == newServer.port && it.protocol == newServer.protocol
        } + newServer)
        _vpnState.update { it.copy(customServers = updated, errorMessage = null) }
        viewModelScope.launch {
            localPrefs.saveVpnCustomServersJson(VpnProxyManager.serializeCustomServers(updated))
        }
        showTransientBanner("Saved custom $countryName (${protocol.label}) relay.")
        return null
    }

    fun deleteCustomVpnServer(serverId: String) {
        val currentActive = _vpnState.value.activeServer
        val updated = _vpnState.value.customServers.filterNot { it.id == serverId }
        _vpnState.update { it.copy(customServers = updated) }
        viewModelScope.launch {
            localPrefs.saveVpnCustomServersJson(VpnProxyManager.serializeCustomServers(updated))
        }
        if (currentActive?.id == serverId) {
            disconnectVpn()
        }
        showTransientBanner("Custom VPN server removed.")
    }

    private fun restartVpnRotationTimer(minutes: Int) {
        vpnRotationJob?.cancel()
        vpnRotationJob = null
        if (minutes <= 0 || _vpnState.value.status != VpnConnectionStatus.CONNECTED) {
            _vpnState.update { it.copy(rotationRemainingSec = 0) }
            return
        }
        val totalSeconds = minutes * 60
        _vpnState.update { it.copy(rotationRemainingSec = totalSeconds) }
        vpnRotationJob = viewModelScope.launch {
            var remaining = totalSeconds
            while (isActive && remaining > 0 && _vpnState.value.status == VpnConnectionStatus.CONNECTED) {
                delay(1000L)
                remaining -= 1
                _vpnState.update { it.copy(rotationRemainingSec = remaining.coerceAtLeast(0)) }
            }
            if (isActive && remaining <= 0 && _vpnState.value.status == VpnConnectionStatus.CONNECTED) {
                hopToRandomDifferentCountry()
            }
        }
    }

    // --- GEMINI AI INLINE WEBPAGE TRANSLATION ---

    fun setPreferredTranslateLanguage(code: String) {
        val valid = GeminiPageTranslator.findLanguage(code).code
        viewModelScope.launch {
            localPrefs.setPreferredTranslateLanguage(valid)
        }
    }

    fun openTranslationBar(tabId: String) {
        val pref = preferredTranslateLanguage.value
        _translationByTab.update { map ->
            val existing = map[tabId] ?: TabTranslationState(targetLanguageCode = pref)
            map + (tabId to existing.copy(isBarOpen = true))
        }
    }

    fun closeTranslationBar(tabId: String) {
        translationJobs.remove(tabId)?.cancel()
        _translationByTab.update { map ->
            val existing = map[tabId] ?: return@update map
            map + (tabId to existing.copy(isBarOpen = false))
        }
    }

    fun markTabTranslationExtracting(tabId: String, targetLanguageCode: String) {
        translationJobs.remove(tabId)?.cancel()
        val normalized = GeminiPageTranslator.findLanguage(targetLanguageCode).code
        _translationByTab.update { map ->
            val prev = map[tabId] ?: TabTranslationState(targetLanguageCode = normalized)
            map + (tabId to prev.copy(
                isBarOpen = true,
                status = PageTranslationStatus.EXTRACTING,
                targetLanguageCode = normalized,
                translatedBlocks = 0,
                totalBlocks = 0,
                errorMessage = null
            ))
        }
    }

    fun translateExtractedSegments(
        tabId: String,
        segmentsJson: String,
        pageTitle: String,
        targetLanguageCode: String,
        onApplyTranslations: (translationsJson: String) -> Unit
    ) {
        translationJobs.remove(tabId)?.cancel()
        val targetLang = GeminiPageTranslator.findLanguage(targetLanguageCode)
        viewModelScope.launch {
            localPrefs.setPreferredTranslateLanguage(targetLang.code)
        }

        val parsedSegments = try {
            val arr = JSONArray(segmentsJson)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optInt("id", -1)
                    val text = obj.optString("text", "")
                    if (id >= 0 && text.isNotBlank()) {
                        add(PageTextSegment(id = id, text = text))
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }

        if (parsedSegments.isEmpty()) {
            _translationByTab.update { map ->
                map + (tabId to TabTranslationState(
                    isBarOpen = true,
                    status = PageTranslationStatus.ERROR,
                    targetLanguageCode = targetLang.code,
                    errorMessage = "No translatable text found on this page."
                ))
            }
            return
        }

        val total = parsedSegments.size
        _translationByTab.update { map ->
            map + (tabId to TabTranslationState(
                isBarOpen = true,
                status = PageTranslationStatus.TRANSLATING,
                targetLanguageCode = targetLang.code,
                translatedBlocks = 0,
                totalBlocks = total,
                errorMessage = null
            ))
        }

        translationJobs[tabId] = viewModelScope.launch {
            try {
                val chunks = parsedSegments.chunked(32)
                var translatedSoFar = 0
                var detectedSource = ""

                for (chunk in chunks) {
                    val batch = geminiTranslator.translateBatch(
                        segments = chunk,
                        targetLanguage = targetLang,
                        pageTitle = pageTitle
                    )
                    if (detectedSource.isBlank() && batch.detectedSourceLanguage.isNotBlank()) {
                        detectedSource = batch.detectedSourceLanguage
                    }
                    if (batch.translations.isNotEmpty()) {
                        val outObj = JSONObject()
                        batch.translations.forEach { (id, txt) ->
                            outObj.put(id.toString(), txt)
                        }
                        onApplyTranslations(outObj.toString())
                    }
                    translatedSoFar = (translatedSoFar + chunk.size).coerceAtMost(total)
                    _translationByTab.update { map ->
                        val cur = map[tabId] ?: return@update map
                        map + (tabId to cur.copy(
                            detectedSourceLanguage = detectedSource.ifBlank { cur.detectedSourceLanguage },
                            translatedBlocks = translatedSoFar,
                            totalBlocks = total,
                            hasCachedTranslation = true
                        ))
                    }
                }

                _translationByTab.update { map ->
                    val cur = map[tabId] ?: return@update map
                    map + (tabId to cur.copy(
                        status = PageTranslationStatus.TRANSLATED,
                        detectedSourceLanguage = detectedSource.ifBlank { "Auto" },
                        translatedBlocks = total,
                        totalBlocks = total,
                        errorMessage = null,
                        hasCachedTranslation = true
                    ))
                }
            } catch (e: TimeoutCancellationException) {
                _translationByTab.update { map ->
                    val cur = map[tabId] ?: return@update map
                    map + (tabId to cur.copy(
                        status = PageTranslationStatus.ERROR,
                        errorMessage = "Gemini translation timed out. Please retry."
                    ))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Gemini webpage translation failed", e)
                _translationByTab.update { map ->
                    val cur = map[tabId] ?: return@update map
                    map + (tabId to cur.copy(
                        status = PageTranslationStatus.ERROR,
                        errorMessage = e.localizedMessage?.take(140) ?: "Translation failed. Check your connection and retry."
                    ))
                }
            }
        }
    }

    fun setTabTranslationDisplayMode(tabId: String, showTranslated: Boolean) {
        _translationByTab.update { map ->
            val cur = map[tabId] ?: return@update map
            if (!cur.hasCachedTranslation) return@update map
            map + (tabId to cur.copy(
                status = if (showTranslated) PageTranslationStatus.TRANSLATED else PageTranslationStatus.SHOWING_ORIGINAL
            ))
        }
    }

    fun resetTabTranslation(tabId: String) {
        translationJobs.remove(tabId)?.cancel()
        _translationByTab.update { it - tabId }
    }

    // --- NAVIGATION, TABS & SPLIT-SCREEN ---

    fun setOverlay(overlay: ActiveOverlay) {
        if (overlay == ActiveOverlay.VPN_PROXY) {
            ensureVpnDeviceSupportChecked()
        }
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
        resetTabTranslation(tabId)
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
        resetTabTranslation(tabId)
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

    // --- CUSTOMIZABLE HOMEPAGE SHORTCUTS (ON-DEVICE ROOM) ---

    fun addShortcut(title: String, rawUrl: String, accentHex: String = "#2DD4BF") {
        val cleanTitle = title.trim().take(48)
        val normalizedUrl = resolveInputToUrl(rawUrl)
        if (cleanTitle.isBlank() || normalizedUrl.isBlank()) {
            showTransientBanner("Enter a valid shortcut title and web address.")
            return
        }
        viewModelScope.launch {
            val nextIndex = (shortcuts.value.maxOfOrNull { it.orderIndex } ?: -1) + 1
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

    fun deleteShortcut(shortcutId: String) {
        viewModelScope.launch {
            localShortcutDao.deleteById(shortcutId)
        }
    }

    // --- LOCAL 3-LAYER E2EE PASSWORD VAULT (ON-DEVICE ROOM SQLITE) ---

    fun saveVaultCredential(
        existingId: String?,
        siteName: String,
        siteUrl: String,
        username: String,
        password: String,
        notes: String
    ) {
        val key = _vaultKey.value ?: return
        touchVaultActivity()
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
            val id = existingId?.takeIf { it.isNotBlank() } ?: "vault_${UUID.randomUUID().toString().take(12)}"
            localVaultRepository.upsertCredential(
                LocalVaultCredentialEntity(
                    id = id,
                    encryptedPayload = env.ciphertextBase64,
                    iv = env.ivBase64,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            showTransientBanner("Password sealed locally with 3-Layer E2EE (AES-GCM + HKDF + HMAC).")
            if (settings.value.notificationsEnabled) {
                notificationManager.notifySyncUpdate("3-Layer encrypted password saved locally for ${siteName.trim()}")
            }
        }
    }

    fun deleteVaultCredential(itemId: String) {
        touchVaultActivity()
        viewModelScope.launch {
            localVaultRepository.deleteCredentialById(itemId)
            showTransientBanner("Credential removed from local vault.")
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

    // --- OFFLINE READING & CACHED PAGES (ON-DEVICE ROOM) ---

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
                    showTransientBanner("Unlock your Local Vault to read encrypted snapshots.")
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
        }
    }

    fun deleteReadingPage(item: ReadingListItem) {
        viewModelScope.launch {
            cachedPageDao.deleteByUrlHash(localOwnerId, item.urlHash)
            showTransientBanner("Removed \"${item.title}\" from offline reading list.")
        }
    }

    // --- PREFERENCES (LOCAL DATASTORE) ---

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { localPrefs.setThemeMode(mode) }
    }

    fun setAdBlockEnabled(enabled: Boolean) {
        viewModelScope.launch { localPrefs.setAdBlockEnabled(enabled) }
    }

    fun setHttpsOnlyEnabled(enabled: Boolean) {
        viewModelScope.launch { localPrefs.setHttpsOnlyEnabled(enabled) }
    }

    fun setDarkWebPagesEnabled(enabled: Boolean) {
        viewModelScope.launch { localPrefs.setDarkWebPagesEnabled(enabled) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { localPrefs.setNotificationsEnabled(enabled) }
    }

    fun setSearchEngine(engine: SearchEngine) {
        viewModelScope.launch { localPrefs.setSearchEngine(engine) }
    }

    fun sendTestSecurityNotification() {
        notificationManager.notifySecurityAlert(
            title = "Velo Privacy Shield Active",
            body = "Privacy shield verified • ${settings.value.trackersBlockedTotal} trackers blocked."
        )
        showTransientBanner("Real-time security alert dispatched.")
    }

    // --- LOCAL DECRYPTION HELPER ---

    private fun decryptLocalVaultItem(doc: LocalVaultCredentialEntity, key: SecretKey): VaultCredential? {
        return try {
            val json = JSONObject(E2EECryptoEngine.decryptAuto(doc.encryptedPayload, doc.iv, key))
            VaultCredential(
                id = doc.id,
                siteName = json.optString("siteName", "Account"),
                siteUrl = json.optString("siteUrl", ""),
                username = json.optString("username", ""),
                password = json.optString("password", ""),
                notes = json.optString("notes", ""),
                updatedAtMillis = doc.updatedAtMillis
            )
        } catch (_: Exception) {
            null
        }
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

        // Always route through Velo's crash-safe IO Stream Engine + MediaStore publisher first.
        // This avoids OEM Android DownloadManager crashes/SecurityExceptions on Android 10-16,
        // guarantees a readable app-private copy, and publishes directly to Downloads/Velo & Gallery.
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
        var queuedCount = 0
        var skippedRestrictedCount = 0

        // Queue all detected video & audio streams simultaneously through Velo's crash-safe stream engine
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
            queuedCount++
            startInAppStreamingDownload(
                cleanUrl = cleanUrl,
                suggestedTitle = video.fileName.ifBlank { video.title },
                qualityLabel = if (isHls) {
                    video.qualityLabel.ifBlank { "HLS" }
                } else {
                    video.qualityLabel.ifBlank { video.formatLabel.ifBlank { if (video.isAudio) "Audio" else "Video" } }
                },
                userAgent = "",
                contentDisposition = "",
                mimeType = if (isHls) {
                    "application/vnd.apple.mpegurl"
                } else {
                    video.mimeType.ifBlank { VideoDownloadEngine.inferFormatAndMime(cleanUrl, "").second }
                },
                referer = effectiveReferer,
                autoOpenIfPdf = false,
                silentBanner = true
            )
        }

        when {
            queuedCount > 0 -> {
                val skipNote = if (skippedRestrictedCount > 0) " ($skippedRestrictedCount DRM/restricted skipped)" else ""
                showTransientBanner("Queued $queuedCount video/audio stream(s) to Downloads/Velo$skipNote.")
            }
            skippedRestrictedCount > 0 -> {
                showTransientBanner("Detected videos are on DRM-restricted hosts and cannot be downloaded.")
            }
            else -> {
                showTransientBanner("No downloadable video or audio streams detected on this page.")
            }
        }
    }

    @Suppress("unused")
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
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    systemDownloadManager.enqueueSystemDownload(
                        url = url,
                        suggestedFileName = suggestedTitle,
                        contentDisposition = contentDisposition,
                        mimeType = mimeType,
                        referer = referer,
                        userAgent = userAgent
                    )
                } catch (t: Throwable) {
                    Result.failure(IllegalStateException(t.localizedMessage ?: "DownloadManager unavailable"))
                }
            }
            result.onSuccess { enq ->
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
        }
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

        try {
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
        } catch (t: Throwable) {
            Log.w(TAG, "finalizeSystemDownload failed safely", t)
            showTransientBanner("Downloaded \"${meta.title}\".")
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
        try {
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
            val localFile = java.io.File(done.localPath)
            val storageState = _deviceStorageState.value
            val mirroredToFolder = if (
                storageState.status == StorageConnectionStatus.CONNECTED &&
                storageState.mirrorDownloadsToConnectedFolder &&
                storageState.treeUriString.isNotBlank() &&
                localFile.exists()
            ) {
                storageEngine.mirrorFileToConnectedFolder(
                    treeUriString = storageState.treeUriString,
                    sourceFile = localFile,
                    displayName = localFile.name.ifBlank { done.title },
                    mimeType = done.mimeType
                )
            } else {
                false
            }
            if (mirroredToFolder && storageState.breadcrumbs.size == 1) {
                refreshConnectedStorageFolder()
            }

            if (settings.value.notificationsEnabled) {
                val shareUri = try {
                    VeloFileSharing.getShareableUri(appContext, localFile)
                } catch (_: Throwable) {
                    null
                }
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
                mirroredToFolder && done.savedToPublicDownloads -> " • Saved in Downloads/Velo & ${storageState.rootLabel}"
                mirroredToFolder -> " • Saved in ${storageState.rootLabel}"
                done.savedToPublicDownloads && done.savedToGallery -> " • Saved in Downloads/Velo & Gallery"
                done.savedToPublicDownloads -> " • Saved in Downloads/Velo"
                done.savedToGallery -> " • Saved in Gallery"
                else -> " • Saved in Velo Downloads"
            }

            if (done.mimeType.equals("application/pdf", ignoreCase = true) ||
                done.formatLabel.equals("PDF", ignoreCase = true)
            ) {
                pdfEngine.importPdfFromFile(localFile, done.title)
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
        } catch (t: Throwable) {
            Log.w(TAG, "handleCompletedDownload error handled safely", t)
            showTransientBanner("Downloaded \"${done.title}\".")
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
                val res = VeloFileSharing.openSourceExternally(
                    context = appContext,
                    rawSource = item.localPath,
                    mimeType = item.mimeType,
                    title = item.title
                )
                res.onFailure {
                    showTransientBanner("Saved in Downloads/Velo (${item.title}). Use Share to send it to another app.")
                }
            }
        }
    }

    fun openExternalFile(
        request: ExternalOpenRequest,
        returnTo: ActiveOverlay = ActiveOverlay.NONE
    ) {
        val uri = try {
            request.uriString.toUri()
        } catch (_: Throwable) {
            showTransientBanner("Unable to open selected file.")
            return
        }
        viewModelScope.launch {
            val (displayName, resolvedMime) = withContext(Dispatchers.IO) {
                val mime = request.mimeType?.takeIf { it.isNotBlank() && it != "*/*" }
                    ?: try { appContext.contentResolver.getType(uri) } catch (_: Throwable) { null }
                    ?: ""
                val name = request.displayNameHint?.takeIf { it.isNotBlank() }
                    ?: resolveUriDisplayName(uri)
                    ?: uri.lastPathSegment?.substringAfterLast('/')?.take(64)
                    ?: "External File"
                name to mime.lowercase(Locale.US)
            }
            val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
            val nameLower = displayName.lowercase(Locale.US)
            val pathLower = uri.path?.lowercase(Locale.US).orEmpty()

            val isPdf = resolvedMime == "application/pdf" || nameLower.endsWith(".pdf") || pathLower.endsWith(".pdf")
            val isVideo = com.example.media.VideoFormatRegistry.isVideoSource(displayName, resolvedMime) ||
                com.example.media.VideoFormatRegistry.isVideoSource(uri.toString(), resolvedMime)
            val isImage = resolvedMime.startsWith("image/") ||
                listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".heic", ".avif").any { nameLower.endsWith(it) || pathLower.endsWith(it) }
            val isAudio = !isVideo && (resolvedMime.startsWith("audio/") ||
                listOf(".mp3", ".m4a", ".wav", ".ogg", ".flac", ".aac", ".opus").any { nameLower.endsWith(it) || pathLower.endsWith(it) })
            val isText = resolvedMime.startsWith("text/") ||
                resolvedMime == "application/json" ||
                resolvedMime == "application/xml" ||
                listOf(".txt", ".json", ".md", ".csv", ".log", ".xml", ".html", ".htm", ".yaml", ".yml", ".ini", ".kt", ".js").any {
                    nameLower.endsWith(it) || pathLower.endsWith(it)
                }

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
                        returnTo = returnTo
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
                        returnTo = returnTo
                    )
                }
                isImage -> {
                    openImageViewer(
                        request = ImageViewerRequest(
                            title = displayName,
                            source = uri.toString(),
                            isContentUri = scheme == "content"
                        ),
                        returnTo = returnTo
                    )
                }
                isText && scheme == "content" -> {
                    val preview = storageEngine.readTextPreview(uri)
                    preview.onSuccess { content ->
                        _textFilePreview.value = displayName to content
                    }.onFailure { err ->
                        showTransientBanner(err.localizedMessage ?: "Unable to preview \"$displayName\".")
                    }
                }
                else -> {
                    val res = VeloFileSharing.openSourceExternally(
                        context = appContext,
                        rawSource = uri.toString(),
                        mimeType = resolvedMime.ifBlank { "*/*" },
                        title = displayName
                    )
                    res.onFailure {
                        showTransientBanner("No app found to open \"$displayName\". Try sharing it instead.")
                    }
                }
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
        val targetOwner = if (request.isAudioOnly) PlaybackOwner.FULL_AUDIO else PlaybackOwner.FULL_VIDEO
        mediaCoordinator.pauseCompetingOwners(exclude = targetOwner)
        _floatingPipRequest.value = null
        returnOverlayAfterMedia = returnTo
        _videoPlayerRequest.value = request
        _activeOverlay.value = ActiveOverlay.VIDEO_PLAYER
    }

    fun minimizePlayerToFloatingPip(request: VideoPlayerRequest, positionMs: Int) {
        mediaCoordinator.pauseCompetingOwners(exclude = PlaybackOwner.FLOATING_PIP)
        _videoPlayerRequest.value = null
        _activeOverlay.value = ActiveOverlay.NONE
        _floatingPipRequest.value = request.copy(
            initialPositionMs = positionMs.coerceAtLeast(0),
            startAsFloatingMini = true
        )
    }

    fun openFloatingPipForWebVideo(url: String, title: String, positionMs: Int) {
        if (url.isBlank()) return
        mediaCoordinator.pauseCompetingOwners(exclude = PlaybackOwner.FLOATING_PIP)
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
        val targetOwner = if (pipReq.isAudioOnly) PlaybackOwner.FULL_AUDIO else PlaybackOwner.FULL_VIDEO
        mediaCoordinator.pauseCompetingOwners(exclude = targetOwner)
        _floatingPipRequest.value = null
        _videoPlayerRequest.value = pipReq.copy(
            initialPositionMs = currentPositionMs.coerceAtLeast(0),
            startAsFloatingMini = false
        )
        _activeOverlay.value = ActiveOverlay.VIDEO_PLAYER
    }

    fun dismissFloatingPip() {
        mediaCoordinator.releasePlayback(PlaybackOwner.FLOATING_PIP)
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
        val activeOwner = mediaCoordinator.activeOwner.value
        if (activeOwner == PlaybackOwner.FULL_VIDEO || activeOwner == PlaybackOwner.FULL_AUDIO) {
            mediaCoordinator.releasePlayback(activeOwner)
            // Prevent ghost background audio notification after closing the player sheet
            if (_backgroundAudioActive.value) {
                _backgroundAudioActive.value = false
                MediaPlaybackForegroundService.stop(appContext)
            }
        }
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

    // --- UI/UX STYLE, LAYOUT & WALLPAPER CUSTOMIZATION ---

    fun selectUiStyle(style: BrowserUiStyle) {
        val current = appearanceConfig.value
        val updated = BrowserAppearanceConfig.defaultsForStyle(
            style = style,
            preserveCustomWallpaperPath = current.customWallpaperPath
        ).copy(
            // Preserve user's custom photo if they explicitly chose one
            wallpaperPreset = if (current.wallpaperPreset == WallpaperPreset.CUSTOM_PHOTO && current.customWallpaperPath.isNotBlank()) {
                WallpaperPreset.CUSTOM_PHOTO
            } else {
                BrowserAppearanceConfig.defaultsForStyle(style).wallpaperPreset
            },
            showAppsHub = current.showAppsHub,
            showTranslateButton = current.showTranslateButton,
            showVpnButton = current.showVpnButton,
            showVaultButton = current.showVaultButton,
            showVoiceSearchButton = current.showVoiceSearchButton,
            showDownloadsButton = current.showDownloadsButton,
            showHomeTelemetry = current.showHomeTelemetry
        )
        viewModelScope.launch {
            localPrefs.saveAppearanceConfig(updated)
            showTransientBanner("Switched UI style to ${style.label}.")
        }
    }

    fun updateAppearanceConfig(transform: (BrowserAppearanceConfig) -> BrowserAppearanceConfig) {
        val updated = transform(appearanceConfig.value)
        viewModelScope.launch {
            localPrefs.saveAppearanceConfig(updated)
        }
    }

    fun resetAppearanceToStyleDefaults() {
        val current = appearanceConfig.value
        val reset = BrowserAppearanceConfig.defaultsForStyle(
            style = current.uiStyle,
            preserveCustomWallpaperPath = current.customWallpaperPath
        )
        viewModelScope.launch {
            localPrefs.saveAppearanceConfig(reset)
            showTransientBanner("Reset layout & theme to ${current.uiStyle.label} defaults.")
        }
    }

    fun importCustomWallpaper(uri: Uri) {
        viewModelScope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                try {
                    val cr = appContext.contentResolver
                    val boundsOpts = android.graphics.BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                    }
                    cr.openInputStream(uri)?.use { stream ->
                        android.graphics.BitmapFactory.decodeStream(stream, null, boundsOpts)
                    }
                    val srcW = boundsOpts.outWidth.coerceAtLeast(1)
                    val srcH = boundsOpts.outHeight.coerceAtLeast(1)
                    val maxDim = 1440
                    var sample = 1
                    while (srcW / sample > maxDim || srcH / sample > maxDim) {
                        sample *= 2
                    }
                    val decodeOpts = android.graphics.BitmapFactory.Options().apply {
                        inSampleSize = sample
                    }
                    val bitmap = cr.openInputStream(uri)?.use { stream ->
                        android.graphics.BitmapFactory.decodeStream(stream, null, decodeOpts)
                    } ?: return@withContext null

                    // Clean up previous custom wallpaper files to keep storage tiny
                    appContext.filesDir.listFiles { f ->
                        f.name.startsWith("velo_custom_wallpaper_") && f.name.endsWith(".jpg")
                    }?.forEach { old ->
                        try { old.delete() } catch (_: Exception) {}
                    }

                    val outFile = java.io.File(
                        appContext.filesDir,
                        "velo_custom_wallpaper_${System.currentTimeMillis()}.jpg"
                    )
                    java.io.FileOutputStream(outFile).use { fos ->
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, fos)
                    }
                    bitmap.recycle()
                    outFile.absolutePath
                } catch (_: Throwable) {
                    null
                }
            }

            if (savedPath != null) {
                val updated = appearanceConfig.value.copy(
                    wallpaperPreset = WallpaperPreset.CUSTOM_PHOTO,
                    customWallpaperPath = savedPath
                )
                localPrefs.saveAppearanceConfig(updated)
                showTransientBanner("Custom wallpaper applied.")
            } else {
                showTransientBanner("Unable to load selected photo.")
            }
        }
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

        // Always read authoritative persisted config (prevents cold-start race leaking secret code to search)
        viewModelScope.launch {
            val existingConfig = secretVaultConfig.value ?: withContext(Dispatchers.IO) {
                localPrefs.secretVaultConfigFlow.first()
            }
            if (existingConfig == null) {
                if (trimmed == SecretMediaVaultManager.DEFAULT_SETUP_CODE) {
                    onSecretVaultTriggered()
                    _secretVaultError.value = null
                    _activeOverlay.value = ActiveOverlay.SECRET_VAULT_SETUP
                } else {
                    onProceedToWebNavigation()
                }
                return@launch
            }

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

    fun unlockSecretVaultWithCode(candidateCode: String) {
        val trimmed = candidateCode.trim()
        if (trimmed.length !in 4..24 || trimmed.contains(" ")) {
            _secretVaultError.value = "Secret code must be 4–24 characters with no spaces."
            return
        }
        viewModelScope.launch {
            _secretVaultBusy.value = true
            _secretVaultError.value = null
            try {
                val existingConfig = secretVaultConfig.value ?: withContext(Dispatchers.IO) {
                    localPrefs.secretVaultConfigFlow.first()
                }
                if (existingConfig == null) {
                    _secretVaultError.value = "Secret Vault is not set up yet."
                    return@launch
                }
                val derivedKey = withContext(Dispatchers.Default) {
                    secretVaultManager.verifyAndDeriveKey(trimmed, existingConfig)
                }
                if (derivedKey != null) {
                    _secretVaultKey.value = derivedKey
                    _secretVaultError.value = null
                    _activeOverlay.value = ActiveOverlay.SECRET_MEDIA_VAULT
                } else {
                    _secretVaultError.value = "Incorrect secret code. Try again."
                }
            } finally {
                _secretVaultBusy.value = false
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
            var lastErrorMsg: String? = null
            val needsDeleteConsent = mutableListOf<Uri>()
            try {
                for (uri in uris) {
                    val (mime, name) = withContext(Dispatchers.IO) {
                        val m = try { appContext.contentResolver.getType(uri).orEmpty() } catch (_: Throwable) { "" }
                        val n = resolveUriDisplayName(uri) ?: "Hidden_File_${System.currentTimeMillis() % 10000}"
                        m to n
                    }
                    val mediaType = forcedType ?: inferSecretMediaType(mime, name)

                    val encResult = withContext(Dispatchers.IO) {
                        try {
                            appContext.contentResolver.openInputStream(uri)?.use { input ->
                                secretVaultManager.encryptStreamToVault(input, key)
                            } ?: Result.failure(IllegalStateException("Could not open selected file."))
                        } catch (e: Throwable) {
                            Result.failure(e)
                        }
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
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                val mediaStoreUri = withContext(Dispatchers.IO) {
                                    resolveMediaStoreUri(uri)
                                }
                                if (mediaStoreUri != null) {
                                    needsDeleteConsent.add(mediaStoreUri)
                                }
                            }
                        }
                    }.onFailure { err ->
                        lastErrorMsg = err.localizedMessage
                    }
                }
                if (needsDeleteConsent.isNotEmpty()) {
                    _pendingDeleteOriginalUris.value = needsDeleteConsent
                }
                when {
                    hiddenCount == 0 -> showTransientBanner(
                        lastErrorMsg?.let { "Could not import media: $it" }
                            ?: "Could not import selected media into Secret Vault."
                    )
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

    private fun resolveMediaStoreUri(uri: Uri): Uri? {
        if (uri.authority == MediaStore.AUTHORITY) return uri
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val resolved = MediaStore.getMediaUri(appContext, uri)
                if (resolved != null && resolved.authority == MediaStore.AUTHORITY) {
                    return resolved
                }
            } catch (_: Exception) {
            }
        }
        if (uri.authority == "com.android.providers.media.documents" && DocumentsContract.isDocumentUri(appContext, uri)) {
            return try {
                val docId = DocumentsContract.getDocumentId(uri)
                val parts = docId.split(":")
                if (parts.size == 2) {
                    val id = parts[1].toLongOrNull() ?: return null
                    val baseUri = when (parts[0].lowercase()) {
                        "image" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                        "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                        else -> MediaStore.Files.getContentUri("external")
                    }
                    ContentUris.withAppendedId(baseUri, id)
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
        return null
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
                            .onFailure { err ->
                                showTransientBanner(err.localizedMessage ?: "Unable to decrypt image.")
                            }
                    }
                    SecretMediaType.VIDEO, SecretMediaType.AUDIO -> {
                        val nameExt = item.displayName.substringAfterLast('.', "")
                            .replace(Regex("[^a-zA-Z0-9]"), "")
                            .lowercase()
                            .takeIf { it.length in 2..5 }
                        val ext = nameExt ?: extensionForMime(item.mimeType, item.type)
                        secretVaultManager.decryptVaultFileToTempPreview(item.encryptedFileName, item.ivBase64, ext, key)
                            .onSuccess { tempFile ->
                                val isAudio = item.type == SecretMediaType.AUDIO
                                val queueEntry = MediaQueueItem(
                                    title = item.displayName,
                                    source = tempFile.canonicalPath,
                                    isLocalFile = true,
                                    isAudioOnly = isAudio,
                                    mimeType = item.mimeType,
                                    deleteTempFileOnClose = true
                                )
                                openVideoPlayer(
                                    request = VideoPlayerRequest(
                                        title = item.displayName,
                                        primarySource = tempFile.canonicalPath,
                                        isLocalFile = true,
                                        isAudioOnly = isAudio,
                                        queue = listOf(queueEntry),
                                        deleteTempFileOnClose = true
                                    ),
                                    returnTo = ActiveOverlay.SECRET_MEDIA_VAULT
                                )
                            }
                            .onFailure { err ->
                                showTransientBanner(err.localizedMessage ?: "Unable to decrypt media for playback.")
                            }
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
                            .onFailure { err ->
                                showTransientBanner(err.localizedMessage ?: "Unable to decrypt PDF document.")
                            }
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
        if (_videoPlayerRequest.value?.deleteTempFileOnClose == true || _floatingPipRequest.value?.deleteTempFileOnClose == true) {
            mediaCoordinator.pauseAll()
            _videoPlayerRequest.value = null
            _floatingPipRequest.value = null
        }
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
        } catch (_: Throwable) {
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
        vaultAutoLockJob?.cancel()
        vpnConnectJob?.cancel()
        vpnRotationJob?.cancel()
        focusTimerJob?.cancel()
        translationJobs.values.forEach { it.cancel() }
        translationJobs.clear()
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
        MediaPlaybackForegroundService.onStopRequested = null
        mediaCoordinator.pauseAll()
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
