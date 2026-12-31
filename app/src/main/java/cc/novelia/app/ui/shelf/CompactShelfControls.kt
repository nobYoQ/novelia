@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.shelf

import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.appControlShape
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.catalog.CharacterCountFilter
import cc.novelia.app.data.library.CUSTOM_SHELF_SORT
import cc.novelia.app.data.library.ShelfBookType
import cc.novelia.app.data.model.ShelfReadingRules
import cc.novelia.app.data.model.DEFAULT_FOLDER_ID
import cc.novelia.app.data.model.FavoriteFolderOrder
import cc.novelia.app.data.model.Folder
import cc.novelia.app.data.model.LocalShelfFilter
import cc.novelia.app.ui.components.base.*

/** 日常仅保留收藏夹/搜索/筛选，以及数量/排序；筛选草稿确认后才影响书架。 */
@Composable internal fun LocalShelfFilters(
    localFiles: Boolean, type: ShelfBookType, onType: (ShelfBookType) -> Unit,
    folders: List<Folder>, folder: String, onFolder: (String) -> Unit,
    sort: Int, onSort: (Int) -> Unit, query: String, onQuery: (String) -> Unit,
    status: String, onStatus: (String) -> Unit, expanded: Boolean, onExpanded: (Boolean) -> Unit,
    maxHeight: Dp, onCreateFolder: () -> Unit, onRenameFolder: () -> Unit, onDeleteFolder: () -> Unit,
    characters: CharacterCountFilter = CharacterCountFilter(), onCharacters: (CharacterCountFilter) -> Unit = {},
    countLabel: String = "", visible: Boolean = true, active: Boolean = true, modifier: Modifier = Modifier,
    grid: Boolean? = null, onToggleLayout: () -> Unit = {},
    folderOrder: FavoriteFolderOrder = FavoriteFolderOrder(), onOrderFolders: ((FavoriteFolderOrder) -> Unit)? = null,
    collapsed: Boolean = false,
    presets: ShelfPresets? = null,
    sortPopup: ShelfSortPopup? = null,
    reading: ShelfReadingRules = ShelfReadingRules(), onReading: (ShelfReadingRules) -> Unit = {},
    footer: @Composable () -> Unit = {},
    trailingContent: @Composable () -> Unit = {},
) {
    val focus = LocalFocusManager.current
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    val types = localTypes(localFiles)
    val labels = localTypeLabels(localFiles)
    val sorts = shelfSortNames
    val characterActive = !localFiles && type == ShelfBookType.Web && characters.active
    val count = (if(type != ShelfBookType.All) 1 else 0) + (if(status != "全部") 1 else 0) + (if(characterActive) 1 else 0) + reading.labels().size
    val showControls = visible && !collapsed
    LaunchedEffect(active, showControls) {
        if(!active || !showControls) { folderMenu = false; sortMenu = false; onExpanded(false); focus.clearFocus() }
    }
    ShelfControlsPanel(visible, collapsed, modifier, "local-controls", onCollapsed = { searchExpanded = false }, footer = footer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("local-toolbar"), verticalAlignment = Alignment.CenterVertically) {
            BoxWithConstraints(Modifier.weight(1f)) {
                val folderMenuWidth = maxWidth
                AppTextButton(onClick = { folderMenu = true; focus.clearFocus() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("local-folder-picker"), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Outlined.Folder, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                    Text(if(folder == "全部") "全部收藏夹" else folder, Modifier.weight(1f), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge)
                    Icon(if(folderMenu) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                }
                AppDropdownMenu(showControls && folderMenu, { folderMenu = false }, Modifier.width(folderMenuWidth).testTag("local-folder-menu")) {
                    FavoriteFolderMenu(listOf(Folder("", "全部收藏夹")) + folders, folders.firstOrNull { it.title == folder }?.id ?: "",
                        { id -> folderMenu = false; onFolder(folders.firstOrNull { it.id == id }?.title ?: "全部") },
                        setOf("", DEFAULT_FOLDER_ID), folderOrder, "按创建顺序", onOrderFolders) {
                        DropdownMenuItem({ Text("新建收藏夹") }, { folderMenu = false; onCreateFolder() }, leadingIcon = { Icon(Icons.Outlined.Add, null) })
                        if(folder != "全部" && folder != "默认收藏") {
                            DropdownMenuItem({ Text("重命名收藏夹") }, { folderMenu = false; onRenameFolder() })
                            DropdownMenuItem({ Text("删除收藏夹") }, { folderMenu = false; onDeleteFolder() })
                        }
                    }
                }
            }
            ShelfSearchToggle(searchExpanded, query.isNotBlank(), { searchExpanded = !searchExpanded; focus.clearFocus() }, "local")
            AppIconButton(onClick = { focus.clearFocus(); onExpanded(true) },
                modifier = Modifier.size(48.dp).testTag("local-filter-toggle").semantics {
                    stateDescription = if(count == 0) "未设置筛选条件" else "$count 项筛选条件"
                }) {
                FilterCountIcon(count, "筛选书架")
            }
        }
        ShelfSearchField(searchExpanded, query, onQuery, {}, { onQuery("") }, "搜索书名或作者", "local")
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).testTag("local-results-header"), verticalAlignment = Alignment.CenterVertically) {
            ShelfResultCount(countLabel, presets, active && showControls) { onExpanded(true) }
            Box {
                AppTextButton(onClick = { sortMenu = true; focus.clearFocus() },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("local-sort-picker"), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(sorts.getOrElse(sort) { sorts.first() }, style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(4.dp)); Icon(Icons.AutoMirrored.Outlined.Sort, null, Modifier.size(18.dp))
                }
                AppDropdownMenu(showControls && sortMenu, { sortMenu = false }, Modifier.testTag("local-sort-menu")) {
                    sortPopup?.TrackVisibility()
                    sorts.forEachIndexed { index, label -> DropdownMenuItem({ Text(label) }, { sortMenu = false; onSort(index) },
                        trailingIcon = if(sort == index) ({ Icon(Icons.Outlined.Check, null) }) else null) }
                }
            }
            if(grid != null) LayoutToggleButton(grid, onToggleLayout, Modifier.size(48.dp).testTag("local-layout-toggle"))
        }
        if(sort == CUSTOM_SHELF_SORT) Text("长按书籍后拖动调整顺序", Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if(presets?.selected == null && (count > 0 || (!searchExpanded && query.isNotBlank()))) FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).testTag("local-filter-summary"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if(type != ShelfBookType.All) ShelfFilterChip(labels[types.indexOf(type).coerceAtLeast(0)], "local-clear-type") { onType(ShelfBookType.All) }
            if(status != "全部") ShelfFilterChip(status, "local-clear-status") { onStatus("全部") }
            if(characterActive) ShelfFilterChip(characters.summary(), "local-clear-characters") { onCharacters(CharacterCountFilter()) }
            if(reading.active) ShelfFilterChip(reading.labels().joinToString(" · "), "local-clear-reading") { onReading(ShelfReadingRules()) }
            if(!searchExpanded && query.isNotBlank()) ShelfFilterChip("搜索：${query.trim()}", "local-clear-query") { onQuery("") }
        }
    }
    if(expanded && showControls && active) {
        val base = (presets?.current as? LocalShelfFilter) ?: LocalShelfFilter(files = localFiles)
        var draft by rememberSaveable(stateSaver = shelfFilterSaver<LocalShelfFilter>()) {
            mutableStateOf(base.copy(bookType = type, status = status, characters = characters, reading = reading))
        }
        var revision by rememberSaveable { mutableIntStateOf(0) }
        var validCharacters by remember { mutableStateOf(true) }
        var saving by rememberSaveable { mutableStateOf(false) }
        if(saving && presets != null) SaveShelfPresetDialog(presets, draft.normalized(), { saving = false }, {
            focus.clearFocus()
            presets.select(draft.normalized())
            onExpanded(false)
        })
        val valid = (draft.bookType != ShelfBookType.Web || validCharacters) && draft.reading.valid
        ShelfFilterSheet("筛选书架", "local", maxHeight, valid,
            onSave = if(presets != null) ({ saving = true }) else null,
            onDismiss = { onExpanded(false) },
            onReset = {
                draft = base.copy(bookType = ShelfBookType.All, status = "全部", characters = CharacterCountFilter(), reading = ShelfReadingRules())
                validCharacters = true
                revision++
            },
            onApply = {
                focus.clearFocus()
                onType(draft.bookType); onStatus(draft.status); onCharacters(draft.characters); onReading(draft.reading)
                onExpanded(false)
            }) {
            key(revision) { LocalFilterFields(draft, { draft = it }, { validCharacters = it }, trailingContent) }
        }
    }
}

@Composable internal fun ShelfFilterChip(label: String, tag: String, onClear: () -> Unit) {
    InputChip(selected = true, onClick = onClear, label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Icon(Icons.Outlined.Close, "清除$label", Modifier.size(16.dp)) }, shape = appControlShape(DefaultShapes.small),
        modifier = Modifier.heightIn(min = 48.dp).testTag(tag))
}
