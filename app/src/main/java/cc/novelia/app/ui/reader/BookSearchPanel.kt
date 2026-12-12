package cc.novelia.app.ui.reader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.*
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.book.cachedChapterSnapshot
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.appRoundedCornerShape
import kotlinx.coroutines.*

private class SearchDirectory(val toc: List<TocItem>, val complete: Boolean = true) {
    val size = toc.mapNotNull { it.chapterId }.distinct().size
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun BookSearchPanel(c: AppController, ref: BookRef, chapterId: String, chapter: Chapter,
    settings: ReaderSettings, session: BookSearchSession, inline: Boolean, onDismiss: () -> Unit,
    onBookmark: (BookTextMatch) -> Unit, onOpen: (Int) -> Unit) {
    var source by remember(session) { mutableStateOf<SearchDirectory?>(null) }
    var error by remember(session) { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(session) {
        try {
            source = withContext(Dispatchers.IO) {
                if(ref.isLocal) SearchDirectory(c.store.documentIndex(ref.id).readingOrderToc())
                else {
                    val toc = c.offlineBookDetail(ref, c.session.capture(), c.store.cacheGeneration.value)
                        ?.toc?.takeIf { it.any { entry -> entry.chapterId != null } }
                    SearchDirectory(toc ?: listOf(TocItem(chapter.titleJp, chapter.titleZh, chapterId)), toc != null)
                }
            }
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) { error = e.friendlyMessage() }
    }
    val directory = source
    val cached = if(directory != null && !ref.isLocal) cachedChapterSnapshot(c.store, ref, directory.toc) else emptySet()
    val invalidEnd = session.range == BookSearchRange.Through && (session.through.toIntOrNull() ?: 0) !in 1..(directory?.size ?: 0)
    val ready = directory != null && cached != null && session.query.isNotBlank() && !invalidEnd
    fun submit() {
        if(!ready || session.busy) return
        focus.clearFocus()
        keyboard?.hide()
        session.submit(c, ref, directory.toc, cached, settings)
    }
    val result = session.result
    val groups = remember(result) { result?.matches.orEmpty().withIndex().groupBy { it.value.chapterId } }
    val list = session.list
    LaunchedEffect(list, session.scrollToSelection, session.selected) {
        val selected = session.current
        if(session.scrollToSelection && selected != null) {
            val before = groups.entries.takeWhile { it.key != selected.chapterId }
            val row = 1 + before.sumOf { 1 + if(it.key in session.collapsed) 0 else it.value.size } +
                1 + groups.getValue(selected.chapterId).indexOfFirst { it.index == session.selected }.coerceAtLeast(0)
            if(list.layoutInfo.visibleItemsInfo.none { it.index == row }) list.scrollToItem(row)
            session.scrollToSelection = false
        }
    }
    BoxWithConstraints(Modifier.fillMaxHeight(if(inline) 1f else .85f).imePadding().padding(horizontal = 16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if(this@BoxWithConstraints.maxHeight >= 240.dp || inline) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("整本搜索", Modifier.weight(1f).padding(start = 4.dp),
                    style = if(inline) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                AppIconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "关闭整本搜索") }
            }
            AppTextField(session.query, { session.change(text = it) },
                placeholder = { Text("搜索整本正文", maxLines = 1) }, singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = {
                    AppFilledTonalButton(onClick = { if(session.busy) session.reset() else submit() },
                        enabled = session.busy || ready, contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier.padding(end = 6.dp).testTag("book-search-submit")) {
                        Text(if(session.busy) "取消" else "搜索")
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), onKeyboardAction = { submit() },
                modifier = Modifier.fillMaxWidth().testTag("book-search-query"))
            AppLazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item("controls") {
                    Column {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SearchFilter("章节范围", Icons.Outlined.AutoStories,
                                BookSearchRange.entries.map { if(it == BookSearchRange.All) "全部章节" else it.label }, session.range.ordinal) {
                                session.change(scope = BookSearchRange.entries[it])
                            }
                            SearchFilter("搜索语言", Icons.Outlined.Translate,
                                BookSearchLanguage.entries.map { it.label }, session.language.ordinal) {
                                session.change(part = BookSearchLanguage.entries[it])
                            }
                        }
                        if(session.range == BookSearchRange.Through) AppTextField(session.through, {
                            session.change(last = it.filter(Char::isDigit).take(7))
                        }, label = { Text("搜到第几章（共 ${directory?.size ?: 0} 章）") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("book-search-through"),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
                            isError = session.through.isNotEmpty() && invalidEnd,
                            onKeyboardAction = { submit() })
                        if(session.range == BookSearchRange.Read) Text("仅搜索到打开搜索时的屏首，不含屏首之后的文字。", style = MaterialTheme.typography.bodySmall)
                        val coverage = when {
                            directory == null || cached == null -> if(error == null) "正在读取离线目录…" else "离线目录暂不可用"
                            ref.isLocal -> "本地文件 · ${directory.size} 章"
                            !directory.complete -> "未找到离线目录，仅搜索当前缓存章节"
                            else -> "已缓存 ${cached.size} / ${directory.size} 章 · 仅搜索已缓存章节"
                        }
                        Text(coverage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if(result != null) Text("已搜索 ${result.scannedChapters} 章 · 找到 ${result.matches.size} 处匹配" +
                            if(session.busy) " · 搜索中…" else if(result.truncated) " · 达到结果或正文上限，请缩小搜索词" else "",
                            style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag("book-search-summary"))
                        else if(session.busy) Text("正在搜索…")
                        else {
                            Text("仅检索当前显示的正文，最多 200 条。", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if(session.history.isNotEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("本次阅读的搜索记录", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                                    AppTextButton(onClick = { session.history = emptyList() }) { Text("清除记录") }
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for(term in session.history) AppActionChip(onClick = { session.change(text = term) },
                                        label = { Text(term, maxLines = 1, modifier = Modifier.widthIn(max = 180.dp)) })
                                }
                            }
                        }
                        (error ?: session.failure)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if(result != null && !session.busy && result.matches.isEmpty()) Text("搜索范围内没有匹配文字。")
                    }
                }
                for((id, matches) in groups) {
                    val folded = id in session.collapsed
                    val title = matches.first().value.chapterLabel
                    item("group/$id") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(title, Modifier.weight(1f).clickable { onOpen(matches.first().index) }.padding(vertical = 10.dp),
                                style = MaterialTheme.typography.titleSmall)
                            AppTextButton(onClick = { session.collapsed = if(folded) session.collapsed - id else session.collapsed + id }) {
                                Text("${matches.size} 处")
                                Icon(if(folded) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess, if(folded) "展开结果" else "收起结果")
                            }
                        }
                    }
                    if(!folded) for((index, match) in matches) item("match/$index") {
                        val chosen = session.selected == index
                        val colors = MaterialTheme.colorScheme
                        val label = buildAnnotatedString {
                            append(match.snippet)
                            addStyle(SpanStyle(color = colors.onPrimaryContainer, background = colors.primaryContainer,
                                fontWeight = FontWeight.Bold), match.snippetStart, match.snippetStart + match.end - match.start)
                        }
                        Surface(shape = appRoundedCornerShape(16.dp), color = if(chosen) colors.secondaryContainer else colors.surfaceContainerLow,
                            border = if(chosen) BorderStroke(2.dp, colors.primary) else null) {
                            Row(Modifier.fillMaxWidth().testTag("book-result-$index").combinedClickable(
                                onClick = { onOpen(index) }, onLongClickLabel = "添加段落书签", onLongClick = { onBookmark(match) }
                            ).padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                AppIconButton(onClick = { onBookmark(match) }) { Icon(Icons.Outlined.BookmarkAdd, "添加第 ${index+1} 条结果为书签") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun SearchFilter(
    title: String, icon: ImageVector, labels: List<String>, selected: Int, choose: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        AppSelectionChip(selected = selected != 0, onClick = { open = true },
            label = { Text(labels[selected]) },
            leadingIcon = { Icon(icon, title, Modifier.size(18.dp)) },
            trailingIcon = { Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp)) })
        AppDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            labels.forEachIndexed { index, label ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    open = false
                    if(index != selected) choose(index)
                }, trailingIcon = { if(index == selected) Icon(Icons.Outlined.Check, "已选") })
            }
        }
    }
}
