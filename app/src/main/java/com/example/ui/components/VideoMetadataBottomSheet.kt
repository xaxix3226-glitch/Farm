package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DeviceVideo
import com.example.ui.theme.Accent
import com.example.ui.theme.Amber
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.TimeUtil
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoMetadataBottomSheet(
    video: DeviceVideo,
    effectiveDurationMs: Long,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val durationMs = effectiveDurationMs.coerceAtLeast(video.durationMs).coerceAtLeast(0L)
    val estimatedBitrateBps = if (video.bitrateBps <= 0L && video.sizeBytes > 0L && durationMs > 0L) {
        (video.sizeBytes * 8_000L) / durationMs
    } else {
        0L
    }
    val effectiveBitrateBps = if (video.bitrateBps > 0L) video.bitrateBps else estimatedBitrateBps
    val isEstimatedBitrate = video.bitrateBps <= 0L && estimatedBitrateBps > 0L

    val minSide = minOf(video.width, video.height)
    val resolutionTier = resolutionTierLabel(minSide)
    val aspectLabel = aspectRatioSummary(video.width, video.height)
    val qualityVerdict = assessSourceQuality(
        minSide = minSide,
        frameRate = video.frameRate,
        bitrateBps = effectiveBitrateBps
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Surface,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("video_metadata_bottom_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Subtle top handle pill
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(DividerColor)
            )

            // Header with file icon, title, and close action
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Raised)
                        .border(1.dp, Accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.VideoFile,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "SOURCE FILE METADATA",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Accent
                    )
                    Text(
                        text = video.title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("metadata_sheet_header_close")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close metadata sheet",
                        tint = TextSecondary
                    )
                }
            }

            // Source Quality Assessment Card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Raised)
                    .border(1.dp, qualityVerdict.tint.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .padding(12.dp)
                    .testTag("metadata_quality_assessment"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (qualityVerdict.isHighOrHd) Icons.Default.HighQuality else Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = qualityVerdict.tint,
                    modifier = Modifier.size(24.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = qualityVerdict.headline,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = qualityVerdict.tint
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Ground)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = resolutionTier,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                    }
                    Text(
                        text = qualityVerdict.summary,
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }

            // 2x2 Primary Metrics Grid: Resolution, Frame Rate, Duration, Bitrate
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetadataMetricTile(
                    icon = Icons.Default.AspectRatio,
                    label = "Resolution",
                    value = "${video.width} × ${video.height}",
                    supporting = "$resolutionTier • $aspectLabel",
                    accentColor = if (minSide >= 1080) Accent else if (minSide >= 720) TextPrimary else Amber,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("metadata_metric_resolution")
                )
                MetadataMetricTile(
                    icon = Icons.Default.Speed,
                    label = "Frame rate",
                    value = formatFpsValue(video.frameRate),
                    supporting = frameRateSubLabel(video.frameRate),
                    accentColor = if (video.frameRate >= 50f) Accent else TextPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("metadata_metric_frame_rate")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetadataMetricTile(
                    icon = Icons.Default.Schedule,
                    label = "Duration",
                    value = TimeUtil.formatMs(durationMs),
                    supporting = if (durationMs >= 60_000L) "Long-form footage" else "${durationMs / 1000}s clip",
                    accentColor = TextPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("metadata_metric_duration")
                )
                MetadataMetricTile(
                    icon = Icons.Default.Tune,
                    label = "Bitrate",
                    value = formatBitrateValue(effectiveBitrateBps, isEstimatedBitrate),
                    supporting = bitrateSubLabel(effectiveBitrateBps, isEstimatedBitrate),
                    accentColor = bitrateTint(effectiveBitrateBps),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("metadata_metric_bitrate")
                )
            }

            // Additional File & Stream Info
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Ground)
                    .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "File & Stream Details",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                HorizontalDivider(color = DividerColor)
                MetadataDetailRow(
                    label = "Orientation",
                    value = orientationLabel(video.width, video.height, video.rotationDeg)
                )
                MetadataDetailRow(
                    label = "File size",
                    value = if (video.sizeBytes > 0L) formatMetadataFileSize(video.sizeBytes) else "Unknown"
                )
                if (video.videoCodec.isNotBlank()) {
                    MetadataDetailRow(
                        label = "Video codec",
                        value = formatCodecLabel(video.videoCodec)
                    )
                }
            }

            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("metadata_sheet_close_button")
            ) {
                Text(
                    text = "Done",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun MetadataMetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    supporting: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Raised)
            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Accent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = TextSecondary
            )
        }
        Text(
            text = value,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = supporting,
            fontSize = 11.sp,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MetadataDetailRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = TextSecondary
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
    }
}

private data class SourceQualityVerdict(
    val headline: String,
    val summary: String,
    val tint: Color,
    val isHighOrHd: Boolean
)

