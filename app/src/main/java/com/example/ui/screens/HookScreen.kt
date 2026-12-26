package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.data.repository.ThumbnailRepository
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
import com.example.domain.model.FLASH_MAX_DURATION_SEC
import com.example.domain.model.FLASH_MAX_INTENSITY
import com.example.domain.model.FLASH_MIN_DURATION_SEC
import com.example.domain.model.FLASH_MIN_INTENSITY
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.HookFlash
import com.example.domain.model.HookPositionPreset
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.domain.model.Layout
import com.example.domain.transcription.PauseDetector
import com.example.ui.MainViewModel
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.DesignSystemSlider
import com.example.ui.components.FontPickerBottomSheet
import com.example.ui.components.FullColorPickerDialog
import com.example.ui.components.LayoutPreviewFrame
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
import kotlin.math.roundToInt

private enum class HookTimingDragMode {
    NONE,
    RESIZE_END,
    MOVE_BAR,
    MOVE_FLASH,
    SCRUB
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HookScreen(viewModel: MainViewModel) {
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

    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    var sampledLuminance by remember(activeClip.id) { mutableStateOf<Float?>(null) }
    var hookInstruction by rememberSaveable(activeClip.id) { mutableStateOf("") }
    var selectedFlashId by rememberSaveable(activeClip.id) { mutableStateOf<String?>(null) }
    var lastFlashColorArgb by rememberSaveable { mutableStateOf(FLASH_COLOR_OPTIONS.first().argb) }
    var showFlashColorPicker by remember { mutableStateOf(false) }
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
                .testTag("hook_screen"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Expanded Top Bar: Collapse | Place your hook | Done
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
                        .height(48.dp)
                        .testTag("hook_preview_done_button")
                ) {
                    Text("Done", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Expanded Full-Height Video Preview + Gesture Chips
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

                // Gesture hint chips above quick placement bar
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

            // Bottom Quick Placement Bar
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

    var selectedHookScreenTab by rememberSaveable { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Ground)
            .testTag("hook_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val hookTabs = listOf("Hook", "Post text")
        TabRow(
            selectedTabIndex = selectedHookScreenTab,
            containerColor = Surface,
            contentColor = Accent,
            indicator = { tabPositions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[selectedHookScreenTab]),
                    height = 2.5.dp,
                    color = Accent
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("hook_screen_tab_row")
        ) {
            hookTabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedHookScreenTab == idx,
                    onClick = { selectedHookScreenTab = idx },
                    text = {
                        Text(
                            text = title,
                            fontSize = 13.sp,
                            fontWeight = if (selectedHookScreenTab == idx) FontWeight.Bold else FontWeight.Medium,
                            color = if (selectedHookScreenTab == idx) Accent else TextSecondary,
                            maxLines = 1
                        )
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag(if (idx == 0) "hook_tab_hook" else "hook_tab_post_text")
                )
            }
        }

        if (selectedHookScreenTab == 1) {
            PostTextTabContent(
                activeClip = activeClip,
                onGenerate = { viewModel.generatePostTextForClip(activeClip.id) },
                onOpenSettings = { viewModel.openSettings() },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        } else {
            // 1. LIVE VIDEO PREVIEW (~38% height) with expand button + drag/pinch/twist gestures
            Box(
                modifier = Modifier
                    .weight(0.38f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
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

        Text(
            text = "Drag to move \u00B7 pinch to resize \u00B7 twist to rotate",
            fontSize = 11.sp,
            color = TextSecondary,
            modifier = Modifier
                .padding(bottom = 4.dp)
                .testTag("hook_gesture_hint_text")
        )

        if (hookPlacement.hasCollisionWarning) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 16.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Amber.copy(alpha = 0.16f))
                    .border(1.dp, Amber.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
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
                    .padding(horizontal = 16.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ErrorRed.copy(alpha = 0.16f))
                    .border(1.dp, ErrorRed.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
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
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { viewModel.clearLayoutFallbackMessage() },
                    modifier = Modifier.size(32.dp)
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

        // 2. SCROLLABLE HOOK TIMING, HOOK OPTIONS & LOOK CONTROLS
        Column(
            modifier = Modifier
                .weight(0.62f)
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Section 1: Hook timing card
            HookTimingCard(
                sourceUri = currentJob.sourceUri,
                activeClip = activeClip,
                hookTitle = hookTitle,
                flashes = activeClip.hookFlashes,
                selectedFlashId = selectedFlashId,
                previewTimeMs = previewTimeMs,
                clipDurationMs = clipDurationMs,
                thumbnailRepository = viewModel.thumbnailRepository,
                onSeekTo = { targetMs -> viewModel.clipPlayer.seekTo(targetMs) },
                onUpdateHook = { transform -> viewModel.updateClipHookTitle(activeClip.id, transform) },
                onSelectFlash = { flashId ->
                    selectedFlashId = flashId
                    if (flashId != null) {
                        activeClip.hookFlashes.find { it.id == flashId }?.let { tapped ->
                            triggerFlashPeakPreview(tapped.colorArgb, tapped.intensity)
                        }
                    }
                },
                onAddFlash = { colorArgb, startSec ->
                    val chosen = colorArgb or 0xFF000000L
                    lastFlashColorArgb = chosen
                    val newId = viewModel.addClipHookFlash(activeClip.id, chosen, startSec)
                    if (newId != null) {
                        selectedFlashId = newId
                        triggerFlashPeakPreview(chosen, FLASH_DEFAULT_INTENSITY)
                    }
                },
                onMoveFlash = { flashId, newStartSec, throttle ->
                    viewModel.moveClipHookFlash(activeClip.id, flashId, newStartSec, throttle)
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
                lastFlashColorArgb = lastFlashColorArgb
            )

            // Section: Video Fade
            val effectiveAudio = activeClip.audioOverride ?: settings.audioSettings
            val fadeInVal = effectiveAudio.effectiveVideoFadeInSec
            val fadeOutVal = effectiveAudio.effectiveVideoFadeOutSec

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                    .padding(12.dp)
                    .testTag("hook_fade_section"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Fade",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )

                DesignSystemSlider(
                    label = "Fade in",
                    value = fadeInVal,
                    onValueChange = { raw ->
                        val rounded = ((raw * 10f).roundToInt() / 10f).coerceIn(0f, 2.0f)
                        viewModel.updateJobAudioSettings {
                            it.copy(
                                videoFadeInSec = rounded,
                                videoFadeInBlack = rounded > 0f
                            )
                        }
                    },
                    valueRange = 0f..2.0f,
                    steps = 19,
                    valueText = if (fadeInVal <= 0.05f) "0s (off)" else String.format(Locale.US, "%.1fs", fadeInVal),
                    modifier = Modifier.testTag("hook_fade_in_slider")
                )

                DesignSystemSlider(
                    label = "Fade out",
                    value = fadeOutVal,
                    onValueChange = { raw ->
                        val rounded = ((raw * 10f).roundToInt() / 10f).coerceIn(0f, 2.0f)
                        viewModel.updateJobAudioSettings {
                            it.copy(
                                videoFadeOutSec = rounded,
                                videoFadeOutBlack = rounded > 0f
                            )
                        }
                    },
                    valueRange = 0f..2.0f,
                    steps = 19,
                    valueText = if (fadeOutVal <= 0.05f) "0s (off)" else String.format(Locale.US, "%.1fs", fadeOutVal),
                    modifier = Modifier.testTag("hook_fade_out_slider")
                )
            }

            // Section 2: Gemini Hook Options + Real Error Handling + Manual Input
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "Hook suggestions",
                        tint = Accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Hook options",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }

                OutlinedTextField(
                    value = hookInstruction,
                    onValueChange = { hookInstruction = it },
                    placeholder = {
                        Text(
                            "Tell it what you want (e.g. more dramatic, include the lawyer's name)",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    },
                    maxLines = 3,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = DividerColor,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedContainerColor = Raised,
                        unfocusedContainerColor = Raised
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hook_instruction_input")
                )

                val isAnalyzing = geminiAnalysis.status == GeminiAnalysisStatus.ANALYZING
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Raised,
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier
                            .height(48.dp)
                            .alpha(if (isAnalyzing) 0.5f else 1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !isAnalyzing) {
                                viewModel.regenerateGeminiHooks(activeClip.id, hookInstruction)
                            }
                            .testTag("hook_regenerate_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Regenerate hooks",
                                tint = Accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Regenerate",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        }
                    }
                }

                when (geminiAnalysis.status) {
                    GeminiAnalysisStatus.ANALYZING -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Raised)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("hook_analyzing_indicator"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                color = Accent,
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = "Generating Gemini hook options...",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                    }
                    GeminiAnalysisStatus.MISSING_KEY -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Amber.copy(alpha = 0.14f))
                                .border(1.dp, Amber.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .padding(10.dp)
                                .testTag("hook_missing_key_banner"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = "Gemini API key missing",
                                tint = Amber,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = geminiAnalysis.errorMessage ?: "Add your Gemini API key in Settings",
                                fontSize = 12.sp,
                                color = TextPrimary,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("hook_missing_key_text")
                            )
                            Button(
                                onClick = { viewModel.openSettings() },
                                colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = OnAccent),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("hook_open_settings_button")
                            ) {
                                Text("Settings", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    GeminiAnalysisStatus.ERROR -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ErrorRed.copy(alpha = 0.14f))
                                .border(1.dp, ErrorRed.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
                                .testTag("hook_error_banner"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = "Hook generation failed",
                                tint = ErrorRed,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = geminiAnalysis.errorMessage ?: "Gemini hook generation failed.",
                                fontSize = 12.sp,
                                color = TextPrimary,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("hook_error_text")
                            )
                            OutlinedButton(
                                onClick = { viewModel.retryGeminiAnalysis(activeClip.id) },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("hook_retry_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Retry Gemini analysis",
                                    tint = Accent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Retry", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Accent)
                            }
                        }
                    }
                    GeminiAnalysisStatus.READY, GeminiAnalysisStatus.IDLE -> {
                        if (geminiAnalysis.hooks.isEmpty()) {
                            val hooksNote = geminiAnalysis.hooksErrorMessage?.takeIf { it.isNotBlank() }
                            Text(
                                text = hooksNote ?: "No Gemini hooks yet. Type your own below or tap Regenerate.",
                                fontSize = 11.sp,
                                fontWeight = if (hooksNote != null) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (hooksNote != null) Amber else TextSecondary,
                                modifier = Modifier.testTag("hook_empty_suggestions_text")
                            )
                        }
                    }
                }

                // Tappable Option Cards: "None" + each Gemini hook option
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isNoneSelected = !hookTitle.enabled
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isNoneSelected) Accent.copy(alpha = 0.18f) else Raised,
                        border = BorderStroke(1.5.dp, if (isNoneSelected) Accent else DividerColor),
                        modifier = Modifier
                            .height(64.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { viewModel.disableClipHookTitle(activeClip.id) }
                            .testTag("hook_option_none_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Block,
                                contentDescription = "No hook",
                                tint = if (isNoneSelected) Accent else TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "None",
                                fontSize = 12.sp,
                                fontWeight = if (isNoneSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isNoneSelected) Accent else TextPrimary
                            )
                        }
                    }

                    geminiAnalysis.hooks.forEachIndexed { idx, hook ->
                        val isSelected = hookTitle.enabled && hookTitle.text.trim() == hook.trim()
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) Accent.copy(alpha = 0.18f) else Raised,
                            border = BorderStroke(1.5.dp, if (isSelected) Accent else DividerColor),
                            modifier = Modifier
                                .widthIn(min = 140.dp, max = 230.dp)
                                .height(64.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    viewModel.updateClipHookTitle(activeClip.id) {
                                        it.copy(
                                            text = hook,
                                            enabled = true,
                                            useCustomStyling = true
                                        )
                                    }
                                }
                                .testTag("hook_option_card_$idx")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = hook,
                                    fontSize = 12.sp,
                                    lineHeight = 15.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Accent else TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected hook",
                                        tint = Accent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Edit selected or type your own hook manually
                OutlinedTextField(
                    value = hookTitle.text,
                    onValueChange = { nextText ->
                        viewModel.updateClipHookTitle(activeClip.id) {
                            it.copy(
                                text = nextText,
                                enabled = nextText.isNotBlank(),
                                useCustomStyling = true
                            )
                        }
                    },
                    label = { Text("Hook text (edit or type your own)", fontSize = 11.sp) },
                    placeholder = { Text("Type a catchy 3–7 word hook...", color = TextSecondary, fontSize = 12.sp) },
                    singleLine = true,
                    trailingIcon = {
                        if (hookTitle.text.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    viewModel.updateClipHookTitle(activeClip.id) {
                                        it.copy(text = "", enabled = false)
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("hook_clear_text_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = "Clear hook text",
                                    tint = TextSecondary
                                )
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = DividerColor,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedContainerColor = Raised,
                        unfocusedContainerColor = Raised
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hook_text_input")
                )
            }

            // Section 3: Look controls (Font, Size, Solid Text color, None/White/Black Box, Placement, Entrance Animation)
            HookStyleControlsSection(
                hookTitle = hookTitle,
                currentFontLabel = currentFontLabel,
                onUpdateHook = { transform ->
                    viewModel.updateClipHookTitle(activeClip.id, transform)
                },
                onOpenFontPicker = { showFontSheet = true },
                onPickCustomTextColor = { showTextColorPicker = true }
            )

                Spacer(modifier = Modifier.height(12.dp))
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
                // Top-right expand button (matches CaptionsScreen pattern & PDF mockup)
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

                // Compact Replay-from-0s chip
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Ground.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .height(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            viewModel.clipPlayer.seekTo(activeClip.startMs)
                        }
                        .testTag("hook_replay_preview_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp),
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

private fun flashVisualBoundsPx(
    flash: HookFlash,
    clipDurSec: Float,
    trackW: Float,
    minFlashVisualPx: Float
): Pair<Float, Float> {
    val safeDur = clipDurSec.coerceAtLeast(0.1f)
    val ownDur = if (flash.durationSec.isFinite()) {
        flash.durationSec.coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
    } else {
        FLASH_DURATION_SEC
    }
    val rawLeft = ((flash.startSec / safeDur) * trackW).coerceIn(0f, trackW)
    val rawRight = (((flash.startSec + ownDur) / safeDur) * trackW).coerceIn(rawLeft, trackW)
    val visualW = maxOf(minFlashVisualPx, rawRight - rawLeft).coerceAtMost(trackW)
    val left = rawLeft.coerceAtMost((trackW - visualW).coerceAtLeast(0f))
    val right = (left + visualW).coerceAtMost(trackW)
    return left to right
}

@Composable
private fun HookTimingCard(
    sourceUri: String,
    activeClip: Clip,
    hookTitle: HookTitle,
    flashes: List<HookFlash>,
    selectedFlashId: String?,
    previewTimeMs: Long,
    clipDurationMs: Long,
    thumbnailRepository: ThumbnailRepository,
    onSeekTo: (Long) -> Unit,
    onUpdateHook: ((HookTitle) -> HookTitle) -> Unit,
    onSelectFlash: (String?) -> Unit,
    onAddFlash: (Long, Float) -> Unit,
    onMoveFlash: (String, Float, Boolean) -> Unit,
    onUpdateFlashColor: (String, Long) -> Unit,
    onOpenFlashColorPicker: (String?) -> Unit,
    onUpdateFlashIntensity: (String, Float, Boolean) -> Unit,
    onUpdateFlashDuration: (String, Float, Boolean) -> Unit,
    onDeleteFlash: (String) -> Unit,
    lastFlashColorArgb: Long
) {
    val density = LocalDensity.current
    val clipDurSec = (clipDurationMs / 1000f).coerceAtLeast(0.1f)
    val (windowStartMs, windowEndMs) = HookTitleRenderer.resolvedWindowMs(hookTitle, clipDurationMs)
    val startSec = (windowStartMs / 1000f).coerceIn(0f, clipDurSec)
    val endSec = ((windowEndMs ?: clipDurationMs) / 1000f).coerceIn(startSec, clipDurSec)
    val barDurSec = (endSec - startSec).coerceIn(0f, clipDurSec)

    val latestStartSec by rememberUpdatedState(startSec)
    val latestDurSec by rememberUpdatedState(barDurSec)
    val latestClipDurSec by rememberUpdatedState(clipDurSec)
    val latestClipStartMs by rememberUpdatedState(activeClip.startMs)
    val latestClipDurMs by rememberUpdatedState(clipDurationMs)
    val latestFlashes by rememberUpdatedState(flashes)
    val latestSelectedFlashId by rememberUpdatedState(selectedFlashId)

    val selectedFlash = flashes.find { it.id == selectedFlashId }
    var showAddFlashMenu by remember { mutableStateOf(false) }

    val isWholeClip = hookTitle.durationMode is HookTitleDuration.WholeClip &&
        hookTitle.durationSec == null &&
        hookTitle.startSec <= 0.01f

    val readoutText = String.format(Locale.US, "%.1fs - %.1fs of %.1fs", startSec, endSec, clipDurSec)

    val thumbCache = remember(sourceUri, activeClip.id) {
        mutableStateMapOf<Long, Bitmap>().apply {
            putAll(thumbnailRepository.snapshotTimelineCache())
        }
    }
    var trackWidthPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(sourceUri, activeClip.id, activeClip.startMs, clipDurationMs, trackWidthPx) {
        if (sourceUri.isBlank() || trackWidthPx <= 1f) return@LaunchedEffect
        val tileCount = 8
        for (i in 0 until tileCount) {
            val frac = (i + 0.5f) / tileCount.toFloat()
            val bucketMs = ((activeClip.startMs + (frac * clipDurationMs).toLong()) / 250L) * 250L
            if (!thumbCache.containsKey(bucketMs)) {
                val bmp = thumbnailRepository.getTimelineFrameAt(
                    uriString = sourceUri,
                    bucketMs = bucketMs,
                    targetWidth = 96,
                    targetHeight = 64
                )
                if (bmp != null) {
                    thumbCache[bucketMs] = bmp
                }
            }
        }
    }

    val videoTrackHeightDp = 42.dp
    val trackGapDp = 6.dp
    val hookBarHeightDp = 34.dp
    val handleHitPx = with(density) { 28.dp.toPx() }
    val minBarVisualPx = with(density) { 36.dp.toPx() }
    val minFlashVisualPx = with(density) { 20.dp.toPx() }
    val flashHitPadPx = with(density) { 8.dp.toPx() }
    val barTextPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = OnAccent.toArgb()
            typeface = Typeface.DEFAULT_BOLD
            textSize = with(density) { 11.sp.toPx() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
            .padding(12.dp)
            .testTag("hook_timing_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Hook timing",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = readoutText,
                    fontSize = 11.sp,
                    color = TextSecondary,
                    modifier = Modifier.testTag("hook_timing_readout")
                )
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isWholeClip) Accent.copy(alpha = 0.18f) else Raised,
                border = BorderStroke(1.dp, if (isWholeClip) Accent else DividerColor),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = hookTitle.enabled) {
                        onUpdateHook {
                            it.copy(
                                startSec = 0f,
                                durationSec = null,
                                durationMode = HookTitleDuration.WholeClip,
                                useCustomStyling = true
                            )
                        }
                    }
                    .testTag("hook_whole_clip_button")
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Whole clip",
                        fontSize = 12.sp,
                        fontWeight = if (isWholeClip) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isWholeClip) Accent else TextPrimary
                    )
                }
            }
        }

        // Time ruler
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val rulerMaxWidth = this.maxWidth
            val totalSecInt = clipDurSec.roundToInt().coerceAtLeast(1)
            val tickFracs: List<Pair<Float, String>> = remember(totalSecInt, clipDurSec) {
                if (clipDurSec >= 8f) {
                    val step = if (clipDurSec >= 24f) 10 else 5
                    val list = mutableListOf(0f to "0s")
                    var s = step
                    while (s < clipDurSec - 1.5f) {
                        list.add((s / clipDurSec) to "${s}s")
                        s += step
                    }
                    list.add(1f to "${totalSecInt}s")
                    list
                } else {
                    val mid = (clipDurSec * 0.5f).roundToInt()
                    buildList {
                        add(0f to "0s")
                        if (mid in 1 until totalSecInt) {
                            add((mid / clipDurSec) to "${mid}s")
                        }
                        add(1f to "${totalSecInt}s")
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
            ) {
                tickFracs.forEachIndexed { idx, (frac, label) ->
                    val alignX = when (idx) {
                        0 -> 0f
                        tickFracs.lastIndex -> 1f
                        else -> 0.5f
                    }
                    Text(
                        text = label,
                        fontSize = 10.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset {
                                val maxX = rulerMaxWidth.roundToPx()
                                val x = (frac * maxX).roundToInt()
                                val shift = when (alignX) {
                                    0f -> 0
                                    1f -> -28.dp.roundToPx()
                                    else -> -12.dp.roundToPx()
                                }
                                IntOffset((x + shift).coerceIn(0, (maxX - 28.dp.roundToPx()).coerceAtLeast(0)), 0)
                            }
                    )
                }
            }
        }

        // Combined Video Track + Hook & Flash Track + Playhead
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(videoTrackHeightDp + trackGapDp + hookBarHeightDp)
                .onSizeChanged { trackWidthPx = it.width.toFloat() }
                .pointerInput(activeClip.id, hookTitle.enabled) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val trackW = size.width.toFloat().coerceAtLeast(1f)
                        val videoH = videoTrackHeightDp.toPx()
                        val gapPx = trackGapDp.toPx()

                        var localStart = latestStartSec
                        var localDur = latestDurSec
                        val totalDur = latestClipDurSec

                        val barLeftPx = (localStart / totalDur) * trackW
                        val rawBarRightPx = ((localStart + localDur) / totalDur) * trackW
                        val barRightPx = maxOf(barLeftPx + minBarVisualPx, rawBarRightPx).coerceAtMost(trackW)

                        var dragFlashId: String? = null
                        var dragFlashOriginStart = 0f
                        var dragFlashCurrentStart = 0f
                        var dragFlashMoved = false
                        val downX = down.position.x
                        val touchSlop = viewConfiguration.touchSlop

                        val inBottomTrack = down.position.y >= videoH + gapPx * 0.5f
                        val mode = if (inBottomTrack) {
                            val flashesSnapshot = latestFlashes
                            val hitCandidates = flashesSnapshot.mapNotNull { f ->
                                val (fl, fr) = flashVisualBoundsPx(f, totalDur, trackW, minFlashVisualPx)
                                if (downX in (fl - flashHitPadPx)..(fr + flashHitPadPx)) {
                                    val center = (fl + fr) * 0.5f
                                    Triple(f, f.id == latestSelectedFlashId, abs(downX - center))
                                } else {
                                    null
                                }
                            }
                            val hitFlash = hitCandidates
                                .sortedWith(compareByDescending<Triple<HookFlash, Boolean, Float>> { it.second }.thenBy { it.third })
                                .firstOrNull()?.first

                            if (hitFlash != null) {
                                dragFlashId = hitFlash.id
                                dragFlashOriginStart = hitFlash.startSec
                                dragFlashCurrentStart = hitFlash.startSec
                                onSelectFlash(hitFlash.id)
                                HookTimingDragMode.MOVE_FLASH
                            } else {
                                val distEnd = abs(downX - barRightPx)
                                val inRightZone = distEnd <= handleHitPx && downX >= barLeftPx
                                when {
                                    !hookTitle.enabled -> HookTimingDragMode.SCRUB
                                    inRightZone -> HookTimingDragMode.RESIZE_END
                                    downX in (barLeftPx - 12f)..(barRightPx + 12f) -> HookTimingDragMode.MOVE_BAR
                                    else -> HookTimingDragMode.SCRUB
                                }
                            }
                        } else {
                            HookTimingDragMode.SCRUB
                        }

                        if (mode == HookTimingDragMode.SCRUB) {
                            val frac = (downX / trackW).coerceIn(0f, 1f)
                            onSeekTo(latestClipStartMs + (frac * latestClipDurMs).toLong())
                        }
                        down.consume()

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                if (mode == HookTimingDragMode.MOVE_FLASH && dragFlashMoved && dragFlashId != null) {
                                    onMoveFlash(dragFlashId, dragFlashCurrentStart, false)
                                }
                                break
                            }
                            val change = pressed[0]
                            val deltaX = change.positionChange().x
                            change.consume()

                            when (mode) {
                                HookTimingDragMode.RESIZE_END -> {
                                    if (abs(deltaX) > 0.1f) {
                                        val deltaSec = (deltaX / trackW) * totalDur
                                        val minDur = minOf(1f, (totalDur - localStart).coerceAtLeast(0f))
                                        val maxDur = (totalDur - localStart).coerceAtLeast(0f)
                                        localDur = (localDur + deltaSec).coerceIn(minDur, maxDur)
                                        onUpdateHook {
                                            it.copy(
                                                startSec = localStart,
                                                durationSec = localDur,
                                                durationMode = HookTitleDuration.FirstSeconds(localDur.roundToInt().coerceAtLeast(1)),
                                                useCustomStyling = true
                                            )
                                        }
                                    }
                                }
                                HookTimingDragMode.MOVE_BAR -> {
                                    if (abs(deltaX) > 0.1f) {
                                        val deltaSec = (deltaX / trackW) * totalDur
                                        val maxStart = (totalDur - localDur).coerceAtLeast(0f)
                                        localStart = (localStart + deltaSec).coerceIn(0f, maxStart)
                                        onUpdateHook {
                                            it.copy(
                                                startSec = localStart,
                                                durationSec = localDur,
                                                durationMode = HookTitleDuration.FirstSeconds(localDur.roundToInt().coerceAtLeast(1)),
                                                useCustomStyling = true
                                            )
                                        }
                                    }
                                }
                                HookTimingDragMode.MOVE_FLASH -> {
                                    val fid = dragFlashId
                                    if (fid != null) {
                                        val totalMovePx = change.position.x - downX
                                        if (dragFlashMoved || abs(totalMovePx) > touchSlop * 0.4f) {
                                            dragFlashMoved = true
                                            val draggedDur = latestFlashes.find { it.id == fid }?.durationSec
                                                ?.takeIf { it.isFinite() }
                                                ?.coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
                                                ?: FLASH_DURATION_SEC
                                            val maxFlashStart = (totalDur - draggedDur).coerceAtLeast(0f)
                                            val targetStart = (dragFlashOriginStart + (totalMovePx / trackW) * totalDur)
                                                .coerceIn(0f, maxFlashStart)
                                            if (abs(targetStart - dragFlashCurrentStart) > 0.001f) {
                                                dragFlashCurrentStart = targetStart
                                                onMoveFlash(fid, targetStart, true)
                                            }
                                        }
                                    }
                                }
                                HookTimingDragMode.SCRUB -> {
                                    val frac = (change.position.x / trackW).coerceIn(0f, 1f)
                                    onSeekTo(latestClipStartMs + (frac * latestClipDurMs).toLong())
                                }
                                HookTimingDragMode.NONE -> Unit
                            }
                        }
                    }
                }
                .testTag("hook_timing_track")
        ) {
            val w = size.width
            val videoH = videoTrackHeightDp.toPx()
            val gapPx = trackGapDp.toPx()
            val barTop = videoH + gapPx
            val barH = hookBarHeightDp.toPx()
            val trackRadius = 8.dp.toPx()

            // 1. Filmstrip / grey video track
            drawRoundRect(
                color = Raised,
                topLeft = Offset.Zero,
                size = Size(w, videoH),
                cornerRadius = CornerRadius(trackRadius, trackRadius)
            )
            val tileCount = 8
            val tileW = w / tileCount
            clipRect(left = 0f, top = 0f, right = w, bottom = videoH) {
                for (i in 0 until tileCount) {
                    val left = i * tileW
                    val frac = (i + 0.5f) / tileCount.toFloat()
                    val bucketMs = ((activeClip.startMs + (frac * clipDurationMs).toLong()) / 250L) * 250L
                    val bmp = thumbCache[bucketMs]
                    if (bmp != null && !bmp.isRecycled) {
                        drawImage(
                            image = bmp.asImageBitmap(),
                            dstOffset = IntOffset(left.roundToInt(), 0),
                            dstSize = IntSize((tileW + 1f).roundToInt(), videoH.roundToInt())
                        )
                    } else {
                        drawRect(
                            color = if (i % 2 == 0) Color(0xFF282B30) else Color(0xFF33373E),
                            topLeft = Offset(left, 0f),
                            size = Size(tileW + 0.5f, videoH)
                        )
                    }
                }
            }
            drawRoundRect(
                color = DividerColor,
                topLeft = Offset.Zero,
                size = Size(w, videoH),
                cornerRadius = CornerRadius(trackRadius, trackRadius),
                style = Stroke(width = 1.dp.toPx())
            )

            // 2. Green hook bar on bottom track
            val barLeft = ((startSec / clipDurSec) * w).coerceIn(0f, w)
            val rawBarRight = ((endSec / clipDurSec) * w).coerceIn(barLeft, w)
            val barRight = if (hookTitle.enabled) {
                maxOf(barLeft + minBarVisualPx, rawBarRight).coerceAtMost(w)
            } else {
                rawBarRight
            }
            val barW = (barRight - barLeft).coerceAtLeast(0f)

            if (hookTitle.enabled && barW > 2f) {
                drawRoundRect(
                    color = Accent,
                    topLeft = Offset(barLeft, barTop),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(trackRadius, trackRadius)
                )

                val handleW = 24.dp.toPx().coerceAtMost(barW)
                val labelSpace = (barW - handleW - 10.dp.toPx()).coerceAtLeast(0f)
                if (labelSpace > 12.dp.toPx()) {
                    val label = hookTitle.text.ifBlank { "Hook" }
                    clipRect(
                        left = barLeft + 8.dp.toPx(),
                        top = barTop,
                        right = barLeft + 8.dp.toPx() + labelSpace,
                        bottom = barTop + barH
                    ) {
                        val baseline = barTop + barH * 0.5f - (barTextPaint.descent() + barTextPaint.ascent()) * 0.5f
                        drawContext.canvas.nativeCanvas.drawText(
                            label,
                            barLeft + 8.dp.toPx(),
                            baseline,
                            barTextPaint
                        )
                    }
                }

                // Right arrow handle chevron '>'
                val cx = barRight - handleW * 0.48f
                val cy = barTop + barH * 0.5f
                val chevHalf = 4.5.dp.toPx()
                val chevPath = Path().apply {
                    moveTo(cx - chevHalf * 0.45f, cy - chevHalf)
                    lineTo(cx + chevHalf * 0.55f, cy)
                    lineTo(cx - chevHalf * 0.45f, cy + chevHalf)
                }
                drawPath(
                    path = chevPath,
                    color = OnAccent,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }

            // 2b. Flash blocks sitting on the exact same hook track (selected drawn last)
            val orderedFlashes = flashes.sortedBy { it.id == selectedFlashId }
            val flashInsetY = 2.dp.toPx()
            val flashRadius = 6.dp.toPx()
            for (flash in orderedFlashes) {
                val (fLeft, fRight) = flashVisualBoundsPx(flash, clipDurSec, w, minFlashVisualPx)
                val fW = (fRight - fLeft).coerceAtLeast(2f)
                val isSelected = flash.id == selectedFlashId
                val fTop = barTop + flashInsetY
                val fH = (barH - flashInsetY * 2f).coerceAtLeast(4f)
                val flashColor = Color(flash.colorArgb)

                drawRoundRect(
                    color = flashColor.copy(alpha = 0.90f),
                    topLeft = Offset(fLeft, fTop),
                    size = Size(fW, fH),
                    cornerRadius = CornerRadius(flashRadius, flashRadius)
                )
                drawRoundRect(
                    color = if (isSelected) TextPrimary else Color(0xCC0D0E11),
                    topLeft = Offset(fLeft, fTop),
                    size = Size(fW, fH),
                    cornerRadius = CornerRadius(flashRadius, flashRadius),
                    style = Stroke(width = if (isSelected) 2.dp.toPx() else 1.dp.toPx())
                )

                // Small lightning bolt marker inside the block for contrast over green hook bar
                val boltCx = fLeft + fW * 0.5f
                val boltCy = fTop + fH * 0.5f
                val bw = 3.5.dp.toPx()
                val bh = 6.5.dp.toPx()
                val boltPath = Path().apply {
                    moveTo(boltCx + bw * 0.25f, boltCy - bh)
                    lineTo(boltCx - bw * 0.75f, boltCy + bh * 0.1f)
                    lineTo(boltCx + bw * 0.05f, boltCy + bh * 0.1f)
                    lineTo(boltCx - bw * 0.25f, boltCy + bh)
                    lineTo(boltCx + bw * 0.75f, boltCy - bh * 0.1f)
                    lineTo(boltCx - bw * 0.05f, boltCy - bh * 0.1f)
                    close()
                }
                drawPath(
                    path = boltPath,
                    color = Color(0xEE0D0E11)
                )
            }

            // 3. White vertical playhead across video track & hook/flash track
            val playheadFrac = (previewTimeMs.toFloat() / clipDurationMs.toFloat()).coerceIn(0f, 1f)
            val playheadX = (playheadFrac * w).coerceIn(1.5.dp.toPx(), (w - 1.5.dp.toPx()).coerceAtLeast(1.5.dp.toPx()))
            drawLine(
                color = TextPrimary,
                start = Offset(playheadX, -2.dp.toPx()),
                end = Offset(playheadX, size.height + 2.dp.toPx()),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Flash controls row: Add flash (defaults to last picked color + menu for 10 presets & Custom)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box {
                OutlinedButton(
                    onClick = { showAddFlashMenu = true },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Raised,
                        contentColor = TextPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("add_flash_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color(lastFlashColorArgb))
                            .border(0.75.dp, TextPrimary.copy(alpha = 0.45f), CircleShape)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Add flash",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                DropdownMenu(
                    expanded = showAddFlashMenu,
                    onDismissRequest = { showAddFlashMenu = false },
                    modifier = Modifier.background(Surface)
                ) {
                    FLASH_COLOR_OPTIONS.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = option.label,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                            },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(Color(option.argb))
                                        .border(1.dp, DividerColor, CircleShape)
                                )
                            },
                            onClick = {
                                showAddFlashMenu = false
                                val maxStart = (clipDurSec - FLASH_DURATION_SEC).coerceAtLeast(0f)
                                val startAtPlayhead = (previewTimeMs / 1000f).coerceIn(0f, maxStart)
                                onAddFlash(option.argb, startAtPlayhead)
                            },
                            modifier = Modifier.testTag("add_flash_choice_${option.id}")
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Custom...",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Accent
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Palette,
                                contentDescription = null,
                                tint = Accent,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            showAddFlashMenu = false
                            onOpenFlashColorPicker(null)
                        },
                        modifier = Modifier.testTag("add_flash_choice_custom")
                    )
                }
            }

