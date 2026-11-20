package com.example.domain.job

import android.content.Context
import android.net.Uri
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.model.Background
import com.example.domain.model.Clip
import com.example.domain.model.ClipPhase
import com.example.domain.model.ClipQueueProgress
import com.example.domain.model.ClipStatus
import com.example.domain.model.JobSettings
import com.example.domain.model.JobStepType
import com.example.domain.model.Layout
import com.example.domain.model.QueueJobStatus
import com.example.domain.model.QueueMode
import com.example.domain.model.QueuedJob
import com.example.domain.model.Recipe
import com.example.domain.model.StepVisualState
import com.example.domain.model.ZoomMode
import com.example.domain.model.computeClipSettingsHash
import com.example.util.TimeUtil
import java.io.File
import java.util.Locale

data class ClipStageHashes(
    val sourceHash: String,
    val transcriptHash: String,
    val planHash: String,
    val renderHash: String
)

enum class RedoStage {
    NONE,
    RENDER_ONLY,
    PLAN_AND_RENDER,
    TRANSCRIBE_PLAN_AND_RENDER
}

data class ClipRedoImpact(
    val clipId: String,
    val clipTitle: String,
    val stage: RedoStage,
    val hasManualPlanItems: Boolean
)

data class JobRedoSummary(
    val clipImpacts: List<ClipRedoImpact>,
    val reTranscribeCount: Int,
    val rePlanCount: Int,
    val reRenderCount: Int,
    val manualItemsClipCount: Int,
    val affectedSteps: Set<JobStepType>,
    val summaryText: String
) {
    val hasChangesToRedo: Boolean
        get() = reTranscribeCount > 0 || rePlanCount > 0 || reRenderCount > 0
}

/**
 * Pure shared dependency map, stage hashing, step visual state, and summary formatting
 * used consistently across QueueScreen, JobScreen, EditModeWrapper, and QueueWorker.
 */
object JobDependencyMap {

    /**
     * Source file and clip range. A change redoes transcription, zoom planning, and rendering.
     */
    fun computeSourceHash(sourceUri: String, clip: Clip): String {
        return "src:${sourceUri}|${clip.startMs}|${clip.endMs}".hashCode().toString()
    }

    /**
     * Source, range, transcription quality, and custom words.
     * A change redoes transcription, then planning and rendering.
     */
    fun computeTranscriptHash(sourceUri: String, clip: Clip, settings: JobSettings): String {
        val raw = buildString {
            append(sourceUri)
            append('|').append(clip.startMs)
            append('|').append(clip.endMs)
            append('|').append(settings.captionSettings.mode)
            append('|').append(settings.captionSettings.quality)
            append('|').append(settings.customWords.trim())
        }
        return "tr:${raw.hashCode()}"
    }

    /**
     * Words (text, timing, key status) plus zoom, text card settings.
     * A change redoes planning (auto items only; manual items kept) and rendering.
     */
    fun computePlanHash(clip: Clip, settings: JobSettings): String {
        val activeWords = clip.words.filter { !it.outsideClip }.joinToString(";") { w ->
            "${w.text}:${w.startMs}:${w.endMs}:${w.style?.isKey == true}"
        }
        val raw = buildString {
            append(activeWords)
            append('|').append(settings.zoomSettings.mode)
            append('|').append(settings.zoomSettings.intensity)
            append('|').append(settings.zoomSettings.strength)
            append('|').append(settings.zoomSettings.textCardsEnabled)
            append('|').append(settings.zoomSettings.textCardsPace)
        }
        return "pl:${raw.hashCode()}"
    }

    /**
     * Everything visual: template, font, layout, background, sharpening, quality, resolution, sound, overlays.
     * A change redoes rendering only.
     */
    fun computeRenderHash(clip: Clip, settings: JobSettings): String {
        return "rd:${computeClipSettingsHash(clip, settings)}"
    }

