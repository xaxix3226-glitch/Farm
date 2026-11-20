package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.layout.SharpnessMeter
import com.example.domain.layout.SharpnessTipAction
import com.example.domain.model.Background
import com.example.domain.model.Layout
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.VideoWindow
import com.example.domain.model.ZoomIntensity
import com.example.domain.model.ZoomMode
import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomOutputOption
import com.example.domain.model.ZoomStrength
import com.example.domain.model.ZoomType
import com.example.domain.zoom.AutoZoomPlanner
import com.example.domain.zoom.ZoomMath
import com.example.ui.MainViewModel
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.CaptionsStatusBanner
import com.example.ui.components.DesignSystemSlider
import com.example.ui.components.SharpnessBadge
import com.example.ui.components.TranscriptionSettingsSheet
import com.example.ui.components.VideoPlayerView
import com.example.ui.components.ZoomStrip
import com.example.ui.components.getZoomTypeColor
import com.example.ui.theme.Accent
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.TimeUtil
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZoomScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val job by viewModel.currentJob.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()
    val selectedClipId by viewModel.selectedZoomClipId.collectAsState()
    val selectedMomentId by viewModel.selectedZoomMomentId.collectAsState()
    val isPreviewZoomEnabled by viewModel.isPreviewZoomEnabled.collectAsState()
    val isLoopingZoomMoment by viewModel.isLoopingZoomMoment.collectAsState()
    val testZoomMoment by viewModel.testZoomMoment.collectAsState()
    val pendingTranscriptionRequest by viewModel.pendingTranscriptionRequest.collectAsState()
    val clipTranscriptionState by viewModel.clipTranscriptionState.collectAsState()
    val isWaitingForCaptionsReplan by viewModel.isWaitingForCaptionsReplan.collectAsState()
    val networkStatus by viewModel.networkStatus.collectAsState()
    val micDictationState by viewModel.micDictationState.collectAsState()
    val transcriptionSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val currentJob = job ?: return
    val settings = currentJob.settings
    val zoomSettings = settings.zoomSettings
    val captionSettings = settings.captionSettings
    val aspect = settings.aspect

    val activeClip = remember(selectedClipId, currentJob.clips, currentJob.activeClipId) {
        if (selectedClipId != null) {
            currentJob.clips.find { it.id == selectedClipId }
        } else {
            currentJob.clips.find { it.id == currentJob.activeClipId } ?: currentJob.clips.firstOrNull()
        }
    }

    val activeLayout = if (activeClip != null) {
        activeClip.layoutOverride ?: settings.layout
    } else {
        settings.layout
    }
    val isSplitLayout = activeLayout is Layout.Split

    val clipDurationMs = ((activeClip?.endMs ?: 1L) - (activeClip?.startMs ?: 0L)).coerceAtLeast(1L)
    val clipRelativeMs = if (activeClip != null) {
        (currentPositionMs - activeClip.startMs).coerceIn(0L, clipDurationMs)
    } else {
        0L
    }

    val hasTranscriptWords = remember(activeClip?.words) {
        activeClip?.words?.any { !it.outsideClip } == true
    }

    val activeMoments = activeClip?.zoomMoments ?: emptyList()
    val activeMoment = remember(activeMoments, selectedMomentId) {
        activeMoments.find { it.id == selectedMomentId } ?: activeMoments.firstOrNull()
    }
    val outDims = remember(settings.resolution, aspect) {
        SharpnessMeter.outputDimensions(settings.resolution, aspect)
    }
    val softCapScale = remember(activeLayout, currentJob.sourceWidth, currentJob.sourceHeight, outDims) {
        SharpnessMeter.softZoomCapScale(activeLayout, currentJob.sourceWidth, currentJob.sourceHeight, outDims.first, outDims.second)
    }
    val effectiveCap = maxOf(AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE, softCapScale)
    val sharpness = remember(activeLayout, activeMoments, currentJob.sourceWidth, currentJob.sourceHeight, outDims) {
        SharpnessMeter.assess(activeLayout, activeMoments, currentJob.sourceWidth, currentJob.sourceHeight, outDims.first, outDims.second)
    }

    val liveScale = remember(testZoomMoment, activeMoments, clipRelativeMs, isPreviewZoomEnabled, isSplitLayout, effectiveCap) {
        when {
            !isPreviewZoomEnabled || isSplitLayout -> 1.0f
            testZoomMoment != null -> ZoomMath.zoomStateAt(listOf(testZoomMoment!!), clipRelativeMs).scale
            else -> {
                val raw = ZoomMath.zoomStateAt(activeMoments, clipRelativeMs).scale
                if (raw > 1.0001f) raw.coerceAtMost(effectiveCap) else 1.0f
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CaptionsStatusBanner(
            state = clipTranscriptionState,
            onRetry = { viewModel.retryCaptions() },
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
        )
        // PREVIEW AREA: At least 40% height (Single GL resample pass applies zoom)
        AspectRatioPreviewContainer(
            aspect = aspect,
            modifier = Modifier
                .weight(0.95f)
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            frameModifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF000000))
                .border(1.dp, Raised, RoundedCornerShape(16.dp))
        ) {
            VideoPlayerView(
                exoPlayer = viewModel.clipPlayer.exoPlayer,
                isPlaying = isPlaying,
                onTogglePlayPause = { viewModel.clipPlayer.togglePlayPause() },
                modifier = Modifier.fillMaxSize()
            )

            // Live Zoom Scale Badge (e.g. "1.21x")
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Ground.copy(alpha = 0.85f))
                    .border(
                        width = 1.dp,
                        color = if (liveScale > 1.02f) Accent else DividerColor,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .semantics(mergeDescendants = true) {}
                    .testTag("zoom_live_scale_badge")
            ) {
                Text(
                    text = String.format(Locale.US, "%.2fx", liveScale),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (liveScale > 1.02f) Accent else TextPrimary
                )
            }

            // Top Preview Actions: Test Zoom + Zoom ON/OFF Compare Pill
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (testZoomMoment != null) AccentYellow else Ground.copy(alpha = 0.85f))
                        .border(1.dp, AccentYellow.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                        .clickable(enabled = !isSplitLayout && activeClip != null) {
                            viewModel.triggerTestZoom()
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                        .testTag("zoom_test_button")
                ) {
                    Text(
                        text = if (testZoomMoment != null) "Testing 1.5x" else "Test zoom",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (testZoomMoment != null) Color.Black else AccentYellow
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isPreviewZoomEnabled) Accent else Ground.copy(alpha = 0.85f))
                        .clickable { viewModel.togglePreviewZoom() }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("zoom_preview_toggle_button")
                ) {
                    Text(
                        text = if (isPreviewZoomEnabled) "Zoom ON" else "Zoom OFF",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isPreviewZoomEnabled) OnAccent else TextPrimary
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        SharpnessBadge(
            assessment = sharpness,
            onAction = { action ->
                val targetLayout = when (action) {
                    SharpnessTipAction.SwitchToFitBlur -> Layout.Fit(
                        window = VideoWindow(heightPct = 56f, positionY = 0.5f, cornerRadiusDp = 16f),
                        background = Background.Blur(0.6f)
                    )
                    SharpnessTipAction.SwitchToSplit -> Layout.Split()
                }
                if (activeClip != null) {
                    viewModel.resetClipLayoutToDefault(activeClip.id)
                }
                viewModel.updateSettings(settings.copy(layout = targetLayout))
            },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(4.dp))

        // Zoom Strip with soft cap guide
        ZoomStrip(
            moments = activeMoments,
            clipDurationMs = clipDurationMs,
            playheadMsProvider = {
                if (activeClip != null) (currentPositionMs - activeClip.startMs).coerceAtLeast(0L) else 0L
            },
            selectedMomentId = activeMoment?.id,
            softCapScale = effectiveCap,
            onMomentClick = { moment ->
                if (activeClip != null) {
                    viewModel.playZoomMoment(activeClip.id, moment)
                } else {
                    viewModel.selectZoomMoment(moment.id)
                }
            },
            onSeek = { seekRelMs ->
                if (activeClip != null) {
                    viewModel.clipPlayer.seekTo(activeClip.startMs + seekRelMs)
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(4.dp))

        // Quick playback bar: Add zoom + Loop this moment
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = { activeClip?.let { viewModel.addMomentAtPlayhead(it.id) } },
                enabled = activeClip != null && !isSplitLayout,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .height(34.dp)
                    .testTag("zoom_add_moment_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp), tint = Accent)
                Spacer(Modifier.width(4.dp))
                Text("Add zoom", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Accent)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Loop this moment",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (activeMoment != null) TextPrimary else TextSecondary
                )
                Switch(
                    checked = isLoopingZoomMoment,
                    onCheckedChange = { viewModel.toggleLoopSelectedZoomMoment(it) },
                    enabled = activeMoment != null,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = OnAccent,
                        checkedTrackColor = Accent,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = Surface
                    ),
                    modifier = Modifier.testTag("zoom_loop_moment_switch")
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        // ONE ROUNDED SURFACE PANEL BELOW PREVIEW
        Box(
            modifier = Modifier
                .weight(1.05f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Surface)
                .padding(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Per-Clip Chips
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        ZoomChipItem(
                            label = "All clips",
                            isSelected = selectedClipId == null,
                            onClick = { viewModel.selectZoomClip(null) }
                        )
                    }

                    items(currentJob.clips) { clip ->
                        ZoomChipItem(
                            label = clip.title,
                            isSelected = selectedClipId == clip.id,
                            onClick = { viewModel.selectZoomClip(clip.id) }
                        )
                    }
                }

                // Missing Transcript Prompt (no automatic fixed alternating fallback)
                if (activeClip != null && !hasTranscriptWords) {
                    val engineSummary = if (captionSettings.mode == TranscriptionMode.ONLINE_CLOUD) {
                        "Online (${networkStatus.label})"
                    } else {
                        "On-device Whisper"
                    }
                    val captionsStatusText = when (val ts = clipTranscriptionState) {
                        is MainViewModel.ClipTranscriptionState.Running ->
                            "Captions: transcribing ${(ts.progress * 100).toInt()}% (clip ${ts.clipIndex} of ${ts.totalClips})"
                        is MainViewModel.ClipTranscriptionState.Error ->
                            "Captions failed: ${ts.message}"
                        is MainViewModel.ClipTranscriptionState.Success ->
                            if (ts.isSpeechEmpty) "Captions: no speech detected in this clip" else "Captions ready: ${ts.wordCount} words"
                        MainViewModel.ClipTranscriptionState.Idle ->
                            "Captions: not generated yet · $engineSummary"
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Raised)
                            .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                            .testTag("zoom_needs_transcript_card"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Subtitles,
                                contentDescription = null,
                                tint = Accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Zoom needs a transcript",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                        Text(
                            text = captionsStatusText,
                            fontSize = 12.sp,
                            color = if (clipTranscriptionState is MainViewModel.ClipTranscriptionState.Error) ErrorRed else TextSecondary,
                            modifier = Modifier.testTag("zoom_captions_status_text")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    viewModel.requestTranscriptionChooser(
                                        MainViewModel.PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP,
                                        activeClip.id
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .testTag("zoom_generate_captions_button")
                            ) {
                                Text(
                                    text = "Generate captions",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            OutlinedButton(
                                onClick = { viewModel.generateEvenlySpacedZooms(selectedClipId) },
                                enabled = !isSplitLayout,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .testTag("zoom_evenly_spaced_button")
                            ) {
                                Text(
                                    text = "Evenly spaced zooms",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Off / Auto Mode + Re-Plan Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .height(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Raised)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ZoomModeButton(
                            label = "Off",
                            isSelected = zoomSettings.mode == ZoomMode.OFF,
                            onClick = { viewModel.setZoomMode(ZoomMode.OFF) }
                        )
                        ZoomModeButton(
                            label = "Auto",
                            isSelected = zoomSettings.mode == ZoomMode.AUTO,
                            onClick = { viewModel.setZoomMode(ZoomMode.AUTO) }
                        )
                    }

                    Button(
                        onClick = { viewModel.generateZoomPlan(selectedClipId) },
                        enabled = !isSplitLayout &&
                            zoomSettings.mode == ZoomMode.AUTO &&
                            (hasTranscriptWords || clipTranscriptionState is MainViewModel.ClipTranscriptionState.Running),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        modifier = Modifier
                            .height(38.dp)
                            .testTag("zoom_replan_button")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isWaitingForCaptionsReplan) "Waiting for captions..." else "Re-Plan",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Pace (Few / Normal / Lots)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Pace",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.width(86.dp)
                        )
                        ZoomIntensity.entries.forEach { intensity ->
                            val isSelected = zoomSettings.intensity == intensity
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) Raised else Ground)
                                    .then(if (isSelected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                                    .clickable {
                                        viewModel.setZoomIntensity(intensity)
                                        if (hasTranscriptWords) {
                                            viewModel.generateZoomPlan(selectedClipId)
                                        } else if (activeMoments.any { it.auto }) {
                                            viewModel.generateEvenlySpacedZooms(selectedClipId)
                                        }
                                    }
                                    .testTag("zoom_pace_${intensity.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = intensity.label,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Accent else TextPrimary
                                )
                            }
                        }
                    }
                    Text(
                        text = "How often zooms happen",
                        fontSize = 11.sp,
                        color = TextSecondary,
                        modifier = Modifier.testTag("zoom_pace_explanation")
                    )
                }

                // Strength (Subtle / Medium / Strong)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Strength",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.width(86.dp)
                        )
                        ZoomStrength.entries.forEach { strength ->
                            val isSelected = zoomSettings.strength == strength
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) Raised else Ground)
                                    .then(if (isSelected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                                    .clickable { viewModel.setZoomStrength(strength) }
                                    .testTag("zoom_strength_${strength.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = strength.label,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Accent else TextPrimary
                                )
                            }
                        }
                    }
                    Text(
                        text = "How close the zoom gets",
                        fontSize = 11.sp,
                        color = TextSecondary,
                        modifier = Modifier.testTag("zoom_strength_explanation")
                    )
                }

                // Output versions (renamed from Export: Zoomed / Plain / Both)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Output versions",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.width(86.dp)
                        )
                        ZoomOutputOption.entries.forEach { opt ->
                            val isSelected = zoomSettings.output == opt
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) Raised else Ground)
                                    .then(if (isSelected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                                    .clickable { viewModel.setZoomOutput(opt) }
                                    .testTag("zoom_output_${opt.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = opt.label,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Accent else TextPrimary
                                )
                            }
                        }
                    }
                    Text(
                        text = "Zoomed, Plain, or both files",
                        fontSize = 11.sp,
                        color = TextSecondary,
                        modifier = Modifier.testTag("zoom_output_explanation")
                    )
                }

                // Text Cards Opt-In (default Off)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Text cards", fontSize = 13.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Full-screen text moments, off by default",
                            fontSize = 11.sp,
                            color = TextSecondary,
                            modifier = Modifier.testTag("zoom_text_cards_explanation")
                        )
                    }
                    Switch(
                        checked = zoomSettings.textCardsEnabled,
                        onCheckedChange = { viewModel.setTextCardsEnabled(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccent,
                            checkedTrackColor = Accent,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = Ground
                        )
                    )
                }

                if (zoomSettings.textCardsEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Card Pace", fontSize = 13.sp, color = TextSecondary, fontWeight = FontWeight.Medium, modifier = Modifier.width(68.dp))
                        listOf("Few", "Normal", "Lots").forEach { paceVal ->
                            val isSel = zoomSettings.textCardsPace.equals(paceVal, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSel) Raised else Ground)
                                    .then(if (isSel) Modifier.border(1.5.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                                    .clickable { viewModel.setTextCardsPace(paceVal) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = paceVal,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSel) Accent else TextPrimary
                                )
                            }
                        }
                    }
                }

                // Moment Cards (tap card -> seeks 0.5s before & plays through)
                if (activeClip != null && activeMoments.isNotEmpty() && !isSplitLayout) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("zoom_moments_section"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Zoom moments (${activeMoments.size})",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = "Tap a card to preview it",
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }

                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(activeMoments, key = { it.id }) { moment ->
                                ZoomMomentCard(
                                    moment = moment,
                                    isSelected = moment.id == activeMoment?.id,
                                    onClick = { viewModel.playZoomMoment(activeClip.id, moment) },
                                    onToggleEnabled = { viewModel.toggleMomentEnabled(activeClip.id, moment.id) },
                                    onDelete = { viewModel.deleteMoment(activeClip.id, moment.id) }
                                )
                            }
                        }
                    }
                }

                // Selected Moment Editor: Replace Type chips + Moment Strength & Duration sliders
                if (activeMoment != null && activeClip != null && !isSplitLayout) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Raised)
                            .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Replace type",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .testTag("zoom_replace_type_row"),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ZoomType.entries.forEach { type ->
                                val isTypeSelected = activeMoment.type == type
                                val typeColor = getZoomTypeColor(type)
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isTypeSelected) Accent else Ground)
                                        .border(
                                            width = 1.dp,
                                            color = if (isTypeSelected) Accent else typeColor.copy(alpha = 0.45f),
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .clickable {
                                            viewModel.replaceMomentType(activeClip.id, activeMoment.id, type)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                        .testTag("zoom_replace_type_${type.name.lowercase()}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = zoomTypeIcon(type),
                                        contentDescription = null,
                                        tint = if (isTypeSelected) OnAccent else typeColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = type.label,
                                        fontSize = 12.sp,
                                        fontWeight = if (isTypeSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isTypeSelected) OnAccent else TextPrimary
                                    )
                                }
                            }
                        }

                        val isZoomOut = activeMoment.type == ZoomType.ZOOM_OUT || activeMoment.type == ZoomType.PULL_BACK
                        val activeScale = if (isZoomOut) activeMoment.fromScale else activeMoment.toScale
                        val sliderMax = maxOf(AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE + 0.01f, effectiveCap)
                        val clampedScale = activeScale.coerceIn(AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE, sliderMax)

                        DesignSystemSlider(
                            label = "Moment Strength (${activeMoment.type.label})",
                            value = clampedScale,
                            onValueChange = { scale ->
                                viewModel.updateMomentScale(activeClip.id, activeMoment.id, scale)
                            },
                            valueRange = AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE..sliderMax,
                            valueText = "${String.format(Locale.US, "%.2fx", clampedScale)} · cap ${String.format(Locale.US, "%.1fx", effectiveCap)}"
                        )

                        DesignSystemSlider(
                            label = "Duration",
                            value = activeMoment.durationMs.toFloat().coerceIn(200f, 6000f),
                            onValueChange = { dur ->
                                viewModel.updateMomentDuration(activeClip.id, activeMoment.id, dur.toLong())
                            },
                            valueRange = 200f..6000f,
                            valueText = String.format(Locale.US, "%.1fs", activeMoment.durationMs / 1000f)
                        )

                        if (softCapScale < AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE || activeScale >= effectiveCap - 0.01f) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Ground)
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                    .testTag("zoom_cap_info"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (softCapScale < AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE) {
                                        Icons.Default.WarningAmber
                                    } else {
                                        Icons.Default.AutoAwesome
                                    },
                                    contentDescription = null,
                                    tint = if (softCapScale < AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE) AccentYellow else Accent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (softCapScale < AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE) {
                                        "Sharpness warning: minimum ${String.format(Locale.US, "%.2fx", AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE)} zoom stretches pixels in Fill. Switch to Fit or Split for sharper zoom."
                                    } else {
                                        "Capped at ${String.format(Locale.US, "%.1fx", effectiveCap)} to preserve sharpness"
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))
    }

    val isChooserOpen = pendingTranscriptionRequest?.action == MainViewModel.PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP
    if (isChooserOpen) {
        TranscriptionSettingsSheet(
            modelManager = viewModel.whisperModelManager,
            customWords = currentJob.settings.customWords,
            onCustomWordsChange = { viewModel.setCustomWords(it) },
            onDownloadModel = { viewModel.downloadWhisperModel(it) },
            onDeleteModel = { viewModel.deleteWhisperModel(it) },
            onSelectModel = { viewModel.selectWhisperModel(it) },
            onDismiss = { viewModel.dismissPendingTranscription() },
            sheetState = transcriptionSheetState,
            promptNotice = "Choose Online (mobile data or Wi-Fi) or On-device Whisper before transcribing.",
            onContinuePendingAction = { viewModel.confirmPendingTranscription() },
            transcriptionMode = captionSettings.mode,
            onSelectTranscriptionMode = { viewModel.setTranscriptionMode(it) },
            allowMobileData = captionSettings.allowMobileData,
            onToggleAllowMobileData = { viewModel.setAllowMobileData(it) },
            networkStatus = networkStatus,
            micDictationState = micDictationState,
            onStartMicDictation = { viewModel.startMicDictation(appendToCustomWords = true) },
            onStopMicDictation = { viewModel.stopMicDictation() },
            onDismissMicStatus = { viewModel.dismissMicDictationStatus() }
        )
    }
}

