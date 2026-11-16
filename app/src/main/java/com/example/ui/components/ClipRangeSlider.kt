package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
 * Material 3 RangeSlider component for defining clip start and end timestamps
 * with live timestamp readouts, active playhead marker, and scrub synchronization.
 */
@OptIn(ExperimentalMaterial3Api::class)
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

    var isDragging by remember { mutableStateOf(false) }
    var lastMovedEdgeMs by remember { mutableLongStateOf(clampedStart) }

    val startFraction = ClipRangeMath.msToFraction(clampedStart, safeDuration)
    val endFraction = ClipRangeMath.msToFraction(clampedEnd, safeDuration)
    val playheadFraction = ClipRangeMath.msToFraction(currentPositionMs, safeDuration)
    val selectedDurationMs = (clampedEnd - clampedStart).coerceAtLeast(0L)

    val startInteractionSource = remember { MutableInteractionSource() }
    val endInteractionSource = remember { MutableInteractionSource() }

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

        // Material 3 RangeSlider with accessible 48dp thumbs and playhead-aware track
        RangeSlider(
            value = startFraction..endFraction,
            onValueChange = { rawRange ->
                if (!isDragging) {
                    isDragging = true
                    onScrubStart()
                }
                val rawStartMs = ClipRangeMath.fractionToMs(rawRange.start, safeDuration)
                val rawEndMs = ClipRangeMath.fractionToMs(rawRange.endInclusive, safeDuration)
                val (nextStart, nextEnd) = ClipRangeMath.clampRangeMs(
                    rawStartMs = rawStartMs,
                    rawEndMs = rawEndMs,
                    durationMs = safeDuration,
                    minGapMs = minClipDurationMs
                )
                val startDelta = abs(nextStart - clampedStart)
                val endDelta = abs(nextEnd - clampedEnd)
                val movedEdge = if (startDelta >= endDelta) nextStart else nextEnd
                lastMovedEdgeMs = movedEdge

                onRangeChange(nextStart, nextEnd)
                onScrubProgress(movedEdge)
            },
            valueRange = 0f..1f,
            onValueChangeFinished = {
                isDragging = false
                onScrubEnd(lastMovedEdgeMs)
            },
            startInteractionSource = startInteractionSource,
            endInteractionSource = endInteractionSource,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Accent,
                inactiveTrackColor = Raised
            ),
            startThumb = {
                RangeThumbHandle(
                    contentDescription = "Clip start timestamp handle at ${TimeUtil.formatMs(clampedStart)}"
                )
            },
            endThumb = {
                RangeThumbHandle(
                    contentDescription = "Clip end timestamp handle at ${TimeUtil.formatMs(clampedEnd)}"
                )
            },
            track = { rangeSliderState ->
                val activeStart = rangeSliderState.activeRangeStart.coerceIn(0f, 1f)
                val activeEnd = rangeSliderState.activeRangeEnd.coerceIn(activeStart, 1f)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                ) {
                    val trackHeight = 6.dp.toPx()
                    val centerY = size.height / 2f
                    val topY = centerY - trackHeight / 2f
                    val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

                    // Inactive full track
                    drawRoundRect(
                        color = Raised,
                        topLeft = Offset(0f, topY),
                        size = Size(size.width, trackHeight),
                        cornerRadius = corner
                    )

                    // Active clip range track
                    val startX = activeStart * size.width
                    val endX = activeEnd * size.width
                    drawRoundRect(
                        color = Accent,
                        topLeft = Offset(startX, topY),
                        size = Size((endX - startX).coerceAtLeast(2f), trackHeight),
                        cornerRadius = corner
                    )

                    // Current playhead indicator dot/tick
                    val playX = (playheadFraction * size.width).coerceIn(0f, size.width)
                    drawLine(
                        color = Color.White,
                        start = Offset(playX, 0f),
                        end = Offset(playX, size.height),
                        strokeWidth = 2.dp.toPx()
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = "Clip start and end range slider from ${TimeUtil.formatMs(clampedStart)} to ${TimeUtil.formatMs(clampedEnd)}"
                }
                .testTag("clip_range_slider")
        )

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
private fun RangeThumbHandle(
    contentDescription: String
) {
    // 48dp accessible hit area with crisp 20dp circular handle
    Box(
        modifier = Modifier
            .size(48.dp)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Color.White)
                .border(2.5.dp, Accent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(8.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(Surface)
            )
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
