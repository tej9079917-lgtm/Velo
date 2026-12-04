package com.example.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.provider.OpenableColumns
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import com.example.browser.DownloadedMediaItem
import com.example.browser.MediaQueueItem
import com.example.browser.VideoPlayerRequest
import com.example.media.AudioDspState
import com.example.media.EqualizerPreset
import com.example.media.SubtitleCue
import com.example.media.SubtitleParser
import com.example.media.SubtitleStylePreset
import com.example.media.VeloAudioDspController
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ShieldEmerald
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private enum class VideoAspectMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    CROP("Crop"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3"),
    RATIO_21_9("21:9")
}

private enum class GestureAxis { NONE, BRIGHTNESS, VOLUME, SEEK }

/**
 * MX Player & VLC-grade Universal Video & Music Player for Android.
 * Supports Velo downloads, web streams, and local device files with swipe gestures (brightness,
 * volume up to 200%, scrub seek), double-tap ±10s, 0.25x-3x speed, aspect/crop/rotation,
 * screen lock, external .SRT/.VTT subtitles, 5-band Equalizer + Bass Boost + 200% Volume Boost,
 * Playlist Queue (shuffle/repeat), Background Audio mode, A-B Repeat loop, Sleep Timer,
 * Frame Snapshot PNG capture, and Floating/System Picture-in-Picture.
 */
