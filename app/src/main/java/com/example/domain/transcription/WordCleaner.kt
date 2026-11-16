package com.example.domain.transcription

import com.example.domain.model.Word

object WordCleaner {

    private val specialTokensRegex = Regex("""\[.*?\]|\(.*?\)|\<\|.*?\|\>""")
    private val standalonePunctuationRegex = Regex("""^[.,!?:;]$""")

    /**
     * Cleans whisper raw token words:
     * - Strips special tokens e.g. [BLANK_AUDIO], [MUSIC], (laughter), <|...|>
     * - Merges sub-word fragments into whole words
     * - Fixes spacing around punctuation (keeps punctuation attached to preceding word)
     * - Enforces strictly monotonic, non-overlapping timings relative to clip start
     */
    fun cleanWords(rawWords: List<Word>): List<Word> {
        if (rawWords.isEmpty()) return emptyList()

        val filtered = mutableListOf<Word>()

        for (w in rawWords) {
            val rawText = w.text
            val text = rawText.trim()
            if (text.isBlank()) continue
            if (specialTokensRegex.matches(text)) continue

            // If it's pure punctuation e.g. ".", attach it to the preceding word
            if (standalonePunctuationRegex.matches(text) && filtered.isNotEmpty()) {
                val lastIndex = filtered.lastIndex
                val prev = filtered[lastIndex]
                filtered[lastIndex] = prev.copy(
                    text = prev.text + text,
                    endMs = maxOf(prev.endMs, w.endMs)
                )
                continue
            }

            // Remove any internal brackets or tags
            val cleanedText = text.replace(specialTokensRegex, "").trim()
            if (cleanedText.isNotEmpty()) {
                // Preserve leading space information if present in raw token
                val hasLeadingSpace = rawText.startsWith(" ") || rawText.startsWith("\t") || rawText.startsWith("\n")
                filtered.add(w.copy(text = if (hasLeadingSpace) " $cleanedText" else cleanedText))
            }
        }

        if (filtered.isEmpty()) return emptyList()

        // Merge sub-word fragments:
        // In BPE tokenization, tokens without leading whitespace that immediately follow a token are sub-words
        val merged = mutableListOf<Word>()
        for (w in filtered) {
            val isSubwordPiece = !w.text.startsWith(" ") && merged.isNotEmpty()
            if (isSubwordPiece && !isLikelyNewWord(w.text, merged.last().text.trim())) {
                val prev = merged.last()
                val gap = w.startMs - prev.endMs
                // Only merge if gap is within 0..60ms or overlapping without whitespace
                if (gap in -100L..60L && w.text.length <= 4) {
                    val lastIdx = merged.lastIndex
                    merged[lastIdx] = prev.copy(
                        text = prev.text.trimEnd() + w.text.trim(),
                        endMs = maxOf(prev.endMs, w.endMs)
                    )
                    continue
                }
            }
            merged.add(w.copy(text = w.text.trim()))
        }

        // Monotonic and non-overlapping timing adjustments
        val monotonic = mutableListOf<Word>()
        var lastEndMs = 0L

        for (w in merged) {
            val safeStart = maxOf(w.startMs, lastEndMs)
            val minDuration = 60L
            val safeEnd = maxOf(safeStart + minDuration, w.endMs)

            monotonic.add(
                w.copy(
                    text = w.text.trim(),
                    startMs = safeStart,
                    endMs = safeEnd
                )
            )
            lastEndMs = safeEnd
        }

        return monotonic
    }

    private fun isLikelyNewWord(current: String, prev: String): Boolean {
        if (prev.endsWith(".") || prev.endsWith("!") || prev.endsWith("?") || prev.endsWith(",")) {
            return true
        }
        return false
    }
}
