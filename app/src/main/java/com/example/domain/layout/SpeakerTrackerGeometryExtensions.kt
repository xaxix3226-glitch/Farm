package com.example.domain.layout

import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.ui.geometry.Rect as ComposeRect
import com.example.domain.model.NormRect
import com.example.domain.model.VideoWindow
import com.example.util.CropRect

/**
 * Universal geometry accessors and extensions for SpeakerTracker and layout calculations.
 * Ensures `centerX` and `centerY` resolve seamlessly regardless of whether the target
 * is a NormRect, CropRect, Android RectF/Rect, Compose Rect, or VideoWindow.
 */

val RectF.centerX: Float get() = centerX()
val RectF.centerY: Float get() = centerY()

val Rect.centerX: Float get() = exactCenterX()
val Rect.centerY: Float get() = exactCenterY()

val ComposeRect.centerX: Float get() = center.x
val ComposeRect.centerY: Float get() = center.y

val VideoWindow.centerX: Float get() = panX
val VideoWindow.centerY: Float get() = positionY

fun centerY(top: Float, bottom: Float): Float = (top + bottom) * 0.5f
fun centerX(left: Float, right: Float): Float = (left + right) * 0.5f
fun centerY(rect: NormRect): Float = rect.centerY
fun centerX(rect: NormRect): Float = rect.centerX
fun centerY(rect: RectF): Float = rect.centerY()
fun centerX(rect: RectF): Float = rect.centerX()
fun centerY(rect: CropRect): Float = rect.centerY
fun centerX(rect: CropRect): Float = rect.centerX
