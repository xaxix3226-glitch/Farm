package com.example.domain.transcription

import android.content.Context
import android.util.Base64
import androidx.annotation.VisibleForTesting
import com.example.BuildConfig
import com.example.domain.GeminiModels
import com.example.domain.TranscriptionDiagnostics
import com.example.domain.caption.ApiKeyTestResult
import com.example.domain.model.Word
import com.example.util.ApiKeyErrorFormatter
import com.example.util.AppErrorReporter
import com.example.util.NetworkMonitor
import com.example.util.SecureApiKeyStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job as CoroutineJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

class MissingTranscriptionKeyException(message: String) : IllegalStateException(message)
class InvalidTranscriptionKeyException(message: String) : IllegalStateException(message)
class RateLimitTranscriptionException(message: String) : IllegalStateException(message)

private const val SAMPLE_RATE = 16000
private const val CLOUD_CHUNK_DURATION_MS = 30_000L // ~30s chunks for streaming progress & low memory (~960 KB WAV per chunk)

/**
 * Online speech-to-text provider backed by Gemini REST API (`gemini-3.5-flash`) via OkHttp,
 * authenticated with `BuildConfig.GEMINI_API_KEY`.
 * Extracts 16 kHz mono float audio, skips silent sections via VAD, and transcribes in ~30-second
 * chunks so progress, partial captions, and language detection update smoothly.
 */
