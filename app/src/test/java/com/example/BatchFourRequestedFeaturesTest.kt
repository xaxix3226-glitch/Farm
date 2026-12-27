package com.example

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.media3.effect.RgbMatrix
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.data.repository.FindClipsRepository
import com.example.data.repository.JobRepository
import com.example.domain.GeminiModels
import com.example.domain.findclips.ClipCountOption
import com.example.domain.findclips.ClipLengthOption
import com.example.domain.findclips.FindClipsJobRecord
import com.example.domain.findclips.FindClipsMomentAnalyzer
import com.example.domain.findclips.TranscriptChunkWindow
import com.example.domain.model.ColorAdjustments
import com.example.domain.model.Word
import com.example.export.ColorEffectFactory
import com.example.ui.MainViewModel
import com.example.ui.screens.FindClipsStartScreen
import com.example.ui.screens.LayoutScreen
import com.example.ui.screens.SettingsDiagnosticsScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import com.example.util.InMemoryKeyStorageBackend
import com.example.util.SecureApiKeyStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.After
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
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BatchFourRequestedFeaturesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private val trackedViewModels = mutableListOf<MainViewModel>()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun createTrackedViewModel(): MainViewModel {
        return MainViewModel(app, SecureApiKeyStore(InMemoryKeyStorageBackend())).also {
            trackedViewModels.add(it)
        }
    }

    private fun clearViewModel(vm: MainViewModel) {
        runCatching {
            vm.flushPersistenceSync()
            val clearMethod = MainViewModel::class.java.getDeclaredMethod("onCleared")
            clearMethod.isAccessible = true
            clearMethod.invoke(vm)
        }
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        TestWorkManagerHelper.reinitializeForTest(app)
        AppErrorReporter.init(app)
        AppErrorReporter.clearAll()
        GeminiModels.resetLastSucceededModel()
        File(app.filesDir, "last_job.json").delete()
        File(app.filesDir, "projects.json").delete()
        File(app.filesDir, "find_clips_state.json").delete()
        File(app.filesDir, "find_clips_diagnostics.json").delete()
        app.getSharedPreferences("clipfarm_settings", Context.MODE_PRIVATE).edit().clear().commit()
        FindClipsRepository(app).apply {
            resetToIdle()
            clearDiagnostics()
        }

        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        val network = cm.activeNetwork
        if (network != null) {
            val caps = ShadowNetworkCapabilities.newInstance()
            val shadowCaps = Shadows.shadowOf(caps)
            shadowCaps.addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowCm.setNetworkCapabilities(network, caps)
        }
        shadowCm.setDefaultNetworkActive(true)
    }

    @After
    fun tearDown() {
        trackedViewModels.forEach { clearViewModel(it) }
        trackedViewModels.clear()
        GeminiModels.resetLastSucceededModel()
        WorkManager.getInstance(app).cancelAllWork()
    }

    @Test
    fun clipLengthOption_hasShortAndMediumOnly_mapsLegacyJson_andSupportsMultiSelectPromptRange() {
        assertEquals(listOf(ClipLengthOption.SHORT, ClipLengthOption.MEDIUM), ClipLengthOption.entries)
        assertEquals("Short", ClipLengthOption.SHORT.label)
        assertEquals(10, ClipLengthOption.SHORT.minSec)
        assertEquals(20, ClipLengthOption.SHORT.maxSec)
        assertEquals("Medium", ClipLengthOption.MEDIUM.label)
        assertEquals(20, ClipLengthOption.MEDIUM.minSec)
        assertEquals(40, ClipLengthOption.MEDIUM.maxSec)

        // Legacy saved projects must decode without crashing
        val legacyShort = json.decodeFromString<FindClipsJobRecord>(
            """{"jobId":"old1","clipLength":"SHORT_15_30"}"""
        )
        assertEquals(ClipLengthOption.SHORT, legacyShort.clipLength)
        assertEquals(setOf(ClipLengthOption.SHORT), legacyShort.resolvedClipLengths())

        val legacyMedium = json.decodeFromString<FindClipsJobRecord>(
            """{"jobId":"old2","clipLength":"MEDIUM_30_60"}"""
        )
        assertEquals(ClipLengthOption.MEDIUM, legacyMedium.clipLength)

        val legacyLong = json.decodeFromString<FindClipsJobRecord>(
            """{"jobId":"old3","clipLength":"LONG_60_90"}"""
        )
        assertEquals(ClipLengthOption.MEDIUM, legacyLong.clipLength)

        val legacyMulti = json.decodeFromString<FindClipsJobRecord>(
            """{"jobId":"old4","clipLength":"LONG_60_90","clipLengths":["SHORT_15_30","LONG_60_90"]}"""
        )
        assertEquals(setOf(ClipLengthOption.SHORT, ClipLengthOption.MEDIUM), legacyMulti.resolvedClipLengths())

        // UI multi-select: always >= 1 selected; selecting both passes 10-40s into buildPromptPayload
        val vm = createTrackedViewModel()
        composeTestRule.setContent {
            ClipFarmTheme {
                FindClipsStartScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Short").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Medium").performScrollTo().assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText("Long").fetchSemanticsNodes().isEmpty())

        // Default is MEDIUM; trying to tap MEDIUM when it's the only one keeps MEDIUM selected
        composeTestRule.onNodeWithTag("find_clips_length_medium").performScrollTo().performClick()
        assertEquals(setOf(ClipLengthOption.SHORT, ClipLengthOption.MEDIUM).let { setOf(ClipLengthOption.MEDIUM) }, vm.findClipsLengths.value)

        // Tap SHORT -> both SHORT and MEDIUM are selected
        composeTestRule.onNodeWithTag("find_clips_length_short").performScrollTo().performClick()
        assertEquals(setOf(ClipLengthOption.SHORT, ClipLengthOption.MEDIUM), vm.findClipsLengths.value)

        // Prompt receives 10-40 seconds when both are selected
        val analyzer = FindClipsMomentAnalyzer()
        val chunk = TranscriptChunkWindow(
            chunkIndex = 0,
            startMs = 0L,
            endMs = 60_000L,
            words = listOf(Word("Watch", 0L, 400L), Word("this", 500L, 900L))
        )
        val bothText = analyzer.buildPromptPayload(
            chunk = chunk,
            targetClipCount = 4,
            clipLengths = vm.findClipsLengths.value,
            totalChunks = 1
        ).getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")

        assertTrue(bothText.contains("10-40 seconds long"))
        assertTrue(bothText.contains("near 10-40 seconds duration"))
    }

    @Test
    fun findClipsMomentAnalyzer_promptUsesReelsTikTokShortsHookQualities_andPreservesJsonSchema() {
        val analyzer = FindClipsMomentAnalyzer()
        val chunk = TranscriptChunkWindow(
            chunkIndex = 0,
            startMs = 0L,
            endMs = 90_000L,
            words = listOf(
                Word("Here", 1_000L, 1_300L),
                Word("is", 1_350L, 1_500L),
                Word("why", 1_550L, 1_900L)
            )
        )
        val prompt = analyzer.buildPromptPayload(
            chunk = chunk,
            targetClipCount = 3,
            clipLengths = setOf(ClipLengthOption.SHORT),
            totalChunks = 1
        ).getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")

        val firstLine = prompt.lines().first()
        assertTrue(firstLine.contains("TikTok"))
        assertTrue(firstLine.contains("YouTube Shorts"))
        assertTrue(firstLine.contains("Instagram Reels"))
        assertTrue(firstLine.contains("hold a viewer's attention"))

        assertTrue(prompt.contains("Return ONLY valid JSON with no markdown matching:"))
        assertTrue(prompt.contains("\"clips\": ["))
        assertTrue(prompt.contains("\"startMs\": 12400"))
        assertTrue(prompt.contains("\"endMs\": 48200"))
        assertTrue(prompt.contains("\"score\": 92"))
        assertTrue(prompt.contains("\"hookIdeas\": ["))
        assertTrue(prompt.contains("\"reason\":"))
        assertTrue(prompt.contains("5. reason must be a single concise sentence naming which of those qualities"))
        assertTrue(prompt.contains("7. Prefer moments that open with a strong hook in the first 3 seconds, make sense with no outside context, have a clear emotional or surprising peak, and end on a payoff or punchline."))
    }

    @Test
    fun diagnosticsScreen_showsLastFindClipsRawRepliesAndMomentChanges_andCopyButtonWorks() = runBlocking {
        val rawReplyJson = """
            {
              "clips": [
                {"startMs": 500, "endMs": 25000, "hookIdeas": ["Hook A", "Hook B", "Hook C"], "reason": "Opens with strong hook"},
                {"startMs": 500, "endMs": 19500, "score": 70, "hookIdeas": ["Dup Hook", "Alt 2", "Alt 3"], "reason": "Clear emotional peak"}
              ]
            }
        """.trimIndent()
        val wrappedBody = """{"candidates":[{"content":{"parts":[{"text":${JSONObject.quote(rawReplyJson)}}]}}]}"""
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(wrappedBody.toResponseBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            })
            .build()

        val words = listOf(
            Word("Opening", 1_000L, 1_400L),
            Word("hook", 1_500L, 1_900L),
            Word("payoff", 19_000L, 19_800L)
        )
        val repo = FindClipsRepository(app)
        val analyzer = FindClipsMomentAnalyzer(httpClient = client)
        var capturedDiagId = ""
        val picks = analyzer.findMoments(
            words = words,
            videoUri = "content://video/55",
            totalDurationMs = 20_000L,
            clipCount = ClipCountOption.FIVE,
            clipLengths = setOf(ClipLengthOption.SHORT),
            apiKey = "AIzaSyDiagTestKey123",
            onDiagnosticsUpdated = { diag ->
                val enriched = diag.copy(jobId = "fc_diag_1", videoName = "podcast_diag.mp4")
                capturedDiagId = enriched.jobId
                repo.saveDiagnostics(enriched)
            }
        )
        assertEquals(1, picks.size)
        assertEquals("fc_diag_1", capturedDiagId)

        val savedDiag = repo.currentDiagnostics()
        assertNotNull(savedDiag)
        assertEquals(1, savedDiag!!.chunkReplies.size)
        assertTrue(savedDiag.chunkReplies[0].rawReply.contains("Opens with strong hook"))
        assertTrue(savedDiag.momentAdjustments.any { it.kind == "Timestamps clamped" })
        assertTrue(savedDiag.momentAdjustments.any { it.kind == "Score missing and defaulted" })
        assertTrue(savedDiag.momentAdjustments.any { it.kind == "Removed as duplicate" })

        val vm = createTrackedViewModel()
        composeTestRule.setContent {
            ClipFarmTheme {
                SettingsDiagnosticsScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("diagnostics_find_clips_section").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Last Find Clips run").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("diagnostics_find_clips_chunk_0").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("diagnostics_find_clips_adjustments").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("diagnostics_copy_find_clips_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copied = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue(copied.contains("Opens with strong hook"))
        assertTrue(copied.contains("Timestamps clamped"))
        assertTrue(copied.contains("Score missing and defaulted"))
        assertTrue(copied.contains("Removed as duplicate"))
    }

    @Test
    fun layoutScreen_colorSection_updatesPreviewEffects_factoryForExport_resets_andPersistsWithApplyToAll() {
        val vm = createTrackedViewModel()
        val video = DeviceVideo(
            id = 404L,
            uri = "content://media/external/video/media/404",
            title = "Color Clip",
            durationMs = 20_000L,
            width = 1920,
            height = 1080
        )
        vm.selectVideoForPreview(video)
        vm.openSelectedVideoInEditor()
        val firstClipId = vm.currentJob.value!!.clips.first().id
        vm.duplicateClip(firstClipId)
        val secondClipId = vm.currentJob.value!!.clips[1].id
        vm.setActiveClip(firstClipId)

        composeTestRule.setContent {
            ClipFarmTheme {
                LayoutScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("layout_tab_color").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("layout_color_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("layout_color_reset_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("layout_color_brightness_slider").assertIsDisplayed()

        composeTestRule.onNodeWithTag("color_chip_contrast").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("layout_color_contrast_slider").assertIsDisplayed()

        composeTestRule.onNodeWithTag("color_chip_saturation").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("layout_color_saturation_slider").assertIsDisplayed()

        composeTestRule.onNodeWithTag("color_chip_temperature").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("layout_color_warmth_slider").assertIsDisplayed()

        composeTestRule.onNodeWithTag("color_chip_tint").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("layout_color_tint_slider").assertIsDisplayed()

        val customColor = ColorAdjustments(
            brightness = 0.25f,
            contrast = -0.15f,
            saturation = 0.40f,
            warmth = 0.30f
        )
        vm.updateActiveColorAdjustments { customColor }
        composeTestRule.waitForIdle()

        // Preview uses TextureView hardware layer ColorMatrix (no ExoPlayer color effect); export factory uses ONE RgbMatrix
        assertTrue(vm.clipPlayer.activeVideoEffects.value.isEmpty())
        val exportEffects = ColorEffectFactory.buildVideoEffects(customColor)
        assertEquals(1, exportEffects.size)
        assertTrue(exportEffects[0] is RgbMatrix)
        assertTrue(ColorEffectFactory.buildVideoEffects(ColorAdjustments()).isEmpty())

        // Check persistence in JobRepository
        vm.flushPersistenceSync()
        val persisted = JobRepository(app).findPersistedJobById(vm.currentJob.value!!.id)
        assertNotNull(persisted)
        assertEquals(customColor, persisted!!.settings.colorAdjustments)

        // Reset button restores neutral defaults and clears active effects
        composeTestRule.onNodeWithTag("layout_color_reset_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(vm.currentJob.value!!.settings.colorAdjustments.isDefault)
        assertTrue(vm.clipPlayer.activeVideoEffects.value.isEmpty())

        // Apply to all clips OFF isolates per-clip ColorAdjustments
        vm.toggleLayoutApplyToAllClips(false)
        composeTestRule.waitForIdle()
        val clip1Color = ColorAdjustments(brightness = 0.2f, contrast = 0.1f, saturation = -0.2f, warmth = 0.5f)
        vm.updateActiveColorAdjustments { clip1Color }
        composeTestRule.waitForIdle()

        val afterPerClip = vm.currentJob.value!!
        assertEquals(clip1Color, afterPerClip.clips.first { it.id == firstClipId }.colorOverride)
        assertNull(afterPerClip.clips.first { it.id == secondClipId }.colorOverride)

        // Switching to Clip 2 clears active preview color effects since Clip 2 has no override
        vm.setActiveClip(secondClipId)
        vm.applyCurrentLayoutEffect()
        assertTrue(vm.clipPlayer.activeVideoEffects.value.isEmpty())

        // Switching back to Clip 1 and toggling Apply to all ON promotes Clip 1 color across all clips
        vm.setActiveClip(firstClipId)
        vm.toggleLayoutApplyToAllClips(true)
        val afterApplyAll = vm.currentJob.value!!
        assertEquals(clip1Color, afterApplyAll.settings.colorAdjustments)
        assertTrue(afterApplyAll.clips.all { it.colorOverride == null })
    }
}
