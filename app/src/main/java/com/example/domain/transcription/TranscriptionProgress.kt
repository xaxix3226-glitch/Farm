package com.example.domain.transcription

import com.example.domain.model.Word

/**
 * Weighted transcription stages totaling 1.0f:
 * - Extract audio (mono 16 kHz): 0.20
 * - Load model / connect engine: 0.10
 * - Transcribe (chunked 30s audio): 0.60 (driven by transcribedAudioSec / totalAudioSec)
 * - Build captions (cleanup, timing snap, custom words): 0.10
 */
enum class TranscriptionStage(
    val label: String,
    val weight: Float,
    val baseOffset: Float
) {
    EXTRACT_AUDIO("Extract audio", 0.20f, 0.00f),
    LOAD_MODEL("Load model", 0.10f, 0.20f),
    TRANSCRIBE("Transcribe", 0.60f, 0.30f),
    BUILD_CAPTIONS("Build captions", 0.10f, 0.90f);

    fun stageToOverall(fraction: Float): Float {
        return (baseOffset + weight * fraction.coerceIn(0f, 1f)).coerceIn(0f, 1f)
    }
}

data class TranscriptionProgressUpdate(
    val overallProgress: Float,
    val stage: TranscriptionStage,
    val transcribedAudioSec: Float = 0f,
    val totalAudioSec: Float = 0f,
    val isGranular: Boolean = false,
    val partialWords: List<Word>? = null
)

data class TranscriptionResult(
    val words: List<Word>,
    val detectedLanguageCode: String? = null,
    val languageConfidence: Float? = null
)
