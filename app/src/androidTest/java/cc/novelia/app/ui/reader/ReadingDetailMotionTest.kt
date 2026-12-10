package cc.novelia.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.NoteColor
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.ReadingTextMatch
import cc.novelia.app.reader.TextPart
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.AppTextField
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReadingDetailMotionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun underlineGrowsOnlyUnderTheSelectedCharactersAcrossLines() {
        val range = TextRange(2, 9)
        var marked by mutableStateOf(false)
        var reduced by mutableStateOf(false)
        var paper by mutableStateOf(false)
        compose.setContent { NoveliaTheme("light") { AppInteractionMode(paper, reduced) {
            AppTextField(TextFieldValue("甲乙丙丁戊\n己庚辛壬癸"), {}, Modifier.width(240.dp).testTag("text"),
                readOnly = true, textOverlay = selectionUnderlines(if (marked) setOf(range) else emptySet(), Color.Magenta))
        } } }
        fun linePixels(): Map<Int, List<Int>> {
            val image = compose.onNodeWithTag("text").captureToImage().toPixelMap()
            return (0 until image.height).associateWith { y ->
                (0 until image.width).filter { x ->
                    val p = image[x,y]
                    p.red > .8f && p.green < .45f && p.blue > .8f
                }
            }.filterValues { it.isNotEmpty() }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            assertTrue(linePixels().isEmpty())
            compose.runOnIdle { marked = true }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(64)
            val middle = linePixels().values.sumOf { it.size }
            compose.mainClock.advanceTimeBy(250)
            val full = linePixels()
            assertTrue("应有划线中间帧", middle in 1 until full.values.sumOf { it.size })
            val firstRow = full.getValue(full.keys.min())
            val lastRow = full.getValue(full.keys.max())
            assertTrue("跨行划线的起点不同", firstRow.first() > lastRow.first())
            assertTrue("末行只画到选区末尾", firstRow.last() > lastRow.last())
            compose.runOnIdle { marked = false; reduced = true }
            compose.mainClock.advanceTimeByFrame()
            assertTrue(linePixels().isEmpty())
            compose.runOnIdle { reduced = false; paper = true; marked = true }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(full, linePixels())
        } finally { compose.mainClock.autoAdvance = true }
    }

    @Test fun newUnderlinesAnimateInPlainInlineAndPagedText() {
        val part = TextPart("甲乙丙丁戊己庚辛壬癸", "gpt")
        val paragraph = ReadingParagraph(0, listOf(part))
        val settings = ReaderSettings(indentSize = 0)
        val page = EInkPageState(null)
        var marked by mutableStateOf(false)
        compose.setContent { NoveliaTheme("light") { AppInteractionMode(false, false) {
            val marks = if (marked) listOf(ReaderAnnotation(ReadingTextMatch(0, 0, 1, 9), NoteColor.Blue)) else emptyList()
            Column(Modifier.width(260.dp).background(Color.White)) {
                Box(Modifier.testTag("plain")) {
                    ReaderTextParagraph(paragraph, settings, Unit, Color.Black, {}, {}, null, annotations = marks) { _, _ -> }
                }
                Box(Modifier.testTag("inline")) {
                    ReaderInlineText(part, settings, Color.Black, {}, {}, {}, marks, emptyList()) { _, _ -> }
                }
                EInkPage(listOf(paragraph), settings, page, Modifier.size(260.dp, 100.dp).testTag("page"),
                    imageModel = { null }, onToggleMenu = {}, onSelect = {}, onPage = {}, annotations = marks)
            }
        } } }
        compose.waitUntil(10_000) { page.ready }
        val tags = listOf("plain", "inline", "page")
        fun bluePixels(tag: String): Int {
            val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
            return (0 until pixels.height).sumOf { y ->
                (0 until pixels.width).count { x -> pixels[x, y].let { it.blue > it.red + .25f && it.blue > it.green + .12f } }
            }
        }
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { marked = true }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(64)
            val middle = tags.associateWith(::bluePixels)
            compose.mainClock.advanceTimeBy(250)
            for (tag in tags) assertTrue("$tag 应从选区起点逐步画线", middle.getValue(tag) in 1 until bluePixels(tag))
            compose.runOnIdle { marked = false }
            compose.mainClock.advanceTimeBy(250)
            for (tag in tags) assertEquals(0, bluePixels(tag))
        } finally { compose.mainClock.autoAdvance = true }
    }

    @Test fun cacheArrowWaitsForSuccessAndBothStaticModesShowTheFinalIconImmediately() {
        var success by mutableStateOf(false)
        var reduced by mutableStateOf(false)
        var paper by mutableStateOf(false)
        compose.setContent { NoveliaTheme("light") { AppInteractionMode(paper, reduced) {
            CompositionLocalProvider(LocalContentColor provides Color.Black) {
                Box(Modifier.background(Color.White)) { ChapterCacheResultIcon(success, Modifier.testTag("cache")) }
            }
        } } }
        fun ink(): Set<Int> {
            val image = compose.onNodeWithTag("cache").captureToImage().toPixelMap()
            return (0 until image.width * image.height).filterTo(mutableSetOf()) {
                image[it % image.width, it / image.width].red < .5f
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            val arrow = ink()
            compose.runOnIdle { success = true }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(64)
            val middle = ink()
            compose.mainClock.advanceTimeBy(220)
            val check = ink()
            assertNotEquals(arrow, middle)
            assertNotEquals(check, middle)
            assertNotEquals(arrow, check)
            compose.runOnIdle { success = false }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(arrow, ink())
            compose.runOnIdle { reduced = true; success = true }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(check, ink())
            compose.runOnIdle { reduced = false; paper = true; success = false }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(arrow, ink())
            compose.runOnIdle { success = true }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(check, ink())
        } finally { compose.mainClock.autoAdvance = true }
    }

    @Test fun seekMarkerStaysAtTheFirstFractionAndSnapsWhenMotionIsDisabled() {
        var origin by mutableStateOf<Float?>(null)
        var progress by mutableFloatStateOf(.65f)
        var reduced by mutableStateOf(false)
        var paper by mutableStateOf(false)
        compose.setContent { NoveliaTheme("light") { AppInteractionMode(paper, reduced) {
            Box(Modifier.width(320.dp).background(Color.White)) {
                ReaderSeekBar(progress, null, true, Color.Black, { progress = it },
                    originFraction = origin, trackBackground = Color.White)
            }
        } } }
        fun ringInk(): Int {
            val image = compose.onNodeWithTag("reader-seek-bar").captureToImage().toPixelMap()
            val rail = with(compose.density) { 2.dp.toPx() } + 1f
            // 取轨道外侧的环线；滑块与活动进度填充都在采样区之外。
            return (image.width / 6 until image.width / 3).sumOf { x ->
                (0 until image.height).count { y ->
                    kotlin.math.abs(y + .5f - image.height / 2f) > rail && image[x,y].red < .85f
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            assertEquals(0, ringInk())
            compose.runOnIdle { origin = .25f }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(48)
            val middle = ringInk()
            compose.mainClock.advanceTimeBy(220)
            val end = ringInk()
            assertTrue("圆环应在原位置出现", end > 0 && middle < end)
            compose.runOnIdle { progress = .85f }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(end, ringInk())
            compose.runOnIdle { reduced = true; origin = null }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(0, ringInk())
            compose.runOnIdle { paper = true; reduced = false; origin = .25f }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(end, ringInk())
        } finally { compose.mainClock.autoAdvance = true }
    }
}
