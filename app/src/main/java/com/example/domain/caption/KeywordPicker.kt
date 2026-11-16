package com.example.domain.caption

import com.example.domain.model.Word

interface KeywordPicker {
    /**
     * Given groups and word list, returns a set of global word indices that are key words.
     */
    fun pick(groups: List<CaptionGroup>, words: List<Word>): Set<Int>
}

object RuleBasedKeywordPicker : KeywordPicker {

    val STOPWORDS: Set<String> = setOf(
        "a", "about", "above", "after", "again", "against", "all", "also", "am", "an", "and", "any", "are", "aren't",
        "as", "at", "be", "because", "been", "before", "being", "below", "between", "both", "but", "by", "can",
        "cannot", "could", "couldn't", "did", "didn't", "do", "does", "doesn't", "doing", "don't", "down", "during",
        "each", "few", "for", "from", "further", "had", "hadn't", "has", "hasn't", "have", "haven't", "having",
        "he", "he'd", "he'll", "he's", "her", "here", "here's", "hers", "herself", "him", "himself", "his", "how",
        "how's", "i", "i'd", "i'll", "i'm", "i've", "if", "in", "into", "is", "isn't", "it", "it's", "its", "itself",
        "let's", "me", "more", "most", "mustn't", "my", "myself", "no", "nor", "not", "of", "off", "on", "once",
        "only", "or", "other", "ought", "our", "ours", "ourselves", "out", "over", "own", "same", "shan't", "she",
        "she'd", "she'll", "she's", "should", "shouldn't", "so", "some", "such", "than", "that", "that's", "the",
        "their", "theirs", "them", "themselves", "then", "there", "there's", "these", "they", "they'd", "they'll",
        "they're", "they've", "this", "those", "through", "to", "too", "under", "until", "up", "very", "was",
        "wasn't", "we", "we'd", "we'll", "we're", "we've", "were", "weren't", "what", "what's", "when", "when's",
        "where", "where's", "which", "while", "who", "who's", "whom", "why", "why's", "with", "won't", "would",
        "wouldn't", "you", "you'd", "you'll", "you're", "you've", "your", "yours", "yourself", "yourselves"
    )

    val EMPHASIS_WORDS: Set<String> = setOf(
        "never", "always", "secret", "free", "nobody", "everything", "crazy",
        "best", "worst", "truth", "money", "power"
    )

    fun isNumberOrMetric(clean: String, raw: String): Boolean {
        if (clean.any { it.isDigit() }) return true
        if (raw.contains("%") || raw.contains("$") || raw.contains("€") || raw.contains("£")) return true
        if (clean.endsWith("percent") || clean.endsWith("dollars") || clean.endsWith("bucks")) return true
        return false
    }

    override fun pick(groups: List<CaptionGroup>, words: List<Word>): Set<Int> {
        if (groups.isEmpty() || words.isEmpty()) return emptySet()

        val resultIndices = mutableSetOf<Int>()

        for (group in groups) {
            val groupWords = group.words
            if (groupWords.isEmpty()) continue

            val maxKeywords = if (groupWords.size <= 4) 1 else 2

            // Candidate scoring for each word in this group
            data class Candidate(
                val localIndex: Int,
                val globalIndex: Int,
                val word: Word,
                val score: Float,
                val isMustPick: Boolean
            )

            val candidates = mutableListOf<Candidate>()

            for (localIdx in groupWords.indices) {
                val w = groupWords[localIdx]
                val globalIdx = words.indexOf(w)
                if (globalIdx < 0) continue

                // Check manual override first
                if (w.style?.isKey == false) {
                    continue // Explicitly turned off by user
                }
                if (w.style?.isKey == true) {
                    // Explicitly turned on by user
                    candidates.add(Candidate(localIdx, globalIdx, w, 1000f, true))
                    continue
                }

                val clean = w.text.lowercase().replace(Regex("[^a-z0-9]"), "")
                val isNum = isNumberOrMetric(clean, w.text)

                if (isNum) {
                    candidates.add(Candidate(localIdx, globalIdx, w, 500f, true))
                    continue
                }

                // Skip stopwords and words under 4 letters
                if (clean.length < 4 || clean in STOPWORDS) {
                    continue
                }

                var score = 10f + (clean.length * 3f)

                // Emphasis list boost
                if (clean in EMPHASIS_WORDS) {
                    score += 150f
                }

                // Words after "not" or "never"
                val prevLocal = groupWords.getOrNull(localIdx - 1)
                val prevClean = prevLocal?.text?.lowercase()?.replace(Regex("[^a-z]"), "")
                if (prevClean == "not" || prevClean == "never") {
                    score += 90f
                }

                candidates.add(Candidate(localIdx, globalIdx, w, score, false))
            }

            // Sort candidates by score descending (most informative first)
            val sorted = candidates.sortedByDescending { it.score }

            val pickedInGroup = mutableListOf<Candidate>()
            for (c in sorted) {
                if (pickedInGroup.size >= maxKeywords) break

                // Rule: never two adjacent words
                val hasAdjacent = pickedInGroup.any { Math.abs(it.localIndex - c.localIndex) <= 1 }
                if (!hasAdjacent || c.isMustPick) {
                    pickedInGroup.add(c)
                }
            }

            pickedInGroup.forEach { resultIndices.add(it.globalIndex) }
        }

        return resultIndices
    }
}
