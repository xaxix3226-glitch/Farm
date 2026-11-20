package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatColorText
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionGrouper
import com.example.domain.caption.CaptionRenderer
import com.example.domain.layout.SharpnessMeter
import com.example.domain.layout.SharpnessTipAction
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.domain.model.ActiveWordMode
import com.example.domain.model.AnimationSpeed
import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.BoxOverride
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.Clip
import com.example.domain.model.GroupEntryAnimation
import com.example.domain.model.Layout
import com.example.domain.model.ShadowOverride
import com.example.domain.model.TextCard
import com.example.domain.model.TextCardStyle
import com.example.domain.model.UserSavedTemplate
import com.example.domain.model.VideoWindow
import com.example.domain.model.Word
import com.example.domain.model.WordEntryAnimation
import com.example.domain.model.WordRevealMode
import com.example.domain.model.WordStyle
import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomType
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.isUpToDate
import com.example.domain.transcription.SentenceSnapper
import com.example.export.FadeVideoEffect
import com.example.ui.MainViewModel
import com.example.ui.components.DesignSystemSlider
import com.example.ui.components.FontPickerBottomSheet
import com.example.ui.components.SharpnessBadge
import com.example.ui.components.SyncStrip
import com.example.ui.components.TranscriptionSettingsSheet
import com.example.ui.components.VideoPlayerView
import com.example.ui.components.ZoomStrip
import com.example.ui.theme.Accent
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.AppMotion
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.FontRepository
import com.example.util.TimeUtil
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale
import java.util.UUID

