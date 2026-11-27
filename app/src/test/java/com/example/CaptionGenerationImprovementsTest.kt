package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.data.repository.JobRepository
import com.example.domain.WhisperProvider
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionGrouper
import com.example.domain.caption.CaptionRenderer
import com.example.domain.caption.CaptionTimeline
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionSettings
import com.example.domain.model.Clip
import com.example.domain.model.JobSettings
import com.example.domain.model.Word
import com.example.domain.transcription.AudioTimingRefiner
import com.example.domain.transcription.CustomWordCorrector
import com.example.domain.transcription.ProfanityFilter
import com.example.domain.transcription.SentenceSnapper
import com.example.domain.transcription.TranscriptionLanguages
import com.example.domain.transcription.TranscriptionStage
import com.example.domain.transcription.WhisperModelManager
import com.example.ui.MainViewModel
import com.example.ui.screens.CaptionsScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.SrtExporter
import kotlinx.coroutines.runBlocking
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
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File

@RunWith(RobolectricTestRunner::class)
class CaptionGenerationImprovementsTest {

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
        File(app.filesDir, "last_job.json").delete()
        File(app.filesDir, "projects.json").delete()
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

    private fun prepareMultiClipViewModel(wordsClip1: List<Word>, wordsClip2: List<Word> = emptyList()): MainViewModel {
        val viewModel = MainViewModel(app)
        val video = DeviceVideo(
            id = 808L,
            uri = "content://media/external/video/media/808",
            title = "Prompt1 Test",
            durationMs = 30_000L,
            width = 1920,
            height = 1080
        )
        viewModel.selectVideoForPreview(video)
        viewModel.openSelectedVideoInEditor()
        val job = viewModel.currentJob.value!!
        val c1 = job.clips.first().copy(id = "clip_1", startMs = 0L, endMs = 10_000L, words = wordsClip1)
        val c2 = Clip(id = "clip_2", title = "Clip 2", startMs = 10_000L, endMs = 20_000L, words = wordsClip2)
        val c1Stamped = c1.copy(
            sourceHash = JobDependencyMap.computeSourceHash(job.sourceUri, c1),
            transcriptHash = JobDependencyMap.computeTranscriptHash(job.sourceUri, c1, job.settings)
        )
        val c2Stamped = c2.copy(
            sourceHash = JobDependencyMap.computeSourceHash(job.sourceUri, c2),
            transcriptHash = JobDependencyMap.computeTranscriptHash(job.sourceUri, c2, job.settings)
        )
        viewModel.jobRepository.updateJob(job.copy(clips = listOf(c1Stamped, c2Stamped), activeClipId = "clip_1"))
        return viewModel
    }

    @Test
    fun stageWeightsSumToOneAndProgressComputesFromAudioSeconds() {
        val weightSum = TranscriptionStage.entries.sumOf { it.weight.toDouble() }.toFloat()
        assertEquals(1.0f, weightSum, 0.001f)
        assertEquals(0.00f, TranscriptionStage.EXTRACT_AUDIO.stageToOverall(0f), 0.001f)
        assertEquals(0.20f, TranscriptionStage.EXTRACT_AUDIO.stageToOverall(1f), 0.001f)
        assertEquals(0.30f, TranscriptionStage.LOAD_MODEL.stageToOverall(1f), 0.001f)
        // Halfway through 60s of audio in Transcribe stage (weight 0.60, offset 0.30) -> 0.60
        assertEquals(0.60f, TranscriptionStage.TRANSCRIBE.stageToOverall(30f / 60f), 0.001f)
        assertEquals(0.90f, TranscriptionStage.TRANSCRIBE.stageToOverall(1f), 0.001f)
        assertEquals(1.00f, TranscriptionStage.BUILD_CAPTIONS.stageToOverall(1f), 0.001f)
    }

