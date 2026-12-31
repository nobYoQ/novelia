package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.library.localGlossary
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.data.model.ReferenceQuote
import cc.novelia.app.data.model.ReaderReference
import cc.novelia.app.data.model.ReferenceKind
import cc.novelia.app.data.model.updateReference
import cc.novelia.app.data.library.GlossaryDraft
import cc.novelia.app.data.library.saveLocalGlossary
import cc.novelia.app.data.model.EpubLinkTarget
import cc.novelia.app.data.model.EpubNavigationEntry
import cc.novelia.app.data.model.LocalChapter
import cc.novelia.app.data.model.LocalDocument
import cc.novelia.app.data.model.LocalReadingContent
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.toReaderChapter
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.referenceai.ReferenceAiClient
import cc.novelia.app.data.referenceai.ReferenceAiConfig
import cc.novelia.app.data.referenceai.ReferenceAiStore
import cc.novelia.app.reader.BookSearchBoundary
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.ReferenceTimeline
import cc.novelia.app.reader.ReferenceWindow
import cc.novelia.app.reader.TextPart
import cc.novelia.app.reader.ReadAloudService
import cc.novelia.app.reader.SpeechPlayback
import cc.novelia.app.reader.speechSegments
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.book.BookScreen
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.reader.ReaderScreen
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReaderAdaptiveUiTest {
    private fun chooseParagraphTool(label: String) {
        compose.onNodeWithText("更多").performClick()
        compose.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    @Test fun horizontalDualPageUsesTheFullReadingAreaAndTheDirectoryStillOpens() = withReader(1024.dp) { app, ref, resize ->
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.withPaginationMode("auto").copy(horizontalDualPage = true), readerTapTutorialSeen = true) } }
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("reader-dual-page", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("reader-hide-wide-toc").assertDoesNotExist()
        compose.onNodeWithText("目录", substring = true).performClick()
        compose.onNodeWithTag("reader-toc-chapter-first").assertIsDisplayed()
        compose.onNodeWithText("关闭面板").performClick()
        compose.onNodeWithTag("reader-page").performTouchInput { swipeLeft() }
        compose.waitUntil(10_000) { (app.store.state.value.positions[ref.key]?.textOffset ?: 0) > 0 }
        compose.waitForIdle()
        saveTestScreenshot("reader-dual-page-flow.png")
        val anchor = app.store.state.value.positions[ref.key]!!.textOffset
        compose.runOnIdle { resize(660.dp) }
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("reader-single-page", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle { assertEquals(anchor, app.store.state.value.positions[ref.key]!!.textOffset) }
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(dualPageMinWidthDp = 600)) } }
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("reader-dual-page", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle { assertEquals(anchor, app.store.state.value.positions[ref.key]!!.textOffset) }
    }

    @Test fun speechFollowsAutoPagesWithOptionsOpenAndWhilePaused() = withReader(390.dp) { app, ref, _ ->
        val oldPlayback = ReadAloudService.playback.value
        val oldStatus = ReadAloudService.status.value
        try {
            compose.runOnIdle { app.store.update { it.copy(reader = it.reader.withPaginationMode("auto"), readerTapTutorialSeen = true) } }
            compose.waitUntil(15_000) { compose.onAllNodesWithText("正在分页…").fetchSemanticsNodes().isEmpty() && compose.onAllNodesWithTag("reader-page").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("reader-page").performTouchInput { click(center) }
            val settings = app.store.state.value.reader
            val queue = speechSegments(app.store.documentChapter(ref.id, "first").toReaderChapter(), settings)
            fun playback(index: Int, playing: Boolean = true) = SpeechPlayback("ui-test", ref.key, "first", queue[index], index, queue.size, playing)
            compose.runOnIdle { ReadAloudService.playback.value = playback(0); ReadAloudService.status.value = "正在朗读：第一章 林间" }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("reader-speech-dock").fetchSemanticsNodes().isNotEmpty() }
            compose.waitForIdle()
            val dock = compose.onNodeWithTag("reader-speech-dock").getUnclippedBoundsInRoot()
            val status = compose.onNodeWithTag("reader-reading-status-bar").getUnclippedBoundsInRoot()
            assertTrue("朗读控制必须在阅读信息底栏上方", dock.bottom <= status.top)
            compose.onNodeWithContentDescription("朗读选项").performTouchInput { click() }
            compose.runOnIdle { assertTrue("点开朗读选项不能关闭跟随", ReadAloudService.playback.value!!.following) }
            val fifth = queue.indexOfFirst { it.paragraph == 4 }
            compose.runOnIdle { ReadAloudService.playback.value = playback(fifth) }
            compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.sourceParagraph in 3..4 }
            compose.onNodeWithText("关闭面板").performClick()
            compose.onNodeWithTag("reader-speech-panel").assertDoesNotExist()
            val ninth = queue.indexOfFirst { it.paragraph == 8 }
            compose.runOnIdle { ReadAloudService.playback.value = playback(ninth, playing = false) }
            compose.waitUntil(10_000) {
                app.store.state.value.positions[ref.key]?.sourceParagraph in 7..8 &&
                    compose.onAllNodes(hasText("第9段", substring = true) and hasAnyAncestor(hasTestTag("reader-page"))).fetchSemanticsNodes().isNotEmpty()
            }
            compose.waitForIdle()
            val sentence = compose.onAllNodes(hasText("第9段", substring = true) and hasAnyAncestor(hasTestTag("reader-page"))).onFirst().getUnclippedBoundsInRoot()
            assertTrue("朗读控制不能遮住当前句", sentence.bottom <= compose.onNodeWithTag("reader-speech-dock").getUnclippedBoundsInRoot().top)
            saveTestScreenshot("speech-reader-auto-page.png")
            // 连续听书进入下一章时，新的 reader 也要承接同一会话和正文来源。
            val nextQueue = speechSegments(app.store.documentChapter(ref.id, "second").toReaderChapter(), settings)
            compose.runOnIdle { ReadAloudService.playback.value = SpeechPlayback("ui-test", ref.key, "second", nextQueue.first(), 0, nextQueue.size, true) }
            compose.waitUntil(15_000) { app.store.state.value.positions[ref.key]?.chapterId == "second" }
            compose.onNodeWithTag("reader-speech-dock").assertIsDisplayed()
        } finally {
            compose.runOnIdle { ReadAloudService.playback.value = oldPlayback; ReadAloudService.status.value = oldStatus }
        }
    }

    @Test fun touchingBodyPausesSpeechFollowButOpeningOptionsDoesNot() = withReader(390.dp) { app, ref, _ ->
        val oldPlayback = ReadAloudService.playback.value
        val oldStatus = ReadAloudService.status.value
        try {
            val queue = speechSegments(app.store.documentChapter(ref.id, "first").toReaderChapter(), app.store.state.value.reader)
            compose.runOnIdle { ReadAloudService.playback.value = SpeechPlayback("ui-test", ref.key, "first", queue.first(), 0, queue.size, true) }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("reader-speech-dock").fetchSemanticsNodes().isNotEmpty() }
            compose.waitForIdle()
            val dock = compose.onNodeWithTag("reader-speech-dock").getUnclippedBoundsInRoot()
            val preferences = compose.onNodeWithContentDescription("阅读设置").getUnclippedBoundsInRoot()
            assertTrue("展开工具栏时，朗读控制也必须在底部操作区上方", dock.bottom <= preferences.top)
            saveTestScreenshot("speech-reader-toolbar-open.png")
            compose.onNodeWithContentDescription("朗读选项").performTouchInput { click() }
            compose.runOnIdle { assertTrue(ReadAloudService.playback.value!!.following) }
            compose.onNodeWithText("关闭面板").performClick()
            compose.onNodeWithTag("reader-scroll").performTouchInput { click(center) }
            compose.runOnIdle { assertFalse(ReadAloudService.playback.value!!.following) }
            compose.onNodeWithText("恢复跟随").performTouchInput { click() }
            compose.runOnIdle { assertTrue(ReadAloudService.playback.value!!.following) }
            saveTestScreenshot("speech-reader-scroll.png")
        } finally {
            compose.runOnIdle { ReadAloudService.playback.value = oldPlayback; ReadAloudService.status.value = oldStatus }
        }
    }

    @Test fun configurableFooterKeepsDefaultSettingsAndWorksInBothReadingModes() = withReader(390.dp) { app, ref, _ ->
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("仅应用于这本书").performClick()
        compose.onNodeWithText("翻页").performClick()
        compose.onNodeWithText("底栏内容与顺序").performScrollTo().performClick()
        compose.onNodeWithTag("reader-status-option-battery").performScrollTo().performClick()
        compose.onNodeWithTag("reader-status-option-time").performScrollTo().performClick()
        compose.onNodeWithText("关闭面板").performClick()
        compose.onNodeWithTag("reader-status-clock").assertDoesNotExist()
        compose.onNodeWithTag("reader-status-battery").assertIsDisplayed()
        compose.runOnIdle {
            val library = app.store.state.value
            assertFalse("battery" in library.reader.readingStatusItems)
            assertTrue("battery" in library.bookSettings.getValue(ref.key).readingStatusItems)
            app.store.update { it.copy(bookSettings = it.bookSettings + (ref.key to it.bookSettings.getValue(ref.key).copy(paginationMode = "auto"))) }
        }
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("reader-page-counter").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("reader-status-battery").assertIsDisplayed()
        compose.onNodeWithTag("reader-status-clock").assertDoesNotExist()
    }
    @Test fun readingTimePausesForPreferencesAndRespectsPausedHistory() = withReader(390.dp) { app, _, _ ->
        compose.runOnIdle { app.store.update { it.copy(readingStatistics = cc.novelia.app.data.model.ReadingStatistics(revision = it.readingStatistics.revision + 1)) } }
        compose.waitForIdle()
        android.os.SystemClock.sleep(1_100)
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.waitForIdle()
        val first = app.store.state.value.readingStatistics.totalMillis
        assertTrue("前台正文应该累计时长", first >= 1_000)
        android.os.SystemClock.sleep(1_100)
        compose.runOnIdle { assertEquals(first, app.store.state.value.readingStatistics.totalMillis) }
        compose.onNodeWithText("关闭面板").performClick()
        compose.waitForIdle()
        android.os.SystemClock.sleep(1_100)
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.waitForIdle()
        val second = app.store.state.value.readingStatistics.totalMillis
        assertTrue(second > first)
        compose.runOnIdle { app.store.update { it.copy(historyPaused = true) } }
        compose.onNodeWithText("关闭面板").performClick()
        compose.waitForIdle()
        android.os.SystemClock.sleep(1_100)
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.runOnIdle { assertEquals(second, app.store.state.value.readingStatistics.totalMillis) }
    }
    @get:Rule val compose = createComposeRule()

    @Test fun perBookReplacementsApplyToScrollAndPagesWithoutChangingDefaults() = withReader(390.dp) { app, ref, _ ->
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("更多").performClick()
        compose.onNodeWithText("本书文字替换", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("添加规则").performClick()
        compose.onNodeWithTag("reader-replacement-source").performTextInput("森林小路")
        compose.onNodeWithTag("reader-replacement-target").performTextInput("石板街道")
        compose.onNodeWithText("保存到本书").performClick()
        compose.onNodeWithText("添加规则").assertIsDisplayed()
        compose.onNodeWithText("关闭面板").performClick()
        compose.onNodeWithTag("reader-replacements-panel").assertDoesNotExist()
        compose.onNodeWithText("关闭面板").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("石板街道", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle {
            assertTrue(app.store.state.value.reader.textReplacements.isEmpty())
            app.store.update { it.copy(bookSettings = it.bookSettings + (ref.key to it.bookSettings.getValue(ref.key).withPaginationMode("auto"))) }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("reader-page").fetchSemanticsNodes().isNotEmpty() &&
            compose.onAllNodes(hasText("石板街道", substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun automaticScrollingAdvancesAndTouchPausesIt() = withReader(390.dp) { app, _, _ ->
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(autoReadSpeed = 80f)) } }
        val before = scrollPosition()
        startAutomaticReading()
        compose.waitUntil(5_000) { scrollPosition() > before + .05f }
        compose.onNodeWithTag("reader-scroll").performTouchInput { click(center) }
        compose.onNodeWithTag("reader-auto-reading").assertDoesNotExist()
        val stopped = scrollPosition()
        Thread.sleep(250)
        assertEquals(stopped, scrollPosition(), .001f)
        assertEquals(80f, app.store.state.value.reader.autoReadSpeed)
    }

    @Test fun automaticPagesWaitThenAdvanceAndCanBePaused() = withReader(390.dp) { app, ref, _ ->
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.withPaginationMode("auto").copy(autoReadIntervalSeconds = 5)) } }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("正在分页…").fetchSemanticsNodes().isEmpty() }
        val before = app.store.state.value.positions.getValue(ref.key)
        startAutomaticReading()
        compose.runOnIdle { assertEquals(before.textOffset, app.store.state.value.positions.getValue(ref.key).textOffset) }
        compose.waitUntil(9_000) { app.store.state.value.positions[ref.key]?.textOffset != before.textOffset }
        compose.onNodeWithTag("reader-page").performTouchInput { click(center) }
        compose.onNodeWithTag("reader-auto-reading").assertDoesNotExist()
    }

    @Test fun automaticReadingContinuesIntoTheNextChapter() = withReader(390.dp, initialChapter = "second") { app, ref, _ ->
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(autoReadIntervalSeconds = 5)) } }
        startAutomaticReading()
        compose.waitUntil(12_000) { app.store.state.value.positions[ref.key]?.chapterId == "extra-3" }
        compose.onNodeWithTag("reader-auto-reading").assertExists().performClick()
        compose.onNodeWithTag("reader-auto-reading").assertDoesNotExist()
    }

    @Test fun automaticContinuationFailureKeepsTheChapterAndRetryStaysPaused() = withReader(390.dp, initialChapter = "second") { app, ref, _ ->
        val index = app.store.documentIndex(ref.id)
        val file = File(app.store.documentsDir, "${ref.id}-chapters/${index.chapterFiles.getValue("extra-3")}.json")
        val original = file.readBytes()
        try {
            file.writeText("interrupted test fixture", Charsets.UTF_8)
            compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(autoReadIntervalSeconds = 5)) } }
            startAutomaticReading()
            compose.waitUntil(12_000) { compose.onAllNodesWithText("章节加载失败，仍在当前章").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("reader-auto-reading").assertDoesNotExist()
            assertEquals("second", app.store.state.value.positions[ref.key]?.chapterId)
            file.writeBytes(original)
            compose.onNodeWithText("重试加载章节").performClick()
            compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.chapterId == "extra-3" }
            compose.onNodeWithTag("reader-auto-reading").assertDoesNotExist()
        } finally { file.writeBytes(original) }
    }

    private fun startAutomaticReading() {
        compose.onNodeWithContentDescription("自动阅读").performClick()
        compose.onNodeWithText("开始自动阅读").performScrollTo().performClick()
        compose.onNodeWithTag("reader-auto-reading").assertExists()
    }

    @Test fun spokenSentenceFollowsInScrollModeAndManualTouchStopsFollowing() = verifySpeechFollowing(false)
    @Test fun spokenSentenceFollowsInPagesAndManualTouchStopsFollowing() = verifySpeechFollowing(true)

    private fun verifySpeechFollowing(paged: Boolean) = withReader(390.dp) { app, ref, _ ->
        val service = cc.novelia.app.reader.ReadAloudService
        val previous = service.playback.value
        try {
            if(paged) {
                compose.runOnIdle { app.store.update { it.copy(reader = it.reader.withPaginationMode("auto")) } }
                compose.waitUntil(10_000) { compose.onAllNodesWithText("正在分页…").fetchSemanticsNodes().isEmpty() }
            }
            val tag = if(paged) "reader-page" else "reader-scroll"
            compose.onNodeWithTag(tag).performTouchInput { click(center) }
            compose.runOnIdle {
                service.playback.value = cc.novelia.app.reader.SpeechPlayback("test", ref.key, "first",
                    cc.novelia.app.reader.SpeechSegment("第5段，沿着森林小路走向远处的小镇。", 4, "original"), 0, 2, true)
            }
            compose.waitUntil(10_000) {
                (app.store.state.value.positions[ref.key]?.sourceParagraph ?: 0) > 0 &&
                    compose.onAllNodes(hasText("第5段", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag(tag).performTouchInput { click(center) }
            compose.waitUntil(5_000) { service.playback.value?.following == false }
            val position = app.store.state.value.positions.getValue(ref.key)
            compose.runOnIdle {
                service.playback.value = service.playback.value?.copy(index = 1,
                    segment = cc.novelia.app.reader.SpeechSegment("第9段，沿着森林小路走向远处的小镇。", 8, "original"))
            }
            compose.waitForIdle()
            compose.runOnIdle { assertEquals(position.sourceParagraph, app.store.state.value.positions.getValue(ref.key).sourceParagraph) }
        } finally { service.playback.value = previous }
    }

    @Test fun wholeBookSidePanelKeepsTheSelectedHitAndBookmarkAfterFolding() = withReader(1024.dp,
        document = LocalDocument("search-layout", "折叠屏搜索", "txt", listOf(
            LocalChapter("first", "第一章", listOf("出发。")),
            LocalChapter("second", "第二章", listOf("前一段。", "归途的路标。"))
        ))) { app, ref, resize ->
        compose.onNodeWithContentDescription("搜索本章").performClick()
        compose.onNodeWithText("整本搜索（本地 / 已缓存章节）").performClick()
        compose.onNodeWithTag("book-search-side").assertIsDisplayed()
        compose.onNodeWithTag("book-search-query").performTextInput("路标")
        compose.onNodeWithTag("book-search-query").performImeAction()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("book-result-0").fetchSemanticsNodes().isNotEmpty() }
        repeat(2) { compose.onNodeWithContentDescription("添加第 1 条结果为书签").performClick() }
        val saved = app.store.state.value.notes.single { it.key == ref.key }
        assertEquals("second", saved.chapterId)
        assertEquals(1, saved.paragraph)
        assertTrue(saved.bookmarked)
        assertEquals("first", app.store.state.value.positions[ref.key]?.chapterId)
        compose.onNodeWithTag("book-result-0").performClick()
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.chapterId == "second" }
        compose.onNodeWithTag("book-search-side").assertIsDisplayed()
        compose.onNodeWithTag("book-match-navigation").assertExists()
        compose.runOnIdle { resize(390.dp) }
        compose.onNodeWithTag("book-search-side").assertDoesNotExist()
        compose.onNodeWithTag("book-search-query").assertTextContains("路标")
        compose.onNodeWithTag("book-result-0").assertIsDisplayed()
    }

    @Test fun wideDirectoryCanCollapseAndReopenWithoutLosingItsSession() = withReader(1024.dp) { app, ref, _ ->
        val initial = app.store.state.value.positions.getValue(ref.key)
        compose.onNodeWithTag("reader-hide-wide-toc").performClick()
        compose.onNodeWithTag("reader-toc-pane").assertDoesNotExist()
        compose.runOnIdle {
            assertFalse(app.store.state.value.reader.showWideToc)
            assertEquals(initial.sourceParagraph, app.store.state.value.positions.getValue(ref.key).sourceParagraph)
        }
        compose.onNodeWithText("目录", substring = true).performClick()
        compose.onNodeWithTag("reader-toc-pane").assertExists()
        compose.runOnIdle { assertTrue(app.store.state.value.reader.showWideToc) }
    }

    @Test fun sideMarginsHandleScrollingPagingAndTaps() = verifySideMarginGestures(false)

    @Test fun sideMarginsHandleScrollingPagingAndTapsOnEInk() = verifySideMarginGestures(true)

    @Test fun wideMarginsRemainInteractiveWithDirectoryOpenAndClosed() = withReader(1024.dp) { app, _, _ ->
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(width = 400f), readerTapTutorialSeen = true) } }
        compose.onNodeWithTag("reader-scroll").performTouchInput { click(center) }
        val readingArea = compose.onNodeWithTag("reader-wide-layout")
        for(directoryOpen in listOf(true, false)) {
            if(!directoryOpen) compose.onNodeWithTag("reader-hide-wide-toc").performClick()
            for(x in listOf(if(directoryOpen) .32f else .04f, .96f)) {
                val before = scrollPosition()
                readingArea.performTouchInput { swipe(Offset(width * x, height * .65f), Offset(width * x, height * .4f), 500) }
                compose.waitUntil(5_000) { scrollPosition() > before + .05f }
            }
        }
    }

    private fun verifySideMarginGestures(eInk: Boolean) = withReader(390.dp, eInk) { app, _, _ ->
        // 缩窄正文在手机测试视口中复现宽屏留白，触摸从阅读区边缘发出，不能相对正文定位。
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(width = 320f), readerTapTutorialSeen = true) } }
        val readingArea = compose.onNodeWithTag("reader-compact-layout")
        compose.onNodeWithTag("reader-scroll").performTouchInput { click(center) }
        for(x in listOf(.04f, .96f)) {
            val before = scrollPosition()
            readingArea.performTouchInput { swipe(Offset(width * x, height * .65f), Offset(width * x, height * .4f), 500) }
            compose.waitUntil(5_000) { scrollPosition() > before + .05f }
        }
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.withPaginationMode("auto").copy(
            horizontalPageTurn = true, tapPageTurn = true)) } }
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("reader-page").fetchSemanticsNodes().isNotEmpty() &&
            compose.onAllNodesWithText("正在分页…").fetchSemanticsNodes().isEmpty() }
        fun pageCounter() = compose.onNodeWithTag("reader-page-counter").fetchSemanticsNode()
            .config[SemanticsProperties.Text].single().text.substringBefore('/').trim().toInt()
        val before = pageCounter()
        // 横向分页只响应左右滑动。页边上滑应保持原页，左右两侧都可以开始翻页。
        readingArea.performTouchInput { swipe(Offset(width * .04f, height * .65f), Offset(width * .04f, height * .4f), 500) }
        compose.waitForIdle()
        assertEquals(before, pageCounter())
        readingArea.performTouchInput { swipe(Offset(width * .96f, centerY), Offset(width * .5f, centerY), 500) }
        compose.waitUntil(5_000) { pageCounter() == before + 1 }
        readingArea.performTouchInput { swipe(Offset(width * .04f, centerY), Offset(width * .5f, centerY), 500) }
        compose.waitUntil(5_000) { pageCounter() == before }
        readingArea.performTouchInput { click(Offset(width * .96f, centerY)) }
        compose.waitUntil(5_000) { pageCounter() == before + 1 }
        readingArea.performTouchInput { click(Offset(width * .04f, centerY)) }
        compose.waitUntil(5_000) { pageCounter() == before }
        compose.onNodeWithContentDescription("阅读设置").assertDoesNotExist()
    }

    @Test fun marginChangesPreserveTheCharacterAnchorInBothReadingModes() = withReader(390.dp) { app, ref, _ ->
        compose.onNodeWithTag("reader-scroll").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 800f) }
        compose.waitUntil(10_000) { (app.store.state.value.positions[ref.key]?.textOffset ?: 0) > 0 }
        val before = app.store.state.value.positions.getValue(ref.key)
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(horizontalMargin = 48f, verticalMargin = 36f)) } }
        compose.waitForIdle()
        compose.runOnIdle {
            val after = app.store.state.value.positions.getValue(ref.key)
            assertEquals(before.sourceParagraph, after.sourceParagraph)
            assertEquals(before.textOffset, after.textOffset)
            app.store.update { it.copy(reader = it.reader.withPaginationMode("auto")) }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("正在分页…").fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
        compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(horizontalMargin = 8f, verticalMargin = 0f)) } }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("正在分页…").fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()
        compose.runOnIdle {
            val after = app.store.state.value.positions.getValue(ref.key)
            assertEquals(before.sourceParagraph, after.sourceParagraph)
            assertTrue(after.textOffset <= before.textOffset)
        }
        val visible = compose.onNode(hasText("第1段", substring = true)).fetchSemanticsNode().config[SemanticsProperties.Text].sumOf { it.text.length }
        assertTrue(app.store.state.value.positions.getValue(ref.key).textOffset + visible >= before.textOffset)
    }

    @Test fun readerCreatesMultipleSelectionsAndCancellingANoteDoesNotSaveIt() = withReader(390.dp) { app, ref, _ ->
        compose.onNode(hasText("第1段", substring = true) and hasClickAction()).performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("reader-selection-text").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("reader-selection-text").performTextInputSelection(androidx.compose.ui.text.TextRange(0, 3))
        compose.onNodeWithText("划线").performClick()
        compose.waitUntil(5_000) { app.store.state.value.notes.any { it.key == ref.key && it.quote == "第1段" } }
        compose.onNodeWithTag("reader-selection-text").performScrollTo().performTextInputSelection(androidx.compose.ui.text.TextRange(4, 8))
        compose.onNodeWithText("划线").performClick()
        compose.waitUntil(5_000) { app.store.state.value.notes.count { it.key == ref.key && it.selection != null } == 2 }
        compose.onNodeWithTag("reader-selection-text").performScrollTo().performTextInputSelection(androidx.compose.ui.text.TextRange(9, 12))
        compose.onNodeWithText("写批注").performClick()
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle { assertEquals(2, app.store.state.value.notes.count { it.key == ref.key && it.selection != null }) }
        compose.onNodeWithTag("reader-selection-count").assertTextEquals("已选择 3 字")
        compose.onNodeWithText("写批注").performClick()
        compose.onNodeWithText("笔记内容").performTextInput("记下这一句")
        compose.onNodeWithText("保存笔记").performClick()
        compose.onNodeWithText("选文与对照").assertIsSelected()
        compose.onNodeWithText("记下这一句").assertIsDisplayed()
        saveTestScreenshot("reader-paragraph-panel.png")
        compose.onNodeWithText("本段记录").performClick()
        compose.onNodeWithTag("reader-paragraph-records").performScrollToNode(hasText("记下这一句"))
        compose.onNodeWithText("记下这一句").assertIsDisplayed()
        compose.onNodeWithText("选文与对照").performClick()
        compose.onNodeWithText("编辑笔记").performClick()
        compose.onNode(hasText("记下这一句") and hasSetTextAction()).assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithText("删除笔记").assertIsDisplayed().performClick()
        compose.runOnIdle {
            val remaining = app.store.state.value.notes.filter { it.key == ref.key && it.selection != null }
            assertEquals(2, remaining.size)
            assertTrue(remaining.none { it.text == "记下这一句" })
        }
    }

    @Test fun nextChapterAndLayoutChangesReuseTheLoadedDirectory() = verifyDirectoryReuse(eInk = false)

    @Test fun eInkNextChapterAndLayoutChangesReuseTheLoadedDirectory() = verifyDirectoryReuse(eInk = true)

    @Test fun eInkDirectoryFillsThePanelThroughThePagingControls() = withReader(390.dp, eInk = true) { _, _, _ ->
        compose.onNodeWithText("目录", substring = true).performClick()
        compose.onNodeWithTag("reader-toc-chapter-first").assertIsDisplayed()
        val panel = compose.onNode(isDialog()).getUnclippedBoundsInRoot()
        val next = compose.onNodeWithText("下一屏")
        val button = next.getUnclippedBoundsInRoot()
        assertTrue("翻屏按钮下方只应保留面板边距", panel.bottom - button.bottom < (panel.bottom - panel.top) * .08f)
        saveTestScreenshot("reader-eink-directory.png")
        next.performClick()
        compose.onNodeWithTag("reader-toc-chapter-first").assertIsNotDisplayed()
    }

    @Test fun reopeningTheBookStartsANewDirectorySession() {
        lateinit var controller: AppController
        withReader(1024.dp, onController = { controller = it }) { _, ref, _ ->
            val previous = controller.readerToc(ref)
            compose.runOnIdle {
                controller.back()
                controller.read(ref, "second")
            }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("reader-toc-chapter-second").fetchSemanticsNodes().any { it.config[SemanticsProperties.Selected] } }
            compose.runOnIdle {
                assertNotSame(previous, controller.readerToc(ref))
                assertNotNull(controller.readerToc(ref).toc)
            }
        }
    }

    private fun verifyDirectoryReuse(eInk: Boolean) {
        lateinit var controller: AppController
        withReader(1024.dp, eInk, onController = { controller = it }) { app, ref, resize ->
            val directory = controller.readerToc(ref)
            compose.waitUntil(10_000) { directory.toc != null }
            val original = requireNotNull(directory.toc)
            compose.onNodeWithContentDescription("下一章").performClick()
            compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.chapterId == "second" }
            compose.onNodeWithTag("reader-toc-chapter-second").assertIsSelected()
            compose.onNodeWithTag("reader-toc-loading").assertDoesNotExist()
            compose.runOnIdle {
                assertSame(directory, controller.readerToc(ref))
                assertSame(original, directory.toc)
                assertEquals(100, app.store.state.value.positions[ref.key]?.chapterCount)
                resize(390.dp)
            }
            repeat(2) {
                compose.onNodeWithText("目录", substring = true).performClick()
                compose.onNodeWithTag("reader-toc-chapter-second").assertIsDisplayed().assertIsSelected()
                compose.onNodeWithTag("reader-toc-loading").assertDoesNotExist()
                compose.onNodeWithText("关闭面板").performClick()
            }
            compose.runOnIdle { resize(1024.dp) }
            compose.onNodeWithTag("reader-toc-chapter-second").assertIsSelected()
            compose.runOnIdle {
                assertSame(directory, controller.readerToc(ref))
                assertSame(original, directory.toc)
            }
        }
    }

    @Test fun directoryOpeningAndReopeningBothFindTheCurrentChapter() =
        withReader(390.dp, initialChapter = "extra-80") { _, _, _ ->
            compose.onNodeWithText("目录", substring = true).performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("reader-toc-chapter-extra-80").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("reader-toc-chapter-extra-80").assertIsDisplayed().assertIsSelected()
            compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("reader-toc-list"))).performScrollToIndex(0)
            compose.onNodeWithTag("reader-toc-chapter-first").assertIsDisplayed()
            compose.onNodeWithText("关闭面板").performClick()
            compose.onNodeWithText("目录", substring = true).performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("reader-toc-chapter-extra-80").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("reader-toc-chapter-extra-80").assertIsDisplayed()
        }

    @Test fun locateClearsAnExcludingFilterAndCentersTheCurrentChapter() =
        withReader(390.dp, initialChapter = "extra-50") { _, _, _ ->
            compose.onNodeWithText("目录", substring = true).performClick()
            val tag = "reader-toc-chapter-extra-50"
            compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("reader-toc-query").performTextReplacement("林间")
            compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithContentDescription("定位当前").assertIsEnabled().performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
            val row = compose.onNodeWithTag(tag).assertIsDisplayed().assertIsSelected().fetchSemanticsNode().boundsInRoot
            val list = compose.onNodeWithTag("reader-toc-list").fetchSemanticsNode().boundsInRoot
            assertEquals(list.center.y, row.center.y, row.height / 2)
        }

    @Test fun bookmarkPanelSavesOnceAndEditingOrClearingNotesPreservesItsIdentity() = withReader(390.dp) { app, ref, _ ->
        compose.onNodeWithContentDescription("本书书签与批注").performClick()
        compose.runOnIdle { assertTrue(app.store.state.value.notes.none { it.key == ref.key }) }
        compose.onNodeWithText("添加当前位置书签").performClick()
        compose.onNodeWithText("已保存当前位置").assertIsNotEnabled()
        compose.onNodeWithContentDescription("记录操作").performClick()
        val bookmark = app.store.state.value.notes.single { it.key == ref.key }
        compose.onNodeWithText("编辑笔记").performClick()
        compose.onNodeWithText("笔记内容").performTextInput("回头再读这一段")
        compose.onNodeWithText("保存笔记").performClick()
        compose.runOnIdle { assertEquals("回头再读这一段", app.store.state.value.notes.single { it.id == bookmark.id }.text) }
        compose.onNodeWithContentDescription("记录操作").performClick()
        compose.onNodeWithText("编辑笔记").performClick()
        compose.onNodeWithText("笔记内容").assertTextContains("回头再读这一段").performTextClearance()
        compose.onNodeWithText("保存笔记").performClick()
        compose.runOnIdle {
            val saved = app.store.state.value.notes.single { it.key == ref.key }
            assertEquals(bookmark.id, saved.id)
            assertEquals("", saved.text)
            assertEquals(bookmark.paragraph, saved.paragraph)
        }
    }

    @Test fun bookRecordsFilterTheCurrentChapterAndOpenAnotherChapter() = withReader(390.dp) { app, ref, _ ->
        compose.runOnIdle { app.store.update { state ->
            state.copy(notes = state.notes + listOf(
                cc.novelia.app.data.model.Note("first-bookmark", ref.key, "first", 0, "第一章书签", ""),
                cc.novelia.app.data.model.Note("second-mark", ref.key, "second", 0, "下一章", "另一章批注", bookmarked = false,
                    selection = cc.novelia.app.data.model.NoteSelection("original", start = 4, end = 7),
                    markColor = cc.novelia.app.data.model.NoteColor.Blue)))
        } }
        compose.onNodeWithContentDescription("本书书签与批注").performClick()
        compose.onNodeWithText("仅本章").performClick()
        compose.onNodeWithText("另一章批注").assertDoesNotExist()
        compose.onNodeWithText("仅本章").performClick()
        compose.onNodeWithText("只看书签").performClick()
        compose.onNodeWithText("另一章批注").assertDoesNotExist()
        compose.onNodeWithText("只看书签").performClick()
        compose.onNodeWithText("全部颜色").performClick()
        compose.onNodeWithText("蓝色").performClick()
        compose.onNodeWithText("第一章书签").assertDoesNotExist()
        compose.onNodeWithText("另一章批注").performClick()
        compose.waitUntil(15_000) { app.store.state.value.positions[ref.key]?.chapterId == "second" }
        compose.onNodeWithText("本书书签与批注").assertDoesNotExist()
    }

    @Test fun scrollLongPressSelectsAndRecolorsTheTouchedWord() = checkBodyMark("scroll")
    @Test fun fixedPageLongPressSelectsAndRecolorsTheTouchedWord() = checkBodyMark("auto")
    @Test fun rowPageLongPressSelectsAndRecolorsTheTouchedWord() = checkBodyMark("row")

    @Test fun expandedAnnotationPanelsUseDarkAppColorsOnReadingPaper() = checkAnnotationPanelTheme("dark", false)
    @Test fun expandedAnnotationPanelsUseLightAppColorsDuringNightReading() = checkAnnotationPanelTheme("light", true)

    private fun checkAnnotationPanelTheme(appTheme: String, nightReading: Boolean) = withReader(390.dp, appTheme = appTheme,
        initialSettings = ReaderSettings(theme = "paper", nightReading = nightReading, paginationMode = "scroll", prefetchChapters = 0),
        document = LocalDocument("paragraph-theme", "阅读纸色", "txt", listOf(LocalChapter("first", "第一章", listOf("起点甲乙", "第二段"))))
    ) { app, ref, _ ->
        compose.onNodeWithText("起点甲乙", substring = true).performSemanticsAction(SemanticsActions.OnLongClick)
        val surface = cc.novelia.app.ui.theme.baseAppColors(appTheme == "dark", false).surface
        fun assertAppSurface() {
            val image = compose.onNodeWithTag("reader-resizable-panel").captureToImage().toPixelMap()
            assertTrue("展开面板应使用 App 底色", (0 until image.height).any { y ->
                (0 until image.width).count { x -> image[x, y] == surface } > image.width / 2
            })
        }
        assertAppSurface()
        compose.onNodeWithTag("reader-selection-text").performTextInputSelection(androidx.compose.ui.text.TextRange(2, 4))
        chooseParagraphTool("延伸到下一段")
        compose.onNodeWithTag("reader-selection-text").assertTextContains("第二段", substring = true)
        assertAppSurface()
        compose.onNodeWithText("划线").performClick()
        compose.runOnIdle { assertEquals("甲乙\n\n第二段", app.store.state.value.notes.single { it.key == ref.key }.quote) }
    }

    @Test fun threeParagraphsKeepTheirVersionsSelectionAndRecordsInOneSheet() {
        val sentences = listOf("春の風", "春日的风", "春风拂过", "夏の雨", "夏天的雨", "秋の空", "秋日天空", "秋空澄净")
        val pairs = LocalReadingContent(groups = listOf(
            cc.novelia.app.data.model.LocalBilingualGroup(listOf(0), listOf(listOf(1), listOf(2))),
            cc.novelia.app.data.model.LocalBilingualGroup(listOf(3), listOf(listOf(4))),
            cc.novelia.app.data.model.LocalBilingualGroup(listOf(5), listOf(listOf(6), listOf(7)))))
        withReader(390.dp, initialSettings = ReaderSettings(mode = "jp", paginationMode = "scroll", tapPageTurn = false),
            document = LocalDocument("span-versions", "季节", "epub", listOf(LocalChapter("first", "三季", sentences, pairs)))) { app, ref, _ ->
            compose.onNodeWithText("春の風", substring = true).performSemanticsAction(SemanticsActions.OnLongClick)
            val field = compose.onNodeWithTag("reader-selection-text")
            field.performTextInputSelection(androidx.compose.ui.text.TextRange(1, 3))
            repeat(2) { chooseParagraphTool("延伸到下一段") }
            val original = "春の風\n\n夏の雨\n\n秋の空"
            val originals = androidx.compose.ui.text.TextRange(1, original.length - 1)
            field.performTextInputSelection(originals)
            compose.onNodeWithTag("reader-version-1").performScrollTo().performClick()
            val translated = "春日的风\n\n夏天的雨\n\n秋日天空"
            field.assertTextContains(translated)
            saveTestScreenshot("reader-multiple-versions.png")
            compose.onNodeWithText("划线").performClick()
            compose.runOnIdle {
                val mark = app.store.state.value.notes.single { it.key == ref.key }
                assertEquals(translated, mark.quote)
                assertEquals(listOf(0, 3, 5), mark.segments.map { it.paragraph })
                assertTrue(mark.segments.all { it.source == "译文" && it.occurrence == 0 })
            }
            compose.onNodeWithText("选段记录").performClick()
            compose.onNodeWithTag("reader-paragraph-records").performScrollToNode(hasText(translated))
            compose.onNodeWithText("选文与对照").performClick()
            compose.onNodeWithTag("reader-version-2").performScrollTo().performClick()
            field.assertTextContains("春风拂过\n\n〔第 4 段暂无此版本〕\n\n秋空澄净")
            compose.onNodeWithText("复制选文").performClick()
            compose.runOnIdle {
                val clipboard = app.getSystemService(android.content.ClipboardManager::class.java)
                assertEquals("春风拂过\n\n秋空澄净", clipboard.primaryClip?.getItemAt(0)?.text.toString())
            }
            compose.onNodeWithText("划线").performClick()
            compose.onNodeWithText("取消划线").assertIsDisplayed()
            field.performTextInputSelection(androidx.compose.ui.text.TextRange(8, 10))
            compose.onNodeWithText("分享").assertIsNotEnabled()
            compose.onNodeWithTag("reader-version-0").performScrollTo().performClick()
            field.assertTextContains(original)
            assertEquals(originals, field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
            chooseParagraphTool("替换选文")
            compose.onNodeWithText("选择要替换的段内文字").assertIsDisplayed()
            compose.onNodeWithText("の風").assertIsDisplayed()
            compose.onNodeWithText("取消").performClick()
            compose.onNodeWithText("分享").performClick()
            compose.onNodeWithText("选择多段").performClick()
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("の風") and isToggleable()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasText("の風") and isToggleable()).assertIsOn()
            compose.onNode(hasText("夏の雨") and isToggleable()).assertIsOn()
            compose.onNode(hasText("秋の") and isToggleable()).assertIsOn()
            compose.onNodeWithText("取消").performClick()
            compose.onNodeWithText("春の風", substring = true).performSemanticsAction(SemanticsActions.OnLongClick)
            field.performTextInputSelection(androidx.compose.ui.text.TextRange(1, 3))
            chooseParagraphTool("延伸到下一段")
            compose.onNodeWithTag("reader-version-1").performScrollTo().performClick()
            chooseParagraphTool("返回正文")
            field.assertDoesNotExist()
            compose.onNodeWithTag("reader-annotation-callout").assertDoesNotExist()
            compose.onNodeWithText("夏の雨", substring = true).assertIsDisplayed()
        }
    }

    @Test fun crossParagraphActionsUseTheCurrentExcerptAndReturnToReading() {
        val lines = listOf("车站的钟敲了两下，末班车还没有来。", "她把那封信折好，放回外套口袋里。", "远处的信号灯终于亮了。")
        withReader(390.dp, appTheme = "dark", reducedMotion = false, initialSettings = ReaderSettings(theme = "dark", paginationMode = "scroll",
            tapPageTurn = false), document = LocalDocument("span-actions", "站台", "txt",
            listOf(LocalChapter("first", "末班车", lines + List(45) { "后续段落 $it" })))) { app, _, _ ->
            fun openSpan() {
                compose.onNodeWithText(lines.first(), substring = true).performSemanticsAction(SemanticsActions.OnLongClick)
                compose.onNodeWithTag("reader-selection-text").performTextInputSelection(androidx.compose.ui.text.TextRange(3, 6))
                repeat(2) { chooseParagraphTool("延伸到下一段") }
            }
            openSpan()
            val excerpt = compose.onNodeWithTag("reader-selection-text")
            val quote = (listOf(lines.first().drop(3)) + lines.drop(1)).joinToString("\n\n")
            excerpt.assertTextContains(lines.joinToString("\n\n"), substring = true)
            assertEquals(quote.length, excerpt.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange].length)
            saveTestScreenshot("reader-cross-paragraph-actions.png")
            val end = lines.joinToString("\n\n").length - 2
            excerpt.performTextInputSelection(androidx.compose.ui.text.TextRange(4, end))
            val adjusted = lines.joinToString("\n\n").substring(4, end)
            compose.onNodeWithText("复制选文").performClick()
            compose.runOnIdle {
                val clipboard = app.getSystemService(android.content.ClipboardManager::class.java)
                assertEquals(adjusted, clipboard.primaryClip?.getItemAt(0)?.text.toString())
            }
            compose.onNodeWithText("更多").performClick()
            for (label in listOf("查词翻译", "朗读选文", "替换选文")) compose.onNodeWithText(label).assertIsEnabled()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.onNodeWithText("分享").performClick()
            compose.onNodeWithText("分享文本").assertIsEnabled()
            compose.onNodeWithText("生成段落卡").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("分享图片预览").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("关闭").performClick()
            compose.onNodeWithTag("reader-annotation-callout").assertDoesNotExist()
            openSpan()
            compose.onNodeWithContentDescription("继续阅读").performClick()
            excerpt.assertDoesNotExist()
            compose.onNodeWithTag("reader-annotation-callout").assertDoesNotExist()
            openSpan()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("reader-selection-text").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithTag("reader-annotation-callout").assertDoesNotExist()
            val reader = compose.onNodeWithTag("reader-scroll")
            reader.assert(hasScrollAction())
            val before = scrollPosition()
            reader.performTouchInput { swipe(Offset(centerX, height * .72f), Offset(centerX, height * .28f)) }
            compose.waitUntil(5_000) { scrollPosition() > before }
        }
    }

    @Test fun multilineCalloutLeavesBothHandlesDraggable() {
        val passage = "alpha beta gamma delta epsilon zeta ".repeat(5).trimEnd()
        val document = LocalDocument("multiline-handles", "选文测试", "txt", listOf(LocalChapter("first", "第一章",
            listOf("第一段", "第二段", "第三段", "第四段", passage, "末段"))))
        withReader(390.dp, initialSettings = ReaderSettings(indentSize = 0), document = document) { app, ref, _ ->
            val body = compose.onNodeWithText(passage)
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            body.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            val radius = with(compose.density) { 5.dp.toPx() }
            fun tip(index: Int, start: Boolean): Offset {
                val glyph = layout.getBoundingBox(if (start) index else index - 1)
                return Offset((if (start) glyph.left - radius else glyph.right + radius).coerceIn(0f, layout.size.width.toFloat()),
                    layout.getLineBottom(layout.getLineForOffset(if (start) index else index - 1)) - radius)
            }
            body.performTouchInput { longClick(layout.getBoundingBox(2).center) }
            val end = layout.getLineStart(2) + 4
            body.performTouchInput { swipe(tip(5, false), tip(end, false)) }
            val card = compose.onNodeWithTag("reader-annotation-callout").fetchSemanticsNode().boundsInRoot
            val origin = body.fetchSemanticsNode().boundsInRoot.topLeft
            for (handle in listOf(tip(0, true), tip(end, false))) {
                assertFalse("面板不得覆盖游标的触摸区域", card.overlaps(androidx.compose.ui.geometry.Rect(origin + handle, 4 * radius)))
            }
            // 起点手柄贴在正文左沿；拖动时保持按下位置与文字边界的偏移。
            val advance = layout.getBoundingBox(2).left - layout.getBoundingBox(0).left
            body.performTouchInput { swipe(tip(0, true), tip(0, true) + Offset(advance, 0f)) }
            compose.onNodeWithContentDescription("划线").performClick()
            compose.runOnIdle { assertEquals(passage.substring(2, end), app.store.state.value.notes.single { it.key == ref.key }.quote) }
        }
    }

    @Test fun dragAcrossThreeParagraphsAndEditFromTheMiddle() = checkSpan("scroll")
    @Test fun holdingTheEndHandleAtAPageEdgeSelectsIntoTheNextPage() = withReader(390.dp,
        initialSettings = ReaderSettings(theme = "paper", paginationMode = "auto", horizontalPageTurn = true, indentSize = 0, prefetchChapters = 0),
        document = LocalDocument("span-edge", "跨页拖动", "txt", listOf(LocalChapter("first", "第一章",
            listOf("甲") + List(100) { "段落编号${it + 1}，一路向前。" })))
    ) { app, ref, _ ->
        val first = compose.onNodeWithText("甲")
        first.performTouchInput { longClick(Offset(6.dp.toPx(), centerY)) }
        val page = compose.onNodeWithTag("reader-page")
        val before = compose.onAllNodesWithText("段落编号", substring = true).fetchSemanticsNodes().size
        val firstRect = first.fetchSemanticsNode().boundsInRoot
        val pageRect = page.fetchSemanticsNode().boundsInRoot
        page.performTouchInput {
            down(Offset(firstRect.left - pageRect.left + 21.dp.toPx(), firstRect.bottom - pageRect.top - 5.dp.toPx()))
            moveTo(Offset(width - 2f, centerY))
        }
        try {
            compose.waitUntil(8_000) { compose.onAllNodesWithText("甲").fetchSemanticsNodes().isEmpty() }
        } finally { page.performTouchInput { up() } }
        compose.onNodeWithContentDescription("划线").performClick()
        compose.runOnIdle {
            val mark = app.store.state.value.notes.single { it.key == ref.key }
            assertEquals(0, mark.paragraph)
            assertTrue("终点必须越过原先可见的最后一段", mark.segments.last().paragraph > before)
        }
    }

    @Test fun fixedPagesExtendAndReopenOneCrossParagraphRecord() = checkSpan("auto")
    @Test fun rowPagesExtendAndReopenOneCrossParagraphRecord() = checkSpan("row")

    private fun checkSpan(mode: String) = withReader(390.dp, initialSettings = ReaderSettings(
        paginationMode = mode, theme = "paper", indentSize = 0, prefetchChapters = 0, showPageButtons = false, tapPageTurn = false),
        document = LocalDocument("span-$mode", "跨段测试", "txt", listOf(LocalChapter("first", "第一章",
            listOf("alpha beta", "middle line", "delta end", "last line"))))) { app, ref, _ ->
        fun body(text: String) = compose.onNodeWithText(text, substring = true)
        val first = body("alpha beta")
        val middle = body("middle line")
        first.performTouchInput { longClick(Offset(8.dp.toPx(), centerY)) }
        if (mode == "scroll") {
            fun layout(node: SemanticsNodeInteraction): androidx.compose.ui.text.TextLayoutResult {
                val result = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(result) }
                return result.single()
            }
            val last = body("delta end")
            val dy = last.getUnclippedBoundsInRoot().top - first.getUnclippedBoundsInRoot().top
            val a = layout(first)
            val b = layout(last)
            first.performTouchInput {
                val knob = 5.dp.toPx()
                swipe(Offset(a.getBoundingBox(4).right + knob, a.getLineBottom(0) - knob),
                    Offset(b.getBoundingBox(4).right + knob, dy.toPx() + b.getLineBottom(0) - knob))
            }
        } else {
            compose.onNodeWithText("延伸到下一段").assertDoesNotExist()
            compose.onNodeWithContentDescription("对照").performClick()
            repeat(2) { chooseParagraphTool("延伸到下一段") }
            chooseParagraphTool("返回正文")
        }
        compose.onNodeWithText("已选 3 段").assertIsDisplayed()
        compose.onNodeWithContentDescription("查词翻译").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithContentDescription("角色与术语速查").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithContentDescription("书内工具").assertDoesNotExist()
        compose.onNodeWithContentDescription("加入本地术语表").assertDoesNotExist()
        compose.onNodeWithContentDescription("对照").performClick()
        compose.onNodeWithTag("reader-selection-text").assertTextContains("middle line", substring = true)
        compose.onNodeWithText("写批注").performClick()
        compose.onNodeWithText("笔记内容").performTextInput("三段共用")
        compose.onNodeWithText("保存笔记").performClick()
        val note = compose.runOnIdle { app.store.state.value.notes.single { it.key == ref.key } }
        assertEquals(if (mode == "scroll") "alpha beta\n\nmiddle line\n\ndelta" else "alpha beta\n\nmiddle line\n\ndelta end", note.quote)
        assertEquals(listOf(0, 1, 2), note.segments.map { it.paragraph })
        assertTrue(note.validAnchor())
        chooseParagraphTool("返回正文")
        compose.onNodeWithContentDescription("取消选文").performClick()
        middle.performTouchInput { longClick(Offset(8.dp.toPx(), centerY)) }
        compose.onNodeWithText("三段共用").assertIsDisplayed()
        compose.onNodeWithContentDescription("删除批注").performClick()
        compose.runOnIdle { assertTrue(app.store.state.value.notes.none { it.id == note.id }) }
    }

    private val markedSentence = "小露推开书店的门，抬头看了看钟。"
    private fun markedBook(styled: Boolean = false) = LocalDocument("marked-book", "冬夜来信", "txt", listOf(
        LocalChapter("first", "第一章 · 初遇", listOf("露娜是学院的书记员，住在镇上。")),
        LocalChapter("second", "第二章 · 雪夜", listOf("天色渐暗，雪还在下。", "北方来的列车刚刚到站。", "旅人沿着小巷寻找那家书店。",
            markedSentence, "柜台上搁着一封信。", "“是你要找的那个人吗？”", "旅人没有回答，只把信小心地收好。",
            "门外飘过几片雪花，落在石阶上。", "街角的灯一盏接一盏地亮了起来。", "不远处传来列车的汽笛声。"),
            if(styled) LocalReadingContent(inline = mapOf(3 to listOf(cc.novelia.app.data.model.InlineContent(
                0, 2, cc.novelia.app.data.model.InlineKind.Bold)))) else LocalReadingContent())))
    private val markedPerson = ReaderReference(name = "露娜", original = "Luna", aliases = listOf("小露"), description = "北方学院的书记员，替旅人保管着一封蓝色的信。")

    @Test fun scrollReferenceOpensFromTheLighterAlias() = checkInlineReference("scroll")
    @Test fun fixedPageReferenceOpensFromTheLighterAlias() = checkInlineReference("auto")
    @Test fun rowPageReferenceOpensFromTheLighterAlias() = checkInlineReference("row")
    @Test fun styledReferenceOpensFromTheLighterAlias() = checkInlineReference("scroll", true)

    private fun checkInlineReference(mode: String, styled: Boolean = false) = withReader(390.dp, initialChapter = "second",
        initialSettings = ReaderSettings(paginationMode = mode, indentSize = 0, prefetchChapters = 0, showPageButtons = false, tapPageTurn = false),
        document = markedBook(styled), reducedMotion = false) { app, ref, _ ->
        val body = compose.onNodeWithText(markedSentence, substring = true)
        fun ink(start: Int, end: Int): Float {
            val pixels = body.captureToImage().toPixelMap()
            val unit = pixels.width / 18f
            var lowest = 1f
            for(x in (start * unit).toInt() until (end * unit).toInt()) for(y in 0 until pixels.height) {
                val color = pixels[x, y]
                lowest = minOf(lowest, (color.red + color.green + color.blue) / 3f)
            }
            return lowest
        }
        body.performTouchInput { click(center) }
        compose.waitForIdle()
        val original = ink(0, 1)
        val normal = ink(4, 6)
        val bounds = body.getUnclippedBoundsInRoot()
        val position = app.store.state.value.positions[ref.key]
        compose.runOnIdle { app.store.update { it.updateReference(ref, null, markedPerson) } }
        compose.waitUntil(8_000) { ink(0, 1) > original + .05f }
        assertEquals(normal, ink(4, 6), .025f)
        assertEquals(bounds, body.getUnclippedBoundsInRoot())
        assertTrue(body.fetchSemanticsNode().config[SemanticsActions.CustomActions].any { it.label == "速查 小露" })
        fun tap() = body.performTouchInput { click(Offset(8.dp.toPx(), centerY)) }
        tap()
        compose.onNodeWithTag("reference-peek").assertIsDisplayed()
        compose.onNodeWithText(markedPerson.description).assertIsDisplayed()
        compose.onNodeWithTag("reader-annotation-callout").assertDoesNotExist()
        val card = compose.onNodeWithTag("reference-peek").getUnclippedBoundsInRoot()
        assertTrue("浮层不能盖住被点中的词条", card.bottom <= bounds.top || card.top >= bounds.bottom)
        saveTestScreenshot("reader-reference-${if(styled) "styled" else mode}.png")
        compose.onNodeWithTag("reference-peek-details").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("reference-title").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("reference-title").assertTextEquals("露娜")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("第一章 · 初遇").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("关闭速查").performClick()
        compose.waitForIdle()
        assertEquals(position?.chapterId, app.store.state.value.positions[ref.key]?.chapterId)
        assertEquals(position?.index, app.store.state.value.positions[ref.key]?.index)
        tap()
        compose.onNodeWithTag("reference-peek").assertIsDisplayed()
        body.performTouchInput { click(center) }
        compose.onNodeWithTag("reference-peek").assertDoesNotExist()
        tap()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag("reference-peek").assertDoesNotExist()
        compose.onNodeWithText(markedSentence, substring = true).assertIsDisplayed()
        body.performTouchInput { longClick(Offset(8.dp.toPx(), centerY)) }
        compose.onNodeWithTag("reader-annotation-callout").assertIsDisplayed()
        compose.onNodeWithTag("reference-peek").assertDoesNotExist()
    }

    @Test fun referencePreferenceCanBeDisabledForOneBook() = withReader(390.dp, initialChapter = "second",
        initialSettings = ReaderSettings(paginationMode = "scroll", indentSize = 0, prefetchChapters = 0, tapPageTurn = false),
        document = markedBook()) { app, ref, _ ->
        compose.runOnIdle { app.store.update { it.updateReference(ref, null, markedPerson) } }
        compose.onNodeWithContentDescription("阅读设置").performClick()
        compose.onNodeWithText("仅应用于这本书").performClick()
        compose.onNodeWithText("更多").performClick()
        val toggle = compose.onNodeWithText("正文词条速查")
        toggle.performScrollTo().assertIsDisplayed()
        saveTestScreenshot("reader-reference-switch.png")
        toggle.performClick()
        compose.onNodeWithText("关闭面板").performClick()
        assertTrue(app.store.state.value.reader.showReferenceMarks)
        assertFalse(app.store.state.value.bookSettings.getValue(ref.key).showReferenceMarks)
        compose.onNodeWithText(markedSentence, substring = true).performTouchInput { click(Offset(8.dp.toPx(), centerY)) }
        compose.onNodeWithTag("reference-peek").assertDoesNotExist()
        compose.onNodeWithContentDescription("阅读设置").assertDoesNotExist()
    }

    @Test fun sharedReferenceAliasCanOpenTheChosenProfile() = withReader(390.dp, initialChapter = "second",
        initialSettings = ReaderSettings(paginationMode = "scroll", indentSize = 0, prefetchChapters = 0, tapPageTurn = true),
        document = markedBook()) { app, ref, _ ->
        compose.runOnIdle { app.store.update { it.copy(readerTapTutorialSeen = true).updateReference(ref, null, markedPerson)
            .updateReference(ref, null, ReaderReference(name = "露西", aliases = listOf("小露"), description = "镇上的花匠")) } }
        val body = compose.onNodeWithText(markedSentence, substring = true)
        compose.waitUntil(8_000) { SemanticsActions.CustomActions in body.fetchSemanticsNode().config }
        body.performTouchInput { click(Offset(8.dp.toPx(), centerY)) }
        compose.onNodeWithText("露娜").assertIsDisplayed()
        compose.onNodeWithText("露西").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("reference-title").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("reference-title").assertTextEquals("露西")
    }

    private fun referenceBook() = LocalDocument("reference-book", "冬夜来信", "txt", listOf(
        LocalChapter("first", "第一章 · 初遇", listOf("钟声响起。", "露娜是学院的书记员，住在镇上。", "那时刚刚入冬。")),
        LocalChapter("second", "第二章 · 送信", listOf("屋檐下堆着积雪。", "小露把一封蓝色的信交给了旅人。", "列车开往北方。")),
        LocalChapter("third", "第三章 · 重逢", listOf("新年的第一天。", "远处传来钟声。", "街角的灯亮起来了。",
            "Luna 推开了书店的门。", "露娜从未对人说过之后的事。")),
        LocalChapter("future", "不应出现", listOf("Luna 的未来秘密。"))))

    private fun pressReferenceWord() {
        compose.onNodeWithText("Luna 推开", substring = true).performTouchInput { longClick(Offset(8.dp.toPx(), centerY)) }
        compose.onNodeWithContentDescription("书内工具").assertIsDisplayed().performClick()
        compose.onNodeWithText("角色与术语速查").assertIsDisplayed().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("reference-title").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun referenceShowsRecentAliasesAndContextWithoutLeavingTheReader() = withReader(390.dp, initialChapter = "third",
        initialSettings = ReaderSettings(paginationMode = "scroll", indentSize = 0, prefetchChapters = 0, tapPageTurn = false),
        document = referenceBook(), reducedMotion = false) { app, ref, _ ->
        app.store.update { it.updateReference(ref, null, ReaderReference(name = "露娜", original = "Luna",
            aliases = listOf("小露"), description = "学院的书记员，替旅人保管着来信。")) }
        val position = app.store.state.value.positions[ref.key]
        pressReferenceWord()
        compose.onNodeWithTag("reference-title").assertTextEquals("露娜")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("第一章 · 初遇").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("小露把一封蓝色的信", substring = true).assertIsDisplayed()
        compose.onNodeWithText("不应出现").assertDoesNotExist()
        saveTestScreenshot("reference-lookup.png")
        compose.onNodeWithText("第二章 · 送信").performClick()
        compose.onNodeWithText("列车开往北方", substring = true).assertIsDisplayed()
        saveTestScreenshot("reference-context.png")
        compose.onNodeWithContentDescription("关闭速查").performClick()
        compose.waitForIdle()
        assertEquals(position?.chapterId, app.store.state.value.positions[ref.key]?.chapterId)
        assertEquals(position?.index, app.store.state.value.positions[ref.key]?.index)
    }

    @Test fun swipingDownKeepsAiRunningAndRestoresTheSameReviewFromBothEntrances() {
        lateinit var controller: AppController
        withReader(390.dp, initialChapter = "second", reducedMotion = false, onController = { controller = it },
            document = referenceBook().copy(id = "reference-ai-swipe-test"),
            initialSettings = ReaderSettings(paginationMode = "scroll", prefetchChapters = 0, tapPageTurn = false,
                showPageButtons = false)) { app, ref, _ ->
            val gate = CountDownLatch(1)
            val calls = AtomicInteger()
            val prefs = "reference-ai-swipe-test"
            val store = ReferenceAiStore(app.getSharedPreferences(prefs, android.content.Context.MODE_PRIVATE))
            val config = ReferenceAiConfig("https://example.org/v1", "test")
            store.save(config, null)
            val client = ReferenceAiClient(OkHttpClient.Builder().addInterceptor { chain ->
                calls.incrementAndGet()
                gate.await(60, TimeUnit.SECONDS)
                val body = """{"choices":[{"message":{"content":"{\"people\":[{\"name\":\"露娜\",\"description\":\"学院的书记员。\",\"evidence\":[1]}]}"}}]}"""
                Response.Builder().protocol(Protocol.HTTP_1_1).request(chain.request()).message("mock")
                    .code(200).body(body.toResponseBody()).build()
            }.build())
            val toc = listOf(TocItem("初遇", chapterId = "first"), TocItem("送信", chapterId = "second"))
            val at = ReferenceWindow("first", "初遇", listOf(ReadingParagraph(0, listOf(TextPart("露娜是学院的书记员。", "日文")))),
                BookSearchBoundary("first", 1, 0))
            val catalog = ReferenceCatalog(emptyList(), emptyList(), ReferenceTimeline(toc, "first", 1), toc, emptyList())
            val task = ReferenceAiSession(controller, ref, at, ReaderSettings(), catalog, null, store, client)
            fun waitFor(tag: String) = compose.waitUntil(15_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
            try {
                compose.runOnIdle {
                    task.config = config
                    task.launch("准备") { task.prepare() }
                    assertEquals(task, controller.referenceAiTask(ref))
                    assertNull(controller.referenceAiTask(BookRef("local", "another-book")))
                }
                waitFor("reader-ai-task")
                compose.onNodeWithTag("reader-ai-task").performClick()
                waitFor("ai-send")
                compose.onNodeWithTag("ai-send").performClick()
                compose.waitUntil(10_000) { calls.get() == 1 }
                waitFor("ai-progress")
                compose.onNodeWithTag("reference-panel").performTouchInput {
                    swipe(Offset(centerX, 10f), Offset(centerX, bottom - 6f), 250)
                }
                waitFor("reader-ai-task")
                compose.onNodeWithTag("reader-ai-task").assertIsDisplayed()
                compose.runOnIdle { assertTrue(task.job?.isActive == true) }
                saveTestScreenshot("reference-ai-running.png")
                gate.countDown()
                compose.waitUntil(15_000) { compose.onAllNodesWithText("词条助手 · 待预览").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("reader-ai-task").performClick()
                waitFor("ai-confirm-save")
                compose.onNodeWithText("学院的书记员。").assertExists()
                compose.onNodeWithText("全不选").performClick()
                compose.onNodeWithTag("ai-minimize").performClick()
                waitFor("reader-ai-task")
                // 短章中央可能是“阅读下一章”按钮，点正文唤出工具栏。
                compose.onNodeWithText("屋檐下堆着积雪。", substring = true).performTouchInput { click(center) }
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithContentDescription("角色与术语速查").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithContentDescription("角色与术语速查").performClick()
                waitFor("reference-ai-task")
                saveTestScreenshot("reference-ai-resume.png")
                compose.onNodeWithTag("reference-ai-task").performClick()
                compose.onNodeWithTag("ai-confirm-save").assertIsNotEnabled()
                compose.onNodeWithTag("ai-end").performClick()
                compose.onNodeWithText("取消").performClick()
                compose.onNodeWithTag("ai-end").performClick()
                compose.onNodeWithText("结束任务").performClick()
                waitFor("reference-ai")
                compose.runOnIdle {
                    assertNull(controller.referenceAiTask(ref))
                    assertNull(app.store.state.value.readerReferences[ref.key])
                    assertEquals(1, calls.get())
                }
            } finally {
                gate.countDown()
                compose.runOnIdle { task.discard() }
                app.deleteSharedPreferences(prefs)
            }
        }
    }

    @Test fun referenceShortcutStaysInBottomToolbarAndOutOfChapterSearch() = withReader(320.dp, appTheme = "dark",
        initialChapter = "second", document = markedBook(),
        initialSettings = ReaderSettings(prefetchChapters = 0, toolbarTransparency = 0f)) { _, _, resize ->
        val shortcut = compose.onNodeWithContentDescription("角色与术语速查")
        for(width in listOf(320.dp, 288.dp, 270.dp, 390.dp)) {
            compose.runOnIdle { resize(width) }
            shortcut.assertIsDisplayed().assertHasClickAction().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
                .assert(hasAnyAncestor(hasTestTag("reader-bottom-toolbar")))
            compose.onNodeWithContentDescription("下一章").assertIsDisplayed()
            if(width >= 288.dp) {
                val bookmark = compose.onNodeWithContentDescription("本书书签与批注").getUnclippedBoundsInRoot()
                val badge = shortcut.getUnclippedBoundsInRoot()
                val preferences = compose.onNodeWithContentDescription("阅读设置").getUnclippedBoundsInRoot()
                assertTrue(bookmark.right <= badge.left && badge.right <= preferences.left)
                assertEquals(bookmark.top, badge.top)
                assertEquals(badge.top, preferences.top)
            }
            if(width == 320.dp) {
                compose.onNodeWithContentDescription("目录").assertIsDisplayed()
                saveTestScreenshot("reference-toolbar-compact.png")
            }
        }
        saveTestScreenshot("reference-toolbar.png")
        shortcut.performClick()
        compose.onNodeWithText("全部").assertIsSelected()
        compose.onNodeWithText("关闭面板").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("reader-scroll").performTouchInput { click(center) }
        compose.onNodeWithContentDescription("搜索本章").performClick()
        compose.onNodeWithText("整本搜索", substring = true).assertIsDisplayed()
        shortcut.assertDoesNotExist()
        saveTestScreenshot("reference-search.png")
    }

    @Test fun referenceCreatesEditsSearchesAndDeletesWithoutPublishingTerms() = withReader(390.dp, initialChapter = "third",
        initialSettings = ReaderSettings(paginationMode = "scroll", indentSize = 0, prefetchChapters = 0, tapPageTurn = false),
        document = referenceBook()) { app, ref, _ ->
        pressReferenceWord()
        compose.onNodeWithText("新建词条").performClick()
        compose.onNodeWithTag("reference-name").performTextReplacement("露娜")
        compose.onNodeWithTag("reference-original").performTextReplacement("Luna")
        compose.onNodeWithTag("reference-aliases").performScrollTo().performTextReplacement("小露、月亮")
        compose.onNodeWithTag("reference-description").performScrollTo().performTextReplacement("学院的书记员")
        compose.onNodeWithTag("reference-save").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("编辑词条").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("编辑词条").performClick()
        compose.onNodeWithText("组织").performScrollTo().performClick()
        compose.onNodeWithTag("reference-save").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("reference-save").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription("词条列表").performClick()
        compose.onNodeWithTag("reference-search").performTextInput("月亮")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("露娜").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("露娜").performClick()
        val saved = app.store.state.value.readerReferences.getValue(ref.key).single()
        assertEquals(ReferenceKind.Group, saved.kind)
        assertEquals(listOf("小露","月亮"), saved.aliases)
        assertTrue(app.store.state.value.localGlossary(ref).isEmpty())
        compose.onNodeWithContentDescription("删除速查资料").performClick()
        compose.onNodeWithText("删除").performClick()
        compose.waitUntil(10_000) { ref.key !in app.store.state.value.readerReferences }
    }

    @Test fun referenceDirectoryAndAliasPickerShareSavedProfiles() = withReader(390.dp, initialChapter = "third",
        initialSettings = ReaderSettings(paginationMode = "scroll", indentSize = 0, prefetchChapters = 0, tapPageTurn = false),
        document = referenceBook(), reducedMotion = false) { app, ref, _ ->
        app.store.update { state ->
            state.saveLocalGlossary(ref, mapOf("Blue Letter" to GlossaryDraft("蓝色的信", false, null)))
                .updateReference(ref, null, ReaderReference(name = "北方学院", kind = ReferenceKind.Group, description = "镇上最古老的学校"))
                .updateReference(ref, null, ReaderReference(name = "街角书店", kind = ReferenceKind.Place, description = "钟楼对面，旅人落脚的地方"))
                .updateReference(ref, null, ReaderReference(name = "露娜", aliases = listOf("小露"), description = "学院的书记员"))
        }
        pressReferenceWord()
        compose.onNodeWithText("关联已有词条").performClick()
        compose.onNodeWithText("设为别名").assertIsSelected()
        compose.onNodeWithText("露娜").performClick()
        compose.onNodeWithTag("reference-save").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("小露 · Luna").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("关闭速查").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("reader-scroll").performTouchInput { click(center) }
        compose.onNodeWithContentDescription("角色与术语速查").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("蓝色的信").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("全部").assertIsSelected()
        compose.onNodeWithText("本章").assertIsNotSelected()
        saveTestScreenshot("reference-directory.png")
        compose.onNode(hasText("角色") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("露娜").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("北方学院").assertDoesNotExist()
        compose.onNodeWithText("露娜").performClick()
        compose.onNodeWithTag("reference-title").assertTextEquals("露娜")
    }

    private fun referenceReader(block: (NoveliaApplication, BookRef) -> Unit) = withReader(390.dp, initialChapter = "third",
        initialSettings = ReaderSettings(paginationMode = "scroll", indentSize = 0, prefetchChapters = 0, tapPageTurn = false),
        document = referenceBook(), reducedMotion = false) { app, ref, _ -> block(app, ref) }

    @Test fun referenceCategoriesKeepThePanelStableAndReturnToTheSelectedRow() = referenceReader { app, ref ->
        app.store.update { state ->
            (1..14).fold(state.updateReference(ref, null, ReaderReference(name = "北方学院", kind = ReferenceKind.Group))) { saved, index ->
                saved.updateReference(ref, null, ReaderReference(name = "旅人$index", description = "第 ${index} 位来客"))
            }
        }
        compose.onNodeWithContentDescription("角色与术语速查").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("reference-categories").fetchSemanticsNodes().isNotEmpty() }
        fun chip(label: String) = hasText(label) and hasAnyAncestor(hasTestTag("reference-categories"))
        fun layout() = listOf("reference-panel", "reference-search", "reference-categories", "reference-list").map {
            compose.onNodeWithTag(it).getUnclippedBoundsInRoot()
        }
        compose.onNode(chip("全部")).assertIsSelected()
        val bounds = layout()
        fun select(label: String) {
            compose.onNode(chip(label)).assertIsDisplayed().performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(chip(label) and isSelected()).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(bounds, layout())
        }
        val list = compose.onNodeWithTag("reference-list")
        list.performScrollToNode(hasText("旅人1"))
        select("其他")
        compose.onNodeWithText("北方学院").assertIsDisplayed()
        compose.onNodeWithText("旅人1").assertDoesNotExist()
        saveTestScreenshot("reference-category-other.png")
        select("本章")
        compose.onNodeWithText("本章当前位置前没有匹配的词条").assertIsDisplayed()
        select("全部")
        compose.onNodeWithText("旅人14").assertIsDisplayed()
        select("角色")
        list.performScrollToNode(hasText("旅人1"))
        val last = compose.onNodeWithText("旅人1")
        val place = last.getUnclippedBoundsInRoot()
        last.performClick()
        compose.onNodeWithContentDescription("词条列表").performClick()
        compose.onNode(chip("角色")).assertIsSelected()
        assertEquals(place, last.getUnclippedBoundsInRoot())
        select("其他")
        select("角色")
        select("本章")
        compose.onNodeWithContentDescription("关闭速查").performClick()
        compose.onNodeWithTag("reader-scroll").performTouchInput { click(center) }
        compose.onNodeWithContentDescription("角色与术语速查").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(chip("全部") and isSelected()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("旅人14").assertIsDisplayed()
        saveTestScreenshot("reference-category-all.png")
    }

    @Test fun referenceDraftCanBeEditedAndSavedAcrossTheBook() = referenceReader { app, ref ->
        val person = ReaderReference(name = "露娜", original = "Luna", aliases = listOf("小露"), description = "旅人")
        app.store.update { it.updateReference(ref, null, person) }
        pressReferenceWord()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("reference-suggest").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("reference-suggest").performClick()
        compose.onNodeWithTag("reference-description").assertTextContains("露娜是学院的书记员，住在镇上。")
        compose.onNodeWithText("选自第一章 · 初遇").assertIsDisplayed()
        saveTestScreenshot("reference-draft.png")
        compose.onNodeWithText("换一句").performClick()
        compose.onNodeWithTag("reference-description").assertTextContains("小露把一封蓝色的信交给了旅人。")
        compose.onNodeWithTag("reference-description").performTextReplacement("书记员")
        compose.onNodeWithText("从本章起").assertDoesNotExist()
        compose.onNodeWithTag("reference-save").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("书记员").fetchSemanticsNodes().isNotEmpty() }
        val saved = app.store.state.value.readerReferences.getValue(ref.key).single()
        assertEquals("书记员", saved.description)
        assertNull(saved.sinceChapter)
        assertTrue(saved.revisions.isEmpty())
    }

    @Test fun referenceRelationLinksBothProfilesAndKeepsTheCurrentChapter() = referenceReader { app, ref ->
        app.store.update { it.updateReference(ref, null, ReaderReference(name = "艾文", description = "北方学院院长"))
            .updateReference(ref, null, ReaderReference(name = "露娜", original = "Luna", aliases = listOf("小露"),
                description = "负责来信的书记员。")) }
        pressReferenceWord()
        compose.onNodeWithContentDescription("编辑词条").performClick()
        compose.onNodeWithTag("add-reference-relation").performScrollTo().performClick()
        compose.onNodeWithText("艾文").performClick()
        compose.onNodeWithTag("reference-relation-label").performTextReplacement("导师")
        compose.onNodeWithText("添加").performClick()
        compose.onNodeWithTag("reference-save").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("导师 · 艾文").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("第一章 · 初遇").fetchSemanticsNodes().isNotEmpty() }
        saveTestScreenshot("reference-relationship.png")
        compose.onNodeWithText("导师 · 艾文").performClick()
        compose.onNodeWithTag("reference-title").assertTextEquals("艾文")
        compose.onNodeWithText("露娜的导师").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回速查").performClick()
        compose.onNodeWithTag("reference-title").assertTextEquals("露娜")
        compose.onNodeWithContentDescription("关闭速查").performClick()
        assertEquals("third", app.store.state.value.positions[ref.key]?.chapterId)
    }

    @Test fun referenceReadsOnlyEarlierMountedVolumesAndCopiesTheirProfiles() = referenceReader { app, ref ->
        val previous = BookRef("local", "earlier-volume")
        val next = BookRef("local", "later-volume")
        val parent = BookRef("local-series", "letters")
        app.store.saveDocument(LocalDocument(previous.id, "第一卷", "txt", listOf(
            LocalChapter("first", "序章", listOf("Luna 住在钟楼附近。")))))
        app.store.saveDocument(LocalDocument(next.id, "第三卷", "txt", listOf(
            LocalChapter("first", "秘密", listOf("Luna 的未来。")))))
        val volumes = listOf(previous, ref, next)
        val books = listOf(SavedBook(BookCard(parent, "冬夜来信"), volumeOrder = volumes.map { it.key })) +
            volumes.mapIndexed { i, v -> SavedBook(BookCard(v, "第${i + 1}卷"), parentWenkuKey = parent.key) }
        app.store.update { it.copy(books = books).updateReference(previous, null, ReaderReference(name = "露娜", original = "Luna",
            description = "与旅人同行的少女", sinceChapter = "first")) }
        pressReferenceWord()
        compose.onNodeWithText("来自《第1卷》").assertIsDisplayed()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("第1卷 · 序章").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("第3卷 · 秘密").assertDoesNotExist()
        saveTestScreenshot("reference-earlier.png")
        compose.onNodeWithContentDescription("编辑词条").performClick()
        compose.onNodeWithTag("reference-description").performScrollTo().performTextReplacement("本卷的新身份")
        compose.onNodeWithTag("reference-save").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("本卷的新身份").fetchSemanticsNodes().isNotEmpty() }
        val data = app.store.state.value.readerReferences
        assertEquals("与旅人同行的少女", data.getValue(previous.key).single().description)
        assertNull(data.getValue(ref.key).single().sinceChapter)
    }

    @Test fun referenceLookupUsesLatestIdentityButLimitsQuotesAndHistoryToReadText() = referenceReader { app, ref ->
        val later = ReaderReference(name = "新身份", original = "Luna", aliases = listOf("新别名"), description = "新简介")
        val row = ReaderReference(name = "露娜", original = "Luna", description = "书记员", revisions = mapOf("future" to later.profile()),
            quotes = listOf(ReferenceQuote("future", "未来", 0, "未读章节摘录"), ReferenceQuote("third", "重逢", 4, "本章后文摘录")))
        app.store.update { it.updateReference(ref, null, row) }
        pressReferenceWord()
        compose.onNodeWithTag("reference-title").assertTextEquals("新身份")
        compose.onNodeWithText("新简介").assertExists()
        compose.onNodeWithText("我的摘录").assertDoesNotExist()
        compose.onNodeWithText("未来秘密", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("词条列表").performClick()
        compose.onNodeWithTag("reference-search").performTextInput("新别名")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("新身份").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("新身份").assertIsDisplayed()
        compose.onNodeWithText("露娜").assertDoesNotExist()
    }

    @Test fun referenceMultiParagraphExcerptRemembersItsEndBeforeSaving() = referenceReader { app, ref ->
        app.store.update { it.updateReference(ref, null, ReaderReference(name = "旅人")) }
        compose.onNodeWithText("新年的第一天", substring = true).performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithTag("reader-selection-text").performTextInputSelection(androidx.compose.ui.text.TextRange(0, 3))
        repeat(2) { chooseParagraphTool("延伸到下一段") }
        chooseParagraphTool("角色与术语速查")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("reference-list").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("旅人").performClick()
        compose.onNodeWithTag("reference-save").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("我的摘录").fetchSemanticsNodes().isNotEmpty() }
        val quote = app.store.state.value.readerReferences.getValue(ref.key).single().quotes.single()
        assertEquals(0, quote.paragraph)
        assertEquals(2, quote.endParagraph)
        assertEquals("新年的第一天。\n\n远处传来钟声。\n\n街角的灯亮起来了。", quote.text)
    }

    @Test fun referenceAppendsSelectedQuoteToAPrivateGlossaryEntry() = withReader(390.dp, initialChapter = "third",
        document = referenceBook()) { app, ref, _ ->
        val glossary = mapOf("Luna" to GlossaryDraft("露娜", false, null))
        app.store.update { it.saveLocalGlossary(ref, glossary) }
        compose.onNodeWithText("Luna 推开", substring = true).performSemanticsAction(SemanticsActions.OnLongClick)
        val quote = "Luna 推开了书店的门。"
        compose.onNodeWithTag("reader-selection-text").performTextInputSelection(androidx.compose.ui.text.TextRange(0, quote.length))
        chooseParagraphTool("角色与术语速查")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("reference-list").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("露娜").performClick()
        compose.onNodeWithTag("reference-save").performClick()
        compose.waitUntil(10_000) { app.store.state.value.readerReferences[ref.key]?.size == 1 }
        val entry = app.store.state.value.readerReferences.getValue(ref.key).single()
        assertEquals(quote, entry.quotes.single().text)
        assertEquals("third", entry.quotes.single().chapterId)
        assertEquals(3, entry.quotes.single().paragraph)
        assertEquals(glossary, app.store.state.value.localGlossary(ref))
        compose.waitUntil(10_000) { compose.onAllNodesWithText("我的摘录").fetchSemanticsNodes().isNotEmpty() }
        saveTestScreenshot("reference-quote.png")
    }

    @Test fun narrowEInkCalloutAddsOriginalDirectlyToTheBookTable() = withReader(300.dp, eInk = true, reducedMotion = false,
        initialSettings = ReaderSettings(paginationMode = "scroll", indentSize = 0, eInkMode = true, tapPageTurn = false),
        document = LocalDocument("eink-term", "批注测试", "txt", listOf(LocalChapter("first", "第一章",
            listOf("第一段", "第二段", "第三段", "alpha beta gamma", "第五段"))))) { app, ref, resize ->
        val body = compose.onNodeWithText("alpha beta gamma", substring = true)
        body.performTouchInput { longClick(Offset(8.dp.toPx(), centerY)) }
        val labels = listOf("划线颜色", "划线", "写批注", "对照", "查词翻译", "书内工具", "取消选文")
        fun assertRows(vararg sizes: Int) {
            val buttons = labels.map { label ->
                val button = compose.onNodeWithContentDescription(label, substring = label == "划线颜色")
                button.assertIsDisplayed().assertIsEnabled().assertHasClickAction()
                    .assertTouchWidthIsEqualTo(48.dp).assertTouchHeightIsEqualTo(48.dp)
                button.getUnclippedBoundsInRoot()
            }
            assertEquals(sizes.toList(), buttons.groupBy { it.top }.values.map { it.size })
            assertTrue(buttons.zipWithNext().all { (a, b) ->
                if (a.top == b.top) a.right <= b.left else a.bottom <= b.top
            })
        }
        assertRows(4, 3)
        saveTestScreenshot("reader-eink-glossary-callout.png")
        compose.onNodeWithText("角色与术语速查").assertDoesNotExist()
        compose.onNodeWithText("加入本地术语表").assertDoesNotExist()
        compose.onNodeWithText("延伸到上一段").assertDoesNotExist()
        compose.onNodeWithText("延伸到下一段").assertDoesNotExist()
        compose.runOnIdle { resize(390.dp) }
        assertRows(7)
        compose.runOnIdle { resize(260.dp) }
        assertRows(4, 3)
        val tools = compose.onNodeWithContentDescription("书内工具")
        tools.performTouchInput { longClick() }
        compose.onNodeWithText("书内工具").assertIsDisplayed()
        compose.onNodeWithText("加入本地术语表").assertDoesNotExist()
        assertTrue(app.store.state.value.localGlossary(ref).isEmpty())
        tools.performClick()
        compose.onNodeWithText("角色与术语速查").assertIsDisplayed()
        compose.onNodeWithText("加入本地术语表").assertIsDisplayed().performClick()
        // 词条先发布到内存，写盘完成后才会收起选文浮层。
        compose.waitUntil(10_000) {
            "alpha" in app.store.state.value.localGlossary(ref) &&
                compose.onAllNodesWithTag("reader-annotation-callout").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag("reader-annotation-callout").assertDoesNotExist()
        assertEquals("", app.store.state.value.localGlossary(ref).getValue("alpha").translation)
        assertTrue(app.store.state.value.notes.none { it.key == ref.key })
    }

    private fun checkBodyMark(mode: String) = withReader(390.dp, initialSettings = ReaderSettings(
        paginationMode = mode, theme = "paper", indentSize = 0, prefetchChapters = 0, showPageButtons = false, tapPageTurn = false),
        document = LocalDocument("body-mark-$mode", "批注手势测试", "txt", listOf(LocalChapter("first", "第一章",
            listOf("第一段", "第二段", "第三段", "alpha beta gamma", "第五段"))))) { app, ref, _ ->
        val body = compose.onNodeWithText("alpha beta gamma", substring = true)
        fun pressWord() = body.performTouchInput { longClick(Offset(8.dp.toPx(), centerY)) }
        pressWord()
        val callout = compose.onNodeWithTag("reader-annotation-callout")
        val cardBounds = callout.getUnclippedBoundsInRoot()
        val bodyBounds = body.getUnclippedBoundsInRoot()
        val gap = if (cardBounds.bottom <= bodyBounds.top) bodyBounds.top - cardBounds.bottom else cardBounds.top - bodyBounds.bottom
        assertTrue("批注卡应紧邻选文并避开手柄", gap in 0.dp..32.dp)
        val surface = callout.captureToImage().toPixelMap()
        val paper = androidx.compose.ui.graphics.Color(0xFFDED2B8)
        assertTrue("浮层应使用纸张主题的工具栏底色", (0 until surface.height).any { y ->
            (0 until surface.width).count { x -> surface[x, y] == paper } > surface.width / 3
        })
        if (mode == "scroll") {
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            body.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            body.performTouchInput {
                val y = layout.getLineBottom(0) - 5.dp.toPx()
                swipe(Offset(layout.getBoundingBox(4).right + 5.dp.toPx(), y),
                    Offset(layout.getBoundingBox(9).right + 5.dp.toPx(), y))
            }
        }
        compose.onNodeWithContentDescription("划线颜色", substring = true).performClick()
        compose.onNodeWithText("蓝色").performClick()
        compose.onNodeWithContentDescription("划线").performClick()
        val saved = compose.runOnIdle { app.store.state.value.notes.single { it.key == ref.key } }
        assertEquals(if (mode == "scroll") "alpha beta" else "alpha", saved.quote)
        assertEquals(cc.novelia.app.data.model.NoteColor.Blue, saved.markColor)
        val pixels = body.captureToImage().toPixelMap()
        assertTrue("正文应显示保存的蓝色划线", (0 until pixels.height).any { y ->
            (0 until pixels.width).count { x -> pixels[x, y].let { it.blue > it.red + .25f && it.blue > it.green + .12f } } >= 4
        })
        pressWord()
        compose.onNodeWithContentDescription("划线颜色，蓝色").performClick()
        compose.onNodeWithText("玫红").performClick()
        compose.onNodeWithContentDescription("写批注").performClick()
        compose.onNodeWithText("笔记内容").performTextInput("回读")
        compose.onNodeWithText("保存笔记").performClick()
        compose.runOnIdle {
            val updated = app.store.state.value.notes.single { it.key == ref.key }
            assertEquals(saved.id, updated.id)
            assertEquals("回读", updated.text)
            assertEquals(cc.novelia.app.data.model.NoteColor.Rose, updated.markColor)
        }
        compose.onNodeWithContentDescription("取消选文").performTouchInput { click() }
        callout.assertDoesNotExist()
        pressWord()
        val preview = compose.onNode(hasText("回读") and hasAnyAncestor(hasTestTag("reader-annotation-callout")))
        preview.assertIsDisplayed().performClick()
        compose.onNodeWithText("笔记内容").assertTextContains("回读").performTextReplacement("放弃的修改")
        compose.onNodeWithText("取消").performClick()
        preview.assertIsDisplayed()
        compose.runOnIdle { assertEquals("回读", app.store.state.value.notes.single { it.id == saved.id }.text) }
        val viewport = compose.onNodeWithTag(if (mode == "scroll") "reader-scroll" else "reader-page")
        fun tapMargin() = viewport.performTouchInput { click(Offset(2.dp.toPx(), centerY)) }
        tapMargin()
        callout.assertDoesNotExist()
        compose.onNodeWithTag("reader-top-toolbar").assertDoesNotExist()
        tapMargin()
        compose.onNodeWithTag("reader-top-toolbar").assertIsDisplayed()
    }

    @Test fun allReadingModesOpenTheCurrentChaptersIllustrations() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bytes = context.resources.openRawResource(cc.novelia.app.R.drawable.midori_reading).use { it.readBytes() }
        val hash = "a".repeat(64)
        val marker = "novelia-image:$hash"
        val document = LocalDocument("illustration-gallery-ui", "插图读本", "epub",
            listOf(LocalChapter("first", "插图章", listOf(marker, "两张插图之间的正文", marker))),
            images = mapOf(hash to java.util.Base64.getEncoder().encodeToString(bytes)))
        withReader(390.dp, document = document) { app, _, _ ->
            for (mode in listOf("scroll", "auto", "row")) {
                compose.runOnIdle { app.store.update { it.copy(reader = it.reader.copy(paginationMode = mode)) } }
                val body = if (mode == "scroll") "reader-scroll" else "reader-page"
                compose.waitUntil(15_000) { compose.onAllNodesWithTag(body).fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithContentDescription("小说插图").fetchSemanticsNodes().isNotEmpty() }
                compose.onAllNodesWithContentDescription("小说插图").onFirst().performSemanticsAction(SemanticsActions.OnLongClick)
                compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("下一张插图").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithContentDescription("下一张插图").performClick()
                compose.onNodeWithText("插图  2 / 2").assertExists()
                compose.onNodeWithContentDescription("关闭插图").performClick()
                compose.onNodeWithTag(body).assertExists()
            }
        }
    }

    @Test fun longPressCanShareNonAdjacentParagraphsInOneCard() = withReader(390.dp, document = LocalDocument(
        "multi-share-ui", "测试读本", "txt", listOf(LocalChapter("first", "第一章", listOf("第一段正文。", "第二段正文。", "第三段正文。".repeat(40))))),
    ) { _, _, _ ->
        compose.onNodeWithText("第二段正文。", substring = true).performSemanticsAction(SemanticsActions.OnLongClick) { it() }
        compose.onNodeWithText("分享").performClick()
        compose.onNodeWithText("选择多段").assertIsDisplayed().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("第一段正文。").fetchSemanticsNodes().any { it.config.contains(SemanticsProperties.ToggleableState) } }
        compose.onNode(hasText("第三段正文。", substring = true) and isToggleable()).performClick().assertIsOn()
        compose.onNode(hasText("第一段正文。") and isToggleable()).performClick().assertIsOn()
        compose.onNode(hasText("第二段正文。") and isToggleable()).performClick().assertIsOff()
        compose.onNodeWithText("预览长图 · 2 段").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("分享图片预览").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("下一张").assertDoesNotExist()
        compose.onNodeWithContentDescription("分享图片预览").performTouchInput { swipeUp() }
        compose.onNodeWithText("保存图片").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithContentDescription("关闭").performClick()
    }

    @Test fun directoryAndTextKeepTheirStateAcrossWideAndCompactLayouts() = withReader(1024.dp) { app, ref, resize ->
        compose.onNodeWithTag("reader-wide-layout").assertExists()
        compose.onNodeWithTag("reader-toc-chapter-first").assertIsSelected()
        compose.onNodeWithTag("reader-toc-query").performTextReplacement("第二")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("reader-toc-chapter-first").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("reader-scroll").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 950f) }
        compose.waitUntil(10_000) { (app.store.state.value.positions[ref.key]?.textOffset ?: 0) > 0 }
        val before = app.store.state.value.positions.getValue(ref.key)
        compose.runOnIdle { resize(390.dp) }
        compose.onNodeWithTag("reader-compact-layout").assertExists()
        compose.onNodeWithTag("reader-toc-pane").assertDoesNotExist()
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.let { it.index == before.index && it.textOffset == before.textOffset } == true }
        compose.onNodeWithText("目录", substring = true).performClick()
        compose.onNodeWithTag("reader-toc-query").assertTextContains("第二")
        compose.onNodeWithText("关闭面板").performClick()
        compose.runOnIdle { resize(1024.dp) }
        compose.onNodeWithTag("reader-toc-query").assertTextContains("第二")
        compose.onNodeWithTag("reader-toc-chapter-second").performClick()
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.chapterId == "second" }
        compose.onNodeWithTag("reader-toc-chapter-second").assertIsSelected()
        compose.onNodeWithTag("reader-toc-query").assertTextContains("第二")
        compose.onNodeWithContentDescription("定位当前").performClick()
        compose.onNodeWithTag("reader-toc-chapter-second").assertIsDisplayed()
    }

    @Test fun splitEpubRestoresContinuationAndPagesBackAcrossPlateWithOneCounter() {
        val image = "novelia-image:" + "a".repeat(64)
        val book = LocalDocument("split-epub-ui", "测试读本", "epub", listOf(
            LocalChapter("first", "第一章", listOf("开头正文。")),
            LocalChapter("plate", "卷名", listOf(image)),
            LocalChapter("resume", "章节", listOf("插图后的正文。")),
            LocalChapter("second", "第二章", listOf("下一章正文。")),
        ), epubContinuations = mapOf("plate" to "first", "resume" to "first"))
        val settings = ReaderSettings(paginationMode = "auto", tapPageTurn = false, showPageButtons = true,
            showReadingStatusBar = true, readingStatusItems = listOf("chapter", "pages"))
        withReader(390.dp, initialChapter = "resume", document = book, initialSettings = settings) { app, ref, _ ->
            compose.onAllNodesWithText("章节").assertCountEquals(0)
            fun awaitPage(counter: String, id: String) {
                compose.waitUntil(15_000) {
                    compose.onAllNodes(hasTestTag("reader-page-counter") and hasText(counter)).fetchSemanticsNodes().isNotEmpty() &&
                        app.store.state.value.positions[ref.key]?.chapterId == id
                }
                compose.onNodeWithTag("reader-status-chapter-title").assertTextEquals("第一章")
            }
            awaitPage("3 / 3", "resume")
            fun tapPage(index: Int) = compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("reader-page-buttons")))[index].performClick()
            tapPage(0)
            awaitPage("2 / 3", "plate")
            tapPage(0)
            awaitPage("1 / 3", "first")
            tapPage(1)
            awaitPage("2 / 3", "plate")
        }
    }

    @Test fun epubDirectoryJumpsToDistinctAnchorsInTheReaderAndBookDetails() {
        fun body(id: String, title: String, anchors: Map<String, Int>) = LocalChapter(id, title,
            List(32) { index -> "$title 正文第 ${index + 1} 段。".repeat(18) },
            LocalReadingContent(anchors = anchors))
        val document = LocalDocument("epub-toc-anchors-test", "目录锚点测试", "epub", listOf(
            body("first", "第一章", mapOf("one" to 0, "two" to 12)),
            body("second", "第二章", mapOf("three" to 9)),
        ), epubNavigation = listOf(
            EpubNavigationEntry("第一部", null, 0),
            EpubNavigationEntry("小节二", EpubLinkTarget("first", "two"), 1),
            EpubNavigationEntry("小节一", EpubLinkTarget("first", "one"), 1),
            EpubNavigationEntry("小节三", EpubLinkTarget("second", "three"), 1),
        ))
        lateinit var controller: AppController
        withReader(390.dp, onController = { controller = it }, document = document) { app, ref, _ ->
            fun awaitAnchor(chapter: String, source: Int) {
                compose.waitUntil(10_000) {
                    app.store.state.value.positions[ref.key]?.let { it.chapterId == chapter && it.sourceParagraph == source } == true
                }
            }
            fun openReaderDirectory() = compose.onNodeWithText("目录", substring = true).performClick()
            fun openSection(title: String) {
                val row = hasText(title) and hasClickAction()
                compose.waitUntil(10_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
                compose.onNode(row).performClick()
            }
            fun assertSectionOrder(first: String, second: String) {
                fun top(title: String) = compose.onNode(hasText(title) and hasClickAction()).fetchSemanticsNode().boundsInRoot.top
                assertTrue("$first 应排在 $second 前面", top(first) < top(second))
            }
            openReaderDirectory()
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("reader-toc-list").fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("reader-toc-list"))).performScrollToIndex(0)
            compose.onNodeWithText("第一部").assertIsDisplayed()
            assertSectionOrder("小节二", "小节一")
            compose.onNodeWithText("按实际阅读顺序", substring = true).assertDoesNotExist()
            compose.onNodeWithText("关闭面板").performClick()
            compose.onNodeWithContentDescription("阅读设置").performClick()
            compose.onNodeWithText("界面").performClick()
            compose.onNodeWithText("按实际阅读顺序排序").performScrollTo().assertIsOff().performClick().assertIsOn()
            compose.onNodeWithText("关闭面板").performClick()
            openReaderDirectory()
            compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("reader-toc-list"))).performScrollToIndex(0)
            assertSectionOrder("小节一", "小节二")
            openSection("小节二")
            awaitAnchor("first", 12)
            openReaderDirectory()
            compose.onNode(hasText("小节二") and hasClickAction()).assertIsSelected()
            openSection("小节三")
            awaitAnchor("second", 9)
            compose.runOnIdle { controller.showBookDetails(ref) }
            compose.waitUntil(10_000) { compose.onAllNodesWithText("目录 4").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("目录 4").performClick()
            compose.onNodeWithText("按实际阅读顺序", substring = true).assertDoesNotExist()
            assertSectionOrder("小节一", "小节二")
            openSection("小节二")
            awaitAnchor("first", 12)
        }
    }

    @Test fun failedEndPullPreservesTheChapterAndRetriesAfterTheFileRecovers() = verifyFailedPull(eInk = false)

    @Test fun eInkFailedEndPullCanBeDismissedAndRetriedWithoutLosingText() = verifyFailedPull(eInk = true)

    private fun verifyFailedPull(eInk: Boolean) = withReader(390.dp, eInk) { app, ref, _ ->
        val index = app.store.documentIndex(ref.id)
        val file = File(app.store.documentsDir, "${ref.id}-chapters/${index.chapterFiles.getValue("second")}.json")
        val original = file.readBytes()
        try {
            file.writeText("interrupted test fixture", Charsets.UTF_8)
            compose.onNodeWithTag("reader-scroll").performTouchInput { click(center) }
            compose.onNodeWithTag("reader-top-toolbar").assertDoesNotExist()
            compose.onNodeWithTag("reader-scroll").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
            compose.waitForIdle()
            val before = scrollPosition()
            val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            compose.onNodeWithTag("reader-scroll").performTouchInput {
                down(center); moveBy(Offset(0f, -100f * density), delayMillis = 250); up()
            }
            compose.waitUntil(10_000) { compose.onAllNodesWithText("章节加载失败，仍在当前章").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("本章完").assertIsDisplayed()
            assertEquals(before, scrollPosition(), .001f)
            assertEquals("first", app.store.state.value.positions[ref.key]?.chapterId)
            if(eInk) {
                compose.onNodeWithText("继续阅读").performClick()
                compose.onNodeWithTag("reader-chapter-load-status").assertDoesNotExist()
                assertEquals(before, scrollPosition(), .001f)
                compose.onNodeWithText("阅读下一章").performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithText("章节加载失败，仍在当前章").fetchSemanticsNodes().isNotEmpty() }
            }
            file.writeBytes(original)
            compose.onNodeWithText("重试加载章节").performClick()
            compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.chapterId == "second" }
            compose.onNodeWithText("恢复后的下一章正文。", substring = true).assertIsDisplayed()
            compose.onNodeWithTag("reader-chapter-load-status").assertDoesNotExist()
            compose.onNodeWithTag("reader-top-toolbar").assertDoesNotExist()
        } finally { file.writeBytes(original) }
    }

    private fun scrollPosition(): Float = compose.onNodeWithTag("reader-scroll").fetchSemanticsNode()
        .config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun withReader(initialWidth: Dp, eInk: Boolean = false, initialChapter: String = "first", onController: (AppController) -> Unit = {},
        document: LocalDocument? = null, initialSettings: ReaderSettings? = null, appTheme: String = "light", reducedMotion: Boolean = true,
        block: (NoveliaApplication, BookRef, (Dp) -> Unit) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val previous = app.store.state.value
        val ref = BookRef("local", document?.id ?: "adaptive-reader-regression")
        var width by mutableStateOf(initialWidth)
        lateinit var controller: AppController
        try {
            app.store.saveDocument(document ?: LocalDocument(ref.id, "阅读布局测试", "txt", listOf(
                LocalChapter("first", "第一章 林间", List(12) { paragraph -> "第${paragraph + 1}段，沿着森林小路走向远处的小镇。".repeat(80) }),
                LocalChapter("second", "第二章 归途", listOf("恢复后的下一章正文。"))
            ) + (3..100).map { LocalChapter("extra-$it", "续章 $it", listOf("续章正文 $it")) }))
            app.store.update { it.copy(reader = initialSettings ?: ReaderSettings(paginationMode = "scroll", width = 900f, eInkMode = eInk, showPageButtons = false, prefetchChapters = 0),
                reducedMotion = reducedMotion, historyPaused = false, notes = it.notes.filterNot { note -> note.key == ref.key }, positions = it.positions - ref.key, bookSettings = it.bookSettings - ref.key) }
            compose.setContent {
                NoveliaTheme(appTheme) {
                    AppInteractionMode(eInk, reducedMotion) {
                        val nav = rememberNavController()
                        val scope = rememberCoroutineScope()
                        val snackbar = remember { SnackbarHostState() }
                        controller = remember(nav, scope, snackbar) { AppController(app, nav, scope, snackbar) }
                        Box(Modifier.fillMaxSize().wrapContentWidth(Alignment.Start, unbounded = true).requiredWidth(width)) {
                            NavHost(nav, startDestination = "home") {
                                composable("home") { Text("测试书架") }
                                composable("book/{provider}/{id}") { entry ->
                                    BookScreen(controller, BookRef(entry.arguments?.getString("provider").orEmpty(), entry.arguments?.getString("id").orEmpty()))
                                }
                                composable("reader/{provider}/{book}/{chapter}") { entry ->
                                    ReaderScreen(controller, BookRef(entry.arguments?.getString("provider").orEmpty(), entry.arguments?.getString("book").orEmpty()), entry.arguments?.getString("chapter").orEmpty())
                                }
                            }
                            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
            }
            compose.runOnIdle { controller.read(ref, initialChapter) }
            compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.chapterId == initialChapter }
            compose.waitForIdle()
            onController(controller)
            block(app, ref) { width = it }
        } finally {
            compose.runOnIdle { controller.back() }
            app.store.update { previous }
        }
    }
}
