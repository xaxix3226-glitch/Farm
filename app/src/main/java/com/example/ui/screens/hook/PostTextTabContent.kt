package com.example.ui.screens.hook

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.caption.GeminiClipAnalyzer
import com.example.domain.model.Clip
import com.example.domain.model.GeminiAnalysisStatus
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
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostTextTabContent(
    activeClip: Clip,
    onGenerate: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val analysis = activeClip.geminiAnalysis
    val status = analysis.postTextStatus
    val title = analysis.postTitle.orEmpty()
    val description = analysis.postDescription.orEmpty()
    val hashtags = analysis.postHashtags
    val hasContent = title.isNotBlank() || description.isNotBlank() || hashtags.isNotEmpty()
    val hasTranscript = remember(activeClip.words) {
        activeClip.words.any { !it.outsideClip && it.text.isNotBlank() }
    }

    var copiedKey by remember(activeClip.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(copiedKey) {
        if (copiedKey != null) {
            delay(1_800L)
            copiedKey = null
        }
    }

    fun copyText(key: String, value: String, toastLabel: String) {
        if (value.isBlank()) return
        clipboard.setText(AnnotatedString(value))
        copiedKey = key
        Toast.makeText(context, "$toastLabel copied", Toast.LENGTH_SHORT).show()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .testTag("post_text_tab_content"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top action / status card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = "Post text",
                                tint = Accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Post text",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                        Text(
                            text = "Title, description, and hashtags for YouTube Shorts, TikTok, and Reels.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                }

                if (!hasTranscript) {
                    Text(
                        text = "Transcribe this clip on the Captions step first so post text can match what is said.",
                        fontSize = 12.sp,
                        color = Amber,
                        modifier = Modifier.testTag("post_text_no_transcript_hint")
                    )
                }

                if (!hasContent && status != GeminiAnalysisStatus.ANALYZING) {
                    Button(
                        onClick = onGenerate,
                        enabled = hasTranscript,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = OnAccent
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("post_text_generate_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = "Generate post text",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Generate",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (status == GeminiAnalysisStatus.ANALYZING) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Raised)
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .testTag("post_text_analyzing_indicator"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            color = Accent,
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = "Generating title, description, and hashtags...",
                            fontSize = 13.sp,
                            color = TextPrimary
                        )
                    }
                }

                if (status == GeminiAnalysisStatus.MISSING_KEY) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Amber.copy(alpha = 0.14f))
                            .border(1.dp, Amber.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                            .testTag("post_text_missing_key_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Key,
                            contentDescription = "Gemini API key missing",
                            tint = Amber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = analysis.postTextErrorMessage ?: "Add your Gemini API key in Settings",
                            fontSize = 12.sp,
                            color = TextPrimary,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("post_text_missing_key_text")
                        )
                        Button(
                            onClick = onOpenSettings,
                            colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = OnAccent),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("post_text_open_settings_button")
                        ) {
                            Text("Settings", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                } else if (status == GeminiAnalysisStatus.ERROR) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ErrorRed.copy(alpha = 0.14f))
                            .border(1.dp, ErrorRed.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
                            .testTag("post_text_error_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Post text generation failed",
                            tint = ErrorRed,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = analysis.postTextErrorMessage ?: "Post text generation failed.",
                            fontSize = 12.sp,
                            color = TextPrimary,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("post_text_error_text")
                        )
                        OutlinedButton(
                            onClick = onGenerate,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("post_text_retry_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Retry post text generation",
                                tint = Accent,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Retry", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Accent)
                        }
                    }
                }
            }

            if (hasContent) {
                val isAnalyzing = status == GeminiAnalysisStatus.ANALYZING
                val hashtagsText = hashtags.joinToString(" ")
                val allText = buildString {
                    if (title.isNotBlank()) append(title)
                    if (description.isNotBlank()) {
                        if (isNotEmpty()) append("\n\n")
                        append(description)
                    }
                    if (hashtagsText.isNotBlank()) {
                        if (isNotEmpty()) append("\n\n")
                        append(hashtagsText)
                    }
                }

                // Regenerate + Copy all action row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onGenerate,
                        enabled = !isAnalyzing && hasTranscript,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("post_text_regenerate_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Regenerate post text",
                            tint = Accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Regenerate",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }

                    Button(
                        onClick = { copyText("all", allText, "Post text") },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = OnAccent
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("post_text_copy_all_button")
                    ) {
                        Icon(
                            imageVector = if (copiedKey == "all") Icons.Default.Check else Icons.Default.ContentCopy,
                            contentDescription = "Copy all post text",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (copiedKey == "all") "Copied all" else "Copy all",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Card 1: Title
                PostSectionCard(
                    label = "Title",
                    badgeText = "${title.length} / ${GeminiClipAnalyzer.MAX_POST_TITLE_CHARS}",
                    copied = copiedKey == "title",
                    copyTestTag = "post_text_copy_title_button",
                    cardTestTag = "post_text_title_card",
                    onCopy = { copyText("title", title, "Title") }
                ) {
                    Text(
                        text = title.ifBlank { "No title returned" },
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (title.isNotBlank()) TextPrimary else TextSecondary,
                        modifier = Modifier.testTag("post_text_title_value")
                    )
                }

                // Card 2: Description
                PostSectionCard(
                    label = "Description",
                    badgeText = null,
                    copied = copiedKey == "description",
                    copyTestTag = "post_text_copy_description_button",
                    cardTestTag = "post_text_description_card",
                    onCopy = { copyText("description", description, "Description") }
                ) {
                    Text(
                        text = description.ifBlank { "No description returned" },
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = if (description.isNotBlank()) TextPrimary else TextSecondary,
                        modifier = Modifier.testTag("post_text_description_value")
                    )
                }

                // Card 3: Hashtags
                PostSectionCard(
                    label = "Hashtags",
                    badgeText = if (hashtags.isNotEmpty()) "${hashtags.size} tags" else null,
                    copied = copiedKey == "hashtags",
                    copyTestTag = "post_text_copy_hashtags_button",
                    cardTestTag = "post_text_hashtags_card",
                    onCopy = { copyText("hashtags", hashtagsText, "Hashtags") }
                ) {
                    if (hashtags.isEmpty()) {
                        Text(
                            text = "No hashtags returned",
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                    } else {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("post_text_hashtags_flow"),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            hashtags.forEachIndexed { idx, tag ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Raised,
                                    border = BorderStroke(1.dp, DividerColor),
                                    modifier = Modifier.testTag("post_text_hashtag_chip_$idx")
                                ) {
                                    Text(
                                        text = tag,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Accent,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun PostSectionCard(
    label: String,
    badgeText: String?,
    copied: Boolean,
    copyTestTag: String,
    cardTestTag: String,
    onCopy: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
            .padding(14.dp)
            .testTag(cardTestTag),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary
                )
                if (!badgeText.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Raised
                    ) {
                        Text(
                            text = badgeText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onCopy,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, if (copied) Accent else DividerColor),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag(copyTestTag)
            ) {
                Icon(
                    imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                    contentDescription = "Copy $label",
                    tint = if (copied) Accent else TextPrimary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (copied) "Copied" else "Copy",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (copied) Accent else TextPrimary
                )
            }
        }

        content()
    }
}