    fun computeAllHashes(sourceUri: String, clip: Clip, settings: JobSettings): ClipStageHashes {
        return ClipStageHashes(
            sourceHash = computeSourceHash(sourceUri, clip),
            transcriptHash = computeTranscriptHash(sourceUri, clip, settings),
            planHash = computePlanHash(clip, settings),
            renderHash = computeRenderHash(clip, settings)
        )
    }

    fun stampPreparedHashes(clip: Clip, sourceUri: String, settings: JobSettings): Clip {
        return clip.copy(
            sourceHash = computeSourceHash(sourceUri, clip),
            transcriptHash = computeTranscriptHash(sourceUri, clip, settings),
            planHash = computePlanHash(clip, settings)
        )
    }

    fun stampAllCompletedHashes(clip: Clip, sourceUri: String, settings: JobSettings): Clip {
        val hashes = computeAllHashes(sourceUri, clip, settings)
        return clip.copy(
            sourceHash = hashes.sourceHash,
            transcriptHash = hashes.transcriptHash,
            planHash = hashes.planHash,
            renderHash = hashes.renderHash,
            renderedSettingsHash = hashes.renderHash,
            outdated = false
        )
    }

    fun clipHasManualPlanItems(clip: Clip): Boolean {
        return clip.zoomMoments.any { !it.auto } || clip.textCards.any { !it.auto }
    }

    /**
     * Evaluates what needs redoing on [clip] when moving to [newSourceUri] and [newSettings].
     */
    fun evaluateClipRedo(
        oldSourceUri: String,
        newSourceUri: String,
        clip: Clip,
        newSettings: JobSettings,
        jobStatus: QueueJobStatus
    ): ClipRedoImpact {
        val hasManual = clipHasManualPlanItems(clip)

        // Clips that haven't been prepared or rendered yet don't generate redo warnings
        val hasPriorWork = clip.sourceHash != null ||
            clip.transcriptHash != null ||
            clip.planHash != null ||
            clip.renderHash != null ||
            clip.renderedSettingsHash != null ||
            clip.words.isNotEmpty() ||
            clip.outputs.isNotEmpty() ||
            jobStatus == QueueJobStatus.READY_TO_REVIEW ||
            jobStatus == QueueJobStatus.DONE

        if (!hasPriorWork) {
            return ClipRedoImpact(clip.id, clip.title, RedoStage.NONE, hasManual)
        }

        val expectedSrc = computeSourceHash(newSourceUri, clip)
        val expectedTr = computeTranscriptHash(newSourceUri, clip, newSettings)
        val expectedPlan = computePlanHash(clip, newSettings)
        val expectedRender = computeRenderHash(clip, newSettings)

        val storedSrc = clip.sourceHash ?: computeSourceHash(oldSourceUri, clip)
        val storedTr = clip.transcriptHash
        val storedPlan = clip.planHash
        val storedRender = clip.renderHash ?: clip.renderedSettingsHash

        val stage = when {
            oldSourceUri != newSourceUri -> RedoStage.TRANSCRIBE_PLAN_AND_RENDER
            clip.sourceHash != null && storedSrc != expectedSrc -> RedoStage.TRANSCRIBE_PLAN_AND_RENDER
            storedTr != null && storedTr != expectedTr -> RedoStage.TRANSCRIBE_PLAN_AND_RENDER
            storedPlan != null && storedPlan != expectedPlan -> RedoStage.PLAN_AND_RENDER
            storedRender != null && storedRender != expectedRender -> RedoStage.RENDER_ONLY
            clip.outputs.isEmpty() && jobStatus == QueueJobStatus.DONE -> RedoStage.TRANSCRIBE_PLAN_AND_RENDER
            else -> RedoStage.NONE
        }

        return ClipRedoImpact(
            clipId = clip.id,
            clipTitle = clip.title,
            stage = stage,
            hasManualPlanItems = hasManual
        )
    }

