package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.*
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.appRoundedCornerShape
import cc.novelia.app.ui.theme.monochromeBorder

/** 预览可以重建，人工选择与整个任务同寿命。 */
internal class AiReviewEdits(val preview: AiPreview, private val changes: AiReviewChanges = AiReviewChanges()) {
    val drafts = preview.drafts.map(changes::restore).toMutableStateList()
    private val ids = drafts.map { it.after.id }.toSet()
    var selected by mutableStateOf(ids.filter(changes::isSelected).toSet())
        private set

    fun select(id: String, checked: Boolean) {
        changes.select(id, checked)
        selected = if(checked) selected + id else selected - id
    }

    fun selectAll(checked: Boolean) {
        ids.forEach { changes.select(it, checked) }
        selected = if(checked) ids else emptySet()
    }

    fun edit(draft: AiDraft, row: ReaderReference) {
        changes.record(draft.after, row)
        drafts[drafts.indexOf(draft)] = draft.copy(after = row)
    }
}

@Composable internal fun ColumnScope.ReferenceAiReview(
    preview: AiPreview, entries: List<ReaderReference>, usage: String, error: String?, saving: Boolean,
    edits: AiReviewEdits = remember(preview) { AiReviewEdits(preview) },
    save: (List<AiDraft>) -> Unit,
) {
    val drafts = edits.drafts
    val selected = edits.selected
    var editing by remember { mutableStateOf<AiDraft?>(null) }
    val existing = remember(entries) { entries.filter { it.id.isNotEmpty() }.associate { it.id to it.name } }
    val names = existing + drafts.associate { it.after.id to it.after.name }
    val allowed = existing.keys + selected
    val changes = drafts.filter { draft ->
        draft.after.id in selected && draft.before != draft.after.copy(relations = draft.after.relations.filter { it.targetId in allowed })
    }
    val side = Modifier.padding(horizontal = 20.dp)
    if(drafts.isNotEmpty()) Row(side, verticalAlignment = Alignment.CenterVertically) {
        Text("新增 ${changes.count { it.before == null }} · 补全 ${changes.count { it.before != null }}",
            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        val all = selected.size == drafts.size
        AppTextButton({ edits.selectAll(!all) }, enabled = !saving) {
            Text(if(all) "全不选" else "全选")
        }
    }
    AppLazyColumn(Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if(drafts.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.SearchOff, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("暂无可保存的改动", style = MaterialTheme.typography.titleMedium)
                AiHint("可调整章节范围或更换词条后重试")
            }
        }
        items(drafts, key = { it.after.id }) { draft ->
            val row = draft.after
            val before = draft.before
            var evidencePage by remember { mutableIntStateOf(-1) }
            val scheme = MaterialTheme.colorScheme
            Surface(shape = appRoundedCornerShape(16.dp), color = scheme.surfaceContainerHigh, border = monochromeBorder()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppCheckbox(row.id in selected, { edits.select(row.id, it) },
                            Modifier.testTag("ai-select-${row.id}"), enabled = !saving)
                        Text(row.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        val label = when { draft.related -> "关联新增"; before == null -> "新增"; else -> "补全" }
                        Text("$label · ${row.kind.label}", style = MaterialTheme.typography.labelMedium, color = scheme.primary)
                        AppIconButton({ editing = draft }, enabled = !saving) {
                            Icon(Icons.Outlined.Edit, "修改${row.name}", Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                        }
                    }
                    if(row.original.isNotBlank() && before?.original.isNullOrBlank()) AiHint("原名 · ${row.original}")
                    val aliases = row.aliases - before?.aliases.orEmpty().toSet()
                    if(aliases.isNotEmpty()) AiHint("别名 · ${aliases.joinToString("、")}")
                    val suggestion = before?.takeIf { it.description.isNotBlank() && draft.suggestedSummary.isNotBlank() }
                    val adopted = suggestion != null && row.description != suggestion.description
                    if(suggestion != null) {
                        AiHint("原简介 · ${suggestion.description}")
                        Text(if(adopted) row.description else draft.suggestedSummary, style = MaterialTheme.typography.bodyMedium)
                    } else if(row.description.isNotBlank() && before?.description.isNullOrBlank()) {
                        Text(row.description, style = MaterialTheme.typography.bodyMedium)
                    }
                    for(link in row.relations - before?.relations.orEmpty().toSet()) {
                        val target = names[link.targetId] ?: continue
                        val suffix = if(link.targetId in allowed) "" else "（未选）"
                        Text("${link.label} · $target$suffix", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                    }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        AppTextButton({ evidencePage = if(evidencePage < 0) 0 else -1 }) {
                            FilterPanelExpandIcon(evidencePage >= 0)
                            Text(if(evidencePage >= 0) "收起原文" else "核对原文（${draft.evidence.size}）")
                        }
                        if(suggestion != null) AppTextButton({
                            edits.edit(draft, row.copy(description = if(adopted) suggestion.description else draft.suggestedSummary))
                            if(!adopted) edits.select(row.id, true)
                        }, enabled = !saving) { Text(if(adopted) "恢复原简介" else "使用 AI 简介") }
                    }
                    if(evidencePage >= 0) {
                        HorizontalDivider()
                        val from = evidencePage * 3
                        val end = minOf(from + 3, draft.evidence.size)
                        for(p in draft.evidence.subList(from, end)) AiHint("${p.source} · ${p.text}")
                        if(draft.evidence.size > 3) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            AppTextButton({ evidencePage = from / 3 - 1 }, enabled = from > 0) { Text("上一组") }
                            AiHint("${from + 1}–$end / ${draft.evidence.size}")
                            AppTextButton({ evidencePage = end / 3 }, enabled = end < draft.evidence.size) { Text("下一组") }
                        }
                    }
                }
            }
        }
        val stats = listOfNotNull(
            "跳过 ${preview.skipped} 条".takeIf { preview.skipped > 0 },
            "过滤配角 ${preview.filtered} 人".takeIf { preview.filtered > 0 },
            usage.takeIf { it.isNotBlank() },
        )
        if(stats.isNotEmpty()) item { AiHint(stats.joinToString(" · ")) }
    }
    if(drafts.isNotEmpty()) AiFooter(error) {
        AppButton({ save(changes) }, Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("ai-confirm-save"),
            enabled = !saving && changes.isNotEmpty()) {
            Text(if(saving) "正在保存" else "保存 ${changes.size} 项")
        }
    }
    editing?.let { draft ->
        AiDraftEditor(draft, names, { editing = null }) { edited ->
            edits.edit(draft, edited)
            editing = null
        }
    }
}

