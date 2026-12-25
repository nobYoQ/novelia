package cc.novelia.app.ui.book

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.data.model.displayLanguage
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.book.BookCover
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.appRoundedCornerShape
import cc.novelia.app.ui.theme.wallpaperCardColor

private val volumeFormats = setOf("EPUB", "TXT", "SRT")
private val BookCard.volumeExtension get() = title.substringAfterLast('.', "").uppercase().takeIf { it in volumeFormats }
internal val BookCard.volumeDisplayTitle: String
    get() = if(volumeExtension == null) title else title.substringBeforeLast('.').ifBlank { title }

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun LocalSeriesVolumeRow(
    saved: SavedBook, position: Position?, sourceLabel: String?, current: Boolean, divider: Boolean,
    onClick: () -> Unit, onLongClick: (() -> Unit)?, trailing: @Composable () -> Unit,
    orderButtons: (@Composable () -> Unit)?,
) {
    val book = saved.book
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val format = book.subtitle.substringBefore(" · ").uppercase().takeIf { it in volumeFormats } ?: book.volumeExtension
    val source = listOfNotNull(format, sourceLabel).joinToString(" · ")
    val progress = localSeriesProgress(saved, position)
    val percent = progress.percent?.takeIf { it > 0 }?.let { if(progress.localFraction != null) "约 $it%" else "$it%" }
    val status = when {
        progress.finished -> "已读完"
        current -> "在读"
        position == null -> "未读"
        else -> percent ?: "阅读中"
    }
    val background = when {
        !current -> Color.Transparent
        LocalEInkMode.current -> colors.primaryContainer
        else -> wallpaperCardColor(colors.surfaceContainer)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        if(divider) HorizontalDivider(Modifier.padding(start = 60.dp, end = 8.dp), color = colors.outlineVariant.copy(alpha = .5f))
        Row(Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(appRoundedCornerShape(12.dp))
            .background(background).testTag("shelf-volume-${book.ref.key}")
            .combinedClickable(onClickLabel = "阅读分卷", onClick = onClick,
                onLongClickLabel = "调整分卷顺序", onLongClick = onLongClick)
            .padding(start = 8.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(book, Modifier.size(40.dp, 56.dp).testTag("volume-cover-${book.ref.key}"), thumbnail = true)
            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(book.volumeDisplayTitle, Modifier.testTag("volume-title-${book.ref.key}"), language = book.displayLanguage,
                    style = type.titleSmall, color = if(current) colors.primary else colors.onSurface,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    if(source.isNotBlank()) Text(source, Modifier.padding(end = 8.dp), style = type.bodySmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                    Row(Modifier.testTag("book-reading-progress-${book.ref.key}").semantics {
                        progress.fraction?.let { progressBarRangeInfo = ProgressBarRangeInfo(it, 0f..1f) }
                        position?.title?.takeIf(String::isNotBlank)?.let { stateDescription = it }
                    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if(progress.finished || current) Icon(if(progress.finished) Icons.Outlined.CheckCircleOutline else Icons.Filled.Bookmark,
                            null, Modifier.size(15.dp), tint = colors.primary)
                        Text(status, style = type.bodySmall,
                            color = if(current || progress.finished) colors.primary else colors.onSurfaceVariant)
                    }
                }
            }
            trailing()
            orderButtons?.invoke()
        }
    }
}