private fun assessSourceQuality(
    minSide: Int,
    frameRate: Float,
    bitrateBps: Long
): SourceQualityVerdict {
    return when {
        minSide >= 2160 -> SourceQualityVerdict(
            headline = "Ultra High Quality Source",
            summary = "4K footage preserves crisp detail even when reframing or zooming.",
            tint = Accent,
            isHighOrHd = true
        )
        minSide >= 1080 -> {
            val lowBitrate = bitrateBps in 1L until 3_000_000L
            SourceQualityVerdict(
                headline = if (lowBitrate) "1080p Source (Low Bitrate)" else "High Quality Source",
                summary = if (lowBitrate) {
                    "Full HD resolution, though low bitrate compression may soften fine detail."
                } else if (frameRate >= 50f) {
                    "Sharp Full HD high-framerate footage ideal for smooth clips & auto-zoom."
                } else {
                    "Full HD footage gives strong clarity across vertical and landscape exports."
                },
                tint = if (lowBitrate) Amber else Accent,
                isHighOrHd = !lowBitrate
            )
        }
        minSide >= 720 -> SourceQualityVerdict(
            headline = "Standard HD Source",
            summary = "Good for 720p exports; avoid heavy crop/zoom to prevent softness.",
            tint = TextPrimary,
            isHighOrHd = true
        )
        else -> SourceQualityVerdict(
            headline = "Low Resolution Source",
            summary = "Sub-HD footage may look soft when exported to 1080p. Use 1080p or 4K if available.",
            tint = Amber,
            isHighOrHd = false
        )
    }
}

private fun resolutionTierLabel(minSide: Int): String = when {
    minSide >= 2160 -> "4K UHD"
    minSide >= 1440 -> "1440p QHD"
    minSide >= 1080 -> "1080p FHD"
    minSide >= 720 -> "720p HD"
    else -> "SD (<720p)"
}

private fun aspectRatioSummary(width: Int, height: Int): String {
    if (width <= 0 || height <= 0) return "Unknown"
    val r = width.toFloat() / height.toFloat()
    return when {
        abs(r - 16f / 9f) < 0.08f -> "16:9"
        abs(r - 9f / 16f) < 0.05f -> "9:16"
        abs(r - 4f / 3f) < 0.08f -> "4:3"
        abs(r - 1f) < 0.06f -> "1:1"
        r > 1f -> "Landscape"
        else -> "Portrait"
    }
}

private fun formatFpsValue(fps: Float): String {
    if (fps <= 0f) return "Unknown"
    val rounded = round(fps)
    return if (abs(fps - rounded) < 0.05f) {
        "${rounded.toInt()} fps"
    } else {
        String.format(Locale.US, "%.2f fps", fps)
    }
}

private fun frameRateSubLabel(fps: Float): String = when {
    fps >= 58f -> "High-motion 60fps+"
    fps >= 45f -> "High frame rate"
    fps >= 28f -> "Standard video rate"
    fps >= 22f -> "Cinema frame rate"
    fps > 0f -> "Low frame rate"
    else -> "Not reported"
}

private fun formatBitrateValue(bitrateBps: Long, isEstimated: Boolean): String {
    if (bitrateBps <= 0L) return "Unknown"
    val prefix = if (isEstimated) "~" else ""
    return if (bitrateBps >= 1_000_000L) {
        String.format(Locale.US, "%s%.1f Mbps", prefix, bitrateBps / 1_000_000f)
    } else {
        "${prefix}${bitrateBps / 1_000L} kbps"
    }
}

private fun bitrateSubLabel(bitrateBps: Long, isEstimated: Boolean): String {
    if (bitrateBps <= 0L) return "Not reported"
    val tier = when {
        bitrateBps >= 15_000_000L -> "High detail"
        bitrateBps >= 5_000_000L -> "Good quality"
        bitrateBps >= 2_000_000L -> "Moderate"
        else -> "Heavily compressed"
    }
    return if (isEstimated) "$tier (est.)" else tier
}

private fun bitrateTint(bitrateBps: Long): Color = when {
    bitrateBps >= 10_000_000L -> Accent
    bitrateBps in 1L until 2_000_000L -> Amber
    else -> TextPrimary
}

private fun orientationLabel(width: Int, height: Int, rotationDeg: Int): String {
    val orientation = when {
        width > height -> "Landscape"
        height > width -> "Portrait"
        else -> "Square"
    }
    return if (rotationDeg != 0) "$orientation (${rotationDeg}° metadata)" else orientation
}

private fun formatCodecLabel(mime: String): String = when (mime.lowercase(Locale.US)) {
    "video/avc" -> "H.264 (AVC)"
    "video/hevc" -> "H.265 (HEVC)"
    "video/x-vnd.on2.vp9" -> "VP9"
    "video/x-vnd.on2.vp8" -> "VP8"
    "video/av01" -> "AV1"
    "video/mp4v-es" -> "MPEG-4"
    else -> mime
}

private fun formatMetadataFileSize(bytes: Long): String {
    val mb = bytes / (1024f * 1024f)
    return if (mb >= 1024f) {
        String.format(Locale.US, "%.2f GB", mb / 1024f)
    } else {
        String.format(Locale.US, "%.1f MB", mb)
    }
}
