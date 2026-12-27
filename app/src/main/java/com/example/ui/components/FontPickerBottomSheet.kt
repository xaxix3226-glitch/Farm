package com.example.ui.components

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import com.example.ui.theme.Accent
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.BackgroundDark
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OnAccent
import com.example.ui.theme.OnError
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.FontCategory
import com.example.util.FontItem
import com.example.util.FontRepository
import com.example.util.FontSource

private val PrimaryBlue = Color(0xFF3B82F6)

/**
 * Modal bottom sheet for selecting caption fonts.
 * Features an instant category-based filter (All, Clean, Impact, Playful, My Fonts),
 * live font sample previews, font hiding, font importing, and management.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FontPickerBottomSheet(
    currentFontId: String?,
    onFontSelected: (String) -> Unit,
    onDismiss: () -> Unit,
    sheetState: SheetState,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    // Listen to repository updates (hide, unhide, import, delete)
    val updateTick by FontRepository.fontsUpdateFlow.collectAsState()

    var selectedCategory by remember { mutableStateOf(FontCategory.ALL) }
    var showManagerDialog by remember { mutableStateOf(false) }
    var fontToConfirmHide by remember { mutableStateOf<FontItem?>(null) }
    var fontToConfirmDelete by remember { mutableStateOf<FontItem?>(null) }

    // Instant filtered font list based on currently selected category
    val visibleFonts = remember(selectedCategory, updateTick) {
        FontRepository.getFilteredFonts(context, selectedCategory, includeHidden = false)
    }

    val isCurrentFontMissing = remember(currentFontId, updateTick) {
        currentFontId != null && !FontRepository.isFontAvailable(context, currentFontId)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BackgroundDark,
        dragHandle = null,
        modifier = modifier.testTag("font_picker_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            // Header: Title + Manage Fonts action + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Choose Font",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Tap to apply • Long-press for options",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { showManagerDialog = true },
                        modifier = Modifier.testTag("manage_fonts_button")
                    ) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = "Manage Fonts",
                            modifier = Modifier.size(16.dp),
                            tint = AccentYellow
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Manage", color = AccentYellow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Warning Banner if current font is missing/deleted
            AnimatedVisibility(visible = isCurrentFontMissing) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ErrorRed.copy(alpha = 0.15f)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Active font is missing or deleted", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("Using default bold font until you pick a replacement", color = TextSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }

            // CATEGORY FILTER CHIPS ROW (Updates instantly on selection)
            val categories = listOf(
                FontCategory.ALL,
                FontCategory.CLEAN,
                FontCategory.IMPACT,
                FontCategory.PLAYFUL,
                FontCategory.MY_FONTS
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                categories.forEach { category ->
                    val isSelected = selectedCategory == category
                    val count = FontRepository.getFontCount(context, category)
                    val label = "${category.label} ($count)"

                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            // Instant update upon category selection
                            selectedCategory = category
                        },
                        label = {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = SurfaceDark,
                            labelColor = TextSecondary,
                            selectedContainerColor = AccentYellow,
                            selectedLabelColor = OnAccent
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            borderColor = if (isSelected) AccentYellow else DividerColor,
                            enabled = true,
                            selected = isSelected
                        ),
                        modifier = Modifier.testTag("category_chip_${category.name.lowercase()}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // FONT LIST
            if (visibleFonts.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(32.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (selectedCategory == FontCategory.MY_FONTS) {
                                "No imported fonts yet."
                            } else {
                                "No fonts available in this category."
                            },
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        if (selectedCategory == FontCategory.MY_FONTS) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Tap 'Manage' at the top to import .ttf or .otf files.",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(visibleFonts, key = { it.id }) { fontItem ->
                        val isSelected = currentFontId == fontItem.id
                        val typeface = remember(fontItem.id) {
                            FontRepository.resolve(context, fontItem.id)
                        }

                        FontListItem(
                            fontItem = fontItem,
                            typeface = typeface,
                            isSelected = isSelected,
                            onClick = {
                                onFontSelected(fontItem.id)
                                onDismiss()
                            },
                            onLongClick = {
                                if (fontItem.source == FontSource.BUNDLED) {
                                    fontToConfirmHide = fontItem
                                } else {
                                    fontToConfirmDelete = fontItem
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // Dialog for Confirming Hiding a Bundled Font
    fontToConfirmHide?.let { font ->
        AlertDialog(
            onDismissRequest = { fontToConfirmHide = null },
            title = { Text("Hide Font?", color = TextPrimary) },
            text = {
                Text(
                    "Hide \"${font.displayName}\" from the font picker? You can restore it anytime in Manage Fonts.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        FontRepository.hideFont(context, font.id)
                        fontToConfirmHide = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentYellow, contentColor = OnAccent)
                ) {
                    Text("Hide Font")
                }
            },
            dismissButton = {
                TextButton(onClick = { fontToConfirmHide = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = SurfaceDark
        )
    }

    // Dialog for Confirming Deleting an Imported Font
    fontToConfirmDelete?.let { font ->
        AlertDialog(
            onDismissRequest = { fontToConfirmDelete = null },
            title = { Text("Delete Font?", color = TextPrimary) },
            text = {
                Text(
                    "Permanently delete \"${font.displayName}\"? Clips using this font will fall back to the default font until re-assigned.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        FontRepository.deleteImportedFont(context, font.id)
                        fontToConfirmDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = OnError)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { fontToConfirmDelete = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = SurfaceDark
        )
    }

    // Full Font Manager Dialog
    if (showManagerDialog) {
        FontManagerDialog(
            onDismiss = { showManagerDialog = false }
        )
    }
}

/**
 * Individual font row item in the picker list.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FontListItem(
    fontItem: FontItem,
    typeface: Typeface,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fontFamily = remember(typeface) { FontFamily(typeface) }

    Surface(
        color = if (isSelected) SurfaceVariantDark else SurfaceDark,
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) AccentYellow else DividerColor
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("font_item_${fontItem.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = fontItem.displayName,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isSelected) AccentYellow else TextPrimary
                    )

                    // Small category tag
                    Box(
                        modifier = Modifier
                            .background(
                                color = if (fontItem.source == FontSource.IMPORTED) PrimaryBlue.copy(alpha = 0.2f) else DividerColor.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = if (fontItem.source == FontSource.IMPORTED) "My Font" else fontItem.category.label,
                            fontSize = 9.sp,
                            color = if (fontItem.source == FontSource.IMPORTED) PrimaryBlue else TextSecondary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // LIVE SAMPLE TEXT RENDERED WITH THIS EXACT FONT
                Text(
                    text = "The secret is here",
                    fontFamily = fontFamily,
                    fontSize = 18.sp,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isSelected) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .background(AccentYellow, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected",
                        tint = OnAccent,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * Font Manager Dialog providing font importing, imported font deletion,
 * and restoring hidden preloaded fonts.
 */
