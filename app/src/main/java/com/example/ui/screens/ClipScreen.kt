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
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.example.ui.components.VideoPlayerView
import com.example.ui.components.sourceToDisplayMs
import com.example.ui.components.totalKeptDurationMs
import com.example.ui.theme.Accent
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
    val domain by viewModel.clipTimelineDomain.collectAsState()
    val canUndo by viewModel.canUndoClipTimeline.collectAsState()

    val currentJob = job ?: return
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId }
        ?: currentJob.clips.firstOrNull()
        ?: return
    val totalDuration = maxOf(
        if (durationMs > 0L) durationMs else currentJob.sourceDurationMs,
        activeClip.endMs
    ).coerceAtLeast(ClipTimelineMath.MIN_SEGMENT_MS)
    val isFromFindClips = !currentJob.sourceFindClipsJobId.isNullOrBlank()
    val cleanAudioEnabled = currentJob.settings.audioSettings.cleanAudio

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

    var isScrubbingTimeline by remember { mutableStateOf(false) }
    var timelineZoomScale by remember { mutableFloatStateOf(1f) }
    var showCleanAudioSheet by remember { mutableStateOf(false) }

    val selectedSegment = segments.find { it.id == selectedSegmentId } ?: segments.firstOrNull()
    val canSplit = ClipTimelineMath.canSplitAt(segments, currentPositionMs)
    val canDelete = selectedSegment != null &&
        (segments.size >= 2 || (selectedSegment.endMs - selectedSegment.startMs) < totalDuration)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (isFromFindClips) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Surface)
                    .border(1.dp, Accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("clip_pre_cut_find_clips_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Accent)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = OnAccent,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "Pre-cut by Find Clips",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = OnAccent
                        )
                    }
                }
                Text(
                    text = "Already the right length? Just continue.",
                    fontSize = 12.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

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
                    .background(Accent)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .testTag("clip_length_badge")
            ) {
                Text(
                    text = if (canContinue) {
                        "Clip ${TimeUtil.formatMs(clipContinueLengthMs)}"
                    } else {
                        "Whole video"
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = OnAccent
                )
            }
        }

        // 2. LARGE CENTERED TIME READOUT + PLAY/PAUSE
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val displayPlayheadMs = remember(currentPositionMs, segments) {
                ClipTimelineMath.sourceToDisplayMs(currentPositionMs, segments)
            }
            val displayTotalDurationMs = remember(segments, totalDuration) {
                ClipTimelineMath.totalKeptDurationMs(segments, totalDuration)
            }
            val posLabel = if (isScrubbingTimeline || timelineZoomScale >= 4f) {
                TimeUtil.formatMsWithTenths(displayPlayheadMs)
            } else {
                TimeUtil.formatMs(displayPlayheadMs)
            }
            Text(
                text = "$posLabel / ${TimeUtil.formatMs(displayTotalDurationMs)}",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("clip_playback_time_text")
            )

            Box(
                modifier = Modifier
                    .size(48.dp)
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
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // 3. UNDO BUTTON + FIXED-CENTER-PLAYHEAD SCROLLING TIMELINE (visual trim & scrub)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = canUndo) { viewModel.undoClipTimelineEdit() }
                        .testTag("clip_undo_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (canUndo) Surface else Ground)
                            .border(
                                width = if (canUndo) 1.5.dp else 1.dp,
                                color = if (canUndo) Accent else DividerColor.copy(alpha = 0.4f),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Undo",
                            tint = if (canUndo) TextPrimary else TextSecondary.copy(alpha = 0.35f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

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
                },
                domainStartMs = domain?.first ?: 0L,
                domainEndMs = domain?.second ?: totalDuration
            )
        }

        // 4. TOOLS ROW: Split | Delete | Clean audio
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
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

            CutDarkPillButton(
                icon = Icons.Default.Delete,
                label = "Delete",
                enabled = canDelete,
                iconTint = ErrorRed,
                textColor = ErrorRed,
                onClick = { viewModel.deleteSelectedClipSegment() },
                modifier = Modifier
                    .weight(1f)
                    .testTag("clip_delete_button")
            )

            CutDarkPillButton(
                icon = Icons.Default.GraphicEq,
                label = if (cleanAudioEnabled) "Clean audio · On" else "Clean audio",
                enabled = true,
                highlighted = cleanAudioEnabled,
                onClick = { showCleanAudioSheet = true },
                modifier = Modifier
                    .weight(1.25f)
                    .testTag("clip_clean_audio_button")
            )
        }
    }

    if (showCleanAudioSheet) {
        val currentAudioSettings = currentJob.settings.audioSettings
        val currentMode = currentAudioSettings.cleanAudioMode.ifBlank { if (currentAudioSettings.cleanAudio) "Light" else "Off" }

        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showCleanAudioSheet = false },
            containerColor = Surface,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Clean Audio", fontWeight = FontWeight.Bold, color = TextPrimary)
                    androidx.compose.material3.TextButton(onClick = { showCleanAudioSheet = false }) {
                        Text("Done", fontWeight = FontWeight.Bold, color = Accent)
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Select noise reduction level:",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("Off", "Light", "Strong").forEach { mode ->
                            val isSelected = currentMode.equals(mode, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSelected) Raised else Ground)
                                    .then(
                                        if (isSelected) Modifier.border(1.dp, Accent, RoundedCornerShape(10.dp))
                                        else Modifier.border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                                    )
                                    .clickable { viewModel.setCleanAudioMode(mode) }
                                    .testTag("clean_audio_mode_$mode"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Accent else TextPrimary
                                )
                            }
                        }
                    }

                    // Before / After Waveform Comparison
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Ground)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Waveform Comparison", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Before: Hiss & Hum", fontSize = 11.sp, color = ErrorRed)
                            Text("After: Clean", fontSize = 11.sp, color = Accent)
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Surface),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (currentMode == "Off") "No noise reduction applied" else "Filtered: $currentMode noise suppression active",
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                    }

                    androidx.compose.material3.Button(
                        onClick = {
                            viewModel.clipPlayer.togglePlayPause()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("clean_audio_preview_button"),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Play 10 second preview", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    Text(
                        text = "Reduces steady background noise (hiss, hum, fans). It does not remove music or game sound. Applied when you export.",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }
            },
            confirmButton = {},
            modifier = Modifier.testTag("clean_audio_sheet")
        )
    }
}

@Composable
private fun CutDarkPillButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    iconTint: Color = Accent,
    textColor: Color = TextPrimary
) {
    val tint = when {
        highlighted -> Accent
        enabled -> textColor
        else -> TextSecondary.copy(alpha = 0.4f)
    }
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                when {
                    highlighted -> Raised
                    enabled -> Surface
                    else -> Ground
                }
            )
            .border(
                width = if (highlighted) 1.5.dp else 1.dp,
                color = when {
                    highlighted -> Accent
                    enabled -> DividerColor
                    else -> DividerColor.copy(alpha = 0.45f)
                },
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = when {
                highlighted -> Accent
                enabled -> iconTint
                else -> TextSecondary.copy(alpha = 0.4f)
            },
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
