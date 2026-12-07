package com.example.ui.screens.captions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.domain.caption.CaptionCustomizationPresets
import com.example.domain.caption.CaptionRenderer
import com.example.domain.caption.TemplateColorKind
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.HighlightTransitionMode
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Ground
import com.example.ui.theme.Raised
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

enum class ColorSlotSelection {
    PRIMARY,
    SECONDARY
}

val CyanSelectionRing = Color(0xFF19C8E0)
val OrangeWarningBg = Color(0xFFFF9500)
val ChipSurfaceDark = Color(0xFF262626)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PrimarySecondaryColourBlock(
    activeTemplate: CaptionTemplate,
    activeOverrides: CaptionStyleOverrides,
    selectedSlot: ColorSlotSelection,
    brandColors: List<Long>,
    onSelectSlot: (ColorSlotSelection) -> Unit,
    onSwap: () -> Unit,
    onRelinkSecondary: () -> Unit,
    onSelectFlatColor: (ColorSlotSelection, Long) -> Unit,
    onSelectGradient: (top: Long, bottom: Long) -> Unit,
    onResetSlotToTemplate: (ColorSlotSelection) -> Unit,
    onOpenColorWheel: (ColorSlotSelection) -> Unit,
    onRequestEyedropper: (ColorSlotSelection) -> Unit,
    onSelectPair: (primary: Long, secondary: Long) -> Unit,
    onSelectHighlightTransition: (HighlightTransitionMode) -> Unit,
    onAddBrandColor: (Long) -> Unit,
    onRemoveBrandColor: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val slotMeta = remember(activeTemplate.id) {
        CaptionCustomizationPresets.getColorSlotMeta(activeTemplate)
    }
    val lookEffect = remember(activeOverrides.lookEffectId) {
        CaptionCustomizationPresets.getLookEffect(activeOverrides.lookEffectId)
    }
    val stylePreset = remember(activeOverrides.stylePresetId) {
        CaptionCustomizationPresets.getStylePreset(activeOverrides.stylePresetId)
    }
    val (tplPrimary, tplSecondary) = remember(activeTemplate.id) {
        CaptionCustomizationPresets.templateSlotColors(activeTemplate)
    }

    val isHollowActive = lookEffect?.outlineOnly == true || activeOverrides.outlineOnly == true || stylePreset?.outlineOnly == true
    val primaryLabel = if (isHollowActive) "Outline colour" else slotMeta.primaryLabel

    val resolvedPrimaryTop = activeOverrides.textGradientTop
        ?: activeOverrides.textColor
        ?: stylePreset?.textGradientTop
        ?: stylePreset?.textColor
        ?: lookEffect?.fillGradientTop
        ?: (if (lookEffect?.onlyIfUserFillUnset == true) lookEffect.defaultFillColor else null)
        ?: tplPrimary
    val resolvedPrimaryBottom = activeOverrides.textGradientBottom
        ?: stylePreset?.textGradientBottom
        ?: lookEffect?.fillGradientBottom

    val resolvedSecondaryColor: Long? = when (slotMeta.kind) {
        TemplateColorKind.SINGLE -> null
        TemplateColorKind.STATIC_GLOW -> activeOverrides.glowColor
            ?: activeTemplate.defaultGlowColor
            ?: resolvedPrimaryTop
        TemplateColorKind.STATIC_GRADIENT -> resolvedPrimaryBottom ?: tplSecondary ?: 0xFFB9BCC2L
        TemplateColorKind.STATIC_HALO -> activeOverrides.haloColor
            ?: if (CaptionRenderer.isAutoHaloSwitched(activeTemplate, activeOverrides)) 0xD9000000L else 0xFFFFFFFFL
        else -> activeOverrides.highlightColor ?: tplSecondary ?: activeTemplate.highlightColor
    }

    val isLinked = when {
        slotMeta.kind == TemplateColorKind.STATIC_GLOW -> activeOverrides.glowLinkedToText ?: true
        slotMeta.kind == TemplateColorKind.MOVING_UNDERLINE -> activeOverrides.underlineLinkedToText ?: true
        lookEffect?.glowLinkedToPrimary == true -> activeOverrides.glowLinkedToText ?: true
        else -> false
    }
    val canRelink = slotMeta.supportsLinkToPrimary || lookEffect?.glowLinkedToPrimary == true

    var showRelinkAction by remember(activeTemplate.id, isLinked) { mutableStateOf(false) }

    val warningText: String? = remember(
        activeTemplate.id,
        resolvedPrimaryTop,
        resolvedSecondaryColor,
        slotMeta.kind,
        activeOverrides.haloColor
    ) {
        when {
            (activeTemplate.id == "green_box_highlight" || activeTemplate.id == "boxed_highlight") &&
                resolvedSecondaryColor != null && run {
                val expectedBoxTextCol = if (CaptionCustomizationPresets.isLightBoxColor(resolvedSecondaryColor)) {
                    0xFF000000L
                } else {
                    0xFFFFFFFFL
                }
                (resolvedPrimaryTop and 0x00FFFFFFL) != (expectedBoxTextCol and 0x00FFFFFFL)
            } ->
                "Text on box switched"

            slotMeta.showSecondaryAndSwap && resolvedSecondaryColor != null &&
                CaptionCustomizationPresets.areColorsTooClose(resolvedPrimaryTop, resolvedSecondaryColor) ->
                "Colours too close · highlight hard to see"

            CaptionRenderer.isAutoHaloSwitched(activeTemplate, activeOverrides) ->
                "Halo switched"

            else -> null
        }
    }

    val effectiveSlot = if (slotMeta.showSecondaryAndSwap) selectedSlot else ColorSlotSelection.PRIMARY
    val activeSlotColor = if (effectiveSlot == ColorSlotSelection.PRIMARY) resolvedPrimaryTop else (resolvedSecondaryColor ?: resolvedPrimaryTop)
    val showGradientsInRow = effectiveSlot == ColorSlotSelection.PRIMARY

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("captions_text_color_row"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. Primary / Swap / Secondary chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ColorSlotChip(
                title = "Primary",
                subtitle = primaryLabel,
                dotColor = resolvedPrimaryTop,
                dotGradientBottom = resolvedPrimaryBottom,
                selected = effectiveSlot == ColorSlotSelection.PRIMARY,
                showLinkedBadge = false,
                onClick = {
                    showRelinkAction = false
                    onSelectSlot(ColorSlotSelection.PRIMARY)
                },
                onLongClick = {},
                modifier = Modifier
                    .weight(1f)
                    .testTag("color_chip_primary")
            )

            if (slotMeta.showSecondaryAndSwap && resolvedSecondaryColor != null) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(ChipSurfaceDark)
                        .border(1.dp, DividerColor, CircleShape)
                        .clickable {
                            showRelinkAction = false
                            onSwap()
                        }
                        .testTag("color_swap_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.SwapHoriz,
                        contentDescription = "Swap primary and secondary colors",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }

                ColorSlotChip(
                    title = "Secondary",
                    subtitle = slotMeta.secondaryLabel.orEmpty(),
                    dotColor = resolvedSecondaryColor,
                    dotGradientBottom = null,
                    selected = effectiveSlot == ColorSlotSelection.SECONDARY,
                    showLinkedBadge = isLinked,
                    onClick = {
                        showRelinkAction = false
                        onSelectSlot(ColorSlotSelection.SECONDARY)
                    },
                    onLongClick = {
                        if (!isLinked && canRelink) {
                            showRelinkAction = true
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("color_chip_secondary")
                )
            }
        }

        if (showRelinkAction && !isLinked && canRelink) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = CyanSelectionRing.copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, CyanSelectionRing),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            onRelinkSecondary()
                            showRelinkAction = false
                        }
                        .testTag("link_to_primary_button")
                ) {
                    Text(
                        text = "Link to Primary",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = CyanSelectionRing,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // 2. Single max orange warning chip
        if (warningText != null) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = OrangeWarningBg.copy(alpha = 0.22f),
                border = BorderStroke(1.dp, OrangeWarningBg),
                modifier = Modifier.testTag("colour_warning_chip")
            ) {
                Text(
                    text = warningText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OrangeWarningBg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        // 3. Swatch row
        val templateRowColors = remember(activeTemplate.id, effectiveSlot) {
            if (effectiveSlot == ColorSlotSelection.PRIMARY) {
                listOfNotNull(tplPrimary, tplSecondary).distinctBy { it and 0x00FFFFFFL }
            } else {
                listOfNotNull(tplSecondary, tplPrimary).distinctBy { it and 0x00FFFFFFL }
            }
        }
        FullSwatchRow(
            selectedColor = activeSlotColor,
            selectedGradientTop = if (effectiveSlot == ColorSlotSelection.PRIMARY) resolvedPrimaryTop else null,
            selectedGradientBottom = if (effectiveSlot == ColorSlotSelection.PRIMARY) resolvedPrimaryBottom else null,
            templateColors = templateRowColors,
            brandColors = brandColors,
            showGradients = showGradientsInRow,
            onRequestEyedropper = { onRequestEyedropper(effectiveSlot) },
            onOpenColorWheel = { onOpenColorWheel(effectiveSlot) },
            onSelectTemplateColor = { onResetSlotToTemplate(effectiveSlot) },
            onSelectFlatColor = { col -> onSelectFlatColor(effectiveSlot, col) },
            onSelectGradient = { top, bot ->
                if (effectiveSlot == ColorSlotSelection.PRIMARY) {
                    onSelectGradient(top, bot)
                } else {
                    onSelectFlatColor(effectiveSlot, top)
                }
            },
            onAddBrandColor = { onAddBrandColor(activeSlotColor) },
            onRemoveBrandColor = onRemoveBrandColor,
            testTagPrefix = if (effectiveSlot == ColorSlotSelection.PRIMARY) "captions_text_color" else "captions_secondary_color"
        )

        // 4. Highlight change segmented control (moving templates 1, 3, 4, 6, 8, 10)
        if (slotMeta.highlightTransitionOptions.isNotEmpty()) {
            val activeTransition = activeOverrides.highlightTransition ?: slotMeta.defaultTransition
            HighlightChangeSegmentedControl(
                options = slotMeta.highlightTransitionOptions,
                selected = activeTransition,
                onSelect = onSelectHighlightTransition
            )
        }

        // 5. Pairs row (hidden on single-colour templates)
        if (slotMeta.showSecondaryAndSwap) {
            ColorPairsRow(onSelectPair = onSelectPair)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ColorSlotChip(
    title: String,
    subtitle: String,
    dotColor: Long,
    dotGradientBottom: Long?,
    selected: Boolean,
    showLinkedBadge: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ChipSurfaceDark)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) CyanSelectionRing else DividerColor,
                    shape = RoundedCornerShape(10.dp)
                )
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick
                )
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 10.5.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1
                )
                Text(
                    text = subtitle,
                    fontSize = 8.5.sp,
                    lineHeight = 10.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .then(
                        if (dotGradientBottom != null) {
                            Modifier.background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color(dotColor.toInt() or 0xFF000000.toInt()),
                                        Color(dotGradientBottom.toInt() or 0xFF000000.toInt())
                                    )
                                )
                            )
                        } else {
                            Modifier.background(Color(dotColor.toInt() or 0xFF000000.toInt()))
                        }
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
            )
        }

        if (showLinkedBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-4).dp, y = (-5).dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(CyanSelectionRing)
                    .padding(horizontal = 5.dp, vertical = 1.dp)
                    .testTag("secondary_linked_badge")
            ) {
                Text(
                    text = "Linked",
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.Black
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FullSwatchRow(
    selectedColor: Long,
    selectedGradientTop: Long? = null,
    selectedGradientBottom: Long? = null,
    templateColors: List<Long> = emptyList(),
    brandColors: List<Long> = emptyList(),
    showGradients: Boolean,
    onRequestEyedropper: () -> Unit,
    onOpenColorWheel: () -> Unit,
    onSelectTemplateColor: ((Long) -> Unit)? = null,
    onSelectFlatColor: (Long) -> Unit,
    onSelectGradient: ((Long, Long) -> Unit)? = null,
    onAddBrandColor: (() -> Unit)? = null,
    onRemoveBrandColor: ((Long) -> Unit)? = null,
    testTagPrefix: String = "swatch",
    customColorTestTag: String = "captions_color_custom_button"
) {
    val rainbowWheel = remember {
        listOf(
            Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red
        )
    }
    val swatchSize = 40.dp

    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 1. Eyedropper
        item {
            Box(
                modifier = Modifier
                    .size(swatchSize)
                    .clip(CircleShape)
                    .background(Ground)
                    .border(1.dp, DividerColor, CircleShape)
                    .clickable(onClick = onRequestEyedropper)
                    .testTag("${testTagPrefix}_eyedropper"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Colorize,
                    contentDescription = "Eyedropper color sampler",
                    tint = TextPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // 2. Color Wheel
        item {
            Box(
                modifier = Modifier
                    .size(swatchSize)
                    .clip(CircleShape)
                    .background(Brush.sweepGradient(rainbowWheel))
                    .border(1.5.dp, Color.White.copy(alpha = 0.65f), CircleShape)
                    .clickable(onClick = onOpenColorWheel)
                    .testTag(customColorTestTag)
            )
        }

        // 3. Template colours mini-row (first circles after wheel)
        if (templateColors.isNotEmpty()) {
            items(templateColors, key = { "tpl_$it" }) { argb ->
                val isSelected = selectedGradientBottom == null &&
                    (selectedColor and 0x00FFFFFFL) == (argb and 0x00FFFFFFL)
                Box(
                    modifier = Modifier
                        .size(swatchSize)
                        .clip(CircleShape)
                        .background(Color(argb.toInt() or 0xFF000000.toInt()))
                        .border(
                            width = if (isSelected) 2.5.dp else 1.5.dp,
                            color = if (isSelected) Color.White else CyanSelectionRing.copy(alpha = 0.7f),
                            shape = CircleShape
                        )
                        .clickable {
                            if (onSelectTemplateColor != null) onSelectTemplateColor(argb)
                            else onSelectFlatColor(argb)
                        }
                        .testTag("${testTagPrefix}_tpl_${argb and 0xFFFFFFL}")
                )
            }
        }

        // 4. Brand colors (persisted, max 12, long-press to delete) + '+' button
        items(brandColors, key = { "brand_$it" }) { argb ->
            val isSelected = selectedGradientBottom == null &&
                (selectedColor and 0x00FFFFFFL) == (argb and 0x00FFFFFFL)
            Box(
                modifier = Modifier
                    .size(swatchSize)
                    .clip(CircleShape)
                    .background(Color(argb.toInt() or 0xFF000000.toInt()))
                    .border(
                        width = if (isSelected) 2.5.dp else 1.dp,
                        color = if (isSelected) Color.White else DividerColor,
                        shape = CircleShape
                    )
                    .combinedClickable(
                        onClick = { onSelectFlatColor(argb) },
                        onLongClick = { onRemoveBrandColor?.invoke(argb) }
                    )
                    .testTag("${testTagPrefix}_brand_${argb and 0xFFFFFFL}")
            )
        }
        if (onAddBrandColor != null && brandColors.size < 12) {
            item {
                Box(
                    modifier = Modifier
                        .size(swatchSize)
                        .clip(CircleShape)
                        .background(Raised)
                        .border(1.dp, DividerColor, CircleShape)
                        .clickable(onClick = onAddBrandColor)
                        .testTag("${testTagPrefix}_brand_add"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Save current color to Brand colors",
                        tint = TextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // 5. Existing 11 + Neon 6 + Pastel 6 + Deep 6
        val flatSwatches = CaptionCustomizationPresets.ALL_FLAT_SWATCHES
        itemsIndexed(flatSwatches) { idx, argb ->
            val isSelected = selectedGradientBottom == null &&
                (selectedColor and 0x00FFFFFFL) == (argb and 0x00FFFFFFL)
            Box(
                modifier = Modifier
                    .size(swatchSize)
                    .clip(CircleShape)
                    .background(Color(argb.toInt() or 0xFF000000.toInt()))
                    .border(
                        width = if (isSelected) 2.5.dp else 1.dp,
                        color = if (isSelected) Color.White else DividerColor,
                        shape = CircleShape
                    )
                    .clickable { onSelectFlatColor(argb) }
                    .testTag("${testTagPrefix}_$idx")
            )
        }

        // 6. 8 Gradients (Text & Highlight only)
        if (showGradients && onSelectGradient != null) {
            items(CaptionCustomizationPresets.GRADIENT_PRESETS, key = { "grad_${it.id}" }) { grad ->
                val isSelected = selectedGradientBottom != null &&
                    (((selectedGradientTop ?: selectedColor) and 0x00FFFFFFL) == (grad.topColor and 0x00FFFFFFL)) &&
                    ((selectedGradientBottom and 0x00FFFFFFL) == (grad.bottomColor and 0x00FFFFFFL))
                Box(
                    modifier = Modifier
                        .size(swatchSize)
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(grad.topColor.toInt() or 0xFF000000.toInt()),
                                    Color(grad.bottomColor.toInt() or 0xFF000000.toInt())
                                )
                            )
                        )
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) Color.White else DividerColor,
                            shape = CircleShape
                        )
                        .clickable { onSelectGradient(grad.topColor, grad.bottomColor) }
                        .testTag("${testTagPrefix}_grad_${grad.id}")
                )
            }
        }
    }
}

@Composable
fun HighlightChangeSegmentedControl(
    options: List<HighlightTransitionMode>,
    selected: HighlightTransitionMode,
    onSelect: (HighlightTransitionMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Highlight change",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextSecondary
        )
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(Ground)
                .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { mode ->
                val isSelected = selected == mode
                val label = when (mode) {
                    HighlightTransitionMode.INSTANT -> "Instant"
                    HighlightTransitionMode.SMOOTH -> "Smooth"
                    HighlightTransitionMode.SLIDE -> "Slide"
                    HighlightTransitionMode.DRAW -> "Draw"
                }
                Box(
                    modifier = Modifier
                        .height(30.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (isSelected) CyanSelectionRing else Color.Transparent)
                        .clickable { onSelect(mode) }
                        .padding(horizontal = 10.dp)
                        .testTag("highlight_transition_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) Color.Black else TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
fun ColorPairsRow(
    onSelectPair: (primary: Long, secondary: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Pairs",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextSecondary
        )
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(CaptionCustomizationPresets.PAIR_PRESETS, key = { it.id }) { pair ->
                Box(
                    modifier = Modifier
                        .width(30.dp)
                        .height(22.dp)
                        .clickable { onSelectPair(pair.primaryColor, pair.secondaryColor) }
                        .testTag("color_pair_${pair.id}"),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color(pair.primaryColor.toInt() or 0xFF000000.toInt()))
                            .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                    )
                    Box(
                        modifier = Modifier
                            .offset(x = 11.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color(pair.secondaryColor.toInt() or 0xFF000000.toInt()))
                            .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                    )
                }
            }
        }
    }
}
