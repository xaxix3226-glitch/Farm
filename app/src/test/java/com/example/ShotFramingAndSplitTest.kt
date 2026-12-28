package com.example

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.layout.CameraCutDetector
import com.example.domain.layout.ShotFramingMath
import com.example.domain.model.CropMovePoint
import com.example.domain.model.FramingShot
import com.example.domain.model.PauseCutEdit
import com.example.domain.model.ShotCrop
import com.example.domain.model.ShotFramingPlan
import com.example.domain.model.ShotSplitConfig
import com.example.domain.model.ShotSplitMode
import com.example.domain.model.SplitHalfFraming
import com.example.domain.model.SplitSecondSourceMode
import com.example.domain.model.computeClipSettingsHash
import com.example.ui.MainViewModel
import com.example.ui.screens.LayoutScreen
import com.example.ui.theme.ClipFarmTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
@Config(sdk = [36])
class ShotFramingAndSplitTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setup() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        try {
            WorkManager.getInstance(app)
        } catch (_: IllegalStateException) {
            WorkManager.initialize(app, Configuration.Builder().build())
        }
    }

    private fun prepareViewModel(durationMs: Long = 20_000L): MainViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MainViewModel(app)
        val video = DeviceVideo(
            id = 707L,
            uri = "content://media/external/video/media/707",
            title = "Two Camera Talk",
            durationMs = durationMs,
            width = 1920,
            height = 1080
        )
        vm.selectVideoForPreview(video)
        vm.openSelectedVideoInEditor()
        return vm
    }

    @Test
    fun shotFramingMath_cropWindowStays9by16AndClampedInsideSourceBounds() {
        val rect = ShotFramingMath.computeCropWindowRect(
            crop = ShotCrop(centerX = 0.0f, centerY = 1.0f, zoom = 1.0f),
            srcW = 1920,
            srcH = 1080
        )
        assertEquals(0f, rect.left, 0.001f)
        assertEquals(0f, rect.top, 0.001f)
        assertEquals(1f, rect.bottom, 0.001f)
        val pixelAspect = (rect.width * 1920f) / (rect.height * 1080f)
        assertEquals(9f / 16f, pixelAspect, 0.005f)

        val zoomed = ShotFramingMath.computeCropWindowRect(
            crop = ShotCrop(centerX = 0.99f, centerY = 0.99f, zoom = 2.0f),
            srcW = 1920,
            srcH = 1080
        )
        assertTrue(zoomed.right <= 1.0001f)
        assertTrue(zoomed.bottom <= 1.0001f)
        assertEquals(rect.width * 0.5f, zoomed.width, 0.002f)
        assertEquals(rect.height * 0.5f, zoomed.height, 0.002f)
    }

    @Test
    fun shotFramingMath_movePointsGlideSmoothlyAndKeepZoomConstant() {
        val shot = FramingShot(
            id = "s1",
            startMs = 0L,
            endMs = 10_000L,
            crop = ShotCrop(centerX = 0.25f, centerY = 0.5f, zoom = 1.8f),
            movePoints = listOf(
                CropMovePoint(id = "mp1", timeMs = 4_000L, centerX = 0.75f, centerY = 0.5f)
            )
        )
        val atStart = ShotFramingMath.resolveInterpolatedCrop(shot, 0L)
        val atMid = ShotFramingMath.resolveInterpolatedCrop(shot, 2_000L)
        val atEnd = ShotFramingMath.resolveInterpolatedCrop(shot, 4_000L)
        val afterEnd = ShotFramingMath.resolveInterpolatedCrop(shot, 8_000L)

        assertEquals(0.25f, atStart.centerX, 0.001f)
        assertEquals(0.50f, atMid.centerX, 0.001f)
        assertEquals(0.75f, atEnd.centerX, 0.001f)
        assertEquals(0.75f, afterEnd.centerX, 0.001f)
        // Zoom must stay unchanged across the entire glide
        assertEquals(1.8f, atStart.zoom, 0.0001f)
        assertEquals(1.8f, atMid.zoom, 0.0001f)
        assertEquals(1.8f, atEnd.zoom, 0.0001f)
        assertEquals(1.8f, afterEnd.zoom, 0.0001f)
    }

    @Test
    fun shotFramingMath_splitShotInheritsPreviousCropAndApplyDetectedCutsPreservesManual() {
        val basePlan = ShotFramingPlan(
            shots = listOf(
                FramingShot(
                    id = "shot_0",
                    startMs = 0L,
                    endMs = 10_000L,
                    crop = ShotCrop(centerX = 0.35f, centerY = 0.48f, zoom = 1.5f)
                )
            )
        )
        val afterManual = ShotFramingMath.splitShotAt(basePlan, 5_000L, 10_000L)
        assertEquals(2, afterManual.shots.size)
        assertTrue(afterManual.shots[1].isManualCut)
        assertEquals(0.35f, afterManual.shots[1].crop.centerX, 0.001f)
        assertEquals(1.5f, afterManual.shots[1].crop.zoom, 0.001f)

        val afterDetect = ShotFramingMath.applyDetectedCuts(afterManual, listOf(2_500L), 10_000L)
        assertEquals(3, afterDetect.shots.size)
        assertTrue(afterDetect.cutDetectionRan)
        assertEquals(2_500L, afterDetect.shots[1].startMs)
        assertEquals(5_000L, afterDetect.shots[2].startMs)
        assertTrue(afterDetect.shots[2].isManualCut)
    }

    @Test
    fun shotFramingMath_secondaryTimestampAccountsForTrimsAndPauseCuts() {
        val shot = FramingShot(id = "s1", startMs = 1_000L, endMs = 12_000L)
        val pauseCuts = listOf(
            PauseCutEdit(id = "p1", startMs = 3_000L, endMs = 5_000L) // 2s removed
        )
        val sameSplit = ShotSplitConfig(mode = ShotSplitMode.TOP_BOTTOM, secondSourceMode = SplitSecondSourceMode.SAME_MOMENT)
        val sameTs = ShotFramingMath.computeSecondaryTimestampMs(
            clipStartMs = 2_000L,
            shot = shot,
            split = sameSplit,
            sourceRelMs = 6_000L,
            pauseCuts = pauseCuts,
            sourceDurationMs = 30_000L
        )
        assertEquals(8_000L, sameTs)

        val otherSplit = ShotSplitConfig(
            mode = ShotSplitMode.SIDE_BY_SIDE,
            secondSourceMode = SplitSecondSourceMode.ANOTHER_MOMENT,
            secondStartMs = 15_000L
        )
        // Elapsed source from shot.startMs (1s) to 6s is 5s minus 2s pause cut = 3s edited
        val otherTs = ShotFramingMath.computeSecondaryTimestampMs(
            clipStartMs = 2_000L,
            shot = shot,
            split = otherSplit,
            sourceRelMs = 6_000L,
            pauseCuts = pauseCuts,
            sourceDurationMs = 30_000L
        )
        assertEquals(18_000L, otherTs)
    }

    @Test
    fun cameraCutDetector_detectsHardCutAndIgnoresSlowFade() {
        fun solidFrame(tMs: Long, r: Int, g: Int, b: Int): com.example.domain.layout.FrameCutSignature {
            val w = 32
            val h = 18
            val pixels = IntArray(w * h) { (0xFF shl 24) or (r shl 16) or (g shl 8) or b }
            return CameraCutDetector.buildSignatureFromPixels(tMs, pixels, w, h)
        }

        // 1. Hard cut at 4000ms (dark blue -> bright warm orange)
        val hardCutFrames = (0L..8_000L step 500L).map { t ->
            if (t < 4_000L) solidFrame(t, 15, 25, 80) else solidFrame(t, 235, 160, 40)
        }
        val detected = CameraCutDetector.detectCutsFromSignatures(hardCutFrames, minShotMs = 800L)
        assertEquals(1, detected.size)
        assertTrue(detected.first() in 3_500L..4_500L)

        // 2. Slow smooth fade from black to white -> 0 cuts detected
        val fadeFrames = (0L..8_000L step 500L).map { t ->
            val v = ((t / 8_000f) * 255f).toInt().coerceIn(0, 255)
            solidFrame(t, v, v, v)
        }
        val fadeCuts = CameraCutDetector.detectCutsFromSignatures(fadeFrames, minShotMs = 800L)
        assertTrue("Slow fade should not trigger false camera cuts", fadeCuts.isEmpty())
    }

    @Test
    fun computeClipSettingsHash_invalidatesWhenShotPlanChanges() {
        val vm = prepareViewModel()
        val job = vm.currentJob.value!!
        val clip = job.clips.first()
        val beforeHash = computeClipSettingsHash(clip, job.settings)

        val updatedClip = clip.copy(
            shotPlan = ShotFramingPlan(
                shots = listOf(
                    FramingShot(
                        id = "shot_0",
                        startMs = 0L,
                        endMs = clip.endMs - clip.startMs,
                        crop = ShotCrop(centerX = 0.3f, centerY = 0.5f, zoom = 1.6f)
                    )
                )
            )
        )
        val afterHash = computeClipSettingsHash(updatedClip, job.settings)
        assertNotEquals(beforeHash, afterHash)
    }

    @Test
    fun layoutScreen_cropTabSupportsManualCutMovePointCopyResetAndSurfacesRealError() {
        val vm = prepareViewModel()
        vm.cameraCutDetector = { _, _, _, _ ->
            throw IllegalStateException("Test decoder error: unreadable frames")
        }

        composeTestRule.setContent {
            ClipFarmTheme {
                LayoutScreen(viewModel = vm)
            }
        }

        composeTestRule.onNodeWithTag("layout_tab_crop").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("layout_crop_tray").assertIsDisplayed()
        composeTestRule.onNodeWithTag("shot_source_picker_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithTag("shot_source_picker_box").assertIsDisplayed()
        composeTestRule.onNodeWithTag("crop_zoom_out_button").assertExists()
        composeTestRule.onNodeWithTag("crop_zoom_in_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(vm.currentJob.value!!.clips.first().shotPlan!!.shots.first().crop.zoom > 1.1f)
        composeTestRule.onNodeWithTag("crop_zoom_out_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("crop_new_here_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("crop_add_move_point_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("crop_copy_from_shot_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("crop_detect_cuts_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("crop_reset_shot_button").performScrollTo().assertIsDisplayed()

        // Run cut detection -> real failure surfaced visibly, zero fake cuts invented
        composeTestRule.onNodeWithTag("crop_detect_cuts_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("layout_color_error_banner").assertIsDisplayed()
        assertTrue(vm.shotCutDetectionError.value!!.contains("Test decoder error"))
        assertEquals(1, vm.currentJob.value!!.clips.first().shotPlan!!.shots.size)

        // Add manual cut at 8s, adjust shot 1 crop, then copy from shot 1 into shot 2
        val clip = vm.currentJob.value!!.clips.first()
        vm.splitActiveShotAtCurrentTime(8_000L)
        val shotsAfterSplit = vm.currentJob.value!!.clips.first().shotPlan!!.shots
        assertEquals(2, shotsAfterSplit.size)

        vm.updateShotCrop(shotsAfterSplit[0].id, ShotCrop(centerX = 0.30f, centerY = 0.50f, zoom = 1.7f), 1_000L)
        vm.selectFramingShot(shotsAfterSplit[1].id)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("crop_copy_from_shot_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("copy_crop_source_shot_0").performClick()
        composeTestRule.waitForIdle()

        val shot1AfterCopy = vm.currentJob.value!!.clips.first().shotPlan!!.shots[1]
        assertEquals(0.30f, shot1AfterCopy.crop.centerX, 0.001f)
        assertEquals(1.7f, shot1AfterCopy.crop.zoom, 0.001f)

        // Add move point at 12s -> zoom remains 1.7x
        vm.addMovePointAtCurrentTime(shot1AfterCopy.id, 12_000L)
        val withMp = vm.currentJob.value!!.clips.first().shotPlan!!.shots[1]
        assertEquals(1, withMp.movePoints.size)
        assertEquals(1.7f, withMp.crop.zoom, 0.001f)

        // Reset restores default crop and clears move points
        composeTestRule.onNodeWithTag("crop_reset_shot_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        val afterReset = vm.currentJob.value!!.clips.first().shotPlan!!.shots[1]
        assertTrue(afterReset.crop.isDefault)
        assertTrue(afterReset.movePoints.isEmpty())
    }

    @Test
    fun layoutScreen_splitTabSupportsModesSwapResetAnotherMomentAndOffRestoresCrop() {
        val vm = prepareViewModel()
        val clip = vm.currentJob.value!!.clips.first()
        val dur = clip.endMs - clip.startMs
        vm.updateShotCrop("shot_0", ShotCrop(centerX = 0.28f, centerY = 0.5f, zoom = 1.6f), 0L)

        composeTestRule.setContent {
            ClipFarmTheme {
                LayoutScreen(viewModel = vm)
            }
        }

        composeTestRule.onNodeWithTag("layout_tab_split").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("layout_split_tray").assertIsDisplayed()
        composeTestRule.onNodeWithTag("split_mode_off").assertIsDisplayed()
        composeTestRule.onNodeWithTag("split_mode_top_bottom").assertIsDisplayed()
        composeTestRule.onNodeWithTag("split_mode_side_by_side").assertIsDisplayed()

        // Enable Top and bottom
        composeTestRule.onNodeWithTag("split_mode_top_bottom").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("shot_split_preview_container").assertIsDisplayed()
        composeTestRule.onNodeWithTag("shot_source_picker_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithTag("split_edit_first_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("split_edit_second_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("split_swap_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("split_reset_button").performScrollTo().assertIsDisplayed()

        // Switch second half source to Another moment -> start-time picker appears
        composeTestRule.onNodeWithTag("split_source_another_moment").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("split_another_moment_controls").assertIsDisplayed()
        composeTestRule.onNodeWithTag("split_second_plus_1s").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            1_000L,
            vm.currentJob.value!!.clips.first().shotPlan!!.shots.first().split!!.secondStartMs
        )

        // Swap flips swapped flag
        composeTestRule.onNodeWithTag("split_swap_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(vm.currentJob.value!!.clips.first().shotPlan!!.shots.first().split!!.swapped)

        // Reset restores both halves & swapped=false
        val shotId = vm.currentJob.value!!.clips.first().shotPlan!!.shots.first().id
        vm.updateShotSplitHalf(shotId, true, SplitHalfFraming(centerX = 0.2f, centerY = 0.4f, zoom = 2.0f))
        composeTestRule.onNodeWithTag("split_reset_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        val splitAfterReset = vm.currentJob.value!!.clips.first().shotPlan!!.shots.first().split!!
        assertFalse(splitAfterReset.swapped)
        assertTrue(splitAfterReset.halfA.isDefault)
        assertTrue(splitAfterReset.halfB.isDefault)

        // Switching Split to Off restores the shot's saved 9:16 crop intact
        composeTestRule.onNodeWithTag("split_mode_off").performClick()
        composeTestRule.waitForIdle()
        val shotAfterOff = vm.currentJob.value!!.clips.first().shotPlan!!.shots.first()
        assertEquals(ShotSplitMode.OFF, shotAfterOff.split!!.mode)
        assertEquals(0.28f, shotAfterOff.crop.centerX, 0.001f)
        assertEquals(1.6f, shotAfterOff.crop.zoom, 0.001f)
        assertTrue(dur > 0L)
        composeTestRule.onAllNodesWithTag("split_another_moment_controls").assertCountEquals(0)

        // Secondary preview player (when initialized) stays strictly muted (volume == 0f)
        vm.clipPlayer.secondaryExoPlayerOrNull?.let { sec ->
            assertEquals(0f, sec.volume, 0.0001f)
        }
    }
}
