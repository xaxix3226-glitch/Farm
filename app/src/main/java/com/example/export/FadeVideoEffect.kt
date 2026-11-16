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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Shared Media3 GlEffect applying 0.3s fade-in from black and/or 0.3s fade-out to black
 * in the exact single render pass (used in both preview and Transformer export).
 * Zero per-frame allocations.
 */
@OptIn(UnstableApi::class)
class FadeVideoEffect(
    private val clipDurationMs: Long,
    private val fadeInBlack: Boolean,
    private val fadeOutBlack: Boolean,
    private val fadeDurationMs: Long = 300L
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return FadeVideoShaderProgram(
            useHdr = useHdr,
            clipDurationMs = clipDurationMs.coerceAtLeast(1L),
            fadeInBlack = fadeInBlack,
            fadeOutBlack = fadeOutBlack,
            fadeDurationMs = fadeDurationMs.coerceAtLeast(1L)
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return !fadeInBlack && !fadeOutBlack
    }

    companion object {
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
            if (!fadeInBlack && !fadeOutBlack) return 1.0f
            val safeDur = clipDurationMs.coerceAtLeast(1L)
            val fadeDur = fadeDurationMs.coerceIn(1L, safeDur)
            var gain = 1.0f
            if (fadeInBlack && timeMs < fadeDur) {
                gain = (timeMs.coerceAtLeast(0L).toFloat() / fadeDur.toFloat()).coerceIn(0f, 1f)
            }
            if (fadeOutBlack) {
                val remaining = (safeDur - timeMs).coerceAtLeast(0L)
                if (remaining < fadeDur) {
                    val outGain = (remaining.toFloat() / fadeDur.toFloat()).coerceIn(0f, 1f)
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
    private val fadeInBlack: Boolean,
    private val fadeOutBlack: Boolean,
    private val fadeDurationMs: Long
) : SingleFrameGlShaderProgram(useHdr) {

    private val glProgram: GlProgram
    private var width: Int = 1080
    private var height: Int = 1920

    private val vertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(4 * 2 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(-1.0f, -1.0f, 1.0f, -1.0f, -1.0f, 1.0f, 1.0f, 1.0f))
            position(0)
        }

    private val texCoordBuffer: FloatBuffer = ByteBuffer.allocateDirect(4 * 2 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(0.0f, 0.0f, 1.0f, 0.0f, 0.0f, 1.0f, 1.0f, 1.0f))
            position(0)
        }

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
        val gain = FadeVideoEffect.fadeBrightnessAt(
            timeMs = timeMs,
            clipDurationMs = clipDurationMs,
            fadeInBlack = fadeInBlack,
            fadeOutBlack = fadeOutBlack,
            fadeDurationMs = fadeDurationMs
        )

        glProgram.use()
        glProgram.setSamplerTexIdUniform("uTexture", inputTexId, 0)
        glProgram.setFloatUniform("uFadeGain", gain)

        val aFramePosition = glProgram.getAttributeArrayLocationAndEnable("aFramePosition")
        val aTexCoords = glProgram.getAttributeArrayLocationAndEnable("aTexCoords")

        vertexBuffer.position(0)
        GLES20.glVertexAttribPointer(aFramePosition, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)

        texCoordBuffer.position(0)
        GLES20.glVertexAttribPointer(aTexCoords, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (_: Exception) {}
    }
}