@Composable
private fun ZoomMomentCard(
    moment: ZoomMoment,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggleEnabled: () -> Unit,
    onDelete: () -> Unit
) {
    val typeColor = getZoomTypeColor(moment.type)
    Column(
        modifier = Modifier
            .width(156.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) Raised else Ground)
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) Accent else DividerColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(8.dp)
            .testTag("zoom_moment_card_${moment.id}"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = zoomTypeIcon(moment.type),
                    contentDescription = moment.type.label,
                    tint = typeColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = moment.type.label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isSelected) Accent else TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(22.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete ${moment.type.label}",
                    tint = ErrorRed,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        // Start to end scale label (e.g. "1.0x to 1.25x")
        Text(
            text = "${formatScaleShort(moment.fromScale)} to ${formatScaleShort(moment.toScale)}",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )

        // Mini scale curve matching moment trajectory
        ZoomMiniCurve(
            moment = moment,
            curveColor = typeColor,
            modifier = Modifier
                .fillMaxWidth()
                .height(20.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = TimeUtil.formatMs(moment.startMs),
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (moment.enabled) Accent.copy(alpha = 0.2f) else Surface)
                    .clickable(onClick = onToggleEnabled)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (moment.enabled) "ON" else "OFF",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (moment.enabled) Accent else TextSecondary
                )
            }
        }
    }
}

