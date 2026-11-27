package com.example.domain.transcription

import com.example.domain.model.Word
import java.util.Locale

data class SnapEdgeSuggestion(
    val isStart: Boolean,
    val newEdgeSourceMs: Long,
    val formattedTargetTime: String,
    val message: String
)

/**
 * Pure functions for ±3s padded transcription, outsideClip tagging,
 * mid-sentence cut detection, and instant word remapping (no re-transcription).
 */
object SentenceSnapper {

    const val PADDING_MS = 3000L

    /**
     * Shifts words transcribed over [paddedStartMs .. paddedEndMs] so their timestamps are
     * relative to [clipStartMs], tagging words whose midpoint falls outside [0 .. clipEndMs - clipStartMs]
     * with `outsideClip = true`.
     */
    fun tagWordsForClipBounds(
        wordsRelativeToPaddedStart: List<Word>,
        paddedStartMs: Long,
        clipStartMs: Long,
        clipEndMs: Long
    ): List<Word> {
        val clipDur = (clipEndMs - clipStartMs).coerceAtLeast(100L)
        val shift = paddedStartMs - clipStartMs
        return wordsRelativeToPaddedStart.map { w ->
            val relStart = w.startMs + shift
            val relEnd = w.endMs + shift
            // Never cut a word in half at the trim edges: the whole word must stay within clip bounds.
            val isOutside = relStart < 0L || relEnd > clipDur
            w.copy(
                startMs = relStart,
                endMs = relEnd,
                outsideClip = isOutside
            )
        }
    }

    /**
     * Re-maps existing transcribed words when a clip's bounds move from [oldStartMs] to [newStartMs..newEndMs],
     * without re-transcribing audio.
     */
    fun remapWordsForNewBounds(
        words: List<Word>,
        oldStartMs: Long,
        newStartMs: Long,
        newEndMs: Long
    ): List<Word> {
        val clipDur = (newEndMs - newStartMs).coerceAtLeast(100L)
        val shift = oldStartMs - newStartMs
        return words.map { w ->
            val newRelStart = w.startMs + shift
            val newRelEnd = w.endMs + shift
            val isOutside = newRelStart < 0L || newRelEnd > clipDur
            w.copy(
                startMs = newRelStart,
                endMs = newRelEnd,
                outsideClip = isOutside
            )
        }
    }

