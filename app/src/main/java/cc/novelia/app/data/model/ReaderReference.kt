package cc.novelia.app.data.model

import cc.novelia.app.data.library.glossaryOwner
import cc.novelia.app.data.library.localGlossary
import kotlinx.serialization.Serializable
import java.util.UUID

enum class ReferenceKind(val label: String) {
    Person("角色"), Place("地点"), Group("组织"), Object("物品"), Other("其他")
}

/** 章节与段落是本书自己的坐标。摘录保留选中的文字，缓存清理后仍可阅读。 */
@Serializable data class ReferenceQuote(
    val chapterId: String, val chapterTitle: String, val paragraph: Int, val text: String,
    val endParagraph: Int? = null,
) {
    internal fun sameSelection(other: ReferenceQuote?) = other != null && chapterId == other.chapterId &&
        paragraph == other.paragraph && text == other.text
}

@Serializable data class ReferenceRelation(val targetId: String, val label: String)

/** 各章保存完整资料快照，章节次序随目录解析，不依赖易变化的章节下标。 */
@Serializable data class ReferenceProfile(
    val name: String, val original: String, val kind: ReferenceKind, val aliases: List<String>,
    val description: String, val relations: List<ReferenceRelation>,
)

/** 空 ID 表示只读的词表投影或尚未保存的草稿。个人资料不会写回本地或原站术语表。 */
@Serializable data class ReaderReference(
    val id: String = "",
    val name: String,
    val original: String = "",
    val kind: ReferenceKind = ReferenceKind.Person,
    val aliases: List<String> = emptyList(),
    val description: String = "",
    val quotes: List<ReferenceQuote> = emptyList(),
    val relations: List<ReferenceRelation> = emptyList(),
    val sinceChapter: String? = null,
    val revisions: Map<String, ReferenceProfile> = emptyMap(),
    @kotlinx.serialization.Transient val inheritedFrom: String? = null,
) {
    internal fun profile() = ReferenceProfile(name, original, kind, aliases, description, relations)
    internal fun withProfile(p: ReferenceProfile) = copy(name = p.name, original = p.original, kind = p.kind,
        aliases = p.aliases, description = p.description, relations = p.relations)
    internal fun remapRelations(target: (String) -> String?): ReaderReference {
        fun remap(links: List<ReferenceRelation>) = links.mapNotNull { link ->
            target(link.targetId)?.takeUnless { it == id }?.let { link.copy(targetId = it) }
        }.distinct()
        return copy(relations = remap(relations), revisions = revisions.mapValues { (_, p) -> p.copy(relations = remap(p.relations)) })
    }
    val names get() = (listOf(name, original) + aliases).filter(String::isNotBlank).distinctBy { it.lowercase() }
    fun matches(query: String) = names.any { it.equals(query, ignoreCase = true) }
    internal fun validate(ids: Set<String>) {
        fun validName(value: String) = value.isNotBlank() && value == value.trim() && value.length <= 100 && value.none(Char::isISOControl)
        require(id.isNotBlank() && id.length <= 128 && inheritedFrom == null) { "速查资料标识无效" }
        require(sinceChapter?.isNotBlank() != false && revisions.keys.none { it.isBlank() || it == sinceChapter }) { "速查资料章节无效" }
        fun checkProfile(p: ReferenceProfile) {
            require(validName(p.name) && (p.original.isEmpty() || validName(p.original))) { "名称和原文请填写 1 至 100 个字符" }
            require(p.aliases.size <= 24 && p.aliases.all(::validName)) { "最多 24 个别名，每项最多 100 字" }
            require(p.description.length <= 2000) { "简介最多 2000 字" }
            require(p.relations.size <= 50 && p.relations.distinct().size == p.relations.size && p.relations.all {
                it.targetId != id && it.targetId in ids && validName(it.label) && it.label.length <= 40
            }) { "请选择本书中的其他词条，关系名称最多 40 字，每个词条最多 50 条不同关系" }
        }
        checkProfile(profile())
        revisions.values.forEach(::checkProfile)
        require(quotes.size <= 100 && quotes.distinct().size == quotes.size && quotes.all {
            it.chapterId.isNotBlank() && it.paragraph >= 0 && (it.endParagraph ?: it.paragraph) >= it.paragraph &&
                it.text.isNotBlank() && it.text.length <= 4000
        }) { "每条摘录最多 4000 字，每个词条最多 100 条不同摘录" }
    }
}

