package com.example

import com.example.ui.components.ClipTimelineMath
import com.example.ui.components.TimelineViewport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipTimelineMathDomainTest {

    @Test
    fun applyPinchZoomAndFollowPlayhead_withSubRangeDomain_staysInsideDomain() {
        val totalMs = 3_600_000L
        val domStart = 600_000L
        val domEnd = 645_000L
        var vp = TimelineViewport(domStart, domEnd, 1f)
        val playhead = 622_500L

        repeat(15) {
            vp = ClipTimelineMath.applyPinchZoom(
                viewport = vp,
                zoomFactor = 1.6f,
                playheadMs = playhead,
                totalDurationMs = totalMs,
                sourceFps = 30f,
                domainStartMs = domStart,
                domainEndMs = domEnd
            )
        }
        assertTrue("Expected zoomed-in span <= 2500ms, got ${vp.visibleSpanMs}", vp.visibleSpanMs <= 2_500L)
        assertTrue(vp.visibleStartMs >= domStart)
        assertTrue(vp.visibleEndMs <= domEnd)
        assertTrue(playhead in vp.visibleStartMs..vp.visibleEndMs)

        val followedEnd = ClipTimelineMath.followPlayhead(
            viewport = vp,
            playheadMs = domEnd,
            totalDurationMs = totalMs,
            domainStartMs = domStart,
            domainEndMs = domEnd
        )
        assertTrue(followedEnd.visibleStartMs >= domStart)
        assertTrue(followedEnd.visibleEndMs <= domEnd)

        repeat(20) {
            vp = ClipTimelineMath.applyPinchZoom(
                viewport = vp,
                zoomFactor = 0.5f,
                playheadMs = playhead,
                totalDurationMs = totalMs,
                sourceFps = 30f,
                domainStartMs = domStart,
                domainEndMs = domEnd
            )
        }
        assertEquals(1f, vp.zoomScale, 0.001f)
        assertEquals(domStart, vp.visibleStartMs)
        assertEquals(domEnd, vp.visibleEndMs)
    }

    @Test
    fun centeredHelpers_clampToDomainAndPreserveDefaultWholeVideoBehavior() {
        val totalMs = 120_000L
        val domStart = 30_000L
        val domEnd = 60_000L

        val clampedTapLeft = ClipTimelineMath.centeredScreenXToMs(
            xPx = 0f,
            playheadMs = domStart,
            visibleSpanMs = 30_000L,
            trackWidthPx = 1_000f,
            totalDurationMs = totalMs,
            domainStartMs = domStart,
            domainEndMs = domEnd
        )
        assertEquals(domStart, clampedTapLeft)

        val clampedTapRight = ClipTimelineMath.centeredScreenXToMs(
            xPx = 1_000f,
            playheadMs = domEnd,
            visibleSpanMs = 30_000L,
            trackWidthPx = 1_000f,
            totalDurationMs = totalMs,
            domainStartMs = domStart,
            domainEndMs = domEnd
        )
        assertEquals(domEnd, clampedTapRight)

        val (visStart, visEnd) = ClipTimelineMath.centeredVisibleRangeMs(
            playheadMs = domStart,
            visibleSpanMs = 30_000L,
            totalDurationMs = totalMs,
            domainStartMs = domStart,
            domainEndMs = domEnd
        )
        assertEquals(domStart, visStart)
        assertTrue(visEnd <= domEnd)

        val (_, buckets) = ClipTimelineMath.computeVisibleThumbnailBuckets(
            visibleStartMs = visStart,
            visibleEndMs = visEnd,
            totalDurationMs = totalMs,
            slotCount = 8,
            domainStartMs = domStart,
            domainEndMs = domEnd
        )
        assertTrue(buckets.all { it in domStart until domEnd })
    }
}
