package com.example.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.domain.model.QueueJobStatus
import com.example.domain.model.WizardStep
import com.example.export.ExportState
import com.example.ui.components.ErrorBannerHost
import com.example.ui.components.QueueMiniBar
import com.example.ui.components.WizardNavBottomBar
import com.example.ui.components.WizardStepBar
import com.example.ui.screens.CaptionStudioScreen
import com.example.ui.screens.CaptionsScreen
import com.example.ui.screens.ClipScreen
import com.example.ui.screens.EditModeWrapper
import com.example.ui.screens.FixEditorScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ImportScreen
import com.example.ui.screens.JobScreen
import com.example.ui.screens.LayoutScreen
import com.example.ui.screens.MyExportsScreen
import com.example.ui.screens.OutputScreen
import com.example.ui.screens.QueueScreen
import com.example.ui.screens.ReviewGridScreen
import com.example.ui.screens.ReviewPlayerScreen
import com.example.ui.screens.SelfTestScreen
import com.example.ui.screens.SettingsDiagnosticsScreen
import com.example.ui.screens.ZoomScreen
import com.example.ui.theme.Accent
import com.example.ui.theme.AppMotion
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ClipFarmApp(
    viewModel: MainViewModel = viewModel(),
    openQueueOnLaunch: Boolean = false
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val currentStep by viewModel.currentStep.collectAsState()
    val job by viewModel.currentJob.collectAsState()
    val parityMessage by viewModel.paritySavedMessage.collectAsState()
    val isSelfTestOpen by viewModel.isSelfTestOpen.collectAsState()
    val isHomeOpen by viewModel.isHomeOpen.collectAsState()
    val isMyExportsOpen by viewModel.isMyExportsOpen.collectAsState()
    val isSettingsDiagnosticsOpen by viewModel.isSettingsDiagnosticsOpen.collectAsState()
    val isQueueScreenOpen by viewModel.isQueueScreenOpen.collectAsState()
    val selectedQueueJobId by viewModel.selectedQueueJobId.collectAsState()
    val editingJobStep by viewModel.editingJobStep.collectAsState()
    val queueJobs by viewModel.queueJobs.collectAsState()
    val exportState by viewModel.exportState.collectAsState()
    val selectedImportVideo by viewModel.selectedImportVideo.collectAsState()
    val isPreparingQueue by viewModel.isPreparingQueue.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val animationsEnabled = AppMotion.rememberAnimationsEnabled()
    var lastExportToastKey by remember { mutableStateOf("IDLE") }

    LaunchedEffect(openQueueOnLaunch) {
        if (openQueueOnLaunch) {
            viewModel.openQueueScreen()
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

    val activeQueueCount = queueJobs.count {
        it.status == QueueJobStatus.QUEUED ||
            it.status == QueueJobStatus.PREPARING ||
            it.status == QueueJobStatus.RENDERING ||
            it.status == QueueJobStatus.READY_TO_REVIEW
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Ground)
    ) {
        ErrorBannerHost()

        Box(modifier = Modifier.weight(1f)) {
            when {
                // 0a-1. JOB STEP EDIT MODE (revisits any wizard step for an existing job)
                editingJobStep != null -> {
                    EditModeWrapper(viewModel = viewModel, step = editingJobStep!!)
                }

                // 0a-2. JOB SCREEN
                selectedQueueJobId != null -> {
                    JobScreen(viewModel = viewModel, jobId = selectedQueueJobId!!)
                }

                // 0a-3. JOBS QUEUE SCREEN
                isQueueScreenOpen -> {
                    QueueScreen(viewModel = viewModel)
                }

                // 0b. SELF-TEST & DIAGNOSTICS SCREEN
                isSelfTestOpen -> {
                    BackHandler { viewModel.closeSelfTest() }
                    SelfTestScreen(viewModel = viewModel)
                }

                // 0c. MY EXPORTS SCREEN
                isMyExportsOpen -> {
                    MyExportsScreen(viewModel = viewModel)
                }

                // 0d. SETTINGS & DIAGNOSTICS SCREEN
                isSettingsDiagnosticsOpen -> {
                    SettingsDiagnosticsScreen(viewModel = viewModel)
                }

                // 0e. HOME SCREEN
                isHomeOpen -> {
                    HomeScreen(viewModel = viewModel)
                }

                // 1. CAPTION STUDIO STAGE
                job != null && job!!.inStudioStage -> {
                    CaptionStudioScreen(viewModel = viewModel)
                }

                // 2. REVIEW STAGE
                job != null && job!!.inReviewStage -> {
                    val currentJob = job!!
                    when {
                        currentJob.reviewActiveClipId != null -> {
                            ReviewPlayerScreen(viewModel = viewModel, clipId = currentJob.reviewActiveClipId!!)
                        }
                        else -> {
                            ReviewGridScreen(viewModel = viewModel)
                        }
                    }
                }

                // 3. WIZARD STAGE (6 STEPS)
                else -> {
                    val stepNumber = when (currentStep) {
                        WizardStep.IMPORT -> 1
                        WizardStep.CLIP -> 2
                        WizardStep.CAPTIONS -> 3
                        WizardStep.LAYOUT -> 4
                        WizardStep.ZOOM -> 5
                        WizardStep.OUTPUT -> 6
                    }

                    var lastStepNumber by remember { mutableIntStateOf(stepNumber) }
                    val isForward = stepNumber >= lastStepNumber

                    LaunchedEffect(currentStep) {
                        lastStepNumber = stepNumber
                        val currentRoute = navController.currentBackStackEntry?.destination?.route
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

                    BackHandler(enabled = !isPreparingQueue) {
                        if (currentStep == WizardStep.IMPORT) {
                            viewModel.autosaveAndReturnHome()
                        } else {
                            viewModel.prevStep()
                        }
                    }

                    val isNextEnabled = when (currentStep) {
                        WizardStep.IMPORT -> selectedImportVideo != null || (job != null && job?.sourceUri?.isNotBlank() == true)
                        WizardStep.CLIP -> job?.clips?.isNotEmpty() == true
                        WizardStep.CAPTIONS -> true
                        WizardStep.LAYOUT -> true
                        WizardStep.ZOOM -> true
                        WizardStep.OUTPUT -> true
                    }

                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        topBar = {
                            WizardStepBar(
                                title = currentStep.title,
                                stepIndex = stepNumber,
                                totalSteps = 6,
                                onBack = if (!isPreparingQueue) {
                                    {
                                        if (currentStep == WizardStep.IMPORT) {
                                            viewModel.autosaveAndReturnHome()
                                        } else {
                                            viewModel.prevStep()
                                        }
                                    }
                                } else null,
                                onClose = { viewModel.autosaveAndReturnHome() },
                                onTitleClick = { viewModel.openSelfTest() },
                                onTitleLongClick = if (currentStep == WizardStep.OUTPUT) {
                                    { viewModel.saveSharpnessTestFrame() }
                                } else null,
                                rightContent = if (currentStep == WizardStep.IMPORT) {
                                    {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(Surface)
                                                    .clickable { viewModel.openQueueScreen() }
                                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                                    .testTag("import_open_queue_button"),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Queue,
                                                    contentDescription = "Open Jobs Queue",
                                                    tint = Accent,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                if (activeQueueCount > 0) {
                                                    Spacer(Modifier.width(5.dp))
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(CircleShape)
                                                            .background(Accent)
                                                            .padding(horizontal = 6.dp, vertical = 1.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = "$activeQueueCount",
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = OnAccent
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                text = "1 of 6",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = TextSecondary
                                            )
                                        }
                                    }
                                } else null
                            )
                        },
                        bottomBar = {
                            WizardNavBottomBar(
                                onBack = { viewModel.prevStep() },
                                onContinue = {
                                    if (currentStep == WizardStep.IMPORT) {
                                        viewModel.openSelectedVideoInEditor()
                                    } else {
                                        viewModel.nextStep()
                                    }
                                },
                                canGoBack = currentStep != WizardStep.IMPORT,
                                showContinue = currentStep != WizardStep.OUTPUT,
                                continueLabel = if (currentStep == WizardStep.IMPORT) "Open in Editor" else "Continue",
                                continueEnabled = isNextEnabled
                            )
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
                                composable(WizardStep.CLIP.id) {
                                    ClipScreen(viewModel = viewModel)
                                }
                                composable(WizardStep.CAPTIONS.id) {
                                    CaptionsScreen(viewModel = viewModel)
                                }
                                composable(WizardStep.LAYOUT.id) {
                                    LayoutScreen(viewModel = viewModel)
                                }
                                composable(WizardStep.ZOOM.id) {
                                    ZoomScreen(viewModel = viewModel)
                                }
                                composable(WizardStep.OUTPUT.id) {
                                    OutputScreen(viewModel = viewModel)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Persistent Queue Mini-Bar shown on every screen while queue is active
        if (!isQueueScreenOpen && editingJobStep == null) {
            QueueMiniBar(
                queueJobs = queueJobs,
                onOpenQueue = { viewModel.openQueueScreen() },
                modifier = Modifier.navigationBarsPadding()
            )
        }
    }
}