@Composable
fun VideoPlayerSheet(
    request: VideoPlayerRequest?,
    downloadedMedia: List<DownloadedMediaItem>,
    isInSystemPipMode: Boolean,
    backgroundAudioActive: Boolean,
    pipCommandFlow: SharedFlow<PipRemoteCommand>,
    onPlaybackStateChanged: (isPlaying: Boolean, aspectWidth: Int, aspectHeight: Int) -> Unit,
    onSelectLocalUri: (Uri, isAudio: Boolean) -> Unit,
    onOpenStreamUrl: (String) -> Unit,
    onMinimizeToFloatingPip: (VideoPlayerRequest, currentPositionMs: Int) -> Unit,
    onEnterPipMode: () -> Unit,
    onSaveFrameSnapshot: (Bitmap, String) -> Unit,
    onToggleBackgroundAudio: (Boolean, String, String) -> Unit,
    onShowNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    // Build initial playlist queue from incoming request
    var queue by remember(request) {
        val initial = when {
            request == null -> emptyList()
            request.queue.isNotEmpty() -> request.queue
            request.primarySource.isNotBlank() -> listOf(
                MediaQueueItem(
                    title = request.title.ifBlank { "Velo Media" },
                    source = request.primarySource,
                    isLocalFile = request.isLocalFile,
                    isAudioOnly = request.isAudioOnly,
                    qualityVariants = request.qualityVariants,
                    deleteTempFileOnClose = request.deleteTempFileOnClose
                )
            )
            else -> emptyList()
        }
        mutableStateOf(initial)
    }
    var currentIndex by remember(request) {
        mutableIntStateOf((request?.initialQueueIndex ?: 0).coerceAtLeast(0))
    }
    val activeQueueItem = queue.getOrNull(currentIndex)
    var activeSourceOverride by remember(activeQueueItem?.id) { mutableStateOf<String?>(null) }
    val activeSource = activeSourceOverride ?: activeQueueItem?.source.orEmpty()
    val currentTitle = activeQueueItem?.title ?: request?.title.orEmpty().ifBlank { "Velo Media Player" }
    val isAudioOnly = activeQueueItem?.isAudioOnly ?: (request?.isAudioOnly == true)
    val currentVariants = activeQueueItem?.qualityVariants ?: request?.qualityVariants.orEmpty()

    var activeQualityLabel by remember(activeQueueItem?.id) {
        mutableStateOf(currentVariants.firstOrNull()?.first ?: "Auto")
    }
    var isPrepared by remember(activeSource) { mutableStateOf(false) }
    var isPlaying by remember(activeSource) { mutableStateOf(false) }
    var errorMessage by remember(activeSource) { mutableStateOf<String?>(null) }
    var durationMs by remember(activeSource) { mutableIntStateOf(0) }
    var positionMs by remember(activeSource) {
        mutableIntStateOf(if (currentIndex == (request?.initialQueueIndex ?: 0)) request?.initialPositionMs ?: 0 else 0)
    }
    var videoWidth by remember(activeSource) { mutableIntStateOf(16) }
    var videoHeight by remember(activeSource) { mutableIntStateOf(9) }

    // MX/VLC Controls State
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var aspectMode by remember { mutableStateOf(VideoAspectMode.FIT) }
    var zoomScale by remember { mutableFloatStateOf(1.0f) }
    var isMuted by remember { mutableStateOf(false) }
    var volumePercent by remember { mutableIntStateOf(100) } // 0..200% (100-200 uses LoudnessEnhancer)
    var brightnessLevel by remember { mutableFloatStateOf(0.75f) }
    var controlsLocked by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isLandscapeLocked by remember { mutableStateOf(false) }

    // Audio Tracks
    var audioTracks by remember(activeSource) { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var selectedAudioTrack by remember(activeSource) { mutableIntStateOf(-1) }

    // Equalizer & Boost DSP
    val dspController = remember { VeloAudioDspController() }
    var dspState by remember { mutableStateOf(AudioDspState()) }

    // Subtitles (.srt / .vtt)
    var subtitleFileName by remember { mutableStateOf<String?>(null) }
    var subtitleCues by remember { mutableStateOf<List<SubtitleCue>>(emptyList()) }
    var subtitlesEnabled by remember { mutableStateOf(true) }
    var subtitleFontSizeSp by remember { mutableFloatStateOf(18f) }
    var subtitleStyle by remember { mutableStateOf(SubtitleStylePreset.CLASSIC) }
    var subtitleOffsetMs by remember { mutableLongStateOf(0L) }

    // Playlist Shuffle / Repeat
    var shuffleEnabled by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableStateOf(RepeatQueueMode.OFF) }

    // A-B Repeat Loop
    var abPointAMs by remember(activeSource) { mutableStateOf<Int?>(null) }
    var abPointBMs by remember(activeSource) { mutableStateOf<Int?>(null) }

    // Sleep Timer
    var sleepTimerOption by remember { mutableStateOf(SleepTimerOption.OFF) }
    var sleepRemainingSeconds by remember { mutableIntStateOf(0) }

    // Gesture HUD overlay state
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var gestureHudTimestamp by remember { mutableLongStateOf(0L) }

    // Dialogs
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showAudioTrackDialog by remember { mutableStateOf(false) }
    var showOpenUrlDialog by remember { mutableStateOf(false) }
    var showEqDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showQueueDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }

    val mediaPlayerRef = remember { mutableStateOf<MediaPlayer?>(null) }
    val surfaceRef = remember { mutableStateOf<Surface?>(null) }
    val textureViewRef = remember { mutableStateOf<TextureView?>(null) }

    fun showHud(msg: String) {
        gestureHudText = msg
        gestureHudTimestamp = System.currentTimeMillis()
    }

    fun applyVolumeAndBoost(pct: Int) {
        val clamped = pct.coerceIn(0, 200)
        volumePercent = clamped
        isMuted = clamped <= 0
        val baseVol = (clamped.coerceAtMost(100) / 100f)
        try {
            mediaPlayerRef.value?.setVolume(baseVol, baseVol)
        } catch (_: Exception) {
        }
        val boostPct = clamped.coerceAtLeast(100)
        dspState = dspState.copy(volumeBoostPercent = boostPct)
        dspController.setVolumeBoostPercent(boostPct)
    }

    fun resolveUriLabel(uri: Uri, fallback: String): String {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) {
                    val name = c.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        } catch (_: Exception) {
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { fallback } ?: fallback
    }

    fun jumpToQueueIndex(idx: Int) {
        if (idx in queue.indices) {
            activeSourceOverride = null
            currentIndex = idx
        }
    }

    fun advanceTrack(manual: Boolean): Boolean {
        if (queue.isEmpty()) return false
        if (!manual && repeatMode == RepeatQueueMode.ONE) {
            try {
                mediaPlayerRef.value?.seekTo(0)
                mediaPlayerRef.value?.start()
                isPlaying = true
                return true
            } catch (_: Exception) {
            }
        }
        if (queue.size <= 1) {
            if (repeatMode == RepeatQueueMode.ALL || repeatMode == RepeatQueueMode.ONE) {
                try {
                    mediaPlayerRef.value?.seekTo(0)
                    mediaPlayerRef.value?.start()
                    isPlaying = true
                    return true
                } catch (_: Exception) {
                }
            }
            return false
        }
        val nextIdx = if (shuffleEnabled) {
            val candidates = queue.indices.filter { it != currentIndex }
            candidates[Random.nextInt(candidates.size)]
        } else if (currentIndex + 1 < queue.size) {
            currentIndex + 1
        } else if (repeatMode == RepeatQueueMode.ALL || manual) {
            0
        } else {
            -1
        }
        if (nextIdx >= 0) {
            jumpToQueueIndex(nextIdx)
            return true
        }
        return false
    }

    fun previousTrack() {
        if (positionMs > 4000) {
            positionMs = 0
            try { mediaPlayerRef.value?.seekTo(0) } catch (_: Exception) {}
            return
        }
        if (queue.size > 1) {
            val prevIdx = if (currentIndex > 0) currentIndex - 1 else queue.lastIndex
            jumpToQueueIndex(prevIdx)
        }
    }

    // Zero-permission Pickers (single & multi-select videos, audio, subtitles)
    val multiVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(25)
    ) { uris ->
        if (uris.isNotEmpty()) {
            val added = uris.map { uri ->
                MediaQueueItem(
                    title = resolveUriLabel(uri, "Local Video"),
                    source = uri.toString(),
                    isLocalFile = true,
                    isAudioOnly = false
                )
            }
            if (queue.isEmpty()) {
                queue = added
                currentIndex = 0
            } else {
                queue = queue + added
                onShowNotice("Added ${added.size} video(s) to playlist queue.")
            }
        }
    }

    val multiAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val added = uris.map { uri ->
                MediaQueueItem(
                    title = resolveUriLabel(uri, "Audio Track"),
                    source = uri.toString(),
                    isLocalFile = true,
                    isAudioOnly = true
                )
            }
            if (queue.isEmpty()) {
                queue = added
                currentIndex = 0
            } else {
                queue = queue + added
                onShowNotice("Added ${added.size} audio track(s) to playlist queue.")
            }
        }
    }

    val subtitlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                SubtitleParser.loadFromUri(context, uri)
                    .onSuccess { (name, cues) ->
                        subtitleFileName = name
                        subtitleCues = cues
                        subtitlesEnabled = true
                        onShowNotice("Loaded $name (${cues.size} captions).")
                    }
                    .onFailure { err ->
                        onShowNotice(err.localizedMessage ?: "Unable to parse subtitle file.")
                    }
            }
        }
    }

    // Back handler: unlock first if locked, otherwise dismiss
    BackHandler {
        if (controlsLocked) {
            showHud("Screen locked — tap unlock icon")
        } else {
            onDismiss()
        }
    }

    // Report playback state to Activity for dynamic PiP params & auto-PiP
    LaunchedEffect(isPlaying, videoWidth, videoHeight, isAudioOnly) {
        onPlaybackStateChanged(isPlaying && !isAudioOnly, videoWidth, videoHeight)
    }

    // Auto-clear gesture HUD after 1.3s
    LaunchedEffect(gestureHudTimestamp) {
        if (gestureHudText != null) {
            delay(1300L)
            gestureHudText = null
        }
    }

    // Sleep Timer countdown
    LaunchedEffect(sleepTimerOption, isPlaying) {
        if (sleepTimerOption.minutes > 0) {
            if (sleepRemainingSeconds <= 0) {
                sleepRemainingSeconds = sleepTimerOption.minutes * 60
            }
            while (sleepRemainingSeconds > 0 && sleepTimerOption.minutes > 0) {
                delay(1000L)
                sleepRemainingSeconds -= 1
            }
            if (sleepRemainingSeconds <= 0 && sleepTimerOption.minutes > 0) {
                try { mediaPlayerRef.value?.pause() } catch (_: Exception) {}
                isPlaying = false
                sleepTimerOption = SleepTimerOption.OFF
                onShowNotice("Sleep timer finished — playback paused.")
            }
        }
    }

    // Listen to Android system PiP RemoteAction controls
    LaunchedEffect(pipCommandFlow) {
        pipCommandFlow.collect { cmd ->
            val mp = mediaPlayerRef.value ?: return@collect
            try {
                when (cmd) {
                    PipRemoteCommand.TOGGLE_PLAY_PAUSE -> {
                        if (mp.isPlaying) {
                            mp.pause()
                            isPlaying = false
                        } else {
                            mp.start()
                            isPlaying = true
                        }
                    }
                    PipRemoteCommand.REWIND_10 -> {
                        val target = (mp.currentPosition - 10_000).coerceAtLeast(0)
                        mp.seekTo(target)
                        positionMs = target
                    }
                    PipRemoteCommand.FORWARD_10 -> {
                        val max = mp.duration.coerceAtLeast(0)
                        val target = (mp.currentPosition + 10_000).coerceAtMost(max)
                        mp.seekTo(target)
                        positionMs = target
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    // Restore brightness, orientation, and DSP resources cleanly on exit
    DisposableEffect(activity) {
        val originalBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
        val originalOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDispose {
            onPlaybackStateChanged(false, 16, 9)
            dspController.release()
            activity?.window?.let { win ->
                val lp = win.attributes
                lp.screenBrightness = originalBrightness
                win.attributes = lp
            }
            try {
                activity?.requestedOrientation = originalOrientation
            } catch (_: Exception) {
            }
        }
    }

    // Configure MediaPlayer whenever activeSource changes
    DisposableEffect(activeSource) {
        val src = activeSource.trim()
        if (src.isEmpty()) {
            onDispose { }
        } else {
            val mp = MediaPlayer()
            mediaPlayerRef.value = mp
            errorMessage = null
            isPrepared = false
            isPlaying = false

            try {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(
                            if (isAudioOnly) AudioAttributes.CONTENT_TYPE_MUSIC else AudioAttributes.CONTENT_TYPE_MOVIE
                        )
                        .build()
                )
                if (src.startsWith("content://") || src.startsWith("file://")) {
                    mp.setDataSource(context, src.toUri())
                } else {
                    mp.setDataSource(src)
                }
                surfaceRef.value?.let { surf ->
                    if (surf.isValid && !isAudioOnly) {
                        mp.setSurface(surf)
                    }
                }
                mp.setOnPreparedListener { player ->
                    isPrepared = true
                    durationMs = player.duration.coerceAtLeast(0)
                    if (player.videoWidth > 0 && player.videoHeight > 0) {
                        videoWidth = player.videoWidth
                        videoHeight = player.videoHeight
                    }
                    val baseVol = if (isMuted) 0f else (volumePercent.coerceAtMost(100) / 100f)
                    player.setVolume(baseVol, baseVol)
                    val labels = dspController.attach(player.audioSessionId, dspState)
                    dspState = dspState.copy(bandLabels = labels)
                    try {
                        player.playbackParams = PlaybackParams().setSpeed(playbackSpeed)
                    } catch (_: Exception) {
                    }
                    if (positionMs > 0 && positionMs < durationMs) {
                        try {
                            player.seekTo(positionMs)
                        } catch (_: Exception) {
                        }
                    }
                    // Discover embedded audio tracks
                    try {
                        val tracks = player.trackInfo.mapIndexedNotNull { idx, info ->
                            if (info.trackType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) {
                                val lang = info.language.orEmpty().ifBlank { "Track ${idx + 1}" }
                                idx to "Audio (${lang.uppercase()})"
                            } else null
                        }
                        audioTracks = tracks
                        selectedAudioTrack = tracks.firstOrNull()?.first ?: -1
                    } catch (_: Exception) {
                        audioTracks = emptyList()
                    }
                    player.start()
                    isPlaying = true
                    if (backgroundAudioActive) {
                        onToggleBackgroundAudio(true, currentTitle, if (isAudioOnly) "Velo Music Player" else "Velo Background Audio")
                    }
                }
                mp.setOnVideoSizeChangedListener { _, w, h ->
                    if (w > 0 && h > 0) {
                        videoWidth = w
                        videoHeight = h
                    }
                }
                mp.setOnCompletionListener {
                    if (sleepTimerOption == SleepTimerOption.END_OF_TRACK) {
                        isPlaying = false
                        sleepTimerOption = SleepTimerOption.OFF
                        onShowNotice("Sleep timer: paused at end of track.")
                    } else if (!advanceTrack(manual = false)) {
                        isPlaying = false
                    }
                }
                mp.setOnErrorListener { _, what, extra ->
                    errorMessage = "Playback error (code $what/$extra). Format or stream may be restricted."
                    isPrepared = false
                    isPlaying = false
                    true
                }
                mp.prepareAsync()
            } catch (e: Exception) {
                errorMessage = e.localizedMessage ?: "Unable to initialize media source."
            }

            onDispose {
                try {
                    if (mp.isPlaying) mp.stop()
                    mp.reset()
                    mp.release()
                } catch (_: Exception) {
                }
                if (mediaPlayerRef.value === mp) {
                    mediaPlayerRef.value = null
                }
            }
        }
    }

    // Live position ticker + A-B Repeat loop enforcement (200ms resolution for crisp subtitles & A-B)
    LaunchedEffect(isPrepared, isPlaying, abPointAMs, abPointBMs) {
        while (isPrepared && isPlaying) {
            val mp = mediaPlayerRef.value
            if (mp != null) {
                try {
                    val pos = mp.currentPosition.coerceAtLeast(0)
                    positionMs = pos
                    val a = abPointAMs
                    val b = abPointBMs
                    if (a != null && b != null && b > a + 500 && pos >= b) {
                        mp.seekTo(a)
                        positionMs = a
                    }
                } catch (_: Exception) {
                }
            }
            delay(200L)
        }
    }

    val activeSubtitleText = remember(subtitleCues, subtitlesEnabled, positionMs, subtitleOffsetMs) {
        if (subtitlesEnabled && subtitleCues.isNotEmpty()) {
            SubtitleParser.activeCueAt(subtitleCues, positionMs.toLong(), subtitleOffsetMs)
        } else {
            null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .let { mod ->
                if (isInSystemPipMode) mod else mod.windowInsetsPadding(WindowInsets.statusBars).navigationBarsPadding()
            }
    ) {
        // --- INTERACTIVE VIDEO / AUDIO STAGE WITH MX/VLC SWIPE & DOUBLE-TAP GESTURES ---
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(controlsLocked, isInSystemPipMode, durationMs) {
                    if (isInSystemPipMode) return@pointerInput
                    detectTapGestures(
                        onTap = {
                            if (!controlsLocked) {
                                controlsVisible = !controlsVisible
                            } else {
                                showHud("Controls locked")
                            }
                        },
                        onDoubleTap = { offset ->
                            if (controlsLocked || activeSource.isBlank()) return@detectTapGestures
                            val isRightHalf = offset.x >= size.width / 2f
                            val delta = if (isRightHalf) 10_000 else -10_000
                            val target = (positionMs + delta).coerceIn(0, durationMs.coerceAtLeast(0))
                            positionMs = target
                            try { mediaPlayerRef.value?.seekTo(target) } catch (_: Exception) {}
                            showHud(if (isRightHalf) "+10s  (${formatMillis(target)})" else "-10s  (${formatMillis(target)})")
                        }
                    )
                }
                .pointerInput(controlsLocked, isInSystemPipMode, activeSource, durationMs) {
                    if (isInSystemPipMode || activeSource.isBlank()) return@pointerInput
                    var axis = GestureAxis.NONE
                    var isLeftHalf = true
                    var startBrightness = brightnessLevel
                    var startVolPct = volumePercent
                    var startSeekMs = positionMs
                    var totalDragX = 0f
                    var totalDragY = 0f

                    detectDragGestures(
                        onDragStart = { startOffset ->
                            if (controlsLocked) return@detectDragGestures
                            axis = GestureAxis.NONE
                            isLeftHalf = startOffset.x < size.width / 2f
                            startBrightness = brightnessLevel
                            startVolPct = volumePercent
                            startSeekMs = positionMs
                            totalDragX = 0f
                            totalDragY = 0f
                        },
                        onDrag = { change, dragAmount ->
                            if (controlsLocked) return@detectDragGestures
                            change.consume()
                            totalDragX += dragAmount.x
                            totalDragY += dragAmount.y
                            if (axis == GestureAxis.NONE && (abs(totalDragX) > 18f || abs(totalDragY) > 18f)) {
                                axis = if (abs(totalDragX) > abs(totalDragY)) {
                                    GestureAxis.SEEK
                                } else if (isLeftHalf) {
                                    GestureAxis.BRIGHTNESS
                                } else {
                                    GestureAxis.VOLUME
                                }
                            }
                            when (axis) {
                                GestureAxis.BRIGHTNESS -> {
                                    val delta = -totalDragY / (size.height.coerceAtLeast(400) * 0.65f)
                                    val next = (startBrightness + delta).coerceIn(0.05f, 1.0f)
                                    brightnessLevel = next
                                    activity?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = next
                                        win.attributes = lp
                                    }
                                    showHud("Brightness ${(next * 100).roundToInt()}%")
                                }
                                GestureAxis.VOLUME -> {
                                    val deltaPct = (-totalDragY / (size.height.coerceAtLeast(400) * 0.65f) * 200f).roundToInt()
                                    val nextVol = (startVolPct + deltaPct).coerceIn(0, 200)
                                    applyVolumeAndBoost(nextVol)
                                    val boostTag = if (nextVol > 100) " (Boost)" else ""
                                    showHud("Volume $nextVol%$boostTag")
                                }
                                GestureAxis.SEEK -> {
                                    if (durationMs > 0) {
                                        val deltaMs = (totalDragX / size.width.coerceAtLeast(400) * 90_000f).roundToInt()
                                        val target = (startSeekMs + deltaMs).coerceIn(0, durationMs)
                                        positionMs = target
                                        try { mediaPlayerRef.value?.seekTo(target) } catch (_: Exception) {}
                                        val sign = if (deltaMs >= 0) "+" else "-"
                                        showHud("${formatMillis(target)}  ($sign${abs(deltaMs) / 1000}s)")
                                    }
                                }
                                GestureAxis.NONE -> Unit
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            if (activeSource.isBlank()) {
                // Empty Hub: Pick Local Video, Music, Downloaded Files, or Network Stream
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(64.dp)
                    )
                    Text(
                        text = "Velo Pro Media Player",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "MX Player & VLC experience: swipe gestures, .SRT/.VTT captions, 5-band EQ + 200% boost, playlists & floating PiP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                multiVideoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            modifier = Modifier.testTag("player_pick_video_button")
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Local Videos")
                        }
                        Button(
                            onClick = { multiAudioPicker.launch(arrayOf("audio/*")) },
                            modifier = Modifier.testTag("player_pick_audio_button")
                        ) {
                            Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Local Music")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(onClick = { showQueueDialog = true }) {
                            Text("Open Velo Downloads", color = ShieldEmerald)
                        }
                        TextButton(onClick = { showOpenUrlDialog = true }) {
                            Text("Network Stream URL", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            } else if (isAudioOnly) {
                // Hi-Fi Music Stage with Animated Spectrum Visualizer
                MusicVisualizerStage(
                    title = currentTitle,
                    playbackSpeed = playbackSpeed,
                    isPlaying = isPlaying,
                    eqLabel = if (dspState.eqEnabled) dspState.preset.label else "Flat",
                    volumeBoostPercent = dspState.volumeBoostPercent,
                    queueInfo = if (queue.size > 1) "Track ${currentIndex + 1} of ${queue.size}" else null
                )
            } else {
                val baseModifier = when (aspectMode) {
                    VideoAspectMode.FILL -> Modifier.fillMaxSize()
                    VideoAspectMode.CROP -> Modifier.fillMaxSize()
                    VideoAspectMode.RATIO_16_9 -> Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    VideoAspectMode.RATIO_4_3 -> Modifier.fillMaxWidth().aspectRatio(4f / 3f)
                    VideoAspectMode.RATIO_21_9 -> Modifier.fillMaxWidth().aspectRatio(21f / 9f)
                    VideoAspectMode.FIT -> {
                        val ratio = (videoWidth.toFloat() / videoHeight.toFloat().coerceAtLeast(1f))
                            .coerceIn(0.4f, 2.6f)
                        Modifier.fillMaxWidth().aspectRatio(ratio)
                    }
                }
                val effectiveScale = if (aspectMode == VideoAspectMode.CROP) zoomScale.coerceAtLeast(1.18f) else zoomScale
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            textureViewRef.value = this
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                    val surf = Surface(st)
                                    surfaceRef.value = surf
                                    try {
                                        mediaPlayerRef.value?.setSurface(surf)
                                    } catch (_: Exception) {
                                    }
                                }
                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    try {
                                        mediaPlayerRef.value?.setSurface(null)
                                    } catch (_: Exception) {
                                    }
                                    surfaceRef.value?.release()
                                    surfaceRef.value = null
                                    return true
                                }
                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                            }
                        }
                    },
                    modifier = baseModifier.graphicsLayer(
                        scaleX = effectiveScale,
                        scaleY = effectiveScale
                    )
                )
            }

            // Buffering Spinner
            if (activeSource.isNotBlank() && !isPrepared && errorMessage == null) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }

            // Error Notice
            if (errorMessage != null && !isInSystemPipMode) {
                Surface(
                    color = Color.Black.copy(alpha = 0.82f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        TextButton(onClick = { showOpenUrlDialog = true }) {
                            Text("Try Another Stream URL")
                        }
                    }
                }
            }

            // Live Subtitle Caption Overlay
            if (!activeSubtitleText.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(
                            start = 18.dp,
                            end = 18.dp,
                            bottom = if (!isInSystemPipMode && controlsVisible && !controlsLocked) 210.dp else 28.dp
                        )
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = subtitleStyle.backgroundAlpha),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = activeSubtitleText,
                            color = Color(subtitleStyle.textColorHex),
                            fontSize = if (isInSystemPipMode) 11.sp else subtitleFontSizeSp.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            // Gesture Feedback HUD Pill (Brightness / Volume 200% / Scrub Seek)
            if (gestureHudText != null && !isInSystemPipMode) {
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Text(
                        text = gestureHudText.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                    )
                }
            }
        }

        // --- LOCKED OVERLAY BUTTON ---
        if (controlsLocked && !isInSystemPipMode) {
            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(16.dp)
            ) {
                IconButton(
                    onClick = {
                        controlsLocked = false
                        controlsVisible = true
                    },
                    modifier = Modifier.size(48.dp).testTag("unlock_player_controls_button")
                ) {
                    Icon(Icons.Default.LockOpen, contentDescription = "Unlock player controls", tint = Color.White)
                }
            }
        }

        // --- TOP CONTROL BAR ---
        if (!isInSystemPipMode && !controlsLocked && (controlsVisible || activeSource.isBlank())) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.68f))
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp).testTag("close_video_player_button")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close player", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaLine = buildString {
                        if (isPrepared && !isAudioOnly && videoHeight > 16) append("${videoWidth}×${videoHeight} • ")
                        append("${"%.2f".format(playbackSpeed).trimEnd('0').trimEnd('.')}x")
                        if (volumePercent > 100) append(" • Boost ${volumePercent}%")
                        if (sleepTimerOption != SleepTimerOption.OFF) {
                            if (sleepTimerOption == SleepTimerOption.END_OF_TRACK) append(" • Sleep: End")
                            else append(" • Sleep %02d:%02d".format(sleepRemainingSeconds / 60, sleepRemainingSeconds % 60))
                        }
                    }
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = ShieldEmerald,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Frame Snapshot PNG (video only)
                if (!isAudioOnly && activeSource.isNotBlank() && isPrepared) {
                    IconButton(
                        onClick = {
                            val bmp = textureViewRef.value?.bitmap
                            if (bmp != null) {
                                onSaveFrameSnapshot(bmp, currentTitle)
                                showHud("Frame snapshot saved!")
                            } else {
                                onShowNotice("Unable to capture video frame right now.")
                            }
                        },
                        modifier = Modifier.size(44.dp).testTag("player_snapshot_button")
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = "Capture video frame snapshot", tint = Color.White)
                    }
                }

                // Minimize into In-App Floating PiP Player
                if (!isAudioOnly && activeSource.isNotBlank()) {
                    IconButton(
                        onClick = {
                            val req = VideoPlayerRequest(
                                title = currentTitle,
                                primarySource = activeSource,
                                isLocalFile = activeQueueItem?.isLocalFile ?: (request?.isLocalFile == true),
                                isAudioOnly = false,
                                qualityVariants = currentVariants,
                                queue = queue,
                                initialQueueIndex = currentIndex,
                                initialPositionMs = positionMs,
                                startAsFloatingMini = true
                            )
                            onMinimizeToFloatingPip(req, positionMs)
                        },
                        modifier = Modifier.size(44.dp).testTag("player_floating_pip_button")
                    ) {
                        Icon(Icons.Default.PictureInPicture, contentDescription = "Minimize to floating video window", tint = Color.White)
                    }
                }

                // Enter Android OS Picture-in-Picture
                if (!isAudioOnly && activeSource.isNotBlank()) {
                    IconButton(
                        onClick = onEnterPipMode,
                        modifier = Modifier.size(44.dp).testTag("player_pip_button")
                    ) {
                        Icon(Icons.Default.PictureInPictureAlt, contentDescription = "Enter system PiP", tint = Color.White)
                    }
                }
            }
        }

        // --- BOTTOM PRO CONTROL DOCK ---
        if (!isInSystemPipMode && !controlsLocked && controlsVisible && activeSource.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Active A-B Loop indicator strip
                if (abPointAMs != null || abPointBMs != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val aTxt = abPointAMs?.let { formatMillis(it) } ?: "--:--"
                        val bTxt = abPointBMs?.let { formatMillis(it) } ?: "--:--"
                        Text(
                            text = "A-B Loop Active:  A = $aTxt  →  B = $bTxt",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = ShieldEmerald
                        )
                        TextButton(
                            onClick = {
                                abPointAMs = null
                                abPointBMs = null
                            }
                        ) {
                            Text("Clear A-B", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                // Scrubber Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = formatMillis(positionMs),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = Color.White
                    )
                    Slider(
                        value = if (durationMs > 0) positionMs.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f,
                        onValueChange = { target ->
                            positionMs = target.toInt()
                            try { mediaPlayerRef.value?.seekTo(target.toInt()) } catch (_: Exception) {}
                        },
                        valueRange = 0f..(durationMs.coerceAtLeast(1).toFloat()),
                        modifier = Modifier.weight(1f).testTag("player_scrubber_slider")
                    )
                    Text(
                        text = formatMillis(durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = Color.White
                    )
                }

                // Transport Controls Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { controlsLocked = true },
                        modifier = Modifier.size(48.dp).testTag("lock_player_controls_button")
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = "Lock controls", tint = Color.White)
                    }
                    IconButton(
                        onClick = { previousTrack() },
                        modifier = Modifier.size(48.dp).testTag("player_prev_button")
                    ) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Previous track", tint = Color.White)
                    }
                    IconButton(
                        onClick = {
                            val target = (positionMs - 10_000).coerceAtLeast(0)
                            positionMs = target
                            try { mediaPlayerRef.value?.seekTo(target) } catch (_: Exception) {}
                        },
                        modifier = Modifier.size(48.dp).testTag("player_rewind_button")
                    ) {
                        Icon(Icons.Default.Replay10, contentDescription = "Rewind 10 seconds", tint = Color.White)
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier.size(54.dp)
                    ) {
                        IconButton(
                            onClick = {
                                val mp = mediaPlayerRef.value ?: return@IconButton
                                try {
                                    if (isPlaying) {
                                        mp.pause()
                                        isPlaying = false
                                    } else {
                                        mp.start()
                                        isPlaying = true
                                    }
                                } catch (_: Exception) {
                                }
                            },
                            modifier = Modifier.fillMaxSize().testTag("player_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            val target = (positionMs + 10_000).coerceAtMost(durationMs.coerceAtLeast(0))
                            positionMs = target
                            try { mediaPlayerRef.value?.seekTo(target) } catch (_: Exception) {}
                        },
                        modifier = Modifier.size(48.dp).testTag("player_forward_button")
                    ) {
                        Icon(Icons.Default.Forward10, contentDescription = "Forward 10 seconds", tint = Color.White)
                    }
                    IconButton(
                        onClick = { advanceTrack(manual = true) },
                        modifier = Modifier.size(48.dp).testTag("player_next_button")
                    ) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Next track", tint = Color.White)
                    }
                    IconButton(
                        onClick = {
                            if (isMuted) {
                                applyVolumeAndBoost(if (volumePercent <= 0) 100 else volumePercent)
                            } else {
                                isMuted = true
                                try { mediaPlayerRef.value?.setVolume(0f, 0f) } catch (_: Exception) {}
                            }
                        },
                        modifier = Modifier.size(48.dp).testTag("player_mute_button")
                    ) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = if (isMuted) "Unmute" else "Mute",
                            tint = Color.White
                        )
                    }
                }

                // MX / VLC Pro Feature Chips Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = playbackSpeed != 1.0f,
                        onClick = { showSpeedDialog = true },
                        label = { Text("${"%.2f".format(playbackSpeed).trimEnd('0').trimEnd('.')}x", color = Color.White) },
                        leadingIcon = { Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) },
                        modifier = Modifier.testTag("player_speed_chip")
                    )
                    if (!isAudioOnly) {
                        FilterChip(
                            selected = aspectMode != VideoAspectMode.FIT,
                            onClick = {
                                val entries = VideoAspectMode.entries
                                aspectMode = entries[(aspectMode.ordinal + 1) % entries.size]
                                showHud("Aspect: ${aspectMode.label}")
                            },
                            label = { Text(aspectMode.label, color = Color.White) },
                            leadingIcon = { Icon(Icons.Default.AspectRatio, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) },
                            modifier = Modifier.testTag("player_aspect_chip")
                        )
                        FilterChip(
                            selected = isLandscapeLocked,
                            onClick = {
                                isLandscapeLocked = !isLandscapeLocked
                                try {
                                    activity?.requestedOrientation = if (isLandscapeLocked) {
                                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    } else {
                                        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                    }
                                } catch (_: Exception) {
                                }
                            },
                            label = { Text(if (isLandscapeLocked) "Landscape" else "Rotate", color = Color.White) },
                            leadingIcon = { Icon(Icons.Default.ScreenRotation, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) }
                        )
                    }
                    FilterChip(
                        selected = subtitleCues.isNotEmpty() && subtitlesEnabled,
                        onClick = { showSubtitleDialog = true },
                        label = { Text("Subtitles", color = Color.White) },
                        leadingIcon = { Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) },
                        modifier = Modifier.testTag("player_subtitles_chip")
                    )
                    FilterChip(
                        selected = dspState.eqEnabled || dspState.bassBoostPercent > 0 || dspState.volumeBoostPercent > 100,
                        onClick = { showEqDialog = true },
                        label = {
                            Text(
                                if (dspState.volumeBoostPercent > 100) "EQ • ${dspState.volumeBoostPercent}%" else "EQ & Boost",
                                color = Color.White
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.Equalizer, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) },
                        modifier = Modifier.testTag("player_eq_chip")
                    )
                    FilterChip(
                        selected = queue.size > 1,
                        onClick = { showQueueDialog = true },
                        label = { Text("Queue (${queue.size})", color = Color.White) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) },
                        modifier = Modifier.testTag("player_queue_chip")
                    )
                    FilterChip(
                        selected = backgroundAudioActive,
                        onClick = {
                            val next = !backgroundAudioActive
                            onToggleBackgroundAudio(next, currentTitle, if (isAudioOnly) "Velo Music Player" else "Velo Background Audio")
                            showHud(if (next) "Background Audio ON" else "Background Audio OFF")
                        },
                        label = { Text("Bg Audio", color = Color.White) },
                        leadingIcon = { Icon(Icons.Default.Headphones, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) },
                        modifier = Modifier.testTag("player_bg_audio_chip")
                    )
                    FilterChip(
                        selected = abPointAMs != null,
                        onClick = {
                            when {
                                abPointAMs == null -> {
                                    abPointAMs = positionMs
                                    showHud("Loop Point A set at ${formatMillis(positionMs)}")
                                }
                                abPointBMs == null -> {
                                    if (positionMs > (abPointAMs ?: 0) + 500) {
                                        abPointBMs = positionMs
                                        showHud("A-B Loop: ${formatMillis(abPointAMs!!)} → ${formatMillis(positionMs)}")
                                    } else {
                                        abPointAMs = positionMs
                                        showHud("Updated Point A to ${formatMillis(positionMs)}")
                                    }
                                }
                                else -> {
                                    abPointAMs = null
                                    abPointBMs = null
                                    showHud("A-B Loop cleared")
                                }
                            }
                        },
                        label = {
                            Text(
                                when {
                                    abPointAMs == null -> "A-B Loop"
                                    abPointBMs == null -> "Set B"
                                    else -> "A-B ON"
                                },
                                color = Color.White
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.Repeat, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) },
                        modifier = Modifier.testTag("player_ab_loop_chip")
                    )
                    FilterChip(
                        selected = sleepTimerOption != SleepTimerOption.OFF,
                        onClick = { showSleepDialog = true },
                        label = { Text(if (sleepTimerOption == SleepTimerOption.OFF) "Sleep" else sleepTimerOption.label, color = Color.White) },
                        leadingIcon = { Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) },
                        modifier = Modifier.testTag("player_sleep_chip")
                    )
                    if (currentVariants.isNotEmpty()) {
                        FilterChip(
                            selected = false,
                            onClick = { showQualityDialog = true },
                            label = { Text(activeQualityLabel, color = Color.White) },
                            leadingIcon = { Icon(Icons.Default.HighQuality, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) }
                        )
                    }
                    if (audioTracks.size > 1) {
                        FilterChip(
                            selected = false,
                            onClick = { showAudioTrackDialog = true },
                            label = { Text("Audio Track", color = Color.White) },
                            leadingIcon = { Icon(Icons.Default.Audiotrack, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) }
                        )
                    }
                }
            }
        }
    }

    // --- MODULAR PRO DIALOGS ---

    if (showSpeedDialog) {
        SpeedControlDialog(
            currentSpeed = playbackSpeed,
            onSpeedSelected = { spd ->
                playbackSpeed = spd
                try {
                    mediaPlayerRef.value?.playbackParams = PlaybackParams().setSpeed(spd)
                } catch (_: Exception) {
                }
            },
            onDismiss = { showSpeedDialog = false }
        )
    }

    if (showEqDialog) {
        EqualizerAndBoostDialog(
            dspState = dspState,
            onToggleEq = { enabled ->
                dspState = dspState.copy(eqEnabled = enabled)
                dspController.setEqEnabled(enabled)
            },
            onSelectPreset = { preset ->
                val updated = dspState.copy(
                    eqEnabled = true,
                    preset = preset,
                    bandLevelsNormalized = preset.normalizedBands
                )
                dspState = updated
                dspController.applyFullState(updated)
            },
            onBandChanged = { idx, norm ->
                val mutable = dspState.bandLevelsNormalized.toMutableList()
                while (mutable.size <= idx) mutable.add(0f)
                mutable[idx] = norm
                dspState = dspState.copy(eqEnabled = true, bandLevelsNormalized = mutable)
                dspController.setEqEnabled(true)
                dspController.setBandNormalized(idx, norm)
            },
            onBassBoostChanged = { pct ->
                dspState = dspState.copy(bassBoostPercent = pct)
                dspController.setBassBoostPercent(pct)
            },
            onVolumeBoostChanged = { pct ->
                applyVolumeAndBoost(pct)
            },
            onReset = {
                val reset = AudioDspState(bandLabels = dspState.bandLabels)
                dspState = reset
                volumePercent = 100
                dspController.applyFullState(reset)
                try { mediaPlayerRef.value?.setVolume(1f, 1f) } catch (_: Exception) {}
            },
            onDismiss = { showEqDialog = false }
        )
    }

    if (showSubtitleDialog) {
        SubtitleControlDialog(
            subtitleFileName = subtitleFileName,
            cueCount = subtitleCues.size,
            subtitlesEnabled = subtitlesEnabled,
            fontSizeSp = subtitleFontSizeSp,
            stylePreset = subtitleStyle,
            syncOffsetMs = subtitleOffsetMs,
            onPickSubtitleFile = {
                subtitlePicker.launch(arrayOf("*/*"))
            },
            onToggleEnabled = { subtitlesEnabled = it },
            onFontSizeChanged = { subtitleFontSizeSp = it },
            onStyleSelected = { subtitleStyle = it },
            onSyncOffsetChanged = { subtitleOffsetMs = it },
            onClearSubtitles = {
                subtitleFileName = null
                subtitleCues = emptyList()
            },
            onDismiss = { showSubtitleDialog = false }
        )
    }

    if (showQueueDialog) {
        PlaylistQueueDialog(
            queue = queue,
            currentIndex = currentIndex,
            shuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
            downloadedMedia = downloadedMedia,
            onPlayIndex = { idx ->
                jumpToQueueIndex(idx)
                showQueueDialog = false
            },
            onRemoveIndex = { idx ->
                if (idx in queue.indices && queue.size > 1) {
                    val mutable = queue.toMutableList().apply { removeAt(idx) }
                    queue = mutable
                    if (currentIndex >= mutable.size) {
                        currentIndex = mutable.lastIndex
                    } else if (idx < currentIndex) {
                        currentIndex -= 1
                    }
                }
            },
            onToggleShuffle = { shuffleEnabled = !shuffleEnabled },
            onCycleRepeat = {
                val entries = RepeatQueueMode.entries
                repeatMode = entries[(repeatMode.ordinal + 1) % entries.size]
            },
            onAddLocalVideos = {
                multiVideoPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                )
            },
            onAddLocalAudio = {
                multiAudioPicker.launch(arrayOf("audio/*"))
            },
            onAddDownloadedItem = { dl ->
                val isAudio = dl.mimeType.startsWith("audio/", ignoreCase = true) ||
                    dl.formatLabel.uppercase() in setOf("MP3", "M4A", "WAV", "OGG", "FLAC", "AAC")
                val item = MediaQueueItem(
                    title = dl.title,
                    source = dl.localPath,
                    isLocalFile = true,
                    isAudioOnly = isAudio,
                    mimeType = dl.mimeType
                )
                if (queue.isEmpty()) {
                    queue = listOf(item)
                    currentIndex = 0
                    showQueueDialog = false
                } else {
                    queue = queue + item
                    onShowNotice("Added \"${dl.title}\" to playlist.")
                }
            },
            onDismiss = { showQueueDialog = false }
        )
    }

    if (showSleepDialog) {
        SleepTimerDialog(
            activeOption = sleepTimerOption,
            remainingSeconds = sleepRemainingSeconds,
            onSelectOption = { opt ->
                sleepTimerOption = opt
                sleepRemainingSeconds = if (opt.minutes > 0) opt.minutes * 60 else 0
            },
            onDismiss = { showSleepDialog = false }
        )
    }

    if (showQualityDialog) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            title = { Text("Video Quality & Stream Variant") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    currentVariants.forEach { (label, url) ->
                        TextButton(
                            onClick = {
                                activeQualityLabel = label
                                activeSourceOverride = url
                                showQualityDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = label + if (url == activeSource) "  (Active)" else "",
                                fontWeight = if (url == activeSource) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showQualityDialog = false }) { Text("Close") } }
        )
    }

    if (showAudioTrackDialog) {
        AlertDialog(
            onDismissRequest = { showAudioTrackDialog = false },
            title = { Text("Select Audio Track") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    audioTracks.forEach { (idx, label) ->
                        TextButton(
                            onClick = {
                                selectedAudioTrack = idx
                                try { mediaPlayerRef.value?.selectTrack(idx) } catch (_: Exception) {}
                                showAudioTrackDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = label + if (idx == selectedAudioTrack) "  (Active)" else "",
                                fontWeight = if (idx == selectedAudioTrack) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAudioTrackDialog = false }) { Text("Close") } }
        )
    }

    if (showOpenUrlDialog) {
        OpenStreamUrlDialog(
            onOpenUrl = { url ->
                onOpenStreamUrl(url)
                showOpenUrlDialog = false
            },
            onDismiss = { showOpenUrlDialog = false }
        )
    }
}

