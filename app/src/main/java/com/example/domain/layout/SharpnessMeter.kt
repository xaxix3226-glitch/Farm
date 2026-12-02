package com.example.domain.layout

import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.Layout
import com.example.domain.model.SharpeningMode
import com.example.util.LayerType
import com.example.util.layoutRects
import java.util.Locale

enum class SharpnessRating(val label: String) {
    SHARP("Sharp"),
    GOOD("OK"),
    SOFT("Soft"),
    VERY_SOFT("Soft")
}

sealed interface SharpnessTipAction {
    data object SwitchToFitBlur : SharpnessTipAction
    data object SwitchToSplit : SharpnessTipAction
    data object ResetToFitted : SharpnessTipAction
}

data class SharpnessAssessment(
    val upscaleFactor: Float,
    val baseLayoutUpscale: Float,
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
 * Pure shared geometry, sharpness meter, and unsharp-strength math.
 * Used identically across Layout, Studio, Output, and Hardware Export.
 */
object SharpnessMeter {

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

    fun outputDimensionsForSource(
        resolution: String,
        sourceWidth: Int,
        sourceHeight: Int,
        fallbackAspect: AspectRatio
    ): Pair<Int, Int> {
        if (sourceWidth <= 0 || sourceHeight <= 0) {
            return outputDimensions(resolution, fallbackAspect)
        }
        val targetShort = when (resolution) {
            "720p" -> 720
            "1440p" -> 1440
            else -> 1080
        }
        val srcMin = minOf(sourceWidth, sourceHeight).coerceAtLeast(1)
        val clampedShort = minOf(targetShort, srcMin).coerceAtLeast(360)
        val scale = clampedShort.toDouble() / srcMin.toDouble()
        val evenW = ((kotlin.math.round(sourceWidth * scale).toInt() + 1) and 1.inv()).coerceAtLeast(2)
        val evenH = ((kotlin.math.round(sourceHeight * scale).toInt() + 1) and 1.inv()).coerceAtLeast(2)
        return evenW to evenH
    }

    /**
     * Computes the upscale factor U (output pixels / source pixels) from layoutRects.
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
            val denomW = layer.effectiveSourceWidth.coerceAtLeast(1f)
            val denomH = layer.effectiveSourceHeight.coerceAtLeast(1f)
            val rx = layer.dstWidth / denomW
            val ry = layer.dstHeight / denomH
            val layerU = maxOf(rx, ry)
            if (layerU > maxRatio) {
                maxRatio = layerU
            }
        }
        return maxRatio.coerceAtLeast(0.1f)
    }

    /**
     * Largest ratio of output pixels to source pixels over the clip,
     * including live zoom scale, rotation, and output resolution.
     */
    fun effectiveUpscale(
        layout: Layout,
        srcW: Int,
        srcH: Int,
        outW: Int,
        outH: Int
    ): Float {
        return baseLayoutUpscale(layout, srcW, srcH, outW, outH).coerceAtLeast(0.1f)
    }

    fun rate(upscaleFactor: Float): SharpnessRating {
        return when {
            upscaleFactor <= 1.0f -> SharpnessRating.SHARP
            upscaleFactor <= 1.5f -> SharpnessRating.GOOD
            upscaleFactor <= 2.0f -> SharpnessRating.SOFT
            else -> SharpnessRating.VERY_SOFT
        }
    }

    fun formatUpscaleNumber(upscale: Float): String {
        return String.format(Locale.US, "%.1fx", upscale)
    }

    fun assess(
        layout: Layout,
        srcW: Int,
        srcH: Int,
        outW: Int,
        outH: Int
    ): SharpnessAssessment {
        val baseU = baseLayoutUpscale(layout, srcW, srcH, outW, outH)
        val u = baseU.coerceAtLeast(0.1f)
        val rating = rate(u)
        val badgeText = "Sharpness: ${rating.label} (${formatUpscaleNumber(u)})"
        val explanationText = when (rating) {
            SharpnessRating.SHARP ->
                "Picture sharpness: Sharp means your video has no stretching blur (${formatUpscaleNumber(u)})."
            SharpnessRating.GOOD ->
                "Picture sharpness: OK means your video has light stretching (${formatUpscaleNumber(u)})."
            SharpnessRating.SOFT, SharpnessRating.VERY_SOFT ->
                if (layout is Layout.Canvas) {
                    "Picture sharpness: Soft means your video is stretched ${formatUpscaleNumber(u)}; pinch in or Reset zoom."
                } else {
                    "Picture sharpness: Soft means your video is being stretched ${formatUpscaleNumber(u)}; use a higher-resolution video or the Fit layout"
                }
        }

        if (rating == SharpnessRating.SHARP || rating == SharpnessRating.GOOD) {
            return SharpnessAssessment(
                upscaleFactor = u,
                baseLayoutUpscale = baseU,
                rating = rating,
                badgeText = badgeText,
                explanationText = explanationText
            )
        }

        val minSrcDim = minOf(srcW, srcH)

        if (layout is Layout.Canvas) {
            val isZoomed = layout.window.scale > 1.02f
            val tipMsg = when {
                isZoomed && minSrcDim <= 720 -> "Source is ${minSrcDim}p. Zooming in makes the picture look soft."
                isZoomed -> "Zoomed ${formatUpscaleNumber(u)}. Pinch in or tap Reset for sharper detail."
                minSrcDim <= 720 -> "Source is ${minSrcDim}p. Output upscale looks softer at ${outW}×${outH}."
                else -> "Video is stretched beyond native pixels."
            }
            return SharpnessAssessment(
                upscaleFactor = u,
                baseLayoutUpscale = baseU,
                rating = rating,
                badgeText = badgeText,
                explanationText = explanationText,
                tipMessage = tipMsg,
                primaryActionLabel = if (isZoomed) "Reset" else null,
                primaryAction = if (isZoomed) SharpnessTipAction.ResetToFitted else null
            )
        }

        val isLandscapeSource = srcW > srcH
        val isVerticalOutput = outH > outW

        return when {
            isLandscapeSource && isVerticalOutput && layout !is Layout.Split -> {
                val isAlreadyFitBlur = layout is Layout.Fit &&
                    layout.background is Background.Blur &&
                    layout.resolvedWindow().heightPct <= 60f
                if (isAlreadyFitBlur && minSrcDim <= 720) {
                    SharpnessAssessment(
                        upscaleFactor = u,
                        baseLayoutUpscale = baseU,
                        rating = rating,
                        badgeText = badgeText,
                        explanationText = explanationText,
                        tipMessage = "Source is ${minSrcDim}p. A vertical crop will look soft."
                    )
                } else {
                    SharpnessAssessment(
                        upscaleFactor = u,
                        baseLayoutUpscale = baseU,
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
                    rating = rating,
                    badgeText = badgeText,
                    explanationText = explanationText,
                    tipMessage = "Use Fit with a blurred background or tighten crop for a sharper picture."
                )
            }
        }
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
