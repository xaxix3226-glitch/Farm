package com.example.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionGrouper
import com.example.domain.model.Clip
import com.example.domain.model.JobSettings
import com.example.domain.model.Word
import java.io.File
import java.util.Locale

object SrtExporter {

    /**
     * Generates standard SubRip (.srt) text using the exact grouped caption timing from [CaptionGrouper].
     */
    fun buildSrt(
        clip: Clip,
        settings: JobSettings
    ): String {
        val visibleWords = clip.words
            .filter { !it.outsideClip }
            .map { w ->
                val resolved = com.example.domain.transcription.ProfanityFilter.resolveDisplayText(
                    w,
                    settings.captionSettings.censorProfanity
                )
                if (resolved == w.text) w else w.copy(text = resolved)
            }
        if (visibleWords.isEmpty()) return ""

        val overrides = clip.captionStyleOverrides ?: settings.captionStyleOverrides
        val baseTemplate = BuiltInTemplates.getById(overrides.templateId ?: settings.captionSettings.templateId)
        val effMaxWords = if (baseTemplate.groupMode == com.example.domain.model.CaptionGroupMode.SINGLE_WORD) {
            1
        } else {
            (overrides.maxWordsPerGroup ?: settings.captionSettings.wordsPerCaption).coerceIn(1, 6)
        }
        val effSyncMs = overrides.syncMs ?: settings.captionSettings.syncMs
        val is916 = settings.aspect.isPortraitOrSquare

        val removePunctuation = settings.captionSettings.isRemovePunctuationEnabled(
            overrides = overrides,
            templateDefaultShowPunct = baseTemplate.defaultShowPunctuation
        )

        val groups = CaptionGrouper.group(
            words = visibleWords,
            template = baseTemplate,
            manualBreaks = clip.manualBreaks,
            syncMs = effSyncMs,
            is916 = is916,
            wordsPerCaption = effMaxWords,
            removePunctuation = removePunctuation
        )

        val sb = StringBuilder()
        groups.forEachIndexed { idx, group ->
            sb.append(idx + 1).append('\n')
            sb.append(formatSrtTime(group.startMs))
                .append(" --> ")
                .append(formatSrtTime(group.endMs))
                .append('\n')
            val textContent = if (group.lines.isNotEmpty()) {
                group.lines.joinToString("\n") { it.text }
            } else {
                group.text
            }
            sb.append(textContent).append("\n\n")
        }
        return sb.toString().trimEnd() + "\n"
    }

    fun formatSrtTime(ms: Long): String {
        val safeMs = ms.coerceAtLeast(0L)
        val hours = safeMs / 3_600_000L
        val mins = (safeMs % 3_600_000L) / 60_000L
        val secs = (safeMs % 60_000L) / 1000L
        val millis = safeMs % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, mins, secs, millis)
    }

    fun buildPlainTranscript(words: List<Word>): String {
        return words.filter { !it.outsideClip }.joinToString(" ") { it.text.trim() }.trim()
    }

    fun copyTranscriptToClipboard(context: Context, words: List<Word>): Boolean {
        val text = buildPlainTranscript(words)
        if (text.isBlank()) return false
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("Clip Transcript", text))
        return true
    }

    /**
     * Saves `<baseFileName>.srt` next to exported videos in `Movies/Clip Farm`.
     */
    fun saveSrtNextToVideo(context: Context, baseFileName: String, srtContent: String): Uri? {
        if (srtContent.isBlank()) return null
        val safeName = baseFileName.removeSuffix(".mp4").removeSuffix(".srt").ifBlank { "clip_transcript" }
        val fileName = "$safeName.srt"

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Files.FileColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.Files.FileColumns.MIME_TYPE, "application/x-subrip")
                    put(MediaStore.Files.FileColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Clip Farm")
                    put(MediaStore.Files.FileColumns.IS_PENDING, 1)
                }
                val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val uri = context.contentResolver.insert(collection, values)
                if (uri == null) {
                    AppErrorReporter.reportNotice("SrtExporter.saveSrtNextToVideo", "Could not create SRT file '$fileName' in Movies/Clip Farm")
                    return null
                }
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(srtContent.toByteArray(Charsets.UTF_8))
                }
                values.clear()
                values.put(MediaStore.Files.FileColumns.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
                uri
            } else {
                @Suppress("DEPRECATION")
                val moviesDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    "Clip Farm"
                )
                if (!moviesDir.exists()) moviesDir.mkdirs()
                val outFile = File(moviesDir, fileName)
                outFile.writeText(srtContent, Charsets.UTF_8)
                Uri.fromFile(outFile)
            }
        } catch (e: Exception) {
            AppErrorReporter.report("SrtExporter.saveSrtNextToVideo", e, AppErrorSeverity.ERROR, showBanner = true)
            null
        }
    }
}
