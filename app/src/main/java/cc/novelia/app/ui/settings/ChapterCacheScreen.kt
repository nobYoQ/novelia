package cc.novelia.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.cache.ChapterCacheSummary
import cc.novelia.app.data.catalog.providers
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.ui.account.*
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.AppTextField
import cc.novelia.app.ui.components.base.friendlyMessage
import cc.novelia.app.ui.components.base.rememberContentLazyListState
import cc.novelia.app.ui.components.book.BookCover
import cc.novelia.app.ui.components.book.chapterCacheSize
import cc.novelia.app.ui.components.book.rememberChapterCacheActions
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.motionClickable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun ChapterCacheScreen(c: AppController) {
    val revision by c.store.chapterCacheRevision.collectAsStateWithLifecycle()
    var summaries by remember { mutableStateOf<List<ChapterCacheSummary>?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val keyword = query.trim()
    val entries = summaries.orEmpty()
    val matches = remember(entries, keyword) {
        if (keyword.isEmpty()) entries else entries.filter { summary ->
            summary.title.contains(keyword, ignoreCase = true) || summary.ref?.let { ref ->
                ref.key.contains(keyword, ignoreCase = true) || providers[ref.provider]?.contains(keyword, ignoreCase = true) == true
            } == true
        }
    }
    val listState = rememberContentLazyListState()
    fun search(value: String) {
        query = value
        listState.requestScrollToItem(0)
    }
    val focus = LocalFocusManager.current
    val actions = rememberChapterCacheActions(c)
    LaunchedEffect(c, revision, retry) {
        failure = null
        try { summaries = withContext(Dispatchers.IO) { c.store.chapterCacheSummaries() } }
        catch(error: CancellationException) { throw error }
        catch(error: Exception) { failure = error.friendlyMessage() }
    }
    ProfileDetailScreen("书籍章节缓存", c::back) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            AppTextField(query, ::search, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                label = { Text("搜索缓存书籍") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = if (query.isEmpty()) null else ({
                    AppIconButton(onClick = { search("") }) { Icon(Icons.Outlined.Close, "清空搜索") }
                }),
                singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
            ProfileDetailList(Modifier.weight(1f), state = listState) {
                failure?.let { message -> item {
                    ProfileEmptyState("无法读取缓存", message, Icons.Outlined.ErrorOutline, "重试") { retry++ }
                } }
                if (summaries == null && failure == null) item { ProfileSummary("正在统计缓存…", "") }
                if (entries.isNotEmpty() && keyword.isEmpty()) item {
                    ChapterCacheOverview(entries)
                }
                if (matches.isNotEmpty()) item {
                    ProfileSectionTitle(when {
                        actions.busy -> "正在清理…"
                        keyword.isNotEmpty() -> "搜索结果（${matches.size}）"
                        else -> "按占用空间排序"
                    })
                }
                items(matches, key = { it.ref?.key ?: "unidentified" }) { summary ->
                    ChapterCacheBook(summary, clearEnabled = !actions.busy, onClear = { actions.request(summary) },
                        onOpen = { if (summary.ref != null) c.book(summary.ref) else c.go("unidentified-chapters") })
                }
                if (summaries != null && matches.isEmpty()) item {
                    if (entries.isEmpty()) ProfileEmptyState("暂无章节缓存", "在线阅读或手动缓存章节后，可在这里按书管理。")
                    else ProfileEmptyState("没有匹配的书籍", "试试其他书名、来源或作品 ID。", Icons.Outlined.Search)
                }
            }
        }
    }
}

@Composable private fun ChapterCacheOverview(entries: List<ChapterCacheSummary>) {
    ProfileDetailCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Outlined.Storage, null, Modifier.size(32.dp))
            Column {
                Text("章节缓存占用", style = MaterialTheme.typography.labelLarge)
                Text(chapterCacheSize(entries.sumOf { it.bytes }), style = MaterialTheme.typography.headlineMedium)
                Text("${entries.count { it.ref != null }} 本书 · ${entries.sumOf { it.chapters }} 章",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable private fun ChapterCacheBook(summary: ChapterCacheSummary, clearEnabled: Boolean, onClear: () -> Unit, onOpen: () -> Unit) {
    ProfileDetailCard {
        Row(Modifier.fillMaxWidth().motionClickable(onClick = onOpen).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val ref = summary.ref
            if (ref != null) BookCover(BookCard(ref, summary.title), Modifier.size(48.dp, 66.dp), showFallbackTitle = false)
            else Box(Modifier.size(48.dp, 66.dp), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.AutoStories, null) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(summary.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(ref?.let { providers[it.provider] ?: it.provider } ?: "来源未知",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${summary.chapters} 章 · ${chapterCacheSize(summary.bytes)}",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            AppIconButton(onClick = onClear, enabled = clearEnabled) {
                Icon(Icons.Outlined.DeleteOutline, "清理${summary.title}的章节缓存")
            }
        }
    }
}
