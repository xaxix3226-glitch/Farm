package com.example.domain.layout

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.example.domain.model.DetectedFaceBox
import com.example.domain.model.SpeakerCropKeyframe
import com.example.domain.model.SpeakerTrackCache
import com.example.domain.model.SpeakerTrackFrame
import com.example.domain.model.VideoWindow
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.computeCanvasPlacement
import com.example.util.normalizeQuarterRotation
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class SpeakerFocusResult(
    val detected: Boolean,
    val sourceNormX: Float = 0.5f,
    val sourceNormY: Float = 0.5f,
    val fallbackMessage: String? = null
)

data class SpeakerPathResult(
    val keyframes: List<SpeakerCropKeyframe>,
    val centeredWindow: VideoWindow,
    val chosenTrackingId: Int?,
    val hasFaces: Boolean,
    val fallbackMessage: String?
)

data class SpeakerTrackingOutput(
    val cache: SpeakerTrackCache,
    val centeredWindow: VideoWindow,
    val fallbackMessage: String?
)

/**
 * Abstraction for on-device frame face detection so production uses bundled ML Kit
 * while unit tests can pass deterministic fake detections.
 */
interface FrameFaceDetector {
    suspend fun detectFaces(bitmap: Bitmap): List<DetectedFaceBox>
    fun close() {}
}

class MlKitFrameFaceDetector : FrameFaceDetector {
    private val options = FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
        .setMinFaceSize(0.08f)
        .enableTracking()
        .build()

    private val client = FaceDetection.getClient(options)

    override suspend fun detectFaces(bitmap: Bitmap): List<DetectedFaceBox> {
        val w = bitmap.width.coerceAtLeast(1).toFloat()
        val h = bitmap.height.coerceAtLeast(1).toFloat()
        val image = InputImage.fromBitmap(bitmap, 0)
        val faces = suspendCancellableCoroutine { cont ->
            client.process(image)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { exc ->
                    if (cont.isActive) cont.resumeWithException(exc)
                }
                .addOnCanceledListener {
                    if (cont.isActive) cont.cancel()
                }
        }
        return faces.map { face ->
            val b = face.boundingBox
            val left = (b.left.toFloat() / w).coerceIn(0f, 1f)
            val top = (b.top.toFloat() / h).coerceIn(0f, 1f)
            val right = (b.right.toFloat() / w).coerceIn(left, 1f)
            val bottom = (b.bottom.toFloat() / h).coerceIn(top, 1f)
            DetectedFaceBox(
                centerX = ((left + right) * 0.5f).coerceIn(0f, 1f),
                centerY = ((top + bottom) * 0.5f).coerceIn(0f, 1f),
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                trackingId = face.trackingId,
                area = ((right - left) * (bottom - top)).coerceAtLeast(0f)
            )
        }
    }

    override fun close() {
        runCatching { client.close() }
    }
}

/**
 * On-device ML Kit speaker tracker:
 * - Samples frames across the cut range ~4 fps (250 ms) scaled to max 360px.
 * - Detects faces sequentially off the main thread and recycles bitmaps promptly.
 * - Caches raw detections per `(sourceUri, startMs, endMs)` so switching aspect ratio,
 *   captions, or chosen speaker skips re-running detection.
 * - Smooths the crop path with a dead zone + moving average + gap-hold hysteresis.
 */
object SpeakerTracker {

    const val DEFAULT_SAMPLE_INTERVAL_MS = 250L // 4 fps (within 3-5 fps target)
    const val MAX_SAMPLE_FRAMES = 500
    const val DEAD_ZONE_THRESHOLD = 0.025f
    const val SMOOTH_WINDOW_RADIUS = 4

    fun rawDetectionKey(sourceUriString: String, clipStartMs: Long, clipEndMs: Long): String {
        return "$sourceUriString|${clipStartMs.coerceAtLeast(0L)}|${clipEndMs.coerceAtLeast(clipStartMs)}"
    }

