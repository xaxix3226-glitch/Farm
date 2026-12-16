package com.example

import com.example.domain.layout.SharpnessMeter
import com.example.domain.model.AspectRatio
import com.example.domain.model.Job
import com.example.domain.model.JobSettings
import com.example.domain.model.Layout
import com.example.domain.model.ProjectMode
import com.example.domain.model.WizardStep
import com.example.domain.model.podcastSteps
import com.example.domain.model.stepsForMode
import com.example.domain.model.wizardSteps
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastFlowTest {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    @Test
    fun streamAndPodcastStepLists_matchRequiredOrderWithoutBreakingExistingFlow() {
        assertEquals(
            listOf(
                WizardStep.IMPORT,
                WizardStep.CUT,
                WizardStep.CAPTIONS,
                WizardStep.LAYOUT,
                WizardStep.HOOK,
                WizardStep.EXPORT
            ),
            wizardSteps
        )

        assertEquals(wizardSteps, stepsForMode(ProjectMode.STREAM))
        assertEquals(wizardSteps, stepsForMode(null))

        val expectedPodcast = listOf(
            WizardStep.IMPORT,
            WizardStep.CUT,
            WizardStep.PODCAST_AUTO_LOCK,
            WizardStep.CAPTIONS,
            WizardStep.PODCAST_TEMPLATE,
            WizardStep.PODCAST_STILL_IMAGES,
            WizardStep.EXPORT
        )
        assertEquals(expectedPodcast, podcastSteps)
        assertEquals(expectedPodcast, stepsForMode(ProjectMode.PODCAST))

        val labels = podcastSteps.mapIndexed { idx, step -> "${idx + 1} ${step.titleForMode(ProjectMode.PODCAST)}" }
        assertEquals(
            listOf(
                "1 Import",
                "2 Cut",
                "3 Auto Lock",
                "4 Transcribe",
                "5 Template",
                "6 Still Images",
                "7 Export"
            ),
            labels
        )
        assertEquals("Captions", WizardStep.CAPTIONS.titleForMode(ProjectMode.STREAM))
    }

    @Test
    fun jobSerialization_persistsPodcastModeAndBackwardsDefaultsLegacyStreamMode() {
        val podcastJob = Job(
            id = "pod_1",
            name = "Episode 42",
            sourceUri = "content://media/video/42",
            sourceName = "episode42.mp4",
            sourceWidth = 1920,
            sourceHeight = 1080,
            mode = ProjectMode.PODCAST,
            settings = JobSettings(
                aspect = AspectRatio.SIXTEEN_NINE,
                aspectRatio = AspectRatio.SIXTEEN_NINE.shortLabel,
                preserveSourceAspect = true,
                layout = Layout.Canvas()
            ),
            currentStepId = WizardStep.PODCAST_AUTO_LOCK.id
        )

        val encoded = json.encodeToString(podcastJob)
        assertTrue(encoded.contains("\"mode\":\"podcast\""))

        val decoded = json.decodeFromString<Job>(encoded)
        assertEquals(ProjectMode.PODCAST, decoded.mode)
        assertTrue(decoded.settings.preserveSourceAspect)
        assertEquals(AspectRatio.SIXTEEN_NINE, decoded.settings.aspect)
        assertEquals(WizardStep.PODCAST_AUTO_LOCK.id, decoded.currentStepId)

        val legacyStreamJson = """{"id":"legacy_1","sourceUri":"content://media/video/1","sourceName":"clip.mp4"}"""
        val legacyDecoded = json.decodeFromString<Job>(legacyStreamJson)
        assertEquals(ProjectMode.STREAM, legacyDecoded.mode)
        assertFalse(legacyDecoded.settings.preserveSourceAspect)
        assertEquals(AspectRatio.NINE_SIXTEEN, legacyDecoded.settings.aspect)
    }

    @Test
    fun podcastWideFraming_preservesOriginalWideDimensionsWithoutCropping() {
        val aspect16x9 = AspectRatio.fromDimensions(1920, 1080)
        assertEquals(AspectRatio.SIXTEEN_NINE, aspect16x9)

        val (outW1080, outH1080) = SharpnessMeter.outputDimensionsForSource(
            resolution = "1080p",
            sourceWidth = 1920,
            sourceHeight = 1080,
            fallbackAspect = AspectRatio.SIXTEEN_NINE
        )
        assertEquals(1920, outW1080)
        assertEquals(1080, outH1080)

        val (ultraWideW, ultraWideH) = SharpnessMeter.outputDimensionsForSource(
            resolution = "1080p",
            sourceWidth = 2560,
            sourceHeight = 1080,
            fallbackAspect = AspectRatio.SIXTEEN_NINE
        )
        assertEquals(2560, ultraWideW)
        assertEquals(1080, ultraWideH)

        val canvas = Layout.Canvas()
        assertEquals(0f, canvas.window.cropLeft, 0.0001f)
        assertEquals(0f, canvas.window.cropTop, 0.0001f)
        assertEquals(0f, canvas.window.cropRight, 0.0001f)
        assertEquals(0f, canvas.window.cropBottom, 0.0001f)
        assertEquals(1.0f, canvas.window.scale, 0.0001f)
    }
}