@Composable
private fun MusicVisualizerStage(
    title: String,
    playbackSpeed: Float,
    isPlaying: Boolean,
    eqLabel: String,
    volumeBoostPercent: Int,
    queueInfo: String?
) {
    val infinite = rememberInfiniteTransition(label = "music_visualizer")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "bar_phase"
    )
    val primaryColor = MaterialTheme.colorScheme.primary

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.padding(horizontal = 24.dp)
    ) {
        Box(
            modifier = Modifier
                .size(116.dp)
                .background(primaryColor.copy(alpha = 0.2f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.MusicNote,
                contentDescription = "Audio playback",
                tint = primaryColor,
                modifier = Modifier.size(56.dp)
            )
        }

        // Animated Spectrum Equalizer Bars
        Canvas(
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .height(48.dp)
        ) {
            val barCount = 16
            val gap = 6.dp.toPx()
            val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(4f)
            for (i in 0 until barCount) {
                val amp = if (isPlaying) {
                    0.22f + 0.72f * abs(sin(phase + i * 0.55f)).toFloat()
                } else {
                    0.16f
                }
                val barHeight = size.height * amp
                val x = i * (barWidth + gap)
                drawRoundRect(
                    color = if (i % 2 == 0) primaryColor else ShieldEmerald,
                    topLeft = Offset(x, size.height - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(4f, 4f)
                )
            }
        }

        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = buildString {
                append("Hi-Fi Audio • EQ: $eqLabel • ${playbackSpeed}x")
                if (volumeBoostPercent > 100) append(" • Boost ${volumeBoostPercent}%")
                if (queueInfo != null) append(" • $queueInfo")
            },
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = ShieldEmerald,
            textAlign = TextAlign.Center
        )
    }
}

private fun formatMillis(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val hrs = totalSec / 3600
    val mins = (totalSec % 3600) / 60
    val secs = totalSec % 60
    return if (hrs > 0) "%d:%02d:%02d".format(hrs, mins, secs) else "%02d:%02d".format(mins, secs)
}
