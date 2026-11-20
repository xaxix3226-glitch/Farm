package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.widthIn
import com.example.domain.model.ZoomState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.rememberModalBottomSheetState
import com.example.domain.layout.SharpnessMeter
import com.example.domain.layout.SharpnessTipAction
import com.example.domain.model.Background
import com.example.domain.model.Layout
import com.example.domain.model.VideoWindow
import com.example.ui.components.FontPickerBottomSheet
import com.example.ui.components.SharpnessBadge
import com.example.ui.components.SyncStrip
import com.example.util.FontRepository
import java.util.Locale
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.model.AnimationSpeed
import com.example.domain.model.AspectRatio
import com.example.domain.model.CaptionSettings
import com.example.domain.model.Clip
import com.example.domain.model.DisplayMode
import com.example.domain.model.EntryAnimation
import com.example.domain.model.Word
import com.example.domain.model.WordStyle
import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomType
import com.example.domain.model.isUpToDate
import com.example.domain.zoom.ZoomMath
import com.example.ui.MainViewModel
import com.example.ui.components.TranscriptionSettingsSheet
import com.example.ui.components.VideoPlayerView
import com.example.ui.components.ZoomStrip
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.BackgroundDark
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceHighlight
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.util.TimeUtil

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun FixEditorScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val job by viewModel.currentJob.collectAsState()
    val currentJob = job ?: return

    val activeClipId = currentJob.reviewActiveClipId ?: return
    val clip = currentJob.clips.find { it.id == activeClipId } ?: return

    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()

    val canUndo by viewModel.canUndo.collectAsState()
    val canRedo by viewModel.canRedo.collectAsState()
    val isUpdating by viewModel.isUpdatingSingleClip.collectAsState()

    val selectedWordIndices by viewModel.selectedWordIndices.collectAsState()
    val copiedStyle by viewModel.copiedWordStyle.collectAsState()
    val clipTranscriptionState by viewModel.clipTranscriptionState.collectAsState()
    val pendingTranscriptionRequest by viewModel.pendingTranscriptionRequest.collectAsState()
    val networkStatus by viewModel.networkStatus.collectAsState()
    val micDictationState by viewModel.micDictationState.collectAsState()

    val initialTab by viewModel.fixEditorInitialTab.collectAsState()
    var isPreviewZoomEnabled by remember { mutableStateOf(true) }
    var activeFixTab by remember(initialTab) { mutableIntStateOf(initialTab) } // 0: Captions, 1: Zoom
    var activeCaptionSubTab by remember { mutableIntStateOf(0) } // 0: Words, 1: Style & Placement

    var editingWordIndex by remember { mutableStateOf<Int?>(null) }
    var editingWordText by remember { mutableStateOf("") }
    var showReplanConfirmDialog by remember { mutableStateOf(false) }

    val isUpToDate = clip.isUpToDate(currentJob.settings)
    val clipDurationMs = clip.endMs - clip.startMs
    val relativePlayheadMs = (currentPositionMs - clip.startMs).coerceIn(0L, clipDurationMs)
    val activeLayout = clip.layoutOverride ?: currentJob.settings.layout
    val outDims = remember(currentJob.settings.resolution, currentJob.settings.aspect) {
        SharpnessMeter.outputDimensions(currentJob.settings.resolution, currentJob.settings.aspect)
    }
    val softCapScale = remember(activeLayout, currentJob.sourceWidth, currentJob.sourceHeight, outDims) {
        SharpnessMeter.softZoomCapScale(activeLayout, currentJob.sourceWidth, currentJob.sourceHeight, outDims.first, outDims.second)
    }
    val sharpness = remember(activeLayout, clip.zoomMoments, currentJob.sourceWidth, currentJob.sourceHeight, outDims) {
        SharpnessMeter.assess(activeLayout, clip.zoomMoments, currentJob.sourceWidth, currentJob.sourceHeight, outDims.first, outDims.second)
    }

    BackHandler {
        viewModel.closeFixEditor()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(BackgroundDark)
    ) {
        val screenHeight = maxHeight
        val panelMaxHeight = screenHeight * 0.38f

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // TOP BAR
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { viewModel.closeFixEditor() },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Close",
                            tint = TextPrimary
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Fix: ${clip.title}",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 140.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            if (!isUpToDate) {
                                Box(
                                    modifier = Modifier
                                        .background(AccentYellow, RoundedCornerShape(4.dp))
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                ) {
                                    Text("Out of date", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                                }
                            }
                        }
                    }
                }

                // UNDO / REDO / DISCARD / UPDATE ACTIONS
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Undo
                    IconButton(
                        onClick = { viewModel.undo(clip.id) },
                        enabled = canUndo,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Undo",
                            tint = if (canUndo) TextPrimary else TextTertiary
                        )
                    }

                    // Redo
                    IconButton(
                        onClick = { viewModel.redo(clip.id) },
                        enabled = canRedo,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Redo,
                            contentDescription = "Redo",
                            tint = if (canRedo) TextPrimary else TextTertiary
                        )
                    }

                    // Discard changes
                    if (!isUpToDate && clip.lastRenderedSnapshotJson != null) {
                        TextButton(
                            onClick = { viewModel.discardClipChanges(clip.id) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("Discard", fontSize = 11.sp, color = TextTertiary)
                        }
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    // UPDATE VIDEO BUTTON
                    Button(
                        onClick = { viewModel.updateSingleClipVideo(clip.id) },
                        enabled = !isUpdating,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentYellow,
                            contentColor = Color.Black,
                            disabledContainerColor = SurfaceHighlight
                        ),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .height(32.dp)
                            .testTag("update_single_video_button")
                    ) {
                        if (isUpdating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = Color.Black
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Rendering...", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = Color.Black
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Update video", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // LIVE PREVIEW ON TOP
            val previewAspect = currentJob.settings.aspect.ratio

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(previewAspect)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black)
                        .border(1.dp, DividerColor, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    // Single-resample GL shader handles layout + zoom on ExoPlayer
                    VideoPlayerView(
                        exoPlayer = viewModel.clipPlayer.exoPlayer,
                        isPlaying = isPlaying,
                        onTogglePlayPause = { viewModel.clipPlayer.togglePlayPause() },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Captions Layer with shared drawCaptions & word selection highlight
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures {
                                    if (isPlaying) viewModel.clipPlayer.pause() else viewModel.clipPlayer.play()
                                }
                            }
                    ) {
                        val canvasW = size.width.toInt()
                        val canvasH = size.height.toInt()
                        if (currentJob.settings.captionSettings.enabled && canvasW > 0 && canvasH > 0) {
                            val template = BuiltInTemplates.getById(currentJob.settings.captionSettings.templateId)
                            CaptionRenderer.drawCaptions(
                                context = context,
                                canvas = drawContext.canvas.nativeCanvas,
                                words = clip.words,
                                template = template,
                                settings = currentJob.settings.captionSettings,
                                timeMs = relativePlayheadMs,
                                frameW = canvasW,
                                frameH = canvasH,
                                selectedWordIndices = selectedWordIndices,
                                manualBreaks = clip.manualBreaks
                            )
                        }
                    }

                    // FLOATING ZOOM TOGGLE PILL (Top Right)
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isPreviewZoomEnabled) AccentYellow else Color(0x99000000))
                            .clickable {
                                val next = !isPreviewZoomEnabled
                                isPreviewZoomEnabled = next
                                viewModel.applyCurrentLayoutEffect(overrideZoomEnabled = next)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.ZoomIn,
                                contentDescription = null,
                                tint = if (isPreviewZoomEnabled) Color.Black else Color.White,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = if (isPreviewZoomEnabled) "Zoom ON" else "Zoom OFF",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isPreviewZoomEnabled) Color.Black else Color.White
                            )
                        }
                    }

                    // FLOATING PLAY/PAUSE (Bottom Left)
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x99000000))
                            .clickable {
                                if (isPlaying) viewModel.clipPlayer.pause() else viewModel.clipPlayer.play()
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = TimeUtil.formatDuration(relativePlayheadMs),
                                fontSize = 10.sp,
                                color = Color.White
                            )
                        }
                    }
                }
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
                    viewModel.resetClipLayoutToDefault(clip.id)
                    viewModel.updateSettings(currentJob.settings.copy(layout = targetLayout))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
            )

            // BOTTOM PANEL (Height <= 38%)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(panelMaxHeight)
                    .background(SurfaceDark, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .border(1.dp, DividerColor, RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            ) {
                // TABS: Captions vs Zoom
                TabRow(
                    selectedTabIndex = activeFixTab,
                    containerColor = SurfaceDark,
                    contentColor = AccentYellow,
                    indicator = { tabPositions ->
                        TabRowDefaults.SecondaryIndicator(
                            Modifier.tabIndicatorOffset(tabPositions[activeFixTab]),
                            color = AccentYellow
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(36.dp)
                ) {
                    Tab(
                        selected = activeFixTab == 0,
                        onClick = { activeFixTab = 0 },
                        text = { Text("Captions", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    )
                    Tab(
                        selected = activeFixTab == 1,
                        onClick = { activeFixTab = 1 },
                        text = { Text("Zoom", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    )
                }

                // TAB CONTENT
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    if (activeFixTab == 0) {
                        FixCaptionsPanel(
                            clip = clip,
                            viewModel = viewModel,
                            relativePlayheadMs = relativePlayheadMs,
                            selectedWordIndices = selectedWordIndices,
                            copiedStyle = copiedStyle,
                            activeSubTab = activeCaptionSubTab,
                            onSubTabChange = { activeCaptionSubTab = it },
                            onEditWord = { index, text ->
                                editingWordIndex = index
                                editingWordText = text
                            }
                        )
                    } else {
                        FixZoomPanel(
                            clip = clip,
                            softCapScale = softCapScale,
                            viewModel = viewModel,
                            relativePlayheadMs = relativePlayheadMs,
                            onReplanClick = { showReplanConfirmDialog = true }
                        )
                    }
                }
            }
        }
    }

    // EDIT WORD DIALOG
    editingWordIndex?.let { index ->
        AlertDialog(
            onDismissRequest = { editingWordIndex = null },
            title = { Text("Edit Word", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = editingWordText,
                    onValueChange = { editingWordText = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = AccentYellow,
                        unfocusedBorderColor = DividerColor
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val originalWord = clip.words.getOrNull(index)?.text ?: ""
                    TextButton(
                        onClick = {
                            viewModel.replaceAllWordOccurrences(originalWord, editingWordText, clip.id)
                            viewModel.updateWordText(clip.id, index, editingWordText)
                            editingWordIndex = null
                        }
                    ) {
                        Text("Fix everywhere", color = AccentYellow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = {
                            viewModel.updateWordText(clip.id, index, editingWordText)
                            editingWordIndex = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentYellow, contentColor = Color.Black)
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
            containerColor = SurfaceDark
        )
    }

    // REPLAN AUTO MOMENTS CONFIRMATION DIALOG
    if (showReplanConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showReplanConfirmDialog = false },
            title = { Text("Re-plan Auto Moments?", color = TextPrimary) },
            text = {
                Text(
                    "This will recalculate auto zoom moments based on caption words. Any manual moments you created will be preserved.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.replanAutoZoomMoments(clip.id)
                        showReplanConfirmDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentYellow, contentColor = Color.Black)
                ) {
                    Text("Re-plan")
                }
            },
            dismissButton = {
                TextButton(onClick = { showReplanConfirmDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = SurfaceDark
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

// -----------------------------------------------------------------------------
// CAPTIONS PANEL (WORDS & STYLES)
// -----------------------------------------------------------------------------
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun FixCaptionsPanel(
    clip: Clip,
    viewModel: MainViewModel,
    relativePlayheadMs: Long,
    selectedWordIndices: Set<Int>,
    copiedStyle: WordStyle?,
    activeSubTab: Int,
    onSubTabChange: (Int) -> Unit,
    onEditWord: (Int, String) -> Unit
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
    ) {
        // Sub-tabs: Words vs Style & Placement
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .background(SurfaceVariantDark, RoundedCornerShape(12.dp))
                    .padding(2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (activeSubTab == 0) AccentYellow else Color.Transparent)
                        .clickable { onSubTabChange(0) }
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(
                        "Words (${clip.words.size})",
                        fontSize = 11.sp,
                        fontWeight = if (activeSubTab == 0) FontWeight.Bold else FontWeight.Normal,
                        color = if (activeSubTab == 0) Color.Black else TextSecondary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (activeSubTab == 1) AccentYellow else Color.Transparent)
                        .clickable { onSubTabChange(1) }
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(
                        "Style & Placement",
                        fontSize = 11.sp,
                        fontWeight = if (activeSubTab == 1) FontWeight.Bold else FontWeight.Normal,
                        color = if (activeSubTab == 1) Color.Black else TextSecondary
                    )
                }
            }

            // Word Selection & Re-transcribe Actions
            if (activeSubTab == 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            viewModel.clearClipTranscriptionError()
                            viewModel.requestTranscriptionChooser(
                                MainViewModel.PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP,
                                clip.id
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(26.dp).testTag("fix_retranscribe_button")
                    ) {
                        Text("Re-transcribe", fontSize = 10.sp, color = AccentYellow, fontWeight = FontWeight.Bold)
                    }
                    TextButton(
                        onClick = { viewModel.selectAllWords(clip.words.size) },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                        modifier = Modifier.height(26.dp)
                    ) {
                        Text("All", fontSize = 10.sp, color = AccentYellow)
                    }
                    if (selectedWordIndices.isNotEmpty()) {
                        TextButton(
                            onClick = { viewModel.selectSimilarWords(clip.id) },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp)
                        ) {
                            Text("Similar", fontSize = 10.sp, color = AccentYellow)
                        }
                        TextButton(
                            onClick = { viewModel.clearWordSelection() },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp)
                        ) {
                            Text("Clear", fontSize = 10.sp, color = TextTertiary)
                        }
                    }
                }
            }
        }

        val txState by viewModel.clipTranscriptionState.collectAsState()
        when (val s = txState) {
            is MainViewModel.ClipTranscriptionState.Running -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfaceVariantDark)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = AccentYellow)
                    Text(
                        text = "Transcribing (${s.modeLabel}) ${(s.progress * 100).toInt()}%",
                        fontSize = 11.sp,
                        color = TextPrimary
                    )
                }
            }
            is MainViewModel.ClipTranscriptionState.Error -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfaceVariantDark)
                        .border(1.dp, ErrorRed.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("fix_transcription_error_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = s.message,
                        fontSize = 11.sp,
                        color = ErrorRed,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { viewModel.transcribeClipById(clip.id, clearTranscriptHash = true) },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentYellow, contentColor = Color.Black),
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp).testTag("fix_transcription_retry_button")
                    ) {
                        Text("Retry", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            else -> Unit
        }

        if (activeSubTab == 0) {
            val clipDurationMs = (clip.endMs - clip.startMs).coerceAtLeast(1L)
            SyncStrip(
                words = clip.words,
                selectedWordIndex = selectedWordIndices.firstOrNull(),
                clipDurationMs = clipDurationMs,
                currentPositionMs = relativePlayheadMs,
                onSelectWord = { idx -> viewModel.selectWord(idx) },
                onRetimeWordStart = { idx, newStart -> viewModel.retimeWordStart(idx, newStart, clip.id) },
                onPlayRange = { start, _ ->
                    viewModel.clipPlayer.seekTo(clip.startMs + start)
                    viewModel.clipPlayer.play()
                },
                modifier = Modifier.padding(bottom = 6.dp)
            )

            // Group Controls on selected word: "Break before this word" and "Join with previous"
            val singleSelectedIdx = if (selectedWordIndices.size == 1) selectedWordIndices.first() else null
            if (singleSelectedIdx != null && singleSelectedIdx in clip.words.indices) {
                val isForcedBreak = singleSelectedIdx in clip.manualBreaks.forcedBreaks
                val isForcedJoin = singleSelectedIdx in clip.manualBreaks.forcedJoins
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(SurfaceHighlight)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Group:",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextSecondary
                    )

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (isForcedBreak) AccentYellow else SurfaceDark)
                            .clickable { viewModel.forceBreakBeforeWord(singleSelectedIdx, clip.id) }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("group_break_before_button")
                    ) {
                        Text(
                            text = if (isForcedBreak) "Break active" else "Break before this word",
                            fontSize = 10.sp,
                            fontWeight = if (isForcedBreak) FontWeight.Bold else FontWeight.Normal,
                            color = if (isForcedBreak) Color.Black else TextPrimary
                        )
                    }

                    if (singleSelectedIdx > 0) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (isForcedJoin) AccentYellow else SurfaceDark)
                                .clickable { viewModel.forceJoinWithPrevious(singleSelectedIdx, clip.id) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("group_join_previous_button")
                        ) {
                            Text(
                                text = if (isForcedJoin) "Join active" else "Join with previous",
                                fontSize = 10.sp,
                                fontWeight = if (isForcedJoin) FontWeight.Bold else FontWeight.Normal,
                                color = if (isForcedJoin) Color.Black else TextPrimary
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }

            // WORDS FLOW
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                clip.words.forEachIndexed { index, word ->
                    val isPlayingNow = relativePlayheadMs in word.startMs..word.endMs
                    val isSelected = selectedWordIndices.contains(index)

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                when {
                                    isSelected -> AccentYellow
                                    isPlayingNow -> SurfaceHighlight
                                    else -> SurfaceVariantDark
                                }
                            )
                            .border(
                                width = 1.dp,
                                color = if (isPlayingNow && !isSelected) AccentYellow else DividerColor,
                                shape = RoundedCornerShape(6.dp)
                            )
                            .combinedClickable(
                                onClick = { viewModel.selectWord(index) },
                                onLongClick = { viewModel.toggleWordSelection(index) }
                            )
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = word.text,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected || isPlayingNow) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) Color.Black else TextPrimary
                        )
                    }
                }
            }

            // WORD ACTION TOOLBAR (When words are selected)
            if (selectedWordIndices.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                WordEditingToolbar(
                    clip = clip,
                    viewModel = viewModel,
                    selectedIndices = selectedWordIndices,
                    copiedStyle = copiedStyle,
                    onEditWord = onEditWord
                )
            }
        } else {
            // STYLE & PLACEMENT SUB-TAB
            StyleAndPlacementControls(clip = clip, viewModel = viewModel)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WordEditingToolbar(
    clip: Clip,
    viewModel: MainViewModel,
    selectedIndices: Set<Int>,
    copiedStyle: WordStyle?,
    onEditWord: (Int, String) -> Unit
) {
    val singleIndex = if (selectedIndices.size == 1) selectedIndices.first() else null
    var showFontPickerSheet by remember { mutableStateOf(false) }
    val fontPickerSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceVariantDark, RoundedCornerShape(8.dp))
            .padding(6.dp)
    ) {
        // Action Chips Row
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (singleIndex != null) {
                item {
                    ActionChip("Edit") {
                        val word = clip.words.getOrNull(singleIndex) ?: return@ActionChip
                        onEditWord(singleIndex, word.text)
                    }
                }
                item {
                    ActionChip("Merge <") {
                        viewModel.mergeWordWithPrevious(clip.id, singleIndex)
                    }
                }
                item {
                    ActionChip("Merge >") {
                        viewModel.mergeWordWithNext(clip.id, singleIndex)
                    }
                }
                item {
                    ActionChip("-50ms") {
                        viewModel.nudgeWordTimings(clip.id, singleIndex, -50L, -50L)
                    }
                }
                item {
                    ActionChip("+50ms") {
                        viewModel.nudgeWordTimings(clip.id, singleIndex, 50L, 50L)
                    }
                }
            }

            item {
                ActionChip("Delete", isDestructive = true) {
                    viewModel.deleteSelectedWords(clip.id)
                }
            }
            item {
                ActionChip("Copy Style") {
                    viewModel.copySelectedWordStyle(clip.id)
                }
            }
            if (copiedStyle != null) {
                item {
                    ActionChip("Paste Style") {
                        viewModel.pasteStyleToSelectedWords(clip.id)
                    }
                }
            }
            item {
                ActionChip("Reset Style") {
                    viewModel.resetSelectedWordsStyle(clip.id)
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // STYLE CONTROLS (Colors, Scale, Styles, Animations)
        Text("Word Style Overrides", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
        Spacer(modifier = Modifier.height(4.dp))

        // 12 COLOR SWATCHES
        val swatches = listOf(
            0xFFFFFFFFL, 0xFFFACC15L, 0xFFEF4444L, 0xFF3B82F6L,
            0xFF10B981L, 0xFFA855F7L, 0xFFF97316L, 0xFF06B6D4L,
            0xFFEC4899L, 0xFF84CC16L, 0xFF6366F1L, 0xFF000000L
        )

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(swatches) { colorLong ->
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .background(Color(colorLong), CircleShape)
                        .border(1.dp, DividerColor, CircleShape)
                        .clickable {
                            viewModel.applyStyleToSelectedWords(clip.id) { current ->
                                (current ?: WordStyle()).copy(textColor = colorLong)
                            }
                        }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // SCALE & FORMATTING ROW
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Quick Scale chips
            listOf(1.0f to "1x", 1.5f to "1.5x", 2.0f to "2x").forEach { (scale, label) ->
                Box(
                    modifier = Modifier
                        .background(SurfaceDark, RoundedCornerShape(6.dp))
                        .clickable {
                            viewModel.applyStyleToSelectedWords(clip.id) { current ->
                                (current ?: WordStyle()).copy(scale = scale)
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(label, fontSize = 10.sp, color = TextPrimary)
                }
            }

            // Bold toggle
            Box(
                modifier = Modifier
                    .background(SurfaceDark, RoundedCornerShape(6.dp))
                    .clickable {
                        viewModel.applyStyleToSelectedWords(clip.id) { current ->
                            val isBold = current?.bold ?: false
                            (current ?: WordStyle()).copy(bold = !isBold)
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Icon(Icons.Default.FormatBold, contentDescription = "Bold", modifier = Modifier.size(14.dp), tint = TextPrimary)
            }

            // Italic toggle
            Box(
                modifier = Modifier
                    .background(SurfaceDark, RoundedCornerShape(6.dp))
                    .clickable {
                        viewModel.applyStyleToSelectedWords(clip.id) { current ->
                            val isItalic = current?.italic ?: false
                            (current ?: WordStyle()).copy(italic = !isItalic)
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Icon(Icons.Default.FormatItalic, contentDescription = "Italic", modifier = Modifier.size(14.dp), tint = TextPrimary)
            }

            // ALL CAPS toggle
            Box(
                modifier = Modifier
                    .background(SurfaceDark, RoundedCornerShape(6.dp))
                    .clickable {
                        viewModel.applyStyleToSelectedWords(clip.id) { current ->
                            val isAllCaps = current?.allCaps ?: false
                            (current ?: WordStyle()).copy(allCaps = !isAllCaps)
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text("AA", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            }

            // Word Font button
            Box(
                modifier = Modifier
                    .background(SurfaceDark, RoundedCornerShape(6.dp))
                    .clickable { showFontPickerSheet = true }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        Icons.Default.FontDownload,
                        contentDescription = "Font",
                        modifier = Modifier.size(13.dp),
                        tint = AccentYellow
                    )
                    Text("Font", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = AccentYellow)
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // ENTRY ANIMATIONS ROW
        val firstSelectedWordStyle = selectedIndices.firstOrNull()?.let { clip.words.getOrNull(it)?.style }
        val selectedWordAnim = firstSelectedWordStyle?.entryAnimation
        val selectedWordSpeed = firstSelectedWordStyle?.animationSpeed ?: AnimationSpeed.NORMAL

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            val anims = listOf(
                null to "None",
                EntryAnimation.POP_IN to "Pop",
                EntryAnimation.BOUNCE to "Bounce",
                EntryAnimation.SHAKE to "Shake",
                EntryAnimation.FADE to "Fade",
                EntryAnimation.SLIDE_UP to "Slide",
                EntryAnimation.ZOOM_IN to "Zoom"
            )
            items(anims) { (anim, label) ->
                val isSel = (selectedWordAnim == anim) || (selectedWordAnim == EntryAnimation.NONE && anim == null)
                Box(
                    modifier = Modifier
                        .background(if (isSel) SurfaceHighlight else SurfaceDark, RoundedCornerShape(6.dp))
                        .then(if (isSel) Modifier.border(1.dp, AccentYellow, RoundedCornerShape(6.dp)) else Modifier)
                        .clickable {
                            viewModel.applyStyleToSelectedWords(clip.id) { current ->
                                (current ?: WordStyle()).copy(entryAnimation = anim ?: EntryAnimation.NONE)
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Text(
                        label,
                        fontSize = 9.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSel) AccentYellow else TextPrimary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // WORD ANIMATION SPEED ROW
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            AnimationSpeed.entries.forEach { spd ->
                val isSel = selectedWordSpeed == spd
                Box(
                    modifier = Modifier
                        .background(if (isSel) SurfaceHighlight else SurfaceDark, RoundedCornerShape(6.dp))
                        .then(if (isSel) Modifier.border(1.dp, AccentYellow, RoundedCornerShape(6.dp)) else Modifier)
                        .clickable {
                            viewModel.applyStyleToSelectedWords(clip.id) { current ->
                                (current ?: WordStyle()).copy(animationSpeed = spd)
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        spd.label,
                        fontSize = 9.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSel) AccentYellow else TextSecondary
                    )
                }
            }
        }

        // Font Picker Bottom Sheet for Words
        if (showFontPickerSheet) {
            val singleWordFont = singleIndex?.let { clip.words.getOrNull(it)?.style?.fontId }
            FontPickerBottomSheet(
                currentFontId = singleWordFont,
                onFontSelected = { fontId ->
                    viewModel.applyStyleToSelectedWords(clip.id) { current ->
                        (current ?: WordStyle()).copy(fontId = fontId)
                    }
                },
                onDismiss = { showFontPickerSheet = false },
                sheetState = fontPickerSheetState
            )
        }
    }
}

@Composable
private fun ActionChip(label: String, isDestructive: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (isDestructive) ErrorRed else SurfaceDark)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = if (isDestructive) Color.White else AccentYellow
        )
    }
}

@Composable
private fun StyleAndPlacementControls(clip: Clip, viewModel: MainViewModel) {
    val job = viewModel.currentJob.collectAsState().value ?: return
    val captionSettings = job.settings.captionSettings

    Column(modifier = Modifier.fillMaxWidth()) {
        Text("Template", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
        Spacer(modifier = Modifier.height(4.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(BuiltInTemplates.TEMPLATES) { template ->
                val isSelected = template.id == captionSettings.templateId
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) AccentYellow else SurfaceVariantDark)
                        .clickable {
                            viewModel.updateCaptionSettings { it.copy(templateId = template.id) }
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        template.name,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected) Color.Black else TextPrimary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // SIZE SCALE SLIDER
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Font Size Scale", fontSize = 11.sp, color = TextSecondary)
            Text(String.format("%.1fx", captionSettings.sizeScale), fontSize = 11.sp, color = AccentYellow, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = captionSettings.sizeScale,
            onValueChange = { scale ->
                viewModel.updateCaptionSettings { it.copy(sizeScale = scale) }
            },
            valueRange = 0.7f..1.5f,
            colors = SliderDefaults.colors(thumbColor = AccentYellow, activeTrackColor = AccentYellow)
        )
    }
}

// -----------------------------------------------------------------------------
// ZOOM PANEL (MOMENTS, PLAYHEAD ADD, SLIDERS)
// -----------------------------------------------------------------------------
@Composable
private fun FixZoomPanel(
    clip: Clip,
    softCapScale: Float,
    viewModel: MainViewModel,
    relativePlayheadMs: Long,
    onReplanClick: () -> Unit
) {
    val selectedMomentId by viewModel.selectedZoomMomentId.collectAsState()
    val moments = clip.zoomMoments
    val activeMoment = moments.find { it.id == selectedMomentId } ?: moments.firstOrNull()
    val clipDurationMs = (clip.endMs - clip.startMs).coerceAtLeast(1L)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 1. ZOOM STRIP (56 dp)
        ZoomStrip(
            moments = moments,
            clipDurationMs = clipDurationMs,
            playheadMsProvider = { relativePlayheadMs },
            selectedMomentId = activeMoment?.id,
            softCapScale = softCapScale,
            onMomentClick = { moment ->
                viewModel.selectZoomMoment(moment.id)
                viewModel.clipPlayer.seekTo(clip.startMs + moment.startMs)
            },
            onSeek = { seekRelMs ->
                viewModel.clipPlayer.seekTo(clip.startMs + seekRelMs)
            },
            modifier = Modifier.fillMaxWidth()
        )

        // 2. QUICK ACTIONS ROW: "Add zoom here" + "Re-plan auto"
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = { viewModel.addManualZoomMomentAtPlayhead(clip.id) },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentYellow, contentColor = Color.Black),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(30.dp)
                        .testTag("fix_zoom_add_playhead_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(13.dp), tint = Color.Black)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add zoom here", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onReplanClick,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("Re-plan auto", fontSize = 10.sp, color = TextSecondary)
                }

                OutlinedButton(
                    onClick = { viewModel.resetAllZooms(clip.id) },
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.height(30.dp).testTag("fix_zoom_reset_all_button")
                ) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(12.dp), tint = AccentYellow)
                    Spacer(Modifier.width(3.dp))
                    Text("Reset All", fontSize = 10.sp, color = AccentYellow, fontWeight = FontWeight.Bold)
                }
            }

            Text(
                text = "${moments.size} moments",
                fontSize = 11.sp,
                color = TextTertiary
            )
        }

        // 3. SELECTED MOMENT EDITOR PANEL (at most 38% screen height)
        if (activeMoment != null) {
            Card(
                shape = RoundedCornerShape(10.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
                border = androidx.compose.foundation.BorderStroke(1.dp, DividerColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("fix_zoom_moment_panel")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // REPLACE TYPE CHIPS ROW
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Type:", fontSize = 10.sp, color = TextSecondary, fontWeight = FontWeight.SemiBold)
                        ZoomType.entries.forEach { type ->
                            val isSelected = activeMoment.type == type
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isSelected) AccentYellow else SurfaceDark)
                                    .clickable {
                                        viewModel.replaceMomentType(clip.id, activeMoment.id, type)
                                    }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = type.label,
                                    fontSize = 10.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) Color.Black else TextPrimary
                                )
                            }
                        }
                    }

                    // STRENGTH SLIDER (enforces 1.12x visible floor; warns if below softCap)
                    val effectiveCap = maxOf(com.example.domain.zoom.AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE, softCapScale)
                    val isZoomOutType = activeMoment.type == ZoomType.ZOOM_OUT || activeMoment.type == ZoomType.PULL_BACK
                    val activeScaleValue = if (isZoomOutType) activeMoment.fromScale else activeMoment.toScale
                    val clampedScale = activeScaleValue.coerceIn(com.example.domain.zoom.AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE, effectiveCap)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Strength", fontSize = 10.sp, color = TextSecondary)
                        Text(
                            text = "${String.format(Locale.US, "%.2fx", clampedScale)} · cap ${String.format(Locale.US, "%.1fx", effectiveCap)}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentYellow
                        )
                    }
                    Slider(
                        value = clampedScale,
                        onValueChange = {
                            viewModel.updateMomentScale(clip.id, activeMoment.id, it)
                        },
                        valueRange = com.example.domain.zoom.AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE..maxOf(1.125f, effectiveCap),
                        colors = SliderDefaults.colors(thumbColor = AccentYellow, activeTrackColor = AccentYellow),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(20.dp)
                    )
                    if (softCapScale < com.example.domain.zoom.AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE || activeScaleValue >= effectiveCap - 0.01f) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceDark)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("zoom_cap_info"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (softCapScale < com.example.domain.zoom.AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE) {
                                    "Zooming stretches pixels beyond crisp limits — switch to Fit Blur or Split for sharper zoom"
                                } else {
                                    "Capped at ${String.format(Locale.US, "%.1fx", effectiveCap)} to stay sharp"
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextSecondary
                            )
                        }
                    }

                    // DURATION SLIDER (0.2s to 6.0s)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Duration", fontSize = 10.sp, color = TextSecondary)
                        Text(String.format("%.1fs", activeMoment.durationMs / 1000f), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    }
                    Slider(
                        value = activeMoment.durationMs.toFloat(),
                        onValueChange = {
                            viewModel.updateMomentDuration(clip.id, activeMoment.id, it.toLong())
                        },
                        valueRange = 200f..6000f,
                        colors = SliderDefaults.colors(thumbColor = AccentYellow, activeTrackColor = AccentYellow),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(20.dp)
                    )

                    // ACTIONS: Remove & Duplicate
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                viewModel.duplicateMoment(clip.id, activeMoment.id)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp), tint = TextSecondary)
                            Spacer(Modifier.width(3.dp))
                            Text("Duplicate", fontSize = 10.sp, color = TextSecondary)
                        }

                        Spacer(Modifier.width(6.dp))

                        TextButton(
                            onClick = {
                                viewModel.deleteMoment(clip.id, activeMoment.id)
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(13.dp), tint = ErrorRed)
                            Spacer(Modifier.width(3.dp))
                            Text("Remove", fontSize = 10.sp, color = ErrorRed)
                        }
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceVariantDark),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No zoom moments. Tap 'Add zoom here' or 'Re-plan auto'.",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
        }
    }
}