/**
 * CAPTION STUDIO (One fixed screen):
 * - Clip switcher chip row on top
 * - Large live preview (>= 45% of screen height) that plays clip's range with REAL captions, layout & zoom
 * - Zoom strip under it
 * - Short bottom panel (<= 38% screen height) with tabs:
 *   Template, Text, Highlight, Outline & Shadow, Box, Animation, Position, Words, Zoom
 * - Top bar: undo/redo, "Reset to template", "Apply to all clips" switch (default ON), "Export" button
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptionStudioScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val job by viewModel.currentJob.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()
    val isExporting by viewModel.isStudioExporting.collectAsState()
    val exportProgress by viewModel.studioExportProgress.collectAsState()
    val isTranscribingClip by viewModel.isTranscribingClip.collectAsState()
    val transcriptionStatusMessage by viewModel.transcriptionStatusMessage.collectAsState()
    val clipTranscriptionState by viewModel.clipTranscriptionState.collectAsState()
    val pendingTranscriptionRequest by viewModel.pendingTranscriptionRequest.collectAsState()
    val networkStatus by viewModel.networkStatus.collectAsState()
    val micDictationState by viewModel.micDictationState.collectAsState()

    val currentJob = job ?: return
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId } ?: currentJob.clips.firstOrNull() ?: return

    val canUndo by viewModel.canUndo.collectAsState()
    val canRedo by viewModel.canRedo.collectAsState()
    val applyToAll = currentJob.studioApplyToAllClips

    val activeOverrides = if (applyToAll) {
        currentJob.settings.captionStyleOverrides
    } else {
        activeClip.captionStyleOverrides ?: currentJob.settings.captionStyleOverrides
    }

    var activeTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Template", "Text", "Highlight", "Outline & Shadow", "Box", "Animation", "Position", "Words", "Cards", "Zoom", "Title", "Audio")
    val animationsEnabled = AppMotion.rememberAnimationsEnabled()

    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var saveTemplateName by remember { mutableStateOf("") }
    var showFontPicker by remember { mutableStateOf(false) }
    val fontSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Position dragging safe-zone overlay
    var isDraggingPosition by remember { mutableStateOf(false) }
    var selectedStudioMomentId by remember(activeClip.id) {
        mutableStateOf(activeClip.zoomMoments.firstOrNull()?.id)
    }

    val clipDurationMs = (activeClip.endMs - activeClip.startMs).coerceAtLeast(1L)
    val relativePlayheadMs = (currentPositionMs - activeClip.startMs).coerceIn(0L, clipDurationMs)
    val activeLayout = activeClip.layoutOverride ?: currentJob.settings.layout
    val outDims = remember(currentJob.settings.resolution, currentJob.settings.aspect) {
        SharpnessMeter.outputDimensions(currentJob.settings.resolution, currentJob.settings.aspect)
    }
    val softCapScale = remember(activeLayout, currentJob.sourceWidth, currentJob.sourceHeight, outDims) {
        SharpnessMeter.softZoomCapScale(activeLayout, currentJob.sourceWidth, currentJob.sourceHeight, outDims.first, outDims.second)
    }
    val sharpness = remember(activeLayout, activeClip.zoomMoments, currentJob.sourceWidth, currentJob.sourceHeight, outDims) {
        SharpnessMeter.assess(activeLayout, activeClip.zoomMoments, currentJob.sourceWidth, currentJob.sourceHeight, outDims.first, outDims.second)
    }
    val effectiveAudio = activeClip.audioOverride ?: currentJob.settings.audioSettings
    val fadeBrightness = FadeVideoEffect.fadeBrightnessAt(
        timeMs = relativePlayheadMs,
        clipDurationMs = clipDurationMs,
        fadeInBlack = effectiveAudio.videoFadeInBlack,
        fadeOutBlack = effectiveAudio.videoFadeOutBlack
    )
    val snapSuggestions = remember(
        activeClip.id,
        activeClip.startMs,
        activeClip.endMs,
        activeClip.words,
        activeClip.snapStartDismissed,
        activeClip.snapEndDismissed
    ) {
        SentenceSnapper.detectCutEdges(
            clipStartMs = activeClip.startMs,
            clipEndMs = activeClip.endMs,
            sourceDurationMs = currentJob.sourceDurationMs,
            words = activeClip.words,
            snapStartDismissed = activeClip.snapStartDismissed,
            snapEndDismissed = activeClip.snapEndDismissed
        )
    }

    BackHandler {
        if (!isExporting) {
            viewModel.closeStudio()
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
    ) {
        val screenHeight = maxHeight
        val panelMaxHeight = screenHeight * 0.38f

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // TOP HEADER: Back + "Review" title + Export button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = { viewModel.closeStudio() },
                        enabled = !isExporting,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = if (isExporting) TextSecondary.copy(alpha = 0.4f) else TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = "Review",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        modifier = Modifier.testTag("studio_screen_title")
                    )
                }

                // EXPORT BUTTON (Renders clips one at a time, then opens Result player)
                Button(
                    onClick = { viewModel.exportFromStudio() },
                    enabled = !isExporting,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp).testTag("studio_export_button")
                ) {
                    if (isExporting) {
                        CircularProgressIndicator(
                            progress = { exportProgress.coerceIn(0, 100) / 100f },
                            color = OnAccent,
                            strokeWidth = 2.dp,
                            modifier = Modifier
                                .size(16.dp)
                                .testTag("studio_export_circular_progress")
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Exporting ${exportProgress}%", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Text("Export", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (isExporting) {
                LinearProgressIndicator(
                    progress = { exportProgress.coerceIn(0, 100) / 100f },
                    color = Accent,
                    trackColor = Raised,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .testTag("studio_export_linear_progress")
                )
            }

            // TOOLBAR: Undo / Redo / Reset / All clips switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = { viewModel.undo(activeClip.id) },
                        enabled = canUndo,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo", tint = if (canUndo) TextPrimary else TextSecondary.copy(alpha = 0.4f), modifier = Modifier.size(18.dp))
                    }

                    IconButton(
                        onClick = { viewModel.redo(activeClip.id) },
                        enabled = canRedo,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo", tint = if (canRedo) TextPrimary else TextSecondary.copy(alpha = 0.4f), modifier = Modifier.size(18.dp))
                    }

                    Text(
                        text = "Reset",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { viewModel.resetStudioToTemplate() }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "All clips",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (applyToAll) Accent else TextSecondary
                    )
                    Switch(
                        checked = applyToAll,
                        onCheckedChange = { viewModel.toggleStudioApplyToAll(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Ground,
                            checkedTrackColor = Accent,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = Raised
                        ),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            // CLIP SWITCHER CHIP ROW ON TOP
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(currentJob.clips, key = { it.id }) { clip ->
                    val isSelected = clip.id == activeClip.id
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) Raised else Ground)
                            .then(if (isSelected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(10.dp)) else Modifier)
                            .clickable { viewModel.setActiveClip(clip.id) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = clip.title,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) Accent else TextPrimary
                        )
                    }
                }
            }

            val hasClipWords = activeClip.words.any { !it.outsideClip }
            val studioTxError = clipTranscriptionState as? MainViewModel.ClipTranscriptionState.Error
            if (!hasClipWords || studioTxError != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Surface)
                        .border(
                            1.dp,
                            if (studioTxError != null) ErrorRed.copy(alpha = 0.6f) else DividerColor,
                            RoundedCornerShape(12.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("studio_no_captions_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Subtitles,
                        contentDescription = null,
                        tint = if (studioTxError != null) ErrorRed else AccentYellow,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = studioTxError?.message
                            ?: transcriptionStatusMessage?.takeIf { it.isNotBlank() }
                            ?: "No captions generated yet",
                        fontSize = 12.sp,
                        color = if (studioTxError != null) ErrorRed else TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("studio_transcription_status_text")
                    )
                    if (studioTxError != null) {
                        Button(
                            onClick = { viewModel.transcribeClipById(activeClip.id, clearTranscriptHash = true) },
                            enabled = !isTranscribingClip,
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier
                                .height(36.dp)
                                .testTag("studio_transcription_retry_button")
                        ) {
                            Text("Retry", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Button(
                        onClick = {
                            viewModel.clearClipTranscriptionError()
                            viewModel.requestTranscriptionChooser(
                                MainViewModel.PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP,
                                activeClip.id
                            )
                        },
                        enabled = !isTranscribingClip,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .height(36.dp)
                            .testTag("studio_generate_captions_button")
                    ) {
                        if (isTranscribingClip) {
                            CircularProgressIndicator(
                                color = OnAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            text = if (studioTxError != null) "Engine" else "Generate captions",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // LARGE LIVE PREVIEW (At least 45% of the screen height)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                val previewAspect = currentJob.settings.aspect.ratio

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(previewAspect, matchHeightConstraintsFirst = true)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                        .border(1.dp, Raised, RoundedCornerShape(16.dp))
                        .pointerInput(activeOverrides.positionX, activeOverrides.positionY) {
                            detectDragGestures(
                                onDragStart = { isDraggingPosition = true },
                                onDragEnd = { isDraggingPosition = false },
                                onDragCancel = { isDraggingPosition = false },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val w = size.width.toFloat()
                                    val h = size.height.toFloat()
                                    if (w > 0 && h > 0) {
                                        val curX = activeOverrides.positionX ?: currentJob.settings.captionSettings.positionX
                                        val curY = activeOverrides.positionY ?: currentJob.settings.captionSettings.positionY
                                        var newX = (curX + dragAmount.x / w).coerceIn(0.1f, 0.9f)
                                        val newY = (curY + dragAmount.y / h).coerceIn(0.10f, 0.90f)
                                        if (Math.abs(newX - 0.5f) < 0.03f) newX = 0.5f
                                        viewModel.updateStudioOverrides { it.copy(positionX = newX, positionY = newY) }
                                    }
                                }
                            )
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { viewModel.clipPlayer.togglePlayPause() },
                                onDoubleTap = {
                                    viewModel.updateStudioOverrides { it.copy(positionX = 0.5f, positionY = 0.82f) }
                                }
                            )
                        }
                ) {
                    // Video layer: GL single-resample handles layout + zoom; keep fade brightness alpha here
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = fadeBrightness
                            }
                    ) {
                        VideoPlayerView(
                            exoPlayer = viewModel.clipPlayer.exoPlayer,
                            isPlaying = isPlaying,
                            onTogglePlayPause = { viewModel.clipPlayer.togglePlayPause() },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Shared drawCaptions Canvas (includes HookTitle in top safe zone)
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val canvasW = size.width.toInt()
                        val canvasH = size.height.toInt()

                        if (isDraggingPosition) {
                            // Safe zones and center snap line
                            val topSafe = canvasH * 0.10f
                            val bottomSafe = canvasH * 0.80f
                            drawLine(color = Accent.copy(alpha = 0.5f), start = Offset(0f, topSafe), end = Offset(canvasW.toFloat(), topSafe), strokeWidth = 2f)
                            drawLine(color = Accent.copy(alpha = 0.5f), start = Offset(0f, bottomSafe), end = Offset(canvasW.toFloat(), bottomSafe), strokeWidth = 2f)
                            drawLine(color = Accent.copy(alpha = 0.5f), start = Offset(canvasW * 0.5f, 0f), end = Offset(canvasW * 0.5f, canvasH.toFloat()), strokeWidth = 2f)
                        }

                        if (canvasW > 0 && canvasH > 0 && (currentJob.settings.captionSettings.enabled || activeClip.hookTitle.enabled)) {
                            val template = BuiltInTemplates.getById(currentJob.settings.captionSettings.templateId)
                            CaptionRenderer.drawCaptions(
                                context = context,
                                canvas = drawContext.canvas.nativeCanvas,
                                words = activeClip.words,
                                template = template,
                                settings = currentJob.settings.captionSettings,
                                timeMs = relativePlayheadMs,
                                frameW = canvasW,
                                frameH = canvasH,
                                manualBreaks = activeClip.manualBreaks,
                                overrides = activeOverrides,
                                textCards = activeClip.textCards,
                                hookTitle = activeClip.hookTitle
                            )
                        }
                    }

                    // Play / Pause indicator (bottom left)
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Ground.copy(alpha = 0.85f))
                            .clickable { viewModel.clipPlayer.togglePlayPause() }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = TextPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = TimeUtil.formatDuration(relativePlayheadMs),
                                fontSize = 12.sp,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            // SNAP TO SENTENCE BANNER (if clip start/end cuts mid-sentence within ±3s)
            snapSuggestions.firstOrNull()?.let { suggestion ->
                SnapToSentenceBanner(
                    suggestion = suggestion,
                    onApply = {
                        viewModel.snapClipEdgeToSentence(
                            clipId = activeClip.id,
                            isStart = suggestion.isStart,
                            newEdgeSourceMs = suggestion.newEdgeSourceMs
                        )
                    },
                    onDismiss = {
                        viewModel.dismissSnapSuggestion(activeClip.id, suggestion.isStart)
                    }
                )
            }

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
                    viewModel.resetClipLayoutToDefault(activeClip.id)
                    viewModel.updateSettings(currentJob.settings.copy(layout = targetLayout))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
            )

            // ZOOM STRIP UNDER PREVIEW
            ZoomStrip(
                moments = activeClip.zoomMoments,
                clipDurationMs = clipDurationMs,
                playheadMsProvider = { relativePlayheadMs },
                selectedMomentId = selectedStudioMomentId,
                textCards = activeClip.textCards,
                softCapScale = softCapScale,
                onMomentClick = { moment ->
                    selectedStudioMomentId = moment.id
                    viewModel.clipPlayer.seekTo(activeClip.startMs + moment.startMs)
                },
                onSeek = { seekRelMs ->
                    viewModel.clipPlayer.seekTo(activeClip.startMs + seekRelMs)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
            )

            // SHORT BOTTOM PANEL (At most 38% of the screen height)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(panelMaxHeight)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .background(Surface)
            ) {
                // TABS
                ScrollableTabRow(
                    selectedTabIndex = activeTab,
                    containerColor = Surface,
                    contentColor = Accent,
                    edgePadding = 12.dp,
                    indicator = { tabPositions ->
                        TabRowDefaults.SecondaryIndicator(
                            Modifier.tabIndicatorOffset(tabPositions[activeTab]),
                            color = Accent,
                            height = 2.5.dp
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    tabs.forEachIndexed { idx, title ->
                        Tab(
                            selected = activeTab == idx,
                            onClick = { activeTab = idx },
                            text = {
                                Text(
                                    text = title,
                                    fontSize = 13.sp,
                                    fontWeight = if (activeTab == idx) FontWeight.Bold else FontWeight.Medium,
                                    color = if (activeTab == idx) Accent else TextSecondary
                                )
                            }
                        )
                    }
                }

                // TAB CONTENT (Cross-fade respecting Remove animations)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Crossfade(
                        targetState = activeTab,
                        animationSpec = tween(if (animationsEnabled) AppMotion.TAB_CROSSFADE_MS else 0),
                        label = "studio_tab_crossfade"
                    ) { tabIdx ->
                        when (tabIdx) {
                            0 -> {
                                val currentTpl = remember(currentJob.settings.captionSettings.templateId) {
                                    BuiltInTemplates.getById(currentJob.settings.captionSettings.templateId)
                                }
                                val previewWords = remember(
                                    activeClip.id,
                                    activeClip.words,
                                    activeClip.manualBreaks,
                                    currentJob.settings.aspect,
                                    currentTpl.id
                                ) {
                                    val insideWords = activeClip.words.filter { !it.outsideClip }
                                    val firstGroup = CaptionGrouper.group(
                                        words = insideWords,
                                        template = currentTpl,
                                        manualBreaks = activeClip.manualBreaks,
                                        syncMs = currentJob.settings.captionSettings.syncMs,
                                        is916 = currentJob.settings.aspect.isPortraitOrSquare
                                    ).firstOrNull()
                                    val wordsList = firstGroup?.words?.map { it.text }
                                        ?: insideWords.take(4).map { it.text }
                                    if (wordsList.isEmpty()) listOf("Aa") else wordsList
                                }
                                StudioTemplateTab(
                                    currentTemplateId = currentJob.settings.captionSettings.templateId,
                                    userTemplates = currentJob.userSavedTemplates,
                                    previewWords = previewWords,
                                    onSelectTemplate = { viewModel.setCaptionTemplate(it) },
                                    onSelectUserTemplate = { ut ->
                                        viewModel.setCaptionTemplate(ut.baseTemplateId)
                                        viewModel.updateStudioOverrides { ut.overrides }
                                    },
                                    onSaveAsTemplate = { showSaveTemplateDialog = true },
                                    onDeleteUserTemplate = { id -> viewModel.deleteUserTemplate(id) }
                                )
                            }
                            1 -> StudioTextTab(
                                overrides = activeOverrides,
                                onOpenFontPicker = { showFontPicker = true },
                                onUpdate = { viewModel.updateStudioOverrides(it) }
                            )
                            2 -> StudioHighlightTab(
                                overrides = activeOverrides,
                                onUpdate = { viewModel.updateStudioOverrides(it) }
                            )
                            3 -> StudioOutlineShadowTab(
                                overrides = activeOverrides,
                                onUpdate = { viewModel.updateStudioOverrides(it) }
                            )
                            4 -> StudioBoxTab(
                                overrides = activeOverrides,
                                onUpdate = { viewModel.updateStudioOverrides(it) }
                            )
                            5 -> {
                                val currentTpl = remember(currentJob.settings.captionSettings.templateId) {
                                    BuiltInTemplates.getById(currentJob.settings.captionSettings.templateId)
                                }
                                StudioAnimationTab(
                                    template = currentTpl,
                                    overrides = activeOverrides,
                                    onUpdate = { viewModel.updateStudioOverrides(it) }
                                )
                            }
                            6 -> StudioPositionTab(
                                overrides = activeOverrides,
                                onUpdate = { viewModel.updateStudioOverrides(it) }
                            )
                            7 -> StudioWordsTab(
                                clip = activeClip,
                                viewModel = viewModel
                            )
                            8 -> StudioCardsTab(
                                clip = activeClip,
                                relativePlayheadMs = relativePlayheadMs,
                                viewModel = viewModel
                            )
                            9 -> StudioZoomTab(
                                clip = activeClip,
                                softCapScale = softCapScale,
                                selectedMomentId = selectedStudioMomentId,
                                onSelectMoment = { selectedStudioMomentId = it },
                                viewModel = viewModel
                            )
                            10 -> StudioTitleTab(
                                hookTitle = activeClip.hookTitle,
                                hasTranscriptWords = activeClip.words.any { !it.outsideClip },
                                onUpdate = { transform -> viewModel.updateClipHookTitle(activeClip.id, transform) },
                                onSuggestFromTranscript = { viewModel.suggestHookTitleForClip(activeClip.id) }
                            )
                            11 -> StudioAudioTab(
                                audioSettings = effectiveAudio,
                                onUpdate = { transform -> viewModel.updateStudioAudioSettings(activeClip.id, transform) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showFontPicker) {
        FontPickerBottomSheet(
            currentFontId = activeOverrides.fontId ?: "inter_bold",
            onFontSelected = { fontId ->
                viewModel.updateStudioOverrides { it.copy(fontId = fontId) }
            },
            onDismiss = { showFontPicker = false },
            sheetState = fontSheetState
        )
    }

    if (showSaveTemplateDialog) {
        AlertDialog(
            onDismissRequest = { showSaveTemplateDialog = false },
            title = { Text("Save As My Template", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = saveTemplateName,
                    onValueChange = { saveTemplateName = it },
                    placeholder = { Text("Template Name", color = TextSecondary) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = Raised
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (saveTemplateName.isNotBlank()) {
                            viewModel.saveUserTemplate(saveTemplateName.trim())
                            saveTemplateName = ""
                        }
                        showSaveTemplateDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveTemplateDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }

    if (pendingTranscriptionRequest?.action == MainViewModel.PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        TranscriptionSettingsSheet(
            modelManager = viewModel.whisperModelManager,
            customWords = currentJob.settings.customWords,
            onCustomWordsChange = { viewModel.setCustomWords(it) },
            onDownloadModel = { viewModel.downloadWhisperModel(it) },
            onDeleteModel = { viewModel.deleteWhisperModel(it) },
            onSelectModel = { viewModel.selectWhisperModel(it) },
            onDismiss = { viewModel.dismissPendingTranscription() },
            sheetState = sheetState,
            promptNotice = "Choose Online (mobile data or Wi-Fi) or On-device Whisper before transcribing.",
            onContinuePendingAction = { viewModel.confirmPendingTranscription() },
            transcriptionMode = currentJob.settings.captionSettings.mode,
            onSelectTranscriptionMode = { viewModel.setTranscriptionMode(it) },
            allowMobileData = currentJob.settings.captionSettings.allowMobileData,
            onToggleAllowMobileData = { viewModel.setAllowMobileData(it) },
            networkStatus = networkStatus,
            micDictationState = micDictationState,
            onStartMicDictation = { viewModel.startMicDictation(appendToCustomWords = true) },
            onStopMicDictation = { viewModel.stopMicDictation() },
            onDismissMicStatus = { viewModel.dismissMicDictationStatus() }
        )
    }
}

// -------------------------------------------------------------
// TAB 0: TEMPLATE
// -------------------------------------------------------------
@Composable
private fun StudioTemplateTab(
    currentTemplateId: String,
    userTemplates: List<UserSavedTemplate>,
    previewWords: List<String>,
    onSelectTemplate: (String) -> Unit,
    onSelectUserTemplate: (UserSavedTemplate) -> Unit,
    onSaveAsTemplate: () -> Unit,
    onDeleteUserTemplate: (String) -> Unit
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Presets", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
            Button(
                onClick = onSaveAsTemplate,
                colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = Accent),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text("Save as my template", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Built-in templates row showing real looks with looping animation
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(BuiltInTemplates.TEMPLATES, key = { it.id }) { tpl ->
                val isSelected = tpl.id == currentTemplateId
                TemplatePreviewCard(
                    template = tpl,
                    previewWords = previewWords,
                    isSelected = isSelected,
                    onClick = { onSelectTemplate(tpl.id) }
                )
            }
        }

        // Mine (User saved templates)
        if (userTemplates.isNotEmpty()) {
            Text("Mine", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(userTemplates, key = { it.id }) { ut ->
                    val baseTpl = BuiltInTemplates.getById(ut.baseTemplateId)
                    Box(
                        modifier = Modifier
                            .width(132.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Surface)
                            .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                            .clickable { onSelectUserTemplate(ut) }
                            .padding(6.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Ground),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = ut.name,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Accent,
                                    maxLines = 1
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = baseTpl.name,
                                    fontSize = 12.sp,
                                    color = TextSecondary,
                                    maxLines = 1
                                )
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete",
                                    tint = ErrorRed,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { onDeleteUserTemplate(ut.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Renders each template card showing its REAL look with a slow looping animation.
 */
