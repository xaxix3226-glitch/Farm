package com.example.data.repository

import android.content.Context
import com.example.domain.model.Clip
import com.example.domain.model.ClipStatus
import com.example.domain.model.Job
import com.example.domain.model.JobSettings
import com.example.domain.model.WizardStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job as CoroutineJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

class JobRepository(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    private val jobFile = File(context.filesDir, "last_job.json")
    private val scope = CoroutineScope(Dispatchers.IO)
    private var autosaveJob: CoroutineJob? = null

    private val _currentJob = MutableStateFlow<Job?>(null)
    val currentJob: StateFlow<Job?> = _currentJob.asStateFlow()

    init {
        loadPersistedJob()
    }

    private fun loadPersistedJob() {
        try {
            if (jobFile.exists()) {
                val content = jobFile.readText()
                if (content.isNotBlank()) {
                    val loaded = json.decodeFromString<Job>(content)
                    // If app or process was killed during export: reset any unfinished clip to DRAFT
                    // so on resume it restarts that clip from scratch without corrupted state
                    val sanitizedClips = loaded.clips.map { clip ->
                        if (clip.status == ClipStatus.PREPARING || clip.status == ClipStatus.RENDERING) {
                            clip.copy(status = ClipStatus.DRAFT, failureReason = null)
                        } else {
                            clip
                        }
                    }
                    val sanitizedJob = loaded.copy(clips = sanitizedClips)
                    _currentJob.value = sanitizedJob
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            _currentJob.value = null
        }
    }

    fun updateJob(job: Job) {
        _currentJob.value = job
        scheduleAutosave(job)
    }

    private fun scheduleAutosave(job: Job) {
        autosaveJob?.cancel()
        autosaveJob = scope.launch {
            delay(500) // 500ms debounce
            saveToDisk(job)
        }
    }

    suspend fun saveImmediately(job: Job) {
        withContext(Dispatchers.IO) {
            saveToDisk(job)
        }
    }

    private fun saveToDisk(job: Job) {
        try {
            val serialized = json.encodeToString(job)
            jobFile.writeText(serialized)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun clearJob() {
        _currentJob.value = null
        scope.launch {
            if (jobFile.exists()) {
                jobFile.delete()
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
        sourceRotationDeg: Int = 0
    ): Job {
        val initialClip = Clip(
            id = "clip_1",
            title = "Hook Highlight",
            startMs = 0L,
            endMs = (30_000L).coerceAtMost(durationMs)
        )
        val newJob = Job(
            sourceUri = sourceUri,
            sourceName = sourceName,
            sourceDurationMs = durationMs,
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
            sourceFrameRate = sourceFrameRate,
            sourceBitrateBps = sourceBitrateBps,
            sourceRotationDeg = sourceRotationDeg,
            clips = listOf(initialClip),
            settings = JobSettings(),
            currentStepId = WizardStep.CLIP.id,
            activeClipId = initialClip.id
        )
        updateJob(newJob)
        return newJob
    }
}
