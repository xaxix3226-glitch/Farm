package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class AspectRatio(
    val width: Int,
    val height: Int,
    val label: String,
    val shortLabel: String = "${width}:${height}"
) {
    NINE_SIXTEEN(1080, 1920, "Vertical 9:16", "9:16"),
    FOUR_FIVE(1080, 1350, "Portrait 4:5", "4:5"),
    ONE_ONE(1080, 1080, "Square 1:1", "1:1"),
    SIXTEEN_NINE(1920, 1080, "Horizontal 16:9", "16:9");

    val ratio: Float
        get() = width.toFloat() / height.toFloat()

    val isPortraitOrSquare: Boolean
        get() = height >= width

    val isVerticalSplit: Boolean
        get() = height > width

    companion object {
        fun fromDimensions(width: Int, height: Int): AspectRatio {
            if (width <= 0 || height <= 0) return NINE_SIXTEEN
            val target = width.toFloat() / height.toFloat()
            return entries.minByOrNull { kotlin.math.abs(it.ratio - target) } ?: NINE_SIXTEEN
        }
    }
}

@Serializable
data class NormRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
}

@Serializable
data class VideoWindow(
    val heightPct: Float = 56f, // 30..100% of frame height (legacy Layout.Fit)
    val positionY: Float = 0.5f, // 0..1 (legacy Layout.Fit)
    val cropLeft: Float = 0.0f, // 0..0.4 of source
    val cropTop: Float = 0.0f, // 0..0.4
    val cropRight: Float = 0.0f, // 0..0.4
    val cropBottom: Float = 0.0f, // 0..0.4
    val cornerRadiusDp: Float = 0.0f, // 0..40 dp
    val panX: Float = 0.5f,
    val panY: Float = 0.5f,
    val scale: Float = 1.0f,
    val rotationDeg: Int = 0, // 0, 90, 180, 270 clockwise
    val flipHorizontal: Boolean = false
)

@Serializable
sealed class Background {
    @Serializable
    data object None : Background()
    @Serializable
    data class Blur(val strength: Float = 0.6f) : Background()
    @Serializable
    data class Color(val argb: Long = 0xFF16181D) : Background()
    @Serializable
    data class Gradient(val colorA: Long = 0xFF5BE49B, val colorB: Long = 0xFF0D0E11, val angleDeg: Float = 45f) : Background()
    @Serializable
    data class Image(val uriString: String, val imageId: String = "", val blur: Float = 0.0f) : Background()
}

@Serializable
sealed class FitBackground {
    @Serializable
    data object None : FitBackground()
    @Serializable
    data class Blur(val strength: Float = 0.6f) : FitBackground()
    @Serializable
    data class Solid(val color: Long = 0xFF16181D) : FitBackground()
    @Serializable
    data class Gradient(val startColor: Long = 0xFF5BE49B, val endColor: Long = 0xFF0D0E11, val angleDeg: Float = 45f) : FitBackground()
    @Serializable
    data class Image(val uriString: String, val blurStrength: Float = 0.0f) : FitBackground()

    fun toBackground(): Background = when (this) {
        is None -> Background.None
        is Blur -> Background.Blur(strength)
        is Solid -> Background.Color(color)
        is Gradient -> Background.Gradient(startColor, endColor, angleDeg)
        is Image -> Background.Image(uriString, blur = blurStrength)
    }

    companion object {
        fun fromBackground(bg: Background): FitBackground = when (bg) {
            is Background.None -> None
            is Background.Blur -> Blur(bg.strength)
            is Background.Color -> Solid(bg.argb)
            is Background.Gradient -> Gradient(bg.colorA, bg.colorB, bg.angleDeg)
            is Background.Image -> Image(bg.uriString, blurStrength = bg.blur)
        }
    }
}

@Serializable
sealed class Layout {
    @Serializable
    data class Canvas(
        val window: VideoWindow = VideoWindow(
            cornerRadiusDp = 0f,
            panX = 0.5f,
            panY = 0.5f,
            scale = 1.0f,
            rotationDeg = 0,
            flipHorizontal = false
        ),
        val background: Background = Background.None
    ) : Layout()

    @Serializable
    data class Fill(
        val window: VideoWindow = VideoWindow(heightPct = 100f, panX = 0.5f, panY = 0.5f, scale = 1.0f),
        val panX: Float = 0.5f,
        val panY: Float = 0.5f,
        val scale: Float = 1.0f
    ) : Layout() {
        fun resolvedWindow(): VideoWindow {
            return window.copy(
                heightPct = 100f,
                panX = if (window.panX != 0.5f) window.panX else panX,
                panY = if (window.panY != 0.5f) window.panY else panY,
                scale = if (window.scale != 1.0f) window.scale else scale
            )
        }
    }

    @Serializable
    data class Fit(
        val window: VideoWindow = VideoWindow(heightPct = 56f, positionY = 0.5f),
        val background: Background = Background.Blur(0.6f),
        // For backwards compatibility and migration of old Fit settings
        val foregroundScale: Float = 1.0f,
        val offsetY: Float = 0.0f,
        val videoHeightFraction: Float = 0.56f,
        val videoPositionFraction: Float = 0.5f,
        val cropEdges: NormRect = NormRect(0f, 0f, 1f, 1f)
    ) : Layout() {
        fun resolvedWindow(): VideoWindow {
            return if (window.heightPct == 56f && window.positionY == 0.5f && window.scale == 1.0f &&
                (videoHeightFraction != 0.56f || videoPositionFraction != 0.5f || foregroundScale != 1.0f || cropEdges != NormRect(0f, 0f, 1f, 1f))
            ) {
                window.copy(
                    heightPct = videoHeightFraction * 100f,
                    positionY = videoPositionFraction,
                    scale = foregroundScale,
                    cropLeft = cropEdges.left.coerceIn(0f, 0.4f),
                    cropTop = cropEdges.top.coerceIn(0f, 0.4f),
                    cropRight = (1f - cropEdges.right).coerceIn(0f, 0.4f),
                    cropBottom = (1f - cropEdges.bottom).coerceIn(0f, 0.4f)
                )
            } else {
                window
            }
        }
    }

