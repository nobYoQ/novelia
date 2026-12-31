@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.shelf

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.book.BookRow
import cc.novelia.app.ui.components.book.bookOpenAction
import cc.novelia.app.ui.components.book.bookRowStatus
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion

/** 列表只负责选择交互；云端请求和待同步操作仍由账户层管理。 */
@Composable internal fun CloudShelfBooks(
    books: List<BookCard>, local: LibraryState, account: String, listState: LazyListState,
    page: Int, pageCount: Int, onPage: (Int) -> Unit,
    managing: Boolean, onManaging: (Boolean) -> Unit, selection: Map<String, BookCard>, onSelection: (Map<String, BookCard>) -> Unit,
    busy: Boolean, progress: Int, active: Boolean, controlsHeight: Int, selectedBookKey: String?,
    onOpenBook: (BookRef) -> Unit, onLocal: () -> Unit, onRemove: () -> Unit, onRetry: () -> Unit,
    /** 列表视图里点卡片非封面区域可直接续读。网格视图中点封面或书名都打开详情。 */
    onReadBook: ((BookRef, String) -> Unit)? = null,
    grid: Boolean = false,
    gridState: LazyListState? = null,
    metadata: @Composable (BookCard) -> BookCard = { it }, actions: @Composable (BookCard, () -> Boolean) -> Unit = { _, _ -> },
    onImportAll: ((Boolean) -> Unit)? = null, progressLabel: String? = null,
    removedKeys: Set<String> = emptySet(),
    arrival: Modifier = Modifier,
    motionGroup: Any? = null,
    sort: String? = null, sortViewport: CloudSortViewport? = null,
) {
    var reviewing by remember(managing, active) { mutableStateOf(false) }
    if(managing && active && reviewing) CloudSelectionDialog(selection, onUnselect = { onSelection(selection - it) },
        onDismiss = { reviewing = false })
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val keys = remember(books) { books.map { it.ref.key } }
    val savedByRef = remember(local.books) { local.books.associateBy { it.book.ref } }
    val columns = shelfGridColumns(maxWidth, local.shelfGridDensity)
    val compactGridCards = compactShelfGridCards(maxWidth, columns)
    val layout = rememberShelfLayoutState(grid, keys, columns, listState = listState, restoredGridState = gridState)
    val reducedMotion = appReducedMotion()
    val bookMotion = key(account, page, motionGroup) {
        rememberShelfBookMotion(books, keys, layout.current(grid), grid, columns, active, removedKeys = removedKeys,
            sort = sort, cloudViewport = sortViewport)
    }
    val shown = bookMotion.items
    val gridRows = remember(shown, columns) { shown.chunked(columns) }
    val gridHit = rememberShelfGridHitTest(layout.grid, remember(bookMotion.keys, columns) { bookMotion.keys.chunked(columns) }, columns)
    val canSelect = active && !busy && !bookMotion.exiting
    val dragSelection = rememberShelfDragSelection(layout.current(grid), keys, selection.keys, managing, canSelect,
        onBegin = { onManaging(true) }, onSelection = { chosen ->
            // 另一页的选择不能因本页开始拖选而丢失。
            onSelection((selection + books.associateBy { it.ref.key }).filterKeys { it in chosen })
        }, hitTest = if(grid) gridHit else null)
    fun toggle(book: BookCard) {
        if(!busy && !dragSelection.dragging) onSelection(if(book.ref.key in selection) selection - book.ref.key else selection + (book.ref.key to book))
    }
    Column(Modifier.fillMaxSize()) {
        if(managing) {
            val allSelected = keys.isNotEmpty() && selection.keys.containsAll(keys)
            ShelfSelectionHeader(selection.size, !busy, if(dragSelection.dragging) with(density) { controlsHeight.toDp() } else 48.dp,
                onSelectAll = { onSelection(if(allSelected) selection - keys.toSet() else selection + books.associateBy { it.ref.key }) },
                onFinish = { onManaging(false); onSelection(emptyMap()) }, tagPrefix = "cloud", selectAllLabel = if(allSelected) "取消本页全选" else "全选本页",
                onReview = { reviewing = true })
        }
        ShelfLayoutTransition(grid, Modifier.weight(1f), active = active && !managing) { showGrid ->
        AppLazyColumn(state = layout.current(showGrid), modifier = Modifier.fillMaxSize().then(arrival).then(bookMotion.viewport),
            verticalArrangement = Arrangement.spacedBy(if(showGrid) 14.dp else 0.dp),
            contentPadding = PaddingValues(top = if(showGrid) 8.dp else 0.dp, bottom = 12.dp),
            listModifier = Modifier.testTag(if(showGrid) "cloud-books-grid" else "cloud-books")
                .shelfDragSelection(dragSelection, canSelect && showGrid == grid)) {
            if(shown.isEmpty()) item {
                EmptyState("没有匹配的收藏", "可调整筛选、切换收藏夹，或在书籍详情中添加云端收藏。", action = "重新加载", onAction = onRetry)
            }
            if(showGrid) items(gridRows, key = { it.first().ref.key }, contentType = { "cover-row" }) { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEachIndexed { column, book -> key(book.ref.key) {
                        val displayed = metadata(book)
                        val openDetails = bookOpenAction(displayed) { onOpenBook(book.ref) }
                        val open = { if(!dragSelection.dragging && !busy) { if(managing) toggle(displayed) else openDetails() } }
                        ShelfCoverCard(displayed, bookRowStatus(displayed, savedByRef[book.ref],
                            local.positions[book.ref.key], local.bookUpdates[book.ref.key], account, preferCloud = true), open,
                            Modifier.weight(1f).then(bookMotion.item(book.ref.key, row.first().ref.key, column))
                                .testTag("cloud-book-${book.ref.key}").semantics {
                                selected = if(managing) book.ref.key in selection else book.ref.key == selectedBookKey
                                onClick(if(managing) "切换选择" else "打开书籍") { open(); true }
                                if(canSelect) onLongClick("选择${book.title}") { dragSelection.selectOne(book.ref.key); true }
                            }, selecting = managing, selected = if(managing) book.ref.key in selection else book.ref.key == selectedBookKey, enabled = !busy,
                            compact = compactGridCards, style = local.shelfGridStyle, footer = if(!managing) ({ actions(displayed) { !dragSelection.dragging && !busy } }) else null)
                    } }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            } else items(shown, key = { it.ref.key }, contentType = { "book" }) { book ->
                val displayed = metadata(book)
                val chosen = if(managing) book.ref.key in selection else book.ref.key == selectedBookKey
                val motion = shelfSelectionMotion(managing && chosen)
                val openDetails = bookOpenAction(displayed) { onOpenBook(book.ref) }
                val open = { if(!dragSelection.dragging && !busy) { if(managing) toggle(displayed) else openDetails() } }
                val position = local.positions[book.ref.key]
                val onRead: (() -> Unit)? = if(local.shelfTapToRead && !managing && position != null && onReadBook != null) ({
                    if(!dragSelection.dragging && !busy) onReadBook(book.ref, position.chapterId)
                }) else null
                val placement = if(reducedMotion || bookMotion.sorting || dragSelection.dragging) Modifier else
                    Modifier.animateItem(fadeInSpec = null, placementSpec = tween(AppMotion.Standard), fadeOutSpec = null)
                BookRow(displayed, open,
                    placement.then(bookMotion.item(book.ref.key)).testTag("cloud-book-${book.ref.key}").semantics {
                        selected = chosen
                        onClick(if(managing) "切换选择" else if(onRead != null) "继续阅读" else "打开书籍") { (onRead ?: open)(); true }
                        if(canSelect) onLongClick("选择${book.title}") { dragSelection.selectOne(book.ref.key); true }
                    }.then(if(chosen) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier),
                    status = bookRowStatus(displayed, savedByRef[book.ref], local.positions[book.ref.key], local.bookUpdates[book.ref.key], account, preferCloud = true),
                    compactMetadata = true, coverModifier = motion.cover,
                    onRead = onRead,
                    trailing = {
                        if(managing) motion.Checkbox({ toggle(displayed) }, enabled = !busy,
                            modifier = Modifier.semantics { contentDescription = "选择${book.title}" })
                        else actions(displayed) { !dragSelection.dragging && !busy }
                    })
            }
            item { PageControls(page, pageCount) { if(!busy && !dragSelection.dragging) onPage(it) } }
        }
        }
        if(managing) CloudSelectionActions(selection.size, busy, progress, onLocal, onRemove, { onSelection(emptyMap()) }, onImportAll, progressLabel)
    }
    }
}

