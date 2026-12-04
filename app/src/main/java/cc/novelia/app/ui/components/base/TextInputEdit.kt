package cc.novelia.app.ui.components.base

import androidx.compose.ui.text.TextRange

internal data class TextInputFrame(val text: String, val selection: TextRange, val composition: TextRange? = null)

internal class TextInputEdit(
    private val start: Int, private val oldEnd: Int, private val newEnd: Int,
    private val composition: TextRange?,
    val removed: List<TextRange>, val added: List<TextRange>,
) {
    /** 已在淡入的文字继续使用原计时，只随本次修改移动或缩短其范围。 */
    fun survivingParts(range: TextRange): List<TextRange> = buildList {
        addAll(committedParts(range.min, minOf(range.max, start), composition))
        val delta = newEnd - oldEnd
        addAll(committedParts(maxOf(range.min, oldEnd) + delta, range.max + delta, composition))
    }
}

private fun MutableList<TextRange>.addRange(start: Int, end: Int) {
    if (start < end) add(TextRange(start, end))
}

private fun committedParts(start: Int, end: Int, composing: TextRange?): List<TextRange> = buildList {
    if (composing == null) addRange(start, end) else {
        addRange(start, minOf(end, composing.min))
        addRange(maxOf(start, composing.max), end)
    }
}

internal fun textInputEdit(before: TextInputFrame, after: TextInputFrame): TextInputEdit {
    val old = before.text
    val new = after.text
    if (old == new) {
        val committed = before.composition?.let { committedParts(it.min, it.max, after.composition) }.orEmpty()
        return TextInputEdit(old.length, old.length, new.length, after.composition, emptyList(), committed)
    }
    // 重复字以实际选区/光标为锚点。只按字符串取最长公共前缀会把中间的退格画在末尾。
    val anchor = minOf(before.selection.min, after.selection.min)
    var start = 0
    while (start < anchor && old[start] == new[start]) start++
    var oldEnd = old.length
    var newEnd = new.length
    while (oldEnd > start && newEnd > start && old[oldEnd - 1] == new[newEnd - 1]) {
        oldEnd--
        newEnd--
    }
    while (start < oldEnd && start < newEnd && old[start] == new[start]) start++
    // 两个不同的 Emoji 或扩展汉字可能共享一个 UTF-16 代理项。
    if (old.splitsCodePoint(start) || new.splitsCodePoint(start)) start--
    if (old.splitsCodePoint(oldEnd) || new.splitsCodePoint(newEnd)) {
        oldEnd++
        newEnd++
    }

    val removed = committedParts(start, oldEnd, before.composition)
    val added = committedParts(start, newEnd, after.composition).toMutableList()
    before.composition?.let { composing ->
        // 有的输入法先显示候选汉字，再仅清除或缩短组合区。把这部分也视为上屏。
        // 保留替换范围两侧、来自旧组合区的字符；替换范围本身已在 added 内。
        added += committedParts(composing.min, minOf(composing.max, start), after.composition)
        val delta = newEnd - oldEnd
        added += committedParts(maxOf(composing.min, oldEnd) + delta, composing.max + delta, after.composition)
    }
    return TextInputEdit(start, oldEnd, newEnd, after.composition, removed, added)
}

private fun String.splitsCodePoint(offset: Int) =
    offset > 0 && offset < length && this[offset].isLowSurrogate() && this[offset - 1].isHighSurrogate()
