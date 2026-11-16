package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.repository.QueueRepository
import com.example.domain.job.JobDependencyMap
import com.example.domain.job.RedoStage
import com.example.domain.model.Clip
import com.example.domain.model.ClipPhase
import com.example.domain.model.ClipQueueProgress
import com.example.domain.model.ClipStatus
import com.example.domain.model.EncodingQualityPreset
import com.example.domain.model.JobSettings
import com.example.domain.model.JobStepType
import com.example.domain.model.Layout
import com.example.domain.model.QueueJobStatus
import com.example.domain.model.QueueMode
import com.example.domain.model.QueuedJob
import com.example.domain.model.Recipe
import com.example.domain.model.RenderedOutput
import com.example.domain.model.TextCard
import com.example.domain.model.Word
import com.example.domain.model.ZoomIntensity
import com.example.domain.model.ZoomMode
import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomSettings
import com.example.domain.model.ZoomType
import com.example.ui.MainViewModel
import com.example.ui.screens.EditModeWrapper
import com.example.ui.screens.JobScreen
import com.example.ui.screens.QueueScreen
import com.example.ui.theme.ClipFarmTheme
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class QueueAndJobScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var repo: QueueRepository

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        try {
            WorkManager.getInstance(app)
        } catch (_: IllegalStateException) {
            WorkManager.initialize(app, Configuration.Builder().build())
        }
        repo = QueueRepository.getInstance(app)
        repo.jobs.value.forEach { repo.removeJob(it.id) }
        repo.recipes.value.forEach { repo.deleteRecipe(it.id) }
    }

    private fun makeCompletedJob(id: String = "job_done_1"): QueuedJob {
        val settings = JobSettings()
        val rawClip1 = Clip(
            id = "c1",
            title = "Hook Clip",
            startMs = 0L,
            endMs = 10_000L,
            words = listOf(Word("Hello", 100L, 400L), Word("world", 450L, 800L)),
            zoomMoments = listOf(
                ZoomMoment("z_auto", startMs = 1000L, durationMs = 400L, type = ZoomType.ZOOM_IN, auto = true),
                ZoomMoment("z_manual", startMs = 4000L, durationMs = 400L, type = ZoomType.ZOOM_IN, auto = false, toScale = 1.35f)
            ),
            textCards = listOf(
                TextCard("tc_auto", text = "AUTO", startMs = 1500L, durationMs = 1000L, auto = true),
                TextCard("tc_manual", text = "MANUAL", startMs = 5000L, durationMs = 1200L, auto = false)
            ),
            outputs = listOf(
                RenderedOutput(label = "9:16", uriString = "content://media/external/video/media/901")
            ),
            status = ClipStatus.DONE
        )
        val rawClip2 = Clip(
            id = "c2",
            title = "Second Clip",
            startMs = 12_000L,
            endMs = 22_000L,
            words = listOf(Word("Clip", 100L, 350L), Word("two", 400L, 700L)),
            outputs = listOf(
                RenderedOutput(label = "9:16", uriString = "content://media/external/video/media/902")
            ),
            status = ClipStatus.DONE
        )
        val sourceUri = "content://media/external/video/media/55"
        val stamped1 = JobDependencyMap.stampAllCompletedHashes(rawClip1, sourceUri, settings)
        val stamped2 = JobDependencyMap.stampAllCompletedHashes(rawClip2, sourceUri, settings)
        return QueuedJob(
            id = id,
            name = "Founder Interview",
            sourceUri = sourceUri,
            sourceDurationMs = 60_000L,
            sourceWidth = 1920,
            sourceHeight = 1080,
            sourceFrameRate = 30f,
            clips = listOf(stamped1, stamped2),
            settings = settings,
            mode = QueueMode.AUTO_EXPORT,
            status = QueueJobStatus.DONE,
            clipProgress = listOf(
                ClipQueueProgress("c1", "Hook Clip", ClipPhase.DONE, 100),
                ClipQueueProgress("c2", "Second Clip", ClipPhase.DONE, 100)
            )
        )
    }

    @Test
    fun dependencyMap_outputChangeOnlyReRendersAndNeverReTranscribes() {
        val original = makeCompletedJob()
        val updatedSettings = original.settings.copy(
            encodingQuality = EncodingQualityPreset.MAX
        )
        val summary = JobDependencyMap.evaluateJobRedo(
            originalJob = original,
            newSourceUri = original.sourceUri,
            newClips = original.clips,
            newSettings = updatedSettings,
            editedStep = JobStepType.OUTPUT
        )

        assertEquals(0, summary.reTranscribeCount)
        assertEquals(0, summary.rePlanCount)
        assertEquals(2, summary.reRenderCount)
        assertTrue(summary.summaryText.contains("Only re-renders 2 clips"))

        val updated = JobDependencyMap.applyEditsWithInvalidation(
            originalJob = original,
            newSourceUri = original.sourceUri,
            newClips = original.clips,
            newSettings = updatedSettings,
            editedStep = JobStepType.OUTPUT
        )
        assertTrue(updated.clips.all { it.outdated })
        assertTrue(updated.clips.all { it.transcriptHash != null && it.planHash != null && it.renderHash == null })
        assertTrue("Existing MediaStore output should be preserved until new render succeeds", updated.clips.all { it.outputs.isNotEmpty() })
        assertTrue(updated.outdatedSteps.contains(JobStepType.OUTPUT))
    }

    @Test
    fun dependencyMap_zoomChangePreservesManualItemsAndDoesNotReTranscribe() {
        val original = makeCompletedJob()
        val updatedSettings = original.settings.copy(
            zoomSettings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.LOTS)
        )
        val summary = JobDependencyMap.evaluateJobRedo(
            originalJob = original,
            newSourceUri = original.sourceUri,
            newClips = original.clips,
            newSettings = updatedSettings,
            editedStep = JobStepType.ZOOM
        )
        assertEquals(0, summary.reTranscribeCount)
        assertEquals(2, summary.rePlanCount)
        assertEquals(1, summary.manualItemsClipCount)
        assertTrue(summary.summaryText.contains("Manual zoom & card edits"))

        val invalidated = JobDependencyMap.applyEditsWithInvalidation(
            originalJob = original,
            newSourceUri = original.sourceUri,
            newClips = original.clips,
            newSettings = updatedSettings,
            editedStep = JobStepType.ZOOM
        )
        val c1 = invalidated.clips.first { it.id == "c1" }
        assertNotNull(c1.transcriptHash)
        assertNull(c1.planHash)
        assertNull(c1.renderHash)
        assertTrue(c1.zoomMoments.any { !it.auto && it.id == "z_manual" })
        assertTrue(c1.textCards.any { !it.auto && it.id == "tc_manual" })
    }

    @Test
    fun dependencyMap_clipRangeChangeOnlyInvalidatesAffectedClip() {
        val original = makeCompletedJob()
        val editedClips = original.clips.map { c ->
            if (c.id == "c1") c.copy(endMs = 11_000L) else c
        }
        val summary = JobDependencyMap.evaluateJobRedo(
            originalJob = original,
            newSourceUri = original.sourceUri,
            newClips = editedClips,
            newSettings = original.settings,
            editedStep = JobStepType.CLIPS
        )
        assertEquals(1, summary.reTranscribeCount)
        val impactC1 = summary.clipImpacts.first { it.clipId == "c1" }
        val impactC2 = summary.clipImpacts.first { it.clipId == "c2" }
        assertEquals(RedoStage.TRANSCRIBE_PLAN_AND_RENDER, impactC1.stage)
        assertEquals(RedoStage.NONE, impactC2.stage)

        val updated = JobDependencyMap.applyEditsWithInvalidation(
            originalJob = original,
            newSourceUri = original.sourceUri,
            newClips = editedClips,
            newSettings = original.settings,
            editedStep = JobStepType.CLIPS
        )
        assertTrue(updated.clips.first { it.id == "c1" }.outdated)
        assertFalse(updated.clips.first { it.id == "c2" }.outdated)
    }

    @Test
    fun queueRepository_duplicateRelinkEnqueueOutdatedAndRecipesWork() {
        val doneJob = makeCompletedJob("job_repo_1")
        repo.enqueue(doneJob)

        // Recipe save & reload
        val recipe = JobDependencyMap.buildRecipeFromQueuedJob(doneJob, "Shorts Punch")
        repo.saveRecipe(recipe)
        assertEquals(1, repo.recipes.value.size)

        // Duplicate with new source creates DRAFT & clears outputs/hashes
        val dup = repo.duplicateJobWithNewSource(
            templateJobId = "job_repo_1",
            newSourceUri = "content://media/external/video/media/888",
            newName = "Episode 2",
            durationMs = 40_000L,
            width = 1920,
            height = 1080,
            fps = 60f,
            bitrateBps = 12_000_000L,
            rotationDeg = 0
        )
        assertNotNull(dup)
        assertEquals(QueueJobStatus.DRAFT, dup!!.status)
        assertEquals("Episode 2", dup.name)
        assertTrue(dup.clips.all { it.outputs.isEmpty() && it.sourceHash == null })

        // Outdated clip re-enqueue leaves non-outdated clip DONE
        val partiallyOutdated = doneJob.copy(
            clips = doneJob.clips.map { if (it.id == "c1") it.copy(outdated = true, renderHash = null) else it },
            outdatedSteps = setOf(JobStepType.OUTPUT)
        )
        repo.updateJob(partiallyOutdated)
        repo.enqueueOutdatedClips("job_repo_1")
        val enqueued = repo.jobs.value.first { it.id == "job_repo_1" }
        assertEquals(QueueJobStatus.QUEUED, enqueued.status)
        assertEquals(ClipPhase.WAITING, enqueued.clipProgress.first { it.clipId == "c1" }.phase)
        assertEquals(ClipPhase.DONE, enqueued.clipProgress.first { it.clipId == "c2" }.phase)
    }

    @Test
    fun queueScreen_displaysSixStepIconsAndOpensJobScreenOnTap() {
        val viewModel = MainViewModel(app)
        val processingJob = makeCompletedJob("job_ui_1").copy(
            status = QueueJobStatus.RENDERING,
            clipProgress = listOf(
                ClipQueueProgress("c1", "Hook Clip", ClipPhase.RENDERING, 45),
                ClipQueueProgress("c2", "Second Clip", ClipPhase.WAITING, 0)
            )
        )
        repo.enqueue(processingJob)

        composeTestRule.setContent {
            ClipFarmTheme {
                QueueScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("queue_job_card_job_ui_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("job_step_icons_strip_job_ui_1", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("step_chip_job_ui_1_SOURCE_DONE", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("step_chip_job_ui_1_OUTPUT_RUNNING", useUnmergedTree = true).assertIsDisplayed()

        composeTestRule.onNodeWithTag("queue_job_card_job_ui_1").performClick()
        assertEquals("job_ui_1", viewModel.selectedQueueJobId.value)
    }

    @Test
    fun jobScreen_showsLockBannerWhenProcessingAndSixStepRows() {
        val viewModel = MainViewModel(app)
        val processingJob = makeCompletedJob("job_ui_lock").copy(
            status = QueueJobStatus.RENDERING,
            clipProgress = listOf(
                ClipQueueProgress("c1", "Hook Clip", ClipPhase.RENDERING, 45),
                ClipQueueProgress("c2", "Second Clip", ClipPhase.WAITING, 0)
            )
        )
        repo.enqueue(processingJob)

        composeTestRule.setContent {
            ClipFarmTheme {
                JobScreen(viewModel = viewModel, jobId = "job_ui_lock")
            }
        }

        composeTestRule.onNodeWithTag("job_processing_lock_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("job_pause_to_edit_button").assertIsDisplayed()
        JobStepType.entries.forEach { step ->
            composeTestRule.onNodeWithTag("job_step_row_${step.name}").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun jobScreen_showsOutdatedBannerAndEditModeWrapperUsesSaveAndCancel() {
        val outdatedDone = makeCompletedJob("job_ui_done").copy(
            clips = makeCompletedJob("job_ui_done").clips.map { it.copy(outdated = true, renderHash = null) },
            outdatedSteps = setOf(JobStepType.OUTPUT)
        )
        repo.enqueue(outdatedDone)

        val viewModel = MainViewModel(app)
        viewModel.openJobScreen("job_ui_done")

        composeTestRule.setContent {
            ClipFarmTheme {
                com.example.ui.ClipFarmApp(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("job_outdated_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("job_rerender_outdated_button").assertIsDisplayed()

        composeTestRule.onNodeWithTag("job_step_row_OUTPUT").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Edit Output").assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_mode_cancel_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("edit_mode_save_button").assertIsDisplayed()
    }
}
