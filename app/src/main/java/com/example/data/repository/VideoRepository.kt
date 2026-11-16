package com.example.data.repository

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.data.model.DeviceVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

class VideoRepository(private val context: Context) {

    suspend fun queryDeviceVideos(): List<DeviceVideo> = withContext(Dispatchers.IO) {
        val videos = mutableListOf<DeviceVideo>()

        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT
        )

        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

        try {
            val cursor: Cursor? = context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )

            cursor?.use {
                val idCol = it.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val dateCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val wCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val hCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)

                while (it.moveToNext()) {
                    val id = it.getLong(idCol)
                    val name = it.getString(nameCol) ?: "Video_$id"
                    val duration = it.getLong(durCol)
                    val size = it.getLong(sizeCol)
                    val dateAdded = it.getLong(dateCol)
                    val width = it.getInt(wCol).let { w -> if (w > 0) w else 1920 }
                    val height = it.getInt(hCol).let { h -> if (h > 0) h else 1080 }

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        id
                    ).toString()

                    // Include valid duration videos
                    if (duration > 1000) {
                        videos.add(
                            DeviceVideo(
                                id = id,
                                uri = contentUri,
                                title = name,
                                durationMs = duration,
                                sizeBytes = size,
                                dateAdded = dateAdded,
                                width = width,
                                height = height,
                                isSample = false
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        videos
    }

    suspend fun enrichVideoMetadata(video: DeviceVideo): DeviceVideo = withContext(Dispatchers.IO) {
        val probed = probeVideoDetails(Uri.parse(video.uri))
        video.copy(
            width = if (probed.width > 0) probed.width else video.width,
            height = if (probed.height > 0) probed.height else video.height,
            durationMs = if (probed.durationMs > 0L) probed.durationMs else video.durationMs,
            frameRate = if (probed.frameRate > 0f) probed.frameRate else video.frameRate,
            bitrateBps = if (probed.bitrateBps > 0L) probed.bitrateBps else video.bitrateBps,
            rotationDeg = probed.rotationDeg
        )
    }

    private data class ProbedDetails(
        val width: Int,
        val height: Int,
        val durationMs: Long,
        val frameRate: Float,
        val bitrateBps: Long,
        val rotationDeg: Int
    )

    private fun probeVideoDetails(uri: Uri): ProbedDetails {
        var durationMs = 0L
        var width = 0
        var height = 0
        var frameRate = 0f
        var bitrateBps = 0L
        var rotationDeg = 0

        var retriever: MediaMetadataRetriever? = null
        try {
            retriever = MediaMetadataRetriever()
            if (uri.scheme == "file") {
                retriever.setDataSource(uri.path)
            } else {
                retriever.setDataSource(context, uri)
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.let { if (it > 0) durationMs = it }
            rotationDeg = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            if (rawW > 0 && rawH > 0) {
                if (rotationDeg == 90 || rotationDeg == 270) {
                    width = rawH
                    height = rawW
                } else {
                    width = rawW
                    height = rawH
                }
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toLongOrNull()?.let { if (it > 0) bitrateBps = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                ?.toFloatOrNull()?.let { if (it > 1f) frameRate = it }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            try {
                retriever?.release()
            } catch (_: Exception) {}
        }

        // MediaExtractor fallback for exact container frame rate / bitrate when retriever omits them
        if (frameRate <= 1f || bitrateBps <= 0L || width <= 0) {
            var extractor: MediaExtractor? = null
            try {
                extractor = MediaExtractor()
                if (uri.scheme == "file") {
                    uri.path?.let { extractor.setDataSource(it) }
                } else {
                    extractor.setDataSource(context, uri, null)
                }
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/")) {
                        if (frameRate <= 1f && fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            val fps = try {
                                fmt.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                            } catch (_: Exception) {
                                try { fmt.getFloat(MediaFormat.KEY_FRAME_RATE) } catch (_: Exception) { 0f }
                            }
                            if (fps > 1f) frameRate = fps
                        }
                        if (bitrateBps <= 0L && fmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                            val br = fmt.getInteger(MediaFormat.KEY_BIT_RATE).toLong()
                            if (br > 0L) bitrateBps = br
                        }
                        if (width <= 0 && fmt.containsKey(MediaFormat.KEY_WIDTH) && fmt.containsKey(MediaFormat.KEY_HEIGHT)) {
                            val ew = fmt.getInteger(MediaFormat.KEY_WIDTH)
                            val eh = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                            if (rotationDeg == 90 || rotationDeg == 270) {
                                width = eh
                                height = ew
                            } else {
                                width = ew
                                height = eh
                            }
                        }
                        break
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    extractor?.release()
                } catch (_: Exception) {}
            }
        }

        return ProbedDetails(
            width = if (width > 0) width else 1920,
            height = if (height > 0) height else 1080,
            durationMs = if (durationMs > 0L) durationMs else 60_000L,
            frameRate = if (frameRate > 1f) frameRate else 30f,
            bitrateBps = bitrateBps,
            rotationDeg = rotationDeg
        )
    }

    suspend fun resolveVideoMetadata(uri: Uri): DeviceVideo = withContext(Dispatchers.IO) {
        var name = "Video_${System.currentTimeMillis()}"
        var sizeBytes = 0L

        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIdx != -1) cursor.getString(nameIdx)?.let { name = it }
                    if (sizeIdx != -1) sizeBytes = cursor.getLong(sizeIdx)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        val probed = probeVideoDetails(uri)

        DeviceVideo(
            id = System.currentTimeMillis(),
            uri = uri.toString(),
            title = name,
            durationMs = probed.durationMs,
            sizeBytes = sizeBytes,
            dateAdded = System.currentTimeMillis() / 1000,
            width = probed.width,
            height = probed.height,
            frameRate = probed.frameRate,
            bitrateBps = probed.bitrateBps,
            rotationDeg = probed.rotationDeg,
            isSample = false
        )
    }

    suspend fun getOrCreateSampleVideo(): DeviceVideo = withContext(Dispatchers.IO) {
        val sampleFile = File(context.cacheDir, "clip_farm_sample_podcast.mp4")
        if (!sampleFile.exists() || sampleFile.length() < 1024) {
            try {
                generateSampleMp4(sampleFile)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        val uri = Uri.fromFile(sampleFile).toString()
        DeviceVideo(
            id = 999999L,
            uri = uri,
            title = "Tech Founders Podcast #42.mp4",
            durationMs = 90_000L, // 1m 30s sample
            sizeBytes = sampleFile.length(),
            dateAdded = System.currentTimeMillis() / 1000,
            width = 1920,
            height = 1080,
            frameRate = 30f,
            bitrateBps = 1_000_000L,
            rotationDeg = 0,
            isSample = true
        )
    }

    fun isUriReadable(uriString: String): Boolean {
        return try {
            val uri = Uri.parse(uriString)
            if (uriString.startsWith("file://")) {
                val f = File(uri.path ?: "")
                f.exists() && f.canRead()
            } else {
                context.contentResolver.openInputStream(uri)?.use { true } ?: false
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun generateSampleMp4(outputFile: File) {
        val width = 640
        val height = 360
        val bitRate = 1_000_000
        val frameRate = 30
        val durationSec = 15
        val totalFrames = durationSec * frameRate

        var muxer: MediaMuxer? = null
        var encoder: MediaCodec? = null

        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var videoTrackIndex = -1
            var muxerStarted = false

            val bufferInfo = MediaCodec.BufferInfo()
            val yuv = ByteArray(width * height * 3 / 2)

            for (frame in 0 until totalFrames) {
                // Generate colorful animation frame in YUV
                val t = frame.toDouble() / frameRate
                val yVal = (128 + 100 * Math.sin(t * 3.0)).toInt().toByte()
                val uVal = (128 + 80 * Math.cos(t * 2.0)).toInt().toByte()
                val vVal = (128 + 60 * Math.sin(t * 4.0)).toInt().toByte()

                val ySize = width * height
                val uvSize = ySize / 4
                yuv.fill(yVal, 0, ySize)
                yuv.fill(uVal, ySize, ySize + uvSize)
                yuv.fill(vVal, ySize + uvSize, yuv.size)

                val inputIndex = encoder.dequeueInputBuffer(10000)
                if (inputIndex >= 0) {
                    val inputBuffer: ByteBuffer? = encoder.getInputBuffer(inputIndex)
                    inputBuffer?.clear()
                    inputBuffer?.put(yuv)
                    val ptsUs = (frame * 1_000_000L / frameRate)
                    encoder.queueInputBuffer(inputIndex, 0, yuv.size, ptsUs, if (frame == totalFrames - 1) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                }

                var outIndex = encoder.dequeueOutputBuffer(bufferInfo, 10000)
                while (outIndex >= 0) {
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        bufferInfo.size = 0
                    }
                    if (bufferInfo.size > 0) {
                        if (!muxerStarted) {
                            videoTrackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        val encodedData = encoder.getOutputBuffer(outIndex)
                        if (encodedData != null) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(videoTrackIndex, encodedData, bufferInfo)
                        }
                    }
                    encoder.releaseOutputBuffer(outIndex, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        break
                    }
                    outIndex = encoder.dequeueOutputBuffer(bufferInfo, 1000)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            try {
                encoder?.stop()
                encoder?.release()
            } catch (e: Exception) { }
            try {
                muxer?.stop()
                muxer?.release()
            } catch (e: Exception) { }
        }
    }
}
