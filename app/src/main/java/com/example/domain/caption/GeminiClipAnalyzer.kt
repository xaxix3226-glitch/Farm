package com.example.domain.caption

import com.example.domain.GeminiModels
import com.example.domain.model.SuggestedEmoji
import com.example.domain.model.Word
import com.example.util.ApiKeyErrorFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class GeminiClipAnalysisResult(
    val hooks: List<String>,
    val highlightWordIndices: Set<Int>,
    val emojis: List<SuggestedEmoji>,
    val hooksErrorMessage: String? = null
)

sealed class GeminiAnalysisOutcome {
    data class Success(val result: GeminiClipAnalysisResult) : GeminiAnalysisOutcome()
    data class MissingKey(val message: String = "Add your Gemini API key in Settings") : GeminiAnalysisOutcome()
    data class Error(
        val message: String,
        val isInvalidKey: Boolean = false,
        val isOffline: Boolean = false,
        val isQuotaExceeded: Boolean = false,
        val retryDelayMs: Long? = null,
        val isTimedOut: Boolean = false,
        val isTooShort: Boolean = false
    ) : GeminiAnalysisOutcome()
}

sealed class ApiKeyTestResult {
    data object Success : ApiKeyTestResult()
    data class Failure(val errorMessage: String) : ApiKeyTestResult()
}

sealed class GeminiModelTestResult {
    data class Working(val modelId: String) : GeminiModelTestResult()
    data class Failure(val message: String, val modelId: String? = null) : GeminiModelTestResult()
}

class InvalidGeminiKeyException(message: String) : IllegalStateException(message)
class GeminiQuotaException(message: String, val retryDelayMs: Long? = null) : IllegalStateException(message)
class GeminiTimeoutException(message: String = "Request timed out") : IllegalStateException(message)
class MalformedGeminiJsonException(message: String) : IllegalStateException(message)
class OfflineGeminiException(message: String = "No internet") : IllegalStateException(message)

/**
 * Text-only Gemini analyzer (one request per clip after transcription completes).
 * Sends ONLY the clip transcript text with word timestamps (no video), parses JSON safely,
 * skips clips with fewer than 5 words, discards hooks > 12 words or in the wrong language,
 * stops at 30s timeout, never loops on 429 quota limits, enforces 2-second minimum spacing
 * between emojis, and retries once on malformed JSON / transient server failure.
 */
