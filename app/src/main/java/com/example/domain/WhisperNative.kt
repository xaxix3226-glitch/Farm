package com.example.domain

import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity

/**
 * Data transfer object matching the native C++ struct returned by whisper.cpp.
 */
data class WhisperWordJni(
    val text: String,
    val startMs: Long,
    val endMs: Long
)

/**
 * Full transcription output including detected language code and confidence score.
 */
data class WhisperTranscriptionJniResult(
    val words: Array<WhisperWordJni>,
    val detectedLanguageCode: String,
    val languageConfidence: Float
)

/**
 * JNI bridge object providing low-level communication with compiled whisper.cpp native library.
 */
object WhisperNative {

    var isNativeLoaded: Boolean = false
        private set

    var loadError: String? = null
        private set

    init {
        try {
            System.loadLibrary("clipfarm_whisper")
            isNativeLoaded = true
        } catch (e: UnsatisfiedLinkError) {
            isNativeLoaded = false
            loadError = e.message
            AppErrorReporter.report("WhisperNative.loadLibrary", e, AppErrorSeverity.WARNING, showBanner = false)
        } catch (e: Exception) {
            isNativeLoaded = false
            loadError = e.message
            AppErrorReporter.report("WhisperNative.loadLibrary", e, AppErrorSeverity.WARNING, showBanner = false)
        }
    }

    /**
     * Initializes a whisper_context from the given GGML model file path.
     * Returns a 64-bit native pointer, or 0L if initialization fails.
     */
    external fun initContext(modelPath: String): Long

    /**
     * Frees the native whisper_context referenced by [contextPtr].
     */
    external fun freeContext(contextPtr: Long)

    /**
     * Transcribes 16 kHz mono float PCM [samples] using whisper.cpp with word token timestamps.
     * Returns an array of [WhisperWordJni] containing words and millisecond timestamps.
     */
    external fun transcribeTokens(
        contextPtr: Long,
        samples: FloatArray,
        numThreads: Int
    ): Array<WhisperWordJni>

    /**
     * Language-aware transcription supporting `"auto"` detection, specific ISO codes, and optional
     * [initialPrompt] biasing for custom words.
     */
    external fun transcribeTokensWithLanguage(
        contextPtr: Long,
        samples: FloatArray,
        numThreads: Int,
        languageCode: String,
        initialPrompt: String
    ): WhisperTranscriptionJniResult
}
