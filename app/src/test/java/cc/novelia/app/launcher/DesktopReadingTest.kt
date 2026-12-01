package cc.novelia.app.launcher

import cc.novelia.app.data.library.continueReadingBook
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.SavedBook
import org.junit.Assert.*
import org.junit.Test

class DesktopReadingTest {
    private val first = SavedBook(BookCard(BookRef("local", "one"), "第一本"))
    private val second = SavedBook(BookCard(BookRef("syosetu", "two"), "第二本"))
    private val parent = SavedBook(BookCard(BookRef("wenku", "parent"), "文库总集"))
    private val position = Position("chapter", title = "归途", updatedAt = 20, chapterIndex = 2, chapterCount = 10)
    private val state = LibraryState(books = listOf(first, second, parent), positions = mapOf(
        first.book.ref.key to position, second.book.ref.key to position.copy(updatedAt = 10),
        parent.book.ref.key to position.copy(updatedAt = 30), "local/removed" to position.copy(updatedAt = 40)))

    @Test fun latestReadableShelfBookSuppliesTheCardEvenWithHistoryPaused() {
        val card = state.copy(historyPaused = true).readingWidgetCard()!!
        assertEquals(first.book.ref, card.ref)
        assertEquals("归途", card.chapterTitle)
        assertEquals(30, card.percent)
        assertEquals(3, card.chapterNumber)
        assertNull(state.copy(books = emptyList()).readingWidgetCard())
    }

    @Test fun aStaleCardResumesTheDisplayedBookAtItsCurrentChapterOrFallsBackToShelf() {
        val key = state.readingWidgetCard()!!.ref.key
        val next = state.copy(positions = mapOf(key to Position("new-chapter", updatedAt = 30),
            second.book.ref.key to position.copy(updatedAt = 40)))
        assertEquals(second, next.continueReadingBook())
        val shown = next.continueReadingBook(bookKey = key)!!
        assertEquals("new-chapter", next.positions.getValue(shown.book.ref.key).chapterId)
        assertNull(next.copy(books = listOf(second)).continueReadingBook(bookKey = key))
        assertNull(next.copy(positions = emptyMap()).continueReadingBook(bookKey = key))
    }

    @Test fun unknownProgressAndMissingChapterHaveUsableFallbacks() {
        val legacy = state.copy(positions = mapOf(first.book.ref.key to Position("chapter")))
        assertNull(legacy.readingWidgetCard()!!.percent)
        assertNull(legacy.readingWidgetCard()!!.chapterNumber)
        assertNull(legacy.copy(positions = mapOf(first.book.ref.key to Position(""))).readingWidgetCard())
    }
}
