package com.example.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.domain.model.Word
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TranscriptPdfMetadata(
    val videoFileName: String,
    val videoDurationMs: Long,
    val accuracyLabel: String,
    val dateLabel: String = TranscriptPdfExporter.formatPdfDate(System.currentTimeMillis())
)

data class TranscriptPdfPartFile(
    val file: File,
    val fileName: String,
    val partNumber: Int,
    val totalParts: Int,
    val pageCount: Int
)

object TranscriptPdfExporter {

    private const val A4_WIDTH_PT = 595
    private const val A4_HEIGHT_PT = 842
    private const val MARGIN_X = 36f
    private const val MARGIN_TOP = 38f
    private const val MARGIN_BOTTOM = 40f
    private const val BODY_TEXT_SIZE_PT = 10.5f
    private const val BODY_LINE_HEIGHT_PT = 14.5f
    private const val PHRASE_GAP_PT = 4.0f
    private const val HEADER_TITLE_SIZE_PT = 14f
    private const val HEADER_META_SIZE_PT = 10.5f
    private const val FOOTER_TEXT_SIZE_PT = 9.5f

    const val PAUSE_BREAK_MS = 500L
    const val MAX_WORDS_PER_PHRASE = 20
    const val MAX_PAGES_PER_PART = 80
    const val SHARE_SUBDIR = "transcript_pdfs"

    private val SENTENCE_END_REGEX = Regex("""[.!?…]["')\]”’»]*$""")

