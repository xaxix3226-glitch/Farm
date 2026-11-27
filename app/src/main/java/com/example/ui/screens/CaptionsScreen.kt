package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.caption.CaptionSafeZones
import com.example.domain.model.ActiveWordMode
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.Word
import com.example.domain.model.WordStyle
import com.example.domain.transcription.ProfanityFilter
import com.example.domain.transcription.TranscriptionLanguages
import com.example.ui.MainViewModel
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.ColorSwatchesRow
import com.example.ui.components.DesignSystemSlider
import com.example.ui.components.FontPickerBottomSheet
import com.example.ui.components.LayoutPreviewFrame
import com.example.ui.components.TranscriptionSettingsSheet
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
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Captions Step (Wizard Step 4):
 * - Top bar: Captions On/Off + "Apply to all clips" + Engine pill
 * - Fixed ~45% height live video preview with real generated captions & direct drag positioning (with center snap guide)
 * - Fixed ~55% bottom rounded Surface with 3 tabs ONLY: Templates | Font | Highlight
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
    val canUndoTranscript by viewModel.canUndoTranscript.collectAsState()
    val canRedoTranscript by viewModel.canRedoTranscript.collectAsState()
    val fontWarnings by FontRepository.activeFontWarnings.collectAsState()

    val currentJob = job ?: return
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId } ?: currentJob.clips.firstOrNull() ?: return
    val settings = currentJob.settings.captionSettings
    val activeOverrides = activeClip.captionStyleOverrides ?: currentJob.captionStyleOverrides ?: currentJob.settings.captionStyleOverrides
    val activeLayout = activeClip.layoutOverride ?: currentJob.settings.layout
    val activeTemplate = remember(settings.templateId) { BuiltInTemplates.getById(settings.templateId) }

    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var showFontSheet by remember { mutableStateOf(false) }
    val fontSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showTranscriptionSheet by remember { mutableStateOf(false) }
    val transcriptionSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showManualCaptionDialog by remember { mutableStateOf(false) }
    var manualCaptionDraft by remember { mutableStateOf("") }
    var editingWordTarget by remember { mutableStateOf<Pair<Int, Word>?>(null) }
    var editingWordSpelling by remember { mutableStateOf("") }
    var micPermissionError by remember { mutableStateOf<String?>(null) }

    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    var isDraggingCaption by remember { mutableStateOf(false) }
    var showCenterSnapGuide by remember { mutableStateOf(false) }
    var sampledLuminance by remember(activeClip.id) { mutableStateOf<Float?>(null) }

    val resolvedShowPunctuation = activeOverrides.showPunctuation
        ?: settings.showPunctuation
        ?: activeTemplate.defaultShowPunctuation
    val resolvedAutoContrast = activeOverrides.autoContrast ?: settings.autoContrast
    val showSafeZones = settings.safeZonesEnabled

    LaunchedEffect(Unit) {
        FontRepository.resolveEmojiTypeface(context)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micPermissionError = null
            viewModel.startMicDictation(appendToCustomWords = true)
        } else {
            micPermissionError = "Microphone permission is needed for online voice input."
        }
    }

    fun onMicButtonClick() {
        if (micDictationState is MainViewModel.MicDictationState.Listening) {
            viewModel.stopMicDictation()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            micPermissionError = null
            viewModel.startMicDictation(appendToCustomWords = true)
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(settings.quality) {
        if (viewModel.whisperModelManager.selectedModelId.value != settings.quality) {
            viewModel.whisperModelManager.selectModel(settings.quality)
        }
    }

    val visibleRealWords = remember(activeClip.words) {
        activeClip.words.filter { !it.outsideClip }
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
    val latestPosX by rememberUpdatedState(resolvedPosX)
    val latestPosY by rememberUpdatedState(resolvedPosY)
    val latestPreviewSize by rememberUpdatedState(previewSize)
    val latestApplyAll by rememberUpdatedState(currentJob.studioApplyToAllClips)

    val captionBoundingBox = remember(
        previewWords,
        activeTemplate,
        settings,
        previewTimeMs,
        previewSize,
        activeClip.manualBreaks,
        activeOverrides
    ) {
        val w = previewSize.width
        val h = previewSize.height
        if (w <= 0 || h <= 0 || !hasPreviewWords) null
        else CaptionRenderer.computeCaptionBoundingBoxNorm(
            context = context,
            words = previewWords,
            template = activeTemplate,
            settings = settings,
            timeMs = previewTimeMs,
            frameW = w,
            frameH = h,
            manualBreaks = activeClip.manualBreaks,
            overrides = activeOverrides
        )
    }
    val safeZoneResult = remember(
        captionBoundingBox,
        resolvedPosX,
        resolvedPosY,
        currentJob.settings.aspect
    ) {
        val aw = currentJob.settings.aspect.width
        val ah = currentJob.settings.aspect.height
        val bbox = captionBoundingBox
        if (bbox != null) {
            CaptionSafeZones.checkBoundingBox(
                normLeft = bbox.left,
                normTop = bbox.top,
                normRight = bbox.right,
                normBottom = bbox.bottom,
                aspectWidth = aw,
                aspectHeight = ah
            )
        } else {
            CaptionSafeZones.checkPoint(
                normX = resolvedPosX,
                normY = resolvedPosY,
                aspectWidth = aw,
                aspectHeight = ah
            )
        }
    }
    val isInUnsafeZone = safeZoneResult.inUnsafeZone
    val unsafeReason = safeZoneResult.violatedLabels.firstOrNull()

    fun applyCaptionDragPosition(x: Float, y: Float) {
        val (clampedX, clampedY) = CaptionSafeZones.clampCaptionPosition(x, y)
        viewModel.updateStudioOverrides { it.copy(positionX = clampedX, positionY = clampedY) }
        if (latestApplyAll) {
            viewModel.setCaptionPosition(clampedX, clampedY)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .testTag("captions_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // COMPACT HEADER STRIP: Captions toggle + Apply to all clips + Engine status pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Captions",
                    fontSize = 13.sp,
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
                        .size(40.dp)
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

        if (fontWarnings.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised)
                    .border(1.dp, Amber.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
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
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text("Dismiss", fontSize = 11.sp, color = TextSecondary)
                }
            }
        }

        // FIXED TOP PREVIEW (~45% height) WITH REAL CLIP CAPTIONS + DIRECT DRAG POSITIONING + SAFE ZONES
        AspectRatioPreviewContainer(
            aspect = currentJob.settings.aspect,
            modifier = Modifier
                .weight(0.45f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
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
                showSafeZones = showSafeZones || (isDraggingCaption && isInUnsafeZone),
                safeZoneWarning = isInUnsafeZone,
                sampleAutoContrastLuminance = resolvedAutoContrast,
                captionPosX = resolvedPosX,
                captionPosY = resolvedPosY,
                onSampledLuminance = { sampledLuminance = it },
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { viewModel.clipPlayer.togglePlayPause() },
                            onDoubleTap = {
                                applyCaptionDragPosition(
                                    CaptionSafeZones.DEFAULT_SAFE_CAPTION_X,
                                    CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y
                                )
                            }
                        )
                    }
                    .pointerInput(settings.enabled, hasPreviewWords) {
                        if (!settings.enabled) return@pointerInput
                        var dragX = CaptionSafeZones.DEFAULT_SAFE_CAPTION_X
                        var dragY = CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y
                        detectDragGestures(
                            onDragStart = {
                                isDraggingCaption = true
                                dragX = latestPosX
                                dragY = latestPosY
                                showCenterSnapGuide = abs(dragX - 0.5f) < 0.025f
                            },
                            onDragEnd = {
                                isDraggingCaption = false
                                showCenterSnapGuide = false
                            },
                            onDragCancel = {
                                isDraggingCaption = false
                                showCenterSnapGuide = false
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val w = latestPreviewSize.width.coerceAtLeast(1).toFloat()
                                val h = latestPreviewSize.height.coerceAtLeast(1).toFloat()
                                val (clampedX, clampedY) = CaptionSafeZones.clampCaptionPosition(
                                    dragX + dragAmount.x / w,
                                    dragY + dragAmount.y / h
                                )
                                dragX = clampedX
                                dragY = clampedY
                                val nearCenter = abs(dragX - 0.5f) < 0.025f
                                showCenterSnapGuide = nearCenter
                                val outX = if (nearCenter) 0.5f else dragX
                                applyCaptionDragPosition(outX, dragY)
                            }
                        )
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

                    // Render real clip captions or live chunk partial words (never sample words)
                    if (settings.enabled && hasPreviewWords) {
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
                            backgroundLuminance = if (resolvedAutoContrast) sampledLuminance else null
                        )
                    }
                }
            }

            // Safe zones overlay toggle pill (top-start so it avoids top-end Demo badge)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (showSafeZones) {
                            if (isInUnsafeZone) ErrorRed.copy(alpha = 0.85f) else Accent.copy(alpha = 0.28f)
                        } else {
                            Ground.copy(alpha = 0.72f)
                        }
                    )
                    .border(
                        width = 1.dp,
                        color = if (showSafeZones) (if (isInUnsafeZone) ErrorRed else Accent) else DividerColor,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .clickable { viewModel.setSafeZonesEnabled(!showSafeZones) }
                    .padding(horizontal = 9.dp, vertical = 5.dp)
                    .testTag("captions_safe_zones_toggle")
            ) {
                Text(
                    text = "Safe zones",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        showSafeZones && isInUnsafeZone -> Color.White
                        showSafeZones -> Accent
                        else -> TextSecondary
                    }
                )
            }

            if ((showSafeZones || isDraggingCaption) && isInUnsafeZone) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(ErrorRed.copy(alpha = 0.90f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("captions_unsafe_zone_warning")
                ) {
                    Text(
                        text = "Unsafe area (${unsafeReason ?: "Edge"})",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // BOTTOM ROUNDED SURFACE PANEL (~55% height): 3 TABS ONLY (Templates | Font | Highlight)
        Column(
            modifier = Modifier
                .weight(0.55f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Surface)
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
                                color = if (selectedTabIndex == idx) Accent else TextSecondary
                            )
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("captions_tab_${title.lowercase()}")
                    )
                }
            }

            // ONLY the panel below the tabs scrolls
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (selectedTabIndex) {
                    0 -> TemplatesTabContent(
                        activeTemplateId = settings.templateId,
                        settings = settings,
                        customWords = currentJob.settings.customWords,
                        allClipWords = activeClip.words,
                        visibleWordCount = visibleRealWords.size,
                        clipHasTranscriptHash = activeClip.transcriptHash != null,
                        detectedLanguageCode = activeClip.detectedLanguageCode,
                        detectedLanguageConfidence = activeClip.detectedLanguageConfidence,
                        canUndoTranscript = canUndoTranscript,
                        canRedoTranscript = canRedoTranscript,
                        downloadedModelIds = downloadedModelIds,
                        networkStatus = networkStatus,
                        clipTranscriptionState = clipTranscriptionState,
                        micDictationState = micDictationState,
                        micPermissionError = micPermissionError,
                        onSelectTemplate = { tplId -> viewModel.setCaptionTemplate(tplId) },
                        onSelectMode = { mode ->
                            viewModel.setTranscriptionMode(mode)
                            if (mode == TranscriptionMode.ON_DEVICE_WHISPER &&
                                !downloadedModelIds.contains(settings.quality)
                            ) {
                                showTranscriptionSheet = true
                            }
                        },
                        onSelectQuality = { key ->
                            viewModel.selectWhisperModel(key)
                            if (settings.mode == TranscriptionMode.ON_DEVICE_WHISPER &&
                                !downloadedModelIds.contains(key)
                            ) {
                                showTranscriptionSheet = true
                            }
                        },
                        onSelectLanguageCode = { langCode -> viewModel.setCaptionLanguageCode(langCode) },
                        onToggleCensorProfanity = { enabled -> viewModel.setCensorProfanity(enabled) },
                        onCancelTranscription = { viewModel.cancelActiveTranscription(clearError = true) },
                        onRetryTranscription = {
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
                        },
                        onChooseEngine = {
                            viewModel.clearClipTranscriptionError()
                            viewModel.requestTranscriptionChooser(
                                MainViewModel.PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP,
                                activeClip.id
                            )
                        },
                        onSyncMsChange = { viewModel.setCaptionSyncMs(it) },
                        onCustomWordsChange = { viewModel.setCustomWords(it) },
                        onMicClick = { onMicButtonClick() },
                        onOpenManualCaptionDialog = {
                            manualCaptionDraft = ""
                            showManualCaptionDialog = true
                        },
                        onUndoTranscript = { viewModel.undoTranscriptEdit(activeClip.id) },
                        onRedoTranscript = { viewModel.redoTranscriptEdit(activeClip.id) },
                        onTapWord = { wordIndex -> viewModel.toggleWordCensor(activeClip.id, wordIndex) },
                        onLongPressWord = { wordIndex, word ->
                            editingWordTarget = wordIndex to word
                            editingWordSpelling = word.text
                        }
                    )

                    1 -> FontTabContent(
                        template = activeTemplate,
                        settings = settings,
                        overrides = activeOverrides,
                        applyAllClips = currentJob.studioApplyToAllClips,
                        resolvedShowPunctuation = resolvedShowPunctuation,
                        onOpenFontPicker = { showFontSheet = true },
                        onSelectFontWeight = { weight -> viewModel.setCaptionFontWeight(weight) },
                        onUpdateOverrides = { transform -> viewModel.updateStudioOverrides(transform) },
                        onUpdateGlobalSizeScale = { scale -> viewModel.setCaptionSizeScale(scale) },
                        onWordsPerCaptionChange = { count -> viewModel.setWordsPerCaption(count) },
                        onToggleShowPunctuation = { enabled -> viewModel.setShowPunctuation(enabled) }
                    )

                    else -> HighlightTabContent(
                        template = activeTemplate,
                        overrides = activeOverrides,
                        resolvedAutoContrast = resolvedAutoContrast,
                        onToggleAutoContrast = { enabled -> viewModel.setAutoContrast(enabled) },
                        onUpdateOverrides = { transform -> viewModel.updateStudioOverrides(transform) },
                        onInsertEmoji = { emoji -> viewModel.insertEmojiOnWord(activeClip.id, -1, emoji) },
                        onResetStyle = { viewModel.resetStudioToTemplate() }
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
    }

    if (showFontSheet) {
        val currentFontId = activeOverrides.fontId ?: settings.fontIdOverride ?: activeTemplate.fontRef
        FontPickerBottomSheet(
            currentFontId = currentFontId,
            onFontSelected = { fontId ->
                viewModel.updateStudioOverrides { it.copy(fontId = fontId) }
                if (currentJob.studioApplyToAllClips) {
                    viewModel.setCaptionFont(fontId)
                }
            },
            onDismiss = { showFontSheet = false },
            sheetState = fontSheetState
        )
    }

    if (showManualCaptionDialog) {
        AlertDialog(
            onDismissRequest = { showManualCaptionDialog = false },
            containerColor = Surface,
            title = {
                Text(
                    text = "Add captions manually",
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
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

    editingWordTarget?.let { (wordIndex, targetWord) ->
        AlertDialog(
            onDismissRequest = { editingWordTarget = null },
            containerColor = Surface,
            title = {
                Text(
                    text = "Edit Word Spelling",
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Edit this word or save it to Custom words for all clips.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = editingWordSpelling,
                        onValueChange = { editingWordSpelling = it },
                        singleLine = true,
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
                            .testTag("word_edit_input")
                    )
                    Button(
                        onClick = {
                            viewModel.alwaysSpellThisWay(activeClip.id, wordIndex, editingWordSpelling)
                            editingWordTarget = null
                        },
                        enabled = editingWordSpelling.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("always_spell_this_way_button")
                    ) {
                        Text("Always spell this way", fontWeight = FontWeight.Bold)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(
                            onClick = {
                                viewModel.deleteWord(activeClip.id, wordIndex)
                                editingWordTarget = null
                            },
                            modifier = Modifier.testTag("delete_word_button")
                        ) {
                            Text("Delete", color = ErrorRed, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                            onClick = {
                                viewModel.toggleWordCensor(activeClip.id, wordIndex)
                                editingWordTarget = null
                            }
                        ) {
                            val currentlyCensored = ProfanityFilter.isWordCensored(targetWord, settings.censorProfanity)
                            Text(
                                text = if (currentlyCensored) "Uncensor word" else "Censor word",
                                color = Amber,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateWordText(activeClip.id, wordIndex, editingWordSpelling)
                        editingWordTarget = null
                    },
                    enabled = editingWordSpelling.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = Accent),
                    modifier = Modifier.testTag("save_word_edit_button")
                ) {
                    Text("Save once", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingWordTarget = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            modifier = Modifier.testTag("word_action_dialog")
        )
    }

    if (pendingRegenerateClipId != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissRegenerateWarning() },
            containerColor = Surface,
            title = {
                Text(
                    text = "Manual edits will be lost",
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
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
            onDismissMicStatus = { viewModel.dismissMicDictationStatus() }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun TemplatesTabContent(
    activeTemplateId: String,
    settings: CaptionSettings,
    customWords: String,
    allClipWords: List<Word>,
    visibleWordCount: Int,
    clipHasTranscriptHash: Boolean,
    detectedLanguageCode: String?,
    detectedLanguageConfidence: Float?,
    canUndoTranscript: Boolean,
    canRedoTranscript: Boolean,
    downloadedModelIds: Set<String>,
    networkStatus: NetworkStatus,
    clipTranscriptionState: MainViewModel.ClipTranscriptionState,
    micDictationState: MainViewModel.MicDictationState,
    micPermissionError: String?,
    onSelectTemplate: (String) -> Unit,
    onSelectMode: (TranscriptionMode) -> Unit,
    onSelectQuality: (String) -> Unit,
    onSelectLanguageCode: (String) -> Unit,
    onToggleCensorProfanity: (Boolean) -> Unit,
    onCancelTranscription: () -> Unit,
    onRetryTranscription: () -> Unit,
    onChooseEngine: () -> Unit,
    onSyncMsChange: (Long) -> Unit,
    onCustomWordsChange: (String) -> Unit,
    onMicClick: () -> Unit,
    onOpenManualCaptionDialog: () -> Unit,
    onUndoTranscript: () -> Unit,
    onRedoTranscript: () -> Unit,
    onTapWord: (Int) -> Unit,
    onLongPressWord: (Int, Word) -> Unit
) {
    var languageMenuExpanded by remember { mutableStateOf(false) }

    // 1. Horizontal Carousel of the 8 Built-In Templates with live animated previews
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("templates_carousel"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(horizontal = 2.dp)
    ) {
        items(BuiltInTemplates.TEMPLATES, key = { it.id }) { tpl ->
            TemplatePreviewCard(
                template = tpl,
                isSelected = tpl.id == activeTemplateId,
                onClick = { onSelectTemplate(tpl.id) }
            )
        }
    }

    if (!settings.enabled) {
        Text(
            text = "Captions are turned off. Enable Captions above to transcribe and style.",
            fontSize = 12.sp,
            color = TextSecondary
        )
        return
    }

    // 2. Live Transcription Status & Retry Card
    when (clipTranscriptionState) {
        is MainViewModel.ClipTranscriptionState.Running -> {
            var nowMs by remember(clipTranscriptionState.startedAtMs) {
                mutableLongStateOf(System.currentTimeMillis())
            }
            LaunchedEffect(clipTranscriptionState.startedAtMs) {
                while (true) {
                    nowMs = System.currentTimeMillis()
                    kotlinx.coroutines.delay(250L)
                }
            }
            val pct = (clipTranscriptionState.progress * 100f).toInt().coerceIn(0, 100)
            val elapsedSec = ((nowMs - clipTranscriptionState.startedAtMs).coerceAtLeast(0L) / 1000L)
            val isStalled = !clipTranscriptionState.isGranular ||
                (nowMs - clipTranscriptionState.lastProgressAtMs) > 1500L

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Raised)
                    .padding(12.dp)
                    .testTag("captions_transcribing_indicator"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        color = Accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${clipTranscriptionState.stageLabel} $pct% (clip ${clipTranscriptionState.clipIndex} of ${clipTranscriptionState.totalClips})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        val detailLine = buildString {
                            append(clipTranscriptionState.modeLabel)
                            if (clipTranscriptionState.totalAudioSec > 0f) {
                                append(" • ")
                                append(
                                    String.format(
                                        java.util.Locale.US,
                                        "%.0fs / %.0fs audio",
                                        clipTranscriptionState.transcribedAudioSec,
                                        clipTranscriptionState.totalAudioSec
                                    )
                                )
                            }
                        }
                        Text(
                            text = detailLine,
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                        if (isStalled) {
                            Text(
                                text = "Still working... ${elapsedSec}s",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = Accent,
                                modifier = Modifier.testTag("captions_still_working_text")
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onCancelTranscription,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("captions_cancel_transcription_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel transcription",
                            tint = ErrorRed,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Cancel", fontSize = 11.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (isStalled) {
                    LinearProgressIndicator(
                        color = Accent,
                        trackColor = Surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { clipTranscriptionState.progress.coerceIn(0f, 1f) },
                        color = Accent,
                        trackColor = Surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                }
            }
        }

        is MainViewModel.ClipTranscriptionState.Error -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Raised)
                    .border(1.dp, ErrorRed.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(12.dp)
                    .testTag("captions_transcription_error_card"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Error,
                        contentDescription = null,
                        tint = ErrorRed,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = clipTranscriptionState.message,
                        fontSize = 12.sp,
                        color = TextPrimary,
                        lineHeight = 16.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onRetryTranscription,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("captions_retry_button")
                    ) {
                        Text("Retry", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onChooseEngine,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("captions_switch_engine_button")
                    ) {
                        Text("Choose engine", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                }
            }
        }

        else -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Raised)
                    .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = when {
                        visibleWordCount > 0 -> "Captions ready: $visibleWordCount words"
                        clipTranscriptionState is MainViewModel.ClipTranscriptionState.Success ->
                            if (clipTranscriptionState.totalJobWords > 0) {
                                "Captions ready: ${clipTranscriptionState.totalJobWords} words"
                            } else {
                                "Captions ready: 0 words"
                            }
                        settings.mode == TranscriptionMode.ON_DEVICE_WHISPER &&
                            !downloadedModelIds.contains(settings.quality) ->
                            "Download selected model to transcribe"
                        else -> "Captions ready when transcribed"
                    },
                    fontSize = 12.sp,
                    color = if (visibleWordCount > 0 || clipTranscriptionState is MainViewModel.ClipTranscriptionState.Success) Accent else TextSecondary,
                    fontWeight = if (visibleWordCount > 0 || clipTranscriptionState is MainViewModel.ClipTranscriptionState.Success) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                        .testTag("captions_status_summary_text")
                )
                Button(
                    onClick = onRetryTranscription,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("captions_retry_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Retry", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            val isSpeechEmptyAfterRun = visibleWordCount == 0 && (
                (clipTranscriptionState as? MainViewModel.ClipTranscriptionState.Success)?.isSpeechEmpty == true ||
                    clipHasTranscriptHash
                )
            if (isSpeechEmptyAfterRun) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Raised)
                        .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("captions_no_speech_card"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "No speech detected in this clip",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Button(
                        onClick = onOpenManualCaptionDialog,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("captions_add_manual_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add captions manually", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    // Low-confidence language banner (when Auto-detect is unsure)
    val confVal = (clipTranscriptionState as? MainViewModel.ClipTranscriptionState.Success)?.languageConfidence
        ?: detectedLanguageConfidence
    val detLang = (clipTranscriptionState as? MainViewModel.ClipTranscriptionState.Success)?.detectedLanguageCode
        ?: detectedLanguageCode
    val showLowConfBanner = TranscriptionLanguages.normalizeCode(settings.languageCode) == TranscriptionLanguages.AUTO_DETECT_CODE &&
        visibleWordCount > 0 &&
        confVal != null &&
        confVal < TranscriptionLanguages.LOW_CONFIDENCE_THRESHOLD
    if (showLowConfBanner) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Raised)
                .border(1.dp, Amber.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("captions_low_confidence_language_banner"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Default.Warning, contentDescription = "Low language confidence", tint = Amber, modifier = Modifier.size(16.dp))
            val langDesc = TranscriptionLanguages.displayNameFor(detLang)
            Text(
                text = "Low confidence (${(confVal!! * 100f).toInt()}%) detecting $langDesc. Pick language manually if wrong.",
                fontSize = 11.sp,
                color = Amber,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = { languageMenuExpanded = true },
                modifier = Modifier.testTag("captions_pick_language_quick_button")
            ) {
                Text("Pick", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Accent)
            }
        }
    }

    // 3. Engine Mode + Quality + Language Selector + Censor Toggle
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Transcription Engine",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextSecondary
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Raised)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                TranscriptionMode.ONLINE_CLOUD to "Online · mobile data",
                TranscriptionMode.ON_DEVICE_WHISPER to "On device"
            ).forEach { (mode, label) ->
                val isSel = settings.mode == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSel) Surface else Color.Transparent)
                        .clickable { onSelectMode(mode) }
                        .testTag("caption_mode_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSel) Accent else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Raised)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("fast" to "Fast", "accurate" to "Accurate", "best" to "Best").forEach { (key, label) ->
                val isSelected = settings.quality == key
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) Surface else Color.Transparent)
                        .clickable { onSelectQuality(key) }
                        .testTag("quality_option_$key"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) Accent else TextSecondary
                    )
                }
            }
        }

        // Language selector row
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised)
                    .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                    .clickable { languageMenuExpanded = true }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("captions_language_selector"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Language,
                        contentDescription = "Language",
                        tint = Accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Language",
                        fontSize = 12.sp,
                        color = TextSecondary,
                        fontWeight = FontWeight.Medium
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = TranscriptionLanguages.displayNameFor(settings.languageCode),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            DropdownMenu(
                expanded = languageMenuExpanded,
                onDismissRequest = { languageMenuExpanded = false },
                containerColor = Raised
            ) {
                TranscriptionLanguages.SUPPORTED_LANGUAGES.forEach { lang ->
                    val isCurrent = TranscriptionLanguages.normalizeCode(settings.languageCode) == lang.code
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (lang.isRtl) "${lang.displayName} (RTL)" else lang.displayName,
                                color = if (isCurrent) Accent else TextPrimary,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 13.sp
                            )
                        },
                        onClick = {
                            languageMenuExpanded = false
                            onSelectLanguageCode(lang.code)
                        },
                        modifier = Modifier.testTag("language_option_${lang.code}")
                    )
                }
            }
        }

        // Censor profanity toggle row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Raised)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Censor profanity",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary
            )
            Switch(
                checked = settings.censorProfanity,
                onCheckedChange = onToggleCensorProfanity,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Ground,
                    checkedTrackColor = Accent,
                    uncheckedThumbColor = TextSecondary,
                    uncheckedTrackColor = Surface
                ),
                modifier = Modifier.testTag("captions_censor_profanity_switch")
            )
        }
    }

    // 4. Sync Slider (-300..+300 ms)
    DesignSystemSlider(
        label = "Sync",
        value = settings.syncMs.toFloat(),
        onValueChange = { s ->
            val rounded = ((s.toInt() / 10) * 10).toLong()
            onSyncMsChange(rounded)
        },
        valueRange = -300f..300f,
        valueText = "${if (settings.syncMs > 0) "+" else ""}${settings.syncMs} ms"
    )

    // 5. Custom Words + Mic Dictation
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Custom Words",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextSecondary
            )
            Text(
                text = "Mic goes online",
                fontSize = 11.sp,
                color = Accent
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = customWords,
                onValueChange = onCustomWordsChange,
                placeholder = { Text("Names, brands, terms...", color = TextSecondary, fontSize = 12.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = Raised,
                    focusedContainerColor = Raised,
                    unfocusedContainerColor = Raised
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("custom_words_input")
            )
            val isListening = micDictationState is MainViewModel.MicDictationState.Listening
            val isProcessingMic = micDictationState is MainViewModel.MicDictationState.ProcessingOnline
            IconButton(
                onClick = onMicClick,
                enabled = !isProcessingMic,
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isListening) ErrorRed else Raised)
                    .testTag("captions_mic_dictate_button")
            ) {
                when {
                    isProcessingMic -> CircularProgressIndicator(
                        color = Accent,
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    isListening -> Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = "Stop microphone dictation",
                        tint = OnAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    else -> Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = "Speak custom words",
                        tint = Accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        if (micPermissionError != null) {
            Text(micPermissionError, fontSize = 11.sp, color = ErrorRed)
        }
        when (micDictationState) {
            is MainViewModel.MicDictationState.Listening -> {
                Text(micDictationState.prompt, fontSize = 11.sp, color = Accent, fontWeight = FontWeight.Medium)
            }
            is MainViewModel.MicDictationState.ProcessingOnline -> {
                Text("Transcribing mic audio (${networkStatus.label})...", fontSize = 11.sp, color = Accent)
            }
            is MainViewModel.MicDictationState.Error -> {
                Text(
                    text = micDictationState.message,
                    fontSize = 11.sp,
                    color = ErrorRed,
                    modifier = Modifier.testTag("captions_mic_error_text")
                )
            }
            is MainViewModel.MicDictationState.Success -> {
                Text("Added from mic: ${micDictationState.text}", fontSize = 11.sp, color = Accent)
            }
            MainViewModel.MicDictationState.Idle -> Unit
        }
    }

    // 6. Interactive Transcript Editor (Tap = Censor toggle, Long-press = Always spell this way, Undo/Redo, Add)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Raised)
            .padding(10.dp)
            .testTag("captions_transcript_editor"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Transcript Words ($visibleWordCount)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "Tap to censor • Long-press to spell/edit",
                    fontSize = 10.sp,
                    color = TextSecondary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onUndoTranscript,
                    enabled = canUndoTranscript,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("captions_undo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = "Undo transcript edit",
                        tint = if (canUndoTranscript) Accent else TextSecondary.copy(alpha = 0.35f),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onRedoTranscript,
                    enabled = canRedoTranscript,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("captions_redo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Redo,
                        contentDescription = "Redo transcript edit",
                        tint = if (canRedoTranscript) Accent else TextSecondary.copy(alpha = 0.35f),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onOpenManualCaptionDialog,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("captions_inline_add_manual_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Add manual caption words",
                        tint = Accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        val indexedVisible = remember(allClipWords) {
            allClipWords.mapIndexedNotNull { idx, word ->
                if (word.outsideClip) null else idx to word
            }
        }
        if (indexedVisible.isEmpty()) {
            Text(
                text = "No words yet. Tap + to add captions manually.",
                fontSize = 11.sp,
                color = TextSecondary
            )
        } else {
            val isRtlTranscript = remember(settings.languageCode, detectedLanguageCode, indexedVisible) {
                TranscriptionLanguages.isRtlLanguage(settings.languageCode) ||
                    TranscriptionLanguages.isRtlLanguage(detectedLanguageCode) ||
                    indexedVisible.any { (_, w) -> TranscriptionLanguages.containsRtlText(w.text) }
            }
            CompositionLocalProvider(
                LocalLayoutDirection provides if (isRtlTranscript) LayoutDirection.Rtl else LayoutDirection.Ltr
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    indexedVisible.forEach { (origIndex, word) ->
                        val isCensored = ProfanityFilter.isWordCensored(word, settings.censorProfanity)
                        val display = ProfanityFilter.resolveDisplayText(word, settings.censorProfanity)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isCensored) Surface else Ground)
                                .border(
                                    width = 1.dp,
                                    color = if (isCensored) Amber else DividerColor,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .combinedClickable(
                                    onClick = { onTapWord(origIndex) },
                                    onLongClick = { onLongPressWord(origIndex, word) }
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("transcript_word_chip_$origIndex")
                        ) {
                            Text(
                                text = display,
                                fontSize = 12.sp,
                                fontWeight = if (isCensored) FontWeight.Bold else FontWeight.Medium,
                                color = if (isCensored) Amber else TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TemplatePreviewCard(
    template: CaptionTemplate,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val loopDurationMs = 2200L
    val infiniteTransition = rememberInfiniteTransition(label = "template_preview_${template.id}")
    val animProgressMs by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = loopDurationMs.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = loopDurationMs.toInt(), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "template_preview_ms_${template.id}"
    )

    val sampleWords = remember(template.id) {
        if (template.id == "single_word_calm") {
            listOf(
                Word("Works", 120L, 980L),
                Word("Clean", 1100L, 2000L)
            )
        } else {
            val isTypo = template.id == "typographic"
            listOf(
                Word("This", 120L, 680L, style = if (isTypo) WordStyle(isKey = false) else null),
                Word("actually", 700L, 1340L, style = if (isTypo) WordStyle(isKey = true) else null),
                Word("works", 1360L, 2050L, style = if (isTypo) WordStyle(isKey = false) else null)
            )
        }
    }
    val previewSettings = remember(template.id) {
        CaptionSettings(
            enabled = true,
            templateId = template.id,
            positionX = 0.5f,
            positionY = 0.54f,
            sizeScale = 1.15f
        )
    }
    val previewOverrides = remember(template.id) {
        CaptionStyleOverrides(positionX = 0.5f, positionY = 0.54f, sizeScale = 1.15f)
    }

    Column(
        modifier = Modifier
            .width(128.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Ground)
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) Accent else DividerColor,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(8.dp)
            .testTag("caption_template_card_${template.id}"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF0A0B0E)),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                CaptionRenderer.drawCaptions(
                    context = context,
                    canvas = drawContext.canvas.nativeCanvas,
                    words = sampleWords,
                    template = template,
                    settings = previewSettings,
                    timeMs = animProgressMs.toLong(),
                    frameW = size.width.toInt(),
                    frameH = size.height.toInt(),
                    overrides = previewOverrides
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = template.name,
                fontSize = 11.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) Accent else TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Selected template",
                    tint = Accent,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
private fun FontTabContent(
    template: CaptionTemplate,
    settings: CaptionSettings,
    overrides: CaptionStyleOverrides,
    applyAllClips: Boolean,
    resolvedShowPunctuation: Boolean,
    onOpenFontPicker: () -> Unit,
    onSelectFontWeight: (Int?) -> Unit,
    onUpdateOverrides: ((CaptionStyleOverrides) -> CaptionStyleOverrides) -> Unit,
    onUpdateGlobalSizeScale: (Float) -> Unit,
    onWordsPerCaptionChange: (Int) -> Unit,
    onToggleShowPunctuation: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val resolvedFontId = overrides.fontId ?: settings.fontIdOverride ?: template.fontRef
    val fontDisplayName = remember(resolvedFontId) {
        FontRepository.getDisplayName(context, resolvedFontId)
    }

    // Font Selector Row
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(Raised)
            .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
            .clickable(onClick = onOpenFontPicker)
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .testTag("studio_font_picker_button"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.FontDownload,
                contentDescription = "Choose font",
                tint = Accent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Font",
                fontSize = 13.sp,
                color = TextSecondary,
                fontWeight = FontWeight.Medium
            )
        }
        Text(
            text = fontDisplayName,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
    }

    // Weight Selector: 400 | 600 | 700 | 800
    val activeWeight = overrides.fontWeight ?: 700
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Weight", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                400 to "Regular",
                600 to "Semi",
                700 to "Bold",
                800 to "Extra"
            ).forEach { (weightValue, label) ->
                val selected = activeWeight == weightValue
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Raised else Ground)
                        .then(if (selected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(10.dp)) else Modifier)
                        .clickable { onSelectFontWeight(weightValue) }
                        .testTag("font_weight_$weightValue"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = when (weightValue) {
                            400 -> FontWeight.Normal
                            600 -> FontWeight.SemiBold
                            700 -> FontWeight.Bold
                            else -> FontWeight.ExtraBold
                        },
                        color = if (selected) Accent else TextPrimary,
                        maxLines = 1
                    )
                }
            }
        }
    }

    // Case Toggle: Aa | Aa Bb | AA | aa
    val activeCase = overrides.textCase ?: if (template.allCaps) "UPPER" else "ORIGINAL"
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Case", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "ORIGINAL" to "Aa",
                "TITLE" to "Aa Bb",
                "UPPER" to "AA",
                "LOWER" to "aa"
            ).forEach { (caseKey, label) ->
                val selected = activeCase == caseKey
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Raised else Ground)
                        .then(if (selected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(10.dp)) else Modifier)
                        .clickable { onUpdateOverrides { it.copy(textCase = caseKey) } }
                        .testTag("font_case_${caseKey.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) Accent else TextPrimary,
                        maxLines = 1
                    )
                }
            }
        }
    }

    // Show punctuation toggle (off by default: strips commas & periods cleanly while keeping !, ?, 3.5, and emojis)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Raised)
            .clickable { onToggleShowPunctuation(!resolvedShowPunctuation) }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp)
        ) {
            Text(
                text = "Show punctuation",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary
            )
            Text(
                text = "Keep commas and periods",
                fontSize = 10.sp,
                color = TextSecondary
            )
        }
        Switch(
            checked = resolvedShowPunctuation,
            onCheckedChange = onToggleShowPunctuation,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Ground,
                checkedTrackColor = Accent,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Surface
            ),
            modifier = Modifier.testTag("captions_show_punctuation_switch")
        )
    }

    // Words per caption (1..6, default 3; Single Word template ignores it)
    val isSingleWordTemplate = template.groupMode == CaptionGroupMode.SINGLE_WORD
    val wordsPerCaption = settings.wordsPerCaption.coerceIn(1, 6)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Words per caption",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isSingleWordTemplate) TextSecondary.copy(alpha = 0.6f) else TextSecondary
            )
            Text(
                text = if (isSingleWordTemplate) "1 (Single Word)" else "$wordsPerCaption",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (isSingleWordTemplate) TextSecondary else Accent
            )
        }
        Slider(
            value = wordsPerCaption.toFloat(),
            onValueChange = { v -> onWordsPerCaptionChange(v.roundToInt().coerceIn(1, 6)) },
            valueRange = 1f..6f,
            steps = 4,
            enabled = !isSingleWordTemplate,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Accent,
                inactiveTrackColor = Raised
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("studio_words_per_caption_slider")
        )
        if (isSingleWordTemplate) {
            Text(
                text = "Ignored by the Single Word template.",
                fontSize = 11.sp,
                color = TextSecondary
            )
        }
    }

    // Size Scale (0.7..1.5x)
    val activeSizeScale = (overrides.sizeScale ?: settings.sizeScale).coerceIn(0.7f, 1.5f)
    DesignSystemSlider(
        label = "Size",
        value = activeSizeScale,
        onValueChange = { s ->
            val clamped = (s * 20f).roundToInt() / 20f
            onUpdateOverrides { it.copy(sizeScale = clamped) }
            if (applyAllClips) {
                onUpdateGlobalSizeScale(clamped)
            }
        },
        valueRange = 0.7f..1.5f,
        valueText = "${String.format(java.util.Locale.US, "%.2f", activeSizeScale)}x"
    )

    // Text Color
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Text color", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        ColorSwatchesRow(
            selectedArgb = overrides.textColor,
            onSelectArgb = { argb -> onUpdateOverrides { it.copy(textColor = argb) } },
            testTagPrefix = "text_color_swatch"
        )
    }

    // Text Opacity
    val textOpacity = (overrides.textOpacity ?: 1.0f).coerceIn(0.2f, 1.0f)
    DesignSystemSlider(
        label = "Text opacity",
        value = textOpacity,
        onValueChange = { v ->
            val rounded = ((v * 20f).roundToInt() / 20f).coerceIn(0.2f, 1.0f)
            onUpdateOverrides { it.copy(textOpacity = rounded) }
        },
        valueRange = 0.2f..1.0f,
        valueText = "${(textOpacity * 100f).roundToInt()}%"
    )

    // Letter Spacing
    val letterSpacing = (overrides.letterSpacing ?: 0f).coerceIn(-0.05f, 0.25f)
    DesignSystemSlider(
        label = "Letter spacing",
        value = letterSpacing,
        onValueChange = { v ->
            val rounded = ((v * 100f).roundToInt() / 100f).coerceIn(-0.05f, 0.25f)
            onUpdateOverrides { it.copy(letterSpacing = rounded) }
        },
        valueRange = -0.05f..0.25f,
        valueText = "${if (letterSpacing >= 0f) "+" else ""}${String.format(java.util.Locale.US, "%.2f", letterSpacing)} em"
    )

    // Word Spacing (-0.10 to +0.60 em)
    val wordSpacing = (overrides.wordSpacing ?: 0f).coerceIn(-0.10f, 0.60f)
    DesignSystemSlider(
        label = "Word spacing",
        value = wordSpacing,
        onValueChange = { v ->
            val rounded = ((v * 20f).roundToInt() / 20f).coerceIn(-0.10f, 0.60f)
            onUpdateOverrides { it.copy(wordSpacing = rounded) }
        },
        valueRange = -0.10f..0.60f,
        valueText = "${if (wordSpacing >= 0f) "+" else ""}${String.format(java.util.Locale.US, "%.2f", wordSpacing)} em",
        modifier = Modifier.testTag("studio_word_spacing_slider")
    )

    // Line Spacing (0.9 to 2.0x)
    val lineSpacing = (overrides.lineSpacing ?: 1.2f).coerceIn(0.9f, 2.0f)
    DesignSystemSlider(
        label = "Line spacing",
        value = lineSpacing,
        onValueChange = { v ->
            val rounded = ((v * 20f).roundToInt() / 20f).coerceIn(0.9f, 2.0f)
            onUpdateOverrides { it.copy(lineSpacing = rounded) }
        },
        valueRange = 0.9f..2.0f,
        valueText = "${String.format(java.util.Locale.US, "%.2f", lineSpacing)}x"
    )
}