internal fun LibraryState.validateReferences() {
    readerReferences.forEach { (key, items) ->
        require(key.substringBefore('/').isNotBlank() && key.substringAfter('/', "").isNotBlank()) { "速查资料缺少书籍" }
        val ids = items.mapTo(hashSetOf()) { it.id }
        require(ids.size == items.size) { "重复的速查资料" }
        items.forEach { it.validate(ids) }
    }
}

internal fun LibraryState.updateReference(book: BookRef, previous: ReaderReference?, next: ReaderReference?,
    displayed: (ReaderReference) -> ReaderReference = { it }): LibraryState {
    val rows = readerReferences[book.key].orEmpty().toMutableList()
    val prior = previous?.takeIf { it.id.isNotBlank() }
    val index = if(prior == null) 0 else rows.indexOf(prior)
    require(index >= 0) { "资料已变更，请重新打开" }
    if(prior != null) rows.removeAt(index)
    if(next != null) {
        val item = next.copy(id = prior?.id ?: UUID.randomUUID().toString())
        item.validate(rows.mapTo(hashSetOf()) { it.id })
        val value = displayed(item)
        fun sameName(other: ReaderReference) = other.name.equals(value.name, true) && other.original.equals(value.original, true)
        require(prior != null && sameName(displayed(prior)) || rows.none { sameName(displayed(it)) }) { "已保存同名词条，请直接编辑" }
        rows.add(index, item)
    } else if(prior != null) {
        rows.replaceAll { it.remapRelations { target -> target.takeUnless { id -> id == prior.id } } }
    }
    return copy(readerReferences = if(rows.isEmpty()) readerReferences - book.key else readerReferences + (book.key to rows))
}

/** 仅在打开速查时计算；本书的手写资料优先，下载文件也能查到来源作品的本地译名。 */
internal fun LibraryState.referenceDirectory(book: BookRef, saved: List<ReaderReference> = readerReferences[book.key].orEmpty()): List<ReaderReference> = buildList {
    val sources = hashSetOf<String>()
    val localTerms = linkedMapOf<String, String>()
    for(owner in listOf(book, glossaryOwner(book)).distinct()) {
        localGlossary(owner).forEach { (source, term) ->
            if(term.translation != null) localTerms.putIfAbsent(source, term.translation)
        }
    }
    for(entry in saved) {
        val source = entry.original.ifBlank { entry.name }
        sources.add(source)
        add(entry)
    }
    for((source, target) in localTerms) {
        if(source in sources || source.isBlank()) continue
        add(ReaderReference(name = target.ifBlank { source }, original = source, kind = ReferenceKind.Other))
    }
}

internal fun LibraryState.mergeReferences(imported: LibraryState): Map<String, List<ReaderReference>> =
    (readerReferences.keys + imported.readerReferences.keys).associateWith { key ->
        val local = readerReferences[key].orEmpty()
        val incoming = imported.readerReferences[key].orEmpty()
        fun ReaderReference.identity() = name.lowercase() to original.lowercase()
        val byId = local.associateBy { it.id }
        val byName = local.associateBy { it.identity() }.toMutableMap()
        // 同名资料合并到本机时，导入的指向关系也要随目标一起改写。
        val targets = mutableMapOf<String, String>()
        val added = incoming.filter { item ->
            val existing = byId[item.id] ?: byName[item.identity()]
            targets[item.id] = existing?.id ?: item.id
            if(existing == null) byName[item.identity()] = item
            existing == null
        }
        local + added.map { it.remapRelations(targets::get) }
    }

internal fun LibraryState.hasReferenceHistory() = readerReferences.values.any { entries ->
    entries.any { row -> row.sinceChapter != null || row.revisions.isNotEmpty() || row.relations.isNotEmpty() ||
        row.quotes.any { it.endParagraph != null } }
}
