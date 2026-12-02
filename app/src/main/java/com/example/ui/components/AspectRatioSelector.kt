package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.AspectRatio
import com.example.ui.theme.Accent
import com.example.ui.theme.AppMotion
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Ground
import com.example.ui.theme.Raised
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Row of interactive Material 3 aspect ratio buttons (9:16, 4:5, 1:1, 16:9)
 * with proportional aspect frame previews and 48dp touch targets.
 */
@Composable
fun AspectRatioSelector(
    selectedAspect: AspectRatio,
    onSelectAspect: (AspectRatio) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = "Aspect Ratio",
    itemBackground: Color = Ground
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("aspect_ratio_selector"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (!title.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary
                )
                Text(
                    text = "${selectedAspect.shortLabel} (${selectedAspect.width}×${selectedAspect.height})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Accent
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AspectRatio.entries.forEach { option ->
                val isSelected = option == selectedAspect
                val shape = RoundedCornerShape(12.dp)
                val borderColor = if (isSelected) Accent else DividerColor
                val containerColor = if (isSelected) Raised else itemBackground

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .clip(shape)
                        .background(containerColor)
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = borderColor,
                            shape = shape
                        )
                        .semantics(mergeDescendants = true) {
                            role = Role.RadioButton
                            selected = isSelected
                            contentDescription = "Select ${option.shortLabel} aspect ratio"
                        }
                        .clickable { onSelectAspect(option) }
                        .padding(vertical = 4.dp, horizontal = 4.dp)
                        .testTag("aspect_ratio_button_${option.name.lowercase()}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    AspectProportionIcon(
                        aspect = option,
                        tint = if (isSelected) Accent else TextSecondary
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = option.shortLabel,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) Accent else TextPrimary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun AspectProportionIcon(
    aspect: AspectRatio,
    tint: Color
) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val maxDim = size.minDimension * 0.86f
        val r = aspect.ratio
        val w: Float
        val h: Float
        if (r >= 1f) {
            w = maxDim
            h = (maxDim / r).coerceAtLeast(maxDim * 0.42f)
        } else {
            h = maxDim
            w = (maxDim * r).coerceAtLeast(maxDim * 0.42f)
        }
        val left = (size.width - w) / 2f
        val top = (size.height - h) / 2f
        drawRoundRect(
            color = tint,
            topLeft = Offset(left, top),
            size = Size(w, h),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = 1.6.dp.toPx())
        )
    }
}

/**
 * Fits a preview crop area dynamically inside available parent bounds with exact [aspect.ratio],
 * smoothly animating aspect changes while respecting the system "Remove animations" setting.
 */
@Composable
fun AspectRatioPreviewContainer(
    aspect: AspectRatio,
    modifier: Modifier = Modifier,
    frameModifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val animationsEnabled = AppMotion.rememberAnimationsEnabled()
    val animatedRatio by animateFloatAsState(
        targetValue = aspect.ratio,
        animationSpec = if (animationsEnabled) tween(durationMillis = 200) else snap(),
        label = "previewAspectRatio"
    )

    BoxWithConstraints(
        modifier = modifier.clipToBounds(),
        contentAlignment = Alignment.Center
    ) {
        val containerAspect = if (maxHeight > 0.dp) maxWidth / maxHeight else 1f
        val fitModifier = if (animatedRatio >= containerAspect) {
            Modifier
                .fillMaxWidth()
                .aspectRatio(animatedRatio, matchHeightConstraintsFirst = false)
        } else {
            Modifier
                .fillMaxHeight()
                .aspectRatio(animatedRatio, matchHeightConstraintsFirst = true)
        }

        Box(
            modifier = fitModifier.then(frameModifier),
            content = content
        )
    }
}
