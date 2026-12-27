package com.example.util

import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.FitBackground
import com.example.domain.model.Layout
import com.example.domain.model.NormRect
import com.example.domain.model.VideoWindow

enum class LayerType {
    FOREGROUND,
    BACKGROUND_NONE,
    BACKGROUND_BLUR,
    BACKGROUND_SOLID,
    BACKGROUND_GRADIENT,
    BACKGROUND_IMAGE,
    SPLIT_A,
    SPLIT_B,
    DIVIDER
}

data class LayerRects(
    val type: LayerType,
    // Source crop in source pixels (0..srcW, 0..srcH)
    val srcLeft: Float,
    val srcTop: Float,
    val srcRight: Float,
    val srcBottom: Float,
    // Destination placement in destination pixels (0..dstW, 0..dstH)
    val dstLeft: Float,
    val dstTop: Float,
    val dstRight: Float,
    val dstBottom: Float,
    val cornerRadiusDp: Float = 0f,
    val cornerRadiusPx: Float = 0f,
    val blurStrength: Float = 0f,
    val solidColor: Long? = null,
    val gradientStartColor: Long? = null,
    val gradientEndColor: Long? = null,
    val gradientAngleDeg: Float = 0f,
    val imageUri: String? = null,
    val rotationDeg: Int = 0,
    val flipHorizontal: Boolean = false,
    val effectiveSourceWidth: Float = (srcRight - srcLeft).coerceAtLeast(0f),
    val effectiveSourceHeight: Float = (srcBottom - srcTop).coerceAtLeast(0f)
) {
    val srcWidth: Float get() = (srcRight - srcLeft).coerceAtLeast(0f)
    val srcHeight: Float get() = (srcBottom - srcTop).coerceAtLeast(0f)
    val dstWidth: Float get() = (dstRight - dstLeft).coerceAtLeast(0f)
    val dstHeight: Float get() = (dstBottom - dstTop).coerceAtLeast(0f)
}

data class LayoutCalculation(
    val layers: List<LayerRects>,
    val divider: LayerRects? = null
)

data class CanvasPlacement(
    val dstLeft: Float,
    val dstTop: Float,
    val dstRight: Float,
    val dstBottom: Float,
    val dstWidth: Float,
    val dstHeight: Float,
    val fitWidth: Float,
    val fitHeight: Float,
    val coverScale: Float,
    val clampedScale: Float,
    val clampedCenterNormX: Float,
    val clampedCenterNormY: Float,
    val rotationDeg: Int,
    val flipHorizontal: Boolean,
    val cornerRadiusDp: Float,
    val cornerRadiusPx: Float,
    val effectiveSourceWidth: Float,
    val effectiveSourceHeight: Float
)

fun normalizeQuarterRotation(rotationDeg: Int): Int {
    val mod = ((rotationDeg % 360) + 360) % 360
    return ((mod + 45) / 90 % 4) * 90
}

data class CanvasPanBounds(
    val minCx: Float,
    val maxCx: Float,
    val minCy: Float,
    val maxCy: Float
)

/**
 * Valid center range keeping at least 10% of the frame's width and height covered by video.
 */
fun computeCanvasPanBounds(
    vidW: Float,
    vidH: Float,
    dstW: Float,
    dstH: Float
): CanvasPanBounds {
    val safeDstW = dstW.coerceAtLeast(1f)
    val safeDstH = dstH.coerceAtLeast(1f)
    val safeVidW = vidW.coerceAtLeast(1f)
    val safeVidH = vidH.coerceAtLeast(1f)
    val minOverlapX = minOf(safeDstW * 0.10f, safeVidW)
    val minOverlapY = minOf(safeDstH * 0.10f, safeVidH)
    return CanvasPanBounds(
        minCx = minOverlapX - safeVidW * 0.5f,
        maxCx = (safeDstW - minOverlapX) + safeVidW * 0.5f,
        minCy = minOverlapY - safeVidH * 0.5f,
        maxCy = (safeDstH - minOverlapY) + safeVidH * 0.5f
    )
}

/**
 * Computes exact CapCut-style canvas placement inside [dstW] x [dstH] for a video of size
 * [srcW] x [srcH]:
 * - [scale] == 1.0f means fitted cleanly at native (post-rotation) aspect ratio inside the frame.
 * - [scale] has no upper limit (minimum 1.0f); [coverScale] is kept as the reference zoom that covers the frame.
 * - [panX]/[panY] represent the video center normalized to frame dimensions (0.5f = centered).
 * - The video may extend outside the frame, but at least 10% of the frame's width and height must show video.
 */
