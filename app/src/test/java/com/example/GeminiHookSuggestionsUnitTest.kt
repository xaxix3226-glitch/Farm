package com.example

import com.example.domain.caption.GeminiClipAnalyzer
import com.example.domain.caption.MalformedGeminiJsonException
import com.example.domain.model.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiHookSuggestionsUnitTest {

    private fun sampleWords(): List<Word> = listOf(
        Word("Five", 100L, 400L),
        Word("founders", 450L, 800L),
        Word("lost", 850L, 1100L),
        Word("everything", 1150L, 1600L),
        Word("before", 1650L, 2000L),
        Word("rebuilding", 2050L, 2500L),
        Word("their", 2550L, 2900L),
        Word("company", 3000L, 3500L)
    )

    @Test
    fun buildAnalysisPromptText_containsExactNewHookInstruction() {
        val expectedInstruction =
            "You write hooks for short-form clips (TikTok, Shorts, Reels). A hook is the on-screen text in the first 3 seconds that stops the scroll. Using only the transcript below, write 5 hooks, each a different style: 1) bold claim, 2) contrarian take, 3) curiosity gap that teases the payoff without revealing it, 4) high stakes or consequence, 5) direct question. Rules: maximum 8 words each; plain spoken words, no hashtags or emojis; must be true to what is said in the clip and never promise something the clip does not deliver; punchy and a bit provocative, never generic (phrases like 'You won't believe this' are banned). Return JSON only: a list of 5 objects with the fields style and text."

        val analyzer = GeminiClipAnalyzer()
        val prompt = analyzer.buildAnalysisPromptText(sampleWords(), "en", "focus on the comeback")

        assertTrue(prompt.startsWith(expectedInstruction))
        assertTrue(prompt.contains("User instruction for the hooks: focus on the comeback. Follow it for all hooks."))
        assertTrue(prompt.contains("[0] 100ms-400ms: Five"))
    }

    @Test
    fun parseAndValidateAnalysisJson_parsesFiveStyleTextObjectsWithExtraProseAndCodeFences() {
        val rawWithProseAndFences = """
            Sure! Here are 5 hooks for your clip [see notes below]:

            ```json
            [
              {"style": "bold claim", "text": "Five founders lost everything overnight"},
              {"style": "contrarian take", "text": "Failing first saved their company"},
              {"style": "curiosity gap", "text": "What they did after losing it all"},
              {"style": "high stakes or consequence", "text": "One mistake wiped out five founders"},
              {"style": "direct question", "text": "Would you rebuild after losing everything?"}
            ]
            ```

            Let me know if you want {other} styles!
        """.trimIndent()

        val parsed = GeminiClipAnalyzer.parseAndValidateAnalysisJson(
            rawText = rawWithProseAndFences,
            visibleWords = sampleWords(),
            languageHint = "en"
        )

        assertEquals(
            listOf(
                "Five founders lost everything overnight",
                "Failing first saved their company",
                "What they did after losing it all",
                "One mistake wiped out five founders",
                "Would you rebuild after losing everything?"
            ),
            parsed.hooks
        )
    }

    @Test
    fun parseAndValidateAnalysisJson_parsesUnfencedJsonArrayWithSurroundingCommentaryAndStrayBrackets() {
        val rawUnfenced = """
            Note [1]: kept under 8 words.
            [
              {"style": "bold claim", "text": "Five founders lost it all"},
              {"style": "contrarian take", "text": "Losing everything made them stronger"},
              {"style": "curiosity gap", "text": "The comeback nobody saw coming"},
              {"style": "high stakes or consequence", "text": "Zero cash left to rebuild"},
              {"style": "direct question", "text": "Could five founders recover from zero?"}
            ]
            End of response [done].
        """.trimIndent()

        val parsed = GeminiClipAnalyzer.parseAndValidateAnalysisJson(
            rawText = rawUnfenced,
            visibleWords = sampleWords(),
            languageHint = "en"
        )

        assertEquals(5, parsed.hooks.size)
        assertEquals("Five founders lost it all", parsed.hooks[0])
        assertEquals("Could five founders recover from zero?", parsed.hooks[4])
    }

    @Test
    fun parseAndValidateAnalysisJson_parsesObjectWrappedStyleTextHooks() {
        val rawObject = """
            Here is the JSON:
            {
              "hooks": [
                {"style": "bold claim", "text": "Five founders started over completely"},
                {"style": "contrarian take", "text": "Success started after losing everything"},
                {"style": "curiosity gap", "text": "How five founders rebuilt from nothing"}
              ],
              "highlightWords": [{"wordIndex": 2}],
              "emojis": [{"wordIndex": 5, "emoji": "🔥"}]
            }
        """.trimIndent()

        val parsed = GeminiClipAnalyzer.parseAndValidateAnalysisJson(
            rawText = rawObject,
            visibleWords = sampleWords(),
            languageHint = "en"
        )

        assertEquals(3, parsed.hooks.size)
        assertEquals(setOf(2), parsed.highlightWordIndices)
        assertEquals(listOf(5), parsed.emojis.map { it.wordIndex })
    }

    @Test(expected = MalformedGeminiJsonException::class)
    fun parseAndValidateAnalysisJson_throwsOnCompletelyNonJsonText() {
        GeminiClipAnalyzer.parseAndValidateAnalysisJson(
            rawText = "Not valid json at all",
            visibleWords = sampleWords(),
            languageHint = "en"
        )
    }
}
