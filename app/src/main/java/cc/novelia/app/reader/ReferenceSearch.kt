package cc.novelia.app.reader

import cc.novelia.app.data.model.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 打开时固定当前实际章节和截止点。前文检索与本章词条共用同一份截断后的正文。 */
internal data class ReferenceWindow(
    val chapterId: String,
    val title: String,
    val paragraphs: List<ReadingParagraph>,
    val boundary: BookSearchBoundary,
    val selection: ReferenceQuote? = null,
    val selectedPrefix: TextPart? = null,
) {
    val query get() = selection?.text?.trim()?.takeIf {
        it.length in 1..48 && it.none { c -> c.isISOControl() || c in "。！？；" }
    }.orEmpty()

    fun before(settings: ReaderSettings): List<ReadingParagraph> {
        val end = boundary.paragraph
        if(end < 0) return emptyList()
        if(end >= paragraphs.size) return paragraphs
        val prefix = paragraphs.subList(0, end)
        if(selection != null) {
            val part = selectedPrefix?.takeIf { it.text.isNotBlank() } ?: return prefix
            return prefix + paragraphs[end].copy(parts = listOf(part))
        }
        if(boundary.textOffset <= 0) return prefix
        val last = paragraphs[end].searchable(BookSearchOptions(), boundary.textOffset, settings)
        return prefix + last
    }
}

internal data class ReferenceHit(
    val chapterId: String, val title: String, val snippet: String, val context: String, val matched: String,
)

internal data class ReferenceHistory(
    val hits: List<ReferenceHit>, val missing: Int, val limited: Boolean, val hasDirectory: Boolean,
)

/** 倒序遍历本地可用的章节，每段最多一条。摘要和展开后的上下文都只从截止点之前取。 */
internal suspend fun referenceHistory(
    window: ReferenceWindow, toc: List<TocItem>, names: List<String>, settings: ReaderSettings,
    load: suspend (String) -> Chapter?, onFirst: (suspend (ReferenceHit) -> Unit)? = null,
    limit: Int = 32, chapterLimit: Int = 200, budget: Long = 2_000_000,
): ReferenceHistory {
    val directory = toc.filter { it.chapterId != null }.distinctBy { it.chapterId }
    val current = directory.indexOfFirst { it.chapterId == window.chapterId }
    val hits = mutableListOf<ReferenceHit>()
    val terms = names.filter(String::isNotBlank).distinctBy { it.lowercase() }.sortedByDescending { it.length }
    var missing = 0
    var remaining = budget
    val work = currentCoroutineContext()
    fun result(limited: Boolean) = ReferenceHistory(hits, missing, limited, current >= 0)
    if(terms.isEmpty()) return result(false)
    for(distance in 0..current.coerceAtLeast(0)) {
        work.ensureActive()
        if(distance > chapterLimit) return result(true)
        val index = current - distance
        val chapterId = if(distance == 0) window.chapterId else requireNotNull(directory[index].chapterId)
        val paragraphs = if(distance == 0) window.before(settings) else {
            val chapter = load(chapterId)
            if(chapter == null) { missing++; continue }
            prepareReadingParagraphs(chapter, settings) { work.ensureActive() }
        }
        val label = if(distance == 0) "本章" else {
            val title = directory[index].title
            if(title.isBlank()) "第 ${index + 1} 章" else title
        }
        for(i in paragraphs.indices.reversed()) {
            work.ensureActive()
            val paragraph = paragraphs[i]
            if(paragraph.imageUrl != null || paragraph.localImageId != null) continue
            for(part in paragraph.parts) {
                val text = part.text
                remaining -= text.length
                if(remaining < 0) return result(true)
                // 同段混用全名和简称时，摘要应围绕最后一次提及。同一位置优先完整名称。
                var at = -1
                var name = ""
                for(term in terms) {
                    val index = text.lastIndexOf(term, ignoreCase = true)
                    if(index > at) { at = index; name = term }
                }
                if(at < 0) continue
                fun excerpt(before: Int, after: Int): String {
                    val start = (at - before).coerceAtLeast(0)
                    val end = (at + name.length + after).coerceAtMost(text.length)
                    return (if(start > 0) "…" else "") + text.substring(start, end) + (if(end < text.length) "…" else "")
                }
                // 优先使用同一版本的相邻段落，不能从后续章节补充上下文。
                fun nearby(offset: Int) = paragraphs.getOrNull(i + offset)?.parts?.firstOrNull { it.source == part.source }
                    ?.text?.takeIf { it.isNotBlank() }
                val context = listOfNotNull(nearby(-1)?.takeLast(240), excerpt(240, 280), nearby(1)?.take(240)).joinToString("\n\n")
                val hit = ReferenceHit(chapterId, label, excerpt(32, 54), context, name)
                hits.add(hit)
                if(hits.size == 1) onFirst?.invoke(hit)
                if(hits.size >= limit) return result(true)
                break
            }
        }
    }
    return result(false)
}

/** 仅为本次面板构建首字符索引，避免每条词条都扫描一次本章。 */
internal suspend fun chapterReferences(entries: List<ReaderReference>, paragraphs: List<ReadingParagraph>): List<ReaderReference> {
    if(entries.isEmpty()) return emptyList()
    val work = currentCoroutineContext()
    val index = mutableMapOf<Char, MutableList<Pair<String, Int>>>()
    entries.forEachIndexed { i, entry ->
        work.ensureActive()
        for(term in entry.names) index.getOrPut(term.first().lowercaseChar()) { mutableListOf() }.add(term to i)
    }
    val seen = linkedSetOf<Int>()
    for(paragraph in paragraphs) {
        work.ensureActive()
        for(part in paragraph.parts) {
            val text = part.text
            for(i in text.indices) {
                if(i % 512 == 0) work.ensureActive()
                val options = index[text[i].lowercaseChar()] ?: continue
                for((term, row) in options) {
                    if(row !in seen && text.regionMatches(i, term, 0, term.length, true)) seen.add(row)
                }
            }
        }
    }
    return seen.toList().asReversed().map { entries[it] }
}
