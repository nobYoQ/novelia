@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.shelf

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.catalog.providers
import cc.novelia.app.data.model.CLOUD_DEFAULT_FOLDER_ID
import cc.novelia.app.data.model.FavoriteFolderOrder
import cc.novelia.app.data.model.Folder
import cc.novelia.app.data.model.CloudShelfFilter
import cc.novelia.app.data.network.ALL_CLOUD_FAVORITES
import cc.novelia.app.data.network.CloudWebFilter
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.book.WebSourceOptions

@Composable internal fun CompactCloudControls(
    folders: List<Folder>, current: Folder?, onFolder: (String) -> Unit, sort: String, onSort: (String) -> Unit,
    kind: Int, filter: CloudWebFilter, onApply: (Int, CloudWebFilter) -> Unit,
    query: String, onQuery: (String) -> Unit, onSubmit: () -> Unit, onClearQuery: () -> Unit,
    expanded: Boolean, onExpanded: (Boolean) -> Unit, countLabel: String, maxHeight: Dp,
    active: Boolean, visible: Boolean, modifier: Modifier = Modifier,
    grid: Boolean? = null, onToggleLayout: () -> Unit = {},
    folderOrder: FavoriteFolderOrder = FavoriteFolderOrder(), onOrderFolders: ((FavoriteFolderOrder) -> Unit)? = null,
    collapsed: Boolean = false,
    presets: ShelfPresets? = null,
    sortPopup: ShelfSortPopup? = null,
    footer: @Composable () -> Unit = {},
    folderActions: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    var folderMenu by remember(kind) { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var searchExpanded by rememberSaveable(kind) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val sources = filter.source.split(',').filter(String::isNotBlank).toSet()
    val count = if(kind == 0) listOf(sources.size != providers.size, filter.type != 0, filter.level != 0, filter.translate != 0).count { it } else 0
    val showControls = visible && !collapsed
    LaunchedEffect(active, showControls) {
        if(!active || !showControls) { folderMenu = false; sortMenu = false; onExpanded(false); focus.clearFocus() }
    }
    ShelfControlsPanel(visible, collapsed, modifier, "cloud-controls", onCollapsed = { searchExpanded = false }, footer = footer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("cloud-toolbar"), verticalAlignment = Alignment.CenterVertically) {
            BoxWithConstraints(Modifier.weight(1f)) {
                val folderMenuWidth = maxWidth
                AppTextButton({ folderMenu = true; focus.clearFocus() }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cloud-folder-picker"),
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Outlined.Folder, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                    Text(current?.title ?: "收藏夹", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge)
                    Icon(if(folderMenu) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                }
                AppDropdownMenu(showControls && folderMenu, { folderMenu = false }, Modifier.width(folderMenuWidth).testTag("cloud-folder-menu")) {
                    FavoriteFolderMenu(folders, current?.id, { folderMenu = false; onFolder(it) },
                        setOf(ALL_CLOUD_FAVORITES, CLOUD_DEFAULT_FOLDER_ID), folderOrder, "原站顺序", onOrderFolders) {
                        folderActions { folderMenu = false }
                    }
                }
            }
            if(kind == 0) ShelfSearchToggle(searchExpanded, filter.query.isNotBlank(), { searchExpanded = !searchExpanded; focus.clearFocus() }, "cloud")
            AppIconButton({ focus.clearFocus(); onExpanded(true) }, Modifier.size(48.dp).testTag("cloud-filter-toggle").semantics {
                stateDescription = if(count == 0) "未设置筛选条件" else "$count 项筛选条件"
            }) { FilterCountIcon(count, "筛选云端收藏") }
        }
        ShelfSearchField(searchExpanded && kind == 0, query, onQuery, onSubmit, onClearQuery, "搜索中 / 日标题或作者", "cloud")
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).testTag("cloud-results-header"), verticalAlignment = Alignment.CenterVertically) {
            ShelfResultCount("${if(kind == 0) "网络小说" else "文库小说"} · $countLabel", presets, active && showControls) { onExpanded(true) }
            Box {
                AppTextButton({ sortMenu = true; focus.clearFocus() }, Modifier.heightIn(min = 48.dp).testTag("cloud-sort-picker"),
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(if(sort == "update") "更新时间" else "收藏时间", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(4.dp)); Icon(Icons.AutoMirrored.Outlined.Sort, null, Modifier.size(18.dp))
                }
                AppDropdownMenu(showControls && sortMenu, { sortMenu = false }, Modifier.testTag("cloud-sort-menu")) {
                    sortPopup?.TrackVisibility()
                    listOf("update" to "更新时间", "create" to "收藏时间").forEach { (id, label) ->
                        DropdownMenuItem({ Text(label) }, { sortMenu = false; onSort(id) },
                            trailingIcon = if(sort == id) ({ Icon(Icons.Outlined.Check, null) }) else null)
                    }
                }
            }
            if(grid != null) LayoutToggleButton(grid, onToggleLayout, Modifier.size(48.dp).testTag("cloud-layout-toggle"))
        }
        if(presets?.selected == null && kind == 0 && (count > 0 || (!searchExpanded && filter.query.isNotBlank()))) FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).testTag("cloud-filter-summary"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if(sources.size != providers.size) ShelfFilterChip("${sources.size} 个书源", "cloud-clear-source") { onApply(kind, filter.copy(source = providers.keys.joinToString(","))) }
            if(filter.type != 0) ShelfFilterChip(typeLabels[filter.type], "cloud-clear-type") { onApply(kind, filter.copy(type = 0)) }
            if(filter.level != 0) ShelfFilterChip(levelLabels[filter.level], "cloud-clear-level") { onApply(kind, filter.copy(level = 0)) }
            if(filter.translate != 0) ShelfFilterChip(translateLabels[filter.translate], "cloud-clear-translate") { onApply(kind, filter.copy(translate = 0)) }
            if(!searchExpanded && filter.query.isNotBlank()) ShelfFilterChip("搜索：${filter.query}", "cloud-clear-query", onClearQuery)
        }
    }
    if(expanded && showControls && active) {
        var draftKind by rememberSaveable { mutableIntStateOf(kind) }
        var draftSource by rememberSaveable { mutableStateOf(filter.source) }
        var draftType by rememberSaveable { mutableIntStateOf(filter.type) }
        var draftLevel by rememberSaveable { mutableIntStateOf(filter.level) }
        var draftTranslate by rememberSaveable { mutableIntStateOf(filter.translate) }
        var saving by rememberSaveable { mutableStateOf(false) }
        val draft = (presets?.current as? CloudShelfFilter)?.let {
            it.copy(kind = draftKind, folderId = it.folderId.takeIf { draftKind == kind },
                web = CloudWebFilter(if(draftKind == kind) query else "", draftSource, draftType, draftLevel, draftTranslate)).normalized()
        }
        if(saving && presets != null && draft != null) SaveShelfPresetDialog(presets, draft, { saving = false }, {
            focus.clearFocus()
            presets.select(draft)
            onExpanded(false)
        })
        ShelfFilterSheet("筛选云端收藏", "cloud", maxHeight,
            onSave = if(draft != null) ({ saving = true }) else null,
            onDismiss = { onExpanded(false) },
            onReset = { draftKind = 0; draftSource = providers.keys.joinToString(","); draftType = 0; draftLevel = 0; draftTranslate = 0 },
            onApply = { focus.clearFocus(); onApply(draftKind, filter.copy(source = draftSource, type = draftType, level = draftLevel, translate = draftTranslate)); onExpanded(false) }) {
            CloudFilterFields(draftKind, CloudWebFilter(query, draftSource, draftType, draftLevel, draftTranslate),
                { draftKind = it }) {
                draftSource = it.source
                draftType = it.type
                draftLevel = it.level
                draftTranslate = it.translate
            }
        }
    }
}

