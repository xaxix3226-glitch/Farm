package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.repository.ThumbnailRepository
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.TimeUtil
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private enum class TimelineGestureMode {
    PENDING,
    SCRUB,
    TRIM_START,
    TRIM_END,
    PINCH
}

/**
 * CapCut-style fixed-center playhead timeline:
 * - The white vertical playhead line stays FIXED in the exact horizontal center of the canvas.
 * - Dragging scrolls the video filmstrip, vertical-bar audio waveform, and lime edge handles underneath it,
 *   with zero release fling/momentum.
 * - Selected range sits between two lime bars; outside areas are dimmed.
 * - Pinching zooms cleanly around the fixed center playhead.
 */
@Composable
fun ClipTimeline(
    sourceUri: String,
    totalDurationMs: Long,
    sourceFps: Float,
    segments: List<TimelineSegment>,
    selectedSegmentId: String?,
    playheadMs: Long,
    waveformState: WaveformUiState,
    thumbnailRepository: ThumbnailRepository,
    onSelectSegment: (String) -> Unit,
    onSeekTo: (Long) -> Unit,
    onScrubStart: () -> Unit,
    onScrubProgress: (Long) -> Unit,
    onScrubEnd: (Long) -> Unit,
    onTrimStart: () -> Unit,
    onTrimStartEdge: (Long) -> Unit,
    onTrimEndEdge: (Long) -> Unit,
    onZoomChanged: (Float) -> Unit = {},
    domainStartMs: Long = 0L,
    domainEndMs: Long = totalDurationMs,
    modifier: Modifier = Modifier
) {
    val safeDuration = totalDurationMs.coerceAtLeast(ClipTimelineMath.MIN_SEGMENT_MS)
    val safeDomStart = domainStartMs.coerceIn(0L, (safeDuration - ClipTimelineMath.MIN_SEGMENT_MS).coerceAtLeast(0L))
    val safeDomEnd = domainEndMs.coerceIn((safeDomStart + ClipTimelineMath.MIN_SEGMENT_MS).coerceAtMost(safeDuration), safeDuration)
    val density = LocalDensity.current
    val densityVal = density.density

    val latestSegments by rememberUpdatedState(segments)
    val latestSelectedSegmentId by rememberUpdatedState(selectedSegmentId)
    val latestOnSelectSegment by rememberUpdatedState(onSelectSegment)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val latestOnScrubStart by rememberUpdatedState(onScrubStart)
    val latestOnScrubProgress by rememberUpdatedState(onScrubProgress)
    val latestOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val latestOnTrimStart by rememberUpdatedState(onTrimStart)
    val latestOnTrimStartEdge by rememberUpdatedState(onTrimStartEdge)
    val latestOnTrimEndEdge by rememberUpdatedState(onTrimEndEdge)
    val latestOnZoomChanged by rememberUpdatedState(onZoomChanged)

    var viewport by remember(sourceUri, safeDuration, safeDomStart, safeDomEnd) {
        mutableStateOf(TimelineViewport(safeDomStart, safeDomEnd, 1f))
    }
    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var isGestureActive by remember { mutableStateOf(false) }
    var activeTrimEdge by remember { mutableStateOf<Int?>(null) }
    var localPlayheadMs by remember(sourceUri) {
        mutableLongStateOf(playheadMs.coerceIn(safeDomStart, safeDomEnd))
    }
    val textMeasurer = rememberTextMeasurer()
    val sortedSegments = remember(segments) { segments.sortedBy { it.startMs } }
    val selectedSegment = remember(sortedSegments, selectedSegmentId) {
        sortedSegments.find { it.id == selectedSegmentId }
    }
    val totalKeptMs = remember(sortedSegments, safeDuration) {
        ClipTimelineMath.totalKeptDurationMs(sortedSegments, safeDuration)
    }

    LaunchedEffect(viewport.zoomScale) {
        latestOnZoomChanged(viewport.zoomScale)
    }

    LaunchedEffect(playheadMs, safeDomStart, safeDomEnd, isGestureActive) {
        if (!isGestureActive) {
            localPlayheadMs = playheadMs.coerceIn(safeDomStart, safeDomEnd)
        }
    }

    val thumbCache = remember(sourceUri) {
        mutableStateMapOf<Long, Bitmap>().apply {
            putAll(thumbnailRepository.snapshotTimelineCache())
        }
    }

    val tileMinWidthPx = with(density) { 46.dp.toPx() }
    val visibleRange = remember(localPlayheadMs, viewport.visibleSpanMs, safeDuration, safeDomStart, safeDomEnd) {
        ClipTimelineMath.centeredVisibleRangeMs(
            playheadMs = localPlayheadMs,
            visibleSpanMs = viewport.visibleSpanMs,
            totalDurationMs = safeDuration,
            domainStartMs = safeDomStart,
            domainEndMs = safeDomEnd
        )
    }

    LaunchedEffect(sourceUri, visibleRange, safeDuration, safeDomStart, safeDomEnd, trackWidthPx) {
        if (sourceUri.isBlank() || trackWidthPx <= 1f) return@LaunchedEffect
        val slotCount = (trackWidthPx / tileMinWidthPx).toInt().coerceIn(6, 14)
        val (_, buckets) = ClipTimelineMath.computeVisibleThumbnailBuckets(
            visibleStartMs = visibleRange.first,
            visibleEndMs = visibleRange.second,
            totalDurationMs = safeDuration,
            slotCount = slotCount,
            domainStartMs = safeDomStart,
            domainEndMs = safeDomEnd
        )
        for (bucketMs in buckets) {
            if (!thumbCache.containsKey(bucketMs)) {
                val decoded = thumbnailRepository.getTimelineFrameAt(
                    uriString = sourceUri,
                    bucketMs = bucketMs,
                    targetWidth = 112,
                    targetHeight = 64
                )
                if (decoded != null) {
                    thumbCache[bucketMs] = decoded
                }
            }
        }
        thumbnailRepository.evictTimelineOutside(visibleRange.first, visibleRange.second)
        if (thumbCache.size > 36) {
            val span = viewport.visibleSpanMs.coerceAtLeast(1_000L)
            val keepMin = (visibleRange.first - span).coerceAtLeast(safeDomStart)
            val keepMax = (visibleRange.second + span).coerceAtMost(safeDomEnd)
            val keysToDrop = thumbCache.keys.filter { it < keepMin || it > keepMax }
            keysToDrop.forEach { thumbCache.remove(it) }
        }
    }

    val trimHandleHitPx = with(density) { 26.dp.toPx() }
    val videoHeightDp = 50.dp
    val waveformHeightDp = 28.dp
    val trackGapDp = 3.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("clip_timeline"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Timeline ruler in display time (first kept frame = 0:00)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .semantics {
                    contentDescription = "Timeline ruler from 0:00 to ${TimeUtil.formatMs(totalKeptMs)}"
                }
                .testTag("clip_timeline_ruler")
        ) {
            val w = size.width
            val h = size.height
            val spanMs = viewport.visibleSpanMs
            val centerPlayhead = localPlayheadMs
            val trackStartX = ClipTimelineMath.centeredMsToScreenX(safeDomStart, centerPlayhead, spanMs, w)
            val trackEndX = ClipTimelineMath.centeredMsToScreenX(safeDomEnd, centerPlayhead, spanMs, w)
            val visibleLeftX = trackStartX.coerceIn(0f, w)
            val visibleRightX = trackEndX.coerceIn(visibleLeftX, w)

            if (visibleRightX > visibleLeftX) {
                val baseY = h - 1.dp.toPx()
                drawLine(
                    color = DividerColor,
                    start = Offset(visibleLeftX, baseY),
                    end = Offset(visibleRightX, baseY),
                    strokeWidth = 1.dp.toPx()
                )

                val visLeftSrc = ClipTimelineMath.centeredScreenXToMs(
                    xPx = visibleLeftX,
                    playheadMs = centerPlayhead,
                    visibleSpanMs = spanMs,
                    trackWidthPx = w,
                    totalDurationMs = safeDuration,
                    domainStartMs = safeDomStart,
                    domainEndMs = safeDomEnd
                )
                val visRightSrc = ClipTimelineMath.centeredScreenXToMs(
                    xPx = visibleRightX,
                    playheadMs = centerPlayhead,
                    visibleSpanMs = spanMs,
                    trackWidthPx = w,
                    totalDurationMs = safeDuration,
                    domainStartMs = safeDomStart,
                    domainEndMs = safeDomEnd
                )
                val (majorStep, ticks) = ClipTimelineMath.computeDisplayRulerTicks(
                    segments = sortedSegments,
                    visibleStartSourceMs = visLeftSrc,
                    visibleEndSourceMs = visRightSrc,
                    visibleSpanMs = spanMs,
                    fallbackTotalDurationMs = safeDuration
                )

                val rulerTextStyle = TextStyle(
                    color = TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                )
                val minorTickH = 4.dp.toPx()
                val majorTickH = 7.dp.toPx()
                val minLabelGapPx = 8.dp.toPx()
                var lastLabelRightX = Float.NEGATIVE_INFINITY

                for (tick in ticks) {
                    val x = ClipTimelineMath.centeredMsToScreenX(tick.sourceMs, centerPlayhead, spanMs, w)
                    if (x < visibleLeftX - 1f || x > visibleRightX + 1f) continue
                    val tickH = if (tick.isMajor) majorTickH else minorTickH
                    drawLine(
                        color = if (tick.isMajor) TextSecondary.copy(alpha = 0.85f) else TextSecondary.copy(alpha = 0.4f),
                        start = Offset(x, baseY - tickH),
                        end = Offset(x, baseY),
                        strokeWidth = 1.dp.toPx()
                    )
                    if (tick.isMajor) {
                        val label = if (majorStep < 1_000L) {
                            TimeUtil.formatMsWithTenths(tick.displayMs)
                        } else {
                            TimeUtil.formatMs(tick.displayMs)
                        }
                        val measured = textMeasurer.measure(label, style = rulerTextStyle)
                        val labelW = measured.size.width.toFloat()
                        val rawX = x - labelW / 2f
                        val labelX = rawX.coerceIn(0f, (w - labelW).coerceAtLeast(0f))
                        if (labelX >= lastLabelRightX + minLabelGapPx) {
                            drawText(
                                textLayoutResult = measured,
                                topLeft = Offset(
                                    labelX,
                                    (baseY - majorTickH - measured.size.height - 1.dp.toPx()).coerceAtLeast(0f)
                                )
                            )
                            lastLabelRightX = labelX + labelW
                        }
                    }
                }
            }

            drawLine(
                color = TextPrimary,
                start = Offset(w * 0.5f, 0f),
                end = Offset(w * 0.5f, h),
                strokeWidth = 2.dp.toPx()
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(videoHeightDp + trackGapDp + waveformHeightDp)
                .clip(RoundedCornerShape(10.dp))
                .background(Ground)
                .onSizeChanged { size ->
                    trackWidthPx = size.width.toFloat()
                }
                .semantics {
                    contentDescription = "Clip timeline with fixed center playhead. Drag track to scrub, pinch to zoom, drag lime edge bars to trim."
                }
                .pointerInput(sourceUri, safeDuration, sourceFps, safeDomStart, safeDomEnd) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val widthPx = size.width.toFloat().coerceAtLeast(1f)
                        val spanMs = viewport.visibleSpanMs
                        val curSegs = latestSegments
                        val selId = latestSelectedSegmentId
                        val selectedSeg = curSegs.find { it.id == selId }

                        var hitEdge = 0
                        if (selectedSeg != null) {
                            val sx = ClipTimelineMath.centeredMsToScreenX(selectedSeg.startMs, localPlayheadMs, spanMs, widthPx)
                            val ex = ClipTimelineMath.centeredMsToScreenX(selectedSeg.endMs, localPlayheadMs, spanMs, widthPx)
                            val distStart = abs(down.position.x - sx)
                            val distEnd = abs(down.position.x - ex)
                            if (distStart <= trimHandleHitPx && distEnd <= trimHandleHitPx) {
                                hitEdge = if (distStart <= distEnd) -1 else 1
                            } else if (distStart <= trimHandleHitPx) {
                                hitEdge = -1
                            } else if (distEnd <= trimHandleHitPx) {
                                hitEdge = 1
                            }
                        }

                        val touchSlop = viewConfiguration.touchSlop
                        var mode = TimelineGestureMode.PENDING
                        var lastX = down.position.x
                        var lastTimeMs = down.uptimeMillis
                        var sustainedFastMs = 0L
                        var trimStartEdgeMs = (selectedSeg?.startMs ?: safeDomStart).coerceIn(safeDomStart, safeDomEnd)
                        var trimEndEdgeMs = (selectedSeg?.endMs ?: safeDomEnd).coerceIn(safeDomStart, safeDomEnd)

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break

                            if (pressed.size >= 2) {
                                if (mode == TimelineGestureMode.SCRUB ||
                                    mode == TimelineGestureMode.TRIM_START ||
                                    mode == TimelineGestureMode.TRIM_END
                                ) {
                                    latestOnScrubEnd(localPlayheadMs)
                                }
                                    mode = TimelineGestureMode.PINCH
                                    isGestureActive = true
                                    activeTrimEdge = null
                                    val zoomFactor = event.calculateZoom()
                                    if (abs(zoomFactor - 1f) > 0.002f) {
                                        viewport = ClipTimelineMath.applyPinchZoom(
                                            viewport = viewport,
                                            zoomFactor = zoomFactor,
                                            playheadMs = localPlayheadMs,
                                            totalDurationMs = safeDuration,
                                            sourceFps = sourceFps,
                                            domainStartMs = safeDomStart,
                                            domainEndMs = safeDomEnd
                                        )
                                        pressed.forEach { it.consume() }
                                    }
                                    continue
                                }

                                if (mode == TimelineGestureMode.PINCH) {
                                    pressed.forEach { it.consume() }
                                    continue
                                }

                                val change = pressed.first()
                                if (mode == TimelineGestureMode.PENDING) {
                                    val movedDist = hypot(
                                        change.position.x - down.position.x,
                                        change.position.y - down.position.y
                                    )
                                    if (movedDist <= touchSlop) {
                                        lastTimeMs = change.uptimeMillis
                                        continue
                                    }
                                    isGestureActive = true
                                    mode = when (hitEdge) {
                                        -1 -> {
                                            activeTrimEdge = -1
                                            latestOnTrimStart()
                                            TimelineGestureMode.TRIM_START
                                        }
                                        1 -> {
                                            activeTrimEdge = 1
                                            latestOnTrimStart()
                                            TimelineGestureMode.TRIM_END
                                        }
                                        else -> {
                                            activeTrimEdge = null
                                            latestOnScrubStart()
                                            TimelineGestureMode.SCRUB
                                        }
                                    }
                                    lastX = down.position.x
                                    lastTimeMs = down.uptimeMillis
                                }

                            val stepDx = change.position.x - lastX
                            val dtMs = (change.uptimeMillis - lastTimeMs).coerceAtLeast(1L)
                            lastX = change.position.x
                            lastTimeMs = change.uptimeMillis

                            when (mode) {
                                TimelineGestureMode.TRIM_START -> {
                                    val activeSpan = viewport.visibleSpanMs
                                    val segsNow = latestSegments
                                    val activeId = latestSelectedSegmentId
                                    val segNow = segsNow.find { it.id == activeId }
                                    if (activeId != null && segNow != null) {
                                        val (minBoundRaw, _) = ClipTimelineMath.segmentAllowedBounds(segsNow, activeId, safeDuration)
                                        val minBound = minBoundRaw.coerceAtLeast(safeDomStart)
                                        val maxStart = (segNow.endMs - ClipTimelineMath.MIN_SEGMENT_MS).coerceAtLeast(minBound)
                                        val deltaMs = ((stepDx.toDouble() / widthPx.toDouble()) * activeSpan.toDouble()).roundToLong()
                                        trimStartEdgeMs = (trimStartEdgeMs + deltaMs).coerceIn(minBound, maxStart)
                                        latestOnTrimStartEdge(trimStartEdgeMs)
                                        latestOnScrubProgress(trimStartEdgeMs)
                                    }
                                    change.consume()
                                }
                                TimelineGestureMode.TRIM_END -> {
                                    val activeSpan = viewport.visibleSpanMs
                                    val segsNow = latestSegments
                                    val activeId = latestSelectedSegmentId
                                    val segNow = segsNow.find { it.id == activeId }
                                    if (activeId != null && segNow != null) {
                                        val (_, maxBoundRaw) = ClipTimelineMath.segmentAllowedBounds(segsNow, activeId, safeDuration)
                                        val maxBound = maxBoundRaw.coerceAtMost(safeDomEnd)
                                        val minEnd = (segNow.startMs + ClipTimelineMath.MIN_SEGMENT_MS).coerceAtMost(maxBound)
                                        val deltaMs = ((stepDx.toDouble() / widthPx.toDouble()) * activeSpan.toDouble()).roundToLong()
                                        trimEndEdgeMs = (trimEndEdgeMs + deltaMs).coerceIn(minEnd, maxBound)
                                        latestOnTrimEndEdge(trimEndEdgeMs)
                                        latestOnScrubProgress(trimEndEdgeMs)
                                    }
                                    change.consume()
                                }
                                TimelineGestureMode.SCRUB -> {
                                    // Track scrolls under fixed center playhead: swipe left moves playhead forward (+ms)
                                    val activeSpan = viewport.visibleSpanMs
                                    val speedDpPerSec = (abs(stepDx) / densityVal) / (dtMs.coerceIn(4L, 120L) / 1000f)
                                    sustainedFastMs = when {
                                        speedDpPerSec >= 220f -> (sustainedFastMs + dtMs).coerceAtMost(2_000L)
                                        speedDpPerSec < 90f -> 0L
                                        else -> (sustainedFastMs - dtMs / 2L).coerceAtLeast(0L)
                                    }
                                    val deltaMs = ClipTimelineMath.computeScrubDeltaMs(
                                        deltaPx = -stepDx,
                                        dtMs = dtMs,
                                        sustainedFastMs = sustainedFastMs,
                                        trackWidthPx = widthPx,
                                        visibleSpanMs = activeSpan,
                                        density = densityVal
                                    )
                                    val nextPlayhead = (localPlayheadMs + deltaMs).coerceIn(safeDomStart, safeDomEnd)
                                    localPlayheadMs = nextPlayhead
                                    latestOnScrubProgress(nextPlayhead)
                                    change.consume()
                                }
                                else -> Unit
                            }
                        }

                        // Gesture released: stop instantaneously (no momentum/fling)
                        when (mode) {
                            TimelineGestureMode.PENDING -> {
                                val tapMs = ClipTimelineMath.centeredScreenXToMs(
                                    xPx = down.position.x,
                                    playheadMs = localPlayheadMs,
                                    visibleSpanMs = viewport.visibleSpanMs,
                                    trackWidthPx = widthPx,
                                    totalDurationMs = safeDuration,
                                    domainStartMs = safeDomStart,
                                    domainEndMs = safeDomEnd
                                )
                                val tappedSeg = ClipTimelineMath.findSegmentAt(latestSegments, tapMs)
                                if (tappedSeg != null && tappedSeg.id != latestSelectedSegmentId) {
                                    latestOnSelectSegment(tappedSeg.id)
                                } else {
                                    localPlayheadMs = tapMs
                                    latestOnSeekTo(tapMs)
                                }
                            }
                            TimelineGestureMode.TRIM_START,
                            TimelineGestureMode.TRIM_END,
                            TimelineGestureMode.SCRUB -> {
                                latestOnScrubEnd(localPlayheadMs)
                                activeTrimEdge = null
                                isGestureActive = false
                            }
                            TimelineGestureMode.PINCH -> {
                                activeTrimEdge = null
                                isGestureActive = false
                            }
                        }
                    }
                }
                .testTag("clip_timeline_canvas")
        ) {
            val w = size.width
            val totalH = size.height
            val videoH = videoHeightDp.toPx().coerceAtMost(totalH * 0.65f)
            val gapPx = trackGapDp.toPx()
            val waveTop = (videoH + gapPx).coerceAtMost(totalH)
            val waveH = (totalH - waveTop).coerceAtLeast(1f)
            val spanMs = viewport.visibleSpanMs
            val centerPlayhead = localPlayheadMs

            // Track bounds in screen coordinates (beyond domainStartMs..domainEndMs stays Ground)
            val trackStartX = ClipTimelineMath.centeredMsToScreenX(safeDomStart, centerPlayhead, spanMs, w)
            val trackEndX = ClipTimelineMath.centeredMsToScreenX(safeDomEnd, centerPlayhead, spanMs, w)
            val visibleLeftX = trackStartX.coerceIn(0f, w)
            val visibleRightX = trackEndX.coerceIn(visibleLeftX, w)

            // 1. Video filmstrip track (clips scrolled under fixed center playhead)
            if (visibleRightX > visibleLeftX) {
                drawRect(
                    color = Raised.copy(alpha = 0.55f),
                    topLeft = Offset(visibleLeftX, 0f),
                    size = Size(visibleRightX - visibleLeftX, videoH)
                )
            }
            val visRange = ClipTimelineMath.centeredVisibleRangeMs(
                playheadMs = centerPlayhead,
                visibleSpanMs = spanMs,
                totalDurationMs = safeDuration,
                domainStartMs = safeDomStart,
                domainEndMs = safeDomEnd
            )
            clipRect(visibleLeftX, 0f, visibleRightX, videoH) {
                val slotCount = (w / tileMinWidthPx).toInt().coerceIn(6, 14)
                val (stepMs, buckets) = ClipTimelineMath.computeVisibleThumbnailBuckets(
                    visibleStartMs = visRange.first,
                    visibleEndMs = visRange.second,
                    totalDurationMs = safeDuration,
                    slotCount = slotCount,
                    domainStartMs = safeDomStart,
                    domainEndMs = safeDomEnd
                )
                for (idx in buckets.indices) {
                    val bucketMs = buckets[idx]
                    val slotStartMs = bucketMs.coerceAtLeast(safeDomStart)
                    val nextBucket = buckets.getOrNull(idx + 1)
                    val slotEndMs = if (nextBucket != null) {
                        minOf(slotStartMs + stepMs, nextBucket, safeDomEnd)
                    } else {
                        (slotStartMs + stepMs).coerceAtMost(safeDomEnd)
                    }
                    if (slotEndMs <= slotStartMs) continue
                    val leftPx = ClipTimelineMath.centeredMsToScreenX(slotStartMs, centerPlayhead, spanMs, w)
                    val rightPx = ClipTimelineMath.centeredMsToScreenX(slotEndMs, centerPlayhead, spanMs, w).coerceAtLeast(leftPx + 1f)
                    if (rightPx < visibleLeftX || leftPx > visibleRightX) continue
                    val bmp = thumbCache[bucketMs] ?: findNearestCachedBitmap(thumbCache, bucketMs, safeDomStart, safeDomEnd)
                    if (bmp != null) {
                        drawImage(
                            image = bmp.asImageBitmap(),
                            dstOffset = IntOffset(leftPx.roundToInt(), 0),
                            dstSize = IntSize(
                                (rightPx - leftPx).roundToInt().coerceAtLeast(1),
                                videoH.roundToInt().coerceAtLeast(1)
                            ),
                            filterQuality = FilterQuality.Low
                        )
                    }
                    drawLine(
                        color = Ground.copy(alpha = 0.45f),
                        start = Offset(rightPx, 0f),
                        end = Offset(rightPx, videoH),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }

            // 2. Audio waveform track directly under video track (vertical bars)
            if (visibleRightX > visibleLeftX) {
                drawRect(
                    color = Surface,
                    topLeft = Offset(visibleLeftX, waveTop),
                    size = Size(visibleRightX - visibleLeftX, waveH)
                )
            }
            val waveCenterY = waveTop + waveH / 2f
            val bins = when (waveformState) {
                is WaveformUiState.Ready -> waveformState.bins
                else -> emptyList()
            }
            if (bins.isNotEmpty() && visibleRightX > visibleLeftX) {
                val binCount = bins.size
                val msPerBin = safeDuration.toDouble() / binCount.toDouble()
                val firstBin = ((visRange.first.toDouble() / msPerBin).toInt() - 2).coerceIn(0, binCount - 1)
                val lastBin = ((visRange.second.toDouble() / msPerBin).toInt() + 2).coerceIn(firstBin, binCount - 1)
                val maxHalfH = (waveH * 0.42f).coerceAtLeast(2f)
                val minHalfH = 1.5.dp.toPx()

                clipRect(visibleLeftX, waveTop, visibleRightX, waveTop + waveH) {
                    for (i in firstBin..lastBin) {
                        val binStartMs = (i * msPerBin).roundToLong()
                        val binEndMs = ((i + 1) * msPerBin).roundToLong()
                        val binMidMs = (binStartMs + binEndMs) / 2L
                        val sx = ClipTimelineMath.centeredMsToScreenX(binStartMs, centerPlayhead, spanMs, w)
                        val ex = ClipTimelineMath.centeredMsToScreenX(binEndMs, centerPlayhead, spanMs, w)
                        val slotW = (ex - sx).coerceAtLeast(1.5f)
                        val barW = (slotW * 0.62f).coerceIn(1.5f, 5.dp.toPx())
                        val barX = sx + (slotW - barW) / 2f
                        val norm = bins[i].coerceIn(0f, 1f)
                        val halfH = (norm * maxHalfH).coerceAtLeast(minHalfH)
                        val insideKept = segments.any { binMidMs in it.startMs..it.endMs }
                        val barColor = if (insideKept) {
                            Accent.copy(alpha = 0.35f + norm * 0.65f)
                        } else {
                            TextSecondary.copy(alpha = 0.22f)
                        }
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(barX, waveCenterY - halfH),
                            size = Size(barW, halfH * 2f),
                            cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                        )
                    }
                }
            } else if (visibleRightX > visibleLeftX) {
                drawLine(
                    color = TextSecondary.copy(alpha = 0.28f),
                    start = Offset(visibleLeftX, waveCenterY),
                    end = Offset(visibleRightX, waveCenterY),
                    strokeWidth = 1.5.dp.toPx()
                )
            }

            // 3. Dim outside-segment regions (strictly within domain; outside domain is not drawn)
            val sortedSegs = segments.sortedBy { it.startMs }
            var cursorMs = safeDomStart
            for (seg in sortedSegs) {
                if (seg.startMs > cursorMs) {
                    val gapL = ClipTimelineMath.centeredMsToScreenX(cursorMs, centerPlayhead, spanMs, w).coerceIn(visibleLeftX, visibleRightX)
                    val gapR = ClipTimelineMath.centeredMsToScreenX(seg.startMs, centerPlayhead, spanMs, w).coerceIn(visibleLeftX, visibleRightX)
                    if (gapR > gapL) {
                        drawRect(
                            color = Ground.copy(alpha = 0.72f),
                            topLeft = Offset(gapL, 0f),
                            size = Size(gapR - gapL, totalH)
                        )
                    }
                }
                cursorMs = maxOf(cursorMs, seg.endMs)
            }
            if (cursorMs < safeDomEnd) {
                val gapL = ClipTimelineMath.centeredMsToScreenX(cursorMs, centerPlayhead, spanMs, w).coerceIn(visibleLeftX, visibleRightX)
                val gapR = ClipTimelineMath.centeredMsToScreenX(safeDomEnd, centerPlayhead, spanMs, w).coerceIn(visibleLeftX, visibleRightX)
                if (gapR > gapL) {
                    drawRect(
                        color = Ground.copy(alpha = 0.72f),
                        topLeft = Offset(gapL, 0f),
                        size = Size(gapR - gapL, totalH)
                    )
                }
            }

            // 4. Segment outlines & lime left/right edge bars
            val handleW = 10.dp.toPx()
            val selectedStrokeW = 2.dp.toPx()
            val unselectedStrokeW = 1.dp.toPx()

            for (seg in sortedSegs) {
                val sx = ClipTimelineMath.centeredMsToScreenX(seg.startMs, centerPlayhead, spanMs, w)
                val ex = ClipTimelineMath.centeredMsToScreenX(seg.endMs, centerPlayhead, spanMs, w)
                if (ex < visibleLeftX || sx > visibleRightX) continue
                val drawL = sx.coerceIn(visibleLeftX, visibleRightX)
                val drawR = ex.coerceIn(drawL, visibleRightX)
                val segW = (drawR - drawL).coerceAtLeast(1f)
                val isSelected = seg.id == selectedSegmentId

                if (isSelected) {
                    drawRoundRect(
                        color = Accent,
                        topLeft = Offset(drawL, selectedStrokeW / 2f),
                        size = Size(segW, videoH - selectedStrokeW),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                        style = Stroke(width = selectedStrokeW)
                    )
                    if (sx in -handleW..w + handleW) {
                        val hl = sx.coerceIn(0f, (w - handleW).coerceAtLeast(0f))
                        drawRoundRect(
                            color = Accent,
                            topLeft = Offset(hl, 0f),
                            size = Size(handleW, videoH),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                        drawLine(
                            color = Ground,
                            start = Offset(hl + handleW * 0.5f, videoH * 0.28f),
                            end = Offset(hl + handleW * 0.5f, videoH * 0.72f),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                    if (ex in -handleW..w + handleW) {
                        val hr = (ex - handleW).coerceIn(0f, (w - handleW).coerceAtLeast(0f))
                        drawRoundRect(
                            color = Accent,
                            topLeft = Offset(hr, 0f),
                            size = Size(handleW, videoH),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                        drawLine(
                            color = Ground,
                            start = Offset(hr + handleW * 0.5f, videoH * 0.28f),
                            end = Offset(hr + handleW * 0.5f, videoH * 0.72f),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                } else {
                    drawRect(
                        color = TextSecondary.copy(alpha = 0.45f),
                        topLeft = Offset(drawL, 0f),
                        size = Size(segW, videoH),
                        style = Stroke(width = unselectedStrokeW)
                    )
                }
            }

            // 5. Fixed center white vertical playhead line across video + waveform
            val playheadX = w * 0.5f
            val capHalfW = 5.dp.toPx()
            val capH = 7.dp.toPx()
            val capPath = Path().apply {
                moveTo(playheadX - capHalfW, 0f)
                lineTo(playheadX + capHalfW, 0f)
                lineTo(playheadX, capH)
                close()
            }
            drawPath(path = capPath, color = TextPrimary)
            drawLine(
                color = TextPrimary,
                start = Offset(playheadX, 0f),
                end = Offset(playheadX, totalH),
                strokeWidth = 2.dp.toPx()
            )
        }

        // Drag-handle time readouts in display time (aligned beneath the selected segment's handles)
        val startHandleLabel = selectedSegment?.let { seg ->
            val dispMs = ClipTimelineMath.sourceToDisplayMs(seg.startMs, sortedSegments)
            if (activeTrimEdge == -1 || viewport.zoomScale >= 4f) {
                TimeUtil.formatMsWithTenths(dispMs)
            } else {
                TimeUtil.formatMs(dispMs)
            }
        }
        val endHandleLabel = selectedSegment?.let { seg ->
            val dispMs = ClipTimelineMath.sourceToDisplayMs(seg.endMs, sortedSegments)
            if (activeTrimEdge == 1 || viewport.zoomScale >= 4f) {
                TimeUtil.formatMsWithTenths(dispMs)
            } else {
                TimeUtil.formatMs(dispMs)
            }
        }
        if (selectedSegment != null && startHandleLabel != null && endHandleLabel != null) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .semantics {
                        contentDescription = "Clip handles $startHandleLabel to $endHandleLabel"
                    }
                    .testTag("clip_timeline_handle_readouts")
            ) {
                val w = size.width
                val h = size.height
                val spanMs = viewport.visibleSpanMs
                val sx = ClipTimelineMath.centeredMsToScreenX(selectedSegment.startMs, localPlayheadMs, spanMs, w)
                val ex = ClipTimelineMath.centeredMsToScreenX(selectedSegment.endMs, localPlayheadMs, spanMs, w)

                val padX = 6.dp.toPx()
                val padY = 1.5.dp.toPx()
                val tickH = 3.dp.toPx()
                val minGapPx = 4.dp.toPx()
                val startActive = activeTrimEdge == -1
                val endActive = activeTrimEdge == 1

                val startMeasured = textMeasurer.measure(
                    startHandleLabel,
                    style = TextStyle(
                        color = if (startActive) OnAccent else TextPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                )
                val endMeasured = textMeasurer.measure(
                    endHandleLabel,
                    style = TextStyle(
                        color = if (endActive) OnAccent else TextPrimary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                )

                val startPillW = startMeasured.size.width + padX * 2f
                val endPillW = endMeasured.size.width + padX * 2f
                val pillTop = tickH
                val pillH = (h - pillTop).coerceAtLeast(10f)
                val startVisible = sx in -20f..(w + 20f)
                val endVisible = ex in -20f..(w + 20f)

                val startX = (sx - startPillW * 0.5f).coerceIn(0f, (w - startPillW).coerceAtLeast(0f))
                val endX = (ex - endPillW * 0.5f).coerceIn(0f, (w - endPillW).coerceAtLeast(0f))

                val overlap = startVisible && endVisible && (startX + startPillW + minGapPx > endX)
                val drawStart = startVisible && (!overlap || activeTrimEdge != 1)
                val drawEnd = endVisible && (!overlap || activeTrimEdge == 1)

                if (drawStart) {
                    val anchorX = sx.coerceIn(0f, w)
                    drawLine(
                        color = Accent,
                        start = Offset(anchorX, 0f),
                        end = Offset(anchorX, pillTop),
                        strokeWidth = 1.5.dp.toPx()
                    )
                    drawRoundRect(
                        color = if (startActive) Accent else Raised,
                        topLeft = Offset(startX, pillTop),
                        size = Size(startPillW, pillH),
                        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                    )
                    drawRoundRect(
                        color = if (startActive) Accent else Accent.copy(alpha = 0.6f),
                        topLeft = Offset(startX, pillTop),
                        size = Size(startPillW, pillH),
                        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                        style = Stroke(width = 1.dp.toPx())
                    )
                    drawText(
                        textLayoutResult = startMeasured,
                        topLeft = Offset(
                            startX + padX,
                            (pillTop + (pillH - startMeasured.size.height) * 0.5f).coerceAtLeast(pillTop + padY * 0.25f)
                        )
                    )
                }

                if (drawEnd) {
                    val anchorX = ex.coerceIn(0f, w)
                    drawLine(
                        color = Accent,
                        start = Offset(anchorX, 0f),
                        end = Offset(anchorX, pillTop),
                        strokeWidth = 1.5.dp.toPx()
                    )
                    drawRoundRect(
                        color = if (endActive) Accent else Raised,
                        topLeft = Offset(endX, pillTop),
                        size = Size(endPillW, pillH),
                        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                    )
                    drawRoundRect(
                        color = if (endActive) Accent else Accent.copy(alpha = 0.6f),
                        topLeft = Offset(endX, pillTop),
                        size = Size(endPillW, pillH),
                        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                        style = Stroke(width = 1.dp.toPx())
                    )
                    drawText(
                        textLayoutResult = endMeasured,
                        topLeft = Offset(
                            endX + padX,
                            (pillTop + (pillH - endMeasured.size.height) * 0.5f).coerceAtLeast(pillTop + padY * 0.25f)
                        )
                    )
                }
            }
        }

        // Minimal helper row beneath timeline
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = when (waveformState) {
                    is WaveformUiState.Loading -> "Loading waveform…"
                    is WaveformUiState.Ready -> if (segments.size > 1) {
                        "${segments.size} segments · tap to select"
                    } else {
                        "Drag track under center line · pinch to zoom"
                    }
                    WaveformUiState.Idle -> "Drag track under center line · pinch to zoom"
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = TextSecondary
            )

            if (viewport.zoomScale > 1.05f) {
                Text(
                    text = String.format(java.util.Locale.US, "%.1f×", viewport.zoomScale),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Accent
                )
            }
        }
    }
}

private fun findNearestCachedBitmap(
    cache: Map<Long, Bitmap>,
    targetMs: Long,
    domainStartMs: Long,
    domainEndMs: Long
): Bitmap? {
    if (cache.isEmpty()) return null
    var bestKey = -1L
    var bestDist = Long.MAX_VALUE
    for (key in cache.keys) {
        if (key < domainStartMs || key > domainEndMs) continue
        val d = abs(key - targetMs)
        if (d < bestDist) {
            bestDist = d
            bestKey = key
        }
    }
    return if (bestKey >= 0L) cache[bestKey] else null
}
