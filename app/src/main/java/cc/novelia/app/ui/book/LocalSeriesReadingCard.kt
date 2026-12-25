package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.library.BookProgress
import cc.novelia.app.data.library.bookProgress
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.ui.components.base.AppLinearProgressIndicator
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.shelf.continueChapterLabel

internal fun localSeriesProgress(volume: SavedBook, position: Position?): BookProgress {
    val progress = bookProgress(volume.book, volume, position, null)
    if(progress.finished || progress.fraction != 1f) return progress
    // 旧位置可能只有章号。到达末章且没有段落数据时，不能据此判定已读完。
    return if(position?.chapterCompleted == true) progress.copy(finished = true) else progress.copy(fraction = null)
}

@Composable internal fun LocalSeriesReadingCard(
    volumes: List<SavedBook>, target: Pair<BookCard, Position>?, onRead: () -> Unit,
) {
    val progress = remember(volumes, target) {
        target?.let { (book, position) ->
            localSeriesProgress(volumes.first { it.book.ref == book.ref }, position)
        }
    }
    val title = when {
        target != null -> "继续阅读"
        volumes.isNotEmpty() -> "开始阅读"
        else -> "添加分卷"
    }
    val subtitle = when {
        target != null -> listOf(target.first.volumeDisplayTitle, target.second.continueChapterLabel)
            .filter(String::isNotBlank).joinToString(" · ")
        volumes.isNotEmpty() -> volumes.first().book.volumeDisplayTitle
        else -> "从本地书架选择"
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 8.dp)) {
        BookReadingCard(title, subtitle, onRead, leadingIcon = if(volumes.isEmpty()) Icons.Outlined.Add else null) {
            progress?.fraction?.let { fraction ->
                val label = if(progress.localFraction != null) "约 ${progress.percent}%" else "${progress.percent}%"
                VolumeProgress(fraction, label)
            }
        }
    }
}

@Composable private fun VolumeProgress(fraction: Float, label: String) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelLarge
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        val stacked = maxWidth < 220.dp * LocalDensity.current.fontScale
        val bar = @Composable { modifier: Modifier ->
            AppLinearProgressIndicator(progress = { fraction },
                modifier = modifier.height(5.dp).testTag("local-series-progress"),
                color = colors.primary, trackColor = colors.primary.copy(alpha = .16f),
                gapSize = 0.dp, drawStopIndicator = {})
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.BarChart, null, Modifier.size(18.dp), tint = colors.primary)
                Text("本卷进度", if(stacked) Modifier.weight(1f) else Modifier, color = colors.primary, style = style)
                if(!stacked) bar(Modifier.weight(1f))
                Text(label, color = colors.primary, style = style)
            }
            if(stacked) bar(Modifier.fillMaxWidth())
        }
    }
}
