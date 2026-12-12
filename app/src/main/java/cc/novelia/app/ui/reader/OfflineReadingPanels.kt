@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.reader

import cc.novelia.app.ui.components.base.AppTextField
import cc.novelia.app.ui.components.base.AppListItem
import cc.novelia.app.ui.components.base.AppLinearProgressIndicator
import cc.novelia.app.ui.components.base.AppTextButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.chapters.ChapterCacheKey
import cc.novelia.app.data.chapters.ChapterCacheQueue
import cc.novelia.app.data.chapters.ChapterCacheRequest
import cc.novelia.app.data.library.chapterCacheRange
import cc.novelia.app.data.library.readingDestination
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.Chapter
import cc.novelia.app.ui.components.book.cachedChapterSnapshot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.Alignment
import cc.novelia.app.data.model.readingOrderToc
import cc.novelia.app.data.model.toReaderChapter
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.AppAlertDialog
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.ui.components.base.TogglePreference
import cc.novelia.app.ui.components.base.friendlyMessage
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.motionClickable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable internal fun ChapterCacheDialog(c: AppController, ref: BookRef, toc: List<TocItem>, current: String?,
    queue: ChapterCacheQueue = c.app.chapterCacheQueue, detail: WebDetail? = null, onDismiss: () -> Unit) {
    val count = remember(toc) { toc.mapNotNull { it.chapterId }.distinct().size }
    val key = ChapterCacheKey(ref, c.session.capture())
    val tasks by queue.progress.collectAsStateWithLifecycle()
    val task = tasks[key]
    val busy = task != null && task.result == null
    val firstChapter = (readingDestination(toc, current)?.number ?: 1).coerceAtLeast(1)
    var first by remember(key) { mutableStateOf((task?.first ?: firstChapter).toString()) }
    var last by remember(key) { mutableStateOf((task?.let { it.first + it.total - 1 } ?: (firstChapter + 19).coerceAtMost(count)).toString()) }
    var wifiOnly by remember(key) { mutableStateOf(task?.wifiOnly ?: c.store.state.value.wifiOnly) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    AppAlertDialog(onDismissRequest = onDismiss, title = {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            key(key) { ChapterCacheResultIcon(task?.succeeded == true && error == null, Modifier.testTag("chapter-cache-icon")) }
            Text("选择离线缓存范围")
        }
    }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("共 $count 章，按目录正序编号。每批最多 200 章，已有缓存会跳过；总缓存预算 256 MB，超出时较旧内容会自动清理。")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppTextField(first, { first = it.filter(Char::isDigit).take(7) }, label = { Text("起始章") }, singleLine = true, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f).testTag("cache-first"))
                AppTextField(last, { last = it.filter(Char::isDigit).take(7) }, label = { Text("结束章") }, singleLine = true, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f).testTag("cache-last"))
            }
            if(!busy) TogglePreference("仅 Wi-Fi 缓存", "离开 Wi-Fi 后停止后续请求", wifiOnly) { wifiOnly = it }
            // 确定进度直接跟随已完成工作量，不使用循环动画。
            if(busy && task != null) {
                if(!LocalEInkMode.current) AppLinearProgressIndicator(progress = { task.completed.toFloat() / task.total.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
                Text("正在缓存 ${task.completed} / ${task.total} 章")
            }
            (error ?: task?.result)?.let { Text(it) }
        }
    }, confirmButton = {
        if(busy) AppTextButton(onClick = onDismiss) { Text("后台继续") }
        else AppTextButton(enabled = count > 0, onClick = {
            val start = first.toIntOrNull() ?: 0
            try {
                val ids = chapterCacheRange(toc, start, last.toIntOrNull() ?: 0)
                error = null
                queue.start(ChapterCacheRequest(key, c.store.chapterGeneration(ref), start, ids, wifiOnly, detail))
            } catch(e: IllegalArgumentException) {
                error = e.message
            }
        }) { Text("开始缓存") }
    }, dismissButton = { AppTextButton(onClick = { if(busy) queue.cancel(key) else onDismiss() }) { Text(if(busy) "取消缓存" else "关闭") } })
}

private class SearchScope(val toc: List<TocItem>, val completeDirectory: Boolean = true) {
    val chapterCount = toc.count { it.chapterId != null }
}