@Composable
private fun ZoomMiniCurve(
    moment: ZoomMoment,
    curveColor: Color,
    modifier: Modifier = Modifier
) {
    val normalizedMoment = remember(moment) {
        moment.copy(startMs = 0L, enabled = true)
    }
    val totalDur = (normalizedMoment.endMs).coerceAtLeast(200L)

    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Surface)
    ) {
        val w = size.width
        val h = size.height
        val padY = 4f
        val usableH = (h - padY * 2f).coerceAtLeast(2f)
        val peakScale = maxOf(normalizedMoment.fromScale, normalizedMoment.toScale, 1.15f)
        val scaleSpan = (peakScale - 1.0f).coerceAtLeast(0.12f)

        // 1.0x baseline
        drawLine(
            color = DividerColor,
            start = Offset(0f, h - padY),
            end = Offset(w, h - padY),
            strokeWidth = 1f
        )

        val path = Path()
        val samples = 24
        for (i in 0..samples) {
            val f = i.toFloat() / samples.toFloat()
            val tMs = (f * totalDur).toLong()
            val s = ZoomMath.zoomStateAt(listOf(normalizedMoment), tMs).scale
            val norm = ((s - 1.0f) / scaleSpan).coerceIn(0f, 1f)
            val x = f * w
            val y = (h - padY) - norm * usableH
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }

        drawPath(
            path = path,
            color = curveColor,
            style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

private fun zoomTypeIcon(type: ZoomType): ImageVector {
    return when (type) {
        ZoomType.ZOOM_IN -> Icons.Default.ZoomIn
        ZoomType.PUNCH -> Icons.Default.Bolt
        ZoomType.SLOW_PUSH -> Icons.AutoMirrored.Filled.TrendingUp
        ZoomType.ZOOM_OUT -> Icons.Default.ZoomOut
        ZoomType.PULL_BACK -> Icons.AutoMirrored.Filled.Undo
    }
}

private fun formatScaleShort(scale: Float): String {
    return if (kotlin.math.abs(scale - 1.0f) < 0.005f) {
        "1.0x"
    } else {
        val roundedTwo = kotlin.math.round(scale * 100f) / 100f
        if (kotlin.math.abs(roundedTwo * 10f - kotlin.math.round(roundedTwo * 10f)) < 0.01f) {
            String.format(Locale.US, "%.1fx", roundedTwo)
        } else {
            String.format(Locale.US, "%.2fx", roundedTwo)
        }
    }
}

@Composable
private fun ZoomChipItem(label: String, isSelected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) Raised else Ground)
            .then(if (isSelected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(10.dp)) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) Accent else TextPrimary
        )
    }
}

@Composable
private fun ZoomModeButton(label: String, isSelected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) Surface else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) Accent else TextSecondary
        )
    }
}
