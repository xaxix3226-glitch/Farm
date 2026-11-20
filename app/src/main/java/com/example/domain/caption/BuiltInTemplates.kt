package com.example.domain.caption

import com.example.domain.model.ActiveWordMode
import com.example.domain.model.CaptionBox
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.ExitAnimation
import com.example.domain.model.GroupEntryAnimation
import com.example.domain.model.WordEntryAnimation
import com.example.domain.model.WordRevealMode

/**
 * Built-in caption templates in Clip Farm.
 * Every template explicitly sets groupMode, wordReveal, wordEntry, groupEntry,
 * entryMs, exitAnimation, exitMs, and activeWord.
 */
object BuiltInTemplates {

    val CLASSIC_SUBTITLE = CaptionTemplate(
        id = "classic_subtitle",
        name = "Classic",
        fontRef = "inter_bold",
        fontSize = 0.038f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFF5BE49B,
        outlineColor = 0xFF0D0E11,
        outlineWidth = 0.003f,
        shadow = false,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        maxWords = 5,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE
    )

    val CREATOR_CLEAN = CaptionTemplate(
        id = "creator_clean",
        name = "Creator Clean",
        fontRef = "inter_bold",
        fontSize = 0.044f,
        allCaps = false,
        textColor = 0xFFF2F3F5,
        highlightColor = 0xFF5BE49B,
        outlineColor = 0xFF0D0E11,
        outlineWidth = 0.003f,
        shadow = true,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 140L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE
    )

    val HIGHLIGHT_BOX = CaptionTemplate(
        id = "highlight_box",
        name = "Highlight Box",
        fontRef = "inter_bold",
        fontSize = 0.044f,
        allCaps = false,
        textColor = 0xFFF2F3F5,
        highlightColor = 0xFF08130E,
        outlineColor = 0x00000000,
        outlineWidth = 0.0f,
        shadow = false,
        box = CaptionBox(
            color = 0xFF5BE49B,
            cornerRadius = 0.008f,
            paddingHorizontal = 0.016f,
            paddingVertical = 0.006f
        ),
        activeWord = ActiveWordMode.BOX,
        groupEntry = GroupEntryAnimation.SOFT_POP,
        entryMs = 160L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE
    )

    val MYSTERY_REVEAL = CaptionTemplate(
        id = "mystery_reveal",
        name = "Mystery",
        fontRef = "inter_bold",
        fontSize = 0.044f,
        allCaps = false,
        textColor = 0xFFF2F3F5,
        highlightColor = 0xFF5BE49B,
        outlineColor = 0xFF0D0E11,
        outlineWidth = 0.003f,
        shadow = true,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 220L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 120L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE
    )

    // Pop: WORD_BY_WORD + POP (active word scales 1.15x and eases back to 1.0 over 120ms when next word starts)
    val POP = CaptionTemplate(
        id = "pop",
        name = "Pop",
        fontRef = "poppins_bold",
        fontSize = 0.046f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFF00E5FF,
        outlineColor = 0xFF000000,
        outlineWidth = 0.004f,
        shadow = true,
        box = null,
        activeWord = ActiveWordMode.SCALE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.POP
    )

    // Yellow Keyword: WORD_BY_WORD + word POP
    val YELLOW_KEYWORD = CaptionTemplate(
        id = "yellow_keyword",
        name = "Yellow Keyword",
        fontRef = "poppins_bold",
        fontSize = 0.046f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFD400,
        outlineColor = 0xFF000000,
        outlineWidth = 0.004f,
        shadow = true,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        maxWords = 5,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.POP
    )

    // Pill: ALL_AT_ONCE + group FADE
    val PILL = CaptionTemplate(
        id = "pill",
        name = "Pill",
        fontRef = "poppins_bold",
        fontSize = 0.042f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFD400,
        outlineColor = 0x00000000,
        outlineWidth = 0.0f,
        shadow = false,
        box = CaptionBox(
            color = 0xA6000000,
            cornerRadius = 0.024f,
            paddingHorizontal = 0.024f,
            paddingVertical = 0.008f
        ),
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 140L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 1,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE
    )

    // Banner: ALL_AT_ONCE + group SLIDE_UP
    val BANNER = CaptionTemplate(
        id = "banner",
        name = "Banner",
        fontRef = "inter_bold",
        fontSize = 0.038f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFF3B30,
        outlineColor = 0x00000000,
        outlineWidth = 0.0f,
        shadow = false,
        box = CaptionBox(
            color = 0xCC16181D,
            cornerRadius = 0.004f,
            paddingHorizontal = 0.020f,
            paddingVertical = 0.008f
        ),
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.SLIDE_UP,
        entryMs = 180L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        maxWords = 7,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE
    )

    // Quote Card: ALL_AT_ONCE + group FADE
    val QUOTE_CARD = CaptionTemplate(
        id = "quote_card",
        name = "Quote Card",
        fontRef = "inter_bold",
        fontSize = 0.040f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFD400,
        outlineColor = 0x00000000,
        outlineWidth = 0.0f,
        shadow = false,
        box = CaptionBox(
            color = 0xBF16181D,
            cornerRadius = 0.016f,
            paddingHorizontal = 0.028f,
            paddingVertical = 0.014f
        ),
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 200L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 120L,
        maxWords = 6,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE
    )

