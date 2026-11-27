package com.example.domain.caption

import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.ManualBreaks
import com.example.domain.model.Word

data class CaptionLine(
    val words: List<Word>,
    val text: String
)

data class CaptionGroup(
    val words: List<Word>,
    val startMs: Long,
    val endMs: Long,
    val lines: List<CaptionLine> = emptyList(),
    val syncMs: Long = 0L
) {
    val text: String get() = words.joinToString(" ") { it.text }
}

object CaptionGrouper {

    val WEAK_WORDS = setOf(
        "a", "an", "the", "to", "of", "in", "on", "at", "for", "and", "but", "or", "with", "my", "your", "is", "are"
    )

    val SINGLE_WORD_WEAK = setOf(
        "a", "an", "the", "to", "of", "in", "on", "at", "is", "it", "and", "but", "or", "i"
    )

    val EMPHASIS_WORDS = setOf(
        "never", "always", "secret", "free", "nobody", "everything", "crazy", "best", "worst"
    )

    fun isWeakWord(text: String): Boolean {
        val clean = text.lowercase().replace(Regex("[^a-z]"), "")
        return clean in WEAK_WORDS
    }

    fun isEmphasisWord(text: String): Boolean {
        if (text.any { it.isDigit() }) return true
        val clean = text.lowercase().replace(Regex("[^a-z0-9]"), "")
        return clean in EMPHASIS_WORDS
    }

    fun hasSentencePunctuation(text: String): Boolean {
        return text.endsWith(".") || text.endsWith("?") || text.endsWith("!") ||
            text.endsWith("؟") || text.endsWith("。")
    }

    fun hasSoftPunctuation(text: String): Boolean {
        return text.endsWith(",") || text.endsWith(";") || text.endsWith(":") || text.endsWith("،")
    }

