package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.novelia.app.data.library.BookProgress
import cc.novelia.app.data.library.bookProgress
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.ui.components.base.AppLinearProgressIndicator
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.shelf.continueChapterLabel
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.isMonochromeTheme

internal fun localSeriesProgress(volume: SavedBook, position: Position?): BookProgress {
    val progress = bookProgress(volume.book, volume, position, null)
    if(progress.finished || progress.fraction != 1f) return progress
    // 旧位置可能只有章号。到达末章且没有段落数据时，不能据此判定已读完。
    return if(position?.chapterCompleted == true) progress.copy(finished = true) else progress.copy(fraction = null)
}

@Composable internal fun LocalSeriesReadingCard(
    volumes: List<SavedBook>, target: Pair<BookCard, Position>?, volumeLabel: String, onRead: () -> Unit,
) {
    val progress = remember(volumes, target) {
        target?.let { (book, position) ->
            localSeriesProgress(volumes.first { it.book.ref == book.ref }, position)
        }
    }
    val title = when {
        target != null -> "继续阅读"
        volumes.isNotEmpty() -> "开始阅读"
        else -> "添加$volumeLabel"
    }
    val subtitle = when {
        target != null -> target.second.continueChapterLabel
        volumes.isNotEmpty() -> volumes.first().book.volumeDisplayTitle
        else -> "从本地书架选择"
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        BookReadingCard(title, subtitle, onRead, leadingIcon = if(volumes.isEmpty()) Icons.Outlined.Add else null,
            volumeTitle = target?.first?.volumeDisplayTitle)
        if(progress?.fraction != null) {
            val label = if(progress.localFraction != null) "约 ${progress.percent}%" else "${progress.percent}%"
            VolumeProgress(progress.fraction, label)
        } else {
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable private fun VolumeProgress(fraction: Float, label: String) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp)
    val highContrast = LocalEInkMode.current || isMonochromeTheme()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
        val stacked = maxWidth < 220.dp * LocalDensity.current.fontScale
        val bar = @Composable { modifier: Modifier ->
            AppLinearProgressIndicator(progress = { fraction },
                modifier = modifier.height(4.dp).testTag("local-series-progress"),
                color = if(highContrast) colors.primary else colors.primary.copy(alpha = .8f),
                trackColor = if(highContrast) colors.primaryContainer else colors.primary.copy(alpha = .14f),
                gapSize = 0.dp, drawStopIndicator = {})
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("本卷进度", if(stacked) Modifier.weight(1f) else Modifier, color = colors.onSurfaceVariant, style = style)
                if(!stacked) bar(Modifier.weight(1f))
                Text(label, color = colors.onSurfaceVariant, style = style)
            }
            if(stacked) bar(Modifier.fillMaxWidth())
        }
    }
}
