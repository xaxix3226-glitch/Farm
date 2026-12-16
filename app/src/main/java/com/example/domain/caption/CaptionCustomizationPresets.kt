package com.example.domain.caption

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import com.example.domain.model.ActiveWordMode
import com.example.domain.model.BackgroundMode
import com.example.domain.model.BoxOverride
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.HighlightTransitionMode
import com.example.domain.model.ShadowOverride
import com.example.domain.model.Word
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

data class CaptionGradientPreset(
    val id: String,
    val name: String,
    val topColor: Long,
    val bottomColor: Long
)

data class CaptionColorPairPreset(
    val id: String,
    val primaryColor: Long,
    val secondaryColor: Long
)

data class CaptionStylePreset(
    val id: String,
    val name: String,
    val textColor: Long,
    val textGradientTop: Long? = null,
    val textGradientBottom: Long? = null,
    val outlineOnly: Boolean = false,
    val outlineColor: Long = 0xFF000000L,
    val outlineWidthFraction: Float = 0f, // % of video width
    val shadowOpacity: Float = 0f,
    val shadowBlurWidthFraction: Float = 0f,
    val shadowDxWidthFraction: Float = 0f,
    val shadowDyWidthFraction: Float = 0f,
    val shadowColor: Long = 0xFF000000L,
    val glowLayers: List<GlowLayerSpec> = emptyList(),
    val boxColor: Long? = null,
    val boxOpacity: Float = 0f,
    val boxCornerRadiusOfFontSize: Float = 0.25f,
    val boxPadHOfFontSize: Float = 0.30f,
    val boxPadVOfFontSize: Float = 0.05f
)

data class GlowLayerSpec(
    val radiusWidthFraction: Float, // % of video width
    val color: Long,
    val opacity: Float
)

enum class LookEffectCategory(val label: String) {
    CLASSIC("Classic"),
    TRENDING("Trending")
}

data class LookEffectPreset(
    val id: String,
    val name: String,
    val category: LookEffectCategory,
    val defaultFillColor: Long? = null,
    val onlyIfUserFillUnset: Boolean = false,
    val fillGradientTop: Long? = null,
    val fillGradientBottom: Long? = null,
    val recolorGradientFromPrimary: Boolean = false,
    val outlineOnly: Boolean = false,
    val glowLinkedToPrimary: Boolean = false,
    val outline1Color: Long? = null,
    val outline1WidthFraction: Float = 0f,
    val outline2Color: Long? = null,
    val outline2ExtraWidthFraction: Float = 0f,
    val shadowColor: Long = 0xFF000000L,
    val shadowOpacity: Float = 0f,
    val shadowBlurWidthFraction: Float = 0f,
    val shadowDxWidthFraction: Float = 0f,
    val shadowDyWidthFraction: Float = 0f,
    val glowLayers: List<GlowLayerSpec> = emptyList(),
    val hasSketchGrain: Boolean = false,
    val hasGlitchPrint: Boolean = false,
    val hasLongShadow: Boolean = false,
    val longShadowColor: Long = 0xFF111111L
)

data class MotionEffectPreset(
    val id: String,
    val name: String
)

data class BubblePreset(
    val id: String,
    val name: String,
    val mode: BackgroundMode,
    val color: Long,
    val opacity: Float,
    val cornerRadiusRatio: Float
)

enum class TemplateColorKind {
    SINGLE,
    MOVING_HIGHLIGHT,
    MOVING_BOX,
    MOVING_CURSOR,
    MOVING_UNDERLINE,
    MOVING_GLITCH,
    STATIC_GLOW,
    STATIC_GRADIENT,
    STATIC_HALO
}

data class TemplateColorSlotMeta(
    val kind: TemplateColorKind,
    val primaryLabel: String,
    val secondaryLabel: String?,
    val showSecondaryAndSwap: Boolean,
    val defaultLinked: Boolean,
    val supportsLinkToPrimary: Boolean,
    val highlightTransitionOptions: List<HighlightTransitionMode>,
    val defaultTransition: HighlightTransitionMode,
    val curveAllowed: Boolean,
    val isGlowCapable: Boolean
)

object CaptionCustomizationPresets {

    // Existing swatches (white, 3 grays, black, yellow, orange, red, purple, blue, green)
    val EXISTING_SWATCHES: List<Long> = listOf(
        0xFFFFFFFFL,
        0xFFD1D5DBL,
        0xFF9CA3AFL,
        0xFF4B5563L,
        0xFF000000L,
        0xFFFFD400L,
        0xFFFF9500L,
        0xFFFF3B30L,
        0xFFA855F7L,
        0xFF38BDF8L,
        0xFF22C55EL
    )

