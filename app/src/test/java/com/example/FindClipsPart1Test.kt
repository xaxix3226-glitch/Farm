package com.example

import android.app.Application
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.repository.FindClipsRepository
import com.example.domain.findclips.ClipCountOption
import com.example.domain.findclips.ClipLengthOption
import com.example.domain.findclips.FindClipsJobRecord
import com.example.domain.findclips.FindClipsJobStatus
import com.example.domain.findclips.FindClipsMomentAnalyzer
import com.example.domain.findclips.FindClipsStep
import com.example.domain.findclips.FindClipsStepProgress
import com.example.domain.findclips.FindClipsStepStatus
import com.example.domain.findclips.FindClipsTranscriptionOption
import com.example.domain.findclips.RawGeminiMoment
import com.example.domain.model.Word
import com.example.ui.ClipFarmApp
import com.example.ui.MainViewModel
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import com.example.util.InMemoryKeyStorageBackend
import com.example.util.SecureApiKeyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class FindClipsPart1Test {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        try {
            WorkManager.getInstance(app)
        } catch (_: IllegalStateException) {
            WorkManager.initialize(
                app,
                Configuration.Builder().setMinimumLoggingLevel(Log.DEBUG).build()
            )
        }
        WorkManager.getInstance(app).cancelAllWork()
        AppErrorReporter.init(app)
        AppErrorReporter.clearAll()
        File(app.filesDir, "last_job.json").delete()
        File(app.filesDir, "projects.json").delete()
        File(app.filesDir, "find_clips_state.json").delete()
        File(app.filesDir, "find_clips_diagnostics.json").delete()
        app.getSharedPreferences("clip_farm_find_clips_prefs", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        FindClipsRepository(app).apply {
            resetToIdle()
            clearDiagnostics()
        }
    }

    @Test
    fun homeScreen_showsFindClipsAndNewClipCards_andPreservesManualFlow() {
        val viewModel = MainViewModel(app, SecureApiKeyStore(InMemoryKeyStorageBackend()))
        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_find_clips_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("NEW").assertIsDisplayed()
        composeTestRule.onNodeWithText("Find Clips with AI").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_find_clips_button").assertIsDisplayed()

        composeTestRule.onNodeWithTag("home_new_video_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("New clip").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cut it yourself, step by step").assertIsDisplayed()

        // Existing 5-step flow still launches cleanly from New clip card
        composeTestRule.onNodeWithTag("home_new_video_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("import_source_switch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wizard_close_button").performClick()
        composeTestRule.waitForIdle()

        // Find Clips card opens Find Clips start screen with no sample video
        composeTestRule.onNodeWithTag("home_find_clips_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("find_clips_start_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_pick_video_card").assertIsDisplayed()
        assertNull(viewModel.findClipsSelectedVideo.value)
    }

    @Test
    fun findClipsStart_remembersTranscriptionChoice_andMissingGeminiKeyOpensSettings() {
        val keyStore = SecureApiKeyStore(InMemoryKeyStorageBackend())
        val viewModel = MainViewModel(app, keyStore)

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_find_clips_button").performClick()
        composeTestRule.waitForIdle()

        // Choose clip count, transcription (Online), clip length (Short added alongside Medium)
        composeTestRule.onNodeWithTag("find_clips_count_5").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("find_clips_transcription_online").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("find_clips_length_short").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(ClipCountOption.FIVE, viewModel.findClipsCount.value)
        assertEquals(FindClipsTranscriptionOption.ONLINE, viewModel.findClipsTranscription.value)
        assertEquals(setOf(ClipLengthOption.SHORT, ClipLengthOption.MEDIUM), viewModel.findClipsLengths.value)

        // Verify persisted choice across ViewModel recreation
        val recreatedVm = MainViewModel(app, keyStore)
        assertEquals(FindClipsTranscriptionOption.ONLINE, recreatedVm.findClipsTranscription.value)

        // Tapping Find clips with NO Gemini key opens Settings instead of failing
        composeTestRule.onNodeWithTag("find_clips_start_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()

        // Closing Settings returns to Find Clips start screen
        composeTestRule.onNodeWithTag("settings_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("find_clips_start_screen").assertIsDisplayed()
    }

    @Test
    fun findClipsMomentAnalyzer_chunksOver30MinutesInto20MinWithOverlap_andDedups() {
        val twentyFiveMinMs = 25L * 60L * 1000L
        val fiftyMinMs = 50L * 60L * 1000L

        val words = listOf(
            Word("Start", 10_000L, 10_400L),
            Word("middle", 1_100_000L, 1_100_500L),
            Word("seam", 1_150_000L, 1_150_600L),
            Word("end", 2_900_000L, 2_900_600L)
        )

        val shortChunks = FindClipsMomentAnalyzer.planTranscriptChunks(
            words.filter { it.endMs <= twentyFiveMinMs },
            twentyFiveMinMs
        )
        assertEquals(1, shortChunks.size)
        assertEquals(0L, shortChunks[0].startMs)
        assertEquals(twentyFiveMinMs, shortChunks[0].endMs)

        val longChunks = FindClipsMomentAnalyzer.planTranscriptChunks(words, fiftyMinMs)
        assertEquals(3, longChunks.size)
        assertEquals(0L, longChunks[0].startMs)
        assertEquals(20L * 60L * 1000L, longChunks[0].endMs)
        assertEquals(18L * 60L * 1000L, longChunks[1].startMs) // 2-minute overlap with chunk 0
        assertEquals(38L * 60L * 1000L, longChunks[1].endMs)
        assertEquals(36L * 60L * 1000L, longChunks[2].startMs) // 2-minute overlap with chunk 1
        assertEquals(fiftyMinMs, longChunks[2].endMs)

        // Verify Gemini payload is strictly text-only (no inlineData media parts)
        val analyzer = FindClipsMomentAnalyzer()
        val payload = analyzer.buildPromptPayload(
            chunk = longChunks[0],
            targetClipCount = 5,
            clipLength = ClipLengthOption.MEDIUM,
            totalChunks = longChunks.size
        )
        val serialized = payload.toString()
        assertFalse(serialized.contains("inlineData"))
        assertTrue(serialized.contains("transcript", ignoreCase = true))

        // Verify overlap dedup keeps higher-scoring pick and offsets words relative to clip start
        val rawMoments = listOf(
            RawGeminiMoment(startMs = 1_090_000L, endMs = 1_155_000L, score = 74, hookIdeas = listOf("Lower score", "Alt 1", "Alt 2"), reason = ""),
            RawGeminiMoment(startMs = 1_095_000L, endMs = 1_156_000L, score = 91, hookIdeas = listOf("Higher score", "Alt A", "Alt B"), reason = "Strong hook")
        )
        val candidates = FindClipsMomentAnalyzer.finalizeMoments(
            rawMoments = rawMoments,
            allWords = words,
            videoUri = "content://media/video/1",
            totalDurationMs = fiftyMinMs,
            targetClipCount = 5
        )
        assertEquals(1, candidates.size)
        assertEquals(91, candidates[0].score)
        assertEquals("Higher score", candidates[0].chosenHook)
        assertEquals("content://media/video/1", candidates[0].videoUri)
        assertTrue(candidates[0].words.isNotEmpty())
        assertTrue(candidates[0].words.all { it.startMs >= 0L })
    }

    @Test
    fun findClipsWorkingScreen_showsRealProgressStepsBackgroundAndError() {
        val viewModel = MainViewModel(app, SecureApiKeyStore(InMemoryKeyStorageBackend()))
        val repo = viewModel.findClipsRepository

        repo.saveRecord(
            FindClipsJobRecord(
                jobId = "fc_test1",
                status = FindClipsJobStatus.RUNNING,
                videoUri = "content://video/99",
                videoName = "podcast_ep12.mp4",
                videoDurationMs = 1_200_000L,
                overallProgressPercent = 42,
                currentStep = FindClipsStep.TRANSCRIBING,
                steps = listOf(
                    FindClipsStepProgress(FindClipsStep.READING_AUDIO, FindClipsStepStatus.DONE, 100),
                    FindClipsStepProgress(FindClipsStep.TRANSCRIBING, FindClipsStepStatus.RUNNING, 44),
                    FindClipsStepProgress(FindClipsStep.ASKING_GEMINI, FindClipsStepStatus.WAITING, 0),
                    FindClipsStepProgress(FindClipsStep.PICKING_MOMENTS, FindClipsStepStatus.WAITING, 0)
                )
            )
        )

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Home card shows running badge & opens Working screen directly
        composeTestRule.onNodeWithTag("home_find_clips_running_badge", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_find_clips_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("find_clips_working_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_progress_percent").assertIsDisplayed()
        composeTestRule.onNodeWithText("42%").assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_step_reading_audio").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_step_transcribing").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_step_asking_gemini").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_step_picking_moments").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_leave_notice").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_cancel_button").assertIsDisplayed()

        // Keep working in background returns to Home while job remains RUNNING
        composeTestRule.onNodeWithTag("find_clips_background_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_screen").assertIsDisplayed()
        assertEquals(FindClipsJobStatus.RUNNING, viewModel.findClipsJobRecord.value.status)

        // Real error shows visibly when job fails
        repo.markFailed(
            jobId = "fc_test1",
            failedStep = FindClipsStep.ASKING_GEMINI,
            message = "Gemini API key is invalid.",
            isKeyError = true
        )
        composeTestRule.onNodeWithTag("home_find_clips_button").performClick()
        composeTestRule.waitForIdle()
        // Re-open working screen to inspect failure
        viewModel.openFindClipsWorkingFromNotification()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("find_clips_error_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Gemini API key is invalid.").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_open_settings_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_retry_button").assertIsDisplayed()
    }
}
