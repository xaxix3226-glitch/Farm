package com.example.ui.screens.captions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionCustomizationPresets
import com.example.domain.caption.TemplateColorKind
import com.example.domain.model.ActiveWordMode
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.HighlightTransitionMode
import com.example.domain.model.Word
import com.example.ui.components.DesignSystemSlider
import com.example.ui.components.FullColorPickerDialog
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.FontRepository
import kotlin.math.roundToInt

private enum class EffectsTrayChip(val id: String, val label: String) {
    NONE("none", "None"),
    STROKE("stroke", "Stroke"),
    SHADOW("shadow", "Shadow"),
    GLOW("glow", "Glow"),
    BLUR("blur", "Blur"),
    CURVE("curve", "Curve"),
    STYLES("styles", "Styles (Aa)"),
    BACKGROUND("background", "Background"),
    MOTION("motion", "Motion"),
    BUBBLES("bubbles", "Bubbles")
}

private enum class LayerWheelTarget {
    PRIMARY,
    SECONDARY,
    STROKE,
    GLOW,
    BACKGROUND,
    SHADOW,
    BRAND_ADD
}

@Composable
fun TemplatesTabStripContent(
    selectedTemplateId: String,
    activeOverrides: CaptionStyleOverrides,
    previewWords: List<Word>,
    hasWords: Boolean,
    isTranscribing: Boolean,
    captionCustomNotice: String?,
    isRemovePunctuationEnabled: Boolean = false,
    onSelectTemplate: (CaptionTemplate) -> Unit,
    onSelectStylePreset: (String) -> Unit,
    onToggleRemovePunctuation: (Boolean) -> Unit = {},
    onSelectLookEffect: (String?) -> Unit,
    onLookEffectStrengthChange: (Float) -> Unit,
    onSelectMotionEffect: (String?) -> Unit,
    onMotionIntensityChange: (Float) -> Unit,
    onSelectBubblePreset: (String) -> Unit,
    onResetAllOverrides: () -> Unit,
    onDismissNotice: () -> Unit,
    onTranscribeNow: () -> Unit,
    onAddManualWords: () -> Unit,
    onSelectBuildUpEmphasisColor: (Boolean) -> Unit = {},
    onToggleTightWordReadabilityShadow: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activeTemplate = remember(selectedTemplateId) { BuiltInTemplates.getById(selectedTemplateId) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (captionCustomNotice != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(OrangeWarningBg.copy(alpha = 0.16f))
                    .border(1.dp, OrangeWarningBg, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("caption_custom_notice_chip"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = captionCustomNotice,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = OrangeWarningBg,
                    modifier = Modifier.weight(1f)
                )
                if (captionCustomNotice.contains("Reset")) {
                    TextButton(
                        onClick = onResetAllOverrides,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("caption_notice_reset_button")
                    ) {
                        Text("Reset", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Accent)
                    }
                } else {
                    TextButton(
                        onClick = onDismissNotice,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("OK", fontSize = 11.sp, color = TextPrimary)
                    }
                }
            }
        }

        if (!hasWords) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onTranscribeNow,
                            enabled = !isTranscribing,
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("captions_transcribe_now_button")
                        ) {
                            Text(
                                text = if (isTranscribing) "Transcribing..." else "Generate captions",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        OutlinedButton(
                            onClick = onAddManualWords,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(44.dp)
                                .testTag("captions_add_manual_button")
                        ) {
                            Text("Type text", fontSize = 12.sp, color = TextPrimary)
                        }
                    }
                }

        val userSampleTokens = remember(previewWords) {
            previewWords
                .filter { !it.outsideClip && it.text.isNotBlank() }
                .take(3)
                .map { it.text.trim() }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("captions_templates_strip")
        ) {
            items(BuiltInTemplates.TEMPLATES, key = { it.id }) { tpl ->
                val isSelected = activeTemplate.id == tpl.id
                val tplFontId = remember(tpl.id) {
                    FontRepository.resolveTemplateFontId(context, tpl, reportMissing = false)
                }
                val typeface = remember(tplFontId) {
                    FontRepository.resolve(context, tplFontId)
                }
                var animStep by remember(tpl.id) { mutableIntStateOf(0) }
                LaunchedEffect(tpl.id) {
                    while (isActive) {
                        delay(260L)
                        animStep = (animStep + 1) % 12
                    }
                }

                val rawTokens = if (userSampleTokens.isNotEmpty()) {
                    userSampleTokens
                } else {
                    tpl.samplePhrase.split(" ").filter { it.isNotBlank() }.take(3).ifEmpty { listOf("Word", "Style") }
                }
                val formattedTokens = remember(rawTokens, tpl.allCaps, tpl.lowercaseOnly) {
                    rawTokens.map { tok ->
                        when {
                            tpl.allCaps -> tok.uppercase()
                            tpl.lowercaseOnly -> tok.lowercase()
                            else -> tok
                        }
                    }
                }
                val activeTokenIdx = (animStep / 3) % formattedTokens.size

                Column(
                    modifier = Modifier
                        .width(106.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSelected) Accent else Ground)
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) Accent else DividerColor,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { onSelectTemplate(tpl) }
                        .padding(horizontal = 6.dp, vertical = 7.dp)
                        .testTag("studio_template_pill_${tpl.id}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF0A0B0A)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (tpl.haloEnabled) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                androidx.compose.ui.graphics.Brush.radialGradient(
                                                    colors = listOf(
                                                        Color.White.copy(alpha = 0.96f),
                                                        Color.White.copy(alpha = 0.58f),
                                                        Color.Transparent
                                                    )
                                                )
                                            )
                                    )
                                }
                                val tileScale = if (tpl.activeWord == ActiveWordMode.SCALE && (animStep % 3) == 0) {
                                    1.08f
                                } else {
                                    1.0f
                                }
                                val boxSpec = tpl.box
                                if (tpl.activeWord == ActiveWordMode.BOX && boxSpec != null) {
                                    val activeText = formattedTokens.getOrElse(activeTokenIdx) { formattedTokens.first() }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(boxSpec.color))
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = activeText,
                                            fontFamily = FontFamily(typeface),
                                            fontSize = 12.sp,
                                            color = Color(tpl.highlightColor),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else if (tpl.groupMode == com.example.domain.model.CaptionGroupMode.SINGLE_WORD) {
                                    Text(
                                        text = formattedTokens.getOrElse(activeTokenIdx) { formattedTokens.first() },
                                        fontFamily = FontFamily(typeface),
                                        fontSize = 13.sp,
                                        color = Color(tpl.highlightColor),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.graphicsLayer {
                                            scaleX = tileScale
                                            scaleY = tileScale
                                        }
                                    )
                                } else if (tpl.typewriterEffect) {
                                    val fullLine = formattedTokens.take(2).joinToString(" ")
                                    val shownCount = ((animStep + 2) % (fullLine.length + 2)).coerceAtLeast(1)
                                    val shown = fullLine.take(shownCount) + if (animStep % 2 == 0) "|" else ""
                                    Text(
                                        text = shown,
                                        fontFamily = FontFamily(typeface),
                                        fontSize = 12.sp,
                                        color = Color(tpl.highlightColor),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else if (tpl.id == BuiltInTemplates.BUILD_UP_FADE_ID) {
                                    val isGreenGrad = CaptionCustomizationPresets.isBuildUpFadeGreen(
                                        if (isSelected) (activeOverrides.emphasisColor ?: activeOverrides.highlightColor) else tpl.highlightColor
                                    )
                                    val gradColors = if (isGreenGrad) {
                                        listOf(Color(0xFF4ADE80), Color(0xFF0A5C28))
                                    } else {
                                        listOf(Color(0xFFFF5252), Color(0xFF8E0000))
                                    }
                                    val sampleTokens = tpl.samplePhrase.split(" ").filter { it.isNotBlank() }.take(4)
                                    val countToShow = ((animStep % 5) + 1).coerceAtMost(sampleTokens.size)
                                    val shownTokens = sampleTokens.take(countToShow)
                                    val longestIdx = shownTokens.indices.maxByOrNull { shownTokens[it].length } ?: 0
                                    val annotated = buildAnnotatedString {
                                        shownTokens.forEachIndexed { sIdx, sTok ->
                                            if (sIdx > 0) append(" ")
                                            val isLongest = sIdx == longestIdx
                                            val spanStyle = if (isLongest) {
                                                SpanStyle(
                                                    brush = androidx.compose.ui.graphics.Brush.verticalGradient(gradColors),
                                                    fontWeight = FontWeight.Black
                                                )
                                            } else {
                                                SpanStyle(
                                                    color = Color.White,
                                                    fontWeight = FontWeight.Black
                                                )
                                            }
                                            withStyle(spanStyle) {
                                                append(sTok.uppercase())
                                            }
                                        }
                                    }
                                    Text(
                                        text = annotated,
                                        fontFamily = FontFamily(typeface),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else if (tpl.id == BuiltInTemplates.CLEAN_SUBTITLE_ID) {
                                    Text(
                                        text = formattedTokens.take(3).joinToString(" "),
                                        fontFamily = FontFamily(typeface),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Normal,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else if (tpl.id == BuiltInTemplates.TIGHT_WORD_ID) {
                                    val tightText = if (userSampleTokens.isNotEmpty()) {
                                        userSampleTokens.first().lowercase()
                                    } else {
                                        "of"
                                    }
                                    Text(
                                        text = tightText,
                                        fontFamily = FontFamily(typeface),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = (-0.7).sp,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else {
                                    val annotated = buildAnnotatedString {
                                        formattedTokens.take(2).forEachIndexed { idx, tok ->
                                            if (idx > 0) append(" ")
                                            val isHot = idx == (activeTokenIdx % formattedTokens.take(2).size)
                                            withStyle(
                                                SpanStyle(
                                                    color = Color(if (isHot) tpl.highlightColor else tpl.textColor),
                                                    textDecoration = if (isHot && tpl.activeWord == ActiveWordMode.UNDERLINE) {
                                                        TextDecoration.Underline
                                                    } else null
                                                )
                                            ) {
                                                append(tok)
                                            }
                                        }
                                    }
                                    Text(
                                        text = annotated,
                                        fontFamily = FontFamily(typeface),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.graphicsLayer {
                                            scaleX = tileScale
                                            scaleY = tileScale
                                        }
                                    )
                                }
                            }
                    Text(
                        text = tpl.name,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) OnAccent else TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

                if (activeTemplate.id == BuiltInTemplates.BUILD_UP_FADE_ID) {
                    val isGreen = remember(activeOverrides.emphasisColor, activeOverrides.highlightColor) {
                        CaptionCustomizationPresets.isBuildUpFadeGreen(
                            activeOverrides.emphasisColor ?: activeOverrides.highlightColor
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Raised)
                            .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "EMPHASIS COLOR",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextSecondary,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = if (isGreen) "Green gradient" else "Red gradient (Default)",
                                fontSize = 11.sp,
                                color = if (isGreen) Color(0xFF4ADE80) else Color(0xFFFF5252),
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val redSelected = !isGreen
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (redSelected) Ground else com.example.ui.theme.Surface,
                                border = BorderStroke(
                                    if (redSelected) 2.dp else 1.dp,
                                    if (redSelected) Color(0xFFFF4D4D) else DividerColor
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectBuildUpEmphasisColor(false) }
                                    .testTag("buildup_emphasis_red")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(
                                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                                    listOf(Color(0xFFFF5252), Color(0xFF8E0000))
                                                )
                                            )
                                    )
                                    Text(
                                        text = "Red",
                                        fontSize = 13.sp,
                                        fontWeight = if (redSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (redSelected) TextPrimary else TextSecondary
                                    )
                                }
                            }

                            val greenSelected = isGreen
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (greenSelected) Ground else com.example.ui.theme.Surface,
                                border = BorderStroke(
                                    if (greenSelected) 2.dp else 1.dp,
                                    if (greenSelected) Color(0xFF4ADE80) else DividerColor
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectBuildUpEmphasisColor(true) }
                                    .testTag("buildup_emphasis_green")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(
                                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                                    listOf(Color(0xFF4ADE80), Color(0xFF0A5C28))
                                                )
                                            )
                                    )
                                    Text(
                                        text = "Green",
                                        fontSize = 13.sp,
                                        fontWeight = if (greenSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (greenSelected) TextPrimary else TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                if (activeTemplate.id == BuiltInTemplates.TIGHT_WORD_ID) {
                    val readabilityShadowEnabled = (activeOverrides.shadow?.opacity ?: 0f) > 0.05f
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Raised)
                            .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                            .clickable { onToggleTightWordReadabilityShadow(!readabilityShadowEnabled) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Readability shadow",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Text(
                                text = "Soft dark shadow for bright backgrounds",
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = readabilityShadowEnabled,
                            onCheckedChange = onToggleTightWordReadabilityShadow,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Ground,
                                checkedTrackColor = Accent,
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = com.example.ui.theme.Surface
                            ),
                            modifier = Modifier.testTag("tight_word_readability_shadow_switch")
                        )
                    }
        }
    }
}

/**
 * Effects tray matching the redesigned Captions screen:
 * Horizontal chip strip (None, Stroke, Shadow, Glow, Blur, Curve, Styles, Background, Motion, Bubbles)
 * plus Remove punctuation toggle.
 */
@Composable
fun EffectsTabContent(
    activeTemplate: CaptionTemplate,
    activeOverrides: CaptionStyleOverrides,
    brandColors: List<Long>,
    isRemovePunctuationEnabled: Boolean,
    onToggleRemovePunctuation: (Boolean) -> Unit,
    onSelectStylePreset: (String) -> Unit,
    onSelectLookEffect: (String?) -> Unit,
    onLookEffectStrengthChange: (Float) -> Unit,
    onSelectMotionEffect: (String?) -> Unit,
    onMotionIntensityChange: (Float) -> Unit,
    onSelectBubblePreset: (String) -> Unit,
    onStrokeChange: (Long?, Float?) -> Unit,
    onGlowToggle: (Boolean) -> Unit,
    onGlowColorChange: (Long) -> Unit,
    onGlowStrengthChange: (Float) -> Unit,
    onGlowLinkedToggle: (Boolean) -> Unit,
    onBackgroundChange: (Long?, Float?) -> Unit,
    onShadowToggle: (Boolean) -> Unit,
    onShadowOverride: (Long?, Float?, Float?, Float?, Float?) -> Unit,
    onCurveChange: (Float) -> Unit,
    onAddBrandColor: (Long) -> Boolean,
    onRemoveBrandColor: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedChipId by rememberSaveable { mutableStateOf(EffectsTrayChip.NONE.id) }
    var wheelTarget by remember { mutableStateOf<Pair<LayerWheelTarget, Long>?>(null) }

    val selectedChip = remember(selectedChipId) {
        EffectsTrayChip.entries.find { it.id == selectedChipId } ?: EffectsTrayChip.NONE
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Horizontal chips strip matching recording (None, Stroke, Shadow, Glow, Blur, Curve...)
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("captions_effects_chip_row"),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(EffectsTrayChip.entries, key = { it.id }) { chip ->
                val isSelected = selectedChip == chip
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) Accent else Ground,
                    border = BorderStroke(1.dp, if (isSelected) Accent else DividerColor),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            selectedChipId = chip.id
                            if (chip == EffectsTrayChip.NONE) {
                                onSelectLookEffect(null)
                                onSelectMotionEffect(null)
                                onStrokeChange(null, 0f)
                                onGlowToggle(false)
                                onShadowToggle(false)
                                onCurveChange(0f)
                            }
                        }
                        .testTag("effects_chip_${chip.id}")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = chip.label,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) OnAccent else TextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Expanded control panel for the chosen effect chip
        when (selectedChip) {
            EffectsTrayChip.NONE -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Ground)
                        .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                        .clickable { onToggleRemovePunctuation(!isRemovePunctuationEnabled) }
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Remove punctuation",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Switch(
                        checked = isRemovePunctuationEnabled,
                        onCheckedChange = onToggleRemovePunctuation,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Ground,
                            checkedTrackColor = Accent,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = Raised
                        ),
                        modifier = Modifier.testTag("captions_remove_punctuation_switch")
                    )
                }
            }

            EffectsTrayChip.STYLES -> {
                StylesAaRow(
                    selectedStylePresetId = activeOverrides.stylePresetId,
                    onSelectStyle = onSelectStylePreset
                )
            }

            EffectsTrayChip.BLUR -> {
                LookEffectsPanel(
                    selectedLookEffectId = activeOverrides.lookEffectId,
                    lookEffectEdited = activeOverrides.lookEffectEdited ?: false,
                    strength = activeOverrides.lookEffectStrength ?: 100f,
                    onSelectEffect = onSelectLookEffect,
                    onStrengthChange = onLookEffectStrengthChange
                )
            }

            EffectsTrayChip.MOTION,
            EffectsTrayChip.BUBBLES -> {
                MotionAndBubblesPanel(
                    activeTemplate = activeTemplate,
                    selectedMotionId = activeOverrides.motionEffectId,
                    motionIntensity = activeOverrides.motionIntensity ?: 70f,
                    selectedBubbleId = activeOverrides.bubbleId,
                    onSelectMotion = onSelectMotionEffect,
                    onMotionIntensityChange = onMotionIntensityChange,
                    onSelectBubble = onSelectBubblePreset
                )
            }

            EffectsTrayChip.STROKE,
            EffectsTrayChip.GLOW,
            EffectsTrayChip.BACKGROUND,
            EffectsTrayChip.SHADOW,
            EffectsTrayChip.CURVE -> {
                val layerKey = when (selectedChip) {
                    EffectsTrayChip.STROKE -> "Stroke"
                    EffectsTrayChip.GLOW -> "Glow"
                    EffectsTrayChip.BACKGROUND -> "Background"
                    EffectsTrayChip.SHADOW -> "Shadow"
                    else -> "Curve"
                }
                LayerSubPanelsContent(
                    layerTab = layerKey,
                    activeTemplate = activeTemplate,
                    activeOverrides = activeOverrides,
                    brandColors = brandColors,
                    onStrokeChange = onStrokeChange,
                    onGlowToggle = onGlowToggle,
                    onGlowColorChange = onGlowColorChange,
                    onGlowStrengthChange = onGlowStrengthChange,
                    onGlowLinkedToggle = onGlowLinkedToggle,
                    onSelectBubble = onSelectBubblePreset,
                    onBackgroundChange = onBackgroundChange,
                    onShadowToggle = onShadowToggle,
                    onShadowOverride = onShadowOverride,
                    onCurveChange = onCurveChange,
                    onOpenColorWheelForLayer = { layer, initCol ->
                        val target = when (layer) {
                            "Stroke" -> LayerWheelTarget.STROKE
                            "Glow" -> LayerWheelTarget.GLOW
                            "Background" -> LayerWheelTarget.BACKGROUND
                            else -> LayerWheelTarget.SHADOW
                        }
                        wheelTarget = target to initCol
                    },
                    onAddBrandColor = { col -> onAddBrandColor(col) },
                    onRemoveBrandColor = onRemoveBrandColor
                )
            }
        }
    }

    wheelTarget?.let { (target, initCol) ->
        FullColorPickerDialog(
            title = when (target) {
                LayerWheelTarget.STROKE -> "Stroke colour"
                LayerWheelTarget.GLOW -> "Glow colour"
                LayerWheelTarget.BACKGROUND -> "Background colour"
                LayerWheelTarget.SHADOW -> "Shadow colour"
                else -> "Pick colour"
            },
            initialColor = initCol,
            onSaveToBrandColors = onAddBrandColor,
            onColorSelected = { picked ->
                when (target) {
                    LayerWheelTarget.STROKE -> onStrokeChange(picked, null)
                    LayerWheelTarget.GLOW -> onGlowColorChange(picked)
                    LayerWheelTarget.BACKGROUND -> onBackgroundChange(picked, null)
                    LayerWheelTarget.SHADOW -> onShadowOverride(picked, null, null, null, null)
                    else -> Unit
                }
                wheelTarget = null
            },
            onDismiss = { wheelTarget = null }
        )
    }
}