private val typeLabels = listOf("全部", "连载中", "已完结", "短篇")
private val levelLabels = listOf("全部", "一般向", "R18")
private val translateLabels = listOf("全部", "GPT", "Sakura")

@Composable internal fun CloudFilterFields(kind: Int, web: CloudWebFilter, onKind: (Int) -> Unit, onWeb: (CloudWebFilter) -> Unit) {
    FilterOptions("小说类型", listOf("网络小说", "文库小说"), setOf(kind), "cloud-novel-kind", 2, onSelect = onKind)
    if(kind == 0) {
        val sources = web.source.split(',').filter(String::isNotBlank).toSet()
        WebSourceOptions(sources, onChange = { selected ->
            onWeb(web.copy(source = providers.keys.filter { it in selected }.joinToString(",")))
        }, modifier = Modifier.testTag("cloud-sources"), allowEmptySelection = true, tagPrefix = "cloud-source")
        FilterOptions("连载状态", typeLabels, setOf(web.type), "cloud-type") { onWeb(web.copy(type = it)) }
        FilterOptions("作品分级", levelLabels, setOf(web.level), "cloud-level", 3) { onWeb(web.copy(level = it)) }
        FilterOptions("翻译来源", translateLabels, setOf(web.translate), "cloud-translate", 3) { onWeb(web.copy(translate = it)) }
    }
}
