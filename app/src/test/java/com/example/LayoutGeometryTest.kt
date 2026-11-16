package com.example

import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.Layout
import com.example.domain.model.NormRect
import com.example.domain.model.VideoWindow
import com.example.util.LayerType
import com.example.util.computeWindowLayer
import com.example.util.cropRegionToFill
import com.example.util.layoutRects
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutGeometryTest {

    @Test
    fun testFillLayout_matchesDestinationAspectAndClamped() {
        val layout = Layout.Fill(panX = 0.5f, panY = 0.5f, scale = 1.0f)
        val result = layoutRects(
            layout = layout,
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1920,
            aspect = AspectRatio.NINE_SIXTEEN
        )

        assertEquals(1, result.layers.size)
        val fg = result.layers.first()
        assertEquals(LayerType.FOREGROUND, fg.type)
        assertEquals(0f, fg.dstLeft)
        assertEquals(0f, fg.dstTop)
        assertEquals(1080f, fg.dstRight)
        assertEquals(1920f, fg.dstBottom)

        // Clamped inside source 1920x1080
        assertTrue(fg.srcLeft >= 0f)
        assertTrue(fg.srcTop >= 0f)
        assertTrue(fg.srcRight <= 1920f)
        assertTrue(fg.srcBottom <= 1080f)

        // Aspect matches 9:16 = 0.5625
        val aspect = fg.srcWidth / fg.srcHeight
        assertEquals(1080f / 1920f, aspect, 0.01f)
    }

    @Test
    fun testFitLayout_withBlurBackground() {
        val layout = Layout.Fit(
            background = Background.Blur(strength = 0.75f),
            window = VideoWindow(heightPct = 60f, positionY = 0.5f, scale = 1.1f)
        )
        val result = layoutRects(
            layout = layout,
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1920,
            aspect = AspectRatio.NINE_SIXTEEN
        )

        assertEquals(2, result.layers.size)
        val bg = result.layers[0]
        val fg = result.layers[1]

        assertEquals(LayerType.BACKGROUND_BLUR, bg.type)
        assertEquals(0.75f, bg.blurStrength, 0.001f)
        assertEquals(0f, bg.dstLeft)
        assertEquals(0f, bg.dstTop)
        assertEquals(1080f, bg.dstRight)
        assertEquals(1920f, bg.dstBottom)

        assertEquals(LayerType.FOREGROUND, fg.type)
        // Foreground window height is 60% of 1920 = 1152
        assertEquals(1920f * 0.6f, fg.dstHeight, 0.5f)
        assertEquals(1080f, fg.dstWidth, 0.5f)
        // Source crop clamped inside source
        assertTrue(fg.srcLeft >= 0f)
        assertTrue(fg.srcTop >= 0f)
        assertTrue(fg.srcRight <= 1920f)
        assertTrue(fg.srcBottom <= 1080f)
    }

    @Test
    fun testFitLayout_withSolidColor() {
        val layout = Layout.Fit(
            background = Background.Color(argb = 0xFF000000),
            window = VideoWindow(heightPct = 56f, positionY = 0.5f)
        )
        val result = layoutRects(
            layout = layout,
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1920,
            aspect = AspectRatio.NINE_SIXTEEN
        )

        assertEquals(2, result.layers.size)
        val bg = result.layers[0]
        assertEquals(LayerType.BACKGROUND_SOLID, bg.type)
        assertEquals(0xFF000000.toLong(), bg.solidColor)
    }

    @Test
    fun testFitLayout_videoWindowInvariants_noBlackBarsAndInsideFrame() {
        // Test edge cases: extreme pan, extreme crop, scale > 1, corner radius
        val window = VideoWindow(
            heightPct = 40f,
            positionY = 0.8f,
            cropLeft = 0.2f,
            cropTop = 0.1f,
            cropRight = 0.25f,
            cropBottom = 0.15f,
            cornerRadiusDp = 20f,
            panX = 0.9f,
            panY = 0.1f,
            scale = 1.5f
        )
        val layer = computeWindowLayer(
            window = window,
            safeSrcW = 1920,
            safeSrcH = 1080,
            safeDstW = 1080,
            safeDstH = 1920
        )

        // 1. Destination window clamped inside frame
        assertEquals(0f, layer.dstLeft)
        assertEquals(1080f, layer.dstRight)
        assertTrue("Window top must be >= 0", layer.dstTop >= 0f)
        assertTrue("Window bottom must be <= dstH", layer.dstBottom <= 1920f)
        val expectedH = 1920f * 0.4f
        assertEquals(expectedH, layer.dstHeight, 1.0f)

        // 2. Source crop strictly inside cropped source and safeSrc
        assertTrue("srcLeft >= 0", layer.srcLeft >= 0f)
        assertTrue("srcTop >= 0", layer.srcTop >= 0f)
        assertTrue("srcRight <= 1920", layer.srcRight <= 1920f)
        assertTrue("srcBottom <= 1080", layer.srcBottom <= 1080f)

        // 3. No black bars: aspect ratio of source matches window aspect ratio
        val winAspect = layer.dstWidth / layer.dstHeight
        val srcAspect = layer.srcWidth / layer.srcHeight
        assertEquals("Source aspect matches window aspect (no black bars)", winAspect, srcAspect, 0.05f)

        // 4. Corner radius set
        assertEquals(20f, layer.cornerRadiusDp, 0.01f)
        assertTrue("Corner radius px must be positive", layer.cornerRadiusPx > 0f)
    }

    @Test
    fun testLegacyFitMigration() {
        val legacyFit = Layout.Fit(
            videoHeightFraction = 0.7f,
            videoPositionFraction = 0.3f,
            foregroundScale = 1.25f,
            cropEdges = NormRect(0.05f, 0.05f, 0.95f, 0.95f)
        )
        val resolved = legacyFit.resolvedWindow()
        assertEquals(70f, resolved.heightPct, 0.01f)
        assertEquals(0.3f, resolved.positionY, 0.01f)
        assertEquals(1.25f, resolved.scale, 0.01f)
        assertEquals(0.05f, resolved.cropLeft, 0.01f)
        assertEquals(0.05f, resolved.cropTop, 0.01f)
        assertEquals(0.05f, resolved.cropRight, 0.01f)
        assertEquals(0.05f, resolved.cropBottom, 0.01f)
    }

    @Test
    fun testSplitLayout_stackedIn916() {
        val layout = Layout.Split(
            ratio = 0.5f,
            regionA = NormRect(0.05f, 0.1f, 0.45f, 0.9f),
            regionB = NormRect(0.55f, 0.1f, 0.95f, 0.9f),
            dividerPx = 4,
            dividerColor = 0xFFFFFFFF
        )
        val result = layoutRects(
            layout = layout,
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1920,
            aspect = AspectRatio.NINE_SIXTEEN
        )

        assertEquals(2, result.layers.size)
        assertNotNull(result.divider)
        val layerA = result.layers[0]
        val layerB = result.layers[1]
        val divider = result.divider!!

        assertEquals(LayerType.SPLIT_A, layerA.type)
        assertEquals(LayerType.SPLIT_B, layerB.type)
        assertEquals(LayerType.DIVIDER, divider.type)

        // Stacked vertically: A on top, B on bottom
        assertEquals(0f, layerA.dstTop)
        assertEquals(divider.dstTop, layerA.dstBottom, 0.1f)
        assertEquals(divider.dstBottom, layerB.dstTop, 0.1f)
        assertEquals(1920f, layerB.dstBottom, 0.1f)
        assertEquals(4f, divider.dstHeight, 0.1f)

        // Regions cropped to fill destination halves without distortion
        val dstAAspect = layerA.dstWidth / layerA.dstHeight
        val srcAAspect = layerA.srcWidth / layerA.srcHeight
        assertEquals(dstAAspect, srcAAspect, 0.02f)

        val dstBAspect = layerB.dstWidth / layerB.dstHeight
        val srcBAspect = layerB.srcWidth / layerB.srcHeight
        assertEquals(dstBAspect, srcBAspect, 0.02f)
    }

    @Test
    fun testSplitLayout_sideBySideIn169() {
        val layout = Layout.Split(
            ratio = 0.5f,
            regionA = NormRect(0.05f, 0.1f, 0.45f, 0.9f),
            regionB = NormRect(0.55f, 0.1f, 0.95f, 0.9f),
            dividerPx = 6,
            dividerColor = 0xFF222222
        )
        val result = layoutRects(
            layout = layout,
            srcW = 1920,
            srcH = 1080,
            dstW = 1920,
            dstH = 1080,
            aspect = AspectRatio.SIXTEEN_NINE
        )

        assertEquals(2, result.layers.size)
        assertNotNull(result.divider)
        val layerA = result.layers[0]
        val layerB = result.layers[1]
        val divider = result.divider!!

        // Side by side: A on left, B on right
        assertEquals(0f, layerA.dstLeft)
        assertEquals(divider.dstLeft, layerA.dstRight, 0.1f)
        assertEquals(divider.dstRight, layerB.dstLeft, 0.1f)
        assertEquals(1920f, layerB.dstRight, 0.1f)
        assertEquals(6f, divider.dstWidth, 0.1f)
    }

    @Test
    fun testCropRegionToFill_strictClamping() {
        val crop = cropRegionToFill(
            srcW = 1920,
            srcH = 1080,
            region = NormRect(0.8f, 0.7f, 1.0f, 1.0f),
            targetAspect = 1080f / 960f
        )
        assertTrue(crop.left >= 0f)
        assertTrue(crop.top >= 0f)
        assertTrue(crop.right <= 1920f)
        assertTrue(crop.bottom <= 1080f)
    }
}
