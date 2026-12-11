package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.compose.foundation.layout.defaultMinSize
import com.example.domain.findclips.FindClipsDiagnostics
import com.example.ui.MainViewModel
import com.example.ui.theme.Accent
import com.example.ui.theme.Amber
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.AppErrorEntry
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.FontFileCheckItem
import com.example.util.FontSelfCheckResult
import java.util.Locale

@Composable
fun SettingsDiagnosticsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val entries by AppErrorReporter.entries.collectAsState()
    val captionTimingResult by viewModel.captionTimingCheckResult.collectAsState()
    val isFontCheckOpen by viewModel.isFontCheckOpen.collectAsState()
    val fontSelfCheckResult by viewModel.fontSelfCheckResult.collectAsState()
    val findClipsDiagnostics by viewModel.findClipsDiagnostics.collectAsState()
    var selectedEntry by remember { mutableStateOf<AppErrorEntry?>(null) }

    if (isFontCheckOpen) {
        FontCheckScreen(
            result = fontSelfCheckResult,
            onBack = { viewModel.closeFontCheck() },
            onRerun = { viewModel.runFontCheck() },
            modifier = modifier
        )
        return
    }

    BackHandler {
        viewModel.closeSettingsDiagnostics()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("settings_diagnostics_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // HEADER
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IconButton(
                onClick = { viewModel.closeSettingsDiagnostics() },
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Raised)
                    .testTag("diagnostics_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = TextPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Settings and Diagnostics",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "${entries.size} recent diagnostic entr${if (entries.size == 1) "y" else "ies"}",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
        }

        // ACTION BAR: COPY ALL, SHARE LOG, CLEAR
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val text = AppErrorReporter.formatAllForCopy()
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Clip Farm Diagnostics", text))
                    Toast.makeText(context, "Copied diagnostics", Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f).height(48.dp).testTag("diagnostics_copy_all_button")
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copy all", fontSize = 12.sp, color = TextPrimary)
            }

            OutlinedButton(
                onClick = {
                    try {
                        val file = AppErrorReporter.getLogFile(context)
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            file
                        )
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, "Clip Farm Diagnostics Log")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share log"))
                    } catch (e: Exception) {
                        AppErrorReporter.report("SettingsDiagnostics", e, "Could not share log file: ${e.localizedMessage}")
                        Toast.makeText(context, "Share failed: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f).height(48.dp).testTag("diagnostics_share_log_button")
            ) {
                Icon(Icons.Default.Share, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Share log", fontSize = 12.sp, color = TextPrimary)
            }

            OutlinedButton(
                onClick = {
                    AppErrorReporter.clearAll()
                    Toast.makeText(context, "Cleared diagnostics", Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f).height(48.dp).testTag("diagnostics_clear_button")
            ) {
                Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Clear", fontSize = 12.sp, color = ErrorRed)
            }
        }

        // SCROLLABLE DIAGNOSTICS BODY (Shortcut rows + Last Find Clips run + Caption timing + Log entries)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 20.dp)
                .testTag("diagnostics_scroll_body"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // SELF-TEST SHORTCUT ROW
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                    .clickable { viewModel.openSelfTest() }
                    .padding(horizontal = 14.dp, vertical = 14.dp)
                    .testTag("diagnostics_open_selftest_row"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Codec & Layout Self-Test", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Text("Run on-device diagnostics and frame verification", fontSize = 12.sp, color = TextSecondary)
                }
                Text("Open", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Accent)
            }

            // CHECK CAPTION TIMING BUTTON ROW
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                    .clickable { viewModel.checkCurrentClipCaptionTiming() }
                    .padding(horizontal = 14.dp, vertical = 14.dp)
                    .testTag("diagnostics_check_caption_timing_row"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Check caption timing", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Text("Verify real words of current clip against current template rules", fontSize = 12.sp, color = TextSecondary)
                }
                Text("Run", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Accent)
            }

            // FONT CHECK ROW
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                    .clickable { viewModel.openFontCheck() }
                    .padding(horizontal = 14.dp, vertical = 14.dp)
                    .testTag("diagnostics_font_check_row"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Font check", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    val fontSummary = fontSelfCheckResult?.let { res ->
                        "${res.fontFiles.size} files • ${res.duplicateCount} duplicate • ${res.templateWarnings.size} missing weight"
                    } ?: "Inspect res/font files, sizes, SHA-256 checksums, rendered samples & weights"
                    Text(fontSummary, fontSize = 12.sp, color = TextSecondary)
                }
                Text("Open", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Accent)
            }

            if (findClipsDiagnostics != null) {
                FindClipsDiagnosticsCard(
                    diagnostics = findClipsDiagnostics!!,
                    onCopy = { formatted ->
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("Find Clips Diagnostics", formatted))
                        Toast.makeText(context, "Copied Find Clips diagnostics", Toast.LENGTH_SHORT).show()
                    }
                )
            }

            captionTimingResult?.let { result ->
                val cardTint = when {
                    !result.hasTranscript -> Amber
                    result.violations.isNotEmpty() -> ErrorRed
                    else -> Accent
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Surface)
                        .border(1.dp, cardTint.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("diagnostics_caption_timing_result"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val headline = when {
                        !result.hasTranscript -> "No transcript words on ${result.clipTitle}"
                        result.violations.isEmpty() -> "Caption timing OK (${result.wordCount} words, ${result.groupCount} groups)"
                        else -> "${result.violations.size} timing violation${if (result.violations.size == 1) "" else "s"} found"
                    }
                    Text(headline, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = cardTint)
                    if (result.templateName.isNotBlank()) {
                        Text(
                            text = "${result.clipTitle} • ${result.templateName} • ${result.checkedSampleCount} samples",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    result.violations.take(6).forEach { v ->
                        Text(
                            text = "• \"${v.wordText}\" @ ${v.timeMs}ms (${v.rule}): ${v.details}",
                            fontSize = 11.sp,
                            color = TextPrimary
                        )
                    }
                    if (result.violations.size > 6) {
                        Text(
                            text = "+ ${result.violations.size - 6} more (see diagnostic log below)",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                }
            }

            if (entries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = Accent, modifier = Modifier.size(32.dp))
                        Text("No errors or warnings recorded", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text("Errors, warnings, and fallback notices will appear here.", fontSize = 12.sp, color = TextSecondary)
                    }
                }
            } else {
                entries.forEach { entry ->
                    val tint = when (entry.severity) {
                        AppErrorSeverity.ERROR -> ErrorRed
                        AppErrorSeverity.WARNING -> Amber
                        AppErrorSeverity.NOTICE -> Accent
                    }
                    val icon = when (entry.severity) {
                        AppErrorSeverity.ERROR -> Icons.Default.ErrorOutline
                        AppErrorSeverity.WARNING -> Icons.Default.WarningAmber
                        AppErrorSeverity.NOTICE -> Icons.Default.Info
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Surface)
                            .border(1.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .clickable { selectedEntry = entry }
                            .padding(12.dp)
                            .testTag("diagnostic_entry_${entry.id}"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(icon, contentDescription = entry.severity.label, tint = tint, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "${entry.source} • ${entry.severity.label}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = tint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = entry.timeFormatted,
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                        Text(
                            text = entry.message,
                            fontSize = 13.sp,
                            color = TextPrimary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    selectedEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { selectedEntry = null },
            title = {
                Text("${entry.source} • ${entry.severity.label}", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(entry.timeFormatted, fontSize = 12.sp, color = TextSecondary)
                    Text(entry.message, fontSize = 14.sp, color = TextPrimary)
                    if (entry.stackTrace.isNotBlank()) {
                        Text(
                            text = entry.stackTrace.trim(),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = TextSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Raised)
                                .padding(8.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val txt = buildString {
                            appendLine("[${entry.timeFormatted}] [${entry.severity.label}] [${entry.source}]")
                            appendLine(entry.message)
                            if (entry.stackTrace.isNotBlank()) appendLine(entry.stackTrace.trim())
                        }.trim()
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("Diagnostic Entry", txt))
                        Toast.makeText(context, "Copied entry", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Copy", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedEntry = null }, modifier = Modifier.height(48.dp)) {
                    Text("Close", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }
}

@Composable
private fun FontCheckScreen(
    result: FontSelfCheckResult?,
    onBack: () -> Unit,
    onRerun: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler {
        onBack()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("font_check_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // HEADER
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Raised)
                    .testTag("font_check_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = TextPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Font check",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                val subtitle = if (result == null) {
                    "Scanning res/font..."
                } else {
                    "${result.fontFiles.size} fonts • ${result.duplicateCount} duplicate checksums • ${result.failedLoadCount} failed"
                }
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
            IconButton(
                onClick = onRerun,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Raised)
                    .testTag("font_check_rerun_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Re-run font check",
                    tint = Accent
                )
            }
        }

        if (result == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Checking fonts...", color = TextSecondary, fontSize = 14.sp)
            }
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("font_check_list"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            if (result.templateWarnings.isNotEmpty()) {
                item(key = "template_warnings_card") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Surface)
                            .border(1.dp, Amber.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                            .testTag("font_check_template_warnings"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.WarningAmber, contentDescription = "Missing template font weight", tint = Amber, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Template weight warnings (${result.templateWarnings.size})",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Amber
                            )
                        }
                        result.templateWarnings.forEach { warning ->
                            Text(
                                text = "• ${warning.message} (${warning.templateName})",
                                fontSize = 12.sp,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            items(result.fontFiles, key = { it.resName }) { item ->
                FontCheckItemCard(item = item)
            }
        }
    }
}

@Composable
private fun FontCheckItemCard(item: FontFileCheckItem) {
    val hasIssue = !item.loadedSuccessfully || item.identicalTo.isNotEmpty()
    val borderColor = if (hasIssue) ErrorRed else DividerColor

    val declaredWeight = FontWeight(item.declaredWeight)
    val declaredStyle = if (item.isItalic) FontStyle.Italic else FontStyle.Normal
    val fontFamily = remember(item.resId, item.declaredWeight, item.isItalic, item.loadedSuccessfully) {
        if (item.loadedSuccessfully && item.resId != 0) {
            FontFamily(
                Font(
                    resId = item.resId,
                    weight = declaredWeight,
                    style = declaredStyle
                )
            )
        } else {
            FontFamily.Default
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Surface)
            .border(if (hasIssue) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("font_check_item_${item.resName}"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.fileName,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (!item.loadedSuccessfully) ErrorRed else TextPrimary
                )
                Text(
                    text = "${item.displayName} • ${item.declaredWeightLabel}",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
            Text(
                text = "${item.sizeBytes} bytes (${String.format(Locale.US, "%.1f KB", item.sizeBytes / 1024f)})",
                fontSize = 11.sp,
                color = TextSecondary
            )
        }

        Text(
            text = "SHA-256: ${item.checksumSha256.ifBlank { "(unavailable)" }}",
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            color = TextSecondary
        )

        if (!item.loadedSuccessfully) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.ErrorOutline, contentDescription = "Font load failed", tint = ErrorRed, modifier = Modifier.size(16.dp))
                Text(
                    text = "Failed to load: ${item.loadError ?: "unknown error"}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = ErrorRed
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Ground)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Aa Bb 123 Hamburgefonstiv",
                    fontFamily = fontFamily,
                    fontWeight = declaredWeight,
                    fontStyle = declaredStyle,
                    fontSize = 18.sp,
                    color = TextPrimary
                )
            }
        }

        if (item.identicalTo.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.ErrorOutline, contentDescription = "Identical checksum", tint = ErrorRed, modifier = Modifier.size(16.dp))
                Text(
                    text = "identical to ${item.identicalTo.joinToString(", ")}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = ErrorRed
                )
            }
        }
    }
}

@Composable
private fun FindClipsDiagnosticsCard(
    diagnostics: FindClipsDiagnostics,
    onCopy: (String) -> Unit
) {
    val formattedText = remember(diagnostics) {
        formatFindClipsDiagnosticsForCopy(diagnostics)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("diagnostics_find_clips_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Last Find Clips run",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                if (diagnostics.videoName.isNotBlank()) {
                    Text(
                        text = diagnostics.videoName,
                        fontSize = 11.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            OutlinedButton(
                onClick = { onCopy(formattedText) },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("diagnostics_copy_find_clips_button")
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Copy Find Clips diagnostics", tint = Accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copy", fontSize = 12.sp, color = TextPrimary)
            }
        }

        Text(
            text = "Gemini raw replies (${diagnostics.chunkReplies.size} chunk${if (diagnostics.chunkReplies.size == 1) "" else "s"})",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Accent
        )
        if (diagnostics.chunkReplies.isEmpty()) {
            Text(
                text = "No Gemini replies recorded.",
                fontSize = 12.sp,
                color = TextSecondary
            )
        } else {
            diagnostics.chunkReplies.forEach { chunk ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Raised)
                        .padding(8.dp)
                        .testTag("diagnostics_find_clips_chunk_${chunk.chunkIndex}"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Chunk ${chunk.chunkIndex + 1}/${chunk.totalChunks.coerceAtLeast(1)} (${chunk.startMs}ms..${chunk.endMs}ms)",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = chunk.rawReply,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = TextSecondary
                    )
                }
            }
        }

        Text(
            text = "Changed or dropped moments (${diagnostics.momentAdjustments.size})",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Amber
        )
        if (diagnostics.momentAdjustments.isEmpty()) {
            Text(
                text = "No moments changed or dropped.",
                fontSize = 12.sp,
                color = TextSecondary
            )
        } else {
            Column(
                modifier = Modifier.testTag("diagnostics_find_clips_adjustments"),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                diagnostics.momentAdjustments.forEach { adj ->
                    Text(
                        text = "• ${adj.kind}: ${adj.details}",
                        fontSize = 12.sp,
                        color = TextPrimary
                    )
                }
            }
        }
    }
}

internal fun formatFindClipsDiagnosticsForCopy(diagnostics: FindClipsDiagnostics): String {
    return buildString {
        appendLine("Last Find Clips run${if (diagnostics.videoName.isNotBlank()) ": ${diagnostics.videoName}" else ""}")
        if (diagnostics.jobId.isNotBlank()) {
            appendLine("Job ID: ${diagnostics.jobId}")
        }
        appendLine()
        appendLine("=== Gemini raw replies ===")
        if (diagnostics.chunkReplies.isEmpty()) {
            appendLine("(none)")
        } else {
            diagnostics.chunkReplies.forEach { chunk ->
                appendLine("Chunk ${chunk.chunkIndex + 1}/${chunk.totalChunks.coerceAtLeast(1)} (${chunk.startMs}ms..${chunk.endMs}ms):")
                appendLine(chunk.rawReply)
            }
        }
        appendLine()
        appendLine("=== Changed or dropped moments ===")
        if (diagnostics.momentAdjustments.isEmpty()) {
            appendLine("(none)")
        } else {
            diagnostics.momentAdjustments.forEach { adj ->
                appendLine("- ${adj.kind}: ${adj.details}")
            }
        }
    }.trim()
}