    @Serializable
    data class Split(
        val ratio: Float = 0.5f, // 0.3 .. 0.7
        val regionA: NormRect = NormRect(0.05f, 0.1f, 0.45f, 0.9f),
        val regionB: NormRect = NormRect(0.55f, 0.1f, 0.95f, 0.9f),
        val dividerPx: Int = 2, // 0 .. 8
        val dividerColor: Long = 0xFF232730
    ) : Layout()
}

fun Layout.toCanvasLayout(
    srcW: Int = 0,
    srcH: Int = 0,
    dstW: Int = 0,
    dstH: Int = 0
): Layout.Canvas = when (this) {
    is Layout.Canvas -> this
    is Layout.Fit -> {
        val w = resolvedWindow()
        Layout.Canvas(
            window = w.copy(
                scale = (if (w.scale.isFinite()) w.scale else 1f).coerceAtLeast(1f),
                cornerRadiusDp = w.cornerRadiusDp.coerceIn(0f, 40f)
            ),
            background = background
        )
    }
    is Layout.Fill -> {
        val w = resolvedWindow()
        val fillScale = if (srcW > 0 && srcH > 0 && dstW > 0 && dstH > 0) {
            val baseCover = com.example.util.computeCanvasPlacement(
                window = VideoWindow(scale = 1f, panX = 0.5f, panY = 0.5f),
                srcW = srcW,
                srcH = srcH,
                dstW = dstW,
                dstH = dstH
            ).coverScale
            (if (w.scale.isFinite()) w.scale else 1f).coerceAtLeast(1f) * baseCover
        } else {
            (if (w.scale.isFinite()) w.scale else 1f).coerceAtLeast(1f)
        }
        Layout.Canvas(
            window = VideoWindow(
                panX = if (w.panX.isFinite()) w.panX else 0.5f,
                panY = if (w.panY.isFinite()) w.panY else 0.5f,
                scale = fillScale,
                cornerRadiusDp = 0f
            ),
            background = Background.None
        )
    }
    is Layout.Split -> Layout.Canvas()
}

