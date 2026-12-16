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
import com.example.domain.model.ShadowOverride
import com.example.domain.model.WordEntryAnimation
import com.example.domain.model.WordRevealMode
import com.example.util.FontRef
import com.example.util.FontRepository

/**
 * Built-in caption templates in Clip Farm (16 data-driven PDF templates + A/B style variants).
 * Adding a new template requires only adding a data entry to [TEMPLATES].
 */
object BuiltInTemplates {

    const val BUILD_UP_FADE_ID = "build_up_fade"
    const val BUILD_UP_FADE_RED_COLOR = 0xFFFF3B30L
    const val BUILD_UP_FADE_GREEN_COLOR = 0xFF22C55EL
    const val CLEAN_SUBTITLE_ID = "clean_subtitle"
    const val TIGHT_WORD_ID = "tight_word"

    val TIGHT_WORD_READABILITY_SHADOW = ShadowOverride(
        color = 0xFF000000L,
        opacity = 0.65f,
        blur = 0.008f,
        dx = 0f,
        dy = 0.003f
    )

    val PLAIN_PHRASE = CaptionTemplate(
        id = "plain_phrase",
        name = "Plain Phrase",
        fontRef = FontRef.INTER_BOLD,
        fontSize = 0.046f,
        allCaps = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0xFF000000,
        outlineWidth = 0.005f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.005f,
        shadowDyRatio = 0.003f,
        shadowOpacity = 0.80f,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        maxWords = 6,
        maxLines = 2,
        groupMode = CaptionGroupMode.PHRASE,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        activePopScale = 1.0f,
        activeOvershootScale = 1.0f,
        wobbleDeg = 0f,
        defaultPositionY = 0.32f,
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            outlineColor = 0xFF000000
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            outlineColor = 0xFF16181D
        )
    )

    val PHRASE_HIGHLIGHT = CaptionTemplate(
        id = "phrase_highlight",
        name = "Phrase Highlight",
        fontRef = FontRef.INTER_BOLD,
        fontSize = 0.046f,
        allCaps = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFD400,
        outlineColor = 0xFF000000,
        outlineWidth = 0.005f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.005f,
        shadowDyRatio = 0.003f,
        shadowOpacity = 0.80f,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        maxWords = 6,
        maxLines = 2,
        groupMode = CaptionGroupMode.PHRASE,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        activePopScale = 1.0f,
        activeOvershootScale = 1.0f,
        wobbleDeg = 0f,
        defaultPositionY = 0.32f,
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFFFD400,
            outlineColor = 0xFF000000
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFFFE14A,
            outlineColor = 0xFF000000
        )
    )

    val PHRASE_BOX = CaptionTemplate(
        id = "phrase_box",
        name = "Phrase Box",
        fontRef = FontRef.INTER_BOLD,
        fontSize = 0.046f,
        allCaps = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0x00000000,
        outlineWidth = 0f,
        shadow = false,
        box = CaptionBox(
            color = 0xFF000000,
            cornerRadius = 0.012f,
            paddingHorizontal = 0.024f,
            paddingVertical = 0.010f,
            mode = BackgroundMode.ROUNDED_BOX,
            opacity = 1.0f
        ),
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        maxWords = 6,
        maxLines = 2,
        groupMode = CaptionGroupMode.PHRASE,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        activePopScale = 1.0f,
        activeOvershootScale = 1.0f,
        wobbleDeg = 0f,
        defaultPositionY = 0.32f,
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            box = BoxOverride(enabled = true, color = 0xFF000000, opacity = 1.0f, mode = BackgroundMode.ROUNDED_BOX)
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            box = BoxOverride(enabled = true, color = 0xFF16181D, opacity = 0.95f, mode = BackgroundMode.ROUNDED_BOX)
        )
    )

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

    // =========================================================================
    // 12 PDF Spec Caption Templates (Packs 1, 2, 3)
    // =========================================================================

    val YELLOW_WORD_HIGHLIGHT = CaptionTemplate(
        id = "yellow_word_highlight",
        name = "Yellow Word Highlight",
        fontRef = FontRef.POPPINS_EXTRABOLD,
        fontSize = 0.050f,
        sizeUsesFrameWidth = true,
        allCaps = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFF5E600,
        outlineColor = 0xFF000000,
        outlineWidth = 0.011f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.012f,
        shadowDxRatio = 0f,
        shadowDyRatio = 0.006f,
        shadowOpacity = 0.60f,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        minWords = 2,
        maxWords = 4,
        maxLines = 1,
        maxWidthFraction = 0.84f,
        pauseSplitMs = 350L,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        defaultPositionY = 0.72f,
        usesPdfTimingSpec = true,
        groupLeadInMs = 0L,
        exitHoldMs = 120L,
        instantExitNextPhrase = true,
        samplePhrase = "KNOW WHICH ONE",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFF5E600
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFF19E3F2
        )
    )

    val ROUNDED_POP_WORD = CaptionTemplate(
        id = "rounded_pop_word",
        name = "Rounded Pop Word",
        fontRef = FontRef.FREDOKA_SEMIBOLD,
        fontSize = 0.085f,
        sizeUsesFrameWidth = true,
        allCaps = false,
        lowercaseOnly = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0xFF9A9A9A,
        outlineWidth = 0.004f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.008f,
        shadowDxRatio = 0.004f,
        shadowDyRatio = 0.010f,
        shadowOpacity = 0.60f,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 150L,
        minWords = 1,
        maxWords = 1,
        maxLines = 1,
        groupMode = CaptionGroupMode.SINGLE_WORD,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.POP,
        defaultPositionY = 0.65f,
        usesPdfTimingSpec = true,
        useExactBezierEasing = true,
        stripAllPunctuationExceptApostrophes = true,
        groupLeadInMs = 0L,
        popScaleStart = 0.85f,
        popScalePeak = 1.05f,
        popPhase1Ms = 66L,
        popPhase2Ms = 67L,
        popPhase2EaseInOut = false,
        singleWordFadePauseThresholdMs = 400L,
        singleWordFadeDelayMs = 100L,
        exitFadeMs = 150L,
        instantExitNextPhrase = true,
        samplePhrase = "anything",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            outlineColor = 0xFF9A9A9A
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFF5E600,
            outlineColor = 0xFF4A4A4A
        )
    )

    val CYAN_HEAVY_CAPS = CaptionTemplate(
        id = "cyan_heavy_caps",
        name = "Cyan Heavy Caps",
        fontRef = FontRef.MONTSERRAT_BLACK,
        fontSize = 0.062f,
        sizeUsesFrameWidth = true,
        allCaps = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFF19E3F2,
        outlineColor = 0xFF000000,
        outlineWidth = 0.016f,
        shadow = true,
        shadowSoft = false,
        shadowBlurRatio = 0f,
        shadowDxRatio = 0.008f,
        shadowDyRatio = 0.008f,
        shadowOpacity = 1.0f,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        minWords = 1,
        maxWords = 3,
        maxLines = 1,
        maxWidthFraction = 0.84f,
        pauseSplitMs = 250L,
        allowOneWordPhrase = true,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        defaultPositionY = 0.78f,
        usesPdfTimingSpec = true,
        groupLeadInMs = 0L,
        exitHoldMs = 100L,
        instantExitNextPhrase = true,
        samplePhrase = "WE CAN DELIVER",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFF19E3F2
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFF5E600
        )
    )

    val GREEN_BOX_HIGHLIGHT = CaptionTemplate(
        id = "green_box_highlight",
        name = "Green Box Highlight",
        fontRef = FontRef.MONTSERRAT_BLACK,
        fontSize = 0.062f,
        sizeUsesFrameWidth = true,
        lineHeightMultiplier = 1.18f,
        allCaps = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0xFF000000,
        outlineWidth = 0.006f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.010f,
        shadowDxRatio = 0f,
        shadowDyRatio = 0.006f,
        shadowOpacity = 0.70f,
        box = CaptionBox(
            color = 0xFF1ED628,
            cornerRadius = 0.011f,
            paddingHorizontal = 0.0074f,
            paddingVertical = 0f,
            mode = BackgroundMode.NONE,
            opacity = 1.0f
        ),
        boxCornerRadiusOfFontSize = 0.18f,
        boxPadHOfFontSize = 0.12f,
        boxPadVOfFontSize = 0f,
        boxGlowRadiusWidth = 0.012f,
        boxGlowColor = 0xFF1ED628,
        boxGlowOpacity = 0.60f,
        activeWord = ActiveWordMode.BOX,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        minWords = 2,
        maxWords = 4,
        maxLines = 2,
        maxWidthFraction = 0.84f,
        preferBalancedTwoLinesForThreePlusWords = true,
        pauseSplitMs = 350L,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        slidingActiveBoxMs = 100L,
        slidingBoxUseEaseInOut = true,
        slidingBoxCrossLineFadeMs = 60L,
        defaultPositionY = 0.70f,
        usesPdfTimingSpec = true,
        useExactBezierEasing = true,
        groupLeadInMs = 0L,
        exitHoldMs = 120L,
        instantExitNextPhrase = true,
        samplePhrase = "THE QUICK BROWN FOX",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFFFFFFF,
            box = BoxOverride(enabled = false, mode = BackgroundMode.NONE, color = 0xFF1ED628)
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFFFFFFF,
            box = BoxOverride(enabled = false, mode = BackgroundMode.NONE, color = 0xFF19E3F2)
        )
    )

    val NEON_YELLOW_WORD = CaptionTemplate(
        id = "neon_yellow_word",
        name = "Neon Yellow Word",
        fontRef = FontRef.MONTSERRAT_BLACK,
        fontSize = 0.095f,
        sizeUsesFrameWidth = true,
        allCaps = true,
        textColor = 0xFFFFF028,
        highlightColor = 0xFFFFF028,
        outlineColor = 0xFF000000,
        outlineWidth = 0f,
        shadow = false,
        shadowSoft = false,
        shadowBlurRatio = 0f,
        shadowDxRatio = 0f,
        shadowDyRatio = 0f,
        shadowOpacity = 0f,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 120L,
        minWords = 1,
        maxWords = 1,
        maxLines = 1,
        groupMode = CaptionGroupMode.SINGLE_WORD,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.FADE,
        defaultPositionY = 0.60f,
        usesPdfTimingSpec = true,
        useExactBezierEasing = true,
        stripAllPunctuationExceptApostrophes = true,
        groupLeadInMs = 0L,
        defaultGlowEnabled = true,
        defaultGlowColor = 0xFFFFE600,
        defaultGlowStrength = 100f,
        multiGlowRampMs = 180L,
        multiGlowDimColor = 0xFF8A8420,
        multiGlowLayer1RadiusWidth = 0.010f,
        multiGlowLayer1Color = 0xFFFFE600,
        multiGlowLayer1Opacity = 1.0f,
        multiGlowLayer2RadiusWidth = 0.030f,
        multiGlowLayer2Color = 0xFFFFCD00,
        multiGlowLayer2Opacity = 0.80f,
        multiGlowLayer3RadiusWidth = 0.070f,
        multiGlowLayer3Color = 0xFFFFAA00,
        multiGlowLayer3Opacity = 0.50f,
        singleWordFadePauseThresholdMs = 300L,
        singleWordFadeDelayMs = 0L,
        exitFadeMs = 120L,
        instantExitNextPhrase = true,
        samplePhrase = "STYLE",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFF028,
            glowEnabled = true,
            glowColor = 0xFFFFE600
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFF19E3F2,
            glowEnabled = true,
            glowColor = 0xFF19E3F2
        )
    )

    val TYPEWRITER_YELLOW_CURSOR = CaptionTemplate(
        id = "typewriter_yellow_cursor",
        name = "Typewriter with Yellow Cursor",
        fontRef = FontRef.MONTSERRAT_EXTRABOLD,
        fontSize = 0.040f,
        sizeUsesFrameWidth = true,
        defaultLetterSpacingEm = 0.02f,
        allCaps = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFF5E600,
        typewriterDoneColor = 0xFFFFFFFF,
        outlineColor = 0xFF000000,
        outlineWidth = 0f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.010f,
        shadowDxRatio = 0f,
        shadowDyRatio = 0.004f,
        shadowOpacity = 0.70f,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        minWords = 1,
        maxWords = 4,
        maxLines = 2,
        maxCharsPerLineOverride = 28,
        allowOneWordPhrase = true,
        pauseSplitMs = 350L,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.NONE,
        displayMode = DisplayMode.TYPEWRITER,
        typewriterEffect = true,
        typewriterMinMsPerChar = 30L,
        typewriterCursorBlinkMs = 400L,
        typewriterExitHoldMs = 300L,
        typewriterStartWithZeroChars = true,
        defaultPositionY = 0.70f,
        usesPdfTimingSpec = true,
        groupLeadInMs = 0L,
        exitHoldMs = 300L,
        instantExitNextPhrase = true,
        samplePhrase = "THE QUICK BROWN FOX",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFF5E600
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFF19E3F2
        )
    )

    val CHROME_GLOW_REVEAL = CaptionTemplate(
        id = "chrome_glow_reveal",
        name = "Chrome Glow Reveal",
        fontRef = FontRef.ARCHIVO_BLACK_REGULAR,
        fontSize = 0.070f,
        sizeUsesFrameWidth = true,
        lineHeightMultiplier = 1.10f,
        skewDeg = 8f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        gradientTopColor = 0xFFFFFFFF,
        gradientBottomColor = 0xFFB9BCC2,
        gradientOnAllWords = true,
        outlineColor = 0xFF000000,
        outlineWidth = 0f,
        shadow = false,
        shadowSoft = false,
        shadowBlurRatio = 0f,
        shadowDxRatio = 0f,
        shadowDyRatio = 0f,
        shadowOpacity = 0f,
        box = null,
        defaultGlowEnabled = true,
        defaultGlowColor = 0xFFFFFFFF,
        defaultGlowStrength = 85f,
        activeGlowOnly = false,
        glowRadiusWidth = 0.020f,
        glowOpacity = 0.85f,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 150L,
        minWords = 2,
        maxWords = 4,
        maxLines = 2,
        maxCharsPerLineOverride = 14,
        pauseSplitMs = 350L,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.FADE,
        wordEnterDurMs = 250L,
        wordEnterBlurWidthFraction = 0.025f,
        wordEnterAlphaStart = 0.30f,
        wordEnterScaleStart = 1.10f,
        defaultPositionY = 0.62f,
        usesPdfTimingSpec = true,
        useExactBezierEasing = true,
        groupLeadInMs = 0L,
        exitHoldMs = 150L,
        exitFadeMs = 150L,
        instantExitNextPhrase = true,
        samplePhrase = "The quick brown",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            glowEnabled = true,
            glowColor = 0xFFFFFFFF
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFE2E8F0,
            glowEnabled = true,
            glowColor = 0xFF93C5FD
        )
    )

    val RED_GLITCH_SPOTLIGHT = CaptionTemplate(
        id = "red_glitch_spotlight",
        name = "Red Glitch Spotlight",
        fontRef = FontRef.ANTON_REGULAR,
        fontSize = 0.085f,
        sizeUsesFrameWidth = true,
        defaultLetterSpacingEm = 0.03f,
        allCaps = true,
        textColor = 0xFFE8113C,
        highlightColor = 0xFFE8113C,
        glitchColor = 0xFFFFFFFF,
        outlineColor = 0xFF000000,
        outlineWidth = 0f,
        shadow = false,
        shadowSoft = false,
        shadowBlurRatio = 0f,
        shadowDxRatio = 0f,
        shadowDyRatio = 0f,
        shadowOpacity = 0f,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 150L,
        minWords = 1,
        maxWords = 2,
        maxLines = 1,
        allowOneWordPhrase = true,
        pauseSplitMs = 350L,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.NONE,
        glitchRevealMinMsPerChar = 40L,
        glitchWindowMs = 66L,
        glitchTopFraction = 0.60f,
        glitchShiftWidthFraction = 0.012f,
        spotlightEnabled = true,
        spotlightDiameterWidthFraction = 0.34f,
        spotlightActiveOpacity = 0.85f,
        spotlightIdleOpacity = 0.30f,
        spotlightFadeStopFraction = 0.70f,
        defaultPositionY = 0.62f,
        usesPdfTimingSpec = true,
        groupLeadInMs = 0L,
        exitHoldMs = 150L,
        exitFadeMs = 150L,
        instantExitNextPhrase = true,
        samplePhrase = "THE QUICK",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFE8113C,
            highlightColor = 0xFFE8113C
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFF19E3F2,
            highlightColor = 0xFF19E3F2
        )
    )

    val BLUR_IN_HEAVY_WORD = CaptionTemplate(
        id = "blur_in_heavy_word",
        name = "Blur-In Heavy Word",
        fontRef = FontRef.MONTSERRAT_BLACK,
        fontSize = 0.130f,
        sizeUsesFrameWidth = true,
        defaultLetterSpacingEm = -0.01f,
        allCaps = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0xFF000000,
        outlineWidth = 0f,
        shadow = false,
        shadowSoft = false,
        shadowBlurRatio = 0f,
        shadowDxRatio = 0f,
        shadowDyRatio = 0f,
        shadowOpacity = 0f,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        minWords = 1,
        maxWords = 1,
        maxLines = 1,
        groupMode = CaptionGroupMode.SINGLE_WORD,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.FADE,
        wordEnterDurMs = 160L,
        wordEnterBlurWidthFraction = 0.050f,
        wordEnterAlphaStart = 0.20f,
        wordEnterScaleStart = 1.0f,
        wordExitBlurWidthFraction = 0.020f,
        singleWordFadePauseThresholdMs = 300L,
        singleWordFadeDelayMs = 0L,
        exitFadeMs = 100L,
        defaultPositionY = 0.62f,
        usesPdfTimingSpec = true,
        useExactBezierEasing = true,
        stripAllPunctuationExceptApostrophes = true,
        groupLeadInMs = 0L,
        instantExitNextPhrase = true,
        samplePhrase = "QUICK",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFF5E600
        )
    )

    val HANDWRITTEN_UNDERLINE = CaptionTemplate(
        id = "handwritten_underline",
        name = "Handwritten Underline",
        fontRef = FontRef.MONTSERRAT_SEMIBOLD_ITALIC,
        fontSize = 0.050f,
        sizeUsesFrameWidth = true,
        defaultLetterSpacingEm = 0.04f,
        allCaps = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0xFF000000,
        outlineWidth = 0f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.010f,
        shadowDxRatio = 0f,
        shadowDyRatio = 0.004f,
        shadowOpacity = 0.80f,
        box = null,
        activeWord = ActiveWordMode.UNDERLINE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        minWords = 2,
        maxWords = 5,
        maxLines = 1,
        maxWidthFraction = 0.84f,
        pauseSplitMs = 350L,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.FADE,
        wordFadeInDurMs = 80L,
        underlineLinearOverWordDuration = true,
        underlineHeightOfFontSize = 0.07f,
        underlineOffsetBelowBaselineOfFontSize = 0.12f,
        defaultPositionY = 0.68f,
        usesPdfTimingSpec = true,
        groupLeadInMs = 0L,
        exitHoldMs = 150L,
        instantExitNextPhrase = true,
        samplePhrase = "THE QUICK BROWN FOX",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFFFFFFF
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = 0xFFF5E600
        )
    )

    val BOUNCY_BLACK_WORD = CaptionTemplate(
        id = "bouncy_black_word",
        name = "Bouncy Black Word",
        fontRef = FontRef.MONTSERRAT_BLACK,
        fontSize = 0.120f,
        sizeUsesFrameWidth = true,
        allCaps = false,
        lowercaseOnly = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0xFF000000,
        outlineWidth = 0f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.014f,
        shadowDxRatio = 0.004f,
        shadowDyRatio = 0.012f,
        shadowOpacity = 0.75f,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        minWords = 1,
        maxWords = 1,
        maxLines = 1,
        groupMode = CaptionGroupMode.SINGLE_WORD,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.POP,
        defaultPositionY = 0.62f,
        usesPdfTimingSpec = true,
        useExactBezierEasing = true,
        stripAllPunctuationExceptApostrophes = true,
        groupLeadInMs = 0L,
        popScaleStart = 0.60f,
        popScalePeak = 1.08f,
        popPhase1Ms = 90L,
        popPhase2Ms = 90L,
        popPhase2EaseInOut = true,
        singleWordFadePauseThresholdMs = 400L,
        singleWordFadeDelayMs = 100L,
        exitFadeMs = 100L,
        instantExitNextPhrase = true,
        samplePhrase = "fox",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFF5E600
        )
    )

    val NAVY_ON_WHITE_HALO = CaptionTemplate(
        id = "navy_on_white_halo",
        name = "Navy on White Halo",
        fontRef = FontRef.MONTSERRAT_EXTRABOLD,
        fontSize = 0.050f,
        sizeUsesFrameWidth = true,
        lineHeightMultiplier = 1.15f,
        allCaps = true,
        textColor = 0xFF14234F,
        highlightColor = 0xFF14234F,
        outlineColor = 0xFF000000,
        outlineWidth = 0f,
        shadow = false,
        shadowSoft = false,
        shadowBlurRatio = 0f,
        shadowDxRatio = 0f,
        shadowDyRatio = 0f,
        shadowOpacity = 0f,
        box = null,
        haloEnabled = true,
        haloWidthFraction = 0.95f,
        haloHeightWidthFraction = 0.50f,
        haloCenterOpacity = 0.95f,
        haloMidOpacity = 0.55f,
        haloMidStop = 0.45f,
        haloEndStop = 0.72f,
        haloBlurWidthFraction = 0.02f,
        haloEnterMs = 300L,
        haloExitMs = 150L,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 300L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 150L,
        minWords = 3,
        maxWords = 5,
        maxLines = 2,
        preferBalancedTwoLinesForThreePlusWords = true,
        pauseSplitMs = 350L,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        defaultPositionY = 0.66f,
        usesPdfTimingSpec = true,
        useExactBezierEasing = true,
        groupLeadInMs = 0L,
        exitHoldMs = 0L,
        exitFadeMs = 150L,
        instantExitNextPhrase = true,
        samplePhrase = "THE QUICK BROWN FOX",
        variantA = CaptionStyleOverrides(
            textColor = 0xFF14234F,
            highlightColor = 0xFF14234F
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFF0D0E11,
            highlightColor = 0xFF0D0E11
        )
    )

    val BUILD_UP_FADE = CaptionTemplate(
        id = BUILD_UP_FADE_ID,
        name = "Build-up fade",
        fontRef = FontRef.MONTSERRAT_EXTRABOLD,
        fontSize = 0.056f,
        sizeUsesFrameWidth = true,
        allCaps = true,
        textColor = 0xFFFFFFFF,
        highlightColor = BUILD_UP_FADE_RED_COLOR,
        outlineColor = 0xFF000000,
        outlineWidth = 0.011f,
        outlineRatioOfFontSize = 0.15f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.006f,
        shadowDxRatio = 0f,
        shadowDyRatio = 0.004f,
        shadowOpacity = 0.70f,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        minWords = 1,
        maxWords = 4,
        maxLines = 1,
        maxWidthFraction = 0.88f,
        pauseSplitMs = 350L,
        allowOneWordPhrase = true,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.FADE,
        wordFadeInDurMs = 100L,
        entryStartScale = 0.90f,
        groupLeadInMs = 0L,
        exitHoldMs = 300L,
        exitFadeMs = 100L,
        instantExitNextPhrase = true,
        defaultPositionY = 0.72f,
        samplePhrase = "MY NAME IS NORVIDASS",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = BUILD_UP_FADE_RED_COLOR,
            emphasisColor = BUILD_UP_FADE_RED_COLOR,
            outlineColor = 0xFF000000
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            highlightColor = BUILD_UP_FADE_GREEN_COLOR,
            emphasisColor = BUILD_UP_FADE_GREEN_COLOR,
            outlineColor = 0xFF000000
        )
    )

    val CLEAN_SUBTITLE = CaptionTemplate(
        id = CLEAN_SUBTITLE_ID,
        name = "Clean Subtitle",
        fontRef = FontRef.ROBOTO,
        fontSize = 0.042f,
        sizeUsesFrameWidth = true,
        sizeUsesFrameHeight = false,
        allCaps = false,
        lowercaseOnly = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0xFF000000,
        outlineWidth = 0f,
        shadow = true,
        shadowSoft = true,
        shadowBlurRatio = 0.00185f,
        shadowDxRatio = 0f,
        shadowDyRatio = 0.00093f,
        shadowOpacity = 0.35f,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        minWords = 1,
        maxWords = 8,
        maxLines = 2,
        maxWidthFraction = 0.80f,
        maxCharsPerLineOverride = 36,
        lineHeightMultiplier = 1.2f,
        pauseSplitMs = 250L,
        allowOneWordPhrase = true,
        groupMode = CaptionGroupMode.PHRASE,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        groupLeadInMs = 0L,
        exitHoldMs = 150L,
        exitFadeMs = 0L,
        instantExitNextPhrase = true,
        defaultPositionY = 0.50f,
        defaultShowPunctuation = true,
        samplePhrase = "That was a long time ago",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFF4D6
        )
    )

    val TIGHT_WORD = CaptionTemplate(
        id = TIGHT_WORD_ID,
        name = "Tight Word",
        fontRef = FontRef.INTER_EXTRABOLD,
        fontSize = 0.09f,
        sizeUsesFrameWidth = false,
        sizeUsesFrameHeight = true,
        defaultLetterSpacingEm = -0.05f,
        allCaps = false,
        lowercaseOnly = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0xFF000000,
        outlineWidth = 0f,
        shadow = false,
        shadowSoft = true,
        shadowBlurRatio = 0f,
        shadowDxRatio = 0f,
        shadowDyRatio = 0f,
        shadowOpacity = 0f,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        minWords = 1,
        maxWords = 1,
        maxLines = 1,
        pauseSplitMs = 500L,
        allowOneWordPhrase = true,
        groupMode = CaptionGroupMode.SINGLE_WORD,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.NONE,
        groupLeadInMs = 0L,
        exitHoldMs = 200L,
        exitFadeMs = 0L,
        instantExitNextPhrase = true,
        defaultPositionY = 0.50f,
        samplePhrase = "of",
        variantA = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF
        ),
        variantB = CaptionStyleOverrides(
            textColor = 0xFFFFFFFF,
            shadow = TIGHT_WORD_READABILITY_SHADOW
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
     * Built-in caption templates in Clip Farm (16 original + 12 exact PDF spec templates + Build-up fade + Clean Subtitle + Tight Word = 31).
     */
    val TEMPLATES: List<CaptionTemplate> = listOf(
        PLAIN_PHRASE,
        PHRASE_HIGHLIGHT,
        PHRASE_BOX,
        CREATOR_CLEAN,
        BOLD_OUTLINE,
        BOXED_HIGHLIGHT,
        KARAOKE,
        POP_SCALE,
        NEON_GLOW,
        MINIMAL_LOWERCASE,
        IMPACT_CAPS,
        STACKED_KEY_WORD,
        TYPEWRITER,
        SLIDE_UP,
        STICKER,
        RETRO_COMIC,
        EDITORIAL_ITALIC,
        CALM_SINGLE_WORD,
        YELLOW_WORD_HIGHLIGHT,
        ROUNDED_POP_WORD,
        CYAN_HEAVY_CAPS,
        NEON_YELLOW_WORD,
        CHROME_GLOW_REVEAL,
        RED_GLITCH_SPOTLIGHT,
        BLUR_IN_HEAVY_WORD,
        HANDWRITTEN_UNDERLINE,
        BOUNCY_BLACK_WORD,
        NAVY_ON_WHITE_HALO,
        BUILD_UP_FADE,
        CLEAN_SUBTITLE,
        TIGHT_WORD
    )

    val ALL_TEMPLATES: List<CaptionTemplate> = TEMPLATES

    private val LEGACY_ID_ALIASES = mapOf(
        "gradient_fill" to BOLD_OUTLINE,
        "green_box_highlight" to BOXED_HIGHLIGHT,
        "typewriter_yellow_cursor" to TYPEWRITER,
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

    fun variantLookDefaults(template: CaptionTemplate, variantId: String): CaptionStyleOverrides {
        val raw = variantDefaults(template, variantId)
        return raw.copy(
            entryAnimation = null,
            exitAnimation = null,
            wordReveal = null,
            wordEntry = null,
            animationSpeed = null,
            highlightTransition = null,
            motionEffectId = null,
            motionIntensity = null,
            maxWordsPerGroup = null,
            positionX = null,
            positionY = null,
            syncMs = null,
            lineSpacing = null,
            showPunctuation = null,
            removePunctuation = null,
            templateMotionEnabled = null,
            templateMotionStrength = null
        )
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
