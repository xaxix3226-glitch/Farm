package com.example.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.layout.SharpnessMeter
import com.example.domain.model.Background
import com.example.domain.model.Clip
import com.example.domain.model.JobSettings
import com.example.domain.model.Layout
import com.example.domain.model.NormRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Debug helper triggered by long-pressing the Output title.
 * Samples the real full-resolution decoded frame through the shared layout pipeline
 * and writes a PNG comparing Standard (bilinear, no sharpen) on the left vs
 * High (Catmull-Rom bicubic + adaptive thresholded unsharp mask) on the right.
 */
object SharpnessTestFrameSaver {

    suspend fun saveSharpnessTestFrame(
        context: Context,
        sourceUriString: String,
        clip: Clip,
        settings: JobSettings,
        presentationTimeMs: Long
    ): Uri? = withContext(Dispatchers.IO) {
        val (outW, outH) = SharpnessMeter.outputDimensions(settings.resolution, settings.aspect)

        val absoluteSourceMs = (clip.startMs + presentationTimeMs).coerceIn(clip.startMs, clip.endMs)
        val fullResFrame = retrieveFullResolutionFrame(context, sourceUriString, absoluteSourceMs)
            ?: return@withContext null

        val srcW = fullResFrame.width
        val srcH = fullResFrame.height
        val srcPixels = IntArray(srcW * srcH)
        fullResFrame.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)

        val activeLayout = clip.layoutOverride ?: settings.layout

        val calc = layoutRects(
            layout = activeLayout,
            srcW = srcW,
            srcH = srcH,
            dstW = outW,
            dstH = outH,
            aspect = settings.aspect
        )

        val effU = SharpnessMeter.baseLayoutUpscale(activeLayout, srcW, srcH, outW, outH).coerceAtLeast(0.1f)
        val unsharpStrength = SharpnessMeter.computeUnsharpStrength(
            upscaleFactor = effU,
            sharpeningMode = settings.sharpeningMode,
            customStrengthPct = settings.sharpeningCustomPct
        )

        val outPixels = IntArray(outW * outH)
        val halfW = outW / 2

        // Render background first onto an Android Bitmap so Color/Gradient/Blur/Image match identically
        val bgBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val bgCanvas = Canvas(bgBitmap)
        drawBackgroundLayer(context, bgCanvas, fullResFrame, activeLayout, calc, outW, outH)
        bgBitmap.getPixels(outPixels, 0, outW, 0, 0, outW, outH)
        bgBitmap.recycle()

        // Composite single-resample foreground / split layers cleanly:
        // Left half (x < halfW) = Standard (Bilinear, no sharpen)
        // Right half (x >= halfW) = High (Catmull-Rom + adaptive thresholded unsharp mask)
        when (activeLayout) {
            is Layout.Canvas, is Layout.Fill, is Layout.Fit -> {
                val fg = calc.layers.firstOrNull { it.type == LayerType.FOREGROUND }
                if (fg != null) {
                    val baseSrcNorm = NormRect(
                        left = fg.srcLeft / srcW.toFloat(),
                        top = fg.srcTop / srcH.toFloat(),
                        right = fg.srcRight / srcW.toFloat(),
                        bottom = fg.srcBottom / srcH.toFloat()
                    )
                    renderRectSingleResampleComparison(
                        srcPixels = srcPixels,
                        srcW = srcW,
                        srcH = srcH,
                        dstPixels = outPixels,
                        outW = outW,
                        outH = outH,
                        halfW = halfW,
                        dstLeft = fg.dstLeft,
                        dstTop = fg.dstTop,
                        dstRight = fg.dstRight,
                        dstBottom = fg.dstBottom,
                        cornerRadiusPx = fg.cornerRadiusPx,
                        srcNorm = baseSrcNorm,
                        rotationDeg = fg.rotationDeg,
                        flipHorizontal = fg.flipHorizontal,
                        unsharpStrength = unsharpStrength
                    )
                }
            }
            is Layout.Split -> {
                val layerA = calc.layers.firstOrNull { it.type == LayerType.SPLIT_A }
                val layerB = calc.layers.firstOrNull { it.type == LayerType.SPLIT_B }
                listOfNotNull(layerA, layerB).forEach { layer ->
                    val norm = NormRect(
                        left = layer.srcLeft / srcW.toFloat(),
                        top = layer.srcTop / srcH.toFloat(),
                        right = layer.srcRight / srcW.toFloat(),
                        bottom = layer.srcBottom / srcH.toFloat()
                    )
                    renderRectSingleResampleComparison(
                        srcPixels = srcPixels,
                        srcW = srcW,
                        srcH = srcH,
                        dstPixels = outPixels,
                        outW = outW,
                        outH = outH,
                        halfW = halfW,
                        dstLeft = layer.dstLeft,
                        dstTop = layer.dstTop,
                        dstRight = layer.dstRight,
                        dstBottom = layer.dstBottom,
                        cornerRadiusPx = 0f,
                        srcNorm = norm,
                        unsharpStrength = unsharpStrength
                    )
                }
                calc.divider?.let { div ->
                    val divColor = (div.solidColor ?: 0xFF232730L).toInt()
                    val yStart = div.dstTop.toInt().coerceIn(0, outH)
                    val yEnd = div.dstBottom.toInt().coerceIn(yStart, outH)
                    val xStart = div.dstLeft.toInt().coerceIn(0, outW)
                    val xEnd = div.dstRight.toInt().coerceIn(xStart, outW)
                    for (y in yStart until yEnd) {
                        val rowOffset = y * outW
                        for (x in xStart until xEnd) {
                            outPixels[rowOffset + x] = divColor
                        }
                    }
                }
            }
        }

