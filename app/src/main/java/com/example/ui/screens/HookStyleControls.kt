package com.example.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.example.domain.model.HookEntranceAnimation
import com.example.domain.model.HookPositionPreset
import com.example.domain.model.HookTitle
import com.example.ui.components.HookColorPresets
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

private const val HOOK_BOX_WHITE = 0xFFFFFFFFL
private const val HOOK_BOX_BLACK = 0xFF0D0E11L

fun resolveContrastingTextColor(textColor: Long, boxEnabled: Boolean, boxColor: Long): Long {
    if (!boxEnabled) return textColor
    val boxRgb = boxColor and 0xFFFFFFL
    val textRgb = textColor and 0xFFFFFFL
    val boxArgb = (boxColor.toInt() or 0xFF000000.toInt())
    val textArgb = (textColor.toInt() or 0xFF000000.toInt())
    val boxLum = ColorUtils.calculateLuminance(boxArgb)
    val textLum = ColorUtils.calculateLuminance(textArgb)
    return when {
        boxRgb == textRgb -> if (boxLum > 0.5) HOOK_BOX_BLACK else 0xFFFFFFFFL
        boxLum > 0.85 && textLum > 0.85 -> HOOK_BOX_BLACK
        boxLum < 0.08 && textLum < 0.08 -> 0xFFFFFFFFL
        else -> textColor
    }
}

@Composable
fun HookStyleControlsSection(
    hookTitle: HookTitle,
    currentFontLabel: String,
    onUpdateHook: ((HookTitle) -> HookTitle) -> Unit,
    onOpenFontPicker: () -> Unit,
    onPickCustomTextColor: () -> Unit
) {
    val controlsEnabled = hookTitle.enabled

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Look",
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )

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
                    text = "$currentFontLabel \u203A",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Size slider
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

        // Solid text color swatches + Picker button
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Text color", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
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
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HookColorPresets.textSolidColors.forEachIndexed { idx, col ->
                    val isSelected = (hookTitle.textColor and 0xFFFFFFL) == (col and 0xFFFFFFL)
                    ColorSwatchCircle(
                        solidColor = col,
                        selected = isSelected,
                        enabled = controlsEnabled,
                        testTag = "hook_text_color_swatch_$idx",
                        onClick = {
                            onUpdateHook { cur ->
                                val readableText = resolveContrastingTextColor(
                                    textColor = col,
                                    boxEnabled = cur.boxEnabled,
                                    boxColor = cur.boxColor
                                )
                                cur.copy(
                                    textColor = readableText,
                                    textGradientEndColor = null,
                                    useCustomStyling = true
                                )
                            }
                        }
                    )
                }
            }
        }

        // Box behind text: None / White / Black
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Box behind text", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            val boxLum = ColorUtils.calculateLuminance(hookTitle.boxColor.toInt() or 0xFF000000.toInt())
            val isNoneSelected = !hookTitle.boxEnabled
            val isWhiteSelected = hookTitle.boxEnabled && boxLum > 0.5
            val isBlackSelected = hookTitle.boxEnabled && boxLum <= 0.5

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BoxChoiceButton(
                    label = "None",
                    selected = isNoneSelected,
                    enabled = controlsEnabled,
                    testTag = "hook_box_none_button",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onUpdateHook {
                            it.copy(
                                boxEnabled = false,
                                boxGradientEndColor = null,
                                useCustomStyling = true
                            )
                        }
                    }
                )
                BoxChoiceButton(
                    label = "White",
                    selected = isWhiteSelected,
                    enabled = controlsEnabled,
                    testTag = "hook_box_white_button",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onUpdateHook { cur ->
                            val readableText = resolveContrastingTextColor(
                                textColor = cur.textColor,
                                boxEnabled = true,
                                boxColor = HOOK_BOX_WHITE
                            )
                            cur.copy(
                                boxEnabled = true,
                                boxColor = HOOK_BOX_WHITE,
                                boxGradientEndColor = null,
                                textColor = readableText,
                                useCustomStyling = true
                            )
                        }
                    }
                )
                BoxChoiceButton(
                    label = "Black",
                    selected = isBlackSelected,
                    enabled = controlsEnabled,
                    testTag = "hook_box_black_button",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        onUpdateHook { cur ->
                            val readableText = resolveContrastingTextColor(
                                textColor = cur.textColor,
                                boxEnabled = true,
                                boxColor = HOOK_BOX_BLACK
                            )
                            cur.copy(
                                boxEnabled = true,
                                boxColor = HOOK_BOX_BLACK,
                                boxGradientEndColor = null,
                                textColor = readableText,
                                useCustomStyling = true
                            )
                        }
                    }
                )
            }
        }

        // Placement presets (Top / Middle / Bottom)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Placement", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(modifier = Modifier.weight(1f))
                if (hookTitle.positionPreset == HookPositionPreset.CUSTOM) {
                    Text(
                        text = "Dragged custom",
                        fontSize = 11.sp,
                        color = Accent,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("hook_pos_custom_badge")
                    )
                }
            }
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
}

@Composable
private fun BoxChoiceButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) Accent else Raised,
        border = BorderStroke(1.dp, if (selected) Accent else DividerColor),
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) OnAccent else TextPrimary
            )
        }
    }
}

@Composable
private fun ColorSwatchCircle(
    solidColor: Long,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val c1 = Color(solidColor.toInt() or 0xFF000000.toInt())
    val borderCol = if (selected) Accent else TextPrimary.copy(alpha = 0.25f)
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(c1)
            .border(if (selected) 2.5.dp else 1.dp, borderCol, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
    )
}