    // Big Impact: WORD_BY_WORD + word POP
    val BIG_IMPACT = CaptionTemplate(
        id = "big_impact",
        name = "Big Impact",
        fontRef = "archivo_black_regular",
        fontSize = 0.050f,
        allCaps = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFD400,
        outlineColor = 0xFF000000,
        outlineWidth = 0.006f,
        shadow = true,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.POP
    )

    // Marker: WORD_BY_WORD + word POP
    val MARKER = CaptionTemplate(
        id = "marker",
        name = "Marker",
        fontRef = "permanent_marker_regular",
        fontSize = 0.046f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFF4D6D,
        outlineColor = 0xFF000000,
        outlineWidth = 0.004f,
        shadow = true,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.POP
    )

    // Comic: WORD_BY_WORD + word BOUNCE
    val COMIC = CaptionTemplate(
        id = "comic",
        name = "Comic",
        fontRef = "bangers_regular",
        fontSize = 0.052f,
        allCaps = true,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFD400,
        outlineColor = 0xFF000000,
        outlineWidth = 0.006f,
        shadow = true,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 1,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.BOUNCE
    )

    // Neon: WORD_BY_WORD + word FADE
    val NEON = CaptionTemplate(
        id = "neon",
        name = "Neon",
        fontRef = "bebas_neue_regular",
        fontSize = 0.052f,
        allCaps = true,
        textColor = 0xFF00FFC8,
        highlightColor = 0xFF00FFC8,
        outlineColor = 0xFF000000,
        outlineWidth = 0.002f,
        shadow = true,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 1,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.FADE
    )

    // Editorial: ALL_AT_ONCE + slow group FADE
    val EDITORIAL = CaptionTemplate(
        id = "editorial",
        name = "Editorial",
        fontRef = "playfair_display_bold",
        fontSize = 0.042f,
        allCaps = false,
        textColor = 0xFFF5F0E6,
        highlightColor = 0xFFC9A227,
        outlineColor = 0x00000000,
        outlineWidth = 0.0f,
        shadow = true,
        box = null,
        activeWord = ActiveWordMode.COLOR,
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 280L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 140L,
        maxWords = 5,
        maxLines = 2,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE
    )

    // Single Word Calm: one word per group, FADE 100ms per word
    val SINGLE_WORD_CALM = CaptionTemplate(
        id = "single_word_calm",
        name = "Single Word Calm",
        fontRef = "inter_bold",
        fontSize = 0.046f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFFFFF,
        outlineColor = 0x00000000,
        outlineWidth = 0.0f,
        shadow = true,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 80L,
        maxWords = 1,
        maxLines = 1,
        groupMode = CaptionGroupMode.SINGLE_WORD,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.FADE,
        defaultPositionY = 0.78f
    )

    // Single Word Bold: one word per group, WIPE left-to-right over 120ms per word
    val SINGLE_WORD_BOLD = CaptionTemplate(
        id = "single_word_bold",
        name = "Single Word Bold",
        fontRef = "montserrat_extrabold",
        fontSize = 0.056f,
        allCaps = true,
        textColor = 0xFFDCEBFF,
        highlightColor = 0xFFDCEBFF,
        outlineColor = 0x00000000,
        outlineWidth = 0.0f,
        shadow = true,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.NONE,
        entryMs = 0L,
        exitAnimation = ExitAnimation.FADE,
        exitMs = 80L,
        maxWords = 1,
        maxLines = 1,
        groupMode = CaptionGroupMode.SINGLE_WORD,
        wordReveal = WordRevealMode.WORD_BY_WORD,
        wordEntry = WordEntryAnimation.WIPE,
        defaultPositionY = 0.55f
    )

    // Typographic: group FADE in, key word pops 0.85x->1.0x over 140ms at its own start, connecting words static
    val TYPOGRAPHIC = CaptionTemplate(
        id = "typographic",
        name = "Typographic",
        fontRef = "inter_medium",
        fontSize = 0.046f,
        allCaps = false,
        textColor = 0xFFFFFFFF,
        highlightColor = 0xFFFFD400,
        outlineColor = 0x00000000,
        outlineWidth = 0.0f,
        shadow = true,
        box = null,
        activeWord = ActiveWordMode.NONE,
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 120L,
        exitAnimation = ExitAnimation.NONE,
        exitMs = 0L,
        maxWords = 5,
        maxLines = 3,
        groupMode = CaptionGroupMode.FEW_WORDS,
        wordReveal = WordRevealMode.ALL_AT_ONCE,
        wordEntry = WordEntryAnimation.NONE,
        defaultPositionY = 0.55f
    )

    val TEMPLATES = listOf(
        CLASSIC_SUBTITLE,
        CREATOR_CLEAN,
        HIGHLIGHT_BOX,
        MYSTERY_REVEAL,
        POP,
        YELLOW_KEYWORD,
        PILL,
        BANNER,
        QUOTE_CARD,
        BIG_IMPACT,
        MARKER,
        COMIC,
        NEON,
        EDITORIAL,
        SINGLE_WORD_CALM,
        SINGLE_WORD_BOLD,
        TYPOGRAPHIC
    )

    fun getById(id: String): CaptionTemplate {
        return TEMPLATES.find { it.id == id } ?: CREATOR_CLEAN
    }
}
