package com.example.ui.components

import android.graphics.Paint
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.repository.ThumbnailRepository
import com.example.domain.layout.ShotFramingMath
import com.example.domain.model.NormRect
import com.example.domain.model.ShotCrop
import com.example.domain.model.ShotSplitConfig
import com.example.domain.model.SplitHalfFraming
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Ground
import com.example.ui.theme.Raised
import com.example.ui.theme.TextPrimary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Renders a normalized [srcRect] sub-region of [exoPlayer] stretched strictly to fill the parent box.
 * Exact parity with `uSrcRect` sampling inside `LayoutGlEffect`.
 */
@Composable
internal fun CroppedPlayerSurface(
    exoPlayer: ExoPlayer,
    srcRect: NormRect,
    colorLayerPaint: Paint?,
    onTextureViewBound: ((TextureView?) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .background(Color.Black)
    ) {
        val dstW = constraints.maxWidth.coerceAtLeast(1).toFloat()
        val dstH = constraints.maxHeight.coerceAtLeast(1).toFloat()
        val normW = srcRect.width.coerceAtLeast(0.02f)
        val normH = srcRect.height.coerceAtLeast(0.02f)
        val fullW = dstW / normW
        val fullH = dstH / normH
        val offsetX = -srcRect.left * fullW
        val offsetY = -srcRect.top * fullH
        val fullWDp = with(density) { fullW.toDp() }
        val fullHDp = with(density) { fullH.toDp() }

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .wrapContentSize(unbounded = true, align = Alignment.TopStart)
                .requiredSize(fullWDp, fullHDp)
        ) {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).also { tv ->
                        tv.setLayerType(View.LAYER_TYPE_HARDWARE, colorLayerPaint)
                        exoPlayer.setVideoTextureView(tv)
                        onTextureViewBound?.invoke(tv)
                    }
                },
                update = { tv ->
                    tv.setLayerType(View.LAYER_TYPE_HARDWARE, colorLayerPaint)
                    onTextureViewBound?.invoke(tv)
                },
                onRelease = { tv ->
                    tv.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    exoPlayer.clearVideoTextureView(tv)
                    onTextureViewBound?.invoke(null)
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Interactive manual 9:16 crop window editor showing the full source video behind a dimmed scrim.
 * Dragging or pinching the 9:16 window immediately pauses playback via [onTouchCropWindow].
 */
@Composable
internal fun ShotCropEditorOverlay(
    exoPlayer: ExoPlayer,
    sourceWidth: Int,
    sourceHeight: Int,
    crop: ShotCrop,
    colorLayerPaint: Paint?,
    onTextureViewBound: ((TextureView?) -> Unit)?,
    onTouchCropWindow: () -> Unit,
    onUpdateCrop: (ShotCrop) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val latestCrop by rememberUpdatedState(crop)
    val latestSrcW by rememberUpdatedState(sourceWidth.coerceAtLeast(1))
    val latestSrcH by rememberUpdatedState(sourceHeight.coerceAtLeast(1))
    val latestOnTouch by rememberUpdatedState(onTouchCropWindow)
    val latestOnUpdate by rememberUpdatedState(onUpdateCrop)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .background(Color.Black)
            .testTag("shot_crop_editor_overlay")
    ) {
        val frameW = constraints.maxWidth.coerceAtLeast(1).toFloat()
        val frameH = constraints.maxHeight.coerceAtLeast(1).toFloat()
        val safeSrcW = sourceWidth.coerceAtLeast(1).toFloat()
        val safeSrcH = sourceHeight.coerceAtLeast(1).toFloat()
        val fitScale = minOf(frameW / safeSrcW, frameH / safeSrcH)
        val dispW = (safeSrcW * fitScale).coerceAtLeast(1f)
        val dispH = (safeSrcH * fitScale).coerceAtLeast(1f)
        val dispLeft = (frameW - dispW) * 0.5f
        val dispTop = (frameH - dispH) * 0.5f
        val dispWDp = with(density) { dispW.toDp() }
        val dispHDp = with(density) { dispH.toDp() }

        // Full source video rendered inside fitted bounds
        Box(
            modifier = Modifier
                .offset { IntOffset(dispLeft.roundToInt(), dispTop.roundToInt()) }
                .requiredSize(dispWDp, dispHDp)
        ) {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).also { tv ->
                        tv.setLayerType(View.LAYER_TYPE_HARDWARE, colorLayerPaint)
                        exoPlayer.setVideoTextureView(tv)
                        onTextureViewBound?.invoke(tv)
                    }
                },
                update = { tv ->
                    tv.setLayerType(View.LAYER_TYPE_HARDWARE, colorLayerPaint)
                    onTextureViewBound?.invoke(tv)
                },
                onRelease = { tv ->
                    tv.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    exoPlayer.clearVideoTextureView(tv)
                    onTextureViewBound?.invoke(null)
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        val winRect = remember(crop, sourceWidth, sourceHeight) {
            ShotFramingMath.computeCropWindowRect(
                crop = crop,
                srcW = sourceWidth.coerceAtLeast(1),
                srcH = sourceHeight.coerceAtLeast(1),
                targetAspect = ShotFramingMath.CROP_WINDOW_ASPECT
            )
        }

        // Scrim + crisp 9:16 crop window border + corner ticks + rule-of-thirds
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("shot_crop_window_canvas")
        ) {
            val wl = dispLeft + winRect.left * dispW
            val wt = dispTop + winRect.top * dispH
            val ww = winRect.width * dispW
            val wh = winRect.height * dispH
            val wr = wl + ww
            val wb = wt + wh
            val scrim = Color.Black.copy(alpha = 0.62f)

            // Dim areas outside the 9:16 window
            if (wt > 0f) drawRect(scrim, Offset.Zero, Size(size.width, wt))
            if (wb < size.height) drawRect(scrim, Offset(0f, wb), Size(size.width, size.height - wb))
            if (wl > 0f) drawRect(scrim, Offset(0f, wt), Size(wl, wh))
            if (wr < size.width) drawRect(scrim, Offset(wr, wt), Size(size.width - wr, wh))

            // Subtle rule of thirds inside the crop window
            val gridCol = Color.White.copy(alpha = 0.25f)
            val thin = 1.dp.toPx()
            drawLine(gridCol, Offset(wl + ww / 3f, wt), Offset(wl + ww / 3f, wb), thin)
            drawLine(gridCol, Offset(wl + ww * 2f / 3f, wt), Offset(wl + ww * 2f / 3f, wb), thin)
            drawLine(gridCol, Offset(wl, wt + wh / 3f), Offset(wr, wt + wh / 3f), thin)
            drawLine(gridCol, Offset(wl, wt + wh * 2f / 3f), Offset(wr, wt + wh * 2f / 3f), thin)

            // Main border
            val borderStroke = 2.dp.toPx()
            drawRect(
                color = Accent,
                topLeft = Offset(wl, wt),
                size = Size(ww, wh),
                style = Stroke(width = borderStroke)
            )

            // Corner ticks
            val tickLen = minOf(ww, wh) * 0.16f
            val tickStroke = 3.5.dp.toPx()
            drawLine(Accent, Offset(wl, wt), Offset(wl + tickLen, wt), tickStroke)
            drawLine(Accent, Offset(wl, wt), Offset(wl, wt + tickLen), tickStroke)
            drawLine(Accent, Offset(wr - tickLen, wt), Offset(wr, wt), tickStroke)
            drawLine(Accent, Offset(wr, wt), Offset(wr, wt + tickLen), tickStroke)
            drawLine(Accent, Offset(wl, wb - tickLen), Offset(wl, wb), tickStroke)
            drawLine(Accent, Offset(wl, wb), Offset(wl + tickLen, wb), tickStroke)
            drawLine(Accent, Offset(wr - tickLen, wb), Offset(wr, wb), tickStroke)
            drawLine(Accent, Offset(wr, wb - tickLen), Offset(wr, wb), tickStroke)
        }

        // Direct drag + pinch gesture surface (pauses playback immediately on touch)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(dispW, dispH, sourceWidth, sourceHeight) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        latestOnTouch()
                        var curCrop = latestCrop
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break

                            val zoomChange = if (pressed.size >= 2) event.calculateZoom() else 1f
                            val panChange = event.calculatePan()
                            val changedZoom = pressed.size >= 2 && zoomChange.isFinite() && abs(zoomChange - 1f) > 0.002f
                            val changedPan = panChange.getDistance() > 0.25f

                            if (changedZoom || changedPan) {
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                                val nextZoom = if (changedZoom) {
                                    (curCrop.zoom * zoomChange).coerceIn(
                                        ShotFramingMath.MIN_ZOOM,
                                        ShotFramingMath.MAX_ZOOM
                                    )
                                } else {
                                    curCrop.zoom.coerceIn(ShotFramingMath.MIN_ZOOM, ShotFramingMath.MAX_ZOOM)
                                }
                                val dxNorm = panChange.x / dispW
                                val dyNorm = panChange.y / dispH
                                val (clampedX, clampedY) = ShotFramingMath.clampCropCenter(
                                    centerX = curCrop.centerX + dxNorm,
                                    centerY = curCrop.centerY + dyNorm,
                                    zoom = nextZoom,
                                    srcW = latestSrcW,
                                    srcH = latestSrcH,
                                    targetAspect = ShotFramingMath.CROP_WINDOW_ASPECT
                                )
                                curCrop = ShotCrop(centerX = clampedX, centerY = clampedY, zoom = nextZoom)
                                latestOnUpdate(curCrop)
                            }
                        }
                    }
                }
                .testTag("shot_crop_gesture_layer")
        )
    }
}

