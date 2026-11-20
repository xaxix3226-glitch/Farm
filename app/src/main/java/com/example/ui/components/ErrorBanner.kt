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
 * Persistent top banner shown above all screens whenever [AppErrorReporter] reports
 * an error, warning, or silent-fallback notice, with Details (stack trace + Copy) and Dismiss.
 */
@Composable
fun ErrorBannerHost(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activeEntry by AppErrorReporter.activeBanner.collectAsState()
    var detailsEntry by remember { mutableStateOf<AppErrorEntry?>(null) }

    val entry = activeEntry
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
                .clip(RoundedCornerShape(12.dp))
                .background(Surface)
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
                    Text(
                        text = "${entry.source} • ${entry.severity.label}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = tint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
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
                    onClick = { detailsEntry = entry },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("error_banner_details_button")
                ) {
                    Text("Details", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Accent)
                }
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = { AppErrorReporter.dismissBanner() },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("error_banner_dismiss_button")
                ) {
                    Text("Dismiss", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                }
            }
        }
    }

    detailsEntry?.let { detail ->
        val fullText = buildString {
            appendLine("Time: ${detail.timeFormatted}")
            appendLine("Source: ${detail.source}")
            appendLine("Severity: ${detail.severity.label}")
            appendLine("Message: ${detail.message}")
            if (detail.stackTrace.isNotBlank()) {
                appendLine()
                appendLine(detail.stackTrace.trim())
            }
        }.trim()

        AlertDialog(
            onDismissRequest = { detailsEntry = null },
            modifier = Modifier.testTag("error_details_dialog"),
            title = {
                Text(
                    text = "${detail.source} (${detail.severity.label})",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = detail.message,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary
                    )
                    if (detail.stackTrace.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = detail.stackTrace.trim(),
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
                TextButton(
                    onClick = { detailsEntry = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Close", fontSize = 13.sp, color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }
}
