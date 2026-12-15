package com.example.domain.transcription

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.MainActivity
import com.example.R
import com.example.data.repository.JobRepository
import com.example.domain.WhisperProvider
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.GeminiClipAnalysis
import com.example.domain.model.Word
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.UUID

/**
 * WorkManager CoroutineWorker that executes chunked 16 kHz mono on-device Whisper
 * transcription as expedited foreground work with a visible notification so transcription
 * continues reliably when the user leaves the app.
 */
class OnDeviceTranscriptionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val jobId = inputData.getString(KEY_JOB_ID).orEmpty()
        val clipId = inputData.getString(KEY_CLIP_ID).orEmpty()
        return createForegroundInfo(
            notifId = notificationIdForWork(jobId, clipId),
            contentText = NOTIFICATION_TEXT,
            progressPercent = 0,
            isGranular = false
        )
    }

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.failure()
        val clipId = inputData.getString(KEY_CLIP_ID) ?: return Result.failure()
        val sourceUri = inputData.getString(KEY_SOURCE_URI) ?: return Result.failure()
        val paddedStartMs = inputData.getLong(KEY_PADDED_START_MS, 0L)
        val paddedEndMs = inputData.getLong(KEY_PADDED_END_MS, 0L)
        val languageCode = inputData.getString(KEY_LANGUAGE_CODE) ?: TranscriptionLanguages.AUTO_DETECT_CODE
        val customWords = inputData.getString(KEY_CUSTOM_WORDS).orEmpty()
        val modelQuality = inputData.getString(KEY_MODEL_QUALITY) ?: "fast"
        val inputSourceHash = inputData.getString(KEY_EXPECTED_SOURCE_HASH).orEmpty()
        val inputTranscriptHash = inputData.getString(KEY_EXPECTED_TRANSCRIPT_HASH).orEmpty()

        val notifId = notificationIdForWork(jobId, clipId)
        tryPromoteForeground(
            notifId = notifId,
            contentText = NOTIFICATION_TEXT,
            progressPercent = 0,
            isGranular = false
        )

        val modelManager = WhisperModelManager(applicationContext)
        modelManager.selectModel(modelQuality, persist = false)
        val whisperProvider = WhisperProvider(applicationContext, modelManager)
        whisperProviderOverrideForTests?.get()?.copyTestHooksTo(whisperProvider)
        val jobRepository = JobRepository(applicationContext)

        val totalAudioSec = ((paddedEndMs - paddedStartMs).coerceAtLeast(100L) / 1000f).coerceAtLeast(0.1f)
        setProgress(
            workDataOf(
                KEY_JOB_ID to jobId,
                KEY_CLIP_ID to clipId,
                KEY_PROGRESS_FLOAT to 0f,
                KEY_STAGE_NAME to TranscriptionStage.EXTRACT_AUDIO.label,
                KEY_STAGE_ENUM to TranscriptionStage.EXTRACT_AUDIO.name,
                KEY_TRANSCRIBED_SEC to 0f,
                KEY_TOTAL_SEC to totalAudioSec,
                KEY_IS_GRANULAR to true
            )
        )

        val partialWordsChannel = Channel<List<Word>>(Channel.CONFLATED)

        return try {
            val result = coroutineScope {
                val partialSaverJob = launch {
                    for (rawPartial in partialWordsChannel) {
                        val latestJob = jobRepository.findPersistedJobById(jobId) ?: continue
                        val targetClip = latestJob.clips.find { it.id == clipId } ?: continue
                        if (targetClip.hasManualTranscriptEdits) continue
                        val taggedPartial = SentenceSnapper.tagWordsForClipBounds(
                            wordsRelativeToPaddedStart = rawPartial,
                            paddedStartMs = paddedStartMs,
                            clipStartMs = targetClip.startMs,
                            clipEndMs = targetClip.endMs
                        )
                        val updatedJob = latestJob.copy(
                            clips = latestJob.clips.map { c ->
                                if (c.id == clipId && !c.hasManualTranscriptEdits) {
                                    c.copy(words = taggedPartial)
                                } else c
                            }
                        )
                        jobRepository.saveBackgroundJobUpdate(updatedJob)
                    }
                }

                try {
                    val transcriptionResult = whisperProvider.transcribeDetailed(
                        clipAudioRange = ClipAudioRange(sourceUri, paddedStartMs, paddedEndMs),
                        languageCode = languageCode,
                        customWords = customWords,
                        onProgressUpdate = { update ->
                            update.partialWords?.let { partial ->
                                partialWordsChannel.trySend(partial)
                            }
                            val clamped = update.overallProgress.coerceIn(0f, 1f)
                            val pct = (clamped * 100f).toInt().coerceIn(0, 100)
                            setProgressAsync(
                                workDataOf(
                                    KEY_JOB_ID to jobId,
                                    KEY_CLIP_ID to clipId,
                                    KEY_PROGRESS_FLOAT to clamped,
                                    KEY_STAGE_NAME to update.stage.label,
                                    KEY_STAGE_ENUM to update.stage.name,
                                    KEY_TRANSCRIBED_SEC to update.transcribedAudioSec,
                                    KEY_TOTAL_SEC to update.totalAudioSec,
                                    KEY_IS_GRANULAR to update.isGranular
                                )
                            )
                            updateNotificationOnly(
                                notifId = notifId,
                                contentText = "${update.stage.label} · $pct%",
                                progressPercent = pct,
                                isGranular = update.isGranular
                            )
                        }
                    )
                    partialWordsChannel.close()
                    partialSaverJob.join()
                    transcriptionResult
                } catch (t: Throwable) {
                    partialWordsChannel.close()
                    partialSaverJob.cancel()
                    throw t
                }
            }

            val job = jobRepository.findPersistedJobById(jobId)
            if (job != null) {
                val targetClip = job.clips.find { it.id == clipId }
                if (targetClip != null) {
                    val taggedWords = SentenceSnapper.tagWordsForClipBounds(
                        wordsRelativeToPaddedStart = result.words,
                        paddedStartMs = paddedStartMs,
                        clipStartMs = targetClip.startMs,
                        clipEndMs = targetClip.endMs
                    )
                    val resolvedSourceHash = inputSourceHash.ifBlank {
                        JobDependencyMap.computeSourceHash(job.sourceUri, targetClip)
                    }
                    val resolvedTranscriptHash = inputTranscriptHash.ifBlank {
                        JobDependencyMap.computeTranscriptHash(job.sourceUri, targetClip, job.settings)
                    }
                    val updatedClip = targetClip.copy(
                        words = taggedWords,
                        sourceHash = resolvedSourceHash,
                        transcriptHash = resolvedTranscriptHash,
                        hasManualTranscriptEdits = false,
                        detectedLanguageCode = result.detectedLanguageCode,
                        detectedLanguageConfidence = result.languageConfidence,
                        geminiAnalysis = GeminiClipAnalysis()
                    )
                    val updatedJob = job.copy(
                        clips = job.clips.map { if (it.id == clipId) updatedClip else it }
                    )
                    jobRepository.saveBackgroundJobUpdate(updatedJob)
                }
            }

            AppErrorReporter.resolve("WhisperProvider")
            AppErrorReporter.resolve("WhisperModelManager")
            AppErrorReporter.resolve("AudioExtractor")
            AppErrorReporter.resolve("WhisperNative")

            val diag = whisperProvider.lastDiagnostics
            Result.success(
                workDataOf(
                    KEY_JOB_ID to jobId,
                    KEY_CLIP_ID to clipId,
                    KEY_WORD_COUNT to result.words.size,
                    KEY_DETECTED_LANG to (result.detectedLanguageCode ?: ""),
                    KEY_LANG_CONFIDENCE to (result.languageConfidence ?: -1f),
                    KEY_DIAG_SPEED_RATIO to (diag?.speedRatio ?: 0f),
                    KEY_DIAG_MODEL_USED to (diag?.modelUsed ?: modelQuality),
                    KEY_DIAG_PEAK_MEM_MB to (diag?.peakMemoryMb ?: 0L)
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (memEx: com.example.domain.WhisperModelMemoryException) {
            val msg = memEx.message ?: "Not enough memory to load Medium model. Switched back to Small."
            AppErrorReporter.report("OnDeviceTranscriptionWorker", memEx, msg, AppErrorSeverity.ERROR, showBanner = true)
            Result.failure(
                workDataOf(
                    KEY_JOB_ID to jobId,
                    KEY_CLIP_ID to clipId,
                    KEY_ERROR_MESSAGE to msg,
                    KEY_FAILED_MODEL_ID to memEx.modelId,
                    KEY_FALLBACK_MODEL_ID to memEx.fallbackModelId
                )
            )
        } catch (loadEx: com.example.domain.WhisperModelLoadException) {
            val msg = loadEx.message ?: "Failed to load speech model"
            AppErrorReporter.report("OnDeviceTranscriptionWorker", loadEx, msg, AppErrorSeverity.ERROR, showBanner = true)
            Result.failure(
                workDataOf(
                    KEY_JOB_ID to jobId,
                    KEY_CLIP_ID to clipId,
                    KEY_ERROR_MESSAGE to msg,
                    KEY_FAILED_MODEL_ID to loadEx.modelId,
                    KEY_FALLBACK_MODEL_ID to loadEx.previousModelId
                )
            )
        } catch (t: Throwable) {
            val msg = t.localizedMessage?.takeIf { it.isNotBlank() } ?: "On-device transcription failed"
            AppErrorReporter.report("OnDeviceTranscriptionWorker", t, msg, AppErrorSeverity.ERROR, showBanner = true)
            Result.failure(
                workDataOf(
                    KEY_JOB_ID to jobId,
                    KEY_CLIP_ID to clipId,
                    KEY_ERROR_MESSAGE to msg
                )
            )
        } finally {
            whisperProvider.releaseModelContext()
        }
    }

    private suspend fun tryPromoteForeground(
        notifId: Int,
        contentText: String,
        progressPercent: Int,
        isGranular: Boolean
    ) {
        try {
            setForeground(createForegroundInfo(notifId, contentText, progressPercent, isGranular))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val message = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && t is ForegroundServiceStartNotAllowedException) {
                "Foreground caption notification blocked by system: ${t.localizedMessage ?: "restricted"}"
            } else {
                "Caption notification notice: ${t.localizedMessage ?: "foreground unavailable"}"
            }
            AppErrorReporter.report(
                source = "OnDeviceTranscriptionWorker.FGS",
                throwable = t,
                userMessage = message,
                severity = AppErrorSeverity.WARNING,
                showBanner = false
            )
        }
    }

    private fun updateNotificationOnly(
        notifId: Int,
        contentText: String,
        progressPercent: Int,
        isGranular: Boolean
    ) {
        try {
            ensureNotificationChannel()
            val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            mgr?.notify(notifId, buildNotification(contentText, progressPercent, isGranular))
        } catch (_: Throwable) {
        }
    }

    private fun createForegroundInfo(
        notifId: Int,
        contentText: String,
        progressPercent: Int,
        isGranular: Boolean
    ): ForegroundInfo {
        ensureNotificationChannel()
        val notification = buildNotification(contentText, progressPercent, isGranular)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            ForegroundInfo(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, notification)
        }
    }

    private fun buildNotification(
        contentText: String,
        progressPercent: Int,
        isGranular: Boolean
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = runCatching {
            WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        }.getOrNull()

        val clamped = progressPercent.coerceIn(0, 100)
        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle(NOTIFICATION_TEXT)
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setProgress(100, clamped, !isGranular)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)

        if (cancelIntent != null) {
            builder.addAction(0, "Cancel", cancelIntent)
        }
        return builder.build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Clip Farm Captions",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows progress while generating captions on-device"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun notificationIdForWork(jobId: String, clipId: String): Int {
        val key = "${jobId}_$clipId"
        return BASE_NOTIFICATION_ID + ((key.hashCode() and 0x7FFFFFFF) % 1000)
    }

    companion object {
        const val KEY_JOB_ID = "job_id"
        const val KEY_CLIP_ID = "clip_id"
        const val KEY_SOURCE_URI = "source_uri"
        const val KEY_PADDED_START_MS = "padded_start_ms"
        const val KEY_PADDED_END_MS = "padded_end_ms"
        const val KEY_LANGUAGE_CODE = "language_code"
        const val KEY_CUSTOM_WORDS = "custom_words"
        const val KEY_MODEL_QUALITY = "model_quality"
        const val KEY_EXPECTED_SOURCE_HASH = "expected_source_hash"
        const val KEY_EXPECTED_TRANSCRIPT_HASH = "expected_transcript_hash"

        const val KEY_PROGRESS_FLOAT = "progress_float"
        const val KEY_STAGE_NAME = "stage_name"
        const val KEY_STAGE_ENUM = "stage_enum"
        const val KEY_TRANSCRIBED_SEC = "transcribed_sec"
        const val KEY_TOTAL_SEC = "total_sec"
        const val KEY_IS_GRANULAR = "is_granular"
        const val KEY_WORD_COUNT = "word_count"
        const val KEY_DETECTED_LANG = "detected_lang"
        const val KEY_LANG_CONFIDENCE = "lang_confidence"
        const val KEY_ERROR_MESSAGE = "error_message"
        const val KEY_FAILED_MODEL_ID = "failed_model_id"
        const val KEY_FALLBACK_MODEL_ID = "fallback_model_id"
        const val KEY_DIAG_SPEED_RATIO = "diag_speed_ratio"
        const val KEY_DIAG_MODEL_USED = "diag_model_used"
        const val KEY_DIAG_PEAK_MEM_MB = "diag_peak_mem_mb"

        const val NOTIFICATION_TEXT = "Generating captions…"
        const val TAG_ON_DEVICE_TRANSCRIPTION = "on_device_transcription"
        private const val CHANNEL_ID = "clip_farm_transcription_worker_channel"
        private const val BASE_NOTIFICATION_ID = 4000

        @VisibleForTesting
        @Volatile
        internal var whisperProviderOverrideForTests: WeakReference<WhisperProvider>? = null

        fun uniqueWorkName(jobId: String, clipId: String): String =
            "on_device_transcription_${jobId}_$clipId"

        fun enqueue(
            context: Context,
            jobId: String,
            clipId: String,
            sourceUri: String,
            paddedStartMs: Long,
            paddedEndMs: Long,
            languageCode: String,
            customWords: String,
            modelQuality: String,
            expectedSourceHash: String,
            expectedTranscriptHash: String
        ): UUID {
            val input = workDataOf(
                KEY_JOB_ID to jobId,
                KEY_CLIP_ID to clipId,
                KEY_SOURCE_URI to sourceUri,
                KEY_PADDED_START_MS to paddedStartMs,
                KEY_PADDED_END_MS to paddedEndMs,
                KEY_LANGUAGE_CODE to languageCode,
                KEY_CUSTOM_WORDS to customWords,
                KEY_MODEL_QUALITY to modelQuality,
                KEY_EXPECTED_SOURCE_HASH to expectedSourceHash,
                KEY_EXPECTED_TRANSCRIPT_HASH to expectedTranscriptHash
            )
            val request = OneTimeWorkRequestBuilder<OnDeviceTranscriptionWorker>()
                .setInputData(input)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .addTag(TAG_ON_DEVICE_TRANSCRIPTION)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                uniqueWorkName(jobId, clipId),
                ExistingWorkPolicy.REPLACE,
                request
            )
            return request.id
        }

        fun cancelWork(context: Context, jobId: String, clipId: String) {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(uniqueWorkName(jobId, clipId))
        }

        fun cancelAllWork(context: Context) {
            WorkManager.getInstance(context.applicationContext)
                .cancelAllWorkByTag(TAG_ON_DEVICE_TRANSCRIPTION)
        }
    }
}

