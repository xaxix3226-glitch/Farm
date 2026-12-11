package com.example.domain.findclips

import com.example.domain.GeminiModels
import com.example.domain.caption.GeminiClipAnalyzer
import com.example.domain.caption.GeminiQuotaException
import com.example.domain.caption.GeminiTimeoutException
import com.example.domain.caption.InvalidGeminiKeyException
import com.example.domain.caption.MalformedGeminiJsonException
import com.example.domain.caption.OfflineGeminiException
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
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

data class TranscriptChunkWindow(
    val chunkIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val words: List<Word>
)

internal data class RawGeminiMoment(
    val startMs: Long,
    val endMs: Long,
    val score: Int,
    val hookIdeas: List<String>,
    val reason: String
)

/**
 * Text-only Gemini analyzer for Find Clips.
 * - Never sends video or audio bytes to Gemini; sends ONLY transcript text + timestamps.
 * - Videos over 30 minutes are automatically split into 20-minute chunks with a 2-minute overlap.
 * - Deduplicates overlapping picks across chunk boundaries and validates every returned range.
 */
class FindClipsMomentAnalyzer(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val endpointUrl: String = GeminiClipAnalyzer.DEFAULT_ENDPOINT_URL,
    private val isOnlineProvider: () -> Boolean = { true }
) {

    fun isDefaultRemoteEndpoint(): Boolean = endpointUrl == GeminiClipAnalyzer.DEFAULT_ENDPOINT_URL

    suspend fun findMoments(
        words: List<Word>,
        videoUri: String,
        totalDurationMs: Long,
        clipCount: ClipCountOption,
        clipLength: ClipLengthOption = ClipLengthOption.MEDIUM,
        apiKey: String,
        lookForQuery: String = "",
        clipLengths: Set<ClipLengthOption> = setOf(clipLength),
        onAskingProgressPercent: (Int, String?) -> Unit = { _, _ -> },
        onPickingProgressPercent: (Int, String?) -> Unit = { _, _ -> },
        onDiagnosticsUpdated: (FindClipsDiagnostics) -> Unit = {}
    ): List<FoundClipCandidate> = withContext(Dispatchers.IO) {
        val cleanKey = ApiKeyErrorFormatter.normalizePastedApiKey(apiKey)
        if (cleanKey.isEmpty()) {
            throw MissingGeminiKeyForFindClipsException("Add your Gemini API key in Settings.")
        }

        val visibleWords = words.filter { !it.outsideClip && it.text.isNotBlank() }
            .sortedBy { it.startMs }
        if (visibleWords.isEmpty()) {
            throw IllegalStateException("No speech was detected in this video.")
        }

        if (!isOnlineProvider()) {
            throw OfflineGeminiException("No internet connection")
        }

        val effectiveDurationMs = maxOf(
            totalDurationMs,
            visibleWords.maxOfOrNull { it.endMs } ?: 0L
        ).coerceAtLeast(1000L)

        val chunks = planTranscriptChunks(visibleWords, effectiveDurationMs)
        val speechChunks = chunks.filter { it.words.isNotEmpty() }
        if (speechChunks.isEmpty()) {
            throw IllegalStateException("No speech was detected in this video.")
        }

        val totalTargetCount = resolveTargetClipCount(clipCount, effectiveDurationMs)
        val perChunkCount = if (speechChunks.size == 1) {
            totalTargetCount
        } else {
            ((totalTargetCount.toDouble() / speechChunks.size.toDouble()) + 2.0)
                .toInt()
                .coerceIn(3, 8)
        }

        val allRawMoments = mutableListOf<RawGeminiMoment>()
        val chunkReplyDiagnostics = mutableListOf<FindClipsChunkReplyDiagnostic>()
        val momentAdjustments = mutableListOf<FindClipsMomentAdjustment>()

        fun emitDiagnostics() {
            onDiagnosticsUpdated(
                FindClipsDiagnostics(
                    recordedAtMs = System.currentTimeMillis(),
                    chunkReplies = chunkReplyDiagnostics.toList(),
                    momentAdjustments = momentAdjustments.toList()
                )
            )
        }

        onAskingProgressPercent(0, if (speechChunks.size > 1) "Chunk 1/${speechChunks.size}" else null)

        speechChunks.forEachIndexed { index, chunk ->
            coroutineContext.ensureActive()
            val detail = if (speechChunks.size > 1) {
                "Chunk ${index + 1}/${speechChunks.size}"
            } else {
                null
            }
            onAskingProgressPercent(((index * 100) / speechChunks.size).coerceIn(0, 95), detail)

            val payload = buildPromptPayload(
                chunk = chunk,
                targetClipCount = perChunkCount,
                clipLength = clipLength,
                totalChunks = speechChunks.size,
                lookForQuery = lookForQuery,
                clipLengths = clipLengths
            )

            var lastError: Exception? = null
            var chunkMoments: List<RawGeminiMoment>? = null
            // Single safe retry ONLY for transient 5xx / malformed JSON; never retry key/quota/timeout/offline.
            for (attempt in 0..1) {
                coroutineContext.ensureActive()
                try {
                    val rawText = executeGeminiPost(cleanKey, payload)
                    chunkReplyDiagnostics.removeAll { it.chunkIndex == chunk.chunkIndex }
                    chunkReplyDiagnostics.add(
                        FindClipsChunkReplyDiagnostic(
                            chunkIndex = chunk.chunkIndex,
                            totalChunks = speechChunks.size,
                            startMs = chunk.startMs,
                            endMs = chunk.endMs,
                            rawReply = rawText
                        )
                    )
                    val attemptAdjustments = mutableListOf<FindClipsMomentAdjustment>()
                    chunkMoments = parseMomentsResponse(
                        rawText = rawText,
                        chunkStartMs = chunk.startMs,
                        chunkEndMs = chunk.endMs,
                        chunkIndex = chunk.chunkIndex,
                        adjustmentsOut = attemptAdjustments
                    )
                    momentAdjustments.addAll(attemptAdjustments)
                    emitDiagnostics()
                    break
                } catch (ce: CancellationException) {
                    throw ce
                } catch (ike: InvalidGeminiKeyException) {
                    throw ike
                } catch (qe: GeminiQuotaException) {
                    throw qe
                } catch (te: GeminiTimeoutException) {
                    throw te
                } catch (oe: OfflineGeminiException) {
                    throw oe
                } catch (e: Exception) {
                    lastError = e
                    emitDiagnostics()
                }
            }

            if (chunkMoments == null) {
                emitDiagnostics()
                throw lastError ?: IllegalStateException("Gemini failed to analyze transcript.")
            }
            allRawMoments.addAll(chunkMoments)

            val donePct = (((index + 1) * 100) / speechChunks.size).coerceIn(1, 100)
            onAskingProgressPercent(donePct, detail)
        }

        // Step 4: Picking moments (validate bounds, snap to word edges, deduplicate overlaps, rank)
        onPickingProgressPercent(15, "Validating timestamps")
        coroutineContext.ensureActive()

        val candidates = finalizeMoments(
            rawMoments = allRawMoments,
            allWords = visibleWords,
            videoUri = videoUri,
            totalDurationMs = effectiveDurationMs,
            targetClipCount = totalTargetCount,
            adjustmentsOut = momentAdjustments
        ) { pct, detail ->
            onPickingProgressPercent(pct, detail)
        }
        emitDiagnostics()

        if (candidates.isEmpty()) {
            throw IllegalStateException("Gemini did not return any valid clip moments for this transcript.")
        }

        onPickingProgressPercent(100, "${candidates.size} clips ready")
        candidates
    }

    internal fun buildPromptPayload(
        chunk: TranscriptChunkWindow,
        targetClipCount: Int,
        clipLength: ClipLengthOption = ClipLengthOption.MEDIUM,
        totalChunks: Int,
        lookForQuery: String = "",
        clipLengths: Set<ClipLengthOption> = setOf(clipLength)
    ): JSONObject {
        val (minSec, maxSec) = ClipLengthOption.resolveRangeSeconds(clipLengths)
        val transcriptLines = formatChunkTranscriptLines(chunk.words)
        val chunkNote = if (totalChunks > 1) {
            "This is part ${chunk.chunkIndex + 1} of $totalChunks covering ${formatTimestamp(chunk.startMs)} to ${formatTimestamp(chunk.endMs)}."
        } else {
            "Full transcript covering ${formatTimestamp(chunk.startMs)} to ${formatTimestamp(chunk.endMs)}."
        }
        val cleanFocus = lookForQuery.trim().replace(Regex("\\s+"), " ")
        val focusLine = if (cleanFocus.isNotEmpty()) {
            "Prioritise moments matching: $cleanFocus\n"
        } else {
            ""
        }

        val promptHeader = """
            You are selecting the strongest standalone short-form clips for TikTok, YouTube Shorts, and Instagram Reels that must hold a viewer's attention from a timestamped transcript.
            $chunkNote
            Send back up to $targetClipCount engaging moments, each ideally $minSec-$maxSec seconds long.
        """.trimIndent()

        val promptBody = """
            Return ONLY valid JSON with no markdown matching:
            {
              "clips": [
                {
                  "startMs": 12400,
                  "endMs": 48200,
                  "score": 92,
                  "hookIdeas": [
                    "Why most creators quit in week two",
                    "The week-two trap no one warns you about",
                    "Do this before you quit early"
                  ],
                  "reason": "Clear story arc with a strong takeaway"
                }
              ]
            }

            Rules:
            1. startMs and endMs MUST be exact integer millisecond timestamps from the transcript within ${chunk.startMs}..${chunk.endMs}.
            2. Prefer complete thoughts/sentences that start and end cleanly near $minSec-$maxSec seconds duration.
            3. score must be an integer 1..100 rating how compelling the moment is.
            4. hookIdeas must contain 3 distinct short, punchy on-screen hook titles (max 8 words each) in the same language as the transcript.
            5. reason must be a single concise sentence naming which of those qualities (strong hook in the first 3 seconds, standalone without outside context, clear emotional or surprising peak, payoff or punchline) the moment has.
            6. Do not invent timestamps or text not present in the transcript.
            7. Prefer moments that open with a strong hook in the first 3 seconds, make sense with no outside context, have a clear emotional or surprising peak, and end on a payoff or punchline.

            Transcript:
            $transcriptLines
        """.trimIndent()

        val prompt = "$promptHeader\n$focusLine$promptBody"

        val textPart = JSONObject().put("text", prompt)
        val contentObj = JSONObject().put("parts", JSONArray().put(textPart))
        val genConfig = JSONObject()
            .put("responseMimeType", "application/json")
            .put("temperature", 0.35)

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
                throw OfflineGeminiException("No internet connection")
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
                throw GeminiTimeoutException("Gemini request timed out. Please retry.")
            } catch (iio: InterruptedIOException) {
                if (iio.message?.contains("timeout", ignoreCase = true) == true || call.isCanceled()) {
                    throw GeminiTimeoutException("Gemini request timed out. Please retry.")
                }
                if (!isOnlineProvider()) throw OfflineGeminiException("No internet connection")
                val msg = ApiKeyErrorFormatter.redactApiKeys(
                    iio.localizedMessage?.takeIf { it.isNotBlank() } ?: "Request interrupted",
                    apiKey
                )
                throw IllegalStateException(msg, iio)
            } catch (ioe: IOException) {
                if (!isOnlineProvider()) throw OfflineGeminiException("No internet connection")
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

    private fun extractCandidateText(rawResponseJson: String): String {
        val root = try {
            JSONObject(rawResponseJson)
        } catch (e: Exception) {
            throw MalformedGeminiJsonException("Invalid Gemini response JSON: ${e.message ?: rawResponseJson.take(140)}")
        }
        val candidates = root.optJSONArray("candidates")
            ?: throw MalformedGeminiJsonException("Gemini returned no candidates.")
        if (candidates.length() == 0) {
            throw MalformedGeminiJsonException("Gemini returned an empty candidates list.")
        }
        val content = candidates.optJSONObject(0)?.optJSONObject("content")
            ?: throw MalformedGeminiJsonException("Gemini returned no content.")
        val parts = content.optJSONArray("parts")
            ?: throw MalformedGeminiJsonException("Gemini returned no parts.")
        return (0 until parts.length())
            .asSequence()
            .mapNotNull { idx -> parts.optJSONObject(idx)?.optString("text", "")?.takeIf { it.isNotBlank() } }
            .firstOrNull()
            ?: throw MalformedGeminiJsonException("Gemini returned an empty response.")
    }

    companion object {
        const val LONG_VIDEO_SPLIT_THRESHOLD_MS = 30L * 60L * 1000L // 30 minutes
        const val CHUNK_DURATION_MS = 20L * 60L * 1000L // 20 minutes
        const val CHUNK_OVERLAP_MS = 2L * 60L * 1000L // 2 minutes overlap
        const val MIN_VALID_MOMENT_MS = 3_000L
        const val REQUEST_TIMEOUT_SECONDS = 45L

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

        /**
         * Splits transcripts longer than 30 minutes into 20-minute chunks with a 2-minute overlap.
         * Videos <= 30 minutes stay in a single chunk.
         */
        fun planTranscriptChunks(
            words: List<Word>,
            totalDurationMs: Long
        ): List<TranscriptChunkWindow> {
            val effectiveDuration = maxOf(
                totalDurationMs,
                words.maxOfOrNull { it.endMs } ?: 0L
            ).coerceAtLeast(1_000L)

            if (effectiveDuration <= LONG_VIDEO_SPLIT_THRESHOLD_MS) {
                return listOf(
                    TranscriptChunkWindow(
                        chunkIndex = 0,
                        startMs = 0L,
                        endMs = effectiveDuration,
                        words = words.filter { it.endMs >= 0L && it.startMs <= effectiveDuration }
                    )
                )
            }

            val stepMs = (CHUNK_DURATION_MS - CHUNK_OVERLAP_MS).coerceAtLeast(60_000L)
            val chunks = mutableListOf<TranscriptChunkWindow>()
            var startMs = 0L
            var index = 0
            while (startMs < effectiveDuration) {
                val endMs = minOf(startMs + CHUNK_DURATION_MS, effectiveDuration)
                val slice = words.filter { w -> w.endMs >= startMs && w.startMs <= endMs }
                chunks.add(
                    TranscriptChunkWindow(
                        chunkIndex = index++,
                        startMs = startMs,
                        endMs = endMs,
                        words = slice
                    )
                )
                if (endMs >= effectiveDuration) break
                startMs += stepMs
            }
            return chunks
        }

        fun resolveTargetClipCount(option: ClipCountOption, totalDurationMs: Long): Int {
            option.targetCount?.let { return it }
            val minutes = (totalDurationMs / 60_000L).toInt().coerceAtLeast(1)
            return when {
                minutes <= 5 -> 3
                minutes <= 15 -> 5
                minutes <= 35 -> 8
                else -> 12
            }
        }

        /**
         * Groups words into compact sentence/utterance lines with millisecond bounds
         * so even a 20-minute transcript fits comfortably as text-only Gemini input.
         */
        internal fun formatChunkTranscriptLines(words: List<Word>): String {
            if (words.isEmpty()) return ""
            val sb = StringBuilder()
            var lineStartMs = words.first().startMs
            var lineEndMs = words.first().endMs
            val lineWords = mutableListOf<String>()

            fun flushLine() {
                if (lineWords.isNotEmpty()) {
                    sb.append("[${lineStartMs}-${lineEndMs}] ")
                    sb.append(lineWords.joinToString(" "))
                    sb.append('\n')
                    lineWords.clear()
                }
            }

            for (w in words) {
                val token = w.text.trim()
                if (token.isEmpty()) continue
                if (lineWords.isEmpty()) {
                    lineStartMs = w.startMs
                    lineEndMs = w.endMs
                } else {
                    val gap = w.startMs - lineEndMs
                    val lineDuration = w.endMs - lineStartMs
                    if (gap > 1500L || lineDuration > 9000L || lineWords.size >= 24) {
                        flushLine()
                        lineStartMs = w.startMs
                    }
                    lineEndMs = maxOf(lineEndMs, w.endMs)
                }
                lineWords.add(token)
                if (token.endsWith(".") || token.endsWith("?") || token.endsWith("!")) {
                    flushLine()
                }
            }
            flushLine()
            return sb.toString()
        }

        internal fun parseMomentsResponse(
            rawText: String,
            chunkStartMs: Long,
            chunkEndMs: Long,
            chunkIndex: Int = 0,
            adjustmentsOut: MutableList<FindClipsMomentAdjustment>? = null
        ): List<RawGeminiMoment> {
            val cleaned = GeminiClipAnalyzer.stripMarkdownCodeFences(rawText)
            val startBrace = cleaned.indexOf('{')
            val endBrace = cleaned.lastIndexOf('}')
            if (startBrace < 0 || endBrace <= startBrace) {
                throw MalformedGeminiJsonException("Invalid Gemini moments JSON: ${rawText.take(120)}")
            }
            val jsonCandidate = cleaned.substring(startBrace, endBrace + 1)

            val root = try {
                JSONObject(jsonCandidate)
            } catch (e: Exception) {
                throw MalformedGeminiJsonException("Invalid Gemini moments JSON: ${e.message ?: rawText.take(120)}")
            }

            val arr = root.optJSONArray("clips")
                ?: throw MalformedGeminiJsonException("Gemini response JSON did not contain a 'clips' array.")
            val list = mutableListOf<RawGeminiMoment>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val s = obj.optLong("startMs", -1L)
                val e = obj.optLong("endMs", -1L)
                if (s < 0L || e <= s) {
                    adjustmentsOut?.add(
                        FindClipsMomentAdjustment(
                            kind = "Dropped (invalid timestamps)",
                            details = "Chunk ${chunkIndex + 1} moment #${i + 1}: startMs=$s, endMs=$e"
                        )
                    )
                    continue
                }
                val clampedStart = s.coerceIn(chunkStartMs, chunkEndMs)
                val clampedEnd = e.coerceIn(chunkStartMs, chunkEndMs)
                if (clampedStart != s || clampedEnd != e) {
                    adjustmentsOut?.add(
                        FindClipsMomentAdjustment(
                            kind = "Timestamps clamped",
                            details = "Chunk ${chunkIndex + 1}: ${s}..${e}ms clamped to ${clampedStart}..${clampedEnd}ms"
                        )
                    )
                }
                if (clampedEnd - clampedStart < MIN_VALID_MOMENT_MS) {
                    adjustmentsOut?.add(
                        FindClipsMomentAdjustment(
                            kind = "Dropped (too short)",
                            details = "Chunk ${chunkIndex + 1}: ${clampedStart}..${clampedEnd}ms (< ${MIN_VALID_MOMENT_MS}ms)"
                        )
                    )
                    continue
                }
                val rawScore = if (obj.has("score") && !obj.isNull("score")) {
                    obj.opt("score")?.toString()?.toDoubleOrNull()?.toInt()
                } else {
                    null
                }
                val score = if (rawScore == null) {
                    adjustmentsOut?.add(
                        FindClipsMomentAdjustment(
                            kind = "Score missing and defaulted",
                            details = "Chunk ${chunkIndex + 1} (${clampedStart}..${clampedEnd}ms): missing score defaulted to 75"
                        )
                    )
                    75
                } else {
                    val coerced = rawScore.coerceIn(1, 100)
                    if (coerced != rawScore) {
                        adjustmentsOut?.add(
                            FindClipsMomentAdjustment(
                                kind = "Score clamped",
                                details = "Chunk ${chunkIndex + 1} (${clampedStart}..${clampedEnd}ms): score $rawScore clamped to $coerced"
                            )
                        )
                    }
                    coerced
                }
                val parsedIdeas = mutableListOf<String>()
                obj.optJSONArray("hookIdeas")?.let { ideasArr ->
                    for (h in 0 until ideasArr.length()) {
                        val cleanedHook = ideasArr.optString(h, "").trim().replace(Regex("\\s+"), " ")
                        if (cleanedHook.isNotEmpty() && cleanedHook !in parsedIdeas) {
                            parsedIdeas.add(cleanedHook)
                        }
                    }
                }
                val legacyHook = obj.optString("hook", "").trim().replace(Regex("\\s+"), " ")
                if (legacyHook.isNotEmpty() && legacyHook !in parsedIdeas) {
                    parsedIdeas.add(legacyHook)
                }
                val reason = obj.optString("reason", "").trim()
                list.add(
                    RawGeminiMoment(
                        startMs = clampedStart,
                        endMs = clampedEnd,
                        score = score,
                        hookIdeas = parsedIdeas.take(3),
                        reason = reason
                    )
                )
            }
            return list
        }

        internal fun finalizeMoments(
            rawMoments: List<RawGeminiMoment>,
            allWords: List<Word>,
            videoUri: String,
            totalDurationMs: Long,
            targetClipCount: Int,
            adjustmentsOut: MutableList<FindClipsMomentAdjustment>? = null,
            onProgress: (Int, String?) -> Unit = { _, _ -> }
        ): List<FoundClipCandidate> {
            if (rawMoments.isEmpty() || allWords.isEmpty()) return emptyList()

            onProgress(35, "Aligning word boundaries")
            // Snap each moment cleanly to nearest word edges inside [0, totalDurationMs]
            val snapped = rawMoments.mapNotNull { m ->
                val rawStart = m.startMs.coerceIn(0L, totalDurationMs)
                val rawEnd = m.endMs.coerceIn(0L, totalDurationMs)
                if (rawStart != m.startMs || rawEnd != m.endMs) {
                    adjustmentsOut?.add(
                        FindClipsMomentAdjustment(
                            kind = "Timestamps clamped",
                            details = "${m.startMs}..${m.endMs}ms clamped to ${rawStart}..${rawEnd}ms (video end ${totalDurationMs}ms)"
                        )
                    )
                }
                if (rawEnd - rawStart < MIN_VALID_MOMENT_MS) {
                    adjustmentsOut?.add(
                        FindClipsMomentAdjustment(
                            kind = "Dropped (too short)",
                            details = "${rawStart}..${rawEnd}ms (< ${MIN_VALID_MOMENT_MS}ms)"
                        )
                    )
                    return@mapNotNull null
                }

                val matching = allWords.filter { w ->
                    val mid = (w.startMs + w.endMs) / 2L
                    mid in rawStart..rawEnd || (w.endMs > rawStart && w.startMs < rawEnd)
                }
                if (matching.isEmpty()) {
                    adjustmentsOut?.add(
                        FindClipsMomentAdjustment(
                            kind = "Dropped (no transcript words)",
                            details = "${rawStart}..${rawEnd}ms had no matching words"
                        )
                    )
                    return@mapNotNull null
                }

                val alignedStart = minOf(rawStart, matching.first().startMs).coerceIn(0L, totalDurationMs)
                val alignedEnd = maxOf(rawEnd, matching.last().endMs).coerceIn(0L, totalDurationMs)
                if (alignedEnd - alignedStart < MIN_VALID_MOMENT_MS) {
                    adjustmentsOut?.add(
                        FindClipsMomentAdjustment(
                            kind = "Dropped (too short)",
                            details = "${alignedStart}..${alignedEnd}ms (< ${MIN_VALID_MOMENT_MS}ms)"
                        )
                    )
                    return@mapNotNull null
                }

                m.copy(startMs = alignedStart, endMs = alignedEnd)
            }

            onProgress(65, "Removing duplicate overlaps")
            // Sort highest score first and suppress overlapping moments from chunk boundaries
            val sortedByScore = snapped.sortedByDescending { it.score }
            val accepted = mutableListOf<RawGeminiMoment>()
            for (cand in sortedByScore) {
                val overlappingExisting = accepted.firstOrNull { existing ->
                    val overlapStart = maxOf(existing.startMs, cand.startMs)
                    val overlapEnd = minOf(existing.endMs, cand.endMs)
                    if (overlapEnd <= overlapStart) return@firstOrNull false
                    val overlapDur = overlapEnd - overlapStart
                    val shorterDur = minOf(existing.endMs - existing.startMs, cand.endMs - cand.startMs)
                        .coerceAtLeast(1L)
                    overlapDur.toFloat() / shorterDur.toFloat() >= 0.40f
                }
                if (overlappingExisting == null) {
                    accepted.add(cand)
                } else {
                    adjustmentsOut?.add(
                        FindClipsMomentAdjustment(
                            kind = "Removed as duplicate",
                            details = "${cand.startMs}..${cand.endMs}ms (score ${cand.score}) overlapped kept ${overlappingExisting.startMs}..${overlappingExisting.endMs}ms (score ${overlappingExisting.score})"
                        )
                    )
                }
            }

            val limit = targetClipCount.coerceAtLeast(1)
            if (accepted.size > limit) {
                accepted.drop(limit).forEach { extra ->
                    adjustmentsOut?.add(
                        FindClipsMomentAdjustment(
                            kind = "Dropped (over target count)",
                            details = "${extra.startMs}..${extra.endMs}ms (score ${extra.score}) exceeded max $limit clips"
                        )
                    )
                }
            }

            onProgress(88, "Preparing clip handoffs")
            return accepted
                .take(limit)
                .sortedWith(compareByDescending<RawGeminiMoment> { it.score }.thenBy { it.startMs })
                .map { moment ->
                    val clipWords = allWords
                        .filter { w -> w.endMs > moment.startMs && w.startMs < moment.endMs }
                        .map { w ->
                            val relStart = (w.startMs - moment.startMs).coerceAtLeast(0L)
                            val relEnd = (w.endMs - moment.startMs).coerceAtLeast(relStart + 40L)
                            w.copy(
                                startMs = relStart,
                                endMs = relEnd,
                                outsideClip = false
                            )
                        }
                    val firstHook = moment.hookIdeas.firstOrNull().orEmpty().ifBlank {
                        clipWords.take(6).joinToString(" ") { it.text }.trim()
                    }
                    FoundClipCandidate(
                        id = "fc_${UUID.randomUUID().toString().take(8)}",
                        videoUri = videoUri,
                        startMs = moment.startMs,
                        endMs = moment.endMs,
                        words = clipWords,
                        chosenHook = firstHook,
                        score = moment.score,
                        reason = moment.reason,
                        hookIdeas = moment.hookIdeas
                    )
                }
        }

        private fun formatTimestamp(ms: Long): String {
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            val m = totalSec / 60L
            val s = totalSec % 60L
            return "%d:%02d".format(m, s)
        }
    }
}

class MissingGeminiKeyForFindClipsException(message: String) : IllegalStateException(message)
