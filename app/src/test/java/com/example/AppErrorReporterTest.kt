package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.domain.transcription.WhisperModelManager
import com.example.ui.components.ErrorBannerHost
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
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
class AppErrorReporterTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        AppErrorReporter.init(app)
        AppErrorReporter.clearAll()
    }

    @Test
    fun report_queuesUnreadBannersInsteadOfOverwriting_andResolveClearsMatchingSource() {
        AppErrorReporter.report("WhisperProvider", RuntimeException("Model missing"), "Model missing")
        AppErrorReporter.report("WhisperModelManager.downloadModel", RuntimeException("Timeout"), "Download timed out")
        AppErrorReporter.report("CloudTranscription", RuntimeException("401"), "API key invalid")

        val banners = AppErrorReporter.activeBanners.value
        assertEquals(3, banners.size)
        assertEquals("CloudTranscription", banners[0].source)
        assertEquals("WhisperModelManager.downloadModel", banners[1].source)
        assertEquals("WhisperProvider", banners[2].source)

        // Exact duplicate (source, message) deduplicates without growing the queue unnecessarily
        AppErrorReporter.report("WhisperProvider", RuntimeException("Model missing"), "Model missing")
        assertEquals(3, AppErrorReporter.activeBanners.value.size)
        assertEquals("WhisperProvider", AppErrorReporter.activeBanner.value?.source)

        // Resolving prefix clears only WhisperModelManager.* while keeping others
        AppErrorReporter.resolve("WhisperModelManager")
        assertEquals(2, AppErrorReporter.activeBanners.value.size)
        assertFalse(AppErrorReporter.activeBanners.value.any { it.source.startsWith("WhisperModelManager") })

        // Resolving exact source clears remaining matching banner
        AppErrorReporter.resolve("WhisperProvider")
        assertEquals(1, AppErrorReporter.activeBanners.value.size)
        assertEquals("CloudTranscription", AppErrorReporter.activeBanner.value?.source)

        AppErrorReporter.resolve("CloudTranscription")
        assertNull(AppErrorReporter.activeBanner.value)
        assertTrue(AppErrorReporter.activeBanners.value.isEmpty())
    }

    @Test
    fun errorBannerHost_showsPlusNMoreBadge_andDetailsDialogListsAllActiveBanners() {
        AppErrorReporter.report("ThumbnailRepository", RuntimeException("Decode failed"), "Could not decode thumbnail", AppErrorSeverity.WARNING)
        AppErrorReporter.report("ExportWorker", RuntimeException("Muxer error"), "Export failed: muxer error", AppErrorSeverity.ERROR)
        AppErrorReporter.report("WhisperModelManager", RuntimeException("HTTP 503"), "Model download failed", AppErrorSeverity.ERROR)

        composeTestRule.setContent {
            ClipFarmTheme {
                ErrorBannerHost()
            }
        }
        composeTestRule.waitForIdle()

        // Shows newest error with "+2 more"
        composeTestRule.onNodeWithTag("error_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("Model download failed").assertIsDisplayed()
        composeTestRule.onNodeWithTag("error_banner_more_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText("+2 more").assertIsDisplayed()

        // Open Details dialog and verify all 3 errors are listed
        composeTestRule.onNodeWithTag("error_banner_details_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("error_details_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Active Notices & Errors (3)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Model download failed").assertExists()
        composeTestRule.onNodeWithText("Export failed: muxer error").assertExists()
        composeTestRule.onNodeWithText("Could not decode thumbnail").assertExists()

        // Dismiss all clears all banners
        composeTestRule.onNodeWithTag("error_details_dismiss_all_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(AppErrorReporter.activeBanners.value.isEmpty())
    }

    @Test
    fun whisperModelManager_removingCorruptModelResolvesModelErrorBanners() {
        val manager = WhisperModelManager(app)
        val modelsDir = File(app.filesDir, "whisper_models").apply { mkdirs() }
        val corruptFile = File(modelsDir, manager.modelFast.fileName)
        corruptFile.writeBytes(ByteArray(2048) { 1 }) // wrong size -> corrupt

        AppErrorReporter.report("WhisperModelManager.downloadModel", RuntimeException("Corrupt"), "Download failed")
        AppErrorReporter.report("ExportWorker", RuntimeException("Other"), "Export failed")
        assertEquals(2, AppErrorReporter.activeBanners.value.size)

        // Checking isModelDownloaded deletes the corrupt file and resolves WhisperModelManager banners
        assertFalse(manager.isModelDownloaded(manager.modelFast.id))
        assertFalse(corruptFile.exists())
        assertEquals(1, AppErrorReporter.activeBanners.value.size)
        assertEquals("ExportWorker", AppErrorReporter.activeBanner.value?.source)
    }
}
