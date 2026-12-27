package com.example.export

import android.content.ContentValues
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaScannerConnection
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
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult as TransformerExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.audio.ClipAudioProcessor
import com.example.audio.SoundLibrary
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
import com.example.domain.model.toCanvasLayout
import com.example.domain.transcription.AudioExtractor
import com.example.domain.transcription.ClipAudioRange
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.domain.transcription.PauseDetector
import com.example.domain.transcription.SentenceSnapper
import com.example.domain.transcription.WhisperProvider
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
     * 1) Transcribes with ±3 s padding (tagging [Word.outsideClip]) when captions need speech.
     * 2) Plans Text Cards.
     * 3) Suggests a Hook Title if blank.
     * 4) Builds a mid-clip thumbnail.
     */
    suspend fun prepareClip(
        sourceUriString: String,
        sourceDurationMs: Long,
        clip: Clip,
        settings: JobSettings,
        sourceWidth: Int = 1920,
        sourceHeight: Int = 1080,
        shouldStop: () -> Boolean = { false },
        thermalPauseCheck: (suspend () -> Unit)? = null,
        onPhase: (phase: String, percent: Int) -> Unit = { _, _ -> }
    ): Clip {
        if (shouldStop()) throw CancellationException("Export cancelled")
        thermalPauseCheck?.invoke()
        var prepared = clip
        val expectedSourceHash = com.example.domain.job.JobDependencyMap.computeSourceHash(sourceUriString, prepared)
        val expectedTranscriptHash = com.example.domain.job.JobDependencyMap.computeTranscriptHash(sourceUriString, prepared, settings)

        val needsSpeech = settings.captionSettings.enabled
        val transcriptChanged = prepared.transcriptHash != expectedTranscriptHash || prepared.sourceHash != expectedSourceHash
        val needsTranscription = needsSpeech && transcriptChanged

        if (needsTranscription) {
            onPhase("TRANSCRIBING", 0)
            val paddedStart = (prepared.startMs - SentenceSnapper.PADDING_MS).coerceAtLeast(0L)
            val rawPaddedEnd = prepared.endMs + SentenceSnapper.PADDING_MS
            val paddedEnd = if (sourceDurationMs > 0L) rawPaddedEnd.coerceAtMost(sourceDurationMs) else rawPaddedEnd

            val transcribed = if (settings.captionSettings.mode == TranscriptionMode.ONLINE_CLOUD && cloudTranscriptionProvider != null) {
                cloudTranscriptionProvider.transcribeOnlineDetailed(
                    clipAudioRange = ClipAudioRange(sourceUriString, paddedStart, paddedEnd),
                    customWords = settings.customWords,
                    allowMobileData = settings.captionSettings.allowMobileData,
                    languageCode = settings.captionSettings.languageCode,
                    onProgressUpdate = { u -> onPhase("TRANSCRIBING", (u.overallProgress * 100).toInt().coerceIn(0, 100)) }
                ).words
            } else {
                whisperProvider.transcribeDetailed(
                    clipAudioRange = ClipAudioRange(sourceUriString, paddedStart, paddedEnd),
                    languageCode = settings.captionSettings.languageCode,
                    customWords = settings.customWords,
                    onProgressUpdate = { u -> onPhase("TRANSCRIBING", (u.overallProgress * 100).toInt().coerceIn(0, 100)) }
                ).words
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

        onPhase("PLANNING", 55)
        if (settings.textCardsEnabled && (prepared.textCards.isEmpty() || planChanged)) {
            val manualCards = prepared.textCards.filter { !it.auto }
            val autoCards = TextCardPlanner.plan(prepared, settings.textCardsPace)
            prepared = prepared.copy(
                textCards = (manualCards + autoCards).sortedBy { it.startMs }
            )
        } else if (!settings.textCardsEnabled && planChanged) {
            prepared = prepared.copy(textCards = prepared.textCards.filter { !it.auto })
        }

        onPhase("PLANNING", 85)
        try {
            val midMs = prepared.startMs + clipDurationMs / 2
            thumbnailRepository.getFrameAt(sourceUriString, midMs)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report("ClipRenderEngine.prepareClip.thumbnail", e, AppErrorSeverity.WARNING, showBanner = true)
        }

        prepared = prepared.copy(
            planHash = expectedPlanHash
        )
        onPhase("PLANNING", 100)
        return prepared
    }

    /**
     * Renders the clip output in ONE Media3 Transformer pass,
     * applying loudness normalization, audio gain/mute/fades, video fades, layout,
     * captions, text cards, and hook title.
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
        shouldStop: () -> Boolean = { false },
        thermalPauseCheck: (suspend () -> Unit)? = null,
        onProgress: (outputTitle: String, percent: Int) -> Unit
    ): List<RenderedOutput> {
        if (shouldStop()) throw CancellationException("Export cancelled")
        thermalPauseCheck?.invoke()
        val sanitizedSourceName = sourceName.substringBeforeLast(".")
        val outputTitle = "$sanitizedSourceName - ${clip.title}"
        val label = "Main"
        val existingUri = existingUrisByLabel[label] ?: existingUrisByLabel.values.firstOrNull()

        val effectiveSourceUri = sourceUriString

        // Measure clip loudness ONCE if normalization is ON (across kept segments if pause cuts exist)
        val audioSettings = clip.audioOverride ?: settings.audioSettings
        val keptSegments = PauseDetector.computeKeptSegments(clip.startMs, clip.endMs, clip.pauseCuts)
        val normalizationGain = if (audioSettings.normalizeLoudness && !audioSettings.muted) {
            try {
                val pcm = if (keptSegments.size <= 1) {
                    AudioExtractor.extractClipAudioPcm(
                        context = context,
                        sourceUriString = effectiveSourceUri,
                        startMs = keptSegments.firstOrNull()?.sourceStartMs ?: clip.startMs,
                        endMs = keptSegments.firstOrNull()?.sourceEndMs ?: clip.endMs
                    )
                } else {
                    val chunks = keptSegments.map { seg ->
                        AudioExtractor.extractClipAudioPcm(
                            context = context,
                            sourceUriString = effectiveSourceUri,
                            startMs = seg.sourceStartMs,
                            endMs = seg.sourceEndMs
                        )
                    }
                    val totalLen = chunks.sumOf { it.size }
                    FloatArray(totalLen).also { merged ->
                        var offset = 0
                        for (chunk in chunks) {
                            chunk.copyInto(merged, offset)
                            offset += chunk.size
                        }
                    }
                }
                val lufs = LoudnessMeter.measureIntegratedLufs(pcm, 16000)
                LoudnessMeter.computeNormalizationGainLinear(lufs)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AppErrorReporter.report("ClipRenderEngine.loudness", t, AppErrorSeverity.WARNING, showBanner = true)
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
                sourceUriString = effectiveSourceUri,
                sampleTimeMs = sampleTimeMs,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight
            )
        }

        val rendered = renderWithSafeFallback(
            sourceUriString = effectiveSourceUri,
            outputFileName = outputTitle,
            label = label,
            clip = clip,
            settings = settings,
            sourceWidth = sourceWidth,
            sourceHeight = sourceHeight,
            sourceFrameRate = sourceFrameRate,
            initialPictureArea = initialPictureArea,
            normalizationGain = normalizationGain,
            existingUri = existingUri,
            shouldStop = shouldStop,
            onProgress = { pct -> onProgress(outputTitle, pct) }
        )

        // Write sibling .srt file next to rendered MP4 when captions are enabled
        if (settings.captionSettings.enabled && clip.words.any { !it.outsideClip }) {
            val srtContent = SrtExporter.buildSrt(clip, settings)
            if (srtContent.isNotBlank()) {
                SrtExporter.saveSrtNextToVideo(context, outputTitle, srtContent)
            }
        }
        return listOf(rendered)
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
        normalizationGain: Float,
        existingUri: Uri?,
        shouldStop: () -> Boolean,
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
                normalizationGain = normalizationGain,
                existingUri = existingUri,
                isSafeMode = false,
                useBasicFraming = forceBasicFraming,
                diagnostics = primaryDiagnostics,
                failedRenderDiagnostics = null,
                fallbackNotice = null,
                renderPathLabel = initialPathLabel,
                shouldStop = shouldStop,
                onProgress = onProgress
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            System.gc()
            throw OutOfMemoryError("Out of memory while exporting ${clip.title}. Try 720p or Standard quality.")
        } catch (collapsed: CollapsedPictureException) {
            System.gc()
            val message = "Export failed: rendered frame collapsed with your current framing. Please adjust framing or retry."
            Log.e(TAG, message)
            AppErrorReporter.report("ClipRenderEngine.collapsedPicture", collapsed, message, AppErrorSeverity.ERROR, showBanner = true)
            throw IllegalStateException(message, collapsed)
        } catch (firstError: Throwable) {
            AppErrorReporter.report("ClipRenderEngine.primaryRender", firstError, AppErrorSeverity.WARNING, showBanner = true)
            val safeNotice = "Export switched to 720p Safe Mode after error: ${firstError.message ?: "render failed"}"
            AppErrorReporter.reportNotice("ClipRenderEngine.safeModeFallback", safeNotice)
            System.gc()

            // Safe Mode retry: 720p Standard H.264 while preserving the user's exact framing and background
            val safeSettings = settings.copy(
                resolution = "720p",
                encodingQuality = EncodingQualityPreset.STANDARD,
                useHevc = false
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
                normalizationGain = normalizationGain,
                existingUri = existingUri,
                isSafeMode = true,
                useBasicFraming = forceBasicFraming,
                diagnostics = ExportDiagnostics(),
                failedRenderDiagnostics = primaryDiagnostics.lastSamples(5).takeIf { it.isNotEmpty() },
                fallbackNotice = safeNotice,
                renderPathLabel = safePathLabel,
                shouldStop = shouldStop,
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
        normalizationGain: Float,
        existingUri: Uri?,
        isSafeMode: Boolean,
        useBasicFraming: Boolean,
        diagnostics: ExportDiagnostics,
        failedRenderDiagnostics: List<ExportDiagnosticSample>?,
        fallbackNotice: String?,
        renderPathLabel: String,
        shouldStop: () -> Boolean,
        onProgress: (Int) -> Unit
    ): RenderedOutput {
        val keptSegments = PauseDetector.computeKeptSegments(clip.startMs, clip.endMs, clip.pauseCuts)
        val durationMs = keptSegments.sumOf { it.durationMs }.coerceAtLeast(1000L)
        val ts = System.currentTimeMillis()
        val tempPartFile = File(context.cacheDir, "export_${clip.id}_${ts}.mp4.tmp")
        val finalCacheFile = File(context.cacheDir, "export_${clip.id}_${ts}.mp4")
        if (tempPartFile.exists()) tempPartFile.delete()
        if (finalCacheFile.exists()) finalCacheFile.delete()
        val lastEncodedFramePct = java.util.concurrent.atomic.AtomicInteger(0)

        val (outW, outH) = if (settings.preserveSourceAspect) {
            SharpnessMeter.outputDimensionsForSource(settings.resolution, sourceWidth, sourceHeight, settings.aspect)
        } else {
            SharpnessMeter.outputDimensions(settings.resolution, settings.aspect)
        }
        val effectiveAspect = if (settings.preserveSourceAspect) {
            AspectRatio.fromDimensions(outW, outH)
        } else {
            settings.aspect
        }

        val activeLayout = if (useBasicFraming) Layout.Fill() else (clip.layoutOverride ?: settings.layout)
        val audioSettings = clip.audioOverride ?: settings.audioSettings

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

        val effectNames = mutableListOf<String>()
        val videoEffects = mutableListOf<Effect>()
        val activeColor = clip.colorOverride ?: settings.colorAdjustments
        val colorEffects = ColorEffectFactory.buildVideoEffects(activeColor)
        if (colorEffects.isNotEmpty()) {
            videoEffects.addAll(colorEffects)
            effectNames.add("ColorRgbMatrix")
        }
        if (useBasicFraming) {
            Log.i(TAG, "Configuring render path '$renderPathLabel' using Media3 Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP (${outW}x${outH})")
            videoEffects.add(
                Presentation.createForWidthAndHeight(
                    outW,
                    outH,
                    Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                )
            )
            effectNames.add("Presentation")
        } else {
            Log.i(TAG, "Configuring render path '$renderPathLabel' using LayoutGlEffect (${outW}x${outH})")
            videoEffects.add(
                LayoutGlEffect(
                    layout = activeLayout,
                    outputWidth = outW,
                    outputHeight = outH,
                    aspect = effectiveAspect,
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
                    diagnostics = diagnostics,
                    onFrameRenderedUs = { ptsUs ->
                        val frameMs = (ptsUs / 1000.0).coerceAtLeast(0.0)
                        val framePct = ((frameMs / durationMs.toDouble()) * 100.0).toInt().coerceIn(0, 99)
                        lastEncodedFramePct.updateAndGet { prev -> maxOf(prev, framePct) }
                    }
                )
            )
            effectNames.add("LayoutGl")
        }

        // Flash sits AFTER layout so it fills the entire output frame (including Fit background bars),
        // and BEFORE FadeVideoEffect and caption OverlayEffect so hook text & captions stay untinted.
        if (clip.hookFlashes.isNotEmpty()) {
            videoEffects.add(FlashVideoEffect(clip.hookFlashes))
            effectNames.add("Flash(${clip.hookFlashes.size})")
        }

        val fadeInSec = audioSettings.effectiveVideoFadeInSec
        val fadeOutSec = audioSettings.effectiveVideoFadeOutSec
        if (fadeInSec > 0f || fadeOutSec > 0f) {
            videoEffects.add(
                FadeVideoEffect(
                    clipDurationMs = durationMs,
                    fadeInSec = fadeInSec,
                    fadeOutSec = fadeOutSec
                )
            )
            effectNames.add("Fade")
        }

        val hasOverlay = (settings.captionSettings.enabled && (clip.words.any { !it.outsideClip } || clip.textCards.any { it.enabled })) ||
            (clip.hookTitle.enabled && clip.hookTitle.text.isNotBlank())

        val captionOverlay = if (hasOverlay) {
            val templateId = clip.captionStyleOverrides?.templateId ?: settings.captionSettings.templateId
            val template = BuiltInTemplates.getById(templateId)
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
                hookTitle = clip.hookTitle,
                sourceUriString = sourceUriString,
                clipStartMs = clip.startMs,
                clipDurationMs = durationMs,
                layout = activeLayout,
                clipBehavior = clip.captionBehavior
            )
        } else {
            null
        }

        if (captionOverlay != null) {
            videoEffects.add(OverlayEffect(listOf(captionOverlay)))
            effectNames.add("Overlay")
        }

        Log.i(TAG, "Effect chain [$renderPathLabel]: ${effectNames.joinToString(", ")}")

        val timedSounds = withContext(Dispatchers.IO) { SoundLibrary.timedSounds(context, clip) }

        try {
            val sourceUri = Uri.parse(sourceUriString)
            val compositionOrItem: Any = if (keptSegments.size <= 1) {
                val seg = keptSegments.firstOrNull()
                val segStart = seg?.sourceStartMs ?: clip.startMs
                val segEnd = (seg?.sourceEndMs ?: clip.endMs).coerceAtLeast(segStart + 200L)
                val segAudioProcessor = ClipAudioProcessor(
                    settings = audioSettings,
                    normalizationGainLinear = normalizationGain,
                    clipDurationMs = durationMs,
                    sounds = timedSounds
                )
                val mediaItem = MediaItem.Builder()
                    .setUri(sourceUri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(segStart)
                            .setEndPositionMs(segEnd)
                            .build()
                    )
                    .build()
                EditedMediaItem.Builder(mediaItem)
                    .setEffects(Effects(listOf<AudioProcessor>(segAudioProcessor), videoEffects))
                    .build()
            } else {
                var segOffsetMs = 0L
                val editedItems = keptSegments.mapIndexed { idx, seg ->
                    val segDur = seg.durationMs.coerceAtLeast(20L)
                    val segAudioProcessor = ClipAudioProcessor(
                        settings = audioSettings,
                        normalizationGainLinear = normalizationGain,
                        clipDurationMs = segDur,
                        applyUserFadeIn = idx == 0,
                        applyUserFadeOut = idx == keptSegments.lastIndex,
                        joinFadeInMs = seg.joinFadeInMs,
                        joinFadeOutMs = seg.joinFadeOutMs,
                        sounds = timedSounds,
                        timelineOffsetMs = segOffsetMs
                    )
                    segOffsetMs += segDur
                    val segMediaItem = MediaItem.Builder()
                        .setUri(sourceUri)
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(seg.sourceStartMs)
                                .setEndPositionMs(seg.sourceEndMs.coerceAtLeast(seg.sourceStartMs + 50L))
                                .build()
                        )
                        .build()
                    EditedMediaItem.Builder(segMediaItem)
                        .setEffects(Effects(listOf<AudioProcessor>(segAudioProcessor), emptyList()))
                        .build()
                }
                val sequence = EditedMediaItemSequence.Builder(editedItems).build()
                Composition.Builder(listOf(sequence))
                    .setEffects(Effects(emptyList(), videoEffects))
                    .build()
            }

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
                editedMediaItem = compositionOrItem as? EditedMediaItem,
                composition = compositionOrItem as? Composition,
                outputFile = tempPartFile,
                settings = settings,
                outW = outW,
                outH = outH,
                sourceFrameRate = sourceFrameRate,
                isSafeMode = isSafeMode,
                shouldStop = shouldStop,
                frameProgressProvider = { lastEncodedFramePct.get() },
                onProgress = onProgress
            )

            if (shouldStop()) {
                throw CancellationException("Export cancelled")
            }

            if (!tempPartFile.exists() || tempPartFile.length() == 0L) {
                throw IllegalStateException("Transformer produced an empty output file")
            }

            // Atomically finalize .mp4.tmp -> .mp4 only after complete muxing
            val moved = tempPartFile.renameTo(finalCacheFile)
            if (!moved) {
                tempPartFile.copyTo(finalCacheFile, overwrite = true)
                tempPartFile.delete()
            }
            if (!finalCacheFile.exists() || finalCacheFile.length() == 0L) {
                throw IllegalStateException("Failed finalizing rendered MP4 file")
            }

            val hasVideoFades = audioSettings.effectiveVideoFadeInSec > 0f || audioSettings.effectiveVideoFadeOutSec > 0f
            val verification = withContext(Dispatchers.IO) {
                OutputPictureVerifier.verifyOutputFile(
                    outputFile = finalCacheFile,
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

            if (clip.hookFlashes.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    val flashNote = OutputPictureVerifier.verifyFlashPeakColor(
                        outputFile = finalCacheFile,
                        flashes = clip.hookFlashes,
                        expectedDurationMs = durationMs
                    )
                    if (flashNote != null) {
                        diagnostics.recordFlashCheck(flashNote)
                        Log.i(TAG, "Post-export flash check [$renderPathLabel]: $flashNote")
                    }
                }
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

            val finalLayout = if (useBasicFraming) Layout.Fill() else activeLayout
            val effectiveUpscale = SharpnessMeter.effectiveUpscale(
                layout = finalLayout,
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
                probeRenderedFileVideoInfo(finalCacheFile)
            }
            val actualMime = probedOutput.mimeType?.takeIf { it.isNotBlank() } ?: requestedMime
            val actualEncoder = transformerResult.videoEncoderName?.takeIf { it.isNotBlank() }
                ?: DevicePerformance.resolveVideoEncoderName(actualMime)
                ?: "System default"
            val actualFps = probedOutput.frameRate?.takeIf { it > 1f } ?: sourceFrameRate

            val combinedFallbackNotice = fallbackNotice?.takeIf { it.isNotBlank() }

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
                effectiveUpscaleFactor = effectiveUpscale,
                scalerUsed = if (useBasicFraming) "Media3 Presentation" else resolvedScaler.label,
                sharpeningStrength = sharpenStrength,
                sharpeningModeLabel = sharpeningLabel,
                encoderName = actualEncoder,
                mimeType = actualMime,
                targetBitrateBps = targetBitrateBps,
                frameRate = actualFps,
                renderPath = renderPathLabel,
                fallbackNotice = combinedFallbackNotice,
                diagnosticSamples = recordedSamples
            )

            var resolvedLocation = "Movies/Clip Farm/$outputFileName.mp4"
            val finalUri = withContext(Dispatchers.IO) {
                saveOrUpdateGallery(finalCacheFile, outputFileName, existingUri) ?: run {
                    resolvedLocation = finalCacheFile.absolutePath
                    MediaScannerConnection.scanFile(
                        context.applicationContext,
                        arrayOf(finalCacheFile.absolutePath),
                        arrayOf("video/mp4"),
                        null
                    )
                    AppErrorReporter.reportNotice(
                        "ClipRenderEngine.galleryFallback",
                        "Could not save '$outputFileName' to Movies/Clip Farm; saved to app cache"
                    )
                    Uri.fromFile(finalCacheFile)
                }
            }

            onProgress(100)
            return RenderedOutput(
                label = label,
                uriString = finalUri.toString(),
                filePath = finalCacheFile.absolutePath,
                savedLocation = resolvedLocation,
                createdAt = System.currentTimeMillis(),
                exportDetails = details
            )
        } catch (t: Throwable) {
            if (t !is CancellationException && t !is CollapsedPictureException) {
                AppErrorReporter.report("ClipRenderEngine.renderSinglePass", t, AppErrorSeverity.ERROR, showBanner = true)
            } else if (t is CollapsedPictureException) {
                AppErrorReporter.report("ClipRenderEngine.renderSinglePass", t, t.message, AppErrorSeverity.WARNING, showBanner = true)
            }
            if (tempPartFile.exists()) {
                tempPartFile.delete()
            }
            if (finalCacheFile.exists()) {
                finalCacheFile.delete()
            }
            if (t is OutOfMemoryError) {
                System.gc()
            }
            throw t
        } finally {
            if (tempPartFile.exists()) {
                tempPartFile.delete()
            }
            captionOverlay?.release()
        }
    }

    private suspend fun runTransformerOnMain(
        editedMediaItem: EditedMediaItem?,
        composition: Composition?,
        outputFile: File,
        settings: JobSettings,
        outW: Int,
        outH: Int,
        sourceFrameRate: Float,
        isSafeMode: Boolean,
        shouldStop: () -> Boolean,
        frameProgressProvider: () -> Int,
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
                if (shouldStop()) {
                    cont.cancel(CancellationException("Export stopped before starting"))
                    return@suspendCancellableCoroutine
                }
                if (composition != null) {
                    transformer.start(composition, outputFile.absolutePath)
                } else {
                    transformer.start(requireNotNull(editedMediaItem), outputFile.absolutePath)
                }

                cont.invokeOnCancellation {
                    try {
                        transformer.cancel()
                    } catch (t: Throwable) {
                        AppErrorReporter.report("ClipRenderEngine.transformerCancel", t, AppErrorSeverity.WARNING, showBanner = false)
                    }
                }

                // Poll real encoded frame progress & shouldStop cleanly on main looper
                val progressHolder = ProgressHolder()
                val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
                var highestReported = 0
                val poller = object : Runnable {
                    override fun run() {
                        if (!cont.isActive) return
                        if (shouldStop()) {
                            runCatching { transformer.cancel() }
                            if (cont.isActive) {
                                cont.resumeWithException(CancellationException("Export cancelled"))
                            }
                            return
                        }
                        try {
                            val framePct = frameProgressProvider().coerceIn(0, 99)
                            val state = transformer.getProgress(progressHolder)
                            val transformerPct = if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                                progressHolder.progress.coerceIn(0, 99)
                            } else 0
                            // Prefer real encoded frame timestamp % when GL frames are flowing; monotonically non-decreasing
                            val resolved = if (framePct > 0) maxOf(highestReported, framePct) else maxOf(highestReported, transformerPct)
                            if (resolved > highestReported) {
                                highestReported = resolved
                                onProgress(resolved)
                            }
                        } catch (t: Throwable) {
                            AppErrorReporter.report("ClipRenderEngine.transformerGetProgress", t, AppErrorSeverity.WARNING, showBanner = true)
                        }
                        if (cont.isActive) {
                            mainHandler.postDelayed(this, 200L)
                        }
                    }
                }
                mainHandler.postDelayed(poller, 200L)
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
                AppErrorReporter.report("ClipRenderEngine.overwriteGalleryUri", e, AppErrorSeverity.WARNING, showBanner = true)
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
            AppErrorReporter.report("ClipRenderEngine.saveOrUpdateGallery", e, AppErrorSeverity.WARNING, showBanner = true)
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
                                AppErrorReporter.report("ClipRenderEngine.probeFrameRate", e2, AppErrorSeverity.WARNING, showBanner = true)
                                null
                            }
                        }
                    }
                    break
                }
            }
            ProbedOutputVideo(mimeType = foundMime, frameRate = foundFps)
        } catch (t: Throwable) {
            AppErrorReporter.report("ClipRenderEngine.probeRenderedFile", t, AppErrorSeverity.WARNING, showBanner = true)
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
            is Layout.Canvas -> when (layout.background) {
                is Background.None -> "Canvas (None)"
                is Background.Blur -> "Canvas (Blur)"
                is Background.Color -> "Canvas (Color)"
                is Background.Gradient -> "Canvas (Gradient)"
                is Background.Image -> "Canvas (Image)"
            }
            is Layout.Fill -> "Fill"
            is Layout.Fit -> when (layout.background) {
                is Background.None -> "Fit (None)"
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
