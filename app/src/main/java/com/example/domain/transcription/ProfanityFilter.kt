package com.example.domain.transcription

import com.example.domain.model.Word
import java.util.Locale

/**
 * Profanity masking and per-word manual censor resolution shared by UI, Renderer, and SRT export.
 */
object ProfanityFilter {

    private val profaneRoots = setOf(
        "fuck", "fucking", "fucked", "fucker", "fuckers", "fucks", "motherfucker", "motherfucking",
        "shit", "shitty", "shitting", "bullshit", "horseshit", "dipshit", "shithead",
        "bitch", "bitches", "bitching", "sonofabitch",
        "ass", "asshole", "assholes", "dumbass", "jackass", "badass",
        "bastard", "bastards",
        "cunt", "cunts",
        "dick", "dicks", "dickhead",
        "cock", "cocks", "cocksucker",
        "pussy", "pussies",
        "whore", "whores", "slut", "sluts",
        "damn", "goddamn", "goddammit",
        "crap", "crappy",
        "piss", "pissed", "pissing",
        "prick", "pricks",
        "twat", "twats",
        "wanker", "wankers",
        "bollocks",
        "nigga", "nigger", "niggers",
        "faggot", "faggots", "fag", "fags",
        "retard", "retarded", "retards"
    )

    private val leadingPunctRegex = Regex("""^([^\p{L}\p{N}]*)(.*)$""")
    private val trailingPunctRegex = Regex("""^(.*?)([^\p{L}\p{N}]*)$""")

    private fun extractCore(text: String): Triple<String, String, String> {
        val mLead = leadingPunctRegex.matchEntire(text)
        val lead = mLead?.groupValues?.get(1).orEmpty()
        val afterLead = mLead?.groupValues?.get(2).orEmpty()
        val mTrail = trailingPunctRegex.matchEntire(afterLead)
        val core = mTrail?.groupValues?.get(1).orEmpty()
        val trail = mTrail?.groupValues?.get(2).orEmpty()
        return Triple(lead, core, trail)
    }

    fun isProfane(text: String): Boolean {
        val (_, core, _) = extractCore(text.trim())
        if (core.isBlank()) return false
        val normalized = core.lowercase(Locale.US).replace(Regex("[^a-z]"), "")
        return normalized in profaneRoots
    }

    /**
     * Masks core letters with asterisks after the first character (e.g. "fuck!" -> "f***!").
     */
    fun maskWord(text: String): String {
        val (lead, core, trail) = extractCore(text)
        if (core.isEmpty()) return text
        val maskedCore = if (core.length == 1) {
            "*"
        } else {
            core.first().toString() + "*".repeat(core.length - 1)
        }
        return "$lead$maskedCore$trail"
    }

    /**
     * Effective censored state for [word]:
     * - [Word.censorOverride] == true -> always masked
     * - [Word.censorOverride] == false -> never masked
     * - null -> masked when [censorProfanityEnabled] && [isProfane(word.text)]
     */
    fun isWordCensored(word: Word, censorProfanityEnabled: Boolean): Boolean {
        return when (word.censorOverride) {
            true -> true
            false -> false
            null -> censorProfanityEnabled && isProfane(word.text)
        }
    }

    fun resolveDisplayText(word: Word, censorProfanityEnabled: Boolean): String {
        return if (isWordCensored(word, censorProfanityEnabled)) {
            maskWord(word.text)
        } else {
            word.text
        }
    }
}
