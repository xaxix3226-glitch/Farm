package com.example.domain.caption

import com.example.domain.model.Word

/**
 * Pure rule-based hook title generator from clip transcript.
 * Selects the first strong sentence (at most 8 words), never uses AI/LLM.
 */
object HookTitleSuggester {

    private val STRONG_WORDS = setOf(
        "never", "always", "secret", "free", "nobody", "everything", "crazy",
        "best", "worst", "truth", "money", "power", "mistake", "stop", "why", "how"
    )

    fun suggest(words: List<Word>): String {
        val inClipWords = words.filter { !it.outsideClip }
        if (inClipWords.isEmpty()) return ""

        // Partition into sentences by punctuation or >= 600ms pause
        val sentences = mutableListOf<List<Word>>()
        var current = mutableListOf<Word>()
        for (i in inClipWords.indices) {
            val w = inClipWords[i]
            current.add(w)
            val next = inClipWords.getOrNull(i + 1)
            val endsSentence = w.text.endsWith(".") || w.text.endsWith("!") || w.text.endsWith("?")
            val longPause = next != null && (next.startMs - w.endMs) >= 600L
            if (endsSentence || longPause || next == null) {
                if (current.isNotEmpty()) {
                    sentences.add(current.toList())
                    current = mutableListOf()
                }
            }
        }

        // Pick first sentence that contains at least 3 words and either a digit/strong word/question/exclamation
        val strongSentence = sentences.firstOrNull { sentence ->
            sentence.size >= 2 && sentence.any { word ->
                val clean = word.text.lowercase().replace(Regex("[^a-z0-9]"), "")
                clean in STRONG_WORDS || word.text.any { it.isDigit() } || word.text.endsWith("?") || word.text.endsWith("!")
            }
        } ?: sentences.firstOrNull { it.size >= 3 }
            ?: sentences.firstOrNull()
            ?: return ""

        val limited = strongSentence.take(8)
        val joined = limited.joinToString(" ") { it.text.trim() }
            .trimEnd('.', ',', ';', ':')
        return joined
    }
}
