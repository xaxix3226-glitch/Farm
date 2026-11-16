package com.example

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import com.example.ui.MainViewModel
import com.example.ui.screens.ImportScreen
import com.example.ui.theme.ClipFarmTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class GalleryPickerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun manifest_omitsBroadReadStoragePermissions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        @Suppress("DEPRECATION")
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val permissions = pkgInfo.requestedPermissions?.toSet() ?: emptySet()
        assertFalse(permissions.contains("android.permission.READ_MEDIA_VIDEO"))
        assertFalse(permissions.contains("android.permission.READ_EXTERNAL_STORAGE"))
    }

    @Test
    fun galleryActivityResultLauncher_selectsVideoUriAndShowsPreviewCard() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val tempVideo = File(app.cacheDir, "picked_gallery_sample.mp4").apply {
            writeBytes(ByteArray(2048) { 0x1 })
        }
        val expectedUri = Uri.fromFile(tempVideo)

        val viewModel = MainViewModel(app)
        var launchedContract: ActivityResultContract<*, *>? = null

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

        composeTestRule.onNodeWithTag("import_video_button").performClick()
        composeTestRule.waitForIdle()

        assertNotNull("ActivityResultLauncher should have been launched", launchedContract)
        assertTrue(
            launchedContract is ActivityResultContracts.PickVisualMedia ||
                launchedContract is ActivityResultContracts.OpenDocument
        )

        composeTestRule.waitUntil(timeoutMillis = 10_000) {
            Thread.sleep(25)
            viewModel.selectedImportVideo.value?.uri == expectedUri.toString() ||
                viewModel.paritySavedMessage.value != null
        }

        assertEquals(
            "Error message: ${viewModel.paritySavedMessage.value}",
            expectedUri.toString(),
            viewModel.selectedImportVideo.value?.uri
        )
        assertTrue(viewModel.deviceVideos.value.any { it.uri == expectedUri.toString() })
        composeTestRule.onNodeWithTag("selected_video_thumbnail_preview").assertExists()
        composeTestRule.onNodeWithTag("open_in_editor_button").assertExists()

        tempVideo.delete()
    }
}
