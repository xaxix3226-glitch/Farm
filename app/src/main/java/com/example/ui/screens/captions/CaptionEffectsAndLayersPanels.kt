package com.example.ui.screens.captions

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.caption.CaptionCustomizationPresets
import com.example.domain.caption.CaptionRenderer
import com.example.domain.caption.LookEffectCategory
import com.example.domain.caption.LookEffectPreset
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.Word
import com.example.ui.components.DesignSystemSlider
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun StylesAaRow(
    selectedStylePresetId: String?,
    onSelectStyle: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "STYLES (Aa)",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary,
            letterSpacing = 0.8.sp
        )
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("captions_styles_aa_row"),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(CaptionCustomizationPresets.STYLE_PRESETS, key = { it.id }) { style ->
                val isSelected = selectedStylePresetId == style.id
                val previewBmp = remember(style.id) { renderAaTileBitmap(style.id) }
                Column(
                    modifier = Modifier
                        .width(68.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF14161A))
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) Color.White else DividerColor,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable { onSelectStyle(style.id) }
                        .padding(vertical = 6.dp, horizontal = 4.dp)
                        .testTag("style_aa_tile_${style.id}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Image(
                        bitmap = previewBmp.asImageBitmap(),
                        contentDescription = style.name,
                        modifier = Modifier
                            .width(60.dp)
                            .height(34.dp)
                    )
                    Text(
                        text = style.name,
                        fontSize = 9.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) Accent else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun LookEffectsPanel(
    selectedLookEffectId: String?,
    lookEffectEdited: Boolean,
    strength: Float,
    onSelectEffect: (String?) -> Unit,
    onStrengthChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<LookEffectCategory?>(null) }

    val filteredEffects = remember(searchQuery, selectedCategory) {
        CaptionCustomizationPresets.LOOK_EFFECT_PRESETS.filter { eff ->
            val catOk = selectedCategory == null || eff.category == selectedCategory
            val queryOk = searchQuery.isBlank() || eff.name.contains(searchQuery.trim(), ignoreCase = true)
            catOk && queryOk
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Search icon + category chips (Classic, Trending)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = {
                    showSearch = !showSearch
                    if (!showSearch) searchQuery = ""
                },
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Raised)
                    .testTag("look_effects_search_button")
            ) {
                Icon(
                    imageVector = if (showSearch) Icons.Default.Close else Icons.Default.Search,
                    contentDescription = "Search effects",
                    tint = TextPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }

            listOf(null to "All", LookEffectCategory.CLASSIC to "Classic", LookEffectCategory.TRENDING to "Trending").forEach { (cat, label) ->
                val active = selectedCategory == cat
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (active) Accent else Raised,
                    border = BorderStroke(1.dp, if (active) Accent else DividerColor),
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { selectedCategory = cat }
                        .testTag("look_cat_${label.lowercase()}")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) OnAccent else TextPrimary
                        )
                    }
                }
            }
        }

        if (showSearch) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search look effects...", fontSize = 12.sp, color = TextSecondary) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = DividerColor,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedContainerColor = Raised,
                    unfocusedContainerColor = Raised
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("look_effects_search_input")
            )
        }

        // 4-column grid: None first + ART tiles (68dp width)
        val gridItems: List<LookEffectPreset?> = remember(filteredEffects) {
            listOf<LookEffectPreset?>(null) + filteredEffects
        }
        val rows = remember(gridItems) { gridItems.chunked(4) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("look_effects_grid"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rowItems.forEach { effect ->
                        if (effect == null) {
                            val isNoneSelected = selectedLookEffectId == null
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF14161A))
                                    .border(
                                        width = if (isNoneSelected) 2.dp else 1.dp,
                                        color = if (isNoneSelected) Color.White else DividerColor,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { onSelectEffect(null) }
                                    .padding(vertical = 8.dp)
                                    .testTag("look_effect_tile_none"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Block,
                                    contentDescription = "None",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = "None",
                                    fontSize = 9.sp,
                                    color = if (isNoneSelected) Accent else TextSecondary
                                )
                            }
                        } else {
                            val isSelected = selectedLookEffectId == effect.id
                            val artBmp = remember(effect.id) { renderArtTileBitmap(effect) }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF14161A))
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) Color.White else DividerColor,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { onSelectEffect(effect.id) }
                                    .padding(vertical = 6.dp, horizontal = 4.dp)
                                    .testTag("look_effect_tile_${effect.id}")
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Image(
                                        bitmap = artBmp.asImageBitmap(),
                                        contentDescription = effect.name,
                                        modifier = Modifier
                                            .width(64.dp)
                                            .height(30.dp)
                                    )
                                    Text(
                                        text = effect.name,
                                        fontSize = 9.sp,
                                        color = if (isSelected) Accent else TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isSelected && lookEffectEdited) {
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(OrangeWarningBg.copy(alpha = 0.22f))
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                            .testTag("look_effect_edited_badge"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(OrangeWarningBg)
                                        )
                                        Text("edited", fontSize = 7.sp, color = OrangeWarningBg, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                    repeat(4 - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // Strength slider 0..100 (default 100) under the tile grid
        DesignSystemSlider(
            label = "Strength",
            value = strength.coerceIn(0f, 100f),
            onValueChange = onStrengthChange,
            valueRange = 0f..100f,
            valueText = "${strength.roundToInt()}",
            enabled = selectedLookEffectId != null,
            modifier = Modifier.testTag("look_effect_strength_slider")
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MotionAndBubblesPanel(
    activeTemplate: CaptionTemplate,
    selectedMotionId: String?,
    motionIntensity: Float,
    selectedBubbleId: String?,
    templateMotionEnabled: Boolean = true,
    templateMotionStrength: Float = 100f,
    onToggleTemplateMotion: (Boolean) -> Unit = {},
    onTemplateMotionStrengthChange: (Float) -> Unit = {},
    onSelectMotion: (String?) -> Unit,
    onMotionIntensityChange: (Float) -> Unit,
    onSelectBubble: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val effIntensity = motionIntensity.coerceIn(0f, 100f)
    val isRainbow = selectedMotionId == "rainbow"
    val intensityEnabled = selectedMotionId != null && !isRainbow

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Section: Template animation (above existing motion effects)
        Text(
            text = "TEMPLATE ANIMATION",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary,
            letterSpacing = 0.8.sp
        )
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Raised,
            border = BorderStroke(1.dp, DividerColor),
            modifier = Modifier.fillMaxWidth().testTag("template_animation_card")
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Use template animation",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Turn off or tone down template motion",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = templateMotionEnabled,
                        onCheckedChange = onToggleTemplateMotion,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Ground,
                            checkedTrackColor = Accent,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = Raised
                        ),
                        modifier = Modifier.testTag("template_motion_switch")
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (templateMotionEnabled) 1f else 0.45f)
                ) {
                    DesignSystemSlider(
                        label = "Animation strength",
                        value = templateMotionStrength.coerceIn(0f, 100f),
                        onValueChange = onTemplateMotionStrengthChange,
                        valueRange = 0f..100f,
                        valueText = "${templateMotionStrength.roundToInt()}%",
                        enabled = templateMotionEnabled,
                        modifier = Modifier.testTag("template_motion_strength_slider")
                    )
                }
            }
        }

        Text(
            text = "MOTION EFFECTS",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary,
            letterSpacing = 0.8.sp
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CaptionCustomizationPresets.MOTION_EFFECT_PRESETS.forEach { preset ->
                val isSelected = (selectedMotionId ?: "none") == preset.id
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) Raised else Ground,
                    border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) Accent else DividerColor),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            onSelectMotion(if (preset.id == "none") null else preset.id)
                        }
                        .testTag("motion_effect_${preset.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = preset.name,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) Accent else TextPrimary
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (intensityEnabled) 1f else 0.45f)
        ) {
            DesignSystemSlider(
                label = "Intensity",
                value = effIntensity,
                onValueChange = onMotionIntensityChange,
                valueRange = 0f..100f,
                valueText = if (isRainbow) "N/A" else "${effIntensity.roundToInt()}",
                enabled = intensityEnabled,
                modifier = Modifier.testTag("motion_effect_intensity_slider")
            )
        }

        Text(
            text = "BUBBLES",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary,
            letterSpacing = 0.8.sp
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CaptionCustomizationPresets.BUBBLE_PRESETS.forEach { bubble ->
                val isSelected = (selectedBubbleId ?: "none") == bubble.id
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) Raised else Ground,
                    border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) Accent else DividerColor),
                    modifier = Modifier
                        .height(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectBubble(bubble.id) }
                        .testTag("bubble_preset_${bubble.id}")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = bubble.name,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) Accent else TextPrimary
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun BrandColorsSubPanel(
    brandColors: List<Long>,
    currentPrimaryColor: Long,
    onApplyColor: (Long) -> Unit,
    onAddBrandColor: (Long) -> Unit,
    onRemoveBrandColor: (Long) -> Unit,
    onOpenColorWheelForBrand: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Brand colors (${brandColors.size}/12)",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = "Long-press a color to delete",
                fontSize = 10.sp,
                color = TextSecondary
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            brandColors.forEachIndexed { idx, argb ->
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(argb.toInt() or 0xFF000000.toInt()))
                        .border(1.5.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                        .combinedClickable(
                            onClick = { onApplyColor(argb) },
                            onLongClick = { onRemoveBrandColor(argb) }
                        )
                        .testTag("brand_color_item_$idx")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = null,
                        tint = Color.Transparent,
                        modifier = Modifier.size(1.dp)
                    )
                }
            }
            if (brandColors.size < 12) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Raised,
                    border = BorderStroke(1.dp, Accent.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onAddBrandColor(currentPrimaryColor) }
                        .testTag("brand_save_current_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Save current", tint = Accent, modifier = Modifier.size(14.dp))
                        Text("Save current", fontSize = 11.sp, color = Accent, fontWeight = FontWeight.Bold)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Ground,
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenColorWheelForBrand)
                        .testTag("brand_pick_new_button")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("+ Wheel", fontSize = 11.sp, color = TextPrimary, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LayerSubPanelsContent(
    layerTab: String,
    activeTemplate: CaptionTemplate,
    activeOverrides: CaptionStyleOverrides,
    brandColors: List<Long>,
    onStrokeChange: (color: Long?, widthFrac: Float?) -> Unit,
    onGlowToggle: (Boolean) -> Unit,
    onGlowColorChange: (Long) -> Unit,
    onGlowStrengthChange: (Float) -> Unit,
    onGlowLinkedToggle: (Boolean) -> Unit,
    onSelectBubble: (String) -> Unit,
    onBackgroundChange: (color: Long?, opacity: Float?) -> Unit,
    onShadowToggle: (Boolean) -> Unit,
    onShadowOverride: (color: Long?, opacity: Float?, blurFrac: Float?, dxFrac: Float?, dyFrac: Float?) -> Unit,
    onCurveChange: (Float) -> Unit,
    onOpenColorWheelForLayer: (String, Long) -> Unit,
    onAddBrandColor: (Long) -> Unit,
    onRemoveBrandColor: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (layerTab) {
            "Stroke" -> {
                val stylePreset = CaptionCustomizationPresets.getStylePreset(activeOverrides.stylePresetId)
                val lookEffect = CaptionCustomizationPresets.getLookEffect(activeOverrides.lookEffectId)
                val curColor = activeOverrides.outlineColor
                    ?: lookEffect?.outline1Color
                    ?: stylePreset?.outlineColor
                    ?: activeTemplate.outlineColor
                val curWidth = (activeOverrides.outlineWidth
                    ?: lookEffect?.outline1WidthFraction
                    ?: stylePreset?.outlineWidthFraction
                    ?: activeTemplate.outlineWidth).coerceIn(0f, 0.03f)

                Text("Stroke", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                FullSwatchRow(
                    selectedColor = curColor,
                    brandColors = brandColors,
                    showGradients = false,
                    onRequestEyedropper = { onOpenColorWheelForLayer("Stroke", curColor) },
                    onOpenColorWheel = { onOpenColorWheelForLayer("Stroke", curColor) },
                    onSelectFlatColor = { c -> onStrokeChange(c, curWidth.takeIf { it > 0f } ?: 0.008f) },
                    onAddBrandColor = { onAddBrandColor(curColor) },
                    onRemoveBrandColor = onRemoveBrandColor,
                    testTagPrefix = "stroke_color"
                )
                DesignSystemSlider(
                    label = "Width",
                    value = curWidth,
                    onValueChange = { w -> onStrokeChange(curColor, w.coerceIn(0f, 0.03f)) },
                    valueRange = 0f..0.03f,
                    valueText = String.format("%.1f%%", curWidth * 100f),
                    modifier = Modifier.testTag("stroke_width_slider")
                )
            }

            "Glow" -> {
                val lookEffect = CaptionCustomizationPresets.getLookEffect(activeOverrides.lookEffectId)
                val stylePreset = CaptionCustomizationPresets.getStylePreset(activeOverrides.stylePresetId)
                val defaultGlowCol = activeOverrides.textColor ?: activeTemplate.defaultGlowColor ?: activeTemplate.textColor
                val curColor = activeOverrides.glowColor
                    ?: lookEffect?.glowLayers?.firstOrNull()?.color
                    ?: stylePreset?.glowLayers?.firstOrNull()?.color
                    ?: defaultGlowCol
                val curEnabled = activeOverrides.glowEnabled
                    ?: ((lookEffect?.glowLayers?.isNotEmpty() == true) || (stylePreset?.glowLayers?.isNotEmpty() == true) || activeTemplate.defaultGlowEnabled)
                val curStrength = (activeOverrides.glowStrength ?: if (curEnabled) 100f else 0f).coerceIn(0f, 100f)
                val slotMeta = CaptionCustomizationPresets.getColorSlotMeta(activeTemplate)
                val showLinkToggle = (slotMeta.supportsLinkToPrimary || lookEffect?.glowLinkedToPrimary == true) &&
                    (activeOverrides.glowLinkedToText == false)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Glow", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Switch(
                        checked = curEnabled,
                        onCheckedChange = onGlowToggle,
                        colors = SwitchDefaults.colors(checkedThumbColor = Ground, checkedTrackColor = Accent),
                        modifier = Modifier.testTag("glow_enabled_switch")
                    )
                }

                if (showLinkToggle) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Link glow to text", fontSize = 12.sp, color = CyanSelectionRing, fontWeight = FontWeight.SemiBold)
                        Switch(
                            checked = false,
                            onCheckedChange = { linked -> onGlowLinkedToggle(linked) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Ground, checkedTrackColor = CyanSelectionRing),
                            modifier = Modifier.testTag("link_glow_to_text_switch")
                        )
                    }
                }

                FullSwatchRow(
                    selectedColor = curColor,
                    brandColors = brandColors,
                    showGradients = false,
                    onRequestEyedropper = { onOpenColorWheelForLayer("Glow", curColor) },
                    onOpenColorWheel = { onOpenColorWheelForLayer("Glow", curColor) },
                    onSelectFlatColor = onGlowColorChange,
                    onAddBrandColor = { onAddBrandColor(curColor) },
                    onRemoveBrandColor = onRemoveBrandColor,
                    testTagPrefix = "glow_color"
                )
                DesignSystemSlider(
                    label = "Strength",
                    value = curStrength,
                    onValueChange = onGlowStrengthChange,
                    valueRange = 0f..100f,
                    valueText = "${curStrength.roundToInt()}",
                    modifier = Modifier.testTag("glow_strength_slider")
                )
            }

            "Background" -> {
                val stylePreset = CaptionCustomizationPresets.getStylePreset(activeOverrides.stylePresetId)
                val curColor = activeOverrides.box?.color ?: stylePreset?.boxColor ?: activeTemplate.box?.color ?: 0xFF000000L
                val curOpacity = (activeOverrides.box?.opacity ?: stylePreset?.boxOpacity ?: activeTemplate.box?.opacity ?: 0f).coerceIn(0f, 1f)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CaptionCustomizationPresets.BUBBLE_PRESETS.forEach { bubble ->
                        val isSelected = (activeOverrides.bubbleId ?: "none") == bubble.id
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) Raised else Ground,
                            border = BorderStroke(1.dp, if (isSelected) Accent else DividerColor),
                            modifier = Modifier
                                .height(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSelectBubble(bubble.id) }
                        ) {
                            Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                                Text(bubble.name, fontSize = 11.sp, color = if (isSelected) Accent else TextPrimary)
                            }
                        }
                    }
                }
                FullSwatchRow(
                    selectedColor = curColor,
                    brandColors = brandColors,
                    showGradients = false,
                    onRequestEyedropper = { onOpenColorWheelForLayer("Background", curColor) },
                    onOpenColorWheel = { onOpenColorWheelForLayer("Background", curColor) },
                    onSelectFlatColor = { c -> onBackgroundChange(c, curOpacity.takeIf { it > 0.05f } ?: 0.75f) },
                    onAddBrandColor = { onAddBrandColor(curColor) },
                    onRemoveBrandColor = onRemoveBrandColor,
                    testTagPrefix = "bg_color"
                )
                DesignSystemSlider(
                    label = "Opacity",
                    value = curOpacity,
                    onValueChange = { op -> onBackgroundChange(curColor, op) },
                    valueRange = 0f..1f,
                    valueText = "${(curOpacity * 100f).roundToInt()}%",
                    modifier = Modifier.testTag("bg_opacity_slider")
                )
            }

            "Shadow" -> {
                val stylePreset = CaptionCustomizationPresets.getStylePreset(activeOverrides.stylePresetId)
                val lookEffect = CaptionCustomizationPresets.getLookEffect(activeOverrides.lookEffectId)
                val curOpacity = (activeOverrides.shadow?.opacity
                    ?: lookEffect?.shadowOpacity
                    ?: stylePreset?.shadowOpacity
                    ?: if (activeTemplate.shadow) activeTemplate.shadowOpacity else 0f).coerceIn(0f, 1f)
                val curColor = activeOverrides.shadow?.color ?: lookEffect?.shadowColor ?: stylePreset?.shadowColor ?: 0xFF000000L
                val curBlur = (activeOverrides.shadow?.blur
                    ?: lookEffect?.shadowBlurWidthFraction
                    ?: stylePreset?.shadowBlurWidthFraction
                    ?: activeTemplate.shadowBlurRatio).coerceIn(0f, 0.03f)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Shadow", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Switch(
                        checked = curOpacity > 0.05f,
                        onCheckedChange = onShadowToggle,
                        colors = SwitchDefaults.colors(checkedThumbColor = Ground, checkedTrackColor = Accent)
                    )
                }
                FullSwatchRow(
                    selectedColor = curColor,
                    brandColors = brandColors,
                    showGradients = false,
                    onRequestEyedropper = { onOpenColorWheelForLayer("Shadow", curColor) },
                    onOpenColorWheel = { onOpenColorWheelForLayer("Shadow", curColor) },
                    onSelectFlatColor = { c -> onShadowOverride(c, curOpacity.takeIf { it > 0.05f } ?: 0.75f, null, null, null) },
                    onAddBrandColor = { onAddBrandColor(curColor) },
                    onRemoveBrandColor = onRemoveBrandColor,
                    testTagPrefix = "shadow_color"
                )
                DesignSystemSlider(
                    label = "Blur",
                    value = curBlur,
                    onValueChange = { b -> onShadowOverride(curColor, curOpacity.takeIf { it > 0.05f } ?: 0.75f, b, null, null) },
                    valueRange = 0f..0.03f,
                    valueText = String.format("%.1f%%", curBlur * 100f),
                    modifier = Modifier.testTag("shadow_blur_slider")
                )
            }

            "Curve" -> {
                val allowed = CaptionCustomizationPresets.isCurveAllowed(activeTemplate)
                val curCurve = if (allowed) (activeOverrides.curveAmount ?: 0f).coerceIn(-100f, 100f) else 0f
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (allowed) 1f else 0.45f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DesignSystemSlider(
                        label = "Curve",
                        value = curCurve,
                        onValueChange = { if (allowed) onCurveChange(it) },
                        valueRange = -100f..100f,
                        valueText = "${curCurve.roundToInt()}",
                        enabled = allowed,
                        modifier = Modifier.testTag("captions_curve_slider")
                    )
                    if (!allowed) {
                        Text(
                            text = "Not available for this style",
                            fontSize = 11.sp,
                            color = TextSecondary,
                            modifier = Modifier.testTag("curve_not_available_note")
                        )
                    }
                }
            }
        }
    }
}

