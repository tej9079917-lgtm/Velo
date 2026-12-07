package com.example.media

import android.media.MediaCodecList
import android.os.Build
import java.util.Locale

enum class VideoPlaybackEngineMode(val label: String) {
    MEDIA3_NATIVE("Media3 Native"),
    RAW_YUV_SOFTWARE("Raw YUV Engine"),
    COMPAT_FALLBACK("Compat + External Fallback")
}

data class VideoContainerSpec(
    val id: String,
    val name: String,
    val extensions: List<String>,
    val primaryMime: String,
    val alternateMimes: List<String>,
    val shortBadge: String,
    val description: String,
    val engineMode: VideoPlaybackEngineMode
)

data class VideoCodecSpec(
    val id: String,
    val name: String,
    val mimeTypes: List<String>,
    val description: String
)

enum class CodecDeviceSupport(val label: String) {
    HARDWARE("Hardware Accel"),
    SOFTWARE("Software Codec"),
    CONTAINER_OR_EXTERNAL("Container / External")
}

data class CodecProbeResult(
    val spec: VideoCodecSpec,
    val support: CodecDeviceSupport,
    val decoderName: String?
)

data class ActiveMediaStreamInfo(
    val containerName: String,
    val containerBadge: String,
    val videoCodec: String?,
    val audioCodec: String?,
    val resolution: String?,
    val frameRateFps: Float?,
    val bitrateKbps: Int?,
    val engineLabel: String
)

/**
 * Complete video container & codec registry for Velo Pro Video Player.
 * Covers all 14 standard, broadcast, legacy, and raw container families (29 file extensions)
 * plus live device MediaCodecList probing for H.264/AVC, H.265/HEVC, AV1, VP8/VP9,
 * MPEG-2, MPEG-4 Part 2 / DivX, CineForm, and ProRes.
 */
object VideoFormatRegistry {

