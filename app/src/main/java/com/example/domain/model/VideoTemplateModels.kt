package com.example.domain.model

import com.example.domain.transcription.PauseSensitivity
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Style groups that a Video Template can contain and selectively copy.
 * Only groups actually present in a template's [VideoTemplate.includedGroups] are shown
 * in the "What gets copied" sheet.
 */
@Serializable
enum class VideoTemplateGroup(
    val label: String,
    val subtitle: String,
    val defaultEnabled: Boolean
) {
    CAPTIONS(
        label = "Captions",
        subtitle = "Template, font, size, colors, position, animation & timing",
        defaultEnabled = true
    ),
    HOOK_STYLE(
        label = "Hook style",
        subtitle = "Font, color, size, box, position & animation (not text)",
        defaultEnabled = true
    ),
    BACKGROUND(
        label = "Background",
        subtitle = "Blur, solid color, gradient, or image background",
        defaultEnabled = true
    ),
    COLOR(
        label = "Color",
        subtitle = "Brightness, contrast, saturation, temperature & tint",
        defaultEnabled = true
    ),
    EFFECTS(
        label = "Effects",
        subtitle = "Auto text card rules and pacing",
        defaultEnabled = true
    ),
    AUDIO(
        label = "Audio",
        subtitle = "Loudness, volume, fades, clean audio & pause sensitivity",
        defaultEnabled = true
    ),
    OVERLAYS(
        label = "Overlays",
        subtitle = "Credits, watermark & progress bar",
        defaultEnabled = true
    ),
    EXPORT(
        label = "Export",
        subtitle = "Whisper model, language, aspect, resolution & quality",
        defaultEnabled = true
    ),
    LAYOUT(
        label = "Layout",
        subtitle = "Main video framing, crop, zoom, rotation & corner radius",
        defaultEnabled = false
    );

    companion object {
        val displayOrder: List<VideoTemplateGroup> = listOf(
            CAPTIONS,
            HOOK_STYLE,
            BACKGROUND,
            COLOR,
            EFFECTS,
            AUDIO,
            OVERLAYS,
            EXPORT,
            LAYOUT
        )

        fun defaultEnabledFor(included: Set<VideoTemplateGroup>): Set<VideoTemplateGroup> =
            included.filter { it.defaultEnabled }.toSet()
    }
}

@Serializable
data class VideoCaptionStyleSettings(
    val enabled: Boolean = true,
    val captionStyle: String = "default",
    val templateId: String = "creator_clean",
    val overrides: CaptionStyleOverrides = CaptionStyleOverrides(),
    val fontIdOverride: String? = null,
    val syncMs: Long = 0L,
    val positionX: Float = 0.5f,
    val positionY: Float = 0.62f,
    val sizeScale: Float = 1.0f,
    val censorProfanity: Boolean = false,
    val wordsPerCaption: Int = 3,
    val safeZonesEnabled: Boolean = false,
    val showPunctuation: Boolean? = null,
    val removePunctuation: Boolean? = null,
    val autoContrast: Boolean = false,
    val emojisEnabled: Boolean = false,
    val activeVariantId: String = "A",
    val templateVariants: Map<String, TemplateVariantPair> = emptyMap(),
    val templateMotionEnabled: Boolean? = null,
    val templateMotionStrength: Float? = null,
    val wordSpacing: Float? = null,
    val wordSpacingPercent: Int? = null,
    val behavior: CaptionBehaviorSettings = CaptionBehaviorSettings()
)

@Serializable
data class VideoHookStyleSettings(
    val style: HookTitleStyle = HookTitleStyle.WHITE_ON_BLACK_PILL,
    val durationMode: HookTitleDuration = HookTitleDuration.FirstSeconds(5),
    val positionY: Float = 0.16f,
    val positionX: Float = 0.5f,
    val positionPreset: HookPositionPreset = HookPositionPreset.TOP,
    val fontId: String? = null,
    val textColor: Long = 0xFFFFFFFFL,
    val textGradientEndColor: Long? = null,
    val highlightColor: Long = 0xFFFFD400L,
    val sizeScale: Float = 1.0f,
    val opacity: Float = 1.0f,
    val boxEnabled: Boolean = true,
    val boxColor: Long = 0xE60D0E11L,
    val boxGradientEndColor: Long? = null,
    val boxCornerRadiusDp: Float = 14f,
    val durationSec: Float? = null,
    val startSec: Float = 0f,
    val entranceAnimation: HookEntranceAnimation = HookEntranceAnimation.FADE,
    val useCustomStyling: Boolean = false,
    val rotationDeg: Float = 0f
)

