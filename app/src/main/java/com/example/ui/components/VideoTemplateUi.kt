package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.VideoTemplate
import com.example.domain.model.VideoTemplateGroup
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OnAccent
import com.example.ui.theme.OnError
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Single compact row shown on ImportScreen and BatchScreen.
 * Displays only the chosen template ("Template: None" or "Template: <name>").
 */
@Composable
fun VideoTemplateRow(
    selectedTemplateName: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = selectedTemplateName?.takeIf { it.isNotBlank() } ?: "None"
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("video_template_row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Layers,
            contentDescription = null,
            tint = if (selectedTemplateName.isNullOrBlank()) TextSecondary else Accent,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = "Template: $label",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = "Choose video template",
            tint = TextSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoTemplatePickerSheet(
    templates: List<VideoTemplate>,
    selectedTemplateId: String?,
    hasActiveClip: Boolean,
    onSelectTemplate: (String?) -> Unit,
    onRenameTemplate: (String, String) -> Unit,
    onDeleteTemplate: (String) -> Unit,
    onUpdateTemplateFromClip: (String) -> Unit,
    onToggleGroup: (String, VideoTemplateGroup, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editingTogglesTemplateId by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<VideoTemplate?>(null) }
    var deleteTarget by remember { mutableStateOf<VideoTemplate?>(null) }

    val activeTogglesTemplate = remember(templates, editingTogglesTemplateId) {
        editingTogglesTemplateId?.let { id -> templates.firstOrNull { it.id == id } }
    }
    val selectedTemplate = remember(templates, selectedTemplateId) {
        selectedTemplateId?.let { id -> templates.firstOrNull { it.id == id } }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Surface,
        contentColor = TextPrimary,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(DividerColor)
            )
        },
        modifier = Modifier.testTag("video_template_picker_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (activeTogglesTemplate != null) {
                WhatGetsCopiedContent(
                    template = activeTogglesTemplate,
                    onBack = { editingTogglesTemplateId = null },
                    onToggleGroup = { group, enabled ->
                        onToggleGroup(activeTogglesTemplate.id, group, enabled)
                    }
                )
            } else {
                Text(
                    text = "Video Template",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Text(
                    text = "Applies saved style settings without changing cuts, transcript, or hook text.",
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )

                Spacer(Modifier.height(4.dp))

                // "None" option
                TemplateChoiceRow(
                    title = "None",
                    subtitle = "Use default settings",
                    selected = selectedTemplateId == null,
                    onClick = {
                        onSelectTemplate(null)
                        onDismiss()
                    },
                    modifier = Modifier.testTag("video_template_option_none")
                )

                if (templates.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Raised)
                            .padding(14.dp)
                    ) {
                        Text(
                            text = "No saved templates yet. While editing a clip, open the menu at the top right and choose \"Save as template\".",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            lineHeight = 18.sp
                        )
                    }
                } else {
                    templates.forEach { template ->
                        val isSelected = template.id == selectedTemplateId
                        val enabledCount = template.displayGroups().count { template.isGroupEnabled(it) }
                        var menuExpanded by remember(template.id) { mutableStateOf(false) }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) Accent.copy(alpha = 0.14f) else Raised)
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) Accent.copy(alpha = 0.55f) else DividerColor,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    onSelectTemplate(template.id)
                                    onDismiss()
                                }
                                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                                .testTag("video_template_option_${template.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = template.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$enabledCount style group${if (enabledCount == 1) "" else "s"} on",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = Accent,
                                    modifier = Modifier
                                        .padding(end = 4.dp)
                                        .size(18.dp)
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { menuExpanded = true },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("video_template_menu_${template.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "Template options for ${template.name}",
                                        tint = TextSecondary
                                    )
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false },
                                    containerColor = Raised
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Rename", color = TextPrimary) },
                                        onClick = {
                                            menuExpanded = false
                                            renameTarget = template
                                        },
                                        modifier = Modifier.testTag("video_template_rename_${template.id}")
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                "Update with this clip's settings",
                                                color = if (hasActiveClip) TextPrimary else TextSecondary
                                            )
                                        },
                                        enabled = hasActiveClip,
                                        onClick = {
                                            menuExpanded = false
                                            onUpdateTemplateFromClip(template.id)
                                        },
                                        modifier = Modifier.testTag("video_template_update_${template.id}")
                                    )
                                    DropdownMenuItem(
                                        text = { Text("What gets copied", color = TextPrimary) },
                                        onClick = {
                                            menuExpanded = false
                                            editingTogglesTemplateId = template.id
                                        },
                                        modifier = Modifier.testTag("video_template_toggles_${template.id}")
                                    )
                                    HorizontalDivider(color = DividerColor)
                                    DropdownMenuItem(
                                        text = { Text("Delete", color = ErrorRed) },
                                        onClick = {
                                            menuExpanded = false
                                            deleteTarget = template
                                        },
                                        modifier = Modifier.testTag("video_template_delete_${template.id}")
                                    )
                                }
                            }
                        }
                    }

                    // "What gets copied" link in the sheet
                    val toggleTarget = selectedTemplate ?: templates.firstOrNull()
                    if (toggleTarget != null) {
                        HorizontalDivider(
                            color = DividerColor,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { editingTogglesTemplateId = toggleTarget.id }
                                .padding(horizontal = 8.dp, vertical = 10.dp)
                                .testTag("video_template_what_gets_copied_link"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = null,
                                tint = Accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "What gets copied",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Accent,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = toggleTarget.name,
                                fontSize = 12.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { tpl ->
        RenameVideoTemplateDialog(
            currentName = tpl.name,
            onDismiss = { renameTarget = null },
            onSave = { newName ->
                onRenameTemplate(tpl.id, newName)
                renameTarget = null
            }
        )
    }

    deleteTarget?.let { tpl ->
        DeleteVideoTemplateDialog(
            templateName = tpl.name,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                onDeleteTemplate(tpl.id)
                deleteTarget = null
            }
        )
    }
}

@Composable
private fun TemplateChoiceRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Accent.copy(alpha = 0.14f) else Raised)
            .border(
                width = 1.dp,
                color = if (selected) Accent.copy(alpha = 0.55f) else DividerColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = TextSecondary
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Selected",
                tint = Accent,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun WhatGetsCopiedContent(
    template: VideoTemplate,
    onBack: () -> Unit,
    onToggleGroup: (VideoTemplateGroup, Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .size(48.dp)
                .testTag("what_gets_copied_back_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back to templates",
                tint = TextPrimary
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "What gets copied",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = "Saved for ${template.name}",
                fontSize = 12.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    Spacer(Modifier.height(4.dp))

    // Only display groups that this template actually contains
    template.displayGroups().forEach { group ->
        val checked = template.isGroupEnabled(group)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Raised)
                .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                .clickable { onToggleGroup(group, !checked) }
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .testTag("template_group_row_${group.name.lowercase()}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.label,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Text(
                    text = group.subtitle,
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 16.sp
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = { onToggleGroup(group, it) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = OnAccent,
                    checkedTrackColor = Accent,
                    uncheckedThumbColor = TextSecondary,
                    uncheckedTrackColor = Surface,
                    uncheckedBorderColor = DividerColor
                ),
                modifier = Modifier.testTag("template_group_switch_${group.name.lowercase()}")
            )
        }
    }
}

@Composable
fun SaveVideoTemplateDialog(
    defaultName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var name by remember { mutableStateOf(defaultName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface,
        title = {
            Text(
                text = "Save as template",
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Saves this clip's style settings on your device. Cuts, transcript, hook text, and flashes are never included.",
                    fontSize = 13.sp,
                    color = TextSecondary,
                    lineHeight = 18.sp
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Template name") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = DividerColor,
                        focusedLabelColor = Accent,
                        unfocusedLabelColor = TextSecondary,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = Accent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_video_template_name_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim()) },
                enabled = name.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Accent,
                    contentColor = OnAccent
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("save_video_template_confirm_button")
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("save_video_template_cancel_button")
            ) {
                Text("Cancel", color = TextSecondary)
            }
        },
        modifier = Modifier.testTag("save_video_template_dialog")
    )
}

@Composable
private fun RenameVideoTemplateDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface,
        title = {
            Text(
                text = "Rename template",
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("Template name") },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = DividerColor,
                    focusedLabelColor = Accent,
                    unfocusedLabelColor = TextSecondary,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = Accent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rename_video_template_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim()) },
                enabled = name.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Accent,
                    contentColor = OnAccent
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("rename_video_template_confirm_button")
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Cancel", color = TextSecondary)
            }
        },
        modifier = Modifier.testTag("rename_video_template_dialog")
    )
}

@Composable
private fun DeleteVideoTemplateDialog(
    templateName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface,
        title = {
            Text(
                text = "Delete template?",
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = "Remove \"$templateName\" from this device?",
                color = TextSecondary
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ErrorRed,
                    contentColor = OnError
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("delete_video_template_confirm_button")
            ) {
                Text("Delete", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Cancel", color = TextPrimary)
            }
        },
        modifier = Modifier.testTag("delete_video_template_dialog")
    )
}
