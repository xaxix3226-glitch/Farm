package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.TextCard
import com.example.domain.model.TextCardStyle
import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomType
import com.example.domain.zoom.ZoomMath
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.DividerColor
import com.example.ui.theme.SurfaceDark

/**
 * Compact 56 dp Zoom Strip.
 * Shows:
 * 1. Mini line graph of the zoom curve (scale over time, computed once with zoomStateAt).
 * 2. Blocks for each zoom moment colored by type with up/down direction arrows.
 * 3. Text Card markers along the timeline.
 * 4. Playhead indicating current playback position (only playhead redraws).
 */
@Composable
fun ZoomStrip(
    moments: List<ZoomMoment>,
    clipDurationMs: Long,
    playheadMsProvider: () -> Long,
    selectedMomentId: String? = null,
    textCards: List<TextCard> = emptyList(),
    softCapScale: Float? = null,
    onMomentClick: (ZoomMoment) -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = clipDurationMs.coerceAtLeast(1L)
    val textMeasurer = rememberTextMeasurer()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceDark)
            .border(1.dp, DividerColor, RoundedCornerShape(8.dp))
            .testTag("zoom_strip_container")
    ) {
        val totalWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val totalHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        // 1. Cached Curve Path calculation (only invalidates when moments or duration change)
        val cachedCurvePath = remember(moments, safeDuration, totalWidthPx, totalHeightPx) {
            val path = Path()
            val sampleCount = 80
            for (i in 0..sampleCount) {
                val fraction = i.toFloat() / sampleCount.toFloat()
                val tMs = (fraction * safeDuration).toLong()
                val scale = ZoomMath.zoomStateAt(moments, tMs).scale

                val x = fraction * totalWidthPx
                // Map scale [1.0 .. 1.8] (or max moment) cleanly to bottom-to-top Y
                val maxGraphScale = maxOf(1.65f, softCapScale ?: 1.45f, moments.maxOfOrNull { it.toScale } ?: 1.45f)
                val normalizedScale = ((scale - 1.0f) / (maxGraphScale - 1.0f).coerceAtLeast(0.4f)).coerceIn(0f, 1f)
                val y = totalHeightPx - 8f - (normalizedScale * (totalHeightPx - 18f))

                if (i == 0) {
                    path.moveTo(x, y)
                } else {
                    path.lineTo(x, y)
                }
            }
            path
        }

        // Tap gesture detection for blocks and seek
        val tapModifier = Modifier.pointerInput(moments, safeDuration) {
            detectTapGestures { offset ->
                val tappedFraction = (offset.x / totalWidthPx).coerceIn(0f, 1f)
                val tappedTimeMs = (tappedFraction * safeDuration).toLong()

                // Check if tapped inside any moment block
                val clickedMoment = moments.firstOrNull { moment ->
                    val startX = (moment.startMs.toFloat() / safeDuration.toFloat()) * totalWidthPx
                    val endX = (moment.endMs.toFloat() / safeDuration.toFloat()) * totalWidthPx
                    offset.x in (startX - 12f)..(endX + 12f)
                }

                if (clickedMoment != null) {
                    onMomentClick(clickedMoment)
                }
                onSeek(clickedMoment?.startMs ?: tappedTimeMs)
            }
        }

        // Base Layer: Mini Line Graph & Moment Blocks
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(tapModifier)
        ) {
            val w = size.width
            val h = size.height

            // Baseline at 1.0x
            drawLine(
                color = DividerColor.copy(alpha = 0.6f),
                start = Offset(0f, h - 8f),
                end = Offset(w, h - 8f),
                strokeWidth = 1f
            )

            // Draw cached continuous scale curve
            drawPath(
                path = cachedCurvePath,
                color = AccentYellow.copy(alpha = 0.45f),
                style = Stroke(width = 2.5f)
            )

            // Draw soft sharpness zoom cap line (U <= 1.6)
            if (softCapScale != null) {
                val maxGraphScale = maxOf(1.65f, softCapScale, moments.maxOfOrNull { it.toScale } ?: 1.45f)
                val capNorm = ((softCapScale - 1.0f) / (maxGraphScale - 1.0f).coerceAtLeast(0.4f)).coerceIn(0f, 1f)
                val capY = h - 8f - (capNorm * (h - 18f))
                drawLine(
                    color = AccentYellow.copy(alpha = 0.75f),
                    start = Offset(0f, capY),
                    end = Offset(w, capY),
                    strokeWidth = 1.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                )
                val capMeasured = textMeasurer.measure(
                    text = String.format(java.util.Locale.US, "cap %.2fx", softCapScale),
                    style = TextStyle(
                        fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentYellow.copy(alpha = 0.85f)
                    )
                )
                drawText(
                    textLayoutResult = capMeasured,
                    topLeft = Offset(w - capMeasured.size.width - 6f, (capY - capMeasured.size.height - 1f).coerceAtLeast(2f))
                )
            }

            // Draw Moment Blocks
            for (moment in moments) {
                val startFraction = (moment.startMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                val endFraction = (moment.endMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

                val blockStartX = startFraction * w
                val rawBlockW = (endFraction - startFraction) * w
                val blockW = rawBlockW.coerceAtLeast(16f) // Ensure minimum tap visibility

                val blockTop = 6f
                val blockH = h - 16f

                val isSelected = moment.id == selectedMomentId
                val blockColor = getZoomTypeColor(moment.type)

                // Block background
                drawRoundRect(
                    color = blockColor.copy(alpha = if (isSelected) 0.85f else 0.55f),
                    topLeft = Offset(blockStartX, blockTop),
                    size = Size(blockW, blockH),
                    cornerRadius = CornerRadius(6f, 6f)
                )

                // Border (highlight if selected)
                drawRoundRect(
                    color = if (isSelected) AccentYellow else blockColor,
                    topLeft = Offset(blockStartX, blockTop),
                    size = Size(blockW, blockH),
                    cornerRadius = CornerRadius(6f, 6f),
                    style = Stroke(width = if (isSelected) 2.5f else 1f)
                )

                // Direction arrow (↑ in / ↓ out)
                val arrow = if (moment.isZoomIn) "↑" else "↓"
                val label = "$arrow ${moment.type.label.take(4)}"

                if (blockW >= 24f) {
                    val measured = textMeasurer.measure(
                        text = if (blockW >= 50f) label else arrow,
                        style = TextStyle(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    )
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(
                            x = blockStartX + (blockW - measured.size.width) / 2f,
                            y = blockTop + (blockH - measured.size.height) / 2f
                        )
                    )
                }
            }

            // 3. Text Card markers along top of strip
            for (card in textCards) {
                if (!card.enabled) continue
                val cardStartX = (card.startMs.toFloat() / safeDuration.toFloat()) * size.width
                val cardEndX = ((card.startMs + card.durationMs).toFloat() / safeDuration.toFloat()) * size.width
                val cardW = (cardEndX - cardStartX).coerceAtLeast(8f)
                val cardColor = when (card.style) {
                    TextCardStyle.RED -> Color(0xFFE21B1B)
                    TextCardStyle.BLACK -> Color(0xFF3B414F)
                    TextCardStyle.BRAND -> Color(0xFF5BE49B)
                }

                drawRoundRect(
                    color = cardColor,
                    topLeft = Offset(cardStartX, 3f),
                    size = Size(cardW, 7f),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
            }
        }

        // Overlay Layer: Playhead (evaluated dynamically without recomposing base)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val playheadMs = playheadMsProvider()
            val playheadFraction = (playheadMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
            val playheadX = playheadFraction * size.width

            // Vertical needle
            drawLine(
                color = AccentYellow,
                start = Offset(playheadX, 0f),
                end = Offset(playheadX, size.height),
                strokeWidth = 2.5f
            )

            // Playhead head indicator
            drawCircle(
                color = AccentYellow,
                radius = 4f,
                center = Offset(playheadX, 4f)
            )
        }
    }
}

/**
 * Maps ZoomType to distinctive semantic Material colors.
 */
fun getZoomTypeColor(type: ZoomType): Color {
    return when (type) {
        ZoomType.ZOOM_IN -> Color(0xFF6366F1) // Indigo/Blue
        ZoomType.ZOOM_OUT -> Color(0xFF06B6D4) // Cyan
        ZoomType.SLOW_PUSH -> Color(0xFFF59E0B) // Amber
        ZoomType.PUNCH -> Color(0xFFFACC15) // Gold
        ZoomType.PULL_BACK -> Color(0xFF10B981) // Emerald Green
    }
}
