@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.discover

import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.AppFilledTonalButton
import cc.novelia.app.ui.components.base.AppIconButton
import androidx.compose.animation.core.tween
import cc.novelia.app.ui.components.base.AppActionChip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.catalog.BookLinks
import cc.novelia.app.data.community.ForumLinks
import cc.novelia.app.data.catalog.SearchExpression
import cc.novelia.app.data.catalog.SavedSearchPreset
import cc.novelia.app.data.catalog.NovelLocalFilter
import cc.novelia.app.data.catalog.withMigratedSearchPresets
import cc.novelia.app.data.catalog.withSavedSearchPage
import cc.novelia.app.data.catalog.providers
import cc.novelia.app.data.model.Page
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.WebOutline
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.data.model.WenkuOutline
import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.ui.components.base.AppScrollColumn
import cc.novelia.app.ui.components.base.AppSheet
import cc.novelia.app.ui.components.base.AsyncContent
import cc.novelia.app.ui.components.base.CachedAsyncContent
import cc.novelia.app.ui.components.base.rememberCachedListState
import cc.novelia.app.ui.components.base.NovelLocalFilterSaver
import cc.novelia.app.ui.components.base.QuickFilter
import cc.novelia.app.ui.components.base.EmptyState
import cc.novelia.app.ui.components.base.MenuRow
import cc.novelia.app.ui.components.base.PageControls
import cc.novelia.app.ui.components.base.SectionTitle
import cc.novelia.app.ui.components.base.appHorizontalScroll
import cc.novelia.app.ui.feedback.Sticker
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

