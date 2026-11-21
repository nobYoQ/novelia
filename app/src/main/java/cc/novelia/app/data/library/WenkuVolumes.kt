package cc.novelia.app.data.library

import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.data.model.ShelfReadingIndex
import cc.novelia.app.data.model.ShelfReadingRules
import cc.novelia.app.data.model.shelfMedium

internal fun SavedBook.acceptsMountedVolume(volume: SavedBook): Boolean =
    book.ref.isVolumeParent && volume.book.ref.isLocal &&
        (book.ref.isWenku || book.shelfMedium == volume.book.shelfMedium || volume.parentWenkuKey == book.ref.key)

/**
 * 用给定集合替换文库或本地总集的挂载分卷，只有已导入的本地书目可作为子卷。
 * 新挂载及脱离的分卷继承父条目文件夹，随后清理失效排序键；操作只改变书架关系，不改正文文件。
 */
fun LibraryState.withMountedVolumes(parentKey: String, volumeKeys: Set<String>): LibraryState {
    val parent = books.firstOrNull { it.book.ref.key == parentKey && it.book.ref.isVolumeParent }
    require(parent != null) { "挂载目标已不在书架" }
    val localVolumes = books.filter { it.book.ref.isLocal }.associateBy { it.book.ref.key }
    require(localVolumes.keys.containsAll(volumeKeys)) { "只能挂载已导入的本地分卷" }
    require(volumeKeys.all { parent.acceptsMountedVolume(localVolumes.getValue(it)) }) { "只能挂载与总集类型一致的本地书籍" }
    val alreadyReading = parent.status == "想读" && autoReadingStatus &&
        parent.readingStatusControl?.automatic == true && volumeKeys.any { it in positions }
    return copy(books = books.map { saved ->
        when {
            saved.book.ref.key == parentKey -> saved.copy(volumesExpanded = volumeKeys.isNotEmpty(),
                status = if(alreadyReading) "在读" else saved.status)
            saved.book.ref.key in volumeKeys -> saved.copy(parentWenkuKey = parentKey, folder = parent.folder)
            saved.parentWenkuKey == parentKey -> saved.copy(parentWenkuKey = null, folder = parent.folder)
            else -> saved
        }
    }).pruneVolumeOrders().let { mounted ->
        val added = volumeKeys.any { key -> localVolumes.getValue(key).parentWenkuKey != parentKey }
        if(added && parent.book.ref.isWenku && parent.book.volumeIds.isNotEmpty()) mounted.withWenkuSiteOrder(parentKey,
            siteVolumeIds(parent.book.volumeIds), parent.siteVolumeOrderDescending) else mounted
    }
}

fun LibraryState.withVolumeParent(volumeKey: String, parentKey: String?): LibraryState {
    require(books.any { it.book.ref.key == volumeKey && it.book.ref.isLocal }) { "只能挂载已导入的本地分卷" }
    if(parentKey == null) return copy(books = books.map { saved ->
        if(saved.book.ref.key == volumeKey) saved.copy(parentWenkuKey = null, folder = books.firstOrNull { it.book.ref.key == saved.parentWenkuKey }?.folder ?: saved.folder) else saved
    }).pruneVolumeOrders()
    val siblings = books.filter { it.parentWenkuKey == parentKey }.map { it.book.ref.key }.toSet()
    return withMountedVolumes(parentKey, siblings + volumeKey)
}

fun LibraryState.withoutBook(ref: BookRef): LibraryState = withoutBooks(setOf(ref))

/** 一次移出所选书目，未选中的分卷解除挂载，阅读资料仍保留。 */
fun LibraryState.withoutBooks(refs: Set<BookRef>): LibraryState {
    val removed = books.filter { it.book.ref in refs }.associateBy { it.book.ref.key }
    return copy(books = books.filterNot { it.book.ref in refs }.map { saved ->
        removed[saved.parentWenkuKey]?.let { parent -> saved.copy(parentWenkuKey = null, folder = parent.folder) } ?: saved
    }, shelfBookOrder = shelfBookOrder.filterNot { it in removed }).pruneVolumeOrders()
}

fun LibraryState.moveShelfBooks(keys: Set<String>, folder: String): LibraryState = copy(books = books.map { saved ->
    if(saved.book.ref.key in keys) saved.copy(folder = folder, parentWenkuKey = saved.parentWenkuKey?.takeIf { it in keys }) else saved
}).pruneVolumeOrders()