@Composable
fun FontManagerDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val updateTick by FontRepository.fontsUpdateFlow.collectAsState()

    val importedFonts = remember(updateTick) { FontRepository.getImportedFonts(context) }
    val hiddenFonts = remember(updateTick) { FontRepository.getHiddenFonts(context) }

    // System File Picker for importing .ttf / .otf
    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val result = FontRepository.importFont(context, uri)
            result.onSuccess { fontItem ->
                Toast.makeText(context, "Imported ${fontItem.displayName}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, "Import failed: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Manage Fonts", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. IMPORT SECTION
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Import Custom Font", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "Supports .ttf and .otf up to 10MB.",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                "Make sure you have the right to use any font you import.",
                                color = TextSecondary.copy(alpha = 0.8f),
                                fontSize = 10.sp,
                                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    // Launch file picker accepting font files or all binary
                                    fontPickerLauncher.launch("*/*")
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("import_font_action_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Select Font File (.ttf/.otf)", fontSize = 12.sp)
                            }
                        }
                    }
                }

                // 2. MY IMPORTED FONTS LIST
                item {
                    Text(
                        "Imported Fonts (${importedFonts.size})",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }

                if (importedFonts.isEmpty()) {
                    item {
                        Text("No custom fonts imported.", color = TextSecondary, fontSize = 11.sp)
                    }
                } else {
                    items(importedFonts, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(SurfaceDark, RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(item.displayName, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            IconButton(
                                onClick = {
                                    FontRepository.deleteImportedFont(context, item.id)
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = ErrorRed, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                // 3. HIDDEN FONTS LIST
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Hidden Preloaded Fonts (${hiddenFonts.size})",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )

                        if (hiddenFonts.isNotEmpty()) {
                            TextButton(
                                onClick = { FontRepository.restoreAllHiddenFonts(context) }
                            ) {
                                Text("Restore All", color = AccentYellow, fontSize = 11.sp)
                            }
                        }
                    }
                }

                if (hiddenFonts.isEmpty()) {
                    item {
                        Text("No fonts hidden.", color = TextSecondary, fontSize = 11.sp)
                    }
                } else {
                    items(hiddenFonts, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(SurfaceDark, RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(item.displayName, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            IconButton(
                                onClick = {
                                    FontRepository.unhideFont(context, item.id)
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Restore, contentDescription = "Unhide", tint = AccentYellow, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = SurfaceVariantDark, contentColor = TextPrimary)
            ) {
                Text("Done")
            }
        },
        containerColor = BackgroundDark
    )
}
