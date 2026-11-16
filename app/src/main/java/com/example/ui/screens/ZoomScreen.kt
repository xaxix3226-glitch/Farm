package com.example.ui.screens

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.layout.SharpnessMeter
import com.example.domain.layout.SharpnessTipAction
import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.Layout
import com.example.domain.model.VideoWindow
import com.example.domain.model.ZoomIntensity
import com.example.domain.model.ZoomMode
import com.example.domain.model.ZoomOutputOption
import com.example.ui.MainViewModel
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.DesignSystemSlider
import com.example.ui.components.SharpnessBadge
import com.example.ui.components.VideoPlayerView
import com.example.ui.components.ZoomStrip
import com.example.ui.theme.Accent
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun ZoomScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val job by viewModel.currentJob.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()
    val selectedClipId by viewModel.selectedZoomClipId.collectAsState()
    val selectedMomentId by viewModel.selectedZoomMomentId.collectAsState()
    val isPreviewZoomEnabled by viewModel.isPreviewZoomEnabled.collectAsState()

    val currentJob = job ?: return
    val settings = currentJob.settings
    val zoomSettings = settings.zoomSettings
    val aspect = settings.aspect
    val is916 = aspect == AspectRatio.NINE_SIXTEEN

    val activeClip = remember(selectedClipId, currentJob.clips) {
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

    val clipDurationMs = (activeClip?.endMs ?: 1L) - (activeClip?.startMs ?: 0L)
    val clipRelativeMs = if (activeClip != null) {
        (currentPositionMs - activeClip.startMs).coerceAtLeast(0L)
    } else {
        0L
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
    val sharpness = remember(activeLayout, activeMoments, currentJob.sourceWidth, currentJob.sourceHeight, outDims) {
        SharpnessMeter.assess(activeLayout, activeMoments, currentJob.sourceWidth, currentJob.sourceHeight, outDims.first, outDims.second)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // PREVIEW AREA: At least 40% height (Single GL resample pass applies zoom)
        AspectRatioPreviewContainer(
            aspect = aspect,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 4.dp),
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

            // Top Compare Pill
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isPreviewZoomEnabled) Accent else Ground.copy(alpha = 0.85f))
                        .clickable { viewModel.togglePreviewZoom() }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                Text(
                    text = if (isPreviewZoomEnabled) "Zoom ON" else "Zoom OFF",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isPreviewZoomEnabled) OnAccent else TextPrimary
                )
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

        Spacer(Modifier.height(6.dp))

        // Zoom Strip with soft cap guide
        ZoomStrip(
            moments = activeMoments,
            clipDurationMs = clipDurationMs,
            playheadMsProvider = {
                if (activeClip != null) (currentPositionMs - activeClip.startMs).coerceAtLeast(0L) else 0L
            },
            selectedMomentId = activeMoment?.id,
            softCapScale = softCapScale,
            onMomentClick = { moment ->
                viewModel.selectZoomMoment(moment.id)
                if (activeClip != null) {
                    viewModel.clipPlayer.seekTo(activeClip.startMs + moment.startMs)
                }
            },
            onSeek = { seekRelMs ->
                if (activeClip != null) {
                    viewModel.clipPlayer.seekTo(activeClip.startMs + seekRelMs)
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(6.dp))

        // ONE ROUNDED SURFACE PANEL BELOW PREVIEW
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 285.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Surface)
                .padding(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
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
                        enabled = !isSplitLayout && zoomSettings.mode == ZoomMode.AUTO,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Re-Plan", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Pace (Few / Normal / Lots)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Pace", fontSize = 13.sp, color = TextSecondary, fontWeight = FontWeight.Medium, modifier = Modifier.width(48.dp))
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
                                    viewModel.generateZoomPlan(selectedClipId)
                                },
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

                // Export Output Option (Zoomed / Plain / Both)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Export", fontSize = 13.sp, color = TextSecondary, fontWeight = FontWeight.Medium, modifier = Modifier.width(48.dp))
                    ZoomOutputOption.entries.forEach { opt ->
                        val isSelected = zoomSettings.output == opt
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) Raised else Ground)
                                .then(if (isSelected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                                .clickable { viewModel.setZoomOutput(opt) },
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

                // Text Cards Opt-In (default Off)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Text cards", fontSize = 13.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text("Full-frame punchy cards at key moments", fontSize = 12.sp, color = TextSecondary)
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
                        listOf("Few" to "Few (12s)", "Normal" to "Normal (8s)", "Lots" to "Lots (5s)").forEach { (paceVal, paceLabel) ->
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
                if (activeMoment != null && activeClip != null && !isSplitLayout) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        DesignSystemSlider(
                            label = "Moment Strength (${activeMoment.type.label})",
                            value = activeMoment.toScale,
                            onValueChange = { scale ->
                                viewModel.updateMomentScale(activeClip.id, activeMoment.id, scale)
                            },
                            valueRange = 1.05f..2.20f,
                            valueText = "${String.format(Locale.US, "%.2fx", activeMoment.toScale)} · cap ${String.format(Locale.US, "%.1fx", softCapScale)}"
                        )
                        if (activeMoment.toScale > softCapScale + 0.01f) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AccentYellow.copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .testTag("zoom_soft_warning"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = AccentYellow,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "This zoom will look soft",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AccentYellow
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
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
