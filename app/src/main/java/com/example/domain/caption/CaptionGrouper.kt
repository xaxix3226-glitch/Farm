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
    val syncMs: Long = 0L,
    val hasExitFade: Boolean = false,
    val exitFadeStartMs: Long? = null,
    val contentEndMs: Long = endMs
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

    private val EXTRA_QUESTION_EXCLAMATION_CHARS = setOf(
        '?', '!', '¿', '¡', '؟'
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
     * Preserves question marks (?), exclamation points (!) unless [stripQuestionAndExclamation] is true,
     * decimals (e.g. 3.5), emojis, and apostrophes inside words (e.g. don't, it's).
     */
    fun stripPunctuationToken(
        text: String,
        removePunctuation: Boolean = true,
        stripQuestionAndExclamation: Boolean = false
    ): String {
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
            val isStripped = cp <= 0xFFFF && (
                ch in STRIP_PUNCTUATION_CHARS ||
                    (stripQuestionAndExclamation && ch in EXTRA_QUESTION_EXCLAMATION_CHARS)
                )
            if (isStripped) {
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

        val effectiveGroupMode = groupModeOverride ?: template.groupMode
        val stripAllExceptApostrophes = template.usesPdfTimingSpec && template.stripAllPunctuationExceptApostrophes
        val effectiveRemovePunctuation = if (stripAllExceptApostrophes) removePunctuation else removePunctuation

        val prepared = ArrayList<PreparedGroupWord>(words.size)
        for (i in words.indices) {
            val rawWord = words[i]
            val cleanedText = stripPunctuationToken(
                text = rawWord.text,
                removePunctuation = effectiveRemovePunctuation,
                stripQuestionAndExclamation = stripAllExceptApostrophes
            )
            if (cleanedText.isBlank()) continue
            val updatedWord = if (cleanedText == rawWord.text) rawWord else rawWord.copy(text = cleanedText)
            prepared.add(PreparedGroupWord(cleanedWord = updatedWord, rawText = rawWord.text, originalIndex = i))
        }
        if (prepared.isEmpty()) return emptyList()

        if (effectiveGroupMode == CaptionGroupMode.SINGLE_WORD) {
            return if (template.usesPdfTimingSpec) {
                groupPdfSingleWord(prepared.map { it.cleanedWord }, template, syncMs)
            } else {
                groupSingleWord(prepared.map { it.cleanedWord }, syncMs)
            }
        }

        if (template.usesPdfTimingSpec) {
            return groupPdfFewWords(prepared, template, manualBreaks, syncMs, is916, wordsPerCaption)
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
            val desiredEnd = maxOf(lastW.endMs + 700L + syncMs, rawStarts[gIdx] + 700L)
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

    private fun groupPdfSingleWord(
        words: List<Word>,
        template: CaptionTemplate,
        syncMs: Long
    ): List<CaptionGroup> {
        if (words.isEmpty()) return emptyList()

        val starts = LongArray(words.size)
        for (i in words.indices) {
            val shifted = (words[i].startMs + syncMs).coerceAtLeast(0L)
            starts[i] = if (i == 0) shifted else maxOf(shifted, starts[i - 1] + 2L)
        }

        val fadeThreshold = template.singleWordFadePauseThresholdMs
        val fadeDelay = template.singleWordFadeDelayMs
        val fadeDur = template.exitFadeMs ?: 0L

        val groups = ArrayList<CaptionGroup>(words.size)
        for (i in words.indices) {
            val w = words[i]
            val gStart = starts[i]
            val wordEnd = maxOf(w.endMs + syncMs, gStart + 1L)
            val hasNext = i < words.lastIndex
            val nextStart = if (hasNext) starts[i + 1] else Long.MAX_VALUE
            val pauseGap = if (hasNext) nextStart - wordEnd else Long.MAX_VALUE

            val shouldFade = if (fadeDur <= 0L) {
                false
            } else if (!hasNext) {
                true
            } else if (fadeThreshold != null) {
                pauseGap > fadeThreshold
            } else {
                true
            }

            val gEnd: Long
            val fadeStartMs: Long?
            if (shouldFade) {
                val fStart = maxOf(wordEnd + fadeDelay, gStart + 1L)
                val fEnd = fStart + fadeDur
                gEnd = if (hasNext) {
                    minOf(fEnd, nextStart - 1L).coerceAtLeast(gStart + 1L)
                } else {
                    fEnd
                }
                fadeStartMs = fStart
            } else {
                gEnd = if (hasNext) {
                    (nextStart - 1L).coerceAtLeast(gStart + 1L)
                } else {
                    maxOf(wordEnd + (template.exitHoldMs ?: 0L), gStart + 1L)
                }
                fadeStartMs = null
            }

            groups.add(
                CaptionGroup(
                    words = listOf(w),
                    startMs = gStart,
                    endMs = gEnd,
                    lines = listOf(CaptionLine(words = listOf(w), text = w.text)),
                    syncMs = syncMs,
                    hasExitFade = shouldFade && fadeStartMs != null && gEnd > fadeStartMs,
                    exitFadeStartMs = fadeStartMs,
                    contentEndMs = wordEnd
                )
            )
        }
        return groups
    }

    private fun groupPdfFewWords(
        prepared: List<PreparedGroupWord>,
        template: CaptionTemplate,
        manualBreaks: ManualBreaks,
        syncMs: Long,
        is916: Boolean,
        wordsPerCaption: Int?
    ): List<CaptionGroup> {
        val maxWordsPerGroup = (wordsPerCaption ?: template.maxWords).coerceIn(1, 5)
        val minWordsPerGroup = template.minWords.coerceIn(1, maxWordsPerGroup)
        val maxLines = template.maxLines.coerceIn(1, 2)
        val widthRatio = template.maxWidthFraction ?: 0.84f
        val estimatedCharsPerLine = template.maxCharsPerLineOverride ?: run {
            val avgGlyphFactor = if (template.allCaps) 0.65f else 0.56f
            val base = (widthRatio / (template.fontSize * avgGlyphFactor)).toInt().coerceIn(12, 30)
            if (is916) base else (base * 1.35f).toInt().coerceAtMost(40)
        }
        val maxCharsPerGroup = estimatedCharsPerLine * maxLines
        val pauseSplitMs = template.pauseSplitMs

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
                    val hasLongPause = pauseMs > pauseSplitMs
                    val currentWordCount = currentChunk.size
                    val totalCharsWithWord = currentChunk.sumOf { it.cleanedWord.text.length + 1 } + item.cleanedWord.text.length

                    val atMaxWords = currentWordCount >= maxWordsPerGroup
                    val atMaxChars = totalCharsWithWord > maxCharsPerGroup

                    if (hasHardPunct || hasLongPause || atMaxWords || atMaxChars) {
                        shouldBreakBefore = true
                    } else if (hasSoftPunctuation(prevItem.rawText) && currentWordCount >= maxOf(2, minWordsPerGroup)) {
                        shouldBreakBefore = true
                    }
                }
            }

            if (shouldBreakBefore) {
                chunks.add(currentChunk)
                currentChunk = mutableListOf()
            }
            currentChunk.add(item)
        }
        if (currentChunk.isNotEmpty()) {
            chunks.add(currentChunk)
        }

        // Handle orphans / minimum words when template doesn't allow 1-word phrases (and no hard boundary blocks it)
        val finalChunks = mutableListOf<MutableList<Word>>()
        var cIdx = 0
        while (cIdx < chunks.size) {
            val rawChunk = chunks[cIdx]
            val chunkWords = rawChunk.map { it.cleanedWord }.toMutableList()
            val prevFinal = finalChunks.lastOrNull()
            val nextRaw = chunks.getOrNull(cIdx + 1)

            val needMergeUp = chunkWords.size < minWordsPerGroup && !template.allowOneWordPhrase
            if (needMergeUp && (prevFinal != null || nextRaw != null)) {
                val pauseBefore = if (prevFinal != null) {
                    chunkWords.first().startMs - prevFinal.last().endMs
                } else Long.MAX_VALUE
                val pauseAfter = if (nextRaw != null) {
                    nextRaw.first().cleanedWord.startMs - chunkWords.last().endMs
                } else Long.MAX_VALUE

                if (prevFinal != null && prevFinal.size + chunkWords.size <= maxWordsPerGroup && pauseBefore <= pauseSplitMs && pauseBefore <= pauseAfter) {
                    prevFinal.addAll(chunkWords)
                } else if (nextRaw != null && nextRaw.size + chunkWords.size <= maxWordsPerGroup && pauseAfter <= pauseSplitMs) {
                    nextRaw.addAll(0, rawChunk)
                } else if (prevFinal != null && prevFinal.size > minWordsPerGroup && prevFinal.size - 1 >= minWordsPerGroup && pauseBefore <= pauseSplitMs) {
                    val borrowed = prevFinal.removeAt(prevFinal.lastIndex)
                    chunkWords.add(0, borrowed)
                    finalChunks.add(chunkWords)
                } else {
                    finalChunks.add(chunkWords)
                }
            } else {
                finalChunks.add(chunkWords)
            }
            cIdx++
        }

        val groupCount = finalChunks.size
        val starts = LongArray(groupCount)
        val minLetterRevealStepMs = maxOf(template.typewriterMinMsPerChar, template.glitchRevealMinMsPerChar)

        for (gIdx in finalChunks.indices) {
            val firstW = finalChunks[gIdx].first()
            val shiftedStart = (firstW.startMs + template.groupLeadInMs + syncMs).coerceAtLeast(0L)
            starts[gIdx] = if (gIdx == 0) {
                shiftedStart
            } else {
                maxOf(shiftedStart, starts[gIdx - 1] + 2L)
            }
        }

        val timedGroups = ArrayList<CaptionGroup>(groupCount)
        for (gIdx in finalChunks.indices) {
            val cWords = finalChunks[gIdx]
            val gStart = starts[gIdx]
            val lastW = cWords.last()
            val rawLastStart = maxOf(lastW.startMs + syncMs, gStart)
            var contentEnd = maxOf(lastW.endMs + syncMs, rawLastStart + 1L)
            if (minLetterRevealStepMs > 0L) {
                val charsInLast = countGraphemesLocal(lastW.text).coerceAtLeast(1)
                val minEndForChars = rawLastStart + charsInLast * minLetterRevealStepMs
                contentEnd = maxOf(contentEnd, minEndForChars)
            }

            val hasNext = gIdx < finalChunks.lastIndex
            val nextStart = if (hasNext) starts[gIdx + 1] else Long.MAX_VALUE
            val exitHold = template.exitHoldMs ?: 0L
            val exitFade = template.exitFadeMs ?: 0L

            val gEnd: Long
            val hasExitFade: Boolean
            val exitFadeStartMs: Long?

            if (exitFade > 0L) {
                val fadeStart = contentEnd + exitHold
                val fadeEnd = fadeStart + exitFade
                gEnd = if (hasNext) {
                    minOf(fadeEnd, nextStart - 1L).coerceAtLeast(gStart + 1L)
                } else {
                    fadeEnd
                }
                hasExitFade = gEnd > fadeStart
                exitFadeStartMs = if (hasExitFade) fadeStart else null
            } else {
                // Instant disappearance
                val naturalEnd = contentEnd + exitHold
                gEnd = if (hasNext) {
                    if (template.id == "yellow_word_highlight") {
                        // #1 Yellow Word Highlight: disappears instantly on the frame the next phrase starts
                        (nextStart - 1L).coerceAtLeast(gStart + 1L)
                    } else if (template.id == "green_box_highlight") {
                        // #4 Green Box Highlight: disappears when next phrase starts, or 120ms after last word ends
                        val gap = nextStart - contentEnd
                        if (gap <= pauseSplitMs) {
                            (nextStart - 1L).coerceAtLeast(gStart + 1L)
                        } else {
                            minOf(naturalEnd, nextStart - 1L).coerceAtLeast(gStart + 1L)
                        }
                    } else {
                        // #3 Cyan, #6 Typewriter, #10 Handwritten Underline: removed hold ms after last word unless next starts sooner
                        minOf(naturalEnd, nextStart - 1L).coerceAtLeast(gStart + 1L)
                    }
                } else {
                    naturalEnd
                }
                hasExitFade = false
                exitFadeStartMs = null
            }

            val lines = formatLines(cWords, estimatedCharsPerLine, maxLines)
            timedGroups.add(
                CaptionGroup(
                    words = cWords,
                    startMs = gStart,
                    endMs = gEnd,
                    lines = lines,
                    syncMs = syncMs,
                    hasExitFade = hasExitFade,
                    exitFadeStartMs = exitFadeStartMs,
                    contentEndMs = contentEnd
                )
            )
        }
        return timedGroups
    }

    private fun countGraphemesLocal(text: String): Int {
        if (text.isEmpty()) return 0
        val it = java.text.BreakIterator.getCharacterInstance()
        it.setText(text)
        var count = 0
        while (it.next() != java.text.BreakIterator.DONE) {
            count++
        }
        return count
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
