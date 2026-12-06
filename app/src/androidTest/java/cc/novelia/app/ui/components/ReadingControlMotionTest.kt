package cc.novelia.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.book.ChapterOrderButton
import cc.novelia.app.ui.reader.SpeechPlayPauseIcon
import cc.novelia.app.ui.shelf.ShelfDropGap
import cc.novelia.app.ui.shelf.shelfDropOffset
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import cc.novelia.app.ui.theme.appReducedMotion
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReadingControlMotionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun shelfOrderAndSpeechAnimateLocallyAndSnapInBothStaticModes() {
        var active by mutableStateOf(false)
        var reduced by mutableStateOf(false)
        var eInk by mutableStateOf(false)
        compose.setContent {
            NoveliaTheme("light") { AppInteractionMode(eInk, reduced) {
                Column(Modifier.fillMaxSize().background(Color.White), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    val gap = if (active) ShelfDropGap("a", "b", vertical = true) else null
                    for (key in listOf("a", "b")) {
                        Box(Modifier.shelfDropOffset(key, gap, true, appReducedMotion()).size(32.dp).testTag(key))
                    }
                    ChapterOrderButton(active, { active = !active })
                    CompositionLocalProvider(LocalContentColor provides Color.Black) {
                        SpeechPlayPauseIcon(active, Modifier.testTag("speech"))
                    }
                }
            } }
        }
        fun shelfSpace(): Float = compose.onNodeWithTag("b").fetchSemanticsNode().boundsInRoot.top -
            compose.onNodeWithTag("a").fetchSemanticsNode().boundsInRoot.bottom
        fun speechSlit(): Int {
            val pixels = compose.onNodeWithTag("speech").captureToImage().toPixelMap()
            return (pixels.width / 3 until pixels.width * 2 / 3).count { pixels[it, pixels.height / 2].red > .5f }
        }
        fun glyphInk(text: String, firstHalf: Boolean): IntArray {
            val pixels = compose.onNodeWithText(text, useUnmergedTree = true).captureToImage().toPixelMap()
            val width = pixels.width / 2
            val left = if (firstHalf) 0 else pixels.width - width
            return IntArray(width * pixels.height) { (255 * (1f - pixels[left + it % width, it / width].green)).toInt() }
        }
        fun sameGlyph(a: IntArray, b: IntArray) = a.size == b.size &&
            a.indices.sumOf { kotlin.math.abs(a[it] - b[it]) } <= a.sum() * .025

        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            val startSpace = shelfSpace()
            val startSlit = speechSlit()
            val first = glyphInk("正序", true)
            val suffix = glyphInk("正序", false)
            compose.onNodeWithText("正序").performSemanticsAction(SemanticsActions.OnClick)
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(48)
            val midSpace = shelfSpace()
            val midSlit = speechSlit()
            val midGlyph = glyphInk("倒序", true)
            assertTrue("切换时「序」应保持原样", sameGlyph(suffix, glyphInk("倒序", false)))
            compose.mainClock.advanceTimeBy(200)
            val endSpace = shelfSpace()
            val endSlit = speechSlit()
            val last = glyphInk("倒序", true)
            assertTrue("相邻两本书应逐渐分开", midSpace > startSpace && midSpace < endSpace)
            assertTrue("播放三角形应从中间逐渐分开", startSlit == 0 && midSlit in 1 until endSlit)
            assertFalse(sameGlyph(first, midGlyph))
            assertFalse(sameGlyph(last, midGlyph))

            // 先开始反向过渡，再中途开启减少动效。
            compose.onNodeWithText("倒序").performSemanticsAction(SemanticsActions.OnClick)
            compose.mainClock.advanceTimeBy(48)
            compose.runOnIdle { reduced = true }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(startSpace, shelfSpace(), .1f)
            assertEquals(startSlit, speechSlit())
            assertTrue(sameGlyph(first, glyphInk("正序", true)))
            compose.runOnIdle { reduced = false; eInk = true; active = true }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(endSpace, shelfSpace(), .1f)
            assertEquals(endSlit, speechSlit())
            val staticFirst = glyphInk("倒序", true)
            assertFalse("电子纸模式应立即换字", sameGlyph(first, staticFirst))
            compose.mainClock.advanceTimeBy(200)
            assertTrue("电子纸首帧应为最终字形", sameGlyph(staticFirst, glyphInk("倒序", true)))
            assertTrue("电子纸模式下「序」应保持原样", sameGlyph(suffix, glyphInk("倒序", false)))
        } finally { compose.mainClock.autoAdvance = true }
    }
}
