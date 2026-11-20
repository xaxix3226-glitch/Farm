package com.example.domain.layout

import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.Layout
import com.example.domain.model.NormRect
import com.example.domain.model.SharpeningMode
import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomState
import com.example.util.LayerType
import com.example.util.layoutRects
import java.util.Locale

enum class SharpnessRating(val label: String) {
    SHARP("Sharp"),
    GOOD("Good"),
    SOFT("Soft"),
    VERY_SOFT("Very soft")
}

sealed interface SharpnessTipAction {
    data object SwitchToFitBlur : SharpnessTipAction
    data object SwitchToSplit : SharpnessTipAction
}

data class SharpnessAssessment(
    val upscaleFactor: Float,
    val baseLayoutUpscale: Float,
    val maxZoomScale: Float,
    val rating: SharpnessRating,
    val badgeText: String,
    val explanationText: String = "",
    val tipMessage: String? = null,
    val primaryActionLabel: String? = null,
    val primaryAction: SharpnessTipAction? = null,
    val secondaryActionLabel: String? = null,
    val secondaryAction: SharpnessTipAction? = null
)

/**
 * Pure shared geometry, sharpness meter, zoom-cap, and unsharp-strength math.
 * Used identically across Layout, Zoom, Studio, Output, and Hardware Export.
 */
object SharpnessMeter {

    const val SOFT_ZOOM_UPSCALE_CAP = 1.6f

    /**
     * Resolves output dimensions for a given resolution string and aspect ratio.
     * Keeps 1080x1920 by default even when the source video is 720p.
     */
    fun outputDimensions(resolution: String, aspect: AspectRatio): Pair<Int, Int> {
        val shortSide = when (resolution) {
            "720p" -> 720
            "1440p" -> 1440
            else -> 1080
        }
        return when (aspect) {
            AspectRatio.NINE_SIXTEEN -> shortSide to (shortSide * 16 / 9)
            AspectRatio.FOUR_FIVE -> shortSide to (shortSide * 5 / 4)
            AspectRatio.ONE_ONE -> shortSide to shortSide
            AspectRatio.SIXTEEN_NINE -> (shortSide * 16 / 9) to shortSide
        }
    }

    /**
     * Computes the baseline upscale factor U (output pixels / source pixels) from layoutRects
     * without any zoom applied yet.
     */
    fun baseLayoutUpscale(
        layout: Layout,
        srcW: Int,
        srcH: Int,
        outW: Int,
        outH: Int
    ): Float {
        val safeSrcW = srcW.coerceAtLeast(1)
        val safeSrcH = srcH.coerceAtLeast(1)
        val safeOutW = outW.coerceAtLeast(1)
        val safeOutH = outH.coerceAtLeast(1)
        val aspect = AspectRatio.fromDimensions(safeOutW, safeOutH)

        val calc = layoutRects(
            layout = layout,
            srcW = safeSrcW,
            srcH = safeSrcH,
            dstW = safeOutW,
            dstH = safeOutH,
            aspect = aspect
        )

        val contentLayers = calc.layers.filter {
            it.type == LayerType.FOREGROUND || it.type == LayerType.SPLIT_A || it.type == LayerType.SPLIT_B
        }
        if (contentLayers.isEmpty()) return 1.0f

        var maxRatio = 0.1f
        for (layer in contentLayers) {
            val rx = layer.dstWidth / layer.srcWidth.coerceAtLeast(1f)
            val ry = layer.dstHeight / layer.srcHeight.coerceAtLeast(1f)
            val layerU = maxOf(rx, ry)
            if (layerU > maxRatio) {
                maxRatio = layerU
            }
        }
        return maxRatio.coerceAtLeast(0.1f)
    }

    /**
     * Largest ratio of output pixels to source pixels over the clip,
     * including crop, video window, and maximum zoom scale.
     */
    fun effectiveUpscale(
        layout: Layout,
        zoomMoments: List<ZoomMoment>,
        srcW: Int,
        srcH: Int,
        outW: Int,
        outH: Int
    ): Float {
        val baseU = baseLayoutUpscale(layout, srcW, srcH, outW, outH)
        if (layout is Layout.Split) {
            return baseU
        }
        val maxZoom = maxZoomScaleInMoments(zoomMoments)
        return (baseU * maxZoom).coerceAtLeast(0.1f)
    }