    /**
     * Pure, deterministic caption grouping engine used by preview AND export.
     * Applies [syncMs] once to every group's [startMs] and [endMs], and stores [syncMs]
     * on the group so [CaptionTimeline] shifts raw [Word] times strictly once.
     *
     * [wordsPerCaption] (1..6) controls multi-word templates. Templates with
     * [CaptionGroupMode.SINGLE_WORD] always ignore [wordsPerCaption] and show 1 word at a time.
     * Multi-word lines never leave a single orphan word on its own line unless setting is 1.
     */
    fun group(
        words: List<Word>,
        template: CaptionTemplate,
        manualBreaks: ManualBreaks = ManualBreaks(),
        syncMs: Long = 0L,
        is916: Boolean = true,
        groupModeOverride: CaptionGroupMode? = null,
        wordsPerCaption: Int? = null
    ): List<CaptionGroup> {
        if (words.isEmpty()) return emptyList()

        val effectiveGroupMode = groupModeOverride ?: template.groupMode
        if (effectiveGroupMode == CaptionGroupMode.SINGLE_WORD) {
            // Single Word template strictly ignores the Words per caption setting
            return groupSingleWord(words, syncMs)
        }

        val resolvedMaxWords = (wordsPerCaption ?: template.maxWords).coerceIn(1, 6)
        if (resolvedMaxWords == 1) {
            return groupSingleWord(words, syncMs)
        }

        val maxWordsPerGroup = resolvedMaxWords.coerceIn(2, 6)
        val maxLines = template.maxLines.coerceIn(1, 2)
        val maxCharsPerLine = if (is916) 16 else 28
        val maxCharsPerGroup = maxCharsPerLine * maxLines

        // 1. Initial chunking pass based on punctuation, pauses, word limits, and manual breaks
        val chunks = mutableListOf<MutableList<Word>>()
        var currentChunk = mutableListOf<Word>()

        for (i in words.indices) {
            val word = words[i]
            val prevWord = words.getOrNull(i - 1)

            val forcedBreakHere = i in manualBreaks.forcedBreaks
            val forcedJoinHere = i in manualBreaks.forcedJoins

            var shouldBreakBefore = false

            if (currentChunk.isNotEmpty() && prevWord != null) {
                if (forcedBreakHere) {
                    shouldBreakBefore = true
                } else if (!forcedJoinHere) {
                    val pauseMs = word.startMs - prevWord.endMs
                    val hasHardPunct = hasSentencePunctuation(prevWord.text)
                    val hasLongPause = pauseMs >= 300L

                    val currentWordCount = currentChunk.size
                    val totalCharsWithWord = currentChunk.sumOf { it.text.length + 1 } + word.text.length

                    val atMaxWords = currentWordCount >= maxWordsPerGroup
                    val atMaxChars = totalCharsWithWord > maxCharsPerGroup

                    if (hasHardPunct || hasLongPause) {
                        shouldBreakBefore = true
                    } else if (atMaxWords || atMaxChars) {
                        // Avoid ending previous chunk on a weak word unless chunk already has max+1 words
                        if (isWeakWord(prevWord.text) && currentChunk.size > 2) {
                            if (currentWordCount >= maxWordsPerGroup + 1) {
                                shouldBreakBefore = true
                            }
                        } else {
                            shouldBreakBefore = true
                        }
                    } else if (hasSoftPunctuation(prevWord.text) && currentWordCount >= 2) {
                        shouldBreakBefore = true
                    }
                }
            }

            if (shouldBreakBefore) {
                chunks.add(currentChunk)
                currentChunk = mutableListOf()
            }
            currentChunk.add(word)
        }
        if (currentChunk.isNotEmpty()) {
            chunks.add(currentChunk)
        }

        // 2. Eliminate single-word orphan chunks when wordsPerCaption > 1
        //    (merge trailing or inline 1-word chunks with adjacent chunk unless separated by >= 500ms pause)
        val nonOrphanChunks = mutableListOf<MutableList<Word>>()
        var chunkIdx = 0
        while (chunkIdx < chunks.size) {
            val chunk = chunks[chunkIdx]
            if (chunk.size == 1 && (nonOrphanChunks.isNotEmpty() || chunkIdx < chunks.lastIndex)) {
                val orphanWord = chunk[0]
                val prevChunk = nonOrphanChunks.lastOrNull()
                val nextChunk = chunks.getOrNull(chunkIdx + 1)

                val pauseBefore = if (prevChunk != null) orphanWord.startMs - prevChunk.last().endMs else Long.MAX_VALUE
                val pauseAfter = if (nextChunk != null) nextChunk.first().startMs - orphanWord.endMs else Long.MAX_VALUE

                if (pauseBefore >= 500L && pauseAfter >= 500L) {
                    // Preserve genuinely isolated single word surrounded by long silence on both sides
                    nonOrphanChunks.add(chunk)
                } else if (prevChunk != null && (pauseBefore <= pauseAfter || nextChunk == null)) {
                    prevChunk.add(orphanWord)
                } else if (nextChunk != null) {
                    nextChunk.add(0, orphanWord)
                } else {
                    nonOrphanChunks.add(chunk)
                }
            } else {
                nonOrphanChunks.add(chunk)
            }
            chunkIdx++
        }

        // 3. Merge groups that would be shorter than 400 ms (so nothing flashes)
        val mergedDurationChunks = mutableListOf<List<Word>>()
        var mIdx = 0
        while (mIdx < nonOrphanChunks.size) {
            val chunk = nonOrphanChunks[mIdx]
            val rawDuration = (chunk.last().endMs - chunk.first().startMs) + 210L // 60ms lead + 150ms hold
            if (rawDuration < 400L && mIdx < nonOrphanChunks.lastIndex) {
                val next = nonOrphanChunks[mIdx + 1]
                val combined = chunk + next
                mergedDurationChunks.add(combined)
                mIdx += 2
            } else {
                mergedDurationChunks.add(chunk)
                mIdx++
            }
        }

        // 4. Calculate timing: starts 60 ms BEFORE first word, ends at last word's end plus 150 ms hold,
        // minimum 400 ms duration when space permits, and strictly non-overlapping with the next group.
        val rawStarts = LongArray(mergedDurationChunks.size)
        val rawEnds = LongArray(mergedDurationChunks.size)
        for (gIdx in mergedDurationChunks.indices) {
            val cWords = mergedDurationChunks[gIdx]
            val firstW = cWords.first()
            val lastW = cWords.last()

            val shiftedStart = (firstW.startMs - 60L + syncMs).coerceAtLeast(0L)
            rawStarts[gIdx] = if (gIdx == 0) {
                shiftedStart
            } else {
                maxOf(shiftedStart, rawStarts[gIdx - 1] + 1L)
            }
            val desiredEnd = maxOf(lastW.endMs + 150L + syncMs, rawStarts[gIdx] + 400L)
            rawEnds[gIdx] = desiredEnd
        }

        val timedGroups = mutableListOf<CaptionGroup>()
        for (gIdx in mergedDurationChunks.indices) {
            val cWords = mergedDurationChunks[gIdx]
            val shiftedStart = rawStarts[gIdx]
            val shiftedEnd = if (gIdx < mergedDurationChunks.lastIndex) {
                minOf(rawEnds[gIdx], rawStarts[gIdx + 1] - 1L).coerceAtLeast(shiftedStart)
            } else {
                rawEnds[gIdx]
            }

            val lines = formatLines(cWords, maxCharsPerLine, maxLines)
            timedGroups.add(
                CaptionGroup(
                    words = cWords,
                    startMs = shiftedStart,
                    endMs = shiftedEnd,
                    lines = lines,
                    syncMs = syncMs
                )
            )
        }

        return timedGroups
    }

    const val MIN_WORD_DISPLAY_MS: Long = 150L

