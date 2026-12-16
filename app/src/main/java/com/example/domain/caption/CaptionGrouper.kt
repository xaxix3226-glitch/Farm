package com.example.domain.caption

import com.example.domain.model.CaptionBehaviorSettings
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
        removePunctuation: Boolean = true,
        behavior: CaptionBehaviorSettings? = null
    ): List<CaptionGroup> {
        if (words.isEmpty()) return emptyList()
        if (template.id == BuiltInTemplates.BUILD_UP_FADE_ID) {
            return groupBuildUpFade(
                words = words,
                template = template,
                manualBreaks = manualBreaks,
                syncMs = behavior?.syncMs ?: syncMs,
                removePunctuation = behavior?.removePunctuation ?: removePunctuation
            )
        }
        if (template.id == BuiltInTemplates.CLEAN_SUBTITLE_ID) {
            return groupCleanSubtitle(
                words = words,
                manualBreaks = manualBreaks,
                syncMs = behavior?.syncMs ?: syncMs
            )
        }
        if (template.id == BuiltInTemplates.TIGHT_WORD_ID) {
            return groupTightWord(
                words = words,
                syncMs = behavior?.syncMs ?: syncMs,
                removePunctuation = behavior?.removePunctuation ?: removePunctuation
            )
        }
        if (behavior != null) {
            return groupWithBehavior(
                words = words,
                behavior = behavior,
                manualBreaks = manualBreaks,
                is916 = is916,
                groupModeOverride = groupModeOverride,
                wordsPerCaptionOverride = wordsPerCaption
            )
        }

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

        if (effectiveGroupMode == CaptionGroupMode.PHRASE) {
            return groupPhrase(prepared, template, manualBreaks, syncMs, is916, wordsPerCaption)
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

    private fun groupPhrase(
        prepared: List<PreparedGroupWord>,
        template: CaptionTemplate,
        manualBreaks: ManualBreaks = ManualBreaks(),
        syncMs: Long = 0L,
        is916: Boolean = true,
        wordsPerCaption: Int? = null
    ): List<CaptionGroup> {
        if (prepared.isEmpty()) return emptyList()

        val maxWords = (wordsPerCaption ?: template.maxWords).coerceIn(1, 8)
        val maxLines = template.maxLines.coerceIn(1, 2)
        val maxCharsPerLine = if (is916) 24 else 34

        // 1. Initial chunking: split at sentence-ending punctuation and pauses > 350 ms, capped at maxWords
        val chunks = mutableListOf<MutableList<PreparedGroupWord>>()
        var currentChunk = mutableListOf<PreparedGroupWord>()

        for (i in prepared.indices) {
            val item = prepared[i]
            val prevItem = prepared.getOrNull(i - 1)

            val forcedBreakHere = item.originalIndex in manualBreaks.forcedBreaks
            val forcedJoinHere = item.originalIndex in manualBreaks.forcedJoins

            var shouldBreak = false
            if (currentChunk.isNotEmpty() && prevItem != null) {
                if (forcedBreakHere) {
                    shouldBreak = true
                } else if (!forcedJoinHere) {
                    val pauseMs = item.cleanedWord.startMs - prevItem.cleanedWord.endMs
                    val hasPunct = hasSentencePunctuation(prevItem.rawText)
                    val isLongPause = pauseMs > 350L
                    val isMaxWords = currentChunk.size >= maxWords

                    if (hasPunct || isLongPause || isMaxWords) {
                        shouldBreak = true
                    }
                }
            }

            if (shouldBreak) {
                chunks.add(currentChunk)
                currentChunk = mutableListOf()
            }
            currentChunk.add(item)
        }
        if (currentChunk.isNotEmpty()) {
            chunks.add(currentChunk)
        }

        // 2. Minimum duration requirement:
        // "a group must stay on screen for at least 700 ms, so if a phrase would be shorter,
        // merge it with the following words while still respecting maxWords"
        val mergedChunks = mutableListOf<MutableList<PreparedGroupWord>>()
        var cIdx = 0
        while (cIdx < chunks.size) {
            val chunk = chunks[cIdx].toMutableList()
            while (cIdx + 1 < chunks.size) {
                val duration = chunk.last().cleanedWord.endMs - chunk.first().cleanedWord.startMs
                val nextChunk = chunks[cIdx + 1]
                if (duration < 700L && (chunk.size + nextChunk.size <= maxWords)) {
                    chunk.addAll(nextChunk)
                    cIdx++
                } else {
                    break
                }
            }
            mergedChunks.add(chunk)
            cIdx++
        }

        // 3. Timing:
        // "the next group starts when the previous one ends and groups never overlap;
        // the whole phrase appears at its first word's start time."
        val result = mutableListOf<CaptionGroup>()
        for (gIdx in mergedChunks.indices) {
            val pWords = mergedChunks[gIdx]
            val gWords = pWords.map { it.cleanedWord }
            val firstW = gWords.first()
            val lastW = gWords.last()

            val gStart = (firstW.startMs + syncMs).coerceAtLeast(0L)
            val minDesiredEnd = maxOf(gStart + 700L, lastW.endMs + syncMs)

            val nextStart = if (gIdx < mergedChunks.lastIndex) {
                (mergedChunks[gIdx + 1].first().cleanedWord.startMs + syncMs).coerceAtLeast(0L)
            } else {
                null
            }

            val gEnd = if (nextStart != null) {
                nextStart.coerceAtLeast(gStart)
            } else {
                minDesiredEnd
            }

            val lines = formatLines(gWords, maxCharsPerLine, maxLines)
            result.add(
                CaptionGroup(
                    words = gWords,
                    startMs = gStart,
                    endMs = gEnd,
                    lines = lines,
                    syncMs = syncMs
                )
            )
        }
        return result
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
     * Template-independent grouping driven strictly by [CaptionBehaviorSettings].
     * Changing style, color, effect, font, or highlight color never alters grouping, timing, or line breaks.
     */
    private fun groupWithBehavior(
        words: List<Word>,
        behavior: CaptionBehaviorSettings,
        manualBreaks: ManualBreaks,
        is916: Boolean,
        groupModeOverride: CaptionGroupMode?,
        wordsPerCaptionOverride: Int?
    ): List<CaptionGroup> {
        val syncMs = behavior.syncMs
        val prepared = ArrayList<PreparedGroupWord>(words.size)
        for (i in words.indices) {
            val rawWord = words[i]
            val cleanedText = stripPunctuationToken(
                text = rawWord.text,
                removePunctuation = behavior.removePunctuation,
                stripQuestionAndExclamation = behavior.stripAllPunctuationExceptApostrophes
            )
            if (cleanedText.isBlank()) continue
            val updatedWord = if (cleanedText == rawWord.text) rawWord else rawWord.copy(text = cleanedText)
            prepared.add(PreparedGroupWord(cleanedWord = updatedWord, rawText = rawWord.text, originalIndex = i))
        }
        if (prepared.isEmpty()) return emptyList()

        val targetWordsPerCaption = (wordsPerCaptionOverride ?: behavior.wordsPerCaption).coerceIn(1, 8)
        val effectiveGroupMode = groupModeOverride ?: if (targetWordsPerCaption == 1) {
            CaptionGroupMode.SINGLE_WORD
        } else {
            behavior.groupMode
        }

        if (effectiveGroupMode == CaptionGroupMode.SINGLE_WORD) {
            val cleanedWords = prepared.map { it.cleanedWord }
            val minDisplay = behavior.minWordDisplayMs.coerceAtLeast(1L)
            val minGap = behavior.minGroupGapMs.coerceAtLeast(1L)
            val starts = LongArray(cleanedWords.size)
            for (i in cleanedWords.indices) {
                val shifted = (cleanedWords[i].startMs + syncMs).coerceAtLeast(0L)
                starts[i] = if (i == 0) {
                    shifted
                } else {
                    maxOf(shifted, starts[i - 1] + minDisplay + minGap)
                }
            }
            return cleanedWords.indices.map { i ->
                val w = cleanedWords[i]
                val gStart = starts[i]
                val desiredEnd = maxOf(w.endMs + syncMs + 200L, gStart + 220L)
                val gEnd = if (i < cleanedWords.lastIndex) {
                    minOf(desiredEnd, starts[i + 1] - minGap).coerceAtLeast(gStart + minDisplay)
                } else {
                    desiredEnd
                }
                CaptionGroup(
                    words = listOf(w),
                    startMs = gStart,
                    endMs = gEnd,
                    lines = listOf(CaptionLine(words = listOf(w), text = w.text)),
                    syncMs = syncMs
                )
            }
        }

        val maxLines = behavior.maxLines.coerceIn(1, 2)
        if (effectiveGroupMode == CaptionGroupMode.PHRASE) {
            val maxWords = targetWordsPerCaption.coerceIn(1, 8)
            val maxCharsPerLine = behavior.maxCharsPerLine ?: if (is916) 24 else 34
            val chunks = mutableListOf<MutableList<PreparedGroupWord>>()
            var currentChunk = mutableListOf<PreparedGroupWord>()
            for (i in prepared.indices) {
                val item = prepared[i]
                val prevItem = prepared.getOrNull(i - 1)
                val forcedBreakHere = item.originalIndex in manualBreaks.forcedBreaks
                val forcedJoinHere = item.originalIndex in manualBreaks.forcedJoins
                var shouldBreak = false
                if (currentChunk.isNotEmpty() && prevItem != null) {
                    if (forcedBreakHere) {
                        shouldBreak = true
                    } else if (!forcedJoinHere) {
                        val pauseMs = item.cleanedWord.startMs - prevItem.cleanedWord.endMs
                        val hasPunct = hasSentencePunctuation(prevItem.rawText)
                        val isLongPause = pauseMs > 350L
                        val isMaxWords = currentChunk.size >= maxWords
                        if (hasPunct || isLongPause || isMaxWords) {
                            shouldBreak = true
                        }
                    }
                }
                if (shouldBreak) {
                    chunks.add(currentChunk)
                    currentChunk = mutableListOf()
                }
                currentChunk.add(item)
            }
            if (currentChunk.isNotEmpty()) chunks.add(currentChunk)

            val mergedChunks = mutableListOf<MutableList<PreparedGroupWord>>()
            var cIdx = 0
            while (cIdx < chunks.size) {
                val chunk = chunks[cIdx].toMutableList()
                while (cIdx + 1 < chunks.size) {
                    val duration = chunk.last().cleanedWord.endMs - chunk.first().cleanedWord.startMs
                    val nextChunk = chunks[cIdx + 1]
                    if (duration < 700L && (chunk.size + nextChunk.size <= maxWords)) {
                        chunk.addAll(nextChunk)
                        cIdx++
                    } else {
                        break
                    }
                }
                mergedChunks.add(chunk)
                cIdx++
            }

            return mergedChunks.mapIndexed { gIdx, pWords ->
                val gWords = pWords.map { it.cleanedWord }
                val gStart = (gWords.first().startMs + syncMs).coerceAtLeast(0L)
                val minDesiredEnd = maxOf(gStart + 700L, gWords.last().endMs + syncMs)
                val nextStart = if (gIdx < mergedChunks.lastIndex) {
                    (mergedChunks[gIdx + 1].first().cleanedWord.startMs + syncMs).coerceAtLeast(0L)
                } else null
                val gEnd = nextStart?.coerceAtLeast(gStart) ?: minDesiredEnd
                val lines = formatLines(gWords, maxCharsPerLine, maxLines, behavior.preferBalancedTwoLinesForThreePlusWords)
                CaptionGroup(
                    words = gWords,
                    startMs = gStart,
                    endMs = gEnd,
                    lines = lines,
                    syncMs = syncMs
                )
            }
        }

        // FEW_WORDS mode driven strictly by CaptionBehaviorSettings
        val maxWordsPerGroup = targetWordsPerCaption.coerceIn(2, 6)
        val maxCharsPerLine = behavior.maxCharsPerLine ?: if (is916) 18 else 28
        val maxCharsPerGroup = maxCharsPerLine * maxLines
        val pauseSplitMs = behavior.pauseSplitMs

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
                    val hasLongPause = pauseMs >= pauseSplitMs
                    val currentWordCount = currentChunk.size
                    val totalCharsWithWord = currentChunk.sumOf { it.cleanedWord.text.length + 1 } + item.cleanedWord.text.length
                    val atMaxWords = currentWordCount >= maxWordsPerGroup
                    val atMaxChars = totalCharsWithWord > maxCharsPerGroup

                    if (hasHardPunct || hasLongPause || atMaxWords || atMaxChars) {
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
                    (item.cleanedWord.startMs - prevItem.cleanedWord.endMs) < pauseSplitMs &&
                    item.originalIndex !in manualBreaks.forcedBreaks &&
                    prevItem.originalIndex !in manualBreaks.forcedJoins &&
                    isWeakWord(prevItem.cleanedWord.text)
                ) {
                    currentChunk.removeAt(currentChunk.lastIndex)
                } else {
                    null
                }
                chunks.add(currentChunk)
                currentChunk = if (carryWeakWord != null) mutableListOf(carryWeakWord) else mutableListOf()
            }
            currentChunk.add(item)
        }
        if (currentChunk.isNotEmpty()) chunks.add(currentChunk)

        val nonOrphanChunks = mutableListOf<MutableList<Word>>()
        var chunkIdx = 0
        while (chunkIdx < chunks.size) {
            val chunkWords = chunks[chunkIdx].map { it.cleanedWord }.toMutableList()
            if (!behavior.allowOneWordPhrase && chunkWords.size == 1 && (nonOrphanChunks.isNotEmpty() || chunkIdx < chunks.lastIndex)) {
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

        val minDisplay = behavior.minWordDisplayMs.coerceAtLeast(1L)
        val minGap = behavior.minGroupGapMs.coerceAtLeast(1L)
        val rawStarts = LongArray(mergedDurationChunks.size)
        val rawEnds = LongArray(mergedDurationChunks.size)
        for (gIdx in mergedDurationChunks.indices) {
            val cWords = mergedDurationChunks[gIdx]
            val firstW = cWords.first()
            val lastW = cWords.last()
            val shiftedStart = (firstW.startMs + behavior.groupLeadInMs + syncMs).coerceAtLeast(0L)
            rawStarts[gIdx] = if (gIdx == 0) {
                shiftedStart
            } else {
                maxOf(shiftedStart, rawStarts[gIdx - 1] + minDisplay + minGap)
            }
            val holdMs = behavior.exitHoldMs.coerceAtLeast(0L)
            rawEnds[gIdx] = maxOf(lastW.endMs + holdMs + syncMs, rawStarts[gIdx] + holdMs)
        }

        val timedGroups = ArrayList<CaptionGroup>(mergedDurationChunks.size)
        for (gIdx in mergedDurationChunks.indices) {
            val cWords = mergedDurationChunks[gIdx]
            val shiftedStart = rawStarts[gIdx]
            val shiftedEnd = if (gIdx < mergedDurationChunks.lastIndex) {
                minOf(rawEnds[gIdx], rawStarts[gIdx + 1] - minGap).coerceAtLeast(shiftedStart)
            } else {
                rawEnds[gIdx]
            }
            val lines = formatLines(cWords, maxCharsPerLine, maxLines, behavior.preferBalancedTwoLinesForThreePlusWords)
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
     * Wraps [words] across up to [maxLines] lines without ever leaving a single orphan word
     * alone on a wrapped line when the group has >= 2 words.
     */
    private fun formatLines(
        words: List<Word>,
        maxCharsPerLine: Int,
        maxLines: Int,
        preferBalancedTwoLines: Boolean = false
    ): List<CaptionLine> {
        if (words.isEmpty()) return emptyList()
        if (words.size <= 1 || maxLines == 1) {
            return listOf(CaptionLine(words = words, text = words.joinToString(" ") { it.text }))
        }
        if (preferBalancedTwoLines && words.size >= 3 && maxLines >= 2) {
            var bestSplit = 1
            var bestDiff = Int.MAX_VALUE
            for (splitIdx in 1 until words.size) {
                val l1 = words.subList(0, splitIdx)
                val l2 = words.subList(splitIdx, words.size)
                if (words.size >= 4 && (l1.size == 1 || l2.size == 1)) continue
                val len1 = l1.sumOf { it.text.length + 1 } - 1
                val len2 = l2.sumOf { it.text.length + 1 } - 1
                val diff = kotlin.math.abs(len1 - len2)
                if (diff < bestDiff) {
                    bestDiff = diff
                    bestSplit = splitIdx
                }
            }
            val top = words.subList(0, bestSplit)
            val bot = words.subList(bestSplit, words.size)
            return listOf(
                CaptionLine(words = top, text = top.joinToString(" ") { it.text }),
                CaptionLine(words = bot, text = bot.joinToString(" ") { it.text })
            )
        }
        if (words.size <= 2) {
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

    private fun groupBuildUpFade(
        words: List<Word>,
        template: CaptionTemplate,
        manualBreaks: ManualBreaks,
        syncMs: Long,
        removePunctuation: Boolean
    ): List<CaptionGroup> {
        val prepared = ArrayList<PreparedGroupWord>(words.size)
        for (i in words.indices) {
            val rawWord = words[i]
            val cleanedText = stripPunctuationToken(
                text = rawWord.text,
                removePunctuation = removePunctuation,
                stripQuestionAndExclamation = false
            )
            if (cleanedText.isBlank()) continue
            val updatedWord = if (cleanedText == rawWord.text) rawWord else rawWord.copy(text = cleanedText)
            prepared.add(PreparedGroupWord(cleanedWord = updatedWord, rawText = rawWord.text, originalIndex = i))
        }
        if (prepared.isEmpty()) return emptyList()

        val maxWordsPerLine = 4
        val pauseSplitMs = template.pauseSplitMs.coerceAtLeast(200L)
        val holdMs = (template.exitHoldMs ?: 300L).coerceAtLeast(0L)
        val fadeMs = (template.exitFadeMs ?: 100L).coerceAtLeast(1L)

        val chunks = mutableListOf<List<Word>>()
        var currentChunk = mutableListOf<PreparedGroupWord>()

        for (i in prepared.indices) {
            val item = prepared[i]
            val prevItem = prepared.getOrNull(i - 1)
            val forcedBreakHere = item.originalIndex in manualBreaks.forcedBreaks
            val forcedJoinHere = item.originalIndex in manualBreaks.forcedJoins

            var shouldBreakBefore = false
            if (currentChunk.isNotEmpty() && prevItem != null) {
                if (currentChunk.size >= maxWordsPerLine) {
                    shouldBreakBefore = true
                } else if (forcedBreakHere) {
                    shouldBreakBefore = true
                } else if (!forcedJoinHere) {
                    val pauseMs = item.cleanedWord.startMs - prevItem.cleanedWord.endMs
                    val hasHardPunct = hasSentencePunctuation(prevItem.rawText)
                    val hasSoftPunct = hasSoftPunctuation(prevItem.rawText) && currentChunk.size >= 2
                    if (hasHardPunct || pauseMs >= pauseSplitMs || hasSoftPunct) {
                        shouldBreakBefore = true
                    }
                }
            }

            if (shouldBreakBefore) {
                chunks.add(currentChunk.map { it.cleanedWord })
                currentChunk = mutableListOf()
            }
            currentChunk.add(item)
        }
        if (currentChunk.isNotEmpty()) {
            chunks.add(currentChunk.map { it.cleanedWord })
        }

        val timedGroups = ArrayList<CaptionGroup>(chunks.size)
        var prevEnd = -1L
        for (gIdx in chunks.indices) {
            val cWords = chunks[gIdx]
            val shiftedStart = (cWords.first().startMs + syncMs).coerceAtLeast(0L)
            val gStart = if (gIdx == 0) shiftedStart else maxOf(shiftedStart, prevEnd + 1L)
            val minLastWordStart = maxOf(gStart + cWords.size.toLong() - 1L, cWords.last().startMs + syncMs)
            val contentEnd = maxOf(cWords.last().endMs + syncMs, minLastWordStart + 1L)
            val naturalEnd = contentEnd + holdMs

            val gEnd = if (gIdx < chunks.lastIndex) {
                val nextNaturalStart = (chunks[gIdx + 1].first().startMs + syncMs).coerceAtLeast(0L)
                val nextStartMin = maxOf(nextNaturalStart, minLastWordStart + 2L)
                minOf(naturalEnd, nextStartMin - 1L).coerceAtLeast(minLastWordStart + 1L)
            } else {
                naturalEnd.coerceAtLeast(gStart + 1L)
            }

            val actualFade = minOf(fadeMs, (gEnd - gStart).coerceAtLeast(1L))
            val exitFadeStart = (gEnd - actualFade).coerceAtLeast(gStart)
            val singleLine = listOf(
                CaptionLine(
                    words = cWords,
                    text = cWords.joinToString(" ") { it.text }
                )
            )
            timedGroups.add(
                CaptionGroup(
                    words = cWords,
                    startMs = gStart,
                    endMs = gEnd,
                    lines = singleLine,
                    syncMs = syncMs,
                    hasExitFade = gEnd > exitFadeStart,
                    exitFadeStartMs = exitFadeStart,
                    contentEndMs = contentEnd
                )
            )
            prevEnd = gEnd
        }
        return timedGroups
    }

    private val CLEAN_SUBTITLE_NATURAL_BREAK_BEFORE = setOf(
        "and", "but", "or", "so", "because", "when", "while", "if", "that", "which",
        "to", "for", "of", "with", "in", "on", "at", "from", "then", "until", "before", "after"
    )

    private fun hasCleanSubtitleSentenceEnd(text: String): Boolean {
        val trimmed = text.trimEnd('"', '\'', '”', '’', '»', ')', ']', '}')
        if (trimmed.endsWith("..") || trimmed.endsWith("…")) return false
        return trimmed.endsWith(".") || trimmed.endsWith("?") || trimmed.endsWith("!") ||
            trimmed.endsWith("؟") || trimmed.endsWith("。")
    }

    private fun stripCleanSubtitlePhraseEndPunctuation(text: String): String {
        val trimmed = text.trimEnd()
        if (trimmed.isEmpty()) return text
        var suffixStart = trimmed.length
        while (suffixStart > 0 && trimmed[suffixStart - 1] in charArrayOf('"', '\'', '”', '’', '»', ')', ']', '}')) {
            suffixStart--
        }
        val core = trimmed.substring(0, suffixStart)
        val suffix = trimmed.substring(suffixStart)
        if (core.endsWith("..") || core.endsWith("…")) {
            return trimmed
        }
        if (core.length > 1 && (core.endsWith(".") || core.endsWith(","))) {
            return core.dropLast(1) + suffix
        }
        return trimmed
    }

    private fun formatCleanSubtitleLines(words: List<Word>, maxCharsPerLine: Int = 36): List<CaptionLine> {
        if (words.isEmpty()) return emptyList()
        if (words.size == 1) {
            return listOf(CaptionLine(words = words, text = words[0].text))
        }
        val totalLen = words.sumOf { it.text.length } + (words.size - 1)
        if (totalLen <= maxCharsPerLine) {
            return listOf(CaptionLine(words = words, text = words.joinToString(" ") { it.text }))
        }

        var bestSplit = 1
        var bestKey = Triple(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)
        for (splitIdx in 1 until words.size) {
            val l1 = words.subList(0, splitIdx)
            val l2 = words.subList(splitIdx, words.size)
            val len1 = l1.sumOf { it.text.length } + (l1.size - 1)
            val len2 = l2.sumOf { it.text.length } + (l2.size - 1)
            val overflow = maxOf(0, len1 - maxCharsPerLine) + maxOf(0, len2 - maxCharsPerLine)
            val orphanPenalty = if (words.size >= 3 && (l1.size == 1 || l2.size == 1)) 1 else 0
            val lastTok = l1.last().text
            val nextTokClean = l2.first().text.lowercase().replace(Regex("[^a-z]"), "")
            val naturalBonus = when {
                lastTok.endsWith(",") || lastTok.endsWith(";") || lastTok.endsWith(":") || lastTok.endsWith("—") -> 4
                nextTokClean in CLEAN_SUBTITLE_NATURAL_BREAK_BEFORE -> 2
                else -> 0
            }
            val balanceScore = kotlin.math.abs(len1 - len2) - naturalBonus
            val key = Triple(overflow, orphanPenalty, balanceScore)
            if (key.first < bestKey.first ||
                (key.first == bestKey.first && key.second < bestKey.second) ||
                (key.first == bestKey.first && key.second == bestKey.second && key.third < bestKey.third)
            ) {
                bestKey = key
                bestSplit = splitIdx
            }
        }
        val top = words.subList(0, bestSplit)
        val bot = words.subList(bestSplit, words.size)
        return listOf(
            CaptionLine(words = top, text = top.joinToString(" ") { it.text }),
            CaptionLine(words = bot, text = bot.joinToString(" ") { it.text })
        )
    }

    private fun groupCleanSubtitle(
        words: List<Word>,
        manualBreaks: ManualBreaks,
        syncMs: Long
    ): List<CaptionGroup> {
        val prepared = ArrayList<PreparedGroupWord>(words.size)
        for (i in words.indices) {
            val rawWord = words[i]
            val trimmedText = rawWord.text.trim()
            if (trimmedText.isBlank()) continue
            val keptWord = if (trimmedText == rawWord.text) rawWord else rawWord.copy(text = trimmedText)
            prepared.add(PreparedGroupWord(cleanedWord = keptWord, rawText = rawWord.text, originalIndex = i))
        }
        if (prepared.isEmpty()) return emptyList()

        val pauseBreakMs = 250L
        val maxWordsPerPhrase = 8
        val rawChunks = mutableListOf<List<Word>>()
        var currentChunk = mutableListOf<PreparedGroupWord>()

        for (i in prepared.indices) {
            val item = prepared[i]
            val prevItem = prepared.getOrNull(i - 1)
            val forcedBreakHere = item.originalIndex in manualBreaks.forcedBreaks
            val forcedJoinHere = item.originalIndex in manualBreaks.forcedJoins

            val shouldBreakBefore = if (currentChunk.isNotEmpty() && prevItem != null) {
                when {
                    forcedBreakHere -> true
                    forcedJoinHere -> false
                    (item.cleanedWord.startMs - prevItem.cleanedWord.endMs) > pauseBreakMs -> true
                    hasCleanSubtitleSentenceEnd(prevItem.rawText) -> true
                    currentChunk.size >= maxWordsPerPhrase -> true
                    else -> false
                }
            } else {
                false
            }

            if (shouldBreakBefore) {
                rawChunks.add(currentChunk.map { it.cleanedWord })
                currentChunk = mutableListOf()
            }
            currentChunk.add(item)
        }
        if (currentChunk.isNotEmpty()) {
            rawChunks.add(currentChunk.map { it.cleanedWord })
        }

        val cleanedChunks = rawChunks.map { chunk ->
            val lastIdx = chunk.lastIndex
            chunk.mapIndexed { idx, w ->
                if (idx == lastIdx) {
                    val stripped = stripCleanSubtitlePhraseEndPunctuation(w.text)
                    if (stripped == w.text) w else w.copy(text = stripped)
                } else {
                    w
                }
            }
        }

        val minPhraseDisplayMs = 400L
        val longPauseClearMs = 150L
        val timedGroups = ArrayList<CaptionGroup>(cleanedChunks.size)
        var prevEnd = -1L

        for (gIdx in cleanedChunks.indices) {
            val cWords = cleanedChunks[gIdx]
            val shiftedStart = (cWords.first().startMs + syncMs).coerceAtLeast(0L)
            val gStart = if (gIdx == 0) shiftedStart else maxOf(shiftedStart, prevEnd + 1L)
            val rawContentEnd = maxOf(cWords.last().endMs + syncMs, shiftedStart + 1L)
            val contentEnd = maxOf(cWords.last().endMs + syncMs, gStart + 1L)
            val minDisplayEnd = gStart + minPhraseDisplayMs

            val gEnd = if (gIdx < cleanedChunks.lastIndex) {
                val nextRawStart = (cleanedChunks[gIdx + 1].first().startMs + syncMs).coerceAtLeast(0L)
                val pauseGap = nextRawStart - rawContentEnd
                val nextMinStart = maxOf(nextRawStart, gStart + 2L)
                if (pauseGap < pauseBreakMs) {
                    (nextMinStart - 1L).coerceAtLeast(gStart + 1L)
                } else {
                    val desiredEnd = maxOf(contentEnd + longPauseClearMs, minDisplayEnd)
                    minOf(desiredEnd, nextMinStart - 1L).coerceAtLeast(gStart + 1L)
                }
            } else {
                maxOf(contentEnd + longPauseClearMs, minDisplayEnd)
            }

            timedGroups.add(
                CaptionGroup(
                    words = cWords,
                    startMs = gStart,
                    endMs = gEnd,
                    lines = formatCleanSubtitleLines(cWords, maxCharsPerLine = 36),
                    syncMs = syncMs,
                    hasExitFade = false,
                    exitFadeStartMs = null,
                    contentEndMs = contentEnd
                )
            )
            prevEnd = gEnd
        }
        return timedGroups
    }

    private fun groupTightWord(
        words: List<Word>,
        syncMs: Long,
        removePunctuation: Boolean
    ): List<CaptionGroup> {
        val prepared = ArrayList<Word>(words.size)
        for (rawWord in words) {
            val cleaned = stripPunctuationToken(
                text = rawWord.text,
                removePunctuation = removePunctuation,
                stripQuestionAndExclamation = false
            )
            val finalText = cleaned.ifBlank { rawWord.text.trim() }
            if (finalText.isBlank()) continue
            prepared.add(if (finalText == rawWord.text) rawWord else rawWord.copy(text = finalText))
        }
        if (prepared.isEmpty()) return emptyList()

        val holdPauseThresholdMs = 500L
        val longPauseClearMs = 200L
        val timedGroups = ArrayList<CaptionGroup>(prepared.size)
        var prevEnd = -1L

        for (i in prepared.indices) {
            val w = prepared[i]
            val shiftedStart = (w.startMs + syncMs).coerceAtLeast(0L)
            val gStart = if (i == 0) shiftedStart else maxOf(shiftedStart, prevEnd + 1L)
            val rawWordEnd = maxOf(w.endMs + syncMs, shiftedStart + 1L)
            val contentEnd = maxOf(w.endMs + syncMs, gStart + 1L)

            val gEnd = if (i < prepared.lastIndex) {
                val nextRawStart = (prepared[i + 1].startMs + syncMs).coerceAtLeast(0L)
                val pauseGap = nextRawStart - rawWordEnd
                val nextMinStart = maxOf(nextRawStart, gStart + 2L)
                if (pauseGap <= holdPauseThresholdMs) {
                    (nextMinStart - 1L).coerceAtLeast(gStart + 1L)
                } else {
                    minOf(contentEnd + longPauseClearMs, nextMinStart - 1L).coerceAtLeast(gStart + 1L)
                }
            } else {
                contentEnd + longPauseClearMs
            }

            timedGroups.add(
                CaptionGroup(
                    words = listOf(w),
                    startMs = gStart,
                    endMs = gEnd,
                    lines = listOf(CaptionLine(words = listOf(w), text = w.text)),
                    syncMs = syncMs,
                    hasExitFade = false,
                    exitFadeStartMs = null,
                    contentEndMs = contentEnd
                )
            )
            prevEnd = gEnd
        }
        return timedGroups
    }

    fun findActiveGroup(groups: List<CaptionGroup>, timeMs: Long): CaptionGroup? {
        return groups.lastOrNull { timeMs in it.startMs..it.endMs }
    }
}