@Composable
fun FontTabContent(
    activeTemplate: CaptionTemplate,
    activeOverrides: CaptionStyleOverrides,
    resolvedFontId: String,
    brandColors: List<Long>,
    onSelectFont: (String) -> Unit,
    onOpenAllFonts: () -> Unit,
    onUpdatePrimaryColor: (Long) -> Unit,
    onUpdatePrimaryGradient: (Long, Long) -> Unit,
    onUpdateSecondaryColor: (Long) -> Unit,
    onResetPrimaryColor: () -> Unit,
    onResetSecondaryColor: () -> Unit,
    onSwapPrimarySecondary: () -> Unit,
    onRelinkSecondary: () -> Unit,
    onSelectPair: (Long, Long) -> Unit,
    onSelectHighlightTransition: (HighlightTransitionMode) -> Unit,
    onSizeScaleChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onWordSpacingChange: (Float) -> Unit,
    onLetterSpacingChange: (Float) -> Unit,
    onSelectCase: (String) -> Unit,
    onToggleBold: (Boolean) -> Unit,
    onToggleItalic: (Boolean) -> Unit,
    onToggleShadow: (Boolean) -> Unit,
    onShadowOverride: (Long?, Float?, Float?, Float?, Float?) -> Unit,
    onStrokeChange: (Long?, Float?) -> Unit,
    onGlowToggle: (Boolean) -> Unit,
    onGlowColorChange: (Long) -> Unit,
    onGlowStrengthChange: (Float) -> Unit,
    onGlowLinkedToggle: (Boolean) -> Unit,
    onSelectBubble: (String) -> Unit,
    onBackgroundChange: (Long?, Float?) -> Unit,
    onCurveChange: (Float) -> Unit,
    onAddBrandColor: (Long) -> Boolean,
    onRemoveBrandColor: (Long) -> Unit,
    onRequestEyedropper: (ColorSlotSelection) -> Unit,
    onResetPosition: () -> Unit,
    onResetAllOverrides: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedSlotName by rememberSaveable { mutableStateOf(ColorSlotSelection.PRIMARY.name) }
    val selectedSlot = remember(selectedSlotName) {
        ColorSlotSelection.entries.find { it.name == selectedSlotName } ?: ColorSlotSelection.PRIMARY
    }
    var lastTemplateIdForSlot by rememberSaveable { mutableStateOf(activeTemplate.id) }
    var activeLayerTab by rememberSaveable { mutableStateOf("Text") }
    var wheelTarget by remember { mutableStateOf<Pair<LayerWheelTarget, Long>?>(null) }

    LaunchedEffect(activeTemplate.id) {
        if (lastTemplateIdForSlot != activeTemplate.id) {
            lastTemplateIdForSlot = activeTemplate.id
            selectedSlotName = ColorSlotSelection.PRIMARY.name
        }
    }

    val quickFonts = remember {
        listOf(
            "inter_bold" to "Inter",
            "montserrat_extrabold" to "Montserrat",
            "bebas_neue_regular" to "Bebas",
            "bangers_regular" to "Bangers"
        )
    }

    val baseWeight = remember(resolvedFontId) { FontRepository.getDefaultWeight(resolvedFontId) }
    val hasHeavier = remember(resolvedFontId, baseWeight) {
        FontRepository.hasHeavierWeight(context, resolvedFontId, baseWeight)
    }
    val currentBold = activeOverrides.fontWeight != null && activeOverrides.fontWeight > baseWeight
    val defaultItalic = activeTemplate.skewDeg != 0f || activeTemplate.tiltDeg != 0f
    val currentItalic = activeOverrides.italic ?: defaultItalic

    val currentSizeScale = (activeOverrides.sizeScale ?: 1.0f).coerceIn(0.5f, 2.0f)
    val currentOpacity = (activeOverrides.textOpacity ?: 1.0f).coerceIn(0.2f, 1.0f)
    val currentWordSpacing = (activeOverrides.wordSpacing ?: 0f).coerceIn(-0.10f, 0.60f)
    val currentLetterSpacing = (activeOverrides.letterSpacing ?: activeTemplate.defaultLetterSpacingEm).coerceIn(-0.05f, 0.30f)
    val currentCase = activeOverrides.textCase ?: "TEMPLATE"
    val currentShadow = (activeOverrides.shadow?.opacity ?: if (activeTemplate.shadow) activeTemplate.shadowOpacity else 0f) > 0.05f

    val currentPrimaryCol = activeOverrides.textColor ?: activeTemplate.textColor

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Quick fonts row + All fonts button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(quickFonts, key = { it.first }) { (fontId, label) ->
                    val selected = resolvedFontId.equals(fontId, ignoreCase = true)
                    val tf = remember(fontId) { FontRepository.resolve(context, fontId) }
                    Box(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) Raised else Ground)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) Accent else DividerColor,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelectFont(fontId) }
                            .padding(horizontal = 12.dp)
                            .testTag("font_quick_$fontId"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontFamily = FontFamily(tf),
                            fontSize = 13.sp,
                            color = if (selected) Accent else TextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised)
                    .border(1.dp, Accent.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenAllFonts)
                    .padding(horizontal = 10.dp)
                    .testTag("studio_font_picker_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "All fonts",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Accent
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowRight,
                    contentDescription = "All fonts",
                    tint = Accent,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Size slider directly under horizontal fonts row (matching reference recording)
        DesignSystemSlider(
            label = "Size",
            value = currentSizeScale,
            onValueChange = onSizeScaleChange,
            valueRange = 0.5f..2.0f,
            valueText = "${(currentSizeScale * 100f).roundToInt()}%",
            modifier = Modifier.testTag("captions_size_slider")
        )

        // Layer sub-tabs: Text | Brand colors | Stroke | Glow | Background | Shadow | Curve
        val layerTabs = listOf("Text", "Brand", "Stroke", "Glow", "Background", "Shadow", "Curve")
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(layerTabs) { tabName ->
                val isSelected = activeLayerTab == tabName
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) CyanSelectionRing.copy(alpha = 0.16f) else Ground,
                    border = BorderStroke(1.dp, if (isSelected) CyanSelectionRing else DividerColor),
                    modifier = Modifier
                        .height(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { activeLayerTab = tabName }
                        .testTag("layer_tab_${tabName.lowercase()}")
                ) {
                    Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (tabName == "Brand") "Brand colors" else tabName,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) CyanSelectionRing else TextPrimary
                        )
                    }
                }
            }
        }

        when (activeLayerTab) {
            "Text" -> {
                PrimarySecondaryColourBlock(
                    activeTemplate = activeTemplate,
                    activeOverrides = activeOverrides,
                    selectedSlot = selectedSlot,
                    brandColors = brandColors,
                    onSelectSlot = { selectedSlotName = it.name },
                    onSwap = onSwapPrimarySecondary,
                    onRelinkSecondary = onRelinkSecondary,
                    onSelectFlatColor = { slot, argb ->
                        if (slot == ColorSlotSelection.PRIMARY) onUpdatePrimaryColor(argb)
                        else onUpdateSecondaryColor(argb)
                    },
                    onSelectGradient = onUpdatePrimaryGradient,
                    onResetSlotToTemplate = { slot ->
                        if (slot == ColorSlotSelection.PRIMARY) onResetPrimaryColor()
                        else onResetSecondaryColor()
                    },
                    onOpenColorWheel = { slot ->
                        val initCol = if (slot == ColorSlotSelection.PRIMARY) currentPrimaryCol else (activeOverrides.highlightColor ?: activeTemplate.highlightColor)
                        wheelTarget = (if (slot == ColorSlotSelection.PRIMARY) LayerWheelTarget.PRIMARY else LayerWheelTarget.SECONDARY) to initCol
                    },
                    onRequestEyedropper = onRequestEyedropper,
                    onSelectPair = onSelectPair,
                    onSelectHighlightTransition = onSelectHighlightTransition,
                    onAddBrandColor = { col -> onAddBrandColor(col) },
                    onRemoveBrandColor = onRemoveBrandColor
                )

                // Opacity slider
                DesignSystemSlider(
                    label = "Opacity",
                    value = currentOpacity,
                    onValueChange = onOpacityChange,
                    valueRange = 0.2f..1.0f,
                    valueText = "${(currentOpacity * 100f).roundToInt()}%",
                    modifier = Modifier.testTag("captions_opacity_slider")
                )

                // Word spacing slider directly under Opacity
                DesignSystemSlider(
                    label = "Word spacing",
                    value = currentWordSpacing,
                    onValueChange = onWordSpacingChange,
                    valueRange = -0.10f..0.60f,
                    valueText = "${(currentWordSpacing * 100f).roundToInt()}%",
                    modifier = Modifier.testTag("captions_word_spacing_slider")
                )

                // Letter spacing slider (-0.05 to 0.30 em)
                DesignSystemSlider(
                    label = "Letter spacing",
                    value = currentLetterSpacing,
                    onValueChange = onLetterSpacingChange,
                    valueRange = -0.05f..0.30f,
                    valueText = String.format("%.2fem", currentLetterSpacing),
                    modifier = Modifier.testTag("captions_letter_spacing_slider")
                )

                // Case (Template / AA / aa / Aa), Bold, Italic, Shadow
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Ground)
                            .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        listOf(
                            Triple("TEMPLATE", "Tpl", "captions_case_original"),
                            Triple("UPPER", "AA", "captions_case_upper"),
                            Triple("LOWER", "aa", "captions_case_lower"),
                            Triple("TITLE", "Aa", "captions_case_title")
                        ).forEach { (caseKey, label, tag) ->
                            val selected = currentCase.equals(caseKey, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (selected) Raised else Color.Transparent)
                                    .clickable { onSelectCase(caseKey) }
                                    .padding(horizontal = 8.dp)
                                    .testTag(tag),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Accent else TextPrimary
                                )
                            }
                        }
                    }

                    // Bold button (greyed out & disabled if font has no heavier weight)
                    Box(
                        modifier = Modifier
                            .height(40.dp)
                            .alpha(if (hasHeavier) 1f else 0.4f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (currentBold) Raised else Ground)
                            .border(
                                width = if (currentBold) 1.5.dp else 1.dp,
                                color = if (currentBold) Accent else DividerColor,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable(enabled = hasHeavier) { onToggleBold(!currentBold) }
                            .padding(horizontal = 9.dp)
                            .testTag("captions_bold_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.FormatBold,
                            contentDescription = "Bold",
                            tint = if (currentBold) Accent else TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    // Italic button (reflects real template state)
                    Box(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (currentItalic) Raised else Ground)
                            .border(
                                width = if (currentItalic) 1.5.dp else 1.dp,
                                color = if (currentItalic) Accent else DividerColor,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onToggleItalic(!currentItalic) }
                            .padding(horizontal = 9.dp)
                            .testTag("captions_italic_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.FormatItalic,
                            contentDescription = "Italic",
                            tint = if (currentItalic) Accent else TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Shadow", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                        Switch(
                            checked = currentShadow,
                            onCheckedChange = onToggleShadow,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Ground,
                                checkedTrackColor = Accent,
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = Raised
                            ),
                            modifier = Modifier.testTag("captions_shadow_switch")
                        )
                    }
                }

                // Rule 24 & Rule 2: Reset position + Reset all overrides
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onResetPosition,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .testTag("captions_reset_position_button")
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reset position", fontSize = 11.sp, color = TextPrimary)
                    }
                    OutlinedButton(
                        onClick = onResetAllOverrides,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("captions_reset_all_button")
                    ) {
                        Text("Reset", fontSize = 11.sp, color = Accent, fontWeight = FontWeight.Bold)
                    }
                }
            }

            "Brand" -> {
                BrandColorsSubPanel(
                    brandColors = brandColors,
                    currentPrimaryColor = currentPrimaryCol,
                    onApplyColor = { argb ->
                        if (selectedSlot == ColorSlotSelection.PRIMARY) onUpdatePrimaryColor(argb)
                        else onUpdateSecondaryColor(argb)
                    },
                    onAddBrandColor = { argb -> onAddBrandColor(argb) },
                    onRemoveBrandColor = onRemoveBrandColor,
                    onOpenColorWheelForBrand = {
                        wheelTarget = LayerWheelTarget.BRAND_ADD to currentPrimaryCol
                    }
                )
            }

            else -> {
                LayerSubPanelsContent(
                    layerTab = activeLayerTab,
                    activeTemplate = activeTemplate,
                    activeOverrides = activeOverrides,
                    brandColors = brandColors,
                    onStrokeChange = onStrokeChange,
                    onGlowToggle = onGlowToggle,
                    onGlowColorChange = onGlowColorChange,
                    onGlowStrengthChange = onGlowStrengthChange,
                    onGlowLinkedToggle = onGlowLinkedToggle,
                    onSelectBubble = onSelectBubble,
                    onBackgroundChange = onBackgroundChange,
                    onShadowToggle = onToggleShadow,
                    onShadowOverride = onShadowOverride,
                    onCurveChange = onCurveChange,
                    onOpenColorWheelForLayer = { layer, initCol ->
                        val target = when (layer) {
                            "Stroke" -> LayerWheelTarget.STROKE
                            "Glow" -> LayerWheelTarget.GLOW
                            "Background" -> LayerWheelTarget.BACKGROUND
                            else -> LayerWheelTarget.SHADOW
                        }
                        wheelTarget = target to initCol
                    },
                    onAddBrandColor = { col -> onAddBrandColor(col) },
                    onRemoveBrandColor = onRemoveBrandColor
                )
            }
        }
    }

    wheelTarget?.let { (target, initCol) ->
        FullColorPickerDialog(
            title = when (target) {
                LayerWheelTarget.PRIMARY -> "Primary colour"
                LayerWheelTarget.SECONDARY -> "Secondary colour"
                LayerWheelTarget.STROKE -> "Stroke colour"
                LayerWheelTarget.GLOW -> "Glow colour"
                LayerWheelTarget.BACKGROUND -> "Background colour"
                LayerWheelTarget.SHADOW -> "Shadow colour"
                LayerWheelTarget.BRAND_ADD -> "Save Brand color"
            },
            initialColor = initCol,
            onSaveToBrandColors = onAddBrandColor,
            onColorSelected = { picked ->
                when (target) {
                    LayerWheelTarget.PRIMARY -> onUpdatePrimaryColor(picked)
                    LayerWheelTarget.SECONDARY -> onUpdateSecondaryColor(picked)
                    LayerWheelTarget.STROKE -> onStrokeChange(picked, null)
                    LayerWheelTarget.GLOW -> onGlowColorChange(picked)
                    LayerWheelTarget.BACKGROUND -> onBackgroundChange(picked, null)
                    LayerWheelTarget.SHADOW -> onShadowOverride(picked, null, null, null, null)
                    LayerWheelTarget.BRAND_ADD -> { onAddBrandColor(picked) }
                }
                wheelTarget = null
            },
            onDismiss = { wheelTarget = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HighlightTabContent(
    words: List<Word>,
    activeTemplate: CaptionTemplate,
    activeOverrides: CaptionStyleOverrides,
    brandColors: List<Long>,
    isTranscribing: Boolean,
    onToggleWordHighlight: (wordIndex: Int) -> Unit,
    onSelectHighlightColor: (Long) -> Unit,
    onSelectHighlightTransition: (HighlightTransitionMode) -> Unit,
    onAddBrandColor: (Long) -> Boolean,
    onRemoveBrandColor: (Long) -> Unit,
    onRequestEyedropper: () -> Unit,
    onOpenEditWordsSheet: () -> Unit,
    onTranscribeNow: () -> Unit,
    onAddManualWords: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCustomColorDialog by remember { mutableStateOf(false) }

    val slotMeta = remember(activeTemplate.id) { CaptionCustomizationPresets.getColorSlotMeta(activeTemplate) }
    val currentHighlight = activeOverrides.highlightColor ?: activeTemplate.highlightColor
    val visibleIndexedWords = remember(words) {
        words.mapIndexedNotNull { idx, word ->
            if (word.outsideClip || word.text.isBlank()) null else idx to word
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Tap a word to highlight it. Tap again to remove.",
                fontSize = 11.sp,
                color = TextSecondary,
                modifier = Modifier.weight(1f)
            )
            if (visibleIndexedWords.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Raised,
                    border = BorderStroke(1.dp, DividerColor),
                    modifier = Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenEditWordsSheet)
                        .testTag("captions_edit_words_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit caption words", tint = Accent, modifier = Modifier.size(13.dp))
                        Text("Edit words", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Accent)
                    }
                }
            }
        }

        if (visibleIndexedWords.isEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onTranscribeNow,
                    enabled = !isTranscribing,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    Text(
                        text = if (isTranscribing) "Transcribing..." else "Generate captions",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedButton(
                    onClick = onAddManualWords,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(44.dp)
                ) {
                    Text("Type text", fontSize = 12.sp, color = TextPrimary)
                }
            }
        } else {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("captions_highlight_words_flow"),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(visibleIndexedWords, key = { it.first }) { (wordIdx, word) ->
                    val highlighted = word.style?.isKey == true || word.isSuggestedHighlight
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (highlighted) Color(currentHighlight).copy(alpha = 0.22f) else Ground)
                            .border(
                                width = if (highlighted) 1.5.dp else 1.dp,
                                color = if (highlighted) Color(currentHighlight) else DividerColor,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onToggleWordHighlight(wordIdx) }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("highlight_word_chip_$wordIdx"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = word.text.trim(),
                            fontSize = 13.sp,
                            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                            color = if (highlighted) Color(currentHighlight) else TextPrimary
                        )
                    }
                }
            }
        }

        if (slotMeta.highlightTransitionOptions.isNotEmpty()) {
            val activeTransition = activeOverrides.highlightTransition ?: slotMeta.defaultTransition
            HighlightChangeSegmentedControl(
                options = slotMeta.highlightTransitionOptions,
                selected = activeTransition,
                onSelect = onSelectHighlightTransition
            )
        }

        Text(
            text = slotMeta.secondaryLabel ?: "Highlight color",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextSecondary
        )
        FullSwatchRow(
            selectedColor = currentHighlight,
            templateColors = listOf(activeTemplate.highlightColor),
            brandColors = brandColors,
            showGradients = slotMeta.kind == TemplateColorKind.MOVING_HIGHLIGHT,
            onRequestEyedropper = onRequestEyedropper,
            onOpenColorWheel = { showCustomColorDialog = true },
            onSelectTemplateColor = { col -> onSelectHighlightColor(col) },
            onSelectFlatColor = onSelectHighlightColor,
            onSelectGradient = { top, _ -> onSelectHighlightColor(top) },
            onAddBrandColor = { onAddBrandColor(currentHighlight) },
            onRemoveBrandColor = onRemoveBrandColor,
            testTagPrefix = "captions_highlight_color",
            customColorTestTag = "captions_highlight_custom_color"
        )
    }

    if (showCustomColorDialog) {
        FullColorPickerDialog(
            title = "Highlight color",
            initialColor = currentHighlight,
            onSaveToBrandColors = onAddBrandColor,
            onColorSelected = { picked ->
                onSelectHighlightColor(picked)
                showCustomColorDialog = false
            },
            onDismiss = { showCustomColorDialog = false }
        )
    }
}
