package cc.novelia.app.ui.discover

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.LocalReducedMotion
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class DiscoverSearchMotionTest {
    @get:Rule val compose = createComposeRule()
    private val field = TextFieldState()
    private var connection: InputConnection? = null
    private var reducedMotion by mutableStateOf(false)

    private fun show() {
        compose.setContent {
            InterceptPlatformTextInput(interceptor = { request, _ ->
                connection = request.createInputConnection(EditorInfo())
                awaitCancellation()
            }) {
                MaterialTheme(colorScheme = lightColorScheme(onSurface = Color.Black, onSurfaceVariant = Color.Blue, primary = Color.Red)) {
                    Box(Modifier.size(180.dp, 60.dp).background(Color.White).testTag("motion-frame")) {
                        CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
                            DiscoverSearchInput(field, {}, Modifier.testTag("input"))
                        }
                    }
                }
            }
        }
        compose.onNodeWithTag("input").performClick()
        compose.waitUntil(5_000) { connection != null }
        compose.mainClock.autoAdvance = false
    }

    private fun ime(edit: InputConnection.() -> Unit) {
        compose.runOnIdle { checkNotNull(connection).edit() }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    // 在白底上，红色光标和蓝色提示边缘叠加会出现紫色。按三个通道分离黑色字形的覆盖率。
    private fun blackInk(color: Color) = (1f - color.red - color.blue + color.green).coerceIn(0f, 1f)

    private fun ink(): Pair<Float, Float> {
        val pixels = compose.onNodeWithTag("motion-frame").captureToImage().toPixelMap()
        var weight = 0f
        var moment = 0f
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val pixel = pixels[x, y]
            val darkness = blackInk(pixel)
            weight += darkness
            moment += y * darkness
        }
        return weight to (moment / weight.coerceAtLeast(1f))
    }

    // 原生和移动中的光标都使用主题红色。逐列取样也能发现同一帧出现两个光标。
    private fun caretColumns(): List<Int> {
        val pixels = compose.onNodeWithTag("motion-frame").captureToImage().toPixelMap()
        return (0 until pixels.width).filter { x ->
            (0 until pixels.height / 3).count { y ->
                val p = pixels[x, y]
                p.red > .85f && p.green < .2f && p.blue < .2f
            } > pixels.height / 10
        }
    }

    private fun caretX(): Float {
        val columns = caretColumns()
        assertTrue("光标应在画面内", columns.isNotEmpty())
        assertEquals("同一帧只应有一条光标", columns.last() - columns.first() + 1, columns.size)
        return columns.average().toFloat()
    }

    @Test fun caretSlidesOnImeEditsAndRetargetsBeforeThePreviousSlideFinishes() {
        show()
        ime { setComposingText("s", 1) }
        compose.mainClock.advanceTimeBy(96)
        val start = caretX()
        ime { commitText("山川日月", 1) }
        assertEquals(4, field.selection.start)
        compose.mainClock.advanceTimeBy(32)
        val entering = caretX()
        compose.mainClock.advanceTimeBy(80)
        val end = caretX()
        assertTrue("上屏时光标应经过中间位置：$start → $entering → $end", start < entering && entering < end)

        ime { deleteSurroundingText(1, 0) }
        compose.mainClock.advanceTimeBy(32)
        val first = caretX()
        ime { deleteSurroundingText(1, 0) }
        assertEquals(2, field.selection.start)
        val retarget = caretX()
        compose.mainClock.advanceTimeBy(32)
        val second = caretX()
        compose.mainClock.advanceTimeBy(80)
        val settled = caretX()
        val oneCharacter = (end - settled) / 2
        assertTrue("退格应从上一帧继续：$end → $first → $retarget → $second → $settled",
            first < end && retarget > end - oneCharacter && retarget <= first + 1 && second < retarget && settled < second)
    }

    @Test fun selectionUsesNativeHighlightAndDisablingMotionSnapsTheCaret() {
        show()
        ime { commitText("山川日月", 1) }
        compose.mainClock.advanceTimeBy(96)
        val end = caretX()
        ime { setSelection(1, 3) }
        assertTrue("选区内不应有插入光标", caretColumns().isEmpty())
        ime { setSelection(0, 0) }
        val start = caretX()
        ime { setSelection(4, 4) }
        compose.mainClock.advanceTimeBy(32)
        val moving = caretX()
        assertTrue(start < moving && moving < end)
        compose.runOnIdle { reducedMotion = true }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(end, caretX(), 1f)
    }

    @Test fun chineseCandidateFadesOnceAndSuccessiveBackspacesFallTogether() {
        show()
        val empty = ink().first
        ime { setComposingText("shuming", 1) }
        assertTrue(ink().first > 0f)
        ime { setComposingText("书名", 1) }
        val composingInk = ink().first
        ime { finishComposingText() }
        val first = ink().first
        compose.mainClock.advanceTimeBy(64)
        val middle = ink().first
        compose.mainClock.advanceTimeBy(112)
        val (settled, baseline) = ink()
        assertTrue("候选 $composingInk，淡入 $first / $middle / $settled", composingInk > first && first < middle && middle < settled)

        ime { deleteSurroundingText(1, 0) }
        compose.mainClock.advanceTimeBy(32)
        ime { deleteSurroundingText(1, 0) }
        assertEquals("", field.text.toString())
        compose.mainClock.advanceTimeBy(80)
        val (falling, below) = ink()
        assertTrue("下落墨量 $falling，重心 $baseline → $below", falling > 0 && falling < settled && below > baseline)
        compose.mainClock.advanceTimeBy(240)
        assertEquals(empty, ink().first, 1f)
    }

    @Test fun disablingMotionDropsInFlightGlyphsAndSubsequentEditsAreImmediate() {
        show()
        val empty = ink().first
        ime { commitText("书", 1) }
        compose.mainClock.advanceTimeBy(180)
        val full = ink().first
        ime { deleteSurroundingText(1, 0) }
        assertTrue(ink().first > 0f)
        compose.runOnIdle { reducedMotion = true }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(empty, ink().first, 1f)
        ime { commitText("书", 1) }
        assertEquals(full, ink().first, 1f)
    }

    @Test fun deletionStaysAtItsVisiblePositionAfterAHorizontalScroll() {
        show()
        ime { commitText("　".repeat(40) + "书", 1) }
        compose.mainClock.advanceTimeBy(200)
        fun glyphCenterX(): Float {
            val pixels = compose.onNodeWithTag("motion-frame").captureToImage().toPixelMap()
            var weight = 0f
            var moment = 0f
            for (x in 0 until pixels.width) for (y in 0 until pixels.height) {
                val darkness = blackInk(pixels[x, y])
                moment += x * darkness
                weight += darkness
            }
            assertTrue("末尾字形应可见", weight > 0f)
            return moment / weight
        }
        val oldCenter = glyphCenterX()
        val oldCaret = caretX()
        ime { deleteSurroundingText(1, 0) }
        compose.mainClock.advanceTimeBy(16)
        val movingCaret = caretX()
        compose.mainClock.advanceTimeBy(64)
        assertEquals(oldCenter, glyphCenterX(), 2f)
        val finalCaret = caretX()
        assertTrue("滚动时光标应在可见起点和终点之间：$oldCaret → $movingCaret → $finalCaret",
            movingCaret in (minOf(oldCaret, finalCaret) - 1)..(maxOf(oldCaret, finalCaret) + 1))
    }
}
