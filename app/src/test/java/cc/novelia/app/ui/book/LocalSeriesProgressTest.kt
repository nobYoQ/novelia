package cc.novelia.app.ui.book

import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.SavedBook
import org.junit.Assert.*
import org.junit.Test

class LocalSeriesProgressTest {
    private val volume = SavedBook(BookCard(BookRef("local", "volume"), "第一卷", total = 4))
    private val last = Position("last", chapterIndex = 3, chapterCount = 4)

    @Test fun reachingTheLastChapterIsNotCompletionWithoutAnEndMarker() {
        val legacy = localSeriesProgress(volume, last)
        assertFalse(legacy.finished)
        assertNull(legacy.percent)
        val started = localSeriesProgress(volume, last.copy(index = 1, paragraphCount = 64))
        assertFalse(started.finished)
        assertEquals(75, started.percent)
    }

    @Test fun completionHonorsBothTheLastChapterMarkerAndManualStatus() {
        val complete = last.copy(chapterCompleted = true)
        assertTrue(localSeriesProgress(volume, complete).finished)
        assertEquals(100, localSeriesProgress(volume, complete).percent)
        assertFalse(localSeriesProgress(volume, complete.copy(chapterIndex = 2)).finished)
        assertTrue(localSeriesProgress(volume.copy(status = "读完"), null).finished)
    }

    @Test fun unknownChapterProgressDoesNotBecomeUnread() {
        assertNull(localSeriesProgress(volume, Position("legacy")).percent)
        assertEquals(0, localSeriesProgress(volume, null).percent)
    }
}
