package com.example.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionGrouper
import com.example.domain.model.Clip
import com.example.domain.model.JobSettings
import com.example.domain.model.Word
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

object SrtExporter {

    private const val A4_WIDTH_PT = 595
    private const val A4_HEIGHT_PT = 842
    private const val PDF_MARGIN_X = 44f
    private const val PDF_MARGIN_TOP = 48f
    private const val PDF_MARGIN_BOTTOM = 48f
    private const val PDF_CHUNK_MS = 8_000L

    /**
     * Generates standard SubRip (.srt) text using the exact grouped caption timing from [CaptionGrouper].
     */
    fun buildSrt(
        clip: Clip,
        settings: JobSettings
    ): String {
        val visibleWords = resolveVisibleWords(clip, settings)
        if (visibleWords.isEmpty()) return ""

        val overrides = clip.captionStyleOverrides ?: settings.captionStyleOverrides
        val baseTemplate = BuiltInTemplates.getById(overrides.templateId ?: settings.captionSettings.templateId)
        val resolvedBehavior = settings.captionSettings.resolveBehavior(
            overrides = overrides,
            clipBehavior = clip.captionBehavior
        )
        val is916 = settings.aspect.isPortraitOrSquare

        val groups = CaptionGrouper.group(
            words = visibleWords,
            template = baseTemplate,
            manualBreaks = clip.manualBreaks,
            syncMs = resolvedBehavior.syncMs,
            is916 = is916,
            wordsPerCaption = resolvedBehavior.wordsPerCaption,
            removePunctuation = resolvedBehavior.removePunctuation,
            behavior = resolvedBehavior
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

    private fun resolveVisibleWords(clip: Clip, settings: JobSettings): List<Word> {
        return clip.words
            .filter { !it.outsideClip }
            .map { w ->
                val resolved = com.example.domain.transcription.ProfanityFilter.resolveDisplayText(
                    w,
                    settings.captionSettings.censorProfanity
                )
                if (resolved == w.text) w else w.copy(text = resolved)
            }
    }

    fun formatSrtTime(ms: Long): String {
        val safeMs = ms.coerceAtLeast(0L)
        val hours = safeMs / 3_600_000L
        val mins = (safeMs % 3_600_000L) / 60_000L
        val secs = (safeMs % 60_000L) / 1000L
        val millis = safeMs % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, mins, secs, millis)
    }

    /**
     * Formats milliseconds as `H:MM:SS` (e.g. `0:15:23`), matching cut-by-timestamps input.
     */
    fun formatHmsTime(ms: Long): String {
        val totalSecs = (ms.coerceAtLeast(0L) / 1000L)
        val hours = totalSecs / 3600L
        val mins = (totalSecs % 3600L) / 60L
        val secs = totalSecs % 60L
        return String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    }

    /**
     * Builds timestamped transcript lines every ~8 seconds at word boundaries,
     * using original video timestamps (`clip.startMs + word.startMs`).
     */
    fun buildTranscriptPdfLines(
        clip: Clip,
        settings: JobSettings,
        chunkIntervalMs: Long = PDF_CHUNK_MS
    ): List<String> {
        val visibleWords = resolveVisibleWords(clip, settings)
            .filter { it.text.isNotBlank() }
        if (visibleWords.isEmpty()) return emptyList()

        val result = mutableListOf<String>()
        var chunkStartOrigMs = (clip.startMs + visibleWords.first().startMs).coerceAtLeast(0L)
        val currentWords = mutableListOf<String>()

        for (word in visibleWords) {
            val token = word.text.trim()
            if (token.isEmpty()) continue
            val wordOrigMs = (clip.startMs + word.startMs).coerceAtLeast(0L)
            if (currentWords.isNotEmpty() && (wordOrigMs - chunkStartOrigMs) >= chunkIntervalMs) {
                result.add("[${formatHmsTime(chunkStartOrigMs)}] ${currentWords.joinToString(" ")}")
                currentWords.clear()
                chunkStartOrigMs = wordOrigMs
            }
            currentWords.add(token)
        }
        if (currentWords.isNotEmpty()) {
            result.add("[${formatHmsTime(chunkStartOrigMs)}] ${currentWords.joinToString(" ")}")
        }
        return result
    }

    fun sanitizePdfFileName(raw: String, fallback: String = "transcript"): String {
        val cleaned = raw.trim().replace(Regex("""[\\/:*?"<>|]"""), "_").trim('.', ' ')
        return cleaned.ifBlank { fallback }
    }

    /**
     * Generates a multi-page A4 PDF containing header metadata and wrapped timestamped transcript lines.
     * Returns null when there are no visible transcript words to export.
     */
    fun buildTranscriptPdf(
        videoName: String,
        clip: Clip,
        settings: JobSettings
    ): ByteArray? {
        val transcriptLines = buildTranscriptPdfLines(clip, settings)
        if (transcriptLines.isEmpty()) return null

        val pdf = PdfDocument()
        try {
            val usableWidth = A4_WIDTH_PT - (PDF_MARGIN_X * 2f)
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 16f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.DKGRAY
                textSize = 12f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.LTGRAY
                strokeWidth = 1f
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 12f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.GRAY
                textSize = 10f
                textAlign = Paint.Align.RIGHT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }

            var pageNumber = 1
            var page = pdf.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH_PT, A4_HEIGHT_PT, pageNumber).create())
            var canvas = page.canvas
            var cursorTopY = PDF_MARGIN_TOP

