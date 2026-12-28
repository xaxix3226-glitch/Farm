package com.example.export

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.UnstableApi
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Decodes muted video frames from the same source URI at arbitrary timestamps onto a regular
 * GL_TEXTURE_2D texture for "Another moment" Split exports inside [LayoutGlEffect].
 *
 * Uses a hardware/software [MediaCodec] rendering into a [SurfaceTexture] and blits via an FBO
 * using the SurfaceTexture transform matrix so video rotation/stride are applied accurately.
 */
@OptIn(UnstableApi::class)
internal class SecondaryVideoFrameReader(
    private val context: Context,
    private val sourceUriString: String
) {
    private var extractor: MediaExtractor? = null
    private var decoder: MediaCodec? = null
    private var format: MediaFormat? = null
    private var videoTrackIndex: Int = -1
    private var outputWidth: Int = 1280
    private var outputHeight: Int = 720
    private var trackDurationUs: Long = Long.MAX_VALUE / 4L

    private var handlerThread: HandlerThread? = null
    private var frameHandler: Handler? = null
    private var surfaceTexture: SurfaceTexture? = null
    private var outputSurface: Surface? = null
    private val frameAvailable = AtomicBoolean(false)
    private var frameLatch: CountDownLatch? = null

    private var oesTextureId: Int = 0
    private var fboTextureId: Int = 0
    private var fboId: Int = 0
    private var blitProgram: GlProgram? = null
    private val texMatrix = FloatArray(16)
    private val vertexCoords4d = floatArrayOf(
        -1f, -1f, 0f, 1f,
         1f, -1f, 0f, 1f,
        -1f,  1f, 0f, 1f,
         1f,  1f, 0f, 1f
    )
    private val texCoords4d = floatArrayOf(
        0f, 0f, 0f, 1f,
        1f, 0f, 0f, 1f,
        0f, 1f, 0f, 1f,
        1f, 1f, 0f, 1f
    )

    private var initialized = false
    private var lastDecodedUs = Long.MIN_VALUE
    private var inputEos = false
    private var outputEos = false
    private val bufferInfo = MediaCodec.BufferInfo()

    val textureId: Int get() = fboTextureId
    val width: Int get() = outputWidth
    val height: Int get() = outputHeight

    fun getFrameTextureAtMs(targetMs: Long): Int {
        if (!initialized) {
            initialize()
        }
        val rawTargetUs = targetMs.coerceAtLeast(0L) * 1000L
        val maxUs = if (trackDurationUs > 0L) (trackDurationUs - 33_000L).coerceAtLeast(0L) else rawTargetUs
        val targetUs = rawTargetUs.coerceIn(0L, maxUs)
        if (lastDecodedUs != Long.MIN_VALUE && abs(targetUs - lastDecodedUs) <= 18_000L) {
            return fboTextureId
        }
        decodeUntil(targetUs)
        return fboTextureId
    }

    private fun initialize() {
        if (sourceUriString.isBlank()) {
            throw IllegalStateException("Split export failed: source video URI is missing.")
        }
        val ext = MediaExtractor()
        val uri = Uri.parse(sourceUriString)
        if (sourceUriString.startsWith("file://")) {
            val path = uri.path ?: throw IllegalStateException("Split export failed: invalid local video path.")
            val file = File(path)
            if (!file.exists()) {
                throw IllegalStateException("Split export failed: video file not found.")
            }
            ext.setDataSource(file.absolutePath)
        } else {
            ext.setDataSource(context, uri, null)
        }

        var trackIdx = -1
        var fmt: MediaFormat? = null
        for (i in 0 until ext.trackCount) {
            val candidate = ext.getTrackFormat(i)
            val mime = candidate.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("video/")) {
                trackIdx = i
                fmt = candidate
                break
            }
        }
        if (trackIdx < 0 || fmt == null) {
            ext.release()
            throw IllegalStateException("Split export failed: no video track found for second half.")
        }
        ext.selectTrack(trackIdx)
        val rawW = if (fmt.containsKey(MediaFormat.KEY_WIDTH)) fmt.getInteger(MediaFormat.KEY_WIDTH) else 1280
        val rawH = if (fmt.containsKey(MediaFormat.KEY_HEIGHT)) fmt.getInteger(MediaFormat.KEY_HEIGHT) else 720
        val rot = if (fmt.containsKey(MediaFormat.KEY_ROTATION)) fmt.getInteger(MediaFormat.KEY_ROTATION) else 0
        if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
            val dur = fmt.getLong(MediaFormat.KEY_DURATION)
            if (dur > 0L) {
                trackDurationUs = dur
            }
        }
        if (rot == 90 || rot == 270) {
            outputWidth = rawH.coerceAtLeast(1)
            outputHeight = rawW.coerceAtLeast(1)
        } else {
            outputWidth = rawW.coerceAtLeast(1)
            outputHeight = rawH.coerceAtLeast(1)
        }

        // Keep FBO modest if source is huge (4K+)
        if (outputWidth > 1920 || outputHeight > 1920) {
            val scale = 1920f / maxOf(outputWidth, outputHeight).toFloat()
            outputWidth = (outputWidth * scale).toInt().coerceAtLeast(2)
            outputHeight = (outputHeight * scale).toInt().coerceAtLeast(2)
        }

        val oesArr = IntArray(1)
        GLES20.glGenTextures(1, oesArr, 0)
        oesTextureId = oesArr[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val fboTexArr = IntArray(1)
        GLES20.glGenTextures(1, fboTexArr, 0)
        fboTextureId = fboTexArr[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTextureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA,
            outputWidth, outputHeight, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null
        )

        val fboArr = IntArray(1)
        GLES20.glGenFramebuffers(1, fboArr, 0)
        fboId = fboArr[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER,
            GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D,
            fboTextureId,
            0
        )
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)

        val blitVertex = """
            attribute vec4 aFramePosition;
            attribute vec4 aTexCoords;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aFramePosition;
                // Flip Y once into top-down GL_TEXTURE_2D orientation matching main video
                vec4 rawCoord = vec4(aTexCoords.x, 1.0 - aTexCoords.y, 0.0, 1.0);
                vTexCoord = (uTexMatrix * rawCoord).xy;
            }
        """.trimIndent()
        val blitFragment = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uExternalTex;
            varying vec2 vTexCoord;
            void main() {
                gl_FragColor = texture2D(uExternalTex, vTexCoord);
            }
        """.trimIndent()
        blitProgram = GlProgram(blitVertex, blitFragment)

        val thread = HandlerThread("ClipFarmSecondaryDecoder").apply { start() }
        val handler = Handler(thread.looper)
        val st = SurfaceTexture(oesTextureId)
        st.setDefaultBufferSize(outputWidth, outputHeight)
        st.setOnFrameAvailableListener({
            frameAvailable.set(true)
            frameLatch?.countDown()
        }, handler)
        val surface = Surface(st)

        val mime = fmt.getString(MediaFormat.KEY_MIME)
            ?: throw IllegalStateException("Split export failed: unknown video codec mime type.")
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(fmt, surface, null, 0)
        codec.start()

        extractor = ext
        decoder = codec
        format = fmt
        videoTrackIndex = trackIdx
        handlerThread = thread
        frameHandler = handler
        surfaceTexture = st
        outputSurface = surface
        initialized = true
    }

    private fun decodeUntil(targetUs: Long) {
        val ext = extractor ?: throw IllegalStateException("Secondary extractor not initialized.")
        val codec = decoder ?: throw IllegalStateException("Secondary decoder not initialized.")
        val st = surfaceTexture ?: throw IllegalStateException("Secondary SurfaceTexture not initialized.")

        val needsSeek = lastDecodedUs == Long.MIN_VALUE ||
            targetUs < lastDecodedUs - 5_000L ||
            targetUs - lastDecodedUs > 1_200_000L

        if (needsSeek) {
            codec.flush()
            ext.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            inputEos = false
            outputEos = false
        }

        var gotFrame = false
        var bestPtsUs = Long.MIN_VALUE
        var guardIterations = 0

        while (!outputEos && guardIterations < 240) {
            guardIterations++
            if (!inputEos) {
                val inIdx = codec.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    val inBuf = codec.getInputBuffer(inIdx)
                    if (inBuf != null) {
                        val sz = ext.readSampleData(inBuf, 0)
                        if (sz < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEos = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sz, ext.sampleTime, 0)
                            ext.advance()
                        }
                    }
                }
            }

            val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
            if (outIdx >= 0) {
                val ptsUs = bufferInfo.presentationTimeUs
                val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                val isLastBeforeOrAt = ptsUs >= targetUs - 20_000L || isEos
                val latch = if (isLastBeforeOrAt) {
                    frameAvailable.set(false)
                    CountDownLatch(1).also { frameLatch = it }
                } else {
                    null
                }
                codec.releaseOutputBuffer(outIdx, isLastBeforeOrAt)
                if (isLastBeforeOrAt) {
                    if (latch != null && !frameAvailable.get()) {
                        latch.await(250L, TimeUnit.MILLISECONDS)
                    }
                    st.updateTexImage()
                    st.getTransformMatrix(texMatrix)
                    blitToFbo()
                    bestPtsUs = ptsUs
                    gotFrame = true
                    if (ptsUs >= targetUs - 20_000L) {
                        break
                    }
                }
                if (isEos) {
                    outputEos = true
                    break
                }
            } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputEos) {
                break
            }
        }

        if (gotFrame) {
            lastDecodedUs = bestPtsUs
        }
    }

    private fun blitToFbo() {
        val prog = blitProgram ?: return
        val prevFbo = IntArray(1)
        val prevViewport = IntArray(4)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, prevFbo, 0)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, prevViewport, 0)

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
        GLES20.glViewport(0, 0, outputWidth, outputHeight)

        prog.use()
        prog.setBufferAttribute("aFramePosition", vertexCoords4d, 4)
        prog.setBufferAttribute("aTexCoords", texCoords4d, 4)
        prog.setFloatsUniform("uTexMatrix", texMatrix)
        prog.setSamplerTexIdUniform("uExternalTex", oesTextureId, 0)
        prog.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFbo[0])
        GLES20.glViewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3])
    }

    fun release() {
        runCatching { decoder?.stop() }
        runCatching { decoder?.release() }
        decoder = null
        runCatching { extractor?.release() }
        extractor = null
        runCatching { outputSurface?.release() }
        outputSurface = null
        runCatching { surfaceTexture?.release() }
        surfaceTexture = null
        runCatching { handlerThread?.quitSafely() }
        handlerThread = null
        frameHandler = null
        runCatching { blitProgram?.delete() }
        blitProgram = null
        if (oesTextureId != 0) {
            runCatching { GLES20.glDeleteTextures(1, intArrayOf(oesTextureId), 0) }
            oesTextureId = 0
        }
        if (fboTextureId != 0) {
            runCatching { GLES20.glDeleteTextures(1, intArrayOf(fboTextureId), 0) }
            fboTextureId = 0
        }
        if (fboId != 0) {
            runCatching { GLES20.glDeleteFramebuffers(1, intArrayOf(fboId), 0) }
            fboId = 0
        }
        initialized = false
        lastDecodedUs = Long.MIN_VALUE
    }
}
