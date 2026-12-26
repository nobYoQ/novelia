package cc.novelia.app.ui.shelf

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.auth.SessionBinding
import cc.novelia.app.data.library.resumeDestination
import cc.novelia.app.data.library.withCloudReadingMetadata
import cc.novelia.app.data.library.withoutReadingHistory
import cc.novelia.app.data.model.*
import cc.novelia.app.data.network.ApiException
import cc.novelia.app.ui.account.ProfileDetailList
import cc.novelia.app.ui.account.ProfileDetailScreen
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.LocalThemeWallpaper
import cc.novelia.app.ui.theme.wallpaperCardColor
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

private const val HISTORY_PAGE_SIZE = 20

private data class HistoryRemoval(val book: BookCard, val binding: SessionBinding? = null)

private data class HistoryCatalogRow(val book: BookCard? = null, val failed: Boolean = false,
    val attempt: Int = 0, val checkedAt: Long = 0)

private fun MutableMap<BookRef, HistoryCatalogRow>.retryAction(ref: BookRef): (() -> Unit)? {
    val row = this[ref]?.takeIf { it.failed } ?: return null
    return { this[ref] = row.copy(failed = false, attempt = row.attempt + 1) }
}

// 已补齐的摘要随当前列表保留；滚回旧条目时先展示上次结果。
@Composable
private fun rememberHistoryCatalogs(c: AppController, books: List<BookCard>, binding: SessionBinding, generation: Long,
    refreshKey: Any? = null, cloud: Boolean = false): MutableMap<BookRef, HistoryCatalogRow> {
    val rows = remember(c, binding, generation, refreshKey) { mutableStateMapOf<BookRef, HistoryCatalogRow>() }
    for (book in books) {
        if (!book.ref.isWebNovel) continue
        key(book.ref) {
            val attempt = rows[book.ref]?.attempt ?: 0
            LaunchedEffect(c, binding, generation, refreshKey, attempt) {
                val lastCheck = rows[book.ref]?.checkedAt ?: 0L
                if (System.currentTimeMillis() - lastCheck in 0 until 5 * 60_000L) return@LaunchedEffect
                try {
                    c.historyCatalog.load(book, binding) { resolved ->
                        rows[book.ref] = HistoryCatalogRow(book = resolved, attempt = attempt)
                        if (cloud) c.store.update { it.withCloudReadingMetadata(listOf(resolved), binding.account) }
                    }
                    rows[book.ref]?.let { rows[book.ref] = it.copy(checkedAt = System.currentTimeMillis()) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val prior = rows[book.ref]?.book?.takeUnless { e is ApiException && e.status in setOf(401, 403, 404) }
                    rows[book.ref] = HistoryCatalogRow(prior, failed = true, attempt = attempt)
                }
            }
        }
    }
    return rows
}

@Composable fun HistoryScreen(c: AppController) {
    val state by c.store.state.collectAsStateWithLifecycle()
    val profile by c.session.profile.collectAsStateWithLifecycle()
    val generation by c.store.cacheGeneration.collectAsStateWithLifecycle()
    val binding = c.session.capture()
    val history = remember(state.readingHistory) { state.readingHistory.entries.sortedByDescending { it.value.lastReadAt } }
    val books = remember(state.books) { state.books.associateBy { it.book.ref.key } }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val calendar = remember(zone, today) { HistoryCalendar(zone, today) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var localPage by rememberSaveable { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var version by remember { mutableIntStateOf(0) }
    var manage by rememberSaveable { mutableStateOf(false) }
    var clear by remember(tab, binding) { mutableStateOf(false) }
    var removal by remember { mutableStateOf<HistoryRemoval?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val local = tab == 0
    val endSide = if (LocalLayoutDirection.current == LayoutDirection.Ltr) "right" else "left"
    val avoidEdgeToolbar = state.edgeToolbar.enabled && state.edgeToolbar.side == endSide
    val localPages = (history.size + HISTORY_PAGE_SIZE - 1) / HISTORY_PAGE_SIZE
    val currentPage = localPage.coerceIn(0, (localPages - 1).coerceAtLeast(0))
    // 删除末页最后一条时立即显示上一页，并更新保存的页码，避免新增记录时跳回末页。
    if (localPage != currentPage) SideEffect { localPage = currentPage }
    val localEntries = remember(history, currentPage) {
        val start = currentPage * HISTORY_PAGE_SIZE
        history.subList(start, minOf(start + HISTORY_PAGE_SIZE, history.size))
    }
    val scroll = rememberCachedListState(c.uiResults.history,
        listOf("history-scroll", tab, if (local) currentPage else page, binding, generation))

    // null 表示浏览模式。勾选以书目键为准，更新、重新排序和日期分组都不改变所选书目。
    var selection by rememberSaveable { mutableStateOf<Set<String>?>(null) }
    val selected = remember(selection, state.readingHistory) { selection?.intersect(state.readingHistory.keys) }
    var batchRemoval by remember { mutableStateOf<Set<String>?>(null) }
    fun finishSelection() { selection = null }
    fun toggle(key: String) {
        val keys = selected.orEmpty()
        selection = if (key in keys) keys - key else keys + key
    }
    BackHandler(selected != null, onBack = ::finishSelection)

    fun deviceBook(key: String, entry: ReadingHistoryEntry) =
        books[key]?.book ?: BookCard(BookRef.fromKey(key), entry.bookTitle.ifBlank { "未命名作品" })
    // 日期标题随各页首条记录展示，列表索引直接对应当前页。预取不跨页。
    val size = localEntries.size
    val window by remember(scroll, size) { derivedStateOf {
        val first = scroll.firstVisibleItemIndex.coerceIn(0, size)
        val last = scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: first
        first until (maxOf(first, last) + 9).coerceAtMost(size)
    } }
    val nearby = if (local) remember(window, localEntries, books) {
        localEntries.subList(window.first, window.last + 1).map { (key, entry) -> deviceBook(key, entry) }
    } else emptyList()
    val localCatalogs = rememberHistoryCatalogs(c, nearby, binding, generation)

    ProfileDetailScreen("阅读历史", back = { if (selected != null) finishSelection() else c.back() }, actions = {
        if (selected != null) AppTextButton(::finishSelection) { AppText("完成") }
        else HistoryManageButton(state.historyPaused) { manage = true }
    }) { padding ->
        val background = if (LocalThemeWallpaper.current == null) Modifier
            else Modifier.background(wallpaperCardColor(MaterialTheme.colorScheme.surface))
        Column(Modifier.fillMaxSize().padding(padding).then(background)) {
            if (selected == null) HistorySourceTabs(tab) { tab = it }
            else {
                val all = history.isNotEmpty() && selected.size == history.size
                HistorySelectionBar(selected.size, all,
                    onSelectAll = { selection = if (all) emptySet() else state.readingHistory.keys.toSet() },
                    onDelete = { batchRemoval = selected })
            }
            when {
                local -> HistoryList(scroll, Modifier.testTag("local-history-list")) {
                    if (localEntries.isEmpty()) item { EmptyState("还没有阅读记录", icon = Icons.Outlined.History) }
                    itemsIndexed(localEntries, key = { _, item -> item.key }, contentType = { _, _ -> "book" }) { index, (key, entry) ->
                        val saved = books[key]
                        val source = deviceBook(key, entry)
                        val ref = source.ref
                        val catalog = localCatalogs[ref]
                        val book = catalog?.book ?: source
                        val parent = saved?.parentWenkuKey?.let(books::get)?.book?.takeIf { ref.isLocal && it.ref.isVolumeParent }
                        val position = state.positions[key]?.takeIf { it.chapterId == entry.chapterId }
                        val chapter = entry.chapterTitle.takeIf(String::isNotBlank)
                            ?: position?.title?.takeIf(String::isNotBlank)
                            ?: position?.chapterIndex?.takeIf { it >= 0 }?.let { "第 ${it + 1} 章" }
                        val record = HistoryRecord(book, entry.chapterId, chapter, entry.lastReadAt / 1000L)
                        val previous = localEntries.getOrNull(index - 1)?.value?.lastReadAt?.div(1000L)
                        HistoryBookRow(record, calendar.times(record.readSeconds, book.updateAt, previous, index == 0), index == 0,
                            onRead = { c.read(ref, entry.chapterId) }, onCover = { c.showBookDetails(parent?.ref ?: ref) },
                            detailLabel = if (parent?.ref?.isWenku == true || ref.isWenku) "文库详情" else "书籍详情",
                            onRemove = { removal = HistoryRemoval(book) }, canRemove = !deleting,
                            loadingCatalog = (catalog?.checkedAt ?: 0L) == 0L, retryCatalog = localCatalogs.retryAction(ref),
                            avoidEdgeToolbar = avoidEdgeToolbar, checked = selected?.contains(key), onSelect = { toggle(key) })
                    }
                    if (localPages > 1) item(key = "local-pagination") {
                        PageControls(currentPage, localPages) { localPage = it }
                    }
                }
                profile == null -> HistoryList(scroll) {
                    item {
                        EmptyState("登录以查看云端历史", "原站同步到章节，本设备还会保存段落位置。", Icons.Outlined.CloudQueue,
                            action = "登录", onAction = { c.go("login") })
                    }
                }
                else -> CachedAsyncContent(c.uiResults.history, listOf(page, binding, profile?.role, generation),
                    refreshKey = version, validate = { c.session.ensureCurrent(binding) }, load = {
                        val result = c.api.get<Page<WebOutline>>("user/read-history", mapOf("page" to "$page", "pageSize" to "$HISTORY_PAGE_SIZE"))
                        c.session.ensureCurrent(binding)
                        Page(result.pageNumber, result.items.map { it.card(binding.account) })
                    }) { result, _ ->
                    val cards = result.items
                    val catalogs = rememberHistoryCatalogs(c, cards, binding, generation, listOf(page, version, cards), cloud = true)
                    LaunchedEffect(page, result.pageNumber) { page = page.coerceAtMost((result.pageNumber - 1).coerceAtLeast(0)) }
                    LaunchedEffect(cards, binding) {
                        if (c.session.capture() == binding) c.store.update { it.withCloudReadingMetadata(cards, binding.account) }
                    }
                    val records = cards.map { cloudHistoryRecord(it, catalogs[it.ref]?.book, books[it.ref.key]?.book, binding.account) }
                    CloudHistoryList(scroll, calendar, records, page, result.pageNumber, onPage = { page = it }, onRefresh = { version++ }) {
                        record, times, first ->
                        val book = record.book
                        val ref = book.ref
                        var opening by remember(ref, binding) { mutableStateOf(false) }
                        HistoryBookRow(record, times, first, onCover = { c.book(ref) },
                            onRead = {
                                if (!opening) {
                                    opening = true
                                    c.action {
                                        try {
                                            c.session.ensureCurrent(binding)
                                            val detail = c.detail<WebDetail>("novel/${ref.key}")
                                            c.session.ensureCurrent(binding)
                                            val destination = resumeDestination(detail.toc, localId = null, cloudId = detail.lastReadChapterId)
                                                ?: error("这本小说没有可阅读的章节")
                                            c.read(ref, destination.chapterId)
                                        } finally { opening = false }
                                    }
                                }
                            },
                            onRemove = { removal = HistoryRemoval(book, binding) }, canRemove = !deleting,
                            loadingCatalog = (catalogs[ref]?.checkedAt ?: 0L) == 0L, retryCatalog = catalogs.retryAction(ref),
                            avoidEdgeToolbar = avoidEdgeToolbar)
                    }
                }
            }
        }
    }
    if (manage) HistoryManagementSheet(local, state.historyPaused, !deleting && (if (local) history.isNotEmpty() else profile != null),
        onPause = { paused ->
            c.store.update { it.copy(historyPaused = paused) }
            if (profile != null) c.action { c.api.request(if (paused) "PUT" else "DELETE", "user/read-history/paused") }
        },
        onBatch = { manage = false; selection = emptySet() },
        onClear = { manage = false; clear = true }, onDismiss = { manage = false })
    batchRemoval?.let { keys ->
        ConfirmDialog("删除所选阅读历史？", "将删除此设备上所选 ${keys.size} 本书的阅读历史。续读位置和原站云端历史会保留。",
            { batchRemoval = null }, confirmLabel = "删除阅读历史") {
            c.store.update { it.withoutReadingHistory(keys) }
            finishSelection()
        }
    }
    removal?.let { target ->
        ConfirmDialog("删除阅读历史？", if(target.binding == null)
            "删除《${target.book.title}》在此设备的阅读历史，续读位置会保留。"
            else "删除《${target.book.title}》在原站云端的阅读历史，此设备的阅读历史和续读位置会保留。",
            { removal = null }, confirmLabel = "删除阅读历史") {
            if(target.binding == null) c.store.update { it.withoutReadingHistory(target.book.ref) }
            else {
                deleting = true
                c.action {
                    try {
                        c.session.ensureCurrent(target.binding)
                        // 与阅读进度共用队列，以删除意图替换同书尚未上传的进度。
                        c.cloudMutation("DELETE", "user/read-history/${target.book.ref.key}")
                        c.session.ensureCurrent(target.binding)
                        version++
                    } finally { deleting = false }
                }
            }
        }
    }
    if (clear) ConfirmDialog("清空阅读历史？",
        if (local) "此设备的阅读历史将被清除，续读位置会保留。" else "原站账号下的全部阅读历史将被清除。",
        { clear = false }, confirmLabel = "清空阅读历史") {
        if (local) c.store.update { it.copy(readingHistory = emptyMap(), historyMigrated = true) }
        else c.action {
            c.session.ensureCurrent(binding)
            c.api.request("DELETE", "user/read-history")
            c.session.ensureCurrent(binding)
            version++
        }
    }
}

@Composable private fun HistoryList(scroll: LazyListState, listModifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    ProfileDetailList(state = scroll, contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.Top, listModifier = listModifier, content = content)
}

internal fun cloudHistoryRecord(source: BookCard, catalog: BookCard?, saved: BookCard?, account: String?): HistoryRecord {
    val book = (catalog ?: source).withKnownUpdateTime(saved)
    val known = saved?.cloudReading?.takeIf { it.account == account }
    val progress = book.cloudReading?.takeIf { it.account == account }?.withKnownChapter(known) ?: known
    val chapter = progress?.chapterTitle?.takeIf(String::isNotBlank)
        ?: progress?.chapterIndex?.takeIf { it >= 0 }?.let { "第 ${it + 1} 章" }
    val read = source.cloudReading?.takeIf { it.account == account }?.lastReadAt ?: progress?.lastReadAt
    return HistoryRecord(book, progress?.chapterId, chapter, read)
}

@Composable internal fun CloudHistoryList(
    scroll: LazyListState, calendar: HistoryCalendar, records: List<HistoryRecord>, page: Int, pages: Int,
    onPage: (Int) -> Unit, onRefresh: () -> Unit, row: @Composable (HistoryRecord, HistoryTimes, Boolean) -> Unit,
) {
    HistoryList(scroll) {
        item(key = "cloud-toolbar") { CloudHistoryToolbar(page, pages, onRefresh) }
        if (records.isEmpty()) item { EmptyState("暂无云端阅读历史", icon = Icons.Outlined.CloudQueue) }
        itemsIndexed(records, key = { _, record -> record.book.ref.key }, contentType = { _, _ -> "book" }) { index, record ->
            val times = calendar.times(record.readSeconds, record.book.updateAt, records.getOrNull(index - 1)?.readSeconds, index == 0)
            row(record, times, index == 0)
        }
        if (pages > 1) item(key = "cloud-pagination") { PageControls(page, pages, onPage) }
    }
}
