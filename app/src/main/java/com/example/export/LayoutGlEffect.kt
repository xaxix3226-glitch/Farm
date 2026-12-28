package com.example.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.SingleFrameGlShaderProgram
import com.example.domain.layout.SharpnessMeter
import com.example.domain.layout.ShotFramingMath
import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.Layout
import com.example.domain.model.PauseCutEdit
import com.example.domain.model.ScalerQuality
import com.example.domain.model.SharpeningMode
import com.example.domain.model.ShotFramingPlan
import com.example.domain.model.SplitSecondSourceMode
import com.example.domain.transcription.PauseDetector
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.LayerType
import com.example.util.layoutRects
import kotlin.math.cos
import kotlin.math.sin

@OptIn(UnstableApi::class)
class LayoutGlEffect(
    private val layout: Layout,
    private val outputWidth: Int,
    private val outputHeight: Int,
    private val aspect: AspectRatio = AspectRatio.fromDimensions(outputWidth, outputHeight),
    private val scalerQuality: ScalerQuality = ScalerQuality.HIGH,
    private val sharpeningMode: SharpeningMode = SharpeningMode.AUTO,
    private val sharpeningCustomPct: Float = 100f,
    private val onFallback: ((String) -> Unit)? = null,
    private val onInputConfigured: ((Int, Int) -> Unit)? = null,
    private val diagnostics: ExportDiagnostics = ExportDiagnostics(),
    private val onFrameRenderedUs: ((Long) -> Unit)? = null,
    private val shotPlan: ShotFramingPlan? = null,
    private val clipStartMs: Long = 0L,
    private val clipDurationMs: Long = 0L,
    private val pauseCuts: List<PauseCutEdit> = emptyList(),
    private val sourceUriString: String = "",
    private val sourceDurationMs: Long = 0L
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return try {
            LayoutShaderProgram(
                context = context,
                useHdr = useHdr,
                layout = layout,
                outputWidth = outputWidth,
                outputHeight = outputHeight,
                aspect = aspect,
                scalerQuality = scalerQuality,
                sharpeningMode = sharpeningMode,
                sharpeningCustomPct = sharpeningCustomPct,
                onFallback = onFallback,
                onInputConfigured = onInputConfigured,
                diagnostics = diagnostics,
                onFrameRenderedUs = onFrameRenderedUs,
                shotPlan = shotPlan,
                clipStartMs = clipStartMs,
                clipDurationMs = clipDurationMs,
                pauseCuts = pauseCuts,
                sourceUriString = sourceUriString,
                sourceDurationMs = sourceDurationMs
            )
        } catch (e: Throwable) {
            val message = "Export framing failed: ${e.message ?: e::class.java.simpleName}"
            Log.e("LayoutGlEffect", message, e)
            AppErrorReporter.report("LayoutGlEffect.toGlShaderProgram", e, message, AppErrorSeverity.ERROR, showBanner = true)
            onFallback?.invoke(message)
            throw IllegalStateException(message, e)
        }
    }
}

