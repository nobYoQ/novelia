package cc.novelia.app.ui.reader

import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.model.EpubLinkTarget
import cc.novelia.app.data.model.EpubNavigationEntry
import cc.novelia.app.data.model.LocalChapter
import cc.novelia.app.data.model.LocalDocument
import cc.novelia.app.data.model.navigationChapterId
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderTocStateTest {
    private val chapters = listOf(TocItem("分卷"), TocItem("第一章", chapterId = "first"), TocItem("第二章", chapterId = "second"))

    @Test fun overlappingEpubGroupsKeepDestinationsInReadingOrderWithoutMislabelingChildren() {
        val book = LocalDocument("book", "选集", "epub", listOf("a", "b", "c", "d").map { LocalChapter(it, it, emptyList()) },
            epubNavigation = listOf(
                EpubNavigationEntry("附录分组", null, 0),
                EpubNavigationEntry("附录", EpubLinkTarget("d"), 1),
                EpubNavigationEntry("正文分组", null, 0),
                EpubNavigationEntry("乙", EpubLinkTarget("b"), 1),
                EpubNavigationEntry("甲", EpubLinkTarget("a"), 2),
                EpubNavigationEntry("丙", EpubLinkTarget("c"), 2),
            ))
        val sorted = book.readerTocSnapshot().visibleNavigation(false, true)
        assertEquals(listOf("正文分组", "甲", "乙", "丙", "附录分组", "附录"), sorted.map { it.title })
        assertEquals(listOf(0, 1, 1, 2, 0, 1), sorted.map { it.depth })
        assertFalse(book.copy(epubNavigation = emptyList()).readerTocSnapshot().canSortEpubNavigation)
    }

    @Test fun savedDirectoryIsUsableWhileConnectingAndAfterTransportFailure() = runTest {
        val remote = CompletableDeferred<ReaderTocSnapshot>()
        val state = ReaderTocState(loadSaved = { ReaderTocSnapshot(chapters) }) { remote.await() }
        launch { state.ensureLoaded("first", 2) }
        runCurrent()
        assertTrue(state.loading)
        assertSame(chapters, state.navigation)
        remote.completeExceptionally(IOException("无网络"))
        runCurrent()
        assertSame(chapters, state.toc)
        assertEquals("无网络", state.error?.message)
    }

    @Test fun concurrentReadersAndChapterChangesReuseTheSameDirectory() = runTest {
        val response = CompletableDeferred<List<TocItem>>()
        val requests = mutableListOf<Boolean>()
        val state = ReaderTocState { force -> requests += force; ReaderTocSnapshot(response.await()) }
        launch { state.ensureLoaded("first", 2) }
        launch { state.ensureLoaded("first", 2) }
        runCurrent()
        assertEquals(listOf(false), requests)
        assertTrue(state.loading)
        response.complete(chapters)
        runCurrent()
        repeat(3) {
            state.ensureLoaded("second", 2)
            state.ensureLoaded("first", 2)
        }
        assertEquals(listOf(false), requests)
        assertSame(chapters, state.toc)
        assertFalse(state.hasUnlistedEntries)
        assertSame(chapters, state.visibleNavigation(true))
        assertFalse(state.loading)
    }

    @Test fun staleDiskDirectoryIsExtendedOnlyOnceAndSectionHeadingsDoNotCountAsChapters() = runTest {
        val requests = mutableListOf<Boolean>()
        val state = ReaderTocState { force -> requests += force; ReaderTocSnapshot(if(force) chapters else chapters.dropLast(1)) }
        state.ensureLoaded("first", 2)
        assertEquals(listOf(false, true), requests)
        assertEquals(chapters, state.toc)
        state.ensureLoaded("second", 2)
        assertEquals(2, requests.size)
    }

    @Test fun missingChapterAndNewKnownCountRefreshWithoutClearingTheExistingList() = runTest {
        val requests = mutableListOf<Boolean>()
        val response = CompletableDeferred<List<TocItem>>()
        val state = ReaderTocState { force -> requests += force; ReaderTocSnapshot(if(force) response.await() else chapters) }
        state.ensureLoaded("first", 2)
        launch { state.ensureLoaded("third", 3) }
        runCurrent()
        assertTrue(state.loading)
        assertSame(chapters, state.toc)
        val updated = chapters + TocItem("第三章", chapterId = "third")
        response.complete(updated)
        runCurrent()
        assertEquals(listOf(false, true), requests)
        assertEquals(updated, state.toc)
        state.ensureLoaded("third", 3)
        assertEquals(2, requests.size)
    }

    @Test fun unchangedServerGapDoesNotReloadOnEveryChapterButExplicitRefreshRetries() = runTest {
        val requests = mutableListOf<Boolean>()
        val state = ReaderTocState { force -> requests += force; ReaderTocSnapshot(chapters) }
        state.ensureLoaded("first", 3)
        repeat(3) {
            state.ensureLoaded("second", 3)
            state.ensureLoaded("first", 3)
        }
        assertEquals(listOf(false, true), requests)
        state.ensureLoaded("second", 3, refresh = true)
        assertEquals(listOf(false, true, true), requests)
    }

    @Test fun failedRefreshKeepsDirectoryAndCanBeRetried() = runTest {
        var fail = false
        val state = ReaderTocState { if(fail) throw IOException("离线"); ReaderTocSnapshot(chapters) }
        state.ensureLoaded("first", 2)
        fail = true
        state.ensureLoaded("first", 2, refresh = true)
        assertSame(chapters, state.toc)
        assertEquals("离线", state.error?.message)
        assertFalse(state.loading)
        fail = false
        state.ensureLoaded("first", 2, refresh = true)
        assertNull(state.error)
        assertSame(chapters, state.toc)
    }

    @Test fun failedInitialLoadWaitsForExplicitRetry() = runTest {
        var requests = 0
        val state = ReaderTocState { if(++requests == 1) throw IOException("离线"); ReaderTocSnapshot(chapters) }
        state.ensureLoaded("first", 2)
        assertNull(state.toc)
        assertNotNull(state.error)
        state.ensureLoaded("first", 2)
        assertEquals(1, requests)
        state.ensureLoaded("first", 2, refresh = true)
        assertEquals(2, requests)
        assertNull(state.error)
        assertSame(chapters, state.toc)
    }

    @Test fun cancelledLoadCannotPublishLateResultsAndNextReaderCanLoad() = runTest {
        val response = CompletableDeferred<List<TocItem>>()
        var requests = 0
        val state = ReaderTocState {
            requests++
            ReaderTocSnapshot(withContext(NonCancellable) { response.await() })
        }
        val first = launch { state.ensureLoaded("first", 2) }
        runCurrent()
        first.cancel()
        response.complete(chapters)
        runCurrent()
        assertNull(state.toc)
        assertNull(state.error)
        assertFalse(state.loading)
        state.ensureLoaded("second", 2)
        assertEquals(2, requests)
        assertSame(chapters, state.toc)
    }

    @Test fun unlistedEpubSpineItemStillCountsForProgressAndLocatesItsLastNamedChapter() = runTest {
        val continuation = TocItem("第 2 节", chapterId = "continuation")
        val navigation = chapters.filter { it.chapterId != null }
        val readingOrder = listOf(navigation.first(), continuation, navigation.last())
        val requests = mutableListOf<Boolean>()
        val state = ReaderTocState { force -> requests += force; ReaderTocSnapshot(readingOrder, navigation) }
        state.ensureLoaded("continuation", 3)
        assertEquals(listOf(false), requests)
        assertEquals(readingOrder, state.toc)
        assertTrue(state.hasUnlistedEntries)
        assertEquals(navigation, state.visibleNavigation(false))
        assertEquals(readingOrder, state.visibleNavigation(true))
        assertEquals("continuation", navigationChapterId(readingOrder, state.visibleNavigation(true).orEmpty(), "continuation"))
        assertEquals("first", navigationChapterId(readingOrder, navigation, "continuation"))
    }

    @Test fun severalAnchoredEntriesInOneChapterDoNotHideTheUnlistedChapterPreference() = runTest {
        val chapter = TocItem("正文", chapterId = "main")
        val illustration = TocItem("第 2 节", chapterId = "illustration")
        val readingOrder = listOf(chapter, illustration)
        val navigation = listOf(TocItem("第一部"),
            chapter.copy(titleJp = "第一节", depth = 1, epubFragment = "one"),
            chapter.copy(titleJp = "第二节", depth = 1, epubFragment = "two"))
        val withUnlisted = navigation + illustration
        val state = ReaderTocState { ReaderTocSnapshot(readingOrder, navigation, withUnlisted) }
        state.ensureLoaded("main", 2)
        assertTrue(state.hasUnlistedEntries)
        assertEquals(navigation, state.visibleNavigation(false))
        assertEquals(withUnlisted, state.visibleNavigation(true))
        assertEquals(readingOrder, state.toc)
    }
}