    fun maxZoomScaleInMoments(zoomMoments: List<ZoomMoment>): Float {
        val enabled = zoomMoments.filter { it.enabled }
        if (enabled.isEmpty()) return 1.0f
        var maxScale = 1.0f
        for (m in enabled) {
            maxScale = maxOf(maxScale, m.fromScale, m.toScale)
        }
        return maxScale.coerceIn(1.0f, 4.0f)
    }

    fun rate(upscaleFactor: Float): SharpnessRating {
        return when {
            upscaleFactor <= 1.0f -> SharpnessRating.SHARP
            upscaleFactor <= 1.5f -> SharpnessRating.GOOD
            upscaleFactor <= 2.0f -> SharpnessRating.SOFT
            else -> SharpnessRating.VERY_SOFT
        }
    }

    /**
     * Soft zoom cap that keeps effective upscale U <= 1.6 for the current layout & source size.
     * Returned scale is at least 1.0f and at most 2.0f.
     */
    fun softZoomCapScale(
        layout: Layout,
        srcW: Int,
        srcH: Int,
        outW: Int,
        outH: Int,
        targetMaxU: Float = SOFT_ZOOM_UPSCALE_CAP
    ): Float {
        val baseU = baseLayoutUpscale(layout, srcW, srcH, outW, outH)
        return (targetMaxU / baseU).coerceIn(1.0f, 2.0f)
    }

    fun formatUpscaleNumber(upscale: Float): String {
        return String.format(Locale.US, "%.1fx", upscale)
    }

    fun assess(
        layout: Layout,
        zoomMoments: List<ZoomMoment>,
        srcW: Int,
        srcH: Int,
        outW: Int,
        outH: Int
    ): SharpnessAssessment {
        val baseU = baseLayoutUpscale(layout, srcW, srcH, outW, outH)
        val maxZoom = if (layout is Layout.Split) 1.0f else maxZoomScaleInMoments(zoomMoments)
        val u = (baseU * maxZoom).coerceAtLeast(0.1f)
        val rating = rate(u)
        val badgeText = "Sharpness: ${rating.label} (${formatUpscaleNumber(u)})"
        val explanationText = when (rating) {
            SharpnessRating.SHARP ->
                "Picture sharpness: Sharp means your video has no stretching blur (${formatUpscaleNumber(u)})."
            SharpnessRating.GOOD ->
                "Picture sharpness: Good means your video has light stretching (${formatUpscaleNumber(u)})."
            SharpnessRating.SOFT, SharpnessRating.VERY_SOFT ->
                "Picture sharpness: ${rating.label} means your video is being stretched ${formatUpscaleNumber(u)}; use a higher-resolution video or the Fit layout"
        }

        if (rating == SharpnessRating.SHARP || rating == SharpnessRating.GOOD) {
            return SharpnessAssessment(
                upscaleFactor = u,
                baseLayoutUpscale = baseU,
                maxZoomScale = maxZoom,
                rating = rating,
                badgeText = badgeText,
                explanationText = explanationText
            )
        }

        val isLandscapeSource = srcW > srcH
        val isVerticalOutput = outH > outW
        val minSrcDim = minOf(srcW, srcH)

        return when {
            isLandscapeSource && isVerticalOutput && layout !is Layout.Split -> {
                val isAlreadyFitBlur = layout is Layout.Fit &&
                    layout.background is Background.Blur &&
                    layout.resolvedWindow().heightPct <= 60f
                if (isAlreadyFitBlur && minSrcDim <= 720) {
                    SharpnessAssessment(
                        upscaleFactor = u,
                        baseLayoutUpscale = baseU,
                        maxZoomScale = maxZoom,
                        rating = rating,
                        badgeText = badgeText,
                        explanationText = explanationText,
                        tipMessage = "Source is ${minSrcDim}p. A vertical crop will look soft."
                    )
                } else {
                    SharpnessAssessment(
                        upscaleFactor = u,
                        baseLayoutUpscale = baseU,
                        maxZoomScale = maxZoom,
                        rating = rating,
                        badgeText = badgeText,
                        explanationText = explanationText,
                        tipMessage = "Try Fit with a blurred background or Split for a sharper picture",
                        primaryActionLabel = "Fit Blur",
                        primaryAction = SharpnessTipAction.SwitchToFitBlur,
                        secondaryActionLabel = "Split",
                        secondaryAction = SharpnessTipAction.SwitchToSplit
                    )
                }
            }
            minSrcDim <= 720 -> {
                SharpnessAssessment(
                    upscaleFactor = u,
                    baseLayoutUpscale = baseU,
                    maxZoomScale = maxZoom,
                    rating = rating,
                    badgeText = badgeText,
                    explanationText = explanationText,
                    tipMessage = "Source is ${minSrcDim}p. A vertical crop will look soft."
                )
            }
            else -> {
                SharpnessAssessment(
                    upscaleFactor = u,
                    baseLayoutUpscale = baseU,
                    maxZoomScale = maxZoom,
                    rating = rating,
                    badgeText = badgeText,
                    explanationText = explanationText,
                    tipMessage = "Reduce crop or zoom scale for a sharper picture."
                )
            }
        }
    }

