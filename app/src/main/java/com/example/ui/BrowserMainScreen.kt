package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.toArgb
import androidx.fragment.app.FragmentActivity
import com.example.crypto.BiometricVaultManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.browser.ActiveOverlay
import com.example.browser.BrowserAppearanceConfig
import com.example.browser.BrowserTab
import com.example.browser.BrowserUiStyle
import com.example.browser.DownloadTransferStatus
import com.example.browser.ExternalOpenRequest
import com.example.browser.FocusSessionState
import com.example.browser.ImageDownloadFormat
import com.example.browser.SearchBarPosition
import com.example.browser.SearchBarStyle
import com.example.browser.SecretMediaType
import com.example.browser.SplitPane
import com.example.browser.TabWebCallbacks
import com.example.browser.VideoPlayerRequest
import com.example.browser.VpnConnectionStatus
import com.example.browser.WebAppIntegrationMode
import com.example.browser.WebAppService
import com.example.browser.WebViewTabManager
import com.example.media.PlaybackOwner
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalVeloUiTokens
import com.example.ui.theme.ShieldEmerald
import com.example.ui.theme.WarningAmber
import com.example.viewmodel.BrowserViewModel
import com.example.viewmodel.VaultGateState
import com.example.viewmodel.VaultLockReason
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BrowserMainScreen(
    viewModel: BrowserViewModel,
    isInPipMode: Boolean,
    pipCommandFlow: SharedFlow<PipRemoteCommand>,
    initialExternalUrl: String?,
    initialExternalFile: ExternalOpenRequest?,
    onConsumeExternalUrl: () -> Unit,
    onConsumeExternalFile: () -> Unit,
    onUpdatePipPlaybackState: (isPlaying: Boolean, aspectWidth: Int, aspectHeight: Int) -> Unit,
    onEnterPipMode: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val urlFocusRequester = remember { FocusRequester() }

    val tabs by viewModel.tabs.collectAsStateWithLifecycle()
    val primaryTab by viewModel.primaryTab.collectAsStateWithLifecycle()
    val secondaryTab by viewModel.secondaryTab.collectAsStateWithLifecycle()
    val activePane by viewModel.activePane.collectAsStateWithLifecycle()
    val splitRatio by viewModel.splitRatio.collectAsStateWithLifecycle()
    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
    val activeOverlay by viewModel.activeOverlay.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val shortcuts by viewModel.shortcuts.collectAsStateWithLifecycle()
    val vaultCredentials by viewModel.vaultCredentials.collectAsStateWithLifecycle()
    val vaultGateState by viewModel.vaultGateState.collectAsStateWithLifecycle()
    val vaultBusy by viewModel.vaultBusy.collectAsStateWithLifecycle()
    val vaultError by viewModel.vaultErrorMessage.collectAsStateWithLifecycle()
    val readingList by viewModel.readingList.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val isSavingOffline by viewModel.isSavingOffline.collectAsStateWithLifecycle()
    val offlineReaderState by viewModel.offlineReaderState.collectAsStateWithLifecycle()
    val allowlistedVersion by viewModel.allowlistedVersion.collectAsStateWithLifecycle()
    val networkLogs by viewModel.networkLogs.collectAsStateWithLifecycle()
    val customBlockedHosts by viewModel.customBlockedHosts.collectAsStateWithLifecycle()
    val focusState by viewModel.focusState.collectAsStateWithLifecycle()
    val focusBlocklist by viewModel.focusBlocklist.collectAsStateWithLifecycle()
    val readerArticle by viewModel.readerArticle.collectAsStateWithLifecycle()
    val scratchpadClips by viewModel.scratchpadClips.collectAsStateWithLifecycle()
    val findState by viewModel.findState.collectAsStateWithLifecycle()

    val detectedVideos by viewModel.detectedVideosForActiveTab.collectAsStateWithLifecycle()
    val deviceStorageState by viewModel.deviceStorageState.collectAsStateWithLifecycle()
    val textFilePreview by viewModel.textFilePreview.collectAsStateWithLifecycle()
    val downloadedMedia by viewModel.downloadedMedia.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val ongoingDownloads = remember(activeDownloads) {
        activeDownloads.filter {
            it.status != DownloadTransferStatus.FAILED && it.status != DownloadTransferStatus.SUCCESSFUL
        }
    }
    val aggregateDownloadFraction = remember(ongoingDownloads) {
        val determinate = ongoingDownloads.filter { it.totalBytes > 0L }
        if (determinate.isNotEmpty()) {
            val dl = determinate.sumOf { it.downloadedBytes }
            val tot = determinate.sumOf { it.totalBytes }
            if (tot > 0L) (dl.toFloat() / tot.toFloat()).coerceIn(0f, 1f) else -1f
        } else {
            -1f
        }
    }
    val downloaderInitialTab by viewModel.downloaderInitialTab.collectAsStateWithLifecycle()
    val storageHubInitialTab by viewModel.storageHubInitialTab.collectAsStateWithLifecycle()
    val connectedStorageLabel = remember(deviceStorageState) {
        if (deviceStorageState.status == com.example.media.StorageConnectionStatus.CONNECTED) {
            deviceStorageState.rootLabel.ifBlank { "Internal Storage" }
        } else {
            null
        }
    }
    val videoPlayerRequest by viewModel.videoPlayerRequest.collectAsStateWithLifecycle()
    val floatingPipRequest by viewModel.floatingPipRequest.collectAsStateWithLifecycle()
    val imageViewerRequest by viewModel.imageViewerRequest.collectAsStateWithLifecycle()
    val savedPdfs by viewModel.savedPdfs.collectAsStateWithLifecycle()
    val activePdfDocument by viewModel.activePdfDocument.collectAsStateWithLifecycle()
    val isPdfBusy by viewModel.isPdfBusy.collectAsStateWithLifecycle()
    val lastExportedPdfImages by viewModel.lastExportedPdfImages.collectAsStateWithLifecycle()
    val recentlyClosedTabs by viewModel.recentlyClosedTabs.collectAsStateWithLifecycle()
    val speedTestState by viewModel.speedTestState.collectAsStateWithLifecycle()
    val speedTestHistory by viewModel.speedTestHistory.collectAsStateWithLifecycle()
    val secretVaultConfig by viewModel.secretVaultConfig.collectAsStateWithLifecycle()
    val isSecretVaultUnlocked by viewModel.isSecretVaultUnlocked.collectAsStateWithLifecycle()
    val isVaultBiometricEnabled by viewModel.isVaultBiometricEnabled.collectAsStateWithLifecycle()
    val secretVaultBusy by viewModel.secretVaultBusy.collectAsStateWithLifecycle()
    val secretVaultError by viewModel.secretVaultError.collectAsStateWithLifecycle()
    val secretMediaItems by viewModel.secretMediaItems.collectAsStateWithLifecycle()
    val secretImagePreview by viewModel.secretImagePreview.collectAsStateWithLifecycle()
    val pendingDeleteOriginalUris by viewModel.pendingDeleteOriginalUris.collectAsStateWithLifecycle()
    val backgroundAudioActive by viewModel.backgroundAudioActive.collectAsStateWithLifecycle()
    val preferredTranslateLanguage by viewModel.preferredTranslateLanguage.collectAsStateWithLifecycle()
    val activeTabTranslationState by viewModel.activeTabTranslationState.collectAsStateWithLifecycle()
    val vaultAutoLockMinutes by viewModel.vaultAutoLockMinutes.collectAsStateWithLifecycle()
    val vaultAutoLockRemainingSec by viewModel.vaultAutoLockRemainingSec.collectAsStateWithLifecycle()
    val vaultLockOnBackground by viewModel.vaultLockOnBackground.collectAsStateWithLifecycle()
    val vaultLockReason by viewModel.vaultLockReason.collectAsStateWithLifecycle()
    val vaultLockEventId by viewModel.vaultLockEventId.collectAsStateWithLifecycle()
    val vpnState by viewModel.vpnState.collectAsStateWithLifecycle()
    val appearanceConfig by viewModel.appearanceConfig.collectAsStateWithLifecycle()
    val uiTokens = LocalVeloUiTokens.current
    var isAppInForeground by remember { mutableStateOf(true) }

    var showNavBarContextMenu by remember { mutableStateOf(false) }
    var justCopiedUrl by remember { mutableStateOf(false) }
    var showQrShareDialog by remember { mutableStateOf(false) }
    var showPageControlsDialog by remember { mutableStateOf(false) }
    var showScreenshotDialog by remember { mutableStateOf(false) }
    var showSiteDataCleanerDialog by remember { mutableStateOf(false) }

    LaunchedEffect(justCopiedUrl) {
        if (justCopiedUrl) {
            delay(1600)
            justCopiedUrl = false
        }
    }

    fun copyUrlToClipboard(urlToCopy: String) {
        val clean = urlToCopy.trim()
        if (clean.isBlank()) {
            viewModel.showTransientBanner("Open a webpage first to copy its URL.")
            return
        }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Velo URL", clean))
        justCopiedUrl = true
        viewModel.showTransientBanner("Copied URL to clipboard.")
    }

    var hasPublicStorageAccess by remember { mutableStateOf(viewModel.hasPublicStorageAccess()) }
    var hasNotificationPermission by remember { mutableStateOf(viewModel.hasNotificationPermission()) }
    var promptedNotificationsOnce by remember { mutableStateOf(false) }
    var pendingDownloadAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted || viewModel.hasNotificationPermission()
        if (hasNotificationPermission) {
            viewModel.showTransientBanner("Download completion alerts enabled.")
        }
        val queued = pendingDownloadAction
        pendingDownloadAction = null
        queued?.invoke()
    }

    val legacyStoragePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPublicStorageAccess = granted || viewModel.hasPublicStorageAccess()
        if (hasPublicStorageAccess) {
            viewModel.showTransientBanner("Storage access granted — saving to Downloads/Velo & Gallery.")
        } else {
            viewModel.showTransientBanner("Storage access denied — saving inside Velo Downloads.")
        }
        val queued = pendingDownloadAction
        pendingDownloadAction = null
        queued?.invoke()
    }

    fun requestLegacyStorageIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !viewModel.hasPublicStorageAccess()) {
            legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            hasPublicStorageAccess = true
        }
    }

    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !viewModel.hasNotificationPermission()) {
            promptedNotificationsOnce = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            hasNotificationPermission = true
        }
    }

    fun runWithStoragePermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !viewModel.hasPublicStorageAccess()) {
            pendingDownloadAction = action
            legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !viewModel.hasNotificationPermission() &&
            !promptedNotificationsOnce
        ) {
            promptedNotificationsOnce = true
            pendingDownloadAction = action
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            hasPublicStorageAccess = true
            hasNotificationPermission = viewModel.hasNotificationPermission()
            action()
        }
    }

    var longPressedImage by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var longPressImageFormat by remember { mutableStateOf(ImageDownloadFormat.ORIGINAL) }

    // Zero-permission SAF File Chooser for webpage <input type="file"> uploads across full mobile storage
    var pendingWebFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            pendingWebFileCallback?.onReceiveValue(null)
            pendingWebFileCallback = null
        }
    }

    val webFileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.clearAwaitingSystemPicker()
        val callback = pendingWebFileCallback
        pendingWebFileCallback = null
        if (callback == null) return@rememberLauncherForActivityResult
        if (result.resultCode != Activity.RESULT_OK) {
            callback.onReceiveValue(null)
            return@rememberLauncherForActivityResult
        }
        val data = result.data
        val picked = mutableListOf<Uri>()
        val clip = data?.clipData
        if (clip != null && clip.itemCount > 0) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { picked.add(it) }
            }
        } else {
            data?.data?.let { picked.add(it) }
        }
        val finalUris = if (picked.isNotEmpty()) {
            picked.toTypedArray()
        } else {
            WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
        }
        callback.onReceiveValue(finalUris)
    }

    fun launchWebFileChooser(
        filePathCallback: ValueCallback<Array<Uri>>,
        params: WebChromeClient.FileChooserParams?
    ): Boolean {
        pendingWebFileCallback?.onReceiveValue(null)
        pendingWebFileCallback = filePathCallback

        val allowMultiple = params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        val rawAccepts = params?.acceptTypes.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        var hasWildcard = rawAccepts.isEmpty()
        val resolvedMimes = LinkedHashSet<String>()
        val mimeMap = MimeTypeMap.getSingleton()
        for (entry in rawAccepts) {
            for (token in entry.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
                when {
                    token == "*/*" || token == "*" -> hasWildcard = true
                    token.startsWith(".") -> {
                        val mapped = mimeMap.getMimeTypeFromExtension(token.removePrefix(".").lowercase())
                        if (!mapped.isNullOrBlank()) {
                            resolvedMimes.add(mapped)
                        } else {
                            hasWildcard = true
                        }
                    }
                    token.contains("/") -> resolvedMimes.add(token)
                    else -> {
                        val mapped = mimeMap.getMimeTypeFromExtension(token.lowercase())
                        if (!mapped.isNullOrBlank()) resolvedMimes.add(mapped) else hasWildcard = true
                    }
                }
            }
        }

        val docIntent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            if (!hasWildcard && resolvedMimes.isNotEmpty()) {
                putExtra(Intent.EXTRA_MIME_TYPES, resolvedMimes.toTypedArray())
            }
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        return try {
            viewModel.markAwaitingSystemPicker()
            webFileChooserLauncher.launch(docIntent)
            true
        } catch (_: Throwable) {
            try {
                val fallbackIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple)
                }
                viewModel.markAwaitingSystemPicker()
                webFileChooserLauncher.launch(Intent.createChooser(fallbackIntent, "Select file"))
                true
            } catch (_: Throwable) {
                viewModel.clearAwaitingSystemPicker()
                pendingWebFileCallback = null
                filePathCallback.onReceiveValue(null)
                viewModel.showTransientBanner("No file picker available on this device.")
                false
            }
        }
    }

    // Zero-permission SAF Local File Browser so users can open Videos, Audio, Images & PDFs directly from mobile storage
    val localStorageFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        viewModel.clearAwaitingSystemPicker()
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Throwable) {
            }
            viewModel.openExternalFile(
                ExternalOpenRequest(
                    uriString = uri.toString(),
                    mimeType = null
                ),
                returnTo = when (activeOverlay) {
                    ActiveOverlay.VIDEO_DOWNLOADER -> ActiveOverlay.VIDEO_DOWNLOADER
                    ActiveOverlay.STORAGE_HUB -> ActiveOverlay.STORAGE_HUB
                    else -> ActiveOverlay.NONE
                }
            )
        }
    }

    // Zero-permission SAF Folder Connector (ACTION_OPEN_DOCUMENT_TREE) for browsing internal storage folders inside Velo
    val connectFolderTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        viewModel.clearAwaitingSystemPicker()
        if (treeUri != null) {
            viewModel.connectStorageFolder(treeUri)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = context as? Activity

    // Block OS screenshots, screen recordings & recents thumbnails while Vaults are open
    DisposableEffect(activeOverlay, activity) {
        val isSensitiveScreen = activeOverlay == ActiveOverlay.PASSWORD_VAULT ||
            activeOverlay == ActiveOverlay.SECRET_MEDIA_VAULT ||
            activeOverlay == ActiveOverlay.SECRET_VAULT_SETUP
        if (isSensitiveScreen) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    // Track foreground state, auto-lock vaults on background, and re-prompt biometrics on resume
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isAppInForeground = true
                    viewModel.onAppResumedToForeground()
                }
                Lifecycle.Event.ON_STOP -> {
                    isAppInForeground = false
                    viewModel.onAppMovedToBackground()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val unlockedFingerprint = (vaultGateState as? VaultGateState.Unlocked)?.keyFingerprint.orEmpty()
    val isVaultUnlocked = vaultGateState is VaultGateState.Unlocked

    val webViewManager = remember(context) {
        var managerHolder: WebViewTabManager? = null
        WebViewTabManager(
            context = context,
            callbacks = TabWebCallbacks(
                onPageStarted = { tabId, url -> viewModel.updateTabOnStart(tabId, url) },
                onPageFinished = { tabId, url, title, back, fwd ->
                    viewModel.updateTabOnFinish(tabId, url, title, back, fwd)
                },
                onProgressChanged = { tabId, progress -> viewModel.updateTabProgress(tabId, progress) },
                onTitleReceived = { tabId, title -> viewModel.updateTabTitle(tabId, title) },
                onTrackerBlocked = { tabId, _ -> viewModel.recordTrackerBlocked(tabId) },
                onInsecureHttpIntercepted = { tabId, httpUrl ->
                    viewModel.recordInsecureHttpIntercepted(tabId, httpUrl)
                },
                onNetworkRequestLogged = { log -> viewModel.recordNetworkLog(log) },
                onFocusDistractionBlocked = { tabId, host ->
                    viewModel.recordFocusDistractionBlocked(tabId, host)
                },
                onVideoDetected = { tabId, media ->
                    viewModel.recordDetectedVideo(tabId, media)
                },
                onImagesDetected = { tabId, images ->
                    viewModel.recordDetectedImages(tabId, images)
                },
                onDownloadRequested = { _, url, userAgent, contentDisposition, mimeType, referer ->
                    runWithStoragePermission {
                        viewModel.startWebFileDownload(
                            url = url,
                            userAgent = userAgent,
                            contentDisposition = contentDisposition,
                            mimeType = mimeType,
                            referer = referer,
                            autoOpenIfPdf = true
                        )
                    }
                },
                onInlineDataDownload = { fileName, mimeType, base64Data ->
                    runWithStoragePermission {
                        viewModel.saveInlineDataDownload(fileName, mimeType, base64Data)
                    }
                },
                onImageLongPressed = { imageUrl, referer ->
                    longPressedImage = imageUrl to referer
                },
                onWebMediaPlaybackStarted = { tabId ->
                    managerHolder?.pauseAllWebMedia(exceptTabId = tabId)
                    viewModel.mediaCoordinator.claimPlayback(PlaybackOwner.WEBVIEW_MEDIA)
                },
                onShowFileChooser = { filePathCallback, fileChooserParams ->
                    launchWebFileChooser(filePathCallback, fileChooserParams)
                }
            )
        ).also { managerHolder = it }
    }

    fun startInlinePageTranslation(targetLangCode: String = preferredTranslateLanguage) {
        val tab = viewModel.activeTab.value
        if (!tab.url.startsWith("http://", ignoreCase = true) && !tab.url.startsWith("https://", ignoreCase = true)) {
            viewModel.showTransientBanner("Open a webpage first to translate it with Gemini AI.")
            return
        }
        viewModel.setOverlay(ActiveOverlay.NONE)
        viewModel.markTabTranslationExtracting(tab.id, targetLangCode)
        webViewManager.extractTranslatableSegments(tab.id) { segmentsJson ->
            viewModel.translateExtractedSegments(
                tabId = tab.id,
                segmentsJson = segmentsJson,
                pageTitle = tab.title,
                targetLanguageCode = targetLangCode,
                onApplyTranslations = { translationsJson ->
                    webViewManager.applyTranslatedSegments(tab.id, translationsJson)
                }
            )
        }
    }

    LaunchedEffect(settings.adBlockEnabled, settings.httpsOnlyEnabled) {
        webViewManager.adBlockEnabled = settings.adBlockEnabled
        webViewManager.httpsOnlyEnabled = settings.httpsOnlyEnabled
    }

    LaunchedEffect(focusState.isActive, focusState.isPaused, focusBlocklist) {
        webViewManager.focusModeActive = focusState.isActive && !focusState.isPaused
        webViewManager.focusBlocklist = focusBlocklist
    }

    LaunchedEffect(settings.darkWebPagesEnabled) {
        webViewManager.applyDarkPagesToAll(settings.darkWebPagesEnabled)
    }

    // Pause background WebViews & hibernate inactive non-pinned tabs (>6) to lower RAM & battery drain
    LaunchedEffect(primaryTab.id, secondaryTab?.id, tabs.size, backgroundAudioActive) {
        val visibleIds = buildSet {
            add(primaryTab.id)
            secondaryTab?.id?.let { add(it) }
        }
        val protectedIds = buildSet {
            tabs.forEach { t ->
                if (t.isPinned || t.autoRefreshSec > 0) add(t.id)
            }
            if (backgroundAudioActive) {
                add(activeTab.id)
            }
        }
        webViewManager.syncTabLifecycle(visibleTabIds = visibleIds, protectedTabIds = protectedIds)
    }

    DisposableEffect(lifecycleOwner, webViewManager, backgroundAudioActive) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> webViewManager.pauseForAppBackground(keepAudioAlive = backgroundAudioActive)
                Lifecycle.Event.ON_RESUME -> {
                    val visibleIds = buildSet {
                        add(viewModel.primaryTab.value.id)
                        viewModel.secondaryTab.value?.id?.let { add(it) }
                    }
                    webViewManager.resumeVisibleTabs(visibleIds)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(webViewManager, viewModel.mediaCoordinator) {
        val unregisterWebMedia = viewModel.mediaCoordinator.registerPauseHandler(PlaybackOwner.WEBVIEW_MEDIA) {
            webViewManager.pauseAllWebMedia()
        }
        onDispose {
            unregisterWebMedia()
            viewModel.mediaCoordinator.releasePlayback(PlaybackOwner.WEBVIEW_MEDIA)
            webViewManager.destroyAll()
        }
    }

    LaunchedEffect(statusBanner) {
        if (statusBanner != null) {
            delay(3500)
            viewModel.dismissBanner()
        }
    }

    LaunchedEffect(initialExternalUrl) {
        val ext = initialExternalUrl
        if (!ext.isNullOrBlank()) {
            val resolved = viewModel.resolveInputToUrl(ext)
            val tab = viewModel.activeTab.value
            if (webViewManager.loadUrl(tab, resolved)) {
                viewModel.updateTabOnStart(tab.id, resolved)
            }
            onConsumeExternalUrl()
        }
    }

    LaunchedEffect(initialExternalFile) {
        val extFile = initialExternalFile
        if (extFile != null) {
            viewModel.openExternalFile(extFile)
            onConsumeExternalFile()
        }
    }

    var addressText by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var isEditingAddress by remember { mutableStateOf(false) }

    fun navigateTab(tab: BrowserTab, rawInput: String, bypassHttps: Boolean = false) {
        val resolved = if (bypassHttps) rawInput else viewModel.resolveInputToUrl(rawInput)
        if (resolved.isBlank()) return
        if (webViewManager.loadUrl(tab, resolved, bypassHttpsCheck = bypassHttps)) {
            viewModel.updateTabOnStart(tab.id, resolved)
        }
        focusManager.clearFocus()
        isEditingAddress = false
    }

    fun navigateCurrentTab(rawInput: String, bypassHttps: Boolean = false) {
        navigateTab(viewModel.activeTab.value, rawInput, bypassHttps)
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                addressText = spoken
                navigateCurrentTab(spoken)
            }
        }
    }

    fun launchVoiceSearch() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak a search query or web address")
        }
        try {
            voiceLauncher.launch(intent)
        } catch (_: Exception) {
            viewModel.showTransientBanner("Voice recognition service not available on this device.")
        }
    }

    BackHandler(enabled = activeOverlay == ActiveOverlay.NONE && (findState.isOpen || activeTab.url.isNotBlank())) {
        if (findState.isOpen) {
            webViewManager.clearFindMatches(activeTab.id)
            viewModel.closeFindInPage()
        } else if (!webViewManager.goBack(activeTab.id)) {
            viewModel.navigateToHome(activeTab.id)
        }
    }

    val currentHost = remember(activeTab.url) {
        try {
            activeTab.url.toUri().host.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    val matchingCredentials = remember(activeTab.url, vaultCredentials) {
        if (activeTab.url.startsWith("http")) viewModel.matchingCredentialsForUrl(activeTab.url)
        else emptyList()
    }

    val isVaultOverlayVisible = activeOverlay == ActiveOverlay.PASSWORD_VAULT
    val vaultBackdropBlur by animateDpAsState(
        targetValue = if (isVaultOverlayVisible) 18.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = 0.85f,
            stiffness = 520f
        ),
        label = "vault_backdrop_blur"
    )

    val isBottomSearchBar = appearanceConfig.searchBarPosition == SearchBarPosition.BOTTOM
    val isFloatingSearchBar = appearanceConfig.searchBarStyle == SearchBarStyle.FLOATING_PILL
    val useWallpaperChrome = appearanceConfig.hasActiveWallpaper &&
        appearanceConfig.applyWallpaperToChrome &&
        activeTab.url.isBlank() &&
        !activeTab.isPrivate
    val chromeSurfaceColor = if (useWallpaperChrome) {
        MaterialTheme.colorScheme.surface.copy(alpha = uiTokens.glassSurfaceAlpha)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val chromeAccentBorder = when {
        uiTokens.uiStyle == BrowserUiStyle.OPERA_GAMING -> MaterialTheme.colorScheme.primary.copy(alpha = 0.58f)
        uiTokens.useSpecularHighlight -> Color.White.copy(alpha = 0.28f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    }

    val renderOmniboxChrome: @Composable (Boolean) -> Unit = { dockedAtBottom ->
        val omniboxShape = RoundedCornerShape(
            if (isFloatingSearchBar) uiTokens.pillCornerDp else uiTokens.barCornerDp
        )
        val omniboxSurfaceColor = if (isFloatingSearchBar && useWallpaperChrome) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = (uiTokens.glassSurfaceAlpha + 0.06f).coerceAtMost(0.96f))
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        }
        val barContainerMod = Modifier
            .fillMaxWidth()
            .then(if (!dockedAtBottom) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier)

        Surface(
            color = if (isFloatingSearchBar && useWallpaperChrome) Color.Transparent else chromeSurfaceColor,
            tonalElevation = if (isFloatingSearchBar) 0.dp else 2.dp,
            modifier = barContainerMod
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Apps Hub strip (renders above address bar when bar is at bottom, below when at top)
                val renderAppsHub: @Composable () -> Unit = {
                    if (appearanceConfig.showAppsHub) {
                        val activeWebApp = remember(activeTab.url) { WebAppService.matchForUrl(activeTab.url) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = if (uiTokens.isCompact) 3.dp else 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WebAppService.entries.forEach { appService ->
                                val isSelected = activeWebApp == appService
                                val dotColor = remember(appService.accentHex) {
                                    Color(appService.accentHex.toColorInt())
                                }
                                val chipShape = RoundedCornerShape(uiTokens.chipCornerDp)
                                Surface(
                                    color = if (isSelected) dotColor.copy(alpha = 0.22f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (useWallpaperChrome) uiTokens.glassSurfaceAlpha else 0.72f),
                                    shape = chipShape,
                                    modifier = Modifier
                                        .height(if (uiTokens.isCompact) 30.dp else 34.dp)
                                        .border(
                                            width = if (isSelected) 1.2.dp else uiTokens.borderWidthDp,
                                            color = if (isSelected) dotColor else chromeAccentBorder,
                                            shape = chipShape
                                        )
                                        .clickable {
                                            viewModel.launchWebApp(
                                                service = appService,
                                                preferNativeForHybrid = true,
                                                onOpenUrlInTab = { url -> navigateCurrentTab(url) }
                                            )
                                        }
                                        .testTag("webapp_tab_${appService.id}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .background(dotColor, CircleShape)
                                        )
                                        Text(
                                            text = appService.shortLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) dotColor else MaterialTheme.colorScheme.onSurface
                                        )
                                        if (appService.mode == WebAppIntegrationMode.HYBRID_NATIVE) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                contentDescription = "Hybrid HD app",
                                                tint = dotColor.copy(alpha = 0.85f),
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            if (activeWebApp == WebAppService.SPOTIFY || backgroundAudioActive) {
                                val bgChipShape = RoundedCornerShape(uiTokens.chipCornerDp)
                                Surface(
                                    color = if (backgroundAudioActive) ShieldEmerald.copy(alpha = 0.22f)
                                    else MaterialTheme.colorScheme.primaryContainer,
                                    shape = bgChipShape,
                                    modifier = Modifier
                                        .height(if (uiTokens.isCompact) 30.dp else 34.dp)
                                        .clickable {
                                            viewModel.toggleBackgroundAudio(
                                                title = activeTab.title.ifBlank { "Spotify Web Audio" },
                                                subtitle = "Velo Background Playback"
                                            )
                                        }
                                        .testTag("bg_audio_toggle_pill")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Headphones,
                                            contentDescription = "Toggle background audio",
                                            tint = if (backgroundAudioActive) ShieldEmerald else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = if (backgroundAudioActive) "BG Audio ON" else "BG Audio",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (backgroundAudioActive) ShieldEmerald else MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (dockedAtBottom) {
                    if (activeTab.isLoading && activeTab.progress in 1..99) {
                        LinearProgressIndicator(
                            progress = { activeTab.progress / 100f },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth().height(2.5.dp)
                        )
                    }
                    renderAppsHub()
                }

                // Main Address Bar + Quick Actions Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (isFloatingSearchBar) 14.dp else 10.dp,
                            vertical = if (uiTokens.isCompact) 5.dp else 8.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val isBookmarked = remember(activeTab.url, shortcuts) {
                        activeTab.url.startsWith("http") && shortcuts.any {
                            it.url.trimEnd('/').equals(activeTab.url.trimEnd('/'), ignoreCase = true)
                        }
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        Surface(
                            color = omniboxSurfaceColor,
                            shape = omniboxShape,
                            shadowElevation = if (isFloatingSearchBar) 5.dp else 0.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(uiTokens.omniboxHeightDp)
                                .border(
                                    width = if (isEditingAddress) 1.6.dp else uiTokens.borderWidthDp,
                                    color = if (isEditingAddress) MaterialTheme.colorScheme.primary else chromeAccentBorder,
                                    shape = omniboxShape
                                )
                                .combinedClickable(
                                    onClick = {
                                        isEditingAddress = true
                                        urlFocusRequester.requestFocus()
                                    },
                                    onLongClick = { showNavBarContextMenu = true }
                                )
                                .testTag("nav_bar_omnibox")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = { viewModel.setOverlay(ActiveOverlay.SETTINGS_SHIELD) },
                                    modifier = Modifier.size(32.dp).testTag("omnibox_shield_button")
                                ) {
                                    Icon(
                                        imageVector = when {
                                            activeTab.isShowingOfflineSnapshot -> Icons.Default.OfflinePin
                                            activeTab.isPrivate -> Icons.Default.VisibilityOff
                                            activeTab.url.isBlank() -> Icons.Default.Shield
                                            activeTab.isSecureHttps -> Icons.Default.Lock
                                            else -> Icons.Default.Warning
                                        },
                                        contentDescription = stringResource(R.string.shield_status_cd),
                                        tint = when {
                                            activeTab.isShowingOfflineSnapshot -> ShieldEmerald
                                            activeTab.isPrivate -> MaterialTheme.colorScheme.primary
                                            activeTab.url.isBlank() -> MaterialTheme.colorScheme.primary
                                            activeTab.isSecureHttps -> ShieldEmerald
                                            else -> WarningAmber
                                        },
                                        modifier = Modifier.size(17.dp)
                                    )
                                }

                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (addressText.isEmpty() && !isEditingAddress) {
                                        Text(
                                            text = if (activeTab.isPrivate) "Private search or URL"
                                            else stringResource(R.string.search_or_url_hint),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    BasicTextField(
                                        value = if (isEditingAddress) addressText else formatDisplayUrl(addressText),
                                        onValueChange = { addressText = it },
                                        singleLine = true,
                                        textStyle = TextStyle(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        ),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Uri,
                                            imeAction = ImeAction.Go
                                        ),
                                        keyboardActions = KeyboardActions(
                                            onGo = {
                                                val submitted = addressText
                                                viewModel.handleOmniboxInput(
                                                    rawInput = submitted,
                                                    onSecretVaultTriggered = {
                                                        addressText = activeTab.url
                                                        focusManager.clearFocus()
                                                        isEditingAddress = false
                                                    },
                                                    onProceedToWebNavigation = {
                                                        navigateCurrentTab(submitted)
                                                    }
                                                )
                                            }
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(urlFocusRequester)
                                            .onFocusChanged { focusStateField ->
                                                isEditingAddress = focusStateField.isFocused
                                                if (!focusStateField.isFocused && addressText.isBlank()) {
                                                    addressText = activeTab.url
                                                }
                                            }
                                            .testTag("omnibox_input")
                                    )
                                }

                                if (isEditingAddress && addressText.isNotEmpty()) {
                                    IconButton(
                                        onClick = { addressText = "" },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Clear URL",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else if (activeTab.url.isBlank() && appearanceConfig.showVoiceSearchButton) {
                                    IconButton(
                                        onClick = { launchVoiceSearch() },
                                        modifier = Modifier.size(32.dp).testTag("omnibox_voice_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Mic,
                                            contentDescription = stringResource(R.string.voice_search_cd),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                if (activeTab.url.startsWith("http") && !isEditingAddress) {
                                    IconButton(
                                        onClick = { viewModel.toggleBookmarkShortcut(activeTab.title, activeTab.url) },
                                        modifier = Modifier.size(32.dp).testTag("omnibox_bookmark_button")
                                    ) {
                                        Icon(
                                            imageVector = if (isBookmarked) Icons.Default.Star else Icons.Default.StarOutline,
                                            contentDescription = if (isBookmarked) "Remove bookmark" else "Bookmark page",
                                            tint = if (isBookmarked) WarningAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    if (appearanceConfig.showTranslateButton) {
                                        IconButton(
                                            onClick = {
                                                if (activeTabTranslationState.isBarOpen) {
                                                    viewModel.closeTranslationBar(activeTab.id)
                                                } else if (activeTabTranslationState.hasCachedTranslation) {
                                                    viewModel.openTranslationBar(activeTab.id)
                                                } else {
                                                    startInlinePageTranslation(preferredTranslateLanguage)
                                                }
                                            },
                                            modifier = Modifier.size(32.dp).testTag("omnibox_translate_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Translate,
                                                contentDescription = stringResource(R.string.translate_page_cd),
                                                tint = if (activeTabTranslationState.isBarOpen || activeTabTranslationState.hasCachedTranslation) {
                                                    ShieldEmerald
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                },
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { copyUrlToClipboard(activeTab.url) },
                                        modifier = Modifier.size(32.dp).testTag("omnibox_copy_url_button")
                                    ) {
                                        Icon(
                                            imageVector = if (justCopiedUrl) Icons.Default.Check else Icons.Default.ContentCopy,
                                            contentDescription = "Copy current URL",
                                            tint = if (justCopiedUrl) ShieldEmerald else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (activeTab.isLoading) webViewManager.stopLoading(activeTab.id)
                                            else webViewManager.reload(activeTab.id)
                                        },
                                        modifier = Modifier.size(30.dp).testTag("omnibox_reload_button")
                                    ) {
                                        Icon(
                                            imageVector = if (activeTab.isLoading) Icons.Default.Close else Icons.Default.Refresh,
                                            contentDescription = if (activeTab.isLoading) stringResource(R.string.stop_button_cd)
                                            else stringResource(R.string.reload_button_cd),
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { showNavBarContextMenu = true },
                                    modifier = Modifier.size(30.dp).testTag("omnibox_context_menu_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "Tab & URL options",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }

                        DropdownMenu(
                            expanded = showNavBarContextMenu,
                            onDismissRequest = { showNavBarContextMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("UI Style & Wallpaper Studio") },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Palette,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showNavBarContextMenu = false
                                    viewModel.setOverlay(ActiveOverlay.APPEARANCE_STUDIO)
                                },
                                modifier = Modifier.testTag("navbar_ctx_appearance_studio")
                            )
                            DropdownMenuItem(
                                text = { Text("Translate Page (Gemini AI)") },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Translate,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showNavBarContextMenu = false
                                    startInlinePageTranslation(preferredTranslateLanguage)
                                },
                                modifier = Modifier.testTag("navbar_ctx_translate_page")
                            )
                            DropdownMenuItem(
                                text = { Text("Copy Current URL") },
                                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showNavBarContextMenu = false
                                    copyUrlToClipboard(activeTab.url)
                                },
                                modifier = Modifier.testTag("navbar_ctx_copy_url")
                            )
                            DropdownMenuItem(
                                text = { Text("Open in New Tab") },
                                leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showNavBarContextMenu = false
                                    val newTab = viewModel.createNewTab(isPrivate = false, initialUrl = activeTab.url)
                                    if (activeTab.url.startsWith("http")) {
                                        navigateTab(newTab, activeTab.url)
                                    }
                                },
                                modifier = Modifier.testTag("navbar_ctx_open_new_tab")
                            )
                            DropdownMenuItem(
                                text = { Text("Duplicate Tab") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showNavBarContextMenu = false
                                    viewModel.duplicateTab(activeTab.id) { dupTab, url ->
                                        navigateTab(dupTab, url)
                                    }
                                },
                                modifier = Modifier.testTag("navbar_ctx_duplicate_tab")
                            )
                            DropdownMenuItem(
                                text = { Text(if (activeTab.isPinned) "Unpin Tab" else "Pin Tab") },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.PushPin,
                                        contentDescription = null,
                                        tint = if (activeTab.isPinned) ShieldEmerald else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showNavBarContextMenu = false
                                    viewModel.togglePinTab(activeTab.id)
                                },
                                modifier = Modifier.testTag("navbar_ctx_pin_tab")
                            )
                        }
                    }

                    // Active Auto-Refresh / Muted quick status pill
                    if (activeTab.autoRefreshSec > 0 || activeTab.isMuted) {
                        Surface(
                            color = if (activeTab.isMuted) WarningAmber.copy(alpha = 0.18f) else ShieldEmerald.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(uiTokens.chipCornerDp),
                            modifier = Modifier
                                .height(34.dp)
                                .clickable { showPageControlsDialog = true }
                                .testTag("page_status_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                if (activeTab.isMuted) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.VolumeOff,
                                        contentDescription = "Tab muted",
                                        tint = WarningAmber,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                if (activeTab.autoRefreshSec > 0) {
                                    Text(
                                        text = "${activeTab.autoRefreshRemaining}s",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = ShieldEmerald
                                    )
                                }
                            }
                        }
                    }

                    // Live Focus Countdown Pill
                    if (focusState.isActive) {
                        val fm = focusState.remainingSeconds / 60
                        val fs = focusState.remainingSeconds % 60
                        Surface(
                            color = ShieldEmerald.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(uiTokens.chipCornerDp),
                            modifier = Modifier
                                .height(36.dp)
                                .clickable { viewModel.setOverlay(ActiveOverlay.FOCUS_TIMER) }
                                .testTag("focus_timer_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Timer,
                                    contentDescription = "Focus timer active",
                                    tint = ShieldEmerald,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "%02d:%02d".format(fm, fs),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = ShieldEmerald
                                )
                            }
                        }
                    }

                    // Live Country VPN & Rotation Buffer Pill (toggleable)
                    if (appearanceConfig.showVpnButton) {
                        val vpnConnected = vpnState.status == VpnConnectionStatus.CONNECTED && vpnState.activeServer != null
                        val vpnConnecting = vpnState.status == VpnConnectionStatus.PROBING || vpnState.status == VpnConnectionStatus.ROTATING
                        val vpnPillAccent = when {
                            vpnConnected -> ShieldEmerald
                            vpnConnecting -> WarningAmber
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            color = if (vpnConnected || vpnConnecting) vpnPillAccent.copy(alpha = 0.16f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(uiTokens.chipCornerDp),
                            modifier = Modifier
                                .height(36.dp)
                                .clickable { viewModel.setOverlay(ActiveOverlay.VPN_PROXY) }
                                .testTag("top_vpn_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Public,
                                    contentDescription = stringResource(R.string.vpn_button_cd),
                                    tint = vpnPillAccent,
                                    modifier = Modifier.size(14.dp)
                                )
                                val vpnText = when {
                                    vpnConnected && vpnState.rotationRemainingSec > 0 -> {
                                        val rm = vpnState.rotationRemainingSec / 60
                                        val rs = vpnState.rotationRemainingSec % 60
                                        "${vpnState.activeServer!!.countryCode} %02d:%02d".format(rm, rs)
                                    }
                                    vpnConnected -> vpnState.activeServer!!.countryCode
                                    vpnConnecting -> "..."
                                    else -> "VPN"
                                }
                                Text(
                                    text = vpnText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = vpnPillAccent
                                )
                            }
                        }
                    }

                    // Password Vault Quick Button (toggleable)
                    if (appearanceConfig.showVaultButton) {
                        IconButton(
                            onClick = { viewModel.setOverlay(ActiveOverlay.PASSWORD_VAULT) },
                            modifier = Modifier.size(if (uiTokens.isCompact) 36.dp else 40.dp).testTag("top_vault_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = stringResource(R.string.vault_button_cd),
                                tint = if (isVaultUnlocked) ShieldEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    // Compact Blocked Ads Pill -> opens Live Network Inspector
                    if (activeTab.url.isNotBlank() && settings.adBlockEnabled) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(uiTokens.chipCornerDp),
                            modifier = Modifier
                                .height(36.dp)
                                .clickable { viewModel.setOverlay(ActiveOverlay.NETWORK_INSPECTOR) }
                                .testTag("blocked_count_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shield,
                                    contentDescription = "Open network inspector",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "${activeTab.blockedCount}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    // Direct 1-Tap Downloads Manager Button (toggleable)
                    if (appearanceConfig.showDownloadsButton) {
                        Box(
                            modifier = Modifier.size(if (uiTokens.isCompact) 40.dp else 44.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            IconButton(
                                onClick = {
                                    hasPublicStorageAccess = viewModel.hasPublicStorageAccess()
                                    hasNotificationPermission = viewModel.hasNotificationPermission()
                                    if (activeTab.url.startsWith("http")) {
                                        webViewManager.scanPageForVideos(activeTab.id)
                                    }
                                    viewModel.openDownloadsManager(initialTab = 0)
                                },
                                modifier = Modifier.size(if (uiTokens.isCompact) 40.dp else 44.dp).testTag("top_downloads_button")
                            ) {
                                if (ongoingDownloads.isNotEmpty()) {
                                    if (aggregateDownloadFraction >= 0f) {
                                        CircularProgressIndicator(
                                            progress = { aggregateDownloadFraction },
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.4.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    } else {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.4.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = stringResource(R.string.downloads_button_cd),
                                        tint = if (downloadedMedia.isNotEmpty()) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(uiTokens.iconSizeDp)
                                    )
                                }
                            }
                            if (ongoingDownloads.isNotEmpty()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 4.dp, end = 2.dp)
                                ) {
                                    Text(
                                        text = ongoingDownloads.size.coerceAtMost(99).toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            } else if (downloadedMedia.isNotEmpty()) {
                                Surface(
                                    color = ShieldEmerald,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 4.dp, end = 2.dp)
                                ) {
                                    Text(
                                        text = downloadedMedia.size.coerceAtMost(99).toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.Black,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Inline Find-in-Page Bar
                androidx.compose.animation.AnimatedVisibility(visible = findState.isOpen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BasicTextField(
                            value = findState.query,
                            onValueChange = { q ->
                                viewModel.updateFindQuery(q)
                                webViewManager.findInPage(activeTab.id, q) { active, total ->
                                    viewModel.updateFindResults(active, total)
                                }
                            },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            decorationBox = { inner ->
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    if (findState.query.isEmpty()) {
                                        Text(
                                            text = "Find on page...",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    inner()
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("find_in_page_input")
                        )
                        Text(
                            text = "${findState.activeMatch}/${findState.totalMatches}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        IconButton(
                            onClick = { webViewManager.findNext(activeTab.id, forward = false) },
                            modifier = Modifier.size(36.dp).testTag("find_prev_button")
                        ) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous match", modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            onClick = { webViewManager.findNext(activeTab.id, forward = true) },
                            modifier = Modifier.size(36.dp).testTag("find_next_button")
                        ) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next match", modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            onClick = {
                                webViewManager.clearFindMatches(activeTab.id)
                                viewModel.closeFindInPage()
                            },
                            modifier = Modifier.size(36.dp).testTag("find_close_button")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close find bar", modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // Inline Gemini AI Webpage Translation Bar
                TranslationBar(
                    state = activeTabTranslationState,
                    onSelectTargetLanguage = { langCode ->
                        viewModel.setPreferredTranslateLanguage(langCode)
                    },
                    onTranslateNow = { langCode ->
                        startInlinePageTranslation(langCode)
                    },
                    onToggleDisplayMode = { showTranslated ->
                        webViewManager.setInlineTranslationDisplay(activeTab.id, showTranslated)
                        viewModel.setTabTranslationDisplayMode(activeTab.id, showTranslated)
                    },
                    onClose = {
                        webViewManager.setInlineTranslationDisplay(activeTab.id, showTranslated = false)
                        viewModel.closeTranslationBar(activeTab.id)
                    }
                )

                // Smart Google Sign-In OAuth Rejection Recovery Banner
                if (WebViewTabManager.isGoogleSignInRejectedUrl(activeTab.url)) {
                    Surface(
                        color = WarningAmber.copy(alpha = 0.16f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("google_auth_recovery_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = WarningAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.google_auth_rejected_title),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(
                                onClick = { webViewManager.retryGoogleAuthInCompatMode(activeTab) },
                                modifier = Modifier.testTag("google_auth_retry_button")
                            ) {
                                Text(stringResource(R.string.google_auth_retry_action))
                            }
                            val customTabToolbarColor = MaterialTheme.colorScheme.surface.toArgb()
                            TextButton(
                                onClick = {
                                    val targetUrl = webViewManager.getBestFallbackAuthUrl(
                                        activeTab.id,
                                        activeTab.url
                                    )
                                    if (targetUrl.startsWith("https://", ignoreCase = true)) {
                                        val customTabIntent = Intent(Intent.ACTION_VIEW, targetUrl.toUri()).apply {
                                            val sessionExtras = Bundle().apply {
                                                putBinder("android.support.customtabs.extra.SESSION", null)
                                            }
                                            putExtras(sessionExtras)
                                            putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", customTabToolbarColor)
                                            putExtra("android.support.customtabs.extra.TITLE_VISIBILITY", 1)
                                        }
                                        try {
                                            context.startActivity(customTabIntent)
                                        } catch (_: Exception) {
                                            try {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, targetUrl.toUri()))
                                            } catch (_: Exception) {
                                                viewModel.showTransientBanner("No external browser available.")
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("google_auth_external_button")
                            ) {
                                Text(stringResource(R.string.google_auth_external_action))
                            }
                        }
                    }
                }

                if (!dockedAtBottom) {
                    if (activeTab.isLoading && activeTab.progress in 1..99) {
                        LinearProgressIndicator(
                            progress = { activeTab.progress / 100f },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth().height(2.5.dp)
                        )
                    }
                    renderAppsHub()
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (useWallpaperChrome) {
            VeloWallpaperBackground(
                appearanceConfig = appearanceConfig,
                isPrivateMode = activeTab.isPrivate,
                modifier = Modifier.fillMaxSize()
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && vaultBackdropBlur > 0.5.dp) {
                        Modifier.blur(vaultBackdropBlur)
                    } else {
                        Modifier
                    }
                )
        ) {
            // --- TOP BAR (OR STATUS BAR SAFE SPACER WHEN SEARCH BAR IS AT BOTTOM) ---
            if (!isInPipMode) {
                if (!isBottomSearchBar) {
                    renderOmniboxChrome(false)
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (useWallpaperChrome) Color.Transparent else chromeSurfaceColor)
                            .windowInsetsPadding(WindowInsets.statusBars)
                    )
                }

                // --- OFFLINE CONNECTIVITY BANNER ---
                androidx.compose.animation.AnimatedVisibility(visible = !isOnline) {
                    Surface(
                        color = WarningAmber.copy(alpha = 0.16f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Default.CloudOff,
                                    contentDescription = null,
                                    tint = WarningAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.offline_mode_banner),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            TextButton(onClick = { viewModel.setOverlay(ActiveOverlay.OFFLINE_READING) }) {
                                Text("Open Cache")
                            }
                        }
                    }
                }

                // --- HTTPS-ONLY INTERCEPT WARNING BANNER ---
                androidx.compose.animation.AnimatedVisibility(visible = activeTab.insecureUpgradeBlockedUrl != null) {
                    val blockedUrl = activeTab.insecureUpgradeBlockedUrl.orEmpty()
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Unencrypted HTTP Blocked",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = blockedUrl,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row {
                                TextButton(onClick = {
                                    val upgraded = blockedUrl.replaceFirst("http://", "https://", ignoreCase = true)
                                    viewModel.clearInsecureWarning(activeTab.id)
                                    navigateCurrentTab(upgraded)
                                }) {
                                    Text("HTTPS")
                                }
                                TextButton(onClick = {
                                    viewModel.clearInsecureWarning(activeTab.id)
                                    navigateCurrentTab(blockedUrl, bypassHttps = true)
                                }) {
                                    Text("Allow Once")
                                }
                            }
                        }
                    }
                }

                // --- MATCHING VAULT AUTOFILL BAR ---
                androidx.compose.animation.AnimatedVisibility(visible = matchingCredentials.isNotEmpty() && !isEditingAddress) {
                    val match = matchingCredentials.firstOrNull()
                    if (match != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        Icons.Default.Key,
                                        contentDescription = stringResource(R.string.vault_button_cd),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Vault match: ${match.username}",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        webViewManager.autofillCredentials(activeTab.id, match.username, match.password)
                                        viewModel.showTransientBanner("Autofilled ${match.siteName} credentials.")
                                    },
                                    modifier = Modifier.testTag("quick_autofill_button")
                                ) {
                                    Text("Fill Login")
                                }
                            }
                        }
                    }
                }
            }

            // --- MAIN CONTENT VIEWPORT (SINGLE OR SPLIT-SCREEN DUAL TAB VIEW) ---
            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val secTab = secondaryTab
                val isWide = maxWidth >= 600.dp
                val containerHeightPx = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
                val containerWidthPx = with(density) { maxWidth.toPx().coerceAtLeast(1f) }

                if (secTab == null || isInPipMode) {
                    BrowserTabPane(
                        tab = activeTab,
                        isSplitMode = false,
                        isFocusedPane = true,
                        paneLabel = "",
                        isOnline = isOnline,
                        isCloudSynced = isVaultUnlocked,
                        settings = settings,
                        appearanceConfig = appearanceConfig,
                        shortcuts = shortcuts,
                        savedOfflineCount = readingList.count { it.isCachedLocally },
                        vaultCount = vaultCredentials.size,
                        focusState = focusState,
                        webViewManager = webViewManager,
                        onPaneFocus = {},
                        onFocusSearch = {
                            isEditingAddress = true
                            urlFocusRequester.requestFocus()
                        },
                        onVoiceSearch = { launchVoiceSearch() },
                        onOpenUrl = { url -> navigateTab(activeTab, url) },
                        onAddShortcut = { t, u, a -> viewModel.addShortcut(t, u, a) },
                        onDeleteShortcut = { viewModel.deleteShortcut(it) },
                        onOpenVault = { viewModel.setOverlay(ActiveOverlay.PASSWORD_VAULT) },
                        onOpenOfflineReading = { viewModel.setOverlay(ActiveOverlay.OFFLINE_READING) },
                        onOpenNewPrivateTab = { viewModel.createNewTab(isPrivate = true) },
                        onOpenPowerTools = { viewModel.setOverlay(ActiveOverlay.POWER_TOOLS) },
                        onOpenSettings = { viewModel.setOverlay(ActiveOverlay.SETTINGS_SHIELD) },
                        onOpenAppearanceStudio = { viewModel.setOverlay(ActiveOverlay.APPEARANCE_STUDIO) },
                        onOpenStorageHub = { viewModel.openStorageHub(initialTab = 0) },
                        onOpenFocusTimer = { viewModel.setOverlay(ActiveOverlay.FOCUS_TIMER) },
                        onNavigateHome = { viewModel.navigateToHome(activeTab.id) },
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (isWide) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        BrowserTabPane(
                            tab = primaryTab,
                            isSplitMode = true,
                            isFocusedPane = activePane == SplitPane.PRIMARY,
                            paneLabel = "PANE 1",
                            isOnline = isOnline,
                            isCloudSynced = isVaultUnlocked,
                            settings = settings,
                            appearanceConfig = appearanceConfig,
                            shortcuts = shortcuts,
                            savedOfflineCount = readingList.count { it.isCachedLocally },
                            vaultCount = vaultCredentials.size,
                            focusState = focusState,
                            webViewManager = webViewManager,
                            onPaneFocus = { viewModel.setActivePane(SplitPane.PRIMARY) },
                            onFocusSearch = {
                                viewModel.setActivePane(SplitPane.PRIMARY)
                                isEditingAddress = true
                                urlFocusRequester.requestFocus()
                            },
                            onVoiceSearch = {
                                viewModel.setActivePane(SplitPane.PRIMARY)
                                launchVoiceSearch()
                            },
                            onOpenUrl = { url ->
                                viewModel.setActivePane(SplitPane.PRIMARY)
                                navigateTab(primaryTab, url)
                            },
                            onAddShortcut = { t, u, a -> viewModel.addShortcut(t, u, a) },
                            onDeleteShortcut = { viewModel.deleteShortcut(it) },
                            onOpenVault = { viewModel.setOverlay(ActiveOverlay.PASSWORD_VAULT) },
                            onOpenOfflineReading = { viewModel.setOverlay(ActiveOverlay.OFFLINE_READING) },
                            onOpenNewPrivateTab = { viewModel.createNewTab(isPrivate = true) },
                            onOpenPowerTools = { viewModel.setOverlay(ActiveOverlay.POWER_TOOLS) },
                            onOpenSettings = { viewModel.setOverlay(ActiveOverlay.SETTINGS_SHIELD) },
                            onOpenAppearanceStudio = { viewModel.setOverlay(ActiveOverlay.APPEARANCE_STUDIO) },
                            onOpenStorageHub = { viewModel.openStorageHub(initialTab = 0) },
                            onOpenFocusTimer = { viewModel.setOverlay(ActiveOverlay.FOCUS_TIMER) },
                            onNavigateHome = { viewModel.navigateToHome(primaryTab.id) },
                            modifier = Modifier.weight(splitRatio).fillMaxHeight()
                        )

                        // Vertical Draggable Divider (Landscape / Tablet)
                        Column(
                            modifier = Modifier
                                .width(22.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .pointerInput(Unit) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        viewModel.updateSplitRatio(dragAmount.x / containerWidthPx)
                                    }
                                },
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            IconButton(onClick = { viewModel.swapSplitPanes() }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.SwapVert, contentDescription = "Swap panes", modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            IconButton(onClick = { viewModel.toggleSplitView() }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Exit split screen", modifier = Modifier.size(16.dp))
                            }
                        }

                        BrowserTabPane(
                            tab = secTab,
                            isSplitMode = true,
                            isFocusedPane = activePane == SplitPane.SECONDARY,
                            paneLabel = "PANE 2",
                            isOnline = isOnline,
                            isCloudSynced = isVaultUnlocked,
                            settings = settings,
                            appearanceConfig = appearanceConfig,
                            shortcuts = shortcuts,
                            savedOfflineCount = readingList.count { it.isCachedLocally },
                            vaultCount = vaultCredentials.size,
                            focusState = focusState,
                            webViewManager = webViewManager,
                            onPaneFocus = { viewModel.setActivePane(SplitPane.SECONDARY) },
                            onFocusSearch = {
                                viewModel.setActivePane(SplitPane.SECONDARY)
                                isEditingAddress = true
                                urlFocusRequester.requestFocus()
                            },
                            onVoiceSearch = {
                                viewModel.setActivePane(SplitPane.SECONDARY)
                                launchVoiceSearch()
                            },
                            onOpenUrl = { url ->
                                viewModel.setActivePane(SplitPane.SECONDARY)
                                navigateTab(secTab, url)
                            },
                            onAddShortcut = { t, u, a -> viewModel.addShortcut(t, u, a) },
                            onDeleteShortcut = { viewModel.deleteShortcut(it) },
                            onOpenVault = { viewModel.setOverlay(ActiveOverlay.PASSWORD_VAULT) },
                            onOpenOfflineReading = { viewModel.setOverlay(ActiveOverlay.OFFLINE_READING) },
                            onOpenNewPrivateTab = { viewModel.createNewTab(isPrivate = true) },
                            onOpenPowerTools = { viewModel.setOverlay(ActiveOverlay.POWER_TOOLS) },
                            onOpenSettings = { viewModel.setOverlay(ActiveOverlay.SETTINGS_SHIELD) },
                            onOpenAppearanceStudio = { viewModel.setOverlay(ActiveOverlay.APPEARANCE_STUDIO) },
                            onOpenStorageHub = { viewModel.openStorageHub(initialTab = 0) },
                            onOpenFocusTimer = { viewModel.setOverlay(ActiveOverlay.FOCUS_TIMER) },
                            onNavigateHome = { viewModel.navigateToHome(secTab.id) },
                            modifier = Modifier.weight(1f - splitRatio).fillMaxHeight()
                        )
                    }
                } else {
                    // Portrait Vertical Split-Screen
                    Column(modifier = Modifier.fillMaxSize()) {
                        BrowserTabPane(
                            tab = primaryTab,
                            isSplitMode = true,
                            isFocusedPane = activePane == SplitPane.PRIMARY,
                            paneLabel = "TOP PANE",
                            isOnline = isOnline,
                            isCloudSynced = isVaultUnlocked,
                            settings = settings,
                            appearanceConfig = appearanceConfig,
                            shortcuts = shortcuts,
                            savedOfflineCount = readingList.count { it.isCachedLocally },
                            vaultCount = vaultCredentials.size,
                            focusState = focusState,
                            webViewManager = webViewManager,
                            onPaneFocus = { viewModel.setActivePane(SplitPane.PRIMARY) },
                            onFocusSearch = {
                                viewModel.setActivePane(SplitPane.PRIMARY)
                                isEditingAddress = true
                                urlFocusRequester.requestFocus()
                            },
                            onVoiceSearch = {
                                viewModel.setActivePane(SplitPane.PRIMARY)
                                launchVoiceSearch()
                            },
                            onOpenUrl = { url ->
                                viewModel.setActivePane(SplitPane.PRIMARY)
                                navigateTab(primaryTab, url)
                            },
                            onAddShortcut = { t, u, a -> viewModel.addShortcut(t, u, a) },
                            onDeleteShortcut = { viewModel.deleteShortcut(it) },
                            onOpenVault = { viewModel.setOverlay(ActiveOverlay.PASSWORD_VAULT) },
                            onOpenOfflineReading = { viewModel.setOverlay(ActiveOverlay.OFFLINE_READING) },
                            onOpenNewPrivateTab = { viewModel.createNewTab(isPrivate = true) },
                            onOpenPowerTools = { viewModel.setOverlay(ActiveOverlay.POWER_TOOLS) },
                            onOpenSettings = { viewModel.setOverlay(ActiveOverlay.SETTINGS_SHIELD) },
                            onOpenAppearanceStudio = { viewModel.setOverlay(ActiveOverlay.APPEARANCE_STUDIO) },
                            onOpenStorageHub = { viewModel.openStorageHub(initialTab = 0) },
                            onOpenFocusTimer = { viewModel.setOverlay(ActiveOverlay.FOCUS_TIMER) },
                            onNavigateHome = { viewModel.navigateToHome(primaryTab.id) },
                            modifier = Modifier.weight(splitRatio).fillMaxWidth()
                        )

                        // Horizontal Draggable Split Divider Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .pointerInput(Unit) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        viewModel.updateSplitRatio(dragAmount.y / containerHeightPx)
                                    }
                                }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "SPLIT VIEW • DRAG TO RESIZE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IconButton(
                                    onClick = { viewModel.swapSplitPanes() },
                                    modifier = Modifier.size(24.dp).testTag("split_swap_button")
                                ) {
                                    Icon(Icons.Default.SwapVert, contentDescription = "Swap panes", modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = { viewModel.toggleSplitView() },
                                    modifier = Modifier.size(24.dp).testTag("split_close_button")
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Exit split screen", modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        BrowserTabPane(
                            tab = secTab,
                            isSplitMode = true,
                            isFocusedPane = activePane == SplitPane.SECONDARY,
                            paneLabel = "BOTTOM PANE",
                            isOnline = isOnline,
                            isCloudSynced = isVaultUnlocked,
                            settings = settings,
                            appearanceConfig = appearanceConfig,
                            shortcuts = shortcuts,
                            savedOfflineCount = readingList.count { it.isCachedLocally },
                            vaultCount = vaultCredentials.size,
                            focusState = focusState,
                            webViewManager = webViewManager,
                            onPaneFocus = { viewModel.setActivePane(SplitPane.SECONDARY) },
                            onFocusSearch = {
                                viewModel.setActivePane(SplitPane.SECONDARY)
                                isEditingAddress = true
                                urlFocusRequester.requestFocus()
                            },
                            onVoiceSearch = {
                                viewModel.setActivePane(SplitPane.SECONDARY)
                                launchVoiceSearch()
                            },
                            onOpenUrl = { url ->
                                viewModel.setActivePane(SplitPane.SECONDARY)
                                navigateTab(secTab, url)
                            },
                            onAddShortcut = { t, u, a -> viewModel.addShortcut(t, u, a) },
                            onDeleteShortcut = { viewModel.deleteShortcut(it) },
                            onOpenVault = { viewModel.setOverlay(ActiveOverlay.PASSWORD_VAULT) },
                            onOpenOfflineReading = { viewModel.setOverlay(ActiveOverlay.OFFLINE_READING) },
                            onOpenNewPrivateTab = { viewModel.createNewTab(isPrivate = true) },
                            onOpenPowerTools = { viewModel.setOverlay(ActiveOverlay.POWER_TOOLS) },
                            onOpenSettings = { viewModel.setOverlay(ActiveOverlay.SETTINGS_SHIELD) },
                            onOpenAppearanceStudio = { viewModel.setOverlay(ActiveOverlay.APPEARANCE_STUDIO) },
                            onOpenStorageHub = { viewModel.openStorageHub(initialTab = 0) },
                            onOpenFocusTimer = { viewModel.setOverlay(ActiveOverlay.FOCUS_TIMER) },
                            onNavigateHome = { viewModel.navigateToHome(secTab.id) },
                            modifier = Modifier.weight(1f - splitRatio).fillMaxWidth()
                        )
                    }
                }

                // Floating "Download Video / Audio" Pill Button (Video & Audio Streams ONLY — no webpage images)
                if (!isInPipMode) {
                    val hasWebPage = activeTab.url.startsWith("http://", ignoreCase = true) ||
                        activeTab.url.startsWith("https://", ignoreCase = true)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = hasWebPage || detectedVideos.isNotEmpty() || ongoingDownloads.isNotEmpty(),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = if (statusBanner != null) 62.dp else 16.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            shape = RoundedCornerShape(24.dp),
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .height(48.dp)
                                .clickable {
                                    hasPublicStorageAccess = viewModel.hasPublicStorageAccess()
                                    hasNotificationPermission = viewModel.hasNotificationPermission()
                                    if (activeTab.url.startsWith("http")) {
                                        webViewManager.scanPageForVideos(activeTab.id)
                                    }
                                    val targetTab = when {
                                        ongoingDownloads.isNotEmpty() -> 0
                                        detectedVideos.isNotEmpty() -> 1
                                        else -> 0
                                    }
                                    viewModel.openDownloadsManager(initialTab = targetTab)
                                }
                                .testTag("floating_download_video_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (ongoingDownloads.isNotEmpty()) {
                                    if (aggregateDownloadFraction >= 0f) {
                                        CircularProgressIndicator(
                                            progress = { aggregateDownloadFraction },
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                    val pct = if (aggregateDownloadFraction >= 0f) {
                                        (aggregateDownloadFraction * 100f).toInt()
                                    } else {
                                        -1
                                    }
                                    val labelText = when {
                                        ongoingDownloads.size > 1 && pct >= 0 -> "Downloading (${ongoingDownloads.size}) • $pct%"
                                        ongoingDownloads.size > 1 -> "Downloading (${ongoingDownloads.size})..."
                                        pct >= 0 -> "Downloading $pct%"
                                        else -> "Downloading..."
                                    }
                                    Text(
                                        text = labelText,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = "Download detected video and audio streams",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    val topStream = detectedVideos.firstOrNull()
                                    val streamLabel = when {
                                        detectedVideos.size > 1 -> "Download Video (${detectedVideos.size})"
                                        topStream != null -> {
                                            val meta = listOfNotNull(
                                                topStream.qualityLabel.takeIf { it.isNotBlank() && it != "Auto" },
                                                topStream.formatLabel.takeIf { it.isNotBlank() }
                                            ).joinToString(" ")
                                            if (meta.isNotBlank()) "Download $meta" else "Download Video (1)"
                                        }
                                        else -> "Video Downloads"
                                    }
                                    Text(
                                        text = streamLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Transient Toast / Status Pill
                if (!isInPipMode) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = statusBanner != null,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(14.dp),
                            tonalElevation = 6.dp,
                            modifier = Modifier.border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                RoundedCornerShape(14.dp)
                            )
                        ) {
                            Text(
                                text = statusBanner.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }

            // --- BOTTOM STACK: OPTIONAL BOTTOM SEARCH BAR + NAVIGATION TOOLBAR (HIDDEN IN PIP MODE) ---
            if (!isInPipMode) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (isBottomSearchBar) Modifier.imePadding() else Modifier)
                ) {
                    if (isBottomSearchBar) {
                        renderOmniboxChrome(true)
                    }
                    Surface(
                        color = chromeSurfaceColor,
                        tonalElevation = if (useWallpaperChrome) 0.dp else 3.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .height(uiTokens.bottomBarHeightDp)
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            IconButton(
                                onClick = {
                                    if (!webViewManager.goBack(activeTab.id) && activeTab.url.isNotBlank()) {
                                        viewModel.navigateToHome(activeTab.id)
                                    }
                                },
                                enabled = activeTab.canGoBack || activeTab.url.isNotBlank(),
                                modifier = Modifier.size(48.dp).testTag("nav_back_button")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.back_button_cd),
                                    modifier = Modifier.size(uiTokens.iconSizeDp)
                                )
                            }

                            IconButton(
                                onClick = { webViewManager.goForward(activeTab.id) },
                                enabled = activeTab.canGoForward,
                                modifier = Modifier.size(48.dp).testTag("nav_forward_button")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = stringResource(R.string.forward_button_cd),
                                    modifier = Modifier.size(uiTokens.iconSizeDp)
                                )
                            }

                            IconButton(
                                onClick = { viewModel.navigateToHome(activeTab.id) },
                                modifier = Modifier.size(48.dp).testTag("nav_home_button")
                            ) {
                                Icon(
                                    Icons.Default.Home,
                                    contentDescription = stringResource(R.string.home_button_cd),
                                    modifier = Modifier.size(uiTokens.iconSizeDp)
                                )
                            }

                            // Save Offline / Open Offline Reading
                            IconButton(
                                onClick = {
                                    if (activeTab.url.startsWith("http") && !activeTab.isShowingOfflineSnapshot) {
                                        viewModel.saveCurrentPageForOffline(activeTab.url, activeTab.title)
                                    } else {
                                        viewModel.setOverlay(ActiveOverlay.OFFLINE_READING)
                                    }
                                },
                                enabled = !isSavingOffline,
                                modifier = Modifier.size(48.dp).testTag("nav_offline_button")
                            ) {
                                if (isSavingOffline) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(
                                        imageVector = if (activeTab.url.startsWith("http")) Icons.Default.CloudDownload
                                        else Icons.Default.OfflinePin,
                                        contentDescription = stringResource(R.string.save_offline_cd),
                                        tint = if (activeTab.url.startsWith("http")) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(uiTokens.iconSizeDp)
                                    )
                                }
                            }

                            // Tab Count Switcher Pill
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clickable { viewModel.setOverlay(ActiveOverlay.TAB_SWITCHER) }
                                    .testTag("nav_tabs_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .border(
                                            width = 1.8.dp,
                                            color = if (activeTab.isPrivate || uiTokens.uiStyle == BrowserUiStyle.OPERA_GAMING) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurface,
                                            shape = RoundedCornerShape(
                                                if (uiTokens.uiStyle == BrowserUiStyle.OPERA_GAMING) 3.dp else 7.dp
                                            )
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = tabs.size.coerceAtMost(99).toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (activeTab.isPrivate || uiTokens.uiStyle == BrowserUiStyle.OPERA_GAMING) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            // Power Tools Hub
                            Box(
                                modifier = Modifier.size(48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                IconButton(
                                    onClick = { viewModel.setOverlay(ActiveOverlay.POWER_TOOLS) },
                                    modifier = Modifier.size(48.dp).testTag("nav_power_tools_button")
                                ) {
                                    Icon(
                                        Icons.Default.GridView,
                                        contentDescription = stringResource(R.string.power_tools_cd),
                                        tint = if (secondaryTab != null || focusState.isActive) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(uiTokens.iconSizeDp)
                                    )
                                }
                                if (secondaryTab != null || focusState.isActive) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 10.dp, end = 10.dp)
                                            .size(7.dp)
                                            .background(ShieldEmerald, CircleShape)
                                    )
                                }
                            }

                            // Shield & Settings
                            IconButton(
                                onClick = { viewModel.setOverlay(ActiveOverlay.SETTINGS_SHIELD) },
                                modifier = Modifier.size(48.dp).testTag("nav_settings_button")
                            ) {
                                Icon(
                                    Icons.Default.Tune,
                                    contentDescription = stringResource(R.string.menu_button_cd),
                                    modifier = Modifier.size(uiTokens.iconSizeDp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- FULL-SCREEN POWER-USER OVERLAYS ---
        if (!isInPipMode || activeOverlay == ActiveOverlay.VIDEO_PLAYER) {
            when (activeOverlay) {
                ActiveOverlay.NONE -> Unit

                ActiveOverlay.TAB_SWITCHER -> TabSwitcherOverlay(
                    tabs = tabs,
                    recentlyClosedTabs = recentlyClosedTabs,
                    activeTabId = activeTab.id,
                    onSelectTab = { targetTabId ->
                        val prevTab = activeTab
                        if (prevTab.id != targetTabId && prevTab.url.startsWith("http")) {
                            webViewManager.capturePlayingWebVideoForPip(prevTab.id) { videoUrl, videoTitle, posMs ->
                                if (!videoUrl.isNullOrBlank()) {
                                    viewModel.openFloatingPipForWebVideo(videoUrl, videoTitle, posMs)
                                }
                            }
                        }
                        viewModel.selectTab(targetTabId)
                    },
                    onCloseTab = { tabId ->
                        viewModel.closeTab(tabId) { id, wasPrivate ->
                            webViewManager.destroyTab(id, wasPrivate)
                        }
                    },
                    onDuplicateTab = { tabId ->
                        viewModel.duplicateTab(tabId) { dup, url ->
                            navigateTab(dup, url)
                        }
                    },
                    onTogglePinTab = { tabId -> viewModel.togglePinTab(tabId) },
                    onToggleMuteTab = { tabId ->
                        val muted = viewModel.toggleMuteTab(tabId)
                        webViewManager.setTabMuted(tabId, muted)
                    },
                    onReopenClosedTab = { rec ->
                        viewModel.reopenClosedTab(rec) { reopened, url ->
                            navigateTab(reopened, url)
                        }
                    },
                    onClearClosedTabs = { viewModel.clearClosedTabs() },
                    onNewTab = { isPrivate ->
                        val prevTab = activeTab
                        if (prevTab.url.startsWith("http")) {
                            webViewManager.capturePlayingWebVideoForPip(prevTab.id) { videoUrl, videoTitle, posMs ->
                                if (!videoUrl.isNullOrBlank()) {
                                    viewModel.openFloatingPipForWebVideo(videoUrl, videoTitle, posMs)
                                }
                            }
                        }
                        viewModel.createNewTab(isPrivate = isPrivate)
                    },
                    onWipeAllPrivateTabs = {
                        viewModel.wipeAllPrivateTabs { ids -> webViewManager.wipePrivateSessionData(ids) }
                    },
                    onDismiss = { viewModel.setOverlay(ActiveOverlay.NONE) }
                )

                ActiveOverlay.POWER_TOOLS -> PowerToolsSheet(
                    hasActiveWebPage = activeTab.url.startsWith("http"),
                    isSplitActive = secondaryTab != null,
                    focusState = focusState,
                    networkTotalCount = networkLogs.size,
                    networkBlockedCount = networkLogs.count { it.wasBlocked },
                    clipsCount = scratchpadClips.size,
                    offlineCount = readingList.count { it.isCachedLocally },
                    detectedVideosCount = detectedVideos.size,
                    downloadedVideosCount = downloadedMedia.size,
                    savedPdfsCount = savedPdfs.size,
                    closedTabsCount = recentlyClosedTabs.size,
                    activeZoomPercent = activeTab.zoomPercent,
                    activeTabMuted = activeTab.isMuted,
                    activeAutoRefreshSec = activeTab.autoRefreshSec,
                    isSecretVaultConfigured = secretVaultConfig != null,
                    vpnConnected = vpnState.status == VpnConnectionStatus.CONNECTED && vpnState.activeServer != null,
                    vpnActiveCountryCode = vpnState.activeServer?.countryCode,
                    storageConnectedLabel = connectedStorageLabel,
                    onToggleSplitView = { viewModel.toggleSplitView() },
                    onOpenReaderMode = {
                        webViewManager.extractReadableArticle(
                            tabId = activeTab.id,
                            fallbackUrl = activeTab.url,
                            fallbackTitle = activeTab.title
                        ) { article ->
                            viewModel.setReaderArticle(article)
                        }
                    },
                    onOpenScratchpad = { viewModel.setOverlay(ActiveOverlay.SCRATCHPAD) },
                    onOpenNetworkInspector = { viewModel.setOverlay(ActiveOverlay.NETWORK_INSPECTOR) },
                    onOpenFocusTimer = { viewModel.setOverlay(ActiveOverlay.FOCUS_TIMER) },
                    onEnterPipMode = {
                        if (activeTab.url.startsWith("http")) {
                            webViewManager.capturePlayingWebVideoForPip(activeTab.id) { videoUrl, videoTitle, posMs ->
                                if (!videoUrl.isNullOrBlank()) {
                                    viewModel.openFloatingPipForWebVideo(videoUrl, videoTitle, posMs)
                                }
                                onEnterPipMode()
                            }
                        } else {
                            onEnterPipMode()
                        }
                    },
                    onOpenFindInPage = { viewModel.openFindInPage() },
                    onOpenOfflineReading = { viewModel.setOverlay(ActiveOverlay.OFFLINE_READING) },
                    onOpenVault = { viewModel.setOverlay(ActiveOverlay.PASSWORD_VAULT) },
                    onOpenNewPrivateTab = { viewModel.createNewTab(isPrivate = true) },
                    onOpenVideoDownloader = {
                        hasPublicStorageAccess = viewModel.hasPublicStorageAccess()
                        hasNotificationPermission = viewModel.hasNotificationPermission()
                        if (activeTab.url.startsWith("http")) {
                            webViewManager.scanPageForVideos(activeTab.id)
                        }
                        viewModel.openDownloadsManager(initialTab = 0)
                    },
                    onOpenVideoPlayer = {
                        val firstDetected = detectedVideos.firstOrNull()
                        if (firstDetected != null) {
                            val variants = if (firstDetected.hlsVariants.isNotEmpty()) {
                                firstDetected.hlsVariants.map { it.qualityLabel to it.url }
                            } else {
                                detectedVideos.map { "${it.formatLabel} • ${it.qualityLabel}" to it.url }
                            }
                            viewModel.openVideoPlayer(
                                VideoPlayerRequest(
                                    title = firstDetected.title,
                                    primarySource = firstDetected.url,
                                    isLocalFile = false,
                                    isAudioOnly = firstDetected.isAudio,
                                    qualityVariants = variants
                                )
                            )
                        } else {
                            viewModel.setOverlay(ActiveOverlay.VIDEO_PLAYER)
                        }
                    },
                    onOpenPdfTools = {
                        viewModel.refreshSavedPdfs()
                        viewModel.setOverlay(ActiveOverlay.PDF_TOOLS)
                    },
                    onOpenSpeedTest = { viewModel.setOverlay(ActiveOverlay.SPEED_TEST) },
                    onOpenSecretVaultSetup = {
                        viewModel.clearSecretVaultError()
                        viewModel.setOverlay(
                            if (isSecretVaultUnlocked) ActiveOverlay.SECRET_MEDIA_VAULT
                            else ActiveOverlay.SECRET_VAULT_SETUP
                        )
                    },
                    onOpenPageControls = {
                        viewModel.setOverlay(ActiveOverlay.NONE)
                        showPageControlsDialog = true
                    },
                    onOpenQrShare = {
                        viewModel.setOverlay(ActiveOverlay.NONE)
                        showQrShareDialog = true
                    },
                    onOpenScreenshot = {
                        viewModel.setOverlay(ActiveOverlay.NONE)
                        showScreenshotDialog = true
                    },
                    onOpenSiteDataCleaner = {
                        viewModel.setOverlay(ActiveOverlay.NONE)
                        showSiteDataCleanerDialog = true
                    },
                    onOpenTabSearch = { viewModel.setOverlay(ActiveOverlay.TAB_SWITCHER) },
                    onReopenClosedTab = {
                        viewModel.reopenClosedTab(null) { reopened, url ->
                            navigateTab(reopened, url)
                        }
                    },
                    onTranslatePage = {
                        startInlinePageTranslation(preferredTranslateLanguage)
                    },
                    onOpenVpnProxy = { viewModel.setOverlay(ActiveOverlay.VPN_PROXY) },
                    onOpenStorageHub = { viewModel.openStorageHub(initialTab = 0) },
                    onDismiss = { viewModel.setOverlay(ActiveOverlay.NONE) }
                )

                ActiveOverlay.VPN_PROXY -> VpnProxySheet(
                    vpnState = vpnState,
                    onRefreshDirectory = { viewModel.refreshVpnDirectory() },
                    onConnectCountry = { viewModel.connectToVpnCountry(it) },
                    onConnectServer = { viewModel.connectToVpnServer(it) },
                    onDisconnect = { viewModel.disconnectVpn() },
                    onHopRandomCountry = { viewModel.hopToRandomDifferentCountry() },
                    onSelectRotationBufferMinutes = { viewModel.setVpnRotationBufferMinutes(it) },
                    onAddCustomServer = { code, label, proto, host, port, user, pass ->
                        viewModel.addCustomVpnServer(code, label, proto, host, port, user, pass)
                    },
                    onDeleteCustomServer = { viewModel.deleteCustomVpnServer(it) },
                    onDismiss = { viewModel.setOverlay(ActiveOverlay.NONE) }
                )

                ActiveOverlay.READER_MODE -> {
                    val article = readerArticle
                    if (article != null) {
                        ReaderModeSheet(
                            article = article,
                            mediaCoordinator = viewModel.mediaCoordinator,
                            onDismiss = { viewModel.clearReaderArticle() }
                        )
                    } else {
                        viewModel.setOverlay(ActiveOverlay.NONE)
                    }
                }

                ActiveOverlay.SCRATCHPAD -> ScratchpadSheet(
                    clips = scratchpadClips,
                    activePageTitle = activeTab.title,
                    activePageUrl = activeTab.url,
                    onRequestClipCurrentPage = { onCaptured ->
                        webViewManager.extractClipSnippet(activeTab.id, onCaptured)
                    },
                    onSaveClip = { id, title, url, content, tag ->
                        viewModel.saveScratchpadClip(id, title, url, content, tag)
                    },
                    onDeleteClip = { viewModel.deleteScratchpadClip(it) },
                    onExportClipToText = { title, body ->
                        runWithStoragePermission { viewModel.exportClipToTextFile(title, body) }
                    },
                    onExportClipToPdf = { title, body ->
                        runWithStoragePermission { viewModel.convertTextToPdf(title, body) }
                    },
                    onOpenUrl = { url ->
                        viewModel.setOverlay(ActiveOverlay.NONE)
                        navigateCurrentTab(url)
                    },
                    onCopiedNotice = { viewModel.showTransientBanner(it) },
                    onDismiss = { viewModel.setOverlay(ActiveOverlay.NONE) }
                )

                ActiveOverlay.NETWORK_INSPECTOR -> NetworkInspectorSheet(
                    logs = networkLogs,
                    customBlockedHosts = customBlockedHosts,
                    onToggleCustomBlockHost = { host ->
                        viewModel.toggleCustomBlockedHost(host)
                    },
                    onClearLogs = { viewModel.clearNetworkLogs() },
                    onDismiss = { viewModel.setOverlay(ActiveOverlay.NONE) }
                )

                ActiveOverlay.FOCUS_TIMER -> FocusTimerSheet(
                    focusState = focusState,
                    blocklist = focusBlocklist,
                    onStartSession = { viewModel.startFocusSession(it) },
                    onTogglePause = { viewModel.togglePauseFocus() },
                    onStopSession = { viewModel.stopFocusSession() },
                    onAddDomain = { viewModel.addFocusDomain(it) },
                    onRemoveDomain = { viewModel.removeFocusDomain(it) },
                    onDismiss = { viewModel.setOverlay(ActiveOverlay.NONE) }
                )

                ActiveOverlay.PASSWORD_VAULT -> Unit

                ActiveOverlay.OFFLINE_READING -> OfflineReadingSheet(
                    items = readingList,
                    isOnline = isOnline,
                    isSavingOffline = isSavingOffline,
                    activePageUrl = activeTab.url,
                    activePageTitle = activeTab.title,
                    readerState = offlineReaderState,
                    onSaveCurrentPage = { viewModel.saveCurrentPageForOffline(activeTab.url, activeTab.title) },
                    onOpenOfflineReader = { viewModel.openOfflineReader(it) },
                    onCloseOfflineReader = { viewModel.closeOfflineReader() },
                    onLoadOfflineHtmlInBrowser = { url, title, html ->
                        val tab = viewModel.activeTab.value
                        viewModel.markTabOfflineSnapshot(tab.id, url, title)
                        webViewManager.loadOfflineHtml(tab, url, html)
                    },
                    onCacheSyncedItemLocally = { viewModel.cacheSyncedPageLocally(it) },
                    onToggleArchive = { viewModel.toggleReadingArchived(it) },
                    onDeleteItem = { viewModel.deleteReadingPage(it) },
                    onDismiss = { viewModel.setOverlay(ActiveOverlay.NONE) }
                )

                ActiveOverlay.SETTINGS_SHIELD -> SettingsAndShieldSheet(
                    settings = settings,
                    appearanceConfig = appearanceConfig,
                    isVaultUnlocked = isVaultUnlocked,
                    keyFingerprint = unlockedFingerprint,
                    preferredTranslateLanguage = preferredTranslateLanguage,
                    activePageHost = currentHost,
                    activeTabBlockedCount = activeTab.blockedCount,
                    isDesktopMode = activeTab.isDesktopMode,
                    allowlistedVersion = allowlistedVersion,
                    onSetThemeMode = { viewModel.setThemeMode(it) },
                    onSetAdBlockEnabled = { viewModel.setAdBlockEnabled(it) },
                    onSetHttpsOnlyEnabled = { viewModel.setHttpsOnlyEnabled(it) },
                    onSetDarkWebPagesEnabled = { viewModel.setDarkWebPagesEnabled(it) },
                    onSetNotificationsEnabled = { viewModel.setNotificationsEnabled(it) },
                    onSetSearchEngine = { viewModel.setSearchEngine(it) },
                    onSetPreferredTranslateLanguage = { viewModel.setPreferredTranslateLanguage(it) },
                    onToggleSiteAllowlist = { host ->
                        viewModel.toggleAllowlistForHost(host)
                        webViewManager.reload(activeTab.id)
                    },
                    onToggleDesktopMode = {
                        val nowDesktop = viewModel.toggleDesktopMode(activeTab.id)
                        webViewManager.applyDesktopMode(activeTab.id, nowDesktop)
                    },
                    onSendTestNotification = { viewModel.sendTestSecurityNotification() },
                    onOpenVaultUnlock = { viewModel.setOverlay(ActiveOverlay.PASSWORD_VAULT) },
                    onLockVault = { viewModel.lockVault() },
                    onOpenAppearanceStudio = { viewModel.setOverlay(ActiveOverlay.APPEARANCE_STUDIO) },
                    storageConnectedLabel = connectedStorageLabel,
                    onOpenStorageHub = { tab -> viewModel.openStorageHub(initialTab = tab) },
                    onDismiss = { viewModel.setOverlay(ActiveOverlay.NONE) }
                )

                ActiveOverlay.APPEARANCE_STUDIO -> AppearanceStudioSheet(
                    appearanceConfig = appearanceConfig,
                    themeMode = settings.themeMode,
                    onSelectUiStyle = { viewModel.selectUiStyle(it) },
                    onSetThemeMode = { viewModel.setThemeMode(it) },
                    onUpdateConfig = { viewModel.updateAppearanceConfig(it) },
                    onImportCustomWallpaper = { viewModel.importCustomWallpaper(it) },
                    onResetDefaults = { viewModel.resetAppearanceToStyleDefaults() },
                    onBeforeLaunchSystemPicker = { viewModel.markAwaitingSystemPicker() },
                    onDismiss = { viewModel.setOverlay(ActiveOverlay.NONE) }
                )

                ActiveOverlay.STORAGE_HUB -> StoragePermissionsHubSheet(
                    initialTab = storageHubInitialTab,
                    deviceStorageState = deviceStorageState,
                    textFilePreview = textFilePreview,
                    hasPublicDownloadsReady = hasPublicStorageAccess,
                    notificationsEnabledInApp = settings.notificationsEnabled,
                    onSetNotificationsEnabled = { viewModel.setNotificationsEnabled(it) },
                    onSendTestNotification = { viewModel.sendTestSecurityNotification() },
                    onConnectStorageFolder = {
                        try {
                            viewModel.markAwaitingSystemPicker()
                            connectFolderTreeLauncher.launch(null)
                        } catch (_: Throwable) {
                            viewModel.clearAwaitingSystemPicker()
                            viewModel.showTransientBanner("No folder connector available on this device. Use System Picker instead.")
                        }
                    },
                    onDisconnectStorageFolder = { viewModel.disconnectStorageFolder() },
                    onRefreshStorageFolder = { viewModel.refreshConnectedStorageFolder() },
                    onToggleMirrorDownloads = { enabled -> viewModel.setMirrorDownloadsToConnectedFolder(enabled) },
                    onNavigateStorageBreadcrumb = { idx -> viewModel.navigateStorageBreadcrumb(idx) },
                    onOpenStorageEntry = { entry ->
                        viewModel.openStorageEntry(entry, returnTo = ActiveOverlay.STORAGE_HUB)
                    },
                    onShareStorageEntry = { entry -> viewModel.shareStorageEntry(entry, context) },
                    onHideStorageEntryInVault = { entry -> viewModel.hideStorageEntryInVault(entry) },
                    onDeleteStorageEntry = { entry -> viewModel.deleteStorageEntry(entry) },
                    onCloseTextPreview = { viewModel.closeTextFilePreview() },
                    onBrowseSystemFilePicker = {
                        try {
                            viewModel.markAwaitingSystemPicker()
                            localStorageFileLauncher.launch(arrayOf("*/*"))
                        } catch (_: Throwable) {
                            viewModel.clearAwaitingSystemPicker()
                            viewModel.showTransientBanner("Unable to launch device file picker.")
                        }
                    },
                    onOpenGalleryUri = { uri ->
                        viewModel.clearAwaitingSystemPicker()
                        viewModel.openExternalFile(
                            request = ExternalOpenRequest(uriString = uri.toString(), mimeType = null),
                            returnTo = ActiveOverlay.STORAGE_HUB
                        )
                    },
                    onOpenAppearanceStudio = { viewModel.setOverlay(ActiveOverlay.APPEARANCE_STUDIO) },
                    onOpenDownloadsFolder = { viewModel.openSystemDownloadsFolder(context) },
                    onBeforeLaunchSystemPicker = { viewModel.markAwaitingSystemPicker() },
                    onShowNotice = { msg -> viewModel.showTransientBanner(msg) },
                    onDismiss = { viewModel.setOverlay(ActiveOverlay.NONE) }
                )

                ActiveOverlay.VIDEO_DOWNLOADER -> VideoDownloaderSheet(
                    initialTab = downloaderInitialTab,
                    hasStorageAccess = hasPublicStorageAccess,
                    hasNotificationPermission = hasNotificationPermission,
                    detectedVideos = detectedVideos,
                    downloadedVideos = downloadedMedia,
                    activeDownloads = activeDownloads,
                    onRequestStoragePermission = { requestLegacyStorageIfNeeded() },
                    onRequestNotificationPermission = { requestNotificationPermissionIfNeeded() },
                    onOpenDownloadsFolder = { viewModel.openSystemDownloadsFolder(context) },
                    onBrowseDeviceFile = {
                        try {
                            viewModel.markAwaitingSystemPicker()
                            localStorageFileLauncher.launch(arrayOf("*/*"))
                        } catch (_: Throwable) {
                            viewModel.clearAwaitingSystemPicker()
                            viewModel.showTransientBanner("Unable to launch device file picker.")
                        }
                    },
                    onRescanPage = {
                        webViewManager.scanPageForVideos(activeTab.id)
                        viewModel.showTransientBanner("Scanned webpage for video & audio streams.")
                    },
                    onDownloadVideo = { url, title, quality ->
                        runWithStoragePermission {
                            viewModel.startVideoDownload(url, title, quality)
                        }
                    },
                    onSystemDownload = { url, title ->
                        runWithStoragePermission {
                            viewModel.enqueueSystemDownload(url, title)
                        }
                    },
                    onDownloadAllMedia = { videos ->
                        runWithStoragePermission {
                            viewModel.downloadAllDetectedMedia(videos)
                        }
                    },
                    onCancelDownload = { transferId -> viewModel.cancelDownload(transferId) },
                    onRetryDownload = { transfer ->
                        runWithStoragePermission {
                            viewModel.retryFailedDownload(transfer)
                        }
                    },
                    onDismissFailedDownload = { transferId -> viewModel.dismissFailedDownload(transferId) },
                    onPlayStream = { media ->
                        val variants = if (media.hlsVariants.isNotEmpty()) {
                            media.hlsVariants.map { it.qualityLabel to it.url }
                        } else {
                            detectedVideos.map { "${it.formatLabel} • ${it.qualityLabel}" to it.url }
                        }
                        viewModel.openVideoPlayer(
                            request = VideoPlayerRequest(
                                title = media.title,
                                primarySource = media.url,
                                isLocalFile = false,
                                isAudioOnly = media.isAudio,
                                qualityVariants = variants
                            ),
                            returnTo = ActiveOverlay.VIDEO_DOWNLOADER
                        )
                    },
                    onPlayDownloaded = { item ->
                        viewModel.openDownloadedItem(item)
                    },
                    onShareDownloaded = { item ->
                        viewModel.shareDownloadedItem(item)
                    },
                    onHideDownloadedInVault = { item ->
                        viewModel.hideDownloadedItemInVault(item)
                    },
                    onDeleteDownloaded = { viewModel.deleteDownloadedMedia(it) },
                    deviceStorageState = deviceStorageState,
                    textFilePreview = textFilePreview,
                    onConnectStorageFolder = {
                        try {
                            viewModel.markAwaitingSystemPicker()
                            connectFolderTreeLauncher.launch(null)
                        } catch (_: Throwable) {
                            viewModel.clearAwaitingSystemPicker()
                            viewModel.showTransientBanner("No folder connector available on this device. Use System Picker instead.")
                        }
                    },
                    onDisconnectStorageFolder = { viewModel.disconnectStorageFolder() },
                    onRefreshStorageFolder = { viewModel.refreshConnectedStorageFolder() },
                    onToggleMirrorDownloads = { enabled -> viewModel.setMirrorDownloadsToConnectedFolder(enabled) },
                    onNavigateStorageBreadcrumb = { idx -> viewModel.navigateStorageBreadcrumb(idx) },
                    onOpenStorageEntry = { entry -> viewModel.openStorageEntry(entry) },
                    onShareStorageEntry = { entry -> viewModel.shareStorageEntry(entry, context) },
                    onHideStorageEntryInVault = { entry -> viewModel.hideStorageEntryInVault(entry) },
                    onDeleteStorageEntry = { entry -> viewModel.deleteStorageEntry(entry) },
                    onCloseTextPreview = { viewModel.closeTextFilePreview() },
                    onDismiss = { viewModel.setOverlay(ActiveOverlay.NONE) }
                )

                ActiveOverlay.VIDEO_PLAYER -> VideoPlayerSheet(
                    request = videoPlayerRequest,
                    mediaCoordinator = viewModel.mediaCoordinator,
                    downloadedMedia = downloadedMedia,
                    isInSystemPipMode = isInPipMode,
                    backgroundAudioActive = backgroundAudioActive,
                    pipCommandFlow = pipCommandFlow,
                    onPlaybackStateChanged = onUpdatePipPlaybackState,
                    onSelectLocalUri = { uri, isAudio ->
                        viewModel.openVideoPlayer(
                            VideoPlayerRequest(
                                title = if (isAudio) "Local Audio" else "Local Video",
                                primarySource = uri.toString(),
                                isLocalFile = true,
                                isAudioOnly = isAudio
                            )
                        )
                    },
                    onOpenStreamUrl = { url ->
                        viewModel.openVideoPlayer(
                            VideoPlayerRequest(
                                title = "Network Media Stream",
                                primarySource = url,
                                isLocalFile = false
                            )
                        )
                    },
                    onMinimizeToFloatingPip = { req, posMs ->
                        viewModel.minimizePlayerToFloatingPip(req, posMs)
                    },
                    onEnterPipMode = onEnterPipMode,
                    onSaveFrameSnapshot = { bmp, title ->
                        viewModel.saveVideoFrameSnapshot(bmp, title)
                    },
                    onToggleBackgroundAudio = { active, title, subtitle ->
                        viewModel.setMediaBackgroundAudioRunning(active, title, subtitle)
                    },
                    onShowNotice = { msg -> viewModel.showTransientBanner(msg) },
                    onBeforeLaunchSystemPicker = { viewModel.markAwaitingSystemPicker() },
                    onDismiss = { viewModel.closeVideoPlayer() }
                )

                ActiveOverlay.PDF_TOOLS -> PdfToolsSheet(
                    pdfEngine = viewModel.pdfEngine,
                    savedPdfs = savedPdfs,
                    activePdf = activePdfDocument,
                    lastExportedImages = lastExportedPdfImages,
                    isBusy = isPdfBusy,
                    hasActiveWebPage = activeTab.url.startsWith("http"),
                    activePageTitle = activeTab.title,
                    onImportPdfUri = { viewModel.importPdfFromUri(it) },
                    onImportPdfUriForImages = { uri, onReady ->
                        viewModel.importPdfFromUriForImages(uri, onReady)
                    },
                    onConvertImagesToPdf = { uris, title -> viewModel.convertImagesToPdf(uris, title) },
                    onConvertTextToPdf = { title, body -> viewModel.convertTextToPdf(title, body) },
                    onConvertWebPageToPdf = {
                        viewModel.convertActiveWebViewToPdf(
                            webView = webViewManager.getWebView(activeTab.id),
                            title = activeTab.title
                        )
                    },
                    onOpenPdf = { viewModel.openPdfDocument(it) },
                    onCloseActivePdf = { viewModel.closeActivePdfDocument() },
                    onExtractPdfToImages = { doc, fmt, mode, range, curPage, highDpi ->
                        runWithStoragePermission {
                            viewModel.extractPdfPagesToImages(
                                item = doc,
                                format = fmt,
                                selectionMode = mode,
                                customRange = range,
                                currentPageOneBased = curPage,
                                highDpi = highDpi
                            )
                        }
                    },
                    onOpenExportedImage = { img -> viewModel.openDownloadedItem(img) },
                    onShareExportedImage = { img -> viewModel.shareDownloadedItem(img) },
                    onClearExportedImages = { viewModel.clearLastExportedPdfImages() },
                    onOpenDownloadsFolder = { viewModel.openSystemDownloadsFolder(context) },
                    onExportPdfToUri = { doc, uri -> viewModel.exportPdfToUri(doc, uri) },
                    onHidePdfInVault = { doc ->
                        viewModel.hideLocalFileInSecretVault(
                            filePath = doc.filePath,
                            displayName = "${doc.title}.pdf",
                            type = SecretMediaType.PDF,
                            mimeType = "application/pdf",
                            onOriginalHidden = { viewModel.deletePdfDocument(doc) }
                        )
                    },
                    onDeletePdf = { viewModel.deletePdfDocument(it) },
                    onBeforeLaunchSystemPicker = { viewModel.markAwaitingSystemPicker() },
                    onDismiss = {
                        viewModel.closeActivePdfDocument()
                        viewModel.setOverlay(ActiveOverlay.NONE)
                    }
                )

                ActiveOverlay.SPEED_TEST -> SpeedTestSheet(
                    liveState = speedTestState,
                    history = speedTestHistory,
                    onStartTest = { viewModel.startSpeedTest() },
                    onStopTest = { viewModel.stopSpeedTest() },
                    onClearHistory = { viewModel.clearSpeedTestHistory() },
                    onDismiss = {
                        viewModel.stopSpeedTest()
                        viewModel.setOverlay(ActiveOverlay.NONE)
                    }
                )

                ActiveOverlay.SECRET_VAULT_SETUP -> SecretVaultSetupSheet(
                    isAlreadyConfigured = secretVaultConfig != null,
                    isCurrentlyUnlocked = isSecretVaultUnlocked,
                    isBusy = secretVaultBusy,
                    errorMessage = secretVaultError,
                    onUnlockWithCode = { code ->
                        viewModel.unlockSecretVaultWithCode(code)
                    },
                    onSaveCode = { newCode, confirm, current ->
                        viewModel.setupOrChangeSecretCode(newCode, confirm, current)
                    },
                    onClearError = { viewModel.clearSecretVaultError() },
                    onDismiss = {
                        viewModel.clearSecretVaultError()
                        viewModel.setOverlay(
                            if (isSecretVaultUnlocked) ActiveOverlay.SECRET_MEDIA_VAULT else ActiveOverlay.NONE
                        )
                    }
                )

                ActiveOverlay.SECRET_MEDIA_VAULT -> {
                    if (isSecretVaultUnlocked) {
                        SecretMediaVaultSheet(
                            items = secretMediaItems,
                            imagePreview = secretImagePreview,
                            isBusy = secretVaultBusy,
                            pendingDeleteUris = pendingDeleteOriginalUris,
                            onHideUris = { uris, type -> viewModel.hideUrisInSecretVault(uris, type) },
                            onOriginalDeleteFinished = { count -> viewModel.onOriginalDeletePromptFinished(count) },
                            onClearPendingDeleteUris = { viewModel.clearPendingDeleteOriginalUris() },
                            onOpenItem = { viewModel.openSecretMediaItem(it) },
                            onCloseImagePreview = { viewModel.closeSecretImagePreview() },
                            onExportItem = { item, uri -> viewModel.exportSecretMediaItem(item, uri) },
                            onDeleteItem = { viewModel.deleteSecretMediaItem(it) },
                            onOpenChangeCode = {
                                viewModel.clearSecretVaultError()
                                viewModel.setOverlay(ActiveOverlay.SECRET_VAULT_SETUP)
                            },
                            onBeforeLaunchSystemPicker = { viewModel.markAwaitingSystemPicker() },
                            onLockAndClose = { viewModel.lockSecretMediaVault() }
                        )
                    } else {
                        viewModel.setOverlay(ActiveOverlay.NONE)
                    }
                }

                ActiveOverlay.IMAGE_VIEWER -> {
                    val imgReq = imageViewerRequest
                    if (imgReq != null) {
                        ImageViewerSheet(
                            request = imgReq,
                            onConvertToPdf = { uri, title ->
                                viewModel.setOverlay(ActiveOverlay.PDF_TOOLS)
                                viewModel.convertImagesToPdf(listOf(uri), title)
                            },
                            onHideInSecretVault = { req ->
                                viewModel.hideImageViewerInSecretVault(req)
                            },
                            onDismiss = { viewModel.closeImageViewer() }
                        )
                    } else {
                        viewModel.setOverlay(ActiveOverlay.NONE)
                    }
                }
            }
        }

        // Frosted-Glass Spring 3-Layer Password Vault Modal (Live Backdrop Blur + Gentle Spring Settle + Inactivity Biometric Re-Auth)
        val biometricAvailability = remember(activeOverlay, isVaultBiometricEnabled) {
            viewModel.checkBiometricAvailability()
        }
        val biometricPromptTitle = stringResource(R.string.vault_biometric_prompt_title)
        val biometricPromptSubtitle = stringResource(R.string.vault_biometric_prompt_subtitle)
        val biometricResumeSubtitle = stringResource(R.string.vault_biometric_resume_subtitle)
        val biometricEnableTitle = stringResource(R.string.vault_biometric_enable_prompt_title)
        val biometricEnableSubtitle = stringResource(R.string.vault_biometric_enable_prompt_subtitle)

        AnimatedVisibility(
            visible = isVaultOverlayVisible,
            enter = fadeIn(animationSpec = tween(180)),
            exit = fadeOut(animationSpec = tween(140)),
            modifier = Modifier.fillMaxSize()
        ) {
            val scrimAlpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.44f else 0.72f
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF060B14).copy(alpha = scrimAlpha + 0.08f),
                                Color(0xFF0B1220).copy(alpha = scrimAlpha)
                            )
                        )
                    )
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                    tonalElevation = 6.dp,
                    shadowElevation = 22.dp,
                    modifier = Modifier
                        .fillMaxSize()
                        .animateEnterExit(
                            enter = scaleIn(
                                initialScale = 0.94f,
                                transformOrigin = TransformOrigin.Center,
                                animationSpec = spring(
                                    dampingRatio = 0.74f,
                                    stiffness = 560f
                                )
                            ) + slideInVertically(
                                initialOffsetY = { it / 22 },
                                animationSpec = spring(
                                    dampingRatio = 0.74f,
                                    stiffness = 560f
                                )
                            ) + fadeIn(animationSpec = tween(180)),
                            exit = scaleOut(
                                targetScale = 0.96f,
                                transformOrigin = TransformOrigin.Center,
                                animationSpec = tween(140)
                            ) + slideOutVertically(
                                targetOffsetY = { it / 28 },
                                animationSpec = tween(140)
                            ) + fadeOut(animationSpec = tween(130))
                        )
                        .border(
                            width = 1.dp,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.22f),
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                    Color.White.copy(alpha = 0.06f)
                                )
                            ),
                            shape = RoundedCornerShape(28.dp)
                        )
                ) {
                    AnimatedContent(
                        targetState = vaultGateState,
                        contentKey = { gate -> gate::class },
                        transitionSpec = {
                            (fadeIn(tween(180)) + scaleIn(
                                initialScale = 0.96f,
                                animationSpec = spring(
                                    dampingRatio = 0.78f,
                                    stiffness = 520f
                                )
                            )).togetherWith(
                                fadeOut(tween(120)) + scaleOut(
                                    targetScale = 0.98f,
                                    animationSpec = tween(120)
                                )
                            )
                        },
                        label = "password_vault_gate_transition"
                    ) { gate ->
                        when (gate) {
                            is VaultGateState.Loading -> {
                                BackHandler { viewModel.setOverlay(ActiveOverlay.NONE) }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Transparent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                        Text("Opening local encrypted vault...", style = MaterialTheme.typography.bodyMedium)
                                        TextButton(onClick = { viewModel.setOverlay(ActiveOverlay.NONE) }) {
                                            Text("Back to Browser")
                                        }
                                    }
                                }
                            }

                            is VaultGateState.NeedsSetup -> VaultUnlockScreen(
                                isSetupMode = true,
                                vaultConfig = null,
                                isBusy = vaultBusy,
                                errorMessage = vaultError,
                                onCreateVault = { p1, p2 -> viewModel.setupNewVault(p1, p2) },
                                onUnlockVault = { _, _ -> },
                                onClearError = { viewModel.clearVaultError() },
                                onClose = { viewModel.setOverlay(ActiveOverlay.NONE) }
                            )

                            is VaultGateState.Locked -> {
                                var isBiometricPromptScanning by remember(vaultLockEventId) { mutableStateOf(false) }
                                VaultUnlockScreen(
                                    isSetupMode = false,
                                    vaultConfig = gate.config,
                                    isBusy = vaultBusy,
                                    errorMessage = vaultError,
                                    isBiometricEnabled = isVaultBiometricEnabled,
                                    isBiometricScanning = isBiometricPromptScanning,
                                    lockReason = vaultLockReason,
                                    lockEventId = vaultLockEventId,
                                    isAppInForeground = isAppInForeground,
                                    onTriggerBiometricUnlock = {
                                        val hostActivity = context.findFragmentActivity()
                                        if (hostActivity == null) {
                                            isBiometricPromptScanning = false
                                            viewModel.reportVaultBiometricError(
                                                "Biometric prompt unavailable in current window.",
                                                isUserCanceled = false
                                            )
                                        } else {
                                            isBiometricPromptScanning = true
                                            val isResumeAfterIdle = vaultLockReason == VaultLockReason.INACTIVITY ||
                                                vaultLockReason == VaultLockReason.BACKGROUND
                                            BiometricVaultManager.authenticate(
                                                activity = hostActivity,
                                                title = biometricPromptTitle,
                                                subtitle = if (isResumeAfterIdle) biometricResumeSubtitle else biometricPromptSubtitle,
                                                onSuccess = {
                                                    isBiometricPromptScanning = false
                                                    viewModel.unlockVaultWithBiometricsAfterAuth(gate.config)
                                                },
                                                onError = { msg, canceled ->
                                                    isBiometricPromptScanning = false
                                                    viewModel.reportVaultBiometricError(msg, canceled)
                                                }
                                            )
                                        }
                                    },
                                    onCreateVault = { _, _ -> },
                                    onUnlockVault = { passphrase, cfg -> viewModel.unlockExistingVault(passphrase, cfg) },
                                    onClearError = { viewModel.clearVaultError() },
                                    onClose = { viewModel.setOverlay(ActiveOverlay.NONE) }
                                )
                            }

                            is VaultGateState.Error -> {
                                BackHandler { viewModel.setOverlay(ActiveOverlay.NONE) }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Transparent)
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text("Vault Sync Issue", style = MaterialTheme.typography.headlineSmall)
                                        Text(gate.message, style = MaterialTheme.typography.bodyMedium)
                                        Button(onClick = { viewModel.setOverlay(ActiveOverlay.NONE) }) {
                                            Text("Return to Browser")
                                        }
                                    }
                                }
                            }

                            is VaultGateState.Unlocked -> PasswordVaultSheet(
                                credentials = vaultCredentials,
                                keyFingerprint = gate.keyFingerprint,
                                activePageUrl = activeTab.url,
                                biometricAvailability = biometricAvailability,
                                isBiometricEnabled = isVaultBiometricEnabled,
                                autoLockMinutes = vaultAutoLockMinutes,
                                autoLockRemainingSec = vaultAutoLockRemainingSec,
                                lockOnBackground = vaultLockOnBackground,
                                onSelectAutoLockMinutes = { viewModel.setVaultAutoLockMinutes(it) },
                                onToggleLockOnBackground = { viewModel.setVaultLockOnBackground(it) },
                                onVaultUserActivity = { viewModel.touchVaultActivity() },
                                onToggleBiometricUnlock = { shouldEnable ->
                                    viewModel.touchVaultActivity()
                                    if (!shouldEnable) {
                                        viewModel.disableVaultBiometricUnlock()
                                    } else {
                                        val hostActivity = context.findFragmentActivity()
                                        if (hostActivity == null) {
                                            viewModel.showTransientBanner("Biometric prompt unavailable in current window.")
                                        } else {
                                            BiometricVaultManager.authenticate(
                                                activity = hostActivity,
                                                title = biometricEnableTitle,
                                                subtitle = biometricEnableSubtitle,
                                                onSuccess = {
                                                    viewModel.enableVaultBiometricUnlockAfterAuth()
                                                },
                                                onError = { msg, canceled ->
                                                    if (!canceled && msg.isNotBlank()) {
                                                        viewModel.showTransientBanner(msg)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                },
                                onSaveCredential = { id, siteName, siteUrl, username, password, notes ->
                                    viewModel.saveVaultCredential(id, siteName, siteUrl, username, password, notes)
                                },
                                onDeleteCredential = { viewModel.deleteVaultCredential(it) },
                                onAutofillCredential = { cred ->
                                    viewModel.touchVaultActivity()
                                    webViewManager.autofillCredentials(activeTab.id, cred.username, cred.password)
                                    viewModel.setOverlay(ActiveOverlay.NONE)
                                    viewModel.showTransientBanner("Autofilled ${cred.siteName} into current page.")
                                },
                                onCopiedNotice = {
                                    viewModel.touchVaultActivity()
                                    viewModel.showTransientBanner(it)
                                },
                                onLockVault = { viewModel.lockVault() },
                                onDismiss = { viewModel.setOverlay(ActiveOverlay.NONE) }
                            )
                        }
                    }
                }
            }
        }

        // Draggable Floating Video Mini-Player (in-app PiP & OS PiP handoff)
        val activeFloatingPip = floatingPipRequest
        if (activeFloatingPip != null && activeOverlay != ActiveOverlay.VIDEO_PLAYER) {
            FloatingPipPlayerOverlay(
                request = activeFloatingPip,
                mediaCoordinator = viewModel.mediaCoordinator,
                isInSystemPipMode = isInPipMode,
                pipCommandFlow = pipCommandFlow,
                onPlaybackStateChanged = onUpdatePipPlaybackState,
                onExpandToFullPlayer = { posMs ->
                    viewModel.expandFloatingPipToFullPlayer(posMs)
                },
                onEnterSystemPip = onEnterPipMode,
                onClose = { viewModel.dismissFloatingPip() }
            )
        }

        // Long-press webpage image download dialog with Full-Size Format Picker
        val pendingImg = longPressedImage
        if (pendingImg != null) {
            AlertDialog(
                onDismissRequest = { longPressedImage = null },
                title = { Text("Download Full-Size Image") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Choose output format to save full resolution to Downloads/Velo:",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ImageDownloadFormat.entries.forEach { fmt ->
                                FilterChip(
                                    selected = longPressImageFormat == fmt,
                                    onClick = { longPressImageFormat = fmt },
                                    label = { Text(fmt.label) }
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val (imgUrl, referer) = pendingImg
                            val chosenFmt = longPressImageFormat
                            longPressedImage = null
                            runWithStoragePermission {
                                viewModel.downloadImageInFormat(
                                    imageUrl = imgUrl,
                                    title = "",
                                    format = chosenFmt,
                                    referer = referer
                                )
                            }
                        },
                        modifier = Modifier.testTag("confirm_download_image_button")
                    ) {
                        Text("Save (${longPressImageFormat.label})")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { longPressedImage = null }) {
                        Text("Cancel")
                    }
                }
            )
        }

        // --- NEW BROWSER EXTRAS DIALOGS (QR SHARE, PAGE CONTROLS, SCREENSHOT, SITE DATA CLEANER) ---
        if (showQrShareDialog) {
            QrCodeShareDialog(
                url = activeTab.url,
                pageTitle = activeTab.title,
                onSaveQrBitmap = { bmp, label ->
                    runWithStoragePermission { viewModel.saveQrCodeBitmap(bmp, label) }
                },
                onCopyUrl = { copyUrlToClipboard(it) },
                onDismiss = { showQrShareDialog = false }
            )
        }

        if (showPageControlsDialog) {
            PageControlsDialog(
                tab = activeTab,
                darkWebPagesEnabled = settings.darkWebPagesEnabled,
                onZoomChange = { pct ->
                    val clamped = viewModel.setTabZoom(activeTab.id, pct)
                    webViewManager.setTabZoom(activeTab.id, clamped)
                },
                onToggleMute = {
                    val muted = viewModel.toggleMuteTab(activeTab.id)
                    webViewManager.setTabMuted(activeTab.id, muted)
                },
                onToggleDarkWebPages = { enabled ->
                    viewModel.setDarkWebPagesEnabled(enabled)
                },
                onSelectUserAgent = { mode ->
                    viewModel.setTabUserAgent(activeTab.id, mode)
                    webViewManager.setTabUserAgent(activeTab.id, mode)
                },
                onSelectAutoRefresh = { sec ->
                    viewModel.setTabAutoRefresh(activeTab.id, sec) { targetTabId ->
                        webViewManager.reload(targetTabId)
                    }
                },
                onDismiss = { showPageControlsDialog = false }
            )
        }

        if (showScreenshotDialog) {
            ScreenshotChooserDialog(
                pageTitle = activeTab.title,
                onCaptureVisible = { useJpeg ->
                    webViewManager.captureWebViewScreenshot(activeTab.id, fullPage = false) { bmp ->
                        if (bmp != null) {
                            runWithStoragePermission {
                                viewModel.saveWebpageScreenshot(bmp, activeTab.title, fullPage = false, useJpeg = useJpeg)
                            }
                        } else {
                            viewModel.showTransientBanner("Could not capture webpage screenshot.")
                        }
                    }
                },
                onCaptureFullPage = { useJpeg ->
                    webViewManager.captureWebViewScreenshot(activeTab.id, fullPage = true) { bmp ->
                        if (bmp != null) {
                            runWithStoragePermission {
                                viewModel.saveWebpageScreenshot(bmp, activeTab.title, fullPage = true, useJpeg = useJpeg)
                            }
                        } else {
                            viewModel.showTransientBanner("Could not capture full-page screenshot.")
                        }
                    }
                },
                onDismiss = { showScreenshotDialog = false }
            )
        }

        if (showSiteDataCleanerDialog) {
            SiteDataCleanerDialog(
                currentHost = currentHost,
                hasActiveSite = activeTab.url.startsWith("http"),
                onClearCurrentSite = {
                    webViewManager.clearSiteData(activeTab.url, clearAll = false) { msg ->
                        viewModel.showTransientBanner(msg)
                    }
                },
                onClearAllData = {
                    webViewManager.clearSiteData(null, clearAll = true) { msg ->
                        viewModel.showTransientBanner(msg)
                    }
                },
                onDismiss = { showSiteDataCleanerDialog = false }
            )
        }
    }
}

@Composable
private fun BrowserTabPane(
    tab: BrowserTab,
    isSplitMode: Boolean,
    isFocusedPane: Boolean,
    paneLabel: String,
    isOnline: Boolean,
    isCloudSynced: Boolean,
    settings: com.example.browser.BrowserSettings,
    appearanceConfig: BrowserAppearanceConfig = BrowserAppearanceConfig(),
    shortcuts: List<com.example.browser.ShortcutItem>,
    savedOfflineCount: Int,
    vaultCount: Int,
    focusState: FocusSessionState,
    webViewManager: WebViewTabManager,
    onPaneFocus: () -> Unit,
    onFocusSearch: () -> Unit,
    onVoiceSearch: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onAddShortcut: (String, String, String) -> Unit,
    onDeleteShortcut: (String) -> Unit,
    onOpenVault: () -> Unit,
    onOpenOfflineReading: () -> Unit,
    onOpenNewPrivateTab: () -> Unit,
    onOpenPowerTools: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAppearanceStudio: () -> Unit = {},
    onOpenStorageHub: () -> Unit = {},
    onOpenFocusTimer: () -> Unit,
    onNavigateHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderMod = if (isSplitMode) {
        modifier.border(
            width = if (isFocusedPane) 2.dp else 1.dp,
            color = if (isFocusedPane) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        )
    } else {
        modifier
    }

    Column(modifier = borderMod) {
        if (isSplitMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (isFocusedPane) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.surface
                    )
                    .clickable(onClick = onPaneFocus)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "$paneLabel • ${tab.title}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isFocusedPane) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isFocusedPane) {
                    Text(
                        text = "ACTIVE",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val blockedHost = tab.focusBlockedHost
            when {
                blockedHost != null -> {
                    val mins = focusState.remainingSeconds / 60
                    val secs = focusState.remainingSeconds % 60
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = null,
                                tint = ShieldEmerald,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = "Focus Shield Active",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "$blockedHost is paused during your deep-work sprint (%02d:%02d left).".format(mins, secs),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = onNavigateHome, shape = RoundedCornerShape(12.dp)) {
                                    Text("Back to Work")
                                }
                                OutlinedButton(onClick = onOpenFocusTimer, shape = RoundedCornerShape(12.dp)) {
                                    Text("Focus Settings")
                                }
                            }
                        }
                    }
                }

                tab.url.isBlank() -> {
                    SpeedDialHomeView(
                        isPrivateMode = tab.isPrivate,
                        isOnline = isOnline,
                        isCloudSynced = isCloudSynced,
                        settings = settings,
                        appearanceConfig = appearanceConfig,
                        shortcuts = shortcuts,
                        savedOfflineCount = savedOfflineCount,
                        vaultCount = vaultCount,
                        onFocusSearch = onFocusSearch,
                        onVoiceSearch = onVoiceSearch,
                        onOpenUrl = onOpenUrl,
                        onAddShortcut = onAddShortcut,
                        onDeleteShortcut = onDeleteShortcut,
                        onOpenVault = onOpenVault,
                        onOpenOfflineReading = onOpenOfflineReading,
                        onOpenNewPrivateTab = onOpenNewPrivateTab,
                        onOpenPowerTools = onOpenPowerTools,
                        onOpenSettings = onOpenSettings,
                        onOpenAppearanceStudio = onOpenAppearanceStudio,
                        onOpenStorageHub = onOpenStorageHub
                    )
                }

                else -> {
                    AndroidView(
                        factory = { ctx ->
                            FrameLayout(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        },
                        update = { container ->
                            val targetWebView = webViewManager.getOrCreateWebView(tab)
                            if (container.childCount != 1 || container.getChildAt(0) !== targetWebView) {
                                container.removeAllViews()
                                (targetWebView.parent as? ViewGroup)?.removeView(targetWebView)
                                container.addView(targetWebView)
                            }
                        },
                        modifier = Modifier.fillMaxSize().testTag("active_webview_container_${tab.id}")
                    )
                }
            }
        }
    }
}

private fun formatDisplayUrl(url: String): String {
    if (url.isBlank()) return ""
    return url
        .removePrefix("https://")
        .removePrefix("http://")
        .removePrefix("www.")
        .trimEnd('/')
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
