package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.History
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.library.readingDestination
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.ui.components.book.bookUpdateDateTime
import cc.novelia.app.ui.theme.LocalInterfaceFaces
import cc.novelia.app.ui.theme.motionClickable
import kotlinx.coroutines.delay

private fun recentUpdateTime(timestamp: Long): String? {
    val age = System.currentTimeMillis() / 1000 - timestamp
    return when(age) {
        in 0..59 -> "刚刚"
        in 60..3599 -> "${age / 60} 分钟前"
        in 3600..86399 -> "${age / 3600} 小时前"
        in 86400..604799 -> "${age / 86400} 天前"
        else -> null
    }
}

@Composable internal fun BookUpdateSummary(detail: WebDetail, onReadChapter: (String) -> Unit) {
    val chapter = remember(detail.toc) {
        detail.lastUpdatedChapter?.chapterId?.takeIf(String::isNotBlank)?.let { readingDestination(detail.toc, it) }
    }
    val timestamp = remember(detail.updateAt, detail.toc) { detail.lastUpdatedAt }
    val exactTime = bookUpdateDateTime(timestamp) ?: "暂无时间记录"
    val recent by produceState(timestamp?.let(::recentUpdateTime), timestamp) {
        value = timestamp?.let(::recentUpdateTime)
        while(value != null && timestamp != null) {
            delay(60_000)
            value = recentUpdateTime(timestamp)
        }
    }
    var showExact by rememberSaveable(timestamp) { mutableStateOf(false) }
    val time = if(showExact) exactTime else recent ?: exactTime
    val timeAction = if(recent == null) Modifier else Modifier.testTag("book-update-time")
        .motionClickable { showExact = !showExact }
    Box(Modifier.fillMaxWidth().testTag("book-update-summary")) {
        val action = if(chapter == null) Modifier else Modifier.testTag("book-update-chapter")
            .motionClickable { onReadChapter(chapter.chapterId) }.semantics { role = Role.Button }
        BookUpdateRow(Icons.Outlined.History, "最新", chapter?.let { if(it.title.isBlank()) "第 ${it.number} 章" else it.label },
            time, action, if(chapter != null) "阅读此章节" else null, timeAction)
    }
}

@Composable internal fun BookUpdateRow(icon: ImageVector, label: String, title: String?, time: String,
    modifier: Modifier, actionLabel: String?, timeAction: Modifier = Modifier) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(modifier).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        UpdateText(icon, label, title, time, timeAction, Modifier.weight(1f))
        if(actionLabel != null) Icon(Icons.Outlined.ChevronRight, actionLabel, Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun UpdateText(icon: ImageVector, label: String, title: String?, time: String, timeAction: Modifier, modifier: Modifier) {
    val styles = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    val faces = LocalInterfaceFaces.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val iconSize = 16.dp
    val gap = 6.dp
    val labelStyle = detailMetaStyle()
    val iconColor = detailIconColor()
    BoxWithConstraints(modifier) {
        // 按当前字体实测，长章名另起一行，避免时间挤占标题宽度。
        val inline = title != null && with(density) {
            iconSize.roundToPx() + 3 * gap.roundToPx() +
                measurer.measure(faces.interfaceText(label), labelStyle, softWrap = false).size.width +
                measurer.measure(faces.interfaceText(title), styles.bodyMedium, softWrap = false).size.width +
                measurer.measure(faces.interfaceText(time), styles.bodySmall, softWrap = false).size.width <= constraints.maxWidth
        }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(iconSize), tint = iconColor)
                Text(label, style = labelStyle, color = colors.onSurfaceVariant)
                if(inline) Text(title, Modifier.weight(1f), style = styles.bodyMedium, color = colors.onSurface)
                else Spacer(Modifier.weight(1f))
                Text(time, timeAction, style = styles.bodySmall, color = colors.onSurfaceVariant)
            }
            if(!inline && title != null) Text(title, style = styles.bodyMedium, color = colors.onSurface)
        }
    }
}
