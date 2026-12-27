package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.Accent
import com.example.ui.theme.Amber
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.AppErrorEntry
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity

/**
 * Floating top toast banner shown over screens whenever [AppErrorReporter] reports
 * an error, warning, or notice, with Details (stack trace + Copy) and Dismiss.
 */
@Composable
fun ErrorBannerHost(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val allBanners by AppErrorReporter.activeBanners.collectAsState()
    // Only real export/save failures interrupt the user; everything else stays in Settings diagnostics.
    val activeBanners = allBanners.filter { isUserFacingFailure(it) }
    var showDetails by remember { mutableStateOf(false) }

    val entry = activeBanners.firstOrNull()
    val extraCount = (activeBanners.size - 1).coerceAtLeast(0)

    if (entry != null) {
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
            modifier = modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .shadow(elevation = 10.dp, shape = RoundedCornerShape(12.dp), clip = false)
                .clip(RoundedCornerShape(12.dp))
                .background(Surface.copy(alpha = 0.97f))
                .border(1.dp, tint.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("error_banner")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = entry.severity.label,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${entry.source} • ${entry.severity.label}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = tint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (extraCount > 0) {
                            Text(
                                text = "+$extraCount more",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Raised)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                    .testTag("error_banner_more_badge")
                            )
                        }
                    }
                    Text(
                        text = entry.message,
                        fontSize = 13.sp,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { showDetails = true },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("error_banner_details_button")
                ) {
                    Text(
                        text = if (extraCount > 0) "Details (${activeBanners.size})" else "Details",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Accent
                    )
                }
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = { AppErrorReporter.dismissBanner(entry.id) },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("error_banner_dismiss_button")
                ) {
                    Text("Dismiss", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                }
            }
        }
    }

    if (showDetails && activeBanners.isNotEmpty()) {
        val fullText = activeBanners.joinToString("\n\n") { detail ->
            buildString {
                appendLine("Time: ${detail.timeFormatted}")
                appendLine("Source: ${detail.source}")
                appendLine("Severity: ${detail.severity.label}")
                appendLine("Message: ${detail.message}")
                if (detail.stackTrace.isNotBlank()) {
                    appendLine()
                    appendLine(detail.stackTrace.trim())
                }
            }.trim()
        }

        AlertDialog(
            onDismissRequest = { showDetails = false },
            modifier = Modifier.testTag("error_details_dialog"),
            title = {
                Text(
                    text = if (activeBanners.size == 1) {
                        "${activeBanners.first().source} (${activeBanners.first().severity.label})"
                    } else {
                        "Active Notices & Errors (${activeBanners.size})"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    activeBanners.forEachIndexed { idx, detail ->
                        val itemTint = when (detail.severity) {
                            AppErrorSeverity.ERROR -> ErrorRed
                            AppErrorSeverity.WARNING -> Amber
                            AppErrorSeverity.NOTICE -> Accent
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Raised)
                                .border(1.dp, itemTint.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                                .padding(10.dp)
                                .testTag("error_details_item_$idx")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "[${detail.timeFormatted}] ${detail.source} • ${detail.severity.label}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = itemTint,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { AppErrorReporter.dismissBanner(detail.id) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Text("Dismiss", fontSize = 11.sp, color = TextSecondary)
                                }
                            }
                            Text(
                                text = detail.message,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary
                            )
                            if (detail.stackTrace.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = detail.stackTrace.trim(),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextSecondary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Surface)
                                        .padding(6.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("Clip Farm Error", fullText))
                        Toast.makeText(context, "Error details copied", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("error_details_copy_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (activeBanners.size > 1) {
                        TextButton(
                            onClick = {
                                AppErrorReporter.dismissAllBanners()
                                showDetails = false
                            },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("error_details_dismiss_all_button")
                        ) {
                            Text("Dismiss all", fontSize = 13.sp, color = TextSecondary)
                        }
                    }
                    TextButton(
                        onClick = { showDetails = false },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Close", fontSize = 13.sp, color = TextSecondary)
                    }
                }
            },
            containerColor = Surface
        )
    }
}

private val userFacingSources = listOf("export", "render", "queue", "save", "mediastore")

internal fun isUserFacingFailure(entry: AppErrorEntry): Boolean =
    entry.severity == AppErrorSeverity.ERROR &&
        userFacingSources.any { entry.source.contains(it, ignoreCase = true) }
