package com.example.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.domain.model.WizardStep
import com.example.domain.model.wizardSteps
import com.example.export.ExportState
import com.example.ui.components.ErrorBannerHost
import com.example.ui.components.SaveVideoTemplateDialog
import com.example.ui.components.WizardNavBottomBar
import com.example.ui.components.WizardStepBar
import com.example.ui.theme.Raised
import com.example.ui.screens.BatchScreen
import com.example.ui.screens.CaptionsScreen
import com.example.ui.screens.ClipScreen
import com.example.ui.screens.FindClipsMomentPreviewScreen
import com.example.ui.screens.FindClipsResultsScreen
import com.example.ui.screens.FindClipsStartScreen
import com.example.ui.screens.FindClipsWorkingScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.HookScreen
import com.example.ui.screens.ImportScreen
import com.example.ui.screens.LayoutScreen
import com.example.ui.screens.MyExportsScreen
import com.example.ui.screens.OutputScreen
import com.example.ui.screens.QueueScreen
import com.example.ui.screens.SelfTestScreen
import com.example.ui.screens.SettingsDiagnosticsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TightenPausesScreen
import com.example.ui.screens.TranscriptPdfScreen
import com.example.ui.theme.Accent
import com.example.ui.theme.AppMotion
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.OnError
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import androidx.compose.ui.unit.sp
import com.example.util.TimeUtil

