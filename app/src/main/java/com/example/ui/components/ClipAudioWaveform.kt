package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.Accent
import com.example.ui.theme.Amber
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Ground
import com.example.ui.theme.Raised
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sqrt

sealed interface WaveformUiState {
    data object Idle : WaveformUiState
    data object Loading : WaveformUiState
    data class Ready(
        val bins: List<Float>,
        val hasAudioTrack: Boolean
    ) : WaveformUiState
}

enum class WaveformLevel {
    QUIET,
    MEDIUM,
    LOUD
}

/**
 * Pure math helpers for normalizing RMS audio energy bins and classifying quiet vs loud segments.
 */
object ClipWaveformMath {
    const val DEFAULT_BIN_COUNT = 120
    const val QUIET_THRESHOLD = 0.20f
    const val LOUD_THRESHOLD = 0.68f

    fun classifyAmplitude(normalized: Float): WaveformLevel {
        val clamped = normalized.coerceIn(0f, 1f)
        return when {
            clamped < QUIET_THRESHOLD -> WaveformLevel.QUIET
            clamped >= LOUD_THRESHOLD -> WaveformLevel.LOUD
            else -> WaveformLevel.MEDIUM
        }
    }

    /**
     * Normalizes raw RMS values into perceptual [0f..1f] bar heights so both quiet pauses and
     * loud speech peaks remain visually distinguishable.
     */
    fun normalizeBins(rawRms: FloatArray): List<Float> {
        if (rawRms.isEmpty()) return emptyList()
        var maxRms = 0f
        for (v in rawRms) {
            if (v > maxRms) maxRms = v
        }
        if (maxRms <= 1e-6f) {
            return List(rawRms.size) { 0f }
        }
        return rawRms.map { v ->
            val ratio = (v / maxRms).coerceIn(0f, 1f)
            ratio.pow(0.65f).coerceIn(0f, 1f)
        }
    }

    /**
     * Computes [binCount] normalized RMS bins from mono PCM float samples (-1f..1f).
     */
    fun downsamplePcmToBins(
        pcmSamples: FloatArray,
        binCount: Int = DEFAULT_BIN_COUNT
    ): List<Float> {
        val safeBins = binCount.coerceAtLeast(1)
        if (pcmSamples.isEmpty()) return List(safeBins) { 0f }
        val rawRms = FloatArray(safeBins)
        val total = pcmSamples.size
        for (b in 0 until safeBins) {
            val startIdx = ((b.toLong() * total) / safeBins).toInt()
            val endIdx = (((b + 1L) * total) / safeBins).toInt().coerceAtLeast(startIdx + 1).coerceAtMost(total)
            var sumSq = 0.0
            var count = 0
            for (i in startIdx until endIdx) {
                val s = pcmSamples[i].toDouble()
                sumSq += s * s
                count++
            }
            rawRms[b] = if (count > 0) sqrt(sumSq / count).toFloat() else 0f
        }
        return normalizeBins(rawRms)
    }
}

/**
 * Compact audio waveform overlay displayed directly below the Clip step video timeline
 * so users can visually spot quiet pauses and loud peaks for accurate cutting.
 */
