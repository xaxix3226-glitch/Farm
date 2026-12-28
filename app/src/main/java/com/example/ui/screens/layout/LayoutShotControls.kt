package com.example.ui.screens.layout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.layout.ShotFramingMath
import com.example.domain.model.FramingShot
import com.example.domain.model.PauseCutEdit
import com.example.domain.model.ShotSplitConfig
import com.example.domain.model.ShotSplitMode
import com.example.domain.model.SplitSecondSourceMode
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

/**
 * Compact pill selector row for switching between shots (`Shot 1`, `Shot 2`, ...),
 * matching the reference layout with bright green active pill styling.
 */
@Composable
fun ShotChipsRow(
    shots: List<FramingShot>,
    activeShotId: String,
    onSelectShot: (FramingShot) -> Unit,
    onSeekRelMs: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("shot_timeline_bar"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        shots.forEachIndexed { idx, shot ->
            val isSelected = shot.id == activeShotId
            val hasSplit = shot.split?.isEnabled == true
            val hasMovePts = shot.movePoints.isNotEmpty()
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 64.dp, minHeight = 48.dp)
                    .clickable {
                        onSelectShot(shot)
                        onSeekRelMs(shot.startMs)
                    }
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        selected = isSelected
                        contentDescription = "Shot ${idx + 1}"
                    }
                    .testTag("shot_segment_$idx"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) Accent else Raised)
                        .border(
                            width = 1.dp,
                            color = if (isSelected) Accent else DividerColor,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = if (hasSplit) "Shot ${idx + 1} · S" else "Shot ${idx + 1}",
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) OnAccent else TextPrimary,
                        maxLines = 1
                    )
                    if (hasMovePts) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) OnAccent else Accent)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CropTrayContent(
    shots: List<FramingShot>,
    activeShot: FramingShot,
    clipDurationMs: Long,
    currentRelMs: Long,
    pauseCuts: List<PauseCutEdit>,
    isDetectingCuts: Boolean,
    detectProgress: Float,
    cutError: String?,
    onSelectShot: (FramingShot) -> Unit,
    onSeekRelMs: (Long) -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onDetectCuts: () -> Unit,
    onNewCropHere: () -> Unit,
    onAddMovePoint: () -> Unit,
    onRemoveMovePoint: (String) -> Unit,
    onOpenCopyDialog: () -> Unit,
    onResetShot: () -> Unit,
    onRemoveManualCut: () -> Unit
) {
    val activeIdx = shots.indexOfFirst { it.id == activeShot.id }.coerceAtLeast(0)
    val nearbyPoint = ShotFramingMath.findNearbyMovePoint(activeShot, currentRelMs)
    val canCopyFromOther = shots.size > 1
    val canRemoveCut = activeIdx > 0 && activeShot.isManualCut

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("layout_crop_tray"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (isDetectingCuts) {
            LinearProgressIndicator(
                progress = { detectProgress.coerceIn(0f, 1f) },
                color = Accent,
                trackColor = Raised,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .testTag("crop_detect_progress")
            )
        }

        if (!cutError.isNullOrBlank()) {
            Text(
                text = cutError,
                fontSize = 11.sp,
                color = ErrorRed,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("crop_cut_error_text")
            )
        }

        // Action row matching reference order
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompactTrayButton(
                label = "Zoom −",
                onClick = onZoomOut,
                enabled = activeShot.crop.zoom > ShotFramingMath.MIN_ZOOM + 0.01f,
                testTag = "crop_zoom_out_button"
            )
            CompactTrayButton(
                label = "Zoom +",
                onClick = onZoomIn,
                enabled = activeShot.crop.zoom < ShotFramingMath.MAX_ZOOM - 0.01f,
                testTag = "crop_zoom_in_button"
            )
            CompactTrayButton(
                label = "New crop here",
                onClick = onNewCropHere,
                testTag = "crop_new_here_button"
            )
            if (nearbyPoint != null) {
                CompactTrayButton(
                    label = "Remove point",
                    onClick = { onRemoveMovePoint(nearbyPoint.id) },
                    isError = true,
                    testTag = "crop_remove_move_point_button"
                )
            } else {
                CompactTrayButton(
                    label = "Add move point",
                    onClick = onAddMovePoint,
                    testTag = "crop_add_move_point_button"
                )
            }
            CompactTrayButton(
                label = "Copy from shot",
                onClick = onOpenCopyDialog,
                enabled = canCopyFromOther,
                testTag = "crop_copy_from_shot_button"
            )
            CompactTrayButton(
                label = if (isDetectingCuts) "Scanning…" else "Detect cuts",
                onClick = onDetectCuts,
                enabled = !isDetectingCuts,
                isError = !cutError.isNullOrBlank(),
                showSpinner = isDetectingCuts,
                testTag = "crop_detect_cuts_button"
            )
            CompactTrayButton(
                label = "Reset",
                onClick = onResetShot,
                testTag = "crop_reset_shot_button"
            )
            if (canRemoveCut) {
                CompactTrayButton(
                    label = "Merge cut",
                    onClick = onRemoveManualCut,
                    testTag = "crop_merge_cut_button"
                )
            }
        }

        // Move-point quick chips if the active shot has glide points
        if (activeShot.movePoints.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Points:",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
                activeShot.movePoints.forEachIndexed { idx, pt ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Raised)
                            .border(1.dp, Accent.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                            .clickable { onSeekRelMs(pt.timeMs) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("shot_move_point_marker_$idx")
                    ) {
                        Text(
                            text = formatShotTimeMs(pt.timeMs),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Accent
                        )
                    }
                }
            }
        }

        Text(
            text = "Drag the green box. Each shot keeps its own crop.",
            fontSize = 11.sp,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SplitTrayContent(
    shots: List<FramingShot>,
    activeShot: FramingShot,
    clipDurationMs: Long,
    sourceDurationMs: Long,
    currentRelMs: Long,
    pauseCuts: List<PauseCutEdit>,
    editingFirstHalf: Boolean,
    secondaryError: String?,
    onSelectEditingHalf: (isFirst: Boolean) -> Unit,
    onSelectShot: (FramingShot) -> Unit,
    onSeekRelMs: (Long) -> Unit,
    onSelectMode: (ShotSplitMode) -> Unit,
    onSwapHalves: () -> Unit,
    onResetSplit: () -> Unit,
    onSelectSecondSourceMode: (SplitSecondSourceMode) -> Unit,
    onUpdateSecondStartMs: (Long) -> Unit
) {
    val split = activeShot.split ?: ShotSplitConfig()
    val safeSourceDur = sourceDurationMs.coerceAtLeast(clipDurationMs).coerceAtLeast(1000L)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("layout_split_tray"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (!secondaryError.isNullOrBlank()) {
            Text(
                text = secondaryError,
                fontSize = 11.sp,
                color = ErrorRed,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("split_secondary_error_text")
            )
        }

        // Primary row matching reference: Off | Top and bottom | Side by side | Edit first | Edit second
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ShotSplitMode.entries.forEach { mode ->
                CompactTrayButton(
                    label = mode.label,
                    selected = split.mode == mode,
                    onClick = { onSelectMode(mode) },
                    testTag = "split_mode_${mode.name.lowercase()}"
                )
            }

            if (split.isEnabled) {
                CompactTrayButton(
                    label = "Edit first",
                    selected = editingFirstHalf,
                    onClick = { onSelectEditingHalf(true) },
                    testTag = "split_edit_first_button"
                )
                CompactTrayButton(
                    label = "Edit second",
                    selected = !editingFirstHalf,
                    onClick = { onSelectEditingHalf(false) },
                    testTag = "split_edit_second_button"
                )
            }
        }

        if (split.isEnabled) {
            // Secondary actions: Swap, Reset, Same moment / Another moment
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompactTrayButton(
                    label = "Swap",
                    onClick = onSwapHalves,
                    testTag = "split_swap_button"
                )
                CompactTrayButton(
                    label = "Reset",
                    onClick = onResetSplit,
                    testTag = "split_reset_button"
                )
                SplitSecondSourceMode.entries.forEach { srcMode ->
                    CompactTrayButton(
                        label = srcMode.label,
                        selected = split.secondSourceMode == srcMode,
                        onClick = { onSelectSecondSourceMode(srcMode) },
                        subtleSelected = true,
                        testTag = "split_source_${srcMode.name.lowercase()}"
                    )
                }
            }

            if (split.secondSourceMode == SplitSecondSourceMode.ANOTHER_MOMENT) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("split_another_moment_controls"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.VolumeOff,
                        contentDescription = "Second half is muted",
                        tint = TextSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    TextButton(
                        onClick = {
                            onUpdateSecondStartMs((split.secondStartMs - 1000L).coerceIn(0L, safeSourceDur))
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("split_second_minus_1s")
                    ) {
                        Text("-1s", fontSize = 11.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    }
                    Slider(
                        value = split.secondStartMs.coerceIn(0L, safeSourceDur).toFloat(),
                        onValueChange = { onUpdateSecondStartMs(it.toLong()) },
                        valueRange = 0f..safeSourceDur.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = Accent,
                            activeTrackColor = Accent,
                            inactiveTrackColor = Raised
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("split_second_start_slider")
                    )
                    TextButton(
                        onClick = {
                            onUpdateSecondStartMs((split.secondStartMs + 1000L).coerceIn(0L, safeSourceDur))
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("split_second_plus_1s")
                    ) {
                        Text("+1s", fontSize = 11.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text = formatShotTimeMs(split.secondStartMs),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Accent,
                        modifier = Modifier.testTag("split_second_start_label")
                    )
                }
            }
        }

        Text(
            text = "Drag the green box for the chosen half.",
            fontSize = 11.sp,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun CopyCropFromShotDialog(
    shots: List<FramingShot>,
    targetShotId: String,
    onPickSource: (FramingShot) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface,
        title = {
            Text(
                text = "Copy crop from shot",
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                shots.forEachIndexed { idx, shot ->
                    if (shot.id == targetShotId) return@forEachIndexed
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Raised)
                            .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                            .clickable { onPickSource(shot) }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("copy_crop_source_shot_$idx"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Shot ${idx + 1} (${formatShotTimeMs(shot.startMs)} – ${formatShotTimeMs(shot.endMs)})",
                            fontSize = 13.sp,
                            color = TextPrimary,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = String.format(Locale.US, "%.1f×", shot.crop.zoom),
                            fontSize = 12.sp,
                            color = Accent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun CompactTrayButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    subtleSelected: Boolean = false,
    enabled: Boolean = true,
    isError: Boolean = false,
    showSpinner: Boolean = false,
    testTag: String
) {
    val bgColor = when {
        selected && !subtleSelected -> Accent
        selected && subtleSelected -> Accent.copy(alpha = 0.18f)
        enabled -> Raised
        else -> Raised.copy(alpha = 0.45f)
    }
    val borderColor = when {
        isError -> ErrorRed.copy(alpha = 0.7f)
        selected -> Accent
        enabled -> DividerColor
        else -> DividerColor.copy(alpha = 0.4f)
    }
    val textColor = when {
        isError -> ErrorRed
        selected && !subtleSelected -> OnAccent
        selected && subtleSelected -> Accent
        enabled -> TextPrimary
        else -> TextSecondary.copy(alpha = 0.6f)
    }

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = if (selected) Role.RadioButton else Role.Button
                this.selected = selected
            }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .height(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(bgColor)
                .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (showSpinner) {
                CircularProgressIndicator(
                    color = Accent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = textColor,
                maxLines = 1
            )
        }
    }
}

private fun formatShotTimeMs(ms: Long): String {
    val totalTenths = (ms.coerceAtLeast(0L) / 100L)
    val tenths = totalTenths % 10L
    val totalSecs = totalTenths / 10L
    val secs = totalSecs % 60L
    val mins = totalSecs / 60L
    return String.format(Locale.US, "%d:%02d.%d", mins, secs, tenths)
}
