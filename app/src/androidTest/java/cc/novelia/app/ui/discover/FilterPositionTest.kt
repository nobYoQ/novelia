package cc.novelia.app.ui.discover

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.data.network.CloudWebFilter
import cc.novelia.app.ui.shelf.CompactCloudControls
import cc.novelia.app.ui.shelf.ShelfControlsPanel
import cc.novelia.app.ui.shelf.ShelfControlsToggle
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.LocalReducedMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FilterPositionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cloudToolbarDoesNotScrollResultsWhenToggledAtTheTop() = checkTopPosition(assistant = false)
    @Test fun auxiliarySearchDoesNotScrollResultsWhenToggledAtTheTop() = checkTopPosition(assistant = true)
    @Test fun cloudToolbarKeepsScrolledBookAttachedToTheViewportThroughoutAnimation() = checkTopPosition(assistant = false, initialIndex = 40)
    @Test fun auxiliarySearchKeepsScrolledBookAttachedToTheViewportThroughoutAnimation() = checkTopPosition(assistant = true, initialIndex = 40)
    @Test fun reducedMotionToolbarPreservesTheScrolledBook() = checkTopPosition(assistant = false, initialIndex = 40, reduced = true)
    @Test fun eInkAssistantPreservesTheScrolledBook() = checkTopPosition(assistant = true, initialIndex = 40, eInk = true)
    @Test fun cloudToolbarDoesNotJumpWhenToggledFromTheEnd() = checkTopPosition(assistant = false, atEnd = true)
    @Test fun auxiliarySearchDoesNotJumpWhenToggledFromTheEnd() = checkTopPosition(assistant = true, atEnd = true)

    private fun checkTopPosition(assistant: Boolean, initialIndex: Int = 0, reduced: Boolean = false, eInk: Boolean = false, atEnd: Boolean = false) {
        var expanded by mutableStateOf(false)
        val initialOffset = if(initialIndex == 0) 0 else 13
        val list = LazyListState(if(atEnd) 99 else initialIndex, initialOffset)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalReducedMotion provides reduced, LocalEInkMode provides eInk) {
                    Column(Modifier.fillMaxSize()) {
                        if(assistant) SearchAssistantPanel("", emptyList(), expanded, { expanded = it }, {}, { _, _ -> }, {})
                        else CompactCloudControls(emptyList(), null, {}, "update", {}, 0, CloudWebFilter(), { _, _ -> },
                            "", {}, {}, {}, expanded = false, onExpanded = {}, countLabel = "100 本", maxHeight = 220.dp,
                            active = true, visible = true, collapsed = !expanded,
                            footer = { ShelfControlsToggle(expanded, false, true) { expanded = !expanded } }) {}
                        AppLazyColumn(Modifier.weight(1f), state = list, listModifier = Modifier.testTag("result-viewport")) {
                            items(100, key = { it }) { index ->
                                // 发现列表行也带有位置动画，同时验证它与视口大小变化的交互。
                                val motion = if(assistant && !reduced && !eInk) Modifier.animateItem(
                                    fadeInSpec = tween(AppMotion.Quick), placementSpec = tween(AppMotion.Standard), fadeOutSpec = tween(AppMotion.Exit)) else Modifier
                                Text("书目 $index", motion.fillMaxWidth().height((96 + index % 3 * 16).dp).testTag("result-$index"))
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        // 初次滚到末尾时会受填满视口的限制，应保留当时首个可见书目；
        // 视口缩小时，允许最后一本书移到下边界之外。
        val anchorIndex = list.firstVisibleItemIndex
        val anchorOffset = list.firstVisibleItemScrollOffset
        fun relativePosition(): Float {
            val viewport = compose.onNodeWithTag("result-viewport").getUnclippedBoundsInRoot()
            val book = compose.onNodeWithTag("result-$anchorIndex").getUnclippedBoundsInRoot()
            return (book.top - viewport.top).value
        }
        val before = relativePosition()
        compose.mainClock.autoAdvance = false
        // 也验证过渡尚未结束时反向切换的情况，而非只检查两个稳定端点。
        for((target, frames) in listOf(true to 24, false to 24, true to 5, false to 4, true to 24, false to 24)) {
            compose.runOnIdle { expanded = target }
            repeat(frames) { frame ->
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
                compose.runOnIdle {
                    assertEquals("Panel toggle must not skip books (expanded=$target, frame=$frame)", anchorIndex, list.firstVisibleItemIndex)
                    assertEquals("Panel toggle must not scroll a partially hidden first book", anchorOffset, list.firstVisibleItemScrollOffset)
                }
                assertEquals("Book must move with its viewport on every frame (expanded=$target, frame=$frame)", before, relativePosition(), 1f)
            }
        }
        compose.mainClock.autoAdvance = true
    }

    @Test fun endingSearchEditingDoesNotCancelTheGestureOrTriggerAnotherCollapse() {
        val draft = TextFieldState()
        var editing by mutableStateOf(false)
        var collapses = 0
        val list = LazyListState(40, 13)
        compose.setContent {
            MaterialTheme {
                DiscoverSearchLayout(draft, "", editing, { if(!it) collapses++; editing = it }, {}) { onPageTurn ->
                    AppLazyColumn(Modifier.fillMaxSize(), state = list, listModifier = Modifier.testTag("scrolling-results"),
                        onPageTurn = onPageTurn) {
                        items(200, key = { it }) { Text("书目 $it", Modifier.height(64.dp)) }
                    }
                }
            }
        }
        compose.onNodeWithTag("discover-search-bar").performClick()
        compose.onNodeWithTag("discover-search-input").assertIsDisplayed()
        compose.onNodeWithTag("scrolling-results").performTouchInput { swipeUp(durationMillis = 600) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertFalse(editing)
            assertEquals(1, collapses)
            assertTrue(list.firstVisibleItemIndex > 40)
        }
        compose.onNodeWithTag("scrolling-results").performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, collapses) }
    }

    @Test fun auxiliarySearchReturnsToTheTopAfterStaticCollapse() {
        var expanded by mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalEInkMode provides true, LocalReducedMotion provides true) {
                    SearchAssistantPanel("", emptyList(), expanded, { expanded = it }, {}, { _, _ -> }, {})
                }
            }
        }
        compose.onNodeWithText("章节数小于").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("assistant-open-library").assertIsNotDisplayed()
        compose.onNodeWithTag("search-assistant-toggle").performClick()
        compose.onNodeWithTag("assistant-all").assertDoesNotExist()
        compose.onNodeWithTag("search-assistant-toggle").performClick()
        compose.onNodeWithTag("assistant-open-library").assertIsDisplayed()
        compose.onNodeWithText("章节数小于").assertIsNotDisplayed()
    }

    @Test fun shelfToolbarReturnsToTheTopAfterAnimatedCollapse() = checkToolbarReopen(false)
    @Test fun shelfToolbarReturnsToTheTopWithReducedMotion() = checkToolbarReopen(true)

    private fun checkToolbarReopen(reduced: Boolean) {
        var expanded by mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalReducedMotion provides reduced) {
                    ShelfControlsPanel(true, !expanded, Modifier.heightIn(max = 180.dp), "controls", onCollapsed = {},
                        footer = { ShelfControlsToggle(expanded, false, true) { expanded = !expanded } }) {
                        repeat(20) { Text("条件 $it", Modifier.height(60.dp).testTag("condition-$it")) }
                    }
                }
            }
        }
        compose.onNodeWithTag("condition-19").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("shelf-controls-toggle").performClick()
        compose.onNodeWithTag("controls").assertDoesNotExist()
        compose.onNodeWithTag("shelf-controls-toggle").performClick()
        compose.onNodeWithTag("condition-0").assertIsDisplayed()
        compose.onNodeWithTag("condition-19").assertIsNotDisplayed()
    }
}
