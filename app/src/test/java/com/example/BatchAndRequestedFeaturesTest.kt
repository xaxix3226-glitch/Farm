package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.media3.effect.RgbMatrix
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.data.repository.FindClipsRepository
import com.example.domain.findclips.FindClipsJobRecord
import com.example.domain.findclips.FindClipsJobStatus
import com.example.domain.findclips.FoundClipCandidate
import com.example.domain.findclips.FoundMomentStatus
import com.example.domain.model.Background
import com.example.domain.model.Clip
import com.example.domain.model.ColorAdjustments
import com.example.domain.model.ColorPreset
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.domain.model.HookTitleStyle
import com.example.domain.model.Job
import com.example.domain.model.Layout
import com.example.domain.model.VideoWindow
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.export.ColorEffectFactory
import com.example.export.ExportQueueRepository
import com.example.export.ExportQueueWorker
import com.example.export.QueueItemStatus
import com.example.ui.ClipFarmApp
import com.example.ui.MainViewModel
import com.example.ui.screens.BatchScreen
import com.example.ui.screens.CaptionsScreen
import com.example.ui.screens.FindClipsResultsScreen
import com.example.ui.screens.LayoutScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import com.example.util.InMemoryKeyStorageBackend
import com.example.util.SecureApiKeyStore
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class BatchAndRequestedFeaturesTest {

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

    private fun seedTwoClipJob(vm: MainViewModel, isBatch: Boolean = false): Job {
        val video = DeviceVideo(
            id = 505L,
            uri = "content://media/external/video/media/505",
            title = "Podcast_Ep_12.mp4",
            durationMs = 60_000L,
            width = 1920,
            height = 1080
        )
        vm.selectVideoForPreview(video)
        vm.openSelectedVideoInEditor()
        val job = vm.currentJob.value!!
        val c1 = Clip(
            id = "clip_1",
            title = "Clip 1",
            startMs = 1_000L,
            endMs = 15_000L,
            words = listOf(
                Word("Hello", 0L, 400L),
                Word("world!", 450L, 900L, emoji = "🔥")
            ),
            transcriptHash = "hash_1",
            hookTitle = HookTitle(enabled = true, text = "First clip hook", durationMode = HookTitleDuration.FirstSeconds(4))
        )
        val c2 = Clip(
            id = "clip_2",
            title = "Clip 2",
            startMs = 20_000L,
            endMs = 38_000L,
            words = listOf(
                Word("Second", 0L, 500L),
                Word("moment?", 550L, 1_000L)
            ),
            transcriptHash = "hash_2",
            hookTitle = HookTitle(enabled = true, text = "Second clip hook", durationMode = HookTitleDuration.WholeClip)
        )
        val updated = job.copy(
            isBatch = isBatch,
            studioApplyToAllClips = !isBatch,
            layoutApplyToAllClips = !isBatch,
            activeClipId = c1.id,
            clips = listOf(c1, c2)
        )
        vm.jobRepository.updateJobAndPersistImmediately(updated)
        return updated
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        TestWorkManagerHelper.reinitializeForTest(app)
        AppErrorReporter.init(app)
        AppErrorReporter.clearAll()
        ExportQueueRepository.clearInMemoryForTests()
        File(app.filesDir, "last_job.json").delete()
        File(app.filesDir, "projects.json").delete()
        File(app.filesDir, "find_clips_state.json").delete()
        app.getSharedPreferences("clipfarm_settings", Context.MODE_PRIVATE).edit().clear().commit()
        FindClipsRepository(app).resetToIdle()

        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        val network = cm.activeNetwork
        if (network != null) {
            val caps = ShadowNetworkCapabilities.newInstance()
            Shadows.shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            Shadows.shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowCm.setNetworkCapabilities(network, caps)
        }
        shadowCm.setDefaultNetworkActive(true)
    }

    @After
    fun tearDown() {
        trackedViewModels.forEach { clearViewModel(it) }
        trackedViewModels.clear()
        ExportQueueRepository.clearInMemoryForTests()
        WorkManager.getInstance(app).cancelAllWork()
    }

    @Test
    fun captionsScreen_emojisSwitchStartsOff_togglesViaSetEmojisEnabled_andPreservesWordEmojis() {
        val vm = createTrackedViewModel()
        seedTwoClipJob(vm, isBatch = false)
        assertFalse(vm.currentJob.value!!.settings.captionSettings.emojisEnabled)

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Emojis").assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_emojis_switch").assertIsOff()
        composeTestRule.onNodeWithTag("captions_emojis_switch").performClick()
        composeTestRule.waitForIdle()

        assertTrue(vm.currentJob.value!!.settings.captionSettings.emojisEnabled)
        composeTestRule.onNodeWithTag("captions_emojis_switch").assertIsOn()

        // Turn back off -> Gemini/word emojis stay saved so turning back on restores them
        composeTestRule.onNodeWithTag("captions_emojis_switch").performClick()
        composeTestRule.waitForIdle()
        assertFalse(vm.currentJob.value!!.settings.captionSettings.emojisEnabled)
        assertEquals("🔥", vm.currentJob.value!!.clips.first().words[1].emoji)
    }

    @Test
    fun captionsTabsContent_stylesTab_removePunctuationSwitch_togglesAndFollowsApplyToAll() {
        val vm = createTrackedViewModel()
        seedTwoClipJob(vm, isBatch = false)

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("subtab_styles").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Remove punctuation").performScrollTo().assertIsDisplayed()
        // Default template has defaultShowPunctuation = false, so Remove punctuation starts ON
        composeTestRule.onNodeWithTag("captions_remove_punctuation_switch").assertIsOn()
        composeTestRule.onNodeWithTag("captions_remove_punctuation_switch").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Follow Apply to all clips (true) -> switched to false
        assertEquals(false, vm.currentJob.value!!.settings.captionSettings.removePunctuation)
        composeTestRule.onNodeWithTag("captions_remove_punctuation_switch").assertIsOff()

        // Turn Apply to all clips OFF -> per-clip override only -> switched back to true
        vm.toggleStudioApplyToAll(false)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("captions_remove_punctuation_switch").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val jobAfter = vm.currentJob.value!!
        assertEquals(false, jobAfter.settings.captionSettings.removePunctuation)
        assertEquals(true, jobAfter.clips.first().captionStyleOverrides?.removePunctuation)
        composeTestRule.onNodeWithTag("captions_remove_punctuation_switch").assertIsOn()
    }

    @Test
    fun colorPanel_presetsSingleRgbMatrix_holdToCompare_and50msDragThrottle() {
        val vm = createTrackedViewModel()
        seedTwoClipJob(vm, isBatch = false)

        composeTestRule.setContent {
            ClipFarmTheme {
                LayoutScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // Open Color tab, then verify/scroll horizontal preset chips
        composeTestRule.onNodeWithTag("layout_tab_color").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("layout_color_brightness_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("color_preset_none").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("color_preset_vivid").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("color_preset_warm").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("color_preset_cool").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("color_preset_cinematic").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("color_preset_black_and_white").performScrollTo().assertIsDisplayed()

        // None preset => 0 effects
        composeTestRule.onNodeWithTag("color_preset_none").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(vm.clipPlayer.activeVideoEffects.value.isEmpty())
        assertTrue(ColorEffectFactory.buildVideoEffects(ColorAdjustments()).isEmpty())

        // Black & White sets Saturation to -100, produces ONE export RgbMatrix effect, and keeps preview ExoPlayer effects empty
        composeTestRule.onNodeWithTag("color_preset_black_and_white").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        val bwColor = vm.currentJob.value!!.settings.colorAdjustments
        assertEquals(-1f, bwColor.saturation, 0.001f)
        assertEquals(0f, bwColor.brightness, 0.001f)
        assertTrue(vm.clipPlayer.activeVideoEffects.value.isEmpty())
        val bwExportEffects = ColorEffectFactory.buildVideoEffects(bwColor)
        assertEquals(1, bwExportEffects.size)
        assertTrue(bwExportEffects.single() is RgbMatrix)
        // User can still adjust Brightness afterward
        vm.updateActiveColorAdjustments { it.copy(brightness = 0.25f) }
        composeTestRule.waitForIdle()
        assertEquals(0.25f, vm.currentJob.value!!.settings.colorAdjustments.brightness, 0.001f)
        assertEquals(-1f, vm.currentJob.value!!.settings.colorAdjustments.saturation, 0.001f)

        // Hold to compare toggles flag immediately (preview layer clears filter and shows comparing badge while held)
        vm.setColorHoldToCompare(true)
        composeTestRule.waitForIdle()
        assertTrue(vm.isColorHoldToCompare.value)
        assertTrue(vm.clipPlayer.activeVideoEffects.value.isEmpty())
        composeTestRule.onNodeWithTag("layout_comparing_original_badge").assertIsDisplayed()
        vm.setColorHoldToCompare(false)
        composeTestRule.waitForIdle()
        assertFalse(vm.isColorHoldToCompare.value)

        // Immediate updates with no throttling: state updates right away for TextureView layer
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        vm.updateActiveColorAdjustments(throttlePreview = true) { ColorAdjustments(brightness = 0.1f) }
        assertEquals(0.1f, vm.currentJob.value!!.settings.colorAdjustments.brightness, 0.001f)
        ShadowSystemClock.advanceBy(Duration.ofMillis(10))
        vm.updateActiveColorAdjustments(throttlePreview = true) { ColorAdjustments(brightness = 0.5f) }
        assertEquals(0.5f, vm.currentJob.value!!.settings.colorAdjustments.brightness, 0.001f)
        vm.flushColorAdjustmentsPreview()
        val exportMatrix = (ColorEffectFactory.buildVideoEffects(vm.currentJob.value!!.settings.colorAdjustments).single() as RgbMatrix).getMatrix(0L, false)
        assertEquals(0.5f, exportMatrix[12], 0.01f)
    }

    @Test
    fun applyAllSwitch_visibleOnlyOnMultiClipNonBatchProjects() {
        val vm = createTrackedViewModel()
        val video = DeviceVideo(1L, "content://video/1", "One.mp4", 20_000L, 1920, 1080)
        vm.selectVideoForPreview(video)
        vm.openSelectedVideoInEditor()

        // 1-clip project: hidden in CaptionsScreen
        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag("captions_apply_all_switch").assertCountEquals(0)

        // Multi-clip non-batch project: visible
        vm.duplicateClip(vm.currentJob.value!!.clips.first().id)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("captions_apply_all_switch").assertIsDisplayed()

        // Batch project: hidden again
        vm.jobRepository.updateJobAndPersistImmediately(vm.currentJob.value!!.copy(isBatch = true))
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag("captions_apply_all_switch").assertCountEquals(0)
    }

    @Test
    fun findClipsMultiSelect_createsOneBatchProject_andLegacyJsonDefaultsIsBatchFalse() {
        val legacyJob = json.decodeFromString<Job>("""{"id":"legacy_1","sourceName":"Old.mp4"}""")
        assertFalse(legacyJob.isBatch)

        val vm = createTrackedViewModel()
        val repo = FindClipsRepository(app)
        val c1 = FoundClipCandidate(
            id = "m1",
            videoUri = "content://video/55",
            startMs = 2_000L,
            endMs = 18_000L,
            score = 92,
            hookIdeas = listOf("Hook One", "Alt 1"),
            chosenHook = "Hook One",
            reason = "Great hook",
            words = listOf(Word("Moment", 2_000L, 2_500L), Word("one", 2_600L, 3_000L))
        )
        val c2 = FoundClipCandidate(
            id = "m2",
            videoUri = "content://video/55",
            startMs = 25_000L,
            endMs = 45_000L,
            score = 88,
            hookIdeas = listOf("Hook Two", "Alt 2"),
            chosenHook = "Hook Two",
            reason = "Great payoff",
            words = listOf(Word("Moment", 25_000L, 25_500L), Word("two", 25_600L, 26_000L))
        )
        repo.saveRecord(
            FindClipsJobRecord(
                jobId = "fc_batch_1",
                status = FindClipsJobStatus.COMPLETED,
                videoUri = "content://video/55",
                videoName = "Interview.mp4",
                videoDurationMs = 60_000L,
                candidates = listOf(c1, c2)
            )
        )

        composeTestRule.setContent {
            ClipFarmTheme {
                FindClipsResultsScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("find_clips_result_checkbox_m1").performClick()
        composeTestRule.onNodeWithTag("find_clips_result_checkbox_m2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("2 selected").assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_edit_selected_button").performClick()
        val deadlineMs = System.currentTimeMillis() + 5_000L
        while (vm.currentJob.value?.isBatch != true && System.currentTimeMillis() < deadlineMs) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            composeTestRule.waitForIdle()
            Thread.sleep(25)
        }
        if (vm.currentJob.value?.isBatch != true) {
            throw AssertionError(
                "Timed out waiting for batch job: currentJob=${vm.currentJob.value}, " +
                    "msg=${vm.paritySavedMessage.value}, " +
                    "rec=${vm.findClipsJobRecord.value.jobId}/${vm.findClipsJobRecord.value.candidates.size}"
            )
        }
        composeTestRule.waitForIdle()

        val batchJob = vm.currentJob.value!!
        assertTrue(batchJob.isBatch)
        assertEquals(2, batchJob.clips.size)
        assertEquals(2_000L, batchJob.clips[0].startMs)
        assertEquals(18_000L, batchJob.clips[0].endMs)
        assertEquals("Hook One", batchJob.clips[0].hookTitle.text)
        assertEquals("Moment", batchJob.clips[0].words.first().text)
        assertEquals(25_000L, batchJob.clips[1].startMs)
        assertEquals(45_000L, batchJob.clips[1].endMs)
        assertEquals("Hook Two", batchJob.clips[1].hookTitle.text)
    }

    @Test
    fun batchScreen_applyClip1Look_openAndBackToBatch_andExportQueueWorker() {
        val vm = createTrackedViewModel()
        val batchJob = seedTwoClipJob(vm, isBatch = true)
        val c1 = batchJob.clips[0].copy(
            captionStyleOverrides = com.example.domain.model.CaptionStyleOverrides(
                templateId = "bold_outline",
                textColor = 0xFFFF00FFL
            ),
            layoutOverride = Layout.Canvas(
                window = VideoWindow(scale = 1.35f, panX = 0.4f, cornerRadiusDp = 16f),
                background = Background.Blur(0.75f)
            ),
            colorOverride = ColorPreset.WARM.adjustments,
            hookTitle = HookTitle(
                enabled = true,
                text = "First clip hook",
                style = HookTitleStyle.YELLOW_BOX,
                textColor = 0xFF112233L,
                durationMode = HookTitleDuration.FirstSeconds(3)
            )
        )
        val c2 = batchJob.clips[1].copy(
            hookTitle = HookTitle(
                enabled = true,
                text = "Second clip custom text",
                style = HookTitleStyle.WHITE_ON_BLACK_PILL,
                durationMode = HookTitleDuration.WholeClip,
                startSec = 1.5f
            )
        )
        vm.jobRepository.updateJobAndPersistImmediately(batchJob.copy(clips = listOf(c1, c2)))

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // BatchScreen opens for isBatch = true
        composeTestRule.onNodeWithTag("batch_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("AI clips · 2").assertIsDisplayed()
        composeTestRule.onNodeWithText("Preparing captions").assertIsDisplayed()

        // Checkboxes and Select all
        composeTestRule.onNodeWithTag("batch_clip_checkbox_clip_1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1 selected").assertIsDisplayed()
        composeTestRule.onNodeWithTag("batch_select_all_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("2 selected").assertIsDisplayed()

        // Apply Clip 1 look to all clips (copies style/template/layout/color/hook style, NOT times/words/hook text/hook timing)
        composeTestRule.onNodeWithTag("batch_apply_all_button").performClick()
        composeTestRule.waitForIdle()

        val afterApplyAll = vm.currentJob.value!!
        val updatedC2 = afterApplyAll.clips[1]
        assertEquals("bold_outline", updatedC2.captionStyleOverrides?.templateId)
        assertEquals(0xFFFF00FFL, updatedC2.captionStyleOverrides?.textColor)
        assertEquals(ColorPreset.WARM.adjustments, updatedC2.colorOverride)
        assertEquals(c1.layoutOverride, updatedC2.layoutOverride)
        assertEquals(HookTitleStyle.YELLOW_BOX, updatedC2.hookTitle.style)
        assertEquals(0xFF112233L, updatedC2.hookTitle.textColor)
        // Preserved Clip 2 fields
        assertEquals(20_000L, updatedC2.startMs)
        assertEquals(38_000L, updatedC2.endMs)
        assertEquals("Second", updatedC2.words.first().text)
        assertEquals("Second clip custom text", updatedC2.hookTitle.text)
        assertEquals(HookTitleDuration.WholeClip, updatedC2.hookTitle.durationMode)
        assertEquals(1.5f, updatedC2.hookTitle.startSec, 0.001f)

        // Open Clip 2 -> enters editing steps with "Back to batch", live Apply-to-all hidden
        composeTestRule.onNodeWithTag("batch_clip_open_clip_2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("wizard_back_to_batch_button").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("captions_apply_all_switch").assertCountEquals(0)

        // Return to batch
        composeTestRule.onNodeWithTag("wizard_back_to_batch_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("batch_screen").assertIsDisplayed()

        // Export selected puts chosen clips into ExportQueueWorker queue and shows live card status
        vm.exportBatchClips(listOf("clip_1"), enqueueWithWorkManager = true)
        composeTestRule.waitForIdle()

        val queued = vm.queueItems.value
        assertEquals(1, queued.size)
        assertEquals("clip_1", queued.first().clipId)
        assertEquals(QueueItemStatus.QUEUED, queued.first().status)
        val wmInfos = WorkManager.getInstance(app).getWorkInfosByTag(ExportQueueRepository.clipWorkTag("clip_1")).get()
        assertTrue(wmInfos.isNotEmpty())
        assertTrue(wmInfos.any { it.tags.contains(ExportQueueWorker::class.java.name) })
        composeTestRule.onNodeWithText("Queued").assertIsDisplayed()
    }

    @Test
    fun batchScreen_captionPrepProgress_showsWaitingPreparingReadyAndCounter() {
        val vm = createTrackedViewModel()
        val base = seedTwoClipJob(vm, isBatch = true)
        val c1 = base.clips[0].copy(
            transcriptHash = "hash_1",
            geminiAnalysis = com.example.domain.model.GeminiClipAnalysis(status = GeminiAnalysisStatus.READY)
        )
        val c2 = base.clips[1].copy(
            words = emptyList(),
            transcriptHash = null,
            hasManualTranscriptEdits = false,
            geminiAnalysis = com.example.domain.model.GeminiClipAnalysis(status = GeminiAnalysisStatus.ANALYZING)
        )
        val c3 = base.clips[1].copy(
            id = "clip_3",
            title = "Clip 3",
            words = emptyList(),
            transcriptHash = null,
            hasManualTranscriptEdits = false,
            geminiAnalysis = com.example.domain.model.GeminiClipAnalysis(status = GeminiAnalysisStatus.IDLE)
        )
        vm.jobRepository.updateJobAndPersistImmediately(base.copy(clips = listOf(c1, c2, c3)))

        composeTestRule.setContent {
            ClipFarmTheme {
                BatchScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Preparing captions").assertIsDisplayed()
        composeTestRule.onNodeWithText("1 of 3").assertIsDisplayed()
        composeTestRule.onNodeWithTag("batch_clips_list").performScrollToNode(hasTestTag("batch_clip_card_clip_1"))
        composeTestRule.onNodeWithText("Ready").assertIsDisplayed()
        composeTestRule.onNodeWithTag("batch_clips_list").performScrollToNode(hasTestTag("batch_clip_card_clip_2"))
        composeTestRule.onNodeWithText("Preparing...").assertIsDisplayed()
        composeTestRule.onNodeWithTag("batch_clips_list").performScrollToNode(hasTestTag("batch_clip_card_clip_3"))
        composeTestRule.onNodeWithText("Waiting").assertIsDisplayed()
    }
}
