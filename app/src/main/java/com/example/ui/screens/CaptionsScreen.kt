package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.caption.CaptionSafeZones
import com.example.domain.caption.HookTitleRenderer
import com.example.domain.model.AspectRatio
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.Layout
import com.example.domain.model.TranscriptionMode
import com.example.domain.transcription.PauseDetector
import com.example.ui.MainViewModel
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.CaptionsStatusBanner
import com.example.ui.components.EditWordsSheet
import com.example.ui.components.FullColorPickerDialog
import com.example.ui.components.LayoutPreviewFrame
import com.example.ui.components.TranscriptionSettingsSheet
import com.example.ui.screens.captions.AllFontsHalfSheet
import com.example.ui.screens.captions.ColorSlotSelection
import com.example.ui.screens.captions.FontTabContent
import com.example.ui.screens.captions.HighlightTabContent
import com.example.ui.screens.captions.TemplatesTabStripContent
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
import com.example.util.FontRepository
import com.example.util.NetworkStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Part 3 Captions Screen:
 * - Compact header bar: Captions on/off + Apply to all clips + Engine pill
 * - Live video preview occupying >= 54% of the screen height with direct drag & pinch gestures
 * - 3-tab panel below: Templates | Font | Highlight
 * - Draggable "All fonts" half-sheet capped <= 45% height so preview remains visible
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptionsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val job by viewModel.currentJob.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()
    val downloadedModelIds by viewModel.whisperModelManager.downloadedModelIds.collectAsState()
    val networkStatus by viewModel.networkStatus.collectAsState()
    val micDictationState by viewModel.micDictationState.collectAsState()
    val clipTranscriptionState by viewModel.clipTranscriptionState.collectAsState()
    val clipTranscriptionStatuses by viewModel.clipTranscriptionStatuses.collectAsState()
    val pendingTranscriptionRequest by viewModel.pendingTranscriptionRequest.collectAsState()
    val pendingRegenerateClipId by viewModel.pendingRegenerateConfirmationClipId.collectAsState()
    val transcriptionKeyStatus by viewModel.transcriptionKeyStatus.collectAsState()
    val fontWarnings by FontRepository.activeFontWarnings.collectAsState()
    val brandColors by viewModel.brandColors.collectAsState()
    val captionCustomNotice by viewModel.captionCustomNotice.collectAsState()
    val applyAllConfirmCount by viewModel.applyAllConfirmCount.collectAsState()
    val pendingModeSwitchTarget by viewModel.pendingModeSwitchTarget.collectAsState()
    val canUndoPauseCuts by viewModel.canUndoPauseCuts.collectAsState()
    val lastAppliedPauseCutCount by viewModel.lastAppliedPauseCutCount.collectAsState()
    val isColorHoldToCompare by viewModel.isColorHoldToCompare.collectAsState()

    val currentJob = job ?: return
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId }
        ?: currentJob.clips.firstOrNull()
        ?: return
    val settings = currentJob.settings.captionSettings
    val activeOverrides = activeClip.captionStyleOverrides
        ?: currentJob.captionStyleOverrides
        ?: currentJob.settings.captionStyleOverrides
    val activeLayout = activeClip.layoutOverride ?: currentJob.settings.layout
    val activeColor = if (currentJob.layoutApplyToAllClips) {
        currentJob.settings.colorAdjustments
    } else {
        activeClip.colorOverride ?: currentJob.settings.colorAdjustments
    }
    val activeTemplateId = activeOverrides.templateId ?: settings.templateId
    val activeTemplate = remember(activeTemplateId) { BuiltInTemplates.getById(activeTemplateId) }
    val hasTranscriptionKey = remember(transcriptionKeyStatus, settings.mode) {
        viewModel.hasTranscriptionApiKey()
    }

    val coroutineScope = rememberCoroutineScope()
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var showFontSheet by remember { mutableStateOf(false) }
    var showEditWordsSheet by remember { mutableStateOf(false) }
    val editWordsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var eyedropperSlotTarget by remember { mutableStateOf<ColorSlotSelection?>(null) }
    var eyedropperFallbackWheel by remember { mutableStateOf<ColorSlotSelection?>(null) }
    var isPreviewExpanded by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = isPreviewExpanded) { isPreviewExpanded = false }
    var showTranscriptionSheet by remember { mutableStateOf(false) }
    val transcriptionSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LaunchedEffect(pendingModeSwitchTarget) {
        if (pendingModeSwitchTarget != null) {
            showTranscriptionSheet = false
        }
    }
    var showManualCaptionDialog by remember { mutableStateOf(false) }
    var manualCaptionDraft by remember { mutableStateOf("") }

    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    var showCenterSnapGuide by remember { mutableStateOf(false) }
    var lastSnapActivityMs by remember { mutableLongStateOf(0L) }
    var sampledLuminance by remember(activeClip.id) { mutableStateOf<Float?>(null) }

    // Look Rule 11 & Check #99: latch low-FPS fallback once triggered until playback pauses or look/glow changes
    val recentFrameIntervalsMs = remember { ArrayDeque<Long>(6) }
    var lastDrawNano by remember { mutableLongStateOf(0L) }
    var consecutiveSlowAverages by remember { mutableIntStateOf(0) }
    var isLowFpsPreview by remember { mutableStateOf(false) }

    LaunchedEffect(
        isPlaying,
        activeTemplateId,
        activeOverrides.lookEffectId,
        activeOverrides.glowEnabled,
        activeOverrides.glowStrength
    ) {
        isLowFpsPreview = false
        consecutiveSlowAverages = 0
        recentFrameIntervalsMs.clear()
        if (!isPlaying) {
            lastDrawNano = 0L
        }
    }

    val resolvedAutoContrast = activeOverrides.autoContrast ?: settings.autoContrast
    val currentFontId = remember(activeOverrides.fontId, settings.fontIdOverride, activeTemplate.fontRef) {
        activeOverrides.fontId ?: settings.fontIdOverride ?: activeTemplate.fontRef
    }

    LaunchedEffect(Unit) {
        FontRepository.resolveEmojiTypeface(context)
    }

    LaunchedEffect(currentJob.id, activeClip.id) {
        viewModel.syncOnDeviceTranscriptionWorkerState(currentJob.id, activeClip.id)
    }

    LaunchedEffect(settings.quality) {
        if (viewModel.whisperModelManager.selectedModelId.value != settings.quality) {
            viewModel.whisperModelManager.selectModel(settings.quality)
        }
    }

    LaunchedEffect(lastSnapActivityMs) {
        if (lastSnapActivityMs > 0L) {
            delay(500L)
            showCenterSnapGuide = false
        }
    }

    val activeClipStatus = remember(activeClip.id, activeClip.words, activeClip.transcriptHash, activeClip.hasManualTranscriptEdits, clipTranscriptionStatuses, clipTranscriptionState) {
        clipTranscriptionStatuses[activeClip.id] ?: when {
            (clipTranscriptionState as? MainViewModel.ClipTranscriptionState.Running)?.clipId == activeClip.id ->
                MainViewModel.ClipTranscriptionStatus.TRANSCRIBING
            activeClip.hasManualTranscriptEdits || activeClip.transcriptHash != null || activeClip.words.any { !it.outsideClip } ->
                MainViewModel.ClipTranscriptionStatus.READY
            else -> MainViewModel.ClipTranscriptionStatus.WAITING
        }
    }
    val isDownloadTranscriptEnabled = activeClipStatus == MainViewModel.ClipTranscriptionStatus.READY
    val previewWords = remember(activeClip.id, activeClip.words, clipTranscriptionState) {
        val runningForActiveClip = (clipTranscriptionState as? MainViewModel.ClipTranscriptionState.Running)
            ?.takeIf { it.clipId == activeClip.id }
        val partial = runningForActiveClip?.partialWords.orEmpty()
        when {
            runningForActiveClip != null &&
                partial.count { !it.outsideClip } > activeClip.words.count { !it.outsideClip } -> partial
            runningForActiveClip != null && activeClip.words.isEmpty() && partial.isNotEmpty() -> partial
            else -> activeClip.words
        }
    }
    val hasPreviewWords = remember(previewWords) {
        previewWords.any { !it.outsideClip }
    }
    val rawClipRelMs = (currentPositionMs - activeClip.startMs).coerceAtLeast(0L)
    val previewTimeMs = PauseDetector.sourceRelToEditedMs(rawClipRelMs, activeClip.pauseCuts)

    val resolvedBehavior = settings.resolveBehavior(activeOverrides, activeClip.captionBehavior)
    val resolvedPosX = resolvedBehavior.positionX
    val resolvedPosY = CaptionRenderer.resolveEffectivePositionY(activeTemplate, resolvedBehavior, activeOverrides)
    val resolvedSizeScale = activeOverrides.sizeScale ?: settings.sizeScale

    val latestPosX by rememberUpdatedState(resolvedPosX)
    val latestPosY by rememberUpdatedState(resolvedPosY)
    val latestSizeScale by rememberUpdatedState(resolvedSizeScale)
    val latestPreviewSize by rememberUpdatedState(previewSize)

    fun applyCaptionDragPosition(x: Float, y: Float) {
        viewModel.setCaptionPosition(x, y)
    }

    fun applyCaptionScale(scale: Float) {
        viewModel.setCaptionSizeScale(scale)
    }

    fun startTranscriptionFlow() {
        if (settings.mode == TranscriptionMode.ON_DEVICE_WHISPER &&
            !downloadedModelIds.contains(settings.quality)
        ) {
            viewModel.requestTranscriptionChooser(
                MainViewModel.PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP,
                activeClip.id
            )
        } else {
            viewModel.retryCaptions()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .testTag("captions_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // COMPACT HEADER STRIP (~50dp so >=50% height preview is guaranteed)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Captions",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Switch(
                    checked = settings.enabled,
                    onCheckedChange = { viewModel.toggleCaptions(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ground,
                        checkedTrackColor = Accent,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = Raised
                    ),
                    modifier = Modifier.testTag("captions_enabled_switch")
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (currentJob.clips.size > 1 && !currentJob.isBatch) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Apply to all clips",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextSecondary
                        )
                        Switch(
                            checked = currentJob.studioApplyToAllClips,
                            onCheckedChange = { viewModel.toggleStudioApplyToAll(it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Ground,
                                checkedTrackColor = Accent,
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = Raised
                            ),
                            modifier = Modifier.testTag("captions_apply_all_switch")
                        )
                    }
                }

                val isOnlineMode = settings.mode == TranscriptionMode.ONLINE_CLOUD
                val isSelectedModelDownloaded = downloadedModelIds.contains(settings.quality)
                val pillIcon = when {
                    isOnlineMode -> when (networkStatus) {
                        NetworkStatus.ONLINE_WIFI -> Icons.Default.Wifi
                        NetworkStatus.ONLINE_CELLULAR -> Icons.Default.SignalCellularAlt
                        NetworkStatus.ONLINE_OTHER -> Icons.Default.Cloud
                        NetworkStatus.OFFLINE -> Icons.Default.CloudOff
                    }
                    isSelectedModelDownloaded -> Icons.Default.CheckCircle
                    else -> Icons.Default.CloudDownload
                }
                val pillTint = when {
                    isOnlineMode && !networkStatus.isOnline -> ErrorRed
                    isOnlineMode && networkStatus.isCellular && !settings.allowMobileData -> Amber
                    else -> Accent
                }
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Surface)
                        .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                        .clickable { showTranscriptionSheet = true }
                        .testTag("manage_whisper_models_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = pillIcon,
                        contentDescription = "Manage transcription engine and models",
                        tint = pillTint,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Visible Emojis on/off switch + Download transcript action
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Emojis",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Switch(
                    checked = settings.emojisEnabled,
                    onCheckedChange = { viewModel.setEmojisEnabled(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ground,
                        checkedTrackColor = Accent,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = Raised
                    ),
                    modifier = Modifier.testTag("captions_emojis_switch")
                )
            }

            OutlinedButton(
                onClick = { viewModel.exportClipTranscriptPdf(activeClip.id) },
                enabled = isDownloadTranscriptEnabled,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, if (isDownloadTranscriptEnabled) Accent else DividerColor),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("captions_download_transcript_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = "Download transcript",
                    tint = if (isDownloadTranscriptEnabled) Accent else TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Download transcript",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isDownloadTranscriptEnabled) Accent else TextSecondary
                )
            }
        }

        // Per-clip status strip (waiting / transcribing / ready); click any clip to open & edit
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp)
                .testTag("captions_clips_strip"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(currentJob.clips, key = { it.id }) { clip ->
                val isSelected = clip.id == activeClip.id
                val clipStatus = clipTranscriptionStatuses[clip.id] ?: when {
                    (clipTranscriptionState as? MainViewModel.ClipTranscriptionState.Running)?.clipId == clip.id ->
                        MainViewModel.ClipTranscriptionStatus.TRANSCRIBING
                    clip.hasManualTranscriptEdits || clip.transcriptHash != null || clip.words.any { !it.outsideClip } ->
                        MainViewModel.ClipTranscriptionStatus.READY
                    else -> MainViewModel.ClipTranscriptionStatus.WAITING
                }
                val statusColor = when (clipStatus) {
                    MainViewModel.ClipTranscriptionStatus.READY -> Accent
                    MainViewModel.ClipTranscriptionStatus.TRANSCRIBING -> Amber
                    MainViewModel.ClipTranscriptionStatus.WAITING -> TextSecondary
                }
                Row(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) Raised else Surface)
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) Accent else DividerColor,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { viewModel.setActiveClip(clip.id) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("captions_clip_chip_${clip.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = clip.title.ifBlank { clip.id },
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) TextPrimary else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(statusColor.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = clipStatus.label,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor,
                            maxLines = 1,
                            modifier = Modifier.testTag("captions_clip_status_${clip.id}")
                        )
                    }
                }
            }
        }

        // VIDEO PREVIEW (>= 54% height) + 3-TAB CONTROLS + OVERLAY HALF FONT PICKER
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val previewHeightDp = (maxHeight * 0.56f).coerceAtLeast(200.dp)
            val halfSheetMaxHeightDp = (maxHeight * 0.44f).coerceAtLeast(180.dp)

            Column(modifier = Modifier.fillMaxSize()) {
                // LIVE VIDEO PREVIEW (centered 9:16 phone-shaped frame, collapsed or expanded)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isPreviewExpanded) {
                                Modifier.weight(1f)
                            } else {
                                Modifier.height(previewHeightDp)
                            }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        AspectRatioPreviewContainer(
                            aspect = AspectRatio.NINE_SIXTEEN,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            frameModifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF000000))
                                .border(1.dp, Raised, RoundedCornerShape(16.dp))
                                .onSizeChanged { previewSize = it }
                                .testTag("captions_preview_container")
                        ) {
                            LayoutPreviewFrame(
                                exoPlayer = viewModel.clipPlayer.exoPlayer,
                                sourceUri = currentJob.sourceUri,
                                thumbnailRepository = viewModel.thumbnailRepository,
                                layout = activeLayout,
                                sourceWidth = currentJob.sourceWidth,
                                sourceHeight = currentJob.sourceHeight,
                                aspect = currentJob.settings.aspect,
                                isPlaying = isPlaying,
                                currentPositionMs = currentPositionMs,
                                onTogglePlayPause = { viewModel.clipPlayer.togglePlayPause() },
                                showSafeZones = false,
                                safeZoneWarning = false,
                                sampleAutoContrastLuminance = resolvedAutoContrast,
                                captionPosX = resolvedPosX,
                                captionPosY = resolvedPosY,
                                onSampledLuminance = { sampledLuminance = it },
                                colorAdjustments = activeColor,
                                colorCompareOff = isColorHoldToCompare,
                                flashes = activeClip.hookFlashes,
                                previewEditedTimeMs = previewTimeMs,
                                modifier = Modifier.fillMaxSize()
                            )

                            // Direct gesture layer: eyedropper sample OR tap = play/pause, double-tap = reset center, 1-finger drag = move, pinch = resize
                            val latestEyedropperTarget by rememberUpdatedState(eyedropperSlotTarget)
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(Unit) {
                                        detectTapGestures(
                                            onTap = { tapOffset ->
                                                val targetSlot = latestEyedropperTarget
                                                if (targetSlot != null) {
                                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                                    val nx = (tapOffset.x / w).coerceIn(0f, 1f)
                                                    val ny = (tapOffset.y / h).coerceIn(0f, 1f)
                                                    eyedropperSlotTarget = null
                                                    coroutineScope.launch {
                                                        val bmp = viewModel.thumbnailRepository.getFrameAt(
                                                            currentJob.sourceUri,
                                                            currentPositionMs,
                                                            320,
                                                            568
                                                        )
                                                        if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                                                            val px = (nx * (bmp.width - 1)).toInt().coerceIn(0, bmp.width - 1)
                                                            val py = (ny * (bmp.height - 1)).toInt().coerceIn(0, bmp.height - 1)
                                                            val sampled = (bmp.getPixel(px, py).toLong() and 0x00FFFFFFL) or 0xFF000000L
                                                            if (targetSlot == ColorSlotSelection.PRIMARY) viewModel.updatePrimaryColor(sampled)
                                                            else viewModel.updateSecondaryColor(sampled)
                                                        } else {
                                                            eyedropperFallbackWheel = targetSlot
                                                        }
                                                    }
                                                } else {
                                                    viewModel.clipPlayer.togglePlayPause()
                                                }
                                            },
                                            onDoubleTap = {
                                                val resetY = if (activeTemplate.id == BuiltInTemplates.CLEAN_SUBTITLE_ID ||
                                                    activeTemplate.id == BuiltInTemplates.TIGHT_WORD_ID
                                                ) {
                                                    activeTemplate.defaultPositionY ?: CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y
                                                } else {
                                                    CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y
                                                }
                                                applyCaptionDragPosition(
                                                    CaptionSafeZones.DEFAULT_SAFE_CAPTION_X,
                                                    resetY
                                                )
                                            }
                                        )
                                    }
                                    .pointerInput(settings.enabled) {
                                        if (!settings.enabled) return@pointerInput
                                        detectTransformGestures(panZoomLock = false) { _, pan, zoom, _ ->
                                            if (pan != Offset.Zero) {
                                                val w = latestPreviewSize.width.coerceAtLeast(1).toFloat()
                                                val h = latestPreviewSize.height.coerceAtLeast(1).toFloat()
                                                val (clampedX, clampedY) = CaptionSafeZones.clampCaptionPosition(
                                                    latestPosX + pan.x / w,
                                                    latestPosY + pan.y / h
                                                )
                                                val nearCenter = abs(clampedX - 0.5f) < 0.025f
                                                showCenterSnapGuide = nearCenter
                                                lastSnapActivityMs = System.currentTimeMillis()
                                                applyCaptionDragPosition(
                                                    if (nearCenter) 0.5f else clampedX,
                                                    clampedY
                                                )
                                            }
                                            if (abs(zoom - 1f) > 0.002f) {
                                                applyCaptionScale(latestSizeScale * zoom)
                                            }
                                        }
                                    }
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    if (isPlaying) {
                                        val nowNano = System.nanoTime()
                                        if (lastDrawNano > 0L) {
                                            val dtMs = ((nowNano - lastDrawNano) / 1_000_000L).coerceIn(1L, 1000L)
                                            if (recentFrameIntervalsMs.size >= 5) recentFrameIntervalsMs.removeFirst()
                                            recentFrameIntervalsMs.addLast(dtMs)
                                            if (recentFrameIntervalsMs.size >= 5 && !isLowFpsPreview) {
                                                val avgDt = recentFrameIntervalsMs.average().toFloat().coerceAtLeast(1f)
                                                if ((1000f / avgDt) < 24f) {
                                                    consecutiveSlowAverages++
                                                    if (consecutiveSlowAverages >= 2) {
                                                        isLowFpsPreview = true
                                                    }
                                                } else {
                                                    consecutiveSlowAverages = 0
                                                }
                                            }
                                        }
                                        lastDrawNano = nowNano
                                    } else {
                                        lastDrawNano = 0L
                                    }

                                    if (showCenterSnapGuide) {
                                        drawLine(
                                            color = Accent.copy(alpha = 0.75f),
                                            start = Offset(size.width * 0.5f, 0f),
                                            end = Offset(size.width * 0.5f, size.height),
                                            strokeWidth = 2.dp.toPx()
                                        )
                                    }

                                    val hasActiveHook = activeClip.hookTitle.enabled && activeClip.hookTitle.text.isNotBlank()
                                    if ((settings.enabled && hasPreviewWords) || hasActiveHook) {
                                        CaptionRenderer.drawCaptions(
                                            context = context,
                                            canvas = drawContext.canvas.nativeCanvas,
                                            words = previewWords,
                                            template = activeTemplate,
                                            settings = settings,
                                            timeMs = previewTimeMs,
                                            frameW = size.width.toInt(),
                                            frameH = size.height.toInt(),
                                            manualBreaks = activeClip.manualBreaks,
                                            overrides = activeOverrides,
                                            hookTitle = activeClip.hookTitle,
                                            backgroundLuminance = if (resolvedAutoContrast) sampledLuminance else null,
                                            clipDurationMs = (activeClip.endMs - activeClip.startMs).coerceAtLeast(100L),
                                            lowFpsFallback = isLowFpsPreview,
                                            clipBehavior = activeClip.captionBehavior
                                        )

                                        // Rule 23: orange outline on both visible text items if overlapping > 20%
                                        if (settings.enabled && hasPreviewWords && hasActiveHook) {
                                            val capNorm = CaptionRenderer.computeCaptionBoundingBoxNorm(
                                                context = context,
                                                words = previewWords,
                                                template = activeTemplate,
                                                settings = settings,
                                                timeMs = previewTimeMs,
                                                frameW = size.width.toInt(),
                                                frameH = size.height.toInt(),
                                                manualBreaks = activeClip.manualBreaks,
                                                overrides = activeOverrides,
                                                clipBehavior = activeClip.captionBehavior
                                            )
                                            val capPx = capNorm?.let {
                                                android.graphics.RectF(
                                                    it.left * size.width,
                                                    it.top * size.height,
                                                    it.right * size.width,
                                                    it.bottom * size.height
                                                )
                                            }
                                            val hookPx = HookTitleRenderer.computeHookBoundingBoxPx(
                                                context = context,
                                                hookTitle = activeClip.hookTitle,
                                                frameW = size.width.toInt(),
                                                frameH = size.height.toInt(),
                                                captionPosY = resolvedPosY,
                                                captionsEnabled = true,
                                                captionAvoidRectPx = capPx
                                            )
                                            if (CaptionRenderer.computeOverlapFraction(capPx, hookPx) > 0.20f) {
                                                val orangeOutline = Color(0xFFFF9500)
                                                val strokePx = Stroke(width = 2.dp.toPx())
                                                capPx?.let { r ->
                                                    drawRect(
                                                        color = orangeOutline,
                                                        topLeft = Offset(r.left, r.top),
                                                        size = Size(r.width().coerceAtLeast(1f), r.height().coerceAtLeast(1f)),
                                                        style = strokePx
                                                    )
                                                }
                                                hookPx?.let { r ->
                                                    drawRect(
                                                        color = orangeOutline,
                                                        topLeft = Offset(r.left, r.top),
                                                        size = Size(r.width().coerceAtLeast(1f), r.height().coerceAtLeast(1f)),
                                                        style = strokePx
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                if (eyedropperSlotTarget != null) {
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 8.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0xE614161A))
                                            .border(1.dp, Accent, RoundedCornerShape(10.dp))
                                            .clickable { eyedropperSlotTarget = null }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "Tap video to pick color · Cancel",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Accent
                                        )
                                    }
                                }
                            }

                            // Top-right expand/collapse icon button (48dp touch target, lime square badge)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .zIndex(2f)
                                    .size(48.dp)
                                    .clickable {
                                        isPreviewExpanded = !isPreviewExpanded
                                        if (isPreviewExpanded) {
                                            showFontSheet = false
                                        }
                                    }
                                    .testTag("captions_preview_expand_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Accent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isPreviewExpanded) {
                                            Icons.Default.CloseFullscreen
                                        } else {
                                            Icons.Default.OpenInFull
                                        },
                                        contentDescription = if (isPreviewExpanded) {
                                            "Collapse preview"
                                        } else {
                                            "Expand preview"
                                        },
                                        tint = OnAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                    // Floating compact status overlays (never push or shrink preview height)
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .zIndex(6f)
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (fontWarnings.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .shadow(6.dp, RoundedCornerShape(10.dp))
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Surface.copy(alpha = 0.96f))
                                    .border(1.dp, Amber.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .testTag("captions_font_warning_banner"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = "Font warning",
                                    tint = Amber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = fontWarnings.first(),
                                    fontSize = 11.sp,
                                    color = Amber,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                TextButton(
                                    onClick = { FontRepository.clearActiveFontWarnings() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(36.dp)
                                        .testTag("captions_font_warning_dismiss")
                                ) {
                                    Text("Dismiss", fontSize = 11.sp, color = TextPrimary)
                                }
                            }
                        }

                        val transcriptionErr = clipTranscriptionState as? MainViewModel.ClipTranscriptionState.Error
                        val isEmptySuccess = clipTranscriptionState is MainViewModel.ClipTranscriptionState.Success &&
                            (clipTranscriptionState as MainViewModel.ClipTranscriptionState.Success).isSpeechEmpty &&
                            !hasPreviewWords
                        val isCancelledState = clipTranscriptionState is MainViewModel.ClipTranscriptionState.Cancelled
                        val isTranscriptionKeyMissing = settings.enabled &&
                            settings.mode == TranscriptionMode.ONLINE_CLOUD &&
                            (transcriptionErr?.isMissingKey == true ||
                                (!hasTranscriptionKey && !hasPreviewWords &&
                                    transcriptionErr == null &&
                                    !isEmptySuccess &&
                                    !isCancelledState))
                        if (isTranscriptionKeyMissing) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .shadow(6.dp, RoundedCornerShape(10.dp))
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Surface.copy(alpha = 0.96f))
                                    .border(1.dp, Amber.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("transcription_missing_key_banner"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = Amber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Add your Transcription API key in Settings",
                                    fontSize = 11.sp,
                                    color = Amber,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("transcription_missing_key_text")
                                )
                                TextButton(
                                    onClick = { viewModel.openSettings() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(36.dp)
                                        .testTag("transcription_open_settings_button")
                                ) {
                                    Text("Settings", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Accent)
                                }
                                TextButton(
                                    onClick = { viewModel.switchToOnDeviceTranscription(activeClip.id) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(36.dp)
                                        .testTag("transcription_use_on_device_button")
                                ) {
                                    Text("On-device", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                                }
                            }
                        } else if (clipTranscriptionState is MainViewModel.ClipTranscriptionState.Running ||
                            clipTranscriptionState is MainViewModel.ClipTranscriptionState.Error ||
                            isCancelledState ||
                            isEmptySuccess
                        ) {
                            CaptionsStatusBanner(
                                state = clipTranscriptionState,
                                onRetry = { startTranscriptionFlow() },
                                onOpenSettings = { viewModel.openSettings() },
                                onUseOnDevice = { viewModel.switchToOnDeviceTranscription(activeClip.id) }
                            )
                        }

                        val geminiAnalysis = activeClip.geminiAnalysis
                        if (canUndoPauseCuts && activeClip.pauseCuts.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .shadow(4.dp, RoundedCornerShape(10.dp))
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Surface.copy(alpha = 0.96f))
                                    .border(1.dp, Accent.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .testTag("pause_cuts_undo_banner"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "$lastAppliedPauseCutCount pause cut${if (lastAppliedPauseCutCount == 1) "" else "s"} applied",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { viewModel.undoPauseCuts(activeClip.id) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("pause_cuts_undo_button")
                                ) {
                                    Text(
                                        text = "Undo",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Accent
                                    )
                                }
                            }
                        }
                        when (geminiAnalysis.status) {
                            GeminiAnalysisStatus.ANALYZING -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .shadow(4.dp, RoundedCornerShape(10.dp))
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Surface.copy(alpha = 0.94f))
                                        .border(1.dp, Accent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                        .testTag("gemini_status_banner"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = Accent,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Finding suggested highlights...",
                                        fontSize = 11.sp,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            GeminiAnalysisStatus.MISSING_KEY -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .shadow(4.dp, RoundedCornerShape(10.dp))
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Surface.copy(alpha = 0.94f))
                                        .border(1.dp, Amber.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                        .testTag("gemini_status_banner"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        tint = Amber,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Add your Gemini API key in Settings",
                                        fontSize = 11.sp,
                                        color = Amber,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("gemini_missing_key_text")
                                    )
                                    TextButton(
                                        onClick = { viewModel.openSettings() },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .height(36.dp)
                                            .testTag("gemini_open_settings_button")
                                    ) {
                                        Text("Settings", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Accent)
                                    }
                                }
                            }
                            GeminiAnalysisStatus.ERROR -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .shadow(4.dp, RoundedCornerShape(10.dp))
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Surface.copy(alpha = 0.94f))
                                        .border(1.dp, ErrorRed.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                        .testTag("gemini_status_banner"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ErrorOutline,
                                        contentDescription = "Gemini error",
                                        tint = ErrorRed,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = geminiAnalysis.errorMessage?.takeIf { it.isNotBlank() }
                                            ?: "Gemini analysis failed.",
                                        fontSize = 11.sp,
                                        color = ErrorRed,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("gemini_error_text")
                                    )
                                    TextButton(
                                        onClick = { viewModel.retryGeminiAnalysis(activeClip.id) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .height(36.dp)
                                            .testTag("gemini_retry_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = null,
                                            tint = Accent,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Retry", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Accent)
                                    }
                                }
                            }
                            GeminiAnalysisStatus.IDLE,
                            GeminiAnalysisStatus.READY -> Unit
                        }
                    }
                    }

                    if (settings.enabled && hasPreviewWords) {
                        Text(
                            text = "Drag to move · Pinch to resize",
                            fontSize = 10.sp,
                            color = TextSecondary,
                            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                        )
                    }
                }

                // 3-TAB BOTTOM PANEL: Templates | Font | Highlight
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isPreviewExpanded) {
                                Modifier
                            } else {
                                Modifier.weight(1f)
                            }
                        )
                        .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                        .background(Surface)
                        .border(
                            width = 1.dp,
                            color = DividerColor,
                            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                        )
                        .testTag("captions_bottom_sheet")
                ) {
                    val tabTitles = listOf("Templates", "Font", "Highlight")
                    TabRow(
                        selectedTabIndex = selectedTabIndex,
                        containerColor = Surface,
                        contentColor = Accent,
                        indicator = { tabPositions ->
                            TabRowDefaults.SecondaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTabIndex]),
                                height = 2.5.dp,
                                color = Accent
                            )
                        }
                    ) {
                        tabTitles.forEachIndexed { idx, title ->
                            Tab(
                                selected = selectedTabIndex == idx,
                                onClick = { selectedTabIndex = idx },
                                text = {
                                    Text(
                                        text = title,
                                        fontSize = 13.sp,
                                        fontWeight = if (selectedTabIndex == idx) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selectedTabIndex == idx) Accent else TextSecondary,
                                        maxLines = 1
                                    )
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("captions_tab_${title.lowercase()}")
                            )
                        }
                    }

                    if (!isPreviewExpanded) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            when (selectedTabIndex) {
                                0 -> TemplatesTabStripContent(
                                    selectedTemplateId = activeTemplateId,
                                    activeOverrides = activeOverrides,
                                    previewWords = previewWords,
                                    hasWords = hasPreviewWords,
                                    isTranscribing = activeClipStatus == MainViewModel.ClipTranscriptionStatus.TRANSCRIBING,
                                    captionCustomNotice = captionCustomNotice,
                                    isRemovePunctuationEnabled = resolvedBehavior.removePunctuation,
                                    onSelectTemplate = { tpl -> viewModel.setCaptionTemplate(tpl.id) },
                                    onSelectStylePreset = { styleId -> viewModel.applyStylePreset(styleId) },
                                    onToggleRemovePunctuation = { enabled -> viewModel.setRemovePunctuation(enabled) },
                                    onSelectLookEffect = { effId -> viewModel.selectLookEffect(effId) },
                                    onLookEffectStrengthChange = { str -> viewModel.setLookEffectStrength(str) },
                                    onSelectMotionEffect = { motId -> viewModel.setMotionEffect(motId) },
                                    onMotionIntensityChange = { intensity -> viewModel.setMotionIntensity(intensity) },
                                    onSelectBubblePreset = { bubId -> viewModel.selectBubblePreset(bubId) },
                                    onResetAllOverrides = { viewModel.resetAllCaptionOverrides() },
                                    onDismissNotice = { viewModel.dismissCaptionCustomNotice() },
                                    onTranscribeNow = { startTranscriptionFlow() },
                                    onAddManualWords = {
                                        manualCaptionDraft = ""
                                        showManualCaptionDialog = true
                                    },
                                    onSelectBuildUpEmphasisColor = { isGreen ->
                                        viewModel.setBuildUpFadeEmphasisColor(isGreen)
                                    },
                                    onToggleTightWordReadabilityShadow = { enabled ->
                                        viewModel.setTightWordReadabilityShadow(enabled)
                                    }
                                )

                                1 -> FontTabContent(
                                    activeTemplate = activeTemplate,
                                    activeOverrides = activeOverrides,
                                    resolvedFontId = currentFontId,
                                    brandColors = brandColors,
                                    onSelectFont = { fontId -> viewModel.setCaptionFont(fontId) },
                                    onOpenAllFonts = { showFontSheet = true },
                                    onUpdatePrimaryColor = { argb -> viewModel.updatePrimaryColor(argb) },
                                    onUpdatePrimaryGradient = { t, b -> viewModel.updatePrimaryGradient(t, b) },
                                    onUpdateSecondaryColor = { argb -> viewModel.updateSecondaryColor(argb) },
                                    onResetPrimaryColor = { viewModel.resetPrimaryColorToTemplate() },
                                    onResetSecondaryColor = { viewModel.resetSecondaryColorToTemplate() },
                                    onSwapPrimarySecondary = { viewModel.swapPrimarySecondary() },
                                    onRelinkSecondary = { viewModel.relinkSecondaryToPrimary() },
                                    onSelectPair = { p, s -> viewModel.applyColorPair(p, s) },
                                    onSelectHighlightTransition = { mode -> viewModel.setHighlightTransition(mode) },
                                    onSizeScaleChange = { scale -> viewModel.setCaptionSizeScale(scale) },
                                    onOpacityChange = { opacity -> viewModel.setCaptionTextOpacity(opacity) },
                                    onWordSpacingChange = { spacing -> viewModel.setCaptionWordSpacing(spacing) },
                                    onLetterSpacingChange = { em -> viewModel.setCaptionLetterSpacing(em) },
                                    onSelectCase = { textCase -> viewModel.setCaptionTextCase(textCase) },
                                    onToggleBold = { bold -> viewModel.setCaptionBold(bold) },
                                    onToggleItalic = { italic -> viewModel.setCaptionItalic(italic) },
                                    onToggleShadow = { enabled -> viewModel.setCaptionShadowEnabled(enabled) },
                                    onShadowOverride = { c, op, blur, dx, dy -> viewModel.setCaptionShadowOverride(c, op, blur, dx, dy) },
                                    onStrokeChange = { c, w -> viewModel.setCaptionStrokeOverride(c, w) },
                                    onGlowToggle = { en -> viewModel.setGlowEnabled(en) },
                                    onGlowColorChange = { c -> viewModel.setGlowColor(c) },
                                    onGlowStrengthChange = { str -> viewModel.setGlowStrength(str) },
                                    onGlowLinkedToggle = { linked -> viewModel.setGlowLinkedToText(linked) },
                                    onSelectBubble = { bubId -> viewModel.selectBubblePreset(bubId) },
                                    onBackgroundChange = { c, op -> viewModel.setBackgroundColorAndOpacity(color = c, opacity = op) },
                                    onCurveChange = { curve -> viewModel.setCaptionCurveAmount(curve) },
                                    onAddBrandColor = { argb -> viewModel.addBrandColor(argb) },
                                    onRemoveBrandColor = { argb -> viewModel.removeBrandColor(argb) },
                                    onRequestEyedropper = { slot -> eyedropperSlotTarget = slot },
                                    onResetPosition = { viewModel.resetCaptionPosition() },
                                    onResetAllOverrides = { viewModel.resetAllCaptionOverrides() }
                                )

                                else -> HighlightTabContent(
                                    words = previewWords,
                                    activeTemplate = activeTemplate,
                                    activeOverrides = activeOverrides,
                                    brandColors = brandColors,
                                    isTranscribing = activeClipStatus == MainViewModel.ClipTranscriptionStatus.TRANSCRIBING,
                                    onToggleWordHighlight = { wordIndex ->
                                        viewModel.toggleWordHighlightSimple(activeClip.id, wordIndex)
                                    },
                                    onSelectHighlightColor = { argb -> viewModel.setCaptionHighlightColor(argb) },
                                    onSelectHighlightTransition = { mode -> viewModel.setHighlightTransition(mode) },
                                    onAddBrandColor = { argb -> viewModel.addBrandColor(argb) },
                                    onRemoveBrandColor = { argb -> viewModel.removeBrandColor(argb) },
                                    onRequestEyedropper = { eyedropperSlotTarget = ColorSlotSelection.SECONDARY },
                                    onOpenEditWordsSheet = { showEditWordsSheet = true },
                                    onTranscribeNow = { startTranscriptionFlow() },
                                    onAddManualWords = {
                                        manualCaptionDraft = ""
                                        showManualCaptionDialog = true
                                    }
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
            }

            // Draggable All Fonts half-sheet (strictly <= 45% height, never covers top video preview)
            if (showFontSheet) {
                AllFontsHalfSheet(
                    currentFontId = currentFontId,
                    maxAllowedHeight = halfSheetMaxHeightDp,
                    onFontSelected = { fontId -> viewModel.setCaptionFont(fontId) },
                    onDismiss = { showFontSheet = false },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .zIndex(10f)
                )
            }
        }
    }

    if (showManualCaptionDialog) {
        AlertDialog(
            onDismissRequest = { showManualCaptionDialog = false },
            containerColor = Surface,
            title = {
                Text("Add captions manually", fontWeight = FontWeight.Bold, color = TextPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter spoken words to place across this clip:",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = manualCaptionDraft,
                        onValueChange = { manualCaptionDraft = it },
                        placeholder = { Text("Type caption words...", color = TextSecondary, fontSize = 12.sp) },
                        maxLines = 4,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = Raised,
                            focusedContainerColor = Raised,
                            unfocusedContainerColor = Raised
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_caption_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.addManualCaptionWords(activeClip.id, manualCaptionDraft)
                        showManualCaptionDialog = false
                    },
                    enabled = manualCaptionDraft.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    modifier = Modifier.testTag("manual_caption_save_button")
                ) {
                    Text("Add words", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualCaptionDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            modifier = Modifier.testTag("manual_caption_dialog")
        )
    }

    if (pendingRegenerateClipId != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissRegenerateWarning() },
            containerColor = Surface,
            title = {
                Text("Manual edits will be lost", fontWeight = FontWeight.Bold, color = TextPrimary)
            },
            text = {
                Text(
                    text = "Re-transcribing this clip will overwrite your manual caption edits.",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.keepEditsOnRegenerate() },
                        modifier = Modifier.testTag("keep_my_edits_button")
                    ) {
                        Text("Keep my edits", color = Accent, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = { viewModel.confirmOverwriteAndRegenerate() },
                        colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = TextPrimary),
                        modifier = Modifier.testTag("confirm_regenerate_button")
                    ) {
                        Text("Overwrite", fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissRegenerateWarning() }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            modifier = Modifier.testTag("keep_edits_warning_dialog")
        )
    }

    val isChooserOpen = pendingTranscriptionRequest?.action == MainViewModel.PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP
    if (showTranscriptionSheet || isChooserOpen) {
        val chooserNotice = if (isChooserOpen) {
            "Choose Online (mobile data or Wi-Fi) or On-device Whisper before transcribing."
        } else {
            null
        }
        TranscriptionSettingsSheet(
            modelManager = viewModel.whisperModelManager,
            customWords = currentJob.settings.customWords,
            onCustomWordsChange = { viewModel.setCustomWords(it) },
            onDownloadModel = { viewModel.downloadWhisperModel(it) },
            onDeleteModel = { viewModel.deleteWhisperModel(it) },
            onSelectModel = { viewModel.selectWhisperModel(it) },
            onDismiss = {
                showTranscriptionSheet = false
                if (isChooserOpen) viewModel.dismissPendingTranscription()
            },
            sheetState = transcriptionSheetState,
            promptNotice = chooserNotice,
            onContinuePendingAction = if (isChooserOpen) {
                { viewModel.confirmPendingTranscription() }
            } else {
                null
            },
            transcriptionMode = settings.mode,
            onSelectTranscriptionMode = { viewModel.setTranscriptionMode(it) },
            allowMobileData = settings.allowMobileData,
            onToggleAllowMobileData = { viewModel.setAllowMobileData(it) },
            networkStatus = networkStatus,
            micDictationState = micDictationState,
            onStartMicDictation = { viewModel.startMicDictation(appendToCustomWords = true) },
            onStopMicDictation = { viewModel.stopMicDictation() },
            onDismissMicStatus = { viewModel.dismissMicDictationStatus() },
            hasTranscriptionKey = hasTranscriptionKey,
            onOpenSettings = { viewModel.openSettings() }
        )
    }

    if (showEditWordsSheet) {
        EditWordsSheet(
            words = activeClip.words,
            onUpdateWord = { idx, updated -> viewModel.updateWord(activeClip.id, idx, updated) },
            onDeleteWord = { idx -> viewModel.deleteWord(activeClip.id, idx) },
            onMergeWords = { i1, i2 -> viewModel.mergeWords(activeClip.id, i1, i2) },
            onReplaceAllWordOccurrences = { old, new -> viewModel.replaceAllWordOccurrences(activeClip.id, old, new) },
            onReplaceSentence = { raw -> viewModel.editClipWordsAsSentence(activeClip.id, raw) },
            onReTranscribe = {
                showEditWordsSheet = false
                startTranscriptionFlow()
            },
            onDismiss = { showEditWordsSheet = false },
            sheetState = editWordsSheetState
        )
    }

    eyedropperFallbackWheel?.let { slot ->
        val initCol = if (slot == ColorSlotSelection.PRIMARY) (activeOverrides.textColor ?: activeTemplate.textColor) else (activeOverrides.highlightColor ?: activeTemplate.highlightColor)
        FullColorPickerDialog(
            title = if (slot == ColorSlotSelection.PRIMARY) "Pick Primary color" else "Pick Secondary color",
            initialColor = initCol,
            onSaveToBrandColors = { viewModel.addBrandColor(it) },
            onColorSelected = { picked ->
                if (slot == ColorSlotSelection.PRIMARY) viewModel.updatePrimaryColor(picked)
                else viewModel.updateSecondaryColor(picked)
                eyedropperFallbackWheel = null
            },
            onDismiss = { eyedropperFallbackWheel = null }
        )
    }

    // Rule 18 confirmation dialog when turning ON 'Apply to all main captions' across multiple styled clips
    applyAllConfirmCount?.let { count ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissApplyAllConfirm() },
            containerColor = Surface,
            title = {
                Text("Replace style on all captions?", fontWeight = FontWeight.Bold, color = TextPrimary)
            },
            text = {
                Text(
                    text = "Replace this style on all $count captions?",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmApplyAllToAllClips() },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    modifier = Modifier.testTag("apply_all_confirm_replace_button")
                ) {
                    Text("Replace", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissApplyAllConfirm() },
                    modifier = Modifier.testTag("apply_all_confirm_cancel_button")
                ) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            modifier = Modifier.testTag("apply_all_confirm_dialog")
        )
    }

    if (pendingModeSwitchTarget != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissModeSwitchConfirmation() },
            containerColor = Surface,
            title = {
                Text("Replace edited captions?", fontWeight = FontWeight.Bold, color = TextPrimary)
            },
            text = {
                Text(
                    text = "Switching will replace your edited captions.",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmModeSwitchAndRetranscribe() },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = TextPrimary),
                    modifier = Modifier.testTag("mode_switch_anyway_button")
                ) {
                    Text("Switch anyway", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissModeSwitchConfirmation() },
                    modifier = Modifier.testTag("mode_switch_keep_editing_button")
                ) {
                    Text("Keep editing", color = Accent, fontWeight = FontWeight.Bold)
                }
            },
            modifier = Modifier.testTag("mode_switch_confirm_dialog")
        )
    }
}
