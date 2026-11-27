package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.ClipAudioRange
import com.example.domain.layout.SpeakerTracker
import com.example.domain.model.Clip
import com.example.domain.model.Job
import com.example.domain.model.VideoWindow
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.export.ExportQueueRepository
import com.example.export.QueueItemStatus
import com.example.ui.MainViewModel
import com.example.ui.components.ClipTimelineMath
import com.example.ui.screens.CaptionsScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.NetworkMonitor
import com.example.util.PasteClipRangesParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
class ClipFarmRedesignedFeaturesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        try {
            WorkManager.getInstance(app)
        } catch (_: IllegalStateException) {
            WorkManager.initialize(app, Configuration.Builder().build())
        }
        val repo = ExportQueueRepository(app)
        repo.items.value.forEach { repo.removeItem(it.id) }
        repo.clearFinished()
    }

    private fun prepareViewModel(durationMs: Long = 180_000L): MainViewModel {
        val viewModel = MainViewModel(app)
        val video = DeviceVideo(
            id = 909L,
            uri = "content://media/external/video/media/909",
            title = "Long Podcast Episode",
            durationMs = durationMs,
            width = 1920,
            height = 1080
        )
        viewModel.selectVideoForPreview(video)
        viewModel.openSelectedVideoInEditor()
        return viewModel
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
    fun pasteClipRangesParser_parsesMmSsAndHhMmSsWithOptionalLabels() {
        val result = PasteClipRangesParser.parse(
            rawText = """
                0:15-0:45
                01:00 - 01:30 Intro Hook
                1:02:10–1:03:00 Deep Dive
            """.trimIndent(),
            totalDurationMs = 4_000_000L
        )
        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(3, result.ranges.size)
        assertEquals(15_000L, result.ranges[0].startMs)
        assertEquals(45_000L, result.ranges[0].endMs)
        assertNull(result.ranges[0].label)

        assertEquals(60_000L, result.ranges[1].startMs)
        assertEquals(90_000L, result.ranges[1].endMs)
        assertEquals("Intro Hook", result.ranges[1].label)

        assertEquals(3_730_000L, result.ranges[2].startMs)
        assertEquals(3_780_000L, result.ranges[2].endMs)
        assertEquals("Deep Dive", result.ranges[2].label)
    }

    @Test
    fun pasteClipRangesParser_reportsMalformedReversedShortAndOutOfBoundsRanges() {
        assertTrue(PasteClipRangesParser.parse("   ", 60_000L).errors.isNotEmpty())
        assertNull(PasteClipRangesParser.parseTimestampMs("0:65"))
        assertNull(PasteClipRangesParser.parseTimestampMs("12"))
        assertEquals(15_000L, PasteClipRangesParser.parseTimestampMs("0:15"))

        val invalid = PasteClipRangesParser.parse(
            rawText = """
                not-a-range
                0:30-0:15
                0:25-0:40 After end
                0:10-0:15 Too short after clamp
            """.trimIndent(),
            totalDurationMs = 10_200L
        )
        assertTrue(invalid.ranges.isEmpty())
        assertEquals(4, invalid.errors.size)
    }

    @Test
    fun viewModel_applyPastedClipRangesAndTrimOutsideSelectedSegment_updateClipsCleanly() {
        val viewModel = prepareViewModel(durationMs = 180_000L)

        // Valid paste creates labeled clips and selects first clip
        val ok = viewModel.applyPastedClipRanges("0:10-0:30 Hook\n0:45-1:15 Core")
        assertTrue(ok.errors.isEmpty())
        assertEquals(2, viewModel.currentJob.value!!.clips.size)
        assertEquals("Hook", viewModel.currentJob.value!!.clips[0].title)
        assertEquals(10_000L, viewModel.currentJob.value!!.clips[0].startMs)
        assertEquals(30_000L, viewModel.currentJob.value!!.clips[0].endMs)
        assertEquals("Core", viewModel.currentJob.value!!.clips[1].title)

        // Invalid paste leaves existing clips untouched
        val bad = viewModel.applyPastedClipRanges("0:40-0:20")
        assertTrue(bad.errors.isNotEmpty())
        assertEquals(2, viewModel.currentJob.value!!.clips.size)

        // Single clip split + trimOutsideSelectedSegment keeps only focused segment
        viewModel.applyPastedClipRanges("0:00-1:00 Single")
        viewModel.splitClipAtPlayhead(playheadMs = 20_000L)
        assertEquals(2, viewModel.clipSegments.value.size)

        viewModel.trimOutsideSelectedSegment()
        assertEquals(1, viewModel.clipSegments.value.size)
        val activeClip = viewModel.currentJob.value!!.clips.first()
        assertEquals(20_000L, activeClip.startMs)
        assertEquals(60_000L, activeClip.endMs)
    }

    @Test
    fun exportQueueRepository_lifecycleEnqueueDedupeProgressRetryCancelAndClear() {
        val repo = ExportQueueRepository(app)
        val clip1 = Clip(id = "c1", title = "Clip 1", startMs = 0L, endMs = 10_000L)
        val clip2 = Clip(id = "c2", title = "Clip 2", startMs = 12_000L, endMs = 24_000L)
        val job = Job(
            id = "job_queue_test",
            name = "Podcast #42",
            sourceUri = "content://media/external/video/media/909",
            sourceName = "pod.mp4",
            clips = listOf(clip1, clip2)
        )

        val firstEnqueue = repo.enqueueJobClips(job, enqueueWithWorkManager = false)
        assertEquals(2, firstEnqueue.size)
        assertEquals(2, repo.items.value.size)
        assertTrue(repo.items.value.all { it.status == QueueItemStatus.QUEUED })

        // Re-enqueuing same active job+clips does not create duplicate entries
        val secondEnqueue = repo.enqueueJobClips(job, enqueueWithWorkManager = false)
        assertEquals(2, secondEnqueue.size)
        assertEquals(2, repo.items.value.size)

        val item1Id = firstEnqueue[0].id
        val item2Id = firstEnqueue[1].id

        repo.updateItemProgress(item1Id, QueueItemStatus.RUNNING, 45, "Rendering captions")
        val running = repo.items.value.first { it.id == item1Id }
        assertEquals(QueueItemStatus.RUNNING, running.status)
        assertEquals(45, running.progressPercent)

        repo.updateItemProgress(item1Id, QueueItemStatus.FAILED, 45, "Failed", errorMessage = "Codec error")
        assertEquals("Codec error", repo.items.value.first { it.id == item1Id }.errorMessage)

        repo.retryItem(item1Id)
        val retried = repo.items.value.first { it.id == item1Id }
        assertEquals(QueueItemStatus.QUEUED, retried.status)
        assertNull(retried.errorMessage)

        repo.cancelItem(item2Id)
        assertEquals(QueueItemStatus.CANCELLED, repo.items.value.first { it.id == item2Id }.status)

        repo.clearFinished()
        assertEquals(1, repo.items.value.size)
        assertEquals(item1Id, repo.items.value.first().id)

        repo.removeItem(item1Id)
        assertTrue(repo.items.value.isEmpty())
    }

    @Test
    fun speakerTracker_preparesEvenRgb565AndCentersSpeakerWindowInPortraitFrame() {
        val oddArgb = Bitmap.createBitmap(101, 60, Bitmap.Config.ARGB_8888)
        val prepared = SpeakerTracker.prepareEvenRgb565Bitmap(oddArgb)
        assertEquals(Bitmap.Config.RGB_565, prepared.config)
        assertEquals(100, prepared.width)
        assertEquals(60, prepared.height)
        assertSame(prepared, SpeakerTracker.prepareEvenRgb565Bitmap(prepared))
        oddArgb.recycle()
        prepared.recycle()

        val centeredLeftSpeaker = SpeakerTracker.computeSpeakerCenteredWindow(
            window = VideoWindow(scale = 1.0f, panX = 0.5f, panY = 0.5f),
            sourceFaceX = 0.2f,
            sourceFaceY = 0.3f,
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1920
        )
        assertTrue("Expected zoom to coverScale > 1.03, got ${centeredLeftSpeaker.scale}", centeredLeftSpeaker.scale > 1.03f)
        assertTrue("Expected panX > 0.5 to center left speaker, got ${centeredLeftSpeaker.panX}", centeredLeftSpeaker.panX > 0.5f)
        assertTrue(centeredLeftSpeaker.panX in 0f..1f)
        assertTrue(centeredLeftSpeaker.panY in 0f..1f)

        val rotatedFlipped = SpeakerTracker.computeSpeakerCenteredWindow(
            window = VideoWindow(scale = 1.0f, rotationDeg = 90, flipHorizontal = true),
            sourceFaceX = 0.8f,
            sourceFaceY = 0.25f,
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1920
        )
        assertTrue(rotatedFlipped.panX in 0f..1f)
        assertTrue(rotatedFlipped.panY in 0f..1f)
        assertTrue(rotatedFlipped.scale >= 1.0f)
    }

    @Test
    fun cloudTranscriptionProvider_validatesKeyOfflineStateWavAndChunkJson() {
        val monitor = NetworkMonitor(app)

        // Placeholder / empty API key must throw actionable configuration error
        val unconfiguredProvider = CloudTranscriptionProvider(
            context = app,
            networkMonitor = monitor,
            apiKeyProvider = { "GEMINI_API_KEY_DEFAULT_VALUE" }
        )
        val keyErr = runCatching {
            runBlocking {
                unconfiguredProvider.transcribeOnlineDetailed(
                    clipAudioRange = ClipAudioRange("file:///tmp/x.mp4", 0L, 5_000L),
                    customWords = "",
                    allowMobileData = true
                )
            }
        }.exceptionOrNull()
        assertNotNull(keyErr)
        assertTrue(keyErr!!.message!!.contains("Gemini API key is not configured"))

        // Configured key + offline network must fail cleanly before I/O
        setOfflineNetwork(app)
        monitor.refresh()
        val offlineProvider = CloudTranscriptionProvider(
            context = app,
            networkMonitor = monitor,
            apiKeyProvider = { "AIzaFakeUnitTestKeyValue123456" }
        )
        val offlineErr = runCatching {
            runBlocking {
                offlineProvider.transcribeOnlineDetailed(
                    clipAudioRange = ClipAudioRange("file:///tmp/x.mp4", 0L, 5_000L),
                    customWords = "",
                    allowMobileData = true
                )
            }
        }.exceptionOrNull()
        assertNotNull(offlineErr)
        assertTrue(offlineErr!!.message!!.contains("No internet connection"))

        // Chunk JSON parsing clamps times and drops blank words
        val parsed = offlineProvider.parseChunkResponseJson(
            rawJson = """
                {
                  "languageCode": "es",
                  "confidence": 0.92,
                  "words": [
                    {"text": "Hola", "startMs": 120, "endMs": 450},
                    {"text": "   ", "startMs": 500, "endMs": 600},
                    {"text": "mundo", "startMs": 700, "endMs": 15000}
                  ]
                }
            """.trimIndent(),
            maxDurationMs = 5_000L
        )
        assertEquals("es", parsed.languageCode)
        assertEquals(0.92f, parsed.confidence ?: 0f, 0.001f)
        assertEquals(2, parsed.words.size)
        assertEquals("Hola", parsed.words[0].text)
        assertEquals(5_000L, parsed.words[1].endMs)

        // WAV encoding writes valid RIFF/WAVE header + 16-bit PCM payload
        val wav = CloudTranscriptionProvider.encodePcm16kMonoToWav(floatArrayOf(0f, 0.5f, -0.5f, 1f))
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals(44 + 8, wav.size)
    }

    @Test
    fun clipTimelineMath_centeredPlayheadConversionsAndVisibleRangeWorkAccurately() {
        val width = 1000f
        val spanMs = 20_000L
        val playheadMs = 15_000L
        val totalDur = 60_000L

        assertEquals(500f, ClipTimelineMath.centeredMsToScreenX(playheadMs, playheadMs, spanMs, width), 0.1f)
        assertEquals(750f, ClipTimelineMath.centeredMsToScreenX(20_000L, playheadMs, spanMs, width), 0.1f)
        assertEquals(15_000L, ClipTimelineMath.centeredScreenXToMs(500f, playheadMs, spanMs, width, totalDur))
        assertEquals(20_000L, ClipTimelineMath.centeredScreenXToMs(750f, playheadMs, spanMs, width, totalDur))

        val (start0, end0) = ClipTimelineMath.centeredVisibleRangeMs(playheadMs = 2_000L, visibleSpanMs = 10_000L, totalDurationMs = totalDur)
        assertEquals(0L, start0)
        assertEquals(7_000L, end0)
    }

    @Test
    fun captionsScreen_fontWeightAndHighlightEmojiChipsUpdateState() {
        val viewModel = prepareViewModel(durationMs = 20_000L)
        val job = viewModel.currentJob.value!!
        val clip = job.clips.first().copy(
            words = listOf(
                Word("Hello", 0L, 400L),
                Word("creators", 450L, 900L)
            )
        )
        viewModel.jobRepository.updateJob(
            job.copy(
                clips = listOf(clip),
                currentStepId = WizardStep.CAPTIONS.id,
                activeClipId = clip.id
            )
        )

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Font tab -> Extra weight (800) updates style overrides
        composeTestRule.onNodeWithTag("captions_tab_font").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("font_weight_800")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(800, viewModel.currentJob.value?.settings?.captionStyleOverrides?.fontWeight)

        // Highlight tab -> 🔥 emoji chip stamps emoji onto active word
        composeTestRule.onNodeWithTag("captions_tab_highlight").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("highlight_emoji_chip_0")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        val updatedWords = viewModel.currentJob.value!!.clips.first().words
        assertTrue(
            "Expected emoji stamped on a word, got ${updatedWords.map { it.text }}",
            updatedWords.any { it.text.contains("🔥") }
        )
    }
}
