package cc.novelia.app.data.storage

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.data.auth.AuthenticationSession
import cc.novelia.app.data.auth.SessionBinding
import cc.novelia.app.data.chapters.*
import cc.novelia.app.data.network.NoveliaApi
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import cc.novelia.app.data.model.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class ChapterCacheCleanupTest {
    private val guest = object : AuthenticationSession {
        override fun capture() = SessionBinding(null, 1)
        override fun tokenFor(binding: SessionBinding): String? = null
        override suspend fun refreshIfCurrent(binding: SessionBinding, previousToken: String?) = false
    }

    @Test fun manualRequestsUseOneRetryBudgetAndRestoreOnlyMissingBodyFiles() = runBlocking {
        val store = isolatedStore()
        val key = ChapterCacheKey(BookRef("syosetu", "retry"), guest.capture())
        val generation = store.chapterGeneration(key.book)
        val attempts = AtomicInteger()
        val counter = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            counter.incrementAndGet()
            if(chain.request().url.pathSegments.last() == "slow" && attempts.incrementAndGet() <= 3) {
                throw SocketTimeoutException("timeout")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(appJson.encodeToString(Chapter(paragraphs = listOf("正文"))).toResponseBody()).build()
        }.build()
        val api = NoveliaApi(guest, transport = client)
        val offline = ChapterOffline(store, api, guest) { true }
        val plan = ChapterCheckpoint(listOf("slow", "good"), wifiOnly = true)
        val reports = mutableMapOf<String, ChapterFailure?>()
        offline.cache(ChapterCacheRequest(key, generation, plan)) { id, failure -> reports[id] = failure }
        assertEquals(4, counter.get())
        assertEquals(3, attempts.get())
        assertEquals(ChapterFailure.Timeout, reports["slow"])
        assertNotNull(store.cachedChapter(key.book, "good"))

        val fresh = LocalStore(store.context)
        val saved = requireNotNull(fresh.pendingChapters(key, generation))
        assertEquals(mapOf("slow" to ChapterFailure.Timeout), saved.failures)
        val cached = fresh.cachedIds(plan.ids.associateBy { fresh.chapterFile(key.book, it).name })
        val retry = requireNotNull(saved.resume(key, generation, plan.ids, cached, true, null))
        assertEquals(listOf("slow"), retry.ids)
        for(reason in listOf(CacheStop.Wifi, CacheStop.Network)) {
            val stopped = ChapterOffline(fresh, api, guest) { onlyWifi -> !onlyWifi && reason == CacheStop.Wifi }
            val error = runCatching { stopped.cache(retry) { _, _ -> fail() } }.exceptionOrNull()
            assertEquals(reason, (error as CachePaused).reason)
            assertEquals(saved, fresh.pendingChapters(key, generation))
            assertEquals(4, counter.get())
        }
        ChapterOffline(fresh, api, guest) { true }.cache(retry) { id, failure ->
            assertEquals("slow", id)
            assertNull(failure)
        }
        assertEquals(5, counter.get())
        assertNull(fresh.pendingChapters(key, generation))
        assertNotNull(fresh.cachedChapter(key.book, "slow"))
    }

    @Test fun unwritableTaskDirectoryPausesBeforeAnyRequest() = runBlocking {
        val store = isolatedStore()
        val key = ChapterCacheKey(BookRef("syosetu", "no-space"), guest.capture())
        File(store.context.noBackupFilesDir, "chapter-tasks").writeText("blocked", Charsets.UTF_8)
        val plan = ChapterCheckpoint(listOf("one"), false)
        val offline = ChapterOffline(store, NoveliaApi(guest), guest) { error("写入失败后不能发起请求") }
        val error = runCatching {
            offline.cache(ChapterCacheRequest(key, store.chapterGeneration(key.book), plan)) { _, _ -> fail() }
        }.exceptionOrNull()
        assertEquals(CacheStop.Storage, (error as CachePaused).reason)
    }

    @Test fun restartRestoresOnlyMatchingAccountAndSourceAndClearingRejectsOldTasks() {
        val store = isolatedStore()
        val ref = BookRef("syosetu", "restart")
        val key = ChapterCacheKey(ref, SessionBinding("first", 1))
        val other = key.copy(book = BookRef("kakuyomu", "restart"))
        val plan = ChapterCheckpoint(listOf("a", "b", "c"), true, mapOf("b" to ChapterFailure.Timeout))
        store.savePendingChapters(key, store.chapterGeneration(ref), plan)
        store.savePendingChapters(other, store.chapterGeneration(other.book), plan)

        val fresh = LocalStore(store.context)
        val generation = fresh.chapterGeneration(ref)
        val current = key.copy(binding = key.binding.copy(generation = 7))
        assertEquals(plan, fresh.pendingChapters(current, generation))
        assertNull(fresh.pendingChapters(key.copy(binding = SessionBinding(null, 1)), generation))
        assertNull(fresh.pendingChapters(key.copy(binding = SessionBinding("second", 1)), generation))
        assertNull(fresh.pendingChapters(key.copy(binding = key.binding.copy(source = "other")), generation))
        fresh.clearChapterCache(ref)
        assertNull(fresh.pendingChapters(current, fresh.chapterGeneration(ref)))
        assertTrue(runCatching { fresh.savePendingChapters(current, generation, plan) }
            .exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertEquals(plan, fresh.pendingChapters(other, fresh.chapterGeneration(other.book)))
        fresh.clearCache()
        assertNull(fresh.pendingChapters(other, fresh.chapterGeneration(other.book)))
    }

    @Test fun clearingOneBookRemovesItsMemoryAndDiskCacheAndRejectsOldWritesOnlyForThatBook() = runBlocking {
        val store = isolatedStore()
        val first = BookRef("syosetu", "first")
        val second = BookRef("kakuyomu", "first")
        val chapter = Chapter(novelTitleZh = "同名小说", paragraphs = listOf("正文"))
        store.cacheChapter(first, "one", chapter)
        store.cacheChapter(second, "one", chapter)
        recordChapterFreshness(store, first, "one", 100)
        recordChapterFreshness(store, second, "one", 200)
        val firstGeneration = store.chapterGeneration(first)
        val secondGeneration = store.chapterGeneration(second)
        val globalGeneration = store.cacheGeneration.value
        val revision = store.chapterCacheRevision.value
        store.savePosition(first, Position("one", 5), "同名小说")
        val document = File(store.documentsDir, "local.txt").apply { writeText("本地小说", Charsets.UTF_8) }
        val download = File(store.downloadsDir, "download.txt").apply { writeText("下载文件", Charsets.UTF_8) }
        store.metadataCache.write(hashName("details"), "{}")
        assertNotNull(store.cachedChapter(first, "one"))

        store.clearChapterCache(first)

        assertNull(store.cachedChapter(first, "one"))
        assertFalse(store.chapterFile(first, "one").exists())
        assertEquals(chapter, store.cachedChapter(second, "one"))
        assertEquals(0L, chapterFreshness(store, first, "one"))
        assertEquals(200L, chapterFreshness(store, second, "one"))
        assertEquals(globalGeneration, store.cacheGeneration.value)
        assertTrue(store.chapterCacheRevision.value > revision)
        assertNull(store.withChapterCacheGeneration(first, firstGeneration) { store.cacheChapter(first, "late", chapter); true })
        assertEquals(true, store.withChapterCacheGeneration(second, secondGeneration) { store.cacheChapter(second, "next", chapter); true })
        assertFalse(store.chapterFile(first, "late").exists())
        assertEquals(5, store.state.value.positions.getValue(first.key).index)
        assertTrue(document.exists())
        assertTrue(download.exists())
        assertEquals("{}", store.metadataCache.read(hashName("details")))
        store.flush()
        assertEquals(second, LocalStore(store.context).chapterCacheSummaries().single().ref)
        store.clearCache()
        assertNull(store.withChapterCacheGeneration(second, secondGeneration) { true })
        assertTrue(store.chapterCacheSummaries().isEmpty())
    }

    @Test fun oldHashedChaptersCanBeRecoveredFromSavedDirectoryWithoutNetwork() {
        val store = isolatedStore()
        val ref = BookRef("syosetu", "legacy")
        store.saveBook(BookCard(ref, "旧版小说"))
        store.chapterFile(ref, "one").writeText(appJson.encodeToString(Chapter(paragraphs = listOf("正文"))), Charsets.UTF_8)
        store.metadataCache.write(hashName("old-account:novel/${ref.key}"),
            appJson.encodeToString(WebDetail(titleZh = "旧版小说", toc = listOf(TocItem(chapterId = "one")))))
        assertEquals(ref, store.chapterCacheSummaries().single().ref)
        store.clearChapterCache(ref)
        assertFalse(store.chapterFile(ref, "one").exists())
        assertTrue(store.chapterCacheSummaries().isEmpty())
    }

    private fun isolatedStore(): LocalStore {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(base.cacheDir, "chapter-cleanup-${UUID.randomUUID()}")
        return LocalStore(object : ContextWrapper(base) {
            override fun getFilesDir() = File(directory, "files").apply { mkdirs() }
            override fun getNoBackupFilesDir() = File(directory, "noBackup").apply { mkdirs() }
            override fun getApplicationContext(): Context = this
        })
    }
}
