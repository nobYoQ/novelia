@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.shelf

import cc.novelia.app.ui.components.base.AppTextButton
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import cc.novelia.app.data.catalog.providers
import cc.novelia.app.data.auth.SessionChangedException
import cc.novelia.app.data.library.removeCloudFavorites
import cc.novelia.app.data.library.withCloudFavoritesAddedLocally
import cc.novelia.app.data.library.withCloudFavoritesAddedByCloudFolders
import cc.novelia.app.data.library.withCloudReadingMetadata
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.CLOUD_DEFAULT_FOLDER_ID
import cc.novelia.app.data.model.CloudFolders
import cc.novelia.app.data.model.CloudShelfLocation
import cc.novelia.app.data.model.restoredCloudShelfLocation
import cc.novelia.app.data.model.Folder
import cc.novelia.app.data.model.cloudFavoriteFolderOrder
import cc.novelia.app.data.model.cloudShelfSort
import cc.novelia.app.data.model.CloudShelfFilter
import cc.novelia.app.data.model.changeShelfFilter
import cc.novelia.app.data.model.withCommonShelfFilters
import cc.novelia.app.data.model.orderedLocalFavoriteFolders
import cc.novelia.app.data.model.withCloudFavoriteFolderOrder
import cc.novelia.app.data.model.withCloudShelfSort
import cc.novelia.app.data.network.ALL_CLOUD_FAVORITES
import cc.novelia.app.data.network.CloudWebFilter
import cc.novelia.app.data.network.cloudFavorites
import cc.novelia.app.data.network.allCloudFavorites
import cc.novelia.app.data.network.cloudFolderChoices
import cc.novelia.app.data.network.resolveCloudFavoriteFolders
import cc.novelia.app.data.sync.pendingFavoriteAction
import cc.novelia.app.ui.components.base.AsyncContent
import cc.novelia.app.ui.components.base.CachedAsyncContent
import cc.novelia.app.ui.components.base.rememberCachedListState
import cc.novelia.app.ui.components.book.rememberCloudBookMetadata
import cc.novelia.app.ui.components.base.ConfirmDialog
import cc.novelia.app.ui.components.base.EmptyState
import cc.novelia.app.ui.components.base.TextPrompt
import cc.novelia.app.ui.components.base.friendlyMessage
import cc.novelia.app.ui.feedback.Sticker
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion

/** 无缓存时原列表会先被加载页替换。等实际结果到达再滑入，刷新同一页不重播。 */
@Composable private fun cloudFolderArrival(
    lastShown: MutableState<String?>, folderId: String, choices: List<Folder>, active: Boolean,
): Modifier {
    val direction = remember(lastShown, folderId) {
        lastShown.value?.let { shelfFolderDirection(it, folderId, choices.map(Folder::id)) } ?: 0
    }
    SideEffect { lastShown.value = folderId }
    val progress = remember(lastShown, folderId) { Animatable(if(active && direction != 0) 0f else 1f) }
    val enabled = active && !appReducedMotion()
    LaunchedEffect(progress, enabled) {
        if(!enabled) progress.snapTo(1f)
        else if(progress.value < 1f) progress.animateTo(1f, tween(AppMotion.Panel, easing = LinearOutSlowInEasing))
    }
    val sign = if(LocalLayoutDirection.current == LayoutDirection.Rtl) -direction else direction
    return if(!enabled || direction == 0) Modifier else Modifier.graphicsLayer {
        alpha = progress.value
        translationX = sign * size.width * .23f * (1f - progress.value)
    }
}

@Composable fun CloudShelf(c: AppController, onOpenBook: (BookRef) -> Unit = c::book, selectedBookKey: String? = null, active: Boolean = true,
    observeInvalidation: Boolean = true, onSelectionStateChanged: (Boolean, Boolean) -> Unit = { _, _ -> }) {
    val profile by c.session.profile.collectAsStateWithLifecycle()
    if (profile == null) {
        EmptyState("连接你的云端书架", "登录原站账号，访问网络小说和文库收藏。", Icons.Outlined.CloudQueue, "登录", { c.go("login") })
        return
    }
    key(profile!!.username) { CloudShelfAccount(c, profile!!.username, onOpenBook, selectedBookKey, active, observeInvalidation, onSelectionStateChanged) }
}

