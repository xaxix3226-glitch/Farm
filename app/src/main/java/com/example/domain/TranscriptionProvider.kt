package com.example.domain

import com.example.domain.model.Word
import kotlinx.coroutines.delay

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

/**
 * In-memory simulated transcription provider used for instant interactive caption preview,
 * unit testing, or when running in environments without native acceleration.
 */
class MockTranscriptionProvider : TranscriptionProvider {

    private val sampleScript = listOf(
        "The" to 220L,
        "secret" to 380L,
        "is" to 160L,
        "here" to 320L,
        "and" to 180L,
        "nobody" to 420L,
        "tells" to 300L,
        "you." to 400L,
        "Most" to 280L,
        "creators" to 480L,
        "spend" to 300L,
        "hours" to 320L,
        "editing" to 440L,
        "their" to 200L,
        "videos" to 380L,
        "every" to 240L,
        "single" to 320L,
        "day." to 420L,
        "When" to 220L,
        "you" to 180L,
        "automate" to 520L,
        "your" to 180L,
        "clips" to 360L,
        "with" to 180L,
        "captions" to 480L,
        "and" to 160L,
        "smart" to 300L,
        "framing," to 420L,
        "everything" to 550L,
        "changes" to 420L,
        "forever." to 500L
    )

    override suspend fun transcribe(
        clipAudioRange: ClipAudioRange,
        onProgress: (Float) -> Unit
    ): List<Word> {
        val clipDurationMs = (clipAudioRange.endMs - clipAudioRange.startMs).coerceAtLeast(1000L)
        val generatedWords = mutableListOf<Word>()

        onProgress(0.1f)
        delay(120)
        onProgress(0.35f)
        delay(150)

        var currentMs = 250L
        var scriptIndex = 0

        while (currentMs < clipDurationMs - 400L) {
            val (text, baseDuration) = sampleScript[scriptIndex % sampleScript.size]
            val duration = baseDuration.coerceAtMost(clipDurationMs - currentMs)
            val endMs = currentMs + duration

            generatedWords.add(
                Word(
                    text = text,
                    startMs = currentMs,
                    endMs = endMs
                )
            )

            val pause = if (text.endsWith(".") || text.endsWith("!") || text.endsWith("?")) {
                450L
            } else if (text.endsWith(",")) {
                250L
            } else {
                110L
            }

            currentMs = endMs + pause
            scriptIndex++
        }

        onProgress(0.85f)
        delay(80)
        onProgress(1.0f)

        return generatedWords
    }

    companion object {
        val SAMPLE_PREVIEW_WORDS = listOf(
            Word("The", 0L, 260L),
            Word("secret", 320L, 720L),
            Word("is", 780L, 980L),
            Word("here", 1040L, 1420L),
            Word("and", 1520L, 1740L),
            Word("nobody", 1820L, 2300L),
            Word("tells", 2360L, 2740L),
            Word("you", 2800L, 3200L)
        )
        const val SAMPLE_PREVIEW_DURATION_MS = 3800L
    }
}
