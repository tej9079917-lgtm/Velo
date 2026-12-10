package com.example.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

data class TranslationLanguageOption(
    val code: String,
    val displayName: String,
    val nativeLabel: String
)

data class PageTextSegment(
    val id: Int,
    val text: String
)

data class TranslatedBatchResult(
    val detectedSourceLanguage: String,
    val translations: Map<Int, String>
)

/**
 * In-browser Gemini AI webpage translator backed by Firebase AI Logic (`Firebase.ai`).
 * Uses primary `gemini-4-hydrogen` (ThinkingLevel.LOW) with automatic split-timeout failover
 * to `gemini-3.5-flash-lite` (ThinkingLevel.MINIMAL) and strict structured JSON output via `Schema.obj`.
 */
class GeminiPageTranslator {

    companion object {
        private const val TAG = "GeminiPageTranslator"
        private const val PRIMARY_MODEL = "gemini-4-hydrogen"
        private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded"
        )

        val SUPPORTED_LANGUAGES: List<TranslationLanguageOption> = listOf(
            TranslationLanguageOption("en", "English", "English"),
            TranslationLanguageOption("es", "Spanish", "Español"),
            TranslationLanguageOption("fr", "French", "Français"),
            TranslationLanguageOption("de", "German", "Deutsch"),
            TranslationLanguageOption("hi", "Hindi", "हिन्दी"),
            TranslationLanguageOption("te", "Telugu", "తెలుగు"),
            TranslationLanguageOption("ta", "Tamil", "தமிழ்"),
            TranslationLanguageOption("ja", "Japanese", "日本語"),
            TranslationLanguageOption("ko", "Korean", "한국어"),
            TranslationLanguageOption("zh", "Chinese (Simplified)", "中文"),
            TranslationLanguageOption("ar", "Arabic", "العربية"),
            TranslationLanguageOption("pt", "Portuguese", "Português"),
            TranslationLanguageOption("it", "Italian", "Italiano"),
            TranslationLanguageOption("ru", "Russian", "Русский"),
            TranslationLanguageOption("tr", "Turkish", "Türkçe"),
            TranslationLanguageOption("vi", "Vietnamese", "Tiếng Việt")
        )

        fun findLanguage(code: String): TranslationLanguageOption =
            SUPPORTED_LANGUAGES.firstOrNull { it.code.equals(code, ignoreCase = true) }
                ?: SUPPORTED_LANGUAGES.first()
    }

    private val translationResponseSchema: Schema = Schema.obj(
        properties = mapOf(
            "detectedLanguage" to Schema.string(
                description = "Human-readable name of the primary source language detected in the input segments, e.g. Japanese, Spanish, French, English."
            ),
            "items" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "id" to Schema.integer(description = "Exact segment id matching the input"),
                        "text" to Schema.string(description = "Natural, accurate translation in the requested target language")
                    )
                ),
                description = "Translated segments in the same order with matching integer IDs"
            )
        )
    )

    private val systemPrompt = content {
        text(
            "You are a fast, accurate webpage translator embedded in a web browser. " +
                "Translate each provided webpage text segment naturally into the requested target language. " +
                "Preserve numbers, URLs, brand names, emails, leading/trailing punctuation, and concise UI labels. " +
                "Return every input id with its translated text inside the JSON schema."
        )
    }

    private fun buildModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = systemPrompt,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = translationResponseSchema
                maxOutputTokens = 8192
                temperature = 0.2f
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryModel: GenerativeModel by lazy {
        buildModel(PRIMARY_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackModel: GenerativeModel by lazy {
        buildModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL)
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over to $FALLBACK_MODEL", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing over to $FALLBACK_MODEL", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    /**
     * Translates a batch of extracted DOM text segments into [targetLanguage] using streaming structured JSON.
     */
    suspend fun translateBatch(
        segments: List<PageTextSegment>,
        targetLanguage: TranslationLanguageOption,
        pageTitle: String
    ): TranslatedBatchResult {
        if (segments.isEmpty()) {
            return TranslatedBatchResult("Auto", emptyMap())
        }

        val inputArray = JSONArray()
        segments.forEach { seg ->
            inputArray.put(
                JSONObject().apply {
                    put("id", seg.id)
                    put("text", seg.text)
                }
            )
        }

        val prompt = buildString {
            append("Target language: ")
            append(targetLanguage.displayName)
            append(" (code: ")
            append(targetLanguage.code)
            append(")\n")
            if (pageTitle.isNotBlank()) {
                append("Webpage context title: ")
                append(pageTitle.take(140))
                append("\n")
            }
            append("Translate every item's text into ")
            append(targetLanguage.displayName)
            append(". If a segment is already in ")
            append(targetLanguage.displayName)
            append(", keep it natural and clean.\nSegments JSON:\n")
            append(inputArray.toString())
        }

        val rawJson = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Gemini returned an empty translation response.")
        }

        val parsed = JSONObject(rawJson)
        val detected = parsed.optString("detectedLanguage", "Auto").trim().ifBlank { "Auto" }
        val items = parsed.optJSONArray("items") ?: JSONArray()
        val mapped = LinkedHashMap<Int, String>(items.length())
        for (i in 0 until items.length()) {
            val obj = items.optJSONObject(i) ?: continue
            val id = obj.optInt("id", -1)
            val text = obj.optString("text", "")
            if (id >= 0 && text.isNotBlank()) {
                mapped[id] = text
            }
        }
        return TranslatedBatchResult(
            detectedSourceLanguage = detected,
            translations = mapped
        )
    }
}
