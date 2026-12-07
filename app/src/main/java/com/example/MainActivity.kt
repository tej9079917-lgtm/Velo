package com.example

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.browser.ExternalOpenRequest
import com.example.browser.OfflinePageArchiver
import com.example.crypto.SecretMediaVaultManager
import com.example.data.local.LocalPreferencesStore
import com.example.data.local.VeloDatabase
import com.example.data.remote.VeloSyncRepository
import com.example.data.remote.authStateFlow
import com.example.data.remote.signOutGoogle
import com.example.media.PdfEngine
import com.example.media.SpeedTestEngine
import com.example.media.VideoDownloadEngine
import com.example.system.NetworkConnectivityObserver
import com.example.system.VeloNotificationManager
import com.example.ui.BrowserMainScreen
import com.example.ui.PipRemoteCommand
import com.example.ui.theme.VeloBrowserTheme
import com.example.viewmodel.BrowserViewModel
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flowOf

class MainActivity : ComponentActivity() {

    private var pendingExternalUrl by mutableStateOf<String?>(null)
    private var pendingExternalFile by mutableStateOf<ExternalOpenRequest?>(null)
    private var isInPipMode by mutableStateOf(false)

    private var shouldAutoEnterPip: Boolean = false
    private var isPipMediaPlaying: Boolean = false
    private var pipAspectWidth: Int = 16
    private var pipAspectHeight: Int = 9

    private val _pipCommandFlow = MutableSharedFlow<PipRemoteCommand>(extraBufferCapacity = 8)
    private val pipCommandFlow: SharedFlow<PipRemoteCommand> = _pipCommandFlow.asSharedFlow()

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_PLAY_PAUSE -> _pipCommandFlow.tryEmit(PipRemoteCommand.TOGGLE_PLAY_PAUSE)
                ACTION_PIP_REWIND -> _pipCommandFlow.tryEmit(PipRemoteCommand.REWIND_10)
                ACTION_PIP_FORWARD -> _pipCommandFlow.tryEmit(PipRemoteCommand.FORWARD_10)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        captureExternalIntent(intent)

