package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.transcription.PauseSensitivity
import com.example.ui.MainViewModel
import com.example.ui.theme.Accent
import com.example.ui.theme.Amber
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun TightenPausesScreen(
    state: MainViewModel.TightenPausesUiState,
    isPlaying: Boolean,
    onSensitivityChange: (PauseSensitivity) -> Unit,
    onTogglePreview: (String?) -> Unit,
    onTogglePauseRestored: (String) -> Unit,
    onRetry: () -> Unit,
    onSkip: () -> Unit,
    onApplyCuts: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (state is MainViewModel.TightenPausesUiState.Hidden) return

    BackHandler { onSkip() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("tighten_pauses_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Surface)
                .border(1.dp, DividerColor, RoundedCornerShape(18.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header row: "Tighten pauses" + "Optional"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Tighten pauses",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.testTag("tighten_pauses_title")
                )
                Text(
                    text = "Optional",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary,
                    modifier = Modifier.testTag("tighten_pauses_optional_label")
                )
            }

            when (state) {
                is MainViewModel.TightenPausesUiState.Analyzing -> {
                    Spacer(modifier = Modifier.weight(1f))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Raised)
                            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                            .padding(18.dp)
                            .testTag("tighten_pauses_analyzing_card"),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Scanning clip audio for quiet pauses...",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        LinearProgressIndicator(
                            progress = { state.progress.coerceIn(0f, 1f) },
                            color = Accent,
                            trackColor = Surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .testTag("tighten_pauses_progress")
                        )
                        Text(
                            text = "${(state.progress.coerceIn(0f, 1f) * 100f).roundToInt()}% analyzed",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    OutlinedButton(
                        onClick = onSkip,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("tighten_pauses_skip_button")
                    ) {
                        Text(
                            text = "Skip",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                }

                is MainViewModel.TightenPausesUiState.Error -> {
                    Spacer(modifier = Modifier.weight(1f))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ErrorRed.copy(alpha = 0.14f))
                            .border(1.dp, ErrorRed.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(16.dp)
                            .testTag("tighten_pauses_error_card"),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = "Pause detection failed",
                                tint = ErrorRed,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Could not detect pauses",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                        Text(
                            text = state.message,
                            fontSize = 13.sp,
                            color = TextPrimary,
                            modifier = Modifier.testTag("tighten_pauses_error_message")
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRetry,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("tighten_pauses_retry_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Retry pause detection",
                                tint = Accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Retry",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        }
                        Button(
                            onClick = onSkip,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Accent,
                                contentColor = OnAccent
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("tighten_pauses_skip_button")
                        ) {
                            Text(
                                text = "Continue without it",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                is MainViewModel.TightenPausesUiState.Ready -> {
                    val activeCuts = state.items.filter { !it.isRestored }
                    val cutCount = activeCuts.size
                    val totalRemovedMs = activeCuts.sumOf { it.pause.cutDurationMs }
                    val isAnyHeaderPreviewPlaying = state.previewingPauseId != null && isPlaying

                    // Top waveform preview card matching mockup
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Raised)
                            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                            .testTag("tighten_pauses_preview_card"),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = state.items.isNotEmpty()) { onTogglePreview(null) }
                                    .testTag("tighten_pauses_header_play_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isAnyHeaderPreviewPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isAnyHeaderPreviewPlaying) "Pause preview" else "Play preview",
                                    tint = if (state.items.isNotEmpty()) TextPrimary else TextSecondary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            WaveformPausePreviewStrip(
                                bars = state.waveformBars,
                                clipDurationMs = state.clipDurationMs,
                                items = state.items,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .testTag("tighten_pauses_waveform")
                            )
                        }

                        Text(
                            text = "Preview plays 2 s before and after the cut",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }

                    // Sensitivity slider: Gentle (0.8s) | Balanced (0.5s, default) | Tight (0.3s)
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Slider(
                            value = state.sensitivity.sliderStep.toFloat(),
                            onValueChange = { raw ->
                                val next = PauseSensitivity.fromSliderValue(raw)
                                if (next != state.sensitivity) {
                                    onSensitivityChange(next)
                                }
                            },
                            valueRange = 0f..2f,
                            steps = 1,
                            colors = SliderDefaults.colors(
                                thumbColor = TextPrimary,
                                activeTrackColor = DividerColor,
                                inactiveTrackColor = DividerColor,
                                activeTickColor = TextSecondary,
                                inactiveTickColor = TextSecondary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("tighten_pauses_sensitivity_slider")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Gentle",
                                fontSize = 12.sp,
                                fontWeight = if (state.sensitivity == PauseSensitivity.GENTLE) FontWeight.Bold else FontWeight.Normal,
                                color = if (state.sensitivity == PauseSensitivity.GENTLE) TextPrimary else TextSecondary
                            )
                            Text(
                                text = "${state.sensitivity.label} (> ${formatSecondsTenths(state.sensitivity.minPauseMs)} s)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextSecondary,
                                modifier = Modifier.testTag("tighten_pauses_sensitivity_label")
                            )
                            Text(
                                text = "Tight",
                                fontSize = 12.sp,
                                fontWeight = if (state.sensitivity == PauseSensitivity.TIGHT) FontWeight.Bold else FontWeight.Normal,
                                color = if (state.sensitivity == PauseSensitivity.TIGHT) TextPrimary else TextSecondary
                            )
                        }
                    }

                    HorizontalDivider(color = DividerColor)

                    // Pause rows list
                    if (state.items.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No long pauses found at this sensitivity.",
                                fontSize = 14.sp,
                                color = TextSecondary,
                                modifier = Modifier.testTag("tighten_pauses_empty_text")
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .testTag("tighten_pauses_list"),
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            itemsIndexed(
                                items = state.items,
                                key = { _, item -> item.pause.id }
                            ) { idx, item ->
                                val isRowPlaying = state.previewingPauseId == item.pause.id && isPlaying
                                PauseCandidateRow(
                                    index = idx,
                                    item = item,
                                    isPlaying = isRowPlaying,
                                    onPlayClick = { onTogglePreview(item.pause.id) },
                                    onToggleCutRestored = { onTogglePauseRestored(item.pause.id) }
                                )
                                if (idx < state.items.lastIndex) {
                                    HorizontalDivider(color = DividerColor)
                                }
                            }
                        }
                    }

                    // Summary row: "3 cuts, 2.9 s removed" + "Undo after applying"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$cutCount ${if (cutCount == 1) "cut" else "cuts"}, ${formatSecondsTenths(totalRemovedMs)} s removed",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            modifier = Modifier.testTag("tighten_pauses_summary_text")
                        )
                        Text(
                            text = "Undo after applying",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }

                    // Bottom action buttons: Skip | Apply cuts
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = onSkip,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Raised,
                                contentColor = TextPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("tighten_pauses_skip_button")
                        ) {
                            Text(
                                text = "Skip",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        }

                        Button(
                            onClick = onApplyCuts,
                            enabled = cutCount > 0,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Raised,
                                contentColor = TextPrimary,
                                disabledContainerColor = Raised.copy(alpha = 0.5f),
                                disabledContentColor = TextSecondary
                            ),
                            border = BorderStroke(1.dp, if (cutCount > 0) Accent.copy(alpha = 0.7f) else DividerColor),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("tighten_pauses_apply_button")
                        ) {
                            Text(
                                text = "Apply cuts",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (cutCount > 0) Accent else TextSecondary
                            )
                        }
                    }
                }

                MainViewModel.TightenPausesUiState.Hidden -> Unit
            }
        }
    }
}

