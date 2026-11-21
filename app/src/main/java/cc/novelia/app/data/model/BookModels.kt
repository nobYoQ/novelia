package cc.novelia.app.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable data class Author(val name: String = "", val link: String? = null)

/**
 * 账号所属的云端阅读摘要，与本机精确段落/字符位置独立。
 * chapterResolved 表示章节标识已经过目录解析；更换账号时不可沿用旧账号的阅读摘要。
 */
@Serializable data class CloudReadingProgress(
    val account: String, val lastReadAt: Long? = null, val chapterId: String? = null,
    val chapterIndex: Int? = null, val chapterCount: Int? = null,
    val chapterResolved: Boolean = false,
    val chapterTitle: String? = null,
) {
    val hasHistory get() = (lastReadAt ?: 0) > 0 || !chapterId.isNullOrBlank()
}

/** 书目的稳定身份；key 用于状态映射和缓存，标题变化或列表排序不应改变它。 */
@Serializable data class BookRef(val provider: String, val id: String) {
    val key: String get() = "$provider/$id"
    val isWenku get() = provider == "wenku"
    val isLocal get() = provider == "local"
    val isLocalSeries get() = provider == "local-series"
    val isVolumeParent get() = isWenku || isLocalSeries
    val isOnline get() = !isLocal && !isLocalSeries
    val isWebNovel get() = isOnline && !isWenku
    val url get() = if (isWenku) "https://n.novelia.cc/wenku/$id" else "https://n.novelia.cc/novel/$key"
    companion object {
        fun fromKey(key: String): BookRef = key.split('/', limit = 2).let { BookRef(it[0], it.getOrElse(1) { "" }) }
        internal fun newLocalSeries() = BookRef("local-series", java.util.UUID.randomUUID().toString())
    }
}

enum class BookMedium { Novel, Comic }

/** 列表与书架共用的轻量摘要，不包含章节正文；云端阅读摘要带有独立的账号归属。 */
@Serializable data class BookCard(
    val ref: BookRef, val title: String, val originalTitle: String = "", val cover: String? = null,
    val subtitle: String = "", val tags: List<String> = emptyList(), val translated: Int = 0, val total: Int = 0,
    val favored: String? = null, val updateAt: Long? = null,
    val translations: Map<String, Int> = emptyMap(), val volumeIds: List<String> = emptyList(),
    val cloudReading: CloudReadingProgress? = null, val authors: List<String> = emptyList(),
    // null 表示旧书目尚未获取分类；空 attentions 则明确表示没有内容警告。
    val novelType: String? = null, val attentions: List<String>? = null,
    val totalCharacters: Long? = null,
    // 出版目录的卷数；文库的 total / volumeIds 仍记录上传文件，不能用于显示出版卷数。
    // null 表示列表摘要或旧收藏尚未取得出版目录，不能从中日文文件数推算。
    val publishedVolumeCount: Int? = null,
    // null 表示旧摘要尚未取得插画师；空列表表示详情明确没有插画师。
    val artists: List<String>? = null,
    // 本地书架的正文章数与阅读顺序分开保存，避免影响插图页定位和阅读进度。
    val localChapterCount: Int? = null,
    // 只展示本次从目录确认的最新章，不把它随书架备份长期保存。
    @Transient val latestChapter: TocItem? = null,
    val titleLanguage: FontLanguage? = null,
    val medium: BookMedium? = null,
)

internal fun translatedTitleLanguage(chinese: String?) = if (chinese.isNullOrBlank()) FontLanguage.Japanese else FontLanguage.Chinese

internal val BookCard.displayLanguage get() = titleLanguage ?: when {
    !ref.isOnline || originalTitle.isBlank() -> null
    title == originalTitle -> FontLanguage.Japanese
    else -> FontLanguage.Chinese
}

// 旧版本的本地摘要以原件格式开头。书名可自由修改，不用作分类依据。
internal val BookCard.knownShelfMedium: BookMedium? get() = medium ?: if (!ref.isLocal) BookMedium.Novel else
    when (subtitle.substringBefore(" · ").lowercase()) {
        in comicArchiveFormats -> BookMedium.Comic
        "txt", "srt" -> BookMedium.Novel
        else -> null
    }
internal val BookCard.shelfMedium: BookMedium get() = knownShelfMedium ?: BookMedium.Novel
