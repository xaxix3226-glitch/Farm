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
import com.example.data.repository.QueueRepository
import com.example.data.repository.ThumbnailRepository
import com.example.data.repository.VideoRepository
import com.example.data.repository.WaveformExtractor
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionTimingCheckResult
import com.example.domain.caption.CaptionTimingChecker
import com.example.domain.caption.HookTitleSuggester
import com.example.domain.job.JobDependencyMap
import com.example.domain.job.JobRedoSummary
import com.example.domain.model.AspectRatio
import com.example.domain.model.AudioSettings
import com.example.domain.model.Background
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.Clip
import com.example.domain.model.ClipPhase
import com.example.domain.model.ClipQueueProgress
import com.example.domain.model.HookTitle
import com.example.domain.model.JobStepType
import com.example.domain.model.QueueJobStatus
import com.example.domain.model.QueueMode
import com.example.domain.model.QueueSettings
import com.example.domain.model.QueuedJob
import com.example.domain.model.UserSavedTemplate
import com.example.domain.model.DisplayMode
import com.example.domain.model.FitBackground
import com.example.domain.model.Job
import com.example.domain.model.JobSettings
import com.example.domain.model.Layout
import com.example.domain.model.NormRect
import com.example.domain.model.Recipe
import com.example.domain.model.VideoWindow
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.domain.model.ZoomIntensity
import com.example.domain.model.ZoomMode
import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomOutputOption
import com.example.domain.model.ZoomSettings
import com.example.domain.model.ZoomStrength
import com.example.domain.model.ZoomType
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.wizardSteps
import com.example.domain.zoom.ZoomMath
import com.example.domain.transcription.ClipAudioRange
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.domain.transcription.MicAudioRecorder
import com.example.domain.transcription.SentenceSnapper
import com.example.domain.transcription.TranscriptionDiagnostics
import com.example.domain.transcription.TranscriptionProvider
import com.example.domain.transcription.WhisperModelManager
import com.example.domain.transcription.WhisperProvider
import com.example.domain.card.TextCardPlanner
import com.example.domain.model.TextCard
import com.example.domain.model.TextCardStyle
import com.example.domain.layout.SharpnessMeter
import com.example.domain.model.RenderedOutput
import com.example.domain.zoom.AutoZoomPlanner
import com.example.export.ExportManager
import com.example.export.ExportState
import com.example.export.FadeVideoEffect
import com.example.export.QueueScheduler
import com.example.export.TrimExportState
import com.example.export.TrimmedClipExporter
import com.example.player.ClipPlayer
import com.example.ui.components.WaveformUiState
import com.example.domain.model.ClipStatus
import com.example.domain.model.WordStyle
import com.example.domain.model.EntryAnimation
import com.example.domain.model.AnimationSpeed
import com.example.domain.model.isUpToDate
import com.example.util.CaptionTestFrameSaver
import com.example.util.DevicePerformance
import com.example.util.NetworkMonitor
import com.example.util.NetworkStatus
import com.example.util.SharpnessTestFrameSaver
import com.example.util.SrtExporter
import com.example.util.ZoomTestFrameSaver
import com.example.util.ReviewTestFrameSaver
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
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val jobRepository = JobRepository(application)
    val queueRepository = QueueRepository.getInstance(application)
    val videoRepository = VideoRepository(application)
    val thumbnailRepository = ThumbnailRepository(application)
    val clipPlayer = ClipPlayer(application)
    val exportManager = ExportManager(application)
    private val trimmedClipExporter = TrimmedClipExporter(application)

    val whisperModelManager = WhisperModelManager(application)
    val whisperProvider = WhisperProvider(application, whisperModelManager)
    val networkMonitor = NetworkMonitor(application)
    val networkStatus: StateFlow<NetworkStatus> = networkMonitor.status
    val cloudTranscriptionProvider = CloudTranscriptionProvider(application, networkMonitor)
    private val micAudioRecorder = MicAudioRecorder(application)
    val micAmplitude: StateFlow<Float> = micAudioRecorder.amplitude

    val currentJob: StateFlow<Job?> = jobRepository.currentJob
    val queueJobs: StateFlow<List<QueuedJob>> = queueRepository.jobs
    val queueSettings: StateFlow<QueueSettings> = queueRepository.settings
    val savedRecipes: StateFlow<List<Recipe>> = queueRepository.recipes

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
        TRANSCRIBE_ACTIVE_CLIP,
        PREPARE_STUDIO,
        ENQUEUE_REVIEW_FIRST,
        ENQUEUE_AUTO_EXPORT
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
            val clipId: String? = null
        ) : ClipTranscriptionState
        data class Success(
            val wordCount: Int,
            val isSpeechEmpty: Boolean,
            val totalJobWords: Int = wordCount
        ) : ClipTranscriptionState
        data class Error(val message: String, val attemptedMode: TranscriptionMode, val clipId: String? = null) : ClipTranscriptionState
    }

    sealed interface PreparationState {
        data object Idle : PreparationState
        data class Running(val progress: Float, val message: String) : PreparationState
        data class Error(val message: String, val attemptedMode: TranscriptionMode) : PreparationState
    }

    private val _pendingTranscriptionRequest = MutableStateFlow<PendingTranscriptionRequest?>(null)
    val pendingTranscriptionRequest: StateFlow<PendingTranscriptionRequest?> = _pendingTranscriptionRequest.asStateFlow()

    private val _clipTranscriptionState = MutableStateFlow<ClipTranscriptionState>(ClipTranscriptionState.Idle)
    val clipTranscriptionState: StateFlow<ClipTranscriptionState> = _clipTranscriptionState.asStateFlow()

    private val _preparationState = MutableStateFlow<PreparationState>(PreparationState.Idle)
    val preparationState: StateFlow<PreparationState> = _preparationState.asStateFlow()

    private var autoTranscriptionJob: CoroutineJob? = null
    private var transcriptionGenerationId: Long = 0L
    private var activeTranscriptionSignature: String? = null
    private var clipRangeDirtyInClipStep: Boolean = false

    private val _isWaitingForCaptionsReplan = MutableStateFlow(false)
    val isWaitingForCaptionsReplan: StateFlow<Boolean> = _isWaitingForCaptionsReplan.asStateFlow()
    private var pendingZoomReplanClipId: String? = null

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

    private val _selectedZoomClipId = MutableStateFlow<String?>(null)
    val selectedZoomClipId: StateFlow<String?> = _selectedZoomClipId.asStateFlow()

    private val _selectedZoomMomentId = MutableStateFlow<String?>(null)
    val selectedZoomMomentId: StateFlow<String?> = _selectedZoomMomentId.asStateFlow()

    private val _isPreviewZoomEnabled = MutableStateFlow(true)
    val isPreviewZoomEnabled: StateFlow<Boolean> = _isPreviewZoomEnabled.asStateFlow()

    private val _isLoopingZoomMoment = MutableStateFlow(false)
    val isLoopingZoomMoment: StateFlow<Boolean> = _isLoopingZoomMoment.asStateFlow()

    private val _testZoomMoment = MutableStateFlow<ZoomMoment?>(null)
    val testZoomMoment: StateFlow<ZoomMoment?> = _testZoomMoment.asStateFlow()
    private var testZoomClearJob: CoroutineJob? = null

    private val _showFpsCounter = MutableStateFlow(false)
    val showFpsCounter: StateFlow<Boolean> = _showFpsCounter.asStateFlow()

    // REVIEW & FIX EDITOR STATE
    private val _selectedWordIndices = MutableStateFlow<Set<Int>>(emptySet())
    val selectedWordIndices: StateFlow<Set<Int>> = _selectedWordIndices.asStateFlow()

    private val _copiedWordStyle = MutableStateFlow<WordStyle?>(null)
    val copiedWordStyle: StateFlow<WordStyle?> = _copiedWordStyle.asStateFlow()

    private val _reviewPlayerActiveOutputIndex = MutableStateFlow(0)
    val reviewPlayerActiveOutputIndex: StateFlow<Int> = _reviewPlayerActiveOutputIndex.asStateFlow()

    private val _fixEditorInitialTab = MutableStateFlow(0)
    val fixEditorInitialTab: StateFlow<Int> = _fixEditorInitialTab.asStateFlow()

    private val _isUpdatingSingleClip = MutableStateFlow(false)
    val isUpdatingSingleClip: StateFlow<Boolean> = _isUpdatingSingleClip.asStateFlow()

    private val undoStacks = mutableMapOf<String, ArrayDeque<Clip>>()
    private val redoStacks = mutableMapOf<String, ArrayDeque<Clip>>()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    val exportState: StateFlow<ExportState> = exportManager.exportState

    private val _trimExportState = MutableStateFlow<TrimExportState>(TrimExportState.Idle)
    val trimExportState: StateFlow<TrimExportState> = _trimExportState.asStateFlow()
    private var trimExportJob: CoroutineJob? = null

    private val _waveformState = MutableStateFlow<WaveformUiState>(WaveformUiState.Idle)
    val waveformState: StateFlow<WaveformUiState> = _waveformState.asStateFlow()
    private var waveformJob: CoroutineJob? = null
    private var lastWaveformSourceKey: String? = null

    // CAPTION STUDIO & QUEUE PREPARATION STATE
    private val _isStudioExporting = MutableStateFlow(false)
    val isStudioExporting: StateFlow<Boolean> = _isStudioExporting.asStateFlow()

    private val _studioExportProgress = MutableStateFlow(0)
    val studioExportProgress: StateFlow<Int> = _studioExportProgress.asStateFlow()

    private val _isPreparingQueue = MutableStateFlow(false)
    val isPreparingQueue: StateFlow<Boolean> = _isPreparingQueue.asStateFlow()
    private var preparationJob: CoroutineJob? = null
    private var studioExportObserverJob: CoroutineJob? = null

    private val _prepProgressFraction = MutableStateFlow(0f)
    val prepProgressFraction: StateFlow<Float> = _prepProgressFraction.asStateFlow()

    private val _prepStatusMessage = MutableStateFlow<String?>("Preparing clips...")
    val prepStatusMessage: StateFlow<String?> = _prepStatusMessage.asStateFlow()

    private val _isSelfTestOpen = MutableStateFlow(false)
    val isSelfTestOpen: StateFlow<Boolean> = _isSelfTestOpen.asStateFlow()

    private val _isHomeOpen = MutableStateFlow(true)
    val isHomeOpen: StateFlow<Boolean> = _isHomeOpen.asStateFlow()

    private val _isMyExportsOpen = MutableStateFlow(false)
    val isMyExportsOpen: StateFlow<Boolean> = _isMyExportsOpen.asStateFlow()

    private val _isSettingsDiagnosticsOpen = MutableStateFlow(false)
    val isSettingsDiagnosticsOpen: StateFlow<Boolean> = _isSettingsDiagnosticsOpen.asStateFlow()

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

    data class PendingMediaDelete(
        val intentSender: IntentSender,
        val pendingUris: List<String>,
        val pendingBytes: Long,
        val alreadyDeletedUris: List<String>,
        val alreadyFreedBytes: Long
    )

    private val _pendingMediaDelete = MutableStateFlow<PendingMediaDelete?>(null)
    val pendingMediaDelete: StateFlow<PendingMediaDelete?> = _pendingMediaDelete.asStateFlow()

    private val _isQueueScreenOpen = MutableStateFlow(false)
    val isQueueScreenOpen: StateFlow<Boolean> = _isQueueScreenOpen.asStateFlow()

    private val _selectedQueueJobId = MutableStateFlow<String?>(null)
    val selectedQueueJobId: StateFlow<String?> = _selectedQueueJobId.asStateFlow()

    private val _editingJobStep = MutableStateFlow<JobStepType?>(null)
    val editingJobStep: StateFlow<JobStepType?> = _editingJobStep.asStateFlow()

    private var editingOriginalJobSnapshot: QueuedJob? = null
    private var previousWizardJobSnapshot: Job? = null
    private var activeQueuedJobContextId: String? = null

    private val _isRunSettingsSheetOpen = MutableStateFlow(false)
    val isRunSettingsSheetOpen: StateFlow<Boolean> = _isRunSettingsSheetOpen.asStateFlow()

    private val _addedToQueueJobId = MutableStateFlow<String?>(null)
    val addedToQueueJobId: StateFlow<String?> = _addedToQueueJobId.asStateFlow()

    fun openSelfTest() {
        _isSelfTestOpen.value = true
    }

    fun closeSelfTest() {
        _isSelfTestOpen.value = false
    }

    init {
        AppErrorReporter.init(application)

        // Recover interrupted background queue jobs after any process kill & re-schedule if pending
        queueRepository.recoverInterruptedJobs()
        QueueScheduler.enqueueIfNeeded(application)

        viewModelScope.launch {
            jobRepository.recentProjects.collect {
                _unfinishedJob.value = jobRepository.mostRecentUnfinishedJob()
            }
        }

        // Restore step from persisted job if present
        currentJob.value?.let { job ->
            if (job.sourceUri.isNotBlank()) {
                clipPlayer.setSource(job.sourceUri)
                val restoredStep = wizardSteps.find { it.id == job.currentStepId } ?: WizardStep.CLIP
                _currentStep.value = restoredStep

                // Apply active clip bounds if available
                val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
                activeClip?.let {
                    clipPlayer.setClipBounds(it.startMs, it.endMs)
                }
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
        clipRangeDirtyInClipStep = false
        activeQueuedJobContextId = null
        _selectedImportVideo.value = null
        clipPlayer.stopAndClear()
        jobRepository.clearJob()
        _currentStep.value = WizardStep.IMPORT
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isQueueScreenOpen.value = false
        _selectedQueueJobId.value = null
        _isHomeOpen.value = false
    }

    fun continueUnfinishedJobFromHome() {
        val target = jobRepository.mostRecentUnfinishedJob() ?: return
        resumeProjectFromHome(target.id)
    }

    fun resumeProjectFromHome(projectId: String) {
        val resumed = jobRepository.resumeProject(projectId) ?: return
        cancelActiveTranscription(clearError = true)
        clipRangeDirtyInClipStep = false
        activeQueuedJobContextId = null
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isQueueScreenOpen.value = false
        _selectedQueueJobId.value = null
        _isHomeOpen.value = false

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
            if (activeClip != null && step != WizardStep.IMPORT && !resumed.inReviewStage) {
                val loopClip = step == WizardStep.CAPTIONS || step == WizardStep.LAYOUT || step == WizardStep.ZOOM || resumed.inStudioStage
                clipPlayer.setClipBounds(activeClip.startMs, activeClip.endMs, loop = loopClip)
                clipPlayer.seekTo(activeClip.startMs)
            }
            val effAudio = activeClip?.audioOverride ?: resumed.settings.audioSettings
            clipPlayer.setAudioPreview(effAudio.volumePct, effAudio.muted)
            if (resumed.inStudioStage || step == WizardStep.LAYOUT || step == WizardStep.ZOOM || step == WizardStep.OUTPUT) {
                applyCurrentLayoutEffect()
            }
        } else {
            _selectedImportVideo.value = null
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
        clipPlayer.pause()
        val job = currentJob.value
        if (job != null) {
            viewModelScope.launch { jobRepository.saveImmediately(job) }
        }
        _isQueueScreenOpen.value = false
        _selectedQueueJobId.value = null
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isHomeOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun doneToHome() {
        clipPlayer.pause()
        val job = currentJob.value
        if (job != null) {
            viewModelScope.launch { jobRepository.saveImmediately(job) }
        }
        activeQueuedJobContextId = null
        _isQueueScreenOpen.value = false
        _selectedQueueJobId.value = null
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isHomeOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun openMyExports() {
        _isHomeOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isQueueScreenOpen.value = false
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
        _isMyExportsOpen.value = false
        _isQueueScreenOpen.value = false
        _isSettingsDiagnosticsOpen.value = true
    }

    fun closeSettingsDiagnostics() {
        _isSettingsDiagnosticsOpen.value = false
        _isHomeOpen.value = true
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
            is916 = is916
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
                    queueRepository.markOutputsDeletedByUri(uriSet)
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
            queueRepository.markOutputsDeletedByUri(uriSet)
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
        if (_editingJobStep.value != null) return
        val video = _selectedImportVideo.value ?: return
        cancelActiveTranscription(clearError = true)
        clipRangeDirtyInClipStep = false
        _isHomeOpen.value = false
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
        job.clips.firstOrNull()?.let {
            clipPlayer.setClipBounds(it.startMs, it.endMs)
        }
        _currentStep.value = WizardStep.CLIP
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
        if (step != WizardStep.ZOOM) {
            clearTransientZoomPlaybackState()
        }
        _currentStep.value = step
        currentJob.value?.let { job ->
            jobRepository.updateJob(job.copy(currentStepId = step.id))
        }

        // Configure playback bounds based on step
        when (step) {
            WizardStep.IMPORT -> {
                clipPlayer.pause()
            }
            WizardStep.CLIP -> {
                val job = currentJob.value
                val activeClip = job?.clips?.find { it.id == job.activeClipId } ?: job?.clips?.firstOrNull()
                if (activeClip != null) {
                    clipPlayer.setClipBounds(activeClip.startMs, activeClip.endMs, loop = false)
                    clipPlayer.seekTo(activeClip.startMs)
                }
            }
            WizardStep.CAPTIONS -> {
                val job = currentJob.value
                val activeClip = job?.clips?.find { it.id == job.activeClipId } ?: job?.clips?.firstOrNull()
                if (activeClip != null) {
                    clipPlayer.setClipBounds(activeClip.startMs, activeClip.endMs, loop = true)
                    clipPlayer.seekTo(activeClip.startMs)
                }
            }
            WizardStep.LAYOUT -> {
                val job = currentJob.value
                val activeClip = job?.clips?.find { it.id == job.activeClipId } ?: job?.clips?.firstOrNull()
                if (activeClip != null) {
                    clipPlayer.setClipBounds(activeClip.startMs, activeClip.endMs, loop = true)
                    clipPlayer.seekTo(activeClip.startMs)
                }
                applyCurrentLayoutEffect()
            }
            WizardStep.ZOOM -> {
                val job = currentJob.value
                val activeClip = job?.clips?.find { it.id == job.activeClipId } ?: job?.clips?.firstOrNull()
                if (activeClip != null) {
                    clipPlayer.setClipBounds(activeClip.startMs, activeClip.endMs, loop = true)
                    clipPlayer.seekTo(activeClip.startMs)
                }
                ensureInitialZoomPlan()
                applyCurrentLayoutEffect()
            }
            WizardStep.OUTPUT -> {
                clipPlayer.clearClipBounds()
                applyCurrentLayoutEffect()
            }
        }

        val leftClipAfterBoundsChange = prevStep == WizardStep.CLIP && step != WizardStep.CLIP && clipRangeDirtyInClipStep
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
        clipPlayer.setClipBounds(clip.startMs, clip.endMs, loop = (_currentStep.value == WizardStep.CAPTIONS || job.inStudioStage))
        clipPlayer.seekTo(clip.startMs)
        val effAudio = clip.audioOverride ?: job.settings.audioSettings
        clipPlayer.setAudioPreview(effAudio.volumePct, effAudio.muted)
        if (job.inStudioStage || _currentStep.value == WizardStep.LAYOUT || _currentStep.value == WizardStep.ZOOM || _currentStep.value == WizardStep.OUTPUT) {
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

        // Clear transcript hash when bounds change so words are marked stale
        val updatedClips = job.clips.map {
            if (it.id == activeClipId) {
                it.copy(
                    startMs = clampedStart,
                    endMs = clampedEnd,
                    transcriptHash = null,
                    sourceHash = null
                )
            } else {
                it
            }
        }

        jobRepository.updateJob(job.copy(clips = updatedClips))
        clipPlayer.setClipBounds(clampedStart, clampedEnd)
        clipPlayer.updateCutPreviewLoopIfActive(clampedStart, clampedEnd, maxDuration)

        if (boundsChanged) {
            val wasRunning = autoTranscriptionJob?.isActive == true
            cancelActiveTranscription(clearError = true)
            if (_currentStep.value == WizardStep.CLIP) {
                clipRangeDirtyInClipStep = true
            } else if (wasRunning || _currentStep.value != WizardStep.IMPORT) {
                autoGenerateCaptionsIfNeeded(forceRestart = true)
            }
        }
    }

    fun setInToPlayhead() {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return
        val currentMs = clipPlayer.currentPositionMs.value
        if (currentMs < activeClip.endMs) {
            updateActiveClipBounds(currentMs, activeClip.endMs)
        }
    }

    fun setOutToPlayhead() {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return
        val currentMs = clipPlayer.currentPositionMs.value
        if (currentMs > activeClip.startMs) {
            updateActiveClipBounds(activeClip.startMs, currentMs)
        }
    }

    fun nudgeStart(deltaMs: Long) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return
        updateActiveClipBounds(activeClip.startMs + deltaMs, activeClip.endMs)
        clipPlayer.seekTo(activeClip.startMs + deltaMs)
    }

    fun nudgeEnd(deltaMs: Long) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return
        updateActiveClipBounds(activeClip.startMs, activeClip.endMs + deltaMs)
        clipPlayer.seekTo(activeClip.endMs + deltaMs)
    }

    fun checkEdges() {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return
        clipPlayer.startEdgeCheck(activeClip.startMs, activeClip.endMs)
    }

    fun addNewClipAtPlayhead(durationMs: Long = 30_000L) {
        val job = currentJob.value ?: return
        val playhead = clipPlayer.currentPositionMs.value
        val maxDuration = job.sourceDurationMs.coerceAtLeast(1000L)

        val start = playhead.coerceIn(0L, maxDuration - 1000L)
        val end = (start + durationMs).coerceAtMost(maxDuration)

        val newId = "clip_${UUID.randomUUID().toString().take(6)}"
        val newClip = Clip(
            id = newId,
            title = "Clip ${job.clips.size + 1}",
            startMs = start,
            endMs = end
        )

        val updatedList = job.clips + newClip
        jobRepository.updateJob(job.copy(clips = updatedList, activeClipId = newId))
        setActiveClip(newId)
        if (_currentStep.value == WizardStep.CLIP) {
            clipRangeDirtyInClipStep = true
        } else if (autoTranscriptionJob?.isActive == true) {
            autoGenerateCaptionsIfNeeded(forceRestart = true)
        }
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
        updateCaptionSettings { it.copy(templateId = templateId) }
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
        updateCaptionSettings {
            it.copy(
                positionX = x.coerceIn(0.05f, 0.95f),
                positionY = y.coerceIn(0.10f, 0.90f)
            )
        }
    }

    fun resetCaptionPosition() {
        setCaptionPosition(0.5f, 0.82f)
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
        jobRepository.updateJob(
            job.copy(settings = job.settings.copy(customWords = words))
        )
        if (wasRunning) {
            autoGenerateCaptionsIfNeeded(forceRestart = true)
        }
    }

    fun forceBreakBeforeWord(wordIndex: Int, clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetClipId = clipId ?: job.activeClipId
        val clip = job.clips.find { it.id == targetClipId } ?: return
        pushUndoSnapshot(clip)

        val updatedForcedBreaks = clip.manualBreaks.forcedBreaks + wordIndex
        val updatedForcedJoins = clip.manualBreaks.forcedJoins - wordIndex
        val newBreaks = clip.manualBreaks.copy(
            forcedBreaks = updatedForcedBreaks,
            forcedJoins = updatedForcedJoins
        )

        val updatedClips = job.clips.map { c ->
            if (c.id == clip.id) c.copy(manualBreaks = newBreaks, renderedSettingsHash = null) else c
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun forceJoinWithPrevious(wordIndex: Int, clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetClipId = clipId ?: job.activeClipId
        val clip = job.clips.find { it.id == targetClipId } ?: return
        pushUndoSnapshot(clip)

        val updatedForcedJoins = clip.manualBreaks.forcedJoins + wordIndex
        val updatedForcedBreaks = clip.manualBreaks.forcedBreaks - wordIndex
        val newBreaks = clip.manualBreaks.copy(
            forcedBreaks = updatedForcedBreaks,
            forcedJoins = updatedForcedJoins
        )

        val updatedClips = job.clips.map { c ->
            if (c.id == clip.id) c.copy(manualBreaks = newBreaks, renderedSettingsHash = null) else c
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun retimeWordStart(wordIndex: Int, newStartMs: Long, clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetClipId = clipId ?: job.activeClipId
        val clip = job.clips.find { it.id == targetClipId } ?: return
        if (wordIndex !in clip.words.indices) return

        pushUndoSnapshot(clip)
        val updatedWords = clip.words.mapIndexed { idx, w ->
            if (idx == wordIndex) w.copy(startMs = newStartMs) else w
        }
        val updatedClips = job.clips.map { c ->
            if (c.id == clip.id) c.copy(words = updatedWords, renderedSettingsHash = null) else c
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun replaceAllWordOccurrences(targetWord: String, replacementText: String, clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetClipId = clipId ?: job.activeClipId
        val clip = job.clips.find { it.id == targetClipId } ?: return

        pushUndoSnapshot(clip)
        val cleanTarget = targetWord.trim()
        val updatedWords = clip.words.map { w ->
            if (w.text.trim().equals(cleanTarget, ignoreCase = true)) {
                w.copy(text = replacementText)
            } else {
                w
            }
        }
        val updatedClips = job.clips.map { c ->
            if (c.id == clip.id) c.copy(words = updatedWords, renderedSettingsHash = null) else c
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
        _paritySavedMessage.value = "Updated all matching words in clip"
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
        if (prevMode != mode && (_currentStep.value != WizardStep.CLIP && _currentStep.value != WizardStep.IMPORT || wasRunning)) {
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

    private suspend fun transcribeClipRange(
        job: Job,
        paddedStart: Long,
        paddedEnd: Long,
        onProgress: (Float) -> Unit
    ): List<Word> {
        val cs = job.settings.captionSettings
        return if (cs.mode == TranscriptionMode.ONLINE_CLOUD) {
            val words = cloudTranscriptionProvider.transcribeOnline(
                clipAudioRange = ClipAudioRange(job.sourceUri, paddedStart, paddedEnd),
                customWords = job.settings.customWords,
                allowMobileData = cs.allowMobileData,
                onProgress = onProgress
            )
            _transcriptionDiagnostics.value = cloudTranscriptionProvider.lastDiagnostics
            words
        } else {
            val words = whisperProvider.transcribe(
                clipAudioRange = ClipAudioRange(job.sourceUri, paddedStart, paddedEnd),
                onProgress = onProgress
            )
            _transcriptionDiagnostics.value = whisperProvider.lastDiagnostics
            words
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
            PendingTranscriptionAction.PREPARE_STUDIO -> {
                prepareClipsAndOpenStudio()
            }
            PendingTranscriptionAction.ENQUEUE_REVIEW_FIRST -> {
                enqueueFromOutput(QueueMode.REVIEW_FIRST)
            }
            PendingTranscriptionAction.ENQUEUE_AUTO_EXPORT -> {
                enqueueFromOutput(QueueMode.AUTO_EXPORT)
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
        val expectedTranscriptHash = JobDependencyMap.computeTranscriptHash(job.sourceUri, clip, job.settings)
        val expectedSourceHash = JobDependencyMap.computeSourceHash(job.sourceUri, clip)
        return clip.transcriptHash != expectedTranscriptHash || clip.sourceHash != expectedSourceHash
    }

    fun cancelActiveTranscription(clearError: Boolean = false) {
        transcriptionGenerationId++
        autoTranscriptionJob?.cancel()
        autoTranscriptionJob = null
        activeTranscriptionSignature = null
        _isTranscribingClip.value = false
        _isWaitingForCaptionsReplan.value = false
        pendingZoomReplanClipId = null
        if (clearError || _clipTranscriptionState.value is ClipTranscriptionState.Running) {
            _clipTranscriptionState.value = ClipTranscriptionState.Idle
            _transcriptionStatusMessage.value = null
        }
    }

    /**
     * Automatically transcribes all clips in the job whose transcript hash is missing or stale,
     * one clip at a time in the background. Skips clips whose words hash already matches.
     */
    fun autoGenerateCaptionsIfNeeded(forceRestart: Boolean = false) {
        val job = currentJob.value ?: return
        if (!job.settings.captionSettings.enabled) return
        if (!isModelReadyForAutoTranscription(job)) return

        val staleClips = job.clips.filter { clipNeedsTranscription(job, it) }
        if (staleClips.isEmpty()) {
            val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
            val activeWords = activeClip?.words?.count { !it.outsideClip } ?: 0
            val totalWords = job.clips.sumOf { c -> c.words.count { !it.outsideClip } }
            _clipTranscriptionState.value = ClipTranscriptionState.Success(
                wordCount = activeWords,
                isSpeechEmpty = activeWords == 0,
                totalJobWords = totalWords
            )
            _transcriptionStatusMessage.value = if (totalWords == 0) {
                "No speech detected in this clip"
            } else {
                "Captions ready: $activeWords words"
            }
            if (_isWaitingForCaptionsReplan.value) {
                val targetId = pendingZoomReplanClipId
                _isWaitingForCaptionsReplan.value = false
                pendingZoomReplanClipId = null
                performZoomPlanNow(targetId)
            }
            return
        }

        val signature = buildString {
            append(job.id).append('|').append(job.sourceUri)
            append('|').append(job.settings.captionSettings.mode)
            append('|').append(job.settings.captionSettings.quality)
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
                    val activeClip = newestJob.clips.find { it.id == newestJob.activeClipId } ?: newestJob.clips.firstOrNull()
                    val activeWords = activeClip?.words?.count { !it.outsideClip } ?: 0
                    val totalWords = newestJob.clips.sumOf { c -> c.words.count { !it.outsideClip } }
                    _clipTranscriptionState.value = ClipTranscriptionState.Success(
                        wordCount = activeWords,
                        isSpeechEmpty = activeWords == 0,
                        totalJobWords = totalWords
                    )
                    _transcriptionStatusMessage.value = if (totalWords == 0) {
                        "No speech detected in this clip"
                    } else {
                        "Captions ready: $activeWords words"
                    }
                    if (_isWaitingForCaptionsReplan.value) {
                        val targetId = pendingZoomReplanClipId
                        _isWaitingForCaptionsReplan.value = false
                        pendingZoomReplanClipId = null
                        performZoomPlanNow(targetId)
                    }
                }
            } catch (ce: CancellationException) {
                if (genId == transcriptionGenerationId) {
                    _isWaitingForCaptionsReplan.value = false
                    pendingZoomReplanClipId = null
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
     * Transcribes the active clip right inside the Captions/Review step so the user can preview real words.
     */
    fun generateCaptionsForActiveClip() {
        transcribeClipById(clipId = null, clearTranscriptHash = false)
    }

    fun generateCaptionsForClip(clipId: String?) {
        transcribeClipById(clipId = clipId, clearTranscriptHash = false)
    }

    fun retryCaptions() {
        val job = currentJob.value ?: return
        val failedClipId = (_clipTranscriptionState.value as? ClipTranscriptionState.Error)?.clipId
            ?: job.activeClipId.takeIf { it.isNotBlank() }
            ?: job.clips.firstOrNull()?.id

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
                    val updatedTarget = newestJob.clips.find { it.id == targetClip.id } ?: targetClip
                    val insideCount = updatedTarget.words.count { !it.outsideClip }
                    val totalWords = newestJob.clips.sumOf { c -> c.words.count { !it.outsideClip } }
                    _clipTranscriptionState.value = ClipTranscriptionState.Success(
                        wordCount = insideCount,
                        isSpeechEmpty = insideCount == 0,
                        totalJobWords = totalWords
                    )
                    _transcriptionStatusMessage.value = if (insideCount == 0) {
                        "No speech detected in this clip"
                    } else {
                        "Captions ready: $insideCount words"
                    }
                    if (_isWaitingForCaptionsReplan.value &&
                        (pendingZoomReplanClipId == null || pendingZoomReplanClipId == targetClip.id)
                    ) {
                        val targetReplan = pendingZoomReplanClipId
                        _isWaitingForCaptionsReplan.value = false
                        pendingZoomReplanClipId = null
                        performZoomPlanNow(targetReplan)
                    }
                }
            } catch (ce: CancellationException) {
                if (genId == transcriptionGenerationId) {
                    _isWaitingForCaptionsReplan.value = false
                    pendingZoomReplanClipId = null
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
        val modeLabel = if (activeMode == TranscriptionMode.ONLINE_CLOUD) {
            "Online (${networkMonitor.currentStatus().label})"
        } else {
            "On-device (${whisperModelManager.selectedModelId.value})"
        }

        if (genId == transcriptionGenerationId) {
            _transcriptionProgress.value = 0f
            _clipTranscriptionState.value = ClipTranscriptionState.Running(
                progress = 0f,
                modeLabel = modeLabel,
                clipIndex = clipIndex,
                totalClips = totalClips,
                clipId = freshClip.id
            )
            _transcriptionStatusMessage.value = "Transcribing 0% (clip $clipIndex of $totalClips)"
        }

        return try {
            val paddedStart = (freshClip.startMs - SentenceSnapper.PADDING_MS).coerceAtLeast(0L)
            val rawPaddedEnd = freshClip.endMs + SentenceSnapper.PADDING_MS
            val paddedEnd = if (latestJob.sourceDurationMs > 0L) rawPaddedEnd.coerceAtMost(latestJob.sourceDurationMs) else rawPaddedEnd

            val rawWords = transcribeClipRange(
                job = latestJob,
                paddedStart = paddedStart,
                paddedEnd = paddedEnd,
                onProgress = { p ->
                    if (genId == transcriptionGenerationId) {
                        val clamped = p.coerceIn(0f, 1f)
                        _transcriptionProgress.value = clamped
                        _clipTranscriptionState.value = ClipTranscriptionState.Running(
                            progress = clamped,
                            modeLabel = modeLabel,
                            clipIndex = clipIndex,
                            totalClips = totalClips,
                            clipId = freshClip.id
                        )
                        _transcriptionStatusMessage.value =
                            "Transcribing ${(clamped * 100f).toInt()}% (clip $clipIndex of $totalClips)"
                    }
                }
            )

            kotlin.coroutines.coroutineContext.ensureActive()
            if (genId != transcriptionGenerationId) return false

            val words = SentenceSnapper.tagWordsForClipBounds(
                wordsRelativeToPaddedStart = rawWords,
                paddedStartMs = paddedStart,
                clipStartMs = freshClip.startMs,
                clipEndMs = freshClip.endMs
            )

            val newestJob = currentJob.value ?: latestJob
            if (newestJob.id != latestJob.id) return false

            val (outW, outH) = SharpnessMeter.outputDimensions(newestJob.settings.resolution, newestJob.settings.aspect)
            val shouldPlanZoomNow = newestJob.settings.zoomSettings.mode == ZoomMode.AUTO &&
                (_isWaitingForCaptionsReplan.value &&
                    (pendingZoomReplanClipId == null || pendingZoomReplanClipId == freshClip.id))

            val updatedClips = newestJob.clips.map {
                if (it.id == freshClip.id) {
                    val suggestedTitle = if (it.hookTitle.text.isBlank()) HookTitleSuggester.suggest(words) else it.hookTitle.text
                    val plannedZooms = when {
                        newestJob.settings.zoomSettings.mode == ZoomMode.AUTO && (it.zoomMoments.isEmpty() || shouldPlanZoomNow) -> {
                            val manual = it.zoomMoments.filter { m -> !m.auto }
                            val activeLayout = it.layoutOverride ?: newestJob.settings.layout
                            val cap = SharpnessMeter.softZoomCapScale(activeLayout, newestJob.sourceWidth, newestJob.sourceHeight, outW, outH)
                            val auto = AutoZoomPlanner.plan(
                                words = words,
                                clipDurationMs = (it.endMs - it.startMs).coerceAtLeast(1000L),
                                settings = newestJob.settings.zoomSettings,
                                softCapScale = cap
                            )
                            ZoomMath.relinkMoments(manual + auto)
                        }
                        else -> it.zoomMoments
                    }
                    it.copy(
                        words = words,
                        sourceHash = expectedSourceHash,
                        transcriptHash = expectedTranscriptHash,
                        hookTitle = it.hookTitle.copy(text = suggestedTitle),
                        zoomMoments = plannedZooms
                    )
                } else it
            }
            jobRepository.updateJob(newestJob.copy(clips = updatedClips))
            if (shouldPlanZoomNow && pendingZoomReplanClipId == freshClip.id) {
                _isWaitingForCaptionsReplan.value = false
                pendingZoomReplanClipId = null
            }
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
                _isWaitingForCaptionsReplan.value = false
                pendingZoomReplanClipId = null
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

    // WORD EDITING ACTIONS
    fun updateWordInActiveClip(index: Int, updatedWord: Word) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return
        if (index !in activeClip.words.indices) return

        val newWords = activeClip.words.toMutableList()
        newWords[index] = updatedWord
        val updatedClips = job.clips.map {
            if (it.id == activeClip.id) it.copy(words = newWords) else it
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun deleteWordInActiveClip(index: Int) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return
        if (index !in activeClip.words.indices) return

        val newWords = activeClip.words.toMutableList().apply { removeAt(index) }
        val updatedClips = job.clips.map {
            if (it.id == activeClip.id) it.copy(words = newWords) else it
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun mergeWordsInActiveClip(index1: Int, index2: Int) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return
        if (index1 !in activeClip.words.indices || index2 !in activeClip.words.indices) return

        val w1 = activeClip.words[index1]
        val w2 = activeClip.words[index2]
        val mergedWord = Word(
            text = "${w1.text} ${w2.text}",
            startMs = minOf(w1.startMs, w2.startMs),
            endMs = maxOf(w1.endMs, w2.endMs)
        )

        val newWords = activeClip.words.toMutableList()
        newWords[index1] = mergedWord
        newWords.removeAt(index2)

        val updatedClips = job.clips.map {
            if (it.id == activeClip.id) it.copy(words = newWords) else it
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun reTranscribeActiveClip() {
        transcribeClipById(clipId = null, clearTranscriptHash = true)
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

    fun softZoomCapForClip(clip: Clip?, job: Job? = currentJob.value): Float {
        val safeJob = job ?: return 1.6f
        val (outW, outH) = SharpnessMeter.outputDimensions(safeJob.settings.resolution, safeJob.settings.aspect)
        val activeLayout = clip?.layoutOverride ?: safeJob.settings.layout
        return SharpnessMeter.softZoomCapScale(
            layout = activeLayout,
            srcW = safeJob.sourceWidth,
            srcH = safeJob.sourceHeight,
            outW = outW,
            outH = outH
        )
    }

    private fun effectiveZoomCapForClip(clip: Clip?, job: Job? = currentJob.value): Float {
        return maxOf(AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE, softZoomCapForClip(clip, job))
    }

    private fun clampMomentToCap(moment: ZoomMoment, cap: Float): ZoomMoment {
        val safeCap = maxOf(AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE, cap.coerceIn(1.0f, 2.0f))
        val isZoomOutType = moment.type == ZoomType.ZOOM_OUT || moment.type == ZoomType.PULL_BACK
        return if (isZoomOutType) {
            val clampedFrom = moment.fromScale.coerceIn(AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE, safeCap)
            val (fx, fy) = ZoomMath.clampFocus(moment.focusX, moment.focusY, clampedFrom)
            moment.copy(fromScale = clampedFrom, toScale = 1.0f, focusX = fx, focusY = fy)
        } else {
            val clampedTo = moment.toScale.coerceIn(AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE, safeCap)
            val (fx, fy) = ZoomMath.clampFocus(moment.focusX, moment.focusY, clampedTo)
            moment.copy(toScale = clampedTo, focusX = fx, focusY = fy)
        }
    }

    private fun clampClipZoomMoments(clip: Clip, job: Job): Clip {
        if (clip.zoomMoments.isEmpty()) return clip
        val cap = softZoomCapForClip(clip, job)
        val clamped = clip.zoomMoments.map { clampMomentToCap(it, cap) }
        val relinked = ZoomMath.relinkMoments(clamped)
        return if (relinked != clip.zoomMoments) {
            clip.copy(zoomMoments = relinked, renderedSettingsHash = null)
        } else {
            clip
        }
    }

    private fun enforceZoomCapAcrossJob(job: Job): Job {
        val clampedClips = job.clips.map { clampClipZoomMoments(it, job) }
        return if (clampedClips != job.clips) job.copy(clips = clampedClips) else job
    }

    fun updateSettings(settings: JobSettings) {
        val job = currentJob.value ?: return
        val updated = enforceZoomCapAcrossJob(job.copy(settings = settings))
        jobRepository.updateJob(updated)
        applyCurrentLayoutEffect()
    }

    fun updatePanAndZoom(panX: Float, panY: Float, zoom: Float) {
        val job = currentJob.value ?: return
        val updated = job.settings.copy(
            panX = panX.coerceIn(0f, 1f),
            panY = panY.coerceIn(0f, 1f),
            zoomFactor = zoom.coerceIn(1.0f, 3.5f)
        )
        jobRepository.updateJob(job.copy(settings = updated))
    }

    fun resetPanAndZoom() {
        updatePanAndZoom(0.5f, 0.5f, 1.0f)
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

    fun updateAspect(aspect: AspectRatio) {
        val job = currentJob.value ?: return
        val updatedSettings = job.settings.copy(
            aspect = aspect,
            aspectRatio = aspect.shortLabel
        )
        val updated = enforceZoomCapAcrossJob(job.copy(settings = updatedSettings))
        jobRepository.updateJob(updated)
        applyCurrentLayoutEffect()
    }

    fun updateActiveLayout(layout: Layout) {
        val job = currentJob.value ?: return
        val clipId = _selectedLayoutClipId.value
        val preUpdated = if (clipId == null) {
            job.copy(settings = job.settings.copy(layout = layout))
        } else {
            val updatedClips = job.clips.map { clip ->
                if (clip.id == clipId) clip.copy(layoutOverride = layout) else clip
            }
            job.copy(clips = updatedClips)
        }
        jobRepository.updateJob(enforceZoomCapAcrossJob(preUpdated))
        applyCurrentLayoutEffect()
    }

    fun toggleCustomizeClip(clipId: String, customize: Boolean) {
        val job = currentJob.value ?: return
        val updatedClips = job.clips.map { clip ->
            if (clip.id == clipId) {
                clip.copy(layoutOverride = if (customize) (clip.layoutOverride ?: job.settings.layout) else null)
            } else clip
        }
        jobRepository.updateJob(enforceZoomCapAcrossJob(job.copy(clips = updatedClips)))
        applyCurrentLayoutEffect()
    }

    fun resetClipLayoutToDefault(clipId: String) {
        toggleCustomizeClip(clipId, false)
    }

    fun saveCurrentLayoutAsRecipe(name: String) {
        val job = currentJob.value ?: return
        val activeLayout = job.settings.layout
        val (window: VideoWindow, bg: Background) = when (activeLayout) {
            is Layout.Fit -> activeLayout.resolvedWindow() to activeLayout.background
            is Layout.Fill -> activeLayout.resolvedWindow() to (Background.Blur(0.6f) as Background)
            is Layout.Split -> VideoWindow() to (Background.Blur(0.6f) as Background)
        }
        val recipe = Recipe(
            name = name.ifBlank { "Recipe ${queueRepository.recipes.value.size + 1}" },
            videoWindow = window,
            background = bg,
            aspect = job.settings.aspect,
            resolution = job.settings.resolution,
            captionsEnabled = job.settings.captionSettings.enabled,
            captionQuality = job.settings.captionSettings.quality,
            captionTemplateId = job.settings.captionSettings.templateId,
            zoomMode = job.settings.zoomSettings.mode,
            zoomIntensity = job.settings.zoomSettings.intensity,
            textCardsEnabled = job.settings.zoomSettings.textCardsEnabled,
            textCardsPace = job.settings.zoomSettings.textCardsPace,
            audioSettings = job.settings.audioSettings,
            sharpeningMode = job.settings.sharpeningMode,
            sharpeningCustomPct = job.settings.sharpeningCustomPct,
            encodingQuality = job.settings.encodingQuality,
            useHevc = job.settings.useHevc
        )
        val updatedRecipes = job.recipes + recipe
        jobRepository.updateJob(job.copy(recipes = updatedRecipes))
        queueRepository.saveRecipe(recipe)
        _paritySavedMessage.value = "Saved recipe: ${recipe.name}"
    }

    fun applyRecipe(recipe: Recipe) {
        val (resolvedBg, notice) = com.example.util.BackgroundStorageHelper.resolveBackground(getApplication(), recipe.background)
        if (notice != null) {
            _paritySavedMessage.value = notice
        }
        val newLayout = Layout.Fit(
            window = recipe.videoWindow,
            background = resolvedBg
        )
        val job = currentJob.value ?: return
        val updatedSettings = job.settings.copy(
            layout = newLayout,
            sharpeningMode = recipe.sharpeningMode,
            sharpeningCustomPct = recipe.sharpeningCustomPct,
            encodingQuality = recipe.encodingQuality,
            useHevc = recipe.useHevc
        )
        jobRepository.updateJob(enforceZoomCapAcrossJob(job.copy(settings = updatedSettings)))
        applyCurrentLayoutEffect()
    }

    fun deleteRecipe(recipeId: String) {
        val job = currentJob.value ?: return
        val updatedRecipes = job.recipes.filter { it.id != recipeId }
        jobRepository.updateJob(job.copy(recipes = updatedRecipes))
    }

    fun clearLayoutFallbackMessage() {
        _layoutFallbackMessage.value = null
    }

    fun applyCurrentLayoutEffect(overrideZoomEnabled: Boolean? = null) {
        val job = currentJob.value ?: return
        val clipId = if (_currentStep.value == WizardStep.ZOOM || job.reviewOpenFixEditor) {
            _selectedZoomClipId.value ?: job.activeClipId
        } else {
            _selectedLayoutClipId.value ?: job.activeClipId
        }
        val clip = job.clips.find { it.id == clipId } ?: job.clips.firstOrNull()
        val activeLayout = clip?.layoutOverride ?: job.settings.layout
        val aspect = job.settings.aspect

        val (outW, outH) = SharpnessMeter.outputDimensions(job.settings.resolution, aspect)
        val scalerResolution = DevicePerformance.resolveScalerQuality(getApplication(), job.settings.performanceMode)
        try {
            val zoomGate = overrideZoomEnabled ?: _isPreviewZoomEnabled.value
            val activeTestZoom = _testZoomMoment.value
            val shouldApplyZoom = zoomGate &&
                (_currentStep.value == WizardStep.ZOOM ||
                    _currentStep.value == WizardStep.OUTPUT ||
                    job.inStudioStage ||
                    job.reviewOpenFixEditor) &&
                activeLayout !is Layout.Split

            val momentsToApply = when {
                !shouldApplyZoom -> null
                activeTestZoom != null -> listOf(activeTestZoom)
                else -> clip?.zoomMoments
            }
            val effectsList = mutableListOf<androidx.media3.common.Effect>()

            effectsList.add(
                com.example.export.LayoutGlEffect(
                    layout = activeLayout,
                    outputWidth = outW,
                    outputHeight = outH,
                    aspect = aspect,
                    zoomMoments = momentsToApply,
                    scalerQuality = scalerResolution.quality,
                    sharpeningMode = job.settings.sharpeningMode,
                    sharpeningCustomPct = job.settings.sharpeningCustomPct,
                    onFallback = { msg -> _layoutFallbackMessage.value = msg },
                    bypassSoftCap = activeTestZoom != null,
                    clipStartOffsetMs = clip?.startMs ?: 0L
                )
            )

            val audioSettings = clip?.audioOverride ?: job.settings.audioSettings
            if (audioSettings.videoFadeInBlack || audioSettings.videoFadeOutBlack) {
                val clipDurMs = ((clip?.endMs ?: job.sourceDurationMs) - (clip?.startMs ?: 0L)).coerceAtLeast(1000L)
                effectsList.add(
                    FadeVideoEffect(
                        clipDurationMs = clipDurMs,
                        fadeInBlack = audioSettings.videoFadeInBlack,
                        fadeOutBlack = audioSettings.videoFadeOutBlack
                    )
                )
            }
            clipPlayer.setVideoEffects(effectsList)
            clipPlayer.setAudioPreview(audioSettings.volumePct, audioSettings.muted)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            val msg = "Preview layout effect failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
            AppErrorReporter.report("MainViewModel", e, msg, AppErrorSeverity.WARNING)
            _layoutFallbackMessage.value = msg
        }
    }

    // -------------------------------------------------------------
    // ZOOM STEP STATE & ACTIONS
    // -------------------------------------------------------------

    private fun clearTransientZoomPlaybackState() {
        testZoomClearJob?.cancel()
        testZoomClearJob = null
        _testZoomMoment.value = null
        _isLoopingZoomMoment.value = false
        clipPlayer.clearMomentLoopBounds()
    }

    fun selectZoomClip(clipId: String?) {
        clearTransientZoomPlaybackState()
        _selectedZoomClipId.value = clipId
        if (clipId != null) {
            val clip = currentJob.value?.clips?.find { it.id == clipId }
            clip?.let {
                clipPlayer.setClipBounds(it.startMs, it.endMs, loop = true)
                clipPlayer.seekTo(it.startMs)
            }
        }
        applyCurrentLayoutEffect()
    }

    fun selectZoomMoment(momentId: String?) {
        _selectedZoomMomentId.value = momentId
        if (_isLoopingZoomMoment.value && momentId != null) {
            val job = currentJob.value ?: return
            val clipId = _selectedZoomClipId.value ?: job.activeClipId
            val clip = job.clips.find { it.id == clipId } ?: job.clips.firstOrNull() ?: return
            val moment = clip.zoomMoments.find { it.id == momentId } ?: return
            val loopStart = clip.startMs + (moment.startMs - 500L).coerceAtLeast(0L)
            val loopEnd = (clip.startMs + moment.endMs + 300L).coerceAtMost(clip.endMs)
            clipPlayer.setMomentLoopBounds(loopStart, loopEnd)
        }
    }

    fun playZoomMoment(clipId: String, moment: ZoomMoment) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        _selectedZoomMomentId.value = moment.id
        val seekRel = (moment.startMs - 500L).coerceAtLeast(0L)
        val seekPos = clip.startMs + seekRel
        if (_isLoopingZoomMoment.value) {
            val loopEnd = (clip.startMs + moment.endMs + 300L).coerceAtMost(clip.endMs)
            clipPlayer.setMomentLoopBounds(seekPos, loopEnd)
        }
        clipPlayer.seekTo(seekPos)
        clipPlayer.play()
    }

    fun toggleLoopSelectedZoomMoment(enabled: Boolean) {
        _isLoopingZoomMoment.value = enabled
        if (!enabled) {
            clipPlayer.clearMomentLoopBounds()
            return
        }
        val job = currentJob.value ?: return
        val clipId = _selectedZoomClipId.value ?: job.activeClipId
        val clip = job.clips.find { it.id == clipId } ?: job.clips.firstOrNull() ?: return
        val selectedId = _selectedZoomMomentId.value
        val moment = clip.zoomMoments.find { it.id == selectedId } ?: clip.zoomMoments.firstOrNull()
        if (moment != null) {
            playZoomMoment(clip.id, moment)
        }
    }

    fun triggerTestZoom() {
        val job = currentJob.value ?: return
        val clipId = _selectedZoomClipId.value ?: job.activeClipId
        val clip = job.clips.find { it.id == clipId } ?: job.clips.firstOrNull() ?: return
        val clipDurationMs = (clip.endMs - clip.startMs).coerceAtLeast(1500L)
        val relPlayhead = (clipPlayer.currentPositionMs.value - clip.startMs)
            .coerceIn(0L, (clipDurationMs - 1500L).coerceAtLeast(0L))

        val demoMoment = ZoomMoment(
            id = "test_zoom_demo",
            startMs = relPlayhead,
            durationMs = 250L,
            type = ZoomType.PUNCH,
            fromScale = 1.0f,
            toScale = 1.5f,
            holdMs = 950L,
            returnToStart = true,
            focusX = 0.5f,
            focusY = 0.5f,
            auto = false,
            enabled = true
        )

        testZoomClearJob?.cancel()
        _isPreviewZoomEnabled.value = true
        _testZoomMoment.value = demoMoment
        applyCurrentLayoutEffect(overrideZoomEnabled = true)
        clipPlayer.seekTo(clip.startMs + relPlayhead)
        clipPlayer.play()

        testZoomClearJob = viewModelScope.launch {
            delay(1650L)
            _testZoomMoment.value = null
            applyCurrentLayoutEffect()
        }
    }

    fun togglePreviewZoom() {
        val next = !_isPreviewZoomEnabled.value
        if (!next) {
            testZoomClearJob?.cancel()
            _testZoomMoment.value = null
        }
        _isPreviewZoomEnabled.value = next
        applyCurrentLayoutEffect()
    }

    fun toggleFpsCounter() {
        _showFpsCounter.value = !_showFpsCounter.value
    }

    fun updateZoomSettings(transform: (ZoomSettings) -> ZoomSettings) {
        val job = currentJob.value ?: return
        val updated = transform(job.settings.zoomSettings)
        jobRepository.updateJob(job.copy(settings = job.settings.copy(zoomSettings = updated)))
        applyCurrentLayoutEffect()
    }

    fun setZoomMode(mode: ZoomMode) {
        updateZoomSettings { it.copy(mode = mode) }
        if (mode == ZoomMode.AUTO) {
            ensureInitialZoomPlan()
        }
        applyCurrentLayoutEffect()
    }

    fun setZoomIntensity(intensity: ZoomIntensity) {
        updateZoomSettings { it.copy(intensity = intensity) }
        applyCurrentLayoutEffect()
    }

    fun setZoomStrength(strength: ZoomStrength) {
        updateZoomSettings { it.copy(strength = strength) }
        val job = currentJob.value ?: return
        if (job.settings.zoomSettings.mode == ZoomMode.AUTO) {
            val targetId = _selectedZoomClipId.value
            val (outW, outH) = SharpnessMeter.outputDimensions(job.settings.resolution, job.settings.aspect)
            val updatedClips = job.clips.map { clip ->
                if (targetId == null || clip.id == targetId) {
                    val hasWords = clip.words.any { !it.outsideClip }
                    val durationMs = (clip.endMs - clip.startMs).coerceAtLeast(1000L)
                    val activeLayout = clip.layoutOverride ?: job.settings.layout
                    val cap = SharpnessMeter.softZoomCapScale(activeLayout, job.sourceWidth, job.sourceHeight, outW, outH)
                    val manualMoments = clip.zoomMoments.filter { !it.auto }
                    val replannedAuto = when {
                        hasWords -> AutoZoomPlanner.plan(clip.words, durationMs, job.settings.zoomSettings, softCapScale = cap)
                        clip.zoomMoments.any { it.auto } -> AutoZoomPlanner.planFallbackMoments(
                            clipDurationMs = durationMs,
                            settings = job.settings.zoomSettings,
                            softCapScale = cap,
                            clipId = clip.id
                        )
                        else -> emptyList()
                    }
                    clip.copy(
                        zoomMoments = ZoomMath.relinkMoments(manualMoments + replannedAuto),
                        renderedSettingsHash = null
                    )
                } else {
                    clip
                }
            }
            jobRepository.updateJob(job.copy(clips = updatedClips))
        }
        applyCurrentLayoutEffect()
    }

    fun setZoomOutput(output: ZoomOutputOption) {
        updateZoomSettings { it.copy(output = output) }
    }

    fun ensureInitialZoomPlan() {
        val job = currentJob.value ?: return
        if (job.settings.zoomSettings.mode != ZoomMode.AUTO) return

        val needsPlan = job.clips.any { it.zoomMoments.isEmpty() && it.words.any { w -> !w.outsideClip } }
        if (!needsPlan) return

        val (outW, outH) = SharpnessMeter.outputDimensions(job.settings.resolution, job.settings.aspect)
        val updatedClips = job.clips.map { clip ->
            if (clip.zoomMoments.isEmpty() && clip.words.any { !it.outsideClip }) {
                val durationMs = clip.endMs - clip.startMs
                val activeLayout = clip.layoutOverride ?: job.settings.layout
                val cap = SharpnessMeter.softZoomCapScale(activeLayout, job.sourceWidth, job.sourceHeight, outW, outH)
                val autoMoments = AutoZoomPlanner.plan(clip.words, durationMs, job.settings.zoomSettings, softCapScale = cap)
                clip.copy(zoomMoments = autoMoments, renderedSettingsHash = null)
            } else {
                clip
            }
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
        applyCurrentLayoutEffect()
    }

    fun generateZoomPlan(clipId: String?) {
        val isTranscriptRunning = _clipTranscriptionState.value is ClipTranscriptionState.Running ||
            autoTranscriptionJob?.isActive == true
        if (isTranscriptRunning) {
            pendingZoomReplanClipId = clipId
            _isWaitingForCaptionsReplan.value = true
            return
        }
        _isWaitingForCaptionsReplan.value = false
        pendingZoomReplanClipId = null
        performZoomPlanNow(clipId)
    }

    private fun performZoomPlanNow(clipId: String?) {
        val job = currentJob.value ?: return
        val settings = job.settings.zoomSettings
        val (outW, outH) = SharpnessMeter.outputDimensions(job.settings.resolution, job.settings.aspect)

        val updatedClips = job.clips.map { clip ->
            if (clipId == null || clip.id == clipId) {
                pushUndoSnapshot(clip)
                val manualMoments = clip.zoomMoments.filter { !it.auto }
                val durationMs = clip.endMs - clip.startMs
                val activeLayout = clip.layoutOverride ?: job.settings.layout
                val cap = SharpnessMeter.softZoomCapScale(activeLayout, job.sourceWidth, job.sourceHeight, outW, outH)
                val autoMoments = AutoZoomPlanner.plan(clip.words, durationMs, settings, softCapScale = cap)
                val merged = ZoomMath.relinkMoments(manualMoments + autoMoments)
                clip.copy(zoomMoments = merged, renderedSettingsHash = null)
            } else {
                clip
            }
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
        applyCurrentLayoutEffect()
    }

    fun generateEvenlySpacedZooms(clipId: String? = null) {
        val job = currentJob.value ?: return
        val settings = job.settings.zoomSettings.let {
            if (it.mode == ZoomMode.OFF) it.copy(mode = ZoomMode.AUTO) else it
        }
        if (settings != job.settings.zoomSettings) {
            jobRepository.updateJob(job.copy(settings = job.settings.copy(zoomSettings = settings)))
        }
        val latestJob = currentJob.value ?: job
        val (outW, outH) = SharpnessMeter.outputDimensions(latestJob.settings.resolution, latestJob.settings.aspect)

        var firstNewMomentId: String? = null
        val updatedClips = latestJob.clips.map { clip ->
            if (clipId == null || clip.id == clipId) {
                pushUndoSnapshot(clip)
                val manualMoments = clip.zoomMoments.filter { !it.auto }
                val durationMs = (clip.endMs - clip.startMs).coerceAtLeast(1000L)
                val activeLayout = clip.layoutOverride ?: latestJob.settings.layout
                val cap = SharpnessMeter.softZoomCapScale(activeLayout, latestJob.sourceWidth, latestJob.sourceHeight, outW, outH)
                val fallbackMoments = AutoZoomPlanner.planFallbackMoments(
                    clipDurationMs = durationMs,
                    settings = settings,
                    softCapScale = cap,
                    clipId = clip.id
                )
                val merged = ZoomMath.relinkMoments(manualMoments + fallbackMoments)
                if (firstNewMomentId == null) {
                    firstNewMomentId = merged.firstOrNull()?.id
                }
                clip.copy(zoomMoments = merged, renderedSettingsHash = null)
            } else {
                clip
            }
        }
        jobRepository.updateJob(latestJob.copy(clips = updatedClips))
        if (firstNewMomentId != null) {
            _selectedZoomMomentId.value = firstNewMomentId
        }
        applyCurrentLayoutEffect()
    }

    fun toggleMomentEnabled(clipId: String, momentId: String) {
        val job = currentJob.value ?: return
        val updatedClips = job.clips.map { clip ->
            if (clip.id == clipId) {
                pushUndoSnapshot(clip)
                val updatedMoments = clip.zoomMoments.map { moment ->
                    if (moment.id == momentId) moment.copy(enabled = !moment.enabled) else moment
                }
                clip.copy(zoomMoments = ZoomMath.relinkMoments(updatedMoments), renderedSettingsHash = null)
            } else clip
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
        applyCurrentLayoutEffect()
    }

    fun updateMoment(clipId: String, updatedMoment: ZoomMoment) {
        val job = currentJob.value ?: return
        val updatedClips = job.clips.map { clip ->
            if (clip.id == clipId) {
                pushUndoSnapshot(clip)
                val cap = effectiveZoomCapForClip(clip, job)
                val cappedMoment = clampMomentToCap(updatedMoment, cap)
                val updatedMoments = clip.zoomMoments.map { moment ->
                    if (moment.id == cappedMoment.id) cappedMoment else moment
                }
                clip.copy(zoomMoments = ZoomMath.relinkMoments(updatedMoments), renderedSettingsHash = null)
            } else clip
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
        applyCurrentLayoutEffect()
    }

    fun replaceMomentType(clipId: String, momentId: String, newType: ZoomType) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val target = clip.zoomMoments.find { it.id == momentId } ?: return
        val cap = effectiveZoomCapForClip(clip, job)
        val targetStrength = job.settings.zoomSettings.strength.targetScale

        val (newFromScale, newToScale) = when (newType) {
            ZoomType.SLOW_PUSH -> 1.0f to maxOf(1.12f, targetStrength * 0.92f).coerceIn(1.12f, cap)
            ZoomType.ZOOM_IN -> 1.0f to maxOf(1.25f, targetStrength).coerceIn(1.12f, cap)
            ZoomType.PUNCH -> 1.0f to maxOf(1.30f, targetStrength + 0.05f).coerceIn(1.12f, cap)
            ZoomType.ZOOM_OUT -> maxOf(1.25f, targetStrength).coerceIn(1.12f, cap) to 1.0f
            ZoomType.PULL_BACK -> maxOf(1.25f, targetStrength).coerceIn(1.12f, cap) to 1.0f
        }
        val returnToStart = when (newType) {
            ZoomType.ZOOM_IN, ZoomType.PUNCH, ZoomType.SLOW_PUSH -> true
            ZoomType.ZOOM_OUT, ZoomType.PULL_BACK -> false
        }
        val duration = when (newType) {
            ZoomType.PUNCH -> 220L
            ZoomType.ZOOM_IN -> 400L
            ZoomType.SLOW_PUSH -> 3000L
            ZoomType.ZOOM_OUT -> 1500L
            ZoomType.PULL_BACK -> 1800L
        }
        val holdMs = when (newType) {
            ZoomType.PUNCH -> 750L
            ZoomType.ZOOM_IN -> 700L
            ZoomType.SLOW_PUSH -> 900L
            ZoomType.ZOOM_OUT -> 0L
            ZoomType.PULL_BACK -> 0L
        }

        val updated = target.copy(
            type = newType,
            fromScale = newFromScale,
            toScale = newToScale,
            durationMs = duration,
            holdMs = holdMs,
            returnToStart = returnToStart,
            auto = false
        )
        updateMoment(clipId, updated)
    }

    fun updateMomentScale(clipId: String, momentId: String, scale: Float) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val target = clip.zoomMoments.find { it.id == momentId } ?: return
        val cap = effectiveZoomCapForClip(clip, job).coerceIn(AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE, 2.0f)
        val clamped = scale.coerceIn(AutoZoomPlanner.MIN_VISIBLE_ZOOM_SCALE, cap)
        val updated = if (target.type == ZoomType.ZOOM_OUT || target.type == ZoomType.PULL_BACK) {
            target.copy(fromScale = clamped, toScale = 1.0f)
        } else {
            target.copy(toScale = clamped)
        }
        updateMoment(clipId, updated)
    }

    fun updateMomentDuration(clipId: String, momentId: String, durationMs: Long) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val target = clip.zoomMoments.find { it.id == momentId } ?: return
        updateMoment(clipId, target.copy(durationMs = durationMs.coerceIn(200L, 6000L)))
    }

    fun deleteMoment(clipId: String, momentId: String) {
        val job = currentJob.value ?: return
        val updatedClips = job.clips.map { clip ->
            if (clip.id == clipId) {
                pushUndoSnapshot(clip)
                val remaining = clip.zoomMoments.filter { it.id != momentId }
                clip.copy(zoomMoments = ZoomMath.relinkMoments(remaining), renderedSettingsHash = null)
            } else clip
        }
        if (_selectedZoomMomentId.value == momentId) {
            _selectedZoomMomentId.value = null
            if (_isLoopingZoomMoment.value) {
                clipPlayer.clearMomentLoopBounds()
            }
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
        applyCurrentLayoutEffect()
    }

    fun duplicateMoment(clipId: String, momentId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val targetMoment = clip.zoomMoments.find { it.id == momentId } ?: return

        val cap = effectiveZoomCapForClip(clip, job)
        pushUndoSnapshot(clip)
        val newId = "zoom_${UUID.randomUUID().toString().take(6)}"
        val duration = targetMoment.durationMs
        val clipDur = clip.endMs - clip.startMs
        val shiftedStart = (targetMoment.endMs + 200L).coerceAtMost((clipDur - duration).coerceAtLeast(0L))
        val dup = clampMomentToCap(
            targetMoment.copy(
                id = newId,
                startMs = shiftedStart,
                auto = false
            ),
            cap
        )

        val updatedMoments = ZoomMath.relinkMoments(clip.zoomMoments + dup)
        val updatedClips = job.clips.map {
            if (it.id == clipId) it.copy(zoomMoments = updatedMoments, renderedSettingsHash = null) else it
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
        _selectedZoomMomentId.value = newId
        applyCurrentLayoutEffect()
    }

    fun addMomentAtPlayhead(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: job.clips.firstOrNull() ?: return
        val playhead = clipPlayer.currentPositionMs.value
        val clipDuration = clip.endMs - clip.startMs
        val cap = effectiveZoomCapForClip(clip, job)
        val targetScale = maxOf(1.25f, job.settings.zoomSettings.strength.targetScale).coerceIn(1.12f, cap)

        pushUndoSnapshot(clip)
        val relativeTimeMs = (playhead - clip.startMs).coerceIn(400L, (clipDuration - 800L).coerceAtLeast(400L))
        val newId = "zoom_${UUID.randomUUID().toString().take(6)}"
        val newMoment = ZoomMoment(
            id = newId,
            startMs = relativeTimeMs,
            durationMs = 400L,
            type = ZoomType.ZOOM_IN,
            fromScale = 1.0f,
            toScale = targetScale,
            holdMs = 750L,
            returnToStart = true,
            focusX = 0.5f,
            focusY = 0.5f,
            auto = false,
            enabled = true
        )

        val updatedMoments = ZoomMath.relinkMoments(clip.zoomMoments + newMoment)
        val updatedClips = job.clips.map {
            if (it.id == clip.id) it.copy(zoomMoments = updatedMoments, renderedSettingsHash = null) else it
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
        _selectedZoomMomentId.value = newId
        applyCurrentLayoutEffect()
    }

    fun saveZoomTestFrame(timeMs: Long) {
        viewModelScope.launch {
            val job = currentJob.value ?: return@launch
            val clipId = _selectedZoomClipId.value ?: job.activeClipId
            val clip = job.clips.find { it.id == clipId } ?: job.clips.firstOrNull() ?: return@launch
            val uri = ZoomTestFrameSaver.saveZoomTestFrame(
                context = getApplication(),
                moments = clip.zoomMoments,
                timeMs = timeMs
            )
            _paritySavedMessage.value = if (uri != null) "Zoom test frame saved to Pictures/Clip Farm" else "Failed to save test frame"
        }
    }

    private fun whisProviderReleaseCheck() {
        whisperProvider.releaseModelContext()
    }

    // -------------------------------------------------------------------------
    // CAPTION STUDIO & PREPARATION FLOW
    // -------------------------------------------------------------------------

    fun cancelPreparation() {
        preparationJob?.cancel()
        preparationJob = null
        _isPreparingQueue.value = false
        _prepProgressFraction.value = 0f
        _prepStatusMessage.value = null
        _preparationState.value = PreparationState.Idle
    }

    fun dismissPreparationError() {
        _preparationState.value = PreparationState.Idle
        _prepStatusMessage.value = null
    }

    fun retryPreparation() {
        prepareClipsAndOpenStudio()
    }

    fun prepareClipsAndOpenStudio() {
        cancelActiveTranscription(clearError = false)
        val job = currentJob.value ?: return
        if (job.clips.isEmpty()) return
        clipPlayer.pause()

        preparationJob?.cancel()
        preparationJob = viewModelScope.launch {
            _isPreparingQueue.value = true
            _prepProgressFraction.value = 0f
            _prepStatusMessage.value = "Starting clip preparation..."
            _preparationState.value = PreparationState.Running(0f, "Starting clip preparation...")

            var failedWithError = false
            try {
                val total = job.clips.size
                val updatedClips = job.clips.toMutableList()

                for (i in updatedClips.indices) {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val clip = updatedClips[i]
                    val clipIndex = i + 1
                    val msg = "Preparing $clipIndex of $total: ${clip.title}"
                    _prepStatusMessage.value = msg
                    _prepProgressFraction.value = (i.toFloat() / total.toFloat())
                    _preparationState.value = PreparationState.Running(_prepProgressFraction.value, msg)

                    var prepared = clip

                    // 1. Transcribe with ±3 s padding only when words are missing or stale (skip up-to-date hashes)
                    val expectedSourceHash = JobDependencyMap.computeSourceHash(job.sourceUri, prepared)
                    val expectedTranscriptHash = JobDependencyMap.computeTranscriptHash(job.sourceUri, prepared, job.settings)
                    val needsSpeech = job.settings.captionSettings.enabled || job.settings.zoomSettings.mode == ZoomMode.AUTO
                    val transcriptUpToDate = prepared.transcriptHash == expectedTranscriptHash && prepared.sourceHash == expectedSourceHash

                    if (needsSpeech && !transcriptUpToDate) {
                        val transcribeMsg = "Transcribing ($clipIndex of $total): ${clip.title}"
                        _prepStatusMessage.value = transcribeMsg
                        _preparationState.value = PreparationState.Running(_prepProgressFraction.value, transcribeMsg)
                        try {
                            val paddedStart = (prepared.startMs - SentenceSnapper.PADDING_MS).coerceAtLeast(0L)
                            val rawPaddedEnd = prepared.endMs + SentenceSnapper.PADDING_MS
                            val paddedEnd = if (job.sourceDurationMs > 0L) rawPaddedEnd.coerceAtMost(job.sourceDurationMs) else rawPaddedEnd

                            val rawWords = transcribeClipRange(
                                job = job,
                                paddedStart = paddedStart,
                                paddedEnd = paddedEnd,
                                onProgress = { p ->
                                    val currentClipBase = i.toFloat() / total.toFloat()
                                    val clipSlice = (1f / total.toFloat()) * 0.7f
                                    val frac = currentClipBase + (p * clipSlice)
                                    _prepProgressFraction.value = frac
                                    _preparationState.value = PreparationState.Running(frac, transcribeMsg)
                                }
                            )
                            val tagged = SentenceSnapper.tagWordsForClipBounds(
                                wordsRelativeToPaddedStart = rawWords,
                                paddedStartMs = paddedStart,
                                clipStartMs = prepared.startMs,
                                clipEndMs = prepared.endMs
                            )
                            prepared = prepared.copy(
                                words = tagged,
                                sourceHash = expectedSourceHash,
                                transcriptHash = expectedTranscriptHash
                            )
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            val errMsg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Transcription failed"
                            AppErrorReporter.report("MainViewModel", e, errMsg)
                            _transcriptionStatusMessage.value = "Transcription error: $errMsg"
                            _prepStatusMessage.value = errMsg
                            _preparationState.value = PreparationState.Error(
                                message = errMsg,
                                attemptedMode = job.settings.captionSettings.mode
                            )
                            failedWithError = true
                            return@launch
                        }
                    } else if (transcriptUpToDate) {
                        prepared = prepared.copy(
                            sourceHash = expectedSourceHash,
                            transcriptHash = expectedTranscriptHash
                        )
                    }

                    kotlin.coroutines.coroutineContext.ensureActive()

                    // 2. Plan zoom moments if auto zoom is on
                    if (job.settings.zoomSettings.mode == ZoomMode.AUTO && prepared.zoomMoments.isEmpty()) {
                        val zoomMsg = "Planning zoom ($clipIndex of $total): ${clip.title}"
                        _prepStatusMessage.value = zoomMsg
                        _preparationState.value = PreparationState.Running(_prepProgressFraction.value, zoomMsg)
                        val durationMs = prepared.endMs - prepared.startMs
                        val (outW, outH) = SharpnessMeter.outputDimensions(job.settings.resolution, job.settings.aspect)
                        val activeLayout = prepared.layoutOverride ?: job.settings.layout
                        val cap = SharpnessMeter.softZoomCapScale(activeLayout, job.sourceWidth, job.sourceHeight, outW, outH)
                        val autoMoments = AutoZoomPlanner.plan(prepared.words, durationMs, job.settings.zoomSettings, softCapScale = cap)
                        prepared = prepared.copy(zoomMoments = autoMoments)
                    }

                    // 2b. Plan text cards if enabled
                    if (job.settings.zoomSettings.textCardsEnabled && prepared.textCards.isEmpty()) {
                        val autoCards = TextCardPlanner.plan(prepared, job.settings.zoomSettings.textCardsPace)
                        prepared = prepared.copy(textCards = autoCards)
                    }

                    // 2c. Suggest Hook Title from transcript if blank
                    if (prepared.hookTitle.text.isBlank()) {
                        val suggestedHook = HookTitleSuggester.suggest(prepared.words)
                        if (suggestedHook.isNotBlank()) {
                            prepared = prepared.copy(hookTitle = prepared.hookTitle.copy(text = suggestedHook))
                        }
                    }

                    // 3. Build thumbnails
                    try {
                        val midMs = prepared.startMs + (prepared.endMs - prepared.startMs) / 2
                        thumbnailRepository.getFrameAt(job.sourceUri, midMs)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        AppErrorReporter.report(
                            source = "MainViewModel",
                            throwable = e,
                            userMessage = "Could not load preparation thumbnail: ${e.localizedMessage}",
                            severity = AppErrorSeverity.WARNING,
                            showBanner = false
                        )
                    }

                    updatedClips[i] = prepared
                    val doneFrac = ((i + 1).toFloat() / total.toFloat())
                    _prepProgressFraction.value = doneFrac
                    _preparationState.value = PreparationState.Running(doneFrac, msg)
                }

                kotlin.coroutines.coroutineContext.ensureActive()

                val firstId = updatedClips.firstOrNull()?.id ?: ""
                val updatedJob = job.copy(
                    clips = updatedClips,
                    activeClipId = firstId,
                    inStudioStage = true,
                    inReviewStage = false
                )
                jobRepository.updateJob(updatedJob)
                jobRepository.saveImmediately(updatedJob)
                _preparationState.value = PreparationState.Idle

                // Select first clip in player
                if (updatedClips.isNotEmpty()) {
                    val firstClip = updatedClips.first()
                    clipPlayer.setClipBounds(firstClip.startMs, firstClip.endMs, loop = true)
                    clipPlayer.seekTo(firstClip.startMs)
                    val effAudio = firstClip.audioOverride ?: updatedJob.settings.audioSettings
                    clipPlayer.setAudioPreview(effAudio.volumePct, effAudio.muted)
                    applyCurrentLayoutEffect()
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                _preparationState.value = PreparationState.Idle
                throw ce
            } finally {
                _isPreparingQueue.value = false
                if (!failedWithError) {
                    _prepStatusMessage.value = null
                }
                preparationJob = null
            }
        }
    }

    fun openStudio() {
        val job = currentJob.value ?: return
        clipPlayer.pause()
        val updated = job.copy(inStudioStage = true, inReviewStage = false)
        jobRepository.updateJob(updated)
        viewModelScope.launch { jobRepository.saveImmediately(updated) }
    }

    fun returnToStudio(clipId: String? = null) {
        val job = currentJob.value ?: return
        clipPlayer.pause()
        val targetClipId = clipId ?: job.activeClipId
        val clip = job.clips.find { it.id == targetClipId } ?: job.clips.firstOrNull()
        if (clip != null) {
            clipPlayer.setClipBounds(clip.startMs, clip.endMs, loop = true)
            clipPlayer.seekTo(clip.startMs)
            val effAudio = clip.audioOverride ?: job.settings.audioSettings
            clipPlayer.setAudioPreview(effAudio.volumePct, effAudio.muted)
        }
        val updated = job.copy(
            activeClipId = clip?.id ?: job.activeClipId,
            inStudioStage = true,
            inReviewStage = false,
            reviewOpenFixEditor = false
        )
        jobRepository.updateJob(updated)
        viewModelScope.launch { jobRepository.saveImmediately(updated) }
        applyCurrentLayoutEffect()
    }

    fun closeStudio() {
        val job = currentJob.value ?: return
        clipPlayer.pause()
        syncActiveQueuedJobFromCurrent(job)
        val updated = job.copy(inStudioStage = false)
        jobRepository.updateJob(updated)
        viewModelScope.launch { jobRepository.saveImmediately(updated) }
        activeQueuedJobContextId?.let { ctxId ->
            activeQueuedJobContextId = null
            _selectedQueueJobId.value = ctxId
        }
    }

    fun toggleStudioApplyToAll(enabled: Boolean) {
        val job = currentJob.value ?: return
        val updated = job.copy(studioApplyToAllClips = enabled)
        jobRepository.updateJob(updated)
        viewModelScope.launch { jobRepository.saveImmediately(updated) }
    }

    fun updateStudioOverrides(transform: (CaptionStyleOverrides) -> CaptionStyleOverrides) {
        val job = currentJob.value ?: return
        val currentOverrides = job.captionStyleOverrides ?: CaptionStyleOverrides()
        val newOverrides = transform(currentOverrides)

        val updatedJob = if (job.studioApplyToAllClips) {
            job.copy(captionStyleOverrides = newOverrides)
        } else {
            val pos = clipPlayer.currentPositionMs.value
            val activeClip = job.clips.find { pos in it.startMs..it.endMs } ?: job.clips.firstOrNull()
            if (activeClip != null) {
                val updatedClips = job.clips.map {
                    if (it.id == activeClip.id) it.copy(captionStyleOverrides = newOverrides) else it
                }
                job.copy(clips = updatedClips)
            } else {
                job.copy(captionStyleOverrides = newOverrides)
            }
        }
        jobRepository.updateJob(updatedJob)
    }

    fun resetStudioToTemplate() {
        val job = currentJob.value ?: return
        val updatedJob = if (job.studioApplyToAllClips) {
            job.copy(captionStyleOverrides = null)
        } else {
            val pos = clipPlayer.currentPositionMs.value
            val activeClip = job.clips.find { pos in it.startMs..it.endMs } ?: job.clips.firstOrNull()
            if (activeClip != null) {
                val updatedClips = job.clips.map {
                    if (it.id == activeClip.id) it.copy(captionStyleOverrides = null) else it
                }
                job.copy(clips = updatedClips)
            } else {
                job.copy(captionStyleOverrides = null)
            }
        }
        jobRepository.updateJob(updatedJob)
    }

    fun saveUserTemplate(name: String) {
        val job = currentJob.value ?: return
        val overrides = job.captionStyleOverrides ?: CaptionStyleOverrides()
        val templateId = job.settings.captionSettings.templateId
        val userTemplate = UserSavedTemplate(
            id = UUID.randomUUID().toString(),
            name = name,
            baseTemplateId = templateId,
            overrides = overrides
        )
        val list = job.userSavedTemplates + userTemplate
        val updated = job.copy(userSavedTemplates = list)
        jobRepository.updateJob(updated)
        viewModelScope.launch { jobRepository.saveImmediately(updated) }
    }

    fun deleteUserTemplate(templateId: String) {
        val job = currentJob.value ?: return
        val list = job.userSavedTemplates.filter { it.id != templateId }
        val updated = job.copy(userSavedTemplates = list)
        jobRepository.updateJob(updated)
        viewModelScope.launch { jobRepository.saveImmediately(updated) }
    }

    fun exportFromStudio() {
        val job = currentJob.value ?: return
        if (job.clips.isEmpty()) return
        clipPlayer.pause()

        studioExportObserverJob?.cancel()
        exportManager.resetExportState()
        _isStudioExporting.value = true
        _studioExportProgress.value = 0

        studioExportObserverJob = viewModelScope.launch {
            var sawProgress = false
            exportManager.exportState.collect { state ->
                when (state) {
                    is ExportState.Progress -> {
                        sawProgress = true
                        _isStudioExporting.value = true
                        _studioExportProgress.value = state.totalProgressPercent
                    }
                    is ExportState.Completed -> {
                        _isStudioExporting.value = false
                        _studioExportProgress.value = 100
                        val latestJob = jobRepository.currentJob.value ?: job
                        val updated = latestJob.copy(
                            inStudioStage = false,
                            inReviewStage = true,
                            reviewActiveClipId = latestJob.clips.firstOrNull()?.id,
                            reviewOpenFixEditor = false
                        )
                        jobRepository.updateJob(updated)
                        jobRepository.saveImmediately(updated)
                        syncRenderedOutputsBackToQueuedJob(updated)
                        studioExportObserverJob?.cancel()
                    }
                    is ExportState.Cancelled, is ExportState.Error -> {
                        _isStudioExporting.value = false
                        studioExportObserverJob?.cancel()
                    }
                    is ExportState.Idle -> {
                        if (sawProgress) {
                            _isStudioExporting.value = false
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            exportManager.startExport(
                sourceUriString = job.sourceUri,
                sourceName = job.sourceName,
                clips = job.clips,
                settings = job.settings
            )
        }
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

    fun cancelExport() {
        exportManager.cancelExport()
        whisProviderReleaseCheck()
    }

    fun resetExport() {
        exportManager.resetExportState()
    }

    fun exportActiveClipTrim() {
        val job = currentJob.value ?: run {
            _trimExportState.value = TrimExportState.Error("No video loaded.")
            return
        }
        val activeClip = job.clips.find { it.id == job.activeClipId }
            ?: job.clips.firstOrNull()
            ?: run {
                _trimExportState.value = TrimExportState.Error("No clip selected to trim.")
                return
            }

        clipPlayer.pause()

        val playerDuration = clipPlayer.durationMs.value
        val totalDuration = if (playerDuration > 0L) playerDuration else job.sourceDurationMs
        val (clampedStart, clampedEnd) = TrimmedClipExporter.clampTrimRange(
            startMs = activeClip.startMs,
            endMs = activeClip.endMs,
            durationMs = totalDuration
        )

        trimExportJob?.cancel()
        _trimExportState.value = TrimExportState.Exporting(
            progressPercent = 0,
            startMs = clampedStart,
            endMs = clampedEnd
        )

        trimExportJob = viewModelScope.launch {
            try {
                val result = trimmedClipExporter.exportTrimmedSegment(
                    sourceUriString = job.sourceUri,
                    sourceName = job.sourceName,
                    clipTitle = activeClip.title,
                    startMs = clampedStart,
                    endMs = clampedEnd,
                    durationMs = totalDuration,
                    onProgress = { pct ->
                        _trimExportState.value = TrimExportState.Exporting(
                            progressPercent = pct,
                            startMs = clampedStart,
                            endMs = clampedEnd
                        )
                    }
                )
                _trimExportState.value = result
                if (result is TrimExportState.Success) {
                    val latestJob = jobRepository.currentJob.value
                    if (latestJob != null) {
                        val updatedClips = latestJob.clips.map { clip ->
                            if (clip.id == activeClip.id) {
                                val newOutput = RenderedOutput(
                                    label = "Trimmed",
                                    uriString = result.outputUriString,
                                    createdAt = System.currentTimeMillis()
                                )
                                clip.copy(
                                    outputs = clip.outputs.filterNot { it.label == "Trimmed" } + newOutput
                                )
                            } else {
                                clip
                            }
                        }
                        val updatedJob = latestJob.copy(clips = updatedClips)
                        jobRepository.updateJob(updatedJob)
                        jobRepository.saveImmediately(updatedJob)
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                _trimExportState.value = TrimExportState.Idle
                throw ce
            }
        }
    }

    fun cancelTrimExport() {
        trimExportJob?.cancel()
        trimExportJob = null
        _trimExportState.value = TrimExportState.Idle
    }

    fun dismissTrimExportStatus() {
        if (_trimExportState.value !is TrimExportState.Exporting) {
            _trimExportState.value = TrimExportState.Idle
        }
    }

    // -------------------------------------------------------------------------
    // REVIEW STAGE NAVIGATION & ACTIONS
    // -------------------------------------------------------------------------

    fun openReviewGrid() {
        val job = currentJob.value ?: return
        jobRepository.updateJob(job.copy(inReviewStage = true, reviewActiveClipId = null, reviewOpenFixEditor = false))
    }

    fun openReviewPlayer(clipId: String) {
        val job = currentJob.value ?: return
        _reviewPlayerActiveOutputIndex.value = 0
        jobRepository.updateJob(job.copy(inReviewStage = true, reviewActiveClipId = clipId, reviewOpenFixEditor = false))
    }

    fun closeReviewPlayer() {
        val job = currentJob.value ?: return
        jobRepository.updateJob(job.copy(inReviewStage = true, reviewActiveClipId = null, reviewOpenFixEditor = false))
    }

    fun openFixEditor(clipId: String, initialTab: Int = 0) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return

        _fixEditorInitialTab.value = initialTab
        _selectedLayoutClipId.value = clipId
        _selectedZoomClipId.value = clipId
        _selectedWordIndices.value = emptySet()

        // Initialize undo stack if empty
        val stack = undoStacks.getOrPut(clipId) { ArrayDeque() }
        if (stack.isEmpty()) {
            stack.addLast(clip)
        }
        updateUndoRedoState(clipId)

        // Set bounds in player for live preview
        clipPlayer.setClipBounds(clip.startMs, clip.endMs)
        clipPlayer.seekTo(clip.startMs)

        jobRepository.updateJob(job.copy(inReviewStage = true, reviewActiveClipId = clipId, reviewOpenFixEditor = true))
        applyCurrentLayoutEffect(overrideZoomEnabled = true)
    }

    fun closeFixEditor() {
        val job = currentJob.value ?: return
        jobRepository.updateJob(job.copy(inReviewStage = true, reviewOpenFixEditor = false))
    }

    fun backToWizardSettings() {
        val job = currentJob.value ?: return
        clipPlayer.pause()
        syncActiveQueuedJobFromCurrent(job)
        jobRepository.updateJob(job.copy(inReviewStage = false, reviewOpenFixEditor = false))
        activeQueuedJobContextId?.let { ctxId ->
            activeQueuedJobContextId = null
            _selectedQueueJobId.value = ctxId
        }
    }

    fun setReviewPlayerOutputIndex(index: Int) {
        _reviewPlayerActiveOutputIndex.value = index
    }

    fun retryFailedClip(clipId: String) {
        val job = currentJob.value ?: return
        val targetClip = job.clips.find { it.id == clipId } ?: return
        viewModelScope.launch {
            exportManager.startExport(
                sourceUriString = job.sourceUri,
                sourceName = job.sourceName,
                clips = listOf(targetClip.copy(status = ClipStatus.DRAFT, failureReason = null)),
                settings = job.settings
            )
        }
    }

    fun reRenderOutdatedClips() {
        val job = currentJob.value ?: return
        val outdated = job.clips.filter { !it.isUpToDate(job.settings) }
        if (outdated.isEmpty()) return

        viewModelScope.launch {
            exportManager.startExport(
                sourceUriString = job.sourceUri,
                sourceName = job.sourceName,
                clips = outdated.map { it.copy(status = ClipStatus.DRAFT) },
                settings = job.settings
            )
        }
    }

    fun updateSingleClipVideo(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return

        _isUpdatingSingleClip.value = true
        exportManager.updateSingleClip(
            sourceUriString = job.sourceUri,
            sourceName = job.sourceName,
            clip = clip,
            settings = job.settings
        )
        viewModelScope.launch {
            kotlinx.coroutines.delay(1000)
            _isUpdatingSingleClip.value = false
        }
    }

    fun discardClipChanges(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val snapshotJson = clip.lastRenderedSnapshotJson ?: return

        try {
            val restoredClip = Json.decodeFromString<Clip>(snapshotJson)
            val updated = job.clips.map { if (it.id == clipId) restoredClip else it }
            jobRepository.updateJob(job.copy(clips = updated))
            _paritySavedMessage.value = "Restored last rendered settings"
        } catch (e: Exception) {
            AppErrorReporter.report("MainViewModel", e, "Could not restore clip snapshot: ${e.localizedMessage}")
            _paritySavedMessage.value = "Could not restore settings"
        }
    }

    // -------------------------------------------------------------------------
    // UNDO / REDO FOR FIX EDITOR
    // -------------------------------------------------------------------------

    private fun updateUndoRedoState(clipId: String) {
        val uStack = undoStacks[clipId]
        val rStack = redoStacks[clipId]
        _canUndo.value = (uStack?.size ?: 0) > 1
        _canRedo.value = (rStack?.isNotEmpty() == true)
    }

    fun pushUndoSnapshot(clip: Clip) {
        val uStack = undoStacks.getOrPut(clip.id) { ArrayDeque() }
        uStack.addLast(clip)
        if (uStack.size > 50) {
            uStack.removeFirst()
        }
        redoStacks[clip.id]?.clear()
        updateUndoRedoState(clip.id)
    }

    fun undo(clipId: String) {
        val job = currentJob.value ?: return
        val uStack = undoStacks[clipId] ?: return
        if (uStack.size <= 1) return

        val current = uStack.removeLast()
        val rStack = redoStacks.getOrPut(clipId) { ArrayDeque() }
        rStack.addLast(current)

        val previous = uStack.last()
        val updated = job.clips.map { if (it.id == clipId) previous else it }
        jobRepository.updateJob(job.copy(clips = updated))
        updateUndoRedoState(clipId)
    }

    fun redo(clipId: String) {
        val job = currentJob.value ?: return
        val rStack = redoStacks[clipId] ?: return
        if (rStack.isEmpty()) return

        val next = rStack.removeLast()
        val uStack = undoStacks.getOrPut(clipId) { ArrayDeque() }
        uStack.addLast(next)

        val updated = job.clips.map { if (it.id == clipId) next else it }
        jobRepository.updateJob(job.copy(clips = updated))
        updateUndoRedoState(clipId)
    }

    // -------------------------------------------------------------------------
    // WORDS SELECTION & EDITING IN FIX EDITOR
    // -------------------------------------------------------------------------

    fun selectWord(index: Int) {
        _selectedWordIndices.value = setOf(index)
    }

    fun toggleWordSelection(index: Int) {
        val current = _selectedWordIndices.value.toMutableSet()
        if (current.contains(index)) {
            current.remove(index)
        } else {
            current.add(index)
        }
        _selectedWordIndices.value = current
    }

    fun selectAllWords(total: Int) {
        _selectedWordIndices.value = (0 until total).toSet()
    }

    fun clearWordSelection() {
        _selectedWordIndices.value = emptySet()
    }

    fun selectSimilarWords(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val selected = _selectedWordIndices.value
        if (selected.isEmpty()) return

        val selectedTexts = selected.mapNotNull { clip.words.getOrNull(it)?.text?.trim()?.lowercase() }
        val hasNumeric = selectedTexts.any { it.all { char -> char.isDigit() } }

        val matches = mutableSetOf<Int>()
        clip.words.forEachIndexed { idx, w ->
            val clean = w.text.trim().lowercase()
            if (hasNumeric && clean.all { it.isDigit() }) {
                matches.add(idx)
            } else if (selectedTexts.contains(clean)) {
                matches.add(idx)
            }
        }
        _selectedWordIndices.value = matches
    }

    fun applyStyleToSelectedWords(clipId: String, transform: (WordStyle?) -> WordStyle) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val selected = _selectedWordIndices.value
        if (selected.isEmpty()) return

        pushUndoSnapshot(clip)

        val updatedWords = clip.words.mapIndexed { idx, word ->
            if (selected.contains(idx)) {
                word.copy(style = transform(word.style))
            } else {
                word
            }
        }
        val updated = job.clips.map { if (it.id == clipId) it.copy(words = updatedWords) else it }
        jobRepository.updateJob(job.copy(clips = updated))
    }

    fun copySelectedWordStyle(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val firstIdx = _selectedWordIndices.value.firstOrNull() ?: return
        _copiedWordStyle.value = clip.words.getOrNull(firstIdx)?.style
        _paritySavedMessage.value = "Style copied"
    }

    fun pasteStyleToSelectedWords(clipId: String) {
        val styleToPaste = _copiedWordStyle.value ?: return
        applyStyleToSelectedWords(clipId) { styleToPaste }
        _paritySavedMessage.value = "Style pasted"
    }

    fun resetSelectedWordsStyle(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val selected = _selectedWordIndices.value
        if (selected.isEmpty()) return

        pushUndoSnapshot(clip)
        val updatedWords = clip.words.mapIndexed { idx, word ->
            if (selected.contains(idx)) word.copy(style = null) else word
        }
        val updated = job.clips.map { if (it.id == clipId) it.copy(words = updatedWords) else it }
        jobRepository.updateJob(job.copy(clips = updated))
    }

    fun updateWordText(clipId: String, index: Int, newText: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        if (index !in clip.words.indices) return

        pushUndoSnapshot(clip)
        val updatedWords = clip.words.toMutableList()
        updatedWords[index] = updatedWords[index].copy(text = newText.trim())
        val updated = job.clips.map { if (it.id == clipId) it.copy(words = updatedWords) else it }
        jobRepository.updateJob(job.copy(clips = updated))
    }

    fun deleteSelectedWords(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val selected = _selectedWordIndices.value
        if (selected.isEmpty()) return

        pushUndoSnapshot(clip)
        val updatedWords = clip.words.filterIndexed { idx, _ -> !selected.contains(idx) }
        val updated = job.clips.map { if (it.id == clipId) it.copy(words = updatedWords) else it }
        jobRepository.updateJob(job.copy(clips = updated))
        _selectedWordIndices.value = emptySet()
    }

    fun mergeWordWithPrevious(clipId: String, index: Int) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        if (index <= 0 || index >= clip.words.size) return

        pushUndoSnapshot(clip)
        val prev = clip.words[index - 1]
        val curr = clip.words[index]
        val merged = Word(
            text = "${prev.text} ${curr.text}",
            startMs = prev.startMs,
            endMs = curr.endMs,
            style = curr.style ?: prev.style
        )
        val updatedWords = clip.words.toMutableList().apply {
            removeAt(index)
            set(index - 1, merged)
        }
        val updated = job.clips.map { if (it.id == clipId) it.copy(words = updatedWords) else it }
        jobRepository.updateJob(job.copy(clips = updated))
        _selectedWordIndices.value = setOf(index - 1)
    }

    fun mergeWordWithNext(clipId: String, index: Int) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        if (index < 0 || index >= clip.words.size - 1) return

        pushUndoSnapshot(clip)
        val curr = clip.words[index]
        val next = clip.words[index + 1]
        val merged = Word(
            text = "${curr.text} ${next.text}",
            startMs = curr.startMs,
            endMs = next.endMs,
            style = curr.style ?: next.style
        )
        val updatedWords = clip.words.toMutableList().apply {
            removeAt(index + 1)
            set(index, merged)
        }
        val updated = job.clips.map { if (it.id == clipId) it.copy(words = updatedWords) else it }
        jobRepository.updateJob(job.copy(clips = updated))
        _selectedWordIndices.value = setOf(index)
    }

    fun nudgeWordTimings(clipId: String, index: Int, deltaStartMs: Long, deltaEndMs: Long) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        if (index !in clip.words.indices) return

        pushUndoSnapshot(clip)
        val curr = clip.words[index]
        val newStart = (curr.startMs + deltaStartMs).coerceAtLeast(0L)
        val newEnd = (curr.endMs + deltaEndMs).coerceAtLeast(newStart + 50L)

        val updatedWords = clip.words.toMutableList()
        updatedWords[index] = curr.copy(startMs = newStart, endMs = newEnd)
        val updated = job.clips.map { if (it.id == clipId) it.copy(words = updatedWords) else it }
        jobRepository.updateJob(job.copy(clips = updated))
    }

    // -------------------------------------------------------------------------
    // ZOOM MOMENTS IN FIX EDITOR
    // -------------------------------------------------------------------------

    fun addManualZoomMomentAtPlayhead(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val relativePlayhead = (clipPlayer.currentPositionMs.value - clip.startMs).coerceIn(0L, clip.endMs - clip.startMs)
        val cap = effectiveZoomCapForClip(clip, job)
        val targetScale = maxOf(1.25f, job.settings.zoomSettings.strength.targetScale).coerceIn(1.12f, cap)

        pushUndoSnapshot(clip)
        val newMoment = ZoomMoment(
            id = "zoom_${UUID.randomUUID().toString().take(6)}",
            startMs = relativePlayhead,
            durationMs = 400L,
            type = ZoomType.ZOOM_IN,
            fromScale = 1.0f,
            toScale = targetScale,
            holdMs = 800L,
            returnToStart = true,
            focusX = 0.5f,
            focusY = 0.5f,
            auto = false,
            enabled = true
        )
        val updatedMoments = ZoomMath.relinkMoments(clip.zoomMoments + newMoment)
        val updated = job.clips.map { if (it.id == clipId) it.copy(zoomMoments = updatedMoments, renderedSettingsHash = null) else it }
        jobRepository.updateJob(job.copy(clips = updated))
        _selectedZoomMomentId.value = newMoment.id
        applyCurrentLayoutEffect()
    }

    fun replanAutoZoomMoments(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return

        pushUndoSnapshot(clip)
        // Keep manual moments, regenerate auto moments
        val manualMoments = clip.zoomMoments.filter { !it.auto }
        val (outW, outH) = SharpnessMeter.outputDimensions(job.settings.resolution, job.settings.aspect)
        val activeLayout = clip.layoutOverride ?: job.settings.layout
        val cap = SharpnessMeter.softZoomCapScale(activeLayout, job.sourceWidth, job.sourceHeight, outW, outH)
        val newAutoMoments = AutoZoomPlanner.plan(
            words = clip.words,
            clipDurationMs = clip.endMs - clip.startMs,
            settings = job.settings.zoomSettings,
            softCapScale = cap
        )
        val mergedMoments = ZoomMath.relinkMoments(manualMoments + newAutoMoments)
        val updated = job.clips.map { if (it.id == clipId) it.copy(zoomMoments = mergedMoments, renderedSettingsHash = null) else it }
        jobRepository.updateJob(job.copy(clips = updated))
        applyCurrentLayoutEffect()
        _paritySavedMessage.value = "Re-planned auto zoom moments"
    }

    fun resetAllZooms(clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetClipId = clipId ?: _selectedZoomClipId.value ?: job.activeClipId
        val clip = job.clips.find { it.id == targetClipId } ?: job.clips.firstOrNull() ?: return

        pushUndoSnapshot(clip)
        // Completely clear manual zoom modifications and revert to original auto-planned states
        val clipDurationMs = (clip.endMs - clip.startMs).coerceAtLeast(100L)
        val (outW, outH) = SharpnessMeter.outputDimensions(job.settings.resolution, job.settings.aspect)
        val activeLayout = clip.layoutOverride ?: job.settings.layout
        val cap = SharpnessMeter.softZoomCapScale(activeLayout, job.sourceWidth, job.sourceHeight, outW, outH)
        val freshMoments = AutoZoomPlanner.plan(
            words = clip.words,
            clipDurationMs = clipDurationMs,
            settings = job.settings.zoomSettings,
            softCapScale = cap
        )
        val relinked = ZoomMath.relinkMoments(freshMoments)
        val updated = job.clips.map { if (it.id == clip.id) it.copy(zoomMoments = relinked, renderedSettingsHash = null) else it }
        jobRepository.updateJob(job.copy(clips = updated))
        applyCurrentLayoutEffect()
        _selectedZoomMomentId.value = relinked.firstOrNull()?.id
        _paritySavedMessage.value = "Reset all zooms to auto-planned states"
    }

    // -------------------------------------------------------------------------
    // TEXT CARDS & KEYWORDS
    // -------------------------------------------------------------------------

    fun setTextCardsEnabled(enabled: Boolean) {
        val job = currentJob.value ?: return
        val updated = job.copy(
            settings = job.settings.copy(
                zoomSettings = job.settings.zoomSettings.copy(textCardsEnabled = enabled)
            )
        )
        jobRepository.updateJob(updated)
    }

    fun setTextCardsPace(pace: String) {
        val job = currentJob.value ?: return
        val updated = job.copy(
            settings = job.settings.copy(
                zoomSettings = job.settings.zoomSettings.copy(textCardsPace = pace)
            )
        )
        jobRepository.updateJob(updated)
    }

    fun planTextCards(clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetClipId = clipId ?: job.activeClipId
        val updatedClips = job.clips.map { clip ->
            if (targetClipId == null || clip.id == targetClipId) {
                pushUndoSnapshot(clip)
                val planned = TextCardPlanner.replan(clip, job.settings.zoomSettings.textCardsPace)
                clip.copy(textCards = planned, renderedSettingsHash = null)
            } else clip
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
        _paritySavedMessage.value = "Planned text cards"
    }

    fun addTextCard(clipId: String, card: TextCard) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        pushUndoSnapshot(clip)
        val updatedCards = (clip.textCards + card).sortedBy { it.startMs }
        val updatedClips = job.clips.map { if (it.id == clipId) it.copy(textCards = updatedCards, renderedSettingsHash = null) else it }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun updateTextCard(clipId: String, updatedCard: TextCard) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        pushUndoSnapshot(clip)
        val updatedCards = clip.textCards.map { if (it.id == updatedCard.id) updatedCard else it }.sortedBy { it.startMs }
        val updatedClips = job.clips.map { if (it.id == clipId) it.copy(textCards = updatedCards, renderedSettingsHash = null) else it }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun toggleTextCard(clipId: String, cardId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        pushUndoSnapshot(clip)
        val updatedCards = clip.textCards.map { if (it.id == cardId) it.copy(enabled = !it.enabled) else it }
        val updatedClips = job.clips.map { if (it.id == clipId) it.copy(textCards = updatedCards, renderedSettingsHash = null) else it }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun deleteTextCard(clipId: String, cardId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        pushUndoSnapshot(clip)
        val updatedCards = clip.textCards.filter { it.id != cardId }
        val updatedClips = job.clips.map { if (it.id == clipId) it.copy(textCards = updatedCards, renderedSettingsHash = null) else it }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun duplicateTextCard(clipId: String, cardId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val card = clip.textCards.find { it.id == cardId } ?: return
        pushUndoSnapshot(clip)
        val dup = card.copy(
            id = "card_${System.currentTimeMillis()}",
            startMs = card.startMs + card.durationMs + 200L,
            auto = false
        )
        val updatedCards = (clip.textCards + dup).sortedBy { it.startMs }
        val updatedClips = job.clips.map { if (it.id == clipId) it.copy(textCards = updatedCards, renderedSettingsHash = null) else it }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun toggleWordKey(clipId: String, globalWordIndex: Int) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        if (globalWordIndex !in clip.words.indices) return
        pushUndoSnapshot(clip)
        val word = clip.words[globalWordIndex]
        val currentIsKey = word.style?.isKey == true
        val updatedWord = word.copy(
            style = (word.style ?: WordStyle()).copy(isKey = !currentIsKey)
        )
        val updatedWords = clip.words.toMutableList()
        updatedWords[globalWordIndex] = updatedWord
        val updatedClips = job.clips.map { if (it.id == clipId) it.copy(words = updatedWords, renderedSettingsHash = null) else it }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    // -------------------------------------------------------------------------
    // AUDIO, HOOK TITLE, SNAP TO SENTENCE, SRT & JOBS QUEUE
    // -------------------------------------------------------------------------

    fun updateJobAudioSettings(transform: (AudioSettings) -> AudioSettings) {
        val job = currentJob.value ?: return
        val updatedAudio = transform(job.settings.audioSettings)
        val updatedJob = job.copy(settings = job.settings.copy(audioSettings = updatedAudio))
        jobRepository.updateJob(updatedJob)
        clipPlayer.setAudioPreview(updatedAudio.volumePct, updatedAudio.muted)
        applyCurrentLayoutEffect()
    }

    fun updateStudioAudioSettings(clipId: String, transform: (AudioSettings) -> AudioSettings) {
        val job = currentJob.value ?: return
        if (job.studioApplyToAllClips) {
            updateJobAudioSettings(transform)
        } else {
            val clip = job.clips.find { it.id == clipId } ?: return
            pushUndoSnapshot(clip)
            val currentAudio = clip.audioOverride ?: job.settings.audioSettings
            val updatedAudio = transform(currentAudio)
            val updatedClips = job.clips.map {
                if (it.id == clipId) it.copy(audioOverride = updatedAudio, renderedSettingsHash = null) else it
            }
            jobRepository.updateJob(job.copy(clips = updatedClips))
            clipPlayer.setAudioPreview(updatedAudio.volumePct, updatedAudio.muted)
            applyCurrentLayoutEffect()
        }
    }

    fun updateClipHookTitle(clipId: String, transform: (HookTitle) -> HookTitle) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        pushUndoSnapshot(clip)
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
        pushUndoSnapshot(clip)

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

    // -------------------------------------------------------------------------
    // JOBS QUEUE ACTIONS
    // -------------------------------------------------------------------------

    fun enqueueFromOutput(mode: QueueMode) {
        val job = currentJob.value ?: return
        if (job.clips.isEmpty()) return
        clipPlayer.pause()

        val queuedJob = queueRepository.createQueuedJobFromDraft(job, mode)
        queueRepository.enqueue(queuedJob)
        QueueScheduler.enqueueIfNeeded(getApplication())
        _addedToQueueJobId.value = queuedJob.id
    }

    fun dismissAddedToQueueSheet() {
        _addedToQueueJobId.value = null
    }

    fun startAnotherVideoFromQueueSheet() {
        cancelActiveTranscription(clearError = true)
        clipRangeDirtyInClipStep = false
        _addedToQueueJobId.value = null
        _selectedImportVideo.value = null
        clipPlayer.stopAndClear()
        jobRepository.clearJob()
        _currentStep.value = WizardStep.IMPORT
        _isHomeOpen.value = false
    }

    fun viewQueueFromAddedSheet() {
        _addedToQueueJobId.value = null
        _isHomeOpen.value = false
        _isQueueScreenOpen.value = true
    }

    fun openQueueScreen() {
        _isHomeOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isQueueScreenOpen.value = true
    }

    fun closeQueueScreen() {
        _isQueueScreenOpen.value = false
    }

    fun openRunSettings() {
        _isRunSettingsSheetOpen.value = true
    }

    fun closeRunSettings() {
        _isRunSettingsSheetOpen.value = false
    }

    fun startOrPauseQueue() {
        val jobs = queueRepository.jobs.value
        val hasRunningOrQueued = jobs.any {
            it.status == QueueJobStatus.QUEUED || it.status == QueueJobStatus.PREPARING || it.status == QueueJobStatus.RENDERING
        }
        if (hasRunningOrQueued) {
            QueueScheduler.pauseQueue(getApplication())
        } else {
            QueueScheduler.resumeQueue(getApplication())
        }
    }

    fun pauseOrResumeJob(jobId: String) {
        val target = queueRepository.jobs.value.find { it.id == jobId } ?: return
        if (target.status == QueueJobStatus.PAUSED) {
            queueRepository.resumeJob(jobId)
            QueueScheduler.enqueueIfNeeded(getApplication(), respectScheduleDelay = false)
        } else {
            queueRepository.pauseJob(jobId)
        }
    }

    fun reorderQueueJobs(fromIndex: Int, toIndex: Int) {
        queueRepository.reorder(fromIndex, toIndex)
    }

    fun cancelQueueJob(jobId: String) {
        queueRepository.cancelJob(jobId)
    }

    fun retryFailedQueueJob(jobId: String) {
        queueRepository.retryFailed(jobId)
        QueueScheduler.enqueueIfNeeded(getApplication(), respectScheduleDelay = false)
    }

    fun removeQueueJob(jobId: String) {
        queueRepository.removeJob(jobId)
    }

    fun updateQueueSettings(settings: QueueSettings) {
        queueRepository.updateSettings(settings)
        QueueScheduler.enqueueIfNeeded(getApplication(), respectScheduleDelay = true)
    }

    fun openQueuedJobStudio(queuedJob: QueuedJob) {
        activeQueuedJobContextId = queuedJob.id
        openQueuedJobHydrated(queuedJob, openReview = false)
        _selectedQueueJobId.value = null
        _isQueueScreenOpen.value = false
        _isHomeOpen.value = false
    }

    fun openQueuedJobReview(queuedJob: QueuedJob) {
        activeQueuedJobContextId = queuedJob.id
        openQueuedJobHydrated(queuedJob, openReview = true)
        _selectedQueueJobId.value = null
        _isQueueScreenOpen.value = false
        _isHomeOpen.value = false
    }

    fun openQueuedJobInStudioOrReview(queuedJob: QueuedJob) {
        val openReview = queuedJob.status == QueueJobStatus.DONE
        if (openReview) openQueuedJobReview(queuedJob) else openQueuedJobStudio(queuedJob)
    }

    fun openJobScreen(jobId: String) {
        _selectedQueueJobId.value = jobId
        _isQueueScreenOpen.value = false
        _isHomeOpen.value = false
    }

    fun closeJobScreen() {
        _selectedQueueJobId.value = null
        _isQueueScreenOpen.value = true
    }

    private fun openQueuedJobHydrated(queuedJob: QueuedJob, openReview: Boolean) {
        cancelActiveTranscription(clearError = true)
        clipRangeDirtyInClipStep = false
        val hydratedJob = Job(
            id = queuedJob.id,
            sourceUri = queuedJob.sourceUri,
            sourceName = queuedJob.name,
            sourceDurationMs = queuedJob.sourceDurationMs,
            sourceWidth = queuedJob.sourceWidth,
            sourceHeight = queuedJob.sourceHeight,
            sourceFrameRate = queuedJob.sourceFrameRate,
            sourceBitrateBps = queuedJob.sourceBitrateBps,
            sourceRotationDeg = queuedJob.sourceRotationDeg,
            clips = queuedJob.clips,
            settings = queuedJob.settings,
            currentStepId = WizardStep.OUTPUT.id,
            activeClipId = queuedJob.clips.firstOrNull()?.id ?: "",
            inStudioStage = !openReview,
            inReviewStage = openReview,
            reviewActiveClipId = if (openReview) queuedJob.clips.firstOrNull()?.id else null,
            userSavedTemplates = queuedJob.userSavedTemplates
        )
        jobRepository.updateJob(hydratedJob)
        viewModelScope.launch { jobRepository.saveImmediately(hydratedJob) }

        if (hydratedJob.sourceUri.isNotBlank()) {
            clipPlayer.setSource(hydratedJob.sourceUri)
            hydratedJob.clips.firstOrNull()?.let { c ->
                clipPlayer.setClipBounds(c.startMs, c.endMs, loop = !openReview)
                clipPlayer.seekTo(c.startMs)
            }
            val effAudio = hydratedJob.clips.firstOrNull()?.audioOverride ?: hydratedJob.settings.audioSettings
            clipPlayer.setAudioPreview(effAudio.volumePct, effAudio.muted)
            applyCurrentLayoutEffect()
        }
    }

    private fun syncActiveQueuedJobFromCurrent(editedJob: Job) {
        val targetId = activeQueuedJobContextId ?: return
        val existingQueued = queueRepository.jobs.value.find { it.id == targetId } ?: return
        val updated = JobDependencyMap.applyEditsWithInvalidation(
            originalJob = existingQueued,
            newSourceUri = editedJob.sourceUri,
            newSourceName = editedJob.sourceName,
            newDurationMs = editedJob.sourceDurationMs,
            newWidth = editedJob.sourceWidth,
            newHeight = editedJob.sourceHeight,
            newFps = editedJob.sourceFrameRate,
            newBitrateBps = editedJob.sourceBitrateBps,
            newRotationDeg = editedJob.sourceRotationDeg,
            newClips = editedJob.clips,
            newSettings = editedJob.settings
        ).copy(
            userSavedTemplates = editedJob.userSavedTemplates
        )
        queueRepository.updateJob(updated)
    }

    private fun syncRenderedOutputsBackToQueuedJob(renderedJob: Job) {
        val targetId = activeQueuedJobContextId ?: return
        val existingQueued = queueRepository.jobs.value.find { it.id == targetId } ?: return
        val stampedClips = renderedJob.clips.map { c ->
            if (c.status == ClipStatus.DONE) {
                JobDependencyMap.stampAllCompletedHashes(c, renderedJob.sourceUri, renderedJob.settings)
            } else c
        }
        val completedProgress = stampedClips.map { c ->
            ClipQueueProgress(
                clipId = c.id,
                title = c.title,
                phase = if (c.status == ClipStatus.DONE) ClipPhase.DONE else ClipPhase.WAITING,
                progressPct = if (c.status == ClipStatus.DONE) 100 else 0
            )
        }
        val allDone = stampedClips.all { it.status == ClipStatus.DONE }
        queueRepository.updateJob(
            existingQueued.copy(
                clips = stampedClips,
                settings = renderedJob.settings,
                clipProgress = completedProgress,
                outdatedSteps = if (allDone) emptySet() else existingQueued.outdatedSteps,
                status = if (allDone) QueueJobStatus.DONE else existingQueued.status,
                userSavedTemplates = renderedJob.userSavedTemplates
            )
        )
    }

    // -------------------------------------------------------------------------
    // JOB SCREEN, EDIT MODE, RECIPES, RELINK & PAUSE-TO-EDIT
    // -------------------------------------------------------------------------



    fun openJobStepEditor(jobId: String, step: JobStepType) {
        val queuedJob = queueRepository.jobs.value.find { it.id == jobId } ?: return
        cancelActiveTranscription(clearError = true)
        clipRangeDirtyInClipStep = false
        editingOriginalJobSnapshot = queuedJob
        previousWizardJobSnapshot = jobRepository.currentJob.value

        val firstClipId = queuedJob.clips.firstOrNull()?.id.orEmpty()
        val hydrated = Job(
            id = queuedJob.id,
            sourceUri = queuedJob.sourceUri,
            sourceName = queuedJob.name,
            sourceDurationMs = queuedJob.sourceDurationMs,
            sourceWidth = queuedJob.sourceWidth,
            sourceHeight = queuedJob.sourceHeight,
            sourceFrameRate = queuedJob.sourceFrameRate,
            sourceBitrateBps = queuedJob.sourceBitrateBps,
            sourceRotationDeg = queuedJob.sourceRotationDeg,
            clips = queuedJob.clips,
            settings = queuedJob.settings,
            currentStepId = when (step) {
                JobStepType.SOURCE -> WizardStep.IMPORT.id
                JobStepType.CLIPS -> WizardStep.CLIP.id
                JobStepType.CAPTIONS -> WizardStep.CAPTIONS.id
                JobStepType.LAYOUT -> WizardStep.LAYOUT.id
                JobStepType.ZOOM -> WizardStep.ZOOM.id
                JobStepType.OUTPUT -> WizardStep.OUTPUT.id
            },
            activeClipId = firstClipId,
            inStudioStage = false,
            inReviewStage = false,
            userSavedTemplates = queuedJob.userSavedTemplates
        )
        jobRepository.updateJob(hydrated)

        _selectedLayoutClipId.value = firstClipId.ifBlank { null }
        _selectedZoomClipId.value = firstClipId.ifBlank { null }
        _selectedImportVideo.value = DeviceVideo(
            id = 1L,
            uri = queuedJob.sourceUri,
            title = queuedJob.name,
            durationMs = queuedJob.sourceDurationMs,
            width = queuedJob.sourceWidth,
            height = queuedJob.sourceHeight,
            frameRate = queuedJob.sourceFrameRate,
            bitrateBps = queuedJob.sourceBitrateBps,
            rotationDeg = queuedJob.sourceRotationDeg
        )

        if (queuedJob.sourceUri.isNotBlank()) {
            clipPlayer.setSource(queuedJob.sourceUri)
            val firstClip = queuedJob.clips.firstOrNull()
            if (step == JobStepType.SOURCE) {
                clipPlayer.pause()
            } else if (firstClip != null) {
                clipPlayer.setClipBounds(
                    firstClip.startMs,
                    firstClip.endMs,
                    loop = (step == JobStepType.CAPTIONS || step == JobStepType.LAYOUT || step == JobStepType.ZOOM)
                )
                clipPlayer.seekTo(firstClip.startMs)
            }
            if (step == JobStepType.LAYOUT || step == JobStepType.ZOOM || step == JobStepType.OUTPUT) {
                applyCurrentLayoutEffect()
            }
        }
        _editingJobStep.value = step
        if (step == JobStepType.CAPTIONS) {
            autoGenerateCaptionsIfNeeded()
        }
    }

    fun cancelJobStepEditor() {
        clipPlayer.pause()
        previousWizardJobSnapshot?.let { prev ->
            jobRepository.updateJob(prev)
        }
        editingOriginalJobSnapshot = null
        previousWizardJobSnapshot = null
        _editingJobStep.value = null
    }

    fun previewEditRedoSummary(): JobRedoSummary? {
        val original = editingOriginalJobSnapshot ?: return null
        val edited = currentJob.value ?: return null
        val step = _editingJobStep.value
        val effectiveUri = if (step == JobStepType.SOURCE) {
            _selectedImportVideo.value?.uri ?: edited.sourceUri
        } else {
            edited.sourceUri
        }
        return JobDependencyMap.evaluateJobRedo(
            originalJob = original,
            newSourceUri = effectiveUri,
            newClips = edited.clips,
            newSettings = edited.settings,
            editedStep = step
        )
    }

    fun commitJobStepEditor(alsoSaveAsRecipe: Boolean, recipeName: String) {
        val originalSnapshot = editingOriginalJobSnapshot ?: return
        val latestOriginal = queueRepository.jobs.value.find { it.id == originalSnapshot.id } ?: originalSnapshot
        val edited = currentJob.value ?: return
        val step = _editingJobStep.value

        val stagedVideo = if (step == JobStepType.SOURCE) _selectedImportVideo.value else null
        val newUri = stagedVideo?.uri ?: edited.sourceUri
        val newName = stagedVideo?.title ?: edited.sourceName
        val newDur = stagedVideo?.durationMs?.takeIf { it > 0L } ?: edited.sourceDurationMs
        val newW = stagedVideo?.width?.takeIf { it > 0 } ?: edited.sourceWidth
        val newH = stagedVideo?.height?.takeIf { it > 0 } ?: edited.sourceHeight
        val newFps = stagedVideo?.frameRate?.takeIf { it > 0f } ?: edited.sourceFrameRate
        val newBitrate = stagedVideo?.bitrateBps?.takeIf { it > 0L } ?: edited.sourceBitrateBps
        val newRot = stagedVideo?.rotationDeg ?: edited.sourceRotationDeg

        val normalizedClips = if (stagedVideo != null && stagedVideo.uri != latestOriginal.sourceUri && newDur > 0L) {
            edited.clips.map { clip ->
                val clampedEnd = clip.endMs.coerceAtMost(newDur).coerceAtLeast(1000L.coerceAtMost(newDur))
                val clampedStart = clip.startMs.coerceIn(0L, (clampedEnd - 500L).coerceAtLeast(0L))
                clip.copy(startMs = clampedStart, endMs = clampedEnd)
            }
        } else {
            edited.clips
        }

        val updatedQueued = JobDependencyMap.applyEditsWithInvalidation(
            originalJob = latestOriginal,
            newSourceUri = newUri,
            newSourceName = newName,
            newDurationMs = newDur,
            newWidth = newW,
            newHeight = newH,
            newFps = newFps,
            newBitrateBps = newBitrate,
            newRotationDeg = newRot,
            newClips = normalizedClips,
            newSettings = edited.settings,
            editedStep = step
        ).copy(
            sourceMissing = if (stagedVideo != null && stagedVideo.uri != latestOriginal.sourceUri) false else latestOriginal.sourceMissing,
            error = if (stagedVideo != null && stagedVideo.uri != latestOriginal.sourceUri) null else latestOriginal.error
        )

        queueRepository.updateJob(updatedQueued)

        if (alsoSaveAsRecipe) {
            val recipe = JobDependencyMap.buildRecipeFromQueuedJob(updatedQueued, recipeName)
            queueRepository.saveRecipe(recipe)
            _paritySavedMessage.value = "Saved changes & recipe \"${recipe.name}\""
        } else {
            val outdatedCount = updatedQueued.clips.count { it.outdated }
            _paritySavedMessage.value = if (outdatedCount > 0) {
                "Saved changes ($outdatedCount clip${if (outdatedCount == 1) "" else "s"} marked out of date)"
            } else {
                "Saved changes"
            }
        }

        clipPlayer.pause()
        previousWizardJobSnapshot?.let { prev ->
            jobRepository.updateJob(prev)
        }
        editingOriginalJobSnapshot = null
        previousWizardJobSnapshot = null
        _editingJobStep.value = null
    }

    fun setClipLayoutOverrideMode(clipId: String, modeKey: String?) {
        val job = currentJob.value ?: return
        val overrideLayout: Layout? = when (modeKey) {
            "FIT" -> {
                val baseFit = (job.settings.layout as? Layout.Fit) ?: Layout.Fit()
                baseFit
            }
            "FILL" -> Layout.Fill()
            "SPLIT" -> Layout.Split()
            else -> null
        }
        val updatedClips = job.clips.map { clip ->
            if (clip.id == clipId) clip.copy(layoutOverride = overrideLayout) else clip
        }
        jobRepository.updateJob(enforceZoomCapAcrossJob(job.copy(clips = updatedClips)))
        applyCurrentLayoutEffect()
    }

    fun renameQueuedJob(jobId: String, newName: String) {
        queueRepository.renameJob(jobId, newName)
    }

    fun setQueuedJobMode(jobId: String, mode: QueueMode) {
        queueRepository.setJobMode(jobId, mode)
    }

    fun enqueueDraftQueuedJob(jobId: String) {
        queueRepository.enqueueDraftJob(jobId)
        QueueScheduler.enqueueIfNeeded(getApplication(), respectScheduleDelay = false)
    }

    fun duplicateQueuedJobWithVideo(templateJobId: String, video: DeviceVideo) {
        val dup = queueRepository.duplicateJobWithNewSource(
            templateJobId = templateJobId,
            newSourceUri = video.uri,
            newName = video.title.substringBeforeLast(".").ifBlank { video.title },
            durationMs = video.durationMs,
            width = video.width,
            height = video.height,
            fps = video.frameRate,
            bitrateBps = video.bitrateBps,
            rotationDeg = video.rotationDeg
        ) ?: return
        _selectedQueueJobId.value = dup.id
        _isQueueScreenOpen.value = false
        _paritySavedMessage.value = "Duplicated as Draft: ${dup.name}"
    }

    fun duplicateQueuedJobWithUri(templateJobId: String, uri: Uri) {
        viewModelScope.launch {
            try {
                getApplication<Application>().contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppErrorReporter.report(
                    source = "MainViewModel",
                    throwable = t,
                    userMessage = "Ephemeral read permission only for duplicated job video: ${t.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
            }
            if (!videoRepository.isUriReadable(uri.toString())) {
                _paritySavedMessage.value = "Could not read selected video"
                return@launch
            }
            val video = videoRepository.resolveVideoMetadata(uri)
            duplicateQueuedJobWithVideo(templateJobId, video)
        }
    }

    fun relinkQueuedJobWithVideo(jobId: String, video: DeviceVideo) {
        queueRepository.relinkJobSource(
            jobId = jobId,
            newSourceUri = video.uri,
            newName = video.title.substringBeforeLast(".").ifBlank { video.title },
            durationMs = video.durationMs,
            width = video.width,
            height = video.height,
            fps = video.frameRate,
            bitrateBps = video.bitrateBps,
            rotationDeg = video.rotationDeg
        )
        QueueScheduler.enqueueIfNeeded(getApplication(), respectScheduleDelay = false)
        _paritySavedMessage.value = "Relinked source video"
    }

    fun relinkQueuedJobWithUri(jobId: String, uri: Uri) {
        viewModelScope.launch {
            try {
                getApplication<Application>().contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppErrorReporter.report(
                    source = "MainViewModel",
                    throwable = t,
                    userMessage = "Ephemeral read permission only for relinked job video: ${t.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
            }
            if (!videoRepository.isUriReadable(uri.toString())) {
                _paritySavedMessage.value = "Could not open relinked video"
                return@launch
            }
            val video = videoRepository.resolveVideoMetadata(uri)
            relinkQueuedJobWithVideo(jobId, video)
        }
    }

    fun saveQueuedJobAsRecipe(jobId: String, recipeName: String) {
        val queuedJob = queueRepository.jobs.value.find { it.id == jobId } ?: return
        val recipe = JobDependencyMap.buildRecipeFromQueuedJob(queuedJob, recipeName)
        queueRepository.saveRecipe(recipe)
        _paritySavedMessage.value = "Saved recipe: ${recipe.name}"
    }

    fun applyRecipeToQueuedJob(jobId: String, recipe: Recipe) {
        val queuedJob = queueRepository.jobs.value.find { it.id == jobId } ?: return
        val (resolvedBg, notice) = com.example.util.BackgroundStorageHelper.resolveBackground(getApplication(), recipe.background)
        val updated = JobDependencyMap.applyRecipeToJob(queuedJob, recipe.copy(background = resolvedBg))
        queueRepository.updateJob(updated)
        _paritySavedMessage.value = notice ?: "Applied recipe: ${recipe.name}"
    }

    fun pauseJobSafely(jobId: String) {
        queueRepository.pauseJob(jobId)
        _paritySavedMessage.value = "Will pause as soon as the current step finishes"
    }

    fun cancelStepAndPauseJob(jobId: String) {
        queueRepository.pauseJob(jobId)
        QueueScheduler.cancelAllWork(getApplication())
        queueRepository.recoverInterruptedJobs(cleanMediaStore = false)
        QueueScheduler.enqueueIfNeeded(getApplication(), respectScheduleDelay = false)
        _paritySavedMessage.value = "Stopped current step and paused job"
    }

    fun reRenderOutdatedQueuedClips(jobId: String) {
        queueRepository.enqueueOutdatedClips(jobId)
        QueueScheduler.enqueueIfNeeded(getApplication(), respectScheduleDelay = false)
        _paritySavedMessage.value = "Re-running outdated clips"
    }

    // -------------------------------------------------------------------------
    // DEBUG: REVIEW & SHARPNESS TEST FRAME SAVERS
    // -------------------------------------------------------------------------

    fun saveReviewTestFrame(clipId: String, timeMs: Long) {
        viewModelScope.launch {
            val job = currentJob.value ?: return@launch
            val clip = job.clips.find { it.id == clipId } ?: return@launch
            val uri = ReviewTestFrameSaver.saveReviewTestFrame(
                context = getApplication(),
                thumbnailRepository = thumbnailRepository,
                sourceUriString = job.sourceUri,
                clip = clip,
                settings = job.settings,
                presentationTimeMs = timeMs
            )
            _paritySavedMessage.value = if (uri != null) "Review test frame saved to Pictures/Clip Farm" else "Failed to save test frame"
        }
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
                fallbackDurationMs = durationMs
            )
            _waveformState.value = result
        }
    }

    override fun onCleared() {
        super.onCleared()
        cancelActiveTranscription(clearError = false)
        preparationJob?.cancel()
        studioExportObserverJob?.cancel()
        trimExportJob?.cancel()
        waveformJob?.cancel()
        micDictationJob?.cancel()
        testZoomClearJob?.cancel()
        micAudioRecorder.stopRecording()
        networkMonitor.unregister()
        clipPlayer.release()
        exportManager.release()
        whisProviderReleaseCheck()
    }
}