    val NEON_SWATCHES: List<Long> = listOf(
        0xFFB6FF00L, // Neon Lime
        0xFF19E3F2L, // Neon Cyan
        0xFFFF2D95L, // Neon Pink
        0xFFFF6A00L, // Neon Orange
        0xFF8A2BFFL, // Electric Violet
        0xFFF5E600L  // Hot Yellow
    )

    val PASTEL_SWATCHES: List<Long> = listOf(
        0xFFA8D8FFL, // Baby Blue
        0xFFA8F0D1L, // Mint
        0xFFD2B8FFL, // Lilac
        0xFFFFD0B0L, // Peach
        0xFFFFF7A8L, // Lemon
        0xFFFFC2D9L  // Blush
    )

    val DEEP_SWATCHES: List<Long> = listOf(
        0xFF14234FL, // Navy
        0xFF7A0F1EL, // Maroon
        0xFF0F5132L, // Forest
        0xFF0E7C86L, // Teal
        0xFF4A2C1AL, // Chocolate
        0xFF4B1D5CL  // Plum
    )

    val ALL_FLAT_SWATCHES: List<Long> =
        EXISTING_SWATCHES + NEON_SWATCHES + PASTEL_SWATCHES + DEEP_SWATCHES

    val GRADIENT_PRESETS: List<CaptionGradientPreset> = listOf(
        CaptionGradientPreset("sunset", "Sunset", 0xFFFF512FL, 0xFFF09819L),
        CaptionGradientPreset("ocean", "Ocean", 0xFF2193B0L, 0xFF6DD5EDL),
        CaptionGradientPreset("fire", "Fire", 0xFFF5E600L, 0xFFFF3B00L),
        CaptionGradientPreset("candy", "Candy", 0xFFFF6EC7L, 0xFF6EC7FFL),
        CaptionGradientPreset("gold", "Gold", 0xFFFFE680L, 0xFFC9930AL),
        CaptionGradientPreset("chrome", "Chrome", 0xFFFFFFFFL, 0xFFB9BCC2L),
        CaptionGradientPreset("silver", "Silver", 0xFFF2F4F7L, 0xFFA9AFB8L),
        CaptionGradientPreset("rose_gold", "Rose Gold", 0xFFF7C6BBL, 0xFFC7766AL)
    )

    val PAIR_PRESETS: List<CaptionColorPairPreset> = listOf(
        CaptionColorPairPreset("pair_white_yellow", 0xFFFFFFFFL, 0xFFF5E600L),
        CaptionColorPairPreset("pair_white_cyan", 0xFFFFFFFFL, 0xFF19E3F2L),
        CaptionColorPairPreset("pair_white_lime", 0xFFFFFFFFL, 0xFFB6FF00L),
        CaptionColorPairPreset("pair_black_yellow", 0xFF111111L, 0xFFF5E600L),
        CaptionColorPairPreset("pair_white_pink", 0xFFFFFFFFL, 0xFFFF2D95L),
        CaptionColorPairPreset("pair_gold_red", 0xFFFFD60AL, 0xFFFF3B30L),
        CaptionColorPairPreset("pair_lemon_navy", 0xFFFFF7A8L, 0xFF14234FL),
        CaptionColorPairPreset("pair_white_orange", 0xFFFFFFFFL, 0xFFFF6A00L),
        CaptionColorPairPreset("pair_cyan_pink", 0xFF19E3F2L, 0xFFFF2D95L),
        CaptionColorPairPreset("pair_gold_choc", 0xFFFFE680L, 0xFF4A2C1AL),
        CaptionColorPairPreset("pair_lime_black", 0xFFB6FF00L, 0xFF111111L),
        CaptionColorPairPreset("pair_babyblue_navy", 0xFFA8D8FFL, 0xFF14234FL)
    )