@Composable
private fun PauseCandidateRow(
    index: Int,
    item: MainViewModel.PauseReviewItem,
    isPlaying: Boolean,
    onPlayClick: () -> Unit,
    onToggleCutRestored: () -> Unit
) {
    val timestampText = formatTimestampTenths(item.pause.cutStartMs)
    val subtitleText = if (item.isRestored) {
        "Kept, left as is"
    } else {
        "Pause of ${formatSecondsTenths(item.pause.cutDurationMs)} s will be removed"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .testTag("tighten_pauses_row_$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = Raised,
            border = BorderStroke(1.dp, DividerColor),
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onPlayClick)
                .testTag("tighten_pauses_row_play_$index")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pause cut preview" else "Play 2 seconds before and after cut",
                    tint = TextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = timestampText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                modifier = Modifier.testTag("tighten_pauses_row_time_$index")
            )
            Text(
                text = subtitleText,
                fontSize = 12.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("tighten_pauses_row_subtitle_$index")
            )
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (item.isRestored) Amber.copy(alpha = 0.16f) else Raised,
            border = BorderStroke(1.dp, if (item.isRestored) Amber.copy(alpha = 0.55f) else DividerColor),
            modifier = Modifier
                .defaultMinSize(minWidth = 94.dp, minHeight = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onToggleCutRestored)
                .testTag("tighten_pauses_row_toggle_$index")
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (item.isRestored) "Restored" else "Cut",
                    fontSize = 13.sp,
                    fontWeight = if (item.isRestored) FontWeight.Bold else FontWeight.Medium,
                    color = if (item.isRestored) Amber else TextPrimary
                )
            }
        }
    }
}

@Composable
private fun WaveformPausePreviewStrip(
    bars: List<Float>,
    clipDurationMs: Long,
    items: List<MainViewModel.PauseReviewItem>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val count = bars.size.coerceAtLeast(1)
        val clipDur = clipDurationMs.coerceAtLeast(1L).toFloat()
        val slotW = size.width / count.toFloat()
        val centerY = size.height * 0.5f

        for (i in 0 until count) {
            val binStartMs = (i / count.toFloat()) * clipDur
            val binEndMs = ((i + 1) / count.toFloat()) * clipDur
            val binMidMs = (binStartMs + binEndMs) * 0.5f

            val overlappingPause = items.firstOrNull { item ->
                binMidMs >= item.pause.cutStartMs && binMidMs <= item.pause.cutEndMs
            }

            val cx = (i + 0.5f) * slotW
            if (overlappingPause != null && !overlappingPause.isRestored) {
                // Red dot marker for pause stretches that will be cut
                val radius = (slotW * 0.24f).coerceIn(2.dp.toPx(), 3.5.dp.toPx())
                drawCircle(
                    color = ErrorRed,
                    radius = radius,
                    center = Offset(cx, centerY)
                )
            } else {
                val amp = bars[i].coerceIn(0.08f, 1f)
                val barH = (size.height * amp).coerceAtLeast(4.dp.toPx())
                val barW = (slotW * 0.45f).coerceIn(2.dp.toPx(), 4.5.dp.toPx())
                drawRoundRect(
                    color = if (overlappingPause != null) Amber.copy(alpha = 0.7f) else TextSecondary.copy(alpha = 0.9f),
                    topLeft = Offset(cx - barW * 0.5f, centerY - barH * 0.5f),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f)
                )
            }
        }
    }
}

private fun formatTimestampTenths(ms: Long): String {
    val tenthsTotal = (ms.coerceAtLeast(0L) + 50L) / 100L
    val totalSec = tenthsTotal / 10L
    val tenth = tenthsTotal % 10L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d.%d", mins, secs, tenth)
}

private fun formatSecondsTenths(ms: Long): String {
    return String.format(Locale.US, "%.1f", ms.coerceAtLeast(0L) / 1000f)
}
