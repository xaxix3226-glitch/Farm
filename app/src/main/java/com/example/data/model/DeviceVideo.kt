package com.example.data.model

data class DeviceVideo(
    val id: Long,
    val uri: String,
    val title: String,
    val durationMs: Long,
    val sizeBytes: Long = 0L,
    val dateAdded: Long = 0L,
    val width: Int = 1920,
    val height: Int = 1080,
    val frameRate: Float = 30f,
    val bitrateBps: Long = 0L,
    val rotationDeg: Int = 0,
    val isSample: Boolean = false
)
