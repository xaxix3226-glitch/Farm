package com.example.ui.components

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

object ClipRangeMath {
    const val DEFAULT_MIN_CLIP_MS = 500L

    fun clampRangeMs(
        rawStartMs: Long,
        rawEndMs: Long,
        durationMs: Long,
        minGapMs: Long = DEFAULT_MIN_CLIP_MS
    ): Pair<Long, Long> {
        val safeDuration = durationMs.coerceAtLeast(100L)
        val effectiveGap = minGapMs.coerceAtLeast(100L).coerceAtMost(safeDuration)
        val maxStart = (safeDuration - effectiveGap).coerceAtLeast(0L)
        val start = rawStartMs.coerceIn(0L, maxStart)
        val end = rawEndMs.coerceIn((start + effectiveGap).coerceAtMost(safeDuration), safeDuration)
        return start to end
    }

    fun msToFraction(ms: Long, durationMs: Long): Float {
        val safeDuration = durationMs.coerceAtLeast(100L).toFloat()
        return (ms.toFloat() / safeDuration).coerceIn(0f, 1f)
    }

    fun fractionToMs(fraction: Float, durationMs: Long): Long {
        val safeDuration = durationMs.coerceAtLeast(100L)
        return (fraction.coerceIn(0f, 1f) * safeDuration.toDouble()).roundToLong()
            .coerceIn(0L, safeDuration)
    }
}

/**
 * Interactive range slider component for defining clip start and end timestamps with:
 * - Handle drag (start or end) & clip window drag
 * - Floating time bubble following the finger (m:ss.s or h:mm:ss.s)
 * - 300ms Hold-to-Play from a handle with "Playing" indicator
 * - Live scrub sync & release exact-seek callbacks
 */