    val containers: List<VideoContainerSpec> = listOf(
        VideoContainerSpec(
            id = "mp4",
            name = "MP4",
            extensions = listOf("mp4", "m4v", "m4p"),
            primaryMime = "video/mp4",
            alternateMimes = listOf("video/x-m4v", "application/mp4"),
            shortBadge = "MP4",
            description = "Universal standard for web, mobile, and TV playback with strong compression.",
            engineMode = VideoPlaybackEngineMode.MEDIA3_NATIVE
        ),
        VideoContainerSpec(
            id = "mov",
            name = "MOV / QuickTime",
            extensions = listOf("mov", "qt"),
            primaryMime = "video/quicktime",
            alternateMimes = listOf("video/x-quicktime"),
            shortBadge = "MOV",
            description = "Apple QuickTime container popular in editing and production workflows.",
            engineMode = VideoPlaybackEngineMode.MEDIA3_NATIVE
        ),
        VideoContainerSpec(
            id = "mkv",
            name = "MKV / Matroska",
            extensions = listOf("mkv"),
            primaryMime = "video/x-matroska",
            alternateMimes = listOf("video/matroska"),
            shortBadge = "MKV",
            description = "Flexible open-source container supporting multiple audio tracks, subtitles, and chapters.",
            engineMode = VideoPlaybackEngineMode.MEDIA3_NATIVE
        ),
        VideoContainerSpec(
            id = "webm",
            name = "WebM",
            extensions = listOf("webm"),
            primaryMime = "video/webm",
            alternateMimes = emptyList(),
            shortBadge = "WEBM",
            description = "Royalty-free HTML5 web video container commonly paired with VP8, VP9, or AV1.",
            engineMode = VideoPlaybackEngineMode.MEDIA3_NATIVE
        ),
        VideoContainerSpec(
            id = "avi",
            name = "AVI",
            extensions = listOf("avi"),
            primaryMime = "video/x-msvideo",
            alternateMimes = listOf("video/avi", "video/msvideo"),
            shortBadge = "AVI",
            description = "Classic Microsoft RIFF container with wide historical compatibility.",
            engineMode = VideoPlaybackEngineMode.MEDIA3_NATIVE
        ),
        VideoContainerSpec(
            id = "wmv",
            name = "WMV / ASF",
            extensions = listOf("wmv", "asf"),
            primaryMime = "video/x-ms-wmv",
            alternateMimes = listOf("video/x-ms-asf", "application/vnd.ms-asf"),
            shortBadge = "WMV",
            description = "Microsoft Windows Media & Advanced Systems Format for desktop playback and streaming.",
            engineMode = VideoPlaybackEngineMode.COMPAT_FALLBACK
        ),
        VideoContainerSpec(
            id = "mpeg",
            name = "MPEG-1 / MPEG-2 / Transport Streams",
            extensions = listOf("mpg", "mpeg", "m2v", "mts", "m2ts", "ts", "vob"),
            primaryMime = "video/mp2t",
            alternateMimes = listOf("video/mpeg", "video/mpeg2", "video/dvd", "video/m2ts"),
            shortBadge = "MPEG/TS",
            description = "Broadcast TV, DVD (.vob), Blu-ray/AVCHD camcorders (.mts/.m2ts), and MPEG streams.",
            engineMode = VideoPlaybackEngineMode.MEDIA3_NATIVE
        ),
        VideoContainerSpec(
            id = "mxf",
            name = "MXF",
            extensions = listOf("mxf"),
            primaryMime = "application/mxf",
            alternateMimes = listOf("video/mxf"),
            shortBadge = "MXF",
            description = "Professional broadcast & post-production Material Exchange Format with rich metadata.",
            engineMode = VideoPlaybackEngineMode.COMPAT_FALLBACK
        ),
        VideoContainerSpec(
            id = "flv",
            name = "FLV / F4V / SWF",
            extensions = listOf("flv", "f4v", "swf"),
            primaryMime = "video/x-flv",
            alternateMimes = listOf("video/x-f4v", "application/x-shockwave-flash"),
            shortBadge = "FLV",
            description = "Flash-era streaming video (.flv/.f4v) and legacy animation (.swf) formats.",
            engineMode = VideoPlaybackEngineMode.MEDIA3_NATIVE
        ),
        VideoContainerSpec(
            id = "3gp",
            name = "3GP / 3G2",
            extensions = listOf("3gp", "3g2"),
            primaryMime = "video/3gpp",
            alternateMimes = listOf("video/3gpp2"),
            shortBadge = "3GP",
            description = "3GPP and 3GPP2 mobile multimedia containers.",
            engineMode = VideoPlaybackEngineMode.MEDIA3_NATIVE
        ),
        VideoContainerSpec(
            id = "ogg",
            name = "OGG / OGV",
            extensions = listOf("ogv", "ogg"),
            primaryMime = "video/ogg",
            alternateMimes = listOf("application/ogg"),
            shortBadge = "OGV",
            description = "Open-source Xiph container supporting Theora/VP8 video and Vorbis/Opus audio.",
            engineMode = VideoPlaybackEngineMode.MEDIA3_NATIVE
        ),
        VideoContainerSpec(
            id = "rm",
            name = "RM / RealMedia",
            extensions = listOf("rm"),
            primaryMime = "application/vnd.rn-realmedia",
            alternateMimes = listOf("video/vnd.rn-realvideo"),
            shortBadge = "RM",
            description = "Legacy RealNetworks RealMedia streaming container.",
            engineMode = VideoPlaybackEngineMode.COMPAT_FALLBACK
        ),
        VideoContainerSpec(
            id = "amv",
            name = "AMV",
            extensions = listOf("amv"),
            primaryMime = "video/x-amv",
            alternateMimes = emptyList(),
            shortBadge = "AMV",
            description = "Proprietary compressed video format used on portable media players.",
            engineMode = VideoPlaybackEngineMode.COMPAT_FALLBACK
        ),
        VideoContainerSpec(
            id = "yuv",
            name = "YUV / Raw Video",
            extensions = listOf("yuv"),
            primaryMime = "video/x-raw-yuv",
            alternateMimes = listOf("video/raw"),
            shortBadge = "YUV",
            description = "Uncompressed raw planar YUV420p video frame stream decoded directly in Velo.",
            engineMode = VideoPlaybackEngineMode.RAW_YUV_SOFTWARE
        )
    )