    @Test
    fun whisperChunkPlanner_splitsInto30SecWindowsAndMergesOverlap() {
        // 75 seconds at 16 kHz -> 30s chunk + 2s overlap (28s step) -> 3 chunks
        val windows = WhisperProvider.planChunkWindows(totalSamples = 75 * 16_000)
        assertEquals(3, windows.size)
        assertEquals(0, windows[0].startSample)
        assertEquals(30 * 16_000, windows[0].endSample)
        assertEquals(28 * 16_000, windows[1].startSample)
        assertEquals(58 * 16_000, windows[1].endSample)
        assertEquals(56 * 16_000, windows[2].startSample)
        assertEquals(75 * 16_000, windows[2].endSample)

        val accumulated = mutableListOf(
            Word("Hello", 500L, 900L),
            Word("world", 28_600L, 29_400L)
        )
        val nextChunk = listOf(
            Word("world", 28_650L, 29_420L), // overlap duplicate
            Word("again!", 30_100L, 30_600L)
        )
        WhisperProvider.mergeChunkWordsInto(accumulated, nextChunk, overlapBoundaryMs = 30_000L)
        assertEquals(listOf("Hello", "world", "again!"), accumulated.map { it.text })
    }

    @Test
    fun whisperModelManager_exposesFastAccurateBestAndValidLowRamDefault() {
        setOfflineNetwork(app)
        val vm = MainViewModel(app)
        val mgr = vm.whisperModelManager
        val fast = mgr.availableModels.first { it.id == "fast" }
        assertTrue(fast.fileName.contains("tiny"))
        val defaultId = mgr.determineDefaultModelId()
        assertTrue(defaultId in listOf("fast", "accurate"))
    }

    @Test
    fun customWordCorrector_fixesPhoneticMatchesAndTwoWordSplits() {
        val raw = listOf(
            Word("Welcome", 100L, 400L),
            Word("to", 420L, 550L),
            Word("clip", 600L, 800L),
            Word("farm,", 820L, 1100L),
            Word("say", 1200L, 1400L),
            Word("Kuberneetees!", 1420L, 1900L)
        )
        val corrected = CustomWordCorrector.applyToWords(raw, "ClipFarm, Kubernetes")
        assertEquals(listOf("Welcome", "to", "ClipFarm,", "say", "Kubernetes!"), corrected.map { it.text })
    }

    @Test
    fun alwaysSpellThisWay_appliesToAllClipsAndPersistsCustomWord() {
        val vm = prepareMultiClipViewModel(
            wordsClip1 = listOf(Word("Kuberneetis", 200L, 700L)),
            wordsClip2 = listOf(Word("Using", 100L, 300L), Word("Kuberneetees", 320L, 800L))
        )
        vm.alwaysSpellThisWay(clipId = "clip_1", wordIndex = 0, customSpelling = "Kubernetes")
        val updated = vm.currentJob.value!!
        assertTrue(updated.settings.customWords.contains("Kubernetes"))
        assertEquals("Kubernetes", updated.clips[0].words[0].text)
        assertEquals("Kubernetes", updated.clips[1].words[1].text)
    }

    @Test
    fun sentenceSnapper_neverCutsWordsInHalfAtTrimEdges() {
        val raw = listOf(
            Word("leading", 1000L, 1600L), // padded=2000 -> clipStart=3000 -> relStart=-1000..-400 (outside)
            Word("halfStart", 1800L, 2200L), // rel -200..+200 -> crosses start edge -> outside
            Word("inside", 2300L, 2700L), // rel 300..700 -> inside
            Word("halfEnd", 5700L, 6200L) // clipEnd=6000 (dur 3000) -> rel 3700..4200 -> outside
        )
        val tagged = SentenceSnapper.tagWordsForClipBounds(
            wordsRelativeToPaddedStart = raw,
            paddedStartMs = 1000L,
            clipStartMs = 3000L,
            clipEndMs = 6000L
        )
        assertTrue(tagged[0].outsideClip)
        assertTrue(tagged[1].outsideClip)
        assertFalse(tagged[2].outsideClip)
        assertTrue(tagged[3].outsideClip)
    }

    @Test
    fun audioTimingRefiner_returnsEmptyOnSilenceAndFiltersRepeatedClauses() {
        val silentSamples = FloatArray(16_000 * 3) { 0.0005f }
        val segments = AudioTimingRefiner.detectSpeechSegments(silentSamples)
        assertTrue("Pure silence must return 0 speech segments", segments.isEmpty())

        val repeated = listOf(
            Word("Thank", 100L, 300L),
            Word("you", 320L, 500L),
            Word("for", 520L, 700L),
            Word("watching.", 720L, 1000L),
            Word("We", 2600L, 2800L),
            Word("ship", 2820L, 3000L),
            Word("today", 3020L, 3300L),
            Word("We", 3350L, 3550L),
            Word("ship", 3570L, 3750L),
            Word("today", 3770L, 4050L)
        )
        val filtered = AudioTimingRefiner.filterHallucinations(repeated)
        assertEquals(listOf("We", "ship", "today"), filtered.map { it.text })
    }

