package cc.novelia.app.ui.reader

import cc.novelia.app.data.model.Note
import cc.novelia.app.data.model.NoteSegment
import cc.novelia.app.reader.ReaderChapterCoordinates
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.annotationSource
import cc.novelia.app.reader.noteMatch
import cc.novelia.app.reader.selectionFor
import cc.novelia.app.reader.speechSelection

internal data class SelectionEnd(val paragraph: Int, val offset: Int)

internal data class BodySpan(val pieces: List<BodySelection>, val focus: BodySelection, val recordId: String? = null) {
    constructor(pick: BodySelection) : this(listOf(pick), pick)
    val first get() = pieces.first()
    val last get() = pieces.last()
    val quote get() = pieces.joinToString("\n\n") { it.quote }
    val length get() = pieces.sumOf { it.end - it.start } + (pieces.size - 1) * 2
    fun end(start: Boolean) = if (start) SelectionEnd(first.paragraph.index, first.start) else SelectionEnd(last.paragraph.index, last.end)
    fun inParagraph(index: Int) = pieces.getOrNull(pieces.binarySearchBy(index) { it.paragraph.index })
    fun speechSegments(checkCancelled: () -> Unit) = pieces.flatMap { piece ->
        checkCancelled()
        val anchor = requireNotNull(selectionFor(piece.paragraph, piece.part, piece.start, piece.end))
        speechSelection(piece.quote, piece.paragraph.index, anchor.source, anchor.occurrence, anchor.start, checkCancelled)
    }

    fun segments(chapterStart: Int) = pieces.map { piece ->
        val range = requireNotNull(selectionFor(piece.paragraph, piece.part, piece.start, piece.end))
        NoteSegment(piece.paragraph.index - chapterStart, range.source, range.occurrence, range.start, range.end, piece.quote)
    }
}

/** 拖动、按钮延伸和重新打开批注共用原始段号。分页与列表回收只改变可见几何。 */
internal class SelectionDocument(private val paragraphs: List<ReadingParagraph>, private val chapters: ReaderChapterCoordinates) {
    private fun index(source: Int) = paragraphs.binarySearchBy(source) { it.index }

    fun reopen(note: Note, touched: BodySelection): BodySpan {
        val base = chapters.part(note.chapterId).start
        val pieces = note.segments.mapNotNull { segment ->
            val i = index(base + segment.paragraph)
            val p = paragraphs.getOrNull(i) ?: return@mapNotNull null
            noteMatch(note, p, i, base)?.let { BodySelection(p, it.part, it.start, it.end) }
        }.ifEmpty { listOf(touched) }
        return BodySpan(pieces, touched, note.id)
    }

    /** 只保存端点，不把长篇摘录写进 Activity 的状态包。 */
    fun save(span: BodySpan): List<Any> {
        val focus = span.focus
        val range = requireNotNull(selectionFor(focus.paragraph, focus.part, focus.start, focus.end))
        return arrayListOf(span.first.paragraph.index, span.first.start, span.last.paragraph.index, span.last.end,
            focus.paragraph.index, focus.focusOffset, range.source, range.occurrence, span.recordId.orEmpty(), span.quote.hashCode())
    }

    fun restore(values: List<Any>, notes: List<Note>): BodySpan? {
        val p = paragraphs.getOrNull(index(values[4] as Int)) ?: return null
        val slot = p.parts.indices.filter { annotationSource(p.parts[it]) == values[6] }.getOrNull(values[7] as Int) ?: return null
        val offset = values[5] as Int
        if (offset !in p.parts[slot].text.indices) return null
        val word = BodySelection(p, slot, offset, offset + 1, offset)
        val note = notes.firstOrNull { it.id == values[8] }
        if (note != null) {
            val match = noteMatch(note, p, p.index, chapters.part(note.chapterId).start) ?: return null
            return reopen(note, word.copy(start = match.start, end = match.end))
        }
        val span = between(word, SelectionEnd(values[0] as Int, values[1] as Int),
            SelectionEnd(values[2] as Int, values[3] as Int)) ?: return null
        val focus = span.inParagraph(p.index) ?: return null
        return span.takeIf { it.quote.hashCode() == values[9] }?.copy(focus = focus.copy(focusOffset = offset))
    }

