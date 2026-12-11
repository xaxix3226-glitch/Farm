package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.MainViewModel
import com.example.ui.theme.Accent
import com.example.ui.theme.Amber
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Raised
import com.example.ui.theme.TextPrimary

/**
 * Slim status banner shown on Layout and Output steps while background
 * caption transcription is running or when it has failed.
 */
@Composable
fun CaptionsStatusBanner(
    state: MainViewModel.ClipTranscriptionState,
    onRetry: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    onUseOnDevice: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    when (state) {
        is MainViewModel.ClipTranscriptionState.Running -> {
            val pct = (state.progress * 100f).toInt().coerceIn(0, 100)
            val label = if (state.totalClips > 1) {
                "Captions: transcribing $pct% (clip ${state.clipIndex} of ${state.totalClips})"
            } else {
                "Captions: transcribing $pct%"
            }
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised)
                    .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .testTag("captions_slim_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    color = Accent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        is MainViewModel.ClipTranscriptionState.Error -> {
            val messageText = if (state.isMissingKey) {
                state.message.ifBlank { "Add your Transcription API key in Settings" }
            } else {
                "Captions failed: ${state.message}"
            }
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised)
                    .border(1.dp, ErrorRed.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .testTag("captions_slim_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Error,
                    contentDescription = "Captions failed",
                    tint = ErrorRed,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = messageText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (state.isMissingKey && onOpenSettings != null) {
                    Text(
                        text = "Settings",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onOpenSettings)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("captions_slim_banner_settings")
                    )
                }
                if (state.isMissingKey && onUseOnDevice != null) {
                    Text(
                        text = "On-device",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onUseOnDevice)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("captions_slim_banner_on_device")
                    )
                }
                if (!state.isMissingKey && onRetry != null) {
                    Text(
                        text = "Retry",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("captions_slim_banner_retry")
                    )
                }
            }
        }

        is MainViewModel.ClipTranscriptionState.Cancelled -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised)
                    .border(1.dp, Amber.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .testTag("captions_slim_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "Cancelled",
                    tint = Amber,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Cancelled",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (onRetry != null) {
                    Text(
                        text = "Retry",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("captions_slim_banner_retry")
                    )
                }
            }
        }

        is MainViewModel.ClipTranscriptionState.Success -> {
            if (state.isSpeechEmpty) {
                Row(
                    modifier = modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Raised)
                        .border(1.dp, Amber.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                        .testTag("captions_slim_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "No speech found",
                        tint = Amber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "No speech found",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (onRetry != null) {
                        Text(
                            text = "Retry",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onRetry)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("captions_slim_banner_retry")
                        )
                    }
                }
            }
        }

        MainViewModel.ClipTranscriptionState.Idle -> Unit
    }
}
