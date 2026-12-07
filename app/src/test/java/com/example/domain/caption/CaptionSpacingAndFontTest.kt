package com.example.domain.caption

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.Clip
import com.example.domain.model.JobSettings
import com.example.domain.model.Word
import com.example.domain.model.WordRevealMode
import com.example.domain.model.WordStyle
import com.example.domain.model.computeClipSettingsHash
import com.example.util.AppErrorReporter
import com.example.util.FontRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CaptionSpacingAndFontTest {

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AppErrorReporter.init(context)
        AppErrorReporter.clearAll()
        FontRepository.clearActiveFontWarnings()
        CaptionRenderer.clearCache()
    }

    private fun buildPhrase(count: Int, scaledWordIdx: Int): List<Word> {
        val baseTexts = listOf(
            "How",
            "do",
            "you",
            "sleep,",
            "tonight!",
            "bro?"
        )
        return (0 until count).map { idx ->
            val start = 100L + idx * 320L
            val end = start + 260L
            Word(
                text = baseTexts[idx],
                startMs = start,
                endMs = end,
                style = if (idx == scaledWordIdx) WordStyle(scale = 1.6f, isKey = true) else null
            )
        }
    }

    @Test
    fun allTemplatesAndFonts_neverOverlapWordsAndHonorMinGap() {
        val frameDimensions = listOf(
            1080 to 1920,
            1920 to 1080
        )

        for (template in BuiltInTemplates.TEMPLATES) {
            val fontIdsToTest = buildSet {
                add(FontRepository.resolveTemplateFontId(context, template, reportMissing = false))
                if (template.id == "stacked_key_word") {
                    add("inter_medium")
                    add("playfair_display_bold_italic")
                }
            }

            // Include lines of 3..6 words (for multi-word templates) and 3..6 word sequence for SINGLE_WORD too
            val wordCounts = if (template.groupMode == CaptionGroupMode.SINGLE_WORD) listOf(3) else listOf(3, 4, 5, 6)

            for (fontId in fontIdsToTest) {
                for (count in wordCounts) {
                    val scaledIdx = (count / 2).coerceAtMost(count - 1)
                    val words = buildPhrase(count, scaledWordIdx = scaledIdx)
                    val group = CaptionGroup(
                        words = words,
                        startMs = words.first().startMs,
                        endMs = words.last().endMs
                    )
                    val overrides = CaptionStyleOverrides(
                        fontId = fontId,
                        maxWordsPerGroup = count
                    )
                    val timeline = CaptionTimeline.wordStatesAt(
                        group = group,
                        template = template,
                        overrides = overrides,
                        timeMs = words.last().startMs + 20L
                    )

                    for ((frameW, frameH) in frameDimensions) {
                        val layout = CaptionRenderer.computeCaptionLayout(
                            context = context,
                            allWords = words,
                            visibleWords = words,
                            activeGroup = group,
                            timeline = timeline,
                            template = template,
                            settings = CaptionSettings(templateId = template.id),
                            overrides = overrides,
                            frameW = frameW,
                            frameH = frameH,
                            reportMissingFonts = false
                        )
                        assertNotNull("Layout should not be null for ${template.id} / $fontId", layout)
                        layout!!

                        for ((lineIdx, line) in layout.lines.withIndex()) {
                            for (k in 0 until line.words.size - 1) {
                                val current = line.words[k]
                                val next = line.words[k + 1]

                                assertTrue(
                                    "${template.id} ($fontId, ${frameW}x$frameH, n=$count, line=$lineIdx) " +
                                        "gap violated between '${current.displayText}' and '${next.displayText}': " +
                                        "next.x=${next.x} < cur.x+cur.width+minGap=${current.x + current.width + line.minGap}",
                                    next.x >= current.x + current.width + line.minGap - 0.5f
                                )
                                assertTrue(
                                    "${template.id} ($fontId) bounding boxes overlap: " +
                                        "cur.boxRight=${current.boxRight} > next.boxLeft=${next.boxLeft}",
                                    current.boxRight <= next.boxLeft + 0.01f
                                )
                                assertTrue(
                                    "${template.id} ($fontId) ink bounds overlap: " +
                                        "cur.inkRight=${current.inkRight} > next.inkLeft=${next.inkLeft}",
                                    current.inkRight <= next.inkLeft + 0.01f
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun allBundledFonts_withOutlineShadowAndScaledWord_keepRequiredSpacing() {
        val words = listOf(
            Word("I", 100L, 280L),
            Word("don't", 300L, 520L),
            Word("sleep", 540L, 840L, style = WordStyle(scale = 1.65f, bold = true)),
            Word("at", 860L, 1020L),
            Word("night!", 1040L, 1360L)
        )
        val group = CaptionGroup(words = words, startMs = 100L, endMs = 1360L)
        val template = BuiltInTemplates.BIG_IMPACT

        for (fontItem in FontRepository.BUNDLED_FONTS) {
            val overrides = CaptionStyleOverrides(
                fontId = fontItem.id,
                maxWordsPerGroup = 5
            )
            val timeline = CaptionTimeline.wordStatesAt(
                group = group,
                template = template,
                overrides = overrides,
                timeMs = 1100L
            )
            val layout = CaptionRenderer.computeCaptionLayout(
                context = context,
                allWords = words,
                visibleWords = words,
                activeGroup = group,
                timeline = timeline,
                template = template,
                settings = CaptionSettings(templateId = template.id),
                overrides = overrides,
                frameW = 1080,
                frameH = 1920,
                reportMissingFonts = false
            )!!

            for (line in layout.lines) {
                for (k in 0 until line.words.size - 1) {
                    val cur = line.words[k]
                    val nxt = line.words[k + 1]
                    assertTrue(
                        "Font ${fontItem.id} violated minGap (${nxt.x} vs ${cur.x + cur.width + line.minGap})",
                        nxt.x >= cur.x + cur.width + line.minGap - 0.5f
                    )
                    assertTrue(
                        "Font ${fontItem.id} boxes overlap",
                        cur.boxRight <= nxt.boxLeft + 0.01f
                    )
                }
            }
        }
    }

    @Test
    fun wordByWordHiddenWords_stillReserveExactFullWidthAndGap() {
        val wordByWordTemplates = BuiltInTemplates.TEMPLATES.filter {
            it.wordReveal == WordRevealMode.WORD_BY_WORD && it.groupMode == CaptionGroupMode.FEW_WORDS
        }
        assertTrue(wordByWordTemplates.isNotEmpty())

        val words = buildPhrase(4, scaledWordIdx = 2)
        val group = CaptionGroup(words = words, startMs = words.first().startMs, endMs = words.last().endMs)

        for (template in wordByWordTemplates) {
            val earlyTimeline = CaptionTimeline.wordStatesAt(
                group = group,
                template = template,
                overrides = null,
                timeMs = words[0].startMs + 20L
            )
            assertTrue(earlyTimeline.wordStates[0].visible)
            assertFalse(earlyTimeline.wordStates[1].visible)
            assertFalse(earlyTimeline.wordStates[3].visible)

            val fullTimeline = CaptionTimeline.wordStatesAt(
                group = group,
                template = template,
                overrides = null,
                timeMs = words.last().startMs + 20L
            )
            assertTrue(fullTimeline.wordStates.all { it.visible })

            val earlyLayout = CaptionRenderer.computeCaptionLayout(
                context = context,
                allWords = words,
                visibleWords = words,
                activeGroup = group,
                timeline = earlyTimeline,
                template = template,
                settings = CaptionSettings(templateId = template.id),
                overrides = null,
                frameW = 1080,
                frameH = 1920,
                reportMissingFonts = false
            )!!
            val fullLayout = CaptionRenderer.computeCaptionLayout(
                context = context,
                allWords = words,
                visibleWords = words,
                activeGroup = group,
                timeline = fullTimeline,
                template = template,
                settings = CaptionSettings(templateId = template.id),
                overrides = null,
                frameW = 1080,
                frameH = 1920,
                reportMissingFonts = false
            )!!

            assertEquals(fullLayout.lines.size, earlyLayout.lines.size)
            for (lineIdx in fullLayout.lines.indices) {
                val earlyLine = earlyLayout.lines[lineIdx]
                val fullLine = fullLayout.lines[lineIdx]
                assertEquals(fullLine.gap, earlyLine.gap, 0.01f)
                assertEquals(fullLine.words.size, earlyLine.words.size)
                for (wIdx in fullLine.words.indices) {
                    assertEquals(fullLine.words[wIdx].width, earlyLine.words[wIdx].width, 0.01f)
                    assertEquals(fullLine.words[wIdx].x, earlyLine.words[wIdx].x, 0.01f)
                }
            }
        }
    }

    @Test
    fun wordSpacingOverride_adjustsGapAndUpdatesRenderSettingsHash() {
        val words = buildPhrase(3, scaledWordIdx = -1)
        val group = CaptionGroup(words = words, startMs = words.first().startMs, endMs = words.last().endMs)
        val template = BuiltInTemplates.CREATOR_CLEAN

        fun layoutForSpacing(ws: Float): CaptionRenderer.ComputedCaptionLayout {
            val overrides = CaptionStyleOverrides(wordSpacing = ws, maxWordsPerGroup = 5)
            val timeline = CaptionTimeline.wordStatesAt(group, template, overrides, words[1].startMs + 10L)
            return CaptionRenderer.computeCaptionLayout(
                context = context,
                allWords = words,
                visibleWords = words,
                activeGroup = group,
                timeline = timeline,
                template = template,
                settings = CaptionSettings(templateId = template.id),
                overrides = overrides,
                frameW = 1080,
                frameH = 1920,
                reportMissingFonts = false
            )!!
        }

        val defaultLayout = layoutForSpacing(0f)
        val wideLayout = layoutForSpacing(0.40f)
        val tightLayout = layoutForSpacing(-0.10f)

        val baseGap = defaultLayout.lines.first().gap
        val wideGap = wideLayout.lines.first().gap
        val tightGap = tightLayout.lines.first().gap

        assertTrue("Wide word spacing must increase gap ($wideGap vs $baseGap)", wideGap > baseGap + 1f)
        assertTrue("Tight word spacing must decrease or equal gap cleanly ($tightGap vs $baseGap)", tightGap <= baseGap + 0.01f)

        // Zero overlap even at -0.10 em
        for (line in tightLayout.lines) {
            for (k in 0 until line.words.size - 1) {
                assertTrue(line.words[k].boxRight <= line.words[k + 1].boxLeft + 0.01f)
            }
        }

        // Settings hash must change when wordSpacing changes
        val clip = Clip(id = "c1", title = "Clip", startMs = 0L, endMs = 4000L, words = words)
        val s0 = JobSettings(captionStyleOverrides = CaptionStyleOverrides(wordSpacing = 0f))
        val s3 = JobSettings(captionStyleOverrides = CaptionStyleOverrides(wordSpacing = 0.30f))
        assertNotEquals(computeClipSettingsHash(clip, s0), computeClipSettingsHash(clip, s3))
    }

    @Test
    fun fontSelfCheck_enumeratesResFontsFlagsDuplicates_andSuppressesBannerForOptionalWeights() {
        val result = FontRepository.runFontSelfCheck(context, reportWarnings = true)

        assertTrue("Expected bundled res/font entries", result.fontFiles.isNotEmpty())
        for (item in result.fontFiles) {
            assertTrue("${item.fileName} should have >0 byte size", item.sizeBytes > 0L)
            assertEquals("${item.fileName} should have 64-char SHA-256", 64, item.checksumSha256.length)
        }

        // Known duplicate checksum pair in res/font (oswald.ttf == oswald_bold.ttf, inter.ttf == inter_bold.ttf, etc.)
        val duplicateItems = result.fontFiles.filter { it.identicalTo.isNotEmpty() }
        assertTrue(
            "Font check should flag files sharing identical SHA-256 checksums",
            duplicateItems.isNotEmpty()
        )
        assertTrue(
            "Expected oswald_bold.ttf to flag identical checksum to oswald.ttf",
            duplicateItems.any { it.resName == "oswald_bold" && "oswald.ttf" in it.identicalTo }
        )

        // All built-in templates now use existing res/font files, so self-check produces zero template warnings or banners
        assertTrue(
            "Built-in templates must not emit missing font warnings: ${result.templateWarnings}",
            result.templateWarnings.isEmpty()
        )
        assertEquals(null, AppErrorReporter.activeBanner.value)
        assertTrue(FontRepository.activeFontWarnings.value.isEmpty())

        // Resolving an optional missing weight logs only and must NOT show a visible warning banner
        FontRepository.resolve(context, com.example.util.FontRef.INTER_SEMIBOLD)
        assertEquals(null, AppErrorReporter.activeBanner.value)
        assertTrue(FontRepository.activeFontWarnings.value.isEmpty())

        // Missing REQUIRED font must still show a visible ERROR banner
        FontRepository.resolve(context, "definitely_missing_required_font_abc")
        val requiredErrBanner = AppErrorReporter.activeBanner.value
        assertNotNull("Missing required font must show visible error banner", requiredErrBanner)
        assertEquals(com.example.util.AppErrorSeverity.ERROR, requiredErrBanner?.severity)
        assertTrue(requiredErrBanner?.message?.contains("definitely_missing_required_font_abc") == true)
    }

    @Test
    fun builtInTemplates_allFontRefsResolveViaFontRepositoryWithZeroWarnings() {
        for (template in BuiltInTemplates.ALL_TEMPLATES) {
            val preferredRef = BuiltInTemplates.preferredWeightRef(template)
            assertTrue(
                "Template '${template.id}' font '$preferredRef' failed to load",
                FontRepository.isFontAvailable(context, preferredRef)
            )
            val resolvedId = BuiltInTemplates.resolveFontRef(context, template, reportMissing = true)
            assertTrue(
                "Resolved font '$resolvedId' for '${template.id}' must be available",
                FontRepository.isFontAvailable(context, resolvedId)
            )
        }
        assertTrue(FontRepository.activeFontWarnings.value.isEmpty())
    }
}
