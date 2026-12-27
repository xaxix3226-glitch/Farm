package com.example.ui.screens.captions

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.OnError
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.FontCategory
import com.example.util.FontItem
import com.example.util.FontRepository
import com.example.util.FontSource

/**
 * Compact draggable half-sheet overlay capped strictly <= 45% of container height
 * so the top 50%+ video preview always remains visible while auditioning fonts live.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AllFontsHalfSheet(
    currentFontId: String?,
    maxAllowedHeight: Dp,
    onFontSelected: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val updateTick by FontRepository.fontsUpdateFlow.collectAsState()

    val minSheetHeight = (maxAllowedHeight * 0.72f).coerceAtLeast(180.dp)
    val clampedMaxHeight = maxAllowedHeight.coerceAtLeast(minSheetHeight)
    var sheetHeightDp by remember(clampedMaxHeight) {
        mutableFloatStateOf((clampedMaxHeight.value * 0.94f).coerceIn(minSheetHeight.value, clampedMaxHeight.value))
    }

    var searchQuery by remember { mutableStateOf("") }
    var showHidden by remember { mutableStateOf(false) }
    var actionTargetFont by remember { mutableStateOf<FontItem?>(null) }

    val allFonts = remember(updateTick, showHidden) {
        val visible = FontRepository.getFilteredFonts(context, FontCategory.ALL, includeHidden = false)
        if (!showHidden) visible
        else {
            val all = FontRepository.getFilteredFonts(context, FontCategory.ALL, includeHidden = true)
            all.filter { f -> visible.none { it.id == f.id } }
        }
    }

    val filteredFonts = remember(allFonts, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) allFonts
        else allFonts.filter { it.displayName.contains(q, ignoreCase = true) || it.id.contains(q, ignoreCase = true) }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val res = FontRepository.importFont(context, uri)
            res.onSuccess { imported ->
                Toast.makeText(context, "Imported ${imported.displayName}", Toast.LENGTH_SHORT).show()
                onFontSelected(imported.id)
            }.onFailure { err ->
                Toast.makeText(context, err.localizedMessage ?: "Failed to import font", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(sheetHeightDp.dp.coerceIn(minSheetHeight, clampedMaxHeight))
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(Surface)
            .border(
                width = 1.dp,
                color = DividerColor,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
            )
            .testTag("font_picker_sheet")
    ) {
        // Drag handle area
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(clampedMaxHeight, minSheetHeight) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        val dragDp = with(density) { dragAmount.toDp().value }
                        sheetHeightDp = (sheetHeightDp - dragDp).coerceIn(minSheetHeight.value, clampedMaxHeight.value)
                    }
                }
                .padding(top = 8.dp, bottom = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(TextSecondary.copy(alpha = 0.55f))
            )
        }

        // Header: All fonts + Import + Hidden + Done
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "All fonts",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TextButton(
                    onClick = { showHidden = !showHidden },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(36.dp)
                        .testTag("font_picker_hidden_toggle")
                ) {
                    Text(
                        text = if (showHidden) "Active" else "Hidden",
                        fontSize = 12.sp,
                        color = if (showHidden) Accent else TextSecondary
                    )
                }

                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Raised)
                        .clickable {
                            importLauncher.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-otf", "*/*"))
                        }
                        .padding(horizontal = 10.dp)
                        .testTag("font_picker_import_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Import font",
                        tint = Accent,
                        modifier = Modifier.size(14.dp)
                    )
                    Text("Import", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Accent)
                }

                TextButton(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(36.dp)
                        .testTag("font_picker_done_button")
                ) {
                    Text("Done", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Accent)
                }
            }
        }

        // Search input
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = {
                Text("Search fonts", fontSize = 12.sp, color = TextSecondary)
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            },
            trailingIcon = if (searchQuery.isNotEmpty()) {
                {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear search",
                        tint = TextSecondary,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { searchQuery = "" }
                    )
                }
            } else null,
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedBorderColor = Accent,
                unfocusedBorderColor = DividerColor,
                focusedContainerColor = Ground,
                unfocusedContainerColor = Ground
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .testTag("font_picker_search_input")
        )

        // 3-column grid of Aa + font name
        if (filteredFonts.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (showHidden) "No hidden fonts." else "No matching fonts.",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("font_picker_grid"),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredFonts, key = { it.id }) { fontItem ->
                    val isSelected = fontItem.id == currentFontId
                    val typeface = remember(fontItem.id, updateTick) {
                        FontRepository.resolve(context, fontItem.id)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) Raised else Ground)
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) Accent else DividerColor,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .combinedClickable(
                                onClick = {
                                    if (showHidden) {
                                        FontRepository.unhideFont(context, fontItem.id)
                                    }
                                    onFontSelected(fontItem.id)
                                },
                                onLongClick = { actionTargetFont = fontItem }
                            )
                            .padding(horizontal = 6.dp, vertical = 10.dp)
                            .testTag("font_grid_item_${fontItem.id}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Aa",
                            fontSize = 20.sp,
                            fontFamily = FontFamily(typeface),
                            color = if (isSelected) Accent else TextPrimary,
                            maxLines = 1
                        )
                        Text(
                            text = fontItem.displayName,
                            fontSize = 10.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) Accent else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }

    actionTargetFont?.let { target ->
        val isBundled = target.source == FontSource.BUNDLED
        val isHidden = showHidden
        AlertDialog(
            onDismissRequest = { actionTargetFont = null },
            containerColor = Surface,
            title = {
                Text(target.displayName, color = TextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    text = if (isBundled) {
                        if (isHidden) "Restore this built-in font so it appears in All fonts?"
                        else "Hide this built-in font from the font list? You can restore it anytime."
                    } else {
                        "Delete this imported custom font file from the device?"
                    },
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        when {
                            isBundled && isHidden -> FontRepository.unhideFont(context, target.id)
                            isBundled -> FontRepository.hideFont(context, target.id)
                            else -> FontRepository.deleteImportedFont(context, target.id)
                        }
                        actionTargetFont = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isBundled && isHidden) Accent else ErrorRed,
                        contentColor = if (isBundled && isHidden) OnAccent else OnError
                    )
                ) {
                    Icon(
                        imageVector = when {
                            isBundled && isHidden -> Icons.Default.Restore
                            isBundled -> Icons.Default.VisibilityOff
                            else -> Icons.Default.Delete
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when {
                            isBundled && isHidden -> "Restore"
                            isBundled -> "Hide font"
                            else -> "Delete"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { actionTargetFont = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}
