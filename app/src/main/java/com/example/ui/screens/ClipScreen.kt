package com.example.ui.screens

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import com.example.ui.MainViewModel
import com.example.ui.components.ClipTimeline
import com.example.ui.components.ClipTimelineMath
import com.example.ui.components.NumberPadDialog
import com.example.ui.components.VideoPlayerView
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
import com.example.util.TimeUtil

@OptIn(UnstableApi::class)
@Composable
fun ClipScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val job by viewModel.currentJob.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()
    val durationMs by viewModel.clipPlayer.durationMs.collectAsState()
    val waveformState by viewModel.waveformState.collectAsState()
    val segments by viewModel.clipSegments.collectAsState()
    val selectedSegmentId by viewModel.selectedClipSegmentId.collectAsState()
    val canContinue by viewModel.canContinueFromClip.collectAsState()
    val clipContinueLengthMs by viewModel.clipContinueLengthMs.collectAsState()

    val currentJob = job ?: return
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId }
        ?: currentJob.clips.firstOrNull()
        ?: return
    val totalDuration = maxOf(
        if (durationMs > 0L) durationMs else currentJob.sourceDurationMs,
        activeClip.endMs
    ).coerceAtLeast(ClipTimelineMath.MIN_SEGMENT_MS)

    LaunchedEffect(currentJob.id, activeClip.id, currentJob.sourceUri) {
        viewModel.initClipTimelineFromJob(currentJob, resetHistory = false)
    }

    LaunchedEffect(currentJob.sourceUri, totalDuration) {
        viewModel.ensureClipWaveformLoaded(currentJob.sourceUri, totalDuration)
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.releaseClipTimelineResources()
        }
    }

    var cutModeTab by remember { mutableIntStateOf(0) } // 0 = Single clip, 1 = Paste list
    var pasteRangesText by remember { mutableStateOf("") }
    var pasteErrors by remember { mutableStateOf<List<String>>(emptyList()) }
    var editingStartEdge by remember { mutableStateOf<Boolean?>(null) }
    var isScrubbingTimeline by remember { mutableStateOf(false) }
    var timelineZoomScale by remember { mutableFloatStateOf(1f) }

    val selectedSegment = segments.find { it.id == selectedSegmentId } ?: segments.firstOrNull()
    val canSplit = ClipTimelineMath.canSplitAt(segments, currentPositionMs)
    val canTrimOutside = selectedSegment != null && (segments.size > 1 ||
        selectedSegment.startMs > 0L || selectedSegment.endMs < totalDuration)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. BIG VIDEO PREVIEW WITH FLOATING LIME CLIP LENGTH BADGE
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black)
                .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                .testTag("clip_preview_container")
        ) {
            VideoPlayerView(
                exoPlayer = viewModel.clipPlayer.exoPlayer,
                isPlaying = isPlaying,
                onTogglePlayPause = { viewModel.clipPlayer.togglePlayPause() },
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT,
                sourceUri = currentJob.sourceUri,
                currentPositionMs = currentPositionMs,
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (canContinue) Accent else Amber.copy(alpha = 0.22f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .testTag("clip_length_badge")
            ) {
                Text(
                    text = if (canContinue) {
                        "Clip ${TimeUtil.formatMs(clipContinueLengthMs)}"
                    } else {
                        "${segments.size} parts · tap Trim outside"
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (canContinue) OnAccent else Amber
                )
            }
        }

        // 2. LARGE CENTERED TIME READOUT + COMPACT START/END PILLS
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val posLabel = if (isScrubbingTimeline || timelineZoomScale >= 4f) {
                TimeUtil.formatMsWithTenths(currentPositionMs)
            } else {
                TimeUtil.formatMs(currentPositionMs)
            }
            Text(
                text = "$posLabel / ${TimeUtil.formatMs(totalDuration)}",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("clip_playback_time_text")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EdgeTimePill(
                    label = "In",
                    timeMs = selectedSegment?.startMs ?: activeClip.startMs,
                    enabled = selectedSegment != null,
                    onClick = { editingStartEdge = true },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("clip_start_time_button")
                )
                EdgeTimePill(
                    label = "Out",
                    timeMs = selectedSegment?.endMs ?: activeClip.endMs,
                    enabled = selectedSegment != null,
                    onClick = { editingStartEdge = false },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("clip_end_time_button")
                )
            }
        }

        // 3. SINGLE CLIP / PASTE LIST SEGMENTED SWITCH
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Surface)
                .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                .padding(4.dp)
                .testTag("cut_mode_switch"),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("Single clip", "Paste list").forEachIndexed { idx, label ->
                val selected = cutModeTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) Raised else Color.Transparent)
                        .clickable { cutModeTab = idx }
                        .testTag(if (idx == 0) "cut_mode_single" else "cut_mode_paste"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) TextPrimary else TextSecondary
                    )
                }
            }
        }

        if (cutModeTab == 0) {
            // 4A. FIXED-CENTER-PLAYHEAD SCROLLING TIMELINE
            ClipTimeline(
                sourceUri = currentJob.sourceUri,
                totalDurationMs = totalDuration,
                sourceFps = currentJob.sourceFrameRate,
                segments = segments,
                selectedSegmentId = selectedSegment?.id,
                playheadMs = currentPositionMs,
                waveformState = waveformState,
                thumbnailRepository = viewModel.thumbnailRepository,
                onSelectSegment = { segId -> viewModel.selectClipSegment(segId) },
                onSeekTo = { targetMs -> viewModel.clipPlayer.seekTo(targetMs) },
                onScrubStart = {
                    isScrubbingTimeline = true
                    viewModel.clipPlayer.onScrubStart()
                },
                onScrubProgress = { targetMs ->
                    viewModel.clipPlayer.onScrubProgress(targetMs)
                },
                onScrubEnd = { exactMs ->
                    isScrubbingTimeline = false
                    viewModel.clipPlayer.onScrubEnd(exactMs)
                },
                onTrimStart = {
                    isScrubbingTimeline = true
                    viewModel.beginClipSegmentTrim()
                    viewModel.clipPlayer.onScrubStart()
                },
                onTrimStartEdge = { newStartMs ->
                    viewModel.trimSelectedClipSegment(newStartMs = newStartMs)
                },
                onTrimEndEdge = { newEndMs ->
                    viewModel.trimSelectedClipSegment(newEndMs = newEndMs)
                },
                onZoomChanged = { scale ->
                    timelineZoomScale = scale
                }
            )

            // 5. ONLY 3 BUTTONS BENEATH: Split | Play/Pause (cream circle) | Trim outside
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CutDarkPillButton(
                    icon = Icons.Default.ContentCut,
                    label = "Split",
                    enabled = canSplit,
                    onClick = { viewModel.splitClipAtPlayhead(currentPositionMs) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("clip_split_button")
                )

                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(TextPrimary)
                        .clickable { viewModel.clipPlayer.togglePlayPause() }
                        .testTag("clip_play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Ground,
                        modifier = Modifier.size(26.dp)
                    )
                }

                CutDarkPillButton(
                    icon = Icons.Default.Crop,
                    label = "Trim outside",
                    enabled = canTrimOutside,
                    onClick = { viewModel.trimOutsideSelectedSegment() },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("clip_trim_outside_button")
                )
            }
        } else {
            // 4B. PASTE LIST MODE
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Paste mm:ss-mm:ss lines to create multiple clips",
                    fontSize = 12.sp,
                    color = TextSecondary
                )

                OutlinedTextField(
                    value = pasteRangesText,
                    onValueChange = {
                        pasteRangesText = it
                        pasteErrors = emptyList()
                    },
                    placeholder = {
                        Text(
                            text = "0:15-0:45 Intro\n1:10-1:48 Key point",
                            fontSize = 13.sp,
                            color = TextSecondary.copy(alpha = 0.6f)
                        )
                    },
                    minLines = 3,
                    maxLines = 5,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = DividerColor,
                        focusedContainerColor = Ground,
                        unfocusedContainerColor = Ground
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cut_paste_input")
                )

                if (pasteErrors.isNotEmpty()) {
                    Text(
                        text = pasteErrors.joinToString("\n"),
                        fontSize = 12.sp,
                        color = ErrorRed,
                        modifier = Modifier.testTag("cut_paste_errors")
                    )
                }

                Button(
                    onClick = {
                        val res = viewModel.applyPastedClipRanges(pasteRangesText)
                        pasteErrors = res.errors
                        if (res.errors.isEmpty() && res.ranges.isNotEmpty()) {
                            cutModeTab = 0
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Raised,
                        contentColor = TextPrimary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                        .testTag("cut_apply_paste_button")
                ) {
                    Text(
                        text = "Apply clip ranges",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Accent
                    )
                }
            }
        }
    }

    editingStartEdge?.let { isStart ->
        val seg = selectedSegment
        if (seg != null) {
            val (minBound, maxBound) = ClipTimelineMath.segmentAllowedBounds(
                segments = segments,
                segmentId = seg.id,
                totalDurationMs = totalDuration
            )
            NumberPadDialog(
                title = if (isStart) "Set Start Time" else "Set End Time",
                initialMs = if (isStart) seg.startMs else seg.endMs,
                oppositeEdgeMs = if (isStart) seg.endMs else seg.startMs,
                isStartEdge = isStart,
                minStartMs = minBound,
                maxDurationMs = maxBound,
                onConfirm = { newMs ->
                    viewModel.setClipSegmentEdgeTime(isStartEdge = isStart, newTimeMs = newMs)
                    editingStartEdge = null
                },
                onDismiss = { editingStartEdge = null }
            )
        } else {
            editingStartEdge = null
        }
    }
}

@Composable
private fun EdgeTimePill(
    label: String,
    timeMs: Long,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = TextSecondary
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = TimeUtil.formatMs(timeMs),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = "Edit $label time",
                tint = Accent,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
private fun CutDarkPillButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint = if (enabled) TextPrimary else TextSecondary.copy(alpha = 0.4f)
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (enabled) Surface else Ground)
            .border(
                width = 1.dp,
                color = if (enabled) DividerColor else DividerColor.copy(alpha = 0.45f),
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) Accent else TextSecondary.copy(alpha = 0.4f),
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1
        )
    }
}
