package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.chapters.ChapterCacheKey
import cc.novelia.app.data.chapters.ChapterCheckpoint
import cc.novelia.app.data.model.*
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BookOfflineCardTest {
    @get:Rule val compose = createComposeRule()

    @Test fun sparseCoverageUpdatesAndFillOffersOnlyTheGap() = withCard(false) { app, ref ->
        compose.onNodeWithText("75%").assertIsDisplayed()
        compose.onNodeWithText("从当前章起连续可读 1 章").assertIsDisplayed()
        compose.onNodeWithText("选择范围").performClick()
        compose.onNodeWithTag("cache-first").assertTextContains("2")
        compose.onNodeWithText("关闭").performClick()
        compose.onNodeWithText("补齐缺失章节").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("补齐 1 章").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("第 3 章").assertIsDisplayed()
        compose.onNodeWithText("关闭").performClick()
        app.store.cacheChapter(ref, "c", Chapter(paragraphs = listOf("后来缓存的正文")))
        compose.waitUntil(5_000) { compose.onAllNodesWithText("100%").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("从当前章起连续可读 3 章").assertIsDisplayed()
        compose.onNodeWithText("管理缓存").assertIsDisplayed()
    }

    @Test fun savedTaskIsDiscoverableFromContentsAndClearingItUpdatesTheCard() = withCard(true) { app, ref ->
        compose.onNodeWithText("查看缓存任务").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("补齐剩余 1 章").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("关闭").performClick()
        app.store.clearChapterCache(ref)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("已缓存 0 / 4 章 · 缺失 4 章").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("查看缓存任务").assertDoesNotExist()
        compose.onNodeWithText("补齐缺失章节").assertIsDisplayed()
    }

    @Test fun bookShowsOneScrollingCardInContentsAndLocatesTheRightChapterInBothOrders() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("syosetu", "toc-offline-${UUID.randomUUID()}")
        val titles = listOf("雨后的站台", "列车驶离", "远方的灯火", "迟来的回信", "归途")
        val detail = WebDetail(titleZh = "山间的末班车", introductionZh = "故事从一座小站开始。",
            lastReadChapterId = "21", toc = (1..50).map { n ->
                TocItem(titleZh = "第 $n 章" + (titles.getOrNull(n - 1)?.let { " · $it" } ?: ""), chapterId = "$n")
            })
        try {
            listOf("1", "2", "4", "21", "22").forEach {
                app.store.cacheChapter(ref, it, Chapter(novelTitleZh = detail.title, paragraphs = listOf("正文")))
            }
            compose.setContent { NoveliaTheme("light") { AppInteractionMode(false, true) {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()).also {
                    it.uiResults.webDetails.put(it.detailKey("novel/${ref.key}"), detail)
                } }
                BookScreen(c, ref)
            } } }
            compose.waitUntil(10_000) { compose.onAllNodesWithText("目录 50").fetchSemanticsNodes().isNotEmpty() }
            val card = hasTestTag("book-offline-card")
            val list = hasTestTag("book-toc-list")
            compose.onNode(card and !hasAnyAncestor(list)).assertDoesNotExist()
            compose.onNodeWithText("目录 50").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("从当前章起连续可读 2 章").fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(card and hasAnyAncestor(list)).assertIsDisplayed()
            compose.onNodeWithText("缓存章节").assertDoesNotExist()
            compose.onNodeWithText("清理缓存").assertDoesNotExist()
            saveTestScreenshot("chapter-coverage.png")
            fun assertLocated() {
                compose.onNodeWithText("定位当前").performClick()
                compose.waitForIdle()
                val row = compose.onNode(hasText("第 21 章") and hasAnyAncestor(list)).assertIsDisplayed()
                assertEquals(compose.onNode(list).getUnclippedBoundsInRoot().top, row.getUnclippedBoundsInRoot().top)
                compose.onNode(card).assertIsNotDisplayed()
            }
            assertLocated()
            compose.onNodeWithText("正序").performClick()
            assertLocated()
            compose.onNode(list).performScrollToIndex(0)
            compose.onNodeWithText("搜索章节").performTextInput("迟来的回信")
            compose.waitUntil(5_000) { compose.onAllNodes(card).fetchSemanticsNodes().isEmpty() }
            compose.onNode(hasText("第 4 章 · 迟来的回信") and hasAnyAncestor(list)).assertIsDisplayed()
            compose.onNodeWithText("搜索章节").performTextClearance()
            compose.waitUntil(5_000) { compose.onAllNodes(card).fetchSemanticsNodes().isNotEmpty() }
        } finally { app.store.clearChapterCache(ref) }
    }

    private fun withCard(saved: Boolean, verify: (NoveliaApplication, BookRef) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("syosetu", "coverage-${UUID.randomUUID()}")
        val ids = listOf("a", "b", "c", "d")
        val detail = WebDetail(toc = ids.map { TocItem(titleZh = "章节 $it", chapterId = it) })
        try {
            listOf("a", "b", "d").forEach { app.store.cacheChapter(ref, it, Chapter(paragraphs = listOf("正文"))) }
            if(saved) app.store.savePendingChapters(ChapterCacheKey(ref, app.session.capture()),
                app.store.chapterGeneration(ref), ChapterCheckpoint(ids, true))
            compose.setContent { NoveliaTheme("light") {
                val c = AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() })
                Box(Modifier.statusBarsPadding()) { TocPanel(c, ref, detail.toc, "b", detail = detail) {} }
            } }
            val action = if(saved) "查看缓存任务" else "补齐缺失章节"
            compose.waitUntil(5_000) { compose.onAllNodes(hasText(action) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("已缓存 3 / 4 章 · 缺失 1 章").assertIsDisplayed()
            verify(app, ref)
        } finally { app.store.clearChapterCache(ref) }
    }
}
