package com.example.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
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
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.browser.DownloadedMediaItem
import com.example.browser.MediaQueueItem
import com.example.browser.VideoPlayerRequest
import com.example.media.ActiveMediaStreamInfo
import com.example.media.AudioDspState
import com.example.media.ExoAudioTrackOption
import com.example.media.RawYuvFrameDecoder
import com.example.media.RawYuvPreset
import com.example.media.SubtitleCue
import com.example.media.SubtitleParser
import com.example.media.SubtitleStylePreset
import com.example.media.VeloAudioDspController
import com.example.media.VeloExoPlayerFactory
import com.example.media.VideoFormatRegistry
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ShieldEmerald
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
 * MX Player & VLC-grade Universal Video & Music Player for Android powered by Jetpack Media3 ExoPlayer
 * plus built-in Raw YUV420p frame engine.
 * Supports all 14 video container families (29 extensions: MP4/M4V/M4P, MOV/QT, MKV, WebM, AVI,
 * WMV/ASF, MPG/MPEG/M2V/MTS/M2TS/TS/VOB, MXF, FLV/F4V/SWF, 3GP/3G2, OGG/OGV, RM, AMV, YUV)
 * and device hardware/software decoding for H.264/AVC, H.265/HEVC, AV1, VP8/VP9, MPEG-2,
 * MPEG-4 Part 2/DivX, CineForm, and ProRes.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerSheet(
    request: VideoPlayerRequest?,
    mediaCoordinator: com.example.media.VeloMediaPlaybackCoordinator,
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
    onBeforeLaunchSystemPicker: () -> Unit = {},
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
    val isRawYuvMode = remember(activeSource, currentTitle, activeQueueItem?.mimeType) {
        !isAudioOnly && activeSource.isNotBlank() && (
            VideoFormatRegistry.isRawYuvSource(activeSource, activeQueueItem?.mimeType) ||
                VideoFormatRegistry.isRawYuvSource(currentTitle, activeQueueItem?.mimeType)
            )
    }

    var activeQualityLabel by remember(activeQueueItem?.id) {
        mutableStateOf(currentVariants.firstOrNull()?.first ?: "Auto")
    }
    var isPrepared by remember(activeQueueItem?.id, activeSource) { mutableStateOf(false) }
    var isPlaying by remember(activeQueueItem?.id, activeSource) { mutableStateOf(false) }
    var errorMessage by remember(activeQueueItem?.id, activeSource) { mutableStateOf<String?>(null) }
    var durationMs by remember(activeQueueItem?.id, activeSource) { mutableIntStateOf(0) }
    var positionMs by remember(activeQueueItem?.id, activeSource) {
        mutableIntStateOf(if (currentIndex == (request?.initialQueueIndex ?: 0)) request?.initialPositionMs ?: 0 else 0)
    }
    var isScrubbing by remember(activeQueueItem?.id, activeSource) { mutableStateOf(false) }
    var scrubPreviewMs by remember(activeQueueItem?.id, activeSource) { mutableIntStateOf(0) }
    var videoWidth by remember(activeQueueItem?.id, activeSource) { mutableIntStateOf(16) }
    var videoHeight by remember(activeQueueItem?.id, activeSource) { mutableIntStateOf(9) }

    // Live Stream Format & Codec Inspector state
    var activeStreamInfo by remember(activeSource) {
        val inferred = if (activeSource.isNotBlank()) {
            VideoFormatRegistry.inferVideoFormat(currentTitle.ifBlank { activeSource }, activeQueueItem?.mimeType.orEmpty())
        } else null
        val containerSpec = VideoFormatRegistry.findContainerByExtension(
            VideoFormatRegistry.extractExtension(currentTitle.ifBlank { activeSource })
        )
        mutableStateOf(
            if (activeSource.isNotBlank()) {
                ActiveMediaStreamInfo(
                    containerName = containerSpec?.name ?: inferred?.first ?: "Media Stream",
                    containerBadge = inferred?.first ?: containerSpec?.shortBadge ?: "MEDIA",
                    videoCodec = if (isRawYuvMode) "Uncompressed YUV420p (I420)" else null,
                    audioCodec = null,
                    resolution = null,
                    frameRateFps = null,
                    bitrateKbps = null,
                    engineLabel = if (isRawYuvMode) "Raw YUV420p Engine" else "Media3 ExoPlayer"
                )
            } else null
        )
    }

    // Raw YUV420p engine state
    val rawYuvDecoderRef = remember { mutableStateOf<RawYuvFrameDecoder?>(null) }
    var rawYuvBitmap by remember(activeSource) { mutableStateOf<Bitmap?>(null) }
    var rawYuvPreset by remember(activeSource) { mutableStateOf(RawYuvFrameDecoder.STANDARD_PRESETS[3]) }
    var rawYuvFps by remember(activeSource) { mutableIntStateOf(30) }
    var rawYuvFrameIndex by remember(activeSource) { mutableIntStateOf(0) }

    // MX/VLC Controls State
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var aspectMode by remember { mutableStateOf(VideoAspectMode.FIT) }
    val zoomScale by remember { mutableFloatStateOf(1.0f) }
    var isMuted by remember { mutableStateOf(false) }
    var volumePercent by remember { mutableIntStateOf(100) } // 0..200% (100-200 uses LoudnessEnhancer)
    var brightnessLevel by remember { mutableFloatStateOf(0.75f) }
    var controlsLocked by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isLandscapeLocked by remember { mutableStateOf(false) }

    // Embedded Audio Tracks (Media3 TrackSelectionOverride)
    var audioTracks by remember(activeSource) { mutableStateOf<List<ExoAudioTrackOption>>(emptyList()) }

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
    var showFormatsDialog by remember { mutableStateOf(false) }
    var showRawYuvDialog by remember { mutableStateOf(false) }

    val exoPlayerRef = remember { mutableStateOf<ExoPlayer?>(null) }
    val textureViewRef = remember { mutableStateOf<TextureView?>(null) }
    val attachedSurfacePair = remember { mutableStateOf<Pair<ExoPlayer?, TextureView?>>(null to null) }
    var retryCounter by remember(activeSource) { mutableIntStateOf(0) }

    fun bindTextureViewIfNeeded(player: ExoPlayer?, tv: TextureView?) {
        if (player == null || tv == null) return
        val current = attachedSurfacePair.value
        if (current.first === player && current.second === tv) return
        player.setVideoTextureView(tv)
        attachedSurfacePair.value = player to tv
    }

    fun attachDspIfNeeded(state: AudioDspState) {
        val needsDsp = state.eqEnabled || state.bassBoostPercent > 0 || state.volumeBoostPercent > 100
        if (!needsDsp) return
        val sessionId = exoPlayerRef.value?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET
        if (sessionId != C.AUDIO_SESSION_ID_UNSET && sessionId > 0) {
            val labels = dspController.attach(sessionId, state)
            if (labels != dspState.bandLabels) {
                dspState = state.copy(bandLabels = labels)
            }
        }
    }

    fun showHud(msg: String) {
        gestureHudText = msg
        gestureHudTimestamp = System.currentTimeMillis()
    }

    fun seekActivePlayback(targetMs: Int) {
        val clamped = targetMs.coerceIn(0, durationMs.coerceAtLeast(0))
        positionMs = clamped
        if (isRawYuvMode) {
            val dec = rawYuvDecoderRef.value ?: return
            val targetFrame = ((clamped / 1000.0) * rawYuvFps).roundToInt()
                .coerceIn(0, (dec.frameCount - 1).coerceAtLeast(0))
            rawYuvFrameIndex = targetFrame
            scope.launch(Dispatchers.Default) {
                val bmp = dec.decodeFrame(targetFrame)
                withContext(Dispatchers.Main) {
                    if (bmp != null) rawYuvBitmap = bmp
                }
            }
        } else {
            exoPlayerRef.value?.seekTo(clamped.toLong())
        }
    }

    fun togglePlayPause() {
        if (isRawYuvMode) {
            isPlaying = !isPlaying
            return
        }
        val player = exoPlayerRef.value ?: return
        if (player.isPlaying) {
            player.pause()
            isPlaying = false
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0L)
            }
            player.play()
            isPlaying = true
        }
    }

    fun applyVolumeAndBoost(pct: Int) {
        val clamped = pct.coerceIn(0, 200)
        volumePercent = clamped
        isMuted = clamped <= 0
        val baseVol = (clamped.coerceAtMost(100) / 100f)
        exoPlayerRef.value?.volume = baseVol
        val boostPct = clamped.coerceAtLeast(100)
        val updatedDsp = dspState.copy(volumeBoostPercent = boostPct)
        dspState = updatedDsp
        if (boostPct > 100) {
            attachDspIfNeeded(updatedDsp)
        }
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
            seekActivePlayback(0)
            if (isRawYuvMode) {
                isPlaying = true
            } else {
                exoPlayerRef.value?.play()
                isPlaying = true
            }
            return true
        }
        if (queue.size <= 1) {
            if (repeatMode == RepeatQueueMode.ALL || repeatMode == RepeatQueueMode.ONE) {
                seekActivePlayback(0)
                if (isRawYuvMode) {
                    isPlaying = true
                } else {
                    exoPlayerRef.value?.play()
                    isPlaying = true
                }
                return true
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
            seekActivePlayback(0)
            return
        }
        if (queue.size > 1) {
            val prevIdx = if (currentIndex > 0) currentIndex - 1 else queue.lastIndex
            jumpToQueueIndex(prevIdx)
        }
    }

    fun enqueuePickedUris(uris: List<Uri>, forceAudio: Boolean = false) {
        if (uris.isEmpty()) return
        val added = uris.map { uri ->
            val label = resolveUriLabel(uri, if (forceAudio) "Audio Track" else "Local Video")
            val mime = try { context.contentResolver.getType(uri) } catch (_: Exception) { null }
            val ext = VideoFormatRegistry.extractExtension(label)
            val audio = forceAudio || (!VideoFormatRegistry.isVideoSource(label, mime) && ext in VideoFormatRegistry.allAudioExtensions)
            MediaQueueItem(
                title = label,
                source = uri.toString(),
                isLocalFile = true,
                isAudioOnly = audio,
                mimeType = mime.orEmpty()
            )
        }
        if (queue.isEmpty()) {
            // Populate the local queue directly without mutating `request` (prevents double ExoPlayer init & multi-file wipe)
            activeSourceOverride = null
            queue = added
            currentIndex = 0
            if (added.size > 1) {
                onShowNotice("Loaded ${added.size} files into playlist queue.")
            }
        } else {
            queue = queue + added
            onShowNotice("Added ${added.size} file(s) to playlist queue.")
        }
    }

    // Zero-permission Pickers: Android Photo Picker + All-Formats SAF Document Picker + Audio + Subtitles
    val multiVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(25)
    ) { uris -> enqueuePickedUris(uris, forceAudio = false) }

    val allFormatsVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        uris.forEach { uri ->
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
        }
        enqueuePickedUris(uris, forceAudio = false)
    }

    val multiAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        uris.forEach { uri ->
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
        }
        enqueuePickedUris(uris, forceAudio = true)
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
                exoPlayerRef.value?.pause()
                isPlaying = false
                sleepTimerOption = SleepTimerOption.OFF
                onShowNotice("Sleep timer finished — playback paused.")
            }
        }
    }

    // Listen to Android system PiP RemoteAction controls
    LaunchedEffect(pipCommandFlow) {
        pipCommandFlow.collect { cmd ->
            when (cmd) {
                PipRemoteCommand.TOGGLE_PLAY_PAUSE -> togglePlayPause()
                PipRemoteCommand.REWIND_10 -> seekActivePlayback(positionMs - 10_000)
                PipRemoteCommand.FORWARD_10 -> seekActivePlayback(positionMs + 10_000)
            }
        }
    }

    // Register pause handlers for BOTH Full Video & Full Audio modes so competing players never overlap
    DisposableEffect(mediaCoordinator) {
        val unregVideo = mediaCoordinator.registerPauseHandler(com.example.media.PlaybackOwner.FULL_VIDEO) {
            exoPlayerRef.value?.pause()
            isPlaying = false
        }
        val unregAudio = mediaCoordinator.registerPauseHandler(com.example.media.PlaybackOwner.FULL_AUDIO) {
            exoPlayerRef.value?.pause()
            isPlaying = false
        }
        onDispose {
            unregVideo()
            unregAudio()
            mediaCoordinator.releasePlayback(com.example.media.PlaybackOwner.FULL_VIDEO)
            mediaCoordinator.releasePlayback(com.example.media.PlaybackOwner.FULL_AUDIO)
        }
    }

    // Restore brightness, orientation, and DSP resources cleanly on exit
    DisposableEffect(activity) {
        val originalBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
        val originalOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDispose {
            onPlaybackStateChanged(false, 16, 9)
            dspController.release()
            textureViewRef.value = null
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

    // Engine A: Raw YUV420p uncompressed video playback engine
    DisposableEffect(activeSource, isRawYuvMode) {
        val src = activeSource.trim()
        if (!isRawYuvMode || src.isEmpty()) {
            onDispose { }
        } else {
            errorMessage = null
            isPrepared = false
            isPlaying = false
            rawYuvFrameIndex = 0
            val job = scope.launch(Dispatchers.IO) {
                val decoder = RawYuvFrameDecoder.open(context, src, currentTitle)
                if (decoder == null) {
                    withContext(Dispatchers.Main) {
                        errorMessage = "Unable to open raw .yuv file. Ensure it is stored locally on device."
                    }
                    return@launch
                }
                val firstFrame = decoder.decodeFrame(0)
                withContext(Dispatchers.Main) {
                    rawYuvDecoderRef.value = decoder
                    rawYuvPreset = decoder.preset
                    videoWidth = decoder.preset.width
                    videoHeight = decoder.preset.height
                    durationMs = ((decoder.frameCount.toDouble() / rawYuvFps) * 1000.0).roundToInt().coerceAtLeast(1000)
                    rawYuvBitmap = firstFrame
                    activeStreamInfo = ActiveMediaStreamInfo(
                        containerName = "YUV / Raw Video",
                        containerBadge = "YUV",
                        videoCodec = "Uncompressed Planar YUV420p (I420)",
                        audioCodec = "None (Raw Video)",
                        resolution = "${decoder.preset.width}×${decoder.preset.height}",
                        frameRateFps = rawYuvFps.toFloat(),
                        bitrateKbps = ((decoder.preset.frameByteSize * 8L * rawYuvFps) / 1000L).toInt(),
                        engineLabel = "Raw YUV420p Engine"
                    )
                    isPrepared = true
                    mediaCoordinator.claimPlayback(com.example.media.PlaybackOwner.FULL_VIDEO, isAudioOnly = false)
                    isPlaying = true
                }
            }
            onDispose {
                mediaCoordinator.releasePlayback(com.example.media.PlaybackOwner.FULL_VIDEO)
                job.cancel()
                rawYuvDecoderRef.value?.close()
                rawYuvDecoderRef.value = null
                rawYuvBitmap = null
            }
        }
    }

    // Raw YUV frame playback loop
    LaunchedEffect(isRawYuvMode, isPrepared, isPlaying, rawYuvPreset, rawYuvFps, playbackSpeed, abPointAMs, abPointBMs) {
        if (!isRawYuvMode || !isPrepared || !isPlaying) return@LaunchedEffect
        val dec = rawYuvDecoderRef.value ?: return@LaunchedEffect
        durationMs = ((dec.frameCount.toDouble() / rawYuvFps) * 1000.0).roundToInt().coerceAtLeast(1000)
        while (isPlaying) {
            val frameDelayMs = ((1000.0 / rawYuvFps) / playbackSpeed.coerceIn(0.25f, 3.0f)).roundToInt().coerceAtLeast(12)
            val nextBitmap = withContext(Dispatchers.Default) { dec.decodeFrame(rawYuvFrameIndex) }
            if (nextBitmap != null) {
                rawYuvBitmap = nextBitmap
            }
            val currentMs = ((rawYuvFrameIndex.toDouble() / rawYuvFps) * 1000.0).roundToInt()
            positionMs = currentMs

            val a = abPointAMs
            val b = abPointBMs
            if (a != null && b != null && b > a + 500 && currentMs >= b) {
                rawYuvFrameIndex = ((a / 1000.0) * rawYuvFps).roundToInt().coerceIn(0, (dec.frameCount - 1).coerceAtLeast(0))
            } else if (rawYuvFrameIndex + 1 < dec.frameCount) {
                rawYuvFrameIndex += 1
            } else if (repeatMode == RepeatQueueMode.ONE || repeatMode == RepeatQueueMode.ALL) {
                rawYuvFrameIndex = 0
            } else {
                isPlaying = false
                break
            }
            delay(frameDelayMs.toLong())
        }
    }

    // Engine B: Jetpack Media3 ExoPlayer for all container formats & adaptive streams
    DisposableEffect(activeQueueItem?.id, activeSource, isRawYuvMode, isAudioOnly, retryCounter) {
        val src = activeSource.trim()
        val activeOwner = if (isAudioOnly) {
            com.example.media.PlaybackOwner.FULL_AUDIO
        } else {
            com.example.media.PlaybackOwner.FULL_VIDEO
        }
        if (isAudioOnly) {
            // Detach any stale video TextureView immediately when switching to Music/Audio mode
            textureViewRef.value = null
            attachedSurfacePair.value = null to null
        }
        if (isRawYuvMode || src.isEmpty()) {
            onDispose { }
        } else {
            // Claim playback BEFORE creating/preparing ExoPlayer so WebView/PiP/TTS pause immediately
            mediaCoordinator.claimPlayback(activeOwner, isAudioOnly = isAudioOnly)
            val player = VeloExoPlayerFactory.create(context, isAudioOnly = isAudioOnly)
            exoPlayerRef.value = player
            errorMessage = null
            isPrepared = false
            isPlaying = false
            audioTracks = emptyList()

            val attachDsp: (Int) -> Unit = { sessionId ->
                val needsDsp = dspState.eqEnabled || dspState.bassBoostPercent > 0 || dspState.volumeBoostPercent > 100
                if (needsDsp && sessionId != C.AUDIO_SESSION_ID_UNSET && sessionId > 0) {
                    val labels = dspController.attach(sessionId, dspState)
                    dspState = dspState.copy(bandLabels = labels)
                }
            }

            val listener = object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_READY -> {
                            isPrepared = true
                            val dur = player.duration
                            if (dur > 0L) durationMs = dur.toInt()
                            val baseVol = if (isMuted) 0f else (volumePercent.coerceAtMost(100) / 100f)
                            player.volume = baseVol
                            player.playbackParameters = PlaybackParameters(playbackSpeed)
                            attachDsp(player.audioSessionId)
                            if (backgroundAudioActive) {
                                onToggleBackgroundAudio(
                                    true,
                                    currentTitle,
                                    if (isAudioOnly) "Velo Music Player" else "Velo Background Audio"
                                )
                            }
                        }
                        Player.STATE_ENDED -> {
                            if (sleepTimerOption == SleepTimerOption.END_OF_TRACK) {
                                isPlaying = false
                                mediaCoordinator.releasePlayback(activeOwner)
                                sleepTimerOption = SleepTimerOption.OFF
                                onShowNotice("Sleep timer: paused at end of track.")
                            } else if (!advanceTrack(manual = false)) {
                                isPlaying = false
                                mediaCoordinator.releasePlayback(activeOwner)
                            }
                        }
                        else -> Unit
                    }
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                    if (playing) {
                        mediaCoordinator.claimPlayback(activeOwner, isAudioOnly = isAudioOnly)
                    } else if (!player.playWhenReady || player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE) {
                        mediaCoordinator.releasePlayback(activeOwner)
                    }
                }

                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    attachDsp(audioSessionId)
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        videoWidth = videoSize.width
                        videoHeight = videoSize.height
                    }
                }

                override fun onTracksChanged(tracks: Tracks) {
                    val (info, audioList) = VeloExoPlayerFactory.inspectTracks(
                        tracks = tracks,
                        sourceName = currentTitle.ifBlank { src },
                        mimeHint = activeQueueItem?.mimeType
                    )
                    activeStreamInfo = info
                    audioTracks = audioList
                }

                override fun onPlayerError(error: PlaybackException) {
                    val containerSpec = VideoFormatRegistry.findContainerByExtension(
                        VideoFormatRegistry.extractExtension(currentTitle.ifBlank { src })
                    )
                    val fmtTag = containerSpec?.name ?: VideoFormatRegistry.extractExtension(currentTitle.ifBlank { src }).uppercase().ifBlank { "Stream" }
                    errorMessage = "Unable to decode $fmtTag on this device (${error.errorCodeName}). " +
                        "Tap Retry, inspect device codec support, or open in an external player."
                    isPrepared = false
                    isPlaying = false
                    mediaCoordinator.releasePlayback(activeOwner)
                }
            }

            player.addListener(listener)
            if (!isAudioOnly) {
                bindTextureViewIfNeeded(player, textureViewRef.value)
            }
            try {
                player.setMediaItem(VeloExoPlayerFactory.buildMediaItem(src))
                if (positionMs > 0) {
                    player.seekTo(positionMs.toLong())
                }
                player.playWhenReady = true
                player.prepare()
            } catch (e: Exception) {
                errorMessage = e.localizedMessage ?: "Unable to initialize media source."
                mediaCoordinator.releasePlayback(activeOwner)
            }

            onDispose {
                mediaCoordinator.releasePlayback(activeOwner)
                dspController.release()
                player.removeListener(listener)
                player.clearVideoTextureView(textureViewRef.value)
                if (attachedSurfacePair.value.first === player) {
                    attachedSurfacePair.value = null to null
                }
                player.release()
                if (exoPlayerRef.value === player) {
                    exoPlayerRef.value = null
                }
            }
        }
    }

    // Live position ticker + A-B Repeat loop enforcement (200ms resolution for crisp subtitles & A-B)
    LaunchedEffect(isRawYuvMode, isPrepared, isPlaying, abPointAMs, abPointBMs) {
        if (isRawYuvMode) return@LaunchedEffect
        while (isPrepared && isPlaying) {
            val player = exoPlayerRef.value
            if (player != null) {
                val pos = player.currentPosition.coerceAtLeast(0L).toInt()
                if (!isScrubbing) {
                    positionMs = pos
                }
                val dur = player.duration
                if (dur > 0L) durationMs = dur.toInt()
                val a = abPointAMs
                val b = abPointBMs
                if (!isScrubbing && a != null && b != null && b > a + 500 && pos >= b) {
                    player.seekTo(a.toLong())
                    positionMs = a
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
                .pointerInput(controlsLocked, isInSystemPipMode, durationMs, isRawYuvMode) {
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
                            seekActivePlayback(target)
                            showHud(if (isRightHalf) "+10s  (${formatMillis(target)})" else "-10s  (${formatMillis(target)})")
                        }
                    )
                }
                .pointerInput(controlsLocked, isInSystemPipMode, activeSource, durationMs, isRawYuvMode) {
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
                                        seekActivePlayback(target)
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
                // Empty Hub: Pick Gallery Video, All-Format Video Files, Local Music, Velo Downloads, or Stream URL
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
                        text = "Media3 ExoPlayer + Raw YUV engine: MP4, MOV, MKV, WebM, AVI, WMV, MPEG/TS/VOB, MXF, FLV, 3GP, OGV, RM, AMV, YUV • H.264, H.265/HEVC, AV1, VP8/VP9, MPEG-2 & DivX.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.74f),
                        textAlign = TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                onBeforeLaunchSystemPicker()
                                try {
                                    multiVideoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                } catch (_: Throwable) {
                                    try {
                                        allFormatsVideoPicker.launch(arrayOf("video/*", "application/octet-stream", "*/*"))
                                    } catch (_: Throwable) {
                                        onShowNotice("Unable to open video picker on this device.")
                                    }
                                }
                            },
                            modifier = Modifier.testTag("player_pick_video_button")
                        ) {
                            Icon(Icons.Default.VideoFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Gallery Videos")
                        }
                        Button(
                            onClick = {
                                onBeforeLaunchSystemPicker()
                                try {
                                    allFormatsVideoPicker.launch(arrayOf("video/*", "application/octet-stream", "*/*"))
                                } catch (_: Throwable) {
                                    onShowNotice("Unable to open file picker on this device.")
                                }
                            },
                            modifier = Modifier.testTag("player_pick_all_formats_button")
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("All Formats")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                onBeforeLaunchSystemPicker()
                                try {
                                    multiAudioPicker.launch(arrayOf("audio/*", "application/ogg", "application/octet-stream", "*/*"))
                                } catch (_: Throwable) {
                                    onShowNotice("Unable to open audio picker on this device.")
                                }
                            },
                            modifier = Modifier.testTag("player_pick_audio_button")
                        ) {
                            Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Local Music", color = Color.White)
                        }
                        OutlinedButton(
                            onClick = { showFormatsDialog = true },
                            modifier = Modifier.testTag("player_formats_catalog_button")
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Formats & Codecs", color = ShieldEmerald)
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

                if (isRawYuvMode) {
                    val bmp = rawYuvBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Raw YUV video frame",
                            contentScale = if (aspectMode == VideoAspectMode.FILL || aspectMode == VideoAspectMode.CROP) {
                                ContentScale.Crop
                            } else {
                                ContentScale.Fit
                            },
                            modifier = baseModifier.graphicsLayer(
                                scaleX = effectiveScale,
                                scaleY = effectiveScale
                            )
                        )
                    }
                } else {
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).also { tv ->
                                textureViewRef.value = tv
                                bindTextureViewIfNeeded(exoPlayerRef.value, tv)
                            }
                        },
                        update = { tv ->
                            textureViewRef.value = tv
                            bindTextureViewIfNeeded(exoPlayerRef.value, tv)
                        },
                        modifier = baseModifier.graphicsLayer(
                            scaleX = effectiveScale,
                            scaleY = effectiveScale
                        )
                    )
                }
            }

            // Buffering Spinner
            if (activeSource.isNotBlank() && !isPrepared && errorMessage == null) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }

            // Error Notice with External Player Fallback & Format Diagnostics
            if (errorMessage != null && !isInSystemPipMode) {
                Surface(
                    color = Color.Black.copy(alpha = 0.86f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    errorMessage = null
                                    retryCounter += 1
                                },
                                modifier = Modifier.testTag("player_retry_button")
                            ) {
                                Text("Retry")
                            }
                            OutlinedButton(
                                onClick = {
                                    val inferredMime = VideoFormatRegistry.inferVideoFormat(
                                        currentTitle.ifBlank { activeSource },
                                        activeQueueItem?.mimeType.orEmpty()
                                    )?.second ?: if (isAudioOnly) "audio/*" else "video/*"
                                    com.example.system.VeloFileSharing.openSourceExternally(
                                        context = context,
                                        rawSource = activeSource,
                                        mimeType = inferredMime,
                                        title = currentTitle
                                    ).onFailure {
                                        onShowNotice("No external player available for this file.")
                                    }
                                },
                                modifier = Modifier.testTag("player_open_external_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("External", color = Color.White)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { showFormatsDialog = true }) {
                                Text("Codecs Info", color = Color.White)
                            }
                            TextButton(onClick = { showOpenUrlDialog = true }) {
                                Text("Try Another URL")
                            }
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

            // Gesture Feedback HUD Pill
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
                        activeStreamInfo?.containerBadge?.let { append("$it • ") }
                        activeStreamInfo?.videoCodec?.let { append("$it • ") }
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

                // Formats & Codecs Inspector button
                IconButton(
                    onClick = { showFormatsDialog = true },
                    modifier = Modifier.size(44.dp).testTag("player_formats_info_button")
                ) {
                    Icon(Icons.Default.Info, contentDescription = "Supported video formats and codecs", tint = Color.White)
                }

                // Frame Snapshot PNG (video only — supports both Media3 TextureView and Raw YUV bitmap!)
                if (!isAudioOnly && activeSource.isNotBlank() && isPrepared) {
                    IconButton(
                        onClick = {
                            val bmp = if (isRawYuvMode) rawYuvBitmap else textureViewRef.value?.bitmap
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

                // Minimize into In-App Floating PiP Player (Media3 sources)
                if (!isAudioOnly && !isRawYuvMode && activeSource.isNotBlank()) {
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

                // Scrubber Bar (buffered scrub state prevents ticker snap-back while dragging)
                val displayPosMs = if (isScrubbing) scrubPreviewMs else positionMs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = formatMillis(displayPosMs),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = Color.White
                    )
                    Slider(
                        value = if (durationMs > 0) displayPosMs.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f,
                        onValueChange = { target ->
                            isScrubbing = true
                            scrubPreviewMs = target.toInt()
                        },
                        onValueChangeFinished = {
                            val target = scrubPreviewMs
                            isScrubbing = false
                            seekActivePlayback(target)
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
                        onClick = { seekActivePlayback(positionMs - 10_000) },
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
                            onClick = { togglePlayPause() },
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
                        onClick = { seekActivePlayback(positionMs + 10_000) },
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
                                exoPlayerRef.value?.volume = 0f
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
                    if (isRawYuvMode) {
                        FilterChip(
                            selected = true,
                            onClick = { showRawYuvDialog = true },
                            label = { Text("YUV ${rawYuvPreset.width}×${rawYuvPreset.height} @ ${rawYuvFps}fps", color = Color.White) },
                            leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) },
                            modifier = Modifier.testTag("player_yuv_config_chip")
                        )
                    }
                    FilterChip(
                        selected = false,
                        onClick = { showFormatsDialog = true },
                        label = { Text(activeStreamInfo?.containerBadge ?: "Formats", color = Color.White) },
                        leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) },
                        modifier = Modifier.testTag("player_formats_chip")
                    )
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
                            label = { Text("Audio Track (${audioTracks.size})", color = Color.White) },
                            leadingIcon = { Icon(Icons.Default.Audiotrack, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White) }
                        )
                    }
                }
            }
        }
    }

    // --- MODULAR PRO DIALOGS ---

    if (showFormatsDialog) {
        FormatsAndCodecsDialog(
            activeStreamInfo = activeStreamInfo,
            onDismiss = { showFormatsDialog = false }
        )
    }

    if (showRawYuvDialog) {
        RawYuvConfigDialog(
            currentPreset = rawYuvPreset,
            currentFps = rawYuvFps,
            onSelectPreset = { newPreset: RawYuvPreset ->
                rawYuvPreset = newPreset
                val dec = rawYuvDecoderRef.value
                if (dec != null) {
                    dec.updatePreset(newPreset)
                    videoWidth = newPreset.width
                    videoHeight = newPreset.height
                    durationMs = ((dec.frameCount.toDouble() / rawYuvFps) * 1000.0).roundToInt().coerceAtLeast(1000)
                    rawYuvFrameIndex = rawYuvFrameIndex.coerceIn(0, (dec.frameCount - 1).coerceAtLeast(0))
                    activeStreamInfo = activeStreamInfo?.copy(
                        resolution = "${newPreset.width}×${newPreset.height}",
                        bitrateKbps = ((newPreset.frameByteSize * 8L * rawYuvFps) / 1000L).toInt()
                    )
                    scope.launch(Dispatchers.Default) {
                        val bmp = dec.decodeFrame(rawYuvFrameIndex)
                        withContext(Dispatchers.Main) { if (bmp != null) rawYuvBitmap = bmp }
                    }
                }
            },
            onSelectFps = { fps ->
                rawYuvFps = fps
                val dec = rawYuvDecoderRef.value
                if (dec != null) {
                    durationMs = ((dec.frameCount.toDouble() / fps) * 1000.0).roundToInt().coerceAtLeast(1000)
                    activeStreamInfo = activeStreamInfo?.copy(frameRateFps = fps.toFloat())
                }
            },
            onDismiss = { showRawYuvDialog = false }
        )
    }

    if (showSpeedDialog) {
        SpeedControlDialog(
            currentSpeed = playbackSpeed,
            onSpeedSelected = { spd ->
                playbackSpeed = spd
                exoPlayerRef.value?.playbackParameters = PlaybackParameters(spd)
            },
            onDismiss = { showSpeedDialog = false }
        )
    }

    if (showEqDialog) {
        EqualizerAndBoostDialog(
            dspState = dspState,
            onToggleEq = { enabled ->
                val updated = dspState.copy(eqEnabled = enabled)
                dspState = updated
                if (enabled) attachDspIfNeeded(updated)
                dspController.setEqEnabled(enabled)
            },
            onSelectPreset = { preset ->
                val updated = dspState.copy(
                    eqEnabled = true,
                    preset = preset,
                    bandLevelsNormalized = preset.normalizedBands
                )
                dspState = updated
                attachDspIfNeeded(updated)
                dspController.applyFullState(updated)
            },
            onBandChanged = { idx, norm ->
                val mutable = dspState.bandLevelsNormalized.toMutableList()
                while (mutable.size <= idx) mutable.add(0f)
                mutable[idx] = norm
                val updated = dspState.copy(eqEnabled = true, bandLevelsNormalized = mutable)
                dspState = updated
                attachDspIfNeeded(updated)
                dspController.setEqEnabled(true)
                dspController.setBandNormalized(idx, norm)
            },
            onBassBoostChanged = { pct ->
                val updated = dspState.copy(bassBoostPercent = pct)
                dspState = updated
                if (pct > 0) attachDspIfNeeded(updated)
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
                exoPlayerRef.value?.volume = 1f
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
                onBeforeLaunchSystemPicker()
                try {
                    subtitlePicker.launch(arrayOf("*/*"))
                } catch (_: Throwable) {
                    onShowNotice("Unable to open subtitle file picker.")
                }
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
                onBeforeLaunchSystemPicker()
                try {
                    multiVideoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                    )
                } catch (_: Throwable) {
                    try {
                        allFormatsVideoPicker.launch(arrayOf("video/*", "application/octet-stream", "*/*"))
                    } catch (_: Throwable) {
                        onShowNotice("Unable to open video picker.")
                    }
                }
            },
            onAddAllFormatVideos = {
                onBeforeLaunchSystemPicker()
                try {
                    allFormatsVideoPicker.launch(arrayOf("video/*", "application/octet-stream", "*/*"))
                } catch (_: Throwable) {
                    onShowNotice("Unable to open file picker.")
                }
            },
            onAddLocalAudio = {
                onBeforeLaunchSystemPicker()
                try {
                    multiAudioPicker.launch(arrayOf("audio/*", "application/ogg", "application/octet-stream", "*/*"))
                } catch (_: Throwable) {
                    onShowNotice("Unable to open audio picker.")
                }
            },
            onAddDownloadedItem = { dl ->
                val isAudio = !VideoFormatRegistry.isVideoSource(dl.localPath, dl.mimeType) && (
                    dl.mimeType.startsWith("audio/", ignoreCase = true) ||
                        dl.formatLabel.uppercase() in setOf("MP3", "M4A", "WAV", "OGG", "FLAC", "AAC", "OPUS")
                    )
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
                    audioTracks.forEach { option ->
                        TextButton(
                            onClick = {
                                exoPlayerRef.value?.let { player ->
                                    VeloExoPlayerFactory.selectAudioTrack(player, option)
                                }
                                showAudioTrackDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = option.label + if (option.isSelected) "  (Active)" else "",
                                fontWeight = if (option.isSelected) FontWeight.Bold else FontWeight.Normal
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
                val cleanUrl = url.trim()
                if (cleanUrl.isNotEmpty()) {
                    val ext = VideoFormatRegistry.extractExtension(cleanUrl)
                    val isAudioStream = !VideoFormatRegistry.isVideoSource(cleanUrl, null) && ext in VideoFormatRegistry.allAudioExtensions
                    val streamItem = MediaQueueItem(
                        title = cleanUrl.substringAfterLast('/').substringBefore('?').ifBlank {
                            if (isAudioStream) "Network Audio Stream" else "Network Media Stream"
                        },
                        source = cleanUrl,
                        isLocalFile = false,
                        isAudioOnly = isAudioStream
                    )
                    activeSourceOverride = null
                    queue = queue + streamItem
                    currentIndex = queue.lastIndex
                } else {
                    onOpenStreamUrl(url)
                }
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
                    0.22f + 0.72f * abs(sin(phase + i * 0.55f))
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
