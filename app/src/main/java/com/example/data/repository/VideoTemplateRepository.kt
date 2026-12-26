package com.example.data.repository

import com.example.domain.model.Job
import com.example.domain.model.VideoTemplate
import com.example.domain.model.VideoTemplateGroup
import com.example.domain.model.VideoTemplateMapper
import com.example.domain.transcription.PauseSensitivity
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Device-local offline repository for Video Templates.
 * Persists templates atomically to [storageFile] as JSON so everything works offline.
 */
class VideoTemplateRepository(
    private val storageFile: File
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private val _templates = MutableStateFlow<List<VideoTemplate>>(loadFromDisk())
    val templates: StateFlow<List<VideoTemplate>> = _templates.asStateFlow()

    private fun loadFromDisk(): List<VideoTemplate> {
        return try {
            if (!storageFile.exists()) return emptyList()
            val raw = storageFile.readText()
            if (raw.isBlank()) return emptyList()
            json.decodeFromString<List<VideoTemplate>>(raw)
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "VideoTemplateRepository.loadFromDisk",
                throwable = t,
                userMessage = "Could not load saved templates.",
                severity = AppErrorSeverity.WARNING,
                showBanner = false
            )
            emptyList()
        }
    }

    private fun persistToDisk(list: List<VideoTemplate>): Boolean {
        return try {
            storageFile.parentFile?.mkdirs()
            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(json.encodeToString(list))
            if (storageFile.exists()) {
                if (!tmp.renameTo(storageFile)) {
                    storageFile.writeText(tmp.readText())
                    tmp.delete()
                }
            } else {
                if (!tmp.renameTo(storageFile)) {
                    storageFile.writeText(tmp.readText())
                    tmp.delete()
                }
            }
            true
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "VideoTemplateRepository.persistToDisk",
                throwable = t,
                userMessage = "Could not save template.",
                severity = AppErrorSeverity.ERROR,
                showBanner = false
            )
            false
        }
    }

    fun getById(id: String?): VideoTemplate? {
        if (id.isNullOrBlank()) return null
        return _templates.value.firstOrNull { it.id == id }
    }

    fun saveFromJob(
        name: String,
        job: Job,
        clipId: String?,
        pauseSensitivity: PauseSensitivity
    ): Result<VideoTemplate> {
        val trimmed = name.trim().ifBlank { "Template ${_templates.value.size + 1}" }
        val clip = clipId?.let { id -> job.clips.find { it.id == id } }
            ?: job.clips.find { it.id == job.activeClipId }
            ?: job.clips.firstOrNull()
        val settings = VideoTemplateMapper.extractStyleSettings(
            job = job,
            clip = clip,
            pauseSensitivityOverride = pauseSensitivity
        )
        val included = VideoTemplateMapper.availableGroups(settings)
        val now = System.currentTimeMillis()
        val template = VideoTemplate(
            name = trimmed,
            settings = settings,
            includedGroups = included,
            enabledGroups = VideoTemplateGroup.defaultEnabledFor(included),
            createdAt = now,
            updatedAt = now
        )
        val next = _templates.value + template
        return if (persistToDisk(next)) {
            _templates.value = next
            Result.success(template)
        } else {
            Result.failure(IllegalStateException("Template save failed"))
        }
    }

    fun rename(id: String, newName: String): Boolean {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        var changed = false
        val next = _templates.value.map { tpl ->
            if (tpl.id == id) {
                changed = true
                tpl.copy(name = trimmed, updatedAt = System.currentTimeMillis())
            } else {
                tpl
            }
        }
        if (!changed) return false
        if (!persistToDisk(next)) return false
        _templates.value = next
        return true
    }

    fun delete(id: String): Boolean {
        val next = _templates.value.filterNot { it.id == id }
        if (next.size == _templates.value.size) return false
        if (!persistToDisk(next)) return false
        _templates.value = next
        return true
    }

    fun updateFromJob(
        id: String,
        job: Job,
        clipId: String?,
        pauseSensitivity: PauseSensitivity
    ): Boolean {
        val clip = clipId?.let { target -> job.clips.find { it.id == target } }
            ?: job.clips.find { it.id == job.activeClipId }
            ?: job.clips.firstOrNull()
        val newSettings = VideoTemplateMapper.extractStyleSettings(
            job = job,
            clip = clip,
            pauseSensitivityOverride = pauseSensitivity
        )
        val newIncluded = VideoTemplateMapper.availableGroups(newSettings)
        var found = false
        val next = _templates.value.map { tpl ->
            if (tpl.id == id) {
                found = true
                val preservedEnabled = tpl.enabledGroups.intersect(newIncluded)
                tpl.copy(
                    settings = newSettings,
                    includedGroups = newIncluded,
                    enabledGroups = preservedEnabled,
                    updatedAt = System.currentTimeMillis()
                )
            } else {
                tpl
            }
        }
        if (!found) return false
        if (!persistToDisk(next)) return false
        _templates.value = next
        return true
    }

    fun setGroupEnabled(id: String, group: VideoTemplateGroup, enabled: Boolean): VideoTemplate? {
        var updated: VideoTemplate? = null
        val next = _templates.value.map { tpl ->
            if (tpl.id == id && group in tpl.includedGroups) {
                val nextEnabled = if (enabled) {
                    tpl.enabledGroups + group
                } else {
                    tpl.enabledGroups - group
                }
                val copy = tpl.copy(enabledGroups = nextEnabled, updatedAt = System.currentTimeMillis())
                updated = copy
                copy
            } else {
                tpl
            }
        }
        if (updated == null) return null
        if (!persistToDisk(next)) return null
        _templates.value = next
        return updated
    }
}