@Composable fun DiscoverScreen(c: AppController, initialQuery: String, initialCategory: Int? = null,
    focusSearch: Boolean = false, onSearchFocused: () -> Unit = {}) {
    val queryField = key(initialQuery) { rememberTextFieldState(initialQuery) }
    var submitted by rememberSaveable(initialQuery) { mutableStateOf(initialQuery) }
    var searchEditing by rememberSaveable(initialQuery) { mutableStateOf(false) }
    LaunchedEffect(focusSearch) {
        if (focusSearch) {
            searchEditing = true
            onSearchFocused()
        }
    }
    val pager = rememberPagerState(initialPage = initialCategory?.takeIf { it in 0..2 }
        ?: if(initialQuery.isNotBlank()) 1 else 0) { 3 }
    val category = pager.currentPage
    var pageNumbers by rememberSaveable { mutableStateOf(listOf(0, 0, 0)) }
    var activePresetIds by rememberSaveable { mutableStateOf(listOf("", "", "")) }
    var searchRevision by rememberSaveable { mutableIntStateOf(0) }
    var filterSection by rememberSaveable { mutableIntStateOf(0) }
    var assistantOpen by rememberSaveable { mutableStateOf(false) }
    var searchListOpen by rememberSaveable { mutableStateOf("") }
    var presetToSave by remember { mutableStateOf<SavedSearchPreset?>(null) }
    val assistantState = rememberSaveableStateHolder()
    var source by rememberSaveable { mutableStateOf("") }; var type by rememberSaveable { mutableIntStateOf(0) }; var translate by rememberSaveable { mutableIntStateOf(0) }; var sort by rememberSaveable { mutableIntStateOf(0) }
    var webLevel by rememberSaveable { mutableIntStateOf(0) }; var wenkuLevel by rememberSaveable { mutableIntStateOf(0) }
    var localFilter by rememberSaveable(stateSaver = NovelLocalFilterSaver) { mutableStateOf(NovelLocalFilter()) }
    val reducedMotion = appReducedMotion()
    val selectCategory = rememberDiscoverNavigation(pager) { searchEditing = false }
    fun setPage(section: Int, value: Int) { pageNumbers = pageNumbers.mapIndexed { index, page -> if(index == section) value else page } }
    fun setActivePreset(section: Int, id: String) { activePresetIds = activePresetIds.mapIndexed { index, current -> if(index == section) id else current } }
    fun resetPage(section: Int) { setPage(section, 0); setActivePreset(section, "") }
    fun resetPages() { pageNumbers = listOf(0, 0, 0); activePresetIds = listOf("", "", "") }
    val local by c.store.state.collectAsStateWithLifecycle(); val profile by c.session.profile.collectAsStateWithLifecycle()
    val visibility = rememberBookVisibility(local, profile?.username)
    val binding = c.session.capture()
    val cacheGeneration by c.store.cacheGeneration.collectAsStateWithLifecycle()
    val keywords by c.app.keywords.state.collectAsStateWithLifecycle()
    val keywordIndex by c.app.keywords.displayIndex.collectAsStateWithLifecycle()
    val keywordLabels = keywordIndex.labels
    val keywordPersistenceError by c.app.keywords.persistenceError.collectAsStateWithLifecycle()
    LaunchedEffect(local.savedSearches) { c.store.update { it.withMigratedSearchPresets() } }
    fun currentPreset(section: Int) = SavedSearchPreset(name = submitted.ifBlank { if(section == 2) "文库小说筛选" else "网络小说筛选" }.take(80),
        query = submitted, category = section, source = source, type = type, translate = translate, sort = sort,
        webLevel = webLevel, wenkuLevel = wenkuLevel, localFilter = localFilter).normalized()
    fun applyPreset(preset: SavedSearchPreset) {
        val state = c.store.state.value
        val value = (state.savedSearchPresets.firstOrNull { it.id == preset.id } ?: preset).normalized()
        queryField.setTextAndPlaceCursorAtEnd(value.query); submitted = value.query; selectCategory(value.category)
        searchEditing = false
        source = value.source; type = value.type; translate = value.translate; sort = value.sort
        webLevel = value.webLevel; wenkuLevel = value.wenkuLevel; resetPages(); searchRevision++
        localFilter = value.localFilter
        setPage(value.category, if(state.rememberSavedSearchPage) value.lastPage else 0)
        setActivePreset(value.category, value.id)
        c.store.rememberSearch(value.query)
        if(value.category == 1) c.app.keywords.enqueueUsed(SearchExpression.tagsIn(value.query))
    }
    fun search() {
        val query = queryField.text.toString()
        searchEditing = false
        c.store.rememberSearch(query)
        if(category != 2) c.app.keywords.enqueueUsed(SearchExpression.tagsIn(query))
        if(BookLinks.parse(query) != null) c.openLink(query) else {
            resetPages(); searchRevision++; submitted = query.trim(); if(category == 0) selectCategory(1)
        }
    }
    fun filtersFor(section: Int) = if(section == 1) DiscoverFilters(source, type, translate, sort, webLevel, localFilter)
        else DiscoverFilters(level = wenkuLevel)
    fun applyFilters(section: Int, next: DiscoverFilters) {
        if(next == filtersFor(section)) return
        if(section == 1) {
            source = next.source
            type = next.type
            translate = next.translate
            sort = next.sort
            webLevel = next.level
            localFilter = next.local
        } else wenkuLevel = next.level
        resetPage(section)
    }
    DiscoverSearchLayout(queryField, submitted, searchEditing, { searchEditing = it }, ::search,
        actions = { if(category == 2) AppIconButton(onClick = { c.requireLogin { c.go("wenku-new") } }) { Icon(Icons.Outlined.Add, "新建文库条目") }; AppIconButton(onClick = { c.go("rank") }) { Icon(Icons.Outlined.Leaderboard, "排行榜") } }) { onPageTurn ->
        DiscoverPager(pager, selectCategory) { section ->
            val page = pageNumbers[section]
            Column(Modifier.fillMaxSize()) {
                if(section == 0) {
                    val requestKey = listOf("recommend", binding, profile?.canEdit, local.blockedAuthors, cacheGeneration)
                    val recommendationScroll = rememberCachedListState(c.uiResults.recommendations, requestKey)
                    CachedAsyncContent(c.uiResults.recommendations, requestKey, load = { coroutineScope { val web = async { c.api.webList(0, sort = 1) }; val wenku = async { c.api.wenkuList(0) }; enrichAuthors(web.await().items.map { it.card() }, c, local.blockedAuthors) to enrichAuthors(wenku.await().items.map { it.card() }, c, local.blockedAuthors) } },
                        validate = { c.session.ensureCurrent(binding) }, revealContent = true, pullToRefreshEnabled = true) { (web, wenku), refresh ->
                        val visibleWeb = remember(web, visibility) { web.asSequence().filter(visibility::visible).take(8).toList() }
                        val visibleWenku = remember(wenku, visibility) { wenku.asSequence().filter(visibility::visible).take(6).toList() }
                        AppLazyColumn(state = recommendationScroll, contentPadding = PaddingValues(bottom = 20.dp), onPageTurn = onPageTurn) {
                            if(local.recentSearches.isNotEmpty()) {
                                item(key = "recent-searches", contentType = "searches") {
                                    Column(if(reducedMotion) Modifier else Modifier.animateItem(fadeInSpec = tween(AppMotion.Quick), placementSpec = tween(AppMotion.Standard), fadeOutSpec = tween(AppMotion.Exit))) {
                                        SectionTitle("最近搜索", "清空") { c.store.update { it.copy(recentSearches = emptyList()) } }
                                        Row(Modifier.appHorizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { local.recentSearches.take(8).forEach { value -> AppActionChip(onClick = { queryField.setTextAndPlaceCursorAtEnd(value); search() }, label = { Text(value.take(20)) }) } }
                                    }
                                }
                            }
                            if(local.savedSearchPresets.isNotEmpty()) item(key = "saved-searches", contentType = "searches") { SectionTitle("保存的搜索", "管理") { searchListOpen = "saved" }; Row(Modifier.appHorizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { local.savedSearchPresets.forEach { value -> AppActionChip(onClick = { applyPreset(value) }, label = { Text(value.name.take(20)) }) } } }
                            item(key = "web-heading", contentType = "heading") { SectionTitle("热门网络小说", "更多") { sort = 1; resetPage(1); selectCategory(1) } }
                            items(visibleWeb, key = { "web-${it.ref.key}" }, contentType = { "book" }) { DiscoverBookRow(it, { c.book(it.ref) }, if(reducedMotion) Modifier else Modifier.animateItem(fadeInSpec = tween(AppMotion.Quick), placementSpec = tween(AppMotion.Standard), fadeOutSpec = tween(AppMotion.Exit)), keywordLabels = keywordLabels) }
                            item(key = "wenku-heading", contentType = "heading") { SectionTitle("文库新近更新", "更多") { resetPage(2); selectCategory(2) } }
                            items(visibleWenku, key = { "wenku-${it.ref.key}" }, contentType = { "book" }) { DiscoverBookRow(it, { c.book(it.ref) }, if(reducedMotion) Modifier else Modifier.animateItem(fadeInSpec = tween(AppMotion.Quick), placementSpec = tween(AppMotion.Standard), fadeOutSpec = tween(AppMotion.Exit)), keywordLabels = keywordLabels) }
                            item(key = "refresh", contentType = "controls") { AppTextButton(onClick = refresh, Modifier.fillMaxWidth()) { Text("刷新推荐") } }
                        }
                    }
                } else {
                    val filterSummary = remember(section, source, translate, webLevel, wenkuLevel, localFilter, profile?.canEdit) {
                        buildList {
                            if(section == 1) {
                                if(source.isNotBlank()) add(source.split(',').mapNotNull { providers[it] }.joinToString("、"))
                                if(translate != 0) add(listOf("全部译文", "GPT", "Sakura")[translate])
                                if(profile?.canEdit == true && webLevel != 0) add(listOf("全部分级", "一般向", "R18")[webLevel])
                                addAll(localFilter.summaries())
                            } else if(wenkuLevel != 0) add(listOf("全部小说", "轻小说", "轻文学", "文学", "非小说", "R18男性向", "R18女性向")[wenkuLevel.coerceIn(0, if(profile?.canEdit == true) 6 else 4)])
                        }
                    }
                    val filterCount = filterSummary.size + if(section == 1) listOf(type, sort).count { it != 0 } else 0
                    DiscoverToolbar(
                        filters = if(section == 1) listOf(
                            QuickFilter("排序", listOf("更新", "点击", "相关"), sort) { sort = it; resetPage(1) },
                            QuickFilter("状态", listOf("全部状态", "连载中", "已完结", "短篇"), type) { type = it; resetPage(1) },
                        ) else emptyList(),
                        summary = filterSummary, filterCount = filterCount,
                        resultLabel = if(submitted.isBlank()) "浏览全部" else "搜索结果",
                        isSaved = local.savedSearchPresets.any { it.hasSameConditions(currentPreset(section)) },
                        onFilter = { filterSection = section }, onAssistant = if(section == 1) ({ assistantOpen = true }) else null,
                        onRecent = { searchListOpen = "recent" }, onSaved = { searchListOpen = "saved" },
                        onSave = { presetToSave = currentPreset(section) }, onReset = { applyFilters(section, DiscoverFilters()) },
                        wenkuGrid = if(section == 2) local.discoverWenkuGrid else null,
                        onToggleLayout = { c.store.update { it.copy(discoverWenkuGrid = !it.discoverWenkuGrid) } },
                    )
                    if(section == 1 && keywordPersistenceError != null) Text(keywordPersistenceError!!, Modifier.padding(horizontal = 20.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    val effectiveWebLevel = if(profile?.canEdit == true) webLevel.coerceIn(0, 2) else 1
                    val effectiveWenkuLevel = wenkuLevel.coerceIn(0, if(profile?.canEdit == true) 6 else 4)
                    // 邻页预组合也只使用自身条件，不能把当前选中分区的数据渲染到另一页。
                    val conditions = if(section == 1) listOf(source, type, translate, sort, effectiveWebLevel, localFilter)
                        else listOf(effectiveWenkuLevel)
                    val requestKey = listOf(section, page, submitted, conditions, binding, profile?.canEdit,
                        local.blockedAuthors, local.blockedBooks, local.blockedTags, cacheGeneration)
                    val resultScroll = rememberCachedListState(c.uiResults.discoverPages, requestKey)
                    if(section == 1 && localFilter.active) FilteredNovelList(c, requestKey, localFilter, local,
                        loadPage = { next, refresh -> c.filteredWebList(next, submitted, source, type, effectiveWebLevel, translate, sort, refresh) },
                        onReset = { applyFilters(section, DiscoverFilters()) }, keywordLabels = keywordLabels, onPageTurn = onPageTurn, refreshKey = searchRevision)
                    else CachedAsyncContent(c.uiResults.discoverPages, requestKey, refreshKey = searchRevision, load = {
                        if(section == 1) c.api.webList(page, submitted, source, type, effectiveWebLevel, translate, sort).let {
                            Page(it.pageNumber, enrichAuthors(it.items.map(WebOutline::card), c, local.blockedAuthors))
                        } else c.api.wenkuList(page, submitted, effectiveWenkuLevel).let {
                            Page(it.pageNumber, enrichAuthors(it.items.map(WenkuOutline::card), c, local.blockedAuthors))
                        }
                    }, validate = { c.session.ensureCurrent(binding) }, revealContent = true, pullToRefreshEnabled = true) { result, refresh ->
                        val isVisible = category == section && !pager.isScrollInProgress
                        val presetId = activePresetIds[section]
                        val presetConditions = currentPreset(section)
                        LaunchedEffect(requestKey, result.pageNumber, isVisible, presetId, local.rememberSavedSearchPage) {
                            if(isVisible) {
                                // 仅成功显示的页才写回；搜索结果变少时先回到有效末页。
                                val validPage = page.coerceIn(0, result.pageNumber.coerceAtLeast(1) - 1)
                                if(validPage != page) setPage(section, validPage)
                                else c.store.update { it.withSavedSearchPage(presetId, presetConditions, page) }
                            }
                        }
                        val books = remember(result.items, visibility) { result.items.filter(visibility::visible) }
                        val emptyContent: @Composable () -> Unit = {
                            if(result.items.isNotEmpty()) {
                                HiddenDiscoverPage(result.items.size, page + 1 < result.pageNumber,
                                    onNext = { setPage(section, page + 1) },
                                    onSettings = { c.go("settings?section=CONTENT") })
                            } else {
                                EmptyState("没有找到匹配的作品", if(filterCount > 0) "先放宽筛选条件，搜索关键词会保留。" else if(submitted.isNotBlank()) "试试较短的关键词。" else "书源暂时没有返回作品。", Icons.Outlined.SearchOff,
                                    if(filterCount > 0) "放宽筛选" else if(submitted.isNotBlank()) "浏览全部作品" else "重新加载",
                                    { if(filterCount > 0) applyFilters(section, DiscoverFilters()) else if(submitted.isNotBlank()) { queryField.setTextAndPlaceCursorAtEnd(""); submitted = ""; resetPages() } else refresh() }, sticker = Sticker.Curious)
                            }
                        }
                        if(section == 2) key(requestKey) {
                            DiscoverWenkuResults(books, local.discoverWenkuGrid, { c.book(it.ref) },
                                listScroll = resultScroll, gridScroll = rememberCachedListState(c.uiResults.discoverPages, requestKey, "grid"),
                                keywordLabels = keywordLabels, onPageTurn = onPageTurn, emptyContent = emptyContent,
                                footer = {
                                    PageControls(page, result.pageNumber) { setPage(section, it) }
                                    AppTextButton(onClick = refresh, Modifier.fillMaxWidth()) { Text("刷新结果") }
                                })
                        } else AppLazyColumn(state = resultScroll, onPageTurn = onPageTurn) {
                            if(books.isEmpty()) item { emptyContent() }
                            items(books, key = { it.ref.key }, contentType = { "book" }) {
                                DiscoverBookRow(it, { c.book(it.ref) }, if(reducedMotion) Modifier else Modifier.animateItem(
                                    fadeInSpec = tween(AppMotion.Quick), placementSpec = tween(AppMotion.Standard), fadeOutSpec = tween(AppMotion.Exit)),
                                    keywordLabels = keywordLabels)
                            }
                            item { PageControls(page, result.pageNumber) { setPage(section, it) } }
                            item { AppTextButton(onClick = refresh, Modifier.fillMaxWidth()) { Text("刷新结果") } }
                        }
                    }
                }
            }
        }
    }
    if(filterSection != 0) key(filterSection) {
        val section = filterSection
        DiscoverFilterSheet(section == 1, filtersFor(section), profile?.canEdit == true,
            onDismiss = { filterSection = 0 },
            onApply = { applyFilters(section, it); filterSection = 0 },
            onAssistant = { filterSection = 0; assistantOpen = true },
            onSyntax = { filterSection = 0; c.go("article/${ForumLinks.TUTORIAL_ID}") })
    }
    if(assistantOpen) AppSheet(onDismissRequest = { assistantOpen = false }) {
        assistantState.SaveableStateProvider("discover-assistant") {
            SearchAssistantPanel(queryField.text.toString(), keywords.entries, true, { assistantOpen = it },
                onApply = { expression -> queryField.setTextAndPlaceCursorAtEnd(expression); search() },
                onSaveTranslation = c.app.keywords::setTranslation,
                onHelp = { assistantOpen = false; c.go("article/${ForumLinks.TUTORIAL_ID}") },
                persistenceError = keywordPersistenceError, categoryNames = keywords.categories,
                libraryActions = rememberKeywordLibraryActions(c.app.keywords), sheetMode = true)
        }
    }
    if(searchListOpen.isNotEmpty()) AppSheet(onDismissRequest = { searchListOpen = "" }) {
        val recent = searchListOpen == "recent"
        val searches = local.recentSearches
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if(recent) "最近搜索" else "保存的搜索", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if(recent && searches.isNotEmpty()) AppTextButton(onClick = { c.store.update { it.copy(recentSearches = emptyList()) } }) { Text("清空") }
            AppTextButton(onClick = { searchListOpen = "" }) { Text("关闭") }
        }
        AppScrollColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp), contentModifier = Modifier.padding(bottom = 24.dp)) {
            if(if(recent) searches.isEmpty() else local.savedSearchPresets.isEmpty()) Text(if(recent) "还没有搜索记录" else "还没有保存的搜索", Modifier.padding(20.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if(recent) searches.forEach { value ->
                MenuRow(value, "点击搜索", Icons.Outlined.History, { queryField.setTextAndPlaceCursorAtEnd(value); searchListOpen = ""; search() })
            } else local.savedSearchPresets.forEach { value ->
                MenuRow(value.name, value.summary(), Icons.Outlined.Bookmark,
                    { searchListOpen = ""; applyPreset(value) },
                    trailing = { Row {
                        AppIconButton(onClick = { presetToSave = value; searchListOpen = "" }) { Icon(Icons.Outlined.Edit, "重命名搜索 ${value.name}") }
                        AppIconButton(onClick = { c.store.update { state -> state.copy(savedSearchPresets = state.savedSearchPresets.filterNot { it.id == value.id }) } }) { Icon(Icons.Outlined.Close, "删除保存的搜索 ${value.name}") }
                    } })
            }
        }
    }
    presetToSave?.let { preset -> SaveSearchPresetDialog(preset, onDismiss = { presetToSave = null }) { value ->
        c.action {
            check(c.store.recoveryIssue.value == null) { "本地资料处于恢复保护状态，暂时无法保存搜索" }
            val isNew = c.store.state.value.savedSearchPresets.none { it.id == value.id }
            c.store.update { state ->
                // 重命名期间也可能完成加载，保留最新记录的页码。
                val saved = value.copy(lastPage = state.savedSearchPresets.firstOrNull { it.id == value.id }?.lastPage ?: value.lastPage)
                state.copy(savedSearchPresets = state.savedSearchPresets.filterNot { it.id == value.id } + saved)
            }
            c.store.flush()
            if(isNew && value.hasSameConditions(currentPreset(value.category))) setActivePreset(value.category, value.id)
            presetToSave = null
            c.message("已保存搜索组合：${value.name}")
        }
    } }
}

/** 列表缺少作者或字数时，按已启用的本地条件合并补查，复用详情缓存。 */
internal suspend fun enrichAuthors(books: List<BookCard>, c: AppController, blockedAuthors: Set<String>, characters: Boolean = false,
    forceNetwork: Boolean = false): List<BookCard> {
    if(blockedAuthors.isEmpty() && !characters) return books
    val binding = c.session.capture()
    val limit = Semaphore(5)
    val enriched = coroutineScope {
        books.map { book -> async {
            val needsAuthors = blockedAuthors.isNotEmpty() && book.authors.isEmpty()
            val needsCharacters = characters && !book.ref.isWenku && !book.ref.isLocal && (book.totalCharacters == null || forceNetwork)
            if(!needsAuthors && !needsCharacters) book else limit.withPermit {
                try {
                    if(book.ref.isWenku) book.copy(authors = c.wenkuDetail(book.ref).authors)
                    else if(characters) c.filterBookMetadata(book, forceNetwork)
                    else c.webDetail(book.ref).let { detail ->
                        book.copy(authors = detail.authors.map { it.name }, totalCharacters = detail.totalCharacters?.takeIf { it >= 0 } ?: book.totalCharacters)
                    }
                } catch(e: CancellationException) { throw e }
                  catch(_: Exception) { book }
            }
        } }.map { it.await() }
    }
    c.session.ensureCurrent(binding)
    if(characters) {
        val lookup = enriched.associateBy { it.ref.key }
        // 每批一次合并，避免逐本更新整份书架；筛选元数据不冒充已读取完整目录。
        c.store.update { state -> state.copy(books = state.books.map { saved ->
            val found = lookup[saved.book.ref.key]
            if(found == null) saved else saved.copy(book = saved.book.copy(
                totalCharacters = found.totalCharacters ?: saved.book.totalCharacters,
                authors = found.authors.ifEmpty { saved.book.authors },
            ))
        }) }
    }
    return enriched
}