@Composable
private fun TemplatePreviewCard(
    template: CaptionTemplate,
    previewWords: List<String>,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val safeWords = previewWords.ifEmpty { listOf("Aa") }
    val context = androidx.compose.ui.platform.LocalContext.current
    val infiniteTransition = rememberInfiniteTransition(label = "template_preview_${template.id}")
    val animProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = safeWords.size.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(safeWords.size * 700, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "active_word_loop"
    )
    val activeIdx = animProgress.toInt().coerceIn(0, safeWords.lastIndex.coerceAtLeast(0))

    val typeface = remember(template.fontRef) {
        FontRepository.resolve(context, template.fontRef)
    }
    val typographicKeyTypeface = remember {
        try {
            FontRepository.resolve(context, "playfair_display_bold_italic")
        } catch (e: Exception) {
            AppErrorReporter.report(
                source = "CaptionStudioScreen",
                throwable = e,
                userMessage = "Could not load typographic preview font: ${e.localizedMessage}",
                severity = AppErrorSeverity.WARNING,
                showBanner = false
            )
            android.graphics.Typeface.SERIF
        }
    }

    Column(
        modifier = Modifier
            .width(132.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Surface)
            .then(
                if (isSelected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(12.dp))
                else Modifier.border(1.dp, DividerColor, RoundedCornerShape(12.dp))
            )
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Real-look mini preview canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Ground),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val canvasW = size.width
                val canvasH = size.height

                val baseFontSize = 13.sp.toPx()
                val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    this.typeface = typeface
                    this.textSize = baseFontSize
                    this.textAlign = android.graphics.Paint.Align.LEFT
                }

                val outlinePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    this.typeface = typeface
                    this.textSize = baseFontSize
                    this.textAlign = android.graphics.Paint.Align.LEFT
                    this.style = android.graphics.Paint.Style.STROKE
                    this.strokeWidth = if (template.outlineWidth > 0f) (template.outlineWidth * 300f).coerceIn(1.5f, 4f) else 0f
                    this.color = template.outlineColor.toInt()
                }

                val boxPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = android.graphics.Paint.Style.FILL
                }

                if (template.groupMode == CaptionGroupMode.SINGLE_WORD) {
                    val rawWord = safeWords.getOrNull(activeIdx) ?: safeWords.firstOrNull() ?: "Aa"
                    val wordText = if (template.allCaps) rawWord.uppercase() else if (rawWord == "Aa") "Aa" else rawWord.lowercase()
                    val textW = textPaint.measureText(wordText)
                    val curX = (canvasW - textW) / 2f
                    val baselineY = canvasH / 2f + baseFontSize * 0.35f

                    if (template.shadow) {
                        textPaint.setShadowLayer(4f, 1f, 2f, android.graphics.Color.BLACK)
                    } else {
                        textPaint.clearShadowLayer()
                    }
                    if (template.outlineWidth > 0f) {
                        drawContext.canvas.nativeCanvas.drawText(wordText, curX, baselineY, outlinePaint)
                    }
                    textPaint.color = template.textColor.toInt()
                    drawContext.canvas.nativeCanvas.drawText(wordText, curX, baselineY, textPaint)
                } else if (template.id == "typographic") {
                    val smallPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        this.typeface = typeface
                        this.textSize = baseFontSize * 0.8f
                        this.color = android.graphics.Color.WHITE
                        this.setShadowLayer(3f, 1f, 1f, android.graphics.Color.BLACK)
                    }
                    val keyPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        this.typeface = typographicKeyTypeface
                        this.textSize = baseFontSize * 1.35f
                        this.color = 0xFFFFD400.toInt()
                        this.setShadowLayer(4f, 2f, 2f, android.graphics.Color.BLACK)
                    }
                    val w1 = safeWords.getOrNull(0) ?: "Aa"
                    val w2 = safeWords.getOrNull(1)?.uppercase() ?: ""
                    if (w2.isBlank()) {
                        val totalW = keyPaint.measureText(w1)
                        val curX = (canvasW - totalW) / 2f
                        val baselineY = canvasH / 2f + baseFontSize * 0.35f
                        drawContext.canvas.nativeCanvas.drawText(w1, curX, baselineY, keyPaint)
                    } else {
                        val space = 6f
                        val w1W = smallPaint.measureText(w1)
                        val w2W = keyPaint.measureText(w2)
                        val totalW = w1W + space + w2W
                        val curX = (canvasW - totalW) / 2f
                        val baselineY = canvasH / 2f + baseFontSize * 0.35f
                        drawContext.canvas.nativeCanvas.drawText(w1, curX, baselineY, smallPaint)
                        drawContext.canvas.nativeCanvas.drawText(w2, curX + w1W + space, baselineY, keyPaint)
                    }
                } else {
                    val processedWords = safeWords.map { w ->
                        if (template.allCaps && w != "Aa") w.uppercase() else w
                    }

                    val spaceW = textPaint.measureText(" ")
                    val wordWidths = processedWords.map { textPaint.measureText(it) }
                    val totalW = wordWidths.sum() + spaceW * (processedWords.size - 1)

                    var curX = (canvasW - totalW) / 2f
                    val baselineY = canvasH / 2f + baseFontSize * 0.35f

                    // Overall box (e.g. Pill, Banner, Quote Card)
                    if (template.box != null && template.activeWord != ActiveWordMode.BOX) {
                        boxPaint.color = template.box.color.toInt()
                        val padH = 8f
                        val padV = 5f
                        val cornerR = (template.box.cornerRadius * 500f).coerceIn(3f, 20f)
                        val r = android.graphics.RectF(
                            curX - padH,
                            baselineY - baseFontSize - padV,
                            curX + totalW + padH,
                            baselineY + padV
                        )
                        drawContext.canvas.nativeCanvas.drawRoundRect(r, cornerR, cornerR, boxPaint)
                    }

                    for (i in processedWords.indices) {
                        val wordText = processedWords[i]
                        val wW = wordWidths[i]
                        val isActive = i == activeIdx

                        val wordColor = if (isActive) {
                            template.highlightColor.toInt()
                        } else {
                            template.textColor.toInt()
                        }

                        // Active word box for HIGHLIGHT_BOX
                        if (isActive && template.activeWord == ActiveWordMode.BOX) {
                            boxPaint.color = (template.box?.color ?: 0xFF5BE49B).toInt()
                            val pad = 4f
                            val r = android.graphics.RectF(
                                curX - pad,
                                baselineY - baseFontSize - 2f,
                                curX + wW + pad,
                                baselineY + 2f
                            )
                            drawContext.canvas.nativeCanvas.drawRoundRect(r, 6f, 6f, boxPaint)
                        }

                        // Shadow
                        if (template.shadow) {
                            textPaint.setShadowLayer(4f, 1f, 2f, android.graphics.Color.BLACK)
                        } else {
                            textPaint.clearShadowLayer()
                        }

                        // Outline
                        if (template.outlineWidth > 0f) {
                            drawContext.canvas.nativeCanvas.drawText(wordText, curX, baselineY, outlinePaint)
                        }

                        // Text
                        textPaint.color = wordColor
                        drawContext.canvas.nativeCanvas.drawText(wordText, curX, baselineY, textPaint)

                        curX += wW + spaceW
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = template.name,
                fontSize = 12.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) Accent else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// -------------------------------------------------------------
// TAB 1: TEXT
// -------------------------------------------------------------
@Composable
private fun StudioTextTab(
    overrides: CaptionStyleOverrides,
    onOpenFontPicker: () -> Unit,
    onUpdate: ((CaptionStyleOverrides) -> CaptionStyleOverrides) -> Unit
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Font Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Raised)
                .clickable(onClick = onOpenFontPicker)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Font", fontSize = 13.sp, color = TextSecondary)
            Text(
                text = FontRepository.getDisplayName(LocalContext.current, overrides.fontId ?: "inter_bold"),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Accent
            )
        }

        // Case: Aa / AA
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Case", fontSize = 13.sp, color = TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("ORIGINAL" to "Aa", "UPPER" to "AA", "LOWER" to "aa").forEach { (c, label) ->
                    val isSel = overrides.textCase == c || (overrides.textCase == null && c == "ORIGINAL")
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSel) Raised else Ground)
                            .then(if (isSel) Modifier.border(1.5.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                            .clickable { onUpdate { it.copy(textCase = c) } }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (isSel) Accent else TextPrimary)
                    }
                }
            }
        }

        // Size slider
        DesignSystemSlider(
            label = "Size",
            value = overrides.sizeScale ?: 1.0f,
            onValueChange = { s -> onUpdate { it.copy(sizeScale = s) } },
            valueRange = 0.7f..1.5f,
            valueText = "${((overrides.sizeScale ?: 1.0f) * 100).toInt()}%"
        )

        // Text Color Swatches (12 swatches)
        ColorSwatchesRow(
            label = "Color",
            selectedColor = overrides.textColor ?: 0xFFFFFFFF,
            onSelect = { col -> onUpdate { it.copy(textColor = col) } }
        )

        // Opacity
        DesignSystemSlider(
            label = "Opacity",
            value = overrides.textOpacity ?: 1.0f,
            onValueChange = { op -> onUpdate { it.copy(textOpacity = op) } },
            valueRange = 0.1f..1.0f,
            valueText = "${((overrides.textOpacity ?: 1.0f) * 100).toInt()}%"
        )

        // Letter spacing
        DesignSystemSlider(
            label = "Letter",
            value = overrides.letterSpacing ?: 0f,
            onValueChange = { ls -> onUpdate { it.copy(letterSpacing = ls) } },
            valueRange = -0.05f..0.20f,
            valueText = String.format("%.2f", overrides.letterSpacing ?: 0f)
        )

        // Line spacing
        DesignSystemSlider(
            label = "Line",
            value = overrides.lineSpacing ?: 1.18f,
            onValueChange = { ls -> onUpdate { it.copy(lineSpacing = ls) } },
            valueRange = 0.9f..2.0f,
            valueText = String.format("%.2fx", overrides.lineSpacing ?: 1.18f)
        )
    }
}

