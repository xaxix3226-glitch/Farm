package com.example.export

import com.example.domain.model.ExportDiagnosticSample
import java.util.Locale

/**
 * Per-render diagnostics recorder populated by [LayoutShaderProgram] on the first frame
 * and every 60th rendered frame.
 */
class ExportDiagnostics {

    private val samples = mutableListOf<ExportDiagnosticSample>()
    private var frameCounter: Long = 0L

    @Synchronized
    fun nextFrameIndex(): Long {
        val current = frameCounter
        frameCounter = current + 1L
        return current
    }

    @Synchronized
    fun recordFrame(
        frameIndex: Long,
        inputW: Int,
        inputH: Int,
        outputW: Int,
        outputH: Int,
        layoutType: String,
        layoutMode: String,
        uMode: Int,
        uSrcRect: FloatArray?,
        uFgDstRect: FloatArray?,
        uBgSrcRect: FloatArray?,
        zoomScale: Float,
        zoomFocusX: Float,
        zoomFocusY: Float,
        sharpenStrength: Float,
        scalerQuality: String,
        presentationTimeUs: Long
    ): ExportDiagnosticSample {
        val sample = ExportDiagnosticSample(
            frameIndex = frameIndex,
            inputW = inputW,
            inputH = inputH,
            outputW = outputW,
            outputH = outputH,
            layoutType = layoutType,
            layoutMode = layoutMode,
            uMode = uMode,
            uSrcRect = formatRect(uSrcRect),
            uFgDstRect = formatRect(uFgDstRect),
            uBgSrcRect = formatRect(uBgSrcRect),
            zoomScale = zoomScale,
            zoomFocusX = zoomFocusX,
            zoomFocusY = zoomFocusY,
            sharpenStrength = sharpenStrength,
            scalerQuality = scalerQuality,
            presentationTimeUs = presentationTimeUs
        )
        samples.add(sample)
        return sample
    }

    @Synchronized
    fun lastSamples(count: Int = 5): List<ExportDiagnosticSample> {
        return if (count <= 0) emptyList() else samples.takeLast(count)
    }

    @Synchronized
    fun allSamples(): List<ExportDiagnosticSample> = samples.toList()

    companion object {
        fun formatRect(rect: FloatArray?): String {
            if (rect == null || rect.size < 4) return "none"
            return String.format(
                Locale.US,
                "[%.3f, %.3f, %.3f, %.3f]",
                rect[0],
                rect[1],
                rect[2],
                rect[3]
            )
        }

        fun formatSampleLog(sample: ExportDiagnosticSample): String {
            return String.format(
                Locale.US,
                "frame=#%d ptsUs=%d in=%dx%d out=%dx%d layout=%s/%s uMode=%d uSrcRect=%s uFgDstRect=%s uBgSrcRect=%s zoom=(scale=%.2f focus=%.2f,%.2f) sharpen=%.3f scaler=%s",
                sample.frameIndex,
                sample.presentationTimeUs,
                sample.inputW,
                sample.inputH,
                sample.outputW,
                sample.outputH,
                sample.layoutType,
                sample.layoutMode,
                sample.uMode,
                sample.uSrcRect,
                sample.uFgDstRect,
                sample.uBgSrcRect,
                sample.zoomScale,
                sample.zoomFocusX,
                sample.zoomFocusY,
                sample.sharpenStrength,
                sample.scalerQuality
            )
        }
    }
}