    fun evaluateJobRedo(
        originalJob: QueuedJob,
        newSourceUri: String,
        newClips: List<Clip>,
        newSettings: JobSettings,
        editedStep: JobStepType? = null
    ): JobRedoSummary {
        val impacts = newClips.map { clip ->
            evaluateClipRedo(
                oldSourceUri = originalJob.sourceUri,
                newSourceUri = newSourceUri,
                clip = clip,
                newSettings = newSettings,
                jobStatus = originalJob.status
            )
        }

        var reTranscribe = 0
        var rePlan = 0
        var reRender = 0
        var manualCount = 0

        for (impact in impacts) {
            when (impact.stage) {
                RedoStage.TRANSCRIBE_PLAN_AND_RENDER -> {
                    reTranscribe++
                    rePlan++
                    reRender++
                    if (impact.hasManualPlanItems) manualCount++
                }
                RedoStage.PLAN_AND_RENDER -> {
                    rePlan++
                    reRender++
                    if (impact.hasManualPlanItems) manualCount++
                }
                RedoStage.RENDER_ONLY -> {
                    reRender++
                }
                RedoStage.NONE -> Unit
            }
        }

        val affectedSteps = mutableSetOf<JobStepType>()
        if (reTranscribe > 0) {
            if (originalJob.sourceUri != newSourceUri || editedStep == JobStepType.SOURCE) {
                affectedSteps.add(JobStepType.SOURCE)
            }
            if (editedStep == JobStepType.CLIPS || originalJob.clips != newClips) {
                affectedSteps.add(JobStepType.CLIPS)
            }
            affectedSteps.add(JobStepType.CAPTIONS)
            affectedSteps.add(JobStepType.ZOOM)
            affectedSteps.add(JobStepType.OUTPUT)
        } else if (rePlan > 0) {
            affectedSteps.add(JobStepType.ZOOM)
            affectedSteps.add(JobStepType.OUTPUT)
        } else if (reRender > 0) {
            if (editedStep != null) affectedSteps.add(editedStep)
            affectedSteps.add(JobStepType.OUTPUT)
        }

        val summary = buildRedoSummaryMessage(
            reTranscribe = reTranscribe,
            rePlan = rePlan,
            reRender = reRender,
            manualCount = manualCount,
            jobMode = originalJob.mode,
            jobStatus = originalJob.status
        )

        return JobRedoSummary(
            clipImpacts = impacts,
            reTranscribeCount = reTranscribe,
            rePlanCount = rePlan,
            reRenderCount = reRender,
            manualItemsClipCount = manualCount,
            affectedSteps = affectedSteps,
            summaryText = summary
        )
    }

    fun buildRedoSummaryMessage(
        reTranscribe: Int,
        rePlan: Int,
        reRender: Int,
        manualCount: Int,
        jobMode: QueueMode,
        jobStatus: QueueJobStatus
    ): String {
        fun plural(n: Int) = if (n == 1) "1 clip" else "$n clips"

        if (reTranscribe == 0 && rePlan == 0 && reRender == 0) {
            return "No reprocessing needed."
        }

        val parts = mutableListOf<String>()
        when {
            reTranscribe > 0 -> {
                val base = "Re-transcribes ${plural(reTranscribe)}"
                parts.add(
                    if (jobStatus == QueueJobStatus.DONE || jobMode == QueueMode.AUTO_EXPORT) {
                        "$base, then re-plans & re-renders"
                    } else {
                        "$base & re-plans"
                    }
                )
            }
            rePlan > 0 -> {
                val suffix = if (jobStatus == QueueJobStatus.DONE || jobMode == QueueMode.AUTO_EXPORT) " & re-renders" else ""
                parts.add("Re-plans ${plural(rePlan)}$suffix")
            }
            reRender > 0 -> {
                parts.add("Only re-renders ${plural(reRender)}")
            }
        }
        if (manualCount > 0 && (reTranscribe > 0 || rePlan > 0)) {
            parts.add("Manual zoom & card edits on ${plural(manualCount)} will be kept.")
        }
        if (jobStatus == QueueJobStatus.DONE) {
            parts.add("Existing exported files stay safe until new renders succeed.")
        }
        return parts.joinToString("\n")
    }

