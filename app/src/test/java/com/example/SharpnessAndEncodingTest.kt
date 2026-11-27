package com.example

import com.example.domain.layout.SharpnessMeter
import com.example.domain.layout.SharpnessRating
import com.example.domain.layout.SharpnessTipAction
import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.Clip
import com.example.domain.model.EncodingQualityPreset
import com.example.domain.model.JobSettings
import com.example.domain.model.Layout
import com.example.domain.model.PerformanceMode
import com.example.domain.model.SharpeningMode
import com.example.domain.model.VideoWindow
import com.example.domain.model.computeClipSettingsHash
import com.example.export.EncodingConfigHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharpnessAndEncodingTest {

    @Test
    fun outputDimensions_keeps1080x1920DefaultForVertical() {
        assertEquals(1080 to 1920, SharpnessMeter.outputDimensions("1080p", AspectRatio.NINE_SIXTEEN))
        assertEquals(720 to 1280, SharpnessMeter.outputDimensions("720p", AspectRatio.NINE_SIXTEEN))
        assertEquals(1440 to 2560, SharpnessMeter.outputDimensions("1440p", AspectRatio.NINE_SIXTEEN))
        assertEquals(1920 to 1080, SharpnessMeter.outputDimensions("1080p", AspectRatio.SIXTEEN_NINE))
    }

    @Test
    fun effectiveUpscale_andRatingThresholds() {
        // Vertical 1080x1920 in Fill -> 1.0x -> Sharp
        val verticalFillU = SharpnessMeter.effectiveUpscale(
            layout = Layout.Fill(),
            srcW = 1080,
            srcH = 1920,
            outW = 1080,
            outH = 1920
        )
        assertEquals(1.0f, verticalFillU, 0.02f)
        assertEquals(SharpnessRating.SHARP, SharpnessMeter.rate(verticalFillU))

        // 1920x1080 landscape in 1080x1920 Fill -> 1920 / 1080 = 1.778x -> Soft
        val landscapeFillU = SharpnessMeter.effectiveUpscale(
            layout = Layout.Fill(),
            srcW = 1920,
            srcH = 1080,
            outW = 1080,
            outH = 1920
        )
        assertEquals(1.778f, landscapeFillU, 0.05f)
        assertEquals(SharpnessRating.SOFT, SharpnessMeter.rate(landscapeFillU))

        assertEquals(SharpnessRating.SHARP, SharpnessMeter.rate(1.0f))
        assertEquals(SharpnessRating.GOOD, SharpnessMeter.rate(1.5f))
        assertEquals(SharpnessRating.SOFT, SharpnessMeter.rate(1.8f))
        assertEquals(SharpnessRating.VERY_SOFT, SharpnessMeter.rate(2.1f))
    }

    @Test
    fun assess_landscapeSoftSuggestsFitBlurAndSplit() {
        val assessment = SharpnessMeter.assess(
            layout = Layout.Fill(),
            srcW = 1920,
            srcH = 1080,
            outW = 1080,
            outH = 1920
        )
        assertEquals(SharpnessRating.SOFT, assessment.rating)
        assertTrue(assessment.badgeText.contains("Soft"))
        assertTrue(assessment.explanationText.contains("Picture sharpness: Soft means your video is being stretched"))
        assertTrue(assessment.explanationText.contains("Fit layout"))
        assertEquals(SharpnessTipAction.SwitchToFitBlur, assessment.primaryAction)
        assertEquals(SharpnessTipAction.SwitchToSplit, assessment.secondaryAction)
        assertTrue(assessment.tipMessage!!.contains("blurred background", ignoreCase = true))
    }

    @Test
    fun assess_720pSourceShowsSpecific720pTip() {
        val fit720 = Layout.Fit(
            window = VideoWindow(heightPct = 56f, positionY = 0.5f, scale = 1.6f),
            background = Background.Blur(0.5f)
        )
        val assessment = SharpnessMeter.assess(
            layout = fit720,
            srcW = 1280,
            srcH = 720,
            outW = 1080,
            outH = 1920
        )
        assertTrue(assessment.rating == SharpnessRating.SOFT || assessment.rating == SharpnessRating.VERY_SOFT)
        assertTrue(assessment.tipMessage!!.contains("720p"))
    }

    @Test
    fun computeUnsharpStrength_scalesFrom1xTo2xAndHonorsModes() {
        assertEquals(0f, SharpnessMeter.computeUnsharpStrength(1.8f, SharpeningMode.OFF, 50f), 1e-4f)
        assertEquals(0.15f, SharpnessMeter.computeUnsharpStrength(1.0f, SharpeningMode.AUTO, 50f), 1e-4f)
        assertEquals(0.50f, SharpnessMeter.computeUnsharpStrength(2.0f, SharpeningMode.AUTO, 50f), 1e-4f)
        assertEquals(0.50f, SharpnessMeter.computeUnsharpStrength(3.0f, SharpeningMode.AUTO, 50f), 1e-4f)
        assertEquals(0.25f, SharpnessMeter.computeUnsharpStrength(2.0f, SharpeningMode.CUSTOM, 50f), 1e-4f)
    }

    @Test
    fun encodingBitrate_scalesWithResolutionAndFps() {
        val std1080_30 = EncodingConfigHelper.computeTargetBitrateBps(EncodingQualityPreset.STANDARD, 1080, 1920, 30f, false)
        val high1080_30 = EncodingConfigHelper.computeTargetBitrateBps(EncodingQualityPreset.HIGH, 1080, 1920, 30f, false)
        val max1080_30 = EncodingConfigHelper.computeTargetBitrateBps(EncodingQualityPreset.MAX, 1080, 1920, 30f, false)
        val high1080_60 = EncodingConfigHelper.computeTargetBitrateBps(EncodingQualityPreset.HIGH, 1080, 1920, 60f, false)
        val high1440_30 = EncodingConfigHelper.computeTargetBitrateBps(EncodingQualityPreset.HIGH, 1440, 2560, 30f, false)

        assertEquals(8_000_000, std1080_30)
        assertEquals(14_000_000, high1080_30)
        assertEquals(20_000_000, max1080_30)
        assertTrue(high1080_60 > high1080_30)
        assertTrue(high1440_30 > high1080_30)
    }

    @Test
    fun clipSettingsHash_changesWhenSharpnessOrEncodingSettingsChange() {
        val clip = Clip(id = "c1", title = "Clip 1", startMs = 0L, endMs = 5000L)
        val base = JobSettings()
        val baseHash = computeClipSettingsHash(clip, base)

        val diffQuality = computeClipSettingsHash(clip, base.copy(encodingQuality = EncodingQualityPreset.MAX))
        val diffSharpen = computeClipSettingsHash(clip, base.copy(sharpeningMode = SharpeningMode.OFF))
        val diffCustomPct = computeClipSettingsHash(clip, base.copy(sharpeningMode = SharpeningMode.CUSTOM, sharpeningCustomPct = 80f))
        val diffPerf = computeClipSettingsHash(clip, base.copy(performanceMode = PerformanceMode.LOW))

        assertNotEquals(baseHash, diffQuality)
        assertNotEquals(baseHash, diffSharpen)
        assertNotEquals(diffSharpen, diffCustomPct)
        assertNotEquals(baseHash, diffPerf)
    }

    @Test
    fun assess_canvasLiveZoomUpdatesSharpnessRatingAndResetAction() {
        assertEquals("Sharp", SharpnessRating.SHARP.label)
        assertEquals("OK", SharpnessRating.GOOD.label)
        assertEquals("Soft", SharpnessRating.SOFT.label)
        assertEquals("Soft", SharpnessRating.VERY_SOFT.label)

        // 1920x1080 landscape fitted inside 1080x1920 -> dstWidth=1080 / 1920 = 0.5625x -> Sharp
        val fitted = SharpnessMeter.assess(
            layout = Layout.Canvas(window = VideoWindow(scale = 1.0f)),
            srcW = 1920,
            srcH = 1080,
            outW = 1080,
            outH = 1920
        )
        assertEquals(SharpnessRating.SHARP, fitted.rating)

        // Zoomed to coverScale (~3.16x -> 1080/607.5 = 1.778x upscale) -> Soft with Reset primaryAction
        val zoomedCover = SharpnessMeter.assess(
            layout = Layout.Canvas(window = VideoWindow(scale = 3.16f)),
            srcW = 1920,
            srcH = 1080,
            outW = 1080,
            outH = 1920
        )
        assertEquals(SharpnessRating.SOFT, zoomedCover.rating)
        assertEquals(SharpnessTipAction.ResetToFitted, zoomedCover.primaryAction)
        assertEquals("Reset", zoomedCover.primaryActionLabel)

        // Same 1920x1080 rotated 90 degrees becomes portrait 1080x1920 in 1080x1920 -> 1.0x Sharp!
        val rotatedSharp = SharpnessMeter.assess(
            layout = Layout.Canvas(window = VideoWindow(scale = 1.0f, rotationDeg = 90)),
            srcW = 1920,
            srcH = 1080,
            outW = 1080,
            outH = 1920
        )
        assertEquals(SharpnessRating.SHARP, rotatedSharp.rating)
        assertEquals(1.0f, rotatedSharp.upscaleFactor, 0.02f)
    }
}
