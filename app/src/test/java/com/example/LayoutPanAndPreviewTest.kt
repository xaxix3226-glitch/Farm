package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.AspectRatio
import com.example.domain.model.Layout
import com.example.domain.model.VideoWindow
import com.example.ui.components.LayoutPreviewFrame
import com.example.ui.theme.ClipFarmTheme
import com.example.util.LayerType
import com.example.util.computeCanvasPlacement
import com.example.util.layoutRects
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class LayoutPanAndPreviewTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun previewFrame_usesRequiredSize_matchesExportRectAndPansSmoothlyOnDrag() {
        val player = ExoPlayer.Builder(app).build()
        try {
            val coverScale = computeCanvasPlacement(
                window = VideoWindow(scale = 99f),
                srcW = 1080,
                srcH = 1920,
                dstW = 1920,
                dstH = 1080
            ).coverScale

            var windowState by mutableStateOf(
                VideoWindow(scale = coverScale, panX = 0.5f, panY = 0.5f)
            )

            composeTestRule.setContent {
                ClipFarmTheme {
                    Box(modifier = Modifier.size(320.dp, 180.dp)) {
                        LayoutPreviewFrame(
                            exoPlayer = player,
                            sourceUri = "",
                            layout = Layout.Canvas(window = windowState),
                            sourceWidth = 1080,
                            sourceHeight = 1920,
                            aspect = AspectRatio.SIXTEEN_NINE,
                            isPlaying = false,
                            currentPositionMs = 0L,
                            onTogglePlayPause = {},
                            interactive = true,
                            onUpdateWindow = { windowState = it },
                            modifier = Modifier.testTag("test_preview_frame")
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            val frameBounds = composeTestRule.onNodeWithTag("test_preview_frame").fetchSemanticsNode().boundsInRoot
            val frameW = frameBounds.width.roundToInt()
            val frameH = frameBounds.height.roundToInt()

            val basePlacement = computeCanvasPlacement(windowState, 1080, 1920, frameW, frameH)
            val topAlignedPanY = (basePlacement.dstHeight * 0.5f) / frameH.toFloat()
            val bottomAlignedPanY = (frameH.toFloat() - basePlacement.dstHeight * 0.5f) / frameH.toFloat()

            // Verify topAlignedPanY aligns top of oversized foreground video with top of frame
            composeTestRule.runOnUiThread {
                windowState = windowState.copy(panY = topAlignedPanY)
            }
            composeTestRule.waitForIdle()
            val fgTopNode = composeTestRule.onNodeWithTag("layout_preview_foreground_box").fetchSemanticsNode()
            val expectedTop = computeCanvasPlacement(windowState, 1080, 1920, frameW, frameH)
            val exportTop = layoutRects(Layout.Canvas(window = windowState), 1080, 1920, frameW, frameH, AspectRatio.SIXTEEN_NINE)
                .layers.first { it.type == LayerType.FOREGROUND }

            assertEquals("Foreground height must not be clamped to frameH", expectedTop.dstHeight, fgTopNode.size.height.toFloat(), 2.0f)
            assertEquals("Foreground width must match placement", expectedTop.dstWidth, fgTopNode.size.width.toFloat(), 2.0f)
            assertEquals("Foreground top must match placement at top edge", expectedTop.dstTop, fgTopNode.positionInRoot.y, 2.0f)
            assertEquals("Preview top must match export rect", exportTop.dstTop, fgTopNode.positionInRoot.y, 2.0f)
            assertEquals("Preview bottom must match export rect", exportTop.dstBottom, fgTopNode.positionInRoot.y + fgTopNode.size.height, 2.0f)

            // Verify bottomAlignedPanY aligns bottom of oversized foreground video with bottom of frame
            composeTestRule.runOnUiThread {
                windowState = windowState.copy(panY = bottomAlignedPanY)
            }
            composeTestRule.waitForIdle()
            val fgBottomNode = composeTestRule.onNodeWithTag("layout_preview_foreground_box").fetchSemanticsNode()
            val expectedBottom = computeCanvasPlacement(windowState, 1080, 1920, frameW, frameH)
            assertEquals(expectedBottom.dstTop, fgBottomNode.positionInRoot.y, 2.0f)
            assertEquals(frameBounds.bottom, fgBottomNode.positionInRoot.y + fgBottomNode.size.height, 2.0f)

            // Dragging finger DOWN on oversized vertical video pulls the video down (increases panY, reveals more of top)
            composeTestRule.onNodeWithTag("test_preview_frame").performTouchInput {
                swipe(
                    start = Offset(frameBounds.width * 0.5f, frameBounds.height * 0.25f),
                    end = Offset(frameBounds.width * 0.5f, frameBounds.height * 0.85f),
                    durationMillis = 200L
                )
            }
            composeTestRule.waitForIdle()
            assertTrue(
                "Dragging finger down must increase panY from $bottomAlignedPanY, got ${windowState.panY}",
                windowState.panY > bottomAlignedPanY + 0.05f
            )
        } finally {
            composeTestRule.runOnUiThread {
                player.release()
            }
        }
    }
}
