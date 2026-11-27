package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.TextureView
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.defaultMinSize
import com.example.data.repository.ThumbnailRepository
import com.example.domain.caption.CaptionSafeZones
import com.example.domain.layout.SpeakerTracker
import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.DetectedFaceBox
import com.example.domain.model.Layout
import com.example.domain.model.SpeakerCropKeyframe
import com.example.domain.model.VideoWindow
import com.example.domain.model.toCanvasLayout
import com.example.export.CaptionBitmapOverlay
import com.example.ui.theme.Accent
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.DividerColor
import com.example.ui.theme.TextPrimary
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.BackgroundStorageHelper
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
    clipRelativeTimeMs: Long = currentPositionMs,
    speakerKeyframes: List<SpeakerCropKeyframe> = emptyList(),
    detectedFaces: List<DetectedFaceBox> = emptyList(),
    selectedSpeakerId: Int? = null,
    selectedSpeakerAnchor: Pair<Float, Float>? = null,
    onSelectSpeakerFace: ((DetectedFaceBox) -> Unit)? = null,
    overlayContent: @Composable BoxScope.() -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    val canvasLayout = remember(layout) { layout.toCanvasLayout() }
    val activeBg = canvasLayout.background
    val baseWindow = canvasLayout.window
    val activeWindow = remember(canvasLayout.followSpeaker, speakerKeyframes, clipRelativeTimeMs, baseWindow) {
        if (canvasLayout.followSpeaker && speakerKeyframes.isNotEmpty()) {
            val (px, py) = SpeakerTracker.interpolatePanAtTime(
                keyframes = speakerKeyframes,
                timeMs = clipRelativeTimeMs,
                defaultPanX = baseWindow.panX,
                defaultPanY = baseWindow.panY
            )
            baseWindow.copy(panX = px, panY = py)
        } else {
            baseWindow
        }
    }

    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    var imageBackgroundBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var blurBackgroundBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var guideCenterX by remember { mutableStateOf(false) }
    var guideCenterY by remember { mutableStateOf(false) }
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
                        showBanner = false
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
                    } catch (_: Throwable) {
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
                    AppErrorReporter.report("LayoutPreviewFrame.thumbSeed", e, AppErrorSeverity.WARNING, showBanner = false)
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
                AppErrorReporter.report("LayoutPreviewFrame.textureCapture", e, AppErrorSeverity.WARNING, showBanner = false)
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
                } catch (_: Exception) {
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
                .size(vidWDp, vidHDp)
                .clip(RoundedCornerShape(visualCornerDp))
                .graphicsLayer {
                    scaleX = if (placement.flipHorizontal) -1f else 1f
                    alpha = videoAlpha
                },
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
                            exoPlayer.setVideoTextureView(tv)
                        }
                    },
                    update = { tv ->
                        textureViewRef = tv
                    },
                    onRelease = { tv ->
                        exoPlayer.clearVideoTextureView(tv)
                        if (textureViewRef === tv) {
                            textureViewRef = null
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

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
        val latestSrcW by rememberUpdatedState(sourceWidth)
        val latestSrcH by rememberUpdatedState(sourceHeight)

        if (interactive && onUpdateWindow != null) {
            val touchSlopPx = LocalContext.current.let {
                android.view.ViewConfiguration.get(it).scaledTouchSlop.toFloat()
            }
            val snapThresholdPx = with(density) { 8.dp.toPx() }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(frameW, frameH) {
                        awaitEachGesture {
                            val firstDown = awaitFirstDown(requireUnconsumed = false)
                            var isDragOrPinch = false
                            var totalMove = Offset.Zero
                            var rawPanX = latestWindow.panX
                            var rawPanY = latestWindow.panY
                            var snappedX = false
                            var snappedY = false

                            while (true) {
                                val event = awaitPointerEvent()
                                val pressedChanges = event.changes.filter { it.pressed }
                                if (pressedChanges.isEmpty()) {
                                    activeTouchPoints = emptyList()
                                    if (!isDragOrPinch && !firstDown.isConsumed) {
                                        latestOnTogglePlayPause()
                                    }
                                    guideCenterX = false
                                    guideCenterY = false
                                    break
                                }

                                activeTouchPoints = pressedChanges.map { it.position }
                                val pressedCount = pressedChanges.size
                                val zoomChange = if (pressedCount >= 2) event.calculateZoom() else 1f
                                val panChange = event.calculatePan()

                                if (!isDragOrPinch) {
                                    totalMove += panChange
                                    val centroidDist = totalMove.getDistance()
                                    if (centroidDist > touchSlopPx || (pressedCount >= 2 && abs(zoomChange - 1f) > 0.015f)) {
                                        isDragOrPinch = true
                                        latestOnGestureActive?.invoke(true)
                                    }
                                }

                                if (isDragOrPinch) {
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }

                                    val curWin = latestWindow
                                    val curPlace = computeCanvasPlacement(
                                        window = curWin,
                                        srcW = latestSrcW,
                                        srcH = latestSrcH,
                                        dstW = frameW,
                                        dstH = frameH
                                    )

                                    val nextScale = if (pressedCount >= 2) {
                                        (curPlace.clampedScale * zoomChange).coerceIn(1.0f, curPlace.coverScale)
                                    } else {
                                        curPlace.clampedScale
                                    }

                                    rawPanX = (rawPanX + panChange.x / frameW.toFloat()).coerceIn(0f, 1f)
                                    rawPanY = (rawPanY + panChange.y / frameH.toFloat()).coerceIn(0f, 1f)

                                    val candidatePlace = computeCanvasPlacement(
                                        window = curWin.copy(
                                            scale = nextScale,
                                            panX = rawPanX,
                                            panY = rawPanY
                                        ),
                                        srcW = latestSrcW,
                                        srcH = latestSrcH,
                                        dstW = frameW,
                                        dstH = frameH
                                    )
                                    rawPanX = candidatePlace.clampedCenterNormX
                                    rawPanY = candidatePlace.clampedCenterNormY

                                    val canSnapX = candidatePlace.dstWidth <= frameW - 1f
                                    val canSnapY = candidatePlace.dstHeight <= frameH - 1f
                                    val threshX = snapThresholdPx / frameW.toFloat()
                                    val threshY = snapThresholdPx / frameH.toFloat()

                                    val outX = if (pressedCount == 1 && canSnapX && abs(rawPanX - 0.5f) <= threshX) {
                                        if (!snappedX) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        snappedX = true
                                        guideCenterX = true
                                        0.5f
                                    } else {
                                        snappedX = false
                                        guideCenterX = false
                                        rawPanX
                                    }

                                    val outY = if (pressedCount == 1 && canSnapY && abs(rawPanY - 0.5f) <= threshY) {
                                        if (!snappedY) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        snappedY = true
                                        guideCenterY = true
                                        0.5f
                                    } else {
                                        snappedY = false
                                        guideCenterY = false
                                        rawPanY
                                    }

                                    latestOnUpdateWindow?.invoke(
                                        curWin.copy(
                                            scale = nextScale,
                                            panX = outX,
                                            panY = outY
                                        )
                                    )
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

        // Faint center snap guide lines while dragging near center
        if (guideCenterX || guideCenterY) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val guideColor = Color.White.copy(alpha = 0.55f)
                val stroke = 1.dp.toPx()
                if (guideCenterX) {
                    drawLine(
                        color = guideColor,
                        start = Offset(size.width * 0.5f, 0f),
                        end = Offset(size.width * 0.5f, size.height),
                        strokeWidth = stroke
                    )
                }
                if (guideCenterY) {
                    drawLine(
                        color = guideColor,
                        start = Offset(0f, size.height * 0.5f),
                        end = Offset(size.width, size.height * 0.5f),
                        strokeWidth = stroke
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

        // 5b. DETECTED FACE BOUNDING BOX OVERLAYS WHEN FOLLOW SPEAKER IS ON
        if (canvasLayout.followSpeaker && detectedFaces.isNotEmpty() && !showRuleOfThirdsGrid) {
            val chosenFace = remember(detectedFaces, selectedSpeakerId, selectedSpeakerAnchor) {
                SpeakerTracker.chooseTargetFace(
                    faces = detectedFaces,
                    preferredTrackingId = selectedSpeakerId,
                    anchorX = selectedSpeakerAnchor?.first,
                    anchorY = selectedSpeakerAnchor?.second
                )
            }
            val rot = normalizeQuarterRotation(placement.rotationDeg)
            fun mapSourcePoint(sx: Float, sy: Float): Pair<Float, Float> {
                val (rx, ry) = when (rot) {
                    90 -> (1f - sy) to sx
                    180 -> (1f - sx) to (1f - sy)
                    270 -> sy to (1f - sx)
                    else -> sx to sy
                }
                val dx = (if (placement.flipHorizontal) 1f - rx else rx).coerceIn(0f, 1f)
                val dy = ry.coerceIn(0f, 1f)
                return (placement.dstLeft + dx * placement.dstWidth) to (placement.dstTop + dy * placement.dstHeight)
            }

            val indexedFaces = detectedFaces.mapIndexed { idx, f -> idx to f }
                .filter { (_, face) ->
                    val (x1, y1) = mapSourcePoint(face.left, face.top)
                    val (x2, y2) = mapSourcePoint(face.right, face.bottom)
                    val rawLeft = minOf(x1, x2)
                    val rawTop = minOf(y1, y2)
                    val rawRight = maxOf(x1, x2)
                    val rawBottom = maxOf(y1, y2)
                    rawRight > 0f && rawLeft < frameW.toFloat() && rawBottom > 0f && rawTop < frameH.toFloat()
                }
                // Render selected face first so unselected face targets sit on top if boxes touch
                .sortedBy { (_, face) -> if (face == chosenFace) 0 else 1 }

            indexedFaces.forEach { (index, face) ->
                val (x1, y1) = mapSourcePoint(face.left, face.top)
                val (x2, y2) = mapSourcePoint(face.right, face.bottom)
                val boxLeft = minOf(x1, x2).coerceIn(0f, frameW.toFloat())
                val boxTop = minOf(y1, y2).coerceIn(0f, frameH.toFloat())
                val boxRight = maxOf(x1, x2).coerceIn(boxLeft, frameW.toFloat())
                val boxBottom = maxOf(y1, y2).coerceIn(boxTop, frameH.toFloat())
                val boxWidthPx = (boxRight - boxLeft).coerceAtLeast(16f)
                val boxHeightPx = (boxBottom - boxTop).coerceAtLeast(16f)
                val isSelected = chosenFace == face

                val boxWidthDp = with(density) { boxWidthPx.toDp() }.coerceAtLeast(48.dp)
                val boxHeightDp = with(density) { boxHeightPx.toDp() }.coerceAtLeast(48.dp)
                val borderColor = if (isSelected) Accent else Color.White.copy(alpha = 0.78f)
                val fillColor = if (isSelected) Accent.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f)

                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(boxLeft.roundToInt(), boxTop.roundToInt())
                        }
                        .size(boxWidthDp, boxHeightDp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(fillColor)
                        .then(
                            if (onSelectSpeakerFace != null) {
                                Modifier.clickable { onSelectSpeakerFace(face) }
                            } else Modifier
                        )
                        .semantics {
                            contentDescription =
                                if (isSelected) "Following speaker ${index + 1}" else "Tap to follow speaker ${index + 1}"
                        }
                        .testTag("layout_face_box_$index")
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRoundRect(
                            color = borderColor,
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                            style = Stroke(width = if (isSelected) 2.5.dp.toPx() else 1.5.dp.toPx())
                        )
                    }
                }
            }
        }

        // 6. EXTRA OVERLAY CONTENT (Captions Canvas, Badges, etc.)
        overlayContent()
    }
}