@Composable
fun ClipRangeSlider(
    durationMs: Long,
    clipStartMs: Long,
    clipEndMs: Long,
    currentPositionMs: Long,
    onRangeChange: (startMs: Long, endMs: Long) -> Unit,
    onScrubStart: () -> Unit = {},
    onScrubProgress: (targetMs: Long) -> Unit = {},
    onScrubEnd: (exactMs: Long) -> Unit = {},
    onScrubProgressWithDelta: ((targetMs: Long, deltaMediaMs: Long, deltaWallMs: Long) -> Unit)? = null,
    onHoldPlayStart: (fromMs: Long) -> Unit = {},
    onHoldPlayStop: () -> Unit = {},
    isHoldPlaying: Boolean = false,
    onDragStateChanged: (isDragging: Boolean, activeEdgeIsStart: Boolean, activeTimeMs: Long) -> Unit = { _, _, _ -> },
    onStartTimestampClick: (() -> Unit)? = null,
    onEndTimestampClick: (() -> Unit)? = null,
    showFineTimelineToggle: Boolean = false,
    fineTimelineExpanded: Boolean = false,
    onToggleFineTimeline: (() -> Unit)? = null,
    minClipDurationMs: Long = ClipRangeMath.DEFAULT_MIN_CLIP_MS,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationMs.coerceAtLeast(100L)
    val (clampedStart, clampedEnd) = remember(clipStartMs, clipEndMs, safeDuration, minClipDurationMs) {
        ClipRangeMath.clampRangeMs(clipStartMs, clipEndMs, safeDuration, minClipDurationMs)
    }

    val latestStart by rememberUpdatedState(clampedStart)
    val latestEnd by rememberUpdatedState(clampedEnd)
    val latestOnRangeChange by rememberUpdatedState(onRangeChange)
    val latestOnScrubStart by rememberUpdatedState(onScrubStart)
    val latestOnScrubProgress by rememberUpdatedState(onScrubProgress)
    val latestOnScrubProgressWithDelta by rememberUpdatedState(onScrubProgressWithDelta)
    val latestOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val latestOnHoldPlayStart by rememberUpdatedState(onHoldPlayStart)
    val latestOnHoldPlayStop by rememberUpdatedState(onHoldPlayStop)
    val latestOnDragStateChanged by rememberUpdatedState(onDragStateChanged)

    var isDragging by remember { mutableStateOf(false) }
    var isHoldingLocal by remember { mutableStateOf(false) }
    var activeTarget by remember { mutableStateOf<ActiveScrubTarget?>(null) }
    var bubbleTimeMs by remember { mutableLongStateOf(clampedStart) }
    var bubbleFraction by remember { mutableFloatStateOf(0f) }

    val startFraction = ClipRangeMath.msToFraction(clampedStart, safeDuration)
    val endFraction = ClipRangeMath.msToFraction(clampedEnd, safeDuration)
    val playheadFraction = ClipRangeMath.msToFraction(currentPositionMs, safeDuration)
    val selectedDurationMs = (clampedEnd - clampedStart).coerceAtLeast(0L)

    val density = LocalDensity.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Ground)
            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("clip_range_slider_card"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Header: Start timestamp pill | Selected clip duration | End timestamp pill (+ optional Fine Zoom toggle)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TimestampBadge(
                label = "Start",
                timeText = TimeUtil.formatMs(clampedStart),
                onClick = onStartTimestampClick,
                modifier = Modifier.testTag("range_slider_start_timestamp")
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Accent.copy(alpha = 0.16f))
                        .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .semantics(mergeDescendants = true) {}
                        .testTag("range_slider_duration_badge")
                ) {
                    Text(
                        text = TimeUtil.formatMs(selectedDurationMs),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Accent
                    )
                }

                if (showFineTimelineToggle && onToggleFineTimeline != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (fineTimelineExpanded) Accent else Raised)
                            .clickable(onClick = onToggleFineTimeline)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("toggle_fine_timeline_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ZoomIn,
                                contentDescription = "Toggle pinch-to-zoom timeline",
                                tint = if (fineTimelineExpanded) OnAccent else TextPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Zoom",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (fineTimelineExpanded) OnAccent else TextPrimary
                            )
                        }
                    }
                }
            }

            TimestampBadge(
                label = "End",
                timeText = TimeUtil.formatMs(clampedEnd),
                onClick = onEndTimestampClick,
                modifier = Modifier.testTag("range_slider_end_timestamp")
            )
        }

        // Precision Interactive Range Bar with Floating Time Bubble
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val containerWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val trackPadPx = with(density) { 12.dp.toPx() }
            val usableTrackWidthPx = (containerWidthPx - trackPadPx * 2f).coerceAtLeast(1f)
            val hitRadiusPx = with(density) { 22.dp.toPx() }
            val windowMarginPx = with(density) { 18.dp.toPx() }

            var bubbleWidthPx by remember { mutableStateOf(140) }
            val showBubble = isDragging || isHoldingLocal || isHoldPlaying

            Column(modifier = Modifier.fillMaxWidth()) {
                // Dedicated bubble track above the thumb so it follows the finger cleanly without clipping
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (showBubble) {
                        val targetCenterPx = trackPadPx + bubbleFraction.coerceIn(0f, 1f) * usableTrackWidthPx
                        val bubbleX = (targetCenterPx - bubbleWidthPx / 2f)
                            .coerceIn(0f, (containerWidthPx - bubbleWidthPx).coerceAtLeast(0f))
                            .roundToInt()
                        val displayTime = if (isHoldPlaying || isHoldingLocal) currentPositionMs else bubbleTimeMs
                        val edgeLabel = when (activeTarget) {
                            ActiveScrubTarget.START_HANDLE -> "Start"
                            ActiveScrubTarget.END_HANDLE -> "End"
                            ActiveScrubTarget.CLIP_WINDOW -> "Window"
                            null -> null
                        }
                        FloatingTimeBubble(
                            timeMs = displayTime,
                            isHoldPlaying = isHoldPlaying || isHoldingLocal,
                            edgeLabel = edgeLabel,
                            modifier = Modifier
                                .offset { IntOffset(bubbleX, 0) }
                                .onSizeChanged { bubbleWidthPx = it.width }
                        )
                    }
                }

                // 48dp accessible interactive range track (handles Start, End, Window drag + 300ms Hold-to-Play)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .semantics {
                            contentDescription = "Clip start and end range slider from ${TimeUtil.formatMs(clampedStart)} to ${TimeUtil.formatMs(clampedEnd)}"
                        }
                        .pointerInput(safeDuration, minClipDurationMs) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()

                                val initialStart = latestStart
                                val initialEnd = latestEnd
                                val startX = trackPadPx + ClipRangeMath.msToFraction(initialStart, safeDuration) * usableTrackWidthPx
                                val endX = trackPadPx + ClipRangeMath.msToFraction(initialEnd, safeDuration) * usableTrackWidthPx

                                val distStart = abs(down.position.x - startX)
                                val distEnd = abs(down.position.x - endX)
                                val spanPx = (endX - startX).coerceAtLeast(0f)
                                val inMiddleOfWindow = spanPx > windowMarginPx * 2f &&
                                    down.position.x > (startX + windowMarginPx) &&
                                    down.position.x < (endX - windowMarginPx)

                                val pickedTarget = when {
                                    inMiddleOfWindow -> ActiveScrubTarget.CLIP_WINDOW
                                    distStart <= hitRadiusPx && distEnd <= hitRadiusPx -> {
                                        if (down.position.x <= (startX + endX) / 2f) ActiveScrubTarget.START_HANDLE else ActiveScrubTarget.END_HANDLE
                                    }
                                    distStart <= hitRadiusPx -> ActiveScrubTarget.START_HANDLE
                                    distEnd <= hitRadiusPx -> ActiveScrubTarget.END_HANDLE
                                    down.position.x in startX..endX -> ActiveScrubTarget.CLIP_WINDOW
                                    else -> {
                                        if (distStart <= distEnd) ActiveScrubTarget.START_HANDLE else ActiveScrubTarget.END_HANDLE
                                    }
                                }

                                activeTarget = pickedTarget
                                val anchorMs = when (pickedTarget) {
                                    ActiveScrubTarget.START_HANDLE -> initialStart
                                    ActiveScrubTarget.END_HANDLE -> initialEnd
                                    ActiveScrubTarget.CLIP_WINDOW -> initialStart
                                }
                                bubbleTimeMs = anchorMs
                                bubbleFraction = ((down.position.x - trackPadPx) / usableTrackWidthPx).coerceIn(0f, 1f)

                                val slop = viewConfiguration.touchSlop
                                var movedBeyondSlop = false
                                var releasedEarly = false
                                var holdTriggered = false
                                var lastChangePos = down.position

                                if (pickedTarget == ActiveScrubTarget.START_HANDLE || pickedTarget == ActiveScrubTarget.END_HANDLE) {
                                    val deadlineMs = SystemClock.elapsedRealtime() + ClipPrecisionMath.HOLD_TO_PLAY_DELAY_MS
                                    while (SystemClock.elapsedRealtime() < deadlineMs) {
                                        val remaining = (deadlineMs - SystemClock.elapsedRealtime()).coerceAtLeast(1L)
                                        val event: PointerEvent? = withTimeoutOrNull(remaining) {
                                            awaitPointerEvent()
                                        }
                                        if (event == null) {
                                            break
                                        }
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                        if (change == null || !change.pressed) {
                                            releasedEarly = true
                                            break
                                        }
                                        lastChangePos = change.position
                                        val dist = hypot(
                                            (change.position.x - down.position.x).toDouble(),
                                            (change.position.y - down.position.y).toDouble()
                                        )
                                        if (dist > slop) {
                                            movedBeyondSlop = true
                                            change.consume()
                                            break
                                        }
                                    }

                                    if (releasedEarly) {
                                        latestOnScrubStart()
                                        latestOnScrubEnd(anchorMs)
                                        activeTarget = null
                                        return@awaitEachGesture
                                    }

                                    if (!movedBeyondSlop) {
                                        // 300 ms stationary hold -> Hold-to-Play mode until finger released
                                        holdTriggered = true
                                        isHoldingLocal = true
                                        latestOnHoldPlayStart(anchorMs)

                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull()
                                            if (ch == null || !ch.pressed) break
                                            ch.consume()
                                        }

                                        isHoldingLocal = false
                                        latestOnHoldPlayStop()
                                        activeTarget = null
                                        return@awaitEachGesture
                                    }
                                }

                                // Enter LIVE SCRUB drag mode (Start handle, End handle, or Clip Window)
                                isDragging = true
                                latestOnScrubStart()

                                var lastEdgeMs = anchorMs
                                var lastWallMs = SystemClock.elapsedRealtime()
                                val isStartFocus = pickedTarget != ActiveScrubTarget.END_HANDLE
                                latestOnDragStateChanged(true, isStartFocus, anchorMs)

                                fun applyDragPosition(posX: Float) {
                                    val nowWall = SystemClock.elapsedRealtime()
                                    val deltaWall = (nowWall - lastWallMs).coerceAtLeast(1L)
                                    lastWallMs = nowWall

                                    val fingerFrac = ((posX - trackPadPx) / usableTrackWidthPx).coerceIn(0f, 1f)
                                    bubbleFraction = fingerFrac
                                    val deltaPx = posX - down.position.x
                                    val deltaMs = ((deltaPx / usableTrackWidthPx) * safeDuration.toDouble()).roundToLong()

                                    val (nextStart, nextEnd, focusMs) = when (pickedTarget) {
                                        ActiveScrubTarget.START_HANDLE -> {
                                            val (s, e) = ClipRangeMath.clampRangeMs(
                                                rawStartMs = initialStart + deltaMs,
                                                rawEndMs = initialEnd,
                                                durationMs = safeDuration,
                                                minGapMs = minClipDurationMs
                                            )
                                            Triple(s, e, s)
                                        }
                                        ActiveScrubTarget.END_HANDLE -> {
                                            val (s, e) = ClipRangeMath.clampRangeMs(
                                                rawStartMs = initialStart,
                                                rawEndMs = initialEnd + deltaMs,
                                                durationMs = safeDuration,
                                                minGapMs = minClipDurationMs
                                            )
                                            Triple(s, e, e)
                                        }
                                        ActiveScrubTarget.CLIP_WINDOW -> {
                                            val (s, e) = ClipPrecisionMath.shiftClipWindow(
                                                originalStartMs = initialStart,
                                                originalEndMs = initialEnd,
                                                deltaMs = deltaMs,
                                                totalDurationMs = safeDuration
                                            )
                                            Triple(s, e, s)
                                        }
                                    }

                                    val deltaMedia = focusMs - lastEdgeMs
                                    lastEdgeMs = focusMs
                                    bubbleTimeMs = focusMs

                                    latestOnRangeChange(nextStart, nextEnd)
                                    latestOnScrubProgress(focusMs)
                                    latestOnScrubProgressWithDelta?.invoke(focusMs, deltaMedia, deltaWall)
                                    latestOnDragStateChanged(true, isStartFocus, focusMs)
                                }

                                // Apply the initial move that exceeded touchSlop so zero drag distance is lost
                                if (movedBeyondSlop) {
                                    applyDragPosition(lastChangePos.x)
                                }

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                    if (change == null || !change.pressed) break
                                    change.consume()
                                    applyDragPosition(change.position.x)
                                }

                                isDragging = false
                                latestOnScrubEnd(lastEdgeMs)
                                latestOnDragStateChanged(false, isStartFocus, lastEdgeMs)
                                activeTarget = null
                            }
                        }
                        .testTag("clip_range_slider")
                ) {
                    val trackHeight = 6.dp.toPx()
                    val centerY = size.height / 2f
                    val topY = centerY - trackHeight / 2f
                    val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

                    // Background full track
                    drawRoundRect(
                        color = Raised,
                        topLeft = Offset(trackPadPx, topY),
                        size = Size(usableTrackWidthPx, trackHeight),
                        cornerRadius = corner
                    )

                    // Active clip window track
                    val startX = trackPadPx + startFraction * usableTrackWidthPx
                    val endX = trackPadPx + endFraction * usableTrackWidthPx
                    drawRoundRect(
                        color = Accent,
                        topLeft = Offset(startX, topY),
                        size = Size((endX - startX).coerceAtLeast(2f), trackHeight),
                        cornerRadius = corner
                    )

                    // Current playhead needle
                    val playX = (trackPadPx + playheadFraction * usableTrackWidthPx)
                        .coerceIn(trackPadPx, trackPadPx + usableTrackWidthPx)
                    drawLine(
                        color = Color.White.copy(alpha = 0.85f),
                        start = Offset(playX, centerY - 12.dp.toPx()),
                        end = Offset(playX, centerY + 12.dp.toPx()),
                        strokeWidth = 2.dp.toPx()
                    )

                    // Start & End circular handles (22dp visible with crisp Accent ring)
                    val outerRadius = 11.dp.toPx()
                    val innerBorder = 2.5.dp.toPx()

                    listOf(
                        startX to (activeTarget == ActiveScrubTarget.START_HANDLE && (isDragging || isHoldingLocal)),
                        endX to (activeTarget == ActiveScrubTarget.END_HANDLE && (isDragging || isHoldingLocal))
                    ).forEach { (hx, isActiveHandle) ->
                        if (isActiveHandle) {
                            drawCircle(
                                color = Accent.copy(alpha = 0.28f),
                                radius = outerRadius + 6.dp.toPx(),
                                center = Offset(hx, centerY)
                            )
                        }
                        drawCircle(
                            color = Accent,
                            radius = outerRadius,
                            center = Offset(hx, centerY)
                        )
                        drawCircle(
                            color = Color.White,
                            radius = outerRadius - innerBorder,
                            center = Offset(hx, centerY)
                        )
                        drawLine(
                            color = Surface,
                            start = Offset(hx, centerY - 4.dp.toPx()),
                            end = Offset(hx, centerY + 4.dp.toPx()),
                            strokeWidth = 2.dp.toPx()
                        )
                    }
                }
            }
        }

        // Scale footer labels
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = "0:00", fontSize = 11.sp, color = TextSecondary)
            Text(text = TimeUtil.formatMs(safeDuration / 2), fontSize = 11.sp, color = TextSecondary)
            Text(text = TimeUtil.formatMs(safeDuration), fontSize = 11.sp, color = TextSecondary)
        }
    }
}

@Composable
private fun TimestampBadge(
    label: String,
    timeText: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val clickableMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Surface)
            .semantics(mergeDescendants = true) {}
            .then(clickableMod)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = TextSecondary,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = timeText,
            fontSize = 12.sp,
            color = TextPrimary,
            fontWeight = FontWeight.Bold
        )
    }
}
