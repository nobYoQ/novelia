package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.appRoundedCornerShape

@Composable internal fun ReferenceEditor(request: ReferenceEdit, catalog: ReferenceCatalog, busy: Boolean,
    failure: String?, dismiss: () -> Unit, changed: () -> Unit, onUndo: () -> Unit, save: (ReaderReference, Boolean) -> Unit) {
    val chapter = catalog.timeline.chapter
    val isRevision = request.previous?.revisions?.containsKey(chapter) == true
    var fromHere by remember(request) { mutableStateOf(true) }
    var suggestion by remember(request) { mutableIntStateOf(0) }
    val proposals = request.suggestions
    var picking by remember(request) { mutableStateOf(false) }
    val targets = remember(request, catalog.entries) {
        catalog.entries.filter { it.id.isNotEmpty() && it.id != request.draft.id }.associateBy { it.id }
    }
    var draft by remember(request) { mutableStateOf(request.draft.copy(
        description = proposals.firstOrNull()?.text ?: request.draft.description)) }
    var aliases by remember(request) { mutableStateOf(draft.aliases.joinToString("、")) }
    val name = draft.name.trim()
    val original = draft.original.trim()
    val names = aliases.split('、', '，', ',', '\n').map { it.trim() }
        .filter { it.isNotEmpty() && !it.equals(name, true) && !it.equals(original, true) }.distinctBy { it.lowercase() }
    val value = draft.copy(name = name, original = original, aliases = names, description = draft.description.trim())
    fun update(new: ReaderReference) { draft = new; changed() }
    AppAlertDialog(onDismissRequest = { if(!busy) dismiss() },
        title = { Text(if(request.previous == null) "新建词条" else "编辑词条") },
        text = {
            AppScrollColumn(contentModifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(draft.name, { update(draft.copy(name = it)) }, Modifier.fillMaxWidth().testTag("reference-name"),
                    label = { Text("名称") }, singleLine = true, isError = name.length > 100)
                if(proposals.isNotEmpty()) {
                    AppTextField(draft.description, { update(draft.copy(description = it)) }, Modifier.fillMaxWidth().testTag("reference-description"),
                        label = { Text("简介草稿") }, minLines = 2, maxLines = 5, isError = draft.description.length > 2000)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("选自${proposals[suggestion].source}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.primary)
                        if(proposals.size > 1) AppTextButton({
                            suggestion = (suggestion + 1) % proposals.size
                            update(draft.copy(description = proposals[suggestion].text))
                        }) { Text("换一句") }
                    }
                }
                AppTextField(draft.original, { update(draft.copy(original = it)) }, Modifier.fillMaxWidth().testTag("reference-original"),
                    label = { Text("原文（选填）") }, singleLine = true, isError = original.length > 100)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReferenceKind.entries.forEach { kind ->
                        val selected = draft.kind == kind
                        val colors = MaterialTheme.colorScheme
                        Surface(selected = selected, onClick = { update(draft.copy(kind = kind)) },
                            shape = appRoundedCornerShape(10.dp),
                            color = if(selected) colors.primary else colors.surfaceContainerHigh,
                            contentColor = if(selected) colors.onPrimary else colors.onSurfaceVariant) {
                            Box(Modifier.widthIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center) {
                                Text(kind.label, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
                AppTextField(aliases, { aliases = it; changed() }, Modifier.fillMaxWidth().testTag("reference-aliases"),
                    label = { Text("别名，用顿号分隔") }, maxLines = 3)
                if(proposals.isEmpty()) AppTextField(draft.description, { update(draft.copy(description = it)) }, Modifier.fillMaxWidth().testTag("reference-description"),
                    label = { Text("简介（选填）") }, minLines = 2, maxLines = 5, isError = draft.description.length > 2000)
                if(isRevision) {
                    AppTextButton(onUndo, enabled = !busy) { Text("撤回本章更新") }
                } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = fromHere, onClick = { fromHere = true }, label = { Text("从本章起") })
                    val global = request.previous == null || request.previous.sinceChapter == chapter
                    FilterChip(selected = !fromHere, onClick = { fromHere = false },
                        label = { Text(if(global) "全书可见" else "修改原版本") })
                }
                draft.relations.forEach { link ->
                    val other = targets[link.targetId] ?: return@forEach
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${link.label} · ${other.name}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        AppIconButton({ update(draft.copy(relations = draft.relations - link)) }) {
                            Icon(Icons.Outlined.Close, "移除与${other.name}的关系")
                        }
                    }
                }
                AppTextButton({ picking = true }, Modifier.testTag("add-reference-relation")) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Text("添加关系")
                }
                draft.quotes.forEach { quote ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(quote.chapterTitle.ifBlank { "摘录" }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(quote.text, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                        AppIconButton({ update(draft.copy(quotes = draft.quotes - quote)) }) {
                            Icon(Icons.Outlined.Close, "移除摘录")
                        }
                    }
                }
            }
        }, confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if(failure != null) Text(failure, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                AppTextButton({ save(value, fromHere) }, Modifier.testTag("reference-save"), enabled = !busy && name.isNotEmpty()) { Text("保存词条") }
            }
        }, dismissButton = { AppTextButton(dismiss, enabled = !busy) { Text("取消") } })
    if(picking) ReferenceRelationPicker(name, targets.values.toList(), draft.relations, { picking = false }) { link ->
        update(draft.copy(relations = draft.relations + link))
        picking = false
    }
}

@Composable private fun ReferenceRelationPicker(name: String, targets: List<ReaderReference>, existing: List<ReferenceRelation>,
    dismiss: () -> Unit, add: (ReferenceRelation) -> Unit) {
    var query by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<ReaderReference?>(null) }
    var label by remember { mutableStateOf("") }
    val selected = target
    val link = selected?.let { ReferenceRelation(it.id, label.trim()) }
    val duplicate = link != null && link in existing
    AppAlertDialog(onDismissRequest = dismiss, title = { Text("添加关系") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if(selected == null && targets.isEmpty()) {
                Text("请先在本卷保存另一个词条，再添加关系。")
            } else if(selected == null) {
                AppTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("查找本卷词条") })
                val filtered = remember(query, targets) {
                    targets.filter { row -> row.names.any { it.contains(query.trim(), ignoreCase = true) } }
                }
                AppLazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp), fillHeight = false) {
                    if(filtered.isEmpty()) item { Text("没有匹配的词条") }
                    items(filtered, key = { it.id }) { row ->
                        Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = { target = row })
                            .padding(vertical = 12.dp)) {
                            Text(row.name, style = MaterialTheme.typography.titleMedium)
                            val hint = row.original.ifBlank { row.description }
                            if(hint.isNotEmpty()) Text(hint, style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else {
                Text("${selected.name} 是 ${name.ifBlank { "该词条" }} 的…", style = MaterialTheme.typography.bodyLarge)
                AppTextField(label, { label = it.take(40) }, Modifier.fillMaxWidth().testTag("reference-relation-label"),
                    singleLine = true, label = { Text("关系") }, placeholder = { Text("例如，导师、姐姐、所属组织") }, isError = duplicate)
                if(duplicate) Text("这条关系已经存在", color = MaterialTheme.colorScheme.error)
                AppTextButton({ target = null }) { Text("重新选择") }
            }
        }
    }, confirmButton = {
        if(link != null) AppTextButton({ add(link) }, enabled = link.label.isNotEmpty() && !duplicate) { Text("添加") }
    }, dismissButton = { AppTextButton(dismiss) { Text("取消") } })
}