    val STYLE_PRESETS: List<CaptionStylePreset> = listOf(
        CaptionStylePreset(
            id = "classic_sub",
            name = "Classic Sub",
            textColor = 0xFFFFFFFFL,
            outlineColor = 0xFF000000L,
            outlineWidthFraction = 0.008f
        ),
        CaptionStylePreset(
            id = "box_black",
            name = "Box Black",
            textColor = 0xFFFFFFFFL,
            boxColor = 0xFF000000L,
            boxOpacity = 0.75f,
            boxCornerRadiusOfFontSize = 0.25f,
            boxPadHOfFontSize = 0.30f,
            boxPadVOfFontSize = 0.05f
        ),
        CaptionStylePreset(
            id = "box_yellow",
            name = "Box Yellow",
            textColor = 0xFF111111L,
            boxColor = 0xFFF5E600L,
            boxOpacity = 1.0f,
            boxCornerRadiusOfFontSize = 0.25f,
            boxPadHOfFontSize = 0.30f,
            boxPadVOfFontSize = 0.05f
        ),
        CaptionStylePreset(
            id = "comic",
            name = "Comic",
            textColor = 0xFFFFD60AL,
            outlineColor = 0xFF000000L,
            outlineWidthFraction = 0.014f,
            shadowColor = 0xFF000000L,
            shadowOpacity = 1.0f,
            shadowBlurWidthFraction = 0f,
            shadowDxWidthFraction = 0.008f,
            shadowDyWidthFraction = 0.008f
        ),
        CaptionStylePreset(
            id = "soft_shadow",
            name = "Soft Shadow",
            textColor = 0xFFFFFFFFL,
            shadowColor = 0xFF000000L,
            shadowOpacity = 0.70f,
            shadowBlurWidthFraction = 0.016f,
            shadowDxWidthFraction = 0f,
            shadowDyWidthFraction = 0.008f
        ),
        CaptionStylePreset(
            id = "neon_pink",
            name = "Neon Pink",
            textColor = 0xFFFF2D95L,
            glowLayers = listOf(
                GlowLayerSpec(0.01f, 0xFFFF2D95L, 1.0f),
                GlowLayerSpec(0.03f, 0xFFFF2D95L, 0.80f),
                GlowLayerSpec(0.07f, 0xFFFF2D95L, 0.50f)
            )
        ),
        CaptionStylePreset(
            id = "neon_cyan",
            name = "Neon Cyan",
            textColor = 0xFF19E3F2L,
            glowLayers = listOf(
                GlowLayerSpec(0.01f, 0xFF19E3F2L, 1.0f),
                GlowLayerSpec(0.03f, 0xFF19E3F2L, 0.80f),
                GlowLayerSpec(0.07f, 0xFF19E3F2L, 0.50f)
            )
        ),
        CaptionStylePreset(
            id = "outline_only",
            name = "Outline Only",
            textColor = 0xFFFFFFFFL,
            outlineOnly = true,
            outlineColor = 0xFFFFFFFFL,
            outlineWidthFraction = 0.006f
        ),
        CaptionStylePreset(
            id = "retro_pop",
            name = "Retro Pop",
            textColor = 0xFFFFFFFFL,
            outlineColor = 0xFFFF2D95L,
            outlineWidthFraction = 0.012f,
            shadowColor = 0xFF19E3F2L,
            shadowOpacity = 1.0f,
            shadowBlurWidthFraction = 0f,
            shadowDxWidthFraction = 0.008f,
            shadowDyWidthFraction = 0.008f
        ),
        CaptionStylePreset(
            id = "gold",
            name = "Gold",
            textColor = 0xFFFFE680L,
            textGradientTop = 0xFFFFE680L,
            textGradientBottom = 0xFFC9930AL,
            outlineColor = 0xFF5A3A00L,
            outlineWidthFraction = 0.008f,
            shadowColor = 0xFF000000L,
            shadowOpacity = 0.60f,
            shadowBlurWidthFraction = 0.010f,
            shadowDxWidthFraction = 0f,
            shadowDyWidthFraction = 0.005f
        ),
        CaptionStylePreset(
            id = "sticker",
            name = "Sticker",
            textColor = 0xFFFF5FA2L,
            outlineColor = 0xFFFFFFFFL,
            outlineWidthFraction = 0.018f,
            shadowColor = 0xFF000000L,
            shadowOpacity = 0.40f,
            shadowBlurWidthFraction = 0.010f,
            shadowDxWidthFraction = 0f,
            shadowDyWidthFraction = 0.006f
        ),
        CaptionStylePreset(
            id = "glass_dark",
            name = "Glass Dark",
            textColor = 0xFFFFFFFFL,
            boxColor = 0xFF000000L,
            boxOpacity = 0.45f,
            boxCornerRadiusOfFontSize = 0.30f,
            boxPadHOfFontSize = 0.30f,
            boxPadVOfFontSize = 0.05f
        )
    )

