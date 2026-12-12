package cc.novelia.app.reader

import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.TocItem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class BookTextMatch(val chapterId: String, val chapterLabel: String, val paragraph: Int, val snippet: String,
    val part: Int = 0, val start: Int = 0, val end: Int = 0,
    val sourceParagraph: Int = paragraph, val snippetStart: Int = start, val textHash: Int = 0) {
    val readingMatch get() = ReadingTextMatch(paragraph, part, start, end)
}
data class BookTextSearchResult(val matches: List<BookTextMatch>, val scannedChapters: Int, val availableChapters: Int, val totalChapters: Int, val truncated: Boolean)

enum class BookSearchRange(val label: String) { All("全部"), Current("当前章"), Read("已读范围"), Through("指定截止章") }
enum class BookSearchLanguage(val label: String) { Display("当前显示"), Original("仅原文"), Translation("仅译文") }

/** 已读边界按打开搜索时的屏首字符固定。缺少可靠定位时不放宽为全书搜索。 */
data class BookSearchBoundary(val chapterId: String, val paragraph: Int, val textOffset: Int)
data class BookSearchOptions(
    val range: BookSearchRange = BookSearchRange.All, val language: BookSearchLanguage = BookSearchLanguage.Display,
    val boundary: BookSearchBoundary? = null, val through: Int? = null,
)

internal fun BookTextMatch.matchesText(display: ReadingParagraph?, term: String): Boolean {
    val text = display?.parts?.getOrNull(part)?.text ?: return false
    return text.hashCode() == textHash && end - start == term.length && text.regionMatches(start, term, 0, term.length, true)
}

internal fun ReadingParagraph.searchable(options: BookSearchOptions, cutoff: Int?, settings: ReaderSettings): ReadingParagraph {
    if(cutoff == null && options.language == BookSearchLanguage.Display) return this
    val starts = cutoff?.let { paragraphPartStarts(this, settings) }
    return copy(parts = parts.mapIndexed { index, part ->
        val translated = when(part.source) {
            "译文", "sakura", "gpt", "youdao" -> true
            else -> false
        }
        val include = when(options.language) {
            BookSearchLanguage.Display -> true
            BookSearchLanguage.Translation -> translated
            BookSearchLanguage.Original -> !translated
        }
        val length = when {
            !include -> 0
            cutoff == null -> part.text.length
            else -> (cutoff - starts!![index] - settings.resolvedIndentSize).coerceIn(0, part.text.length)
        }
        if(length == part.text.length) part else part.copy(text = part.text.take(length))
    })
}

/**
 * 用阅读器相同的语言投影和繁体处理搜索全书，结果可直接交给阅读器做精确定位。
 * load 返回 null 表示本章当前不可用，具体是否联网由调用方决定；章节标题分组不计为章节。
 * availableChapters 统计已取得内容的章数，scannedChapters 只统计完整扫描的章节。
 * 达到结果数或字符预算时设置 truncated，界面应提示范围有限，不能把结果解释为全书无遗漏。
 */
suspend fun searchBookText(toc: List<TocItem>, query: String, settings: ReaderSettings,
    load: suspend (String) -> Chapter?, maxResults: Int = 200, maxCharacters: Long = 20_000_000,
    options: BookSearchOptions = BookSearchOptions(),
    onProgress: (suspend (BookTextSearchResult) -> Unit)? = null): BookTextSearchResult {
    val directory = toc.filter { it.chapterId != null }.distinctBy { it.chapterId }
    val boundary = options.boundary
    val current = directory.indexOfFirst { it.chapterId == boundary?.chapterId }
    val startChapter = if(options.range == BookSearchRange.Current) current else 0
    val lastChapter = when(options.range) {
        BookSearchRange.All -> directory.lastIndex
        BookSearchRange.Through -> requireNotNull(options.through) - 1
        else -> current
    }
    if(options.range != BookSearchRange.All) require(startChapter >= 0 && lastChapter in directory.indices) {
        "无法确认章节范围，请指定截止章或重新打开搜索"
    }
    val chapters = directory.subList(startChapter, lastChapter + 1)
    val term = query.trim()
    if(term.isEmpty()) return BookTextSearchResult(emptyList(), 0, 0, chapters.size, false)
    val matches = mutableListOf<BookTextMatch>()
    var scanned = 0
    var available = 0
    var characters = 0L
    var truncated = false
    var published = 0
    var lastReport = System.nanoTime()
    chapterLoop@ for((chapterIndex, item) in chapters.withIndex()) {
        currentCoroutineContext().ensureActive()
        val id = requireNotNull(item.chapterId)
        val chapter = load(id) ?: continue
        available++
        val jobContext = currentCoroutineContext()
        val paragraphs = prepareReadingParagraphs(chapter, settings) { jobContext.ensureActive() }
        val limit = boundary?.takeIf { options.range == BookSearchRange.Read && id == it.chapterId }
        for((index, original) in paragraphs.withIndex()) {
            if(limit != null && index > limit.paragraph) break
            val paragraph = original.searchable(options, limit?.takeIf { it.paragraph == index }?.textOffset, settings)
            currentCoroutineContext().ensureActive()
            if(paragraph.imageUrl != null || paragraph.localImageId != null) continue
            characters += paragraph.parts.sumOf { it.text.length }.toLong()
            if(characters > maxCharacters || matches.size >= maxResults) { truncated = true; break }
            val occurrences = findReadingTextMatches(listOf(paragraph), term, (maxResults - matches.size + 1).coerceAtLeast(0)) { jobContext.ensureActive() }
            for(match in occurrences) {
                if(matches.size >= maxResults) { truncated = true; break }
                val text = paragraph.parts[match.part].text
                val from = (match.start - 35).coerceAtLeast(0)
                val to = (match.end + 65).coerceAtMost(text.length)
                matches += BookTextMatch(id, "第 ${startChapter + chapterIndex + 1} 章 · ${item.title}", index,
                    (if(from > 0) "…" else "") + text.substring(from, to) + if(to < text.length) "…" else "",
                    match.part, match.start, match.end, paragraph.index, match.start - from + if(from > 0) 1 else 0,
                    original.parts[match.part].text.hashCode())
            }
            if(truncated) break
        }
        if(!truncated) scanned++
        else break@chapterLoop
        if(onProgress != null && chapterIndex < chapters.lastIndex &&
            ((published == 0 && matches.isNotEmpty()) || System.nanoTime() - lastReport >= 150_000_000L)) {
            onProgress(BookTextSearchResult(matches.toList(), scanned, available, chapters.size, false))
            published = matches.size
            lastReport = System.nanoTime()
        }
    }
    return BookTextSearchResult(matches, scanned, available, chapters.size, truncated)
}
