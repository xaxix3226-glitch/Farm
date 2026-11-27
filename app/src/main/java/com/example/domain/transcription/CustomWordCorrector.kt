package com.example.domain.transcription

import com.example.domain.model.Word
import java.util.Locale
import kotlin.math.abs

/**
 * Matches and corrects transcription words that sound similar to entries in [customWords].
 * Supports single-word terms and two-word split mistakes (e.g., "clip farm" -> "ClipFarm")
 * while preserving leading/trailing punctuation.
 */
object CustomWordCorrector {

    fun parseCustomWords(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(',', '\n', ';')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.US) }
    }

    fun addCustomWord(existingRaw: String, newTerm: String): String {
        val cleanNew = stripBoundaryPunctuation(newTerm.trim())
        if (cleanNew.isBlank()) return existingRaw
        val current = parseCustomWords(existingRaw)
        val filtered = current.filterNot { it.equals(cleanNew, ignoreCase = true) }
        return (filtered + cleanNew).joinToString(", ")
    }

    fun applyToWords(words: List<Word>, customWordsRaw: String): List<Word> {
        val terms = parseCustomWords(customWordsRaw)
        if (terms.isEmpty() || words.isEmpty()) return words

        val singleTerms = terms.filter { !it.contains(' ') }
        val result = ArrayList<Word>(words.size)
        var i = 0
        while (i < words.size) {
            val w1 = words[i]

            // 1. Check 2-word merge match against single-word custom terms (e.g. "clip" + "farm" -> "ClipFarm")
            if (i + 1 < words.size && singleTerms.isNotEmpty()) {
                val w2 = words[i + 1]
                val combinedClean = cleanAlphaNum(w1.text) + cleanAlphaNum(w2.text)
                if (combinedClean.length >= 4 && (w2.startMs - w1.endMs) <= 350L) {
                    val matchedCombined = bestSimilarTerm(combinedClean, singleTerms)
                    if (matchedCombined != null) {
                        val (lead, _, _) = splitPunctuation(w1.text)
                        val (_, _, trail) = splitPunctuation(w2.text)
                        result.add(
                            w1.copy(
                                text = "$lead$matchedCombined$trail",
                                endMs = maxOf(w1.endMs, w2.endMs)
                            )
                        )
                        i += 2
                        continue
                    }
                }
            }

            // 2. Check single-word phonetic / edit-distance match
            val (lead, core, trail) = splitPunctuation(w1.text)
            val coreClean = cleanAlphaNum(core)
            val replacement = if (coreClean.length >= 2 && singleTerms.isNotEmpty()) {
                bestSimilarTerm(coreClean, singleTerms)
            } else {
                null
            }

            if (replacement != null && replacement != core) {
                result.add(w1.copy(text = "$lead$replacement$trail"))
            } else {
                result.add(w1)
            }
            i++
        }
        return result
    }

    fun arePhoneticOrSpellingSimilar(spokenClean: String, termClean: String): Boolean {
        if (spokenClean.isBlank() || termClean.isBlank()) return false
        val a = spokenClean.lowercase(Locale.US)
        val b = termClean.lowercase(Locale.US)
        if (a == b) return true
        if (a.length < 3 || b.length < 3) return false

        val dist = levenshtein(a, b)
        val maxLen = maxOf(a.length, b.length)
        val maxAllowedDist = when {
            maxLen <= 4 -> 1
            maxLen <= 7 -> 2
            else -> 3
        }
        if (dist <= maxAllowedDist && (1f - dist.toFloat() / maxLen.toFloat()) >= 0.55f) {
            return true
        }

        // Phonetic Soundex / consonant skeleton similarity
        val soundexA = soundex(a)
        val soundexB = soundex(b)
        if (soundexA == soundexB && abs(a.length - b.length) <= 2 && dist <= maxAllowedDist + 1) {
            return true
        }

        val skelA = phoneticSkeleton(a)
        val skelB = phoneticSkeleton(b)
        if (skelA.isNotEmpty() && skelA == skelB && dist <= maxAllowedDist + 1) {
            return true
        }

        return false
    }

    private fun bestSimilarTerm(spokenClean: String, singleTerms: List<String>): String? {
        // Exact case-insensitive match takes immediate priority (fixes capitalization like "iphone" -> "iPhone")
        for (term in singleTerms) {
            if (cleanAlphaNum(term).equals(spokenClean, ignoreCase = true)) {
                return term
            }
        }
        var bestTerm: String? = null
        var bestScore = Int.MAX_VALUE
        for (term in singleTerms) {
            val termClean = cleanAlphaNum(term)
            if (arePhoneticOrSpellingSimilar(spokenClean, termClean)) {
                val dist = levenshtein(spokenClean.lowercase(Locale.US), termClean.lowercase(Locale.US))
                if (dist < bestScore) {
                    bestScore = dist
                    bestTerm = term
                }
            }
        }
        return bestTerm
    }

    private fun splitPunctuation(text: String): Triple<String, String, String> {
        var start = 0
        var end = text.length
        while (start < end && !text[start].isLetterOrDigit()) start++
        while (end > start && !text[end - 1].isLetterOrDigit()) end--
        return Triple(
            text.substring(0, start),
            text.substring(start, end),
            text.substring(end)
        )
    }

    private fun stripBoundaryPunctuation(text: String): String {
        val (_, core, _) = splitPunctuation(text)
        return core.ifBlank { text }
    }

    private fun cleanAlphaNum(s: String): String {
        return s.filter { it.isLetterOrDigit() }
    }

    private fun soundex(input: String): String {
        val letters = input.uppercase(Locale.US).filter { it in 'A'..'Z' }
        if (letters.isEmpty()) return ""
        fun code(c: Char): Char = when (c) {
            'B', 'F', 'P', 'V' -> '1'
            'C', 'G', 'J', 'K', 'Q', 'S', 'X', 'Z' -> '2'
            'D', 'T' -> '3'
            'L' -> '4'
            'M', 'N' -> '5'
            'R' -> '6'
            else -> '0'
        }
        val sb = StringBuilder()
        sb.append(letters[0])
        var prevCode = code(letters[0])
        for (i in 1 until letters.length) {
            val c = code(letters[i])
            if (c != '0' && c != prevCode) {
                sb.append(c)
                if (sb.length == 4) break
            }
            if (letters[i] !in setOf('H', 'W')) {
                prevCode = c
            }
        }
        while (sb.length < 4) sb.append('0')
        return sb.toString()
    }

    private fun phoneticSkeleton(s: String): String {
        val lower = s.lowercase(Locale.US)
            .replace("ph", "f")
            .replace("ck", "k")
            .replace("kn", "n")
            .replace("wr", "r")
            .replace("qu", "kw")
            .replace('c', 'k')
            .replace('z', 's')
        if (lower.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append(lower[0])
        for (i in 1 until lower.length) {
            val ch = lower[i]
            if (ch !in "aeiouyh" && ch != sb.lastOrNull()) {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
            }
            curr.copyInto(prev)
        }
        return prev[b.length]
    }
}
