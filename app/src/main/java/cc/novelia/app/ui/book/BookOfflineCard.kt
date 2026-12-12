package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.chapters.ChapterCacheKey
import cc.novelia.app.data.chapters.chapterCoverage
import cc.novelia.app.data.chapters.chapterIds
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.ui.components.base.AppLinearProgressIndicator
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.book.cachedChapterSnapshot
import cc.novelia.app.ui.components.book.rememberOfflineTask
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.reader.ChapterCacheDialog
import cc.novelia.app.ui.theme.appRoundedCornerShape

/** 使用目录和本机索引计算，浏览详情不会触发任何章节请求。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun BookOfflineCard(c: AppController, ref: BookRef, detail: WebDetail, current: String?) {
    val directory = remember(detail.toc) { detail.toc.chapterIds() }
    if(directory.isEmpty()) return
    val cached = cachedChapterSnapshot(c.store, ref, detail.toc)
    val coverage = remember(directory, cached, current) { cached?.let { chapterCoverage(directory, it, current) } }
    val key = ChapterCacheKey(ref, c.session.capture())
    val (_, task, checked) = rememberOfflineTask(c.store, key, c.app.chapterCacheQueue, directory, cached)
    var show by remember(key) { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 20.dp).testTag("book-offline-card"),
        shape = appRoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("离线阅读", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if(coverage != null) Text("${coverage.percent}%", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
            }
            if(coverage == null) Text("正在核对本机缓存…", style = MaterialTheme.typography.bodyMedium)
            else {
                AppLinearProgressIndicator(progress = { coverage.cached.toFloat() / coverage.total },
                    modifier = Modifier.fillMaxWidth())
                Text("已缓存 ${coverage.cached} / ${coverage.total} 章 · 缺失 ${coverage.missing} 章",
                    style = MaterialTheme.typography.bodyMedium)
                coverage.continuous?.let { count ->
                    Text(if(current == null) "从首章起连续可读 $count 章" else "从当前章起连续可读 $count 章",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTextButton(onClick = { show = true }, enabled = checked && coverage != null) {
                    Text(when {
                        task?.busy == true -> "缓存进度 ${task.completed}/${task.total}"
                        task != null && !task.succeeded -> "查看缓存任务"
                        coverage?.missing == 0 -> "选择缓存范围"
                        else -> "补齐缺失章节"
                    })
                }
                AppTextButton(onClick = { c.go("chapter-cache") }) { Text("管理缓存") }
            }
        }
    }
    if(show) ChapterCacheDialog(c, ref, detail.toc, current, detail = detail,
        fillMissing = (coverage?.missing ?: 0) > 0, onDismiss = { show = false })
}