    /**
     * Marks affected clips as outdated and clears ONLY the invalidated stage hashes while
     * preserving existing DONE outputs and manual zoom/text-card edits.
     */
    fun applyEditsWithInvalidation(
        originalJob: QueuedJob,
        newSourceUri: String,
        newSourceName: String = originalJob.name,
        newDurationMs: Long = originalJob.sourceDurationMs,
        newWidth: Int = originalJob.sourceWidth,
        newHeight: Int = originalJob.sourceHeight,
        newFps: Float = originalJob.sourceFrameRate,
        newBitrateBps: Long = originalJob.sourceBitrateBps,
        newRotationDeg: Int = originalJob.sourceRotationDeg,
        newClips: List<Clip>,
        newSettings: JobSettings,
        editedStep: JobStepType? = null
    ): QueuedJob {
        val summary = evaluateJobRedo(originalJob, newSourceUri, newClips, newSettings, editedStep)
        val impactMap = summary.clipImpacts.associateBy { it.clipId }
        val isPostPrepStatus = originalJob.status == QueueJobStatus.READY_TO_REVIEW || originalJob.status == QueueJobStatus.DONE

        val updatedClips = newClips.map { clip ->
            val impact = impactMap[clip.id]
            when (impact?.stage ?: RedoStage.NONE) {
                RedoStage.TRANSCRIBE_PLAN_AND_RENDER -> {
                    clip.copy(
                        words = emptyList(),
                        sourceHash = null,
                        transcriptHash = null,
                        planHash = null,
                        renderHash = null,
                        outdated = isPostPrepStatus
                    )
                }
                RedoStage.PLAN_AND_RENDER -> {
                    clip.copy(
                        planHash = null,
                        renderHash = null,
                        outdated = isPostPrepStatus
                    )
                }
                RedoStage.RENDER_ONLY -> {
                    if (originalJob.status == QueueJobStatus.DONE) {
                        clip.copy(renderHash = null, outdated = true)
                    } else if (originalJob.status == QueueJobStatus.READY_TO_REVIEW) {
                        // In READY_TO_REVIEW, Studio renders captions/layout/output live; update renderHash without requiring re-transcribe
                        clip.copy(renderHash = computeRenderHash(clip, newSettings), outdated = false)
                    } else {
                        clip.copy(renderHash = null)
                    }
                }
                RedoStage.NONE -> {
                    if (isPostPrepStatus && clip.sourceHash == null && clip.outputs.isEmpty() && clip.words.isEmpty()) {
                        // Newly added clip on an already-prepared/done job
                        clip.copy(outdated = true)
                    } else {
                        clip
                    }
                }
            }
        }

        val existingProgById = originalJob.clipProgress.associateBy { it.clipId }
        val updatedProgress = updatedClips.map { clip ->
            val existing = existingProgById[clip.id]
            when {
                clip.outdated -> ClipQueueProgress(
                    clipId = clip.id,
                    title = clip.title,
                    phase = ClipPhase.WAITING,
                    progressPct = 0
                )
                existing != null -> existing.copy(title = clip.title)
                else -> ClipQueueProgress(
                    clipId = clip.id,
                    title = clip.title,
                    phase = if (clip.status == ClipStatus.DONE) ClipPhase.DONE else ClipPhase.WAITING,
                    progressPct = if (clip.status == ClipStatus.DONE) 100 else 0
                )
            }
        }

        val combinedOutdatedSteps = if (isPostPrepStatus && updatedClips.any { it.outdated }) {
            originalJob.outdatedSteps + summary.affectedSteps
        } else if (!updatedClips.any { it.outdated }) {
            emptySet()
        } else {
            originalJob.outdatedSteps
        }

        return originalJob.copy(
            name = newSourceName.substringBeforeLast(".").ifBlank { originalJob.name },
            sourceUri = newSourceUri,
            sourceDurationMs = newDurationMs,
            sourceWidth = newWidth,
            sourceHeight = newHeight,
            sourceFrameRate = newFps,
            sourceBitrateBps = newBitrateBps,
            sourceRotationDeg = newRotationDeg,
            sourceMissing = if (newSourceUri != originalJob.sourceUri) false else originalJob.sourceMissing,
            clips = updatedClips,
            settings = newSettings,
            clipProgress = updatedProgress,
            outdatedSteps = combinedOutdatedSteps
        )
    }