/**
 * Compact wide source-video frame picker displayed beneath the live output preview in Crop and
 * Split modes. Draws the full source frame with a dimmed scrim and a crisp draggable/pinchable
 * green box locked to [targetAspect] (9:16 for Crop, active half's ratio for Split).
 * Uses [ThumbnailRepository] so the top live output TextureView never loses its video surface.
 */
@Composable
internal fun ShotSourceFramePicker(
    sourceUri: String,
    thumbnailRepository: ThumbnailRepository?,
    frameTimeMs: Long,
    sourceWidth: Int,
    sourceHeight: Int,
    crop: ShotCrop,
    targetAspect: Float,
    onTouchPicker: () -> Unit,
    onUpdateCrop: (ShotCrop) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val latestCrop by rememberUpdatedState(crop)
    val latestSrcW by rememberUpdatedState(sourceWidth.coerceAtLeast(1))
    val latestSrcH by rememberUpdatedState(sourceHeight.coerceAtLeast(1))
    val latestAspect by rememberUpdatedState(targetAspect.coerceAtLeast(0.1f))
    val latestOnTouch by rememberUpdatedState(onTouchPicker)
    val latestOnUpdate by rememberUpdatedState(onUpdateCrop)

    // Quantize frame timestamp slightly so playback doesn't thrash frame extraction
    val quantizedTimeMs = (frameTimeMs.coerceAtLeast(0L) / 220L) * 220L
    var sourceBitmap by remember(sourceUri) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(sourceUri, quantizedTimeMs, thumbnailRepository) {
        if (sourceUri.isBlank() || thumbnailRepository == null) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            try {
                thumbnailRepository.getFrameAt(sourceUri, quantizedTimeMs, 640, 360)?.asImageBitmap()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }
        if (loaded != null) {
            sourceBitmap = loaded
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black)
            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
            .testTag("shot_source_picker_overlay")
    ) {
        val frameW = constraints.maxWidth.coerceAtLeast(1).toFloat()
        val frameH = constraints.maxHeight.coerceAtLeast(1).toFloat()
        val safeSrcW = sourceWidth.coerceAtLeast(1).toFloat()
        val safeSrcH = sourceHeight.coerceAtLeast(1).toFloat()
        val fitScale = minOf(frameW / safeSrcW, frameH / safeSrcH)
        val dispW = (safeSrcW * fitScale).coerceAtLeast(1f)
        val dispH = (safeSrcH * fitScale).coerceAtLeast(1f)
        val dispLeft = (frameW - dispW) * 0.5f
        val dispTop = (frameH - dispH) * 0.5f
        val dispWDp = with(density) { dispW.toDp() }
        val dispHDp = with(density) { dispH.toDp() }

        // Fitted source video frame (or subtle dark matte before first frame decodes)
        Box(
            modifier = Modifier
                .offset { IntOffset(dispLeft.roundToInt(), dispTop.roundToInt()) }
                .requiredSize(dispWDp, dispHDp)
                .background(Raised.copy(alpha = 0.35f))
        ) {
            val bmp = sourceBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = "Source video frame for framing",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        val winRect = remember(crop, sourceWidth, sourceHeight, targetAspect) {
            ShotFramingMath.computeCropWindowRect(
                crop = crop,
                srcW = sourceWidth.coerceAtLeast(1),
                srcH = sourceHeight.coerceAtLeast(1),
                targetAspect = targetAspect
            )
        }

        // Dimmed outside scrim + crisp green active framing box
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("shot_source_picker_box")
        ) {
            val wl = dispLeft + winRect.left * dispW
            val wt = dispTop + winRect.top * dispH
            val ww = winRect.width * dispW
            val wh = winRect.height * dispH
            val wr = wl + ww
            val wb = wt + wh
            val scrim = Color.Black.copy(alpha = 0.58f)

            if (wt > 0f) drawRect(scrim, Offset.Zero, Size(size.width, wt))
            if (wb < size.height) drawRect(scrim, Offset(0f, wb), Size(size.width, size.height - wb))
            if (wl > 0f) drawRect(scrim, Offset(0f, wt), Size(wl, wh))
            if (wr < size.width) drawRect(scrim, Offset(wr, wt), Size(size.width - wr, wh))

            // Main green framing box
            val borderStroke = 2.dp.toPx()
            drawRect(
                color = Accent,
                topLeft = Offset(wl, wt),
                size = Size(ww, wh),
                style = Stroke(width = borderStroke)
            )
        }

        // Drag or pinch anywhere on the source frame to position/resize the green box
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(dispLeft, dispTop, dispW, dispH, sourceWidth, sourceHeight, targetAspect) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        latestOnTouch()
                        var curCrop = latestCrop
                        val downWin = ShotFramingMath.computeCropWindowRect(
                            crop = curCrop,
                            srcW = latestSrcW,
                            srcH = latestSrcH,
                            targetAspect = latestAspect
                        )
                        val downLeft = dispLeft + downWin.left * dispW
                        val downTop = dispTop + downWin.top * dispH
                        val downRight = downLeft + downWin.width * dispW
                        val downBottom = downTop + downWin.height * dispH
                        val touchedInsideBox = down.position.x in downLeft..downRight &&
                            down.position.y in downTop..downBottom

                        // Tapping outside the box gently centers it on the tapped spot
                        if (!touchedInsideBox && down.position.x in dispLeft..(dispLeft + dispW) &&
                            down.position.y in dispTop..(dispTop + dispH)
                        ) {
                            val targetCx = ((down.position.x - dispLeft) / dispW).coerceIn(0f, 1f)
                            val targetCy = ((down.position.y - dispTop) / dispH).coerceIn(0f, 1f)
                            val (clampedX, clampedY) = ShotFramingMath.clampCropCenter(
                                centerX = targetCx,
                                centerY = targetCy,
                                zoom = curCrop.zoom,
                                srcW = latestSrcW,
                                srcH = latestSrcH,
                                targetAspect = latestAspect
                            )
                            curCrop = curCrop.copy(centerX = clampedX, centerY = clampedY)
                            latestOnUpdate(curCrop)
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break

                            val zoomChange = if (pressed.size >= 2) event.calculateZoom() else 1f
                            val panChange = event.calculatePan()
                            val changedZoom = pressed.size >= 2 && zoomChange.isFinite() && abs(zoomChange - 1f) > 0.002f
                            val changedPan = panChange.getDistance() > 0.25f

                            if (changedZoom || changedPan) {
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                                val nextZoom = if (changedZoom) {
                                    (curCrop.zoom * zoomChange).coerceIn(
                                        ShotFramingMath.MIN_ZOOM,
                                        ShotFramingMath.MAX_ZOOM
                                    )
                                } else {
                                    curCrop.zoom.coerceIn(ShotFramingMath.MIN_ZOOM, ShotFramingMath.MAX_ZOOM)
                                }
                                val dxNorm = panChange.x / dispW
                                val dyNorm = panChange.y / dispH
                                val (clampedX, clampedY) = ShotFramingMath.clampCropCenter(
                                    centerX = curCrop.centerX + dxNorm,
                                    centerY = curCrop.centerY + dyNorm,
                                    zoom = nextZoom,
                                    srcW = latestSrcW,
                                    srcH = latestSrcH,
                                    targetAspect = latestAspect
                                )
                                curCrop = ShotCrop(centerX = clampedX, centerY = clampedY, zoom = nextZoom)
                                latestOnUpdate(curCrop)
                            }
                        }
                    }
                }
                .testTag("shot_source_picker_gesture")
        )
    }
}

