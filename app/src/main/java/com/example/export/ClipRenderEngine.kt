package com.example.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult as TransformerExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.audio.ClipAudioProcessor
import com.example.audio.LoudnessMeter
import com.example.data.repository.ThumbnailRepository
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.HookTitleSuggester
import com.example.domain.card.TextCardPlanner
import com.example.domain.layout.SharpnessMeter
import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.Clip
import com.example.domain.model.EncodingQualityPreset
import com.example.domain.model.JobSettings
import com.example.domain.model.Layout
import com.example.domain.model.RenderedOutput
import com.example.domain.model.ScalerQuality
import com.example.domain.model.ZoomMode
import com.example.domain.model.ZoomOutputOption
import com.example.domain.transcription.AudioExtractor
import com.example.domain.transcription.ClipAudioRange
import com.example.domain.transcription.SentenceSnapper
import com.example.domain.transcription.WhisperProvider
import com.example.domain.zoom.AutoZoomPlanner
import com.example.util.DevicePerformance
import com.example.util.SrtExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Shared single-pass preparation & rendering engine used by both [ClipExportService] (interactive
 * Studio/Review export) and [QueueWorker] (background WorkManager queue).
 */
@OptIn(UnstableApi::class)
class ClipRenderEngine(
    private val context: Context,
    private val whisperProvider: WhisperProvider,
    private val thumbnailRepository: ThumbnailRepository
) {

    /**
     * Prepares a single clip sequentially:
     * 1) Transcribes with ±3 s padding (tagging [Word.outsideClip]) when captions or auto-zoom need speech.
     * 2) Plans Auto Zoom moments.
     * 3) Plans Text Cards.
     * 4) Suggests a Hook Title if blank.
     * 5) Builds a mid-clip thumbnail.
     */
    suspend fun prepareClip(
        sourceUriString: String,
        sourceDurationMs: Long,
        clip: Clip,
        settings: JobSettings,
        sourceWidth: Int = 1920,
        sourceHeight: Int = 1080,
        onPhase: (phase: String, percent: Int) -> Unit = { _, _ -> }
    ): Clip {
        var prepared = clip
        val expectedSourceHash = com.example.domain.job.JobDependencyMap.computeSourceHash(sourceUriString, prepared)
        val expectedTranscriptHash = com.example.domain.job.JobDependencyMap.computeTranscriptHash(sourceUriString, prepared, settings)

        val needsSpeech = settings.captionSettings.enabled || settings.zoomSettings.mode == ZoomMode.AUTO
        val transcriptChanged = prepared.transcriptHash != expectedTranscriptHash || prepared.sourceHash != expectedSourceHash
        val needsTranscription = needsSpeech && (prepared.words.isEmpty() || transcriptChanged)

        if (needsTranscription) {
            onPhase("TRANSCRIBING", 0)
            val paddedStart = (prepared.startMs - SentenceSnapper.PADDING_MS).coerceAtLeast(0L)
            val rawPaddedEnd = prepared.endMs + SentenceSnapper.PADDING_MS
            val paddedEnd = if (sourceDurationMs > 0L) rawPaddedEnd.coerceAtMost(sourceDurationMs) else rawPaddedEnd

            val transcribed = whisperProvider.transcribe(
                clipAudioRange = ClipAudioRange(sourceUriString, paddedStart, paddedEnd),
                onProgress = { p -> onPhase("TRANSCRIBING", (p * 100).toInt().coerceIn(0, 100)) }
            )
            val tagged = SentenceSnapper.tagWordsForClipBounds(
                wordsRelativeToPaddedStart = transcribed,
                paddedStartMs = paddedStart,
                clipStartMs = prepared.startMs,
                clipEndMs = prepared.endMs
            )
            prepared = prepared.copy(
                words = tagged,
                sourceHash = expectedSourceHash,
                transcriptHash = expectedTranscriptHash
            )
        } else {
            prepared = prepared.copy(
                sourceHash = expectedSourceHash,
                transcriptHash = expectedTranscriptHash
            )
        }

        onPhase("PLANNING", 25)
        val clipDurationMs = (prepared.endMs - prepared.startMs).coerceAtLeast(100L)
        val expectedPlanHash = com.example.domain.job.JobDependencyMap.computePlanHash(prepared, settings)
        val planChanged = prepared.planHash != expectedPlanHash

        if (settings.zoomSettings.mode == ZoomMode.AUTO && (prepared.zoomMoments.isEmpty() || planChanged)) {
            val activeLayout = prepared.layoutOverride ?: settings.layout
            val (outW, outH) = SharpnessMeter.outputDimensions(settings.resolution, settings.aspect)
            val cap = SharpnessMeter.softZoomCapScale(activeLayout, sourceWidth, sourceHeight, outW, outH)
            val manualZooms = prepared.zoomMoments.filter { !it.auto }
            val autoMoments = AutoZoomPlanner.plan(prepared.words, clipDurationMs, settings.zoomSettings, softCapScale = cap)
            prepared = prepared.copy(
                zoomMoments = (manualZooms + autoMoments).sortedBy { it.startMs }
            )
        } else if (settings.zoomSettings.mode == ZoomMode.OFF && planChanged) {
            // Keep manual zooms even when Auto zoom is switched OFF
            prepared = prepared.copy(zoomMoments = prepared.zoomMoments.filter { !it.auto })
        }

        onPhase("PLANNING", 55)
        if (settings.zoomSettings.textCardsEnabled && (prepared.textCards.isEmpty() || planChanged)) {
            val manualCards = prepared.textCards.filter { !it.auto }
            val autoCards = TextCardPlanner.plan(prepared, settings.zoomSettings.textCardsPace)
            prepared = prepared.copy(
                textCards = (manualCards + autoCards).sortedBy { it.startMs }
            )
        } else if (!settings.zoomSettings.textCardsEnabled && planChanged) {
            prepared = prepared.copy(textCards = prepared.textCards.filter { !it.auto })
        }

        if (prepared.hookTitle.text.isBlank()) {
            val suggested = HookTitleSuggester.suggest(prepared.words)
            if (suggested.isNotBlank()) {
                prepared = prepared.copy(hookTitle = prepared.hookTitle.copy(text = suggested))
            }
        }

        onPhase("PLANNING", 85)
        try {
            val midMs = prepared.startMs + clipDurationMs / 2
            thumbnailRepository.getFrameAt(sourceUriString, midMs)
        } catch (_: Exception) {}

        prepared = prepared.copy(
            planHash = expectedPlanHash
        )
        onPhase("PLANNING", 100)
        return prepared
    }

    /**
     * Renders all requested zoom outputs (ZOOMED / PLAIN / BOTH) strictly sequentially,
     * applying loudness normalization, audio gain/mute/fades, video fades, layout, zoom,
     * captions, text cards, and hook title in ONE Media3 Transformer pass per output.
     * Also saves a matching `.srt` file in `Movies/Clip Farm` when captions are enabled.
     */
    suspend fun renderClipOutputs(
        sourceUriString: String,
        sourceName: String,
        clip: Clip,
        settings: JobSettings,
        sourceFrameRate: Float = 30f,
        existingUrisByLabel: Map<String, Uri?> = emptyMap(),
        onProgress: (outputTitle: String, percent: Int) -> Unit
    ): List<RenderedOutput> {
        val sanitizedSourceName = sourceName.substringBeforeLast(".")
        val passesToRun = when (settings.zoomSettings.output) {
            ZoomOutputOption.ZOOMED -> listOf(true to "$sanitizedSourceName - ${clip.title}")
            ZoomOutputOption.PLAIN -> listOf(false to "$sanitizedSourceName - ${clip.title}")
            ZoomOutputOption.BOTH -> listOf(
                true to "$sanitizedSourceName - ${clip.title} (zoomed)",
                false to "$sanitizedSourceName - ${clip.title} (plain)"
            )
        }

        // Measure clip loudness ONCE if normalization is ON (reused across ZOOMED/PLAIN passes)
        val audioSettings = clip.audioOverride ?: settings.audioSettings
        val normalizationGain = if (audioSettings.normalizeLoudness && !audioSettings.muted) {
            try {
                val pcm = AudioExtractor.extractClipAudioPcm(
                    context = context,
                    sourceUriString = sourceUriString,
                    startMs = clip.startMs,
                    endMs = clip.endMs
                )
                val lufs = LoudnessMeter.measureIntegratedLufs(pcm, 16000)
                LoudnessMeter.computeNormalizationGainLinear(lufs)
            } catch (_: Throwable) {
                1.0f
            }
        } else {
            1.0f
        }

        val renderedOutputs = mutableListOf<RenderedOutput>()
        for ((withZoom, outputTitle) in passesToRun) {
            val label = if (passesToRun.size > 1) (if (withZoom) "Zoomed" else "Plain") else "Main"
            val existingUri = existingUrisByLabel[label] ?: existingUrisByLabel["Main"]

            val rendered = renderWithSafeFallback(
                sourceUriString = sourceUriString,
                outputFileName = outputTitle,
                label = label,
                clip = clip,
                settings = settings,
                sourceFrameRate = sourceFrameRate,
                applyZoom = withZoom,
                normalizationGain = normalizationGain,
                existingUri = existingUri,
                onProgress = { pct -> onProgress(outputTitle, pct) }
            )
            renderedOutputs.add(rendered)

            // Write sibling .srt file next to rendered MP4 when captions are enabled
            if (settings.captionSettings.enabled && clip.words.any { !it.outsideClip }) {
                val srtContent = SrtExporter.buildSrt(clip, settings)
                if (srtContent.isNotBlank()) {
                    SrtExporter.saveSrtNextToVideo(context, outputTitle, srtContent)
                }
            }
        }
        return renderedOutputs
    }

    private suspend fun renderWithSafeFallback(
        sourceUriString: String,
        outputFileName: String,
        label: String,
        clip: Clip,
        settings: JobSettings,
        sourceFrameRate: Float,
        applyZoom: Boolean,
        normalizationGain: Float,
        existingUri: Uri?,
        onProgress: (Int) -> Unit
    ): RenderedOutput {
        return try {
            renderSinglePass(
                sourceUriString = sourceUriString,
                outputFileName = outputFileName,
                label = label,
                clip = clip,
                settings = settings,
                sourceFrameRate = sourceFrameRate,
                applyZoom = applyZoom,
                normalizationGain = normalizationGain,
                existingUri = existingUri,
                isSafeMode = false,
                onProgress = onProgress
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (firstError: Throwable) {
            firstError.printStackTrace()
            System.gc()

            // Safe Mode retry: 720p Standard H.264, simpler Fill layout if Blur failed, no zoom
            val safeSettings = settings.copy(
                resolution = "720p",
                encodingQuality = EncodingQualityPreset.STANDARD,
                useHevc = false,
                layout = if (settings.layout is Layout.Fit && (settings.layout as Layout.Fit).background is Background.Blur) {
                    Layout.Fill()
                } else {
                    settings.layout
                }
            )
            renderSinglePass(
                sourceUriString = sourceUriString,
                outputFileName = outputFileName,
                label = label,
                clip = clip,
                settings = safeSettings,
                sourceFrameRate = sourceFrameRate,
                applyZoom = false,
                normalizationGain = normalizationGain,
                existingUri = existingUri,
                isSafeMode = true,
                onProgress = onProgress
            )
        }
    }

    private suspend fun renderSinglePass(
        sourceUriString: String,
        outputFileName: String,
        label: String,
        clip: Clip,
        settings: JobSettings,
        sourceFrameRate: Float,
        applyZoom: Boolean,
        normalizationGain: Float,
        existingUri: Uri?,
        isSafeMode: Boolean,
        onProgress: (Int) -> Unit
    ): RenderedOutput {
        val durationMs = (clip.endMs - clip.startMs).coerceAtLeast(1000L)
        val tempOutputFile = File(context.cacheDir, "export_${clip.id}_${System.currentTimeMillis()}_temp.mp4")
        if (tempOutputFile.exists()) tempOutputFile.delete()

        val (outW, outH) = SharpnessMeter.outputDimensions(settings.resolution, settings.aspect)

        val activeLayout = if (isSafeMode) Layout.Fill() else (clip.layoutOverride ?: settings.layout)
        val effectiveZoomMoments = if (applyZoom && !isSafeMode && activeLayout !is Layout.Split) {
            clip.zoomMoments
        } else {
            null
        }
        val audioSettings = clip.audioOverride ?: settings.audioSettings

        val audioProcessor = ClipAudioProcessor(
            settings = audioSettings,
            normalizationGainLinear = normalizationGain,
            clipDurationMs = durationMs
        )

        val resolvedScaler = if (isSafeMode) {
            ScalerQuality.STANDARD
        } else {
            DevicePerformance.resolveScalerQuality(context, settings.performanceMode).quality
        }

        val videoEffects = mutableListOf<Effect>()
        videoEffects.add(
            LayoutGlEffect(
                layout = activeLayout,
                outputWidth = outW,
                outputHeight = outH,
                aspect = settings.aspect,
                zoomMoments = effectiveZoomMoments,
                scalerQuality = resolvedScaler,
                sharpeningMode = settings.sharpeningMode,
                sharpeningCustomPct = settings.sharpeningCustomPct
            )
        )

        if (audioSettings.videoFadeInBlack || audioSettings.videoFadeOutBlack) {
            videoEffects.add(
                FadeVideoEffect(
                    clipDurationMs = durationMs,
                    fadeInBlack = audioSettings.videoFadeInBlack,
                    fadeOutBlack = audioSettings.videoFadeOutBlack
                )
            )
        }

        val hasOverlay = (settings.captionSettings.enabled && (clip.words.any { !it.outsideClip } || clip.textCards.any { it.enabled })) ||
            (clip.hookTitle.enabled && clip.hookTitle.text.isNotBlank())

        val captionOverlay = if (hasOverlay) {
            val template = BuiltInTemplates.getById(settings.captionSettings.templateId)
            CaptionBitmapOverlay(
                context = context,
                words = clip.words,
                template = template,
                settings = settings.captionSettings,
                frameWidth = outW,
                frameHeight = outH,
                manualBreaks = clip.manualBreaks,
                overrides = clip.captionStyleOverrides ?: settings.captionStyleOverrides,
                textCards = clip.textCards,
                hookTitle = clip.hookTitle
            )
        } else {
            null
        }

        if (captionOverlay != null) {
            videoEffects.add(OverlayEffect(listOf(captionOverlay)))
        }

        try {
            val sourceUri = Uri.parse(sourceUriString)
            val mediaItem = MediaItem.Builder()
                .setUri(sourceUri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.startMs)
                        .setEndPositionMs(clip.endMs.coerceAtLeast(clip.startMs + 200L))
                        .build()
                )
                .build()

            val editedMediaItem = EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(listOf<AudioProcessor>(audioProcessor), videoEffects))
                .build()

            runTransformerOnMain(
                editedMediaItem = editedMediaItem,
                outputFile = tempOutputFile,
                settings = settings,
                outW = outW,
                outH = outH,
                sourceFrameRate = sourceFrameRate,
                isSafeMode = isSafeMode,
                onProgress = onProgress
            )

            if (!tempOutputFile.exists() || tempOutputFile.length() == 0L) {
                throw IllegalStateException("Transformer produced an empty output file")
            }

            val finalUri = withContext(Dispatchers.IO) {
                saveOrUpdateGallery(tempOutputFile, outputFileName, existingUri) ?: Uri.fromFile(tempOutputFile)
            }

            onProgress(100)
            return RenderedOutput(
                label = label,
                uriString = finalUri.toString(),
                filePath = tempOutputFile.absolutePath,
                createdAt = System.currentTimeMillis()
            )
        } catch (t: Throwable) {
            if (tempOutputFile.exists()) {
                tempOutputFile.delete()
            }
            throw t
        } finally {
            captionOverlay?.release()
        }
    }

    private suspend fun runTransformerOnMain(
        editedMediaItem: EditedMediaItem,
        outputFile: File,
        settings: JobSettings,
        outW: Int,
        outH: Int,
        sourceFrameRate: Float,
        isSafeMode: Boolean,
        onProgress: (Int) -> Unit
    ) = withContext(Dispatchers.Main) {
        var transformerRef: Transformer? = null
        try {
            suspendCancellableCoroutine<Unit> { cont ->
                val effectiveMime = if (isSafeMode) {
                    MimeTypes.VIDEO_H264
                } else {
                    EncodingConfigHelper.resolveVideoMimeType(settings.encodingQuality, settings.useHevc)
                }
                val encoderFactory = EncodingConfigHelper.buildVideoEncoderFactory(
                    context = context,
                    preset = if (isSafeMode) EncodingQualityPreset.STANDARD else settings.encodingQuality,
                    outW = outW,
                    outH = outH,
                    frameRate = sourceFrameRate,
                    useHevc = if (isSafeMode) false else settings.useHevc
                )
                val transformer = Transformer.Builder(context)
                    .setVideoMimeType(effectiveMime)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .addListener(
                        object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: TransformerExportResult) {
                                if (cont.isActive) cont.resume(Unit)
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: TransformerExportResult,
                                exportException: ExportException
                            ) {
                                if (cont.isActive) cont.resumeWithException(exportException)
                            }
                        }
                    )
                    .build()

                transformerRef = transformer
                transformer.start(editedMediaItem, outputFile.absolutePath)

                cont.invokeOnCancellation {
                    try {
                        transformer.cancel()
                    } catch (_: Throwable) {}
                }

                // Poll progress cleanly on main looper without blocking callback
                val progressHolder = ProgressHolder()
                val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
                val poller = object : Runnable {
                    override fun run() {
                        if (!cont.isActive) return
                        try {
                            val state = transformer.getProgress(progressHolder)
                            if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                                onProgress(progressHolder.progress.coerceIn(0, 99))
                            }
                        } catch (_: Throwable) {}
                        if (cont.isActive) {
                            mainHandler.postDelayed(this, 160L)
                        }
                    }
                }
                mainHandler.postDelayed(poller, 160L)
            }
        } catch (ce: CancellationException) {
            try {
                transformerRef?.cancel()
            } catch (_: Throwable) {}
            throw ce
        }
    }

    private fun saveOrUpdateGallery(sourceFile: File, displayName: String, existingUri: Uri?): Uri? {
        if (existingUri != null) {
            try {
                context.contentResolver.openOutputStream(existingUri, "wt")?.use { output ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(output)
                    }
                }
                return existingUri
            } catch (_: Exception) {}
        }

        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$displayName.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Clip Farm")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val collectionUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        val itemUri = context.contentResolver.insert(collectionUri, contentValues) ?: return null

        return try {
            context.contentResolver.openOutputStream(itemUri)?.use { output ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(output)
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.Video.Media.IS_PENDING, 0)
                context.contentResolver.update(itemUri, contentValues, null, null)
            }
            itemUri
        } catch (e: Exception) {
            e.printStackTrace()
            try { context.contentResolver.delete(itemUri, null, null) } catch (_: Exception) {}
            null
        }
    }
}
