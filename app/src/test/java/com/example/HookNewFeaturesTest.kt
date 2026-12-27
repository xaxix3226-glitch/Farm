package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.GeminiAnalysisOutcome
import com.example.domain.caption.GeminiClipAnalyzer
import com.example.domain.caption.HookTitleRenderer
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.CaptionSettings
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.GeminiClipAnalysis
import com.example.domain.model.HookPositionPreset
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.export.CaptionBitmapOverlay
import com.example.ui.MainViewModel
import com.example.ui.screens.HookScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HookNewFeaturesTest {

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

    private fun sampleWords(): List<Word> = listOf(
        Word("The", 100L, 400L),
        Word("lawyer", 450L, 800L),
        Word("walked", 850L, 1200L),
        Word("free", 1250L, 1600L),
        Word("after", 1650L, 2000L),
        Word("fourteen", 2050L, 2500L),
        Word("years", 2550L, 3000L)
    )

    private fun prepareViewModel(durationMs: Long = 14_000L): MainViewModel {
        val vm = MainViewModel(app)
        val video = DeviceVideo(
            id = 123L,
            uri = "file:///tmp/hook_features_test.mp4",
            title = "Hook Features Test",
            durationMs = durationMs,
            width = 1080,
            height = 1920,
            sizeBytes = 4096L,
            dateAdded = 1000L
        )
        vm.selectVideo(video)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val job = vm.currentJob.value!!
        val clip0 = job.clips.first()
        val hash = JobDependencyMap.computeTranscriptHash(job.sourceUri, clip0, job.settings)
        val updatedClip = clip0.copy(
            startMs = 0L,
            endMs = durationMs,
            words = sampleWords(),
            transcriptHash = hash,
            geminiAnalysis = GeminiClipAnalysis(
                status = GeminiAnalysisStatus.READY,
                hooks = listOf(
                    "Facing the death penalty and walked free",
                    "How he beat a murder charge",
                    "Fourteen years behind bars ended today"
                ),
                analyzedTranscriptHash = hash
            ),
            hookTitle = HookTitle(
                text = "Facing the death penalty and walked free",
                enabled = true,
                durationMode = HookTitleDuration.FirstSeconds(6),
                durationSec = 6f,
                startSec = 0f,
                useCustomStyling = true
            )
        )
        vm.jobRepository.updateJobAndPersistImmediately(
            job.copy(clips = listOf(updatedClip), activeClipId = clip0.id, currentStepId = WizardStep.HOOK.id)
        )
        vm.goToStep(WizardStep.HOOK)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        return vm
    }

    @Test
    fun hookStyleControls_removesGradientsOpacityRadiusRotationDuration_andSwitchesContrastOnNoneWhiteBlack() {
        val vm = prepareViewModel()
        composeTestRule.setContent {
            ClipFarmTheme {
                HookScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // Open Style tool from the side rail
        composeTestRule.onNodeWithTag("hook_rail_style").performClick()
        composeTestRule.waitForIdle()

        // Verify removed controls do not exist
        composeTestRule.onNodeWithTag("hook_duration_slider").assertDoesNotExist()
        composeTestRule.onNodeWithTag("hook_opacity_slider").assertDoesNotExist()
        composeTestRule.onNodeWithTag("hook_rotation_slider").assertDoesNotExist()
        composeTestRule.onNodeWithTag("hook_box_radius_slider").assertDoesNotExist()
        composeTestRule.onNodeWithTag("hook_box_enabled_toggle").assertDoesNotExist()
        composeTestRule.onNodeWithTag("hook_box_custom_color_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("hook_box_gradient_end_color_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("hook_text_gradient_end_color_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("hook_text_gradient_sun").assertDoesNotExist()
        composeTestRule.onNodeWithTag("hook_box_preset_crimson").assertDoesNotExist()

        // White box while text is white -> auto switches text color to black (0xFF0D0E11L)
        composeTestRule.onNodeWithTag("hook_box_white_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        var hook = vm.currentJob.value!!.clips.first().hookTitle
        assertTrue(hook.boxEnabled)
        assertEquals(0xFFFFFFFFL, hook.boxColor)
        assertEquals(0xFF0D0E11L, hook.textColor)

        // Clicking white text swatch (idx 0) while White box is selected keeps readable dark text
        composeTestRule.onNodeWithTag("hook_text_color_swatch_0").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        hook = vm.currentJob.value!!.clips.first().hookTitle
        assertEquals(0xFF0D0E11L, hook.textColor)

        // Black box while text is dark -> auto switches text color to white (0xFFFFFFFFL)
        composeTestRule.onNodeWithTag("hook_box_black_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        hook = vm.currentJob.value!!.clips.first().hookTitle
        assertTrue(hook.boxEnabled)
        assertEquals(0xFF0D0E11L, hook.boxColor)
        assertEquals(0xFFFFFFFFL, hook.textColor)

        // None disables box
        composeTestRule.onNodeWithTag("hook_box_none_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse(vm.currentJob.value!!.clips.first().hookTitle.boxEnabled)
    }

    @Test
    fun hookPreview_expandCollapseDoneBack_quickPlacement_andPinchTwistGestures() {
        val vm = prepareViewModel()
        composeTestRule.setContent {
            ClipFarmTheme {
                HookScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // Collapsed hint line inside Placement sub-tab and expand button exist
        composeTestRule.onNodeWithTag("hook_text_subtab_placement").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hook_gesture_hint_text").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_preview_expand_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        // Expanded mode displays top bar, chips, quick placement, hides timing card
        composeTestRule.onNodeWithTag("hook_preview_collapse_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("Place your hook").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_preview_done_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_expanded_chip_drag").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_expanded_chip_pinch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_expanded_chip_twist").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_expanded_pos_top").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_expanded_pos_middle").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_expanded_pos_bottom").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_timing_card").assertDoesNotExist()

        // Quick placement Bottom updates hook preset & positionY
        composeTestRule.onNodeWithTag("hook_expanded_pos_bottom").performClick()
        composeTestRule.waitForIdle()
        assertEquals(HookPositionPreset.BOTTOM, vm.currentJob.value!!.clips.first().hookTitle.positionPreset)

        // Two-finger pinch grows sizeScale & two-finger twist changes rotationDeg (-45..45)
        val beforeScale = vm.currentJob.value!!.clips.first().hookTitle.sizeScale
        composeTestRule.onNodeWithTag("hook_preview_drag_overlay").performTouchInput {
            pinch(
                start0 = Offset(centerX - 20f, centerY),
                end0 = Offset(centerX - 90f, centerY),
                start1 = Offset(centerX + 20f, centerY),
                end1 = Offset(centerX + 90f, centerY)
            )
        }
        composeTestRule.waitForIdle()
        assertTrue(vm.currentJob.value!!.clips.first().hookTitle.sizeScale > beforeScale)

        // Two-finger twist rotates clockwise
        composeTestRule.onNodeWithTag("hook_preview_drag_overlay").performTouchInput {
            down(0, Offset(centerX - 60f, centerY))
            down(1, Offset(centerX + 60f, centerY))
            moveTo(0, Offset(centerX, centerY - 60f))
            moveTo(1, Offset(centerX, centerY + 60f))
            up(0)
            up(1)
        }
        composeTestRule.waitForIdle()
        val rotatedDeg = vm.currentJob.value!!.clips.first().hookTitle.rotationDeg
        assertTrue("Expected non-zero twist rotation within [-45..45], got $rotatedDeg", abs(rotatedDeg) > 1f)
        assertTrue(rotatedDeg in -45f..45f)

        // Done closes expanded mode
        composeTestRule.onNodeWithTag("hook_preview_done_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hook_timing_card").assertIsDisplayed()

        // Re-expand and verify system Back closes expanded mode
        composeTestRule.onNodeWithTag("hook_preview_expand_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hook_preview_done_button").assertIsDisplayed()

        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hook_timing_card").assertIsDisplayed()
    }

    @Test
    fun hookTimingCard_dragArrowChangesLength_dragBarMovesStartSec_andWholeClipSetsWholeClip() {
        val vm = prepareViewModel(durationMs = 14_000L)
        composeTestRule.setContent {
            ClipFarmTheme {
                HookScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("hook_text_subtab_timing").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hook_timing_readout")
            .assertTextContains("0.0s - 6.0s of 14.0s")

        // Drag right-end arrow handle of green hook bar (~6/14 of track width) further right to extend duration
        composeTestRule.onNodeWithTag("hook_timing_track").performTouchInput {
            val barY = height * 0.5f
            val arrowX = width * (6f / 14f)
            down(Offset(arrowX, barY))
            moveBy(Offset(width * 0.25f, 0f))
            up()
        }
        composeTestRule.waitForIdle()
        val extendedDur = vm.currentJob.value!!.clips.first().hookTitle.durationSec ?: 0f
        assertTrue("Expected duration > 6.5s after dragging right handle, got $extendedDur", extendedDur > 6.5f)
        assertEquals(0f, vm.currentJob.value!!.clips.first().hookTitle.startSec, 0.2f)

        // Drag bar body right to shift startSec forward
        composeTestRule.onNodeWithTag("hook_timing_track").performTouchInput {
            val barY = height * 0.5f
            val bodyX = width * 0.15f
            down(Offset(bodyX, barY))
            moveBy(Offset(width * 0.20f, 0f))
            up()
        }
        composeTestRule.waitForIdle()
        val shiftedStart = vm.currentJob.value!!.clips.first().hookTitle.startSec
        assertTrue("Expected startSec > 1.0s after dragging bar, got $shiftedStart", shiftedStart > 1.0f)

        // Whole clip button sets WholeClip and startSec = 0f -> 0.0s - 14.0s of 14.0s
        composeTestRule.onNodeWithTag("hook_whole_clip_button").performClick()
        composeTestRule.waitForIdle()
        val wholeHook = vm.currentJob.value!!.clips.first().hookTitle
        assertTrue(wholeHook.durationMode is HookTitleDuration.WholeClip)
        assertNull(wholeHook.durationSec)
        assertEquals(0f, wholeHook.startSec, 0.01f)
        composeTestRule.onNodeWithTag("hook_timing_readout").assertTextContains("0.0s - 14.0s of 14.0s")
    }

    @Test
    fun hookTitleRenderer_andExportOverlay_respectStartSec_0ToClipLength_fixedOpacity1_fixedRadius14dp_andSolidColors() {
        // Legacy JSON without startSec decodes safely with startSec = 0f and keeps legacy gradient/opacity/radius fields
        val legacyJson = """
            {
              "text":"Legacy Hook",
              "enabled":true,
              "textColor":4294963302,
              "textGradientEndColor":4294538006,
              "opacity":0.25,
              "boxEnabled":true,
              "boxColor":4280640491,
              "boxGradientEndColor":4278630100,
              "boxCornerRadiusDp":2.0,
              "durationSec":10.5,
              "useCustomStyling":true
            }
        """.trimIndent()
        val decoded = Json { ignoreUnknownKeys = true }.decodeFromString<HookTitle>(legacyJson)
        assertEquals(0f, decoded.startSec, 0.001f)
        assertEquals(0.25f, decoded.opacity, 0.001f)
        assertEquals(2.0f, decoded.boxCornerRadiusDp, 0.001f)
        assertNotNull(decoded.textGradientEndColor)
        assertNotNull(decoded.boxGradientEndColor)

        // Supports duration 0..clipLength (10.5s > old 6s cap) and startSec window
        assertTrue(HookTitleRenderer.isVisibleAt(decoded, 9_500L, 14_000L))
        assertFalse(HookTitleRenderer.isVisibleAt(decoded, 10_600L, 14_000L))

        val zeroDurHook = decoded.copy(durationSec = 0f, startSec = 2f)
        assertFalse(HookTitleRenderer.isVisibleAt(zeroDurHook, 2_000L, 14_000L))

        val timedHook = HookTitle(
            text = "Starts at three",
            enabled = true,
            startSec = 3f,
            durationSec = 8f, // 3s..11s (above old 6s cap)
            opacity = 0.2f, // must render with fixed opacity = 1.0f
            boxCornerRadiusDp = 0f, // must render with fixed 14dp corner radius
            boxEnabled = true,
            boxColor = 0xFFFFFFFFL,
            boxGradientEndColor = 0xFF000000L, // ignored
            textColor = 0xFF0D0E11L,
            textGradientEndColor = 0xFFFF0000L, // ignored
            useCustomStyling = true
        )
        assertFalse(HookTitleRenderer.isVisibleAt(timedHook, 2_900L, 14_000L))
        assertTrue(HookTitleRenderer.isVisibleAt(timedHook, 3_000L, 14_000L))
        assertTrue(HookTitleRenderer.isVisibleAt(timedHook, 10_900L, 14_000L))
        assertFalse(HookTitleRenderer.isVisibleAt(timedHook, 11_100L, 14_000L))

        // Render check: opacity 0.2f is ignored (fixed 1.0f) -> solid opaque white box pixels rendered at mid-window
        val bmp = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bounds = HookTitleRenderer.drawHookTitleAndGetBounds(
            context = app,
            canvas = canvas,
            hookTitle = timedHook,
            timeMs = 5_000L,
            frameW = 360,
            frameH = 640,
            clipDurationMs = 14_000L
        )
        assertNotNull(bounds)
        // Corner pixel outside 14dp rounded corner should stay transparent while edge center pixel is opaque white
        val topCornerPx = bmp.getPixel(bounds!!.left.toInt() + 1, bounds.top.toInt() + 1)
        val midTopPx = bmp.getPixel(bounds.centerX().toInt(), bounds.top.toInt() + 2)
        assertEquals(0, (topCornerPx ushr 24) and 0xFF)
        assertEquals(255, (midTopPx ushr 24) and 0xFF)
        bmp.recycle()

        // CaptionBitmapOverlay (used by ClipRenderEngine export) respects startSec..startSec+duration
        val overlay = CaptionBitmapOverlay(
            context = app,
            words = emptyList(),
            template = BuiltInTemplates.getById("hormozi_classic"),
            settings = CaptionSettings(enabled = false),
            frameWidth = 360,
            frameHeight = 640,
            hookTitle = timedHook,
            clipDurationMs = 14_000L
        )
        val beforeBmp = overlay.getBitmap(2_000_000L) // 2.0s < 3.0s
        assertEquals(2, beforeBmp.width) // EMPTY_TRANSPARENT_BITMAP
        val activeBmp = overlay.getBitmap(5_000_000L) // 5.0s inside [3s, 11s]
        assertEquals(360, activeBmp.width)
        val afterBmp = overlay.getBitmap(12_000_000L) // 12.0s > 11.0s
        assertEquals(2, afterBmp.width)
        overlay.release()
    }

    @Test
    fun geminiClipAnalyzer_promptChecksShortDuplicateBannedHooks_andRetriesOnceWhenUnderThree() = runBlocking {
        val analyzerPrompt = GeminiClipAnalyzer()
        val prompt = analyzerPrompt.buildAnalysisRequestJson(sampleWords(), "en")
            .getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
        assertTrue(prompt.contains(GeminiClipAnalyzer.HOOK_INSTRUCTION))
        assertTrue(prompt.contains("1) bold claim, 2) contrarian take, 3) curiosity gap"))
        assertTrue(prompt.contains("maximum 8 words each"))
        assertTrue(prompt.contains("no hashtags or emojis"))
        assertTrue(prompt.contains("You won't believe this"))
        assertTrue(prompt.contains("list of 5 objects with the fields style and text"))

        // Validation drops <3 words, >12 words, duplicates (case-insensitive), and banned filler
        val raw = """
            {
              "hooks": [
                "Too short",
                "One two three four five six seven eight nine ten eleven twelve thirteen",
                "You won't believe what the lawyer did",
                "Fourteen years behind bars ended",
                "fourteen   years behind bars ended",
                "Why did he walk free",
                "Wait until the end of this trial"
              ],
              "highlightWords": [],
              "emojis": []
            }
        """.trimIndent()
        val parsed = GeminiClipAnalyzer.parseAndValidateAnalysisJson(raw, sampleWords(), "en")
        assertEquals(
            listOf("Fourteen years behind bars ended", "Why did he walk free"),
            parsed.hooks
        )

        // Single retry when fewer than 3 valid hooks remain on first attempt
        val server = ServerSocket(0)
        val port = server.localPort
        val executor = Executors.newSingleThreadExecutor()
        val calls = AtomicInteger(0)

        val future = executor.submit {
            repeat(2) { idx ->
                server.accept().use { socket ->
                    readHttpBody(socket)
                    calls.incrementAndGet()
                    val jsonBody = if (idx == 0) {
                        org.json.JSONObject.quote(
                            """{"hooks":["Too short","Fourteen years behind bars","You won't believe this trial"],"highlightWords":[],"emojis":[]}"""
                        )
                    } else {
                        org.json.JSONObject.quote(
                            """{"hooks":["Fourteen years behind bars","Why did he walk free","How one ruling ended fourteen years"],"highlightWords":[{"wordIndex":2}],"emojis":[]}"""
                        )
                    }
                    writeHttpJson(
                        socket,
                        "HTTP/1.1 200 OK",
                        """{"candidates":[{"content":{"parts":[{"text":$jsonBody}]}}]}"""
                    )
                }
            }
        }

        try {
            val netAnalyzer = GeminiClipAnalyzer(
                endpointUrl = "http://127.0.0.1:$port/v1beta/models/gemini-2.5-flash:generateContent"
            )
            val outcome = netAnalyzer.analyzeClipTranscript(sampleWords(), "en", "AIzaTestKey")
            future.get(5, TimeUnit.SECONDS)
            assertEquals(2, calls.get())
            assertTrue(outcome is GeminiAnalysisOutcome.Success)
            val result = (outcome as GeminiAnalysisOutcome.Success).result
            assertEquals(3, result.hooks.size)
        } finally {
            server.close()
            executor.shutdownNow()
        }
    }

    private fun readHttpBody(socket: Socket): String {
        val inp = socket.getInputStream()
        val buf = ByteArray(16384)
        var total = 0
        var headerEnd = -1
        while (total < buf.size) {
            val b = inp.read()
            if (b == -1) break
            buf[total++] = b.toByte()
            if (total >= 4 &&
                buf[total - 4] == '\r'.code.toByte() &&
                buf[total - 3] == '\n'.code.toByte() &&
                buf[total - 2] == '\r'.code.toByte() &&
                buf[total - 1] == '\n'.code.toByte()
            ) {
                headerEnd = total
                break
            }
        }
        if (headerEnd <= 0) return ""
        val header = String(buf, 0, headerEnd, StandardCharsets.UTF_8)
        val len = Regex("Content-Length:\\s*(\\d+)", RegexOption.IGNORE_CASE)
            .find(header)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val body = ByteArray(len)
        var read = 0
        while (read < len) {
            val n = inp.read(body, read, len - read)
            if (n <= 0) break
            read += n
        }
        return String(body, 0, read, StandardCharsets.UTF_8)
    }

    private fun writeHttpJson(socket: Socket, status: String, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val out = socket.getOutputStream()
        out.write("$status\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
        out.write(bytes)
        out.flush()
    }
}
