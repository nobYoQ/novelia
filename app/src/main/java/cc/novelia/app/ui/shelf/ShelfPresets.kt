package cc.novelia.app.ui.shelf

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.catalog.providers
import cc.novelia.app.data.library.ShelfBookType
import cc.novelia.app.data.model.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.appControlShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal val shelfSortNames = listOf("最近阅读", "添加时间", "书名排序", "自定义排序")

internal class ShelfPresets(
    all: List<SavedShelfFilter>,
    val current: ShelfFilter,
    val clear: ShelfFilter,
    val folderName: (ShelfFilter) -> String?,
    val select: (ShelfFilter) -> Unit,
    val change: (previous: SavedShelfFilter?, next: SavedShelfFilter?, moveFirst: Boolean) -> Unit,
    val previewCount: ((ShelfFilter) -> Int)? = null,
) {
    val items = all.filter { it.conditions.sameSection(current) }
    val selected = items.firstOrNull { it.conditions == current }

    fun summary(filter: ShelfFilter): String = buildList {
        if(filter.folderId != null) add(folderName(filter) ?: "收藏夹已失效")
        when(filter) {
            is LocalShelfFilter -> {
                if(filter.bookType != ShelfBookType.All) add(when {
                    filter.files && filter.bookType == ShelfBookType.Wenku -> "文库分卷"
                    filter.files && filter.bookType == ShelfBookType.Series -> "总集分卷"
                    else -> filter.bookType.label
                })
                if(filter.status != "全部") add(filter.status)
                if(filter.characters.active) add(filter.characters.summary())
                if(filter.query.isNotEmpty()) add("“${filter.query}”")
                add(shelfSortNames[filter.sort])
            }
            is CloudShelfFilter -> {
                add(if(filter.kind == 1) "文库小说" else "网络小说")
                val web = filter.web
                if(web.query.isNotEmpty()) add("“${web.query}”")
                if(web.source != providers.keys.joinToString(",")) {
                    add(if(web.source.isEmpty()) "未选书源" else web.source.split(',').joinToString("、") { providers[it] ?: it })
                }
                if(web.type > 0) add(listOf("全部", "连载中", "已完结", "短篇")[web.type])
                if(web.level > 0) add(if(web.level == 1) "一般向" else "R18")
                if(web.translate > 0) add(if(web.translate == 1) "GPT" else "Sakura")
                add(if(filter.sort == "update") "更新时间" else "收藏时间")
            }
        }
    }.joinToString(" · ")
}

/** 和排序共用已有结果行。窄屏或大字号下先省去装饰图标，再缩成带无障碍说明的书签按钮。 */
@Composable internal fun RowScope.ShelfResultCount(
    count: String, presets: ShelfPresets?, active: Boolean, onNew: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelMedium
    if(presets == null || presets.items.isEmpty()) {
        Text(count, Modifier.weight(1f), style = style, color = scheme.onSurfaceVariant)
        return
    }
    val focus = LocalFocusManager.current
    var menu by remember { mutableStateOf(false) }
    var manage by remember { mutableStateOf(false) }
    LaunchedEffect(active) { if(!active) { menu = false; manage = false } }
    val title = presets.selected?.name ?: "已存筛选"
    BoxWithConstraints(Modifier.weight(1f)) {
        val room = maxWidth.value / LocalDensity.current.fontScale
        val shortCount = if(presets.current is CloudShelfFilter) count.substringAfter(" · ").removePrefix("本页 ")
            else count.substringBefore(" · ")
        val countWidth = (maxWidth - 54.dp).coerceAtLeast(0.dp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f, fill = false)) {
                AppTextButton(onClick = { focus.clearFocus(); menu = true }, modifier = Modifier
                    .heightIn(min = 48.dp).testTag("shelf-presets").semantics {
                        contentDescription = presets.selected?.let { "已存筛选，当前为${it.name}" } ?: "已存筛选"
                    }, shape = DefaultShapes.small, contentPadding = PaddingValues(0.dp)) {
                    Surface(shape = appControlShape(DefaultShapes.small), color = scheme.primaryContainer,
                        contentColor = scheme.onPrimaryContainer) {
                        Row(Modifier.heightIn(min = 32.dp).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            if(room >= 163 || room < 125) Icon(if(presets.selected == null) Icons.Outlined.BookmarkBorder
                                else Icons.Outlined.Bookmark, null, Modifier.size(16.dp))
                            if(room >= 125) Text(title, Modifier.weight(1f, fill = false),
                                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                            if(room >= 96) Icon(if(menu) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(16.dp))
                        }
                    }
                }
                ShelfPresetsMenu(menu && active, presets, { menu = false }, onNew, { manage = true })
            }
            Text(if(room >= 220) count else shortCount, Modifier.widthIn(max = countWidth).semantics { contentDescription = count },
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = style, color = scheme.onSurfaceVariant)
        }
    }
    if(manage && active) ManageShelfPresets(presets) { manage = false }
}