    /**
     * Composes layout normalized source rect [srcNorm] and [zoom] into ONE normalized source rect
     * strictly clamped inside [0..1] (and inside [srcNorm]), so the frame is sampled ONCE.
     */
    fun composeNormalizedSourceRect(
        srcNorm: NormRect,
        zoom: ZoomState
    ): NormRect {
        val safeScale = zoom.scale.coerceIn(1.0f, 4.0f)
        if (safeScale <= 1.0001f) {
            return srcNorm
        }
        val baseW = (srcNorm.right - srcNorm.left).coerceAtLeast(1e-4f)
        val baseH = (srcNorm.bottom - srcNorm.top).coerceAtLeast(1e-4f)
        val subW = baseW / safeScale
        val subH = baseH / safeScale

        // Normalized focus (0..1) inside the window mapped into [srcNorm]
        val fx = zoom.focusX.coerceIn(0f, 1f)
        val fy = zoom.focusY.coerceIn(0f, 1f)

        // Window UV formula: zoomedUv = (uv - focus) / scale + focus
        // At uv=0 -> focus * (1 - 1/scale); at uv=1 -> focus * (1 - 1/scale) + 1/scale
        val normStartX = (fx * (1f - 1f / safeScale)).coerceIn(0f, 1f - 1f / safeScale)
        val normStartY = (fy * (1f - 1f / safeScale)).coerceIn(0f, 1f - 1f / safeScale)

        val left = (srcNorm.left + normStartX * baseW).coerceIn(srcNorm.left, srcNorm.right - subW)
        val top = (srcNorm.top + normStartY * baseH).coerceIn(srcNorm.top, srcNorm.bottom - subH)
        val right = (left + subW).coerceAtMost(srcNorm.right)
        val bottom = (top + subH).coerceAtMost(srcNorm.bottom)

        return NormRect(
            left = left.coerceIn(0f, 1f),
            top = top.coerceIn(0f, 1f),
            right = right.coerceIn(0f, 1f),
            bottom = bottom.coerceIn(0f, 1f)
        )
    }

    /**
     * Computes adaptive unsharp-mask strength scaling from ~0.15 at 1.0x up to 0.50 at >= 2.0x,
     * scaled by user sharpening settings (Auto = 100%, Off = 0%, Custom = 0..100%).
     */
    fun computeUnsharpStrength(
        upscaleFactor: Float,
        sharpeningMode: SharpeningMode,
        customStrengthPct: Float
    ): Float {
        if (sharpeningMode == SharpeningMode.OFF) return 0f
        val userScale = when (sharpeningMode) {
            SharpeningMode.AUTO -> 1.0f
            SharpeningMode.OFF -> 0f
            SharpeningMode.CUSTOM -> (customStrengthPct / 100f).coerceIn(0f, 1f)
        }
        val t = (upscaleFactor - 1.0f).coerceIn(0f, 1f)
        val autoBase = 0.15f + t * 0.35f // 0.15 at 1.0x .. 0.50 at >= 2.0x
        return (autoBase * userScale).coerceIn(0f, 0.50f)
    }
}