/**
 * Renders an enabled per-shot Split layout using the main player (audio enabled) and muted
 * secondary player (audio strictly 0f), respecting [ShotSplitConfig.swapped].
 * When [interactive] is true, each half handles independent 1-finger drag and 2-finger pinch.
 */
@Composable
internal fun ShotSplitPreviewContent(
    mainExoPlayer: ExoPlayer,
    secondaryExoPlayer: ExoPlayer?,
    split: ShotSplitConfig,
    sourceWidth: Int,
    sourceHeight: Int,
    colorLayerPaint: Paint?,
    onTextureViewBound: ((TextureView?) -> Unit)?,
    interactive: Boolean,
    highlightDivider: Boolean = false,
    onTogglePlayPause: () -> Unit,
    onUpdateHalf: ((isHalfA: Boolean, framing: SplitHalfFraming) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .background(Color.Black)
            .testTag("shot_split_preview_container")
    ) {
        val dstW = constraints.maxWidth.coerceAtLeast(1)
        val dstH = constraints.maxHeight.coerceAtLeast(1)
        val (slot1Dst, slot2Dst, dividerDst) = remember(split.mode, dstW, dstH, split.dividerPx) {
            ShotFramingMath.computeSplitDstRects(
                mode = split.mode,
                dstW = dstW,
                dstH = dstH,
                dividerPx = split.dividerPx
            )
        }
        val slot1W = (slot1Dst.width * dstW).coerceAtLeast(1f)
        val slot1H = (slot1Dst.height * dstH).coerceAtLeast(1f)
        val slot2W = (slot2Dst.width * dstW).coerceAtLeast(1f)
        val slot2H = (slot2Dst.height * dstH).coerceAtLeast(1f)
        val slot1Aspect = slot1W / slot1H
        val slot2Aspect = slot2W / slot2H

        val slot1IsHalfA = !split.swapped
        val slot1Framing = if (slot1IsHalfA) split.halfA else split.halfB
        val slot2Framing = if (slot1IsHalfA) split.halfB else split.halfA
        val slot1Player = if (slot1IsHalfA) mainExoPlayer else (secondaryExoPlayer ?: mainExoPlayer)
        val slot2Player = if (slot1IsHalfA) (secondaryExoPlayer ?: mainExoPlayer) else mainExoPlayer
        // Avoid attaching the exact same ExoPlayer instance to two TextureViews simultaneously
        val renderSlot2 = slot2Player !== slot1Player

        val slot1SrcRect = ShotFramingMath.computeSplitHalfSourceRect(
            framing = slot1Framing,
            srcW = sourceWidth.coerceAtLeast(1),
            srcH = sourceHeight.coerceAtLeast(1),
            halfDstAspect = slot1Aspect
        )
        val slot2SrcRect = ShotFramingMath.computeSplitHalfSourceRect(
            framing = slot2Framing,
            srcW = sourceWidth.coerceAtLeast(1),
            srcH = sourceHeight.coerceAtLeast(1),
            halfDstAspect = slot2Aspect
        )

        // Slot 1 (Top or Left)
        SplitHalfPane(
            label = if (slot1IsHalfA) "Half 1" else "Half 2",
            player = slot1Player,
            renderVideo = true,
            srcRect = slot1SrcRect,
            framing = slot1Framing,
            sourceWidth = sourceWidth.coerceAtLeast(1),
            sourceHeight = sourceHeight.coerceAtLeast(1),
            halfAspect = slot1Aspect,
            paneW = slot1W,
            paneH = slot1H,
            colorLayerPaint = colorLayerPaint,
            onTextureViewBound = if (slot1Player === mainExoPlayer) onTextureViewBound else null,
            interactive = interactive,
            showLabel = interactive,
            onTogglePlayPause = onTogglePlayPause,
            onUpdateFraming = { updated -> onUpdateHalf?.invoke(slot1IsHalfA, updated) },
            testTag = "split_half_slot_1",
            modifier = Modifier
                .offset { IntOffset((slot1Dst.left * dstW).roundToInt(), (slot1Dst.top * dstH).roundToInt()) }
                .requiredSize(with(density) { slot1W.toDp() }, with(density) { slot1H.toDp() })
        )

        // Slot 2 (Bottom or Right)
        SplitHalfPane(
            label = if (slot1IsHalfA) "Half 2" else "Half 1",
            player = slot2Player,
            renderVideo = renderSlot2,
            srcRect = slot2SrcRect,
            framing = slot2Framing,
            sourceWidth = sourceWidth.coerceAtLeast(1),
            sourceHeight = sourceHeight.coerceAtLeast(1),
            halfAspect = slot2Aspect,
            paneW = slot2W,
            paneH = slot2H,
            colorLayerPaint = colorLayerPaint,
            onTextureViewBound = if (renderSlot2 && slot2Player === mainExoPlayer) onTextureViewBound else null,
            interactive = interactive,
            showLabel = interactive,
            onTogglePlayPause = onTogglePlayPause,
            onUpdateFraming = { updated -> onUpdateHalf?.invoke(!slot1IsHalfA, updated) },
            testTag = "split_half_slot_2",
            modifier = Modifier
                .offset { IntOffset((slot2Dst.left * dstW).roundToInt(), (slot2Dst.top * dstH).roundToInt()) }
                .requiredSize(with(density) { slot2W.toDp() }, with(density) { slot2H.toDp() })
        )

        // Divider bar: crisp green while editing Split, subtle neutral dark in normal preview/export
        if (dividerDst != null) {
            val divW = (dividerDst.width * dstW).coerceAtLeast(if (highlightDivider) 3f else 1f)
            val divH = (dividerDst.height * dstH).coerceAtLeast(if (highlightDivider) 3f else 1f)
            Box(
                modifier = Modifier
                    .offset { IntOffset((dividerDst.left * dstW).roundToInt(), (dividerDst.top * dstH).roundToInt()) }
                    .requiredSize(with(density) { divW.toDp() }, with(density) { divH.toDp() })
                    .background(if (highlightDivider) Accent else Color(0xFF23262E))
            )
        }
    }
}