    fun formatPdfDate(epochMs: Long): String {
        return SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(epochMs))
    }

    /**
     * Formats timestamps to match PasteClipRangesParser (cut-by-timestamps):
     * - Under 1 hour: `MM:SS` (e.g. `00:05`, `12:34`)
     * - 1 hour or more: `H:MM:SS` (e.g. `1:02:10`)
     */
    fun formatTimestamp(ms: Long): String {
        val totalSecs = (ms.coerceAtLeast(0L) / 1000L)
        val hours = totalSecs / 3600L
        val mins = (totalSecs % 3600L) / 60L
        val secs = totalSecs % 60L
        return if (hours >= 1L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    /**
     * Groups word timings into readable timestamped phrase lines:
     * breaks at pauses > 0.5 s, sentence-ending punctuation, or 20 words.
     */
    fun buildPhraseLines(words: List<Word>): List<String> {
        val clean = words.filter { !it.outsideClip && it.text.isNotBlank() }
        if (clean.isEmpty()) return emptyList()

        val lines = mutableListOf<String>()
        val currentTokens = mutableListOf<String>()
        var phraseStartMs = clean.first().startMs.coerceAtLeast(0L)
        var prevEndMs = clean.first().endMs.coerceAtLeast(phraseStartMs)

        fun flush() {
            if (currentTokens.isNotEmpty()) {
                lines.add("[${formatTimestamp(phraseStartMs)}] ${currentTokens.joinToString(" ")}")
                currentTokens.clear()
            }
        }

        for (word in clean) {
            val token = word.text.trim()
            if (token.isEmpty()) continue
            val wordStartMs = word.startMs.coerceAtLeast(0L)
            val wordEndMs = word.endMs.coerceAtLeast(wordStartMs)

            if (currentTokens.isNotEmpty()) {
                val pauseMs = wordStartMs - prevEndMs
                if (pauseMs > PAUSE_BREAK_MS || currentTokens.size >= MAX_WORDS_PER_PHRASE) {
                    flush()
                    phraseStartMs = wordStartMs
                }
            } else {
                phraseStartMs = wordStartMs
            }

            currentTokens.add(token)
            prevEndMs = maxOf(prevEndMs, wordEndMs)

            if (SENTENCE_END_REGEX.containsMatchIn(token)) {
                flush()
            }
        }
        flush()
        return lines
    }

    fun stripVideoExtension(fileName: String): String {
        val trimmed = fileName.trim()
        if (trimmed.isBlank()) return "video"
        val lastDot = trimmed.lastIndexOf('.')
        return if (lastDot > 0 && trimmed.length - lastDot <= 6) {
            trimmed.substring(0, lastDot).ifBlank { "video" }
        } else {
            trimmed
        }
    }

    fun buildPdfFileName(videoFileName: String, partNumber: Int, totalParts: Int): String {
        val base = SrtExporter.sanitizePdfFileName(stripVideoExtension(videoFileName), "video")
        return if (totalParts <= 1) {
            "$base transcript.pdf"
        } else {
            "$base transcript part $partNumber.pdf"
        }
    }

    fun estimateRemainingMs(elapsedMs: Long, progressFraction: Float): Long? {
        if (elapsedMs < 1500L || progressFraction <= 0.03f || progressFraction >= 0.999f) {
            return null
        }
        val totalEstimatedMs = elapsedMs / progressFraction.toDouble()
        val remaining = (totalEstimatedMs - elapsedMs).toLong()
        return remaining.coerceAtLeast(1_000L)
    }

    fun formatEta(remainingMs: Long?): String? {
        if (remainingMs == null || remainingMs <= 0L) return null
        val totalSecs = (remainingMs + 999L) / 1000L
        return when {
            totalSecs < 60L -> "About ${totalSecs}s left"
            totalSecs < 3600L -> {
                val mins = totalSecs / 60L
                val secs = totalSecs % 60L
                if (secs == 0L) "About ${mins}m left" else "About ${mins}m ${secs}s left"
            }
            else -> {
                val hrs = totalSecs / 3600L
                val mins = (totalSecs % 3600L) / 60L
                if (mins == 0L) "About ${hrs}h left" else "About ${hrs}h ${mins}m left"
            }
        }
    }

    /**
     * Pure pagination engine mapping wrapped body lines onto pages, reserving header height
     * on the first page of the transcript.
     */
    internal fun paginatePhrases(
        phrases: List<String>,
        usableWidth: Float,
        firstPageHeaderHeight: Float,
        bodyAreaHeight: Float,
        lineHeight: Float = BODY_LINE_HEIGHT_PT,
        phraseGap: Float = PHRASE_GAP_PT,
        measureWidth: (String) -> Float
    ): List<List<String>> {
        if (phrases.isEmpty()) return emptyList()
        val pages = mutableListOf<MutableList<String>>()
        var currentPage = mutableListOf<String>()
        var usedHeight = firstPageHeaderHeight.coerceAtLeast(0f)

        fun startNextPage() {
            if (currentPage.isNotEmpty()) {
                pages.add(currentPage)
            }
            currentPage = mutableListOf()
            usedHeight = 0f
        }

        for (phrase in phrases) {
            val wrapped = SrtExporter.wrapTextByWidth(phrase, usableWidth, measureWidth)
            for (line in wrapped) {
                if (usedHeight + lineHeight > bodyAreaHeight && currentPage.isNotEmpty()) {
                    startNextPage()
                }
                currentPage.add(line)
                usedHeight += lineHeight
            }
            // Add compact visual gap after each timestamped phrase (encoded as empty sentinel only if space remains)
            if (usedHeight + phraseGap <= bodyAreaHeight && currentPage.isNotEmpty()) {
                currentPage.add("")
                usedHeight += phraseGap
            }
        }
        if (currentPage.isNotEmpty()) {
            // Drop trailing gap sentinel on last page
            while (currentPage.isNotEmpty() && currentPage.last().isEmpty()) {
                currentPage.removeAt(currentPage.lastIndex)
            }
            if (currentPage.isNotEmpty()) {
                pages.add(currentPage)
            }
        }
        return pages
    }

    internal fun <T> splitIntoPageParts(
        pages: List<T>,
        maxPagesPerPart: Int = MAX_PAGES_PER_PART
    ): List<List<T>> {
        if (pages.isEmpty()) return emptyList()
        val limit = maxPagesPerPart.coerceAtLeast(1)
        return pages.chunked(limit)
    }

    /**
     * Generates one or more A4 PDF files under `filesDir/transcript_pdfs` for sharing or saving.
     * Splits automatically at ~80 pages per part. Returns empty list if there are no phrase lines.
     */
    fun writeTranscriptPdfParts(
        context: Context,
        metadata: TranscriptPdfMetadata,
        phraseLines: List<String>
    ): List<TranscriptPdfPartFile> {
        if (phraseLines.isEmpty()) return emptyList()

        val outDir = File(context.filesDir, SHARE_SUBDIR).apply {
            if (exists()) {
                listFiles()?.forEach { runCatching { it.delete() } }
            }
            mkdirs()
        }

        val usableWidth = A4_WIDTH_PT - (MARGIN_X * 2f)
        val bodyAreaHeight = A4_HEIGHT_PT - MARGIN_TOP - MARGIN_BOTTOM

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = HEADER_TITLE_SIZE_PT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = HEADER_META_SIZE_PT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(180, 180, 180)
            strokeWidth = 0.8f
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = BODY_TEXT_SIZE_PT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(90, 90, 90)
            textSize = FOOTER_TEXT_SIZE_PT
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val cleanTitle = metadata.videoFileName.ifBlank { "Untitled video" }
        val durationText = formatTimestamp(metadata.videoDurationMs)
        val titleLines = SrtExporter.wrapTextByWidth(cleanTitle, usableWidth) { titlePaint.measureText(it) }
        val metaLineText = "Length: $durationText  \u2022  Accuracy: ${metadata.accuracyLabel}  \u2022  Date: ${metadata.dateLabel}"
        val metaLines = SrtExporter.wrapTextByWidth(metaLineText, usableWidth) { metaPaint.measureText(it) }

        val firstHeaderHeight = (titleLines.size * 18f) + 4f + ((metaLines.size + 1) * 14f) + 18f

        val allPages = paginatePhrases(
            phrases = phraseLines,
            usableWidth = usableWidth,
            firstPageHeaderHeight = firstHeaderHeight,
            bodyAreaHeight = bodyAreaHeight,
            lineHeight = BODY_LINE_HEIGHT_PT,
            phraseGap = PHRASE_GAP_PT,
            measureWidth = { bodyPaint.measureText(it) }
        )
        val partPageGroups = splitIntoPageParts(allPages, MAX_PAGES_PER_PART)
        val totalParts = partPageGroups.size
        val results = mutableListOf<TranscriptPdfPartFile>()

        for ((partIdx, partPages) in partPageGroups.withIndex()) {
            val partNumber = partIdx + 1
            val fileName = buildPdfFileName(metadata.videoFileName, partNumber, totalParts)
            val targetFile = File(outDir, fileName)
            val pdf = PdfDocument()
            try {
                val totalPartPages = partPages.size
                for ((pageIdx, pageLines) in partPages.withIndex()) {
                    val pageNum = pageIdx + 1
                    val page = pdf.startPage(
                        PdfDocument.PageInfo.Builder(A4_WIDTH_PT, A4_HEIGHT_PT, pageNum).create()
                    )
                    val canvas = page.canvas
                    // Crisp white page background with plain black text
                    canvas.drawColor(Color.WHITE)

                    var cursorY = MARGIN_TOP
                    if (pageIdx == 0) {
                        for (tLine in titleLines) {
                            canvas.drawText(tLine, MARGIN_X, cursorY - titlePaint.ascent(), titlePaint)
                            cursorY += 18f
                        }
                        cursorY += 4f
                        val effectiveMeta = if (totalParts > 1) {
                            "$metaLineText  \u2022  Part $partNumber of $totalParts"
                        } else {
                            metaLineText
                        }
                        val wrappedMeta = SrtExporter.wrapTextByWidth(effectiveMeta, usableWidth) { metaPaint.measureText(it) }
                        for (mLine in wrappedMeta) {
                            canvas.drawText(mLine, MARGIN_X, cursorY - metaPaint.ascent(), metaPaint)
                            cursorY += 14f
                        }
                        cursorY += 6f
                        canvas.drawLine(MARGIN_X, cursorY, A4_WIDTH_PT - MARGIN_X, cursorY, dividerPaint)
                        cursorY += 12f
                    }

                    for (bLine in pageLines) {
                        if (bLine.isEmpty()) {
                            cursorY += PHRASE_GAP_PT
                        } else {
                            canvas.drawText(bLine, MARGIN_X, cursorY - bodyPaint.ascent(), bodyPaint)
                            cursorY += BODY_LINE_HEIGHT_PT
                        }
                    }

                    val footerText = if (totalParts > 1) {
                        "Part $partNumber/$totalParts  \u2022  Page $pageNum of $totalPartPages"
                    } else {
                        "Page $pageNum of $totalPartPages"
                    }
                    canvas.drawText(
                        footerText,
                        A4_WIDTH_PT - MARGIN_X,
                        A4_HEIGHT_PT - (MARGIN_BOTTOM * 0.45f),
                        footerPaint
                    )
                    pdf.finishPage(page)
                }

                FileOutputStream(targetFile).use { fos ->
                    pdf.writeTo(fos)
                }
            } finally {
                pdf.close()
            }

            results.add(
                TranscriptPdfPartFile(
                    file = targetFile,
                    fileName = fileName,
                    partNumber = partNumber,
                    totalParts = totalParts,
                    pageCount = partPages.size
                )
            )
        }

        return results
    }

    /**
     * Saves all generated PDF parts to the phone's Downloads folder (`Download/Clip Farm`).
     * Returns the count of saved files.
     */
    fun savePartsToDownloads(context: Context, parts: List<TranscriptPdfPartFile>): Int {
        var saved = 0
        for (part in parts) {
            if (!part.file.exists()) continue
            val bytes = runCatching { part.file.readBytes() }.getOrNull() ?: continue
            val uri = SrtExporter.savePdf(
                context = context,
                baseFileName = part.fileName.removeSuffix(".pdf"),
                pdfBytes = bytes
            )
            if (uri != null) saved++
        }
        return saved
    }

    /**
     * Builds an Android share sheet Intent containing one or all PDF parts via FileProvider.
     */
    fun createShareIntent(context: Context, parts: List<TranscriptPdfPartFile>): Intent? {
        val existing = parts.filter { it.file.exists() && it.file.length() > 0L }
        if (existing.isEmpty()) return null

        val authority = "${context.packageName}.fileprovider"
        val uris = ArrayList<Uri>(existing.size)
        for (part in existing) {
            val uri = FileProvider.getUriForFile(context, authority, part.file)
            uris.add(uri)
        }

        val shareIntent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uris.first())
                putExtra(Intent.EXTRA_SUBJECT, existing.first().fileName.removeSuffix(".pdf"))
                clipData = ClipData.newUri(context.contentResolver, existing.first().fileName, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            val clip = ClipData.newUri(context.contentResolver, existing.first().fileName, uris.first())
            for (i in 1 until uris.size) {
                clip.addItem(ClipData.Item(uris[i]))
            }
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "application/pdf"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                putExtra(Intent.EXTRA_SUBJECT, existing.first().fileName.substringBeforeLast(" part"))
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        return Intent.createChooser(shareIntent, if (uris.size == 1) "Share PDF" else "Share PDF parts")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
