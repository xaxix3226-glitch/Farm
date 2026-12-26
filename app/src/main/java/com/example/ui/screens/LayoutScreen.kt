package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.layout.SharpnessMeter
import com.example.domain.layout.SharpnessTipAction
import com.example.domain.model.Background
import com.example.domain.model.ColorPreset
import com.example.domain.model.VideoWindow
import com.example.domain.model.toCanvasLayout
import com.example.domain.transcription.PauseDetector
import com.example.ui.MainViewModel
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.AspectRatioSelector
import com.example.ui.components.CaptionsStatusBanner
import com.example.ui.components.DesignSystemSlider
import com.example.ui.components.LayoutPreviewFrame
import com.example.ui.components.SharpnessBadge
import com.example.ui.theme.Accent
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

@Composable
fun LayoutScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val job by viewModel.currentJob.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()
    val clipTranscriptionState by viewModel.clipTranscriptionState.collectAsState()
    val layoutGestureHudActive by viewModel.layoutGestureHudActive.collectAsState()
    val isHoldToCompare by viewModel.isColorHoldToCompare.collectAsState()
    val layoutFallbackMessage by viewModel.layoutFallbackMessage.collectAsState()
    val videoEffectsError by viewModel.clipPlayer.videoEffectsError.collectAsState()
    val currentJob = job ?: return

    val settings = currentJob.settings
    val showApplyAllSwitch = currentJob.clips.size > 1 && !currentJob.isBatch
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
    val canvasLayout = remember(rawActiveLayout) { rawActiveLayout.toCanvasLayout() }
    val window = canvasLayout.window
    val background = canvasLayout.background

    val aspect = settings.aspect
    val outDims = remember(settings.resolution, aspect) {
        SharpnessMeter.outputDimensions(settings.resolution, aspect)
    }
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

    var showSafeZones by remember { mutableStateOf(false) }
    var showColorPicker by remember { mutableStateOf(false) }
    var colorPickerHexInput by remember { mutableStateOf("#171915") }
    var imageDownscaleNotice by remember { mutableStateOf<String?>(null) }
    var showRecipeDialog by remember { mutableStateOf(false) }
    var recipeNameInput by remember { mutableStateOf("") }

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

    DisposableEffect(Unit) {
        onDispose {
            viewModel.setColorHoldToCompare(false)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .testTag("layout_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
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

            // TOP BAR: Apply to all clips switch (conditional) + Safe zones + Recipe + Hold to compare
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showApplyAllSwitch) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { viewModel.toggleLayoutApplyToAllClips(!applyToAllClips) }
                    ) {
                        Text(
                            text = "Apply to all clips",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (applyToAllClips) Accent else TextSecondary
                        )
                        Switch(
                            checked = applyToAllClips,
                            onCheckedChange = { all -> viewModel.toggleLayoutApplyToAllClips(all) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Ground,
                                checkedTrackColor = Accent,
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = Raised
                            ),
                            modifier = Modifier.testTag("layout_apply_all_switch")
                        )
                    }
                } else {
                    Spacer(Modifier.size(1.dp))
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isHoldToCompare) Accent else Surface)
                            .border(
                                width = 1.dp,
                                color = if (isHoldToCompare) Accent else DividerColor,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    viewModel.setColorHoldToCompare(true)
                                    try {
                                        waitForUpOrCancellation()
                                    } finally {
                                        viewModel.setColorHoldToCompare(false)
                                    }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("layout_hold_to_compare_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Hold to compare",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isHoldToCompare) OnAccent else TextPrimary
                        )
                    }

                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (showSafeZones) Accent.copy(alpha = 0.2f) else Raised)
                            .clickable { showSafeZones = !showSafeZones }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("layout_safe_zones_toggle"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Safe zones",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (showSafeZones) Accent else TextSecondary
                        )
                    }

                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Raised)
                            .clickable { showRecipeDialog = true }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("layout_recipe_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BookmarkBorder,
                                contentDescription = "Recipes",
                                tint = Accent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text("Recipe", fontSize = 12.sp, color = TextPrimary)
                        }
                    }
                }
            }
        }

        // FIXED PREVIEW SECTION (~60% normally, expands in gesture HUD)
        Column(
            modifier = Modifier
                .weight(if (layoutGestureHudActive) 1f else 0.58f)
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
                val isCenteredAndFitted =
                    window.scale <= 1.005f &&
                        kotlin.math.abs(window.panX - 0.5f) <= 0.005f &&
                        kotlin.math.abs(window.panY - 0.5f) <= 0.005f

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
                    interactive = true,
                    onUpdateWindow = { updatedWin ->
                        pushCanvasUpdate(newWindow = updatedWin)
                    },
                    onGestureActiveChanged = { active ->
                        if (active) viewModel.setLayoutGestureHudActive(true)
                    },
                    showRuleOfThirdsGrid = layoutGestureHudActive,
                    showSafeZones = showSafeZones && !layoutGestureHudActive,
                    sampleAutoContrastLuminance = resolvedAutoContrast,
                    captionPosX = resolvedPosX,
                    captionPosY = resolvedPosY,
                    onSampledLuminance = { sampledLuminance = it },
                    colorAdjustments = activeColor,
                    colorCompareOff = isHoldToCompare,
                    flashes = activeClip?.hookFlashes.orEmpty(),
                    previewEditedTimeMs = if (activeClip != null) {
                        PauseDetector.sourceRelToEditedMs(
                            sourceRelMs = (currentPositionMs - activeClip.startMs).coerceAtLeast(0L),
                            cuts = activeClip.pauseCuts
                        )
                    } else 0L,
                    modifier = Modifier.fillMaxSize()
                ) {
                    // Captions & Hook overlay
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
                        // Top-left live lime zoom pill ("1.42×")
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

                        // Bottom-center cover-fill pill ("Fills frame at X×")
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
                        // Live aspect & output resolution badge (TopStart)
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
                                    .background(Ground.copy(alpha = 0.86f))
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

                        // Small Reset button to return video to fitted & centered (TopEnd, 48dp touch area)
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clickable { resetToFittedCentered() }
                                .padding(6.dp)
                                .testTag("layout_reset_button"),
                            contentAlignment = Alignment.TopEnd
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Ground.copy(alpha = 0.82f))
                                    .border(
                                        width = 1.dp,
                                        color = if (isCenteredAndFitted) DividerColor else Accent.copy(alpha = 0.6f),
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RestartAlt,
                                    contentDescription = "Reset video position and zoom",
                                    tint = if (isCenteredAndFitted) TextSecondary else Accent,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "Reset",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isCenteredAndFitted) TextSecondary else Accent
                                )
                            }
                        }
                    }
                }
            }

            if (!layoutGestureHudActive) {
                SharpnessBadge(
                    assessment = sharpness,
                    onAction = { action ->
                        when (action) {
                            SharpnessTipAction.ResetToFitted -> resetToFittedCentered()
                            SharpnessTipAction.SwitchToFitBlur,
                            SharpnessTipAction.SwitchToSplit -> resetToFittedCentered()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }

        if (layoutGestureHudActive) {
            // ACTIVE GESTURE HUD FOOTER: Hint + Reset & Done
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
            // SCROLLABLE CONTROLS PANEL (~42% screen height)
            Box(
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .background(Surface)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Aspect Ratio Selector
                    AspectRatioSelector(
                        selectedAspect = aspect,
                        onSelectAspect = { chosen -> viewModel.updateAspect(chosen) }
                    )

                    // 2. Background Selector (None / Blur / Image / Color)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("layout_background_section"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Background",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CanvasBackgroundTile(
                                label = "None",
                                isSelected = background is Background.None,
                                onClick = { pushCanvasUpdate(newBackground = Background.None) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("bg_tile_none")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Block,
                                        contentDescription = "No background",
                                        tint = if (background is Background.None) Accent else TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            CanvasBackgroundTile(
                                label = "Blur",
                                isSelected = background is Background.Blur,
                                onClick = {
                                    val curStrength = (background as? Background.Blur)?.strength ?: 0.6f
                                    pushCanvasUpdate(newBackground = Background.Blur(curStrength))
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("bg_tile_blur")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color(0xFF1F242D)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.BlurOn,
                                        contentDescription = "Blurred video background",
                                        tint = if (background is Background.Blur) Accent else TextSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            CanvasBackgroundTile(
                                label = "Image",
                                isSelected = background is Background.Image,
                                onClick = { launchImagePicker() },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("bg_tile_image")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Raised),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (background is Background.Image) Icons.Default.Image else Icons.Default.Add,
                                        contentDescription = "Pick background image",
                                        tint = if (background is Background.Image) Accent else TextSecondary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }

                            CanvasBackgroundTile(
                                label = "Color",
                                isSelected = background is Background.Color,
                                onClick = {
                                    if (background is Background.Color) {
                                        colorPickerHexInput = String.format("#%06X", (0xFFFFFFL and background.argb))
                                        showColorPicker = true
                                    } else {
                                        pushCanvasUpdate(newBackground = Background.Color(0xFF171915L))
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("bg_tile_color")
                            ) {
                                val col = (background as? Background.Color)?.argb ?: 0xFF171915L
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color(col)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Palette,
                                        contentDescription = "Solid color background",
                                        tint = if (col == 0xFFFFFFFFL) Color.Black else Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        when (val bg = background) {
                            is Background.None -> Unit

                            is Background.Blur -> {
                                DesignSystemSlider(
                                    label = "Blur",
                                    value = bg.strength * 100f,
                                    onValueChange = { pct ->
                                        pushCanvasUpdate(newBackground = bg.copy(strength = (pct / 100f).coerceIn(0f, 1f)))
                                    },
                                    valueRange = 0f..100f,
                                    valueText = "${(bg.strength * 100f).roundToInt()}",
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
                                        onClick = { launchImagePicker() },
                                        colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .height(40.dp)
                                            .testTag("bg_image_replace_button")
                                    ) {
                                        Text("Replace image", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Button(
                                        onClick = { pushCanvasUpdate(newBackground = Background.None) },
                                        colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = ErrorRed),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.height(40.dp)
                                    ) {
                                        Text("Remove", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }

                                DesignSystemSlider(
                                    label = "Blur",
                                    value = bg.blur * 100f,
                                    onValueChange = { pct ->
                                        pushCanvasUpdate(newBackground = bg.copy(blur = (pct / 100f).coerceIn(0f, 1f)))
                                    },
                                    valueRange = 0f..100f,
                                    valueText = "${(bg.blur * 100f).roundToInt()}",
                                    modifier = Modifier.testTag("layout_image_blur_slider")
                                )

                                imageDownscaleNotice?.let { notice ->
                                    Text(text = notice, fontSize = 11.sp, color = TextSecondary)
                                }
                            }

                            is Background.Color -> {
                                LazyRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("layout_color_swatches_row"),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    items(COLOR_PRESET_SWATCHES) { argb ->
                                        val isChosen = bg.argb == argb
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .background(Color(argb))
                                                .border(
                                                    width = if (isChosen) 2.5.dp else 1.dp,
                                                    color = if (isChosen) Accent else DividerColor,
                                                    shape = CircleShape
                                                )
                                                .clickable {
                                                    pushCanvasUpdate(newBackground = Background.Color(argb))
                                                }
                                                .testTag("color_swatch_${argb.toString(16)}")
                                        )
                                    }
                                    item {
                                        Box(
                                            modifier = Modifier
                                                .height(36.dp)
                                                .clip(RoundedCornerShape(18.dp))
                                                .background(Raised)
                                                .border(1.dp, DividerColor, RoundedCornerShape(18.dp))
                                                .clickable {
                                                    colorPickerHexInput = String.format("#%06X", (0xFFFFFFL and bg.argb))
                                                    showColorPicker = true
                                                }
                                                .padding(horizontal = 12.dp)
                                                .testTag("layout_custom_color_button"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("Custom #", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                                        }
                                    }
                                }
                            }

                            is Background.Gradient -> {
                                Text(
                                    text = "Custom gradient background",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    // 3. Corners slider (0..40 dp)
                    DesignSystemSlider(
                        label = "Corners",
                        value = window.cornerRadiusDp.coerceIn(0f, 40f),
                        onValueChange = { c ->
                            pushCanvasUpdate(newWindow = window.copy(cornerRadiusDp = c.coerceIn(0f, 40f)))
                        },
                        valueRange = 0f..40f,
                        valueText = "${window.cornerRadiusDp.toInt()} dp",
                        modifier = Modifier.testTag("layout_corners_slider")
                    )

                    // 5. Rotate 90° & Flip horizontal buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val rotDeg = normalizeQuarterRotation(window.rotationDeg)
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
                                .clickable {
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
                                }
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
                                .clickable {
                                    pushCanvasUpdate(
                                        newWindow = window.copy(flipHorizontal = !window.flipHorizontal)
                                    )
                                }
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

                    // 6. Color section (Presets + Brightness, Contrast, Saturation, Temperature, Tint + Reset + Apply to all clips)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Surface)
                            .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("layout_color_section"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val activeColorError = layoutFallbackMessage ?: videoEffectsError
                        if (!activeColorError.isNullOrBlank()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ErrorRed.copy(alpha = 0.14f))
                                    .border(1.dp, ErrorRed.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                                    .testTag("layout_color_error_banner"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = activeColorError,
                                    fontSize = 12.sp,
                                    color = ErrorRed,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { viewModel.clearLayoutFallbackMessage() },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("layout_color_error_dismiss")
                                ) {
                                    Text("Dismiss", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ErrorRed)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Color",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Row(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Raised)
                                    .border(
                                        width = 1.dp,
                                        color = if (activeColor.isDefault) DividerColor else Accent.copy(alpha = 0.6f),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { viewModel.resetActiveColorAdjustments() }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("layout_color_reset_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RestartAlt,
                                    contentDescription = "Reset color adjustments",
                                    tint = if (activeColor.isDefault) TextSecondary else Accent,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Reset",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (activeColor.isDefault) TextSecondary else Accent
                                )
                            }
                        }

                        // Preset chips: None, Vivid, Warm, Cool, Cinematic, Black & White
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val bPct = (activeColor.brightness * 100f).roundToInt()
                            val cPct = (activeColor.contrast * 100f).roundToInt()
                            val sPct = (activeColor.saturation * 100f).roundToInt()
                            val wPct = (activeColor.warmth * 100f).roundToInt()
                            val tPct = (activeColor.tint * 100f).roundToInt()
                            ColorPreset.entries.forEach { preset ->
                                val matchesPreset =
                                    bPct == (preset.adjustments.brightness * 100f).roundToInt() &&
                                        cPct == (preset.adjustments.contrast * 100f).roundToInt() &&
                                        sPct == (preset.adjustments.saturation * 100f).roundToInt() &&
                                        wPct == (preset.adjustments.warmth * 100f).roundToInt() &&
                                        tPct == (preset.adjustments.tint * 100f).roundToInt()
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (matchesPreset) Accent else Raised)
                                        .border(
                                            width = 1.dp,
                                            color = if (matchesPreset) Accent else DividerColor,
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                        .clickable { viewModel.applyColorPreset(preset) }
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                        .testTag("color_preset_${preset.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = preset.label,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (matchesPreset) OnAccent else TextPrimary
                                    )
                                }
                            }
                        }

                        val bPct = (activeColor.brightness * 100f).roundToInt()
                        DesignSystemSlider(
                            label = "Brightness",
                            value = (activeColor.brightness * 100f).coerceIn(-100f, 100f),
                            onValueChange = { v ->
                                viewModel.updateActiveColorAdjustments(throttlePreview = true) {
                                    it.copy(brightness = (v / 100f).coerceIn(-1f, 1f))
                                }
                            },
                            onValueChangeFinished = { viewModel.flushColorAdjustmentsPreview() },
                            valueRange = -100f..100f,
                            valueText = if (bPct > 0) "+$bPct" else "$bPct",
                            labelWidth = 90.dp,
                            modifier = Modifier.testTag("layout_color_brightness_slider")
                        )

                        val cPct = (activeColor.contrast * 100f).roundToInt()
                        DesignSystemSlider(
                            label = "Contrast",
                            value = (activeColor.contrast * 100f).coerceIn(-100f, 100f),
                            onValueChange = { v ->
                                viewModel.updateActiveColorAdjustments(throttlePreview = true) {
                                    it.copy(contrast = (v / 100f).coerceIn(-1f, 1f))
                                }
                            },
                            onValueChangeFinished = { viewModel.flushColorAdjustmentsPreview() },
                            valueRange = -100f..100f,
                            valueText = if (cPct > 0) "+$cPct" else "$cPct",
                            labelWidth = 90.dp,
                            modifier = Modifier.testTag("layout_color_contrast_slider")
                        )

                        val sPct = (activeColor.saturation * 100f).roundToInt()
                        DesignSystemSlider(
                            label = "Saturation",
                            value = (activeColor.saturation * 100f).coerceIn(-100f, 100f),
                            onValueChange = { v ->
                                viewModel.updateActiveColorAdjustments(throttlePreview = true) {
                                    it.copy(saturation = (v / 100f).coerceIn(-1f, 1f))
                                }
                            },
                            onValueChangeFinished = { viewModel.flushColorAdjustmentsPreview() },
                            valueRange = -100f..100f,
                            valueText = if (sPct > 0) "+$sPct" else "$sPct",
                            labelWidth = 90.dp,
                            modifier = Modifier.testTag("layout_color_saturation_slider")
                        )

                        val wPct = (activeColor.warmth * 100f).roundToInt()
                        DesignSystemSlider(
                            label = "Temperature",
                            value = (activeColor.warmth * 100f).coerceIn(-100f, 100f),
                            onValueChange = { v ->
                                viewModel.updateActiveColorAdjustments(throttlePreview = true) {
                                    it.copy(warmth = (v / 100f).coerceIn(-1f, 1f))
                                }
                            },
                            onValueChangeFinished = { viewModel.flushColorAdjustmentsPreview() },
                            valueRange = -100f..100f,
                            valueText = if (wPct > 0) "+$wPct" else "$wPct",
                            labelWidth = 90.dp,
                            modifier = Modifier.testTag("layout_color_warmth_slider")
                        )

                        val tPct = (activeColor.tint * 100f).roundToInt()
                        DesignSystemSlider(
                            label = "Tint",
                            value = (activeColor.tint * 100f).coerceIn(-100f, 100f),
                            onValueChange = { v ->
                                viewModel.updateActiveColorAdjustments(throttlePreview = true) {
                                    it.copy(tint = (v / 100f).coerceIn(-1f, 1f))
                                }
                            },
                            onValueChangeFinished = { viewModel.flushColorAdjustmentsPreview() },
                            valueRange = -100f..100f,
                            valueText = if (tPct > 0) "+$tPct" else "$tPct",
                            labelWidth = 90.dp,
                            modifier = Modifier.testTag("layout_color_tint_slider")
                        )

                        Text(
                            text = "Temperature: cooler (blue) ↔ warmer (orange) · Tint: green ↔ magenta",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )

                        if (showApplyAllSwitch) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable { viewModel.toggleLayoutApplyToAllClips(!applyToAllClips) }
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Apply to all clips",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Switch(
                                    checked = applyToAllClips,
                                    onCheckedChange = { all -> viewModel.toggleLayoutApplyToAllClips(all) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Ground,
                                        checkedTrackColor = Accent,
                                        uncheckedThumbColor = TextSecondary,
                                        uncheckedTrackColor = Raised
                                    ),
                                    modifier = Modifier.testTag("layout_color_apply_all_switch")
                                )
                            }
                        }
                    }
                }
            }
        }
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
                                    .size(34.dp)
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

    // Save / Apply Recipe Dialog
    if (showRecipeDialog) {
        val savedRecipes = currentJob.recipes
        AlertDialog(
            onDismissRequest = { showRecipeDialog = false },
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
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Raised)
                                        .clickable {
                                            viewModel.applyRecipe(recipe)
                                            showRecipeDialog = false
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
                        showRecipeDialog = false
                        recipeNameInput = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRecipeDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }
}

@Composable
private fun CanvasBackgroundTile(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    preview: @Composable () -> Unit
) {
    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val shape = RoundedCornerShape(12.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(shape)
                .background(Raised)
                .border(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) Accent else DividerColor,
                    shape = shape
                )
        ) {
            preview()
        }

        Spacer(Modifier.height(4.dp))

        Text(
            text = label,
            fontSize = 12.sp,
            color = if (isSelected) Accent else TextSecondary,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
