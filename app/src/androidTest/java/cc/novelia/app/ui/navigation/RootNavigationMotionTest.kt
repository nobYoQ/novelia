package cc.novelia.app.ui.navigation

import android.animation.ValueAnimator
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.NoveliaTheme
import cc.novelia.app.ui.theme.baseAppColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class RootNavigationMotionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun eInkSwitchesAllBottomTabsImmediately() = verifyNavigation(eInk = true)

    @Test fun reducedMotionSwitchesAllBottomTabsImmediately() = verifyNavigation(reducedMotion = true)

    @Test fun eInkSwitchesRailItemsImmediately() = verifyNavigation(eInk = true, wide = true)

    @Test fun reducedMotionSwitchesRailItemsImmediately() = verifyNavigation(reducedMotion = true, wide = true)

    @Test fun defaultBottomNavigationRespectsSystemAnimations() = verifyNavigation()

    @Test fun indicatorTravelsThroughTheBarAndRetargetsWithoutMovingTheTabs() {
        assumeTrue(ValueAnimator.areAnimatorsEnabled())
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                NoveliaTheme("light") {
                    var route by remember { mutableStateOf("shelf") }
                    RootNavigationLayout(route, { route = it }, modifier = Modifier
                        .wrapContentSize(Alignment.TopStart, unbounded = true)
                        .requiredSize(360.dp, 520.dp)) { _, _ -> }
                }
            }
        }
        val indicator = baseAppColors(false, false).secondaryContainer.toArgb()
        val bar = compose.onNodeWithTag("root-navigation")
        fun center(): Int {
            val bitmap = bar.captureToImage().asAndroidBitmap()
            val pixels = (0 until bitmap.width).filter { x -> bitmap.getPixel(x, 28) == indicator }
            assertTrue("应有一个可见的指示器", pixels.isNotEmpty())
            return (pixels.first() + pixels.last()) / 2
        }
        fun tab(label: String) = compose.onNode(hasText(label) and hasClickAction())
        val initial = center()
        val bounds = tab("发现").fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = false
        try {
            tab("我的").performSemanticsAction(SemanticsActions.OnClick) { it() }
            compose.mainClock.advanceTimeBy(144)
            tab("我的").assertIsSelected()
            val during = center()
            assertTrue("跨标签滑动时指示器应处于起点和终点之间", during in (initial + 8)..(360 - initial - 8))
            tab("发现").performSemanticsAction(SemanticsActions.OnClick) { it() }
            compose.mainClock.advanceTimeBy(700)
            tab("发现").assertIsSelected()
            assertEquals(bounds, tab("发现").fetchSemanticsNode().boundsInRoot)
            assertEquals(bounds.center.x - bar.fetchSemanticsNode().boundsInRoot.left, center().toFloat(), 2f)
        } finally { compose.mainClock.autoAdvance = true }
    }

    private fun verifyNavigation(eInk: Boolean = false, reducedMotion: Boolean = false, wide: Boolean = false) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                NoveliaTheme("light", eInk = eInk, reducedMotion = reducedMotion) {
                    var route by remember { mutableStateOf("shelf") }
                    RootNavigationLayout(route, { route = it }, modifier = Modifier
                        .wrapContentSize(Alignment.TopStart, unbounded = true)
                        .requiredSize(if (wide) 640.dp else 360.dp, 520.dp)) { _, _ -> }
                }
            }
        }
        val navigation = compose.onNodeWithTag("root-navigation")
        val bounds = navigation.fetchSemanticsNode().boundsInRoot
        assertEquals(wide, bounds.height > bounds.width)
        fun tab(label: String) = compose.onNode(hasText(label) and hasClickAction())
        fun frame() = navigation.captureToImage().asAndroidBitmap()
        val static = eInk || reducedMotion || !ValueAnimator.areAnimatorsEnabled()
        tab("书架").assertIsSelected()
        compose.mainClock.autoAdvance = false
        try {
            var previous = frame()
            for (label in listOf("发现", "社区", "我的", "书架")) {
                // 只触发选中状态变化，避免系统波纹干扰对图标、文字和选中指示器的逐帧比较。
                tab(label).performSemanticsAction(SemanticsActions.OnClick) { it() }
                compose.mainClock.advanceTimeByFrame()
                tab(label).assertIsSelected()
                val first = frame()
                compose.mainClock.advanceTimeBy(64)
                val during = frame()
                compose.mainClock.advanceTimeBy(1000)
                val settled = frame()
                assertFalse("切换到$label 后必须更新选中标记", previous.sameAs(settled))
                if (static) {
                    assertTrue("$label 的选中标记应在首帧就位", first.sameAs(settled))
                    assertTrue("$label 的选中标记不应继续变化", during.sameAs(settled))
                } else {
                    assertFalse("$label 应保留默认切换动画", during.sameAs(settled))
                }
                previous = settled
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}
