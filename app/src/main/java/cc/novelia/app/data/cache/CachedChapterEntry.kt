package cc.novelia.app.data.cache

import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.storage.hashName

/** fileName 是本机正文地址。只有能与文件名精确匹配的原站 ID 才能用于常规阅读导航。 */
internal data class CachedChapterEntry(
    val fileName: String, val chapterId: String?, val title: String, val bookTitle: String,
    val prevId: String?, val nextId: String?,
)

internal fun orderCachedChapters(ref: BookRef?, entries: List<CachedChapterEntry>, hints: Collection<String>): List<CachedChapterEntry> {
    val byTitle = compareBy<CachedChapterEntry> { it.bookTitle }.thenBy { it.title }.thenBy { it.fileName }
    if(ref == null || entries.isEmpty()) return entries.sortedWith(byTitle)
    val ids = buildSet {
        addAll(hints)
        for(entry in entries) addAll(listOfNotNull(entry.chapterId, entry.prevId, entry.nextId))
    }.filter(String::isNotBlank).associateBy { hashName("${ref.key}/$it") + ".json" }
    val chapters = entries.map { it.copy(chapterId = ids[it.fileName]) }.sortedWith(byTitle)
    val byId = chapters.mapNotNull { item -> item.chapterId?.let { it to item } }.toMap()
    val next = mutableMapOf<String, CachedChapterEntry>()
    for(item in chapters) byId[item.nextId]?.let { next[item.fileName] = it }
    for(item in chapters) byId[item.prevId]?.let { next.putIfAbsent(it.fileName, item) }
    val hasPrevious = next.values.mapTo(hashSetOf()) { it.fileName }
    val visited = hashSetOf<String>()
    return buildList {
        for(start in chapters.filterNot { it.fileName in hasPrevious } + chapters) {
            var item: CachedChapterEntry? = start
            while(item != null && visited.add(item.fileName)) {
                add(item)
                item = next[item.fileName]
            }
        }
    }
}
