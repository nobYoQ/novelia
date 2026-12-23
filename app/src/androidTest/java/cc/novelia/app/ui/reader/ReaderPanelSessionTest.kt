@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.reader

import android.animation.ValueAnimator
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.ui.components.base.AppSheet
import cc.novelia.app.ui.theme.LocalReducedMotion
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderPanelSessionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun resettingBookWithRulesInInactiveModeRequiresConfirmation() {
        var independent by mutableStateOf(true)
        var settings by mutableStateOf(ReaderSettings(textReplacements = mapOf("甲" to "乙"))
            .withEInkMode(true).copy(textReplacements = emptyMap()))
        compose.setContent {
            MaterialTheme { ReaderPreferences(settings, independent, { independent = it }) { settings = it } }
        }
        compose.onNodeWithText("仅应用于这本书").performClick()
        compose.onNodeWithText("1 条文字替换规则", substring = true).assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle {
            assertTrue(independent)
            assertEquals("乙", settings.withEInkMode(false).textReplacements["甲"])
        }
        compose.onNodeWithText("仅应用于这本书").performClick()
        compose.onNodeWithText("清除并恢复默认").performClick()
        compose.runOnIdle { assertFalse(independent) }
    }

    @Test fun searchingForBookScopeKeepsTheCurrentTabAndDoesNotEnableOverrides() {
        var settings by mutableStateOf(ReaderSettings())
        compose.setContent {
            MaterialTheme {
                ReaderPreferences(settings, perBook = false, onPerBook = { fail("搜索不应修改单书开关") }) { settings = it }
            }
        }
        compose.onNodeWithText("更多").performClick()
        compose.onNodeWithTag("settings-query").performTextInput("单书设置")
        compose.onNodeWithTag("setting-result-book-scope").performClick()
        compose.onNodeWithText("仅应用于这本书").assertIsDisplayed().assertIsOff()
        compose.onNodeWithText("更多").assertIsSelected()
    }

    @Test fun independentBookSettingsExposeScopeDifferencesAndRestoreDefaultFollowing() {
        var independent by mutableStateOf(true)
        val defaults = ReaderSettings(fontSize = 16.629105f)
        var normalizedDefaults = defaults
        var book by mutableStateOf(defaults.copy(fontSize = 24f, lineHeight = 2.1f, theme = "dark"))
        compose.setContent {
            normalizedDefaults = defaults.inDp(LocalDensity.current)
            MaterialTheme {
                ReaderPreferences(if(independent) book else defaults, independent, { independent = it }, defaultSettings = defaults) { book = it }
            }
        }
        compose.onNodeWithText("仅修改本书").assertIsDisplayed()
        compose.onNodeWithTag("reader-default-字号").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(normalizedDefaults.typographyDp!!.fontSize, book.typographyDp!!.fontSize, 0f); assertEquals(2.1f, book.lineHeight, 0f); assertTrue(independent) }
        compose.onNodeWithText("跟随应用").performScrollTo().performClick().assertIsSelected()
        compose.runOnIdle { assertEquals(defaults.resolvedTheme, book.resolvedTheme); assertEquals(2.1f, book.lineHeight, 0f) }
        compose.onNodeWithText("仅应用于这本书").assertIsDisplayed().performClick()
        compose.onNodeWithText("正在修改默认设置").assertIsDisplayed()
        compose.runOnIdle { assertFalse(independent) }
    }

    @Test fun reopeningPreferencesResetsNavigationButKeepsSavedSettings() {
        var open by mutableStateOf(true)
        var settings by mutableStateOf(ReaderSettings(fontSize = 24f))
        lateinit var state: ReaderPreferencesState
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    state = rememberReaderPreferencesState(open)
                    if(open) AppSheet({ open = false }) { ReaderPreferences(settings, state = state) { settings = it } }
                }
            }
        }
        compose.onNodeWithText("界面").performClick()
        compose.onNodeWithTag("reader-toolbar-transparency").performScrollTo()
        compose.runOnIdle { assertTrue(state.scrollStates[2].value > 0) }
        compose.onNodeWithText("更多").performClick()
        compose.onNodeWithText("朗读").performScrollTo().performClick()
        compose.onNodeWithText("关闭面板").performClick()
        compose.runOnIdle { open = true }
        compose.runOnIdle {
            assertEquals(0, state.tab.intValue)
            assertEquals("", state.expandedGroup.value)
            assertTrue(state.scrollStates.all { it.value == 0 })
            assertEquals(24f, settings.fontSize, .01f)
        }
    }

    @Test fun epubDirectoryTogglesAreIndependentOfEachOtherAndDefaultReaderSettings() {
        var extraEntries by mutableStateOf<Boolean?>(false)
        var byReadingOrder by mutableStateOf<Boolean?>(false)
        var defaultSettings by mutableStateOf(ReaderSettings())
        var independent by mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                ReaderPreferences(defaultSettings, perBook = independent, onPerBook = { independent = it },
                    epubTocIncludeUnlisted = extraEntries, onEpubTocIncludeUnlisted = { extraEntries = it },
                    epubTocByReadingOrder = byReadingOrder, onEpubTocByReadingOrder = { byReadingOrder = it }) { defaultSettings = it }
            }
        }
        compose.onNodeWithText("界面").performClick()
        val additionalToc = compose.onNodeWithText("显示原书目录之外的条目")
        val sortToc = compose.onNodeWithText("按实际阅读顺序排序")
        additionalToc.performScrollTo().assertIsOff()
        compose.onNodeWithText("仅对本书生效。额外条目可能是插图或正文续页。").assertIsDisplayed()
        val before = compose.runOnIdle { defaultSettings }
        additionalToc.performClick().assertIsOn()
        sortToc.performScrollTo().assertIsOff().performClick().assertIsOn()
        compose.runOnIdle { assertEquals(true, extraEntries); assertEquals(true, byReadingOrder); assertFalse(independent); assertEquals(before, defaultSettings) }
        additionalToc.performScrollTo().performClick().assertIsOff()
        compose.runOnIdle { extraEntries = null }
        additionalToc.assertDoesNotExist()
        sortToc.performScrollTo().assertIsOn().performClick().assertIsOff()
        compose.runOnIdle { byReadingOrder = null }
        sortToc.assertDoesNotExist()
    }

    @Test fun panelExpansionAnimatesAndReducedMotionTakesEffectImmediately() {
        assumeTrue(ValueAnimator.areAnimatorsEnabled())
        var reduced by mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalReducedMotion provides reduced) {
                    ResizableReaderSheet({}) { expanded, setExpanded ->
                        Button(onClick = { setExpanded(!expanded) }) { Text("切换高度") }
                    }
                }
            }
        }
        fun height() = compose.onNodeWithTag("reader-resizable-panel").getUnclippedBoundsInRoot().let { (it.bottom - it.top).value }
        val compact = height()
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithText("切换高度").performClick()
            compose.mainClock.advanceTimeBy(80)
            val between = height()
            compose.mainClock.advanceTimeBy(1_500)
            val expanded = height()
            assertTrue("展开应经过中间高度", between > compact && between < expanded)
            compose.runOnIdle { reduced = true }
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("切换高度").performClick()
            compose.mainClock.advanceTimeByFrame()
            assertEquals(compact, height(), 1f)
            compose.onNodeWithText("切换高度").performClick()
            compose.mainClock.advanceTimeByFrame()
            assertEquals(expanded, height(), 1f)
        } finally { compose.mainClock.autoAdvance = true }
    }

    @Test fun handleTracksTheFingerBeforeReleaseAndRecoversOnCancellation() {
        assumeTrue(ValueAnimator.areAnimatorsEnabled())
        compose.setContent {
            MaterialTheme { ResizableReaderSheet({}) { _, _ -> Text("拖动测试") } }
        }
        val handle = compose.onNodeWithTag("reader-sheet-drag-handle", useUnmergedTree = true)
        fun height() = compose.onNodeWithTag("reader-resizable-panel").getUnclippedBoundsInRoot().let { (it.bottom - it.top).value }
        val initial = height()
        handle.performTouchInput {
            down(center)
            moveBy(Offset(0f, -56.dp.toPx()))
        }
        val duringDrag = height()
        handle.performTouchInput { cancel() }
        assertTrue("手指未松开时应已改变面板高度", duringDrag > initial + 10f && duringDrag < initial + 60f)
        assertEquals(initial, height(), 1f)
    }

    @Test fun preferencesHandleDragExpandsAndShortDownwardDragReturnsToHalfHeight() = verifyDragResizing(reduced = false)

    @Test fun reducedMotionPreferencesTitleDragKeepsTheSameTwoHeightStops() = verifyDragResizing(reduced = true)

    private fun verifyDragResizing(reduced: Boolean) {
        if(!reduced) assumeTrue(ValueAnimator.areAnimatorsEnabled())
        var open by mutableStateOf(true)
        var settings by mutableStateOf(ReaderSettings())
        lateinit var state: ReaderPreferencesState
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalReducedMotion provides reduced) {
                    state = rememberReaderPreferencesState(open)
                    if(open) ResizableReaderSheet({ open = false }) { expanded, setExpanded ->
                        ReaderPreferences(settings, state = state, modifier = Modifier.fillMaxSize(), headerActions = {
                            Button(onClick = { setExpanded(!expanded) }) { Text(if(expanded) "收起面板" else "展开面板") }
                        }) { settings = it }
                    }
                }
            }
        }
        fun height() = compose.onNodeWithTag("reader-resizable-panel").getUnclippedBoundsInRoot().let { (it.bottom - it.top).value }
        fun drag(distanceDp: Float) {
            val distance = with(compose.density) { distanceDp.dp.toPx() }
            val target = if(reduced) compose.onNodeWithText("阅读偏好") else compose.onNodeWithTag("reader-sheet-drag-handle", useUnmergedTree = true)
            target.performTouchInput { swipe(center, center + Offset(0f, distance), durationMillis = 300) }
            compose.waitForIdle()
        }
        val halfHeight = height()
        drag(-64f)
        val largeHeight = height()
        assertTrue("上拖应展开为大半屏", largeHeight > halfHeight * 1.4f)
        compose.onNodeWithText("收起面板").assertIsDisplayed()
        drag(40f)
        assertEquals("轻下拖应回到半屏", halfHeight, height(), 1f)
        compose.runOnIdle { assertTrue("大半屏下拖不应关闭面板", open) }

        // 取消和轻微手抖不提交高度变化。
        val cancelDistance = with(compose.density) { 64.dp.toPx() }
        compose.onNodeWithText("阅读偏好").performTouchInput {
            down(center); moveBy(Offset(0f, -cancelDistance)); cancel()
        }
        assertEquals(halfHeight, height(), 1f)
        drag(-8f)
        assertEquals(halfHeight, height(), 1f)

        // 列表与滑条仍优先消费自己的手势。
        compose.onNodeWithText("界面").performClick()
        compose.onNodeWithTag("reader-toolbar-transparency").performScrollTo()
        compose.runOnIdle { assertTrue(state.scrollStates[2].value > 0) }
        assertEquals(halfHeight, height(), 1f)
        compose.onNodeWithTag("reader-toolbar-transparency").performTouchInput {
            swipe(Offset(width * .25f, centerY), Offset(width * .8f, centerY), durationMillis = 300)
        }
        compose.runOnIdle { assertTrue(settings.resolvedToolbarTransparency > .25f) }
        assertEquals(halfHeight, height(), 1f)

        // 拖拽和原有展开按钮共用状态，切换高度不重建偏好会话。
        compose.onNodeWithText("展开面板").performClick()
        assertEquals(largeHeight, height(), 1f)
        drag(40f)
        compose.onNodeWithText("界面").assertIsSelected()
        assertEquals(halfHeight, height(), 1f)
        compose.runOnIdle { assertTrue(settings.resolvedToolbarTransparency > .25f) }
        drag(100f)
        compose.onNodeWithTag("reader-resizable-panel").assertDoesNotExist()
        compose.runOnIdle { assertFalse(open) }
    }
}
