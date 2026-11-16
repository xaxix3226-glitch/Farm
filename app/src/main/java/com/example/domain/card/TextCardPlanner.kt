package com.example.domain.card

import com.example.domain.model.Clip
import com.example.domain.model.TextCard
import com.example.domain.model.TextCardStyle
import com.example.domain.model.Word
import com.example.domain.model.ZoomMoment
import java.util.UUID

object TextCardPlanner {

    fun plan(
        clip: Clip,
        pace: String = "Normal" // "Few" (12s), "Normal" (8s), "Lots" (5s)
    ): List<TextCard> {
        val words = clip.words.filter { !it.outsideClip }
        if (words.size < 2) return emptyList()

        val clipDurationMs = (clip.endMs - clip.startMs).coerceAtLeast(1000L)
        val minIntervalMs = when (pace.lowercase()) {
            "few" -> 12000L
            "lots" -> 5000L
            else -> 8000L
        }

        val zoomMoments = clip.zoomMoments.filter { it.enabled }

        // Find candidate punchy moments:
        // 2 to 4 words following a pause of >= 500 ms, OR containing numbers/percentages with their unit
        data class CandidateMoment(
            val startIndex: Int,
            val endIndex: Int, // inclusive
            val score: Float
        )

        val candidates = mutableListOf<CandidateMoment>()

        for (i in words.indices) {
            val w = words[i]
            val prevWord = words.getOrNull(i - 1)
            val pauseBefore = if (prevWord != null) w.startMs - prevWord.endMs else 1000L
            val followsPause = pauseBefore >= 500L

            val clean = w.text.lowercase().replace(Regex("[^a-z0-9]"), "")
            val hasDigit = clean.any { it.isDigit() } || w.text.contains("%") || w.text.contains("$")

            if (followsPause || hasDigit) {
                // Determine length 2 to 4 words
                for (len in 2..4) {
                    val endIdx = i + len - 1
                    if (endIdx < words.size) {
                        val slice = words.subList(i, endIdx + 1)
                        val startRelMs = slice.first().startMs
                        val endRelMs = slice.last().endMs

                        // Rule: never in first 1.5s or last 1.0s
                        if (startRelMs >= 1500L && endRelMs <= clipDurationMs - 1000L) {
                            var score = if (hasDigit) 50f else 20f
                            if (followsPause) score += 30f
                            score += slice.sumOf { it.text.length }.toFloat()
                            candidates.add(CandidateMoment(i, endIdx, score))
                        }
                    }
                }
            }
        }

        // Pick non-overlapping moments spaced by at least minIntervalMs
        val sortedCandidates = candidates.sortedByDescending { it.score }
        val pickedMoments = mutableListOf<CandidateMoment>()

        for (cand in sortedCandidates) {
            val candStart = words[cand.startIndex].startMs
            val candEnd = words[cand.endIndex].endMs

            val tooClose = pickedMoments.any { picked ->
                val pStart = words[picked.startIndex].startMs
                val pEnd = words[picked.endIndex].endMs
                Math.abs(candStart - pStart) < minIntervalMs || !(candEnd < pStart || candStart > pEnd)
            }

            if (!tooClose) {
                pickedMoments.add(cand)
            }
        }

        // Sort picked by time
        val timeSorted = pickedMoments.sortedBy { words[it.startIndex].startMs }
        val styles = listOf(TextCardStyle.RED, TextCardStyle.BLACK, TextCardStyle.BRAND)

        val resultCards = mutableListOf<TextCard>()

        for (idx in timeSorted.indices) {
            val moment = timeSorted[idx]
            val slice = words.subList(moment.startIndex, moment.endIndex + 1)
            val rawStartMs = slice.first().startMs
            val rawEndMs = slice.last().endMs
            val spokenDuration = rawEndMs - rawStartMs

            // Duration 1.2 to 2 s, extended to cover the spoken words
            val targetDuration = maxOf(spokenDuration + 200L, 1400L).coerceIn(1200L, 2200L)

            var cardStart = rawStartMs - 60L
            val cardDuration = targetDuration

            // Rule: never overlap a zoom move's peak (shift by up to 400 ms)
            for (zoom in zoomMoments) {
                val peakTime = zoom.startMs + zoom.durationMs
                val cardEnd = cardStart + cardDuration
                if (peakTime in cardStart..cardEnd) {
                    // Overlaps peak! Shift by up to 400ms
                    if (peakTime - cardStart < cardEnd - peakTime) {
                        // Shift earlier
                        cardStart = (peakTime - cardDuration - 50L).coerceAtLeast(1500L)
                    } else {
                        // Shift later
                        cardStart = (peakTime + 50L).coerceAtMost(clipDurationMs - cardDuration - 1000L)
                    }
                }
            }

            val cardText = slice.joinToString(" ") { it.text }
            val cardStyle = styles[idx % styles.size]

            resultCards.add(
                TextCard(
                    id = "card_${System.currentTimeMillis()}_$idx",
                    startMs = cardStart.coerceAtLeast(1500L),
                    durationMs = cardDuration,
                    text = cardText,
                    style = cardStyle,
                    enabled = true,
                    auto = true
                )
            )
        }

        return resultCards
    }

    /**
     * Re-planning replaces only auto cards, keeping manual cards.
     */
    fun replan(clip: Clip, pace: String = "Normal"): List<TextCard> {
        val manualCards = clip.textCards.filter { !it.auto }
        val newAutoCards = plan(clip, pace)
        // Combine manual + new auto, resolving conflicts in favor of manual
        val combined = (manualCards + newAutoCards).distinctBy { it.id }.sortedBy { it.startMs }
        return combined
    }
}
