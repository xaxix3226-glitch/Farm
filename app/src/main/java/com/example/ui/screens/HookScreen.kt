package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.example.ui.screens.hook.FlashSoundRow
import com.example.ui.screens.hook.SfxTrayContent
import com.example.domain.model.SoundCue
import com.example.audio.SoundLibrary
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.caption.HookTitleRenderer
import com.example.domain.model.AspectRatio
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.Clip
import com.example.domain.model.ColorAdjustments
import com.example.domain.model.FLASH_COLOR_OPTIONS
import com.example.domain.model.FLASH_DEFAULT_INTENSITY
import com.example.domain.model.FLASH_DURATION_SEC
import com.example.domain.model.FLASH_MAX_INTENSITY
import com.example.domain.model.FLASH_MIN_INTENSITY
import com.example.domain.model.HookPositionPreset
import com.example.domain.model.HookTitle
import com.example.domain.model.Layout
import com.example.domain.transcription.PauseDetector
import com.example.ui.MainViewModel
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.FontPickerBottomSheet
import com.example.ui.components.FullColorPickerDialog
import com.example.ui.components.LayoutPreviewFrame
import com.example.ui.screens.hook.HookEditorTool
import com.example.ui.screens.hook.HookFlashTrayContent
import com.example.ui.screens.hook.HookSlimTimeline
import com.example.ui.screens.hook.HookStyleTrayContent
import com.example.ui.screens.hook.HookTextSubTab
import com.example.ui.screens.hook.HookTextTrayContent
import com.example.ui.screens.hook.HookTopBar
import com.example.ui.screens.hook.HookVerticalRail
import com.example.ui.screens.hook.PostTextTabContent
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
import com.example.util.FontCategory
import com.example.util.FontRepository
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HookScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit = { viewModel.prevStep() },
    onClose: (() -> Unit)? = null,
    onNext: () -> Unit = { viewModel.nextStep() },
    onSaveAsTemplate: (() -> Unit)? = null,
    isBatchClipEdit: Boolean = false
) {
    val context = LocalContext.current
    val job by viewModel.currentJob.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val layoutFallbackMessage by viewModel.layoutFallbackMessage.collectAsState()
    val videoEffectsError by viewModel.clipPlayer.videoEffectsError.collectAsState()
    val isColorHoldToCompare by viewModel.isColorHoldToCompare.collectAsState()

    val currentJob = job ?: return
    val settings = currentJob.settings
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId }
        ?: currentJob.clips.firstOrNull()
        ?: return

    val hookTitle = activeClip.hookTitle
    val geminiAnalysis = activeClip.geminiAnalysis
    val activeLayout = activeClip.layoutOverride ?: settings.layout
    val activeColor = if (currentJob.layoutApplyToAllClips) {
        settings.colorAdjustments
    } else {
        activeClip.colorOverride ?: settings.colorAdjustments
    }
    val activeOverrides = activeClip.captionStyleOverrides ?: settings.captionStyleOverrides
    val resolvedTemplateId = activeOverrides.templateId ?: settings.captionSettings.templateId
    val captionTemplate = remember(resolvedTemplateId) {
        BuiltInTemplates.getById(resolvedTemplateId)
    }
    val previewTimeMs = PauseDetector.sourceRelToEditedMs(
        sourceRelMs = (currentPositionMs - activeClip.startMs).coerceAtLeast(0L),
        cuts = activeClip.pauseCuts
    )
    val clipDurationMs = (activeClip.endMs - activeClip.startMs - activeClip.pauseCuts.sumOf { it.durationMs }).coerceAtLeast(100L)

    var showFontSheet by remember { mutableStateOf(false) }
    var showTextColorPicker by remember { mutableStateOf(false) }
    var isPreviewExpanded by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = isPreviewExpanded) { isPreviewExpanded = false }

    // Prompt 11: One tray for the active tool; tapping active tool closes it. Text is open first.
    var activeToolName by rememberSaveable { mutableStateOf<String?>(HookEditorTool.TEXT.name) }
    val activeTool = activeToolName?.let { name -> HookEditorTool.entries.find { it.name == name } }
    var selectedTextSubTabName by rememberSaveable { mutableStateOf(HookTextSubTab.IDEAS.name) }
    val selectedTextSubTab = HookTextSubTab.entries.find { it.name == selectedTextSubTabName }
        ?: HookTextSubTab.IDEAS

    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    var sampledLuminance by remember(activeClip.id) { mutableStateOf<Float?>(null) }
    var hookInstruction by rememberSaveable(activeClip.id) { mutableStateOf("") }
    var selectedFlashId by rememberSaveable(activeClip.id) { mutableStateOf<String?>(null) }
    var lastFlashColorArgb by rememberSaveable { mutableStateOf(FLASH_COLOR_OPTIONS.first().argb) }
    var showFlashColorPicker by remember { mutableStateOf(false) }
    var selectedCueId by rememberSaveable(activeClip.id) { mutableStateOf<String?>(null) }

    // Play sound effects over the voice as the preview playhead passes them.
    var lastSfxTimeMs by remember(activeClip.id) { mutableStateOf(previewTimeMs) }
    LaunchedEffect(previewTimeMs, isPlaying) {
        if (isPlaying) {
            val from = when {
                previewTimeMs >= lastSfxTimeMs && previewTimeMs - lastSfxTimeMs < 600L -> lastSfxTimeMs
                previewTimeMs < lastSfxTimeMs && previewTimeMs < 300L -> 0L
                else -> previewTimeMs
            }
            val hits = activeClip.soundCues.map { Triple(it.soundId, it.startSec, it.volume) } +
                activeClip.hookFlashes.mapNotNull { f -> f.soundId?.let { Triple(it, f.startSec, f.soundVolume) } }
            hits.filter { (it.second * 1000f).toLong() in from until previewTimeMs }.forEach { (id, _, volume) ->
                SoundLibrary.load(context, id)?.let { SoundLibrary.play(it, volume) }
            }
        }
        lastSfxTimeMs = previewTimeMs
    }

    fun changeCues(transform: (List<SoundCue>) -> List<SoundCue>) {
        viewModel.updateClipSounds(activeClip.id) { it.copy(soundCues = transform(it.soundCues)) }
    }
    var flashColorPickerTargetId by remember { mutableStateOf<String?>(null) }
    var peakFlashPreview by remember(activeClip.id) { mutableStateOf<Pair<Long, Float>?>(null) }
    var peakFlashPreviewToken by remember(activeClip.id) { mutableIntStateOf(0) }

    LaunchedEffect(peakFlashPreviewToken) {
        if (peakFlashPreviewToken == 0) return@LaunchedEffect
        delay(400L)
        peakFlashPreview = null
    }

    fun triggerFlashPeakPreview(colorArgb: Long, intensity: Float) {
        val clamped = intensity.coerceIn(FLASH_MIN_INTENSITY, FLASH_MAX_INTENSITY)
        if (clamped <= 0f) {
            peakFlashPreview = null
        } else {
            peakFlashPreview = colorArgb to clamped
            peakFlashPreviewToken += 1
        }
    }

    LaunchedEffect(activeClip.hookFlashes, selectedFlashId) {
        if (selectedFlashId != null && activeClip.hookFlashes.none { it.id == selectedFlashId }) {
            selectedFlashId = null
        }
    }

    val resolvedAutoContrast = activeOverrides.autoContrast ?: settings.captionSettings.autoContrast
    val resolvedPosX = activeOverrides.positionX ?: settings.captionSettings.positionX
    val resolvedPosY = activeOverrides.positionY ?: captionTemplate.defaultPositionY ?: settings.captionSettings.positionY

    val hookPlacement = remember(
        hookTitle,
        previewSize,
        activeClip.words,
        captionTemplate,
        settings.captionSettings,
        previewTimeMs,
        activeClip.manualBreaks,
        activeOverrides,
        resolvedPosY
    ) {
        if (!hookTitle.enabled || hookTitle.text.isBlank() || previewSize.width <= 0 || previewSize.height <= 0) {
            HookTitleRenderer.HookPlacementResult(null, autoMoved = false, hasCollisionWarning = false)
        } else {
            val captionNorm = if (settings.captionSettings.enabled && activeClip.words.any { !it.outsideClip }) {
                CaptionRenderer.computeCaptionBoundingBoxNorm(
                    context = context,
                    words = activeClip.words,
                    template = captionTemplate,
                    settings = settings.captionSettings,
                    timeMs = previewTimeMs,
                    frameW = previewSize.width,
                    frameH = previewSize.height,
                    manualBreaks = activeClip.manualBreaks,
                    overrides = activeOverrides
                )
            } else null
            val captionAvoidPx = captionNorm?.let {
                var topNorm = it.top
                var botNorm = it.bottom
                if (hookTitle.positionPreset == HookPositionPreset.TOP && resolvedPosY < 0.30f) {
                    val shiftedCenter = (HookTitleRenderer.resolveSafePositionY(hookTitle, resolvedPosY, true) + 0.11f).coerceIn(0.28f, 0.90f)
                    val halfH = (it.bottom - it.top) * 0.5f
                    topNorm = (shiftedCenter - halfH).coerceIn(0f, 1f)
                    botNorm = (shiftedCenter + halfH).coerceIn(0f, 1f)
                }
                android.graphics.RectF(
                    it.left * previewSize.width,
                    topNorm * previewSize.height,
                    it.right * previewSize.width,
                    botNorm * previewSize.height
                )
            }
            HookTitleRenderer.resolveHookPlacement(
                context = context,
                hookTitle = hookTitle,
                frameW = previewSize.width,
                frameH = previewSize.height,
                captionPosY = resolvedPosY,
                captionsEnabled = settings.captionSettings.enabled,
                captionAvoidRectPx = captionAvoidPx
            )
        }
    }

    val updateFontTick by FontRepository.fontsUpdateFlow.collectAsState()
    val currentFontLabel = remember(hookTitle.fontId, updateFontTick) {
        val targetId = hookTitle.fontId?.takeIf { it.isNotBlank() } ?: "inter_bold"
        FontRepository.getFilteredFonts(context, FontCategory.ALL, includeHidden = true)
            .find { it.id == targetId }
            ?.displayName
            ?: "Inter Bold"
    }

    if (isPreviewExpanded) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Ground)
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("hook_screen"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Raised,
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { isPreviewExpanded = false }
                        .testTag("hook_preview_collapse_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloseFullscreen,
                            contentDescription = "Collapse preview",
                            tint = TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Collapse",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                }

                Text(
                    text = "Place your hook",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )

                Button(
                    onClick = { isPreviewExpanded = false },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("hook_preview_done_button")
                ) {
                    Text("Done", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                HookInteractivePreview(
                    viewModel = viewModel,
                    sourceUri = currentJob.sourceUri,
                    sourceWidth = currentJob.sourceWidth,
                    sourceHeight = currentJob.sourceHeight,
                    aspect = settings.aspect,
                    activeLayout = activeLayout,
                    activeClip = activeClip,
                    hookTitle = hookTitle,
                    captionTemplate = captionTemplate,
                    captionSettings = settings.captionSettings,
                    activeOverrides = activeOverrides,
                    hookPlacement = hookPlacement,
                    previewTimeMs = previewTimeMs,
                    clipDurationMs = clipDurationMs,
                    currentPositionMs = currentPositionMs,
                    isPlaying = isPlaying,
                    resolvedAutoContrast = resolvedAutoContrast,
                    resolvedPosX = resolvedPosX,
                    resolvedPosY = resolvedPosY,
                    sampledLuminance = sampledLuminance,
                    onSampledLuminance = { sampledLuminance = it },
                    colorAdjustments = activeColor,
                    colorCompareOff = isColorHoldToCompare,
                    flashPreviewOverride = peakFlashPreview,
                    onPreviewSizeChanged = { previewSize = it },
                    isExpanded = true,
                    onExpand = {},
                    modifier = Modifier.fillMaxSize()
                )

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ExpandedGestureHintChip("Drag to move", "hook_expanded_chip_drag")
                    ExpandedGestureHintChip("Pinch to resize", "hook_expanded_chip_pinch")
                    ExpandedGestureHintChip("Twist to rotate", "hook_expanded_chip_twist")
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Surface)
                    .border(1.dp, DividerColor)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Quick placement",
                    fontSize = 12.sp,
                    color = TextSecondary,
                    fontWeight = FontWeight.Medium
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        HookPositionPreset.TOP,
                        HookPositionPreset.MIDDLE,
                        HookPositionPreset.BOTTOM
                    ).forEach { preset ->
                        val selected = hookTitle.positionPreset == preset
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) Accent else Raised,
                            border = BorderStroke(1.dp, if (selected) Accent else DividerColor),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = hookTitle.enabled) {
                                    viewModel.updateClipHookTitle(activeClip.id) {
                                        it.copy(
                                            positionPreset = preset,
                                            positionX = 0.5f,
                                            positionY = preset.defaultY,
                                            useCustomStyling = true
                                        )
                                    }
                                }
                                .testTag("hook_expanded_pos_${preset.name.lowercase()}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = preset.label,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) OnAccent else TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
        return
    }

    val isImeVisible = WindowInsets.isImeVisible

    // Prompt 11: Fixed non-scrolling layout — Top bar, Preview + Side rail, Slim timeline, Single tool tray
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .testTag("hook_screen")
    ) {
        val compactForKeyboard = isImeVisible || maxHeight < 520.dp

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. TOP BAR: Back, "Hook", Next
            HookTopBar(
                isBatchClipEdit = isBatchClipEdit,
                onBack = onBack,
                onNext = onNext
            )

            // 2 & 3. LARGE VIDEO PREVIEW filling free space + VERTICAL RAIL beside preview (never overlapping)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = 12.dp, top = 2.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(end = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    HookInteractivePreview(
                        viewModel = viewModel,
                        sourceUri = currentJob.sourceUri,
                        sourceWidth = currentJob.sourceWidth,
                        sourceHeight = currentJob.sourceHeight,
                        aspect = settings.aspect,
                        activeLayout = activeLayout,
                        activeClip = activeClip,
                        hookTitle = hookTitle,
                        captionTemplate = captionTemplate,
                        captionSettings = settings.captionSettings,
                        activeOverrides = activeOverrides,
                        hookPlacement = hookPlacement,
                        previewTimeMs = previewTimeMs,
                        clipDurationMs = clipDurationMs,
                        currentPositionMs = currentPositionMs,
                        isPlaying = isPlaying,
                        resolvedAutoContrast = resolvedAutoContrast,
                        resolvedPosX = resolvedPosX,
                        resolvedPosY = resolvedPosY,
                        sampledLuminance = sampledLuminance,
                        onSampledLuminance = { sampledLuminance = it },
                        colorAdjustments = activeColor,
                        colorCompareOff = isColorHoldToCompare,
                        flashPreviewOverride = peakFlashPreview,
                        onPreviewSizeChanged = { previewSize = it },
                        isExpanded = false,
                        onExpand = { isPreviewExpanded = true },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                HookVerticalRail(
                    activeTool = activeTool,
                    onSelectTool = { clicked ->
                        activeToolName = if (activeTool == clicked) null else clicked.name
                    },
                    onResetHookPosition = {
                        viewModel.updateClipHookTitle(activeClip.id) {
                            it.copy(
                                positionPreset = HookPositionPreset.TOP,
                                positionX = 0.5f,
                                positionY = HookPositionPreset.TOP.defaultY,
                                sizeScale = 1f,
                                rotationDeg = 0f,
                                useCustomStyling = true
                            )
                        }
                    },
                    onSaveAsTemplate = onSaveAsTemplate,
                    onCloseProject = onClose,
                    isBatchClipEdit = isBatchClipEdit
                )
            }

            // Compact banners if overlap warning or preview effects error exists
            if (hookPlacement.hasCollisionWarning) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Amber.copy(alpha = 0.16f))
                        .border(1.dp, Amber.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("hook_collision_warning_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "Hook overlaps captions",
                        tint = Amber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = hookPlacement.warningMessage
                            ?: "Hook and captions overlap — drag the hook or captions, or tap None.",
                        fontSize = 11.sp,
                        color = Amber,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hook_collision_warning_text")
                    )
                }
            }

            val activeEffectsError = layoutFallbackMessage ?: videoEffectsError
            if (activeEffectsError != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ErrorRed.copy(alpha = 0.16f))
                        .border(1.dp, ErrorRed.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("hook_video_effect_error_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = "Preview effect error",
                        tint = ErrorRed,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = activeEffectsError,
                        fontSize = 11.sp,
                        color = ErrorRed,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { viewModel.clearLayoutFallbackMessage() },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = "Dismiss error",
                            tint = ErrorRed,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // 4. SLIM TIMELINE showing hook timing and each flash
            if (!compactForKeyboard) {
                HookSlimTimeline(
                    activeClip = activeClip,
                    hookTitle = hookTitle,
                    flashes = activeClip.hookFlashes,
                    selectedFlashId = selectedFlashId,
                    previewTimeMs = previewTimeMs,
                    clipDurationMs = clipDurationMs,
                    onSeekTo = { targetMs -> viewModel.clipPlayer.seekTo(targetMs) },
                    onUpdateHook = { transform -> viewModel.updateClipHookTitle(activeClip.id, transform) },
                    onSelectFlash = { flashId ->
                        selectedFlashId = flashId
                        if (flashId != null) {
                            activeClip.hookFlashes.find { it.id == flashId }?.let { tapped ->
                                triggerFlashPeakPreview(tapped.colorArgb, tapped.intensity)
                            }
                            activeToolName = HookEditorTool.FLASH.name
                        }
                    },
                    onMoveFlash = { flashId, newStartSec, throttle ->
                        viewModel.moveClipHookFlash(activeClip.id, flashId, newStartSec, throttle)
                    },
                    cues = activeClip.soundCues,
                    selectedCueId = selectedCueId,
                    onSelectCue = { cueId ->
                        selectedCueId = cueId
                        activeToolName = HookEditorTool.SFX.name
                    },
                    onMoveCue = { cueId, sec ->
                        changeCues { list -> list.map { if (it.id == cueId) it.copy(startSec = sec) else it } }
                    },
                    modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                )
            }

            // 5. ONE TRAY FOR THE ACTIVE TOOL (Text is open first; tapping active tool closes it)
            if (activeTool != null) {
                Surface(
                    shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 14.dp, bottomEnd = 14.dp),
                    color = Surface,
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                        .testTag("hook_active_tool_tray")
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        when (activeTool) {
                            HookEditorTool.TEXT -> HookTextTrayContent(
                                hookTitle = hookTitle,
                                geminiAnalysis = geminiAnalysis,
                                hookInstruction = hookInstruction,
                                onInstructionChange = { hookInstruction = it },
                                clipDurationMs = clipDurationMs,
                                selectedSubTab = selectedTextSubTab,
                                onSelectSubTab = { selectedTextSubTabName = it.name },
                                compactForKeyboard = compactForKeyboard,
                                onUpdateHook = { transform -> viewModel.updateClipHookTitle(activeClip.id, transform) },
                                onDisableHook = { viewModel.disableClipHookTitle(activeClip.id) },
                                onRegenerateHooks = { instruction -> viewModel.regenerateGeminiHooks(activeClip.id, instruction) },
                                onRetryAnalysis = { viewModel.retryGeminiAnalysis(activeClip.id) },
                                onOpenSettings = { viewModel.openSettings() }
                            )

                            HookEditorTool.STYLE -> HookStyleTrayContent(
                                hookTitle = hookTitle,
                                currentFontLabel = currentFontLabel,
                                onUpdateHook = { transform -> viewModel.updateClipHookTitle(activeClip.id, transform) },
                                onOpenFontPicker = { showFontSheet = true },
                                onPickCustomTextColor = { showTextColorPicker = true }
                            )

                            HookEditorTool.FLASH -> {
                                val effectiveAudio = activeClip.audioOverride ?: settings.audioSettings
                                Column(modifier = Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                                HookFlashTrayContent(
                                    flashes = activeClip.hookFlashes,
                                    selectedFlashId = selectedFlashId,
                                    previewTimeMs = previewTimeMs,
                                    clipDurationMs = clipDurationMs,
                                    lastFlashColorArgb = lastFlashColorArgb,
                                    fadeInSec = effectiveAudio.effectiveVideoFadeInSec,
                                    fadeOutSec = effectiveAudio.effectiveVideoFadeOutSec,
                                    onAddFlash = { colorArgb, startSec ->
                                        val chosen = colorArgb or 0xFF000000L
                                        lastFlashColorArgb = chosen
                                        val newId = viewModel.addClipHookFlash(activeClip.id, chosen, startSec)
                                        if (newId != null) {
                                            selectedFlashId = newId
                                            triggerFlashPeakPreview(chosen, FLASH_DEFAULT_INTENSITY)
                                        }
                                    },
                                    onUpdateFlashColor = { flashId, colorArgb ->
                                        val chosen = colorArgb or 0xFF000000L
                                        lastFlashColorArgb = chosen
                                        viewModel.updateClipHookFlashColor(activeClip.id, flashId, chosen)
                                        activeClip.hookFlashes.find { it.id == flashId }?.let { flash ->
                                            triggerFlashPeakPreview(chosen, flash.intensity)
                                        }
                                    },
                                    onOpenFlashColorPicker = { targetId ->
                                        flashColorPickerTargetId = targetId
                                        showFlashColorPicker = true
                                    },
                                    onUpdateFlashIntensity = { flashId, intensity, throttle ->
                                        viewModel.updateClipHookFlashIntensity(activeClip.id, flashId, intensity, throttle)
                                        activeClip.hookFlashes.find { it.id == flashId }?.let { flash ->
                                            triggerFlashPeakPreview(flash.colorArgb, intensity)
                                        }
                                    },
                                    onUpdateFlashDuration = { flashId, durationSec, throttle ->
                                        viewModel.updateClipHookFlashDuration(activeClip.id, flashId, durationSec, throttle)
                                        activeClip.hookFlashes.find { it.id == flashId }?.let { flash ->
                                            triggerFlashPeakPreview(flash.colorArgb, flash.intensity)
                                        }
                                    },
                                    onDeleteFlash = { flashId ->
                                        viewModel.removeClipHookFlash(activeClip.id, flashId)
                                        if (selectedFlashId == flashId) {
                                            selectedFlashId = null
                                        }
                                    },
                                    onUpdateFadeIn = { rounded ->
                                        viewModel.updateJobAudioSettings {
                                            it.copy(
                                                videoFadeInSec = rounded,
                                                videoFadeInBlack = rounded > 0f
                                            )
                                        }
                                    },
                                    onUpdateFadeOut = { rounded ->
                                        viewModel.updateJobAudioSettings {
                                            it.copy(
                                                videoFadeOutSec = rounded,
                                                videoFadeOutBlack = rounded > 0f
                                            )
                                        }
                                    }
                                )
                                    activeClip.hookFlashes.find { it.id == selectedFlashId }?.let { flash ->
                                        FlashSoundRow(flash) { changed ->
                                            viewModel.updateClipSounds(activeClip.id) { clip ->
                                                clip.copy(hookFlashes = clip.hookFlashes.map { if (it.id == changed.id) changed else it })
                                            }
                                        }
                                    }
                                }
                            }

                            HookEditorTool.SFX -> SfxTrayContent(
                                clip = activeClip,
                                previewTimeMs = previewTimeMs,
                                clipDurationMs = clipDurationMs,
                                selectedCueId = selectedCueId,
                                onSelectCue = { selectedCueId = it },
                                onChangeCues = { changeCues(it) }
                            )

                            HookEditorTool.POST_TEXT -> {
                                PostTextTabContent(
                                    activeClip = activeClip,
                                    onGenerate = { viewModel.generatePostTextForClip(activeClip.id) },
                                    onOpenSettings = { viewModel.openSettings() },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 120.dp, max = 250.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFontSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        FontPickerBottomSheet(
            currentFontId = hookTitle.fontId ?: "inter_bold",
            onFontSelected = { fontId ->
                viewModel.updateClipHookTitle(activeClip.id) {
                    it.copy(fontId = fontId, useCustomStyling = true)
                }
            },
            onDismiss = { showFontSheet = false },
            sheetState = sheetState
        )
    }

    if (showTextColorPicker) {
        FullColorPickerDialog(
            title = "Hook Text Color",
            initialColor = hookTitle.textColor,
            preserveAlpha = false,
            onColorSelected = { picked ->
                viewModel.updateClipHookTitle(activeClip.id) { cur ->
                    val readableText = resolveContrastingTextColor(
                        textColor = picked,
                        boxEnabled = cur.boxEnabled,
                        boxColor = cur.boxColor
                    )
                    cur.copy(
                        textColor = readableText,
                        textGradientEndColor = null,
                        useCustomStyling = true
                    )
                }
                showTextColorPicker = false
            },
            onDismiss = { showTextColorPicker = false }
        )
    }

    if (showFlashColorPicker) {
        val targetId = flashColorPickerTargetId
        val initialFlashColor = if (targetId != null) {
            activeClip.hookFlashes.find { it.id == targetId }?.colorArgb ?: lastFlashColorArgb
        } else {
            lastFlashColorArgb
        }
        FullColorPickerDialog(
            title = "Flash Color",
            initialColor = initialFlashColor,
            preserveAlpha = false,
            onColorSelected = { picked ->
                val opaque = picked or 0xFF000000L
                lastFlashColorArgb = opaque
                if (targetId != null) {
                    viewModel.updateClipHookFlashColor(activeClip.id, targetId, opaque)
                    activeClip.hookFlashes.find { it.id == targetId }?.let { flash ->
                        triggerFlashPeakPreview(opaque, flash.intensity)
                    }
                } else {
                    val maxStart = ((clipDurationMs / 1000f) - FLASH_DURATION_SEC).coerceAtLeast(0f)
                    val startAtPlayhead = (previewTimeMs / 1000f).coerceIn(0f, maxStart)
                    val newId = viewModel.addClipHookFlash(activeClip.id, opaque, startAtPlayhead)
                    if (newId != null) {
                        selectedFlashId = newId
                        triggerFlashPeakPreview(opaque, FLASH_DEFAULT_INTENSITY)
                    }
                }
                showFlashColorPicker = false
            },
            onDismiss = { showFlashColorPicker = false }
        )
    }
}

@Composable
private fun ExpandedGestureHintChip(label: String, testTag: String) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Ground.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, DividerColor),
        modifier = Modifier.testTag(testTag)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = TextPrimary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun HookInteractivePreview(
    viewModel: MainViewModel,
    sourceUri: String,
    sourceWidth: Int,
    sourceHeight: Int,
    aspect: AspectRatio,
    activeLayout: Layout,
    activeClip: Clip,
    hookTitle: HookTitle,
    captionTemplate: CaptionTemplate,
    captionSettings: CaptionSettings,
    activeOverrides: CaptionStyleOverrides,
    hookPlacement: HookTitleRenderer.HookPlacementResult,
    previewTimeMs: Long,
    clipDurationMs: Long,
    currentPositionMs: Long,
    isPlaying: Boolean,
    resolvedAutoContrast: Boolean,
    resolvedPosX: Float,
    resolvedPosY: Float,
    sampledLuminance: Float?,
    onSampledLuminance: (Float?) -> Unit,
    colorAdjustments: ColorAdjustments = ColorAdjustments(),
    colorCompareOff: Boolean = false,
    flashPreviewOverride: Pair<Long, Float>? = null,
    onPreviewSizeChanged: (IntSize) -> Unit,
    isExpanded: Boolean,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val latestHookTitle by rememberUpdatedState(hookTitle)
    val latestClipId by rememberUpdatedState(activeClip.id)

    var showSnapGuideX by remember { mutableStateOf(false) }
    var showSnapGuideY by remember { mutableStateOf(false) }

    AspectRatioPreviewContainer(
        aspect = aspect,
        modifier = modifier,
        frameModifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black)
            .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
            .onSizeChanged(onPreviewSizeChanged)
            .testTag("hook_preview_frame")
    ) {
        LayoutPreviewFrame(
            exoPlayer = viewModel.clipPlayer.exoPlayer,
            sourceUri = sourceUri,
            thumbnailRepository = viewModel.thumbnailRepository,
            layout = activeLayout,
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
            aspect = aspect,
            isPlaying = isPlaying,
            currentPositionMs = currentPositionMs,
            onTogglePlayPause = { viewModel.clipPlayer.togglePlayPause() },
            sampleAutoContrastLuminance = resolvedAutoContrast,
            captionPosX = resolvedPosX,
            captionPosY = resolvedPosY,
            onSampledLuminance = onSampledLuminance,
            colorAdjustments = colorAdjustments,
            colorCompareOff = colorCompareOff,
            flashes = activeClip.hookFlashes,
            previewEditedTimeMs = previewTimeMs,
            flashPreviewOverride = flashPreviewOverride,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(activeClip.id) {
                    detectTapGestures(
                        onTap = { viewModel.clipPlayer.togglePlayPause() }
                    )
                }
                .pointerInput(activeClip.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        val touchSlop = viewConfiguration.touchSlop
                        var dragDist = 0f
                        var hasTransformed = false
                        var isMultiTouch = false

                        var localX = latestHookTitle.positionX
                        var localY = latestHookTitle.positionY
                        var localScale = latestHookTitle.sizeScale
                        var localRot = latestHookTitle.rotationDeg

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break

                            val cur = latestHookTitle
                            if (!cur.enabled || cur.text.isBlank()) continue

                            if (pressed.size >= 2) {
                                isMultiTouch = true
                                val zoom = event.calculateZoom()
                                val rot = event.calculateRotation()
                                val pan = event.calculatePan()
                                val didZoom = abs(zoom - 1f) > 0.002f
                                val didRot = abs(rot) > 0.05f
                                val didPan = pan.getDistance() > 0.5f

                                if (didZoom || didRot || didPan) {
                                    hasTransformed = true
                                    pressed.forEach { it.consume() }
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    localScale = (localScale * zoom).coerceIn(0.6f, 1.8f)
                                    localRot = (localRot + rot).coerceIn(-45f, 45f)
                                    if (didPan) {
                                        localX = (localX + pan.x / w).coerceIn(0.10f, 0.90f)
                                        localY = (localY + pan.y / h).coerceIn(0.08f, 0.90f)
                                    }
                                    val nearCenterX = didPan && abs(localX - 0.5f) < 0.025f
                                    val nearCenterY = didPan && abs(localY - 0.5f) < 0.025f
                                    showSnapGuideX = nearCenterX
                                    showSnapGuideY = nearCenterY
                                    val outX = if (nearCenterX) 0.5f else localX
                                    val outY = if (nearCenterY) 0.5f else localY

                                    viewModel.updateClipHookTitle(latestClipId) {
                                        it.copy(
                                            sizeScale = localScale,
                                            rotationDeg = localRot,
                                            positionX = if (didPan) outX else it.positionX,
                                            positionY = if (didPan) outY else it.positionY,
                                            positionPreset = if (didPan) HookPositionPreset.CUSTOM else it.positionPreset,
                                            useCustomStyling = true
                                        )
                                    }
                                }
                            } else if (!isMultiTouch && pressed.size == 1) {
                                val change = pressed[0]
                                val delta = change.positionChange()
                                dragDist += delta.getDistance()
                                if (dragDist > touchSlop || hasTransformed) {
                                    hasTransformed = true
                                    change.consume()
                                    if (delta != Offset.Zero) {
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val h = size.height.toFloat().coerceAtLeast(1f)
                                        localX = (localX + delta.x / w).coerceIn(0.10f, 0.90f)
                                        localY = (localY + delta.y / h).coerceIn(0.08f, 0.90f)
                                        val nearCenterX = abs(localX - 0.5f) < 0.025f
                                        val nearCenterY = abs(localY - 0.5f) < 0.025f
                                        showSnapGuideX = nearCenterX
                                        showSnapGuideY = nearCenterY
                                        val outX = if (nearCenterX) 0.5f else localX
                                        val outY = if (nearCenterY) 0.5f else localY
                                        viewModel.updateClipHookTitle(latestClipId) {
                                            it.copy(
                                                positionX = outX,
                                                positionY = outY,
                                                positionPreset = HookPositionPreset.CUSTOM,
                                                useCustomStyling = true
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        showSnapGuideX = false
                        showSnapGuideY = false
                    }
                }
                .testTag("hook_preview_drag_overlay")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                if (isExpanded || showSnapGuideX) {
                    drawLine(
                        color = if (showSnapGuideX) Accent.copy(alpha = 0.85f) else TextPrimary.copy(alpha = 0.45f),
                        start = Offset(size.width * 0.5f, 0f),
                        end = Offset(size.width * 0.5f, size.height),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = dashEffect
                    )
                }
                if (showSnapGuideY) {
                    drawLine(
                        color = Accent.copy(alpha = 0.85f),
                        start = Offset(0f, size.height * 0.5f),
                        end = Offset(size.width, size.height * 0.5f),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = dashEffect
                    )
                }

                val hasVisibleHook = hookTitle.enabled && hookTitle.text.isNotBlank()
                if (captionSettings.enabled || hasVisibleHook) {
                    CaptionRenderer.drawCaptions(
                        context = context,
                        canvas = drawContext.canvas.nativeCanvas,
                        words = activeClip.words,
                        template = captionTemplate,
                        settings = captionSettings,
                        timeMs = previewTimeMs,
                        frameW = size.width.toInt(),
                        frameH = size.height.toInt(),
                        manualBreaks = activeClip.manualBreaks,
                        overrides = activeOverrides,
                        hookTitle = hookTitle,
                        backgroundLuminance = if (resolvedAutoContrast) sampledLuminance else null,
                        clipDurationMs = clipDurationMs
                    )
                }

                if (isExpanded && hasVisibleHook && hookPlacement.boundsPx != null) {
                    val b = hookPlacement.boundsPx
                    drawRoundRect(
                        color = Accent,
                        topLeft = Offset(b.left - 3.dp.toPx(), b.top - 3.dp.toPx()),
                        size = Size(
                            (b.width() + 6.dp.toPx()).coerceAtLeast(1f),
                            (b.height() + 6.dp.toPx()).coerceAtLeast(1f)
                        ),
                        cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                        style = Stroke(width = 1.5.dp.toPx(), pathEffect = dashEffect)
                    )
                }

                if (captionSettings.enabled && hasVisibleHook && hookPlacement.boundsPx != null) {
                    val capNorm = CaptionRenderer.computeCaptionBoundingBoxNorm(
                        context = context,
                        words = activeClip.words,
                        template = captionTemplate,
                        settings = captionSettings,
                        timeMs = previewTimeMs,
                        frameW = size.width.toInt(),
                        frameH = size.height.toInt(),
                        manualBreaks = activeClip.manualBreaks,
                        overrides = activeOverrides
                    )
                    val capPx = capNorm?.let {
                        android.graphics.RectF(
                            it.left * size.width,
                            it.top * size.height,
                            it.right * size.width,
                            it.bottom * size.height
                        )
                    }
                    val hookPx = hookPlacement.boundsPx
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
                        drawRect(
                            color = orangeOutline,
                            topLeft = Offset(hookPx.left, hookPx.top),
                            size = Size(hookPx.width().coerceAtLeast(1f), hookPx.height().coerceAtLeast(1f)),
                            style = strokePx
                        )
                    }
                }
            }

            if (!isExpanded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .zIndex(2f)
                        .size(48.dp)
                        .clickable(onClick = onExpand)
                        .testTag("hook_preview_expand_button"),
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
                            imageVector = Icons.Default.OpenInFull,
                            contentDescription = "Expand preview",
                            tint = OnAccent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clickable { viewModel.clipPlayer.seekTo(activeClip.startMs) }
                        .padding(6.dp)
                        .testTag("hook_replay_preview_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Ground.copy(alpha = 0.78f),
                        border = BorderStroke(1.dp, DividerColor)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Replay,
                                contentDescription = "Replay hook from start",
                                tint = Accent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = String.format(Locale.US, "%.1fs", previewTimeMs / 1000f),
                                fontSize = 11.sp,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}