@OptIn(UnstableApi::class)
private class LayoutShaderProgram(
    private val context: Context,
    useHdr: Boolean,
    private var layout: Layout,
    private val outputWidth: Int,
    private val outputHeight: Int,
    private val aspect: AspectRatio,
    private val scalerQuality: ScalerQuality,
    private val sharpeningMode: SharpeningMode,
    private val sharpeningCustomPct: Float,
    private val onFallback: ((String) -> Unit)?,
    private val onInputConfigured: ((Int, Int) -> Unit)?,
    private val diagnostics: ExportDiagnostics,
    private val onFrameRenderedUs: ((Long) -> Unit)?,
    private val shotPlan: ShotFramingPlan?,
    private val clipStartMs: Long,
    private val clipDurationMs: Long,
    private val pauseCuts: List<PauseCutEdit>,
    private val sourceUriString: String,
    private val sourceDurationMs: Long
) : SingleFrameGlShaderProgram(useHdr) {

    private val glProgram: GlProgram
    private var inputW: Int = 1920
    private var inputH: Int = 1080
    private var bgImageTextureId: Int = 0
    private var bgImageW: Int = 1080
    private var bgImageH: Int = 1920
    private var dummyTextureId: Int = 0
    private var lastBgImageUri: String? = null
    private var secondaryReader: SecondaryVideoFrameReader? = null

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
            precision highp float;
            uniform sampler2D uTexture;
            uniform sampler2D uBgImageTexture;
            uniform sampler2D uSecondaryTexture;
            uniform int uSplitUseSecondaryA;
            uniform int uSplitUseSecondaryB;
            uniform int uMode; // 0=Fill, 1=Fit-Solid, 2=Fit-Blur, 3=Split, 4=Fit-Gradient, 5=Fit-Image, 6=Fit-None
            uniform vec2 uSrcSize; // full decoded frame dimensions
            uniform vec2 uDstSize; // output dimensions
            uniform vec4 uSrcRect; // composed (crop + cover) normalized rect
            uniform vec4 uBgSrcRect; // background blur cover normalized visual rect
            uniform vec4 uBgImgRect; // background image cover normalized rect
            uniform vec4 uFgDstRect; // foreground window normalized rect (may extend outside 0..1 when zoomed)
            uniform float uCornerRadius; // in destination pixels
            uniform int uRotQuarter; // 0, 1, 2, 3 quarter turns clockwise
            uniform int uFlipH; // 0 or 1 horizontal flip in visual space
            uniform vec4 uSolidColor;
            uniform float uBlurStrength; // 0.0..1.0
            uniform vec4 uGradientStart;
            uniform vec4 uGradientEnd;
            uniform vec2 uGradientDir;
            uniform vec4 uSplitADstRect;
            uniform vec4 uSplitBDstRect;
            uniform vec4 uSplitASrcRect;
            uniform vec4 uSplitBSrcRect;
            uniform vec4 uDividerRect;
            uniform vec4 uDividerColor;
            uniform int uScalerQuality; // 1=High (Catmull-Rom + adaptive unsharp), 0=Standard (bilinear)
            uniform float uSharpenStrength; // 0.0..0.50
            varying vec2 vTexCoord;

            vec2 clampSrcUv(vec2 uv) {
                vec2 halfTexel = 0.5 / max(uSrcSize, vec2(1.0));
                return clamp(uv, halfTexel, vec2(1.0) - halfTexel);
            }

            vec2 applyFlipAndRotate(vec2 uv, int flipH, int rotQuarter) {
                vec2 p = uv;
                if (flipH == 1) {
                    p.x = 1.0 - p.x;
                }
                if (rotQuarter == 1) {
                    return vec2(p.y, 1.0 - p.x);
                } else if (rotQuarter == 2) {
                    return vec2(1.0 - p.x, 1.0 - p.y);
                } else if (rotQuarter == 3) {
                    return vec2(1.0 - p.y, p.x);
                }
                return p;
            }

            vec4 catmullWeights(float f) {
                float f2 = f * f;
                float f3 = f2 * f;
                return vec4(
                    -0.5 * f + f2 - 0.5 * f3,
                    1.0 - 2.5 * f2 + 1.5 * f3,
                    0.5 * f + 2.0 * f2 - 1.5 * f3,
                    -0.5 * f2 + 0.5 * f3
                );
            }

            vec4 sampleCatmullRom(vec2 uv) {
                vec2 texSize = max(uSrcSize, vec2(1.0));
                vec2 invTexSize = 1.0 / texSize;
                vec2 texCoord = clampSrcUv(uv) * texSize - 0.5;
                vec2 baseCoord = floor(texCoord);
                vec2 f = texCoord - baseCoord;

                vec4 wx = catmullWeights(f.x);
                vec4 wy = catmullWeights(f.y);

                vec4 sum = vec4(0.0);
                for (int m = -1; m <= 2; m++) {
                    float yCoord = clamp((baseCoord.y + float(m) + 0.5) * invTexSize.y, 0.5 * invTexSize.y, 1.0 - 0.5 * invTexSize.y);
                    vec4 rowSum = vec4(0.0);
                    float w0 = wx.x;
                    float w1 = wx.y;
                    float w2 = wx.z;
                    float w3 = wx.w;
                    float x0 = clamp((baseCoord.x - 1.0 + 0.5) * invTexSize.x, 0.5 * invTexSize.x, 1.0 - 0.5 * invTexSize.x);
                    float x1 = clamp((baseCoord.x + 0.5) * invTexSize.x, 0.5 * invTexSize.x, 1.0 - 0.5 * invTexSize.x);
                    float x2 = clamp((baseCoord.x + 1.0 + 0.5) * invTexSize.x, 0.5 * invTexSize.x, 1.0 - 0.5 * invTexSize.x);
                    float x3 = clamp((baseCoord.x + 2.0 + 0.5) * invTexSize.x, 0.5 * invTexSize.x, 1.0 - 0.5 * invTexSize.x);
                    rowSum += texture2D(uTexture, vec2(x0, yCoord)) * w0;
                    rowSum += texture2D(uTexture, vec2(x1, yCoord)) * w1;
                    rowSum += texture2D(uTexture, vec2(x2, yCoord)) * w2;
                    rowSum += texture2D(uTexture, vec2(x3, yCoord)) * w3;

                    float wyVal = (m == -1) ? wy.x : ((m == 0) ? wy.y : ((m == 1) ? wy.z : wy.w));
                    sum += rowSum * wyVal;
                }
                return clamp(sum, 0.0, 1.0);
            }

            vec4 sampleQuality(vec2 uv) {
                vec2 clampedUv = clampSrcUv(uv);
                if (uScalerQuality == 0) {
                    return texture2D(uTexture, clampedUv);
                }
                vec4 center = sampleCatmullRom(clampedUv);
                if (uSharpenStrength <= 0.005) {
                    return center;
                }
                vec2 invTex = 1.0 / max(uSrcSize, vec2(1.0));
                vec3 nUp = texture2D(uTexture, clampSrcUv(clampedUv + vec2(0.0, -invTex.y))).rgb;
                vec3 nDn = texture2D(uTexture, clampSrcUv(clampedUv + vec2(0.0,  invTex.y))).rgb;
                vec3 nLt = texture2D(uTexture, clampSrcUv(clampedUv + vec2(-invTex.x, 0.0))).rgb;
                vec3 nRt = texture2D(uTexture, clampSrcUv(clampedUv + vec2( invTex.x, 0.0))).rgb;
                vec3 localAvg = (nUp + nDn + nLt + nRt) * 0.25;
                vec3 detail = center.rgb - localAvg;

                vec3 gate = step(vec3(0.02), abs(detail));
                vec3 boosted = clamp(detail * uSharpenStrength, vec3(-0.12), vec3(0.12)) * gate;
                return vec4(clamp(center.rgb + boosted, 0.0, 1.0), center.a);
            }

            vec4 sampleBlurred2D(sampler2D tex, vec2 baseUv, float rad, bool clampToSrc) {
                if (rad <= 0.0005) {
                    vec2 uv0 = clampToSrc ? clampSrcUv(baseUv) : clamp(baseUv, vec2(0.0), vec2(1.0));
                    return texture2D(tex, uv0);
                }
                float rIn = rad * 0.45;
                float rDiag = rad * 0.7071;
                vec4 sum = vec4(0.0);

                vec2 u0 = baseUv;
                sum += texture2D(tex, clampToSrc ? clampSrcUv(u0) : clamp(u0, vec2(0.0), vec2(1.0))) * 0.16;

                // Inner ring (4 taps, weight 0.11 each = 0.44)
                vec2 u1 = baseUv + vec2(rIn, rIn);
                vec2 u2 = baseUv + vec2(-rIn, rIn);
                vec2 u3 = baseUv + vec2(rIn, -rIn);
                vec2 u4 = baseUv + vec2(-rIn, -rIn);
                sum += texture2D(tex, clampToSrc ? clampSrcUv(u1) : clamp(u1, vec2(0.0), vec2(1.0))) * 0.11;
                sum += texture2D(tex, clampToSrc ? clampSrcUv(u2) : clamp(u2, vec2(0.0), vec2(1.0))) * 0.11;
                sum += texture2D(tex, clampToSrc ? clampSrcUv(u3) : clamp(u3, vec2(0.0), vec2(1.0))) * 0.11;
                sum += texture2D(tex, clampToSrc ? clampSrcUv(u4) : clamp(u4, vec2(0.0), vec2(1.0))) * 0.11;

                // Outer ring (8 taps, weight 0.05 each = 0.40)
                vec2 o1 = baseUv + vec2(rad, 0.0);
                vec2 o2 = baseUv + vec2(-rad, 0.0);
                vec2 o3 = baseUv + vec2(0.0, rad);
                vec2 o4 = baseUv + vec2(0.0, -rad);
                vec2 o5 = baseUv + vec2(rDiag, rDiag);
                vec2 o6 = baseUv + vec2(-rDiag, rDiag);
                vec2 o7 = baseUv + vec2(rDiag, -rDiag);
                vec2 o8 = baseUv + vec2(-rDiag, -rDiag);
                sum += texture2D(tex, clampToSrc ? clampSrcUv(o1) : clamp(o1, vec2(0.0), vec2(1.0))) * 0.05;
                sum += texture2D(tex, clampToSrc ? clampSrcUv(o2) : clamp(o2, vec2(0.0), vec2(1.0))) * 0.05;
                sum += texture2D(tex, clampToSrc ? clampSrcUv(o3) : clamp(o3, vec2(0.0), vec2(1.0))) * 0.05;
                sum += texture2D(tex, clampToSrc ? clampSrcUv(o4) : clamp(o4, vec2(0.0), vec2(1.0))) * 0.05;
                sum += texture2D(tex, clampToSrc ? clampSrcUv(o5) : clamp(o5, vec2(0.0), vec2(1.0))) * 0.05;
                sum += texture2D(tex, clampToSrc ? clampSrcUv(o6) : clamp(o6, vec2(0.0), vec2(1.0))) * 0.05;
                sum += texture2D(tex, clampToSrc ? clampSrcUv(o7) : clamp(o7, vec2(0.0), vec2(1.0))) * 0.05;
                sum += texture2D(tex, clampToSrc ? clampSrcUv(o8) : clamp(o8, vec2(0.0), vec2(1.0))) * 0.05;
                return clamp(sum, 0.0, 1.0);
            }

            bool isInsideRoundedRect(vec2 coord, vec4 rectNorm, float radiusPx, vec2 dstSize) {
                if (coord.x < rectNorm.x || coord.x > rectNorm.z ||
                    coord.y < rectNorm.y || coord.y > rectNorm.w) {
                    return false;
                }
                if (radiusPx <= 0.5) return true;

                vec2 pixelPos = coord * dstSize;
                vec2 rectMin = rectNorm.xy * dstSize;
                vec2 rectMax = rectNorm.zw * dstSize;

                vec2 d = max(rectMin + vec2(radiusPx) - pixelPos, pixelPos - (rectMax - vec2(radiusPx)));
                if (d.x > 0.0 && d.y > 0.0) {
                    return length(d) <= radiusPx;
                }
                return true;
            }

            vec4 sampleBackground() {
                if (uMode == 6) {
                    return vec4(0.0, 0.0, 0.0, 1.0);
                } else if (uMode == 1) {
                    return uSolidColor;
                } else if (uMode == 2) {
                    vec2 bgVisCoord = mix(uBgSrcRect.xy, uBgSrcRect.zw, vTexCoord);
                    vec2 bgUv = applyFlipAndRotate(bgVisCoord, uFlipH, uRotQuarter);
                    float rad = uBlurStrength * 0.045;
                    vec4 col = sampleBlurred2D(uTexture, bgUv, rad, true);
                    return vec4(col.rgb, 1.0);
                } else if (uMode == 4) {
                    float t = clamp(dot(vTexCoord - vec2(0.5, 0.5), uGradientDir) + 0.5, 0.0, 1.0);
                    return mix(uGradientStart, uGradientEnd, t);
                } else if (uMode == 5) {
                    vec2 imgCoord = mix(uBgImgRect.xy, uBgImgRect.zw, vTexCoord);
                    float rad = uBlurStrength * 0.040;
                    return sampleBlurred2D(uBgImageTexture, imgCoord, rad, false);
                }
                return vec4(0.0, 0.0, 0.0, 1.0);
            }

            void main() {
                if (uMode == 0) {
                    vec2 sampleCoord = mix(uSrcRect.xy, uSrcRect.zw, vTexCoord);
                    gl_FragColor = sampleQuality(sampleCoord);
                } else if (uMode == 1 || uMode == 2 || uMode == 4 || uMode == 5 || uMode == 6) {
                    if (isInsideRoundedRect(vTexCoord, uFgDstRect, uCornerRadius, uDstSize)) {
                        vec2 fgCoord = (vTexCoord - uFgDstRect.xy) / (uFgDstRect.zw - uFgDstRect.xy);
                        vec2 visCoord = applyFlipAndRotate(fgCoord, uFlipH, uRotQuarter);
                        vec2 sampleCoord = mix(uSrcRect.xy, uSrcRect.zw, visCoord);
                        gl_FragColor = sampleQuality(sampleCoord);
                    } else {
                        gl_FragColor = sampleBackground();
                    }
                } else if (uMode == 3) {
                    if (vTexCoord.x >= uDividerRect.x && vTexCoord.x <= uDividerRect.z &&
                        vTexCoord.y >= uDividerRect.y && vTexCoord.y <= uDividerRect.w) {
                        gl_FragColor = uDividerColor;
                    } else if (vTexCoord.x >= uSplitADstRect.x && vTexCoord.x <= uSplitADstRect.z &&
                               vTexCoord.y >= uSplitADstRect.y && vTexCoord.y <= uSplitADstRect.w) {
                        vec2 t = (vTexCoord - uSplitADstRect.xy) / (uSplitADstRect.zw - uSplitADstRect.xy);
                        vec2 sampleCoord = mix(uSplitASrcRect.xy, uSplitASrcRect.zw, t);
                        if (uSplitUseSecondaryA == 1) {
                            gl_FragColor = texture2D(uSecondaryTexture, clamp(sampleCoord, vec2(0.0), vec2(1.0)));
                        } else {
                            gl_FragColor = sampleQuality(sampleCoord);
                        }
                    } else if (vTexCoord.x >= uSplitBDstRect.x && vTexCoord.x <= uSplitBDstRect.z &&
                               vTexCoord.y >= uSplitBDstRect.y && vTexCoord.y <= uSplitBDstRect.w) {
                        vec2 t = (vTexCoord - uSplitBDstRect.xy) / (uSplitBDstRect.zw - uSplitBDstRect.xy);
                        vec2 sampleCoord = mix(uSplitBSrcRect.xy, uSplitBSrcRect.zw, t);
                        if (uSplitUseSecondaryB == 1) {
                            gl_FragColor = texture2D(uSecondaryTexture, clamp(sampleCoord, vec2(0.0), vec2(1.0)));
                        } else {
                            gl_FragColor = sampleQuality(sampleCoord);
                        }
                    } else {
                        gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    }
                } else {
                    gl_FragColor = sampleQuality(vTexCoord);
                }
            }
        """.trimIndent()

        glProgram = GlProgram(vertexShader, fragmentShader)
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        this.inputW = inputWidth.coerceAtLeast(1)
        this.inputH = inputHeight.coerceAtLeast(1)
        onInputConfigured?.invoke(this.inputW, this.inputH)
        return Size(outputWidth, outputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            renderLayout(inputTexId, presentationTimeUs)
        } catch (e: Throwable) {
            val message = "Export framing render failed: ${e.message ?: e::class.java.simpleName}"
            Log.e("LayoutGlEffect", message, e)
            AppErrorReporter.report("LayoutGlEffect.drawFrame", e, message, AppErrorSeverity.ERROR, showBanner = true)
            onFallback?.invoke(message)
            throw IllegalStateException(message, e)
        }
    }

    private fun renderLayout(inputTexId: Int, presentationTimeUs: Long) {
        glProgram.use()

        glProgram.setBufferAttribute("aFramePosition", vertexCoords4d, 4)
        glProgram.setBufferAttribute("aTexCoords", texCoords4d, 4)

        glProgram.setSamplerTexIdUniform("uTexture", inputTexId, /* texUnitIndex = */ 0)

        // Enforce linear filtering and edge clamping without mipmap minification when upscaling
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, inputTexId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val calc = layoutRects(
            layout = layout,
            srcW = inputW,
            srcH = inputH,
            dstW = outputWidth,
            dstH = outputHeight,
            aspect = aspect
        )

        val srcWFloat = inputW.toFloat().coerceAtLeast(1f)
        val srcHFloat = inputH.toFloat().coerceAtLeast(1f)
        val dstWFloat = outputWidth.toFloat().coerceAtLeast(1f)
        val dstHFloat = outputHeight.toFloat().coerceAtLeast(1f)

        glProgram.setFloatsUniform("uSrcSize", floatArrayOf(srcWFloat, srcHFloat))
        glProgram.setFloatsUniform("uDstSize", floatArrayOf(dstWFloat, dstHFloat))

        val baseU = SharpnessMeter.baseLayoutUpscale(layout, inputW, inputH, outputWidth, outputHeight)
        val effectiveU = baseU.coerceAtLeast(0.1f)
        val isHighQuality = scalerQuality == ScalerQuality.HIGH
        val sharpenStrength = if (isHighQuality) {
            SharpnessMeter.computeUnsharpStrength(
                upscaleFactor = effectiveU,
                sharpeningMode = sharpeningMode,
                customStrengthPct = sharpeningCustomPct
            )
        } else {
            0f
        }
        glProgram.setIntUniform("uScalerQuality", if (isHighQuality) 1 else 0)
        glProgram.setFloatUniform("uSharpenStrength", sharpenStrength)

        var diagLayoutType = "Fill"
        var diagLayoutMode = "Fill"
        var diagUMode = 0
        var diagUSrcRect: FloatArray? = null
        var diagUFgDstRect: FloatArray? = null
        var diagUBgSrcRect: FloatArray? = null

        glProgram.setIntUniform("uRotQuarter", 0)
        glProgram.setIntUniform("uFlipH", 0)
        glProgram.setIntUniform("uSplitUseSecondaryA", 0)
        glProgram.setIntUniform("uSplitUseSecondaryB", 0)
        glProgram.setFloatsUniform("uBgImgRect", floatArrayOf(0f, 0f, 1f, 1f))

        var resolvedSecondaryTexId = 0

        if (ShotFramingMath.isShotFramingActive(shotPlan) && clipDurationMs > 0L) {
            val editedMs = (presentationTimeUs / 1000L).coerceAtLeast(0L)
            val sourceRelMs = PauseDetector.editedRelToSourceMs(editedMs, pauseCuts)
            val shot = ShotFramingMath.activeShotAt(shotPlan, sourceRelMs, clipDurationMs)
            val split = shot.split
            if (split != null && split.isEnabled) {
                diagLayoutType = "ShotSplit"
                diagLayoutMode = "ShotSplit(${split.mode.name})"
                diagUMode = 3
                glProgram.setIntUniform("uMode", 3)
                glProgram.setFloatUniform("uCornerRadius", 0f)

                val (slot1Dst, slot2Dst, divDst) = ShotFramingMath.computeSplitDstRects(
                    mode = split.mode,
                    dstW = outputWidth,
                    dstH = outputHeight,
                    dividerPx = split.dividerPx
                )
                val slot1Aspect = (slot1Dst.width * dstWFloat) / (slot1Dst.height * dstHFloat).coerceAtLeast(1f)
                val slot2Aspect = (slot2Dst.width * dstWFloat) / (slot2Dst.height * dstHFloat).coerceAtLeast(1f)

                val useAnotherMoment = split.secondSourceMode == SplitSecondSourceMode.ANOTHER_MOMENT
                var secW = inputW
                var secH = inputH
                if (useAnotherMoment) {
                    val reader = secondaryReader ?: SecondaryVideoFrameReader(context, sourceUriString).also {
                        secondaryReader = it
                    }
                    val targetSecMs = ShotFramingMath.computeSecondaryTimestampMs(
                        clipStartMs = clipStartMs,
                        shot = shot,
                        split = split,
                        sourceRelMs = sourceRelMs,
                        pauseCuts = pauseCuts,
                        sourceDurationMs = if (sourceDurationMs > 0L) sourceDurationMs else Long.MAX_VALUE / 4L
                    )
                    resolvedSecondaryTexId = reader.getFrameTextureAtMs(targetSecMs)
                    secW = reader.width
                    secH = reader.height
                }

                val slot1Framing = if (split.swapped) split.halfB else split.halfA
                val slot2Framing = if (split.swapped) split.halfA else split.halfB
                val slot1IsSecondary = split.swapped && useAnotherMoment
                val slot2IsSecondary = !split.swapped && useAnotherMoment

                val srcRect1 = ShotFramingMath.computeSplitHalfSourceRect(
                    framing = slot1Framing,
                    srcW = if (slot1IsSecondary) secW else inputW,
                    srcH = if (slot1IsSecondary) secH else inputH,
                    halfDstAspect = slot1Aspect
                )
                val srcRect2 = ShotFramingMath.computeSplitHalfSourceRect(
                    framing = slot2Framing,
                    srcW = if (slot2IsSecondary) secW else inputW,
                    srcH = if (slot2IsSecondary) secH else inputH,
                    halfDstAspect = slot2Aspect
                )

                glProgram.setIntUniform("uSplitUseSecondaryA", if (slot1IsSecondary) 1 else 0)
                glProgram.setIntUniform("uSplitUseSecondaryB", if (slot2IsSecondary) 1 else 0)
                glProgram.setFloatsUniform("uSplitADstRect", floatArrayOf(slot1Dst.left, slot1Dst.top, slot1Dst.right, slot1Dst.bottom))
                glProgram.setFloatsUniform("uSplitBDstRect", floatArrayOf(slot2Dst.left, slot2Dst.top, slot2Dst.right, slot2Dst.bottom))
                glProgram.setFloatsUniform("uSplitASrcRect", floatArrayOf(srcRect1.left, srcRect1.top, srcRect1.right, srcRect1.bottom))
                glProgram.setFloatsUniform("uSplitBSrcRect", floatArrayOf(srcRect2.left, srcRect2.top, srcRect2.right, srcRect2.bottom))
                if (divDst != null) {
                    glProgram.setFloatsUniform("uDividerRect", floatArrayOf(divDst.left, divDst.top, divDst.right, divDst.bottom))
                    glProgram.setFloatsUniform("uDividerColor", floatArrayOf(0.14f, 0.15f, 0.18f, 1.0f))
                } else {
                    glProgram.setFloatsUniform("uDividerRect", floatArrayOf(-1f, -1f, -1f, -1f))
                }
            } else {
                val crop = ShotFramingMath.resolveInterpolatedCrop(shot, sourceRelMs)
                val srcRect = ShotFramingMath.computeCropWindowRect(
                    crop = crop,
                    srcW = inputW,
                    srcH = inputH,
                    targetAspect = ShotFramingMath.CROP_WINDOW_ASPECT
                )
                val srcArr = floatArrayOf(srcRect.left, srcRect.top, srcRect.right, srcRect.bottom)
                diagLayoutType = "ShotCrop"
                diagLayoutMode = "ShotCrop"
                diagUMode = 0
                diagUSrcRect = srcArr
                glProgram.setIntUniform("uMode", 0)
                glProgram.setFloatUniform("uCornerRadius", 0f)
                glProgram.setFloatsUniform("uSrcRect", srcArr)
            }
        } else when (val l = layout) {
            is Layout.Canvas -> {
                val bg = l.background
                val modeInt = when (bg) {
                    is Background.None -> 6
                    is Background.Color -> 1
                    is Background.Blur -> 2
                    is Background.Gradient -> 4
                    is Background.Image -> 5
                }
                diagLayoutType = "Canvas"
                diagLayoutMode = when (bg) {
                    is Background.None -> "Canvas (None)"
                    is Background.Color -> "Canvas (Color)"
                    is Background.Blur -> "Canvas (Blur)"
                    is Background.Gradient -> "Canvas (Gradient)"
                    is Background.Image -> "Canvas (Image)"
                }
                diagUMode = modeInt
                glProgram.setIntUniform("uMode", modeInt)

                val fg = calc.layers.firstOrNull { it.type == LayerType.FOREGROUND }
                if (fg != null) {
                    val rotQuarter = ((fg.rotationDeg % 360) + 360) % 360 / 90
                    glProgram.setIntUniform("uRotQuarter", rotQuarter)
                    glProgram.setIntUniform("uFlipH", if (fg.flipHorizontal) 1 else 0)
                    glProgram.setFloatUniform("uCornerRadius", fg.cornerRadiusPx)
                    val fgDstArr = floatArrayOf(
                        fg.dstLeft / dstWFloat,
                        fg.dstTop / dstHFloat,
                        fg.dstRight / dstWFloat,
                        fg.dstBottom / dstHFloat
                    )
                    diagUFgDstRect = fgDstArr
                    glProgram.setFloatsUniform("uFgDstRect", fgDstArr)
                    val srcArr = floatArrayOf(
                        fg.srcLeft / srcWFloat,
                        fg.srcTop / srcHFloat,
                        fg.srcRight / srcWFloat,
                        fg.srcBottom / srcHFloat
                    )
                    diagUSrcRect = srcArr
                    glProgram.setFloatsUniform("uSrcRect", srcArr)
                } else {
                    glProgram.setFloatUniform("uCornerRadius", 0f)
                }

                when (bg) {
                    is Background.None -> Unit
                    is Background.Color -> {
                        val colorLong = bg.argb
                        val a = ((colorLong shr 24) and 0xFFL).toFloat() / 255.0f
                        val r = ((colorLong shr 16) and 0xFFL).toFloat() / 255.0f
                        val g = ((colorLong shr 8) and 0xFFL).toFloat() / 255.0f
                        val b = (colorLong and 0xFFL).toFloat() / 255.0f
                        glProgram.setFloatsUniform("uSolidColor", floatArrayOf(r, g, b, a))
                    }
                    is Background.Blur -> {
                        val bgLayer = calc.layers.firstOrNull { it.type == LayerType.BACKGROUND_BLUR }
                        val bgSrcArr = if (bgLayer != null) {
                            floatArrayOf(
                                bgLayer.srcLeft / srcWFloat,
                                bgLayer.srcTop / srcHFloat,
                                bgLayer.srcRight / srcWFloat,
                                bgLayer.srcBottom / srcHFloat
                            )
                        } else {
                            floatArrayOf(0f, 0f, 1f, 1f)
                        }
                        diagUBgSrcRect = bgSrcArr
                        glProgram.setFloatsUniform("uBgSrcRect", bgSrcArr)
                        glProgram.setFloatUniform("uBlurStrength", bg.strength.coerceIn(0f, 1f))
                    }
                    is Background.Gradient -> {
                        val s = bg.colorA
                        val e = bg.colorB
                        glProgram.setFloatsUniform("uGradientStart", floatArrayOf(
                            ((s shr 16) and 0xFFL).toFloat() / 255f,
                            ((s shr 8) and 0xFFL).toFloat() / 255f,
                            (s and 0xFFL).toFloat() / 255f,
                            ((s shr 24) and 0xFFL).toFloat() / 255f
                        ))
                        glProgram.setFloatsUniform("uGradientEnd", floatArrayOf(
                            ((e shr 16) and 0xFFL).toFloat() / 255f,
                            ((e shr 8) and 0xFFL).toFloat() / 255f,
                            (e and 0xFFL).toFloat() / 255f,
                            ((e shr 24) and 0xFFL).toFloat() / 255f
                        ))
                        val rad = Math.toRadians(bg.angleDeg.toDouble())
                        glProgram.setFloatsUniform("uGradientDir", floatArrayOf(cos(rad).toFloat(), sin(rad).toFloat()))
                    }
                    is Background.Image -> {
                        loadBgImageTexture(bg.uriString)
                        val coverRect = com.example.util.computeNormalizedCoverRect(
                            srcW = bgImageW.toFloat().coerceAtLeast(1f),
                            srcH = bgImageH.toFloat().coerceAtLeast(1f),
                            dstW = dstWFloat,
                            dstH = dstHFloat
                        )
                        glProgram.setFloatsUniform(
                            "uBgImgRect",
                            floatArrayOf(coverRect.left, coverRect.top, coverRect.right, coverRect.bottom)
                        )
                        glProgram.setFloatUniform("uBlurStrength", bg.blur.coerceIn(0f, 1f))
                    }
                }
            }

            is Layout.Fill -> {
                diagLayoutType = "Fill"
                diagLayoutMode = "Fill"
                diagUMode = 0
                glProgram.setIntUniform("uMode", 0)
                glProgram.setFloatUniform("uCornerRadius", 0f)
                val fg = calc.layers.firstOrNull { it.type == LayerType.FOREGROUND }
                if (fg != null) {
                    val srcArr = floatArrayOf(
                        fg.srcLeft / srcWFloat,
                        fg.srcTop / srcHFloat,
                        fg.srcRight / srcWFloat,
                        fg.srcBottom / srcHFloat
                    )
                    diagUSrcRect = srcArr
                    glProgram.setFloatsUniform("uSrcRect", srcArr)
                }
            }

            is Layout.Fit -> {
                val bg = l.background
                val modeInt = when (bg) {
                    is Background.None -> 6
                    is Background.Color -> 1
                    is Background.Blur -> 2
                    is Background.Gradient -> 4
                    is Background.Image -> 5
                }
                diagLayoutType = "Fit"
                diagLayoutMode = when (bg) {
                    is Background.None -> "Fit (None)"
                    is Background.Color -> "Fit (Solid)"
                    is Background.Blur -> "Fit (Blur)"
                    is Background.Gradient -> "Fit (Gradient)"
                    is Background.Image -> "Fit (Image)"
                }
                diagUMode = modeInt
                glProgram.setIntUniform("uMode", modeInt)

                val fg = calc.layers.firstOrNull { it.type == LayerType.FOREGROUND }
                if (fg != null) {
                    glProgram.setFloatUniform("uCornerRadius", fg.cornerRadiusPx)
                    val fgDstArr = floatArrayOf(
                        fg.dstLeft / dstWFloat,
                        fg.dstTop / dstHFloat,
                        fg.dstRight / dstWFloat,
                        fg.dstBottom / dstHFloat
                    )
                    diagUFgDstRect = fgDstArr
                    glProgram.setFloatsUniform("uFgDstRect", fgDstArr)
                    val srcArr = floatArrayOf(
                        fg.srcLeft / srcWFloat,
                        fg.srcTop / srcHFloat,
                        fg.srcRight / srcWFloat,
                        fg.srcBottom / srcHFloat
                    )
                    diagUSrcRect = srcArr
                    glProgram.setFloatsUniform("uSrcRect", srcArr)
                } else {
                    glProgram.setFloatUniform("uCornerRadius", 0f)
                }

                when (bg) {
                    is Background.None -> Unit
                    is Background.Color -> {
                        val colorLong = bg.argb
                        val a = ((colorLong shr 24) and 0xFFL).toFloat() / 255.0f
                        val r = ((colorLong shr 16) and 0xFFL).toFloat() / 255.0f
                        val g = ((colorLong shr 8) and 0xFFL).toFloat() / 255.0f
                        val b = (colorLong and 0xFFL).toFloat() / 255.0f
                        glProgram.setFloatsUniform("uSolidColor", floatArrayOf(r, g, b, a))
                    }
                    is Background.Blur -> {
                        val bgLayer = calc.layers.firstOrNull { it.type == LayerType.BACKGROUND_BLUR }
                        val bgSrcArr = if (bgLayer != null) {
                            floatArrayOf(
                                bgLayer.srcLeft / srcWFloat,
                                bgLayer.srcTop / srcHFloat,
                                bgLayer.srcRight / srcWFloat,
                                bgLayer.srcBottom / srcHFloat
                            )
                        } else {
                            floatArrayOf(0f, 0f, 1f, 1f)
                        }
                        diagUBgSrcRect = bgSrcArr
                        glProgram.setFloatsUniform("uBgSrcRect", bgSrcArr)
                        glProgram.setFloatUniform("uBlurStrength", bg.strength.coerceIn(0f, 1f))
                    }
                    is Background.Gradient -> {
                        val s = bg.colorA
                        val e = bg.colorB
                        glProgram.setFloatsUniform("uGradientStart", floatArrayOf(
                            ((s shr 16) and 0xFFL).toFloat() / 255f,
                            ((s shr 8) and 0xFFL).toFloat() / 255f,
                            (s and 0xFFL).toFloat() / 255f,
                            ((s shr 24) and 0xFFL).toFloat() / 255f
                        ))
                        glProgram.setFloatsUniform("uGradientEnd", floatArrayOf(
                            ((e shr 16) and 0xFFL).toFloat() / 255f,
                            ((e shr 8) and 0xFFL).toFloat() / 255f,
                            (e and 0xFFL).toFloat() / 255f,
                            ((e shr 24) and 0xFFL).toFloat() / 255f
                        ))
                        val rad = Math.toRadians(bg.angleDeg.toDouble())
                        glProgram.setFloatsUniform("uGradientDir", floatArrayOf(cos(rad).toFloat(), sin(rad).toFloat()))
                    }
                    is Background.Image -> {
                        loadBgImageTexture(bg.uriString)
                        val coverRect = com.example.util.computeNormalizedCoverRect(
                            srcW = bgImageW.toFloat().coerceAtLeast(1f),
                            srcH = bgImageH.toFloat().coerceAtLeast(1f),
                            dstW = dstWFloat,
                            dstH = dstHFloat
                        )
                        glProgram.setFloatsUniform(
                            "uBgImgRect",
                            floatArrayOf(coverRect.left, coverRect.top, coverRect.right, coverRect.bottom)
                        )
                        glProgram.setFloatUniform("uBlurStrength", bg.blur.coerceIn(0f, 1f))
                    }
                }
            }

            is Layout.Split -> {
                diagLayoutType = "Split"
                diagLayoutMode = "Split"
                diagUMode = 3
                glProgram.setIntUniform("uMode", 3)
                val layerA = calc.layers.firstOrNull { it.type == LayerType.SPLIT_A }
                val layerB = calc.layers.firstOrNull { it.type == LayerType.SPLIT_B }
                val divider = calc.divider

                if (layerA != null) {
                    glProgram.setFloatsUniform(
                        "uSplitADstRect",
                        floatArrayOf(
                            layerA.dstLeft / dstWFloat,
                            layerA.dstTop / dstHFloat,
                            layerA.dstRight / dstWFloat,
                            layerA.dstBottom / dstHFloat
                        )
                    )
                    glProgram.setFloatsUniform(
                        "uSplitASrcRect",
                        floatArrayOf(
                            layerA.srcLeft / srcWFloat,
                            layerA.srcTop / srcHFloat,
                            layerA.srcRight / srcWFloat,
                            layerA.srcBottom / srcHFloat
                        )
                    )
                }

                if (layerB != null) {
                    glProgram.setFloatsUniform(
                        "uSplitBDstRect",
                        floatArrayOf(
                            layerB.dstLeft / dstWFloat,
                            layerB.dstTop / dstHFloat,
                            layerB.dstRight / dstWFloat,
                            layerB.dstBottom / dstHFloat
                        )
                    )
                    glProgram.setFloatsUniform(
                        "uSplitBSrcRect",
                        floatArrayOf(
                            layerB.srcLeft / srcWFloat,
                            layerB.srcTop / srcHFloat,
                            layerB.srcRight / srcWFloat,
                            layerB.srcBottom / srcHFloat
                        )
                    )
                }

                if (divider != null) {
                    glProgram.setFloatsUniform(
                        "uDividerRect",
                        floatArrayOf(
                            divider.dstLeft / dstWFloat,
                            divider.dstTop / dstHFloat,
                            divider.dstRight / dstWFloat,
                            divider.dstBottom / dstHFloat
                        )
                    )
                    val divCol = divider.solidColor ?: 0xFF232730
                    val a = ((divCol shr 24) and 0xFF) / 255.0f
                    val r = ((divCol shr 16) and 0xFF) / 255.0f
                    val g = ((divCol shr 8) and 0xFF) / 255.0f
                    val b = (divCol and 0xFF) / 255.0f
                    glProgram.setFloatsUniform("uDividerColor", floatArrayOf(r, g, b, a))
                } else {
                    glProgram.setFloatsUniform("uDividerRect", floatArrayOf(-1f, -1f, -1f, -1f))
                }
            }
        }

        // GlProgram.bindAttributesAndUniforms() validates every active sampler2D uniform in fragment shader;
        // bind a 1x1 transparent dummy texture on unit 1 when not using a real background image.
        val resolvedBgTexId = if (diagUMode == 5 && bgImageTextureId != 0) bgImageTextureId else ensureDummyTexture()
        glProgram.setSamplerTexIdUniform("uBgImageTexture", resolvedBgTexId, /* texUnitIndex = */ 1)
        val boundSecondaryTexId = if (resolvedSecondaryTexId != 0) resolvedSecondaryTexId else ensureDummyTexture()
        glProgram.setSamplerTexIdUniform("uSecondaryTexture", boundSecondaryTexId, /* texUnitIndex = */ 2)

        val frameIndex = diagnostics.nextFrameIndex()
        if (frameIndex == 0L || frameIndex % 60L == 0L) {
            val sample = diagnostics.recordFrame(
                frameIndex = frameIndex,
                inputW = inputW,
                inputH = inputH,
                outputW = outputWidth,
                outputH = outputHeight,
                layoutType = diagLayoutType,
                layoutMode = diagLayoutMode,
                uMode = diagUMode,
                uSrcRect = diagUSrcRect,
                uFgDstRect = diagUFgDstRect,
                uBgSrcRect = diagUBgSrcRect,
                sharpenStrength = sharpenStrength,
                scalerQuality = scalerQuality.label,
                presentationTimeUs = presentationTimeUs
            )
            Log.i("LayoutGlEffect", ExportDiagnostics.formatSampleLog(sample))
        }

        glProgram.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        onFrameRenderedUs?.invoke(presentationTimeUs)
    }

    private fun loadBgImageTexture(uriString: String) {
        if (uriString == lastBgImageUri && bgImageTextureId != 0) return
        try {
            val uri = Uri.parse(uriString)
            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            }
            var sampleSize = 1
            while (boundsOptions.outWidth / sampleSize > 1080 || boundsOptions.outHeight / sampleSize > 1920) {
                sampleSize *= 2
            }
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val stream = context.contentResolver.openInputStream(uri)
            val bitmap = BitmapFactory.decodeStream(stream, null, decodeOptions)
            stream?.close()
            if (bitmap != null) {
                if (bgImageTextureId == 0) {
                    val textures = IntArray(1)
                    GLES20.glGenTextures(1, textures, 0)
                    bgImageTextureId = textures[0]
                }
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bgImageTextureId)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                bgImageW = bitmap.width.coerceAtLeast(1)
                bgImageH = bitmap.height.coerceAtLeast(1)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
                lastBgImageUri = uriString
                bitmap.recycle()
            }
        } catch (e: Exception) {
            val message = "Failed to load background image: ${e.message ?: e::class.java.simpleName}"
            Log.e("LayoutGlEffect", message, e)
            AppErrorReporter.report("LayoutGlEffect.loadBgImageTexture", e, message, AppErrorSeverity.ERROR, showBanner = true)
            onFallback?.invoke(message)
            throw IllegalStateException(message, e)
        }
    }

    private fun ensureDummyTexture(): Int {
        if (dummyTextureId != 0) return dummyTextureId
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        val texId = textures[0]
        if (texId != 0) {
            val pixel = java.nio.ByteBuffer.allocateDirect(4)
                .order(java.nio.ByteOrder.nativeOrder())
                .apply {
                    put(0.toByte())
                    put(0.toByte())
                    put(0.toByte())
                    put(0.toByte())
                    flip()
                }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D,
                0,
                GLES20.GL_RGBA,
                1,
                1,
                0,
                GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE,
                pixel
            )
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            dummyTextureId = texId
        }
        return dummyTextureId
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
            secondaryReader?.release()
            secondaryReader = null
            if (bgImageTextureId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(bgImageTextureId), 0)
                bgImageTextureId = 0
            }
            if (dummyTextureId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(dummyTextureId), 0)
                dummyTextureId = 0
            }
        } catch (e: Exception) {
            AppErrorReporter.report("LayoutGlEffect.release", e, AppErrorSeverity.WARNING, showBanner = false)
        }
    }
}