    fun sampleTimestampsMs(
        clipStartMs: Long,
        clipEndMs: Long,
        intervalMs: Long = DEFAULT_SAMPLE_INTERVAL_MS,
        maxSamples: Int = MAX_SAMPLE_FRAMES
    ): List<Long> {
        val safeStart = clipStartMs.coerceAtLeast(0L)
        val safeEnd = clipEndMs.coerceAtLeast(safeStart + 200L)
        val span = (safeEnd - safeStart).coerceAtLeast(200L)
        val safeMax = maxSamples.coerceAtLeast(2)
        val safeInterval = intervalMs.coerceAtLeast(100L)
        val idealCount = (span / safeInterval).toInt() + 1
        val step = if (idealCount > safeMax) {
            max(safeInterval, span / (safeMax - 1).toLong())
        } else {
            safeInterval
        }
        val result = mutableListOf<Long>()
        var t = safeStart
        while (t <= safeEnd && result.size < safeMax) {
            result.add(t)
            t += step
        }
        if (result.isEmpty()) {
            result.add(safeStart)
        }
        return result
    }

    suspend fun trackClip(
        context: Context,
        sourceUriString: String,
        clipStartMs: Long,
        clipEndMs: Long,
        baseWindow: VideoWindow,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
        preferredTrackingId: Int? = null,
        anchorX: Float? = null,
        anchorY: Float? = null,
        existingCache: SpeakerTrackCache? = null,
        detectorFactory: () -> FrameFaceDetector = { MlKitFrameFaceDetector() },
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): SpeakerTrackingOutput = withContext(Dispatchers.Default) {
        val key = rawDetectionKey(sourceUriString, clipStartMs, clipEndMs)
        val cachedFrames = if (existingCache?.rawDetectionKey == key && existingCache.sampledFrames.isNotEmpty()) {
            existingCache.sampledFrames
        } else {
            null
        }

        val sampledFrames: List<SpeakerTrackFrame>
        var detectorErrorMsg: String? = null

        if (cachedFrames != null) {
            sampledFrames = cachedFrames
            onProgress(1, 1)
        } else if (sourceUriString.isBlank()) {
            sampledFrames = emptyList()
            detectorErrorMsg = "No source video for speaker tracking; using centered crop."
        } else {
            val timestamps = sampleTimestampsMs(clipStartMs, clipEndMs)
            val collected = ArrayList<SpeakerTrackFrame>(timestamps.size)
            val retriever = MediaMetadataRetriever()
            var detector: FrameFaceDetector? = null
            try {
                val uri = Uri.parse(sourceUriString)
                if (uri.scheme == "file" && uri.path != null) {
                    retriever.setDataSource(uri.path)
                } else {
                    retriever.setDataSource(context, uri)
                }
                detector = detectorFactory()
                val baseStart = clipStartMs.coerceAtLeast(0L)
                for ((idx, sampleMs) in timestamps.withIndex()) {
                    coroutineContext.ensureActive()
                    val frameBmp = retrieveScaledFrame(retriever, sampleMs)
                    val faces = if (frameBmp != null) {
                        try {
                            detector.detectFaces(frameBmp)
                        } finally {
                            frameBmp.recycle()
                        }
                    } else {
                        emptyList()
                    }
                    collected.add(
                        SpeakerTrackFrame(
                            timeMs = (sampleMs - baseStart).coerceAtLeast(0L),
                            faces = faces
                        )
                    )
                    onProgress(idx + 1, timestamps.size)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppErrorReporter.report(
                    source = "SpeakerTracker.trackClip",
                    throwable = t,
                    userMessage = "Speaker face detection failed: ${t.localizedMessage ?: t.javaClass.simpleName}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
                detectorErrorMsg = "Speaker detection unavailable (${t.localizedMessage ?: "error"}); using centered crop."
            } finally {
                try {
                    detector?.close()
                } catch (_: Throwable) {
                }
                try {
                    retriever.release()
                } catch (_: Throwable) {
                }
            }
            sampledFrames = collected
        }

        val path = buildSmoothedCropPath(
            sampledFrames = sampledFrames,
            baseWindow = baseWindow,
            srcW = srcW,
            srcH = srcH,
            dstW = dstW,
            dstH = dstH,
            preferredTrackingId = preferredTrackingId,
            anchorX = anchorX,
            anchorY = anchorY
        )

        val resolvedFallback = detectorErrorMsg ?: path.fallbackMessage
        val cache = SpeakerTrackCache(
            rawDetectionKey = key,
            sampledFrames = sampledFrames,
            keyframes = path.keyframes,
            chosenTrackingId = preferredTrackingId ?: path.chosenTrackingId,
            anchorX = anchorX,
            anchorY = anchorY,
            hasFaces = path.hasFaces,
            fallbackMessage = resolvedFallback
        )
        SpeakerTrackingOutput(
            cache = cache,
            centeredWindow = path.centeredWindow,
            fallbackMessage = resolvedFallback
        )
    }

    private fun retrieveScaledFrame(retriever: MediaMetadataRetriever, timeMs: Long): Bitmap? {
        val us = timeMs.coerceAtLeast(0L) * 1000L
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, 360, 360)
                    ?: retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 360, 360)
            } else {
                retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
        } catch (_: Throwable) {
            try {
                retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (_: Throwable) {
                null
            }
        }
    }