@Serializable
data class VideoEffectsStyleSettings(
    val textCardsEnabled: Boolean = false,
    val textCardsPace: String = "Normal"
)

@Serializable
data class VideoAudioStyleSettings(
    val audioSettings: AudioSettings = AudioSettings(),
    val pauseSensitivity: String = PauseSensitivity.BALANCED.name
)

@Serializable
data class VideoExportStyleSettings(
    val whisperModelQuality: String = "fast",
    val transcriptionMode: TranscriptionMode = TranscriptionMode.ONLINE_CLOUD,
    val allowMobileData: Boolean = true,
    val languageCode: String = "auto",
    val aspect: AspectRatio = AspectRatio.NINE_SIXTEEN,
    val resolution: String = "1080p",
    val quality: String = "high",
    val sharpeningMode: SharpeningMode = SharpeningMode.AUTO,
    val sharpeningCustomPct: Float = 100f,
    val encodingQuality: EncodingQualityPreset = EncodingQualityPreset.HIGH,
    val useHevc: Boolean = false,
    val performanceMode: PerformanceMode = PerformanceMode.AUTO,
    val basicFramingSafe: Boolean = false,
    val preserveSourceAspect: Boolean = false
)

@Serializable
enum class SavedLayoutKind {
    CANVAS,
    FILL,
    FIT,
    SPLIT
}

@Serializable
data class VideoLayoutStyleSettings(
    val kind: SavedLayoutKind = SavedLayoutKind.CANVAS,
    val layoutType: String = "single",
    val window: VideoWindow = VideoWindow(),
    val split: Layout.Split? = null
)

/**
 * Pure style-settings bundle for a clip. Strictly excludes clip-specific content:
 * cut points, transcript/words, caption text edits, hook text, flashes, manual cards,
 * pause cuts, and outputs.
 *
 * Nullable sections indicate whether a template actually contains that group so the
 * "What gets copied" sheet only displays groups present in the template.
 */
@Serializable
data class VideoStyleSettings(
    val captions: VideoCaptionStyleSettings? = null,
    val hookStyle: VideoHookStyleSettings? = null,
    val background: Background? = null,
    val colorAdjustments: ColorAdjustments? = null,
    val effects: VideoEffectsStyleSettings? = null,
    val audio: VideoAudioStyleSettings? = null,
    val export: VideoExportStyleSettings? = null,
    val layout: VideoLayoutStyleSettings? = null
)

@Serializable
data class VideoTemplate(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val settings: VideoStyleSettings,
    val includedGroups: Set<VideoTemplateGroup> = VideoTemplateMapper.availableGroups(settings),
    val enabledGroups: Set<VideoTemplateGroup> = VideoTemplateGroup.defaultEnabledFor(includedGroups),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    /**
     * Groups that actually exist in this template, in consistent display order.
     */
    fun displayGroups(): List<VideoTemplateGroup> {
        val available = VideoTemplateMapper.availableGroups(settings).intersect(includedGroups)
        return VideoTemplateGroup.displayOrder.filter { it in available }
    }

    fun isGroupEnabled(group: VideoTemplateGroup): Boolean =
        group in enabledGroups && group in includedGroups
}

object VideoTemplateMapper {

    fun availableGroups(settings: VideoStyleSettings): Set<VideoTemplateGroup> = buildSet {
        if (settings.captions != null) add(VideoTemplateGroup.CAPTIONS)
        if (settings.hookStyle != null) add(VideoTemplateGroup.HOOK_STYLE)
        if (settings.background != null) add(VideoTemplateGroup.BACKGROUND)
        if (settings.colorAdjustments != null) add(VideoTemplateGroup.COLOR)
        if (settings.effects != null) add(VideoTemplateGroup.EFFECTS)
        if (settings.audio != null) add(VideoTemplateGroup.AUDIO)
        if (settings.export != null) add(VideoTemplateGroup.EXPORT)
        if (settings.layout != null) add(VideoTemplateGroup.LAYOUT)
    }

