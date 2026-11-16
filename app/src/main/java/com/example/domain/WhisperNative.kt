package com.example.domain

/**
 * Data transfer object matching the native C++ struct returned by whisper.cpp.
 */
data class WhisperWordJni(
    val text: String,
    val startMs: Long,
    val endMs: Long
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
            System.loadLibrary("whisper")
            isNativeLoaded = true
        } catch (e: UnsatisfiedLinkError) {
            isNativeLoaded = false
            loadError = e.message
        } catch (e: Exception) {
            isNativeLoaded = false
            loadError = e.message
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
}