    /**
     * Picks the best face in a frame:
     * 1) Exact [preferredTrackingId] if present.
     * 2) Nearest face to tapped [anchorX]/[anchorY] within 0.25 normalized distance.
     * 3) Nearest face to [lastFaceCenter] (spatial continuity when ML Kit drops trackingId).
     * 4) Largest & most-centered face by weighted area/centrality score.
     */
    fun chooseTargetFace(
        faces: List<DetectedFaceBox>,
        preferredTrackingId: Int? = null,
        anchorX: Float? = null,
        anchorY: Float? = null,
        lastFaceCenter: Pair<Float, Float>? = null
    ): DetectedFaceBox? {
        if (faces.isEmpty()) return null
        if (preferredTrackingId != null) {
            faces.firstOrNull { it.trackingId == preferredTrackingId }?.let { return it }
        }
        if (anchorX != null && anchorY != null && lastFaceCenter == null) {
            val nearestAnchor = faces.minByOrNull { hypot(it.centerX - anchorX, it.centerY - anchorY) }
            if (nearestAnchor != null && hypot(nearestAnchor.centerX - anchorX, nearestAnchor.centerY - anchorY) <= 0.30f) {
                return nearestAnchor
            }
        }
        if (lastFaceCenter != null && (preferredTrackingId != null || anchorX != null)) {
            val nearestPrev = faces.minByOrNull {
                hypot(it.centerX - lastFaceCenter.first, it.centerY - lastFaceCenter.second)
            }
            if (nearestPrev != null && hypot(nearestPrev.centerX - lastFaceCenter.first, nearestPrev.centerY - lastFaceCenter.second) <= 0.28f) {
                return nearestPrev
            }
        }
        return faces.maxByOrNull { face ->
            val distFromCenter = hypot(face.centerX - 0.5f, face.centerY - 0.5f)
            val centerBonus = (1f - (distFromCenter / 0.71f)).coerceIn(0f, 1f)
            face.area * 2.5f + centerBonus * 0.6f
        }
    }