// -------------------------------------------------------------
// TAB 2: HIGHLIGHT
// -------------------------------------------------------------
@Composable
private fun StudioHighlightTab(
    overrides: CaptionStyleOverrides,
    onUpdate: ((CaptionStyleOverrides) -> CaptionStyleOverrides) -> Unit
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Active Word Style", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                ActiveWordMode.COLOR to "Color",
                ActiveWordMode.BOX to "Box",
                ActiveWordMode.UNDERLINE to "Underline",
                ActiveWordMode.SCALE to "Scale",
                ActiveWordMode.NONE to "None"
            ).forEach { (mode, label) ->
                val isSel = overrides.activeWordStyle == mode || (overrides.activeWordStyle == null && mode == ActiveWordMode.COLOR)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSel) Raised else Ground)
                        .then(if (isSel) Modifier.border(1.5.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                        .clickable { onUpdate { it.copy(activeWordStyle = mode) } }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, fontSize = 12.sp, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium, color = if (isSel) Accent else TextPrimary)
                }
            }
        }

        ColorSwatchesRow(
            label = "Highlight Color",
            selectedColor = overrides.highlightColor ?: 0xFF5BE49B,
            onSelect = { col -> onUpdate { it.copy(highlightColor = col) } }
        )

        ColorSwatchesRow(
            label = "Emphasis Color",
            selectedColor = overrides.emphasisColor ?: 0xFF5BE49B,
            onSelect = { col -> onUpdate { it.copy(emphasisColor = col) } }
        )
    }
}

