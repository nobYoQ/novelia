package cc.novelia.app.ui.components.book

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.catalog.KeywordEntry
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.LocalInterfaceFaces
import cc.novelia.app.ui.theme.appControlShape
import cc.novelia.app.ui.theme.monochromeBorder

internal val WebTagMenuSize = 32.dp
private val TagInset = 10.dp
private val TagGap = 6.dp

@Composable internal fun LocalSeriesTags(tags: List<String>, labels: Map<String, String>) {
    val ordered = remember(tags) { tags.filter(String::isNotBlank).distinct() }
    if(ordered.isEmpty()) return
    SelectionContainer {
        CollapsibleTagFlow(ordered, 0, TagInset, "local-series-tags-toggle", label = { labels[it] ?: it }) { _, text ->
            Box(Modifier.heightIn(min = WebTagMenuSize).padding(horizontal = TagInset, vertical = 6.dp),
                contentAlignment = Alignment.Center) {
                Text(text, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable internal fun WebTagFlow(
    tags: List<String>,
    warnings: Set<String>,
    labels: Map<String, String>,
    onSearch: (String) -> Unit,
    more: @Composable (String) -> Unit,
) {
    CollapsibleTagFlow(tags, warnings.size, WebTagMenuSize, "web-tags-toggle",
        label = { tag -> labels[tag] ?: KeywordEntry(tag).displayTranslation.ifBlank { tag } }) { tag, text ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f, fill = false).heightIn(min = WebTagMenuSize)
                .clickable(role = Role.Button, onClickLabel = "搜索标签 $tag") { onSearch(tag) }
                .padding(start = TagInset, top = 6.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center) {
                Text(text, style = MaterialTheme.typography.labelMedium)
            }
            more(tag)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun CollapsibleTagFlow(
    tags: List<String>, minVisible: Int, endInset: Dp, toggleTag: String,
    label: (String) -> String, chipContent: @Composable (String, String) -> Unit,
) {
    if(tags.isEmpty()) return
    var expanded by rememberSaveable(tags) { mutableStateOf(false) }
    val faces = LocalInterfaceFaces.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium
    val shape = appControlShape(DefaultShapes.small)
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 只测量首行，给剩余数量预留空间。原站内容提醒始终可见，放不下时允许换行。
        val visible = with(density) {
            fun width(text: String) = measurer.measure(faces.interfaceText(text), style, softWrap = false).size.width
            var used = 0
            var count = 0
            for(tag in tags) {
                val chip = width(label(tag)) + TagInset.roundToPx() + endInset.roundToPx()
                val remaining = tags.size - count - 1
                val reserve = if(remaining == 0) 0 else TagGap.roundToPx() + width("+$remaining") + 2 * TagInset.roundToPx()
                if(used + chip + reserve > constraints.maxWidth) break
                used += chip + TagGap.roundToPx()
                count++
            }
            maxOf(1, minVisible, count)
        }
        BookExpandableContent(expanded, Modifier.testTag("book-tags-content")) { showAll ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(TagGap), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val shown = if(showAll) tags else tags.take(visible)
                shown.forEach { tag ->
                    key(tag) {
                        Surface(shape = shape, border = monochromeBorder(),
                            color = scheme.surfaceContainer, contentColor = scheme.primary) {
                            chipContent(tag, label(tag))
                        }
                    }
                }
                if(visible < tags.size) {
                    val hidden = tags.size - visible
                    val action = if(expanded) "收起标签" else "展开其余 $hidden 个标签"
                    Surface(shape = shape, border = monochromeBorder(), color = scheme.surfaceContainer, contentColor = scheme.onSurfaceVariant) {
                        Box(Modifier.testTag(toggleTag).heightIn(min = WebTagMenuSize)
                            .semantics { stateDescription = if(expanded) "标签已展开" else "标签已收起" }
                            .clickable(role = Role.Button, onClickLabel = action) { expanded = !expanded }
                            .padding(horizontal = TagInset, vertical = 6.dp), contentAlignment = Alignment.Center) {
                            DisableSelection { Text(if(expanded) "收起" else "+$hidden", style = style) }
                        }
                    }
                }
            }
        }
    }
}
