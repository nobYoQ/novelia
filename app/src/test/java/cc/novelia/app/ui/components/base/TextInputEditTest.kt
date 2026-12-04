package cc.novelia.app.ui.components.base

import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Test

class TextInputEditTest {
    private fun frame(text: String, composing: TextRange? = null, caret: Int = text.length) =
        TextInputFrame(text, TextRange(caret), composing)

    @Test fun editingOrCancellingPinyinDoesNotAnimate() {
        val frames = listOf(frame(""), frame("s", TextRange(0, 1)), frame("shu", TextRange(0, 3)),
            frame("sh", TextRange(0, 2)), frame(""))
        frames.zipWithNext().forEach { (old, new) ->
            val edit = textInputEdit(old, new)
            assertEquals(emptyList<TextRange>(), edit.added)
            assertEquals(emptyList<TextRange>(), edit.removed)
        }
    }

    @Test fun commitsOnlyTheConvertedPartIncludingACompositionOnlyCommit() {
        val pinyin = frame("搜shuming", TextRange(1, 8))
        val partial = frame("搜书ming", TextRange(2, 6))
        val candidate = frame("搜书名", TextRange(2, 3))
        val first = textInputEdit(pinyin, partial)
        assertEquals(listOf(TextRange(1, 2)), first.added)
        assertEquals(emptyList<TextRange>(), first.removed)
        assertEquals(emptyList<TextRange>(), textInputEdit(partial, candidate).added)
        assertEquals(listOf(TextRange(2, 3)), textInputEdit(candidate, frame("搜书名")).added)
        assertEquals(listOf(TextRange(1, 3)), textInputEdit(pinyin, frame("搜书名")).added)
    }

    @Test fun repeatedCharactersFallFromTheCaretAndRemainingFadeMovesWithTheText() {
        val edit = textInputEdit(frame("哈哈哈哈", caret = 2), frame("哈哈哈", caret = 1))
        assertEquals(listOf(TextRange(1, 2)), edit.removed)
        assertEquals(listOf(TextRange(1, 3)), edit.survivingParts(TextRange(2, 4)))
        val replaced = textInputEdit(TextInputFrame("书名作者", TextRange(3, 1)), frame("书🦊者", caret = 3))
        assertEquals(listOf(TextRange(1, 3)), replaced.removed)
        assertEquals(listOf(TextRange(1, 3)), replaced.added)
        val emoji = textInputEdit(frame("书😀"), frame("书😁"))
        assertEquals(listOf(TextRange(1, 3)), emoji.removed)
        assertEquals(listOf(TextRange(1, 3)), emoji.added)
    }
}