/** 保存同一父书目下的完整分卷顺序。 */
fun LibraryState.withVolumeOrder(parentKey: String, volumeKeys: List<String>): LibraryState {
    require(books.any { it.book.ref.key == parentKey && it.book.ref.isVolumeParent }) { "挂载目标已不在书架" }
    val siblings = books.filter { it.book.ref.isLocal && it.parentWenkuKey == parentKey }.map { it.book.ref.key }.toSet()
    require(volumeKeys.size == siblings.size && volumeKeys.toSet() == siblings) { "只能调整同一作品下的分卷顺序" }
    return copy(books = books.map { if(it.book.ref.key == parentKey) it.copy(volumeOrder = volumeKeys.toList()) else it })
}

private fun LibraryState.pruneVolumeOrders(): LibraryState {
    val mounted = books.filter { it.book.ref.isLocal }.groupBy { it.parentWenkuKey }
    return copy(books = books.map { saved ->
        if(saved.volumeOrder.isEmpty()) saved else {
            val keys = mounted[saved.book.ref.key].orEmpty().map { it.book.ref.key }.toSet()
            saved.copy(volumeOrder = saved.volumeOrder.filter { it in keys }.distinct())
        }
    })
}

private fun orderedVolumes(parent: SavedBook, volumes: List<SavedBook>): List<SavedBook> {
    if(volumes.size < 2) return volumes
    val ranks = parent.volumeOrder.withIndex().associate { it.value to it.index }
    return volumes.sortedWith { a, b ->
        val order = (ranks[a.book.ref.key] ?: Int.MAX_VALUE).compareTo(ranks[b.book.ref.key] ?: Int.MAX_VALUE)
        if(order != 0) order else compareVolumeTitles(a.book.title, b.book.title)
    }
}

internal fun LibraryState.mountedVolumes(parent: SavedBook): List<SavedBook> = orderedVolumes(parent,
    books.filter { it.book.ref.isLocal && it.parentWenkuKey == parent.book.ref.key })

enum class ShelfBookType(val label: String) { All("全部类型"), Wenku("文库小说"), Web("网络小说"), Local("本地小说"), Series("本地总集") }

val readingStatuses = listOf("想读", "在读", "读完")

fun LibraryState.withReadingStatus(keys: Set<String>, status: String): LibraryState {
    return withManualReadingStatus(keys, status)
}

/** 不匹配筛选条件的父项仅作分卷上下文显示，不应被批量全选。 */
data class ShelfGroup(val saved: SavedBook, val volumes: List<SavedBook> = emptyList(), val matchesFilters: Boolean = true)

/** 关系只随书目变化。保留完整分卷顺序，筛选、排序和进度变化只生成显示分组。 */
internal class ShelfVolumeIndex(books: List<SavedBook>, val candidates: List<SavedBook> = books) {
    // 跨书架挂载时仍继承父项的收藏夹，只在当前书架内折叠分卷。
    val parents = books.filter { it.book.ref.isVolumeParent }.associateBy { it.book.ref.key }
    private val visibleParents = if(candidates === books) parents else candidates.filter { it.book.ref.isVolumeParent }.associateBy { it.book.ref.key }
    private val byParent by lazy {
        if(visibleParents.isEmpty()) emptyMap()
        else candidates.filter { parentOf(it) != null }.groupBy { it.parentWenkuKey }
            .mapValues { (key, volumes) -> orderedVolumes(requireNotNull(parents[key]), volumes) }
    }
    fun parentOf(saved: SavedBook) = if(saved.book.ref.isLocal) visibleParents[saved.parentWenkuKey] else null
    fun volumes(saved: SavedBook) = if(saved.book.ref.isVolumeParent) byParent[saved.book.ref.key].orEmpty() else emptyList()
}

/**
 * 构造书架显示分组：普通书架将分卷放在文库父项下，本地视图则平铺本地书。
 * 搜索命中子卷时保留父项作为上下文，父项命中时保留全部子卷；文件夹按有效父项判断。
 * 最近阅读排序取当前分组中父项和子卷的最新时间；自定义顺序按书目键排序。
 */
fun LibraryState.shelfGroups(localOnly: Boolean, folder: String, query: String, sort: Int,
    type: ShelfBookType = ShelfBookType.All, status: String = "全部", candidates: List<SavedBook> = books): List<ShelfGroup> =
    shelfGroups(ShelfVolumeIndex(books, candidates), localOnly, folder, query, sort, type, status)

