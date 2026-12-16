package com.example.data.repository

import android.content.Context
import com.example.domain.model.AspectRatio
import com.example.domain.model.CaptionSettings
import com.example.domain.model.Clip
import com.example.domain.model.ClipStatus
import com.example.domain.model.Job
import com.example.domain.model.JobSettings
import com.example.domain.model.Layout
import com.example.domain.model.ProjectMode
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.WizardStep
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job as CoroutineJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import java.io.File
import java.util.UUID

class JobRepository(private val context: Context) {
    companion object {
        private val fileLock = Any()
        private val _backgroundJobUpdates = MutableSharedFlow<Job>(extraBufferCapacity = 16)
        val backgroundJobUpdates = _backgroundJobUpdates.asSharedFlow()
    }

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        prettyPrint = false
        encodeDefaults = true
    }

    private val jobFile = File(context.filesDir, "last_job.json")
    private val projectsFile = File(context.filesDir, "projects.json")
    private val scope = CoroutineScope(Dispatchers.IO)
    private var autosaveJob: CoroutineJob? = null
    private val lock get() = fileLock

    private val _currentJob = MutableStateFlow<Job?>(null)
    val currentJob: StateFlow<Job?> = _currentJob.asStateFlow()

    private val _recentProjects = MutableStateFlow<List<Job>>(emptyList())
    val recentProjects: StateFlow<List<Job>> = _recentProjects.asStateFlow()

    init {
        loadPersistedJob()
        loadRecentProjects()
        scope.launch {
            backgroundJobUpdates.collect { external ->
                synchronized(lock) {
                    val existing = _recentProjects.value.find { it.id == external.id }
                    if (existing != null && existing.lastEditedAt > external.lastEditedAt) return@synchronized
                    val filtered = _recentProjects.value.filterNot { it.id == external.id }
                    _recentProjects.value = (listOf(external) + filtered).sortedByDescending { it.lastEditedAt }
                    val cur = _currentJob.value
                    if (cur?.id == external.id && cur !== external) {
                        val mergedClips = cur.clips.map { curClip ->
                            val extClip = external.clips.find { it.id == curClip.id } ?: return@map curClip
                            if (curClip.hasManualTranscriptEdits) {
                                curClip.copy(
                                    status = extClip.status,
                                    failureReason = extClip.failureReason,
                                    outputs = extClip.outputs,
                                    renderHash = extClip.renderHash,
                                    renderedSettingsHash = extClip.renderedSettingsHash,
                                    lastRenderedSnapshotJson = extClip.lastRenderedSnapshotJson,
                                    outdated = extClip.outdated
                                )
                            } else {
                                curClip.copy(
                                    status = extClip.status,
                                    failureReason = extClip.failureReason,
                                    outputs = extClip.outputs,
                                    renderHash = extClip.renderHash,
                                    renderedSettingsHash = extClip.renderedSettingsHash,
                                    lastRenderedSnapshotJson = extClip.lastRenderedSnapshotJson,
                                    outdated = extClip.outdated,
                                    words = extClip.words,
                                    sourceHash = extClip.sourceHash ?: curClip.sourceHash,
                                    transcriptHash = extClip.transcriptHash ?: curClip.transcriptHash,
                                    detectedLanguageCode = extClip.detectedLanguageCode ?: curClip.detectedLanguageCode,
                                    detectedLanguageConfidence = extClip.detectedLanguageConfidence ?: curClip.detectedLanguageConfidence,
                                    geminiAnalysis = if (extClip.geminiAnalysis != curClip.geminiAnalysis &&
                                        (extClip.geminiAnalysis.status != com.example.domain.model.GeminiAnalysisStatus.IDLE ||
                                            (extClip.transcriptHash != null && extClip.transcriptHash != curClip.transcriptHash))
                                    ) {
                                        extClip.geminiAnalysis
                                    } else {
                                        curClip.geminiAnalysis
                                    }
                                )
                            }
                        }
                        _currentJob.value = cur.copy(
                            clips = mergedClips,
                            lastEditedAt = maxOf(cur.lastEditedAt, external.lastEditedAt)
                        )
                    }
                }
            }
        }
    }

    private fun sanitizeLoadedJob(loaded: Job): Job {
        val sanitizedClips = loaded.clips.map { clip ->
            if (clip.status == ClipStatus.PREPARING || clip.status == ClipStatus.RENDERING) {
                clip.copy(status = ClipStatus.DRAFT, failureReason = null)
            } else {
                clip
            }
        }
        val resolvedName = loaded.name.ifBlank {
            loaded.sourceName.substringBeforeLast(".").ifBlank { "Untitled Project" }
        }
        val resolvedStepId = when (loaded.currentStepId) {
            "clip" -> WizardStep.CUT.id
            "zoom" -> WizardStep.LAYOUT.id
            "output" -> WizardStep.EXPORT.id
            else -> loaded.currentStepId
        }
        return loaded.copy(name = resolvedName, clips = sanitizedClips, currentStepId = resolvedStepId)
    }

    private fun backupUnreadableFileLocked(file: File): File? {
        if (!file.exists()) return null
        return try {
            val backupFile = File(file.parentFile ?: context.filesDir, "${file.name}.bak")
            file.copyTo(backupFile, overwrite = true)
            backupFile
        } catch (_: Exception) {
            null
        }
    }

    private fun loadPersistedJob() {
        synchronized(fileLock) {
            try {
                if (jobFile.exists()) {
                    val content = jobFile.readText()
                    if (content.isNotBlank()) {
                        val loaded = json.decodeFromString<Job>(content)
                        _currentJob.value = sanitizeLoadedJob(loaded)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                backupUnreadableFileLocked(jobFile)
                AppErrorReporter.report("JobRepository", e, "Couldn't open this project")
                _currentJob.value = null
            }
        }
    }

    private fun loadRecentProjects() {
        synchronized(fileLock) {
            try {
                val loadedList = if (projectsFile.exists()) {
                    val content = projectsFile.readText()
                    if (content.isNotBlank()) {
                        val elements = json.parseToJsonElement(content).jsonArray
                        val decoded = mutableListOf<Job>()
                        var firstProjectError: Exception? = null
                        for (element in elements) {
                            try {
                                decoded.add(sanitizeLoadedJob(json.decodeFromJsonElement<Job>(element)))
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                if (firstProjectError == null) {
                                    firstProjectError = e
                                }
                            }
                        }
                        if (firstProjectError != null) {
                            backupUnreadableFileLocked(projectsFile)
                            AppErrorReporter.report("JobRepository", firstProjectError, "Couldn't open this project")
                        }
                        decoded
                    } else emptyList()
                } else emptyList()

                val current = _currentJob.value
                val merged = if (current != null && loadedList.none { it.id == current.id }) {
                    listOf(current) + loadedList
                } else {
                    loadedList
                }
                _recentProjects.value = merged.sortedByDescending { it.lastEditedAt }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                backupUnreadableFileLocked(projectsFile)
                AppErrorReporter.report("JobRepository", e, "Couldn't open this project")
                _recentProjects.value = listOfNotNull(_currentJob.value)
            }
        }
    }

    fun updateJob(job: Job) {
        val normalized = normalizeJob(job)
        _currentJob.value = normalized
        upsertProjectInMemory(normalized)
        scheduleAutosave(normalized)
    }

    /**
     * Updates state immediately and flushes to disk without waiting for the 500ms debounce
     * so generated captions and manual edits survive crashes or sudden closes.
     */
    fun updateJobAndPersistImmediately(job: Job) {
        val normalized = normalizeJob(job)
        _currentJob.value = normalized
        upsertProjectInMemory(normalized)
        autosaveJob?.cancel()
        autosaveJob = scope.launch {
            saveToDisk(normalized)
        }
    }

    private fun normalizeJob(job: Job): Job = job.copy(
        name = job.name.ifBlank {
            job.sourceName.substringBeforeLast(".").ifBlank { "Untitled Project" }
        },
        lastEditedAt = System.currentTimeMillis()
    )

    private fun upsertProjectInMemory(job: Job) {
        synchronized(lock) {
            val filtered = _recentProjects.value.filterNot { it.id == job.id }
            _recentProjects.value = (listOf(job) + filtered).sortedByDescending { it.lastEditedAt }
        }
    }

    private fun scheduleAutosave(job: Job) {
        autosaveJob?.cancel()
        autosaveJob = scope.launch {
            delay(500)
            saveToDisk(job)
        }
    }

    suspend fun saveImmediately(job: Job) {
        val expectedId = job.id
        val snapshotAtStart = _currentJob.value
        withContext(Dispatchers.IO) {
            autosaveJob?.cancel()
            val normalized = normalizeJob(job)
            synchronized(lock) {
                val cur = _currentJob.value
                if (cur == null || cur.id != normalized.id || (cur === snapshotAtStart && cur.id == expectedId)) {
                    _currentJob.value = normalized
                }
            }
            upsertProjectInMemory(normalized)
            saveToDisk(normalized)
        }
    }

    fun flushPendingSaveSync() {
        autosaveJob?.cancel()
        val current = _currentJob.value ?: return
        upsertProjectInMemory(current)
        saveToDisk(current)
    }

    fun findJobById(jobId: String): Job? {
        if (jobId.isBlank()) return null
        _recentProjects.value.find { it.id == jobId }?.let { return it }
        _currentJob.value?.takeIf { it.id == jobId }?.let { return it }
        return findPersistedJobById(jobId)
    }

    fun findPersistedJobById(jobId: String): Job? {
        if (jobId.isBlank()) return null
        return synchronized(lock) {
            try {
                if (projectsFile.exists()) {
                    val content = projectsFile.readText()
                    if (content.isNotBlank()) {
                        val elements = json.parseToJsonElement(content).jsonArray
                        for (element in elements) {
                            val decoded = runCatching { json.decodeFromJsonElement<Job>(element) }.getOrNull()
                            if (decoded != null && decoded.id == jobId) {
                                return@synchronized sanitizeLoadedJob(decoded)
                            }
                        }
                    }
                }
                if (jobFile.exists()) {
                    val content = jobFile.readText()
                    if (content.isNotBlank()) {
                        val loaded = json.decodeFromString<Job>(content)
                        if (loaded.id == jobId) return@synchronized sanitizeLoadedJob(loaded)
                    }
                }
            } catch (e: Exception) {
                AppErrorReporter.report(
                    source = "JobRepository.findPersistedJobById",
                    throwable = e,
                    userMessage = "Couldn't open this project",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = true
                )
            }
            null
        }
    }

    /**
     * Persists updates from a background worker ([ExportWorker]) into [projectsFile] without
     * overwriting [last_job.json] or [_currentJob] if the user has already moved on to another
     * project or tapped "New video".
     */
    suspend fun saveBackgroundJobUpdate(job: Job) {
        withContext(Dispatchers.IO) {
            val normalized = normalizeJob(job)
            synchronized(lock) {
                val filtered = _recentProjects.value.filterNot { it.id == normalized.id }
                _recentProjects.value = (listOf(normalized) + filtered).sortedByDescending { it.lastEditedAt }
                val cur = _currentJob.value
                if (cur?.id == normalized.id) {
                    val diskJobId = try {
                        if (jobFile.exists()) {
                            val c = jobFile.readText()
                            if (c.isNotBlank()) json.decodeFromString<Job>(c).id else null
                        } else null
                    } catch (_: Exception) { null }
                    if (diskJobId == null || diskJobId == normalized.id) {
                        _currentJob.value = normalized
                        try {
                            jobFile.writeText(json.encodeToString(normalized))
                        } catch (e: Exception) {
                            AppErrorReporter.report("JobRepository", e, "Failed to update active job: ${e.localizedMessage}")
                        }
                    }
                }
                saveProjectsListOnlyLocked()
            }
            _backgroundJobUpdates.tryEmit(normalized)
        }
    }

    private fun saveToDisk(job: Job) {
        synchronized(lock) {
            try {
                jobFile.writeText(json.encodeToString(job))
                projectsFile.writeText(json.encodeToString(_recentProjects.value))
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppErrorReporter.report("JobRepository", e, "Failed to save project to disk: ${e.localizedMessage}")
            }
        }
    }

    private fun saveProjectsListOnlyLocked() {
        try {
            projectsFile.writeText(json.encodeToString(_recentProjects.value))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report("JobRepository", e, "Failed to save project list: ${e.localizedMessage}")
        }
    }

    fun clearJob() {
        _currentJob.value = null
        scope.launch {
            synchronized(lock) {
                if (jobFile.exists()) {
                    jobFile.delete()
                }
            }
        }
    }

    fun isProjectFinished(job: Job): Boolean {
        return job.clips.isNotEmpty() &&
            job.clips.all { c ->
                c.status == ClipStatus.DONE &&
                    !c.outdated &&
                    c.outputs.any { !it.fileDeleted }
            }
    }

    fun mostRecentUnfinishedJob(): Job? {
        return _recentProjects.value
            .sortedByDescending { it.lastEditedAt }
            .firstOrNull { job -> job.sourceUri.isNotBlank() && !isProjectFinished(job) }
    }

    fun resumeProject(projectId: String): Job? {
        val found = _recentProjects.value.find { it.id == projectId } ?: return null
        _currentJob.value = found
        scope.launch { saveToDisk(found) }
        return found
    }

    fun renameProject(projectId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isBlank()) return
        synchronized(lock) {
            val now = System.currentTimeMillis()
            _recentProjects.value = _recentProjects.value.map { proj ->
                if (proj.id == projectId) proj.copy(name = trimmed, lastEditedAt = now) else proj
            }.sortedByDescending { it.lastEditedAt }
            val cur = _currentJob.value
            if (cur?.id == projectId) {
                val updatedCur = cur.copy(name = trimmed, lastEditedAt = now)
                _currentJob.value = updatedCur
                saveToDisk(updatedCur)
            } else {
                saveProjectsListOnlyLocked()
            }
        }
    }

    fun duplicateProject(projectId: String): Job? {
        val src = _recentProjects.value.find { it.id == projectId } ?: return null
        val newId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val copyClips = src.clips.mapIndexed { idx, c ->
            c.copy(
                id = "clip_${idx + 1}_${UUID.randomUUID().toString().take(4)}",
                status = ClipStatus.DRAFT,
                failureReason = null,
                outputs = emptyList(),
                renderHash = null,
                renderedSettingsHash = null,
                lastRenderedSnapshotJson = null,
                outdated = false
            )
        }
        val dup = src.copy(
            id = newId,
            name = "${src.name.ifBlank { src.sourceName.substringBeforeLast(".") }} (Copy)",
            lastEditedAt = now,
            clips = copyClips,
            activeClipId = copyClips.firstOrNull()?.id.orEmpty()
        )
        synchronized(lock) {
            _recentProjects.value = (listOf(dup) + _recentProjects.value).sortedByDescending { it.lastEditedAt }
            saveProjectsListOnlyLocked()
        }
        return dup
    }

    /**
     * Deletes a project from recent projects (and clears [currentJob] if active).
     * Returns all exported output URI strings belonging to that project.
     */
    fun deleteProject(projectId: String): List<String> {
        val target = _recentProjects.value.find { it.id == projectId }
        val outputUris = target?.clips?.flatMap { c -> c.outputs.map { it.uriString } }?.distinct().orEmpty()
        synchronized(lock) {
            _recentProjects.value = _recentProjects.value.filterNot { it.id == projectId }
            if (_currentJob.value?.id == projectId) {
                _currentJob.value = null
                if (jobFile.exists()) jobFile.delete()
            }
            saveProjectsListOnlyLocked()
        }
        return outputUris
    }

    /**
     * Marks any clip whose RenderedOutput points to one of [deletedUris] as fileDeleted and outdated.
     */
    fun markOutputsDeletedByUri(deletedUris: Set<String>) {
        if (deletedUris.isEmpty()) return
        fun transformJob(job: Job): Job {
            var changed = false
            val newClips = job.clips.map { clip ->
                val touchesClip = clip.outputs.any { it.uriString in deletedUris && !it.fileDeleted }
                if (!touchesClip) {
                    clip
                } else {
                    changed = true
                    val updatedOuts = clip.outputs.map { out ->
                        if (out.uriString in deletedUris) out.copy(fileDeleted = true) else out
                    }
                    clip.copy(
                        outputs = updatedOuts,
                        outdated = true,
                        renderHash = null,
                        renderedSettingsHash = null
                    )
                }
            }
            return if (changed) job.copy(clips = newClips) else job
        }

        synchronized(lock) {
            _recentProjects.value = _recentProjects.value.map { transformJob(it) }
            val cur = _currentJob.value
            if (cur != null) {
                val updatedCur = transformJob(cur)
                _currentJob.value = updatedCur
                saveToDisk(updatedCur)
            } else {
                saveProjectsListOnlyLocked()
            }
        }
    }

    fun createNewJob(
        sourceUri: String,
        sourceName: String,
        durationMs: Long,
        sourceWidth: Int = 1920,
        sourceHeight: Int = 1080,
        sourceFrameRate: Float = 30f,
        sourceBitrateBps: Long = 0L,
        sourceRotationDeg: Int = 0,
        defaultTranscriptionMode: TranscriptionMode = TranscriptionMode.ONLINE_CLOUD,
        defaultWhisperModelId: String = "fast",
        mode: String = ProjectMode.STREAM
    ): Job {
        val initialClip = Clip(
            id = "clip_1",
            title = "Clip 1",
            startMs = 0L,
            endMs = durationMs.coerceAtLeast(1_000L)
        )
        val projectName = sourceName.substringBeforeLast(".").ifBlank { "Untitled Project" }
        val isPodcast = mode == ProjectMode.PODCAST
        val effWidth = if (sourceRotationDeg == 90 || sourceRotationDeg == 270) sourceHeight else sourceWidth
        val effHeight = if (sourceRotationDeg == 90 || sourceRotationDeg == 270) sourceWidth else sourceHeight
        val podcastAspect = if (effWidth > 0 && effHeight > 0) {
            AspectRatio.fromDimensions(effWidth, effHeight)
        } else {
            AspectRatio.SIXTEEN_NINE
        }
        val settings = if (isPodcast) {
            JobSettings(
                aspect = podcastAspect,
                aspectRatio = podcastAspect.shortLabel,
                preserveSourceAspect = true,
                layout = Layout.Canvas(),
                captionSettings = CaptionSettings(
                    mode = defaultTranscriptionMode,
                    quality = defaultWhisperModelId
                )
            )
        } else {
            JobSettings(
                captionSettings = CaptionSettings(
                    mode = defaultTranscriptionMode,
                    quality = defaultWhisperModelId
                )
            )
        }
        val newJob = Job(
            name = projectName,
            lastEditedAt = System.currentTimeMillis(),
            sourceUri = sourceUri,
            sourceName = sourceName,
            sourceDurationMs = durationMs,
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
            sourceFrameRate = sourceFrameRate,
            sourceBitrateBps = sourceBitrateBps,
            sourceRotationDeg = sourceRotationDeg,
            clips = listOf(initialClip),
            settings = settings,
            currentStepId = WizardStep.CUT.id,
            activeClipId = initialClip.id,
            mode = mode
        )
        updateJob(newJob)
        return newJob
    }
}
