package com.example.domain.layout

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Lightweight frame signature containing normalized RGB histogram bins and downsampled luma samples.
 * Used exclusively to detect sharp camera/scene cuts — no face detection or auto-crop logic.
 */
data class FrameCutSignature(
    val timeMs: Long,
    val rgbHistogram: FloatArray,
    val lumaGrid: FloatArray
)

/**
 * Pure camera-cut detector comparing consecutive frame histograms and luma grids.
 * Rejects gradual pans, slow lighting changes, and fades; snaps each cut to the real boundary.
 */
object CameraCutDetector {

    private const val HIST_BINS_PER_CHANNEL = 16
    private const val HIST_TOTAL_BINS = HIST_BINS_PER_CHANNEL * 3
    private const val GRID_W = 16
    private const val GRID_H = 9
    private const val SAMPLE_W = 64
    private const val SAMPLE_H = 36
    private const val MAX_SAMPLES = 180
    private const val BASE_SAMPLE_INTERVAL_MS = 250L
    private const val MIN_CUT_GAP_MS = 450L
    private const val HIST_DIFF_THRESHOLD = 0.58f
    private const val LUMA_DIFF_THRESHOLD = 0.17f
    private const val SPIKE_RATIO_THRESHOLD = 2.0f

    suspend fun detectCameraCuts(
        context: Context,
        sourceUriString: String,
        clipStartMs: Long,
        clipEndMs: Long,
        onProgress: (Float) -> Unit = {}
    ): List<Long> = withContext(Dispatchers.IO) {
        if (sourceUriString.isBlank()) {
            throw IllegalStateException("Source video URI is missing.")
        }
        val safeStart = clipStartMs.coerceAtLeast(0L)
        val safeEnd = clipEndMs.coerceAtLeast(safeStart + 200L)
        val durationMs = safeEnd - safeStart
        if (durationMs < MIN_CUT_GAP_MS * 2) {
            onProgress(1f)
            return@withContext emptyList()
        }

        val retriever = MediaMetadataRetriever()
        try {
            val uri = Uri.parse(sourceUriString)
            if (sourceUriString.startsWith("file://")) {
                val path = uri.path ?: throw IllegalStateException("Invalid local video path.")
                val file = File(path)
                if (!file.exists()) throw IllegalStateException("Video file not found.")
                retriever.setDataSource(file.absolutePath)
            } else {
                retriever.setDataSource(context, uri)
            }

            val intervalMs = maxOf(
                BASE_SAMPLE_INTERVAL_MS,
                (durationMs / MAX_SAMPLES).coerceAtLeast(BASE_SAMPLE_INTERVAL_MS)
            )
            val timestamps = mutableListOf<Long>()
            var t = safeStart
            while (t < safeEnd) {
                timestamps.add(t)
                t += intervalMs
            }
            if (timestamps.size < 3) {
                onProgress(1f)
                return@withContext emptyList()
            }

            val signatures = ArrayList<FrameCutSignature>(timestamps.size)
            for (i in timestamps.indices) {
                coroutineContext.ensureActive()
                val absMs = timestamps[i]
                val bmp = readSmallFrame(retriever, absMs * 1000L)
                    ?: continue
                try {
                    signatures.add(buildSignature(absMs - safeStart, bmp))
                } finally {
                    bmp.recycle()
                }
                onProgress(((i + 1).toFloat() / timestamps.size.toFloat()).coerceIn(0f, 0.92f))
            }

            if (signatures.size < 3) {
                throw IllegalStateException("Could not decode enough frames to detect camera cuts.")
            }

            val coarseCuts = detectCutsFromSignatures(signatures, minShotMs = MIN_CUT_GAP_MS)

            // Refine each coarse cut between its neighbors using 2 binary-search steps
            val refined = coarseCuts.map { coarseRelMs ->
                coroutineContext.ensureActive()
                refineCutTimestamp(
                    retriever = retriever,
                    clipStartMs = safeStart,
                    loRelMs = (coarseRelMs - intervalMs).coerceAtLeast(0L),
                    hiRelMs = (coarseRelMs + intervalMs).coerceAtMost(durationMs)
                )
            }
            onProgress(1f)
            refined
                .filter { it in MIN_CUT_GAP_MS..(durationMs - MIN_CUT_GAP_MS) }
                .distinct()
                .sorted()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            throw IllegalStateException(
                e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Camera cut detection failed (${e.javaClass.simpleName}).",
                e
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Pure cut detector operating directly on pre-extracted frame signatures.
     * Detects hard spikes in BOTH color histogram L1 distance and downsampled luma difference.
     */
    fun detectCutsFromSignatures(
        signatures: List<FrameCutSignature>,
        minShotMs: Long = MIN_CUT_GAP_MS
    ): List<Long> {
        if (signatures.size < 2) return emptyList()
        val histDiffs = FloatArray(signatures.size - 1)
        val lumaDiffs = FloatArray(signatures.size - 1)
        for (i in 0 until signatures.lastIndex) {
            histDiffs[i] = histogramL1Distance(signatures[i].rgbHistogram, signatures[i + 1].rgbHistogram)
            lumaDiffs[i] = meanAbsDiff(signatures[i].lumaGrid, signatures[i + 1].lumaGrid)
        }

        val candidates = mutableListOf<Pair<Long, Float>>()
        for (i in histDiffs.indices) {
            val h = histDiffs[i]
            val l = lumaDiffs[i]
            if (h < HIST_DIFF_THRESHOLD || l < LUMA_DIFF_THRESHOLD) continue

            // Compare against immediate neighbors to reject sustained fades / fast pans
            val left = if (i > 0) histDiffs[i - 1] else 0f
            val right = if (i < histDiffs.lastIndex) histDiffs[i + 1] else 0f
            val localBaseline = maxOf(0.08f, (left + right) * 0.5f)
            if (h < localBaseline * SPIKE_RATIO_THRESHOLD && h < 1.15f) continue

            val score = h + l * 1.5f
            val cutTimeMs = (signatures[i].timeMs + signatures[i + 1].timeMs) / 2L
            candidates.add(cutTimeMs to score)
        }

        // Enforce minShotMs spacing keeping the strongest spike inside any window
        val selected = mutableListOf<Pair<Long, Float>>()
        for (cand in candidates.sortedBy { it.first }) {
            val last = selected.lastOrNull()
            if (last != null && cand.first - last.first < minShotMs) {
                if (cand.second > last.second) {
                    selected[selected.lastIndex] = cand
                }
            } else {
                selected.add(cand)
            }
        }
        return selected.map { it.first }
    }

    private fun refineCutTimestamp(
        retriever: MediaMetadataRetriever,
        clipStartMs: Long,
        loRelMs: Long,
        hiRelMs: Long
    ): Long {
        var lo = loRelMs
        var hi = hiRelMs
        if (hi - lo <= 60L) return (lo + hi) / 2L

        val loBmp = readSmallFrame(retriever, (clipStartMs + lo) * 1000L, closest = true) ?: return (lo + hi) / 2L
        val loSig = buildSignature(lo, loBmp).also { loBmp.recycle() }

        repeat(2) {
            if (hi - lo <= 60L) return@repeat
            val mid = (lo + hi) / 2L
            val midBmp = readSmallFrame(retriever, (clipStartMs + mid) * 1000L, closest = true) ?: return mid
            val midSig = buildSignature(mid, midBmp).also { midBmp.recycle() }
            val diffFromLo = histogramL1Distance(loSig.rgbHistogram, midSig.rgbHistogram)
            if (diffFromLo >= HIST_DIFF_THRESHOLD * 0.65f) {
                hi = mid
            } else {
                lo = mid
            }
        }
        return (lo + hi) / 2L
    }

    private fun readSmallFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        closest: Boolean = false
    ): Bitmap? {
        val opt = if (closest) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(timeUs.coerceAtLeast(0L), opt, SAMPLE_W, SAMPLE_H)
        } else {
            retriever.getFrameAtTime(timeUs.coerceAtLeast(0L), opt)
        } ?: return null
        return if (raw.width != SAMPLE_W || raw.height != SAMPLE_H) {
            Bitmap.createScaledBitmap(raw, SAMPLE_W, SAMPLE_H, false).also {
                if (it !== raw) raw.recycle()
            }
        } else {
            raw
        }
    }

    internal fun buildSignatureFromPixels(
        timeMs: Long,
        pixels: IntArray,
        width: Int,
        height: Int
    ): FrameCutSignature {
        val hist = FloatArray(HIST_TOTAL_BINS)
        val total = (width * height).coerceAtLeast(1)
        val grid = FloatArray(GRID_W * GRID_H)
        val gridCounts = IntArray(GRID_W * GRID_H)

        for (y in 0 until height) {
            val gy = (y * GRID_H / height).coerceIn(0, GRID_H - 1)
            for (x in 0 until width) {
                val px = pixels[y * width + x]
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                hist[(r * HIST_BINS_PER_CHANNEL / 256).coerceIn(0, HIST_BINS_PER_CHANNEL - 1)] += 1f
                hist[HIST_BINS_PER_CHANNEL + (g * HIST_BINS_PER_CHANNEL / 256).coerceIn(0, HIST_BINS_PER_CHANNEL - 1)] += 1f
                hist[HIST_BINS_PER_CHANNEL * 2 + (b * HIST_BINS_PER_CHANNEL / 256).coerceIn(0, HIST_BINS_PER_CHANNEL - 1)] += 1f

                val gx = (x * GRID_W / width).coerceIn(0, GRID_W - 1)
                val gIdx = gy * GRID_W + gx
                val luma = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                grid[gIdx] += luma
                gridCounts[gIdx]++
            }
        }
        val normDenom = (total * 3f).coerceAtLeast(1f)
        for (i in hist.indices) hist[i] /= normDenom
        for (i in grid.indices) {
            if (gridCounts[i] > 0) grid[i] /= gridCounts[i].toFloat()
        }
        return FrameCutSignature(timeMs = timeMs, rgbHistogram = hist, lumaGrid = grid)
    }

    private fun buildSignature(timeMs: Long, bmp: Bitmap): FrameCutSignature {
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        return buildSignatureFromPixels(timeMs, pixels, w, h)
    }

    private fun histogramL1Distance(a: FloatArray, b: FloatArray): Float {
        val n = minOf(a.size, b.size)
        var sum = 0f
        for (i in 0 until n) sum += abs(a[i] - b[i])
        return sum
    }

    private fun meanAbsDiff(a: FloatArray, b: FloatArray): Float {
        val n = minOf(a.size, b.size)
        if (n == 0) return 0f
        var sum = 0f
        for (i in 0 until n) sum += abs(a[i] - b[i])
        return sum / n.toFloat()
    }
}
