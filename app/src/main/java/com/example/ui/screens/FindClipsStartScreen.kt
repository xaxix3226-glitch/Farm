package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.model.DeviceVideo
import com.example.domain.findclips.ClipCountOption
import com.example.domain.findclips.ClipLengthOption
import com.example.domain.findclips.FindClipsJobRecord
import com.example.domain.findclips.FindClipsTranscriptionOption
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.domain.transcription.QueuedModelStatus
import com.example.ui.MainViewModel
import com.example.ui.components.LowStorageWarningDialog
import com.example.ui.components.NetworkPreferenceAskDialog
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
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.TimeUtil
import java.util.Locale

@Composable
fun FindClipsStartScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val selectedVideo by viewModel.findClipsSelectedVideo.collectAsState()
    val isLoadingVideo by viewModel.findClipsIsLoadingVideo.collectAsState()
    val pickError by viewModel.findClipsPickError.collectAsState()
    val clipCount by viewModel.findClipsCount.collectAsState()
    val transcriptionOption by viewModel.findClipsTranscription.collectAsState()
    val clipLengths by viewModel.findClipsLengths.collectAsState()
    val lookForQuery by viewModel.findClipsLookForQuery.collectAsState()
    val videoDescription by viewModel.findClipsVideoDescription.collectAsState()

    val defaultOfflineModelId by viewModel.defaultOfflineModelId.collectAsState()
    val downloadedModelIds by viewModel.whisperModelManager.downloadedModelIds.collectAsState()
    val queueStatuses by viewModel.whisperDownloadQueue.modelStatuses.collectAsState()

    val isOnDeviceModelDownloaded = defaultOfflineModelId in downloadedModelIds
    val activeModelInfo = viewModel.whisperModelManager.findModel(defaultOfflineModelId)
    val activeQueueStatus = queueStatuses[defaultOfflineModelId] ?: QueuedModelStatus.NotDownloaded
    var pendingNetworkAsk by remember { mutableStateOf(false) }
    var lowStorageMessage by remember { mutableStateOf<String?>(null) }

    if (pendingNetworkAsk) {
        NetworkPreferenceAskDialog(
            onWifiOnly = {
                pendingNetworkAsk = false
                viewModel.whisperDownloadQueue.setNetworkPreference(false, rescheduleActiveQueue = false)
                viewModel.downloadWhisperModel(defaultOfflineModelId)
            },
            onAllowMobileData = {
                pendingNetworkAsk = false
                viewModel.whisperDownloadQueue.setNetworkPreference(true, rescheduleActiveQueue = false)
                viewModel.downloadWhisperModel(defaultOfflineModelId)
            },
            onDismiss = { pendingNetworkAsk = false }
        )
    }

    if (lowStorageMessage != null) {
        LowStorageWarningDialog(
            message = lowStorageMessage.orEmpty(),
            onDismiss = { lowStorageMessage = null }
        )
    }

    BackHandler {
        viewModel.closeFindClipsStartToHome()
    }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.pickFindClipsVideoUri(uri)
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.pickFindClipsVideoUri(uri)
        }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.startFindClipsOrOpenSettings()
    }

    fun launchGalleryPicker() {
        if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)) {
            try {
                galleryPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                )
            } catch (e: Exception) {
                AppErrorReporter.report(
                    source = "FindClipsStartScreen",
                    throwable = e,
                    userMessage = "Photo Picker unavailable, falling back to file browser: ${e.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
                documentPickerLauncher.launch(arrayOf("video/*"))
            }
        } else {
            documentPickerLauncher.launch(arrayOf("video/*"))
        }
    }

    fun onFindClipsTapped() {
        val geminiKeyMissing = viewModel.secureApiKeyStore.getGeminiApiKey().trim().isEmpty()
        if (geminiKeyMissing || selectedVideo == null) {
            viewModel.startFindClipsOrOpenSettings()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.startFindClipsOrOpenSettings()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("find_clips_start_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = { viewModel.closeFindClipsStartToHome() },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("find_clips_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }
                Text(
                    text = "Find Clips",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.testTag("find_clips_title")
                )
            }

            // Scrollable form content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // 1. Video picker card
                FindClipsVideoCard(
                    video = selectedVideo,
                    isLoading = isLoadingVideo,
                    getThumbnail = { uri ->
                        viewModel.thumbnailRepository.getFrameAt(uri, 1000L, 240, 240)
                    },
                    onPickOrChange = { launchGalleryPicker() }
                )

                pickError?.let { errMsg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ErrorRed.copy(alpha = 0.12f))
                            .border(1.dp, ErrorRed.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("find_clips_pick_error"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Error",
                            tint = ErrorRed,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = errMsg,
                            fontSize = 13.sp,
                            color = ErrorRed
                        )
                    }
                }

                // 2. How many clips?
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "How many clips?",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ClipCountOption.entries.forEach { option ->
                            val selected = clipCount == option
                            val tag = when (option) {
                                ClipCountOption.AUTO -> "find_clips_count_auto"
                                ClipCountOption.FIVE -> "find_clips_count_5"
                                ClipCountOption.TEN -> "find_clips_count_10"
                            }
                            SegmentedOptionPill(
                                label = option.label,
                                selected = selected,
                                onClick = { viewModel.setFindClipsCount(option) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag(tag)
                            )
                        }
                    }
                }

                // 3. Transcription
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Transcription",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    FindClipsTranscriptionOption.entries.forEach { option ->
                        val selected = transcriptionOption == option
                        val tag = when (option) {
                            FindClipsTranscriptionOption.ON_DEVICE -> "find_clips_transcription_phone"
                            FindClipsTranscriptionOption.ONLINE -> "find_clips_transcription_online"
                        }
                        TranscriptionRadioCard(
                            title = option.title,
                            subtitle = option.subtitle,
                            selected = selected,
                            onClick = { viewModel.setFindClipsTranscription(option) },
                            modifier = Modifier.testTag(tag)
                        )
                    }

                    if (transcriptionOption == FindClipsTranscriptionOption.ON_DEVICE && !isOnDeviceModelDownloaded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Surface)
                                .border(1.dp, Amber.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                                .padding(12.dp)
                                .testTag("find_clips_model_download_card"),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Default offline model not downloaded (${activeModelInfo.displayName})",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Amber
                            )
                            val triggerDownload = {
                                val storage = viewModel.whisperDownloadQueue.checkStorageForModels(listOf(defaultOfflineModelId))
                                if (!storage.hasEnoughSpace) {
                                    lowStorageMessage = storage.message ?: "Not enough free storage."
                                } else if (!viewModel.whisperDownloadQueue.hasAskedNetworkPreference()) {
                                    pendingNetworkAsk = true
                                } else {
                                    viewModel.downloadWhisperModel(defaultOfflineModelId)
                                }
                            }
                            when (val status = activeQueueStatus) {
                                is QueuedModelStatus.Downloading -> {
                                    LinearProgressIndicator(
                                        progress = { status.progressFraction.coerceIn(0f, 1f) },
                                        color = Accent,
                                        trackColor = Raised,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                    )
                                    val pct = (status.progressFraction * 100).toInt().coerceIn(0, 100)
                                    val doneLabel = viewModel.whisperDownloadQueue.formatSizeMb(status.bytesDownloaded)
                                    val totalLabel = if (status.totalBytes > 0L) {
                                        viewModel.whisperDownloadQueue.formatSizeMb(status.totalBytes)
                                    } else {
                                        viewModel.whisperDownloadQueue.formatSizeMb(activeModelInfo.estimatedSizeBytes)
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Downloading... $pct% ($doneLabel / $totalLabel)",
                                            fontSize = 12.sp,
                                            color = TextSecondary
                                        )
                                        Button(
                                            onClick = { viewModel.cancelWhisperModelDownload(defaultOfflineModelId) },
                                            colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = ErrorRed),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) {
                                            Text("Cancel", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                                is QueuedModelStatus.Queued -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Queued (#${status.position}) in download queue",
                                            fontSize = 12.sp,
                                            color = Accent
                                        )
                                        Button(
                                            onClick = { viewModel.cancelWhisperModelDownload(defaultOfflineModelId) },
                                            colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) {
                                            Text("Remove", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                                is QueuedModelStatus.WaitingForNetwork -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = status.reason ?: "Waiting for network. Will resume automatically.",
                                            fontSize = 12.sp,
                                            color = Amber,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Button(
                                            onClick = { viewModel.cancelWhisperModelDownload(defaultOfflineModelId) },
                                            colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) {
                                            Text("Cancel", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                                is QueuedModelStatus.Verifying -> {
                                    Text(
                                        text = "Verifying downloaded model...",
                                        fontSize = 12.sp,
                                        color = TextSecondary
                                    )
                                }
                                is QueuedModelStatus.Failed -> {
                                    Text(
                                        text = status.errorMessage,
                                        fontSize = 12.sp,
                                        color = ErrorRed
                                    )
                                    Button(
                                        onClick = {
                                            val storage = viewModel.whisperDownloadQueue.checkStorageForModels(listOf(defaultOfflineModelId))
                                            if (!storage.hasEnoughSpace) {
                                                lowStorageMessage = storage.message ?: "Not enough free storage."
                                            } else {
                                                viewModel.retryWhisperModelDownload(defaultOfflineModelId)
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("find_clips_download_model_button")
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Retry download", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                else -> {
                                    val sizeLabel = viewModel.whisperDownloadQueue.formatSizeMb(activeModelInfo.estimatedSizeBytes)
                                    Button(
                                        onClick = triggerDownload,
                                        colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("find_clips_download_model_button")
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Download ${activeModelInfo.displayName} ($sizeLabel)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Clip length
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Clip length",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ClipLengthOption.entries.forEach { option ->
                            val selected = option in clipLengths
                            val tag = when (option) {
                                ClipLengthOption.SHORT -> "find_clips_length_short"
                                ClipLengthOption.MEDIUM -> "find_clips_length_medium"
                            }
                            SegmentedOptionPill(
                                label = option.label,
                                selected = selected,
                                onClick = { viewModel.toggleFindClipsLength(option) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag(tag)
                            )
                        }
                    }
                }

                // 5. Optional video description
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Describe your video",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = "${videoDescription.length}/${FindClipsJobRecord.MAX_VIDEO_DESCRIPTION_LENGTH}",
                            fontSize = 12.sp,
                            color = TextSecondary,
                            modifier = Modifier.testTag("find_clips_video_description_counter")
                        )
                    }
                    OutlinedTextField(
                        value = videoDescription,
                        onValueChange = {
                            viewModel.setFindClipsVideoDescription(
                                it.take(FindClipsJobRecord.MAX_VIDEO_DESCRIPTION_LENGTH)
                            )
                        },
                        placeholder = {
                            Text(
                                text = "e.g. A podcast about money",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        },
                        maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = DividerColor,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedContainerColor = Raised,
                            unfocusedContainerColor = Raised
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("find_clips_video_description_input")
                    )
                }

                // 6. Optional focus prompt
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "What should it look for?",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    OutlinedTextField(
                        value = lookForQuery,
                        onValueChange = { viewModel.setFindClipsLookForQuery(it) },
                        placeholder = {
                            Text(
                                text = "e.g. controversial moments, funny moments, mentions of a person",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        },
                        maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = DividerColor,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedContainerColor = Raised,
                            unfocusedContainerColor = Raised
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("find_clips_look_for_input")
                    )
                }

                Spacer(Modifier.height(8.dp))
            }

            // Bottom pinned action button + Gemini Settings note
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Ground)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onFindClipsTapped() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = OnAccent
                    ),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("find_clips_start_button")
                ) {
                    Text(
                        text = "Find clips",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "Uses the Gemini key from Settings",
                    fontSize = 12.sp,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("find_clips_gemini_note")
                )
            }
        }
    }
}

@Composable
private fun FindClipsVideoCard(
    video: DeviceVideo?,
    isLoading: Boolean,
    getThumbnail: suspend (String) -> Bitmap?,
    onPickOrChange: () -> Unit
) {
    if (video != null) {
        val thumb by produceState<Bitmap?>(initialValue = null, video.uri) {
            value = getThumbnail(video.uri)
        }
        val metaParts = buildList {
            if (video.durationMs > 0L) add(TimeUtil.formatMs(video.durationMs))
            val minDim = minOf(video.width, video.height)
            if (minDim > 0) add("${minDim}p")
            if (video.sizeBytes > 0L) add(formatFileSize(video.sizeBytes))
        }.joinToString(" · ")

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Surface)
                .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                .padding(14.dp)
                .testTag("find_clips_selected_video_card"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Raised)
                    .border(1.dp, DividerColor, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumb
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Selected video thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Ground.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = video.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("find_clips_selected_video_name")
                )
                if (metaParts.isNotBlank()) {
                    Text(
                        text = metaParts,
                        fontSize = 12.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("find_clips_selected_video_meta")
                    )
                }
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onPickOrChange)
                        .padding(end = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "Change video",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Accent,
                        modifier = Modifier.testTag("find_clips_change_video_button")
                    )
                }
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 96.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Surface)
                .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                .clickable(enabled = !isLoading, onClick = onPickOrChange)
                .padding(16.dp)
                .testTag("find_clips_pick_video_card"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Raised)
                    .border(1.dp, DividerColor, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = Accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.VideoLibrary,
                        contentDescription = "Pick video from gallery",
                        tint = Accent,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = if (isLoading) "Reading video..." else "Pick a video",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Text(
                    text = "Choose a long video from your gallery",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun SegmentedOptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Accent else Surface)
            .border(
                width = 1.dp,
                color = if (selected) Accent else DividerColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) OnAccent else TextPrimary
        )
    }
}

@Composable
private fun TranscriptionRadioCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) Accent else DividerColor,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .border(
                    width = 2.dp,
                    color = if (selected) Accent else TextSecondary,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Accent)
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = TextSecondary
            )
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(Locale.US, "%.1f GB", mb / 1024.0)
    } else {
        String.format(Locale.US, "%.0f MB", mb.coerceAtLeast(1.0))
    }
}
