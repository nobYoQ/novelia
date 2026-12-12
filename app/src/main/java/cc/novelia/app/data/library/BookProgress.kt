package cc.novelia.app.data.library

import cc.novelia.app.data.model.*
import cc.novelia.app.data.updates.BookUpdateInfo

/** 展示与筛选共用同一份进度。未知进度有别于从未阅读。 */
internal data class BookProgress(
    val fraction: Float?, val finished: Boolean, val useCloud: Boolean,
    val cloudChapter: Int?, val unknownCloud: Boolean, val localFraction: Float?,
) {
    val percent get() = fraction?.let { (it * 100).toInt().coerceIn(0, 100) }
}

internal fun bookProgress(book: BookCard, saved: SavedBook?, position: Position?, update: BookUpdateInfo?,
    account: String? = null, preferCloud: Boolean = false): BookProgress {
    val savedCloud = saved?.book?.cloudReading?.takeIf { it.account == account }
    val cloudRecord = book.cloudReading?.takeIf { it.account == account }?.withKnownChapter(savedCloud) ?: savedCloud
    val cloud = cloudRecord?.takeIf { it.hasHistory }
    val unknownCloud = account != null && book.ref.isWebNovel && cloudRecord?.chapterResolved != true && cloud == null && position == null
    val useCloud = cloud != null && (preferCloud || position == null || (cloud.lastReadAt ?: 0) > position.updatedAt / 1000 ||
        (cloud.lastReadAt == null && (cloud.chapterIndex ?: -1) > (position.chapterIndex ?: -1)))
    val count = maxOf(book.total, saved?.book?.total ?: 0, position?.chapterCount ?: 0)
    val chapter = position?.chapterIndex
    val newChapters = (update?.newChapters ?: 0).coerceAtLeast(0)
    val finished = saved?.status == "读完" && !(preferCloud && useCloud) && newChapters == 0 &&
        (position?.chapterCount == null || position.chapterCount >= count)
    // 云端记录到达的章节，文字与进度填充均采用同一从 1 开始的章号。
    val cloudChapter = cloud?.chapterIndex?.takeIf { it >= 0 && it < (cloud.chapterCount ?: 0) }?.plus(1)
    val localFraction = if(book.ref.isLocal && !useCloud && !finished && position != null &&
        chapter != null && chapter in 0 until count && !position.chapterCompleted) {
        position.paragraphCount?.takeIf { it > 0 }?.let { paragraphs ->
            // index 0 是标题，1 是首段。末页可能停在段落中间，完成以独立标记为准。
            val before = (position.index.coerceAtLeast(1) - 1).coerceAtMost(paragraphs - 1)
            ((chapter + before.toDouble() / paragraphs) / count).toFloat().coerceAtMost(.999999f)
        }
    } else null
    val progress = when {
        finished -> 1f
        useCloud -> cloudChapter?.let { it.toFloat() / maxOf(count, cloud?.chapterCount ?: 0) }
        saved?.status == "读完" && position == null && newChapters > 0 && count > 0 -> (count - newChapters).coerceAtLeast(0).toFloat() / count
        unknownCloud -> null
        position == null -> 0f
        chapter == null || chapter < 0 || count <= 0 || chapter >= count -> null
        localFraction != null -> localFraction
        else -> ((chapter + 1).toFloat() / count).coerceIn(0f, 1f)
    }
    return BookProgress(progress, finished, useCloud, cloudChapter, unknownCloud, localFraction)
}
