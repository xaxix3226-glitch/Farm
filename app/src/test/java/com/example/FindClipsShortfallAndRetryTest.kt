package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.FindClipsRepository
import com.example.domain.findclips.ClipCountOption
import com.example.domain.findclips.ClipLengthOption
import com.example.domain.findclips.FindClipsJobRecord
import com.example.domain.findclips.FindClipsJobStatus
import com.example.domain.findclips.FindClipsMomentAnalyzer
import com.example.domain.findclips.FindClipsMomentAdjustment
import com.example.domain.findclips.FoundClipCandidate
import com.example.domain.findclips.TranscriptChunkWindow
import com.example.domain.model.Word
import com.example.ui.MainViewModel
import com.example.ui.screens.FindClipsResultsScreen
import com.example.ui.theme.ClipFarmTheme
import kotlinx.coroutines.runBlocking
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FindClipsShortfallAndRetryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleLongWords(): List<Word> = listOf(
        Word("one", 1_000L, 1_500L),
        Word("two", 12_000L, 14_000L),
        Word("three", 40_000L, 42_000L),
        Word("four", 55_000L, 58_000L),
        Word("five", 90_000L, 92_000L),
        Word("six", 110_000L, 114_000L),
        Word("seven", 140_000L, 142_000L),
        Word("eight", 160_000L, 165_000L),
        Word("nine", 200_000L, 202_000L),
        Word("ten", 220_000L, 224_000L),
        Word("eleven", 250_000L, 255_000L),
        Word("twelve", 280_000L, 285_000L)
    )

    private fun wrapGeminiReply(clipsJson: String): String =
        JSONObject().put(
            "candidates",
            JSONArray().put(
                JSONObject().put(
                    "content",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", clipsJson))
                    )
                )
            )
        ).toString()

    private fun clipJson(startMs: Long, endMs: Long, score: Int, hook: String): JSONObject =
        JSONObject()
            .put("startMs", startMs)
            .put("endMs", endMs)
            .put("score", score)
            .put("hookIdeas", JSONArray().put(hook).put("$hook alt").put("$hook 3"))
            .put("reason", "Strong moment")

    @Test
    fun buildPromptPayload_asksForNPlus3SpreadNonOverlappingMoments() {
        val analyzer = FindClipsMomentAnalyzer()
        val chunk = TranscriptChunkWindow(0, 0L, 120_000L, sampleLongWords().take(4))
        val text = analyzer.buildPromptPayload(
            chunk = chunk,
            targetClipCount = 5,
            clipLength = ClipLengthOption.MEDIUM,
            totalChunks = 1
        )
            .getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")

        assertFalse(text.contains("Send back up to"))
        assertTrue(text.contains("8 engaging moments"))
        assertTrue(text.contains("spread across the whole transcript"))
        assertTrue(text.contains("without overlapping each other"))
    }

    @Test
    fun findMomentsDetailed_makesOneFollowUpCallWithUsedRanges_andKeepsLowerScoreClips() = runBlocking {
        val capturedPrompts = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                val prompt = JSONObject(buf.readUtf8())
                    .getJSONArray("contents")
                    .getJSONObject(0)
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                capturedPrompts.add(prompt)

                val clips = JSONArray()
                if (capturedPrompts.size == 1) {
                    // Return only 2 valid clips (one < 60) + 1 invalid + 1 overlapping
                    clips.put(clipJson(1_000L, 14_000L, 90, "First clip"))
                    clips.put(clipJson(40_000L, 58_000L, 52, "Low score clip"))
                    clips.put(clipJson(50_000L, 45_000L, 80, "Invalid range"))
                    clips.put(clipJson(1_500L, 14_500L, 70, "Overlap dup"))
                } else {
                    // Follow-up returns 3 missing clips in unused parts
                    clips.put(clipJson(90_000L, 114_000L, 78, "Follow up 1"))
                    clips.put(clipJson(140_000L, 165_000L, 65, "Follow up 2"))
                    clips.put(clipJson(200_000L, 224_000L, 58, "Follow up 3"))
                }
                val body = wrapGeminiReply(JSONObject().put("clips", clips).toString())
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val analyzer = FindClipsMomentAnalyzer(
            httpClient = client,
            endpointUrl = "https://example.test/gemini",
            isOnlineProvider = { true }
        )

        val result = analyzer.findMomentsDetailed(
            words = sampleLongWords(),
            videoUri = "content://test/video.mp4",
            totalDurationMs = 300_000L,
            clipCount = ClipCountOption.FIVE,
            clipLength = ClipLengthOption.MEDIUM,
            apiKey = "AIzaSyTestKey123456"
        )

        assertEquals(2, capturedPrompts.size)
        assertTrue(capturedPrompts[1].contains("Find 3 more engaging moments"))
        assertTrue(capturedPrompts[1].contains("1000ms–14000ms"))
        assertTrue(capturedPrompts[1].contains("40000ms–58000ms"))

        assertEquals(5, result.candidates.size)
        assertEquals(5, result.targetClipCount)
        assertTrue("Expected lower-score clips to be kept", result.candidates.any { it.score == 52 })
        assertTrue("Expected lower-score follow-up clip to be kept", result.candidates.any { it.score == 58 })
        assertTrue(result.shortfallReasons.isEmpty())
    }

    @Test
    fun findMomentsDetailed_keepsFirstPassClipsAndReportsErrorWhenFollowUpFails() = runBlocking {
        var callCount = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                callCount++
                val req = chain.request()
                if (callCount == 1) {
                    val clips = JSONArray()
                        .put(clipJson(1_000L, 14_000L, 88, "Kept 1"))
                        .put(clipJson(40_000L, 58_000L, 55, "Kept 2"))
                    val body = wrapGeminiReply(JSONObject().put("clips", clips).toString())
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Service Unavailable")
                        .body("""{"error":{"code":503,"message":"Backend overloaded"}}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            })
            .build()

        val analyzer = FindClipsMomentAnalyzer(
            httpClient = client,
            endpointUrl = "https://example.test/gemini",
            isOnlineProvider = { true }
        )

        val result = analyzer.findMomentsDetailed(
            words = sampleLongWords(),
            videoUri = "content://test/video.mp4",
            totalDurationMs = 300_000L,
            clipCount = ClipCountOption.FIVE,
            clipLength = ClipLengthOption.MEDIUM,
            apiKey = "AIzaSyTestKey123456"
        )

        assertEquals(2, callCount)
        assertEquals(2, result.candidates.size)
        assertEquals(5, result.targetClipCount)
        assertNotNull(result.followUpError)
        assertTrue(result.shortfallReasons.isNotEmpty())
    }

    @Test
    fun buildShortfallReasons_includesVideoTooShortOverlapAndInvalidTimestamps() {
        val reasons = FindClipsMomentAnalyzer.buildShortfallReasons(
            foundCount = 2,
            targetCount = 5,
            totalDurationMs = 30_000L,
            minClipSec = 10,
            hasUnusedRoom = false,
            adjustments = listOf(
                FindClipsMomentAdjustment("Removed as duplicate", "overlap"),
                FindClipsMomentAdjustment("Dropped (invalid timestamps)", "bad")
            ),
            followUpError = null
        )

        assertTrue(reasons.any { it.contains("Video is too short", ignoreCase = true) })
        assertTrue(reasons.any { it.contains("overlapping", ignoreCase = true) })
        assertTrue(reasons.any { it.contains("invalid timestamps", ignoreCase = true) })
    }

    @Test
    fun resultsScreen_showsFoundXOfN_reasons_followUpError_andLowerScoreBadge() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = FindClipsRepository(app)
        repo.saveRecord(
            FindClipsJobRecord(
                jobId = "fc_shortfall_ui",
                status = FindClipsJobStatus.COMPLETED,
                videoUri = "content://test/video.mp4",
                videoName = "episode.mp4",
                videoDurationMs = 120_000L,
                targetClipCount = 5,
                shortfallReasons = listOf(
                    "1 overlapping pick was removed.",
                    "1 pick had invalid timestamps or no matching speech."
                ),
                followUpError = "Temporary server issue",
                candidates = listOf(
                    FoundClipCandidate(
                        id = "c_high",
                        videoUri = "content://test/video.mp4",
                        startMs = 1_000L,
                        endMs = 20_000L,
                        words = emptyList(),
                        chosenHook = "Top moment",
                        score = 84
                    ),
                    FoundClipCandidate(
                        id = "c_low",
                        videoUri = "content://test/video.mp4",
                        startMs = 40_000L,
                        endMs = 60_000L,
                        words = emptyList(),
                        chosenHook = "Quiet moment",
                        score = 54
                    )
                )
            )
        )
        val vm = MainViewModel(app)

        composeTestRule.setContent {
            ClipFarmTheme {
                FindClipsResultsScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("find_clips_results_title").assertIsDisplayed()
        composeTestRule.onNodeWithText("Found 2 of 5").assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_shortfall_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("• 1 overlapping pick was removed.").assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_follow_up_error").assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_results_list")
            .performScrollToNode(hasTestTag("find_clips_result_card_c_low"))
        composeTestRule.onNodeWithTag("find_clips_result_lower_score_c_low", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Lower score", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_result_lower_score_c_high", useUnmergedTree = true).assertDoesNotExist()
    }
}