fun computeCanvasPlacement(
    window: VideoWindow,
    srcW: Int,
    srcH: Int,
    dstW: Int,
    dstH: Int
): CanvasPlacement {
    val safeSrcW = srcW.coerceAtLeast(1).toFloat()
    val safeSrcH = srcH.coerceAtLeast(1).toFloat()
    val safeDstW = dstW.coerceAtLeast(1).toFloat()
    val safeDstH = dstH.coerceAtLeast(1).toFloat()

    val normRot = normalizeQuarterRotation(window.rotationDeg)
    val isQuarterTurn = normRot == 90 || normRot == 270
    val effSrcW = if (isQuarterTurn) safeSrcH else safeSrcW
    val effSrcH = if (isQuarterTurn) safeSrcW else safeSrcH

    val effAspect = effSrcW / effSrcH
    val dstAspect = safeDstW / safeDstH

    val fitW: Float
    val fitH: Float
    if (effAspect >= dstAspect) {
        fitW = safeDstW
        fitH = (safeDstW / effAspect).coerceAtLeast(1f)
    } else {
        fitH = safeDstH
        fitW = (safeDstH * effAspect).coerceAtLeast(1f)
    }

    val coverScale = maxOf(safeDstW / fitW, safeDstH / fitH, 1.0f)
    val safeScale = if (window.scale.isFinite()) window.scale else 1.0f
    val clampedScale = safeScale.coerceAtLeast(1.0f)
    val vidW = fitW * clampedScale
    val vidH = fitH * clampedScale

    val bounds = computeCanvasPanBounds(vidW = vidW, vidH = vidH, dstW = safeDstW, dstH = safeDstH)
    val rawPanX = if (window.panX.isFinite()) window.panX else 0.5f
    val rawPanY = if (window.panY.isFinite()) window.panY else 0.5f
    val cx = (rawPanX * safeDstW).coerceIn(bounds.minCx, bounds.maxCx)
    val cy = (rawPanY * safeDstH).coerceIn(bounds.minCy, bounds.maxCy)
    val clampedNormX = cx / safeDstW
    val clampedNormY = cy / safeDstH

    val cornerRadiusDp = window.cornerRadiusDp.coerceIn(0f, 40f)
    val cornerRadiusPx = cornerRadiusDp * (minOf(safeDstW, safeDstH) / 360f)

    return CanvasPlacement(
        dstLeft = cx - vidW * 0.5f,
        dstTop = cy - vidH * 0.5f,
        dstRight = cx + vidW * 0.5f,
        dstBottom = cy + vidH * 0.5f,
        dstWidth = vidW,
        dstHeight = vidH,
        fitWidth = fitW,
        fitHeight = fitH,
        coverScale = coverScale,
        clampedScale = clampedScale,
        clampedCenterNormX = clampedNormX,
        clampedCenterNormY = clampedNormY,
        rotationDeg = normRot,
        flipHorizontal = window.flipHorizontal,
        cornerRadiusDp = cornerRadiusDp,
        cornerRadiusPx = cornerRadiusPx,
        effectiveSourceWidth = effSrcW,
        effectiveSourceHeight = effSrcH
    )
}

/**
 * Returns a normalized (0..1) visual cover rectangle cropping [effAspect] cleanly to cover [dstAspect].
 */
fun computeNormalizedCoverRect(
    srcW: Float,
    srcH: Float,
    dstW: Float,
    dstH: Float
): NormRect {
    val safeSrcW = srcW.coerceAtLeast(1f)
    val safeSrcH = srcH.coerceAtLeast(1f)
    val safeDstW = dstW.coerceAtLeast(1f)
    val safeDstH = dstH.coerceAtLeast(1f)
    val srcAspect = safeSrcW / safeSrcH
    val dstAspect = safeDstW / safeDstH
    return if (srcAspect > dstAspect) {
        val normW = (dstAspect / srcAspect).coerceIn(0.01f, 1f)
        val left = (1f - normW) * 0.5f
        NormRect(left = left, top = 0f, right = left + normW, bottom = 1f)
    } else {
        val normH = (srcAspect / dstAspect).coerceIn(0.01f, 1f)
        val top = (1f - normH) * 0.5f
        NormRect(left = 0f, top = top, right = 1f, bottom = top + normH)
    }
}

