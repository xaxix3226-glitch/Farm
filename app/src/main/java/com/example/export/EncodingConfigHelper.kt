package com.example.export

import android.content.Context
import android.media.MediaCodecInfo
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.VideoEncoderSettings
import com.example.domain.model.EncodingQualityPreset
import com.example.util.DevicePerformance
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure encoding configuration math and Media3 Transformer encoder factory builder.
 */
object EncodingConfigHelper {

    private const val REFERENCE_PIXELS = 1080f * 1920f
    private const val REFERENCE_FPS = 30f

    /**
     * Scales preset bitrate (8 / 14 / 20 Mbps at 1080x1920 @ 30 fps) proportionally with
     * output pixel count and source frame rate.
     */
    fun computeTargetBitrateBps(
        preset: EncodingQualityPreset,
        outW: Int,
        outH: Int,
        frameRate: Float,
        useHevc: Boolean
    ): Int {
        val safeW = outW.coerceAtLeast(360)
        val safeH = outH.coerceAtLeast(360)
        val pixelFactor = ((safeW.toLong() * safeH.toLong()).toFloat() / REFERENCE_PIXELS)
            .coerceIn(0.35f, 2.5f)
        val safeFps = (if (frameRate > 1f) frameRate else REFERENCE_FPS).coerceIn(24f, 120f)
        // At 30 fps -> 1.0x; at 60 fps -> 1.6x (e.g. Max becomes ~32 Mbps instead of capping at 20 Mbps)
        val fpsFactor = (0.4f + 0.6f * (safeFps / REFERENCE_FPS)).coerceIn(0.85f, 2.2f)

        val baseBps = preset.base1080p30BitrateBps.toFloat()
        val raw = (baseBps * pixelFactor * fpsFactor).roundToInt()
        val hevcAdjusted = if (useHevc && preset == EncodingQualityPreset.MAX) {
            // Preserve crisp high bitrate while giving HEVC efficiency headroom
            (raw * 0.90f).roundToInt()
        } else {
            raw
        }
        return hevcAdjusted.coerceIn(2_500_000, 60_000_000)
    }

    fun formatBitrateMbps(bitrateBps: Int): String {
        val mbps = bitrateBps / 1_000_000f
        return if (mbps >= 10f) {
            String.format(Locale.US, "%.0f Mbps", mbps)
        } else {
            String.format(Locale.US, "%.1f Mbps", mbps)
        }
    }

    fun resolveVideoMimeType(preset: EncodingQualityPreset, useHevc: Boolean): String {
        return if (preset == EncodingQualityPreset.MAX &&
            useHevc &&
            DevicePerformance.isHardwareHevcEncoderAvailable()
        ) {
            MimeTypes.VIDEO_H265
        } else {
            MimeTypes.VIDEO_H264
        }
    }

    @OptIn(UnstableApi::class)
    fun buildVideoEncoderFactory(
        context: Context,
        preset: EncodingQualityPreset,
        outW: Int,
        outH: Int,
        frameRate: Float,
        useHevc: Boolean
    ): DefaultEncoderFactory {
        val targetBitrate = computeTargetBitrateBps(preset, outW, outH, frameRate, useHevc)
        val effectiveMime = resolveVideoMimeType(preset, useHevc)

        val encoderSettingsBuilder = VideoEncoderSettings.Builder()
            .setBitrate(targetBitrate)
            .setiFrameIntervalSeconds(1f)

        if (effectiveMime == MimeTypes.VIDEO_H264 && DevicePerformance.isH264HighProfileSupported()) {
            val pixels = outW.toLong() * outH.toLong()
            val level = when {
                pixels >= 1440L * 2560L || frameRate >= 50f -> MediaCodecInfo.CodecProfileLevel.AVCLevel5
                else -> MediaCodecInfo.CodecProfileLevel.AVCLevel42
            }
            encoderSettingsBuilder.setEncodingProfileLevel(
                MediaCodecInfo.CodecProfileLevel.AVCProfileHigh,
                level
            )
        }

        return DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(encoderSettingsBuilder.build())
            .setEnableFallback(true)
            .build()
    }
}