private val aaTileCache = LinkedHashMap<String, Bitmap>(24)
private val artTileCache = LinkedHashMap<String, Bitmap>(24)

private fun renderAaTileBitmap(styleId: String): Bitmap {
    aaTileCache[styleId]?.let { if (!it.isRecycled) return it }
    val w = 168
    val h = 92
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val style = CaptionCustomizationPresets.getStylePreset(styleId)
    if (style != null) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 42f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val cx = w * 0.5f
        val baseline = h * 0.65f
        val tw = textPaint.measureText("Aa")
        if (style.boxColor != null && style.boxOpacity > 0.01f) {
            val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = (style.boxColor.toInt() and 0x00FFFFFF) or ((style.boxOpacity * 255f).toInt().coerceIn(0, 255) shl 24)
            }
            val padX = 16f
            val padY = 8f
            canvas.drawRoundRect(cx - tw * 0.5f - padX, baseline - 36f - padY, cx + tw * 0.5f + padX, baseline + 10f + padY, 12f, 12f, boxPaint)
        }
        style.glowLayers.forEach { gl ->
            val gp = Paint(textPaint).apply {
                color = (gl.color.toInt() and 0x00FFFFFF) or ((gl.opacity * 220f).toInt().coerceIn(0, 255) shl 24)
                maskFilter = android.graphics.BlurMaskFilter((gl.radiusWidthFraction * 260f).coerceIn(2f, 18f), android.graphics.BlurMaskFilter.Blur.NORMAL)
            }
            canvas.drawText("Aa", cx, baseline, gp)
        }
        if (style.shadowOpacity > 0.05f) {
            val sp = Paint(textPaint).apply {
                color = (style.shadowColor.toInt() and 0x00FFFFFF) or ((style.shadowOpacity * 255f).toInt().coerceIn(0, 255) shl 24)
            }
            canvas.drawText("Aa", cx + 3f, baseline + 3f, sp)
        }
        if (style.outlineWidthFraction > 0f) {
            val op = Paint(textPaint).apply {
                this.style = Paint.Style.STROKE
                strokeWidth = (style.outlineWidthFraction * 460f).coerceIn(2f, 10f)
                strokeJoin = Paint.Join.ROUND
                color = style.outlineColor.toInt() or 0xFF000000.toInt()
            }
            canvas.drawText("Aa", cx, baseline, op)
        }
        if (!style.outlineOnly) {
            if (style.textGradientTop != null && style.textGradientBottom != null) {
                textPaint.shader = android.graphics.LinearGradient(
                    0f, baseline - 38f, 0f, baseline + 4f,
                    style.textGradientTop.toInt() or 0xFF000000.toInt(),
                    style.textGradientBottom.toInt() or 0xFF000000.toInt(),
                    android.graphics.Shader.TileMode.CLAMP
                )
            } else {
                textPaint.color = style.textColor.toInt() or 0xFF000000.toInt()
            }
            canvas.drawText("Aa", cx, baseline, textPaint)
        }
    }
    aaTileCache[styleId] = bmp
    return bmp
}

