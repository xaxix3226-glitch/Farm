package com.example.domain.caption

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.repository.JobRepository
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.GeminiClipAnalysis
import com.example.util.ApiKeyErrorFormatter
import com.example.util.AppErrorReporter
import com.example.util.NetworkMonitor
import com.example.util.SecureApiKeyStore
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker that resumes an interrupted Gemini transcript analysis request when the
 * app was backgrounded or closed mid-request and connectivity is available.
 */
class GeminiAnalysisWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID)?.takeIf { it.isNotBlank() } ?: return Result.failure()
        val clipId = inputData.getString(KEY_CLIP_ID)?.takeIf { it.isNotBlank() } ?: return Result.failure()
        val expectedHash = inputData.getString(KEY_EXPECTED_HASH)

        val jobRepository = JobRepository(applicationContext)
        val job = jobRepository.findJobById(jobId) ?: return Result.success()
        val clip = job.clips.find { it.id == clipId } ?: return Result.success()

        // If already finished on disk while queued, nothing left to do
        if (clip.geminiAnalysis.status == GeminiAnalysisStatus.READY) {
            return Result.success()
        }
        val visibleWords = clip.words.filter { !it.outsideClip }
        if (visibleWords.size < GeminiClipAnalyzer.MIN_WORDS_FOR_SUGGESTIONS) {
            val tooShort = clip.copy(
                geminiAnalysis = GeminiClipAnalysis(
                    status = GeminiAnalysisStatus.ERROR,
                    errorMessage = "Clip too short for suggestions",
                    analyzedTranscriptHash = expectedHash ?: clip.transcriptHash
                )
            )
            jobRepository.saveBackgroundJobUpdate(
                job.copy(clips = job.clips.map { if (it.id == clipId) tooShort else it })
            )
            return Result.success()
        }

        val keyStore = SecureApiKeyStore(applicationContext)
        val apiKey = keyStore.getGeminiApiKey().trim()
        if (apiKey.isEmpty()) {
            val missing = clip.copy(
                geminiAnalysis = GeminiClipAnalysis(
                    status = GeminiAnalysisStatus.MISSING_KEY,
                    errorMessage = "Add your Gemini API key in Settings",
                    analyzedTranscriptHash = expectedHash ?: clip.transcriptHash
                )
            )
            jobRepository.saveBackgroundJobUpdate(
                job.copy(clips = job.clips.map { if (it.id == clipId) missing else it })
            )
            return Result.success()
        }

        val networkMonitor = NetworkMonitor(applicationContext)
        val analyzer = analyzerOverrideForTests ?: GeminiClipAnalyzer(
            endpointUrl = testEndpointUrlOverride ?: GeminiClipAnalyzer.DEFAULT_ENDPOINT_URL,
            isOnlineProvider = { networkMonitor.isOnline() }
        )

        val languageHint = clip.detectedLanguageCode ?: job.settings.captionSettings.languageCode
        return try {
            val outcome = analyzer.analyzeClipTranscript(clip.words, languageHint, apiKey)
            val updatedClip = when (outcome) {
                is GeminiAnalysisOutcome.MissingKey -> clip.copy(
                    geminiAnalysis = GeminiClipAnalysis(
                        status = GeminiAnalysisStatus.MISSING_KEY,
                        errorMessage = outcome.message,
                        analyzedTranscriptHash = expectedHash ?: clip.transcriptHash
                    )
                )
                is GeminiAnalysisOutcome.Error -> {
                    val safeMsg = ApiKeyErrorFormatter.redactApiKeys(outcome.message, apiKey)
                    val retryAfterEpoch = if (outcome.isQuotaExceeded && outcome.retryDelayMs != null && outcome.retryDelayMs > 0L) {
                        System.currentTimeMillis() + outcome.retryDelayMs
                    } else null
                    if (outcome.isOffline) {
                        val offlineClip = clip.copy(
                            geminiAnalysis = GeminiClipAnalysis(
                                status = GeminiAnalysisStatus.ERROR,
                                errorMessage = "No internet",
                                analyzedTranscriptHash = expectedHash ?: clip.transcriptHash
                            )
                        )
                        jobRepository.saveBackgroundJobUpdate(
                            job.copy(clips = job.clips.map { if (it.id == clipId) offlineClip else it })
                        )
                        return Result.retry()
                    }
                    clip.copy(
                        geminiAnalysis = GeminiClipAnalysis(
                            status = GeminiAnalysisStatus.ERROR,
                            errorMessage = safeMsg,
                            analyzedTranscriptHash = expectedHash ?: clip.transcriptHash,
                            retryAfterEpochMs = retryAfterEpoch
                        )
                    )
                }
                is GeminiAnalysisOutcome.Success -> GeminiAnalysisMerger.mergeSuccess(
                    targetClip = clip,
                    expectedTranscriptHash = expectedHash ?: clip.transcriptHash,
                    result = outcome.result
                )
            }

            jobRepository.saveBackgroundJobUpdate(
                job.copy(clips = job.clips.map { if (it.id == clipId) updatedClip else it })
            )
            Result.success()
        } catch (t: Throwable) {
            val safeErr = ApiKeyErrorFormatter.redactApiKeys(
                t.localizedMessage?.takeIf { it.isNotBlank() } ?: "Gemini analysis failed.",
                apiKey
            )
            AppErrorReporter.report("GeminiAnalysisWorker", t, safeErr)
            val errClip = clip.copy(
                geminiAnalysis = GeminiClipAnalysis(
                    status = GeminiAnalysisStatus.ERROR,
                    errorMessage = safeErr,
                    analyzedTranscriptHash = expectedHash ?: clip.transcriptHash
                )
            )
            jobRepository.saveBackgroundJobUpdate(
                job.copy(clips = job.clips.map { if (it.id == clipId) errClip else it })
            )
            Result.success()
        } finally {
            networkMonitor.unregister()
        }
    }

    companion object {
        const val KEY_JOB_ID = "gemini_job_id"
        const val KEY_CLIP_ID = "gemini_clip_id"
        const val KEY_EXPECTED_HASH = "gemini_expected_hash"
        const val TAG_GEMINI_ANALYSIS = "gemini_analysis"

        @Volatile
        internal var testEndpointUrlOverride: String? = null

        @Volatile
        internal var analyzerOverrideForTests: GeminiClipAnalyzer? = null

        fun uniqueWorkName(jobId: String, clipId: String): String =
            "gemini_analysis_${jobId}_$clipId"

        fun enqueueResumeWork(
            context: Context,
            jobId: String,
            clipId: String,
            expectedHash: String?,
            initialDelayMs: Long = 0L,
            policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP
        ) {
            val data = Data.Builder()
                .putString(KEY_JOB_ID, jobId)
                .putString(KEY_CLIP_ID, clipId)
                .apply {
                    if (!expectedHash.isNullOrBlank()) {
                        putString(KEY_EXPECTED_HASH, expectedHash)
                    }
                }
                .build()

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val builder = OneTimeWorkRequestBuilder<GeminiAnalysisWorker>()
                .setInputData(data)
                .setConstraints(constraints)
                .addTag(TAG_GEMINI_ANALYSIS)

            if (initialDelayMs > 0L) {
                builder.setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            }

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(uniqueWorkName(jobId, clipId), policy, builder.build())
        }

        fun cancelWork(context: Context, jobId: String, clipId: String) {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(uniqueWorkName(jobId, clipId))
        }
    }
}