@Composable
private fun SplitHalfPane(
    label: String,
    player: ExoPlayer,
    renderVideo: Boolean,
    srcRect: NormRect,
    framing: SplitHalfFraming,
    sourceWidth: Int,
    sourceHeight: Int,
    halfAspect: Float,
    paneW: Float,
    paneH: Float,
    colorLayerPaint: Paint?,
    onTextureViewBound: ((TextureView?) -> Unit)?,
    interactive: Boolean,
    showLabel: Boolean,
    onTogglePlayPause: () -> Unit,
    onUpdateFraming: (SplitHalfFraming) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val latestFraming by rememberUpdatedState(framing)
    val latestOnUpdate by rememberUpdatedState(onUpdateFraming)
    val latestOnTogglePlay by rememberUpdatedState(onTogglePlayPause)

    Box(
        modifier = modifier
            .clipToBounds()
            .background(Color.Black)
            .testTag(testTag)
    ) {
        if (renderVideo) {
            CroppedPlayerSurface(
                exoPlayer = player,
                srcRect = srcRect,
                colorLayerPaint = colorLayerPaint,
                onTextureViewBound = onTextureViewBound,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (showLabel) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Ground.copy(alpha = 0.78f))
                    .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = label,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
            }
        }

        if (interactive) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(sourceWidth, sourceHeight, halfAspect, paneW, paneH) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var cur = latestFraming
                            var moved = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) {
                                    if (!moved) latestOnTogglePlay()
                                    break
                                }
                                val zoomChange = if (pressed.size >= 2) event.calculateZoom() else 1f
                                val panChange = event.calculatePan()
                                val didZoom = pressed.size >= 2 && zoomChange.isFinite() && abs(zoomChange - 1f) > 0.002f
                                val didPan = panChange.getDistance() > 2.5f
                                if (didZoom || didPan) {
                                    moved = true
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    val nextZoom = if (didZoom) {
                                        (cur.zoom * zoomChange).coerceIn(
                                            ShotFramingMath.MIN_ZOOM,
                                            ShotFramingMath.MAX_ZOOM
                                        )
                                    } else {
                                        cur.zoom.coerceIn(ShotFramingMath.MIN_ZOOM, ShotFramingMath.MAX_ZOOM)
                                    }
                                    val (winW, winH) = ShotFramingMath.cropWindowNormalizedSize(
                                        zoom = nextZoom,
                                        srcW = sourceWidth,
                                        srcH = sourceHeight,
                                        targetAspect = halfAspect
                                    )
                                    // Natural direct drag: moving finger right pans image right (source window moves left)
                                    val dxNorm = (-panChange.x / paneW) * winW
                                    val dyNorm = (-panChange.y / paneH) * winH
                                    val (cx, cy) = ShotFramingMath.clampCropCenter(
                                        centerX = cur.centerX + dxNorm,
                                        centerY = cur.centerY + dyNorm,
                                        zoom = nextZoom,
                                        srcW = sourceWidth,
                                        srcH = sourceHeight,
                                        targetAspect = halfAspect
                                    )
                                    cur = SplitHalfFraming(centerX = cx, centerY = cy, zoom = nextZoom)
                                    latestOnUpdate(cur)
                                }
                            }
                        }
                    }
                    .testTag("${testTag}_gesture")
            )
        }
    }
}
