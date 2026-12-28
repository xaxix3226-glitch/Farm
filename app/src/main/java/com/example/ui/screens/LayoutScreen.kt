package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.layout.SharpnessAssessment
import com.example.domain.layout.SharpnessMeter
import com.example.domain.layout.SharpnessRating
import com.example.domain.layout.SharpnessTipAction
import com.example.domain.layout.ShotFramingMath
import com.example.domain.model.Background
import com.example.domain.model.ColorAdjustments
import com.example.domain.model.ColorPreset
import com.example.domain.model.ShotCrop
import com.example.domain.model.ShotSplitConfig
import com.example.domain.model.ShotSplitMode
import com.example.domain.model.SplitHalfFraming
import com.example.domain.model.SplitSecondSourceMode
import com.example.domain.model.VideoWindow
import com.example.domain.model.toCanvasLayout
import com.example.domain.transcription.PauseDetector
import com.example.ui.MainViewModel
import com.example.ui.screens.layout.CopyCropFromShotDialog
import com.example.ui.screens.layout.CropTrayContent
import com.example.ui.screens.layout.ShotChipsRow
import com.example.ui.screens.layout.SplitTrayContent
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.AspectRatioSelector
import com.example.ui.components.CaptionsStatusBanner
import com.example.ui.components.DesignSystemSlider
import com.example.ui.components.LayoutPreviewFrame
import com.example.ui.components.ShotSourceFramePicker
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
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.BackgroundStorageHelper
import com.example.util.computeCanvasPlacement
import com.example.util.normalizeQuarterRotation
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val COLOR_PRESET_SWATCHES = listOf(
    0xFF000000L,
    0xFF171915L,
    0xFF262922L,
    0xFFFFFFFFL,
    0xFFB6F26BL,
    0xFF3B82F6L,
    0xFFEF4444L,
    0xFFFACC15L,
    0xFFA855F7L,
    0xFFEC4899L,
    0xFFF97316L,
    0xFF14B8A6L
)

private enum class LayoutTrayTab(val label: String) {
    RATIO("Ratio"),
    BACKGROUND("Background"),
    ADJUST("Adjust"),
    COLOR("Color"),
    CROP("Crop"),
    SPLIT("Split")
}

private enum class ColorAdjustmentChannel(
    val label: String,
    val sliderTestTag: String,
    val hint: String?
) {
    BRIGHTNESS("Brightness", "layout_color_brightness_slider", null),
    CONTRAST("Contrast", "layout_color_contrast_slider", null),
    SATURATION("Saturation", "layout_color_saturation_slider", null),
    TEMPERATURE(
        "Temperature",
        "layout_color_warmth_slider",
        "Temperature: cooler (blue) ↔ warmer (orange)"
    ),
    TINT(
        "Tint",
        "layout_color_tint_slider",
        "Tint: green ↔ magenta"
    )
}

