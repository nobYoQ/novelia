package cc.novelia.app.ui.settings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.cache.CachedChapterEntry
import cc.novelia.app.data.chapters.chapterNetworkAllowed
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.ui.book.BookScreen
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.reader.ReaderScreen
import cc.novelia.app.ui.reader.CachedChapterList
import cc.novelia.app.ui.reader.cachedChapterDestinations
import cc.novelia.app.ui.theme.NoveliaTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class LegacyChapterReadingTest {
    @get:Rule val compose = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
    private val ref = BookRef("syosetu", "legacy-${UUID.randomUUID()}")

    private fun show(start: String) {
        compose.setContent { NoveliaTheme("light") {
            val nav = rememberNavController()
            val scope = rememberCoroutineScope()
            val c = remember(nav) { AppController(app, nav, scope, SnackbarHostState()) }
            NavHost(nav, startDestination = start) {
                composable("book") { BookScreen(c, ref) }
                composable("chapter-cache") { ChapterCacheScreen(c) }
                composable("reader/{provider}/{id}/{chapter}") { entry ->
                    ReaderScreen(c, ref, requireNotNull(entry.arguments?.getString("chapter")))
                }
                cachedChapterDestinations(c)
            }
        } }
    }

    private fun waitFor(text: String) = compose.waitUntil(15_000) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun missingDirectoryCanOpenAndSwitchRealChaptersFromRawLegacyFiles() {
        runBlocking { app.initialization.await() }
        assumeFalse(chapterNetworkAllowed(app, false))
        val previous = app.store.state.value
        val first = app.store.chapterFile(ref, "one")
        val second = app.store.chapterFile(ref, "two")
        try {
            app.store.update { it.copy(readerTapTutorialSeen = true, reader = ReaderSettings(paginationMode = "scroll", prefetchChapters = 0)) }
            first.writeText(appJson.encodeToString(Chapter(titleZh = "旧第一章", novelTitleZh = "旧版作品", nextId = "two", paragraphs = listOf("第一份旧正文"))))
            second.writeText(appJson.encodeToString(Chapter(titleZh = "旧第二章", novelTitleZh = "旧版作品", prevId = "one", paragraphs = listOf("第二份旧正文"))))
            show("book")
            waitFor("本机已缓存 · 2 章")
            compose.onNodeWithText("旧第一章").performClick()
            waitFor("第一份旧正文")
            if(compose.onAllNodesWithTag("reader-hide-wide-toc").fetchSemanticsNodes().isEmpty()) {
                compose.onNodeWithText("目录", substring = true).performClick()
            }
            waitFor("本机已缓存 · 2 章")
            compose.onNodeWithText("旧第二章").performClick()
            waitFor("第二份旧正文")
        } finally {
            app.store.clearChapterCache(ref)
            app.store.update { previous }
        }
    }

    @Test fun unidentifiedIsolatedFileOpensWithoutInventingABookOrChapterId() {
        runBlocking { app.initialization.await() }
        val file = app.store.chapterFile(ref, "isolated")
        try {
            file.writeText(appJson.encodeToString(Chapter(titleZh = "无编号旧章节", novelTitleZh = "旧书原名",
                paragraphs = listOf("原文"), sakuraParagraphs = listOf("保留的旧版译文"))))
            show("chapter-cache")
            waitFor("未识别的旧版章节缓存")
            compose.onNodeWithText("未识别的旧版章节缓存").performClick()
            waitFor("无编号旧章节")
            compose.onNodeWithText("无编号旧章节").performClick()
            waitFor("保留的旧版译文")
            assertNull(app.store.state.value.positions[ref.key])
        } finally { file.delete() }
    }

    @Test fun fileOnlyEntryWithAKnownBookOpensThroughItsScopedRoute() {
        runBlocking { app.initialization.await() }
        app.store.cacheChapter(ref, "isolated", Chapter(titleZh = "孤立章节", paragraphs = listOf("单章缓存正文")))
        val entry = CachedChapterEntry(app.store.chapterFile(ref, "isolated").name, null, "孤立章节", "旧书名", null, null)
        try {
            compose.setContent { NoveliaTheme("light") {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember(nav) { AppController(app, nav, scope, SnackbarHostState()) }
                NavHost(nav, startDestination = "list") {
                    composable("list") { CachedChapterList(c, ref, listOf(entry)) }
                    cachedChapterDestinations(c)
                }
            } }
            compose.onNodeWithText("孤立章节").performClick()
            waitFor("单章缓存正文")
            assertNull(app.store.state.value.positions[ref.key])
        } finally { app.store.clearChapterCache(ref) }
    }
}
