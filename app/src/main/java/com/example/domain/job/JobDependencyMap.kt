package com.example.domain.job

import android.content.Context
import android.net.Uri
import com.example.domain.model.Clip
import com.example.domain.model.JobSettings
import com.example.domain.model.computeClipSettingsHash
import java.io.File
import java.util.Locale

data class ClipStageHashes(
    val sourceHash: String,
    val transcriptHash: String,
    val planHash: String,
    val renderHash: String
)

/**
 * Shared stage hashing and source readability helper.
 */
object JobDependencyMap {

    /**
     * Source file and clip range. A change invalidates transcription, planning, and rendering.
     */
    fun computeSourceHash(sourceUri: String, clip: Clip): String {
        return "src:${sourceUri}|${clip.startMs}|${clip.endMs}".hashCode().toString()
    }

    /**
     * Source, range, transcription quality, and custom words.
     */
    fun computeTranscriptHash(sourceUri: String, clip: Clip, settings: JobSettings): String {
        val raw = buildString {
            append(sourceUri)
            append('|').append(clip.startMs)
            append('|').append(clip.endMs)
            append('|').append(settings.captionSettings.mode)
            append('|').append(settings.captionSettings.quality)
            append('|').append(settings.captionSettings.languageCode)
            append('|').append(settings.customWords.trim())
        }
        return "tr:${raw.hashCode()}"
    }

    /**
     * Words (text, timing, key status) plus text card settings.
     */
    fun computePlanHash(clip: Clip, settings: JobSettings): String {
        val activeWords = clip.words.filter { !it.outsideClip }.joinToString(";") { w ->
            "${w.text}:${w.startMs}:${w.endMs}:${w.style?.isKey == true}"
        }
        val raw = buildString {
            append(activeWords)
            append('|').append(settings.textCardsEnabled)
            append('|').append(settings.textCardsPace)
        }
        return "pl:${raw.hashCode()}"
    }

    /**
     * Everything visual: template, font, layout, background, sharpening, quality, resolution, sound, overlays.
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
