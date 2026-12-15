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
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity

/**
 * Shared Media3 GlEffect applying adjustable fade-in from black and/or fade-out to black
 * in the exact single render pass (used in Transformer export and video rendering).
 * Zero per-frame allocations.
 */
@OptIn(UnstableApi::class)
class FadeVideoEffect(
    private val clipDurationMs: Long,
    val fadeInSec: Float = 0f,
    val fadeOutSec: Float = 0f
) : GlEffect {

    constructor(
        clipDurationMs: Long,
        fadeInBlack: Boolean,
        fadeOutBlack: Boolean,
        fadeDurationMs: Long = 300L
    ) : this(
        clipDurationMs = clipDurationMs,
        fadeInSec = if (fadeInBlack) fadeDurationMs / 1000f else 0f,
        fadeOutSec = if (fadeOutBlack) fadeDurationMs / 1000f else 0f
    )

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return FadeVideoShaderProgram(
            useHdr = useHdr,
            clipDurationMs = clipDurationMs.coerceAtLeast(1L),
            fadeInMs = (fadeInSec * 1000f).toLong().coerceAtLeast(0L),
            fadeOutMs = (fadeOutSec * 1000f).toLong().coerceAtLeast(0L)
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return fadeInSec <= 0f && fadeOutSec <= 0f
    }

    companion object {
        fun fadeBrightnessAt(
            timeMs: Long,
            clipDurationMs: Long,
            fadeInSec: Float,
            fadeOutSec: Float
        ): Float {
            val fadeInMs = (fadeInSec * 1000f).toLong()
            val fadeOutMs = (fadeOutSec * 1000f).toLong()
            return fadeBrightnessAtMs(timeMs, clipDurationMs, fadeInMs, fadeOutMs)
        }

        /**
         * Pure shared math computing video brightness multiplier [0f..1f] at [timeMs] within [clipDurationMs].
         */
        fun fadeBrightnessAt(
            timeMs: Long,
            clipDurationMs: Long,
            fadeInBlack: Boolean,
            fadeOutBlack: Boolean,
            fadeDurationMs: Long = 300L
        ): Float {
            val fadeInMs = if (fadeInBlack) fadeDurationMs else 0L
            val fadeOutMs = if (fadeOutBlack) fadeDurationMs else 0L
            return fadeBrightnessAtMs(timeMs, clipDurationMs, fadeInMs, fadeOutMs)
        }

        fun fadeBrightnessAtMs(
            timeMs: Long,
            clipDurationMs: Long,
            fadeInMs: Long,
            fadeOutMs: Long
        ): Float {
            if (fadeInMs <= 0L && fadeOutMs <= 0L) return 1.0f
            val safeDur = clipDurationMs.coerceAtLeast(1L)
            var gain = 1.0f
            if (fadeInMs > 0L && timeMs < fadeInMs) {
                val clampedFadeIn = minOf(fadeInMs, safeDur)
                gain = (timeMs.coerceAtLeast(0L).toFloat() / clampedFadeIn.toFloat()).coerceIn(0f, 1f)
            }
            if (fadeOutMs > 0L) {
                val clampedFadeOut = minOf(fadeOutMs, safeDur)
                val remaining = (safeDur - timeMs).coerceAtLeast(0L)
                if (remaining < clampedFadeOut) {
                    val outGain = (remaining.toFloat() / clampedFadeOut.toFloat()).coerceIn(0f, 1f)
                    gain = minOf(gain, outGain)
                }
            }
            return gain
        }
    }
}

@OptIn(UnstableApi::class)
private class FadeVideoShaderProgram(
    useHdr: Boolean,
    private val clipDurationMs: Long,
    private val fadeInMs: Long,
    private val fadeOutMs: Long
) : SingleFrameGlShaderProgram(useHdr) {

    private val glProgram: GlProgram
    private var width: Int = 1080
    private var height: Int = 1920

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
            uniform float uFadeGain;
            varying vec2 vTexCoord;
            void main() {
                vec4 col = texture2D(uTexture, vTexCoord);
                gl_FragColor = vec4(col.rgb * uFadeGain, col.a);
            }
        """.trimIndent()

        glProgram = GlProgram(vertexShader, fragmentShader)
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        width = inputWidth
        height = inputHeight
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val timeMs = presentationTimeUs / 1000L
        val gain = FadeVideoEffect.fadeBrightnessAtMs(
            timeMs = timeMs,
            clipDurationMs = clipDurationMs,
            fadeInMs = fadeInMs,
            fadeOutMs = fadeOutMs
        )

        glProgram.use()
        glProgram.setSamplerTexIdUniform("uTexture", inputTexId, 0)
        glProgram.setFloatUniform("uFadeGain", gain)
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
            AppErrorReporter.report("FadeVideoEffect.release", e, AppErrorSeverity.WARNING, showBanner = false)
        }
    }
}
