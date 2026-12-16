package com.example.ui

import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.example.browser.VideoPlayerRequest
import com.example.media.PlaybackOwner
import com.example.media.VeloExoPlayerFactory
import com.example.media.VeloMediaPlaybackCoordinator
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlin.math.roundToInt

enum class PipRemoteCommand {
    TOGGLE_PLAY_PAUSE,
    REWIND_10,
    FORWARD_10
}

/**
 * Draggable in-app Floating Picture-in-Picture mini-player powered by Jetpack Media3 ExoPlayer.
 * Supports all extended video containers (MP4, MOV, MKV, WebM, AVI, MPEG-TS/VOB, FLV, 3GP, OGV,
 * HLS, DASH) and seamlessly expands back to full Pro Player or hands off into Android system PiP.
 */
@Composable
fun FloatingPipPlayerOverlay(
    request: VideoPlayerRequest,
    mediaCoordinator: VeloMediaPlaybackCoordinator,
    isInSystemPipMode: Boolean,
    pipCommandFlow: SharedFlow<PipRemoteCommand>,
    onPlaybackStateChanged: (isPlaying: Boolean, aspectWidth: Int, aspectHeight: Int) -> Unit,
    onExpandToFullPlayer: (currentPositionMs: Int) -> Unit,
    onEnterSystemPip: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current

    var isPrepared by remember(request.primarySource) { mutableStateOf(false) }
    var isPlaying by remember(request.primarySource) { mutableStateOf(false) }
    var positionMs by remember(request.primarySource) { mutableIntStateOf(request.initialPositionMs) }
    var durationMs by remember(request.primarySource) { mutableIntStateOf(0) }
    var videoW by remember(request.primarySource) { mutableIntStateOf(16) }
    var videoH by remember(request.primarySource) { mutableIntStateOf(9) }

    val exoPlayerRef = remember { mutableStateOf<ExoPlayer?>(null) }
    val textureViewRef = remember { mutableStateOf<TextureView?>(null) }
    val attachedSurfacePair = remember { mutableStateOf<Pair<ExoPlayer?, TextureView?>>(null to null) }

    fun bindTextureViewIfNeeded(player: ExoPlayer?, tv: TextureView?) {
        if (player == null || tv == null) return
        val current = attachedSurfacePair.value
        if (current.first === player && current.second === tv) return
        player.setVideoTextureView(tv)
        attachedSurfacePair.value = player to tv
    }

    LaunchedEffect(isPlaying, videoW, videoH) {
        onPlaybackStateChanged(isPlaying, videoW, videoH)
    }

    DisposableEffect(mediaCoordinator) {
        val unregister = mediaCoordinator.registerPauseHandler(PlaybackOwner.FLOATING_PIP) {
            exoPlayerRef.value?.pause()
            isPlaying = false
        }
        onDispose {
            unregister()
            mediaCoordinator.releasePlayback(PlaybackOwner.FLOATING_PIP)
            onPlaybackStateChanged(false, 16, 9)
        }
    }

    // Listen to Android system PiP RemoteAction controls
    LaunchedEffect(pipCommandFlow) {
        pipCommandFlow.collect { cmd ->
            val player = exoPlayerRef.value ?: return@collect
            when (cmd) {
                PipRemoteCommand.TOGGLE_PLAY_PAUSE -> {
                    if (player.isPlaying) {
                        player.pause()
                    } else {
                        player.play()
                    }
                }
                PipRemoteCommand.REWIND_10 -> {
                    val next = (player.currentPosition - 10_000L).coerceAtLeast(0L)
                    player.seekTo(next)
                    positionMs = next.toInt()
                }
                PipRemoteCommand.FORWARD_10 -> {
                    val max = player.duration.coerceAtLeast(0L)
                    val next = (player.currentPosition + 10_000L).coerceAtMost(max)
                    player.seekTo(next)
                    positionMs = next.toInt()
                }
            }
        }
    }

    DisposableEffect(request.primarySource) {
        val src = request.primarySource.trim()
        if (src.isEmpty()) {
            onDispose { }
        } else {
            val player = VeloExoPlayerFactory.create(context, isAudioOnly = false)
            exoPlayerRef.value = player
            isPrepared = false
            isPlaying = false

            val listener = object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        isPrepared = true
                        val dur = player.duration
                        if (dur > 0L) durationMs = dur.toInt()
                    } else if (playbackState == Player.STATE_ENDED) {
                        isPlaying = false
                        mediaCoordinator.releasePlayback(PlaybackOwner.FLOATING_PIP)
                    }
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                    if (playing) {
                        mediaCoordinator.claimPlayback(PlaybackOwner.FLOATING_PIP, isAudioOnly = false)
                    } else if (!player.playWhenReady || player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE) {
                        mediaCoordinator.releasePlayback(PlaybackOwner.FLOATING_PIP)
                    }
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        videoW = videoSize.width
                        videoH = videoSize.height
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    isPlaying = false
                    mediaCoordinator.releasePlayback(PlaybackOwner.FLOATING_PIP)
                }
            }
            player.addListener(listener)
            bindTextureViewIfNeeded(player, textureViewRef.value)
            mediaCoordinator.claimPlayback(PlaybackOwner.FLOATING_PIP, isAudioOnly = false)
            player.setMediaItem(VeloExoPlayerFactory.buildMediaItem(src))
            if (request.initialPositionMs > 0) {
                player.seekTo(request.initialPositionMs.toLong())
            }
            player.playWhenReady = true
            player.prepare()

            onDispose {
                mediaCoordinator.releasePlayback(PlaybackOwner.FLOATING_PIP)
                player.removeListener(listener)
                player.clearVideoTextureView(textureViewRef.value)
                if (attachedSurfacePair.value.first === player) {
                    attachedSurfacePair.value = null to null
                }
                player.release()
                if (exoPlayerRef.value === player) exoPlayerRef.value = null
            }
        }
    }

    LaunchedEffect(isPrepared, isPlaying) {
        while (isPrepared && isPlaying) {
            exoPlayerRef.value?.let { player ->
                positionMs = player.currentPosition.coerceAtLeast(0L).toInt()
                val dur = player.duration
                if (dur > 0L) durationMs = dur.toInt()
            }
            delay(500L)
        }
    }

    if (isInSystemPipMode) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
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
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio((videoW.toFloat() / videoH.toFloat().coerceAtLeast(1f)).coerceIn(0.5f, 2.4f))
            )
            if (!isPrepared) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), color = MaterialTheme.colorScheme.primary)
            }
        }
        return
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val cardWidthDp = 248.dp
        val cardHeightDp = 186.dp
        val maxX = with(density) { (maxWidth - cardWidthDp - 12.dp).toPx().coerceAtLeast(0f) }
        val maxY = with(density) { (maxHeight - cardHeightDp - 88.dp).toPx().coerceAtLeast(0f) }

        var offsetX by remember(maxX) { mutableFloatStateOf(maxX) }
        var offsetY by remember(maxY) { mutableFloatStateOf((maxY - 24f).coerceAtLeast(72f)) }

        Surface(
            color = Color(0xFF0E131C),
            shape = RoundedCornerShape(16.dp),
            shadowElevation = 10.dp,
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .width(cardWidthDp)
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                .pointerInput(maxX, maxY) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        offsetX = (offsetX + dragAmount.x).coerceIn(12f, maxX.coerceAtLeast(12f))
                        offsetY = (offsetY + dragAmount.y).coerceIn(48f, maxY.coerceAtLeast(48f))
                    }
                }
                .testTag("floating_pip_mini_player")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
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
                        modifier = Modifier.fillMaxSize()
                    )

                    if (!isPrepared) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = request.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onEnterSystemPip,
                            modifier = Modifier.size(28.dp).testTag("floating_pip_system_button")
                        ) {
                            Icon(Icons.Default.PictureInPictureAlt, contentDescription = "OS Picture-in-Picture", tint = Color.White, modifier = Modifier.size(15.dp))
                        }
                        IconButton(
                            onClick = { onExpandToFullPlayer(positionMs) },
                            modifier = Modifier.size(28.dp).testTag("floating_pip_expand_button")
                        ) {
                            Icon(Icons.Default.OpenInFull, contentDescription = "Expand player", tint = Color.White, modifier = Modifier.size(15.dp))
                        }
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.size(28.dp).testTag("floating_pip_close_button")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close floating player", tint = Color.White, modifier = Modifier.size(15.dp))
                        }
                    }
                }

                if (durationMs > 0) {
                    LinearProgressIndicator(
                        progress = { (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            val next = (positionMs - 10_000).coerceAtLeast(0)
                            positionMs = next
                            exoPlayerRef.value?.seekTo(next.toLong())
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Default.Replay10, contentDescription = "Rewind 10s", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = {
                            val player = exoPlayerRef.value ?: return@IconButton
                            if (isPlaying) player.pause() else player.play()
                        },
                        modifier = Modifier.size(36.dp).testTag("floating_pip_play_pause_button")
                    ) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            val next = (positionMs + 10_000).coerceAtMost(durationMs.coerceAtLeast(0))
                            positionMs = next
                            exoPlayerRef.value?.seekTo(next.toLong())
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Default.Forward10, contentDescription = "Forward 10s", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
