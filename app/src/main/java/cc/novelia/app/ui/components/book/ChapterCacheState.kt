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
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.storage.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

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
