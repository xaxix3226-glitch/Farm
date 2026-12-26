package com.example.domain

import android.content.Context
import com.example.domain.model.Word
import com.example.domain.transcription.AudioExtractor
import com.example.domain.transcription.AudioTimingRefiner
import com.example.domain.transcription.CustomWordCorrector
import com.example.domain.transcription.TranscriptionLanguages
import com.example.domain.transcription.TranscriptionProgressUpdate
import com.example.domain.transcription.TranscriptionResult
import com.example.domain.transcription.TranscriptionStage
import com.example.domain.transcription.WhisperModelManager
import com.example.domain.transcription.WordCleaner
import com.example.util.AppErrorReporter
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
    val detectedLanguageCode: String? = null,
    val languageConfidence: Float? = null
)

class WhisperModelMemoryException(
    val modelId: String,
    val fallbackModelId: String,
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

class WhisperModelLoadException(
    val modelId: String,
    val previousModelId: String,
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

/**
 * High-performance on-device transcription provider backed by whisper.cpp via JNI.
 * Extracts 16 kHz mono float audio, skips silent sections via VAD, and transcribes
 * in ~30-second chunks for low memory footprint (4-6 GB RAM) and live progress updates.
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

    internal var hasTestHookOverrides: Boolean = false
        private set

    internal var nativeLoadedCheck: () -> Boolean = { WhisperNative.isNativeLoaded }
        set(value) {
            field = value
            hasTestHookOverrides = true
        }
    internal var initContextFn: (String) -> Long = { WhisperNative.initContext(it) }
        set(value) {
            field = value
            hasTestHookOverrides = true
        }
    internal var audioExtractorFn: suspend (Context, String, Long, Long, (Float) -> Unit) -> FloatArray =
        { appContext, uri, startMs, endMs, onProgress ->
            AudioExtractor.extractClipAudioPcm(
                context = appContext,
                sourceUriString = uri,
                startMs = startMs,
                endMs = endMs,
                onProgress = onProgress,
                throwOnFailure = true
            )
        }
        set(value) {
            field = value
            hasTestHookOverrides = true
        }

    internal var transcribeWindowFn: (Long, FloatArray, Int, String, String) -> WhisperTranscriptionJniResult =
        { ptr, samples, threads, lang, prompt ->
            WhisperNative.transcribeTokensWithLanguage(
                contextPtr = ptr,
                samples = samples,
                numThreads = threads,
                languageCode = lang,
                initialPrompt = prompt
            )
        }
        set(value) {
            field = value
            hasTestHookOverrides = true
        }

    internal fun copyTestHooksTo(target: WhisperProvider) {
        if (!hasTestHookOverrides) return
        target.nativeLoadedCheck = nativeLoadedCheck
        target.initContextFn = initContextFn
        target.audioExtractorFn = audioExtractorFn
        target.transcribeWindowFn = transcribeWindowFn
    }

    fun isNativeLoaded(): Boolean = nativeLoadedCheck()

    fun initContext(modelPath: String): Long {
        if (!nativeLoadedCheck()) return 0L
        return initContextFn(modelPath)
    }

    fun freeContext(contextPtr: Long) {
        if (WhisperNative.isNativeLoaded && contextPtr != 0L) {
            WhisperNative.freeContext(contextPtr)
        }
    }

    fun transcribeTokens(
        contextPtr: Long,
        samples: FloatArray,
        numThreads: Int = 4
    ): Array<WhisperWordJni> {
        if (!WhisperNative.isNativeLoaded || contextPtr == 0L) return emptyArray()
        return WhisperNative.transcribeTokens(contextPtr, samples, numThreads)
    }

    fun transcribeSamples(
        samples: FloatArray,
        numThreads: Int = 4,
        languageCode: String = TranscriptionLanguages.AUTO_DETECT_CODE,
        customWords: String = ""
    ): List<Word> {
        if (!WhisperNative.isNativeLoaded || activeContextPtr == 0L) {
            return emptyList()
        }
        val jniRes = WhisperNative.transcribeTokensWithLanguage(
            contextPtr = activeContextPtr,
            samples = samples,
            numThreads = numThreads,
            languageCode = languageCode,
            initialPrompt = CustomWordCorrector.parseCustomWords(customWords).joinToString(", ")
        )
        val rawWords = jniRes.words.map {
            Word(text = it.text, startMs = it.startMs, endMs = it.endMs)
        }
        return CustomWordCorrector.applyToWords(WordCleaner.cleanWords(rawWords), customWords)
    }

    override suspend fun transcribe(
        clipAudioRange: ClipAudioRange,
        onProgress: (Float) -> Unit
    ): List<Word> {
        return transcribeDetailed(
            clipAudioRange = clipAudioRange,
            onProgressUpdate = { update -> onProgress(update.overallProgress) }
        ).words
    }

    suspend fun transcribeDetailed(
        clipAudioRange: ClipAudioRange,
        languageCode: String = TranscriptionLanguages.AUTO_DETECT_CODE,
        customWords: String = "",
        onProgressUpdate: (TranscriptionProgressUpdate) -> Unit = {},
        overrideModelId: String? = null
    ): TranscriptionResult = withContext(Dispatchers.IO) {
        val clipDurationMs = (clipAudioRange.endMs - clipAudioRange.startMs).coerceAtLeast(100L)
        val totalAudioSec = (clipDurationMs / 1000f).coerceAtLeast(0.1f)
        val startTimeNs = System.nanoTime()

        if (!nativeLoadedCheck()) {
            throw IllegalStateException(
                "On-device transcription engine not loaded: ${WhisperNative.loadError ?: "library clipfarm_whisper not found"}. Try Online transcription or retry."
            )
        }
        val selectedModelId = overrideModelId?.takeIf { it.isNotBlank() }
            ?: modelManager?.selectedModelId?.value
            ?: "fast"
        val modelFile: File? = modelManager?.getModelFile(selectedModelId)
        val isModelReady = modelManager != null && modelFile != null && modelManager.isModelFileValid(selectedModelId, modelFile)
        if (!isModelReady) {
            modelManager?.refreshDownloadedModels()
            throw IllegalStateException("On-device model ($selectedModelId) is not downloaded. Download the model or switch to Online transcription.")
        }
        val appContext = context
            ?: throw IllegalStateException("Application context is required for on-device audio extraction.")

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
        val pcm = audioExtractorFn(
            appContext,
            clipAudioRange.sourceUri,
            clipAudioRange.startMs,
            clipAudioRange.endMs
        ) { pcmProg ->
            onProgressUpdate(
                TranscriptionProgressUpdate(
                    overallProgress = TranscriptionStage.EXTRACT_AUDIO.stageToOverall(pcmProg),
                    stage = TranscriptionStage.EXTRACT_AUDIO,
                    transcribedAudioSec = 0f,
                    totalAudioSec = totalAudioSec,
                    isGranular = true
                )
            )
        }
        if (pcm.isEmpty()) {
            throw IllegalStateException("No audio samples could be decoded for this clip range.")
        }

        coroutineContext.ensureActive()

        // Pre-pass Voice Activity Detection: if entire clip is silence, skip model work & return empty cleanly.
        val speechSegments = AudioTimingRefiner.detectSpeechSegments(pcm)
        if (speechSegments.isEmpty()) {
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
                speedRatio = 1.0f,
                modelUsed = requireNotNull(modelFile).nameWithoutExtension,
                peakMemoryMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024),
                wordCount = 0
            )
            AppErrorReporter.resolve("WhisperProvider")
            AppErrorReporter.resolve("WhisperModelManager")
            AppErrorReporter.resolve("AudioExtractor")
            AppErrorReporter.resolve("WhisperNative")
            return@withContext TranscriptionResult(words = emptyList())
        }

        // STAGE 2: Load model
        onProgressUpdate(
            TranscriptionProgressUpdate(
                overallProgress = TranscriptionStage.LOAD_MODEL.stageToOverall(0.1f),
                stage = TranscriptionStage.LOAD_MODEL,
                transcribedAudioSec = 0f,
                totalAudioSec = totalAudioSec,
                isGranular = false
            )
        )
        val validModelFile = requireNotNull(modelFile)
        loadModelContextOrThrow(selectedModelId, validModelFile)
        onProgressUpdate(
            TranscriptionProgressUpdate(
                overallProgress = TranscriptionStage.LOAD_MODEL.stageToOverall(1.0f),
                stage = TranscriptionStage.LOAD_MODEL,
                transcribedAudioSec = 0f,
                totalAudioSec = totalAudioSec,
                isGranular = true
            )
        )

        coroutineContext.ensureActive()

        // STAGE 3: Transcribe in ~30-second chunks (2s overlap when > 30s)
        val numThreads = minOf(4, Runtime.getRuntime().availableProcessors()).coerceAtLeast(1)
        val initialPrompt = CustomWordCorrector.parseCustomWords(customWords).joinToString(", ")
        val requestedLang = TranscriptionLanguages.normalizeCode(languageCode)
        val nativeLangCode = if (languageCode == TranscriptionLanguages.AUTO_DETECT_CODE ||
            requestedLang == TranscriptionLanguages.AUTO_DETECT_CODE
        ) {
            "en"
        } else {
            requestedLang
        }

        val rawWords = mutableListOf<Word>()
        val chunkWindows = planChunkWindows(totalSamples = pcm.size)
        val detectedLangCounts = mutableMapOf<String, Int>()
        var confidenceSum = 0.0
        var confidenceSamples = 0
        var lastBoundaryMs = 0L

        onProgressUpdate(
            TranscriptionProgressUpdate(
                overallProgress = TranscriptionStage.TRANSCRIBE.stageToOverall(0f),
                stage = TranscriptionStage.TRANSCRIBE,
                transcribedAudioSec = 0f,
                totalAudioSec = totalAudioSec,
                isGranular = chunkWindows.size > 1
            )
        )

        for (window in chunkWindows) {
            coroutineContext.ensureActive()
            val windowEndMs = (window.endSample.toLong() * 1000L) / SAMPLE_RATE
            val windowHasSpeech = AudioTimingRefiner.hasSpeechEnergy(
                samples = pcm,
                startSample = window.startSample,
                endSample = window.endSample
            )

            if (windowHasSpeech) {
                val windowOffsetMs = (window.startSample.toLong() * 1000L) / SAMPLE_RATE
                val windowSamples = pcm.copyOfRange(window.startSample, window.endSample)
                val jniResult = transcribeWindowFn(
                    activeContextPtr,
                    windowSamples,
                    numThreads,
                    nativeLangCode,
                    initialPrompt
                )

                val chunkWords = jniResult.words.map { nw ->
                    Word(
                        text = nw.text,
                        startMs = windowOffsetMs + nw.startMs,
                        endMs = windowOffsetMs + nw.endMs
                    )
                }
                if (chunkWords.isNotEmpty()) {
                    mergeChunkWordsInto(
                        accumulated = rawWords,
                        incoming = chunkWords,
                        overlapBoundaryMs = lastBoundaryMs
                    )
                    val normLang = TranscriptionLanguages.normalizeCode(jniResult.detectedLanguageCode)
                    if (normLang != TranscriptionLanguages.AUTO_DETECT_CODE) {
                        detectedLangCounts[normLang] = (detectedLangCounts[normLang] ?: 0) + chunkWords.size
                        confidenceSum += jniResult.languageConfidence.toDouble() * chunkWords.size
                        confidenceSamples += chunkWords.size
                    }
                }
            }

            lastBoundaryMs = windowEndMs
            val transcribedSec = (windowEndMs / 1000f).coerceIn(0f, totalAudioSec)
            val chunkFrac = (transcribedSec / totalAudioSec).coerceIn(0f, 1f)
            val partialCleaned = if (rawWords.isNotEmpty()) {
                CustomWordCorrector.applyToWords(
                    WordCleaner.cleanWords(AudioTimingRefiner.filterHallucinations(rawWords)),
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

        // STAGE 4: Build captions (silence filter, hallucination removal, cleaning, onset snap, custom words)
        onProgressUpdate(
            TranscriptionProgressUpdate(
                overallProgress = TranscriptionStage.BUILD_CAPTIONS.stageToOverall(0.2f),
                stage = TranscriptionStage.BUILD_CAPTIONS,
                transcribedAudioSec = totalAudioSec,
                totalAudioSec = totalAudioSec,
                isGranular = false
            )
        )

        val speechOnlyWords = AudioTimingRefiner.filterWordsInSilence(rawWords, pcm, SAMPLE_RATE)
        val nonHallucinated = AudioTimingRefiner.filterHallucinations(speechOnlyWords)
        val cleanedWords = WordCleaner.cleanWords(nonHallucinated)
        val refinedWords = if (pcm.isNotEmpty()) {
            AudioTimingRefiner.refineWordTimings(cleanedWords, pcm, SAMPLE_RATE)
        } else {
            cleanedWords
        }
        val finalWords = CustomWordCorrector.applyToWords(refinedWords, customWords)

        val finalDetectedLang = if (requestedLang != TranscriptionLanguages.AUTO_DETECT_CODE) {
            requestedLang
        } else {
            detectedLangCounts.maxByOrNull { it.value }?.key
        }
        val finalConfidence = if (requestedLang != TranscriptionLanguages.AUTO_DETECT_CODE) {
            1.0f
        } else if (confidenceSamples > 0) {
            (confidenceSum / confidenceSamples).toFloat().coerceIn(0f, 1f)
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
        val peakMemMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024)

        lastDiagnostics = TranscriptionDiagnostics(
            speedRatio = (audioSec / elapsedSec).toFloat(),
            modelUsed = validModelFile.nameWithoutExtension,
            peakMemoryMb = peakMemMb,
            wordCount = finalWords.size,
            detectedLanguageCode = finalDetectedLang,
            languageConfidence = finalConfidence
        )

        AppErrorReporter.resolve("WhisperProvider")
        AppErrorReporter.resolve("WhisperModelManager")
        AppErrorReporter.resolve("AudioExtractor")
        AppErrorReporter.resolve("WhisperNative")
        TranscriptionResult(
            words = finalWords,
            detectedLanguageCode = finalDetectedLang,
            languageConfidence = finalConfidence
        )
    }

    private fun loadModelContextOrThrow(selectedModelId: String, validModelFile: File) {
        if (activeContextPtr != 0L && loadedModelPath == validModelFile.absolutePath) return
        releaseModelContext()
        var loadOom: OutOfMemoryError? = null
        var loadThrowable: Throwable? = null
        activeContextPtr = try {
            initContextFn(validModelFile.absolutePath)
        } catch (oom: OutOfMemoryError) {
            loadOom = oom
            0L
        } catch (t: Throwable) {
            loadThrowable = t
            0L
        }
        if (activeContextPtr == 0L) {
            val isMedium = selectedModelId == WhisperModelManager.MODEL_ID_MEDIUM
            val availRamBytes = modelManager?.getAvailableRamBytes() ?: Long.MAX_VALUE
            val isMemoryError = loadOom != null || (
                isMedium && (
                    modelManager?.isLowMemoryDevice() == true ||
                        availRamBytes in 1L until MEDIUM_MIN_AVAILABLE_RAM_BYTES ||
                        hasValidGgmlHeader(validModelFile)
                    )
                )
            if (isMemoryError) {
                val causeDetail = loadOom?.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "insufficient free memory"
                val fallbackId = WhisperModelManager.MODEL_ID_SMALL
                val targetModelName = modelManager?.findModel(selectedModelId)?.displayName ?: selectedModelId
                val errorMsg = if (isMedium) {
                    "Not enough memory to load Medium model ($causeDetail). Switched back to Small."
                } else {
                    "Not enough memory to load $targetModelName model ($causeDetail)."
                }
                modelManager?.recordModelError(selectedModelId, errorMsg, canRetry = true)
                if (isMedium) {
                    modelManager?.selectModel(fallbackId, persist = true)
                    throw WhisperModelMemoryException(
                        modelId = selectedModelId,
                        fallbackModelId = fallbackId,
                        message = errorMsg,
                        cause = loadOom
                    )
                }
                val prevId = modelManager?.revertToPreviousModel(selectedModelId)
                if (prevId != null) {
                    throw WhisperModelLoadException(selectedModelId, prevId, errorMsg, loadOom)
                }
                throw IllegalStateException(errorMsg, loadOom)
            }
            if (loadThrowable != null) {
                val realMsg = loadThrowable.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: loadThrowable.javaClass.simpleName
                modelManager?.recordModelError(selectedModelId, realMsg, canRetry = true)
                val prevId = modelManager?.revertToPreviousModel(selectedModelId)
                if (prevId != null) {
                    throw WhisperModelLoadException(selectedModelId, prevId, realMsg, loadThrowable)
                }
                throw IllegalStateException(realMsg, loadThrowable)
            }
            validModelFile.delete()
            modelManager?.markModelCorruptedAndRemoved(selectedModelId)
            val corruptMsg = "Model file was corrupted and removed. Download it again."
            val prevId = modelManager?.revertToPreviousModel(selectedModelId)
            if (prevId != null) {
                throw WhisperModelLoadException(selectedModelId, prevId, corruptMsg)
            }
            throw IllegalStateException(corruptMsg)
        }
        loadedModelPath = validModelFile.absolutePath
    }

    /**
     * Memory-bounded streaming transcription for long videos (> 30 min).
     * Extracts and transcribes one 30 s window at a time with 2 s overlap (step = 28 s),
     * freeing each window's PCM immediately so RAM stays low (~2 MB) on 4-6 GB tablets
     * and word timestamps remain anchored to the true media timeline without drift.
     */
    suspend fun transcribeStreamingLongVideo(
        clipAudioRange: ClipAudioRange,
        languageCode: String = TranscriptionLanguages.AUTO_DETECT_CODE,
        customWords: String = "",
        overrideModelId: String? = null,
        onProgressUpdate: (TranscriptionProgressUpdate) -> Unit = {}
    ): TranscriptionResult = withContext(Dispatchers.IO) {
        val totalDurationMs = (clipAudioRange.endMs - clipAudioRange.startMs).coerceAtLeast(100L)
        val totalAudioSec = (totalDurationMs / 1000f).coerceAtLeast(0.1f)
        val startTimeNs = System.nanoTime()

        if (!nativeLoadedCheck()) {
            throw IllegalStateException(
                "On-device transcription engine not loaded: ${WhisperNative.loadError ?: "library clipfarm_whisper not found"}."
            )
        }
        val selectedModelId = overrideModelId?.takeIf { it.isNotBlank() }
            ?: modelManager?.selectedModelId?.value
            ?: "fast"
        val modelFile: File? = modelManager?.getModelFile(selectedModelId)
        val isModelReady = modelManager != null && modelFile != null && modelManager.isModelFileValid(selectedModelId, modelFile)
        if (!isModelReady) {
            modelManager?.refreshDownloadedModels()
            throw IllegalStateException("On-device model ($selectedModelId) is not downloaded.")
        }
        val appContext = context
            ?: throw IllegalStateException("Application context is required for on-device audio extraction.")

        val windows = planTimeWindows(
            startMs = clipAudioRange.startMs,
            endMs = clipAudioRange.endMs,
            chunkSeconds = CHUNK_SECONDS,
            overlapSeconds = OVERLAP_SECONDS
        )
        if (windows.isEmpty()) {
            throw IllegalStateException("Video duration is empty.")
        }

        // Load model once before iterating windows
        onProgressUpdate(
            TranscriptionProgressUpdate(
                overallProgress = 0.02f,
                stage = TranscriptionStage.LOAD_MODEL,
                transcribedAudioSec = 0f,
                totalAudioSec = totalAudioSec,
                isGranular = false
            )
        )
        val validModelFile = requireNotNull(modelFile)
        loadModelContextOrThrow(selectedModelId, validModelFile)
        coroutineContext.ensureActive()

        val numThreads = minOf(4, Runtime.getRuntime().availableProcessors()).coerceAtLeast(1)
        val initialPrompt = CustomWordCorrector.parseCustomWords(customWords).joinToString(", ")
        val requestedLang = TranscriptionLanguages.normalizeCode(languageCode)
        val nativeLangCode = if (languageCode == TranscriptionLanguages.AUTO_DETECT_CODE ||
            requestedLang == TranscriptionLanguages.AUTO_DETECT_CODE
        ) {
            "en"
        } else {
            requestedLang
        }

        val accumulatedWords = mutableListOf<Word>()
        val detectedLangCounts = mutableMapOf<String, Int>()
        var confidenceSum = 0.0
        var confidenceSamples = 0
        var lastBoundaryMs = 0L
        var extractedAnyAudio = false

        for ((index, window) in windows.withIndex()) {
            coroutineContext.ensureActive()
            val windowPcm = audioExtractorFn(
                appContext,
                clipAudioRange.sourceUri,
                window.startMs,
                window.endMs
            ) { /* per-window extraction is fast (<= 30s) */ }

            if (windowPcm.isNotEmpty()) {
                extractedAnyAudio = true
                val windowOffsetMs = (window.startMs - clipAudioRange.startMs).coerceAtLeast(0L)
                if (AudioTimingRefiner.hasSpeechEnergy(windowPcm, 0, windowPcm.size)) {
                    val jniResult = transcribeWindowFn(
                        activeContextPtr,
                        windowPcm,
                        numThreads,
                        nativeLangCode,
                        initialPrompt
                    )
                    val localRaw = jniResult.words.map { nw ->
                        Word(text = nw.text, startMs = nw.startMs, endMs = nw.endMs)
                    }
                    if (localRaw.isNotEmpty()) {
                        val localSpeech = AudioTimingRefiner.filterWordsInSilence(localRaw, windowPcm, SAMPLE_RATE)
                        val localNoHall = AudioTimingRefiner.filterHallucinations(localSpeech)
                        val localClean = WordCleaner.cleanWords(localNoHall)
                        val localRefined = AudioTimingRefiner.refineWordTimings(localClean, windowPcm, SAMPLE_RATE)
                        val globalWords = localRefined.map { w ->
                            w.copy(startMs = windowOffsetMs + w.startMs, endMs = windowOffsetMs + w.endMs)
                        }
                        if (globalWords.isNotEmpty()) {
                            mergeChunkWordsInto(
                                accumulated = accumulatedWords,
                                incoming = globalWords,
                                overlapBoundaryMs = lastBoundaryMs
                            )
                            val normLang = TranscriptionLanguages.normalizeCode(jniResult.detectedLanguageCode)
                            if (normLang != TranscriptionLanguages.AUTO_DETECT_CODE) {
                                detectedLangCounts[normLang] = (detectedLangCounts[normLang] ?: 0) + globalWords.size
                                confidenceSum += jniResult.languageConfidence.toDouble() * globalWords.size
                                confidenceSamples += globalWords.size
                            }
                        }
                    }
                }
            }

            lastBoundaryMs = (window.endMs - clipAudioRange.startMs).coerceAtLeast(0L)
            val completedSec = (lastBoundaryMs / 1000f).coerceIn(0f, totalAudioSec)
            val overall = (0.04f + 0.94f * ((index + 1).toFloat() / windows.size.toFloat())).coerceIn(0.04f, 0.98f)
            onProgressUpdate(
                TranscriptionProgressUpdate(
                    overallProgress = overall,
                    stage = TranscriptionStage.TRANSCRIBE,
                    transcribedAudioSec = completedSec,
                    totalAudioSec = totalAudioSec,
                    isGranular = true
                )
            )
        }

        if (!extractedAnyAudio) {
            throw IllegalStateException("No audio samples could be decoded for this video.")
        }

        val finalWords = CustomWordCorrector.applyToWords(accumulatedWords, customWords)
        val finalDetectedLang = if (requestedLang != TranscriptionLanguages.AUTO_DETECT_CODE) {
            requestedLang
        } else {
            detectedLangCounts.maxByOrNull { it.value }?.key
        }
        val finalConfidence = if (requestedLang != TranscriptionLanguages.AUTO_DETECT_CODE) {
            1.0f
        } else if (confidenceSamples > 0) {
            (confidenceSum / confidenceSamples).toFloat().coerceIn(0f, 1f)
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
        val peakMemMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024)
        lastDiagnostics = TranscriptionDiagnostics(
            speedRatio = (totalAudioSec / elapsedSec).toFloat(),
            modelUsed = validModelFile.nameWithoutExtension,
            peakMemoryMb = peakMemMb,
            wordCount = finalWords.size,
            detectedLanguageCode = finalDetectedLang,
            languageConfidence = finalConfidence
        )

        AppErrorReporter.resolve("WhisperProvider")
        AppErrorReporter.resolve("WhisperModelManager")
        AppErrorReporter.resolve("AudioExtractor")
        AppErrorReporter.resolve("WhisperNative")
        TranscriptionResult(
            words = finalWords,
            detectedLanguageCode = finalDetectedLang,
            languageConfidence = finalConfidence
        )
    }

    fun releaseModelContext() {
        if (activeContextPtr != 0L) {
            freeContext(activeContextPtr)
            activeContextPtr = 0L
            loadedModelPath = null
        }
    }

    fun release() {
        releaseModelContext()
    }

    data class ChunkSampleWindow(
        val startSample: Int,
        val endSample: Int
    )

    data class TimeChunkWindow(
        val startMs: Long,
        val endMs: Long
    )

    companion object {
        const val SAMPLE_RATE = 16000
        const val CHUNK_SECONDS = 30
        const val OVERLAP_SECONDS = 2
        const val MEDIUM_MIN_AVAILABLE_RAM_BYTES = 1_200_000_000L

        fun hasValidGgmlHeader(file: File): Boolean {
            return try {
                if (!file.exists() || file.length() < 4L) return false
                val header = ByteArray(4)
                file.inputStream().use { input ->
                    if (input.read(header) < 4) return false
                }
                val b0 = header[0].toInt() and 0xFF
                val b1 = header[1].toInt() and 0xFF
                val b2 = header[2].toInt() and 0xFF
                val b3 = header[3].toInt() and 0xFF
                val magic = (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
                // whisper.cpp GGML/GGJT/GGMF/GGUF magic bytes in either endianness
                magic == 0x67676d6c || magic == 0x6c6d6767 ||
                    magic == 0x67676a74 || magic == 0x746a6767 ||
                    magic == 0x67676d66 || magic == 0x666d6767 ||
                    magic == 0x47475546 || magic == 0x46554747
            } catch (_: Exception) {
                false
            }
        }

        fun planChunkWindows(
            totalSamples: Int,
            sampleRate: Int = SAMPLE_RATE,
            chunkSeconds: Int = CHUNK_SECONDS,
            overlapSeconds: Int = OVERLAP_SECONDS
        ): List<ChunkSampleWindow> {
            if (totalSamples <= 0) return emptyList()
            val samplesPerWindow = chunkSeconds * sampleRate
            if (totalSamples <= samplesPerWindow) {
                return listOf(ChunkSampleWindow(0, totalSamples))
            }
            val stepSamples = ((chunkSeconds - overlapSeconds).coerceAtLeast(1)) * sampleRate
            val windows = mutableListOf<ChunkSampleWindow>()
            var start = 0
            while (start < totalSamples) {
                val end = minOf(start + samplesPerWindow, totalSamples)
                windows.add(ChunkSampleWindow(start, end))
                if (end >= totalSamples) break
                start += stepSamples
            }
            return windows
        }

        fun planTimeWindows(
            startMs: Long,
            endMs: Long,
            chunkSeconds: Int = CHUNK_SECONDS,
            overlapSeconds: Int = OVERLAP_SECONDS
        ): List<TimeChunkWindow> {
            val safeStart = startMs.coerceAtLeast(0L)
            val safeEnd = endMs.coerceAtLeast(safeStart)
            if (safeEnd <= safeStart) return emptyList()
            val windowMs = chunkSeconds.coerceAtLeast(1) * 1000L
            val stepMs = (chunkSeconds - overlapSeconds).coerceAtLeast(1) * 1000L
            if (safeEnd - safeStart <= windowMs) {
                return listOf(TimeChunkWindow(safeStart, safeEnd))
            }
            val windows = mutableListOf<TimeChunkWindow>()
            var cursor = safeStart
            while (cursor < safeEnd) {
                val windowEnd = minOf(cursor + windowMs, safeEnd)
                windows.add(TimeChunkWindow(cursor, windowEnd))
                if (windowEnd >= safeEnd) break
                cursor += stepMs
            }
            return windows
        }

        /**
         * Merges words from overlapping consecutive chunks without duplicating boundary words.
         */
        fun mergeChunkWordsInto(
            accumulated: MutableList<Word>,
            incoming: List<Word>,
            overlapBoundaryMs: Long
        ) {
            if (incoming.isEmpty()) return
            if (accumulated.isEmpty()) {
                accumulated.addAll(incoming)
                return
            }
            val prevLastEndMs = accumulated.last().endMs
            val cutoffMs = maxOf(prevLastEndMs - 150L, overlapBoundaryMs - 2000L + 1000L)
            for (w in incoming) {
                val midMs = (w.startMs + w.endMs) / 2L
                val isDuplicateNearSeam = accumulated.isNotEmpty() &&
                    midMs <= prevLastEndMs + 120L &&
                    accumulated.takeLast(3).any { prev ->
                        prev.text.equals(w.text, ignoreCase = true) &&
                            kotlin.math.abs(prev.startMs - w.startMs) <= 800L
                    }
                if (isDuplicateNearSeam) continue
                if (w.endMs <= prevLastEndMs && midMs < cutoffMs) continue
                accumulated.add(w)
            }
        }
    }
}