    @Test
    fun profanityFilter_masksProfanityRespectsOverrideAndMasksSrt() {
        val w1 = Word("What", 100L, 300L)
        val w2 = Word("fuck!", 350L, 700L)
        val w3 = Word("custom", 750L, 1000L, censorOverride = true)
        assertEquals("f***!", ProfanityFilter.resolveDisplayText(w2, censorProfanityEnabled = true))
        assertEquals("fuck!", ProfanityFilter.resolveDisplayText(w2, censorProfanityEnabled = false))
        assertEquals("c*****", ProfanityFilter.resolveDisplayText(w3, censorProfanityEnabled = false))

        val clip = Clip(id = "c1", title = "Clip", startMs = 0L, endMs = 5000L, words = listOf(w1, w2))
        val settings = JobSettings(captionSettings = CaptionSettings(censorProfanity = true))
        val srt = SrtExporter.buildSrt(clip, settings)
        assertTrue(srt.contains("f***!"))
        assertFalse(srt.contains("fuck!"))
    }

    @Test
    fun captionGrouper_respectsWordsPerCaptionAvoidsOrphansAndSingleWordIgnores() {
        assertEquals(3, CaptionSettings().wordsPerCaption)

        // 7 words with wordsPerCaption=3 normally splits [3, 3, 1] -> orphan "seven"
        // Must rebalance [3, 2, 2] so no single-word orphan group unless wordsPerCaption == 1
        val words = listOf(
            Word("one", 100L, 300L),
            Word("two", 320L, 520L),
            Word("three", 540L, 740L),
            Word("four", 760L, 960L),
            Word("five", 980L, 1180L),
            Word("six", 1200L, 1400L),
            Word("seven", 1420L, 1650L)
        )
        val cleanTemplate = BuiltInTemplates.getById("creator_clean")
        val groups3 = CaptionGrouper.group(
            words = words,
            template = cleanTemplate,
            wordsPerCaption = 3
        )
        assertTrue(
            "Expected no single-word orphan group when wordsPerCaption=3, got sizes ${groups3.map { it.words.size }}",
            groups3.all { it.words.size >= 2 }
        )

        // With wordsPerCaption = 1 on multi-word template, single-word groups ARE allowed
        val groups1 = CaptionGrouper.group(
            words = words,
            template = cleanTemplate,
            wordsPerCaption = 1
        )
        assertTrue(groups1.all { it.words.size == 1 })

        // SINGLE_WORD template ignores wordsPerCaption = 5 and still shows 1 word per group
        val singleTemplate = BuiltInTemplates.TEMPLATES.first { it.groupMode == CaptionGroupMode.SINGLE_WORD }
        val singleGroups = CaptionGrouper.group(
            words = words,
            template = singleTemplate,
            wordsPerCaption = 5
        )
        assertTrue(singleGroups.all { it.words.size == 1 })
    }

    @Test
    fun captionRenderer_rtlLanguagePositionsFirstWordRightmostWithoutOverlap() {
        val rtlWords = listOf(
            Word("مرحبا", 100L, 400L),
            Word("بكم", 420L, 700L),
            Word("اليوم", 720L, 1100L)
        )
        val template = BuiltInTemplates.getById("creator_clean")
        val settings = CaptionSettings(languageCode = "ar", wordsPerCaption = 3)
        val group = CaptionGrouper.group(rtlWords, template, wordsPerCaption = 3).first()
        val timeline = CaptionTimeline.wordStatesAt(group, template, null, 250L)
        val layout = CaptionRenderer.computeCaptionLayout(
            context = app,
            allWords = rtlWords,
            visibleWords = rtlWords,
            activeGroup = group,
            timeline = timeline,
            template = template,
            settings = settings,
            overrides = null,
            frameW = 1080,
            frameH = 1920,
            reportMissingFonts = false
        )
        assertNotNull(layout)
        val lineWords = layout!!.lines.first().words
        assertEquals(3, lineWords.size)
        // RTL: first spoken word sits rightmost, subsequent words sit to its left without overlapping
        assertTrue(lineWords[0].x > lineWords[1].x + lineWords[1].width)
        assertTrue(lineWords[1].x > lineWords[2].x + lineWords[2].width)
    }