    val codecs: List<VideoCodecSpec> = listOf(
        VideoCodecSpec(
            id = "h264",
            name = "H.264 / AVC",
            mimeTypes = listOf("video/avc"),
            description = "Most widely supported codec across web, mobile, and hardware players."
        ),
        VideoCodecSpec(
            id = "h265",
            name = "H.265 / HEVC",
            mimeTypes = listOf("video/hevc"),
            description = "High-efficiency successor to H.264, widely used for 4K and HDR video."
        ),
        VideoCodecSpec(
            id = "av1",
            name = "AV1",
            mimeTypes = listOf("video/av01"),
            description = "Modern royalty-free codec delivering high compression for streaming."
        ),
        VideoCodecSpec(
            id = "vp8",
            name = "VP8",
            mimeTypes = listOf("video/x-vnd.on2.vp8"),
            description = "Open-source Google video codec commonly paired with WebM and WebRTC."
        ),
        VideoCodecSpec(
            id = "vp9",
            name = "VP9",
            mimeTypes = listOf("video/x-vnd.on2.vp9"),
            description = "High-efficiency open-source Google codec used for 4K/HDR WebM streaming."
        ),
        VideoCodecSpec(
            id = "mpeg2",
            name = "MPEG-2",
            mimeTypes = listOf("video/mpeg2"),
            description = "Broadcast TV, DVD (.vob), and AVCHD/Blu-ray transport stream video codec."
        ),
        VideoCodecSpec(
            id = "mpeg4_divx",
            name = "MPEG-4 Part 2 / DivX",
            mimeTypes = listOf("video/mp4v-es", "video/divx", "video/xvid"),
            description = "Legacy MPEG-4 Visual, DivX, and Xvid streams common in AVI and MP4 files."
        ),
        VideoCodecSpec(
            id = "cineform",
            name = "CineForm",
            mimeTypes = listOf("video/cineform", "video/cfhd"),
            description = "GoPro/SMPTE wavelet intermediate editing codec used in MOV/AVI/MXF."
        ),
        VideoCodecSpec(
            id = "prores",
            name = "Apple ProRes",
            mimeTypes = listOf("video/prores", "video/apcn", "video/apch", "video/apcs"),
            description = "Apple intermediate post-production codec used in MOV and MXF workflows."
        )
    )

    private val extToContainer: Map<String, VideoContainerSpec> = buildMap {
        containers.forEach { spec ->
            spec.extensions.forEach { ext -> put(ext.lowercase(Locale.US), spec) }
        }
    }

    private val mimeToContainer: Map<String, VideoContainerSpec> = buildMap {
        containers.forEach { spec ->
            put(spec.primaryMime.lowercase(Locale.US), spec)
            spec.alternateMimes.forEach { mime -> put(mime.lowercase(Locale.US), spec) }
        }
    }

    /** Every supported video file extension (without leading dot), including adaptive manifests. */
    val allVideoExtensions: Set<String> = extToContainer.keys + setOf("m3u8", "mpd")

    /** Pure video extensions (excluding `.ogg` which can be audio-only unless context indicates video). */
    val unambiguousVideoExtensions: Set<String> = allVideoExtensions - setOf("ogg")

    val allAudioExtensions: Set<String> = setOf("mp3", "m4a", "aac", "wav", "flac", "opus", "ogg", "wma")