@Composable internal fun BookSearchPanel(c: AppController, ref: BookRef, chapterId: String, chapter: Chapter, settings: ReaderSettings, onOpen: (BookTextMatch) -> Unit) {
    var query by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf<SearchScope?>(null) }
    var result by remember { mutableStateOf<BookTextSearchResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var requestVersion by remember { mutableIntStateOf(0) }
    val tasks = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(ref) {
        try {
            scope = withContext(Dispatchers.IO) {
                if(ref.isLocal) SearchScope(c.store.documentIndex(ref.id).readingOrderToc())
                else {
                    val savedToc = c.offlineBookDetail(ref, c.session.capture(), c.store.cacheGeneration.value)
                        ?.toc?.takeIf { it.any { entry -> entry.chapterId != null } }
                    SearchScope(savedToc ?: listOf(TocItem(chapter.titleJp, chapter.titleZh, chapterId)), savedToc != null)
                }
            }
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) { failure = e.friendlyMessage() }
    }
    val source = scope
    val cachedIds = if(source != null && !ref.isLocal) cachedChapterSnapshot(c.store, ref, source.toc) else emptySet()
    val canSearch = source != null && cachedIds != null && query.isNotBlank()
    fun cancel() {
        requestVersion++
        job?.cancel()
        busy = false
        result = null
    }
    fun submit() {
        if(!canSearch || busy || source == null || cachedIds == null) return
        focus.clearFocus()
        keyboard?.hide()
        val request = ++requestVersion
        busy = true
        failure = null
        result = null
        val term = query
        job = tasks.launch {
            try {
                val found = withContext(Dispatchers.Default) {
                    searchBookText(source.toc, term, settings, load = { id ->
                        currentCoroutineContext().ensureActive()
                        if(ref.isLocal) withContext(Dispatchers.IO) { c.store.documentChapter(ref.id, id).toReaderChapter() }
                        else if(id in cachedIds) withContext(Dispatchers.IO) { c.store.cachedChapter(ref, id) } else null
                    }, onProgress = { partial ->
                        withContext(Dispatchers.Main.immediate) { if(request == requestVersion) result = partial }
                    })
                }
                if(request == requestVersion) result = found
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) {
                if(request == requestVersion) { failure = e.friendlyMessage(); result = null }
            } finally { if(request == requestVersion) busy = false }
        }
    }
    BoxWithConstraints(Modifier.fillMaxHeight(.85f).imePadding().padding(horizontal = 20.dp)) {
        val showTitle = maxHeight >= 240.dp
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if(showTitle) Text("整本搜索", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppTextField(query, {
                    query = it.take(200)
                    cancel()
                    if(source != null) failure = null
                }, label = { Text("搜索整本正文", maxLines = 1) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), onKeyboardAction = { submit() },
                    modifier = Modifier.weight(1f).testTag("book-search-query"))
                AppTextButton(onClick = { if(busy) cancel() else submit() }, enabled = busy || canSearch,
                    modifier = Modifier.testTag("book-search-submit")) { Text(if(busy) "取消" else "搜索") }
            }
            val found = result
            AppLazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item("status") {
                    val label = when {
                        found != null -> "已搜索 ${found.scannedChapters} 章 · 找到 ${found.matches.size} 处匹配" +
                            if(busy) " · 搜索中…" else if(found.truncated) " · 达到结果或正文上限，请缩小搜索词" else ""
                        busy -> "正在搜索…"
                        source == null || cachedIds == null -> if(failure == null) "正在读取离线目录…" else "离线目录暂不可用"
                        ref.isLocal -> "本地文件 · ${source.chapterCount} 章"
                        !source.completeDirectory -> "未找到离线目录，仅搜索当前缓存章节。"
                        else -> "已缓存 ${cachedIds.size} / ${source.chapterCount} 章 · 仅搜索已缓存章节"
                    }
                    Text(label, style = MaterialTheme.typography.bodySmall)
                }
                failure?.let { message -> item("error") { Text(message, color = MaterialTheme.colorScheme.error) } }
                if(found == null && !busy) item("help") {
                    Text("按当前阅读语言和译文设置搜索，每次最多显示 200 条结果。", style = MaterialTheme.typography.bodySmall)
                }
                if(found != null) {
                    items(found.matches, key = { "${it.chapterId}/${it.paragraph}/${it.part}/${it.start}" }) { match ->
                        AppListItem(headlineContent = { Text(match.chapterLabel) }, supportingContent = { Text(match.snippet) },
                            modifier = Modifier.motionClickable { onOpen(match) })
                    }
                    if(!busy && found.matches.isEmpty()) item { Text("搜索范围内没有匹配文字。", Modifier.padding(vertical = 16.dp)) }
                }
            }
        }
    }
}
