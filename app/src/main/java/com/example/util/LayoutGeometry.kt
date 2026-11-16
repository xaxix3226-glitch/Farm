package com.example.util

import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.FitBackground
import com.example.domain.model.Layout
import com.example.domain.model.NormRect
import com.example.domain.model.VideoWindow

enum class LayerType {
    FOREGROUND,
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
    val imageUri: String? = null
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

            val bgLayer = when (val bg = layout.background) {
                is Background.Blur -> {
                    val bgCrop = cropRect(
                        srcW = safeSrcW,
                        srcH = safeSrcH,
                        dstW = safeDstW,
                        dstH = safeDstH,
                        panX = 0.5f,
                        panY = 0.5f,
                        scale = 1.0f
                    )
                    LayerRects(
                        type = LayerType.BACKGROUND_BLUR,
                        srcLeft = bgCrop.left,
                        srcTop = bgCrop.top,
                        srcRight = bgCrop.right,
                        srcBottom = bgCrop.bottom,
                        dstLeft = 0f,
                        dstTop = 0f,
                        dstRight = safeDstW.toFloat(),
                        dstBottom = safeDstH.toFloat(),
                        blurStrength = bg.strength.coerceIn(0f, 1f)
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
                        solidColor = bg.argb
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
                        gradientStartColor = bg.colorA,
                        gradientEndColor = bg.colorB,
                        gradientAngleDeg = bg.angleDeg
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
                        blurStrength = bg.blur,
                        imageUri = bg.uriString
                    )
                }
            }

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

