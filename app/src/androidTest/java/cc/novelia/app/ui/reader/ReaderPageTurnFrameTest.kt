package cc.novelia.app.ui.reader

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.TextPart
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.LocalReducedMotion
import java.io.File
import java.io.FileInputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Capture actual rendered pixels around the page commit, using the production reader unchanged. */
class ReaderPageTurnFrameTest {
    @get:Rule val compose = createComposeRule()
    private val state = EInkPageState(null)
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val events = mutableListOf<String>()
    private val settings = ReaderSettings(paginationMode = "auto", tapPageTurn = true,
        scrollPageTurn = true, horizontalPageTurn = true, fontSize = 19f, indent = false)
    private val paragraphs = List(120) { index ->
        val marker = ('A'.code + index % 26).toChar().toString().repeat(10)
        ReadingParagraph(index, listOf(TextPart("第 %03d 行  %s".format(index + 1, marker), "gpt")))
    }
    private val output by lazy {
        File(instrumentation.targetContext.getExternalFilesDir(null), "page-turn-frames").apply { mkdirs() }
    }

    private fun fixture(fullScreen: Boolean = false, content: List<ReadingParagraph> = paragraphs, pageColumns: Int = 1, rightToLeft: Boolean = false) {
        assertTrue("Device animations must be enabled", ValueAnimator.areAnimatorsEnabled())
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(if(pageColumns == 2) 1f else if (fullScreen) 4f else 2f), LocalReducedMotion provides false,
                    LocalEInkMode provides false) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF333333)), contentAlignment = Alignment.Center) {
                        val viewport = if(pageColumns == 2) Modifier.requiredSize(800.dp, 420.dp)
                            else if (fullScreen) Modifier.fillMaxSize() else Modifier.size(327.dp, 420.dp)
                        EInkPage(content, settings.copy(tapPageTurn = pageColumns == 1, horizontalRightToLeft = rightToLeft), state, viewport.testTag("frame-reader"),
                            imageModel = { null }, onToggleMenu = {}, onSelect = {},
                            onPage = { direction ->
                                events += "${SystemClock.elapsedRealtime()},commit,${state.pageIndex},${state.pageIndex + direction * state.visiblePageCount}"
                                state.move(direction)
                            }, background = Color.White, foreground = Color.Black,
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp), pageColumns = pageColumns)
                    }
                }
            }
        }
        compose.waitUntil(15_000) { state.ready && state.pages.size > 4 }
        compose.waitForIdle()
    }

    private fun screenshot(name: String): Bitmap {
        val bitmap = compose.onNodeWithTag("frame-reader").captureToImage().asAndroidBitmap()
        File(output, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    private fun difference(a: Bitmap, b: Bitmap, inkOnly: Boolean): Double {
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        val pa = IntArray(a.width * a.height)
        val pb = IntArray(pa.size)
        a.getPixels(pa, 0, a.width, 0, 0, a.width, a.height)
        b.getPixels(pb, 0, b.width, 0, 0, b.width, b.height)
        var changed = 0
        for (i in pa.indices) {
            val ra = android.graphics.Color.red(pa[i])
            val rb = android.graphics.Color.red(pb[i])
            if (if (inkOnly) (ra < 128) != (rb < 128) else kotlin.math.abs(ra - rb) > 2) changed++
        }
        return changed.toDouble() / pa.size
    }

    private fun gesture(kind: String, forward: Boolean) {
        compose.onNodeWithTag("frame-reader").performTouchInput {
            when (kind) {
                "tap" -> click(Offset(if (forward) width * .85f else width * .15f, centerY))
                "horizontal" -> swipe(Offset(width * (if (forward) .82f else .18f), centerY),
                    Offset(width * (if (forward) .18f else .82f), centerY), durationMillis = 240)
                "vertical" -> swipe(Offset(centerX, height * (if (forward) .82f else .18f)),
                    Offset(centerX, height * (if (forward) .18f else .82f)), durationMillis = 240)
                else -> error(kind)
            }
        }
    }

    @Test fun committedFramesDoNotReturnToThePreviousPage() {
        checkCommittedFrames(paragraphs, "")
    }

    @Test fun programmaticTurnsPassThroughIntermediateFrames() {
        fixture()
        val before = screenshot("programmatic-before")
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { state.move(1) }
            compose.mainClock.advanceTimeBy(80)
            val middle = screenshot("programmatic-middle")
            compose.mainClock.advanceTimeBy(500)
            val after = screenshot("programmatic-after")
            assertEquals(1, state.pageIndex)
            assertTrue("自动翻页应经过中间帧", difference(middle, before, true) > .005)
            assertTrue("中间帧不能直接显示最终页面", difference(middle, after, true) > .005)
        } finally { compose.mainClock.autoAdvance = true }
    }

    @Test fun dualPageButtonsAndSwipesBlendAtTheSameCoordinates() {
        fixture(pageColumns = 2)
        val before = screenshot("dual-fade-before")
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { state.move(1) }
            compose.mainClock.advanceTimeBy(64)
            val middle = screenshot("dual-fade-middle")
            compose.mainClock.advanceTimeBy(300)
            val after = screenshot("dual-fade-after")
            assertEquals(2, state.pageIndex)
            assertStationaryBlend(before, middle, after)

            gesture("horizontal", forward = false)
            compose.mainClock.advanceTimeBy(32)
            val swipeMiddle = screenshot("dual-swipe-middle")
            compose.mainClock.advanceTimeBy(300)
            val returned = screenshot("dual-swipe-after")
            assertEquals(0, state.pageIndex)
            assertStationaryBlend(after, swipeMiddle, returned)
            assertEquals(0.0, difference(before, returned, true), .001)
        } finally { compose.mainClock.autoAdvance = true }
    }

    @Test fun rightToLeftSwipesAndDefaultTapsUseTheSamePageOrder() {
        fixture(rightToLeft = true)
        gesture("horizontal", forward = false)
        compose.runOnIdle { assertEquals(1, state.pageIndex) }
        gesture("tap", forward = false)
        compose.runOnIdle { assertEquals(2, state.pageIndex) }
        gesture("horizontal", forward = true)
        compose.runOnIdle { assertEquals(1, state.pageIndex) }
        gesture("tap", forward = true)
        compose.runOnIdle { assertEquals(0, state.pageIndex) }
    }

    @Test fun rightToLeftSpreadsPlaceTheFirstPageOnTheRightAndTurnTwoPagesAtATime() {
        fixture(pageColumns = 2, rightToLeft = true)
        val firstLine = hasText("第 001 行", substring = true)
        compose.onNode(firstLine and hasAnyAncestor(hasTestTag("reader-right-page")), useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(firstLine and hasAnyAncestor(hasTestTag("reader-left-page")), useUnmergedTree = true).assertDoesNotExist()
        gesture("horizontal", forward = false)
        compose.runOnIdle { assertEquals(2, state.pageIndex) }
        gesture("horizontal", forward = true)
        compose.runOnIdle { assertEquals(0, state.pageIndex) }
    }

    /** 原位混合的每个像素都应位于两张静止页面的颜色区间内；平移会在原本留白处产生文字。 */
    private fun assertStationaryBlend(before: Bitmap, middle: Bitmap, after: Bitmap) {
        assertTrue("双页翻页应经过中间帧", difference(middle, before, false) > .001)
        assertTrue("中间帧不能直接显示最终页面", difference(middle, after, false) > .001)
        val oldPixels = IntArray(before.width * before.height)
        val middlePixels = IntArray(oldPixels.size)
        val newPixels = IntArray(oldPixels.size)
        before.getPixels(oldPixels, 0, before.width, 0, 0, before.width, before.height)
        middle.getPixels(middlePixels, 0, middle.width, 0, 0, middle.width, middle.height)
        after.getPixels(newPixels, 0, after.width, 0, 0, after.width, after.height)
        val displaced = oldPixels.indices.count { index ->
            val old = android.graphics.Color.red(oldPixels[index])
            val next = android.graphics.Color.red(newPixels[index])
            val value = android.graphics.Color.red(middlePixels[index])
            value < minOf(old, next) - 4 || value > maxOf(old, next) + 4
        }
        assertTrue("正文与中缝应原位淡化，越界像素：$displaced", displaced.toDouble() / oldPixels.size < .001)
    }

    @Test fun changingParagraphNodeCountsDoesNotFlashAfterCommit() {
        val mixed = paragraphs.take(8) + ReadingParagraph(8,
            listOf(TextPart("长段落跨页测试：山间的旅人继续向远处的城镇行进。".repeat(160), "gpt"))) + paragraphs.drop(9)
        checkCommittedFrames(mixed, "mixed-")
    }

    private fun checkCommittedFrames(content: List<ReadingParagraph>, prefix: String) {
        fixture(content = content)
        val report = StringBuilder("gesture,frame,clockMs,page,inkDifferenceToFinal,rawDifferenceToFinal,inkDifferenceToOld\n")
        val failures = mutableListOf<String>()
        try {
            for (kind in listOf("tap", "horizontal")) for (forward in listOf(true, false)) {
                val label = "$prefix$kind-${if (forward) "next" else "previous"}"
                val oldIndex = state.pageIndex
                val targetIndex = oldIndex + if (forward) 1 else -1
                val old = screenshot("$label-before")
                val frames = mutableListOf<Triple<Long, Int, Bitmap>>()
                compose.mainClock.autoAdvance = false
                try {
                    gesture(kind, forward)
                    var committedFrames = 0
                    for (frame in 0 until 40) {
                        compose.mainClock.advanceTimeByFrame()
                        val bitmap = screenshot("$label-%02d".format(frame))
                        val page = state.pageIndex
                        frames += Triple(compose.mainClock.currentTime, page, bitmap)
                        if (page == targetIndex) committedFrames++
                        if (committedFrames >= 10) break
                    }
                } finally {
                    compose.mainClock.autoAdvance = true
                }
                compose.waitForIdle()
                val final = screenshot("$label-final")
                assertEquals("$label must commit once", targetIndex, state.pageIndex)
                assertTrue("Fixture must distinguish neighboring pages", difference(old, final, true) > .01)
                frames.forEachIndexed { frame, (time, page, bitmap) ->
                    val ink = difference(bitmap, final, true)
                    val raw = difference(bitmap, final, false)
                    val oldInk = difference(bitmap, old, true)
                    report.append("$label,$frame,$time,$page,$ink,$raw,$oldInk\n")
                    // Ignore the intentional light tap-zone tint, but not changed glyphs or old-page pixels.
                    if (page == targetIndex && ink > .002) failures += "$label frame=$frame committed=$page inkDifference=$ink"
                }
            }
        } finally {
            File(output, "${prefix}controlled-frames.csv").writeText(report.toString(), Charsets.UTF_8)
            File(output, "${prefix}controlled-events.csv").writeText(events.joinToString("\n"), Charsets.UTF_8)
            instrumentation.sendStatus(0, Bundle().apply { putString("frameReport", output.absolutePath) })
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun recordRealTimeTurns() {
        fixture(fullScreen = true)
        val node = compose.onNodeWithTag("frame-reader")
        val bounds = node.fetchSemanticsNode().boundsInRoot
        val movie = File(output, "realtime-paced-turns.mp4")
        val start = SystemClock.elapsedRealtime()
        val recording = instrumentation.uiAutomation.executeShellCommand(
            "screenrecord --size 720x1280 --bit-rate 6000000 --time-limit 35 ${movie.absolutePath}")
        try {
            Thread.sleep(1200)
            screenshot("paced-page-0")
            compose.mainClock.autoAdvance = false
            for (round in 0 until 2) for (kind in listOf("tap", "horizontal", "vertical")) for (forward in listOf(true, false)) {
                val before = state.pageIndex
                events += "${SystemClock.elapsedRealtime()},gesture-$round-$kind-${if (forward) "next" else "previous"},$before"
                if (kind == "tap") {
                    gesture(kind, forward)
                } else {
                    val size = node.fetchSemanticsNode().boundsInRoot.size
                    val horizontal = kind == "horizontal"
                    val startPoint = if (horizontal) Offset(size.width * (if (forward) .82f else .18f), size.height / 2)
                        else Offset(size.width / 2, size.height * (if (forward) .82f else .18f))
                    val endPoint = if (horizontal) Offset(size.width * (if (forward) .18f else .82f), size.height / 2)
                        else Offset(size.width / 2, size.height * (if (forward) .18f else .82f))
                    node.performTouchInput { down(startPoint) }
                    for (step in 1..15) {
                        node.performTouchInput { advanceEventTime(16); moveTo(startPoint + (endPoint - startPoint) * (step / 15f)) }
                        compose.mainClock.advanceTimeByFrame()
                        Thread.sleep(16)
                    }
                    node.performTouchInput { up() }
                }
                repeat(35) { compose.mainClock.advanceTimeByFrame(); Thread.sleep(16) }
                // 传统分页仅响应点击和横滑。保留竖滑录像，并校验旧设置不会触发翻页。
                val step = when { kind == "vertical" -> 0; forward -> 1; else -> -1 }
                assertEquals("$kind forward=$forward", before + step, state.pageIndex)
                screenshot("paced-page-${state.pageIndex}")
            }
            compose.mainClock.autoAdvance = true
            FileInputStream(recording.fileDescriptor).use { stream -> stream.copyTo(java.io.ByteArrayOutputStream()) }
        } finally {
            compose.mainClock.autoAdvance = true
            recording.close()
            File(output, "paced-events.csv").writeText(events.joinToString("\n"), Charsets.UTF_8)
            File(output, "paced-metadata.txt").writeText(
                "recordingCommandElapsedMs=$start\nboundsInRoot=$bounds\n" +
                    "display=${instrumentation.targetContext.resources.displayMetrics}\n", Charsets.UTF_8)
            instrumentation.sendStatus(0, Bundle().apply { putString("frameReport", output.absolutePath) })
        }
        assertTrue("screenrecord must create a nonempty movie", movie.length() > 1000)
    }
}
