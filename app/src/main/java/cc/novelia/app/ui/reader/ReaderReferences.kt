package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.model.*
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.appRoundedCornerShape
import kotlinx.coroutines.*

internal data class ReferenceEdit(val previous: ReaderReference?, val draft: ReaderReference,
    val suggestions: List<ReferenceSuggestion> = emptyList())

@Composable internal fun ReaderReferenceSheet(c: AppController, ref: BookRef, at: ReferenceWindow,
    settings: ReaderSettings, toc: List<TocItem>, resumeAi: Boolean = false, dismiss: () -> Unit) {
    val state by c.store.state.collectAsStateWithLifecycle()
    val result by produceState<ReferenceCatalog?>(null, ref, at, toc, state.books, state.readerReferences, state.localGlossaries,
        state.glossaryDrafts, state.personalGlossaries, state.downloadLinks) {
        value = c.referenceCatalog(state, ref, toc, at.chapterId, at.sourceParagraph, at.selection)
    }
    ReaderSheet(dismiss) {
        // 弹层锚点只取决于可用视口，不随分类、搜索结果或空列表改变。
        Column(Modifier.fillMaxWidth().fillMaxHeight(if(appReducedMotion()) 1f else .8f).testTag("reference-panel")) {
            val catalog = result
            if(catalog == null) AppLinearProgressIndicator(Modifier.fillMaxWidth())
            else ReferenceContent(c, ref, at, settings, catalog, resumeAi, dismiss)
        }
    }
}