class CloudTranscriptionProvider(
    private val context: Context,
    private val networkMonitor: NetworkMonitor,
    private val apiKeyProvider: () -> String = {
        SecureApiKeyStore(context).getTranscriptionApiKey()
            .ifBlank { BuildConfig.GEMINI_API_KEY }
    },
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val endpointBaseUrl: String = GeminiModels.defaultEndpointUrl
) : TranscriptionProvider {

    fun isDefaultRemoteEndpoint(): Boolean = endpointBaseUrl == GeminiModels.defaultEndpointUrl

    var lastDiagnostics: TranscriptionDiagnostics? = null
        private set

    @VisibleForTesting
    internal var pcmExtractorOverrideForTests: (suspend (ClipAudioRange, (Float) -> Unit) -> FloatArray)? = null

    suspend fun testApiKey(apiKey: String): ApiKeyTestResult = withContext(Dispatchers.IO) {
        val cleanKey = ApiKeyErrorFormatter.normalizePastedApiKey(apiKey)
        if (cleanKey.isEmpty() || cleanKey == "GEMINI_API_KEY_DEFAULT_VALUE") {
            return@withContext ApiKeyTestResult.Failure("API key is empty.")
        }
        if (!networkMonitor.isOnline()) {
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
            executeGeminiRequest(cleanKey, payload)
            ApiKeyTestResult.Success
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val rawMsg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Key verification failed."
            ApiKeyTestResult.Failure(ApiKeyErrorFormatter.redactApiKeys(rawMsg, cleanKey))
        }
    }

    override suspend fun transcribe(
        clipAudioRange: ClipAudioRange,
        onProgress: (Float) -> Unit
    ): List<Word> = transcribeOnline(
        clipAudioRange = clipAudioRange,
        customWords = "",
        allowMobileData = true,
        onProgress = onProgress
    )

    suspend fun transcribeOnline(
        clipAudioRange: ClipAudioRange,
        customWords: String,
        allowMobileData: Boolean,
        onProgress: (Float) -> Unit
    ): List<Word> {
        return transcribeOnlineDetailed(
            clipAudioRange = clipAudioRange,
            customWords = customWords,
            allowMobileData = allowMobileData,
            onProgressUpdate = { update -> onProgress(update.overallProgress) }
        ).words
    }

    suspend fun transcribeOnlineDetailed(
        clipAudioRange: ClipAudioRange,
        customWords: String,
        allowMobileData: Boolean,
        languageCode: String = TranscriptionLanguages.AUTO_DETECT_CODE,
        onProgressUpdate: (TranscriptionProgressUpdate) -> Unit = {}
    ): TranscriptionResult = withContext(Dispatchers.IO) {
        val apiKey = requireConfiguredApiKey()
        val blockReason = networkMonitor.checkOnlineAllowed(
            allowMobileData = allowMobileData,
            actionLabel = "online transcription"
        )
        if (blockReason != null) {
            throw IllegalStateException(blockReason)
        }

        val netLabel = networkMonitor.currentStatus().label
        val clipDurationMs = (clipAudioRange.endMs - clipAudioRange.startMs).coerceAtLeast(100L)
        val totalAudioSec = (clipDurationMs / 1000f).coerceAtLeast(0.1f)
        val startTimeNs = System.nanoTime()

        // STAGE 1: Extract audio (mono, 16 kHz float PCM)
        onProgressUpdate(
            TranscriptionProgressUpdate(
                overallProgress = TranscriptionStage.EXTRACT_AUDIO.stageToOverall(0f),
                stage = TranscriptionStage.EXTRACT_AUDIO,
                transcribedAudioSec = 0f,
                totalAudioSec = totalAudioSec,
                isGranular = true
            )
        )
        val pcm = pcmExtractorOverrideForTests?.invoke(clipAudioRange) { p ->
            onProgressUpdate(
                TranscriptionProgressUpdate(
                    overallProgress = TranscriptionStage.EXTRACT_AUDIO.stageToOverall(p),
                    stage = TranscriptionStage.EXTRACT_AUDIO,
                    transcribedAudioSec = 0f,
                    totalAudioSec = totalAudioSec,
                    isGranular = true
                )
            )
        } ?: AudioExtractor.extractClipAudioPcm(
            context = context,
            sourceUriString = clipAudioRange.sourceUri,
            startMs = clipAudioRange.startMs,
            endMs = clipAudioRange.endMs,
            onProgress = { p ->
                onProgressUpdate(
                    TranscriptionProgressUpdate(
                        overallProgress = TranscriptionStage.EXTRACT_AUDIO.stageToOverall(p),
                        stage = TranscriptionStage.EXTRACT_AUDIO,
                        transcribedAudioSec = 0f,
                        totalAudioSec = totalAudioSec,
                        isGranular = true
                    )
                )
            },
            throwOnFailure = true
        )

        coroutineContext.ensureActive()

        val speechSegments = AudioTimingRefiner.detectSpeechSegments(pcm)
        if (pcm.isEmpty() || speechSegments.isEmpty() || isSilentPcm(pcm)) {
            onProgressUpdate(
                TranscriptionProgressUpdate(
                    overallProgress = 1.0f,
                    stage = TranscriptionStage.BUILD_CAPTIONS,
                    transcribedAudioSec = totalAudioSec,
                    totalAudioSec = totalAudioSec,
                    isGranular = true,
                    partialWords = emptyList()
                )
            )
            lastDiagnostics = TranscriptionDiagnostics(
                speedRatio = 1f,
                modelUsed = "Gemini 3.5 Flash ($netLabel)",
                peakMemoryMb = 0L,
                wordCount = 0
            )
            AppErrorReporter.resolve("CloudTranscription")
            AppErrorReporter.resolve("AudioExtractor")
            return@withContext TranscriptionResult(words = emptyList())
        }

        // STAGE 2: Connect / initialize online session
        onProgressUpdate(
            TranscriptionProgressUpdate(
                overallProgress = TranscriptionStage.LOAD_MODEL.stageToOverall(0.5f),
                stage = TranscriptionStage.LOAD_MODEL,
                transcribedAudioSec = 0f,
                totalAudioSec = totalAudioSec,
                isGranular = false
            )
        )
        onProgressUpdate(
            TranscriptionProgressUpdate(
                overallProgress = TranscriptionStage.LOAD_MODEL.stageToOverall(1.0f),
                stage = TranscriptionStage.LOAD_MODEL,
                transcribedAudioSec = 0f,
                totalAudioSec = totalAudioSec,
                isGranular = true
            )
        )

        // STAGE 3: Transcribe in ~30s chunks
        val requestedLang = TranscriptionLanguages.normalizeCode(languageCode)
        val samplesPerChunk = ((CLOUD_CHUNK_DURATION_MS * SAMPLE_RATE) / 1000L).toInt()
        val totalChunks = ((pcm.size + samplesPerChunk - 1) / samplesPerChunk).coerceAtLeast(1)
        val allWords = mutableListOf<Word>()
        val langVotes = mutableMapOf<String, Int>()
        var confidenceSum = 0.0
        var confidenceWeight = 0

        onProgressUpdate(
            TranscriptionProgressUpdate(
                overallProgress = TranscriptionStage.TRANSCRIBE.stageToOverall(0f),
                stage = TranscriptionStage.TRANSCRIBE,
                transcribedAudioSec = 0f,
                totalAudioSec = totalAudioSec,
                isGranular = false
            )
        )

        data class ChunkSpec(
            val index: Int,
            val fromSample: Int,
            val toSample: Int,
            val chunkOffsetMs: Long,
            val chunkEndMs: Long,
            val chunkDurationMs: Long,
            val hasSpeech: Boolean
        )

        data class ChunkOutput(
            val words: List<Word>,
            val langCode: String?,
            val langWordCount: Int,
            val confidence: Float?
        )

        val specs = List(totalChunks) { chunkIndex ->
            val fromSample = chunkIndex * samplesPerChunk
            val toSample = minOf(fromSample + samplesPerChunk, pcm.size)
            val chunkOffsetMs = (fromSample.toLong() * 1000L) / SAMPLE_RATE
            val chunkEndMs = (toSample.toLong() * 1000L) / SAMPLE_RATE
            val chunkDurationMs = (chunkEndMs - chunkOffsetMs).coerceAtLeast(100L)
            ChunkSpec(
                index = chunkIndex,
                fromSample = fromSample,
                toSample = toSample,
                chunkOffsetMs = chunkOffsetMs,
                chunkEndMs = chunkEndMs,
                chunkDurationMs = chunkDurationMs,
                hasSpeech = AudioTimingRefiner.hasSpeechEnergy(pcm, fromSample, toSample)
            )
        }

        val chunkResults = arrayOfNulls<ChunkOutput?>(totalChunks)
        val completedFlags = BooleanArray(totalChunks)
        val stateMutex = Mutex()
        val progressMutex = Mutex()

        suspend fun processChunk(spec: ChunkSpec): ChunkOutput {
            coroutineContext.ensureActive()
            if (!spec.hasSpeech) {
                return ChunkOutput(emptyList(), null, 0, null)
            }
            val chunkBlock = networkMonitor.checkOnlineAllowed(allowMobileData, "online transcription")
            if (chunkBlock != null) {
                throw IllegalStateException(chunkBlock)
            }

            val chunkPcm = pcm.copyOfRange(spec.fromSample, spec.toSample)
            val wavBytes = encodePcm16kMonoToWav(chunkPcm)
            val hintClause = if (customWords.isNotBlank()) {
                "\nAlways spell these custom names/brands/terms exactly as written: $customWords."
            } else {
                ""
            }
            val langClause = if (requestedLang != TranscriptionLanguages.AUTO_DETECT_CODE) {
                val langName = TranscriptionLanguages.displayNameFor(requestedLang)
                "\nThe spoken language is $langName ($requestedLang). Transcribe in $langName using its native script (including RTL scripts like Arabic or Hebrew if applicable)."
            } else {
                "\nAuto-detect the spoken language, preserve its native script (including Arabic/Hebrew RTL), and report ISO code in `languageCode` and your recognition confidence (0.0-1.0) in `confidence`."
            }
            val promptText = """
                Transcribe all spoken words in this audio segment (duration ${spec.chunkDurationMs}ms).
                Return accurate word-level timestamps (`startMs` and `endMs` relative to the start of this segment, within 0..${spec.chunkDurationMs}).
                If there is no speech (only silence or music/noise), return an empty `words` array and do not invent filler like "thanks for watching".$langClause$hintClause
            """.trimIndent()

            val requestJson = buildGeminiAudioRequestJson(
                wavBytes = wavBytes,
                promptText = promptText,
                responseSchema = buildTranscriptResponseSchema()
            )

            val responseText = executeGeminiRequest(apiKey, requestJson)
            val parsed = parseChunkResponseJson(responseText, spec.chunkDurationMs)
            val shiftedWords = parsed.words.map { w ->
                w.copy(
                    startMs = spec.chunkOffsetMs + w.startMs,
                    endMs = spec.chunkOffsetMs + w.endMs
                )
            }
            val normLang = if (parsed.words.isNotEmpty() && !parsed.languageCode.isNullOrBlank()) {
                TranscriptionLanguages.normalizeCode(parsed.languageCode)
                    .takeIf { it != TranscriptionLanguages.AUTO_DETECT_CODE }
            } else {
                null
            }
            return ChunkOutput(
                words = shiftedWords,
                langCode = normLang,
                langWordCount = parsed.words.size,
                confidence = if (parsed.words.isNotEmpty()) parsed.confidence else null
            )
        }

        suspend fun recordChunkCompleted(spec: ChunkSpec, output: ChunkOutput) {
            var completedDurationMs = 0L
            var completedCount = 0
            val snapshotWords = mutableListOf<Word>()
            stateMutex.withLock {
                chunkResults[spec.index] = output
                completedFlags[spec.index] = true
                for (i in 0 until totalChunks) {
                    if (completedFlags[i]) {
                        completedCount++
                        completedDurationMs += (specs[i].chunkEndMs - specs[i].chunkOffsetMs)
                        chunkResults[i]?.words?.let { snapshotWords.addAll(it) }
                    }
                }
            }
            progressMutex.withLock {
                val transcribedSec = if (completedCount >= totalChunks) {
                    totalAudioSec
                } else {
                    (completedDurationMs / 1000f).coerceIn(0f, totalAudioSec)
                }
                val chunkFrac = (transcribedSec / totalAudioSec).coerceIn(0f, 1f)
                val partialCleaned = if (snapshotWords.isNotEmpty()) {
                    CustomWordCorrector.applyToWords(
                        WordCleaner.cleanWords(AudioTimingRefiner.filterHallucinations(snapshotWords)),
                        customWords
                    )
                } else emptyList()

                onProgressUpdate(
                    TranscriptionProgressUpdate(
                        overallProgress = TranscriptionStage.TRANSCRIBE.stageToOverall(chunkFrac),
                        stage = TranscriptionStage.TRANSCRIBE,
                        transcribedAudioSec = transcribedSec,
                        totalAudioSec = totalAudioSec,
                        isGranular = true,
                        partialWords = partialCleaned
                    )
                )
            }
        }

        val semaphore = Semaphore(3)
        val rateLimitHit = AtomicBoolean(false)
        coroutineScope {
            specs.map { spec ->
                async {
                    if (rateLimitHit.get()) return@async
                    semaphore.withPermit {
                        coroutineContext.ensureActive()
                        if (rateLimitHit.get()) return@withPermit
                        try {
                            val output = processChunk(spec)
                            recordChunkCompleted(spec, output)
                        } catch (_: RateLimitTranscriptionException) {
                            rateLimitHit.set(true)
                        }
                    }
                }
            }.awaitAll()
        }

        if (rateLimitHit.get()) {
            for (spec in specs) {
                if (completedFlags[spec.index]) continue
                coroutineContext.ensureActive()
                val output = processChunk(spec)
                recordChunkCompleted(spec, output)
            }
        }

        for (i in 0 until totalChunks) {
            val output = chunkResults[i] ?: continue
            allWords.addAll(output.words)
            if (output.langCode != null && output.langWordCount > 0) {
                langVotes[output.langCode] = (langVotes[output.langCode] ?: 0) + output.langWordCount
            }
            if (output.confidence != null && output.langWordCount > 0) {
                confidenceSum += output.confidence.toDouble() * output.langWordCount
                confidenceWeight += output.langWordCount
            }
        }

        // STAGE 4: Build captions
        onProgressUpdate(
            TranscriptionProgressUpdate(
                overallProgress = TranscriptionStage.BUILD_CAPTIONS.stageToOverall(0.3f),
                stage = TranscriptionStage.BUILD_CAPTIONS,
                transcribedAudioSec = totalAudioSec,
                totalAudioSec = totalAudioSec,
                isGranular = false
            )
        )

        val speechOnly = AudioTimingRefiner.filterWordsInSilence(allWords, pcm, SAMPLE_RATE)
        val nonHallucinated = AudioTimingRefiner.filterHallucinations(speechOnly)
        val cleaned = WordCleaner.cleanWords(nonHallucinated)
        val refined = AudioTimingRefiner.refineWordTimings(cleaned, pcm, SAMPLE_RATE)
        val finalWords = CustomWordCorrector.applyToWords(refined, customWords)

        val detectedLang = if (requestedLang != TranscriptionLanguages.AUTO_DETECT_CODE) {
            requestedLang
        } else {
            langVotes.maxByOrNull { it.value }?.key
        }
        val detectedConf = if (requestedLang != TranscriptionLanguages.AUTO_DETECT_CODE) {
            1.0f
        } else if (confidenceWeight > 0) {
            (confidenceSum / confidenceWeight).toFloat().coerceIn(0f, 1f)
        } else {
            null
        }

        onProgressUpdate(
            TranscriptionProgressUpdate(
                overallProgress = 1.0f,
                stage = TranscriptionStage.BUILD_CAPTIONS,
                transcribedAudioSec = totalAudioSec,
                totalAudioSec = totalAudioSec,
                isGranular = true,
                partialWords = finalWords
            )
        )

        val elapsedSec = ((System.nanoTime() - startTimeNs) / 1_000_000_000.0).coerceAtLeast(0.05)
        val audioSec = clipDurationMs / 1000.0
        val memMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024)

        lastDiagnostics = TranscriptionDiagnostics(
            speedRatio = (audioSec / elapsedSec).toFloat(),
            modelUsed = "Gemini 3.5 Flash ($netLabel)",
            peakMemoryMb = memMb,
            wordCount = finalWords.size,
            detectedLanguageCode = detectedLang,
            languageConfidence = detectedConf
        )

        AppErrorReporter.resolve("CloudTranscription")
        AppErrorReporter.resolve("AudioExtractor")
        TranscriptionResult(
            words = finalWords,
            detectedLanguageCode = detectedLang,
            languageConfidence = detectedConf
        )
    }

    /**
     * Transcribes a single 16 kHz mono PCM window (typically ~30s) online via Gemini without
     * requiring the entire video's audio in RAM at once. Timestamps returned are relative to the
     * start of [pcm16kMono] (0..windowDurationMs).
     */
    suspend fun transcribePcmWindow(
        pcm16kMono: FloatArray,
        allowMobileData: Boolean = true,
        languageCode: String = TranscriptionLanguages.AUTO_DETECT_CODE
    ): List<Word> = withContext(Dispatchers.IO) {
        if (pcm16kMono.isEmpty() || isSilentPcm(pcm16kMono)) {
            return@withContext emptyList()
        }
        val apiKey = requireConfiguredApiKey()
        val blockReason = networkMonitor.checkOnlineAllowed(
            allowMobileData = allowMobileData,
            actionLabel = "online transcription"
        )
        if (blockReason != null) {
            throw IllegalStateException(blockReason)
        }

        val windowDurationMs = ((pcm16kMono.size.toLong() * 1000L) / SAMPLE_RATE).coerceAtLeast(100L)
        val requestedLang = TranscriptionLanguages.normalizeCode(languageCode)
        val wavBytes = encodePcm16kMonoToWav(pcm16kMono)
        val langClause = if (requestedLang != TranscriptionLanguages.AUTO_DETECT_CODE) {
            val langName = TranscriptionLanguages.displayNameFor(requestedLang)
            "\nThe spoken language is $langName ($requestedLang). Transcribe in $langName using its native script."
        } else {
            "\nAuto-detect the spoken language, preserve its native script, and report ISO code in `languageCode` and your confidence (0.0-1.0) in `confidence`."
        }
        val promptText = """
            Transcribe all spoken words in this audio segment (duration ${windowDurationMs}ms).
            Return accurate word-level timestamps (`startMs` and `endMs` relative to the start of this segment, within 0..$windowDurationMs).
            If there is no speech (only silence or music/noise), return an empty `words` array and do not invent filler like "thanks for watching".$langClause
        """.trimIndent()

        val requestJson = buildGeminiAudioRequestJson(
            wavBytes = wavBytes,
            promptText = promptText,
            responseSchema = buildTranscriptResponseSchema()
        )
        val responseText = executeGeminiRequest(apiKey, requestJson)
        val parsed = parseChunkResponseJson(responseText, windowDurationMs)
        val speechOnly = AudioTimingRefiner.filterWordsInSilence(parsed.words, pcm16kMono, SAMPLE_RATE)
        val nonHallucinated = AudioTimingRefiner.filterHallucinations(speechOnly)
        WordCleaner.cleanWords(nonHallucinated)
    }

    /**
     * Transcribes short microphone audio online using Gemini REST API (`gemini-3.5-flash`).
     */
    suspend fun transcribeMicDictation(
        pcm16kMono: FloatArray,
        allowMobileData: Boolean,
        asCustomVocabularyList: Boolean = true
    ): String = withContext(Dispatchers.IO) {
        val apiKey = requireConfiguredApiKey()
        val blockReason = networkMonitor.checkOnlineAllowed(
            allowMobileData = allowMobileData,
            actionLabel = "online microphone speech recognition"
        )
        if (blockReason != null) {
            throw IllegalStateException(blockReason)
        }

        if (pcm16kMono.isEmpty() || isSilentPcm(pcm16kMono)) {
            throw IllegalStateException("No speech captured from microphone. Please speak clearly and try again.")
        }

        val wavBytes = encodePcm16kMonoToWav(pcm16kMono)
        val instruction = if (asCustomVocabularyList) {
            "Transcribe the spoken words from this microphone recording into a clean comma-separated list of custom names, brands, or terms. Return only the words."
        } else {
            "Transcribe the spoken audio from this microphone recording accurately."
        }

        val requestJson = buildGeminiAudioRequestJson(
            wavBytes = wavBytes,
            promptText = instruction,
            responseSchema = buildDictationResponseSchema()
        )
        val rawJson = executeGeminiRequest(apiKey, requestJson)

        try {
            val obj = JSONObject(rawJson)
            val dictated = obj.optString("text", "").trim()
            if (dictated.isBlank()) {
                throw IllegalStateException("No speech detected in microphone recording.")
            }
            AppErrorReporter.resolve("CloudTranscription")
            dictated
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is IllegalStateException) throw e
            AppErrorReporter.report("CloudTranscription", e, "Failed to read online microphone response.", showBanner = true)
            throw IllegalStateException("Failed to read online microphone response.", e)
        }
    }

    private fun requireConfiguredApiKey(): String {
        val key = ApiKeyErrorFormatter.normalizePastedApiKey(apiKeyProvider())
        if (key.isEmpty() || key == "GEMINI_API_KEY_DEFAULT_VALUE") {
            val msg = "Gemini API key is not configured. Add your Transcription API key in Settings, or switch to On-device transcription."
            AppErrorReporter.report("CloudTranscription", IllegalStateException(msg), msg, showBanner = true)
            throw MissingTranscriptionKeyException(msg)
        }
        AppErrorReporter.resolve("CloudTranscription")
        return key
    }

    private suspend fun executeGeminiRequest(apiKey: String, payloadJson: JSONObject): String {
        val targets: List<Pair<String?, String>> = if (isDefaultRemoteEndpoint()) {
            GeminiModels.orderedModels().map { modelId -> modelId to GeminiModels.endpointFor(modelId) }
        } else {
            listOf(null to endpointBaseUrl)
        }
        val body = payloadJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType())

        for ((index, target) in targets.withIndex()) {
            coroutineContext.ensureActive()
            if (!networkMonitor.isOnline()) {
                throw IllegalStateException("No internet connection")
            }
            val (modelId, targetUrl) = target
            val request = Request.Builder()
                .url(targetUrl)
                .addHeader("x-goog-api-key", apiKey)
                .post(body)
                .build()

            val call = httpClient.newCall(request)
            val cancelHandle = coroutineContext[CoroutineJob]?.invokeOnCompletion { cause ->
                if (cause != null) call.cancel()
            }
            var shouldFallbackToNext = false
            val resultText: String? = try {
                call.execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val friendly = ApiKeyErrorFormatter.formatGeminiHttpError(
                            code = response.code,
                            httpMessage = response.message,
                            rawBody = rawBody,
                            retryAfterHeader = response.header("Retry-After"),
                            sensitiveKeys = arrayOf(apiKey)
                        )
                        val ex = when {
                            response.code == 400 || response.code == 401 || response.code == 403 ->
                                InvalidTranscriptionKeyException(friendly)
                            response.code == 429 ->
                                RateLimitTranscriptionException(friendly)
                            else ->
                                IllegalStateException(friendly)
                        }
                        if (isDefaultRemoteEndpoint() && index < targets.lastIndex && GeminiModels.shouldFallback(response.code)) {
                            shouldFallbackToNext = true
                            null
                        } else {
                            AppErrorReporter.report("CloudTranscription", ex, friendly, showBanner = true)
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
                val msg = ApiKeyErrorFormatter.redactApiKeys(
                    ste.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "Online transcription timed out. Check your connection and retry.",
                    apiKey
                )
                val wrapped = IllegalStateException(msg, ste)
                AppErrorReporter.report("CloudTranscription", wrapped, msg, showBanner = true)
                throw wrapped
            } catch (ioe: IOException) {
                if (!networkMonitor.isOnline()) {
                    val offlineEx = IllegalStateException("No internet connection", ioe)
                    AppErrorReporter.report("CloudTranscription", offlineEx, "No internet connection", showBanner = true)
                    throw offlineEx
                }
                val detail = ApiKeyErrorFormatter.redactApiKeys(
                    ioe.localizedMessage?.takeIf { it.isNotBlank() } ?: "connection failed",
                    apiKey
                )
                val msg = "Network error during online transcription: $detail"
                val wrapped = IllegalStateException(msg, ioe)
                AppErrorReporter.report("CloudTranscription", wrapped, msg, showBanner = true)
                throw wrapped
            } catch (ise: IllegalStateException) {
                throw ise
            } catch (e: Exception) {
                val msg = ApiKeyErrorFormatter.redactApiKeys(
                    e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Online transcription failed.",
                    apiKey
                )
                AppErrorReporter.report("CloudTranscription", e, msg, showBanner = true)
                throw IllegalStateException(msg, e)
            } finally {
                cancelHandle?.dispose()
            }

            if (resultText != null) {
                return resultText
            }
            if (!shouldFallbackToNext) {
                break
            }
        }
        throw IllegalStateException("Online transcription failed.")
    }

    internal fun extractCandidateText(rawResponseJson: String): String {
        val root = JSONObject(rawResponseJson)
        val candidates = root.optJSONArray("candidates")
            ?: throw IllegalStateException("Cloud transcription returned no candidates.")
        if (candidates.length() == 0) {
            throw IllegalStateException("Cloud transcription returned an empty candidates list.")
        }
        val content = candidates.optJSONObject(0)?.optJSONObject("content")
            ?: throw IllegalStateException("Cloud transcription returned no content.")
        val parts = content.optJSONArray("parts")
            ?: throw IllegalStateException("Cloud transcription returned no parts.")
        val text = (0 until parts.length())
            .asSequence()
            .mapNotNull { idx -> parts.optJSONObject(idx)?.optString("text", "")?.takeIf { it.isNotBlank() } }
            .firstOrNull()
            ?: throw IllegalStateException("Cloud transcription returned an empty response.")
        return text
    }

    internal fun buildGeminiAudioRequestJson(
        wavBytes: ByteArray,
        promptText: String,
        responseSchema: JSONObject
    ): JSONObject {
        val base64Audio = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
        val audioPart = JSONObject().put(
            "inlineData",
            JSONObject()
                .put("mimeType", "audio/wav")
                .put("data", base64Audio)
        )
        val textPart = JSONObject().put("text", promptText)
        val contentObj = JSONObject().put(
            "parts",
            JSONArray().put(audioPart).put(textPart)
        )
        val genConfig = JSONObject()
            .put("responseMimeType", "application/json")
            .put("responseSchema", responseSchema)

        return JSONObject()
            .put("contents", JSONArray().put(contentObj))
            .put("generationConfig", genConfig)
    }

    private fun buildTranscriptResponseSchema(): JSONObject {
        val wordProps = JSONObject()
            .put("text", JSONObject().put("type", "STRING").put("description", "A single spoken word with trailing punctuation attached if spoken"))
            .put("startMs", JSONObject().put("type", "INTEGER").put("description", "Start offset in milliseconds from the beginning of this audio segment"))
            .put("endMs", JSONObject().put("type", "INTEGER").put("description", "End offset in milliseconds from the beginning of this audio segment"))
        val wordItem = JSONObject()
            .put("type", "OBJECT")
            .put("properties", wordProps)
            .put("required", JSONArray().put("text").put("startMs").put("endMs"))

        val rootProps = JSONObject()
            .put("languageCode", JSONObject().put("type", "STRING").put("description", "ISO 639-1 two-letter language code of spoken speech"))
            .put("confidence", JSONObject().put("type", "NUMBER").put("description", "Confidence score from 0.0 to 1.0"))
            .put("words", JSONObject().put("type", "ARRAY").put("items", wordItem))

        return JSONObject()
            .put("type", "OBJECT")
            .put("properties", rootProps)
            .put("required", JSONArray().put("words"))
    }

    private fun buildDictationResponseSchema(): JSONObject {
        val props = JSONObject()
            .put("text", JSONObject().put("type", "STRING").put("description", "Clean transcribed speech formatted as comma-separated terms or clean text"))
        return JSONObject()
            .put("type", "OBJECT")
            .put("properties", props)
            .put("required", JSONArray().put("text"))
    }

    internal data class ParsedChunkJson(
        val words: List<Word>,
        val languageCode: String?,
        val confidence: Float?
    )

    internal fun parseChunkResponseJson(rawJson: String, maxDurationMs: Long): ParsedChunkJson {
        val root = JSONObject(rawJson)
        val lang = root.optString("languageCode", "").trim().takeIf { it.isNotBlank() }
        val conf = if (root.has("confidence") && !root.isNull("confidence")) {
            root.optDouble("confidence", Double.NaN).takeIf { !it.isNaN() }?.toFloat()?.coerceIn(0f, 1f)
        } else {
            null
        }
        val wordsArray = root.optJSONArray("words") ?: return ParsedChunkJson(emptyList(), lang, conf)
        val result = mutableListOf<Word>()
        for (i in 0 until wordsArray.length()) {
            val item = wordsArray.optJSONObject(i) ?: continue
            val text = item.optString("text", "").trim()
            if (text.isBlank()) continue
            val start = item.optLong("startMs", 0L).coerceIn(0L, maxDurationMs)
            val end = item.optLong("endMs", start + 120L).coerceIn(start + 40L, maxDurationMs.coerceAtLeast(start + 40L))
            result.add(Word(text = text, startMs = start, endMs = end))
        }
        return ParsedChunkJson(result, lang, conf)
    }

    private fun isSilentPcm(pcm: FloatArray): Boolean {
        var maxAbs = 0f
        val step = (pcm.size / 4000).coerceAtLeast(1)
        var i = 0
        while (i < pcm.size) {
            val a = kotlin.math.abs(pcm[i])
            if (a > maxAbs) maxAbs = a
            if (maxAbs > 0.004f) return false
            i += step
        }
        return true
    }

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .callTimeout(300, TimeUnit.SECONDS)
            .build()

        fun encodePcm16kMonoToWav(pcm: FloatArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
            val numSamples = pcm.size
            val dataSize = numSamples * 2
            val totalSize = 36 + dataSize
            val out = ByteArrayOutputStream(44 + dataSize)

            fun writeStr(s: String) {
                out.write(s.toByteArray(Charsets.US_ASCII))
            }

            fun writeIntLE(v: Int) {
                out.write(v and 0xFF)
                out.write((v shr 8) and 0xFF)
                out.write((v shr 16) and 0xFF)
                out.write((v shr 24) and 0xFF)
            }

            fun writeShortLE(v: Int) {
                out.write(v and 0xFF)
                out.write((v shr 8) and 0xFF)
            }

            writeStr("RIFF")
            writeIntLE(totalSize)
            writeStr("WAVE")
            writeStr("fmt ")
            writeIntLE(16)
            writeShortLE(1)
            writeShortLE(1)
            writeIntLE(sampleRate)
            writeIntLE(sampleRate * 2)
            writeShortLE(2)
            writeShortLE(16)
            writeStr("data")
            writeIntLE(dataSize)

            for (sample in pcm) {
                val s = (sample.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767)
                writeShortLE(s)
            }
            return out.toByteArray()
        }
    }
}
