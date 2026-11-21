package cc.novelia.app.ui.shelf

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.library.ShelfBookType
import cc.novelia.app.data.library.readingStatuses
import cc.novelia.app.data.model.*
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text

internal val readingRulesSaver = Saver<ShelfReadingRules, String>(
    save = { appJson.encodeToString(ShelfReadingRules.serializer(), it) },
    restore = { appJson.decodeFromString(ShelfReadingRules.serializer(), it) },
)

internal fun localTypes(files: Boolean) = if(files) listOf(ShelfBookType.All, ShelfBookType.Wenku, ShelfBookType.Local, ShelfBookType.Series)
    else listOf(ShelfBookType.All, ShelfBookType.Web, ShelfBookType.Wenku, ShelfBookType.Local, ShelfBookType.Series)

internal fun localTypeLabels(files: Boolean) = if(files) listOf("全部文件", "文库分卷", "本地小说", "总集分卷")
    else listOf("全部", "网络小说", "文库小说", "本地小说", "本地总集")

/** 面板和管理页使用相同的条件控件，所有输入仅影响各自的草稿。 */
@Composable internal fun ColumnScope.LocalFilterFields(draft: LocalShelfFilter, onChange: (LocalShelfFilter) -> Unit,
    onCharacterValidity: (Boolean) -> Unit, trailing: @Composable () -> Unit = {}, comics: Boolean = false) {
    val types = localTypes(draft.files)
    val statuses = listOf("全部") + readingStatuses
    if(!comics) FilterOptions("小说类型", localTypeLabels(draft.files), setOf(types.indexOf(draft.bookType)), "local-novel-kind") {
        onChange(draft.copy(bookType = types[it]))
    }
    FilterOptions("阅读状态", statuses, setOf(statuses.indexOf(draft.status)), "local-reading-status") {
        onChange(draft.copy(status = statuses[it]))
    }
    if(!draft.files && draft.bookType == ShelfBookType.Web) {
        CharacterCountFilterFields(draft.characters, onValidity = onCharacterValidity) { onChange(draft.copy(characters = it)) }
        trailing()
    }
    val rules = draft.reading
    fun update(value: ShelfReadingRules) = onChange(draft.copy(reading = value))
    val selection = when {
        rules.unknownOnly -> 4
        !rules.hasRange -> 0
        rules.minimum == 0 && rules.maximum == 0 -> 1
        rules.minimum == 1 && rules.maximum == 99 -> 2
        rules.minimum == 80 && rules.maximum == 99 -> 3
        else -> 5
    }
    var custom by rememberSaveable { mutableStateOf(selection == 5) }
    FilterOptions("阅读进度", listOf("不限", "0%", "1–99%", "80–99%", "未知", "自定义"),
        setOf(if(custom) 5 else selection), "shelf-progress", 3) { index ->
        custom = index == 5
        val bounds = when(index) {
            1 -> 0 to 0
            2 -> 1 to 99
            3 -> 80 to 99
            5 -> (rules.minimum ?: 0) to (rules.maximum ?: 100)
            else -> null to null
        }
        update(rules.copy(minimum = bounds.first, maximum = bounds.second, unknownOnly = index == 4))
    }
    if(custom) {
        @Composable fun input(lower: Boolean, modifier: Modifier) {
            val value = if(lower) rules.minimum else rules.maximum
            AppTextField(value?.toString().orEmpty(), { input ->
                val percent = input.filter { it in '0'..'9' }.take(3).toIntOrNull()
                update(if(lower) rules.copy(minimum = percent) else rules.copy(maximum = percent))
            }, label = { Text(if(lower) "最低 %" else "最高 %") }, placeholder = { Text("不限") }, singleLine = true,
                isError = !rules.valid, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = modifier.testTag(if(lower) "progress-min" else "progress-max"))
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            if(maxWidth.value < 220 * LocalDensity.current.fontScale) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                input(true, Modifier.fillMaxWidth()); input(false, Modifier.fillMaxWidth())
            } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                input(true, Modifier.weight(1f)); input(false, Modifier.weight(1f))
            }
        }
        if(!rules.valid) Text("请输入 0–100 的整数，最低进度不能超过最高进度", color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall)
    }
    val periods = ShelfReadPeriod.entries
    FilterOptions("上次阅读", periods.map { it.label }, setOf(rules.period.ordinal), "shelf-last-read", 2) {
        update(rules.copy(period = periods[it]))
    }
    val flags = listOf("已置顶" to rules.pinned, "有笔记或书签" to rules.notes, "有更新" to rules.updates)
    val available = if(draft.files) flags.take(2) else flags
    FilterOptions("其他条件", available.map { it.first }, available.indices.filter { available[it].second }.toSet(),
        "shelf-flags", 3, multiple = true) {
        update(when(it) {
            0 -> rules.copy(pinned = !rules.pinned)
            1 -> rules.copy(notes = !rules.notes)
            else -> rules.copy(updates = !rules.updates)
        })
    }
}
