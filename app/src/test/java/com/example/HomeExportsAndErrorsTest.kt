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
import com.example.data.repository.JobRepository
import com.example.domain.model.Clip
import com.example.domain.model.ClipStatus
import com.example.domain.model.Job
import com.example.domain.model.JobSettings
import com.example.domain.model.RenderedOutput
import com.example.domain.model.WizardStep
import com.example.ui.ClipFarmApp
import com.example.ui.MainViewModel
import com.example.ui.screens.CaptionsScreen
import com.example.ui.screens.ImportScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class HomeExportsAndErrorsTest {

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
    }

    @Test
    fun appErrorReporter_recordsErrorsNoticesAndClears() {
        AppErrorReporter.report("TestSource", RuntimeException("Disk full"), userMessage = "Export failed: disk full")
        AppErrorReporter.reportNotice("RenderEngine", "Used fallback encoder")

        val entries = AppErrorReporter.entries.value
        assertEquals(2, entries.size)
        assertEquals(AppErrorSeverity.NOTICE, entries[0].severity)
        assertEquals("RenderEngine", entries[0].source)
        assertEquals("Used fallback encoder", entries[0].message)
        assertEquals(AppErrorSeverity.ERROR, entries[1].severity)
        assertEquals("Export failed: disk full", entries[1].message)
        assertNotNull(AppErrorReporter.activeBanner.value)
        assertEquals(2, AppErrorReporter.activeBanners.value.size)

        val copied = AppErrorReporter.formatAllForCopy()
        assertTrue(copied.contains("Export failed: disk full"))
        assertTrue(copied.contains("Used fallback encoder"))

        AppErrorReporter.dismissBanner()
        assertEquals("TestSource", AppErrorReporter.activeBanner.value?.source)
        AppErrorReporter.dismissBanner()
        assertNull(AppErrorReporter.activeBanner.value)

        AppErrorReporter.clearAll()
        assertTrue(AppErrorReporter.entries.value.isEmpty())
    }

    @Test
    fun jobRepository_renameDuplicateDeleteAndMarkOutputsDeleted() {
        val repo = JobRepository(app)
        val outputUri = "content://media/external/video/media/9911"
        val created = repo.createNewJob(
            sourceUri = "content://source/1",
            sourceName = "interview_take1.mp4",
            durationMs = 45_000L
        )
        val renderedClip = created.clips.first().copy(
            status = ClipStatus.DONE,
            renderHash = "abc123",
            outputs = listOf(
                RenderedOutput(
                    label = "Main",
                    uriString = outputUri
                )
            )
        )
        repo.updateJob(created.copy(clips = listOf(renderedClip), currentStepId = WizardStep.EXPORT.id))

        repo.renameProject(created.id, "Podcast Ep 12")
        assertEquals("Podcast Ep 12", repo.recentProjects.value.first { it.id == created.id }.name)

        val dup = repo.duplicateProject(created.id)
        assertNotNull(dup)
        assertEquals("Podcast Ep 12 (Copy)", dup!!.name)
        assertTrue(dup.clips.all { it.outputs.isEmpty() && it.status == ClipStatus.DRAFT })

        repo.markOutputsDeletedByUri(setOf(outputUri))
        val updatedOrig = repo.recentProjects.value.first { it.id == created.id }
        val updatedClip = updatedOrig.clips.first()
        assertTrue(updatedClip.outputs.first().fileDeleted)
        assertTrue(updatedClip.outdated)
        assertNull(updatedClip.renderHash)

        val deletedUris = repo.deleteProject(created.id)
        assertEquals(listOf(outputUri), deletedUris)
        assertFalse(repo.recentProjects.value.any { it.id == created.id })
    }

    @Test
    fun clipFarmApp_startsOnHomeScreen_andOpensNewVideoAndDiagnostics() {
        val viewModel = MainViewModel(app)
        AppErrorReporter.reportNotice("Startup", "Diagnostics test entry", showBanner = false)

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_title").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_storage_summary").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_new_video_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_queue_card").assertExists()
        composeTestRule.onNodeWithTag("home_my_exports_button").assertExists()
        composeTestRule.onNodeWithTag("home_diagnostics_button").assertExists()

        // Navigate to Settings and Diagnostics
        composeTestRule.onNodeWithTag("home_diagnostics_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_diagnostics_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Diagnostics test entry").assertExists()

        // Return Home and start a new video wizard
        composeTestRule.onNodeWithTag("diagnostics_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_new_video_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wizard_close_button").assertExists()
        composeTestRule.onNodeWithTag("import_source_switch").assertExists()
    }

    @Test
    fun importScreen_showsGalleryFilesSwitchAndOmitsSampleVideoButton() {
        val viewModel = MainViewModel(app)
        composeTestRule.setContent {
            ClipFarmTheme {
                ImportScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("import_source_switch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("try_sample_clip_link").assertDoesNotExist()
        composeTestRule.onNodeWithTag("import_try_demo_button").assertDoesNotExist()
        composeTestRule.onNodeWithText("Sample Video").assertDoesNotExist()
    }

    @Test
    fun captionsScreen_withoutTranscriptShowsThreeTabsFontAaAndNoFakeWords() {
        val viewModel = MainViewModel(app)
        val job = Job(
            id = "job_no_words",
            name = "Empty Words",
            sourceUri = "file:///tmp/none.mp4",
            sourceName = "none.mp4",
            sourceDurationMs = 10_000L,
            clips = listOf(
                Clip(
                    id = "c1",
                    title = "Clip 1",
                    startMs = 0L,
                    endMs = 10_000L,
                    words = emptyList()
                )
            ),
            settings = JobSettings(),
            currentStepId = WizardStep.CAPTIONS.id,
            activeClipId = "c1"
        )
        val field = MainViewModel::class.java.getDeclaredField("jobRepository").apply { isAccessible = true }
        val repo = field.get(viewModel) as JobRepository
        repo.updateJob(job)

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Templates").assertIsDisplayed()
        composeTestRule.onNodeWithText("Font").assertIsDisplayed()
        composeTestRule.onNodeWithText("Highlight").assertIsDisplayed()
        composeTestRule.onNodeWithText("Style").assertDoesNotExist()
        composeTestRule.onNodeWithText("Options").assertDoesNotExist()
        composeTestRule.onNodeWithText("Words").assertDoesNotExist()
        composeTestRule.onNodeWithText("Preview").assertDoesNotExist()
        composeTestRule.onNodeWithText("Caption").assertDoesNotExist()
        composeTestRule.onNodeWithText("short").assertDoesNotExist()
        composeTestRule.onNodeWithText("CLIPS").assertDoesNotExist()

        composeTestRule.onNodeWithTag("captions_tab_font").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("captions_case_original")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Aa").assertIsDisplayed()
    }
}