    /**
     * Computes visual state for the 6 step icons on both Queue cards and Job screen rows.
     */
    fun computeJobStepStates(queuedJob: QueuedJob): Map<JobStepType, StepVisualState> {
        val activeProg = queuedJob.clipProgress.firstOrNull {
            it.phase == ClipPhase.TRANSCRIBING || it.phase == ClipPhase.PLANNING || it.phase == ClipPhase.RENDERING
        }
        val anyOutdated = queuedJob.clips.any { it.outdated } || queuedJob.outdatedSteps.isNotEmpty()
        val hasPreparedAny = queuedJob.clips.any { it.words.isNotEmpty() || it.planHash != null }

        fun baseDoneOrWaiting(doneCondition: Boolean, step: JobStepType): StepVisualState {
            if (queuedJob.sourceMissing && step == JobStepType.SOURCE) return StepVisualState.OUTDATED
            if (anyOutdated && step in queuedJob.outdatedSteps) return StepVisualState.OUTDATED
            return if (doneCondition) StepVisualState.DONE else StepVisualState.WAITING
        }

        return when (queuedJob.status) {
            QueueJobStatus.DRAFT -> mapOf(
                JobStepType.SOURCE to if (queuedJob.sourceMissing) StepVisualState.OUTDATED else if (queuedJob.sourceUri.isNotBlank()) StepVisualState.DONE else StepVisualState.WAITING,
                JobStepType.CLIPS to if (queuedJob.clips.isNotEmpty()) StepVisualState.DONE else StepVisualState.WAITING,
                JobStepType.CAPTIONS to StepVisualState.WAITING,
                JobStepType.LAYOUT to StepVisualState.WAITING,
                JobStepType.ZOOM to StepVisualState.WAITING,
                JobStepType.OUTPUT to StepVisualState.WAITING
            )
            QueueJobStatus.QUEUED -> mapOf(
                JobStepType.SOURCE to baseDoneOrWaiting(queuedJob.sourceUri.isNotBlank(), JobStepType.SOURCE),
                JobStepType.CLIPS to baseDoneOrWaiting(queuedJob.clips.isNotEmpty(), JobStepType.CLIPS),
                JobStepType.CAPTIONS to baseDoneOrWaiting(false, JobStepType.CAPTIONS),
                JobStepType.LAYOUT to baseDoneOrWaiting(false, JobStepType.LAYOUT),
                JobStepType.ZOOM to baseDoneOrWaiting(false, JobStepType.ZOOM),
                JobStepType.OUTPUT to baseDoneOrWaiting(false, JobStepType.OUTPUT)
            )
            QueueJobStatus.PREPARING, QueueJobStatus.RENDERING -> {
                val phase = activeProg?.phase
                val captionsState = when {
                    phase == ClipPhase.TRANSCRIBING -> StepVisualState.RUNNING
                    phase == ClipPhase.PLANNING || phase == ClipPhase.RENDERING || hasPreparedAny -> StepVisualState.DONE
                    else -> StepVisualState.WAITING
                }
                val zoomState = when {
                    phase == ClipPhase.PLANNING -> StepVisualState.RUNNING
                    phase == ClipPhase.RENDERING || queuedJob.clips.all { it.planHash != null } -> StepVisualState.DONE
                    else -> StepVisualState.WAITING
                }
                val layoutState = if (phase == ClipPhase.RENDERING || queuedJob.status == QueueJobStatus.RENDERING) {
                    StepVisualState.DONE
                } else {
                    StepVisualState.WAITING
                }
                val outputState = if (phase == ClipPhase.RENDERING) StepVisualState.RUNNING else StepVisualState.WAITING

                mapOf(
                    JobStepType.SOURCE to if (queuedJob.sourceMissing) StepVisualState.OUTDATED else StepVisualState.DONE,
                    JobStepType.CLIPS to StepVisualState.DONE,
                    JobStepType.CAPTIONS to captionsState,
                    JobStepType.LAYOUT to layoutState,
                    JobStepType.ZOOM to zoomState,
                    JobStepType.OUTPUT to outputState
                )
            }
            QueueJobStatus.READY_TO_REVIEW -> mapOf(
                JobStepType.SOURCE to baseDoneOrWaiting(true, JobStepType.SOURCE),
                JobStepType.CLIPS to baseDoneOrWaiting(true, JobStepType.CLIPS),
                JobStepType.CAPTIONS to baseDoneOrWaiting(true, JobStepType.CAPTIONS),
                JobStepType.LAYOUT to baseDoneOrWaiting(true, JobStepType.LAYOUT),
                JobStepType.ZOOM to baseDoneOrWaiting(true, JobStepType.ZOOM),
                JobStepType.OUTPUT to if (JobStepType.OUTPUT in queuedJob.outdatedSteps) StepVisualState.OUTDATED else StepVisualState.WAITING
            )
            QueueJobStatus.DONE -> mapOf(
                JobStepType.SOURCE to baseDoneOrWaiting(true, JobStepType.SOURCE),
                JobStepType.CLIPS to baseDoneOrWaiting(true, JobStepType.CLIPS),
                JobStepType.CAPTIONS to baseDoneOrWaiting(true, JobStepType.CAPTIONS),
                JobStepType.LAYOUT to baseDoneOrWaiting(true, JobStepType.LAYOUT),
                JobStepType.ZOOM to baseDoneOrWaiting(true, JobStepType.ZOOM),
                JobStepType.OUTPUT to baseDoneOrWaiting(true, JobStepType.OUTPUT)
            )
            QueueJobStatus.PAUSED, QueueJobStatus.FAILED -> mapOf(
                JobStepType.SOURCE to baseDoneOrWaiting(!queuedJob.sourceMissing && queuedJob.sourceUri.isNotBlank(), JobStepType.SOURCE),
                JobStepType.CLIPS to baseDoneOrWaiting(queuedJob.clips.isNotEmpty(), JobStepType.CLIPS),
                JobStepType.CAPTIONS to baseDoneOrWaiting(queuedJob.clips.all { it.transcriptHash != null || it.words.isNotEmpty() }, JobStepType.CAPTIONS),
                JobStepType.LAYOUT to baseDoneOrWaiting(queuedJob.clips.all { it.outputs.isNotEmpty() }, JobStepType.LAYOUT),
                JobStepType.ZOOM to baseDoneOrWaiting(queuedJob.clips.all { it.planHash != null }, JobStepType.ZOOM),
                JobStepType.OUTPUT to baseDoneOrWaiting(queuedJob.clips.all { it.outputs.isNotEmpty() && !it.outdated }, JobStepType.OUTPUT)
            )
        }
    }

