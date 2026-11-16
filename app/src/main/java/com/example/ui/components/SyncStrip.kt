package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.Word
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.DividerColor
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import kotlin.math.abs
import kotlin.math.sin

/**
 * Audio Sync Strip for Fix Editor:
 * - Displays a waveform representation and a tick for each word's start.
 * - Tap a word tick: plays from 0.5 s before it.
 * - Drag a tick: retimes the word start (snapped to 10 ms grid), playing 1 s around it on release.
 */
@Composable
fun SyncStrip(
    words: List<Word>,
    selectedWordIndex: Int?,
    clipDurationMs: Long,
    currentPositionMs: Long,
    onSelectWord: (Int) -> Unit,
    onRetimeWordStart: (Int, Long) -> Unit,
    onPlayRange: (startMs: Long, durationMs: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val duration = clipDurationMs.coerceAtLeast(1L)
    var isDragging by remember { mutableStateOf(false) }
    var dragX by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceVariantDark)
            .border(1.dp, DividerColor, RoundedCornerShape(8.dp))
            .testTag("sync_strip")
            .pointerInput(words, duration, selectedWordIndex) {
                detectTapGestures { offset ->
                    if (words.isEmpty()) return@detectTapGestures
                    val clickFraction = (offset.x / size.width).coerceIn(0f, 1f)
                    val clickMs = (clickFraction * duration).toLong()

                    // Find closest word start
                    var closestIdx = 0
                    var minDiff = Long.MAX_VALUE
                    for (i in words.indices) {
                        val diff = abs(words[i].startMs - clickMs)
                        if (diff < minDiff) {
                            minDiff = diff
                            closestIdx = i
                        }
                    }

                    onSelectWord(closestIdx)
                    val targetWord = words[closestIdx]
                    val playStart = maxOf(0L, targetWord.startMs - 500L)
                    onPlayRange(playStart, 1500L)
                }
            }
            .pointerInput(words, duration, selectedWordIndex) {
                detectDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        dragX = offset.x
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragX += dragAmount.x
                        val activeIdx = selectedWordIndex ?: return@detectDragGestures
                        val targetWord = words.getOrNull(activeIdx) ?: return@detectDragGestures

                        val rawFraction = (dragX / size.width).coerceIn(0f, 1f)
                        val rawMs = (rawFraction * duration).toLong()
                        // Snap to 10 ms hop
                        val snappedMs = (rawMs / 10L) * 10L

                        val minMs = if (activeIdx > 0) words[activeIdx - 1].startMs + 50L else 0L
                        val maxMs = targetWord.endMs - 50L
                        val clampedMs = snappedMs.coerceIn(minMs, maxMs)

                        onRetimeWordStart(activeIdx, clampedMs)
                    },
                    onDragEnd = {
                        isDragging = false
                        val activeIdx = selectedWordIndex ?: return@detectDragGestures
                        val targetWord = words.getOrNull(activeIdx) ?: return@detectDragGestures
                        // Play 1 second around retimed word on release
                        val playStart = maxOf(0L, targetWord.startMs - 200L)
                        onPlayRange(playStart, 1000L)
                    },
                    onDragCancel = {
                        isDragging = false
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // 1. Draw subtle waveform bars in background
            val barCount = (w / 4f).toInt().coerceAtLeast(20)
            val barW = 2.5f
            val spacing = (w - (barCount * barW)) / (barCount - 1).coerceAtLeast(1)

            for (b in 0 until barCount) {
                val bx = b * (barW + spacing)
                // Deterministic audio envelope wave
                val normalizedT = b.toFloat() / barCount.toFloat()
                val wave = (sin(normalizedT * 28.0) * 0.35 + sin(normalizedT * 64.0) * 0.25 + 0.4).toFloat().coerceIn(0.15f, 0.95f)
                val barH = h * 0.45f * wave
                val by = (h - barH) / 2f
                drawRect(
                    color = Color.White.copy(alpha = 0.12f),
                    topLeft = Offset(bx, by),
                    size = Size(barW, barH)
                )
            }

            // 2. Draw word ticks
            for (i in words.indices) {
                val word = words[i]
                val frac = (word.startMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                val tx = frac * w
                val isSelected = i == selectedWordIndex

                if (isSelected) {
                    // Highlighted selected tick
                    drawLine(
                        color = AccentYellow,
                        start = Offset(tx, 0f),
                        end = Offset(tx, h),
                        strokeWidth = 3.dp.toPx()
                    )
                    // Top diamond/handle
                    drawCircle(
                        color = AccentYellow,
                        radius = 4.dp.toPx(),
                        center = Offset(tx, 4.dp.toPx())
                    )
                } else {
                    // Regular word tick
                    drawLine(
                        color = TextSecondary.copy(alpha = 0.6f),
                        start = Offset(tx, h * 0.25f),
                        end = Offset(tx, h * 0.85f),
                        strokeWidth = 1.2.dp.toPx()
                    )
                }
            }

            // 3. Playhead needle
            val playheadFrac = (currentPositionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            val px = playheadFrac * w
            drawLine(
                color = Color.White,
                start = Offset(px, 0f),
                end = Offset(px, h),
                strokeWidth = 1.8.dp.toPx()
            )
        }
    }
}
