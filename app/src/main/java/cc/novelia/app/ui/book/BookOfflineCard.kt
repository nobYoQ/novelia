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
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.ui.components.base.AppLinearProgressIndicator
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.book.rememberOfflineTask
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.reader.ChapterCacheDialog
import cc.novelia.app.ui.theme.appRoundedCornerShape
import cc.novelia.app.ui.theme.wallpaperCardColor

private enum class CacheDialogMode { Range, Missing }

/** 与章节行共用完整目录的本机缓存快照，倒序不影响离线范围。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun BookOfflineCard(
    c: AppController, ref: BookRef, toc: List<TocItem>, current: String?, cached: Set<String>?, detail: WebDetail?,
) {
    val directory = remember(toc) { toc.chapterIds() }
    if(directory.isEmpty()) return
    val coverage = remember(directory, cached, current) { cached?.let { chapterCoverage(directory, it, current) } }
    val key = ChapterCacheKey(ref, c.session.capture())
    val (_, task, checked) = rememberOfflineTask(c.store, key, c.app.chapterCacheQueue, directory, cached)
    var dialog by remember(key) { mutableStateOf<CacheDialogMode?>(null) }
    val hasTask = task != null && !task.succeeded
    val hasGaps = (coverage?.missing ?: 0) > 0
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("book-offline-card"),
        shape = appRoundedCornerShape(20.dp), color = wallpaperCardColor(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val padding = PaddingValues(horizontal = 8.dp)
                if(hasTask || hasGaps) AppTextButton(
                    onClick = { dialog = CacheDialogMode.Missing },
                    enabled = checked && coverage != null, contentPadding = padding,
                ) {
                    Text(when {
                        task?.busy == true -> "缓存进度 ${task.completed}/${task.total}"
                        hasTask -> "查看缓存任务"
                        else -> "补齐缺失章节"
                    })
                }
                if(!hasTask) AppTextButton(
                    onClick = { dialog = CacheDialogMode.Range },
                    enabled = checked && coverage != null, contentPadding = padding,
                ) { Text("选择范围") }
                AppTextButton(onClick = { c.go("chapter-cache") }, contentPadding = padding) { Text("管理缓存") }
            }
        }
    }
    dialog?.let { mode ->
        ChapterCacheDialog(c, ref, toc, current, detail = detail,
            fillMissing = mode == CacheDialogMode.Missing, onDismiss = { dialog = null })
    }
}
