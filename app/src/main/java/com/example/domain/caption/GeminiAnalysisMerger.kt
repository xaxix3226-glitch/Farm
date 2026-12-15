package com.example.domain.caption

import com.example.domain.model.Clip
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.GeminiClipAnalysis
import com.example.domain.model.SuggestedEmoji
import com.example.domain.model.WordStyle
import kotlin.math.abs

/**
 * Shared pure merger between [MainViewModel] and [GeminiAnalysisWorker] so foreground and
 * background WorkManager completions apply identical word highlights, emojis, 2-second spacing,
 * manual edit preservation, and hook status updates.
 */
object GeminiAnalysisMerger {

    fun mergeSuccess(
        targetClip: Clip,
        expectedTranscriptHash: String?,
        result: GeminiClipAnalysisResult
    ): Clip {
        val visibleToAllIndex = HashMap<Int, Int>()
        var visibleCounter = 0
        targetClip.words.forEachIndexed { allIdx, w ->
            if (!w.outsideClip) {
                visibleToAllIndex[visibleCounter] = allIdx
                visibleCounter++
            }
        }

        val mappedHighlightIndices = result.highlightWordIndices
            .mapNotNull { visibleToAllIndex[it] }
            .toSet()

        val mappedEmojisByAllIdx = LinkedHashMap<Int, String>()
        result.emojis.forEach { suggested ->
            val allIdx = visibleToAllIndex[suggested.wordIndex]
            if (allIdx != null) {
                mappedEmojisByAllIdx[allIdx] = suggested.emoji
            }
        }

        // Collect existing manual word start timestamps so suggested emojis also stay >= 2s apart
        val existingManualEmojiTimes = targetClip.words
            .filter { !it.outsideClip && !it.isSuggestedEmoji && !it.emoji.isNullOrBlank() }
            .map { it.startMs }

        val finalSuggestedEmojiTimes = mutableListOf<Long>()
        val filteredSuggestedByAllIdx = LinkedHashMap<Int, String>()
        for ((allIdx, emoji) in mappedEmojisByAllIdx.entries.sortedBy { targetClip.words[it.key].startMs }) {
            val wordStartMs = targetClip.words[allIdx].startMs
            val tooCloseToManual = existingManualEmojiTimes.any {
                abs(wordStartMs - it) < GeminiClipAnalyzer.MIN_EMOJI_SPACING_MS
            }
            val tooCloseToSuggested = finalSuggestedEmojiTimes.any {
                abs(wordStartMs - it) < GeminiClipAnalyzer.MIN_EMOJI_SPACING_MS
            }
            if (!tooCloseToManual && !tooCloseToSuggested) {
                filteredSuggestedByAllIdx[allIdx] = emoji
                finalSuggestedEmojiTimes.add(wordStartMs)
            }
        }

        val mergedWords = targetClip.words.mapIndexed { idx, w ->
            if (w.outsideClip) {
                w
            } else {
                val userExplicitlyDisabledKey = w.style?.isKey == false && !w.isSuggestedHighlight
                val userKeptOrManualHighlight = !w.isSuggestedHighlight &&
                    (w.style?.isKey == true || w.style?.textColor != null)
                val shouldBeSuggestedHighlight = idx in mappedHighlightIndices &&
                    !userExplicitlyDisabledKey &&
                    !userKeptOrManualHighlight

                val nextStyle = when {
                    userKeptOrManualHighlight || userExplicitlyDisabledKey -> w.style
                    shouldBeSuggestedHighlight -> (w.style ?: WordStyle()).copy(isKey = true)
                    w.isSuggestedHighlight -> w.style?.copy(isKey = null)
                    else -> w.style
                }
                val nextIsSuggestedHighlight = when {
                    userKeptOrManualHighlight || userExplicitlyDisabledKey -> false
                    shouldBeSuggestedHighlight -> true
                    else -> false
                }

                val userKeptOrManualEmoji = !w.isSuggestedEmoji && !w.emoji.isNullOrBlank()
                val suggestedEmoji = filteredSuggestedByAllIdx[idx]
                val nextEmoji: String?
                val nextIsSuggestedEmoji: Boolean
                if (userKeptOrManualEmoji) {
                    nextEmoji = w.emoji
                    nextIsSuggestedEmoji = false
                } else if (suggestedEmoji != null) {
                    nextEmoji = suggestedEmoji
                    nextIsSuggestedEmoji = true
                } else {
                    nextEmoji = if (w.isSuggestedEmoji) null else w.emoji
                    nextIsSuggestedEmoji = false
                }

                w.copy(
                    style = nextStyle,
                    emoji = nextEmoji,
                    isSuggestedHighlight = nextIsSuggestedHighlight,
                    isSuggestedEmoji = nextIsSuggestedEmoji
                )
            }
        }

        val storedAllEmpty = result.hooks.isEmpty() &&
            mappedHighlightIndices.isEmpty() &&
            filteredSuggestedByAllIdx.isEmpty()
        val status = if (storedAllEmpty && !result.hooksErrorMessage.isNullOrBlank()) {
            GeminiAnalysisStatus.ERROR
        } else {
            GeminiAnalysisStatus.READY
        }

        val storedAnalysis = GeminiClipAnalysis(
            status = status,
            hooks = result.hooks,
            highlightWordIndices = mappedHighlightIndices.toList().sorted(),
            emojis = filteredSuggestedByAllIdx.entries.sortedBy { it.key }
                .map { SuggestedEmoji(wordIndex = it.key, emoji = it.value) },
            errorMessage = if (status == GeminiAnalysisStatus.ERROR) result.hooksErrorMessage else null,
            analyzedTranscriptHash = expectedTranscriptHash,
            hooksErrorMessage = result.hooksErrorMessage,
            retryAfterEpochMs = null,
            postTitle = targetClip.geminiAnalysis.postTitle,
            postDescription = targetClip.geminiAnalysis.postDescription,
            postHashtags = targetClip.geminiAnalysis.postHashtags,
            postTextStatus = targetClip.geminiAnalysis.postTextStatus,
            postTextErrorMessage = targetClip.geminiAnalysis.postTextErrorMessage
        )

        return targetClip.copy(
            words = mergedWords,
            geminiAnalysis = storedAnalysis,
            renderedSettingsHash = null
        )
    }
}
