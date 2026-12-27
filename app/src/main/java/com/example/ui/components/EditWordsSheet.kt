package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.Word
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OnAccent
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceHighlight
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.util.TimeUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditWordsSheet(
    words: List<Word>,
    onUpdateWord: (index: Int, updatedWord: Word) -> Unit,
    onDeleteWord: (index: Int) -> Unit,
    onMergeWords: (index1: Int, index2: Int) -> Unit,
    onReplaceAllWordOccurrences: (targetWord: String, replacementText: String) -> Unit = { _, _ -> },
    onReplaceSentence: ((String) -> Unit)? = null,
    onReTranscribe: () -> Unit,
    onDismiss: () -> Unit,
    sheetState: SheetState
) {
    var editingWordIndex by remember { mutableStateOf<Int?>(null) }
    var editText by remember { mutableStateOf("") }
    var showConfirmReTranscribe by remember { mutableStateOf(false) }
    var showEditSentenceDialog by remember { mutableStateOf(false) }
    var sentenceDraft by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDark,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 300.dp) // Max 38% screen height keeping video preview visible
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Edit Words (${words.size})",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Tap word to edit",
                        fontSize = 11.sp,
                        color = TextTertiary
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onReplaceSentence != null && words.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                sentenceDraft = words.filter { !it.outsideClip }.joinToString(" ") { it.text.trim() }
                                showEditSentenceDialog = true
                            },
                            modifier = Modifier.testTag("edit_sentence_button")
                        ) {
                            Text("Edit all", fontSize = 11.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    TextButton(
                        onClick = { showConfirmReTranscribe = true },
                        modifier = Modifier.testTag("retranscribe_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = AccentYellow, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Re-transcribe", fontSize = 11.sp, color = AccentYellow, fontWeight = FontWeight.SemiBold)
                    }

                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (words.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No words generated yet. Tap 'Generate captions' to transcribe.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(words) { index, word ->
                        WordEditItemRow(
                            word = word,
                            canMergePrev = index > 0,
                            canMergeNext = index < words.lastIndex,
                            onEdit = {
                                editingWordIndex = index
                                editText = word.text
                            },
                            onDelete = { onDeleteWord(index) },
                            onMergePrev = { onMergeWords(index - 1, index) },
                            onMergeNext = { onMergeWords(index, index + 1) },
                            onNudgeStart = { deltaMs ->
                                onUpdateWord(index, word.copy(startMs = (word.startMs + deltaMs).coerceAtLeast(0L)))
                            },
                            onNudgeEnd = { deltaMs ->
                                onUpdateWord(index, word.copy(endMs = (word.endMs + deltaMs).coerceAtLeast(word.startMs + 50L)))
                            }
                        )
                    }
                }
            }
        }
    }

    // Edit Word Text Dialog
    editingWordIndex?.let { index ->
        AlertDialog(
            onDismissRequest = { editingWordIndex = null },
            title = { Text("Edit Word", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = AccentYellow,
                        unfocusedBorderColor = DividerColor
                    )
                )
            },
            confirmButton = {
                val original = words.getOrNull(index)
                if (original == null) {
                    TextButton(onClick = { editingWordIndex = null }) {
                        Text("Close", color = TextSecondary)
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(
                            onClick = {
                                onReplaceAllWordOccurrences(original.text, editText.trim())
                                onUpdateWord(index, original.copy(text = editText.trim()))
                                editingWordIndex = null
                            }
                        ) {
                            Text("Fix everywhere", color = AccentYellow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = {
                                onUpdateWord(index, original.copy(text = editText.trim()))
                                editingWordIndex = null
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentYellow, contentColor = OnAccent)
                        ) {
                            Text("Save")
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { editingWordIndex = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = SurfaceDark
        )
    }

    // Re-transcribe Confirmation Dialog
    if (showConfirmReTranscribe) {
        AlertDialog(
            onDismissRequest = { showConfirmReTranscribe = false },
            title = { Text("Manual edits will be lost", color = TextPrimary) },
            text = {
                Text(
                    text = "Re-transcribing this clip will overwrite your manual word edits.",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showConfirmReTranscribe = false }) {
                        Text("Keep my edits", color = AccentYellow)
                    }
                    Button(
                        onClick = {
                            showConfirmReTranscribe = false
                            onReTranscribe()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentYellow, contentColor = OnAccent)
                    ) {
                        Text("Overwrite")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmReTranscribe = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = SurfaceDark
        )
    }

    if (showEditSentenceDialog && onReplaceSentence != null) {
        AlertDialog(
            onDismissRequest = { showEditSentenceDialog = false },
            title = { Text("Edit caption text", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = sentenceDraft,
                    onValueChange = { sentenceDraft = it },
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = AccentYellow,
                        unfocusedBorderColor = DividerColor
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onReplaceSentence(sentenceDraft)
                        showEditSentenceDialog = false
                    },
                    enabled = sentenceDraft.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentYellow, contentColor = OnAccent)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditSentenceDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = SurfaceDark
        )
    }
}

@Composable
fun WordEditItemRow(
    word: Word,
    canMergePrev: Boolean,
    canMergeNext: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMergePrev: () -> Unit,
    onMergeNext: () -> Unit,
    onNudgeStart: (Long) -> Unit,
    onNudgeEnd: (Long) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceVariantDark)
            .border(0.5.dp, DividerColor, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Word text (clickable to edit)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(0.45f)
                    .clickable(onClick = onEdit)
            ) {
                Text(
                    text = word.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentYellow
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(Icons.Default.Edit, contentDescription = "Edit text", tint = TextTertiary, modifier = Modifier.size(12.dp))
            }

            // Timestamps
            Text(
                text = "${TimeUtil.formatMs(word.startMs)} - ${TimeUtil.formatMs(word.endMs)}",
                fontSize = 11.sp,
                color = TextSecondary,
                modifier = Modifier.weight(0.35f)
            )

            // Nudge & Merge Actions
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Nudge start -50ms / +50ms
                SmallActionButton("-50") { onNudgeStart(-50L) }
                SmallActionButton("+50") { onNudgeEnd(50L) }

                // Merge next
                if (canMergeNext) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(SurfaceHighlight)
                            .clickable(onClick = onMergeNext),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.MergeType, contentDescription = "Merge with next", tint = TextPrimary, modifier = Modifier.size(14.dp))
                    }
                }

                // Delete
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(SurfaceHighlight)
                        .clickable(onClick = onDelete),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete word", tint = ErrorRed, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
fun SmallActionButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(SurfaceHighlight)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Text(text = label, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
    }
}
