package cc.novelia.app.data.cache

import cc.novelia.app.data.auth.SessionBinding
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.storage.hashName
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineBookDetailsTest {
    @get:Rule val temporary = TemporaryFolder()
    private val ref = BookRef("syosetu", "offline")
    private val detail = WebDetail(titleJp = "作品", introductionZh = "简介",
        toc = listOf(TocItem("第一卷"), TocItem("第一章", chapterId = "one"), TocItem("第二章", chapterId = "two")),
        favored = "私人收藏", lastReadChapterId = "two")
    private val readingCopy = detail.copy(favored = null, lastReadChapterId = null)

    @Test fun retainedDirectorySurvivesInvalidationAndRestartAndStaysAccountAndSourceScoped() {
        val chapters = temporary.newFolder()
        val metadataDir = temporary.newFolder()
        val metadata = MetadataCache(metadataDir)
        val books = OfflineBookDetails(chapters, metadata)
        val account = SessionBinding("reader", 1, source = "mirror").cacheAccount
        val key = hashName("$account:novel/${ref.key}")
        metadata.write(key, appJson.encodeToString(detail), 1000L)
        metadata.invalidate(1000L)
        assertNull(metadata.read(key))
        assertEquals(readingCopy, books.read(ref, account))
        assertNotNull(books.retain(ref, account))
        assertNull(books.retain(ref, account))
        metadata.remove(key)
        val restored = OfflineBookDetails(chapters, MetadataCache(metadataDir))
        assertEquals(readingCopy, restored.read(ref, account))
        assertNull(restored.read(ref, "reader"))
        assertNull(restored.read(ref, "guest"))
        assertNull(restored.read(ref.copy(id = "other"), account))
    }

    @Test fun manualDownloadCanSaveTheDisplayedBookAfterMetadataWasEvicted() {
        val chapters = temporary.newFolder()
        val metadata = MetadataCache(temporary.newFolder())
        val books = OfflineBookDetails(chapters, metadata)
        books.retain(ref, "guest", detail)
        assertEquals(readingCopy, books.read(ref, "guest"))
        val updated = detail.copy(titleZh = "更新后的作品")
        metadata.write(hashName("guest:novel/${ref.key}"), appJson.encodeToString(updated), System.currentTimeMillis() + 1000)
        books.retain(ref, "guest")
        metadata.clear()
        assertEquals(updated.titleZh, books.read(ref, "guest")?.titleZh)
        val other = ref.copy(id = "other")
        books.retain(other, "guest", detail)
        books.files(ref).forEach { assertTrue(it.delete()) }
        assertNull(books.read(ref, "guest"))
        assertEquals(readingCopy, books.read(other, "guest"))
    }

    @Test fun evictionKeepsTheDirectoryWhileAnyOfItsChaptersIsStillReadable() {
        val directory = temporary.newFolder()
        val catalog = ChapterCacheCatalog(directory, temporary.newFile())
        val books = OfflineBookDetails(directory, MetadataCache(temporary.newFolder()))
        val saved = requireNotNull(books.retain(ref, "guest", detail))
        val budget = saved.length() + 10
        val index = ChapterCacheIndex(directory, budget, catalog::keepDetailWithChapters)
        index.written(saved)
        fun write(id: String, bytes: Int): File {
            val file = File(directory, hashName("${ref.key}/$id") + ".json")
            file.writeBytes(ByteArray(bytes))
            catalog.register(ref, detail.title, listOf(id))
            index.written(file)
            return file
        }
        val first = write("one", 6)
        val second = write("two", 6)
        assertFalse(first.exists())
        assertTrue(second.exists())
        assertEquals(readingCopy, books.read(ref, "guest"))
        assertTrue(index.size() <= budget)
    }
}