    @Test
    fun manualEdits_persistImmediatelyProtectOverwriteAndSupportUndoRedo() = runBlocking {
        val initialWords = listOf(
            Word("Hello", 100L, 400L),
            Word("damn", 450L, 800L),
            Word("world", 850L, 1200L)
        )
        val vm = prepareMultiClipViewModel(initialWords)
        vm.updateWordText("clip_1", 0, "Hi")
        vm.toggleWordCensor("clip_1", 1)

        val editedClip = vm.currentJob.value!!.clips.first()
        assertTrue(editedClip.hasManualTranscriptEdits)
        assertEquals("Hi", editedClip.words[0].text)
        assertEquals(true, editedClip.words[1].censorOverride)

        // Verify disk save happened cleanly without crash/data loss
        vm.jobRepository.saveImmediately(vm.currentJob.value!!)
        val reloadedRepo = JobRepository(app)
        val reloadedClip = reloadedRepo.currentJob.value!!.clips.first()
        assertEquals("Hi", reloadedClip.words[0].text)
        assertTrue(reloadedClip.hasManualTranscriptEdits)

        // Undo & Redo
        vm.undoTranscriptEdit("clip_1")
        assertNull(vm.currentJob.value!!.clips.first().words[1].censorOverride)
        vm.undoTranscriptEdit("clip_1")
        assertEquals("Hello", vm.currentJob.value!!.clips.first().words[0].text)
        vm.redoTranscriptEdit("clip_1")
        assertEquals("Hi", vm.currentJob.value!!.clips.first().words[0].text)

        // Requesting regeneration when manual edits exist triggers Keep my edits warning
        vm.requestRegenerateCaptions("clip_1")
        assertEquals("clip_1", vm.pendingRegenerateConfirmationClipId.value)
        vm.keepEditsOnRegenerate()
        assertNull(vm.pendingRegenerateConfirmationClipId.value)
        assertEquals("Hi", vm.currentJob.value!!.clips.first().words[0].text)
    }

    @Test
    fun captionsScreen_showsLanguageLowConfidenceEmptySpeechManualAddAndFontWordsPerCaption() {
        val vm = prepareMultiClipViewModel(emptyList())
        val emptyJob = vm.currentJob.value!!
        val emptyClip = emptyJob.clips.first().copy(
            detectedLanguageCode = "es",
            detectedLanguageConfidence = 0.42f,
            transcriptHash = JobDependencyMap.computeTranscriptHash(emptyJob.sourceUri, emptyJob.clips.first(), emptyJob.settings),
            sourceHash = JobDependencyMap.computeSourceHash(emptyJob.sourceUri, emptyJob.clips.first())
        )
        vm.jobRepository.updateJob(emptyJob.copy(clips = listOf(emptyClip)))
        vm.goToStep(com.example.domain.model.WizardStep.CAPTIONS)

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // Empty speech card + Add captions manually button
        composeTestRule.onNodeWithTag("captions_no_speech_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("No speech detected in this clip").assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_add_manual_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("manual_caption_input").performTextInput("Hello from manual captions")
        composeTestRule.onNodeWithTag("manual_caption_save_button").performClick()
        composeTestRule.waitForIdle()

        // Manual words created + Low confidence banner now visible with >0 words
        assertEquals(4, vm.currentJob.value!!.clips.first().words.size)
        composeTestRule.onNodeWithTag("captions_low_confidence_language_banner").performScrollTo().assertIsDisplayed()

        // Language selector opens & updates languageCode
        composeTestRule.onNodeWithTag("captions_language_selector").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("language_option_ar").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals("ar", vm.currentJob.value!!.settings.captionSettings.languageCode)

        // Censor toggle updates captionSettings
        composeTestRule.onNodeWithTag("captions_censor_profanity_switch").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(vm.currentJob.value!!.settings.captionSettings.censorProfanity)

        // Font tab exposes Words per caption control
        composeTestRule.onNodeWithTag("captions_tab_font").performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithText("Words per caption", substring = false)
                .fetchSemanticsNodes().isNotEmpty()
        )
        composeTestRule.onNodeWithTag("studio_words_per_caption_slider").performScrollTo().assertIsDisplayed()
    }
}
