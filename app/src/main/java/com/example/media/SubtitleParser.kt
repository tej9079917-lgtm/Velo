package com.example.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

enum class SubtitleStylePreset(
    val label: String,
    val textColorHex: Long,
    val backgroundAlpha: Float
) {
    CLASSIC("Classic White", 0xFFFFFFFF, 0.72f),
    YELLOW_CINEMA("Cinema Gold", 0xFFFFE066, 0.70f),
    HIGH_CONTRAST("High Contrast", 0xFFFFFFFF, 0.92f),
    CLEAN_OVERLAY("Clean Outline", 0xFFF8FAFC, 0.35f)
}

/**
 * Parses SubRip (.srt) and WebVTT (.vtt) subtitle tracks and performs live time-offset cue lookups.
 */
object SubtitleParser {

    private val TIME_LINE_REGEX = Regex(
        """(\d{1,2}:)?\d{2}:\d{2}[.,]\d{1,3}\s*-->\s*(\d{1,2}:)?\d{2}:\d{2}[.,]\d{1,3}"""
    )
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val ASS_TAG_REGEX = Regex("""\{\\[^}]+\}""")

    suspend fun loadFromUri(context: Context, uri: Uri): Result<Pair<String, List<SubtitleCue>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val displayName = resolveDisplayName(context, uri)
                val text = context.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.bufferedReader(Charsets.UTF_8).readText()
                } ?: throw IllegalStateException("Unable to read subtitle file.")
                val cues = parse(text)
                if (cues.isEmpty()) {
                    throw IllegalArgumentException("No valid SRT or VTT subtitle cues found in $displayName.")
                }
                displayName to cues
            }
        }

    fun parse(rawContent: String): List<SubtitleCue> {
        val normalized = rawContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val blocks = normalized.split(Regex("""\n{2,}"""))
        val cues = ArrayList<SubtitleCue>(blocks.size)

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            val firstUpper = lines[0].uppercase()
            if (firstUpper.startsWith("WEBVTT") || firstUpper.startsWith("NOTE") || firstUpper.startsWith("STYLE") || firstUpper.startsWith("REGION")) {
                continue
            }

            val timeIdx = lines.indexOfFirst { TIME_LINE_REGEX.containsMatchIn(it) }
            if (timeIdx < 0) continue

            val timeLine = lines[timeIdx]
            val parts = timeLine.split("-->")
            if (parts.size < 2) continue

            val startMs = parseTimestampMs(parts[0].trim()) ?: continue
            val endToken = parts[1].trim().substringBefore(' ').substringBefore('\t')
            val endMs = parseTimestampMs(endToken) ?: continue
            if (endMs <= startMs) continue

            val captionLines = lines.drop(timeIdx + 1)
            if (captionLines.isEmpty()) continue

            val cleaned = captionLines
                .joinToString("\n") { line ->
                    line
                        .replace(HTML_TAG_REGEX, "")
                        .replace(ASS_TAG_REGEX, "")
                        .replace("&nbsp;", " ")
                        .replace("&amp;", "&")
                        .replace("&lt;", "<")
                        .replace("&gt;", ">")
                        .replace("&quot;", "\"")
                        .trim()
                }
                .trim()

            if (cleaned.isNotEmpty()) {
                cues.add(SubtitleCue(startMs = startMs, endMs = endMs, text = cleaned))
            }
        }

        return cues.sortedBy { it.startMs }
    }

    fun activeCueAt(cues: List<SubtitleCue>, positionMs: Long, offsetMs: Long = 0L): String? {
        if (cues.isEmpty()) return null
        val adjusted = (positionMs + offsetMs).coerceAtLeast(0L)
        val matched = cues.filter { adjusted in it.startMs..it.endMs }
        if (matched.isEmpty()) return null
        return matched.joinToString("\n") { it.text }
    }

    private fun parseTimestampMs(raw: String): Long? {
        val clean = raw.trim().replace(',', '.')
        val segments = clean.split(':')
        return try {
            when (segments.size) {
                3 -> {
                    val h = segments[0].toLong()
                    val m = segments[1].toLong()
                    val secParts = segments[2].split('.')
                    val s = secParts[0].toLong()
                    val ms = padMillis(secParts.getOrNull(1).orEmpty())
                    ((h * 3600L) + (m * 60L) + s) * 1000L + ms
                }
                2 -> {
                    val m = segments[0].toLong()
                    val secParts = segments[1].split('.')
                    val s = secParts[0].toLong()
                    val ms = padMillis(secParts.getOrNull(1).orEmpty())
                    ((m * 60L) + s) * 1000L + ms
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun padMillis(rawMs: String): Long {
        if (rawMs.isEmpty()) return 0L
        val digits = rawMs.filter { it.isDigit() }
        if (digits.isEmpty()) return 0L
        return when (digits.length) {
            1 -> digits.toLong() * 100L
            2 -> digits.toLong() * 10L
            else -> digits.take(3).toLong()
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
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
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "subtitles.srt" } ?: "subtitles.srt"
    }
}