    /**
     * SINGLE_WORD grouping with fast-speech protection:
     * - Displays every word for at least [MIN_WORD_DISPLAY_MS] (~150 ms) so nothing flashes for 1 frame.
     * - When consecutive spoken words are faster than [MIN_WORD_DISPLAY_MS] (both shorter than 150ms
     *   and starting less than 150ms apart), merges them cleanly into a 2-word pair.
     * - Strictly non-overlapping across groups: group[i].endMs < group[i + 1].startMs.
     */
    private fun groupSingleWord(
        words: List<Word>,
        syncMs: Long
    ): List<CaptionGroup> {
        if (words.isEmpty()) return emptyList()

        // Pair consecutive fast-speech (<150ms) short words so nothing flashes for 1 frame
        val pairedWords = mutableListOf<List<Word>>()
        var idx = 0
        while (idx < words.size) {
            val w1 = words[idx]
            val w2 = words.getOrNull(idx + 1)
            if (w2 != null) {
                val w1DurMs = (w1.endMs - w1.startMs).coerceAtLeast(0L)
                val w2DurMs = (w2.endMs - w2.startMs).coerceAtLeast(0L)
                val gapToNextMs = (w2.startMs - w1.startMs).coerceAtLeast(0L)
                val isFastPair = w1DurMs < MIN_WORD_DISPLAY_MS &&
                    w2DurMs < MIN_WORD_DISPLAY_MS &&
                    gapToNextMs < MIN_WORD_DISPLAY_MS
                if (isFastPair) {
                    pairedWords.add(listOf(w1, w2))
                    idx += 2
                    continue
                }
            }
            pairedWords.add(listOf(w1))
            idx++
        }

        val starts = LongArray(pairedWords.size)
        for (i in pairedWords.indices) {
            val firstW = pairedWords[i].first()
            val shifted = (firstW.startMs + syncMs).coerceAtLeast(0L)
            starts[i] = if (i == 0) {
                shifted
            } else {
                maxOf(shifted, starts[i - 1] + MIN_WORD_DISPLAY_MS + 1L)
            }
        }

        val timedGroups = mutableListOf<CaptionGroup>()
        for (i in pairedWords.indices) {
            val gWords = pairedWords[i]
            val lastW = gWords.last()
            val gStart = starts[i]
            val minDur = if (gWords.size > 1) 260L else 250L
            val desiredEnd = maxOf(lastW.endMs + syncMs + 200L, gStart + minDur)
            val gEnd = if (i < pairedWords.lastIndex) {
                minOf(desiredEnd, starts[i + 1] - 1L).coerceAtLeast(gStart + MIN_WORD_DISPLAY_MS)
            } else {
                desiredEnd
            }

            timedGroups.add(
                CaptionGroup(
                    words = gWords,
                    startMs = gStart,
                    endMs = gEnd,
                    lines = listOf(CaptionLine(words = gWords, text = gWords.joinToString(" ") { it.text })),
                    syncMs = syncMs
                )
            )
        }

        return timedGroups
    }

    /**
     * Wraps [words] across up to [maxLines] lines without ever leaving a single orphan word
     * alone on a wrapped line when the group has >= 2 words.
     */
    private fun formatLines(words: List<Word>, maxCharsPerLine: Int, maxLines: Int): List<CaptionLine> {
        if (words.isEmpty()) return emptyList()
        if (words.size <= 2 || maxLines == 1) {
            return listOf(CaptionLine(words = words, text = words.joinToString(" ") { it.text }))
        }

        val rawLines = mutableListOf<MutableList<Word>>()
        var currentLineWords = mutableListOf<Word>()
        var currentLen = 0

        for (w in words) {
            val wLen = w.text.length + 1
            if (currentLineWords.isNotEmpty() && (currentLen + wLen > maxCharsPerLine) && rawLines.size < maxLines - 1) {
                rawLines.add(currentLineWords)
                currentLineWords = mutableListOf(w)
                currentLen = w.text.length
            } else {
                currentLineWords.add(w)
                currentLen += wLen
            }
        }
        if (currentLineWords.isNotEmpty()) {
            rawLines.add(currentLineWords)
        }

        // Prevent a single orphan word on any wrapped line when group has >= 2 words
        if (rawLines.size >= 2 && rawLines.last().size == 1) {
            val prev = rawLines[rawLines.lastIndex - 1]
            if (prev.size >= 3) {
                val borrowed = prev.removeAt(prev.lastIndex)
                rawLines.last().add(0, borrowed)
            } else {
                // prev has 2 words, last has 1 (total 3): merge onto previous line rather than leaving 1 orphan word
                prev.addAll(rawLines.removeAt(rawLines.lastIndex))
            }
        }

        return rawLines.map { lineWords ->
            CaptionLine(words = lineWords.toList(), text = lineWords.joinToString(" ") { it.text })
        }
    }

    fun findActiveGroup(groups: List<CaptionGroup>, timeMs: Long): CaptionGroup? {
        return groups.lastOrNull { timeMs in it.startMs..it.endMs }
    }
}
