package com.example.domain.caption

import com.example.domain.model.ActiveWordMode
import com.example.domain.model.CaptionBox
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.GroupEntryAnimation

/**
 * Built-in caption templates in Clip Farm.
 * Colors adhere to the Design System, with specialized palette presets for templates.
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
        exitMs = 0L,
        maxWords = 5,
        maxLines = 2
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
        exitMs = 100L,
        maxWords = 4,
        maxLines = 2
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
        exitMs = 100L,
        maxWords = 4,
        maxLines = 2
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
        exitMs = 120L,
        maxWords = 4,
        maxLines = 2
    )

    // -------------------------------------------------------------------------
    // 10 NEW TEMPLATES
    // -------------------------------------------------------------------------

    // 1. Pop: Poppins Bold, white, active word cyan #00E5FF with a slight scale, medium black outline, hard black shadow, SOFT_POP entry, 4 words, 2 lines, lower middle.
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
        groupEntry = GroupEntryAnimation.SOFT_POP,
        entryMs = 160L,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 2
    )

    // 2. Yellow Keyword: Poppins ExtraBold, white, emphasis words yellow #FFD400, medium black outline, soft shadow, SOFT_POP, 5 words, 2 lines, lower middle.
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
        groupEntry = GroupEntryAnimation.SOFT_POP,
        entryMs = 160L,
        exitMs = 100L,
        maxWords = 5,
        maxLines = 2
    )

    // 3. Pill: Poppins SemiBold, white, black pill box at 65% opacity with a full corner radius, active word #FFD400, FADE, 4 words, 1 line, lower middle.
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
        exitMs = 100L,
        maxWords = 4,
        maxLines = 1
    )

    // 4. Banner: Inter Bold, white, dark bar at 80% opacity with a 4 dp radius, keyword #FF3B30, SLIDE_UP, 7 words, 2 lines, lower third.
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
        exitMs = 100L,
        maxWords = 7,
        maxLines = 2
    )

    // 5. Quote Card: Inter ExtraBold, Title Case, white, rounded dark box at 75% opacity with a 16 dp radius, one keyword yellow, FADE, 6 words, 2 lines, centered.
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
        exitMs = 120L,
        maxWords = 6,
        maxLines = 2
    )

    // 6. Big Impact: Archivo Black, UPPERCASE, white, thick black outline, keyword #FFD400, hard shadow, SOFT_POP, 4 words, 2 lines, center or lower middle.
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
        groupEntry = GroupEntryAnimation.SOFT_POP,
        entryMs = 160L,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 2
    )

    // 7. Marker: Permanent Marker, white, medium black outline, hard shadow, keyword pink #FF4D6D, SOFT_POP, 4 words, 2 lines, lower middle.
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
        groupEntry = GroupEntryAnimation.SOFT_POP,
        entryMs = 160L,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 2
    )

    // 8. Comic: Bangers, UPPERCASE, white, thick black outline, keyword #FFD400, BOUNCE, 4 words, 1 line, center or lower middle.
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
        groupEntry = GroupEntryAnimation.BOUNCE,
        entryMs = 220L,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 1
    )

    // 9. Neon: Bebas Neue, UPPERCASE, #00FFC8, thin black outline, glow shadow in the same color with a large blur, FADE, 4 words, 1 line, lower middle.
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
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 160L,
        exitMs = 100L,
        maxWords = 4,
        maxLines = 1
    )

    // 10. Editorial: Playfair Display Bold, Title Case, #F5F0E6, keyword gold #C9A227, soft shadow, slow FADE, 5 words, 2 lines, centered.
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
        exitMs = 140L,
        maxWords = 5,
        maxLines = 2
    )

    // 11. Single Word Calm: Inter SemiBold, lowercase, #FFFFFF, soft shadow, medium size, lower-middle position, FADE 100 ms.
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
        groupEntry = GroupEntryAnimation.FADE,
        entryMs = 100L,
        exitMs = 80L,
        maxWords = 1,
        maxLines = 1,
        groupMode = CaptionGroupMode.SINGLE_WORD,
        defaultPositionY = 0.78f
    )

    // 12. Single Word Bold: Montserrat Black, UPPERCASE, #FFFFFF with faint light-blue tint (#DCEBFF), soft shadow, large size, Middle position, WIPE 120 ms.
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
        groupEntry = GroupEntryAnimation.WIPE,
        entryMs = 120L,
        exitMs = 80L,
        maxWords = 1,
        maxLines = 1,
        groupMode = CaptionGroupMode.SINGLE_WORD,
        defaultPositionY = 0.55f
    )

    // 13. Typographic: Inter Medium connecting words + Playfair Display Bold Italic key words, Middle chest height (0.55f)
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
        exitMs = 0L,
        maxWords = 5,
        maxLines = 3,
        groupMode = CaptionGroupMode.FEW_WORDS,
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
