package cc.novelia.app.reader

import cc.novelia.app.data.model.*
import org.junit.Assert.*
import org.junit.Test

class InlineReferenceIndexTest {
    private val luna = ReaderReference("1", "露娜", original = "Luna", aliases = listOf("小露", "月"))
    private val school = ReaderReference("2", "露娜学院")
    private val moon = ReaderReference("3", "月亮", aliases = listOf("月"))
    private val index = InlineReferenceIndex(listOf(luna, school, moon))
    private fun part(text: String) = TextPart(text, "original")

    @Test fun longestNamesAcrossLanguagesKeepOriginalCharacterOffsets() {
        val p = ReadingParagraph(5, listOf(part("🌙露娜学院见到小露和露娜"), TextPart("luna 与 LUNA、Lunatic", "gpt", true)))
        val hits = index.matches(p, true)
        assertEquals(listOf("露娜学院", "小露", "露娜", "luna", "LUNA"),
            hits.map { p.parts[it.part].text.substring(it.start, it.end) })
        assertEquals(2, hits.first().start)
        assertEquals(school, hits.first().entries.single())
        assertEquals(listOf(0, 0, 0, 1, 1), hits.map { it.part })
    }

    @Test fun collisionsAreGroupedAndLinksAndActiveFootnotesStayClickable() {
        val p = ReadingParagraph(0, listOf(part("月露娜小露").copy(inline = listOf(
            InlineContent(1, 3, InlineKind.Link, "jump"), InlineContent(3, 5, InlineKind.Note, "footnote")))))
        assertEquals(listOf(luna, moon), index.matches(p, true).single().entries)
        assertEquals(listOf(0, 3), index.matches(p, false).map { it.start })
    }

    @Test fun latestAliasesMatchAcrossTheBookButPartialEnglishNamesAndPunctuationDoNot() {
        val archived = luna.copy(revisions = mapOf("2" to luna.copy(aliases = listOf("后来的名字")).profile()))
        val visible = ReferenceTimeline(listOf(TocItem("开头", chapterId = "1"), TocItem("结尾", chapterId = "2")), "1", 0)
        val names = InlineReferenceIndex(listOf(visible.project(archived), ReaderReference(name = "。")))
        val p = ReadingParagraph(0, listOf(part("后来的名字。ALuna Luna_ LuNa22。")))
        val hit = names.matches(p, true).single()
        assertEquals("后来的名字", p.parts[hit.part].text.substring(hit.start, hit.end))
        assertEquals(1, names.matches(ReadingParagraph(1, listOf(part("看见LUNA了"))), true).size)
    }
}
