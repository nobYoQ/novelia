package cc.novelia.app.ui.components.book

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.cache.ChapterCacheGeneration
import cc.novelia.app.data.chapters.ChapterCacheKey
import cc.novelia.app.data.chapters.ChapterCacheProgress
import cc.novelia.app.data.chapters.ChapterCacheQueue
import cc.novelia.app.data.chapters.ChapterCheckpoint
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.storage.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class OfflineTaskState(
    val generation: ChapterCacheGeneration, val task: ChapterCacheProgress?, val checked: Boolean,
)

/** 详情和缓存弹窗共用同一恢复逻辑。只读取计划，用户确认后才交给队列。 */
@Composable internal fun rememberOfflineTask(
    store: LocalStore, key: ChapterCacheKey, queue: ChapterCacheQueue, directory: List<String>, cached: Set<String>?,
): OfflineTaskState {
    val global by store.cacheGeneration.collectAsStateWithLifecycle()
    val books by store.bookCacheGenerations.collectAsStateWithLifecycle()
    val generation = ChapterCacheGeneration(global, books[key.book.key] ?: 0L)
    val tasks by queue.progress.collectAsStateWithLifecycle()
    val live = tasks[key]?.takeIf { it.generation == generation }
    if(live != null) return OfflineTaskState(generation, live, true)

    var restored by remember(key, generation) { mutableStateOf<ChapterCheckpoint?>(null) }
    var checked by remember(key, generation) { mutableStateOf(false) }
    LaunchedEffect(key, generation) {
        restored = withContext(Dispatchers.IO) { store.pendingChapters(key, generation) }
        checked = true
    }
    val saved = remember(restored, cached, directory, generation) {
        if(cached == null) return@remember null
        val plan = restored?.reconcile(directory, cached) ?: return@remember null
        val done = plan.ids.filterTo(hashSetOf()) { it in cached }
        if(done.size == plan.ids.size) null else ChapterCacheProgress(generation, plan, done,
            result = "上次任务尚未完成，已按本机缓存核对进度。")
    }
    return OfflineTaskState(generation, saved, checked)
}

/** 两处目录共用同一缓存判断，读取、预取、批量缓存及清理后同步更新。 */
@Composable internal fun rememberCachedChapterIds(store: LocalStore, ref: BookRef, toc: List<TocItem>): Set<String> {
    return cachedChapterSnapshot(store, ref, toc).orEmpty()
}

/** null 表示首次索引尚未完成。预取每落盘一章都可以复用目录哈希。 */
@Composable internal fun cachedChapterSnapshot(store: LocalStore, ref: BookRef, toc: List<TocItem>): Set<String>? {
    if(ref.isLocal) return remember(toc) { toc.mapNotNullTo(hashSetOf()) { it.chapterId } }
    val directory = remember(store, ref, toc) { Any() }
    val revision by store.chapterCacheRevision.collectAsStateWithLifecycle()
    var files by remember(directory) { mutableStateOf<Map<String, String>?>(null) }
    var cached by remember(directory) { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(directory) {
        files = withContext(Dispatchers.Default) {
            buildMap {
                toc.forEach { item ->
                    currentCoroutineContext().ensureActive()
                    item.chapterId?.let { id -> put(store.chapterFile(ref, id).name, id) }
                }
            }
        }
    }
    val indexed = files
    if(indexed != null) LaunchedEffect(directory, revision) {
        cached = withContext(Dispatchers.IO) { store.cachedIds(indexed) }
    }
    return cached
}

@Composable internal fun CachedChapterStatus(store: LocalStore, ref: BookRef, id: String, reading: Boolean = false) {
    val revision by store.chapterCacheRevision.collectAsStateWithLifecycle()
    var illustrated by remember(store, ref, id) { mutableStateOf(false) }
    LaunchedEffect(store, ref, id, revision) {
        illustrated = withContext(Dispatchers.IO) { store.cachedChapterHasIllustration(ref, id) }
    }
    ChapterStatus(if (reading) "正在阅读 · 可离线阅读" else "可离线阅读", illustrated)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun ChapterStatus(label: String? = null, illustrated: Boolean) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (label != null) Text(label)
        if (illustrated) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(16.dp))
            Text("含插图")
        }
    }
}
