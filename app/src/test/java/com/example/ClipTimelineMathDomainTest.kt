package com.example

import com.example.ui.components.ClipTimelineMath
import com.example.ui.components.TimelineSegment
import com.example.ui.components.TimelineViewport
import com.example.ui.components.computeDisplayRulerTicks
import com.example.ui.components.sourceToDisplayMs
import com.example.ui.components.totalKeptDurationMs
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

    @Test
    fun displayTimeConversion_singleAndMultiSegment_matchesCapCutBehavior() {
        // 2-minute video, first 30 seconds deleted -> kept [30s..120s]
        val singleKept = listOf(TimelineSegment("seg_1", 30_000L, 120_000L))
        assertEquals(90_000L, ClipTimelineMath.totalKeptDurationMs(singleKept, 120_000L))
        assertEquals(0L, ClipTimelineMath.sourceToDisplayMs(30_000L, singleKept))
        assertEquals(15_000L, ClipTimelineMath.sourceToDisplayMs(45_000L, singleKept))
        assertEquals(90_000L, ClipTimelineMath.sourceToDisplayMs(120_000L, singleKept))

        val (_, singleTicks) = ClipTimelineMath.computeDisplayRulerTicks(
            segments = singleKept,
            visibleStartSourceMs = 30_000L,
            visibleEndSourceMs = 120_000L,
            visibleSpanMs = 90_000L,
            fallbackTotalDurationMs = 120_000L
        )
        assertTrue(singleTicks.isNotEmpty())
        assertEquals(30_000L, singleTicks.first().sourceMs)
        assertEquals(0L, singleTicks.first().displayMs)
        assertEquals(120_000L, singleTicks.last().sourceMs)
        assertEquals(90_000L, singleTicks.last().displayMs)

        // Multiple kept segments: [20s..50s] (30s) and [80s..120s] (40s) -> total 70s (1:10)
        val multiKept = listOf(
            TimelineSegment("seg_1", 20_000L, 50_000L),
            TimelineSegment("seg_3", 80_000L, 120_000L)
        )
        assertEquals(70_000L, ClipTimelineMath.totalKeptDurationMs(multiKept, 120_000L))
        assertEquals(0L, ClipTimelineMath.sourceToDisplayMs(20_000L, multiKept))
        assertEquals(15_000L, ClipTimelineMath.sourceToDisplayMs(35_000L, multiKept))
        assertEquals(30_000L, ClipTimelineMath.sourceToDisplayMs(50_000L, multiKept))
        assertEquals(30_000L, ClipTimelineMath.sourceToDisplayMs(65_000L, multiKept)) // inside deleted gap
        assertEquals(30_000L, ClipTimelineMath.sourceToDisplayMs(80_000L, multiKept))
        assertEquals(50_000L, ClipTimelineMath.sourceToDisplayMs(100_000L, multiKept))
        assertEquals(70_000L, ClipTimelineMath.sourceToDisplayMs(120_000L, multiKept))

        val (_, multiTicks) = ClipTimelineMath.computeDisplayRulerTicks(
            segments = multiKept,
            visibleStartSourceMs = 0L,
            visibleEndSourceMs = 120_000L,
            visibleSpanMs = 120_000L,
            fallbackTotalDurationMs = 120_000L
        )
        assertTrue(multiTicks.none { it.sourceMs in 50_001L until 80_000L })
        assertEquals(20_000L, multiTicks.first().sourceMs)
        assertEquals(0L, multiTicks.first().displayMs)
        assertEquals(120_000L, multiTicks.last().sourceMs)
        assertEquals(70_000L, multiTicks.last().displayMs)
    }
}
