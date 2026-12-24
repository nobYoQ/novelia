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
import androidx.compose.ui.text.style.TextAlign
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
    private val byId = drafts.indices.associateBy { drafts[it].after.id }
    private val ids = byId.keys
    var selected by mutableStateOf(ids.filter(changes::isSelected).toSet())
        private set

    fun select(id: String, checked: Boolean) {
        if(checked == (id in selected)) return
        changes.select(id, checked)
        selected = if(checked) selected + id else selected - id
    }

    fun selectAll(checked: Boolean) {
        ids.forEach { changes.select(it, checked) }
        selected = if(checked) ids else emptySet()
    }

    fun edit(draft: AiDraft, row: ReaderReference) {
        changes.record(draft.after, row)
        drafts[byId.getValue(row.id)] = draft.copy(after = row)
    }

    fun name(id: String) = byId[id]?.let { drafts[it].after.name }

    /** 预览统计和提交共用同一份差异，现有目标即使没有勾选也可以被引用。 */
    fun pending(existing: Set<String>): List<AiDraft> {
        val checked = selected
        if(checked.isEmpty()) return emptyList()
        fun allowed(link: ReferenceRelation) = link.targetId in existing || link.targetId in checked
        return drafts.mapNotNull { draft ->
            val row = draft.after
            if(row.id !in checked) return@mapNotNull null
            val next = if(row.relations.all(::allowed)) draft
                else draft.copy(after = row.copy(relations = row.relations.filter(::allowed)))
            next.takeIf { it.before != it.after }
        }
    }
}

@Composable internal fun ColumnScope.ReferenceAiReview(
    preview: AiPreview, entries: List<ReaderReference>, usage: String, error: String?, saving: Boolean,
    edits: AiReviewEdits = remember(preview) { AiReviewEdits(preview) },
    partial: String? = null, resume: () -> Unit = {},
    save: (List<AiDraft>) -> Unit,
) {
    val drafts = edits.drafts
    val selected = edits.selected
    var editing by remember(edits) { mutableStateOf<AiDraft?>(null) }
    val existing = remember(entries) { entries.filter { it.id.isNotEmpty() }.associate { it.id to it.name } }
    val name: (String) -> String? = remember(edits, existing) { { id -> edits.name(id) ?: existing[id] } }
    val changes by remember(edits, existing) { derivedStateOf { edits.pending(existing.keys) } }
    val added = remember(changes) { changes.count { it.before == null } }
    val side = Modifier.padding(horizontal = 20.dp)
    if(partial != null) {
        Text(partial, side.testTag("ai-partial-review"), color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelLarge)
    }
    if(drafts.isNotEmpty()) Row(side, verticalAlignment = Alignment.CenterVertically) {
        Text("新增 $added · 补全 ${changes.size - added}",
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
                AiHint(if(partial == null) "可调整章节范围或更换词条后重试" else "可返回进度继续整理")
            }
        }
        items(drafts, key = { it.after.id }) { draft ->
            val id = draft.after.id
            AiDraftCard(draft, id in selected, saving, name,
                allowed = { it in existing || it in edits.selected },
                select = { edits.select(id, it) }, edit = { editing = draft },
                updateSummary = { description ->
                    edits.edit(draft, draft.after.copy(description = description))
                    if(description != (draft.before ?: draft.inherited)?.description) edits.select(id, true)
                })
        }
        val stats = listOfNotNull(
            "跳过 ${preview.skipped} 条".takeIf { preview.skipped > 0 },
            "过滤配角 ${preview.filtered} 人".takeIf { preview.filtered > 0 },
            usage.takeIf { it.isNotBlank() },
        )
        if(stats.isNotEmpty()) item { AiHint(stats.joinToString(" · ")) }
    }
    if(drafts.isNotEmpty()) AiFooter(error) {
        if(changes.isEmpty() && error == null) {
            AiHint(if(selected.isEmpty()) "请勾选要保存的词条" else "所选词条没有改动，可采用建议或编辑后保存")
        }
        val confirm = Modifier.heightIn(min = 50.dp).testTag("ai-confirm-save")
        val enabled = !saving && changes.isNotEmpty()
        if(partial == null) {
            AppButton({ save(changes) }, confirm.fillMaxWidth(), enabled = enabled) {
                Text(if(saving) "正在保存" else "保存 ${changes.size} 项")
            }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val padding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            AppOutlinedButton({ save(changes) }, confirm.weight(1.35f), enabled = enabled, contentPadding = padding) {
                Text(if(saving) "正在保存" else "保存 ${changes.size} 项并结束", textAlign = TextAlign.Center)
            }
            AppButton(resume, Modifier.weight(1f).heightIn(min = 50.dp).testTag("ai-resume-review"),
                enabled = !saving, contentPadding = padding) { Text("继续整理", textAlign = TextAlign.Center) }
        }
    }
    editing?.let { draft ->
        AiDraftEditor(draft, name, { editing = null }) { edited ->
            edits.edit(draft, edited)
            editing = null
        }
    }
}