    fun parsePauseSensitivity(name: String?): PauseSensitivity {
        if (name.isNullOrBlank()) return PauseSensitivity.BALANCED
        return PauseSensitivity.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: PauseSensitivity.BALANCED
    }

    /**
     * Extracts ONLY style settings from [job] and optional [clip].
     * Never copies cuts, transcript/words, caption text edits, hook text, flashes,
     * pause cuts, custom dictionary words, or manual text cards.
     */
    fun extractStyleSettings(
        job: Job,
        clip: Clip? = null,
        pauseSensitivityOverride: PauseSensitivity? = null
    ): VideoStyleSettings {
        val effectiveClip = clip
            ?: job.clips.find { it.id == job.activeClipId }
            ?: job.clips.firstOrNull()
        val jobSettings = job.settings
        val capSettings = jobSettings.captionSettings

        val effectiveTemplateId = effectiveClip?.captionStyleOverrides?.templateId
            ?: capSettings.templateId
        val baseOverrides = effectiveClip?.captionStyleOverrides
            ?: job.captionStyleOverrides
            ?: jobSettings.captionStyleOverrides
        val normalizedOverrides = baseOverrides.copy(templateId = effectiveTemplateId)
        val effectiveBehavior = effectiveClip?.captionBehavior ?: capSettings.behavior

        val captions = VideoCaptionStyleSettings(
            enabled = capSettings.enabled && jobSettings.captionsEnabled,
            captionStyle = jobSettings.captionStyle,
            templateId = effectiveTemplateId,
            overrides = normalizedOverrides,
            fontIdOverride = capSettings.fontIdOverride,
            syncMs = capSettings.syncMs,
            positionX = capSettings.positionX,
            positionY = capSettings.positionY,
            sizeScale = capSettings.sizeScale,
            censorProfanity = capSettings.censorProfanity,
            wordsPerCaption = capSettings.wordsPerCaption,
            safeZonesEnabled = capSettings.safeZonesEnabled,
            showPunctuation = capSettings.showPunctuation,
            removePunctuation = capSettings.removePunctuation,
            autoContrast = capSettings.autoContrast,
            emojisEnabled = capSettings.emojisEnabled,
            activeVariantId = capSettings.activeVariantId,
            templateVariants = capSettings.templateVariants,
            templateMotionEnabled = capSettings.templateMotionEnabled,
            templateMotionStrength = capSettings.templateMotionStrength,
            wordSpacing = capSettings.wordSpacing,
            wordSpacingPercent = capSettings.wordSpacingPercent,
            behavior = effectiveBehavior
        )

        val hook = effectiveClip?.hookTitle ?: HookTitle()
        val hookStyle = VideoHookStyleSettings(
            style = hook.style,
            durationMode = hook.durationMode,
            positionY = hook.positionY,
            positionX = hook.positionX,
            positionPreset = hook.positionPreset,
            fontId = hook.fontId,
            textColor = hook.textColor,
            textGradientEndColor = hook.textGradientEndColor,
            highlightColor = hook.highlightColor,
            sizeScale = hook.sizeScale,
            opacity = hook.opacity,
            boxEnabled = hook.boxEnabled,
            boxColor = hook.boxColor,
            boxGradientEndColor = hook.boxGradientEndColor,
            boxCornerRadiusDp = hook.boxCornerRadiusDp,
            durationSec = hook.durationSec,
            startSec = hook.startSec,
            entranceAnimation = hook.entranceAnimation,
            useCustomStyling = hook.useCustomStyling,
            rotationDeg = hook.rotationDeg
        )

        val effectiveLayout = if (job.layoutApplyToAllClips) {
            jobSettings.layout
        } else {
            effectiveClip?.layoutOverride ?: jobSettings.layout
        }

        val (savedLayout, extractedBg) = when (effectiveLayout) {
            is Layout.Canvas -> VideoLayoutStyleSettings(
                kind = SavedLayoutKind.CANVAS,
                layoutType = jobSettings.layoutType,
                window = effectiveLayout.window
            ) to effectiveLayout.background

            is Layout.Fit -> VideoLayoutStyleSettings(
                kind = SavedLayoutKind.FIT,
                layoutType = jobSettings.layoutType,
                window = effectiveLayout.resolvedWindow()
            ) to effectiveLayout.background

            is Layout.Fill -> VideoLayoutStyleSettings(
                kind = SavedLayoutKind.FILL,
                layoutType = jobSettings.layoutType,
                window = effectiveLayout.resolvedWindow()
            ) to Background.None

            is Layout.Split -> VideoLayoutStyleSettings(
                kind = SavedLayoutKind.SPLIT,
                layoutType = jobSettings.layoutType,
                window = VideoWindow(),
                split = effectiveLayout
            ) to Background.None
        }

        val effectiveColor = if (job.layoutApplyToAllClips) {
            jobSettings.colorAdjustments
        } else {
            effectiveClip?.colorOverride ?: jobSettings.colorAdjustments
        }

        val effectiveAudio = effectiveClip?.audioOverride ?: jobSettings.audioSettings
        val resolvedPauseSensitivity = pauseSensitivityOverride
            ?: parsePauseSensitivity(jobSettings.pauseSensitivity)

        val effects = VideoEffectsStyleSettings(
            textCardsEnabled = jobSettings.textCardsEnabled,
            textCardsPace = jobSettings.textCardsPace
        )

        val export = VideoExportStyleSettings(
            whisperModelQuality = capSettings.quality,
            transcriptionMode = capSettings.mode,
            allowMobileData = capSettings.allowMobileData,
            languageCode = capSettings.languageCode,
            aspect = jobSettings.aspect,
            resolution = jobSettings.resolution,
            quality = jobSettings.quality,
            sharpeningMode = jobSettings.sharpeningMode,
            sharpeningCustomPct = jobSettings.sharpeningCustomPct,
            encodingQuality = jobSettings.encodingQuality,
            useHevc = jobSettings.useHevc,
            performanceMode = jobSettings.performanceMode,
            basicFramingSafe = jobSettings.basicFramingSafe,
            preserveSourceAspect = jobSettings.preserveSourceAspect
        )

        return VideoStyleSettings(
            captions = captions,
            hookStyle = hookStyle,
            background = extractedBg,
            colorAdjustments = effectiveColor,
            effects = effects,
            audio = VideoAudioStyleSettings(
                audioSettings = effectiveAudio,
                pauseSensitivity = resolvedPauseSensitivity.name
            ),
            export = export,
            layout = savedLayout
        )
    }

