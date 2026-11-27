package com.example.ui

import android.app.Application
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.DeviceVideo
import com.example.data.repository.ClipFarmStorageSummary
import com.example.data.repository.ExportedVideoItem
import com.example.data.repository.JobRepository
import com.example.data.repository.MediaDeleteOutcome
import com.example.data.repository.ThumbnailRepository
import com.example.data.repository.VideoRepository
import com.example.data.repository.WaveformExtractor
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.FontRepository
import com.example.util.FontSelfCheckResult
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionSafeZones
import com.example.domain.caption.CaptionTimingCheckResult
import com.example.domain.caption.CaptionTimingChecker
import com.example.domain.caption.HookTitleSuggester
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.AspectRatio
import com.example.domain.model.AudioSettings
import com.example.domain.model.Background
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.Clip
import com.example.domain.model.DetectedFaceBox
import com.example.domain.model.HookTitle
import com.example.domain.model.DisplayMode
import com.example.domain.model.Job
import com.example.domain.model.JobSettings
import com.example.domain.model.Layout
import com.example.domain.model.Recipe
import com.example.domain.model.VideoWindow
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.wizardSteps
import com.example.domain.transcription.ClipAudioRange
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.domain.transcription.CustomWordCorrector
import com.example.domain.transcription.MicAudioRecorder
import com.example.domain.transcription.ProfanityFilter
import com.example.domain.transcription.SentenceSnapper
import com.example.domain.transcription.TranscriptionDiagnostics
import com.example.domain.transcription.TranscriptionLanguages
import com.example.domain.transcription.TranscriptionProgressUpdate
import com.example.domain.transcription.TranscriptionResult
import com.example.domain.transcription.TranscriptionStage
import com.example.domain.transcription.WhisperModelManager
import com.example.domain.transcription.WhisperProvider
import com.example.domain.layout.SharpnessMeter
import com.example.domain.layout.SpeakerTracker
import com.example.export.BatteryOptimizationHelper
import com.example.export.ExportManager
import com.example.export.ExportQueueItem
import com.example.export.ExportQueueRepository
import com.example.export.ExportState
import com.example.export.QueueItemStatus
import com.example.player.ClipPlayer
import com.example.ui.components.ClipTimelineMath
import com.example.ui.components.TimelineSegment
import com.example.ui.components.WaveformUiState
import com.example.domain.model.ClipStatus
import com.example.util.CaptionTestFrameSaver
import com.example.util.NetworkMonitor
import com.example.util.NetworkStatus
import com.example.util.PasteClipParseResult
import com.example.util.PasteClipRangesParser
import com.example.util.SharpnessTestFrameSaver
import com.example.util.SrtExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job as CoroutineJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val jobRepository = JobRepository(application)
    val videoRepository = VideoRepository(application)
    val thumbnailRepository = ThumbnailRepository(application)
    val clipPlayer = ClipPlayer(application)
    val exportManager = ExportManager(application)
    val exportQueueRepository = ExportQueueRepository(application)
    val queueItems: StateFlow<List<ExportQueueItem>> = exportQueueRepository.items

    val whisperModelManager = WhisperModelManager(application)
    val whisperProvider = WhisperProvider(application, whisperModelManager)
    val networkMonitor = NetworkMonitor(application)
    val networkStatus: StateFlow<NetworkStatus> = networkMonitor.status
    val cloudTranscriptionProvider = CloudTranscriptionProvider(application, networkMonitor)
    private val micAudioRecorder = MicAudioRecorder(application)
    val micAmplitude: StateFlow<Float> = micAudioRecorder.amplitude

    private val recipesJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val recipesFile = File(application.filesDir, "recipes.json")
    private val _savedRecipes = MutableStateFlow<List<Recipe>>(loadRecipesFromDisk())
    val savedRecipes: StateFlow<List<Recipe>> = _savedRecipes.asStateFlow()

    val currentJob: StateFlow<Job?> = jobRepository.currentJob

    private val _currentStep = MutableStateFlow(WizardStep.IMPORT)
    val currentStep: StateFlow<WizardStep> = _currentStep.asStateFlow()

    private val _deviceVideos = MutableStateFlow<List<DeviceVideo>>(emptyList())
    val deviceVideos: StateFlow<List<DeviceVideo>> = _deviceVideos.asStateFlow()

    private val _selectedImportVideo = MutableStateFlow<DeviceVideo?>(null)
    val selectedImportVideo: StateFlow<DeviceVideo?> = _selectedImportVideo.asStateFlow()

    private val _isLoadingVideos = MutableStateFlow(false)
    val isLoadingVideos: StateFlow<Boolean> = _isLoadingVideos.asStateFlow()

    private val _paritySavedMessage = MutableStateFlow<String?>(null)
    val paritySavedMessage: StateFlow<String?> = _paritySavedMessage.asStateFlow()

    private val _isTranscribingClip = MutableStateFlow(false)
    val isTranscribingClip: StateFlow<Boolean> = _isTranscribingClip.asStateFlow()

    private val _transcriptionProgress = MutableStateFlow(0f)
    val transcriptionProgress: StateFlow<Float> = _transcriptionProgress.asStateFlow()

    private val _transcriptionStatusMessage = MutableStateFlow<String?>(null)
    val transcriptionStatusMessage: StateFlow<String?> = _transcriptionStatusMessage.asStateFlow()

    private val _transcriptionDiagnostics = MutableStateFlow<TranscriptionDiagnostics?>(null)
    val transcriptionDiagnostics: StateFlow<TranscriptionDiagnostics?> = _transcriptionDiagnostics.asStateFlow()

    enum class PendingTranscriptionAction {
        TRANSCRIBE_ACTIVE_CLIP
    }

    data class PendingTranscriptionRequest(
        val action: PendingTranscriptionAction,
        val clipId: String? = null
    )

    sealed interface ClipTranscriptionState {
        data object Idle : ClipTranscriptionState
        data class Running(
            val progress: Float,
            val modeLabel: String,
            val clipIndex: Int = 1,
            val totalClips: Int = 1,
            val clipId: String? = null,
            val stage: TranscriptionStage = TranscriptionStage.TRANSCRIBE,
            val stageLabel: String = stage.label,
            val transcribedAudioSec: Float = 0f,
            val totalAudioSec: Float = 0f,
            val isGranular: Boolean = true,
            val startedAtMs: Long = System.currentTimeMillis(),
            val lastProgressAtMs: Long = startedAtMs,
            val partialWords: List<Word> = emptyList()
        ) : ClipTranscriptionState
        data class Success(
            val wordCount: Int,
            val isSpeechEmpty: Boolean,
            val totalJobWords: Int = wordCount,
            val detectedLanguageCode: String? = null,
            val languageConfidence: Float? = null,
            val lowConfidenceLanguage: Boolean = false
        ) : ClipTranscriptionState
        data class Error(val message: String, val attemptedMode: TranscriptionMode, val clipId: String? = null) : ClipTranscriptionState
    }

    private data class TranscriptEditSnapshot(
        val words: List<Word>,
        val hasManualEdits: Boolean
    )

    private val _pendingTranscriptionRequest = MutableStateFlow<PendingTranscriptionRequest?>(null)
    val pendingTranscriptionRequest: StateFlow<PendingTranscriptionRequest?> = _pendingTranscriptionRequest.asStateFlow()

    private val _clipTranscriptionState = MutableStateFlow<ClipTranscriptionState>(ClipTranscriptionState.Idle)
    val clipTranscriptionState: StateFlow<ClipTranscriptionState> = _clipTranscriptionState.asStateFlow()

    private val _pendingRegenerateConfirmationClipId = MutableStateFlow<String?>(null)
    val pendingRegenerateConfirmationClipId: StateFlow<String?> = _pendingRegenerateConfirmationClipId.asStateFlow()

    private val transcriptUndoByClip = HashMap<String, ArrayDeque<TranscriptEditSnapshot>>()
    private val transcriptRedoByClip = HashMap<String, ArrayDeque<TranscriptEditSnapshot>>()
    private val _canUndoTranscript = MutableStateFlow(false)
    val canUndoTranscript: StateFlow<Boolean> = _canUndoTranscript.asStateFlow()
    private val _canRedoTranscript = MutableStateFlow(false)
    val canRedoTranscript: StateFlow<Boolean> = _canRedoTranscript.asStateFlow()

    private var autoTranscriptionJob: CoroutineJob? = null
    private var transcriptionGenerationId: Long = 0L
    private var activeTranscriptionSignature: String? = null
    private var clipRangeDirtyInClipStep: Boolean = false

    sealed interface MicDictationState {
        data object Idle : MicDictationState
        data class Listening(val prompt: String = "Listening... tap Stop when done") : MicDictationState
        data object ProcessingOnline : MicDictationState
        data class Success(val text: String) : MicDictationState
        data class Error(val message: String, val isOfflineError: Boolean = false) : MicDictationState
    }

    private val _micDictationState = MutableStateFlow<MicDictationState>(MicDictationState.Idle)
    val micDictationState: StateFlow<MicDictationState> = _micDictationState.asStateFlow()
    private var micDictationJob: CoroutineJob? = null

    private val _layoutFallbackMessage = MutableStateFlow<String?>(null)
    val layoutFallbackMessage: StateFlow<String?> = _layoutFallbackMessage.asStateFlow()

    private val _selectedLayoutClipId = MutableStateFlow<String?>(null)
    val selectedLayoutClipId: StateFlow<String?> = _selectedLayoutClipId.asStateFlow()

    private val _layoutGestureHudActive = MutableStateFlow(false)
    val layoutGestureHudActive: StateFlow<Boolean> = _layoutGestureHudActive.asStateFlow()

    private val _isDetectingSpeaker = MutableStateFlow(false)
    val isDetectingSpeaker: StateFlow<Boolean> = _isDetectingSpeaker.asStateFlow()

    private val _speakerTrackingNotice = MutableStateFlow<String?>(null)
    val speakerTrackingNotice: StateFlow<String?> = _speakerTrackingNotice.asStateFlow()

    private val _homeConfirmationMessage = MutableStateFlow<String?>(null)
    val homeConfirmationMessage: StateFlow<String?> = _homeConfirmationMessage.asStateFlow()

    private val _showFpsCounter = MutableStateFlow(false)
    val showFpsCounter: StateFlow<Boolean> = _showFpsCounter.asStateFlow()

    val exportState: StateFlow<ExportState> = exportManager.exportState

    private val _waveformState = MutableStateFlow<WaveformUiState>(WaveformUiState.Idle)
    val waveformState: StateFlow<WaveformUiState> = _waveformState.asStateFlow()
    private var waveformJob: CoroutineJob? = null
    private var lastWaveformSourceKey: String? = null

    // CLIP TIMELINE SEGMENT STATE (non-destructive Split / Delete / Trim / Undo)
    private data class ClipTimelineSnapshot(
        val segments: List<TimelineSegment>,
        val selectedSegmentId: String?,
        val playheadMs: Long
    )

    private val _clipSegments = MutableStateFlow<List<TimelineSegment>>(emptyList())
    val clipSegments: StateFlow<List<TimelineSegment>> = _clipSegments.asStateFlow()

    private val _selectedClipSegmentId = MutableStateFlow<String?>(null)
    val selectedClipSegmentId: StateFlow<String?> = _selectedClipSegmentId.asStateFlow()

    private val _canUndoClipTimeline = MutableStateFlow(false)
    val canUndoClipTimeline: StateFlow<Boolean> = _canUndoClipTimeline.asStateFlow()

    private val _canContinueFromClip = MutableStateFlow(true)
    val canContinueFromClip: StateFlow<Boolean> = _canContinueFromClip.asStateFlow()

    private val _clipContinueLengthMs = MutableStateFlow(0L)
    val clipContinueLengthMs: StateFlow<Long> = _clipContinueLengthMs.asStateFlow()

    private val clipTimelineUndoStack = ArrayDeque<ClipTimelineSnapshot>()
    private var clipTimelineNextSegSeq = 1
    private var clipTimelineLoadedKey: String? = null

    private val _isSelfTestOpen = MutableStateFlow(false)
    val isSelfTestOpen: StateFlow<Boolean> = _isSelfTestOpen.asStateFlow()

    private val _isHomeOpen = MutableStateFlow(true)
    val isHomeOpen: StateFlow<Boolean> = _isHomeOpen.asStateFlow()

    private val _isQueueOpen = MutableStateFlow(false)
    val isQueueOpen: StateFlow<Boolean> = _isQueueOpen.asStateFlow()

    private val _isMyExportsOpen = MutableStateFlow(false)
    val isMyExportsOpen: StateFlow<Boolean> = _isMyExportsOpen.asStateFlow()

    private val _isSettingsDiagnosticsOpen = MutableStateFlow(false)
    val isSettingsDiagnosticsOpen: StateFlow<Boolean> = _isSettingsDiagnosticsOpen.asStateFlow()

    private val _isFontCheckOpen = MutableStateFlow(false)
    val isFontCheckOpen: StateFlow<Boolean> = _isFontCheckOpen.asStateFlow()

    private val _fontSelfCheckResult = MutableStateFlow<FontSelfCheckResult?>(null)
    val fontSelfCheckResult: StateFlow<FontSelfCheckResult?> = _fontSelfCheckResult.asStateFlow()

    private val _captionTimingCheckResult = MutableStateFlow<CaptionTimingCheckResult?>(null)
    val captionTimingCheckResult: StateFlow<CaptionTimingCheckResult?> = _captionTimingCheckResult.asStateFlow()

    private val _exportedVideos = MutableStateFlow<List<ExportedVideoItem>>(emptyList())
    val exportedVideos: StateFlow<List<ExportedVideoItem>> = _exportedVideos.asStateFlow()

    private val _isLoadingExports = MutableStateFlow(false)
    val isLoadingExports: StateFlow<Boolean> = _isLoadingExports.asStateFlow()

    private val _storageSummary = MutableStateFlow(ClipFarmStorageSummary())
    val storageSummary: StateFlow<ClipFarmStorageSummary> = _storageSummary.asStateFlow()

    private val _showMyExportsInImport = MutableStateFlow(false)
    val showMyExportsInImport: StateFlow<Boolean> = _showMyExportsInImport.asStateFlow()

    val recentProjects: StateFlow<List<Job>> = jobRepository.recentProjects

    private val _unfinishedJob = MutableStateFlow(jobRepository.mostRecentUnfinishedJob())
    val unfinishedJob: StateFlow<Job?> = _unfinishedJob.asStateFlow()

    private val _showBatteryOptimizationPrompt = MutableStateFlow(false)
    val showBatteryOptimizationPrompt: StateFlow<Boolean> = _showBatteryOptimizationPrompt.asStateFlow()

    private val _notificationPermissionNotice = MutableStateFlow<String?>(null)
    val notificationPermissionNotice: StateFlow<String?> = _notificationPermissionNotice.asStateFlow()

    data class PendingMediaDelete(
        val intentSender: IntentSender,
        val pendingUris: List<String>,
        val pendingBytes: Long,
        val alreadyDeletedUris: List<String>,
        val alreadyFreedBytes: Long
    )

    private val _pendingMediaDelete = MutableStateFlow<PendingMediaDelete?>(null)
    val pendingMediaDelete: StateFlow<PendingMediaDelete?> = _pendingMediaDelete.asStateFlow()

    fun openSelfTest() {
        _isSelfTestOpen.value = true
    }

    fun closeSelfTest() {
        _isSelfTestOpen.value = false
    }

    init {
        AppErrorReporter.init(application)
        FontRepository.registerOptionalWeights(application)

        runCatching { exportQueueRepository.markUnfinishedInterruptedOnStartup() }

        viewModelScope.launch {
            jobRepository.recentProjects.collect {
                _unfinishedJob.value = jobRepository.mostRecentUnfinishedJob()
            }
        }

        viewModelScope.launch {
            var prevDoneCount = exportQueueRepository.items.value.count { it.status == QueueItemStatus.DONE }
            exportQueueRepository.items.collect { items ->
                val doneCount = items.count { it.status == QueueItemStatus.DONE }
                if (doneCount > prevDoneCount) {
                    refreshMyExportsAndStorage()
                    loadDeviceVideos()
                }
                prevDoneCount = doneCount
            }
        }

        viewModelScope.launch {
            exportManager.exportState.collect { state ->
                if (state is ExportState.Completed) {
                    syncExportResultsIntoCurrentJob(state.results)
                    refreshMyExportsAndStorage()
                    loadDeviceVideos()
                }
            }
        }

        // Restore step from persisted job if present
        currentJob.value?.let { job ->
            if (job.sourceUri.isNotBlank()) {
                clipPlayer.setSource(job.sourceUri)
                val restoredStep = wizardSteps.find { it.id == job.currentStepId } ?: WizardStep.CUT
                _currentStep.value = restoredStep

                // Apply active clip bounds if available
                val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
                activeClip?.let {
                    clipPlayer.setClipBounds(it.startMs, it.endMs)
                }
                initClipTimelineFromJob(job, resetHistory = true)
                val effAudio = activeClip?.audioOverride ?: job.settings.audioSettings
                clipPlayer.setAudioPreview(effAudio.volumePct, effAudio.muted)

                _selectedImportVideo.value = DeviceVideo(
                    id = 1L,
                    uri = job.sourceUri,
                    title = job.sourceName,
                    durationMs = job.sourceDurationMs,
                    width = job.sourceWidth,
                    height = job.sourceHeight,
                    frameRate = job.sourceFrameRate,
                    bitrateBps = job.sourceBitrateBps,
                    rotationDeg = job.sourceRotationDeg
                )
            }
        }

        loadDeviceVideos()
        refreshMyExportsAndStorage()
    }

    fun loadDeviceVideos() {
        viewModelScope.launch {
            _isLoadingVideos.value = true
            val videos = videoRepository.queryDeviceVideos(includeAppExports = _showMyExportsInImport.value)
            _deviceVideos.value = videos
            _isLoadingVideos.value = false
        }
    }

    fun setShowMyExportsInImport(show: Boolean) {
        if (_showMyExportsInImport.value == show) return
        _showMyExportsInImport.value = show
        loadDeviceVideos()
    }

    fun refreshMyExportsAndStorage() {
        viewModelScope.launch {
            _isLoadingExports.value = true
            val exports = videoRepository.queryAppExportedVideos()
            _exportedVideos.value = exports
            _storageSummary.value = ClipFarmStorageSummary(
                fileCount = exports.size,
                totalBytes = exports.sumOf { it.sizeBytes.coerceAtLeast(0L) }
            )
            _isLoadingExports.value = false
        }
    }

    fun startNewVideoFromHome() {
        cancelActiveTranscription(clearError = true)
        clearAllTranscriptUndoRedo()
        clipRangeDirtyInClipStep = false
        _layoutGestureHudActive.value = false
        _speakerTrackingNotice.value = null
        _homeConfirmationMessage.value = null
        _selectedImportVideo.value = null
        releaseClipTimelineResources()
        clipPlayer.stopAndClear()
        jobRepository.clearJob()
        exportManager.resetExportState()
        _currentStep.value = WizardStep.IMPORT
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isFontCheckOpen.value = false
        _isHomeOpen.value = false
    }

    fun continueUnfinishedJobFromHome() {
        val target = jobRepository.mostRecentUnfinishedJob() ?: return
        resumeProjectFromHome(target.id)
    }

    fun resumeProjectFromHome(projectId: String) {
        val resumed = jobRepository.resumeProject(projectId) ?: return
        cancelActiveTranscription(clearError = true)
        clearAllTranscriptUndoRedo()
        clipRangeDirtyInClipStep = false
        _layoutGestureHudActive.value = false
        _speakerTrackingNotice.value = null
        _homeConfirmationMessage.value = null
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isFontCheckOpen.value = false
        _isHomeOpen.value = false
        exportManager.resetExportState()

        val step = wizardSteps.find { it.id == resumed.currentStepId } ?: WizardStep.IMPORT
        _currentStep.value = step

        if (resumed.sourceUri.isNotBlank()) {
            _selectedImportVideo.value = DeviceVideo(
                id = 1L,
                uri = resumed.sourceUri,
                title = resumed.sourceName,
                durationMs = resumed.sourceDurationMs,
                width = resumed.sourceWidth,
                height = resumed.sourceHeight,
                frameRate = resumed.sourceFrameRate,
                bitrateBps = resumed.sourceBitrateBps,
                rotationDeg = resumed.sourceRotationDeg
            )
            clipPlayer.setSource(resumed.sourceUri)
            val activeClip = resumed.clips.find { it.id == resumed.activeClipId } ?: resumed.clips.firstOrNull()
            initClipTimelineFromJob(resumed, resetHistory = true)
            if (activeClip != null && step != WizardStep.IMPORT) {
                val loopClip = step == WizardStep.LAYOUT || step == WizardStep.CAPTIONS || step == WizardStep.EXPORT
                clipPlayer.setClipBounds(activeClip.startMs, activeClip.endMs, loop = loopClip)
                clipPlayer.seekTo(activeClip.startMs)
            }
            val effAudio = activeClip?.audioOverride ?: resumed.settings.audioSettings
            clipPlayer.setAudioPreview(effAudio.volumePct, effAudio.muted)
            if (step == WizardStep.LAYOUT || step == WizardStep.CAPTIONS || step == WizardStep.EXPORT) {
                applyCurrentLayoutEffect()
            }
        } else {
            _selectedImportVideo.value = null
            releaseClipTimelineResources()
            clipPlayer.stopAndClear()
        }
    }

    fun renameProject(projectId: String, newName: String) {
        jobRepository.renameProject(projectId, newName)
    }

    fun duplicateProject(projectId: String) {
        jobRepository.duplicateProject(projectId)
    }

    fun deleteProject(projectId: String, alsoDeleteExports: Boolean) {
        val outputUris = jobRepository.deleteProject(projectId)
        if (currentJob.value?.id == projectId) {
            _selectedImportVideo.value = null
            clipPlayer.stopAndClear()
            _currentStep.value = WizardStep.IMPORT
        }
        if (alsoDeleteExports && outputUris.isNotEmpty()) {
            viewModelScope.launch {
                val outcome = videoRepository.deleteExportedUrisByString(outputUris)
                handleMediaDeleteOutcome(outcome)
            }
        }
    }

    fun autosaveAndReturnHome() {
        if (autoTranscriptionJob?.isActive == true) {
            cancelActiveTranscription(clearError = false)
        }
        releaseClipTimelineResources()
        _layoutGestureHudActive.value = false
        clipPlayer.pause()
        val job = currentJob.value
        if (job != null) {
            viewModelScope.launch { jobRepository.saveImmediately(job) }
        }
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isFontCheckOpen.value = false
        _isHomeOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun doneToHome() {
        _layoutGestureHudActive.value = false
        clipPlayer.pause()
        val job = currentJob.value
        if (job != null) {
            viewModelScope.launch { jobRepository.saveImmediately(job) }
        }
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isFontCheckOpen.value = false
        _isHomeOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun openQueue() {
        _isHomeOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isFontCheckOpen.value = false
        _isQueueOpen.value = true
    }

    fun closeQueue() {
        _isQueueOpen.value = false
        _isHomeOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun enqueueCurrentJob() {
        val job = currentJob.value ?: return
        if (job.clips.isEmpty()) return
        viewModelScope.launch {
            jobRepository.saveImmediately(job)
            val queued = exportQueueRepository.enqueueJobClips(job, job.clips)
            _paritySavedMessage.value = if (queued.size == 1) {
                "Added clip to Queue"
            } else {
                "Added ${queued.size} clips to Queue"
            }
        }
    }

    fun exportCurrentJobWithWorker(runLater: Boolean = false) {
        val job = currentJob.value ?: return
        if (job.clips.isEmpty()) return
        if (exportQueueRepository.hasActiveJob(job.id)) {
            _paritySavedMessage.value = "Already queued in exports"
            _homeConfirmationMessage.value = "Already queued in exports"
            _isQueueOpen.value = false
            _isMyExportsOpen.value = false
            _isSettingsDiagnosticsOpen.value = false
            _isFontCheckOpen.value = false
            _isHomeOpen.value = true
            return
        }
        clipPlayer.pause()
        _layoutGestureHudActive.value = false
        viewModelScope.launch {
            jobRepository.saveImmediately(job)
            val queued = exportQueueRepository.enqueueJob(
                job = job,
                runLater = runLater,
                enqueueWithWorkManager = true
            )
            if (queued.isNotEmpty()) {
                val msg = if (runLater) "Added to exports (Run later)" else "Added to exports"
                _paritySavedMessage.value = msg
                _homeConfirmationMessage.value = msg
            }
            if (!runLater) {
                triggerBatteryOptimizationPromptIfNeeded()
            }
            _isQueueOpen.value = false
            _isMyExportsOpen.value = false
            _isSettingsDiagnosticsOpen.value = false
            _isFontCheckOpen.value = false
            _isHomeOpen.value = true
            refreshMyExportsAndStorage()
        }
    }

    fun dismissHomeConfirmation() {
        _homeConfirmationMessage.value = null
    }

    fun onNotificationPermissionResult(granted: Boolean) {
        _notificationPermissionNotice.value = if (granted) {
            null
        } else {
            "Notifications are off — export continues with live progress shown here in the app."
        }
    }

    fun dismissNotificationPermissionNotice() {
        _notificationPermissionNotice.value = null
    }

    fun triggerBatteryOptimizationPromptIfNeeded() {
        if (BatteryOptimizationHelper.shouldShowOneTimePrompt(getApplication())) {
            _showBatteryOptimizationPrompt.value = true
        }
    }

    fun dismissBatteryOptimizationPrompt() {
        BatteryOptimizationHelper.markPromptShown(getApplication())
        _showBatteryOptimizationPrompt.value = false
    }

    fun startAllDeferredExports() {
        viewModelScope.launch {
            val startedJobs = exportQueueRepository.startAllDeferred(enqueueWithWorkManager = true)
            if (startedJobs > 0) {
                _paritySavedMessage.value = "Started $startedJobs queued export${if (startedJobs == 1) "" else "s"}"
                triggerBatteryOptimizationPromptIfNeeded()
            }
        }
    }

    fun deleteExportQueueItem(item: ExportQueueItem) {
        exportQueueRepository.removeItem(item.id)
        viewModelScope.launch {
            val uris = mutableListOf<String>()
            item.outputUriString?.takeIf { it.isNotBlank() }?.let { uris.add(it) }
            var deletedLocalFile = false
            item.outputFilePath?.takeIf { it.isNotBlank() }?.let { path ->
                val f = File(path)
                if (f.exists() && f.delete()) {
                    deletedLocalFile = true
                }
            }
            if (uris.isNotEmpty()) {
                val outcome = videoRepository.deleteExportedUrisByString(uris)
                handleMediaDeleteOutcome(outcome)
            } else if (deletedLocalFile) {
                refreshMyExportsAndStorage()
                loadDeviceVideos()
            }
        }
    }

    fun cancelQueueItem(itemId: String) {
        exportQueueRepository.cancelItem(itemId)
    }

    fun retryQueueItem(itemId: String) {
        exportQueueRepository.retryItem(itemId)
    }

    fun removeQueueItem(itemId: String) {
        exportQueueRepository.removeItem(itemId)
    }

    fun clearFinishedQueueItems() {
        exportQueueRepository.clearFinished()
    }

    fun openMyExports() {
        _isHomeOpen.value = false
        _isQueueOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isFontCheckOpen.value = false
        _isMyExportsOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun closeMyExports() {
        _isMyExportsOpen.value = false
        _isHomeOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun openSettingsDiagnostics() {
        _isHomeOpen.value = false
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isFontCheckOpen.value = false
        _isSettingsDiagnosticsOpen.value = true
    }

    fun closeSettingsDiagnostics() {
        _isFontCheckOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isHomeOpen.value = true
    }

    fun openFontCheck() {
        _isFontCheckOpen.value = true
        runFontCheck()
    }

    fun closeFontCheck() {
        _isFontCheckOpen.value = false
    }

    fun runFontCheck() {
        _fontSelfCheckResult.value = FontRepository.runFontSelfCheck(getApplication(), reportWarnings = true)
    }

    fun checkCurrentClipCaptionTiming() {
        val job = currentJob.value
            ?: jobRepository.mostRecentUnfinishedJob()
            ?: jobRepository.recentProjects.value.firstOrNull()
        if (job == null) {
            val emptyRes = CaptionTimingCheckResult(
                clipTitle = "(no project loaded)",
                templateId = "",
                templateName = "",
                wordCount = 0,
                groupCount = 0,
                checkedSampleCount = 0,
                hasTranscript = false,
                violations = emptyList()
            )
            _captionTimingCheckResult.value = emptyRes
            AppErrorReporter.reportNotice("CaptionTimingCheck", "No active clip loaded to check.")
            return
        }

        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val template = BuiltInTemplates.getById(job.settings.captionSettings.templateId)
        if (activeClip == null) {
            val emptyRes = CaptionTimingCheckResult(
                clipTitle = "(no clip)",
                templateId = template.id,
                templateName = template.name,
                wordCount = 0,
                groupCount = 0,
                checkedSampleCount = 0,
                hasTranscript = false,
                violations = emptyList()
            )
            _captionTimingCheckResult.value = emptyRes
            AppErrorReporter.reportNotice(
                "CaptionTimingCheck",
                "No clip found in project '${job.name.ifBlank { job.sourceName }}'."
            )
            return
        }

        val overrides = activeClip.captionStyleOverrides ?: job.captionStyleOverrides
        val syncMs = overrides?.syncMs ?: job.settings.captionSettings.syncMs
        val is916 = job.settings.aspect.height > job.settings.aspect.width

        val result = CaptionTimingChecker.checkWords(
            clipTitle = activeClip.title,
            words = activeClip.words,
            template = template,
            overrides = overrides,
            syncMs = syncMs,
            manualBreaks = activeClip.manualBreaks,
            is916 = is916,
            wordsPerCaption = job.settings.captionSettings.wordsPerCaption
        )
        _captionTimingCheckResult.value = result

        when {
            !result.hasTranscript -> {
                AppErrorReporter.reportNotice(
                    "CaptionTimingCheck",
                    "Clip '${result.clipTitle}' has no transcript words (${result.templateName})."
                )
            }
            result.violations.isEmpty() -> {
                AppErrorReporter.reportNotice(
                    "CaptionTimingCheck",
                    "Passed ${result.checkedSampleCount} timing checks across ${result.wordCount} words in '${result.clipTitle}' (${result.templateName})."
                )
            }
            else -> {
                val summary = result.violations.take(10).joinToString("; ") { v ->
                    "'${v.wordText}' @ ${v.timeMs}ms [${v.rule}: ${v.details}]"
                }
                AppErrorReporter.report(
                    source = "CaptionTimingCheck",
                    userMessage = "${result.violations.size} caption timing violation(s) in '${result.clipTitle}' (${result.templateName}): $summary",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
            }
        }
    }

    fun deleteExportedVideos(items: List<ExportedVideoItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val outcome = videoRepository.deleteExportedVideos(items)
            handleMediaDeleteOutcome(outcome)
        }
    }

    fun deleteAllExportedVideos() {
        val current = _exportedVideos.value
        if (current.isEmpty()) return
        deleteExportedVideos(current)
    }

    fun deleteSingleExportedUri(uriString: String) {
        if (uriString.isBlank()) return
        viewModelScope.launch {
            val outcome = videoRepository.deleteExportedUrisByString(listOf(uriString))
            handleMediaDeleteOutcome(outcome)
        }
    }

    fun onMediaDeletePermissionResult(granted: Boolean) {
        val pending = _pendingMediaDelete.value ?: return
        _pendingMediaDelete.value = null
        if (granted) {
            val allDeleted = pending.alreadyDeletedUris + pending.pendingUris
            val totalFreed = pending.alreadyFreedBytes + pending.pendingBytes
            finalizeDeletedUris(allDeleted, totalFreed)
        } else {
            if (pending.alreadyDeletedUris.isNotEmpty()) {
                finalizeDeletedUris(pending.alreadyDeletedUris, pending.alreadyFreedBytes)
            }
            AppErrorReporter.report(
                source = "MyExports",
                userMessage = "MediaStore delete permission denied; remaining files were not deleted.",
                severity = AppErrorSeverity.WARNING
            )
        }
    }

    private fun handleMediaDeleteOutcome(outcome: MediaDeleteOutcome) {
        when (outcome) {
            is MediaDeleteOutcome.Deleted -> {
                finalizeDeletedUris(outcome.deletedUris, outcome.freedBytes)
            }
            is MediaDeleteOutcome.NeedsPermission -> {
                if (outcome.alreadyDeletedUris.isNotEmpty()) {
                    val uriSet = outcome.alreadyDeletedUris.toSet()
                    jobRepository.markOutputsDeletedByUri(uriSet)
                }
                _pendingMediaDelete.value = PendingMediaDelete(
                    intentSender = outcome.intentSender,
                    pendingUris = outcome.pendingUris,
                    pendingBytes = outcome.pendingBytes,
                    alreadyDeletedUris = outcome.alreadyDeletedUris,
                    alreadyFreedBytes = outcome.alreadyFreedBytes
                )
            }
            is MediaDeleteOutcome.Failed -> {
                AppErrorReporter.report("MyExports", userMessage = outcome.message)
                refreshMyExportsAndStorage()
            }
        }
    }

    private fun finalizeDeletedUris(deletedUris: List<String>, freedBytes: Long) {
        val uriSet = deletedUris.toSet()
        if (uriSet.isNotEmpty()) {
            jobRepository.markOutputsDeletedByUri(uriSet)
        }
        refreshMyExportsAndStorage()
        loadDeviceVideos()
        val mbText = String.format(java.util.Locale.US, "%.1f", freedBytes / (1024f * 1024f))
        AppErrorReporter.reportNotice("MyExports", "Freed $mbText MB")
        _paritySavedMessage.value = "Freed $mbText MB"
    }

    fun loadVideoIntoPlayer(uriString: String, forceReload: Boolean = false) {
        clipPlayer.clearClipBounds()
        clipPlayer.clearVideoEffects()
        clipPlayer.setAudioPreview(100f, false)
        clipPlayer.setSource(uriString, forceReload = forceReload)
    }

    fun retryLoadPreviewVideo() {
        val uri = _selectedImportVideo.value?.uri ?: return
        loadVideoIntoPlayer(uri, forceReload = true)
    }

    fun selectVideoForPreview(video: DeviceVideo) {
        _selectedImportVideo.value = video
        loadVideoIntoPlayer(video.uri)
        viewModelScope.launch {
            val enriched = videoRepository.enrichVideoMetadata(video)
            if (_selectedImportVideo.value?.uri == video.uri) {
                _selectedImportVideo.value = enriched
            }
        }
    }

    fun pickStorageUri(uri: Uri) {
        viewModelScope.launch {
            _isLoadingVideos.value = true
            try {
                getApplication<Application>().contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (e: SecurityException) {
                AppErrorReporter.report(
                    source = "MainViewModel",
                    throwable = e,
                    userMessage = "Ephemeral read access only for selected video: ${e.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppErrorReporter.report(
                    source = "MainViewModel",
                    throwable = t,
                    userMessage = "Could not persist permission for video: ${t.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
            }

            if (!videoRepository.isUriReadable(uri.toString())) {
                _paritySavedMessage.value = "Could not open selected video file"
                _isLoadingVideos.value = false
                return@launch
            }

            val video = videoRepository.resolveVideoMetadata(uri)
            _selectedImportVideo.value = video
            _deviceVideos.value = listOf(video) + _deviceVideos.value.filterNot { it.uri == video.uri }
            loadVideoIntoPlayer(video.uri)
            _isLoadingVideos.value = false
        }
    }

    fun clearSelectedVideo() {
        clipPlayer.stopAndClear()
        _selectedImportVideo.value = null
    }

    fun openSelectedVideoInEditor() {
        val video = _selectedImportVideo.value ?: return
        cancelActiveTranscription(clearError = true)
        clearAllTranscriptUndoRedo()
        clipRangeDirtyInClipStep = false
        _isHomeOpen.value = false
        exportManager.resetExportState()
        val job = jobRepository.createNewJob(
            sourceUri = video.uri,
            sourceName = video.title,
            durationMs = video.durationMs,
            sourceWidth = video.width,
            sourceHeight = video.height,
            sourceFrameRate = video.frameRate,
            sourceBitrateBps = video.bitrateBps,
            sourceRotationDeg = video.rotationDeg
        )
        clipPlayer.setSource(video.uri)
        initClipTimelineFromJob(job, resetHistory = true)
        job.clips.firstOrNull()?.let {
            clipPlayer.setClipBounds(it.startMs, it.endMs)
        }
        _currentStep.value = WizardStep.CUT
    }

    fun selectVideo(video: DeviceVideo) {
        _isHomeOpen.value = false
        _selectedImportVideo.value = video
        openSelectedVideoInEditor()
    }

    fun selectUri(uri: Uri, name: String, durationMs: Long) {
        _isHomeOpen.value = false
        viewModelScope.launch {
            val video = videoRepository.resolveVideoMetadata(uri).copy(
                title = name.ifBlank { "Imported Video" },
                durationMs = if (durationMs > 0) durationMs else 60_000L
            )
            _selectedImportVideo.value = video
            openSelectedVideoInEditor()
        }
    }

    fun goToStep(step: WizardStep) {
        val prevStep = _currentStep.value
        _currentStep.value = step
        currentJob.value?.let { job ->
            jobRepository.updateJob(job.copy(currentStepId = step.id))
        }

        if (prevStep == WizardStep.LAYOUT && step != WizardStep.LAYOUT) {
            _layoutGestureHudActive.value = false
        }

        // Release full-length Cut thumbnails, waveform data, and timeline decoder immediately on leaving Cut step
        if (prevStep == WizardStep.CUT && step != WizardStep.CUT) {
            releaseClipTimelineResources()
        }

        // Configure playback bounds based on step — all steps after Cut work strictly on the selected clip range
        when (step) {
            WizardStep.IMPORT -> {
                clipPlayer.pause()
            }
            WizardStep.CUT -> {
                val job = currentJob.value
                if (job != null) {
                    initClipTimelineFromJob(job, resetHistory = false)
                }
                val activeClip = job?.clips?.find { it.id == job.activeClipId } ?: job?.clips?.firstOrNull()
                if (activeClip != null) {
                    clipPlayer.setClipBounds(activeClip.startMs, activeClip.endMs, loop = false)
                    clipPlayer.seekTo(activeClip.startMs)
                }
            }
            WizardStep.CAPTIONS,
            WizardStep.LAYOUT,
            WizardStep.EXPORT -> {
                val job = currentJob.value
                val activeClip = job?.clips?.find { it.id == job.activeClipId } ?: job?.clips?.firstOrNull()
                if (activeClip != null) {
                    clipPlayer.setClipBounds(activeClip.startMs, activeClip.endMs, loop = true)
                    clipPlayer.seekTo(activeClip.startMs)
                } else {
                    clipPlayer.clearClipBounds()
                }
                applyCurrentLayoutEffect()
            }
        }

        val leftClipAfterBoundsChange = prevStep == WizardStep.CUT && step != WizardStep.CUT && clipRangeDirtyInClipStep
        if (leftClipAfterBoundsChange) {
            clipRangeDirtyInClipStep = false
        }
        if (step == WizardStep.CAPTIONS || leftClipAfterBoundsChange) {
            autoGenerateCaptionsIfNeeded(forceRestart = leftClipAfterBoundsChange)
        }
    }

    fun nextStep() {
        val currentIndex = wizardSteps.indexOf(_currentStep.value)
        if (currentIndex < wizardSteps.lastIndex) {
            goToStep(wizardSteps[currentIndex + 1])
        }
    }

    fun prevStep() {
        val currentIndex = wizardSteps.indexOf(_currentStep.value)
        if (currentIndex > 0) {
            goToStep(wizardSteps[currentIndex - 1])
        }
    }

    fun setActiveClip(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        jobRepository.updateJob(job.copy(activeClipId = clipId))
        refreshTranscriptUndoRedoFlags(clipId)
        val loopClip = _currentStep.value != WizardStep.IMPORT && _currentStep.value != WizardStep.CUT
        clipPlayer.setClipBounds(
            clip.startMs,
            clip.endMs,
            loop = loopClip
        )
        clipPlayer.seekTo(clip.startMs)
        val effAudio = clip.audioOverride ?: job.settings.audioSettings
        clipPlayer.setAudioPreview(effAudio.volumePct, effAudio.muted)
        if (loopClip) {
            applyCurrentLayoutEffect()
        }
    }

    fun updateActiveClipBounds(startMs: Long, endMs: Long) {
        val job = currentJob.value ?: return
        val activeClipId = job.activeClipId.ifBlank { job.clips.firstOrNull()?.id ?: return }
        val maxDuration = job.sourceDurationMs.coerceAtLeast(1000L)

        val clampedStart = startMs.coerceIn(0L, maxDuration - 100L)
        val clampedEnd = endMs.coerceIn(clampedStart + 100L, maxDuration)

        val currentTarget = job.clips.find { it.id == activeClipId }
        val boundsChanged = currentTarget != null &&
            (currentTarget.startMs != clampedStart || currentTarget.endMs != clampedEnd)

        // Shift words cleanly and enforce no mid-word cut at trim boundaries.
        // Clear transcript hash when auto-transcribed so bounds changes stay in sync.
        val updatedClips = job.clips.map {
            if (it.id == activeClipId) {
                val remapped = if (it.words.isNotEmpty() && boundsChanged) {
                    SentenceSnapper.remapWordsForNewBounds(
                        words = it.words,
                        oldStartMs = it.startMs,
                        newStartMs = clampedStart,
                        newEndMs = clampedEnd
                    )
                } else {
                    it.words
                }
                it.copy(
                    startMs = clampedStart,
                    endMs = clampedEnd,
                    words = remapped,
                    transcriptHash = if (it.hasManualTranscriptEdits) it.transcriptHash else null,
                    sourceHash = null
                )
            } else {
                it
            }
        }

        jobRepository.updateJob(job.copy(clips = updatedClips))
        clipPlayer.setClipBounds(clampedStart, clampedEnd)

        if (boundsChanged) {
            val wasRunning = autoTranscriptionJob?.isActive == true
            cancelActiveTranscription(clearError = true)
            if (_currentStep.value == WizardStep.CUT) {
                clipRangeDirtyInClipStep = true
            } else if (wasRunning || _currentStep.value != WizardStep.IMPORT) {
                autoGenerateCaptionsIfNeeded(forceRestart = true)
            }
        }
    }

    fun initClipTimelineFromJob(job: Job, resetHistory: Boolean = false) {
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return
        val totalDur = maxOf(job.sourceDurationMs, clipPlayer.durationMs.value, activeClip.endMs).coerceAtLeast(1_000L)
        val key = "${job.id}|${activeClip.id}|${job.sourceUri}"
        if (!resetHistory && clipTimelineLoadedKey == key && _clipSegments.value.isNotEmpty()) {
            // Keep existing multi-segment split state while on Clip step, or sync if single segment changed externally
            if (_clipSegments.value.size == 1) {
                val cur = _clipSegments.value.first()
                if (cur.startMs != activeClip.startMs || cur.endMs != activeClip.endMs) {
                    val synced = ClipTimelineMath.initialSegments(activeClip.startMs, activeClip.endMs, totalDur)
                    _clipSegments.value = synced
                    _selectedClipSegmentId.value = synced.first().id
                    updateClipContinueState(synced)
                }
            }
            return
        }

        clipTimelineLoadedKey = key
        clipTimelineUndoStack.clear()
        clipTimelineNextSegSeq = 1
        val initial = ClipTimelineMath.initialSegments(activeClip.startMs, activeClip.endMs, totalDur)
        _clipSegments.value = initial
        _selectedClipSegmentId.value = initial.firstOrNull()?.id
        _canUndoClipTimeline.value = false
        updateClipContinueState(initial)
    }

    private fun updateClipContinueState(segments: List<TimelineSegment>) {
        val valid = ClipTimelineMath.isSingleValidSegment(segments)
        _canContinueFromClip.value = valid
        _clipContinueLengthMs.value = if (valid) segments.first().durationMs else 0L
        val selected = segments.find { it.id == _selectedClipSegmentId.value } ?: segments.firstOrNull()
        if (selected != null) {
            clipPlayer.setClipBounds(selected.startMs, selected.endMs, loop = false)
        }
    }

    private fun pushClipTimelineUndo() {
        if (clipTimelineUndoStack.size >= 50) {
            clipTimelineUndoStack.removeFirst()
        }
        clipTimelineUndoStack.addLast(
            ClipTimelineSnapshot(
                segments = _clipSegments.value,
                selectedSegmentId = _selectedClipSegmentId.value,
                playheadMs = clipPlayer.currentPositionMs.value
            )
        )
        _canUndoClipTimeline.value = clipTimelineUndoStack.isNotEmpty()
    }

    fun selectClipSegment(segmentId: String) {
        val seg = _clipSegments.value.find { it.id == segmentId } ?: return
        _selectedClipSegmentId.value = segmentId
        clipPlayer.setClipBounds(seg.startMs, seg.endMs, loop = false)
    }

    fun splitClipAtPlayhead(playheadMs: Long = clipPlayer.currentPositionMs.value) {
        val current = _clipSegments.value
        val newId = "seg_${clipTimelineNextSegSeq++}"
        val (updated, selectedRightId) = ClipTimelineMath.splitAt(current, playheadMs, newId)
        if (selectedRightId == null) return
        pushClipTimelineUndo()
        _clipSegments.value = updated
        _selectedClipSegmentId.value = selectedRightId
        updateClipContinueState(updated)
    }

    fun deleteSelectedClipSegment() {
        val current = _clipSegments.value
        val selectedId = _selectedClipSegmentId.value
        val (updated, nextSelectedId) = ClipTimelineMath.deleteSegment(current, selectedId)
        if (updated.size == current.size) return
        pushClipTimelineUndo()
        _clipSegments.value = updated
        _selectedClipSegmentId.value = nextSelectedId
        updateClipContinueState(updated)
        if (updated.size == 1) {
            val only = updated.first()
            updateActiveClipBounds(only.startMs, only.endMs)
        }
    }

    /**
     * Keeps only the currently selected segment and discards everything outside its bounds.
     */
    fun trimOutsideSelectedSegment() {
        val current = _clipSegments.value
        val target = current.find { it.id == _selectedClipSegmentId.value } ?: current.firstOrNull() ?: return
        if (current.size > 1) {
            pushClipTimelineUndo()
            val kept = listOf(target)
            _clipSegments.value = kept
            _selectedClipSegmentId.value = target.id
            updateClipContinueState(kept)
        }
        updateActiveClipBounds(target.startMs, target.endMs)
        clipPlayer.seekTo(target.startMs)
    }

    /**
     * Parses pasted `mm:ss-mm:ss` timestamp lines into project clips.
     */
    fun applyPastedClipRanges(rawText: String): PasteClipParseResult {
        val job = currentJob.value ?: return PasteClipParseResult(emptyList(), listOf("No project loaded."))
        val totalDur = maxOf(job.sourceDurationMs, clipPlayer.durationMs.value, 1_000L)
        val parsed = PasteClipRangesParser.parse(rawText, totalDur)
        if (parsed.ranges.isEmpty() || parsed.errors.isNotEmpty()) {
            return parsed
        }
        cancelActiveTranscription(clearError = true)
        clearAllTranscriptUndoRedo()
        val newClips = parsed.ranges.mapIndexed { idx, r ->
            Clip(
                id = UUID.randomUUID().toString(),
                title = r.label ?: "Clip ${idx + 1}",
                startMs = r.startMs,
                endMs = r.endMs
            )
        }
        val firstClip = newClips.first()
        val updatedJob = job.copy(
            clips = newClips,
            activeClipId = firstClip.id
        )
        jobRepository.updateJobAndPersistImmediately(updatedJob)
        initClipTimelineFromJob(updatedJob, resetHistory = true)
        clipRangeDirtyInClipStep = true
        clipPlayer.setClipBounds(firstClip.startMs, firstClip.endMs, loop = false)
        clipPlayer.seekTo(firstClip.startMs)
        _paritySavedMessage.value = "Created ${newClips.size} clip${if (newClips.size == 1) "" else "s"} from pasted ranges"
        return parsed
    }

    fun beginClipSegmentTrim() {
        pushClipTimelineUndo()
    }

    fun trimSelectedClipSegment(newStartMs: Long? = null, newEndMs: Long? = null) {
        val job = currentJob.value ?: return
        val selectedId = _selectedClipSegmentId.value ?: return
        val totalDur = maxOf(job.sourceDurationMs, clipPlayer.durationMs.value).coerceAtLeast(1_000L)
        var updated = _clipSegments.value
        if (newStartMs != null) {
            updated = ClipTimelineMath.trimSegmentStart(updated, selectedId, newStartMs, totalDur)
        }
        if (newEndMs != null) {
            updated = ClipTimelineMath.trimSegmentEnd(updated, selectedId, newEndMs, totalDur)
        }
        if (updated == _clipSegments.value) return
        _clipSegments.value = updated
        updateClipContinueState(updated)
        if (updated.size == 1) {
            val only = updated.first()
            updateActiveClipBounds(only.startMs, only.endMs)
        }
    }

    fun setClipSegmentEdgeTime(isStartEdge: Boolean, newTimeMs: Long) {
        pushClipTimelineUndo()
        if (isStartEdge) {
            trimSelectedClipSegment(newStartMs = newTimeMs)
        } else {
            trimSelectedClipSegment(newEndMs = newTimeMs)
        }
        clipPlayer.seekTo(newTimeMs)
    }

    fun undoClipTimelineEdit() {
        if (clipTimelineUndoStack.isEmpty()) return
        val prev = clipTimelineUndoStack.removeLast()
        _canUndoClipTimeline.value = clipTimelineUndoStack.isNotEmpty()
        _clipSegments.value = prev.segments
        _selectedClipSegmentId.value = prev.selectedSegmentId
        updateClipContinueState(prev.segments)
        if (prev.segments.size == 1) {
            val only = prev.segments.first()
            updateActiveClipBounds(only.startMs, only.endMs)
        }
        clipPlayer.seekTo(prev.playheadMs)
    }

    fun releaseClipTimelineResources() {
        waveformJob?.cancel()
        waveformJob = null
        lastWaveformSourceKey = null
        _waveformState.value = WaveformUiState.Idle
        thumbnailRepository.clearTimelineCache()
    }

    fun renameClip(clipId: String, newTitle: String) {
        val job = currentJob.value ?: return
        val updated = job.clips.map {
            if (it.id == clipId) it.copy(title = newTitle.ifBlank { it.title }) else it
        }
        jobRepository.updateJob(job.copy(clips = updated))
    }

    fun duplicateClip(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val newId = "clip_${UUID.randomUUID().toString().take(6)}"
        val dup = clip.copy(id = newId, title = "${clip.title} (Copy)")
        val updated = job.clips + dup
        jobRepository.updateJob(job.copy(clips = updated, activeClipId = newId))
        setActiveClip(newId)
    }

    fun deleteClip(clipId: String) {
        val job = currentJob.value ?: return
        if (job.clips.size <= 1) return
        val updated = job.clips.filter { it.id != clipId }
        val nextActive = updated.first().id
        jobRepository.updateJob(job.copy(clips = updated, activeClipId = nextActive))
        setActiveClip(nextActive)
    }

    // CAPTION & TRANSCRIPTION CONTROLS
    fun updateCaptionSettings(transform: (CaptionSettings) -> CaptionSettings) {
        val job = currentJob.value ?: return
        val updated = transform(job.settings.captionSettings)
        jobRepository.updateJob(
            job.copy(
                settings = job.settings.copy(
                    captionSettings = updated,
                    captionsEnabled = updated.enabled
                )
            )
        )
    }

    fun toggleCaptions(enabled: Boolean) {
        updateCaptionSettings { it.copy(enabled = enabled) }
        if (!enabled) {
            cancelActiveTranscription(clearError = true)
        } else if (_currentStep.value == WizardStep.CAPTIONS) {
            autoGenerateCaptionsIfNeeded()
        }
    }

    fun setCaptionTemplate(templateId: String) {
        val job = currentJob.value ?: return
        val updatedSettings = job.settings.copy(
            captionSettings = job.settings.captionSettings.copy(
                templateId = templateId,
                fontIdOverride = null
            ),
            captionStyleOverrides = clearTemplateStylingOverrides(job.settings.captionStyleOverrides)
        )
        val updatedClips = job.clips.map { clip ->
            clip.copy(
                captionStyleOverrides = clip.captionStyleOverrides?.let { clearTemplateStylingOverrides(it) }
            )
        }
        jobRepository.updateJob(
            job.copy(
                settings = updatedSettings,
                captionStyleOverrides = job.captionStyleOverrides?.let { clearTemplateStylingOverrides(it) },
                clips = updatedClips
            )
        )
    }

    private fun clearTemplateStylingOverrides(o: CaptionStyleOverrides): CaptionStyleOverrides {
        return o.copy(
            fontId = null,
            textCase = null,
            textColor = null,
            highlightColor = null,
            activeWordStyle = null,
            emphasisColor = null,
            outlineColor = null,
            outlineWidth = null,
            outlineOpacity = null,
            shadow = null,
            box = null,
            entryAnimation = null,
            exitAnimation = null,
            wordReveal = null,
            wordEntry = null,
            animationSpeed = null
        )
    }

    fun setDisplayModeOverride(override: DisplayMode?) {
        updateCaptionSettings { it.copy(displayModeOverride = override) }
    }

    fun setCaptionSizeScale(scale: Float) {
        updateCaptionSettings { it.copy(sizeScale = scale.coerceIn(0.7f, 1.5f)) }
    }

    fun setCaptionFont(fontId: String?) {
        updateCaptionSettings { it.copy(fontIdOverride = fontId) }
    }

    fun setCaptionPosition(x: Float, y: Float) {
        val (clampedX, clampedY) = CaptionSafeZones.clampCaptionPosition(x, y)
        updateCaptionSettings {
            it.copy(
                positionX = clampedX,
                positionY = clampedY
            )
        }
    }

    fun resetCaptionPosition() {
        setCaptionPosition(
            CaptionSafeZones.DEFAULT_SAFE_CAPTION_X,
            CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y
        )
    }

    fun setSafeZonesEnabled(enabled: Boolean) {
        updateCaptionSettings { it.copy(safeZonesEnabled = enabled) }
    }

    fun setShowPunctuation(enabled: Boolean) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val applyAll = job.studioApplyToAllClips || activeClip == null
        val updatedSettings = if (applyAll) {
            job.settings.copy(
                captionSettings = job.settings.captionSettings.copy(showPunctuation = enabled),
                captionStyleOverrides = job.settings.captionStyleOverrides.copy(showPunctuation = null)
            )
        } else {
            job.settings
        }
        val updatedClips = if (applyAll) {
            job.clips.map { clip ->
                clip.copy(
                    captionStyleOverrides = clip.captionStyleOverrides?.copy(showPunctuation = null),
                    renderedSettingsHash = null
                )
            }
        } else {
            job.clips.map { clip ->
                if (clip.id == activeClip?.id) {
                    val baseOverrides = clip.captionStyleOverrides ?: job.captionStyleOverrides ?: job.settings.captionStyleOverrides
                    clip.copy(
                        captionStyleOverrides = baseOverrides.copy(showPunctuation = enabled),
                        renderedSettingsHash = null
                    )
                } else {
                    clip
                }
            }
        }
        jobRepository.updateJobAndPersistImmediately(
            job.copy(
                settings = updatedSettings,
                captionStyleOverrides = if (applyAll) job.captionStyleOverrides?.copy(showPunctuation = null) else job.captionStyleOverrides,
                clips = updatedClips
            )
        )
    }

    fun setAutoContrast(enabled: Boolean) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val applyAll = job.studioApplyToAllClips || activeClip == null
        val updatedSettings = if (applyAll) {
            job.settings.copy(
                captionSettings = job.settings.captionSettings.copy(autoContrast = enabled),
                captionStyleOverrides = job.settings.captionStyleOverrides.copy(autoContrast = null)
            )
        } else {
            job.settings
        }
        val updatedClips = if (applyAll) {
            job.clips.map { clip ->
                clip.copy(
                    captionStyleOverrides = clip.captionStyleOverrides?.copy(autoContrast = null),
                    renderedSettingsHash = null
                )
            }
        } else {
            job.clips.map { clip ->
                if (clip.id == activeClip?.id) {
                    val baseOverrides = clip.captionStyleOverrides ?: job.captionStyleOverrides ?: job.settings.captionStyleOverrides
                    clip.copy(
                        captionStyleOverrides = baseOverrides.copy(autoContrast = enabled),
                        renderedSettingsHash = null
                    )
                } else {
                    clip
                }
            }
        }
        jobRepository.updateJobAndPersistImmediately(
            job.copy(
                settings = updatedSettings,
                captionStyleOverrides = if (applyAll) job.captionStyleOverrides?.copy(autoContrast = null) else job.captionStyleOverrides,
                clips = updatedClips
            )
        )
    }

    fun setCaptionSyncMs(syncMs: Long) {
        updateCaptionSettings { it.copy(syncMs = syncMs.coerceIn(-300L, 300L)) }
    }

    fun resetCaptionSync() {
        setCaptionSyncMs(0L)
    }

    fun setCustomWords(words: String) {
        val job = currentJob.value ?: return
        if (job.settings.customWords == words) return
        val wasRunning = autoTranscriptionJob?.isActive == true
        if (wasRunning) {
            cancelActiveTranscription(clearError = true)
        }
        val newSettings = job.settings.copy(customWords = words)
        val correctedClips = job.clips.map { clip ->
            if (clip.words.isEmpty()) {
                clip
            } else {
                val updatedWords = CustomWordCorrector.applyToWords(clip.words, words)
                val updatedHash = if (clip.transcriptHash != null) {
                    JobDependencyMap.computeTranscriptHash(job.sourceUri, clip, newSettings)
                } else {
                    null
                }
                clip.copy(
                    words = updatedWords,
                    transcriptHash = updatedHash,
                    renderedSettingsHash = null
                )
            }
        }
        jobRepository.updateJobAndPersistImmediately(
            job.copy(settings = newSettings, clips = correctedClips)
        )
        if (wasRunning) {
            autoGenerateCaptionsIfNeeded(forceRestart = true)
        }
    }

    fun setCaptionLanguageCode(languageCode: String) {
        val job = currentJob.value ?: return
        val normalized = TranscriptionLanguages.normalizeCode(languageCode)
        if (job.settings.captionSettings.languageCode == normalized) return
        val wasRunning = autoTranscriptionJob?.isActive == true
        if (wasRunning) {
            cancelActiveTranscription(clearError = true)
        }
        val newSettings = job.settings.copy(
            captionSettings = job.settings.captionSettings.copy(languageCode = normalized)
        )
        jobRepository.updateJobAndPersistImmediately(job.copy(settings = newSettings))
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val hasProtectedEdits = activeClip?.hasManualTranscriptEdits == true && activeClip.words.isNotEmpty()
        if (!hasProtectedEdits && (_currentStep.value == WizardStep.CAPTIONS || wasRunning)) {
            autoGenerateCaptionsIfNeeded(forceRestart = true)
        }
    }

    fun setCensorProfanity(enabled: Boolean) {
        val job = currentJob.value ?: return
        if (job.settings.captionSettings.censorProfanity == enabled) return
        val newSettings = job.settings.copy(
            captionSettings = job.settings.captionSettings.copy(censorProfanity = enabled),
            captionsEnabled = job.settings.captionSettings.enabled
        )
        jobRepository.updateJobAndPersistImmediately(job.copy(settings = newSettings))
    }

    fun setWordsPerCaption(count: Int) {
        val clamped = count.coerceIn(1, 6)
        val job = currentJob.value ?: return
        val newCaptionSettings = job.settings.captionSettings.copy(wordsPerCaption = clamped)
        val newOverrides = job.settings.captionStyleOverrides.copy(maxWordsPerGroup = null)
        val updatedJob = job.copy(
            settings = job.settings.copy(
                captionSettings = newCaptionSettings,
                captionStyleOverrides = newOverrides
            ),
            captionStyleOverrides = job.captionStyleOverrides?.copy(maxWordsPerGroup = null),
            clips = job.clips.map { clip ->
                clip.copy(
                    captionStyleOverrides = clip.captionStyleOverrides?.copy(maxWordsPerGroup = null),
                    renderedSettingsHash = null
                )
            }
        )
        jobRepository.updateJobAndPersistImmediately(updatedJob)
    }

    fun setTranscriptionMode(mode: TranscriptionMode) {
        val prevMode = currentJob.value?.settings?.captionSettings?.mode
        val wasRunning = autoTranscriptionJob?.isActive == true
        if (prevMode != mode && wasRunning) {
            cancelActiveTranscription(clearError = true)
        } else if (prevMode != mode && _clipTranscriptionState.value is ClipTranscriptionState.Error) {
            _clipTranscriptionState.value = ClipTranscriptionState.Idle
        }
        updateCaptionSettings { it.copy(mode = mode) }
        if (prevMode != mode && (_currentStep.value != WizardStep.CUT && _currentStep.value != WizardStep.IMPORT || wasRunning)) {
            autoGenerateCaptionsIfNeeded(forceRestart = true)
        }
    }

    fun setAllowMobileData(allowed: Boolean) {
        updateCaptionSettings { it.copy(allowMobileData = allowed) }
    }

    private fun currentAllowMobileData(): Boolean {
        return currentJob.value?.settings?.captionSettings?.allowMobileData ?: true
    }

    fun startMicDictation(appendToCustomWords: Boolean = true) {
        val allowMobileData = currentAllowMobileData()
        val networkBlockReason = networkMonitor.checkOnlineAllowed(
            allowMobileData = allowMobileData,
            actionLabel = "microphone speech recognition"
        )
        if (networkBlockReason != null) {
            _micDictationState.value = MicDictationState.Error(
                message = networkBlockReason,
                isOfflineError = !networkMonitor.isOnline() || networkMonitor.isCellular()
            )
            return
        }

        micDictationJob?.cancel()
        micDictationJob = viewModelScope.launch {
            try {
                _micDictationState.value = MicDictationState.Listening("Listening... tap Stop to transcribe online")
                val pcm = micAudioRecorder.recordUntilStopped()

                val postRecordBlock = networkMonitor.checkOnlineAllowed(
                    allowMobileData = currentAllowMobileData(),
                    actionLabel = "online microphone processing"
                )
                if (postRecordBlock != null) {
                    _micDictationState.value = MicDictationState.Error(
                        message = postRecordBlock,
                        isOfflineError = true
                    )
                    return@launch
                }

                _micDictationState.value = MicDictationState.ProcessingOnline
                val dictated = cloudTranscriptionProvider.transcribeMicDictation(
                    pcm16kMono = pcm,
                    allowMobileData = currentAllowMobileData(),
                    asCustomVocabularyList = appendToCustomWords
                )
                if (appendToCustomWords && dictated.isNotBlank()) {
                    val existing = currentJob.value?.settings?.customWords.orEmpty().trim()
                    val merged = when {
                        existing.isBlank() -> dictated
                        existing.endsWith(",") -> "$existing $dictated"
                        else -> "$existing, $dictated"
                    }
                    setCustomWords(merged)
                }
                _micDictationState.value = MicDictationState.Success(dictated)
            } catch (ce: CancellationException) {
                _micDictationState.value = MicDictationState.Idle
                throw ce
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Microphone recognition failed."
                AppErrorReporter.report("MainViewModel", e, msg)
                _micDictationState.value = MicDictationState.Error(
                    message = msg,
                    isOfflineError = !networkMonitor.isOnline()
                )
            }
        }
    }

    fun stopMicDictation() {
        micAudioRecorder.stopRecording()
    }

    fun dismissMicDictationStatus() {
        _micDictationState.value = MicDictationState.Idle
    }

    private suspend fun transcribeClipRangeDetailed(
        job: Job,
        paddedStart: Long,
        paddedEnd: Long,
        onProgressUpdate: (TranscriptionProgressUpdate) -> Unit
    ): TranscriptionResult {
        val cs = job.settings.captionSettings
        return if (cs.mode == TranscriptionMode.ONLINE_CLOUD) {
            val result = cloudTranscriptionProvider.transcribeOnlineDetailed(
                clipAudioRange = ClipAudioRange(job.sourceUri, paddedStart, paddedEnd),
                customWords = job.settings.customWords,
                allowMobileData = cs.allowMobileData,
                languageCode = cs.languageCode,
                onProgressUpdate = onProgressUpdate
            )
            _transcriptionDiagnostics.value = cloudTranscriptionProvider.lastDiagnostics
            result
        } else {
            val result = whisperProvider.transcribeDetailed(
                clipAudioRange = ClipAudioRange(job.sourceUri, paddedStart, paddedEnd),
                languageCode = cs.languageCode,
                customWords = job.settings.customWords,
                onProgressUpdate = onProgressUpdate
            )
            _transcriptionDiagnostics.value = whisperProvider.lastDiagnostics
            result
        }
    }

    fun requestTranscriptionChooser(action: PendingTranscriptionAction, clipId: String? = null) {
        _pendingTranscriptionRequest.value = PendingTranscriptionRequest(action = action, clipId = clipId)
    }

    fun dismissPendingTranscription() {
        _pendingTranscriptionRequest.value = null
    }

    fun clearClipTranscriptionError() {
        if (_clipTranscriptionState.value is ClipTranscriptionState.Error) {
            _clipTranscriptionState.value = ClipTranscriptionState.Idle
        }
    }

    fun confirmPendingTranscription() {
        val req = _pendingTranscriptionRequest.value ?: return
        _pendingTranscriptionRequest.value = null
        when (req.action) {
            PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP -> {
                transcribeClipById(req.clipId, clearTranscriptHash = true)
            }
        }
    }

    private fun isModelReadyForAutoTranscription(job: Job): Boolean {
        return when (job.settings.captionSettings.mode) {
            TranscriptionMode.ONLINE_CLOUD -> true
            TranscriptionMode.ON_DEVICE_WHISPER ->
                whisperModelManager.isModelDownloaded(job.settings.captionSettings.quality)
        }
    }

    private fun clipNeedsTranscription(job: Job, clip: Clip): Boolean {
        // Never overwrite manual edits silently during automatic caption checks.
        if (clip.hasManualTranscriptEdits && clip.words.isNotEmpty()) return false
        val expectedTranscriptHash = JobDependencyMap.computeTranscriptHash(job.sourceUri, clip, job.settings)
        val expectedSourceHash = JobDependencyMap.computeSourceHash(job.sourceUri, clip)
        return clip.transcriptHash != expectedTranscriptHash || clip.sourceHash != expectedSourceHash
    }

    private fun buildSuccessStateForJob(job: Job): ClipTranscriptionState.Success {
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val activeWords = activeClip?.words?.count { !it.outsideClip } ?: 0
        val totalWords = job.clips.sumOf { c -> c.words.count { !it.outsideClip } }
        val detectedLang = activeClip?.detectedLanguageCode
        val langConf = activeClip?.detectedLanguageConfidence
        val autoMode = TranscriptionLanguages.normalizeCode(job.settings.captionSettings.languageCode) == TranscriptionLanguages.AUTO_DETECT_CODE
        val lowConf = autoMode &&
            activeWords > 0 &&
            langConf != null &&
            langConf < TranscriptionLanguages.LOW_CONFIDENCE_THRESHOLD
        return ClipTranscriptionState.Success(
            wordCount = activeWords,
            isSpeechEmpty = activeWords == 0,
            totalJobWords = totalWords,
            detectedLanguageCode = detectedLang,
            languageConfidence = langConf,
            lowConfidenceLanguage = lowConf
        )
    }

    fun cancelActiveTranscription(clearError: Boolean = false) {
        transcriptionGenerationId++
        autoTranscriptionJob?.cancel()
        autoTranscriptionJob = null
        activeTranscriptionSignature = null
        _isTranscribingClip.value = false
        if (clearError || _clipTranscriptionState.value is ClipTranscriptionState.Running) {
            _clipTranscriptionState.value = ClipTranscriptionState.Idle
            _transcriptionStatusMessage.value = null
        }
    }

    /**
     * Automatically transcribes all clips in the job whose transcript hash is missing or stale,
     * one clip at a time in the background. Skips clips whose words hash already matches
     * or whose words were manually edited.
     */
    fun autoGenerateCaptionsIfNeeded(forceRestart: Boolean = false) {
        val job = currentJob.value ?: return
        if (!job.settings.captionSettings.enabled) return
        if (!isModelReadyForAutoTranscription(job)) return

        val staleClips = job.clips.filter { clipNeedsTranscription(job, it) }
        if (staleClips.isEmpty()) {
            val success = buildSuccessStateForJob(job)
            _clipTranscriptionState.value = success
            _transcriptionStatusMessage.value = if (success.wordCount == 0 && success.totalJobWords == 0) {
                "No speech detected in this clip"
            } else {
                "Captions ready: ${success.wordCount} words"
            }
            return
        }

        val signature = buildString {
            append(job.id).append('|').append(job.sourceUri)
            append('|').append(job.settings.captionSettings.mode)
            append('|').append(job.settings.captionSettings.quality)
            append('|').append(job.settings.captionSettings.languageCode)
            append('|').append(job.settings.customWords.trim())
            staleClips.forEach { append('|').append(it.id).append(':').append(it.startMs).append('-').append(it.endMs) }
        }

        if (!forceRestart && autoTranscriptionJob?.isActive == true && activeTranscriptionSignature == signature) {
            return
        }

        val genId = ++transcriptionGenerationId
        autoTranscriptionJob?.cancel()
        activeTranscriptionSignature = signature

        val totalToTranscribe = staleClips.size
        autoTranscriptionJob = viewModelScope.launch {
            _isTranscribingClip.value = true
            var allSucceeded = true
            try {
                for (index in staleClips.indices) {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val clip = staleClips[index]
                    val ok = transcribeClipInternal(
                        clipId = clip.id,
                        clipIndex = index + 1,
                        totalClips = totalToTranscribe,
                        genId = genId,
                        clearTranscriptHash = false
                    )
                    if (!ok) {
                        allSucceeded = false
                        break
                    }
                }
                if (allSucceeded && genId == transcriptionGenerationId) {
                    val newestJob = currentJob.value ?: job
                    val success = buildSuccessStateForJob(newestJob)
                    _clipTranscriptionState.value = success
                    _transcriptionStatusMessage.value = if (success.wordCount == 0 && success.totalJobWords == 0) {
                        "No speech detected in this clip"
                    } else {
                        "Captions ready: ${success.wordCount} words"
                    }
                }
            } catch (ce: CancellationException) {
                if (genId == transcriptionGenerationId) {
                    if (_clipTranscriptionState.value is ClipTranscriptionState.Running) {
                        _clipTranscriptionState.value = ClipTranscriptionState.Idle
                    }
                }
                throw ce
            } finally {
                if (genId == transcriptionGenerationId) {
                    _isTranscribingClip.value = false
                    activeTranscriptionSignature = null
                    autoTranscriptionJob = null
                }
                whisProviderReleaseCheck()
            }
        }
    }

    /**
     * Transcribes the active clip right inside the Captions step so the user can preview real words.
     */
    fun generateCaptionsForActiveClip() {
        transcribeClipById(clipId = null, clearTranscriptHash = false)
    }

    fun generateCaptionsForClip(clipId: String?) {
        transcribeClipById(clipId = clipId, clearTranscriptHash = false)
    }

    fun requestRegenerateCaptions(clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetClip = (clipId?.let { id -> job.clips.find { it.id == id } })
            ?: job.clips.find { it.id == job.activeClipId }
            ?: job.clips.firstOrNull()
            ?: return
        if (targetClip.hasManualTranscriptEdits && targetClip.words.isNotEmpty()) {
            _pendingRegenerateConfirmationClipId.value = targetClip.id
            return
        }
        proceedWithRegenerateClip(targetClip.id)
    }

    fun dismissRegenerateWarning() {
        _pendingRegenerateConfirmationClipId.value = null
    }

    fun keepEditsOnRegenerate() {
        _pendingRegenerateConfirmationClipId.value = null
        val job = currentJob.value ?: return
        _clipTranscriptionState.value = buildSuccessStateForJob(job)
    }

    fun confirmOverwriteAndRegenerate() {
        val clipId = _pendingRegenerateConfirmationClipId.value ?: return
        _pendingRegenerateConfirmationClipId.value = null
        val job = currentJob.value ?: return
        val resetClips = job.clips.map {
            if (it.id == clipId) it.copy(hasManualTranscriptEdits = false, transcriptHash = null) else it
        }
        jobRepository.updateJobAndPersistImmediately(job.copy(clips = resetClips))
        proceedWithRegenerateClip(clipId)
    }

    private fun proceedWithRegenerateClip(clipId: String) {
        val latest = currentJob.value ?: return
        if (latest.settings.captionSettings.mode == TranscriptionMode.ON_DEVICE_WHISPER &&
            !whisperModelManager.isModelDownloaded(latest.settings.captionSettings.quality)
        ) {
            requestTranscriptionChooser(
                PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP,
                clipId
            )
            return
        }
        transcribeClipById(clipId = clipId, clearTranscriptHash = true)
    }

    fun retryCaptions() {
        val job = currentJob.value ?: return
        val failedClipId = (_clipTranscriptionState.value as? ClipTranscriptionState.Error)?.clipId
            ?: job.activeClipId.takeIf { it.isNotBlank() }
            ?: job.clips.firstOrNull()?.id

        val targetClip = failedClipId?.let { id -> job.clips.find { it.id == id } }
        if (_clipTranscriptionState.value !is ClipTranscriptionState.Error &&
            targetClip?.hasManualTranscriptEdits == true &&
            targetClip.words.isNotEmpty()
        ) {
            _pendingRegenerateConfirmationClipId.value = targetClip.id
            return
        }

        if (failedClipId != null) {
            val resetClips = job.clips.map {
                if (it.id == failedClipId) it.copy(transcriptHash = null) else it
            }
            jobRepository.updateJob(job.copy(clips = resetClips))
        }
        val latest = currentJob.value ?: job
        if (isModelReadyForAutoTranscription(latest)) {
            _clipTranscriptionState.value = ClipTranscriptionState.Idle
            autoGenerateCaptionsIfNeeded(forceRestart = true)
        } else {
            transcribeClipById(clipId = failedClipId, clearTranscriptHash = true)
        }
    }

    fun transcribeClipById(clipId: String? = null, clearTranscriptHash: Boolean = false) {
        val job = currentJob.value ?: return
        val targetClip = (clipId?.let { id -> job.clips.find { it.id == id } })
            ?: job.clips.find { it.id == job.activeClipId }
            ?: job.clips.firstOrNull()
            ?: return

        if (clearTranscriptHash) {
            val resetClips = job.clips.map {
                if (it.id == targetClip.id) it.copy(transcriptHash = null) else it
            }
            jobRepository.updateJob(job.copy(clips = resetClips))
        }

        val genId = ++transcriptionGenerationId
        autoTranscriptionJob?.cancel()
        activeTranscriptionSignature = "single:${targetClip.id}:${System.nanoTime()}"

        autoTranscriptionJob = viewModelScope.launch {
            _isTranscribingClip.value = true
            try {
                val ok = transcribeClipInternal(
                    clipId = targetClip.id,
                    clipIndex = 1,
                    totalClips = 1,
                    genId = genId,
                    clearTranscriptHash = clearTranscriptHash
                )
                if (ok && genId == transcriptionGenerationId) {
                    val newestJob = currentJob.value ?: job
                    val success = buildSuccessStateForJob(newestJob)
                    _clipTranscriptionState.value = success
                    _transcriptionStatusMessage.value = if (success.wordCount == 0 && success.totalJobWords == 0) {
                        "No speech detected in this clip"
                    } else {
                        "Captions ready: ${success.wordCount} words"
                    }
                }
            } catch (ce: CancellationException) {
                if (genId == transcriptionGenerationId) {
                    if (_clipTranscriptionState.value is ClipTranscriptionState.Running) {
                        _clipTranscriptionState.value = ClipTranscriptionState.Idle
                    }
                }
                throw ce
            } finally {
                if (genId == transcriptionGenerationId) {
                    _isTranscribingClip.value = false
                    activeTranscriptionSignature = null
                    autoTranscriptionJob = null
                }
                whisProviderReleaseCheck()
            }
        }
    }

    private suspend fun transcribeClipInternal(
        clipId: String,
        clipIndex: Int,
        totalClips: Int,
        genId: Long,
        clearTranscriptHash: Boolean
    ): Boolean {
        val latestJob = currentJob.value ?: return false
        val freshClip = latestJob.clips.find { it.id == clipId } ?: return false

        val expectedTranscriptHash = JobDependencyMap.computeTranscriptHash(latestJob.sourceUri, freshClip, latestJob.settings)
        val expectedSourceHash = JobDependencyMap.computeSourceHash(latestJob.sourceUri, freshClip)

        if (!clearTranscriptHash && freshClip.transcriptHash == expectedTranscriptHash && freshClip.sourceHash == expectedSourceHash) {
            return true
        }

        val activeMode = latestJob.settings.captionSettings.mode
        val langTag = if (latestJob.settings.captionSettings.languageCode == TranscriptionLanguages.AUTO_DETECT_CODE) {
            "Auto"
        } else {
            TranscriptionLanguages.displayNameFor(latestJob.settings.captionSettings.languageCode)
        }
        val modeLabel = if (activeMode == TranscriptionMode.ONLINE_CLOUD) {
            "Online (${networkMonitor.currentStatus().label}) • $langTag"
        } else {
            "On-device (${whisperModelManager.selectedModelId.value}) • $langTag"
        }

        val startedAtMs = System.currentTimeMillis()
        var lastProgressAtMs = startedAtMs
        var lastProgressVal = -1f
        var latestPartialWords: List<Word> = emptyList()
        val paddedStart = (freshClip.startMs - SentenceSnapper.PADDING_MS).coerceAtLeast(0L)
        val rawPaddedEnd = freshClip.endMs + SentenceSnapper.PADDING_MS
        val paddedEnd = if (latestJob.sourceDurationMs > 0L) rawPaddedEnd.coerceAtMost(latestJob.sourceDurationMs) else rawPaddedEnd
        val totalAudioSec = ((paddedEnd - paddedStart) / 1000f).coerceAtLeast(0.1f)

        if (genId == transcriptionGenerationId) {
            _transcriptionProgress.value = 0f
            _clipTranscriptionState.value = ClipTranscriptionState.Running(
                progress = 0f,
                modeLabel = modeLabel,
                clipIndex = clipIndex,
                totalClips = totalClips,
                clipId = freshClip.id,
                stage = TranscriptionStage.EXTRACT_AUDIO,
                stageLabel = TranscriptionStage.EXTRACT_AUDIO.label,
                transcribedAudioSec = 0f,
                totalAudioSec = totalAudioSec,
                isGranular = true,
                startedAtMs = startedAtMs,
                lastProgressAtMs = lastProgressAtMs,
                partialWords = emptyList()
            )
            _transcriptionStatusMessage.value = "Extracting audio... 0%"
        }

        return try {
            val result = transcribeClipRangeDetailed(
                job = latestJob,
                paddedStart = paddedStart,
                paddedEnd = paddedEnd,
                onProgressUpdate = { update ->
                    if (genId == transcriptionGenerationId) {
                        val clamped = update.overallProgress.coerceIn(0f, 1f)
                        val now = System.currentTimeMillis()
                        if (kotlin.math.abs(clamped - lastProgressVal) >= 0.005f || update.partialWords != null) {
                            lastProgressAtMs = now
                            lastProgressVal = clamped
                        }
                        if (update.partialWords != null) {
                            val taggedPartial = SentenceSnapper.tagWordsForClipBounds(
                                wordsRelativeToPaddedStart = update.partialWords,
                                paddedStartMs = paddedStart,
                                clipStartMs = freshClip.startMs,
                                clipEndMs = freshClip.endMs
                            )
                            latestPartialWords = taggedPartial
                            val partialJob = currentJob.value
                            if (partialJob != null && partialJob.id == latestJob.id) {
                                val updatedClips = partialJob.clips.map { c ->
                                    if (c.id == freshClip.id && !c.hasManualTranscriptEdits) {
                                        c.copy(words = taggedPartial)
                                    } else {
                                        c
                                    }
                                }
                                jobRepository.updateJobAndPersistImmediately(partialJob.copy(clips = updatedClips))
                            }
                        }
                        _transcriptionProgress.value = clamped
                        _clipTranscriptionState.value = ClipTranscriptionState.Running(
                            progress = clamped,
                            modeLabel = modeLabel,
                            clipIndex = clipIndex,
                            totalClips = totalClips,
                            clipId = freshClip.id,
                            stage = update.stage,
                            stageLabel = update.stage.label,
                            transcribedAudioSec = update.transcribedAudioSec,
                            totalAudioSec = if (update.totalAudioSec > 0f) update.totalAudioSec else totalAudioSec,
                            isGranular = update.isGranular,
                            startedAtMs = startedAtMs,
                            lastProgressAtMs = lastProgressAtMs,
                            partialWords = latestPartialWords
                        )
                        _transcriptionStatusMessage.value =
                            "${update.stage.label} ${(clamped * 100f).toInt()}% (clip $clipIndex of $totalClips)"
                    }
                }
            )

            kotlin.coroutines.coroutineContext.ensureActive()
            if (genId != transcriptionGenerationId) return false

            val words = SentenceSnapper.tagWordsForClipBounds(
                wordsRelativeToPaddedStart = result.words,
                paddedStartMs = paddedStart,
                clipStartMs = freshClip.startMs,
                clipEndMs = freshClip.endMs
            )

            val newestJob = currentJob.value ?: latestJob
            if (newestJob.id != latestJob.id) return false

            val updatedClips = newestJob.clips.map {
                if (it.id == freshClip.id) {
                    val suggestedTitle = if (it.hookTitle.text.isBlank()) HookTitleSuggester.suggest(words) else it.hookTitle.text
                    it.copy(
                        words = words,
                        sourceHash = expectedSourceHash,
                        transcriptHash = expectedTranscriptHash,
                        hasManualTranscriptEdits = false,
                        detectedLanguageCode = result.detectedLanguageCode,
                        detectedLanguageConfidence = result.languageConfidence,
                        hookTitle = it.hookTitle.copy(text = suggestedTitle)
                    )
                } else it
            }
            jobRepository.updateJobAndPersistImmediately(newestJob.copy(clips = updatedClips))
            refreshTranscriptUndoRedoFlags(freshClip.id)
            applyCurrentLayoutEffect()
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val errMsg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Transcription failed"
            AppErrorReporter.report("MainViewModel", e, errMsg)
            if (genId == transcriptionGenerationId) {
                _transcriptionStatusMessage.value = "Transcription error: $errMsg"
                _clipTranscriptionState.value = ClipTranscriptionState.Error(
                    message = errMsg,
                    attemptedMode = activeMode,
                    clipId = freshClip.id
                )
            }
            false
        }
    }

    private fun computeClipTranscriptHash(sourceUri: String, startMs: Long, endMs: Long): String {
        val job = currentJob.value
        val dummyClip = Clip(id = "hash", title = "", startMs = startMs, endMs = endMs)
        return if (job != null) {
            JobDependencyMap.computeTranscriptHash(sourceUri, dummyClip, job.settings)
        } else {
            "$sourceUri-$startMs-$endMs-${whisperModelManager.selectedModelId.value}"
        }
    }

    fun reTranscribeActiveClip() {
        requestRegenerateCaptions(clipId = null)
    }

    // -------------------------------------------------------------------------
    // TRANSCRIPT MANUAL EDITS, PROFANITY OVERRIDE, CUSTOM SPELLING & UNDO/REDO
    // -------------------------------------------------------------------------

    private fun clearAllTranscriptUndoRedo() {
        transcriptUndoByClip.clear()
        transcriptRedoByClip.clear()
        _canUndoTranscript.value = false
        _canRedoTranscript.value = false
    }

    private fun refreshTranscriptUndoRedoFlags(clipId: String?) {
        val targetId = clipId ?: currentJob.value?.activeClipId
        _canUndoTranscript.value = targetId != null && !transcriptUndoByClip[targetId].isNullOrEmpty()
        _canRedoTranscript.value = targetId != null && !transcriptRedoByClip[targetId].isNullOrEmpty()
    }

    private fun mutateClipWordsWithUndo(
        clipId: String,
        markManual: Boolean = true,
        transform: (List<Word>) -> List<Word>
    ) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return

        val undoStack = transcriptUndoByClip.getOrPut(clipId) { ArrayDeque() }
        if (undoStack.size >= 50) undoStack.removeFirst()
        undoStack.addLast(
            TranscriptEditSnapshot(
                words = clip.words,
                hasManualEdits = clip.hasManualTranscriptEdits
            )
        )
        transcriptRedoByClip[clipId]?.clear()

        val updatedWords = transform(clip.words)
        val expectedHash = clip.transcriptHash ?: JobDependencyMap.computeTranscriptHash(job.sourceUri, clip, job.settings)
        val updatedClips = job.clips.map { c ->
            if (c.id == clipId) {
                c.copy(
                    words = updatedWords,
                    hasManualTranscriptEdits = markManual || c.hasManualTranscriptEdits,
                    transcriptHash = expectedHash,
                    renderedSettingsHash = null
                )
            } else c
        }
        val updatedJob = job.copy(clips = updatedClips)
        jobRepository.updateJobAndPersistImmediately(updatedJob)
        refreshTranscriptUndoRedoFlags(clipId)
        if (_clipTranscriptionState.value !is ClipTranscriptionState.Running) {
            _clipTranscriptionState.value = buildSuccessStateForJob(updatedJob)
        }
    }

    fun toggleWordCensor(clipId: String, wordIndex: Int) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val target = clip.words.getOrNull(wordIndex) ?: return
        val currentlyCensored = ProfanityFilter.isWordCensored(target, job.settings.captionSettings.censorProfanity)
        mutateClipWordsWithUndo(clipId) { words ->
            words.mapIndexed { idx, w ->
                if (idx == wordIndex) w.copy(censorOverride = !currentlyCensored) else w
            }
        }
    }

    fun updateWordText(clipId: String, wordIndex: Int, newText: String) {
        val clean = newText.trim()
        if (clean.isBlank()) return
        mutateClipWordsWithUndo(clipId) { words ->
            words.mapIndexed { idx, w ->
                if (idx == wordIndex) w.copy(text = clean) else w
            }
        }
    }

    fun deleteWord(clipId: String, wordIndex: Int) {
        mutateClipWordsWithUndo(clipId) { words ->
            words.filterIndexed { idx, _ -> idx != wordIndex }
        }
    }

    fun mergeWords(clipId: String, index1: Int, index2: Int) {
        mutateClipWordsWithUndo(clipId) { words ->
            val lo = minOf(index1, index2)
            val hi = maxOf(index1, index2)
            val w1 = words.getOrNull(lo) ?: return@mutateClipWordsWithUndo words
            val w2 = words.getOrNull(hi) ?: return@mutateClipWordsWithUndo words
            if (lo == hi) return@mutateClipWordsWithUndo words
            val merged = w1.copy(
                text = "${w1.text.trim()} ${w2.text.trim()}".trim(),
                startMs = minOf(w1.startMs, w2.startMs),
                endMs = maxOf(w1.endMs, w2.endMs)
            )
            words.mapIndexedNotNull { idx, w ->
                when (idx) {
                    lo -> merged
                    hi -> null
                    else -> w
                }
            }
        }
    }

    fun addManualCaptionWords(clipId: String, rawSentence: String) {
        val tokens = rawSentence.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val clipDurMs = (clip.endMs - clip.startMs).coerceAtLeast(1_000L)
        val existingEnd = clip.words.filter { !it.outsideClip }.maxOfOrNull { it.endMs } ?: 0L
        val slotStart = existingEnd.coerceIn(0L, (clipDurMs - 400L).coerceAtLeast(0L))
        val availableMs = (clipDurMs - slotStart).coerceAtLeast(400L)
        val perWordMs = (availableMs / tokens.size).coerceIn(180L, 900L)

        val generated = tokens.mapIndexed { idx, token ->
            val s = (slotStart + idx * perWordMs).coerceAtMost(clipDurMs - 100L)
            val e = (s + perWordMs - 20L).coerceIn(s + 80L, clipDurMs)
            Word(text = token, startMs = s, endMs = e, outsideClip = false)
        }
        mutateClipWordsWithUndo(clipId, markManual = true) { words ->
            (words + generated).sortedBy { it.startMs }
        }
    }

    fun insertEmojiOnWord(clipId: String, wordIndex: Int = -1, emoji: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val visibleIndexed = clip.words.withIndex().filter { !it.value.outsideClip }
        if (visibleIndexed.isEmpty()) {
            addManualCaptionWords(clipId, emoji)
            return
        }
        val targetIndex = if (wordIndex in clip.words.indices) {
            wordIndex
        } else {
            val relMs = (clipPlayer.currentPositionMs.value - clip.startMs).coerceAtLeast(0L)
            (visibleIndexed.find { (_, w) -> relMs in w.startMs..w.endMs }
                ?: visibleIndexed.minByOrNull { (_, w) -> kotlin.math.abs(w.startMs - relMs) }
                ?: visibleIndexed.last()).index
        }
        mutateClipWordsWithUndo(clipId, markManual = true) { words ->
            words.mapIndexed { idx, w ->
                if (idx == targetIndex) {
                    val trimmed = w.text.trimEnd()
                    val nextText = if (trimmed.endsWith(emoji)) trimmed else "$trimmed $emoji"
                    w.copy(text = nextText)
                } else w
            }
        }
    }

    /**
     * Long-press "Always spell this way": adds [customSpelling] to job customWords
     * and applies correction + exact replacement across ALL clips immediately.
     */
    fun alwaysSpellThisWay(clipId: String, wordIndex: Int, customSpelling: String) {
        val clean = customSpelling.trim()
        if (clean.isBlank()) return
        val job = currentJob.value ?: return
        val targetClip = job.clips.find { it.id == clipId } ?: return
        val origWord = targetClip.words.getOrNull(wordIndex)

        val undoStack = transcriptUndoByClip.getOrPut(clipId) { ArrayDeque() }
        if (undoStack.size >= 50) undoStack.removeFirst()
        undoStack.addLast(
            TranscriptEditSnapshot(
                words = targetClip.words,
                hasManualEdits = targetClip.hasManualTranscriptEdits
            )
        )
        transcriptRedoByClip[clipId]?.clear()

        val updatedCustomWords = CustomWordCorrector.addCustomWord(job.settings.customWords, clean)
        val newSettings = job.settings.copy(customWords = updatedCustomWords)

        val updatedClips = job.clips.map { clip ->
            val replacedTargetWords = if (clip.id == clipId && origWord != null) {
                clip.words.mapIndexed { idx, w ->
                    if (idx == wordIndex) w.copy(text = clean) else w
                }
            } else {
                clip.words
            }
            val correctedWords = CustomWordCorrector.applyToWords(replacedTargetWords, updatedCustomWords)
            val newHash = if (clip.transcriptHash != null) {
                JobDependencyMap.computeTranscriptHash(job.sourceUri, clip, newSettings)
            } else {
                null
            }
            clip.copy(
                words = correctedWords,
                hasManualTranscriptEdits = if (clip.id == clipId) true else clip.hasManualTranscriptEdits,
                transcriptHash = newHash,
                renderedSettingsHash = null
            )
        }

        val updatedJob = job.copy(settings = newSettings, clips = updatedClips)
        jobRepository.updateJobAndPersistImmediately(updatedJob)
        refreshTranscriptUndoRedoFlags(clipId)
        if (_clipTranscriptionState.value !is ClipTranscriptionState.Running) {
            _clipTranscriptionState.value = buildSuccessStateForJob(updatedJob)
        }
        _paritySavedMessage.value = "Always spelling \"$clean\" across all clips"
    }

    fun undoTranscriptEdit(clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetId = clipId ?: job.activeClipId.ifBlank { job.clips.firstOrNull()?.id } ?: return
        val undoStack = transcriptUndoByClip[targetId] ?: return
        if (undoStack.isEmpty()) return
        val clip = job.clips.find { it.id == targetId } ?: return

        val redoStack = transcriptRedoByClip.getOrPut(targetId) { ArrayDeque() }
        if (redoStack.size >= 50) redoStack.removeFirst()
        redoStack.addLast(
            TranscriptEditSnapshot(
                words = clip.words,
                hasManualEdits = clip.hasManualTranscriptEdits
            )
        )

        val prev = undoStack.removeLast()
        val updatedClips = job.clips.map { c ->
            if (c.id == targetId) {
                c.copy(
                    words = prev.words,
                    hasManualTranscriptEdits = prev.hasManualEdits,
                    renderedSettingsHash = null
                )
            } else c
        }
        val updatedJob = job.copy(clips = updatedClips)
        jobRepository.updateJobAndPersistImmediately(updatedJob)
        refreshTranscriptUndoRedoFlags(targetId)
        if (_clipTranscriptionState.value !is ClipTranscriptionState.Running) {
            _clipTranscriptionState.value = buildSuccessStateForJob(updatedJob)
        }
    }

    fun redoTranscriptEdit(clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetId = clipId ?: job.activeClipId.ifBlank { job.clips.firstOrNull()?.id } ?: return
        val redoStack = transcriptRedoByClip[targetId] ?: return
        if (redoStack.isEmpty()) return
        val clip = job.clips.find { it.id == targetId } ?: return

        val undoStack = transcriptUndoByClip.getOrPut(targetId) { ArrayDeque() }
        if (undoStack.size >= 50) undoStack.removeFirst()
        undoStack.addLast(
            TranscriptEditSnapshot(
                words = clip.words,
                hasManualEdits = clip.hasManualTranscriptEdits
            )
        )

        val next = redoStack.removeLast()
        val updatedClips = job.clips.map { c ->
            if (c.id == targetId) {
                c.copy(
                    words = next.words,
                    hasManualTranscriptEdits = next.hasManualEdits,
                    renderedSettingsHash = null
                )
            } else c
        }
        val updatedJob = job.copy(clips = updatedClips)
        jobRepository.updateJobAndPersistImmediately(updatedJob)
        refreshTranscriptUndoRedoFlags(targetId)
        if (_clipTranscriptionState.value !is ClipTranscriptionState.Running) {
            _clipTranscriptionState.value = buildSuccessStateForJob(updatedJob)
        }
    }

    // MODEL DOWNLOAD & SELECTION
    fun downloadWhisperModel(modelId: String) {
        selectWhisperModel(modelId)
        val allowMobileData = currentAllowMobileData()
        viewModelScope.launch {
            whisperModelManager.downloadModel(modelId, allowMobileData = allowMobileData)
            if (whisperModelManager.isModelDownloaded(modelId)) {
                val job = currentJob.value
                if (job != null && job.settings.captionSettings.quality == modelId) {
                    autoGenerateCaptionsIfNeeded(forceRestart = true)
                }
            }
        }
    }

    fun deleteWhisperModel(modelId: String) {
        whisperModelManager.deleteModel(modelId)
    }

    fun selectWhisperModel(modelId: String) {
        val job = currentJob.value
        val prevQuality = job?.settings?.captionSettings?.quality
        val changed = prevQuality != null && prevQuality != modelId
        if (changed) {
            cancelActiveTranscription(clearError = true)
        }
        whisperModelManager.selectModel(modelId)
        if (job != null && changed) {
            updateCaptionSettings { it.copy(quality = modelId) }
        }
        val latest = currentJob.value
        if (latest != null && whisperModelManager.isModelDownloaded(modelId)) {
            autoGenerateCaptionsIfNeeded(forceRestart = changed)
        }
    }

    fun saveCaptionParityFrame(timeMs: Long) {
        viewModelScope.launch {
            val job = currentJob.value ?: return@launch
            val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return@launch
            val wordsToRender = activeClip.words
            if (wordsToRender.isEmpty()) {
                _paritySavedMessage.value = "No caption words to save"
                return@launch
            }
            val template = BuiltInTemplates.getById(job.settings.captionSettings.templateId)

            val uri = CaptionTestFrameSaver.saveTestFrame(
                context = getApplication(),
                words = wordsToRender,
                template = template,
                settings = job.settings.captionSettings,
                timeMs = timeMs
            )
            _paritySavedMessage.value = if (uri != null) "Test frame saved to Pictures/Clip Farm" else "Failed to save parity frame"
        }
    }

    fun clearParityMessage() {
        _paritySavedMessage.value = null
    }

    fun updateSettings(settings: JobSettings) {
        val job = currentJob.value ?: return
        jobRepository.updateJob(job.copy(settings = settings))
        applyCurrentLayoutEffect()
    }

    fun selectLayoutClip(clipId: String?) {
        _selectedLayoutClipId.value = clipId
        if (clipId != null) {
            val clip = currentJob.value?.clips?.find { it.id == clipId }
            clip?.let {
                clipPlayer.setClipBounds(it.startMs, it.endMs)
                clipPlayer.seekTo(it.startMs)
            }
        }
        applyCurrentLayoutEffect()
    }

    private fun resetLayoutScaleAndPan(layout: Layout): Layout = when (layout) {
        is Layout.Canvas -> layout.copy(
            window = layout.window.copy(scale = 1.0f, panX = 0.5f, panY = 0.5f)
        )
        is Layout.Fit -> {
            val w = layout.resolvedWindow().copy(scale = 1.0f, panX = 0.5f, panY = 0.5f)
            Layout.Canvas(window = w, background = layout.background)
        }
        is Layout.Fill -> {
            Layout.Canvas(window = VideoWindow(scale = 1.0f, panX = 0.5f, panY = 0.5f), background = Background.None)
        }
        is Layout.Split -> Layout.Canvas()
    }

    fun updateAspect(aspect: AspectRatio) {
        val job = currentJob.value ?: return
        val newOutDims = SharpnessMeter.outputDimensions(job.settings.resolution, aspect)
        val rawGlobalLayout = job.settings.layout
        val activeClip = job.clips.find { it.id == (_selectedLayoutClipId.value ?: job.activeClipId) } ?: job.clips.firstOrNull()

        val (resetGlobalLayout, updatedGlobalFromCache) = recomputeLayoutForAspect(
            layout = rawGlobalLayout,
            clipForCache = if (job.layoutApplyToAllClips) activeClip else null,
            srcW = job.sourceWidth,
            srcH = job.sourceHeight,
            dstW = newOutDims.first,
            dstH = newOutDims.second
        )

        val (clampedGlobalX, clampedGlobalY) = CaptionSafeZones.clampCaptionPosition(
            job.settings.captionSettings.positionX,
            job.settings.captionSettings.positionY
        )
        val clampedGlobalOverrides = job.settings.captionStyleOverrides.let { ov ->
            if (ov.positionX != null || ov.positionY != null) {
                val (cx, cy) = CaptionSafeZones.clampCaptionPosition(
                    ov.positionX ?: clampedGlobalX,
                    ov.positionY ?: clampedGlobalY
                )
                ov.copy(positionX = cx, positionY = cy)
            } else ov
        }
        val updatedSettings = job.settings.copy(
            aspect = aspect,
            aspectRatio = aspect.shortLabel,
            layout = resetGlobalLayout,
            captionSettings = job.settings.captionSettings.copy(
                positionX = clampedGlobalX,
                positionY = clampedGlobalY
            ),
            captionStyleOverrides = clampedGlobalOverrides
        )
        val updatedClips = job.clips.map { clip ->
            val effectiveClipLayout = clip.layoutOverride ?: rawGlobalLayout
            val shouldRecomputeClip = clip.speakerTrackCache != null &&
                (effectiveClipLayout is Layout.Canvas && effectiveClipLayout.followSpeaker)
            val (updatedLayout, updatedCache) = if (shouldRecomputeClip && clip.layoutOverride != null) {
                recomputeLayoutForAspect(
                    layout = clip.layoutOverride,
                    clipForCache = clip,
                    srcW = job.sourceWidth,
                    srcH = job.sourceHeight,
                    dstW = newOutDims.first,
                    dstH = newOutDims.second
                )
            } else if (shouldRecomputeClip && job.layoutApplyToAllClips && clip.id == activeClip?.id && updatedGlobalFromCache != null) {
                clip.layoutOverride to updatedGlobalFromCache
            } else {
                val baseReset = clip.layoutOverride?.let { resetLayoutScaleAndPan(it) } ?: clip.layoutOverride
                val cacheRecomputed = if (shouldRecomputeClip) {
                    recomputeLayoutForAspect(
                        layout = effectiveClipLayout,
                        clipForCache = clip,
                        srcW = job.sourceWidth,
                        srcH = job.sourceHeight,
                        dstW = newOutDims.first,
                        dstH = newOutDims.second
                    ).second
                } else clip.speakerTrackCache
                baseReset to cacheRecomputed
            }

            val updatedCaptionOverrides = clip.captionStyleOverrides?.let { ov ->
                if (ov.positionX != null || ov.positionY != null) {
                    val (cx, cy) = CaptionSafeZones.clampCaptionPosition(
                        ov.positionX ?: clampedGlobalX,
                        ov.positionY ?: clampedGlobalY
                    )
                    ov.copy(positionX = cx, positionY = cy)
                } else ov
            }
            clip.copy(
                layoutOverride = updatedLayout,
                speakerTrackCache = updatedCache ?: clip.speakerTrackCache,
                captionStyleOverrides = updatedCaptionOverrides
            )
        }
        val updatedTopOverrides = job.captionStyleOverrides?.let { ov ->
            if (ov.positionX != null || ov.positionY != null) {
                val (cx, cy) = CaptionSafeZones.clampCaptionPosition(
                    ov.positionX ?: clampedGlobalX,
                    ov.positionY ?: clampedGlobalY
                )
                ov.copy(positionX = cx, positionY = cy)
            } else ov
        }
        jobRepository.updateJob(
            job.copy(
                settings = updatedSettings,
                captionStyleOverrides = updatedTopOverrides,
                clips = updatedClips
            )
        )
        applyCurrentLayoutEffect()
    }

    private fun recomputeLayoutForAspect(
        layout: Layout,
        clipForCache: Clip?,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int
    ): Pair<Layout, com.example.domain.model.SpeakerTrackCache?> {
        val cache = clipForCache?.speakerTrackCache
        if (layout is Layout.Canvas && layout.followSpeaker && cache != null && cache.sampledFrames.isNotEmpty()) {
            val baseWindow = VideoWindow(
                cornerRadiusDp = layout.window.cornerRadiusDp,
                rotationDeg = layout.window.rotationDeg,
                flipHorizontal = layout.window.flipHorizontal,
                scale = 1.0f,
                panX = 0.5f,
                panY = 0.5f
            )
            val path = SpeakerTracker.buildSmoothedCropPath(
                sampledFrames = cache.sampledFrames,
                baseWindow = baseWindow,
                srcW = srcW,
                srcH = srcH,
                dstW = dstW,
                dstH = dstH,
                preferredTrackingId = clipForCache.selectedSpeakerId ?: cache.chosenTrackingId,
                anchorX = clipForCache.selectedSpeakerAnchorX ?: cache.anchorX,
                anchorY = clipForCache.selectedSpeakerAnchorY ?: cache.anchorY
            )
            return layout.copy(window = path.centeredWindow) to cache.copy(
                keyframes = path.keyframes,
                chosenTrackingId = path.chosenTrackingId,
                hasFaces = path.hasFaces,
                fallbackMessage = path.fallbackMessage
            )
        }
        return resetLayoutScaleAndPan(layout) to cache
    }

    fun toggleLayoutApplyToAllClips(applyToAll: Boolean) {
        val job = currentJob.value ?: return
        val targetClipId = _selectedLayoutClipId.value
            ?.takeIf { id -> job.clips.any { it.id == id } }
            ?: job.activeClipId.ifBlank { job.clips.firstOrNull()?.id.orEmpty() }
        val activeClip = job.clips.find { it.id == targetClipId }
        val currentEffective = activeClip?.layoutOverride ?: job.settings.layout

        val updated = if (applyToAll) {
            job.copy(
                layoutApplyToAllClips = true,
                settings = job.settings.copy(layout = currentEffective),
                clips = job.clips.map { it.copy(layoutOverride = null) }
            )
        } else {
            val updatedClips = job.clips.map { clip ->
                if (clip.id == targetClipId) {
                    clip.copy(layoutOverride = clip.layoutOverride ?: currentEffective)
                } else {
                    clip
                }
            }
            job.copy(
                layoutApplyToAllClips = false,
                clips = updatedClips
            )
        }
        jobRepository.updateJob(updated)
        applyCurrentLayoutEffect()
    }

    fun updateActiveLayout(layout: Layout) {
        val job = currentJob.value ?: return
        val targetClipId = _selectedLayoutClipId.value
            ?.takeIf { id -> job.clips.any { it.id == id } }
            ?: job.activeClipId.ifBlank { job.clips.firstOrNull()?.id.orEmpty() }

        val updated = if (job.layoutApplyToAllClips || targetClipId.isBlank()) {
            job.copy(
                settings = job.settings.copy(layout = layout),
                clips = job.clips.map { if (it.layoutOverride != null) it.copy(layoutOverride = null) else it }
            )
        } else {
            val updatedClips = job.clips.map { clip ->
                if (clip.id == targetClipId) clip.copy(layoutOverride = layout) else clip
            }
            job.copy(clips = updatedClips)
        }
        jobRepository.updateJob(updated)
        applyCurrentLayoutEffect()
    }

    fun toggleCustomizeClip(clipId: String, customize: Boolean) {
        val job = currentJob.value ?: return
        val updatedClips = job.clips.map { clip ->
            if (clip.id == clipId) {
                clip.copy(layoutOverride = if (customize) (clip.layoutOverride ?: job.settings.layout) else null)
            } else clip
        }
        jobRepository.updateJob(
            job.copy(
                layoutApplyToAllClips = if (customize) false else job.layoutApplyToAllClips,
                clips = updatedClips
            )
        )
        applyCurrentLayoutEffect()
    }

    fun resetClipLayoutToDefault(clipId: String) {
        toggleCustomizeClip(clipId, false)
    }

    private fun loadRecipesFromDisk(): List<Recipe> {
        return try {
            if (recipesFile.exists()) {
                val txt = recipesFile.readText()
                if (txt.isNotBlank()) recipesJson.decodeFromString(txt) else emptyList()
            } else emptyList()
        } catch (e: Exception) {
            AppErrorReporter.report("MainViewModel.loadRecipes", e, AppErrorSeverity.WARNING, showBanner = false)
            emptyList()
        }
    }

    private fun saveRecipesToDisk(list: List<Recipe>) {
        try {
            recipesFile.writeText(recipesJson.encodeToString(list))
        } catch (e: Exception) {
            AppErrorReporter.report("MainViewModel.saveRecipes", e, AppErrorSeverity.WARNING, showBanner = false)
        }
    }

    fun saveCurrentLayoutAsRecipe(name: String) {
        val job = currentJob.value ?: return
        val targetClipId = _selectedLayoutClipId.value ?: job.activeClipId
        val clip = job.clips.find { it.id == targetClipId }
        val activeLayout = if (job.layoutApplyToAllClips) {
            job.settings.layout
        } else {
            clip?.layoutOverride ?: job.settings.layout
        }
        val (window: VideoWindow, bg: Background) = when (activeLayout) {
            is Layout.Canvas -> activeLayout.window to activeLayout.background
            is Layout.Fit -> activeLayout.resolvedWindow() to activeLayout.background
            is Layout.Fill -> activeLayout.resolvedWindow() to Background.None
            is Layout.Split -> VideoWindow() to Background.None
        }
        val recipe = Recipe(
            name = name.ifBlank { "Recipe ${_savedRecipes.value.size + 1}" },
            videoWindow = window,
            background = bg,
            aspect = job.settings.aspect,
            resolution = job.settings.resolution,
            captionsEnabled = job.settings.captionSettings.enabled,
            captionQuality = job.settings.captionSettings.quality,
            captionTemplateId = job.settings.captionSettings.templateId,
            textCardsEnabled = job.settings.textCardsEnabled,
            textCardsPace = job.settings.textCardsPace,
            audioSettings = job.settings.audioSettings,
            sharpeningMode = job.settings.sharpeningMode,
            sharpeningCustomPct = job.settings.sharpeningCustomPct,
            encodingQuality = job.settings.encodingQuality,
            useHevc = job.settings.useHevc
        )
        val updatedRecipes = job.recipes + recipe
        jobRepository.updateJob(job.copy(recipes = updatedRecipes))
        val globalUpdated = _savedRecipes.value + recipe
        _savedRecipes.value = globalUpdated
        saveRecipesToDisk(globalUpdated)
        _paritySavedMessage.value = "Saved recipe: ${recipe.name}"
    }

    fun applyRecipe(recipe: Recipe) {
        val (resolvedBg, notice) = com.example.util.BackgroundStorageHelper.resolveBackground(getApplication(), recipe.background)
        if (notice != null) {
            _paritySavedMessage.value = notice
        }
        val newLayout = Layout.Canvas(
            window = recipe.videoWindow,
            background = resolvedBg
        )
        val job = currentJob.value ?: return
        val resolvedAspect = recipe.aspect ?: job.settings.aspect
        val updatedSettings = job.settings.copy(
            aspect = resolvedAspect,
            aspectRatio = resolvedAspect.shortLabel,
            layout = if (job.layoutApplyToAllClips) newLayout else job.settings.layout,
            sharpeningMode = recipe.sharpeningMode,
            sharpeningCustomPct = recipe.sharpeningCustomPct,
            encodingQuality = recipe.encodingQuality,
            useHevc = recipe.useHevc
        )
        val targetClipId = _selectedLayoutClipId.value ?: job.activeClipId
        val updatedClips = if (job.layoutApplyToAllClips) {
            job.clips.map { it.copy(layoutOverride = null) }
        } else {
            job.clips.map { if (it.id == targetClipId) it.copy(layoutOverride = newLayout) else it }
        }
        jobRepository.updateJob(job.copy(settings = updatedSettings, clips = updatedClips))
        applyCurrentLayoutEffect()
    }

    fun deleteRecipe(recipeId: String) {
        val job = currentJob.value ?: return
        val updatedRecipes = job.recipes.filter { it.id != recipeId }
        jobRepository.updateJob(job.copy(recipes = updatedRecipes))
        val globalUpdated = _savedRecipes.value.filter { it.id != recipeId }
        _savedRecipes.value = globalUpdated
        saveRecipesToDisk(globalUpdated)
    }

    fun clearLayoutFallbackMessage() {
        _layoutFallbackMessage.value = null
    }

    fun applyCurrentLayoutEffect() {
        val job = currentJob.value ?: return
        val clipId = _selectedLayoutClipId.value ?: job.activeClipId
        val clip = job.clips.find { it.id == clipId } ?: job.clips.firstOrNull()
        try {
            // Interactive preview renders layout transforms, rounding, flip, rotation, and backgrounds
            // in LayoutPreviewFrame via TextureView + Compose HWUI so ExoPlayer VideoFrameProcessor
            // GL pipeline stalls never black out the live preview. Export still runs LayoutGlEffect.
            clipPlayer.clearVideoEffects()
            val audioSettings = clip?.audioOverride ?: job.settings.audioSettings
            clipPlayer.setAudioPreview(audioSettings.volumePct, audioSettings.muted)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            val msg = "Preview setup failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
            AppErrorReporter.report("MainViewModel", e, msg, AppErrorSeverity.WARNING)
            _layoutFallbackMessage.value = msg
        }
    }

    fun toggleFpsCounter() {
        _showFpsCounter.value = !_showFpsCounter.value
    }

    fun setLayoutGestureHudActive(active: Boolean) {
        _layoutGestureHudActive.value = active
    }

    fun setFollowSpeaker(enabled: Boolean) {
        val job = currentJob.value ?: return
        val targetClipId = _selectedLayoutClipId.value
            ?.takeIf { id -> job.clips.any { it.id == id } }
            ?: job.activeClipId.ifBlank { job.clips.firstOrNull()?.id.orEmpty() }
        val clip = job.clips.find { it.id == targetClipId } ?: job.clips.firstOrNull()
        val rawLayout = if (job.layoutApplyToAllClips) {
            job.settings.layout
        } else {
            clip?.layoutOverride ?: job.settings.layout
        }
        val canvasLayout = when (rawLayout) {
            is Layout.Canvas -> rawLayout.copy(followSpeaker = enabled)
            is Layout.Fit -> Layout.Canvas(window = rawLayout.resolvedWindow(), background = rawLayout.background, followSpeaker = enabled)
            is Layout.Fill -> Layout.Canvas(window = rawLayout.resolvedWindow(), background = Background.None, followSpeaker = enabled)
            is Layout.Split -> Layout.Canvas(followSpeaker = enabled)
        }
        updateActiveLayout(canvasLayout)

        if (!enabled || clip == null || job.sourceUri.isBlank()) {
            _isDetectingSpeaker.value = false
            _speakerTrackingNotice.value = null
            return
        }

        _isDetectingSpeaker.value = true
        _speakerTrackingNotice.value = null
        viewModelScope.launch {
            try {
                val outDims = SharpnessMeter.outputDimensions(job.settings.resolution, job.settings.aspect)
                val tracked = SpeakerTracker.trackClip(
                    context = getApplication(),
                    sourceUriString = job.sourceUri,
                    clipStartMs = clip.startMs,
                    clipEndMs = clip.endMs,
                    baseWindow = canvasLayout.window,
                    srcW = job.sourceWidth,
                    srcH = job.sourceHeight,
                    dstW = outDims.first,
                    dstH = outDims.second,
                    preferredTrackingId = clip.selectedSpeakerId,
                    anchorX = clip.selectedSpeakerAnchorX,
                    anchorY = clip.selectedSpeakerAnchorY,
                    existingCache = clip.speakerTrackCache
                )
                val latestJob = currentJob.value ?: return@launch
                val updatedClips = latestJob.clips.map { c ->
                    if (c.id == clip.id) {
                        c.copy(
                            speakerTrackCache = tracked.cache,
                            selectedSpeakerId = tracked.cache.chosenTrackingId ?: c.selectedSpeakerId
                        )
                    } else c
                }
                jobRepository.updateJob(latestJob.copy(clips = updatedClips))
                _speakerTrackingNotice.value = tracked.fallbackMessage
                updateActiveLayout(canvasLayout.copy(window = tracked.centeredWindow, followSpeaker = true))
                if (tracked.cache.hasFaces) {
                    _paritySavedMessage.value = "Following speaker"
                } else {
                    _paritySavedMessage.value = tracked.fallbackMessage ?: "No faces detected; centered crop"
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val errMsg = "Speaker detection failed: ${t.localizedMessage ?: t.javaClass.simpleName}"
                AppErrorReporter.report("MainViewModel.setFollowSpeaker", t, errMsg, AppErrorSeverity.WARNING, showBanner = true)
                _speakerTrackingNotice.value = errMsg
                _paritySavedMessage.value = errMsg
            } finally {
                _isDetectingSpeaker.value = false
            }
        }
    }

    fun selectSpeakerFace(face: DetectedFaceBox) {
        val job = currentJob.value ?: return
        val targetClipId = _selectedLayoutClipId.value
            ?.takeIf { id -> job.clips.any { it.id == id } }
            ?: job.activeClipId.ifBlank { job.clips.firstOrNull()?.id.orEmpty() }
        val clip = job.clips.find { it.id == targetClipId } ?: job.clips.firstOrNull() ?: return
        val rawLayout = if (job.layoutApplyToAllClips) {
            job.settings.layout
        } else {
            clip.layoutOverride ?: job.settings.layout
        }
        val canvasLayout = when (rawLayout) {
            is Layout.Canvas -> rawLayout.copy(followSpeaker = true)
            is Layout.Fit -> Layout.Canvas(window = rawLayout.resolvedWindow(), background = rawLayout.background, followSpeaker = true)
            is Layout.Fill -> Layout.Canvas(window = rawLayout.resolvedWindow(), background = Background.None, followSpeaker = true)
            is Layout.Split -> Layout.Canvas(followSpeaker = true)
        }

        val existingCache = clip.speakerTrackCache
        if (existingCache != null && existingCache.sampledFrames.isNotEmpty()) {
            val outDims = SharpnessMeter.outputDimensions(job.settings.resolution, job.settings.aspect)
            val path = SpeakerTracker.buildSmoothedCropPath(
                sampledFrames = existingCache.sampledFrames,
                baseWindow = canvasLayout.window,
                srcW = job.sourceWidth,
                srcH = job.sourceHeight,
                dstW = outDims.first,
                dstH = outDims.second,
                preferredTrackingId = face.trackingId,
                anchorX = face.centerX,
                anchorY = face.centerY
            )
            val updatedCache = existingCache.copy(
                keyframes = path.keyframes,
                chosenTrackingId = face.trackingId ?: path.chosenTrackingId,
                anchorX = face.centerX,
                anchorY = face.centerY,
                hasFaces = path.hasFaces,
                fallbackMessage = path.fallbackMessage
            )
            val updatedLayout = canvasLayout.copy(window = path.centeredWindow, followSpeaker = true)
            val updatedClips = job.clips.map { c ->
                when {
                    c.id == clip.id -> c.copy(
                        speakerTrackCache = updatedCache,
                        selectedSpeakerId = face.trackingId,
                        selectedSpeakerAnchorX = face.centerX,
                        selectedSpeakerAnchorY = face.centerY,
                        layoutOverride = if (job.layoutApplyToAllClips) null else updatedLayout
                    )
                    job.layoutApplyToAllClips -> c.copy(layoutOverride = null)
                    else -> c
                }
            }
            val updatedSettings = if (job.layoutApplyToAllClips) {
                job.settings.copy(layout = updatedLayout)
            } else {
                job.settings
            }
            jobRepository.updateJob(job.copy(settings = updatedSettings, clips = updatedClips))
            _speakerTrackingNotice.value = path.fallbackMessage
            _paritySavedMessage.value = "Following selected speaker"
        } else {
            val updatedClips = job.clips.map { c ->
                if (c.id == clip.id) {
                    c.copy(
                        selectedSpeakerId = face.trackingId,
                        selectedSpeakerAnchorX = face.centerX,
                        selectedSpeakerAnchorY = face.centerY
                    )
                } else c
            }
            jobRepository.updateJob(job.copy(clips = updatedClips))
            setFollowSpeaker(true)
        }
    }

    fun setCaptionFontWeight(weight: Int?) {
        updateStudioOverrides { it.copy(fontWeight = weight) }
    }

    private fun whisProviderReleaseCheck() {
        whisperProvider.releaseModelContext()
    }

    // -------------------------------------------------------------------------
    // CAPTION STYLE OVERRIDES & SINGLE-PASS EXPORT
    // -------------------------------------------------------------------------

    fun toggleStudioApplyToAll(enabled: Boolean) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val effective = activeClip?.captionStyleOverrides ?: job.captionStyleOverrides ?: job.settings.captionStyleOverrides
        val updated = if (enabled) {
            job.copy(
                studioApplyToAllClips = true,
                captionStyleOverrides = effective,
                settings = job.settings.copy(captionStyleOverrides = effective),
                clips = job.clips.map { it.copy(captionStyleOverrides = null) }
            )
        } else {
            val targetId = activeClip?.id
            job.copy(
                studioApplyToAllClips = false,
                clips = job.clips.map { clip ->
                    if (clip.id == targetId) clip.copy(captionStyleOverrides = clip.captionStyleOverrides ?: effective) else clip
                }
            )
        }
        jobRepository.updateJob(updated)
        viewModelScope.launch { jobRepository.saveImmediately(updated) }
    }

    fun updateStudioOverrides(transform: (CaptionStyleOverrides) -> CaptionStyleOverrides) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val currentOverrides = if (job.studioApplyToAllClips) {
            job.captionStyleOverrides ?: job.settings.captionStyleOverrides
        } else {
            activeClip?.captionStyleOverrides ?: job.captionStyleOverrides ?: job.settings.captionStyleOverrides
        }
        val newOverrides = transform(currentOverrides)

        val updatedJob = if (job.studioApplyToAllClips || activeClip == null) {
            job.copy(
                captionStyleOverrides = newOverrides,
                settings = job.settings.copy(captionStyleOverrides = newOverrides),
                clips = job.clips.map { if (it.captionStyleOverrides != null) it.copy(captionStyleOverrides = null) else it }
            )
        } else {
            val updatedClips = job.clips.map {
                if (it.id == activeClip.id) it.copy(captionStyleOverrides = newOverrides) else it
            }
            job.copy(clips = updatedClips)
        }
        jobRepository.updateJob(updatedJob)
    }

    fun resetStudioToTemplate() {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val updatedJob = if (job.studioApplyToAllClips || activeClip == null) {
            job.copy(
                captionStyleOverrides = null,
                settings = job.settings.copy(captionStyleOverrides = CaptionStyleOverrides())
            )
        } else {
            val updatedClips = job.clips.map {
                if (it.id == activeClip.id) it.copy(captionStyleOverrides = null) else it
            }
            job.copy(clips = updatedClips)
        }
        jobRepository.updateJob(updatedJob)
    }

    fun startExport() {
        val job = currentJob.value ?: return
        if (job.clips.isEmpty()) return
        clipPlayer.pause()

        viewModelScope.launch {
            exportManager.startExport(
                sourceUriString = job.sourceUri,
                sourceName = job.sourceName,
                clips = job.clips,
                settings = job.settings
            )
        }
    }

    private fun syncExportResultsIntoCurrentJob(results: List<com.example.export.ExportResult>) {
        val job = currentJob.value ?: return
        if (results.isEmpty()) return
        val byClipId = results.associateBy { it.clipId }
        val updatedClips = job.clips.map { clip ->
            val res = byClipId[clip.id] ?: return@map clip
            if (res.isSuccess) {
                JobDependencyMap.stampAllCompletedHashes(
                    clip = clip.copy(
                        status = ClipStatus.DONE,
                        failureReason = null,
                        outputs = res.outputs,
                        renderedSettingsHash = res.renderedSettingsHash
                    ),
                    sourceUri = job.sourceUri,
                    settings = job.settings
                )
            } else {
                clip.copy(
                    status = ClipStatus.FAILED,
                    failureReason = res.errorMessage ?: "Export failed"
                )
            }
        }
        val updated = job.copy(clips = updatedClips)
        jobRepository.updateJob(updated)
        viewModelScope.launch { jobRepository.saveImmediately(updated) }
    }

    fun cancelExport() {
        exportManager.cancelExport()
        whisProviderReleaseCheck()
    }

    fun resetExport() {
        exportManager.resetExportState()
    }

    // -------------------------------------------------------------------------
    // AUDIO, HOOK TITLE, SNAP TO SENTENCE & SRT
    // -------------------------------------------------------------------------

    fun updateJobAudioSettings(transform: (AudioSettings) -> AudioSettings) {
        val job = currentJob.value ?: return
        val updatedAudio = transform(job.settings.audioSettings)
        val updatedJob = job.copy(settings = job.settings.copy(audioSettings = updatedAudio))
        jobRepository.updateJob(updatedJob)
        clipPlayer.setAudioPreview(updatedAudio.volumePct, updatedAudio.muted)
        applyCurrentLayoutEffect()
    }

    fun updateClipHookTitle(clipId: String, transform: (HookTitle) -> HookTitle) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val updatedTitle = transform(clip.hookTitle).let {
            it.copy(positionY = it.positionY.coerceIn(0.10f, 0.25f))
        }
        val updatedClips = job.clips.map {
            if (it.id == clipId) it.copy(hookTitle = updatedTitle, renderedSettingsHash = null) else it
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun suggestHookTitleForClip(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val suggested = HookTitleSuggester.suggest(clip.words)
        if (suggested.isNotBlank()) {
            updateClipHookTitle(clipId) { it.copy(text = suggested, enabled = true) }
        }
    }

    fun snapClipEdgeToSentence(clipId: String, isStart: Boolean, newEdgeSourceMs: Long) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return

        val maxDur = if (job.sourceDurationMs > 0L) job.sourceDurationMs else Long.MAX_VALUE
        val newStart = if (isStart) newEdgeSourceMs.coerceIn(0L, (clip.endMs - 400L).coerceAtLeast(0L)) else clip.startMs
        val newEnd = if (!isStart) newEdgeSourceMs.coerceIn(newStart + 400L, maxDur) else clip.endMs

        val remappedWords = SentenceSnapper.remapWordsForNewBounds(
            words = clip.words,
            oldStartMs = clip.startMs,
            newStartMs = newStart,
            newEndMs = newEnd
        )
        val updatedClip = clip.copy(
            startMs = newStart,
            endMs = newEnd,
            words = remappedWords,
            snapStartDismissed = if (isStart) true else clip.snapStartDismissed,
            snapEndDismissed = if (!isStart) true else clip.snapEndDismissed,
            renderedSettingsHash = null
        )
        val updatedClips = job.clips.map { if (it.id == clipId) updatedClip else it }
        jobRepository.updateJob(job.copy(clips = updatedClips))
        clipPlayer.setClipBounds(newStart, newEnd, loop = true)
        clipPlayer.seekTo(newStart)
        _paritySavedMessage.value = "Snapped ${if (isStart) "start" else "end"} to sentence boundary"
    }

    fun dismissSnapSuggestion(clipId: String, isStart: Boolean) {
        val job = currentJob.value ?: return
        val updatedClips = job.clips.map {
            if (it.id == clipId) {
                if (isStart) it.copy(snapStartDismissed = true) else it.copy(snapEndDismissed = true)
            } else it
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun exportClipSrt(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        viewModelScope.launch {
            val srt = SrtExporter.buildSrt(clip, job.settings)
            if (srt.isBlank()) {
                _paritySavedMessage.value = "No caption words to export"
                return@launch
            }
            val baseName = "${job.sourceName.substringBeforeLast(".")} - ${clip.title}"
            val uri = SrtExporter.saveSrtNextToVideo(getApplication(), baseName, srt)
            _paritySavedMessage.value = if (uri != null) {
                "Saved SRT to Movies/Clip Farm/$baseName.srt"
            } else {
                "Could not save SRT file"
            }
        }
    }

    fun copyClipTranscript(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val ok = SrtExporter.copyTranscriptToClipboard(getApplication(), clip.words)
        _paritySavedMessage.value = if (ok) "Transcript copied to clipboard" else "No transcript words to copy"
    }

    fun saveSharpnessTestFrame() {
        viewModelScope.launch {
            val job = currentJob.value ?: return@launch
            val clip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return@launch
            val relMs = (clipPlayer.currentPositionMs.value - clip.startMs)
                .coerceIn(0L, (clip.endMs - clip.startMs).coerceAtLeast(1L))
            _paritySavedMessage.value = "Saving sharpness comparison frame..."
            val uri = SharpnessTestFrameSaver.saveSharpnessTestFrame(
                context = getApplication(),
                sourceUriString = job.sourceUri,
                clip = clip,
                settings = job.settings,
                presentationTimeMs = relMs
            )
            _paritySavedMessage.value = if (uri != null) {
                "Sharpness test frame saved to Pictures/Clip Farm"
            } else {
                "Failed to save sharpness test frame"
            }
        }
    }

    fun ensureClipWaveformLoaded(sourceUri: String, durationMs: Long) {
        if (sourceUri.isBlank()) return
        val key = "$sourceUri|$durationMs"
        if (lastWaveformSourceKey == key && _waveformState.value !is WaveformUiState.Idle) return
        lastWaveformSourceKey = key
        waveformJob?.cancel()
        _waveformState.value = WaveformUiState.Loading
        waveformJob = viewModelScope.launch {
            val result = WaveformExtractor.extractWaveform(
                context = getApplication(),
                sourceUriString = sourceUri,
                fallbackDurationMs = durationMs,
                binCount = 240
            )
            _waveformState.value = result
        }
    }

    override fun onCleared() {
        super.onCleared()
        cancelActiveTranscription(clearError = false)
        releaseClipTimelineResources()
        micDictationJob?.cancel()
        micAudioRecorder.stopRecording()
        networkMonitor.unregister()
        clipPlayer.release()
        exportManager.release()
        whisProviderReleaseCheck()
    }
}