@Composable private fun ShelfPresetsMenu(expanded: Boolean, presets: ShelfPresets, close: () -> Unit,
    newFilter: () -> Unit, manage: () -> Unit) {
    AppDropdownMenu(expanded, close, Modifier.width(280.dp).testTag("shelf-presets-menu")) {
        // 仅展开菜单时使用本机快照计数，不排序，不触发字数补查或云端请求。
        val preview = presets.previewCount
        val counts by produceState<Map<ShelfFilter, Int>>(emptyMap(), presets.items, preview, expanded) {
            if(expanded && preview != null) {
                value = withContext(Dispatchers.Default) {
                    (listOf(presets.clear) + presets.items.map { it.conditions }).associateWith {
                        ensureActive()
                        preview(it)
                    }
                }
            }
        }
        fun available(filter: ShelfFilter) = filter.folderId == null || presets.folderName(filter) != null
        @Composable fun option(label: String, filter: ShelfFilter, all: Boolean = false) {
            val selected = filter == presets.current && (!all || presets.selected == null)
            val enabled = available(filter)
            DropdownMenuItem(text = {
                Column {
                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if(!all) Text(if(enabled) presets.summary(filter) else "收藏夹已失效，请在管理中更新",
                        style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }, onClick = { close(); presets.select(filter) }, enabled = enabled,
                leadingIcon = { Icon(if(all) Icons.AutoMirrored.Outlined.LibraryBooks else Icons.Outlined.BookmarkBorder, null) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if(enabled) counts[filter]?.let { Text("$it 本", style = MaterialTheme.typography.labelMedium) }
                        if(selected) Icon(Icons.Outlined.Check, "已选中", Modifier.size(18.dp))
                    }
                })
        }
        option("全部书籍", presets.clear, true)
        presets.items.forEach { option(it.name, it.conditions) }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            AppTextButton(onClick = { close(); newFilter() }) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Text("新建筛选")
            }
            AppTextButton(onClick = { close(); manage() }, modifier = Modifier.testTag("manage-shelf-presets")) { Text("管理") }
        }
    }
}

@Composable internal fun SaveShelfPresetDialog(presets: ShelfPresets, filter: ShelfFilter,
    close: () -> Unit, saved: () -> Unit, editing: SavedShelfFilter? = null) {
    var name by rememberSaveable { mutableStateOf(editing?.name.orEmpty()) }
    var useCurrent by rememberSaveable { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val conditions = if(editing != null && !useCurrent) editing.conditions else filter
    val next = SavedShelfFilter(name.trim(), conditions)
    val existing = presets.items.firstOrNull { it.name == next.name }
    val previous = editing ?: existing
    val duplicate = presets.items.firstOrNull { it != previous && it.conditions == conditions }
    val error = when {
        name.length > 32 -> "名称最多 32 个字符"
        editing != null && existing != null && existing != editing -> "已使用这个名称"
        duplicate != null -> "已保存为“${duplicate.name}”"
        editing == null && next == previous -> "此筛选已保存"
        else -> failure
    }
    val label = when {
        editing != null -> "保存修改"
        previous != null -> "更新并应用"
        else -> "保存并应用"
    }
    AppAlertDialog(close, title = { Text(if(editing == null) "保存筛选" else "编辑筛选") },
        text = {
            AppScrollColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(name, { name = it; failure = null }, Modifier.fillMaxWidth().testTag("shelf-preset-name"),
                    label = { Text("筛选名称") }, singleLine = true, isError = error != null)
                if(editing != null && editing.conditions != filter) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppCheckbox(checked = useCurrent, onCheckedChange = { useCurrent = it; failure = null })
                        Text("替换为书架当前条件")
                    }
                }
                Text(presets.summary(conditions), style = MaterialTheme.typography.bodyMedium)
                if(error != null) Text(error, color = MaterialTheme.colorScheme.error)
                else if(editing == null && existing != null) Text("将更新同名筛选“${existing.name}”")
            }
        }, confirmButton = {
            AppTextButton(onClick = {
                try { presets.change(previous, next, false) }
                catch(e: IllegalArgumentException) { failure = e.message; return@AppTextButton }
                saved()
            }, enabled = next.name.isNotEmpty() && next != previous && error == null,
                modifier = Modifier.testTag("shelf-preset-confirm")) { Text(label) }
        }, dismissButton = { AppTextButton(close) { Text("取消") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun ManageShelfPresets(presets: ShelfPresets, close: () -> Unit) {
    var editing by remember { mutableStateOf<SavedShelfFilter?>(null) }
    var deleting by remember { mutableStateOf<SavedShelfFilter?>(null) }
    AppSheet(onDismissRequest = close) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("管理已存筛选", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            AppIconButton(close) { Icon(Icons.Outlined.Close, "关闭管理") }
        }
        AppLazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), fillHeight = false,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
            items(presets.items, key = { it.name }) { item ->
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                    Text(presets.summary(item.conditions), style = MaterialTheme.typography.bodySmall)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        if(item != presets.items.first()) AppTextButton({ presets.change(item, item, true) }) { Text("移到最前") }
                        AppTextButton({ editing = item }, Modifier.semantics { contentDescription = "编辑筛选${item.name}" }) { Text("编辑") }
                        AppTextButton({ deleting = item }, Modifier.semantics { contentDescription = "删除筛选${item.name}" }) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    editing?.let { SaveShelfPresetDialog(presets, presets.current, { editing = null }, { editing = null }, it) }
    deleting?.let { item ->
        ConfirmDialog("删除筛选？", "仅删除“${item.name}”的筛选条件，书籍和收藏夹会保留。", { deleting = null }, "删除") {
            presets.change(item, null, false)
            if(item == presets.selected) presets.select(presets.clear)
            deleting = null
            if(presets.items.size == 1) close()
        }
    }
}
