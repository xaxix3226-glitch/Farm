package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.transcription.MockTranscriptionProvider
import com.example.ui.MainViewModel
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.DesignSystemSlider
import com.example.ui.components.TranscriptionSettingsSheet
import com.example.ui.components.VideoPlayerView
import com.example.ui.theme.Accent
import com.example.ui.theme.Ground
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

/**
 * Simplified Captions Step (Wizard Step 3):
 * - Live preview over 40% height
 * - Captions On / Off switch
 * - Transcription Quality: Fast / Accurate / Best
 * - Custom words input
 * - Default caption sync slider (-300 to +300 ms)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptionsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val job by viewModel.currentJob.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()
    val downloadedModelIds by viewModel.whisperModelManager.downloadedModelIds.collectAsState()

    val currentJob = job ?: return
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId } ?: currentJob.clips.firstOrNull() ?: return
    val settings = currentJob.settings.captionSettings

    var showTranscriptionSheet by remember { mutableStateOf(false) }
    val transcriptionSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(settings.quality) {
        if (viewModel.whisperModelManager.selectedModelId.value != settings.quality) {
            viewModel.whisperModelManager.selectModel(settings.quality)
        }
    }

    val hasRealWords = activeClip.words.isNotEmpty()
    var sampleClockMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(isPlaying, hasRealWords) {
        if (!hasRealWords) {
            val sampleDuration = MockTranscriptionProvider.SAMPLE_PREVIEW_DURATION_MS
            while (true) {
                delay(33)
                sampleClockMs = (sampleClockMs + 33L) % sampleDuration
            }
        }
    }

    val previewTimeMs = if (hasRealWords) {
        (currentPositionMs - activeClip.startMs).coerceAtLeast(0L)
    } else {
        sampleClockMs
    }

    val wordsToRender = if (hasRealWords) {
        activeClip.words
    } else {
        MockTranscriptionProvider.SAMPLE_PREVIEW_WORDS
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // PREVIEW AREA (At least 40% of height)
        AspectRatioPreviewContainer(
            aspect = currentJob.settings.aspect,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            frameModifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF000000))
                .border(1.dp, Raised, RoundedCornerShape(16.dp))
        ) {
            VideoPlayerView(
                exoPlayer = viewModel.clipPlayer.exoPlayer,
                isPlaying = isPlaying,
                onTogglePlayPause = { viewModel.clipPlayer.togglePlayPause() },
                modifier = Modifier.fillMaxSize()
            )

            // Render dynamic preview captions
            if (settings.enabled) {
                val template = remember(settings.templateId) {
                    BuiltInTemplates.getById(settings.templateId)
                }
                Canvas(modifier = Modifier.fillMaxSize()) {
                    CaptionRenderer.drawCaptions(
                        context = context,
                        canvas = drawContext.canvas.nativeCanvas,
                        words = wordsToRender,
                        template = template,
                        settings = settings,
                        timeMs = previewTimeMs,
                        frameW = size.width.toInt(),
                        frameH = size.height.toInt(),
                        overrides = currentJob.settings.captionStyleOverrides
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // ONE ROUNDED SURFACE PANEL BELOW PREVIEW
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Surface)
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // ROW 1: Captions On / Off Switch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Generate Captions",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = if (settings.enabled) "On-device transcription enabled" else "Captions disabled for export",
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                    }

                    Switch(
                        checked = settings.enabled,
                        onCheckedChange = { viewModel.toggleCaptions(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Ground,
                            checkedTrackColor = Accent,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = Raised
                        ),
                        modifier = Modifier.testTag("captions_enabled_switch")
                    )
                }

                if (settings.enabled) {
                    // ROW 2: Transcription Quality (Fast / Accurate / Best) + Model Management Modal Trigger
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val isSelectedModelDownloaded = downloadedModelIds.contains(settings.quality)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Transcription Quality",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextSecondary
                            )

                            Row(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Raised)
                                    .clickable { showTranscriptionSheet = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("manage_whisper_models_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = if (isSelectedModelDownloaded) Icons.Default.CheckCircle else Icons.Default.CloudDownload,
                                    contentDescription = if (isSelectedModelDownloaded) "Model ready offline" else "Download Whisper model",
                                    tint = Accent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (isSelectedModelDownloaded) "Ready • Models" else "Download model",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isSelectedModelDownloaded) TextPrimary else Accent
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Raised)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val qualityOptions = listOf("fast" to "Fast", "accurate" to "Accurate", "best" to "Best")
                            qualityOptions.forEach { (key, label) ->
                                val isSelected = settings.quality == key
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSelected) Surface else Color.Transparent)
                                        .clickable {
                                            viewModel.selectWhisperModel(key)
                                            if (!downloadedModelIds.contains(key)) {
                                                showTranscriptionSheet = true
                                            }
                                        }
                                        .testTag("quality_option_$key"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 13.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) Accent else TextSecondary
                                    )
                                }
                            }
                        }
                    }

                    // ROW 3: Custom Words Input
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Custom Words (Names, Brands, Slang)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary
                        )

                        OutlinedTextField(
                            value = currentJob.settings.customWords,
                            onValueChange = { viewModel.setCustomWords(it) },
                            placeholder = { Text("e.g. OpenAI, Kubernetes, TikTok", color = TextSecondary, fontSize = 13.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                focusedBorderColor = Accent,
                                unfocusedBorderColor = Raised,
                                focusedContainerColor = Raised,
                                unfocusedContainerColor = Raised
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("custom_words_input")
                        )
                    }

                    // ROW 4: Caption Sync Slider (-300 to +300 ms)
                    DesignSystemSlider(
                        label = "Sync",
                        value = settings.syncMs.toFloat(),
                        onValueChange = { s ->
                            val rounded = ((s.toInt() / 10) * 10).toLong()
                            viewModel.setCaptionSyncMs(rounded)
                        },
                        valueRange = -300f..300f,
                        valueText = "${if (settings.syncMs > 0) "+" else ""}${settings.syncMs} ms"
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
    }

    if (showTranscriptionSheet) {
        TranscriptionSettingsSheet(
            modelManager = viewModel.whisperModelManager,
            customWords = currentJob.settings.customWords,
            onCustomWordsChange = { viewModel.setCustomWords(it) },
            onDownloadModel = { viewModel.downloadWhisperModel(it) },
            onDeleteModel = { viewModel.deleteWhisperModel(it) },
            onSelectModel = { viewModel.selectWhisperModel(it) },
            onDismiss = { showTranscriptionSheet = false },
            sheetState = transcriptionSheetState
        )
    }
}