    /**
     * One-line summary string for each step row on JobScreen.
     */
    fun computeJobStepSummary(queuedJob: QueuedJob, step: JobStepType): String {
        val s = queuedJob.settings
        return when (step) {
            JobStepType.SOURCE -> {
                if (queuedJob.sourceMissing) {
                    "Source file missing — tap Relink"
                } else {
                    val dur = TimeUtil.formatMs(queuedJob.sourceDurationMs)
                    "${queuedJob.name} • $dur • ${queuedJob.sourceWidth}×${queuedJob.sourceHeight}"
                }
            }
            JobStepType.CLIPS -> {
                val count = queuedJob.clips.size
                val totalMs = queuedJob.clips.sumOf { (it.endMs - it.startMs).coerceAtLeast(0L) }
                val customLayoutCount = queuedJob.clips.count { it.layoutOverride != null }
                val base = "$count clip${if (count == 1) "" else "s"} • ${TimeUtil.formatMs(totalMs)} total"
                if (customLayoutCount > 0) "$base • $customLayoutCount custom layout" else base
            }
            JobStepType.CAPTIONS -> {
                if (!s.captionSettings.enabled) {
                    "Off"
                } else {
                    val modeTag = if (s.captionSettings.mode == com.example.domain.model.TranscriptionMode.ONLINE_CLOUD) {
                        "Online"
                    } else {
                        s.captionSettings.quality.replaceFirstChar { it.uppercase() }
                    }
                    val tpl = BuiltInTemplates.getById(s.captionSettings.templateId).name
                    "On • $modeTag • $tpl"
                }
            }
            JobStepType.LAYOUT -> {
                val modeName = when (s.layout) {
                    is Layout.Fit -> "Fit"
                    is Layout.Fill -> "Fill"
                    is Layout.Split -> "Split"
                }
                val bgDesc = when (val lay = s.layout) {
                    is Layout.Fit -> when (val bg = lay.background) {
                        is Background.Blur -> "Blur ${(bg.strength * 100).toInt()}%"
                        is Background.Color -> "Solid color"
                        is Background.Gradient -> "Gradient"
                        is Background.Image -> "Image"
                    }
                    is Layout.Fill -> "Full frame"
                    is Layout.Split -> "Ratio ${(lay.ratio * 100).toInt()}%"
                }
                "${s.aspect.shortLabel} • $modeName • $bgDesc"
            }
            JobStepType.ZOOM -> {
                val cardsLabel = if (s.zoomSettings.textCardsEnabled) {
                    "Text cards ${s.zoomSettings.textCardsPace}"
                } else {
                    "Text cards Off"
                }
                if (s.zoomSettings.mode == ZoomMode.OFF) {
                    "Off • $cardsLabel"
                } else {
                    "Auto (${s.zoomSettings.intensity.label}) • $cardsLabel"
                }
            }
            JobStepType.OUTPUT -> {
                val soundLabel = when {
                    s.audioSettings.muted -> "Muted"
                    s.audioSettings.normalizeLoudness -> "-14 LUFS ${s.audioSettings.volumePct.toInt()}%"
                    else -> "Vol ${s.audioSettings.volumePct.toInt()}%"
                }
                val sharpLabel = s.sharpeningMode.label
                val modeLabel = if (queuedJob.mode == QueueMode.AUTO_EXPORT) "Auto export" else "Review first"
                "${s.resolution} • ${s.encodingQuality.label} • Sharp: $sharpLabel • $soundLabel • $modeLabel"
            }
        }
    }

