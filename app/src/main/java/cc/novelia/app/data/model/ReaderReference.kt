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
) {
    val names get() = (listOf(name, original) + aliases).filter(String::isNotBlank).distinctBy { it.lowercase() }
    fun matches(query: String) = names.any { it.equals(query, ignoreCase = true) }
    internal fun validate() {
        fun validName(value: String) = value.isNotBlank() && value == value.trim() && value.length <= 100 && value.none(Char::isISOControl)
        require(id.isNotBlank() && id.length <= 128 && validName(name) && (original.isEmpty() || validName(original))) {
            "名称和原文请填写 1 至 100 个字符"
        }
        require(aliases.size <= 24 && aliases.all(::validName)) { "最多 24 个别名，每项最多 100 字" }
        require(description.length <= 2000) { "简介最多 2000 字" }
        require(quotes.size <= 100 && quotes.distinct().size == quotes.size && quotes.all {
            it.chapterId.isNotBlank() && it.paragraph >= 0 && it.text.isNotBlank() && it.text.length <= 4000
        }) { "每条摘录最多 4000 字，每个词条最多 100 条不同摘录" }
    }
}

internal fun LibraryState.validateReferences() {
    readerReferences.forEach { (key, items) ->
        require(key.substringBefore('/').isNotBlank() && key.substringAfter('/', "").isNotBlank()) { "速查资料缺少书籍" }
        val ids = hashSetOf<String>()
        items.forEach { entry ->
            entry.validate()
            require(ids.add(entry.id)) { "重复的速查资料" }
        }
    }
}

internal fun LibraryState.updateReference(book: BookRef, previous: ReaderReference?, next: ReaderReference?): LibraryState {
    val rows = readerReferences[book.key].orEmpty().toMutableList()
    val prior = previous?.takeIf { it.id.isNotBlank() }
    val index = if(prior == null) 0 else rows.indexOf(prior)
    require(index >= 0) { "资料已变更，请重新打开" }
    if(prior != null) rows.removeAt(index)
    if(next != null) {
        val item = next.copy(id = prior?.id ?: UUID.randomUUID().toString())
        item.validate()
        require(rows.none { it.name.equals(item.name, true) && it.original.equals(item.original, true) }) { "已保存同名词条，请直接编辑" }
        rows.add(index, item)
    }
    return copy(readerReferences = if(rows.isEmpty()) readerReferences - book.key else readerReferences + (book.key to rows))
}

/** 仅在打开速查时计算；本书的手写资料优先，下载文件也能查到来源作品的本地译名。 */
internal fun LibraryState.referenceDirectory(book: BookRef): List<ReaderReference> = buildList {
    val saved = readerReferences[book.key].orEmpty()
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
        val ids = local.mapTo(hashSetOf()) { it.id }
        val names = local.mapTo(hashSetOf()) { it.name.lowercase() to it.original.lowercase() }
        local + imported.readerReferences[key].orEmpty().filter { it.id !in ids && (it.name.lowercase() to it.original.lowercase()) !in names }
    }
