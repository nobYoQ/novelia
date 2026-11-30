package cc.novelia.app.files.comic

import cc.novelia.app.data.model.LocalDocument
import cc.novelia.app.data.model.Position
import java.util.zip.ZipEntry

internal data class ComicSeriesChanges(
    val added: List<String>, val revised: List<String>, val renamed: Map<String, String>, val retained: List<String>,
) {
    val changed get() = added.isNotEmpty() || revised.isNotEmpty() || renamed.isNotEmpty()
}

/** ZIP 写入完成后的原始长度和 CRC 可直接与旧 CBZ 的中央目录比较，无需再次解压。 */
internal data class SeriesPageStamp(val bytes: Long, val crc: Long)
internal typealias SeriesContents = MutableMap<String, MutableMap<String, SeriesPageStamp>>

internal fun SeriesContents.recordPage(entry: ZipEntry) {
    val title = entry.name.substringBefore('/')
    getOrPut(title) { mutableMapOf() }[entry.name.substringAfter('/')] = SeriesPageStamp(entry.size, entry.crc)
}

internal fun seriesChanges(old: SeriesContents, fresh: SeriesContents): ComicSeriesChanges {
    val order = comicOrder()
    val missing = (old.keys - fresh.keys).sortedWith(order)
    val added = (fresh.keys - old.keys).sortedWith(order)
    val previousByContent = missing.groupBy(old::getValue)
    val newByContent = added.groupBy(fresh::getValue)
    val renamed = buildMap {
        for (name in missing) {
            val content = old.getValue(name)
            val target = newByContent[content]?.singleOrNull()
            if (previousByContent[content]?.size == 1 && target != null) put(name, target)
        }
    }
    return ComicSeriesChanges(added - renamed.values.toSet(),
        fresh.keys.filter { it in old && fresh[it] != old[it] }.sortedWith(order), renamed, missing - renamed.keys)
}

/** 保留同一张图的位置；修订删页时回退到最近的有效页。 */
internal fun Position.afterSeriesRefresh(old: LocalDocument, fresh: LocalDocument): Position {
    val previous = old.chapters.firstOrNull { it.id == chapterId } ?: return this
    val ordinal = fresh.chapters.indexOfFirst { it.id == chapterId }
    if (ordinal < 0) return this
    val chapter = fresh.chapters[ordinal]
    fun paths(document: LocalDocument, title: String) = document.archivePages.asSequence()
        .map { it.path }.filter { it.substringBefore('/') == title }.map { it.substringAfter('/') }.toList()
    val before = paths(old, previous.title)
    val after = paths(fresh, chapter.title)
    if (after.isEmpty()) return this
    val target = before.getOrNull(index - 1)?.let(after::indexOf) ?: -1
    val page = if (target >= 0) target else (index - 1).coerceIn(after.indices)
    return copy(title = chapter.title, chapterIndex = ordinal, chapterCount = fresh.chapters.size,
        index = page + 1, paragraphCount = after.size, sourceParagraph = page,
        offset = if (target >= 0) offset else 0, comicHalf = if (target >= 0) comicHalf else -1,
        chapterCompleted = chapterCompleted && before.lastOrNull() == after.last())
}
