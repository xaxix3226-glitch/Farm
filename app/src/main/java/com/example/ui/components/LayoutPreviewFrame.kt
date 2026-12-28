package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import android.view.TextureView
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.ColorUtils
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.defaultMinSize
import com.example.data.repository.ThumbnailRepository
import com.example.domain.caption.CaptionSafeZones
import com.example.domain.layout.ShotFramingMath
import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.ColorAdjustments
import com.example.domain.model.HookFlash
import com.example.domain.model.Layout
import com.example.domain.model.PauseCutEdit
import com.example.domain.model.ShotCrop
import com.example.domain.model.ShotFramingPlan
import com.example.domain.model.SplitHalfFraming
import com.example.domain.model.VideoWindow
import com.example.domain.model.toCanvasLayout
import com.example.export.CaptionBitmapOverlay
import com.example.export.ColorEffectFactory
import com.example.export.FlashVideoEffect
import com.example.ui.theme.Accent
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.DividerColor
import com.example.ui.theme.TextPrimary
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.BackgroundStorageHelper
import com.example.util.computeCanvasPanBounds
import com.example.util.computeCanvasPlacement
import com.example.util.normalizeQuarterRotation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Fixed-aspect output canvas preview using a real [TextureView] bound to [exoPlayer].
 * Renders Background (None / Blur / Image / Color / Gradient), rotated/flipped/corner-rounded
 * foreground video layer clipped strictly inside the output frame, optional safe zone lines,
 * faint center snap guide lines, and optional interactive 1-finger pan + 2-finger pinch gestures.
 */

