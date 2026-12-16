package com.example.media

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import java.io.File
import java.util.Locale

data class ExoAudioTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val isSelected: Boolean
)

/**
 * Shared high-compatibility Jetpack Media3 ExoPlayer builder for Velo Video Player & Floating PiP.
 * Enables all built-in Media3 extractors (MP4/M4V/M4P, MOV/QT, MKV/Matroska, WebM, AVI,
 * MPEG-TS/MTS/M2TS, MPEG-PS/MPG/MPEG/M2V/VOB, FLV/F4V, 3GP/3G2, OGG/OGV, HLS, DASH)
 * plus cross-protocol HTTP redirects, local content/file URI handling, and automatic
 * hardware-to-software decoder fallback.
 */
object VeloExoPlayerFactory {

    private const val STREAM_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    @OptIn(UnstableApi::class)
    fun create(context: Context, isAudioOnly: Boolean): ExoPlayer {
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(STREAM_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)

        val dataSourceFactory = DefaultDataSource.Factory(context, httpDataSourceFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(if (isAudioOnly) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttrs, false)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    fun buildMediaItem(source: String): MediaItem {
        val trimmed = source.trim()
        val uri: Uri = when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("content://", ignoreCase = true) ||
                trimmed.startsWith("rtsp://", ignoreCase = true) -> trimmed.toUri()
            trimmed.startsWith("file://", ignoreCase = true) -> {
                val parsed = trimmed.toUri()
                val path = parsed.path
                if (!path.isNullOrBlank() && File(path).exists()) {
                    Uri.fromFile(File(path))
                } else {
                    parsed
                }
            }
            else -> Uri.fromFile(File(trimmed))
        }
        return MediaItem.fromUri(uri)
    }

    @OptIn(UnstableApi::class)
    fun inspectTracks(
        tracks: Tracks,
        sourceName: String,
        mimeHint: String? = null
    ): Pair<ActiveMediaStreamInfo, List<ExoAudioTrackOption>> {
        val inferred = VideoFormatRegistry.inferVideoFormat(sourceName, mimeHint.orEmpty())
        val containerSpec = VideoFormatRegistry.findContainerByExtension(VideoFormatRegistry.extractExtension(sourceName))
            ?: VideoFormatRegistry.findContainerByMime(mimeHint)
        val containerName = containerSpec?.name ?: inferred?.first ?: "Media Stream"
        val containerBadge = inferred?.first ?: containerSpec?.shortBadge ?: "MEDIA"

        var videoCodec: String? = null
        var audioCodec: String? = null
        var resolution: String? = null
        var frameRate: Float? = null
        var bitrateKbps: Int? = null
        val audioOptions = mutableListOf<ExoAudioTrackOption>()

        tracks.groups.forEachIndexed { groupIdx, group ->
            when (group.type) {
                C.TRACK_TYPE_VIDEO -> {
                    for (t in 0 until group.length) {
                        if (group.isTrackSelected(t) || videoCodec == null) {
                            val fmt = group.getTrackFormat(t)
                            videoCodec = VideoFormatRegistry.friendlyCodecLabel(fmt.sampleMimeType ?: fmt.codecs)
                            if (fmt.width > 0 && fmt.height > 0) {
                                resolution = "${fmt.width}×${fmt.height}"
                            }
                            if (fmt.frameRate > 0f) {
                                frameRate = fmt.frameRate
                            }
                            if (fmt.bitrate > 0) {
                                bitrateKbps = fmt.bitrate / 1000
                            }
                        }
                    }
                }
                C.TRACK_TYPE_AUDIO -> {
                    for (t in 0 until group.length) {
                        val fmt = group.getTrackFormat(t)
                        val codecName = VideoFormatRegistry.friendlyCodecLabel(fmt.sampleMimeType ?: fmt.codecs)
                        val lang = fmt.language?.uppercase(Locale.US)?.takeIf { it.isNotBlank() && it != "UND" }
                        val channels = when (fmt.channelCount) {
                            1 -> "Mono"
                            2 -> "Stereo"
                            6 -> "5.1"
                            8 -> "7.1"
                            else -> if (fmt.channelCount > 0) "${fmt.channelCount}ch" else ""
                        }
                        val label = buildString {
                            append(lang ?: "Track ${audioOptions.size + 1}")
                            append(" • $codecName")
                            if (channels.isNotBlank()) append(" ($channels)")
                        }
                        val selected = group.isTrackSelected(t)
                        if (selected || audioCodec == null) {
                            audioCodec = codecName
                        }
                        audioOptions.add(
                            ExoAudioTrackOption(
                                groupIndex = groupIdx,
                                trackIndex = t,
                                label = label,
                                isSelected = selected
                            )
                        )
                    }
                }
            }
        }

        val info = ActiveMediaStreamInfo(
            containerName = containerName,
            containerBadge = containerBadge,
            videoCodec = videoCodec,
            audioCodec = audioCodec,
            resolution = resolution,
            frameRateFps = frameRate,
            bitrateKbps = bitrateKbps,
            engineLabel = "Media3 ExoPlayer"
        )
        return info to audioOptions
    }

    @OptIn(UnstableApi::class)
    fun selectAudioTrack(player: ExoPlayer, option: ExoAudioTrackOption) {
        val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        val override = TrackSelectionOverride(group.mediaTrackGroup, listOf(option.trackIndex))
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(override)
            .build()
    }
}
