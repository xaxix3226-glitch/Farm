package com.example.domain.transcription

import android.content.Context
import android.util.Log
import com.example.domain.TranscriptionDiagnostics
import com.example.domain.model.Word
import com.example.util.AppErrorReporter
import com.example.util.NetworkMonitor
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

private const val TAG = "CloudTranscription"
private const val SAMPLE_RATE = 16000
private const val MAX_CHUNK_DURATION_MS = 240_000L // 4 min -> ~7.68 MB WAV (well under 20 MB limit)

/**
 * Online speech-to-text provider backed by Firebase AI Logic (`gemini-3.8-flash`).
 * Works seamlessly over mobile data or Wi-Fi and verifies connectivity before making requests.
 */
class CloudTranscriptionProvider(
    private val context: Context,
    private val networkMonitor: NetworkMonitor
) : TranscriptionProvider {

    var lastDiagnostics: TranscriptionDiagnostics? = null
        private set

    private val wordsSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "words" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "text" to Schema.string(
                                description = "A single spoken word with trailing punctuation attached if spoken"
                            ),
                            "startMs" to Schema.integer(
                                description = "Start offset in milliseconds from the beginning of this audio clip"
                            ),
                            "endMs" to Schema.integer(
                                description = "End offset in milliseconds from the beginning of this audio clip"
                            )
                        )
                    ),
                    description = "Chronological word-level transcript entries"
                )
            )
        )
    }

    private val transcriptModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = wordsSchema
            }
        )
    }

    private val dictationSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "text" to Schema.string(
                    description = "Clean transcribed speech formatted as comma-separated terms or clean text"
                )
            )
        )
    }

    private val dictationModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = dictationSchema
            }
        )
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
    ): List<Word> = withContext(Dispatchers.IO) {
        val blockReason = networkMonitor.checkOnlineAllowed(
            allowMobileData = allowMobileData,
            actionLabel = "online transcription"
        )
        if (blockReason != null) {
            throw IllegalStateException(blockReason)
        }

        val netLabel = networkMonitor.currentStatus().label
        val clipDurationMs = (clipAudioRange.endMs - clipAudioRange.startMs).coerceAtLeast(100L)
        val startTimeNs = System.nanoTime()

        onProgress(0.05f)
        val pcm = AudioExtractor.extractClipAudioPcm(
            context = context,
            sourceUriString = clipAudioRange.sourceUri,
            startMs = clipAudioRange.startMs,
            endMs = clipAudioRange.endMs,
            onProgress = { p -> onProgress(0.05f + (p * 0.35f)) },
            throwOnFailure = true
        )

        coroutineContext.ensureActive()

        if (pcm.isEmpty() || isSilentPcm(pcm)) {
            onProgress(1.0f)
            lastDiagnostics = TranscriptionDiagnostics(
                speedRatio = 1f,
                modelUsed = "Gemini 3.8 Flash ($netLabel)",
                peakMemoryMb = 0L,
                wordCount = 0
            )
            return@withContext emptyList()
        }

        val samplesPerChunk = ((MAX_CHUNK_DURATION_MS * SAMPLE_RATE) / 1000L).toInt()
        val totalChunks = ((pcm.size + samplesPerChunk - 1) / samplesPerChunk).coerceAtLeast(1)
        val allWords = mutableListOf<Word>()

        for (chunkIndex in 0 until totalChunks) {
            coroutineContext.ensureActive()

            // Re-verify network before each chunk upload
            val chunkBlock = networkMonitor.checkOnlineAllowed(allowMobileData, "online transcription")
            if (chunkBlock != null) {
                throw IllegalStateException(chunkBlock)
            }

            val fromSample = chunkIndex * samplesPerChunk
            val toSample = minOf(fromSample + samplesPerChunk, pcm.size)
            val chunkPcm = pcm.copyOfRange(fromSample, toSample)
            val chunkOffsetMs = (fromSample.toLong() * 1000L) / SAMPLE_RATE
            val chunkDurationMs = ((chunkPcm.size.toLong() * 1000L) / SAMPLE_RATE).coerceAtLeast(100L)

            val wavBytes = encodePcm16kMonoToWav(chunkPcm)
            val hintClause = if (customWords.isNotBlank()) {
                "\nPay special attention to spelling these custom names/brands/terms accurately: $customWords."
            } else {
                ""
            }
            val promptText = """
                Transcribe all spoken words in this audio segment (duration ${chunkDurationMs}ms).
                Return accurate word-level timestamps (`startMs` and `endMs` relative to the start of this segment, within 0..$chunkDurationMs).
                If there is no speech, return an empty `words` array.$hintClause
            """.trimIndent()

            val baseProg = 0.40f + (chunkIndex.toFloat() / totalChunks.toFloat()) * 0.55f
            onProgress(baseProg)

            val responseText = try {
                withTimeout(60_000L) {
                    val response = transcriptModel.generateContent(
                        content {
                            inlineData(wavBytes, "audio/wav")
                            text(promptText)
                        }
                    )
                    response.text ?: throw IllegalStateException("Cloud transcription returned an empty response.")
                }
            } catch (e: TimeoutCancellationException) {
                val wrapped = IllegalStateException("Online transcription timed out after 60 seconds. Check your connection and retry.", e)
                AppErrorReporter.report("CloudTranscription", wrapped, wrapped.message, showBanner = false)
                throw wrapped
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Online transcription failed."
                AppErrorReporter.report("CloudTranscription", e, msg, showBanner = false)
                throw IllegalStateException(msg, e)
            }

            val parsedChunkWords = parseWordsJson(responseText, chunkDurationMs)
            parsedChunkWords.forEach { w ->
                allWords.add(
                    w.copy(
                        startMs = chunkOffsetMs + w.startMs,
                        endMs = chunkOffsetMs + w.endMs
                    )
                )
            }
        }

        val cleaned = WordCleaner.cleanWords(allWords)
        val refined = AudioTimingRefiner.refineWordTimings(cleaned, pcm)
        onProgress(1.0f)

        val elapsedSec = ((System.nanoTime() - startTimeNs) / 1_000_000_000.0).coerceAtLeast(0.05)
        val audioSec = clipDurationMs / 1000.0
        val memMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024)

        lastDiagnostics = TranscriptionDiagnostics(
            speedRatio = (audioSec / elapsedSec).toFloat(),
            modelUsed = "Gemini 3.8 Flash ($netLabel)",
            peakMemoryMb = memMb,
            wordCount = refined.size
        )

        refined
    }

    /**
     * Transcribes short microphone audio online using Firebase AI Logic (`gemini-3.8-flash`).
     * Requires an active internet connection (mobile data or Wi-Fi).
     */
    suspend fun transcribeMicDictation(
        pcm16kMono: FloatArray,
        allowMobileData: Boolean,
        asCustomVocabularyList: Boolean = true
    ): String = withContext(Dispatchers.IO) {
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

        val rawJson = try {
            withTimeout(60_000L) {
                val response = dictationModel.generateContent(
                    content {
                        inlineData(wavBytes, "audio/wav")
                        text(instruction)
                    }
                )
                response.text ?: throw IllegalStateException("Empty dictation response from server.")
            }
        } catch (e: TimeoutCancellationException) {
            val wrapped = IllegalStateException("Online microphone request timed out. Please try again.", e)
            AppErrorReporter.report("CloudTranscription", wrapped, wrapped.message, showBanner = false)
            throw wrapped
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val msg = e.localizedMessage ?: "Online microphone recognition failed."
            AppErrorReporter.report("CloudTranscription", e, msg, showBanner = false)
            throw IllegalStateException(msg, e)
        }

        try {
            val obj = JSONObject(rawJson)
            val dictated = obj.optString("text", "").trim()
            if (dictated.isBlank()) {
                throw IllegalStateException("No speech detected in microphone recording.")
            }
            dictated
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is IllegalStateException) throw e
            AppErrorReporter.report("CloudTranscription", e, "Failed to read online microphone response.", showBanner = false)
            throw IllegalStateException("Failed to read online microphone response.", e)
        }
    }

    private fun parseWordsJson(rawJson: String, maxDurationMs: Long): List<Word> {
        val root = JSONObject(rawJson)
        val wordsArray = root.optJSONArray("words") ?: return emptyList()
        val result = mutableListOf<Word>()
        for (i in 0 until wordsArray.length()) {
            val item = wordsArray.optJSONObject(i) ?: continue
            val text = item.optString("text", "").trim()
            if (text.isBlank()) continue
            val start = item.optLong("startMs", 0L).coerceIn(0L, maxDurationMs)
            val end = item.optLong("endMs", start + 120L).coerceIn(start + 40L, maxDurationMs.coerceAtLeast(start + 40L))
            result.add(Word(text = text, startMs = start, endMs = end))
        }
        return result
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
            writeIntLE(16) // PCM fmt chunk size
            writeShortLE(1) // PCM format = 1
            writeShortLE(1) // Mono = 1 channel
            writeIntLE(sampleRate)
            writeIntLE(sampleRate * 2) // Byte rate = SampleRate * NumChannels * BitsPerSample/8
            writeShortLE(2) // Block align = NumChannels * BitsPerSample/8
            writeShortLE(16) // Bits per sample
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
