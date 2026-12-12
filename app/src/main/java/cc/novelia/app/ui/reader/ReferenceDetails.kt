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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.*
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.appRoundedCornerShape
import kotlinx.coroutines.*

private data class HistoryState(val result: ReferenceHistory? = null, val first: ReferenceHit? = null, val error: String? = null)

@Composable private fun rememberHistory(c: AppController, ref: BookRef, at: ReferenceWindow,
    settings: ReaderSettings, catalog: ReferenceCatalog, item: ReaderReference): HistoryState {
    val state by produceState(HistoryState(), at, item, catalog.toc, catalog.earlier, settings) {
        value = HistoryState()
        val binding = c.session.capture()
        val generation = c.store.chapterGeneration(ref)
        try {
            val result = withContext(Dispatchers.Default) {
                referenceHistory(at, catalog.toc, item.names, settings, earlier = catalog.earlier,
                    volumeToc = { book -> withContext(Dispatchers.IO) { c.referenceToc(book) } },
                    loadEarlier = { book, chapter ->
                        withContext(Dispatchers.IO) {
                            ensureActive()
                            c.session.ensureCurrent(binding)
                            try { c.store.documentChapter(book.id, chapter).toReaderChapter() }
                            catch(e: CancellationException) { throw e }
                            catch(_: Exception) { null }
                        }
                    }, load = { id ->
                        withContext(Dispatchers.IO) {
                            ensureActive()
                            c.session.ensureCurrent(binding)
                            check(c.store.chapterGeneration(ref) == generation)
                            if(ref.isLocal) c.store.documentChapter(ref.id, id).toReaderChapter()
                            else c.store.cachedChapter(ref, id)
                        }
                    }, onFirst = { first ->
                        withContext(Dispatchers.Main.immediate) { value = HistoryState(first = first) }
                    })
            }
            c.session.ensureCurrent(binding)
            check(c.store.chapterGeneration(ref) == generation)
            value = HistoryState(result)
        } catch(e: CancellationException) { throw e }
        catch(_: Exception) { value = HistoryState(error = "无法读取前文，请检查本地文件或缓存") }
    }
    return state
}

@Composable internal fun ColumnScope.ReferenceDetails(c: AppController, ref: BookRef, at: ReferenceWindow, settings: ReaderSettings,
    catalog: ReferenceCatalog, item: ReaderReference, onCreate: () -> Unit, onAttach: (() -> Unit)?,
    onRelated: (ReaderReference) -> Unit, onSuggest: (List<ReferenceSuggestion>) -> Unit) {
    val history = rememberHistory(c, ref, at, settings, catalog, item)
    val links = remember(item, catalog.entries) { item.connections(catalog.entries) }
    var allLinks by remember { mutableStateOf(false) }
    val suggestions = remember(history.result) { history.result?.suggestions().orEmpty() }
    val result = history.result
    val hits = result?.hits ?: listOfNotNull(history.first)
    var more by remember { mutableStateOf(false) }
    var showAllQuotes by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    AppLazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), fillHeight = false,
        listModifier = Modifier.testTag("reference-detail"), verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(item.name, Modifier.weight(1f, fill = false).testTag("reference-title"),
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    if(!item.isNew) Surface(shape = appRoundedCornerShape(8.dp), color = scheme.secondaryContainer) {
                        Text(if(item.id.isBlank() && item.inheritedFrom == null) "本地术语" else item.kind.label,
                            Modifier.padding(horizontal = 9.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                    }
                }
                item.inheritedFrom?.let { title ->
                    Text("来自《$title》", color = scheme.primary, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val names = item.names.drop(1)
                if(names.isNotEmpty()) Text(names.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant)
                if(item.description.isNotBlank()) Text(item.description, style = MaterialTheme.typography.bodyLarge)
                if(item.isNew) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppTextButton(onCreate, contentPadding = PaddingValues(horizontal = 2.dp)) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Text("新建词条")
                    }
                    if(onAttach != null) AppTextButton(onAttach) { Text("关联已有词条") }
                }
            }
        }
        if(links.isNotEmpty()) item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (if(allLinks) links else links.take(3)).forEach { link ->
                    val label = if(link.incoming) "${link.other.name}的${link.label}" else "${link.label} · ${link.other.name}"
                    AssistChip(onClick = { onRelated(link.other) }, label = {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }, trailingIcon = { Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp)) })
                }
                if(links.size > 3) AppTextButton({ allLinks = !allLinks }) { Text(if(allLinks) "收起" else "全部关系 (${links.size})") }
            }
        }
        if(item.quotes.isNotEmpty()) {
            item { Text("我的摘录", style = MaterialTheme.typography.titleSmall, color = scheme.primary) }
            items(if(showAllQuotes) item.quotes else item.quotes.take(1)) { quote ->
                ReferencePassage(quote.chapterTitle.ifBlank { "摘录" }, quote.text, quote.text, null)
            }
            if(item.quotes.size > 1) item {
                AppTextButton({ showAllQuotes = !showAllQuotes }) { Text(if(showAllQuotes) "收起摘录" else "查看全部 ${item.quotes.size} 条摘录") }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.History, null, Modifier.size(18.dp), tint = scheme.primary)
                Text("最近出现", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = scheme.primary)
                if(suggestions.isNotEmpty()) AppTextButton({ onSuggest(suggestions) }, Modifier.testTag("reference-suggest")) {
                    Text("提取简介")
                }
            }
            if(result == null && history.error == null) AppLinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        }
        items(if(more) hits else hits.take(2)) { hit ->
            ReferencePassage(hit.title, hit.snippet, hit.context, hit.matched)
        }
        if(hits.size > 2) item {
            AppTextButton({ more = !more }, Modifier.fillMaxWidth()) {
                Text(if(more) "收起前文" else "查看更多出现记录（${hits.size}）")
                Icon(if(more) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            }
        }
        val note = history.error ?: result?.let {
            buildList {
                if(!ref.isLocal) add("仅本章和缓存")
                if(hits.isEmpty()) add("可查的前文中没有匹配")
                if(!it.hasDirectory) add("缺少目录，仅查看本章")
                if(it.missing > 0) add("${it.missing} 项不可用")
                if(it.limited) add("已达检索上限，仅展示最近的结果")
            }.joinToString(" · ")
        }
        if(!note.isNullOrEmpty()) item { Text(note, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable private fun ReferencePassage(title: String, snippet: String, full: String, match: String?) {
    var expanded by remember(full) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val body = if(expanded) full else snippet
    val styled = remember(body, match, colors.primary) {
        buildAnnotatedString {
            append(body)
            if(!match.isNullOrBlank()) {
                var start = body.indexOf(match, ignoreCase = true)
                while(start >= 0) {
                    addStyle(SpanStyle(color = colors.primary, fontWeight = FontWeight.SemiBold), start, start + match.length)
                    start = body.indexOf(match, start + match.length, ignoreCase = true)
                }
            }
        }
    }
    Surface(onClick = { expanded = !expanded }, shape = appRoundedCornerShape(18.dp), color = colors.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = colors.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(if(expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    if(expanded) "收起上下文" else "展开上下文", Modifier.size(20.dp))
            }
            Text(styled, style = MaterialTheme.typography.bodyMedium,
                maxLines = if(expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
        }
    }
}