private fun String.withFact(fact: String): String? {
    if(fact.isBlank() || fact in this) return null
    val original = trimEnd()
    val separator = if(original.isEmpty() || original.last() in "。！？!?；;….") "" else "。"
    return original + separator + fact
}

@Composable private fun AiDraftCard(
    draft: AiDraft, selected: Boolean, saving: Boolean, name: (String) -> String?, allowed: (String) -> Boolean,
    select: (Boolean) -> Unit, edit: () -> Unit, updateSummary: (String) -> Unit,
) {
    val row = draft.after
    val before = draft.before ?: draft.inherited
    val original = before?.description.orEmpty()
    val changed = original.isNotBlank() && row.description != original
    val suggestion = draft.suggestedSummary.takeIf { it.isNotBlank() && original.isNotBlank() }
    val facts = draft.factEvidence
    // 单条事实和整卡的简介、出处都相同时，只保留一处原文入口。
    val single = facts.singleOrNull()
    val showFacts = facts.isNotEmpty() && (single == null || single.text != (suggestion ?: row.description)
        || single.passages != draft.evidence)
    var showingSource by remember { mutableStateOf(false) }
    var showingFacts by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Surface(shape = appRoundedCornerShape(16.dp), color = scheme.surfaceContainerHigh, border = monochromeBorder()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppCheckbox(selected, select, Modifier.testTag("ai-select-${row.id}"), enabled = !saving)
                Text(row.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                val label = when {
                    draft.inherited != null -> "前卷复制"
                    draft.related -> "关联新增"
                    draft.before == null -> "新增"
                    else -> "补全"
                }
                Text("$label · ${row.kind.label}", style = MaterialTheme.typography.labelMedium, color = scheme.primary)
                AppIconButton(edit, enabled = !saving) {
                    Icon(Icons.Outlined.Edit, "修改${row.name}", Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                }
            }
            draft.inherited?.inheritedFrom?.let { AiHint("来自《$it》，保存为本卷词条") }
            if(row.original.isNotBlank() && draft.before?.original.isNullOrBlank()) AiHint("原名 · ${row.original}")
            val aliases = row.aliases - draft.before?.aliases.orEmpty().toSet()
            if(aliases.isNotEmpty()) AiHint("别名 · ${aliases.joinToString("、")}")
            if(original.isNotBlank()) {
                AiHint("原简介 · $original")
                if(changed) {
                    AiHint(if(row.description.isBlank()) "保存时将清空简介" else "待保存简介")
                } else if(suggestion != null) AiHint("AI 建议 · 当前保留原简介")
            }
            val description = if(changed || original.isBlank()) row.description else suggestion
            if(!description.isNullOrBlank()) Text(description, style = MaterialTheme.typography.bodyMedium)
            for(link in row.relations - before?.relations.orEmpty().toSet()) {
                val target = name(link.targetId) ?: continue
                val suffix = if(allowed(link.targetId)) "" else "（未选）"
                Text("${link.label} · $target$suffix", style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                if(changed) {
                    AppTextButton({ updateSummary(original) }, enabled = !saving) { Text("恢复原简介") }
                } else if(suggestion != null) {
                    AppTextButton({ updateSummary(suggestion) }, enabled = !saving) { Text("使用 AI 简介") }
                    AiAppendButton(row.description, suggestion, saving, updateSummary)
                }
                if(draft.evidence.isNotEmpty()) AppTextButton({
                    showingSource = !showingSource
                    showingFacts = false
                }) {
                    FilterPanelExpandIcon(showingSource)
                    Text(if(showingSource) "收起原文" else "核对原文（${draft.evidence.size}）")
                }
                if(showFacts) AppTextButton({
                    showingFacts = !showingFacts
                    showingSource = false
                }) {
                    FilterPanelExpandIcon(showingFacts)
                    Text(if(showingFacts) "收起事实" else "逐条核对（${facts.size}）")
                }
            }
            if(showingSource) {
                HorizontalDivider()
                AiEvidence(draft.evidence)
            }
            if(showFacts && showingFacts) AiFactReview(facts, row.description, saving, updateSummary)
        }
    }
}

@Composable private fun AiAppendButton(description: String, fact: String, saving: Boolean,
    append: (String) -> Unit, label: String = "追加到简介") {
    val next = remember(description, fact) { description.withFact(fact) }
    when {
        next == null -> AiHint("简介已包含")
        next.length > 2000 -> AiHint("追加后超过 2000 字，请手动编辑")
        else -> AppTextButton({ append(next) }, enabled = !saving) { Text(label) }
    }
}

@Composable private fun AiFactReview(
    facts: List<AiEvidenceFact>, description: String, saving: Boolean, updateSummary: (String) -> Unit,
) {
    var index by remember(facts) { mutableIntStateOf(0) }
    val fact = facts[index]
    HorizontalDivider()
    if(facts.size > 1) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        AppTextButton({ if(index > 0) index-- }, enabled = index > 0) { Text("上一条") }
        AiHint("${index + 1} / ${facts.size}")
        AppTextButton({ if(index < facts.lastIndex) index++ }, enabled = index < facts.lastIndex) { Text("下一条") }
    }
    Text(fact.text, style = MaterialTheme.typography.bodyMedium)
    AiAppendButton(description, fact.text, saving, updateSummary, "追加这条")
    key(index) { AiEvidence(fact.passages) }
}

