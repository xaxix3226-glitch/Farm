package com.example.export

import android.content.Context
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.SingleFrameGlShaderProgram
import com.example.domain.model.FLASH_DURATION_SEC
import com.example.domain.model.FLASH_HOLD_RATIO
import com.example.domain.model.FLASH_MAX_DURATION_SEC
import com.example.domain.model.FLASH_MAX_INTENSITY
import com.example.domain.model.FLASH_MIN_DURATION_SEC
import com.example.domain.model.FLASH_MIN_INTENSITY
import com.example.domain.model.FLASH_RISE_RATIO
import com.example.domain.model.HookFlash
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlin.math.roundToLong

/**
 * Shared Media3 GPU GlEffect rendering Hook Flash blocks as a solid color layer over video pixels only.
 * Hook text, captions, and overlays are drawn above/after this pass and are never tinted by it.
 * Zero per-frame allocations.
 */
@OptIn(UnstableApi::class)
class FlashVideoEffect(
    private val flashesProvider: () -> List<HookFlash>,
    private val previewTimeMsProvider: (() -> Long)? = null,
    private val isStaticEmpty: Boolean = false
) : GlEffect {

    constructor(flashes: List<HookFlash>) : this(
        flashesProvider = { flashes },
        previewTimeMsProvider = null,
        isStaticEmpty = flashes.isEmpty()
    )

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return FlashVideoShaderProgram(
            useHdr = useHdr,
            flashesProvider = flashesProvider,
            previewTimeMsProvider = previewTimeMsProvider
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = isStaticEmpty

    companion object {
        const val TOTAL_DURATION_MS: Long = 600L
        const val RISE_DURATION_MS: Long = 80L
        const val HOLD_DURATION_MS: Long = 120L
        const val FALL_DURATION_MS: Long = 400L
        const val HOLD_END_MS: Long = RISE_DURATION_MS + HOLD_DURATION_MS
        const val END_ACTIVE_MS: Long = HOLD_END_MS + FALL_DURATION_MS

        /**
         * Pure shared envelope & overlap math used by both Compose preview and GPU export.
         * Returns Pair(colorArgb, alpha) for the strongest active flash at [timeMs],
         * or (0L, 0f) when no flash is active.
         */
        fun flashOverlayAt(timeMs: Long, flashes: List<HookFlash>): Pair<Long, Float> {
            if (flashes.isEmpty() || timeMs < 0L) return 0L to 0f
            var bestAlpha = 0f
            var bestColor = 0L
            for (i in flashes.indices) {
                val flash = flashes[i]
                val alpha = singleFlashAlphaAt(timeMs, flash)
                if (alpha > bestAlpha) {
                    bestAlpha = alpha
                    bestColor = flash.colorArgb
                }
            }
            return if (bestAlpha > 0f) bestColor to bestAlpha else 0L to 0f
        }

        fun resolvedDurationSec(flash: HookFlash): Float {
            return if (flash.durationSec.isFinite()) {
                flash.durationSec.coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
            } else {
                FLASH_DURATION_SEC
            }
        }

        fun resolvedDurationMs(flash: HookFlash): Long {
            return (resolvedDurationSec(flash) * 1000f).roundToLong().coerceAtLeast(1L)
        }

        fun singleFlashAlphaAt(timeMs: Long, flash: HookFlash): Float {
            if (!flash.startSec.isFinite() || !flash.intensity.isFinite()) return 0f
            val totalMs = resolvedDurationMs(flash)
            val riseMs = (totalMs * FLASH_RISE_RATIO).roundToLong().coerceAtLeast(1L)
            val holdMs = (totalMs * FLASH_HOLD_RATIO).roundToLong().coerceAtLeast(0L)
            val holdEndMs = (riseMs + holdMs).coerceAtMost(totalMs)
            val fallMs = (totalMs - holdEndMs).coerceAtLeast(1L)

            val startMs = (flash.startSec.coerceAtLeast(0f) * 1000f).roundToLong()
            val dtMs = timeMs - startMs
            if (dtMs < 0L || dtMs >= totalMs) return 0f
            val peak = flash.intensity.coerceIn(FLASH_MIN_INTENSITY, FLASH_MAX_INTENSITY)
            if (peak <= 0f) return 0f
            return when {
                dtMs < riseMs -> (dtMs.toFloat() / riseMs.toFloat()) * peak
                dtMs < holdEndMs -> peak
                dtMs < totalMs -> {
                    val t = ((dtMs - holdEndMs).toFloat() / fallMs.toFloat()).coerceIn(0f, 1f)
                    val inv = 1f - t
                    peak * inv * inv
                }
                else -> 0f
            }.coerceIn(0f, peak)
        }
    }
}

@OptIn(UnstableApi::class)
private class FlashVideoShaderProgram(
    useHdr: Boolean,
    private val flashesProvider: () -> List<HookFlash>,
    private val previewTimeMsProvider: (() -> Long)?
) : SingleFrameGlShaderProgram(useHdr) {

    private val glProgram: GlProgram

    private val vertexCoords4d = floatArrayOf(
        -1.0f, -1.0f, 0.0f, 1.0f,
         1.0f, -1.0f, 0.0f, 1.0f,
        -1.0f,  1.0f, 0.0f, 1.0f,
         1.0f,  1.0f, 0.0f, 1.0f
    )

    private val texCoords4d = floatArrayOf(
        0.0f, 0.0f, 0.0f, 1.0f,
        1.0f, 0.0f, 0.0f, 1.0f,
        0.0f, 1.0f, 0.0f, 1.0f,
        1.0f, 1.0f, 0.0f, 1.0f
    )

    init {
        val vertexShader = """
            attribute vec4 aFramePosition;
            attribute vec4 aTexCoords;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aFramePosition;
                vTexCoord = aTexCoords.xy;
            }
        """.trimIndent()

        val fragmentShader = """
            precision mediump float;
            uniform sampler2D uTexture;
            uniform float uFlashR;
            uniform float uFlashG;
            uniform float uFlashB;
            uniform float uFlashAlpha;
            varying vec2 vTexCoord;
            void main() {
                vec4 col = texture2D(uTexture, vTexCoord);
                vec3 flashCol = vec3(uFlashR, uFlashG, uFlashB);
                gl_FragColor = vec4(mix(col.rgb, flashCol, clamp(uFlashAlpha, 0.0, 1.0)), col.a);
            }
        """.trimIndent()

        glProgram = GlProgram(vertexShader, fragmentShader)
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val timeMs = previewTimeMsProvider?.invoke() ?: (presentationTimeUs / 1000L)
        val flashes = flashesProvider.invoke()
        val (colorArgb, alpha) = FlashVideoEffect.flashOverlayAt(timeMs, flashes)

        val r = if (alpha > 0f) ((colorArgb shr 16) and 0xFFL).toFloat() / 255f else 0f
        val g = if (alpha > 0f) ((colorArgb shr 8) and 0xFFL).toFloat() / 255f else 0f
        val b = if (alpha > 0f) (colorArgb and 0xFFL).toFloat() / 255f else 0f

        glProgram.use()
        glProgram.setSamplerTexIdUniform("uTexture", inputTexId, 0)
        glProgram.setFloatUniform("uFlashR", r)
        glProgram.setFloatUniform("uFlashG", g)
        glProgram.setFloatUniform("uFlashB", b)
        glProgram.setFloatUniform("uFlashAlpha", alpha)
        glProgram.setBufferAttribute("aFramePosition", vertexCoords4d, 4)
        glProgram.setBufferAttribute("aTexCoords", texCoords4d, 4)
        glProgram.bindAttributesAndUniforms()

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (e: Exception) {
            AppErrorReporter.report("FlashVideoEffect.release", e, AppErrorSeverity.WARNING, showBanner = false)
        }
    }
}
