package cc.novelia.app.reader

import cc.novelia.app.data.library.mountedVolumes
import cc.novelia.app.data.model.*

/** 阅读器只把当前可见的版本传给列表、检索和编辑器。未知章节不猜测先后。 */
internal class ReferenceTimeline(toc: List<TocItem>, val chapter: String, private val paragraph: Int,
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

    private fun version(entry: ReaderReference): String? {
        if(chapter in entry.revisions) return chapter
        if(current == null) return null
        return entry.revisions.keys.filter(::available).maxByOrNull { ranks.getValue(it) }
    }

    fun project(entry: ReaderReference): ReaderReference? {
        val version = version(entry)
        if(version == null && entry.sinceChapter != null && !available(entry.sinceChapter)) return null
        val value = if(version == null) entry else entry.withProfile(entry.revisions.getValue(version))
        return value.copy(revisions = emptyMap(), sinceChapter = version ?: entry.sinceChapter, quotes = entry.quotes.filter(::visible))
    }

    /** 合并用户在当前版本的修改，未解锁的摘录与其他章节的快照始终留在原记录中。 */
    fun record(stored: ReaderReference?, draft: ReaderReference, fromHere: Boolean): ReaderReference {
        val clean = draft.copy(inheritedFrom = null)
        if(stored == null) return clean.copy(sinceChapter = chapter.takeIf { fromHere }, revisions = emptyMap())
        val active = version(stored)
        val target = if(fromHere && stored.sinceChapter != chapter) chapter else active
        val updated = if(target != null && target != active && clean.profile() == project(stored)?.profile()) stored
            else if(target == null) stored.withProfile(clean.profile())
            else stored.copy(revisions = stored.revisions + (target to clean.profile()))
        return updated.copy(sinceChapter = stored.sinceChapter?.takeUnless { !fromHere && it == chapter },
            quotes = (draft.quotes + stored.quotes.filterNot(::visible)).distinct())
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
            val item = timeline.project(row) ?: continue
            if(item.name.lowercase() in known || item.original.isNotBlank() && item.original.lowercase() in known) continue
            add(item.copy(id = "", quotes = emptyList(), relations = emptyList(), sinceChapter = null, inheritedFrom = volume.title))
            known.addAll(item.names.map { it.lowercase() })
        }
    }
}

internal data class ReferenceConnection(val other: ReaderReference, val label: String, val incoming: Boolean)

/** 只关联同书已解锁的私人词条，反向关系沿用原来的方向，避免猜测称谓。 */
internal fun ReaderReference.connections(entries: List<ReaderReference>): List<ReferenceConnection> {
    if(id.isBlank()) return emptyList()
    val targets = entries.filter { it.id.isNotBlank() }.associateBy { it.id }
    return relations.mapNotNull { link -> targets[link.targetId]?.let { ReferenceConnection(it, link.label, false) } } +
        targets.values.flatMap { other ->
            other.relations.filter { it.targetId == id }.map { ReferenceConnection(other, it.label, true) }
        }
}