    val LOOK_EFFECT_PRESETS: List<LookEffectPreset> = listOf(
        // Classic (1..7)
        LookEffectPreset(
            id = "soft_glow",
            name = "Soft Glow",
            category = LookEffectCategory.CLASSIC,
            defaultFillColor = 0xFFFFF6E0L,
            onlyIfUserFillUnset = true,
            glowLinkedToPrimary = true,
            glowLayers = listOf(
                GlowLayerSpec(0.012f, 0xFFFFF6E0L, 0.80f),
                GlowLayerSpec(0.030f, 0xFFFFF6E0L, 0.70f),
                GlowLayerSpec(0.050f, 0xFFFFF6E0L, 0.45f)
            )
        ),
        LookEffectPreset(
            id = "double_outline",
            name = "Double Outline",
            category = LookEffectCategory.CLASSIC,
            outline1Color = 0xFF8A8A8AL,
            outline1WidthFraction = 0.006f,
            outline2Color = 0xFFFFFFFFL,
            outline2ExtraWidthFraction = 0.005f,
            shadowColor = 0xFF000000L,
            shadowOpacity = 0.55f,
            shadowBlurWidthFraction = 0.014f,
            shadowDxWidthFraction = 0f,
            shadowDyWidthFraction = 0.010f
        ),
        LookEffectPreset(
            id = "hollow",
            name = "Hollow",
            category = LookEffectCategory.CLASSIC,
            outlineOnly = true,
            outline1Color = 0xFFE6E6E6L,
            outline1WidthFraction = 0.008f,
            shadowColor = 0xFF000000L,
            shadowOpacity = 0.70f,
            shadowBlurWidthFraction = 0.012f,
            shadowDxWidthFraction = 0f,
            shadowDyWidthFraction = 0.010f
        ),
        LookEffectPreset(
            id = "black_white_glow",
            name = "Black White Glow",
            category = LookEffectCategory.CLASSIC,
            defaultFillColor = 0xFF000000L,
            onlyIfUserFillUnset = true,
            outline1Color = 0xFFFFFFFFL,
            outline1WidthFraction = 0.004f,
            glowLayers = listOf(
                GlowLayerSpec(0.008f, 0xFFFFFFFFL, 1.0f),
                GlowLayerSpec(0.020f, 0xFFFFFFFFL, 0.70f),
                GlowLayerSpec(0.040f, 0xFFFFFFFFL, 0.40f)
            )
        ),
        LookEffectPreset(
            id = "white_dark_outline",
            name = "White Dark Outline",
            category = LookEffectCategory.CLASSIC,
            outline1Color = 0xFF000000L,
            outline1WidthFraction = 0.010f,
            glowLayers = listOf(
                GlowLayerSpec(0.015f, 0xFFFFFFFFL, 0.55f),
                GlowLayerSpec(0.030f, 0xFFFFFFFFL, 0.35f),
                GlowLayerSpec(0.050f, 0xFFFFFFFFL, 0.20f)
            )
        ),
        LookEffectPreset(
            id = "sketch_grain",
            name = "Sketch Grain",
            category = LookEffectCategory.CLASSIC,
            outline1Color = 0xFF000000L,
            outline1WidthFraction = 0.010f,
            hasSketchGrain = true
        ),
        LookEffectPreset(
            id = "neon_teal",
            name = "Neon Teal",
            category = LookEffectCategory.CLASSIC,
            defaultFillColor = 0xFF2EF2C0L,
            onlyIfUserFillUnset = true,
            glowLinkedToPrimary = true,
            glowLayers = listOf(
                GlowLayerSpec(0.012f, 0xFF19E3D0L, 1.0f),
                GlowLayerSpec(0.035f, 0xFF19E3D0L, 0.80f),
                GlowLayerSpec(0.080f, 0xFF19E3D0L, 0.50f)
            )
        ),
        // Trending (8..12)
        LookEffectPreset(
            id = "ice",
            name = "Ice",
            category = LookEffectCategory.TRENDING,
            fillGradientTop = 0xFFFFFFFFL,
            fillGradientBottom = 0xFFBDE8FFL,
            recolorGradientFromPrimary = true,
            outline1Color = 0xFF3B82C4L,
            outline1WidthFraction = 0.008f,
            glowLayers = listOf(
                GlowLayerSpec(0.010f, 0xFF9AD8FFL, 0.90f),
                GlowLayerSpec(0.030f, 0xFF9AD8FFL, 0.60f),
                GlowLayerSpec(0.050f, 0xFF9AD8FFL, 0.40f)
            )
        ),
        LookEffectPreset(
            id = "fire",
            name = "Fire",
            category = LookEffectCategory.TRENDING,
            fillGradientTop = 0xFFFFF200L,
            fillGradientBottom = 0xFFFF3B00L,
            recolorGradientFromPrimary = true,
            outline1Color = 0xFF3A0A00L,
            outline1WidthFraction = 0.008f,
            glowLayers = listOf(
                GlowLayerSpec(0.010f, 0xFFFF7800L, 0.90f),
                GlowLayerSpec(0.030f, 0xFFFF7800L, 0.60f),
                GlowLayerSpec(0.060f, 0xFFFF7800L, 0.40f)
            )
        ),
        LookEffectPreset(
            id = "lava_red",
            name = "Lava Red",
            category = LookEffectCategory.TRENDING,
            defaultFillColor = 0xFFFF3B30L,
            onlyIfUserFillUnset = true,
            outline1Color = 0xFF4A0000L,
            outline1WidthFraction = 0.010f,
            glowLayers = listOf(
                GlowLayerSpec(0.012f, 0xFFFF3B30L, 0.80f),
                GlowLayerSpec(0.030f, 0xFFFF3B30L, 0.50f),
                GlowLayerSpec(0.060f, 0xFFFF3B30L, 0.30f)
            )
        ),
        LookEffectPreset(
            id = "glitch_print",
            name = "Glitch Print",
            category = LookEffectCategory.TRENDING,
            hasGlitchPrint = true
        ),
        LookEffectPreset(
            id = "long_shadow",
            name = "Long Shadow",
            category = LookEffectCategory.TRENDING,
            hasLongShadow = true,
            longShadowColor = 0xFF111111L
        )
    )

