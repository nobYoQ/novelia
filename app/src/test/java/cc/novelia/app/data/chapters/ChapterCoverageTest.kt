package cc.novelia.app.data.chapters

import cc.novelia.app.data.model.TocItem
import org.junit.Assert.*
import org.junit.Test

class ChapterCoverageTest {
    @Test fun countsOnlyUniqueDirectoryIdsAndStopsAtFirstHole() {
        val toc = listOf(TocItem("卷"), TocItem(chapterId = "a"), TocItem(chapterId = "a"),
            TocItem(chapterId = "b"), TocItem(chapterId = "c"), TocItem(chapterId = "d"))
        val known = setOf("a", "b", "d", "removed")
        val status = chapterCoverage(toc.chapterIds(), known, "b")
        assertEquals(4, status.total)
        assertEquals(75, status.percent)
        assertEquals(1, status.continuous)
        assertEquals(listOf("c"), status.nextMissing)
        assertEquals(2, chapterCoverage(toc.chapterIds(), known, null).continuous)
        assertEquals(0, chapterCoverage(toc.chapterIds(), known, "c").continuous)
        assertNull(chapterCoverage(toc.chapterIds(), known, "removed").continuous)
    }

    @Test fun sparseMissingBatchesUseAtMostTwoHundredAndEventuallyCoverTheBook() {
        val ids = (1..610).map { it.toString() }
        val cached = ids.filter { it.toInt() % 2 == 0 }.toMutableSet()
        val first = chapterCoverage(ids, cached, "1")
        assertEquals(305, first.missing)
        assertEquals(200, first.nextMissing.size)
        assertEquals("399", first.nextMissing.last())
        cached += first.nextMissing
        val second = chapterCoverage(ids, cached, "398")
        assertEquals(105, second.nextMissing.size)
        assertEquals(3, second.continuous)
        cached += second.nextMissing
        assertEquals(100, chapterCoverage(ids, cached, "1").percent)
        assertTrue(chapterCoverage(ids, cached, "1").nextMissing.isEmpty())
        assertEquals(0, chapterCoverage(emptyList(), cached, null).percent)
    }
}
