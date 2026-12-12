package cc.novelia.app.reader

import cc.novelia.app.data.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ReferenceSearchTest {
    private val settings = ReaderSettings(mode = "jp", indentSize = 0)
    private val toc = listOf(TocItem("目录"), TocItem("早期", chapterId = "a"), TocItem("近章", chapterId = "b"),
        TocItem("重复目录", chapterId = "b"), TocItem("现在", chapterId = "c"), TocItem("未来", chapterId = "d"))
    private fun window() = ReferenceWindow("c", "现在",
        listOf("序幕", "Luna 回来了。", "小露曾告诉我，Luna 的秘密", "露娜看到未来").mapIndexed { i, s ->
            ReadingParagraph(i, listOf(TextPart(s, "original")))
        }, BookSearchBoundary("c", 2, 8), ReferenceQuote("c", "现在", 2, "Luna"), TextPart("小露曾告诉我，", "original"))
    private val names = listOf("露娜", "Luna", "小露")

    @Test fun newestFirstAndEveryPreviewStopsBeforeTheSelection() = runBlocking {
        val loads = mutableListOf<String>()
        val result = referenceHistory(window(), toc, names, settings, load = {
            loads.add(it)
            Chapter(paragraphs = if(it == "a") listOf("很早以前，露娜") else listOf("小露来了", "又遇见了 luna"))
        }, onFirst = { assertTrue(loads.isEmpty()); assertEquals("小露", it.matched) })
        assertEquals(listOf("b", "a"), loads)
        assertEquals(listOf("c","c","b","b","a"), result.hits.map { it.chapterId })
        assertTrue(result.hits.none { "秘密" in it.context || "未来" in it.context || "秘密" in it.snippet })
        assertFalse(result.limited)
        assertEquals(0, result.missing)
    }

    @Test fun fallsBackToCurrentOnlyAndNeverFetchesLaterChapters() = runBlocking {
        val at = window().copy(selection = null, boundary = BookSearchBoundary("c", 1, 3))
        val result = referenceHistory(at, toc.filterNot { it.chapterId == "c" }, names, settings, load = { error("不应读其他章") })
        assertFalse(result.hasDirectory)
        assertTrue(result.hits.isEmpty())
        val cached = referenceHistory(at, toc, names, settings, load = { if(it == "a") Chapter(paragraphs = listOf("Luna")) else null })
        assertEquals(1, cached.missing)
        assertEquals("a", cached.hits.single().chapterId)
    }

    @Test fun boundedSearchSkipsOldFilesAndDuplicateAliasesInTheSameParagraph() = runBlocking {
        val limited = referenceHistory(window(), toc, names, settings, load = { error("不应打开文件") }, limit = 1)
        assertTrue(limited.limited)
        assertEquals(1, limited.hits.size)
        val cutoff = referenceHistory(window(), toc, names, settings, load = { Chapter(paragraphs = listOf("Luna 与小露")) }, chapterLimit = 1)
        assertTrue(cutoff.limited)
        assertEquals(1, cutoff.hits.count { it.chapterId == "b" })
        val budget = referenceHistory(window(), toc, names, settings, load = { null }, budget = 1)
        assertTrue(budget.limited)
    }

    @Test fun snippetCentersOnTheLastAliasEvenWhenTheLongerOriginalAlsoOccurs() = runBlocking {
        val text = "Luna" + "雨".repeat(180) + "小露回来了"
        val at = window().copy(paragraphs = listOf(ReadingParagraph(0, listOf(TextPart(text, "original")))),
            boundary = BookSearchBoundary("c", 1, 0))
        val hit = referenceHistory(at, emptyList(), names, settings, load = { error("只看本章") }).hits.single()
        assertEquals("小露", hit.matched)
        assertTrue("小露回来了" in hit.snippet)
    }

    @Test fun chapterIndexMatchesOriginalNamesAndAliasesOnlyBeforeTheAnchor() = runBlocking {
        val person = ReaderReference(name = "露娜", original = "Luna", aliases = listOf("小露"))
        val future = ReaderReference(name = "未来")
        val prologue = ReaderReference(name = "序幕")
        assertEquals(listOf(person, prologue), chapterReferences(listOf(future,person,prologue), window().before(settings)))
        assertEquals(listOf(prologue), chapterReferences(listOf(future,person,prologue), window().copy(
            boundary = BookSearchBoundary("c", 1, 0), selectedPrefix = null).before(settings)))
    }
}