    val MOTION_EFFECT_PRESETS: List<MotionEffectPreset> = listOf(
        MotionEffectPreset("none", "Template"),
        MotionEffectPreset("wave", "Wave"),
        MotionEffectPreset("float_drift", "Float Drift"),
        MotionEffectPreset("pulse", "Pulse"),
        MotionEffectPreset("bounce", "Bounce"),
        MotionEffectPreset("flicker", "Flicker"),
        MotionEffectPreset("jitter", "Jitter"),
        MotionEffectPreset("shake", "Shake"),
        MotionEffectPreset("glitch_rgb", "Glitch RGB"),
        MotionEffectPreset("strobe", "Strobe"),
        MotionEffectPreset("rainbow", "Rainbow")
    )

    val BUBBLE_PRESETS: List<BubblePreset> = listOf(
        BubblePreset("none", "None", BackgroundMode.NONE, 0xFF000000L, 0f, 0f),
        BubblePreset("noir_pill", "Dark Pill", BackgroundMode.ROUNDED_BOX, 0xFF16181DL, 0.85f, 0.018f),
        BubblePreset("black_bar", "Full Bar", BackgroundMode.BOX_FULL_LINE, 0xFF000000L, 0.80f, 0.0f),
        BubblePreset("lime_tag", "Lime Tag", BackgroundMode.PER_WORD_BOX, 0xFFB6F26BL, 1.0f, 0.014f),
        BubblePreset("glass_pill", "Glass Pill", BackgroundMode.ROUNDED_BOX, 0xFF000000L, 0.45f, 0.022f)
    )

    fun getStylePreset(id: String?): CaptionStylePreset? =
        if (id.isNullOrBlank()) null else STYLE_PRESETS.find { it.id == id }

    fun getLookEffect(id: String?): LookEffectPreset? =
        if (id.isNullOrBlank()) null else LOOK_EFFECT_PRESETS.find { it.id == id }

    fun getBubblePreset(id: String?): BubblePreset? =
        if (id.isNullOrBlank()) null else BUBBLE_PRESETS.find { it.id == id }

    /** Look effects and motion effects are independent: look choices never block motion behavior. */
    fun isLookMotionConflict(lookEffectId: String?, motionEffectId: String?): Boolean {
        return false
    }

    /** Motion effects are behavior-level and stay available regardless of the chosen visual template/style. */
    fun isMotionEffectAllowed(template: CaptionTemplate, motionId: String?): Boolean {
        return true
    }

    /** Rule 16: Curve not available on templates 4, 6, 10, 12 (straight box, cursor, underline, halo). */
    fun isCurveAllowed(template: CaptionTemplate): Boolean {
        return template.id !in setOf(
            "green_box_highlight",
            "boxed_highlight",
            "typewriter_yellow_cursor",
            "typewriter",
            "handwritten_underline",
            "navy_on_white_halo"
        ) && template.activeWord != ActiveWordMode.BOX &&
            template.activeWord != ActiveWordMode.UNDERLINE &&
            !template.typewriterEffect &&
            !template.haloEnabled
    }