@Composable
private fun HighlightTabContent(
    template: CaptionTemplate,
    overrides: CaptionStyleOverrides,
    resolvedAutoContrast: Boolean,
    onToggleAutoContrast: (Boolean) -> Unit,
    onUpdateOverrides: ((CaptionStyleOverrides) -> CaptionStyleOverrides) -> Unit,
    onInsertEmoji: (String) -> Unit,
    onResetStyle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Raised)
            .clickable { onToggleAutoContrast(!resolvedAutoContrast) }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp)
        ) {
            Text(
                text = "Auto contrast",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary
            )
            Text(
                text = "Strengthen outline over bright video",
                fontSize = 10.sp,
                color = TextSecondary
            )
        }
        Switch(
            checked = resolvedAutoContrast,
            onCheckedChange = onToggleAutoContrast,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Ground,
                checkedTrackColor = Accent,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Surface
            ),
            modifier = Modifier.testTag("captions_auto_contrast_switch")
        )
    }

    val activeStyle = overrides.activeWordStyle ?: template.activeWord
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Active word style", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                ActiveWordMode.COLOR to "Color",
                ActiveWordMode.BOX to "Box",
                ActiveWordMode.UNDERLINE to "Line",
                ActiveWordMode.SCALE to "Scale",
                ActiveWordMode.NONE to "None"
            ).forEach { (mode, label) ->
                val selected = activeStyle == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Raised else Ground)
                        .then(if (selected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(10.dp)) else Modifier)
                        .clickable { onUpdateOverrides { it.copy(activeWordStyle = mode) } }
                        .testTag("active_word_style_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) Accent else TextPrimary,
                        maxLines = 1
                    )
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Highlight color", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        ColorSwatchesRow(
            selectedArgb = overrides.highlightColor,
            onSelectArgb = { argb -> onUpdateOverrides { it.copy(highlightColor = argb) } },
            testTagPrefix = "highlight_color_swatch"
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Emphasis color", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        Text(
            text = "Optional color override for emphasized/key words",
            fontSize = 11.sp,
            color = TextSecondary
        )
        ColorSwatchesRow(
            selectedArgb = overrides.emphasisColor,
            onSelectArgb = { argb -> onUpdateOverrides { it.copy(emphasisColor = argb) } },
            testTagPrefix = "emphasis_color_swatch"
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Stamp emoji on active word", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val emojis = listOf("🔥", "💯", "🚀", "😂", "👀", "✨")
            emojis.forEachIndexed { idx, emoji ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Ground)
                        .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                        .clickable { onInsertEmoji(emoji) }
                        .testTag("highlight_emoji_chip_$idx"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = emoji, fontSize = 18.sp)
                }
            }
        }
    }

    TextButton(
        onClick = onResetStyle,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("studio_reset_template_button")
    ) {
        Text(
            text = "Reset style to template default",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = Accent
        )
    }
}
