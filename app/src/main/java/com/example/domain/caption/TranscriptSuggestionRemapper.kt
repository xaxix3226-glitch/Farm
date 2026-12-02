package com.example.domain.caption

import com.example.domain.model.GeminiClipAnalysis
import com.example.domain.model.SuggestedEmoji
import com.example.domain.model.Word
import kotlin.math.abs

/**
 * Remaps Gemini highlight and emoji [wordIndex] values when the user edits, merges, inserts,
 * or deletes transcript words after suggestions were generated, and drops suggestions whose
 * target word was deleted. Operates in [Clip.words] index space.
 */
object TranscriptSuggestionRemapper {

    fun remap(
        oldAllWords: List<Word>,
        newAllWords: List<Word>,
        oldAnalysis: GeminiClipAnalysis
    ): GeminiClipAnalysis {
        val oldToNew = buildAllIndexMap(oldAllWords, newAllWords)

        val remappedHighlights = oldAnalysis.highlightWordIndices
            .mapNotNull { oldIdx ->
                val newIdx = if (oldIdx in oldAllWords.indices) oldToNew[oldIdx] else null
                if (newIdx != null) {
                    val nw = newAllWords[newIdx]
                    val explicitlyRemoved = nw.style?.isKey == false && !nw.isSuggestedHighlight
                    if (!nw.outsideClip && !explicitlyRemoved) newIdx else null
                } else null
            }
            .distinct()
            .sorted()

        val usedEmojiIndices = HashSet<Int>()
        val rawEmojis = oldAnalysis.emojis
            .mapNotNull { item ->
                val newIdx = if (item.wordIndex in oldAllWords.indices) oldToNew[item.wordIndex] else null
                if (newIdx != null && usedEmojiIndices.add(newIdx)) {
                    val nw = newAllWords[newIdx]
                    val activeEmoji = nw.emoji?.trim()?.takeIf { it.isNotEmpty() }
                    if (!nw.outsideClip && activeEmoji != null) {
                        SuggestedEmoji(wordIndex = newIdx, emoji = activeEmoji)
                    } else null
                } else {
                    null
                }
            }
            .sortedBy { newAllWords[it.wordIndex].startMs }

        // Enforce 2000ms spacing across surviving emojis (keep earliest, drop later)
        val spacedEmojis = mutableListOf<SuggestedEmoji>()
        var lastTimeMs = Long.MIN_VALUE / 4
        for (cand in rawEmojis) {
            val t = newAllWords[cand.wordIndex].startMs
            if (spacedEmojis.isEmpty() || (t - lastTimeMs) >= GeminiClipAnalyzer.MIN_EMOJI_SPACING_MS) {
                spacedEmojis.add(cand)
                lastTimeMs = t
            }
        }

        // Also infer surviving highlight/emoji indices from word-level flags when oldAnalysis didn't list them
        val inferredHighlights = newAllWords.mapIndexedNotNull { idx, w ->
            if (!w.outsideClip && (w.isSuggestedHighlight || w.style?.isKey == true)) idx else null
        }
        val finalHighlights = if (remappedHighlights.isEmpty() && oldAnalysis.highlightWordIndices.isEmpty()) {
            inferredHighlights
        } else {
            remappedHighlights
        }

        return oldAnalysis.copy(
            highlightWordIndices = finalHighlights,
            emojis = spacedEmojis
        )
    }

    /**
     * Maps each index in [oldAllWords] to its surviving index in [newAllWords], or null if deleted.
     * Handles deletion, manual insertion, inline word spelling edit, censoring, and word merge.
     */
    internal fun buildAllIndexMap(
        oldAllWords: List<Word>,
        newAllWords: List<Word>
    ): Map<Int, Int> {
        val result = HashMap<Int, Int>()
        if (oldAllWords.isEmpty() || newAllWords.isEmpty()) return result

        val claimedNew = BooleanArray(newAllWords.size)

        // Pass 1: exact timestamp + outsideClip + text match
        for (oi in oldAllWords.indices) {
            val ow = oldAllWords[oi]
            val exactIdx = newAllWords.indices.firstOrNull { ni ->
                val nw = newAllWords[ni]
                !claimedNew[ni] &&
                    nw.outsideClip == ow.outsideClip &&
                    nw.startMs == ow.startMs &&
                    nw.endMs == ow.endMs &&
                    nw.text == ow.text
            }
            if (exactIdx != null) {
                claimedNew[exactIdx] = true
                result[oi] = exactIdx
            }
        }

        // Pass 2: exact startMs & endMs + outsideClip (inline spelling edit or censor toggle)
        for (oi in oldAllWords.indices) {
            if (result.containsKey(oi)) continue
            val ow = oldAllWords[oi]
            val timeMatch = newAllWords.indices.firstOrNull { ni ->
                val nw = newAllWords[ni]
                !claimedNew[ni] &&
                    nw.outsideClip == ow.outsideClip &&
                    nw.startMs == ow.startMs &&
                    nw.endMs == ow.endMs
            }
            if (timeMatch != null) {
                claimedNew[timeMatch] = true
                result[oi] = timeMatch
            }
        }

        // Pass 3: merged span (old word span contained inside a newly merged word span)
        for (oi in oldAllWords.indices) {
            if (result.containsKey(oi)) continue
            val ow = oldAllWords[oi]
            val oNorm = ow.text.trim().lowercase()
            if (oNorm.isEmpty()) continue
            val mergedCandidate = newAllWords.indices.firstOrNull { ni ->
                val nw = newAllWords[ni]
                nw.outsideClip == ow.outsideClip &&
                    ow.startMs >= nw.startMs &&
                    ow.endMs <= nw.endMs &&
                    nw.text.lowercase().contains(oNorm) &&
                    !newAllWords.any { it.startMs == ow.startMs && it.endMs == ow.endMs }
            }
            if (mergedCandidate != null) {
                claimedNew[mergedCandidate] = true
                result[oi] = mergedCandidate
            }
        }

        // Pass 4: monotonic normalized-text + nearby timestamp match
        var minNewSearch = 0
        for (oi in oldAllWords.indices) {
            val mapped = result[oi]
            if (mapped != null) {
                minNewSearch = maxOf(minNewSearch, mapped + 1)
                continue
            }
            val ow = oldAllWords[oi]
            val oNorm = ow.text.trim().lowercase()
            if (oNorm.isEmpty()) continue
            var bestNi = -1
            var bestDelta = Long.MAX_VALUE
            for (ni in minNewSearch until newAllWords.size) {
                if (claimedNew[ni]) continue
                val nw = newAllWords[ni]
                if (nw.outsideClip == ow.outsideClip && nw.text.trim().lowercase() == oNorm) {
                    val delta = abs(nw.startMs - ow.startMs) + abs(nw.endMs - ow.endMs)
                    if (delta <= 1_500L && delta < bestDelta) {
                        bestDelta = delta
                        bestNi = ni
                    }
                }
            }
            if (bestNi >= 0) {
                claimedNew[bestNi] = true
                result[oi] = bestNi
                minNewSearch = bestNi + 1
            }
        }

        return result
    }
}
