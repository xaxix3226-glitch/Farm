package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.layout.SharpnessMeter
import com.example.domain.layout.SharpnessTipAction
import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.Layout
import com.example.domain.model.Recipe
import com.example.domain.model.VideoWindow
import com.example.domain.model.Word
import com.example.ui.MainViewModel
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.AspectRatioSelector
import com.example.ui.components.CaptionsStatusBanner
import com.example.ui.components.DesignSystemSlider
import com.example.ui.components.SharpnessBadge
import com.example.ui.components.VideoPlayerView
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.BackgroundStorageHelper
import com.example.util.LayerType
import com.example.util.layoutRects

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
    val currentJob = job ?: return

    val settings = currentJob.settings
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId } ?: currentJob.clips.firstOrNull()
    val activeLayout = activeClip?.layoutOverride ?: settings.layout
    val aspect = settings.aspect
    val outDims = remember(settings.resolution, aspect) {
        SharpnessMeter.outputDimensions(settings.resolution, aspect)
    }
    val sharpness = remember(
        activeLayout,
        activeClip?.zoomMoments,
        currentJob.sourceWidth,
        currentJob.sourceHeight,
        outDims
    ) {
        SharpnessMeter.assess(
            layout = activeLayout,
            zoomMoments = activeClip?.zoomMoments ?: emptyList(),
            srcW = currentJob.sourceWidth,
            srcH = currentJob.sourceHeight,
            outW = outDims.first,
            outH = outDims.second
        )
    }

    var applyToAllClips by remember { mutableStateOf(activeClip?.layoutOverride == null) }
    var showSafeZones by remember { mutableStateOf(false) }
    var isEditingCropEdges by remember { mutableStateOf(false) }

    // Color picker states
    var showColorPicker by remember { mutableStateOf(false) }
    var colorPickerHexInput by remember { mutableStateOf("#16181D") }
    var colorPickerTarget by remember { mutableStateOf("solid") } // "solid", "gradStart", "gradEnd"

    // Image note state
    var imageDownscaleNotice by remember { mutableStateOf<String?>(null) }

    // Save recipe dialog
    var showSaveRecipeDialog by remember { mutableStateOf(false) }
    var recipeNameInput by remember { mutableStateOf("") }

    fun handlePickedImageUri(uri: Uri) {
        val result = BackgroundStorageHelper.saveBackgroundImage(context, uri)
        if (result != null) {
            imageDownscaleNotice = if (result.wasDownscaled) "Image downscaled to 1080x1920 to save memory" else null
            val fit = (activeLayout as? Layout.Fit) ?: Layout.Fit()
            val updatedBg = Background.Image(
                uriString = result.fileUriString,
                imageId = result.imageId,
                blur = 0.0f
            )
            val newFit = fit.copy(background = updatedBg)
            if (applyToAllClips) {
                viewModel.updateActiveLayout(newFit)
            } else activeClip?.let {
                viewModel.toggleCustomizeClip(it.id, true)
                viewModel.updateActiveLayout(newFit)
            }
        }
    }

    // Zero-permission Photo Picker for background images with SAF fallback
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
                    showBanner = false
                )
                imageDocumentLauncher.launch(arrayOf("image/*"))
            }
        } else {
            imageDocumentLauncher.launch(arrayOf("image/*"))
        }
    }

    LaunchedEffect(activeLayout, aspect) {
        viewModel.applyCurrentLayoutEffect()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
    ) {
        val totalHeight = maxHeight
        val panelMaxHeight = totalHeight * 0.38f

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CaptionsStatusBanner(
                state = clipTranscriptionState,
                onRetry = { viewModel.retryCaptions() },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
            )
            // TOP BAR: Apply to all clips switch + Safe zone toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Apply to all clips",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (applyToAllClips) Accent else TextSecondary
                    )
                    Switch(
                        checked = applyToAllClips,
                        onCheckedChange = { all ->
                            applyToAllClips = all
                            if (all && activeClip != null) {
                                viewModel.resetClipLayoutToDefault(activeClip.id)
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Ground,
                            checkedTrackColor = Accent,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = Raised
                        ),
                        modifier = Modifier.size(24.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (showSafeZones) Accent.copy(alpha = 0.2f) else Raised)
                            .clickable { showSafeZones = !showSafeZones }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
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
                            .clip(RoundedCornerShape(8.dp))
                            .background(Raised)
                            .clickable { showSaveRecipeDialog = true }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Default.BookmarkBorder, contentDescription = null, tint = Accent, modifier = Modifier.size(13.dp))
                            Text("Recipe", fontSize = 12.sp, color = TextPrimary)
                        }
                    }
                }
            }

            // PREVIEW AREA: Dynamically adapts to selected aspect ratio (9:16, 4:5, 1:1, 16:9)
            AspectRatioPreviewContainer(
                aspect = aspect,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                frameModifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black)
                    .border(1.dp, Raised, RoundedCornerShape(16.dp))
                    .testTag("layout_preview_crop_area")
            ) {
                // 1. Hardware video preview with GL shader
                VideoPlayerView(
                    exoPlayer = viewModel.clipPlayer.exoPlayer,
                    isPlaying = isPlaying,
                    onTogglePlayPause = { viewModel.clipPlayer.togglePlayPause() },
                    modifier = Modifier.fillMaxSize()
                )

                // 2. Interactive gestures inside video window (Pan and Pinch-to-scale)
                if (!isEditingCropEdges && activeLayout is Layout.Fit) {
                    val window = activeLayout.resolvedWindow()
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(window) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val newScale = (window.scale * zoom).coerceIn(1.0f, 3.0f)
                                    val newPanX = (window.panX - pan.x / size.width).coerceIn(0f, 1f)
                                    val newPanY = (window.panY - pan.y / size.height).coerceIn(0f, 1f)
                                    val updatedWindow = window.copy(
                                        scale = newScale,
                                        panX = newPanX,
                                        panY = newPanY
                                    )
                                    viewModel.updateActiveLayout(activeLayout.copy(window = updatedWindow))
                                }
                            }
                    )
                }

                // 3. Subtle live window crop boundary indicator (always synced with layoutRects & aspect)
                if (!isEditingCropEdges) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        if (w > 0f && h > 0f) {
                            val calc = layoutRects(
                                layout = activeLayout,
                                srcW = currentJob.sourceWidth,
                                srcH = currentJob.sourceHeight,
                                dstW = w.toInt(),
                                dstH = h.toInt(),
                                aspect = aspect
                            )
                            val fg = calc.layers.firstOrNull { it.type == LayerType.FOREGROUND }
                            if (fg != null && activeLayout is Layout.Fit) {
                                drawRect(
                                    color = Accent.copy(alpha = 0.55f),
                                    topLeft = Offset(fg.dstLeft, fg.dstTop),
                                    size = Size(fg.dstWidth, fg.dstHeight),
                                    style = Stroke(width = 1.5.dp.toPx())
                                )
                            }
                        }
                    }
                }

                // 4. Interactive Crop Edges box with corner & edge handles on preview
                if (isEditingCropEdges && activeLayout is Layout.Fit) {
                    val window = activeLayout.resolvedWindow()
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(window) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val w = size.width
                                    val h = size.height
                                    if (w > 0 && h > 0) {
                                        val dx = dragAmount.x / w
                                        val dy = dragAmount.y / h
                                        val posX = change.position.x / w
                                        val posY = change.position.y / h
                                        val updated = window.copy(
                                            cropLeft = if (posX < 0.35f) (window.cropLeft + dx).coerceIn(0f, 0.4f) else window.cropLeft,
                                            cropRight = if (posX >= 0.35f) (window.cropRight - dx).coerceIn(0f, 0.4f) else window.cropRight,
                                            cropTop = if (posY < 0.35f) (window.cropTop + dy).coerceIn(0f, 0.4f) else window.cropTop,
                                            cropBottom = if (posY >= 0.35f) (window.cropBottom - dy).coerceIn(0f, 0.4f) else window.cropBottom
                                        )
                                        viewModel.updateActiveLayout(activeLayout.copy(window = updated))
                                    }
                                }
                            }
                    ) {
                        val w = size.width
                        val h = size.height
                        val calc = layoutRects(
                            activeLayout,
                            currentJob.sourceWidth,
                            currentJob.sourceHeight,
                            w.toInt(),
                            h.toInt(),
                            aspect
                        )
                        val fg = calc.layers.firstOrNull { it.type == LayerType.FOREGROUND }

                        if (fg != null) {
                            val boxL = fg.dstLeft
                            val boxT = fg.dstTop
                            val boxW = fg.dstWidth
                            val boxH = fg.dstHeight

                            // Crop edge outline
                            drawRect(
                                color = Accent,
                                topLeft = Offset(boxL, boxT),
                                size = Size(boxW, boxH),
                                style = Stroke(width = 2.dp.toPx())
                            )

                            // 4 Corner handles
                            val handleR = 6.dp.toPx()
                            listOf(
                                Offset(boxL, boxT),
                                Offset(boxL + boxW, boxT),
                                Offset(boxL, boxT + boxH),
                                Offset(boxL + boxW, boxT + boxH)
                            ).forEach { corner ->
                                drawCircle(color = Accent, radius = handleR, center = corner)
                            }

                            // 4 Edge handles
                            val edgeHandleSize = Size(14.dp.toPx(), 4.dp.toPx())
                            val edgeHandleSizeV = Size(4.dp.toPx(), 14.dp.toPx())
                            drawRect(color = Accent, topLeft = Offset(boxL + boxW / 2 - 7.dp.toPx(), boxT - 2.dp.toPx()), size = edgeHandleSize)
                            drawRect(color = Accent, topLeft = Offset(boxL + boxW / 2 - 7.dp.toPx(), boxT + boxH - 2.dp.toPx()), size = edgeHandleSize)
                            drawRect(color = Accent, topLeft = Offset(boxL - 2.dp.toPx(), boxT + boxH / 2 - 7.dp.toPx()), size = edgeHandleSizeV)
                            drawRect(color = Accent, topLeft = Offset(boxL + boxW - 2.dp.toPx(), boxT + boxH / 2 - 7.dp.toPx()), size = edgeHandleSizeV)
                        }
                    }
                }

                // 5. Safe Zone lines
                if (showSafeZones) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val topSafe = h * 0.10f
                        val bottomSafe = h * 0.80f
                        drawLine(color = Accent.copy(alpha = 0.5f), start = Offset(0f, topSafe), end = Offset(w, topSafe), strokeWidth = 1.5.dp.toPx())
                        drawLine(color = Accent.copy(alpha = 0.5f), start = Offset(0f, bottomSafe), end = Offset(w, bottomSafe), strokeWidth = 1.5.dp.toPx())
                        drawLine(color = Accent.copy(alpha = 0.3f), start = Offset(w * 0.5f, 0f), end = Offset(w * 0.5f, h), strokeWidth = 1.dp.toPx())
                    }
                }

                // 6. Real captions overlay on top of layout (only when real transcript words exist)
                val realWords = remember(activeClip?.id, activeClip?.words) {
                    activeClip?.words?.filter { !it.outsideClip }.orEmpty()
                }
                if (settings.captionSettings.enabled && realWords.isNotEmpty()) {
                    val template = remember(settings.captionSettings.templateId) {
                        BuiltInTemplates.getById(settings.captionSettings.templateId)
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
                            overrides = settings.captionStyleOverrides
                        )
                    }
                }

                // 7. Live Aspect & Output Dimensions indicator inside crop preview
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Ground.copy(alpha = 0.82f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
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
                    viewModel.updateActiveLayout(targetLayout)
                    isEditingCropEdges = false
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
            )

            // SEGMENTED CONTROL: Fill / Fit / Split
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Surface)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LayoutSegmentItem(
                    label = "Fill",
                    isSelected = activeLayout is Layout.Fill,
                    onClick = {
                        viewModel.updateActiveLayout(Layout.Fill())
                        isEditingCropEdges = false
                    },
                    modifier = Modifier.weight(1f)
                )

                LayoutSegmentItem(
                    label = "Fit",
                    isSelected = activeLayout is Layout.Fit,
                    onClick = {
                        viewModel.updateActiveLayout(Layout.Fit())
                    },
                    modifier = Modifier.weight(1f)
                )

                LayoutSegmentItem(
                    label = "Split",
                    isSelected = activeLayout is Layout.Split,
                    onClick = {
                        viewModel.updateActiveLayout(Layout.Split())
                        isEditingCropEdges = false
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(6.dp))

            // SHORT BOTTOM PANEL (At most 38% of the screen height)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(panelMaxHeight)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .background(Surface)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AspectRatioSelector(
                        selectedAspect = aspect,
                        onSelectAspect = { chosen -> viewModel.updateAspect(chosen) }
                    )

                    when (activeLayout) {
                        is Layout.Fit -> {
                            FitLayoutControlsPanel(
                                fit = activeLayout,
                                isEditingCropEdges = isEditingCropEdges,
                                imageDownscaleNotice = imageDownscaleNotice,
                                onToggleCropEdges = { isEditingCropEdges = !isEditingCropEdges },
                                onResetWindow = {
                                    val defWindow = VideoWindow(heightPct = 56f, positionY = 0.5f)
                                    viewModel.updateActiveLayout(activeLayout.copy(window = defWindow))
                                },
                                onUpdate = { viewModel.updateActiveLayout(it) },
                                onPickImage = { launchImagePicker() },
                                onOpenColorPicker = { target ->
                                    colorPickerTarget = target
                                    showColorPicker = true
                                }
                            )
                        }
                        is Layout.Fill -> {
                            FillLayoutControlsPanel(
                                fill = activeLayout,
                                onUpdate = { viewModel.updateActiveLayout(it) }
                            )
                        }
                        is Layout.Split -> {
                            SplitLayoutControlsPanel(
                                split = activeLayout,
                                onUpdate = { viewModel.updateActiveLayout(it) }
                            )
                        }
                    }
                }
            }
        }
    }

    // Custom Color Picker Dialog
    if (showColorPicker && activeLayout is Layout.Fit) {
        val swatches = listOf(
            0xFF16181DL, 0xFF000000L, 0xFFFFFFFFL, 0xFF5BE49BL,
            0xFF3B82F6L, 0xFFEF4444L, 0xFFFACC15L, 0xFFA855F7L,
            0xFFEC4899L, 0xFFF97316L, 0xFF14B8A6L, 0xFF6366F1L
        )

        AlertDialog(
            onDismissRequest = { showColorPicker = false },
            title = { Text("Pick Color", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Swatches:", color = TextSecondary, fontSize = 13.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(swatches) { col ->
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Color(col))
                                    .border(1.dp, Raised, CircleShape)
                                    .clickable {
                                        when (colorPickerTarget) {
                                            "solid" -> viewModel.updateActiveLayout(activeLayout.copy(background = Background.Color(col)))
                                            "gradStart" -> {
                                                val g = (activeLayout.background as? Background.Gradient) ?: Background.Gradient()
                                                viewModel.updateActiveLayout(activeLayout.copy(background = g.copy(colorA = col)))
                                            }
                                            "gradEnd" -> {
                                                val g = (activeLayout.background as? Background.Gradient) ?: Background.Gradient()
                                                viewModel.updateActiveLayout(activeLayout.copy(background = g.copy(colorB = col)))
                                            }
                                        }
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
                            when (colorPickerTarget) {
                                "solid" -> viewModel.updateActiveLayout(activeLayout.copy(background = Background.Color(parsedLong)))
                                "gradStart" -> {
                                    val g = (activeLayout.background as? Background.Gradient) ?: Background.Gradient()
                                    viewModel.updateActiveLayout(activeLayout.copy(background = g.copy(colorA = parsedLong)))
                                }
                                "gradEnd" -> {
                                    val g = (activeLayout.background as? Background.Gradient) ?: Background.Gradient()
                                    viewModel.updateActiveLayout(activeLayout.copy(background = g.copy(colorB = parsedLong)))
                                }
                            }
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

    // Save Recipe Dialog
    if (showSaveRecipeDialog) {
        AlertDialog(
            onDismissRequest = { showSaveRecipeDialog = false },
            title = { Text("Save Recipe", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Saves current window height, position, corners, crop, and background.", color = TextSecondary, fontSize = 13.sp)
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
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveCurrentLayoutAsRecipe(recipeNameInput)
                        showSaveRecipeDialog = false
                        recipeNameInput = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveRecipeDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }
}

@Composable
private fun LayoutSegmentItem(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) Raised else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) TextPrimary else TextSecondary
        )
    }
}

@Composable
private fun FitLayoutControlsPanel(
    fit: Layout.Fit,
    isEditingCropEdges: Boolean,
    imageDownscaleNotice: String?,
    onToggleCropEdges: () -> Unit,
    onResetWindow: () -> Unit,
    onUpdate: (Layout.Fit) -> Unit,
    onPickImage: () -> Unit,
    onOpenColorPicker: (String) -> Unit
) {
    val window = fit.resolvedWindow()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Video Section Header with Crop edges and Reset
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Video Window",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Raised)
                        .clickable(onClick = onResetWindow)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("Reset", fontSize = 12.sp, color = TextSecondary)
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isEditingCropEdges) Accent.copy(alpha = 0.2f) else Raised)
                        .border(
                            width = if (isEditingCropEdges) 1.5.dp else 0.dp,
                            color = if (isEditingCropEdges) Accent else Color.Transparent,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable(onClick = onToggleCropEdges)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("crop_edges_toggle_button")
                ) {
                    Text(
                        text = if (isEditingCropEdges) "Done" else "Crop edges",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (isEditingCropEdges) Accent else TextPrimary
                    )
                }
            }
        }

        // Height slider: 30% to 100% of frame height
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            DesignSystemSlider(
                label = "Height",
                value = window.heightPct,
                onValueChange = { h -> onUpdate(fit.copy(window = window.copy(heightPct = h))) },
                valueRange = 30f..100f,
                valueText = "${window.heightPct.toInt()}%"
            )
            Text(
                text = "How tall the video is inside the frame",
                fontSize = 11.sp,
                color = TextSecondary,
                modifier = Modifier.testTag("layout_height_explanation")
            )
        }

        // Position slider: 0..1 (top to bottom with Center snap at 0.5f)
        val posText = when {
            window.positionY in 0.46f..0.54f -> "Center"
            window.positionY < 0.46f -> "Top"
            else -> "Bottom"
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            DesignSystemSlider(
                label = "Position",
                value = window.positionY,
                onValueChange = { p ->
                    val snapped = if (p in 0.47f..0.53f) 0.5f else p
                    onUpdate(fit.copy(window = window.copy(positionY = snapped)))
                },
                valueRange = 0.0f..1.0f,
                valueText = posText
            )
            Text(
                text = "Move the video up or down",
                fontSize = 11.sp,
                color = TextSecondary,
                modifier = Modifier.testTag("layout_position_explanation")
            )
        }

        // Corners slider: 0..32 dp
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            DesignSystemSlider(
                label = "Corners",
                value = window.cornerRadiusDp,
                onValueChange = { c -> onUpdate(fit.copy(window = window.copy(cornerRadiusDp = c))) },
                valueRange = 0f..32f,
                valueText = "${window.cornerRadiusDp.toInt()} dp"
            )
            Text(
                text = "Round the video's corners",
                fontSize = 11.sp,
                color = TextSecondary,
                modifier = Modifier.testTag("layout_corners_explanation")
            )
        }

        Spacer(Modifier.height(2.dp))

        // Background Section Header
        Text(
            text = "Background",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextSecondary
        )

        // Background Tiles: Blur, Color, Gradient, Image
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Blur Tile
            BackgroundTile(
                label = "Blur",
                isSelected = fit.background is Background.Blur,
                onClick = { onUpdate(fit.copy(background = Background.Blur(0.6f))) },
                content = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.radialGradient(listOf(Color(0xFF8B5CF6), Color(0xFF1E1B4B))))
                    )
                },
                modifier = Modifier.weight(1f)
            )

            // Color Tile
            BackgroundTile(
                label = "Color",
                isSelected = fit.background is Background.Color,
                onClick = {
                    if (fit.background is Background.Color) {
                        onOpenColorPicker("solid")
                    } else {
                        onUpdate(fit.copy(background = Background.Color(0xFF16181D)))
                    }
                },
                content = {
                    val col = (fit.background as? Background.Color)?.argb ?: 0xFF16181D
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(col))
                    )
                },
                modifier = Modifier.weight(1f)
            )

            // Gradient Tile
            BackgroundTile(
                label = "Gradient",
                isSelected = fit.background is Background.Gradient,
                onClick = {
                    val g = (fit.background as? Background.Gradient) ?: Background.Gradient(0xFF5BE49B, 0xFF0D0E11, 45f)
                    onUpdate(fit.copy(background = g))
                },
                content = {
                    val g = (fit.background as? Background.Gradient) ?: Background.Gradient(0xFF5BE49B, 0xFF0D0E11, 45f)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(listOf(Color(g.colorA), Color(g.colorB)))
                            )
                    )
                },
                modifier = Modifier.weight(1f)
            )

            // Image Tile
            BackgroundTile(
                label = "Image",
                isSelected = fit.background is Background.Image,
                isDashedAdd = fit.background !is Background.Image,
                onClick = {
                    if (fit.background is Background.Image) {
                        // Keep current
                    } else {
                        onPickImage()
                    }
                },
                content = {
                    if (fit.background is Background.Image) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Raised),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("IMG", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Accent)
                        }
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Pick image", tint = TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                },
                modifier = Modifier.weight(1f)
            )
        }

        // Sub-controls based on chosen background
        when (val bg = fit.background) {
            is Background.Blur -> {
                DesignSystemSlider(
                    label = "Blur Strength",
                    value = bg.strength,
                    onValueChange = { s -> onUpdate(fit.copy(background = bg.copy(strength = s))) },
                    valueRange = 0.0f..1.0f,
                    valueText = "${(bg.strength * 100).toInt()}%"
                )
            }
            is Background.Color -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Color Value", fontSize = 13.sp, color = TextSecondary)
                    Button(
                        onClick = { onOpenColorPicker("solid") },
                        colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text("Change Color", fontSize = 12.sp)
                    }
                }
            }
            is Background.Gradient -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onOpenColorPicker("gradStart") },
                        colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).height(30.dp)
                    ) {
                        Text("Color 1", fontSize = 12.sp)
                    }
                    Button(
                        onClick = { onOpenColorPicker("gradEnd") },
                        colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).height(30.dp)
                    ) {
                        Text("Color 2", fontSize = 12.sp)
                    }
                }
                DesignSystemSlider(
                    label = "Angle",
                    value = bg.angleDeg,
                    onValueChange = { a -> onUpdate(fit.copy(background = bg.copy(angleDeg = a))) },
                    valueRange = 0f..360f,
                    valueText = "${bg.angleDeg.toInt()}°"
                )
            }
            is Background.Image -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = onPickImage,
                            colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("Replace", fontSize = 12.sp)
                        }
                        Button(
                            onClick = { onUpdate(fit.copy(background = Background.Blur(0.6f))) },
                            colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = ErrorRed),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text("Remove", fontSize = 12.sp)
                        }
                    }
                }

                DesignSystemSlider(
                    label = "Image Blur",
                    value = bg.blur,
                    onValueChange = { b -> onUpdate(fit.copy(background = bg.copy(blur = b))) },
                    valueRange = 0.0f..1.0f,
                    valueText = "${(bg.blur * 100).toInt()}%"
                )

                imageDownscaleNotice?.let { notice ->
                    Text(text = notice, fontSize = 11.sp, color = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun BackgroundTile(
    label: String,
    isSelected: Boolean,
    isDashedAdd: Boolean = false,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val shape = RoundedCornerShape(12.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(shape)
                .background(Raised)
                .then(
                    if (isSelected) {
                        Modifier.border(1.5.dp, Accent, shape)
                    } else if (isDashedAdd) {
                        Modifier.border(1.dp, TextSecondary.copy(alpha = 0.4f), shape)
                    } else {
                        Modifier
                    }
                )
                .clickable(onClick = onClick)
        ) {
            content()
        }

        Spacer(Modifier.height(3.dp))

        Text(
            text = label,
            fontSize = 12.sp,
            color = if (isSelected) Accent else TextSecondary,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun FillLayoutControlsPanel(
    fill: Layout.Fill,
    onUpdate: (Layout.Fill) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Fill Mode",
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        Text(
            text = "Video fills 100% of the frame without background. Drag on preview to re-center.",
            fontSize = 13.sp,
            color = TextSecondary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onUpdate(fill.copy(panX = 0.0f)) },
                colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Left", fontSize = 13.sp)
            }
            Button(
                onClick = { onUpdate(fill.copy(panX = 0.5f, panY = 0.5f, scale = 1.0f)) },
                colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Center", fontSize = 13.sp)
            }
            Button(
                onClick = { onUpdate(fill.copy(panX = 1.0f)) },
                colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Right", fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun SplitLayoutControlsPanel(
    split: Layout.Split,
    onUpdate: (Layout.Split) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Split Layout",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = "${(split.ratio * 100).toInt()}% / ${(100 - split.ratio * 100).toInt()}%",
                fontSize = 13.sp,
                color = Accent,
                fontWeight = FontWeight.Bold
            )
        }

        DesignSystemSlider(
            label = "Ratio",
            value = split.ratio,
            onValueChange = { r -> onUpdate(split.copy(ratio = r)) },
            valueRange = 0.3f..0.7f,
            valueText = "${(split.ratio * 100).toInt()}%"
        )
    }
}
