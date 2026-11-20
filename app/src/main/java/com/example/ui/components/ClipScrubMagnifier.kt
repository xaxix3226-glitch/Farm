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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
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
import kotlin.math.roundToInt

/**
 * Zoomed-in (~10 second) strip showing frame ticks and major 1-second markers around the active handle,
 * enabling single-frame precision even on multi-hour videos. Dragging inside moves the handle finely.
 */
@Composable
fun ClipScrubMagnifier(
    durationMs: Long,
    clipStartMs: Long,
    clipEndMs: Long,
    activeEdgeIsStart: Boolean,
    sourceFps: Float,
    isActivelyDraggingMain: Boolean,
    onSelectEdge: (isStart: Boolean) -> Unit,
    onRangeChange: (startMs: Long, endMs: Long) -> Unit,
    onScrubStart: () -> Unit,
    onScrubProgress: (targetMs: Long, deltaMediaMs: Long, deltaWallMs: Long) -> Unit,
    onScrubEnd: (exactMs: Long) -> Unit,
    onDragInsideChanged: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationMs.coerceAtLeast(100L)
    val activeHandleMs = if (activeEdgeIsStart) clipStartMs else clipEndMs

    var isDraggingInside by remember { mutableStateOf(false) }
    var frozenWindow by remember { mutableStateOf<MagnifierWindow?>(null) }

    // While dragging the main slider, window tracks the handle; while dragging INSIDE the magnifier,
    // keep the 10s window anchored so it doesn't run away under the user's finger.
    val liveWindow = remember(activeHandleMs, safeDuration) {
        ClipPrecisionMath.computeMagnifierWindow(
            centerMs = activeHandleMs,
            totalDurationMs = safeDuration
        )
    }
    val displayWindow = if (isDraggingInside && frozenWindow != null) {
        frozenWindow!!
    } else {
        liveWindow
    }

    var dragFingerFraction by remember { mutableFloatStateOf(ClipPrecisionMath.msToMagnifierX(activeHandleMs, displayWindow)) }
    val thumbFraction = if (isDraggingInside) {
        ClipPrecisionMath.msToMagnifierX(activeHandleMs, displayWindow)
    } else {
        ClipPrecisionMath.msToMagnifierX(activeHandleMs, displayWindow)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Ground)
            .border(1.dp, Accent.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("clip_magnifier_strip"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Magnifier Header: active handle selector, 10s window label, Done button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "10s Magnifier",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Accent
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EdgeMiniTab(
                        label = "In",
                        selected = activeEdgeIsStart,
                        onClick = { onSelectEdge(true) },
                        modifier = Modifier.testTag("magnifier_in_tab")
                    )
                    EdgeMiniTab(
                        label = "Out",
                        selected = !activeEdgeIsStart,
                        onClick = { onSelectEdge(false) },
                        modifier = Modifier.testTag("magnifier_out_tab")
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = TimeUtil.formatMsWithTenths(activeHandleMs),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.testTag("magnifier_active_time")
                )
                if (!isActivelyDraggingMain && !isDraggingInside) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Raised)
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("magnifier_done_button")
                    ) {
                        Text(
                            text = "Done",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                }
            }
        }

        // Magnifier Fine Scrub Track with Frame Ticks
        val density = LocalDensity.current
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
        ) {
            val totalWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val horizontalPadPx = with(density) { 10.dp.toPx() }
            val usableWidthPx = (totalWidthPx - horizontalPadPx * 2f).coerceAtLeast(1f)

            var lastMoveMediaMs by remember { mutableLongStateOf(activeHandleMs) }
            var lastMoveWallMs by remember { mutableLongStateOf(0L) }

            val latestClipStartMs by androidx.compose.runtime.rememberUpdatedState(clipStartMs)
            val latestClipEndMs by androidx.compose.runtime.rememberUpdatedState(clipEndMs)
            val latestOnRangeChange by androidx.compose.runtime.rememberUpdatedState(onRangeChange)
            val latestOnScrubStart by androidx.compose.runtime.rememberUpdatedState(onScrubStart)
            val latestOnScrubProgress by androidx.compose.runtime.rememberUpdatedState(onScrubProgress)
            val latestOnScrubEnd by androidx.compose.runtime.rememberUpdatedState(onScrubEnd)
            val latestOnDragInsideChanged by androidx.compose.runtime.rememberUpdatedState(onDragInsideChanged)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Surface)
                    .pointerInput(safeDuration, activeEdgeIsStart) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()

                            val curStart = latestClipStartMs
                            val curEnd = latestClipEndMs
                            val lockedWin = ClipPrecisionMath.computeMagnifierWindow(
                                centerMs = if (activeEdgeIsStart) curStart else curEnd,
                                totalDurationMs = safeDuration
                            )
                            frozenWindow = lockedWin
                            isDraggingInside = true
                            latestOnDragInsideChanged(true)
                            latestOnScrubStart()

                            var prevEdgeMs = if (activeEdgeIsStart) curStart else curEnd
                            var lastWall = SystemClock.elapsedRealtime()
                            lastMoveMediaMs = prevEdgeMs
                            lastMoveWallMs = lastWall

                            val startXFrac = ((down.position.x - horizontalPadPx) / usableWidthPx).coerceIn(0f, 1f)
                            dragFingerFraction = startXFrac

                            val handleStartX = horizontalPadPx + ClipPrecisionMath.msToMagnifierX(prevEdgeMs, lockedWin) * usableWidthPx
                            val grabDirect = kotlin.math.abs(down.position.x - handleStartX) <= 44f
                            var lastDragX = down.position.x

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    break
                                }
                                change.consume()

                                val nowWall = SystemClock.elapsedRealtime()
                                val deltaWall = (nowWall - lastWall).coerceAtLeast(1L)
                                lastWall = nowWall

                                val nextEdgeMs = if (grabDirect) {
                                    val xFrac = ((change.position.x - horizontalPadPx) / usableWidthPx).coerceIn(0f, 1f)
                                    dragFingerFraction = xFrac
                                    ClipPrecisionMath.magnifierXToMs(xFrac, lockedWin)
                                } else {
                                    val dx = change.position.x - lastDragX
                                    val dMs = ((dx / usableWidthPx) * lockedWin.spanMs.toDouble()).toLong()
                                    (prevEdgeMs + dMs).coerceIn(lockedWin.windowStartMs, lockedWin.windowEndMs)
                                }
                                lastDragX = change.position.x

                                val clampedPair = if (activeEdgeIsStart) {
                                    ClipRangeMath.clampRangeMs(nextEdgeMs, latestClipEndMs, safeDuration)
                                } else {
                                    ClipRangeMath.clampRangeMs(latestClipStartMs, nextEdgeMs, safeDuration)
                                }
                                val movedMs = if (activeEdgeIsStart) clampedPair.first else clampedPair.second
                                val deltaMedia = movedMs - prevEdgeMs
                                prevEdgeMs = movedMs

                                latestOnRangeChange(clampedPair.first, clampedPair.second)
                                latestOnScrubProgress(movedMs, deltaMedia, deltaWall)
                            }

                            latestOnScrubEnd(prevEdgeMs)
                            isDraggingInside = false
                            frozenWindow = null
                            latestOnDragInsideChanged(false)
                        }
                    }
                    .testTag("clip_magnifier_track")
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val usableW = (w - horizontalPadPx * 2f).coerceAtLeast(1f)

                    // Clip selected portion inside this 10s window
                    val visStartMs = clipStartMs.coerceIn(displayWindow.windowStartMs, displayWindow.windowEndMs)
                    val visEndMs = clipEndMs.coerceIn(displayWindow.windowStartMs, displayWindow.windowEndMs)
                    if (visEndMs > visStartMs) {
                        val sx = horizontalPadPx + ClipPrecisionMath.msToMagnifierX(visStartMs, displayWindow) * usableW
                        val ex = horizontalPadPx + ClipPrecisionMath.msToMagnifierX(visEndMs, displayWindow) * usableW
                        drawRect(
                            color = Accent.copy(alpha = 0.2f),
                            topLeft = Offset(sx, 0f),
                            size = Size((ex - sx).coerceAtLeast(2f), h)
                        )
                    }

                    // Frame ticks based on source fps (~1 frame step or grouped if dense)
                    val safeFps = sourceFps.coerceIn(15f, 60f)
                    val rawFrameMs = (1000f / safeFps)
                    val minTickPx = 4.dp.toPx()
                    val pxPerMs = usableW / displayWindow.spanMs.toFloat().coerceAtLeast(1f)
                    val stepFactor = kotlin.math.ceil((minTickPx / (rawFrameMs * pxPerMs)).toDouble()).toInt().coerceAtLeast(1)
                    val tickStepMs = (rawFrameMs * stepFactor).toLong().coerceAtLeast(33L)

                    var t = ((displayWindow.windowStartMs / tickStepMs) + 1L) * tickStepMs
                    while (t < displayWindow.windowEndMs) {
                        val tx = horizontalPadPx + ClipPrecisionMath.msToMagnifierX(t, displayWindow) * usableW
                        drawLine(
                            color = DividerColor,
                            start = Offset(tx, h * 0.58f),
                            end = Offset(tx, h * 0.90f),
                            strokeWidth = 1.dp.toPx()
                        )
                        t += tickStepMs
                    }

                    // 1-second major ticks
                    var secTick = ((displayWindow.windowStartMs / 1000L) + 1L) * 1000L
                    while (secTick < displayWindow.windowEndMs) {
                        val sx = horizontalPadPx + ClipPrecisionMath.msToMagnifierX(secTick, displayWindow) * usableW
                        drawLine(
                            color = TextSecondary.copy(alpha = 0.7f),
                            start = Offset(sx, h * 0.25f),
                            end = Offset(sx, h * 0.95f),
                            strokeWidth = 1.5.dp.toPx()
                        )
                        secTick += 1000L
                    }

                    // Active handle marker inside magnifier
                    val hx = horizontalPadPx + thumbFraction * usableW
                    drawLine(
                        color = Accent,
                        start = Offset(hx, 0f),
                        end = Offset(hx, h),
                        strokeWidth = 2.5.dp.toPx()
                    )
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(hx - 6.dp.toPx(), h * 0.25f),
                        size = Size(12.dp.toPx(), h * 0.5f),
                        cornerRadius = CornerRadius(4.dp.toPx())
                    )
                    drawRoundRect(
                        color = Accent,
                        topLeft = Offset(hx - 2.dp.toPx(), h * 0.35f),
                        size = Size(4.dp.toPx(), h * 0.3f),
                        cornerRadius = CornerRadius(2.dp.toPx())
                    )
                }

                // Floating sub-second time indicator when dragging inside magnifier
                if (isDraggingInside) {
                    val bubbleOffsetPx = ((horizontalPadPx + thumbFraction * usableWidthPx) - 44f)
                        .coerceIn(4f, (totalWidthPx - 120f).coerceAtLeast(4f))
                        .roundToInt()
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(bubbleOffsetPx, 2) }
                            .clip(RoundedCornerShape(6.dp))
                            .background(Accent)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = TimeUtil.formatMsWithTenths(activeHandleMs),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = OnAccent
                        )
                    }
                }
            }
        }

        // Window span footer labels
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = TimeUtil.formatMsWithTenths(displayWindow.windowStartMs),
                fontSize = 10.sp,
                color = TextSecondary
            )
            Text(
                text = "Drag inside for frame-level steps",
                fontSize = 10.sp,
                color = TextSecondary
            )
            Text(
                text = TimeUtil.formatMsWithTenths(displayWindow.windowEndMs),
                fontSize = 10.sp,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun EdgeMiniTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) Accent else Raised)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) OnAccent else TextPrimary
        )
    }
}
