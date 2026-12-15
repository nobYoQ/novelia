package cc.novelia.app.reader

import cc.novelia.app.data.library.mountedVolumes
import cc.novelia.app.data.model.*

/** 词条资料全书共用，只有摘录按阅读位置截断。 */
internal class ReferenceTimeline(toc: List<TocItem>, private val chapter: String, private val paragraph: Int,
    private val selection: ReferenceQuote? = null) {
    private val ranks = toc.mapNotNull { it.chapterId }.distinct().withIndex().associate { it.value to it.index }
    private val current = ranks[chapter]

    private fun available(id: String) = id == chapter || (current != null && (ranks[id] ?: Int.MAX_VALUE) < current)
    private fun visible(q: ReferenceQuote): Boolean {
        if(q.chapterId != chapter) return available(q.chapterId)
        if(q.sameSelection(selection)) return true
        // 旧版跨段摘录未存末段，正文还可能跳过插图或空段，不能按换行数推算位置。
        val end = q.endParagraph ?: if("\n\n" in q.text) return false else q.paragraph
        return end < paragraph
    }

    // 兼容旧版分章资料。按目录取最晚的一版，旧目录完全失效时使用最后保存的快照。
    private fun latestVersion(entry: ReaderReference): String? =
        entry.revisions.keys.filter { it in ranks }.maxByOrNull { ranks.getValue(it) } ?: entry.revisions.keys.lastOrNull()

    fun latest(entry: ReaderReference): ReaderReference =
        latestVersion(entry)?.let { entry.withProfile(entry.revisions.getValue(it)) } ?: entry

    fun project(entry: ReaderReference): ReaderReference = latest(entry).copy(
        revisions = emptyMap(), sinceChapter = null, quotes = entry.quotes.filter(::visible))

    /** 旧档只修改实际显示的快照，保留其余历史。新词条不再写入章节限制。 */
    fun record(stored: ReaderReference?, draft: ReaderReference): ReaderReference {
        val clean = draft.copy(inheritedFrom = null, sinceChapter = null, revisions = emptyMap())
        if(stored == null) return clean
        val version = latestVersion(stored)
        val updated = if(version == null) clean
            else stored.copy(revisions = stored.revisions + (version to clean.profile()))
        return updated.copy(quotes = (draft.quotes + stored.quotes.filterNot(::visible)).distinct())
    }
}

internal data class ReferenceVolume(val ref: BookRef, val title: String)

internal fun LibraryState.previousReferenceVolumes(book: BookRef): List<ReferenceVolume> {
    if(!book.isLocal) return emptyList()
    val parentKey = books.firstOrNull { it.book.ref == book }?.parentWenkuKey ?: return emptyList()
    val parent = books.firstOrNull { it.book.ref.key == parentKey && it.book.ref.isVolumeParent } ?: return emptyList()
    val volumes = mountedVolumes(parent)
    val index = volumes.indexOfFirst { it.book.ref == book }
    if(index <= 0) return emptyList()
    return volumes.subList(0, index).asReversed().take(12).map { ReferenceVolume(it.book.ref, it.book.title) }
}

/** 不跨书写入 ID、关系或摘录。前卷资料可以按需保存为本卷自己的词条。 */
internal fun LibraryState.inheritedReferences(volumes: List<ReferenceVolume>, current: List<ReaderReference>,
    directory: (BookRef) -> List<TocItem>): List<ReaderReference> = buildList {
    val known = current.flatMapTo(hashSetOf()) { entry -> entry.names.map { it.lowercase() } }
    for(volume in volumes) {
        val entries = readerReferences[volume.ref.key].orEmpty()
        if(entries.isEmpty()) continue
        val toc = directory(volume.ref)
        val last = toc.lastOrNull { it.chapterId != null }?.chapterId ?: continue
        val timeline = ReferenceTimeline(toc, last, Int.MAX_VALUE)
        for(row in entries) {
            val item = timeline.project(row)
            if(item.name.lowercase() in known || item.original.isNotBlank() && item.original.lowercase() in known) continue
            add(item.copy(id = "", quotes = emptyList(), relations = emptyList(), sinceChapter = null, inheritedFrom = volume.title))
            known.addAll(item.names.map { it.lowercase() })
        }
    }
}

internal data class ReferenceConnection(val other: ReaderReference, val label: String, val incoming: Boolean)

/** 只关联同书的私人词条，反向关系沿用原来的方向，避免猜测称谓。 */
internal fun ReaderReference.connections(entries: List<ReaderReference>): List<ReferenceConnection> {
    if(id.isBlank()) return emptyList()
    val targets = entries.filter { it.id.isNotBlank() }.associateBy { it.id }
    return relations.mapNotNull { link -> targets[link.targetId]?.let { ReferenceConnection(it, link.label, false) } } +
        targets.values.flatMap { other ->
            other.relations.filter { it.targetId == id }.map { ReferenceConnection(other, it.label, true) }
        }
}
