@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package cc.novelia.app.ui.shelf

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.library.ShelfBookType
import cc.novelia.app.data.model.*
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text

internal inline fun <reified T : ShelfFilter> shelfFilterSaver() = Saver<T, String>(
    save = { appJson.encodeToString(ShelfFilter.serializer(), it) },
    restore = { appJson.decodeFromString(ShelfFilter.serializer(), it) as? T },
)

internal val savedFilterSaver = Saver<SavedShelfFilter?, String>(
    save = { it?.let { filter -> appJson.encodeToString(SavedShelfFilter.serializer(), filter) } },
    restore = { appJson.decodeFromString(SavedShelfFilter.serializer(), it) },
)

@Composable internal fun ShelfPresetEditor(presets: ShelfPresets, item: SavedShelfFilter, close: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(item.name) }
    var draft by rememberSaveable(stateSaver = shelfFilterSaver<ShelfFilter>()) { mutableStateOf(item.conditions) }
    var revision by rememberSaveable { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<String?>(null) }
    var validCharacters by remember { mutableStateOf(true) }
    val conditions = when(val spec = draft) {
        is LocalShelfFilter -> spec.normalized()
        is CloudShelfFilter -> spec.normalized()
    }
    val next = SavedShelfFilter(name.trim(), conditions)
    val conflict = presets.items.firstOrNull { it != item && it.conflicts(next) }
    val error = when {
        name.length > 32 -> "名称最多 32 个字符"
        conditions.folderId != null && presets.folderName(conditions) == null -> "收藏夹已失效，请重新选择"
        conflict != null -> if(conflict.name == next.name) "已使用这个名称" else "已保存为“${conflict.name}”"
        else -> failure
    }
    val valid = conditions.valid() && (conditions !is LocalShelfFilter || conditions.bookType != ShelfBookType.Web || validCharacters)
    fun update(value: ShelfFilter) { draft = value; failure = null }
    AppSheet(onDismissRequest = close) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("编辑筛选", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            AppIconButton(close) { Icon(Icons.Outlined.Close, "关闭编辑") }
        }
        Column(Modifier.imePadding()) {
            AppScrollColumn(Modifier.weight(1f, fill = false),
                contentModifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp, bottom = 16.dp)) {
                AppTextField(name, { name = it; failure = null }, Modifier.fillMaxWidth().testTag("shelf-preset-name"),
                    label = { Text("筛选名称") }, singleLine = true, isError = name.length > 32)
                if(conditions != presets.current) AppTextButton({
                    update(presets.current)
                    validCharacters = true
                    revision++
                }, contentPadding = PaddingValues(0.dp)) {
                    Icon(Icons.Outlined.Sync, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("使用书架当前条件")
                }
                key(revision) {
                    when(val spec = draft) {
                        is LocalShelfFilter -> {
                            PresetQuery(spec.query) { update(spec.copy(query = it)) }
                            PresetFolder(presets, spec) { update(spec.copy(folderId = it)) }
                            FilterOptions("排序", shelfSortNames, setOf(spec.sort), "preset-sort", 2) { update(spec.copy(sort = it)) }
                            LocalFilterFields(spec, ::update, { validCharacters = it })
                        }
                        is CloudShelfFilter -> {
                            if(spec.kind == 0) PresetQuery(spec.web.query) { update(spec.copy(web = spec.web.copy(query = it))) }
                            PresetFolder(presets, spec) { update(spec.copy(folderId = it)) }
                            FilterOptions("排序", listOf("更新时间", "收藏时间"), setOf(if(spec.sort == "update") 0 else 1),
                                "preset-sort", 2) { update(spec.copy(sort = if(it == 0) "update" else "create")) }
                            CloudFilterFields(spec.kind, spec.web, { if(it != spec.kind) update(spec.copy(kind = it, folderId = null)) },
                                { update(spec.copy(web = it)) })
                        }
                    }
                }
            }
            HorizontalDivider()
            if(error != null) Text(error, Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppTextButton(close, Modifier.weight(1f)) { Text("取消") }
                AppButton(onClick = {
                    try {
                        presets.change(item, next, false)
                    } catch(e: IllegalArgumentException) {
                        failure = e.message
                        return@AppButton
                    }
                    if(item == presets.selected && next.conditions != item.conditions) presets.select(next.conditions)
                    close()
                }, enabled = next.name.isNotEmpty() && next != item && valid && error == null,
                    modifier = Modifier.weight(2f).heightIn(min = 48.dp).testTag("shelf-preset-confirm"),
                    contentPadding = PaddingValues(4.dp)) { Text("保存修改") }
            }
        }
    }
}

@Composable private fun PresetQuery(value: String, update: (String) -> Unit) {
    AppTextField(value, update, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("preset-query"),
        label = { Text("搜索关键词") }, singleLine = true, isError = value.trim().length > 512)
}

@Composable private fun PresetFolder(presets: ShelfPresets, spec: ShelfFilter, update: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val folders = presets.folders(spec)
    Box {
        AppTextButton({ expanded = true }, Modifier.fillMaxWidth().testTag("preset-folder"), contentPadding = PaddingValues(0.dp)) {
            Icon(Icons.Outlined.Folder, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if(spec.folderId == null) "全部收藏夹" else presets.folderName(spec) ?: "收藏夹已失效",
                Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ExpandMore, null)
        }
        AppDropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem({ Text("全部收藏夹") }, { expanded = false; update(null) })
            folders.forEach { folder ->
                DropdownMenuItem({ Text(folder.title) }, { expanded = false; update(folder.id) })
            }
        }
    }
}