@Composable internal fun CloudSelectionActions(count: Int, busy: Boolean, progress: Int, onLocal: () -> Unit, onRemove: () -> Unit, onClear: () -> Unit,
    onImportAll: ((Boolean) -> Unit)? = null, progressLabel: String? = null) {
    var more by remember { mutableStateOf(false) }
    LaunchedEffect(busy) { if(busy) more = false }
    val enabled = count > 0 && !busy
    if(busy) Text(progressLabel ?: "正在处理 $progress / $count 本…", Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    ShelfSelectionBar("cloud") {
        ShelfActionButton("加入本地", "加入本地收藏", Icons.Outlined.LibraryAdd, "cloud-selection-local", enabled, onLocal)
        ShelfActionButton("清空选择", "清空选择", Icons.Outlined.Deselect, "cloud-selection-clear", enabled, onClear)
        ShelfActionButton("取消收藏", "取消云端收藏", Icons.Outlined.BookmarkRemove, "cloud-selection-remove", enabled, onRemove)
        if(onImportAll != null) ShelfActionButton("更多", "更多操作", Icons.Outlined.MoreHoriz, "cloud-selection-more", !busy) { more = true }
    }
    if(more && onImportAll != null) AppSheet(onDismissRequest = { more = false }) {
        AppScrollColumn(contentModifier = Modifier.padding(bottom = 28.dp).testTag("cloud-selection-menu")) {
            Text("更多操作", Modifier.padding(20.dp), style = MaterialTheme.typography.titleLarge)
            Box(Modifier.testTag("cloud-import-all-web")) {
                MenuRow("导入全部网络小说", Icons.Outlined.LibraryAdd,
                    { more = false; onImportAll(false) })
            }
            Box(Modifier.testTag("cloud-import-all-wenku")) {
                MenuRow("导入全部文库小说", Icons.Outlined.LibraryAdd,
                    { more = false; onImportAll(true) })
            }
        }
    }
}
