package com.example

import android.app.Application
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.data.repository.QueueRepository
import com.example.domain.transcription.WhisperModelManager
import com.example.ui.MainViewModel
import com.example.ui.components.TranscriptionSettingsSheet
import com.example.ui.screens.CaptionsScreen
import com.example.ui.screens.OutputScreen
import com.example.ui.theme.ClipFarmTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TranscriptionModalTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setupWorkManagerAndCleanQueue() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        try {
            WorkManager.getInstance(app)
        } catch (_: IllegalStateException) {
            WorkManager.initialize(app, Configuration.Builder().build())
        }
        val repo = QueueRepository.getInstance(app)
        repo.jobs.value.forEach { repo.removeJob(it.id) }
    }

    private fun prepareTestViewModel(): MainViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        val video = DeviceVideo(
            id = 101L,
            uri = "content://media/external/video/media/101",
            title = "Sample Clip",
            durationMs = 15_000L,
            width = 1920,
            height = 1080
        )
        viewModel.selectVideoForPreview(video)
        viewModel.openSelectedVideoInEditor()
        return viewModel
    }

    @Test
    fun captionsScreen_tappingModelsPill_opensTranscriptionModal() {
        val viewModel = prepareTestViewModel()

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("manage_whisper_models_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("transcription_settings_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("model_card_fast").assertExists()
        composeTestRule.onNodeWithTag("model_card_accurate").assertExists()
    }

    @Test
    fun captionsScreen_selectingUndownloadedQuality_syncsAndOpensModal() {
        val viewModel = prepareTestViewModel()
        viewModel.deleteWhisperModel("fast")

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("quality_option_fast").performClick()
        composeTestRule.waitForIdle()

        assertEquals("fast", viewModel.whisperModelManager.selectedModelId.value)
        assertEquals("fast", viewModel.currentJob.value?.settings?.captionSettings?.quality)
        composeTestRule.onNodeWithTag("transcription_settings_sheet").assertIsDisplayed()
    }

    @Test
    fun outputScreen_workItOutWithoutModel_promptsTranscriptionModalWithContinueFallback() {
        val viewModel = prepareTestViewModel()
        viewModel.deleteWhisperModel("accurate")

        composeTestRule.setContent {
            ClipFarmTheme {
                OutputScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("work_it_out_and_review_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("transcription_settings_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("continue_without_download_button")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun whisperModelManager_tracksDownloadedModelIdsReactively() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = WhisperModelManager(app)
        val fastFile = manager.getModelFile("fast")
        fastFile.parentFile?.mkdirs()
        fastFile.writeBytes(ByteArray(2048) { 0x2 })

        manager.refreshDownloadedModels()
        assertTrue(manager.downloadedModelIds.value.contains("fast"))

        var selectedId = ""
        composeTestRule.setContent {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ClipFarmTheme {
                TranscriptionSettingsSheet(
                    modelManager = manager,
                    onDownloadModel = {},
                    onDeleteModel = { manager.deleteModel(it) },
                    onSelectModel = {
                        selectedId = it
                        manager.selectModel(it)
                    },
                    onDismiss = {},
                    sheetState = sheetState
                )
            }
        }

        composeTestRule.onNodeWithTag("model_card_fast").performClick()
        composeTestRule.waitForIdle()
        assertEquals("fast", selectedId)

        composeTestRule.onNodeWithTag("delete_model_fast").performClick()
        composeTestRule.waitForIdle()
        assertFalse(manager.downloadedModelIds.value.contains("fast"))
    }
}
