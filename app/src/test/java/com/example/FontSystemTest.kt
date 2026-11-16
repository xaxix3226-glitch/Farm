package com.example

import com.example.domain.model.CaptionSettings
import com.example.domain.model.Clip
import com.example.domain.model.JobSettings
import com.example.domain.model.Word
import com.example.domain.model.WordStyle
import com.example.domain.model.computeClipSettingsHash
import com.example.util.FontCategory
import com.example.util.FontRepository
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FontSystemTest {

    @Test
    fun testBundledFontsExistAndHaveCategories() {
        assertTrue(FontRepository.BUNDLED_FONTS.isNotEmpty())

        val cleanFonts = FontRepository.BUNDLED_FONTS.filter { it.category == FontCategory.CLEAN }
        assertTrue(cleanFonts.isNotEmpty())

        val impactFonts = FontRepository.BUNDLED_FONTS.filter { it.category == FontCategory.IMPACT }
        assertTrue(impactFonts.isNotEmpty())
    }

    @Test
    fun testClipSettingsHashIncorporatesFontChanges() {
        val clip = Clip(
            id = "clip_1",
            title = "Test Clip",
            startMs = 0L,
            endMs = 5000L,
            words = listOf(
                Word(text = "Hello", startMs = 0L, endMs = 500L, style = null)
            )
        )

        val baseSettings = JobSettings(
            captionSettings = CaptionSettings(templateId = "creator_clean", fontIdOverride = null)
        )
        val baseHash = computeClipSettingsHash(clip, baseSettings)

        // Changing font override in settings changes hash
        val overriddenSettings = baseSettings.copy(
            captionSettings = baseSettings.captionSettings.copy(fontIdOverride = "anton_regular")
        )
        val overriddenHash = computeClipSettingsHash(clip, overriddenSettings)
        assertNotEquals(baseHash, overriddenHash)

        // Applying font override to word changes hash
        val clipWithWordFont = clip.copy(
            words = listOf(
                Word(text = "Hello", startMs = 0L, endMs = 500L, style = WordStyle(fontId = "fredoka_bold"))
            )
        )
        val wordFontHash = computeClipSettingsHash(clipWithWordFont, baseSettings)
        assertNotEquals(baseHash, wordFontHash)
    }
}
