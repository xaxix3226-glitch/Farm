package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionGrouper
import com.example.domain.caption.RuleBasedKeywordPicker
import com.example.domain.layout.SharpnessMeter
import com.example.domain.layout.SharpnessRating
import com.example.domain.model.Background
import com.example.domain.model.EncodingQualityPreset
import com.example.domain.model.Layout
import com.example.domain.model.ManualBreaks
import com.example.domain.model.NormRect
import com.example.domain.model.SharpeningMode
import com.example.domain.model.VideoWindow
import com.example.domain.model.Word
import com.example.domain.model.WordStyle
import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomState
import com.example.domain.model.ZoomType
import com.example.domain.zoom.ZoomMath
import com.example.export.EncodingConfigHelper
import com.example.ui.MainViewModel
import com.example.ui.theme.Accent
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.LayerType
import com.example.util.TimeUtil
import com.example.util.computeWindowLayer
import com.example.util.cropRect
import com.example.util.layoutRects

data class CheckResult(
    val name: String,
    val passed: Boolean,
    val details: String = ""
)

data class SuiteResult(
    val title: String,
    val checks: List<CheckResult>,
    val elapsedMs: Long
) {
    val passed: Boolean get() = checks.all { it.passed }
}

@Composable
fun SelfTestScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit = { viewModel.closeSelfTest() }
) {
    var suiteResults by remember { mutableStateOf<List<SuiteResult>>(emptyList()) }
    var isRunning by remember { mutableStateOf(false) }

    fun runAllTests() {
        isRunning = true
        val list = mutableListOf<SuiteResult>()

        // 1. Time & Parsing
        val t1Start = System.currentTimeMillis()
        val timeChecks = mutableListOf<CheckResult>()
        val p1 = TimeUtil.parseTimeStringToMs("0:45") == 45_000L
        timeChecks.add(CheckResult("Parse '0:45' -> 45s", p1))
        val p2 = TimeUtil.parseTimeStringToMs("1:05:23") == 3_923_000L
        timeChecks.add(CheckResult("Parse '1:05:23' -> 3923s", p2))
        val p3 = TimeUtil.parseTimeStringToMs("-1:30") == -90_000L
        timeChecks.add(CheckResult("Parse negative '-1:30'", p3))
        val p4 = TimeUtil.parseTimeStringToMs("500ms") == 500L
        timeChecks.add(CheckResult("Parse milliseconds '500ms'", p4))
        val p5 = TimeUtil.formatMs(45_000L) == "0:45" && TimeUtil.digitsToMs("10523") == 3_923_000L
        timeChecks.add(CheckResult("Format ms & digits roundtrip", p5))
        list.add(SuiteResult("Timestamp Parsing (TimeUtil)", timeChecks, System.currentTimeMillis() - t1Start))

        // 2. Layout & Window Geometry
        val t2Start = System.currentTimeMillis()
        val geomChecks = mutableListOf<CheckResult>()
        val crop = cropRect(1920, 1080, 1080, 1920, 0.5f, 0.5f, 1.0f)
        val c1 = crop.left >= 0f && crop.top >= 0f && crop.right <= 1920f && crop.bottom <= 1080f
        geomChecks.add(CheckResult("cropRect clamped strictly inside source", c1))

        val window = VideoWindow(heightPct = 50f, positionY = 0.5f, cornerRadiusDp = 16f, scale = 1.2f)
        val layer = computeWindowLayer(window, 1920, 1080, 1080, 1920)
        val c2 = layer.dstTop >= 0f && layer.dstBottom <= 1920f && layer.dstHeight == 960f
        geomChecks.add(CheckResult("computeWindowLayer window clamped inside frame", c2))

        val winAspect = layer.dstWidth / layer.dstHeight
        val srcAspect = layer.srcWidth / layer.srcHeight
        val c3 = Math.abs(winAspect - srcAspect) < 0.05f
        geomChecks.add(CheckResult("No black bars: cover aspect matches window", c3))

        val legacyFit = Layout.Fit(videoHeightFraction = 0.7f, foregroundScale = 1.2f)
        val resolved = legacyFit.resolvedWindow()
        val c4 = resolved.heightPct == 70f && resolved.scale == 1.2f
        geomChecks.add(CheckResult("Legacy Layout.Fit settings migrated to VideoWindow", c4))
        list.add(SuiteResult("Layout & VideoWindow Geometry", geomChecks, System.currentTimeMillis() - t2Start))

        // 3. Zoom Math
        val t3Start = System.currentTimeMillis()
        val zoomChecks = mutableListOf<CheckResult>()
        val zMid = ZoomMath.interpolateScale(1.0f, 4.0f, 0.5f)
        val z1 = Math.abs(zMid - 2.0f) < 0.001f
        zoomChecks.add(CheckResult("Logarithmic scale midpoint (1.0..4.0 -> 2.0)", z1))

        var monotonic = true
        var prev = 0f
        for (i in 0..100) {
            val curr = ZoomMath.easeInOut(i / 100f)
            if (curr < prev) monotonic = false
            prev = curr
        }
        zoomChecks.add(CheckResult("Zoom easeInOut monotonic & smooth", monotonic))

        val m = ZoomMoment("m1", 1000L, 500L, ZoomType.ZOOM_IN, 1.0f, 1.4f, holdMs = 300L, returnToStart = true)
        val zBefore = ZoomMath.zoomStateAt(listOf(m), 500L).scale == 1.0f
        val zMidRamp = ZoomMath.zoomStateAt(listOf(m), 1250L).scale > 1.0f
        val zHold = Math.abs(ZoomMath.zoomStateAt(listOf(m), 1600L).scale - 1.4f) < 0.01f
        val zAfter = ZoomMath.zoomStateAt(listOf(m), 2400L).scale == 1.0f
        zoomChecks.add(CheckResult("zoomStateAt continuous through move/hold/return", zBefore && zMidRamp && zHold && zAfter))
        list.add(SuiteResult("Zoom Continuity & Invariants", zoomChecks, System.currentTimeMillis() - t3Start))

        // 4. Caption Grouper & SINGLE_WORD
        val t4Start = System.currentTimeMillis()
        val captionChecks = mutableListOf<CheckResult>()
        val singleWordTmpl = BuiltInTemplates.SINGLE_WORD_CALM
        val rawWords = listOf(
            Word("This", 0L, 300L),
            Word("is", 350L, 450L),
            Word("a", 460L, 550L),
            Word("great", 600L, 950L)
        )
        val singleGroups = CaptionGrouper.group(rawWords, singleWordTmpl, ManualBreaks(), syncMs = 0)
        val g1 = singleGroups.size == rawWords.size && singleGroups.all { it.words.size == 1 }
        captionChecks.add(CheckResult("SINGLE_WORD creates one group per word", g1))

        val g2 = singleGroups.zipWithNext().all { (a, b) -> a.endMs < b.startMs }
        captionChecks.add(CheckResult("SINGLE_WORD groups never overlap", g2))

        val g3 = singleGroups.mapIndexed { idx, g -> g.startMs == rawWords[idx].startMs }.all { it }
        captionChecks.add(CheckResult("SINGLE_WORD group starts at word start", g3))
        list.add(SuiteResult("Caption Grouper & SINGLE_WORD", captionChecks, System.currentTimeMillis() - t4Start))

        // 5. Keyword Picker
        val t5Start = System.currentTimeMillis()
        val kwChecks = mutableListOf<CheckResult>()
        val wordsForKw = listOf(
            Word("The", 0L, 200L),
            Word("$500", 250L, 500L),
            Word("secret", 550L, 900L),
            Word("formula", 950L, 1200L)
        )
        val groupKw = com.example.domain.caption.CaptionGroup(wordsForKw, 0L, 1200L)
        val picked = RuleBasedKeywordPicker.pick(listOf(groupKw), wordsForKw)
        val k1 = picked.contains(1) // $500 picked
        kwChecks.add(CheckResult("RuleBasedKeywordPicker picks currencies & numbers", k1))
        val k2 = !picked.contains(0) // "The" filtered
        kwChecks.add(CheckResult("Stopwords filtered out", k2))
        list.add(SuiteResult("Rule-Based Keyword Picker", kwChecks, System.currentTimeMillis() - t5Start))

        // 6. Sharpness Meter, Single Resample & Encoding
        val t6Start = System.currentTimeMillis()
        val sharpChecks = mutableListOf<CheckResult>()
        val uLandscapeFill = SharpnessMeter.effectiveUpscale(Layout.Fill(), emptyList(), 1920, 1080, 1080, 1920)
        sharpChecks.add(CheckResult("1080p landscape in 9:16 Fill upscale ~1.78x (Soft)", Math.abs(uLandscapeFill - 1.777f) < 0.05f && SharpnessMeter.rate(uLandscapeFill) == SharpnessRating.SOFT))

        val composed = SharpnessMeter.composeNormalizedSourceRect(NormRect(0.2f, 0.1f, 0.8f, 0.9f), ZoomState(1.5f, 0.5f, 0.5f))
        val cValid = composed.left >= 0.2f && composed.right <= 0.8f && composed.top >= 0.1f && composed.bottom <= 0.9f
        sharpChecks.add(CheckResult("Single-resample composed source rect stays strictly inside crop", cValid))

        val br30 = EncodingConfigHelper.computeTargetBitrateBps(EncodingQualityPreset.HIGH, 1080, 1920, 30f, false)
        val br60 = EncodingConfigHelper.computeTargetBitrateBps(EncodingQualityPreset.HIGH, 1080, 1920, 60f, false)
        sharpChecks.add(CheckResult("Bitrate scales up for 60fps vs 30fps", br60 > br30))
        list.add(SuiteResult("Sharpness Meter & Single Resample", sharpChecks, System.currentTimeMillis() - t6Start))

        suiteResults = list
        isRunning = false
    }

    LaunchedEffect(Unit) {
        runAllTests()
    }

    val totalSuites = suiteResults.size
    val passedSuites = suiteResults.count { it.passed }
    val allPassed = totalSuites > 0 && passedSuites == totalSuites

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Ground)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Surface)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "Self-Test & Diagnostics",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (allPassed) Accent else Color(0xFFEF5350))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (allPassed) "$passedSuites/$totalSuites PASSED" else "$passedSuites/$totalSuites PASSING",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (allPassed) OnAccent else Color.White
                    )
                }
            }
        },
        containerColor = Ground
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Pure shared functions preview & export parity",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
                Button(
                    onClick = { runAllTests() },
                    colors = ButtonDefaults.buttonColors(containerColor = Raised),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("retest_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Re-test",
                        tint = TextPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Re-run", fontSize = 13.sp, color = TextPrimary)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(suiteResults) { suite ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Surface)
                            .border(
                                width = if (suite.passed) 0.dp else 1.5.dp,
                                color = if (suite.passed) Color.Transparent else Color(0xFFEF5350),
                                shape = RoundedCornerShape(16.dp)
                            )
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = suite.title,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "${suite.elapsedMs} ms",
                                    fontSize = 12.sp,
                                    color = TextSecondary,
                                    modifier = Modifier.padding(end = 8.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(if (suite.passed) Accent else Color(0xFFEF5350)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (suite.passed) Icons.Default.Check else Icons.Default.Close,
                                        contentDescription = if (suite.passed) "Passed" else "Failed",
                                        tint = if (suite.passed) OnAccent else Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        suite.checks.forEach { check ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (check.passed) Icons.Default.Check else Icons.Default.Close,
                                    contentDescription = null,
                                    tint = if (check.passed) Accent else Color(0xFFEF5350),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = check.name,
                                    fontSize = 13.sp,
                                    color = if (check.passed) TextPrimary else Color(0xFFEF5350)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}