        val filter = IntentFilter().apply {
            addAction(ACTION_PIP_PLAY_PAUSE)
            addAction(ACTION_PIP_REWIND)
            addAction(ACTION_PIP_FORWARD)
        }
        ContextCompat.registerReceiver(this, pipActionReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        setContent {
            VeloBrowserApp(
                pendingExternalUrl = pendingExternalUrl,
                pendingExternalFile = pendingExternalFile,
                isInPipMode = isInPipMode,
                pipCommandFlow = pipCommandFlow,
                onConsumeExternalUrl = { pendingExternalUrl = null },
                onConsumeExternalFile = { pendingExternalFile = null },
                onUpdatePipPlaybackState = { isPlaying, width, height ->
                    updatePipPlaybackState(isPlaying, width, height)
                },
                onEnterPipMode = { enterBrowserPipMode() }
            )
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(pipActionReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureExternalIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Auto-PiP on minimize fallback for Android 8.0–11 (API 26–30)
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S &&
            shouldAutoEnterPip && !isInPipMode
        ) {
            enterBrowserPipMode()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
    }

    private fun updatePipPlaybackState(isPlaying: Boolean, width: Int, height: Int) {
        isPipMediaPlaying = isPlaying
        shouldAutoEnterPip = isPlaying
        if (width > 0 && height > 0) {
            pipAspectWidth = width
            pipAspectHeight = height
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                setPictureInPictureParams(buildPipParams())
            } catch (_: Exception) {
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(): PictureInPictureParams {
        val rawRatio = pipAspectWidth.toFloat() / pipAspectHeight.toFloat().coerceAtLeast(1f)
        val safeRational = when {
            rawRatio < 0.42f -> Rational(1, 2)
            rawRatio > 2.35f -> Rational(21, 9)
            else -> Rational(pipAspectWidth.coerceAtLeast(1), pipAspectHeight.coerceAtLeast(1))
        }

        val rewindPending = PendingIntent.getBroadcast(
            this,
            501,
            Intent(ACTION_PIP_REWIND).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val playPausePending = PendingIntent.getBroadcast(
            this,
            502,
            Intent(ACTION_PIP_PLAY_PAUSE).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val forwardPending = PendingIntent.getBroadcast(
            this,
            503,
            Intent(ACTION_PIP_FORWARD).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val actions = listOf(
            RemoteAction(
                Icon.createWithResource(this, android.R.drawable.ic_media_rew),
                "Rewind 10s",
                "Rewind 10 seconds",
                rewindPending
            ),
            RemoteAction(
                Icon.createWithResource(
                    this,
                    if (isPipMediaPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                ),
                if (isPipMediaPlaying) "Pause" else "Play",
                if (isPipMediaPlaying) "Pause playback" else "Resume playback",
                playPausePending
            ),
            RemoteAction(
                Icon.createWithResource(this, android.R.drawable.ic_media_ff),
                "Forward 10s",
                "Forward 10 seconds",
                forwardPending
            )
        )

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(safeRational)
            .setActions(actions)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val sourceRect = Rect()
            window.decorView.getGlobalVisibleRect(sourceRect)
            builder
                .setSourceRectHint(sourceRect)
                .setAutoEnterEnabled(shouldAutoEnterPip)
                .setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun enterBrowserPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                enterPictureInPictureMode(buildPipParams())
            } catch (_: Exception) {
            }
        }
    }

    private fun captureExternalIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri ?: return
        val scheme = uri.scheme?.lowercase().orEmpty()
        val resolvedMime = resolveIntentMimeType(intent, uri)

        when (scheme) {
            "content", "file" -> {
                pendingExternalFile = ExternalOpenRequest(
                    uriString = uri.toString(),
                    mimeType = resolvedMime
                )
            }
            "http", "https" -> {
                val pathLower = uri.path?.lowercase().orEmpty()
                val inferredVideo = com.example.media.VideoFormatRegistry.inferVideoFormat(uri.toString(), resolvedMime.orEmpty())
                val isDirectMediaOrPdf = resolvedMime == "application/pdf" ||
                    inferredVideo != null ||
                    resolvedMime?.startsWith("video/") == true ||
                    resolvedMime?.startsWith("audio/") == true ||
                    resolvedMime?.startsWith("image/") == true ||
                    pathLower.endsWith(".pdf") ||
                    pathLower.endsWith(".mp3")
                if (isDirectMediaOrPdf) {
                    pendingExternalFile = ExternalOpenRequest(
                        uriString = uri.toString(),
                        mimeType = resolvedMime ?: inferredVideo?.second ?: when {
                            pathLower.endsWith(".pdf") -> "application/pdf"
                            pathLower.endsWith(".mp3") -> "audio/mpeg"
                            else -> null
                        }
                    )
                } else {
                    pendingExternalUrl = uri.toString()
                }
            }
        }
    }

    private fun resolveIntentMimeType(intent: Intent, uri: android.net.Uri): String? {
        intent.type?.takeIf { it.isNotBlank() && it != "*/*" }?.let { return it }
        try {
            contentResolver.getType(uri)?.takeIf { it.isNotBlank() && it != "*/*" }?.let { return it }
        } catch (_: Exception) {
        }
        val uriStr = uri.toString()
        com.example.media.VideoFormatRegistry.inferVideoFormat(uriStr)?.second?.let { return it }
        val ext = MimeTypeMap.getFileExtensionFromUrl(uriStr)?.lowercase().orEmpty()
        if (ext.isNotBlank()) {
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        }
        return null
    }

    companion object {
        private const val ACTION_PIP_PLAY_PAUSE = "com.example.velo.PIP_PLAY_PAUSE"
        private const val ACTION_PIP_REWIND = "com.example.velo.PIP_REWIND"
        private const val ACTION_PIP_FORWARD = "com.example.velo.PIP_FORWARD"
    }
}

@Composable
private fun VeloBrowserApp(
    pendingExternalUrl: String?,
    pendingExternalFile: ExternalOpenRequest?,
    isInPipMode: Boolean,
    pipCommandFlow: SharedFlow<PipRemoteCommand>,
    onConsumeExternalUrl: () -> Unit,
    onConsumeExternalFile: () -> Unit,
    onUpdatePipPlaybackState: (Boolean, Int, Int) -> Unit,
    onEnterPipMode: () -> Unit
) {
    val context = LocalContext.current
    val hasFirebase = remember(context) { FirebaseApp.getApps(context).isNotEmpty() }
    val authFlow = remember(hasFirebase) {
        if (hasFirebase) Firebase.auth.authStateFlow() else flowOf<FirebaseUser?>(null)
    }
    val initialUser = remember(hasFirebase) {
        if (hasFirebase) Firebase.auth.currentUser else null
    }
    val currentUser by authFlow.collectAsStateWithLifecycle(initialValue = initialUser)
    val user = currentUser
    val sessionKey = user?.uid ?: "local_guest"

    key(sessionKey) {
        BrowserWorkspaceRoot(
            sessionKey = sessionKey,
            currentUserId = user?.uid,
            userEmail = user?.email,
            isInPipMode = isInPipMode,
            pipCommandFlow = pipCommandFlow,
            pendingExternalUrl = pendingExternalUrl,
            pendingExternalFile = pendingExternalFile,
            onConsumeExternalUrl = onConsumeExternalUrl,
            onConsumeExternalFile = onConsumeExternalFile,
            onUpdatePipPlaybackState = onUpdatePipPlaybackState,
            onEnterPipMode = onEnterPipMode
        )
    }
}

@Composable
private fun BrowserWorkspaceRoot(
    sessionKey: String,
    currentUserId: String?,
    userEmail: String?,
    isInPipMode: Boolean,
    pipCommandFlow: SharedFlow<PipRemoteCommand>,
    pendingExternalUrl: String?,
    pendingExternalFile: ExternalOpenRequest?,
    onConsumeExternalUrl: () -> Unit,
    onConsumeExternalFile: () -> Unit,
    onUpdatePipPlaybackState: (Boolean, Int, Int) -> Unit,
    onEnterPipMode: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: BrowserViewModel = viewModel(
        key = sessionKey,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val syncRepository = if (currentUserId != null && FirebaseApp.getApps(app).isNotEmpty()) {
                    val databaseId = app.getString(R.string.firestore_database_id)
                    VeloSyncRepository(FirebaseFirestore.getInstance(databaseId))
                } else {
                    null
                }
                val localDb = VeloDatabase.getInstance(app)
                BrowserViewModel(
                    appContext = app.applicationContext,
                    syncRepository = syncRepository,
                    cachedPageDao = localDb.cachedPageDao(),
                    localShortcutDao = localDb.localShortcutDao(),
                    scratchpadClipDao = localDb.scratchpadClipDao(),
                    downloadedMediaDao = localDb.downloadedMediaDao(),
                    secretMediaDao = localDb.secretMediaDao(),
                    speedTestHistoryDao = localDb.speedTestHistoryDao(),
                    localPrefs = LocalPreferencesStore(app),
                    offlineArchiver = OfflinePageArchiver(),
                    notificationManager = VeloNotificationManager(app),
                    connectivityObserver = NetworkConnectivityObserver(app),
                    videoDownloadEngine = VideoDownloadEngine(app),
                    pdfEngine = PdfEngine(app),
                    speedTestEngine = SpeedTestEngine(app),
                    secretVaultManager = SecretMediaVaultManager(app),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()

    VeloBrowserTheme(
        themeMode = settings.themeMode,
        isPrivateMode = activeTab.isPrivate
    ) {
        BrowserMainScreen(
            viewModel = viewModel,
            userEmail = userEmail,
            isInPipMode = isInPipMode,
            pipCommandFlow = pipCommandFlow,
            initialExternalUrl = pendingExternalUrl,
            initialExternalFile = pendingExternalFile,
            onConsumeExternalUrl = onConsumeExternalUrl,
            onConsumeExternalFile = onConsumeExternalFile,
            onUpdatePipPlaybackState = onUpdatePipPlaybackState,
            onEnterPipMode = onEnterPipMode,
            onSignOut = { signOutGoogle(context, credentialManager, scope) }
        )
    }
}
