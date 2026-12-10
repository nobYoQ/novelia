package cc.novelia.app.data.library

import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.LibraryState
import kotlinx.serialization.Serializable

/** null 表示明确要求删除，空译名表示待读完后补译。未知基线与已确认不存在分别保存。 */
@Serializable
data class GlossaryDraft(val translation: String?, val baseKnown: Boolean, val base: String?)

@Serializable
data class LocalGlossary(val title: String = "", val entries: Map<String, GlossaryDraft> = emptyMap())

internal fun LibraryState.glossaryOwner(book: BookRef): BookRef {
    if (!book.isLocal) return book
    val sources = downloadLinks.filter { it.localBook == book }.mapNotNull { it.sourceBook }
        .filter { it.isOnline }.distinct()
    return sources.singleOrNull() ?: book
}

internal fun LibraryState.withGlossaryDrafts(book: BookRef, entries: Map<String, GlossaryDraft>): LibraryState =
    copy(glossaryDrafts = if (entries.isEmpty()) glossaryDrafts - book.key else glossaryDrafts + (book.key to entries))

/** 旧版本在本地文件名下保存个人词表，在在线书目名下保存原站快照。后者不能列入本地词表。 */
internal fun LibraryState.localGlossary(book: BookRef): Map<String, GlossaryDraft> {
    localGlossaries[book.key]?.let { return it.entries }
    val stored = glossaryDrafts[book.key].orEmpty()
    val legacy = if (book.isLocal) personalGlossaries[book.key] else null
    if (legacy == null) return stored.filterValues { it.translation != null }
    return (legacy.mapValues { GlossaryDraft(it.value, false, null) } + stored).filterValues { it.translation != null }
}

internal fun LibraryState.saveLocalGlossary(book: BookRef, terms: Map<String, GlossaryDraft>, title: String = glossaryTitle(book)): LibraryState {
    val table = LocalGlossary(title, terms)
    // 保留旧版本显式标记的原站删除操作，直至用户在原站页面核对。
    val deletions = if (book.isOnline) glossaryDrafts[book.key].orEmpty().filterValues { it.translation == null } else emptyMap()
    return withGlossaryDrafts(book, deletions).copy(localGlossaries = localGlossaries + (book.key to table),
        personalGlossaries = if (book.isLocal) personalGlossaries - book.key else personalGlossaries)
}

internal fun LibraryState.localGlossaryBooks(): List<BookRef> =
    (localGlossaries.keys + personalGlossaries.keys.filter { BookRef.fromKey(it).isLocal } +
        glossaryDrafts.filterValues { entries -> entries.values.any { it.translation != null } }.keys).map(BookRef::fromKey)

internal fun LibraryState.glossaryTitle(book: BookRef): String =
    if (book.key == "local/personal") "个人术语表" else
        books.find { it.book.ref == book }?.book?.title?.takeIf(String::isNotBlank)
            ?: readingHistory[book.key]?.bookTitle?.takeIf(String::isNotBlank)
            ?: downloads.firstOrNull { it.sourceCard?.ref == book }?.sourceCard?.title?.takeIf(String::isNotBlank)
            ?: localGlossaries[book.key]?.title?.takeIf(String::isNotBlank)
            ?: book.key

internal fun stageGlossaryTerm(
    entries: Map<String, GlossaryDraft>, baseline: Map<String, String>?, source: String, target: String?,
): GlossaryDraft {
    val prior = entries[source]
    return prior?.copy(translation = target) ?: GlossaryDraft(target, baseline != null, baseline?.get(source))
}

internal enum class GlossaryChange(val label: String) {
    Add("新增"), Modify("修改"), Delete("删除"), Same("已一致"), Conflict("原站有变动"), Verify("首次核对"),
}

internal fun GlossaryDraft.change(current: String?): GlossaryChange = when {
    translation == current -> GlossaryChange.Same
    !baseKnown && current != null -> GlossaryChange.Verify
    baseKnown && base != current -> GlossaryChange.Conflict
    translation == null -> GlossaryChange.Delete
    current == null -> GlossaryChange.Add
    else -> GlossaryChange.Modify
}

internal fun glossaryEntryError(source: String, draft: GlossaryDraft): String? {
    // 允许删除旧的不规范词条。公共表只接收单行原词、译名及指南约定的可选简注。
    val target = draft.translation ?: return null
    fun String.hasLineOrControl() = any { it.isISOControl() || it == '\u2028' || it == '\u2029' }
    return when {
        source.isBlank() || target.isBlank() -> "请补全原词和译名"
        source.hasLineOrControl() -> "请使用单行原词"
        target.substringBefore(" #").isBlank() || target.startsWith('#') -> "请先填写译名"
        target.hasLineOrControl() -> "译名和简短备注应写在同一行"
        else -> null
    }
}

internal fun glossaryReviewHint(source: String): String? = when {
    source.any { it in "。！？!?、" } -> "选文含断句标点，请核实是否选入了整句。"
    listOf("さん", "ちゃん", "くん", "様").any(source::endsWith) -> "原词带称呼，请核实是否只需收录专名。"
    source.codePointCount(0, source.length) == 1 -> "单字容易匹配普通词，请检查在本书中的其他用法。"
    else -> null
}

/** 仅将用户逐条确认的改动叠加在最新表上，任何已展示值变化都需重新确认。 */
internal fun reviewedGlossary(
    shown: Map<String, String>, latest: Map<String, String>, selected: Map<String, GlossaryDraft>,
): Map<String, String>? {
    require(selected.isNotEmpty())
    if (selected.keys.any { latest[it] != shown[it] && latest[it] != selected.getValue(it).translation }) return null
    return latest.toMutableMap().apply {
        for ((key, draft) in selected) {
            require(glossaryEntryError(key, draft) == null)
            val target = draft.translation
            if (target == null) remove(key) else put(key, target)
        }
    }
}

internal fun LibraryState.finishGlossaryReview(
    book: BookRef, saved: Map<String, String>, submitted: Map<String, GlossaryDraft>,
): LibraryState {
    val terms = localGlossary(book).toMutableMap()
    for ((key, sent) in submitted) {
        val local = terms[key] ?: continue
        if (local.base == sent.base && local.baseKnown == sent.baseKnown)
            terms[key] = local.copy(baseKnown = true, base = saved[key])
    }
    return saveLocalGlossary(book, terms).copy(personalGlossaries = personalGlossaries + (book.key to saved))
}
