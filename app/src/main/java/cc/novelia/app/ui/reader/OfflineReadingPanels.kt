@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.reader

import cc.novelia.app.ui.components.base.AppTextField
import cc.novelia.app.ui.components.base.AppLinearProgressIndicator
import cc.novelia.app.ui.components.base.AppTextButton
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.Alignment
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.ui.components.base.AppAlertDialog
import cc.novelia.app.ui.components.base.TogglePreference
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.LocalEInkMode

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