    fun getColorSlotMeta(template: CaptionTemplate): TemplateColorSlotMeta {
        return when (template.id) {
            "yellow_word_highlight", "cyan_heavy_caps", "karaoke" -> TemplateColorSlotMeta(
                kind = TemplateColorKind.MOVING_HIGHLIGHT,
                primaryLabel = "Text",
                secondaryLabel = "Highlight",
                showSecondaryAndSwap = true,
                defaultLinked = false,
                supportsLinkToPrimary = false,
                highlightTransitionOptions = listOf(HighlightTransitionMode.INSTANT, HighlightTransitionMode.SMOOTH),
                defaultTransition = HighlightTransitionMode.INSTANT,
                curveAllowed = true,
                isGlowCapable = false
            )
            "green_box_highlight", "boxed_highlight" -> TemplateColorSlotMeta(
                kind = TemplateColorKind.MOVING_BOX,
                primaryLabel = "Text",
                secondaryLabel = "Box",
                showSecondaryAndSwap = true,
                defaultLinked = false,
                supportsLinkToPrimary = false,
                highlightTransitionOptions = listOf(HighlightTransitionMode.INSTANT, HighlightTransitionMode.SMOOTH, HighlightTransitionMode.SLIDE),
                defaultTransition = if (template.id == "green_box_highlight") HighlightTransitionMode.SLIDE else HighlightTransitionMode.INSTANT,
                curveAllowed = false,
                isGlowCapable = false
            )
            "typewriter_yellow_cursor", "typewriter" -> TemplateColorSlotMeta(
                kind = TemplateColorKind.MOVING_CURSOR,
                primaryLabel = "Typed words",
                secondaryLabel = "Active word",
                showSecondaryAndSwap = true,
                defaultLinked = false,
                supportsLinkToPrimary = false,
                highlightTransitionOptions = listOf(HighlightTransitionMode.INSTANT, HighlightTransitionMode.SMOOTH),
                defaultTransition = HighlightTransitionMode.INSTANT,
                curveAllowed = false,
                isGlowCapable = false
            )
            "handwritten_underline" -> TemplateColorSlotMeta(
                kind = TemplateColorKind.MOVING_UNDERLINE,
                primaryLabel = "Text",
                secondaryLabel = "Underline",
                showSecondaryAndSwap = true,
                defaultLinked = true,
                supportsLinkToPrimary = true,
                highlightTransitionOptions = listOf(HighlightTransitionMode.INSTANT, HighlightTransitionMode.SMOOTH, HighlightTransitionMode.DRAW),
                defaultTransition = HighlightTransitionMode.DRAW,
                curveAllowed = false,
                isGlowCapable = false
            )
            "red_glitch_spotlight" -> TemplateColorSlotMeta(
                kind = TemplateColorKind.MOVING_GLITCH,
                primaryLabel = "Letters",
                secondaryLabel = "Glitch",
                showSecondaryAndSwap = true,
                defaultLinked = false,
                supportsLinkToPrimary = false,
                highlightTransitionOptions = listOf(HighlightTransitionMode.INSTANT, HighlightTransitionMode.SMOOTH),
                defaultTransition = HighlightTransitionMode.INSTANT,
                curveAllowed = true,
                isGlowCapable = true
            )
            "neon_yellow_word", "neon_glow" -> TemplateColorSlotMeta(
                kind = TemplateColorKind.STATIC_GLOW,
                primaryLabel = "Text",
                secondaryLabel = "Glow",
                showSecondaryAndSwap = true,
                defaultLinked = true,
                supportsLinkToPrimary = true,
                highlightTransitionOptions = emptyList(),
                defaultTransition = HighlightTransitionMode.INSTANT,
                curveAllowed = true,
                isGlowCapable = true
            )
            "chrome_glow_reveal", "gradient_fill" -> TemplateColorSlotMeta(
                kind = TemplateColorKind.STATIC_GRADIENT,
                primaryLabel = "Top",
                secondaryLabel = "Bottom",
                showSecondaryAndSwap = true,
                defaultLinked = false,
                supportsLinkToPrimary = false,
                highlightTransitionOptions = emptyList(),
                defaultTransition = HighlightTransitionMode.INSTANT,
                curveAllowed = true,
                isGlowCapable = true
            )
            "navy_on_white_halo" -> TemplateColorSlotMeta(
                kind = TemplateColorKind.STATIC_HALO,
                primaryLabel = "Text",
                secondaryLabel = "Halo",
                showSecondaryAndSwap = true,
                defaultLinked = false,
                supportsLinkToPrimary = false,
                highlightTransitionOptions = emptyList(),
                defaultTransition = HighlightTransitionMode.INSTANT,
                curveAllowed = false,
                isGlowCapable = true
            )
            BuiltInTemplates.BUILD_UP_FADE_ID -> TemplateColorSlotMeta(
                kind = TemplateColorKind.MOVING_HIGHLIGHT,
                primaryLabel = "Text",
                secondaryLabel = "Emphasis",
                showSecondaryAndSwap = true,
                defaultLinked = false,
                supportsLinkToPrimary = false,
                highlightTransitionOptions = emptyList(),
                defaultTransition = HighlightTransitionMode.INSTANT,
                curveAllowed = true,
                isGlowCapable = false
            )
            BuiltInTemplates.CLEAN_SUBTITLE_ID, BuiltInTemplates.TIGHT_WORD_ID -> TemplateColorSlotMeta(
                kind = TemplateColorKind.SINGLE,
                primaryLabel = "Text",
                secondaryLabel = null,
                showSecondaryAndSwap = false,
                defaultLinked = false,
                supportsLinkToPrimary = false,
                highlightTransitionOptions = emptyList(),
                defaultTransition = HighlightTransitionMode.INSTANT,
                curveAllowed = true,
                isGlowCapable = false
            )
            else -> {
                if (template.activeWord == ActiveWordMode.COLOR || template.activeWord == ActiveWordMode.SCALE || template.stackedKeyWord) {
                    TemplateColorSlotMeta(
                        kind = TemplateColorKind.MOVING_HIGHLIGHT,
                        primaryLabel = "Text",
                        secondaryLabel = "Highlight",
                        showSecondaryAndSwap = template.activeWord != ActiveWordMode.NONE,
                        defaultLinked = false,
                        supportsLinkToPrimary = false,
                        highlightTransitionOptions = emptyList(),
                        defaultTransition = HighlightTransitionMode.INSTANT,
                        curveAllowed = true,
                        isGlowCapable = template.defaultGlowEnabled
                    )
                } else {
                    TemplateColorSlotMeta(
                        kind = TemplateColorKind.SINGLE,
                        primaryLabel = "Text",
                        secondaryLabel = null,
                        showSecondaryAndSwap = false,
                        defaultLinked = false,
                        supportsLinkToPrimary = false,
                        highlightTransitionOptions = emptyList(),
                        defaultTransition = HighlightTransitionMode.INSTANT,
                        curveAllowed = true,
                        isGlowCapable = template.defaultGlowEnabled
                    )
                }
            }
        }
    }

