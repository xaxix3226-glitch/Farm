package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.DeviceVideo
import com.example.data.repository.ClipFarmStorageSummary
import com.example.data.repository.ExportedVideoItem
import com.example.data.repository.JobRepository
import com.example.data.repository.MediaDeleteOutcome
import com.example.data.repository.ThumbnailRepository
import com.example.data.repository.VideoRepository
import com.example.data.repository.VideoTemplateRepository
import com.example.data.repository.WaveformExtractor
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.FontRepository
import com.example.util.FontSelfCheckResult
import com.example.BuildConfig
import androidx.media3.common.Player
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.domain.transcription.OnDeviceTranscriptionWorker
import com.example.data.repository.FindClipsRepository
import com.example.domain.findclips.ClipCountOption
import com.example.domain.findclips.ClipLengthOption
import com.example.domain.findclips.FindClipsDiagnostics
import com.example.domain.findclips.FindClipsJobRecord
import com.example.domain.findclips.FindClipsJobStatus
import com.example.domain.findclips.FindClipsStep
import com.example.domain.findclips.FindClipsTranscriptionOption
import com.example.domain.findclips.FindClipsWorker
import com.example.domain.GeminiModels
import com.example.domain.caption.ApiKeyTestResult
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionCustomizationPresets
import com.example.domain.caption.CaptionSafeZones
import com.example.domain.caption.CaptionTimingCheckResult
import com.example.domain.caption.CaptionTimingChecker
import com.example.domain.caption.GeminiAnalysisMerger
import com.example.domain.caption.TemplateColorKind
import com.example.domain.caption.GeminiAnalysisOutcome
import com.example.domain.caption.GeminiAnalysisWorker
import com.example.domain.caption.GeminiClipAnalysisResult
import com.example.domain.caption.GeminiClipAnalyzer
import com.example.domain.caption.GeminiModelTestResult
import com.example.domain.caption.HookTitleSuggester
import com.example.domain.caption.PostTextOutcome
import com.example.domain.caption.PostTextResult
import com.example.domain.caption.TranscriptSuggestionRemapper
import android.graphics.Bitmap
import com.example.ui.transcriptpdf.TranscriptPdfController
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.AspectRatio
import com.example.domain.model.TextCard
import com.example.domain.model.AudioSettings
import com.example.domain.model.ScalerQuality
import com.example.domain.model.SharpeningMode
import com.example.domain.model.Background
import com.example.domain.model.BackgroundMode
import com.example.domain.model.BoxOverride
import com.example.domain.model.CaptionBehaviorSettings
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.Clip
import com.example.domain.model.ColorAdjustments
import com.example.domain.model.ColorPreset
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.GeminiClipAnalysis
import com.example.domain.model.FLASH_DEFAULT_INTENSITY
import com.example.domain.model.FLASH_DURATION_SEC
import com.example.domain.model.FLASH_MAX_DURATION_SEC
import com.example.domain.model.FLASH_MAX_INTENSITY
import com.example.domain.model.FLASH_MIN_DURATION_SEC
import com.example.domain.model.FLASH_MIN_INTENSITY
import com.example.domain.model.HookFlash
import com.example.domain.model.HighlightTransitionMode
import com.example.domain.model.HookTitle
import com.example.domain.model.PauseCutEdit
import com.example.domain.model.ShadowOverride
import com.example.domain.model.DisplayMode
import com.example.domain.model.Job
import com.example.domain.model.JobSettings
import com.example.domain.model.Layout
import com.example.domain.model.Recipe
import com.example.domain.model.SuggestedEmoji
import com.example.domain.model.TemplateVariantPair
import com.example.domain.model.UserSavedTemplate
import com.example.domain.model.VideoTemplate
import com.example.domain.model.VideoTemplateGroup
import com.example.domain.model.VideoTemplateMapper
import com.example.domain.model.VideoWindow
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.domain.model.WordStyle
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.wizardSteps
import com.example.domain.transcription.AudioRmsAnalysis
import com.example.domain.transcription.ClipAudioRange
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.domain.transcription.CustomWordCorrector
import com.example.domain.transcription.DetectedPause
import com.example.domain.transcription.MicAudioRecorder
import com.example.domain.transcription.PauseDetector
import com.example.domain.transcription.PauseSensitivity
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
import com.example.domain.caption.InvalidGeminiKeyException
import com.example.domain.model.ClipStatus
import com.example.domain.transcription.InvalidTranscriptionKeyException
import com.example.domain.transcription.MissingTranscriptionKeyException
import com.example.util.ApiKeyErrorFormatter
import com.example.util.ApiKeyStatus
import com.example.util.BrandColorStore
import com.example.util.CaptionTestFrameSaver
import com.example.util.NetworkMonitor
import com.example.util.NetworkStatus
import com.example.util.PasteClipParseResult
import com.example.util.PasteClipRangesParser
import com.example.util.SecureApiKeyStore
import com.example.util.SharpnessTestFrameSaver
import com.example.util.SrtExporter
import com.example.domain.findclips.FoundClipCandidate
import com.example.domain.findclips.FoundMomentStatus
import com.example.domain.layout.CameraCutDetector
import com.example.domain.layout.ShotFramingMath
import com.example.domain.model.FramingShot
import com.example.domain.model.ShotCrop
import com.example.domain.model.ShotFramingPlan
import com.example.domain.model.ShotSplitConfig
import com.example.domain.model.ShotSplitMode
import com.example.domain.model.SplitHalfFraming
import com.example.domain.model.SplitSecondSourceMode
import com.example.export.ClipExportService
import com.example.export.ClipRenderEngine
import com.example.util.TimeUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job as CoroutineJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.lang.ref.WeakReference
import java.util.UUID

