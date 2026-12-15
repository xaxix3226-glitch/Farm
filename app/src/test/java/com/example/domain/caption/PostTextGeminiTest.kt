package com.example.domain.caption

import com.example.domain.model.Clip
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.GeminiClipAnalysis
import com.example.domain.model.Word
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PostTextGeminiTest {

    @Test
    fun parseAndValidatePostTextJson_stripsCodeFencesAndSurroundingProse() {
        val raw = """
            Here is your post copy!
            ```json
            {
              "title": "Why most morning routines quietly backfire",
              "description": "Most checklists waste your first hour on low-impact habits. Start with one high-leverage task before checking messages.",
              "hashtags": ["productivity", "#MorningRoutine", "focus", "shorts", "workhabits", "deepwork"]
            }
            ```
            Hope that helps!
        """.trimIndent()

        val parsed = GeminiClipAnalyzer.parseAndValidatePostTextJson(raw)

        assertEquals("Why most morning routines quietly backfire", parsed.title)
        assertTrue(parsed.title.length <= GeminiClipAnalyzer.MAX_POST_TITLE_CHARS)
        assertTrue(parsed.description.startsWith("Most checklists waste"))
        assertEquals(
            listOf("#productivity", "#MorningRoutine", "#focus", "#shorts", "#workhabits", "#deepwork"),
            parsed.hashtags
        )
    }

    @Test
    fun parseAndValidatePostTextJson_clampsLongTitleAndDeduplicatesHashtags() {
        val raw = """
            {
              "title": "This is a deliberately very long title exceeding seventy characters so it gets safely trimmed cleanly",
              "description": "One clear point from the clip.",
              "hashtags": ["#AI", "ai", "Creator Tips", "reels", "shorts"]
            }
        """.trimIndent()

        val parsed = GeminiClipAnalyzer.parseAndValidatePostTextJson(raw)

        assertTrue(parsed.title.length <= GeminiClipAnalyzer.MAX_POST_TITLE_CHARS)
        assertEquals(listOf("#AI", "#CreatorTips", "#reels", "#shorts"), parsed.hashtags)
    }

    @Test(expected = MalformedGeminiJsonException::class)
    fun parseAndValidatePostTextJson_throwsAndRedactsKeyWhenInvalidJson() {
        try {
            GeminiClipAnalyzer.parseAndValidatePostTextJson(
                "Not json at all AIzaSyFakeSecret123",
                "AIzaSyFakeSecret123"
            )
        } catch (e: MalformedGeminiJsonException) {
            assertTrue(!e.message.orEmpty().contains("AIzaSyFakeSecret123"))
            throw e
        }
    }

    @Test
    fun buildPostTextPromptText_usesExactRequiredInstruction() {
        val analyzer = GeminiClipAnalyzer()
        val prompt = analyzer.buildPostTextPromptText(
            listOf(Word("Focus", 0L, 400L), Word("matters", 450L, 900L))
        )
        assertTrue(prompt.contains(GeminiClipAnalyzer.POST_TEXT_INSTRUCTION))
        assertTrue(prompt.contains("Focus matters"))
    }

    @Test
    fun geminiAnalysisMerger_preservesPostTextFieldsWhenHooksMerge() {
        val existing = GeminiClipAnalysis(
            status = GeminiAnalysisStatus.READY,
            postTitle = "Saved post title",
            postDescription = "Saved post description.",
            postHashtags = listOf("#tag1", "#tag2", "#tag3", "#tag4", "#tag5"),
            postTextStatus = GeminiAnalysisStatus.READY
        )
        val clip = Clip(
            id = "c1",
            title = "Clip 1",
            startMs = 0L,
            endMs = 5_000L,
            words = listOf(Word("Focus", 0L, 400L)),
            geminiAnalysis = existing
        )

        val merged = GeminiAnalysisMerger.mergeSuccess(
            targetClip = clip,
            expectedTranscriptHash = "hash1",
            result = GeminiClipAnalysisResult(
                hooks = listOf("Stop wasting your first hour"),
                highlightWordIndices = setOf(0),
                emojis = emptyList()
            )
        )

        assertEquals("Saved post title", merged.geminiAnalysis.postTitle)
        assertEquals("Saved post description.", merged.geminiAnalysis.postDescription)
        assertEquals(5, merged.geminiAnalysis.postHashtags.size)
        assertEquals(GeminiAnalysisStatus.READY, merged.geminiAnalysis.postTextStatus)
    }

    @Test
    fun geminiClipAnalysis_deserializesLegacyJsonWithoutPostTextFields() {
        val legacyJson = """{"status":"READY","hooks":["Hook A"]}"""
        val decoded = Json { ignoreUnknownKeys = true }.decodeFromString<GeminiClipAnalysis>(legacyJson)
        assertEquals(null, decoded.postTitle)
        assertEquals(emptyList<String>(), decoded.postHashtags)
        assertEquals(GeminiAnalysisStatus.IDLE, decoded.postTextStatus)
    }
}
