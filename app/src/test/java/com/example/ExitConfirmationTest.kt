package com.example

import android.app.Application
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.model.WizardStep
import com.example.ui.ClipFarmApp
import com.example.ui.MainViewModel
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import java.io.File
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
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class ExitConfirmationTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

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
    fun leaveWizardWithOpenProject_showsDialogAndSupportsKeepSaveAndDiscard() {
        val viewModel = MainViewModel(app)
        viewModel.selectVideoForPreview(
            DeviceVideo(
                id = 888L,
                uri = "file:///nonexistent_exit_test.mp4",
                title = "Exit Dialog Clip",
                durationMs = 60_000L,
                width = 1920,
                height = 1080,
                frameRate = 30f
            )
        )
        viewModel.openSelectedVideoInEditor()
        val openedJobId = viewModel.currentJob.value!!.id

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()
        assertFalse(viewModel.isHomeOpen.value)
        assertEquals(WizardStep.CUT, viewModel.currentStep.value)

        // 1. Tap close (X) -> "Leave this project?" dialog appears
        composeTestRule.onNodeWithTag("wizard_close_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("leave_project_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Leave this project?").assertIsDisplayed()

        // 2. "Keep editing" dismisses dialog and keeps wizard open
        composeTestRule.onNodeWithTag("leave_project_keep_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("leave_project_dialog").assertDoesNotExist()
        assertFalse(viewModel.isHomeOpen.value)

        // 3. Navigate back to Import step, then tap top-bar back arrow -> shows same dialog
        composeTestRule.runOnUiThread { viewModel.goToStep(WizardStep.IMPORT) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wizard_topbar_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("leave_project_dialog").assertIsDisplayed()

        // Dismiss via "Keep editing", then trigger system Back on Import step -> shows same dialog
        composeTestRule.onNodeWithTag("leave_project_keep_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("leave_project_dialog").assertIsDisplayed()

        // 4. "Save & go home" saves project and returns to Home
        composeTestRule.onNodeWithTag("leave_project_save_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(viewModel.isHomeOpen.value)
        assertNotNull(viewModel.recentProjects.value.find { it.id == openedJobId })

        // Re-open the saved project and test "Discard" -> second confirm -> deletes project & returns Home
        composeTestRule.runOnUiThread { viewModel.resumeProjectFromHome(openedJobId) }
        composeTestRule.waitForIdle()
        assertFalse(viewModel.isHomeOpen.value)

        composeTestRule.onNodeWithTag("wizard_close_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("leave_project_discard_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("confirm_discard_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("This deletes all your edits").assertIsDisplayed()
        composeTestRule.onNodeWithTag("confirm_discard_button").performClick()
        composeTestRule.waitForIdle()

        assertTrue(viewModel.isHomeOpen.value)
        assertNull(viewModel.recentProjects.value.find { it.id == openedJobId })
    }

    @Test
    fun leaveWizardWithoutOpenProject_doesNotShowLeaveDialog() {
        val viewModel = MainViewModel(app)
        viewModel.startNewVideoFromHome()
        assertNull(viewModel.currentJob.value)
        assertEquals(WizardStep.IMPORT, viewModel.currentStep.value)

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Close goes straight home without showing dialog
        composeTestRule.onNodeWithTag("wizard_close_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("leave_project_dialog").assertDoesNotExist()
        assertTrue(viewModel.isHomeOpen.value)

        // System back on Import when no job is open also goes straight home without dialog
        composeTestRule.runOnUiThread { viewModel.startNewVideoFromHome() }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("leave_project_dialog").assertDoesNotExist()
        assertTrue(viewModel.isHomeOpen.value)
    }
}
