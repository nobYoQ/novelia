package cc.novelia.app.ui.components.book

import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.CloudFolders
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.data.model.PendingAction
import cc.novelia.app.ui.shelf.bookFavoriteState
import cc.novelia.app.ui.shelf.BookFavoriteState
import cc.novelia.app.data.library.acknowledgeCompletedBookUpdates
import cc.novelia.app.data.storage.localReadingProgressCandidates
import cc.novelia.app.data.storage.restoreLocalReadingProgress
import cc.novelia.app.data.updates.BookUpdateInfo
import cc.novelia.app.ui.navigation.AppController
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.floor
import cc.novelia.app.data.model.withKnownChapter

/** progress 为 0 表示零进度，null 表示无法确定数值；已有历史但未解析章号时仍保留文字提示。 */
internal data class BookRowStatus(
    val progress: Float? = 0f,
    val progressLabel: String = "未读",
    val updateLabel: String? = null,
    val compactProgressLabel: String = progressLabel,
)

/**
 * 在线书按已到达的章节计算。已定位的本地书按章内段落估算，不把刚进入末章显示为读完。
 * 云端只能提供到达的章节，按账号隔离后再与本地记录比较，preferCloud 可要求优先展示。
 * 云端时间为秒，本地 Position.updatedAt 为毫秒；比较时统一单位，未知云端进度不视为未读。
 */
internal fun bookRowStatus(book: BookCard, saved: SavedBook?, position: Position?, update: BookUpdateInfo?, account: String? = null, preferCloud: Boolean = false): BookRowStatus {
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
    val label = when {
        finished -> "已读 100%"
        useCloud -> cloudChapter?.let { "读到第 $it 章" } ?: "有阅读记录"
        unknownCloud && progress == null -> "云端进度待同步"
        position == null && progress == 0f -> "未读"
        localFraction != null -> if(localFraction < .01f) "阅读中" else "已读约 ${(localFraction * 100).toInt()}%"
        progress == null -> "继续阅读"
        else -> "已读 ${floor(progress * 100).toInt().coerceIn(0, 100)}%"
    }
    val updates = when {
        (update?.newChapters ?: 0) > 0 -> "更新 ${update!!.newChapters} 章"
        (update?.newVolumes ?: 0) > 0 -> "更新 ${update!!.newVolumes} 卷"
        update?.translations?.values?.any { it > 0 } == true -> "译文更新"
        saved?.hasUpdates == true || update?.hasChanges == true -> "有更新"
        else -> null
    }
    val compact = when {
        progress == null || progress == 0f -> label
        localFraction != null && localFraction < .01f -> label
        localFraction != null -> "约 ${(progress * 100).toInt()}%"
        else -> "${(progress * 100).toInt()}%"
    }
    return BookRowStatus(progress, label, updates, compact)
}

internal fun bookUpdateDate(epochSeconds: Long?, zone: ZoneId = ZoneId.systemDefault()): String? =
    formatBookUpdateTime(epochSeconds, "yyyy-MM-dd", zone)

internal fun bookUpdateDateTime(epochSeconds: Long?, zone: ZoneId = ZoneId.systemDefault()): String? =
    formatBookUpdateTime(epochSeconds, "yyyy-MM-dd HH:mm", zone)

private fun formatBookUpdateTime(epochSeconds: Long?, pattern: String, zone: ZoneId): String? =
    epochSeconds?.takeIf { it > 0 }?.let { value ->
        runCatching { DateTimeFormatter.ofPattern(pattern).format(Instant.ofEpochSecond(value).atZone(zone)) }.getOrNull()
    }

internal data class BookListPresentation(
    val books: Map<String, SavedBook> = emptyMap(),
    val positions: Map<String, Position> = emptyMap(),
    val updates: Map<String, BookUpdateInfo> = emptyMap(),
    val account: String? = null,
    val pending: List<PendingAction> = emptyList(),
    val cloudFolders: CloudFolders? = null,
) {
    // 只采用当前列表响应的云端关系，不读取可能属于旧账号的本地 BookCard.favored。
    fun favoriteState(book: BookCard): BookFavoriteState = bookFavoriteState(
        book.ref, book.ref.key in books, book.favored, account, pending,
        localFolderName = books[book.ref.key]?.folder, cloudFolders = cloudFolders,
    )
}

internal val LocalBookListPresentation = compositionLocalOf { BookListPresentation() }

@Composable internal fun rememberBookListPresentation(c: AppController): BookListPresentation {
    val profile by c.session.profile.collectAsStateWithLifecycle()
    val cloudFolders = rememberCloudFavoriteFolders(c)
    val source = remember(c.store) {
        c.store.state.map { BookListPresentation(it.books.associateBy { saved -> saved.book.ref.key }, it.positions, it.bookUpdates, pending = it.pending) }
            .distinctUntilChanged()
    }
    val presentation by source.collectAsStateWithLifecycle(initialValue = remember(c.store) {
        c.store.state.value.let { BookListPresentation(it.books.associateBy { saved -> saved.book.ref.key }, it.positions, it.bookUpdates, pending = it.pending) }
    })
    val legacyLocalPositions = remember(c.store, presentation.books, presentation.positions) {
        c.store.state.value.localReadingProgressCandidates()
    }
    LaunchedEffect(c.store, legacyLocalPositions) {
        c.store.restoreLocalReadingProgress(legacyLocalPositions)
    }
    LaunchedEffect(c.store, presentation.books, presentation.positions, presentation.updates, profile?.username) {
        withContext(Dispatchers.IO) {
            c.store.update { it.acknowledgeCompletedBookUpdates(profile?.username) }
        }
    }
    return remember(presentation, profile?.username, cloudFolders) {
        presentation.copy(account = profile?.username, cloudFolders = cloudFolders)
    }
}