    val allVideoFormatBadges: Set<String> = buildSet {
        containers.forEach { spec ->
            add(spec.shortBadge.uppercase(Locale.US))
            spec.extensions.forEach { ext -> add(ext.uppercase(Locale.US)) }
        }
        addAll(listOf("HLS", "HLS/TS", "HLS/MP4", "DASH", "VIDEO", "MPEG", "MPEG/TS"))
    }

    /** Cached runtime device decoder capability table. */
    val deviceCodecProbe: List<CodecProbeResult> by lazy { probeDeviceCodecs() }

    fun extractExtension(nameOrUrl: String): String {
        val clean = nameOrUrl
            .trim()
            .substringBefore('?')
            .substringBefore('#')
            .lowercase(Locale.US)
        val lastSlash = clean.lastIndexOf('/')
        val segment = if (lastSlash >= 0) clean.substring(lastSlash + 1) else clean
        val dot = segment.lastIndexOf('.')
        return if (dot in 0 until segment.length - 1) segment.substring(dot + 1) else ""
    }

    fun findContainerByExtension(ext: String): VideoContainerSpec? =
        extToContainer[ext.trim().trimStart('.').lowercase(Locale.US)]

    fun findContainerByMime(mime: String?): VideoContainerSpec? {
        val clean = mime?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        if (clean.isEmpty()) return null
        return mimeToContainer[clean]
    }

    fun isRawYuvSource(nameOrUrl: String, mime: String? = null): Boolean {
        val ext = extractExtension(nameOrUrl)
        val lowerMime = mime?.lowercase(Locale.US).orEmpty()
        return ext == "yuv" || lowerMime == "video/x-raw-yuv" || lowerMime == "video/raw"
    }

    fun isVideoSource(nameOrUrl: String, mime: String? = null): Boolean {
        val cleanMime = mime?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        if (cleanMime.startsWith("video/")) return true
        if (cleanMime == "application/mxf" ||
            cleanMime == "application/vnd.rn-realmedia" ||
            cleanMime == "application/x-shockwave-flash" ||
            cleanMime == "application/vnd.ms-asf" ||
            cleanMime == "application/vnd.apple.mpegurl" ||
            cleanMime == "application/x-mpegurl" ||
            cleanMime == "application/dash+xml"
        ) {
            return true
        }
        val ext = extractExtension(nameOrUrl)
        if (ext in unambiguousVideoExtensions) return true
        val lowerUrl = nameOrUrl.lowercase(Locale.US)
        return lowerUrl.contains("playlist.m3u8") ||
            lowerUrl.contains("master.m3u8") ||
            lowerUrl.contains("manifest.m3u8") ||
            lowerUrl.contains("mime=video")
    }

    fun isVideoFormatBadge(formatLabel: String): Boolean =
        formatLabel.trim().uppercase(Locale.US) in allVideoFormatBadges

    fun inferVideoFormat(urlOrName: String, contentType: String = ""): Triple<String, String, String>? {
        val lowerUrl = urlOrName.lowercase(Locale.US)
        val ext = extractExtension(urlOrName)
        val cleanMime = contentType.substringBefore(';').trim().lowercase(Locale.US)

        if (ext == "m3u8" || lowerUrl.contains(".m3u8") || cleanMime.contains("mpegurl")) {
            return Triple("HLS", "application/vnd.apple.mpegurl", "m3u8")
        }
        if (ext == "mpd" || lowerUrl.contains(".mpd") || cleanMime == "application/dash+xml") {
            return Triple("DASH", "application/dash+xml", "mpd")
        }

        // Exact extension match takes precedence (except .ogg which may be audio/ogg)
        val byExt = extToContainer[ext]
        if (byExt != null && !(ext == "ogg" && cleanMime.startsWith("audio/"))) {
            val mimeOut = when (ext) {
                "mpg", "mpeg", "m2v" -> "video/mpeg"
                "vob" -> "video/mpeg"
                "mts", "m2ts", "ts" -> "video/mp2t"
                "asf" -> "video/x-ms-asf"
                "f4v" -> "video/x-f4v"
                "swf" -> "application/x-shockwave-flash"
                "3g2" -> "video/3gpp2"
                else -> byExt.primaryMime
            }
            val labelOut = ext.uppercase(Locale.US)
            return Triple(labelOut, mimeOut, ext)
        }

        // MIME fallback
        val byMime = mimeToContainer[cleanMime]
        if (byMime != null) {
            return Triple(byMime.shortBadge, byMime.primaryMime, byMime.extensions.first())
        }

        if (cleanMime.startsWith("video/")) {
            return Triple("MP4", cleanMime, "mp4")
        }
        return null
    }