// -------------------------------------------------------------
// TAB 3: OUTLINE & SHADOW
// -------------------------------------------------------------
@Composable
private fun StudioOutlineShadowTab(
    overrides: CaptionStyleOverrides,
    onUpdate: ((CaptionStyleOverrides) -> CaptionStyleOverrides) -> Unit
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Outline", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        ColorSwatchesRow(
            label = "Outline Color",
            selectedColor = overrides.outlineColor ?: 0xFF0D0E11,
            onSelect = { col -> onUpdate { it.copy(outlineColor = col) } }
        )

        DesignSystemSlider(
            label = "Width",
            value = overrides.outlineWidth ?: 0.003f,
            onValueChange = { w -> onUpdate { it.copy(outlineWidth = w) } },
            valueRange = 0.0f..0.010f,
            valueText = String.format("%.3f", overrides.outlineWidth ?: 0.003f)
        )

        DesignSystemSlider(
            label = "Opacity",
            value = overrides.outlineOpacity ?: 1.0f,
            onValueChange = { op -> onUpdate { it.copy(outlineOpacity = op) } },
            valueRange = 0.0f..1.0f,
            valueText = "${((overrides.outlineOpacity ?: 1.0f) * 100).toInt()}%"
        )

        Text("Shadow", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        // Presets: None, Soft, Hard, Glow
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "None" to ShadowOverride(opacity = 0f),
                "Soft" to ShadowOverride(opacity = 0.8f, blur = 0.006f, dy = 0.003f),
                "Hard" to ShadowOverride(opacity = 1.0f, blur = 0.001f, dy = 0.004f),
                "Glow" to ShadowOverride(color = 0xFF5BE49B, opacity = 0.9f, blur = 0.012f, dy = 0f)
            ).forEach { (preset, conf) ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Raised)
                        .clickable { onUpdate { it.copy(shadow = conf) } }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(preset, fontSize = 12.sp, color = TextPrimary)
                }
            }
        }

        DesignSystemSlider(
            label = "Blur",
            value = overrides.shadow?.blur ?: 0.005f,
            onValueChange = { b -> onUpdate { it.copy(shadow = (it.shadow ?: ShadowOverride()).copy(blur = b)) } },
            valueRange = 0.0f..0.02f,
            valueText = String.format("%.3f", overrides.shadow?.blur ?: 0.005f)
        )
    }
}

