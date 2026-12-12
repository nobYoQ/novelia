package cc.novelia.app.data.model

import cc.novelia.app.data.catalog.CharacterCountFilter
import cc.novelia.app.data.catalog.providers
import cc.novelia.app.data.library.CUSTOM_SHELF_SORT
import cc.novelia.app.data.library.ShelfBookType
import cc.novelia.app.data.library.readingStatuses
import cc.novelia.app.data.network.CloudWebFilter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 只保存条件。收藏夹用稳定 ID 关联，不保存结果、页码或分卷列表。 */
@Serializable sealed class ShelfFilter {
    abstract val folderId: String?
    abstract fun sameSection(other: ShelfFilter): Boolean
    internal abstract fun valid(): Boolean
}

@Serializable @SerialName("local")
data class LocalShelfFilter(
    val files: Boolean = false,
    override val folderId: String? = null,
    val query: String = "",
    val sort: Int = 0,
    val bookType: ShelfBookType = ShelfBookType.All,
    val status: String = "全部",
    val characters: CharacterCountFilter = CharacterCountFilter(),
    val reading: ShelfReadingRules = ShelfReadingRules(),
) : ShelfFilter() {
    override fun sameSection(other: ShelfFilter) = other is LocalShelfFilter && files == other.files

    fun normalized() = copy(query = query.trim(), characters =
        if(!files && bookType == ShelfBookType.Web && characters.active) characters else CharacterCountFilter())

    override fun valid() = query.validQuery() && sort in 0..CUSTOM_SHELF_SORT &&
        (status == "全部" || status in readingStatuses) && !(files && bookType == ShelfBookType.Web) &&
        reading.valid && characters == characters.normalized() && this == normalized()
}

@Serializable @SerialName("cloud")
data class CloudShelfFilter(
    val account: String,
    val kind: Int = 0,
    override val folderId: String? = null,
    val sort: String = "update",
    val web: CloudWebFilter = CloudWebFilter(),
) : ShelfFilter() {
    override fun sameSection(other: ShelfFilter) = other is CloudShelfFilter && account == other.account

    fun normalized() = copy(web = if(kind == 1) CloudWebFilter() else web.copy(query = web.query.trim()))

    override fun valid() = account.isNotBlank() && account.length <= 512 && kind in 0..1 &&
        sort in listOf("update", "create") && web.query.validQuery() && web.type in 0..3 &&
        web.level in 0..2 && web.translate in 0..2 && web.source.length <= 1024 &&
        (web.source.isEmpty() || web.source.split(',').all { it in providers }) && this == normalized()
}

private fun String.validQuery() = length <= 512 && none(Char::isISOControl)

@Serializable data class SavedShelfFilter(val name: String, val conditions: ShelfFilter) {
    internal fun requireValid() {
        require(name.isNotBlank() && name == name.trim() && name.length <= 32 && name.none(Char::isISOControl)) { "筛选名称需为 1 至 32 个字符" }
        require(conditions.folderId?.let { it.isNotBlank() && it.length <= 512 && it.none(Char::isISOControl) } != false &&
            conditions.valid()) { "请检查筛选条件和关键词（最多 512 个字符）" }
    }

    internal fun conflicts(other: SavedShelfFilter) = conditions == other.conditions ||
        (name == other.name && conditions.sameSection(other.conditions))
}

internal fun List<SavedShelfFilter>.requireValidShelfFilters() {
    require(size <= 256) { "最多保存 256 组书架筛选" }
    forEachIndexed { index, item ->
        item.requireValid()
        require((0 until index).none { item.conflicts(this[it]) }) { "书架筛选名称或条件重复" }
    }
}

/** 首次编辑该分区时一并保存内置项。标记独立于列表，删光后也不会重新生成。 */
internal fun LibraryState.withCommonShelfFilters(account: String? = null): LibraryState {
    if(if(account == null) localFiltersInitialized else account in cloudFiltersInitialized) return this
    val filters = savedShelfFilters.toMutableList()
    fun add(name: String, filter: ShelfFilter) {
        val item = SavedShelfFilter(name, filter)
        if(filters.size < 256 && filters.none { it.conflicts(item) }) filters.add(item)
    }
    if(account == null) {
        for(files in listOf(false, true)) {
            val base = LocalShelfFilter(files = files)
            add("正在阅读", base.copy(status = "在读"))
            add("想读清单", base.copy(status = "想读", sort = 1))
            add("快读完了", base.copy(reading = ShelfReadingRules(80, 99)))
            if(!files) add("有更新的书", base.copy(reading = ShelfReadingRules(updates = true)))
            add("搁置已久", base.copy(status = "在读", reading = ShelfReadingRules(period = ShelfReadPeriod.Earlier)))
        }
        return copy(savedShelfFilters = filters, localFiltersInitialized = true)
    }
    val cloud = CloudShelfFilter(account)
    add("连载作品", cloud.copy(web = CloudWebFilter(type = 1)))
    add("完结作品", cloud.copy(web = CloudWebFilter(type = 2)))
    add("短篇作品", cloud.copy(web = CloudWebFilter(type = 3)))
    return copy(savedShelfFilters = filters, cloudFiltersInitialized = cloudFiltersInitialized + account)
}

/** 新建排在最前，重命名与更新保留顺序。编辑时核对旧值，避免覆盖其他窗口的修改。 */
internal fun LibraryState.changeShelfFilter(previous: SavedShelfFilter?, next: SavedShelfFilter?, first: Boolean = false): LibraryState {
    val filters = savedShelfFilters.toMutableList()
    val index = previous?.let { filters.indexOf(it) } ?: 0
    require(index >= 0) { "筛选已变更，请重新打开" }
    if(previous != null) filters.removeAt(index)
    if(next != null) {
        next.requireValid()
        require(previous == null || previous.conditions.sameSection(next.conditions)) { "筛选分区已变更" }
        require(filters.none { it.conflicts(next) }) { "名称或条件已保存" }
        require(filters.size < 256) { "已保存 256 组筛选，请先删除不再使用的筛选" }
        filters.add(if(first) 0 else index, next)
    }
    return copy(savedShelfFilters = filters)
}

/** 合并书库时，同名收藏夹可能拥有不同的本机 ID。优先匹配原 ID，其次按合并后的同名夹重映射。 */
internal fun LibraryState.mergeShelfFilters(incoming: List<SavedShelfFilter>, sourceFolders: Map<String, String> = emptyMap()): List<SavedShelfFilter> {
    val sourceNames = sourceFolders.entries.associate { it.value to it.key }
    val target = savedShelfFilters.toMutableList()
    for(item in incoming) {
        val filter = item.conditions
        val id = filter.folderId
        val mapped = if(filter is LocalShelfFilter && id != null && id !in folderIds.values) {
            val localId = sourceNames[id]?.let { folderIds[it] }
            if(localId != null) item.copy(conditions = filter.copy(folderId = localId)) else item
        } else item
        if(target.none { it.conflicts(mapped) }) target.add(mapped)
    }
    require(target.size <= 256) { "合并后书架筛选超过 256 组" }
    return target
}
