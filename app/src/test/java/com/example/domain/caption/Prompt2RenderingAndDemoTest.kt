package com.example.domain.caption

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.model.AspectRatio
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.Word
import com.example.domain.model.WizardStep
import com.example.export.CaptionBitmapOverlay
import com.example.ui.MainViewModel
import com.example.ui.screens.ImportScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.FontRepository
import com.example.util.ScreenWakeController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowActivityManager

@RunWith(RobolectricTestRunner::class)
class Prompt2RenderingAndDemoTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        try {
            WorkManager.getInstance(app)
        } catch (_: IllegalStateException) {
            WorkManager.initialize(app, Configuration.Builder().build())
        }
        CaptionRenderer.clearCache()
        FontRepository.clearActiveFontWarnings()
    }

    @Test
    fun bundledEmojiFont_loadsWithoutMissingWarning_andFontSelfCheckSucceeds() {
        val emojiTf = FontRepository.resolveEmojiTypeface(app)
        val (loaded, errorMessage) = FontRepository.getEmojiFontLoadStatus()
        val selfCheck = FontRepository.runFontSelfCheck(app, reportWarnings = false)

        assertNotNull("Bundled emoji typeface must resolve", emojiTf)
        assertTrue("Emoji font status must be loaded", loaded)
        assertNull(errorMessage)
        assertEquals("All bundled fonts + emoji font must load cleanly", 0, selfCheck.failedLoadCount)
        assertTrue(selfCheck.emojiFontLoaded)
        assertTrue(FontRepository.activeFontWarnings.value.isEmpty())
    }

    @Test
    fun builtInTemplates_allIncludeReadabilityOutlineAndShadow() {
        BuiltInTemplates.TEMPLATES.forEach { tpl ->
            assertTrue("Template ${tpl.id} must have shadow = true", tpl.shadow)
            assertTrue(
                "Template ${tpl.id} must provide readability via outline, shadow, or box",
                tpl.outlineWidth >= 0.002f || tpl.shadowOpacity >= 0.60f || tpl.box != null
            )
        }
        assertEquals(CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y, CaptionSettings().positionY, 0.001f)
    }

    @Test
    fun safeZones_defaultPositionIsSafe_andTopRightBottomTriggerWarnings() {
        val defaultCheck = CaptionSafeZones.checkPoint(
            normX = CaptionSafeZones.DEFAULT_SAFE_CAPTION_X,
            normY = CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y
        )
        assertFalse("Default position (0.5, 0.70) must be inside safe area", defaultCheck.inUnsafeZone)

        val topBarCheck = CaptionSafeZones.checkPoint(0.50f, 0.05f)
        assertTrue(topBarCheck.inUnsafeZone)
        assertTrue(topBarCheck.violatedLabels.any { it.contains("Top", ignoreCase = true) })

        val rightButtonsCheck = CaptionSafeZones.checkPoint(0.92f, 0.55f)
        assertTrue(rightButtonsCheck.inUnsafeZone)
        assertTrue(rightButtonsCheck.violatedLabels.any { it.contains("Right", ignoreCase = true) })

        val bottomCheck = CaptionSafeZones.checkPoint(0.50f, 0.88f)
        assertTrue(bottomCheck.inUnsafeZone)
        assertTrue(bottomCheck.violatedLabels.any { it.contains("Bottom", ignoreCase = true) })
    }

    @Test
    fun overflowProtection_capsWidthTo90Percent_maxTwoLines_andShrinksDownTo60Percent() {
        val longWords = listOf(
            Word("Testing", 0L, 400L),
            Word("Supercalifragilisticexpialidocious", 420L, 1200L),
            Word("wrapping", 1220L, 1700L),
            Word("behavior", 1720L, 2200L)
        )
        val template = BuiltInTemplates.BIG_IMPACT
        val settings = CaptionSettings(templateId = template.id, wordsPerCaption = 4, sizeScale = 1.4f)
        val group = CaptionGrouper.group(longWords, template, wordsPerCaption = 4).first()
        val timeline = CaptionTimeline.wordStatesAt(group, template, null, 700L)

        val frameW = 1080
        val frameH = 1920
        val layout = CaptionRenderer.computeCaptionLayout(
            context = app,
            allWords = longWords,
            visibleWords = longWords,
            activeGroup = group,
            timeline = timeline,
            template = template,
            settings = settings,
            overrides = null,
            frameW = frameW,
            frameH = frameH
        )
        assertNotNull(layout)
        assertTrue("Line count must be <= 2, was ${layout!!.lines.size}", layout.lines.size <= 2)
        assertTrue("Shrink factor must stay >= 0.60, was ${layout.shrinkFactor}", layout.shrinkFactor >= 0.60f)
        layout.lines.forEach { line ->
            assertTrue(
                "Line width ${line.totalWidth} exceeded 90% frame width (${frameW * 0.90f})",
                line.totalWidth <= frameW * 0.90f + 4f
            )
        }

        // Single Word template shrinks ultra-long single word to fit <= 90%
        val singleTpl = BuiltInTemplates.SINGLE_WORD_CALM
        val singleSettings = CaptionSettings(templateId = singleTpl.id, sizeScale = 1.45f)
        val singleGroup = CaptionGrouper.group(longWords, singleTpl).first { it.text.contains("Supercalifragilistic") }
        val singleTimeline = CaptionTimeline.wordStatesAt(singleGroup, singleTpl, null, singleGroup.startMs + 200L)
        val singleLayout = CaptionRenderer.computeCaptionLayout(
            context = app,
            allWords = longWords,
            visibleWords = longWords,
            activeGroup = singleGroup,
            timeline = singleTimeline,
            template = singleTpl,
            settings = singleSettings,
            overrides = null,
            frameW = 720,
            frameH = 1280
        )
        assertNotNull(singleLayout)
        assertTrue(singleLayout!!.lines.single().totalWidth <= 720f * 0.90f + 4f)
    }

    @Test
    fun punctuationAndTitleCase_preserveNumbersAbbreviationsAccentsDecimalsAndEmojis() {
        assertEquals("café!", CaptionRenderer.formatPunctuation("café!.", showPunctuation = false))
        assertEquals("Why?", CaptionRenderer.formatPunctuation("Why?", showPunctuation = false))
        assertEquals("3.5", CaptionRenderer.formatPunctuation("3.5,", showPunctuation = false))
        assertEquals("🔥", CaptionRenderer.formatPunctuation("🔥", showPunctuation = false))
        assertEquals("creators", CaptionRenderer.formatPunctuation("creators,", showPunctuation = false))
        assertEquals("creators,", CaptionRenderer.formatPunctuation("creators,", showPunctuation = true))

        assertEquals("Café", CaptionRenderer.formatTextCase("café", "TITLE", null, false))
        assertEquals("AI", CaptionRenderer.formatTextCase("AI", "TITLE", null, false))
        assertEquals("USA", CaptionRenderer.formatTextCase("USA", "TITLE", null, false))
        assertEquals("10x", CaptionRenderer.formatTextCase("10x", "TITLE", null, false))
        assertEquals("$5", CaptionRenderer.formatTextCase("$5", "TITLE", null, false))
        assertEquals("Well-Known", CaptionRenderer.formatTextCase("well-known", "TITLE", null, false))
        assertEquals("Fire🔥", CaptionRenderer.formatTextCase("fire🔥", "TITLE", null, false))
    }

    @Test
    fun emojiSegmentationAndGraphemeSlicing_keepMultiCodepointEmojisIntact() {
        val runs = CaptionRenderer.segmentTextRuns("Launch 🚀🔥 now")
        assertEquals(3, runs.size)
        assertEquals(CaptionRenderer.TextRun("Launch ", isEmoji = false), runs[0])
        assertEquals(CaptionRenderer.TextRun("🚀🔥", isEmoji = true), runs[1])
        assertEquals(CaptionRenderer.TextRun(" now", isEmoji = false), runs[2])

        val zwjFamily = "Hi👨‍👩‍👧‍👦!"
        assertEquals("Hi👨‍👩‍👧‍👦", CaptionRenderer.sliceGraphemes(zwjFamily, 3))
    }

    @Test
    fun autoContrast_detectsLowContrastBrightBackground_andBoostsOutlineAndShadow() {
        assertTrue(CaptionRenderer.shouldBoostAutoContrast(Color.WHITE, 0.85f))
        assertFalse(CaptionRenderer.shouldBoostAutoContrast(Color.WHITE, 0.15f))

        val words = listOf(Word("Bright", 100L, 600L), Word("sky", 620L, 1100L))
        val tpl = BuiltInTemplates.BIG_IMPACT
        val settings = CaptionSettings(templateId = tpl.id, autoContrast = true)
        val group = CaptionGrouper.group(words, tpl).first()
        val timeline = CaptionTimeline.wordStatesAt(group, tpl, null, 300L)

        val darkLayout = CaptionRenderer.computeCaptionLayout(
            context = app,
            allWords = words,
            visibleWords = words,
            activeGroup = group,
            timeline = timeline,
            template = tpl,
            settings = settings,
            overrides = null,
            frameW = 1080,
            frameH = 1920,
            backgroundLuminance = 0.12f
        )!!
        val brightLayout = CaptionRenderer.computeCaptionLayout(
            context = app,
            allWords = words,
            visibleWords = words,
            activeGroup = group,
            timeline = timeline,
            template = tpl,
            settings = settings,
            overrides = null,
            frameW = 1080,
            frameH = 1920,
            backgroundLuminance = 0.88f
        )!!

        assertFalse(darkLayout.autoContrastApplied)
        assertTrue(brightLayout.autoContrastApplied)
        assertTrue(brightLayout.outlineStrokePx > darkLayout.outlineStrokePx)
    }

    @Test
    fun aspectRatios_scaleWidthProportionally_andClampsPositionOnSwitch() {
        val words = listOf(Word("Consistent", 100L, 600L), Word("scale", 620L, 1100L))
        val tpl = BuiltInTemplates.CREATOR_CLEAN
        val settings = CaptionSettings(templateId = tpl.id)
        val group = CaptionGrouper.group(words, tpl).first()
        val timeline = CaptionTimeline.wordStatesAt(group, tpl, null, 350L)

        val layout916 = CaptionRenderer.computeCaptionLayout(
            app, words, words, group, timeline, tpl, settings, null, frameW = 1080, frameH = 1920
        )!!
        val layout169 = CaptionRenderer.computeCaptionLayout(
            app, words, words, group, timeline, tpl, settings, null, frameW = 1920, frameH = 1080
        )!!
        val layout11 = CaptionRenderer.computeCaptionLayout(
            app, words, words, group, timeline, tpl, settings, null, frameW = 1080, frameH = 1080
        )!!

        // Relative to frame width, 9:16 (1080w) and 1:1 (1080w) share identical base font size px,
        // and 16:9 (1920w) is 1.77x larger in pixel space (identical fraction of frame width).
        assertEquals(layout916.baseFontSizePx, layout11.baseFontSizePx, 0.5f)
        assertEquals(layout169.baseFontSizePx / 1920f, layout916.baseFontSizePx / 1080f, 0.002f)

        // Switching aspects preserves and clamps relative caption position
        val vm = MainViewModel(app)
        vm.selectVideoForPreview(
            DeviceVideo(
                id = 99L,
                uri = "content://media/external/video/media/99",
                title = "Aspect Switch Real Clip",
                durationMs = 25_000L,
                width = 1920,
                height = 1080
            )
        )
        vm.openSelectedVideoInEditor()
        vm.setCaptionPosition(0.50f, 0.70f)
        vm.updateAspect(AspectRatio.SIXTEEN_NINE)
        val afterSwitch = vm.currentJob.value!!.settings.captionSettings
        assertEquals(0.50f, afterSwitch.positionX, 0.001f)
        assertEquals(0.70f, afterSwitch.positionY, 0.001f)
    }

    @Test
    fun fastSpeechAndTypewriter_neverOverlapAndCompleteInsideGroupBounds() {
        val typeTpl = BuiltInTemplates.TYPEWRITER
        val words = listOf(
            Word("Hello🔥", 100L, 200L),
            Word("fast", 210L, 300L),
            Word("world", 310L, 420L)
        )
        val groups = CaptionGrouper.group(words, typeTpl, wordsPerCaption = 3)
        assertTrue(groups.isNotEmpty())
        groups.forEach { g ->
            val endState = CaptionTimeline.wordStatesAt(g, typeTpl, null, g.endMs - 1L)
            endState.wordStates.forEachIndexed { idx, ws ->
                val expectedGraphemes = CaptionTimeline.countGraphemes(g.words[idx].text)
                assertTrue(
                    "Typewriter word '${g.words[idx].text}' must finish typing inside group end",
                    (ws.visibleCharCount ?: expectedGraphemes) >= expectedGraphemes
                )
            }
        }
    }

    @Test
    fun lowRamOverlayScaling_reducesHighResOverlayTo075x() {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val shadowAm: ShadowActivityManager = Shadows.shadowOf(am)
        val lowMemInfo = ActivityManager.MemoryInfo().apply { totalMem = 4_000_000_000L }
        shadowAm.setMemoryInfo(lowMemInfo)

        assertTrue(CaptionBitmapOverlay.isLowRamDevice(app))
        assertEquals(0.75f, CaptionBitmapOverlay.computeOverlayResolutionScale(app, 1080, 1920), 0.001f)
        assertEquals(1.0f, CaptionBitmapOverlay.computeOverlayResolutionScale(app, 720, 1280), 0.001f)
    }

    @Test
    fun screenWakeController_setsAndClearsKeepScreenOnFlag() {
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).create().get()
        val view = View(activity)
        val window = activity.window

        ScreenWakeController.setKeepScreenOn(view, window, true)
        assertTrue(view.keepScreenOn)
        assertTrue((window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0)

        ScreenWakeController.setKeepScreenOn(view, window, false)
        assertFalse(view.keepScreenOn)
        assertEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Test
    fun importScreen_hasNoDemoClipOrSampleButtonsAndStartsClean() {
        val vm = MainViewModel(app)
        composeTestRule.setContent {
            ClipFarmTheme {
                ImportScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("import_hero_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("import_try_demo_button").assertDoesNotExist()
        assertFalse(vm.currentJob.value?.sourceUri?.startsWith("clipfarm-demo://") == true)
    }
}