            fun drawPageFooter() {
                canvas.drawText(
                    "Page $pageNumber",
                    A4_WIDTH_PT - PDF_MARGIN_X,
                    A4_HEIGHT_PT - (PDF_MARGIN_BOTTOM * 0.45f),
                    footerPaint
                )
            }

            fun ensureSpace(lineHeight: Float) {
                if (cursorTopY + lineHeight > A4_HEIGHT_PT - PDF_MARGIN_BOTTOM) {
                    drawPageFooter()
                    pdf.finishPage(page)
                    pageNumber += 1
                    page = pdf.startPage(PdfDocument.PageInfo.Builder(A4_WIDTH_PT, A4_HEIGHT_PT, pageNumber).create())
                    canvas = page.canvas
                    cursorTopY = PDF_MARGIN_TOP
                }
            }

            // Header: video name, clip title, and clip start-end in the original video
            val cleanVideoTitle = videoName.ifBlank { "Untitled video" }
            val cleanClipTitle = clip.title.ifBlank { "Clip" }
            val headerRange = "${formatHmsTime(clip.startMs)} - ${formatHmsTime(clip.endMs)}"

            for (line in wrapTextByWidth(cleanVideoTitle, usableWidth) { titlePaint.measureText(it) }) {
                ensureSpace(22f)
                canvas.drawText(line, PDF_MARGIN_X, cursorTopY - titlePaint.ascent(), titlePaint)
                cursorTopY += 22f
            }
            cursorTopY += 4f

            val subtitle = "$cleanClipTitle  \u2022  $headerRange"
            for (line in wrapTextByWidth(subtitle, usableWidth) { metaPaint.measureText(it) }) {
                ensureSpace(17f)
                canvas.drawText(line, PDF_MARGIN_X, cursorTopY - metaPaint.ascent(), metaPaint)
                cursorTopY += 17f
            }

            cursorTopY += 8f
            canvas.drawLine(PDF_MARGIN_X, cursorTopY, A4_WIDTH_PT - PDF_MARGIN_X, cursorTopY, dividerPaint)
            cursorTopY += 16f

            // Body: timestamped transcript lines wrapped to page width
            val bodyLineHeight = 17f
            for (entry in transcriptLines) {
                val wrapped = wrapTextByWidth(entry, usableWidth) { bodyPaint.measureText(it) }
                for (wLine in wrapped) {
                    ensureSpace(bodyLineHeight)
                    canvas.drawText(wLine, PDF_MARGIN_X, cursorTopY - bodyPaint.ascent(), bodyPaint)
                    cursorTopY += bodyLineHeight
                }
                cursorTopY += 5f
            }

            drawPageFooter()
            pdf.finishPage(page)

            val output = ByteArrayOutputStream()
            pdf.writeTo(output)
            return output.toByteArray()
        } finally {
            pdf.close()
        }
    }

    internal fun wrapTextByWidth(
        text: String,
        maxWidth: Float,
        measureWidth: (String) -> Float
    ): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (measureWidth(trimmed) <= maxWidth) return listOf(trimmed)

        val words = trimmed.split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var current = StringBuilder()

        fun flushCurrent() {
            if (current.isNotEmpty()) {
                lines.add(current.toString())
                current = StringBuilder()
            }
        }

        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (measureWidth(candidate) <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                flushCurrent()
                if (measureWidth(word) <= maxWidth) {
                    current.append(word)
                } else {
                    // Fallback character split for ultra-long unbroken tokens
                    val chunk = StringBuilder()
                    for (ch in word) {
                        val next = chunk.toString() + ch
                        if (chunk.isNotEmpty() && measureWidth(next) > maxWidth) {
                            lines.add(chunk.toString())
                            chunk.clear()
                        }
                        chunk.append(ch)
                    }
                    if (chunk.isNotEmpty()) {
                        current.append(chunk.toString())
                    }
                }
            }
        }
        flushCurrent()
        return lines
    }

    /**
     * Saves `<baseFileName>.pdf` to `Download/Clip Farm` with MIME type `application/pdf`.
     */
    fun savePdf(context: Context, baseFileName: String, pdfBytes: ByteArray): Uri? {
        if (pdfBytes.isEmpty()) return null
        val safeName = sanitizePdfFileName(baseFileName.removeSuffix(".pdf"), "clip_transcript")
        val fileName = "$safeName.pdf"

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Clip Farm")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val uri = context.contentResolver.insert(collection, values)
                if (uri == null) {
                    AppErrorReporter.reportNotice(
                        "SrtExporter.savePdf",
                        "Could not create PDF file '$fileName' in Download/Clip Farm"
                    )
                    return null
                }
                try {
                    val out = context.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Could not open output stream for '$fileName'")
                    out.use { stream ->
                        stream.write(pdfBytes)
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                    uri
                } catch (writeError: Throwable) {
                    runCatching { context.contentResolver.delete(uri, null, null) }
                    throw writeError
                }
            } else {
                @Suppress("DEPRECATION")
                val downloadsDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "Clip Farm"
                )
                if (!downloadsDir.exists() && !downloadsDir.mkdirs()) {
                    throw IllegalStateException("Could not create folder ${downloadsDir.absolutePath}")
                }
                val outFile = File(downloadsDir, fileName)
                outFile.writeBytes(pdfBytes)
                Uri.fromFile(outFile)
            }
        } catch (e: Throwable) {
            AppErrorReporter.report("SrtExporter.savePdf", e, AppErrorSeverity.ERROR, showBanner = true)
            null
        }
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
