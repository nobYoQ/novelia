package cc.novelia.app.data.model

import kotlinx.serialization.Serializable
import java.net.URI

@Serializable data class WebOutline(
    val providerId: String = "", val novelId: String = "", val titleJp: String = "", val titleZh: String? = null,
    val type: String = "", val attentions: List<String> = emptyList(), val keywords: List<String> = emptyList(),
    val extra: String? = null, val favored: String? = null, val lastReadAt: Long? = null,
    val total: Int = 0, val jp: Int = 0, val youdao: Int = 0, val gpt: Int = 0, val sakura: Int = 0, val updateAt: Long? = null
) {
    fun card() = BookCard(BookRef(providerId, novelId), titleZh?.takeIf { it.isNotBlank() } ?: titleJp, titleJp, subtitle = "$type · $total 章", tags = keywords, translated = maxOf(gpt, sakura, youdao), total = total, favored = favored, updateAt = updateAt, translations = mapOf("gpt" to gpt, "sakura" to sakura, "youdao" to youdao), titleLanguage = translatedTitleLanguage(titleZh), novelType = type, attentions = attentions)
    // 收藏响应不提供阅读历史，即使账号读过该书；缺失表示未知，不能当作未读。
    fun card(account: String?) = card().copy(cloudReading = account?.takeIf { (lastReadAt ?: 0) > 0 }
        ?.let { CloudReadingProgress(it, lastReadAt = lastReadAt) })
}

@Serializable data class TocItem(val titleJp: String = "", val titleZh: String? = null, val chapterId: String? = null,
    val createAt: Long? = null, val depth: Int = 0, val epubFragment: String? = null,
    @kotlinx.serialization.Transient val epubHasIllustration: Boolean = false) {
    val title get() = titleZh?.takeIf { it.isNotBlank() } ?: titleJp
}

@Serializable data class WebDetail(
    val wenkuId: String? = null, val titleJp: String = "", val titleZh: String? = null, val authors: List<Author> = emptyList(),
    val type: String = "", val attentions: List<String> = emptyList(), val keywords: List<String> = emptyList(),
    val points: Long? = null, val totalCharacters: Long? = null, val introductionJp: String = "", val introductionZh: String? = null,
    val glossary: Map<String, String> = emptyMap(), val toc: List<TocItem> = emptyList(), val visited: Long = 0, val syncAt: Long = 0,
    val favored: String? = null, val lastReadChapterId: String? = null, val jp: Int = 0, val youdao: Int = 0, val gpt: Int = 0, val sakura: Int = 0,
    val updateAt: Long? = null
) {
    val title get() = titleZh?.takeIf { it.isNotBlank() } ?: titleJp
    // 原站详情接口根据章节发布时间推导书籍更新时间。
    val lastUpdatedAt get() = updateAt?.takeIf { it > 0 } ?: toc.asSequence()
        .filter { it.chapterId != null }.mapNotNull { it.createAt?.takeIf { time -> time > 0 } }.maxOrNull()
    val lastUpdatedChapter get() = toc.withIndex().filter { it.value.chapterId != null }
        .maxWithOrNull(compareBy<IndexedValue<TocItem>> { it.value.createAt?.takeIf { time -> time > 0 } ?: 0L }
            .thenBy { it.index })?.value

    internal fun catalogBehind(book: BookCard): Boolean {
        // 列表 updateAt 是目录变动时间，不能和从 createAt 推导出的章节发布时间比较。
        return (updateAt != null && updateAt > 0 && (book.updateAt ?: 0) > updateAt) ||
            (book.total > 0 && book.total > toc.count { it.chapterId != null })
    }

    internal fun latestChapterFor(book: BookCard): TocItem? {
        if (catalogBehind(book)) return null
        return latestReadableChapter()
    }

    internal fun latestReadableChapter(): TocItem? {
        val latest = lastUpdatedChapter?.takeUnless { it.chapterId.isNullOrBlank() } ?: return null
        if (latest.title.isNotBlank()) return latest
        val number = toc.asSequence().filter { it.chapterId != null }.indexOfFirst { it.chapterId == latest.chapterId } + 1
        return latest.copy(titleZh = "第 $number 章")
    }

    fun card(ref: BookRef) = BookCard(ref, title, titleJp, subtitle = authors.joinToString { it.name }, tags = keywords, total = toc.count { it.chapterId != null }, translated = maxOf(gpt, sakura, youdao), favored = favored, updateAt = lastUpdatedAt, translations = mapOf("gpt" to gpt, "sakura" to sakura, "youdao" to youdao), authors = authors.map { it.name }, titleLanguage = translatedTitleLanguage(titleZh), novelType = type, attentions = attentions, totalCharacters = totalCharacters?.takeIf { it >= 0 })
    fun card(ref: BookRef, account: String?): BookCard {
        val chapters = toc.filter { it.chapterId != null }
        return card(ref).copy(cloudReading = account?.let {
            val index = chapters.indexOfFirst { it.chapterId == lastReadChapterId }.takeIf { it >= 0 }
            CloudReadingProgress(it, chapterId = lastReadChapterId,
                chapterIndex = index, chapterCount = chapters.size, chapterResolved = true,
                chapterTitle = index?.let { i -> chapters[i].title.takeIf(String::isNotBlank) })
        })
    }
}

@Serializable data class Chapter(
    val titleJp: String = "", val titleZh: String? = null, val novelTitleJp: String? = null, val novelTitleZh: String? = null,
    val prevId: String? = null, val nextId: String? = null, val paragraphs: List<String> = emptyList(),
    val youdaoParagraphs: List<String>? = null, val gptParagraphs: List<String>? = null, val sakuraParagraphs: List<String>? = null,
    val localContent: LocalReadingContent? = null,
    @kotlinx.serialization.Transient val epubParts: List<EpubReadingPart> = emptyList(),
    @kotlinx.serialization.Transient val originalDownload: Boolean = false,
) { val title get() = titleZh?.takeIf { it.isNotBlank() } ?: titleJp }

internal const val WEB_ILLUSTRATION_PREFIX = "<图片>"

internal fun String.webIllustrationUrl(): String? {
    if (!startsWith(WEB_ILLUSTRATION_PREFIX)) return null
    val url = removePrefix(WEB_ILLUSTRATION_PREFIX).trim()
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    return url.takeIf { uri.host != null && (uri.scheme == "http" || uri.scheme == "https") }
}

internal val Chapter.hasWebIllustration: Boolean
    get() = paragraphs.any { it.webIllustrationUrl() != null }

internal val Chapter.headingLanguage get() = when {
    localContent != null -> null
    titleZh.isNullOrBlank() -> FontLanguage.Japanese
    else -> FontLanguage.Chinese
}
