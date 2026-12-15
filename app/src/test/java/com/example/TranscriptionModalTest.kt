package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import com.example.domain.model.TranscriptionMode
import com.example.domain.transcription.WhisperModelManager
import com.example.ui.MainViewModel
import com.example.ui.components.TranscriptionSettingsSheet
import com.example.ui.screens.CaptionsScreen
import com.example.ui.screens.OutputScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.NetworkStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowNetworkCapabilities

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

    private fun setCellularNetwork(context: Context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        val network = cm.activeNetwork
        if (network != null) {
            val caps = ShadowNetworkCapabilities.newInstance()
            val shadowCaps = Shadows.shadowOf(caps)
            shadowCaps.addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowCm.setNetworkCapabilities(network, caps)
        }
    }

    private fun setOfflineNetwork(context: Context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        shadowCm.setDefaultNetworkActive(false)
        val network = cm.activeNetwork
        if (network != null) {
            val caps = ShadowNetworkCapabilities.newInstance()
            shadowCm.setNetworkCapabilities(network, caps)
        }
    }

    @Test
    fun newJob_defaultsToOnlineCloudAndAllowsMobileData() {
        val viewModel = prepareTestViewModel()
        val captionSettings = viewModel.currentJob.value?.settings?.captionSettings
        assertEquals(TranscriptionMode.ONLINE_CLOUD, captionSettings?.mode)
        assertEquals(true, captionSettings?.allowMobileData)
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
        composeTestRule.onNodeWithTag("mode_online_cloud").assertExists()
        composeTestRule.onNodeWithTag("allow_mobile_data_switch").assertExists()
        composeTestRule.onNodeWithTag("selected_whisper_model_card").assertExists()
        composeTestRule.onNodeWithTag("change_whisper_model_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("whisper_model_picker_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("model_card_fast").assertExists()
        composeTestRule.onNodeWithTag("model_card_accurate").assertExists()
        composeTestRule.onNodeWithTag("model_card_best").assertExists()
        composeTestRule.onNodeWithTag("model_card_medium").assertExists()
    }

    @Test
    fun captionsScreen_selectingUndownloadedQualityInOnDeviceMode_syncsAndOpensModal() {
        val viewModel = prepareTestViewModel()
        viewModel.setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        viewModel.deleteWhisperModel("fast")

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("manage_whisper_models_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("selected_whisper_model_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("change_whisper_model_button").assertIsDisplayed()

        assertEquals("fast", viewModel.whisperModelManager.selectedModelId.value)
        assertEquals("fast", viewModel.currentJob.value?.settings?.captionSettings?.quality)
        composeTestRule.onNodeWithTag("transcription_settings_sheet").assertIsDisplayed()
    }

    @Test
    fun outputScreen_displaysSinglePassExportButtonWithoutLegacyQueueButtons() {
        val viewModel = prepareTestViewModel()

        composeTestRule.setContent {
            ClipFarmTheme {
                OutputScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("output_export_button")
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("work_it_out_and_review_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("add_to_queue_button").assertDoesNotExist()
    }

    @Test
    fun captionsScreen_retryAndEngineChooser_showsRetryOnlyAndOpensChooser() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setCellularNetwork(app)
        val viewModel = prepareTestViewModel()
        viewModel.networkMonitor.refresh()
        viewModel.setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        viewModel.deleteWhisperModel("accurate")

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("captions_generate_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("captions_transcribe_now_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("transcription_settings_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mode_online_cloud").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mode_on_device_whisper").assertIsDisplayed()
    }

    @Test
    fun captionsScreen_failedTranscription_showsErrorAndRetryButton() {
        val viewModel = prepareTestViewModel()
        viewModel.setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        viewModel.deleteWhisperModel("accurate")

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = viewModel)
            }
        }

        composeTestRule.waitForIdle()
        viewModel.transcribeClipById(clearTranscriptHash = true)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            viewModel.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Error
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("captions_slim_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_slim_banner_retry").assertIsDisplayed()
    }

    @Test
    fun networkMonitor_andMicDictation_enforceOnlineConnectionAndAllowCellular() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setCellularNetwork(app)
        val viewModel = prepareTestViewModel()
        assertEquals(NetworkStatus.ONLINE_CELLULAR, viewModel.networkMonitor.currentStatus())
        assertEquals(null, viewModel.networkMonitor.checkOnlineAllowed(allowMobileData = true, actionLabel = "mic dictation"))
        assertTrue(viewModel.networkMonitor.checkOnlineAllowed(allowMobileData = false, actionLabel = "mic dictation") != null)

        setOfflineNetwork(app)
        viewModel.networkMonitor.refresh()
        viewModel.startMicDictation()
        val state = viewModel.micDictationState.value
        assertTrue("Expected offline Error state for mic dictation, got $state", state is MainViewModel.MicDictationState.Error)
        assertTrue((state as MainViewModel.MicDictationState.Error).isOfflineError)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun whisperModelManager_tracksDownloadedModelIdsReactively() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = WhisperModelManager(app)
        val fastFile = manager.getModelFile("fast")
        fastFile.parentFile?.mkdirs()
        java.io.RandomAccessFile(fastFile, "rw").use { it.setLength(manager.modelFast.estimatedSizeBytes) }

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

        composeTestRule.onNodeWithTag("change_whisper_model_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("model_card_fast")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals("fast", selectedId)

        composeTestRule.onNodeWithTag("change_whisper_model_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("delete_model_fast")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertFalse(manager.downloadedModelIds.value.contains("fast"))
    }
}
