package com.example.domain.transcription

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.repository.JobRepository
import com.example.domain.WhisperProvider
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CancellationException

/**
 * WorkManager CoroutineWorker that executes chunked 16 kHz mono on-device Whisper
 * transcription off the main thread so progress updates and partial results remain smooth.
 */
class OnDeviceTranscriptionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.failure()
        val clipId = inputData.getString(KEY_CLIP_ID) ?: return Result.failure()
        val sourceUri = inputData.getString(KEY_SOURCE_URI) ?: return Result.failure()
        val paddedStartMs = inputData.getLong(KEY_PADDED_START_MS, 0L)
        val paddedEndMs = inputData.getLong(KEY_PADDED_END_MS, 0L)
        val languageCode = inputData.getString(KEY_LANGUAGE_CODE) ?: TranscriptionLanguages.AUTO_DETECT_CODE
        val customWords = inputData.getString(KEY_CUSTOM_WORDS).orEmpty()
        val modelQuality = inputData.getString(KEY_MODEL_QUALITY) ?: "fast"

        val modelManager = WhisperModelManager(applicationContext)
        modelManager.selectModel(modelQuality)
        val whisperProvider = WhisperProvider(applicationContext, modelManager)
        val jobRepository = JobRepository(applicationContext)

        return try {
            val result = whisperProvider.transcribeDetailed(
                clipAudioRange = ClipAudioRange(sourceUri, paddedStartMs, paddedEndMs),
                languageCode = languageCode,
                customWords = customWords,
                onProgressUpdate = { update ->
                    setProgressAsync(
                        workDataOf(
                            KEY_PROGRESS_FLOAT to update.overallProgress,
                            KEY_STAGE_NAME to update.stage.label,
                            KEY_TRANSCRIBED_SEC to update.transcribedAudioSec,
                            KEY_TOTAL_SEC to update.totalAudioSec
                        )
                    )
                }
            )

            val job = jobRepository.recentProjects.value.find { it.id == jobId }
                ?: jobRepository.currentJob.value?.takeIf { it.id == jobId }
            if (job != null) {
                val targetClip = job.clips.find { it.id == clipId }
                if (targetClip != null) {
                    val taggedWords = SentenceSnapper.tagWordsForClipBounds(
                        wordsRelativeToPaddedStart = result.words,
                        paddedStartMs = paddedStartMs,
                        clipStartMs = targetClip.startMs,
                        clipEndMs = targetClip.endMs
                    )
                    val updatedClip = targetClip.copy(
                        words = taggedWords,
                        detectedLanguageCode = result.detectedLanguageCode,
                        detectedLanguageConfidence = result.languageConfidence
                    )
                    val updatedJob = job.copy(
                        clips = job.clips.map { if (it.id == clipId) updatedClip else it }
                    )
                    jobRepository.saveImmediately(updatedJob)
                }
            }
            Result.success(
                workDataOf(
                    KEY_WORD_COUNT to result.words.size,
                    KEY_DETECTED_LANG to (result.detectedLanguageCode ?: ""),
                    KEY_LANG_CONFIDENCE to (result.languageConfidence ?: -1f)
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val msg = t.localizedMessage ?: "On-device transcription failed"
            AppErrorReporter.report("OnDeviceTranscriptionWorker", t, msg, AppErrorSeverity.ERROR, showBanner = true)
            Result.failure(workDataOf(KEY_ERROR_MESSAGE to msg))
        } finally {
            whisperProvider.releaseModelContext()
        }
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

        const val KEY_PROGRESS_FLOAT = "progress_float"
        const val KEY_STAGE_NAME = "stage_name"
        const val KEY_TRANSCRIBED_SEC = "transcribed_sec"
        const val KEY_TOTAL_SEC = "total_sec"
        const val KEY_WORD_COUNT = "word_count"
        const val KEY_DETECTED_LANG = "detected_lang"
        const val KEY_LANG_CONFIDENCE = "lang_confidence"
        const val KEY_ERROR_MESSAGE = "error_message"
    }
}
