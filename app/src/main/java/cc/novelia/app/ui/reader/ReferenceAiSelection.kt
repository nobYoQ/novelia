package cc.novelia.app.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.ShortText
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.appRoundedCornerShape
import cc.novelia.app.ui.theme.isMonochromeTheme
import cc.novelia.app.ui.theme.monochromeBorder
import cc.novelia.app.ui.theme.motionClickable

internal val IntRange.aiLabel get() = if(first == last) "第 $first 章" else "第 $first–$last 章"

@Composable internal fun ColumnScope.AiSelection(state: ReferenceAiSession) {
    val range = state.range
    val directory = state.directory
    val scheme = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    var picking by remember { mutableStateOf<String?>(null) }
    if(state.single == null) {
        SectionTabs(if(state.complete) 1 else 0, listOf("提取角色", "补全词条"), listOf("提取", "补全"), "ai-mode") {
            focus.clearFocus()
            state.complete = it == 1
            state.error = null
        }
    }
    AppScrollColumn(Modifier.weight(1f).fillMaxWidth(), contentModifier = Modifier.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Surface(shape = appRoundedCornerShape(20.dp), color = scheme.surfaceContainerHigh, border = monochromeBorder()) {
            if(state.complete) Column {
                AiTargetSummary(state)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = scheme.outlineVariant)
                AiOption(Icons.AutoMirrored.Outlined.ShortText, "只补简介和别名", state.summaryOnly,
                    if(state.summaryOnly) "不新增关系和关联词条" else "同时整理直接关系和关联词条") {
                    state.summaryOnly = it
                    state.error = null
                }
            }
            else Column {
                AiOption(Icons.Outlined.Groups, "只提取主要人物", state.mainOnly, if(state.mainOnly) "最多 12 人" else null) {
                    state.mainOnly = it
                    state.error = null
                }
                FilterPanelVisibility(state.mainOnly) {
                    Column {
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = scheme.outlineVariant)
                        AiOption(Icons.AutoMirrored.Outlined.ShortText, "长章抽样", state.sample, "只读开头、中段和结尾") {
                            state.sample = it
                            state.error = null
                        }
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("章节范围", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if(range != null) Text(if(range.first == range.last) range.aiLabel else "共 ${range.last - range.first + 1} 章",
                    Modifier.testTag("ai-range-summary"), style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            }
            AiRangeChoices(state.currentChapter, directory.size, state.rangeMode) {
                focus.clearFocus()
                state.rangeMode = it
                state.error = null
            }
            if(state.rangeMode == AiScope.Custom) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChapterField("起始章", state.first, { state.first = it; state.error = null }, { picking = "起始章" },
                        Modifier.weight(1f).testTag("ai-first"))
                    Text("—", color = scheme.onSurfaceVariant)
                    ChapterField("结束章", state.last, { state.last = it; state.error = null }, { picking = "结束章" },
                        Modifier.weight(1f).testTag("ai-last"))
                }
            }
            if(range == null) AiError("章号范围为 1 至 ${directory.size}，起始章不能晚于结束章")
            else {
                val first = directory[range.first - 1].title
                val last = directory[range.last - 1].title
                val titles = listOf(first, last).filter(String::isNotBlank).distinct()
                if(titles.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                    titles.forEachIndexed { index, title ->
                        if(index > 0) Text("→", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if(state.rangeMode == AiScope.Custom) AiHint("当前第 ${state.currentChapter} 章 · 全书 ${directory.size} 章")
            if(range?.last == state.currentChapter) {
                AiOption(Icons.Outlined.History, "只读到当前位置", state.readOnly, when {
                    !state.readOnly -> "当前章会读到章末，可能包含未读内容"
                    state.at.selection != null -> "只取选中内容之前的正文"
                    else -> "只取打开速查时阅读位置之前的正文"
                }) {
                    state.readOnly = it
                    state.error = null
                }
            } else if(range != null && range.last > state.currentChapter) AiHint("所选范围包含当前章之后的内容")
        }
    }
    picking?.let { label ->
        ChapterPicker(label, directory, { picking = null }) { number ->
            focus.clearFocus()
            if(label == "起始章") state.first = number.toString() else state.last = number.toString()
            state.error = null
            picking = null
        }
    }
}

@Composable private fun AiRangeChoices(current: Int, size: Int, selected: AiScope, select: (AiScope) -> Unit) {
    val options = buildList {
        add(AiScope.Current)
        if(current > 1 && current < size) add(AiScope.Through)
        if(size > 1) add(AiScope.Book)
        add(AiScope.Custom)
    }
    val scheme = MaterialTheme.colorScheme
    val mono = isMonochromeTheme()
    Surface(shape = appRoundedCornerShape(18.dp), color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant)) {
        BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup().padding(4.dp)) {
            // 按字号同时调整整行布局，避免只把最后一个选项挤到下一行。
            val cell = 66.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val columns = when {
                maxWidth >= cell * options.size -> options.size
                options.size == 4 && maxWidth >= cell * 2 -> 2
                else -> 1
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                options.chunked(columns).forEach { modes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for(mode in modes) {
                            val active = selected == mode
                            Surface(selected = active, onClick = { select(mode) }, modifier = Modifier.weight(1f),
                                shape = appRoundedCornerShape(14.dp),
                                color = if(!active) scheme.surfaceContainerLow else if(mono) scheme.primary else scheme.secondaryContainer,
                                contentColor = if(!active) scheme.onSurfaceVariant else if(mono) scheme.onPrimary else scheme.onSecondaryContainer) {
                                Box(Modifier.heightIn(min = 48.dp).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                    Text(mode.label, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun AiOption(icon: ImageVector, title: String,
    value: Boolean, hint: String?, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value, enabled = enabled, role = Role.Switch, onValueChange = change)
        .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if(hint != null) AiHint(hint)
        }
        AppSwitch(value, onCheckedChange = null, enabled = enabled)
    }
}

@Composable private fun AiTargetSummary(state: ReferenceAiSession) {
    val single = state.single
    val selected = state.targets
    val action = if(single != null) Modifier else Modifier.testTag("ai-pick-targets").motionClickable {
        state.page = AiPage.Targets
        state.error = null
    }
    Row(Modifier.fillMaxWidth().then(action).heightIn(min = 72.dp).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Outlined.Badge, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(single?.name ?: if(selected.isEmpty()) "选择词条" else "已选 ${selected.size} 个词条",
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(when {
                single?.inheritedFrom != null -> "从前卷复制到本卷后补全"
                single != null -> "仅处理当前词条"
                selected.isEmpty() -> "按名称、原文或别名选择"
                else -> selected.take(5).joinToString("、") { it.name }
            },
                maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
        if(single == null) Icon(Icons.Outlined.ChevronRight, "选择词条")
    }
}

@Composable private fun ChapterField(label: String, value: String, change: (String) -> Unit,
    open: () -> Unit, modifier: Modifier) {
    AppTextField(value, { change(it.filter(Char::isDigit).take(7)) }, modifier, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text(label) },
        trailingIcon = { AppIconButton(open) { Icon(Icons.AutoMirrored.Outlined.List, "从目录选择$label") } })
}

@Composable private fun ChapterPicker(label: String, chapters: List<AiChapter>, dismiss: () -> Unit, select: (Int) -> Unit) {
    var query by remember { mutableStateOf("") }
    val matches = remember(chapters, query) {
        val term = query.trim()
        chapters.indices.filter { term.isBlank() || (it + 1).toString() == term || chapters[it].title.contains(term, true) }
    }
    AppAlertDialog(dismiss, title = { Text("选择$label") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("ai-chapter-search"), singleLine = true,
                trailingIcon = searchClearIcon(query, { query = "" }),
                placeholder = { Text("输入章号或标题") }, leadingIcon = { Icon(Icons.Outlined.Search, null) })
            AppLazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), fillHeight = false) {
                if(matches.isEmpty()) item { AiHint("没有匹配章节") }
                items(matches) { i ->
                    Surface(onClick = { select(i + 1) }, color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = appRoundedCornerShape(12.dp), modifier = Modifier.padding(vertical = 3.dp)) {
                        Text("${i + 1}  ${chapters[i].title}", Modifier.fillMaxWidth().padding(14.dp),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }, confirmButton = { AppTextButton(dismiss) { Text("取消") } })
}

@Composable internal fun ColumnScope.AiTargetPicker(state: ReferenceAiSession, done: () -> Unit) {
    val query = state.pickedQuery.trim()
    val options = remember(state, query) {
        if(query.isBlank()) state.people else state.people.filter { p -> p.names.any { it.contains(query, true) } }
    }
    val side = Modifier.padding(horizontal = 20.dp)
    AppTextField(state.pickedQuery, { state.pickedQuery = it }, side.fillMaxWidth(), singleLine = true,
        trailingIcon = searchClearIcon(state.pickedQuery, { state.pickedQuery = "" }),
        leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text("搜索名称、原文或别名") })
    val missingSummary = remember(options) { options.filter { it.description.isBlank() && it.id.isNotBlank() }.take(100) }
    FlowRow(side.fillMaxWidth(), verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.SpaceBetween) {
        Text("已选 ${state.targets.size} / 100", Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelLarge)
        AppTextButton({ state.targets = missingSummary.toSet() }, enabled = missingSummary.isNotEmpty()) { Text("只选缺简介") }
        AppTextButton({ state.targets = (state.targets + options.take(100)).take(100).toSet() }) {
            Text(if(options.size > 100) "选中前 100 项" else "全选")
        }
        AppTextButton({ state.targets = emptySet() }) { Text("清空") }
    }
    AppLazyColumn(Modifier.weight(1f).fillMaxWidth()) {
        if(options.isEmpty()) item { AiHint("没有匹配词条，可以先提取角色。", side) }
        items(options) { person ->
            val checked = person in state.targets
            Row(Modifier.fillMaxWidth().toggleable(checked, enabled = checked || state.targets.size < 100,
                role = Role.Checkbox, onValueChange = { state.targets = if(it) state.targets + person else state.targets - person })
                .padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                AppCheckbox(checked, null)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(person.name, style = MaterialTheme.typography.titleMedium)
                    val hint = person.description.ifBlank { person.original }
                    if(hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(when { person.inheritedFrom != null -> "前卷"; person.id.isBlank() -> "术语"; else -> person.kind.label },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
    AiFooter { AppButton(done, Modifier.fillMaxWidth(), enabled = state.targets.isNotEmpty()) { Text("完成选择") } }
}
