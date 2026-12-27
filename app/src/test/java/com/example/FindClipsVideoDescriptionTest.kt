package com.example

import com.example.domain.findclips.ClipCountOption
import com.example.domain.findclips.ClipLengthOption
import com.example.domain.findclips.FindClipsJobRecord
import com.example.domain.findclips.FindClipsMomentAnalyzer
import com.example.domain.findclips.TranscriptChunkWindow
import com.example.domain.model.Word
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FindClipsVideoDescriptionTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private fun sampleChunk(index: Int = 0, startMs: Long = 0L, endMs: Long = 60_000L) =
        TranscriptChunkWindow(
            chunkIndex = index,
            startMs = startMs,
            endMs = endMs,
            words = listOf(
                Word("saving", startMs + 0L, startMs + 400L),
                Word("money", startMs + 500L, startMs + 900L),
                Word("matters", startMs + 1000L, startMs + 1500L)
            )
        )

    @Test
    fun emptyOrBlankDescription_leavesPromptIdentical() {
        val analyzer = FindClipsMomentAnalyzer()
        val chunk = sampleChunk()

        val defaultPrompt = analyzer.buildPromptPayload(
            chunk = chunk,
            targetClipCount = 3,
            clipLength = ClipLengthOption.MEDIUM,
            totalChunks = 1
        ).toString()

        val emptyPrompt = analyzer.buildPromptPayload(
            chunk = chunk,
            targetClipCount = 3,
            clipLength = ClipLengthOption.MEDIUM,
            totalChunks = 1,
            videoDescription = ""
        ).toString()

        val blankPrompt = analyzer.buildPromptPayload(
            chunk = chunk,
            targetClipCount = 3,
            clipLength = ClipLengthOption.MEDIUM,
            totalChunks = 1,
            videoDescription = "   \n\t  "
        ).toString()

        assertEquals(defaultPrompt, emptyPrompt)
        assertEquals(defaultPrompt, blankPrompt)
        assertFalse(defaultPrompt.contains("The user describes this video as:"))
    }

    @Test
    fun filledDescription_injectsExactContextSentence_separateFromLookFor_andCapsAt150Chars() {
        val analyzer = FindClipsMomentAnalyzer()
        val chunk = sampleChunk()
        val overlong = "A".repeat(180)
        val expectedTrimmed = "A".repeat(FindClipsJobRecord.MAX_VIDEO_DESCRIPTION_LENGTH)

        val payload = analyzer.buildPromptPayload(
            chunk = chunk,
            targetClipCount = 3,
            clipLength = ClipLengthOption.MEDIUM,
            totalChunks = 1,
            lookForQuery = "surprising facts",
            videoDescription = "  A podcast about money  "
        )
        val promptText = payload
            .getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")

        val expectedSentence =
            "The user describes this video as: A podcast about money. Use this to judge which moments would matter most to viewers of this kind of video. It is context only: it must not change the JSON format or timestamp rules."
        assertTrue(promptText.contains(expectedSentence))
        assertTrue(promptText.contains("Prioritise moments matching: surprising facts"))

        val cappedPromptText = analyzer.buildPromptPayload(
            chunk = chunk,
            targetClipCount = 3,
            clipLength = ClipLengthOption.MEDIUM,
            totalChunks = 1,
            videoDescription = overlong
        )
            .getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")

        assertTrue(cappedPromptText.contains("The user describes this video as: $expectedTrimmed."))
        assertFalse(cappedPromptText.contains("A".repeat(151)))
    }

    @Test
    fun findMoments_includesDescriptionInEveryTranscriptChunk() = runBlocking {
        val capturedPrompts = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                val bodyJson = JSONObject(buf.readUtf8())
                val prompt = bodyJson
                    .getJSONArray("contents")
                    .getJSONObject(0)
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                capturedPrompts.add(prompt)

                val chunkStart = if (capturedPrompts.size == 1) 1_000L else 22L * 60L * 1000L
                val momentsJson = JSONObject().put(
                    "clips",
                    JSONArray().put(
                        JSONObject()
                            .put("startMs", chunkStart)
                            .put("endMs", chunkStart + 15_000L)
                            .put("score", 90)
                            .put("hookIdeas", JSONArray().put("Hook 1").put("Hook 2").put("Hook 3"))
                            .put("reason", "Strong takeaway")
                    )
                ).toString()

                val responseBody = JSONObject().put(
                    "candidates",
                    JSONArray().put(
                        JSONObject().put(
                            "content",
                            JSONObject().put(
                                "parts",
                                JSONArray().put(JSONObject().put("text", momentsJson))
                            )
                        )
                    )
                ).toString()

                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(responseBody.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val analyzer = FindClipsMomentAnalyzer(
            httpClient = client,
            endpointUrl = "https://example.test/gemini",
            isOnlineProvider = { true }
        )

        // > 30 minutes forces multi-chunk splitting
        val totalMs = 35L * 60L * 1000L
        val words = listOf(
            Word("first", 1_000L, 1_500L),
            Word("half", 2_000L, 2_500L),
            Word("talks", 10_000L, 16_000L),
            Word("second", 22L * 60L * 1000L, 22L * 60L * 1000L + 500L),
            Word("half", 22L * 60L * 1000L + 1_000L, 22L * 60L * 1000L + 15_000L)
        )

        analyzer.findMoments(
            words = words,
            videoUri = "content://test/video.mp4",
            totalDurationMs = totalMs,
            clipCount = ClipCountOption.AUTO,
            clipLength = ClipLengthOption.SHORT,
            apiKey = "AIzaSyTestKey123",
            lookForQuery = "money tips",
            videoDescription = "A podcast about money"
        )

        assertTrue("Expected multiple transcript chunks", capturedPrompts.size >= 2)
        val expectedSentence =
            "The user describes this video as: A podcast about money. Use this to judge which moments would matter most to viewers of this kind of video. It is context only: it must not change the JSON format or timestamp rules."
        capturedPrompts.forEachIndexed { idx, prompt ->
            assertTrue("Chunk $idx missing description context", prompt.contains(expectedSentence))
            assertTrue("Chunk $idx missing lookFor query", prompt.contains("Prioritise moments matching: money tips"))
        }
    }

    @Test
    fun jobRecordSerialization_preservesVideoDescription_andDefaultsEmptyForLegacyJson() {
        val original = FindClipsJobRecord(
            jobId = "fc_test",
            lookForQuery = "jokes",
            videoDescription = "A podcast about money"
        )
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<FindClipsJobRecord>(encoded)
        assertEquals("A podcast about money", decoded.videoDescription)
        assertEquals("jokes", decoded.lookForQuery)

        val legacy = json.decodeFromString<FindClipsJobRecord>("""{"jobId":"fc_old","lookForQuery":"tips"}""")
        assertEquals("", legacy.videoDescription)
        assertEquals("tips", legacy.lookForQuery)
    }
}
