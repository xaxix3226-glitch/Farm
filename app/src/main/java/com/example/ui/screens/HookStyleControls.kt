package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.HookEntranceAnimation
import com.example.domain.model.HookPositionPreset
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.ui.components.HookColorPresets
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun HookStyleControlsSection(
    hookTitle: HookTitle,
    currentFontLabel: String,
    onUpdateHook: ((HookTitle) -> HookTitle) -> Unit,
    onOpenFontPicker: () -> Unit,
    onPickCustomTextColor: () -> Unit,
    onPickCustomTextGradientEnd: () -> Unit,
    onPickCustomBoxColor: () -> Unit,
    onPickCustomBoxGradientEnd: () -> Unit
) {
    val controlsEnabled = hookTitle.enabled

    // Position, Duration & Entrance Card
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Animation,
                contentDescription = "Placement and timing",
                tint = Accent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Placement & Timing",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.weight(1f))
            if (hookTitle.positionPreset == HookPositionPreset.CUSTOM) {
                Text(
                    text = "Dragged custom",
                    fontSize = 11.sp,
                    color = Accent,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("hook_pos_custom_badge")
                )
            } else {
                Text(
                    text = "Drag on video or tap preset",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
        }

        // Position presets (Top / Middle / Bottom)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                HookPositionPreset.TOP,
                HookPositionPreset.MIDDLE,
                HookPositionPreset.BOTTOM
            ).forEach { preset ->
                val selected = hookTitle.positionPreset == preset
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) Accent else Raised,
                    border = BorderStroke(1.dp, if (selected) Accent else DividerColor),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = controlsEnabled) {
                            onUpdateHook {
                                it.copy(
                                    positionPreset = preset,
                                    positionX = 0.5f,
                                    positionY = preset.defaultY,
                                    useCustomStyling = true
                                )
                            }
                        }
                        .testTag("hook_pos_${preset.name.lowercase()}")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = preset.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) OnAccent else TextPrimary
                        )
                    }
                }
            }
        }

        // Duration slider (2.0s - 6.0s)
        val resolvedDurSec = (hookTitle.durationSec
            ?: when (val d = hookTitle.durationMode) {
                is HookTitleDuration.FirstSeconds -> d.seconds.toFloat()
                is HookTitleDuration.WholeClip -> 5f
            }).coerceIn(2f, 6f)

        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Duration", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Text(
                    text = String.format(Locale.US, "%.1fs", resolvedDurSec),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Accent,
                    modifier = Modifier.testTag("hook_duration_value")
                )
            }
            Slider(
                value = resolvedDurSec,
                onValueChange = { raw ->
                    val snapped = (raw * 2f).roundToInt() / 2f
                    val clamped = snapped.coerceIn(2f, 6f)
                    onUpdateHook {
                        it.copy(
                            durationSec = clamped,
                            durationMode = HookTitleDuration.FirstSeconds(clamped.roundToInt()),
                            useCustomStyling = true
                        )
                    }
                },
                valueRange = 2f..6f,
                steps = 7,
                enabled = controlsEnabled,
                colors = SliderDefaults.colors(
                    thumbColor = Accent,
                    activeTrackColor = Accent,
                    inactiveTrackColor = Raised
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("hook_duration_slider")
            )
        }

        // Entrance animation (None / Fade / Pop / Slide)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Entrance Animation", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HookEntranceAnimation.entries.forEach { anim ->
                    val selected = hookTitle.entranceAnimation == anim
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) Accent else Raised,
                        border = BorderStroke(1.dp, if (selected) Accent else DividerColor),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = controlsEnabled) {
                                onUpdateHook {
                                    it.copy(entranceAnimation = anim, useCustomStyling = true)
                                }
                            }
                            .testTag("hook_entrance_${anim.name.lowercase()}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = anim.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) OnAccent else TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }

    // Typography, Text Color, Size & Opacity Card
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.TextFields,
                contentDescription = "Typography and text style",
                tint = Accent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Font, Size & Text Color",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        }

        // Font selector row (same bundled fonts as captions)
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = Raised,
            border = BorderStroke(1.dp, DividerColor),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = controlsEnabled, onClick = onOpenFontPicker)
                .testTag("hook_font_button")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Font", fontSize = 12.sp, color = TextSecondary)
                Text(
                    text = currentFontLabel,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Size & Opacity sliders
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Size", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Text(
                    text = String.format(Locale.US, "%.0f%%", hookTitle.sizeScale * 100f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Accent
                )
            }
            Slider(
                value = hookTitle.sizeScale.coerceIn(0.6f, 1.8f),
                onValueChange = { scale ->
                    onUpdateHook { it.copy(sizeScale = scale.coerceIn(0.6f, 1.8f), useCustomStyling = true) }
                },
                valueRange = 0.6f..1.8f,
                enabled = controlsEnabled,
                colors = SliderDefaults.colors(
                    thumbColor = Accent,
                    activeTrackColor = Accent,
                    inactiveTrackColor = Raised
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("hook_size_slider")
            )
        }

        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Opacity", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Text(
                    text = String.format(Locale.US, "%.0f%%", hookTitle.opacity * 100f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Accent
                )
            }
            Slider(
                value = hookTitle.opacity.coerceIn(0.15f, 1.0f),
                onValueChange = { op ->
                    onUpdateHook { it.copy(opacity = op.coerceIn(0.15f, 1.0f), useCustomStyling = true) }
                },
                valueRange = 0.15f..1.0f,
                enabled = controlsEnabled,
                colors = SliderDefaults.colors(
                    thumbColor = Accent,
                    activeTrackColor = Accent,
                    inactiveTrackColor = Raised
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("hook_opacity_slider")
            )
        }

        // Rotation slider (-45° to +45° — Rule 23: rotation only for added text items)
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Rotation", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Text(
                    text = String.format(Locale.US, "%+.0f°", hookTitle.rotationDeg),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Accent
                )
            }
            Slider(
                value = hookTitle.rotationDeg.coerceIn(-45f, 45f),
                onValueChange = { deg ->
                    onUpdateHook { it.copy(rotationDeg = deg.coerceIn(-45f, 45f), useCustomStyling = true) }
                },
                valueRange = -45f..45f,
                enabled = controlsEnabled,
                colors = SliderDefaults.colors(
                    thumbColor = Accent,
                    activeTrackColor = Accent,
                    inactiveTrackColor = Raised
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("hook_rotation_slider")
            )
        }

        // Text solid & gradient swatches + full picker
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Text Color", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Raised,
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = controlsEnabled, onClick = onPickCustomTextColor)
                        .testTag("hook_text_custom_color_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Palette,
                            contentDescription = "Pick custom text color",
                            tint = Accent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text("Picker", fontSize = 11.sp, color = TextPrimary, fontWeight = FontWeight.Medium)
                    }
                }
                if (hookTitle.textGradientEndColor != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Raised,
                        border = BorderStroke(1.dp, Accent.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = controlsEnabled, onClick = onPickCustomTextGradientEnd)
                            .testTag("hook_text_gradient_end_color_button")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Grad End", fontSize = 11.sp, color = Accent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HookColorPresets.textSolidColors.forEachIndexed { idx, col ->
                val isSelected = hookTitle.textGradientEndColor == null &&
                    (hookTitle.textColor and 0xFFFFFFL) == (col and 0xFFFFFFL)
                ColorSwatchCircle(
                    startColor = col,
                    endColor = null,
                    selected = isSelected,
                    enabled = controlsEnabled,
                    testTag = "hook_text_color_swatch_$idx",
                    onClick = {
                        onUpdateHook {
                            it.copy(
                                textColor = col,
                                textGradientEndColor = null,
                                useCustomStyling = true
                            )
                        }
                    }
                )
            }
            HookColorPresets.textGradientPresets.drop(1).forEach { grad ->
                val isSelected = hookTitle.textGradientEndColor == grad.endColor &&
                    (hookTitle.textColor and 0xFFFFFFL) == (grad.startColor and 0xFFFFFFL)
                ColorSwatchCircle(
                    startColor = grad.startColor,
                    endColor = grad.endColor,
                    selected = isSelected,
                    enabled = controlsEnabled,
                    testTag = "hook_text_gradient_${grad.id}",
                    onClick = {
                        onUpdateHook {
                            it.copy(
                                textColor = grad.startColor,
                                textGradientEndColor = grad.endColor,
                                useCustomStyling = true
                            )
                        }
                    }
                )
            }
        }
    }

    // Background / Optional Box Card
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = controlsEnabled) {
                    onUpdateHook { it.copy(boxEnabled = !it.boxEnabled, useCustomStyling = true) }
                },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = "Background box style",
                    tint = Accent,
                    modifier = Modifier.size(16.dp)
                )
                Column {
                    Text(
                        text = "Background Box",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = if (hookTitle.boxEnabled) "Solid or gradient pill behind hook" else "Outline text directly on video",
                        fontSize = 10.sp,
                        color = TextSecondary
                    )
                }
            }
            Switch(
                checked = hookTitle.boxEnabled,
                onCheckedChange = { checked ->
                    onUpdateHook { it.copy(boxEnabled = checked, useCustomStyling = true) }
                },
                enabled = controlsEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Ground,
                    checkedTrackColor = Accent,
                    uncheckedThumbColor = TextSecondary,
                    uncheckedTrackColor = Raised
                ),
                modifier = Modifier.testTag("hook_box_enabled_toggle")
            )
        }

        AnimatedVisibility(visible = hookTitle.boxEnabled) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Box Color & Gradient", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Raised,
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = controlsEnabled, onClick = onPickCustomBoxColor)
                                .testTag("hook_box_custom_color_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Palette,
                                    contentDescription = "Pick custom background color",
                                    tint = Accent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text("Picker", fontSize = 11.sp, color = TextPrimary)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Raised,
                            border = BorderStroke(
                                1.dp,
                                if (hookTitle.boxGradientEndColor != null) Accent else DividerColor
                            ),
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = controlsEnabled, onClick = onPickCustomBoxGradientEnd)
                                .testTag("hook_box_gradient_end_color_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (hookTitle.boxGradientEndColor != null) "Grad End" else "+ Gradient",
                                    fontSize = 11.sp,
                                    color = if (hookTitle.boxGradientEndColor != null) Accent else TextSecondary,
                                    fontWeight = FontWeight.Medium
                                )
                                if (hookTitle.boxGradientEndColor != null) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove box gradient",
                                        tint = TextSecondary,
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clickable(enabled = controlsEnabled) {
                                                onUpdateHook {
                                                    it.copy(boxGradientEndColor = null, useCustomStyling = true)
                                                }
                                            }
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HookColorPresets.boxGradientPresets.forEach { preset ->
                        val isSelected = (hookTitle.boxColor and 0xFFFFFFL) == (preset.startColor and 0xFFFFFFL) &&
                            hookTitle.boxGradientEndColor == preset.endColor
                        ColorSwatchCircle(
                            startColor = preset.startColor,
                            endColor = preset.endColor,
                            selected = isSelected,
                            enabled = controlsEnabled,
                            testTag = "hook_box_preset_${preset.id}",
                            onClick = {
                                onUpdateHook {
                                    it.copy(
                                        boxColor = preset.startColor,
                                        boxGradientEndColor = preset.endColor,
                                        boxEnabled = true,
                                        useCustomStyling = true
                                    )
                                }
                            }
                        )
                    }
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Corner Roundness", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text(
                            text = "${hookTitle.boxCornerRadiusDp.roundToInt()} dp",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Accent
                        )
                    }
                    Slider(
                        value = hookTitle.boxCornerRadiusDp.coerceIn(0f, 32f),
                        onValueChange = { radius ->
                            onUpdateHook {
                                it.copy(boxCornerRadiusDp = radius.coerceIn(0f, 32f), useCustomStyling = true)
                            }
                        },
                        valueRange = 0f..32f,
                        enabled = controlsEnabled,
                        colors = SliderDefaults.colors(
                            thumbColor = Accent,
                            activeTrackColor = Accent,
                            inactiveTrackColor = Raised
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("hook_box_radius_slider")
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorSwatchCircle(
    startColor: Long,
    endColor: Long?,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val c1 = Color(startColor.toInt() or 0xFF000000.toInt())
    val c2 = endColor?.let { Color(it.toInt() or 0xFF000000.toInt()) }
    val borderCol = if (selected) Accent else TextPrimary.copy(alpha = 0.25f)
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .then(
                if (c2 != null) {
                    Modifier.background(Brush.linearGradient(listOf(c1, c2)))
                } else {
                    Modifier.background(c1)
                }
            )
            .border(if (selected) 2.5.dp else 1.dp, borderCol, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
    )
}
