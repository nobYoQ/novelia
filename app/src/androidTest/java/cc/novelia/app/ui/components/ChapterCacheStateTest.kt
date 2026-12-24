package cc.novelia.app.ui.components

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material3.Text
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.storage.LocalStore
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import cc.novelia.app.ui.components.book.rememberCachedChapterIds
import cc.novelia.app.ui.components.book.OfflineChapterIcon
import cc.novelia.app.ui.components.book.chapterSupportingContent

class ChapterCacheStateTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cacheWritesAndClearsUpdateAnOpenDirectoryWithoutCancellingDownloads() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(base.cacheDir, "toc-cache-${UUID.randomUUID()}")
        val context = object : ContextWrapper(base) {
            override fun getFilesDir() = File(directory, "files").apply { mkdirs() }
            override fun getApplicationContext(): Context = this
        }
        val store = LocalStore(context)
        val ref = BookRef("syosetu", "cache-test")
        val toc = listOf(TocItem(titleJp = "分节"), TocItem(titleJp = "第一章", chapterId = "one"))
        val generation = store.cacheGeneration.value
        compose.setContent {
            val cached = rememberCachedChapterIds(store, ref, toc)
            if ("one" in cached) {
                OfflineChapterIcon()
                chapterSupportingContent(store, ref, toc.last(), offline = true)?.invoke()
            } else Text("未缓存")
        }
        compose.onNodeWithText("未缓存").assertIsDisplayed()
        val illustrated = Chapter(paragraphs = listOf("测试正文", "<图片>https://example.org/image.jpg"))
        store.cacheChapter(ref, "one", illustrated)
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("可离线阅读").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("含插图").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(true, LocalStore(context).cachedChapterHasIllustration(ref, "one"))
        store.cacheChapter(ref, "one", Chapter(paragraphs = listOf("纯文字")))
        compose.waitUntil(5_000) { compose.onAllNodesWithText("含插图").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription("可离线阅读").assertIsDisplayed()
        compose.onNodeWithText("可离线阅读").assertDoesNotExist()
        assertEquals("落盘通知不能使其他在途章节请求失效", generation, store.cacheGeneration.value)
        store.clearChapterCache(ref)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("未缓存").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("可离线阅读").assertDoesNotExist()
        assertEquals("单书清理不使其他书籍的请求失效", generation, store.cacheGeneration.value)
        store.clearCache()
        assertEquals(generation + 1, store.cacheGeneration.value)
    }
}