/**
 * Pure shared geometry function: preview and export both use it.
 *
 * Calculates the exact source and destination rectangles for every layer plus divider.
 * Computes:
 * 1. Cropped source rect (crop edges applied first, always strictly inside source).
 * 2. Video window rect: full frame width, height = heightPct of frame height, vertical position from positionY, clamped inside frame.
 * 3. Cropped source scaled with COVER into window (pan and scale move it inside window, clamped so no black bars appear inside window).
 * 4. Rounded-corner mask for window.
 */
fun layoutRects(
    layout: Layout,
    srcW: Int,
    srcH: Int,
    dstW: Int,
    dstH: Int,
    aspect: AspectRatio = AspectRatio.fromDimensions(dstW, dstH)
): LayoutCalculation {
    val safeSrcW = srcW.coerceAtLeast(1)
    val safeSrcH = srcH.coerceAtLeast(1)
    val safeDstW = dstW.coerceAtLeast(1)
    val safeDstH = dstH.coerceAtLeast(1)

    return when (layout) {
        is Layout.Canvas -> {
            val placement = computeCanvasPlacement(
                window = layout.window,
                srcW = safeSrcW,
                srcH = safeSrcH,
                dstW = safeDstW,
                dstH = safeDstH
            )
            val fgLayer = LayerRects(
                type = LayerType.FOREGROUND,
                srcLeft = 0f,
                srcTop = 0f,
                srcRight = safeSrcW.toFloat(),
                srcBottom = safeSrcH.toFloat(),
                dstLeft = placement.dstLeft,
                dstTop = placement.dstTop,
                dstRight = placement.dstRight,
                dstBottom = placement.dstBottom,
                cornerRadiusDp = placement.cornerRadiusDp,
                cornerRadiusPx = placement.cornerRadiusPx,
                rotationDeg = placement.rotationDeg,
                flipHorizontal = placement.flipHorizontal,
                effectiveSourceWidth = placement.effectiveSourceWidth,
                effectiveSourceHeight = placement.effectiveSourceHeight
            )
            val bgLayer = buildBackgroundLayerRect(
                background = layout.background,
                safeSrcW = safeSrcW,
                safeSrcH = safeSrcH,
                safeDstW = safeDstW,
                safeDstH = safeDstH,
                effSrcW = placement.effectiveSourceWidth,
                effSrcH = placement.effectiveSourceHeight,
                rotationDeg = placement.rotationDeg,
                flipHorizontal = placement.flipHorizontal
            )
            LayoutCalculation(layers = listOf(bgLayer, fgLayer))
        }

        is Layout.Fill -> {
            val window = layout.resolvedWindow()
            val fgLayer = computeWindowLayer(
                window = window.copy(heightPct = 100f, positionY = 0.5f, cornerRadiusDp = 0f),
                safeSrcW = safeSrcW,
                safeSrcH = safeSrcH,
                safeDstW = safeDstW,
                safeDstH = safeDstH
            )
            LayoutCalculation(layers = listOf(fgLayer))
        }

        is Layout.Fit -> {
            val window = layout.resolvedWindow()
            val fgLayer = computeWindowLayer(
                window = window,
                safeSrcW = safeSrcW,
                safeSrcH = safeSrcH,
                safeDstW = safeDstW,
                safeDstH = safeDstH
            )

            val bgLayer = buildBackgroundLayerRect(
                background = layout.background,
                safeSrcW = safeSrcW,
                safeSrcH = safeSrcH,
                safeDstW = safeDstW,
                safeDstH = safeDstH,
                effSrcW = safeSrcW.toFloat(),
                effSrcH = safeSrcH.toFloat(),
                rotationDeg = 0,
                flipHorizontal = false
            )

            LayoutCalculation(layers = listOf(bgLayer, fgLayer))
        }

        is Layout.Split -> {
            val isVertical = aspect.isVerticalSplit || (safeDstH > safeDstW)
            val ratioClamped = layout.ratio.coerceIn(0.3f, 0.7f)
            val dividerSize = layout.dividerPx.coerceIn(0, 8).toFloat()

            val dstALeft: Float
            val dstATop: Float
            val dstARight: Float
            val dstABottom: Float

            val dstBLeft: Float
            val dstBTop: Float
            val dstBRight: Float
            val dstBBottom: Float

            val divLeft: Float
            val divTop: Float
            val divRight: Float
            val divBottom: Float

            if (isVertical) {
                // Stacked: A on top, B below
                val availableH = (safeDstH.toFloat() - dividerSize).coerceAtLeast(10f)
                val topH = availableH * ratioClamped

                dstALeft = 0f
                dstATop = 0f
                dstARight = safeDstW.toFloat()
                dstABottom = topH

                divLeft = 0f
                divTop = topH
                divRight = safeDstW.toFloat()
                divBottom = topH + dividerSize

                dstBLeft = 0f
                dstBTop = divBottom
                dstBRight = safeDstW.toFloat()
                dstBBottom = safeDstH.toFloat()
            } else {
                // Side by side: A on left, B on right
                val availableW = (safeDstW.toFloat() - dividerSize).coerceAtLeast(10f)
                val leftW = availableW * ratioClamped

                dstALeft = 0f
                dstATop = 0f
                dstARight = leftW
                dstABottom = safeDstH.toFloat()

                divLeft = leftW
                divTop = 0f
                divRight = leftW + dividerSize
                divBottom = safeDstH.toFloat()

                dstBLeft = divRight
                dstBTop = 0f
                dstBRight = safeDstW.toFloat()
                dstBBottom = safeDstH.toFloat()
            }

            val dstAAspect = (dstARight - dstALeft) / (dstABottom - dstATop).coerceAtLeast(1f)
            val dstBAspect = (dstBRight - dstBLeft) / (dstBBottom - dstBTop).coerceAtLeast(1f)

            val cropA = cropRegionToFill(safeSrcW, safeSrcH, layout.regionA, dstAAspect)
            val cropB = cropRegionToFill(safeSrcW, safeSrcH, layout.regionB, dstBAspect)

            val layerA = LayerRects(
                type = LayerType.SPLIT_A,
                srcLeft = cropA.left,
                srcTop = cropA.top,
                srcRight = cropA.right,
                srcBottom = cropA.bottom,
                dstLeft = dstALeft,
                dstTop = dstATop,
                dstRight = dstARight,
                dstBottom = dstABottom
            )

            val layerB = LayerRects(
                type = LayerType.SPLIT_B,
                srcLeft = cropB.left,
                srcTop = cropB.top,
                srcRight = cropB.right,
                srcBottom = cropB.bottom,
                dstLeft = dstBLeft,
                dstTop = dstBTop,
                dstRight = dstBRight,
                dstBottom = dstBBottom
            )

            val dividerLayer = if (dividerSize > 0f) {
                LayerRects(
                    type = LayerType.DIVIDER,
                    srcLeft = 0f,
                    srcTop = 0f,
                    srcRight = 0f,
                    srcBottom = 0f,
                    dstLeft = divLeft,
                    dstTop = divTop,
                    dstRight = divRight,
                    dstBottom = divBottom,
                    solidColor = layout.dividerColor
                )
            } else null

            LayoutCalculation(
                layers = listOf(layerA, layerB),
                divider = dividerLayer
            )
        }
    }
}

