package cc.novelia.app.ui.shelf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SelectionCountMotionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onlyChangedDigitsMoveAndStaticModesSnapToTheLatestCount() {
        var count by mutableIntStateOf(12)
        var reduced by mutableStateOf(false)
        var eInk by mutableStateOf(false)
        compose.setContent { NoveliaTheme("light") { AppInteractionMode(eInk, reduced) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.width(160.dp).background(Color.White).testTag("counter-frame")) {
                    SelectionCountText(count, MaterialTheme.typography.labelLarge.copy(color = Color.Black))
                }
            }
        } } }
        fun pixels(node: SemanticsNodeInteraction = compose.onNodeWithTag("counter-frame")): IntArray {
            val image = node.captureToImage().toPixelMap()
            return IntArray(image.width * image.height) { i -> 255 - (image[i % image.width, i / image.width].toArgb() and 255) }
        }
        fun sameInk(first: IntArray, next: IntArray): Boolean {
            if (first.size != next.size) return false
            // 合成器可能对同一静态字形做灰阶抖动。用整字墨量归一化逐像素差，仍能检出位移和淡入。
            val difference = first.indices.sumOf { kotlin.math.abs(first[it] - next[it]) }
            return difference <= first.sum() * .02
        }
        fun unchangedGlyphs() = listOf("已选 ", "1", " 本").associateWith { text ->
            val node = compose.onNodeWithText(text, useUnmergedTree = true)
            node.getUnclippedBoundsInRoot() to pixels(node)
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            val before = pixels(compose.onNodeWithText("2", useUnmergedTree = true))
            val stationary = unchangedGlyphs()
            compose.runOnIdle { count = 13 }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(48)
            val middle = pixels(compose.onNodeWithText("3", useUnmergedTree = true))
            compose.onNodeWithText("已选 13 本").assertIsDisplayed()
            unchangedGlyphs().forEach { (text, current) ->
                val initial = stationary.getValue(text)
                assertEquals("「$text」的位置", initial.first, current.first)
                assertTrue("「$text」的笔画应保持原样", sameInk(initial.second, current.second))
            }
            compose.mainClock.advanceTimeBy(160)
            val end = pixels(compose.onNodeWithText("3", useUnmergedTree = true))
            assertFalse("中间帧应离开旧数字", sameInk(before, middle))
            assertFalse("中间帧不应立即显示最终数字", sameInk(end, middle))
            compose.runOnIdle { count = 10 }
            compose.mainClock.advanceTimeBy(32)
            compose.runOnIdle { count = 9; reduced = true }
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("已选 9 本").assertIsDisplayed()
            val nine = pixels()
            compose.mainClock.advanceTimeBy(160)
            assertTrue("减少动态效果时应立即落定", sameInk(nine, pixels()))
            compose.runOnIdle { reduced = false; eInk = true; count = 105 }
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("已选 105 本").assertIsDisplayed()
            val latest = pixels()
            compose.mainClock.advanceTimeBy(160)
            assertTrue("电子纸模式应直接显示最新计数", sameInk(latest, pixels()))
        } finally { compose.mainClock.autoAdvance = true }
    }
}
