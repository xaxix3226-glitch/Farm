package com.example.domain.transcription

import com.example.domain.model.Word

object WordCleaner {

    private val specialTokensRegex = Regex("""\[.*?\]|\(.*?\)|\<\|.*?\|\>""")
    private val standalonePunctuationRegex = Regex("""^[.,!?:;]$""")

    /**
     * Cleans raw transcription token words:
     * - Strips special tokens e.g. [BLANK_AUDIO], [MUSIC], (laughter), <|...|>
     * - Attaches standalone punctuation (.,!?:;) to the preceding word
     * - Attaches contraction fragments starting with ' or ’ (e.g. 's, 'm) to the preceding word
     * - Enforces strictly monotonic, non-overlapping timings relative to clip start
     */
    fun cleanWords(rawWords: List<Word>): List<Word> {
        if (rawWords.isEmpty()) return emptyList()

        val filtered = mutableListOf<Word>()

        for (w in rawWords) {
            val text = w.text.trim()
            if (text.isBlank()) continue
            if (specialTokensRegex.matches(text)) continue

            // Remove any internal brackets or tags
            val cleanedText = text.replace(specialTokensRegex, "").trim()
            if (cleanedText.isBlank()) continue

            // If it's pure punctuation e.g. ".", attach it to the preceding word
            if (standalonePunctuationRegex.matches(cleanedText) && filtered.isNotEmpty()) {
                val lastIndex = filtered.lastIndex
                val prev = filtered[lastIndex]
                filtered[lastIndex] = prev.copy(
                    text = prev.text + cleanedText,
                    endMs = maxOf(prev.endMs, w.endMs)
                )
                continue
            }

            // Only allowed merge is a fragment starting with ' or ’ (e.g., 's, 'm)
            if ((cleanedText.startsWith("'") || cleanedText.startsWith("’")) && filtered.isNotEmpty()) {
                val lastIndex = filtered.lastIndex
                val prev = filtered[lastIndex]
                filtered[lastIndex] = prev.copy(
                    text = prev.text + cleanedText,
                    endMs = maxOf(prev.endMs, w.endMs)
                )
            } else {
                filtered.add(w.copy(text = cleanedText))
            }
        }

        if (filtered.isEmpty()) return emptyList()

        // Monotonic and non-overlapping timing adjustments
        val monotonic = mutableListOf<Word>()
        var lastEndMs = 0L

        for (w in filtered) {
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
}