private fun buildBackgroundLayerRect(
    background: Background,
    safeSrcW: Int,
    safeSrcH: Int,
    safeDstW: Int,
    safeDstH: Int,
    effSrcW: Float,
    effSrcH: Float,
    rotationDeg: Int,
    flipHorizontal: Boolean
): LayerRects = when (background) {
    is Background.None -> {
        LayerRects(
            type = LayerType.BACKGROUND_NONE,
            srcLeft = 0f,
            srcTop = 0f,
            srcRight = safeSrcW.toFloat(),
            srcBottom = safeSrcH.toFloat(),
            dstLeft = 0f,
            dstTop = 0f,
            dstRight = safeDstW.toFloat(),
            dstBottom = safeDstH.toFloat(),
            solidColor = 0xFF000000L
        )
    }
    is Background.Blur -> {
        val coverVis = computeNormalizedCoverRect(
            srcW = effSrcW,
            srcH = effSrcH,
            dstW = safeDstW.toFloat(),
            dstH = safeDstH.toFloat()
        )
        LayerRects(
            type = LayerType.BACKGROUND_BLUR,
            srcLeft = coverVis.left * safeSrcW.toFloat(),
            srcTop = coverVis.top * safeSrcH.toFloat(),
            srcRight = coverVis.right * safeSrcW.toFloat(),
            srcBottom = coverVis.bottom * safeSrcH.toFloat(),
            dstLeft = 0f,
            dstTop = 0f,
            dstRight = safeDstW.toFloat(),
            dstBottom = safeDstH.toFloat(),
            blurStrength = background.strength.coerceIn(0f, 1f),
            rotationDeg = rotationDeg,
            flipHorizontal = flipHorizontal
        )
    }
    is Background.Color -> {
        LayerRects(
            type = LayerType.BACKGROUND_SOLID,
            srcLeft = 0f,
            srcTop = 0f,
            srcRight = safeSrcW.toFloat(),
            srcBottom = safeSrcH.toFloat(),
            dstLeft = 0f,
            dstTop = 0f,
            dstRight = safeDstW.toFloat(),
            dstBottom = safeDstH.toFloat(),
            solidColor = background.argb
        )
    }
    is Background.Gradient -> {
        LayerRects(
            type = LayerType.BACKGROUND_GRADIENT,
            srcLeft = 0f,
            srcTop = 0f,
            srcRight = safeSrcW.toFloat(),
            srcBottom = safeSrcH.toFloat(),
            dstLeft = 0f,
            dstTop = 0f,
            dstRight = safeDstW.toFloat(),
            dstBottom = safeDstH.toFloat(),
            gradientStartColor = background.colorA,
            gradientEndColor = background.colorB,
            gradientAngleDeg = background.angleDeg
        )
    }
    is Background.Image -> {
        LayerRects(
            type = LayerType.BACKGROUND_IMAGE,
            srcLeft = 0f,
            srcTop = 0f,
            srcRight = safeSrcW.toFloat(),
            srcBottom = safeSrcH.toFloat(),
            dstLeft = 0f,
            dstTop = 0f,
            dstRight = safeDstW.toFloat(),
            dstBottom = safeDstH.toFloat(),
            blurStrength = background.blur.coerceIn(0f, 1f),
            imageUri = background.uriString
        )
    }
}