        fullResFrame.recycle()

        val resultBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        resultBitmap.setPixels(outPixels, 0, outW, 0, 0, outW, outH)

        val canvas = Canvas(resultBitmap)

        // Overlay captions / cards / hook title once on top
        val hasOverlay = (settings.captionSettings.enabled && (clip.words.any { !it.outsideClip } || clip.textCards.any { it.enabled })) ||
            (clip.hookTitle.enabled && clip.hookTitle.text.isNotBlank())
        if (hasOverlay) {
            val clipTimeMs = presentationTimeMs.coerceIn(0L, (clip.endMs - clip.startMs).coerceAtLeast(1L))
            val templateId = clip.captionStyleOverrides?.templateId ?: settings.captionSettings.templateId
            val template = BuiltInTemplates.getById(templateId)
            CaptionRenderer.drawCaptions(
                context = context,
                canvas = canvas,
                words = clip.words,
                template = template,
                settings = settings.captionSettings,
                timeMs = clipTimeMs,
                frameW = outW,
                frameH = outH,
                manualBreaks = clip.manualBreaks,
                overrides = clip.captionStyleOverrides ?: settings.captionStyleOverrides,
                textCards = clip.textCards,
                hookTitle = clip.hookTitle
            )
        }

        // Draw crisp center divider and HUD comparison labels
        drawComparisonOverlayHud(canvas, outW, outH, halfW, effU, unsharpStrength)