class MainViewModel internal constructor(
    application: Application,
    val secureApiKeyStore: SecureApiKeyStore
) : AndroidViewModel(application) {

    constructor(application: Application) : this(application, SecureApiKeyStore(application))

    val jobRepository = JobRepository(application)
    val videoRepository = VideoRepository(application)
    val thumbnailRepository = ThumbnailRepository(application)
    val findClipsRepository = FindClipsRepository(application)
    val clipPlayer = ClipPlayer(application)
    val exportManager = ExportManager(application)
    val exportQueueRepository = ExportQueueRepository(application)
    val queueItems: StateFlow<List<ExportQueueItem>> = exportQueueRepository.items

    val whisperDownloadQueue = com.example.domain.transcription.WhisperModelDownloadQueue.getInstance(application)
    val whisperModelManager = whisperDownloadQueue.modelManager
    val whisperProvider = WhisperProvider(application, whisperModelManager)
    val networkMonitor = NetworkMonitor(application)
    val networkStatus: StateFlow<NetworkStatus> = networkMonitor.status
    val geminiKeyStatus: StateFlow<ApiKeyStatus> = secureApiKeyStore.geminiKeyStatus
    val transcriptionKeyStatus: StateFlow<ApiKeyStatus> = secureApiKeyStore.transcriptionKeyStatus
    val geminiStorageError: StateFlow<String?> = secureApiKeyStore.geminiStorageError
    val transcriptionStorageError: StateFlow<String?> = secureApiKeyStore.transcriptionStorageError
    var geminiClipAnalyzer = GeminiClipAnalyzer(isOnlineProvider = { networkMonitor.isOnline() })
        internal set
    internal var pauseAudioAnalyzer: suspend (String, Long, Long, (Float) -> Unit) -> AudioRmsAnalysis =
        { sourceUri, clipStartMs, clipEndMs, onProgress ->
            PauseDetector.analyzeClipAudio(
                context = getApplication(),
                sourceUriString = sourceUri,
                clipStartMs = clipStartMs,
                clipEndMs = clipEndMs,
                onProgress = onProgress
            )
        }
    internal var cameraCutDetector: suspend (String, Long, Long, (Float) -> Unit) -> List<Long> =
        { sourceUri, clipStartMs, clipEndMs, onProgress ->
            CameraCutDetector.detectCameraCuts(
                context = getApplication(),
                sourceUriString = sourceUri,
                clipStartMs = clipStartMs,
                clipEndMs = clipEndMs,
                onProgress = onProgress
            )
        }
    var cloudTranscriptionProvider = CloudTranscriptionProvider(
        context = application,
        networkMonitor = networkMonitor,
        apiKeyProvider = {
            secureApiKeyStore.getTranscriptionApiKey().ifBlank {
                ApiKeyErrorFormatter.normalizePastedApiKey(BuildConfig.GEMINI_API_KEY)
                    .takeIf { it != "GEMINI_API_KEY_DEFAULT_VALUE" }
                    .orEmpty()
            }
        }
    )
        internal set
    private val micAudioRecorder = MicAudioRecorder(application)
    val micAmplitude: StateFlow<Float> = micAudioRecorder.amplitude

    private val recipesJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val recipesFile = File(application.filesDir, "recipes.json")
    private val _savedRecipes = MutableStateFlow<List<Recipe>>(loadRecipesFromDisk())
    val savedRecipes: StateFlow<List<Recipe>> = _savedRecipes.asStateFlow()

    private val videoTemplateRepository = VideoTemplateRepository(File(application.filesDir, "video_templates.json"))
    val videoTemplates: StateFlow<List<VideoTemplate>> = videoTemplateRepository.templates
    private val _selectedVideoTemplateId = MutableStateFlow<String?>(null)
    val selectedVideoTemplateId: StateFlow<String?> = _selectedVideoTemplateId.asStateFlow()
    private var lastPauseSensitivity: PauseSensitivity = PauseSensitivity.BALANCED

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

    enum class ClipTranscriptionStatus(val label: String) {
        WAITING("waiting"),
        TRANSCRIBING("transcribing"),
        READY("ready")
    }

    private val _clipTranscriptionStatuses = MutableStateFlow<Map<String, ClipTranscriptionStatus>>(emptyMap())
    val clipTranscriptionStatuses: StateFlow<Map<String, ClipTranscriptionStatus>> = _clipTranscriptionStatuses.asStateFlow()

    private val _transcribingProjectIds = MutableStateFlow<Set<String>>(emptySet())
    val transcribingProjectIds: StateFlow<Set<String>> = _transcribingProjectIds.asStateFlow()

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
        data class Error(
            val message: String,
            val attemptedMode: TranscriptionMode,
            val clipId: String? = null,
            val isMissingKey: Boolean = false
        ) : ClipTranscriptionState
        data class Cancelled(
            val clipId: String? = null
        ) : ClipTranscriptionState
    }

    private data class TranscriptEditSnapshot(
        val words: List<Word>,
        val hasManualEdits: Boolean,
        val geminiAnalysis: GeminiClipAnalysis = GeminiClipAnalysis()
    )

    data class PauseReviewItem(
        val pause: DetectedPause,
        val isRestored: Boolean = false
    )

    sealed interface TightenPausesUiState {
        data object Hidden : TightenPausesUiState
        data class Analyzing(
            val clipId: String,
            val progress: Float
        ) : TightenPausesUiState
        data class Ready(
            val clipId: String,
            val sensitivity: PauseSensitivity,
            val waveformBars: List<Float>,
            val clipDurationMs: Long,
            val items: List<PauseReviewItem>,
            val previewingPauseId: String? = null
        ) : TightenPausesUiState
        data class Error(
            val clipId: String,
            val message: String
        ) : TightenPausesUiState
    }

    enum class PauseRemovalOption(val label: String, val sensitivity: PauseSensitivity?) {
        OFF("Off", null),
        GENTLE("Gentle", PauseSensitivity.GENTLE),
        BALANCED("Balanced", PauseSensitivity.BALANCED),
        TIGHT("Tight", PauseSensitivity.TIGHT)
    }

    data class RemovePausesTrayUiState(
        val clipId: String = "",
        val selectedOption: PauseRemovalOption = PauseRemovalOption.OFF,
        val isAnalyzing: Boolean = false,
        val cutCount: Int = 0,
        val removedMs: Long = 0L,
        val errorMessage: String? = null
    ) {
        val summaryText: String
            get() = when {
                isAnalyzing -> "Analyzing audio..."
                errorMessage != null -> errorMessage
                cutCount > 0 -> {
                    val secs = String.format(java.util.Locale.US, "%.1f", removedMs / 1000f)
                    "Removes $secs s ($cutCount ${if (cutCount == 1) "pause" else "pauses"})"
                }
                selectedOption != PauseRemovalOption.OFF -> "No long pauses to remove"
                else -> "Off · Original clip"
            }
    }

    private data class PauseCutUndoSnapshot(
        val words: List<Word>,
        val pauseCuts: List<PauseCutEdit>,
        val hasManualEdits: Boolean,
        val geminiAnalysis: GeminiClipAnalysis,
        val hookFlashes: List<HookFlash>,
        val textCards: List<TextCard>,
        val hookTitle: HookTitle,
        val appliedOption: PauseRemovalOption,
        val restoredPauseStarts: Set<Long>
    )

    private val _pendingTranscriptionRequest = MutableStateFlow<PendingTranscriptionRequest?>(null)
    val pendingTranscriptionRequest: StateFlow<PendingTranscriptionRequest?> = _pendingTranscriptionRequest.asStateFlow()

    private val _clipTranscriptionState = MutableStateFlow<ClipTranscriptionState>(ClipTranscriptionState.Idle)
    val clipTranscriptionState: StateFlow<ClipTranscriptionState> = _clipTranscriptionState.asStateFlow()

    private val _pendingRegenerateConfirmationClipId = MutableStateFlow<String?>(null)
    val pendingRegenerateConfirmationClipId: StateFlow<String?> = _pendingRegenerateConfirmationClipId.asStateFlow()

    private val settingsPrefs = application.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
    private val _defaultTranscriptionMode = MutableStateFlow(loadDefaultTranscriptionMode())
    val defaultTranscriptionMode: StateFlow<TranscriptionMode> = _defaultTranscriptionMode.asStateFlow()

    private val _defaultOfflineModelId = MutableStateFlow(loadDefaultOfflineModelId())
    val defaultOfflineModelId: StateFlow<String> = _defaultOfflineModelId.asStateFlow()

    private val _developerMode = MutableStateFlow(settingsPrefs.getBoolean(KEY_DEVELOPER_MODE, false))
    val developerMode: StateFlow<Boolean> = _developerMode.asStateFlow()

    private val _pendingModeSwitchTarget = MutableStateFlow<TranscriptionMode?>(null)
    val pendingModeSwitchTarget: StateFlow<TranscriptionMode?> = _pendingModeSwitchTarget.asStateFlow()

    val brandColors: StateFlow<List<Long>> = BrandColorStore.brandColors

    private val _captionCustomNotice = MutableStateFlow<String?>(null)
    val captionCustomNotice: StateFlow<String?> = _captionCustomNotice.asStateFlow()

    private val _applyAllConfirmCount = MutableStateFlow<Int?>(null)
    val applyAllConfirmCount: StateFlow<Int?> = _applyAllConfirmCount.asStateFlow()

    private val _tightenPausesState = MutableStateFlow<TightenPausesUiState>(TightenPausesUiState.Hidden)
    val tightenPausesState: StateFlow<TightenPausesUiState> = _tightenPausesState.asStateFlow()

    private val _removePausesTrayState = MutableStateFlow(RemovePausesTrayUiState())
    val removePausesTrayState: StateFlow<RemovePausesTrayUiState> = _removePausesTrayState.asStateFlow()

    private val transcriptUndoByClip = HashMap<String, ArrayDeque<TranscriptEditSnapshot>>()
    private val transcriptRedoByClip = HashMap<String, ArrayDeque<TranscriptEditSnapshot>>()
    private val pauseCutUndoByClip = HashMap<String, ArrayDeque<PauseCutUndoSnapshot>>()
    private val _canUndoTranscript = MutableStateFlow(false)
    val canUndoTranscript: StateFlow<Boolean> = _canUndoTranscript.asStateFlow()
    private val _canRedoTranscript = MutableStateFlow(false)
    val canRedoTranscript: StateFlow<Boolean> = _canRedoTranscript.asStateFlow()
    private val _canUndoPauseCuts = MutableStateFlow(false)
    val canUndoPauseCuts: StateFlow<Boolean> = _canUndoPauseCuts.asStateFlow()
    private val _lastAppliedPauseCutCount = MutableStateFlow(0)
    val lastAppliedPauseCutCount: StateFlow<Int> = _lastAppliedPauseCutCount.asStateFlow()

    private val transcriptionJobsByProject = HashMap<String, CoroutineJob>()
    private val transcriptionGenerationByProject = HashMap<String, Long>()
    private val transcriptionSignatureByProject = HashMap<String, String>()
    private val activeTranscribingClipByProject = HashMap<String, String>()
    private val waitingClipsByProject = HashMap<String, MutableSet<String>>()
    private val readyClipsByProject = HashMap<String, MutableSet<String>>()
    private val failedClipsByProject = HashMap<String, MutableSet<String>>()
    private val cancelledClipsByProject = HashMap<String, MutableSet<String>>()
    private val latestRunningStateByProject = HashMap<String, ClipTranscriptionState.Running>()
    private val activeOnDeviceWorkByProject = HashMap<String, Triple<String, UUID?, Long>>()
    private val clipSaveMutexByProject = HashMap<String, Mutex>()

    private val _isEditingBatchClip = MutableStateFlow(false)
    val isEditingBatchClip: StateFlow<Boolean> = _isEditingBatchClip.asStateFlow()

    private val _isColorHoldToCompare = MutableStateFlow(false)
    val isColorHoldToCompare: StateFlow<Boolean> = _isColorHoldToCompare.asStateFlow()

    private var lastColorPreviewUpdateMs: Long = 0L
    private var colorPreviewThrottleJob: CoroutineJob? = null

    private val autoTranscriptionJob: CoroutineJob?
        get() = currentJob.value?.let { transcriptionJobsByProject[it.id] }
    private var clipRangeDirtyInClipStep: Boolean = false
    @Volatile
    private var userOverrodePlaybackDuringOnDeviceTranscription: Boolean = false
    private val seenTerminalOnDeviceWorkIds = HashSet<UUID>()

    private fun clipSaveMutexFor(jobId: String): Mutex = synchronized(clipSaveMutexByProject) {
        clipSaveMutexByProject.getOrPut(jobId) { Mutex() }
    }

    private fun isProjectGenerationActive(jobId: String, genId: Long): Boolean {
        return transcriptionGenerationByProject[jobId] == genId
    }

    private fun refreshTranscribingProjectIds() {
        _transcribingProjectIds.value = transcriptionJobsByProject
            .filterValues { it.isActive }
            .keys
            .toSet()
    }

    private fun refreshClipTranscriptionStatuses(job: Job? = currentJob.value) {
        if (job == null) {
            _clipTranscriptionStatuses.value = emptyMap()
            return
        }
        val activeClip = activeTranscribingClipByProject[job.id]
        val waitingSet = waitingClipsByProject[job.id].orEmpty()
        val readySet = readyClipsByProject[job.id].orEmpty()
        val failedSet = failedClipsByProject[job.id].orEmpty()
        val cancelledSet = cancelledClipsByProject[job.id].orEmpty()
        _clipTranscriptionStatuses.value = job.clips.associate { clip ->
            val status = when {
                activeClip == clip.id -> ClipTranscriptionStatus.TRANSCRIBING
                waitingSet.contains(clip.id) -> ClipTranscriptionStatus.WAITING
                clip.id in readySet -> ClipTranscriptionStatus.READY
                clip.hasManualTranscriptEdits || clip.transcriptHash != null -> ClipTranscriptionStatus.READY
                clip.id in failedSet || clip.id in cancelledSet -> ClipTranscriptionStatus.WAITING
                clip.words.any { !it.outsideClip } -> ClipTranscriptionStatus.READY
                else -> ClipTranscriptionStatus.WAITING
            }
            clip.id to status
        }
    }

    private fun isOnDeviceTranscriptionActive(): Boolean {
        val job = currentJob.value ?: return false
        return transcriptionJobsByProject[job.id]?.isActive == true &&
            job.settings.captionSettings.mode == TranscriptionMode.ON_DEVICE_WHISPER
    }

    private fun pausePreviewForOnDeviceTranscriptionIfNeeded() {
        if (!userOverrodePlaybackDuringOnDeviceTranscription &&
            (clipPlayer.isPlaying.value || clipPlayer.exoPlayer.playWhenReady)
        ) {
            clipPlayer.pause()
        }
    }

    private val onDeviceTranscriptionPlayerListener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!isOnDeviceTranscriptionActive()) return
            if (playWhenReady) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                    userOverrodePlaybackDuringOnDeviceTranscription = true
                } else if (!userOverrodePlaybackDuringOnDeviceTranscription) {
                    clipPlayer.pause()
                }
            } else if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                userOverrodePlaybackDuringOnDeviceTranscription = false
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying && isOnDeviceTranscriptionActive() && !userOverrodePlaybackDuringOnDeviceTranscription) {
                clipPlayer.pause()
            }
        }
    }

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
    private var micDictationGenerationId: Long = 0L

    private val _layoutFallbackMessage = MutableStateFlow<String?>(null)
    val layoutFallbackMessage: StateFlow<String?> = _layoutFallbackMessage.asStateFlow()

    private val _selectedLayoutClipId = MutableStateFlow<String?>(null)
    val selectedLayoutClipId: StateFlow<String?> = _selectedLayoutClipId.asStateFlow()

    private val _layoutGestureHudActive = MutableStateFlow(false)
    val layoutGestureHudActive: StateFlow<Boolean> = _layoutGestureHudActive.asStateFlow()

    private val _shotCutDetectionInProgress = MutableStateFlow(false)
    val shotCutDetectionInProgress: StateFlow<Boolean> = _shotCutDetectionInProgress.asStateFlow()

    private val _shotCutDetectionProgress = MutableStateFlow(0f)
    val shotCutDetectionProgress: StateFlow<Float> = _shotCutDetectionProgress.asStateFlow()

    private val _shotCutDetectionError = MutableStateFlow<String?>(null)
    val shotCutDetectionError: StateFlow<String?> = _shotCutDetectionError.asStateFlow()

    private val _selectedFramingShotId = MutableStateFlow<String?>(null)
    val selectedFramingShotId: StateFlow<String?> = _selectedFramingShotId.asStateFlow()

    private var shotCutDetectionJob: CoroutineJob? = null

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
        val playheadMs: Long,
        val timelineDomain: Pair<Long, Long>? = null
    )

    private val _clipSegments = MutableStateFlow<List<TimelineSegment>>(emptyList())
    val clipSegments: StateFlow<List<TimelineSegment>> = _clipSegments.asStateFlow()

    private val _selectedClipSegmentId = MutableStateFlow<String?>(null)
    val selectedClipSegmentId: StateFlow<String?> = _selectedClipSegmentId.asStateFlow()

    private val _clipTimelineDomain = MutableStateFlow<Pair<Long, Long>?>(null)
    val clipTimelineDomain: StateFlow<Pair<Long, Long>?> = _clipTimelineDomain.asStateFlow()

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

    private val _isSettingsOpen = MutableStateFlow(false)
    val isSettingsOpen: StateFlow<Boolean> = _isSettingsOpen.asStateFlow()

    private val _isTranscriptPdfOpen = MutableStateFlow(false)
    val isTranscriptPdfOpen: StateFlow<Boolean> = _isTranscriptPdfOpen.asStateFlow()

    val transcriptPdfController by lazy {
        TranscriptPdfController(
            application = getApplication(),
            scope = viewModelScope,
            videoRepository = videoRepository,
            modelManager = whisperModelManager
        )
    }

    enum class CutOnlyRatioOption(val label: String) {
        ORIGINAL("Original"),
        NINE_SIXTEEN("9:16"),
        SIXTEEN_NINE("16:9")
    }

    sealed interface CutOnlyExportState {
        data object Idle : CutOnlyExportState
        data class Exporting(
            val momentId: String,
            val title: String,
            val progressPercent: Int
        ) : CutOnlyExportState
        data class Done(
            val momentId: String,
            val uriString: String?,
            val filePath: String?
        ) : CutOnlyExportState
        data class Error(
            val momentId: String,
            val message: String
        ) : CutOnlyExportState
    }

    private val _isFindClipsStartOpen = MutableStateFlow(false)
    val isFindClipsStartOpen: StateFlow<Boolean> = _isFindClipsStartOpen.asStateFlow()

    private val _isFindClipsWorkingOpen = MutableStateFlow(false)
    val isFindClipsWorkingOpen: StateFlow<Boolean> = _isFindClipsWorkingOpen.asStateFlow()

    private val _isFindClipsResultsOpen = MutableStateFlow(false)
    val isFindClipsResultsOpen: StateFlow<Boolean> = _isFindClipsResultsOpen.asStateFlow()

    private val _isFindClipsMomentPreviewOpen = MutableStateFlow(false)
    val isFindClipsMomentPreviewOpen: StateFlow<Boolean> = _isFindClipsMomentPreviewOpen.asStateFlow()

    private val _selectedFindClipsMomentId = MutableStateFlow<String?>(null)
    val selectedFindClipsMomentId: StateFlow<String?> = _selectedFindClipsMomentId.asStateFlow()

    private val _cutOnlyExportState = MutableStateFlow<CutOnlyExportState>(CutOnlyExportState.Idle)
    val cutOnlyExportState: StateFlow<CutOnlyExportState> = _cutOnlyExportState.asStateFlow()

    private var cutOnlyExportJob: CoroutineJob? = null

    private val _findClipsSelectedVideo = MutableStateFlow<DeviceVideo?>(null)
    val findClipsSelectedVideo: StateFlow<DeviceVideo?> = _findClipsSelectedVideo.asStateFlow()

    private val _findClipsIsLoadingVideo = MutableStateFlow(false)
    val findClipsIsLoadingVideo: StateFlow<Boolean> = _findClipsIsLoadingVideo.asStateFlow()

    private val _findClipsPickError = MutableStateFlow<String?>(null)
    val findClipsPickError: StateFlow<String?> = _findClipsPickError.asStateFlow()

    private val _findClipsCount = MutableStateFlow(ClipCountOption.AUTO)
    val findClipsCount: StateFlow<ClipCountOption> = _findClipsCount.asStateFlow()

    private val _findClipsTranscription = MutableStateFlow(findClipsRepository.getLastTranscriptionOption())
    val findClipsTranscription: StateFlow<FindClipsTranscriptionOption> = _findClipsTranscription.asStateFlow()

    private val _findClipsLengths = MutableStateFlow(setOf(ClipLengthOption.MEDIUM))
    val findClipsLengths: StateFlow<Set<ClipLengthOption>> = _findClipsLengths.asStateFlow()

    private val _findClipsLookForQuery = MutableStateFlow("")
    val findClipsLookForQuery: StateFlow<String> = _findClipsLookForQuery.asStateFlow()

    private val _findClipsVideoDescription = MutableStateFlow("")
    val findClipsVideoDescription: StateFlow<String> = _findClipsVideoDescription.asStateFlow()

    val findClipsJobRecord: StateFlow<FindClipsJobRecord> = findClipsRepository.jobRecord
    val findClipsDiagnostics: StateFlow<FindClipsDiagnostics?> = findClipsRepository.diagnostics

    sealed interface GeminiQuickTestState {
        data object Idle : GeminiQuickTestState
        data class Testing(val modelId: String) : GeminiQuickTestState
        data class Result(val message: String, val isSuccess: Boolean) : GeminiQuickTestState
    }

    private val _geminiQuickTestState = MutableStateFlow<GeminiQuickTestState>(GeminiQuickTestState.Idle)
    val geminiQuickTestState: StateFlow<GeminiQuickTestState> = _geminiQuickTestState.asStateFlow()

    private var returnToHomeOnCloseSettings: Boolean = true
    private var returnToFindClipsStartOnCloseSettings: Boolean = false
    private var returnToFindClipsWorkingOnCloseSettings: Boolean = false
    private var returnToFindClipsResultsOnCloseSettings: Boolean = false
    private var geminiKeyTestJob: CoroutineJob? = null
    private var geminiTestGenerationId: Long = 0L
    private var geminiQuickTestJob: CoroutineJob? = null
    private var geminiQuickTestGenerationId: Long = 0L
    private var transcriptionKeyTestJob: CoroutineJob? = null
    private var transcriptionTestGenerationId: Long = 0L
    private val geminiAnalysisJobsByClip = HashMap<String, CoroutineJob>()
    private val geminiAnalysisGenerationByClip = HashMap<String, Long>()
    private val geminiQuotaWaitJobsByClip = HashMap<String, CoroutineJob>()
    private val postTextJobsByClip = HashMap<String, CoroutineJob>()
    private val postTextGenerationByClip = HashMap<String, Long>()
    private val postTextQuotaWaitJobsByClip = HashMap<String, CoroutineJob>()
    private var pauseAnalysisJob: CoroutineJob? = null
    private val cachedPauseAudioAnalysisByClip = HashMap<String, Pair<String, AudioRmsAnalysis>>()
    private val restoredPauseStartsByClip = HashMap<String, MutableSet<Long>>()
    private val appliedPauseOptionByClip = HashMap<String, PauseRemovalOption>()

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
        BrandColorStore.reload(application)
        clipPlayer.exoPlayer.addListener(onDeviceTranscriptionPlayerListener)

        runCatching { exportQueueRepository.markUnfinishedInterruptedOnStartup() }

        viewModelScope.launch {
            jobRepository.recentProjects.collect {
                _unfinishedJob.value = jobRepository.mostRecentUnfinishedJob()
            }
        }

        viewModelScope.launch {
            clipPlayer.isPlaying.collect { playing ->
                if (!playing) {
                    val readyState = _tightenPausesState.value as? TightenPausesUiState.Ready
                    if (readyState != null && readyState.previewingPauseId != null) {
                        clipPlayer.restorePreviousBoundsIfTemporary()
                        syncPlayerPauseSkipsForActiveClip()
                        _tightenPausesState.value = readyState.copy(previewingPauseId = null)
                    }
                }
            }
        }

        viewModelScope.launch {
            jobRepository.currentJob.collect { job ->
                refreshClipTranscriptionStatuses(job)
                if (job != null) {
                    val running = _clipTranscriptionState.value as? ClipTranscriptionState.Running
                    if (running != null && running.clipId != null) {
                        val isSameJob = activeTranscribingClipByProject[job.id] == running.clipId ||
                            activeOnDeviceWorkByProject[job.id]?.first == running.clipId
                        if (isSameJob) {
                            val clipWords = job.clips.find { it.id == running.clipId }?.words.orEmpty()
                            val visibleCount = clipWords.count { !it.outsideClip }
                            val currentPartialCount = running.partialWords.count { !it.outsideClip }
                            if (visibleCount > currentPartialCount) {
                                val updatedRunning = running.copy(partialWords = clipWords)
                                latestRunningStateByProject[job.id] = updatedRunning
                                _clipTranscriptionState.value = updatedRunning
                            }
                        }
                    }
                }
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
            resumePendingGeminiAnalysesWithWorkManager(job)
            syncOnDeviceTranscriptionWorkerState(jobId = job.id, clipId = activeClipIdOrNull(job))
        }

        // Auto-run Gemini analysis when internet connectivity returns after an offline error
        viewModelScope.launch {
            networkMonitor.status.collect { status ->
                if (status.isOnline) {
                    val job = currentJob.value ?: return@collect
                    job.clips.forEach { clip ->
                        val ga = clip.geminiAnalysis
                        val wasOfflineError = ga.status == GeminiAnalysisStatus.ERROR &&
                            ga.errorMessage?.equals("No internet", ignoreCase = true) == true
                        if (wasOfflineError &&
                            clip.words.count { !it.outsideClip } >= GeminiClipAnalyzer.MIN_WORDS_FOR_SUGGESTIONS &&
                            secureApiKeyStore.getGeminiApiKey().isNotBlank()
                        ) {
                            launchGeminiAnalysisForClip(
                                clipId = clip.id,
                                expectedTranscriptHash = clip.transcriptHash,
                                force = true
                            )
                        }
                    }
                }
            }
        }

        loadDeviceVideos()
        refreshMyExportsAndStorage()
        reconcileStaleFindClipsJob()

        viewModelScope.launch {
            var lastStatus = findClipsRepository.jobRecord.value.status
            findClipsRepository.jobRecord.collect { rec ->
                if (_isFindClipsWorkingOpen.value &&
                    lastStatus != FindClipsJobStatus.COMPLETED &&
                    rec.status == FindClipsJobStatus.COMPLETED &&
                    rec.candidates.isNotEmpty()
                ) {
                    _isFindClipsWorkingOpen.value = false
                    _isFindClipsMomentPreviewOpen.value = false
                    _isFindClipsResultsOpen.value = true
                }
                lastStatus = rec.status
            }
        }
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

    private fun detachForegroundTranscriptionForProjectSwitch() {
        userOverrodePlaybackDuringOnDeviceTranscription = false
        _isTranscribingClip.value = false
        _transcriptionProgress.value = 0f
        _transcriptionStatusMessage.value = null
        _clipTranscriptionState.value = ClipTranscriptionState.Idle
        _clipTranscriptionStatuses.value = emptyMap()
    }

    fun startNewVideoFromHome() {
        detachForegroundTranscriptionForProjectSwitch()
        clearAllTranscriptUndoRedo()
        clearAllPauseState()
        clipRangeDirtyInClipStep = false
        _isEditingBatchClip.value = false
        _isColorHoldToCompare.value = false
        colorPreviewThrottleJob?.cancel()
        _layoutGestureHudActive.value = false
        _homeConfirmationMessage.value = null
        _selectedImportVideo.value = null
        _selectedVideoTemplateId.value = null
        lastPauseSensitivity = PauseSensitivity.BALANCED
        releaseClipTimelineResources()
        clipPlayer.stopAndClear()
        jobRepository.clearJob()
        exportManager.resetExportState()
        _currentStep.value = WizardStep.IMPORT
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isSettingsOpen.value = false
        _isFindClipsStartOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        _isFontCheckOpen.value = false
        _isHomeOpen.value = false
    }

    fun continueUnfinishedJobFromHome() {
        val target = jobRepository.mostRecentUnfinishedJob() ?: return
        resumeProjectFromHome(target.id)
    }

    fun resumeProjectFromHome(projectId: String) {
        val resumed = jobRepository.resumeProject(projectId) ?: return
        detachForegroundTranscriptionForProjectSwitch()
        clearAllTranscriptUndoRedo()
        clearAllPauseState()
        clipRangeDirtyInClipStep = false
        _isEditingBatchClip.value = false
        _isColorHoldToCompare.value = false
        colorPreviewThrottleJob?.cancel()
        _layoutGestureHudActive.value = false
        _homeConfirmationMessage.value = null
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isSettingsOpen.value = false
        _isFindClipsStartOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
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
                val loopClip = step != WizardStep.CUT
                clipPlayer.setClipBounds(activeClip.startMs, activeClip.endMs, loop = loopClip)
                clipPlayer.seekTo(activeClip.startMs)
            }
            val effAudio = activeClip?.audioOverride ?: resumed.settings.audioSettings
            clipPlayer.setAudioPreview(effAudio.volumePct, effAudio.muted)
            if (step != WizardStep.IMPORT && step != WizardStep.CUT) {
                applyCurrentLayoutEffect()
            }
        } else {
            _selectedImportVideo.value = null
            releaseClipTimelineResources()
            clipPlayer.stopAndClear()
        }
        val isResumedRunning = transcriptionJobsByProject[resumed.id]?.isActive == true
        _isTranscribingClip.value = isResumedRunning
        if (isResumedRunning) {
            latestRunningStateByProject[resumed.id]?.let { running ->
                _clipTranscriptionState.value = running
                _transcriptionProgress.value = running.progress
                _transcriptionStatusMessage.value =
                    "${running.stageLabel} ${(running.progress * 100f).toInt()}% (clip ${running.clipIndex} of ${running.totalClips})"
            }
        }
        refreshClipTranscriptionStatuses(resumed)
        resumePendingGeminiAnalysesWithWorkManager(resumed)
        syncOnDeviceTranscriptionWorkerState(jobId = resumed.id, clipId = activeClipIdOrNull(resumed))
    }

    private fun activeClipIdOrNull(job: Job): String? =
        job.clips.find { it.id == job.activeClipId }?.id ?: job.clips.firstOrNull()?.id

    private fun resumePendingGeminiAnalysesWithWorkManager(job: Job) {
        val apiKey = secureApiKeyStore.getGeminiApiKey().trim()
        job.clips.forEach { clip ->
            if (clip.geminiAnalysis.status != GeminiAnalysisStatus.ANALYZING) return@forEach
            val visibleCount = clip.words.count { !it.outsideClip }
            if (visibleCount == 0) return@forEach
            if (apiKey.isEmpty()) {
                updateClipGeminiAnalysis(
                    jobId = job.id,
                    clipId = clip.id,
                    analysis = clip.geminiAnalysis.copy(
                        status = GeminiAnalysisStatus.MISSING_KEY,
                        errorMessage = "Add your Gemini API key in Settings",
                        analyzedTranscriptHash = clip.transcriptHash
                    )
                )
            } else if (visibleCount < GeminiClipAnalyzer.MIN_WORDS_FOR_SUGGESTIONS) {
                updateClipGeminiAnalysis(
                    jobId = job.id,
                    clipId = clip.id,
                    analysis = clip.geminiAnalysis.copy(
                        status = GeminiAnalysisStatus.ERROR,
                        errorMessage = "Clip too short for suggestions",
                        analyzedTranscriptHash = clip.transcriptHash
                    )
                )
            } else if (geminiAnalysisJobsByClip[clip.id]?.isActive != true) {
                GeminiAnalysisWorker.enqueueResumeWork(
                    context = getApplication(),
                    jobId = job.id,
                    clipId = clip.id,
                    expectedHash = clip.transcriptHash,
                    policy = ExistingWorkPolicy.KEEP
                )
            }
        }
    }

    fun renameProject(projectId: String, newName: String) {
        jobRepository.renameProject(projectId, newName)
    }

    fun duplicateProject(projectId: String) {
        jobRepository.duplicateProject(projectId)
    }

    fun deleteProject(projectId: String, alsoDeleteExports: Boolean) {
        transcriptionGenerationByProject[projectId] = (transcriptionGenerationByProject[projectId] ?: 0L) + 1L
        transcriptionJobsByProject.remove(projectId)?.cancel()
        transcriptionSignatureByProject.remove(projectId)
        activeTranscribingClipByProject.remove(projectId)
        waitingClipsByProject.remove(projectId)
        readyClipsByProject.remove(projectId)
        failedClipsByProject.remove(projectId)
        cancelledClipsByProject.remove(projectId)
        latestRunningStateByProject.remove(projectId)
        activeOnDeviceWorkByProject.remove(projectId)?.let { (clipId, _, _) ->
            OnDeviceTranscriptionWorker.cancelWork(getApplication(), projectId, clipId)
        }
        refreshTranscribingProjectIds()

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
        _isEditingBatchClip.value = false
        _isColorHoldToCompare.value = false
        colorPreviewThrottleJob?.cancel()
        _layoutGestureHudActive.value = false
        clipPlayer.pause()
        val job = currentJob.value
        if (job != null) {
            viewModelScope.launch { jobRepository.saveImmediately(job) }
        }
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isSettingsOpen.value = false
        _isFindClipsStartOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        _isFontCheckOpen.value = false
        _isHomeOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun doneToHome() {
        _isEditingBatchClip.value = false
        _isColorHoldToCompare.value = false
        colorPreviewThrottleJob?.cancel()
        _layoutGestureHudActive.value = false
        clipPlayer.pause()
        val job = currentJob.value
        if (job != null) {
            viewModelScope.launch { jobRepository.saveImmediately(job) }
        }
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isSettingsOpen.value = false
        _isFindClipsStartOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        _isFontCheckOpen.value = false
        _isHomeOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun openQueue() {
        _isHomeOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isSettingsOpen.value = false
        _isFindClipsStartOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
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
            _isSettingsOpen.value = false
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
        _isSettingsOpen.value = false
        _isTranscriptPdfOpen.value = false
        _isFindClipsStartOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        _isFontCheckOpen.value = false
        _isMyExportsOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun closeMyExports() {
        _isMyExportsOpen.value = false
        _isHomeOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun openTranscriptPdf() {
        _isHomeOpen.value = false
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isSettingsOpen.value = false
        _isFindClipsStartOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        _isFontCheckOpen.value = false
        _isTranscriptPdfOpen.value = true
        transcriptPdfController.onScreenOpened()
    }

    fun closeTranscriptPdf() {
        _isTranscriptPdfOpen.value = false
        _isHomeOpen.value = true
    }

    fun openSettingsDiagnostics() {
        _isHomeOpen.value = false
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsOpen.value = false
        _isTranscriptPdfOpen.value = false
        _isFindClipsStartOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        _isFontCheckOpen.value = false
        _isSettingsDiagnosticsOpen.value = true
    }

    fun closeSettingsDiagnostics() {
        _isFontCheckOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isHomeOpen.value = true
    }

    fun openSettings() {
        returnToHomeOnCloseSettings = _isHomeOpen.value
        returnToFindClipsStartOnCloseSettings = _isFindClipsStartOpen.value
        returnToFindClipsWorkingOnCloseSettings = _isFindClipsWorkingOpen.value
        returnToFindClipsResultsOnCloseSettings = _isFindClipsResultsOpen.value
        _isHomeOpen.value = false
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isTranscriptPdfOpen.value = false
        _isFindClipsStartOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        _isFontCheckOpen.value = false
        _isSettingsOpen.value = true
    }

    fun hasTranscriptionApiKey(): Boolean {
        val stored = secureApiKeyStore.getTranscriptionApiKey()
        if (stored.isNotBlank()) return true
        val builtIn = ApiKeyErrorFormatter.normalizePastedApiKey(BuildConfig.GEMINI_API_KEY)
        return builtIn.isNotBlank() && builtIn != "GEMINI_API_KEY_DEFAULT_VALUE"
    }

    fun switchToOnDeviceTranscription(clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetId = clipId ?: job.activeClipId.takeIf { it.isNotBlank() } ?: job.clips.firstOrNull()?.id
        setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        if (_pendingModeSwitchTarget.value != null) return
        val updated = currentJob.value ?: job
        if (!whisperModelManager.isModelDownloaded(updated.settings.captionSettings.quality)) {
            requestTranscriptionChooser(PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP, targetId)
        }
    }

    fun closeSettings() {
        _isSettingsOpen.value = false
        if (returnToFindClipsResultsOnCloseSettings) {
            returnToFindClipsResultsOnCloseSettings = false
            _isFindClipsResultsOpen.value = true
            _isHomeOpen.value = false
            return
        }
        if (returnToFindClipsWorkingOnCloseSettings) {
            returnToFindClipsWorkingOnCloseSettings = false
            _isFindClipsWorkingOpen.value = true
            _isHomeOpen.value = false
            return
        }
        if (returnToFindClipsStartOnCloseSettings) {
            returnToFindClipsStartOnCloseSettings = false
            _isFindClipsStartOpen.value = true
            _isHomeOpen.value = false
            return
        }
        _isHomeOpen.value = returnToHomeOnCloseSettings
        if (!returnToHomeOnCloseSettings) {
            val job = currentJob.value ?: return
            val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
            val curErr = _clipTranscriptionState.value as? ClipTranscriptionState.Error
            if (job.settings.captionSettings.enabled &&
                job.settings.captionSettings.mode == TranscriptionMode.ONLINE_CLOUD &&
                curErr != null &&
                (curErr.isMissingKey || curErr.message == "Key removed" || curErr.message.startsWith("Invalid key")) &&
                hasTranscriptionApiKey()
            ) {
                _clipTranscriptionState.value = ClipTranscriptionState.Idle
                autoGenerateCaptionsIfNeeded(forceRestart = true)
            }
            if (activeClip != null &&
                (activeClip.geminiAnalysis.status == GeminiAnalysisStatus.MISSING_KEY ||
                    activeClip.geminiAnalysis.status == GeminiAnalysisStatus.IDLE ||
                    (activeClip.geminiAnalysis.status == GeminiAnalysisStatus.ERROR &&
                        (activeClip.geminiAnalysis.errorMessage == "Key removed" ||
                            activeClip.geminiAnalysis.errorMessage?.startsWith("Invalid key") == true))) &&
                activeClip.words.any { !it.outsideClip } &&
                secureApiKeyStore.getGeminiApiKey().isNotBlank()
            ) {
                launchGeminiAnalysisForClip(
                    clipId = activeClip.id,
                    expectedTranscriptHash = activeClip.transcriptHash,
                    force = true
                )
            }
        }
    }

    fun saveGeminiApiKey(rawKey: String) {
        geminiTestGenerationId++
        geminiKeyTestJob?.cancel()
        geminiKeyTestJob = null
        val clean = ApiKeyErrorFormatter.normalizePastedApiKey(rawKey)
        if (clean.isEmpty()) {
            secureApiKeyStore.setGeminiTestResult(false, "Enter an API key before saving, or tap Clear.")
            return
        }
        secureApiKeyStore.saveGeminiApiKey(clean)
    }

    fun clearGeminiApiKey() {
        val wasTestRunning = geminiKeyTestJob?.isActive == true
        val runningClipIds = (geminiAnalysisJobsByClip.filterValues { it.isActive }.keys +
            geminiQuotaWaitJobsByClip.filterValues { it.isActive }.keys +
            postTextJobsByClip.filterValues { it.isActive }.keys +
            postTextQuotaWaitJobsByClip.filterValues { it.isActive }.keys).distinct()
        val anyRunning = wasTestRunning || runningClipIds.isNotEmpty()

        geminiTestGenerationId++
        geminiKeyTestJob?.cancel()
        geminiKeyTestJob = null

        val activeJobId = currentJob.value?.id
        runningClipIds.forEach { clipId ->
            geminiAnalysisGenerationByClip[clipId] = (geminiAnalysisGenerationByClip[clipId] ?: 0L) + 1L
            geminiAnalysisJobsByClip.remove(clipId)?.cancel()
            geminiQuotaWaitJobsByClip.remove(clipId)?.cancel()
            postTextGenerationByClip[clipId] = (postTextGenerationByClip[clipId] ?: 0L) + 1L
            postTextJobsByClip.remove(clipId)?.cancel()
            postTextQuotaWaitJobsByClip.remove(clipId)?.cancel()
            if (!activeJobId.isNullOrBlank()) {
                GeminiAnalysisWorker.cancelWork(getApplication(), activeJobId, clipId)
            }
        }

        secureApiKeyStore.clearGeminiApiKey()

        if (anyRunning) {
            secureApiKeyStore.setGeminiKeyRemovedNotice("Key removed")
            val job = currentJob.value
            if (job != null && runningClipIds.isNotEmpty()) {
                runningClipIds.forEach { clipId ->
                    val clip = job.clips.find { it.id == clipId }
                    if (clip != null) {
                        updateClipGeminiAnalysis(
                            jobId = job.id,
                            clipId = clipId,
                            analysis = clip.geminiAnalysis.copy(
                                status = GeminiAnalysisStatus.ERROR,
                                errorMessage = "Key removed",
                                analyzedTranscriptHash = clip.transcriptHash
                            )
                        )
                    }
                }
            }
            AppErrorReporter.reportNotice(SecureApiKeyStore.SOURCE_GEMINI_KEY, "Key removed", showBanner = true)
        }
    }

    fun testGeminiApiKey(candidateKey: String) {
        val genId = ++geminiTestGenerationId
        geminiKeyTestJob?.cancel()
        val clean = ApiKeyErrorFormatter.normalizePastedApiKey(candidateKey)
        if (clean.isEmpty()) {
            secureApiKeyStore.setGeminiTestResult(false, "API key is empty.")
            return
        }
        if (!networkMonitor.refresh().isOnline) {
            secureApiKeyStore.setGeminiTestResult(false, "No internet connection")
            return
        }
        val storedKey = secureApiKeyStore.getGeminiApiKey()
        val isSavedKey = clean == storedKey
        secureApiKeyStore.setGeminiTestRunning()
        geminiKeyTestJob = viewModelScope.launch {
            try {
                when (val res = geminiClipAnalyzer.testApiKey(clean)) {
                    ApiKeyTestResult.Success -> {
                        if (genId == geminiTestGenerationId) {
                            val label = if (isSavedKey) "Saved · Key verified" else "Key verified (tap Save to store)"
                            secureApiKeyStore.setGeminiTestResult(true, verifiedMessage = label)
                        }
                    }
                    is ApiKeyTestResult.Failure -> {
                        if (genId == geminiTestGenerationId) {
                            val msg = if (!networkMonitor.isOnline()) {
                                "No internet connection"
                            } else {
                                ApiKeyErrorFormatter.redactApiKeys(res.errorMessage, clean)
                            }
                            secureApiKeyStore.setGeminiTestResult(false, msg)
                        }
                    }
                }
            } finally {
                if (genId == geminiTestGenerationId) {
                    geminiKeyTestJob = null
                }
            }
        }
    }

    fun testGeminiQuickConnection(candidateKey: String) {
        val genId = ++geminiQuickTestGenerationId
        geminiQuickTestJob?.cancel()
        val clean = ApiKeyErrorFormatter.normalizePastedApiKey(candidateKey)
        if (clean.isEmpty()) {
            _geminiQuickTestState.value = GeminiQuickTestState.Result("Invalid key", isSuccess = false)
            return
        }
        if (!networkMonitor.refresh().isOnline) {
            _geminiQuickTestState.value = GeminiQuickTestState.Result("No internet", isSuccess = false)
            return
        }
        val firstModel = GeminiModels.orderedModels().firstOrNull() ?: GeminiModels.defaultModelId
        _geminiQuickTestState.value = GeminiQuickTestState.Testing(firstModel)
        geminiQuickTestJob = viewModelScope.launch {
            try {
                when (val res = geminiClipAnalyzer.testFirstOrderedModel(clean)) {
                    is GeminiModelTestResult.Working -> {
                        if (genId == geminiQuickTestGenerationId) {
                            _geminiQuickTestState.value = GeminiQuickTestState.Result(
                                message = "Working (${res.modelId})",
                                isSuccess = true
                            )
                        }
                    }
                    is GeminiModelTestResult.Failure -> {
                        if (genId == geminiQuickTestGenerationId) {
                            val msg = if (!networkMonitor.isOnline()) "No internet" else res.message
                            _geminiQuickTestState.value = GeminiQuickTestState.Result(
                                message = msg,
                                isSuccess = false
                            )
                        }
                    }
                }
            } finally {
                if (genId == geminiQuickTestGenerationId) {
                    geminiQuickTestJob = null
                }
            }
        }
    }

    fun saveTranscriptionApiKey(rawKey: String) {
        transcriptionTestGenerationId++
        transcriptionKeyTestJob?.cancel()
        transcriptionKeyTestJob = null
        val clean = ApiKeyErrorFormatter.normalizePastedApiKey(rawKey)
        if (clean.isEmpty()) {
            secureApiKeyStore.setTranscriptionTestResult(false, "Enter an API key before saving, or tap Clear.")
            return
        }
        secureApiKeyStore.saveTranscriptionApiKey(clean)
    }

    fun clearTranscriptionApiKey() {
        val wasTestRunning = transcriptionKeyTestJob?.isActive == true
        val runningState = _clipTranscriptionState.value as? ClipTranscriptionState.Running
        val runningClipId = runningState?.clipId
        val wasOnlineTranscriptionRunning = (autoTranscriptionJob?.isActive == true) &&
            (currentJob.value?.settings?.captionSettings?.mode == TranscriptionMode.ONLINE_CLOUD ||
                runningState?.modeLabel?.contains("Online", ignoreCase = true) == true)
        val wasMicRunning = micDictationJob?.isActive == true
        val anyRunning = wasTestRunning || wasOnlineTranscriptionRunning || wasMicRunning

        transcriptionTestGenerationId++
        transcriptionKeyTestJob?.cancel()
        transcriptionKeyTestJob = null

        if (wasOnlineTranscriptionRunning) {
            val targetId = currentJob.value?.id
            if (targetId != null) {
                transcriptionGenerationByProject[targetId] = (transcriptionGenerationByProject[targetId] ?: 0L) + 1L
                transcriptionJobsByProject.remove(targetId)?.cancel()
                transcriptionSignatureByProject.remove(targetId)
                activeTranscribingClipByProject.remove(targetId)
                waitingClipsByProject.remove(targetId)
                latestRunningStateByProject.remove(targetId)
                refreshTranscribingProjectIds()
                refreshClipTranscriptionStatuses()
            }
            _isTranscribingClip.value = false
            _transcriptionStatusMessage.value = "Key removed"
            _clipTranscriptionState.value = ClipTranscriptionState.Error(
                message = "Key removed",
                attemptedMode = TranscriptionMode.ONLINE_CLOUD,
                clipId = runningClipId,
                isMissingKey = false
            )
        }

        if (wasMicRunning) {
            micDictationGenerationId++
            micDictationJob?.cancel()
            micDictationJob = null
            micAudioRecorder.stopRecording()
            _micDictationState.value = MicDictationState.Error(
                message = "Key removed",
                isOfflineError = false
            )
        }

        secureApiKeyStore.clearTranscriptionApiKey()

        if (anyRunning) {
            secureApiKeyStore.setTranscriptionKeyRemovedNotice("Key removed")
            AppErrorReporter.reportNotice(SecureApiKeyStore.SOURCE_TRANSCRIPTION_KEY, "Key removed", showBanner = true)
        }
    }

    fun testTranscriptionApiKey(candidateKey: String) {
        val genId = ++transcriptionTestGenerationId
        transcriptionKeyTestJob?.cancel()
        val clean = ApiKeyErrorFormatter.normalizePastedApiKey(candidateKey)
        if (clean.isEmpty()) {
            secureApiKeyStore.setTranscriptionTestResult(false, "API key is empty.")
            return
        }
        if (!networkMonitor.refresh().isOnline) {
            secureApiKeyStore.setTranscriptionTestResult(false, "No internet connection")
            return
        }
        val storedKey = secureApiKeyStore.getTranscriptionApiKey()
        val isSavedKey = clean == storedKey
        secureApiKeyStore.setTranscriptionTestRunning()
        transcriptionKeyTestJob = viewModelScope.launch {
            try {
                when (val res = cloudTranscriptionProvider.testApiKey(clean)) {
                    ApiKeyTestResult.Success -> {
                        if (genId == transcriptionTestGenerationId) {
                            val label = if (isSavedKey) "Saved · Key verified" else "Key verified (tap Save to store)"
                            secureApiKeyStore.setTranscriptionTestResult(true, verifiedMessage = label)
                        }
                    }
                    is ApiKeyTestResult.Failure -> {
                        if (genId == transcriptionTestGenerationId) {
                            val msg = if (!networkMonitor.isOnline()) {
                                "No internet connection"
                            } else {
                                ApiKeyErrorFormatter.redactApiKeys(res.errorMessage, clean)
                            }
                            secureApiKeyStore.setTranscriptionTestResult(false, msg)
                        }
                    }
                }
            } finally {
                if (genId == transcriptionTestGenerationId) {
                    transcriptionKeyTestJob = null
                }
            }
        }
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
        val template = resolvedTemplate(job, activeClip)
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
                    showBanner = true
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
                    showBanner = true
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppErrorReporter.report(
                    source = "MainViewModel",
                    throwable = t,
                    userMessage = "Could not persist permission for video: ${t.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = true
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
        try {
            val existingJob = currentJob.value
            if (existingJob != null && existingJob.sourceUri == video.uri) {
                _isHomeOpen.value = false
                goToStep(WizardStep.CUT)
                return
            }
            if (existingJob != null) {
                cancelActiveTranscription(clearError = true)
            } else {
                detachForegroundTranscriptionForProjectSwitch()
            }
            clearAllTranscriptUndoRedo()
            clipRangeDirtyInClipStep = false
            _isEditingBatchClip.value = false
            _isColorHoldToCompare.value = false
            colorPreviewThrottleJob?.cancel()
            _isHomeOpen.value = false
            exportManager.resetExportState()
            val createdJob = jobRepository.createNewJob(
                sourceUri = video.uri,
                sourceName = video.title,
                durationMs = video.durationMs,
                sourceWidth = video.width,
                sourceHeight = video.height,
                sourceFrameRate = video.frameRate,
                sourceBitrateBps = video.bitrateBps,
                sourceRotationDeg = video.rotationDeg,
                defaultTranscriptionMode = _defaultTranscriptionMode.value,
                defaultWhisperModelId = _defaultOfflineModelId.value
            )
            val chosenTemplate = videoTemplateRepository.getById(_selectedVideoTemplateId.value)
            val job = if (chosenTemplate != null) {
                applyVideoTemplateToJob(
                    job = createdJob,
                    template = chosenTemplate,
                    targetClipId = createdJob.activeClipId.ifBlank { createdJob.clips.firstOrNull()?.id },
                    applyToAllClips = true,
                    persistImmediately = true
                )
            } else {
                createdJob
            }
            clipPlayer.setSource(video.uri)
            initClipTimelineFromJob(job, resetHistory = true)
            job.clips.firstOrNull()?.let {
                clipPlayer.setClipBounds(it.startMs, it.endMs)
            }
            applyCurrentLayoutEffect()
            _currentStep.value = WizardStep.CUT
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "MainViewModel.openSelectedVideoInEditor",
                throwable = t,
                userMessage = "Could not open video in Cut.",
                severity = AppErrorSeverity.ERROR,
                showBanner = false
            )
            _paritySavedMessage.value = "Could not open video. Please try again."
        }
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
        try {
            val prevStep = _currentStep.value
            val resolvedStep = if (step in wizardSteps) step else WizardStep.IMPORT
            _currentStep.value = resolvedStep
            currentJob.value?.let { job ->
                jobRepository.updateJob(job.copy(currentStepId = resolvedStep.id))
            }

            if (prevStep == WizardStep.LAYOUT && resolvedStep != WizardStep.LAYOUT) {
                _layoutGestureHudActive.value = false
            }

            // Resolve multi-segment split boundaries cleanly and release Cut resources when leaving Cut step
            if (prevStep == WizardStep.CUT && resolvedStep != WizardStep.CUT) {
                val segs = _clipSegments.value
                if (segs.size > 1) {
                    val resolvedStart = segs.first().startMs
                    val resolvedEnd = segs.last().endMs
                    val kept = listOf(segs.first().copy(startMs = resolvedStart, endMs = resolvedEnd))
                    _clipSegments.value = kept
                    _selectedClipSegmentId.value = kept.first().id
                    updateClipContinueState(kept)
                    updateActiveClipBounds(resolvedStart, resolvedEnd)
                }
                releaseClipTimelineResources()
            }

            if (prevStep == WizardStep.CAPTIONS && resolvedStep != WizardStep.CAPTIONS && _tightenPausesState.value !is TightenPausesUiState.Hidden) {
                skipTightenPauses()
            }

            // Configure playback bounds based on step — all steps after Cut work strictly on the selected clip range
            when (resolvedStep) {
                WizardStep.IMPORT -> {
                    clipPlayer.setPauseCutSkips(emptyList())
                    clipPlayer.pause()
                }
                WizardStep.CUT -> {
                    clipPlayer.setPauseCutSkips(emptyList())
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
                WizardStep.HOOK,
                WizardStep.EXPORT -> {
                    val job = currentJob.value
                    val activeClip = job?.clips?.find { it.id == job.activeClipId } ?: job?.clips?.firstOrNull()
                    if (activeClip != null) {
                        clipPlayer.setClipBounds(activeClip.startMs, activeClip.endMs, loop = true)
                        clipPlayer.setPauseCutSkips(
                            activeClip.pauseCuts.map { cut -> (activeClip.startMs + cut.startMs)..(activeClip.startMs + cut.endMs) }
                        )
                        clipPlayer.seekTo(activeClip.startMs)
                        if (resolvedStep == WizardStep.HOOK &&
                            activeClip.words.any { !it.outsideClip } &&
                            (activeClip.geminiAnalysis.status == GeminiAnalysisStatus.IDLE ||
                                activeClip.geminiAnalysis.analyzedTranscriptHash != activeClip.transcriptHash)
                        ) {
                            launchGeminiAnalysisForClip(
                                clipId = activeClip.id,
                                expectedTranscriptHash = activeClip.transcriptHash,
                                force = false
                            )
                        }
                    } else {
                        clipPlayer.clearClipBounds()
                    }
                    applyCurrentLayoutEffect()
                }
            }

            val leftClipAfterBoundsChange = prevStep == WizardStep.CUT && resolvedStep != WizardStep.CUT && clipRangeDirtyInClipStep
            if (leftClipAfterBoundsChange) {
                clipRangeDirtyInClipStep = false
            }
            if (resolvedStep == WizardStep.CAPTIONS || leftClipAfterBoundsChange) {
                autoGenerateCaptionsIfNeeded(forceRestart = leftClipAfterBoundsChange)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "MainViewModel.goToStep",
                throwable = t,
                userMessage = "Could not switch steps.",
                severity = AppErrorSeverity.ERROR,
                showBanner = false
            )
            _paritySavedMessage.value = "Could not switch steps. Please try again."
        }
    }

    fun nextStep() {
        val currentIndex = wizardSteps.indexOf(_currentStep.value)
        if (currentIndex in 0 until wizardSteps.lastIndex) {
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
        if (_tightenPausesState.value !is TightenPausesUiState.Hidden) {
            skipTightenPauses()
        }
        jobRepository.updateJob(job.copy(activeClipId = clipId))
        refreshTranscriptUndoRedoFlags(clipId)
        refreshPauseUndoFlags(clip)
        val loopClip = _currentStep.value != WizardStep.IMPORT && _currentStep.value != WizardStep.CUT
        clipPlayer.setClipBounds(
            clip.startMs,
            clip.endMs,
            loop = loopClip
        )
        if (loopClip) {
            clipPlayer.setPauseCutSkips(
                clip.pauseCuts.map { cut -> (clip.startMs + cut.startMs)..(clip.startMs + cut.endMs) }
            )
        } else {
            clipPlayer.setPauseCutSkips(emptyList())
        }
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
        _clipTimelineDomain.value = null
        clipTimelineNextSegSeq = 1
        val initial = ClipTimelineMath.initialSegments(activeClip.startMs, activeClip.endMs, totalDur)
        _clipSegments.value = initial
        _selectedClipSegmentId.value = initial.firstOrNull()?.id
        _canUndoClipTimeline.value = false
        updateClipContinueState(initial)
    }

    private fun updateClipContinueState(segments: List<TimelineSegment>) {
        val canContinue = segments.isNotEmpty()
        _canContinueFromClip.value = canContinue
        _clipContinueLengthMs.value = when {
            segments.isEmpty() -> 0L
            segments.size == 1 -> segments.first().durationMs
            else -> (segments.last().endMs - segments.first().startMs).coerceAtLeast(0L)
        }
        val selected = segments.find { it.id == _selectedClipSegmentId.value } ?: segments.firstOrNull()
        if (selected != null) {
            clipPlayer.setClipBounds(selected.startMs, selected.endMs, loop = false)
        }
    }

    fun toggleCleanAudio() {
        val current = currentJob.value?.settings?.audioSettings?.cleanAudio == true
        setCleanAudioMode(if (current) "Off" else "Light")
    }

    fun setCleanAudioMode(mode: String) {
        updateJobAudioSettings {
            it.copy(
                cleanAudioMode = mode,
                cleanAudio = mode != "Off"
            )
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
                playheadMs = clipPlayer.currentPositionMs.value,
                timelineDomain = _clipTimelineDomain.value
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
            _clipTimelineDomain.value = only.startMs to only.endMs
        }
        val nextSeg = updated.find { it.id == nextSelectedId } ?: updated.firstOrNull()
        if (nextSeg != null) {
            val curPos = clipPlayer.currentPositionMs.value
            if (curPos !in nextSeg.startMs..nextSeg.endMs) {
                clipPlayer.seekTo(nextSeg.startMs)
            }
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
        _clipTimelineDomain.value = prev.timelineDomain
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

    fun flushPersistenceSync() {
        jobRepository.flushPendingSaveSync()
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

    private fun resolvedTemplateId(job: Job, clip: Clip? = null): String {
        val targetClip = clip ?: (job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull())
        return targetClip?.captionStyleOverrides?.templateId ?: job.settings.captionSettings.templateId
    }

    private fun resolvedTemplate(job: Job, clip: Clip? = null): CaptionTemplate {
        return BuiltInTemplates.getById(resolvedTemplateId(job, clip))
    }

    fun setCaptionTemplate(templateId: String) {
        try {
            val job = currentJob.value ?: return
            val newTemplate = BuiltInTemplates.getById(templateId)
            val canonicalId = newTemplate.id
            val variantPair = job.settings.captionSettings.templateVariants[canonicalId]
            val activeVariant = variantPair?.activeVariant ?: "A"
            val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
            val applyAll = job.studioApplyToAllClips || activeClip == null

            fun preserveOverridesForNewTemplate(
                o: CaptionStyleOverrides,
                clipTemplateId: String?
            ): CaptionStyleOverrides {
                // Rule 20: If a Style (Aa tile) was active, tapping a Template resets the 5 Style-owned look props.
                val afterStyleReset = if (!o.stylePresetId.isNullOrBlank()) {
                    o.copy(
                        stylePresetId = null,
                        textColor = null,
                        textGradientTop = null,
                        textGradientBottom = null,
                        outlineColor = null,
                        outlineWidth = null,
                        outlineOpacity = null,
                        outlineOnly = null,
                        shadow = null,
                        glowEnabled = null,
                        glowColor = null,
                        glowStrength = null,
                        glowLinkedToText = null,
                        box = null,
                        bubbleId = null
                    )
                } else o

                // Preserve all behavior fields (grouping, timing, position, line breaks, motion & animations) across template switches.
                return afterStyleReset.copy(
                    templateId = clipTemplateId,
                    curveAmount = if (CaptionCustomizationPresets.isCurveAllowed(newTemplate)) afterStyleReset.curveAmount else null
                )
            }

            val updatedJob = if (applyAll) {
                val updatedSettingsOverrides = preserveOverridesForNewTemplate(job.settings.captionStyleOverrides, null)
                val updatedJobOverrides = job.captionStyleOverrides?.let { preserveOverridesForNewTemplate(it, null) }
                val updatedSettings = job.settings.copy(
                    captionSettings = job.settings.captionSettings.copy(
                        templateId = canonicalId,
                        activeVariantId = activeVariant
                    ),
                    captionStyleOverrides = updatedSettingsOverrides
                )
                val updatedClips = job.clips.map { clip ->
                    clip.copy(
                        captionStyleOverrides = clip.captionStyleOverrides?.let { preserveOverridesForNewTemplate(it, null) },
                        renderedSettingsHash = null
                    )
                }
                job.copy(
                    settings = updatedSettings,
                    captionStyleOverrides = updatedJobOverrides,
                    clips = updatedClips
                )
            } else {
                val targetClip = activeClip!!
                val updatedClips = job.clips.map { clip ->
                    if (clip.id == targetClip.id) {
                        val base = clip.captionStyleOverrides ?: job.captionStyleOverrides ?: job.settings.captionStyleOverrides
                        clip.copy(
                            captionStyleOverrides = preserveOverridesForNewTemplate(base, canonicalId),
                            renderedSettingsHash = null
                        )
                    } else {
                        clip
                    }
                }
                job.copy(clips = updatedClips)
            }

            jobRepository.updateJob(updatedJob)

            val resolvedActiveClip = updatedJob.clips.find { it.id == updatedJob.activeClipId } ?: updatedJob.clips.firstOrNull()
            val effectiveAfter = resolvedActiveClip?.captionStyleOverrides ?: updatedJob.captionStyleOverrides ?: updatedJob.settings.captionStyleOverrides
            val hasCustom = effectiveAfter.copy(templateId = null) != CaptionStyleOverrides() ||
                (applyAll && (
                    updatedJob.settings.captionSettings.fontIdOverride != null ||
                        kotlin.math.abs(updatedJob.settings.captionSettings.sizeScale - 1.0f) > 0.01f
                    ))
            _captionCustomNotice.value = if (hasCustom) "Customisations kept · Reset" else null
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "MainViewModel.setCaptionTemplate",
                throwable = t,
                userMessage = "Couldn't switch caption template.",
                severity = AppErrorSeverity.ERROR,
                showBanner = false
            )
            _captionCustomNotice.value = "Couldn't switch template. Please try again."
        }
    }

    fun setBuildUpFadeEmphasisColor(isGreen: Boolean) {
        val color = if (isGreen) BuiltInTemplates.BUILD_UP_FADE_GREEN_COLOR else BuiltInTemplates.BUILD_UP_FADE_RED_COLOR
        try {
            updateStudioOverrides { o ->
                o.copy(
                    highlightColor = color,
                    emphasisColor = color
                )
            }
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "MainViewModel.setBuildUpFadeEmphasisColor",
                throwable = t,
                userMessage = "Couldn't update emphasis color.",
                severity = AppErrorSeverity.ERROR,
                showBanner = false
            )
            _captionCustomNotice.value = "Couldn't update emphasis color. Please try again."
        }
    }

    fun setTightWordReadabilityShadow(enabled: Boolean) {
        try {
            updateStudioOverrides { o ->
                o.copy(
                    shadow = if (enabled) BuiltInTemplates.TIGHT_WORD_READABILITY_SHADOW else null,
                    lookEffectEdited = if (o.lookEffectId != null) true else o.lookEffectEdited
                )
            }
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "MainViewModel.setTightWordReadabilityShadow",
                throwable = t,
                userMessage = "Couldn't update readability shadow.",
                severity = AppErrorSeverity.ERROR,
                showBanner = false
            )
            _captionCustomNotice.value = "Couldn't update readability shadow. Please try again."
        }
    }

    fun setTemplateVariant(templateId: String, variantId: String) {
        val job = currentJob.value ?: return
        val template = BuiltInTemplates.getById(templateId)
        val canonicalId = template.id
        val targetVariant = if (variantId.equals("B", ignoreCase = true)) "B" else "A"
        val existingVariants = job.settings.captionSettings.templateVariants
        val currentCanonicalId = resolvedTemplate(job).id
        val existingPair = existingVariants[canonicalId] ?: TemplateVariantPair(
            activeVariant = "A",
            variantA = template.variantA,
            variantB = template.variantB
        )

        val updatedPair = if (canonicalId == currentCanonicalId) {
            val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
            val currentOverrides = activeClip?.captionStyleOverrides
                ?: job.captionStyleOverrides
                ?: job.settings.captionStyleOverrides
            val outgoingVariant = existingPair.activeVariant
            val snapshotted = extractTemplateStylingOverrides(currentOverrides)
            if (outgoingVariant == targetVariant) {
                existingPair.copy(activeVariant = targetVariant)
            } else if (outgoingVariant.equals("B", ignoreCase = true)) {
                existingPair.copy(activeVariant = targetVariant, variantB = snapshotted)
            } else {
                existingPair.copy(activeVariant = targetVariant, variantA = snapshotted)
            }
        } else {
            existingPair.copy(activeVariant = targetVariant)
        }

        val targetDefaults = if (targetVariant == "B") updatedPair.variantB else updatedPair.variantA
        val newVariantsMap = existingVariants + (canonicalId to updatedPair)

        val updatedSettings = job.settings.copy(
            captionSettings = job.settings.captionSettings.copy(
                templateId = canonicalId,
                activeVariantId = targetVariant,
                fontIdOverride = null,
                templateVariants = newVariantsMap
            ),
            captionStyleOverrides = applyVariantOverrides(
                clearTemplateStylingOverrides(job.settings.captionStyleOverrides),
                targetDefaults
            )
        )
        val updatedClips = job.clips.map { clip ->
            clip.copy(
                captionStyleOverrides = clip.captionStyleOverrides?.let {
                    applyVariantOverrides(clearTemplateStylingOverrides(it), targetDefaults)
                },
                renderedSettingsHash = null
            )
        }
        jobRepository.updateJobAndPersistImmediately(
            job.copy(
                settings = updatedSettings,
                captionStyleOverrides = job.captionStyleOverrides?.let {
                    applyVariantOverrides(clearTemplateStylingOverrides(it), targetDefaults)
                },
                clips = updatedClips
            )
        )
    }

    private fun clearTemplateStylingOverrides(o: CaptionStyleOverrides): CaptionStyleOverrides {
        return o.copy(
            fontId = null,
            fontWeight = null,
            textCase = null,
            letterSpacing = null,
            wordSpacing = null,
            textColor = null,
            textOpacity = null,
            highlightColor = null,
            activeWordStyle = null,
            emphasisColor = null,
            outlineColor = null,
            outlineWidth = null,
            outlineOpacity = null,
            shadow = null,
            box = null,
            edgeSoftness = null,
            glowEnabled = null,
            glowColor = null,
            glowStrength = null
        )
    }

    private fun extractTemplateStylingOverrides(o: CaptionStyleOverrides): CaptionStyleOverrides {
        return CaptionStyleOverrides(
            fontId = o.fontId,
            fontWeight = o.fontWeight,
            textCase = o.textCase,
            letterSpacing = o.letterSpacing,
            wordSpacing = o.wordSpacing,
            textColor = o.textColor,
            textOpacity = o.textOpacity,
            highlightColor = o.highlightColor,
            activeWordStyle = o.activeWordStyle,
            emphasisColor = o.emphasisColor,
            outlineColor = o.outlineColor,
            outlineWidth = o.outlineWidth,
            outlineOpacity = o.outlineOpacity,
            shadow = o.shadow,
            box = o.box,
            edgeSoftness = o.edgeSoftness,
            glowEnabled = o.glowEnabled,
            glowColor = o.glowColor,
            glowStrength = o.glowStrength
        )
    }

    private fun applyVariantOverrides(
        base: CaptionStyleOverrides,
        variant: CaptionStyleOverrides
    ): CaptionStyleOverrides {
        return base.copy(
            fontId = variant.fontId ?: base.fontId,
            fontWeight = variant.fontWeight ?: base.fontWeight,
            textCase = variant.textCase ?: base.textCase,
            letterSpacing = variant.letterSpacing ?: base.letterSpacing,
            wordSpacing = variant.wordSpacing ?: base.wordSpacing,
            textColor = variant.textColor ?: base.textColor,
            textOpacity = variant.textOpacity ?: base.textOpacity,
            highlightColor = variant.highlightColor ?: base.highlightColor,
            activeWordStyle = variant.activeWordStyle ?: base.activeWordStyle,
            emphasisColor = variant.emphasisColor ?: base.emphasisColor,
            outlineColor = variant.outlineColor ?: base.outlineColor,
            outlineWidth = variant.outlineWidth ?: base.outlineWidth,
            outlineOpacity = variant.outlineOpacity ?: base.outlineOpacity,
            shadow = variant.shadow ?: base.shadow,
            box = variant.box ?: base.box,
            edgeSoftness = variant.edgeSoftness ?: base.edgeSoftness,
            glowEnabled = variant.glowEnabled ?: base.glowEnabled,
            glowColor = variant.glowColor ?: base.glowColor,
            glowStrength = variant.glowStrength ?: base.glowStrength
        )
    }

    fun setDisplayModeOverride(override: DisplayMode?) {
        updateCaptionSettings {
            val nextGroupMode = when (override) {
                DisplayMode.ONE_WORD -> CaptionGroupMode.SINGLE_WORD
                null -> it.behavior.groupMode
                else -> CaptionGroupMode.FEW_WORDS
            }
            it.copy(
                displayModeOverride = override,
                behavior = it.behavior.copy(groupMode = nextGroupMode)
            )
        }
    }

    fun setCaptionSizeScale(scale: Float) {
        val clamped = scale.coerceIn(0.5f, 2.0f)
        if (currentJob.value?.studioApplyToAllClips == true) {
            updateCaptionSettings { it.copy(sizeScale = clamped) }
        }
        updateStudioOverrides { it.copy(sizeScale = clamped) }
    }

    fun setCaptionFont(fontId: String?) {
        if (currentJob.value?.studioApplyToAllClips == true) {
            updateCaptionSettings { it.copy(fontIdOverride = fontId) }
        }
        updateStudioOverrides { it.copy(fontId = fontId) }
    }

    fun setCaptionTextColor(colorArgb: Long?) {
        if (colorArgb == null) {
            updateStudioOverrides { it.copy(textColor = null, textGradientTop = null, textGradientBottom = null) }
        } else {
            updatePrimaryColor(colorArgb)
        }
    }

    fun setCaptionTextOpacity(opacity: Float) {
        updateStudioOverrides { it.copy(textOpacity = opacity.coerceIn(0.2f, 1.0f)) }
    }

    fun setCaptionWordSpacing(spacing: Float) {
        updateStudioOverrides { it.copy(wordSpacing = spacing.coerceIn(-0.10f, 0.60f)) }
    }

    fun setCaptionLetterSpacing(spacingEm: Float) {
        updateStudioOverrides { it.copy(letterSpacing = spacingEm.coerceIn(-0.05f, 0.30f)) }
    }

    private fun updateStudioBehaviorAndOverrides(
        behaviorTransform: (CaptionBehaviorSettings) -> CaptionBehaviorSettings,
        overridesTransform: ((CaptionStyleOverrides) -> CaptionStyleOverrides)? = null
    ) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val applyAll = job.studioApplyToAllClips || activeClip == null
        val currentOverrides = activeClip?.captionStyleOverrides
            ?: job.captionStyleOverrides
            ?: job.settings.captionStyleOverrides
        val newOverrides = overridesTransform?.invoke(currentOverrides)
        val updatedJob = if (applyAll) {
            val newBehavior = behaviorTransform(job.settings.captionSettings.behavior)
            val updatedTop = if (newOverrides != null) {
                applyOverrideDelta(
                    job.captionStyleOverrides ?: job.settings.captionStyleOverrides,
                    currentOverrides,
                    newOverrides
                )
            } else {
                job.captionStyleOverrides
            }
            val updatedSettingsOv = if (newOverrides != null) {
                applyOverrideDelta(
                    job.settings.captionStyleOverrides,
                    currentOverrides,
                    newOverrides
                )
            } else {
                job.settings.captionStyleOverrides
            }
            val updatedClips = job.clips.map { clip ->
                val patchedOv = if (newOverrides != null) {
                    clip.captionStyleOverrides?.let { applyOverrideDelta(it, currentOverrides, newOverrides) }
                } else {
                    clip.captionStyleOverrides
                }
                val patchedBehavior = clip.captionBehavior?.let(behaviorTransform)
                clip.copy(captionStyleOverrides = patchedOv, captionBehavior = patchedBehavior)
            }
            job.copy(
                captionStyleOverrides = updatedTop,
                settings = job.settings.copy(
                    captionSettings = job.settings.captionSettings.copy(behavior = newBehavior),
                    captionStyleOverrides = updatedSettingsOv
                ),
                clips = updatedClips
            )
        } else {
            val targetClip = activeClip!!
            val updatedClips = job.clips.map { clip ->
                if (clip.id == targetClip.id) {
                    val nextBehavior = behaviorTransform(clip.captionBehavior ?: job.settings.captionSettings.behavior)
                    clip.copy(
                        captionBehavior = nextBehavior,
                        captionStyleOverrides = newOverrides ?: clip.captionStyleOverrides
                    )
                } else {
                    clip
                }
            }
            job.copy(clips = updatedClips)
        }
        jobRepository.updateJob(updatedJob)
    }

    fun setCaptionLineSpacing(spacing: Float) {
        val clamped = spacing.coerceIn(1.0f, 2.0f)
        updateStudioBehaviorAndOverrides(
            behaviorTransform = { it.copy(lineSpacing = clamped) },
            overridesTransform = { it.copy(lineSpacing = clamped) }
        )
    }

    fun setCaptionTextCase(textCase: String) {
        updateStudioOverrides { it.copy(textCase = if (textCase == "TEMPLATE") null else textCase) }
    }

    fun setCaptionBold(bold: Boolean) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val template = resolvedTemplate(job, activeClip)
        val effective = activeClip?.captionStyleOverrides ?: job.captionStyleOverrides ?: job.settings.captionStyleOverrides
        val currentFontId = effective.fontId ?: job.settings.captionSettings.fontIdOverride ?: template.fontRef
        val baseWeight = FontRepository.getDefaultWeight(currentFontId)
        if (bold) {
            val heavier = FontRepository.nextHeavierWeight(getApplication(), currentFontId, baseWeight) ?: return
            updateStudioOverrides { it.copy(fontWeight = heavier.coerceAtMost(900)) }
        } else {
            updateStudioOverrides { it.copy(fontWeight = null) }
        }
    }

    fun setCaptionItalic(italic: Boolean?) {
        updateStudioOverrides { it.copy(italic = italic) }
    }

    fun setCaptionCurveAmount(curve: Float) {
        val job = currentJob.value ?: return
        val template = resolvedTemplate(job)
        val clamped = if (CaptionCustomizationPresets.isCurveAllowed(template)) curve.coerceIn(-100f, 100f) else 0f
        updateStudioOverrides { it.copy(curveAmount = clamped) }
    }

    fun setCaptionShadowEnabled(enabled: Boolean) {
        updateStudioOverrides {
            val nextShadow = if (enabled) {
                (it.shadow ?: ShadowOverride()).copy(
                    opacity = 0.8f,
                    blur = 0.005f,
                    dx = 0f,
                    dy = 0.003f
                )
            } else {
                ShadowOverride(
                    opacity = 0f,
                    blur = 0f,
                    dx = 0f,
                    dy = 0f
                )
            }
            it.copy(
                shadow = nextShadow,
                lookEffectEdited = if (it.lookEffectId != null) true else it.lookEffectEdited
            )
        }
    }

    fun setCaptionShadowOverride(
        color: Long? = null,
        opacity: Float? = null,
        blurWidthFraction: Float? = null,
        dxWidthFraction: Float? = null,
        dyWidthFraction: Float? = null
    ) {
        updateStudioOverrides {
            val prev = it.shadow ?: ShadowOverride()
            it.copy(
                shadow = prev.copy(
                    color = color ?: prev.color,
                    opacity = opacity?.coerceIn(0f, 1f) ?: prev.opacity,
                    blur = blurWidthFraction?.coerceIn(0f, 0.03f) ?: prev.blur,
                    dx = dxWidthFraction?.coerceIn(-0.03f, 0.03f) ?: prev.dx,
                    dy = dyWidthFraction?.coerceIn(-0.03f, 0.03f) ?: prev.dy
                ),
                lookEffectEdited = if (it.lookEffectId != null) true else it.lookEffectEdited
            )
        }
    }

    fun setCaptionStrokeOverride(color: Long? = null, widthFraction: Float? = null) {
        updateStudioOverrides {
            it.copy(
                outlineColor = color ?: it.outlineColor,
                outlineWidth = widthFraction?.coerceIn(0f, 0.03f) ?: it.outlineWidth,
                lookEffectEdited = if (it.lookEffectId != null) true else it.lookEffectEdited
            )
        }
    }

    fun setCaptionHighlightColor(colorArgb: Long) {
        updateSecondaryColor(colorArgb)
    }

    fun setHighlightTransition(mode: HighlightTransitionMode) {
        updateStudioBehaviorAndOverrides(
            behaviorTransform = { it.copy(highlightTransition = mode) },
            overridesTransform = { it.copy(highlightTransition = mode) }
        )
    }

    fun updatePrimaryColor(colorArgb: Long) {
        val job = currentJob.value ?: return
        val template = resolvedTemplate(job)
        val slotMeta = CaptionCustomizationPresets.getColorSlotMeta(template)
        updateStudioOverrides { o ->
            val lookEffect = CaptionCustomizationPresets.getLookEffect(o.lookEffectId)
            val glowLinked = o.glowLinkedToText ?: (slotMeta.defaultLinked && slotMeta.kind == TemplateColorKind.STATIC_GLOW || lookEffect?.glowLinkedToPrimary == true)
            val underlineLinked = o.underlineLinkedToText ?: (slotMeta.defaultLinked && slotMeta.kind == TemplateColorKind.MOVING_UNDERLINE)
            if (slotMeta.kind == TemplateColorKind.STATIC_GRADIENT) {
                val keepBottom = o.textGradientBottom
                o.copy(
                    textColor = colorArgb,
                    textGradientTop = if (keepBottom != null) colorArgb else null,
                    textGradientBottom = keepBottom
                )
            } else {
                o.copy(
                    textColor = colorArgb,
                    textGradientTop = null,
                    textGradientBottom = null,
                    glowColor = if (glowLinked) null else o.glowColor,
                    highlightColor = if (underlineLinked) colorArgb else o.highlightColor,
                    emphasisColor = if (underlineLinked) colorArgb else o.emphasisColor
                )
            }
        }
    }

    fun updatePrimaryGradient(topColor: Long, bottomColor: Long) {
        updateStudioOverrides { o ->
            o.copy(
                textColor = topColor,
                textGradientTop = topColor,
                textGradientBottom = bottomColor
            )
        }
    }

    fun updateSecondaryColor(colorArgb: Long) {
        val job = currentJob.value ?: return
        val template = resolvedTemplate(job)
        val slotMeta = CaptionCustomizationPresets.getColorSlotMeta(template)
        updateStudioOverrides { o ->
            when (slotMeta.kind) {
                TemplateColorKind.STATIC_GLOW -> o.copy(
                    glowColor = colorArgb,
                    glowEnabled = true,
                    glowLinkedToText = false
                )
                TemplateColorKind.STATIC_GRADIENT -> o.copy(
                    textGradientTop = o.textGradientTop ?: template.gradientTopColor ?: template.textColor,
                    textGradientBottom = colorArgb
                )
                TemplateColorKind.STATIC_HALO -> o.copy(
                    haloColor = colorArgb
                )
                TemplateColorKind.MOVING_UNDERLINE -> o.copy(
                    highlightColor = colorArgb,
                    emphasisColor = colorArgb,
                    underlineLinkedToText = false
                )
                else -> o.copy(
                    highlightColor = colorArgb,
                    emphasisColor = colorArgb
                )
            }
        }
    }

    fun resetPrimaryColorToTemplate() {
        val job = currentJob.value ?: return
        val template = resolvedTemplate(job)
        val slotMeta = CaptionCustomizationPresets.getColorSlotMeta(template)
        updateStudioOverrides { o ->
            if (slotMeta.kind == TemplateColorKind.STATIC_GRADIENT) {
                o.copy(textColor = null, textGradientTop = null)
            } else {
                o.copy(textColor = null, textGradientTop = null, textGradientBottom = null)
            }
        }
    }

    fun resetSecondaryColorToTemplate() {
        val job = currentJob.value ?: return
        val template = resolvedTemplate(job)
        val slotMeta = CaptionCustomizationPresets.getColorSlotMeta(template)
        updateStudioOverrides { o ->
            when (slotMeta.kind) {
                TemplateColorKind.STATIC_GLOW -> o.copy(glowColor = null, glowLinkedToText = true)
                TemplateColorKind.STATIC_GRADIENT -> o.copy(textGradientBottom = null)
                TemplateColorKind.STATIC_HALO -> o.copy(haloColor = null)
                TemplateColorKind.MOVING_UNDERLINE -> o.copy(highlightColor = null, emphasisColor = null, underlineLinkedToText = true)
                else -> o.copy(highlightColor = null, emphasisColor = null)
            }
        }
    }

    fun swapPrimarySecondary() {
        val job = currentJob.value ?: return
        val template = resolvedTemplate(job)
        val slotMeta = CaptionCustomizationPresets.getColorSlotMeta(template)
        if (!slotMeta.showSecondaryAndSwap) return
        val (defPrimary, defSecondary) = CaptionCustomizationPresets.templateSlotColors(template)
        updateStudioOverrides { o ->
            val curPrimary = when (slotMeta.kind) {
                TemplateColorKind.STATIC_GRADIENT -> o.textGradientTop ?: o.textColor ?: defPrimary
                else -> o.textColor ?: CaptionCustomizationPresets.getStylePreset(o.stylePresetId)?.textColor ?: defPrimary
            }
            val curSecondary = when (slotMeta.kind) {
                TemplateColorKind.STATIC_GLOW -> o.glowColor ?: template.defaultGlowColor ?: curPrimary
                TemplateColorKind.STATIC_GRADIENT -> o.textGradientBottom ?: defSecondary ?: 0xFFB9BCC2L
                TemplateColorKind.STATIC_HALO -> o.haloColor ?: 0xFFFFFFFFL
                else -> o.highlightColor ?: defSecondary ?: template.highlightColor
            }
            when (slotMeta.kind) {
                TemplateColorKind.STATIC_GLOW -> o.copy(
                    textColor = curSecondary,
                    textGradientTop = null,
                    textGradientBottom = null,
                    glowColor = curPrimary,
                    glowEnabled = true,
                    glowLinkedToText = false
                )
                TemplateColorKind.STATIC_GRADIENT -> o.copy(
                    textColor = curSecondary,
                    textGradientTop = curSecondary,
                    textGradientBottom = curPrimary
                )
                TemplateColorKind.STATIC_HALO -> o.copy(
                    textColor = curSecondary,
                    textGradientTop = null,
                    textGradientBottom = null,
                    haloColor = curPrimary
                )
                TemplateColorKind.MOVING_UNDERLINE -> o.copy(
                    textColor = curSecondary,
                    textGradientTop = null,
                    textGradientBottom = null,
                    highlightColor = curPrimary,
                    emphasisColor = curPrimary,
                    underlineLinkedToText = false
                )
                else -> o.copy(
                    textColor = curSecondary,
                    textGradientTop = null,
                    textGradientBottom = null,
                    highlightColor = curPrimary,
                    emphasisColor = curPrimary
                )
            }
        }
    }

    fun applyColorPair(primaryColor: Long, secondaryColor: Long) {
        val job = currentJob.value ?: return
        val template = resolvedTemplate(job)
        val slotMeta = CaptionCustomizationPresets.getColorSlotMeta(template)
        updateStudioOverrides { o ->
            when (slotMeta.kind) {
                TemplateColorKind.STATIC_GLOW -> o.copy(
                    textColor = primaryColor,
                    textGradientTop = null,
                    textGradientBottom = null,
                    glowColor = secondaryColor,
                    glowEnabled = true,
                    glowLinkedToText = false
                )
                TemplateColorKind.STATIC_GRADIENT -> o.copy(
                    textColor = primaryColor,
                    textGradientTop = primaryColor,
                    textGradientBottom = secondaryColor
                )
                TemplateColorKind.STATIC_HALO -> o.copy(
                    textColor = primaryColor,
                    textGradientTop = null,
                    textGradientBottom = null,
                    haloColor = secondaryColor
                )
                TemplateColorKind.MOVING_UNDERLINE -> o.copy(
                    textColor = primaryColor,
                    textGradientTop = null,
                    textGradientBottom = null,
                    highlightColor = secondaryColor,
                    emphasisColor = secondaryColor,
                    underlineLinkedToText = false
                )
                else -> o.copy(
                    textColor = primaryColor,
                    textGradientTop = null,
                    textGradientBottom = null,
                    highlightColor = secondaryColor,
                    emphasisColor = secondaryColor
                )
            }
        }
    }

    fun relinkSecondaryToPrimary() {
        val job = currentJob.value ?: return
        val template = resolvedTemplate(job)
        val slotMeta = CaptionCustomizationPresets.getColorSlotMeta(template)
        updateStudioOverrides { o ->
            val pColor = o.textColor ?: template.textColor
            when {
                slotMeta.kind == TemplateColorKind.STATIC_GLOW || o.lookEffectId in setOf("soft_glow", "neon_teal") ->
                    o.copy(glowLinkedToText = true, glowColor = null)
                slotMeta.kind == TemplateColorKind.MOVING_UNDERLINE ->
                    o.copy(underlineLinkedToText = true, highlightColor = pColor, emphasisColor = pColor)
                else -> o
            }
        }
    }

    fun addBrandColor(argb: Long): Boolean {
        return BrandColorStore.addColor(getApplication(), argb)
    }

    fun removeBrandColor(argb: Long) {
        BrandColorStore.removeColor(getApplication(), argb)
    }

    fun dismissCaptionCustomNotice() {
        _captionCustomNotice.value = null
    }

    fun dismissApplyAllConfirm() {
        _applyAllConfirmCount.value = null
    }

    fun confirmApplyAllToAllClips() {
        _applyAllConfirmCount.value = null
        applyStudioApplyToAllImmediate(true)
    }

    fun applyStylePreset(stylePresetId: String) {
        // Look Rule 4 + Customization Rule 20: clears Look effect and replaces Style's 5 props.
        updateStudioOverrides { o ->
            o.copy(
                stylePresetId = stylePresetId,
                lookEffectId = null,
                lookEffectStrength = null,
                lookEffectEdited = false,
                bubbleId = null,
                textColor = null,
                textGradientTop = null,
                textGradientBottom = null,
                outlineColor = null,
                outlineWidth = null,
                outlineOnly = null,
                shadow = null,
                glowEnabled = null,
                glowColor = null,
                glowStrength = null,
                glowLinkedToText = null,
                box = null
            )
        }
    }

    fun selectLookEffect(lookEffectId: String?) {
        val cleanId = lookEffectId?.takeIf { it.isNotBlank() && it != "none" }
        updateStudioOverrides { o ->
            // Look Rule 4 & 5: Look replaces stroke, glow, shadow only (keeps Style textColor & background).
            // Tapping same tile again or selecting None resets its layer edits to defaults.
            o.copy(
                lookEffectId = cleanId,
                lookEffectStrength = if (cleanId == null) null else (if (o.lookEffectId == cleanId) 100f else (o.lookEffectStrength ?: 100f)),
                lookEffectEdited = false,
                outlineColor = null,
                outlineWidth = null,
                outlineOnly = null,
                shadow = null,
                glowEnabled = null,
                glowColor = null,
                glowStrength = null,
                glowLinkedToText = null
            )
        }
    }

    fun setLookEffectStrength(strength: Float) {
        updateStudioOverrides { it.copy(lookEffectStrength = strength.coerceIn(0f, 100f)) }
    }

    fun setMotionEffect(motionEffectId: String?) {
        val cleanMotion = motionEffectId?.takeIf { it.isNotBlank() && it != "none" }
        updateStudioBehaviorAndOverrides(
            behaviorTransform = { it.copy(motionEffectId = cleanMotion) },
            overridesTransform = { it.copy(motionEffectId = cleanMotion) }
        )
    }

    fun setMotionIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0f, 100f)
        updateStudioBehaviorAndOverrides(
            behaviorTransform = { it.copy(motionIntensity = clamped) },
            overridesTransform = { it.copy(motionIntensity = clamped) }
        )
    }

    fun selectBubblePreset(bubbleId: String) {
        val bubble = CaptionCustomizationPresets.getBubblePreset(bubbleId) ?: return
        updateStudioOverrides { o ->
            if (bubble.mode == BackgroundMode.NONE) {
                o.copy(
                    bubbleId = null,
                    box = BoxOverride(enabled = false, mode = BackgroundMode.NONE)
                )
            } else {
                o.copy(
                    bubbleId = bubble.id,
                    box = BoxOverride(
                        enabled = true,
                        mode = bubble.mode,
                        color = bubble.color,
                        opacity = bubble.opacity,
                        cornerRadius = bubble.cornerRadiusRatio,
                        padding = 0.02f
                    )
                )
            }
        }
    }

    fun toggleWordHighlightSimple(clipId: String, wordIndex: Int) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val word = clip.words.getOrNull(wordIndex) ?: return
        val currentlyHighlighted = word.style?.isKey == true || word.isSuggestedHighlight
        if (currentlyHighlighted) {
            removeWordHighlight(clipId, wordIndex)
        } else {
            keepWordHighlight(clipId, wordIndex)
        }
    }

    fun setCaptionPosition(x: Float, y: Float) {
        val (clampedX, clampedY) = CaptionSafeZones.clampCaptionPosition(x, y)
        if (currentJob.value?.studioApplyToAllClips == true) {
            updateCaptionSettings {
                it.copy(
                    positionX = clampedX,
                    positionY = clampedY
                )
            }
        }
        updateStudioBehaviorAndOverrides(
            behaviorTransform = { it.copy(positionX = clampedX, positionY = clampedY) },
            overridesTransform = { it.copy(positionX = clampedX, positionY = clampedY) }
        )
    }

    fun resetCaptionPosition() {
        val job = currentJob.value
        val activeTpl = job?.let { resolvedTemplate(it) }
        val defaultX = CaptionSafeZones.DEFAULT_SAFE_CAPTION_X
        val defaultY = if (activeTpl?.id == BuiltInTemplates.CLEAN_SUBTITLE_ID ||
            activeTpl?.id == BuiltInTemplates.TIGHT_WORD_ID
        ) {
            activeTpl.defaultPositionY ?: CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y
        } else {
            CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y
        }
        if (job?.studioApplyToAllClips == true) {
            updateCaptionSettings {
                it.copy(
                    positionX = defaultX,
                    positionY = defaultY
                )
            }
        }
        updateStudioBehaviorAndOverrides(
            behaviorTransform = { it.copy(positionX = defaultX, positionY = defaultY) },
            overridesTransform = { it.copy(positionX = null, positionY = null) }
        )
    }

    fun setSafeZonesEnabled(enabled: Boolean) {
        updateCaptionSettings { it.copy(safeZonesEnabled = enabled) }
    }

    fun setShowPunctuation(enabled: Boolean) {
        setRemovePunctuation(!enabled)
    }

    fun setRemovePunctuation(enabled: Boolean) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val applyAll = job.studioApplyToAllClips || activeClip == null
        val updatedSettings = if (applyAll) {
            job.settings.copy(
                captionSettings = job.settings.captionSettings.copy(
                    removePunctuation = enabled,
                    showPunctuation = !enabled,
                    behavior = job.settings.captionSettings.behavior.copy(removePunctuation = enabled)
                ),
                captionStyleOverrides = job.settings.captionStyleOverrides.copy(
                    removePunctuation = null,
                    showPunctuation = null
                )
            )
        } else {
            job.settings
        }
        val updatedClips = if (applyAll) {
            job.clips.map { clip ->
                clip.copy(
                    captionStyleOverrides = clip.captionStyleOverrides?.copy(
                        removePunctuation = null,
                        showPunctuation = null
                    ),
                    captionBehavior = clip.captionBehavior?.copy(removePunctuation = enabled),
                    renderedSettingsHash = null
                )
            }
        } else {
            job.clips.map { clip ->
                if (clip.id == activeClip?.id) {
                    val baseOverrides = clip.captionStyleOverrides ?: job.captionStyleOverrides ?: job.settings.captionStyleOverrides
                    val baseBehavior = clip.captionBehavior ?: job.settings.captionSettings.behavior
                    clip.copy(
                        captionStyleOverrides = baseOverrides.copy(
                            removePunctuation = enabled,
                            showPunctuation = !enabled
                        ),
                        captionBehavior = baseBehavior.copy(removePunctuation = enabled),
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
                captionStyleOverrides = if (applyAll) {
                    job.captionStyleOverrides?.copy(removePunctuation = null, showPunctuation = null)
                } else {
                    job.captionStyleOverrides
                },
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
        val clamped = syncMs.coerceIn(-300L, 300L)
        updateCaptionSettings {
            it.copy(
                syncMs = clamped,
                behavior = it.behavior.copy(syncMs = clamped)
            )
        }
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
        val nextGroupMode = if (clamped == 1) CaptionGroupMode.SINGLE_WORD else CaptionGroupMode.FEW_WORDS
        val job = currentJob.value ?: return
        val newCaptionSettings = job.settings.captionSettings.copy(
            wordsPerCaption = clamped,
            behavior = job.settings.captionSettings.behavior.copy(
                wordsPerCaption = clamped,
                maxWords = clamped,
                groupMode = nextGroupMode
            )
        )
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
                    captionBehavior = clip.captionBehavior?.copy(
                        wordsPerCaption = clamped,
                        maxWords = clamped,
                        groupMode = nextGroupMode
                    ),
                    renderedSettingsHash = null
                )
            }
        )
        jobRepository.updateJobAndPersistImmediately(updatedJob)
    }

    private fun loadDefaultTranscriptionMode(): TranscriptionMode {
        val saved = settingsPrefs.getString(KEY_DEFAULT_TRANSCRIPTION_MODE, null)
        return TranscriptionMode.entries.firstOrNull { it.name == saved } ?: TranscriptionMode.ONLINE_CLOUD
    }

    fun setDefaultTranscriptionMode(mode: TranscriptionMode) {
        settingsPrefs.edit().putString(KEY_DEFAULT_TRANSCRIPTION_MODE, mode.name).apply()
        _defaultTranscriptionMode.value = mode
    }

    private fun loadDefaultOfflineModelId(): String {
        val saved = settingsPrefs.getString(KEY_DEFAULT_OFFLINE_MODEL_ID, null)
        return if (!saved.isNullOrBlank()) {
            whisperModelManager.findModel(saved).id
        } else {
            whisperModelManager.selectedModelId.value
        }
    }

    fun setDefaultOfflineModel(modelId: String) {
        val resolvedId = whisperModelManager.findModel(modelId).id
        settingsPrefs.edit().putString(KEY_DEFAULT_OFFLINE_MODEL_ID, resolvedId).apply()
        _defaultOfflineModelId.value = resolvedId
        whisperModelManager.selectModel(resolvedId, persist = true)
    }

    fun setDeveloperMode(enabled: Boolean) {
        settingsPrefs.edit().putBoolean(KEY_DEVELOPER_MODE, enabled).apply()
        _developerMode.value = enabled
        if (!enabled) {
            _isSelfTestOpen.value = false
            _isSettingsDiagnosticsOpen.value = false
        }
    }

    fun setTranscriptionMode(mode: TranscriptionMode) {
        val job = currentJob.value
        val prevMode = job?.settings?.captionSettings?.mode
        val isCaptionsStep = _currentStep.value == WizardStep.CAPTIONS || job?.currentStepId == WizardStep.CAPTIONS.id
        val activeClip = job?.let { j ->
            j.clips.find { it.id == j.activeClipId } ?: j.clips.firstOrNull()
        }
        if (isCaptionsStep &&
            prevMode != null &&
            prevMode != mode &&
            activeClip != null &&
            activeClip.hasManualTranscriptEdits &&
            activeClip.words.isNotEmpty()
        ) {
            _pendingModeSwitchTarget.value = mode
            return
        }
        applyTranscriptionModeChange(mode)
    }

    fun dismissModeSwitchConfirmation() {
        _pendingModeSwitchTarget.value = null
    }

    fun confirmModeSwitchAndRetranscribe() {
        val targetMode = _pendingModeSwitchTarget.value ?: return
        _pendingModeSwitchTarget.value = null
        val job = currentJob.value
        val activeClip = job?.let { j ->
            j.clips.find { it.id == j.activeClipId } ?: j.clips.firstOrNull()
        }
        if (job != null && activeClip != null) {
            val resetClips = job.clips.map { c ->
                if (c.id == activeClip.id) {
                    c.copy(hasManualTranscriptEdits = false, transcriptHash = null)
                } else c
            }
            jobRepository.updateJobAndPersistImmediately(job.copy(clips = resetClips))
        }
        applyTranscriptionModeChange(targetMode, forceChooserIfMissingModel = true)
    }

    private fun applyTranscriptionModeChange(
        mode: TranscriptionMode,
        forceChooserIfMissingModel: Boolean = false
    ) {
        val prevMode = currentJob.value?.settings?.captionSettings?.mode
        val wasRunning = autoTranscriptionJob?.isActive == true
        if (prevMode != mode && wasRunning) {
            cancelActiveTranscription(clearError = true)
        } else if (prevMode != mode &&
            (_clipTranscriptionState.value is ClipTranscriptionState.Error ||
                _clipTranscriptionState.value is ClipTranscriptionState.Cancelled)
        ) {
            _clipTranscriptionState.value = ClipTranscriptionState.Idle
        }
        updateCaptionSettings { it.copy(mode = mode) }
        val latest = currentJob.value
        if (forceChooserIfMissingModel &&
            mode == TranscriptionMode.ON_DEVICE_WHISPER &&
            latest != null &&
            !whisperModelManager.isModelDownloaded(latest.settings.captionSettings.quality)
        ) {
            val activeId = latest.activeClipId.takeIf { it.isNotBlank() } ?: latest.clips.firstOrNull()?.id
            requestTranscriptionChooser(PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP, activeId)
            return
        }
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

        val micGenId = ++micDictationGenerationId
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
                    if (micGenId == micDictationGenerationId) {
                        _micDictationState.value = MicDictationState.Error(
                            message = postRecordBlock,
                            isOfflineError = true
                        )
                    }
                    return@launch
                }

                if (micGenId != micDictationGenerationId) return@launch
                _micDictationState.value = MicDictationState.ProcessingOnline
                val dictated = cloudTranscriptionProvider.transcribeMicDictation(
                    pcm16kMono = pcm,
                    allowMobileData = currentAllowMobileData(),
                    asCustomVocabularyList = appendToCustomWords
                )
                if (micGenId != micDictationGenerationId) return@launch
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
                if (micGenId == micDictationGenerationId) {
                    _micDictationState.value = MicDictationState.Idle
                }
                throw ce
            } catch (mke: MissingTranscriptionKeyException) {
                if (micGenId == micDictationGenerationId) {
                    _micDictationState.value = MicDictationState.Error(
                        message = "Add your Transcription API key in Settings",
                        isOfflineError = false
                    )
                }
            } catch (ike: InvalidTranscriptionKeyException) {
                val msg = ApiKeyErrorFormatter.redactApiKeys(ike.message)
                secureApiKeyStore.setTranscriptionTestResult(false, msg)
                if (micGenId == micDictationGenerationId) {
                    _micDictationState.value = MicDictationState.Error(
                        message = msg,
                        isOfflineError = false
                    )
                }
            } catch (e: Exception) {
                val msg = ApiKeyErrorFormatter.redactApiKeys(
                    e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Microphone recognition failed."
                )
                AppErrorReporter.report("MainViewModel", e, msg)
                if (micGenId == micDictationGenerationId) {
                    _micDictationState.value = MicDictationState.Error(
                        message = msg,
                        isOfflineError = !networkMonitor.isOnline()
                    )
                }
            } finally {
                if (micGenId == micDictationGenerationId) {
                    micDictationJob = null
                }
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

    fun cancelActiveTranscription(clearError: Boolean = false, cancelWorkers: Boolean = true) {
        val targetId = currentJob.value?.id
        if (targetId != null) {
            transcriptionGenerationByProject[targetId] = (transcriptionGenerationByProject[targetId] ?: 0L) + 1L
            transcriptionJobsByProject.remove(targetId)?.cancel()
            transcriptionSignatureByProject.remove(targetId)
            val runningClip = activeTranscribingClipByProject.remove(targetId)
            if (!runningClip.isNullOrBlank()) {
                cancelledClipsByProject.getOrPut(targetId) { HashSet() }.add(runningClip)
            }
            waitingClipsByProject.remove(targetId)
            latestRunningStateByProject.remove(targetId)
            val workTriple = activeOnDeviceWorkByProject.remove(targetId)
            if (cancelWorkers) {
                if (workTriple != null) {
                    OnDeviceTranscriptionWorker.cancelWork(getApplication(), targetId, workTriple.first)
                } else if (transcriptionJobsByProject.isEmpty()) {
                    OnDeviceTranscriptionWorker.cancelAllWork(getApplication())
                }
            }
            refreshTranscribingProjectIds()
            refreshClipTranscriptionStatuses()
        } else {
            val allProjectIds = transcriptionJobsByProject.keys.toList()
            allProjectIds.forEach { pid ->
                transcriptionGenerationByProject[pid] = (transcriptionGenerationByProject[pid] ?: 0L) + 1L
                transcriptionJobsByProject.remove(pid)?.cancel()
                transcriptionSignatureByProject.remove(pid)
                activeTranscribingClipByProject.remove(pid)
                waitingClipsByProject.remove(pid)
                latestRunningStateByProject.remove(pid)
                activeOnDeviceWorkByProject.remove(pid)
            }
            if (cancelWorkers) {
                OnDeviceTranscriptionWorker.cancelAllWork(getApplication())
            }
            refreshTranscribingProjectIds()
            _clipTranscriptionStatuses.value = emptyMap()
        }
        userOverrodePlaybackDuringOnDeviceTranscription = false
        _isTranscribingClip.value = false
        val runningState = _clipTranscriptionState.value as? ClipTranscriptionState.Running
        if (clearError) {
            _clipTranscriptionState.value = ClipTranscriptionState.Idle
            _transcriptionStatusMessage.value = null
        } else if (runningState != null) {
            _clipTranscriptionState.value = ClipTranscriptionState.Cancelled(clipId = runningState.clipId)
            _transcriptionStatusMessage.value = "Cancelled"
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

        val targetJobId = job.id
        val staleClips = job.clips.filter { clipNeedsTranscription(job, it) }
        if (staleClips.isEmpty()) {
            val pendingBatchGemini = if (job.isBatch) {
                job.clips.filter { c ->
                    c.transcriptHash != null &&
                        c.words.any { !it.outsideClip } &&
                        c.geminiAnalysis.status == GeminiAnalysisStatus.IDLE &&
                        c.geminiAnalysis.analyzedTranscriptHash != c.transcriptHash
                }
            } else {
                emptyList()
            }
            if (pendingBatchGemini.isNotEmpty()) {
                val genId = (transcriptionGenerationByProject[targetJobId] ?: 0L) + 1L
                transcriptionGenerationByProject[targetJobId] = genId
                transcriptionJobsByProject[targetJobId]?.cancel()
                val pendingIds = pendingBatchGemini.map { it.id }.toMutableSet()
                waitingClipsByProject[targetJobId] = pendingIds
                readyClipsByProject.getOrPut(targetJobId) { HashSet() }.apply {
                    removeAll(pendingIds)
                    job.clips.filter { it.id !in pendingIds }.forEach { add(it.id) }
                }
                refreshClipTranscriptionStatuses(job)
                val geminiSeqJob = viewModelScope.launch {
                    try {
                        for (c in pendingBatchGemini) {
                            kotlin.coroutines.coroutineContext.ensureActive()
                            waitingClipsByProject[targetJobId]?.remove(c.id)
                            activeTranscribingClipByProject[targetJobId] = c.id
                            if (currentJob.value?.id == targetJobId) {
                                refreshClipTranscriptionStatuses()
                            }
                            launchGeminiAnalysisForClip(c.id, expectedTranscriptHash = c.transcriptHash)
                            try {
                                geminiAnalysisJobsByClip[c.id]?.join()
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Throwable) {
                            }
                            if (isProjectGenerationActive(targetJobId, genId)) {
                                if (activeTranscribingClipByProject[targetJobId] == c.id) {
                                    activeTranscribingClipByProject.remove(targetJobId)
                                }
                                readyClipsByProject.getOrPut(targetJobId) { HashSet() }.add(c.id)
                                if (currentJob.value?.id == targetJobId) {
                                    refreshClipTranscriptionStatuses()
                                }
                            }
                        }
                    } finally {
                        if (isProjectGenerationActive(targetJobId, genId)) {
                            transcriptionJobsByProject.remove(targetJobId)
                            activeTranscribingClipByProject.remove(targetJobId)
                            waitingClipsByProject.remove(targetJobId)
                            refreshTranscribingProjectIds()
                            if (currentJob.value?.id == targetJobId) {
                                refreshClipTranscriptionStatuses()
                            }
                        }
                    }
                }
                transcriptionJobsByProject[targetJobId] = geminiSeqJob
                refreshTranscribingProjectIds()
                return
            }

            waitingClipsByProject.remove(targetJobId)
            activeTranscribingClipByProject.remove(targetJobId)
            readyClipsByProject.getOrPut(targetJobId) { HashSet() }.apply {
                clear()
                addAll(job.clips.map { it.id })
            }
            refreshClipTranscriptionStatuses(job)
            val success = buildSuccessStateForJob(job)
            _clipTranscriptionState.value = success
            _transcriptionStatusMessage.value = if (success.wordCount == 0 && success.totalJobWords == 0) {
                "No speech found"
            } else {
                "Captions ready: ${success.wordCount} words"
            }
            job.clips.forEach { c ->
                if (c.transcriptHash != null &&
                    c.words.any { !it.outsideClip } &&
                    c.geminiAnalysis.status == GeminiAnalysisStatus.IDLE &&
                    c.geminiAnalysis.analyzedTranscriptHash != c.transcriptHash
                ) {
                    launchGeminiAnalysisForClip(c.id, expectedTranscriptHash = c.transcriptHash)
                }
            }
            return
        }

        val signature = buildString {
            append(targetJobId).append('|').append(job.sourceUri)
            append('|').append(job.settings.captionSettings.mode)
            append('|').append(job.settings.captionSettings.quality)
            append('|').append(job.settings.captionSettings.languageCode)
            append('|').append(job.settings.customWords.trim())
            staleClips.forEach { append('|').append(it.id).append(':').append(it.startMs).append('-').append(it.endMs) }
        }

        val existingJob = transcriptionJobsByProject[targetJobId]
        val existingWork = activeOnDeviceWorkByProject[targetJobId]
        if (!forceRestart && existingJob?.isActive == true &&
            (transcriptionSignatureByProject[targetJobId] == signature ||
                (existingWork != null && staleClips.any { it.id == existingWork.first }))
        ) {
            return
        }

        val genId = (transcriptionGenerationByProject[targetJobId] ?: 0L) + 1L
        transcriptionGenerationByProject[targetJobId] = genId
        transcriptionJobsByProject[targetJobId]?.cancel()
        transcriptionSignatureByProject[targetJobId] = signature

        val staleIds = staleClips.map { it.id }.toMutableSet()
        waitingClipsByProject[targetJobId] = staleIds
        readyClipsByProject.getOrPut(targetJobId) { HashSet() }.apply {
            removeAll(staleIds)
            job.clips.filter { it.id !in staleIds }.forEach { add(it.id) }
        }
        failedClipsByProject[targetJobId]?.removeAll(staleIds)
        cancelledClipsByProject[targetJobId]?.removeAll(staleIds)
        refreshClipTranscriptionStatuses(job)

        val isOnDeviceMode = job.settings.captionSettings.mode == TranscriptionMode.ON_DEVICE_WHISPER
        userOverrodePlaybackDuringOnDeviceTranscription = false
        val totalToTranscribe = staleClips.size
        val launched = viewModelScope.launch {
            if (currentJob.value?.id == targetJobId) {
                _isTranscribingClip.value = true
            }
            var allSucceeded = true
            try {
                for (index in staleClips.indices) {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val clip = staleClips[index]
                    waitingClipsByProject[targetJobId]?.remove(clip.id)
                    activeTranscribingClipByProject[targetJobId] = clip.id
                    if (currentJob.value?.id == targetJobId) {
                        refreshClipTranscriptionStatuses()
                    }
                    val ok = transcribeClipInternal(
                        targetJobId = targetJobId,
                        clipId = clip.id,
                        clipIndex = index + 1,
                        totalClips = totalToTranscribe,
                        genId = genId,
                        clearTranscriptHash = false,
                        attachExistingWorker = !forceRestart
                    )
                    if (job.isBatch && ok) {
                        try {
                            geminiAnalysisJobsByClip[clip.id]?.join()
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                        }
                    }
                    if (isProjectGenerationActive(targetJobId, genId)) {
                        if (activeTranscribingClipByProject[targetJobId] == clip.id) {
                            activeTranscribingClipByProject.remove(targetJobId)
                        }
                        if (ok) {
                            readyClipsByProject.getOrPut(targetJobId) { HashSet() }.add(clip.id)
                            failedClipsByProject[targetJobId]?.remove(clip.id)
                            cancelledClipsByProject[targetJobId]?.remove(clip.id)
                        } else {
                            failedClipsByProject.getOrPut(targetJobId) { HashSet() }.add(clip.id)
                        }
                        if (currentJob.value?.id == targetJobId) {
                            refreshClipTranscriptionStatuses()
                        }
                    }
                    if (!ok) {
                        allSucceeded = false
                        break
                    }
                }
                if (allSucceeded && isProjectGenerationActive(targetJobId, genId)) {
                    val newestJob = jobRepository.findJobById(targetJobId) ?: job
                    if (currentJob.value?.id == targetJobId) {
                        val success = buildSuccessStateForJob(newestJob)
                        _clipTranscriptionState.value = success
                        _transcriptionStatusMessage.value = if (success.wordCount == 0 && success.totalJobWords == 0) {
                            "No speech found"
                        } else {
                            "Captions ready: ${success.wordCount} words"
                        }
                    }
                }
            } catch (ce: CancellationException) {
                if (isProjectGenerationActive(targetJobId, genId)) {
                    val cancelledClipId = activeTranscribingClipByProject.remove(targetJobId)
                    if (!cancelledClipId.isNullOrBlank()) {
                        cancelledClipsByProject.getOrPut(targetJobId) { HashSet() }.add(cancelledClipId)
                    }
                    if (currentJob.value?.id == targetJobId) {
                        val runningState = _clipTranscriptionState.value as? ClipTranscriptionState.Running
                        if (runningState != null) {
                            _clipTranscriptionState.value = ClipTranscriptionState.Cancelled(clipId = runningState.clipId)
                            _transcriptionStatusMessage.value = "Cancelled"
                        }
                        refreshClipTranscriptionStatuses()
                    }
                }
                throw ce
            } finally {
                if (isProjectGenerationActive(targetJobId, genId)) {
                    transcriptionJobsByProject.remove(targetJobId)
                    transcriptionSignatureByProject.remove(targetJobId)
                    activeTranscribingClipByProject.remove(targetJobId)
                    waitingClipsByProject.remove(targetJobId)
                    latestRunningStateByProject.remove(targetJobId)
                    refreshTranscribingProjectIds()
                    if (currentJob.value?.id == targetJobId) {
                        _isTranscribingClip.value = false
                        userOverrodePlaybackDuringOnDeviceTranscription = false
                        refreshClipTranscriptionStatuses()
                    }
                }
                if (transcriptionJobsByProject.isEmpty()) {
                    whisProviderReleaseCheck()
                }
            }
        }
        transcriptionJobsByProject[targetJobId] = launched
        refreshTranscribingProjectIds()
        if (isOnDeviceMode) {
            pausePreviewForOnDeviceTranscriptionIfNeeded()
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

        val targetJobId = job.id
        if (clearTranscriptHash) {
            val resetClips = job.clips.map {
                if (it.id == targetClip.id) it.copy(transcriptHash = null) else it
            }
            jobRepository.updateJob(job.copy(clips = resetClips))
        }

        val genId = (transcriptionGenerationByProject[targetJobId] ?: 0L) + 1L
        transcriptionGenerationByProject[targetJobId] = genId
        transcriptionJobsByProject[targetJobId]?.cancel()
        transcriptionSignatureByProject[targetJobId] = "single:${targetClip.id}:${System.nanoTime()}"
        waitingClipsByProject.remove(targetJobId)
        readyClipsByProject[targetJobId]?.remove(targetClip.id)
        failedClipsByProject[targetJobId]?.remove(targetClip.id)
        cancelledClipsByProject[targetJobId]?.remove(targetClip.id)
        activeTranscribingClipByProject[targetJobId] = targetClip.id
        refreshClipTranscriptionStatuses()

        val isOnDeviceMode = (currentJob.value ?: job).settings.captionSettings.mode == TranscriptionMode.ON_DEVICE_WHISPER
        userOverrodePlaybackDuringOnDeviceTranscription = false

        val launched = viewModelScope.launch {
            if (currentJob.value?.id == targetJobId) {
                _isTranscribingClip.value = true
            }
            try {
                val ok = transcribeClipInternal(
                    targetJobId = targetJobId,
                    clipId = targetClip.id,
                    clipIndex = 1,
                    totalClips = 1,
                    genId = genId,
                    clearTranscriptHash = clearTranscriptHash
                )
                if (isProjectGenerationActive(targetJobId, genId)) {
                    if (activeTranscribingClipByProject[targetJobId] == targetClip.id) {
                        activeTranscribingClipByProject.remove(targetJobId)
                    }
                    if (ok) {
                        readyClipsByProject.getOrPut(targetJobId) { HashSet() }.add(targetClip.id)
                        failedClipsByProject[targetJobId]?.remove(targetClip.id)
                        cancelledClipsByProject[targetJobId]?.remove(targetClip.id)
                        if (currentJob.value?.id == targetJobId) {
                            val newestJob = jobRepository.findJobById(targetJobId) ?: job
                            val success = buildSuccessStateForJob(newestJob)
                            _clipTranscriptionState.value = success
                            _transcriptionStatusMessage.value = if (success.wordCount == 0 && success.totalJobWords == 0) {
                                "No speech found"
                            } else {
                                "Captions ready: ${success.wordCount} words"
                            }
                            refreshClipTranscriptionStatuses()
                        }
                    } else {
                        failedClipsByProject.getOrPut(targetJobId) { HashSet() }.add(targetClip.id)
                        if (currentJob.value?.id == targetJobId) {
                            refreshClipTranscriptionStatuses()
                        }
                    }
                }
            } catch (ce: CancellationException) {
                if (isProjectGenerationActive(targetJobId, genId)) {
                    val cancelledClipId = activeTranscribingClipByProject.remove(targetJobId)
                    if (!cancelledClipId.isNullOrBlank()) {
                        cancelledClipsByProject.getOrPut(targetJobId) { HashSet() }.add(cancelledClipId)
                    }
                    if (currentJob.value?.id == targetJobId) {
                        val runningState = _clipTranscriptionState.value as? ClipTranscriptionState.Running
                        if (runningState != null) {
                            _clipTranscriptionState.value = ClipTranscriptionState.Cancelled(clipId = runningState.clipId)
                            _transcriptionStatusMessage.value = "Cancelled"
                        }
                        refreshClipTranscriptionStatuses()
                    }
                }
                throw ce
            } finally {
                if (isProjectGenerationActive(targetJobId, genId)) {
                    transcriptionJobsByProject.remove(targetJobId)
                    transcriptionSignatureByProject.remove(targetJobId)
                    activeTranscribingClipByProject.remove(targetJobId)
                    latestRunningStateByProject.remove(targetJobId)
                    refreshTranscribingProjectIds()
                    if (currentJob.value?.id == targetJobId) {
                        _isTranscribingClip.value = false
                        userOverrodePlaybackDuringOnDeviceTranscription = false
                        refreshClipTranscriptionStatuses()
                    }
                }
                if (transcriptionJobsByProject.isEmpty()) {
                    whisProviderReleaseCheck()
                }
            }
        }
        transcriptionJobsByProject[targetJobId] = launched
        refreshTranscribingProjectIds()
        if (isOnDeviceMode) {
            pausePreviewForOnDeviceTranscriptionIfNeeded()
        }
    }

    private suspend fun saveClipUpdateToProject(
        targetJobId: String,
        clipId: String,
        transformClip: (Clip, Job) -> Clip
    ): Job? {
        return clipSaveMutexFor(targetJobId).withLock {
            val latest = jobRepository.findJobById(targetJobId) ?: return@withLock null
            var changed = false
            val updatedClips = latest.clips.map { c ->
                if (c.id == clipId) {
                    val next = transformClip(c, latest)
                    if (next != c) changed = true
                    next
                } else {
                    c
                }
            }
            if (!changed) return@withLock latest
            val updatedJob = latest.copy(clips = updatedClips)
            jobRepository.saveBackgroundJobUpdate(updatedJob)
            updatedJob
        }
    }

    private suspend fun transcribeClipInternal(
        targetJobId: String,
        clipId: String,
        clipIndex: Int,
        totalClips: Int,
        genId: Long,
        clearTranscriptHash: Boolean,
        attachExistingWorker: Boolean = false
    ): Boolean {
        val latestJob = jobRepository.findJobById(targetJobId) ?: return false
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

        if (isProjectGenerationActive(targetJobId, genId)) {
            val initialRunning = ClipTranscriptionState.Running(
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
            latestRunningStateByProject[targetJobId] = initialRunning
            if (currentJob.value?.id == targetJobId) {
                _transcriptionProgress.value = 0f
                _clipTranscriptionState.value = initialRunning
                _transcriptionStatusMessage.value = "Extracting audio... 0%"
            }
        }

        if (activeMode == TranscriptionMode.ON_DEVICE_WHISPER) {
            if (currentJob.value?.id == targetJobId) {
                pausePreviewForOnDeviceTranscriptionIfNeeded()
            }
            OnDeviceTranscriptionWorker.whisperProviderOverrideForTests = if (whisperProvider.hasTestHookOverrides) {
                WeakReference(whisperProvider)
            } else {
                null
            }
            val existingActiveId = if (attachExistingWorker && !clearTranscriptHash) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        WorkManager.getInstance(getApplication())
                            .getWorkInfosForUniqueWork(OnDeviceTranscriptionWorker.uniqueWorkName(targetJobId, freshClip.id))
                            .get()
                            .firstOrNull { !it.state.isFinished }
                            ?.id
                    }.getOrNull()
                }
            } else {
                null
            }
            val requestId = existingActiveId ?: run {
                if (!isProjectGenerationActive(targetJobId, genId)) return false
                val jobToPersist = currentJob.value?.takeIf { it.id == targetJobId } ?: latestJob
                jobRepository.saveBackgroundJobUpdate(jobToPersist)
                if (!isProjectGenerationActive(targetJobId, genId)) return false
                OnDeviceTranscriptionWorker.enqueue(
                    context = getApplication(),
                    jobId = targetJobId,
                    clipId = freshClip.id,
                    sourceUri = jobToPersist.sourceUri,
                    paddedStartMs = paddedStart,
                    paddedEndMs = paddedEnd,
                    languageCode = jobToPersist.settings.captionSettings.languageCode,
                    customWords = jobToPersist.settings.customWords,
                    modelQuality = jobToPersist.settings.captionSettings.quality,
                    expectedSourceHash = expectedSourceHash,
                    expectedTranscriptHash = expectedTranscriptHash
                )
            }
            activeOnDeviceWorkByProject[targetJobId] = Triple(freshClip.id, requestId, genId)
            return observeOnDeviceWorker(
                jobId = targetJobId,
                clip = freshClip,
                requestId = requestId,
                modeLabel = modeLabel,
                clipIndex = clipIndex,
                totalClips = totalClips,
                genId = genId,
                startedAtMs = startedAtMs,
                totalAudioSec = totalAudioSec,
                expectedSourceHash = expectedSourceHash,
                expectedTranscriptHash = expectedTranscriptHash
            )
        }

        return try {
            val result = transcribeClipRangeDetailed(
                job = latestJob,
                paddedStart = paddedStart,
                paddedEnd = paddedEnd,
                onProgressUpdate = { update ->
                    if (isProjectGenerationActive(targetJobId, genId)) {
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
                            viewModelScope.launch {
                                saveClipUpdateToProject(targetJobId, freshClip.id) { c, _ ->
                                    if (!c.hasManualTranscriptEdits && c.transcriptHash == null) {
                                        c.copy(words = taggedPartial)
                                    } else {
                                        c
                                    }
                                }
                            }
                        }
                        val runningState = ClipTranscriptionState.Running(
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
                        latestRunningStateByProject[targetJobId] = runningState
                        if (currentJob.value?.id == targetJobId) {
                            _transcriptionProgress.value = clamped
                            _clipTranscriptionState.value = runningState
                            _transcriptionStatusMessage.value =
                                "${update.stage.label} ${(clamped * 100f).toInt()}% (clip $clipIndex of $totalClips)"
                        }
                    }
                }
            )

            kotlin.coroutines.coroutineContext.ensureActive()
            if (!isProjectGenerationActive(targetJobId, genId)) return false

            val words = SentenceSnapper.tagWordsForClipBounds(
                wordsRelativeToPaddedStart = result.words,
                paddedStartMs = paddedStart,
                clipStartMs = freshClip.startMs,
                clipEndMs = freshClip.endMs
            )

            saveClipUpdateToProject(targetJobId, freshClip.id) { c, _ ->
                c.copy(
                    words = words,
                    sourceHash = expectedSourceHash,
                    transcriptHash = expectedTranscriptHash,
                    hasManualTranscriptEdits = false,
                    detectedLanguageCode = result.detectedLanguageCode,
                    detectedLanguageConfidence = result.languageConfidence,
                    geminiAnalysis = GeminiClipAnalysis(),
                    pauseCuts = emptyList()
                )
            } ?: return false

            if (currentJob.value?.id == targetJobId) {
                refreshTranscriptUndoRedoFlags(freshClip.id)
                applyCurrentLayoutEffect()
                if (words.any { !it.outsideClip }) {
                    launchGeminiAnalysisForClip(
                        clipId = freshClip.id,
                        expectedTranscriptHash = expectedTranscriptHash
                    )
                }
            }
            AppErrorReporter.resolve("MainViewModel.Transcription")
            AppErrorReporter.resolve("WhisperProvider")
            AppErrorReporter.resolve("CloudTranscription")
            AppErrorReporter.resolve("AudioExtractor")
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (mke: MissingTranscriptionKeyException) {
            if (isProjectGenerationActive(targetJobId, genId) && currentJob.value?.id == targetJobId) {
                val msg = "Add your Transcription API key in Settings"
                _transcriptionStatusMessage.value = msg
                _clipTranscriptionState.value = ClipTranscriptionState.Error(
                    message = msg,
                    attemptedMode = activeMode,
                    clipId = freshClip.id,
                    isMissingKey = true
                )
            }
            false
        } catch (ike: InvalidTranscriptionKeyException) {
            val errMsg = ApiKeyErrorFormatter.redactApiKeys(ike.message)
            secureApiKeyStore.setTranscriptionTestResult(false, errMsg)
            AppErrorReporter.report("MainViewModel.Transcription", ike, errMsg)
            if (isProjectGenerationActive(targetJobId, genId) && currentJob.value?.id == targetJobId) {
                _transcriptionStatusMessage.value = errMsg
                _clipTranscriptionState.value = ClipTranscriptionState.Error(
                    message = errMsg,
                    attemptedMode = activeMode,
                    clipId = freshClip.id,
                    isMissingKey = false
                )
            }
            false
        } catch (e: Exception) {
            val rawErr = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Transcription failed"
            val errMsg = ApiKeyErrorFormatter.redactApiKeys(rawErr)
            AppErrorReporter.report("MainViewModel.Transcription", e, errMsg)
            if (isProjectGenerationActive(targetJobId, genId) && currentJob.value?.id == targetJobId) {
                _transcriptionStatusMessage.value = "Transcription error: $errMsg"
                _clipTranscriptionState.value = ClipTranscriptionState.Error(
                    message = errMsg,
                    attemptedMode = activeMode,
                    clipId = freshClip.id,
                    isMissingKey = false
                )
            }
            false
        }
    }

    private suspend fun observeOnDeviceWorker(
        jobId: String,
        clip: Clip,
        requestId: UUID?,
        modeLabel: String,
        clipIndex: Int,
        totalClips: Int,
        genId: Long,
        startedAtMs: Long,
        totalAudioSec: Float,
        expectedSourceHash: String,
        expectedTranscriptHash: String
    ): Boolean {
        val workManager = WorkManager.getInstance(getApplication())
        val uniqueName = OnDeviceTranscriptionWorker.uniqueWorkName(jobId, clip.id)
        var terminalWorkInfo: WorkInfo? = null
        var lastProgressAtMs = startedAtMs
        var lastProgressVal = -1f

        workManager.getWorkInfosForUniqueWorkFlow(uniqueName)
            .transformWhile { infos ->
                val info = if (requestId != null) {
                    infos.firstOrNull { it.id == requestId }
                } else {
                    infos.firstOrNull { !it.state.isFinished } ?: infos.firstOrNull()
                }
                if (info != null) {
                    emit(info)
                    !info.state.isFinished
                } else {
                    true
                }
            }
            .collect { info ->
                if (!isProjectGenerationActive(jobId, genId)) return@collect
                if (!info.state.isFinished) {
                    if (currentJob.value?.id == jobId) {
                        pausePreviewForOnDeviceTranscriptionIfNeeded()
                    }
                    val p = info.progress
                    val progressFloat = p.getFloat(OnDeviceTranscriptionWorker.KEY_PROGRESS_FLOAT, 0f).coerceIn(0f, 1f)
                    val stageEnumName = p.getString(OnDeviceTranscriptionWorker.KEY_STAGE_ENUM)
                    val stage = stageEnumName?.let { name ->
                        TranscriptionStage.entries.firstOrNull { it.name == name }
                    } ?: TranscriptionStage.EXTRACT_AUDIO
                    val transcribedSec = p.getFloat(OnDeviceTranscriptionWorker.KEY_TRANSCRIBED_SEC, 0f)
                    val progressTotalSec = p.getFloat(OnDeviceTranscriptionWorker.KEY_TOTAL_SEC, totalAudioSec)
                        .takeIf { it > 0f } ?: totalAudioSec
                    val isGranular = p.getBoolean(OnDeviceTranscriptionWorker.KEY_IS_GRANULAR, true)
                    val partialWords = jobRepository.findJobById(jobId)?.clips?.find { it.id == clip.id }?.words.orEmpty()
                    val now = System.currentTimeMillis()
                    if (kotlin.math.abs(progressFloat - lastProgressVal) >= 0.005f || partialWords.isNotEmpty()) {
                        lastProgressAtMs = now
                        lastProgressVal = progressFloat
                    }
                    val runningState = ClipTranscriptionState.Running(
                        progress = progressFloat,
                        modeLabel = modeLabel,
                        clipIndex = clipIndex,
                        totalClips = totalClips,
                        clipId = clip.id,
                        stage = stage,
                        stageLabel = stage.label,
                        transcribedAudioSec = transcribedSec,
                        totalAudioSec = progressTotalSec,
                        isGranular = isGranular,
                        startedAtMs = startedAtMs,
                        lastProgressAtMs = lastProgressAtMs,
                        partialWords = partialWords
                    )
                    latestRunningStateByProject[jobId] = runningState
                    if (currentJob.value?.id == jobId) {
                        _transcriptionProgress.value = progressFloat
                        _clipTranscriptionState.value = runningState
                        _transcriptionStatusMessage.value =
                            "${stage.label} ${(progressFloat * 100f).toInt()}% (clip $clipIndex of $totalClips)"
                    }
                } else {
                    terminalWorkInfo = info
                }
            }

        kotlin.coroutines.coroutineContext.ensureActive()
        if (!isProjectGenerationActive(jobId, genId)) return false

        val trackedWork = activeOnDeviceWorkByProject[jobId]
        if (trackedWork != null && trackedWork.first == clip.id && trackedWork.third == genId) {
            activeOnDeviceWorkByProject.remove(jobId)
        }

        val terminal = terminalWorkInfo ?: return false
        seenTerminalOnDeviceWorkIds.add(terminal.id)

        return when (terminal.state) {
            WorkInfo.State.SUCCEEDED -> {
                val out = terminal.outputData
                val detectedLang = out.getString(OnDeviceTranscriptionWorker.KEY_DETECTED_LANG)
                    ?.takeIf { it.isNotBlank() }
                val langConf = out.getFloat(OnDeviceTranscriptionWorker.KEY_LANG_CONFIDENCE, -1f)
                    .takeIf { it >= 0f }
                val wordCountDiag = out.getInt(OnDeviceTranscriptionWorker.KEY_WORD_COUNT, 0)
                if (currentJob.value?.id == jobId) {
                    _transcriptionDiagnostics.value = TranscriptionDiagnostics(
                        speedRatio = out.getFloat(OnDeviceTranscriptionWorker.KEY_DIAG_SPEED_RATIO, 0f),
                        modelUsed = out.getString(OnDeviceTranscriptionWorker.KEY_DIAG_MODEL_USED).orEmpty(),
                        peakMemoryMb = out.getLong(OnDeviceTranscriptionWorker.KEY_DIAG_PEAK_MEM_MB, 0L),
                        wordCount = wordCountDiag,
                        detectedLanguageCode = detectedLang,
                        languageConfidence = langConf
                    )
                }

                val diskJob = withContext(Dispatchers.IO) { jobRepository.findPersistedJobById(jobId) }
                val diskClip = diskJob?.clips?.find { it.id == clip.id }
                if (diskClip != null) {
                    saveClipUpdateToProject(jobId, clip.id) { existingClip, _ ->
                        if (existingClip.transcriptHash != diskClip.transcriptHash ||
                            existingClip.words != diskClip.words
                        ) {
                            diskClip
                        } else {
                            existingClip
                        }
                    }
                }

                val syncedClip = (jobRepository.findJobById(jobId) ?: diskJob)?.clips?.find { it.id == clip.id } ?: clip
                val resolvedHash = syncedClip.transcriptHash ?: expectedTranscriptHash
                if (currentJob.value?.id == jobId) {
                    refreshTranscriptUndoRedoFlags(clip.id)
                    applyCurrentLayoutEffect()
                    if (syncedClip.words.any { !it.outsideClip }) {
                        launchGeminiAnalysisForClip(
                            clipId = clip.id,
                            expectedTranscriptHash = resolvedHash
                        )
                    }
                }
                AppErrorReporter.resolve("MainViewModel.Transcription")
                AppErrorReporter.resolve("WhisperProvider")
                AppErrorReporter.resolve("CloudTranscription")
                AppErrorReporter.resolve("AudioExtractor")
                true
            }

            WorkInfo.State.FAILED -> {
                val errMsg = terminal.outputData.getString(OnDeviceTranscriptionWorker.KEY_ERROR_MESSAGE)
                    ?.takeIf { it.isNotBlank() }
                    ?: "On-device transcription failed"
                val failedModelId = terminal.outputData.getString(OnDeviceTranscriptionWorker.KEY_FAILED_MODEL_ID)
                    ?.takeIf { it.isNotBlank() }
                val fallbackModelId = terminal.outputData.getString(OnDeviceTranscriptionWorker.KEY_FALLBACK_MODEL_ID)
                    ?.takeIf { it.isNotBlank() }
                if (failedModelId != null) {
                    whisperModelManager.recordModelError(failedModelId, errMsg, canRetry = true)
                }
                if (fallbackModelId != null) {
                    val resolvedFallback = whisperModelManager.findModel(fallbackModelId).id
                    whisperModelManager.selectModel(resolvedFallback, persist = false)
                    val targetJob = jobRepository.findJobById(jobId)
                    if (targetJob != null && targetJob.settings.captionSettings.quality != resolvedFallback) {
                        jobRepository.updateJobAndPersistImmediately(
                            targetJob.copy(
                                settings = targetJob.settings.copy(
                                    captionSettings = targetJob.settings.captionSettings.copy(quality = resolvedFallback)
                                )
                            )
                        )
                    }
                }
                if (currentJob.value?.id == jobId) {
                    _transcriptionStatusMessage.value = errMsg
                    _clipTranscriptionState.value = ClipTranscriptionState.Error(
                        message = errMsg,
                        attemptedMode = TranscriptionMode.ON_DEVICE_WHISPER,
                        clipId = clip.id,
                        isMissingKey = false
                    )
                }
                false
            }

            WorkInfo.State.CANCELLED -> {
                throw CancellationException("On-device transcription cancelled")
            }

            else -> false
        }
    }

    fun syncOnDeviceTranscriptionWorkerState(jobId: String? = null, clipId: String? = null) {
        val job = currentJob.value ?: return
        if (jobId != null && job.id != jobId) return
        val targetJobId = job.id
        if (transcriptionJobsByProject[targetJobId]?.isActive == true) return
        val targetClip = (clipId?.let { id -> job.clips.find { it.id == id } })
            ?: job.clips.find { it.id == job.activeClipId }
            ?: job.clips.firstOrNull()
            ?: return
        val uniqueName = OnDeviceTranscriptionWorker.uniqueWorkName(targetJobId, targetClip.id)
        val genSnapshot = transcriptionGenerationByProject[targetJobId] ?: 0L

        viewModelScope.launch {
            val infos = withContext(Dispatchers.IO) {
                runCatching {
                    WorkManager.getInstance(getApplication()).getWorkInfosForUniqueWork(uniqueName).get()
                }.getOrElse { emptyList() }
            }
            if ((transcriptionGenerationByProject[targetJobId] ?: 0L) != genSnapshot ||
                transcriptionJobsByProject[targetJobId]?.isActive == true
            ) return@launch
            val current = currentJob.value ?: return@launch
            if (current.id != targetJobId) return@launch

            val activeInfo = infos.firstOrNull { !it.state.isFinished }
            if (activeInfo != null) {
                val attachGenId = (transcriptionGenerationByProject[targetJobId] ?: 0L) + 1L
                transcriptionGenerationByProject[targetJobId] = attachGenId
                transcriptionJobsByProject[targetJobId]?.cancel()
                transcriptionSignatureByProject[targetJobId] = "worker:${targetJobId}:${targetClip.id}"
                activeOnDeviceWorkByProject[targetJobId] = Triple(targetClip.id, activeInfo.id, attachGenId)
                activeTranscribingClipByProject[targetJobId] = targetClip.id
                readyClipsByProject[targetJobId]?.remove(targetClip.id)
                refreshClipTranscriptionStatuses(current)
                userOverrodePlaybackDuringOnDeviceTranscription = false
                val langTag = if (current.settings.captionSettings.languageCode == TranscriptionLanguages.AUTO_DETECT_CODE) {
                    "Auto"
                } else {
                    TranscriptionLanguages.displayNameFor(current.settings.captionSettings.languageCode)
                }
                val modeLabel = "On-device (${current.settings.captionSettings.quality}) • $langTag"
                val paddedStart = (targetClip.startMs - SentenceSnapper.PADDING_MS).coerceAtLeast(0L)
                val rawPaddedEnd = targetClip.endMs + SentenceSnapper.PADDING_MS
                val paddedEnd = if (current.sourceDurationMs > 0L) rawPaddedEnd.coerceAtMost(current.sourceDurationMs) else rawPaddedEnd
                val totalAudioSec = ((paddedEnd - paddedStart) / 1000f).coerceAtLeast(0.1f)
                val expectedSourceHash = JobDependencyMap.computeSourceHash(current.sourceUri, targetClip)
                val expectedTranscriptHash = JobDependencyMap.computeTranscriptHash(current.sourceUri, targetClip, current.settings)

                val launched = viewModelScope.launch {
                    if (currentJob.value?.id == targetJobId) {
                        _isTranscribingClip.value = true
                    }
                    try {
                        val ok = observeOnDeviceWorker(
                            jobId = targetJobId,
                            clip = targetClip,
                            requestId = activeInfo.id,
                            modeLabel = modeLabel,
                            clipIndex = 1,
                            totalClips = 1,
                            genId = attachGenId,
                            startedAtMs = System.currentTimeMillis(),
                            totalAudioSec = totalAudioSec,
                            expectedSourceHash = expectedSourceHash,
                            expectedTranscriptHash = expectedTranscriptHash
                        )
                        if (isProjectGenerationActive(targetJobId, attachGenId)) {
                            if (activeTranscribingClipByProject[targetJobId] == targetClip.id) {
                                activeTranscribingClipByProject.remove(targetJobId)
                            }
                            if (ok) {
                                readyClipsByProject.getOrPut(targetJobId) { HashSet() }.add(targetClip.id)
                                if (currentJob.value?.id == targetJobId) {
                                    val newestJob = jobRepository.findJobById(targetJobId) ?: current
                                    val success = buildSuccessStateForJob(newestJob)
                                    _clipTranscriptionState.value = success
                                    _transcriptionStatusMessage.value = if (success.wordCount == 0 && success.totalJobWords == 0) {
                                        "No speech found"
                                    } else {
                                        "Captions ready: ${success.wordCount} words"
                                    }
                                    refreshClipTranscriptionStatuses()
                                }
                            } else {
                                failedClipsByProject.getOrPut(targetJobId) { HashSet() }.add(targetClip.id)
                                if (currentJob.value?.id == targetJobId) {
                                    refreshClipTranscriptionStatuses()
                                }
                            }
                        }
                    } catch (ce: CancellationException) {
                        if (isProjectGenerationActive(targetJobId, attachGenId)) {
                            val cancelledClipId = activeTranscribingClipByProject.remove(targetJobId)
                            if (!cancelledClipId.isNullOrBlank()) {
                                cancelledClipsByProject.getOrPut(targetJobId) { HashSet() }.add(cancelledClipId)
                            }
                            if (currentJob.value?.id == targetJobId) {
                                val runningState = _clipTranscriptionState.value as? ClipTranscriptionState.Running
                                if (runningState != null) {
                                    _clipTranscriptionState.value = ClipTranscriptionState.Cancelled(clipId = runningState.clipId)
                                    _transcriptionStatusMessage.value = "Cancelled"
                                }
                                refreshClipTranscriptionStatuses()
                            }
                        }
                        throw ce
                    } finally {
                        if (isProjectGenerationActive(targetJobId, attachGenId)) {
                            transcriptionJobsByProject.remove(targetJobId)
                            transcriptionSignatureByProject.remove(targetJobId)
                            activeTranscribingClipByProject.remove(targetJobId)
                            latestRunningStateByProject.remove(targetJobId)
                            refreshTranscribingProjectIds()
                            if (currentJob.value?.id == targetJobId) {
                                _isTranscribingClip.value = false
                                userOverrodePlaybackDuringOnDeviceTranscription = false
                                refreshClipTranscriptionStatuses()
                            }
                        }
                    }
                }
                transcriptionJobsByProject[targetJobId] = launched
                refreshTranscribingProjectIds()
                if (current.settings.captionSettings.mode == TranscriptionMode.ON_DEVICE_WHISPER) {
                    pausePreviewForOnDeviceTranscriptionIfNeeded()
                }
                return@launch
            }

            val latestTerminal = infos.lastOrNull { it.state.isFinished } ?: return@launch
            if (latestTerminal.state == WorkInfo.State.SUCCEEDED) {
                val diskJob = withContext(Dispatchers.IO) { jobRepository.findPersistedJobById(targetJobId) }
                val diskClip = diskJob?.clips?.find { it.id == targetClip.id }
                val needsJobUpdate = diskClip != null &&
                    diskClip.transcriptHash != null &&
                    (targetClip.transcriptHash != diskClip.transcriptHash || targetClip.words != diskClip.words)
                val needsStateSync = diskClip != null &&
                    diskClip.transcriptHash != null &&
                    !seenTerminalOnDeviceWorkIds.contains(latestTerminal.id) &&
                    _clipTranscriptionState.value == ClipTranscriptionState.Idle
                if (needsJobUpdate || needsStateSync) {
                    val syncedJob = if (needsJobUpdate) {
                        current.copy(
                            clips = current.clips.map { if (it.id == targetClip.id) diskClip!! else it }
                        ).also { jobRepository.updateJobAndPersistImmediately(it) }
                    } else {
                        current
                    }
                    readyClipsByProject.getOrPut(targetJobId) { HashSet() }.add(targetClip.id)
                    val out = latestTerminal.outputData
                    val detectedLang = out.getString(OnDeviceTranscriptionWorker.KEY_DETECTED_LANG)
                        ?.takeIf { it.isNotBlank() }
                    val langConf = out.getFloat(OnDeviceTranscriptionWorker.KEY_LANG_CONFIDENCE, -1f)
                        .takeIf { it >= 0f }
                    _transcriptionDiagnostics.value = TranscriptionDiagnostics(
                        speedRatio = out.getFloat(OnDeviceTranscriptionWorker.KEY_DIAG_SPEED_RATIO, 0f),
                        modelUsed = out.getString(OnDeviceTranscriptionWorker.KEY_DIAG_MODEL_USED).orEmpty(),
                        peakMemoryMb = out.getLong(OnDeviceTranscriptionWorker.KEY_DIAG_PEAK_MEM_MB, 0L),
                        wordCount = out.getInt(OnDeviceTranscriptionWorker.KEY_WORD_COUNT, 0),
                        detectedLanguageCode = detectedLang,
                        languageConfidence = langConf
                    )
                    val success = buildSuccessStateForJob(syncedJob)
                    _clipTranscriptionState.value = success
                    _transcriptionStatusMessage.value = if (success.wordCount == 0 && success.totalJobWords == 0) {
                        "No speech found"
                    } else {
                        "Captions ready: ${success.wordCount} words"
                    }
                    refreshClipTranscriptionStatuses(syncedJob)
                    seenTerminalOnDeviceWorkIds.add(latestTerminal.id)
                }
            } else if (latestTerminal.state == WorkInfo.State.FAILED &&
                !seenTerminalOnDeviceWorkIds.contains(latestTerminal.id) &&
                current.settings.captionSettings.mode == TranscriptionMode.ON_DEVICE_WHISPER &&
                targetClip.transcriptHash == null &&
                _clipTranscriptionState.value == ClipTranscriptionState.Idle
            ) {
                seenTerminalOnDeviceWorkIds.add(latestTerminal.id)
                val errMsg = latestTerminal.outputData.getString(OnDeviceTranscriptionWorker.KEY_ERROR_MESSAGE)
                    ?.takeIf { it.isNotBlank() }
                    ?: "On-device transcription failed"
                val failedModelId = latestTerminal.outputData.getString(OnDeviceTranscriptionWorker.KEY_FAILED_MODEL_ID)
                    ?.takeIf { it.isNotBlank() }
                val fallbackModelId = latestTerminal.outputData.getString(OnDeviceTranscriptionWorker.KEY_FALLBACK_MODEL_ID)
                    ?.takeIf { it.isNotBlank() }
                if (failedModelId != null) {
                    whisperModelManager.recordModelError(failedModelId, errMsg, canRetry = true)
                }
                if (fallbackModelId != null) {
                    val resolvedFallback = whisperModelManager.findModel(fallbackModelId).id
                    whisperModelManager.selectModel(resolvedFallback, persist = false)
                    if (current.settings.captionSettings.quality != resolvedFallback) {
                        jobRepository.updateJobAndPersistImmediately(
                            current.copy(
                                settings = current.settings.copy(
                                    captionSettings = current.settings.captionSettings.copy(quality = resolvedFallback)
                                )
                            )
                        )
                    }
                }
                _transcriptionStatusMessage.value = errMsg
                _clipTranscriptionState.value = ClipTranscriptionState.Error(
                    message = errMsg,
                    attemptedMode = TranscriptionMode.ON_DEVICE_WHISPER,
                    clipId = targetClip.id,
                    isMissingKey = false
                )
                failedClipsByProject.getOrPut(targetJobId) { HashSet() }.add(targetClip.id)
                refreshClipTranscriptionStatuses(current)
            }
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
                hasManualEdits = clip.hasManualTranscriptEdits,
                geminiAnalysis = clip.geminiAnalysis
            )
        )
        transcriptRedoByClip[clipId]?.clear()

        val updatedWords = transform(clip.words)
        val remappedAnalysis = TranscriptSuggestionRemapper.remap(
            oldAllWords = clip.words,
            newAllWords = updatedWords,
            oldAnalysis = clip.geminiAnalysis
        )
        val expectedHash = clip.transcriptHash ?: JobDependencyMap.computeTranscriptHash(job.sourceUri, clip, job.settings)
        val updatedClips = job.clips.map { c ->
            if (c.id == clipId) {
                c.copy(
                    words = updatedWords,
                    hasManualTranscriptEdits = markManual || c.hasManualTranscriptEdits,
                    geminiAnalysis = remappedAnalysis,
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

    fun updateWord(clipId: String, wordIndex: Int, updatedWord: Word) {
        if (updatedWord.text.isBlank()) return
        mutateClipWordsWithUndo(clipId) { words ->
            words.mapIndexed { idx, w ->
                if (idx == wordIndex) updatedWord else w
            }
        }
    }

    fun replaceAllWordOccurrences(clipId: String, targetWord: String, replacementText: String) {
        val cleanTarget = targetWord.trim()
        val cleanRepl = replacementText.trim()
        if (cleanTarget.isBlank() || cleanRepl.isBlank()) return
        mutateClipWordsWithUndo(clipId) { words ->
            words.map { w ->
                if (w.text.trim().equals(cleanTarget, ignoreCase = true)) w.copy(text = cleanRepl) else w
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
            val mergedStyle = when {
                w1.style?.isKey == true -> w1.style
                w2.style?.isKey == true -> w2.style
                else -> w1.style ?: w2.style
            }
            val mergedEmoji = w1.emoji?.takeIf { it.isNotBlank() } ?: w2.emoji
            val mergedSuggestedHighlight = w1.isSuggestedHighlight || w2.isSuggestedHighlight
            val mergedSuggestedEmoji = if (!w1.emoji.isNullOrBlank()) w1.isSuggestedEmoji else w2.isSuggestedEmoji
            val merged = w1.copy(
                text = "${w1.text.trim()} ${w2.text.trim()}".trim(),
                startMs = minOf(w1.startMs, w2.startMs),
                endMs = maxOf(w1.endMs, w2.endMs),
                style = mergedStyle,
                emoji = mergedEmoji,
                isSuggestedHighlight = mergedSuggestedHighlight,
                isSuggestedEmoji = mergedSuggestedEmoji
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

    /** Rule 21: Edits caption words as a sentence, preserving word timings if same count or proportional (min 120ms). */
    fun editClipWordsAsSentence(clipId: String, rawSentence: String) {
        if (rawSentence.trim().isBlank()) return
        mutateClipWordsWithUndo(clipId, markManual = true) { words ->
            val visible = words.filter { !it.outsideClip }
            val outside = words.filter { it.outsideClip }
            val rebuilt = CaptionCustomizationPresets.redistributeEditedWords(visible, rawSentence)
            (outside + rebuilt).sortedBy { it.startMs }
        }
    }

    fun retryGeminiAnalysis(clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetClip = (clipId?.let { id -> job.clips.find { it.id == id } })
            ?: job.clips.find { it.id == job.activeClipId }
            ?: job.clips.firstOrNull()
            ?: return
        launchGeminiAnalysisForClip(
            clipId = targetClip.id,
            expectedTranscriptHash = targetClip.transcriptHash,
            force = true
        )
    }

    private fun launchGeminiAnalysisForClip(
        clipId: String,
        expectedTranscriptHash: String?,
        force: Boolean = false,
        allowQuotaAutoRetry: Boolean = true,
        hooksOnly: Boolean = false,
        userInstruction: String? = null
    ) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val visibleWords = clip.words.filter { !it.outsideClip }
        if (visibleWords.isEmpty()) return

        // Single active request per clip: ignore repeated Regenerate clicks while running
        if (geminiAnalysisJobsByClip[clipId]?.isActive == true) {
            return
        }

        if (!force &&
            clip.geminiAnalysis.status == GeminiAnalysisStatus.READY &&
            clip.geminiAnalysis.analyzedTranscriptHash == expectedTranscriptHash &&
            clip.geminiAnalysis.hooksErrorMessage == null
        ) {
            return
        }

        fun failureAnalysis(
            status: GeminiAnalysisStatus,
            errorMessage: String?,
            retryAfterEpochMs: Long? = null
        ): GeminiClipAnalysis {
            val latestExisting = currentJob.value?.clips?.find { it.id == clipId }?.geminiAnalysis
                ?: clip.geminiAnalysis
            return if (hooksOnly) {
                latestExisting.copy(
                    status = status,
                    errorMessage = errorMessage,
                    analyzedTranscriptHash = expectedTranscriptHash,
                    retryAfterEpochMs = retryAfterEpochMs
                )
            } else {
                GeminiClipAnalysis(
                    status = status,
                    errorMessage = errorMessage,
                    analyzedTranscriptHash = expectedTranscriptHash,
                    retryAfterEpochMs = retryAfterEpochMs,
                    postTitle = latestExisting.postTitle,
                    postDescription = latestExisting.postDescription,
                    postHashtags = latestExisting.postHashtags,
                    postTextStatus = latestExisting.postTextStatus,
                    postTextErrorMessage = latestExisting.postTextErrorMessage
                )
            }
        }

        val apiKey = secureApiKeyStore.getGeminiApiKey().trim()
        if (apiKey.isEmpty()) {
            geminiQuotaWaitJobsByClip.remove(clipId)?.cancel()
            updateClipGeminiAnalysis(
                jobId = job.id,
                clipId = clipId,
                analysis = failureAnalysis(
                    status = GeminiAnalysisStatus.MISSING_KEY,
                    errorMessage = "Add your Gemini API key in Settings"
                )
            )
            return
        }

        if (visibleWords.size < GeminiClipAnalyzer.MIN_WORDS_FOR_SUGGESTIONS) {
            geminiQuotaWaitJobsByClip.remove(clipId)?.cancel()
            updateClipGeminiAnalysis(
                jobId = job.id,
                clipId = clipId,
                analysis = failureAnalysis(
                    status = GeminiAnalysisStatus.ERROR,
                    errorMessage = "Clip too short for suggestions"
                )
            )
            return
        }

        if (!networkMonitor.isOnline()) {
            geminiQuotaWaitJobsByClip.remove(clipId)?.cancel()
            updateClipGeminiAnalysis(
                jobId = job.id,
                clipId = clipId,
                analysis = failureAnalysis(
                    status = GeminiAnalysisStatus.ERROR,
                    errorMessage = "No internet"
                )
            )
            return
        }

        geminiQuotaWaitJobsByClip.remove(clipId)?.cancel()
        GeminiAnalysisWorker.cancelWork(getApplication(), job.id, clipId)

        val geminiGenId = (geminiAnalysisGenerationByClip[clipId] ?: 0L) + 1L
        geminiAnalysisGenerationByClip[clipId] = geminiGenId

        val remainingQuotaWaitMs = clip.geminiAnalysis.retryAfterEpochMs
            ?.let { (it - System.currentTimeMillis()).coerceAtMost(300_000L) }
            ?.takeIf { it > 0L }
            ?: 0L

        updateClipGeminiAnalysis(
            jobId = job.id,
            clipId = clipId,
            analysis = clip.geminiAnalysis.copy(
                status = GeminiAnalysisStatus.ANALYZING,
                errorMessage = null,
                hooksErrorMessage = null,
                analyzedTranscriptHash = expectedTranscriptHash
            )
        )

        val languageHint = clip.detectedLanguageCode ?: job.settings.captionSettings.languageCode
        val snapshotWords = clip.words
        geminiAnalysisJobsByClip[clipId] = viewModelScope.launch {
            try {
                if (remainingQuotaWaitMs > 0L) {
                    delay(remainingQuotaWaitMs)
                }
                when (val outcome = geminiClipAnalyzer.analyzeClipTranscript(snapshotWords, languageHint, apiKey, userInstruction, hooksOnly = hooksOnly)) {
                    is GeminiAnalysisOutcome.MissingKey -> {
                        if (geminiGenId == geminiAnalysisGenerationByClip[clipId]) {
                            updateClipGeminiAnalysis(
                                jobId = job.id,
                                clipId = clipId,
                                analysis = failureAnalysis(
                                    status = GeminiAnalysisStatus.MISSING_KEY,
                                    errorMessage = outcome.message
                                )
                            )
                        }
                    }
                    is GeminiAnalysisOutcome.Error -> {
                        val safeMsg = ApiKeyErrorFormatter.redactApiKeys(outcome.message, apiKey)
                        if (outcome.isInvalidKey || safeMsg.startsWith("Invalid key")) {
                            secureApiKeyStore.setGeminiTestResult(false, safeMsg)
                        }
                        val finalErrMsg = if (outcome.isOffline) "No internet" else safeMsg
                        val quotaRetryDelayMs = if (outcome.isQuotaExceeded &&
                            outcome.retryDelayMs != null &&
                            outcome.retryDelayMs > 0L
                        ) {
                            outcome.retryDelayMs
                        } else null
                        val retryAfterEpoch = quotaRetryDelayMs?.let { System.currentTimeMillis() + it }
                        if (geminiGenId == geminiAnalysisGenerationByClip[clipId]) {
                            updateClipGeminiAnalysis(
                                jobId = job.id,
                                clipId = clipId,
                                analysis = failureAnalysis(
                                    status = GeminiAnalysisStatus.ERROR,
                                    errorMessage = finalErrMsg,
                                    retryAfterEpochMs = retryAfterEpoch
                                )
                            )
                            if (allowQuotaAutoRetry && quotaRetryDelayMs != null) {
                                geminiQuotaWaitJobsByClip[clipId] = viewModelScope.launch {
                                    delay(quotaRetryDelayMs.coerceAtMost(300_000L))
                                    geminiQuotaWaitJobsByClip.remove(clipId)
                                    val curClip = currentJob.value?.clips?.find { it.id == clipId }
                                    if (curClip != null &&
                                        curClip.geminiAnalysis.status == GeminiAnalysisStatus.ERROR &&
                                        secureApiKeyStore.getGeminiApiKey().isNotBlank()
                                    ) {
                                        launchGeminiAnalysisForClip(
                                            clipId = clipId,
                                            expectedTranscriptHash = expectedTranscriptHash,
                                            force = true,
                                            allowQuotaAutoRetry = false,
                                            hooksOnly = hooksOnly,
                                            userInstruction = userInstruction
                                        )
                                    }
                                }
                            }
                        }
                    }
                    is GeminiAnalysisOutcome.Success -> {
                        if (geminiGenId == geminiAnalysisGenerationByClip[clipId]) {
                            if (hooksOnly) {
                                applyGeminiHooksOnlyToClip(
                                    jobId = job.id,
                                    clipId = clipId,
                                    expectedTranscriptHash = expectedTranscriptHash,
                                    result = outcome.result
                                )
                            } else {
                                applyGeminiSuccessToClip(
                                    jobId = job.id,
                                    clipId = clipId,
                                    expectedTranscriptHash = expectedTranscriptHash,
                                    result = outcome.result
                                )
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (geminiGenId == geminiAnalysisGenerationByClip[clipId]) {
                    val safeMsg = ApiKeyErrorFormatter.redactApiKeys(
                        e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Gemini analysis failed.",
                        apiKey
                    )
                    updateClipGeminiAnalysis(
                        jobId = job.id,
                        clipId = clipId,
                        analysis = failureAnalysis(
                            status = GeminiAnalysisStatus.ERROR,
                            errorMessage = if (!networkMonitor.isOnline()) "No internet" else safeMsg
                        )
                    )
                }
            } finally {
                if (geminiGenId == geminiAnalysisGenerationByClip[clipId]) {
                    geminiAnalysisJobsByClip.remove(clipId)
                }
            }
        }
    }

    private fun updateClipGeminiAnalysis(
        jobId: String,
        clipId: String,
        analysis: GeminiClipAnalysis
    ) {
        val latestJob = currentJob.value ?: return
        if (latestJob.id != jobId) return
        val updatedClips = latestJob.clips.map { clip ->
            if (clip.id == clipId) clip.copy(geminiAnalysis = analysis) else clip
        }
        jobRepository.updateJobAndPersistImmediately(latestJob.copy(clips = updatedClips))
    }

    private fun applyGeminiSuccessToClip(
        jobId: String,
        clipId: String,
        expectedTranscriptHash: String?,
        result: GeminiClipAnalysisResult
    ) {
        val latestJob = currentJob.value ?: return
        if (latestJob.id != jobId) return
        val targetClip = latestJob.clips.find { it.id == clipId } ?: return
        val mergedClip = GeminiAnalysisMerger.mergeSuccess(
            targetClip = targetClip,
            expectedTranscriptHash = expectedTranscriptHash,
            result = result
        )
        val updatedClips = latestJob.clips.map { c ->
            if (c.id == clipId) mergedClip else c
        }
        jobRepository.updateJobAndPersistImmediately(latestJob.copy(clips = updatedClips))
    }

    private fun applyGeminiHooksOnlyToClip(
        jobId: String,
        clipId: String,
        expectedTranscriptHash: String?,
        result: GeminiClipAnalysisResult
    ) {
        val latestJob = currentJob.value ?: return
        if (latestJob.id != jobId) return
        val targetClip = latestJob.clips.find { it.id == clipId } ?: return
        val hasExistingHighlightsOrEmojis = targetClip.geminiAnalysis.highlightWordIndices.isNotEmpty() ||
            targetClip.geminiAnalysis.emojis.isNotEmpty()
        val status = if (result.hooks.isEmpty() && !result.hooksErrorMessage.isNullOrBlank() && !hasExistingHighlightsOrEmojis) {
            GeminiAnalysisStatus.ERROR
        } else {
            GeminiAnalysisStatus.READY
        }
        val updatedAnalysis = targetClip.geminiAnalysis.copy(
            status = status,
            hooks = result.hooks,
            errorMessage = if (status == GeminiAnalysisStatus.ERROR) result.hooksErrorMessage else null,
            analyzedTranscriptHash = expectedTranscriptHash,
            hooksErrorMessage = result.hooksErrorMessage,
            retryAfterEpochMs = null
        )
        val updatedClips = latestJob.clips.map { c ->
            if (c.id == clipId) c.copy(geminiAnalysis = updatedAnalysis) else c
        }
        jobRepository.updateJobAndPersistImmediately(latestJob.copy(clips = updatedClips))
    }

    fun setEmojisEnabled(enabled: Boolean) {
        updateCaptionSettings { it.copy(emojisEnabled = enabled) }
    }

    fun toggleEmojisEnabled(enabled: Boolean) {
        setEmojisEnabled(enabled)
    }

    fun applyGeminiHook(clipId: String, hookText: String) {
        val clean = hookText.trim()
        if (clean.isEmpty()) return
        updateClipHookTitle(clipId) { it.copy(text = clean, enabled = true) }
    }

    fun keepWordHighlight(clipId: String, wordIndex: Int) {
        mutateClipWordsWithUndo(clipId, markManual = true) { words ->
            words.mapIndexed { idx, w ->
                if (idx == wordIndex) {
                    w.copy(
                        isSuggestedHighlight = false,
                        style = (w.style ?: WordStyle()).copy(isKey = true)
                    )
                } else w
            }
        }
    }

    fun setWordHighlight(clipId: String, wordIndex: Int, colorArgb: Long? = null) {
        mutateClipWordsWithUndo(clipId, markManual = true) { words ->
            words.mapIndexed { idx, w ->
                if (idx == wordIndex) {
                    val existing = w.style ?: WordStyle()
                    w.copy(
                        isSuggestedHighlight = false,
                        style = existing.copy(
                            isKey = true,
                            textColor = colorArgb
                        )
                    )
                } else w
            }
        }
    }

    fun removeWordHighlight(clipId: String, wordIndex: Int) {
        mutateClipWordsWithUndo(clipId, markManual = true) { words ->
            words.mapIndexed { idx, w ->
                if (idx == wordIndex) {
                    w.copy(
                        isSuggestedHighlight = false,
                        style = (w.style ?: WordStyle()).copy(isKey = false, textColor = null)
                    )
                } else w
            }
        }
    }

    fun keepWordEmoji(clipId: String, wordIndex: Int) {
        mutateClipWordsWithUndo(clipId, markManual = true) { words ->
            words.mapIndexed { idx, w ->
                if (idx == wordIndex && !w.emoji.isNullOrBlank()) {
                    w.copy(isSuggestedEmoji = false)
                } else w
            }
        }
    }

    private fun stripTrailingWordEmoji(text: String, emoji: String?): String {
        val cleanEmoji = emoji?.trim()?.takeIf { it.isNotEmpty() } ?: return text
        val trimmed = text.trimEnd()
        return if (trimmed.endsWith(cleanEmoji)) {
            val stripped = trimmed.removeSuffix(cleanEmoji).trimEnd()
            if (stripped.isNotEmpty()) stripped else text
        } else {
            text
        }
    }

    fun setWordEmoji(clipId: String, wordIndex: Int, emoji: String) {
        val cleanEmoji = emoji.trim()
        if (cleanEmoji.isEmpty()) {
            removeWordEmoji(clipId, wordIndex)
            return
        }
        mutateClipWordsWithUndo(clipId, markManual = true) { words ->
            words.mapIndexed { idx, w ->
                if (idx == wordIndex) {
                    val baseText = stripTrailingWordEmoji(w.text, w.emoji)
                    w.copy(
                        text = baseText,
                        emoji = cleanEmoji,
                        isSuggestedEmoji = false
                    )
                } else w
            }
        }
    }

    fun removeWordEmoji(clipId: String, wordIndex: Int) {
        mutateClipWordsWithUndo(clipId, markManual = true) { words ->
            words.mapIndexed { idx, w ->
                if (idx == wordIndex) {
                    val baseText = stripTrailingWordEmoji(w.text, w.emoji)
                    w.copy(
                        text = baseText,
                        emoji = null,
                        isSuggestedEmoji = false
                    )
                } else w
            }
        }
    }

    fun insertEmojiOnWord(clipId: String, wordIndex: Int = -1, emoji: String) {
        val cleanEmoji = emoji.trim()
        if (cleanEmoji.isEmpty()) return
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val visibleIndexed = clip.words.withIndex().filter { !it.value.outsideClip }
        if (visibleIndexed.isEmpty()) {
            addManualCaptionWords(clipId, cleanEmoji)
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
                    val base = stripTrailingWordEmoji(w.text, w.emoji).trimEnd()
                    val nextText = if (base.endsWith(cleanEmoji)) base else "$base $cleanEmoji"
                    w.copy(
                        text = nextText,
                        emoji = cleanEmoji,
                        isSuggestedEmoji = false
                    )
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
                hasManualEdits = targetClip.hasManualTranscriptEdits,
                geminiAnalysis = targetClip.geminiAnalysis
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
            val remappedAnalysis = TranscriptSuggestionRemapper.remap(
                oldAllWords = clip.words,
                newAllWords = correctedWords,
                oldAnalysis = clip.geminiAnalysis
            )
            val newHash = if (clip.transcriptHash != null) {
                JobDependencyMap.computeTranscriptHash(job.sourceUri, clip, newSettings)
            } else {
                null
            }
            clip.copy(
                words = correctedWords,
                hasManualTranscriptEdits = if (clip.id == clipId) true else clip.hasManualTranscriptEdits,
                geminiAnalysis = remappedAnalysis,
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
                hasManualEdits = clip.hasManualTranscriptEdits,
                geminiAnalysis = clip.geminiAnalysis
            )
        )

        val prev = undoStack.removeLast()
        val updatedClips = job.clips.map { c ->
            if (c.id == targetId) {
                c.copy(
                    words = prev.words,
                    hasManualTranscriptEdits = prev.hasManualEdits,
                    geminiAnalysis = prev.geminiAnalysis,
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
                hasManualEdits = clip.hasManualTranscriptEdits,
                geminiAnalysis = clip.geminiAnalysis
            )
        )

        val next = redoStack.removeLast()
        val updatedClips = job.clips.map { c ->
            if (c.id == targetId) {
                c.copy(
                    words = next.words,
                    hasManualTranscriptEdits = next.hasManualEdits,
                    geminiAnalysis = next.geminiAnalysis,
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
        val resolvedId = whisperModelManager.findModel(modelId).id
        whisperDownloadQueue.enqueue(resolvedId)
    }

    fun downloadAllOfflineModels() {
        whisperDownloadQueue.enqueueAllUndownloaded()
    }

    fun cancelWhisperModelDownload(modelId: String) {
        whisperDownloadQueue.cancelOrRemove(modelId)
    }

    fun retryWhisperModelDownload(modelId: String) {
        whisperDownloadQueue.retry(modelId)
    }

    fun deleteWhisperModel(modelId: String) {
        whisperDownloadQueue.deleteModel(modelId)
    }

    /**
     * Selects a Whisper model for the CURRENT project only (never changes the global default).
     */
    fun selectWhisperModel(modelId: String) {
        val resolvedId = whisperModelManager.findModel(modelId).id
        val job = currentJob.value
        val prevQuality = job?.settings?.captionSettings?.quality
        val changed = prevQuality != null && prevQuality != resolvedId
        if (changed) {
            cancelActiveTranscription(clearError = true)
        }
        whisperModelManager.selectModel(resolvedId, persist = false)
        if (job != null && changed) {
            updateCaptionSettings { it.copy(quality = resolvedId) }
        }
        val latest = currentJob.value
        if (latest != null && whisperModelManager.isModelDownloaded(resolvedId)) {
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
            val template = resolvedTemplate(job, activeClip)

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
        val resetGlobalLayout = resetLayoutScaleAndPan(job.settings.layout)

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
            val updatedLayout = clip.layoutOverride?.let { resetLayoutScaleAndPan(it) }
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

    fun toggleLayoutApplyToAllClips(applyToAll: Boolean) {
        val job = currentJob.value ?: return
        val targetClipId = _selectedLayoutClipId.value
            ?.takeIf { id -> job.clips.any { it.id == id } }
            ?: job.activeClipId.ifBlank { job.clips.firstOrNull()?.id.orEmpty() }
        val activeClip = job.clips.find { it.id == targetClipId }
        val currentEffective = activeClip?.layoutOverride ?: job.settings.layout
        val currentEffectiveColor = activeClip?.colorOverride ?: job.settings.colorAdjustments

        val updated = if (applyToAll) {
            job.copy(
                layoutApplyToAllClips = true,
                settings = job.settings.copy(
                    layout = currentEffective,
                    colorAdjustments = currentEffectiveColor
                ),
                clips = job.clips.map { it.copy(layoutOverride = null, colorOverride = null) }
            )
        } else {
            val updatedClips = job.clips.map { clip ->
                if (clip.id == targetClipId) {
                    clip.copy(
                        layoutOverride = clip.layoutOverride ?: currentEffective,
                        colorOverride = clip.colorOverride ?: currentEffectiveColor
                    )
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

    fun updateActiveColorAdjustments(
        throttlePreview: Boolean = false,
        transform: (ColorAdjustments) -> ColorAdjustments
    ) {
        try {
            val job = currentJob.value ?: return
            val targetClipId = _selectedLayoutClipId.value
                ?.takeIf { id -> job.clips.any { it.id == id } }
                ?: job.activeClipId.ifBlank { job.clips.firstOrNull()?.id.orEmpty() }
            val activeClip = job.clips.find { it.id == targetClipId } ?: job.clips.firstOrNull()
            val currentColor = if (job.layoutApplyToAllClips) {
                job.settings.colorAdjustments
            } else {
                activeClip?.colorOverride ?: job.settings.colorAdjustments
            }
            val rawNext = transform(currentColor)
            val nextColor = rawNext.copy(
                brightness = safeColorUnit(rawNext.brightness),
                contrast = safeColorUnit(rawNext.contrast),
                saturation = safeColorUnit(rawNext.saturation),
                warmth = safeColorUnit(rawNext.warmth),
                tint = safeColorUnit(rawNext.tint)
            )

            val updated = if (job.layoutApplyToAllClips || targetClipId.isBlank()) {
                job.copy(
                    settings = job.settings.copy(colorAdjustments = nextColor),
                    clips = job.clips.map {
                        if (it.colorOverride != null) {
                            it.copy(colorOverride = null, renderedSettingsHash = null)
                        } else {
                            it.copy(renderedSettingsHash = null)
                        }
                    }
                )
            } else {
                val updatedClips = job.clips.map { clip ->
                    if (clip.id == targetClipId) {
                        clip.copy(colorOverride = nextColor, renderedSettingsHash = null)
                    } else {
                        clip
                    }
                }
                job.copy(clips = updatedClips)
            }
            jobRepository.updateJob(updated)
            colorPreviewThrottleJob?.cancel()
            lastColorPreviewUpdateMs = SystemClock.elapsedRealtime()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            val msg = "Color update failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
            AppErrorReporter.report("MainViewModel.updateColor", e, msg, AppErrorSeverity.WARNING, showBanner = true)
            _layoutFallbackMessage.value = msg
        }
    }

    private fun safeColorUnit(value: Float): Float =
        if (value.isFinite()) value.coerceIn(-1f, 1f) else 0f

    fun flushColorAdjustmentsPreview() {
        colorPreviewThrottleJob?.cancel()
        lastColorPreviewUpdateMs = SystemClock.elapsedRealtime()
    }

    fun applyColorPreset(preset: ColorPreset) {
        updateActiveColorAdjustments(throttlePreview = false) { preset.adjustments }
    }

    fun setColorHoldToCompare(comparing: Boolean) {
        if (_isColorHoldToCompare.value == comparing) return
        _isColorHoldToCompare.value = comparing
        if (comparing) {
            colorPreviewThrottleJob?.cancel()
        }
    }

    fun resetActiveColorAdjustments() {
        updateActiveColorAdjustments(throttlePreview = false) { ColorAdjustments() }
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

    // --- Manual per-shot 9:16 Crop & Split actions (Prompts 14 & 15) ---

    private fun resolveActiveShotClip(job: Job): Clip? {
        val targetId = _selectedLayoutClipId.value
            ?.takeIf { id -> job.clips.any { it.id == id } }
            ?: job.activeClipId.ifBlank { job.clips.firstOrNull()?.id.orEmpty() }
        return job.clips.find { it.id == targetId } ?: job.clips.firstOrNull()
    }

    private fun updateActiveClipShotPlan(
        clipId: String? = null,
        transform: (ShotFramingPlan?, Long) -> ShotFramingPlan
    ) {
        val job = currentJob.value ?: return
        val clip = (clipId?.let { id -> job.clips.find { it.id == id } } ?: resolveActiveShotClip(job)) ?: return
        val clipDurMs = (clip.endMs - clip.startMs).coerceAtLeast(100L)
        val nextPlan = transform(clip.shotPlan, clipDurMs)
        val updatedClips = job.clips.map { c ->
            if (c.id == clip.id) c.copy(shotPlan = nextPlan, renderedSettingsHash = null) else c
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
        if (_selectedFramingShotId.value != null && nextPlan.shots.none { it.id == _selectedFramingShotId.value }) {
            _selectedFramingShotId.value = nextPlan.shots.firstOrNull()?.id
        }
    }

    fun selectFramingShot(shotId: String) {
        _selectedFramingShotId.value = shotId
    }

    fun clearShotCutDetectionError() {
        _shotCutDetectionError.value = null
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        val plan = clip.shotPlan ?: return
        if (plan.cutDetectionError != null) {
            updateActiveClipShotPlan(clip.id) { existing, _ ->
                (existing ?: plan).copy(cutDetectionError = null)
            }
        }
    }

    fun detectCameraCutsForActiveClip() {
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        if (job.sourceUri.isBlank()) {
            _shotCutDetectionError.value = "No source video loaded to detect camera cuts."
            return
        }
        shotCutDetectionJob?.cancel()
        _shotCutDetectionInProgress.value = true
        _shotCutDetectionProgress.value = 0f
        _shotCutDetectionError.value = null

        val sourceUri = job.sourceUri
        val clipId = clip.id
        val clipStartMs = clip.startMs
        val clipEndMs = clip.endMs
        val clipDurMs = (clipEndMs - clipStartMs).coerceAtLeast(100L)

        shotCutDetectionJob = viewModelScope.launch {
            try {
                val cuts = cameraCutDetector(sourceUri, clipStartMs, clipEndMs) { progress ->
                    _shotCutDetectionProgress.value = progress.coerceIn(0f, 1f)
                }
                updateActiveClipShotPlan(clipId) { existing, dur ->
                    ShotFramingMath.applyDetectedCuts(existing, cuts, dur)
                }
                val resolvedShots = currentJob.value?.clips?.find { it.id == clipId }?.shotPlan?.shots
                val curRelMs = (clipPlayer.currentPositionMs.value - clipStartMs).coerceIn(0L, clipDurMs)
                val matching = resolvedShots?.firstOrNull { curRelMs >= it.startMs && curRelMs < it.endMs }
                    ?: resolvedShots?.firstOrNull()
                _selectedFramingShotId.value = matching?.id
                _shotCutDetectionProgress.value = 1f
                _shotCutDetectionError.value = null
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                val msg = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Camera cut detection failed (${e.javaClass.simpleName})."
                _shotCutDetectionError.value = msg
                updateActiveClipShotPlan(clipId) { existing, dur ->
                    val base = existing ?: ShotFramingPlan(
                        shots = ShotFramingMath.resolvePlanForClip(null, dur)
                    )
                    base.copy(cutDetectionError = msg)
                }
                AppErrorReporter.report("MainViewModel.detectCameraCuts", e, msg, AppErrorSeverity.ERROR, showBanner = true)
            } finally {
                _shotCutDetectionInProgress.value = false
            }
        }
    }

    fun splitActiveShotAtCurrentTime(relMs: Long? = null) {
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        val clipDurMs = (clip.endMs - clip.startMs).coerceAtLeast(100L)
        val cutRelMs = (relMs ?: (clipPlayer.currentPositionMs.value - clip.startMs)).coerceIn(0L, clipDurMs)
        var createdShotId: String? = null
        updateActiveClipShotPlan(clip.id) { existing, dur ->
            val next = ShotFramingMath.splitShotAt(existing, cutRelMs, dur)
            if (next.cutDetectionError != null) {
                _shotCutDetectionError.value = next.cutDetectionError
            } else {
                _shotCutDetectionError.value = null
                createdShotId = next.shots.firstOrNull { cutRelMs >= it.startMs && cutRelMs < it.endMs }?.id
                    ?: next.shots.lastOrNull()?.id
            }
            next
        }
        createdShotId?.let { _selectedFramingShotId.value = it }
    }

    fun removeShotCut(shotId: String) {
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        updateActiveClipShotPlan(clip.id) { existing, dur ->
            val plan = existing ?: ShotFramingPlan(shots = ShotFramingMath.resolvePlanForClip(null, dur))
            ShotFramingMath.removeShotBoundary(plan, shotId, dur)
        }
    }

    fun updateShotCrop(shotId: String, crop: ShotCrop, relMs: Long) {
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        val srcW = job.sourceWidth.coerceAtLeast(1)
        val srcH = job.sourceHeight.coerceAtLeast(1)
        updateActiveClipShotPlan(clip.id) { existing, dur ->
            val shots = ShotFramingMath.resolvePlanForClip(existing, dur)
            val safeZoom = if (crop.zoom.isFinite()) crop.zoom.coerceIn(ShotFramingMath.MIN_ZOOM, ShotFramingMath.MAX_ZOOM) else ShotFramingMath.MIN_ZOOM
            val updatedShots = shots.map { shot ->
                if (shot.id != shotId) {
                    shot
                } else {
                    val nearby = ShotFramingMath.findNearbyMovePoint(shot, relMs)
                    val (cx, cy) = ShotFramingMath.clampCropCenter(crop.centerX, crop.centerY, safeZoom, srcW, srcH)
                    // Keep every existing move point clamped to the new shared zoom
                    val clampedMovePts = shot.movePoints.map { pt ->
                        val (pcx, pcy) = ShotFramingMath.clampCropCenter(pt.centerX, pt.centerY, safeZoom, srcW, srcH)
                        val isTarget = nearby != null && pt.id == nearby.id
                        if (isTarget) pt.copy(centerX = cx, centerY = cy) else pt.copy(centerX = pcx, centerY = pcy)
                    }
                    val (baseCx, baseCy) = if (nearby != null) {
                        ShotFramingMath.clampCropCenter(shot.crop.centerX, shot.crop.centerY, safeZoom, srcW, srcH)
                    } else {
                        cx to cy
                    }
                    shot.copy(
                        crop = ShotCrop(centerX = baseCx, centerY = baseCy, zoom = safeZoom),
                        movePoints = clampedMovePts
                    )
                }
            }
            (existing ?: ShotFramingPlan()).copy(shots = updatedShots, cutDetectionError = null)
        }
    }

    fun addMovePointAtCurrentTime(shotId: String, relMs: Long) {
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        val srcW = job.sourceWidth.coerceAtLeast(1)
        val srcH = job.sourceHeight.coerceAtLeast(1)
        updateActiveClipShotPlan(clip.id) { existing, dur ->
            val shots = ShotFramingMath.resolvePlanForClip(existing, dur)
            val updatedShots = shots.map { shot ->
                if (shot.id != shotId) {
                    shot
                } else {
                    val interpolated = ShotFramingMath.resolveInterpolatedCrop(shot, relMs)
                    ShotFramingMath.addOrUpdateMovePoint(
                        shot = shot,
                        timeMs = relMs,
                        centerX = interpolated.centerX,
                        centerY = interpolated.centerY,
                        srcW = srcW,
                        srcH = srcH
                    )
                }
            }
            (existing ?: ShotFramingPlan()).copy(shots = updatedShots, cutDetectionError = null)
        }
    }

    fun removeMovePoint(shotId: String, movePointId: String) {
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        updateActiveClipShotPlan(clip.id) { existing, dur ->
            val shots = ShotFramingMath.resolvePlanForClip(existing, dur)
            val updatedShots = shots.map { shot ->
                if (shot.id != shotId) shot else shot.copy(movePoints = shot.movePoints.filterNot { it.id == movePointId })
            }
            (existing ?: ShotFramingPlan()).copy(shots = updatedShots)
        }
    }

    fun copyCropFromShot(targetShotId: String, sourceShotId: String) {
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        updateActiveClipShotPlan(clip.id) { existing, dur ->
            val shots = ShotFramingMath.resolvePlanForClip(existing, dur)
            val srcShot = shots.find { it.id == sourceShotId } ?: return@updateActiveClipShotPlan (existing ?: ShotFramingPlan(shots = shots))
            val updatedShots = shots.map { shot ->
                if (shot.id == targetShotId) {
                    shot.copy(crop = srcShot.crop, movePoints = emptyList())
                } else {
                    shot
                }
            }
            (existing ?: ShotFramingPlan()).copy(shots = updatedShots, cutDetectionError = null)
        }
    }

    fun resetShotCrop(shotId: String) {
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        updateActiveClipShotPlan(clip.id) { existing, dur ->
            val shots = ShotFramingMath.resolvePlanForClip(existing, dur)
            val updatedShots = shots.map { shot ->
                if (shot.id == shotId) shot.copy(crop = ShotCrop(), movePoints = emptyList()) else shot
            }
            (existing ?: ShotFramingPlan()).copy(shots = updatedShots, cutDetectionError = null)
        }
    }

    fun setShotSplitMode(shotId: String, mode: ShotSplitMode) {
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        updateActiveClipShotPlan(clip.id) { existing, dur ->
            val shots = ShotFramingMath.resolvePlanForClip(existing, dur)
            val updatedShots = shots.map { shot ->
                if (shot.id != shotId) {
                    shot
                } else {
                    val cur = shot.split ?: ShotSplitConfig()
                    // Switching to OFF keeps shot.crop untouched so the shot's crop is restored immediately
                    shot.copy(split = cur.copy(mode = mode))
                }
            }
            (existing ?: ShotFramingPlan()).copy(shots = updatedShots, cutDetectionError = null)
        }
    }

    fun updateShotSplitHalf(shotId: String, isHalfA: Boolean, framing: SplitHalfFraming) {
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        updateActiveClipShotPlan(clip.id) { existing, dur ->
            val shots = ShotFramingMath.resolvePlanForClip(existing, dur)
            val safeZoom = if (framing.zoom.isFinite()) framing.zoom.coerceIn(ShotFramingMath.MIN_ZOOM, ShotFramingMath.MAX_ZOOM) else ShotFramingMath.MIN_ZOOM
            val safeFraming = SplitHalfFraming(
                centerX = if (framing.centerX.isFinite()) framing.centerX.coerceIn(0f, 1f) else 0.5f,
                centerY = if (framing.centerY.isFinite()) framing.centerY.coerceIn(0f, 1f) else 0.5f,
                zoom = safeZoom
            )
            val updatedShots = shots.map { shot ->
                if (shot.id != shotId) {
                    shot
                } else {
                    val cur = shot.split ?: ShotSplitConfig(mode = ShotSplitMode.TOP_BOTTOM)
                    shot.copy(split = if (isHalfA) cur.copy(halfA = safeFraming) else cur.copy(halfB = safeFraming))
                }
            }
            (existing ?: ShotFramingPlan()).copy(shots = updatedShots)
        }
    }

    fun swapShotSplitHalves(shotId: String) {
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        updateActiveClipShotPlan(clip.id) { existing, dur ->
            val shots = ShotFramingMath.resolvePlanForClip(existing, dur)
            val updatedShots = shots.map { shot ->
                if (shot.id != shotId) {
                    shot
                } else {
                    val cur = shot.split ?: ShotSplitConfig()
                    shot.copy(split = cur.copy(swapped = !cur.swapped))
                }
            }
            (existing ?: ShotFramingPlan()).copy(shots = updatedShots)
        }
    }

    fun resetShotSplit(shotId: String) {
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        updateActiveClipShotPlan(clip.id) { existing, dur ->
            val shots = ShotFramingMath.resolvePlanForClip(existing, dur)
            val updatedShots = shots.map { shot ->
                if (shot.id != shotId) {
                    shot
                } else {
                    val cur = shot.split ?: ShotSplitConfig()
                    shot.copy(
                        split = cur.copy(
                            halfA = SplitHalfFraming(),
                            halfB = SplitHalfFraming(),
                            swapped = false
                        )
                    )
                }
            }
            (existing ?: ShotFramingPlan()).copy(shots = updatedShots)
        }
    }

    fun setShotSplitSecondSource(shotId: String, mode: SplitSecondSourceMode, startMs: Long? = null) {
        val job = currentJob.value ?: return
        val clip = resolveActiveShotClip(job) ?: return
        val sourceDur = clipPlayer.durationMs.value.coerceAtLeast(job.sourceDurationMs).coerceAtLeast(clip.endMs)
        updateActiveClipShotPlan(clip.id) { existing, dur ->
            val shots = ShotFramingMath.resolvePlanForClip(existing, dur)
            val updatedShots = shots.map { shot ->
                if (shot.id != shotId) {
                    shot
                } else {
                    val cur = shot.split ?: ShotSplitConfig()
                    val nextStart = (startMs ?: cur.secondStartMs).coerceIn(0L, sourceDur.coerceAtLeast(0L))
                    shot.copy(split = cur.copy(secondSourceMode = mode, secondStartMs = nextStart))
                }
            }
            (existing ?: ShotFramingPlan()).copy(shots = updatedShots)
        }
    }

    fun syncSecondarySplitPreview(clip: Clip?, currentAbsPosMs: Long, isPlaying: Boolean) {
        val job = currentJob.value ?: return
        if (clip == null || !ShotFramingMath.hasAnyEnabledSplit(clip.shotPlan)) {
            clipPlayer.syncSecondaryPlayback(job.sourceUri, 0L, shouldPlay = false, active = false)
            return
        }
        val clipDurMs = (clip.endMs - clip.startMs).coerceAtLeast(100L)
        val sourceRelMs = (currentAbsPosMs - clip.startMs).coerceIn(0L, clipDurMs)
        val shot = ShotFramingMath.activeShotAt(clip.shotPlan, sourceRelMs, clipDurMs)
        val split = shot.split
        if (split == null || !split.isEnabled) {
            clipPlayer.syncSecondaryPlayback(job.sourceUri, 0L, shouldPlay = false, active = false)
            return
        }
        val sourceDur = clipPlayer.durationMs.value.coerceAtLeast(job.sourceDurationMs).coerceAtLeast(clip.endMs)
        val targetMs = ShotFramingMath.computeSecondaryTimestampMs(
            clipStartMs = clip.startMs,
            shot = shot,
            split = split,
            sourceRelMs = sourceRelMs,
            pauseCuts = clip.pauseCuts,
            sourceDurationMs = sourceDur
        )
        clipPlayer.syncSecondaryPlayback(
            sourceUri = job.sourceUri,
            targetMs = targetMs,
            shouldPlay = isPlaying,
            active = true
        )
    }

    private fun loadRecipesFromDisk(): List<Recipe> {
        return try {
            if (recipesFile.exists()) {
                val txt = recipesFile.readText()
                if (txt.isNotBlank()) recipesJson.decodeFromString(txt) else emptyList()
            } else emptyList()
        } catch (e: Exception) {
            AppErrorReporter.report("MainViewModel.loadRecipes", e, AppErrorSeverity.WARNING, showBanner = true)
            emptyList()
        }
    }

    private fun saveRecipesToDisk(list: List<Recipe>) {
        try {
            recipesFile.writeText(recipesJson.encodeToString(list))
        } catch (e: Exception) {
            AppErrorReporter.report("MainViewModel.saveRecipes", e, AppErrorSeverity.WARNING, showBanner = true)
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
            captionTemplateId = resolvedTemplateId(job, clip),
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

    private fun resolveActiveStyleClipId(job: Job): String? {
        return _selectedLayoutClipId.value
            ?.takeIf { id -> job.clips.any { it.id == id } }
            ?: job.activeClipId.takeIf { id -> job.clips.any { it.id == id } }
            ?: job.clips.firstOrNull()?.id
    }

    private fun applyVideoTemplateToJob(
        job: Job,
        template: VideoTemplate,
        targetClipId: String?,
        applyToAllClips: Boolean,
        persistImmediately: Boolean
    ): Job {
        val applyBackground = template.isGroupEnabled(VideoTemplateGroup.BACKGROUND) &&
            template.settings.background != null
        val resolvedBg = if (applyBackground) {
            val (bg, notice) = com.example.util.BackgroundStorageHelper.resolveBackground(
                getApplication(),
                template.settings.background!!
            )
            if (notice != null) {
                _paritySavedMessage.value = notice
            }
            bg
        } else {
            null
        }
        val updatedJob = VideoTemplateMapper.applyVideoTemplate(
            job = job,
            template = template,
            targetClipId = targetClipId,
            applyToAllClips = applyToAllClips,
            resolvedBackgroundOverride = resolvedBg
        )
        if (template.isGroupEnabled(VideoTemplateGroup.AUDIO) && template.settings.audio != null) {
            lastPauseSensitivity = VideoTemplateMapper.parsePauseSensitivity(template.settings.audio.pauseSensitivity)
        }
        if (template.isGroupEnabled(VideoTemplateGroup.EXPORT) && template.settings.export != null) {
            val modelId = template.settings.export.whisperModelQuality
            if (whisperModelManager.isModelDownloaded(modelId)) {
                whisperModelManager.selectModel(modelId, persist = false)
            }
        }
        if (persistImmediately) {
            jobRepository.updateJobAndPersistImmediately(updatedJob)
        } else {
            jobRepository.updateJob(updatedJob)
        }
        return updatedJob
    }

    fun saveCurrentClipAsVideoTemplate(name: String) {
        val job = currentJob.value ?: return
        try {
            val targetClipId = resolveActiveStyleClipId(job)
            val effectiveSensitivity = VideoTemplateMapper.parsePauseSensitivity(
                job.settings.pauseSensitivity.ifBlank { lastPauseSensitivity.name }
            )
            val result = videoTemplateRepository.saveFromJob(
                name = name,
                job = job,
                clipId = targetClipId,
                pauseSensitivity = effectiveSensitivity
            )
            result.onSuccess { saved ->
                _selectedVideoTemplateId.value = saved.id
                _paritySavedMessage.value = "Saved template: ${saved.name}"
            }.onFailure { err ->
                AppErrorReporter.report(
                    source = "MainViewModel.saveCurrentClipAsVideoTemplate",
                    throwable = err,
                    userMessage = "Could not save template.",
                    severity = AppErrorSeverity.ERROR,
                    showBanner = false
                )
                _paritySavedMessage.value = "Couldn't save template. Try again."
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "MainViewModel.saveCurrentClipAsVideoTemplate",
                throwable = t,
                userMessage = "Could not save template.",
                severity = AppErrorSeverity.ERROR,
                showBanner = false
            )
            _paritySavedMessage.value = "Couldn't save template. Try again."
        }
    }

    fun selectAndApplyVideoTemplate(
        templateId: String?,
        applyToAllClips: Boolean = true
    ) {
        try {
            if (templateId.isNullOrBlank()) {
                _selectedVideoTemplateId.value = null
                return
            }
            val template = videoTemplateRepository.getById(templateId) ?: run {
                _selectedVideoTemplateId.value = null
                return
            }
            _selectedVideoTemplateId.value = template.id
            val job = currentJob.value ?: return
            val targetClipId = resolveActiveStyleClipId(job)
            applyVideoTemplateToJob(
                job = job,
                template = template,
                targetClipId = targetClipId,
                applyToAllClips = applyToAllClips || job.isBatch || job.clips.size <= 1,
                persistImmediately = true
            )
            applyCurrentLayoutEffect()
            _paritySavedMessage.value = "Applied template: ${template.name}"
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "MainViewModel.selectAndApplyVideoTemplate",
                throwable = t,
                userMessage = "Could not apply template.",
                severity = AppErrorSeverity.ERROR,
                showBanner = false
            )
            _paritySavedMessage.value = "Couldn't apply template. Try again."
        }
    }

    fun renameVideoTemplate(templateId: String, newName: String) {
        val ok = videoTemplateRepository.rename(templateId, newName)
        if (!ok) {
            _paritySavedMessage.value = "Couldn't rename template."
        }
    }

    fun deleteVideoTemplate(templateId: String) {
        val ok = videoTemplateRepository.delete(templateId)
        if (ok) {
            if (_selectedVideoTemplateId.value == templateId) {
                _selectedVideoTemplateId.value = null
            }
            _paritySavedMessage.value = "Template deleted"
        } else {
            _paritySavedMessage.value = "Couldn't delete template."
        }
    }

    fun updateVideoTemplateFromCurrentClip(templateId: String) {
        val job = currentJob.value ?: run {
            _paritySavedMessage.value = "Open a clip first to update this template."
            return
        }
        val targetClipId = resolveActiveStyleClipId(job)
        val effectiveSensitivity = VideoTemplateMapper.parsePauseSensitivity(
            job.settings.pauseSensitivity.ifBlank { lastPauseSensitivity.name }
        )
        val ok = videoTemplateRepository.updateFromJob(
            id = templateId,
            job = job,
            clipId = targetClipId,
            pauseSensitivity = effectiveSensitivity
        )
        if (ok) {
            val tplName = videoTemplateRepository.getById(templateId)?.name ?: "template"
            _paritySavedMessage.value = "Updated $tplName"
        } else {
            _paritySavedMessage.value = "Couldn't update template."
        }
    }

    fun setVideoTemplateGroupEnabled(
        templateId: String,
        group: VideoTemplateGroup,
        enabled: Boolean
    ) {
        videoTemplateRepository.setGroupEnabled(templateId, group, enabled)
    }

    fun clearLayoutFallbackMessage() {
        _layoutFallbackMessage.value = null
        clipPlayer.clearVideoEffectsError()
    }

    private fun activeEffectClip(job: Job? = currentJob.value): Clip? {
        if (job == null) return null
        val clipId = _selectedLayoutClipId.value
            ?.takeIf { id -> job.clips.any { it.id == id } }
            ?: job.activeClipId.ifBlank { job.clips.firstOrNull()?.id.orEmpty() }
        return job.clips.find { it.id == clipId } ?: job.clips.firstOrNull()
    }

    private fun editedClipDurationSec(clip: Clip): Float {
        val editedMs = (clip.endMs - clip.startMs - clip.pauseCuts.sumOf { it.durationMs }).coerceAtLeast(100L)
        return editedMs / 1000f
    }

    private fun buildPreviewVideoEffects(
        @Suppress("UNUSED_PARAMETER") colorAdjustments: ColorAdjustments,
        @Suppress("UNUSED_PARAMETER") clip: Clip?
    ): List<androidx.media3.common.Effect> {
        // Color adjustments are applied via TextureView hardware layer ColorMatrixColorFilter,
        // and hook flashes are drawn via Compose overlay inside LayoutPreviewFrame.
        return emptyList()
    }

    private fun applyActiveColorPreviewOnly(colorAdjustments: ColorAdjustments) {
        val clip = activeEffectClip()
        val effects = buildPreviewVideoEffects(colorAdjustments, clip)
        clipPlayer.setVideoEffects(effects)
        val effectErr = clipPlayer.videoEffectsError.value
        if (effectErr != null) {
            _layoutFallbackMessage.value = effectErr
        } else {
            _layoutFallbackMessage.value = null
        }
    }

    fun applyCurrentLayoutEffect() {
        val job = currentJob.value ?: return
        val clipId = _selectedLayoutClipId.value ?: job.activeClipId
        val clip = job.clips.find { it.id == clipId } ?: job.clips.firstOrNull()
        try {
            val colorAdjustments = if (job.layoutApplyToAllClips) {
                job.settings.colorAdjustments
            } else {
                clip?.colorOverride ?: job.settings.colorAdjustments
            }
            applyActiveColorPreviewOnly(colorAdjustments)
            val audioSettings = clip?.audioOverride ?: job.settings.audioSettings
            clipPlayer.setAudioPreview(audioSettings.volumePct, audioSettings.muted)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            val msg = "Preview setup failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
            AppErrorReporter.report("MainViewModel", e, msg, AppErrorSeverity.WARNING, showBanner = true)
            _layoutFallbackMessage.value = msg
        }
    }

    fun toggleFpsCounter() {
        _showFpsCounter.value = !_showFpsCounter.value
    }

    fun setLayoutGestureHudActive(active: Boolean) {
        _layoutGestureHudActive.value = active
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
        if (enabled && job.clips.size > 1) {
            val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
            val baseTemplateId = BuiltInTemplates.getById(job.settings.captionSettings.templateId).id
            fun effectiveFor(clip: Clip): CaptionStyleOverrides {
                val raw = clip.captionStyleOverrides ?: job.captionStyleOverrides ?: job.settings.captionStyleOverrides
                return raw.copy(templateId = BuiltInTemplates.getById(raw.templateId ?: baseTemplateId).id)
            }
            val activeEffective = activeClip?.let(::effectiveFor)
                ?: (job.captionStyleOverrides ?: job.settings.captionStyleOverrides).copy(templateId = baseTemplateId)
            val hasDiffering = job.clips.any { clip ->
                clip.id != activeClip?.id && effectiveFor(clip) != activeEffective
            }
            if (hasDiffering) {
                _applyAllConfirmCount.value = job.clips.size
                return
            }
        }
        applyStudioApplyToAllImmediate(enabled)
    }

    private fun applyStudioApplyToAllImmediate(enabled: Boolean) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val effective = activeClip?.captionStyleOverrides ?: job.captionStyleOverrides ?: job.settings.captionStyleOverrides
        val resolvedEffTemplateId = BuiltInTemplates.getById(effective.templateId ?: job.settings.captionSettings.templateId).id
        val normalizedEffective = effective.copy(templateId = null)
        val resolvedBehavior = activeClip?.captionBehavior ?: job.settings.captionSettings.behavior
        val updated = if (enabled) {
            job.copy(
                studioApplyToAllClips = true,
                captionStyleOverrides = normalizedEffective,
                settings = job.settings.copy(
                    captionSettings = job.settings.captionSettings.copy(
                        templateId = resolvedEffTemplateId,
                        behavior = resolvedBehavior
                    ),
                    captionStyleOverrides = normalizedEffective
                ),
                clips = job.clips.map { it.copy(captionStyleOverrides = null, captionBehavior = null) }
            )
        } else {
            val targetId = activeClip?.id
            job.copy(
                studioApplyToAllClips = false,
                clips = job.clips.map { clip ->
                    if (clip.id == targetId) {
                        clip.copy(
                            captionStyleOverrides = clip.captionStyleOverrides ?: effective,
                            captionBehavior = clip.captionBehavior ?: job.settings.captionSettings.behavior
                        )
                    } else clip
                }
            )
        }
        jobRepository.updateJobAndPersistImmediately(updated)
    }

    private fun applyOverrideDelta(
        target: CaptionStyleOverrides,
        before: CaptionStyleOverrides,
        after: CaptionStyleOverrides
    ): CaptionStyleOverrides {
        var res = target
        if (after.templateId != before.templateId) res = res.copy(templateId = after.templateId)
        if (after.fontId != before.fontId) res = res.copy(fontId = after.fontId)
        if (after.fontWeight != before.fontWeight) res = res.copy(fontWeight = after.fontWeight)
        if (after.italic != before.italic) res = res.copy(italic = after.italic)
        if (after.sizeScale != before.sizeScale) res = res.copy(sizeScale = after.sizeScale)
        if (after.textCase != before.textCase) res = res.copy(textCase = after.textCase)
        if (after.letterSpacing != before.letterSpacing) res = res.copy(letterSpacing = after.letterSpacing)
        if (after.wordSpacing != before.wordSpacing) res = res.copy(wordSpacing = after.wordSpacing)
        if (after.lineSpacing != before.lineSpacing) res = res.copy(lineSpacing = after.lineSpacing)
        if (after.curveAmount != before.curveAmount) res = res.copy(curveAmount = after.curveAmount)
        if (after.textColor != before.textColor) res = res.copy(textColor = after.textColor)
        if (after.textGradientTop != before.textGradientTop) res = res.copy(textGradientTop = after.textGradientTop)
        if (after.textGradientBottom != before.textGradientBottom) res = res.copy(textGradientBottom = after.textGradientBottom)
        if (after.textOpacity != before.textOpacity) res = res.copy(textOpacity = after.textOpacity)
        if (after.highlightColor != before.highlightColor) res = res.copy(highlightColor = after.highlightColor)
        if (after.highlightGradientTop != before.highlightGradientTop) res = res.copy(highlightGradientTop = after.highlightGradientTop)
        if (after.highlightGradientBottom != before.highlightGradientBottom) res = res.copy(highlightGradientBottom = after.highlightGradientBottom)
        if (after.highlightTransition != before.highlightTransition) res = res.copy(highlightTransition = after.highlightTransition)
        if (after.activeWordStyle != before.activeWordStyle) res = res.copy(activeWordStyle = after.activeWordStyle)
        if (after.emphasisColor != before.emphasisColor) res = res.copy(emphasisColor = after.emphasisColor)
        if (after.outlineColor != before.outlineColor) res = res.copy(outlineColor = after.outlineColor)
        if (after.outlineWidth != before.outlineWidth) res = res.copy(outlineWidth = after.outlineWidth)
        if (after.outlineOpacity != before.outlineOpacity) res = res.copy(outlineOpacity = after.outlineOpacity)
        if (after.outlineOnly != before.outlineOnly) res = res.copy(outlineOnly = after.outlineOnly)
        if (after.shadow != before.shadow) res = res.copy(shadow = after.shadow)
        if (after.box != before.box) res = res.copy(box = after.box)
        if (after.bubbleId != before.bubbleId) res = res.copy(bubbleId = after.bubbleId)
        if (after.edgeSoftness != before.edgeSoftness) res = res.copy(edgeSoftness = after.edgeSoftness)
        if (after.glowEnabled != before.glowEnabled) res = res.copy(glowEnabled = after.glowEnabled)
        if (after.glowColor != before.glowColor) res = res.copy(glowColor = after.glowColor)
        if (after.glowStrength != before.glowStrength) res = res.copy(glowStrength = after.glowStrength)
        if (after.glowLinkedToText != before.glowLinkedToText) res = res.copy(glowLinkedToText = after.glowLinkedToText)
        if (after.underlineLinkedToText != before.underlineLinkedToText) res = res.copy(underlineLinkedToText = after.underlineLinkedToText)
        if (after.haloColor != before.haloColor) res = res.copy(haloColor = after.haloColor)
        if (after.stylePresetId != before.stylePresetId) res = res.copy(stylePresetId = after.stylePresetId)
        if (after.lookEffectId != before.lookEffectId) res = res.copy(lookEffectId = after.lookEffectId)
        if (after.lookEffectStrength != before.lookEffectStrength) res = res.copy(lookEffectStrength = after.lookEffectStrength)
        if (after.lookEffectEdited != before.lookEffectEdited) res = res.copy(lookEffectEdited = after.lookEffectEdited)
        if (after.motionEffectId != before.motionEffectId) res = res.copy(motionEffectId = after.motionEffectId)
        if (after.motionIntensity != before.motionIntensity) res = res.copy(motionIntensity = after.motionIntensity)
        if (after.entryAnimation != before.entryAnimation) res = res.copy(entryAnimation = after.entryAnimation)
        if (after.exitAnimation != before.exitAnimation) res = res.copy(exitAnimation = after.exitAnimation)
        if (after.wordReveal != before.wordReveal) res = res.copy(wordReveal = after.wordReveal)
        if (after.wordEntry != before.wordEntry) res = res.copy(wordEntry = after.wordEntry)
        if (after.animationSpeed != before.animationSpeed) res = res.copy(animationSpeed = after.animationSpeed)
        if (after.maxWordsPerGroup != before.maxWordsPerGroup) res = res.copy(maxWordsPerGroup = after.maxWordsPerGroup)
        if (after.positionX != before.positionX) res = res.copy(positionX = after.positionX)
        if (after.positionY != before.positionY) res = res.copy(positionY = after.positionY)
        if (after.syncMs != before.syncMs) res = res.copy(syncMs = after.syncMs)
        if (after.showPunctuation != before.showPunctuation) res = res.copy(showPunctuation = after.showPunctuation)
        if (after.removePunctuation != before.removePunctuation) res = res.copy(removePunctuation = after.removePunctuation)
        if (after.autoContrast != before.autoContrast) res = res.copy(autoContrast = after.autoContrast)
        return res
    }

    fun updateStudioOverrides(transform: (CaptionStyleOverrides) -> CaptionStyleOverrides) {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val currentOverrides = activeClip?.captionStyleOverrides
            ?: job.captionStyleOverrides
            ?: job.settings.captionStyleOverrides
        val newOverrides = transform(currentOverrides)

        val updatedJob = if (job.studioApplyToAllClips || activeClip == null) {
            val updatedTop = applyOverrideDelta(
                job.captionStyleOverrides ?: job.settings.captionStyleOverrides,
                currentOverrides,
                newOverrides
            )
            val updatedSettingsOv = applyOverrideDelta(
                job.settings.captionStyleOverrides,
                currentOverrides,
                newOverrides
            )
            val updatedClips = job.clips.map { clip ->
                val patchedOv = clip.captionStyleOverrides?.let {
                    applyOverrideDelta(it, currentOverrides, newOverrides)
                }
                clip.copy(captionStyleOverrides = patchedOv)
            }
            job.copy(
                captionStyleOverrides = updatedTop,
                settings = job.settings.copy(captionStyleOverrides = updatedSettingsOv),
                clips = updatedClips
            )
        } else {
            val updatedClips = job.clips.map {
                if (it.id == activeClip.id) it.copy(captionStyleOverrides = newOverrides) else it
            }
            job.copy(clips = updatedClips)
        }
        jobRepository.updateJob(updatedJob)
    }

    fun setBackgroundMode(mode: BackgroundMode) {
        updateStudioOverrides { o ->
            val prevBox = o.box ?: BoxOverride()
            if (mode == BackgroundMode.NONE) {
                o.copy(bubbleId = null, box = prevBox.copy(enabled = false, mode = BackgroundMode.NONE))
            } else {
                o.copy(bubbleId = null, box = prevBox.copy(enabled = true, mode = mode))
            }
        }
    }

    fun setBackgroundColorAndOpacity(color: Long? = null, opacity: Float? = null, mode: BackgroundMode? = null) {
        updateStudioOverrides { o ->
            val prevBox = o.box ?: BoxOverride()
            val resolvedMode = mode ?: prevBox.mode ?: BackgroundMode.ROUNDED_BOX
            o.copy(
                bubbleId = null,
                box = prevBox.copy(
                    enabled = resolvedMode != BackgroundMode.NONE,
                    mode = resolvedMode,
                    color = color ?: prevBox.color,
                    opacity = opacity?.coerceIn(0f, 1f) ?: prevBox.opacity
                )
            )
        }
    }

    fun setEdgeSoftness(softness: Float) {
        updateStudioOverrides { it.copy(edgeSoftness = softness.coerceIn(0f, 100f)) }
    }

    fun setGlowEnabled(enabled: Boolean) {
        updateStudioOverrides {
            it.copy(
                glowEnabled = enabled,
                lookEffectEdited = if (it.lookEffectId != null) true else it.lookEffectEdited
            )
        }
    }

    fun setGlowColor(color: Long) {
        updateStudioOverrides {
            it.copy(
                glowColor = color,
                glowEnabled = true,
                glowLinkedToText = false,
                lookEffectEdited = if (it.lookEffectId != null) true else it.lookEffectEdited
            )
        }
    }

    fun setGlowLinkedToText(linked: Boolean) {
        updateStudioOverrides {
            it.copy(
                glowLinkedToText = linked,
                glowColor = if (linked) null else it.glowColor,
                glowEnabled = if (linked) true else it.glowEnabled
            )
        }
    }

    fun setGlowStrength(strength: Float) {
        updateStudioOverrides {
            it.copy(
                glowStrength = strength.coerceIn(0f, 100f),
                glowEnabled = strength > 0f,
                lookEffectEdited = if (it.lookEffectId != null) true else it.lookEffectEdited
            )
        }
    }

    fun resetStudioToTemplate() {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val template = resolvedTemplate(job, activeClip)
        val activeVariant = job.settings.captionSettings.activeVariantId
        val defaultLookOverrides = BuiltInTemplates.variantLookDefaults(template, activeVariant)
        fun preserveBehaviorOverrides(lookBase: CaptionStyleOverrides, source: CaptionStyleOverrides?): CaptionStyleOverrides {
            if (source == null) return lookBase
            return lookBase.copy(
                highlightTransition = source.highlightTransition,
                motionEffectId = source.motionEffectId,
                motionIntensity = source.motionIntensity,
                entryAnimation = source.entryAnimation,
                exitAnimation = source.exitAnimation,
                wordReveal = source.wordReveal,
                wordEntry = source.wordEntry,
                animationSpeed = source.animationSpeed,
                maxWordsPerGroup = source.maxWordsPerGroup,
                positionX = source.positionX,
                positionY = source.positionY,
                syncMs = source.syncMs,
                lineSpacing = source.lineSpacing,
                showPunctuation = source.showPunctuation,
                removePunctuation = source.removePunctuation,
                templateMotionEnabled = source.templateMotionEnabled,
                templateMotionStrength = source.templateMotionStrength
            )
        }
        _captionCustomNotice.value = null
        val updatedJob = if (job.studioApplyToAllClips || activeClip == null) {
            val resetPair = (job.settings.captionSettings.templateVariants[template.id] ?: TemplateVariantPair(
                activeVariant = activeVariant,
                variantA = template.variantA,
                variantB = template.variantB
            )).let { pair ->
                if (activeVariant.equals("B", ignoreCase = true)) pair.copy(variantB = template.variantB)
                else pair.copy(variantA = template.variantA)
            }
            val preservedTop = preserveBehaviorOverrides(
                defaultLookOverrides,
                job.captionStyleOverrides ?: job.settings.captionStyleOverrides
            )
            val preservedSettingsOv = preserveBehaviorOverrides(
                defaultLookOverrides,
                job.settings.captionStyleOverrides
            )
            job.copy(
                captionStyleOverrides = preservedTop,
                settings = job.settings.copy(
                    captionSettings = job.settings.captionSettings.copy(
                        fontIdOverride = null,
                        sizeScale = 1.0f,
                        templateVariants = job.settings.captionSettings.templateVariants + (template.id to resetPair)
                    ),
                    captionStyleOverrides = preservedSettingsOv
                ),
                clips = job.clips.map { it.copy(captionStyleOverrides = null) }
            )
        } else {
            val keptTemplateId = activeClip.captionStyleOverrides?.templateId
            val preservedClipOv = preserveBehaviorOverrides(
                defaultLookOverrides.copy(templateId = keptTemplateId),
                activeClip.captionStyleOverrides
            )
            val updatedClips = job.clips.map {
                if (it.id == activeClip.id) {
                    it.copy(captionStyleOverrides = preservedClipOv)
                } else it
            }
            job.copy(clips = updatedClips)
        }
        jobRepository.updateJobAndPersistImmediately(updatedJob)
    }

    fun resetAllCaptionOverrides() {
        resetStudioToTemplate()
    }

    fun resolvedUserSavedTemplates(job: Job? = currentJob.value): List<UserSavedTemplate> {
        val target = job ?: return emptyList()
        if (target.userSavedTemplates.isNotEmpty()) return target.userSavedTemplates
        if (target.userSavedTemplatesJson.isEmpty()) return emptyList()
        return target.userSavedTemplatesJson.mapNotNull { raw ->
            runCatching { presetJson.decodeFromString<UserSavedTemplate>(raw) }.getOrNull()
        }
    }

    fun saveCurrentStyleAsPreset(name: String): UserSavedTemplate? {
        val job = currentJob.value ?: return null
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val activeOverrides = activeClip?.captionStyleOverrides
            ?: job.captionStyleOverrides
            ?: job.settings.captionStyleOverrides
        val template = resolvedTemplate(job, activeClip)
        val trimmedName = name.trim().ifBlank { "My ${template.name}" }
        val mergedOverrides = activeOverrides.copy(
            templateId = null,
            fontId = activeOverrides.fontId ?: job.settings.captionSettings.fontIdOverride,
            sizeScale = activeOverrides.sizeScale ?: job.settings.captionSettings.sizeScale
        )
        val preset = UserSavedTemplate(
            id = "preset_${UUID.randomUUID().toString().take(8)}",
            name = trimmedName,
            baseTemplateId = template.id,
            overrides = mergedOverrides
        )
        val nextList = listOf(preset) + resolvedUserSavedTemplates(job)
        val nextJson = nextList.mapNotNull { runCatching { presetJson.encodeToString(it) }.getOrNull() }
        jobRepository.updateJobAndPersistImmediately(
            job.copy(
                userSavedTemplates = nextList,
                userSavedTemplatesJson = nextJson
            )
        )
        return preset
    }

    fun applyUserPreset(presetId: String) {
        val job = currentJob.value ?: return
        val preset = resolvedUserSavedTemplates(job).find { it.id == presetId } ?: return
        val baseTemplate = BuiltInTemplates.getById(preset.baseTemplateId)
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull()
        val applyAll = job.studioApplyToAllClips || activeClip == null
        val updatedSettings = if (applyAll) {
            job.settings.copy(
                captionSettings = job.settings.captionSettings.copy(
                    templateId = baseTemplate.id,
                    fontIdOverride = preset.overrides.fontId
                ),
                captionStyleOverrides = preset.overrides.copy(templateId = null)
            )
        } else {
            job.settings
        }
        val updatedClips = if (applyAll) {
            job.clips.map { it.copy(captionStyleOverrides = null, renderedSettingsHash = null) }
        } else {
            job.clips.map { clip ->
                if (clip.id == activeClip?.id) {
                    clip.copy(
                        captionStyleOverrides = preset.overrides.copy(templateId = baseTemplate.id),
                        renderedSettingsHash = null
                    )
                } else clip
            }
        }
        jobRepository.updateJobAndPersistImmediately(
            job.copy(
                settings = updatedSettings,
                captionStyleOverrides = if (applyAll) preset.overrides.copy(templateId = null) else job.captionStyleOverrides,
                clips = updatedClips
            )
        )
    }

    fun renameUserPreset(presetId: String, newName: String) {
        val job = currentJob.value ?: return
        val trimmed = newName.trim()
        if (trimmed.isBlank()) return
        val nextList = resolvedUserSavedTemplates(job).map { preset ->
            if (preset.id == presetId) preset.copy(name = trimmed) else preset
        }
        val nextJson = nextList.mapNotNull { runCatching { presetJson.encodeToString(it) }.getOrNull() }
        jobRepository.updateJobAndPersistImmediately(
            job.copy(
                userSavedTemplates = nextList,
                userSavedTemplatesJson = nextJson
            )
        )
    }

    fun deleteUserPreset(presetId: String) {
        val job = currentJob.value ?: return
        val nextList = resolvedUserSavedTemplates(job).filterNot { it.id == presetId }
        val nextJson = nextList.mapNotNull { runCatching { presetJson.encodeToString(it) }.getOrNull() }
        jobRepository.updateJobAndPersistImmediately(
            job.copy(
                userSavedTemplates = nextList,
                userSavedTemplatesJson = nextJson
            )
        )
    }

    private val presetJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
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
        jobRepository.updateJobAndPersistImmediately(updated)

        val fcMomentId = updated.sourceFindClipsMomentId
        if (!fcMomentId.isNullOrBlank()) {
            val firstSuccessOut = updatedClips.firstOrNull { it.status == ClipStatus.DONE }
                ?.outputs?.firstOrNull { !it.fileDeleted }
            if (firstSuccessOut != null) {
                findClipsRepository.markCandidateExported(
                    jobId = updated.sourceFindClipsJobId,
                    momentId = fcMomentId,
                    exportedUri = firstSuccessOut.uriString,
                    exportedFilePath = firstSuccessOut.filePath
                )
            }
        }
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
        val clipDurSec = ((clip.endMs - clip.startMs).coerceAtLeast(100L) / 1000f)
        val updatedTitle = transform(clip.hookTitle).let { title ->
            val clampedStart = title.startSec.coerceIn(0f, clipDurSec)
            val maxDur = (clipDurSec - clampedStart).coerceAtLeast(0f)
            title.copy(
                positionX = title.positionX.coerceIn(0.10f, 0.90f),
                positionY = title.positionY.coerceIn(0.08f, 0.90f),
                sizeScale = title.sizeScale.coerceIn(0.5f, 2.0f),
                opacity = title.opacity.coerceIn(0.1f, 1.0f),
                boxCornerRadiusDp = title.boxCornerRadiusDp.coerceIn(0f, 40f),
                startSec = clampedStart,
                durationSec = title.durationSec?.coerceIn(0f, maxDur)
            )
        }
        val updatedClips = job.clips.map {
            if (it.id == clipId) it.copy(hookTitle = updatedTitle, renderedSettingsHash = null) else it
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
    }

    fun disableClipHookTitle(clipId: String) {
        updateClipHookTitle(clipId) { it.copy(enabled = false) }
    }

    fun addClipHookFlash(clipId: String, colorArgb: Long, startSec: Float): String? {
        return try {
            val job = currentJob.value ?: return null
            val clip = job.clips.find { it.id == clipId } ?: return null
            val clipDurSec = editedClipDurationSec(clip)
            val initDur = FLASH_DURATION_SEC.coerceAtMost(clipDurSec.coerceAtLeast(FLASH_MIN_DURATION_SEC))
                .coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
            val maxStart = (clipDurSec - initDur).coerceAtLeast(0f)
            val safeStart = if (startSec.isFinite()) startSec.coerceIn(0f, maxStart) else 0f
            val newFlash = HookFlash(
                startSec = safeStart,
                colorArgb = colorArgb or 0xFF000000L,
                intensity = FLASH_DEFAULT_INTENSITY,
                durationSec = initDur
            )
            val updatedFlashes = clip.hookFlashes + newFlash
            val updatedClips = job.clips.map {
                if (it.id == clipId) it.copy(hookFlashes = updatedFlashes, renderedSettingsHash = null) else it
            }
            jobRepository.updateJob(job.copy(clips = updatedClips))
            newFlash.id
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            val msg = "Add flash failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
            AppErrorReporter.report("MainViewModel.addClipHookFlash", e, msg, AppErrorSeverity.WARNING, showBanner = true)
            _layoutFallbackMessage.value = msg
            null
        }
    }

    fun moveClipHookFlash(clipId: String, flashId: String, newStartSec: Float, @Suppress("UNUSED_PARAMETER") throttlePreview: Boolean = true) {
        try {
            val job = currentJob.value ?: return
            val clip = job.clips.find { it.id == clipId } ?: return
            val clipDurSec = editedClipDurationSec(clip)
            val updatedFlashes = clip.hookFlashes.map { flash ->
                if (flash.id == flashId) {
                    val ownDur = if (flash.durationSec.isFinite()) {
                        flash.durationSec.coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
                    } else {
                        FLASH_DURATION_SEC
                    }
                    val maxStart = (clipDurSec - ownDur).coerceAtLeast(0f)
                    val safeStart = if (newStartSec.isFinite()) newStartSec.coerceIn(0f, maxStart) else 0f
                    flash.copy(startSec = safeStart)
                } else {
                    flash
                }
            }
            val updatedClips = job.clips.map {
                if (it.id == clipId) it.copy(hookFlashes = updatedFlashes, renderedSettingsHash = null) else it
            }
            jobRepository.updateJob(job.copy(clips = updatedClips))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            val msg = "Move flash failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
            AppErrorReporter.report("MainViewModel.moveClipHookFlash", e, msg, AppErrorSeverity.WARNING, showBanner = true)
            _layoutFallbackMessage.value = msg
        }
    }

    fun updateClipHookFlashIntensity(
        clipId: String,
        flashId: String,
        intensity: Float,
        @Suppress("UNUSED_PARAMETER") throttlePreview: Boolean = true
    ) {
        try {
            val job = currentJob.value ?: return
            val clip = job.clips.find { it.id == clipId } ?: return
            val safeIntensity = if (intensity.isFinite()) {
                intensity.coerceIn(FLASH_MIN_INTENSITY, FLASH_MAX_INTENSITY)
            } else {
                FLASH_DEFAULT_INTENSITY
            }
            val updatedFlashes = clip.hookFlashes.map { flash ->
                if (flash.id == flashId) flash.copy(intensity = safeIntensity) else flash
            }
            val updatedClips = job.clips.map {
                if (it.id == clipId) it.copy(hookFlashes = updatedFlashes, renderedSettingsHash = null) else it
            }
            jobRepository.updateJob(job.copy(clips = updatedClips))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            val msg = "Flash opacity update failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
            AppErrorReporter.report("MainViewModel.updateClipHookFlashIntensity", e, msg, AppErrorSeverity.WARNING, showBanner = true)
            _layoutFallbackMessage.value = msg
        }
    }

    fun updateClipHookFlashColor(
        clipId: String,
        flashId: String,
        colorArgb: Long
    ) {
        try {
            val job = currentJob.value ?: return
            val clip = job.clips.find { it.id == clipId } ?: return
            val opaqueColor = colorArgb or 0xFF000000L
            val updatedFlashes = clip.hookFlashes.map { flash ->
                if (flash.id == flashId) flash.copy(colorArgb = opaqueColor) else flash
            }
            val updatedClips = job.clips.map {
                if (it.id == clipId) it.copy(hookFlashes = updatedFlashes, renderedSettingsHash = null) else it
            }
            jobRepository.updateJob(job.copy(clips = updatedClips))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            val msg = "Flash color update failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
            AppErrorReporter.report("MainViewModel.updateClipHookFlashColor", e, msg, AppErrorSeverity.WARNING, showBanner = true)
            _layoutFallbackMessage.value = msg
        }
    }

    fun updateClipHookFlashDuration(
        clipId: String,
        flashId: String,
        durationSec: Float,
        @Suppress("UNUSED_PARAMETER") throttlePreview: Boolean = true
    ) {
        try {
            val job = currentJob.value ?: return
            val clip = job.clips.find { it.id == clipId } ?: return
            val clipDurSec = editedClipDurationSec(clip)
            val updatedFlashes = clip.hookFlashes.map { flash ->
                if (flash.id == flashId) {
                    val safeStart = if (flash.startSec.isFinite()) flash.startSec.coerceAtLeast(0f) else 0f
                    val maxAllowedDur = (clipDurSec - safeStart).coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
                    val safeDur = if (durationSec.isFinite()) {
                        durationSec.coerceIn(FLASH_MIN_DURATION_SEC, maxAllowedDur)
                    } else {
                        FLASH_DURATION_SEC.coerceIn(FLASH_MIN_DURATION_SEC, maxAllowedDur)
                    }
                    flash.copy(durationSec = safeDur)
                } else {
                    flash
                }
            }
            val updatedClips = job.clips.map {
                if (it.id == clipId) it.copy(hookFlashes = updatedFlashes, renderedSettingsHash = null) else it
            }
            jobRepository.updateJob(job.copy(clips = updatedClips))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            val msg = "Flash duration update failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
            AppErrorReporter.report("MainViewModel.updateClipHookFlashDuration", e, msg, AppErrorSeverity.WARNING, showBanner = true)
            _layoutFallbackMessage.value = msg
        }
    }

    fun removeClipHookFlash(clipId: String, flashId: String) {
        try {
            val job = currentJob.value ?: return
            val clip = job.clips.find { it.id == clipId } ?: return
            val updatedFlashes = clip.hookFlashes.filterNot { it.id == flashId }
            val updatedClips = job.clips.map {
                if (it.id == clipId) it.copy(hookFlashes = updatedFlashes, renderedSettingsHash = null) else it
            }
            jobRepository.updateJob(job.copy(clips = updatedClips))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            val msg = "Delete flash failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
            AppErrorReporter.report("MainViewModel.removeClipHookFlash", e, msg, AppErrorSeverity.WARNING, showBanner = true)
            _layoutFallbackMessage.value = msg
        }
    }

    fun regenerateGeminiHooks(clipId: String? = null, userInstruction: String? = null) {
        val job = currentJob.value ?: return
        val targetClip = (clipId?.let { id -> job.clips.find { it.id == id } })
            ?: job.clips.find { it.id == job.activeClipId }
            ?: job.clips.firstOrNull()
            ?: return
        launchGeminiAnalysisForClip(
            clipId = targetClip.id,
            expectedTranscriptHash = targetClip.transcriptHash,
            force = true,
            hooksOnly = true,
            userInstruction = userInstruction
        )
    }

    fun generatePostTextForClip(clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetClip = (clipId?.let { id -> job.clips.find { it.id == id } })
            ?: job.clips.find { it.id == job.activeClipId }
            ?: job.clips.firstOrNull()
            ?: return
        val targetClipId = targetClip.id
        val visibleWords = targetClip.words.filter { !it.outsideClip && it.text.isNotBlank() }
        if (visibleWords.isEmpty()) return
        if (postTextJobsByClip[targetClipId]?.isActive == true) return

        fun updatePostTextAnalysis(transform: (GeminiClipAnalysis) -> GeminiClipAnalysis) {
            val latestJob = currentJob.value ?: return
            if (latestJob.id != job.id) return
            val updatedClips = latestJob.clips.map { c ->
                if (c.id == targetClipId) {
                    c.copy(geminiAnalysis = transform(c.geminiAnalysis))
                } else c
            }
            jobRepository.updateJobAndPersistImmediately(latestJob.copy(clips = updatedClips))
        }

        val apiKey = secureApiKeyStore.getGeminiApiKey().trim()
        if (apiKey.isEmpty()) {
            postTextQuotaWaitJobsByClip.remove(targetClipId)?.cancel()
            updatePostTextAnalysis {
                it.copy(
                    postTextStatus = GeminiAnalysisStatus.MISSING_KEY,
                    postTextErrorMessage = "Add your Gemini API key in Settings"
                )
            }
            return
        }

        if (!networkMonitor.isOnline()) {
            postTextQuotaWaitJobsByClip.remove(targetClipId)?.cancel()
            updatePostTextAnalysis {
                it.copy(
                    postTextStatus = GeminiAnalysisStatus.ERROR,
                    postTextErrorMessage = "No internet"
                )
            }
            return
        }

        postTextQuotaWaitJobsByClip.remove(targetClipId)?.cancel()
        val genId = (postTextGenerationByClip[targetClipId] ?: 0L) + 1L
        postTextGenerationByClip[targetClipId] = genId

        updatePostTextAnalysis {
            it.copy(
                postTextStatus = GeminiAnalysisStatus.ANALYZING,
                postTextErrorMessage = null
            )
        }

        val snapshotWords = targetClip.words
        postTextJobsByClip[targetClipId] = viewModelScope.launch {
            try {
                when (val outcome = geminiClipAnalyzer.generatePostText(snapshotWords, apiKey)) {
                    is PostTextOutcome.MissingKey -> {
                        if (genId == postTextGenerationByClip[targetClipId]) {
                            updatePostTextAnalysis {
                                it.copy(
                                    postTextStatus = GeminiAnalysisStatus.MISSING_KEY,
                                    postTextErrorMessage = outcome.message
                                )
                            }
                        }
                    }
                    is PostTextOutcome.Error -> {
                        val safeMsg = ApiKeyErrorFormatter.redactApiKeys(outcome.message, apiKey)
                        if (outcome.isInvalidKey || safeMsg.startsWith("Invalid key")) {
                            secureApiKeyStore.setGeminiTestResult(false, safeMsg)
                        }
                        val finalErrMsg = if (outcome.isOffline) "No internet" else safeMsg
                        if (genId == postTextGenerationByClip[targetClipId]) {
                            updatePostTextAnalysis {
                                it.copy(
                                    postTextStatus = GeminiAnalysisStatus.ERROR,
                                    postTextErrorMessage = finalErrMsg
                                )
                            }
                        }
                    }
                    is PostTextOutcome.Success -> {
                        if (genId == postTextGenerationByClip[targetClipId]) {
                            updatePostTextAnalysis {
                                it.copy(
                                    postTitle = outcome.result.title,
                                    postDescription = outcome.result.description,
                                    postHashtags = outcome.result.hashtags,
                                    postTextStatus = GeminiAnalysisStatus.READY,
                                    postTextErrorMessage = null
                                )
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (genId == postTextGenerationByClip[targetClipId]) {
                    val safeMsg = ApiKeyErrorFormatter.redactApiKeys(
                        e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Post text generation failed.",
                        apiKey
                    )
                    updatePostTextAnalysis {
                        it.copy(
                            postTextStatus = GeminiAnalysisStatus.ERROR,
                            postTextErrorMessage = if (!networkMonitor.isOnline()) "No internet" else safeMsg
                        )
                    }
                }
            } finally {
                if (genId == postTextGenerationByClip[targetClipId]) {
                    postTextJobsByClip.remove(targetClipId)
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // TIGHTEN PAUSES (CAPTIONS TRAY + REVIEW CUTS, APPLY, SYNC & UNDO)
    // -------------------------------------------------------------------------

    private fun PauseSensitivity.toPauseRemovalOption(): PauseRemovalOption = when (this) {
        PauseSensitivity.GENTLE -> PauseRemovalOption.GENTLE
        PauseSensitivity.BALANCED -> PauseRemovalOption.BALANCED
        PauseSensitivity.TIGHT -> PauseRemovalOption.TIGHT
    }

    private fun clearAllPauseState() {
        pauseAnalysisJob?.cancel()
        pauseAnalysisJob = null
        _tightenPausesState.value = TightenPausesUiState.Hidden
        pauseCutUndoByClip.clear()
        cachedPauseAudioAnalysisByClip.clear()
        restoredPauseStartsByClip.clear()
        appliedPauseOptionByClip.clear()
        _canUndoPauseCuts.value = false
        _lastAppliedPauseCutCount.value = 0
        _removePausesTrayState.value = RemovePausesTrayUiState()
    }

    private fun resolvePauseRemovalOptionForClip(clip: Clip, job: Job?): PauseRemovalOption {
        appliedPauseOptionByClip[clip.id]?.let { return it }
        if (clip.pauseCuts.isEmpty()) return PauseRemovalOption.OFF
        val sens = job?.settings?.pauseSensitivity?.let { VideoTemplateMapper.parsePauseSensitivity(it) }
            ?: lastPauseSensitivity
        return sens.toPauseRemovalOption()
    }

    private fun refreshPauseUndoFlags(clip: Clip? = null, forceClearAnalyzing: Boolean = false) {
        val job = currentJob.value
        val targetClip = clip ?: job?.let {
            it.clips.find { c -> c.id == it.activeClipId } ?: it.clips.firstOrNull()
        }
        val canUndo = targetClip != null && !pauseCutUndoByClip[targetClip.id].isNullOrEmpty()
        _canUndoPauseCuts.value = canUndo
        _lastAppliedPauseCutCount.value = targetClip?.pauseCuts?.size ?: 0
        if (targetClip != null) {
            val curTray = _removePausesTrayState.value
            if (forceClearAnalyzing || !(curTray.clipId == targetClip.id && curTray.isAnalyzing)) {
                _removePausesTrayState.value = RemovePausesTrayUiState(
                    clipId = targetClip.id,
                    selectedOption = resolvePauseRemovalOptionForClip(targetClip, job),
                    isAnalyzing = false,
                    cutCount = targetClip.pauseCuts.size,
                    removedMs = targetClip.pauseCuts.sumOf { it.durationMs },
                    errorMessage = null
                )
            }
        } else {
            _removePausesTrayState.value = RemovePausesTrayUiState()
        }
    }

    private fun syncPlayerPauseSkipsForActiveClip() {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return
        if (_currentStep.value == WizardStep.CUT || _currentStep.value == WizardStep.IMPORT) {
            clipPlayer.setPauseCutSkips(emptyList())
        } else {
            clipPlayer.setPauseCutSkips(
                activeClip.pauseCuts.map { c -> (activeClip.startMs + c.startMs)..(activeClip.startMs + c.endMs) }
            )
        }
    }

    fun syncRemovePausesTrayForClip(clipId: String? = null) {
        val job = currentJob.value
        val targetClip = (clipId?.let { id -> job?.clips?.find { it.id == id } })
            ?: job?.clips?.find { it.id == job.activeClipId }
            ?: job?.clips?.firstOrNull()
        refreshPauseUndoFlags(targetClip)
    }

    fun selectPauseRemovalOption(clipId: String? = null, option: PauseRemovalOption) {
        val job = currentJob.value ?: return
        val targetClip = (clipId?.let { id -> job.clips.find { it.id == id } })
            ?: job.clips.find { it.id == job.activeClipId }
            ?: job.clips.firstOrNull()
            ?: return
        if (targetClip.words.none { !it.outsideClip }) return

        pauseAnalysisJob?.cancel()
        pauseAnalysisJob = null

        if (option == PauseRemovalOption.OFF) {
            if (targetClip.pauseCuts.isNotEmpty() || resolvePauseRemovalOptionForClip(targetClip, job) != PauseRemovalOption.OFF) {
                applyPauseCutsToClip(
                    job = job,
                    targetClip = targetClip,
                    newCuts = emptyList(),
                    nextOption = PauseRemovalOption.OFF,
                    statusMessage = "Pause cuts turned off"
                )
            } else {
                appliedPauseOptionByClip[targetClip.id] = PauseRemovalOption.OFF
                refreshPauseUndoFlags(targetClip)
            }
            return
        }

        val sensitivity = option.sensitivity ?: PauseSensitivity.BALANCED
        lastPauseSensitivity = sensitivity
        val cacheKey = "${job.sourceUri}|${targetClip.startMs}|${targetClip.endMs}"
        val cached = cachedPauseAudioAnalysisByClip[targetClip.id]
            ?.takeIf { it.first == cacheKey }
            ?.second

        if (cached != null) {
            applyDetectedPausesForOption(job, targetClip, cached, option)
            return
        }

        _removePausesTrayState.value = RemovePausesTrayUiState(
            clipId = targetClip.id,
            selectedOption = option,
            isAnalyzing = true,
            cutCount = targetClip.pauseCuts.size,
            removedMs = targetClip.pauseCuts.sumOf { it.durationMs },
            errorMessage = null
        )
        pauseAnalysisJob = viewModelScope.launch {
            try {
                val analysis = pauseAudioAnalyzer(
                    job.sourceUri,
                    targetClip.startMs,
                    targetClip.endMs
                ) {}
                cachedPauseAudioAnalysisByClip[targetClip.id] = cacheKey to analysis
                val latestJob = currentJob.value ?: return@launch
                val latestClip = latestJob.clips.find { it.id == targetClip.id } ?: return@launch
                applyDetectedPausesForOption(latestJob, latestClip, analysis, option)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val msg = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Could not analyze pauses in this clip."
                AppErrorReporter.report("MainViewModel.selectPauseRemovalOption", e, msg, AppErrorSeverity.ERROR, showBanner = true)
                val latestJob = currentJob.value
                val latestClip = latestJob?.clips?.find { it.id == targetClip.id } ?: targetClip
                _removePausesTrayState.value = RemovePausesTrayUiState(
                    clipId = latestClip.id,
                    selectedOption = resolvePauseRemovalOptionForClip(latestClip, latestJob),
                    isAnalyzing = false,
                    cutCount = latestClip.pauseCuts.size,
                    removedMs = latestClip.pauseCuts.sumOf { it.durationMs },
                    errorMessage = msg
                )
            }
        }
    }

    fun retryPauseRemovalAnalysis(clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetClip = (clipId?.let { id -> job.clips.find { it.id == id } })
            ?: job.clips.find { it.id == job.activeClipId }
            ?: job.clips.firstOrNull()
            ?: return
        cachedPauseAudioAnalysisByClip.remove(targetClip.id)
        val option = _removePausesTrayState.value.selectedOption
            .takeIf { it != PauseRemovalOption.OFF }
            ?: lastPauseSensitivity.toPauseRemovalOption()
        selectPauseRemovalOption(targetClip.id, option)
    }

    private fun applyDetectedPausesForOption(
        job: Job,
        clip: Clip,
        analysis: AudioRmsAnalysis,
        option: PauseRemovalOption
    ) {
        val sensitivity = option.sensitivity ?: PauseSensitivity.BALANCED
        val restoredSet = restoredPauseStartsByClip[clip.id] ?: emptySet()
        // Always detect against unshifted words in original clip time so changing levels never stacks cuts.
        val originalWords = PauseDetector.unshiftWordsFromPauseCuts(clip.words, clip.pauseCuts)
        val detected = PauseDetector.detectPauses(
            analysis = analysis,
            words = originalWords,
            minPauseMs = sensitivity.minPauseMs
        )
        val activeCuts = detected
            .filterNot { pause -> restoredSet.any { prevStart -> kotlin.math.abs(prevStart - pause.cutStartMs) <= 250L } }
            .map { pause -> PauseCutEdit(id = pause.id, startMs = pause.cutStartMs, endMs = pause.cutEndMs) }
        val statusMsg = if (activeCuts.isEmpty()) {
            "No long pauses found"
        } else {
            "${activeCuts.size} pause cut${if (activeCuts.size == 1) "" else "s"} applied"
        }
        applyPauseCutsToClip(
            job = job,
            targetClip = clip,
            newCuts = activeCuts,
            nextOption = option,
            statusMessage = statusMsg
        )
    }

    private fun applyPauseCutsToClip(
        job: Job,
        targetClip: Clip,
        newCuts: List<PauseCutEdit>,
        nextOption: PauseRemovalOption,
        statusMessage: String
    ) {
        val normalizedNew = PauseDetector.normalizeCuts(newCuts)
        val normalizedOld = PauseDetector.normalizeCuts(targetClip.pauseCuts)
        val prevOption = resolvePauseRemovalOptionForClip(targetClip, job)

        if (normalizedNew != normalizedOld || prevOption != nextOption) {
            val undoStack = pauseCutUndoByClip.getOrPut(targetClip.id) { ArrayDeque() }
            if (undoStack.size >= 20) undoStack.removeFirst()
            undoStack.addLast(
                PauseCutUndoSnapshot(
                    words = targetClip.words,
                    pauseCuts = targetClip.pauseCuts,
                    hasManualEdits = targetClip.hasManualTranscriptEdits,
                    geminiAnalysis = targetClip.geminiAnalysis,
                    hookFlashes = targetClip.hookFlashes,
                    textCards = targetClip.textCards,
                    hookTitle = targetClip.hookTitle,
                    appliedOption = prevOption,
                    restoredPauseStarts = restoredPauseStartsByClip[targetClip.id]?.toSet() ?: emptySet()
                )
            )
        }

        val originalWords = PauseDetector.unshiftWordsFromPauseCuts(targetClip.words, normalizedOld)
        val shiftedWords = PauseDetector.shiftWordsForPauseCuts(originalWords, normalizedNew)
        val rawClipDurMs = (targetClip.endMs - targetClip.startMs).coerceAtLeast(200L)
        val newEditedDurMs = (rawClipDurMs - normalizedNew.sumOf { it.durationMs }).coerceAtLeast(200L)
        val newEditedDurSec = newEditedDurMs / 1000f

        val shiftedFlashes = PauseDetector.shiftFlashesForPauseCuts(
            flashes = targetClip.hookFlashes,
            oldCuts = normalizedOld,
            newCuts = normalizedNew,
            editedDurationSec = newEditedDurSec
        )
        val shiftedHookTitle = PauseDetector.shiftHookTitleForPauseCuts(
            hookTitle = targetClip.hookTitle,
            oldCuts = normalizedOld,
            newCuts = normalizedNew,
            editedDurationSec = newEditedDurSec
        )
        val shiftedTextCards = PauseDetector.shiftTextCardsForPauseCuts(
            cards = targetClip.textCards,
            oldCuts = normalizedOld,
            newCuts = normalizedNew,
            editedDurationMs = newEditedDurMs
        )
        val remappedAnalysis = TranscriptSuggestionRemapper.remap(
            oldAllWords = targetClip.words,
            newAllWords = shiftedWords,
            oldAnalysis = targetClip.geminiAnalysis
        )

        val nextSettings = nextOption.sensitivity?.let {
            lastPauseSensitivity = it
            job.settings.copy(pauseSensitivity = it.name)
        } ?: job.settings

        val updatedClips = job.clips.map { c ->
            if (c.id == targetClip.id) {
                c.copy(
                    words = shiftedWords,
                    pauseCuts = normalizedNew,
                    hookFlashes = shiftedFlashes,
                    hookTitle = shiftedHookTitle,
                    textCards = shiftedTextCards,
                    geminiAnalysis = remappedAnalysis,
                    renderedSettingsHash = null
                )
            } else {
                c
            }
        }
        appliedPauseOptionByClip[targetClip.id] = nextOption
        val updatedJob = job.copy(settings = nextSettings, clips = updatedClips)
        jobRepository.updateJobAndPersistImmediately(updatedJob)
        val updatedClip = updatedClips.find { it.id == targetClip.id }
        refreshPauseUndoFlags(updatedClip, forceClearAnalyzing = true)
        syncPlayerPauseSkipsForActiveClip()
        if (_clipTranscriptionState.value !is ClipTranscriptionState.Running) {
            _clipTranscriptionState.value = buildSuccessStateForJob(updatedJob)
        }
        _paritySavedMessage.value = statusMessage
    }

    fun openTightenPausesForClip(clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetClip = (clipId?.let { id -> job.clips.find { it.id == id } })
            ?: job.clips.find { it.id == job.activeClipId }
            ?: job.clips.firstOrNull()
            ?: return

        pauseAnalysisJob?.cancel()
        restoredPauseStartsByClip.getOrPut(targetClip.id) { mutableSetOf() }
        val cacheKey = "${job.sourceUri}|${targetClip.startMs}|${targetClip.endMs}"
        val cached = cachedPauseAudioAnalysisByClip[targetClip.id]
            ?.takeIf { it.first == cacheKey }
            ?.second

        val initialSensitivity = appliedPauseOptionByClip[targetClip.id]?.sensitivity
            ?: VideoTemplateMapper.parsePauseSensitivity(job.settings.pauseSensitivity)
        lastPauseSensitivity = initialSensitivity
        if (cached != null) {
            emitReadyTightenPausesState(targetClip, cached, initialSensitivity)
            return
        }

        _tightenPausesState.value = TightenPausesUiState.Analyzing(
            clipId = targetClip.id,
            progress = 0f
        )
        pauseAnalysisJob = viewModelScope.launch {
            try {
                val analysis = pauseAudioAnalyzer(
                    job.sourceUri,
                    targetClip.startMs,
                    targetClip.endMs
                ) { prog ->
                    val cur = _tightenPausesState.value
                    if (cur is TightenPausesUiState.Analyzing && cur.clipId == targetClip.id) {
                        _tightenPausesState.value = cur.copy(progress = prog)
                    }
                }
                cachedPauseAudioAnalysisByClip[targetClip.id] = cacheKey to analysis
                val latestClip = currentJob.value?.clips?.find { it.id == targetClip.id } ?: targetClip
                emitReadyTightenPausesState(latestClip, analysis, initialSensitivity)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val msg = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Could not analyze pauses in this clip."
                _tightenPausesState.value = TightenPausesUiState.Error(
                    clipId = targetClip.id,
                    message = msg
                )
            }
        }
    }

    private fun emitReadyTightenPausesState(
        clip: Clip,
        analysis: AudioRmsAnalysis,
        sensitivity: PauseSensitivity
    ) {
        val restoredSet = restoredPauseStartsByClip[clip.id] ?: emptySet()
        val originalWords = PauseDetector.unshiftWordsFromPauseCuts(clip.words, clip.pauseCuts)
        val detected = PauseDetector.detectPauses(
            analysis = analysis,
            words = originalWords,
            minPauseMs = sensitivity.minPauseMs
        )
        val items = detected.map { pause ->
            val wasRestored = restoredSet.any { prevStart ->
                kotlin.math.abs(prevStart - pause.cutStartMs) <= 250L
            }
            PauseReviewItem(pause = pause, isRestored = wasRestored)
        }
        _tightenPausesState.value = TightenPausesUiState.Ready(
            clipId = clip.id,
            sensitivity = sensitivity,
            waveformBars = analysis.waveformBars,
            clipDurationMs = analysis.clipDurationMs,
            items = items,
            previewingPauseId = null
        )
    }

    fun setTightenPausesSensitivity(sensitivity: PauseSensitivity) {
        val ready = _tightenPausesState.value as? TightenPausesUiState.Ready ?: return
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == ready.clipId } ?: return
        val analysis = cachedPauseAudioAnalysisByClip[clip.id]?.second ?: return
        if (ready.previewingPauseId != null) {
            clipPlayer.pause()
            clipPlayer.restorePreviousBoundsIfTemporary()
            syncPlayerPauseSkipsForActiveClip()
        }
        lastPauseSensitivity = sensitivity
        if (job.settings.pauseSensitivity != sensitivity.name) {
            jobRepository.updateJob(
                job.copy(settings = job.settings.copy(pauseSensitivity = sensitivity.name))
            )
        }
        emitReadyTightenPausesState(clip, analysis, sensitivity)
    }

    fun togglePauseCutRestored(pauseId: String) {
        val ready = _tightenPausesState.value as? TightenPausesUiState.Ready ?: return
        val restoredSet = restoredPauseStartsByClip.getOrPut(ready.clipId) { mutableSetOf() }
        val updatedItems = ready.items.map { item ->
            if (item.pause.id == pauseId) {
                val nextRestored = !item.isRestored
                if (nextRestored) {
                    restoredSet.add(item.pause.cutStartMs)
                } else {
                    restoredSet.removeAll { kotlin.math.abs(it - item.pause.cutStartMs) <= 250L }
                }
                item.copy(isRestored = nextRestored)
            } else {
                item
            }
        }
        _tightenPausesState.value = ready.copy(items = updatedItems)
    }

    fun togglePreviewPauseCut(pauseId: String? = null) {
        val ready = _tightenPausesState.value as? TightenPausesUiState.Ready ?: return
        if (ready.items.isEmpty()) return
        val targetItem = if (pauseId != null) {
            ready.items.find { it.pause.id == pauseId }
        } else {
            ready.items.firstOrNull { !it.isRestored } ?: ready.items.firstOrNull()
        } ?: return

        if (ready.previewingPauseId == targetItem.pause.id && clipPlayer.isPlaying.value) {
            clipPlayer.pause()
            clipPlayer.restorePreviousBoundsIfTemporary()
            syncPlayerPauseSkipsForActiveClip()
            _tightenPausesState.value = ready.copy(previewingPauseId = null)
            return
        }

        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == ready.clipId } ?: return
        val clipDurMs = (clip.endMs - clip.startMs).coerceAtLeast(100L)
        val previewStart = clip.startMs + (targetItem.pause.cutStartMs - 2_000L).coerceAtLeast(0L)
        val previewEnd = clip.startMs + (targetItem.pause.cutEndMs + 2_000L).coerceAtMost(clipDurMs)
        val skipRange = if (!targetItem.isRestored) {
            (clip.startMs + targetItem.pause.cutStartMs)..(clip.startMs + targetItem.pause.cutEndMs)
        } else {
            null
        }
        _tightenPausesState.value = ready.copy(previewingPauseId = targetItem.pause.id)
        clipPlayer.playTemporaryWindow(
            startMs = previewStart,
            endMs = previewEnd,
            skipRange = skipRange
        )
    }

    fun retryTightenPauses() {
        val err = _tightenPausesState.value as? TightenPausesUiState.Error ?: return
        cachedPauseAudioAnalysisByClip.remove(err.clipId)
        openTightenPausesForClip(err.clipId)
    }

    fun skipTightenPauses() {
        pauseAnalysisJob?.cancel()
        pauseAnalysisJob = null
        clipPlayer.pause()
        clipPlayer.restorePreviousBoundsIfTemporary()
        syncPlayerPauseSkipsForActiveClip()
        _tightenPausesState.value = TightenPausesUiState.Hidden
    }

    fun applyTightenPausesCuts() {
        val ready = _tightenPausesState.value as? TightenPausesUiState.Ready ?: return
        val job = currentJob.value ?: return
        val targetClip = job.clips.find { it.id == ready.clipId } ?: return

        clipPlayer.pause()
        clipPlayer.restorePreviousBoundsIfTemporary()

        val selectedCuts = PauseDetector.normalizeCuts(
            ready.items
                .filter { !it.isRestored }
                .map { item ->
                    PauseCutEdit(
                        id = item.pause.id,
                        startMs = item.pause.cutStartMs,
                        endMs = item.pause.cutEndMs
                    )
                }
        )

        val nextOption = if (selectedCuts.isEmpty()) {
            PauseRemovalOption.OFF
        } else {
            ready.sensitivity.toPauseRemovalOption()
        }
        val statusMsg = if (selectedCuts.isEmpty()) {
            "All pauses kept"
        } else {
            "${selectedCuts.size} pause cut${if (selectedCuts.size == 1) "" else "s"} applied"
        }
        applyPauseCutsToClip(
            job = job,
            targetClip = targetClip,
            newCuts = selectedCuts,
            nextOption = nextOption,
            statusMessage = statusMsg
        )
        clipPlayer.seekTo(targetClip.startMs)
        _tightenPausesState.value = TightenPausesUiState.Hidden
    }

    fun undoPauseCuts(clipId: String? = null) {
        val job = currentJob.value ?: return
        val targetId = clipId ?: job.activeClipId.ifBlank { job.clips.firstOrNull()?.id } ?: return
        val undoStack = pauseCutUndoByClip[targetId] ?: return
        if (undoStack.isEmpty()) return
        val snapshot = undoStack.removeLast()

        restoredPauseStartsByClip[targetId] = snapshot.restoredPauseStarts.toMutableSet()
        appliedPauseOptionByClip[targetId] = snapshot.appliedOption
        val updatedClips = job.clips.map { c ->
            if (c.id == targetId) {
                c.copy(
                    words = snapshot.words,
                    pauseCuts = snapshot.pauseCuts,
                    hasManualTranscriptEdits = snapshot.hasManualEdits,
                    geminiAnalysis = snapshot.geminiAnalysis,
                    hookFlashes = snapshot.hookFlashes,
                    textCards = snapshot.textCards,
                    hookTitle = snapshot.hookTitle,
                    renderedSettingsHash = null
                )
            } else {
                c
            }
        }
        val updatedJob = job.copy(clips = updatedClips)
        jobRepository.updateJobAndPersistImmediately(updatedJob)
        val restoredClip = updatedClips.find { it.id == targetId }
        refreshPauseUndoFlags(restoredClip)
        if (restoredClip != null) {
            clipPlayer.setPauseCutSkips(
                restoredClip.pauseCuts.map { cut -> (restoredClip.startMs + cut.startMs)..(restoredClip.startMs + cut.endMs) }
            )
        }
        if (_clipTranscriptionState.value !is ClipTranscriptionState.Running) {
            _clipTranscriptionState.value = buildSuccessStateForJob(updatedJob)
        }
        _paritySavedMessage.value = "Pause cuts undone"
    }

    fun suggestHookTitleForClip(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val suggested = HookTitleSuggester.suggest(clip.words)
        if (suggested.isNotBlank()) {
            updateClipHookTitle(clipId) { it.copy(text = suggested, enabled = true, useCustomStyling = true) }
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

    fun exportClipTranscriptPdf(clipId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        viewModelScope.launch {
            try {
                val videoName = job.sourceName.substringBeforeLast(".").ifBlank { "video" }
                val clipTitle = clip.title.ifBlank { "clip" }
                val baseName = "${SrtExporter.sanitizePdfFileName(videoName, "video")} - ${SrtExporter.sanitizePdfFileName(clipTitle, "clip")}"
                val pdfBytes = withContext(Dispatchers.IO) {
                    SrtExporter.buildTranscriptPdf(
                        videoName = videoName,
                        clip = clip,
                        settings = job.settings
                    )
                }
                if (pdfBytes == null) {
                    _paritySavedMessage.value = "No caption words to export"
                    return@launch
                }
                val uri = withContext(Dispatchers.IO) {
                    SrtExporter.savePdf(getApplication(), baseName, pdfBytes)
                }
                _paritySavedMessage.value = if (uri != null) {
                    "Saved PDF to Download/Clip Farm/$baseName.pdf"
                } else {
                    AppErrorReporter.reportNotice(
                        "MainViewModel.exportClipTranscriptPdf",
                        "Failed to save PDF '$baseName.pdf' to Download/Clip Farm"
                    )
                    "Could not save PDF"
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                AppErrorReporter.report(
                    source = "MainViewModel.exportClipTranscriptPdf",
                    throwable = e,
                    userMessage = "Could not save PDF: ${e.localizedMessage ?: e.javaClass.simpleName}",
                    severity = AppErrorSeverity.ERROR,
                    showBanner = true
                )
                _paritySavedMessage.value = "Could not save PDF"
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

    // -------------------------------------------------------------------------
    // FIND CLIPS (PART 1: HOME CARD -> FIND CLIPS START -> WORKING SCREEN)
    // -------------------------------------------------------------------------

    private fun reconcileStaleFindClipsJob() {
        val current = findClipsRepository.currentRecord()
        if (current.status != FindClipsJobStatus.RUNNING) return
        viewModelScope.launch {
            val active = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val infos = WorkManager.getInstance(getApplication())
                        .getWorkInfosForUniqueWork(FindClipsWorker.UNIQUE_WORK_NAME)
                        .get()
                    infos.any {
                        it.state == WorkInfo.State.RUNNING ||
                            it.state == WorkInfo.State.ENQUEUED ||
                            it.state == WorkInfo.State.BLOCKED
                    }
                }.getOrDefault(false)
            }
            if (!active && findClipsRepository.currentRecord().status == FindClipsJobStatus.RUNNING) {
                findClipsRepository.markFailed(
                    jobId = current.jobId,
                    failedStep = current.currentStep,
                    message = "Previous Find Clips job stopped before finishing."
                )
            }
        }
    }

    fun openFindClipsFromHome() {
        _isHomeOpen.value = false
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isSettingsOpen.value = false
        _isFontCheckOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        _findClipsPickError.value = null
        _findClipsTranscription.value = findClipsRepository.getLastTranscriptionOption()

        val rec = findClipsJobRecord.value
        when {
            rec.status == FindClipsJobStatus.COMPLETED && rec.candidates.isNotEmpty() -> {
                _isFindClipsStartOpen.value = false
                _isFindClipsWorkingOpen.value = false
                _isFindClipsResultsOpen.value = true
            }
            rec.status == FindClipsJobStatus.RUNNING || rec.status == FindClipsJobStatus.FAILED -> {
                _isFindClipsStartOpen.value = false
                _isFindClipsResultsOpen.value = false
                _isFindClipsWorkingOpen.value = true
            }
            else -> {
                _isFindClipsWorkingOpen.value = false
                _isFindClipsResultsOpen.value = false
                _isFindClipsStartOpen.value = true
            }
        }
    }

    fun openFindClipsWorkingFromNotification() {
        val rec = findClipsJobRecord.value
        if (rec.status == FindClipsJobStatus.IDLE) return
        _isHomeOpen.value = false
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isSettingsOpen.value = false
        _isFontCheckOpen.value = false
        _isFindClipsStartOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        if (rec.status == FindClipsJobStatus.COMPLETED && rec.candidates.isNotEmpty()) {
            _isFindClipsWorkingOpen.value = false
            _isFindClipsResultsOpen.value = true
        } else {
            _isFindClipsResultsOpen.value = false
            _isFindClipsWorkingOpen.value = true
        }
    }

    fun openFindClipsResults() {
        _isHomeOpen.value = false
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isSettingsOpen.value = false
        _isFontCheckOpen.value = false
        _isFindClipsStartOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        _isFindClipsResultsOpen.value = true
    }

    fun closeFindClipsResultsToHome() {
        _isFindClipsMomentPreviewOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _isFindClipsStartOpen.value = false
        _isHomeOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun openFindClipsStartFromResults() {
        _isFindClipsMomentPreviewOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _findClipsPickError.value = null
        _isFindClipsStartOpen.value = true
    }

    fun openFindClipsMomentPreview(momentId: String) {
        _selectedFindClipsMomentId.value = momentId
        _isFindClipsResultsOpen.value = false
        _isFindClipsMomentPreviewOpen.value = true
    }

    fun closeFindClipsMomentPreview() {
        _isFindClipsMomentPreviewOpen.value = false
        _isFindClipsResultsOpen.value = true
    }

    fun updateFindClipsCandidateRange(momentId: String, newStartMs: Long, newEndMs: Long) {
        findClipsRepository.updateCandidateRange(momentId, newStartMs, newEndMs)
    }

    fun selectFindClipsCandidateHook(momentId: String, hookText: String) {
        findClipsRepository.selectCandidateHook(momentId, hookText)
    }

    fun discardFindClipsCandidate(momentId: String) {
        findClipsRepository.discardCandidate(momentId)
    }

    fun undoDiscardFindClipsCandidate(momentId: String) {
        findClipsRepository.undoDiscardCandidate(momentId)
    }

    fun saveFindClipsCandidateToWorkflow(momentId: String) {
        val rec = findClipsRepository.currentRecord()
        val index = rec.candidates.indexOfFirst { it.id == momentId }
        val candidate = rec.candidates.getOrNull(index) ?: return
        if (rec.videoUri.isBlank()) {
            _paritySavedMessage.value = "Source video is no longer available"
            return
        }

        cancelActiveTranscription(clearError = true)
        clearAllTranscriptUndoRedo()
        clipRangeDirtyInClipStep = false
        _layoutGestureHudActive.value = false
        _homeConfirmationMessage.value = null
        exportManager.resetExportState()

        viewModelScope.launch {
            val video = withContext(Dispatchers.IO) {
                videoRepository.resolveVideoMetadata(Uri.parse(rec.videoUri))
            }.let { resolved ->
                resolved.copy(
                    title = rec.videoName.ifBlank { resolved.title },
                    durationMs = maxOf(resolved.durationMs, rec.videoDurationMs, candidate.endMs)
                )
            }

            // Raw transcript words only (no pre-applied highlight/style overrides)
            val rawWordsForRange = candidate.words.map { w ->
                w.copy(
                    style = null,
                    isSuggestedHighlight = false,
                    outsideClip = false
                )
            }

            val clipTitle = "Clip ${index + 1}"
            val cleanBase = video.title.substringBeforeLast(".").ifBlank { "Video" }
            val newClip = Clip(
                id = "clip_${UUID.randomUUID().toString().take(8)}",
                title = clipTitle,
                startMs = candidate.startMs,
                endMs = candidate.endMs,
                words = rawWordsForRange,
                hookTitle = HookTitle(
                    enabled = candidate.chosenHook.isNotBlank(),
                    text = candidate.chosenHook.trim()
                )
            )
            val newJob = Job(
                id = "job_${UUID.randomUUID().toString().take(8)}",
                name = "$cleanBase · $clipTitle",
                sourceUri = video.uri,
                sourceName = video.title,
                sourceDurationMs = video.durationMs,
                sourceWidth = video.width,
                sourceHeight = video.height,
                sourceFrameRate = video.frameRate,
                sourceBitrateBps = video.bitrateBps,
                sourceRotationDeg = video.rotationDeg,
                sourceFindClipsJobId = rec.jobId,
                sourceFindClipsMomentId = candidate.id,
                currentStepId = WizardStep.CUT.id,
                activeClipId = newClip.id,
                clips = listOf(newClip),
                settings = JobSettings(
                    captionSettings = CaptionSettings(
                        mode = _defaultTranscriptionMode.value,
                        quality = _defaultOfflineModelId.value
                    )
                )
            )
            jobRepository.updateJobAndPersistImmediately(newJob)
            _selectedImportVideo.value = video
            clipPlayer.setSource(video.uri)
            initClipTimelineFromJob(newJob, resetHistory = true)
            clipPlayer.setClipBounds(newClip.startMs, newClip.endMs, loop = false)
            clipPlayer.seekTo(newClip.startMs)
            val effAudio = newJob.settings.audioSettings
            clipPlayer.setAudioPreview(effAudio.volumePct, effAudio.muted)

            _currentStep.value = WizardStep.CUT
            _isEditingBatchClip.value = false
            _isFindClipsMomentPreviewOpen.value = false
            _isFindClipsResultsOpen.value = false
            _isFindClipsWorkingOpen.value = false
            _isFindClipsStartOpen.value = false
            _isHomeOpen.value = false
        }
    }

    fun editSelectedFindClipsMoments(momentIds: List<String>) {
        val idSet = momentIds.toSet()
        if (idSet.isEmpty()) return
        val rec = findClipsRepository.currentRecord()
        val selectedCandidates = rec.candidates.filter {
            it.id in idSet && it.momentStatus != FoundMomentStatus.DISCARDED
        }
        if (selectedCandidates.isEmpty()) return
        if (rec.videoUri.isBlank()) {
            _paritySavedMessage.value = "Source video is no longer available"
            return
        }

        cancelActiveTranscription(clearError = true)
        clearAllTranscriptUndoRedo()
        clipRangeDirtyInClipStep = false
        _isEditingBatchClip.value = false
        _isColorHoldToCompare.value = false
        colorPreviewThrottleJob?.cancel()
        _layoutGestureHudActive.value = false
        _homeConfirmationMessage.value = null
        exportManager.resetExportState()

        viewModelScope.launch {
            val maxCandidateEnd = selectedCandidates.maxOf { it.endMs }
            val video = withContext(Dispatchers.IO) {
                videoRepository.resolveVideoMetadata(Uri.parse(rec.videoUri))
            }.let { resolved ->
                resolved.copy(
                    title = rec.videoName.ifBlank { resolved.title },
                    durationMs = maxOf(resolved.durationMs, rec.videoDurationMs, maxCandidateEnd)
                )
            }

            val batchClips = selectedCandidates.mapIndexed { idx, candidate ->
                val rawWordsForRange = candidate.words.map { w ->
                    w.copy(
                        style = null,
                        isSuggestedHighlight = false,
                        outsideClip = false
                    )
                }
                Clip(
                    id = "clip_${UUID.randomUUID().toString().take(8)}",
                    title = "Clip ${idx + 1}",
                    startMs = candidate.startMs,
                    endMs = candidate.endMs,
                    words = rawWordsForRange,
                    hookTitle = HookTitle(
                        enabled = candidate.chosenHook.isNotBlank(),
                        text = candidate.chosenHook.trim()
                    )
                )
            }

            val cleanBase = video.title.substringBeforeLast(".").ifBlank { "Video" }
            val firstClip = batchClips.first()
            val newJob = Job(
                id = "job_${UUID.randomUUID().toString().take(8)}",
                name = "$cleanBase · AI clips (${batchClips.size})",
                sourceUri = video.uri,
                sourceName = video.title,
                sourceDurationMs = video.durationMs,
                sourceWidth = video.width,
                sourceHeight = video.height,
                sourceFrameRate = video.frameRate,
                sourceBitrateBps = video.bitrateBps,
                sourceRotationDeg = video.rotationDeg,
                sourceFindClipsJobId = rec.jobId,
                sourceFindClipsMomentId = null,
                isBatch = true,
                studioApplyToAllClips = false,
                layoutApplyToAllClips = false,
                currentStepId = WizardStep.CAPTIONS.id,
                activeClipId = firstClip.id,
                clips = batchClips,
                settings = JobSettings(
                    captionSettings = CaptionSettings(
                        mode = _defaultTranscriptionMode.value,
                        quality = _defaultOfflineModelId.value
                    )
                )
            )
            jobRepository.updateJobAndPersistImmediately(newJob)
            _selectedImportVideo.value = video
            clipPlayer.setSource(video.uri)
            initClipTimelineFromJob(newJob, resetHistory = true)
            clipPlayer.setClipBounds(firstClip.startMs, firstClip.endMs, loop = true)
            clipPlayer.seekTo(firstClip.startMs)
            val effAudio = newJob.settings.audioSettings
            clipPlayer.setAudioPreview(effAudio.volumePct, effAudio.muted)

            _currentStep.value = WizardStep.CAPTIONS
            _isEditingBatchClip.value = false
            _isFindClipsMomentPreviewOpen.value = false
            _isFindClipsResultsOpen.value = false
            _isFindClipsWorkingOpen.value = false
            _isFindClipsStartOpen.value = false
            _isHomeOpen.value = false

            autoGenerateCaptionsIfNeeded()
        }
    }

    fun openBatchClipInEditor(clipId: String, step: WizardStep = WizardStep.CAPTIONS) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        _isColorHoldToCompare.value = false
        colorPreviewThrottleJob?.cancel()
        _selectedLayoutClipId.value = clip.id
        _isEditingBatchClip.value = true
        setActiveClip(clip.id)
        goToStep(step)
    }

    fun returnToBatchScreen() {
        _isColorHoldToCompare.value = false
        colorPreviewThrottleJob?.cancel()
        _layoutGestureHudActive.value = false
        clipPlayer.pause()
        currentJob.value?.let { job ->
            viewModelScope.launch { jobRepository.saveImmediately(job) }
        }
        _isEditingBatchClip.value = false
    }

    fun applyBatchLookFromClip1ToAllClips() {
        val job = currentJob.value ?: return
        val clip1 = job.clips.firstOrNull() ?: return
        val resolvedTemplateId = BuiltInTemplates.getById(
            clip1.captionStyleOverrides?.templateId ?: job.settings.captionSettings.templateId
        ).id
        val clip1Overrides = (clip1.captionStyleOverrides
            ?: job.captionStyleOverrides
            ?: job.settings.captionStyleOverrides).copy(templateId = resolvedTemplateId)
        val clip1Layout = clip1.layoutOverride ?: job.settings.layout
        val clip1Color = clip1.colorOverride ?: job.settings.colorAdjustments
        val c1Hook = clip1.hookTitle

        val updatedClips = job.clips.mapIndexed { index, clip ->
            if (index == 0) {
                clip.copy(
                    captionStyleOverrides = clip1Overrides,
                    layoutOverride = clip1Layout,
                    colorOverride = clip1Color
                )
            } else {
                clip.copy(
                    captionStyleOverrides = clip1Overrides,
                    layoutOverride = clip1Layout,
                    colorOverride = clip1Color,
                    hookTitle = clip.hookTitle.copy(
                        style = c1Hook.style,
                        positionY = c1Hook.positionY,
                        positionX = c1Hook.positionX,
                        positionPreset = c1Hook.positionPreset,
                        fontId = c1Hook.fontId,
                        textColor = c1Hook.textColor,
                        textGradientEndColor = c1Hook.textGradientEndColor,
                        highlightColor = c1Hook.highlightColor,
                        sizeScale = c1Hook.sizeScale,
                        opacity = c1Hook.opacity,
                        boxEnabled = c1Hook.boxEnabled,
                        boxColor = c1Hook.boxColor,
                        boxGradientEndColor = c1Hook.boxGradientEndColor,
                        boxCornerRadiusDp = c1Hook.boxCornerRadiusDp,
                        entranceAnimation = c1Hook.entranceAnimation,
                        useCustomStyling = c1Hook.useCustomStyling,
                        rotationDeg = c1Hook.rotationDeg
                    ),
                    renderedSettingsHash = null
                )
            }
        }
        jobRepository.updateJobAndPersistImmediately(
            job.copy(
                studioApplyToAllClips = false,
                layoutApplyToAllClips = false,
                clips = updatedClips
            )
        )
        _paritySavedMessage.value = "Applied Clip 1 look to all ${updatedClips.size} clips"
    }

    fun exportBatchClips(clipIds: List<String>, enqueueWithWorkManager: Boolean = true) {
        val job = currentJob.value ?: return
        val idSet = clipIds.toSet()
        val chosenClips = job.clips.filter { it.id in idSet }
        if (chosenClips.isEmpty()) return
        viewModelScope.launch {
            jobRepository.saveImmediately(job)
            val queued = exportQueueRepository.enqueueClipsWithExportQueueWorker(
                job = job,
                clipsToQueue = chosenClips,
                enqueueWithWorkManager = enqueueWithWorkManager
            )
            if (queued.isNotEmpty()) {
                _paritySavedMessage.value = "Queued ${queued.size} clip${if (queued.size == 1) "" else "s"} for export"
                triggerBatteryOptimizationPromptIfNeeded()
            }
        }
    }

    fun backToFindClipsResultsFromWorkflow() {
        if (autoTranscriptionJob?.isActive == true) {
            cancelActiveTranscription(clearError = false)
        }
        releaseClipTimelineResources()
        _layoutGestureHudActive.value = false
        clipPlayer.pause()
        currentJob.value?.let { job ->
            viewModelScope.launch { jobRepository.saveImmediately(job) }
        }
        _isHomeOpen.value = false
        _isQueueOpen.value = false
        _isMyExportsOpen.value = false
        _isSettingsDiagnosticsOpen.value = false
        _isSettingsOpen.value = false
        _isFindClipsStartOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        _isFindClipsResultsOpen.value = true
    }

    fun startCutOnlyExport(
        momentId: String,
        ratio: CutOnlyRatioOption,
        smallerFile: Boolean,
        cleanAudio: Boolean
    ) {
        val rec = findClipsRepository.currentRecord()
        val index = rec.candidates.indexOfFirst { it.id == momentId }
        val candidate = rec.candidates.getOrNull(index) ?: return
        if (rec.videoUri.isBlank()) {
            _cutOnlyExportState.value = CutOnlyExportState.Error(
                momentId = momentId,
                message = "Source video is unavailable."
            )
            return
        }

        cutOnlyExportJob?.cancel()
        val clipTitle = "Cut ${TimeUtil.formatMs(candidate.startMs)}-${TimeUtil.formatMs(candidate.endMs)}"
        _cutOnlyExportState.value = CutOnlyExportState.Exporting(
            momentId = momentId,
            title = clipTitle,
            progressPercent = 0
        )

        cutOnlyExportJob = viewModelScope.launch {
            try {
                val appContext = getApplication<Application>()
                val videoMeta = withContext(Dispatchers.IO) {
                    videoRepository.resolveVideoMetadata(Uri.parse(rec.videoUri))
                }
                val preserveSource = (ratio == CutOnlyRatioOption.ORIGINAL)
                val targetAspect = when (ratio) {
                    CutOnlyRatioOption.ORIGINAL -> AspectRatio.fromDimensions(videoMeta.width, videoMeta.height)
                    CutOnlyRatioOption.NINE_SIXTEEN -> AspectRatio.NINE_SIXTEEN
                    CutOnlyRatioOption.SIXTEEN_NINE -> AspectRatio.SIXTEEN_NINE
                }
                val cutOnlySettings = JobSettings(
                    aspect = targetAspect,
                    aspectRatio = targetAspect.shortLabel,
                    preserveSourceAspect = preserveSource,
                    layout = Layout.Fill(),
                    resolution = if (smallerFile) "720p" else "1080p",
                    encodingQuality = if (smallerFile) com.example.domain.model.EncodingQualityPreset.STANDARD
                    else com.example.domain.model.EncodingQualityPreset.HIGH,
                    captionsEnabled = false,
                    captionSettings = CaptionSettings(enabled = false),
                    textCardsEnabled = false,
                    audioSettings = AudioSettings(cleanAudio = cleanAudio)
                )
                val cutClip = Clip(
                    id = "cut_${candidate.id}",
                    title = clipTitle,
                    startMs = candidate.startMs,
                    endMs = candidate.endMs,
                    layoutOverride = Layout.Fill(),
                    hookTitle = HookTitle(enabled = false, text = ""),
                    words = emptyList()
                )
                val outputs = ClipExportService.globalRenderMutex.withLock {
                    withContext(Dispatchers.IO) {
                        val engine = ClipRenderEngine(
                            context = appContext,
                            whisperProvider = whisperProvider,
                            thumbnailRepository = thumbnailRepository,
                            cloudTranscriptionProvider = cloudTranscriptionProvider
                        )
                        engine.renderClipOutputs(
                            sourceUriString = rec.videoUri,
                            sourceName = rec.videoName.ifBlank { videoMeta.title },
                            clip = cutClip,
                            settings = cutOnlySettings,
                            sourceWidth = videoMeta.width,
                            sourceHeight = videoMeta.height,
                            sourceFrameRate = videoMeta.frameRate,
                            onProgress = { _, pct ->
                                _cutOnlyExportState.value = CutOnlyExportState.Exporting(
                                    momentId = momentId,
                                    title = clipTitle,
                                    progressPercent = pct.coerceIn(0, 99)
                                )
                            }
                        )
                    }
                }
                val firstOut = outputs.firstOrNull()
                if (firstOut == null || (firstOut.uriString.isNullOrBlank() && firstOut.filePath.isNullOrBlank())) {
                    throw IllegalStateException("Export produced no output file.")
                }
                findClipsRepository.markCandidateExported(
                    jobId = rec.jobId,
                    momentId = momentId,
                    exportedUri = firstOut.uriString,
                    exportedFilePath = firstOut.filePath
                )
                refreshMyExportsAndStorage()
                loadDeviceVideos()
                _cutOnlyExportState.value = CutOnlyExportState.Done(
                    momentId = momentId,
                    uriString = firstOut.uriString,
                    filePath = firstOut.filePath
                )
                _paritySavedMessage.value = "Cut exported to Movies/Clip Farm"
            } catch (ce: CancellationException) {
                _cutOnlyExportState.value = CutOnlyExportState.Idle
                throw ce
            } catch (t: Throwable) {
                val msg = t.localizedMessage?.takeIf { it.isNotBlank() } ?: "Cut-only export failed."
                AppErrorReporter.report("FindClips.cutOnly", t, msg, AppErrorSeverity.ERROR, showBanner = true)
                _cutOnlyExportState.value = CutOnlyExportState.Error(momentId = momentId, message = msg)
            }
        }
    }

    fun dismissCutOnlyState() {
        _cutOnlyExportState.value = CutOnlyExportState.Idle
    }

    fun closeFindClipsStartToHome() {
        _isFindClipsStartOpen.value = false
        _isFindClipsWorkingOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        _findClipsPickError.value = null
        _isHomeOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun pickFindClipsVideoUri(uri: Uri) {
        viewModelScope.launch {
            _findClipsIsLoadingVideo.value = true
            _findClipsPickError.value = null
            try {
                getApplication<Application>().contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (e: SecurityException) {
                AppErrorReporter.report(
                    source = "FindClips",
                    throwable = e,
                    userMessage = "Temporary read access granted for selected video: ${e.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppErrorReporter.report(
                    source = "FindClips",
                    throwable = t,
                    userMessage = "Could not persist video permission: ${t.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
            }

            if (!videoRepository.isUriReadable(uri.toString())) {
                _findClipsSelectedVideo.value = null
                _findClipsPickError.value = "Could not open the selected video file."
                _findClipsIsLoadingVideo.value = false
                return@launch
            }

            val resolved = videoRepository.resolveVideoMetadata(uri)
            _findClipsSelectedVideo.value = resolved
            _findClipsPickError.value = null
            _findClipsIsLoadingVideo.value = false
        }
    }

    fun setFindClipsCount(option: ClipCountOption) {
        _findClipsCount.value = option
    }

    fun setFindClipsTranscription(option: FindClipsTranscriptionOption) {
        _findClipsTranscription.value = option
        findClipsRepository.setLastTranscriptionOption(option)
    }

    fun toggleFindClipsLength(option: ClipLengthOption) {
        val current = _findClipsLengths.value
        val next = if (option in current) {
            if (current.size > 1) current - option else current
        } else {
            current + option
        }
        _findClipsLengths.value = next
    }

    fun setFindClipsLength(option: ClipLengthOption) {
        _findClipsLengths.value = setOf(option)
    }

    fun setFindClipsLookForQuery(query: String) {
        _findClipsLookForQuery.value = query
    }

    fun setFindClipsVideoDescription(description: String) {
        _findClipsVideoDescription.value = description.take(FindClipsJobRecord.MAX_VIDEO_DESCRIPTION_LENGTH)
    }

    fun clearFindClipsPickError() {
        _findClipsPickError.value = null
    }

    /**
     * Checks Gemini key first: if there is no Gemini key in Settings, opens Settings instead of failing.
     * Otherwise validates a real video is picked, creates the job record, and starts WorkManager.
     */
    fun startFindClipsOrOpenSettings() {
        val geminiKey = secureApiKeyStore.getGeminiApiKey().trim()
        if (geminiKey.isEmpty()) {
            returnToFindClipsStartOnCloseSettings = true
            returnToFindClipsWorkingOnCloseSettings = false
            returnToFindClipsResultsOnCloseSettings = false
            returnToHomeOnCloseSettings = false
            _isFindClipsStartOpen.value = false
            _isSettingsOpen.value = true
            return
        }

        val video = _findClipsSelectedVideo.value
        if (video == null) {
            _findClipsPickError.value = "Pick a video first."
            return
        }

        if (_findClipsTranscription.value == FindClipsTranscriptionOption.ON_DEVICE) {
            val defaultModelId = _defaultOfflineModelId.value
            if (!whisperModelManager.isModelDownloaded(defaultModelId)) {
                val modelName = whisperModelManager.findModel(defaultModelId).displayName
                _findClipsPickError.value = "Default offline model ($modelName) is not downloaded yet. Download it below or switch to Online."
                return
            }
        }

        _findClipsPickError.value = null
        enqueueFindClipsWork(
            videoUri = video.uri,
            videoName = video.title,
            videoDurationMs = video.durationMs,
            clipCount = _findClipsCount.value,
            transcription = _findClipsTranscription.value,
            clipLengths = _findClipsLengths.value,
            lookForQuery = _findClipsLookForQuery.value.trim(),
            videoDescription = _findClipsVideoDescription.value
                .trim()
                .take(FindClipsJobRecord.MAX_VIDEO_DESCRIPTION_LENGTH)
        )
    }

    private fun enqueueFindClipsWork(
        videoUri: String,
        videoName: String,
        videoDurationMs: Long,
        clipCount: ClipCountOption,
        transcription: FindClipsTranscriptionOption,
        clipLengths: Set<ClipLengthOption>,
        lookForQuery: String = "",
        videoDescription: String = "",
        reuseJobId: String? = null
    ) {
        val resolvedLengths = clipLengths.ifEmpty { setOf(ClipLengthOption.MEDIUM) }
        findClipsRepository.setLastTranscriptionOption(transcription)
        val jobId = reuseJobId?.takeIf { it.isNotBlank() } ?: "fc_${UUID.randomUUID().toString().take(8)}"
        val hasCachedTranscript = reuseJobId != null &&
            FindClipsWorker.hasValidCachedTranscript(getApplication(), jobId)
        val now = System.currentTimeMillis()
        val initialSteps = if (hasCachedTranscript) {
            listOf(
                com.example.domain.findclips.FindClipsStepProgress(
                    FindClipsStep.READING_AUDIO,
                    com.example.domain.findclips.FindClipsStepStatus.DONE,
                    100
                ),
                com.example.domain.findclips.FindClipsStepProgress(
                    FindClipsStep.TRANSCRIBING,
                    com.example.domain.findclips.FindClipsStepStatus.DONE,
                    100
                ),
                com.example.domain.findclips.FindClipsStepProgress(
                    FindClipsStep.ASKING_GEMINI,
                    com.example.domain.findclips.FindClipsStepStatus.WAITING,
                    0
                ),
                com.example.domain.findclips.FindClipsStepProgress(
                    FindClipsStep.PICKING_MOMENTS,
                    com.example.domain.findclips.FindClipsStepStatus.WAITING,
                    0
                )
            )
        } else {
            FindClipsJobRecord.defaultSteps()
        }
        val record = FindClipsJobRecord(
            jobId = jobId,
            status = FindClipsJobStatus.RUNNING,
            videoUri = videoUri,
            videoName = videoName,
            videoDurationMs = videoDurationMs,
            clipCount = clipCount,
            transcription = transcription,
            clipLength = resolvedLengths.first(),
            clipLengths = resolvedLengths,
            lookForQuery = lookForQuery,
            videoDescription = videoDescription.take(FindClipsJobRecord.MAX_VIDEO_DESCRIPTION_LENGTH),
            whisperModelId = _defaultOfflineModelId.value,
            overallProgressPercent = if (hasCachedTranscript) 70 else 0,
            currentStep = if (hasCachedTranscript) FindClipsStep.ASKING_GEMINI else FindClipsStep.READING_AUDIO,
            steps = initialSteps,
            errorMessage = null,
            isKeyError = false,
            candidates = emptyList(),
            startedAtMs = now,
            updatedAtMs = now
        )
        findClipsRepository.saveRecord(record)
        FindClipsWorker.enqueue(getApplication(), record)
        _isFindClipsStartOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        _isFindClipsWorkingOpen.value = true
    }

    fun keepFindClipsWorkingInBackground() {
        _isFindClipsWorkingOpen.value = false
        _isFindClipsStartOpen.value = false
        _isFindClipsResultsOpen.value = false
        _isFindClipsMomentPreviewOpen.value = false
        _isHomeOpen.value = true
        refreshMyExportsAndStorage()
    }

    fun cancelFindClipsJob() {
        val currentId = findClipsJobRecord.value.jobId.takeIf { it.isNotBlank() }
        FindClipsWorker.cancel(getApplication())
        findClipsRepository.markCancelled(currentId)
        _isFindClipsWorkingOpen.value = false
        _isFindClipsStartOpen.value = true
    }

    fun retryFindClipsJob() {
        val rec = findClipsJobRecord.value
        val geminiKey = secureApiKeyStore.getGeminiApiKey().trim()
        if (geminiKey.isEmpty()) {
            openSettingsFromFindClipsWorking()
            return
        }
        val uri = rec.videoUri.ifBlank { _findClipsSelectedVideo.value?.uri.orEmpty() }
        if (uri.isBlank()) {
            _isFindClipsWorkingOpen.value = false
            _isFindClipsStartOpen.value = true
            return
        }
        val reuseId = rec.jobId.takeIf {
            it.isNotBlank() && FindClipsWorker.hasValidCachedTranscript(getApplication(), it)
        }
        enqueueFindClipsWork(
            videoUri = uri,
            videoName = rec.videoName.ifBlank { _findClipsSelectedVideo.value?.title ?: "Video" },
            videoDurationMs = if (rec.videoDurationMs > 0L) rec.videoDurationMs else (_findClipsSelectedVideo.value?.durationMs ?: 0L),
            clipCount = rec.clipCount,
            transcription = rec.transcription,
            clipLengths = rec.resolvedClipLengths(),
            lookForQuery = rec.lookForQuery,
            videoDescription = rec.videoDescription,
            reuseJobId = reuseId
        )
    }

    fun openSettingsFromFindClipsWorking() {
        returnToFindClipsWorkingOnCloseSettings = true
        returnToFindClipsStartOnCloseSettings = false
        returnToFindClipsResultsOnCloseSettings = false
        returnToHomeOnCloseSettings = false
        _isFindClipsWorkingOpen.value = false
        _isSettingsOpen.value = true
    }

    fun backFromFindClipsWorkingToStart() {
        if (findClipsJobRecord.value.status == FindClipsJobStatus.RUNNING) {
            keepFindClipsWorkingInBackground()
        } else {
            _isFindClipsWorkingOpen.value = false
            _isFindClipsStartOpen.value = true
        }
    }

    override fun onCleared() {
        super.onCleared()
        val pendingJob = currentJob.value
        if (pendingJob != null) {
            pendingJob.clips.forEach { clip ->
                val isAnalyzing = clip.geminiAnalysis.status == GeminiAnalysisStatus.ANALYZING ||
                    geminiAnalysisJobsByClip[clip.id]?.isActive == true
                val isOfflinePending = clip.geminiAnalysis.status == GeminiAnalysisStatus.ERROR &&
                    clip.geminiAnalysis.errorMessage == "No internet"
                if ((isAnalyzing || isOfflinePending) &&
                    secureApiKeyStore.getGeminiApiKey().isNotBlank() &&
                    clip.words.count { !it.outsideClip } >= GeminiClipAnalyzer.MIN_WORDS_FOR_SUGGESTIONS
                ) {
                    GeminiAnalysisWorker.enqueueResumeWork(
                        context = getApplication(),
                        jobId = pendingJob.id,
                        clipId = clip.id,
                        expectedHash = clip.transcriptHash,
                        policy = ExistingWorkPolicy.KEEP
                    )
                }
            }
        }
        geminiQuotaWaitJobsByClip.values.forEach { it.cancel() }
        transcriptPdfController.release()
        geminiQuotaWaitJobsByClip.clear()
        if (isOnDeviceTranscriptionActive() || activeOnDeviceWorkByProject.isNotEmpty()) {
            transcriptionJobsByProject.keys.toList().forEach { pid ->
                transcriptionGenerationByProject[pid] = (transcriptionGenerationByProject[pid] ?: 0L) + 1L
                transcriptionJobsByProject.remove(pid)?.cancel()
                transcriptionSignatureByProject.remove(pid)
            }
            refreshTranscribingProjectIds()
            userOverrodePlaybackDuringOnDeviceTranscription = false
        } else {
            cancelActiveTranscription(clearError = false)
        }
        releaseClipTimelineResources()
        micDictationJob?.cancel()
        micAudioRecorder.stopRecording()
        networkMonitor.unregister()
        clipPlayer.exoPlayer.removeListener(onDeviceTranscriptionPlayerListener)
        clipPlayer.release()
        exportManager.release()
        whisProviderReleaseCheck()
    }

    private companion object {
        const val SETTINGS_PREFS_NAME = "clipfarm_settings"
        const val KEY_DEFAULT_TRANSCRIPTION_MODE = "default_transcription_mode"
        const val KEY_DEFAULT_OFFLINE_MODEL_ID = "default_offline_model_id"
        const val KEY_DEVELOPER_MODE = "developer_mode"
        const val COLOR_PREVIEW_THROTTLE_MS = 50L
    }
}


