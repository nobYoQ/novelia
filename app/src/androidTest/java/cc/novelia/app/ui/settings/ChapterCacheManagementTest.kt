package cc.novelia.app.ui.settings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.chapters.ChapterCacheKey
import cc.novelia.app.data.chapters.ChapterCacheRequest
import cc.novelia.app.data.chapters.ChapterCheckpoint
import cc.novelia.app.data.chapters.ChapterOffline
import cc.novelia.app.data.chapters.chapterNetworkAllowed
import cc.novelia.app.data.model.*
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.storage.hashName
import cc.novelia.app.ui.book.BookScreen
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.reader.ReaderScreen
import cc.novelia.app.ui.components.base.AppTextButton
import androidx.compose.material3.Text
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.NoveliaTheme
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test

class ChapterCacheManagementTest {
    @get:Rule val compose = createComposeRule()

    @Test fun storageEntryListsBooksAndConfirmedClearRemovesOnlyTheSelectedBook() {
        val app = application()
        val first = BookRef("syosetu", "cache-ui-${UUID.randomUUID()}")
        val second = BookRef("kakuyomu", "cache-ui-${UUID.randomUUID()}")
        app.store.cacheChapter(first, "one", Chapter(novelTitleZh = "待清理的测试小说", paragraphs = listOf("正文")))
        app.store.cacheChapter(second, "one", Chapter(novelTitleZh = "保留的测试小说", paragraphs = listOf("正文")))
        try {
            compose.setContent { NoveliaTheme("light") {
                val nav = rememberNavController()
                val c = AppController(app, nav, rememberCoroutineScope(), remember { SnackbarHostState() })
                NavHost(nav, startDestination = "settings") {
                    composable("settings") { SettingsScreen(c, "STORAGE") }
                    composable("chapter-cache") { ChapterCacheScreen(c) }
                    composable("book/{provider}/{id}") { entry ->
                        AppTextButton(c::back) {
                            Text("已打开 ${entry.arguments?.getString("id")}")
                        }
                    }
                }
            } }
            compose.onNodeWithText("书籍章节缓存").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("待清理的测试小说").fetchSemanticsNodes().isNotEmpty() }
            saveTestScreenshot("chapter-cache-management.png")
            compose.onNodeWithText("待清理的测试小说").performClick()
            compose.onNodeWithText("已打开 ${first.id}").performClick()
            val search = compose.onNodeWithText("搜索缓存书籍")
            search.performTextReplacement("找不到的书")
            compose.onNodeWithText("没有匹配的书籍").assertIsDisplayed()
            search.performTextReplacement("  待清理  ")
            compose.onNodeWithText("保留的测试小说").assertDoesNotExist()
            compose.onNodeWithContentDescription("清理待清理的测试小说的章节缓存").performClick()
            compose.onNodeWithText("取消").performClick()
            assertNotNull(app.store.cachedChapter(first, "one"))
            compose.onNodeWithContentDescription("清理待清理的测试小说的章节缓存").performClick()
            compose.onNodeWithText("清理章节缓存").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("待清理的测试小说").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithText("没有匹配的书籍").assertIsDisplayed()
            compose.onNodeWithContentDescription("清空搜索").performClick()
            compose.onNodeWithText("保留的测试小说").assertIsDisplayed()
            assertNull(app.store.cachedChapter(first, "one"))
            assertNotNull(app.store.cachedChapter(second, "one"))
        } finally {
            app.store.clearChapterCache(first)
            app.store.clearChapterCache(second)
        }
    }

    @Test fun opensCachedChapterFromStorageInAirplaneModeWithoutLiveMetadata() {
        val app = application()
        assumeFalse("此用例在断网的模拟器上执行", chapterNetworkAllowed(app, wifiOnly = false))
        val ref = BookRef("syosetu", "offline-ui-${UUID.randomUUID()}")
        val binding = app.session.capture()
        val chapters = listOf(TocItem("离线第一章", chapterId = "one"), TocItem("第二章", chapterId = "two"))
        val detail = WebDetail(titleZh = "离线测试小说", introductionZh = "离线简介", toc = chapters)
        val previous = app.store.state.value
        try {
            app.store.update { it.copy(readerTapTutorialSeen = true, reader = ReaderSettings(paginationMode = "scroll", prefetchChapters = 0)) }
            app.store.cacheChapter(ref, "one", Chapter(titleJp = "离线第一章", novelTitleZh = detail.title, paragraphs = listOf("飞行模式缓存正文")))
            val key = hashName("${binding.cacheAccount}:novel/${ref.key}")
            app.metadataCache.write(key, appJson.encodeToString(detail))
            runBlocking {
                ChapterOffline(app.store, app.api, app.session).cache(ChapterCacheRequest(ChapterCacheKey(ref, binding),
                    app.store.chapterGeneration(ref), ChapterCheckpoint(listOf("one"), false), detail)) { _, _ -> }
            }
            app.store.invalidateBookDetail(ref, binding.cacheAccount)
            assertNull(app.metadataCache.read(key))
            lateinit var controller: AppController
            compose.setContent { NoveliaTheme("light") {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                controller = remember(nav) { AppController(app, nav, scope, SnackbarHostState()) }
                NavHost(nav, startDestination = "chapter-cache") {
                    composable("chapter-cache") { ChapterCacheScreen(controller) }
                    composable("book/{provider}/{id}") { BookScreen(controller, ref) }
                    composable("reader/{provider}/{id}/{chapter}") { entry ->
                        ReaderScreen(controller, ref, requireNotNull(entry.arguments?.getString("chapter")))
                    }
                }
            } }
            compose.waitUntil(10_000) { compose.onAllNodesWithText(detail.title).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(detail.title).performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("目录 2").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("目录 2").performClick()
            compose.onNode(hasText("离线第一章") and hasAnyAncestor(hasTestTag("book-toc-list"))).performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("飞行模式缓存正文", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(10_000) { controller.readerToc(ref).toc == chapters }
        } finally {
            app.store.clearChapterCache(ref)
            app.store.update { previous }
        }
    }

    @Test fun bookDetailsOfferSingleBookCleanupAndKeepTheDetailsVisible() {
        val app = application()
        val ref = BookRef("syosetu", "cache-detail-${UUID.randomUUID()}")
        val key = hashName("${app.session.capture().cacheAccount}:novel/${ref.key}")
        app.store.cacheChapter(ref, "one", Chapter(novelTitleZh = "详情缓存测试小说", paragraphs = listOf("正文")))
        app.metadataCache.write(key, appJson.encodeToString(WebDetail(titleJp = "详情缓存测试小说",
            toc = listOf(TocItem(titleJp = "第一章", chapterId = "one")))))
        try {
            compose.setContent { NoveliaTheme("light") {
                BookScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() }), ref)
            } }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("详情缓存测试小说").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("更多操作").performClick()
            compose.onNodeWithText("清理本书章节缓存").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("清理章节缓存").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("清理章节缓存").performClick()
            compose.waitUntil(5_000) { !app.store.chapterFile(ref, "one").exists() }
            compose.onAllNodesWithText("详情缓存测试小说").onFirst().assertIsDisplayed()
            assertNotNull(app.metadataCache.read(key))
        } finally {
            app.store.clearChapterCache(ref)
            app.metadataCache.remove(key)
        }
    }

    private fun application(): NoveliaApplication {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        return app
    }
}
