package com.example.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.AudioSettings
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.domain.model.HookTitleStyle
import com.example.domain.transcription.SnapEdgeSuggestion
import com.example.ui.components.DesignSystemSlider
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

/**
 * Dismissible, undoable banner shown in Studio when clip start or end cuts mid-sentence
 * inside the ±3s transcribed window.
 */
@Composable
fun SnapToSentenceBanner(
    suggestion: SnapEdgeSuggestion,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Surface)
            .border(1.dp, Accent.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("snap_to_sentence_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = Icons.Default.ContentCut,
                contentDescription = null,
                tint = Accent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = suggestion.message,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
                maxLines = 2
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.testTag("snap_dismiss_button")
            ) {
                Text("Dismiss", fontSize = 12.sp, color = TextSecondary)
            }
            Button(
                onClick = onApply,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(32.dp).testTag("snap_apply_button")
            ) {
                Text("Apply", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * Studio "Title" tab: Top safe-zone Hook Title (10%..25%), rule-based suggestion, 3 styles,
 * Whole clip vs First N seconds, and safe-zone vertical placement slider.
 */
@Composable
fun StudioTitleTab(
    hookTitle: HookTitle,
    hasTranscriptWords: Boolean,
    onUpdate: ((HookTitle) -> HookTitle) -> Unit,
    onSuggestFromTranscript: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Hook Title", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text("Top safe zone (never overlaps captions)", fontSize = 12.sp, color = TextSecondary)
            }
            Switch(
                checked = hookTitle.enabled,
                onCheckedChange = { enabled -> onUpdate { it.copy(enabled = enabled) } },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Ground,
                    checkedTrackColor = Accent,
                    uncheckedThumbColor = TextSecondary,
                    uncheckedTrackColor = Raised
                ),
                modifier = Modifier.testTag("hook_title_switch")
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = hookTitle.text,
                onValueChange = { txt -> onUpdate { it.copy(text = txt, enabled = true) } },
                placeholder = { Text("Enter short hook title...", fontSize = 12.sp, color = TextSecondary) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = DividerColor
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("hook_title_input")
            )
            OutlinedButton(
                onClick = onSuggestFromTranscript,
                enabled = hasTranscriptWords,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.height(50.dp).testTag("hook_title_suggest_button")
            ) {
                Icon(Icons.Default.AutoFixHigh, contentDescription = "Suggest title", tint = Accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Suggest", fontSize = 12.sp, color = Accent)
            }
        }

        Text("Style", fontSize = 13.sp, color = TextSecondary)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HookTitleStyle.entries.forEach { st ->
                val isSel = hookTitle.style == st
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSel) Raised else Ground)
                        .then(if (isSel) Modifier.border(1.5.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                        .clickable { onUpdate { it.copy(style = st, enabled = true) } }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = st.label,
                        fontSize = 12.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSel) Accent else TextPrimary,
                        maxLines = 1
                    )
                }
            }
        }

        // Duration Mode: Whole clip vs First 3/5/8s
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Show for", fontSize = 13.sp, color = TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val isWhole = hookTitle.durationMode is HookTitleDuration.WholeClip
                val firstSec = (hookTitle.durationMode as? HookTitleDuration.FirstSeconds)?.seconds ?: 5
                listOf(
                    "Whole clip" to (isWhole to HookTitleDuration.WholeClip),
                    "First 3s" to ((!isWhole && firstSec == 3) to HookTitleDuration.FirstSeconds(3)),
                    "First 5s" to ((!isWhole && firstSec == 5) to HookTitleDuration.FirstSeconds(5)),
                    "First 8s" to ((!isWhole && firstSec == 8) to HookTitleDuration.FirstSeconds(8))
                ).forEach { (label, pair) ->
                    val (selected, modeObj) = pair
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) Accent else Raised)
                            .clickable { onUpdate { it.copy(durationMode = modeObj, enabled = true) } }
                            .padding(horizontal = 9.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) OnAccent else TextPrimary
                        )
                    }
                }
            }
        }

        DesignSystemSlider(
            label = "Top Y",
            value = hookTitle.positionY,
            onValueChange = { y -> onUpdate { it.copy(positionY = y.coerceIn(0.10f, 0.25f)) } },
            valueRange = 0.10f..0.25f,
            valueText = "${(hookTitle.positionY * 100).roundToInt()}%"
        )
    }
}