    private fun part(p: ReadingParagraph, template: BodySelection): Int? {
        val reference = template.paragraph.parts
        val source = annotationSource(reference[template.part])
        val occurrence = reference.take(template.part).count { annotationSource(it) == source }
        return p.parts.indices.filter { annotationSource(p.parts[it]) == source }.getOrNull(occurrence)
    }

    fun inDocument(span: BodySpan): BodySpan? {
        val pieces = span.pieces.map { piece ->
            val p = paragraphs.getOrNull(index(piece.paragraph.index)) ?: return null
            val slot = part(p, piece) ?: return null
            if (p.parts[slot].text != piece.text) return null
            piece.copy(paragraph = p, part = slot)
        }
        val focus = pieces.firstOrNull { it.paragraph.index == span.focus.paragraph.index } ?: return null
        return BodySpan(pieces, focus.copy(focusOffset = span.focus.focusOffset), span.recordId)
    }

    fun next(span: BodySpan, direction: Int): SelectionEnd? {
        val edge = if (direction < 0) span.first else span.last
        var i = index(edge.paragraph.index) + direction
        while (i in paragraphs.indices) {
            val p = paragraphs[i]
            if (chapters.at(p.index).id != chapters.at(edge.paragraph.index).id) return null
            if (p.imageUrl == null && p.localImageId == null) {
                val text = p.parts[part(p, edge) ?: return null].text
                if (text.isNotEmpty()) return SelectionEnd(p.index, if (direction < 0) 0 else text.length)
            }
            i += direction
        }
        return null
    }

    fun extend(span: BodySpan, direction: Int, onLimit: (String) -> Unit): BodySpan? {
        val moving = next(span, direction) ?: return null
        val forward = direction > 0
        val edge = if (forward) span.last else span.first
        val fixed = SelectionEnd(edge.paragraph.index, if (forward) edge.start else edge.end)
        val extension = between(edge, fixed, moving, onLimit) ?: return null
        val pieces = if (forward) span.pieces.dropLast(1) + extension.pieces else extension.pieces + span.pieces.drop(1)
        val result = BodySpan(pieces, extension.focus)
        if (result.length <= 100_000) return result
        onLimit("选文最多 100,000 个字符")
        return null
    }

    fun between(template: BodySelection, fixed: SelectionEnd, moving: SelectionEnd, onLimit: (String) -> Unit = {}): BodySpan? {
        val origin = index(fixed.paragraph)
        val target = index(moving.paragraph)
        if (origin < 0 || target < 0 || fixed == moving) return null
        val forward = target > origin || target == origin && moving.offset > fixed.offset
        val step = if (forward) 1 else -1
        val pieces = mutableListOf<BodySelection>()
        var i = origin
        var length = 0
        while (true) {
            val p = paragraphs[i]
            if (chapters.at(p.index).id != chapters.at(fixed.paragraph).id) { onLimit("已到本章边界"); break }
            if (p.imageUrl == null && p.localImageId == null) {
                val slot = part(p, template)
                if (slot == null) { onLimit("相邻段落缺少所选文本版本"); break }
                val text = p.parts[slot].text
                val a = if (i == origin) fixed.offset else if (forward) 0 else text.length
                val b = if (i == target) moving.offset.coerceIn(0, text.length) else if (forward) text.length else 0
                if (a !in 0..text.length) return null
                val start = minOf(a, b)
                val end = maxOf(a, b)
                if (end > start) {
                    length += end - start + if (pieces.isEmpty()) 0 else 2
                    if (length > 100_000) { onLimit("选文最多 100,000 个字符"); break }
                    pieces += BodySelection(p, slot, start, end, if (forward) end - 1 else start)
                }
            }
            if (i == target) break
            i += step
        }
        val focus = pieces.lastOrNull() ?: return null
        if (!forward) pieces.reverse()
        return BodySpan(pieces, focus)
    }
}