            if (selectedFlash != null) {
                val colorLabel = FLASH_COLOR_OPTIONS.find { it.argb == selectedFlash.colorArgb }?.label
                    ?: String.format(Locale.US, "#%06X", selectedFlash.colorArgb and 0xFFFFFFL)
                val ownDur = if (selectedFlash.durationSec.isFinite()) {
                    selectedFlash.durationSec.coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
                } else {
                    FLASH_DURATION_SEC
                }
                val flashEndSec = (selectedFlash.startSec + ownDur).coerceAtMost(clipDurSec)
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color(selectedFlash.colorArgb))
                            .border(0.75.dp, DividerColor, CircleShape)
                    )
                    Text(
                        text = String.format(Locale.US, "%s · %.1fs-%.1fs", colorLabel, selectedFlash.startSec, flashEndSec),
                        fontSize = 11.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("selected_flash_info")
                    )
                }
            } else if (flashes.isNotEmpty()) {
                Text(
                    text = "Tap a flash block to edit color, opacity, duration or delete.",
                    fontSize = 11.sp,
                    color = TextSecondary,
                    maxLines = 2,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (selectedFlash != null) {
            // 1. Color swatches (10 presets + Custom picker)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                FLASH_COLOR_OPTIONS.forEach { option ->
                    val isSelectedColor = (selectedFlash.colorArgb or 0xFF000000L) == option.argb
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { onUpdateFlashColor(selectedFlash.id, option.argb) }
                            .testTag("flash_color_swatch_${option.id}")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (isSelectedColor) 28.dp else 24.dp)
                                .clip(CircleShape)
                                .background(Color(option.argb))
                                .border(
                                    width = if (isSelectedColor) 2.5.dp else 1.dp,
                                    color = if (isSelectedColor) Accent else DividerColor,
                                    shape = CircleShape
                                )
                        )
                    }
                }
                val isCustomSelected = FLASH_COLOR_OPTIONS.none { it.argb == (selectedFlash.colorArgb or 0xFF000000L) }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { onOpenFlashColorPicker(selectedFlash.id) }
                        .testTag("flash_color_swatch_custom")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(if (isCustomSelected) 28.dp else 24.dp)
                            .clip(CircleShape)
                            .background(if (isCustomSelected) Color(selectedFlash.colorArgb) else Raised)
                            .border(
                                width = if (isCustomSelected) 2.5.dp else 1.dp,
                                color = if (isCustomSelected) Accent else DividerColor,
                                shape = CircleShape
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Palette,
                            contentDescription = "Custom flash color",
                            tint = if (isCustomSelected) TextPrimary else Accent,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            // 2. Opacity slider (0% to 100%)
            val opacityPct = (selectedFlash.intensity.coerceIn(FLASH_MIN_INTENSITY, FLASH_MAX_INTENSITY) * 100f).roundToInt()
            DesignSystemSlider(
                label = "Opacity",
                value = selectedFlash.intensity.coerceIn(FLASH_MIN_INTENSITY, FLASH_MAX_INTENSITY),
                onValueChange = { raw ->
                    val stepped = ((raw * 100f).roundToInt() / 100f).coerceIn(FLASH_MIN_INTENSITY, FLASH_MAX_INTENSITY)
                    onUpdateFlashIntensity(selectedFlash.id, stepped, true)
                },
                onValueChangeFinished = {
                    onUpdateFlashIntensity(selectedFlash.id, selectedFlash.intensity, false)
                },
                valueRange = FLASH_MIN_INTENSITY..FLASH_MAX_INTENSITY,
                valueText = "$opacityPct%",
                modifier = Modifier.testTag("hook_flash_opacity_slider")
            )

            // 3. Duration slider (0.2s to 2.0s, step 0.1s; shortens to fit clip end instead of moving)
            val currentDurSec = (if (selectedFlash.durationSec.isFinite()) selectedFlash.durationSec else FLASH_DURATION_SEC)
                .coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
            DesignSystemSlider(
                label = "Duration",
                value = currentDurSec,
                onValueChange = { raw ->
                    val stepped = ((raw * 10f).roundToInt() / 10f).coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
                    onUpdateFlashDuration(selectedFlash.id, stepped, true)
                },
                onValueChangeFinished = {
                    val stepped = ((currentDurSec * 10f).roundToInt() / 10f).coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
                    onUpdateFlashDuration(selectedFlash.id, stepped, false)
                },
                valueRange = FLASH_MIN_DURATION_SEC..FLASH_MAX_DURATION_SEC,
                valueText = String.format(Locale.US, "%.1fs", currentDurSec),
                modifier = Modifier.testTag("hook_flash_duration_slider")
            )

            // 4. Delete button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                OutlinedButton(
                    onClick = { onDeleteFlash(selectedFlash.id) },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = ErrorRed.copy(alpha = 0.12f),
                        contentColor = ErrorRed
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("delete_flash_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete selected flash",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Delete",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }

        Text(
            text = "Grey = video \u00B7 green = hook text \u00B7 bolts = flashes. Drag blocks to move them on the track.",
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = TextSecondary
        )
    }
}
