package cc.novelia.app.ui.reader

import androidx.compose.ui.text.TextRange
import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.model.EpubReadingPart
import cc.novelia.app.data.model.Note
import cc.novelia.app.reader.*
import org.junit.Assert.*
import org.junit.Test

class SelectionDocumentTest {
    private val paragraphs = listOf(
        ReadingParagraph(2, listOf(TextPart("日文", "日文"), TextPart("甲乙", "gpt"))),
        ReadingParagraph(3, emptyList(), localImageId = "picture"),
        ReadingParagraph(4, listOf(TextPart("丙丁", "gpt"), TextPart("原文", "日文"))),
        ReadingParagraph(5, listOf(TextPart("戊己", "gpt"))),
        ReadingParagraph(6, listOf(TextPart("缺少译文", "日文"))),
        ReadingParagraph(7, listOf(TextPart("下一章", "gpt"))))
    private val chapter = Chapter(epubParts = listOf(EpubReadingPart("a", 2, 0, emptyMap()), EpubReadingPart("b", 7, 1, emptyMap())))
    private val coordinates = ReaderChapterCoordinates(chapter, "a", paragraphs)
    private val document = SelectionDocument(paragraphs, coordinates)
    private val first = BodySelection(paragraphs.first(), 1, 1, 2)

    @Test fun paragraphCardsMarkEachSkippedRunOnceAndKeepAdjacentBilingualParagraphsTogether() {
        val paragraphs = listOf(1, 3, 6, 8, 10, 11, 14, 16, 20)
        val excerpts = mapOf(3 to "甲", 6 to "乙", 11 to "丙", 16 to "丁")
        assertEquals("甲\n\n乙\n\n…\n\n丙\n\n…\n\n丁", paragraphCardText(paragraphs, excerpts::get))
        assertEquals("乙", paragraphCardText(paragraphs) { if (it == 6) "乙" else null })
        assertEquals("", paragraphCardText(paragraphs) { null })
    }

    @Test fun reverseAndForwardUseTheSameRelativeOffsetsAndSkipImages() {
        val forward = document.between(first, SelectionEnd(2, 1), SelectionEnd(5, 1))!!
        val backward = document.between(first, SelectionEnd(5, 1), SelectionEnd(2, 1))!!
        assertEquals(forward.segments(2), backward.segments(2))
        assertEquals(listOf(0, 2, 3), forward.segments(2).map { it.paragraph })
        assertEquals("乙\n\n丙丁\n\n戊", forward.quote)
        assertEquals(2, backward.focus.paragraph.index)
        val restored = document.restore(document.save(backward), emptyList())!!
        assertEquals(backward.segments(2), restored.segments(2))
        assertEquals(backward.focus, restored.focus)
        assertNull(document.next(forward, 1))
        val clamped = document.between(first, SelectionEnd(2, 1), SelectionEnd(7, 3))!!
        assertEquals(5, clamped.last.paragraph.index)
        assertEquals("戊己", clamped.last.quote)
        val onlyNext = SelectionDocument(paragraphs.filter { it.index != 6 }, coordinates)
        assertEquals(5, onlyNext.between(first, SelectionEnd(2, 1), SelectionEnd(7, 3))!!.last.paragraph.index)
    }

    @Test fun comparisonTracksTheEditionAcrossReorderedPartsAndMissingParagraphs() {
        val scope = listOf(
            ReadingParagraph(2, listOf(TextPart("春天", "译文"), TextPart("晴空", "日文"), TextPart("春日晴", "译文"))),
            ReadingParagraph(3, listOf(TextPart("夏雨", "日文"), TextPart("夏天", "译文"))),
            ReadingParagraph(4, listOf(TextPart("秋天", "译文"), TextPart("叶落", "译文"), TextPart("秋风", "日文"))))
        val editions = passageVersions(scope)
        assertEquals(listOf("译文 1", "日文原文", "译文 2"), editions.values.toList())
        val source = SelectionPassage(scope, PassageVersion("original", 0), 2)
        val original = source.selection(TextRange(source.text.length - 1, 1))!!
        assertEquals("空\n\n夏雨\n\n秋", original.quote)
        assertEquals(original.first, original.focus)
        assertEquals(TextRange(1, source.text.length - 1), source.rangeOf(original))
        val translation = SelectionPassage(scope, PassageVersion("译文", 1), 2)
        assertEquals("春日晴\n\n〔第 2 段暂无此版本〕\n\n叶落", translation.text)
        assertNull(translation.rangeOf(original))
        assertNull(translation.selection(TextRange(5, translation.text.indexOf('〕') + 1)))
        val selected = translation.selection(translation.paragraphRange(original))!!
        assertEquals("春日晴\n\n叶落", selected.quote)
        assertEquals(listOf(2, 1), selected.pieces.map { it.part })
        val mark = Note("comparison", "book", "a", 0, selected.quote, "", bookmarked = false, segments = selected.segments(2))
        assertEquals(listOf(TextRange(0, 3), TextRange(translation.text.length - 2, translation.text.length)),
            translation.rangesFor(mark, 2))
        val withOneMore = scope + ReadingParagraph(5, listOf(TextPart("寒冬", "译文"), TextPart("冬雪", "译文")))
        val extended = SelectionDocument(withOneMore, coordinates).extend(selected, 1) { fail(it) }!!
        assertEquals("春日晴\n\n叶落\n\n冬雪", extended.quote)
        assertEquals(listOf(2, 4, 5), extended.pieces.map { it.paragraph.index })
    }

    @Test fun speechUsesTheSelectedTextAndSourceOffsetOfEachParagraph() {
        val span = document.between(first, SelectionEnd(5, 1), SelectionEnd(2, 1))!!
        assertEquals(listOf(SpeechSegment("乙", 2, "gpt", start = 1), SpeechSegment("丙丁", 4, "gpt"),
            SpeechSegment("戊", 5, "gpt")), span.speechSegments {})
    }

    @Test fun changedFragmentsFailIndependentlyAndKeepOneRecord() {
        val span = document.between(first, SelectionEnd(2, 1), SelectionEnd(5, 1))!!
        val note = Note("id", "book", "a", 0, span.quote, "批注", bookmarked = false, segments = span.segments(2))
        val shifted = paragraphs[2].copy(parts = listOf(TextPart("前文丙丁", "gpt")))
        val changed = paragraphs.toMutableList().apply {
            set(2, shifted)
            set(3, paragraphs[3].copy(parts = listOf(TextPart("完全改写", "gpt"))))
        }
        val reopened = SelectionDocument(changed, coordinates).reopen(note, first)
        assertEquals("id", reopened.recordId)
        assertEquals(2, reopened.pieces.size)
        assertEquals(2, reopened.last.start)
        assertTrue(note.validAnchor())
    }
}
