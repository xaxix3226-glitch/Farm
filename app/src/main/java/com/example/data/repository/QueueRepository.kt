package com.example.data.repository

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.domain.model.Background
import com.example.domain.model.Clip
import com.example.domain.model.ClipPhase
import com.example.domain.model.ClipQueueProgress
import com.example.domain.model.Job
import com.example.domain.model.Layout
import com.example.domain.model.QueueJobStatus
import com.example.domain.model.QueueMode
import com.example.domain.model.QueueSettings
import com.example.domain.model.QueuedJob
import com.example.domain.model.Recipe
import com.example.domain.model.VideoWindow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

import com.example.domain.job.JobDependencyMap
import com.example.domain.model.JobStepType
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CancellationException

@Serializable
private data class QueueSpeedMetrics(
    val msPerClipSecondPrep: Float = 450f,
    val msPerClipSecondRender: Float = 1400f
)

/**
 * Thread-safe atomic persistence for queued background jobs, global recipes & run settings.
 * Uses process-wide singleton state per applicationContext so ViewModel, WorkManager,
 * and BroadcastReceivers observe identical queue state immediately.
 */
class QueueRepository private constructor(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val queueFile = File(context.filesDir, "jobs_queue.json")
    private val settingsFile = File(context.filesDir, "queue_settings.json")
    private val metricsFile = File(context.filesDir, "queue_metrics.json")
    private val recipesFile = File(context.filesDir, "saved_recipes.json")

    private val lock = Any()

    private val _jobs = MutableStateFlow<List<QueuedJob>>(emptyList())
    val jobs: StateFlow<List<QueuedJob>> = _jobs.asStateFlow()

    private val _settings = MutableStateFlow(QueueSettings())
    val settings: StateFlow<QueueSettings> = _settings.asStateFlow()

    private val _recipes = MutableStateFlow<List<Recipe>>(emptyList())
    val recipes: StateFlow<List<Recipe>> = _recipes.asStateFlow()

    private val _metrics = MutableStateFlow(QueueSpeedMetrics())

    init {
        loadFromDisk()
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            try {
                if (queueFile.exists()) {
                    val text = queueFile.readText()
                    if (text.isNotBlank()) {
                        _jobs.value = json.decodeFromString<List<QueuedJob>>(text)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppErrorReporter.report("QueueRepository", e, "Failed to load jobs queue: ${e.localizedMessage}")
                _jobs.value = emptyList()
            }

            try {
                if (settingsFile.exists()) {
                    val text = settingsFile.readText()
                    if (text.isNotBlank()) {
                        _settings.value = json.decodeFromString<QueueSettings>(text)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppErrorReporter.report("QueueRepository", e, "Failed to load queue settings: ${e.localizedMessage}")
                _settings.value = QueueSettings()
            }

            try {
                if (metricsFile.exists()) {
                    val text = metricsFile.readText()
                    if (text.isNotBlank()) {
                        _metrics.value = json.decodeFromString<QueueSpeedMetrics>(text)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppErrorReporter.report(
                    "QueueRepository",
                    e,
                    "Failed to load speed metrics: ${e.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
            }

            try {
                if (recipesFile.exists()) {
                    val text = recipesFile.readText()
                    if (text.isNotBlank()) {
                        _recipes.value = json.decodeFromString<List<Recipe>>(text)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppErrorReporter.report("QueueRepository", e, "Failed to load saved recipes: ${e.localizedMessage}")
                _recipes.value = emptyList()
            }
        }
    }

    private fun persistJobsLocked(list: List<QueuedJob>) {
        try {
            val tmp = File(context.filesDir, "jobs_queue.json.tmp")
            tmp.writeText(json.encodeToString(list))
            if (!tmp.renameTo(queueFile)) {
                queueFile.writeText(json.encodeToString(list))
                tmp.delete()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report("QueueRepository", e, "Failed to save jobs queue: ${e.localizedMessage}")
        }
    }

    private fun persistSettingsLocked(s: QueueSettings) {
        try {
            val tmp = File(context.filesDir, "queue_settings.json.tmp")
            tmp.writeText(json.encodeToString(s))
            if (!tmp.renameTo(settingsFile)) {
                settingsFile.writeText(json.encodeToString(s))
                tmp.delete()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report("QueueRepository", e, "Failed to save queue settings: ${e.localizedMessage}")
        }
    }

    private fun persistRecipesLocked(list: List<Recipe>) {
        try {
            val tmp = File(context.filesDir, "saved_recipes.json.tmp")
            tmp.writeText(json.encodeToString(list))
            if (!tmp.renameTo(recipesFile)) {
                recipesFile.writeText(json.encodeToString(list))
                tmp.delete()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report("QueueRepository", e, "Failed to save recipes: ${e.localizedMessage}")
        }
    }

    /**
     * Crash/kill recovery on startup or worker start:
     * - Cleans partial temp export files in cacheDir
     * - Cleans stale pending MediaStore rows in Movies/Clip Farm
     * - Resets any interrupted PREPARING / RENDERING job to QUEUED and in-progress clips to WAITING
     */
    fun recoverInterruptedJobs(cleanMediaStore: Boolean = true): List<QueuedJob> {
        cleanPartialTempFiles()
        if (cleanMediaStore) {
            cleanPendingMediaStoreRows()
        }

        synchronized(lock) {
            var changed = false
            val recovered = _jobs.value.map { job ->
                val needsJobReset = job.status == QueueJobStatus.PREPARING || job.status == QueueJobStatus.RENDERING
                val fixedProgress = job.clipProgress.map { cp ->
                    if (cp.phase == ClipPhase.TRANSCRIBING || cp.phase == ClipPhase.PLANNING || cp.phase == ClipPhase.RENDERING) {
                        changed = true
                        cp.copy(phase = ClipPhase.WAITING, progressPct = 0)
                    } else {
                        cp
                    }
                }
                if (needsJobReset) {
                    changed = true
                    job.copy(
                        status = QueueJobStatus.QUEUED,
                        clipProgress = fixedProgress
                    )
                } else if (fixedProgress != job.clipProgress) {
                    job.copy(clipProgress = fixedProgress)
                } else {
                    job
                }
            }
            if (changed) {
                _jobs.value = recovered
                persistJobsLocked(recovered)
            }
            return _jobs.value
        }
    }

    fun cleanPartialTempFiles() {
        try {
            context.cacheDir.listFiles()?.forEach { f ->
                if (f.isFile && (f.name.startsWith("export_") && f.name.endsWith("_temp.mp4") || f.name.endsWith(".tmp"))) {
                    f.delete()
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report("QueueRepository", e, "Failed cleaning temp files", severity = AppErrorSeverity.WARNING, showBanner = false)
        }
    }

    private fun cleanPendingMediaStoreRows() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val projection = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.RELATIVE_PATH)
            val selection = "${MediaStore.Video.Media.IS_PENDING} = 1"
            context.contentResolver.query(collection, projection, selection, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val pathCol = cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    val relPath = if (pathCol >= 0) cursor.getString(pathCol) ?: "" else ""
                    if (relPath.contains("Clip Farm")) {
                        val id = cursor.getLong(idCol)
                        val rowUri = ContentUris.withAppendedId(collection, id)
                        context.contentResolver.delete(rowUri, null, null)
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report("QueueRepository", e, "Failed cleaning pending MediaStore rows", severity = AppErrorSeverity.WARNING, showBanner = false)
        }
    }

    fun createQueuedJobFromDraft(job: Job, mode: QueueMode): QueuedJob {
        val fitLayout = job.settings.layout as? Layout.Fit
        val snapshot = Recipe(
            id = "snap_${UUID.randomUUID().toString().take(8)}",
            name = job.sourceName.substringBeforeLast(".").ifBlank { "Clip Farm Job" },
            videoWindow = fitLayout?.resolvedWindow() ?: VideoWindow(),
            background = fitLayout?.background ?: Background.Blur(0.6f),
            audioSettings = job.settings.audioSettings,
            sharpeningMode = job.settings.sharpeningMode,
            sharpeningCustomPct = job.settings.sharpeningCustomPct,
            encodingQuality = job.settings.encodingQuality,
            useHevc = job.settings.useHevc
        )
        val initialProgress = job.clips.map { clip ->
            ClipQueueProgress(
                clipId = clip.id,
                title = clip.title,
                phase = ClipPhase.WAITING,
                progressPct = 0
            )
        }
        return QueuedJob(
            id = job.id.ifBlank { UUID.randomUUID().toString() },
            name = job.sourceName.substringBeforeLast(".").ifBlank { "Untitled Video" },
            sourceUri = job.sourceUri,
            sourceDurationMs = job.sourceDurationMs,
            sourceWidth = job.sourceWidth,
            sourceHeight = job.sourceHeight,
            sourceFrameRate = job.sourceFrameRate,
            sourceBitrateBps = job.sourceBitrateBps,
            sourceRotationDeg = job.sourceRotationDeg,
            clips = job.clips,
            settings = job.settings,
            recipeSnapshot = snapshot,
            mode = mode,
            status = QueueJobStatus.QUEUED,
            clipProgress = initialProgress,
            userSavedTemplates = job.userSavedTemplates,
            createdAt = System.currentTimeMillis()
        )
    }

    fun enqueue(queuedJob: QueuedJob) {
        synchronized(lock) {
            val filtered = _jobs.value.filterNot { it.id == queuedJob.id }
            val next = filtered + queuedJob
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun updateJob(queuedJob: QueuedJob) {
        synchronized(lock) {
            val next = _jobs.value.map { if (it.id == queuedJob.id) queuedJob else it }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun updateClipProgress(
        jobId: String,
        clipId: String,
        phase: ClipPhase,
        progressPct: Int,
        failureReason: String? = null,
        updatedClip: Clip? = null
    ) {
        synchronized(lock) {
            val next = _jobs.value.map { job ->
                if (job.id != jobId) job
                else {
                    val newClips = if (updatedClip != null) {
                        job.clips.map { if (it.id == updatedClip.id) updatedClip else it }
                    } else job.clips
                    val newProg = job.clipProgress.map { cp ->
                        if (cp.clipId == clipId) {
                            cp.copy(
                                phase = phase,
                                progressPct = progressPct.coerceIn(0, 100),
                                failureReason = failureReason
                            )
                        } else cp
                    }
                    job.copy(clips = newClips, clipProgress = newProg)
                }
            }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun reorder(fromIndex: Int, toIndex: Int) {
        synchronized(lock) {
            val current = _jobs.value.toMutableList()
            if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
            val item = current.removeAt(fromIndex)
            current.add(toIndex, item)
            _jobs.value = current
            persistJobsLocked(current)
        }
    }

    fun pauseAll() {
        synchronized(lock) {
            val next = _jobs.value.map { job ->
                if (job.status == QueueJobStatus.QUEUED || job.status == QueueJobStatus.PREPARING || job.status == QueueJobStatus.RENDERING) {
                    val resetProg = job.clipProgress.map { cp ->
                        if (cp.phase == ClipPhase.TRANSCRIBING || cp.phase == ClipPhase.PLANNING || cp.phase == ClipPhase.RENDERING) {
                            cp.copy(phase = ClipPhase.WAITING, progressPct = 0)
                        } else cp
                    }
                    job.copy(status = QueueJobStatus.PAUSED, clipProgress = resetProg)
                } else job
            }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun resumeAll() {
        synchronized(lock) {
            val next = _jobs.value.map { job ->
                if (job.status == QueueJobStatus.PAUSED) {
                    job.copy(status = QueueJobStatus.QUEUED, error = null)
                } else job
            }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun pauseJob(jobId: String) {
        synchronized(lock) {
            val next = _jobs.value.map { job ->
                if (job.id == jobId && job.status in setOf(QueueJobStatus.QUEUED, QueueJobStatus.PREPARING, QueueJobStatus.RENDERING)) {
                    job.copy(status = QueueJobStatus.PAUSED)
                } else job
            }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun resumeJob(jobId: String) {
        synchronized(lock) {
            val next = _jobs.value.map { job ->
                if (job.id == jobId && job.status == QueueJobStatus.PAUSED) {
                    job.copy(status = QueueJobStatus.QUEUED, error = null)
                } else job
            }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun cancelJob(jobId: String) {
        synchronized(lock) {
            val next = _jobs.value.map { job ->
                if (job.id == jobId && job.status != QueueJobStatus.DONE) {
                    val resetProg = job.clipProgress.map { cp ->
                        if (cp.phase != ClipPhase.DONE) cp.copy(phase = ClipPhase.FAILED, failureReason = "Cancelled by user") else cp
                    }
                    job.copy(status = QueueJobStatus.FAILED, error = "Cancelled by user", clipProgress = resetProg)
                } else job
            }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun retryFailed(jobId: String) {
        synchronized(lock) {
            val next = _jobs.value.map { job ->
                if (job.id == jobId) {
                    val retriedProg = job.clipProgress.map { cp ->
                        if (cp.phase == ClipPhase.FAILED) cp.copy(phase = ClipPhase.WAITING, progressPct = 0, failureReason = null)
                        else cp
                    }
                    val retriedClips = job.clips.map { c ->
                        if (c.status == com.example.domain.model.ClipStatus.FAILED) {
                            c.copy(status = com.example.domain.model.ClipStatus.DRAFT, failureReason = null)
                        } else c
                    }
                    job.copy(
                        status = QueueJobStatus.QUEUED,
                        error = null,
                        clips = retriedClips,
                        clipProgress = retriedProg
                    )
                } else job
            }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun renameJob(jobId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isBlank()) return
        synchronized(lock) {
            val next = _jobs.value.map { if (it.id == jobId) it.copy(name = trimmed) else it }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun setJobMode(jobId: String, mode: QueueMode) {
        synchronized(lock) {
            val next = _jobs.value.map { if (it.id == jobId) it.copy(mode = mode) else it }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun enqueueDraftJob(jobId: String) {
        synchronized(lock) {
            val next = _jobs.value.map { job ->
                if (job.id == jobId && job.clips.isNotEmpty()) {
                    val prog = job.clips.map { c ->
                        ClipQueueProgress(clipId = c.id, title = c.title, phase = ClipPhase.WAITING, progressPct = 0)
                    }
                    job.copy(
                        status = QueueJobStatus.QUEUED,
                        error = null,
                        sourceMissing = false,
                        outdatedSteps = emptySet(),
                        clipProgress = prog
                    )
                } else job
            }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun duplicateJobWithNewSource(
        templateJobId: String,
        newSourceUri: String,
        newName: String,
        durationMs: Long,
        width: Int,
        height: Int,
        fps: Float,
        bitrateBps: Long,
        rotationDeg: Int
    ): QueuedJob? {
        synchronized(lock) {
            val src = _jobs.value.find { it.id == templateJobId } ?: return null
            val safeDuration = durationMs.coerceAtLeast(1000L)
            val clonedClips = if (src.clips.isNotEmpty()) {
                src.clips.mapIndexed { idx, c ->
                    val start = c.startMs.coerceIn(0L, (safeDuration - 500L).coerceAtLeast(0L))
                    val end = c.endMs.coerceIn((start + 500L).coerceAtMost(safeDuration), safeDuration)
                    c.copy(
                        id = "clip_${idx + 1}_${UUID.randomUUID().toString().take(4)}",
                        startMs = start,
                        endMs = if (end > start) end else safeDuration.coerceAtMost(30_000L),
                        words = emptyList(),
                        sourceHash = null,
                        transcriptHash = null,
                        planHash = null,
                        renderHash = null,
                        outdated = false,
                        status = com.example.domain.model.ClipStatus.DRAFT,
                        failureReason = null,
                        outputs = emptyList(),
                        renderedSettingsHash = null,
                        lastRenderedSnapshotJson = null
                    )
                }
            } else {
                listOf(
                    Clip(
                        id = "clip_1_${UUID.randomUUID().toString().take(4)}",
                        title = "Clip 1",
                        startMs = 0L,
                        endMs = safeDuration.coerceAtMost(30_000L)
                    )
                )
            }
            val newId = UUID.randomUUID().toString()
            val duplicated = src.copy(
                id = newId,
                name = newName.substringBeforeLast(".").ifBlank { "${src.name} (Copy)" },
                sourceUri = newSourceUri,
                sourceDurationMs = safeDuration,
                sourceWidth = width,
                sourceHeight = height,
                sourceFrameRate = fps,
                sourceBitrateBps = bitrateBps,
                sourceRotationDeg = rotationDeg,
                clips = clonedClips,
                status = QueueJobStatus.DRAFT,
                clipProgress = clonedClips.map { ClipQueueProgress(it.id, it.title, ClipPhase.WAITING, 0) },
                outdatedSteps = emptySet(),
                sourceMissing = false,
                createdAt = System.currentTimeMillis(),
                error = null
            )
            val next = _jobs.value + duplicated
            _jobs.value = next
            persistJobsLocked(next)
            return duplicated
        }
    }

    fun relinkJobSource(
        jobId: String,
        newSourceUri: String,
        newName: String,
        durationMs: Long,
        width: Int,
        height: Int,
        fps: Float,
        bitrateBps: Long,
        rotationDeg: Int
    ) {
        synchronized(lock) {
            val next = _jobs.value.map { job ->
                if (job.id != jobId) job
                else {
                    val safeDuration = durationMs.coerceAtLeast(1000L)
                    val clampedClips = job.clips.map { c ->
                        val start = c.startMs.coerceIn(0L, (safeDuration - 500L).coerceAtLeast(0L))
                        val end = c.endMs.coerceIn((start + 500L).coerceAtMost(safeDuration), safeDuration)
                        c.copy(startMs = start, endMs = end)
                    }
                    val edited = JobDependencyMap.applyEditsWithInvalidation(
                        originalJob = job,
                        newSourceUri = newSourceUri,
                        newSourceName = newName.ifBlank { job.name },
                        newDurationMs = safeDuration,
                        newWidth = width,
                        newHeight = height,
                        newFps = fps,
                        newBitrateBps = bitrateBps,
                        newRotationDeg = rotationDeg,
                        newClips = clampedClips,
                        newSettings = job.settings,
                        editedStep = JobStepType.SOURCE
                    )
                    val nextStatus = if (job.status == QueueJobStatus.FAILED) QueueJobStatus.QUEUED else edited.status
                    val fixedProg = if (job.status == QueueJobStatus.FAILED) {
                        edited.clipProgress.map { it.copy(phase = ClipPhase.WAITING, progressPct = 0, failureReason = null) }
                    } else edited.clipProgress
                    edited.copy(
                        sourceMissing = false,
                        error = null,
                        status = nextStatus,
                        clipProgress = fixedProg
                    )
                }
            }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun markSourceMissing(jobId: String, reason: String = "Source video missing or moved. Tap Relink to reconnect.") {
        synchronized(lock) {
            val next = _jobs.value.map { job ->
                if (job.id == jobId) {
                    job.copy(
                        status = QueueJobStatus.FAILED,
                        sourceMissing = true,
                        error = reason
                    )
                } else job
            }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    /**
     * Re-enqueues ONLY the outdated clips in a READY_TO_REVIEW or DONE job,
     * leaving up-to-date clips untouched (Phase = DONE).
     */
    fun enqueueOutdatedClips(jobId: String) {
        synchronized(lock) {
            val next = _jobs.value.map { job ->
                if (job.id != jobId) job
                else {
                    val hasAnyOutdated = job.clips.any { it.outdated }
                    if (!hasAnyOutdated) return@map job
                    val updatedProg = job.clips.map { clip ->
                        if (clip.outdated) {
                            ClipQueueProgress(clip.id, clip.title, ClipPhase.WAITING, 0, null)
                        } else {
                            job.clipProgress.find { it.clipId == clip.id } ?: ClipQueueProgress(
                                clip.id,
                                clip.title,
                                if (clip.status == com.example.domain.model.ClipStatus.DONE) ClipPhase.DONE else ClipPhase.WAITING,
                                if (clip.status == com.example.domain.model.ClipStatus.DONE) 100 else 0
                            )
                        }
                    }
                    val targetStatus = QueueJobStatus.QUEUED
                    job.copy(
                        status = targetStatus,
                        clipProgress = updatedProg,
                        error = null
                    )
                }
            }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun saveRecipe(recipe: Recipe) {
        synchronized(lock) {
            val filtered = _recipes.value.filterNot { it.id == recipe.id }
            val next = filtered + recipe
            _recipes.value = next
            persistRecipesLocked(next)
        }
    }

    fun deleteRecipe(recipeId: String) {
        synchronized(lock) {
            val next = _recipes.value.filterNot { it.id == recipeId }
            _recipes.value = next
            persistRecipesLocked(next)
        }
    }

    fun removeJob(jobId: String) {
        synchronized(lock) {
            val next = _jobs.value.filterNot { it.id == jobId }
            _jobs.value = next
            persistJobsLocked(next)
        }
    }

    fun updateSettings(newSettings: QueueSettings) {
        synchronized(lock) {
            _settings.value = newSettings
            persistSettingsLocked(newSettings)
        }
    }

    fun recordMeasuredSpeed(clipDurationMs: Long, elapsedMs: Long, isRender: Boolean) {
        if (clipDurationMs <= 0L || elapsedMs <= 0L) return
        val clipSec = (clipDurationMs / 1000f).coerceAtLeast(1f)
        val measuredRate = (elapsedMs.toFloat() / clipSec).coerceIn(50f, 15_000f)
        synchronized(lock) {
            val cur = _metrics.value
            val updated = if (isRender) {
                cur.copy(msPerClipSecondRender = cur.msPerClipSecondRender * 0.65f + measuredRate * 0.35f)
            } else {
                cur.copy(msPerClipSecondPrep = cur.msPerClipSecondPrep * 0.65f + measuredRate * 0.35f)
            }
            _metrics.value = updated
            try {
                metricsFile.writeText(json.encodeToString(updated))
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppErrorReporter.report("QueueRepository", e, "Failed saving speed metrics", severity = AppErrorSeverity.WARNING, showBanner = false)
            }
        }
    }

    fun markOutputsDeletedByUri(deletedUris: Set<String>) {
        if (deletedUris.isEmpty()) return
        synchronized(lock) {
            var changed = false
            val next = _jobs.value.map { job ->
                var jobChanged = false
                val updatedClips = job.clips.map { clip ->
                    val touches = clip.outputs.any { it.uriString in deletedUris && !it.fileDeleted }
                    if (!touches) clip
                    else {
                        jobChanged = true
                        clip.copy(
                            outputs = clip.outputs.map { out ->
                                if (out.uriString in deletedUris) out.copy(fileDeleted = true) else out
                            },
                            outdated = true,
                            renderHash = null,
                            renderedSettingsHash = null
                        )
                    }
                }
                if (jobChanged) {
                    changed = true
                    job.copy(
                        clips = updatedClips,
                        outdatedSteps = job.outdatedSteps + JobStepType.OUTPUT
                    )
                } else job
            }
            if (changed) {
                _jobs.value = next
                persistJobsLocked(next)
            }
        }
    }

    /**
     * Estimates remaining wall-clock time (ms) across all pending queued/active jobs
     * using measured EMA processing speeds.
     */
    fun estimateRemainingMs(nowJobs: List<QueuedJob> = _jobs.value): Long {
        val m = _metrics.value
        var totalMs = 0L
        for (job in nowJobs) {
            if (job.status !in setOf(QueueJobStatus.QUEUED, QueueJobStatus.PREPARING, QueueJobStatus.RENDERING)) continue
            for (clip in job.clips) {
                val prog = job.clipProgress.find { it.clipId == clip.id }
                val phase = prog?.phase ?: ClipPhase.WAITING
                if (phase == ClipPhase.DONE || phase == ClipPhase.FAILED) continue
                val durSec = ((clip.endMs - clip.startMs).coerceAtLeast(1000L) / 1000f)
                val remainingFrac = (100 - (prog?.progressPct ?: 0)).coerceIn(0, 100) / 100f
                val clipPrepMs = (durSec * m.msPerClipSecondPrep).toLong()
                val clipRenderMs = if (job.mode == QueueMode.AUTO_EXPORT) (durSec * m.msPerClipSecondRender).toLong() else 0L
                totalMs += when (phase) {
                    ClipPhase.WAITING -> clipPrepMs + clipRenderMs
                    ClipPhase.TRANSCRIBING, ClipPhase.PLANNING -> (clipPrepMs * remainingFrac).toLong() + clipRenderMs
                    ClipPhase.RENDERING -> (clipRenderMs * remainingFrac).toLong()
                    ClipPhase.DONE, ClipPhase.FAILED -> 0L
                }
            }
        }
        return totalMs
    }

    fun hasRunnableJobs(): Boolean {
        return _jobs.value.any {
            it.status == QueueJobStatus.QUEUED || it.status == QueueJobStatus.PREPARING || it.status == QueueJobStatus.RENDERING
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: QueueRepository? = null

        fun getInstance(context: Context): QueueRepository {
            val appCtx = context.applicationContext ?: context
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: QueueRepository(appCtx).also { INSTANCE = it }
            }
        }
    }
}
