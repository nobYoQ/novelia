@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
package cc.novelia.app.ui.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.MainActivity
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.EdgeToolbarSettings
import cc.novelia.app.data.model.InlineContent
import cc.novelia.app.data.model.InlineKind
import cc.novelia.app.data.model.LocalChapter
import cc.novelia.app.data.model.LocalDocument
import cc.novelia.app.data.model.LocalReadingContent
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.storage.LocalStore
import cc.novelia.app.reader.ReaderTapAction
import cc.novelia.app.ui.settings.RecentSettings
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderToolbarOverlayTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun automaticReadingPausesInBackgroundAndDoesNotRestartAfterRecreation() = withReader(ReaderSettings()) { _, _ ->
        compose.onNodeWithContentDescription("自动阅读").performClick()
        compose.onNodeWithText("开始自动阅读").performScrollTo().performClick()
        compose.onNodeWithTag("reader-auto-reading").assertExists()
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        compose.waitForIdle()
        compose.onNodeWithTag("reader-auto-reading").assertDoesNotExist()
        compose.onNodeWithTag("reader-scroll").performTouchInput { click(center) }
        compose.onNodeWithContentDescription("自动阅读").performClick()
        compose.onNodeWithText("开始自动阅读").performScrollTo().performClick()
        compose.onNodeWithTag("reader-auto-reading").assertExists()
        compose.activityRule.scenario.recreate()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("reader-scroll").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("reader-auto-reading").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(0, compose.activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    @Test fun orientationAppliesPerBookAndRestoresAfterReaderExit() = withReader(ReaderSettings(orientation = "portrait")) { app, ref ->
        compose.waitUntil(10_000) { compose.activity.requestedOrientation == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT }
        compose.onNodeWithTag("reader-scroll").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 800f) }
        compose.waitUntil(10_000) { (app.store.state.value.positions[ref.key]?.textOffset ?: 0) > 0 }
        val before = app.store.state.value.positions.getValue(ref.key)
        compose.runOnIdle { app.store.update { it.copy(bookSettings = it.bookSettings + (ref.key to it.reader.copy(orientation = "landscape"))) } }
        compose.waitUntil(15_000) { compose.activity.requestedOrientation == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE &&
            compose.activity.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE &&
            compose.onAllNodesWithTag("reader-scroll").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.runOnIdle {
            val after = app.store.state.value.positions.getValue(ref.key)
            assertEquals(before.sourceParagraph, after.sourceParagraph)
            assertEquals(before.textOffset, after.textOffset)
        }
        compose.onNode(hasContentDescription("返回") and hasAnyAncestor(hasTestTag("reader-top-toolbar"))).performClick()
        compose.waitUntil(10_000) { compose.activity.requestedOrientation == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }

    @Test fun automaticPagesKeepExactTextPageCountAndAnchorUnderOverlays() = verifyOverlay("auto")

    @Test fun continuousScrollingKeepsTextCoordinatesAndPositionUnderOverlays() = verifyOverlay("scroll")

    @Test fun scrollingChapterEndDoesNotMoveWhenTheMenuClosesAndReopens() = verifyChapterEndOverlay("scroll")

    @Test fun rowChapterEndDoesNotMoveWhenTheMenuClosesAndReopens() = verifyChapterEndOverlay("row")

    private fun verifyChapterEndOverlay(mode: String) = withReader(
        ReaderSettings(paginationMode = mode, showPageButtons = false, showProgressBar = true),
        listOf(LocalChapter("first", "第一章 终点", List(48) { "第 ${it + 1} 段，列车在小站停下。" }))
    ) { app, ref ->
        val tag = if(mode == "scroll") "reader-scroll" else "reader-page"
        val body = compose.onNodeWithTag(tag)
        if(mode == "scroll") scrollToChapterEnd() else {
            compose.onNodeWithTag("reader-seek-bar").performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
            // 行带分页的横向末页和纵向滚动边界不同，继续向上拖到章末控件收底。
            body.performTouchInput { swipeUp() }
        }
        // 滚动停止后会延迟保存，先等存储位置离开章首，再比较菜单开关前后的锚点。
        compose.waitUntil(10_000) { (app.store.state.value.positions[ref.key]?.index ?: 0) > 0 }
        compose.waitForIdle()
        val end = compose.onNodeWithText("本章完").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val before = snapshot(tag)
        val anchor = app.store.state.value.positions.getValue(ref.key)
        repeat(2) { toggle ->
            compose.mainClock.autoAdvance = false
            try {
                body.performSemanticsAction(SemanticsActions.OnClick)
                compose.mainClock.advanceTimeBy(96)
                assertEquals(before, snapshot(tag))
                compose.mainClock.advanceTimeBy(400)
            } finally { compose.mainClock.autoAdvance = true }
            if(toggle == 0) assertToolbarHidden() else compose.onNodeWithContentDescription("阅读设置").assertIsDisplayed()
            assertEquals(end, compose.onNodeWithText("本章完").fetchSemanticsNode().boundsInRoot)
            assertEquals(before, snapshot(tag))
            assertAnchorEquals(anchor, app.store.state.value.positions.getValue(ref.key))
        }
    }

    @Test fun continuousScrollingKeepsToolbarHiddenAcrossChapters() = verifyChapterNavigation(ReaderSettings(paginationMode = "scroll"))

    @Test fun automaticPagesKeepToolbarHiddenAcrossChapters() = verifyChapterNavigation(ReaderSettings(paginationMode = "auto"))

    @Test fun eInkPagesKeepToolbarHiddenAcrossChapters() = verifyChapterNavigation(ReaderSettings().withEInkMode(true))

    @Test fun eInkScrollingKeepsToolbarHiddenAcrossChapters() = verifyChapterNavigation(ReaderSettings().withEInkMode(true).withPaginationMode("scroll"))

    @Test fun speechIsInTopToolbarAndPreferencesAreInBottomToolbar() = withReader(ReaderSettings()) { _, _ ->
        compose.onNodeWithText("收起工具栏", substring = true).assertDoesNotExist()
        cc.novelia.app.ui.saveTestScreenshot("reader-toolbar-compact.png")
        compose.onNode(hasContentDescription("朗读本章") and hasAnyAncestor(hasTestTag("reader-top-toolbar")))
            .assertIsDisplayed().performClick()
        compose.onNodeWithText("系统朗读").assertIsDisplayed()
        // 弹层拥有独立窗口，系统返回键应先交给弹层，而不是直接调用底下 Activity 的回调。
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.onNode(hasContentDescription("阅读设置") and hasAnyAncestor(hasTestTag("reader-bottom-toolbar")))
            .assertIsDisplayed().performClick()
        compose.onNodeWithText("阅读偏好").assertIsDisplayed()
        compose.onNodeWithText("显示语言").assertIsDisplayed()
        compose.onNodeWithText("关闭面板").performClick()
    }

    @Test fun speechShortcutShowsLanguageAndContinuation() = verifySpeechShortcut(ReaderSettings())

    @Test fun speechShortcutShowsLanguageAndContinuationOnEInk() = verifySpeechShortcut(ReaderSettings().withEInkMode(true))

    private fun verifySpeechShortcut(settings: ReaderSettings) = withReader(settings) { _, _ ->
        compose.onNodeWithContentDescription("朗读本章").performClick()
        compose.onNodeWithText("语言与连续听书").performScrollTo().performClick()
        compose.onNodeWithText("更多").assertIsSelected()
        compose.onNodeWithText("朗读语言").assertIsDisplayed()
        compose.onNodeWithText("连续听书").assertIsDisplayed().performClick()
        compose.onNodeWithText("EPUB 附加显示").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("关闭面板").performClick()
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("常用").assertIsSelected()
    }

    @Test fun scrollingStatusBarTracksProgressAndChapterWithMenusHidden() = withReader(
        ReaderSettings(showPageButtons = false),
        listOf(
            LocalChapter("first", "第一章 " + "很长的章节标题".repeat(12), List(20) { "第${it + 1}段正文。".repeat(30) }),
            LocalChapter("second", "第二章 归来", List(20) { "归途上的第${it + 1}段。".repeat(30) })
        )
    ) { app, ref ->
        compose.onNodeWithTag("reader-chapter-progress").assertTextEquals("本章 0%")
        compose.onNodeWithTag("reader-page-counter").assertDoesNotExist()
        compose.onNodeWithTag("reader-status-clock").assertIsDisplayed()
        val title = compose.onNodeWithTag("reader-status-chapter-title").assertIsDisplayed()
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue("长章节名应在一行内省略", layouts.single().isLineEllipsized(0))
        compose.onNodeWithTag("reader-scroll").performTouchInput { click(center) }
        assertToolbarHidden()
        compose.onNodeWithTag("reader-reading-status-bar").assertIsDisplayed()
        compose.onNodeWithTag("reader-scroll").performScrollToIndex(10)
        val middle = compose.onNodeWithTag("reader-chapter-progress").fetchSemanticsNode()
            .config[SemanticsProperties.Text].single().text.removePrefix("本章 ").removeSuffix("%").toInt()
        assertTrue("滚动到章中应显示中间进度", middle in 1..99)
        scrollToChapterEnd()
        compose.onNodeWithTag("reader-chapter-progress").assertTextEquals("本章 100%")
        screenshot("reader-scroll-status-bar")
        compose.onNodeWithText("阅读下一章").performClick()
        waitForChapter(app, ref, "second")
        compose.onNodeWithTag("reader-status-chapter-title").assertTextEquals("第二章 归来")
        compose.onNodeWithTag("reader-chapter-progress").assertTextEquals("本章 0%")
        assertToolbarHidden()
    }

    @Test fun scrollStatusBarCanBeHiddenPerBookAndRestored() = verifyStatusBarPreference("scroll")

    @Test fun pagedStatusBarCanBeHiddenPerBookAndRestored() = verifyStatusBarPreference("auto")

    @Test fun topBookBarAndBottomProgressStayVisibleWithoutRepaginatingForTheMenu() = verifyTopBar("auto")

    @Test fun scrollingBodyAlsoReservesTopBarSpace() = verifyTopBar("scroll")

    @Test fun rowPagingAlsoReservesTopBarSpace() = verifyTopBar("row")

    private fun verifyTopBar(mode: String) = withReader(
        ReaderSettings(paginationMode = mode, showTopReadingStatusBar = true, topReadingStatusItems = listOf("book"), readingStatusItems = listOf("progress"))
    ) { _, _ ->
        compose.onNodeWithTag("reader-top-status-book-title").assertIsDisplayed().assertTextEquals("工具栏覆盖测试")
        val tag = if(mode == "scroll") "reader-scroll" else "reader-page"
        val body = snapshot(tag)
        val header = compose.onNodeWithTag("reader-top-reading-status-bar").fetchSemanticsNode().boundsInRoot
        assertTrue(body.all { it.second.top >= header.bottom - 1f })
        compose.onNodeWithTag(tag).performTouchInput { click(center) }
        assertToolbarHidden()
        compose.onNodeWithTag("reader-top-status-book-title").assertIsDisplayed()
        compose.onNodeWithTag("reader-chapter-progress").assertIsDisplayed()
        assertEquals(body, snapshot(tag))
    }

    private fun verifyStatusBarPreference(mode: String) = withReader(
        ReaderSettings(paginationMode = mode, showPageButtons = false)
    ) { app, ref ->
        val bodyTag = if(mode == "auto") "reader-page" else "reader-scroll"
        val original = snapshot(bodyTag)
        compose.onNodeWithTag("reader-reading-status-bar").assertIsDisplayed()
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("仅应用于这本书").performClick()
        compose.onNodeWithText("界面").performClick()
        compose.onNodeWithText("底部阅读信息").performScrollTo().performClick()
        compose.onNodeWithText("关闭面板").performClick()
        compose.onNodeWithTag("reader-reading-status-bar").assertDoesNotExist()
        compose.onNodeWithTag("reader-page-counter").assertDoesNotExist()
        compose.onNodeWithTag("reader-seek-bar").assertIsDisplayed()
        compose.onNodeWithTag(bodyTag).performTouchInput { click(center) }
        assertToolbarHidden()
        compose.onNodeWithTag("reader-status-clock").assertDoesNotExist()
        runBlocking { app.store.flush() }
        val saved = LocalStore(compose.activity).state.value
        assertTrue(saved.reader.showReadingStatusBar)
        assertFalse(saved.bookSettings.getValue(ref.key).showReadingStatusBar)
        compose.onNodeWithTag(bodyTag).performTouchInput { click(center) }
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("仅应用于这本书").assertIsDisplayed().performClick()
        compose.onNodeWithText("关闭面板").performClick()
        compose.onNodeWithTag("reader-reading-status-bar").assertIsDisplayed()
        assertEquals("恢复底栏后应回到原有正文布局", original, snapshot(bodyTag))
    }

    @Test fun edgeDotKeepsWindowPositionAcrossReaderMenusStatusBarAndHistory() = withReader(ReaderSettings()) { app, _ ->
        compose.runOnIdle { app.store.update { it.copy(edgeToolbar = EdgeToolbarSettings(position = .7f, idleSeconds = 0)) } }
        fun dotBounds(): Rect {
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("edge-toolbar-dot").fetchSemanticsNodes().isNotEmpty() }
            return compose.onNodeWithTag("edge-toolbar-dot").fetchSemanticsNode().boundsInRoot
        }
        val original = dotBounds()
        repeat(2) {
            compose.onNodeWithTag("reader-scroll").performTouchInput { click(center) }
            compose.onNodeWithTag("edge-toolbar-dot").assertDoesNotExist()
            compose.onNodeWithTag("reader-scroll").performTouchInput { click(center) }
            assertEquals(original, dotBounds())
        }
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(hideStatusBar = true)) } }
        compose.waitUntil(10_000) {
            androidx.core.view.ViewCompat.getRootWindowInsets(compose.activity.window.decorView)
                ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.statusBars()) == false
        }
        assertEquals(original, dotBounds())
        compose.onNodeWithTag("edge-toolbar-dot").performClick()
        compose.onNodeWithText("阅读历史").performClick()
        compose.onNodeWithTag("reader-scroll").assertDoesNotExist()
        assertEquals(original, dotBounds())
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("reader-scroll").assertExists()
        assertEquals(original, dotBounds())
    }

    @Test fun edgeToolbarUsesPerBookEInkForDraggingAndVisibility() = withReader(ReaderSettings()) { app, ref ->
        compose.runOnIdle { app.store.update {
            it.copy(edgeToolbar = EdgeToolbarSettings(idleSeconds = 0),
                bookSettings = it.bookSettings + (ref.key to it.reader.withEInkMode(true)))
        } }
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("reader-page").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("edge-toolbar-dot").fetchSemanticsNodes().isNotEmpty() }
        val body = snapshot("reader-page")
        val dot = compose.onNodeWithTag("edge-toolbar-dot")
        val original = dot.fetchSemanticsNode().boundsInRoot
        dot.performTouchInput { down(center); moveBy(Offset(0f, -120f)) }
        assertEquals("仅单书开启电子纸也不能逐帧拖动", original, dot.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { assertEquals(.55f, app.store.state.value.edgeToolbar.position, 0f) }
        dot.performTouchInput { up() }
        assertTrue(dot.fetchSemanticsNode().boundsInRoot.top < original.top)
        compose.waitUntil(5_000) { app.store.state.value.edgeToolbar.position < .55f }
        compose.mainClock.autoAdvance = false
        dot.performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("edge-toolbar-panel").assertIsDisplayed()
        dot.performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("edge-toolbar-panel").assertDoesNotExist()
        // 面板立即移除后，根导航在下一次重组恢复底层无障碍节点。
        compose.mainClock.advanceTimeByFrame()
        assertEquals(body, snapshot("reader-page"))
        compose.onNodeWithTag("reader-page").performTouchInput { click(center) }
        // 阅读菜单先上报可见状态，根工具栏下一帧接收；这里不推进任何过渡时长。
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        dot.assertDoesNotExist()
    }

    @Test fun firstTapEnableShowsDismissibleGuideOnceWithoutMovingTheReadingPosition() = withReader(
        ReaderSettings(), tapTutorialSeen = false
    ) { app, ref ->
        compose.onNodeWithTag("reader-tap-tutorial").assertDoesNotExist()
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("翻页").performClick()
        compose.onNodeWithText("点击区域翻页").performScrollTo().performClick()
        compose.onNodeWithTag("reader-tap-tutorial").assertDoesNotExist()
        compose.onNodeWithText("关闭面板").performClick()
        val guide = compose.onNodeWithTag("reader-tap-tutorial").assertIsDisplayed()
        val before = app.store.state.value.positions.getValue(ref.key)
        compose.onNodeWithTag("tap-zone-region-0").assertIsDisplayed().assertTextContains("上一屏")
        compose.onNodeWithTag("tap-zone-region-4").assertIsDisplayed().assertTextContains("工具栏")
        compose.onNodeWithTag("tap-zone-region-2").assertIsDisplayed().assertTextContains("下一屏")
        screenshot("reader-tap-tutorial-scroll")
        guide.performTouchInput { click(Offset(width * .85f, centerY)); swipeUp() }
        assertAnchorEquals(before, app.store.state.value.positions.getValue(ref.key))
        assertFalse(app.store.state.value.readerTapTutorialSeen)
        compose.onNodeWithContentDescription("关闭点击翻页引导").assertHeightIsAtLeast(48.dp).performTouchInput { click() }
        guide.assertDoesNotExist()
        assertAnchorEquals(before, app.store.state.value.positions.getValue(ref.key))
        assertTrue(app.store.state.value.reader.tapPageTurn)
        runBlocking { app.store.flush() }
        assertTrue(LocalStore(compose.activity).state.value.readerTapTutorialSeen)
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(tapPageTurn = false)) } }
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(tapPageTurn = true)) } }
        guide.assertDoesNotExist()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("工具栏覆盖测试").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("reader-scroll").fetchSemanticsNodes().isNotEmpty() }
        guide.assertDoesNotExist()
        compose.onNodeWithTag("reader-scroll").performTouchInput { click(Offset(width * .85f, centerY)) }
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.let { it.index > before.index || it.offset > before.offset } == true }
    }

    @Test fun eInkTapGuideDismissesOnBackWithoutLeavingOrRepaginating() = withReader(
        ReaderSettings().withEInkMode(true).copy(tapPageTurn = true), tapTutorialSeen = false
    ) { app, ref ->
        compose.onNodeWithTag("reader-tap-tutorial").assertIsDisplayed()
        val before = app.store.state.value.positions.getValue(ref.key)
        val body = snapshot("reader-page")
        assertReadingControlsAbsent()
        screenshot("reader-tap-tutorial-eink")
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("reader-tap-tutorial").assertDoesNotExist()
        assertEquals(body, snapshot("reader-page"))
        assertAnchorEquals(before, app.store.state.value.positions.getValue(ref.key))
        assertTrue(app.store.state.value.readerTapTutorialSeen)
        compose.onNodeWithTag("reader-page").performTouchInput { click(Offset(width * .85f, centerY)) }
        assertEquals(2, pageNumbers().first)
    }

    @Test fun tapPreferencePersistsPerBookAndScrollsWithoutTogglingTheToolbar() = withReader(ReaderSettings()) { app, ref ->
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("仅应用于这本书").performClick()
        compose.onNodeWithText("翻页").performClick()
        compose.onNodeWithText("点击区域翻页").performScrollTo().performClick()
        screenshot("reader-tap-preference")
        compose.onNodeWithText("关闭面板").performClick()
        runBlocking { app.store.flush() }
        val saved = LocalStore(compose.activity).state.value
        assertFalse(saved.reader.tapPageTurn)
        assertTrue(saved.bookSettings.getValue(ref.key).tapPageTurn)
        val body = compose.onNodeWithTag("reader-scroll")
        body.performTouchInput { click(center) }
        assertToolbarHidden()
        val before = app.store.state.value.positions.getValue(ref.key)
        body.performTouchInput { click(Offset(width * .85f, centerY)) }
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.let { it.index > before.index || it.offset > before.offset } == true }
        assertToolbarHidden()
        body.performTouchInput { click(Offset(width * .15f, centerY)) }
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.let { it.index == before.index && it.offset == before.offset } == true }
        body.performTouchInput { click(center) }
        compose.onNodeWithContentDescription("阅读设置").assertIsDisplayed()
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("翻页").performClick()
        compose.onNodeWithText("点击区域翻页").performScrollTo().performClick()
        compose.onNodeWithText("关闭面板").performClick()
        body.performTouchInput { click(Offset(width * .85f, centerY)) }
        assertToolbarHidden()
        assertAnchorEquals(before, app.store.state.value.positions.getValue(ref.key))
    }

    @Test fun tapZonesCrossChapterBoundariesWhileKeepingTheToolbarHidden() = withReader(
        ReaderSettings(paginationMode = "auto", tapPageTurn = true, showPageButtons = false),
        listOf(LocalChapter("first", "第一章", listOf("短章正文。")), LocalChapter("second", "第二章", listOf("故事到这里结束。")))
    ) { app, ref ->
        compose.onNodeWithTag("reader-page").performTouchInput { click(center) }
        assertToolbarHidden()
        compose.onNodeWithTag("reader-page").performTouchInput { click(Offset(width * .85f, centerY)) }
        waitForChapter(app, ref, "second")
        assertToolbarHidden()
        compose.onNodeWithTag("reader-page").performTouchInput { click(Offset(width * .15f, centerY)) }
        waitForChapter(app, ref, "first")
        assertEquals(pageNumbers().second, pageNumbers().first)
        assertToolbarHidden()
        compose.onNodeWithTag("reader-page").performTouchInput { click(center) }
        compose.onNodeWithContentDescription("搜索本章").performClick()
        compose.onNodeWithTag("reader-page").performTouchInput { click(Offset(width * .85f, centerY)) }
        assertChapterUnchanged(app, ref, "first")
        assertToolbarHidden()
        compose.onNodeWithTag("reader-page").performTouchInput { click(center) }
        compose.onNodeWithText("搜索本章段落").assertIsDisplayed()
        compose.onNodeWithContentDescription("搜索本章").performClick()
    }

    @Test fun readerControlsAndStatusBarRespectPerBookSettingsAcrossChaptersAndExit() = withReader(
        ReaderSettings().withEInkMode(true),
        listOf(
            LocalChapter("first", "第一章 林间旅途", listOf("旅人沿着森林小路前行。".repeat(100))),
            LocalChapter("second", "第二章 归来", listOf("星光照亮归途。".repeat(100)))
        )
    ) { app, ref ->
        fun awaitSystemBars(statusVisible: Boolean, navigationVisible: Boolean = false) {
            compose.waitUntil(10_000) {
                val insets = androidx.core.view.ViewCompat.getRootWindowInsets(compose.activity.window.decorView)
                insets?.isVisible(androidx.core.view.WindowInsetsCompat.Type.statusBars()) == statusVisible &&
                    insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.navigationBars()) == navigationVisible
            }
        }
        awaitSystemBars(true)
        compose.waitForIdle()
        assertEquals("导航栏隐藏后底栏不能留下额外安全区空白",
            compose.onNodeWithTag("reader-bottom-toolbar").fetchSemanticsNode().boundsInRoot.bottom,
            compose.onNodeWithTag("reader-reading-status-bar").fetchSemanticsNode().boundsInRoot.bottom, 1f)
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("仅应用于这本书").performClick()
        compose.onNodeWithText("翻页").performClick()
        compose.onNodeWithText("显示翻页按钮").performScrollTo().performClick()
        compose.onNodeWithText("列表与面板翻屏按钮").performScrollTo().performClick()
        compose.onNodeWithText("上一屏").assertDoesNotExist()
        compose.onNodeWithText("下一屏").assertDoesNotExist()
        compose.onNodeWithText("界面").performClick()
        compose.onNodeWithText("阅读时隐藏状态栏").performScrollTo().performClick()
        screenshot("reader-display-preferences")
        compose.onNodeWithText("关闭面板").performClick()
        awaitSystemBars(false)
        compose.onNodeWithText("上一页").assertDoesNotExist()
        compose.onNodeWithText("下一页").assertDoesNotExist()
        compose.onNodeWithContentDescription("下一章").performClick()
        waitForChapter(app, ref, "second")
        awaitSystemBars(false)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        awaitSystemBars(false)
        screenshot("reader-hidden-status-bar")
        runBlocking { app.store.flush() }
        val saved = LocalStore(compose.activity).state.value
        assertTrue(saved.reader.showPageButtons)
        assertTrue(saved.reader.showEInkScreenButtons)
        assertFalse(saved.reader.hideStatusBar)
        assertFalse(saved.bookSettings.getValue(ref.key).showPageButtons)
        assertFalse(saved.bookSettings.getValue(ref.key).showEInkScreenButtons)
        assertTrue(saved.bookSettings.getValue(ref.key).hideStatusBar)
        compose.onNodeWithContentDescription("返回").performClick()
        awaitSystemBars(true, navigationVisible = true)
        compose.onNodeWithText("工具栏覆盖测试").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("reader-page-counter").fetchSemanticsNodes().isNotEmpty() }
        awaitSystemBars(false)
    }

    @Test fun scrollingSeekReachesLongParagraphsAndChapterBoundariesWithoutTurningChapters() = withReader(
        ReaderSettings(paginationMode = "scroll", showPageButtons = false),
        listOf(LocalChapter("first", "第一章 长段落", listOf("旅人沿着森林小路前行，寻找远处的小镇。".repeat(600))),
            LocalChapter("second", "第二章", listOf("下一章正文。")))
    ) { app, ref ->
        val slider = compose.onNodeWithTag("reader-seek-bar").assertHeightIsAtLeast(48.dp)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(.63f) }
        compose.waitUntil(10_000) { (app.store.state.value.positions[ref.key]?.textOffset ?: 0) > 6000 }
        screenshot("reader-seek-scroll")
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(.2f) }
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.textOffset?.let { it in 1000..4000 } == true }
        val anchor = app.store.state.value.positions.getValue(ref.key)
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("工具栏覆盖测试").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("reader-seek-bar").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        assertAnchorEquals(anchor, app.store.state.value.positions.getValue(ref.key))
        compose.onNodeWithTag("reader-seek-bar").performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        compose.onNodeWithText("上拉加载下一章").assertIsDisplayed()
        assertChapterUnchanged(app, ref, "first")
        compose.onNodeWithTag("reader-seek-preview").assertTextEquals("100%")
        compose.onNodeWithTag("reader-seek-bar").performSemanticsAction(SemanticsActions.SetProgress) { it(.7f) }
        compose.onNodeWithTag("reader-undo-seek").assertIsDisplayed().performClick()
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.textOffset == anchor.textOffset }
        assertEquals(anchor.index, app.store.state.value.positions.getValue(ref.key).index)
        compose.onNodeWithTag("reader-undo-seek").assertDoesNotExist()
        compose.onNodeWithTag("reader-seek-bar").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.let { it.index == 0 && it.offset == 0 } == true }
    }

    @Test fun pagedSeekPreviewsWhileDraggingAndReducedMotionKeepsTheSelectedPage() = withReader(
        ReaderSettings(paginationMode = "auto", showPageButtons = false)
    ) { app, ref ->
        val total = pageNumbers().second
        val slider = compose.onNodeWithTag("reader-seek-bar")
        slider.performTouchInput { down(Offset(width * .2f, centerY)); moveTo(Offset(width * .75f, centerY), delayMillis = 300) }
        compose.waitUntil(10_000) { pageNumbers().first > total / 2 }
        compose.onNodeWithTag("reader-seek-excerpt").assertIsDisplayed()
        slider.performTouchInput { up() }
        compose.onNodeWithTag("reader-seek-excerpt").assertDoesNotExist()
        screenshot("reader-seek-paged")
        compose.runOnIdle { app.store.update { it.copy(reducedMotion = true) } }
        val targetIndex = total / 3
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(targetIndex.toFloat() / (total - 1)) }
        val expected = targetIndex + 1
        compose.waitUntil(10_000) { pageNumbers().first == expected }
        assertChapterProgress(expected, total)
        assertTrue(app.store.state.value.positions.getValue(ref.key).textOffset > 0 || app.store.state.value.positions.getValue(ref.key).index > 1)
        slider.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            .performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionRight) }
        assertEquals(expected + 1, pageNumbers().first)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        assertChapterProgress(total, total)
        compose.onNodeWithTag("reader-chapter-complete").assertIsDisplayed()
        assertChapterUnchanged(app, ref, "first")
        compose.onNodeWithTag("reader-undo-seek").performClick()
        compose.waitUntil(10_000) { pageNumbers().first == 1 }
    }

    @Test fun eInkSeekDefersPageRefreshUntilReleaseAndCancelledPreviewDoesNotNavigate() = withReader(
        ReaderSettings().withEInkMode(true).copy(showPageButtons = false)
    ) { _, _ ->
        val slider = compose.onNodeWithTag("reader-seek-bar").assertHeightIsAtLeast(48.dp)
        val total = pageNumbers().second
        slider.performTouchInput { down(Offset(width * .2f, centerY)); moveTo(Offset(width * .8f, centerY), delayMillis = 300) }
        compose.onNodeWithText("松手跳转").assertIsDisplayed()
        compose.onNodeWithTag("reader-seek-excerpt").assertIsDisplayed()
        assertEquals(1, pageNumbers().first)
        screenshot("reader-seek-eink-preview")
        slider.performTouchInput { cancel() }
        assertEquals(1, pageNumbers().first)
        compose.onNodeWithText("松手跳转").assertDoesNotExist()
        compose.onNodeWithTag("reader-seek-excerpt").assertDoesNotExist()
        compose.onNodeWithTag("reader-undo-seek").assertDoesNotExist()
        slider.performTouchInput { down(Offset(width * .2f, centerY)); moveTo(Offset(width * .8f, centerY), delayMillis = 300); up() }
        compose.waitUntil(10_000) { pageNumbers().first > total / 2 }
        compose.onNodeWithTag("reader-undo-seek").performClick()
        compose.waitUntil(10_000) { pageNumbers().first == 1 }
    }

    @Test fun eInkScrollingSeekCommitsOnReleaseAndRetainsAnExactLongParagraphAnchor() = withReader(
        ReaderSettings().withEInkMode(true).withPaginationMode("scroll").copy(showPageButtons = false)
    ) { app, ref ->
        val before = app.store.state.value.positions.getValue(ref.key)
        val slider = compose.onNodeWithTag("reader-seek-bar")
        slider.performTouchInput { down(Offset(width * .1f, centerY)); moveTo(Offset(width * .65f, centerY), delayMillis = 300) }
        assertAnchorEquals(before, app.store.state.value.positions.getValue(ref.key))
        slider.performTouchInput { up() }
        compose.waitUntil(10_000) { (app.store.state.value.positions[ref.key]?.index ?: 0) >= 3 }
        assertTrue((app.store.state.value.positions[ref.key]?.textOffset ?: 0) > 0)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.let { it.index == 0 && it.offset == 0 } == true }
    }

    @Test fun progressBarPreferencePersistsPerBookWithoutChangingThePageOrOtherControls() = withReader(
        ReaderSettings().withEInkMode(true)
    ) { app, ref ->
        compose.onNodeWithText("下一页").performClick()
        val before = snapshot("reader-page")
        val counter = pageCounter()
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("仅应用于这本书").performClick()
        compose.onNodeWithText("界面").performClick()
        compose.onNodeWithText("阅读进度条").performScrollTo().performClick()
        screenshot("reader-progress-preference")
        compose.onNodeWithText("关闭面板").performClick()
        compose.onNodeWithTag("reader-seek-bar").assertDoesNotExist()
        compose.onNodeWithText("下一页").assertIsDisplayed()
        assertEquals(counter, pageCounter())
        assertEquals(before, snapshot("reader-page"))
        runBlocking { app.store.flush() }
        val saved = LocalStore(compose.activity).state.value
        assertTrue(saved.reader.showProgressBar)
        assertFalse(saved.bookSettings.getValue(ref.key).showProgressBar)
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("仅应用于这本书").assertIsDisplayed().performClick()
        compose.onNodeWithText("关闭面板").performClick()
        compose.onNodeWithTag("reader-seek-bar").assertIsDisplayed()
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(showProgressBar = false)) } }
        compose.onNodeWithTag("reader-seek-bar").assertDoesNotExist()
        assertEquals(counter, pageCounter())
        assertEquals(before, snapshot("reader-page"))
    }

    @Test fun chapterEndButtonsFollowTheGlobalPreference() = verifyChapterEndButtons(eInk = false, perBook = false)

    @Test fun chapterEndButtonsFollowThePerBookPreferenceInEInkMode() = verifyChapterEndButtons(eInk = true, perBook = true)

    private fun verifyChapterEndButtons(eInk: Boolean, perBook: Boolean) = withReader(
        ReaderSettings(eInkMode = eInk, paginationMode = "scroll", showPageButtons = true),
        listOf(
            LocalChapter("first", "第一章 林间旅途", listOf("旅人沿着森林小路前行。")),
            LocalChapter("second", "第二章 归来", listOf("星光照亮归途。")),
            LocalChapter("third", "第三章 新的旅程", listOf("新的故事开始了。"))
        )
    ) { app, ref ->
        fun toggleChapterEndButtons() {
            compose.onNodeWithContentDescription("阅读设置").performClick()
            compose.onNodeWithText("翻页").performClick()
            compose.onNodeWithText("章节末尾按钮").performScrollTo().performClick()
            if(eInk) compose.onNodeWithText("关闭面板").performClick()
            else InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            // 系统返回键异步关闭偏好面板，面板内也有同名的「上拉加载下一章」开关。
            compose.waitUntil(5_000) { compose.onAllNodesWithText("关闭面板").fetchSemanticsNodes().isEmpty() }
            scrollToChapterEnd()
        }
        scrollToChapterEnd()
        compose.onNodeWithText("阅读下一章").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        if(perBook) {
            compose.onNodeWithContentDescription("阅读设置").performClick()
            compose.onNodeWithText("仅应用于这本书").assertIsDisplayed().performClick()
            compose.onNodeWithText("关闭面板").performClick()
        }
        toggleChapterEndButtons()
        compose.onNodeWithText("阅读下一章").assertDoesNotExist()
        compose.onNodeWithText("上拉加载下一章").assertExists()
        compose.onNodeWithText("下一屏").assertIsDisplayed()
        runBlocking { app.store.flush() }
        val saved = LocalStore(compose.activity).state.value
        assertFalse((if(perBook) saved.bookSettings.getValue(ref.key) else saved.reader).showScrollPageButtons)
        assertTrue(saved.reader.showPageButtons)
        if(perBook) assertTrue(saved.reader.showScrollPageButtons)

        toggleChapterEndButtons()
        compose.onNodeWithText("阅读下一章").assertIsDisplayed().performClick()
        waitForChapter(app, ref, "second")
        toggleChapterEndButtons()
        compose.onNodeWithText("阅读下一章").assertDoesNotExist()
        val density = compose.activity.resources.displayMetrics.density
        compose.onNodeWithTag("reader-scroll").performTouchInput {
            down(center)
            moveBy(Offset(0f, -100f * density), delayMillis = 200)
            up()
        }
        waitForChapter(app, ref, "third")
        scrollToChapterEnd()
        compose.onNodeWithText("返回目录").assertDoesNotExist()
        toggleChapterEndButtons()
        compose.onNodeWithText("返回目录").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }

    @Test fun automaticPageProgressStaysVisibleWithoutButtonsAndResetsAcrossChapters() = withReader(
        ReaderSettings(paginationMode = "auto", showPageButtons = false, scrollPageTurn = true),
        listOf(
            LocalChapter("first", "第一章 长途", listOf("旅人沿着森林小路前行，寻找远处的小镇。".repeat(100))),
            LocalChapter("second", "第二章 归来", listOf("星光照亮归途，旅人在小镇停下脚步。".repeat(40)))
        )
    ) { app, ref ->
        val firstPageCount = pageNumbers().second
        assertTrue("测试首章应超过一页", firstPageCount > 1)
        assertChapterProgress(1, firstPageCount)
        compose.onNodeWithTag("reader-status-clock").assertIsDisplayed()
        compose.onNodeWithTag("reader-status-chapter-title").assertTextEquals("第一章 长途")
        compose.onNodeWithText("下一页").assertDoesNotExist()
        compose.onNodeWithTag("reader-page").performTouchInput { click(center) }
        assertToolbarHidden()
        assertChapterProgress(1, firstPageCount)
        screenshot("reader-progress-hidden")

        for(expectedPage in 2..firstPageCount) {
            compose.onNodeWithTag("reader-page").performTouchInput {
                swipe(start = Offset(centerX, height * .7f), end = Offset(centerX, height * .3f))
            }
            compose.waitUntil(10_000) { pageNumbers().first == expectedPage }
            assertChapterProgress(expectedPage, firstPageCount)
            assertToolbarHidden()
        }
        compose.onNodeWithTag("reader-chapter-progress").assertTextEquals("本章 100%")
        compose.onNodeWithTag("reader-page").performTouchInput {
            swipe(start = Offset(centerX, height * .7f), end = Offset(centerX, height * .3f))
        }
        waitForChapter(app, ref, "second")
        compose.waitUntil(10_000) { pageNumbers().first == 1 }
        val secondPageCount = pageNumbers().second
        assertTrue("不同长度的章节应重新计算总页数", secondPageCount < firstPageCount)
        assertChapterProgress(1, secondPageCount)
        compose.onNodeWithTag("reader-status-chapter-title").assertTextEquals("第二章 归来")
        assertToolbarHidden()
        compose.onNodeWithText("下一页").assertDoesNotExist()
    }

    @Test fun marginTapClearsSelectionAfterScrollingIntoAnotherChapter() = checkChapterSelectionDismissal(false)

    @Test fun closeButtonClearsSelectionAfterScrollingIntoAnotherChapter() = checkChapterSelectionDismissal(true)

    private fun checkChapterSelectionDismissal(closeButton: Boolean) = withReader(
        ReaderSettings(continuousChapters = true, tapPageTurn = false, indentSize = 0),
        listOf(LocalChapter("first", "出发", listOf("第一章的旅人。")),
            LocalChapter("second", "途中", List(50) { "第${it}处路标。" }))
    ) { app, ref ->
        val list = compose.onNodeWithTag("reader-scroll")
        val callout = compose.onNodeWithTag("reader-annotation-callout")
        fun select(text: String) {
            compose.onNodeWithText(text, substring = true).performTouchInput { longClick(Offset(8.dp.toPx(), centerY)) }
            callout.assertIsDisplayed()
        }
        fun dismiss() {
            if (closeButton) compose.onNodeWithContentDescription("取消选文").performTouchInput { click() }
            else list.performTouchInput { click(Offset(3.dp.toPx(), height * .75f)) }
            callout.assertDoesNotExist()
            compose.onNodeWithTag("reader-top-toolbar").assertDoesNotExist()
        }
        list.performTouchInput { click(center) }
        select("第一章的旅人。")
        dismiss()
        compose.waitUntil(10_000) { list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey]("second|p3") >= 0 }
        list.performScrollToKey("second|p3")
        waitForChapter(app, ref, "second")
        select("第6处路标。")
        dismiss()
        list.performTouchInput { click(center) }
        compose.onNodeWithTag("reader-top-toolbar").assertIsDisplayed()
    }

    @Test fun continuousEpubPreparesNextChapterBeforeLastTwoParagraphsWithoutMovingText() = withReader(
        ReaderSettings(continuousChapters = true, showWideToc = false, indentSize = 0),
        listOf(
            LocalChapter("first", "出发", List(100) { "旅人沿着河岸前进。第${it}段。" },
                LocalReadingContent(inline = (0 until 100).associateWith {
                    listOf(InlineContent(0, 2, InlineKind.Ruby, "たびびと"))
                })),
            LocalChapter("second", "归途", List(80) { "归途第${it}段。" }),
            LocalChapter("third", "终点", listOf("已经到家了。"))
        ), format = "epub"
    ) { app, ref ->
        val list = compose.onNodeWithTag("reader-scroll")
        fun indexOf(key: String) = list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey](key)
        list.performTouchInput { click(center) }
        list.performScrollToKey("first|p30")
        val rows = compose.onAllNodes(hasText("旅人沿着河岸前进", substring = true))
            .fetchSemanticsNodes().count { it.boundsInRoot.height > 0f }
        assertTrue(rows > 0)
        assertEquals(-1, indexOf("second|title"))
        // 统一行高，视口下方还留三段。此时不应等到滑到最后两段才开始读取。
        val top = 100 - rows - 3
        list.performScrollToKey("first|p$top")
        compose.waitUntil(10_000) { indexOf("second|p0") >= 0 }
        assertEquals(-1, indexOf("third|title"))
        compose.onNodeWithText("旅人沿着河岸前进。第${top}段。", substring = true).assertIsDisplayed()
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.let {
            it.chapterId == "first" && it.index == top + 1 && it.offset == 0
        } == true }
        list.performScrollToKey("second|p4")
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.let {
            it.chapterId == "second" && it.index == 5
        } == true }
        compose.onNodeWithTag("reader-status-chapter-title").assertTextEquals("归途")
    }

    @Test fun continuousChaptersShareTheViewportAndRestoreChapterLocalProgress() = withReader(
        ReaderSettings(), listOf(
            LocalChapter("first", "出发", listOf("旅人走出了小镇。")),
            LocalChapter("second", "途中", List(30) { "第${it + 1}段山路。".repeat(16) }),
            LocalChapter("third", "抵达", listOf("旅人抵达了终点。"))
        )
    ) { app, ref ->
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("翻页").performClick()
        compose.onNodeWithText("跨章连续阅读").performScrollTo().performClick()
        compose.onNodeWithText("关闭面板").performClick()
        val list = compose.onNodeWithTag("reader-scroll")
        val nextText = hasText("第1段山路。", substring = true) and hasAnyAncestor(hasTestTag("reader-scroll"))
        compose.waitUntil(10_000) { compose.onAllNodes(nextText).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("旅人走出了小镇。", substring = true).assertIsDisplayed()
        compose.onNode(nextText).assertIsDisplayed()
        compose.onNodeWithText("上拉加载下一章").assertDoesNotExist()
        compose.onNodeWithText("阅读下一章").assertDoesNotExist()
        list.performScrollToIndex(7)
        waitForChapter(app, ref, "second")
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.index == 5 }
        compose.onNodeWithTag("reader-status-chapter-title").assertTextEquals("途中")
        list.performScrollToIndex(0)
        waitForChapter(app, ref, "first")
        list.performScrollToIndex(7)
        waitForChapter(app, ref, "second")
        compose.activityRule.scenario.recreate()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("reader-status-chapter-title").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("reader-status-chapter-title").assertTextEquals("途中")
        compose.onNodeWithText("第5段山路。", substring = true).assertIsDisplayed()
        scrollToChapterEnd()
        compose.waitUntil(10_000) { list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey]("third|p0") >= 0 }
        scrollToChapterEnd()
        waitForChapter(app, ref, "third")
        compose.onNodeWithText("返回目录").assertIsDisplayed()
    }

    @Test fun continuousReadingKeepsTheTopParagraphWhenALongChapterLeavesAndReentersTheWindow() = withReader(
        ReaderSettings(continuousChapters = true), listOf(
            LocalChapter("first", "长章", List(400) { "山路第${it}段。".repeat(8) }),
            LocalChapter("second", "途中", List(40) { "河岸第${it}段。".repeat(8) }),
            LocalChapter("third", "抵达", List(120) { "城中第${it}段。".repeat(8) })
        )
    ) { app, ref ->
        val list = compose.onNodeWithTag("reader-scroll")
        fun indexOf(key: String) = list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey](key)
        fun scrollTo(key: String) {
            compose.waitUntil(10_000) { indexOf(key) >= 0 }
            list.performScrollToKey(key)
        }
        fun assertReadingAt(chapter: String, index: Int, text: String) {
            compose.onNodeWithText(text, substring = true).assertIsDisplayed()
            compose.waitUntil(10_000) {
                app.store.state.value.positions[ref.key]?.let { it.chapterId == chapter && it.index == index } == true
            }
        }

        scrollTo("first|p399")
        scrollTo("second|p39")
        scrollTo("third|p4")
        compose.waitUntil(10_000) { indexOf("first|title") < 0 }
        assertReadingAt("third", 5, "城中第4段。")

        scrollTo("second|p2")
        val paragraph = compose.onNodeWithText("河岸第2段。", substring = true)
        val top = paragraph.fetchSemanticsNode().positionInRoot.y
        list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -40f) }
        compose.waitUntil(10_000) { indexOf("first|title") >= 0 }
        assertReadingAt("second", 2, "河岸第2段。")
        assertEquals(top + 40f, paragraph.fetchSemanticsNode().positionInRoot.y, 1f)
    }

    @Test fun draggingBackAcrossChaptersKeepsFollowingTheFingerWhilePrepending() = withReader(
        ReaderSettings(continuousChapters = true, showWideToc = false), listOf(
            LocalChapter("first", "出发", List(32) { "沿途第${it}段。" }),
            LocalChapter("second", "途中", List(24) { "河岸第${it}段。".repeat(24) }),
            LocalChapter("third", "抵达", List(32) { "城中第${it}段。".repeat(8) })
        )
    ) { app, ref ->
        val list = compose.onNodeWithTag("reader-scroll")
        fun indexOf(key: String) = list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey](key)
        fun scrollTo(key: String) {
            compose.waitUntil(10_000) { indexOf(key) >= 0 }
            list.performScrollToKey(key)
        }
        list.performTouchInput { click(center) }
        scrollTo("first|p31")
        scrollTo("second|p23")
        scrollTo("third|title")
        compose.waitUntil(10_000) { indexOf("first|title") < 0 }
        val heading = compose.onNode(hasText("抵达") and hasAnyAncestor(hasTestTag("reader-scroll")))
        val start = heading.fetchSemanticsNode().positionInRoot.y
        val density = compose.activity.resources.displayMetrics.density
        list.performTouchInput {
            down(Offset(centerX, height * .25f))
            moveBy(Offset(0f, 96.dp.toPx()), 200)
        }
        // 保持按下，触发章节切换、首次测宽以及窗口头部回填。
        compose.waitUntil(10_000) { indexOf("first|title") >= 0 }
        val middle = heading.fetchSemanticsNode().positionInRoot.y
        assertTrue("切章时不能跳到段首", (middle - start) / density in 65f..97f)
        list.performTouchInput { moveBy(Offset(0f, 48.dp.toPx()), 200) }
        assertEquals(middle + 48f * density, heading.fetchSemanticsNode().positionInRoot.y, 2f)
        list.performTouchInput { up() }
        waitForChapter(app, ref, "second")
    }

    @Test fun continuousAutoReadingStopsWhenTheWholeBookFitsOnScreen() = withReader(
        ReaderSettings(continuousChapters = true, autoReadIntervalSeconds = 5), listOf(
            LocalChapter("first", "清晨", listOf("天色微亮。")),
            LocalChapter("second", "日出", listOf("太阳升起。"))
        )
    ) { _, _ ->
        compose.waitUntil(10_000) { compose.onAllNodesWithText("太阳升起。", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("自动阅读").performClick()
        compose.onNodeWithText("开始自动阅读").performScrollTo().performClick()
        compose.onNodeWithTag("reader-auto-reading").assertExists()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("reader-auto-reading").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("太阳升起。", substring = true).assertIsDisplayed()
    }

    @Test fun scrollingChapterPullCanBeDisabledWithoutHidingChapterButtons() = withReader(
        ReaderSettings(),
        listOf(LocalChapter("first", "第一章", listOf("短章正文。")), LocalChapter("second", "第二章", listOf("下一章正文。")))
    ) { app, ref ->
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("仅应用于这本书").performClick()
        compose.onNodeWithText("翻页").performClick()
        compose.onNode(hasText("上拉加载下一章") and isToggleable()).performScrollTo().performClick()
        compose.onNodeWithText("关闭面板").performClick()
        compose.runOnIdle {
            assertTrue(app.store.state.value.reader.pullToNextChapter)
            assertFalse(app.store.state.value.bookSettings.getValue(ref.key).pullToNextChapter)
        }
        scrollToChapterEnd()
        compose.onNodeWithTag("reader-chapter-pull-hint", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("reader-scroll").performTouchInput { swipeUp() }
        assertChapterUnchanged(app, ref, "first")
        compose.onNodeWithText("阅读下一章").assertIsDisplayed().performClick()
        waitForChapter(app, ref, "second")
    }

    @Test fun lastChapterReturnOpensTheBookDetailsContentsInsteadOfTheReaderDrawer() = withReader(
        ReaderSettings(), listOf(LocalChapter("first", "末章测试", listOf("全书完。"))), fromShelfContinue = true
    ) { _, _ ->
        scrollToChapterEnd()
        compose.onNodeWithText("返回目录").assertIsDisplayed().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("本地书籍").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("目录 1").assertIsSelected()
        compose.onNodeWithTag("reader-scroll").assertDoesNotExist()
        compose.onNodeWithText("末章测试").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("本地文件").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("reader-scroll").assertDoesNotExist()
    }

    @Test fun rowPaginationPullLoadsTheNextChapterWithTheSameFooterAndKeepsToolbarsHidden() = withReader(
        ReaderSettings(paginationMode = "row", showPageButtons = false),
        listOf(
            LocalChapter("first", "第一章 短章", listOf("行带短章正文。")),
            LocalChapter("second", "第二章 终章", listOf("故事到这里结束。"))
        )
    ) { app, ref ->
        compose.onNodeWithTag("reader-page").performSemanticsAction(SemanticsActions.OnClick)
        assertToolbarHidden()
        compose.onNodeWithText("本章完").assertIsDisplayed()
        compose.onNodeWithText("上拉加载下一章").assertIsDisplayed()
        compose.onNodeWithText("阅读下一章").assertIsDisplayed()
        val count = pageCounter()
        val density = compose.activity.resources.displayMetrics.density
        val body = compose.onNodeWithTag("reader-page")
        body.performTouchInput { down(center); moveBy(Offset(0f, -100f * density), delayMillis = 200) }
        compose.onNodeWithText("松手加载下一章").assertIsDisplayed()
        compose.onAllNodesWithTag("reader-chapter-pull-hint", useUnmergedTree = true).assertCountEquals(1)
        assertPullHintNearBottom()
        assertEquals(count, pageCounter())
        compose.runOnIdle { assertEquals("first", app.store.state.value.positions[ref.key]?.chapterId) }
        screenshot("reader-row-pull-ready")
        body.performTouchInput { up() }
        waitForChapter(app, ref, "second")
        assertToolbarHidden()
        compose.onNodeWithText("上拉加载下一章").assertDoesNotExist()
        body.performTouchInput { swipeUp() }
        assertChapterUnchanged(app, ref, "second")
    }

    @Test fun continuousScrollingTurnsChapterOnlyAfterReleasingAnExtraPullAtTheEnd() = withReader(
        ReaderSettings(paginationMode = "scroll", showPageButtons = false),
        listOf(
            LocalChapter("first", "第一章 长途", List(30) { "第 ${it + 1} 段，旅人沿着森林小路前行。".repeat(8) }),
            LocalChapter("second", "第二章 归来", listOf("星光照亮归途。")),
            LocalChapter("third", "第三章 新的旅程", listOf("新的故事开始了。"))
        )
    ) { app, ref ->
        compose.onNodeWithTag("reader-scroll").performTouchInput { click(center) }
        assertToolbarHidden()
        scrollToChapterEnd()
        compose.onNodeWithText("阅读下一章").assertIsDisplayed()
        assertChapterUnchanged(app, ref, "first")

        val density = compose.activity.resources.displayMetrics.density
        val pull = 80f * density
        compose.onNodeWithTag("reader-scroll").performTouchInput {
            down(center)
            moveBy(Offset(0f, -pull), delayMillis = 200)
            moveBy(Offset(0f, 48f * density), delayMillis = 200)
            up()
        }
        assertChapterUnchanged(app, ref, "first")
        scrollToChapterEnd()
        val footerTop = compose.onNodeWithText("本章完", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        compose.onNodeWithTag("reader-scroll").performTouchInput {
            down(center)
            moveBy(Offset(0f, -32f * density), delayMillis = 100)
        }
        compose.onNodeWithText("继续上拉加载下一章").assertExists()
        compose.onAllNodesWithTag("reader-chapter-pull-hint", useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithText("上拉加载下一章").assertDoesNotExist()
        compose.onNodeWithTag("reader-next-chapter-pull").assertDoesNotExist()
        compose.runOnIdle { assertEquals("first", app.store.state.value.positions[ref.key]?.chapterId) }
        compose.onNodeWithTag("reader-scroll").performTouchInput { moveBy(Offset(0f, -48f * density), delayMillis = 150) }
        compose.onNodeWithText("松手加载下一章").assertIsDisplayed()
        val pulledFooterTop = compose.onNodeWithText("本章完", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        assertTrue("短距离上拉时正文应跟随手指移动", footerTop - pulledFooterTop > 30f * density)
        assertPullHintNearBottom()
        compose.runOnIdle { assertEquals("达到阈值但未松手不能切章", "first", app.store.state.value.positions[ref.key]?.chapterId) }
        screenshot("reader-pull-ready")
        compose.onNodeWithTag("reader-scroll").performTouchInput { up() }
        waitForChapter(app, ref, "second")
        assertChapterUnchanged(app, ref, "second")
        assertToolbarHidden()
    }

    @Test fun shortChaptersIgnoreShortReverseAndCancelledPullsAndStopAtTheLastChapter() = withReader(
        ReaderSettings(paginationMode = "scroll", showPageButtons = false, tapPageTurn = true),
        listOf(
            LocalChapter("first", "第一章 短章", listOf("短章正文。")),
            LocalChapter("second", "第二章 终章", listOf("故事到这里结束。"))
        )
    ) { app, ref ->
        // 使用菜单语义动作；短章的屏幕中央可能落在“阅读下一章”按钮上。
        compose.onNodeWithTag("reader-scroll").performSemanticsAction(SemanticsActions.OnClick)
        assertToolbarHidden()
        scrollToChapterEnd()
        assertChapterUnchanged(app, ref, "first")
        val density = compose.activity.resources.displayMetrics.density
        val body = compose.onNodeWithTag("reader-scroll")
        body.performTouchInput {
            down(center)
            moveBy(Offset(0f, -48f * density), delayMillis = 300)
            up()
        }
        assertChapterUnchanged(app, ref, "first")
        body.performTouchInput {
            down(center)
            moveBy(Offset(0f, 120f * density), delayMillis = 300)
            up()
        }
        assertChapterUnchanged(app, ref, "first")
        body.performTouchInput {
            down(center)
            moveBy(Offset(0f, -120f * density), delayMillis = 300)
            cancel()
        }
        assertChapterUnchanged(app, ref, "first")
        body.performTouchInput {
            down(center)
            moveBy(Offset(0f, -96f * density), delayMillis = 200)
            moveTo(center, delayMillis = 200)
            up()
        }
        assertChapterUnchanged(app, ref, "first")
        body.performTouchInput {
            down(center)
            moveBy(Offset(0f, -80f * density), delayMillis = 200)
            moveBy(Offset(0f, 40f * density), delayMillis = 200)
            up()
        }
        assertChapterUnchanged(app, ref, "first")
        body.performTouchInput {
            down(center)
            moveBy(Offset(0f, -120f * density), delayMillis = 200)
            down(pointerId = 1, position = center + Offset(40f * density, 0f))
            up(pointerId = 1)
            up()
        }
        assertChapterUnchanged(app, ref, "first")
        body.performTouchInput {
            down(center)
            moveBy(Offset(0f, -120f * density), delayMillis = 300)
            up()
        }
        waitForChapter(app, ref, "second")
        assertToolbarHidden()
        compose.onNodeWithTag("reader-scroll").performTouchInput {
            down(center)
            moveBy(Offset(0f, -120f * density), delayMillis = 300)
            up()
        }
        assertChapterUnchanged(app, ref, "second")
        compose.onNodeWithText("阅读下一章").assertDoesNotExist()
    }

    @Test fun eInkScrollingShowsPullFeedbackAndLoadsOnReleaseWithMotionDisabled() = withReader(
        ReaderSettings().withEInkMode(true).withPaginationMode("scroll").copy(showPageButtons = false),
        listOf(
            LocalChapter("first", "第一章 短章", listOf("短章正文。")),
            LocalChapter("second", "第二章 终章", listOf("故事到这里结束。"))
        )
    ) { app, ref ->
        compose.runOnIdle { app.store.update { it.copy(reducedMotion = true) } }
        compose.onNodeWithText("短章正文。", substring = true).performClick()
        assertToolbarHidden()
        scrollToChapterEnd()
        val density = compose.activity.resources.displayMetrics.density
        val body = compose.onNodeWithTag("reader-scroll")
        val restingTop = compose.onNodeWithText("本章完", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        body.performTouchInput { down(center); moveBy(Offset(0f, -80f * density), delayMillis = 200) }
        compose.onNodeWithText("松手加载下一章").assertIsDisplayed()
        assertPullHintNearBottom()
        assertEquals("电子纸上拉反馈不连续移动正文", restingTop, compose.onNodeWithText("本章完", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top, .5f)
        compose.runOnIdle { assertEquals("first", app.store.state.value.positions[ref.key]?.chapterId) }
        body.performTouchInput { cancel() }
        compose.onNodeWithTag("reader-next-chapter-pull").assertDoesNotExist()
        assertChapterUnchanged(app, ref, "first")
        body.performTouchInput { down(center); moveBy(Offset(0f, -80f * density), delayMillis = 200); up() }
        waitForChapter(app, ref, "second")
    }

    @Test fun pullReturnStopsWhenMotionIsDisabledOrAnotherTouchBegins() = withReader(
        ReaderSettings(paginationMode = "scroll", showPageButtons = false),
        listOf(
            LocalChapter("first", "第一章 短章", listOf("短章正文。")),
            LocalChapter("second", "第二章 终章", listOf("故事到这里结束。"))
        )
    ) { app, ref ->
        compose.onNodeWithText("短章正文。", substring = true).performClick()
        assertToolbarHidden()
        scrollToChapterEnd()
        val density = compose.activity.resources.displayMetrics.density
        val body = compose.onNodeWithTag("reader-scroll")
        for(disableMotion in listOf(true, false)) {
            compose.runOnIdle { app.store.update { it.copy(reducedMotion = false) } }
            compose.waitForIdle()
            val restingTop = compose.onNodeWithText("本章完", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
            compose.mainClock.autoAdvance = false
            try {
                body.performTouchInput { down(center); moveBy(Offset(0f, -80f * density), delayMillis = 200) }
                compose.mainClock.advanceTimeBy(64)
                body.performTouchInput { cancel() }
                compose.mainClock.advanceTimeBy(64)
                val returningTop = compose.onNodeWithText("本章完", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
                assertTrue("应在回弹尚未完成时改变交互状态", restingTop - returningTop > density)
                if(disableMotion) compose.runOnIdle { app.store.update { it.copy(reducedMotion = true) } }
                else body.performTouchInput { down(center) }
                compose.mainClock.advanceTimeBy(32)
                compose.onNodeWithTag("reader-next-chapter-pull").assertDoesNotExist()
                assertEquals("关闭动画或再次按下应立即结束旧回弹", restingTop,
                    compose.onNodeWithText("本章完", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top, .5f)
                if(!disableMotion) body.performTouchInput { cancel() }
                compose.mainClock.advanceTimeBy(300)
                assertEquals(restingTop, compose.onNodeWithText("本章完", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top, .5f)
            } finally { compose.mainClock.autoAdvance = true }
        }
        assertChapterUnchanged(app, ref, "first")
    }

    private fun verifyChapterNavigation(settings: ReaderSettings) = withReader(settings.copy(showPageButtons = settings.staticPagination), listOf(
        LocalChapter("first", "第一章 林间旅途", listOf("旅人沿着森林小路前行，寻找远处的小镇。".repeat(60))),
        LocalChapter("second", "第二章 归来", listOf("星光照亮归途。")),
        LocalChapter("third", "第三章 新的旅程", listOf("新的故事开始了。"))
    )) { app, ref ->
        val bodyTag = if(settings.staticPagination) "reader-page" else "reader-scroll"
        compose.onNodeWithContentDescription("阅读设置").assertIsDisplayed()
        compose.onNodeWithTag(bodyTag).performTouchInput { click(center) }
        assertToolbarHidden()

        if(settings.staticPagination) {
            val pageCount = pageCounter().substringAfter('/').trim().toInt()
            repeat(pageCount) { compose.onNodeWithText("下一页").performClick() }
        } else {
            compose.onNodeWithTag(bodyTag).performScrollToNode(hasText("阅读下一章"))
            compose.onNodeWithText("阅读下一章").performClick()
        }
        waitForChapter(app, ref, "second")
        assertToolbarHidden()

        if(settings.staticPagination) {
            compose.onNodeWithText("上一页").performClick()
            waitForChapter(app, ref, "first")
            assertToolbarHidden()
            val pages = pageCounter().split('/').map { it.trim().toInt() }
            assertEquals("向前跨章应落在上一章末页", pages[1], pages[0])
            compose.onNodeWithText("下一页").performClick()
            waitForChapter(app, ref, "second")
            assertToolbarHidden()
        }

        // 仍可显式打开工具栏，章节按钮也应保留这一可见状态。
        if(settings.staticPagination) compose.onNodeWithTag(bodyTag).performTouchInput { click(center) }
        else compose.onNodeWithText("星光照亮归途。", substring = true).performClick()
        compose.onNodeWithContentDescription("阅读设置").assertIsDisplayed()
        compose.onNodeWithContentDescription("上一章").performClick()
        waitForChapter(app, ref, "first")
        compose.onNodeWithContentDescription("阅读设置").assertIsDisplayed()
        compose.onNodeWithContentDescription("下一章").performClick()
        waitForChapter(app, ref, "second")
        compose.onNodeWithContentDescription("阅读设置").assertIsDisplayed()
        compose.onNodeWithText("目录", substring = true).performClick()
        compose.onNodeWithText("第三章 新的旅程").performClick()
        waitForChapter(app, ref, "third")
        compose.onNodeWithContentDescription("阅读设置").assertIsDisplayed()
    }

    private fun assertToolbarHidden() {
        compose.waitForIdle()
        compose.onNodeWithTag("reader-top-toolbar").assertDoesNotExist()
        compose.onNodeWithContentDescription("阅读设置").assertDoesNotExist()
        compose.onNodeWithContentDescription("下一章").assertDoesNotExist()
    }

    private fun waitForChapter(app: NoveliaApplication, ref: BookRef, chapterId: String) {
        compose.waitUntil(15_000) { app.store.state.value.positions[ref.key]?.chapterId == chapterId }
        compose.waitForIdle()
    }

    private fun assertChapterUnchanged(app: NoveliaApplication, ref: BookRef, chapterId: String) {
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(chapterId, app.store.state.value.positions[ref.key]?.chapterId) }
    }

    private fun assertPullHintNearBottom() {
        val hint = compose.onNodeWithTag("reader-chapter-pull-hint", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val bottom = compose.onNodeWithTag("reader-reading-status-bar").fetchSemanticsNode().boundsInRoot.top
        val distance = (bottom - hint.center.y) / compose.activity.resources.displayMetrics.density
        assertTrue("横条应在下一章按钮下方", hint.top > compose.onNodeWithText("阅读下一章").fetchSemanticsNode().boundsInRoot.bottom)
        assertTrue("横条中心距正文底边 ${distance}dp", distance in 32f..112f)
    }

    private fun scrollToChapterEnd() {
        compose.onNodeWithTag("reader-scroll").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        compose.waitForIdle()
    }

    private fun pageNumbers(): Pair<Int, Int> = pageCounter().split('/').map { it.trim().toInt() }.let { it[0] to it[1] }

    private fun assertChapterProgress(page: Int, total: Int) {
        compose.onNodeWithTag("reader-page-counter").assertIsDisplayed().assertTextEquals("$page / $total")
        compose.onNodeWithTag("reader-chapter-progress").assertIsDisplayed().assertTextEquals("本章 ${page * 100 / total}%")
    }

    private fun verifyOverlay(mode: String) = withReader(ReaderSettings(paginationMode = mode, showPageButtons = true)) { app, ref ->
        val bodyTag = if(mode == "auto") "reader-page" else "reader-scroll"
        val next = if(mode == "auto") "下一页" else "下一屏"
        // 同时验证章首和长段落内部的位置。
        repeat(2) { page ->
            if(page > 0) {
                compose.onNodeWithText(next).performClick()
                compose.waitUntil(10_000) { app.store.state.value.positions.getValue(ref.key).let { it.index > 0 && (mode == "scroll" || it.textOffset > 0) } }
            }
            val before = snapshot(bodyTag)
            val counter = if(mode == "auto") pageCounter() else null
            val anchor = app.store.state.value.positions.getValue(ref.key)
            for(reduced in listOf(false, true)) {
                compose.runOnIdle { app.store.update { it.copy(reducedMotion = reduced) } }
                repeat(2) {
                    compose.mainClock.autoAdvance = false
                    try {
                        compose.onNodeWithTag(bodyTag).performTouchInput { click(center) }
                        compose.mainClock.advanceTimeBy(96)
                        assertEquals("正文在工具栏动画途中不得移动或重新分页", before, snapshot(bodyTag))
                        compose.mainClock.advanceTimeBy(400)
                    } finally { compose.mainClock.autoAdvance = true }
                    assertEquals(before, snapshot(bodyTag))
                    if(counter != null) assertEquals(counter, pageCounter())
                    assertAnchorEquals(anchor, app.store.state.value.positions.getValue(ref.key))
                    if(it == 0) compose.onNodeWithContentDescription("阅读设置").assertDoesNotExist()
                    else compose.onNodeWithContentDescription("阅读设置").assertIsDisplayed()
                }
            }
            for(transparency in listOf(0f, .6f, 1f)) {
                compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(toolbarTransparency = transparency)) } }
                assertEquals(before, snapshot(bodyTag))
                if(counter != null) assertEquals(counter, pageCounter())
            }
            compose.onNodeWithContentDescription("搜索本章").performClick()
            compose.onNodeWithText("搜索本章段落").assertIsDisplayed()
            assertEquals("展开搜索栏不得压缩正文", before, snapshot(bodyTag))
            // 单独验证文本变化。点击并唤起系统输入法还会改变导航栏高度，使两次测量的可用视口不同。
            val field = compose.onNodeWithText("搜索本章段落")
            field.performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("测试$page")) }
            field.assertTextContains("测试$page")
            assertEquals("搜索输入不得改变正文布局", before, snapshot(bodyTag))
            compose.onNodeWithContentDescription("搜索本章").performClick()
            compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(toolbarTransparency = ReaderSettings().toolbarTransparency)) } }
            assertEquals(before, snapshot(bodyTag))
            assertAnchorEquals(anchor, app.store.state.value.positions.getValue(ref.key))
        }
        screenshot("toolbar-overlay-$mode")
        // 常驻翻页按钮会预留正文高度。单独验证关闭按钮释放空间，避免将重新分页误判为搜索浮层挤压正文。
        val previousBottom = snapshot(bodyTag).maxOf { it.second.bottom }
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(showPageButtons = false)) } }
        compose.onNodeWithText(next).assertDoesNotExist()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("正在分页…").fetchSemanticsNodes().isEmpty() &&
            snapshot(bodyTag).maxOf { it.second.bottom } > previousBottom }
    }

    @Test fun readerRecordsDefaultChangesButNotBookOverridesInRecentSettings() =
        withReader(ReaderSettings()) { app, ref ->
            val previous = RecentSettings(app).items
            try {
                compose.onNodeWithContentDescription("阅读设置").performClick()
                compose.onNodeWithTag("reader-font-size").performScrollTo()
                    .performSemanticsAction(SemanticsActions.SetProgress) { it(21f) }
                compose.waitForIdle()
                val global = RecentSettings(app).items
                assertEquals("font-size", global.first().key)
                compose.onNodeWithText("仅应用于这本书").performClick()
                compose.onNodeWithText("界面").performClick()
                compose.onNodeWithTag("reader-toolbar-transparency").performScrollTo()
                    .performSemanticsAction(SemanticsActions.SetProgress) { it(.4f) }
                compose.waitForIdle()
                assertEquals(.4f, app.store.state.value.bookSettings.getValue(ref.key).toolbarTransparency, .001f)
                assertEquals(global, RecentSettings(app).items)
            } finally {
                val history = RecentSettings(app)
                history.clear()
                previous.asReversed().forEach { history.record(it.key) }
            }
        }

    @Test fun transparencySliderPersistsPerBookWithoutChangingGlobalDefaultsOrPage() =
        withReader(ReaderSettings().withEInkMode(true)) { app, ref ->
            compose.onNodeWithText("下一页").performClick()
            compose.waitUntil(10_000) { (app.store.state.value.positions[ref.key]?.textOffset ?: 0) > 0 }
            val before = snapshot("reader-page")
            val counter = pageCounter()
            compose.onNodeWithContentDescription("阅读设置").performClick()
            compose.onNodeWithText("仅应用于这本书").performClick()
            compose.onNodeWithText("界面").performClick()
            val slider = compose.onNodeWithTag("reader-toolbar-transparency")
            slider.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(.6f) }
            compose.onNodeWithText("工具栏透明度 60%").assertIsDisplayed()
            screenshot("toolbar-transparency-preference")
            compose.onNodeWithText("关闭面板").performClick()
            assertEquals(before, snapshot("reader-page"))
            assertEquals(counter, pageCounter())
            compose.runOnIdle {
                assertEquals(0f, app.store.state.value.reader.toolbarTransparency, 0f)
                assertEquals(.6f, app.store.state.value.bookSettings.getValue(ref.key).toolbarTransparency, .001f)
            }
            runBlocking { app.store.flush() }
            val persisted = LocalStore(compose.activity).state.value
            assertEquals(.6f, persisted.bookSettings.getValue(ref.key).toolbarTransparency, .001f)
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("工具栏覆盖测试").performClick()
            // 页码控件在排版完成前已经挂载，此时内容仍为“正在分页…”。
            compose.waitUntil(15_000) {
                compose.onAllNodes(hasTestTag("reader-page-counter") and hasText(counter)).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(before, snapshot("reader-page"))
            assertEquals(counter, pageCounter())
            compose.onNodeWithContentDescription("阅读设置").performClick()
            compose.onNodeWithText("界面").performClick()
            compose.onNodeWithTag("reader-toolbar-transparency").performScrollTo()
                .assertRangeInfoEquals(androidx.compose.ui.semantics.ProgressBarRangeInfo(.6f, 0f..1f))
            compose.onNodeWithText("仅应用于这本书").assertIsDisplayed().performClick()
            compose.onNodeWithTag("reader-toolbar-transparency").performScrollTo()
                .assertRangeInfoEquals(androidx.compose.ui.semantics.ProgressBarRangeInfo(0f, 0f..1f))
            compose.onNodeWithText("关闭面板").performClick()
        }

    @Test fun tapZoneOverlayPersistsPerBookAndTutorialUsesSavedGeometryWithoutMovingText() =
        verifyTapZoneOverlay(ReaderSettings(paginationMode = "auto", tapPageTurn = true, showPageButtons = true))

    @Test fun eInkTapZoneOverlayHidesReadingControlsWithoutMovingText() =
        verifyTapZoneOverlay(ReaderSettings(tapPageTurn = true).withEInkMode(true))

    private fun assertReadingControlsAbsent() {
        listOf("reader-top-toolbar", "reader-bottom-toolbar", "reader-seek-bar", "reader-reading-status-bar")
            .forEach { compose.onNodeWithTag(it, useUnmergedTree = true).assertDoesNotExist() }
        compose.onNodeWithContentDescription("阅读设置").assertDoesNotExist()
    }

    private fun verifyTapZoneOverlay(settings: ReaderSettings) =
        withReader(settings) { app, ref ->
            compose.onNodeWithText("下一页").performClick()
            compose.waitUntil(10_000) { (app.store.state.value.positions[ref.key]?.textOffset ?: 0) > 0 }
            val before = snapshot("reader-page")
            val anchor = app.store.state.value.positions.getValue(ref.key)
            val counter = pageCounter()
            val defaultMap = app.store.state.value.reader.tapZoneMap
            compose.onNodeWithContentDescription("阅读设置").performClick()
            compose.onNodeWithText("仅应用于这本书").performClick()
            compose.onNodeWithText("翻页").performClick()
            compose.onNodeWithTag("tap-zone-open-editor").performScrollTo().performClick()
            compose.onNodeWithTag("tap-zone-editor").assertIsDisplayed()
            assertReadingControlsAbsent()
            compose.onNodeWithTag("tap-zone-column-1").performSemanticsAction(SemanticsActions.SetProgress) { it(.2f) }
            compose.onNodeWithTag("tap-zone-region-4").performClick()
            compose.onNodeWithTag("tap-zone-option-Navigate").performClick()
            screenshot("pr2-zones-reader-overlay")
            compose.onNodeWithTag("tap-zone-save").performClick()
            assertEquals(before, snapshot("reader-page"))
            assertEquals(counter, pageCounter())
            assertAnchorEquals(anchor, app.store.state.value.positions.getValue(ref.key))
            runBlocking { app.store.flush() }
            val persisted = LocalStore(compose.activity).state.value
            assertEquals(defaultMap, persisted.reader.tapZoneMap)
            val map = persisted.bookSettings.getValue(ref.key).resolvedTapZoneMap
            assertEquals(.2f, map.columnEdges[1], .001f)
            assertEquals(ReaderTapAction.Navigate, map.singleAt(1, 1))
            compose.onNodeWithContentDescription("阅读设置").performClick()
            compose.onNodeWithText("翻页").performClick()
            compose.onNodeWithText("查看点击分区教程").performScrollTo().performClick()
            compose.onNodeWithTag("tap-zone-region-4").assertTextContains("目录")
            assertReadingControlsAbsent()
            screenshot("pr2-zones-reader-tutorial")
            compose.onNodeWithText("开始阅读").performClick()
            assertEquals(before, snapshot("reader-page"))
            compose.onNodeWithTag("reader-page").performTouchInput { click(center) }
            compose.onNodeWithTag("reader-toc-pane").assertIsDisplayed()
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithContentDescription("阅读设置").performClick()
            compose.onNodeWithText("翻页").performClick()
            compose.onNodeWithTag("tap-zone-open-editor").performScrollTo().performClick()
            compose.onNodeWithTag("tap-zone-column-1").performSemanticsAction(SemanticsActions.SetProgress) { it(.3f) }
            compose.onNodeWithText("取消").performClick()
            assertEquals(map, app.store.state.value.bookSettings.getValue(ref.key).resolvedTapZoneMap)
        }

    @Test fun scrollingTapZoneEditorHidesPageButtonsAndRestoresControlsOnCancel() =
        withReader(ReaderSettings(tapPageTurn = true, showPageButtons = true, showScrollPageButtons = true)) { app, ref ->
            val before = snapshot("reader-scroll")
            val position = app.store.state.value.positions.getValue(ref.key)
            compose.onNodeWithText("下一屏").assertIsDisplayed()
            compose.onNodeWithContentDescription("阅读设置").performClick()
            compose.onNodeWithText("翻页").performClick()
            compose.onNodeWithTag("tap-zone-open-editor").performScrollTo().performClick()
            compose.onNodeWithTag("tap-zone-editor").assertIsDisplayed()
            assertReadingControlsAbsent()
            compose.onNodeWithContentDescription("隐藏配置控件以编辑边缘区域").performClick()
            assertReadingControlsAbsent()
            compose.onNodeWithText("显示配置控件").performClick()
            compose.onNodeWithText("取消").performClick()
            compose.onNodeWithText("下一屏").assertIsDisplayed()
            compose.onNodeWithTag("reader-seek-bar").assertIsDisplayed()
            assertEquals(before, snapshot("reader-scroll"))
            assertAnchorEquals(position, app.store.state.value.positions.getValue(ref.key))
        }

    private fun withReader(settings: ReaderSettings, chapters: List<LocalChapter> = listOf(
        LocalChapter("first", "第一章 林间旅途", List(6) { paragraph ->
            (1..80).joinToString("") { "第${paragraph + 1}段第${it}句，旅人沿着森林小路前行，寻找远处的小镇。" }
        })
    ), tapTutorialSeen: Boolean = true, fromShelfContinue: Boolean = false, format: String = "txt", block: (NoveliaApplication, BookRef) -> Unit) {
        compose.waitUntil(15_000) { compose.onAllNodesWithText("本地文件").fetchSemanticsNodes().isNotEmpty() }
        val app = compose.activity.application as NoveliaApplication
        val previous = app.store.state.value
        val ref = BookRef("local", "toolbar-overlay-regression")
        try {
            compose.runOnIdle {
                app.store.update { it.copy(reader = settings, reducedMotion = false, bookSettings = it.bookSettings - ref.key,
                    positions = if(fromShelfContinue) mapOf(ref.key to Position("first")) else it.positions - ref.key,
                    historyPaused = false, readerTapTutorialSeen = tapTutorialSeen) }
                app.store.saveDocument(LocalDocument(ref.id, "工具栏覆盖测试", format, chapters))
                app.store.saveBook(BookCard(ref, "工具栏覆盖测试"))
            }
            if (fromShelfContinue) {
                compose.onNodeWithText("我的书架").performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithTag("shelf-continue-reading").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("shelf-continue-reading").performClick()
            } else {
                compose.onNodeWithText("本地文件").performClick()
                compose.onNodeWithText("工具栏覆盖测试").performClick()
            }
            compose.waitUntil(15_000) { app.store.state.value.positions[ref.key]?.chapterId == "first" }
            if (fromShelfContinue) compose.waitUntil(10_000) { compose.onAllNodesWithTag("reader-scroll").fetchSemanticsNodes().isNotEmpty() }
            compose.waitForIdle()
            block(app, ref)
        } finally {
            compose.mainClock.autoAdvance = true
            // 空闲等待失败时仍需恢复夹具，不能再次等待空闲而覆盖最初的异常。
            InstrumentationRegistry.getInstrumentation().runOnMainSync { app.store.update { previous } }
        }
    }

    private fun snapshot(tag: String): List<Pair<String, Rect>> {
        compose.waitForIdle()
        val matching = compose.onAllNodes(hasAnyAncestor(hasTestTag(tag)) and
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        // LazyColumn 也会暴露已缓存但未放置的项，只比较屏幕上实际可见的文本。
        val nodes = matching.fetchSemanticsNodes().filterIndexed { index, _ -> matching[index].isDisplayed() }
        assertTrue("正文应已加载", nodes.isNotEmpty())
        return nodes.map { it.config[SemanticsProperties.Text].joinToString { text -> text.text } to it.boundsInRoot }
    }

    private fun pageCounter() = compose.onNodeWithTag("reader-page-counter").fetchSemanticsNode().config[SemanticsProperties.Text].single().text

    private fun assertAnchorEquals(expected: Position, actual: Position) {
        assertEquals(expected.chapterId, actual.chapterId)
        assertEquals(expected.index, actual.index)
        assertEquals(expected.offset, actual.offset)
        assertEquals(expected.textOffset, actual.textOffset)
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File(instrumentation.targetContext.getExternalFilesDir("screenshots"), "$name.png")
        instrumentation.uiAutomation.takeScreenshot().let { bitmap ->
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
}
