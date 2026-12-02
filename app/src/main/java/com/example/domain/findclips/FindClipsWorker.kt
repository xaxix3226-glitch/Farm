package com.example.domain.findclips

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.MainActivity
import com.example.R
import com.example.data.repository.FindClipsRepository
import com.example.domain.WhisperNative
import com.example.domain.WhisperProvider
import com.example.domain.caption.GeminiQuotaException
import com.example.domain.caption.GeminiTimeoutException
import com.example.domain.caption.InvalidGeminiKeyException
import com.example.domain.caption.OfflineGeminiException
import com.example.domain.model.Word
import com.example.domain.transcription.AudioTimingRefiner
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.domain.transcription.InvalidTranscriptionKeyException
import com.example.domain.transcription.MissingTranscriptionKeyException
import com.example.domain.transcription.TranscriptionLanguages
import com.example.domain.transcription.WhisperModelManager
import com.example.domain.transcription.WordCleaner
import com.example.util.ApiKeyErrorFormatter
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.NetworkMonitor
import com.example.util.SecureApiKeyStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Background WorkManager worker for Find Clips.
 * Executes 4 real sequential steps:
 * 1. Reading audio (streams video audio to compact 16kHz mono PCM file)
 * 2. Transcribing (On this phone via Whisper OR Online via Gemini audio transcription)
 * 3. Asking Gemini (text-only transcript + timestamps, 20-min chunks if video > 30m)
 * 4. Picking moments (validating bounds, deduplicating chunk overlaps, sorting & saving candidates)
 */
class FindClipsWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private var currentStep = FindClipsStep.READING_AUDIO

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val videoName = inputData.getString(KEY_VIDEO_NAME).orEmpty().ifBlank { "video" }
        return createForegroundInfo(
            title = "Finding clips",
            content = "Preparing $videoName...",
            progressPercent = 0
        )
    }

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID)?.takeIf { it.isNotBlank() }
            ?: return Result.failure(workDataOf(KEY_ERROR to "Missing Find Clips job ID."))
        val videoUri = inputData.getString(KEY_VIDEO_URI)?.takeIf { it.isNotBlank() }
            ?: return Result.failure(workDataOf(KEY_ERROR to "No video selected."))
        val videoName = inputData.getString(KEY_VIDEO_NAME).orEmpty().ifBlank { "Video" }
        val videoDurationMs = inputData.getLong(KEY_VIDEO_DURATION_MS, 0L)
        val clipCount = ClipCountOption.entries.find { it.name == inputData.getString(KEY_CLIP_COUNT) }
            ?: ClipCountOption.AUTO
        val transcriptionOpt = FindClipsTranscriptionOption.entries.find {
            it.name == inputData.getString(KEY_TRANSCRIPTION)
        } ?: FindClipsTranscriptionOption.ONLINE
        val clipLength = ClipLengthOption.entries.find { it.name == inputData.getString(KEY_CLIP_LENGTH) }
            ?: ClipLengthOption.MEDIUM_30_60
        val whisperModelId = inputData.getString(KEY_WHISPER_MODEL_ID)?.takeIf { it.isNotBlank() } ?: "fast"

        val repo = FindClipsRepository(applicationContext)
        val keyStore = SecureApiKeyStore(applicationContext)
        val networkMonitor = NetworkMonitor(applicationContext)
        val pcmFile = File(applicationContext.cacheDir, "find_clips_$jobId.pcm")

        // Ensure repository has a RUNNING record even if worker started fresh after process death
        val existing = repo.currentRecord()
        if (existing.jobId != jobId) {
            repo.saveRecord(
                FindClipsJobRecord(
                    jobId = jobId,
                    status = FindClipsJobStatus.RUNNING,
                    videoUri = videoUri,
                    videoName = videoName,
                    videoDurationMs = videoDurationMs,
                    clipCount = clipCount,
                    transcription = transcriptionOpt,
                    clipLength = clipLength,
                    whisperModelId = whisperModelId,
                    overallProgressPercent = 0,
                    currentStep = FindClipsStep.READING_AUDIO,
                    steps = FindClipsJobRecord.defaultSteps(),
                    startedAtMs = System.currentTimeMillis(),
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }

        val geminiKey = keyStore.getGeminiApiKey().trim()
        val sensitiveKeys = listOfNotNull(
            geminiKey.takeIf { it.isNotBlank() },
            keyStore.getTranscriptionApiKey().trim().takeIf { it.isNotBlank() }
        ).toTypedArray()

        tryPromoteForeground("Finding clips", "Reading audio...", 0)

        return try {
            // STEP 1: READING AUDIO (0% .. 100%)
            currentStep = FindClipsStep.READING_AUDIO
            updateStep(repo, jobId, FindClipsStep.READING_AUDIO, 0, "Opening audio track")
            val audioInfo = FindClipsAudioHelper.extractTo16kMonoPcmFile(
                context = applicationContext,
                sourceUriString = videoUri,
                expectedDurationMs = videoDurationMs,
                outputPcmFile = pcmFile
            ) { pct ->
                updateStep(repo, jobId, FindClipsStep.READING_AUDIO, pct, null)
            }
            currentCoroutineContext().ensureActive()

            // STEP 2: TRANSCRIBING (0% .. 100%)
            currentStep = FindClipsStep.TRANSCRIBING
            updateStep(repo, jobId, FindClipsStep.TRANSCRIBING, 0, transcriptionOpt.title)
            val transcriptWords = transcribeExtractedAudio(
                pcmFile = audioInfo.pcmFile,
                totalSamples = audioInfo.totalSamples,
                transcriptionOpt = transcriptionOpt,
                whisperModelId = whisperModelId,
                keyStore = keyStore,
                networkMonitor = networkMonitor
            ) { pct, detail ->
                updateStep(repo, jobId, FindClipsStep.TRANSCRIBING, pct, detail)
            }
            currentCoroutineContext().ensureActive()

            if (transcriptWords.isEmpty()) {
                throw IllegalStateException("No speech was detected in this video.")
            }

            // STEP 3 & 4: ASKING GEMINI (text-only, 20-min chunks if >30m) + PICKING MOMENTS
            if (geminiKey.isEmpty()) {
                throw MissingGeminiKeyForFindClipsException("Gemini API key is missing. Add it in Settings.")
            }

            currentStep = FindClipsStep.ASKING_GEMINI
            updateStep(repo, jobId, FindClipsStep.ASKING_GEMINI, 0, null)

            val analyzer = momentAnalyzerOverrideForTests ?: FindClipsMomentAnalyzer(
                isOnlineProvider = { networkMonitor.isOnline() }
            )
            val candidates = analyzer.findMoments(
                words = transcriptWords,
                videoUri = videoUri,
                totalDurationMs = maxOf(videoDurationMs, audioInfo.durationMs),
                clipCount = clipCount,
                clipLength = clipLength,
                apiKey = geminiKey,
                onAskingProgressPercent = { pct, detail ->
                    currentStep = FindClipsStep.ASKING_GEMINI
                    updateStep(repo, jobId, FindClipsStep.ASKING_GEMINI, pct, detail)
                },
                onPickingProgressPercent = { pct, detail ->
                    currentStep = FindClipsStep.PICKING_MOMENTS
                    updateStep(repo, jobId, FindClipsStep.PICKING_MOMENTS, pct, detail)
                }
            )

            currentCoroutineContext().ensureActive()
            repo.markCompleted(jobId, candidates)
            cancelProgressNotification()
            postDoneNotification(videoName, candidates.size)
            AppErrorReporter.resolve("FindClipsWorker")
            Result.success(workDataOf(KEY_RESULT_COUNT to candidates.size))
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                repo.markCancelled(jobId)
                cancelProgressNotification()
            }
            throw ce
        } catch (t: Throwable) {
            val isKeyErr = t is MissingGeminiKeyForFindClipsException ||
                t is InvalidGeminiKeyException ||
                t is MissingTranscriptionKeyException ||
                t is InvalidTranscriptionKeyException
            val rawMsg = t.localizedMessage?.takeIf { it.isNotBlank() } ?: "Find Clips failed."
            val safeMsg = ApiKeyErrorFormatter.redactApiKeys(rawMsg, *sensitiveKeys)
            AppErrorReporter.report("FindClipsWorker", t, safeMsg, AppErrorSeverity.ERROR, showBanner = true)
            repo.markFailed(
                jobId = jobId,
                failedStep = currentStep,
                message = safeMsg,
                isKeyError = isKeyErr
            )
            cancelProgressNotification()
            postErrorNotification(videoName, safeMsg)
            Result.failure(workDataOf(KEY_ERROR to safeMsg))
        } finally {
            pcmFile.delete()
            networkMonitor.unregister()
        }
    }

    private suspend fun transcribeExtractedAudio(
        pcmFile: File,
        totalSamples: Long,
        transcriptionOpt: FindClipsTranscriptionOption,
        whisperModelId: String,
        keyStore: SecureApiKeyStore,
        networkMonitor: NetworkMonitor,
        onStepProgress: (Int, String?) -> Unit
    ): List<Word> {
        return when (transcriptionOpt) {
            FindClipsTranscriptionOption.ON_DEVICE -> {
                transcribeOnDeviceFromPcm(
                    pcmFile = pcmFile,
                    totalSamples = totalSamples,
                    whisperModelId = whisperModelId,
                    onStepProgress = onStepProgress
                )
            }
            FindClipsTranscriptionOption.ONLINE -> {
                transcribeOnlineFromPcm(
                    pcmFile = pcmFile,
                    totalSamples = totalSamples,
                    keyStore = keyStore,
                    networkMonitor = networkMonitor,
                    onStepProgress = onStepProgress
                )
            }
        }
    }

    private suspend fun transcribeOnDeviceFromPcm(
        pcmFile: File,
        totalSamples: Long,
        whisperModelId: String,
        onStepProgress: (Int, String?) -> Unit
    ): List<Word> {
        if (!WhisperNative.isNativeLoaded) {
            throw IllegalStateException(
                "On-device transcription engine not loaded: ${WhisperNative.loadError ?: "library not found"}. Try Online transcription."
            )
        }
        val modelManager = WhisperModelManager(applicationContext)
        val modelFile = modelManager.getModelFile(whisperModelId)
        if (!modelManager.isModelFileValid(whisperModelId, modelFile)) {
            throw IllegalStateException(
                "On-device speech model ($whisperModelId) is not downloaded. Download it in Find Clips or switch to Online transcription."
            )
        }

        val ctxPtr = WhisperNative.initContext(modelFile.absolutePath)
        if (ctxPtr == 0L) {
            modelFile.delete()
            modelManager.markModelCorruptedAndRemoved(whisperModelId)
            throw IllegalStateException("Speech model file was corrupted and removed. Please download it again.")
        }

        val numThreads = minOf(4, Runtime.getRuntime().availableProcessors()).coerceAtLeast(1)
        val windowSamplesLen = 30L * FindClipsAudioHelper.TARGET_SAMPLE_RATE
        val overlapSamples = 2L * FindClipsAudioHelper.TARGET_SAMPLE_RATE
        val stepSamples = (windowSamplesLen - overlapSamples).coerceAtLeast(16000L)

        val accumulated = mutableListOf<Word>()
        var lastBoundaryMs = 0L
        var startSample = 0L

        try {
            while (startSample < totalSamples) {
                currentCoroutineContext().ensureActive()
                val endSample = minOf(startSample + windowSamplesLen, totalSamples)
                val windowSamples = FindClipsAudioHelper.readPcmWindowAsFloats(pcmFile, startSample, endSample)
                val windowStartMs = (startSample * 1000L) / FindClipsAudioHelper.TARGET_SAMPLE_RATE
                val windowEndMs = (endSample * 1000L) / FindClipsAudioHelper.TARGET_SAMPLE_RATE

                if (windowSamples.isNotEmpty() &&
                    AudioTimingRefiner.hasSpeechEnergy(windowSamples, 0, windowSamples.size)
                ) {
                    val jniRes = WhisperNative.transcribeTokensWithLanguage(
                        contextPtr = ctxPtr,
                        samples = windowSamples,
                        numThreads = numThreads,
                        languageCode = TranscriptionLanguages.AUTO_DETECT_CODE,
                        initialPrompt = ""
                    )
                    val rawChunkWords = jniRes.words.map { w ->
                        Word(
                            text = w.text,
                            startMs = windowStartMs + w.startMs,
                            endMs = windowStartMs + w.endMs
                        )
                    }
                    val cleanedChunk = WordCleaner.cleanWords(
                        AudioTimingRefiner.filterHallucinations(
                            AudioTimingRefiner.filterWordsInSilence(
                                rawChunkWords,
                                windowSamples,
                                FindClipsAudioHelper.TARGET_SAMPLE_RATE
                            )
                        )
                    )
                    if (cleanedChunk.isNotEmpty()) {
                        WhisperProvider.mergeChunkWordsInto(
                            accumulated = accumulated,
                            incoming = cleanedChunk,
                            overlapBoundaryMs = lastBoundaryMs
                        )
                    }
                }

                lastBoundaryMs = windowEndMs
                val pct = ((endSample * 100L) / totalSamples.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
                onStepProgress(pct, null)
                if (endSample >= totalSamples) break
                startSample += stepSamples
            }
        } finally {
            WhisperNative.freeContext(ctxPtr)
        }
        return accumulated
    }

    private suspend fun transcribeOnlineFromPcm(
        pcmFile: File,
        totalSamples: Long,
        keyStore: SecureApiKeyStore,
        networkMonitor: NetworkMonitor,
        onStepProgress: (Int, String?) -> Unit
    ): List<Word> {
        val cloudProvider = cloudProviderOverrideForTests ?: CloudTranscriptionProvider(
            context = applicationContext,
            networkMonitor = networkMonitor,
            apiKeyProvider = {
                keyStore.getTranscriptionApiKey()
                    .ifBlank { keyStore.getGeminiApiKey() }
            }
        )

        val windowSamplesLen = 30L * FindClipsAudioHelper.TARGET_SAMPLE_RATE
        val allWords = mutableListOf<Word>()
        var startSample = 0L

        while (startSample < totalSamples) {
            currentCoroutineContext().ensureActive()
            val endSample = minOf(startSample + windowSamplesLen, totalSamples)
            val windowSamples = FindClipsAudioHelper.readPcmWindowAsFloats(pcmFile, startSample, endSample)
            val windowStartMs = (startSample * 1000L) / FindClipsAudioHelper.TARGET_SAMPLE_RATE

            if (windowSamples.isNotEmpty() &&
                AudioTimingRefiner.hasSpeechEnergy(windowSamples, 0, windowSamples.size)
            ) {
                val chunkWords = cloudProvider.transcribePcmWindow(
                    pcm16kMono = windowSamples,
                    allowMobileData = true
                )
                chunkWords.forEach { w ->
                    allWords.add(
                        w.copy(
                            startMs = windowStartMs + w.startMs,
                            endMs = windowStartMs + w.endMs
                        )
                    )
                }
            }

            val pct = ((endSample * 100L) / totalSamples.coerceAtLeast(1L)).toInt().coerceIn(0, 100)
            onStepProgress(pct, null)
            if (endSample >= totalSamples) break
            startSample = endSample
        }

        return WordCleaner.cleanWords(AudioTimingRefiner.filterHallucinations(allWords))
    }

    private fun updateStep(
        repo: FindClipsRepository,
        jobId: String,
        step: FindClipsStep,
        stepPercent: Int,
        detail: String?
    ) {
        repo.updateActiveStepProgress(jobId, step, stepPercent, detail)
        val overall = FindClipsRepository.computeOverallPercent(step, stepPercent)
        setProgressAsync(
            workDataOf(
                KEY_STEP to step.name,
                KEY_STEP_PERCENT to stepPercent,
                KEY_OVERALL_PERCENT to overall
            )
        )
        postProgressNotification(
            title = "Finding clips ($overall%)",
            content = if (!detail.isNullOrBlank()) "${step.label} · $detail" else step.label,
            progressPercent = overall
        )
    }

    private suspend fun tryPromoteForeground(title: String, content: String, progressPercent: Int) {
        try {
            setForeground(createForegroundInfo(title, content, progressPercent))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "FindClipsWorker.FGS",
                throwable = t,
                userMessage = "Background promotion notice: ${t.localizedMessage ?: "foreground unavailable"}",
                severity = AppErrorSeverity.WARNING,
                showBanner = false
            )
        }
    }

    private fun createForegroundInfo(title: String, content: String, progressPercent: Int): ForegroundInfo {
        val notif = buildProgressNotification(title, content, progressPercent)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            ForegroundInfo(
                NOTIF_PROGRESS_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            )
        } else if (Build.VERSION_CODES.Q <= Build.VERSION.SDK_INT) {
            ForegroundInfo(
                NOTIF_PROGRESS_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIF_PROGRESS_ID, notif)
        }
    }

    private fun postProgressNotification(title: String, content: String, progressPercent: Int) {
        try {
            ensureChannels()
            val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            mgr?.notify(NOTIF_PROGRESS_ID, buildProgressNotification(title, content, progressPercent))
        } catch (_: Throwable) {
        }
    }

    private fun postDoneNotification(videoName: String, clipCount: Int) {
        try {
            ensureChannels()
            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_FIND_CLIPS, true)
            }
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                NOTIF_DONE_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(applicationContext, CHANNEL_DONE_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Clips ready")
                .setContentText("Found $clipCount clip${if (clipCount == 1) "" else "s"} in $videoName")
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            mgr?.notify(NOTIF_DONE_ID, notif)
        } catch (t: Throwable) {
            AppErrorReporter.report("FindClipsWorker.notifyDone", t, "Failed to post notification", AppErrorSeverity.WARNING, showBanner = false)
        }
    }

    private fun postErrorNotification(videoName: String, errorMsg: String) {
        try {
            ensureChannels()
            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_FIND_CLIPS, true)
            }
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                NOTIF_DONE_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(applicationContext, CHANNEL_DONE_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Find Clips failed · $videoName")
                .setContentText(errorMsg)
                .setStyle(NotificationCompat.BigTextStyle().bigText(errorMsg))
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            mgr?.notify(NOTIF_DONE_ID, notif)
        } catch (_: Throwable) {
        }
    }

    private fun cancelProgressNotification() {
        try {
            val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            mgr?.cancel(NOTIF_PROGRESS_ID)
        } catch (_: Throwable) {
        }
    }

    private fun buildProgressNotification(
        title: String,
        content: String,
        progressPercent: Int
    ): Notification {
        ensureChannels()
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_FIND_CLIPS, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            NOTIF_PROGRESS_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(applicationContext, CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(content)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progressPercent.coerceIn(0, 100), false)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (mgr.getNotificationChannel(CHANNEL_PROGRESS_ID) == null) {
                mgr.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_PROGRESS_ID,
                        "Find Clips Progress",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Live progress while Find Clips analyzes your video"
                    }
                )
            }
            if (mgr.getNotificationChannel(CHANNEL_DONE_ID) == null) {
                mgr.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_DONE_ID,
                        "Find Clips Ready",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "Notifies when Find Clips finishes finding moments"
                    }
                )
            }
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "clip_farm_find_clips_work"
        const val EXTRA_OPEN_FIND_CLIPS = "open_find_clips_working"

        const val KEY_JOB_ID = "fc_job_id"
        const val KEY_VIDEO_URI = "fc_video_uri"
        const val KEY_VIDEO_NAME = "fc_video_name"
        const val KEY_VIDEO_DURATION_MS = "fc_video_duration_ms"
        const val KEY_CLIP_COUNT = "fc_clip_count"
        const val KEY_TRANSCRIPTION = "fc_transcription"
        const val KEY_CLIP_LENGTH = "fc_clip_length"
        const val KEY_WHISPER_MODEL_ID = "fc_whisper_model_id"

        const val KEY_STEP = "fc_step"
        const val KEY_STEP_PERCENT = "fc_step_percent"
        const val KEY_OVERALL_PERCENT = "fc_overall_percent"
        const val KEY_RESULT_COUNT = "fc_result_count"
        const val KEY_ERROR = "fc_error"

        private const val CHANNEL_PROGRESS_ID = "clip_farm_find_clips_progress"
        private const val CHANNEL_DONE_ID = "clip_farm_find_clips_done"
        private const val NOTIF_PROGRESS_ID = 4401
        private const val NOTIF_DONE_ID = 4402

        @Volatile
        internal var momentAnalyzerOverrideForTests: FindClipsMomentAnalyzer? = null

        @Volatile
        internal var cloudProviderOverrideForTests: CloudTranscriptionProvider? = null

        fun enqueue(
            context: Context,
            record: FindClipsJobRecord
        ) {
            val data: Data = workDataOf(
                KEY_JOB_ID to record.jobId,
                KEY_VIDEO_URI to record.videoUri,
                KEY_VIDEO_NAME to record.videoName,
                KEY_VIDEO_DURATION_MS to record.videoDurationMs,
                KEY_CLIP_COUNT to record.clipCount.name,
                KEY_TRANSCRIPTION to record.transcription.name,
                KEY_CLIP_LENGTH to record.clipLength.name,
                KEY_WHISPER_MODEL_ID to record.whisperModelId
            )
            val request = OneTimeWorkRequestBuilder<FindClipsWorker>()
                .setInputData(data)
                .addTag(UNIQUE_WORK_NAME)
                .build()

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
