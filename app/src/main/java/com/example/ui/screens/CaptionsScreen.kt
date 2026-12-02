package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.TranscriptionMode
import com.example.ui.MainViewModel
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.CaptionsStatusBanner
import com.example.ui.components.LayoutPreviewFrame
import com.example.ui.components.TranscriptionSettingsSheet
import com.example.ui.screens.captions.AllFontsHalfSheet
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
    val pendingTranscriptionRequest by viewModel.pendingTranscriptionRequest.collectAsState()
    val pendingRegenerateClipId by viewModel.pendingRegenerateConfirmationClipId.collectAsState()
    val transcriptionKeyStatus by viewModel.transcriptionKeyStatus.collectAsState()
    val fontWarnings by FontRepository.activeFontWarnings.collectAsState()

    val currentJob = job ?: return
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId }
        ?: currentJob.clips.firstOrNull()
        ?: return
    val settings = currentJob.settings.captionSettings
    val activeOverrides = activeClip.captionStyleOverrides
        ?: currentJob.captionStyleOverrides
        ?: currentJob.settings.captionStyleOverrides
    val activeLayout = activeClip.layoutOverride ?: currentJob.settings.layout
    val activeTemplate = remember(settings.templateId) { BuiltInTemplates.getById(settings.templateId) }
    val hasTranscriptionKey = remember(transcriptionKeyStatus, settings.mode) {
        viewModel.hasTranscriptionApiKey()
    }

    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var showFontSheet by remember { mutableStateOf(false) }
    var isFullscreenPreview by remember { mutableStateOf(false) }
    var showTranscriptionSheet by remember { mutableStateOf(false) }
    val transcriptionSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showManualCaptionDialog by remember { mutableStateOf(false) }
    var manualCaptionDraft by remember { mutableStateOf("") }

    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    var showCenterSnapGuide by remember { mutableStateOf(false) }
    var lastSnapActivityMs by remember { mutableLongStateOf(0L) }
    var sampledLuminance by remember(activeClip.id) { mutableStateOf<Float?>(null) }

    val resolvedAutoContrast = activeOverrides.autoContrast ?: settings.autoContrast
    val currentFontId = remember(activeOverrides.fontId, settings.fontIdOverride, activeTemplate.fontRef) {
        activeOverrides.fontId ?: settings.fontIdOverride ?: activeTemplate.fontRef
    }

    LaunchedEffect(Unit) {
        FontRepository.resolveEmojiTypeface(context)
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

    val previewWords = remember(activeClip.words, clipTranscriptionState) {
        val partial = (clipTranscriptionState as? MainViewModel.ClipTranscriptionState.Running)?.partialWords
        when {
            activeClip.words.any { !it.outsideClip } -> activeClip.words
            !partial.isNullOrEmpty() -> partial
            else -> activeClip.words
        }
    }
    val hasPreviewWords = remember(previewWords) {
        previewWords.any { !it.outsideClip }
    }
    val previewTimeMs = (currentPositionMs - activeClip.startMs).coerceAtLeast(0L)

    val resolvedPosX = activeOverrides.positionX ?: settings.positionX
    val resolvedPosY = activeOverrides.positionY ?: activeTemplate.defaultPositionY ?: settings.positionY
    val resolvedSizeScale = activeOverrides.sizeScale ?: settings.sizeScale

    val latestPosX by rememberUpdatedState(resolvedPosX)
    val latestPosY by rememberUpdatedState(resolvedPosY)
    val latestSizeScale by rememberUpdatedState(resolvedSizeScale)
    val latestPreviewSize by rememberUpdatedState(previewSize)
    val latestApplyAll by rememberUpdatedState(currentJob.studioApplyToAllClips)

    fun applyCaptionDragPosition(x: Float, y: Float) {
        val (clampedX, clampedY) = CaptionSafeZones.clampCaptionPosition(x, y)
        viewModel.updateStudioOverrides { it.copy(positionX = clampedX, positionY = clampedY) }
        if (latestApplyAll) {
            viewModel.setCaptionPosition(clampedX, clampedY)
        }
    }

    fun applyCaptionScale(scale: Float) {
        val clampedScale = scale.coerceIn(0.7f, 1.5f)
        viewModel.updateStudioOverrides { it.copy(sizeScale = clampedScale) }
        if (latestApplyAll) {
            viewModel.setCaptionSizeScale(clampedScale)
        }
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

        // VIDEO PREVIEW (>= 54% height) + 3-TAB CONTROLS + OVERLAY HALF FONT PICKER
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val previewHeightDp = (maxHeight * 0.56f).coerceAtLeast(200.dp)
            val halfSheetMaxHeightDp = (maxHeight * 0.44f).coerceAtLeast(180.dp)

            Column(modifier = Modifier.fillMaxSize()) {
                // LIVE VIDEO PREVIEW (>= 50% of total screen height)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(previewHeightDp)
                ) {
                    AspectRatioPreviewContainer(
                        aspect = currentJob.settings.aspect,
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
                            modifier = Modifier.fillMaxSize()
                        )

                        // Direct gesture layer: tap = play/pause, double-tap = reset center, 1-finger drag = move, pinch = resize
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onTap = { isFullscreenPreview = true },
                                        onDoubleTap = {
                                            applyCaptionDragPosition(
                                                CaptionSafeZones.DEFAULT_SAFE_CAPTION_X,
                                                CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y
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
                                        clipDurationMs = (activeClip.endMs - activeClip.startMs).coerceAtLeast(100L)
                                    )
                                }
                            }
                        }

                        if (settings.enabled && hasPreviewWords) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 8.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Ground.copy(alpha = 0.65f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "Drag to move · Pinch to resize",
                                    fontSize = 10.sp,
                                    color = TextSecondary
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
                        val isTranscriptionKeyMissing = settings.enabled &&
                            settings.mode == TranscriptionMode.ONLINE_CLOUD &&
                            (transcriptionErr?.isMissingKey == true || (!hasTranscriptionKey && !hasPreviewWords))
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
                            clipTranscriptionState is MainViewModel.ClipTranscriptionState.Error
                        ) {
                            CaptionsStatusBanner(
                                state = clipTranscriptionState,
                                onRetry = { startTranscriptionFlow() },
                                onOpenSettings = { viewModel.openSettings() },
                                onUseOnDevice = { viewModel.switchToOnDeviceTranscription(activeClip.id) }
                            )
                        }

                        val geminiAnalysis = activeClip.geminiAnalysis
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

                // 3-TAB BOTTOM PANEL: Templates | Font | Highlight
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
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

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        when (selectedTabIndex) {
                            0 -> TemplatesTabStripContent(
                                selectedTemplateId = settings.templateId,
                                hasWords = hasPreviewWords,
                                isTranscribing = clipTranscriptionState is MainViewModel.ClipTranscriptionState.Running,
                                onSelectTemplate = { tpl -> viewModel.setCaptionTemplate(tpl.id) },
                                onTranscribeNow = { startTranscriptionFlow() },
                                onAddManualWords = {
                                    manualCaptionDraft = ""
                                    showManualCaptionDialog = true
                                }
                            )

                            1 -> FontTabContent(
                                activeTemplate = activeTemplate,
                                activeOverrides = activeOverrides,
                                resolvedFontId = currentFontId,
                                onSelectFont = { fontId -> viewModel.setCaptionFont(fontId) },
                                onOpenAllFonts = { showFontSheet = true },
                                onSelectColor = { argb -> viewModel.setCaptionTextColor(argb) },
                                onOpacityChange = { opacity -> viewModel.setCaptionTextOpacity(opacity) },
                                onSelectCase = { textCase -> viewModel.setCaptionTextCase(textCase) },
                                onToggleBold = { bold -> viewModel.setCaptionBold(bold) },
                                onToggleShadow = { enabled -> viewModel.setCaptionShadowEnabled(enabled) }
                            )

                            else -> HighlightTabContent(
                                words = activeClip.words,
                                activeTemplate = activeTemplate,
                                activeOverrides = activeOverrides,
                                isTranscribing = clipTranscriptionState is MainViewModel.ClipTranscriptionState.Running,
                                onToggleWordHighlight = { wordIndex ->
                                    viewModel.toggleWordHighlightSimple(activeClip.id, wordIndex)
                                },
                                onSelectHighlightColor = { argb -> viewModel.setCaptionHighlightColor(argb) },
                                onTranscribeNow = { startTranscriptionFlow() },
                                onAddManualWords = {
                                    manualCaptionDraft = ""
                                    showManualCaptionDialog = true
                                }
                            )
                        }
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

    if (isFullscreenPreview) {
        androidx.activity.compose.BackHandler { isFullscreenPreview = false }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(100f)
                .background(Color.Black)
                .testTag("captions_fullscreen_preview")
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
                showSafeZones = true,
                safeZoneWarning = false,
                sampleAutoContrastLuminance = resolvedAutoContrast,
                captionPosX = resolvedPosX,
                captionPosY = resolvedPosY,
                onSampledLuminance = { sampledLuminance = it },
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { viewModel.clipPlayer.togglePlayPause() }
                        )
                    }
                    .pointerInput(settings.enabled) {
                        if (!settings.enabled) return@pointerInput
                        detectTransformGestures(panZoomLock = false) { _, pan, zoom, _ ->
                            if (pan != Offset.Zero) {
                                val w = previewSize.width.coerceAtLeast(1).toFloat()
                                val h = previewSize.height.coerceAtLeast(1).toFloat()
                                val (clampedX, clampedY) = CaptionSafeZones.clampCaptionPosition(
                                    latestPosX + pan.x / w,
                                    latestPosY + pan.y / h
                                )
                                applyCaptionDragPosition(clampedX, clampedY)
                            }
                            if (abs(zoom - 1f) > 0.002f) {
                                applyCaptionScale(latestSizeScale * zoom)
                            }
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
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
                            clipDurationMs = (activeClip.endMs - activeClip.startMs).coerceAtLeast(100L)
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(20.dp)
                    .size(48.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(Ground.copy(alpha = 0.8f))
                    .clickable { isFullscreenPreview = false }
                    .testTag("captions_fullscreen_close_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Exit fullscreen",
                    tint = TextPrimary,
                    modifier = Modifier.size(24.dp)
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
}