    /**
     * Converts raw per-frame face detections into a smooth, edge-clamped pan trajectory:
     * - Holds last known target across missed-face gaps (never snaps abruptly to center).
     * - Backfills leading empty frames with the first detected face position.
     * - Suppresses micro-jitter via dead-zone hysteresis ([DEAD_ZONE_THRESHOLD]).
     * - Smooths transitions using a centered moving average window.
     */
    fun buildSmoothedCropPath(
        sampledFrames: List<SpeakerTrackFrame>,
        baseWindow: VideoWindow,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
        preferredTrackingId: Int? = null,
        anchorX: Float? = null,
        anchorY: Float? = null,
        deadZone: Float = DEAD_ZONE_THRESHOLD,
        smoothRadius: Int = SMOOTH_WINDOW_RADIUS
    ): SpeakerPathResult {
        val centeredFallbackWindow = computeCenteredFallbackWindow(
            baseWindow = baseWindow,
            srcW = srcW,
            srcH = srcH,
            dstW = dstW,
            dstH = dstH
        )
        if (sampledFrames.isEmpty()) {
            return SpeakerPathResult(
                keyframes = emptyList(),
                centeredWindow = centeredFallbackWindow,
                chosenTrackingId = preferredTrackingId,
                hasFaces = false,
                fallbackMessage = "No faces detected in this clip; using centered crop."
            )
        }

        val rawPans = ArrayList<Pair<Float, Float>?>(sampledFrames.size)
        var lastPan: Pair<Float, Float>? = null
        var lastFaceCenter: Pair<Float, Float>? = null
        var firstChosenTrackingId: Int? = preferredTrackingId
        var anyFaceFound = false

        for (frame in sampledFrames) {
            val chosen = chooseTargetFace(
                faces = frame.faces,
                preferredTrackingId = firstChosenTrackingId,
                anchorX = anchorX,
                anchorY = anchorY,
                lastFaceCenter = lastFaceCenter
            )
            if (chosen != null) {
                anyFaceFound = true
                if (firstChosenTrackingId == null && chosen.trackingId != null) {
                    firstChosenTrackingId = chosen.trackingId
                }
                lastFaceCenter = chosen.centerX to chosen.centerY
                val win = computeSpeakerCenteredWindow(
                    window = baseWindow,
                    sourceFaceX = chosen.centerX,
                    sourceFaceY = chosen.centerY,
                    srcW = srcW,
                    srcH = srcH,
                    dstW = dstW,
                    dstH = dstH
                )
                lastPan = win.panX to win.panY
                rawPans.add(lastPan)
            } else {
                // Hold last known pan across temporary gaps instead of jumping back to 0.5
                rawPans.add(lastPan)
            }
        }

        if (!anyFaceFound) {
            return SpeakerPathResult(
                keyframes = emptyList(),
                centeredWindow = centeredFallbackWindow,
                chosenTrackingId = null,
                hasFaces = false,
                fallbackMessage = "No faces detected in this clip; using centered crop."
            )
        }

        // Backfill leading missing-face frames with the first detected pan
        val firstValid = rawPans.firstOrNull { it != null } ?: (0.5f to 0.5f)
        val filledPans = rawPans.map { it ?: firstValid }

        // Dead zone suppression to eliminate micro-jitter
        val stabilized = ArrayList<Pair<Float, Float>>(filledPans.size)
        var stableX = filledPans.first().first
        var stableY = filledPans.first().second
        for ((px, py) in filledPans) {
            if (hypot(px - stableX, py - stableY) > deadZone) {
                stableX = px
                stableY = py
            }
            stabilized.add(stableX to stableY)
        }

        val baseScaledWin = computeSpeakerCenteredWindow(
            window = baseWindow,
            sourceFaceX = 0.5f,
            sourceFaceY = 0.5f,
            srcW = srcW,
            srcH = srcH,
            dstW = dstW,
            dstH = dstH
        )
        val targetScale = baseScaledWin.scale

        // Moving average smoothing + frame bounds clamping
        val keyframes = ArrayList<SpeakerCropKeyframe>(stabilized.size)
        val r = smoothRadius.coerceAtLeast(0)
        for (i in stabilized.indices) {
            val lo = max(0, i - r)
            val hi = min(stabilized.lastIndex, i + r)
            var sumX = 0f
            var sumY = 0f
            val count = (hi - lo + 1).coerceAtLeast(1)
            for (j in lo..hi) {
                sumX += stabilized[j].first
                sumY += stabilized[j].second
            }
            val avgX = sumX / count
            val avgY = sumY / count
            val clamped = computeCanvasPlacement(
                window = baseWindow.copy(scale = targetScale, panX = avgX, panY = avgY),
                srcW = srcW,
                srcH = srcH,
                dstW = dstW,
                dstH = dstH
            )
            keyframes.add(
                SpeakerCropKeyframe(
                    timeMs = sampledFrames[i].timeMs,
                    panX = clamped.clampedCenterNormX,
                    panY = clamped.clampedCenterNormY
                )
            )
        }

        val initialKf = keyframes.first()
        val initialWin = baseWindow.copy(
            scale = targetScale,
            panX = initialKf.panX,
            panY = initialKf.panY
        )

        return SpeakerPathResult(
            keyframes = keyframes,
            centeredWindow = initialWin,
            chosenTrackingId = firstChosenTrackingId,
            hasFaces = true,
            fallbackMessage = null
        )
    }