@Composable private fun ColumnScope.ReferenceContent(c: AppController, ref: BookRef, at: ReferenceWindow, settings: ReaderSettings,
    catalog: ReferenceCatalog, resumeAi: Boolean, dismiss: () -> Unit) {
    val entries = catalog.entries
    val timeline = catalog.timeline
    val trail = remember(at) { mutableStateListOf<String>() }
    val quote = at.selection
    val direct = remember(at) { at.direct?.let { picked -> entries.firstOrNull {
        if(picked.id.isNotBlank()) it.id == picked.id else it.id.isBlank() && it.name == picked.name && it.original == picked.original
    } } }
    val initial = remember(at) { if(at.query.isBlank() || direct != null) emptyList() else entries.filter { it.matches(at.query) } }
    var focus by remember(at) { mutableStateOf(when {
        direct != null -> direct
        at.query.isEmpty() || initial.size > 1 -> null
        else -> initial.singleOrNull() ?: ReaderReference(name = at.query)
    }) }
    var query by remember(at) { mutableStateOf(if(initial.size > 1) at.query else "") }
    var category by remember(at) { mutableStateOf(ReferenceCategory.All) }
    var attaching by remember(at) { mutableStateOf(direct == null && quote != null && at.query.isBlank()) }
    var asAlias by remember(at) { mutableStateOf(at.query.isNotBlank()) }
    var edit by remember(at) { mutableStateOf<ReferenceEdit?>(null) }
    val task = c.referenceAiTask(ref)
    var organizing by remember(at) { mutableStateOf(resumeAi && task != null) }
    var deleting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val item = focus?.let { selected ->
        if(selected.id.isBlank()) selected else entries.firstOrNull { it.id == selected.id } ?: selected
    }
    val looking = !attaching && item != null
    val filter = query.trim()
    val rows = rememberReferenceRows(entries, at, settings, if(attaching) ReferenceCategory.All else category, filter)
    val list = remember(rows.category, filter) { LazyListState() }
    if(organizing) {
        ReferenceAiPanel(c, ref, at, settings, catalog, item, dismiss = { organizing = false }, minimize = dismiss,
            saved = { updated ->
                organizing = false
                focus = updated
                if(updated == null) {
                    trail.clear()
                    category = ReferenceCategory.All
                    query = ""
                    list.requestScrollToItem(0)
                }
                c.message("已保存所选词条")
            })
        return
    }
    fun save(previous: ReaderReference?, next: ReaderReference?) {
        if(busy) return
        busy = true
        failure = null
        scope.launch {
            try {
                require(c.store.recoveryIssue.value == null) { "请先恢复本地资料" }
                var result: ReaderReference? = null
                c.store.updateAndFlush { library ->
                    val updated = library.updateReference(ref, previous, next, timeline::latest)
                    if(next != null) {
                        val saved = updated.readerReferences.getValue(ref.key)
                        result = if(previous?.id.isNullOrBlank()) saved.first() else saved.first { it.id == previous?.id }
                    }
                    updated
                }
                edit = null
                attaching = false
                focus = result?.let(timeline::project)
                if(result == null) { query = ""; trail.clear() }
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { failure = e.friendlyMessage() }
            finally { busy = false }
        }
    }
    fun openEditor(previous: ReaderReference?, draft: ReaderReference, suggestions: List<ReferenceSuggestion> = emptyList()) {
        failure = null
        val stored = previous?.let { catalog.stored(it) }
        if(previous != null && previous.id.isNotBlank() && stored == null) { failure = "资料更新中，请重试"; return }
        edit = ReferenceEdit(stored, draft, suggestions)
    }
    fun newEntry() {
        val name = if(attaching) "" else item?.name ?: query.trim()
        openEditor(null, ReaderReference(name = name, quotes = if(attaching) listOfNotNull(quote) else emptyList()))
    }
    fun pick(entry: ReaderReference) {
        if(!attaching || quote == null) { focus = entry; return }
        if(asAlias) {
            if(entry.matches(at.query)) { failure = "这已是该词条的名称"; return }
            openEditor(entry, entry.copy(aliases = entry.aliases + at.query))
        } else {
            if(entry.quotes.any { it.sameSelection(quote) }) { failure = "这段文字已收录"; return }
            openEditor(entry, entry.copy(quotes = listOf(quote) + entry.quotes))
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if(looking || attaching) AppIconButton({
            failure = null
            if(attaching && item != null) attaching = false
            else if(trail.isNotEmpty()) {
                val id = trail.removeAt(trail.lastIndex)
                focus = entries.firstOrNull { it.id == id }
            } else { attaching = false; focus = null }
        }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, if(attaching && item != null || trail.isNotEmpty()) "返回速查" else "词条列表") }
        else Spacer(Modifier.width(10.dp))
        Text(when {
            attaching -> "关联词条"
            looking -> "速查"
            else -> "角色与术语"
        }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if(!attaching && task == null) {
            if(looking) AppTextButton({ organizing = true }, Modifier.testTag("reference-ai"), enabled = !busy) {
                Text("AI 补全")
            } else AppIconButton({ organizing = true }, Modifier.testTag("reference-ai"), enabled = !busy) {
                Icon(Icons.Outlined.AutoAwesome, "词条助手")
            }
        }
        if(looking && !item.isNew) {
            AppIconButton({ openEditor(item, item) }) { Icon(Icons.Outlined.Edit, "编辑词条") }
            if(item.id.isNotEmpty()) AppIconButton({ deleting = true }) { Icon(Icons.Outlined.DeleteOutline, "删除速查资料") }
        } else if(!looking) AppIconButton(::newEntry) { Icon(Icons.Outlined.Add, if(attaching) "新建并摘录" else "新建词条") }
        if(!appReducedMotion()) AppIconButton(dismiss) { Icon(Icons.Outlined.Close, "关闭速查") }
    }
    if(task != null && !attaching && !busy) {
        ReferenceAiTaskEntry(task, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) { organizing = true }
    }
    if(failure != null && edit == null) Text(failure.orEmpty(), Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error)
    if(looking) {
        key(item, at) {
            ReferenceDetails(c, ref, at, settings, catalog, item, onCreate = ::newEntry,
                onRelated = { target ->
                    val index = trail.indexOf(target.id)
                    if(index < 0) trail.add(item.id)
                    else while(trail.size > index) trail.removeAt(trail.lastIndex)
                    focus = target
                },
                onSuggest = { options -> openEditor(item, item, options) },
                onAttach = if(quote != null && item.isNew && item.name == at.query) ({
                    query = ""; failure = null; attaching = true
                }) else null)
        }
    } else {
        if(attaching && quote != null) {
            Text(quote.text, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if(at.query.isNotBlank()) Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppFilterChip(selected = asAlias, onClick = { asAlias = true; failure = null }, label = { Text("设为别名") })
                AppFilterChip(selected = !asAlias, onClick = { asAlias = false; failure = null }, label = { Text("保存为摘录") })
            }
        }
        ReferenceList(rows, list, entries.isEmpty(), query, { query = it; failure = null }, { category = it }, attaching,
            onPick = ::pick, onSearch = { focus = ReaderReference(name = query.trim()) }, onNew = ::newEntry)
    }
    edit?.let { request ->
        val previous = request.previous
        ReferenceEditor(request, catalog, busy, failure, { edit = null; failure = null }, { failure = null }) { draft ->
            save(previous, timeline.record(previous, draft))
        }
    }
    if(deleting && item != null) ConfirmDialog("删除速查资料？",
        "删除「${item.name}」的资料、摘录和相关关系。本地术语表会保留。", { deleting = false }, "删除") {
        deleting = false
        catalog.stored(item)?.let { save(it, null) }
    }
}

internal val ReaderReference.isNew get() = id.isBlank() && original.isBlank() && inheritedFrom == null

private enum class ReferenceCategory(val label: String) {
    All("全部"), Chapter("本章"), People("角色"), Other("其他"),
}

private data class ReferenceRows(val category: ReferenceCategory, val items: List<ReaderReference>)

/** 切换时保留上一次完整结果，分类选中态与新列表在同一帧更新。本章只在首次选中时扫描。 */
@Composable private fun rememberReferenceRows(entries: List<ReaderReference>, at: ReferenceWindow, settings: ReaderSettings,
    category: ReferenceCategory, filter: String): ReferenceRows {
    val cached = remember(entries, at, settings) { mutableMapOf<ReferenceCategory, List<ReaderReference>>() }
    var rows by remember(entries, at, settings) { mutableStateOf(ReferenceRows(ReferenceCategory.All, entries)) }
    LaunchedEffect(entries, at, settings, category, filter) {
        val matches = if(filter.isNotEmpty()) withContext(Dispatchers.Default) {
            entries.filter { row ->
                ensureActive()
                row.names.any { it.contains(filter, ignoreCase = true) }
            }
        } else cached.getOrPut(category) {
            when(category) {
                ReferenceCategory.All -> entries
                ReferenceCategory.Chapter -> withContext(Dispatchers.Default) { chapterReferences(entries, at.before(settings)) }
                ReferenceCategory.People -> withContext(Dispatchers.Default) { entries.filter { it.kind == ReferenceKind.Person } }
                ReferenceCategory.Other -> withContext(Dispatchers.Default) { entries.filterNot { it.kind == ReferenceKind.Person } }
            }
        }
        rows = ReferenceRows(category, matches)
    }
    return rows
}

@Composable private fun ColumnScope.ReferenceList(rows: ReferenceRows, list: LazyListState, noEntries: Boolean,
    query: String, search: (String) -> Unit, select: (ReferenceCategory) -> Unit, attaching: Boolean,
    onPick: (ReaderReference) -> Unit, onSearch: () -> Unit, onNew: () -> Unit) {
    val filter = query.trim()
    Column(Modifier.fillMaxWidth().weight(1f).imePadding()) {
        AppTextField(query, { search(it.take(100)) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
            .testTag("reference-search"), singleLine = true, placeholder = { Text("搜索名称、原文或别名") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = searchClearIcon(query, { search("") }, description = "清空关键词"))
        if(!attaching && filter.isBlank()) {
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp).testTag("reference-categories"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for(option in ReferenceCategory.entries) {
                    AppFilterChip(selected = option == rows.category, onClick = { select(option) }, label = { Text(option.label) })
                }
            }
        }
        AppLazyColumn(Modifier.fillMaxWidth().weight(1f), state = list, listModifier = Modifier.testTag("reference-list"),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if(!attaching && filter.isNotEmpty()) item {
                AppTextButton(onSearch) { Text("查找「$filter」的前文", maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if(rows.items.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(when {
                        noEntries -> "还没有词条"
                        !attaching && rows.category == ReferenceCategory.Chapter && filter.isBlank() -> "本章当前位置前没有匹配的词条"
                        else -> "没有匹配的词条"
                    }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AppTextButton(onNew) { Text(if(attaching) "新建词条并收录摘录" else "新建词条") }
                }
            }
            items(rows.items) { row ->
                Surface(onClick = { onPick(row) }, shape = appRoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(row.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val hint = row.description.ifBlank { row.names.drop(1).joinToString(" · ") }
                            if(hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(when { row.inheritedFrom != null -> "前卷"; row.id.isEmpty() -> "术语表"; else -> row.kind.label }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
