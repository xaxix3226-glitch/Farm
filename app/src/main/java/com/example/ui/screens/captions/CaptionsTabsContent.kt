package com.example.ui.screens.captions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.Word
import com.example.ui.components.DesignSystemSlider
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.FontRepository
import kotlin.math.roundToInt

@Composable
fun TemplatesTabStripContent(
    selectedTemplateId: String,
    hasWords: Boolean,
    isTranscribing: Boolean,
    onSelectTemplate: (CaptionTemplate) -> Unit,
    onTranscribeNow: () -> Unit,
    onAddManualWords: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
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
                text = "TEMPLATES",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = TextSecondary,
                letterSpacing = 0.8.sp
            )
            Text(
                text = "Swipe for more templates",
                fontSize = 11.sp,
                color = TextSecondary
            )
        }

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("captions_templates_strip"),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(BuiltInTemplates.TEMPLATES, key = { it.id }) { tpl ->
                val isSelected = BuiltInTemplates.getById(selectedTemplateId).id == tpl.id
                val tplFontId = remember(tpl.id) {
                    FontRepository.resolveTemplateFontId(context, tpl, reportMissing = false)
                }
                val typeface = remember(tplFontId) {
                    FontRepository.resolve(context, tplFontId)
                }
                Column(
                    modifier = Modifier
                        .width(106.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSelected) Raised else Ground)
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) Accent else DividerColor,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { onSelectTemplate(tpl) }
                        .padding(horizontal = 8.dp, vertical = 10.dp)
                        .testTag("studio_template_pill_${tpl.id}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF0A0B0A)),
                        contentAlignment = Alignment.Center
                    ) {
                        val previewSample = when {
                            tpl.allCaps -> "WORD"
                            tpl.lowercaseOnly -> "word"
                            else -> "Word"
                        }
                        Text(
                            text = previewSample,
                            fontFamily = FontFamily(typeface),
                            fontSize = 15.sp,
                            color = Color(tpl.highlightColor),
                            maxLines = 1
                        )
                    }
                    Text(
                        text = tpl.name,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) Accent else TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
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
    }
}

