package com.example.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.Layout
import com.example.export.TrimExportState
import com.example.ui.MainViewModel
import com.example.ui.components.ClipAudioScrubToggleRow
import com.example.ui.components.ClipAudioWaveformOverlay
import com.example.ui.components.ClipPlayAroundCutRow
import com.example.ui.components.ClipRangeSlider
import com.example.ui.components.ClipScrubMagnifier
import com.example.ui.components.CutPreviewLoopMode
import com.example.ui.components.NumberPadDialog
import com.example.ui.components.RangeBar
import com.example.ui.components.RenameJobDialog
import com.example.ui.components.VideoPlayerView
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
import kotlinx.coroutines.delay

@Composable
fun ClipScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val job by viewModel.currentJob.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()
    val durationMs by viewModel.clipPlayer.durationMs.collectAsState()
    val isHoldPlaying by viewModel.clipPlayer.isHoldToPlayActive.collectAsState()
    val cutPreviewLoopMode by viewModel.clipPlayer.cutPreviewLoopMode.collectAsState()
    val audioScrubEnabled by viewModel.clipPlayer.audioScrubEnabled.collectAsState()
    val trimExportState by viewModel.trimExportState.collectAsState()
    val waveformState by viewModel.waveformState.collectAsState()

    val currentJob = job ?: return
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId } ?: currentJob.clips.firstOrNull() ?: return
    val totalDuration = if (durationMs > 0) durationMs else currentJob.sourceDurationMs

    LaunchedEffect(currentJob.sourceUri, totalDuration) {
        viewModel.ensureClipWaveformLoaded(currentJob.sourceUri, totalDuration)
    }

    var editingStartEdge by remember { mutableStateOf<Boolean?>(null) }
    var selectedNudgeEdgeIsStart by remember { mutableStateOf(true) }
    var showFineTimeline by remember { mutableStateOf(false) }
    var renamingClipId by remember { mutableStateOf<String?>(null) }

    // Precision scrub + Magnifier state
    var isDraggingMainRange by remember { mutableStateOf(false) }
    var isDraggingMagnifier by remember { mutableStateOf(false) }
    var showMagnifier by remember { mutableStateOf(false) }
    var magnifierFocusIsStart by remember { mutableStateOf(true) }

    // Keep magnifier lingering briefly (4s) after drag release so single-finger users can grab and refine inside it
    LaunchedEffect(isDraggingMainRange, isDraggingMagnifier, showMagnifier) {
        if (showMagnifier && !isDraggingMainRange && !isDraggingMagnifier) {
            delay(4_000L)
            showMagnifier = false
        }
    }

    val firstFrameBitmap by produceState<Bitmap?>(initialValue = null, key1 = activeClip.startMs) {
        value = viewModel.thumbnailRepository.getFrameAt(currentJob.sourceUri, activeClip.startMs, 160, 90)
    }
    val lastFrameBitmap by produceState<Bitmap?>(initialValue = null, key1 = activeClip.endMs) {
        value = viewModel.thumbnailRepository.getFrameAt(currentJob.sourceUri, activeClip.endMs, 160, 90)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // PREVIEW AREA: At least 45% height
        Box(
            modifier = Modifier
                .weight(0.45f)
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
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

                // Current playhead badge (top left) + Playing indicator during hold-to-play / cut loop
                Row(
                    modifier = Modifier
                        .padding(8.dp)
                        .align(Alignment.TopStart),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Ground.copy(alpha = 0.85f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        val posText = if (isDraggingMainRange || isDraggingMagnifier || isHoldPlaying) {
                            TimeUtil.formatMsWithTenths(currentPositionMs)
                        } else {
                            TimeUtil.formatMs(currentPositionMs)
                        }
                        Text(
                            text = "$posText / ${TimeUtil.formatMs(totalDuration)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Accent
                        )
                    }

                    if (isHoldPlaying || cutPreviewLoopMode != CutPreviewLoopMode.NONE) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Accent)
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                .testTag("clip_preview_playing_pill"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(OnAccent)
                            )
                            Text(
                                text = "Playing",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = OnAccent
                            )
                        }
                    }
                }

                // Clip length badge (top right)
                val clipLength = (activeClip.endMs - activeClip.startMs).coerceAtLeast(0L)
                Box(
                    modifier = Modifier
                        .padding(8.dp)
                        .align(Alignment.TopEnd)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Accent)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "Clip: ${TimeUtil.formatMs(clipLength)}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = OnAccent
                    )
                }

                // Probed source metadata badge (bottom left)
                val fpsInt = kotlin.math.round(currentJob.sourceFrameRate).toInt().coerceAtLeast(1)
                val fpsLabel = if (kotlin.math.abs(currentJob.sourceFrameRate - fpsInt) < 0.1f) {
                    "$fpsInt fps"
                } else {
                    String.format(java.util.Locale.US, "%.1f fps", currentJob.sourceFrameRate)
                }
                Box(
                    modifier = Modifier
                        .padding(8.dp)
                        .align(Alignment.BottomStart)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Ground.copy(alpha = 0.85f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag("clip_source_metadata_badge")
                ) {
                    Text(
                        text = "${currentJob.sourceWidth}×${currentJob.sourceHeight}, $fpsLabel",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // ONE ROUNDED SURFACE PANEL BELOW PREVIEW
        Box(
            modifier = Modifier
                .weight(0.55f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Surface)
                .padding(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Precision RangeSlider with Live Scrub (CLOSEST_SYNC + EXACT on release),
                // finger-following time bubble, window drag, and 300ms Hold-to-Play
                ClipRangeSlider(
                    durationMs = totalDuration,
                    clipStartMs = activeClip.startMs,
                    clipEndMs = activeClip.endMs,
                    currentPositionMs = currentPositionMs,
                    onRangeChange = { start, end ->
                        viewModel.updateActiveClipBounds(start, end)
                    },
                    onScrubStart = { viewModel.clipPlayer.onScrubStart() },
                    onScrubProgress = { targetMs -> viewModel.clipPlayer.onScrubProgress(targetMs) },
                    onScrubProgressWithDelta = { targetMs, deltaMediaMs, deltaWallMs ->
                        viewModel.clipPlayer.onScrubProgress(targetMs, deltaMediaMs, deltaWallMs)
                    },
                    onScrubEnd = { exactMs -> viewModel.clipPlayer.onScrubEnd(exactMs) },
                    onHoldPlayStart = { fromMs -> viewModel.clipPlayer.startHoldToPlay(fromMs) },
                    onHoldPlayStop = { viewModel.clipPlayer.stopHoldToPlay() },
                    isHoldPlaying = isHoldPlaying,
                    onDragStateChanged = { dragging, isStartFocus, _ ->
                        isDraggingMainRange = dragging
                        magnifierFocusIsStart = isStartFocus
                        selectedNudgeEdgeIsStart = isStartFocus
                        if (dragging) {
                            showMagnifier = true
                        }
                    },
                    onStartTimestampClick = {
                        selectedNudgeEdgeIsStart = true
                        editingStartEdge = true
                    },
                    onEndTimestampClick = {
                        selectedNudgeEdgeIsStart = false
                        editingStartEdge = false
                    },
                    showFineTimelineToggle = true,
                    fineTimelineExpanded = showFineTimeline,
                    onToggleFineTimeline = { showFineTimeline = !showFineTimeline }
                )

                // Compact audio waveform overlay directly below the timeline for spotting quiet vs loud segments
                ClipAudioWaveformOverlay(
                    waveformState = waveformState,
                    durationMs = totalDuration,
                    clipStartMs = activeClip.startMs,
                    clipEndMs = activeClip.endMs,
                    currentPositionMs = currentPositionMs,
                    onSeekTo = { targetMs -> viewModel.clipPlayer.seekTo(targetMs) }
                )

                // Zoomed 10-second Magnifier Strip with frame ticks (visible while dragging & briefly after)
                AnimatedVisibility(visible = showMagnifier || isDraggingMainRange || isDraggingMagnifier) {
                    ClipScrubMagnifier(
                        durationMs = totalDuration,
                        clipStartMs = activeClip.startMs,
                        clipEndMs = activeClip.endMs,
                        activeEdgeIsStart = magnifierFocusIsStart,
                        sourceFps = currentJob.sourceFrameRate,
                        isActivelyDraggingMain = isDraggingMainRange,
                        onSelectEdge = { isStart ->
                            magnifierFocusIsStart = isStart
                            selectedNudgeEdgeIsStart = isStart
                            val targetMs = if (isStart) activeClip.startMs else activeClip.endMs
                            viewModel.clipPlayer.seekTo(targetMs)
                        },
                        onRangeChange = { start, end ->
                            viewModel.updateActiveClipBounds(start, end)
                        },
                        onScrubStart = { viewModel.clipPlayer.onScrubStart() },
                        onScrubProgress = { targetMs, deltaMediaMs, deltaWallMs ->
                            viewModel.clipPlayer.onScrubProgress(targetMs, deltaMediaMs, deltaWallMs)
                        },
                        onScrubEnd = { exactMs -> viewModel.clipPlayer.onScrubEnd(exactMs) },
                        onDragInsideChanged = { draggingInside ->
                            isDraggingMagnifier = draggingInside
                            if (draggingInside) showMagnifier = true
                        },
                        onDismiss = { showMagnifier = false }
                    )
                }

                // Optional expandable pinch-to-zoom waveform timeline
                AnimatedVisibility(visible = showFineTimeline) {
                    RangeBar(
                        durationMs = totalDuration,
                        clipStartMs = activeClip.startMs,
                        clipEndMs = activeClip.endMs,
                        currentPositionMs = currentPositionMs,
                        onClipBoundsChange = { start, end ->
                            viewModel.updateActiveClipBounds(start, end)
                        },
                        onScrubStart = { viewModel.clipPlayer.onScrubStart() },
                        onScrubProgress = { targetMs -> viewModel.clipPlayer.onScrubProgress(targetMs) },
                        onScrubEnd = { exactMs -> viewModel.clipPlayer.onScrubEnd(exactMs) }
                    )
                }

                // "Play around cut" buttons: Play start (-2s..+3s) & Play end (-3s..+2s), looping until stopped
                ClipPlayAroundCutRow(
                    loopMode = cutPreviewLoopMode,
                    onTogglePlayStart = {
                        viewModel.clipPlayer.togglePlayAroundStart(activeClip.startMs, totalDuration)
                    },
                    onTogglePlayEnd = {
                        viewModel.clipPlayer.togglePlayAroundEnd(activeClip.endMs, totalDuration)
                    }
                )

                // Audio Scrub toggle switch (default ON)
                ClipAudioScrubToggleRow(
                    enabled = audioScrubEnabled,
                    onToggle = { enabled -> viewModel.clipPlayer.setAudioScrubEnabled(enabled) }
                )

                // Jump buttons row: -30s, -5s, +5s, +30s
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    JumpItem(label = "-30s", modifier = Modifier.weight(1f)) { viewModel.clipPlayer.jumpBy(-30_000L) }
                    JumpItem(label = "-5s", modifier = Modifier.weight(1f)) { viewModel.clipPlayer.jumpBy(-5_000L) }
                    JumpItem(label = "+5s", modifier = Modifier.weight(1f)) { viewModel.clipPlayer.jumpBy(5_000L) }
                    JumpItem(label = "+30s", modifier = Modifier.weight(1f)) { viewModel.clipPlayer.jumpBy(30_000L) }
                }

                // In and Out edge cards with Start/End frame thumbnails + NumberPad entry + Check edges
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EdgeCard(
                        title = "In (Start)",
                        timeMs = activeClip.startMs,
                        thumbnail = firstFrameBitmap,
                        isSelected = selectedNudgeEdgeIsStart,
                        onSelect = {
                            selectedNudgeEdgeIsStart = true
                            magnifierFocusIsStart = true
                            viewModel.clipPlayer.seekTo(activeClip.startMs)
                        },
                        onEdit = { editingStartEdge = true },
                        onSet = { viewModel.setInToPlayhead() },
                        modifier = Modifier.weight(1f)
                    )

                    EdgeCard(
                        title = "Out (End)",
                        timeMs = activeClip.endMs,
                        thumbnail = lastFrameBitmap,
                        isSelected = !selectedNudgeEdgeIsStart,
                        onSelect = {
                            selectedNudgeEdgeIsStart = false
                            magnifierFocusIsStart = false
                            viewModel.clipPlayer.seekTo(activeClip.endMs)
                        },
                        onEdit = { editingStartEdge = false },
                        onSet = { viewModel.setOutToPlayhead() },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Nudge buttons + Check edges quick button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val doNudge = { deltaMs: Long ->
                        if (selectedNudgeEdgeIsStart) {
                            viewModel.nudgeStart(deltaMs)
                        } else {
                            viewModel.nudgeEnd(deltaMs)
                        }
                    }
                    NudgeItem("-1s", modifier = Modifier.weight(1f)) { doNudge(-1000L) }
                    NudgeItem("-0.1s", modifier = Modifier.weight(1f)) { doNudge(-100L) }
                    NudgeItem("-1f", modifier = Modifier.weight(1f)) { doNudge(-33L) }
                    NudgeItem("+1f", modifier = Modifier.weight(1f)) { doNudge(33L) }
                    NudgeItem("+0.1s", modifier = Modifier.weight(1f)) { doNudge(100L) }
                    NudgeItem("+1s", modifier = Modifier.weight(1f)) { doNudge(1000L) }
                }

                OutlinedButton(
                    onClick = { viewModel.checkEdges() },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("clip_check_edges_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.CompareArrows,
                        contentDescription = "Check edges",
                        tint = Accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Check edges (preview In then Out)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary
                    )
                }

                // Clip chips & "+ New Clip"
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(currentJob.clips, key = { it.id }) { clip ->
                        val isSelected = clip.id == activeClip.id
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) Raised else Ground)
                                .then(if (isSelected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(12.dp)) else Modifier)
                                .clickable { viewModel.setActiveClip(clip.id) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = clip.title,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) Accent else TextPrimary
                            )
                        }
                    }

                    item {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Raised)
                                .clickable { viewModel.addNewClipAtPlayhead() }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("clip_add_new_button")
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("New Clip", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Accent)
                            }
                        }
                    }
                }

                // Per-clip actions: rename, delete, and per-clip layout override
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Ground)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Layout:",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary
                    )
                    val currentOverrideKey = when (activeClip.layoutOverride) {
                        null -> null
                        is Layout.Fit -> "FIT"
                        is Layout.Fill -> "FILL"
                        is Layout.Split -> "SPLIT"
                    }
                    listOf(
                        null to "Default",
                        "FIT" to "Fit",
                        "FILL" to "Fill",
                        "SPLIT" to "Split"
                    ).forEach { (key, label) ->
                        val isSel = currentOverrideKey == key
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSel) Raised else Surface)
                                .then(if (isSel) Modifier.border(1.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                                .clickable { viewModel.setClipLayoutOverrideMode(activeClip.id, key) }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("clip_layout_override_${key ?: "DEFAULT"}")
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSel) Accent else TextSecondary
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = { renamingClipId = activeClip.id },
                        modifier = Modifier.size(34.dp).testTag("clip_rename_button")
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Rename clip", tint = TextPrimary, modifier = Modifier.size(16.dp))
                    }
                    IconButton(
                        onClick = { viewModel.deleteClip(activeClip.id) },
                        enabled = currentJob.clips.size > 1,
                        modifier = Modifier.size(34.dp).testTag("clip_delete_button")
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete clip",
                            tint = if (currentJob.clips.size > 1) ErrorRed else TextSecondary.copy(alpha = 0.35f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // Direct Media3 Transformer trim export for RangeSlider bounds
                ClipTrimExportControls(
                    startMs = activeClip.startMs,
                    endMs = activeClip.endMs,
                    trimExportState = trimExportState,
                    onExportClick = { viewModel.exportActiveClipTrim() },
                    onCancelClick = { viewModel.cancelTrimExport() },
                    onDismissClick = { viewModel.dismissTrimExportStatus() }
                )
            }
        }

        Spacer(Modifier.height(6.dp))
    }

    editingStartEdge?.let { isStart ->
        NumberPadDialog(
            title = if (isStart) "Set Start (In Point)" else "Set End (Out Point)",
            initialMs = if (isStart) activeClip.startMs else activeClip.endMs,
            oppositeEdgeMs = if (isStart) activeClip.endMs else activeClip.startMs,
            isStartEdge = isStart,
            maxDurationMs = totalDuration,
            onConfirm = { newMs ->
                if (isStart) {
                    viewModel.updateActiveClipBounds(newMs, activeClip.endMs)
                    viewModel.clipPlayer.seekTo(newMs)
                } else {
                    viewModel.updateActiveClipBounds(activeClip.startMs, newMs)
                    viewModel.clipPlayer.seekTo(newMs)
                }
                editingStartEdge = null
            },
            onDismiss = { editingStartEdge = null }
        )
    }

    renamingClipId?.let { targetId ->
        val clipToRename = currentJob.clips.find { it.id == targetId }
        if (clipToRename != null) {
            RenameJobDialog(
                initialName = clipToRename.title,
                title = "Rename Clip",
                onConfirm = { newTitle ->
                    viewModel.renameClip(targetId, newTitle)
                    renamingClipId = null
                },
                onDismiss = { renamingClipId = null }
            )
        }
    }
}