    fun applyRecipeToJob(queuedJob: QueuedJob, recipe: Recipe): QueuedJob {
        val updatedLayout = Layout.Fit(
            window = recipe.videoWindow,
            background = recipe.background
        )
        val cur = queuedJob.settings
        val updatedSettings = cur.copy(
            layout = updatedLayout,
            audioSettings = recipe.audioSettings,
            sharpeningMode = recipe.sharpeningMode,
            sharpeningCustomPct = recipe.sharpeningCustomPct,
            encodingQuality = recipe.encodingQuality,
            useHevc = recipe.useHevc,
            aspect = recipe.aspect ?: cur.aspect,
            aspectRatio = (recipe.aspect ?: cur.aspect).shortLabel,
            resolution = recipe.resolution ?: cur.resolution,
            captionSettings = cur.captionSettings.copy(
                enabled = recipe.captionsEnabled ?: cur.captionSettings.enabled,
                quality = recipe.captionQuality ?: cur.captionSettings.quality,
                templateId = recipe.captionTemplateId ?: cur.captionSettings.templateId
            ),
            zoomSettings = cur.zoomSettings.copy(
                mode = recipe.zoomMode ?: cur.zoomSettings.mode,
                intensity = recipe.zoomIntensity ?: cur.zoomSettings.intensity,
                textCardsEnabled = recipe.textCardsEnabled ?: cur.zoomSettings.textCardsEnabled,
                textCardsPace = recipe.textCardsPace ?: cur.zoomSettings.textCardsPace
            )
        )
        return applyEditsWithInvalidation(
            originalJob = queuedJob,
            newSourceUri = queuedJob.sourceUri,
            newClips = queuedJob.clips,
            newSettings = updatedSettings,
            editedStep = JobStepType.OUTPUT
        ).copy(recipeSnapshot = recipe)
    }