@Composable
fun LayoutScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
    showSafeZones: Boolean = false,
    showRecipeDialog: Boolean = false,
    onDismissRecipeDialog: () -> Unit = {}
) {
    val context = LocalContext.current
    val animationsEnabled = AppMotion.rememberAnimationsEnabled()
    val job by viewModel.currentJob.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()
    val clipTranscriptionState by viewModel.clipTranscriptionState.collectAsState()
    val layoutGestureHudActive by viewModel.layoutGestureHudActive.collectAsState()
    val isHoldToCompare by viewModel.isColorHoldToCompare.collectAsState()
    val layoutFallbackMessage by viewModel.layoutFallbackMessage.collectAsState()
    val videoEffectsError by viewModel.clipPlayer.videoEffectsError.collectAsState()
    val shotCutDetectionInProgress by viewModel.shotCutDetectionInProgress.collectAsState()
    val shotCutDetectionProgress by viewModel.shotCutDetectionProgress.collectAsState()
    val shotCutDetectionError by viewModel.shotCutDetectionError.collectAsState()
    val selectedFramingShotId by viewModel.selectedFramingShotId.collectAsState()
    val secondaryPlayer by viewModel.clipPlayer.secondaryExoPlayerFlow.collectAsState()
    val secondaryPlayerError by viewModel.clipPlayer.secondaryPlayerError.collectAsState()
    val currentJob = job ?: return

    val settings = currentJob.settings
    val applyToAllClips = currentJob.layoutApplyToAllClips
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId } ?: currentJob.clips.firstOrNull()
    val rawActiveLayout = if (applyToAllClips) {
        settings.layout
    } else {
        activeClip?.layoutOverride ?: settings.layout
    }
    val activeColor = remember(applyToAllClips, settings.colorAdjustments, activeClip?.colorOverride) {
        if (applyToAllClips) {
            settings.colorAdjustments
        } else {
            activeClip?.colorOverride ?: settings.colorAdjustments
        }
    }
    val aspect = settings.aspect
    val outDims = remember(settings.resolution, aspect) {
        SharpnessMeter.outputDimensions(settings.resolution, aspect)
    }
    val canvasLayout = remember(rawActiveLayout, currentJob.sourceWidth, currentJob.sourceHeight, outDims) {
        rawActiveLayout.toCanvasLayout(
            srcW = currentJob.sourceWidth,
            srcH = currentJob.sourceHeight,
            dstW = outDims.first,
            dstH = outDims.second
        )
    }
    val window = canvasLayout.window
    val background = canvasLayout.background
    val placement = remember(window, currentJob.sourceWidth, currentJob.sourceHeight, outDims) {
        computeCanvasPlacement(
            window = window,
            srcW = currentJob.sourceWidth,
            srcH = currentJob.sourceHeight,
            dstW = outDims.first,
            dstH = outDims.second
        )
    }
    val sharpness = remember(
        canvasLayout,
        currentJob.sourceWidth,
        currentJob.sourceHeight,
        outDims
    ) {
        SharpnessMeter.assess(
            layout = canvasLayout,
            srcW = currentJob.sourceWidth,
            srcH = currentJob.sourceHeight,
            outW = outDims.first,
            outH = outDims.second
        )
    }

    var activeTrayTab by remember { mutableStateOf<LayoutTrayTab?>(null) }
    var selectedColorChannel by remember { mutableStateOf(ColorAdjustmentChannel.BRIGHTNESS) }
    var showSharpnessDialog by remember { mutableStateOf(false) }
    var showColorPicker by remember { mutableStateOf(false) }
    var showCopyCropDialog by remember { mutableStateOf(false) }
    var editingSplitFirstHalf by remember { mutableStateOf(true) }
    var colorPickerHexInput by remember { mutableStateOf("#171915") }
    var imageDownscaleNotice by remember { mutableStateOf<String?>(null) }
    var recipeNameInput by remember { mutableStateOf("") }

    val clipStartMs = activeClip?.startMs ?: 0L
    val clipEndMs = activeClip?.endMs ?: currentJob.sourceDurationMs.coerceAtLeast(100L)
    val clipDurationMs = (clipEndMs - clipStartMs).coerceAtLeast(100L)
    val sourceRelMs = (currentPositionMs - clipStartMs).coerceIn(0L, clipDurationMs)
    val sourceDurationMs = currentJob.sourceDurationMs.coerceAtLeast(clipEndMs).coerceAtLeast(clipDurationMs)
    val pauseCuts = activeClip?.pauseCuts.orEmpty()
    val resolvedShots = remember(activeClip?.shotPlan, clipDurationMs) {
        ShotFramingMath.resolvePlanForClip(activeClip?.shotPlan, clipDurationMs)
    }
    val selectedShot = remember(resolvedShots, selectedFramingShotId, sourceRelMs) {
        selectedFramingShotId?.let { id -> resolvedShots.find { it.id == id } }
            ?: resolvedShots.firstOrNull { sourceRelMs >= it.startMs && sourceRelMs < it.endMs }
            ?: resolvedShots.first()
    }
    val isCropEditorMode = activeTrayTab == LayoutTrayTab.CROP
    val isSplitEditorMode = activeTrayTab == LayoutTrayTab.SPLIT

    fun pushCanvasUpdate(
        newWindow: VideoWindow = window,
        newBackground: Background = background
    ) {
        viewModel.updateActiveLayout(
            canvasLayout.copy(
                window = newWindow,
                background = newBackground
            )
        )
    }

    fun resetToFittedCentered() {
        pushCanvasUpdate(
            newWindow = window.copy(
                scale = 1.0f,
                panX = 0.5f,
                panY = 0.5f
            )
        )
    }

    fun handlePickedImageUri(uri: Uri) {
        val result = BackgroundStorageHelper.saveBackgroundImage(context, uri)
        if (result != null) {
            imageDownscaleNotice = if (result.wasDownscaled) {
                "Image downscaled to 1080×1920 to save memory"
            } else {
                null
            }
            val currentBlur = (background as? Background.Image)?.blur ?: 0.0f
            pushCanvasUpdate(
                newBackground = Background.Image(
                    uriString = result.fileUriString,
                    imageId = result.imageId,
                    blur = currentBlur
                )
            )
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            handlePickedImageUri(uri)
        }
    }

    val imageDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            handlePickedImageUri(uri)
        }
    }

    fun launchImagePicker() {
        if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)) {
            try {
                imagePickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            } catch (e: Exception) {
                AppErrorReporter.report(
                    source = "LayoutScreen",
                    throwable = e,
                    userMessage = "Photo Picker unavailable for background image, using file browser: ${e.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = true
                )
                imageDocumentLauncher.launch(arrayOf("image/*"))
            }
        } else {
            imageDocumentLauncher.launch(arrayOf("image/*"))
        }
    }

    LaunchedEffect(activeClip?.id, applyToAllClips, aspect) {
        viewModel.applyCurrentLayoutEffect()
    }

    LaunchedEffect(activeClip?.id, activeClip?.shotPlan, currentPositionMs, isPlaying) {
        viewModel.syncSecondarySplitPreview(activeClip, currentPositionMs, isPlaying)
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.setColorHoldToCompare(false)
        }
    }

    val activeColorError = layoutFallbackMessage ?: videoEffectsError ?: shotCutDetectionError ?: secondaryPlayerError
    val isCenteredAndFitted =
        window.scale <= 1.005f &&
            abs(window.panX - 0.5f) <= 0.005f &&
            abs(window.panY - 0.5f) <= 0.005f

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .testTag("layout_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Always-visible status & error banners (outside tabs so errors are never hidden)
        if (!layoutGestureHudActive) {
            CaptionsStatusBanner(
                state = clipTranscriptionState,
                onRetry = { viewModel.retryCaptions() },
                onOpenSettings = { viewModel.openSettings() },
                onUseOnDevice = { viewModel.switchToOnDeviceTranscription() },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }

        if (!activeColorError.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ErrorRed.copy(alpha = 0.14f))
                    .border(1.dp, ErrorRed.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                    .testTag("layout_color_error_banner"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = activeColorError,
                    fontSize = 12.sp,
                    color = ErrorRed,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        viewModel.clearLayoutFallbackMessage()
                        viewModel.clearShotCutDetectionError()
                    },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("layout_color_error_dismiss")
                ) {
                    Text(
                        text = "Dismiss",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ErrorRed
                    )
                }
            }
        }

        // PREVIEW AREA — fills all remaining space; tray never overlaps it
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AspectRatioPreviewContainer(
                aspect = aspect,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = if (layoutGestureHudActive) 10.dp else 4.dp),
                frameModifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black)
                    .border(
                        width = if (layoutGestureHudActive) 2.dp else 1.dp,
                        color = if (layoutGestureHudActive) Accent else DividerColor,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .testTag(if (layoutGestureHudActive) "layout_gesture_hud_frame" else "layout_preview_crop_area")
            ) {
                val realWords = remember(activeClip?.id, activeClip?.words) {
                    activeClip?.words?.filter { !it.outsideClip }.orEmpty()
                }
                var sampledLuminance by remember(activeClip?.id) { mutableStateOf<Float?>(null) }
                val activeOverrides = activeClip?.captionStyleOverrides ?: currentJob.captionStyleOverrides ?: settings.captionStyleOverrides
                val resolvedAutoContrast = activeOverrides.autoContrast ?: settings.captionSettings.autoContrast
                val resolvedPosX = activeOverrides.positionX ?: settings.captionSettings.positionX
                val resolvedPosY = activeOverrides.positionY ?: settings.captionSettings.positionY

                LayoutPreviewFrame(
                    exoPlayer = viewModel.clipPlayer.exoPlayer,
                    sourceUri = currentJob.sourceUri,
                    thumbnailRepository = viewModel.thumbnailRepository,
                    layout = canvasLayout,
                    sourceWidth = currentJob.sourceWidth,
                    sourceHeight = currentJob.sourceHeight,
                    aspect = aspect,
                    isPlaying = isPlaying,
                    currentPositionMs = currentPositionMs,
                    onTogglePlayPause = { viewModel.clipPlayer.togglePlayPause() },
                    interactive = !isCropEditorMode && !isSplitEditorMode,
                    onUpdateWindow = { updatedWin ->
                        pushCanvasUpdate(newWindow = updatedWin)
                    },
                    onGestureActiveChanged = { active ->
                        if (active) viewModel.setLayoutGestureHudActive(true)
                    },
                    showRuleOfThirdsGrid = layoutGestureHudActive,
                    showSafeZones = showSafeZones && !layoutGestureHudActive && !isCropEditorMode,
                    sampleAutoContrastLuminance = resolvedAutoContrast,
                    captionPosX = resolvedPosX,
                    captionPosY = resolvedPosY,
                    onSampledLuminance = { sampledLuminance = it },
                    colorAdjustments = activeColor,
                    colorCompareOff = isHoldToCompare,
                    onHoldToCompareChanged = { held -> viewModel.setColorHoldToCompare(held) },
                    flashes = activeClip?.hookFlashes.orEmpty(),
                    previewEditedTimeMs = if (activeClip != null) {
                        PauseDetector.sourceRelToEditedMs(
                            sourceRelMs = (currentPositionMs - activeClip.startMs).coerceAtLeast(0L),
                            cuts = activeClip.pauseCuts
                        )
                    } else 0L,
                    shotPlan = activeClip?.shotPlan,
                    clipStartMs = clipStartMs,
                    clipEndMs = clipEndMs,
                    pauseCuts = pauseCuts,
                    secondaryExoPlayer = secondaryPlayer,
                    isCropEditorMode = isCropEditorMode,
                    isSplitEditorMode = isSplitEditorMode,
                    selectedShotId = selectedShot.id,
                    onTouchCropWindow = {
                        if (isPlaying) {
                            viewModel.clipPlayer.pause()
                        }
                    },
                    onUpdateShotCrop = { shotId, updatedCrop, relMs ->
                        viewModel.updateShotCrop(shotId, updatedCrop, relMs)
                    },
                    onUpdateSplitHalf = { shotId, isHalfA, framing ->
                        viewModel.updateShotSplitHalf(shotId, isHalfA, framing)
                    },
                    modifier = Modifier.fillMaxSize()
                ) {
                    val hasActiveHook = activeClip?.hookTitle?.enabled == true && activeClip.hookTitle.text.isNotBlank()
                    if (((settings.captionSettings.enabled && realWords.isNotEmpty()) || hasActiveHook) && !layoutGestureHudActive) {
                        val resolvedTemplateId = activeOverrides.templateId ?: settings.captionSettings.templateId
                        val template = remember(resolvedTemplateId) {
                            BuiltInTemplates.getById(resolvedTemplateId)
                        }
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val relTimeMs = if (activeClip != null) {
                                (currentPositionMs - activeClip.startMs).coerceAtLeast(0L)
                            } else {
                                currentPositionMs
                            }
                            CaptionRenderer.drawCaptions(
                                context = context,
                                canvas = drawContext.canvas.nativeCanvas,
                                words = realWords,
                                template = template,
                                settings = settings.captionSettings,
                                timeMs = relTimeMs,
                                frameW = size.width.toInt(),
                                frameH = size.height.toInt(),
                                overrides = activeOverrides,
                                hookTitle = activeClip?.hookTitle,
                                backgroundLuminance = if (resolvedAutoContrast) sampledLuminance else null,
                                clipDurationMs = activeClip?.let { (it.endMs - it.startMs).coerceAtLeast(100L) }
                            )
                        }
                    }

                    if (layoutGestureHudActive) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Accent)
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                .testTag("layout_hud_zoom_badge")
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.2f×", placement.clampedScale),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = OnAccent
                            )
                        }

                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Ground.copy(alpha = 0.85f))
                                .border(1.dp, DividerColor, RoundedCornerShape(8.dp))
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                                .testTag("layout_hud_sharpness_badge")
                        ) {
                            Text(
                                text = "${sharpness.rating.label} ${String.format(Locale.US, "%.1f×", sharpness.upscaleFactor)}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = sharpnessRatingColor(sharpness.rating)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 12.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Ground.copy(alpha = 0.85f))
                                .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                .testTag("layout_hud_cover_badge")
                        ) {
                            Text(
                                text = String.format(Locale.US, "Fills frame at %.2f×", placement.coverScale),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary
                            )
                        }
                    } else {
                        // Resolution badge kept on preview (TopStart)
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Ground.copy(alpha = 0.82f))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .semantics(mergeDescendants = true) {}
                                .testTag("layout_preview_aspect_badge")
                        ) {
                            Text(
                                text = "${aspect.shortLabel} · ${outDims.first}×${outDims.second}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Accent
                            )
                        }

                        if (isHoldToCompare) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 10.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Ground.copy(alpha = 0.88f))
                                    .border(1.dp, Accent.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .testTag("layout_comparing_original_badge")
                            ) {
                                Text(
                                    text = "Original (comparing)",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Accent
                                )
                            }
                        }
                    }
                }
            }

            // Bottom wide source-frame picker with green draggable/pinchable box (Crop & Split modes)
            if (!layoutGestureHudActive && (isCropEditorMode || isSplitEditorMode)) {
                val activeSplit = selectedShot.split ?: ShotSplitConfig()
                val editHalfActive = isSplitEditorMode && activeSplit.isEnabled
                val pickerAspect = when {
                    editHalfActive && activeSplit.mode == ShotSplitMode.TOP_BOTTOM -> {
                        (aspect.width.toFloat() / (aspect.height.toFloat() * 0.5f)).coerceAtLeast(0.2f)
                    }
                    editHalfActive && activeSplit.mode == ShotSplitMode.SIDE_BY_SIDE -> {
                        ((aspect.width.toFloat() * 0.5f) / aspect.height.toFloat()).coerceAtLeast(0.2f)
                    }
                    else -> ShotFramingMath.CROP_WINDOW_ASPECT
                }
                val pickerCrop = if (editHalfActive) {
                    val f = if (editingSplitFirstHalf) activeSplit.halfA else activeSplit.halfB
                    ShotCrop(centerX = f.centerX, centerY = f.centerY, zoom = f.zoom)
                } else {
                    ShotFramingMath.resolveInterpolatedCrop(selectedShot, sourceRelMs)
                }
                val pickerFrameTimeMs = if (editHalfActive && !editingSplitFirstHalf &&
                    activeSplit.secondSourceMode == SplitSecondSourceMode.ANOTHER_MOMENT
                ) {
                    ShotFramingMath.computeSecondaryTimestampMs(
                        clipStartMs = clipStartMs,
                        shot = selectedShot,
                        split = activeSplit,
                        sourceRelMs = sourceRelMs,
                        pauseCuts = pauseCuts,
                        sourceDurationMs = sourceDurationMs
                    )
                } else {
                    currentPositionMs
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.68f)
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    ShotSourceFramePicker(
                        sourceUri = currentJob.sourceUri,
                        thumbnailRepository = viewModel.thumbnailRepository,
                        frameTimeMs = pickerFrameTimeMs,
                        sourceWidth = currentJob.sourceWidth,
                        sourceHeight = currentJob.sourceHeight,
                        crop = pickerCrop,
                        targetAspect = pickerAspect,
                        onTouchPicker = {
                            if (isPlaying) {
                                viewModel.clipPlayer.pause()
                            }
                        },
                        onUpdateCrop = { updated ->
                            if (editHalfActive) {
                                viewModel.updateShotSplitHalf(
                                    shotId = selectedShot.id,
                                    isHalfA = editingSplitFirstHalf,
                                    framing = SplitHalfFraming(
                                        centerX = updated.centerX,
                                        centerY = updated.centerY,
                                        zoom = updated.zoom
                                    )
                                )
                            } else {
                                viewModel.updateShotCrop(selectedShot.id, updated, sourceRelMs)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                ShotChipsRow(
                    shots = resolvedShots,
                    activeShotId = selectedShot.id,
                    onSelectShot = { shot -> viewModel.selectFramingShot(shot.id) },
                    onSeekRelMs = { rel ->
                        viewModel.clipPlayer.seekTo(clipStartMs + rel.coerceIn(0L, clipDurationMs))
                    },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            } else if (!layoutGestureHudActive) {
                // Compact bottom-of-preview action strip: Sharpness badge (left) + Reset (right)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactSharpnessPill(
                        assessment = sharpness,
                        onClick = { showSharpnessDialog = true }
                    )

                    PreviewResetPill(
                        isCenteredAndFitted = isCenteredAndFitted,
                        onClick = { resetToFittedCentered() }
                    )
                }
            }
        }

        if (layoutGestureHudActive) {
            // Active Gesture HUD Footer: Hint + Reset & Done
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Ground)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("layout_gesture_hud_bar"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Pinch to enlarge · drag to move inside the frame",
                    fontSize = 12.sp,
                    color = TextSecondary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { resetToFittedCentered() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Surface,
                            contentColor = TextPrimary
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                            .testTag("layout_hud_reset_button")
                    ) {
                        Text(
                            text = "Reset",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Button(
                        onClick = { viewModel.setLayoutGestureHudActive(false) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = OnAccent
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("layout_hud_done_button")
                    ) {
                        Text(
                            text = "Done",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        } else {
            // Collapsible Tray (sits in the Column below the preview — never covers it)
            AnimatedVisibility(
                visible = activeTrayTab != null,
                enter = if (animationsEnabled) {
                    expandVertically(tween(180)) + fadeIn(tween(150))
                } else {
                    expandVertically(tween(0))
                },
                exit = if (animationsEnabled) {
                    shrinkVertically(tween(160)) + fadeOut(tween(120))
                } else {
                    shrinkVertically(tween(0))
                }
            ) {
                val tab = activeTrayTab
                if (tab != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Surface)
                            .border(1.dp, DividerColor, RoundedCornerShape(18.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("layout_active_tray")
                    ) {
                        when (tab) {
                            LayoutTrayTab.RATIO -> {
                                AspectRatioSelector(
                                    selectedAspect = aspect,
                                    onSelectAspect = { chosen -> viewModel.updateAspect(chosen) },
                                    title = null,
                                    itemBackground = Raised
                                )
                            }

                            LayoutTrayTab.BACKGROUND -> {
                                BackgroundTrayContent(
                                    background = background,
                                    imageDownscaleNotice = imageDownscaleNotice,
                                    onSelectNone = { pushCanvasUpdate(newBackground = Background.None) },
                                    onSelectBlur = {
                                        val curStrength = (background as? Background.Blur)?.strength ?: 0.6f
                                        pushCanvasUpdate(newBackground = Background.Blur(curStrength))
                                    },
                                    onSelectImage = { launchImagePicker() },
                                    onSelectColor = {
                                        if (background is Background.Color) {
                                            colorPickerHexInput = String.format("#%06X", (0xFFFFFFL and background.argb))
                                            showColorPicker = true
                                        } else {
                                            pushCanvasUpdate(newBackground = Background.Color(0xFF171915L))
                                        }
                                    },
                                    onUpdateBackground = { updatedBg ->
                                        pushCanvasUpdate(newBackground = updatedBg)
                                    },
                                    onOpenCustomColor = { hex ->
                                        colorPickerHexInput = hex
                                        showColorPicker = true
                                    }
                                )
                            }

                            LayoutTrayTab.ADJUST -> {
                                AdjustTrayContent(
                                    window = window,
                                    onRotate90 = {
                                        val rotDeg = normalizeQuarterRotation(window.rotationDeg)
                                        val nextRot = (rotDeg + 90) % 360
                                        val candidate = window.copy(rotationDeg = nextRot)
                                        val nextPlacement = computeCanvasPlacement(
                                            window = candidate,
                                            srcW = currentJob.sourceWidth,
                                            srcH = currentJob.sourceHeight,
                                            dstW = outDims.first,
                                            dstH = outDims.second
                                        )
                                        pushCanvasUpdate(
                                            newWindow = candidate.copy(
                                                scale = nextPlacement.clampedScale,
                                                panX = nextPlacement.clampedCenterNormX,
                                                panY = nextPlacement.clampedCenterNormY
                                            )
                                        )
                                    },
                                    onToggleFlip = {
                                        pushCanvasUpdate(
                                            newWindow = window.copy(flipHorizontal = !window.flipHorizontal)
                                        )
                                    },
                                    onCornerRadiusChange = { c ->
                                        pushCanvasUpdate(newWindow = window.copy(cornerRadiusDp = c.coerceIn(0f, 40f)))
                                    }
                                )
                            }

                            LayoutTrayTab.COLOR -> {
                                ColorTrayContent(
                                    activeColor = activeColor,
                                    selectedChannel = selectedColorChannel,
                                    onSelectChannel = { selectedColorChannel = it },
                                    onApplyPreset = { viewModel.applyColorPreset(it) },
                                    onResetColor = { viewModel.resetActiveColorAdjustments() },
                                    onUpdateChannel = { channel, value ->
                                        val normalized = (value / 100f).coerceIn(-1f, 1f)
                                        viewModel.updateActiveColorAdjustments(throttlePreview = true) { cur ->
                                            when (channel) {
                                                ColorAdjustmentChannel.BRIGHTNESS -> cur.copy(brightness = normalized)
                                                ColorAdjustmentChannel.CONTRAST -> cur.copy(contrast = normalized)
                                                ColorAdjustmentChannel.SATURATION -> cur.copy(saturation = normalized)
                                                ColorAdjustmentChannel.TEMPERATURE -> cur.copy(warmth = normalized)
                                                ColorAdjustmentChannel.TINT -> cur.copy(tint = normalized)
                                            }
                                        }
                                    },
                                    onFinishChannelDrag = { viewModel.flushColorAdjustmentsPreview() }
                                )
                            }
                            LayoutTrayTab.CROP -> {
                                CropTrayContent(
                                    shots = resolvedShots,
                                    activeShot = selectedShot,
                                    clipDurationMs = clipDurationMs,
                                    currentRelMs = sourceRelMs,
                                    pauseCuts = pauseCuts,
                                    isDetectingCuts = shotCutDetectionInProgress,
                                    detectProgress = shotCutDetectionProgress,
                                    cutError = shotCutDetectionError ?: activeClip?.shotPlan?.cutDetectionError,
                                    onSelectShot = { shot -> viewModel.selectFramingShot(shot.id) },
                                    onSeekRelMs = { rel ->
                                        viewModel.clipPlayer.seekTo(clipStartMs + rel.coerceIn(0L, clipDurationMs))
                                    },
                                    onZoomOut = {
                                        val nextZoom = (selectedShot.crop.zoom / 1.2f)
                                            .coerceIn(ShotFramingMath.MIN_ZOOM, ShotFramingMath.MAX_ZOOM)
                                        val (cx, cy) = ShotFramingMath.clampCropCenter(
                                            selectedShot.crop.centerX,
                                            selectedShot.crop.centerY,
                                            nextZoom,
                                            currentJob.sourceWidth,
                                            currentJob.sourceHeight
                                        )
                                        viewModel.updateShotCrop(
                                            selectedShot.id,
                                            ShotCrop(centerX = cx, centerY = cy, zoom = nextZoom),
                                            sourceRelMs
                                        )
                                    },
                                    onZoomIn = {
                                        val nextZoom = (selectedShot.crop.zoom * 1.2f)
                                            .coerceIn(ShotFramingMath.MIN_ZOOM, ShotFramingMath.MAX_ZOOM)
                                        val (cx, cy) = ShotFramingMath.clampCropCenter(
                                            selectedShot.crop.centerX,
                                            selectedShot.crop.centerY,
                                            nextZoom,
                                            currentJob.sourceWidth,
                                            currentJob.sourceHeight
                                        )
                                        viewModel.updateShotCrop(
                                            selectedShot.id,
                                            ShotCrop(centerX = cx, centerY = cy, zoom = nextZoom),
                                            sourceRelMs
                                        )
                                    },
                                    onDetectCuts = { viewModel.detectCameraCutsForActiveClip() },
                                    onNewCropHere = { viewModel.splitActiveShotAtCurrentTime(sourceRelMs) },
                                    onAddMovePoint = { viewModel.addMovePointAtCurrentTime(selectedShot.id, sourceRelMs) },
                                    onRemoveMovePoint = { mpId -> viewModel.removeMovePoint(selectedShot.id, mpId) },
                                    onOpenCopyDialog = { showCopyCropDialog = true },
                                    onResetShot = { viewModel.resetShotCrop(selectedShot.id) },
                                    onRemoveManualCut = { viewModel.removeShotCut(selectedShot.id) }
                                )
                            }

                            LayoutTrayTab.SPLIT -> {
                                SplitTrayContent(
                                    shots = resolvedShots,
                                    activeShot = selectedShot,
                                    clipDurationMs = clipDurationMs,
                                    sourceDurationMs = sourceDurationMs,
                                    currentRelMs = sourceRelMs,
                                    pauseCuts = pauseCuts,
                                    editingFirstHalf = editingSplitFirstHalf,
                                    secondaryError = secondaryPlayerError,
                                    onSelectEditingHalf = { isFirst -> editingSplitFirstHalf = isFirst },
                                    onSelectShot = { shot -> viewModel.selectFramingShot(shot.id) },
                                    onSeekRelMs = { rel ->
                                        viewModel.clipPlayer.seekTo(clipStartMs + rel.coerceIn(0L, clipDurationMs))
                                    },
                                    onSelectMode = { mode -> viewModel.setShotSplitMode(selectedShot.id, mode) },
                                    onSwapHalves = { viewModel.swapShotSplitHalves(selectedShot.id) },
                                    onResetSplit = { viewModel.resetShotSplit(selectedShot.id) },
                                    onSelectSecondSourceMode = { srcMode ->
                                        viewModel.setShotSplitSecondSource(selectedShot.id, srcMode)
                                    },
                                    onUpdateSecondStartMs = { startMs ->
                                        viewModel.setShotSplitSecondSource(
                                            selectedShot.id,
                                            SplitSecondSourceMode.ANOTHER_MOMENT,
                                            startMs
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Tab Bar (Ratio / Background / Adjust / Color / Crop / Split) — bright green active pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 2.dp)
                    .testTag("layout_tab_bar"),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LayoutTrayTab.entries.forEach { tab ->
                    val isSelected = activeTrayTab == tab
                    Box(
                        modifier = Modifier
                            .widthIn(min = 52.dp)
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable {
                                activeTrayTab = if (isSelected) null else tab
                            }
                            .semantics(mergeDescendants = true) {
                                role = Role.Tab
                                selected = isSelected
                                contentDescription = "${tab.label} controls"
                            }
                            .testTag("layout_tab_${tab.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) Accent else Color.Transparent)
                                .border(
                                    width = if (isSelected) 1.dp else 0.dp,
                                    color = if (isSelected) Accent else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.label,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) OnAccent else TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    // Sharpness Details Dialog (shows both warnings + actions when tapped)
    if (showSharpnessDialog) {
        val badgeColor = sharpnessRatingColor(sharpness.rating)
        AlertDialog(
            onDismissRequest = { showSharpnessDialog = false },
            containerColor = Surface,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (sharpness.rating == SharpnessRating.SOFT || sharpness.rating == SharpnessRating.VERY_SOFT) {
                            Icons.Default.WarningAmber
                        } else {
                            Icons.Default.HighQuality
                        },
                        contentDescription = null,
                        tint = badgeColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = sharpness.badgeText,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (sharpness.explanationText.isNotBlank()) {
                        Text(
                            text = sharpness.explanationText,
                            fontSize = 13.sp,
                            color = TextSecondary,
                            modifier = Modifier.testTag("sharpness_explanation")
                        )
                    }
                    if (!sharpness.tipMessage.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Raised)
                                .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("sharpness_tip_banner")
                        ) {
                            Text(
                                text = sharpness.tipMessage,
                                fontSize = 13.sp,
                                color = TextPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (sharpness.primaryAction != null && sharpness.primaryActionLabel != null) {
                    Button(
                        onClick = {
                            when (sharpness.primaryAction) {
                                SharpnessTipAction.ResetToFitted,
                                SharpnessTipAction.SwitchToFitBlur,
                                SharpnessTipAction.SwitchToSplit -> resetToFittedCentered()
                            }
                            showSharpnessDialog = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("sharpness_tip_primary_button")
                    ) {
                        Text(sharpness.primaryActionLabel, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Button(
                        onClick = { showSharpnessDialog = false },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Close", fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                if (sharpness.secondaryAction != null && sharpness.secondaryActionLabel != null) {
                    TextButton(
                        onClick = {
                            when (sharpness.secondaryAction) {
                                SharpnessTipAction.ResetToFitted,
                                SharpnessTipAction.SwitchToFitBlur,
                                SharpnessTipAction.SwitchToSplit -> resetToFittedCentered()
                            }
                            showSharpnessDialog = false
                        },
                        modifier = Modifier.testTag("sharpness_tip_secondary_button")
                    ) {
                        Text(sharpness.secondaryActionLabel, color = TextPrimary)
                    }
                } else if (sharpness.primaryAction != null) {
                    TextButton(onClick = { showSharpnessDialog = false }) {
                        Text("Close", color = TextSecondary)
                    }
                }
            }
        )
    }

    // Custom Hex Color Picker Dialog
    if (showColorPicker) {
        AlertDialog(
            onDismissRequest = { showColorPicker = false },
            title = { Text("Pick Background Color", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(COLOR_PRESET_SWATCHES) { col ->
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(col))
                                    .border(1.dp, DividerColor, CircleShape)
                                    .clickable {
                                        pushCanvasUpdate(newBackground = Background.Color(col))
                                        showColorPicker = false
                                    }
                            )
                        }
                    }

                    Text("Custom Hex Code:", color = TextSecondary, fontSize = 13.sp)
                    OutlinedTextField(
                        value = colorPickerHexInput,
                        onValueChange = { colorPickerHexInput = it },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = Raised
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        try {
                            val cleanHex = colorPickerHexInput.removePrefix("#").trim()
                            val parsedLong = (if (cleanHex.length == 6) "FF$cleanHex" else cleanHex).toLong(16)
                            pushCanvasUpdate(newBackground = Background.Color(parsedLong))
                        } catch (e: Exception) {
                            AppErrorReporter.report(
                                source = "LayoutScreen",
                                throwable = e,
                                userMessage = "Invalid hex color \"$colorPickerHexInput\": ${e.localizedMessage}",
                                severity = AppErrorSeverity.WARNING
                            )
                        }
                        showColorPicker = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Apply", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showColorPicker = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }

    // Save / Apply Recipe Dialog (opened from the header ⋮ menu)
    if (showRecipeDialog) {
        val savedRecipes = currentJob.recipes
        AlertDialog(
            onDismissRequest = onDismissRecipeDialog,
            title = { Text("Layout Recipe", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Save current zoom, position, corners, rotation, flip, and background.",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                    OutlinedTextField(
                        value = recipeNameInput,
                        onValueChange = { recipeNameInput = it },
                        label = { Text("Recipe Name", fontSize = 12.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = Raised
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (savedRecipes.isNotEmpty()) {
                        Text("Apply saved recipe:", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            savedRecipes.takeLast(4).forEach { recipe ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Raised)
                                        .clickable {
                                            viewModel.applyRecipe(recipe)
                                            onDismissRecipeDialog()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = recipe.name,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "Apply",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Accent
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveCurrentLayoutAsRecipe(recipeNameInput)
                        onDismissRecipeDialog()
                        recipeNameInput = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRecipeDialog) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }

    if (showCopyCropDialog && resolvedShots.size > 1) {
        CopyCropFromShotDialog(
            shots = resolvedShots,
            targetShotId = selectedShot.id,
            onPickSource = { sourceShot ->
                viewModel.copyCropFromShot(targetShotId = selectedShot.id, sourceShotId = sourceShot.id)
                showCopyCropDialog = false
            },
            onDismiss = { showCopyCropDialog = false }
        )
    }
}

private fun sharpnessRatingColor(rating: SharpnessRating): Color = when (rating) {
    SharpnessRating.SHARP -> Accent
    SharpnessRating.GOOD -> Color(0xFF84CC16)
    SharpnessRating.SOFT -> AccentYellow
    SharpnessRating.VERY_SOFT -> ErrorRed
}

@Composable
private fun CompactSharpnessPill(
    assessment: SharpnessAssessment,
    onClick: () -> Unit
) {
    val badgeColor = sharpnessRatingColor(assessment.rating)
    val shortUpscale = String.format(Locale.US, "%.1f×", assessment.upscaleFactor)
    val compactText = "${assessment.rating.label} $shortUpscale"

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "${assessment.badgeText}. Tap for details."
            }
            .testTag("sharpness_badge"),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(Surface)
                .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = compactText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = badgeColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PreviewResetPill(
    isCenteredAndFitted: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "Reset video position and zoom"
            }
            .testTag("layout_reset_button"),
        contentAlignment = Alignment.CenterEnd
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(Surface)
                .border(
                    width = 1.dp,
                    color = if (isCenteredAndFitted) DividerColor else Accent.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(14.dp)
                )
                .padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.RestartAlt,
                contentDescription = null,
                tint = if (isCenteredAndFitted) TextPrimary else Accent,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "Reset",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isCenteredAndFitted) TextPrimary else Accent,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun BackgroundTrayContent(
    background: Background,
    imageDownscaleNotice: String?,
    onSelectNone: () -> Unit,
    onSelectBlur: () -> Unit,
    onSelectImage: () -> Unit,
    onSelectColor: () -> Unit,
    onUpdateBackground: (Background) -> Unit,
    onOpenCustomColor: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("layout_background_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TrayBackgroundTile(
                label = "None",
                isSelected = background is Background.None,
                onClick = onSelectNone,
                modifier = Modifier
                    .weight(1f)
                    .testTag("bg_tile_none")
            ) {
                Icon(
                    imageVector = Icons.Default.Block,
                    contentDescription = "No background",
                    tint = if (background is Background.None) OnAccent else TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }

            TrayBackgroundTile(
                label = "Blur",
                isSelected = background is Background.Blur,
                onClick = onSelectBlur,
                modifier = Modifier
                    .weight(1f)
                    .testTag("bg_tile_blur")
            ) {
                Icon(
                    imageVector = Icons.Default.BlurOn,
                    contentDescription = "Blurred video background",
                    tint = if (background is Background.Blur) OnAccent else TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }

            TrayBackgroundTile(
                label = "Image",
                isSelected = background is Background.Image,
                onClick = onSelectImage,
                modifier = Modifier
                    .weight(1f)
                    .testTag("bg_tile_image")
            ) {
                Icon(
                    imageVector = if (background is Background.Image) Icons.Default.Image else Icons.Default.Add,
                    contentDescription = "Pick background image",
                    tint = if (background is Background.Image) OnAccent else TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }

            TrayBackgroundTile(
                label = "Color",
                isSelected = background is Background.Color,
                onClick = onSelectColor,
                modifier = Modifier
                    .weight(1f)
                    .testTag("bg_tile_color")
            ) {
                Icon(
                    imageVector = Icons.Default.Palette,
                    contentDescription = "Solid color background",
                    tint = if (background is Background.Color) OnAccent else TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        when (background) {
            is Background.None -> Unit

            is Background.Blur -> {
                DesignSystemSlider(
                    label = "Blur",
                    value = background.strength * 100f,
                    onValueChange = { pct ->
                        onUpdateBackground(background.copy(strength = (pct / 100f).coerceIn(0f, 1f)))
                    },
                    valueRange = 0f..100f,
                    valueText = "${(background.strength * 100f).roundToInt()}",
                    labelWidth = 52.dp,
                    modifier = Modifier.testTag("layout_blur_strength_slider")
                )
            }

            is Background.Image -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onSelectImage,
                        colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("bg_image_replace_button")
                    ) {
                        Text("Replace image", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = onSelectNone,
                        colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = ErrorRed),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Remove", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                DesignSystemSlider(
                    label = "Blur",
                    value = background.blur * 100f,
                    onValueChange = { pct ->
                        onUpdateBackground(background.copy(blur = (pct / 100f).coerceIn(0f, 1f)))
                    },
                    valueRange = 0f..100f,
                    valueText = "${(background.blur * 100f).roundToInt()}",
                    labelWidth = 52.dp,
                    modifier = Modifier.testTag("layout_image_blur_slider")
                )

                if (!imageDownscaleNotice.isNullOrBlank()) {
                    Text(
                        text = imageDownscaleNotice,
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }
            }

            is Background.Color -> {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("layout_color_swatches_row"),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(COLOR_PRESET_SWATCHES) { argb ->
                        val isChosen = background.argb == argb
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { onUpdateBackground(Background.Color(argb)) }
                                .testTag("color_swatch_${argb.toString(16)}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(
                                        width = if (isChosen) 2.5.dp else 1.dp,
                                        color = if (isChosen) Accent else DividerColor,
                                        shape = CircleShape
                                    )
                            )
                        }
                    }
                    item {
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable {
                                    onOpenCustomColor(String.format("#%06X", (0xFFFFFFL and background.argb)))
                                }
                                .testTag("layout_custom_color_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(17.dp))
                                    .background(Raised)
                                    .border(1.dp, DividerColor, RoundedCornerShape(17.dp))
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Custom #",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }

            is Background.Gradient -> {
                Text(
                    text = "Custom gradient background",
                    fontSize = 12.sp,
                    color = TextSecondary,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun TrayBackgroundTile(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .background(if (isSelected) Accent else Raised)
            .border(
                width = 1.dp,
                color = if (isSelected) Accent else DividerColor,
                shape = shape
            )
            .semantics(mergeDescendants = true) {
                role = Role.RadioButton
                selected = isSelected
            }
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        icon()
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) OnAccent else TextPrimary,
            maxLines = 1
        )
    }
}

@Composable
private fun AdjustTrayContent(
    window: VideoWindow,
    onRotate90: () -> Unit,
    onToggleFlip: () -> Unit,
    onCornerRadiusChange: (Float) -> Unit
) {
    val rotDeg = normalizeQuarterRotation(window.rotationDeg)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (rotDeg != 0) Accent.copy(alpha = 0.16f) else Raised)
                    .border(
                        width = if (rotDeg != 0) 1.5.dp else 1.dp,
                        color = if (rotDeg != 0) Accent else DividerColor,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable(onClick = onRotate90)
                    .testTag("layout_rotate_90_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Rotate90DegreesCw,
                        contentDescription = "Rotate video 90 degrees",
                        tint = if (rotDeg != 0) Accent else TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (rotDeg == 0) "Rotate 90°" else "Rotate ($rotDeg°)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (rotDeg != 0) Accent else TextPrimary
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (window.flipHorizontal) Accent.copy(alpha = 0.16f) else Raised)
                    .border(
                        width = if (window.flipHorizontal) 1.5.dp else 1.dp,
                        color = if (window.flipHorizontal) Accent else DividerColor,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable(onClick = onToggleFlip)
                    .testTag("layout_flip_horizontal_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Flip,
                        contentDescription = "Flip video horizontal",
                        tint = if (window.flipHorizontal) Accent else TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Flip horizontal",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (window.flipHorizontal) Accent else TextPrimary
                    )
                }
            }
        }

        DesignSystemSlider(
            label = "Corners",
            value = window.cornerRadiusDp.coerceIn(0f, 40f),
            onValueChange = onCornerRadiusChange,
            valueRange = 0f..40f,
            valueText = "${window.cornerRadiusDp.toInt()} dp",
            labelWidth = 64.dp,
            modifier = Modifier.testTag("layout_corners_slider")
        )
    }
}

@Composable
private fun ColorTrayContent(
    activeColor: ColorAdjustments,
    selectedChannel: ColorAdjustmentChannel,
    onSelectChannel: (ColorAdjustmentChannel) -> Unit,
    onApplyPreset: (ColorPreset) -> Unit,
    onResetColor: () -> Unit,
    onUpdateChannel: (ColorAdjustmentChannel, Float) -> Unit,
    onFinishChannelDrag: () -> Unit
) {
    val bPct = (activeColor.brightness * 100f).roundToInt()
    val cPct = (activeColor.contrast * 100f).roundToInt()
    val sPct = (activeColor.saturation * 100f).roundToInt()
    val wPct = (activeColor.warmth * 100f).roundToInt()
    val tPct = (activeColor.tint * 100f).roundToInt()

    val channelValue = when (selectedChannel) {
        ColorAdjustmentChannel.BRIGHTNESS -> activeColor.brightness * 100f
        ColorAdjustmentChannel.CONTRAST -> activeColor.contrast * 100f
        ColorAdjustmentChannel.SATURATION -> activeColor.saturation * 100f
        ColorAdjustmentChannel.TEMPERATURE -> activeColor.warmth * 100f
        ColorAdjustmentChannel.TINT -> activeColor.tint * 100f
    }.coerceIn(-100f, 100f)

    val channelPct = channelValue.roundToInt()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("layout_color_section"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // Row 1: Horizontally scrolling filter presets (next chip visibly peeking) + pinned Reset button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ColorPreset.entries.forEach { preset ->
                    val matchesPreset =
                        bPct == (preset.adjustments.brightness * 100f).roundToInt() &&
                            cPct == (preset.adjustments.contrast * 100f).roundToInt() &&
                            sPct == (preset.adjustments.saturation * 100f).roundToInt() &&
                            wPct == (preset.adjustments.warmth * 100f).roundToInt() &&
                            tPct == (preset.adjustments.tint * 100f).roundToInt()

                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 64.dp, minHeight = 48.dp)
                            .clickable { onApplyPreset(preset) }
                            .semantics(mergeDescendants = true) {
                                role = Role.RadioButton
                                selected = matchesPreset
                            }
                            .testTag("color_preset_${preset.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .height(38.dp)
                                .widthIn(min = 66.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (matchesPreset) Accent else Raised)
                                .border(
                                    width = 1.dp,
                                    color = if (matchesPreset) Accent else DividerColor,
                                    shape = RoundedCornerShape(11.dp)
                                )
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = preset.label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (matchesPreset) OnAccent else TextPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clickable(onClick = onResetColor)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        contentDescription = "Reset color adjustments"
                    }
                    .testTag("layout_color_reset_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .height(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Raised)
                        .border(
                            width = 1.dp,
                            color = if (activeColor.isDefault) DividerColor else Accent.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(11.dp)
                        )
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        tint = if (activeColor.isDefault) TextSecondary else Accent,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Reset",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (activeColor.isDefault) TextSecondary else Accent,
                        maxLines = 1
                    )
                }
            }
        }

        // Row 2: Horizontally scrolling adjustment chips (sized so next chip peeks on right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ColorAdjustmentChannel.entries.forEach { channel ->
                val isSelected = selectedChannel == channel
                val isModified = when (channel) {
                    ColorAdjustmentChannel.BRIGHTNESS -> bPct != 0
                    ColorAdjustmentChannel.CONTRAST -> cPct != 0
                    ColorAdjustmentChannel.SATURATION -> sPct != 0
                    ColorAdjustmentChannel.TEMPERATURE -> wPct != 0
                    ColorAdjustmentChannel.TINT -> tPct != 0
                }

                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable { onSelectChannel(channel) }
                        .semantics(mergeDescendants = true) {
                            role = Role.Tab
                            selected = isSelected
                        }
                        .testTag("color_chip_${channel.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .height(38.dp)
                            .widthIn(min = 106.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (isSelected) Accent else Raised)
                            .border(
                                width = 1.dp,
                                color = when {
                                    isSelected -> Accent
                                    isModified -> Accent.copy(alpha = 0.5f)
                                    else -> DividerColor
                                },
                                shape = RoundedCornerShape(11.dp)
                            )
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = channel.label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = when {
                                isSelected -> OnAccent
                                isModified -> Accent
                                else -> TextPrimary
                            },
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Fixed single slider underneath shared by all 5 adjustment chips
        DesignSystemSlider(
            label = selectedChannel.label,
            value = channelValue,
            onValueChange = { v -> onUpdateChannel(selectedChannel, v) },
            onValueChangeFinished = onFinishChannelDrag,
            valueRange = -100f..100f,
            valueText = if (channelPct > 0) "+$channelPct" else "$channelPct",
            labelWidth = 86.dp,
            modifier = Modifier.testTag(selectedChannel.sliderTestTag)
        )

        val hint = selectedChannel.hint
        if (hint != null) {
            Text(
                text = hint,
                fontSize = 11.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 0.dp)
            )
        }
    }
}
