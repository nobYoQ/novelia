package cc.novelia.app.ui.shelf

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.displayLanguage
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.book.BookCover
import cc.novelia.app.ui.theme.motionClickable

internal data class HistoryRecord(
    val book: BookCard, val chapterId: String?, val chapterTitle: String?, val readSeconds: Long?,
)

@Composable internal fun HistoryBookRow(
    record: HistoryRecord, times: HistoryTimes, first: Boolean,
    onRead: () -> Unit, onCover: () -> Unit, onRemove: () -> Unit, canRemove: Boolean,
    loadingCatalog: Boolean, retryCatalog: (() -> Unit)?,
    detailLabel: String = "书籍详情", avoidEdgeToolbar: Boolean = false,
    checked: Boolean? = null, onSelect: (() -> Unit)? = null,
) {
    val book = record.book
    val colors = MaterialTheme.colorScheme
    // 本机可长按正文或封面进入多选，选中模式下整行只切换勾选。
    @Composable fun interaction(click: () -> Unit): Modifier = if (onSelect == null) Modifier.motionClickable(onClick = click)
        else Modifier.combinedClickable(onClick = click, onLongClickLabel = "批量管理", onLongClick = onSelect)
    val item = if (checked == null) interaction(onRead) else Modifier
        .then(if (checked) Modifier.background(colors.primaryContainer) else Modifier)
        .toggleable(checked, role = Role.Checkbox) { onSelect?.invoke() }
    val thumbnail = if (checked == null) interaction(onCover) else Modifier
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < 350.dp
        val inset = if (narrow) 14.dp else 20.dp
        val cover = if (narrow) 58.dp else 68.dp
        val gap = if (narrow) 11.dp else 15.dp
        // 快捷圆点缩回后仍有 48 dp 的触控区，给三点按钮和复选框留出可点击的中心区域。
        val actionInset = if (avoidEdgeToolbar) 32.dp else if (narrow) 0.dp else 5.dp
        val textSpace = maxWidth - inset * 2 - cover - gap
        val beside = textSpace >= 160.dp * LocalDensity.current.fontScale
        Column {
            if (times.heading != null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = inset).padding(top = if (first) 18.dp else 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    Text(times.heading, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, color = colors.primary)
                    HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant.copy(alpha = .7f))
                }
            } else {
                HorizontalDivider(Modifier.padding(start = inset + cover + gap, end = inset),
                    color = colors.outlineVariant.copy(alpha = .52f))
            }
            Box(Modifier.fillMaxWidth().then(item)) {
                Column(Modifier.padding(horizontal = inset, vertical = 15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                        BookCover(book, Modifier.width(cover).aspectRatio(.695f).then(thumbnail), showFallbackTitle = false)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(book.title, Modifier.padding(end = 48.dp + actionInset - inset), language = book.displayLanguage,
                                style = MaterialTheme.typography.titleMedium, fontSize = 17.sp, lineHeight = 23.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (beside) HistoryProgress(record, times, loadingCatalog, retryCatalog, checked == null)
                        }
                    }
                    if (!beside) HistoryProgress(record, times, loadingCatalog, retryCatalog, checked == null)
                }
                Box(Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = actionInset)) {
                    if (checked == null) HistoryBookMenu(book.title, detailLabel, canRemove, onCover, onRemove)
                    else Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        AppCheckbox(checked, onCheckedChange = null)
                    }
                }
            }
        }
    }
}

@Composable private fun HistoryBookMenu(title: String, detailLabel: String, canRemove: Boolean,
    onDetails: () -> Unit, onRemove: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    AppIconButton(onClick = { expanded = true }) {
        Icon(Icons.Outlined.MoreVert, "《${title}》的更多操作", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    AppDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        DropdownMenuItem(text = { Text(detailLabel) }, onClick = { expanded = false; onDetails() },
            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.MenuBook, null) })
        val warning = MaterialTheme.colorScheme.error
        DropdownMenuItem(text = { Text("删除阅读历史") }, enabled = canRemove, onClick = { expanded = false; onRemove() },
            colors = MenuDefaults.itemColors(textColor = warning, leadingIconColor = warning),
            leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun HistoryProgress(record: HistoryRecord, times: HistoryTimes, loading: Boolean,
    retry: (() -> Unit)?, interactive: Boolean) {
    val colors = MaterialTheme.colorScheme
    val secondary = colors.onSurfaceVariant
    val book = record.book
    val latest = book.latestChapter?.takeIf { book.ref.isWebNovel && !it.chapterId.isNullOrBlank() }
    val caughtUp = latest != null && latest.chapterId == record.chapterId
    val read = record.chapterTitle?.takeIf(String::isNotBlank) ?: latest?.takeIf { caughtUp }?.title
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (read == null) Text("继续阅读", style = MaterialTheme.typography.bodyMedium, color = secondary)
        else HistoryChapterLine("读到", read, colors.onSurface)
        when {
            caughtUp -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Icons.Outlined.CheckCircle, null, Modifier.size(15.dp), tint = secondary)
                Text("已是最新", style = MaterialTheme.typography.bodySmall, color = secondary)
            }
            latest != null -> HistoryChapterLine("最新", latest.title, if (times.newer) colors.primary else secondary)
            book.ref.isWebNovel -> when {
                retry != null && interactive -> AppTextButton(onClick = retry, contentPadding = PaddingValues(0.dp)) {
                    Text("目录未获取 · 重试")
                }
                else -> Text(when {
                    retry != null -> "目录未获取"
                    loading -> "正在读取目录…"
                    else -> "目录暂无可读章节"
                }, style = MaterialTheme.typography.bodySmall, color = secondary)
            }
        }
        if (times.read != null || times.updated != null) {
            FlowRow(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (times.read != null) Text("${times.read} 读过", style = MaterialTheme.typography.bodySmall, color = secondary)
                if (times.updated != null) Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (times.read != null) Text("·", style = MaterialTheme.typography.bodySmall, color = secondary)
                    Text("${times.updated} 更新", style = MaterialTheme.typography.bodySmall,
                        color = if (times.newer) colors.primary else secondary)
                }
            }
        }
    }
}

@Composable private fun HistoryChapterLine(label: String, title: String, color: Color) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.alignByBaseline(), style = MaterialTheme.typography.bodySmall,
            color = if (color == colors.primary) color else colors.onSurfaceVariant)
        Text(title, Modifier.weight(1f).alignByBaseline(), style = MaterialTheme.typography.bodyMedium,
            color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
