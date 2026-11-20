package com.example

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.ui.MainViewModel
import com.example.ui.screens.ImportScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.TimeUtil
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
class StorageFilePickerPlayerTest {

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
    }

    @Test
    fun storageDocumentPicker_loadsLongVideoFileIntoExoPlayer() {
        val longFile = File(app.cacheDir, "long_podcast_recording_2hr.mp4").apply {
            writeBytes(ByteArray(4096) { 0x2 })
        }
        val expectedUri = Uri.fromFile(longFile)
        val viewModel = MainViewModel(app)

        var launchedContract: ActivityResultContract<*, *>? = null
        var launchedInput: Any? = null

        val fakeRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
                @Suppress("UNCHECKED_CAST")
                override fun <I : Any?, O : Any?> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    launchedContract = contract
                    launchedInput = input
                    dispatchResult(requestCode, expectedUri as O)
                }
            }
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeRegistryOwner) {
                ClipFarmTheme {
                    ImportScreen(viewModel = viewModel)
                }
            }
        }

        composeTestRule.onNodeWithTag("browse_files_button").performClick()
        composeTestRule.waitForIdle()

        assertTrue(
            "Expected OpenDocument contract, was $launchedContract",
            launchedContract is ActivityResultContracts.OpenDocument
        )
        assertArrayEquals(arrayOf("video/*"), launchedInput as Array<*>)

        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            Thread.sleep(25)
            viewModel.selectedImportVideo.value?.uri == expectedUri.toString() &&
                viewModel.clipPlayer.loadedSourceUri.value == expectedUri.toString()
        }

        // Verify ExoPlayer MediaItem received the exact selected URI
        val activeMediaUri = viewModel.clipPlayer.exoPlayer.currentMediaItem?.localConfiguration?.uri
        assertEquals(expectedUri, activeMediaUri)
        assertEquals("long_podcast_recording_2hr.mp4", viewModel.selectedImportVideo.value?.title)

        // Verify live ExoPlayer view & transport controls are shown
        composeTestRule.onNodeWithTag("import_exoplayer_view").assertExists()
        composeTestRule.onNodeWithTag("import_exoplayer_status_badge").assertExists()
        composeTestRule.onNodeWithTag("import_player_seek_slider").assertExists()
        composeTestRule.onNodeWithTag("import_player_rewind_30_button").assertExists()
        composeTestRule.onNodeWithTag("import_player_play_pause_button").assertExists()
        composeTestRule.onNodeWithTag("import_player_forward_30_button").assertExists()
        composeTestRule.onNodeWithTag("open_in_editor_button").assertIsDisplayed()

        // Unloading clears ExoPlayer media items and returns to the picker hero card
        composeTestRule.onNodeWithTag("clear_selected_video_button").performClick()
        composeTestRule.waitForIdle()

        assertNull(viewModel.selectedImportVideo.value)
        assertNull(viewModel.clipPlayer.loadedSourceUri.value)
        assertEquals(Player.STATE_IDLE, viewModel.clipPlayer.playbackState.value)
        composeTestRule.onNodeWithTag("browse_files_button").assertExists()

        longFile.delete()
    }

    @Test
    fun selectingDeviceVideoAndFilteringLongVideos_loadsPlayerAndFiltersCorrectly() {
        val viewModel = MainViewModel(app)
        val shortClip = DeviceVideo(
            id = 101L,
            uri = "file:///tmp/short_clip.mp4",
            title = "Short Clip 15s",
            durationMs = 15_000L
        )
        val longRecording = DeviceVideo(
            id = 202L,
            uri = "file:///tmp/keynote_90m.mp4",
            title = "Keynote Recording 90m",
            durationMs = 5_425_000L, // 1h 30m 25s
            sizeBytes = 2L * 1024L * 1024L * 1024L
        )

        assertEquals("1:30:25", TimeUtil.formatMs(longRecording.durationMs))

        viewModel.selectVideoForPreview(longRecording)
        assertEquals(longRecording.uri, viewModel.clipPlayer.loadedSourceUri.value)
        assertNotNull(viewModel.clipPlayer.exoPlayer.currentMediaItem)
        assertEquals(
            longRecording.uri,
            viewModel.clipPlayer.exoPlayer.currentMediaItem?.localConfiguration?.uri.toString()
        )

        // Verify seek scrubbing on long video updates currentPositionMs safely
        viewModel.clipPlayer.onScrubStart()
        viewModel.clipPlayer.onScrubProgress(3_600_000L)
        viewModel.clipPlayer.onScrubEnd(3_600_000L)
        assertEquals(3_600_000L, viewModel.clipPlayer.currentPositionMs.value)

        // Clear selected video so the grid items appear inside the viewport for filtering test
        viewModel.clearSelectedVideo()

        composeTestRule.setContent {
            ClipFarmTheme {
                ImportScreen(viewModel = viewModel)
            }
        }

        // Wait for ViewModel init loadDeviceVideos() to finish so it doesn't overwrite our injected list
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            Thread.sleep(20)
            !viewModel.isLoadingVideos.value
        }

        // Inject short and long videos for filtering check
        val field = MainViewModel::class.java.getDeclaredField("_deviceVideos").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val stateFlow = field.get(viewModel) as kotlinx.coroutines.flow.MutableStateFlow<List<DeviceVideo>>
        composeTestRule.runOnUiThread {
            stateFlow.value = listOf(shortClip, longRecording)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("video_item_101").assertExists()
        composeTestRule.onNodeWithTag("video_item_202").assertExists()
        composeTestRule.onNodeWithText("1:30:25").assertExists()

        composeTestRule.onNodeWithTag("filter_long_videos_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("video_item_101").assertDoesNotExist()
        composeTestRule.onNodeWithTag("video_item_202").assertExists()
    }
}