/**
 * Studio "Audio" tab: Loudness normalization (-14 LUFS + -1 dBFS limiter), Volume (0..200%),
 * Mute, Fade in/out (0..1s), and 0.3s Video Fade-in/out from black.
 */
@Composable
fun StudioAudioTab(
    audioSettings: AudioSettings,
    onUpdate: ((AudioSettings) -> AudioSettings) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Normalize loudness + Mute row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Raised)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Normalize loudness", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text("Auto-level toward -14 LUFS with -1 dBFS limiter", fontSize = 11.sp, color = TextSecondary)
            }
            Switch(
                checked = audioSettings.normalizeLoudness,
                onCheckedChange = { on -> onUpdate { it.copy(normalizeLoudness = on) } },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Ground,
                    checkedTrackColor = Accent,
                    uncheckedThumbColor = TextSecondary,
                    uncheckedTrackColor = Ground
                ),
                modifier = Modifier.testTag("audio_normalize_switch")
            )
        }

        // Mute toggle + Volume slider
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .height(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (audioSettings.muted) Accent else Raised)
                    .clickable { onUpdate { it.copy(muted = !it.muted) } }
                    .padding(horizontal = 10.dp)
                    .testTag("audio_mute_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        imageVector = if (audioSettings.muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                        contentDescription = if (audioSettings.muted) "Unmute" else "Mute",
                        tint = if (audioSettings.muted) OnAccent else TextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (audioSettings.muted) "Muted" else "Mute",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (audioSettings.muted) OnAccent else TextPrimary
                    )
                }
            }
            Box(modifier = Modifier.weight(1f)) {
                DesignSystemSlider(
                    label = "Volume",
                    value = audioSettings.volumePct,
                    onValueChange = { v -> onUpdate { it.copy(volumePct = (v / 5f).roundToInt() * 5f, muted = false) } },
                    valueRange = 0f..200f,
                    valueText = "${audioSettings.volumePct.roundToInt()}%"
                )
            }
        }

        DesignSystemSlider(
            label = "Fade in",
            value = audioSettings.fadeInSec,
            onValueChange = { s -> onUpdate { it.copy(fadeInSec = (s * 10f).roundToInt() / 10f) } },
            valueRange = 0f..1f,
            valueText = String.format("%.1fs", audioSettings.fadeInSec)
        )

        DesignSystemSlider(
            label = "Fade out",
            value = audioSettings.fadeOutSec,
            onValueChange = { s -> onUpdate { it.copy(fadeOutSec = (s * 10f).roundToInt() / 10f) } },
            valueRange = 0f..1f,
            valueText = String.format("%.1fs", audioSettings.fadeOutSec)
        )

        // Video black fades (0.3s video + audio)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FadeToggleChip(
                label = "Black Fade In (0.3s)",
                checked = audioSettings.videoFadeInBlack,
                onToggle = { onUpdate { it.copy(videoFadeInBlack = !it.videoFadeInBlack) } },
                modifier = Modifier.weight(1f)
            )
            FadeToggleChip(
                label = "Black Fade Out (0.3s)",
                checked = audioSettings.videoFadeOutBlack,
                onToggle = { onUpdate { it.copy(videoFadeOutBlack = !it.videoFadeOutBlack) } },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun FadeToggleChip(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (checked) Raised else Ground)
            .then(if (checked) Modifier.border(1.5.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
            color = if (checked) Accent else TextPrimary
        )
    }
}
