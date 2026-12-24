package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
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
import cc.novelia.app.ui.theme.motionClickable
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
    var expanded by rememberSaveable(key) { mutableStateOf(false) }
    val hasTask = task != null && !task.succeeded
    val hasGaps = (coverage?.missing ?: 0) > 0
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("book-offline-card"),
        shape = appRoundedCornerShape(20.dp), color = wallpaperCardColor(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .motionClickable { expanded = !expanded }
                .semantics {
                    role = Role.Button
                    stateDescription = if(expanded) "已展开" else "已折叠"
                }
                .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.OfflinePin, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Text("离线阅读", style = MaterialTheme.typography.titleSmall)
                val summary = when {
                    !expanded && task?.busy == true -> "缓存中 ${task.completed}/${task.total}"
                    !expanded && hasTask -> "有未完成任务"
                    coverage == null -> "正在核对缓存…"
                    else -> "已缓存 ${coverage.cached} / ${coverage.total} 章"
                }
                Text(summary, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.End, color = MaterialTheme.colorScheme.primary)
                Icon(if(expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            }
            if(!expanded) return@Column
            if(coverage != null) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppLinearProgressIndicator(progress = { coverage.cached.toFloat() / coverage.total },
                        modifier = Modifier.weight(1f))
                    Text("${coverage.percent}%", style = MaterialTheme.typography.labelLarge)
                }
                val continuous = coverage.continuous?.takeIf { current != null }
                val range = if(continuous == null) "" else " · 从当前章起连续可读 $continuous 章"
                Text("缺失 ${coverage.missing} 章$range", Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