@Composable
private fun JumpItem(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Raised)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
    }
}

@Composable
private fun NudgeItem(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .height(30.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Raised)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, fontSize = 12.sp, color = TextPrimary)
    }
}

@Composable
private fun EdgeCard(
    title: String,
    timeMs: Long,
    thumbnail: Bitmap?,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onSet: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Ground)
            .then(if (isSelected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(12.dp)) else Modifier)
            .clickable(onClick = onSelect)
            .padding(10.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = title, fontSize = 12.sp, color = if (isSelected) Accent else TextSecondary)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Raised)
                        .clickable(onClick = onSet)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("Set", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Accent)
                }
            }

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onEdit),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (thumbnail != null) {
                    Image(
                        bitmap = thumbnail.asImageBitmap(),
                        contentDescription = "$title frame thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(36.dp)
                            .height(22.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }
                Text(
                    text = TimeUtil.formatMs(timeMs),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Icon(Icons.Default.Edit, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(14.dp))
            }
        }
    }
}

@Composable
fun ClipTrimExportControls(
    startMs: Long,
    endMs: Long,
    trimExportState: TrimExportState,
    onExportClick: () -> Unit,
    onCancelClick: () -> Unit,
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isExporting = trimExportState is TrimExportState.Exporting
    var lastToastPhase by remember { mutableStateOf("IDLE") }

    LaunchedEffect(trimExportState) {
        when (trimExportState) {
            is TrimExportState.Idle -> {
                lastToastPhase = "IDLE"
            }
            is TrimExportState.Exporting -> {
                if (lastToastPhase != "EXPORTING") {
                    lastToastPhase = "EXPORTING"
                    Toast.makeText(
                        context,
                        "Exporting trimmed clip...",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            is TrimExportState.Success -> {
                if (lastToastPhase != "SUCCESS:${trimExportState.fileName}") {
                    lastToastPhase = "SUCCESS:${trimExportState.fileName}"
                    Toast.makeText(
                        context,
                        "Export complete: ${trimExportState.fileName} saved to Movies/Clip Farm",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            is TrimExportState.Error -> {
                if (lastToastPhase != "ERROR:${trimExportState.message}") {
                    lastToastPhase = "ERROR:${trimExportState.message}"
                    Toast.makeText(
                        context,
                        "Export failed: ${trimExportState.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onExportClick,
            enabled = !isExporting,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Accent,
                contentColor = OnAccent,
                disabledContainerColor = Raised,
                disabledContentColor = TextSecondary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .semantics(mergeDescendants = true) {}
                .testTag("clip_export_trimmed_button")
        ) {
            if (isExporting) {
                CircularProgressIndicator(
                    progress = { (trimExportState as TrimExportState.Exporting).progressPercent.coerceIn(0, 100) / 100f },
                    color = Accent,
                    trackColor = Ground,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Movie,
                    contentDescription = "Export trimmed segment",
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (isExporting) {
                    "Exporting Trim (${TimeUtil.formatMs(startMs)} – ${TimeUtil.formatMs(endMs)})..."
                } else {
                    "Export Trim (${TimeUtil.formatMs(startMs)} – ${TimeUtil.formatMs(endMs)})"
                },
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        when (trimExportState) {
            is TrimExportState.Idle -> Unit
            is TrimExportState.Exporting -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Ground)
                        .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("trim_export_progress_banner"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.size(44.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            progress = { trimExportState.progressPercent.coerceIn(0, 100) / 100f },
                            color = Accent,
                            trackColor = Raised,
                            strokeWidth = 3.5.dp,
                            modifier = Modifier
                                .size(42.dp)
                                .testTag("trim_export_circular_progress")
                        )
                        Text(
                            text = "${trimExportState.progressPercent.coerceIn(0, 100)}%",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Exporting trimmed clip (${trimExportState.progressPercent}%)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            modifier = Modifier.testTag("trim_export_progress_text")
                        )
                        Text(
                            text = "Processing segment via Media3 Transformer",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            Toast.makeText(context, "Export cancelled", Toast.LENGTH_SHORT).show()
                            onCancelClick()
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("cancel_trim_export_button")
                    ) {
                        Text("Cancel", fontSize = 12.sp, color = TextPrimary)
                    }
                }
            }
            is TrimExportState.Success -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Accent.copy(alpha = 0.14f))
                        .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("trim_export_success_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Trim export complete",
                        tint = Accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .semantics(mergeDescendants = true) {}
                            .testTag("trim_export_success_text")
                    ) {
                        Text(
                            text = "Saved to Movies/Clip Farm",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = trimExportState.fileName,
                            fontSize = 12.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismissClick,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("dismiss_trim_export_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss trim export banner",
                            tint = TextSecondary
                        )
                    }
                }
            }
            is TrimExportState.Error -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ErrorRed.copy(alpha = 0.14f))
                        .border(1.dp, ErrorRed.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("trim_export_error_banner"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Trim export error",
                            tint = ErrorRed,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = trimExportState.message,
                            fontSize = 13.sp,
                            color = TextPrimary,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("trim_export_error_text")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onDismissClick,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("dismiss_trim_export_button")
                        ) {
                            Text("Dismiss", fontSize = 12.sp, color = TextPrimary)
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = onExportClick,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Accent,
                                contentColor = OnAccent
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("retry_trim_export_button")
                        ) {
                            Text("Retry", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