@Composable
fun ClipAudioWaveformOverlay(
    waveformState: WaveformUiState,
    durationMs: Long,
    clipStartMs: Long,
    clipEndMs: Long,
    currentPositionMs: Long,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationMs.coerceAtLeast(100L)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val density = LocalDensity.current
    val horizontalPadPx = with(density) { 12.dp.toPx() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Ground)
            .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("clip_waveform_overlay"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Compact header & Quiet/Loud visual key
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = when (waveformState) {
                    is WaveformUiState.Loading -> "Audio waveform (analyzing…)"
                    is WaveformUiState.Ready -> if (waveformState.hasAudioTrack) "Audio waveform" else "Audio waveform (no audio)"
                    WaveformUiState.Idle -> "Audio waveform"
                },
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextSecondary
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WaveformLegendDot(color = TextSecondary.copy(alpha = 0.45f), label = "Quiet")
                WaveformLegendDot(color = Accent, label = "Speech")
                WaveformLegendDot(color = Amber, label = "Peak")
            }
        }

        // Waveform Canvas aligned horizontally with ClipRangeSlider (12.dp outer + 12.dp inner track padding)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Raised.copy(alpha = 0.45f))
                .semantics {
                    contentDescription = "Audio waveform timeline. Tap anywhere to seek playhead."
                }
                .pointerInput(safeDuration) {
                    detectTapGestures { offset ->
                        val usableW = (size.width - horizontalPadPx * 2f).coerceAtLeast(1f)
                        val fraction = ((offset.x - horizontalPadPx) / usableW).coerceIn(0f, 1f)
                        val seekMs = (fraction.toDouble() * safeDuration.toDouble()).roundToLong()
                        latestOnSeekTo(seekMs)
                    }
                }
                .testTag("clip_waveform_canvas")
        ) {
            val w = size.width
            val h = size.height
            val usableW = (w - horizontalPadPx * 2f).coerceAtLeast(1f)
            val centerY = h / 2f

            // Highlight selected clip region behind waveform bars
            val startFrac = (clipStartMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
            val endFrac = (clipEndMs.toFloat() / safeDuration.toFloat()).coerceIn(startFrac, 1f)
            val startX = horizontalPadPx + startFrac * usableW
            val endX = horizontalPadPx + endFrac * usableW
            drawRect(
                color = Accent.copy(alpha = 0.12f),
                topLeft = Offset(startX, 0f),
                size = Size((endX - startX).coerceAtLeast(2f), h)
            )

            val bins = when (waveformState) {
                is WaveformUiState.Ready -> waveformState.bins
                else -> emptyList()
            }

            if (bins.isNotEmpty()) {
                val count = bins.size
                val slotW = usableW / count.toFloat()
                val barW = (slotW * 0.65f).coerceAtLeast(1.5f)
                val maxBarHalfH = (h * 0.44f).coerceAtLeast(2f)
                val corner = CornerRadius(barW / 2f, barW / 2f)

                for (i in 0 until count) {
                    val norm = bins[i].coerceIn(0f, 1f)
                    val binFrac = (i + 0.5f) / count.toFloat()
                    val insideSelection = binFrac in startFrac..endFrac
                    val level = ClipWaveformMath.classifyAmplitude(norm)

                    val barColor = when {
                        !insideSelection -> when (level) {
                            WaveformLevel.QUIET -> TextSecondary.copy(alpha = 0.20f)
                            WaveformLevel.MEDIUM -> TextSecondary.copy(alpha = 0.38f)
                            WaveformLevel.LOUD -> Amber.copy(alpha = 0.42f)
                        }
                        level == WaveformLevel.QUIET -> TextSecondary.copy(alpha = 0.42f)
                        level == WaveformLevel.LOUD -> Amber
                        else -> Accent
                    }

                    val halfH = (norm * maxBarHalfH).coerceAtLeast(1.5.dp.toPx())
                    val barX = horizontalPadPx + i * slotW + (slotW - barW) / 2f
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(barX, centerY - halfH),
                        size = Size(barW, halfH * 2f),
                        cornerRadius = corner
                    )
                }
            } else {
                // Baseline while analyzing or when source has no audio track
                val baselineColor = if (waveformState is WaveformUiState.Loading) {
                    Accent.copy(alpha = 0.35f)
                } else {
                    TextSecondary.copy(alpha = 0.28f)
                }
                drawLine(
                    color = baselineColor,
                    start = Offset(horizontalPadPx, centerY),
                    end = Offset(horizontalPadPx + usableW, centerY),
                    strokeWidth = 1.5.dp.toPx()
                )
            }

            // Cut boundary markers aligned with Start / End thumbs
            drawLine(
                color = Accent,
                start = Offset(startX, 0f),
                end = Offset(startX, h),
                strokeWidth = 1.5.dp.toPx()
            )
            drawLine(
                color = Accent,
                start = Offset(endX, 0f),
                end = Offset(endX, h),
                strokeWidth = 1.5.dp.toPx()
            )

            // Live playhead needle
            val playFrac = (currentPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
            val playX = horizontalPadPx + playFrac * usableW
            drawLine(
                color = Color.White.copy(alpha = 0.9f),
                start = Offset(playX, 0f),
                end = Offset(playX, h),
                strokeWidth = 1.5.dp.toPx()
            )
        }
    }
}

@Composable
private fun WaveformLegendDot(
    color: Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            fontSize = 9.sp,
            color = TextPrimary.copy(alpha = 0.72f)
        )
    }
}
