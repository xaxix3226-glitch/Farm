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
    val wordCount: Int = 0,
    val isMockTranscript: Boolean = false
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

        val selectedModelId = modelManager?.selectedModelId?.value ?: "ggml-tiny.en.bin"
        val modelFile: File? = modelManager?.getModelFile(selectedModelId)

        // 1. Verify model is available if modelManager is provided
        val isModelReady = modelFile != null && modelFile.exists() && modelFile.length() > 1024

        // 2. Verify Native library / Fallback for JVM & Emulator environments
        if (!WhisperNative.isNativeLoaded || !isModelReady) {
            if (BuildConfig.DEBUG || context == null || !isModelReady) {
                // In Debug / Simulator mode without native arm64 NDK build or before model download:
                // use deterministic simulated transcription
                val mockResult = MockTranscriptionProvider().transcribe(clipAudioRange, onProgress)
                lastDiagnostics = TranscriptionDiagnostics(
                    speedRatio = 4.8f,
                    modelUsed = "${selectedModelId} (Simulated)",
                    peakMemoryMb = 85L,
                    wordCount = mockResult.size,
                    isMockTranscript = true
                )
                return@withContext mockResult
            } else {
                throw IllegalStateException("Failed to load native whisper.cpp library: ${WhisperNative.loadError ?: "Library not found"}")
            }
        }

        // 3. Initialize native context if needed (reused across batch)
        val validModelFile = requireNotNull(modelFile)
        if (activeContextPtr == 0L || loadedModelPath != validModelFile.absolutePath) {
            releaseModelContext()
            activeContextPtr = WhisperNative.initContext(validModelFile.absolutePath)
            if (activeContextPtr == 0L) {
                throw IllegalStateException("Failed to initialize whisper context with model: ${validModelFile.name}")
            }
            loadedModelPath = validModelFile.absolutePath
        }

        // 4. Extract audio PCM (16 kHz mono float)
        val pcm = if (context != null) {
            onProgress(0.05f)
            AudioExtractor.extractClipAudioPcm(
                context = context,
                sourceUriString = clipAudioRange.sourceUri,
                startMs = clipAudioRange.startMs,
                endMs = clipAudioRange.endMs,
                onProgress = { pcmProg -> onProgress(0.05f + (pcmProg * 0.35f)) }
            )
        } else {
            FloatArray(0)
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
            wordCount = refinedWords.size,
            isMockTranscript = false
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
