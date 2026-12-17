package cc.novelia.app.ui.reader

import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.reader.ChapterSeekAnchor
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.TextPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PreparedScrollChapterTest {
    @Test fun reusesPreparedIndexUnlessIndentOrTranslationLabelsChangeCharacterOffsets() {
        val paragraph = ReadingParagraph(0, listOf(TextPart("原文", "jp"), TextPart("译文", "gpt")))
        val settings = ReaderSettings(indent = false, parallel = false)
        val chapter = PreparedScrollChapter(listOf(paragraph), settings)
        val original = chapter.seekIndex(settings)
        assertSame(original, chapter.seekIndex(settings.copy(fontSize = 24f)))
        // 两个片段之间的换行也占一个字符，5、9、13 个字符的中点都向上取整。
        assertEquals(ChapterSeekAnchor(0, 3), original.anchorAt(.5f))
        val indented = settings.copy(indent = true, indentSize = 2)
        assertEquals(ChapterSeekAnchor(0, 5), chapter.seekIndex(indented).anchorAt(.5f))
        assertEquals(ChapterSeekAnchor(0, 7), chapter.seekIndex(indented.copy(parallel = true)).anchorAt(.5f))
    }
}