@Composable
fun ClipFarmApp(
    viewModel: MainViewModel = viewModel(),
    openFindClipsSignal: Int = 0
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val currentStep by viewModel.currentStep.collectAsState()
    val job by viewModel.currentJob.collectAsState()
    val parityMessage by viewModel.paritySavedMessage.collectAsState()
    val isSelfTestOpen by viewModel.isSelfTestOpen.collectAsState()
    val isHomeOpen by viewModel.isHomeOpen.collectAsState()
    val isQueueOpen by viewModel.isQueueOpen.collectAsState()
    val isMyExportsOpen by viewModel.isMyExportsOpen.collectAsState()
    val isSettingsDiagnosticsOpen by viewModel.isSettingsDiagnosticsOpen.collectAsState()
    val isSettingsOpen by viewModel.isSettingsOpen.collectAsState()
    val isTranscriptPdfOpen by viewModel.isTranscriptPdfOpen.collectAsState()
    val isFindClipsStartOpen by viewModel.isFindClipsStartOpen.collectAsState()
    val isFindClipsWorkingOpen by viewModel.isFindClipsWorkingOpen.collectAsState()
    val isFindClipsResultsOpen by viewModel.isFindClipsResultsOpen.collectAsState()
    val isFindClipsMomentPreviewOpen by viewModel.isFindClipsMomentPreviewOpen.collectAsState()
    val layoutGestureHudActive by viewModel.layoutGestureHudActive.collectAsState()
    val isEditingBatchClip by viewModel.isEditingBatchClip.collectAsState()
    val exportState by viewModel.exportState.collectAsState()
    val selectedImportVideo by viewModel.selectedImportVideo.collectAsState()
    val canContinueFromClip by viewModel.canContinueFromClip.collectAsState()
    val clipContinueLengthMs by viewModel.clipContinueLengthMs.collectAsState()
    val tightenPausesState by viewModel.tightenPausesState.collectAsState()
    val isPlayerPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val developerMode by viewModel.developerMode.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val animationsEnabled = AppMotion.rememberAnimationsEnabled()
    var lastExportToastKey by remember { mutableStateOf("IDLE") }

    LaunchedEffect(openFindClipsSignal) {
        if (openFindClipsSignal > 0) {
            viewModel.openFindClipsWorkingFromNotification()
        }
    }

    LaunchedEffect(parityMessage) {
        parityMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearParityMessage()
        }
    }

    LaunchedEffect(exportState) {
        when (val state = exportState) {
            is ExportState.Idle -> {
                lastExportToastKey = "IDLE"
            }
            is ExportState.Progress -> {
                if (lastExportToastKey != "PROGRESS") {
                    lastExportToastKey = "PROGRESS"
                    Toast.makeText(context, "Starting video export...", Toast.LENGTH_SHORT).show()
                }
            }
            is ExportState.Completed -> {
                val successCount = state.results.count { it.isSuccess }
                val key = "COMPLETED:$successCount:${state.results.size}"
                if (lastExportToastKey != key) {
                    lastExportToastKey = key
                    val msg = if (successCount > 0) {
                        "Export complete ($successCount clip${if (successCount == 1) "" else "s"} saved to Movies/Clip Farm)"
                    } else {
                        "Export finished with no output files"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            }
            is ExportState.Error -> {
                val key = "ERROR:${state.message}"
                if (lastExportToastKey != key) {
                    lastExportToastKey = key
                    Toast.makeText(context, "Export failed: ${state.message}", Toast.LENGTH_LONG).show()
                }
            }
            is ExportState.Cancelled -> {
                if (lastExportToastKey != "CANCELLED") {
                    lastExportToastKey = "CANCELLED"
                    Toast.makeText(context, "Export cancelled", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Ground)
    ) {
        ErrorBannerHost(
            modifier = Modifier
                .fillMaxWidth()
                .zIndex(20f)
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                isSelfTestOpen -> {
                    BackHandler { viewModel.closeSelfTest() }
                    SelfTestScreen(viewModel = viewModel)
                }

                isQueueOpen -> {
                    BackHandler { viewModel.closeQueue() }
                    QueueScreen(viewModel = viewModel)
                }

                isMyExportsOpen -> {
                    BackHandler { viewModel.closeMyExports() }
                    MyExportsScreen(viewModel = viewModel)
                }

                isSettingsDiagnosticsOpen -> {
                    BackHandler { viewModel.closeSettingsDiagnostics() }
                    SettingsDiagnosticsScreen(viewModel = viewModel)
                }

                isSettingsOpen -> {
                    BackHandler { viewModel.closeSettings() }
                    SettingsScreen(viewModel = viewModel)
                }

                isTranscriptPdfOpen -> {
                    BackHandler { viewModel.closeTranscriptPdf() }
                    TranscriptPdfScreen(viewModel = viewModel)
                }

                isFindClipsMomentPreviewOpen -> {
                    BackHandler { viewModel.closeFindClipsMomentPreview() }
                    FindClipsMomentPreviewScreen(viewModel = viewModel)
                }

                isFindClipsResultsOpen -> {
                    BackHandler { viewModel.closeFindClipsResultsToHome() }
                    FindClipsResultsScreen(viewModel = viewModel)
                }

                isFindClipsWorkingOpen -> {
                    BackHandler { viewModel.backFromFindClipsWorkingToStart() }
                    FindClipsWorkingScreen(viewModel = viewModel)
                }

                isFindClipsStartOpen -> {
                    BackHandler { viewModel.closeFindClipsStartToHome() }
                    FindClipsStartScreen(viewModel = viewModel)
                }

                isHomeOpen -> {
                    HomeScreen(viewModel = viewModel)
                }

                job?.isBatch == true && !isEditingBatchClip -> {
                    BackHandler { viewModel.autosaveAndReturnHome() }
                    BatchScreen(viewModel = viewModel)
                }

                else -> {
                    val isBatchClipEdit = job?.isBatch == true && isEditingBatchClip
                    val totalSteps = if (isBatchClipEdit) 3 else wizardSteps.size.coerceAtLeast(1)
                    val stepNumber = if (isBatchClipEdit) {
                        when (currentStep) {
                            WizardStep.CAPTIONS -> 1
                            WizardStep.LAYOUT -> 2
                            WizardStep.HOOK -> 3
                            else -> 1
                        }
                    } else {
                        (wizardSteps.indexOf(currentStep).takeIf { it >= 0 } ?: 0) + 1
                    }

                    var lastStepNumber by remember { mutableIntStateOf(stepNumber) }
                    val isForward = stepNumber >= lastStepNumber

                    LaunchedEffect(navController) {
                        navController.enableOnBackPressed(false)
                    }

                    LaunchedEffect(currentStep) {
                        lastStepNumber = stepNumber
                        val backStackEntry = navController.currentBackStackEntry ?: return@LaunchedEffect
                        val currentRoute = backStackEntry.destination.route
                        if (navController.graph.findNode(currentStep.id) != null && currentRoute != currentStep.id) {
                            navController.navigate(currentStep.id) {
                                popUpTo(navController.graph.startDestinationId) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    }

                    var showLeaveProjectDialog by remember { mutableStateOf(false) }
                    var showConfirmDiscardDialog by remember { mutableStateOf(false) }
                    var showEditorOverflowMenu by remember { mutableStateOf(false) }
                    var showSaveTemplateDialog by remember { mutableStateOf(false) }
                    var layoutShowSafeZones by remember { mutableStateOf(false) }
                    var layoutShowRecipeDialog by remember { mutableStateOf(false) }
                    val videoTemplates by viewModel.videoTemplates.collectAsState()

                    LaunchedEffect(job?.id) {
                        if (job == null) {
                            showLeaveProjectDialog = false
                            showConfirmDiscardDialog = false
                            showEditorOverflowMenu = false
                            showSaveTemplateDialog = false
                            layoutShowRecipeDialog = false
                        }
                    }

                    val requestLeaveWizard = {
                        if (job != null) {
                            showLeaveProjectDialog = true
                        } else {
                            viewModel.autosaveAndReturnHome()
                        }
                    }

                    val isNextEnabled = when (currentStep) {
                        WizardStep.IMPORT -> selectedImportVideo != null || (job != null && job?.sourceUri?.isNotBlank() == true)
                        WizardStep.CUT -> job?.clips?.isNotEmpty() == true && canContinueFromClip
                        WizardStep.CAPTIONS -> true
                        WizardStep.LAYOUT -> true
                        WizardStep.HOOK -> true
                        WizardStep.EXPORT -> true
                    }

                    val showWizardBottomBar = currentStep != WizardStep.EXPORT &&
                        currentStep != WizardStep.CAPTIONS &&
                        currentStep != WizardStep.HOOK &&
                        !(currentStep == WizardStep.LAYOUT && layoutGestureHudActive)

                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        topBar = {
                            if (currentStep != WizardStep.CAPTIONS && currentStep != WizardStep.HOOK) {
                            WizardStepBar(
                                title = currentStep.title,
                                stepIndex = stepNumber,
                                totalSteps = totalSteps,
                                onBack = {
                                    if (currentStep == WizardStep.LAYOUT && layoutGestureHudActive) {
                                        viewModel.setLayoutGestureHudActive(false)
                                    } else if (isBatchClipEdit && currentStep == WizardStep.CAPTIONS) {
                                        viewModel.returnToBatchScreen()
                                    } else if (currentStep == WizardStep.IMPORT) {
                                        requestLeaveWizard()
                                    } else {
                                        viewModel.prevStep()
                                    }
                                },
                                onClose = if (isBatchClipEdit) null else requestLeaveWizard,
                                rightContent = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (isBatchClipEdit) {
                                            OutlinedButton(
                                                onClick = { viewModel.returnToBatchScreen() },
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, Accent.copy(alpha = 0.7f)),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("wizard_back_to_batch_button")
                                            ) {
                                                Text(
                                                    text = "Back to batch",
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Accent
                                                )
                                            }
                                        } else {
                                            Text(
                                                text = "$stepNumber / $totalSteps",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = TextSecondary,
                                                modifier = Modifier.testTag("wizard_step_counter")
                                            )
                                        }
                                        if (currentStep != WizardStep.IMPORT && job != null) {
                                            Box {
                                                IconButton(
                                                    onClick = { showEditorOverflowMenu = true },
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .testTag("editor_overflow_menu_button")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.MoreVert,
                                                        contentDescription = "Editor menu",
                                                        tint = TextPrimary
                                                    )
                                                }
                                                DropdownMenu(
                                                    expanded = showEditorOverflowMenu,
                                                    onDismissRequest = { showEditorOverflowMenu = false },
                                                    containerColor = Raised
                                                ) {
                                                    val activeMenuJob = job
                                                    if (currentStep == WizardStep.LAYOUT && activeMenuJob != null) {
                                                        DropdownMenuItem(
                                                            text = {
                                                                Text(
                                                                    text = if (layoutShowSafeZones) "Safe zones (On)" else "Safe zones",
                                                                    color = if (layoutShowSafeZones) Accent else TextPrimary
                                                                )
                                                            },
                                                            trailingIcon = if (layoutShowSafeZones) {
                                                                {
                                                                    Icon(
                                                                        imageVector = Icons.Default.Check,
                                                                        contentDescription = "Safe zones enabled",
                                                                        tint = Accent,
                                                                        modifier = Modifier.size(18.dp)
                                                                    )
                                                                }
                                                            } else null,
                                                            onClick = {
                                                                layoutShowSafeZones = !layoutShowSafeZones
                                                                showEditorOverflowMenu = false
                                                            },
                                                            modifier = Modifier.testTag("layout_safe_zones_toggle")
                                                        )
                                                        DropdownMenuItem(
                                                            text = {
                                                                Text(
                                                                    text = "Recipe",
                                                                    color = TextPrimary
                                                                )
                                                            },
                                                            trailingIcon = {
                                                                Icon(
                                                                    imageVector = Icons.Default.BookmarkBorder,
                                                                    contentDescription = "Open recipes",
                                                                    tint = Accent,
                                                                    modifier = Modifier.size(18.dp)
                                                                )
                                                            },
                                                            onClick = {
                                                                showEditorOverflowMenu = false
                                                                layoutShowRecipeDialog = true
                                                            },
                                                            modifier = Modifier.testTag("layout_recipe_button")
                                                        )
                                                        if (activeMenuJob.clips.size > 1 && !activeMenuJob.isBatch) {
                                                            val applyAll = activeMenuJob.layoutApplyToAllClips
                                                            DropdownMenuItem(
                                                                text = {
                                                                    Text(
                                                                        text = if (applyAll) "Apply to all clips (On)" else "Apply to all clips",
                                                                        color = if (applyAll) Accent else TextPrimary
                                                                    )
                                                                },
                                                                trailingIcon = if (applyAll) {
                                                                    {
                                                                        Icon(
                                                                            imageVector = Icons.Default.Check,
                                                                            contentDescription = "Apply to all clips enabled",
                                                                            tint = Accent,
                                                                            modifier = Modifier.size(18.dp)
                                                                        )
                                                                    }
                                                                } else null,
                                                                onClick = {
                                                                    viewModel.toggleLayoutApplyToAllClips(!applyAll)
                                                                    showEditorOverflowMenu = false
                                                                },
                                                                modifier = Modifier.testTag("layout_apply_all_switch")
                                                            )
                                                        }
                                                    }
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                text = "Save as template",
                                                                color = TextPrimary
                                                            )
                                                        },
                                                        onClick = {
                                                            showEditorOverflowMenu = false
                                                            showSaveTemplateDialog = true
                                                        },
                                                        modifier = Modifier.testTag("editor_save_as_template_item")
                                                    )
                                                }
                                            }
                                        }
                                    }
                                },
                                onTitleClick = if (developerMode) {
                                    { viewModel.openSelfTest() }
                                } else null,
                                onTitleLongClick = if (developerMode && currentStep == WizardStep.EXPORT) {
                                    { viewModel.saveSharpnessTestFrame() }
                                } else null
                            )
                            }
                        },
                        bottomBar = {
                            if (showWizardBottomBar) {
                                WizardNavBottomBar(
                                    onBack = {
                                        if (isBatchClipEdit && currentStep == WizardStep.CAPTIONS) {
                                            viewModel.returnToBatchScreen()
                                        } else {
                                            viewModel.prevStep()
                                        }
                                    },
                                    onContinue = {
                                        if (isBatchClipEdit && currentStep == WizardStep.HOOK) {
                                            viewModel.returnToBatchScreen()
                                        } else if (currentStep == WizardStep.IMPORT) {
                                            viewModel.openSelectedVideoInEditor()
                                        } else {
                                            viewModel.nextStep()
                                        }
                                    },
                                    canGoBack = currentStep != WizardStep.IMPORT,
                                    showContinue = true,
                                    continueLabel = when {
                                        isBatchClipEdit && currentStep == WizardStep.HOOK -> "Back to batch"
                                        currentStep == WizardStep.IMPORT -> "Open in Cut"
                                        currentStep == WizardStep.CUT -> if (canContinueFromClip) {
                                            "Continue · ${TimeUtil.formatMs(clipContinueLengthMs)}"
                                        } else {
                                            "Continue"
                                        }
                                        else -> "Continue"
                                    },
                                    continueEnabled = isNextEnabled,
                                    modifier = Modifier.navigationBarsPadding()
                                )
                            }
                        },
                        containerColor = Ground
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .background(Ground)
                        ) {
                            NavHost(
                                navController = navController,
                                startDestination = remember { currentStep.id },
                                enterTransition = { AppMotion.wizardEnter(forward = isForward, animated = animationsEnabled) },
                                exitTransition = { AppMotion.wizardExit(forward = isForward, animated = animationsEnabled) },
                                popEnterTransition = { AppMotion.wizardEnter(forward = false, animated = animationsEnabled) },
                                popExitTransition = { AppMotion.wizardExit(forward = false, animated = animationsEnabled) }
                            ) {
                                composable(WizardStep.IMPORT.id) {
                                    ImportScreen(viewModel = viewModel)
                                }
                                composable(WizardStep.CUT.id) {
                                    ClipScreen(viewModel = viewModel)
                                }
                                composable(WizardStep.CAPTIONS.id) {
                                    CaptionsScreen(
                                        viewModel = viewModel,
                                        onBack = {
                                            if (isBatchClipEdit) {
                                                viewModel.returnToBatchScreen()
                                            } else {
                                                viewModel.prevStep()
                                            }
                                        },
                                        onClose = if (isBatchClipEdit) null else requestLeaveWizard,
                                        onContinue = { viewModel.nextStep() },
                                        onSaveAsTemplate = { showSaveTemplateDialog = true },
                                        isBatchClipEdit = isBatchClipEdit
                                    )
                                }
                                composable(WizardStep.LAYOUT.id) {
                                    LayoutScreen(
                                        viewModel = viewModel,
                                        showSafeZones = layoutShowSafeZones,
                                        showRecipeDialog = layoutShowRecipeDialog,
                                        onDismissRecipeDialog = { layoutShowRecipeDialog = false }
                                    )
                                }
                                composable(WizardStep.HOOK.id) {
                                    HookScreen(
                                        viewModel = viewModel,
                                        onBack = { viewModel.prevStep() },
                                        onClose = if (isBatchClipEdit) null else requestLeaveWizard,
                                        onNext = {
                                            if (isBatchClipEdit) {
                                                viewModel.returnToBatchScreen()
                                            } else {
                                                viewModel.nextStep()
                                            }
                                        },
                                        onSaveAsTemplate = { showSaveTemplateDialog = true },
                                        isBatchClipEdit = isBatchClipEdit
                                    )
                                }
                                composable(WizardStep.EXPORT.id) {
                                    OutputScreen(viewModel = viewModel)
                                }
                            }

                            BackHandler {
                                if (currentStep == WizardStep.LAYOUT && layoutGestureHudActive) {
                                    viewModel.setLayoutGestureHudActive(false)
                                } else if (isBatchClipEdit && currentStep == WizardStep.CAPTIONS) {
                                    viewModel.returnToBatchScreen()
                                } else if (currentStep == WizardStep.IMPORT) {
                                    requestLeaveWizard()
                                } else {
                                    viewModel.prevStep()
                                }
                            }
                        }
                    }

                    val activeOpenJob = job
                    if (showLeaveProjectDialog && activeOpenJob != null) {
                        AlertDialog(
                            onDismissRequest = { showLeaveProjectDialog = false },
                            containerColor = Surface,
                            title = {
                                Text(
                                    text = "Leave this project?",
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            text = {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            showLeaveProjectDialog = false
                                            viewModel.autosaveAndReturnHome()
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Accent,
                                            contentColor = OnAccent
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("leave_project_save_button")
                                    ) {
                                        Text("Save & go home", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            showLeaveProjectDialog = false
                                            showConfirmDiscardDialog = true
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("leave_project_discard_button")
                                    ) {
                                        Text(
                                            text = "Discard",
                                            color = ErrorRed,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    TextButton(
                                        onClick = { showLeaveProjectDialog = false },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("leave_project_keep_button")
                                    ) {
                                        Text("Keep editing", color = TextPrimary)
                                    }
                                }
                            },
                            confirmButton = {},
                            modifier = Modifier.testTag("leave_project_dialog")
                        )
                    }

                    if (showConfirmDiscardDialog && activeOpenJob != null) {
                        AlertDialog(
                            onDismissRequest = { showConfirmDiscardDialog = false },
                            containerColor = Surface,
                            title = {
                                Text(
                                    text = "Discard project?",
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            text = {
                                Text(
                                    text = "This deletes all your edits",
                                    color = TextSecondary
                                )
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        showConfirmDiscardDialog = false
                                        viewModel.deleteProject(activeOpenJob.id, alsoDeleteExports = false)
                                        viewModel.autosaveAndReturnHome()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ErrorRed,
                                        contentColor = OnError
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("confirm_discard_button")
                                ) {
                                    Text("Discard", fontWeight = FontWeight.Bold)
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = { showConfirmDiscardDialog = false },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("cancel_discard_button")
                                ) {
                                    Text("Keep editing", color = TextPrimary)
                                }
                            },
                            modifier = Modifier.testTag("confirm_discard_dialog")
                        )
                    }

                    if (showSaveTemplateDialog && activeOpenJob != null) {
                        SaveVideoTemplateDialog(
                            defaultName = "Template ${videoTemplates.size + 1}",
                            onDismiss = { showSaveTemplateDialog = false },
                            onSave = { name ->
                                showSaveTemplateDialog = false
                                viewModel.saveCurrentClipAsVideoTemplate(name)
                            }
                        )
                    }
                }
            }

            if (tightenPausesState !is MainViewModel.TightenPausesUiState.Hidden) {
                TightenPausesScreen(
                    state = tightenPausesState,
                    isPlaying = isPlayerPlaying,
                    onSensitivityChange = { viewModel.setTightenPausesSensitivity(it) },
                    onTogglePreview = { pauseId -> viewModel.togglePreviewPauseCut(pauseId) },
                    onTogglePauseRestored = { pauseId -> viewModel.togglePauseCutRestored(pauseId) },
                    onRetry = { viewModel.retryTightenPauses() },
                    onSkip = { viewModel.skipTightenPauses() },
                    onApplyCuts = { viewModel.applyTightenPausesCuts() },
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(15f)
                )
            }
        }
    }
}
