package com.example

import com.example.domain.model.AnimationSpeed
import com.example.domain.model.CaptionSettings
import com.example.domain.model.Clip
import com.example.domain.model.ClipStatus
import com.example.domain.model.DisplayMode
import com.example.domain.model.EntryAnimation
import com.example.domain.model.JobSettings
import com.example.domain.model.RenderedOutput
import com.example.domain.model.Word
import com.example.domain.model.WordStyle
import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomType
import com.example.domain.model.computeClipSettingsHash
import com.example.domain.model.isUpToDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewStageTest {

    @Test
    fun testSettingsHashConsistencyAndChangeDetection() {
        val word1 = Word("Welcome", 0L, 500L)
        val word2 = Word("everyone", 520L, 1000L)
        val clip = Clip(
            id = "clip_1",
            title = "Test Clip",
            startMs = 0L,
            endMs = 5000L,
            words = listOf(word1, word2)
        )
        val settings = JobSettings()

        val hash1 = computeClipSettingsHash(clip, settings)
        val hash2 = computeClipSettingsHash(clip, settings)
        assertEquals("Hash must be deterministic", hash1, hash2)

        // Modify word text
        val modifiedClip = clip.copy(words = listOf(word1, Word("everybody", 520L, 1000L)))
        val hashModified = computeClipSettingsHash(modifiedClip, settings)
        assertNotEquals("Hash must change when word text changes", hash1, hashModified)

        // Modify word style
        val styledClip = clip.copy(
            words = listOf(
                word1.copy(style = WordStyle(textColor = 0xFFFACC15L, scale = 1.5f, bold = true)),
                word2
            )
        )
        val hashStyled = computeClipSettingsHash(styledClip, settings)
        assertNotEquals("Hash must change when word style changes", hash1, hashStyled)

        // Modify zoom moment
        val zoomedClip = clip.copy(
            zoomMoments = listOf(
                ZoomMoment(
                    id = "z1",
                    startMs = 1000L,
                    durationMs = 2000L,
                    type = ZoomType.PUNCH,
                    fromScale = 1.0f,
                    toScale = 1.4f
                )
            )
        )
        val hashZoomed = computeClipSettingsHash(zoomedClip, settings)
        assertNotEquals("Hash must change when zoom moment is added", hash1, hashZoomed)
    }

    @Test
    fun testClipIsUpToDate() {
        val clip = Clip(
            id = "clip_test",
            title = "Clip Test",
            startMs = 1000L,
            endMs = 6000L
        )
        val settings = JobSettings()
        val currentHash = computeClipSettingsHash(clip, settings)

        // No outputs -> not up to date
        assertFalse(clip.isUpToDate(settings))

        // Has outputs but no hash -> not up to date
        val clipWithOutputsNoHash = clip.copy(
            outputs = listOf(RenderedOutput("Zoomed", "content://media/1", null, System.currentTimeMillis()))
        )
        assertFalse(clipWithOutputsNoHash.isUpToDate(settings))

        // Has outputs and matching hash -> up to date
        val clipUpToDate = clipWithOutputsNoHash.copy(
            status = ClipStatus.DONE,
            renderedSettingsHash = currentHash
        )
        assertTrue(clipUpToDate.isUpToDate(settings))

        // Settings change -> out of date
        val changedSettings = settings.copy(
            captionSettings = settings.captionSettings.copy(sizeScale = 1.3f)
        )
        assertFalse(clipUpToDate.isUpToDate(changedSettings))
    }

    @Test
    fun testWordStylesAndAnimationSpeeds() {
        val wordStyle = WordStyle(
            textColor = 0xFFFFFFFFL,
            scale = 1.8f,
            bold = true,
            italic = false,
            allCaps = true,
            entryAnimation = EntryAnimation.BOUNCE,
            animationSpeed = AnimationSpeed.FAST
        )

        assertEquals(1.8f, wordStyle.scale)
        assertEquals(EntryAnimation.BOUNCE, wordStyle.entryAnimation)
        assertEquals(AnimationSpeed.FAST, wordStyle.animationSpeed)
        assertEquals(0.6f, AnimationSpeed.FAST.multiplier, 0.001f)
        assertEquals(1.0f, AnimationSpeed.NORMAL.multiplier, 0.001f)
        assertEquals(1.5f, AnimationSpeed.SLOW.multiplier, 0.001f)
    }
}
