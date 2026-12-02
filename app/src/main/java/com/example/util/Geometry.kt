package com.example.util

data class CropRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val right: Float,
    val bottom: Float
) {
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
}

/**
 * Calculates a crop rectangle inside a source frame of size [srcW] x [srcH]
 * targeting a destination of size [dstW] x [dstH], with normalized [panX] and [panY] (0.0 .. 1.0),
 * and zoom [scale] (>= 1.0).
 *
 * Guarantees:
 * - Exactly matches target aspect ratio [dstW]/[dstH]
 * - Crop area is strictly clamped inside [0, 0, srcW, srcH]
 * - Never leaves black bars
 * - Pure function shared across UI preview and Media3 export
 */
fun cropRect(
    srcW: Int,
    srcH: Int,
    dstW: Int,
    dstH: Int,
    panX: Float = 0.5f,
    panY: Float = 0.5f,
    scale: Float = 1.0f
): CropRect {
    val safeSrcW = srcW.coerceAtLeast(1).toFloat()
    val safeSrcH = srcH.coerceAtLeast(1).toFloat()
    val safeDstW = dstW.coerceAtLeast(1).toFloat()
    val safeDstH = dstH.coerceAtLeast(1).toFloat()

    val targetAspect = safeDstW / safeDstH
    val srcAspect = safeSrcW / safeSrcH

    val baseWidth: Float
    val baseHeight: Float

    if (srcAspect > targetAspect) {
        // Source is wider than target: fit to height, calculate width
        baseHeight = safeSrcH
        baseWidth = safeSrcH * targetAspect
    } else {
        // Source is taller than target: fit to width, calculate height
        baseWidth = safeSrcW
        baseHeight = safeSrcW / targetAspect
    }

    val safeScale = scale.coerceAtLeast(1.0f)
    val cropWidth = (baseWidth / safeScale).coerceIn(10f, safeSrcW)
    val cropHeight = (baseHeight / safeScale).coerceIn(10f, safeSrcH)

    val maxLeft = (safeSrcW - cropWidth).coerceAtLeast(0f)
    val maxTop = (safeSrcH - cropHeight).coerceAtLeast(0f)

    val clampedPanX = panX.coerceIn(0f, 1f)
    val clampedPanY = panY.coerceIn(0f, 1f)

    val left = (maxLeft * clampedPanX).coerceIn(0f, maxLeft)
    val top = (maxTop * clampedPanY).coerceIn(0f, maxTop)

    return CropRect(
        left = left,
        top = top,
        width = cropWidth,
        height = cropHeight,
        right = left + cropWidth,
        bottom = top + cropHeight
    )
}
