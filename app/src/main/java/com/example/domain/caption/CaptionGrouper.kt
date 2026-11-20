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
        return text.endsWith(".") || text.endsWith("?") || text.endsWith("!")
    }

    fun hasSoftPunctuation(text: String): Boolean {
        return text.endsWith(",") || text.endsWith(";") || text.endsWith(":")
    }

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
        groupModeOverride: CaptionGroupMode? = null
    ): List<CaptionGroup> {
        if (words.isEmpty()) return emptyList()

        val effectiveGroupMode = groupModeOverride ?: template.groupMode
        if (effectiveGroupMode == CaptionGroupMode.SINGLE_WORD || template.maxWords == 1) {
            return groupSingleWord(words, syncMs)
        }

        val maxWordsPerGroup = template.maxWords.coerceIn(2, 7)
        val maxLines = template.maxLines.coerceIn(1, 3)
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
                        // Prefer soft breaks at commas and short pauses if group has >= 2 words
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

        // 2. Fix single-word orphans
        val nonOrphanChunks = mutableListOf<MutableList<Word>>()
        for (chunkIdx in chunks.indices) {
            val chunk = chunks[chunkIdx]
            val isFirst = nonOrphanChunks.isEmpty()
            val isLast = chunkIdx == chunks.lastIndex

            if (chunk.size == 1 && !isLast) {
                val orphanWord = chunk[0]
                val prevWord = if (!isFirst) nonOrphanChunks.last().last() else null
                val nextChunkFirstWord = chunks.getOrNull(chunkIdx + 1)?.firstOrNull()

                val pauseBefore = if (prevWord != null) orphanWord.startMs - prevWord.endMs else 1000L
                val pauseAfter = if (nextChunkFirstWord != null) nextChunkFirstWord.startMs - orphanWord.endMs else 1000L

                // Allowed if surrounded by pauses of >= 500 ms
                if (pauseBefore >= 500L && pauseAfter >= 500L) {
                    nonOrphanChunks.add(chunk)
                } else {
                    // Merge with previous or next chunk
                    if (!isFirst && nonOrphanChunks.last().size < maxWordsPerGroup + 1) {
                        nonOrphanChunks.last().add(orphanWord)
                    } else if (!isLast) {
                        chunks[chunkIdx + 1].add(0, orphanWord)
                    } else {
                        nonOrphanChunks.add(chunk)
                    }
                }
            } else {
                nonOrphanChunks.add(chunk)
            }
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

    /**
     * Strict SINGLE_WORD grouping: each spoken word is its own single-word group starting
     * at its own shifted start time so no word is ever visible before its start time and
     * at most one word is visible at any timestamp.
     */
    private fun groupSingleWord(
        words: List<Word>,
        syncMs: Long
    ): List<CaptionGroup> {
        if (words.isEmpty()) return emptyList()

        val starts = LongArray(words.size)
        for (i in words.indices) {
            val shifted = (words[i].startMs + syncMs).coerceAtLeast(0L)
            starts[i] = if (i == 0) {
                shifted
            } else {
                maxOf(shifted, starts[i - 1] + 1L)
            }
        }

        val timedGroups = mutableListOf<CaptionGroup>()
        for (i in words.indices) {
            val word = words[i]
            val gStart = starts[i]
            val desiredEnd = maxOf(word.endMs + syncMs + 200L, gStart + 250L)
            val gEnd = if (i < words.lastIndex) {
                minOf(desiredEnd, starts[i + 1] - 1L).coerceAtLeast(gStart)
            } else {
                desiredEnd
            }

            timedGroups.add(
                CaptionGroup(
                    words = listOf(word),
                    startMs = gStart,
                    endMs = gEnd,
                    lines = listOf(CaptionLine(words = listOf(word), text = word.text)),
                    syncMs = syncMs
                )
            )
        }

        return timedGroups
    }

    private fun formatLines(words: List<Word>, maxCharsPerLine: Int, maxLines: Int): List<CaptionLine> {
        if (words.isEmpty()) return emptyList()
        if (words.size <= 2 || maxLines == 1) {
            return listOf(CaptionLine(words = words, text = words.joinToString(" ") { it.text }))
        }

        val lines = mutableListOf<CaptionLine>()
        var currentLineWords = mutableListOf<Word>()
        var currentLen = 0

        for (w in words) {
            val wLen = w.text.length + 1
            if (currentLineWords.isNotEmpty() && (currentLen + wLen > maxCharsPerLine) && lines.size < maxLines - 1) {
                lines.add(CaptionLine(currentLineWords.toList(), currentLineWords.joinToString(" ") { it.text }))
                currentLineWords = mutableListOf(w)
                currentLen = w.text.length
            } else {
                currentLineWords.add(w)
                currentLen += wLen
            }
        }
        if (currentLineWords.isNotEmpty()) {
            lines.add(CaptionLine(currentLineWords.toList(), currentLineWords.joinToString(" ") { it.text }))
        }
        return lines
    }

    fun findActiveGroup(groups: List<CaptionGroup>, timeMs: Long): CaptionGroup? {
        return groups.lastOrNull { timeMs in it.startMs..it.endMs }
    }
}