@Composable private fun AiDraftEditor(draft: AiDraft, names: Map<String, String>, dismiss: () -> Unit,
    apply: (ReaderReference) -> Unit) {
    val before = draft.before
    val editSummary = before?.description.isNullOrBlank() || draft.after.description != before?.description
    var row by remember { mutableStateOf(draft.after) }
    val existing = before?.aliases.orEmpty()
    var aliases by remember { mutableStateOf((row.aliases - existing.toSet()).joinToString("、")) }
    val additions = aliases.split('、', ',', '，', '\n').map { it.trim() }.filter {
        it.isNotEmpty() && !it.equals(row.name.trim(), true) && !it.equals(row.original.trim(), true)
    }
    val merged = existing + additions.filterNot { alias -> existing.any { it.equals(alias, true) } }.distinctBy { it.lowercase() }
    val valid = row.name.isNotBlank() && row.name.length <= 100 && row.original.length <= 100 &&
        row.description.length <= 2000 && merged.size <= 24 && merged.all { it.length <= 100 && it.none(Char::isISOControl) }
    AppAlertDialog(dismiss, title = { Text("修改待保存资料") }, text = {
        AppScrollColumn(contentModifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if(before == null) AppTextField(row.name, { row = row.copy(name = it) }, label = { Text("名称") }, singleLine = true)
            else Text(before.name)
            if(before == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for(kind in ReferenceKind.entries) AppSelectionChip(kind == row.kind, { row = row.copy(kind = kind) }, { Text(kind.label) })
            }
            if(before?.original.isNullOrBlank()) AppTextField(row.original, { row = row.copy(original = it) },
                label = { Text("原名") }, singleLine = true)
            AppTextField(aliases, { aliases = it }, label = { Text("新增别名，用顿号分隔") })
            if(editSummary) AppTextField(row.description, { row = row.copy(description = it) },
                label = { Text("简介") }, minLines = 2, maxLines = 5)
            for(link in row.relations - before?.relations.orEmpty().toSet()) {
                AppTextButton({ row = row.copy(relations = row.relations - link) }) {
                    Text("移除关系 · ${link.label} · ${names[link.targetId]}")
                }
            }
            if(!valid) AiError("请填写名称，名称和别名限 100 字，别名最多 24 项，简介限 2000 字")
        }
    }, confirmButton = {
        AppTextButton({ apply(row.copy(name = row.name.trim(), original = row.original.trim(), aliases = merged,
            description = if(editSummary) row.description.trim() else row.description)) }, enabled = valid) { Text("应用修改") }
    }, dismissButton = { AppTextButton(dismiss) { Text("取消") } })
}
