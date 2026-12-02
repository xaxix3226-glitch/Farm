package com.example.domain.caption

import android.content.Context
import com.example.domain.model.ActiveWordMode
import com.example.domain.model.BackgroundMode
import com.example.domain.model.BoxOverride
import com.example.domain.model.CaptionBox
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.DisplayMode
import com.example.domain.model.ExitAnimation
import com.example.domain.model.GroupEntryAnimation
import com.example.domain.model.WordEntryAnimation
import com.example.domain.model.WordRevealMode
import com.example.util.FontRef
import com.example.util.FontRepository

/**
 * Built-in caption templates in Clip Farm (16 data-driven PDF templates + A/B style variants).
 * Adding a new template requires only adding a data entry to [TEMPLATES].
 */
object BuiltInTemplates {

    val CREATOR_CLEAN = CaptionTemplate(
        id = "creator_clean",
        name = "Creator Clean",
        fontRef = FontRef.INTER_BOLD,
        fontSize = 0.044f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFF3BE0C8,
        outlineColor = 0xFF0D0E11,
        outlineWidth = 0f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.006f,
        shadowDyRatio = 0.003f,
        shadowOpacity = 0.80f,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 100L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 90L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        wordFadeBetweenMs = 100L,
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFF3BE0C8,
            box = BoxOverride(enabled = false, mode = BackgroundMode.NONE)
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFFFD400,
            box = BoxOverride(
                enabled = true,
                mode = BackgroundMode.ROUNDED_BOX,
                color = 0xFF0D0E11,
                opacity = 0.72f,
                cornerRadius = 0.014f,
                padding = 0.020f
            )
        )
    )

    val BOLD_OUTLINE = CaptionTemplate(
        id = "bold_outline",
        name = "Bold Outline",
        fontRef = FontRef.ARCHIVO_BLACK_REGULAR,
        fontSize = 0.048f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFE14A,
        outlineColor = 0xFF000000,
        outlineWidth = 0.0065f,
        outlineRatioOfFontSize = 0.14f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.004f,
        shadowDyRatio = 0.003f,
        shadowOpacity = 0.70f,
        box = null,
        activeWord = ActiveWordMode.SCALE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 80L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        activePopScale = 1.12f,
        activeOvershootScale = 1.12f,
        activePopMs = 120L,
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFFFE14A,
            textCase = "ORIGINAL"
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFF3BE0C8,
            textCase = "UPPER"
        )
    )

    val BOXED_HIGHLIGHT = CaptionTemplate(
        id = "boxed_highlight",
        name = "Boxed Highlight",
        fontRef = FontRef.INTER_EXTRABOLD,
        fontSize = 0.044f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFF0D0E11,
        outlineColor = 0xFF0D0E11,
        outlineWidth = 0.001f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.005f,
        shadowDyRatio = 0.003f,
        shadowOpacity = 0.75f,
        box = CaptionBox(
            color = 0xFFFFD400,
            cornerRadius = 0.010f,
            paddingHorizontal = 0.016f,
            paddingVertical = 0.006f,
            mode = BackgroundMode.NONE,
            opacity = 1.0f
        ),
        activeWord = ActiveWordMode.BOX,
        groupEntry = GroupEntryAnimation.SOFT_POP,
        entryMs = 120L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 90L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        slidingActiveBoxMs = 100L,
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFF0D0E11,
            box = BoxOverride(enabled = false, mode = BackgroundMode.NONE, color = 0xFFFFD400)
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFFFFFFF,
            box = BoxOverride(enabled = false, mode = BackgroundMode.NONE, color = 0xFFFF3B30)
        )
    )

    val KARAOKE = CaptionTemplate(
        id = "karaoke",
        name = "Karaoke",
        fontRef = FontRef.MONTSERRAT_EXTRABOLD,
        fontSize = 0.045f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        inactiveTextOpacity = 0.55f,
        highlightColor = 0xFFFFD400,
        outlineColor = 0xFF0D0E11,
        outlineWidth = 0.003f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.005f,
        shadowDyRatio = 0.003f,
        shadowOpacity = 0.75f,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 100L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 80L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        karaokeSweep = true,
        keepSpokenColored = true,
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFFFD400
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFF19D3FF
        )
    )

    val POP_SCALE = CaptionTemplate(
        id = "pop_scale",
        name = "Pop Scale",
        fontRef = FontRef.POPPINS_EXTRABOLD,
        fontSize = 0.046f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFF5FA8,
        outlineColor = 0xFF3B1053,
        outlineWidth = 0.0055f,
        outlineRatioOfFontSize = 0.12f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.005f,
        shadowDyRatio = 0.003f,
        shadowOpacity = 0.75f,
        box = null,
        activeWord = ActiveWordMode.SCALE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 90L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.POP,
        activePopScale = 1.25f,
        activeOvershootScale = 1.30f,
        activePopMs = 120L,
        variantA = CaptionStyleOverrides(
            highlightColor = 0xFFFF5FA8,
            outlineColor = 0xFF3B1053
        ),
        variantB = CaptionStyleOverrides(
            highlightColor = 0xFFFFE14A,
            outlineColor = 0xFF0E1A40
        )
    )

    val NEON_GLOW = CaptionTemplate(
        id = "neon_glow",
        name = "Neon Glow",
        fontRef = FontRef.INTER_SEMIBOLD,
        fontSize = 0.045f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFF19D3FF,
        outlineColor = 0xFF000000,
        outlineWidth = 0f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.005f,
        shadowDyRatio = 0.002f,
        shadowOpacity = 0.65f,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 100L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        wordFadeBetweenMs = 120L,
        defaultGlowEnabled = true,
        defaultGlowColor = 0xFF19D3FF,
        defaultGlowStrength = 70f,
        activeGlowOnly = true,
        variantA = CaptionStyleOverrides(
            highlightColor = 0xFF19D3FF,
            glowEnabled = true,
            glowColor = 0xFF19D3FF,
            glowStrength = 70f
        ),
        variantB = CaptionStyleOverrides(
            highlightColor = 0xFFC084FC,
            glowEnabled = true,
            glowColor = 0xFFC084FC,
            glowStrength = 78f
        )
    )

    val GRADIENT_FILL = CaptionTemplate(
        id = "gradient_fill",
        name = "Gradient Fill",
        fontRef = FontRef.ARCHIVO_BLACK_REGULAR,
        fontSize = 0.047f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFF7A1A,
        outlineColor = 0xFF000000,
        outlineWidth = 0.003f,
        outlineRatioOfFontSize = 0.07f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.004f,
        shadowDyRatio = 0.003f,
        shadowOpacity = 0.70f,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 90L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        wordFadeBetweenMs = 100L,
        gradientTopColor = 0xFFFFF04A,
        gradientBottomColor = 0xFFFF7A1A,
        variantA = CaptionStyleOverrides(
            highlightColor = 0xFFFF7A1A,
            emphasisColor = 0xFFFFF04A
        ),
        variantB = CaptionStyleOverrides(
            highlightColor = 0xFF3B82F6,
            emphasisColor = 0xFF56F0C8
        )
    )

    val MINIMAL_LOWERCASE = CaptionTemplate(
        id = "minimal_lowercase",
        name = "Minimal Lowercase",
        fontRef = FontRef.DM_SANS_MEDIUM,
        fontSize = 0.036f,
        allCaps = false,
        lowercaseOnly = true,
        textColor = 0xFFFFFFFF,
        inactiveTextOpacity = 0.55f,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0xFF0D0E11,
        outlineWidth = 0f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.006f,
        shadowDyRatio = 0.002f,
        shadowOpacity = 0.72f,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 140L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 120L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        wordFadeBetweenMs = 150L,
        variantA = CaptionStyleOverrides(
            textCase = "LOWER",
            box = BoxOverride(enabled = false, mode = BackgroundMode.NONE)
        ),
        variantB = CaptionStyleOverrides(
            textCase = "LOWER",
            textColor = 0xFFFFF7E6,
            box = BoxOverride(
                enabled = true,
                mode = BackgroundMode.ROUNDED_BOX,
                color = 0xFF16181D,
                opacity = 0.70f,
                cornerRadius = 0.018f,
                padding = 0.018f
            )
        )
    )

    val IMPACT_CAPS = CaptionTemplate(
        id = "impact_caps",
        name = "Impact Caps",
        fontRef = FontRef.ANTON_REGULAR,
        fontSize = 0.052f,
        allCaps = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFF3B30,
        outlineColor = 0xFF000000,
        outlineWidth = 0f,
        shadow = true,
        shadowSoft = false,
        shadowBlurRatio = 0f,
        shadowDxRatio = 0.004f,
        shadowDyRatio = 0.005f,
        shadowOpacity = 0.95f,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        hardCutMs = 60L,
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFFF3B30,
            outlineWidth = 0f
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFFFE14A,
            outlineWidth = 0.005f
        )
    )

    val STACKED_KEY_WORD = CaptionTemplate(
        id = "stacked_key_word",
        name = "Stacked Key Word",
        fontRef = FontRef.MONTSERRAT_EXTRABOLD,
        fontSize = 0.044f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFB66CFF,
        outlineColor = 0xFF0D0E11,
        outlineWidth = 0.004f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.005f,
        shadowDyRatio = 0.003f,
        shadowOpacity = 0.78f,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 120L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 80L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.FADE,
        stackedKeyWord = true,
        keyWordScaleFactor = 2.0f,
        entryStartScale = 0.80f,
        activePopMs = 150L,
        wordFadeBetweenMs = 120L,
        variantA = CaptionStyleOverrides(
            highlightColor = 0xFFB66CFF,
            emphasisColor = 0xFFB66CFF
        ),
        variantB = CaptionStyleOverrides(
            highlightColor = 0xFFFFE14A,
            emphasisColor = 0xFFFFE14A
        )
    )

    val TYPEWRITER = CaptionTemplate(
        id = "typewriter",
        name = "Typewriter",
        fontRef = FontRef.JETBRAINS_MONO_BOLD,
        fontSize = 0.040f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0xFF0D0E0C,
        outlineWidth = 0f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.003f,
        shadowDyRatio = 0.002f,
        shadowOpacity = 0.75f,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.NONE,
        displayMode = DisplayMode.TYPEWRITER,
        typewriterEffect = true,
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            box = BoxOverride(enabled = false, mode = BackgroundMode.NONE)
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFF5BE49B,
            box = BoxOverride(
                enabled = true,
                mode = BackgroundMode.BOX_FULL_LINE,
                color = 0xFF0A0E12,
                opacity = 0.84f,
                cornerRadius = 0.004f,
                padding = 0.018f
            )
        )
    )

    val SLIDE_UP = CaptionTemplate(
        id = "slide_up",
        name = "Slide-up",
        fontRef = FontRef.INTER_BOLD,
        fontSize = 0.044f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0xFF0D0E11,
        outlineWidth = 0f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.005f,
        shadowDyRatio = 0.003f,
        shadowOpacity = 0.78f,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 80L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.SLIDE_UP,
        wordSlideUpPx = 14f,
        activePopMs = 140L,
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            activeWordStyle = ActiveWordMode.NONE,
            box = BoxOverride(enabled = false, mode = BackgroundMode.NONE)
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFF3BE0C8,
            activeWordStyle = ActiveWordMode.COLOR,
            box = BoxOverride(
                enabled = true,
                mode = BackgroundMode.ROUNDED_BOX,
                color = 0xFF16181D,
                opacity = 0.76f,
                cornerRadius = 0.014f,
                padding = 0.018f
            )
        )
    )

    val STICKER = CaptionTemplate(
        id = "sticker",
        name = "Sticker",
        fontRef = FontRef.POPPINS_EXTRABOLD,
        fontSize = 0.042f,
        allCaps = false,
        textColor = 0xFF0D0E11,
        highlightColor = 0xFF0D0E11,
        outlineColor = 0xFF0D0E11,
        outlineWidth = 0f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.006f,
        shadowDyRatio = 0.004f,
        shadowOpacity = 0.65f,
        box = CaptionBox(
            color = 0xFFFFFFFF,
            cornerRadius = 0.014f,
            paddingHorizontal = 0.016f,
            paddingVertical = 0.007f,
            mode = BackgroundMode.PER_WORD_BOX,
            opacity = 1.0f
        ),
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 80L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.POP,
        entryStartScale = 0.80f,
        entryBounce = true,
        activePopMs = 120L,
        tiltDeg = 3f,
        variantA = CaptionStyleOverrides(
            textColor = 0xFF0D0E11,
            box = BoxOverride(
                enabled = true,
                mode = BackgroundMode.PER_WORD_BOX,
                color = 0xFFFFFFFF,
                opacity = 1.0f,
                cornerRadius = 0.014f,
                padding = 0.016f
            )
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFF0D0E11,
            box = BoxOverride(
                enabled = true,
                mode = BackgroundMode.PER_WORD_BOX,
                color = 0xFFFFD400,
                opacity = 1.0f,
                cornerRadius = 0.014f,
                padding = 0.016f
            )
        )
    )

    val RETRO_COMIC = CaptionTemplate(
        id = "retro_comic",
        name = "Retro Comic",
        fontRef = FontRef.BANGERS_REGULAR,
        fontSize = 0.052f,
        allCaps = true,
        textColor = 0xFFFFE14A,
        highlightColor = 0xFFFF5A3C,
        outlineColor = 0xFF000000,
        outlineWidth = 0.007f,
        outlineRatioOfFontSize = 0.14f,
        shadow = true,
        shadowSoft = false,
        shadowBlurRatio = 0f,
        shadowDxRatio = 0.005f,
        shadowDyRatio = 0.006f,
        shadowOpacity = 1.0f,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 80L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.POP,
        tiltDeg = -3f,
        wobbleDeg = 3f,
        wobbleMs = 140L,
        activePopScale = 1.08f,
        activeOvershootScale = 1.12f,
        activePopMs = 140L,
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFE14A,
            highlightColor = 0xFFFF5A3C
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFFFE14A
        )
    )

    val EDITORIAL_ITALIC = CaptionTemplate(
        id = "editorial_italic",
        name = "Editorial Italic",
        fontRef = FontRef.PLAYFAIR_DISPLAY_BOLD_ITALIC,
        fontSize = 0.043f,
        allCaps = false,
        lowercaseOnly = true,
        textColor = 0xFFFFF7E6,
        highlightColor = 0xFFFFB86B,
        outlineColor = 0xFF0D0E11,
        outlineWidth = 0f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.009f,
        shadowDyRatio = 0.003f,
        shadowOpacity = 0.88f,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 160L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 120L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        wordFadeBetweenMs = 160L,
        variantA = CaptionStyleOverrides(
            textCase = "LOWER",
            textColor = 0xFFFFF7E6,
            highlightColor = 0xFFFFB86B
        ),
        variantB = CaptionStyleOverrides(
            textCase = "TITLE",
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFE6C27A
        )
    )

    val CALM_SINGLE_WORD = CaptionTemplate(
        id = "calm_single_word",
        name = "Calm Single Word",
        fontRef = FontRef.INTER_EXTRABOLD,
        fontSize = 0.056f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0xFF0D0E11,
        outlineWidth = 0f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.007f,
        shadowDyRatio = 0.003f,
        shadowOpacity = 0.78f,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 80L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 80L,
        maxWords = 1,
        maxLines = 1,
        groupMode = CaptionGroupMode.SINGLE_WORD,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.FADE,
        samplePhrase = "Works",
        wordFadeBetweenMs = 80L,
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            glowEnabled = false
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFF7E6,
            glowEnabled = true,
            glowColor = 0xFFFFFFFF,
            glowStrength = 45f
        )
    )

    // Compatibility aliases for existing saved projects & legacy tests
    @Deprecated("Use CALM_SINGLE_WORD", ReplaceWith("CALM_SINGLE_WORD"))
    val SINGLE_WORD_CALM: CaptionTemplate = CALM_SINGLE_WORD

    @Deprecated("Use BOLD_OUTLINE", ReplaceWith("BOLD_OUTLINE"))
    val SINGLE_WORD_BOLD: CaptionTemplate = BOLD_OUTLINE

    @Deprecated("Use STACKED_KEY_WORD", ReplaceWith("STACKED_KEY_WORD"))
    val TYPOGRAPHIC: CaptionTemplate = STACKED_KEY_WORD

    @Deprecated("Use POP_SCALE", ReplaceWith("POP_SCALE"))
    val POP: CaptionTemplate = POP_SCALE

    @Deprecated("Use BOLD_OUTLINE", ReplaceWith("BOLD_OUTLINE"))
    val BIG_IMPACT: CaptionTemplate = BOLD_OUTLINE

    @Deprecated("Use BOXED_HIGHLIGHT", ReplaceWith("BOXED_HIGHLIGHT"))
    val HIGHLIGHT_BOX: CaptionTemplate = BOXED_HIGHLIGHT

    @Deprecated("Use CREATOR_CLEAN", ReplaceWith("CREATOR_CLEAN"))
    val CLASSIC_SUBTITLE: CaptionTemplate = CREATOR_CLEAN

    @Deprecated("Use NEON_GLOW", ReplaceWith("NEON_GLOW"))
    val NEON: CaptionTemplate = NEON_GLOW

    @Deprecated("Use RETRO_COMIC", ReplaceWith("RETRO_COMIC"))
    val COMIC: CaptionTemplate = RETRO_COMIC

    @Deprecated("Use EDITORIAL_ITALIC", ReplaceWith("EDITORIAL_ITALIC"))
    val EDITORIAL: CaptionTemplate = EDITORIAL_ITALIC

    /**
     * Exact 16 built-in templates from the Clip Farm Caption Design Guide.
     */
    val TEMPLATES: List<CaptionTemplate> = listOf(
        CREATOR_CLEAN,
        BOLD_OUTLINE,
        BOXED_HIGHLIGHT,
        KARAOKE,
        POP_SCALE,
        NEON_GLOW,
        GRADIENT_FILL,
        MINIMAL_LOWERCASE,
        IMPACT_CAPS,
        STACKED_KEY_WORD,
        TYPEWRITER,
        SLIDE_UP,
        STICKER,
        RETRO_COMIC,
        EDITORIAL_ITALIC,
        CALM_SINGLE_WORD
    )

    val ALL_TEMPLATES: List<CaptionTemplate> = TEMPLATES

    private val LEGACY_ID_ALIASES = mapOf(
        "classic_subtitle" to CREATOR_CLEAN,
        "mystery_reveal" to CREATOR_CLEAN,
        "headline_pro" to CREATOR_CLEAN,
        "highlight_box" to BOXED_HIGHLIGHT,
        "pill" to BOXED_HIGHLIGHT,
        "banner" to SLIDE_UP,
        "quote_card" to EDITORIAL_ITALIC,
        "bounce_talk" to POP_SCALE,
        "pop" to POP_SCALE,
        "yellow_keyword" to BOLD_OUTLINE,
        "big_impact" to BOLD_OUTLINE,
        "single_word_bold" to BOLD_OUTLINE,
        "marker" to RETRO_COMIC,
        "comic" to RETRO_COMIC,
        "neon" to NEON_GLOW,
        "editorial" to EDITORIAL_ITALIC,
        "typographic" to STACKED_KEY_WORD,
        "single_word_calm" to CALM_SINGLE_WORD
    )

    fun getById(id: String): CaptionTemplate {
        return TEMPLATES.find { it.id == id }
            ?: LEGACY_ID_ALIASES[id]
            ?: CREATOR_CLEAN
    }

    fun variantDefaults(template: CaptionTemplate, variantId: String): CaptionStyleOverrides {
        return if (variantId.equals("B", ignoreCase = true)) template.variantB else template.variantA
    }

    /**
     * Returns the fontRef for each template using fonts guaranteed available in [FontRepository].
     */
    fun preferredWeightRef(template: CaptionTemplate): String = template.fontRef

    fun resolveFontRef(
        context: Context,
        template: CaptionTemplate,
        reportMissing: Boolean = true
    ): String {
        return FontRepository.resolveTemplateFontId(context, template, reportMissing)
    }
}