@Serializable
data class Recipe(
    val id: String = java.util.UUID.randomUUID().toString(),
    val name: String,
    val videoWindow: VideoWindow = VideoWindow(),
    val background: Background = Background.None,
    val audioSettings: AudioSettings = AudioSettings(),
    val sharpeningMode: SharpeningMode = SharpeningMode.AUTO,
    val sharpeningCustomPct: Float = 100f,
    val encodingQuality: EncodingQualityPreset = EncodingQualityPreset.HIGH,
    val useHevc: Boolean = false,
    val aspect: AspectRatio? = null,
    val resolution: String? = null,
    val captionsEnabled: Boolean? = null,
    val captionQuality: String? = null,
    val captionTemplateId: String? = null,
    val textCardsEnabled: Boolean? = null,
    val textCardsPace: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
enum class ClipStatus {
    DRAFT,
    PREPARING,
    RENDERING,
    DONE,
    FAILED
}

@Serializable
data class ExportDiagnosticSample(
    val frameIndex: Long,
    val inputW: Int,
    val inputH: Int,
    val outputW: Int,
    val outputH: Int,
    val layoutType: String,
    val layoutMode: String,
    val uMode: Int,
    val uSrcRect: String,
    val uFgDstRect: String,
    val uBgSrcRect: String,
    val sharpenStrength: Float,
    val scalerQuality: String,
    val presentationTimeUs: Long
)

@Serializable
data class ExportDetails(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val pictureWidth: Int,
    val pictureHeight: Int,
    val blackBarsDetected: Boolean = false,
    val outputWidth: Int,
    val outputHeight: Int,
    val layoutMode: String,
    val effectiveUpscaleFactor: Float,
    val scalerUsed: String,
    val sharpeningStrength: Float,
    val sharpeningModeLabel: String = "",
    val encoderName: String,
    val mimeType: String,
    val targetBitrateBps: Int,
    val frameRate: Float,
    val renderPath: String = "LayoutGlEffect",
    val fallbackNotice: String? = null,
    val diagnosticSamples: List<ExportDiagnosticSample> = emptyList()
)

@Serializable
data class RenderedOutput(
    val label: String,
    val uriString: String,
    val filePath: String? = null,
    val savedLocation: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val exportDetails: ExportDetails? = null,
    val fileDeleted: Boolean = false
)

@Serializable
enum class AnimationSpeed(val label: String, val multiplier: Float) {
    FAST("Fast", 0.6f),
    NORMAL("Normal", 1.0f),
    SLOW("Slow", 1.5f)
}

@Serializable
enum class EntryAnimation {
    NONE,
    POP_IN,
    BOUNCE,
    SHAKE,
    FADE,
    SLIDE_UP,
    ZOOM_IN
}

@Serializable
data class WordStyle(
    val textColor: Long? = null,
    val scale: Float? = null,
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val allCaps: Boolean? = null,
    val entryAnimation: EntryAnimation? = null,
    val animationSpeed: AnimationSpeed? = null,
    val fontId: String? = null,
    val isKey: Boolean? = null
)

@Serializable
data class Word(
    val text: String,
    val startMs: Long, // relative to clip start
    val endMs: Long,
    val style: WordStyle? = null,
    val outsideClip: Boolean = false,
    val censorOverride: Boolean? = null,
    val emoji: String? = null,
    val isSuggestedHighlight: Boolean = false,
    val isSuggestedEmoji: Boolean = false
)

@Serializable
data class ManualBreaks(
    val forcedBreaks: Set<Int> = emptySet(),
    val forcedJoins: Set<Int> = emptySet()
)

@Serializable
enum class TextCardStyle {
    RED,
    BLACK,
    BRAND
}

@Serializable
data class TextCard(
    val id: String,
    val startMs: Long, // relative to clip start
    val durationMs: Long,
    val text: String,
    val style: TextCardStyle = TextCardStyle.RED,
    val enabled: Boolean = true,
    val auto: Boolean = true
)

@Serializable
data class PauseCutEdit(
    val id: String = "",
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

@Serializable
data class Clip(
    val id: String,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val words: List<Word> = emptyList(),
    val manualBreaks: ManualBreaks = ManualBreaks(),
    val sourceHash: String? = null,
    val transcriptHash: String? = null,
    val planHash: String? = null,
    val renderHash: String? = null,
    val outdated: Boolean = false,
    val layoutOverride: Layout? = null,
    val textCards: List<TextCard> = emptyList(),
    val status: ClipStatus = ClipStatus.DRAFT,
    val failureReason: String? = null,
    val outputs: List<RenderedOutput> = emptyList(),
    val renderedSettingsHash: String? = null,
    val lastRenderedSnapshotJson: String? = null,
    val captionStyleOverrides: CaptionStyleOverrides? = null,
    val audioOverride: AudioSettings? = null,
    val hookTitle: HookTitle = HookTitle(),
    val snapStartDismissed: Boolean = false,
    val snapEndDismissed: Boolean = false,
    val hasManualTranscriptEdits: Boolean = false,
    val detectedLanguageCode: String? = null,
    val detectedLanguageConfidence: Float? = null,
    val geminiAnalysis: GeminiClipAnalysis = GeminiClipAnalysis(),
    val colorOverride: ColorAdjustments? = null,
    val pauseCuts: List<PauseCutEdit> = emptyList(),
    val captionBehavior: CaptionBehaviorSettings? = null,
    val hookFlashes: List<HookFlash> = emptyList(),
    val shotPlan: ShotFramingPlan? = null
)

@Serializable
data class Job(
    val id: String = java.util.UUID.randomUUID().toString(),
    val name: String = "",
    val lastEditedAt: Long = System.currentTimeMillis(),
    val sourceUri: String = "",
    val sourceName: String = "",
    val sourceDurationMs: Long = 0L,
    val sourceWidth: Int = 1920,
    val sourceHeight: Int = 1080,
    val sourceFrameRate: Float = 30f,
    val sourceBitrateBps: Long = 0L,
    val sourceRotationDeg: Int = 0,
    val clips: List<Clip> = emptyList(),
    val settings: JobSettings = JobSettings(),
    val currentStepId: String = WizardStep.IMPORT.id,
    val activeClipId: String = "",
    val studioApplyToAllClips: Boolean = true,
    val layoutApplyToAllClips: Boolean = true,
    val captionStyleOverrides: CaptionStyleOverrides? = null,
    val userSavedTemplates: List<UserSavedTemplate> = emptyList(),
    val userSavedTemplatesJson: List<String> = emptyList(),
    val recipes: List<Recipe> = emptyList(),
    val sourceFindClipsJobId: String? = null,
    val sourceFindClipsMomentId: String? = null,
    val isBatch: Boolean = false
)

fun computeClipSettingsHash(clip: Clip, settings: JobSettings): String {
    val wordSummary = clip.words.filter { !it.outsideClip }.joinToString(";") {
        "${it.text}:${it.startMs}:${it.endMs}:${it.censorOverride}:${it.emoji}:${it.style?.textColor}:${it.style?.scale}:${it.style?.bold}:${it.style?.italic}:${it.style?.allCaps}:${it.style?.entryAnimation}:${it.style?.animationSpeed}:${it.style?.fontId}:${it.style?.isKey}"
    }
    val cardsSummary = clip.textCards.joinToString(";") {
        "${it.id}:${it.startMs}:${it.durationMs}:${it.text}:${it.style}:${it.enabled}"
    }
    val breaksSummary = "${clip.manualBreaks.forcedBreaks.sorted().joinToString(",")}|${clip.manualBreaks.forcedJoins.sorted().joinToString(",")}"
    val layoutSummary = "${clip.layoutOverride ?: settings.layout}"
    val colorSummary = "${clip.colorOverride ?: settings.colorAdjustments}"
    val effectiveAudio = clip.audioOverride ?: settings.audioSettings
    val audioSummary = effectiveAudio.resolvedSummary()
    val hook = clip.hookTitle
    val flashesSummary = clip.hookFlashes.joinToString(",") { "${it.id}:${it.startSec}:${it.colorArgb}:${it.intensity}:${it.durationSec}" }
    val hookSummary = "${hook.enabled}:${hook.text}:${hook.style}:${hook.durationMode}:${hook.durationSec}:${hook.startSec}:${hook.positionX}:${hook.positionY}:${hook.positionPreset}:${hook.fontId}:${hook.textColor}:${hook.textGradientEndColor}:${hook.highlightColor}:${hook.sizeScale}:${hook.opacity}:${hook.boxEnabled}:${hook.boxColor}:${hook.boxGradientEndColor}:${hook.boxCornerRadiusDp}:${hook.entranceAnimation}:${hook.useCustomStyling}:${hook.rotationDeg}:${effectiveAudio.effectiveVideoFadeInSec}:${effectiveAudio.effectiveVideoFadeOutSec}:$flashesSummary"
    val resolvedTemplateId = clip.captionStyleOverrides?.templateId ?: settings.captionSettings.templateId
    val resolvedBehavior = settings.captionSettings.resolveBehavior(
        overrides = clip.captionStyleOverrides ?: settings.captionStyleOverrides,
        clipBehavior = clip.captionBehavior
    )
    val captionSummary = "${settings.captionSettings.enabled}:${settings.captionSettings.emojisEnabled}:$resolvedTemplateId:${settings.captionSettings.activeVariantId}:${settings.captionSettings.fontIdOverride}:${settings.captionSettings.syncMs}:${settings.captionSettings.sizeScale}:${settings.captionSettings.positionX}:${settings.captionSettings.positionY}:${settings.captionSettings.censorProfanity}:${settings.captionSettings.wordsPerCaption}:${settings.captionSettings.languageCode}:${settings.captionSettings.showPunctuation}:${settings.captionSettings.removePunctuation}:${settings.captionSettings.autoContrast}:$breaksSummary:${clip.captionStyleOverrides ?: settings.captionStyleOverrides}:${settings.captionSettings.templateVariants[resolvedTemplateId]}:$resolvedBehavior"
    val encodingSummary = "${settings.sharpeningMode}:${settings.sharpeningCustomPct}:${settings.encodingQuality}:${settings.useHevc}:${settings.performanceMode}:${settings.basicFramingSafe}"
    val pauseCutsSummary = clip.pauseCuts.joinToString(",") { "${it.startMs}:${it.endMs}" }
    val shotPlanSummary = clip.shotPlan?.shots?.joinToString(";") { shot ->
        val mps = shot.movePoints.joinToString(",") { "${it.timeMs}:${it.centerX}:${it.centerY}" }
        val sp = shot.split?.let { "${it.mode}:${it.halfA}:${it.halfB}:${it.swapped}:${it.secondSourceMode}:${it.secondStartMs}:${it.dividerPx}" }.orEmpty()
        "${shot.id}:${shot.startMs}-${shot.endMs}:${shot.crop.centerX}:${shot.crop.centerY}:${shot.crop.zoom}:[$mps]:[$sp]"
    }.orEmpty()
    val base = "${clip.startMs}-${clip.endMs}-$layoutSummary-$colorSummary-$captionSummary-$audioSummary-$hookSummary-$encodingSummary-$pauseCutsSummary-$shotPlanSummary-${settings.aspect}-${settings.resolution}-${settings.textCardsEnabled}-${settings.textCardsPace}-$wordSummary-$cardsSummary"
    return base.hashCode().toString()
}

fun Clip.isUpToDate(settings: JobSettings): Boolean {
    return outputs.isNotEmpty() && status == ClipStatus.DONE && renderedSettingsHash == computeClipSettingsHash(this, settings)
}

@Serializable
enum class CaptionGroupMode {
    FEW_WORDS,
    SINGLE_WORD,
    PHRASE
}

@Serializable
enum class DisplayMode {
    ONE_WORD,
    FEW_WORDS,
    FULL_LINE,
    TYPEWRITER,
    PHRASE_REVEAL
}

@Serializable
enum class ActiveWordMode {
    NONE,
    COLOR,
    BOX,
    UNDERLINE,
    SCALE
}

@Serializable
enum class GroupEntryAnimation {
    NONE,
    FADE,
    SOFT_POP,
    SLIDE_UP,
    BOUNCE,
    WIPE
}

@Serializable
enum class ExitAnimation {
    NONE,
    FADE
}

@Serializable
enum class WordRevealMode {
    ALL_AT_ONCE,
    WORD_BY_WORD
}

@Serializable
enum class WordEntryAnimation(val durationMs: Long) {
    NONE(0L),
    FADE(100L),
    POP(140L),
    SLIDE_UP(120L),
    BOUNCE(200L),
    WIPE(120L)
}

@Serializable
enum class BackgroundMode(val label: String) {
    NONE("None"),
    BOX_FULL_LINE("Box"),
    ROUNDED_BOX("Rounded"),
    PER_WORD_BOX("Per-word")
}

@Serializable
data class CaptionBox(
    val color: Long,
    val cornerRadius: Float = 0.012f,
    val paddingHorizontal: Float = 0.024f,
    val paddingVertical: Float = 0.008f,
    val mode: BackgroundMode = BackgroundMode.ROUNDED_BOX,
    val opacity: Float = 0.85f
)

@Serializable
data class ShadowOverride(
    val color: Long? = 0xFF000000,
    val opacity: Float? = 0.8f,
    val blur: Float? = 0.005f,
    val dx: Float? = 0f,
    val dy: Float? = 0.003f
)

@Serializable
data class BoxOverride(
    val enabled: Boolean? = true,
    val mode: BackgroundMode? = null,
    val color: Long? = 0xFF16181D,
    val opacity: Float? = 0.85f,
    val cornerRadius: Float? = 0.012f,
    val padding: Float? = 0.02f
)

@Serializable
enum class HighlightTransitionMode(val label: String) {
    INSTANT("Instant"),
    SMOOTH("Smooth"),
    SLIDE("Slide"),
    DRAW("Draw")
}

@Serializable
data class CaptionStyleOverrides(
    val templateId: String? = null,
    val fontId: String? = null,
    val fontWeight: Int? = null,
    val italic: Boolean? = null,
    val sizeScale: Float? = null,
    val textCase: String? = null, // "TEMPLATE", "UPPER", "ORIGINAL", "LOWER", "TITLE"
    val letterSpacing: Float? = null, // in em (-0.05 .. +0.30)
    val wordSpacing: Float? = null, // -0.10 .. +0.60 em (default 0f)
    val lineSpacing: Float? = null, // in multiplier (1.0 .. 2.0)
    val curveAmount: Float? = null, // -100 .. +100
    val textColor: Long? = null,
    val textGradientTop: Long? = null,
    val textGradientBottom: Long? = null,
    val textOpacity: Float? = null,
    val highlightColor: Long? = null,
    val highlightGradientTop: Long? = null,
    val highlightGradientBottom: Long? = null,
    val highlightTransition: HighlightTransitionMode? = null,
    val activeWordStyle: ActiveWordMode? = null, // NONE | COLOR | BOX | UNDERLINE | SCALE
    val emphasisColor: Long? = null,
    val outlineColor: Long? = null,
    val outlineWidth: Float? = null,
    val outlineOpacity: Float? = null,
    val outlineOnly: Boolean? = null,
    val shadow: ShadowOverride? = null,
    val box: BoxOverride? = null,
    val bubbleId: String? = null,
    val edgeSoftness: Float? = null, // 0..100 Gaussian blur on caption layer
    val glowEnabled: Boolean? = null,
    val glowColor: Long? = null,
    val glowStrength: Float? = null, // 0..100
    val glowLinkedToText: Boolean? = null,
    val underlineLinkedToText: Boolean? = null,
    val haloColor: Long? = null,
    val stylePresetId: String? = null,
    val lookEffectId: String? = null,
    val lookEffectStrength: Float? = null, // 0..100
    val lookEffectEdited: Boolean? = null,
    val motionEffectId: String? = null,
    val motionIntensity: Float? = null, // 0..100 (default 70)
    val entryAnimation: GroupEntryAnimation? = null,
    val exitAnimation: ExitAnimation? = null,
    val wordReveal: WordRevealMode? = null,
    val wordEntry: WordEntryAnimation? = null,
    val animationSpeed: AnimationSpeed? = null,
    val maxWordsPerGroup: Int? = null, // 2 to 6
    val positionX: Float? = null,
    val positionY: Float? = null,
    val syncMs: Long? = null,
    val showPunctuation: Boolean? = null,
    val removePunctuation: Boolean? = null,
    val autoContrast: Boolean? = null,
    val wordSpacingPercent: Int? = null,
    val templateMotionEnabled: Boolean? = null,
    val templateMotionStrength: Float? = null
)

@Serializable
data class TemplateVariantPair(
    val activeVariant: String = "A",
    val variantA: CaptionStyleOverrides = CaptionStyleOverrides(),
    val variantB: CaptionStyleOverrides = CaptionStyleOverrides()
)

@Serializable
data class UserSavedTemplate(
    val id: String,
    val name: String,
    val baseTemplateId: String,
    val overrides: CaptionStyleOverrides,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
enum class TranscriptionMode(val label: String) {
    ONLINE_CLOUD("Online (Mobile data & Wi-Fi)"),
    ON_DEVICE_WHISPER("On-device (Offline)")
}

@Serializable
data class CaptionBehaviorSettings(
    // Word grouping
    val groupMode: CaptionGroupMode = CaptionGroupMode.FEW_WORDS,
    val wordsPerCaption: Int = 3,
    val minWords: Int = 2,
    val maxWords: Int = 4,
    val maxLines: Int = 2,
    val pauseSplitMs: Long = 300L,
    val allowOneWordPhrase: Boolean = false,
    val removePunctuation: Boolean = true,
    val stripAllPunctuationExceptApostrophes: Boolean = false,
    // Timing
    val syncMs: Long = 0L,
    val groupLeadInMs: Long = -60L,
    val exitHoldMs: Long = 700L,
    val exitFadeMs: Long = 0L,
    val singleWordFadePauseThresholdMs: Long? = null,
    val singleWordFadeDelayMs: Long = 0L,
    val minWordDisplayMs: Long = 150L,
    val minGroupGapMs: Long = 40L,
    // Position
    val positionX: Float = 0.5f,
    val positionY: Float = 0.62f,
    // Line breaks
    val maxWidthFraction: Float = 0.84f,
    val maxCharsPerLine: Int? = null,
    val preferBalancedTwoLinesForThreePlusWords: Boolean = false,
    val lineSpacing: Float = 1.18f,
    // Animation timing
    val groupEntry: GroupEntryAnimation = GroupEntryAnimation.NONE,
    val entryMs: Long = 140L,
    val exitAnimation: ExitAnimation = ExitAnimation.NONE,
    val exitMs: Long = 100L,
    val wordReveal: WordRevealMode = WordRevealMode.ALL_AT_ONCE,
    val wordEntry: WordEntryAnimation = WordEntryAnimation.NONE,
    val animationSpeed: AnimationSpeed = AnimationSpeed.NORMAL,
    val highlightTransition: HighlightTransitionMode = HighlightTransitionMode.INSTANT,
    val motionEffectId: String? = null,
    val motionIntensity: Float = 70f,
    val templateMotionEnabled: Boolean = true,
    val templateMotionStrength: Float = 100f
)

@Serializable
data class CaptionLookSettings(
    val templateId: String = "creator_clean",
    val stylePresetId: String? = null,
    val lookEffectId: String? = null,
    val lookEffectStrength: Float? = null,
    val lookEffectEdited: Boolean? = null,
    val bubbleId: String? = null,
    val fontId: String? = null,
    val fontWeight: Int? = null,
    val italic: Boolean? = null,
    val sizeScale: Float = 1.0f,
    val textCase: String? = null,
    val letterSpacing: Float? = null,
    val wordSpacing: Float? = null,
    val wordSpacingPercent: Int? = null,
    val curveAmount: Float? = null,
    val textColor: Long? = null,
    val textGradientTop: Long? = null,
    val textGradientBottom: Long? = null,
    val textOpacity: Float? = null,
    val highlightColor: Long? = null,
    val highlightGradientTop: Long? = null,
    val highlightGradientBottom: Long? = null,
    val activeWordStyle: ActiveWordMode? = null,
    val emphasisColor: Long? = null,
    val outlineColor: Long? = null,
    val outlineWidth: Float? = null,
    val outlineOpacity: Float? = null,
    val outlineOnly: Boolean? = null,
    val shadow: ShadowOverride? = null,
    val box: BoxOverride? = null,
    val edgeSoftness: Float? = null,
    val glowEnabled: Boolean? = null,
    val glowColor: Long? = null,
    val glowStrength: Float? = null,
    val glowLinkedToText: Boolean? = null,
    val underlineLinkedToText: Boolean? = null,
    val haloColor: Long? = null,
    val autoContrast: Boolean = false
) {
    fun toStyleOverrides(base: CaptionStyleOverrides = CaptionStyleOverrides()): CaptionStyleOverrides {
        return base.copy(
            templateId = templateId,
            stylePresetId = stylePresetId,
            lookEffectId = lookEffectId,
            lookEffectStrength = lookEffectStrength,
            lookEffectEdited = lookEffectEdited,
            bubbleId = bubbleId,
            fontId = fontId,
            fontWeight = fontWeight,
            italic = italic,
            sizeScale = sizeScale,
            textCase = textCase,
            letterSpacing = letterSpacing,
            wordSpacing = wordSpacing,
            wordSpacingPercent = wordSpacingPercent,
            curveAmount = curveAmount,
            textColor = textColor,
            textGradientTop = textGradientTop,
            textGradientBottom = textGradientBottom,
            textOpacity = textOpacity,
            highlightColor = highlightColor,
            highlightGradientTop = highlightGradientTop,
            highlightGradientBottom = highlightGradientBottom,
            activeWordStyle = activeWordStyle,
            emphasisColor = emphasisColor,
            outlineColor = outlineColor,
            outlineWidth = outlineWidth,
            outlineOpacity = outlineOpacity,
            outlineOnly = outlineOnly,
            shadow = shadow,
            box = box,
            edgeSoftness = edgeSoftness,
            glowEnabled = glowEnabled,
            glowColor = glowColor,
            glowStrength = glowStrength,
            glowLinkedToText = glowLinkedToText,
            underlineLinkedToText = underlineLinkedToText,
            haloColor = haloColor,
            autoContrast = autoContrast
        )
    }

    companion object {
        fun from(
            template: CaptionTemplate,
            overrides: CaptionStyleOverrides?,
            settings: CaptionSettings
        ): CaptionLookSettings {
            return CaptionLookSettings(
                templateId = overrides?.templateId ?: settings.templateId,
                stylePresetId = overrides?.stylePresetId,
                lookEffectId = overrides?.lookEffectId,
                lookEffectStrength = overrides?.lookEffectStrength,
                lookEffectEdited = overrides?.lookEffectEdited,
                bubbleId = overrides?.bubbleId,
                fontId = overrides?.fontId ?: settings.fontIdOverride,
                fontWeight = overrides?.fontWeight,
                italic = overrides?.italic,
                sizeScale = overrides?.sizeScale ?: settings.sizeScale,
                textCase = overrides?.textCase,
                letterSpacing = overrides?.letterSpacing,
                wordSpacing = overrides?.wordSpacing ?: settings.wordSpacing,
                wordSpacingPercent = overrides?.wordSpacingPercent ?: settings.wordSpacingPercent,
                curveAmount = overrides?.curveAmount,
                textColor = overrides?.textColor ?: template.textColor,
                textGradientTop = overrides?.textGradientTop ?: template.gradientTopColor,
                textGradientBottom = overrides?.textGradientBottom ?: template.gradientBottomColor,
                textOpacity = overrides?.textOpacity,
                highlightColor = overrides?.highlightColor ?: template.highlightColor,
                highlightGradientTop = overrides?.highlightGradientTop,
                highlightGradientBottom = overrides?.highlightGradientBottom,
                activeWordStyle = overrides?.activeWordStyle ?: template.activeWord,
                emphasisColor = overrides?.emphasisColor,
                outlineColor = overrides?.outlineColor ?: template.outlineColor,
                outlineWidth = overrides?.outlineWidth ?: template.outlineWidth,
                outlineOpacity = overrides?.outlineOpacity,
                outlineOnly = overrides?.outlineOnly,
                shadow = overrides?.shadow,
                box = overrides?.box,
                edgeSoftness = overrides?.edgeSoftness ?: template.defaultEdgeSoftness,
                glowEnabled = overrides?.glowEnabled ?: template.defaultGlowEnabled,
                glowColor = overrides?.glowColor ?: template.defaultGlowColor,
                glowStrength = overrides?.glowStrength ?: template.defaultGlowStrength,
                glowLinkedToText = overrides?.glowLinkedToText,
                underlineLinkedToText = overrides?.underlineLinkedToText,
                haloColor = overrides?.haloColor,
                autoContrast = overrides?.autoContrast ?: settings.autoContrast
            )
        }
    }
}

@Serializable
data class CaptionSettings(
    val enabled: Boolean = true,
    val templateId: String = "creator_clean",
    val fontIdOverride: String? = null,
    val syncMs: Long = 0L, // -300 .. +300 ms global sync
    val displayModeOverride: DisplayMode? = null, // Kept for schema migration
    val positionX: Float = 0.5f, // 0.0 .. 1.0 fraction
    val positionY: Float = 0.62f, // 0.0 .. 1.0 fraction (default ~62% chest height inside safe area)
    val sizeScale: Float = 1.0f, // 0.5 .. 2.0
    val quality: String = "fast", // "fast", "accurate", "best"
    val mode: TranscriptionMode = TranscriptionMode.ONLINE_CLOUD,
    val allowMobileData: Boolean = true,
    val languageCode: String = "auto",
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
) {
    fun resolveBehavior(
        overrides: CaptionStyleOverrides? = null,
        clipBehavior: CaptionBehaviorSettings? = null
    ): CaptionBehaviorSettings {
        val base = clipBehavior ?: behavior
        val defaultBehavior = CaptionBehaviorSettings()

        val effSyncMs = overrides?.syncMs
            ?: if (clipBehavior != null) clipBehavior.syncMs
            else if (base.syncMs != defaultBehavior.syncMs) base.syncMs else syncMs
        val effPosX = overrides?.positionX
            ?: if (clipBehavior != null) clipBehavior.positionX
            else if (base.positionX != defaultBehavior.positionX) base.positionX else positionX
        val effPosY = overrides?.positionY
            ?: if (clipBehavior != null) clipBehavior.positionY
            else if (base.positionY != defaultBehavior.positionY) base.positionY else positionY
        val effWordsPerCaption = overrides?.maxWordsPerGroup
            ?: if (clipBehavior != null) clipBehavior.wordsPerCaption
            else if (base.wordsPerCaption != defaultBehavior.wordsPerCaption) base.wordsPerCaption else wordsPerCaption
        val effRemovePunctuation = overrides?.removePunctuation
            ?: overrides?.showPunctuation?.let { !it }
            ?: if (clipBehavior != null) {
                clipBehavior.removePunctuation
            } else {
                removePunctuation
                    ?: showPunctuation?.let { !it }
                    ?: base.removePunctuation
            }
        val effGroupMode = when {
            base.groupMode != defaultBehavior.groupMode -> base.groupMode
            effWordsPerCaption == 1 -> CaptionGroupMode.SINGLE_WORD
            displayModeOverride == DisplayMode.ONE_WORD && clipBehavior == null -> CaptionGroupMode.SINGLE_WORD
            else -> base.groupMode
        }
        val effMaxWords = if (effWordsPerCaption != base.maxWords && effGroupMode == CaptionGroupMode.FEW_WORDS) {
            effWordsPerCaption.coerceIn(1, 6)
        } else {
            base.maxWords
        }
        val effTemplateMotionEnabled = overrides?.templateMotionEnabled
            ?: if (clipBehavior != null) clipBehavior.templateMotionEnabled else (templateMotionEnabled ?: base.templateMotionEnabled)
        val effTemplateMotionStrength = overrides?.templateMotionStrength
            ?: if (clipBehavior != null) clipBehavior.templateMotionStrength else (templateMotionStrength ?: base.templateMotionStrength)

        return base.copy(
            groupMode = effGroupMode,
            wordsPerCaption = effWordsPerCaption.coerceIn(1, 6),
            maxWords = effMaxWords,
            removePunctuation = effRemovePunctuation,
            syncMs = effSyncMs,
            positionX = effPosX,
            positionY = effPosY,
            lineSpacing = overrides?.lineSpacing ?: base.lineSpacing,
            groupEntry = overrides?.entryAnimation ?: base.groupEntry,
            exitAnimation = overrides?.exitAnimation ?: base.exitAnimation,
            wordReveal = overrides?.wordReveal ?: base.wordReveal,
            wordEntry = overrides?.wordEntry ?: base.wordEntry,
            animationSpeed = overrides?.animationSpeed ?: base.animationSpeed,
            highlightTransition = overrides?.highlightTransition ?: base.highlightTransition,
            motionEffectId = overrides?.motionEffectId ?: base.motionEffectId,
            motionIntensity = overrides?.motionIntensity ?: base.motionIntensity,
            templateMotionEnabled = effTemplateMotionEnabled,
            templateMotionStrength = effTemplateMotionStrength
        )
    }

    fun isRemovePunctuationEnabled(
        overrides: CaptionStyleOverrides?,
        templateDefaultShowPunct: Boolean = false
    ): Boolean {
        return resolveBehavior(overrides = overrides).removePunctuation
    }
}

@Serializable
data class CaptionTemplate(
    val id: String,
    val name: String,
    val fontRef: String,
    val fontSize: Float = 0.044f, // Relative to standard 9:16 reference height (frameW * 16/9)
    val allCaps: Boolean = false,
    val lowercaseOnly: Boolean = false,
    val textColor: Long = 0xFFFFFFFF,
    val inactiveTextOpacity: Float = 1.0f,
    val highlightColor: Long = 0xFF5BE49B,
    val outlineColor: Long = 0xFF000000,
    val outlineWidth: Float = 0.004f,
    val outlineRatioOfFontSize: Float? = null, // When set (e.g. 0.14f), stroke = fontSize * ratio * 2
    val shadow: Boolean = true,
    val shadowSoft: Boolean = true,
    val shadowBlurRatio: Float = 0.005f,
    val shadowDxRatio: Float = 0f,
    val shadowDyRatio: Float = 0.003f,
    val shadowOpacity: Float = 0.8f,
    val box: CaptionBox? = null,
    val activeWord: ActiveWordMode = ActiveWordMode.COLOR,
    val groupEntry: GroupEntryAnimation = GroupEntryAnimation.NONE,
    val entryMs: Long = 140L,
    val exitMs: Long = 100L,
    val maxWords: Int = 4,
    val maxLines: Int = 2,
    val groupMode: CaptionGroupMode = CaptionGroupMode.FEW_WORDS,
    val wordReveal: WordRevealMode = WordRevealMode.ALL_AT_ONCE,
    val wordEntry: WordEntryAnimation = WordEntryAnimation.NONE,
    val defaultPositionY: Float? = null,
    val defaultShowPunctuation: Boolean = false,
    val displayMode: DisplayMode = DisplayMode.FEW_WORDS, // Kept for schema migration
    val entryAnimation: EntryAnimation = EntryAnimation.NONE,
    val exitAnimation: ExitAnimation = ExitAnimation.NONE,
    val animationMs: Long = 160L,
    val verticalBounce: Boolean = false,
    // PDF data-driven effect & animation properties
    val samplePhrase: String = "This actually works",
    val keepSpokenColored: Boolean = false,
    val karaokeSweep: Boolean = false,
    val slidingActiveBoxMs: Long = 0L,
    val gradientTopColor: Long? = null,
    val gradientBottomColor: Long? = null,
    val activePopScale: Float = 1.0f,
    val activeOvershootScale: Float = 1.0f,
    val activePopMs: Long = 120L,
    val wobbleDeg: Float = 0f,
    val wobbleMs: Long = 0L,
    val wordFadeBetweenMs: Long = 0L,
    val hardCutMs: Long = 0L,
    val stackedKeyWord: Boolean = false,
    val keyWordScaleFactor: Float = 2.0f,
    val wordSlideUpPx: Float = 0f,
    val entryStartScale: Float = 1.0f,
    val entryBounce: Boolean = false,
    val typewriterEffect: Boolean = false,
    val tiltDeg: Float = 0f,
    val defaultEdgeSoftness: Float = 0f,
    val defaultGlowEnabled: Boolean = false,
    val defaultGlowColor: Long? = null,
    val defaultGlowStrength: Float = 0f,
    val activeGlowOnly: Boolean = false,
    // Extended PDF spec fields (defaults keep existing 16 templates unchanged)
    val usesPdfTimingSpec: Boolean = false,
    val sizeUsesFrameWidth: Boolean = false,
    val sizeUsesFrameHeight: Boolean = false,
    val skewDeg: Float = 0f,
    val defaultLetterSpacingEm: Float = 0f,
    val lineHeightMultiplier: Float = 1.18f,
    val minWords: Int = 2,
    val maxWidthFraction: Float? = null,
    val maxCharsPerLineOverride: Int? = null,
    val pauseSplitMs: Long = 300L,
    val allowOneWordPhrase: Boolean = false,
    val preferBalancedTwoLinesForThreePlusWords: Boolean = false,
    val stripAllPunctuationExceptApostrophes: Boolean = false,
    val useExactBezierEasing: Boolean = false,
    val groupLeadInMs: Long = 60L,
    val exitHoldMs: Long? = null,
    val exitFadeMs: Long? = null,
    val instantExitNextPhrase: Boolean = false,
    val singleWordFadePauseThresholdMs: Long? = null,
    val singleWordFadeDelayMs: Long = 0L,
    val wordFadeInDurMs: Long = 0L,
    val popScaleStart: Float = 1.0f,
    val popScalePeak: Float = 1.0f,
    val popPhase1Ms: Long = 0L,
    val popPhase2Ms: Long = 0L,
    val popPhase2EaseInOut: Boolean = false,
    val wordEnterScaleStart: Float = 1.0f,
    val wordEnterAlphaStart: Float = 1.0f,
    val wordEnterDurMs: Long = 0L,
    val wordEnterBlurWidthFraction: Float = 0f,
    val wordExitBlurWidthFraction: Float = 0f,
    val slidingBoxUseEaseInOut: Boolean = false,
    val slidingBoxCrossLineFadeMs: Long = 0L,
    val boxCornerRadiusOfFontSize: Float? = null,
    val boxPadHOfFontSize: Float? = null,
    val boxPadVOfFontSize: Float? = null,
    val boxGlowRadiusWidth: Float = 0f,
    val boxGlowColor: Long? = null,
    val boxGlowOpacity: Float = 0f,
    val glowRadiusWidth: Float = 0f,
    val glowOpacity: Float = 0f,
    val multiGlowRampMs: Long = 0L,
    val multiGlowDimColor: Long? = null,
    val multiGlowLayer1RadiusWidth: Float = 0f,
    val multiGlowLayer1Color: Long? = null,
    val multiGlowLayer1Opacity: Float = 0f,
    val multiGlowLayer2RadiusWidth: Float = 0f,
    val multiGlowLayer2Color: Long? = null,
    val multiGlowLayer2Opacity: Float = 0f,
    val multiGlowLayer3RadiusWidth: Float = 0f,
    val multiGlowLayer3Color: Long? = null,
    val multiGlowLayer3Opacity: Float = 0f,
    val gradientOnAllWords: Boolean = false,
    val typewriterMinMsPerChar: Long = 0L,
    val typewriterCursorBlinkMs: Long = 450L,
    val typewriterExitHoldMs: Long = 0L,
    val typewriterStartWithZeroChars: Boolean = false,
    val typewriterDoneColor: Long? = null,
    val glitchRevealMinMsPerChar: Long = 0L,
    val glitchWindowMs: Long = 0L,
    val glitchColor: Long? = null,
    val glitchTopFraction: Float = 0.60f,
    val glitchShiftWidthFraction: Float = 0.012f,
    val spotlightEnabled: Boolean = false,
    val spotlightDiameterWidthFraction: Float = 0.34f,
    val spotlightActiveOpacity: Float = 0.85f,
    val spotlightIdleOpacity: Float = 0.30f,
    val spotlightFadeStopFraction: Float = 0.70f,
    val haloEnabled: Boolean = false,
    val haloWidthFraction: Float = 0.95f,
    val haloHeightWidthFraction: Float = 0.50f,
    val haloCenterOpacity: Float = 0.95f,
    val haloMidOpacity: Float = 0.55f,
    val haloMidStop: Float = 0.45f,
    val haloEndStop: Float = 0.72f,
    val haloBlurWidthFraction: Float = 0.02f,
    val haloEnterMs: Long = 300L,
    val haloExitMs: Long = 150L,
    val underlineLinearOverWordDuration: Boolean = false,
    val underlineHeightOfFontSize: Float? = null,
    val underlineOffsetBelowBaselineOfFontSize: Float? = null,
    val variantA: CaptionStyleOverrides = CaptionStyleOverrides(),
    val variantB: CaptionStyleOverrides = CaptionStyleOverrides()
)

@Serializable
data class ColorAdjustments(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f
) {
    val isDefault: Boolean
        get() = kotlin.math.abs(brightness) < 0.001f &&
            kotlin.math.abs(contrast) < 0.001f &&
            kotlin.math.abs(saturation) < 0.001f &&
            kotlin.math.abs(warmth) < 0.001f &&
            kotlin.math.abs(tint) < 0.001f
}

enum class ColorPreset(val label: String, val adjustments: ColorAdjustments) {
    NONE("None", ColorAdjustments(0f, 0f, 0f, 0f)),
    VIVID("Vivid", ColorAdjustments(0.05f, 0.20f, 0.35f, 0f)),
    WARM("Warm", ColorAdjustments(0.04f, 0.08f, 0.12f, 0.35f)),
    COOL("Cool", ColorAdjustments(0.02f, 0.10f, 0.08f, -0.35f)),
    CINEMATIC("Cinematic", ColorAdjustments(-0.05f, 0.25f, -0.15f, 0.12f)),
    BLACK_AND_WHITE("Black & White", ColorAdjustments(0f, 0f, -1f, 0f))
}

@Serializable
data class JobSettings(
    val captionsEnabled: Boolean = true,
    val captionStyle: String = "default",
    val captionSettings: CaptionSettings = CaptionSettings(),
    val captionStyleOverrides: CaptionStyleOverrides = CaptionStyleOverrides(),
    val customWords: String = "", // Names, brands, terms passed to Whisper
    val aspect: AspectRatio = AspectRatio.NINE_SIXTEEN,
    val layout: Layout = Layout.Canvas(),
    val colorAdjustments: ColorAdjustments = ColorAdjustments(),
    val layoutType: String = "single",
    val aspectRatio: String = "9:16",
    val panX: Float = 0.5f,
    val panY: Float = 0.5f,
    val textCardsEnabled: Boolean = false,
    val textCardsPace: String = "Normal",
    val audioSettings: AudioSettings = AudioSettings(),
    val resolution: String = "1080p", // 720p, 1080p, 1440p
    val quality: String = "high",
    val sharpeningMode: SharpeningMode = SharpeningMode.AUTO,
    val sharpeningCustomPct: Float = 100f,
    val encodingQuality: EncodingQualityPreset = EncodingQualityPreset.HIGH,
    val useHevc: Boolean = false,
    val performanceMode: PerformanceMode = PerformanceMode.AUTO,
    val basicFramingSafe: Boolean = false,
    val preserveSourceAspect: Boolean = false,
    val pauseSensitivity: String = "BALANCED"
)

enum class WizardStep(val id: String, val title: String) {
    IMPORT("import", "Import"),
    CUT("cut", "Cut"),
    CAPTIONS("captions", "Captions"),
    LAYOUT("layout", "Layout"),
    HOOK("hook", "Hook"),
    EXPORT("export", "Export")
}

val wizardSteps = listOf(
    WizardStep.IMPORT,
    WizardStep.CUT,
    WizardStep.CAPTIONS,
    WizardStep.LAYOUT,
    WizardStep.HOOK,
    WizardStep.EXPORT
)
