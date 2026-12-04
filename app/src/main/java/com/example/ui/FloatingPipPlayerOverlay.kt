package com.example.ui

import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.Surface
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
import androidx.core.net.toUri
import com.example.browser.VideoPlayerRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlin.math.roundToInt

enum class PipRemoteCommand {
    TOGGLE_PLAY_PAUSE,
    REWIND_10,
    FORWARD_10
}

/**
 * Draggable in-app Floating Picture-in-Picture mini-player shown when minimizing the Pro Player
 * or switching tabs while watching a video. Seamlessly expands back to full Pro Player or hands
 * off into Android system PiP mode.
 */
@Composable
fun FloatingPipPlayerOverlay(
    request: VideoPlayerRequest,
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

    val mpRef = remember { mutableStateOf<MediaPlayer?>(null) }
    val surfaceRef = remember { mutableStateOf<Surface?>(null) }

    LaunchedEffect(isPlaying, videoW, videoH) {
        onPlaybackStateChanged(isPlaying, videoW, videoH)
    }

    DisposableEffect(Unit) {
        onDispose { onPlaybackStateChanged(false, 16, 9) }
    }

    // Listen to Android system PiP RemoteAction controls
    LaunchedEffect(pipCommandFlow) {
        pipCommandFlow.collect { cmd ->
            val mp = mpRef.value ?: return@collect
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
                        val next = (mp.currentPosition - 10_000).coerceAtLeast(0)
                        mp.seekTo(next)
                        positionMs = next
                    }
                    PipRemoteCommand.FORWARD_10 -> {
                        val max = mp.duration.coerceAtLeast(0)
                        val next = (mp.currentPosition + 10_000).coerceAtMost(max)
                        mp.seekTo(next)
                        positionMs = next
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    DisposableEffect(request.primarySource) {
        val src = request.primarySource.trim()
        if (src.isEmpty()) {
            onDispose { }
        } else {
            val mp = MediaPlayer()
            mpRef.value = mp
            isPrepared = false
            isPlaying = false
            try {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                if (src.startsWith("content://") || src.startsWith("file://")) {
                    mp.setDataSource(context, src.toUri())
                } else {
                    mp.setDataSource(src)
                }
                surfaceRef.value?.let { surf ->
                    if (surf.isValid) mp.setSurface(surf)
                }
                mp.setOnPreparedListener { player ->
                    isPrepared = true
                    durationMs = player.duration.coerceAtLeast(0)
                    if (player.videoWidth > 0 && player.videoHeight > 0) {
                        videoW = player.videoWidth
                        videoH = player.videoHeight
                    }
                    if (request.initialPositionMs > 0) {
                        try {
                            player.seekTo(request.initialPositionMs)
                        } catch (_: Exception) {
                        }
                    }
                    player.start()
                    isPlaying = true
                }
                mp.setOnVideoSizeChangedListener { _, w, h ->
                    if (w > 0 && h > 0) {
                        videoW = w
                        videoH = h
                    }
                }
                mp.setOnCompletionListener { isPlaying = false }
                mp.setOnErrorListener { _, _, _ ->
                    isPlaying = false
                    true
                }
                mp.prepareAsync()
            } catch (_: Exception) {
            }
            onDispose {
                try {
                    if (mp.isPlaying) mp.stop()
                    mp.reset()
                    mp.release()
                } catch (_: Exception) {
                }
                if (mpRef.value === mp) mpRef.value = null
            }
        }
    }

    LaunchedEffect(isPrepared, isPlaying) {
        while (isPrepared && isPlaying) {
            try {
                mpRef.value?.let { positionMs = it.currentPosition.coerceAtLeast(0) }
            } catch (_: Exception) {
            }
            delay(500L)
        }
    }

    if (isInSystemPipMode) {
        // When Android OS PiP mode is active, fill the entire small system PiP window cleanly!
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                val surf = Surface(st)
                                surfaceRef.value = surf
                                try {
                                    mpRef.value?.setSurface(surf)
                                } catch (_: Exception) {
                                }
                            }
                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                try { mpRef.value?.setSurface(null) } catch (_: Exception) {}
                                surfaceRef.value?.release()
                                surfaceRef.value = null
                                return true
                            }
                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                        }
                    }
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
                // Video viewport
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
                            TextureView(ctx).apply {
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                        val surf = Surface(st)
                                        surfaceRef.value = surf
                                        try {
                                            mpRef.value?.setSurface(surf)
                                        } catch (_: Exception) {
                                        }
                                    }
                                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                        try { mpRef.value?.setSurface(null) } catch (_: Exception) {}
                                        surfaceRef.value?.release()
                                        surfaceRef.value = null
                                        return true
                                    }
                                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    if (!isPrepared) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }

                    // Top floating title & expand/close actions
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

                // Thin progress strip
                if (durationMs > 0) {
                    LinearProgressIndicator(
                        progress = { (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Compact transport row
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
                            try { mpRef.value?.seekTo(next) } catch (_: Exception) {}
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Default.Replay10, contentDescription = "Rewind 10s", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = {
                            val mp = mpRef.value ?: return@IconButton
                            try {
                                if (isPlaying) {
                                    mp.pause()
                                    isPlaying = false
                                } else {
                                    mp.start()
                                    isPlaying = true
                                }
                            } catch (_: Exception) {}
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
                            try { mpRef.value?.seekTo(next) } catch (_: Exception) {}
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
