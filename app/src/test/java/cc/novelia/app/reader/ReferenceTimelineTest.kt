package cc.novelia.app.reader

import cc.novelia.app.data.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ReferenceTimelineTest {
    private val toc = listOf("early", "middle", "late").map { TocItem(it, chapterId = it) }
    private val book = BookRef("local", "own")
    private val stranger = ReaderReference(id = "person", name = "旅人", description = "陌生人")
    private val mentor = ReaderReference(id = "mentor", name = "导师")
    private val link = ReferenceRelation(mentor.id, "老师")
    private val middle = ReferenceTimeline(toc, "middle", 3)
    private val early = ReferenceTimeline(toc, "early", 0)
    private val late = ReferenceTimeline(toc, "late", 0)

    @Test fun identityAndRelationshipsFollowTheChapterNotTheMostRecentEdit() {
        val revealed = stranger.copy(name = "露娜", aliases = listOf("小露"), description = "城主", relations = listOf(link))
        val newest = late.record(stranger, revealed, true)
        val both = middle.record(newest, stranger.copy(description = "信使"), true)
        assertEquals("陌生人", early.project(both)!!.description)
        assertEquals("信使", middle.project(both)!!.description)
        assertFalse(middle.project(both)!!.matches("小露"))
        assertTrue(middle.project(both)!!.relations.isEmpty())
        val full = late.project(both)!!
        assertEquals("城主", full.description)
        assertTrue(full.matches("小露"))
        assertEquals(mentor, full.connections(listOf(mentor, full)).single().other)
        assertTrue(mentor.connections(listOf(mentor, full)).single().incoming)
        assertTrue(full.connections(listOf(full)).isEmpty())
        assertTrue(full.revisions.isEmpty())
        val updated = middle.record(both, middle.project(both)!!.copy(description = "送信人"), false)
        assertEquals("送信人", middle.project(updated)!!.description)
        assertEquals("城主", late.project(updated)!!.description)
    }

    @Test fun scopedCreationAndUnresolvedChaptersDoNotExposeNewNames() {
        val local = middle.record(null, stranger, true)
        assertNull(early.project(local))
        assertNotNull(middle.project(local))
        assertNotNull(late.project(local))
        assertNull(ReferenceTimeline(emptyList(), "late", 7).project(local))
        assertNotNull(early.project(middle.record(local, local, false)))
        assertNotNull(early.project(middle.record(null, stranger, false)))
        assertTrue(middle.record(stranger, stranger, true).revisions.isEmpty())
    }

    @Test fun aHiddenQuoteSurvivesEditingAndAnExplicitlySelectedQuoteIsImmediatelyVisible() {
        val q = ReferenceQuote("middle", "相遇", 3, "原句")
        val earlier = q.copy(paragraph = 2)
        val unknown = q.copy(chapterId = "unknown")
        val future = q.copy(chapterId = "late")
        val item = stranger.copy(quotes = listOf(earlier, q, unknown, future))
        assertEquals(listOf(earlier), middle.project(item)!!.quotes)
        assertEquals(listOf(earlier, q), ReferenceTimeline(toc, "middle", 3, q).project(item)!!.quotes)
        val edited = middle.record(item, middle.project(item)!!.copy(quotes = emptyList()), true)
        assertEquals(listOf(q, unknown, future), edited.quotes)
        assertEquals(listOf(q), late.project(edited)!!.quotes)
    }

    @Test fun aCrossParagraphQuoteUnlocksOnlyAfterTheFinalParagraph() {
        val q = ReferenceQuote("middle", "相遇", 1, "第一段\n\n尾段", endParagraph = 5)
        val legacy = q.copy(endParagraph = null)
        val saved = stranger.copy(quotes = listOf(q))
        assertTrue(middle.project(saved)!!.quotes.isEmpty())
        assertTrue(ReferenceTimeline(toc, "middle", 5).project(saved)!!.quotes.isEmpty())
        assertEquals(listOf(q), ReferenceTimeline(toc, "middle", 6).project(saved)!!.quotes)
        val old = stranger.copy(quotes = listOf(legacy))
        assertTrue(ReferenceTimeline(toc, "middle", 9).project(old)!!.quotes.isEmpty())
        assertEquals(listOf(legacy), ReferenceTimeline(toc, "middle", 1, q).project(old)!!.quotes)
        assertEquals(listOf(legacy), late.project(old)!!.quotes)
        assertThrows(IllegalArgumentException::class.java) {
            LibraryState().updateReference(book, null, stranger.copy(quotes = listOf(q.copy(endParagraph = 0))))
        }
    }

    @Test fun deletingARelatedEntryRemovesBothHistoricalAndCurrentLinks() {
        val row = stranger.copy(relations = listOf(link))
        val latest = late.record(row, row.copy(name = "露娜"), true)
        val state = LibraryState(readerReferences = mapOf(book.key to listOf(latest, mentor)))
        val remaining = state.updateReference(book, mentor, null)
        remaining.validateReferences()
        val saved = remaining.readerReferences.getValue(book.key).single()
        assertTrue(saved.relations.isEmpty())
        assertTrue(saved.revisions.getValue("late").relations.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { remaining.updateReference(book, saved, latest) }
    }

    @Test fun previousVolumesRespectManualOrderAndBringNoForeignLinksOrQuotations() {
        val parent = BookRef("local-series", "all")
        val last = BookRef("local", "end")
        val first = BookRef("local", "start")
        val books = listOf(SavedBook(BookCard(parent, "总集"), volumeOrder = listOf(first.key, book.key, last.key))) +
            listOf(last, book, first).map { SavedBook(BookCard(it, it.id), parentWenkuKey = parent.key) }
        val old = late.record(stranger, stranger.copy(name = "露娜", relations = listOf(link)), true)
            .copy(quotes = listOf(ReferenceQuote("early", "初遇", 1, "初次登场")))
        val state = LibraryState(books = books, readerReferences = mapOf(first.key to listOf(old, mentor), last.key to listOf(stranger)))
        assertTrue(state.previousReferenceVolumes(first).isEmpty())
        val earlier = state.previousReferenceVolumes(book)
        assertEquals(listOf(first), earlier.map { it.ref })
        val inherited = state.inheritedReferences(earlier, listOf(mentor)) { assertEquals(first, it); toc }.single()
        assertEquals("露娜", inherited.name)
        assertEquals("start", inherited.inheritedFrom)
        assertTrue(inherited.id.isEmpty() && inherited.quotes.isEmpty() && inherited.relations.isEmpty())
        assertNull(middle.record(null, inherited, true).inheritedFrom)
        assertTrue(state.inheritedReferences(earlier, emptyList()) { emptyList() }.isEmpty())
    }

    @Test fun crossVolumeSearchSharesLimitsAndUsesOnlyThePrecedingVolume() = runBlocking {
        val window = ReferenceWindow("early", "开篇", emptyList(), BookSearchBoundary("early", 0, 0))
        val first = ReferenceVolume(BookRef("local", "start"), "第一卷")
        val loaded = mutableListOf<String>()
        val result = referenceHistory(window, toc, listOf("露娜"), ReaderSettings(mode = "jp"),
            load = { error("当前卷没有前文") }, earlier = listOf(first), volumeToc = { toc },
            loadEarlier = { ref, chapter ->
                assertEquals(first.ref, ref)
                loaded.add(chapter)
                Chapter(paragraphs = listOf("露娜是北方学院的书记员。"))
            }, chapterLimit = 1)
        assertEquals(listOf("late"), loaded)
        assertEquals("第一卷 · late", result.hits.single().title)
        assertTrue(result.limited)
        val unknown = referenceHistory(window, emptyList(), listOf("露娜"), ReaderSettings(),
            load = { null }, earlier = listOf(first), volumeToc = { error("未知章节不能跨卷") })
        assertTrue(unknown.hits.isEmpty())
    }

    @Test fun draftPrefersDescriptionAndNeverIncludesALaterSentence() = runBlocking {
        val window = ReferenceWindow("middle", "相遇", emptyList(), BookSearchBoundary("middle", 0, 0))
        val result = referenceHistory(window, toc, listOf("露娜"), ReaderSettings(mode = "jp"), load = {
            Chapter(paragraphs = listOf("雨停了。露娜是学院的书记员。旁人并不知情。", "露娜推门离开了。", "露娜推门离开了。"))
        })
        assertEquals(listOf("露娜是学院的书记员。", "露娜推门离开了。"), result.suggestions().map { it.text })
        assertEquals("early", result.suggestions().first().source)
    }
}