internal fun LibraryState.matchingShelfGroups(index: ShelfVolumeIndex, localOnly: Boolean, folder: String, query: String,
    type: ShelfBookType, status: String, rules: ShelfReadingRules = ShelfReadingRules(),
    readingIndex: ShelfReadingIndex? = null): Sequence<ShelfGroup> {
    val reading = if(rules.active) readingIndex ?: ShelfReadingIndex(this, null) else null
    fun parentOf(saved: SavedBook) = index.parentOf(saved)
    val keyword = query.trim()
    fun matchesQuery(saved: SavedBook): Boolean = saved.book.let { book ->
        book.title.contains(keyword, true) || book.originalTitle.contains(keyword, true) || book.authors.any { it.contains(keyword, true) }
    }
    fun matchesStatus(saved: SavedBook) = (status == "全部" || saved.status == status) &&
        (reading == null || reading.matches(saved, rules))
    fun matchesType(saved: SavedBook) = when(type) {
        ShelfBookType.All -> true
        ShelfBookType.Wenku -> saved.book.ref.isWenku || parentOf(saved)?.book?.ref?.isWenku == true
        ShelfBookType.Web -> saved.book.ref.isWebNovel
        ShelfBookType.Local -> saved.book.ref.isLocal && parentOf(saved) == null
        ShelfBookType.Series -> saved.book.ref.isLocalSeries || parentOf(saved)?.book?.ref?.isLocalSeries == true
    }
    return index.candidates.asSequence().filter { if(localOnly) it.book.ref.isLocal else parentOf(it) == null }
        .filter(::matchesType)
        .filter { folder == "全部" || (index.parents[it.parentWenkuKey]?.folder ?: it.folder) == folder }
        .map { saved ->
            val volumes = if(localOnly) emptyList() else index.volumes(saved)
            val parentMatchesQuery = keyword.isEmpty() || matchesQuery(saved) || (parentOf(saved)?.let(::matchesQuery) == true)
            val visible = if(volumes.isEmpty() || (status == "全部" && reading == null && parentMatchesQuery)) volumes
                else volumes.filter { matchesStatus(it) && (parentMatchesQuery || matchesQuery(it)) }
            ShelfGroup(saved, visible,
                matchesFilters = parentMatchesQuery && !(volumes.isNotEmpty() && rules.byReading) && matchesStatus(saved))
        }
        .filter { it.matchesFilters || it.volumes.isNotEmpty() }
}

internal fun LibraryState.shelfGroups(index: ShelfVolumeIndex, localOnly: Boolean, folder: String, query: String, sort: Int,
    type: ShelfBookType, status: String, rules: ShelfReadingRules = ShelfReadingRules(),
    readingIndex: ShelfReadingIndex? = null): List<ShelfGroup> {
    val groups = matchingShelfGroups(index, localOnly, folder, query, type, status, rules, readingIndex)
    // 比较器会多次访问同一分组。只扫描一次命中的子卷，空进度书库跳过键构造。
    fun readAt(saved: SavedBook) = if(positions.isEmpty()) saved.addedAt else positions[saved.book.ref.key]?.updatedAt ?: saved.addedAt
    val latest = mutableMapOf<String, Long>()
    val rows = groups.toMutableList()
    if(sort == 0 || sort == CUSTOM_SHELF_SORT) for(group in rows) {
        if(group.volumes.isNotEmpty()) latest[group.saved.book.ref.key] = maxOf(readAt(group.saved), group.volumes.maxOf(::readAt))
    }
    fun recent(group: ShelfGroup): Long = if(group.volumes.isEmpty()) readAt(group.saved) else latest.getValue(group.saved.book.ref.key)
    if(sort == CUSTOM_SHELF_SORT) {
        val ranks = shelfBookOrder.withIndex().associate { it.value to it.index }
        rows.sortWith(compareBy<ShelfGroup> { ranks[it.saved.book.ref.key] ?: Int.MAX_VALUE }
            .thenByDescending { it.saved.pinned }.thenByDescending(::recent).thenBy { it.saved.book.title })
        return rows
    }
    rows.sortWith(compareByDescending<ShelfGroup> { it.saved.pinned }
        .thenByDescending { if(sort == 0) recent(it) else if(sort == 1) it.saved.addedAt else 0 }
        .thenBy { it.saved.book.title })
    return rows
}

// 文件名中的数字按 1、2、10 排序，即使没有补齐前导零。
private val volumeTitleTokens = Regex("\\d+|\\D+")
internal fun compareVolumeTitles(left: String, right: String): Int {
    val a = volumeTitleTokens.findAll(left).map { it.value }.toList()
    val b = volumeTitleTokens.findAll(right).map { it.value }.toList()
    for(index in 0 until minOf(a.size, b.size)) {
        val x = a[index]; val y = b[index]
        val comparison = if(x.first().isDigit() && y.first().isDigit()) {
            val xn = x.trimStart('0'); val yn = y.trimStart('0')
            xn.length.compareTo(yn.length).takeIf { it != 0 } ?: xn.compareTo(yn)
        } else x.compareTo(y, ignoreCase = true)
        if(comparison != 0) return comparison
    }
    return a.size.compareTo(b.size).takeIf { it != 0 } ?: left.compareTo(right)
}