    /**
     * Detects whether the clip start or end lands mid-sentence and finds the nearest
     * sentence boundary within ±3s.
     */
    fun detectCutEdges(
        clipStartMs: Long,
        clipEndMs: Long,
        sourceDurationMs: Long,
        words: List<Word>,
        snapStartDismissed: Boolean = false,
        snapEndDismissed: Boolean = false
    ): List<SnapEdgeSuggestion> {
        if (words.isEmpty()) return emptyList()
        val clipDuration = (clipEndMs - clipStartMs).coerceAtLeast(100L)
        val suggestions = mutableListOf<SnapEdgeSuggestion>()

        // Indices of words inside the clip
        val firstInIdx = words.indexOfFirst { !it.outsideClip }
        val lastInIdx = words.indexOfLast { !it.outsideClip }
        if (firstInIdx == -1 || lastInIdx == -1) return emptyList()

        // 1. CHECK START EDGE
        if (!snapStartDismissed) {
            val firstIn = words[firstInIdx]
            val prevOutside = words.getOrNull(firstInIdx - 1)
            val gapBefore = if (prevOutside != null) firstIn.startMs - prevOutside.endMs else 1000L
            val prevEndedSentence = prevOutside == null || isSentenceEnd(prevOutside.text) || gapBefore >= 600L

            // Only suggest if clip start cuts mid-sentence (prev word didn't finish a sentence)
            if (!prevEndedSentence && firstIn.startMs < 700L) {
                val boundaryCandidates = mutableListOf<Long>()
                // Look backwards in [-3000..0] for sentence end -> start at next word
                for (i in 0 until firstInIdx) {
                    val w = words[i]
                    val next = words.getOrNull(i + 1) ?: continue
                    val gap = next.startMs - w.endMs
                    if ((isSentenceEnd(w.text) || gap >= 600L) && next.startMs in -PADDING_MS..0L) {
                        boundaryCandidates.add((next.startMs - 60L).coerceAtMost(0L))
                    }
                }
                // Look forwards in [0..+3000] for sentence end -> start at next sentence
                for (i in firstInIdx until minOf(words.lastIndex, firstInIdx + 14)) {
                    val w = words[i]
                    val next = words.getOrNull(i + 1) ?: continue
                    val gap = next.startMs - w.endMs
                    if ((isSentenceEnd(w.text) || gap >= 600L) && next.startMs in 1L..PADDING_MS) {
                        boundaryCandidates.add((next.startMs - 60L).coerceAtLeast(0L))
                    }
                }

                // Also consider the earliest buffered word start if it's a clean sentence opening at ~-3s
                val bestDelta = boundaryCandidates.minByOrNull { kotlin.math.abs(it) }
                if (bestDelta != null) {
                    val targetSourceMs = (clipStartMs + bestDelta).coerceIn(0L, (clipEndMs - 500L).coerceAtLeast(0L))
                    if (kotlin.math.abs(targetSourceMs - clipStartMs) >= 120L) {
                        val formatted = formatSourceTimestamp(targetSourceMs)
                        suggestions.add(
                            SnapEdgeSuggestion(
                                isStart = true,
                                newEdgeSourceMs = targetSourceMs,
                                formattedTargetTime = formatted,
                                message = "Start cuts mid-sentence. Snap to $formatted?"
                            )
                        )
                    }
                }
            }
        }

        // 2. CHECK END EDGE
        if (!snapEndDismissed) {
            val lastIn = words[lastInIdx]
            val nextOutside = words.getOrNull(lastInIdx + 1)
            val gapAfter = if (nextOutside != null) nextOutside.startMs - lastIn.endMs else 1000L
            val endedSentenceCleanly = isSentenceEnd(lastIn.text) || gapAfter >= 600L || nextOutside == null

            if (!endedSentenceCleanly) {
                val boundaryCandidates = mutableListOf<Long>()
                // Look forward in [clipDuration .. clipDuration + 3000] for sentence end
                for (i in lastInIdx until words.size) {
                    val w = words[i]
                    val next = words.getOrNull(i + 1)
                    val gap = if (next != null) next.startMs - w.endMs else 1000L
                    if ((isSentenceEnd(w.text) || gap >= 600L) && w.endMs in clipDuration..(clipDuration + PADDING_MS)) {
                        boundaryCandidates.add(w.endMs + 120L)
                    }
                }
                // Look backward in [clipDuration - 3000 .. clipDuration] for previous sentence end
                for (i in lastInIdx downTo maxOf(0, lastInIdx - 14)) {
                    val w = words[i]
                    val next = words.getOrNull(i + 1)
                    val gap = if (next != null) next.startMs - w.endMs else 0L
                    if ((isSentenceEnd(w.text) || gap >= 600L) && w.endMs in (clipDuration - PADDING_MS)..clipDuration) {
                        boundaryCandidates.add(w.endMs + 120L)
                    }
                }

                val bestRelEnd = boundaryCandidates.minByOrNull { kotlin.math.abs(it - clipDuration) }
                if (bestRelEnd != null) {
                    val maxAllowed = if (sourceDurationMs > 0L) sourceDurationMs else Long.MAX_VALUE
                    val targetSourceEnd = (clipStartMs + bestRelEnd).coerceIn(clipStartMs + 500L, maxAllowed)
                    if (kotlin.math.abs(targetSourceEnd - clipEndMs) >= 120L) {
                        val formatted = formatSourceTimestamp(targetSourceEnd)
                        suggestions.add(
                            SnapEdgeSuggestion(
                                isStart = false,
                                newEdgeSourceMs = targetSourceEnd,
                                formattedTargetTime = formatted,
                                message = "End cuts mid-sentence. Snap to $formatted?"
                            )
                        )
                    }
                }
            }
        }

        return suggestions
    }

    private fun isSentenceEnd(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.endsWith(".") || trimmed.endsWith("!") || trimmed.endsWith("?")
    }

    /**
     * Formats timestamp like "0:15:21" (m:ss:cs) or "1:02:15:08" for precise snap preview.
     */
    fun formatSourceTimestamp(ms: Long): String {
        val safeMs = ms.coerceAtLeast(0L)
        val hours = safeMs / 3_600_000L
        val mins = (safeMs % 3_600_000L) / 60_000L
        val secs = (safeMs % 60_000L) / 1000L
        val cs = (safeMs % 1000L) / 10L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d:%02d", hours, mins, secs, cs)
        } else {
            String.format(Locale.US, "%d:%02d:%02d", mins, secs, cs)
        }
    }
}