    /**
     * Applies [template] to [job], copying ONLY groups present in [template.includedGroups]
     * and switched ON in [template.enabledGroups].
     *
     * Never alters clip-specific content: startMs/endMs, words, manualBreaks,
     * hasManualTranscriptEdits, hookTitle.text, hookTitle.enabled, hookFlashes,
     * pauseCuts, textCards items, customWords, or outputs.
     */
    fun applyVideoTemplate(
        job: Job,
        template: VideoTemplate,
        targetClipId: String? = null,
        applyToAllClips: Boolean = true,
        resolvedBackgroundOverride: Background? = null
    ): Job {
        val style = template.settings
        val activeGroups = availableGroups(style)
            .intersect(template.includedGroups)
            .intersect(template.enabledGroups)
        if (activeGroups.isEmpty()) return job

        var nextSettings = job.settings
        var nextJobOverrides = job.captionStyleOverrides
        var nextClips = job.clips

        val targetIds: Set<String> = if (applyToAllClips || targetClipId.isNullOrBlank()) {
            job.clips.map { it.id }.toSet()
        } else {
            setOf(targetClipId)
        }

        fun updateTargetClips(transform: (Clip) -> Clip) {
            nextClips = nextClips.map { clip ->
                if (clip.id in targetIds) {
                    transform(clip).copy(renderedSettingsHash = null)
                } else {
                    clip
                }
            }
        }

        // Captions
        if (VideoTemplateGroup.CAPTIONS in activeGroups && style.captions != null) {
            val c = style.captions
            val prevCap = nextSettings.captionSettings
            nextSettings = nextSettings.copy(
                captionsEnabled = c.enabled,
                captionStyle = c.captionStyle,
                captionStyleOverrides = c.overrides,
                captionSettings = prevCap.copy(
                    enabled = c.enabled,
                    templateId = c.templateId,
                    fontIdOverride = c.fontIdOverride,
                    syncMs = c.syncMs,
                    positionX = c.positionX,
                    positionY = c.positionY,
                    sizeScale = c.sizeScale,
                    censorProfanity = c.censorProfanity,
                    wordsPerCaption = c.wordsPerCaption,
                    safeZonesEnabled = c.safeZonesEnabled,
                    showPunctuation = c.showPunctuation,
                    removePunctuation = c.removePunctuation,
                    autoContrast = c.autoContrast,
                    emojisEnabled = c.emojisEnabled,
                    activeVariantId = c.activeVariantId,
                    templateVariants = c.templateVariants,
                    templateMotionEnabled = c.templateMotionEnabled,
                    templateMotionStrength = c.templateMotionStrength,
                    wordSpacing = c.wordSpacing,
                    wordSpacingPercent = c.wordSpacingPercent,
                    behavior = c.behavior
                )
            )
            if (applyToAllClips) {
                nextJobOverrides = c.overrides
            }
            updateTargetClips { clip ->
                clip.copy(
                    captionStyleOverrides = c.overrides,
                    captionBehavior = c.behavior
                )
            }
        }

        // Hook style (NEVER touch text or enabled!)
        if (VideoTemplateGroup.HOOK_STYLE in activeGroups && style.hookStyle != null) {
            val h = style.hookStyle
            updateTargetClips { clip ->
                clip.copy(
                    hookTitle = clip.hookTitle.copy(
                        style = h.style,
                        durationMode = h.durationMode,
                        positionY = h.positionY,
                        positionX = h.positionX,
                        positionPreset = h.positionPreset,
                        fontId = h.fontId,
                        textColor = h.textColor,
                        textGradientEndColor = h.textGradientEndColor,
                        highlightColor = h.highlightColor,
                        sizeScale = h.sizeScale,
                        opacity = h.opacity,
                        boxEnabled = h.boxEnabled,
                        boxColor = h.boxColor,
                        boxGradientEndColor = h.boxGradientEndColor,
                        boxCornerRadiusDp = h.boxCornerRadiusDp,
                        durationSec = h.durationSec,
                        startSec = h.startSec,
                        entranceAnimation = h.entranceAnimation,
                        useCustomStyling = h.useCustomStyling,
                        rotationDeg = h.rotationDeg
                    )
                )
            }
        }

        // Layout & Background (independent toggles!)
        val applyLayout = VideoTemplateGroup.LAYOUT in activeGroups && style.layout != null
        val applyBackground = VideoTemplateGroup.BACKGROUND in activeGroups && style.background != null
        if (applyLayout || applyBackground) {
            val resolvedBg = resolvedBackgroundOverride ?: style.background ?: Background.None
            if (applyToAllClips) {
                val merged = mergeLayout(
                    current = nextSettings.layout,
                    savedLayout = if (applyLayout) style.layout else null,
                    newBackground = if (applyBackground) resolvedBg else null
                )
                nextSettings = nextSettings.copy(
                    layout = merged,
                    layoutType = if (applyLayout) style.layout?.layoutType ?: nextSettings.layoutType else nextSettings.layoutType
                )
            }
            updateTargetClips { clip ->
                val baseClipLayout = clip.layoutOverride ?: nextSettings.layout
                val mergedClipLayout = mergeLayout(
                    current = baseClipLayout,
                    savedLayout = if (applyLayout) style.layout else null,
                    newBackground = if (applyBackground) resolvedBg else null
                )
                if (applyToAllClips && clip.layoutOverride == null) {
                    clip
                } else {
                    clip.copy(layoutOverride = mergedClipLayout)
                }
            }
        }

        // Color
        if (VideoTemplateGroup.COLOR in activeGroups && style.colorAdjustments != null) {
            val color = style.colorAdjustments
            if (applyToAllClips) {
                nextSettings = nextSettings.copy(colorAdjustments = color)
            }
            updateTargetClips { clip ->
                if (applyToAllClips) {
                    clip.copy(colorOverride = null)
                } else {
                    clip.copy(colorOverride = color)
                }
            }
        }

        // Effects (auto text card rules only; never clip.textCards or hookFlashes)
        if (VideoTemplateGroup.EFFECTS in activeGroups && style.effects != null) {
            val fx = style.effects
            nextSettings = nextSettings.copy(
                textCardsEnabled = fx.textCardsEnabled,
                textCardsPace = fx.textCardsPace
            )
        }

        // Audio + pause trimming sensitivity
        if (VideoTemplateGroup.AUDIO in activeGroups && style.audio != null) {
            val a = style.audio
            val resolvedSensitivity = parsePauseSensitivity(a.pauseSensitivity).name
            if (applyToAllClips) {
                nextSettings = nextSettings.copy(
                    audioSettings = a.audioSettings,
                    pauseSensitivity = resolvedSensitivity
                )
            } else {
                nextSettings = nextSettings.copy(pauseSensitivity = resolvedSensitivity)
            }
            updateTargetClips { clip ->
                if (applyToAllClips) {
                    clip.copy(audioOverride = null)
                } else {
                    clip.copy(audioOverride = a.audioSettings)
                }
            }
        }

        // Export (Whisper model, language, aspect, resolution, quality)
        if (VideoTemplateGroup.EXPORT in activeGroups && style.export != null) {
            val e = style.export
            nextSettings = nextSettings.copy(
                aspect = e.aspect,
                aspectRatio = e.aspect.shortLabel,
                resolution = e.resolution,
                quality = e.quality,
                sharpeningMode = e.sharpeningMode,
                sharpeningCustomPct = e.sharpeningCustomPct,
                encodingQuality = e.encodingQuality,
                useHevc = e.useHevc,
                performanceMode = e.performanceMode,
                basicFramingSafe = e.basicFramingSafe,
                preserveSourceAspect = e.preserveSourceAspect,
                captionSettings = nextSettings.captionSettings.copy(
                    quality = e.whisperModelQuality,
                    mode = e.transcriptionMode,
                    allowMobileData = e.allowMobileData,
                    languageCode = e.languageCode
                )
            )
        }

        return job.copy(
            settings = nextSettings,
            captionStyleOverrides = nextJobOverrides,
            clips = nextClips
        )
    }

