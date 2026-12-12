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
import cc.novelia.app.ui.theme.NoveliaTheme
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class BookOfflineCardTest {
    @get:Rule val compose = createComposeRule()

    @Test fun sparseCoverageUpdatesAndFillOffersOnlyTheGap() = withCard(false) { app, ref ->
        compose.onNodeWithText("75%").assertIsDisplayed()
        compose.onNodeWithText("从当前章起连续可读 1 章").assertIsDisplayed()
        saveTestScreenshot("chapter-coverage.png")
        compose.onNodeWithText("补齐缺失章节").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("补齐 1 章").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("第 3 章").assertIsDisplayed()
        compose.onNodeWithText("关闭").performClick()
        app.store.cacheChapter(ref, "c", Chapter(paragraphs = listOf("后来缓存的正文")))
        compose.waitUntil(5_000) { compose.onAllNodesWithText("100%").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("从当前章起连续可读 3 章").assertIsDisplayed()
        compose.onNodeWithText("管理缓存").assertIsDisplayed()
    }

    @Test fun savedTaskIsDiscoverableFromDetailsAndClearingItUpdatesTheCard() = withCard(true) { app, ref ->
        compose.onNodeWithText("查看缓存任务").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("补齐剩余 1 章").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("关闭").performClick()
        app.store.clearChapterCache(ref)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("已缓存 0 / 4 章 · 缺失 4 章").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("查看缓存任务").assertDoesNotExist()
        compose.onNodeWithText("补齐缺失章节").assertIsDisplayed()
    }

    private fun withCard(saved: Boolean, verify: (NoveliaApplication, BookRef) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("syosetu", "coverage-${UUID.randomUUID()}")
        val ids = listOf("a", "b", "c", "d")
        val detail = WebDetail(toc = ids.map { TocItem(chapterId = it) })
        try {
            listOf("a", "b", "d").forEach { app.store.cacheChapter(ref, it, Chapter(paragraphs = listOf("正文"))) }
            if(saved) app.store.savePendingChapters(ChapterCacheKey(ref, app.session.capture()),
                app.store.chapterGeneration(ref), ChapterCheckpoint(ids, true))
            compose.setContent { NoveliaTheme("light") {
                val c = AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() })
                Box(Modifier.statusBarsPadding()) { BookOfflineCard(c, ref, detail, "b") }
            } }
            val action = if(saved) "查看缓存任务" else "补齐缺失章节"
            compose.waitUntil(5_000) { compose.onAllNodes(hasText(action) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("已缓存 3 / 4 章 · 缺失 1 章").assertIsDisplayed()
            verify(app, ref)
        } finally { app.store.clearChapterCache(ref) }
    }
}