    /** Rule 8 / Look Rule 8: top = +20% HSL lightness, bottom = -20% HSL lightness. */
    fun computeHslDerivedGradient(baseColor: Long): Pair<Long, Long> {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(baseColor.toInt() or 0xFF000000.toInt(), hsl)
        val topHsl = floatArrayOf(hsl[0], hsl[1], (hsl[2] + 0.20f).coerceIn(0f, 1f))
        val botHsl = floatArrayOf(hsl[0], hsl[1], (hsl[2] - 0.20f).coerceIn(0f, 1f))
        val top = ColorUtils.HSLToColor(topHsl).toLong() and 0xFFFFFFFFL
        val bot = ColorUtils.HSLToColor(botHsl).toLong() and 0xFFFFFFFFL
        return top to bot
    }

    fun wcagContrastRatio(c1: Long, c2: Long): Double {
        val l1 = ColorUtils.calculateLuminance(c1.toInt() or 0xFF000000.toInt())
        val l2 = ColorUtils.calculateLuminance(c2.toInt() or 0xFF000000.toInt())
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    fun isWithinColorTolerance(c1: Long, c2: Long, threshold: Float = 0.10f): Boolean {
        val argb1 = c1.toInt() or 0xFF000000.toInt()
        val argb2 = c2.toInt() or 0xFF000000.toInt()
        val dr = abs(Color.red(argb1) - Color.red(argb2)) / 255f
        val dg = abs(Color.green(argb1) - Color.green(argb2)) / 255f
        val db = abs(Color.blue(argb1) - Color.blue(argb2)) / 255f
        val maxDiff = max(dr, max(dg, db))
        val lumDiff = abs(
            ColorUtils.calculateLuminance(argb1) - ColorUtils.calculateLuminance(argb2)
        ).toFloat()
        return maxDiff <= threshold || lumDiff <= threshold
    }

    fun brightenColor(c: Long, amount: Float = 0.25f): Long {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(c.toInt() or 0xFF000000.toInt(), hsl)
        hsl[2] = (hsl[2] + amount).coerceIn(0f, 1f)
        val argb = ColorUtils.HSLToColor(hsl)
        val alpha = (c ushr 24) and 0xFFL
        val resolvedAlpha = if (alpha == 0L) 0xFFL else alpha
        return ((argb.toLong() and 0x00FFFFFFL) or (resolvedAlpha shl 24))
    }

    /** Rule 6 & Colour Screen 6: check if text colour & highlight/box colour are too close (< 1.5 contrast or same RGB). */
    fun areColorsTooClose(primary: Long, secondary: Long): Boolean {
        val pRgb = primary and 0x00FFFFFFL
        val sRgb = secondary and 0x00FFFFFFL
        if (pRgb == sRgb) return true
        return wcagContrastRatio(primary, secondary) < 1.35 || isWithinColorTolerance(primary, secondary, 0.08f)
    }

    /** Rule 12 / Colour Screen 7: Light box needs black text (#000000) so text on box remains readable. */
    fun isLightBoxColor(boxColor: Long): Boolean {
        return ColorUtils.calculateLuminance(boxColor.toInt() or 0xFF000000.toInt()) > 0.50
    }

    val BUILD_UP_FADE_RED_GRADIENT: Pair<Long, Long> = 0xFFFF5252L to 0xFF8E0000L
    val BUILD_UP_FADE_GREEN_GRADIENT: Pair<Long, Long> = 0xFF4ADE80L to 0xFF0A5C28L

    fun isBuildUpFadeGreen(highlightColor: Long?): Boolean {
        if (highlightColor == null) return false
        val r = ((highlightColor shr 16) and 0xFF).toInt()
        val g = ((highlightColor shr 8) and 0xFF).toInt()
        val b = (highlightColor and 0xFF).toInt()
        return g > r + 25 && g > b
    }

    fun resolveBuildUpFadeGradient(highlightColor: Long?): Pair<Long, Long> {
        return if (isBuildUpFadeGreen(highlightColor)) {
            BUILD_UP_FADE_GREEN_GRADIENT
        } else {
            BUILD_UP_FADE_RED_GRADIENT
        }
    }

    fun templateSlotColors(template: CaptionTemplate): Pair<Long, Long?> {
        return when (template.id) {
            "chrome_glow_reveal", "gradient_fill" ->
                (template.gradientTopColor ?: template.textColor) to (template.gradientBottomColor ?: 0xFFB9BCC2L)
            "green_box_highlight", "boxed_highlight" ->
                template.textColor to (template.box?.color ?: template.highlightColor)
            "red_glitch_spotlight" ->
                template.textColor to (template.glitchColor ?: 0xFFFFFFFFL)
            "neon_yellow_word", "neon_glow" ->
                template.textColor to (template.defaultGlowColor ?: template.textColor)
            "navy_on_white_halo" ->
                template.textColor to 0xFFFFFFFFL
            BuiltInTemplates.BUILD_UP_FADE_ID ->
                template.textColor to BuiltInTemplates.BUILD_UP_FADE_RED_COLOR
            else -> {
                val meta = getColorSlotMeta(template)
                template.textColor to (if (meta.showSecondaryAndSwap) template.highlightColor else null)
            }
        }
    }

    fun toHexString(argb: Long): String {
        return String.format("#%06X", (argb and 0x00FFFFFFL).toInt())
    }

    fun parseHexOrNull(raw: String): Long? {
        val clean = raw.trim().removePrefix("#")
        if (clean.length != 6) return null
        val rgb = clean.toLongOrNull(16) ?: return null
        return 0xFF000000L or rgb
    }

    /**
     * Rule 21: Keep caption start and end.
     * - Same word count: every word keeps its own timestamps.
     * - Different count: spread new words over caption's span in proportion to letter count (min 120ms per word).
     */
    fun redistributeEditedWords(
        existingWords: List<Word>,
        rawEditedSentence: String
    ): List<Word> {
        val tokens = rawEditedSentence.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        if (existingWords.isEmpty()) {
            return tokens.mapIndexed { idx, tok ->
                val s = idx * 350L
                Word(text = tok, startMs = s, endMs = s + 320L)
            }
        }
        val spanStart = existingWords.minOf { it.startMs }
        val minPerWord = 120L
        val spanEnd = existingWords.maxOf { it.endMs }.coerceAtLeast(spanStart + tokens.size * minPerWord)
        if (tokens.size == existingWords.size) {
            return tokens.mapIndexed { idx, tok ->
                existingWords[idx].copy(text = tok, outsideClip = false)
            }
        }
        val totalSpan = (spanEnd - spanStart).coerceAtLeast(tokens.size * minPerWord)
        val fixedMinTotal = minPerWord * tokens.size
        var remainingExtra = (totalSpan - fixedMinTotal).coerceAtLeast(0L)
        val weights = tokens.map { tok -> tok.count { it.isLetterOrDigit() }.coerceAtLeast(1) }
        var remainingWeight = weights.sum().coerceAtLeast(1)

        // Match highlights by normalized token identity in order so highlights follow the edited words rather than cloning last word's style onto newly added tokens
        fun normTok(s: String): String = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
        val highlightedSources = existingWords.filter { it.style?.isKey == true || it.isSuggestedHighlight || it.style != null }
        val consumedSourceIndices = HashSet<Int>()

        val result = ArrayList<Word>(tokens.size)
        var cursor = spanStart
        for (idx in tokens.indices) {
            val dur = if (idx == tokens.lastIndex) {
                (spanEnd - cursor).coerceAtLeast(minPerWord)
            } else {
                val extraShare = if (remainingWeight > 0 && remainingExtra > 0L) {
                    ((remainingExtra * weights[idx].toDouble()) / remainingWeight.toDouble()).roundToLong()
                        .coerceIn(0L, remainingExtra)
                } else 0L
                remainingExtra -= extraShare
                remainingWeight -= weights[idx]
                minPerWord + extraShare
            }
            val wEnd = max(cursor + minPerWord, min(spanEnd - (tokens.lastIndex - idx) * minPerWord, cursor + dur))
            val tokNorm = normTok(tokens[idx])
            val matchedSrcIdx = if (tokNorm.isNotEmpty()) {
                highlightedSources.indexOfFirst { src ->
                    existingWords.indexOf(src) !in consumedSourceIndices && normTok(src.text) == tokNorm
                }
            } else -1
            val matchedWord = if (matchedSrcIdx >= 0) {
                val src = highlightedSources[matchedSrcIdx]
                consumedSourceIndices.add(existingWords.indexOf(src))
                src
            } else null

            result.add(
                Word(
                    text = tokens[idx],
                    startMs = cursor,
                    endMs = wEnd,
                    style = matchedWord?.style,
                    isSuggestedHighlight = matchedWord?.isSuggestedHighlight ?: false,
                    outsideClip = false
                )
            )
            cursor = wEnd
        }
        return result
    }
}
