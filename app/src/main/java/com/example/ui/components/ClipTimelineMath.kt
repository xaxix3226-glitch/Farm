package com.example.ui.components

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToLong

data class TimelineSegment(
    val id: String,
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

data class TimelineViewport(
    val visibleStartMs: Long,
    val visibleEndMs: Long,
    val zoomScale: Float = 1f
) {
    val visibleSpanMs: Long get() = (visibleEndMs - visibleStartMs).coerceAtLeast(1L)
}

/**
 * Pure, testable math & segment state operations for the CapCut/VN-style Clip timeline.
 * Handles non-destructive segments (Split / Delete / Trim / Undo), speed-sensitive scrubbing
 * with momentum, pinch-to-zoom down to single-frame precision, and LOD thumbnail slots.
 */
object ClipTimelineMath {
    const val MIN_SEGMENT_MS = 200L
    const val MIN_VISIBLE_SPAN_MS = 1_500L
    const val MOMENTUM_THRESHOLD_MS_PER_SEC = 1_500f
    const val MOMENTUM_FRICTION = 9.0f

    private val LOD_BUCKET_STEPS_MS = longArrayOf(
        100L, 250L, 500L,
        1_000L, 2_000L, 5_000L, 10_000L, 15_000L, 30_000L,
        60_000L, 120_000L, 300_000L, 600_000L
    )

    fun initialSegments(
        clipStartMs: Long,
        clipEndMs: Long,
        totalDurationMs: Long
    ): List<TimelineSegment> {
        val safeDur = totalDurationMs.coerceAtLeast(MIN_SEGMENT_MS)
        val clampedStart = clipStartMs.coerceIn(0L, safeDur - MIN_SEGMENT_MS)
        val clampedEnd = clipEndMs.coerceIn(clampedStart + MIN_SEGMENT_MS, safeDur)
        return listOf(
            TimelineSegment(
                id = "seg_0",
                startMs = clampedStart,
                endMs = clampedEnd
            )
        )
    }

    fun findSegmentAt(segments: List<TimelineSegment>, timeMs: Long): TimelineSegment? {
        return segments.firstOrNull { timeMs in it.startMs..it.endMs }
    }

    fun canSplitAt(segments: List<TimelineSegment>, playheadMs: Long): Boolean {
        return segments.any { seg ->
            playheadMs >= seg.startMs + MIN_SEGMENT_MS &&
                playheadMs <= seg.endMs - MIN_SEGMENT_MS
        }
    }

    /**
     * Splits whichever segment contains [playheadMs] cleanly into two adjacent segments.
     * Returns updated segments (sorted by startMs) and the newly focused right-side segment id.
     */
    fun splitAt(
        segments: List<TimelineSegment>,
        playheadMs: Long,
        newSegmentId: String
    ): Pair<List<TimelineSegment>, String?> {
        val targetIndex = segments.indexOfFirst { seg ->
            playheadMs >= seg.startMs + MIN_SEGMENT_MS &&
                playheadMs <= seg.endMs - MIN_SEGMENT_MS
        }
        if (targetIndex < 0) return segments to null

        val target = segments[targetIndex]
        val left = target.copy(endMs = playheadMs)
        val right = TimelineSegment(
            id = newSegmentId,
            startMs = playheadMs,
            endMs = target.endMs
        )
        val updated = buildList(segments.size + 1) {
            for (i in segments.indices) {
                if (i == targetIndex) {
                    add(left)
                    add(right)
                } else {
                    add(segments[i])
                }
            }
        }
        return updated to right.id
    }

    /**
     * Removes [selectedSegmentId] when more than 1 segment remains.
     * Returns updated list and the next selected segment id.
     */
    fun deleteSegment(
        segments: List<TimelineSegment>,
        selectedSegmentId: String?
    ): Pair<List<TimelineSegment>, String?> {
        if (segments.size <= 1 || selectedSegmentId == null) return segments to selectedSegmentId
        val idx = segments.indexOfFirst { it.id == selectedSegmentId }
        if (idx < 0) return segments to selectedSegmentId
        val updated = segments.filterIndexed { i, _ -> i != idx }
        val nextSelected = updated.getOrNull(idx.coerceAtMost(updated.lastIndex))?.id
        return updated to nextSelected
    }

    /**
     * Returns inclusive [minStartMs .. maxEndMs] bounds for [segmentId] so adjacent segments never overlap.
     */
    fun segmentAllowedBounds(
        segments: List<TimelineSegment>,
        segmentId: String,
        totalDurationMs: Long
    ): Pair<Long, Long> {
        val safeDur = totalDurationMs.coerceAtLeast(MIN_SEGMENT_MS)
        val idx = segments.indexOfFirst { it.id == segmentId }
        if (idx < 0) return 0L to safeDur
        val minStart = if (idx > 0) segments[idx - 1].endMs else 0L
        val maxEnd = if (idx < segments.lastIndex) segments[idx + 1].startMs else safeDur
        return minStart.coerceIn(0L, safeDur) to maxEnd.coerceIn(minStart, safeDur)
    }

    fun trimSegmentStart(
        segments: List<TimelineSegment>,
        segmentId: String,
        newStartMs: Long,
        totalDurationMs: Long
    ): List<TimelineSegment> {
        val idx = segments.indexOfFirst { it.id == segmentId }
        if (idx < 0) return segments
        val seg = segments[idx]
        val (minStart, _) = segmentAllowedBounds(segments, segmentId, totalDurationMs)
        val clampedStart = newStartMs.coerceIn(minStart, (seg.endMs - MIN_SEGMENT_MS).coerceAtLeast(minStart))
        return segments.mapIndexed { i, item ->
            if (i == idx) item.copy(startMs = clampedStart) else item
        }
    }

    fun trimSegmentEnd(
        segments: List<TimelineSegment>,
        segmentId: String,
        newEndMs: Long,
        totalDurationMs: Long
    ): List<TimelineSegment> {
        val idx = segments.indexOfFirst { it.id == segmentId }
        if (idx < 0) return segments
        val seg = segments[idx]
        val (_, maxEnd) = segmentAllowedBounds(segments, segmentId, totalDurationMs)
        val clampedEnd = newEndMs.coerceIn((seg.startMs + MIN_SEGMENT_MS).coerceAtMost(maxEnd), maxEnd)
        return segments.mapIndexed { i, item ->
            if (i == idx) item.copy(endMs = clampedEnd) else item
        }
    }

    fun isSingleValidSegment(segments: List<TimelineSegment>): Boolean {
        return segments.size == 1 && segments[0].durationMs >= MIN_SEGMENT_MS
    }

    /**
     * Speed-sensitive timeline scrubbing:
     * - Slow drags stay fine-grained (sub-linear gain on long videos) for exact placement.
     * - Fast, sustained drags accelerate progressively so a 1-hour video can be crossed in a few swipes.
     */
    fun computeScrubDeltaMs(
        deltaPx: Float,
        dtMs: Long,
        sustainedFastMs: Long,
        trackWidthPx: Float,
        visibleSpanMs: Long,
        density: Float
    ): Long {
        if (abs(deltaPx) < 1e-4f || trackWidthPx <= 1f || visibleSpanMs <= 0L) return 0L
        val safeDtSec = dtMs.coerceIn(4L, 120L) / 1000f
        val safeDensity = density.coerceAtLeast(1f)
        val speedDpPerSec = (abs(deltaPx) / safeDensity) / safeDtSec
        val baseMsPerPx = visibleSpanMs.toDouble() / trackWidthPx.toDouble()

        val gain: Double = when {
            speedDpPerSec <= 45f -> {
                val slowT = (speedDpPerSec / 45f).toDouble()
                if (baseMsPerPx > 120.0) {
                    // Long zoomed-out timeline: damp slow micro-movements so user can land accurately
                    0.18 + 0.42 * slowT
                } else {
                    0.55 + 0.35 * slowT
                }
            }
            speedDpPerSec <= 220f -> {
                val midT = ((speedDpPerSec - 45f) / 175f).toDouble()
                val startGain = if (baseMsPerPx > 120.0) 0.60 else 0.90
                startGain + (1.15 - startGain) * midT
            }
            else -> {
                val fastRatio = ((speedDpPerSec - 220f) / 550f).coerceIn(0f, 1.8f).toDouble()
                val sustainedBoost = (sustainedFastMs.coerceAtLeast(0L) / 550.0).coerceIn(0.0, 1.4)
                1.15 + fastRatio * 1.45 + sustainedBoost * 1.25
            }
        }

        val rawDelta = deltaPx.toDouble() * baseMsPerPx * gain
        val rounded = rawDelta.roundToLong()
        return if (rounded == 0L && abs(deltaPx) > 0.35f) {
            if (deltaPx > 0f) 1L else -1L
        } else {
            rounded
        }
    }

    /**
     * Exponential friction decay for short release momentum after a fast scrub swipe.
     */
    fun decayMomentumVelocity(velocityMsPerSec: Float, dtSec: Float): Float {
        return velocityMsPerSec * exp((-MOMENTUM_FRICTION * dtSec).toDouble()).toFloat()
    }

    /**
     * Pinch-to-zoom around the playhead, allowing zoom down to single-frame inspection (~45 frames wide)
     * and pinching back out to the full domain [domainStartMs..domainEndMs] at zoomScale = 1f.
     */
    fun applyPinchZoom(
        viewport: TimelineViewport,
        zoomFactor: Float,
        playheadMs: Long,
        totalDurationMs: Long,
        sourceFps: Float = 30f,
        domainStartMs: Long = 0L,
        domainEndMs: Long = totalDurationMs
    ): TimelineViewport {
        val safeDur = totalDurationMs.coerceAtLeast(MIN_SEGMENT_MS)
        val domStart = domainStartMs.coerceIn(0L, (safeDur - MIN_SEGMENT_MS).coerceAtLeast(0L))
        val domEnd = domainEndMs.coerceIn((domStart + MIN_SEGMENT_MS).coerceAtMost(safeDur), safeDur)
        val domainSpan = (domEnd - domStart).coerceAtLeast(MIN_SEGMENT_MS)

        val safeFps = sourceFps.coerceIn(15f, 120f)
        val minSpanMs = ((45f / safeFps) * 1000f).toLong()
            .coerceIn(500L, 2_500L)
            .coerceAtMost(domainSpan)
        val maxZoom = (domainSpan.toFloat() / minSpanMs.toFloat()).coerceAtLeast(1f)

        val newZoom = (viewport.zoomScale * zoomFactor).coerceIn(1f, maxZoom)
        if (newZoom <= 1.01f || domainSpan <= minSpanMs) {
            return TimelineViewport(domStart, domEnd, 1f)
        }

        val oldSpan = viewport.visibleSpanMs.toDouble()
        val rawAnchorFrac = ((playheadMs - viewport.visibleStartMs).toDouble() / oldSpan).coerceIn(0.15, 0.85)
        // Gently pull playhead closer to comfortable middle zone when zooming in deeper
        val anchorFrac = if (zoomFactor > 1f) {
            rawAnchorFrac * 0.85 + 0.5 * 0.15
        } else {
            rawAnchorFrac
        }

        val newSpan = (domainSpan.toDouble() / newZoom.toDouble()).roundToLong().coerceIn(minSpanMs, domainSpan)
        val maxStart = (domEnd - newSpan).coerceAtLeast(domStart)
        val newStart = (playheadMs - (anchorFrac * newSpan).roundToLong()).coerceIn(domStart, maxStart)
        val newEnd = (newStart + newSpan).coerceAtMost(domEnd)
        return TimelineViewport(
            visibleStartMs = newStart,
            visibleEndMs = newEnd,
            zoomScale = newZoom
        )
    }

    /**
     * Keeps the visible part of the track following the white playhead line whenever zoomed in.
     * At 1x zoom, the track stays still across the whole domain [domainStartMs..domainEndMs].
     */
    fun followPlayhead(
        viewport: TimelineViewport,
        playheadMs: Long,
        totalDurationMs: Long,
        domainStartMs: Long = 0L,
        domainEndMs: Long = totalDurationMs
    ): TimelineViewport {
        val safeDur = totalDurationMs.coerceAtLeast(MIN_SEGMENT_MS)
        val domStart = domainStartMs.coerceIn(0L, (safeDur - MIN_SEGMENT_MS).coerceAtLeast(0L))
        val domEnd = domainEndMs.coerceIn((domStart + MIN_SEGMENT_MS).coerceAtMost(safeDur), safeDur)
        val domainSpan = (domEnd - domStart).coerceAtLeast(MIN_SEGMENT_MS)

        if (viewport.zoomScale <= 1.01f || viewport.visibleSpanMs >= domainSpan) {
            return TimelineViewport(domStart, domEnd, 1f)
        }
        val span = viewport.visibleSpanMs.coerceIn(1L, domainSpan)
        val maxStart = (domEnd - span).coerceAtLeast(domStart)
        val leftMargin = (span * 0.18).roundToLong()
        val rightMargin = (span * 0.82).roundToLong()

        var newStart = viewport.visibleStartMs.coerceIn(domStart, maxStart)
        if (playheadMs < newStart + leftMargin) {
            newStart = (playheadMs - leftMargin).coerceIn(domStart, maxStart)
        } else if (playheadMs > newStart + rightMargin) {
            newStart = (playheadMs - rightMargin).coerceIn(domStart, maxStart)
        }
        return TimelineViewport(
            visibleStartMs = newStart,
            visibleEndMs = (newStart + span).coerceAtMost(domEnd),
            zoomScale = viewport.zoomScale
        )
    }

    fun msToScreenX(ms: Long, viewport: TimelineViewport, trackWidthPx: Float): Float {
        if (trackWidthPx <= 0f || viewport.visibleSpanMs <= 0L) return 0f
        val frac = (ms - viewport.visibleStartMs).toDouble() / viewport.visibleSpanMs.toDouble()
        return (frac * trackWidthPx.toDouble()).toFloat()
    }

    fun screenXToMs(xPx: Float, viewport: TimelineViewport, trackWidthPx: Float, totalDurationMs: Long): Long {
        if (trackWidthPx <= 0f) return viewport.visibleStartMs
        val frac = (xPx / trackWidthPx).coerceIn(0f, 1f)
        return (viewport.visibleStartMs + (frac.toDouble() * viewport.visibleSpanMs.toDouble()).roundToLong())
            .coerceIn(0L, totalDurationMs.coerceAtLeast(0L))
    }

    /**
     * Fixed-center playhead coordinate conversion: playhead is always anchored at [trackWidthPx * 0.5f],
     * while video frames, audio waveform, and handles scroll horizontally beneath it.
     */
    fun centeredMsToScreenX(
        ms: Long,
        playheadMs: Long,
        visibleSpanMs: Long,
        trackWidthPx: Float
    ): Float {
        if (trackWidthPx <= 0f || visibleSpanMs <= 0L) return trackWidthPx * 0.5f
        val offsetFrac = (ms - playheadMs).toDouble() / visibleSpanMs.toDouble()
        return (trackWidthPx * 0.5f + (offsetFrac * trackWidthPx.toDouble()).toFloat())
    }

    fun centeredScreenXToMs(
        xPx: Float,
        playheadMs: Long,
        visibleSpanMs: Long,
        trackWidthPx: Float,
        totalDurationMs: Long,
        domainStartMs: Long = 0L,
        domainEndMs: Long = totalDurationMs
    ): Long {
        val safeDur = totalDurationMs.coerceAtLeast(0L)
        val domStart = domainStartMs.coerceIn(0L, safeDur)
        val domEnd = domainEndMs.coerceIn(domStart, safeDur)
        if (trackWidthPx <= 0f || visibleSpanMs <= 0L) return playheadMs.coerceIn(domStart, domEnd)
        val offsetFrac = (xPx - trackWidthPx * 0.5f).toDouble() / trackWidthPx.toDouble()
        return (playheadMs + (offsetFrac * visibleSpanMs.toDouble()).roundToLong())
            .coerceIn(domStart, domEnd)
    }

    fun centeredVisibleRangeMs(
        playheadMs: Long,
        visibleSpanMs: Long,
        totalDurationMs: Long,
        domainStartMs: Long = 0L,
        domainEndMs: Long = totalDurationMs
    ): Pair<Long, Long> {
        val safeDur = totalDurationMs.coerceAtLeast(MIN_SEGMENT_MS)
        val domStart = domainStartMs.coerceIn(0L, (safeDur - MIN_SEGMENT_MS).coerceAtLeast(0L))
        val domEnd = domainEndMs.coerceIn((domStart + MIN_SEGMENT_MS).coerceAtMost(safeDur), safeDur)
        val halfSpan = (visibleSpanMs.coerceAtLeast(1L)) / 2L
        val rawStart = (playheadMs - halfSpan).coerceIn(domStart, (domEnd - 1L).coerceAtLeast(domStart))
        val rawEnd = (playheadMs + halfSpan).coerceIn((rawStart + 1L).coerceAtMost(domEnd), domEnd)
        return rawStart to rawEnd
    }

    /**
     * Quantized thumbnail timestamps covering [visibleStartMs..visibleEndMs] at the appropriate
     * level of detail (sparse across 1-hour videos when zoomed out; dense when zoomed in).
     */
    fun computeVisibleThumbnailBuckets(
        visibleStartMs: Long,
        visibleEndMs: Long,
        totalDurationMs: Long,
        slotCount: Int,
        domainStartMs: Long = 0L,
        domainEndMs: Long = totalDurationMs
    ): Pair<Long, List<Long>> {
        val safeDur = totalDurationMs.coerceAtLeast(100L)
        val domStart = domainStartMs.coerceIn(0L, (safeDur - 100L).coerceAtLeast(0L))
        val domEnd = domainEndMs.coerceIn((domStart + 100L).coerceAtMost(safeDur), safeDur)
        val clampedStart = visibleStartMs.coerceIn(domStart, (domEnd - 1L).coerceAtLeast(domStart))
        val clampedEnd = visibleEndMs.coerceIn((clampedStart + 1L).coerceAtMost(domEnd), domEnd)
        val span = (clampedEnd - clampedStart).coerceAtLeast(1L)
        val safeSlots = slotCount.coerceIn(4, 16)
        val idealStep = (span.toDouble() / safeSlots.toDouble()).coerceAtLeast(100.0)

        var chosenStep = LOD_BUCKET_STEPS_MS.first()
        for (candidate in LOD_BUCKET_STEPS_MS) {
            if (candidate <= idealStep * 1.15) {
                chosenStep = candidate
            } else {
                break
            }
        }

        val firstBucket = (clampedStart / chosenStep) * chosenStep
        val buckets = mutableListOf<Long>()
        var t = firstBucket
        while (t <= clampedEnd + chosenStep && buckets.size <= safeSlots + 3) {
            buckets.add(t.coerceIn(domStart, (domEnd - 1L).coerceAtLeast(domStart)))
            t += chosenStep
        }
        return chosenStep to buckets.distinct()
    }
}

data class TimelineRulerTick(
    val sourceMs: Long,
    val displayMs: Long,
    val isMajor: Boolean
)

/**
 * Total kept duration across all active [segments].
 */
fun ClipTimelineMath.totalKeptDurationMs(
    segments: List<TimelineSegment>,
    fallbackTotalDurationMs: Long = 0L
): Long {
    if (segments.isEmpty()) return fallbackTotalDurationMs.coerceAtLeast(0L)
    return segments.sumOf { it.durationMs }.coerceAtLeast(0L)
}

/**
 * Converts an internal source timestamp [sourceMs] to CapCut-style display time:
 * - Single kept segment: `sourceMs - seg.startMs` (clamped to `0..seg.durationMs`).
 * - Multiple kept segments: total kept duration strictly before [sourceMs].
 */
fun ClipTimelineMath.sourceToDisplayMs(
    sourceMs: Long,
    segments: List<TimelineSegment>
): Long {
    if (segments.isEmpty()) return sourceMs.coerceAtLeast(0L)
    val sorted = if (segments.size <= 1) segments else segments.sortedBy { it.startMs }
    var accumulatedMs = 0L
    for (seg in sorted) {
        if (sourceMs <= seg.startMs) {
            return accumulatedMs
        }
        if (sourceMs < seg.endMs) {
            return accumulatedMs + (sourceMs - seg.startMs)
        }
        accumulatedMs += seg.durationMs
    }
    return accumulatedMs
}

private val RULER_MAJOR_STEPS_MS = longArrayOf(
    200L, 500L, 1_000L, 2_000L, 5_000L, 10_000L, 15_000L,
    30_000L, 60_000L, 120_000L, 300_000L, 600_000L, 1_800_000L, 3_600_000L
)

fun ClipTimelineMath.chooseRulerStepMs(
    visibleSpanMs: Long,
    maxMajorTicks: Int = 6
): Pair<Long, Long> {
    val safeSpan = visibleSpanMs.coerceAtLeast(200L)
    val safeMax = maxMajorTicks.coerceAtLeast(2)
    val major = RULER_MAJOR_STEPS_MS.firstOrNull { candidate ->
        safeSpan.toDouble() / candidate.toDouble() <= safeMax.toDouble()
    } ?: RULER_MAJOR_STEPS_MS.last()

    val minor = when (major) {
        200L -> 100L
        500L -> 100L
        1_000L -> 500L
        2_000L -> 1_000L
        5_000L -> 1_000L
        10_000L -> 2_000L
        15_000L -> 5_000L
        30_000L -> 10_000L
        60_000L -> 15_000L
        120_000L -> 30_000L
        300_000L -> 60_000L
        600_000L -> 120_000L
        else -> (major / 2L).coerceAtLeast(100L)
    }
    return major to minor
}

/**
 * Builds ruler ticks in display time mapped onto each kept segment's source coordinates.
 * Deleted gaps are skipped so the ruler counts continuously across kept parts starting at 0:00.
 */
fun ClipTimelineMath.computeDisplayRulerTicks(
    segments: List<TimelineSegment>,
    visibleStartSourceMs: Long,
    visibleEndSourceMs: Long,
    visibleSpanMs: Long,
    fallbackTotalDurationMs: Long
): Pair<Long, List<TimelineRulerTick>> {
    val safeTotal = fallbackTotalDurationMs.coerceAtLeast(MIN_SEGMENT_MS)
    val effectiveSegments = if (segments.isEmpty()) {
        listOf(TimelineSegment("fallback", 0L, safeTotal))
    } else {
        segments.sortedBy { it.startMs }
    }
    val (majorStep, minorStep) = chooseRulerStepMs(visibleSpanMs)
    val ticks = mutableListOf<TimelineRulerTick>()
    var segDisplayStart = 0L

    for (idx in effectiveSegments.indices) {
        val seg = effectiveSegments[idx]
        val segDisplayEnd = segDisplayStart + seg.durationMs
        if (seg.endMs >= visibleStartSourceMs && seg.startMs <= visibleEndSourceMs && seg.durationMs > 0L) {
            val clampedStartSrc = maxOf(visibleStartSourceMs, seg.startMs)
            val clampedEndSrc = minOf(visibleEndSourceMs, seg.endMs)
            val visDispStart = segDisplayStart + (clampedStartSrc - seg.startMs)
            val visDispEnd = segDisplayStart + (clampedEndSrc - seg.startMs)

            var d = (visDispStart / minorStep) * minorStep
            if (d < segDisplayStart) d += minorStep
            while (d <= visDispEnd) {
                if (d in segDisplayStart..segDisplayEnd) {
                    val srcMs = seg.startMs + (d - segDisplayStart)
                    ticks.add(
                        TimelineRulerTick(
                            sourceMs = srcMs,
                            displayMs = d,
                            isMajor = (d % majorStep == 0L)
                        )
                    )
                }
                d += minorStep
            }

            if (idx == effectiveSegments.lastIndex &&
                visDispEnd == segDisplayEnd &&
                segDisplayEnd % majorStep != 0L
            ) {
                ticks.add(
                    TimelineRulerTick(
                        sourceMs = seg.endMs,
                        displayMs = segDisplayEnd,
                        isMajor = true
                    )
                )
            }
        }
        segDisplayStart = segDisplayEnd
    }

    return majorStep to ticks
}

