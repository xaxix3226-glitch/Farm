package com.example.ui.screens

import com.example.ui.screens.hook.SoundLibraryDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Warning
import com.example.domain.model.TranscriptionMode
import com.example.domain.transcription.QueuedModelStatus
import com.example.domain.transcription.WhisperModelDownloadQueue
import com.example.ui.MainViewModel
import com.example.ui.components.LowStorageWarningDialog
import com.example.ui.components.NetworkPreferenceAskDialog
import com.example.ui.components.OfflineModelsSheet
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
import com.example.util.ApiKeyErrorFormatter
import com.example.util.ApiKeyStatus
import com.example.util.AppErrorReporter
import com.example.util.SecureApiKeyStore
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val geminiKeyStatus by viewModel.geminiKeyStatus.collectAsState()
    val transcriptionKeyStatus by viewModel.transcriptionKeyStatus.collectAsState()
    val geminiQuickTestState by viewModel.geminiQuickTestState.collectAsState()
    val geminiStorageError by viewModel.geminiStorageError.collectAsState()
    val transcriptionStorageError by viewModel.transcriptionStorageError.collectAsState()
    val defaultTranscriptionMode by viewModel.defaultTranscriptionMode.collectAsState()
    val defaultOfflineModelId by viewModel.defaultOfflineModelId.collectAsState()
    val queueStatuses by viewModel.whisperDownloadQueue.modelStatuses.collectAsState()
    val queueOrder by viewModel.whisperDownloadQueue.queueOrder.collectAsState()
    val developerMode by viewModel.developerMode.collectAsState()
    var showOfflineModelsSheet by rememberSaveable { mutableStateOf(false) }
    var pendingDownloadModelId by remember { mutableStateOf<String?>(null) }
    var lowStorageDialogMessage by remember { mutableStateOf<String?>(null) }

    var geminiDraft by rememberSaveable {
        mutableStateOf(viewModel.secureApiKeyStore.getGeminiApiKey())
    }
    var transcriptionDraft by rememberSaveable {
        mutableStateOf(viewModel.secureApiKeyStore.getTranscriptionApiKey())
    }
    var showGeminiKey by rememberSaveable { mutableStateOf(false) }
    var showTranscriptionKey by rememberSaveable { mutableStateOf(false) }
    var linkLaunchError by remember { mutableStateOf<String?>(null) }
    var aboutTapCount by remember { mutableIntStateOf(0) }
    val appVersionName = remember(context) {
        runCatching {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            pkgInfo.versionName?.takeIf { it.isNotBlank() } ?: "1.0"
        }.getOrDefault("1.0")
    }

    BackHandler {
        viewModel.closeSettings()
    }

    if (showOfflineModelsSheet) {
        OfflineModelsSheet(
            queue = viewModel.whisperDownloadQueue,
            defaultOfflineModelId = defaultOfflineModelId,
            onSetDefaultOfflineModel = { viewModel.setDefaultOfflineModel(it) },
            onDismiss = { showOfflineModelsSheet = false }
        )
    }

    if (pendingDownloadModelId != null) {
        val targetId = pendingDownloadModelId!!
        NetworkPreferenceAskDialog(
            onWifiOnly = {
                pendingDownloadModelId = null
                viewModel.whisperDownloadQueue.setNetworkPreference(false, rescheduleActiveQueue = false)
                viewModel.downloadWhisperModel(targetId)
            },
            onAllowMobileData = {
                pendingDownloadModelId = null
                viewModel.whisperDownloadQueue.setNetworkPreference(true, rescheduleActiveQueue = false)
                viewModel.downloadWhisperModel(targetId)
            },
            onDismiss = { pendingDownloadModelId = null }
        )
    }

    if (lowStorageDialogMessage != null) {
        LowStorageWarningDialog(
            message = lowStorageDialogMessage.orEmpty(),
            onDismiss = { lowStorageDialogMessage = null }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .testTag("settings_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            var showSoundLibrary by remember { mutableStateOf(false) }
            if (showSoundLibrary) {
                SoundLibraryDialog(onDismiss = { showSoundLibrary = false })
            }

            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(
                    onClick = { viewModel.closeSettings() },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Raised)
                        .testTag("settings_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Settings",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        modifier = Modifier.testTag("settings_title")
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = Accent,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Keys stored locally with EncryptedSharedPreferences",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                }
            }

            androidx.compose.material3.OutlinedButton(
                onClick = { showSoundLibrary = true },
                modifier = Modifier.fillMaxWidth().testTag("settings_sound_library_button")
            ) {
                Text("Sound library (import and trim)", color = TextPrimary)
            }

            // Google AI Studio link
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Accent.copy(alpha = 0.12f))
                        .border(1.dp, Accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .clickable {
                            linkLaunchError = null
                            runCatching {
                                val intent = Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(SecureApiKeyStore.GEMINI_AI_STUDIO_URL)
                                )
                                context.startActivity(intent)
                            }.onFailure { e ->
                                val msg = e.localizedMessage?.takeIf { it.isNotBlank() }
                                    ?: "No browser app found to open ${SecureApiKeyStore.GEMINI_AI_STUDIO_URL}"
                                linkLaunchError = msg
                                AppErrorReporter.report("SettingsScreen", e, msg)
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("settings_get_gemini_key_link"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Key,
                            contentDescription = null,
                            tint = Accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Get a free Gemini key",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Accent,
                            textDecoration = TextDecoration.Underline
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Open Google AI Studio",
                        tint = Accent,
                        modifier = Modifier.size(18.dp)
                    )
                }

                linkLaunchError?.let { err ->
                    Text(
                        text = err,
                        fontSize = 12.sp,
                        color = ErrorRed,
                        modifier = Modifier.testTag("settings_link_error")
                    )
                }
            }

            // Default transcription card
            DefaultTranscriptionCard(
                selectedMode = defaultTranscriptionMode,
                onSelectMode = { viewModel.setDefaultTranscriptionMode(it) },
                queue = viewModel.whisperDownloadQueue,
                defaultOfflineModelId = defaultOfflineModelId,
                queueStatuses = queueStatuses,
                onSelectDefaultOfflineModel = { viewModel.setDefaultOfflineModel(it) },
                onDownloadModel = { modelId ->
                    val storage = viewModel.whisperDownloadQueue.checkStorageForModels(listOf(modelId))
                    if (!storage.hasEnoughSpace) {
                        lowStorageDialogMessage = storage.message ?: "Not enough free storage."
                    } else if (!viewModel.whisperDownloadQueue.hasAskedNetworkPreference()) {
                        pendingDownloadModelId = modelId
                    } else {
                        viewModel.downloadWhisperModel(modelId)
                    }
                },
                onOpenOfflineModels = { showOfflineModelsSheet = true },
                queuedCount = queueOrder.size
            )

            // Gemini API key card
            ApiKeyCard(
                title = "Gemini API key",
                value = geminiDraft,
                onValueChange = { geminiDraft = it },
                isVisible = showGeminiKey,
                onToggleVisibility = { showGeminiKey = !showGeminiKey },
                status = geminiKeyStatus,
                storageError = geminiStorageError,
                onSave = {
                    val clean = ApiKeyErrorFormatter.normalizePastedApiKey(geminiDraft)
                    geminiDraft = clean
                    viewModel.saveGeminiApiKey(clean)
                },
                onClear = {
                    geminiDraft = ""
                    viewModel.clearGeminiApiKey()
                },
                onTestKey = {
                    val clean = ApiKeyErrorFormatter.normalizePastedApiKey(geminiDraft)
                    geminiDraft = clean
                    viewModel.testGeminiApiKey(clean)
                },
                quickTestState = geminiQuickTestState,
                onTestGeminiQuick = {
                    val clean = ApiKeyErrorFormatter.normalizePastedApiKey(geminiDraft)
                    geminiDraft = clean
                    viewModel.testGeminiQuickConnection(clean)
                },
                inputTag = "settings_gemini_key_input",
                visibilityTag = "settings_gemini_toggle_visibility",
                saveTag = "settings_gemini_save_button",
                clearTag = "settings_gemini_clear_button",
                testTag = "settings_gemini_test_button",
                statusTag = "settings_gemini_status"
            )

            // Transcription API key card
            ApiKeyCard(
                title = "Transcription API key",
                value = transcriptionDraft,
                onValueChange = { transcriptionDraft = it },
                isVisible = showTranscriptionKey,
                onToggleVisibility = { showTranscriptionKey = !showTranscriptionKey },
                status = transcriptionKeyStatus,
                storageError = transcriptionStorageError,
                onSave = {
                    val clean = ApiKeyErrorFormatter.normalizePastedApiKey(transcriptionDraft)
                    transcriptionDraft = clean
                    viewModel.saveTranscriptionApiKey(clean)
                },
                onClear = {
                    transcriptionDraft = ""
                    viewModel.clearTranscriptionApiKey()
                },
                onTestKey = {
                    val clean = ApiKeyErrorFormatter.normalizePastedApiKey(transcriptionDraft)
                    transcriptionDraft = clean
                    viewModel.testTranscriptionApiKey(clean)
                },
                inputTag = "settings_transcription_key_input",
                visibilityTag = "settings_transcription_toggle_visibility",
                saveTag = "settings_transcription_save_button",
                clearTag = "settings_transcription_clear_button",
                testTag = "settings_transcription_test_button",
                statusTag = "settings_transcription_status"
            )

            // Small About row at bottom (7 taps unlocks Developer mode)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                    .clickable {
                        if (!developerMode) {
                            aboutTapCount += 1
                            if (aboutTapCount >= 7) {
                                aboutTapCount = 0
                                viewModel.setDeveloperMode(true)
                                Toast.makeText(context, "Developer mode on", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("settings_about_row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "About",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
                Text(
                    text = "Version $appVersionName",
                    fontSize = 13.sp,
                    color = TextSecondary,
                    modifier = Modifier.testTag("settings_about_version")
                )
            }

            if (developerMode) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                        .padding(16.dp)
                        .testTag("settings_developer_options_section"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Developer options",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Ground)
                            .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                            .clickable { viewModel.openSettingsDiagnostics() }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("settings_developer_diagnostics_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Diagnostics",
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Diagnostics",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Ground)
                            .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                            .clickable { viewModel.openSelfTest() }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("settings_developer_self_test_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = "Self test",
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Self test",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            aboutTapCount = 0
                            viewModel.setDeveloperMode(false)
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("settings_turn_off_developer_mode_button")
                    ) {
                        Text(
                            text = "Turn off developer mode",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ApiKeyCard(
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    isVisible: Boolean,
    onToggleVisibility: () -> Unit,
    status: ApiKeyStatus,
    storageError: String? = null,
    onSave: () -> Unit,
    onClear: () -> Unit,
    onTestKey: () -> Unit,
    quickTestState: MainViewModel.GeminiQuickTestState? = null,
    onTestGeminiQuick: (() -> Unit)? = null,
    inputTag: String,
    visibilityTag: String,
    saveTag: String,
    clearTag: String,
    testTag: String,
    statusTag: String
) {
    val isTesting = status is ApiKeyStatus.Testing
    val isQuickTesting = quickTestState is MainViewModel.GeminiQuickTestState.Testing

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = {
                    Text(
                        text = "Paste key",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                },
                singleLine = true,
                visualTransformation = if (isVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done
                ),
                trailingIcon = {
                    IconButton(
                        onClick = onToggleVisibility,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag(visibilityTag)
                    ) {
                        Icon(
                            imageVector = if (isVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (isVisible) "Hide $title" else "Show $title",
                            tint = TextSecondary
                        )
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = Raised,
                    focusedContainerColor = Ground,
                    unfocusedContainerColor = Ground
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag(inputTag)
            )

            if (onTestGeminiQuick != null) {
                OutlinedButton(
                    onClick = onTestGeminiQuick,
                    enabled = !isQuickTesting,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("settings_test_gemini_button")
                ) {
                    if (isQuickTesting) {
                        CircularProgressIndicator(
                            color = Accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Text(
                            text = "Test Gemini",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Accent
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onSave,
                enabled = !isTesting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Accent,
                    contentColor = OnAccent
                ),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag(saveTag)
            ) {
                Text("Save", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = onClear,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag(clearTag)
            ) {
                Text("Clear", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            }

            OutlinedButton(
                onClick = onTestKey,
                enabled = !isTesting,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier
                    .weight(1.2f)
                    .height(48.dp)
                    .testTag(testTag)
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        color = Accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Testing", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                } else {
                    Text("Test key", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Accent)
                }
            }
        }

        // Status line under field: "Not set", "Saved", "Key removed", or the real error
        val statusColor = when (status) {
            ApiKeyStatus.NotSet -> TextSecondary
            ApiKeyStatus.Saved, is ApiKeyStatus.Verified -> Accent
            ApiKeyStatus.Testing -> TextSecondary
            is ApiKeyStatus.Removed -> Amber
            is ApiKeyStatus.Error -> ErrorRed
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(
                    when (status) {
                        is ApiKeyStatus.Error -> ErrorRed.copy(alpha = 0.12f)
                        is ApiKeyStatus.Removed -> Amber.copy(alpha = 0.12f)
                        ApiKeyStatus.Saved, is ApiKeyStatus.Verified -> Accent.copy(alpha = 0.10f)
                        else -> Raised.copy(alpha = 0.6f)
                    }
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (status) {
                    is ApiKeyStatus.Error -> Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = "Key error",
                        tint = ErrorRed,
                        modifier = Modifier.size(16.dp)
                    )
                    is ApiKeyStatus.Removed -> Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "Key removed",
                        tint = Amber,
                        modifier = Modifier.size(16.dp)
                    )
                    ApiKeyStatus.Saved, is ApiKeyStatus.Verified -> Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Key saved",
                        tint = Accent,
                        modifier = Modifier.size(16.dp)
                    )
                    ApiKeyStatus.Testing -> CircularProgressIndicator(
                        color = Accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                    ApiKeyStatus.NotSet -> Unit
                }
                if (status is ApiKeyStatus.Error) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(ErrorRed.copy(alpha = 0.22f))
                            .border(1.dp, ErrorRed.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("${statusTag}_failed_badge")
                    ) {
                        Text(
                            text = "Failed",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = ErrorRed
                        )
                    }
                }
                Text(
                    text = status.statusText,
                    fontSize = 13.sp,
                    fontWeight = if (status is ApiKeyStatus.Error || status is ApiKeyStatus.Removed) FontWeight.Medium else FontWeight.SemiBold,
                    color = statusColor,
                    modifier = Modifier
                        .weight(1f)
                        .testTag(statusTag)
                )
            }

            if (status is ApiKeyStatus.NotSet && !storageError.isNullOrBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = "Secure storage error",
                        tint = ErrorRed,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = storageError,
                        fontSize = 12.sp,
                        color = ErrorRed,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("${statusTag}_storage_error")
                    )
                }
            }
        }

        if (quickTestState != null && quickTestState !is MainViewModel.GeminiQuickTestState.Idle) {
            val (quickMsg, quickColor, quickBg) = when (quickTestState) {
                is MainViewModel.GeminiQuickTestState.Testing -> Triple(
                    "Testing ${quickTestState.modelId}...",
                    TextSecondary,
                    Raised.copy(alpha = 0.6f)
                )
                is MainViewModel.GeminiQuickTestState.Result -> if (quickTestState.isSuccess) {
                    Triple(quickTestState.message, Accent, Accent.copy(alpha = 0.10f))
                } else {
                    Triple(quickTestState.message, ErrorRed, ErrorRed.copy(alpha = 0.12f))
                }
                MainViewModel.GeminiQuickTestState.Idle -> Triple("", TextSecondary, Raised)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(quickBg)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (quickTestState) {
                    is MainViewModel.GeminiQuickTestState.Testing -> CircularProgressIndicator(
                        color = Accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                    is MainViewModel.GeminiQuickTestState.Result -> Icon(
                        imageVector = if (quickTestState.isSuccess) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                        contentDescription = if (quickTestState.isSuccess) "Gemini working" else "Gemini test error",
                        tint = quickColor,
                        modifier = Modifier.size(16.dp)
                    )
                    MainViewModel.GeminiQuickTestState.Idle -> Unit
                }
                Text(
                    text = quickMsg,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = quickColor,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_test_gemini_status")
                )
            }
        }
    }
}

@Composable
private fun DefaultTranscriptionCard(
    selectedMode: TranscriptionMode,
    onSelectMode: (TranscriptionMode) -> Unit,
    queue: WhisperModelDownloadQueue,
    defaultOfflineModelId: String,
    queueStatuses: Map<String, QueuedModelStatus>,
    onSelectDefaultOfflineModel: (String) -> Unit,
    onDownloadModel: (String) -> Unit,
    onOpenOfflineModels: () -> Unit,
    queuedCount: Int
) {
    val models = queue.modelManager.availableModels
    val defaultStatus = queueStatuses[defaultOfflineModelId] ?: QueuedModelStatus.NotDownloaded
    val defaultModelInfo = queue.modelManager.findModel(defaultOfflineModelId)
    val downloadedCount = models.count { queueStatuses[it.id] is QueuedModelStatus.Downloaded }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
            .padding(16.dp)
            .testTag("settings_default_transcription_card"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Default transcription",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = "Starting mode for new projects",
                fontSize = 12.sp,
                color = TextSecondary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DefaultTranscriptionOptionButton(
                label = "Online",
                selected = selectedMode == TranscriptionMode.ONLINE_CLOUD,
                onClick = { onSelectMode(TranscriptionMode.ONLINE_CLOUD) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_default_transcription_online")
            )
            DefaultTranscriptionOptionButton(
                label = "On-device",
                selected = selectedMode == TranscriptionMode.ON_DEVICE_WHISPER,
                onClick = { onSelectMode(TranscriptionMode.ON_DEVICE_WHISPER) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_default_transcription_on_device")
            )
        }

        // Default offline model (Tiny, Base, Small, Medium)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Default offline model",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = "Used for new projects and Find Clips when On-device is selected",
                fontSize = 12.sp,
                color = TextSecondary
            )

            models.forEach { model ->
                val isSelected = model.id == defaultOfflineModelId
                val status = queueStatuses[model.id] ?: QueuedModelStatus.NotDownloaded
                val sizeLabel = queue.formatSizeMb(model.estimatedSizeBytes)
                val statusLabel = when (status) {
                    is QueuedModelStatus.Downloaded -> "Downloaded"
                    is QueuedModelStatus.Downloading -> "Downloading ${(status.progressFraction * 100f).roundToInt().coerceIn(0, 100)}%"
                    is QueuedModelStatus.Queued -> "Queued (#${status.position})"
                    is QueuedModelStatus.WaitingForNetwork -> "Waiting for network"
                    is QueuedModelStatus.Verifying -> "Verifying..."
                    is QueuedModelStatus.Failed -> "Failed"
                    is QueuedModelStatus.NotDownloaded -> "Not downloaded"
                }
                val statusColor = when (status) {
                    is QueuedModelStatus.Downloaded,
                    is QueuedModelStatus.Downloading,
                    is QueuedModelStatus.Queued,
                    is QueuedModelStatus.Verifying -> Accent
                    is QueuedModelStatus.WaitingForNetwork -> Amber
                    is QueuedModelStatus.Failed -> ErrorRed
                    is QueuedModelStatus.NotDownloaded -> TextSecondary
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) Accent.copy(alpha = 0.14f) else Ground)
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) Accent else DividerColor,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelectDefaultOfflineModel(model.id) }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("settings_default_offline_model_${model.id}"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "${model.displayName} selected",
                                tint = Accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "${model.displayName} • $sizeLabel",
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (isSelected) Accent else TextPrimary
                            )
                        }
                    }
                    Text(
                        text = statusLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor
                    )
                }
            }

            if (defaultStatus !is QueuedModelStatus.Downloaded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Amber.copy(alpha = 0.14f))
                        .border(1.dp, Amber.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                        .testTag("settings_default_model_missing_notice"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when (defaultStatus) {
                            is QueuedModelStatus.Downloading -> "${defaultModelInfo.displayName} is downloading (${(defaultStatus.progressFraction * 100f).roundToInt().coerceIn(0, 100)}%)"
                            is QueuedModelStatus.Queued -> "${defaultModelInfo.displayName} is queued (#${defaultStatus.position})"
                            is QueuedModelStatus.WaitingForNetwork -> "${defaultModelInfo.displayName} is waiting for network"
                            is QueuedModelStatus.Verifying -> "Verifying ${defaultModelInfo.displayName}..."
                            is QueuedModelStatus.Failed -> "${defaultModelInfo.displayName} download failed: ${defaultStatus.errorMessage}"
                            else -> "${defaultModelInfo.displayName} is not downloaded yet."
                        },
                        fontSize = 12.sp,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (defaultStatus is QueuedModelStatus.NotDownloaded || defaultStatus is QueuedModelStatus.Failed) {
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { onDownloadModel(defaultModelInfo.id) },
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("settings_default_model_download_button")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (defaultStatus is QueuedModelStatus.Failed) "Retry" else "Download",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Offline models manager row (Prompt 6)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Raised)
                .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                .clickable(onClick = onOpenOfflineModels)
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("settings_offline_models_row"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Offline models",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = if (queuedCount > 0) {
                        "$downloadedCount/${models.size} downloaded • $queuedCount in queue"
                    } else {
                        "$downloadedCount/${models.size} downloaded • Manage queue & storage"
                    },
                    fontSize = 12.sp,
                    color = if (queuedCount > 0) Accent else TextSecondary
                )
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = "Manage offline models",
                tint = TextSecondary
            )
        }
    }
}

@Composable
private fun DefaultTranscriptionOptionButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Accent.copy(alpha = 0.14f) else Ground)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) Accent else DividerColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = "$label selected",
                tint = Accent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            color = if (selected) Accent else TextPrimary
        )
    }
}
