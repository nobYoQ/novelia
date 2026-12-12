package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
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

@Composable internal fun ReferenceEditor(request: ReferenceEdit, busy: Boolean, failure: String?, dismiss: () -> Unit,
    changed: () -> Unit, save: (ReaderReference) -> Unit) {
    var draft by remember(request) { mutableStateOf(request.draft) }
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
                AppTextField(draft.original, { update(draft.copy(original = it)) }, Modifier.fillMaxWidth().testTag("reference-original"),
                    label = { Text("原文（选填）") }, singleLine = true, isError = original.length > 100)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReferenceKind.entries.forEach { kind ->
                        FilterChip(selected = draft.kind == kind, onClick = { update(draft.copy(kind = kind)) }, label = { Text(kind.label) })
                    }
                }
                AppTextField(aliases, { aliases = it; changed() }, Modifier.fillMaxWidth().testTag("reference-aliases"),
                    label = { Text("别名，用顿号分隔") }, maxLines = 3)
                AppTextField(draft.description, { update(draft.copy(description = it)) }, Modifier.fillMaxWidth().testTag("reference-description"),
                    label = { Text("简介（选填）") }, minLines = 2, maxLines = 5, isError = draft.description.length > 2000)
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
                AppTextButton({ save(value) }, Modifier.testTag("reference-save"), enabled = !busy && name.isNotEmpty()) { Text("保存词条") }
            }
        }, dismissButton = { AppTextButton(dismiss, enabled = !busy) { Text("取消") } })
}
