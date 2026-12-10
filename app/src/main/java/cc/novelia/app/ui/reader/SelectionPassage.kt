package cc.novelia.app.ui.reader

import androidx.compose.ui.text.TextRange
import cc.novelia.app.data.model.Note
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.annotationLabel
import cc.novelia.app.reader.annotationSource
import cc.novelia.app.reader.noteMatch

/** 版本由来源和同源出现次序标识，各段 parts 的排列可以不同。 */
internal data class PassageVersion(val source: String, val occurrence: Int) {
    val key get() = "$occurrence:$source"

    fun slot(p: ReadingParagraph): Int? = p.parts.indices.filter { annotationSource(p.parts[it]) == source }.getOrNull(occurrence)

    companion object {
        fun at(p: ReadingParagraph, part: Int): PassageVersion {
            val source = annotationSource(p.parts[part])
            return PassageVersion(source, p.parts.take(part).count { annotationSource(it) == source })
        }
    }
}

internal fun passageVersions(paragraphs: List<ReadingParagraph>) = buildMap {
    for (p in paragraphs) for (slot in p.parts.indices) {
        val version = PassageVersion.at(p, slot)
        putIfAbsent(version, annotationLabel(p.parts[slot], version.occurrence))
    }
}

/** 每行记录正文在对照文本中的位置。分段符和缺译提示只参与显示。 */
internal class SelectionPassage(paragraphs: List<ReadingParagraph>, version: PassageVersion, chapterStart: Int) {
    private data class Row(val paragraph: ReadingParagraph, val slot: Int?, val offset: Int)
    private val rows = ArrayList<Row>(paragraphs.size)
    val text = buildString {
        for (p in paragraphs) {
            if (rows.isNotEmpty()) append("\n\n")
            val slot = version.slot(p)
            rows += Row(p, slot, length)
            append(if (slot == null) "〔第 ${p.index - chapterStart + 1} 段暂无此版本〕" else p.parts[slot].text)
        }
    }

    private fun row(paragraph: Int) = rows.getOrNull(rows.binarySearchBy(paragraph) { it.paragraph.index })

    fun paragraphRange(span: BodySpan): TextRange {
        val first = row(span.first.paragraph.index) ?: return TextRange.Zero
        val last = rows.binarySearchBy(span.last.paragraph.index) { it.paragraph.index }
        if (last < 0) return TextRange.Zero
        return TextRange(first.offset, rows.getOrNull(last + 1)?.let { it.offset - 2 } ?: text.length)
    }

    fun rangeOf(span: BodySpan): TextRange? {
        fun offset(piece: BodySelection, offset: Int): Int? {
            val r = row(piece.paragraph.index) ?: return null
            val slot = r.slot ?: return null
            if (PassageVersion.at(piece.paragraph, piece.part) != PassageVersion.at(r.paragraph, slot) ||
                r.paragraph.parts[slot].text != piece.text) return null
            return r.offset + offset
        }
        return TextRange(offset(span.first, span.first.start) ?: return null, offset(span.last, span.last.end) ?: return null)
    }

    fun selection(range: TextRange): BodySpan? {
        if (range.collapsed) return null
        val pieces = buildList {
            for (r in rows) {
                if (r.offset >= range.max) break
                val slot = r.slot ?: continue
                val start = (range.min - r.offset).coerceAtLeast(0)
                val end = (range.max - r.offset).coerceAtMost(r.paragraph.parts[slot].text.length)
                if (start < end) add(BodySelection(r.paragraph, slot, start, end))
            }
        }
        if (pieces.isEmpty()) return null
        return BodySpan(pieces, if (range.reversed) pieces.first() else pieces.last().let { it.copy(focusOffset = it.end - 1) })
    }

    fun rangesFor(note: Note, chapterStart: Int): List<TextRange> {
        val indices = if (note.segments.isEmpty()) listOf(note.paragraph) else note.segments.map { it.paragraph }
        val result = mutableListOf<TextRange>()
        for (index in indices) {
            val r = row(index + chapterStart) ?: continue
            val match = noteMatch(note, r.paragraph, r.paragraph.index, chapterStart) ?: continue
            if (match.part != r.slot) continue
            val range = TextRange(r.offset + match.start, r.offset + match.end)
            val prev = result.lastOrNull()
            if (prev != null && range.min == r.offset && prev.max + 2 == range.min) {
                result[result.lastIndex] = TextRange(prev.min, range.max)
            } else result += range
        }
        return result
    }
}