private fun renderArtTileBitmap(effect: LookEffectPreset): Bitmap {
    artTileCache[effect.id]?.let { if (!it.isRecycled) return it }
    val w = 168
    val h = 80
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 36f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val cx = w * 0.5f
    val cy = h * 0.68f
    if (effect.hasLongShadow) {
        for (i in 10 downTo 1) {
            val alpha = (200 - i * 16).coerceIn(10, 255)
            val lp = Paint(paint).apply {
                color = (0x00111111) or (alpha shl 24)
            }
            canvas.drawText("ART", cx + i * 1.1f, cy + i * 1.1f, lp)
        }
    }
    if (effect.hasGlitchPrint) {
        canvas.drawText("ART", cx - 3f, cy, Paint(paint).apply { color = 0xFFFF2A2A.toInt() })
        canvas.drawText("ART", cx + 3f, cy, Paint(paint).apply { color = 0xFF19E3F2.toInt() })
    }
    effect.glowLayers.forEach { gl ->
        val gp = Paint(paint).apply {
            color = (gl.color.toInt() and 0x00FFFFFF) or ((gl.opacity * 220f).toInt().coerceIn(0, 255) shl 24)
            maskFilter = android.graphics.BlurMaskFilter((gl.radiusWidthFraction * 240f).coerceIn(2f, 16f), android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawText("ART", cx, cy, gp)
    }
    if (effect.outline2Color != null && effect.outline2ExtraWidthFraction > 0f) {
        val o2 = Paint(paint).apply {
            style = Paint.Style.STROKE
            strokeWidth = 7f
            strokeJoin = Paint.Join.ROUND
            color = effect.outline2Color.toInt() or 0xFF000000.toInt()
        }
        canvas.drawText("ART", cx, cy, o2)
    }
    if (effect.outline1Color != null && effect.outline1WidthFraction > 0f) {
        val o1 = Paint(paint).apply {
            style = Paint.Style.STROKE
            strokeWidth = (effect.outline1WidthFraction * 450f).coerceIn(2f, 9f)
            strokeJoin = Paint.Join.ROUND
            color = effect.outline1Color.toInt() or 0xFF000000.toInt()
        }
        canvas.drawText("ART", cx, cy, o1)
    }
    if (!effect.outlineOnly) {
        if (effect.fillGradientTop != null && effect.fillGradientBottom != null) {
            paint.shader = android.graphics.LinearGradient(
                0f, cy - 32f, 0f, cy + 4f,
                effect.fillGradientTop.toInt() or 0xFF000000.toInt(),
                effect.fillGradientBottom.toInt() or 0xFF000000.toInt(),
                android.graphics.Shader.TileMode.CLAMP
            )
        } else {
            paint.color = (effect.defaultFillColor ?: 0xFFFFFFFFL).toInt() or 0xFF000000.toInt()
        }
        canvas.drawText("ART", cx, cy, paint)
    }
    artTileCache[effect.id] = bmp
    return bmp
}
