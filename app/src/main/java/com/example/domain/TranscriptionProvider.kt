package com.example.domain

import com.example.domain.model.Word

/**
 * Audio time range within a source media file to be transcribed.
 * [startMs] and [endMs] are in milliseconds relative to the source video.
 */
data class ClipAudioRange(
    val sourceUri: String,
    val startMs: Long,
    val endMs: Long
)

/**
 * Interface defining transcription providers for audio clips.
 * Returns a list of [Word] items with timestamps relative to the clip start (0 ms).
 */
interface TranscriptionProvider {
    suspend fun transcribe(
        clipAudioRange: ClipAudioRange,
        onProgress: (Float) -> Unit = {}
    ): List<Word>
}
