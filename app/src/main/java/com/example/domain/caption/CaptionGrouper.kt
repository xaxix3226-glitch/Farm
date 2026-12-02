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

    const val MIN_WORD_DISPLAY_MS: Long = 150L
    const val MIN_GROUP_GAP_MS: Long = 40L

    private val STRIP_PUNCTUATION_CHARS = setOf(
        ',', '.', ';', ':', '،', '。',
        '"', '\'', '“', '”', '‘', '’', '«', '»',
        '(', ')', '[', ']', '{', '}', '<', '>',
        '-', '–', '—'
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
        val trimmed = text.trimEnd('"', '\'', '”', '’', '»', ')', ']', '}')
        return trimmed.endsWith(".") || trimmed.endsWith("?") || trimmed.endsWith("!") ||
            trimmed.endsWith("؟") || trimmed.endsWith("。")
    }

    fun hasSoftPunctuation(text: String): Boolean {
        val trimmed = text.trimEnd('"', '\'', '”', '’', '»', ')', ']', '}')
        return trimmed.endsWith(",") || trimmed.endsWith(";") || trimmed.endsWith(":") || trimmed.endsWith("،")
    }

    /**
     * Strips commas, periods, semicolons, colons, outer quotes, brackets, and dashes.
     * Preserves question marks (?), exclamation points (!), decimals (e.g. 3.5),
     * emojis, and apostrophes inside words (e.g. don't, it's).
     */
    fun stripPunctuationToken(text: String, removePunctuation: Boolean = true): String {
        if (!removePunctuation || text.isEmpty()) return text

        val codePoints = mutableListOf<Int>()
        var offset = 0
        while (offset < text.length) {
            val cp = Character.codePointAt(text, offset)
            codePoints.add(cp)
            offset += Character.charCount(cp)
        }

        val sb = StringBuilder(text.length)
        for (i in codePoints.indices) {
            val cp = codePoints[i]
            val ch = if (cp <= 0xFFFF) cp.toChar() else '\u0000'
            if (cp <= 0xFFFF && ch in STRIP_PUNCTUATION_CHARS) {
                val prevCp = codePoints.getOrNull(i - 1)
                val nextCp = codePoints.getOrNull(i + 1)
                val isInternalApostrophe = (ch == '\'' || ch == '’') &&
                    prevCp != null && nextCp != null &&
                    Character.isLetterOrDigit(prevCp) && Character.isLetterOrDigit(nextCp)
                val isDecimalDot = ch == '.' &&
                    prevCp != null && nextCp != null &&
                    Character.isDigit(prevCp) && Character.isDigit(nextCp)
                if (isInternalApostrophe || isDecimalDot) {
                    sb.appendCodePoint(cp)
                }
            } else {
                sb.appendCodePoint(cp)
            }
        }
        return sb.toString().trim()
    }

    private data class PreparedGroupWord(
        val cleanedWord: Word,
        val rawText: String,
        val originalIndex: Int
    )

    /**
     * Pure, deterministic caption grouping engine used by preview AND export.
     * Applies [syncMs] once to every group's [startMs] and [endMs], and stores [syncMs]
     * on the group so [CaptionTimeline] shifts raw [Word] times strictly once.
     *
     * Rules:
     * - Strips configured punctuation before grouping when [removePunctuation] is true.
     * - Groups 2–4 words (~18 chars/line on 9:16), max 2 lines (or 1 word in [CaptionGroupMode.SINGLE_WORD]).
     * - Strictly one group on screen at a time with >= [MIN_GROUP_GAP_MS] (40 ms) gap.
     */
    fun group(
        words: List<Word>,
        template: CaptionTemplate,
        manualBreaks: ManualBreaks = ManualBreaks(),
        syncMs: Long = 0L,
        is916: Boolean = true,
        groupModeOverride: CaptionGroupMode? = null,
        wordsPerCaption: Int? = null,
        removePunctuation: Boolean = true
    ): List<CaptionGroup> {
        if (words.isEmpty()) return emptyList()

        val prepared = ArrayList<PreparedGroupWord>(words.size)
        for (i in words.indices) {
            val rawWord = words[i]
            val cleanedText = stripPunctuationToken(rawWord.text, removePunctuation)
            if (cleanedText.isBlank()) continue
            val updatedWord = if (cleanedText == rawWord.text) rawWord else rawWord.copy(text = cleanedText)
            prepared.add(PreparedGroupWord(cleanedWord = updatedWord, rawText = rawWord.text, originalIndex = i))
        }
        if (prepared.isEmpty()) return emptyList()

        val effectiveGroupMode = groupModeOverride ?: template.groupMode
        if (effectiveGroupMode == CaptionGroupMode.SINGLE_WORD) {
            return groupSingleWord(prepared.map { it.cleanedWord }, syncMs)
        }

        val resolvedMaxWords = (wordsPerCaption ?: template.maxWords).coerceIn(2, 4)
        val maxWordsPerGroup = resolvedMaxWords
        val maxLines = template.maxLines.coerceIn(1, 2)
        val maxCharsPerLine = if (is916) 18 else 28
        val maxCharsPerGroup = maxCharsPerLine * maxLines

        // 1. Initial chunking pass based on raw sentence/pause cues, cleaned line width, word limits, and manual breaks
        val chunks = mutableListOf<MutableList<PreparedGroupWord>>()
        var currentChunk = mutableListOf<PreparedGroupWord>()

        for (i in prepared.indices) {
            val item = prepared[i]
            val prevItem = prepared.getOrNull(i - 1)

            val forcedBreakHere = item.originalIndex in manualBreaks.forcedBreaks
            val forcedJoinHere = item.originalIndex in manualBreaks.forcedJoins

            var shouldBreakBefore = false

            if (currentChunk.isNotEmpty() && prevItem != null) {
                if (forcedBreakHere) {
                    shouldBreakBefore = true
                } else if (!forcedJoinHere) {
                    val pauseMs = item.cleanedWord.startMs - prevItem.cleanedWord.endMs
                    val hasHardPunct = hasSentencePunctuation(prevItem.rawText)
                    val hasLongPause = pauseMs >= 300L

                    val currentWordCount = currentChunk.size
                    val totalCharsWithWord = currentChunk.sumOf { it.cleanedWord.text.length + 1 } + item.cleanedWord.text.length

                    val atMaxWords = currentWordCount >= maxWordsPerGroup
                    val atMaxChars = totalCharsWithWord > maxCharsPerGroup

                    if (hasHardPunct || hasLongPause) {
                        shouldBreakBefore = true
                    } else if (atMaxWords || atMaxChars) {
                        shouldBreakBefore = true
                    } else if (hasSoftPunctuation(prevItem.rawText) && currentWordCount >= 2) {
                        shouldBreakBefore = true
                    }
                }
            }

            if (shouldBreakBefore) {
                val carryWeakWord = if (
                    currentChunk.size >= 3 &&
                    prevItem != null &&
                    !hasSentencePunctuation(prevItem.rawText) &&
                    !hasSoftPunctuation(prevItem.rawText) &&
                    (item.cleanedWord.startMs - prevItem.cleanedWord.endMs) < 300L &&
                    item.originalIndex !in manualBreaks.forcedBreaks &&
                    prevItem.originalIndex !in manualBreaks.forcedJoins &&
                    isWeakWord(prevItem.cleanedWord.text)
                ) {
                    currentChunk.removeAt(currentChunk.lastIndex)
                } else {
                    null
                }
                chunks.add(currentChunk)
                currentChunk = if (carryWeakWord != null) {
                    mutableListOf(carryWeakWord)
                } else {
                    mutableListOf()
                }
            }
            currentChunk.add(item)
        }
        if (currentChunk.isNotEmpty()) {
            chunks.add(currentChunk)
        }

        // 2. Eliminate single-word orphan chunks when wordsPerCaption > 1 without exceeding maxWordsPerGroup
        val nonOrphanChunks = mutableListOf<MutableList<Word>>()
        var chunkIdx = 0
        while (chunkIdx < chunks.size) {
            val chunkWords = chunks[chunkIdx].map { it.cleanedWord }.toMutableList()
            if (chunkWords.size == 1 && (nonOrphanChunks.isNotEmpty() || chunkIdx < chunks.lastIndex)) {
                val orphanWord = chunkWords[0]
                val prevChunk = nonOrphanChunks.lastOrNull()
                val nextChunkRaw = chunks.getOrNull(chunkIdx + 1)

                val pauseBefore = if (prevChunk != null) orphanWord.startMs - prevChunk.last().endMs else Long.MAX_VALUE
                val pauseAfter = if (nextChunkRaw != null) nextChunkRaw.first().cleanedWord.startMs - orphanWord.endMs else Long.MAX_VALUE

                if (pauseBefore >= 500L && pauseAfter >= 500L) {
                    nonOrphanChunks.add(chunkWords)
                } else if (prevChunk != null && prevChunk.size < maxWordsPerGroup && (pauseBefore <= pauseAfter || nextChunkRaw == null)) {
                    prevChunk.add(orphanWord)
                } else if (nextChunkRaw != null && nextChunkRaw.size < maxWordsPerGroup) {
                    nextChunkRaw.add(0, chunks[chunkIdx][0])
                } else if (prevChunk != null && prevChunk.size >= 3) {
                    // Rebalance e.g. [4] + [1] -> [3] + [2] so neither exceeds maxWordsPerGroup nor leaves a 1-word orphan
                    val borrowed = prevChunk.removeAt(prevChunk.lastIndex)
                    nonOrphanChunks.add(mutableListOf(borrowed, orphanWord))
                } else {
                    nonOrphanChunks.add(chunkWords)
                }
            } else {
                nonOrphanChunks.add(chunkWords)
            }
            chunkIdx++
        }

        // 3. Merge adjacent tiny groups (< 400 ms) only when combined size fits maxWordsPerGroup
        val mergedDurationChunks = mutableListOf<List<Word>>()
        var mIdx = 0
        while (mIdx < nonOrphanChunks.size) {
            val chunk = nonOrphanChunks[mIdx]
            val rawDuration = (chunk.last().endMs - chunk.first().startMs) + 210L
            val next = nonOrphanChunks.getOrNull(mIdx + 1)
            if (rawDuration < 400L && next != null && (chunk.size + next.size <= maxWordsPerGroup)) {
                mergedDurationChunks.add(chunk + next)
                mIdx += 2
            } else {
                mergedDurationChunks.add(chunk)
                mIdx++
            }
        }

        // 4. Calculate timing: starts 60 ms BEFORE first word, ends at last word's end plus 150 ms hold,
        // minimum 400 ms duration when space permits, and strictly >= 40 ms gap before the next group.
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
                maxOf(shiftedStart, rawStarts[gIdx - 1] + MIN_WORD_DISPLAY_MS + MIN_GROUP_GAP_MS)
            }
            val desiredEnd = maxOf(lastW.endMs + 150L + syncMs, rawStarts[gIdx] + 400L)
            rawEnds[gIdx] = desiredEnd
        }

        val timedGroups = mutableListOf<CaptionGroup>()
        for (gIdx in mergedDurationChunks.indices) {
            val cWords = mergedDurationChunks[gIdx]
            val shiftedStart = rawStarts[gIdx]
            val shiftedEnd = if (gIdx < mergedDurationChunks.lastIndex) {
                minOf(rawEnds[gIdx], rawStarts[gIdx + 1] - MIN_GROUP_GAP_MS).coerceAtLeast(shiftedStart)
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

    /**
     * SINGLE_WORD grouping with strict 1 word per group and >= 40 ms inter-group gap:
     * - Displays strictly one word at a time for at least [MIN_WORD_DISPLAY_MS] (150 ms).
     * - Enforces >= [MIN_GROUP_GAP_MS] (40 ms) between consecutive groups.
     */
    private fun groupSingleWord(
        words: List<Word>,
        syncMs: Long
    ): List<CaptionGroup> {
        if (words.isEmpty()) return emptyList()

        val singleWords = words.map { listOf(it) }

        val starts = LongArray(singleWords.size)
        for (i in singleWords.indices) {
            val firstW = singleWords[i].first()
            val shifted = (firstW.startMs + syncMs).coerceAtLeast(0L)
            starts[i] = if (i == 0) {
                shifted
            } else {
                maxOf(shifted, starts[i - 1] + MIN_WORD_DISPLAY_MS + MIN_GROUP_GAP_MS)
            }
        }

        val timedGroups = mutableListOf<CaptionGroup>()
        for (i in singleWords.indices) {
            val gWords = singleWords[i]
            val lastW = gWords.last()
            val gStart = starts[i]
            val minDur = 220L
            val desiredEnd = maxOf(lastW.endMs + syncMs + 200L, gStart + minDur)
            val gEnd = if (i < singleWords.lastIndex) {
                minOf(desiredEnd, starts[i + 1] - MIN_GROUP_GAP_MS).coerceAtLeast(gStart + MIN_WORD_DISPLAY_MS)
            } else {
                desiredEnd
            }

            timedGroups.add(
                CaptionGroup(
                    words = gWords,
                    startMs = gStart,
                    endMs = gEnd,
                    lines = listOf(CaptionLine(words = gWords, text = gWords[0].text)),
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
