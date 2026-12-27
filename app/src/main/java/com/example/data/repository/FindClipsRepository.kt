package com.example.data.repository

import android.content.Context
import com.example.domain.findclips.FindClipsDiagnostics
import com.example.domain.findclips.FindClipsJobRecord
import com.example.domain.findclips.FindClipsJobStatus
import com.example.domain.findclips.FindClipsStep
import com.example.domain.findclips.FindClipsStepProgress
import com.example.domain.findclips.FindClipsStepStatus
import com.example.domain.findclips.FindClipsTranscriptionOption
import com.example.domain.findclips.FoundClipCandidate
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Persists Find Clips preferences (remembered transcription choice) and live background job state.
 */
class FindClipsRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val stateFile = File(appContext.filesDir, STATE_FILE_NAME)
    private val diagnosticsFile = File(appContext.filesDir, DIAGNOSTICS_FILE_NAME)

    init {
        ensureLoaded()
    }

    val jobRecord: StateFlow<FindClipsJobRecord> = sharedState.asStateFlow()
    val diagnostics: StateFlow<FindClipsDiagnostics?> = sharedDiagnostics.asStateFlow()

    fun getLastTranscriptionOption(): FindClipsTranscriptionOption {
        val raw = prefs.getString(KEY_LAST_TRANSCRIPTION, null)
        return FindClipsTranscriptionOption.entries.find { it.name == raw }
            ?: FindClipsTranscriptionOption.ON_DEVICE
    }

    fun setLastTranscriptionOption(option: FindClipsTranscriptionOption) {
        prefs.edit().putString(KEY_LAST_TRANSCRIPTION, option.name).apply()
    }

    fun currentRecord(): FindClipsJobRecord {
        ensureLoaded()
        return sharedState.value
    }

    fun saveRecord(record: FindClipsJobRecord) {
        synchronized(stateLock) {
            sharedState.value = record
            writeRecordToDiskLocked(record)
        }
    }

    fun currentDiagnostics(): FindClipsDiagnostics? {
        ensureLoaded()
        return sharedDiagnostics.value
    }

    fun saveDiagnostics(diagnostics: FindClipsDiagnostics) {
        synchronized(stateLock) {
            sharedDiagnostics.value = diagnostics
            writeDiagnosticsToDiskLocked(diagnostics)
        }
    }

    fun clearDiagnostics() {
        synchronized(stateLock) {
            sharedDiagnostics.value = null
            if (diagnosticsFile.exists()) {
                diagnosticsFile.delete()
            }
        }
    }

    fun updateActiveStepProgress(
        jobId: String,
        activeStep: FindClipsStep,
        stepPercent: Int,
        detail: String? = null
    ) {
        synchronized(stateLock) {
            val current = sharedState.value
            if (current.jobId != jobId || current.status != FindClipsJobStatus.RUNNING) return
            val clampedStepPct = stepPercent.coerceIn(0, 100)
            val updatedSteps = current.steps.map { item ->
                when {
                    item.step.ordinal < activeStep.ordinal -> item.copy(
                        status = FindClipsStepStatus.DONE,
                        progressPercent = 100,
                        detail = null
                    )
                    item.step == activeStep -> item.copy(
                        status = FindClipsStepStatus.RUNNING,
                        progressPercent = clampedStepPct,
                        detail = detail
                    )
                    else -> item.copy(
                        status = FindClipsStepStatus.WAITING,
                        progressPercent = 0,
                        detail = null
                    )
                }
            }
            val overall = computeOverallPercent(activeStep, clampedStepPct)
            val next = current.copy(
                currentStep = activeStep,
                steps = updatedSteps,
                overallProgressPercent = maxOf(current.overallProgressPercent, overall).coerceIn(0, 99),
                updatedAtMs = System.currentTimeMillis()
            )
            sharedState.value = next
            writeRecordToDiskLocked(next)
        }
    }

    fun markCompleted(
        jobId: String,
        candidates: List<FoundClipCandidate>,
        targetClipCount: Int = 0,
        shortfallReasons: List<String> = emptyList(),
        followUpError: String? = null
    ) {
        synchronized(stateLock) {
            val current = sharedState.value
            if (current.jobId != jobId) return
            val doneSteps = FindClipsStep.entries.map {
                FindClipsStepProgress(
                    step = it,
                    status = FindClipsStepStatus.DONE,
                    progressPercent = 100
                )
            }
            val next = current.copy(
                status = FindClipsJobStatus.COMPLETED,
                overallProgressPercent = 100,
                currentStep = FindClipsStep.PICKING_MOMENTS,
                steps = doneSteps,
                errorMessage = null,
                isKeyError = false,
                candidates = candidates,
                targetClipCount = targetClipCount,
                shortfallReasons = shortfallReasons,
                followUpError = followUpError,
                updatedAtMs = System.currentTimeMillis()
            )
            sharedState.value = next
            writeRecordToDiskLocked(next)
        }
    }

    fun markFailed(
        jobId: String,
        failedStep: FindClipsStep,
        message: String,
        isKeyError: Boolean = false
    ) {
        synchronized(stateLock) {
            val current = sharedState.value
            if (current.jobId != jobId) return
            val updatedSteps = current.steps.map { item ->
                when {
                    item.step.ordinal < failedStep.ordinal -> item.copy(
                        status = FindClipsStepStatus.DONE,
                        progressPercent = 100
                    )
                    item.step == failedStep -> item.copy(
                        status = FindClipsStepStatus.ERROR,
                        detail = message
                    )
                    else -> item.copy(
                        status = FindClipsStepStatus.WAITING,
                        progressPercent = 0
                    )
                }
            }
            val next = current.copy(
                status = FindClipsJobStatus.FAILED,
                currentStep = failedStep,
                steps = updatedSteps,
                errorMessage = message,
                isKeyError = isKeyError,
                updatedAtMs = System.currentTimeMillis()
            )
            sharedState.value = next
            writeRecordToDiskLocked(next)
        }
    }

    fun markCancelled(jobId: String? = null) {
        synchronized(stateLock) {
            val current = sharedState.value
            if (jobId != null && current.jobId != jobId) return
            val next = current.copy(
                status = FindClipsJobStatus.CANCELLED,
                errorMessage = null,
                isKeyError = false,
                updatedAtMs = System.currentTimeMillis()
            )
            sharedState.value = next
            writeRecordToDiskLocked(next)
        }
    }

    fun resetToIdle() {
        synchronized(stateLock) {
            val next = FindClipsJobRecord(
                transcription = getLastTranscriptionOption()
            )
            sharedState.value = next
            writeRecordToDiskLocked(next)
        }
    }

    fun updateCandidateRange(
        momentId: String,
        newStartMs: Long,
        newEndMs: Long
    ) {
        synchronized(stateLock) {
            val current = sharedState.value
            val maxDur = current.videoDurationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
            var changed = false
            val updatedCandidates = current.candidates.map { cand ->
                if (cand.id != momentId) return@map cand
                val clampedStart = newStartMs.coerceIn(0L, (maxDur - 3_000L).coerceAtLeast(0L))
                val clampedEnd = newEndMs.coerceIn(clampedStart + 3_000L, maxDur)
                if (clampedStart == cand.startMs && clampedEnd == cand.endMs) {
                    cand
                } else {
                    changed = true
                    val remapped = com.example.domain.transcription.SentenceSnapper.remapWordsForNewBounds(
                        words = cand.words,
                        oldStartMs = cand.startMs,
                        newStartMs = clampedStart,
                        newEndMs = clampedEnd
                    )
                    cand.copy(
                        startMs = clampedStart,
                        endMs = clampedEnd,
                        words = remapped
                    )
                }
            }
            if (!changed) return
            val next = current.copy(
                candidates = updatedCandidates,
                updatedAtMs = System.currentTimeMillis()
            )
            sharedState.value = next
            writeRecordToDiskLocked(next)
        }
    }

    fun selectCandidateHook(momentId: String, hookText: String) {
        val clean = hookText.trim()
        if (clean.isEmpty()) return
        synchronized(stateLock) {
            val current = sharedState.value
            var changed = false
            val updated = current.candidates.map { cand ->
                if (cand.id == momentId && cand.chosenHook != clean) {
                    changed = true
                    cand.copy(chosenHook = clean)
                } else cand
            }
            if (!changed) return
            val next = current.copy(
                candidates = updated,
                updatedAtMs = System.currentTimeMillis()
            )
            sharedState.value = next
            writeRecordToDiskLocked(next)
        }
    }

    fun discardCandidate(momentId: String) {
        updateCandidateStatus(
            momentId = momentId,
            status = com.example.domain.findclips.FoundMomentStatus.DISCARDED
        )
    }

    fun undoDiscardCandidate(momentId: String) {
        updateCandidateStatus(
            momentId = momentId,
            status = com.example.domain.findclips.FoundMomentStatus.OPEN
        )
    }

    fun markCandidateExported(
        jobId: String? = null,
        momentId: String,
        exportedUri: String?,
        exportedFilePath: String? = null
    ) {
        synchronized(stateLock) {
            val current = sharedState.value
            if (!jobId.isNullOrBlank() && current.jobId.isNotBlank() && current.jobId != jobId) {
                return
            }
            var changed = false
            val updated = current.candidates.map { cand ->
                if (cand.id == momentId) {
                    changed = true
                    cand.copy(
                        momentStatus = com.example.domain.findclips.FoundMomentStatus.EXPORTED,
                        exportedUri = exportedUri?.takeIf { it.isNotBlank() } ?: cand.exportedUri,
                        exportedFilePath = exportedFilePath?.takeIf { it.isNotBlank() } ?: cand.exportedFilePath
                    )
                } else cand
            }
            if (!changed) return
            val next = current.copy(
                candidates = updated,
                updatedAtMs = System.currentTimeMillis()
            )
            sharedState.value = next
            writeRecordToDiskLocked(next)
        }
    }

    private fun updateCandidateStatus(
        momentId: String,
        status: com.example.domain.findclips.FoundMomentStatus
    ) {
        synchronized(stateLock) {
            val current = sharedState.value
            var changed = false
            val updated = current.candidates.map { cand ->
                if (cand.id == momentId && cand.momentStatus != status) {
                    changed = true
                    cand.copy(momentStatus = status)
                } else cand
            }
            if (!changed) return
            val next = current.copy(
                candidates = updated,
                updatedAtMs = System.currentTimeMillis()
            )
            sharedState.value = next
            writeRecordToDiskLocked(next)
        }
    }

    /**
     * Reconciles a stale RUNNING state on fresh app launch if WorkManager has no active worker.
     */
    fun reloadFromDisk(): FindClipsJobRecord {
        synchronized(stateLock) {
            val loaded = readRecordFromDiskLocked()
            if (loaded != null) {
                sharedState.value = loaded
            }
            sharedDiagnostics.value = readDiagnosticsFromDiskLocked()
            return sharedState.value
        }
    }

    private fun ensureLoaded() {
        synchronized(stateLock) {
            if (!loadedFromDisk || lastFilesDirPath != appContext.filesDir.absolutePath) {
                val disk = readRecordFromDiskLocked()
                sharedState.value = disk ?: FindClipsJobRecord(
                    transcription = getLastTranscriptionOption()
                )
                sharedDiagnostics.value = readDiagnosticsFromDiskLocked()
                loadedFromDisk = true
                lastFilesDirPath = appContext.filesDir.absolutePath
            }
        }
    }

    private fun readRecordFromDiskLocked(): FindClipsJobRecord? {
        if (!stateFile.exists()) return null
        return try {
            val raw = stateFile.readText()
            if (raw.isBlank()) null else json.decodeFromString<FindClipsJobRecord>(raw)
        } catch (e: Exception) {
            AppErrorReporter.report(
                source = "FindClipsRepository.read",
                throwable = e,
                userMessage = "Failed reading Find Clips state: ${e.localizedMessage}",
                severity = AppErrorSeverity.WARNING,
                showBanner = false
            )
            null
        }
    }

    private fun writeRecordToDiskLocked(record: FindClipsJobRecord) {
        try {
            val tmp = File(appContext.filesDir, "$STATE_FILE_NAME.tmp")
            tmp.writeText(json.encodeToString(record))
            if (stateFile.exists()) stateFile.delete()
            if (!tmp.renameTo(stateFile)) {
                stateFile.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (e: Exception) {
            AppErrorReporter.report(
                source = "FindClipsRepository.write",
                throwable = e,
                userMessage = "Failed saving Find Clips state: ${e.localizedMessage}",
                severity = AppErrorSeverity.WARNING,
                showBanner = false
            )
        }
    }

    private fun readDiagnosticsFromDiskLocked(): FindClipsDiagnostics? {
        if (!diagnosticsFile.exists()) return null
        return try {
            val raw = diagnosticsFile.readText()
            if (raw.isBlank()) null else json.decodeFromString<FindClipsDiagnostics>(raw)
        } catch (e: Exception) {
            AppErrorReporter.report(
                source = "FindClipsRepository.readDiagnostics",
                throwable = e,
                userMessage = "Failed reading Find Clips diagnostics: ${e.localizedMessage}",
                severity = AppErrorSeverity.WARNING,
                showBanner = false
            )
            null
        }
    }

    private fun writeDiagnosticsToDiskLocked(diagnostics: FindClipsDiagnostics) {
        try {
            val tmp = File(appContext.filesDir, "$DIAGNOSTICS_FILE_NAME.tmp")
            tmp.writeText(json.encodeToString(diagnostics))
            if (diagnosticsFile.exists()) diagnosticsFile.delete()
            if (!tmp.renameTo(diagnosticsFile)) {
                diagnosticsFile.writeText(tmp.readText())
                tmp.delete()
            }
        } catch (e: Exception) {
            AppErrorReporter.report(
                source = "FindClipsRepository.writeDiagnostics",
                throwable = e,
                userMessage = "Failed saving Find Clips diagnostics: ${e.localizedMessage}",
                severity = AppErrorSeverity.WARNING,
                showBanner = false
            )
        }
    }

    companion object {
        private const val PREFS_NAME = "clip_farm_find_clips_prefs"
        private const val KEY_LAST_TRANSCRIPTION = "last_transcription_option"
        private const val STATE_FILE_NAME = "find_clips_state.json"
        private const val DIAGNOSTICS_FILE_NAME = "find_clips_diagnostics.json"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private val stateLock = Any()
        private var loadedFromDisk = false
        private var lastFilesDirPath: String? = null
        private val sharedState = MutableStateFlow(FindClipsJobRecord())
        private val sharedDiagnostics = MutableStateFlow<FindClipsDiagnostics?>(null)

        fun computeOverallPercent(step: FindClipsStep, stepPercent: Int): Int {
            val frac = stepPercent.coerceIn(0, 100) / 100f
            val overall = when (step) {
                FindClipsStep.READING_AUDIO -> frac * 20f
                FindClipsStep.TRANSCRIBING -> 20f + frac * 50f
                FindClipsStep.ASKING_GEMINI -> 70f + frac * 22f
                FindClipsStep.PICKING_MOMENTS -> 92f + frac * 8f
            }
            return overall.toInt().coerceIn(0, 100)
        }
    }
}
