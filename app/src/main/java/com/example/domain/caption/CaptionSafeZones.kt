package com.example.domain.caption

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * TikTok / Instagram Reels / YouTube Shorts platform UI safe-zone geometry in normalized [0..1]
 * frame coordinates. Used identically for safe-zone overlay visualization and live drag warnings.
 */
object CaptionSafeZones {

    const val DEFAULT_SAFE_CAPTION_X: Float = 0.50f
    const val DEFAULT_SAFE_CAPTION_Y: Float = 0.62f

    const val SAFE_MIN_X: Float = 0.05f
    const val SAFE_MAX_X: Float = 0.80f
    const val SAFE_MIN_Y: Float = 0.12f
    const val SAFE_MAX_Y: Float = 0.75f

    data class UnsafeZoneRect(
        val id: String,
        val label: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    )

    data class SafeZoneCheckResult(
        val inUnsafeZone: Boolean,
        val violatedLabels: List<String>
    )

    /**
     * Returns platform UI obstruction zones covering TikTok, Reels, and Shorts overlays:
     * - Top bar (navigation tabs, search, notch)
     * - Right-side engagement buttons column (like, comment, share, sound)
     * - Bottom caption, profile handle, and audio ticker area
     */
    fun getUnsafeZones(aspectWidth: Int = 9, aspectHeight: Int = 16): List<UnsafeZoneRect> {
        val isLandscape = aspectWidth > aspectHeight
        val topBottom = if (isLandscape) 0.13f else 0.11f
        val rightLeft = if (isLandscape) 0.86f else 0.81f
        val bottomTop = if (isLandscape) 0.78f else 0.76f
        return listOf(
            UnsafeZoneRect(
                id = "top_bar",
                label = "Top bar",
                left = 0.0f,
                top = 0.0f,
                right = 1.0f,
                bottom = topBottom
            ),
            UnsafeZoneRect(
                id = "right_buttons",
                label = "Right buttons",
                left = rightLeft,
                top = 0.34f,
                right = 1.0f,
                bottom = bottomTop
            ),
            UnsafeZoneRect(
                id = "bottom_caption_profile",
                label = "Bottom caption & profile",
                left = 0.0f,
                top = bottomTop,
                right = 1.0f,
                bottom = 1.0f
            )
        )
    }

    /**
     * Checks if a normalized caption bounding box overlaps any unsafe platform UI zone.
     */
    fun checkBoundingBox(
        normLeft: Float,
        normTop: Float,
        normRight: Float,
        normBottom: Float,
        aspectWidth: Int = 9,
        aspectHeight: Int = 16
    ): SafeZoneCheckResult {
        val zones = getUnsafeZones(aspectWidth, aspectHeight)
        val violated = zones.filter { z ->
            normLeft < z.right && normRight > z.left && normTop < z.bottom && normBottom > z.top
        }.map { it.label }
        return SafeZoneCheckResult(
            inUnsafeZone = violated.isNotEmpty(),
            violatedLabels = violated
        )
    }

    /**
     * Checks if a normalized center point (with default half-box extents) touches an unsafe zone.
     */
    fun checkPoint(
        normX: Float,
        normY: Float,
        aspectWidth: Int = 9,
        aspectHeight: Int = 16
    ): SafeZoneCheckResult {
        val approxHalfW = 0.22f
        val approxHalfH = 0.045f
        return checkBoundingBox(
            normLeft = (normX - approxHalfW).coerceIn(0f, 1f),
            normTop = (normY - approxHalfH).coerceIn(0f, 1f),
            normRight = (normX + approxHalfW).coerceIn(0f, 1f),
            normBottom = (normY + approxHalfH).coerceIn(0f, 1f),
            aspectWidth = aspectWidth,
            aspectHeight = aspectHeight
        )
    }

    /**
     * Clamps a caption position cleanly inside reasonable frame bounds (and optionally safe bounds).
     */
    fun clampCaptionPosition(
        normX: Float,
        normY: Float,
        strictSafeArea: Boolean = false
    ): Pair<Float, Float> {
        return if (strictSafeArea) {
            normX.coerceIn(0.24f, 0.72f) to normY.coerceIn(SAFE_MIN_Y + 0.04f, SAFE_MAX_Y - 0.02f)
        } else {
            normX.coerceIn(0.10f, 0.90f) to normY.coerceIn(0.10f, 0.88f)
        }
    }

    /**
     * Draws translucent TikTok/Reels/Shorts unsafe zones onto a Compose DrawScope.
     * Switches to red warning highlight when [isWarning] is true (e.g. captions dragged into zone).
     */
    fun drawSafeZones(
        drawScope: DrawScope,
        isWarning: Boolean,
        aspectWidth: Int = 9,
        aspectHeight: Int = 16
    ) {
        val w = drawScope.size.width
        val h = drawScope.size.height
        if (w <= 0f || h <= 0f) return

        val fillColor = if (isWarning) {
            Color(0x55EF4444)
        } else {
            Color(0x38F59E0B)
        }
        val strokeColor = if (isWarning) {
            Color(0xCCEF4444)
        } else {
            Color(0x99F59E0B)
        }

        val zones = getUnsafeZones(aspectWidth, aspectHeight)
        zones.forEach { z ->
            val topLeft = Offset(z.left * w, z.top * h)
            val rectSize = Size((z.right - z.left) * w, (z.bottom - z.top) * h)
            drawScope.drawRect(
                color = fillColor,
                topLeft = topLeft,
                size = rectSize
            )
            drawScope.drawRect(
                color = strokeColor,
                topLeft = topLeft,
                size = rectSize,
                style = Stroke(width = 2f)
            )
        }
    }
}