@Composable
fun LayoutPreviewFrame(
    exoPlayer: ExoPlayer,
    sourceUri: String,
    layout: Layout,
    sourceWidth: Int,
    sourceHeight: Int,
    aspect: AspectRatio,
    isPlaying: Boolean,
    currentPositionMs: Long,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
    thumbnailRepository: ThumbnailRepository? = null,
    interactive: Boolean = false,
    onUpdateWindow: ((VideoWindow) -> Unit)? = null,
    onGestureActiveChanged: ((Boolean) -> Unit)? = null,
    showRuleOfThirdsGrid: Boolean = false,
    showSafeZones: Boolean = false,
    safeZoneWarning: Boolean = false,
    videoAlpha: Float = 1f,
    showPlayIconWhenPaused: Boolean = true,
    sampleAutoContrastLuminance: Boolean = false,
    captionPosX: Float = 0.5f,
    captionPosY: Float = CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y,
    onSampledLuminance: ((Float) -> Unit)? = null,
    colorAdjustments: ColorAdjustments = ColorAdjustments(),
    colorCompareOff: Boolean = false,
    onHoldToCompareChanged: ((Boolean) -> Unit)? = null,
    flashes: List<HookFlash> = emptyList(),
    previewEditedTimeMs: Long = 0L,
    flashPreviewOverride: Pair<Long, Float>? = null,
    shotPlan: ShotFramingPlan? = null,
    clipStartMs: Long = 0L,
    clipEndMs: Long = 0L,
    pauseCuts: List<PauseCutEdit> = emptyList(),
    secondaryExoPlayer: ExoPlayer? = null,
    isCropEditorMode: Boolean = false,
    isSplitEditorMode: Boolean = false,
    selectedShotId: String? = null,
    onTouchCropWindow: () -> Unit = {},
    onUpdateShotCrop: ((shotId: String, crop: ShotCrop, relMs: Long) -> Unit)? = null,
    onUpdateSplitHalf: ((shotId: String, isHalfA: Boolean, framing: SplitHalfFraming) -> Unit)? = null,
    overlayContent: @Composable BoxScope.() -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    val canvasLayout = remember(layout, sourceWidth, sourceHeight, aspect) {
        layout.toCanvasLayout(
            srcW = sourceWidth,
            srcH = sourceHeight,
            dstW = aspect.width,
            dstH = aspect.height
        )
    }
    val activeBg = canvasLayout.background
    val activeWindow = canvasLayout.window

    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    var imageBackgroundBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var blurBackgroundBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var guideCenterX by remember { mutableStateOf(false) }
    var guideCenterY by remember { mutableStateOf(false) }
    var guideEdgeLeft by remember { mutableStateOf(false) }
    var guideEdgeRight by remember { mutableStateOf(false) }
    var guideEdgeTop by remember { mutableStateOf(false) }
    var guideEdgeBottom by remember { mutableStateOf(false) }
    var activeTouchPoints by remember { mutableStateOf<List<Offset>>(emptyList()) }

    // Load & blur Background.Image on background dispatcher
    LaunchedEffect(activeBg) {
        if (activeBg is Background.Image && activeBg.uriString.isNotBlank()) {
            imageBackgroundBitmap = withContext(Dispatchers.IO) {
                try {
                    val uri = Uri.parse(activeBg.uriString)
                    val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                    if (decoded != null) {
                        val blurred = BackgroundStorageHelper.blurBitmap(decoded, activeBg.blur)
                        val img = blurred.asImageBitmap()
                        if (blurred !== decoded) decoded.recycle()
                        img
                    } else {
                        null
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    AppErrorReporter.report(
                        source = "LayoutPreviewFrame.bgImage",
                        throwable = e,
                        userMessage = "Could not load background image: ${e.localizedMessage}",
                        severity = AppErrorSeverity.WARNING,
                        showBanner = true
                    )
                    null
                }
            }
        } else {
            imageBackgroundBitmap = null
        }
    }

    // Throttled background luminance sampling for Auto Contrast preview parity
    LaunchedEffect(sampleAutoContrastLuminance, sourceUri, currentPositionMs / 350L, activeBg, captionPosX, captionPosY) {
        if (!sampleAutoContrastLuminance || onSampledLuminance == null) return@LaunchedEffect
        val sampled = when {
            activeBg is Background.Color && (captionPosY > 0.78f || captionPosY < 0.22f) -> {
                ColorUtils.calculateLuminance(activeBg.argb.toInt()).toFloat()
            }
            else -> {
                val tv = textureViewRef
                if (tv != null && tv.isAvailable) {
                    val raw = try {
                        tv.getBitmap(96, 96)
                    } catch (t: Throwable) {
                        AppErrorReporter.report("LayoutPreviewFrame.captureLuminance", t, AppErrorSeverity.WARNING, showBanner = true)
                        null
                    }
                    if (raw != null) {
                        val lum = CaptionBitmapOverlay.sampleBitmapRegionLuminance(raw, captionPosX, captionPosY)
                        raw.recycle()
                        lum
                    } else null
                } else null
            }
        }
        if (sampled != null) {
            onSampledLuminance(sampled)
        }
    }

    // Live frame sampling for Background.Blur: uses real TextureView bitmap while active,
    // falling back cleanly to ThumbnailRepository initial frame before first frame renders.
    LaunchedEffect(activeBg, sourceUri, isPlaying) {
        if (activeBg !is Background.Blur) {
            blurBackgroundBitmap = null
            return@LaunchedEffect
        }
        val blurStrength = activeBg.strength

        if (blurBackgroundBitmap == null && thumbnailRepository != null && sourceUri.isNotBlank()) {
            val thumb = withContext(Dispatchers.IO) {
                try {
                    thumbnailRepository.getFrameAt(sourceUri, currentPositionMs.coerceAtLeast(0L), 240, 240)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    AppErrorReporter.report("LayoutPreviewFrame.thumbSeed", e, AppErrorSeverity.WARNING, showBanner = true)
                    null
                }
            }
            if (thumb != null) {
                val blurred = withContext(Dispatchers.Default) {
                    BackgroundStorageHelper.blurBitmap(thumb, blurStrength)
                }
                blurBackgroundBitmap = blurred.asImageBitmap()
            }
        }

        suspend fun captureAndBlurTexture(tv: TextureView?) {
            if (tv == null || !tv.isAvailable) return
            val raw: Bitmap? = try {
                tv.getBitmap(192, 192)
            } catch (e: Exception) {
                AppErrorReporter.report("LayoutPreviewFrame.textureCapture", e, AppErrorSeverity.WARNING, showBanner = true)
                null
            }
            if (raw != null) {
                val blurredImg = withContext(Dispatchers.Default) {
                    val outBmp = BackgroundStorageHelper.blurBitmap(raw, blurStrength)
                    val img = outBmp.asImageBitmap()
                    if (outBmp !== raw) raw.recycle()
                    img
                }
                blurBackgroundBitmap = blurredImg
            }
        }

        if (isPlaying) {
            while (isActive) {
                captureAndBlurTexture(textureViewRef)
                delay(55L)
            }
        } else {
            delay(40L)
            captureAndBlurTexture(textureViewRef)
        }
    }

    LaunchedEffect(activeBg, currentPositionMs / 120L, isPlaying) {
        if (!isPlaying && activeBg is Background.Blur) {
            val tv = textureViewRef
            if (tv != null && tv.isAvailable) {
                val raw = try {
                    tv.getBitmap(192, 192)
                } catch (e: Exception) {
                    AppErrorReporter.report("LayoutPreviewFrame.textureCapture", e, AppErrorSeverity.WARNING, showBanner = true)
                    null
                }
                if (raw != null) {
                    blurBackgroundBitmap = withContext(Dispatchers.Default) {
                        val outBmp = BackgroundStorageHelper.blurBitmap(raw, activeBg.strength)
                        val img = outBmp.asImageBitmap()
                        if (outBmp !== raw) raw.recycle()
                        img
                    }
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .background(Color.Black)
    ) {
        val frameW = constraints.maxWidth.coerceAtLeast(1)
        val frameH = constraints.maxHeight.coerceAtLeast(1)
        val frameWDp = with(density) { frameW.toDp() }
        val frameHDp = with(density) { frameH.toDp() }

        val colorLayerPaint = remember(colorAdjustments, colorCompareOff) {
            if (colorCompareOff || colorAdjustments.isDefault) {
                null
            } else {
                val m = ColorEffectFactory.buildRgbMatrix(colorAdjustments)
                val matrix = ColorMatrix(
                    floatArrayOf(
                        m[0], m[4], m[8],  0f, m[12] * 255f,
                        m[1], m[5], m[9],  0f, m[13] * 255f,
                        m[2], m[6], m[10], 0f, m[14] * 255f,
                        0f,   0f,   0f,    1f, 0f
                    )
                )
                Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
            }
        }

        val clipDurMs = (clipEndMs - clipStartMs).coerceAtLeast(100L)
        val sourceRelMs = (currentPositionMs - clipStartMs).coerceIn(0L, clipDurMs)
        val resolvedShots = remember(shotPlan, clipDurMs) {
            ShotFramingMath.resolvePlanForClip(shotPlan, clipDurMs)
        }
        val activeShot = if (isCropEditorMode || isSplitEditorMode) {
            selectedShotId?.let { id -> resolvedShots.find { it.id == id } }
                ?: ShotFramingMath.activeShotAt(shotPlan, sourceRelMs, clipDurMs)
        } else {
            ShotFramingMath.activeShotAt(shotPlan, sourceRelMs, clipDurMs)
        }
        val activeSplit = activeShot.split
        val useShotSplitRendering = activeSplit?.isEnabled == true && !isCropEditorMode
        val useShotCropRendering = !useShotSplitRendering && (isCropEditorMode || ShotFramingMath.isShotFramingActive(shotPlan))

        if (useShotSplitRendering && activeSplit != null) {
            ShotSplitPreviewContent(
                mainExoPlayer = exoPlayer,
                secondaryExoPlayer = secondaryExoPlayer,
                split = activeSplit,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                colorLayerPaint = colorLayerPaint,
                onTextureViewBound = { textureViewRef = it },
                interactive = isSplitEditorMode,
                highlightDivider = isSplitEditorMode,
                onTogglePlayPause = onTogglePlayPause,
                onUpdateHalf = { isHalfA, framing ->
                    onUpdateSplitHalf?.invoke(activeShot.id, isHalfA, framing)
                },
                modifier = Modifier.fillMaxSize()
            )
            PreviewFlashOverlay(
                flashes = flashes,
                previewEditedTimeMs = previewEditedTimeMs,
                flashPreviewOverride = flashPreviewOverride
            )
            if (showSafeZones) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    CaptionSafeZones.drawSafeZones(
                        drawScope = this,
                        isWarning = safeZoneWarning,
                        aspectWidth = aspect.width,
                        aspectHeight = aspect.height
                    )
                }
            }
            if (!isPlaying && showPlayIconWhenPaused && !isSplitEditorMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play preview",
                        tint = Accent,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            overlayContent()
            return@BoxWithConstraints
        }

        if (useShotCropRendering) {
            val crop = ShotFramingMath.resolveInterpolatedCrop(activeShot, sourceRelMs)
            val srcRect = ShotFramingMath.computeCropWindowRect(
                crop = crop,
                srcW = sourceWidth.coerceAtLeast(1),
                srcH = sourceHeight.coerceAtLeast(1),
                targetAspect = ShotFramingMath.CROP_WINDOW_ASPECT
            )
            CroppedPlayerSurface(
                exoPlayer = exoPlayer,
                srcRect = srcRect,
                colorLayerPaint = colorLayerPaint,
                onTextureViewBound = { textureViewRef = it },
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var moved = false
                            var total = Offset.Zero
                            while (true) {
                                val ev = awaitPointerEvent()
                                total += ev.calculatePan()
                                if (total.getDistance() > 24f) moved = true
                                if (ev.changes.none { it.pressed }) {
                                    if (!moved) onTogglePlayPause()
                                    break
                                }
                            }
                        }
                    }
            )
            PreviewFlashOverlay(
                flashes = flashes,
                previewEditedTimeMs = previewEditedTimeMs,
                flashPreviewOverride = flashPreviewOverride
            )
            if (showSafeZones) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    CaptionSafeZones.drawSafeZones(
                        drawScope = this,
                        isWarning = safeZoneWarning,
                        aspectWidth = aspect.width,
                        aspectHeight = aspect.height
                    )
                }
            }
            if (!isPlaying && showPlayIconWhenPaused) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play preview",
                        tint = Accent,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            overlayContent()
            return@BoxWithConstraints
        }

        val placement = remember(activeWindow, sourceWidth, sourceHeight, frameW, frameH) {
            computeCanvasPlacement(
                window = activeWindow,
                srcW = sourceWidth,
                srcH = sourceHeight,
                dstW = frameW,
                dstH = frameH
            )
        }

        // 1. BACKGROUND LAYER (only visible where foreground video does not cover frame)
        when (activeBg) {
            is Background.None -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                )
            }
            is Background.Color -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(activeBg.argb))
                )
            }
            is Background.Gradient -> {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val rad = Math.toRadians(activeBg.angleDeg.toDouble())
                    val dx = cos(rad).toFloat() * size.width * 0.5f
                    val dy = sin(rad).toFloat() * size.height * 0.5f
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(Color(activeBg.colorA), Color(activeBg.colorB)),
                            start = Offset(cx - dx, cy - dy),
                            end = Offset(cx + dx, cy + dy)
                        )
                    )
                }
            }
            is Background.Image -> {
                val img = imageBackgroundBitmap
                if (img != null) {
                    Image(
                        bitmap = img,
                        contentDescription = "Background image",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black))
                }
            }
            is Background.Blur -> {
                val blurImg = blurBackgroundBitmap
                if (blurImg != null) {
                    val coverScale = placement.coverScale
                    val coverW = placement.fitWidth * coverScale
                    val coverH = placement.fitHeight * coverScale
                    val coverWDp = with(density) { coverW.toDp() }
                    val coverHDp = with(density) { coverH.toDp() }
                    val isQuarter = placement.rotationDeg == 90 || placement.rotationDeg == 270
                    val unrotCoverWDp = if (isQuarter) coverHDp else coverWDp
                    val unrotCoverHDp = if (isQuarter) coverWDp else coverHDp

                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .requiredSize(coverWDp, coverHDp)
                                .graphicsLayer {
                                    scaleX = if (placement.flipHorizontal) -1f else 1f
                                    alpha = videoAlpha
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = blurImg,
                                contentDescription = "Blurred video background",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier
                                    .requiredSize(unrotCoverWDp, unrotCoverHDp)
                                    .graphicsLayer {
                                        rotationZ = placement.rotationDeg.toFloat()
                                    }
                            )
                        }
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black))
                }
            }
        }

        // 2. FOREGROUND VIDEO LAYER
        val vidWDp = with(density) { placement.dstWidth.toDp() }
        val vidHDp = with(density) { placement.dstHeight.toDp() }
        val isQuarterTurn = placement.rotationDeg == 90 || placement.rotationDeg == 270
        val unrotWDp = if (isQuarterTurn) vidHDp else vidWDp
        val unrotHDp = if (isQuarterTurn) vidWDp else vidHDp
        val cornerScaleRatio = minOf(frameWDp.value, frameHDp.value) / 360f
        val visualCornerDp = (placement.cornerRadiusDp * cornerScaleRatio).dp

        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = placement.dstLeft.roundToInt(),
                        y = placement.dstTop.roundToInt()
                    )
                }
                .wrapContentSize(unbounded = true, align = Alignment.TopStart)
                .requiredSize(vidWDp, vidHDp)
                .clip(RoundedCornerShape(visualCornerDp))
                .graphicsLayer {
                    scaleX = if (placement.flipHorizontal) -1f else 1f
                    alpha = videoAlpha
                }
                .testTag("layout_preview_foreground_box"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .requiredSize(unrotWDp, unrotHDp)
                    .graphicsLayer {
                        rotationZ = placement.rotationDeg.toFloat()
                    }
            ) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).also { tv ->
                            textureViewRef = tv
                            tv.setLayerType(View.LAYER_TYPE_HARDWARE, colorLayerPaint)
                            exoPlayer.setVideoTextureView(tv)
                        }
                    },
                    update = { tv ->
                        textureViewRef = tv
                        tv.setLayerType(View.LAYER_TYPE_HARDWARE, colorLayerPaint)
                    },
                    onRelease = { tv ->
                        tv.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                        exoPlayer.clearVideoTextureView(tv)
                        if (textureViewRef === tv) {
                            textureViewRef = null
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // 2b. FULL-FRAME FLASH OVERLAY (covers entire output canvas including background bars, below hook text & captions)
        PreviewFlashOverlay(
            flashes = flashes,
            previewEditedTimeMs = previewEditedTimeMs,
            flashPreviewOverride = flashPreviewOverride
        )

        // 3. SAFE ZONES OVERLAY
        if (showSafeZones) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                CaptionSafeZones.drawSafeZones(
                    drawScope = this,
                    isWarning = safeZoneWarning,
                    aspectWidth = aspect.width,
                    aspectHeight = aspect.height
                )
            }
        }

        // 3b. RULE OF THIRDS 3x3 GRID (when in Layout gesture HUD)
        if (showRuleOfThirdsGrid || activeTouchPoints.isNotEmpty()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val gridColor = Accent.copy(alpha = 0.28f)
                val stroke = 1.dp.toPx()
                drawLine(gridColor, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), stroke)
                drawLine(gridColor, Offset(size.width * 2f / 3f, 0f), Offset(size.width * 2f / 3f, size.height), stroke)
                drawLine(gridColor, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), stroke)
                drawLine(gridColor, Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f), stroke)
            }
        }

        // 4. INTERACTIVE PAN, PINCH & TAP GESTURE OVERLAY
        val latestWindow by rememberUpdatedState(activeWindow)
        val latestOnUpdateWindow by rememberUpdatedState(onUpdateWindow)
        val latestOnTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
        val latestOnGestureActive by rememberUpdatedState(onGestureActiveChanged)
        val latestOnHoldToCompare by rememberUpdatedState(onHoldToCompareChanged)
        val latestSrcW by rememberUpdatedState(sourceWidth)
        val latestSrcH by rememberUpdatedState(sourceHeight)

        if (interactive && onUpdateWindow != null) {
            val viewConfig = LocalContext.current.let { android.view.ViewConfiguration.get(it) }
            val touchSlopPx = viewConfig.scaledTouchSlop.toFloat()
            val longPressTimeoutMs = android.view.ViewConfiguration.getLongPressTimeout().toLong()
            val snapThresholdPx = with(density) { 8.dp.toPx() }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(frameW, frameH) {
                        awaitEachGesture {
                            val firstDown = awaitFirstDown(requireUnconsumed = false)
                            var isDragOrPinch = false
                            var holdTriggered = false
                            var totalMove = Offset.Zero
                            val initPlace = computeCanvasPlacement(
                                window = latestWindow,
                                srcW = latestSrcW,
                                srcH = latestSrcH,
                                dstW = frameW,
                                dstH = frameH
                            )
                            var rawScale = initPlace.clampedScale
                            var rawCx = initPlace.dstLeft + initPlace.dstWidth * 0.5f
                            var rawCy = initPlace.dstTop + initPlace.dstHeight * 0.5f
                            var snapKeyX = 0 // 0=none, 1=center, 2=left, 3=right
                            var snapKeyY = 0 // 0=none, 1=center, 2=top, 3=bottom
                            var lastPressedCount = 1
                            val downUptimeMs = firstDown.uptimeMillis

                            fun clearGuides() {
                                guideCenterX = false
                                guideCenterY = false
                                guideEdgeLeft = false
                                guideEdgeRight = false
                                guideEdgeTop = false
                                guideEdgeBottom = false
                            }

                            try {
                                while (true) {
                                    val canWaitForHold =
                                        !isDragOrPinch &&
                                            !holdTriggered &&
                                            latestOnHoldToCompare != null &&
                                            lastPressedCount == 1
                                    val event = if (canWaitForHold) {
                                        val elapsed = (android.os.SystemClock.uptimeMillis() - downUptimeMs).coerceAtLeast(0L)
                                        val remaining = (longPressTimeoutMs - elapsed).coerceAtLeast(1L)
                                        val timedEvent = withTimeoutOrNull(remaining) {
                                            awaitPointerEvent()
                                        }
                                        if (timedEvent == null) {
                                            holdTriggered = true
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            latestOnHoldToCompare?.invoke(true)
                                            continue
                                        }
                                        timedEvent
                                    } else {
                                        awaitPointerEvent()
                                    }

                                    val pressedChanges = event.changes.filter { it.pressed }
                                    if (pressedChanges.isEmpty()) {
                                        activeTouchPoints = emptyList()
                                        if (!isDragOrPinch && !holdTriggered && !firstDown.isConsumed) {
                                            latestOnTogglePlayPause()
                                        }
                                        clearGuides()
                                        break
                                    }

                                    val pressedCount = pressedChanges.size
                                    lastPressedCount = pressedCount
                                    val zoomChange = if (pressedCount >= 2) event.calculateZoom() else 1f
                                    val panChange = event.calculatePan()

                                    if (!isDragOrPinch) {
                                        totalMove += panChange
                                        val centroidDist = totalMove.getDistance()
                                        if (centroidDist > touchSlopPx || (pressedCount >= 2 && abs(zoomChange - 1f) > 0.015f)) {
                                            if (holdTriggered) {
                                                holdTriggered = false
                                                latestOnHoldToCompare?.invoke(false)
                                            }
                                            val startPlace = computeCanvasPlacement(
                                                window = latestWindow,
                                                srcW = latestSrcW,
                                                srcH = latestSrcH,
                                                dstW = frameW,
                                                dstH = frameH
                                            )
                                            rawScale = startPlace.clampedScale
                                            rawCx = startPlace.dstLeft + startPlace.dstWidth * 0.5f
                                            rawCy = startPlace.dstTop + startPlace.dstHeight * 0.5f
                                            isDragOrPinch = true
                                            latestOnGestureActive?.invoke(true)
                                        }
                                    }

                                    if (isDragOrPinch) {
                                        activeTouchPoints = pressedChanges.map { it.position }
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }

                                        val curWin = latestWindow
                                        val fitPlace = computeCanvasPlacement(
                                            window = curWin.copy(scale = 1.0f),
                                            srcW = latestSrcW,
                                            srcH = latestSrcH,
                                            dstW = frameW,
                                            dstH = frameH
                                        )
                                        val prevScale = rawScale
                                        val nextScale = if (pressedCount >= 2 && zoomChange.isFinite() && zoomChange > 0f) {
                                            (prevScale * zoomChange).coerceAtLeast(1.0f)
                                        } else {
                                            prevScale.coerceAtLeast(1.0f)
                                        }
                                        val zoomRatio = if (prevScale > 0.0001f) nextScale / prevScale else 1f

                                        if (pressedCount >= 2) {
                                            val prevCentroid = event.calculateCentroid(useCurrent = false)
                                            val anchor = if (prevCentroid != Offset.Unspecified) {
                                                prevCentroid
                                            } else {
                                                Offset(frameW * 0.5f, frameH * 0.5f)
                                            }
                                            rawCx = (anchor.x + panChange.x) - (anchor.x - rawCx) * zoomRatio
                                            rawCy = (anchor.y + panChange.y) - (anchor.y - rawCy) * zoomRatio
                                        } else {
                                            rawCx += panChange.x
                                            rawCy += panChange.y
                                        }

                                        val vidW = fitPlace.fitWidth * nextScale
                                        val vidH = fitPlace.fitHeight * nextScale
                                        val bounds = computeCanvasPanBounds(
                                            vidW = vidW,
                                            vidH = vidH,
                                            dstW = frameW.toFloat(),
                                            dstH = frameH.toFloat()
                                        )
                                        rawScale = nextScale
                                        rawCx = rawCx.coerceIn(bounds.minCx, bounds.maxCx)
                                        rawCy = rawCy.coerceIn(bounds.minCy, bounds.maxCy)

                                        // Gentle non-trapping snap: center + frame edges (never overwrites rawCx/rawCy)
                                        val frameWF = frameW.toFloat()
                                        val frameHF = frameH.toFloat()
                                        val centerXTarget = frameWF * 0.5f
                                        val leftEdgeTarget = vidW * 0.5f
                                        val rightEdgeTarget = frameWF - vidW * 0.5f
                                        val centerYTarget = frameHF * 0.5f
                                        val topEdgeTarget = vidH * 0.5f
                                        val bottomEdgeTarget = frameHF - vidH * 0.5f

                                        var outCx = rawCx
                                        var nextSnapX = 0
                                        var bestDistX = snapThresholdPx
                                        if (pressedCount == 1) {
                                            val dCenter = abs(rawCx - centerXTarget)
                                            val dLeft = abs(rawCx - leftEdgeTarget)
                                            val dRight = abs(rawCx - rightEdgeTarget)
                                            if (dCenter <= bestDistX) {
                                                bestDistX = dCenter
                                                outCx = centerXTarget
                                                nextSnapX = 1
                                            }
                                            if (dLeft < bestDistX) {
                                                bestDistX = dLeft
                                                outCx = leftEdgeTarget
                                                nextSnapX = 2
                                            }
                                            if (dRight < bestDistX) {
                                                outCx = rightEdgeTarget
                                                nextSnapX = 3
                                            }
                                        }
                                        if (nextSnapX != 0 && nextSnapX != snapKeyX) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        snapKeyX = nextSnapX
                                        guideCenterX = nextSnapX == 1
                                        guideEdgeLeft = nextSnapX == 2
                                        guideEdgeRight = nextSnapX == 3

                                        var outCy = rawCy
                                        var nextSnapY = 0
                                        var bestDistY = snapThresholdPx
                                        if (pressedCount == 1) {
                                            val dCenter = abs(rawCy - centerYTarget)
                                            val dTop = abs(rawCy - topEdgeTarget)
                                            val dBottom = abs(rawCy - bottomEdgeTarget)
                                            if (dCenter <= bestDistY) {
                                                bestDistY = dCenter
                                                outCy = centerYTarget
                                                nextSnapY = 1
                                            }
                                            if (dTop < bestDistY) {
                                                bestDistY = dTop
                                                outCy = topEdgeTarget
                                                nextSnapY = 2
                                            }
                                            if (dBottom < bestDistY) {
                                                outCy = bottomEdgeTarget
                                                nextSnapY = 3
                                            }
                                        }
                                        if (nextSnapY != 0 && nextSnapY != snapKeyY) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        snapKeyY = nextSnapY
                                        guideCenterY = nextSnapY == 1
                                        guideEdgeTop = nextSnapY == 2
                                        guideEdgeBottom = nextSnapY == 3

                                        latestOnUpdateWindow?.invoke(
                                            curWin.copy(
                                                scale = nextScale,
                                                panX = (outCx.coerceIn(bounds.minCx, bounds.maxCx)) / frameWF,
                                                panY = (outCy.coerceIn(bounds.minCy, bounds.maxCy)) / frameHF
                                            )
                                        )
                                    }
                                }
                            } finally {
                                clearGuides()
                                if (isDragOrPinch) {
                                    latestOnGestureActive?.invoke(false)
                                }
                                if (holdTriggered) {
                                    holdTriggered = false
                                    latestOnHoldToCompare?.invoke(false)
                                }
                            }
                        }
                    }
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var moved = false
                            var total = Offset.Zero
                            while (true) {
                                val ev = awaitPointerEvent()
                                total += ev.calculatePan()
                                if (total.getDistance() > 24f) moved = true
                                if (ev.changes.none { it.pressed }) {
                                    if (!moved) {
                                        latestOnTogglePlayPause()
                                    }
                                    break
                                }
                            }
                        }
                    }
            )
        }

        // Circular touch markers while fingers are actively touching
        if (activeTouchPoints.isNotEmpty() && interactive) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = 22.dp.toPx()
                val stroke = 2.dp.toPx()
                for (pt in activeTouchPoints) {
                    drawCircle(
                        color = Accent.copy(alpha = 0.16f),
                        radius = radius,
                        center = pt
                    )
                    drawCircle(
                        color = Accent.copy(alpha = 0.85f),
                        radius = radius,
                        center = pt,
                        style = Stroke(width = stroke)
                    )
                    drawCircle(
                        color = TextPrimary.copy(alpha = 0.9f),
                        radius = 4.dp.toPx(),
                        center = pt
                    )
                }
            }
        }

        // Center and frame-edge snap guide lines while dragging
        if (guideCenterX || guideCenterY || guideEdgeLeft || guideEdgeRight || guideEdgeTop || guideEdgeBottom) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val centerGuideColor = Color.White.copy(alpha = 0.65f)
                val edgeGuideColor = Accent.copy(alpha = 0.90f)
                val centerStroke = 1.dp.toPx()
                val edgeStroke = 2.dp.toPx()
                if (guideCenterX) {
                    drawLine(
                        color = centerGuideColor,
                        start = Offset(size.width * 0.5f, 0f),
                        end = Offset(size.width * 0.5f, size.height),
                        strokeWidth = centerStroke
                    )
                }
                if (guideCenterY) {
                    drawLine(
                        color = centerGuideColor,
                        start = Offset(0f, size.height * 0.5f),
                        end = Offset(size.width, size.height * 0.5f),
                        strokeWidth = centerStroke
                    )
                }
                if (guideEdgeLeft) {
                    drawLine(
                        color = edgeGuideColor,
                        start = Offset(edgeStroke * 0.5f, 0f),
                        end = Offset(edgeStroke * 0.5f, size.height),
                        strokeWidth = edgeStroke
                    )
                }
                if (guideEdgeRight) {
                    drawLine(
                        color = edgeGuideColor,
                        start = Offset(size.width - edgeStroke * 0.5f, 0f),
                        end = Offset(size.width - edgeStroke * 0.5f, size.height),
                        strokeWidth = edgeStroke
                    )
                }
                if (guideEdgeTop) {
                    drawLine(
                        color = edgeGuideColor,
                        start = Offset(0f, edgeStroke * 0.5f),
                        end = Offset(size.width, edgeStroke * 0.5f),
                        strokeWidth = edgeStroke
                    )
                }
                if (guideEdgeBottom) {
                    drawLine(
                        color = edgeGuideColor,
                        start = Offset(0f, size.height - edgeStroke * 0.5f),
                        end = Offset(size.width, size.height - edgeStroke * 0.5f),
                        strokeWidth = edgeStroke
                    )
                }
            }
        }

        // 5. SUBTLE PAUSED PLAY INDICATOR
        if (!isPlaying && showPlayIconWhenPaused) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Play preview",
                    tint = Accent,
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        // 6. EXTRA OVERLAY CONTENT (Captions Canvas, Badges, etc.)
        overlayContent()
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PreviewFlashOverlay(
    flashes: List<HookFlash>,
    previewEditedTimeMs: Long,
    flashPreviewOverride: Pair<Long, Float>?
) {
    val (colorArgb, alpha) = if (flashPreviewOverride != null) {
        flashPreviewOverride
    } else if (flashes.isEmpty()) {
        0L to 0f
    } else {
        FlashVideoEffect.flashOverlayAt(previewEditedTimeMs, flashes)
    }
    val safeAlpha = if (alpha.isFinite()) alpha.coerceIn(0f, 1f) else 0f
    if (safeAlpha > 0f) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(colorArgb).copy(alpha = safeAlpha))
                .testTag("layout_preview_flash_overlay")
        )
    }
}
