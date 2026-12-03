package cc.novelia.app.reader

import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.model.EpubReadingPart
import cc.novelia.app.data.model.Position

/** 在分页的整章坐标与书签、搜索和进度使用的文件坐标之间转换。显示段数随双语设置变化。 */
internal class ReaderChapterCoordinates(chapter: Chapter, routeId: String, paragraphs: List<ReadingParagraph>) {
    private val parts = chapter.epubParts.ifEmpty {
        listOf(EpubReadingPart(routeId, 0, -1, chapter.localContent?.anchors.orEmpty()))
    }
    val first = parts.first()
    private val byId = parts.associateBy { it.id }
    private val starts = parts.associate { part ->
        val index = paragraphs.binarySearchBy(part.start) { it.index }
        part.id to if (index >= 0) index else -index - 1
    }
    private val counts = parts.mapIndexed { i, part ->
        val end = parts.getOrNull(i + 1)?.let { starts.getValue(it.id) } ?: paragraphs.size
        part.id to end - starts.getValue(part.id)
    }.toMap()

    fun contains(id: String?) = id in byId
    fun part(id: String) = byId.getValue(id)
    fun at(source: Int?): EpubReadingPart {
        if (source == null) return first
        val index = parts.binarySearchBy(source) { it.start }
        return parts[if (index >= 0) index else (-index - 2).coerceAtLeast(0)]
    }
    fun displayStart(id: String) = starts.getValue(id)
    fun count(id: String) = counts.getValue(id)

    fun localToReading(position: Position): Position {
        val part = part(position.chapterId)
        if (part == first) return position
        return position.copy(index = displayStart(part.id) + position.index.coerceIn(1, count(part.id).coerceAtLeast(1)),
            sourceParagraph = position.sourceParagraph?.plus(part.start))
    }

    fun toLocal(position: Position, source: Int?, atEnd: Boolean = false): Position {
        val part = if (atEnd && source == null) parts.last() else at(source)
        return position.copy(chapterId = part.id, index = (position.index - displayStart(part.id)).coerceAtLeast(0),
            sourceParagraph = source?.minus(part.start), paragraphCount = count(part.id),
            chapterIndex = part.spineIndex.takeIf { it >= 0 } ?: position.chapterIndex)
    }
}
