package cc.novelia.app.ui.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.ui.account.ProfileDetailList
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import kotlinx.coroutines.delay

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable internal fun SettingsSearchButton(
    reader: ReaderSettings,
    readerOnly: Boolean = false,
    perBook: Boolean = false,
    replacements: Boolean = false,
    unlisted: Boolean = false,
    readingOrder: Boolean = false,
    onSelect: (SettingTarget) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val title = if(readerOnly) "搜索阅读偏好" else "搜索设置"
    AppIconButton(onClick = { open = true }) { Icon(Icons.Outlined.Search, title) }
    if(!open) return
    AppSheet(onDismissRequest = { open = false }) {
        var query by rememberSaveable { mutableStateOf("") }
        val matches = remember(query, readerOnly, replacements, unlisted, readingOrder) {
            findSettings(query, readerOnly, replacements, unlisted, readingOrder)
        }
        val list = rememberContentLazyListState()
        LaunchedEffect(query) { list.scrollToItem(0) }
        Column(Modifier.fillMaxWidth().fillMaxHeight(.85f).imePadding()) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppTextField(query, { query = it }, label = { Text(title) }, singleLine = true,
                    modifier = Modifier.weight(1f).testTag("settings-query"))
                AppIconButton(onClick = { open = false }) { Icon(Icons.Outlined.Close, "关闭设置搜索") }
            }
            if(matches.isEmpty()) Text("未找到相关设置，试试「字号」「语速」或「墨水屏」", Modifier.padding(20.dp))
            AppLazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(vertical = 8.dp)) {
                items(matches, key = { it.key }) { item ->
                    val scope = when {
                        item.key in setOf("replace", "unlisted", "reading-order") -> "本书"
                        item.tab != null && perBook -> "本书偏好"
                        item.tab != null -> "默认阅读偏好"
                        else -> "应用设置"
                    }
                    val mode = when {
                        item.tab == null -> ""
                        reader.eInkMode -> " · 电子纸"
                        reader.nightReading -> " · 夜间"
                        else -> " · 普通"
                    }
                    val target = item.destination(reader)
                    Column(Modifier.fillMaxWidth().testTag("setting-result-${item.key}").clickable {
                        open = false
                        onSelect(item)
                    }.padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium)
                        Text("$scope$mode › ${item.path}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if(target != item.key) {
                            val parent = settingsIndex.first { it.key == target }
                            Text("当前不可用，先定位到「${parent.title}」", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun Modifier.settingHighlight(key: String?) = if(key == null) this else
    testTag("setting-focus-$key").border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium)

// 按实际显示顺序定位，避免可选行（如直角元素）出现后滚到错误的位置。
internal class SettingsRows {
    class Row(val key: Any?, val content: @Composable () -> Unit)
    val rows = mutableListOf<Row>()
    var tail: LazyListScope.() -> Unit = {}
    fun item(key: Any? = null, content: @Composable () -> Unit) { rows += Row(key, content) }
}

@Composable internal fun SearchableSettingsList(
    modifier: Modifier, target: String?, content: SettingsRows.() -> Unit,
) {
    val state = rememberContentLazyListState()
    val entries = SettingsRows().apply(content)
    val index = if(target == null) -1 else entries.rows.indexOfFirst { it.key == target }
    var highlight by remember(target) { mutableStateOf(target) }
    LaunchedEffect(target, index) {
        if(index >= 0 && highlight != null) {
            state.scrollToItem(index)
            delay(2200)
            highlight = null
        }
    }
    ProfileDetailList(modifier, state = state) {
        entries.rows.forEach { row ->
            item(key = row.key) {
                Column(Modifier.fillMaxWidth().settingHighlight(highlight?.takeIf { it == row.key })) { row.content() }
            }
        }
        entries.tail(this)
    }
}
