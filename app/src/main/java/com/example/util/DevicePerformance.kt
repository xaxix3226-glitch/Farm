package com.example.util

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import com.example.domain.model.PerformanceMode
import com.example.domain.model.ScalerQuality

data class ScalerResolution(
    val quality: ScalerQuality,
    val autoDowngradeNotice: String? = null
)

/**
 * Hardware capability and low-end device checks used to govern Quality Scaler defaults
 * and optional HEVC encoding availability.
 */
object DevicePerformance {

    // 2.5 GB = 2.5 * 1024^3 bytes
    private const val LOW_RAM_THRESHOLD_BYTES = 2_684_354_560L

    fun isWeakDevice(context: Context): Boolean {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return false
            if (am.isLowRamDevice) return true
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            val totalRam = memInfo.totalMem
            totalRam in 1L until LOW_RAM_THRESHOLD_BYTES
        } catch (t: Throwable) {
            AppErrorReporter.report("DevicePerformance.isWeakDevice", t, AppErrorSeverity.WARNING, showBanner = false)
            false
        }
    }

    fun resolveScalerQuality(
        context: Context,
        performanceMode: PerformanceMode
    ): ScalerResolution {
        return when (performanceMode) {
            PerformanceMode.HIGH -> ScalerResolution(ScalerQuality.HIGH, null)
            PerformanceMode.LOW -> ScalerResolution(
                quality = ScalerQuality.STANDARD,
                autoDowngradeNotice = "Low performance mode uses Standard bilinear scaling to keep previews & exports smooth."
            )
            PerformanceMode.AUTO -> {
                if (isWeakDevice(context)) {
                    ScalerResolution(
                        quality = ScalerQuality.STANDARD,
                        autoDowngradeNotice = "Standard scaler enabled automatically for smoother performance on this device."
                    )
                } else {
                    ScalerResolution(ScalerQuality.HIGH, null)
                }
            }
        }
    }

    fun resolveVideoEncoderName(mimeType: String): String? {
        return try {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val matching = codecList.codecInfos.filter { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
            }
            val hardwarePreferred = matching.firstOrNull { info ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.isHardwareAccelerated
                } else {
                    val lower = info.name.lowercase()
                    !lower.startsWith("omx.google.") && !lower.startsWith("c2.android.")
                }
            }
            (hardwarePreferred ?: matching.firstOrNull())?.name
        } catch (t: Throwable) {
            AppErrorReporter.report("DevicePerformance.resolveVideoEncoderName", t, AppErrorSeverity.WARNING, showBanner = false)
            null
        }
    }

    fun isHardwareHevcEncoderAvailable(): Boolean {
        return try {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            codecList.codecInfos.any { info ->
                if (!info.isEncoder) return@any false
                if (!info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true) }) {
                    return@any false
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.isHardwareAccelerated
                } else {
                    val name = info.name.lowercase()
                    !name.startsWith("omx.google.") && !name.startsWith("c2.android.")
                }
            }
        } catch (t: Throwable) {
            AppErrorReporter.report("DevicePerformance.isHardwareHevcEncoderAvailable", t, AppErrorSeverity.WARNING, showBanner = false)
            false
        }
    }

    fun isH264HighProfileSupported(): Boolean {
        return try {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            codecList.codecInfos.any { info ->
                if (!info.isEncoder) return@any false
                val supportsAvc = info.supportedTypes.any {
                    it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true)
                }
                if (!supportsAvc) return@any false
                val caps = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                caps.profileLevels.any {
                    it.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh
                }
            }
        } catch (t: Throwable) {
            AppErrorReporter.report("DevicePerformance.isH264HighProfileSupported", t, AppErrorSeverity.WARNING, showBanner = false)
            false
        }
    }
}
