package cc.novelia.app.ui.reader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.*

private class SearchDirectory(val toc: List<TocItem>, val complete: Boolean = true) {
    val size = toc.mapNotNull { it.chapterId }.distinct().size
}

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
                Text("整本搜索", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                AppIconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "关闭整本搜索") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                AppTextField(session.query, { session.change(text = it) },
                    label = { Text("搜索整本正文", maxLines = 1) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), onKeyboardAction = { submit() },
                    modifier = Modifier.weight(1f).testTag("book-search-query"))
                AppTextButton(onClick = { if(session.busy) session.reset() else submit() }, enabled = session.busy || ready,
                    modifier = Modifier.testTag("book-search-submit")) { Text(if(session.busy) "取消" else "搜索") }
            }
            AppLazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item("controls") {
                    Column {
                        SearchChoices(BookSearchRange.entries.map { it.label }, session.range.ordinal) {
                            session.change(scope = BookSearchRange.entries[it])
                        }
                        if(session.range == BookSearchRange.Through) AppTextField(session.through, {
                            session.change(last = it.filter(Char::isDigit).take(7))
                        }, label = { Text("搜到第几章（共 ${directory?.size ?: 0} 章）") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("book-search-through"),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
                            isError = session.through.isNotEmpty() && invalidEnd,
                            onKeyboardAction = { submit() })
                        if(session.range == BookSearchRange.Read) Text("仅搜索到打开搜索时的屏首，不含屏首之后的文字。", style = MaterialTheme.typography.bodySmall)
                        SearchChoices(BookSearchLanguage.entries.map { it.label }, session.language.ordinal) {
                            session.change(part = BookSearchLanguage.entries[it])
                        }
                        val coverage = when {
                            directory == null || cached == null -> if(error == null) "正在读取离线目录…" else "离线目录暂不可用"
                            ref.isLocal -> "本地文件 · ${directory.size} 章"
                            !directory.complete -> "未找到离线目录，仅搜索当前缓存章节"
                            else -> "已缓存 ${cached.size} / ${directory.size} 章 · 仅搜索已缓存章节"
                        }
                        Text(coverage, style = MaterialTheme.typography.bodySmall)
                        if(result != null) Text("已搜索 ${result.scannedChapters} 章 · 找到 ${result.matches.size} 处匹配" +
                            if(session.busy) " · 搜索中…" else if(result.truncated) " · 达到结果或正文上限，请缩小搜索词" else "",
                            style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag("book-search-summary"))
                        else if(session.busy) Text("正在搜索…")
                        else {
                            Text("只检索当前显示的语言片段，最多 200 条。搜索双语内容可先切换到对照模式。", style = MaterialTheme.typography.bodySmall)
                            if(session.history.isNotEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("本次阅读的搜索记录", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                                    AppTextButton(onClick = { session.history = emptyList() }) { Text("清除记录") }
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for(term in session.history) AssistChip(onClick = { session.change(text = term) },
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
                        Surface(shape = MaterialTheme.shapes.medium, color = if(chosen) colors.secondaryContainer else colors.surfaceContainerLow,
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

@Composable private fun SearchChoices(labels: List<String>, selected: Int, choose: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { index, name ->
            FilterChip(selected = index == selected, onClick = { if(index != selected) choose(index) }, label = { Text(name) })
        }
    }
}

@Composable internal fun BookMatchNavigation(state: BookSearchSession, enabled: Boolean, modifier: Modifier,
    onOpen: (Int) -> Unit, onResults: () -> Unit, onReturn: (() -> Unit)?, onClose: () -> Unit) {
    val count = state.result?.matches?.size ?: return
    val index = state.selected
    Surface(modifier.testTag("book-match-navigation"), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AppIconButton(enabled = enabled && index > 0, onClick = { onOpen(index - 1) }) { Icon(Icons.Outlined.ChevronLeft, "全书上一处") }
            Text("${index + 1} / $count", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            AppIconButton(enabled = enabled && index in 0 until count - 1, onClick = { onOpen(index + 1) }) { Icon(Icons.Outlined.ChevronRight, "全书下一处") }
            AppIconButton(onClick = onResults, enabled = enabled) { Icon(Icons.AutoMirrored.Outlined.List, "返回搜索结果") }
            if(onReturn != null) AppIconButton(onClick = onReturn, enabled = enabled, modifier = Modifier.testTag("reader-return-to-reading")) {
                Icon(Icons.AutoMirrored.Outlined.Undo, "回到刚才阅读处")
            }
            AppIconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "退出结果浏览") }
        }
    }
}