    fun buildRecipeFromQueuedJob(queuedJob: QueuedJob, name: String): Recipe {
        val s = queuedJob.settings
        val fitLayout = s.layout as? Layout.Fit
        val window = when (val lay = s.layout) {
            is Layout.Fit -> lay.resolvedWindow()
            is Layout.Fill -> lay.resolvedWindow()
            is Layout.Split -> com.example.domain.model.VideoWindow()
        }
        val bg = fitLayout?.background ?: Background.Blur(0.6f)
        return Recipe(
            name = name.ifBlank { "${queuedJob.name} Recipe" },
            videoWindow = window,
            background = bg,
            audioSettings = s.audioSettings,
            sharpeningMode = s.sharpeningMode,
            sharpeningCustomPct = s.sharpeningCustomPct,
            encodingQuality = s.encodingQuality,
            useHevc = s.useHevc,
            aspect = s.aspect,
            resolution = s.resolution,
            captionsEnabled = s.captionSettings.enabled,
            captionQuality = s.captionSettings.quality,
            captionTemplateId = s.captionSettings.templateId,
            zoomMode = s.zoomSettings.mode,
            zoomIntensity = s.zoomSettings.intensity,
            textCardsEnabled = s.zoomSettings.textCardsEnabled,
            textCardsPace = s.zoomSettings.textCardsPace
        )
    }

    fun computeOverallJobProgressPercent(queuedJob: QueuedJob): Int {
        if (queuedJob.clips.isEmpty()) return 0
        if (queuedJob.status == QueueJobStatus.DONE && queuedJob.clips.none { it.outdated }) return 100
        if (queuedJob.status == QueueJobStatus.READY_TO_REVIEW && queuedJob.clips.none { it.outdated }) return 100
        val total = queuedJob.clips.size
        val sum = queuedJob.clips.sumOf { clip ->
            val prog = queuedJob.clipProgress.find { it.clipId == clip.id }
            when {
                clip.outdated -> 0
                prog?.phase == ClipPhase.DONE -> 100
                prog?.phase == ClipPhase.FAILED -> 100
                else -> (prog?.progressPct ?: 0).coerceIn(0, 99)
            }
        }
        return (sum / total).coerceIn(0, 100)
    }
}

object SourceProbeHelper {
    fun isSourceReadable(context: Context, uriString: String): Boolean {
        if (uriString.isBlank()) return false
        return try {
            val uri = Uri.parse(uriString)
            when (uri.scheme?.lowercase(Locale.US)) {
                "file" -> {
                    val path = uri.path ?: return false
                    File(path).exists() && File(path).canRead()
                }
                "android.resource" -> true
                "content" -> {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
                }
                else -> File(uriString).exists()
            }
        } catch (t: Throwable) {
            com.example.util.AppErrorReporter.report("SourceProbeHelper.isSourceReadable", t, com.example.util.AppErrorSeverity.WARNING, showBanner = false)
            false
        }
    }
}
