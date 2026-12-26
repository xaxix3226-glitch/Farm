package com.example.ui.transcriptpdf

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.model.DeviceVideo
import com.example.data.repository.VideoRepository
import com.example.domain.ClipAudioRange
import com.example.domain.WhisperModelLoadException
import com.example.domain.WhisperModelMemoryException
import com.example.domain.WhisperProvider
import com.example.domain.transcription.WhisperModelManager
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.TranscriptPdfExporter
import com.example.util.TranscriptPdfMetadata
import com.example.util.TranscriptPdfPartFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class TranscriptPdfStatus {
    IDLE,
    WORKING,
    DONE,
    ERROR
}

data class TranscriptPdfUiState(
    val selectedVideo: DeviceVideo? = null,
    val isLoadingVideo: Boolean = false,
    val selectedModelId: String = WhisperModelManager.MODEL_ID_TINY,
    val status: TranscriptPdfStatus = TranscriptPdfStatus.IDLE,
    val progressFraction: Float = 0f,
    val stageLabel: String = "",
    val etaText: String? = null,
    val previewLines: List<String> = emptyList(),
    val totalPhraseCount: Int = 0,
    val generatedParts: List<TranscriptPdfPartFile> = emptyList(),
    val friendlyMessage: String? = null,
    val isError: Boolean = false,
    val isSaving: Boolean = false
)

/**
 * Self-contained state holder & background runner for the standalone "Transcript PDF" screen.
 * Reuses the app's existing [VideoRepository], [WhisperModelManager], [WhisperProvider],
 * [com.example.domain.transcription.AudioExtractor], and [TranscriptPdfExporter].
 */
