package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.DeviceVideo
import com.example.data.repository.JobRepository
import com.example.data.repository.QueueRepository
import com.example.data.repository.ThumbnailRepository
import com.example.data.repository.VideoRepository
import com.example.domain.caption.BuiltInTemplates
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
import com.example.domain.model.ZoomType
import com.example.domain.model.wizardSteps
import com.example.domain.zoom.ZoomMath
import com.example.domain.transcription.ClipAudioRange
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
import com.example.domain.model.ClipStatus
import com.example.domain.model.WordStyle
import com.example.domain.model.EntryAnimation
import com.example.domain.model.AnimationSpeed
import com.example.domain.model.isUpToDate
import com.example.util.CaptionTestFrameSaver
import com.example.util.DevicePerformance
import com.example.util.SharpnessTestFrameSaver
import com.example.util.SrtExporter
import com.example.util.ZoomTestFrameSaver
import com.example.util.ReviewTestFrameSaver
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
    private var trimExportJob: kotlinx.coroutines.Job? = null

    // CAPTION STUDIO & QUEUE PREPARATION STATE
    private val _isStudioExporting = MutableStateFlow(false)
    val isStudioExporting: StateFlow<Boolean> = _isStudioExporting.asStateFlow()

    private val _studioExportProgress = MutableStateFlow(0)
    val studioExportProgress: StateFlow<Int> = _studioExportProgress.asStateFlow()

    private val _isPreparingQueue = MutableStateFlow(false)
    val isPreparingQueue: StateFlow<Boolean> = _isPreparingQueue.asStateFlow()

    private val _prepProgressFraction = MutableStateFlow(0f)
    val prepProgressFraction: StateFlow<Float> = _prepProgressFraction.asStateFlow()

    private val _prepStatusMessage = MutableStateFlow<String?>("Preparing clips...")
    val prepStatusMessage: StateFlow<String?> = _prepStatusMessage.asStateFlow()

    private val _isSelfTestOpen = MutableStateFlow(false)
    val isSelfTestOpen: StateFlow<Boolean> = _isSelfTestOpen.asStateFlow()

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
        // Recover interrupted background queue jobs after any process kill & re-schedule if pending
        queueRepository.recoverInterruptedJobs()
        QueueScheduler.enqueueIfNeeded(application)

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
                    durationMs = job.sourceDurationMs
                )
            }
        }

        loadDeviceVideos()
    }

    fun loadDeviceVideos() {
        viewModelScope.launch {
            _isLoadingVideos.value = true
            val videos = videoRepository.queryDeviceVideos()
            _deviceVideos.value = videos
            _isLoadingVideos.value = false
        }
    }

    fun selectVideoForPreview(video: DeviceVideo) {
        _selectedImportVideo.value = video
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
            } catch (_: SecurityException) {
                // Photo Picker grants ephemeral read access on older providers; copy or session read remains valid
            } catch (_: Throwable) {
            }

            if (!videoRepository.isUriReadable(uri.toString())) {
                _paritySavedMessage.value = "Could not open selected video file"
                _isLoadingVideos.value = false
                return@launch
            }

            val video = videoRepository.resolveVideoMetadata(uri)
            _selectedImportVideo.value = video
            _deviceVideos.value = listOf(video) + _deviceVideos.value.filterNot { it.uri == video.uri }
            _isLoadingVideos.value = false
        }
    }

    fun selectSampleVideoForPreview() {
        viewModelScope.launch {
            _isLoadingVideos.value = true
            val sample = videoRepository.getOrCreateSampleVideo()
            _selectedImportVideo.value = sample
            _isLoadingVideos.value = false
        }
    }

    fun clearSelectedVideo() {
        _selectedImportVideo.value = null
    }

    fun openSelectedVideoInEditor() {
        if (_editingJobStep.value != null) return
        val video = _selectedImportVideo.value ?: return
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
        _selectedImportVideo.value = video
        openSelectedVideoInEditor()
    }

    fun selectUri(uri: Uri, name: String, durationMs: Long) {
        viewModelScope.launch {
            val video = videoRepository.resolveVideoMetadata(uri).copy(
                title = name.ifBlank { "Imported Video" },
                durationMs = if (durationMs > 0) durationMs else 60_000L
            )
            _selectedImportVideo.value = video
            openSelectedVideoInEditor()
        }
    }

    fun trySampleClip() {
        selectSampleVideoForPreview()
    }

    fun goToStep(step: WizardStep) {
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

        // Clear transcript hash when bounds change so words are marked stale
        val updatedClips = job.clips.map {
            if (it.id == activeClipId) {
                it.copy(
                    startMs = clampedStart,
                    endMs = clampedEnd,
                    transcriptHash = null
                )
            } else {
                it
            }
        }

        jobRepository.updateJob(job.copy(clips = updatedClips))
        clipPlayer.setClipBounds(clampedStart, clampedEnd)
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
        jobRepository.updateJob(
            job.copy(settings = job.settings.copy(customWords = words))
        )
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

    /**
     * Transcribes the active clip right inside the Captions step so the user can preview real words.
     */
    fun generateCaptionsForActiveClip() {
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return

        viewModelScope.launch {
            _isTranscribingClip.value = true
            _transcriptionProgress.value = 0f
            _transcriptionStatusMessage.value = "Transcribing clip audio..."

            try {
                val paddedStart = (activeClip.startMs - SentenceSnapper.PADDING_MS).coerceAtLeast(0L)
                val rawPaddedEnd = activeClip.endMs + SentenceSnapper.PADDING_MS
                val paddedEnd = if (job.sourceDurationMs > 0L) rawPaddedEnd.coerceAtMost(job.sourceDurationMs) else rawPaddedEnd

                val rawWords = whisperProvider.transcribe(
                    clipAudioRange = ClipAudioRange(job.sourceUri, paddedStart, paddedEnd),
                    onProgress = { p -> _transcriptionProgress.value = p }
                )
                val words = SentenceSnapper.tagWordsForClipBounds(
                    wordsRelativeToPaddedStart = rawWords,
                    paddedStartMs = paddedStart,
                    clipStartMs = activeClip.startMs,
                    clipEndMs = activeClip.endMs
                )

                _transcriptionDiagnostics.value = whisperProvider.lastDiagnostics

                val hash = computeClipTranscriptHash(job.sourceUri, activeClip.startMs, activeClip.endMs)
                val updatedClips = job.clips.map {
                    if (it.id == activeClip.id) {
                        val suggestedTitle = if (it.hookTitle.text.isBlank()) HookTitleSuggester.suggest(words) else it.hookTitle.text
                        it.copy(
                            words = words,
                            transcriptHash = hash,
                            hookTitle = it.hookTitle.copy(text = suggestedTitle)
                        )
                    } else it
                }
                jobRepository.updateJob(job.copy(clips = updatedClips))

                if (words.none { !it.outsideClip }) {
                    _transcriptionStatusMessage.value = "No speech detected in this clip"
                } else {
                    _transcriptionStatusMessage.value = "Generated ${words.count { !it.outsideClip }} words"
                }
            } catch (e: Exception) {
                e.printStackTrace()
                _transcriptionStatusMessage.value = "Transcription error: ${e.localizedMessage ?: "Unknown error"}"
            } finally {
                _isTranscribingClip.value = false
                whisProviderReleaseCheck()
            }
        }
    }

    private fun computeClipTranscriptHash(sourceUri: String, startMs: Long, endMs: Long): String {
        return "$sourceUri-$startMs-$endMs-${whisperModelManager.selectedModelId.value}"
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
        val job = currentJob.value ?: return
        val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return
        val updatedClips = job.clips.map {
            if (it.id == activeClip.id) it.copy(transcriptHash = null) else it
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
        generateCaptionsForActiveClip()
    }

    // MODEL DOWNLOAD & SELECTION
    fun downloadWhisperModel(modelId: String) {
        selectWhisperModel(modelId)
        viewModelScope.launch {
            whisperModelManager.downloadModel(modelId)
        }
    }

    fun deleteWhisperModel(modelId: String) {
        whisperModelManager.deleteModel(modelId)
    }

    fun selectWhisperModel(modelId: String) {
        whisperModelManager.selectModel(modelId)
        val job = currentJob.value ?: return
        if (job.settings.captionSettings.quality != modelId) {
            updateCaptionSettings { it.copy(quality = modelId) }
        }
    }

    fun saveCaptionParityFrame(timeMs: Long) {
        viewModelScope.launch {
            val job = currentJob.value ?: return@launch
            val activeClip = job.clips.find { it.id == job.activeClipId } ?: job.clips.firstOrNull() ?: return@launch
            val wordsToRender = if (activeClip.words.isNotEmpty()) activeClip.words else com.example.domain.transcription.MockTranscriptionProvider.SAMPLE_PREVIEW_WORDS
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
        jobRepository.updateJob(job.copy(settings = updatedSettings))
        applyCurrentLayoutEffect()
    }

    fun updateActiveLayout(layout: Layout) {
        val job = currentJob.value ?: return
        val clipId = _selectedLayoutClipId.value
        if (clipId == null) {
            // Update default layout for all clips
            val updatedSettings = job.settings.copy(layout = layout)
            jobRepository.updateJob(job.copy(settings = updatedSettings))
        } else {
            // Update override for selected clip
            val updatedClips = job.clips.map { clip ->
                if (clip.id == clipId) clip.copy(layoutOverride = layout) else clip
            }
            jobRepository.updateJob(job.copy(clips = updatedClips))
        }
        applyCurrentLayoutEffect()
    }

    fun toggleCustomizeClip(clipId: String, customize: Boolean) {
        val job = currentJob.value ?: return
        val updatedClips = job.clips.map { clip ->
            if (clip.id == clipId) {
                clip.copy(layoutOverride = if (customize) (clip.layoutOverride ?: job.settings.layout) else null)
            } else clip
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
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
        jobRepository.updateJob(job.copy(settings = updatedSettings))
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
            val shouldApplyZoom = zoomGate &&
                (_currentStep.value == WizardStep.ZOOM ||
                    _currentStep.value == WizardStep.OUTPUT ||
                    job.inStudioStage ||
                    job.reviewOpenFixEditor) &&
                activeLayout !is Layout.Split

            val momentsToApply = if (shouldApplyZoom) clip?.zoomMoments else null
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
                    onFallback = { msg -> _layoutFallbackMessage.value = msg }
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
        } catch (e: Throwable) {
            // Safe fallback
        }
    }

    // -------------------------------------------------------------
    // ZOOM STEP STATE & ACTIONS
    // -------------------------------------------------------------

    fun selectZoomClip(clipId: String?) {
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
    }

    fun togglePreviewZoom() {
        _isPreviewZoomEnabled.value = !_isPreviewZoomEnabled.value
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
    }

    fun setZoomOutput(output: ZoomOutputOption) {
        updateZoomSettings { it.copy(output = output) }
    }

    fun ensureInitialZoomPlan() {
        val job = currentJob.value ?: return
        if (job.settings.zoomSettings.mode != ZoomMode.AUTO) return

        val needsPlan = job.clips.any { it.zoomMoments.isEmpty() }
        if (!needsPlan) return

        val (outW, outH) = SharpnessMeter.outputDimensions(job.settings.resolution, job.settings.aspect)
        val updatedClips = job.clips.map { clip ->
            if (clip.zoomMoments.isEmpty()) {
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
    }

    fun generateZoomPlan(clipId: String?) {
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
                val updatedMoments = clip.zoomMoments.map { moment ->
                    if (moment.id == updatedMoment.id) updatedMoment else moment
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

        val defaultToScale = when (newType) {
            ZoomType.ZOOM_IN -> 1.25f
            ZoomType.ZOOM_OUT -> 1.0f
            ZoomType.SLOW_PUSH -> 1.08f
            ZoomType.PUNCH -> 1.28f
            ZoomType.PULL_BACK -> 1.0f
        }
        val returnToStart = when (newType) {
            ZoomType.ZOOM_IN, ZoomType.PUNCH, ZoomType.SLOW_PUSH -> true
            ZoomType.ZOOM_OUT, ZoomType.PULL_BACK -> false
        }
        val duration = when (newType) {
            ZoomType.PUNCH -> 220L
            ZoomType.ZOOM_IN -> 350L
            ZoomType.SLOW_PUSH -> 3000L
            ZoomType.ZOOM_OUT -> 1500L
            ZoomType.PULL_BACK -> 1800L
        }

        val updated = target.copy(
            type = newType,
            toScale = defaultToScale,
            durationMs = duration,
            returnToStart = returnToStart
        )
        updateMoment(clipId, updated)
    }

    fun updateMomentScale(clipId: String, momentId: String, scale: Float) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val target = clip.zoomMoments.find { it.id == momentId } ?: return
        updateMoment(clipId, target.copy(toScale = scale.coerceIn(1.05f, 2.2f)))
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
        }
        jobRepository.updateJob(job.copy(clips = updatedClips))
        applyCurrentLayoutEffect()
    }

    fun duplicateMoment(clipId: String, momentId: String) {
        val job = currentJob.value ?: return
        val clip = job.clips.find { it.id == clipId } ?: return
        val targetMoment = clip.zoomMoments.find { it.id == momentId } ?: return

        pushUndoSnapshot(clip)
        val newId = "zoom_${UUID.randomUUID().toString().take(6)}"
        val duration = targetMoment.durationMs
        val clipDur = clip.endMs - clip.startMs
        val shiftedStart = (targetMoment.endMs + 200L).coerceAtMost(clipDur - duration)
        val dup = targetMoment.copy(
            id = newId,
            startMs = shiftedStart,
            auto = false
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

        pushUndoSnapshot(clip)
        val relativeTimeMs = (playhead - clip.startMs).coerceIn(400L, (clipDuration - 800L).coerceAtLeast(400L))
        val newId = "zoom_${UUID.randomUUID().toString().take(6)}"
        val newMoment = ZoomMoment(
            id = newId,
            startMs = relativeTimeMs,
            durationMs = 350L,
            type = ZoomType.ZOOM_IN,
            fromScale = 1.0f,
            toScale = 1.25f,
            holdMs = 800L,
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

    fun prepareClipsAndOpenStudio() {
        val job = currentJob.value ?: return
        if (job.clips.isEmpty()) return
        clipPlayer.pause()

        viewModelScope.launch {
            _isPreparingQueue.value = true
            _prepProgressFraction.value = 0f
            _prepStatusMessage.value = "Starting clip preparation..."

            val total = job.clips.size
            val updatedClips = job.clips.toMutableList()

            for (i in updatedClips.indices) {
                val clip = updatedClips[i]
                val clipIndex = i + 1
                _prepStatusMessage.value = "Preparing $clipIndex of $total: ${clip.title}"
                _prepProgressFraction.value = (i.toFloat() / total.toFloat())

                var prepared = clip

                // 1. Transcribe with ±3 s padding for Snap-to-Sentence if captions or auto-zoom enabled and words empty
                if ((job.settings.captionSettings.enabled || job.settings.zoomSettings.mode == ZoomMode.AUTO) && prepared.words.isEmpty()) {
                    _prepStatusMessage.value = "Transcribing ($clipIndex of $total): ${clip.title}"
                    try {
                        val paddedStart = (prepared.startMs - SentenceSnapper.PADDING_MS).coerceAtLeast(0L)
                        val rawPaddedEnd = prepared.endMs + SentenceSnapper.PADDING_MS
                        val paddedEnd = if (job.sourceDurationMs > 0L) rawPaddedEnd.coerceAtMost(job.sourceDurationMs) else rawPaddedEnd

                        val rawWords = whisperProvider.transcribe(
                            clipAudioRange = ClipAudioRange(job.sourceUri, paddedStart, paddedEnd),
                            onProgress = { p ->
                                val currentClipBase = i.toFloat() / total.toFloat()
                                val clipSlice = (1f / total.toFloat()) * 0.7f
                                _prepProgressFraction.value = currentClipBase + (p * clipSlice)
                            }
                        )
                        val tagged = SentenceSnapper.tagWordsForClipBounds(
                            wordsRelativeToPaddedStart = rawWords,
                            paddedStartMs = paddedStart,
                            clipStartMs = prepared.startMs,
                            clipEndMs = prepared.endMs
                        )
                        prepared = prepared.copy(words = tagged)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }

                // 2. Plan zoom moments if auto zoom is on
                if (job.settings.zoomSettings.mode == ZoomMode.AUTO && prepared.zoomMoments.isEmpty()) {
                    _prepStatusMessage.value = "Planning zooms ($clipIndex of $total): ${clip.title}"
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
                } catch (e: Exception) {}

                updatedClips[i] = prepared
                _prepProgressFraction.value = ((i + 1).toFloat() / total.toFloat())
            }

            val firstId = updatedClips.firstOrNull()?.id ?: ""
            val updatedJob = job.copy(
                clips = updatedClips,
                activeClipId = firstId,
                inStudioStage = true,
                inReviewStage = false
            )
            jobRepository.updateJob(updatedJob)
            jobRepository.saveImmediately(updatedJob)

            // Select first clip in player
            if (updatedClips.isNotEmpty()) {
                val firstClip = updatedClips.first()
                clipPlayer.setClipBounds(firstClip.startMs, firstClip.endMs, loop = true)
                clipPlayer.seekTo(firstClip.startMs)
                val effAudio = firstClip.audioOverride ?: updatedJob.settings.audioSettings
                clipPlayer.setAudioPreview(effAudio.volumePct, effAudio.muted)
            }

            _isPreparingQueue.value = false
            _prepStatusMessage.value = null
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
        if (clipId != null) {
            val clip = job.clips.find { it.id == clipId }
            if (clip != null) {
                clipPlayer.setClipBounds(clip.startMs, clip.endMs)
                clipPlayer.seekTo(clip.startMs)
            }
        }
        val updated = job.copy(inStudioStage = true, inReviewStage = false)
        jobRepository.updateJob(updated)
        viewModelScope.launch { jobRepository.saveImmediately(updated) }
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

        _isStudioExporting.value = true
        _studioExportProgress.value = 0

        viewModelScope.launch {
            exportManager.exportState.collect { state ->
                when (state) {
                    is ExportState.Progress -> {
                        _studioExportProgress.value = state.totalProgressPercent
                    }
                    is ExportState.Completed -> {
                        _isStudioExporting.value = false
                        _studioExportProgress.value = 100
                        val updated = jobRepository.currentJob.value?.copy(
                            inStudioStage = false,
                            inReviewStage = true,
                            reviewActiveClipId = job.clips.firstOrNull()?.id
                        )
                        if (updated != null) {
                            jobRepository.updateJob(updated)
                            jobRepository.saveImmediately(updated)
                            syncRenderedOutputsBackToQueuedJob(updated)
                        }
                    }
                    is ExportState.Cancelled, is ExportState.Error, is ExportState.Idle -> {
                        _isStudioExporting.value = false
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
            } catch (_: kotlinx.coroutines.CancellationException) {
                _trimExportState.value = TrimExportState.Idle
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

        pushUndoSnapshot(clip)
        val newMoment = ZoomMoment(
            id = "zoom_${UUID.randomUUID().toString().take(6)}",
            startMs = relativePlayhead,
            durationMs = 350L,
            type = ZoomType.ZOOM_IN,
            fromScale = 1.0f,
            toScale = 1.25f,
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
        _addedToQueueJobId.value = null
        _selectedImportVideo.value = null
        clipPlayer.pause()
        clipPlayer.clearClipBounds()
        jobRepository.clearJob()
        _currentStep.value = WizardStep.IMPORT
    }

    fun viewQueueFromAddedSheet() {
        _addedToQueueJobId.value = null
        _isQueueScreenOpen.value = true
    }

    fun openQueueScreen() {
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
    }

    fun openQueuedJobReview(queuedJob: QueuedJob) {
        activeQueuedJobContextId = queuedJob.id
        openQueuedJobHydrated(queuedJob, openReview = true)
        _selectedQueueJobId.value = null
        _isQueueScreenOpen.value = false
    }

    fun openQueuedJobInStudioOrReview(queuedJob: QueuedJob) {
        val openReview = queuedJob.status == QueueJobStatus.DONE
        if (openReview) openQueuedJobReview(queuedJob) else openQueuedJobStudio(queuedJob)
    }

    private fun openQueuedJobHydrated(queuedJob: QueuedJob, openReview: Boolean) {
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

    fun openJobScreen(jobId: String) {
        _selectedQueueJobId.value = jobId
        _isQueueScreenOpen.value = false
    }

    fun closeJobScreen() {
        _selectedQueueJobId.value = null
        _isQueueScreenOpen.value = true
    }

    fun openJobStepEditor(jobId: String, step: JobStepType) {
        val queuedJob = queueRepository.jobs.value.find { it.id == jobId } ?: return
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
        jobRepository.updateJob(job.copy(clips = updatedClips))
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
            } catch (_: Throwable) {}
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
            } catch (_: Throwable) {}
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

    override fun onCleared() {
        super.onCleared()
        trimExportJob?.cancel()
        clipPlayer.release()
        exportManager.release()
        whisProviderReleaseCheck()
    }
}