@Composable
fun FontTabContent(
    activeTemplate: CaptionTemplate,
    activeOverrides: CaptionStyleOverrides,
    resolvedFontId: String,
    onSelectFont: (String) -> Unit,
    onOpenAllFonts: () -> Unit,
    onSelectColor: (Long) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onSelectCase: (String) -> Unit,
    onToggleBold: (Boolean) -> Unit,
    onToggleShadow: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showCustomColorDialog by remember { mutableStateOf(false) }

    val quickFonts = remember {
        listOf(
            "inter_bold" to "Inter",
            "montserrat_extrabold" to "Montserrat",
            "bebas_neue_regular" to "Bebas",
            "bangers_regular" to "Bangers"
        )
    }

    val colorSwatches = remember {
        listOf(
            0xFFFFFFFFL,
            0xFFECE8DCL,
            0xFFB6F26BL,
            0xFFFFD400L,
            0xFF19D3FFL,
            0xFFFF5C5CL,
            0xFFFF6EC7L
        )
    }

    val currentColor = activeOverrides.textColor ?: activeTemplate.textColor
    val currentOpacity = (activeOverrides.textOpacity ?: 1.0f).coerceIn(0.2f, 1.0f)
    val currentCase = activeOverrides.textCase ?: when {
        activeTemplate.allCaps -> "UPPER"
        activeTemplate.lowercaseOnly -> "LOWER"
        else -> "ORIGINAL"
    }
    val currentBold = (activeOverrides.fontWeight ?: 0) >= 700
    val currentShadow = (activeOverrides.shadow?.opacity ?: if (activeTemplate.shadow) activeTemplate.shadowOpacity else 0f) > 0.05f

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

        // Text color swatches + "+" custom color
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Color",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextSecondary
            )
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(colorSwatches.size) { idx ->
                    val argb = colorSwatches[idx]
                    val selected = (currentColor and 0x00FFFFFFL) == (argb and 0x00FFFFFFL)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) Accent else DividerColor,
                                shape = CircleShape
                            )
                            .clickable { onSelectColor(argb) }
                            .testTag("captions_text_color_$idx")
                    )
                }
                item {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Ground)
                            .border(1.dp, DividerColor, CircleShape)
                            .clickable { showCustomColorDialog = true }
                            .testTag("captions_color_custom_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Custom color",
                            tint = TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // Opacity slider
        DesignSystemSlider(
            label = "Opacity",
            value = currentOpacity,
            onValueChange = { onOpacityChange(it) },
            valueRange = 0.2f..1.0f,
            valueText = "${(currentOpacity * 100f).roundToInt()}%",
            modifier = Modifier.testTag("captions_opacity_slider")
        )

        // Case (Aa / AA / aa), Bold toggle, Shadow switch
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Ground)
                    .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                listOf("ORIGINAL" to "Aa", "UPPER" to "AA", "LOWER" to "aa").forEach { (caseKey, label) ->
                    val selected = currentCase.equals(caseKey, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) Raised else Color.Transparent)
                            .clickable { onSelectCase(caseKey) }
                            .padding(horizontal = 10.dp)
                            .testTag("captions_case_${caseKey.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Accent else TextPrimary
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .height(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (currentBold) Raised else Ground)
                    .border(
                        width = if (currentBold) 1.5.dp else 1.dp,
                        color = if (currentBold) Accent else DividerColor,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { onToggleBold(!currentBold) }
                    .padding(horizontal = 12.dp)
                    .testTag("captions_bold_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FormatBold,
                        contentDescription = "Bold",
                        tint = if (currentBold) Accent else TextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Bold",
                        fontSize = 12.sp,
                        fontWeight = if (currentBold) FontWeight.Bold else FontWeight.Medium,
                        color = if (currentBold) Accent else TextPrimary
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Shadow",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary
                )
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
    }

    if (showCustomColorDialog) {
        CustomHexColorDialog(
            initialArgb = currentColor,
            onConfirm = { picked ->
                onSelectColor(picked)
                showCustomColorDialog = false
            },
            onDismiss = { showCustomColorDialog = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HighlightTabContent(
    words: List<Word>,
    activeTemplate: CaptionTemplate,
    activeOverrides: CaptionStyleOverrides,
    isTranscribing: Boolean,
    onToggleWordHighlight: (wordIndex: Int) -> Unit,
    onSelectHighlightColor: (Long) -> Unit,
    onTranscribeNow: () -> Unit,
    onAddManualWords: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCustomColorDialog by remember { mutableStateOf(false) }

    val highlightSwatches = remember {
        listOf(
            0xFFB6F26BL, // Accent lime
            0xFFFFD400L, // Gold
            0xFF3BE0C8L, // Teal
            0xFF19D3FFL, // Sky
            0xFFFF5C5CL, // Coral
            0xFFFF6EC7L, // Pink
            0xFFFFFFFFL  // White
        )
    }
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
        Text(
            text = "Tap a word to highlight it. Tap again to remove.",
            fontSize = 12.sp,
            color = TextSecondary
        )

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
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("captions_highlight_words_flow"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                visibleIndexedWords.forEach { (wordIdx, word) ->
                    val highlighted = word.style?.isKey == true || word.isSuggestedHighlight
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (highlighted) Color(currentHighlight).copy(alpha = 0.22f) else Ground)
                            .border(
                                width = if (highlighted) 1.5.dp else 1.dp,
                                color = if (highlighted) Color(currentHighlight) else DividerColor,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onToggleWordHighlight(wordIdx) }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("highlight_word_chip_$wordIdx")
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

        // Highlight color row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Highlight color",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextSecondary
            )
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(highlightSwatches.size) { idx ->
                    val argb = highlightSwatches[idx]
                    val selected = (currentHighlight and 0x00FFFFFFL) == (argb and 0x00FFFFFFL)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) TextPrimary else DividerColor,
                                shape = CircleShape
                            )
                            .clickable { onSelectHighlightColor(argb) }
                            .testTag("captions_highlight_color_$idx")
                    )
                }
                item {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Ground)
                            .border(1.dp, DividerColor, CircleShape)
                            .clickable { showCustomColorDialog = true }
                            .testTag("captions_highlight_custom_color"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Custom highlight color",
                            tint = TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }

    if (showCustomColorDialog) {
        CustomHexColorDialog(
            initialArgb = currentHighlight,
            onConfirm = { picked ->
                onSelectHighlightColor(picked)
                showCustomColorDialog = false
            },
            onDismiss = { showCustomColorDialog = false }
        )
    }
}

@Composable
private fun CustomHexColorDialog(
    initialArgb: Long,
    onConfirm: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    var hexInput by remember {
        mutableStateOf(String.format("%06X", (initialArgb and 0x00FFFFFFL).toInt()))
    }
    val parsedColor = remember(hexInput) {
        val clean = hexInput.trim().removePrefix("#")
        if (clean.length == 6) {
            clean.toLongOrNull(16)?.let { 0xFF000000L or it }
        } else null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface,
        title = {
            Text("Custom color", color = TextPrimary, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color(parsedColor ?: initialArgb))
                            .border(1.dp, DividerColor, CircleShape)
                    )
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { if (it.length <= 7) hexInput = it.uppercase() },
                        prefix = { Text("#", color = TextSecondary) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = DividerColor,
                            focusedContainerColor = Ground,
                            unfocusedContainerColor = Ground
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text("Enter 6-digit hex code (e.g. FF9500)", fontSize = 11.sp, color = TextSecondary)
            }
        },
        confirmButton = {
            Button(
                onClick = { parsedColor?.let(onConfirm) },
                enabled = parsedColor != null,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent)
            ) {
                Text("Apply", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