@Composable private fun AiEvidence(passages: List<AiPassage>) {
    var page by remember(passages) { mutableIntStateOf(0) }
    val from = page * 3
    val end = minOf(from + 3, passages.size)
    for(p in passages.subList(from, end)) AiHint("${p.location} · ${p.text}")
    if(passages.size > 3) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        AppTextButton({ page = from / 3 - 1 }, enabled = from > 0) { Text("上一组") }
        AiHint("${from + 1}–$end / ${passages.size}")
        AppTextButton({ page = end / 3 }, enabled = end < passages.size) { Text("下一组") }
    }
}

@Composable private fun AiDraftEditor(draft: AiDraft, name: (String) -> String?, dismiss: () -> Unit,
    apply: (ReaderReference) -> Unit) {
    val before = draft.before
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
            if(draft.suggestedSummary.isNotBlank() && row.description != draft.suggestedSummary) {
                AiHint("AI 建议 · ${draft.suggestedSummary}")
            }
            AppTextField(row.description, { row = row.copy(description = it) },
                label = { Text("简介") }, minLines = 2, maxLines = 5)
            for(link in row.relations - before?.relations.orEmpty().toSet()) {
                AppTextButton({ row = row.copy(relations = row.relations - link) }) {
                    Text("移除关系 · ${link.label} · ${name(link.targetId)}")
                }
            }
            if(!valid) AiError("请填写名称，名称和别名限 100 字，别名最多 24 项，简介限 2000 字")
        }
    }, confirmButton = {
        AppTextButton({ apply(row.copy(name = row.name.trim(), original = row.original.trim(), aliases = merged,
            description = if(row.description == draft.after.description) row.description else row.description.trim())) },
            enabled = valid) { Text("应用修改") }
    }, dismissButton = { AppTextButton(dismiss) { Text("取消") } })
}