class GeminiClipAnalyzer(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val endpointUrl: String = DEFAULT_ENDPOINT_URL,
    private val isOnlineProvider: () -> Boolean = { true }
) {

    fun isDefaultRemoteEndpoint(): Boolean = endpointUrl == DEFAULT_ENDPOINT_URL

    suspend fun testApiKey(apiKey: String): ApiKeyTestResult = withContext(Dispatchers.IO) {
        val cleanKey = ApiKeyErrorFormatter.normalizePastedApiKey(apiKey)
        if (cleanKey.isEmpty()) {
            return@withContext ApiKeyTestResult.Failure("API key is empty.")
        }
        if (!isOnlineProvider()) {
            return@withContext ApiKeyTestResult.Failure("No internet connection")
        }
        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", "Reply with OK"))
                    )
                )
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("maxOutputTokens", 8)
                    .put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            )

        return@withContext try {
            executeGeminiPost(cleanKey, payload)
            ApiKeyTestResult.Success
        } catch (ce: CancellationException) {
            throw ce
        } catch (oe: OfflineGeminiException) {
            ApiKeyTestResult.Failure("No internet connection")
        } catch (e: Exception) {
            val rawMsg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Key verification failed."
            ApiKeyTestResult.Failure(ApiKeyErrorFormatter.redactApiKeys(rawMsg, cleanKey))
        }
    }

    suspend fun testFirstOrderedModel(apiKey: String): GeminiModelTestResult = withContext(Dispatchers.IO) {
        val cleanKey = ApiKeyErrorFormatter.normalizePastedApiKey(apiKey)
        if (cleanKey.isEmpty()) {
            return@withContext GeminiModelTestResult.Failure("Invalid key")
        }
        if (!isOnlineProvider()) {
            return@withContext GeminiModelTestResult.Failure("No internet")
        }
        val modelId = GeminiModels.orderedModels().firstOrNull() ?: GeminiModels.defaultModelId
        val targetUrl = if (isDefaultRemoteEndpoint()) GeminiModels.endpointFor(modelId) else endpointUrl

        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", "Hi"))
                    )
                )
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("maxOutputTokens", 4)
                    .put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            )

        val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url(targetUrl)
            .addHeader("x-goog-api-key", cleanKey)
            .post(body)
            .build()

        val call = httpClient.newCall(request)
        return@withContext try {
            coroutineContext.ensureActive()
            call.execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    extractCandidateText(rawBody)
                    GeminiModels.recordSuccess(modelId)
                    GeminiModelTestResult.Working(modelId)
                } else {
                    val failureMsg = when (response.code) {
                        400, 401, 403 -> "Invalid key"
                        429 -> "Quota reached"
                        404 -> "Model not found"
                        else -> "Gemini error (HTTP ${response.code})"
                    }
                    GeminiModelTestResult.Failure(failureMsg, modelId)
                }
            }
        } catch (ce: CancellationException) {
            call.cancel()
            throw ce
        } catch (_: SocketTimeoutException) {
            GeminiModelTestResult.Failure("Timed out", modelId)
        } catch (_: IOException) {
            GeminiModelTestResult.Failure("No internet", modelId)
        } catch (e: Exception) {
            val rawMsg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Gemini test failed"
            GeminiModelTestResult.Failure(ApiKeyErrorFormatter.redactApiKeys(rawMsg, cleanKey), modelId)
        }
    }

    suspend fun analyzeClipTranscript(
        words: List<Word>,
        languageHint: String?,
        apiKey: String,
        userInstruction: String? = null
    ): GeminiAnalysisOutcome = withContext(Dispatchers.IO) {
        val cleanKey = ApiKeyErrorFormatter.normalizePastedApiKey(apiKey)
        if (cleanKey.isEmpty()) {
            return@withContext GeminiAnalysisOutcome.MissingKey()
        }

        val visibleWords = words.filter { !it.outsideClip }
        if (visibleWords.size < MIN_WORDS_FOR_SUGGESTIONS) {
            return@withContext GeminiAnalysisOutcome.Error(
                message = "Clip too short for suggestions",
                isTooShort = true
            )
        }

        if (!isOnlineProvider()) {
            return@withContext GeminiAnalysisOutcome.Error(
                message = "No internet",
                isOffline = true
            )
        }

        val payload = buildAnalysisRequestJson(visibleWords, languageHint, userInstruction)
        var lastError: Exception? = null
        var bestPartialResult: GeminiClipAnalysisResult? = null

        // Retry at most once for malformed JSON, transient 5xx/network failures, or fewer than 3 valid hooks.
        // Never retry on invalid key, 429 quota limit, offline state, or 30s timeout.
        for (attempt in 0..1) {
            coroutineContext.ensureActive()
            try {
                val candidateText = executeGeminiPost(cleanKey, payload)
                val parsed = parseAndValidateAnalysisJson(
                    rawText = candidateText,
                    visibleWords = visibleWords,
                    languageHint = languageHint,
                    sensitiveKeys = arrayOf(cleanKey)
                )
                if (parsed.hooks.size < MIN_HOOKS_REQUIRED && attempt == 0) {
                    bestPartialResult = parsed
                    continue
                }
                val chosen = if (bestPartialResult != null && bestPartialResult.hooks.size > parsed.hooks.size) {
                    bestPartialResult
                } else {
                    parsed
                }
                return@withContext GeminiAnalysisOutcome.Success(chosen)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ike: InvalidGeminiKeyException) {
                return@withContext GeminiAnalysisOutcome.Error(
                    message = ApiKeyErrorFormatter.redactApiKeys(ike.message, cleanKey),
                    isInvalidKey = true
                )
            } catch (qe: GeminiQuotaException) {
                return@withContext GeminiAnalysisOutcome.Error(
                    message = ApiKeyErrorFormatter.redactApiKeys(qe.message, cleanKey),
                    isQuotaExceeded = true,
                    retryDelayMs = qe.retryDelayMs
                )
            } catch (te: GeminiTimeoutException) {
                if (bestPartialResult != null) {
                    return@withContext GeminiAnalysisOutcome.Success(bestPartialResult)
                }
                return@withContext GeminiAnalysisOutcome.Error(
                    message = "Request timed out",
                    isTimedOut = true
                )
            } catch (oe: OfflineGeminiException) {
                if (bestPartialResult != null) {
                    return@withContext GeminiAnalysisOutcome.Success(bestPartialResult)
                }
                return@withContext GeminiAnalysisOutcome.Error(
                    message = "No internet",
                    isOffline = true
                )
            } catch (e: Exception) {
                lastError = e
                // Continue to single automatic retry on attempt 0
            }
        }

        if (bestPartialResult != null) {
            return@withContext GeminiAnalysisOutcome.Success(bestPartialResult)
        }

        val errMsg = ApiKeyErrorFormatter.redactApiKeys(
            lastError?.localizedMessage?.takeIf { it.isNotBlank() } ?: "Gemini analysis failed.",
            cleanKey
        )
        GeminiAnalysisOutcome.Error(errMsg)
    }

    internal fun buildAnalysisRequestJson(
        visibleWords: List<Word>,
        languageHint: String?,
        userInstruction: String? = null
    ): JSONObject {
        val langNote = languageHint?.trim()?.takeIf { it.isNotBlank() && it != "auto" }
            ?.let { "Transcript language code: $it. Hooks MUST be written in that same language." }
            ?: "Detect the transcript language and write every hook in the exact same language as the transcript."

        val transcriptLines = buildString {
            visibleWords.forEachIndexed { idx, w ->
                append("[$idx] ${w.startMs}ms-${w.endMs}ms: ${w.text.trim()}\n")
            }
        }

        val basePrompt = """
            Analyze this short-form video transcript (text and word timestamps only).
            $langNote
            Return ONLY valid JSON with no markdown or commentary matching this exact structure:
            {
              "hooks": ["hook 1", "hook 2", "hook 3"],
              "highlightWords": [{ "wordIndex": 0 }],
              "emojis": [{ "wordIndex": 1, "emoji": "🔥" }]
            }

            Strict rules:
            1. "hooks": 3 to 5 punchy short hooks from the most interesting moment in the transcript. Max 12 words each. Same language as transcript. Use only facts, names and outcomes stated in the transcript and never invent any. Make the 3-5 hooks different in style (a curiosity question, a bold statement, a stakes or number hook). No emojis, and no clickbait filler like "you won't believe".
            2. "highlightWords": pick the most impactful keywords by integer "wordIndex" (0 to ${visibleWords.lastIndex}).
            3. "emojis": pick at most 5 expressive single emojis tied to specific integer "wordIndex" values. Never place two emojis closer together than 2000ms based on word timestamps.
        """.trimIndent()

        val cleanInstruction = userInstruction?.trim()?.takeIf { it.isNotEmpty() }
        val promptText = buildString {
            append(basePrompt)
            if (cleanInstruction != null) {
                append("\nUser instruction for the hooks: ")
                append(cleanInstruction)
                append(". Follow it for all hooks.")
            }
            append("\n\nTranscript words:\n")
            append(transcriptLines)
        }

        val textPart = JSONObject().put("text", promptText)
        val contentObj = JSONObject().put("parts", JSONArray().put(textPart))
        val genConfig = JSONObject()
            .put("responseMimeType", "application/json")
            .put("temperature", 0.5)

        return JSONObject()
            .put("contents", JSONArray().put(contentObj))
            .put("generationConfig", genConfig)
    }

    private suspend fun executeGeminiPost(apiKey: String, payloadJson: JSONObject): String {
        val targets: List<Pair<String?, String>> = if (isDefaultRemoteEndpoint()) {
            GeminiModels.orderedModels().map { modelId -> modelId to GeminiModels.endpointFor(modelId) }
        } else {
            listOf(null to endpointUrl)
        }
        val body = payloadJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType())

        for ((index, target) in targets.withIndex()) {
            coroutineContext.ensureActive()
            if (!isOnlineProvider()) {
                throw OfflineGeminiException("No internet")
            }
            val (modelId, targetUrl) = target
            val request = Request.Builder()
                .url(targetUrl)
                .addHeader("x-goog-api-key", apiKey)
                .post(body)
                .build()

            val call = httpClient.newCall(request)
            var shouldFallbackToNext = false
            val resultText: String? = try {
                call.execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val retryHeader = response.header("Retry-After")
                        val errText = ApiKeyErrorFormatter.formatGeminiHttpError(
                            code = response.code,
                            httpMessage = response.message,
                            rawBody = rawBody,
                            retryAfterHeader = retryHeader,
                            sensitiveKeys = arrayOf(apiKey)
                        )
                        val ex = when (response.code) {
                            400, 401, 403 -> InvalidGeminiKeyException(errText)
                            429 -> {
                                val delayMs = ApiKeyErrorFormatter.parseRetryDelayMs(retryHeader, rawBody)
                                GeminiQuotaException(errText, delayMs)
                            }
                            else -> IllegalStateException(errText)
                        }
                        if (isDefaultRemoteEndpoint() && index < targets.lastIndex && GeminiModels.shouldFallback(response.code)) {
                            shouldFallbackToNext = true
                            null
                        } else {
                            throw ex
                        }
                    } else {
                        val text = extractCandidateText(rawBody)
                        if (modelId != null) {
                            GeminiModels.recordSuccess(modelId)
                        }
                        text
                    }
                }
            } catch (ce: CancellationException) {
                call.cancel()
                throw ce
            } catch (ste: SocketTimeoutException) {
                throw GeminiTimeoutException("Request timed out")
            } catch (iio: InterruptedIOException) {
                if (iio.message?.contains("timeout", ignoreCase = true) == true || call.isCanceled()) {
                    throw GeminiTimeoutException("Request timed out")
                }
                if (!isOnlineProvider()) {
                    throw OfflineGeminiException("No internet")
                }
                val msg = ApiKeyErrorFormatter.redactApiKeys(
                    iio.localizedMessage?.takeIf { it.isNotBlank() } ?: "Request timed out",
                    apiKey
                )
                throw IllegalStateException(msg, iio)
            } catch (ioe: IOException) {
                if (!isOnlineProvider()) {
                    throw OfflineGeminiException("No internet")
                }
                val msg = ApiKeyErrorFormatter.redactApiKeys(
                    ioe.localizedMessage?.takeIf { it.isNotBlank() } ?: "Unable to reach Gemini API",
                    apiKey
                )
                throw IllegalStateException("Network error: $msg", ioe)
            }

            if (resultText != null) {
                return resultText
            }
            if (!shouldFallbackToNext) {
                break
            }
        }
        throw IllegalStateException("Gemini request failed.")
    }

    internal fun extractCandidateText(rawResponseJson: String): String {
        val root = try {
            JSONObject(rawResponseJson)
        } catch (e: Exception) {
            throw MalformedGeminiJsonException("Invalid Gemini response JSON: ${e.message ?: rawResponseJson.take(160)}")
        }
        val candidates = root.optJSONArray("candidates")
            ?: throw MalformedGeminiJsonException("Gemini returned no candidates.")
        if (candidates.length() == 0) {
            throw MalformedGeminiJsonException("Gemini returned an empty candidates list.")
        }
        val content = candidates.optJSONObject(0)?.optJSONObject("content")
            ?: throw MalformedGeminiJsonException("Gemini returned no content.")
        val parts = content.optJSONArray("parts")
            ?: throw MalformedGeminiJsonException("Gemini returned no content parts.")
        return (0 until parts.length())
            .asSequence()
            .mapNotNull { idx -> parts.optJSONObject(idx)?.optString("text", "")?.takeIf { it.isNotBlank() } }
            .firstOrNull()
            ?: throw MalformedGeminiJsonException("Gemini returned an empty response.")
    }

    companion object {
        val DEFAULT_ENDPOINT_URL: String = GeminiModels.defaultEndpointUrl
        const val REQUEST_TIMEOUT_SECONDS = 30L
        const val MIN_WORDS_FOR_SUGGESTIONS = 5
        const val MIN_EMOJI_SPACING_MS = 2_000L
        const val MIN_HOOKS_REQUIRED = 3
        const val MAX_HOOKS = 5
        const val MIN_HOOK_WORDS = 3
        const val MAX_HOOK_WORDS = 12
        const val MAX_EMOJIS = 5

        private val BANNED_HOOK_FILLER_PHRASES = listOf(
            "you won't believe",
            "you wont believe",
            "what happens next",
            "shocking truth",
            "will shock you",
            "you need to see this",
            "wait until the end",
            "wait till the end",
            "watch until the end",
            "watch till the end",
            "mind blown",
            "blow your mind",
            "doctors hate",
            "they don't want you to know",
            "they dont want you to know",
            "this one trick",
            "number one secret"
        )

        internal fun containsBannedFillerPhrase(hook: String): Boolean {
            val normalized = hook.lowercase(Locale.ROOT)
                .replace('\u2019', '\'')
                .replace('\u2018', '\'')
                .replace(Regex("\\s+"), " ")
                .trim()
            return BANNED_HOOK_FILLER_PHRASES.any { phrase -> normalized.contains(phrase) }
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

        /**
         * Strips markdown code fences (```json ... ```), parses JSON safely, validates indices,
         * discards hooks under 3 words, over 12 words, duplicates, banned filler phrases, or in the wrong language,
         * and guarantees >= 2000ms spacing between emojis.
         */
        fun parseAndValidateAnalysisJson(
            rawText: String,
            visibleWords: List<Word>,
            languageHint: String? = null,
            vararg sensitiveKeys: String
        ): GeminiClipAnalysisResult {
            val cleaned = stripMarkdownCodeFences(rawText)
            val jsonCandidate = extractOuterJsonObject(cleaned)
            val root = try {
                JSONObject(jsonCandidate)
            } catch (e: Exception) {
                val safeDetail = ApiKeyErrorFormatter.redactApiKeys(
                    "${e.message ?: e.javaClass.simpleName} | Raw: ${rawText.trim().take(160)}",
                    *sensitiveKeys
                )
                throw MalformedGeminiJsonException(safeDetail)
            }

            // 1. Parse hooks (discard blank, <3 words, >12 words, duplicates, banned filler, or wrong language)
            val hooksArr = root.optJSONArray("hooks")
            val parsedHooks = mutableListOf<String>()
            val seenHooks = HashSet<String>()
            if (hooksArr != null) {
                for (i in 0 until hooksArr.length()) {
                    val rawHook = hooksArr.optString(i, "").trim()
                        .replace(Regex("\\s+"), " ")
                    if (rawHook.isBlank()) continue
                    val words = rawHook.split(" ").filter { it.isNotBlank() }
                    if (words.size < MIN_HOOK_WORDS || words.size > MAX_HOOK_WORDS) continue
                    if (containsBannedFillerPhrase(rawHook)) continue
                    if (!isHookLanguageCompatible(rawHook, languageHint, visibleWords)) continue
                    if (seenHooks.add(rawHook.lowercase(Locale.ROOT))) {
                        parsedHooks.add(rawHook)
                        if (parsedHooks.size >= MAX_HOOKS) break
                    }
                }
            }

            // 2. Parse highlightWords ([{ "wordIndex": n }] or defensive [n]); silently drop invalid/duplicate indices
            val highlightsArr = root.optJSONArray("highlightWords")
            val highlightIndices = linkedSetOf<Int>()
            if (highlightsArr != null) {
                for (i in 0 until highlightsArr.length()) {
                    val idx = extractValidWordIndex(highlightsArr, i)
                    if (idx != null && idx in visibleWords.indices) {
                        highlightIndices.add(idx)
                    }
                }
            }

            // 3. Parse emojis ([{ "wordIndex": n, "emoji": "🔥" }]); silently drop out-of-range/duplicate indices & enforce >= 2000ms spacing
            val emojisArr = root.optJSONArray("emojis")
            val rawEmojiCandidates = mutableListOf<SuggestedEmoji>()
            val usedWordIndices = HashSet<Int>()
            if (emojisArr != null) {
                for (i in 0 until emojisArr.length()) {
                    val obj = emojisArr.optJSONObject(i) ?: continue
                    val rawVal = obj.opt("wordIndex")
                    val idx = parseIntIndex(rawVal) ?: continue
                    if (idx !in visibleWords.indices || !usedWordIndices.add(idx)) continue
                    val cleanEmoji = sanitizeSingleEmoji(obj.optString("emoji", "")) ?: continue
                    rawEmojiCandidates.add(SuggestedEmoji(wordIndex = idx, emoji = cleanEmoji))
                }
            }

            val spacedEmojis = enforceEmojiSpacing(rawEmojiCandidates, visibleWords)
            val hooksError = if (parsedHooks.isEmpty()) "No usable hooks" else null

            return GeminiClipAnalysisResult(
                hooks = parsedHooks,
                highlightWordIndices = highlightIndices,
                emojis = spacedEmojis,
                hooksErrorMessage = hooksError
            )
        }

        private fun extractValidWordIndex(arr: JSONArray, position: Int): Int? {
            val item = arr.opt(position) ?: return null
            return when (item) {
                is JSONObject -> if (item.has("wordIndex")) parseIntIndex(item.opt("wordIndex")) else null
                else -> parseIntIndex(item)
            }
        }

        private fun parseIntIndex(value: Any?): Int? {
            return when (value) {
                is Int -> value
                is Long -> if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else null
                is Number -> {
                    val d = value.toDouble()
                    if (d % 1.0 == 0.0 && d in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble()) d.toInt() else null
                }
                is String -> value.trim().toIntOrNull()
                else -> null
            }
        }

        internal enum class TextScript {
            LATIN, CYRILLIC, ARABIC, HEBREW, CJK, HANGUL, DEVANAGARI, OTHER
        }

        internal fun dominantScript(text: String): TextScript? {
            val counts = HashMap<TextScript, Int>()
            var total = 0
            text.codePoints().forEach { cp ->
                if (!Character.isLetter(cp)) return@forEach
                val block = Character.UnicodeBlock.of(cp)
                val script = when {
                    cp in 0x0400..0x04FF || cp in 0x0500..0x052F -> TextScript.CYRILLIC
                    cp in 0x0600..0x06FF || cp in 0x0750..0x077F -> TextScript.ARABIC
                    cp in 0x0590..0x05FF -> TextScript.HEBREW
                    cp in 0xAC00..0xD7AF || cp in 0x1100..0x11FF -> TextScript.HANGUL
                    cp in 0x0900..0x097F -> TextScript.DEVANAGARI
                    block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
                        block == Character.UnicodeBlock.HIRAGANA ||
                        block == Character.UnicodeBlock.KATAKANA -> TextScript.CJK
                    cp in 0x0041..0x024F || cp in 0x1E00..0x1EFF -> TextScript.LATIN
                    else -> TextScript.OTHER
                }
                counts[script] = (counts[script] ?: 0) + 1
                total++
            }
            if (total == 0) return null
            return counts.maxByOrNull { it.value }?.takeIf { it.value * 2 >= total }?.key
        }

        internal fun expectedScriptForLang(langCode: String?): TextScript? {
            val base = langCode?.trim()?.lowercase(Locale.US)?.substringBefore("-") ?: return null
            return when (base) {
                "en", "es", "fr", "de", "pt", "it", "nl", "sv", "no", "da", "fi", "pl", "tr", "id", "ms", "vi", "ro", "cs" -> TextScript.LATIN
                "ru", "uk", "bg", "sr", "be", "mk" -> TextScript.CYRILLIC
                "ar", "fa", "ur" -> TextScript.ARABIC
                "he", "iw" -> TextScript.HEBREW
                "zh", "ja" -> TextScript.CJK
                "ko" -> TextScript.HANGUL
                "hi", "mr", "ne" -> TextScript.DEVANAGARI
                else -> null
            }
        }

        internal fun isHookLanguageCompatible(
            hook: String,
            languageHint: String?,
            visibleWords: List<Word>
        ): Boolean {
            val transcriptText = visibleWords.joinToString(" ") { it.text }
            val transcriptScript = dominantScript(transcriptText)
            val normalizedLang = languageHint?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() && it != "auto" }
                ?.substringBefore("-")
            val expectedScript = expectedScriptForLang(normalizedLang) ?: transcriptScript
            val hookScript = dominantScript(hook) ?: return false

            if (expectedScript != null && hookScript != expectedScript) {
                return false
            }

            if (hookScript == TextScript.LATIN) {
                val inferredLang = normalizedLang ?: inferLatinLanguage(transcriptText)
                if (inferredLang != null) {
                    val hookDetected = detectDistinctForeignLatinLanguage(hook, inferredLang)
                    if (hookDetected != null && hookDetected != inferredLang) {
                        return false
                    }
                }
            }
            return true
        }

        private fun inferLatinLanguage(text: String): String? {
            val tokens = text.lowercase(Locale.ROOT).split(Regex("[^\\p{L}']+")).filter { it.isNotBlank() }
            if (tokens.isEmpty()) return null
            val enHits = tokens.count { it in ENGLISH_STOPWORDS }
            val esHits = tokens.count { it in SPANISH_STOPWORDS } + if (text.any { it in "¿¡ñáéíóú" }) 2 else 0
            val frHits = tokens.count { it in FRENCH_STOPWORDS } + if (text.any { it in "çàèùâêîôûëïü" }) 2 else 0
            val deHits = tokens.count { it in GERMAN_STOPWORDS } + if (text.any { it in "ßäöü" }) 2 else 0
            val best = listOf("en" to enHits, "es" to esHits, "fr" to frHits, "de" to deHits).maxByOrNull { it.second }
            return best?.takeIf { it.second >= 2 }?.first
        }

        private fun detectDistinctForeignLatinLanguage(hook: String, targetLang: String): String? {
            val lower = hook.lowercase(Locale.ROOT)
            val tokens = lower.split(Regex("[^\\p{L}']+")).filter { it.isNotBlank() }
            if (tokens.isEmpty()) return null

            val enHits = tokens.count { it in ENGLISH_STOPWORDS }
            val esScore = tokens.count { it in SPANISH_STOPWORDS } + if (lower.any { it in "¿¡ñáéíóú" }) 2 else 0
            val frScore = tokens.count { it in FRENCH_STOPWORDS } + if (lower.any { it in "çàèùâêîôûëï" }) 2 else 0
            val deScore = tokens.count { it in GERMAN_STOPWORDS } + if (lower.any { it in "ßäöü" }) 2 else 0

            return when (targetLang) {
                "en" -> when {
                    enHits == 0 && esScore >= 2 -> "es"
                    enHits == 0 && frScore >= 2 -> "fr"
                    enHits == 0 && deScore >= 2 -> "de"
                    lower.any { it in "¿¡ñß" } && enHits == 0 -> "foreign"
                    else -> null
                }
                "es" -> if (esScore == 0 && enHits >= 2) "en" else null
                "fr" -> if (frScore == 0 && enHits >= 2) "en" else null
                "de" -> if (deScore == 0 && enHits >= 2) "en" else null
                else -> null
            }
        }

        private val ENGLISH_STOPWORDS = setOf(
            "the", "is", "are", "was", "this", "that", "your", "you", "why", "how",
            "what", "when", "with", "for", "from", "never", "always", "stop", "don't",
            "every", "today", "now", "about", "into", "more", "before", "after"
        )
        private val SPANISH_STOPWORDS = setOf(
            "el", "la", "los", "las", "para", "como", "cómo", "que", "qué", "por",
            "muy", "esta", "está", "este", "esto", "una", "unos", "con", "tu", "tú",
            "más", "nunca", "antes", "porque", "sin", "todo"
        )
        private val FRENCH_STOPWORDS = setOf(
            "le", "la", "les", "des", "une", "pour", "avec", "dans", "est", "vous",
            "nous", "c'est", "mais", "pas", "plus", "très", "jamais", "avant", "pourquoi", "comment"
        )
        private val GERMAN_STOPWORDS = setOf(
            "der", "die", "das", "und", "ist", "mit", "für", "nicht", "wie", "ein",
            "eine", "auf", "warum", "dein", "deine", "immer", "nie", "jetzt", "vor"
        )

        fun stripMarkdownCodeFences(raw: String): String {
            var s = raw.trim()
            val fenceStart = s.indexOf("```")
            if (fenceStart >= 0) {
                val afterFence = s.substring(fenceStart + 3)
                val firstNewline = afterFence.indexOf('\n')
                s = if (firstNewline >= 0) {
                    afterFence.substring(firstNewline + 1)
                } else {
                    afterFence.replaceFirst(Regex("^(json|JSON)\\s*"), "")
                }
                val closingFence = s.lastIndexOf("```")
                if (closingFence >= 0) {
                    s = s.substring(0, closingFence)
                }
            }
            return s.trim()
        }

        private fun extractOuterJsonObject(text: String): String {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            return if (start >= 0 && end > start) {
                text.substring(start, end + 1)
            } else {
                text
            }
        }

        fun enforceEmojiSpacing(
            candidates: List<SuggestedEmoji>,
            visibleWords: List<Word>,
            minSpacingMs: Long = MIN_EMOJI_SPACING_MS,
            maxEmojis: Int = MAX_EMOJIS
        ): List<SuggestedEmoji> {
            val sorted = candidates
                .filter { it.wordIndex in visibleWords.indices && it.emoji.isNotBlank() }
                .distinctBy { it.wordIndex }
                .sortedBy { visibleWords[it.wordIndex].startMs }

            val accepted = mutableListOf<SuggestedEmoji>()
            var lastEmojiTimeMs = Long.MIN_VALUE / 4
            for (cand in sorted) {
                val wordStartMs = visibleWords[cand.wordIndex].startMs
                if (accepted.isEmpty() || (wordStartMs - lastEmojiTimeMs) >= minSpacingMs) {
                    accepted.add(cand)
                    lastEmojiTimeMs = wordStartMs
                    if (accepted.size >= maxEmojis) break
                }
            }
            return accepted
        }

        internal fun sanitizeSingleEmoji(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val hasEmoji = trimmed.codePoints().anyMatch { cp ->
                cp >= 0x1F000 || cp in 0x2600..0x27BF || cp in 0x231A..0x23FF || cp == 0x2B50 || cp == 0x203C || cp == 0x2049
            }
            if (!hasEmoji) return null
            val firstToken = trimmed.split(Regex("\\s+")).firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
            return firstToken
        }
    }
}