    private fun mergeLayout(
        current: Layout,
        savedLayout: VideoLayoutStyleSettings?,
        newBackground: Background?
    ): Layout {
        val currentBg = when (current) {
            is Layout.Canvas -> current.background
            is Layout.Fit -> current.background
            is Layout.Fill -> Background.None
            is Layout.Split -> Background.None
        }
        val bg = newBackground ?: currentBg

        if (savedLayout != null) {
            return when (savedLayout.kind) {
                SavedLayoutKind.CANVAS -> Layout.Canvas(window = savedLayout.window, background = bg)
                SavedLayoutKind.FIT -> Layout.Fit(window = savedLayout.window, background = bg)
                SavedLayoutKind.FILL -> {
                    val w = savedLayout.window
                    if (newBackground != null && newBackground !is Background.None) {
                        Layout.Canvas(window = w, background = bg)
                    } else {
                        Layout.Fill(window = w, panX = w.panX, panY = w.panY, scale = w.scale)
                    }
                }
                SavedLayoutKind.SPLIT -> savedLayout.split ?: Layout.Split()
            }
        }

        // Background-only update: keep the clip's existing framing/window untouched.
        return when (current) {
            is Layout.Canvas -> current.copy(background = bg)
            is Layout.Fit -> current.copy(background = bg)
            is Layout.Fill -> {
                if (bg is Background.None) {
                    current
                } else {
                    Layout.Canvas(window = current.resolvedWindow(), background = bg)
                }
            }
            is Layout.Split -> current
        }
    }
}