fun cropRegionToFill(
    srcW: Int,
    srcH: Int,
    region: NormRect,
    targetAspect: Float
): CropRect {
    val safeSrcW = srcW.toFloat()
    val safeSrcH = srcH.toFloat()

    val rawLeft = (region.left * safeSrcW).coerceIn(0f, safeSrcW - 1f)
    val rawTop = (region.top * safeSrcH).coerceIn(0f, safeSrcH - 1f)
    val rawRight = (region.right * safeSrcW).coerceIn(rawLeft + 1f, safeSrcW)
    val rawBottom = (region.bottom * safeSrcH).coerceIn(rawTop + 1f, safeSrcH)

    val boxW = (rawRight - rawLeft).coerceAtLeast(10f)
    val boxH = (rawBottom - rawTop).coerceAtLeast(10f)
    val boxAspect = boxW / boxH

    val centerX = rawLeft + (boxW * 0.5f)
    val centerY = rawTop + (boxH * 0.5f)

    var finalW: Float
    var finalH: Float

    if (boxAspect > targetAspect) {
        finalH = boxH
        finalW = boxH * targetAspect
        if (finalW > safeSrcW) {
            finalW = safeSrcW
            finalH = safeSrcW / targetAspect
        }
    } else {
        finalW = boxW
        finalH = boxW / targetAspect
        if (finalH > safeSrcH) {
            finalH = safeSrcH
            finalW = safeSrcH * targetAspect
        }
    }

    var left = centerX - (finalW * 0.5f)
    var top = centerY - (finalH * 0.5f)

    if (left < 0f) left = 0f
    if (top < 0f) top = 0f
    if (left + finalW > safeSrcW) left = (safeSrcW - finalW).coerceAtLeast(0f)
    if (top + finalH > safeSrcH) top = (safeSrcH - finalH).coerceAtLeast(0f)

    return CropRect(
        left = left,
        top = top,
        width = finalW,
        height = finalH,
        right = left + finalW,
        bottom = top + finalH
    )
}

