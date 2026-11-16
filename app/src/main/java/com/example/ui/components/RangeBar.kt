package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.DividerColor
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceHighlight

private enum class DragMode {
    NONE,
    START_HANDLE,
    END_HANDLE,
    CLIP_WINDOW
}

@Composable
fun RangeBar(
    durationMs: Long,
    clipStartMs: Long,
    clipEndMs: Long,
    currentPositionMs: Long,
    onClipBoundsChange: (startMs: Long, endMs: Long) -> Unit,
    onScrubStart: () -> Unit,
    onScrubProgress: (targetMs: Long) -> Unit,
    onScrubEnd: (exactMs: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationMs.coerceAtLeast(1000L)
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var viewOffsetRatio by remember { mutableFloatStateOf(0f) }

    var activeDragMode by remember { mutableStateOf(DragMode.NONE) }
    var dragStartClipStartMs by remember { mutableStateOf(0L) }
    var dragStartClipEndMs by remember { mutableStateOf(0L) }
    var dragStartX by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceDark)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            // Pinch to zoom and pan view
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newZoom = (zoomScale * zoom).coerceIn(1f, 8f)
                    zoomScale = newZoom
                    val maxOffset = (1f - (1f / newZoom)).coerceAtLeast(0f)
                    val panRatio = -pan.x / (size.width * newZoom)
                    viewOffsetRatio = (viewOffsetRatio + panRatio).coerceIn(0f, maxOffset)
                }
            }
            .pointerInput(safeDuration, clipStartMs, clipEndMs) {
                detectTapGestures { tapOffset ->
                    val width = size.width.toFloat()
                    if (width > 0) {
                        val visibleFraction = 1f / zoomScale
                        val relativeX = tapOffset.x / width
                        val timelineFraction = (viewOffsetRatio + (relativeX * visibleFraction)).coerceIn(0f, 1f)
                        val tappedMs = (timelineFraction * safeDuration).toLong()
                        onScrubStart()
                        onScrubEnd(tappedMs)
                    }
                }
            }
            .pointerInput(safeDuration, clipStartMs, clipEndMs) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val width = size.width.toFloat()
                        if (width <= 0) return@detectDragGestures

                        val visibleFraction = 1f / zoomScale
                        val startFraction = clipStartMs.toFloat() / safeDuration
                        val endFraction = clipEndMs.toFloat() / safeDuration

                        val startX = ((startFraction - viewOffsetRatio) / visibleFraction) * width
                        val endX = ((endFraction - viewOffsetRatio) / visibleFraction) * width

                        val handleHitTolerance = 36f

                        activeDragMode = when {
                            Math.abs(offset.x - startX) <= handleHitTolerance -> DragMode.START_HANDLE
                            Math.abs(offset.x - endX) <= handleHitTolerance -> DragMode.END_HANDLE
                            offset.x in startX..endX -> DragMode.CLIP_WINDOW
                            else -> DragMode.NONE
                        }

                        dragStartClipStartMs = clipStartMs
                        dragStartClipEndMs = clipEndMs
                        dragStartX = offset.x
                        onScrubStart()
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val width = size.width.toFloat()
                        if (width <= 0 || activeDragMode == DragMode.NONE) return@detectDragGestures

                        val visibleFraction = 1f / zoomScale
                        val deltaX = change.position.x - dragStartX
                        val deltaMs = ((deltaX / width) * visibleFraction * safeDuration).toLong()

                        when (activeDragMode) {
                            DragMode.START_HANDLE -> {
                                val targetStart = (dragStartClipStartMs + deltaMs).coerceIn(0L, clipEndMs - 500L)
                                onClipBoundsChange(targetStart, clipEndMs)
                                onScrubProgress(targetStart)
                            }
                            DragMode.END_HANDLE -> {
                                val targetEnd = (dragStartClipEndMs + deltaMs).coerceIn(clipStartMs + 500L, safeDuration)
                                onClipBoundsChange(clipStartMs, targetEnd)
                                onScrubProgress(targetEnd)
                            }
                            DragMode.CLIP_WINDOW -> {
                                val clipDuration = dragStartClipEndMs - dragStartClipStartMs
                                val targetStart = (dragStartClipStartMs + deltaMs).coerceIn(0L, safeDuration - clipDuration)
                                val targetEnd = targetStart + clipDuration
                                onClipBoundsChange(targetStart, targetEnd)
                                onScrubProgress(targetStart)
                            }
                            DragMode.NONE -> {}
                        }
                    },
                    onDragEnd = {
                        val targetMs = when (activeDragMode) {
                            DragMode.START_HANDLE -> clipStartMs
                            DragMode.END_HANDLE -> clipEndMs
                            DragMode.CLIP_WINDOW -> clipStartMs
                            DragMode.NONE -> currentPositionMs
                        }
                        onScrubEnd(targetMs)
                        activeDragMode = DragMode.NONE
                    },
                    onDragCancel = {
                        activeDragMode = DragMode.NONE
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val width = size.width
            val height = size.height

            // Background track
            drawRoundRect(
                color = DividerColor,
                topLeft = Offset(0f, height * 0.25f),
                size = Size(width, height * 0.5f),
                cornerRadius = CornerRadius(6.dp.toPx())
            )

            // Draw periodic subtle ticks
            val tickCount = 20
            for (i in 0..tickCount) {
                val tickX = width * (i.toFloat() / tickCount)
                drawLine(
                    color = SurfaceHighlight,
                    start = Offset(tickX, height * 0.25f),
                    end = Offset(tickX, height * 0.75f),
                    strokeWidth = 2f
                )
            }

            // Calculate visible positions
            val visibleFraction = 1f / zoomScale
            val startFraction = clipStartMs.toFloat() / safeDuration
            val endFraction = clipEndMs.toFloat() / safeDuration

            val startX = (((startFraction - viewOffsetRatio) / visibleFraction) * width).coerceIn(-20f, width + 20f)
            val endX = (((endFraction - viewOffsetRatio) / visibleFraction) * width).coerceIn(-20f, width + 20f)
            val clipWidth = (endX - startX).coerceAtLeast(16f)

            // Selected clip window
            drawRoundRect(
                color = AccentYellow.copy(alpha = 0.25f),
                topLeft = Offset(startX, 4f),
                size = Size(clipWidth, height - 8f),
                cornerRadius = CornerRadius(8.dp.toPx())
            )

            // Top and bottom borders for clip window
            drawLine(
                color = AccentYellow,
                start = Offset(startX, 4f),
                end = Offset(endX, 4f),
                strokeWidth = 4.dp.toPx()
            )
            drawLine(
                color = AccentYellow,
                start = Offset(startX, height - 4f),
                end = Offset(endX, height - 4f),
                strokeWidth = 4.dp.toPx()
            )

            // Left handle (In point)
            val handleWidth = 12.dp.toPx()
            drawRoundRect(
                color = AccentYellow,
                topLeft = Offset(startX - handleWidth / 2, 2f),
                size = Size(handleWidth, height - 4f),
                cornerRadius = CornerRadius(4.dp.toPx())
            )
            // Grip indicator on left handle
            drawLine(
                color = Color(0xFF121212),
                start = Offset(startX, height * 0.35f),
                end = Offset(startX, height * 0.65f),
                strokeWidth = 3f
            )

            // Right handle (Out point)
            drawRoundRect(
                color = AccentYellow,
                topLeft = Offset(endX - handleWidth / 2, 2f),
                size = Size(handleWidth, height - 4f),
                cornerRadius = CornerRadius(4.dp.toPx())
            )
            // Grip indicator on right handle
            drawLine(
                color = Color(0xFF121212),
                start = Offset(endX, height * 0.35f),
                end = Offset(endX, height * 0.65f),
                strokeWidth = 3f
            )

            // Playhead indicator
            val playheadFraction = currentPositionMs.toFloat() / safeDuration
            val playheadX = (((playheadFraction - viewOffsetRatio) / visibleFraction) * width)

            if (playheadX in 0f..width) {
                // Playhead needle
                drawLine(
                    color = Color.White,
                    start = Offset(playheadX, 0f),
                    end = Offset(playheadX, height),
                    strokeWidth = 2.dp.toPx()
                )
                // Diamond or cap on top
                drawCircle(
                    color = Color.White,
                    radius = 4.dp.toPx(),
                    center = Offset(playheadX, 4.dp.toPx())
                )
            }
        }
    }
}
