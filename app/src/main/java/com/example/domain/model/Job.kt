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
enum class SpeakerSmoothness(
    val label: String,
    val deadZone: Float,
    val smoothRadius: Int
) {
    LOW("Low", 0.012f, 2),
    MEDIUM("Medium", 0.025f, 4),
    HIGH("High", 0.045f, 8)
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
        val background: Background = Background.None,
        val followSpeaker: Boolean = false,
        val speakerSmoothness: SpeakerSmoothness = SpeakerSmoothness.MEDIUM,
        val showFaceBoxes: Boolean = true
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

fun Layout.toCanvasLayout(): Layout.Canvas = when (this) {
    is Layout.Canvas -> this
    is Layout.Fit -> {
        val w = resolvedWindow()
        Layout.Canvas(
            window = w.copy(
                panX = w.panX.coerceIn(0f, 1f),
                panY = w.panY.coerceIn(0f, 1f),
                scale = w.scale.coerceAtLeast(1f),
                cornerRadiusDp = w.cornerRadiusDp.coerceIn(0f, 40f)
            ),
            background = background
        )
    }
    is Layout.Fill -> {
        val w = resolvedWindow()
        Layout.Canvas(
            window = VideoWindow(
                panX = w.panX.coerceIn(0f, 1f),
                panY = w.panY.coerceIn(0f, 1f),
                scale = 100f, // clamps to full frame cover in computeCanvasPlacement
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
    val censorOverride: Boolean? = null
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
data class DetectedFaceBox(
    val centerX: Float,
    val centerY: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val trackingId: Int? = null,
    val area: Float = ((right - left).coerceAtLeast(0f) * (bottom - top).coerceAtLeast(0f))
)

@Serializable
data class SpeakerTrackFrame(
    val timeMs: Long,
    val faces: List<DetectedFaceBox> = emptyList()
)

@Serializable
data class SpeakerCropKeyframe(
    val timeMs: Long,
    val panX: Float,
    val panY: Float
)

@Serializable
data class SpeakerTrackCache(
    val rawDetectionKey: String,
    val sampledFrames: List<SpeakerTrackFrame> = emptyList(),
    val keyframes: List<SpeakerCropKeyframe> = emptyList(),
    val chosenTrackingId: Int? = null,
    val anchorX: Float? = null,
    val anchorY: Float? = null,
    val hasFaces: Boolean = false,
    val fallbackMessage: String? = null
)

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
    val speakerTrackCache: SpeakerTrackCache? = null,
    val selectedSpeakerId: Int? = null,
    val selectedSpeakerAnchorX: Float? = null,
    val selectedSpeakerAnchorY: Float? = null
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
    val recipes: List<Recipe> = emptyList()
)

fun computeClipSettingsHash(clip: Clip, settings: JobSettings): String {
    val wordSummary = clip.words.filter { !it.outsideClip }.joinToString(";") {
        "${it.text}:${it.startMs}:${it.endMs}:${it.censorOverride}:${it.style?.textColor}:${it.style?.scale}:${it.style?.bold}:${it.style?.italic}:${it.style?.allCaps}:${it.style?.entryAnimation}:${it.style?.animationSpeed}:${it.style?.fontId}:${it.style?.isKey}"
    }
    val cardsSummary = clip.textCards.joinToString(";") {
        "${it.id}:${it.startMs}:${it.durationMs}:${it.text}:${it.style}:${it.enabled}"
    }
    val breaksSummary = "${clip.manualBreaks.forcedBreaks.sorted().joinToString(",")}|${clip.manualBreaks.forcedJoins.sorted().joinToString(",")}"
    val effectiveLayoutForHash = (clip.layoutOverride ?: settings.layout).let { l ->
        if (l is Layout.Canvas) l.copy(showFaceBoxes = true) else l
    }
    val layoutSummary = "${effectiveLayoutForHash}:${clip.selectedSpeakerId}:${clip.selectedSpeakerAnchorX}:${clip.selectedSpeakerAnchorY}"
    val audioSummary = (clip.audioOverride ?: settings.audioSettings).resolvedSummary()
    val hookSummary = "${clip.hookTitle.enabled}:${clip.hookTitle.text}:${clip.hookTitle.style}:${clip.hookTitle.durationMode}:${clip.hookTitle.positionY}"
    val captionSummary = "${settings.captionSettings.enabled}:${settings.captionSettings.templateId}:${settings.captionSettings.fontIdOverride}:${settings.captionSettings.syncMs}:${settings.captionSettings.sizeScale}:${settings.captionSettings.positionX}:${settings.captionSettings.positionY}:${settings.captionSettings.censorProfanity}:${settings.captionSettings.wordsPerCaption}:${settings.captionSettings.languageCode}:${settings.captionSettings.showPunctuation}:${settings.captionSettings.autoContrast}:$breaksSummary:${clip.captionStyleOverrides ?: settings.captionStyleOverrides}"
    val encodingSummary = "${settings.sharpeningMode}:${settings.sharpeningCustomPct}:${settings.encodingQuality}:${settings.useHevc}:${settings.performanceMode}:${settings.basicFramingSafe}"
    val base = "${clip.startMs}-${clip.endMs}-$layoutSummary-$captionSummary-$audioSummary-$hookSummary-$encodingSummary-${settings.aspect}-${settings.resolution}-${settings.textCardsEnabled}-${settings.textCardsPace}-$wordSummary-$cardsSummary"
    return base.hashCode().toString()
}

fun Clip.isUpToDate(settings: JobSettings): Boolean {
    return outputs.isNotEmpty() && status == ClipStatus.DONE && renderedSettingsHash == computeClipSettingsHash(this, settings)
}

@Serializable
enum class CaptionGroupMode {
    FEW_WORDS,
    SINGLE_WORD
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
data class CaptionBox(
    val color: Long,
    val cornerRadius: Float = 0.012f,
    val paddingHorizontal: Float = 0.024f,
    val paddingVertical: Float = 0.008f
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
    val color: Long? = 0xFF16181D,
    val opacity: Float? = 0.85f,
    val cornerRadius: Float? = 0.012f,
    val padding: Float? = 0.02f
)

@Serializable
data class CaptionStyleOverrides(
    val fontId: String? = null,
    val fontWeight: Int? = null,
    val sizeScale: Float? = null,
    val textCase: String? = null, // "UPPER", "ORIGINAL", "LOWER", "TITLE"
    val letterSpacing: Float? = null, // in fraction of font size
    val wordSpacing: Float? = null, // -0.10 .. +0.60 em (default 0f)
    val lineSpacing: Float? = null, // in multiplier (1.0 .. 2.0)
    val textColor: Long? = null,
    val textOpacity: Float? = null,
    val highlightColor: Long? = null,
    val activeWordStyle: ActiveWordMode? = null, // NONE | COLOR | BOX | UNDERLINE | SCALE
    val emphasisColor: Long? = null,
    val outlineColor: Long? = null,
    val outlineWidth: Float? = null,
    val outlineOpacity: Float? = null,
    val shadow: ShadowOverride? = null,
    val box: BoxOverride? = null,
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
    val autoContrast: Boolean? = null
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
data class CaptionSettings(
    val enabled: Boolean = true,
    val templateId: String = "creator_clean",
    val fontIdOverride: String? = null,
    val syncMs: Long = 0L, // -300 .. +300 ms global sync
    val displayModeOverride: DisplayMode? = null, // Kept for schema migration
    val positionX: Float = 0.5f, // 0.0 .. 1.0 fraction
    val positionY: Float = 0.70f, // 0.0 .. 1.0 fraction (above TikTok/Reels/Shorts bottom bar)
    val sizeScale: Float = 1.0f, // 0.7 .. 1.5
    val quality: String = "fast", // "fast", "accurate", "best"
    val mode: TranscriptionMode = TranscriptionMode.ONLINE_CLOUD,
    val allowMobileData: Boolean = true,
    val languageCode: String = "auto",
    val censorProfanity: Boolean = false,
    val wordsPerCaption: Int = 3,
    val safeZonesEnabled: Boolean = false,
    val showPunctuation: Boolean? = null,
    val autoContrast: Boolean = false
)

@Serializable
data class CaptionTemplate(
    val id: String,
    val name: String,
    val fontRef: String,
    val fontSize: Float = 0.044f, // Relative to standard 9:16 reference height (frameW * 16/9)
    val allCaps: Boolean = false,
    val textColor: Long = 0xFFFFFFFF,
    val highlightColor: Long = 0xFF5BE49B,
    val outlineColor: Long = 0xFF000000,
    val outlineWidth: Float = 0.004f,
    val shadow: Boolean = true,
    val box: CaptionBox? = null,
    val activeWord: ActiveWordMode = ActiveWordMode.COLOR,
    val groupEntry: GroupEntryAnimation = GroupEntryAnimation.NONE,
    val entryMs: Long = 180L,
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
    val animationMs: Long = 200L,
    val verticalBounce: Boolean = false
)

@Serializable
data class JobSettings(
    val captionsEnabled: Boolean = true,
    val captionStyle: String = "default",
    val captionSettings: CaptionSettings = CaptionSettings(),
    val captionStyleOverrides: CaptionStyleOverrides = CaptionStyleOverrides(),
    val customWords: String = "", // Names, brands, terms passed to Whisper
    val aspect: AspectRatio = AspectRatio.NINE_SIXTEEN,
    val layout: Layout = Layout.Canvas(),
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
    val basicFramingSafe: Boolean = false
)

enum class WizardStep(val id: String, val title: String) {
    IMPORT("import", "Import"),
    CUT("cut", "Cut"),
    CAPTIONS("captions", "Captions"),
    LAYOUT("layout", "Layout"),
    EXPORT("export", "Export");
}

val wizardSteps = listOf(
    WizardStep.IMPORT,
    WizardStep.CUT,
    WizardStep.CAPTIONS,
    WizardStep.LAYOUT,
    WizardStep.EXPORT
)
