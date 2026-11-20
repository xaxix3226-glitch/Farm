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
import com.example.domain.model.Word
import com.example.domain.model.ZoomIntensity
import com.example.domain.model.ZoomMode
import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomSettings
import com.example.domain.model.ZoomState
import com.example.domain.model.ZoomType
import com.example.domain.model.NormRect
import com.example.domain.model.computeClipSettingsHash
import com.example.domain.zoom.AutoZoomPlanner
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
            zoomMoments = emptyList(),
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
            zoomMoments = emptyList(),
            srcW = 1920,
            srcH = 1080,
            outW = 1080,
            outH = 1920
        )
        assertEquals(1.778f, landscapeFillU, 0.05f)
        assertEquals(SharpnessRating.SOFT, SharpnessMeter.rate(landscapeFillU))

        // With 1.3x zoom on top -> ~2.31x -> Very soft
        val zoomedLandscapeU = SharpnessMeter.effectiveUpscale(
            layout = Layout.Fill(),
            zoomMoments = listOf(
                ZoomMoment("m1", 1000L, 400L, ZoomType.ZOOM_IN, toScale = 1.3f, enabled = true)
            ),
            srcW = 1920,
            srcH = 1080,
            outW = 1080,
            outH = 1920
        )
        assertTrue(zoomedLandscapeU > 2.0f)
        assertEquals(SharpnessRating.VERY_SOFT, SharpnessMeter.rate(zoomedLandscapeU))

        assertEquals(SharpnessRating.SHARP, SharpnessMeter.rate(1.0f))
        assertEquals(SharpnessRating.GOOD, SharpnessMeter.rate(1.5f))
        assertEquals(SharpnessRating.SOFT, SharpnessMeter.rate(1.8f))
        assertEquals(SharpnessRating.VERY_SOFT, SharpnessMeter.rate(2.1f))
    }

    @Test
    fun assess_landscapeSoftSuggestsFitBlurAndSplit() {
        val assessment = SharpnessMeter.assess(
            layout = Layout.Fill(),
            zoomMoments = emptyList(),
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
            window = VideoWindow(heightPct = 56f, positionY = 0.5f),
            background = Background.Blur(0.5f)
        )
        val assessment = SharpnessMeter.assess(
            layout = fit720,
            zoomMoments = listOf(ZoomMoment("m1", 500L, 300L, ZoomType.ZOOM_IN, toScale = 1.6f)),
            srcW = 1280,
            srcH = 720,
            outW = 1080,
            outH = 1920
        )
        assertTrue(assessment.rating == SharpnessRating.SOFT || assessment.rating == SharpnessRating.VERY_SOFT)
        assertTrue(assessment.tipMessage!!.contains("720p"))
    }

    @Test
    fun softZoomCapScale_keepsUpscaleWithin16() {
        // Base 1080x1920 -> 1.0x base -> cap up to 1.6x
        val capVertical = SharpnessMeter.softZoomCapScale(Layout.Fill(), 1080, 1920, 1080, 1920)
        assertEquals(1.6f, capVertical, 0.03f)

        // Base 1920x1080 Fit 56% -> baseU ~ 1.0 -> cap >= 1.55x
        val capLandscapeFit = SharpnessMeter.softZoomCapScale(
            Layout.Fit(window = VideoWindow(heightPct = 56f), background = Background.Blur()),
            1920,
            1080,
            1080,
            1920
        )
        assertTrue(capLandscapeFit >= 1.55f)

        // Already soft base upscale (1920x1080 Fill = 1.78x) -> raw cap clamps to 1.0x
        val capLandscapeFill = SharpnessMeter.softZoomCapScale(Layout.Fill(), 1920, 1080, 1080, 1920)
        assertEquals(1.0f, capLandscapeFill, 0.01f)
    }

    @Test
    fun autoZoomPlanner_respectsSoftCapScaleWith112Floor() {
        val words = listOf(
            Word("This", 500L, 700L),
            Word("is", 750L, 900L),
            Word("crazy!", 950L, 1300L),
            Word("Secret!", 2500L, 3000L)
        )
        val cap = 1.22f
        val moments = AutoZoomPlanner.plan(
            words = words,
            clipDurationMs = 10_000L,
            settings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.LOTS),
            softCapScale = cap
        )
        assertTrue(moments.isNotEmpty())
        moments.forEach { m ->
            assertTrue("Moment ${m.type} scale ${m.toScale} exceeded softCap $cap", m.toScale <= cap + 0.001f)
            assertTrue("Moment ${m.type} scale ${m.toScale} fell below 1.12x", m.toScale >= 1.12f - 0.001f)
        }

        // Tighter cap (below 1.12) still floors every planned moment at 1.12x so zoom remains visible
        val tightCap = 1.08f
        val tightMoments = AutoZoomPlanner.plan(
            words = words,
            clipDurationMs = 10_000L,
            settings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.LOTS),
            softCapScale = tightCap
        )
        assertTrue(tightMoments.isNotEmpty())
        tightMoments.forEach { m ->
            assertEquals(1.12f, m.toScale, 0.001f)
        }

        // Even when raw softCap is 1.0x, planner floors at 1.12x (and sharpness meter warns)
        val flooredMoments = AutoZoomPlanner.plan(
            words = words,
            clipDurationMs = 10_000L,
            settings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.LOTS),
            softCapScale = 1.0f
        )
        assertTrue("Expected visible 1.12x moments even when softCap is 1.0x", flooredMoments.isNotEmpty())
        flooredMoments.forEach { m ->
            assertTrue(m.toScale >= 1.12f - 0.001f)
            assertTrue(m.toScale <= 1.121f)
        }
    }

    @Test
    fun composeNormalizedSourceRect_staysStrictlyInsideBaseRectAndUnitSquare() {
        val cropNorm = NormRect(0.20f, 0.10f, 0.80f, 0.90f)
        val centered = SharpnessMeter.composeNormalizedSourceRect(cropNorm, ZoomState(2.0f, 0.5f, 0.5f))
        assertEquals(0.35f, centered.left, 0.001f)
        assertEquals(0.65f, centered.right, 0.001f)
        assertEquals(0.30f, centered.top, 0.001f)
        assertEquals(0.70f, centered.bottom, 0.001f)

        // Corner focus stays clamped inside cropNorm
        val corner = SharpnessMeter.composeNormalizedSourceRect(cropNorm, ZoomState(1.5f, 1.0f, 1.0f))
        assertTrue(corner.left >= cropNorm.left - 1e-4f)
        assertTrue(corner.top >= cropNorm.top - 1e-4f)
        assertTrue(corner.right <= cropNorm.right + 1e-4f)
        assertTrue(corner.bottom <= cropNorm.bottom + 1e-4f)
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
}
