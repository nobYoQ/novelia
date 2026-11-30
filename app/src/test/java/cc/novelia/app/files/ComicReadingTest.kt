package cc.novelia.app.files

import cc.novelia.app.data.model.*
import cc.novelia.app.files.comic.*
import cc.novelia.app.ui.reader.comic.ComicSection
import cc.novelia.app.ui.reader.comic.startPosition
import org.junit.Assert.*
import org.junit.Test

class ComicReadingTest {
    @Test fun spreadsRespectChapterBoundariesAndKeepBothHalvesOfWidePages() {
        val portrait = cc.novelia.app.reader.ComicPage(java.io.File("p"), 200, 300)
        val pages = List(8) { if (it == 6) portrait.copy(width = 500) else portrait }
        val chapters = listOf(ComicSection("a", "甲", 0, 3), ComicSection("b", "乙", 3, 1),
            ComicSection("c", "丙", 4, 1), ComicSection("d", "丁", 5, 3))
        val layout = cc.novelia.app.ui.reader.comic.ComicFrames(pages, chapters, spread = true, split = true, rtl = true)
        assertEquals(listOf(0, 2, 3, 5, 6, 6, 7), layout.frames.map { it.page })
        assertEquals(listOf(1, 4), layout.frames.mapNotNull { it.partner })
        assertEquals(layout.first[3], layout.frameFor(4, -1))
        assertEquals(4, layout.frameFor(6, 1))
        assertEquals(5, layout.lastFrame(6))
    }

    private fun document(vararg paths: String) = LocalDocument("book", "作品", "cbz", emptyList(),
        archivePages = paths.map { ArchivePage(it, 200, 300) })

    @Test fun detectsWrapperAndKeepsLoosePagesAndNestedImages() {
        val doc = document("作品/前言.png", "作品/第1话/a.png", "作品/第1话/附录/b.png", "作品/第2话/a.png")
        val choices = doc.archiveChapterChoices()
        assertEquals(listOf("散页", "第1话", "第2话"), choices.map { it.title })
        assertEquals(doc.archivePages.indices.map { "novelia-archive:$it" }, choices.flatMap { it.paragraphs })
        assertTrue(document("作品/01.png", "作品/02.png").archiveChapterChoices().isEmpty())
        assertTrue(doc.copy(comicSeries = true).archiveChapterChoices().isEmpty())
    }

    @Test fun fragmentOverridesResumeAndLegacyHalfUsesOriginalReadingDirection() {
        val chapter = ComicSection("spine", "章节", 10, 5, mapOf("start" to 1, "end" to 3))
        val old = Position("spine", 5, offset = 1)
        val rtl = ComicReadingMode.RightToLeft
        assertEquals(14, chapter.startPosition(old, null, rtl, true).page)
        assertEquals(0, chapter.startPosition(old, null, rtl, true).half)
        assertEquals(1, chapter.startPosition(old, null, ComicReadingMode.LeftToRight, true).half)
        assertEquals(11, chapter.startPosition(old, "start", rtl, true).page)
        assertEquals(13, chapter.startPosition(old, "end", rtl, true).page)
        assertEquals(10, chapter.startPosition(old, "", rtl, true).page)
        assertEquals(10, chapter.startPosition(old, "失效锚点", rtl, true).page)
        for (mode in ComicReadingMode.entries) {
            val restored = chapter.startPosition(old.copy(offset = 560, comicHalf = 0), null, mode, true)
            assertEquals(560, restored.offset)
            assertEquals(0, restored.half)
        }
    }

    @Test fun onlyUnambiguousRenamesReuseAChapter() {
        fun stamp(value: Long) = mutableMapOf("1.png" to SeriesPageStamp(200, value))
        val old = mutableMapOf("原名" to stamp(1), "修订" to stamp(2), "甲" to stamp(3), "乙" to stamp(3))
        val fresh = mutableMapOf("新名" to stamp(1), "修订" to stamp(9), "丙" to stamp(3))
        val diff = seriesChanges(old, fresh)
        assertEquals(mapOf("原名" to "新名"), diff.renamed)
        assertEquals(listOf("修订"), diff.revised)
        assertEquals(listOf("丙"), diff.added)
        assertEquals(setOf("甲", "乙"), diff.retained.toSet())
    }

    @Test fun revisionPreservesPageByPathAndClampsAfterRemoval() {
        val chapter = LocalChapter("stable", "原名", emptyList())
        val old = document("原名/2.png", "原名/3.png").copy(chapters = listOf(chapter))
        val fresh = document("新名/1.png", "新名/2.png", "新名/3.png").copy(chapters = listOf(chapter.copy(title = "新名")))
        val position = Position("stable", 2, offset = 48, comicHalf = 1, chapterCompleted = true)
        val migrated = position.afterSeriesRefresh(old, fresh)
        assertEquals(3, migrated.index)
        assertEquals("新名", migrated.title)
        assertEquals(48, migrated.offset)
        assertEquals(1, migrated.comicHalf)
        val removed = migrated.afterSeriesRefresh(fresh, fresh.copy(archivePages = fresh.archivePages.take(1)))
        assertEquals(1, removed.index)
        assertEquals(0, removed.offset)
        assertEquals(-1, removed.comicHalf)
        assertFalse(removed.chapterCompleted)
    }
}
