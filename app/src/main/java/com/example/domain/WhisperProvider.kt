package com.example.domain

import android.content.Context
import com.example.BuildConfig
import com.example.domain.model.Word
import com.example.domain.transcription.AudioExtractor
import com.example.domain.transcription.AudioTimingRefiner
import com.example.domain.transcription.WhisperModelManager
import com.example.domain.transcription.WordCleaner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

data class TranscriptionDiagnostics(
    val speedRatio: Float = 0f,
    val modelUsed: String = "None",
    val peakMemoryMb: Long = 0L,
    val wordCount: Int = 0
)

/**
 * High-performance on-device transcription provider backed by whisper.cpp via JNI.
 * Communicates with the native library using [WhisperNative].
 */
class WhisperProvider(
    private val context: Context? = null,
    private val modelManager: WhisperModelManager? = null
) : TranscriptionProvider {

    constructor() : this(null, null)
    constructor(context: Context) : this(context, null)

    private var activeContextPtr: Long = 0L
    private var loadedModelPath: String? = null

    var lastDiagnostics: TranscriptionDiagnostics? = null
        private set

    /**
     * Checks if the whisper.cpp native shared library is loaded and operational.
     */
    fun isNativeLoaded(): Boolean = WhisperNative.isNativeLoaded

    /**
     * Native bridge helper: Initializes whisper model context directly from file.
     */
    fun initContext(modelPath: String): Long {
        if (!WhisperNative.isNativeLoaded) return 0L
        return WhisperNative.initContext(modelPath)
    }

    /**
     * Native bridge helper: Frees native whisper context pointer.
     */
    fun freeContext(contextPtr: Long) {
        if (WhisperNative.isNativeLoaded && contextPtr != 0L) {
            WhisperNative.freeContext(contextPtr)
        }
    }

    /**
     * Native bridge helper: Transcribes raw 16 kHz float PCM audio samples using whisper.cpp.
     */
    fun transcribeTokens(
        contextPtr: Long,
        samples: FloatArray,
        numThreads: Int = 4
    ): Array<WhisperWordJni> {
        if (!WhisperNative.isNativeLoaded || contextPtr == 0L) return emptyArray()
        return WhisperNative.transcribeTokens(contextPtr, samples, numThreads)
    }

    /**
     * Transcribes raw 16 kHz mono float PCM samples directly into cleaned [Word] objects.
     */
    fun transcribeSamples(samples: FloatArray, numThreads: Int = 4): List<Word> {
        if (!WhisperNative.isNativeLoaded || activeContextPtr == 0L) {
            return emptyList()
        }
        val jniWords = WhisperNative.transcribeTokens(activeContextPtr, samples, numThreads)
        val rawWords = jniWords.map {
            Word(text = it.text, startMs = it.startMs, endMs = it.endMs)
        }
        return WordCleaner.cleanWords(rawWords)
    }

    /**
     * Transcribes [clipAudioRange] using whisper.cpp with token timestamps.
     * Keeps model loaded across a batch, releases on [releaseModelContext] or [release].
     */
    override suspend fun transcribe(
        clipAudioRange: ClipAudioRange,
        onProgress: (Float) -> Unit
    ): List<Word> = withContext(Dispatchers.IO) {
        val clipDurationMs = (clipAudioRange.endMs - clipAudioRange.startMs).coerceAtLeast(100L)
        val startTimeNs = System.nanoTime()

        // 1. Verify native engine & model availability (never return mock/sample captions)
        if (!WhisperNative.isNativeLoaded) {
            throw IllegalStateException("On-device transcription engine not loaded: ${WhisperNative.loadError ?: "library clipfarm_whisper not found"}. Try Online transcription or retry.")
        }
        val selectedModelId = modelManager?.selectedModelId?.value ?: "ggml-tiny.en.bin"
        val modelFile: File? = modelManager?.getModelFile(selectedModelId)
        val isModelReady = modelFile != null && modelFile.exists() && modelFile.length() > 1024
        if (!isModelReady) {
            throw IllegalStateException("On-device model ($selectedModelId) is not downloaded. Download the model or switch to Online transcription.")
        }
        val appContext = context
            ?: throw IllegalStateException("Application context is required for on-device audio extraction.")

        // 2. Initialize native context if needed (reused across batch)
        val validModelFile = requireNotNull(modelFile)
        if (activeContextPtr == 0L || loadedModelPath != validModelFile.absolutePath) {
            releaseModelContext()
            activeContextPtr = WhisperNative.initContext(validModelFile.absolutePath)
            if (activeContextPtr == 0L) {
                throw IllegalStateException("Failed to initialize on-device model (${validModelFile.name}). Retry or switch to Online transcription.")
            }
            loadedModelPath = validModelFile.absolutePath
        }

        // 3. Extract audio PCM (16 kHz mono float)
        onProgress(0.05f)
        val pcm = AudioExtractor.extractClipAudioPcm(
            context = appContext,
            sourceUriString = clipAudioRange.sourceUri,
            startMs = clipAudioRange.startMs,
            endMs = clipAudioRange.endMs,
            onProgress = { pcmProg -> onProgress(0.05f + (pcmProg * 0.35f)) },
            throwOnFailure = true
        )
        if (pcm.isEmpty()) {
            throw IllegalStateException("No audio samples could be decoded for this clip range.")
        }

        coroutineContext.ensureActive()

        // 5. Thread count: min(4, availableProcessors)
        val numThreads = minOf(4, Runtime.getRuntime().availableProcessors()).coerceAtLeast(1)

        val rawWords = mutableListOf<Word>()

        // 6. Windowing: For clips longer than 5 minutes (300,000 ms), transcribe in 30-second windows with 2s overlap
        val fiveMinutesMs = 300_000L
        if (clipDurationMs > fiveMinutesMs && pcm.isNotEmpty()) {
            val samplesPerSec = 16000
            val windowSec = 30
            val overlapSec = 2
            val stepSec = windowSec - overlapSec

            val samplesPerWindow = windowSec * samplesPerSec
            val samplesPerStep = stepSec * samplesPerSec

            var currentSampleOffset = 0
            var windowIndex = 0
            val totalWindows = (pcm.size + samplesPerStep - 1) / samplesPerStep

            while (currentSampleOffset < pcm.size) {
                coroutineContext.ensureActive()
                val windowEnd = minOf(currentSampleOffset + samplesPerWindow, pcm.size)
                val windowSamples = pcm.copyOfRange(currentSampleOffset, windowEnd)
                val windowOffsetMs = (currentSampleOffset.toLong() * 1000L) / samplesPerSec

                val nativeWords = WhisperNative.transcribeTokens(activeContextPtr, windowSamples, numThreads)
                for (nw in nativeWords) {
                    rawWords.add(
                        Word(
                            text = nw.text,
                            startMs = windowOffsetMs + nw.startMs,
                            endMs = windowOffsetMs + nw.endMs
                        )
                    )
                }

                currentSampleOffset += samplesPerStep
                windowIndex++
                val inferenceProg = 0.40f + ((windowIndex.toFloat() / totalWindows.toFloat()) * 0.55f)
                onProgress(inferenceProg)
            }
        } else if (pcm.isNotEmpty()) {
            // Standard single-pass inference for clips <= 5 minutes
            onProgress(0.50f)
            val nativeWords = WhisperNative.transcribeTokens(activeContextPtr, pcm, numThreads)
            onProgress(0.92f)

            for (nw in nativeWords) {
                rawWords.add(Word(text = nw.text, startMs = nw.startMs, endMs = nw.endMs))
            }
        }

        // 7. Filter hallucinations and clean words
        val nonHallucinated = AudioTimingRefiner.filterHallucinations(rawWords)
        val cleanedWords = WordCleaner.cleanWords(nonHallucinated)

        // 8. Timing refinement: snap to audio energy onsets in 10ms hops, enforce monotonic times
        val refinedWords = if (pcm.isNotEmpty()) {
            AudioTimingRefiner.refineWordTimings(cleanedWords, pcm)
        } else {
            cleanedWords
        }
        onProgress(1.0f)

        // 9. Record diagnostics
        val elapsedSec = (System.nanoTime() - startTimeNs) / 1_000_000_000.0
        val audioSec = clipDurationMs / 1000.0
        val speedRatio = if (elapsedSec > 0) (audioSec / elapsedSec).toFloat() else 1.0f
        val peakMemMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024)

        lastDiagnostics = TranscriptionDiagnostics(
            speedRatio = speedRatio,
            modelUsed = validModelFile.nameWithoutExtension,
            peakMemoryMb = peakMemMb,
            wordCount = refinedWords.size
        )

        refinedWords
    }

    fun releaseModelContext() {
        if (activeContextPtr != 0L) {
            WhisperNative.freeContext(activeContextPtr)
            activeContextPtr = 0L
            loadedModelPath = null
        }
    }

    fun release() {
        releaseModelContext()
    }
}
