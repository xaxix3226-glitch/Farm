package com.example.domain.zoom

import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ZoomMathTest {

    @Test
    fun testInterpolateScale_endpoints() {
        val start = 1.0f
        val end = 1.3f

        val at0 = ZoomMath.interpolateScale(start, end, 0.0f)
        val at1 = ZoomMath.interpolateScale(start, end, 1.0f)

        assertEquals(1.0f, at0, 0.0001f)
        assertEquals(1.3f, at1, 0.0001f)
    }

    @Test
    fun testInterpolateScale_logarithmicMidpoint() {
        // In log space: midpoint for (1.0 .. 4.0) should be 2.0 (since 1.0 * (4.0/1.0)^0.5 = 2.0)
        val mid = ZoomMath.interpolateScale(1.0f, 4.0f, 0.5f)
        assertEquals(2.0f, mid, 0.0001f)

        // Midpoint for (1.0 .. 9.0) should be 3.0
        val mid9 = ZoomMath.interpolateScale(1.0f, 9.0f, 0.5f)
        assertEquals(3.0f, mid9, 0.0001f)
    }

    @Test
    fun testEaseInOut_smoothSCurve_zeroStartEndSpeed() {
        // Endpoints
        assertEquals(0.0f, ZoomMath.easeInOut(0.0f), 0.0001f)
        assertEquals(1.0f, ZoomMath.easeInOut(1.0f), 0.0001f)
        assertEquals(0.5f, ZoomMath.easeInOut(0.5f), 0.0001f)

        // Monotonic in [0, 1] - no overshoot anywhere
        var prev = 0.0f
        for (i in 1..100) {
            val t = i / 100.0f
            val curr = ZoomMath.easeInOut(t)
            assertTrue("Curve must be monotonically increasing at t=$t", curr >= prev)
            assertTrue("No overshoot above 1.0 at t=$t", curr <= 1.0f)
            assertTrue("No undershoot below 0.0 at t=$t", curr >= 0.0f)
            prev = curr
        }

        // Zero speed at start: derivative at 0 is 0
        val smallDelta = 0.01f
        val slopeNear0 = ZoomMath.easeInOut(smallDelta) / smallDelta
        assertTrue("Start slope should be near zero (was $slopeNear0)", slopeNear0 < 0.01f)

        // Zero speed at end: derivative at 1 is 0
        val slopeNear1 = (1.0f - ZoomMath.easeInOut(1.0f - smallDelta)) / smallDelta
        assertTrue("End slope should be near zero (was $slopeNear1)", slopeNear1 < 0.01f)
    }

    @Test
    fun testClampFocus_preventsBlackBorders() {
        // When scale = 1.0, focus is centered (0.5, 0.5)
        val (fx1, fy1) = ZoomMath.clampFocus(0.1f, 0.9f, 1.0f)
        assertEquals(0.5f, fx1, 0.0001f)
        assertEquals(0.5f, fy1, 0.0001f)

        // When scale = 2.0, half-width is 0.25. Safe range is [0.25, 0.75].
        val (fx2, fy2) = ZoomMath.clampFocus(0.05f, 0.95f, 2.0f)
        assertEquals(0.25f, fx2, 0.0001f)
        assertEquals(0.75f, fy2, 0.0001f)

        // Viewport check across different scales and focus inputs
        for (scale in listOf(1.1f, 1.25f, 1.5f, 2.0f)) {
            val halfW = 0.5f / scale
            val halfH = 0.5f / scale
            for (rawF in listOf(-0.5f, 0.0f, 0.2f, 0.5f, 0.8f, 1.0f, 1.5f)) {
                val (cx, cy) = ZoomMath.clampFocus(rawF, rawF, scale)
                val left = cx - halfW
                val right = cx + halfW
                val top = cy - halfH
                val bottom = cy + halfH

                assertTrue("Viewport left must stay inside frame >= 0", left >= -0.0001f)
                assertTrue("Viewport right must stay inside frame <= 1", right <= 1.0001f)
                assertTrue("Viewport top must stay inside frame >= 0", top >= -0.0001f)
                assertTrue("Viewport bottom must stay inside frame <= 1", bottom <= 1.0001f)
            }
        }
    }

    @Test
    fun testRelinkMoments_ensuresContinuityAndNoOverlap() {
        // Overlapping moments with misaligned scales
        val m1 = ZoomMoment(
            id = "m1",
            startMs = 1000L,
            durationMs = 1000L,
            type = ZoomType.ZOOM_IN,
            fromScale = 1.0f,
            toScale = 1.3f,
            holdMs = 500L,
            returnToStart = false
        )
        // m2 starts at 1500L (inside m1's range 1000L + 1000L + 500L = 2500L) and has wrong fromScale 1.0
        val m2 = ZoomMoment(
            id = "m2",
            startMs = 1500L,
            durationMs = 800L,
            type = ZoomType.ZOOM_OUT,
            fromScale = 1.0f,
            toScale = 1.0f,
            holdMs = 200L,
            returnToStart = false
        )

        val relinked = ZoomMath.relinkMoments(listOf(m1, m2))
        assertEquals(2, relinked.size)

        // m2 must be pushed after m1
        assertTrue("m2 startMs (${relinked[1].startMs}) must be >= m1 endMs (${relinked[0].endMs})",
            relinked[1].startMs >= relinked[0].endMs)

        // m2 fromScale must equal m1 final scale
        assertEquals(relinked[0].endScale, relinked[1].fromScale, 0.0001f)
    }

    @Test
    fun testZoomStateAt_phases_continuous() {
        val moment = ZoomMoment(
            id = "test_moment",
            startMs = 1000L,
            durationMs = 600L,
            type = ZoomType.ZOOM_IN,
            fromScale = 1.0f,
            toScale = 1.3f,
            holdMs = 400L,
            returnToStart = true,
            focusX = 0.5f,
            focusY = 0.5f
        )
        // Move phase: 1000L .. 1600L
        // Hold phase: 1600L .. 2000L
        // Return phase: 2000L .. 2350L (since default returnDuration is 350L)

        val moments = listOf(moment)

        // Before moment starts
        val stateBefore = ZoomMath.zoomStateAt(moments, 500L)
        assertEquals(1.0f, stateBefore.scale, 0.001f)

        // Mid ramp-in (1300L)
        val stateRampIn = ZoomMath.zoomStateAt(moments, 1300L)
        assertTrue("Ramp-in scale should be between 1.0 and 1.3, was ${stateRampIn.scale}",
            stateRampIn.scale > 1.0f && stateRampIn.scale < 1.3f)

        // End of ramp-in / during hold (1700L)
        val stateHold = ZoomMath.zoomStateAt(moments, 1700L)
        assertEquals(1.3f, stateHold.scale, 0.001f)

        // Return-to-start ramp-out (2175L)
        val stateReturn = ZoomMath.zoomStateAt(moments, 2175L)
        assertTrue("Return scale should be between 1.0 and 1.3, was ${stateReturn.scale}",
            stateReturn.scale < 1.3f && stateReturn.scale > 1.0f)

        // After moment ends (2500L)
        val stateAfter = ZoomMath.zoomStateAt(moments, 2500L)
        assertEquals(1.0f, stateAfter.scale, 0.001f)
    }
}