    fun friendlyCodecLabel(mimeType: String?): String {
        val m = mimeType?.lowercase(Locale.US).orEmpty()
        return when {
            m.contains("avc") || m.contains("h264") -> "H.264 / AVC"
            m.contains("hevc") || m.contains("h265") -> "H.265 / HEVC"
            m.contains("av01") || m.contains("av1") -> "AV1"
            m.contains("vp9") -> "VP9"
            m.contains("vp8") -> "VP8"
            m.contains("mpeg2") -> "MPEG-2"
            m.contains("mp4v") -> "MPEG-4 Part 2"
            m.contains("divx") || m.contains("xvid") -> "DivX / MPEG-4"
            m.contains("cineform") || m.contains("cfhd") -> "CineForm"
            m.contains("prores") || m.contains("apcn") || m.contains("apch") -> "Apple ProRes"
            m.contains("theora") -> "Theora"
            m.contains("wmv") || m.contains("vc1") -> "WMV / VC-1"
            m.contains("mp4a") || m.contains("aac") -> "AAC"
            m.contains("mpeg") && m.startsWith("audio/") -> "MP3"
            m.contains("opus") -> "Opus"
            m.contains("vorbis") -> "Vorbis"
            m.contains("ac3") || m.contains("ac-3") -> "Dolby AC-3"
            m.contains("eac3") || m.contains("e-ac-3") -> "Dolby E-AC-3"
            m.contains("flac") -> "FLAC"
            m.contains("raw") -> "Raw PCM / YUV"
            m.isBlank() -> "Auto"
            else -> m.substringAfter('/').uppercase(Locale.US)
        }
    }

    private fun probeDeviceCodecs(): List<CodecProbeResult> {
        val allDecoders = try {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter { !it.isEncoder }
        } catch (_: Exception) {
            emptyList()
        }

        return codecs.map { spec ->
            var bestHardware: String? = null
            var bestSoftware: String? = null
            for (info in allDecoders) {
                val supportedTypes = try {
                    info.supportedTypes
                } catch (_: Exception) {
                    emptyArray()
                }
                val matches = supportedTypes.any { t ->
                    spec.mimeTypes.any { wanted -> t.equals(wanted, ignoreCase = true) }
                }
                if (!matches) continue

                val isHw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.isHardwareAccelerated
                } else {
                    val lowerName = info.name.lowercase(Locale.US)
                    !lowerName.startsWith("omx.google.") &&
                        !lowerName.startsWith("c2.android.") &&
                        !lowerName.contains(".sw.")
                }
                if (isHw) {
                    if (bestHardware == null) bestHardware = info.name
                } else {
                    if (bestSoftware == null) bestSoftware = info.name
                }
            }
            when {
                bestHardware != null -> CodecProbeResult(spec, CodecDeviceSupport.HARDWARE, bestHardware)
                bestSoftware != null -> CodecProbeResult(spec, CodecDeviceSupport.SOFTWARE, bestSoftware)
                else -> CodecProbeResult(spec, CodecDeviceSupport.CONTAINER_OR_EXTERNAL, null)
            }
        }
    }
}