        val filename = "ClipFarm_SharpnessCompare_${System.currentTimeMillis()}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Clip Farm")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            resolver.openOutputStream(uri)?.use { stream ->
                resultBitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
        }
        resultBitmap.recycle()
        uri
    }

    private fun retrieveFullResolutionFrame(
        context: Context,
        sourceUriString: String,
        timeMs: Long
    ): Bitmap? {
        var retriever: MediaMetadataRetriever? = null
        return try {
            retriever = MediaMetadataRetriever()
            if (sourceUriString.startsWith("file://")) {
                retriever.setDataSource(Uri.parse(sourceUriString).path)
            } else {
                retriever.setDataSource(context, Uri.parse(sourceUriString))
            }
            val raw = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
            raw?.let { bmp ->
                if (bmp.config != Bitmap.Config.ARGB_8888) {
                    val converted = bmp.copy(Bitmap.Config.ARGB_8888, false)
                    bmp.recycle()
                    converted
                } else {
                    bmp
                }
            }
        } catch (e: Exception) {
            AppErrorReporter.report("SharpnessTestFrameSaver.retrieveFullResolutionFrame", e, AppErrorSeverity.WARNING, showBanner = true)
            null
        } finally {
            try {
                retriever?.release()
            } catch (e: Exception) {
                AppErrorReporter.report("SharpnessTestFrameSaver.releaseRetriever", e, AppErrorSeverity.WARNING, showBanner = false)
            }
        }
    }

    private fun drawBackgroundLayer(
        context: Context,
        canvas: Canvas,
        sourceBitmap: Bitmap,
        layout: Layout,
        calc: LayoutCalculation,
        outW: Int,
        outH: Int
    ) {
        val bg: Background = when (layout) {
            is Layout.Canvas -> layout.background
            is Layout.Fit -> layout.background
            else -> Background.None
        }
        when (bg) {
            is Background.None -> {
                canvas.drawColor(Color.BLACK)
            }
            is Background.Color -> {
                canvas.drawColor(bg.argb.toInt())
            }
            is Background.Gradient -> {
                val rad = Math.toRadians(bg.angleDeg.toDouble())
                val dx = cos(rad).toFloat() * outW * 0.5f
                val dy = sin(rad).toFloat() * outH * 0.5f
                val cx = outW * 0.5f
                val cy = outH * 0.5f
                val paint = Paint().apply {
                    shader = LinearGradient(
                        cx - dx, cy - dy, cx + dx, cy + dy,
                        bg.colorA.toInt(), bg.colorB.toInt(),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), paint)
            }
            is Background.Blur -> {
                val bgLayer = calc.layers.firstOrNull { it.type == LayerType.BACKGROUND_BLUR }
                val rot = normalizeQuarterRotation(bgLayer?.rotationDeg ?: 0)
                val flipH = bgLayer?.flipHorizontal == true
                val blurred = BackgroundStorageHelper.blurBitmap(sourceBitmap, bg.strength)
                val matrix = android.graphics.Matrix().apply {
                    if (rot != 0) postRotate(rot.toFloat())
                    if (flipH) postScale(-1f, 1f)
                }
                val oriented = if (rot != 0 || flipH) {
                    Bitmap.createBitmap(blurred, 0, 0, blurred.width, blurred.height, matrix, true)
                } else {
                    blurred
                }
                val cover = computeNormalizedCoverRect(
                    srcW = oriented.width.toFloat(),
                    srcH = oriented.height.toFloat(),
                    dstW = outW.toFloat(),
                    dstH = outH.toFloat()
                )
                val srcRect = Rect(
                    (cover.left * oriented.width).toInt().coerceIn(0, oriented.width - 1),
                    (cover.top * oriented.height).toInt().coerceIn(0, oriented.height - 1),
                    (cover.right * oriented.width).toInt().coerceIn(1, oriented.width),
                    (cover.bottom * oriented.height).toInt().coerceIn(1, oriented.height)
                )
                canvas.drawBitmap(oriented, srcRect, Rect(0, 0, outW, outH), Paint(Paint.FILTER_BITMAP_FLAG))
                if (oriented !== blurred) oriented.recycle()
                if (blurred !== sourceBitmap) blurred.recycle()
            }
            is Background.Image -> {
                var drawn = false
                try {
                    val uri = Uri.parse(bg.uriString)
                    val bmp = context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it)
                    }
                    if (bmp != null) {
                        val blurred = BackgroundStorageHelper.blurBitmap(bmp, bg.blur)
                        val cover = computeNormalizedCoverRect(
                            srcW = blurred.width.toFloat(),
                            srcH = blurred.height.toFloat(),
                            dstW = outW.toFloat(),
                            dstH = outH.toFloat()
                        )
                        val srcRect = Rect(
                            (cover.left * blurred.width).toInt().coerceIn(0, blurred.width - 1),
                            (cover.top * blurred.height).toInt().coerceIn(0, blurred.height - 1),
                            (cover.right * blurred.width).toInt().coerceIn(1, blurred.width),
                            (cover.bottom * blurred.height).toInt().coerceIn(1, blurred.height)
                        )
                        canvas.drawBitmap(blurred, srcRect, Rect(0, 0, outW, outH), Paint(Paint.FILTER_BITMAP_FLAG))
                        if (blurred !== bmp) blurred.recycle()
                        bmp.recycle()
                        drawn = true
                    }
                } catch (e: Exception) {
                    AppErrorReporter.report("SharpnessTestFrameSaver.drawBackgroundImage", e, AppErrorSeverity.WARNING, showBanner = true)
                }
                if (!drawn) {
                    AppErrorReporter.reportNotice("SharpnessTestFrameSaver.drawBackgroundImage", "Background image unavailable; using black fallback in test frame")
                    canvas.drawColor(Color.BLACK)
                }
            }
        }
    }

    private fun renderRectSingleResampleComparison(
        srcPixels: IntArray,
        srcW: Int,
        srcH: Int,
        dstPixels: IntArray,
        outW: Int,
        outH: Int,
        halfW: Int,
        dstLeft: Float,
        dstTop: Float,
        dstRight: Float,
        dstBottom: Float,
        cornerRadiusPx: Float,
        srcNorm: NormRect,
        unsharpStrength: Float,
        rotationDeg: Int = 0,
        flipHorizontal: Boolean = false
    ) {
        val x0 = dstLeft.toInt().coerceIn(0, outW)
        val x1 = dstRight.toInt().coerceIn(x0, outW)
        val y0 = dstTop.toInt().coerceIn(0, outH)
        val y1 = dstBottom.toInt().coerceIn(y0, outH)
        val dstWSpan = (dstRight - dstLeft).coerceAtLeast(1f)
        val dstHSpan = (dstBottom - dstTop).coerceAtLeast(1f)

        val uStart = srcNorm.left * (srcW - 1).coerceAtLeast(1)
        val uSpan = (srcNorm.right - srcNorm.left) * (srcW - 1).coerceAtLeast(1)
        val vStart = srcNorm.top * (srcH - 1).coerceAtLeast(1)
        val vSpan = (srcNorm.bottom - srcNorm.top) * (srcH - 1).coerceAtLeast(1)
        val rotQuarter = normalizeQuarterRotation(rotationDeg) / 90

        val hasCorners = cornerRadiusPx > 0.5f

        for (y in y0 until y1) {
            val ty = (y + 0.5f - dstTop) / dstHSpan
            val rowOffset = y * outW

            for (x in x0 until x1) {
                if (hasCorners && !isInsideRoundedRectPx(
                        x + 0.5f, y + 0.5f,
                        dstLeft, dstTop, dstRight, dstBottom,
                        cornerRadiusPx
                    )
                ) {
                    continue
                }
                val rawTx = (x + 0.5f - dstLeft) / dstWSpan
                val fx = if (flipHorizontal) 1f - rawTx else rawTx
                val fy = ty
                val srcU = when (rotQuarter) {
                    1 -> fy
                    2 -> 1f - fx
                    3 -> 1f - fy
                    else -> fx
                }
                val srcV = when (rotQuarter) {
                    1 -> 1f - fx
                    2 -> 1f - fy
                    3 -> fx
                    else -> fy
                }
                val sx = (uStart + srcU * uSpan).coerceIn(0f, (srcW - 1).toFloat())
                val sy = (vStart + srcV * vSpan).coerceIn(0f, (srcH - 1).toFloat())

                dstPixels[rowOffset + x] = if (x < halfW) {
                    sampleBilinear(srcPixels, srcW, srcH, sx, sy)
                } else {
                    sampleCatmullRomWithUnsharp(srcPixels, srcW, srcH, sx, sy, unsharpStrength)
                }
            }
        }
    }

    private fun isInsideRoundedRectPx(
        px: Float,
        py: Float,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float
    ): Boolean {
        if (px < left || px > right || py < top || py > bottom) return false
        val dx = maxOf(left + radius - px, px - (right - radius))
        val dy = maxOf(top + radius - py, py - (bottom - radius))
        if (dx > 0f && dy > 0f) {
            return (dx * dx + dy * dy) <= (radius * radius)
        }
        return true
    }

    private fun sampleBilinear(
        pixels: IntArray,
        w: Int,
        h: Int,
        x: Float,
        y: Float
    ): Int {
        val x0 = floor(x).toInt().coerceIn(0, w - 1)
        val y0 = floor(y).toInt().coerceIn(0, h - 1)
        val x1 = (x0 + 1).coerceAtMost(w - 1)
        val y1 = (y0 + 1).coerceAtMost(h - 1)
        val fx = x - x0
        val fy = y - y0

        val c00 = pixels[y0 * w + x0]
        val c10 = pixels[y0 * w + x1]
        val c01 = pixels[y1 * w + x0]
        val c11 = pixels[y1 * w + x1]

        val w00 = (1f - fx) * (1f - fy)
        val w10 = fx * (1f - fy)
        val w01 = (1f - fx) * fy
        val w11 = fx * fy

        val r = (Color.red(c00) * w00 + Color.red(c10) * w10 + Color.red(c01) * w01 + Color.red(c11) * w11).roundToInt().coerceIn(0, 255)
        val g = (Color.green(c00) * w00 + Color.green(c10) * w10 + Color.green(c01) * w01 + Color.green(c11) * w11).roundToInt().coerceIn(0, 255)
        val b = (Color.blue(c00) * w00 + Color.blue(c10) * w10 + Color.blue(c01) * w01 + Color.blue(c11) * w11).roundToInt().coerceIn(0, 255)
        return Color.argb(255, r, g, b)
    }

    private fun cubicCatmullWeights(t: Float): FloatArray {
        val t2 = t * t
        val t3 = t2 * t
        return floatArrayOf(
            -0.5f * t + t2 - 0.5f * t3,
            1.0f - 2.5f * t2 + 1.5f * t3,
            0.5f * t + 2.0f * t2 - 1.5f * t3,
            -0.5f * t2 + 0.5f * t3
        )
    }

    private fun sampleCatmullRomRgb(
        pixels: IntArray,
        w: Int,
        h: Int,
        x: Float,
        y: Float
    ): FloatArray {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = x - ix
        val fy = y - iy

        val wx = cubicCatmullWeights(fx)
        val wy = cubicCatmullWeights(fy)

        var r = 0f
        var g = 0f
        var b = 0f

        for (m in -1..2) {
            val cy = (iy + m).coerceIn(0, h - 1)
            val rowOffset = cy * w
            val wyVal = wy[m + 1]
            var rowR = 0f
            var rowG = 0f
            var rowB = 0f
            for (n in -1..2) {
                val cx = (ix + n).coerceIn(0, w - 1)
                val c = pixels[rowOffset + cx]
                val wxVal = wx[n + 1]
                rowR += (Color.red(c) / 255f) * wxVal
                rowG += (Color.green(c) / 255f) * wxVal
                rowB += (Color.blue(c) / 255f) * wxVal
            }
            r += rowR * wyVal
            g += rowG * wyVal
            b += rowB * wyVal
        }
        return floatArrayOf(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    private fun sampleCatmullRomWithUnsharp(
        pixels: IntArray,
        w: Int,
        h: Int,
        x: Float,
        y: Float,
        strength: Float
    ): Int {
        val center = sampleCatmullRomRgb(pixels, w, h, x, y)
        if (strength <= 0.005f) {
            return Color.argb(
                255,
                (center[0] * 255f).roundToInt().coerceIn(0, 255),
                (center[1] * 255f).roundToInt().coerceIn(0, 255),
                (center[2] * 255f).roundToInt().coerceIn(0, 255)
            )
        }

        // Cross-tap blur kernel in source texel space + thresholded & clamped halo guard
        val nUp = sampleCatmullRomRgb(pixels, w, h, x, (y - 1f).coerceAtLeast(0f))
        val nDn = sampleCatmullRomRgb(pixels, w, h, x, (y + 1f).coerceAtMost(h - 1f))
        val nLt = sampleCatmullRomRgb(pixels, w, h, (x - 1f).coerceAtLeast(0f), y)
        val nRt = sampleCatmullRomRgb(pixels, w, h, (x + 1f).coerceAtMost(w - 1f), y)

        val out = FloatArray(3)
        val noiseThreshold = 0.02f
        for (i in 0..2) {
            val blur = (nUp[i] + nDn[i] + nLt[i] + nRt[i]) * 0.25f
            val detail = center[i] - blur
            val gatedDetail = if (abs(detail) > noiseThreshold) {
                (detail * strength).coerceIn(-0.12f, 0.12f)
            } else {
                0f
            }
            out[i] = (center[i] + gatedDetail).coerceIn(0f, 1f)
        }

        return Color.argb(
            255,
            (out[0] * 255f).roundToInt().coerceIn(0, 255),
            (out[1] * 255f).roundToInt().coerceIn(0, 255),
            (out[2] * 255f).roundToInt().coerceIn(0, 255)
        )
    }

    private fun drawComparisonOverlayHud(
        canvas: Canvas,
        outW: Int,
        outH: Int,
        halfW: Int,
        upscale: Float,
        unsharpStrength: Float
    ) {
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5BE49B")
            strokeWidth = (outW / 270f).coerceAtLeast(3f)
        }
        canvas.drawLine(halfW.toFloat(), 0f, halfW.toFloat(), outH.toFloat(), dividerPaint)

        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 13, 14, 17)
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = (outW * 0.028f).coerceAtLeast(24f)
            isFakeBoldText = true
        }
        val accentTextPaint = Paint(textPaint).apply {
            color = Color.parseColor("#5BE49B")
        }

        val padY = outH * 0.055f
        val leftLabel = "STANDARD · Bilinear"
        val rightLabel = "HIGH · Catmull-Rom + ${(unsharpStrength * 100).roundToInt()}% Sharp (${SharpnessMeter.formatUpscaleNumber(upscale)})"

        val leftW = textPaint.measureText(leftLabel)
        canvas.drawRoundRect(
            RectF(24f, padY - 34f, 52f + leftW, padY + 14f),
            14f, 14f, pillPaint
        )
        canvas.drawText(leftLabel, 38f, padY, textPaint)

        val rightW = accentTextPaint.measureText(rightLabel)
        val rightX = (halfW + 24f).coerceAtMost(outW - rightW - 32f)
        canvas.drawRoundRect(
            RectF(rightX - 14f, padY - 34f, rightX + rightW + 14f, padY + 14f),
            14f, 14f, pillPaint
        )
        canvas.drawText(rightLabel, rightX, padY, accentTextPaint)
    }
}