class TranscriptPdfController(
    private val application: Application,
    private val scope: CoroutineScope,
    private val videoRepository: VideoRepository,
    val modelManager: WhisperModelManager
) {
    private val _uiState = MutableStateFlow(
        TranscriptPdfUiState(selectedModelId = pickBestDownloadedOrDefaultModelId())
    )
    val uiState: StateFlow<TranscriptPdfUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var hasUserPickedModel = false

    fun pickBestDownloadedOrDefaultModelId(
        downloadedIds: Set<String> = modelManager.downloadedModelIds.value
    ): String {
        val priority = listOf(
            WhisperModelManager.MODEL_ID_MEDIUM,
            WhisperModelManager.MODEL_ID_SMALL,
            WhisperModelManager.MODEL_ID_BASE,
            WhisperModelManager.MODEL_ID_TINY
        )
        return priority.firstOrNull { it in downloadedIds }
            ?: modelManager.determineDefaultModelId()
    }

    fun onScreenOpened() {
        modelManager.refreshDownloadedModels()
        if (!hasUserPickedModel && _uiState.value.status != TranscriptPdfStatus.WORKING) {
            _uiState.update { it.copy(selectedModelId = pickBestDownloadedOrDefaultModelId()) }
        }
    }

    fun selectModel(modelId: String) {
        if (_uiState.value.status == TranscriptPdfStatus.WORKING) return
        val normalized = modelManager.findModel(modelId).id
        hasUserPickedModel = true
        _uiState.update {
            it.copy(
                selectedModelId = normalized,
                friendlyMessage = null,
                isError = false
            )
        }
    }

    fun pickVideoUri(uri: Uri) {
        if (_uiState.value.status == TranscriptPdfStatus.WORKING) return
        scope.launch {
            _uiState.update {
                it.copy(
                    isLoadingVideo = true,
                    status = TranscriptPdfStatus.IDLE,
                    progressFraction = 0f,
                    etaText = null,
                    previewLines = emptyList(),
                    totalPhraseCount = 0,
                    generatedParts = emptyList(),
                    friendlyMessage = null,
                    isError = false
                )
            }
            try {
                application.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppErrorReporter.report(
                    source = "TranscriptPdf.persistPermission",
                    throwable = t,
                    userMessage = "Temporary video read access granted.",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
            }

            val readable = withContext(Dispatchers.IO) {
                videoRepository.isUriReadable(uri.toString())
            }
            if (!readable) {
                _uiState.update {
                    it.copy(
                        selectedVideo = null,
                        isLoadingVideo = false,
                        status = TranscriptPdfStatus.ERROR,
                        friendlyMessage = "Couldn't open this video. Try another file.",
                        isError = true
                    )
                }
                return@launch
            }

            val resolved = try {
                videoRepository.resolveVideoMetadata(uri)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppErrorReporter.report(
                    source = "TranscriptPdf.resolveMetadata",
                    throwable = t,
                    userMessage = "Could not inspect selected video metadata.",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
                null
            }

            if (resolved == null || resolved.durationMs <= 0L) {
                _uiState.update {
                    it.copy(
                        selectedVideo = null,
                        isLoadingVideo = false,
                        status = TranscriptPdfStatus.ERROR,
                        friendlyMessage = "Couldn't read this video's details. Try another file.",
                        isError = true
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    selectedVideo = resolved,
                    isLoadingVideo = false,
                    status = TranscriptPdfStatus.IDLE,
                    friendlyMessage = null,
                    isError = false
                )
            }
        }
    }

    fun startTranscription() {
        val state = _uiState.value
        val video = state.selectedVideo ?: return
        if (state.status == TranscriptPdfStatus.WORKING) return

        modelManager.refreshDownloadedModels()
        val modelId = state.selectedModelId
        if (!modelManager.isModelDownloaded(modelId)) {
            _uiState.update {
                it.copy(
                    friendlyMessage = "Download the selected accuracy model first, or choose a downloaded one.",
                    isError = true
                )
            }
            return
        }

        activeJob?.cancel()
        val modelInfo = modelManager.findModel(modelId)
        val startMs = System.currentTimeMillis()
        val whisperProvider = WhisperProvider(application, modelManager)

        _uiState.update {
            it.copy(
                status = TranscriptPdfStatus.WORKING,
                progressFraction = 0.01f,
                stageLabel = "Preparing audio...",
                etaText = null,
                previewLines = emptyList(),
                totalPhraseCount = 0,
                generatedParts = emptyList(),
                friendlyMessage = null,
                isError = false
            )
        }

        activeJob = scope.launch(Dispatchers.IO) {
            try {
                val range = ClipAudioRange(
                    sourceUri = video.uri,
                    startMs = 0L,
                    endMs = video.durationMs
                )
                val isLongVideo = video.durationMs > LONG_VIDEO_THRESHOLD_MS
                val result = if (isLongVideo) {
                    whisperProvider.transcribeStreamingLongVideo(
                        clipAudioRange = range,
                        overrideModelId = modelId,
                        onProgressUpdate = { update ->
                            val frac = update.overallProgress.coerceIn(0.01f, 0.96f)
                            val elapsed = System.currentTimeMillis() - startMs
                            val eta = TranscriptPdfExporter.formatEta(
                                TranscriptPdfExporter.estimateRemainingMs(elapsed, frac)
                            )
                            _uiState.update {
                                it.copy(
                                    progressFraction = frac,
                                    stageLabel = "Transcribing...",
                                    etaText = eta
                                )
                            }
                        }
                    )
                } else {
                    whisperProvider.transcribeDetailed(
                        clipAudioRange = range,
                        overrideModelId = modelId,
                        onProgressUpdate = { update ->
                            val frac = update.overallProgress.coerceIn(0.01f, 0.96f)
                            val elapsed = System.currentTimeMillis() - startMs
                            val eta = TranscriptPdfExporter.formatEta(
                                TranscriptPdfExporter.estimateRemainingMs(elapsed, frac)
                            )
                            _uiState.update {
                                it.copy(
                                    progressFraction = frac,
                                    stageLabel = "Transcribing...",
                                    etaText = eta
                                )
                            }
                        }
                    )
                }

                val phraseLines = TranscriptPdfExporter.buildPhraseLines(result.words)
                if (phraseLines.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            status = TranscriptPdfStatus.ERROR,
                            progressFraction = 0f,
                            stageLabel = "",
                            etaText = null,
                            friendlyMessage = "No speech was found in this video.",
                            isError = true
                        )
                    }
                    return@launch
                }

                _uiState.update {
                    it.copy(
                        progressFraction = 0.97f,
                        stageLabel = "Creating PDF...",
                        etaText = null
                    )
                }

                val parts = TranscriptPdfExporter.writeTranscriptPdfParts(
                    context = application,
                    metadata = TranscriptPdfMetadata(
                        videoFileName = video.title.ifBlank { "video" },
                        videoDurationMs = video.durationMs,
                        accuracyLabel = modelInfo.displayName
                    ),
                    phraseLines = phraseLines
                )

                if (parts.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            status = TranscriptPdfStatus.ERROR,
                            progressFraction = 0f,
                            stageLabel = "",
                            etaText = null,
                            friendlyMessage = "No speech was found in this video.",
                            isError = true
                        )
                    }
                    return@launch
                }

                _uiState.update {
                    it.copy(
                        status = TranscriptPdfStatus.DONE,
                        progressFraction = 1f,
                        stageLabel = "",
                        etaText = null,
                        previewLines = phraseLines.take(PREVIEW_LINE_COUNT),
                        totalPhraseCount = phraseLines.size,
                        generatedParts = parts,
                        friendlyMessage = null,
                        isError = false
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (mem: WhisperModelMemoryException) {
                AppErrorReporter.report(
                    source = "TranscriptPdf.transcribe",
                    throwable = mem,
                    userMessage = mem.message ?: "Insufficient memory for selected Whisper model.",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
                _uiState.update {
                    it.copy(
                        status = TranscriptPdfStatus.ERROR,
                        progressFraction = 0f,
                        stageLabel = "",
                        etaText = null,
                        friendlyMessage = "Not enough memory for this accuracy model. Try a smaller one.",
                        isError = true
                    )
                }
            } catch (load: WhisperModelLoadException) {
                AppErrorReporter.report(
                    source = "TranscriptPdf.transcribe",
                    throwable = load,
                    userMessage = load.message ?: "Failed to load Whisper model.",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
                _uiState.update {
                    it.copy(
                        status = TranscriptPdfStatus.ERROR,
                        progressFraction = 0f,
                        stageLabel = "",
                        etaText = null,
                        friendlyMessage = "Couldn't load the selected accuracy model. Try another one.",
                        isError = true
                    )
                }
            } catch (oom: OutOfMemoryError) {
                AppErrorReporter.report(
                    source = "TranscriptPdf.transcribe",
                    throwable = oom,
                    userMessage = "Out of memory during transcript PDF run.",
                    severity = AppErrorSeverity.ERROR,
                    showBanner = false
                )
                _uiState.update {
                    it.copy(
                        status = TranscriptPdfStatus.ERROR,
                        progressFraction = 0f,
                        stageLabel = "",
                        etaText = null,
                        friendlyMessage = "Ran out of memory. Try a smaller accuracy model.",
                        isError = true
                    )
                }
            } catch (t: Throwable) {
                AppErrorReporter.report(
                    source = "TranscriptPdf.transcribe",
                    throwable = t,
                    userMessage = t.message ?: "Transcript PDF failed.",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
                val friendly = mapFriendlyError(t)
                _uiState.update {
                    it.copy(
                        status = TranscriptPdfStatus.ERROR,
                        progressFraction = 0f,
                        stageLabel = "",
                        etaText = null,
                        friendlyMessage = friendly,
                        isError = true
                    )
                }
            } finally {
                runCatching { whisperProvider.release() }
                activeJob = null
            }
        }
    }

    fun cancelTranscription() {
        activeJob?.cancel()
        activeJob = null
        _uiState.update {
            it.copy(
                status = TranscriptPdfStatus.IDLE,
                progressFraction = 0f,
                stageLabel = "",
                etaText = null,
                friendlyMessage = "Transcription cancelled.",
                isError = false
            )
        }
    }

    fun savePdfToDownloads(onResult: (String) -> Unit = {}) {
        val parts = _uiState.value.generatedParts
        if (parts.isEmpty() || _uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true) }
        scope.launch {
            val savedCount = withContext(Dispatchers.IO) {
                TranscriptPdfExporter.savePartsToDownloads(application, parts)
            }
            val message = when {
                savedCount == 0 -> "Couldn't save the PDF. Try again."
                savedCount == 1 -> "Saved \"${parts.first().fileName}\" to Downloads."
                else -> "Saved $savedCount PDF parts to Downloads."
            }
            _uiState.update {
                it.copy(
                    isSaving = false,
                    friendlyMessage = message,
                    isError = savedCount == 0
                )
            }
            onResult(message)
        }
    }

    fun sharePdf(activityContext: Context, onFallbackMessage: (String) -> Unit = {}) {
        val parts = _uiState.value.generatedParts
        if (parts.isEmpty()) return
        try {
            val intent = TranscriptPdfExporter.createShareIntent(activityContext, parts)
            if (intent == null) {
                savePdfToDownloads(onFallbackMessage)
                return
            }
            activityContext.startActivity(intent)
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "TranscriptPdf.sharePdf",
                throwable = t,
                userMessage = "Share sheet unavailable, falling back to Downloads save.",
                severity = AppErrorSeverity.WARNING,
                showBanner = false
            )
            savePdfToDownloads { savedMsg ->
                val fallbackMsg = if (savedMsg.startsWith("Saved")) {
                    "Sharing isn't available here. $savedMsg"
                } else {
                    savedMsg
                }
                onFallbackMessage(fallbackMsg)
            }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(friendlyMessage = null, isError = false) }
    }

    fun release() {
        activeJob?.cancel()
        activeJob = null
    }

    private fun mapFriendlyError(t: Throwable): String {
        val msg = (t.message ?: "").lowercase()
        return when {
            "no audio track" in msg -> "This video doesn't have an audio track to transcribe."
            "not downloaded" in msg -> "Download the selected accuracy model first."
            "engine not loaded" in msg -> "Transcription isn't available on this device right now."
            "not enough memory" in msg -> "Not enough memory for this accuracy model. Try a smaller one."
            else -> "Couldn't read the audio from this video. Try another file."
        }
    }

    companion object {
        const val LONG_VIDEO_THRESHOLD_MS = 30L * 60L * 1000L
        const val PREVIEW_LINE_COUNT = 10
    }
}