// -------------------------------------------------------------
// TAB 4: BOX
// -------------------------------------------------------------
@Composable
private fun StudioBoxTab(
    overrides: CaptionStyleOverrides,
    onUpdate: ((CaptionStyleOverrides) -> CaptionStyleOverrides) -> Unit
) {
    val box = overrides.box ?: BoxOverride()
    val isEnabled = box.enabled ?: false

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Background Box", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Switch(
                checked = isEnabled,
                onCheckedChange = { en -> onUpdate { it.copy(box = box.copy(enabled = en)) } },
                colors = SwitchDefaults.colors(checkedThumbColor = Ground, checkedTrackColor = Accent, uncheckedThumbColor = TextSecondary, uncheckedTrackColor = Raised)
            )
        }

        if (isEnabled) {
            ColorSwatchesRow(
                label = "Box Color",
                selectedColor = box.color ?: 0xFF16181D,
                onSelect = { col -> onUpdate { it.copy(box = box.copy(color = col)) } }
            )

            DesignSystemSlider(
                label = "Opacity",
                value = box.opacity ?: 0.85f,
                onValueChange = { op -> onUpdate { it.copy(box = box.copy(opacity = op)) } },
                valueRange = 0.1f..1.0f,
                valueText = "${((box.opacity ?: 0.85f) * 100).toInt()}%"
            )

            DesignSystemSlider(
                label = "Radius",
                value = box.cornerRadius ?: 0.012f,
                onValueChange = { r -> onUpdate { it.copy(box = box.copy(cornerRadius = r)) } },
                valueRange = 0.0f..0.03f,
                valueText = String.format("%.3f", box.cornerRadius ?: 0.012f)
            )

            DesignSystemSlider(
                label = "Padding",
                value = box.padding ?: 0.02f,
                onValueChange = { p -> onUpdate { it.copy(box = box.copy(padding = p)) } },
                valueRange = 0.005f..0.05f,
                valueText = String.format("%.3f", box.padding ?: 0.02f)
            )
        }
    }
}

// -------------------------------------------------------------
// TAB 5: ANIMATION
// -------------------------------------------------------------
@Composable
private fun StudioAnimationTab(
    template: CaptionTemplate,
    overrides: CaptionStyleOverrides,
    onUpdate: ((CaptionStyleOverrides) -> CaptionStyleOverrides) -> Unit
) {
    val activeReveal = overrides.wordReveal ?: template.wordReveal
    val activeWordEntry = overrides.wordEntry ?: template.wordEntry
    val activeGroupEntry = overrides.entryAnimation ?: template.groupEntry
    val activeSpeed = overrides.animationSpeed ?: AnimationSpeed.NORMAL

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Reveal", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                WordRevealMode.ALL_AT_ONCE to "All at once",
                WordRevealMode.WORD_BY_WORD to "Word by word"
            ).forEach { (mode, label) ->
                val isSel = activeReveal == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSel) Raised else Ground)
                        .then(if (isSel) Modifier.border(1.5.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                        .clickable { onUpdate { it.copy(wordReveal = mode) } }
                        .padding(vertical = 8.dp)
                        .testTag("studio_reveal_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        fontSize = 12.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSel) Accent else TextPrimary
                    )
                }
            }
        }

        Text("Word Animation", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(
                WordEntryAnimation.NONE to "None",
                WordEntryAnimation.FADE to "Fade",
                WordEntryAnimation.POP to "Pop",
                WordEntryAnimation.SLIDE_UP to "Slide",
                WordEntryAnimation.BOUNCE to "Bounce",
                WordEntryAnimation.WIPE to "Wipe"
            ).forEach { (anim, label) ->
                val isSel = activeWordEntry == anim
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSel) Raised else Ground)
                        .then(if (isSel) Modifier.border(1.5.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                        .clickable { onUpdate { it.copy(wordEntry = anim) } }
                        .padding(vertical = 8.dp)
                        .testTag("studio_word_anim_${anim.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        fontSize = 11.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSel) Accent else TextPrimary,
                        maxLines = 1
                    )
                }
            }
        }

        Text("Group Entry Animation", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                GroupEntryAnimation.NONE to "None",
                GroupEntryAnimation.FADE to "Fade",
                GroupEntryAnimation.SOFT_POP to "Pop",
                GroupEntryAnimation.SLIDE_UP to "Slide",
                GroupEntryAnimation.BOUNCE to "Bounce"
            ).forEach { (anim, label) ->
                val isSel = activeGroupEntry == anim
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSel) Raised else Ground)
                        .then(if (isSel) Modifier.border(1.5.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                        .clickable { onUpdate { it.copy(entryAnimation = anim) } }
                        .padding(vertical = 8.dp)
                        .testTag("studio_group_anim_${anim.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, fontSize = 12.sp, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium, color = if (isSel) Accent else TextPrimary)
                }
            }
        }

        Text("Animation Speed", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnimationSpeed.entries.forEach { spd ->
                val isSel = activeSpeed == spd
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSel) Raised else Ground)
                        .then(if (isSel) Modifier.border(1.5.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                        .clickable { onUpdate { it.copy(animationSpeed = spd) } }
                        .padding(vertical = 8.dp)
                        .testTag("studio_anim_speed_${spd.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(spd.label, fontSize = 12.sp, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium, color = if (isSel) Accent else TextPrimary)
                }
            }
        }
    }
}

