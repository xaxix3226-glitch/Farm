package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.ExportDetails
import com.example.export.EncodingConfigHelper
import com.example.ui.theme.Accent
import com.example.ui.theme.Amber
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Ground
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

private val CAPTION_SWATCH_COLORS = listOf(
    0xFFFFFFFFL,
    0xFFF2F3F5L,
    0xFFFFD400L,
    0xFF5BE49BL,
    0xFF00E5FFL,
    0xFFFF4D6DL,
    0xFFE21B1BL,
    0xFFFF8A00L,
    0xFFA855F7L,
    0xFF08130EL,
    0xFF000000L
)

@Composable
fun ColorSwatchesRow(
    selectedArgb: Long?,
    onSelectArgb: (Long?) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val isDefault = selectedArgb == null
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .height(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (isDefault) Raised else Ground)
                .border(1.dp, if (isDefault) Accent else DividerColor, RoundedCornerShape(10.dp))
                .clickable { onSelectArgb(null) }
                .padding(horizontal = 10.dp)
                .testTag("${testTagPrefix}_default"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Auto",
                fontSize = 12.sp,
                fontWeight = if (isDefault) FontWeight.Bold else FontWeight.Medium,
                color = if (isDefault) Accent else TextSecondary
            )
        }

        CAPTION_SWATCH_COLORS.forEach { argb ->
            val isSelected = selectedArgb == argb
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable { onSelectArgb(argb) }
                    .testTag("${testTagPrefix}_${argb.toString(16)}"),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) Accent else DividerColor,
                            shape = CircleShape
                        )
                )
            }
        }
    }
}

@Composable
fun ExportDetailsSection(
    details: ExportDetails,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showSamples by remember(details) { mutableStateOf(true) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Ground)
            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Export Details",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            OutlinedButton(
                onClick = {
                    val text = buildExportDetailsClipboardText(details)
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Clip Farm Export Details", text))
                    Toast.makeText(context, "Export details copied", Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .height(36.dp)
                    .testTag("copy_export_details_button")
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Accent, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text("Copy details", fontSize = 11.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
            }
        }

        val fallback = details.fallbackNotice
        if (!fallback.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised)
                    .border(1.dp, Amber.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("export_details_fallback_notice"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "Fallback notice",
                    tint = Amber,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = fallback,
                    fontSize = 12.sp,
                    color = Amber,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        ExportSpecRow("Source", "${details.sourceWidth}x${details.sourceHeight} • Picture ${details.pictureWidth}x${details.pictureHeight}")
        ExportSpecRow("Output", "${details.outputWidth}x${details.outputHeight} @ ${String.format(Locale.US, "%.1f", details.frameRate)} fps")
        ExportSpecRow("Layout", "${details.layoutMode} (${details.renderPath})")
        ExportSpecRow(
            "Scaler & Sharpening",
            "${details.scalerUsed} • ${details.sharpeningModeLabel.ifBlank { String.format(Locale.US, "%.2f", details.sharpeningStrength) }} • ${String.format(Locale.US, "%.2f", details.effectiveUpscaleFactor)}x"
        )
        ExportSpecRow(
            "Encoder",
            "${details.encoderName} (${details.mimeType}, ${EncodingConfigHelper.formatBitrateMbps(details.targetBitrateBps)})"
        )

        if (details.diagnosticSamples.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showSamples = !showSamples }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Frame Samples (${details.diagnosticSamples.size})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Accent
                )
                Text(
                    text = if (showSamples) "Hide" else "Show",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }

            if (showSamples) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    details.diagnosticSamples.takeLast(5).forEach { sample ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Surface)
                                .padding(8.dp)
                                .testTag("export_diagnostic_sample_${sample.frameIndex}"),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "#${sample.frameIndex} • ${sample.layoutMode} • ${sample.scalerQuality}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Text(
                                text = "in=${sample.inputW}x${sample.inputH} out=${sample.outputW}x${sample.outputH} fg=${sample.uFgDstRect}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportSpecRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = TextSecondary,
            modifier = Modifier.padding(end = 8.dp)
        )
        Text(
            text = value,
            fontSize = 11.sp,
            color = TextPrimary,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun buildExportDetailsClipboardText(details: ExportDetails): String {
    return buildString {
        appendLine("Source: ${details.sourceWidth}x${details.sourceHeight} (picture ${details.pictureWidth}x${details.pictureHeight})")
        appendLine("Output: ${details.outputWidth}x${details.outputHeight} @ ${details.frameRate} fps")
        appendLine("Layout: ${details.layoutMode} (${details.renderPath})")
        appendLine("Scaler: ${details.scalerUsed}, upscale=${details.effectiveUpscaleFactor}x")
        appendLine("Sharpening: ${details.sharpeningModeLabel} (${details.sharpeningStrength})")
        appendLine("Encoder: ${details.encoderName} (${details.mimeType}, ${details.targetBitrateBps} bps)")
        if (!details.fallbackNotice.isNullOrBlank()) {
            appendLine("Notice: ${details.fallbackNotice}")
        }
        if (details.diagnosticSamples.isNotEmpty()) {
            appendLine("Samples:")
            details.diagnosticSamples.takeLast(5).forEach { s ->
                appendLine("  frame=${s.frameIndex} mode=${s.layoutMode} src=${s.uSrcRect} fg=${s.uFgDstRect} bg=${s.uBgSrcRect} sharpen=${s.sharpenStrength}")
            }
        }
    }
}
