package com.example.export

import android.content.ContentValues
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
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
import com.example.domain.model.ExportDetails
import com.example.domain.model.ExportDiagnosticSample
import com.example.domain.model.JobSettings
import com.example.domain.model.Layout
import com.example.domain.model.RenderedOutput
import com.example.domain.model.ScalerQuality
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.ZoomMode
import com.example.domain.model.ZoomOutputOption
import com.example.domain.transcription.AudioExtractor
import com.example.domain.transcription.ClipAudioRange
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.domain.transcription.SentenceSnapper
import com.example.domain.transcription.WhisperProvider
import com.example.domain.zoom.AutoZoomPlanner
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.DevicePerformance
import com.example.util.PictureAreaDetector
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
    private val thumbnailRepository: ThumbnailRepository,
    private val cloudTranscriptionProvider: CloudTranscriptionProvider? = null
) {

    companion object {
        private const val TAG = "ClipRenderEngine"
    }

    private class CollapsedPictureException(
        val failedDiagnostics: List<ExportDiagnosticSample>
    ) : RuntimeException("Verified export had collapsed picture (near-zero frame variance)")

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
        val needsTranscription = needsSpeech && transcriptChanged

        if (needsTranscription) {
            onPhase("TRANSCRIBING", 0)
            val paddedStart = (prepared.startMs - SentenceSnapper.PADDING_MS).coerceAtLeast(0L)
            val rawPaddedEnd = prepared.endMs + SentenceSnapper.PADDING_MS
            val paddedEnd = if (sourceDurationMs > 0L) rawPaddedEnd.coerceAtMost(sourceDurationMs) else rawPaddedEnd

            val transcribed = if (settings.captionSettings.mode == TranscriptionMode.ONLINE_CLOUD && cloudTranscriptionProvider != null) {
                cloudTranscriptionProvider.transcribeOnline(
                    clipAudioRange = ClipAudioRange(sourceUriString, paddedStart, paddedEnd),
                    customWords = settings.customWords,
                    allowMobileData = settings.captionSettings.allowMobileData,
                    onProgress = { p -> onPhase("TRANSCRIBING", (p * 100).toInt().coerceIn(0, 100)) }
                )
            } else {
                whisperProvider.transcribe(
                    clipAudioRange = ClipAudioRange(sourceUriString, paddedStart, paddedEnd),
                    onProgress = { p -> onPhase("TRANSCRIBING", (p * 100).toInt().coerceIn(0, 100)) }
                )
            }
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
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report("ClipRenderEngine.prepareClip.thumbnail", e, AppErrorSeverity.WARNING, showBanner = false)
        }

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
        sourceWidth: Int = 1920,
        sourceHeight: Int = 1080,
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
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppErrorReporter.report("ClipRenderEngine.loudness", t, AppErrorSeverity.WARNING, showBanner = false)
                AppErrorReporter.reportNotice(
                    "ClipRenderEngine.loudnessFallback",
                    "Loudness measurement failed; using unnormalized audio for ${clip.title}"
                )
                1.0f
            }
        } else {
            1.0f
        }

        val sampleTimeMs = ((clip.startMs + clip.endMs) / 2L).coerceAtLeast(0L)
        val initialPictureArea = withContext(Dispatchers.IO) {
            PictureAreaDetector.detectPictureArea(
                context = context,
                sourceUriString = sourceUriString,
                sampleTimeMs = sampleTimeMs,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight
            )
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
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                sourceFrameRate = sourceFrameRate,
                initialPictureArea = initialPictureArea,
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
        sourceWidth: Int,
        sourceHeight: Int,
        sourceFrameRate: Float,
        initialPictureArea: com.example.util.PictureArea,
        applyZoom: Boolean,
        normalizationGain: Float,
        existingUri: Uri?,
        onProgress: (Int) -> Unit
    ): RenderedOutput {
        val primaryDiagnostics = ExportDiagnostics()
        val forceBasicFraming = settings.basicFramingSafe
        val initialPathLabel = if (forceBasicFraming) "Basic framing (safe)" else "LayoutGlEffect"

        return try {
            renderSinglePass(
                sourceUriString = sourceUriString,
                outputFileName = outputFileName,
                label = label,
                clip = clip,
                settings = settings,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                sourceFrameRate = sourceFrameRate,
                initialPictureArea = initialPictureArea,
                applyZoom = applyZoom,
                normalizationGain = normalizationGain,
                existingUri = existingUri,
                isSafeMode = false,
                useBasicFraming = forceBasicFraming,
                diagnostics = primaryDiagnostics,
                failedRenderDiagnostics = null,
                fallbackNotice = null,
                renderPathLabel = initialPathLabel,
                onProgress = onProgress
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (collapsed: CollapsedPictureException) {
            System.gc()
            val notice = "Used basic framing because the layout effect failed"
            Log.w(TAG, "Re-rendering clip ${clip.id} on path 'Basic framing (fallback)' ($notice)")
            AppErrorReporter.reportNotice("ClipRenderEngine.basicFramingFallback", notice)
            renderSinglePass(
                sourceUriString = sourceUriString,
                outputFileName = outputFileName,
                label = label,
                clip = clip,
                settings = settings,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                sourceFrameRate = sourceFrameRate,
                initialPictureArea = initialPictureArea,
                applyZoom = false,
                normalizationGain = normalizationGain,
                existingUri = existingUri,
                isSafeMode = false,
                useBasicFraming = true,
                diagnostics = ExportDiagnostics(),
                failedRenderDiagnostics = collapsed.failedDiagnostics,
                fallbackNotice = notice,
                renderPathLabel = "Basic framing (fallback)",
                onProgress = onProgress
            )
        } catch (firstError: Throwable) {
            AppErrorReporter.report("ClipRenderEngine.primaryRender", firstError, AppErrorSeverity.WARNING, showBanner = false)
            val safeNotice = "Export switched to 720p Safe Mode after error: ${firstError.message ?: "render failed"}"
            AppErrorReporter.reportNotice("ClipRenderEngine.safeModeFallback", safeNotice)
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
            val safePathLabel = if (forceBasicFraming) "Basic framing (safe)" else "LayoutGlEffect (Safe Mode)"
            renderSinglePass(
                sourceUriString = sourceUriString,
                outputFileName = outputFileName,
                label = label,
                clip = clip,
                settings = safeSettings,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                sourceFrameRate = sourceFrameRate,
                initialPictureArea = initialPictureArea,
                applyZoom = false,
                normalizationGain = normalizationGain,
                existingUri = existingUri,
                isSafeMode = true,
                useBasicFraming = forceBasicFraming,
                diagnostics = ExportDiagnostics(),
                failedRenderDiagnostics = primaryDiagnostics.lastSamples(5).takeIf { it.isNotEmpty() },
                fallbackNotice = safeNotice,
                renderPathLabel = safePathLabel,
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
        sourceWidth: Int,
        sourceHeight: Int,
        sourceFrameRate: Float,
        initialPictureArea: com.example.util.PictureArea,
        applyZoom: Boolean,
        normalizationGain: Float,
        existingUri: Uri?,
        isSafeMode: Boolean,
        useBasicFraming: Boolean,
        diagnostics: ExportDiagnostics,
        failedRenderDiagnostics: List<ExportDiagnosticSample>?,
        fallbackNotice: String?,
        renderPathLabel: String,
        onProgress: (Int) -> Unit
    ): RenderedOutput {
        val durationMs = (clip.endMs - clip.startMs).coerceAtLeast(1000L)
        val tempOutputFile = File(context.cacheDir, "export_${clip.id}_${System.currentTimeMillis()}_temp.mp4")
        if (tempOutputFile.exists()) tempOutputFile.delete()

        val (outW, outH) = SharpnessMeter.outputDimensions(settings.resolution, settings.aspect)

        val activeLayout = if (isSafeMode || useBasicFraming) Layout.Fill() else (clip.layoutOverride ?: settings.layout)
        val effectiveZoomMoments = if (applyZoom && !isSafeMode && !useBasicFraming && activeLayout !is Layout.Split) {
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
            val res = DevicePerformance.resolveScalerQuality(context, settings.performanceMode)
            res.autoDowngradeNotice?.let { notice ->
                AppErrorReporter.reportNotice("ClipRenderEngine.scalerDowngrade", notice)
            }
            res.quality
        }

        var configuredSrcW = 0
        var configuredSrcH = 0
        var glFallbackUsed = false

        val videoEffects = mutableListOf<Effect>()
        if (useBasicFraming) {
            Log.i(TAG, "Configuring render path '$renderPathLabel' using Media3 Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP (${outW}x${outH})")
            videoEffects.add(
                Presentation.createForWidthAndHeight(
                    outW,
                    outH,
                    Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                )
            )
        } else {
            Log.i(TAG, "Configuring render path '$renderPathLabel' using LayoutGlEffect (${outW}x${outH})")
            videoEffects.add(
                LayoutGlEffect(
                    layout = activeLayout,
                    outputWidth = outW,
                    outputHeight = outH,
                    aspect = settings.aspect,
                    zoomMoments = effectiveZoomMoments,
                    scalerQuality = resolvedScaler,
                    sharpeningMode = settings.sharpeningMode,
                    sharpeningCustomPct = settings.sharpeningCustomPct,
                    onFallback = { reason ->
                        glFallbackUsed = true
                        AppErrorReporter.reportNotice("ClipRenderEngine.layoutGlEffect", reason)
                    },
                    onInputConfigured = { w, h ->
                        configuredSrcW = w
                        configuredSrcH = h
                    },
                    diagnostics = diagnostics
                )
            )
        }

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

            val effectivePreset = if (isSafeMode) EncodingQualityPreset.STANDARD else settings.encodingQuality
            val effectiveUseHevc = if (isSafeMode) false else settings.useHevc
            val requestedMime = if (isSafeMode) {
                MimeTypes.VIDEO_H264
            } else {
                EncodingConfigHelper.resolveVideoMimeType(effectivePreset, effectiveUseHevc)
            }
            val targetBitrateBps = EncodingConfigHelper.computeTargetBitrateBps(
                preset = effectivePreset,
                outW = outW,
                outH = outH,
                frameRate = sourceFrameRate,
                useHevc = effectiveUseHevc
            )

            val transformerResult = runTransformerOnMain(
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

            val hasVideoFades = audioSettings.videoFadeInBlack || audioSettings.videoFadeOutBlack
            val verification = withContext(Dispatchers.IO) {
                OutputPictureVerifier.verifyOutputFile(
                    outputFile = tempOutputFile,
                    expectedDurationMs = durationMs,
                    hasVideoFades = hasVideoFades
                )
            }
            Log.i(
                TAG,
                "Post-export verification: path='$renderPathLabel' collapsed=${verification.isCollapsed} decoded=${verification.decodedFrameCount} maxVar=${verification.maxVariance}"
            )
            if (!useBasicFraming && verification.isCollapsed) {
                Log.w(TAG, "Collapsed picture detected after '$renderPathLabel'; switching to Media3 basic framing fallback")
                throw CollapsedPictureException(diagnostics.lastSamples(5))
            }

            val actualSrcW = if (configuredSrcW > 0) configuredSrcW else sourceWidth.coerceAtLeast(1)
            val actualSrcH = if (configuredSrcH > 0) configuredSrcH else sourceHeight.coerceAtLeast(1)
            val pictureArea = if (actualSrcW == sourceWidth && actualSrcH == sourceHeight) {
                initialPictureArea
            } else {
                withContext(Dispatchers.IO) {
                    PictureAreaDetector.detectPictureArea(
                        context = context,
                        sourceUriString = sourceUriString,
                        sampleTimeMs = ((clip.startMs + clip.endMs) / 2L).coerceAtLeast(0L),
                        sourceWidth = actualSrcW,
                        sourceHeight = actualSrcH
                    )
                }
            }

            val finalLayout = if (glFallbackUsed || useBasicFraming) Layout.Fill() else activeLayout
            val maxZoomUsed = if (useBasicFraming || effectiveZoomMoments.isNullOrEmpty() || finalLayout is Layout.Split) {
                1.0f
            } else {
                SharpnessMeter.maxZoomScaleInMoments(effectiveZoomMoments)
            }
            val effectiveUpscale = SharpnessMeter.effectiveUpscale(
                layout = finalLayout,
                zoomMoments = if (useBasicFraming) emptyList() else effectiveZoomMoments.orEmpty(),
                srcW = actualSrcW,
                srcH = actualSrcH,
                outW = outW,
                outH = outH
            )
            val sharpenStrength = if (!useBasicFraming && resolvedScaler == ScalerQuality.HIGH) {
                SharpnessMeter.computeUnsharpStrength(
                    upscaleFactor = effectiveUpscale,
                    sharpeningMode = settings.sharpeningMode,
                    customStrengthPct = settings.sharpeningCustomPct
                )
            } else {
                0f
            }
            val sharpeningLabel = if (useBasicFraming) {
                "Off (Basic framing)"
            } else if (resolvedScaler == ScalerQuality.HIGH) {
                if (settings.sharpeningMode == com.example.domain.model.SharpeningMode.CUSTOM) {
                    "Custom ${settings.sharpeningCustomPct.toInt()}%"
                } else {
                    settings.sharpeningMode.label
                }
            } else {
                "Off (Standard scaler)"
            }

            val probedOutput = withContext(Dispatchers.IO) {
                probeRenderedFileVideoInfo(tempOutputFile)
            }
            val actualMime = probedOutput.mimeType?.takeIf { it.isNotBlank() } ?: requestedMime
            val actualEncoder = transformerResult.videoEncoderName?.takeIf { it.isNotBlank() }
                ?: DevicePerformance.resolveVideoEncoderName(actualMime)
                ?: "System default"
            val actualFps = probedOutput.frameRate?.takeIf { it > 1f } ?: sourceFrameRate

            val recordedSamples = (failedRenderDiagnostics ?: diagnostics.lastSamples(5)).takeLast(5)
            val details = ExportDetails(
                sourceWidth = actualSrcW,
                sourceHeight = actualSrcH,
                pictureWidth = pictureArea.width,
                pictureHeight = pictureArea.height,
                blackBarsDetected = pictureArea.blackBarsDetected,
                outputWidth = outW,
                outputHeight = outH,
                layoutMode = if (useBasicFraming) renderPathLabel else formatLayoutModeLabel(finalLayout, isSafeMode),
                maxZoomUsed = maxZoomUsed,
                effectiveUpscaleFactor = effectiveUpscale,
                scalerUsed = if (useBasicFraming) "Media3 Presentation" else resolvedScaler.label,
                sharpeningStrength = sharpenStrength,
                sharpeningModeLabel = sharpeningLabel,
                encoderName = actualEncoder,
                mimeType = actualMime,
                targetBitrateBps = targetBitrateBps,
                frameRate = actualFps,
                renderPath = renderPathLabel,
                fallbackNotice = fallbackNotice,
                diagnosticSamples = recordedSamples
            )

            val finalUri = withContext(Dispatchers.IO) {
                saveOrUpdateGallery(tempOutputFile, outputFileName, existingUri) ?: run {
                    AppErrorReporter.reportNotice(
                        "ClipRenderEngine.galleryFallback",
                        "Could not save '$outputFileName' to Movies/Clip Farm; saved to app cache"
                    )
                    Uri.fromFile(tempOutputFile)
                }
            }

            onProgress(100)
            return RenderedOutput(
                label = label,
                uriString = finalUri.toString(),
                filePath = tempOutputFile.absolutePath,
                createdAt = System.currentTimeMillis(),
                exportDetails = details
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
    ): TransformerExportResult = withContext(Dispatchers.Main) {
        var transformerRef: Transformer? = null
        try {
            suspendCancellableCoroutine<TransformerExportResult> { cont ->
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
                                if (cont.isActive) cont.resume(exportResult)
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
                    } catch (t: Throwable) {
                        AppErrorReporter.report("ClipRenderEngine.transformerCancel", t, AppErrorSeverity.WARNING, showBanner = false)
                    }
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
                        } catch (t: Throwable) {
                            AppErrorReporter.report("ClipRenderEngine.transformerGetProgress", t, AppErrorSeverity.WARNING, showBanner = false)
                        }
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
            } catch (t: Throwable) {
                AppErrorReporter.report("ClipRenderEngine.transformerCancelOnException", t, AppErrorSeverity.WARNING, showBanner = false)
            }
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
            } catch (e: Exception) {
                AppErrorReporter.report("ClipRenderEngine.overwriteGalleryUri", e, AppErrorSeverity.WARNING, showBanner = false)
            }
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
            AppErrorReporter.report("ClipRenderEngine.saveOrUpdateGallery", e, AppErrorSeverity.WARNING, showBanner = false)
            try {
                context.contentResolver.delete(itemUri, null, null)
            } catch (delErr: Exception) {
                AppErrorReporter.report("ClipRenderEngine.cleanupGalleryUri", delErr, AppErrorSeverity.WARNING, showBanner = false)
            }
            null
        }
    }

    private data class ProbedOutputVideo(
        val mimeType: String? = null,
        val frameRate: Float? = null
    )

    private fun probeRenderedFileVideoInfo(file: File): ProbedOutputVideo {
        var extractor: MediaExtractor? = null
        return try {
            extractor = MediaExtractor()
            extractor.setDataSource(file.absolutePath)
            var foundMime: String? = null
            var foundFps: Float? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    foundMime = mime
                    if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        foundFps = try {
                            fmt.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                        } catch (e: Exception) {
                            try {
                                fmt.getFloat(MediaFormat.KEY_FRAME_RATE)
                            } catch (e2: Exception) {
                                AppErrorReporter.report("ClipRenderEngine.probeFrameRate", e2, AppErrorSeverity.WARNING, showBanner = false)
                                null
                            }
                        }
                    }
                    break
                }
            }
            ProbedOutputVideo(mimeType = foundMime, frameRate = foundFps)
        } catch (t: Throwable) {
            AppErrorReporter.report("ClipRenderEngine.probeRenderedFile", t, AppErrorSeverity.WARNING, showBanner = false)
            ProbedOutputVideo()
        } finally {
            try {
                extractor?.release()
            } catch (t: Throwable) {
                AppErrorReporter.report("ClipRenderEngine.probeReleaseExtractor", t, AppErrorSeverity.WARNING, showBanner = false)
            }
        }
    }

    private fun formatLayoutModeLabel(layout: Layout, isSafeMode: Boolean): String {
        val base = when (layout) {
            is Layout.Fill -> "Fill"
            is Layout.Fit -> when (layout.background) {
                is Background.Blur -> "Fit (Blur)"
                is Background.Color -> "Fit (Solid)"
                is Background.Gradient -> "Fit (Gradient)"
                is Background.Image -> "Fit (Image)"
            }
            is Layout.Split -> "Split"
        }
        return if (isSafeMode) "$base (Safe Mode)" else base
    }
}