// -------------------------------------------------------------
// TAB 6: POSITION
// -------------------------------------------------------------
@Composable
private fun StudioPositionTab(
    overrides: CaptionStyleOverrides,
    onUpdate: ((CaptionStyleOverrides) -> CaptionStyleOverrides) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Presets", fontSize = 13.sp, color = TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Top" to 0.20f, "Middle" to 0.55f, "Lower" to 0.82f).forEach { (label, y) ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Raised)
                            .clickable { onUpdate { it.copy(positionX = 0.5f, positionY = y) } }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(label, fontSize = 12.sp, color = TextPrimary)
                    }
                }
            }
        }

        DesignSystemSlider(
            label = "Sync",
            value = (overrides.syncMs ?: 0L).toFloat(),
            onValueChange = { s -> onUpdate { it.copy(syncMs = ((s.toInt() / 10) * 10).toLong()) } },
            valueRange = -300f..300f,
            valueText = "${if ((overrides.syncMs ?: 0L) > 0) "+" else ""}${overrides.syncMs ?: 0L} ms"
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Words per group", fontSize = 13.sp, color = TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val currentMax = overrides.maxWordsPerGroup ?: 4
                listOf(1, 2, 3, 4, 5, 6).forEach { count ->
                    val isSel = currentMax == count
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSel) Accent else Raised)
                            .clickable { onUpdate { it.copy(maxWordsPerGroup = count) } }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = count.toString(),
                            fontSize = 12.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSel) OnAccent else TextPrimary
                        )
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------
// TAB 7: WORDS
// -------------------------------------------------------------
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StudioWordsTab(
    clip: Clip,
    viewModel: MainViewModel
) {
    val selectedIndices by viewModel.selectedWordIndices.collectAsState()
    var editingWordIndex by remember { mutableStateOf<Int?>(null) }
    var editingWordText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Key words info & override row
        val keyWordCount = remember(clip.words) { clip.words.count { it.style?.isKey == true } }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Raised)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Key words", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text(
                    text = if (keyWordCount > 0) "$keyWordCount key word${if (keyWordCount > 1) "s" else ""} marked" else "Auto rule-based (or tap word to mark)",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
            if (keyWordCount > 0) {
                TextButton(
                    onClick = {
                        clip.words.forEachIndexed { i, w ->
                            if (w.style?.isKey == true) viewModel.toggleWordKey(clip.id, i)
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("Clear All", fontSize = 11.sp, color = Accent)
                }
            }
        }

        // Transcript Export & Re-transcribe Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { viewModel.exportClipSrt(clip.id) },
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f).height(42.dp).testTag("studio_export_srt_button")
            ) {
                Icon(Icons.Default.Subtitles, contentDescription = null, tint = Accent, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Export SRT", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary, maxLines = 1)
            }
            OutlinedButton(
                onClick = { viewModel.copyClipTranscript(clip.id) },
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f).height(42.dp).testTag("studio_copy_transcript_button")
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Accent, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copy", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary, maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    viewModel.clearClipTranscriptionError()
                    viewModel.requestTranscriptionChooser(
                        MainViewModel.PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP,
                        clip.id
                    )
                },
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.weight(1f).height(42.dp).testTag("studio_retranscribe_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, tint = Accent, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Re-transcribe", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary, maxLines = 1)
            }
        }

        val visibleWords = remember(clip.words) {
            clip.words.mapIndexedNotNull { idx, w -> if (!w.outsideClip) idx to w else null }
        }

        // Selection action row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Words (${visibleWords.size})", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { viewModel.selectAllWords(clip.words.size) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("All", fontSize = 12.sp, color = Accent)
                }
                if (selectedIndices.isNotEmpty()) {
                    TextButton(onClick = { viewModel.selectSimilarWords(clip.id) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("Similar", fontSize = 12.sp, color = Accent)
                    }
                    TextButton(onClick = { viewModel.clearWordSelection() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("Clear", fontSize = 12.sp, color = TextSecondary)
                    }
                }
            }
        }

        // Word Chips Flow (hide ±3s outsideClip context words from caption chip editor)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            visibleWords.forEach { (idx, word) ->
                val isSel = selectedIndices.contains(idx)
                val isKey = word.style?.isKey == true
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSel) Accent else Raised)
                        .then(
                            if (isKey) Modifier.border(1.5.dp, Color(0xFFFFD400), RoundedCornerShape(8.dp))
                            else Modifier
                        )
                        .clickable { viewModel.selectWord(idx) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = word.text,
                            fontSize = 13.sp,
                            color = if (isSel) OnAccent else TextPrimary,
                            fontWeight = if (isSel || isKey) FontWeight.Bold else FontWeight.Normal
                        )
                        if (isKey) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(if (isSel) OnAccent else Color(0xFFFFD400))
                            )
                        }
                    }
                }
            }
        }

        // Actions toolbar if words are selected
        if (selectedIndices.isNotEmpty()) {
            val singleIdx = if (selectedIndices.size == 1) selectedIndices.first() else null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (singleIdx != null) {
                    val isKey = clip.words.getOrNull(singleIdx)?.style?.isKey == true
                    Button(
                        onClick = { viewModel.toggleWordKey(clip.id, singleIdx) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isKey) Color(0xFFFFD400) else Raised,
                            contentColor = if (isKey) Ground else TextPrimary
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(if (isKey) "Key Word ✓" else "Key Word", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = {
                            val w = clip.words.getOrNull(singleIdx) ?: return@Button
                            editingWordIndex = singleIdx
                            editingWordText = w.text
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("Edit", fontSize = 12.sp)
                    }
                }
                Button(
                    onClick = { viewModel.deleteSelectedWords(clip.id) },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = Color.White),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("Delete", fontSize = 12.sp)
                }
            }

            // Per-word entry animation & speed controls for selected words
            val firstSelectedStyle = clip.words.getOrNull(selectedIndices.first())?.style
            val currentWordAnim = firstSelectedStyle?.entryAnimation ?: com.example.domain.model.EntryAnimation.NONE
            val currentWordSpeed = firstSelectedStyle?.animationSpeed ?: AnimationSpeed.NORMAL

            Text("Selected Word Animation", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val wordAnims = listOf(
                    com.example.domain.model.EntryAnimation.NONE to "None",
                    com.example.domain.model.EntryAnimation.POP_IN to "Pop",
                    com.example.domain.model.EntryAnimation.BOUNCE to "Bounce",
                    com.example.domain.model.EntryAnimation.SHAKE to "Shake",
                    com.example.domain.model.EntryAnimation.FADE to "Fade",
                    com.example.domain.model.EntryAnimation.SLIDE_UP to "Slide",
                    com.example.domain.model.EntryAnimation.ZOOM_IN to "Zoom"
                )
                items(wordAnims) { (anim, label) ->
                    val isSel = currentWordAnim == anim
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSel) Raised else Ground)
                            .then(if (isSel) Modifier.border(1.dp, Accent, RoundedCornerShape(6.dp)) else Modifier)
                            .clickable {
                                viewModel.applyStyleToSelectedWords(clip.id) { current ->
                                    (current ?: WordStyle()).copy(entryAnimation = anim)
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                            .testTag("studio_word_style_anim_${anim.name.lowercase()}")
                    ) {
                        Text(label, fontSize = 11.sp, color = if (isSel) Accent else TextPrimary, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AnimationSpeed.entries.forEach { spd ->
                    val isSel = currentWordSpeed == spd
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSel) Raised else Ground)
                            .then(if (isSel) Modifier.border(1.dp, Accent, RoundedCornerShape(6.dp)) else Modifier)
                            .clickable {
                                viewModel.applyStyleToSelectedWords(clip.id) { current ->
                                    (current ?: WordStyle()).copy(animationSpeed = spd)
                                }
                            }
                            .padding(vertical = 5.dp)
                            .testTag("studio_word_style_speed_${spd.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(spd.label, fontSize = 11.sp, color = if (isSel) Accent else TextPrimary, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
    }

    editingWordIndex?.let { idx ->
        AlertDialog(
            onDismissRequest = { editingWordIndex = null },
            title = { Text("Edit Word", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = editingWordText,
                    onValueChange = { editingWordText = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = Raised
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val originalWord = clip.words.getOrNull(idx)?.text ?: ""
                    TextButton(onClick = {
                        viewModel.replaceAllWordOccurrences(originalWord, editingWordText, clip.id)
                        viewModel.updateWordText(clip.id, idx, editingWordText)
                        editingWordIndex = null
                    }) {
                        Text("Fix everywhere", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = {
                            viewModel.updateWordText(clip.id, idx, editingWordText)
                            editingWordIndex = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Save")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { editingWordIndex = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }
}

// -------------------------------------------------------------
// TAB 8: ZOOM
// -------------------------------------------------------------
@Composable
private fun StudioZoomTab(
    clip: Clip,
    softCapScale: Float,
    selectedMomentId: String?,
    onSelectMoment: (String) -> Unit,
    viewModel: MainViewModel
) {
    val activeMoment = clip.zoomMoments.find { it.id == selectedMomentId } ?: clip.zoomMoments.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Zoom Moments (${clip.zoomMoments.size}) · Cap ${String.format(Locale.US, "%.1fx", softCapScale)}",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Button(
                onClick = { viewModel.addMomentAtPlayhead(clip.id) },
                colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = Accent),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add at playhead", fontSize = 12.sp)
            }
        }

        if (activeMoment != null) {
            val effectiveCap = maxOf(com.example.domain.zoom.AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE, softCapScale)
            val isZoomOutType = activeMoment.type == com.example.domain.model.ZoomType.ZOOM_OUT ||
                activeMoment.type == com.example.domain.model.ZoomType.PULL_BACK
            val activeScaleValue = if (isZoomOutType) activeMoment.fromScale else activeMoment.toScale
            val clampedScale = activeScaleValue.coerceIn(com.example.domain.zoom.AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE, effectiveCap)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DesignSystemSlider(
                    label = "Strength (${activeMoment.type.label})",
                    value = clampedScale,
                    onValueChange = { scale ->
                        viewModel.updateMomentScale(clip.id, activeMoment.id, scale)
                    },
                    valueRange = com.example.domain.zoom.AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE..maxOf(1.125f, effectiveCap),
                    valueText = "${String.format(Locale.US, "%.2fx", clampedScale)} · cap ${String.format(Locale.US, "%.1fx", effectiveCap)}"
                )
                if (softCapScale < com.example.domain.zoom.AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE || activeScaleValue >= effectiveCap - 0.01f) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Raised)
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("zoom_cap_info"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (softCapScale < com.example.domain.zoom.AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE) {
                                "Zooming at current framing reduces sharpness — switch to Fit Blur or Split for sharper zoom"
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

        clip.zoomMoments.forEach { m ->
            val isSel = m.id == activeMoment?.id
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Raised)
                    .then(if (isSel) Modifier.border(1.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                    .clickable {
                        onSelectMoment(m.id)
                        viewModel.clipPlayer.seekTo(clip.startMs + m.startMs)
                    }
                    .padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("${m.type.label} (${String.format(Locale.US, "%.2fx", m.toScale)})", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (isSel) Accent else TextPrimary)
                    Text("at ${TimeUtil.formatMs(m.startMs)} (${m.durationMs}ms)", fontSize = 12.sp, color = TextSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Switch(
                        checked = m.enabled,
                        onCheckedChange = { viewModel.toggleMomentEnabled(clip.id, m.id) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Ground, checkedTrackColor = Accent, uncheckedThumbColor = TextSecondary, uncheckedTrackColor = Ground),
                        modifier = Modifier.size(24.dp)
                    )
                    IconButton(onClick = { viewModel.deleteMoment(clip.id, m.id) }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = ErrorRed, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------
// HELPER: COLOR SWATCHES ROW (12 colors)
// -------------------------------------------------------------
@Composable
private fun ColorSwatchesRow(
    label: String,
    selectedColor: Long,
    onSelect: (Long) -> Unit
) {
    val swatches = listOf(
        0xFF5BE49BL, 0xFFFFFFFFL, 0xFF000000L, 0xFF3B82F6L,
        0xFFFACC15L, 0xFFEF4444L, 0xFFA855F7L, 0xFFEC4899L,
        0xFFF97316L, 0xFF14B8A6L, 0xFF6366F1L, 0xFF84CC16L
    )

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 13.sp, color = TextSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(swatches) { col ->
                val isSel = selectedColor == col
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color(col))
                        .then(if (isSel) Modifier.border(2.dp, Accent, CircleShape) else Modifier.border(0.5.dp, Raised, CircleShape))
                        .clickable { onSelect(col) }
                )
            }
        }
    }
}

// -------------------------------------------------------------
// TAB 8: TEXT CARDS
// -------------------------------------------------------------
@Composable
private fun StudioCardsTab(
    clip: Clip,
    relativePlayheadMs: Long,
    viewModel: MainViewModel
) {
    var editingCard by remember { mutableStateOf<TextCard?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Text Cards (${clip.textCards.size})",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = { viewModel.planTextCards(clip.id) },
                    colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Re-plan", fontSize = 12.sp)
                }

                Button(
                    onClick = {
                        val newCard = TextCard(
                            id = "card_${System.currentTimeMillis()}",
                            startMs = relativePlayheadMs.coerceAtLeast(0L),
                            durationMs = 1500L,
                            text = "KEY MOMENT",
                            style = TextCardStyle.RED,
                            enabled = true,
                            auto = false
                        )
                        viewModel.addTextCard(clip.id, newCard)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = Accent),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("+ At playhead", fontSize = 12.sp)
                }
            }
        }

        if (clip.textCards.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised)
                    .padding(14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No text cards yet. Tap '+ At playhead' or 'Re-plan' to generate full-screen emphasis cards.",
                    fontSize = 12.sp,
                    color = TextSecondary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        } else {
            clip.textCards.forEach { card ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Raised)
                        .clickable { viewModel.clipPlayer.seekTo(clip.startMs + card.startMs) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val (styleBg, styleFg) = when (card.style) {
                                TextCardStyle.RED -> Color(0xFFE21B1B) to Color.White
                                TextCardStyle.BLACK -> Color.Black to Color.White
                                TextCardStyle.BRAND -> Accent to Ground
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(styleBg)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(card.style.name, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = styleFg)
                            }
                            Text(
                                text = "${TimeUtil.formatMs(card.startMs)} (${card.durationMs}ms)",
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                            if (card.auto) {
                                Text("AUTO", fontSize = 10.sp, color = TextSecondary.copy(alpha = 0.6f))
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = card.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Switch(
                            checked = card.enabled,
                            onCheckedChange = { viewModel.toggleTextCard(clip.id, card.id) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Ground,
                                checkedTrackColor = Accent,
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = Ground
                            ),
                            modifier = Modifier.size(24.dp)
                        )
                        IconButton(
                            onClick = { editingCard = card },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit", tint = TextPrimary, modifier = Modifier.size(15.dp))
                        }
                        IconButton(
                            onClick = { viewModel.duplicateTextCard(clip.id, card.id) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Duplicate", tint = TextSecondary, modifier = Modifier.size(15.dp))
                        }
                        IconButton(
                            onClick = { viewModel.deleteTextCard(clip.id, card.id) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = ErrorRed, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        }
    }

    editingCard?.let { card ->
        var cardText by remember(card.id) { mutableStateOf(card.text) }
        var cardStyle by remember(card.id) { mutableStateOf(card.style) }
        var cardDuration by remember(card.id) { mutableFloatStateOf(card.durationMs.toFloat()) }

        AlertDialog(
            onDismissRequest = { editingCard = null },
            title = { Text("Edit Text Card", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = cardText,
                        onValueChange = { cardText = it },
                        label = { Text("Card Text", fontSize = 12.sp) },
                        singleLine = false,
                        maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = Raised
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Card Style", fontSize = 12.sp, color = TextSecondary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(TextCardStyle.RED, TextCardStyle.BLACK, TextCardStyle.BRAND).forEach { st ->
                            val isSel = cardStyle == st
                            val (bg, fg) = when (st) {
                                TextCardStyle.RED -> Color(0xFFE21B1B) to Color.White
                                TextCardStyle.BLACK -> Color.Black to Color.White
                                TextCardStyle.BRAND -> Accent to Ground
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(bg)
                                    .then(if (isSel) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier)
                                    .clickable { cardStyle = st }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(st.name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = fg)
                            }
                        }
                    }

                    DesignSystemSlider(
                        label = "Duration",
                        value = cardDuration,
                        onValueChange = { cardDuration = it },
                        valueRange = 800f..3500f,
                        valueText = "${cardDuration.toInt()} ms"
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateTextCard(
                            clip.id,
                            card.copy(
                                text = cardText.trim(),
                                style = cardStyle,
                                durationMs = cardDuration.toLong(),
                                auto = false
                            )
                        )
                        editingCard = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingCard = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }
}

