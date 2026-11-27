package com.example.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.domain.model.WizardStep
import com.example.domain.model.wizardSteps
import com.example.export.ExportState
import com.example.ui.components.ErrorBannerHost
import com.example.ui.components.WizardNavBottomBar
import com.example.ui.components.WizardStepBar
import com.example.ui.screens.CaptionsScreen
import com.example.ui.screens.ClipScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ImportScreen
import com.example.ui.screens.LayoutScreen
import com.example.ui.screens.MyExportsScreen
import com.example.ui.screens.OutputScreen
import com.example.ui.screens.QueueScreen
import com.example.ui.screens.SelfTestScreen
import com.example.ui.screens.SettingsDiagnosticsScreen
import com.example.ui.theme.AppMotion
import com.example.ui.theme.Ground
import com.example.util.TimeUtil

@Composable
fun ClipFarmApp(
    viewModel: MainViewModel = viewModel()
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
    val layoutGestureHudActive by viewModel.layoutGestureHudActive.collectAsState()
    val exportState by viewModel.exportState.collectAsState()
    val selectedImportVideo by viewModel.selectedImportVideo.collectAsState()
    val canContinueFromClip by viewModel.canContinueFromClip.collectAsState()
    val clipContinueLengthMs by viewModel.clipContinueLengthMs.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val animationsEnabled = AppMotion.rememberAnimationsEnabled()
    var lastExportToastKey by remember { mutableStateOf("IDLE") }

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
        ErrorBannerHost()

        Box(modifier = Modifier.weight(1f)) {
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

                isHomeOpen -> {
                    HomeScreen(viewModel = viewModel)
                }

                else -> {
                    val totalSteps = wizardSteps.size.coerceAtLeast(1)
                    val stepNumber = (wizardSteps.indexOf(currentStep).takeIf { it >= 0 } ?: 0) + 1

                    var lastStepNumber by remember { mutableIntStateOf(stepNumber) }
                    val isForward = stepNumber >= lastStepNumber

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

                    BackHandler {
                        if (currentStep == WizardStep.LAYOUT && layoutGestureHudActive) {
                            viewModel.setLayoutGestureHudActive(false)
                        } else if (currentStep == WizardStep.IMPORT) {
                            viewModel.autosaveAndReturnHome()
                        } else {
                            viewModel.prevStep()
                        }
                    }

                    val isNextEnabled = when (currentStep) {
                        WizardStep.IMPORT -> selectedImportVideo != null || (job != null && job?.sourceUri?.isNotBlank() == true)
                        WizardStep.CUT -> job?.clips?.isNotEmpty() == true && canContinueFromClip
                        WizardStep.CAPTIONS -> true
                        WizardStep.LAYOUT -> true
                        WizardStep.EXPORT -> true
                    }

                    val showWizardBottomBar = currentStep != WizardStep.EXPORT &&
                        !(currentStep == WizardStep.LAYOUT && layoutGestureHudActive)

                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        topBar = {
                            WizardStepBar(
                                title = currentStep.title,
                                stepIndex = stepNumber,
                                totalSteps = totalSteps,
                                onBack = {
                                    if (currentStep == WizardStep.LAYOUT && layoutGestureHudActive) {
                                        viewModel.setLayoutGestureHudActive(false)
                                    } else if (currentStep == WizardStep.IMPORT) {
                                        viewModel.autosaveAndReturnHome()
                                    } else {
                                        viewModel.prevStep()
                                    }
                                },
                                onClose = { viewModel.autosaveAndReturnHome() },
                                onTitleClick = { viewModel.openSelfTest() },
                                onTitleLongClick = if (currentStep == WizardStep.EXPORT) {
                                    { viewModel.saveSharpnessTestFrame() }
                                } else null
                            )
                        },
                        bottomBar = {
                            if (showWizardBottomBar) {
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
                                    showContinue = true,
                                    continueLabel = when (currentStep) {
                                        WizardStep.IMPORT -> "Open in Cut"
                                        WizardStep.CUT -> if (canContinueFromClip) {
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
                                    CaptionsScreen(viewModel = viewModel)
                                }
                                composable(WizardStep.LAYOUT.id) {
                                    LayoutScreen(viewModel = viewModel)
                                }
                                composable(WizardStep.EXPORT.id) {
                                    OutputScreen(viewModel = viewModel)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
