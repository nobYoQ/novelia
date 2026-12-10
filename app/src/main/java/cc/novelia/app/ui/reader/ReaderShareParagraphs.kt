package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.annotationLabel
import cc.novelia.app.reader.annotationSource
import cc.novelia.app.ui.components.base.AppButton
import cc.novelia.app.ui.components.base.AppCheckbox
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.ui.components.base.AppTextButton

internal data class ParagraphShareStart(val index: Int, val text: String, val source: String, val occurrence: Int,
    val additional: Map<Int, String> = emptyMap())
internal data class ShareableParagraph(val index: Int, val text: String, val version: String)

// 使用正文列表中的位置判断间隔。本地双语段可能占用多个源段号。
internal inline fun <T> paragraphCardText(paragraphs: List<T>, excerpt: (T) -> String?) = buildString {
    var previousPosition = -1
    paragraphs.forEachIndexed { position, paragraph ->
        val text = excerpt(paragraph) ?: return@forEachIndexed
        if (previousPosition >= 0) {
            append(if (position == previousPosition + 1) "\n\n" else "\n\n…\n\n")
        }
        append(text)
        previousPosition = position
    }
}

internal fun shareableParagraphs(versions: List<ReadingParagraph>, visible: List<ReadingParagraph>, start: ParagraphShareStart,
    checkCancelled: () -> Unit): List<ShareableParagraph> {
    val visibleByIndex = visible.associateBy(ReadingParagraph::index)
    return versions.mapNotNull { paragraph ->
        checkCancelled()
        if (paragraph.imageUrl != null || paragraph.localImageId != null) return@mapNotNull null
        val matching = paragraph.parts.filter { annotationSource(it) == start.source }.getOrNull(start.occurrence)
        val part = matching ?: visibleByIndex[paragraph.index]?.parts?.firstOrNull() ?: paragraph.parts.firstOrNull()
        val text = if (paragraph.index == start.index) start.text else start.additional[paragraph.index] ?: part?.text.orEmpty()
        if (part == null || part.source == "插图" || text.isBlank()) null
        else ShareableParagraph(paragraph.index, text, annotationLabel(part, if (matching != null) start.occurrence else 0))
    }
}

@Composable internal fun ReaderShareParagraphs(paragraphs: List<ShareableParagraph>?, start: ParagraphShareStart,
    onDismiss: () -> Unit, onPreview: (String) -> Unit) {
    var selected by remember(start) { mutableStateOf(start.additional.keys + start.index) }
    ReaderSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.8f).padding(horizontal = 20.dp)) {
            Text("选择要分享的段落", style = MaterialTheme.typography.titleLarge)
            Text("勾选的段落会按正文顺序生成一张长图。", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            if (paragraphs == null) {
                Text("正在整理本章段落…", Modifier.weight(1f))
            } else {
                val scroll = rememberLazyListState(paragraphs.indexOfFirst { it.index == start.index }.coerceAtLeast(0))
                AppLazyColumn(Modifier.weight(1f).testTag("share-paragraphs"), state = scroll) {
                    items(paragraphs, key = { it.index }) { paragraph ->
                        val checked = paragraph.index in selected
                        Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = {
                            selected = if (it) selected + paragraph.index else selected - paragraph.index
                        }).padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            AppCheckbox(checked, null)
                            Column(Modifier.weight(1f)) {
                                Text("第 ${paragraph.index + 1} 段 · ${paragraph.version}", style = MaterialTheme.typography.labelMedium)
                                Text(paragraph.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End) {
                AppTextButton(onDismiss) { Text("取消") }
                AppButton(onClick = {
                    val text = paragraphCardText(paragraphs.orEmpty()) { if (it.index in selected) it.text else null }
                    if (text.isNotBlank()) onPreview(text)
                }, enabled = paragraphs?.any { it.index in selected } == true) { Text("预览 · ${selected.size} 段") }
            }
        }
    }
}
