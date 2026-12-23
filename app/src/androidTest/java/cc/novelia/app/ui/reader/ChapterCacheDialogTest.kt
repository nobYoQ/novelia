package cc.novelia.app.ui.reader

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.chapters.*
import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.NoveliaTheme
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.*
import kotlinx.coroutines.*
import org.junit.Rule
import org.junit.Test

class ChapterCacheDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun defaultWifiChangesAreObservedUntilUserOverridesTheDialog() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val previous = app.store.state.value.wifiOnly
        val ref = BookRef("syosetu", "wifi-${UUID.randomUUID()}")
        try {
            app.store.update { it.copy(wifiOnly = false) }
            compose.setContent { NoveliaTheme("light") {
                val c = AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() })
                ChapterCacheDialog(c, ref, listOf(TocItem(chapterId = "1")), null) {}
            } }
            val wifi = compose.onNodeWithText("仅 Wi-Fi 缓存")
            wifi.assertIsOff()
            compose.runOnIdle { app.store.update { it.copy(wifiOnly = true) } }
            wifi.assertIsOn().performClick()
            wifi.assertIsOff()
            compose.runOnIdle { app.store.update { it.copy(wifiOnly = false) } }
            compose.runOnIdle { app.store.update { it.copy(wifiOnly = true) } }
            wifi.assertIsOff()
        } finally { app.store.update { it.copy(wifiOnly = previous) } }
    }

    private fun clickReady(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text).performClick()
    }

    @Test fun sparseFillThenSingleAndFailedOnlyRetryKeepTheWholePlan() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val ref = BookRef("syosetu", "retry-${UUID.randomUUID()}")
        val titles = listOf("序章", "雨后的站台", "故人", "迟来的回信", "归途")
        val chapters = titles.mapIndexed { i, title -> TocItem(titleZh = title, chapterId = ('a' + i).toString()) }
        val chapter = Chapter(paragraphs = listOf("正文"))
        val calls = CopyOnWriteArrayList<List<String>>()
        val queue = ChapterCacheQueue(scope) { request, report ->
            calls.add(request.ids)
            request.ids.forEach { id ->
                if(calls.size == 1 && id != "e") report(id, if(id == "b") ChapterFailure.Timeout else ChapterFailure.Unavailable)
                else {
                    app.store.cacheChapter(ref, id, chapter)
                    report(id, null)
                }
            }
        }
        try {
            listOf("a", "c").forEach { app.store.cacheChapter(ref, it, chapter) }
            compose.setContent { NoveliaTheme("light") {
                val c = AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() })
                ChapterCacheDialog(c, ref, chapters, "a", queue, fillMissing = true) {}
            } }
            clickReady("补齐 3 章")
            compose.waitUntil(5_000) { compose.onAllNodesWithText("已缓存 1 章 · 失败 2 章 · 待处理 0 章").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("请求超时").assertExists()
            compose.onNodeWithText("章节暂不可用").assertExists()
            saveTestScreenshot("chapter-cache-retry.png")
            compose.onNodeWithTag("cache-retry-2").performScrollTo().performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("已缓存 2 章 · 失败 1 章 · 待处理 0 章").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("仅重试失败").performScrollTo().performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("缓存完成，可在目录查看当前离线范围。").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(listOf(listOf("b", "d", "e"), listOf("b"), listOf("d")), calls)
        } finally {
            scope.cancel()
            app.store.clearChapterCache(ref)
        }
    }

    @Test fun savedBatchWaitsForConfirmationAndRechecksUpdatedDirectoryAndDisk() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("syosetu", "restore-${UUID.randomUUID()}")
        val key = ChapterCacheKey(ref, app.session.capture())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val calls = CopyOnWriteArrayList<ChapterCacheRequest>()
        val queue = ChapterCacheQueue(scope) { request, _ -> calls.add(request); awaitCancellation() }
        val chapters = listOf("new", "c", "a", "b").map { TocItem(chapterId = it) }
        try {
            app.store.savePendingChapters(key, app.store.chapterGeneration(ref),
                ChapterCheckpoint(listOf("a", "deleted", "b", "c"), true, mapOf("b" to ChapterFailure.Timeout)))
            app.store.cacheChapter(ref, "a", Chapter(paragraphs = listOf("正文")))
            compose.setContent { NoveliaTheme("light") {
                val c = AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() })
                ChapterCacheDialog(c, ref, chapters, "a", queue) {}
            } }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("已缓存 1 章 · 失败 1 章 · 待处理 1 章").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(calls.isEmpty())
            clickReady("补齐剩余 2 章")
            compose.waitUntil(5_000) { calls.isNotEmpty() }
            assertEquals(listOf("c", "b"), calls.single().ids)
            assertTrue(calls.single().plan.wifiOnly)
        } finally {
            scope.cancel()
            app.store.clearChapterCache(ref)
        }
    }

    @Test fun closingDialogKeepsFirstBatchAliveWhileCachingAnotherBook() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val first = BookRef("syosetu", "first")
        val second = BookRef("syosetu", "second")
        val queue = ChapterCacheQueue(scope) { request, progress ->
            progress("a", null)
            if (request.key.book == first) awaitCancellation()
            progress("b", null)
        }
        var showing by mutableStateOf<BookRef?>(first)
        val chapters = listOf(TocItem(chapterId = "a"), TocItem(chapterId = "b"))
        try {
            compose.setContent { NoveliaTheme("light") {
                val c = AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() })
                showing?.let { ChapterCacheDialog(c, it, chapters, null, queue) { showing = null } }
            } }
            clickReady("开始缓存")
            compose.onNodeWithText("后台继续").performClick()
            compose.runOnIdle { showing = second }
            clickReady("开始缓存")
            compose.waitUntil(5_000) { compose.onAllNodesWithText("缓存完成，可在目录查看当前离线范围。").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("关闭").performClick()
            compose.runOnIdle { showing = first }
            compose.onNodeWithText("正在缓存 1 / 2 章").assertIsDisplayed()
            compose.onNodeWithText("取消缓存").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("已取消，已完成的缓存会保留。").fetchSemanticsNodes().isNotEmpty() }
        } finally { scope.cancel() }
    }
}