@Composable private fun CloudShelfAccount(c: AppController, account: String, onOpenBook: (BookRef) -> Unit, selectedBookKey: String?, active: Boolean,
    observeInvalidation: Boolean, onSelectionStateChanged: (Boolean, Boolean) -> Unit) {
    val local by c.store.state.collectAsStateWithLifecycle()
    val cacheGeneration by c.store.cacheGeneration.collectAsStateWithLifecycle()
    val binding = c.session.capture()
    var kind by rememberSaveable { mutableIntStateOf(local.restoredCloudShelfLocation(account).kind) }
    var folderId by rememberSaveable { mutableStateOf(local.restoredCloudShelfLocation(account).folderId) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var version by rememberSaveable { mutableIntStateOf(0) }
    var create by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<Folder?>(null) }
    var deleting by remember { mutableStateOf<Folder?>(null) }
    val sort = local.cloudShelfSort(account)
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf(providers.keys.joinToString(",")) }
    var type by rememberSaveable { mutableIntStateOf(0) }
    var level by rememberSaveable { mutableIntStateOf(0) }
    var translate by rememberSaveable { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(mapOf<String, BookCard>()) }
    var bulkBusy by remember { mutableStateOf(false) }
    var bulkProgress by remember { mutableIntStateOf(0) }
    var bulkLocal by remember { mutableStateOf<List<BookCard>?>(null) }
    var bulkImport by remember { mutableStateOf<Boolean?>(null) }
    var importProgress by remember { mutableStateOf<String?>(null) }
    var bulkRemoval by remember { mutableStateOf<String?>(null) }
    SideEffect { onSelectionStateChanged(active && managing, bulkBusy) }
    DisposableEffect(onSelectionStateChanged) { onDispose { onSelectionStateChanged(false, false) } }
    BackHandler(active && managing) { if(!bulkBusy) { managing = false; selection = emptyMap() } }
    LaunchedEffect(active) {
        if(!active) { managing = false; selection = emptyMap(); expanded = false; bulkLocal = null; bulkImport = null; bulkRemoval = null }
    }
    // 行内重试或后台重试可能独立于本页菜单回调完成；
    // 成功后刷新远端结果，由 AsyncContent 保留当前视口。
    val refreshKey = version
    val foldersKey = listOf(binding, cacheGeneration)
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { expanded = false }
    val focus = LocalFocusManager.current
    val path = if (kind == 0) "user/favored-web" else "user/favored-wenku"
    val filter = CloudWebFilter(submitted, source, type, level, translate)
    val lastFolder = remember(binding, cacheGeneration, kind) { mutableStateOf<String?>(null) }
    var removedKeys by remember(binding, cacheGeneration, kind, folderId, page, sort, filter) { mutableStateOf(emptySet<String>()) }
    fun submit() { if(!bulkBusy) { submitted = query.trim(); page = 0; focus.clearFocus() } }
    fun importBooks(folder: String?, selected: List<BookCard>? = null, wenku: Boolean = false) {
        val importBinding = c.session.capture()
        val kindLabel = if(wenku) "文库小说" else "网络小说"
        bulkLocal = null; bulkImport = null; bulkBusy = true; expanded = false
        importProgress = if(selected == null) "正在读取全部云端$kindLabel…" else "正在加入本地书架…"
        c.action {
            try {
                if(importBinding.account != account) throw SessionChangedException()
                val books = selected?.distinctBy { it.ref } ?: c.api.allCloudFavorites(wenku,
                    validate = { c.session.ensureCurrent(importBinding) }) {
                    importProgress = "正在读取$kindLabel · 第 ${it.pagesRead} / ${it.pageCount} 页，已读取 ${it.booksRead} 本…"
                }
                val grouped = if(folder == null && books.isNotEmpty()) {
                    importProgress = "正在确认云端收藏夹…"
                    c.api.resolveCloudFavoriteFolders(books, validate = { c.session.ensureCurrent(importBinding) }) {
                        importProgress = "正在确认云端收藏夹 · 已确认 $it / ${books.size} 本…"
                    }
                } else null
                c.session.ensureCurrent(importBinding)
                val existing = c.store.state.value.books.map { it.book.ref }.toSet()
                val added = books.count { it.ref !in existing }
                if(books.isNotEmpty()) c.store.update {
                    c.session.ensureCurrent(importBinding)
                    if(grouped != null) it.withCloudFavoritesAddedByCloudFolders(grouped.books, grouped.folders)
                    else it.withCloudFavoritesAddedLocally(books, requireNotNull(folder))
                }
                managing = false; selection = emptyMap()
                val summary = when {
                    books.isEmpty() -> "云端暂无${kindLabel}收藏"
                    grouped != null -> "已按云端收藏夹归类 ${books.size} 本，新增 $added 本"
                    else -> "已加入 $added 本到「$folder」" + if(added < books.size) "，${books.size - added} 本已在本地" else ""
                }
                if(added > 0) c.celebrate(summary, Sticker.Celebrate) else c.message(summary)
            } finally { bulkBusy = false; importProgress = null }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val filterHeight = maxHeight * .9f
        // 已有收藏夹时静默更新辅助数据，仅书籍列表显示刷新提示，避免上下两条加载条。
        CachedAsyncContent(c.uiResults.folders, foldersKey, load = { c.api.get<CloudFolders>("user/favored") }, refreshKey = refreshKey,
            observeInvalidation = observeInvalidation && !bulkBusy, validate = { c.session.ensureCurrent(binding) }, showRefreshIndicator = false) { folders, _ ->
            val realFolders = if (kind == 0) folders.favoredWeb else folders.favoredWenku
            val folderOrder = local.cloudFavoriteFolderOrder(account, kind == 1)
            val choices = remember(realFolders, folderOrder) {
                cloudFolderChoices(folderOrder.ordered(realFolders, CLOUD_DEFAULT_FOLDER_ID))
            }
            val current = CloudShelfLocation(kind, folderId).resolveFolder(choices)
            val currentFilter = CloudShelfFilter(account, kind, current?.id?.takeUnless {
                it == ALL_CLOUD_FAVORITES || choices.size == 1
            }, sort, filter).normalized()
            val savedFilters = remember(local.savedShelfFilters, local.cloudFiltersInitialized, account) {
                local.withCommonShelfFilters(account).savedShelfFilters
            }
            val presets = ShelfPresets(savedFilters, currentFilter, CloudShelfFilter(account, kind, sort = sort),
                folderName = { spec ->
                    val available = if((spec as CloudShelfFilter).kind == 0) folders.favoredWeb else folders.favoredWenku
                    available.firstOrNull { it.id == spec.folderId }?.title
                },
                select = {
                    val spec = it as CloudShelfFilter
                    if(spec.sort != sort) c.store.update { state -> state.withCloudShelfSort(account, spec.sort) }
                    kind = spec.kind
                    folderId = spec.folderId.orEmpty()
                    query = spec.web.query
                    submitted = spec.web.query
                    source = spec.web.source
                    type = spec.web.type
                    level = spec.web.level
                    translate = spec.web.translate
                    page = 0
                },
                change = { before, after, first -> c.store.update { it.withCommonShelfFilters(account).changeShelfFilter(before, after, first) } },
                folders = { if((it as CloudShelfFilter).kind == 0) folders.favoredWeb else folders.favoredWenku })
            // 分页器会预组合邻页，只有实际打开云端书架时才保存选择。
            LaunchedEffect(active, kind, current?.id, local.rememberLastShelfFolder) {
                if(active && current != null) {
                    folderId = current.id
                    c.store.update { if(it.rememberLastShelfFolder) it.copy(lastShelfLocation = it.lastShelfLocation.copy(
                        cloud = it.lastShelfLocation.cloud + (account to CloudShelfLocation(kind, current.id)))) else it }
                }
            }
            LaunchedEffect(kind, current?.id, sort, filter) {
                managing = false; selection = emptyMap(); bulkLocal = null; bulkImport = null; bulkRemoval = null
            }
            val editable = current?.takeUnless { it.id == ALL_CLOUD_FAVORITES }
            val requestKey = listOf(binding, cacheGeneration, kind, current?.id, page, sort, if(kind == 0) filter else null)
            val sortViewport = remember(binding, cacheGeneration, kind, current?.id, page, filter,
                local.cloudShelfGrid, local.shelfGridDensity, maxWidth, active) { CloudSortViewport() }
            val cachedPage = c.uiResults.cloudPages.snapshot(requestKey)?.value
            // 无缓存的筛选会先显示加载页。只在提交条件发生变化后让异步结果淡入。
            var shownFilter by remember(binding, cacheGeneration, kind, current?.id) { mutableStateOf<CloudWebFilter?>(null) }
            val revealFilter = remember(requestKey) { active && kind == 0 && shownFilter != null && shownFilter != filter }
            var pageCount by remember(requestKey) { mutableStateOf(cachedPage?.items?.size) }
            var controlsHeight by remember { mutableIntStateOf(0) }
            val (toolsExpanded, toggleTools) = rememberShelfControls(maxHeight, local.shelfControlsExpanded) { open ->
                c.store.update { it.copy(shelfControlsExpanded = open) }
            }
            val showControlsToggle = !managing && !bulkBusy
            Column(Modifier.fillMaxSize()) {
                CompactCloudControls(choices, current, { folderId = it; page = 0 }, sort, { value ->
                    page = 0
                    c.action {
                        c.session.ensureCurrent(binding)
                        c.store.updateAndFlush { it.withCloudShelfSort(account, value) }
                    }
                }, kind, filter,
                    onApply = { nextKind, next ->
                        if(kind != nextKind) { kind = nextKind; folderId = ""; query = ""; submitted = "" }
                        source = next.source; type = next.type; level = next.level; translate = next.translate; page = 0
                    }, query = query, onQuery = { query = it }, onSubmit = ::submit,
                    onClearQuery = { query = ""; submitted = ""; page = 0 }, expanded = expanded, onExpanded = { expanded = it },
                    countLabel = pageCount?.let { "本页 $it 本" } ?: "加载中", maxHeight = filterHeight, active = active,
                    visible = !managing, modifier = Modifier.onSizeChanged { controlsHeight = it.height },
                    grid = local.cloudShelfGrid, onToggleLayout = { c.store.update { it.copy(cloudShelfGrid = !it.cloudShelfGrid) } },
                    folderOrder = folderOrder, collapsed = !toolsExpanded, presets = presets, sortPopup = sortViewport.popup, onOrderFolders = { order ->
                        val isWenku = kind == 1
                        c.action {
                            c.session.ensureCurrent(binding)
                            c.store.update { it.withCloudFavoriteFolderOrder(account, isWenku, order) }
                        }
                    }, footer = {
                        if(showControlsToggle) {
                            val hasActiveFilters = (choices.size > 1 && current?.id != ALL_CLOUD_FAVORITES) ||
                                kind == 1 || filter != CloudWebFilter()
                            ShelfControlsToggle(toolsExpanded, hasActiveFilters, enabled = active, onToggle = toggleTools)
                        }
                    }) { close ->
                    DropdownMenuItem({ Text("新建收藏夹") }, { close(); create = true }, leadingIcon = { Icon(Icons.Outlined.Add, null) })
                    if(editable != null) {
                        DropdownMenuItem({ Text("重命名收藏夹") }, { close(); rename = editable })
                        if(editable.id != "default") DropdownMenuItem({ Text("删除收藏夹") }, { close(); deleting = editable })
                    }
                    DropdownMenuItem({ Text("刷新收藏夹") }, { close(); version++ }, leadingIcon = { Icon(Icons.Outlined.Refresh, null) })
                }
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    val listState = if(current != null) rememberCachedListState(c.uiResults.cloudPages, requestKey) else null
                    val gridState = if(current != null) rememberCachedListState(c.uiResults.cloudPages, requestKey, "grid") else null
                    if(current == null || listState == null || gridState == null)
                        EmptyState("创建第一个云端收藏夹", "收藏夹与原站同步。", action = "新建收藏夹", onAction = { create = true })
                    else {
                        CachedAsyncContent(c.uiResults.cloudPages, requestKey, refreshKey = refreshKey, modifier = Modifier.fillMaxSize(), load = {
                            c.api.cloudFavorites(kind == 1, current.id, page, sort, filter)
                        }, observeInvalidation = observeInvalidation && !bulkBusy, validate = { c.session.ensureCurrent(binding) },
                            revealContent = revealFilter, onLoaded = { pageCount = it.items.size }) { result, retry ->
                            SideEffect { shownFilter = filter }
                            LaunchedEffect(result.items, account) {
                                if(c.session.profile.value?.username != account) return@LaunchedEffect
                                c.store.update { it.withCloudReadingMetadata(result.items, account) }
                            }
                            val arrival = cloudFolderArrival(lastFolder, current.id, choices, active)
                            CloudShelfBooks(result.items, local, account, listState, page, result.pageNumber, { page = it },
                                managing, { managing = it; if(it) { expanded = false; focus.clearFocus() } }, selection, { selection = it },
                                bulkBusy, bulkProgress, active, controlsHeight, selectedBookKey,
                                onOpenBook = { expanded = false; onOpenBook(it) }, onLocal = { bulkLocal = selection.values.toList() },
                                onRemove = { bulkRemoval = current.id }, onRetry = retry,
                                onReadBook = { ref, chapter -> c.read(ref, chapter) },
                                grid = local.cloudShelfGrid, gridState = gridState,
                                arrival = arrival, motionGroup = listOf(binding, cacheGeneration, kind, current.id, sort),
                                sort = sort, sortViewport = sortViewport,
                                removedKeys = removedKeys,
                                onImportAll = { bulkImport = it }, progressLabel = importProgress,
                                metadata = { rememberCloudBookMetadata(c, it, account, refreshKey) }, actions = { displayed, canAct ->
                                    val book = displayed
                                    val cancelling = pendingFavoriteAction(local.pending, account, book.ref)?.method == "DELETE"
                                    if(cancelling) AppTextButton(onClick = { if(canAct()) c.action {
                                        val restoreFolder = book.favored?.takeIf { it != ALL_CLOUD_FAVORITES && it.isNotBlank() }
                                            ?: current.id.takeUnless { it == ALL_CLOUD_FAVORITES }
                                        val folder = realFolders.firstOrNull { it.id == restoreFolder }
                                        if(folder != null) { c.addCloudFavorite(displayed, folder, binding); version++ }
                                        else { c.pendingFavoriteCloud = true; c.pendingFavorite = book }
                                    } }) { Text("撤销") }
                                })
                        }
                    }
                }
            }
        }
    }
    bulkLocal?.let { books -> CloudFavoriteLocalSheet(local.orderedLocalFavoriteFolders(), books.size, { bulkLocal = null },
        onCloudFolders = { importBooks(null, books) }) { folder ->
        importBooks(folder, books)
    } }
    bulkImport?.let { wenku -> CloudFavoriteImportSheet(local.orderedLocalFavoriteFolders(), wenku, { bulkImport = null },
        onCloudFolders = { importBooks(null, wenku = wenku) }) { folder ->
        importBooks(folder, wenku = wenku)
    } }
    bulkRemoval?.let { selectedFolder ->
        CloudSelectionDialog(selection, onUnselect = { selection = selection - it }, onDismiss = { bulkRemoval = null }) {
            val books = selection.values.toList()
            bulkRemoval = null
            val binding = c.session.capture()
            // 一批完成后统一刷新，避免每本成功都触发列表与元数据请求。
            bulkBusy = true; bulkProgress = 0; expanded = false
            c.action {
                try {
                    if(binding.account != account) throw SessionChangedException()
                    val result = removeCloudFavorites(books, selectedFolder, { c.session.ensureCurrent(binding) },
                        remove = { c.cloudMutation("DELETE", it, notifyQueued = false) }, onProgress = { bulkProgress = it })
                    selection = selection.filterKeys { it in result.failed }
                    managing = result.failed.isNotEmpty()
                    if(result.removed.isNotEmpty()) {
                        // 离线排队和失败的书仍在云端，不能当成已移出。
                        removedKeys = result.removed
                        page = 0
                        version++
                    }
                    if(result.queued.isNotEmpty() || result.failed.isNotEmpty()) c.message(buildList {
                        if(result.removed.isNotEmpty()) add("已取消 ${result.removed.size} 本")
                        if(result.queued.isNotEmpty()) add("${result.queued.size} 本待同步")
                        if(result.failed.isNotEmpty()) add("${result.failed.size} 本失败，已保留选择：${result.failed.values.first().friendlyMessage()}")
                    }.joinToString("；"))
                } finally { bulkBusy = false }
            }
        }
    }
    if (create) TextPrompt("新建云端收藏夹", "名称", onDismiss = { create = false }) { title -> c.action { c.api.post(path, mapOf("title" to title)); version++ } }
    rename?.let { folder -> TextPrompt("重命名收藏夹", "名称", folder.title, { rename = null }) { title -> c.action { c.api.put("$path/${folder.id}", mapOf("title" to title)); version++ } } }
    deleting?.let { folder -> ConfirmDialog("删除「${folder.title}」？", "移除该云端收藏夹，小说内容不受影响。", { deleting = null }, confirmLabel = "删除收藏夹") {
        c.action { c.api.request("DELETE", "$path/${folder.id}"); folderId = ""; page = 0; version++ }
    } }
}