/**
 * Pure shared function computing the video window layer.
 * Enforces:
 * 1. Cropped source rect: crop edges (0..0.4) applied first, always strictly inside source.
 * 2. Window rect: full frame width, heightPct 30..100%, positionY clamped inside destination.
 * 3. Cropped source scaled with COVER into window (pan & scale clamped so NO black bars appear).
 * 4. Rounded-corner mask parameters.
 */
fun computeWindowLayer(
    window: VideoWindow,
    safeSrcW: Int,
    safeSrcH: Int,
    safeDstW: Int,
    safeDstH: Int
): LayerRects {
    // 1. Cropped source rect
    val cropL = (window.cropLeft.coerceIn(0f, 0.4f) * safeSrcW.toFloat()).coerceIn(0f, safeSrcW.toFloat() - 1f)
    val cropT = (window.cropTop.coerceIn(0f, 0.4f) * safeSrcH.toFloat()).coerceIn(0f, safeSrcH.toFloat() - 1f)
    val cropR = ((1f - window.cropRight.coerceIn(0f, 0.4f)) * safeSrcW.toFloat()).coerceIn(cropL + 1f, safeSrcW.toFloat())
    val cropB = ((1f - window.cropBottom.coerceIn(0f, 0.4f)) * safeSrcH.toFloat()).coerceIn(cropT + 1f, safeSrcH.toFloat())
    val croppedSrcW = (cropR - cropL).coerceAtLeast(1f)
    val croppedSrcH = (cropB - cropT).coerceAtLeast(1f)

    // 2. Video window rect in destination pixels
    val windowW = safeDstW.toFloat()
    val windowH = ((window.heightPct.coerceIn(30f, 100f) / 100f) * safeDstH.toFloat()).coerceIn(10f, safeDstH.toFloat())
    val maxTop = (safeDstH.toFloat() - windowH).coerceAtLeast(0f)
    val windowTop = (window.positionY.coerceIn(0f, 1f) * maxTop).coerceIn(0f, maxTop)
    val windowLeft = 0f
    val windowRight = windowW
    val windowBottom = windowTop + windowH

    // 3. Cropped source scaled with COVER into window
    val srcAspect = croppedSrcW / croppedSrcH
    val winAspect = windowW / windowH
    val baseSubW: Float
    val baseSubH: Float
    if (srcAspect > winAspect) {
        // Wider than window: window takes full cropped source height, cropped horizontally
        baseSubH = croppedSrcH
        baseSubW = (croppedSrcH * winAspect).coerceAtMost(croppedSrcW)
    } else {
        // Taller than window: window takes full cropped source width, cropped vertically
        baseSubW = croppedSrcW
        baseSubH = (croppedSrcW / winAspect).coerceAtMost(croppedSrcH)
    }

    val effScale = window.scale.coerceAtLeast(1.0f)
    val subW = (baseSubW / effScale).coerceIn(1f, croppedSrcW)
    val subH = (baseSubH / effScale).coerceIn(1f, croppedSrcH)

    val maxPanX = (croppedSrcW - subW).coerceAtLeast(0f)
    val maxPanY = (croppedSrcH - subH).coerceAtLeast(0f)

    val finalSrcL = (cropL + maxPanX * window.panX.coerceIn(0f, 1f)).coerceIn(cropL, (cropR - subW).coerceAtLeast(cropL))
    val finalSrcT = (cropT + maxPanY * window.panY.coerceIn(0f, 1f)).coerceIn(cropT, (cropB - subH).coerceAtLeast(cropT))
    val finalSrcR = (finalSrcL + subW).coerceAtMost(cropR)
    val finalSrcB = (finalSrcT + subH).coerceAtMost(cropB)

    // 4. Rounded-corner mask
    val cornerRadiusDp = window.cornerRadiusDp.coerceIn(0f, 32f)
    val cornerRadiusPx = cornerRadiusDp * (safeDstW.toFloat() / 360f)

    return LayerRects(
        type = LayerType.FOREGROUND,
        srcLeft = finalSrcL,
        srcTop = finalSrcT,
        srcRight = finalSrcR,
        srcBottom = finalSrcB,
        dstLeft = windowLeft,
        dstTop = windowTop,
        dstRight = windowRight,
        dstBottom = windowBottom,
        cornerRadiusDp = cornerRadiusDp,
        cornerRadiusPx = cornerRadiusPx
    )
}

