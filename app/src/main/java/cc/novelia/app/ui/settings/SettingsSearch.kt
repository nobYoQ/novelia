package cc.novelia.app.ui.settings

import androidx.compose.foundation.border
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.ui.account.ProfileDetailList
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.motionClickable
import kotlinx.coroutines.delay

/** 搜索框始终留在首行，下方复用当前页面的内容区。 */
@Composable internal fun ColumnScope.SettingsSearch(
    reader: ReaderSettings,
    readerOnly: Boolean = false,
    perBook: Boolean? = null,
    replacements: Boolean = false,
    unlisted: Boolean = false,
    readingOrder: Boolean = false,
    onSelect: (SettingTarget) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val history = LocalRecentSettings.current
    fun clear() {
        focus.clearFocus()
        query = ""
    }
    BackHandler(query.isNotEmpty()) { clear() }
    AppTextField(query, { query = it }, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).testTag("settings-query"),
        placeholder = { Text(if(readerOnly) "搜索阅读偏好" else "搜索设置") },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = searchClearIcon(query, ::clear, description = "清空设置搜索"),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { focus.clearFocus() })
    if(query.isBlank()) {
        content()
        return
    }
    val bookOpen = perBook != null
    val matches = remember(query, readerOnly, replacements, unlisted, readingOrder, bookOpen) {
        findSettings(query, readerOnly, replacements, unlisted, readingOrder, bookOpen)
    }
    val list = rememberContentLazyListState()
    LaunchedEffect(query) { list.scrollToItem(0) }
    AppLazyColumn(Modifier.weight(1f).imePadding(), state = list, contentPadding = PaddingValues(vertical = 8.dp)) {
        if(matches.isEmpty()) item {
            Text("未找到相关设置，试试「字号」「语速」或「墨水屏」", Modifier.padding(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(matches, key = { it.key }) { item ->
            val scope = when {
                item.key == BOOK_SCOPE_KEY || item.key == "replace" || item.key == "unlisted" || item.key == "reading-order" -> "本书"
                item.tab != null && perBook == true -> "本书偏好"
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
            Column(Modifier.fillMaxWidth().testTag("setting-result-${item.key}").motionClickable(onClick = {
                clear()
                history?.record(item.key)
                onSelect(item)
            }).padding(horizontal = 20.dp, vertical = 12.dp)) {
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
                Column(Modifier.fillMaxWidth().settingHighlight(highlight?.takeIf { it == row.key })) {
                    SettingActions(row.key, row.content)
                }
            }
        }
        entries.tail(this)
    }
}
