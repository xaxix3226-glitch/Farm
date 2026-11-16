package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class ScalerQuality(val label: String) {
    HIGH("High"),
    STANDARD("Standard")
}

@Serializable
enum class PerformanceMode(val label: String) {
    AUTO("Auto"),
    HIGH("High"),
    LOW("Low")
}

@Serializable
enum class SharpeningMode(val label: String) {
    AUTO("Auto"),
    OFF("Off"),
    CUSTOM("Custom")
}

@Serializable
enum class EncodingQualityPreset(
    val label: String,
    val base1080p30BitrateBps: Int,
    val description: String
) {
    STANDARD("Standard", 8_000_000, "~8 Mbps"),
    HIGH("High", 14_000_000, "~14 Mbps"),
    MAX("Max", 20_000_000, "~20+ Mbps")
}

@Serializable
data class SourceVideoInfo(
    val width: Int = 1920,
    val height: Int = 1080,
    val frameRate: Float = 30f,
    val bitrateBps: Long = 0L,
    val rotationDeg: Int = 0
) {
    val isLandscape: Boolean get() = width > height
    val shortEdgePx: Int get() = minOf(width, height)
}