    fun computeCenteredFallbackWindow(
        baseWindow: VideoWindow,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int
    ): VideoWindow {
        val initial = computeCanvasPlacement(
            window = baseWindow.copy(panX = 0.5f, panY = 0.5f),
            srcW = srcW,
            srcH = srcH,
            dstW = dstW,
            dstH = dstH
        )
        val targetScale = if (baseWindow.scale <= 1.02f && initial.coverScale > 1.03f) {
            initial.coverScale
        } else {
            initial.clampedScale
        }
        val placed = computeCanvasPlacement(
            window = baseWindow.copy(scale = targetScale, panX = 0.5f, panY = 0.5f),
            srcW = srcW,
            srcH = srcH,
            dstW = dstW,
            dstH = dstH
        )
        return baseWindow.copy(
            scale = placed.clampedScale,
            panX = placed.clampedCenterNormX,
            panY = placed.clampedCenterNormY
        )
    }

    fun interpolatePanAtTime(
        keyframes: List<SpeakerCropKeyframe>,
        timeMs: Long,
        defaultPanX: Float = 0.5f,
        defaultPanY: Float = 0.5f
    ): Pair<Float, Float> {
        if (keyframes.isEmpty()) return defaultPanX to defaultPanY
        if (keyframes.size == 1 || timeMs <= keyframes.first().timeMs) {
            val first = keyframes.first()
            return first.panX to first.panY
        }
        if (timeMs >= keyframes.last().timeMs) {
            val last = keyframes.last()
            return last.panX to last.panY
        }
        var lo = 0
        var hi = keyframes.lastIndex
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (keyframes[mid].timeMs <= timeMs) lo = mid else hi = mid
        }
        val a = keyframes[lo]
        val b = keyframes[hi]
        val span = (b.timeMs - a.timeMs).coerceAtLeast(1L).toFloat()
        val f = ((timeMs - a.timeMs).toFloat() / span).coerceIn(0f, 1f)
        val px = a.panX + (b.panX - a.panX) * f
        val py = a.panY + (b.panY - a.panY) * f
        return px.coerceIn(0f, 1f) to py.coerceIn(0f, 1f)
    }

    fun facesAtTime(
        cache: SpeakerTrackCache?,
        timeMs: Long
    ): SpeakerTrackFrame? {
        val frames = cache?.sampledFrames.orEmpty()
        if (frames.isEmpty()) return null
        return frames.minByOrNull { abs(it.timeMs - timeMs) }
    }

    suspend fun detectPrimarySpeaker(
        context: Context,
        sourceUriString: String,
        clipStartMs: Long,
        clipEndMs: Long
    ): SpeakerFocusResult = withContext(Dispatchers.Default) {
        val output = trackClip(
            context = context,
            sourceUriString = sourceUriString,
            clipStartMs = clipStartMs,
            clipEndMs = clipEndMs,
            baseWindow = VideoWindow(),
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1920
        )
        val framesWithFaces = output.cache.sampledFrames.filter { it.faces.isNotEmpty() }
        if (framesWithFaces.isEmpty()) {
            return@withContext SpeakerFocusResult(
                detected = false,
                fallbackMessage = output.fallbackMessage ?: "No faces detected in this clip; using centered crop."
            )
        }
        var sumX = 0f
        var sumY = 0f
        var count = 0
        for (frame in framesWithFaces) {
            val chosen = chooseTargetFace(frame.faces, preferredTrackingId = output.cache.chosenTrackingId) ?: continue
            sumX += chosen.centerX
            sumY += chosen.centerY
            count++
        }
        if (count > 0) {
            SpeakerFocusResult(
                detected = true,
                sourceNormX = (sumX / count).coerceIn(0f, 1f),
                sourceNormY = (sumY / count).coerceIn(0f, 1f),
                fallbackMessage = null
            )
        } else {
            SpeakerFocusResult(
                detected = false,
                fallbackMessage = output.fallbackMessage ?: "No faces detected in this clip; using centered crop."
            )
        }
    }

    /**
     * Adjusts [window] so that the speaker at normalized source coordinates ([sourceFaceX], [sourceFaceY])
     * is centered inside the target canvas frame [dstW] x [dstH].
     * When a video is currently fitted (`scale == 1.0f`) and cropping/covering allows panning along the
     * cropped axis, scales smoothly up to `coverScale` so the speaker is centered in frame.
     */
    fun computeSpeakerCenteredWindow(
        window: VideoWindow,
        sourceFaceX: Float,
        sourceFaceY: Float,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int
    ): VideoWindow {
        val rot = normalizeQuarterRotation(window.rotationDeg)
        val (rotX, rotY) = when (rot) {
            90 -> (1f - sourceFaceY) to sourceFaceX
            180 -> (1f - sourceFaceX) to (1f - sourceFaceY)
            270 -> sourceFaceY to (1f - sourceFaceX)
            else -> sourceFaceX to sourceFaceY
        }
        val dispX = (if (window.flipHorizontal) 1f - rotX else rotX).coerceIn(0f, 1f)
        val dispY = rotY.coerceIn(0f, 1f)

        val initialPlacement = computeCanvasPlacement(
            window = window,
            srcW = srcW,
            srcH = srcH,
            dstW = dstW,
            dstH = dstH
        )
        val targetScale = if (window.scale <= 1.02f && initialPlacement.coverScale > 1.03f) {
            initialPlacement.coverScale
        } else {
            initialPlacement.clampedScale
        }

        val scaledPlacement = computeCanvasPlacement(
            window = window.copy(scale = targetScale),
            srcW = srcW,
            srcH = srcH,
            dstW = dstW,
            dstH = dstH
        )

        val safeDstW = dstW.coerceAtLeast(1).toFloat()
        val safeDstH = dstH.coerceAtLeast(1).toFloat()
        val rawPanX = 0.5f + (0.5f - dispX) * (scaledPlacement.dstWidth / safeDstW)
        val rawPanY = 0.5f + (0.5f - dispY) * (scaledPlacement.dstHeight / safeDstH)

        val finalPlacement = computeCanvasPlacement(
            window = window.copy(
                scale = targetScale,
                panX = rawPanX.coerceIn(0f, 1f),
                panY = rawPanY.coerceIn(0f, 1f)
            ),
            srcW = srcW,
            srcH = srcH,
            dstW = dstW,
            dstH = dstH
        )

        return window.copy(
            scale = finalPlacement.clampedScale,
            panX = finalPlacement.clampedCenterNormX,
            panY = finalPlacement.clampedCenterNormY
        )
    }

    internal fun prepareEvenRgb565Bitmap(source: Bitmap): Bitmap {
        val evenW = (source.width and 1.inv()).coerceAtLeast(2)
        val safeH = source.height.coerceAtLeast(2)
        if (source.config == Bitmap.Config.RGB_565 && source.width == evenW) {
            return source
        }
        val scaled = if (source.width != evenW || source.height != safeH) {
            Bitmap.createScaledBitmap(source, evenW, safeH, true)
        } else {
            source
        }
        val converted = scaled.copy(Bitmap.Config.RGB_565, false)
        if (scaled !== source && scaled !== converted) {
            scaled.recycle()
        }
        return converted
    }
}
