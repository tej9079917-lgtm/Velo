package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

data class RawYuvPreset(
    val label: String,
    val width: Int,
    val height: Int
) {
    val frameByteSize: Int get() = (width * height * 3) / 2
}

/**
 * Pure-Kotlin uncompressed raw YUV420p (I420) frame decoder for playing `.yuv` video files
 * directly inside Velo Pro Video Player without external native dependencies.
 */
class RawYuvFrameDecoder private constructor(
    private val raf: RandomAccessFile,
    private val tempCopy: File?,
    val fileSizeBytes: Long,
    initialPreset: RawYuvPreset
) : Closeable {

    var preset: RawYuvPreset = initialPreset
        private set

    val frameCount: Int
        get() {
            val frameSize = preset.frameByteSize.toLong().coerceAtLeast(1L)
            return (fileSizeBytes / frameSize).toInt().coerceAtLeast(1)
        }

    private var frameBytes = ByteArray(preset.frameByteSize)
    private var argbPixels = IntArray(preset.width * preset.height)

    @Synchronized
    fun updatePreset(newPreset: RawYuvPreset) {
        if (preset == newPreset) return
        preset = newPreset
        frameBytes = ByteArray(newPreset.frameByteSize)
        argbPixels = IntArray(newPreset.width * newPreset.height)
    }

    @Synchronized
    fun decodeFrame(frameIndex: Int): Bitmap? {
        val safeIdx = frameIndex.coerceIn(0, (frameCount - 1).coerceAtLeast(0))
        val w = preset.width
        val h = preset.height
        val frameSize = preset.frameByteSize
        val offset = safeIdx.toLong() * frameSize.toLong()
        if (offset < 0L || offset >= fileSizeBytes) return null

        return try {
            raf.seek(offset)
            var totalRead = 0
            while (totalRead < frameSize) {
                val read = raf.read(frameBytes, totalRead, frameSize - totalRead)
                if (read <= 0) break
                totalRead += read
            }
            if (totalRead < w * h) return null

            val yPlaneSize = w * h
            val uvPlaneSize = (w / 2) * (h / 2)
            val uOffset = yPlaneSize
            val vOffset = yPlaneSize + uvPlaneSize
            val halfW = w / 2

            var outIdx = 0
            for (row in 0 until h) {
                val yRowOffset = row * w
                val uvRowOffset = (row shr 1) * halfW
                for (col in 0 until w) {
                    val y = (frameBytes[yRowOffset + col].toInt() and 0xFF)
                    val uvIndex = uvRowOffset + (col shr 1)
                    val u = if (uOffset + uvIndex < totalRead) {
                        (frameBytes[uOffset + uvIndex].toInt() and 0xFF) - 128
                    } else {
                        0
                    }
                    val v = if (vOffset + uvIndex < totalRead) {
                        (frameBytes[vOffset + uvIndex].toInt() and 0xFF) - 128
                    } else {
                        0
                    }

                    // Fast integer BT.601 YUV -> RGB conversion
                    val c = (y - 16).coerceAtLeast(0)
                    val r = ((298 * c + 409 * v + 128) shr 8).coerceIn(0, 255)
                    val g = ((298 * c - 100 * u - 208 * v + 128) shr 8).coerceIn(0, 255)
                    val b = ((298 * c + 516 * u + 128) shr 8).coerceIn(0, 255)

                    argbPixels[outIdx++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }

            createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                setPixels(argbPixels, 0, w, 0, 0, w, h)
            }
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    override fun close() {
        try {
            raf.close()
        } catch (_: Exception) {
        }
        try {
            tempCopy?.delete()
        } catch (_: Exception) {
        }
    }

    companion object {
        val STANDARD_PRESETS: List<RawYuvPreset> = listOf(
            RawYuvPreset("176×144 (QCIF)", 176, 144),
            RawYuvPreset("320×240 (QVGA)", 320, 240),
            RawYuvPreset("352×288 (CIF)", 352, 288),
            RawYuvPreset("640×480 (VGA)", 640, 480),
            RawYuvPreset("1280×720 (720p)", 1280, 720),
            RawYuvPreset("1920×1080 (1080p)", 1920, 1080)
        )

        private val DIMENSIONS_REGEX = Regex("""(\d{3,4})\s*[xX×]\s*(\d{3,4})""")

        fun open(context: Context, source: String, titleHint: String = ""): RawYuvFrameDecoder? {
            return try {
                val (file, tempCopy) = resolveToFile(context, source) ?: return null
                val size = file.length()
                if (size <= 0L) {
                    tempCopy?.delete()
                    return null
                }
                val inferred = inferPreset(titleHint.ifBlank { source }, size)
                RawYuvFrameDecoder(
                    raf = RandomAccessFile(file, "r"),
                    tempCopy = tempCopy,
                    fileSizeBytes = size,
                    initialPreset = inferred
                )
            } catch (_: Exception) {
                null
            }
        }

        fun inferPreset(nameHint: String, fileSizeBytes: Long): RawYuvPreset {
            val match = DIMENSIONS_REGEX.find(nameHint)
            if (match != null) {
                val w = match.groupValues[1].toIntOrNull() ?: 0
                val h = match.groupValues[2].toIntOrNull() ?: 0
                if (w in 64..3840 && h in 64..2160 && w % 2 == 0 && h % 2 == 0) {
                    return RawYuvPreset("${w}×${h}", w, h)
                }
            }
            val lower = nameHint.lowercase(Locale.US)
            when {
                lower.contains("1080") || lower.contains("fhd") -> return STANDARD_PRESETS[5]
                lower.contains("720") -> return STANDARD_PRESETS[4]
                lower.contains("vga") || lower.contains("480") -> return STANDARD_PRESETS[3]
                lower.contains("qcif") -> return STANDARD_PRESETS[0]
                lower.contains("cif") -> return STANDARD_PRESETS[2]
                lower.contains("qvga") || lower.contains("240") -> return STANDARD_PRESETS[1]
            }
            // Prefer the largest standard preset whose exact frame size evenly divides fileSizeBytes
            val exact = STANDARD_PRESETS.asReversed().firstOrNull { preset ->
                val fsz = preset.frameByteSize.toLong()
                fileSizeBytes >= fsz && fileSizeBytes % fsz == 0L
            }
            if (exact != null) return exact

            return STANDARD_PRESETS.asReversed().firstOrNull { fileSizeBytes >= it.frameByteSize.toLong() }
                ?: STANDARD_PRESETS[1]
        }

        private fun resolveToFile(context: Context, source: String): Pair<File, File?>? {
            val trimmed = source.trim()
            if (trimmed.startsWith("content://")) {
                val uri: Uri = trimmed.toUri()
                val cacheFile = File(context.cacheDir, "velo_raw_yuv_${System.currentTimeMillis()}.yuv")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    cacheFile.outputStream().use { output ->
                        // Cap copy at 256 MB for safety on mobile RAM/storage
                        val buf = ByteArray(64 * 1024)
                        var copied = 0L
                        val maxBytes = 256L * 1024L * 1024L
                        while (copied < maxBytes) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            copied += read
                        }
                    }
                } ?: return null
                return cacheFile to cacheFile
            }
            val path = if (trimmed.startsWith("file://")) trimmed.toUri().path.orEmpty() else trimmed
            val direct = File(path)
            return if (direct.exists() && direct.isFile) direct to null else null
        }
    }
}
