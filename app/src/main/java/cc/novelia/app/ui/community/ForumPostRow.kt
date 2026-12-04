package cc.novelia.app.ui.community

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PushPin
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.community.ForumPostSummary
import cc.novelia.app.ui.components.base.displayDate
import cc.novelia.app.ui.theme.motionClickable

@Composable
internal fun ForumPostRow(
    post: ForumPostSummary,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    visitLabel: String? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelMedium
    Column(modifier) {
        Column(Modifier.fillMaxWidth().motionClickable(onClick = onOpen).padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        if (post.pinned) Icon(Icons.Outlined.PushPin, "置顶", Modifier.size(16.dp), tint = colors.primary)
                        Text(post.category, style = labelStyle, color = colors.primary)
                        if (post.locked) Icon(Icons.Outlined.Lock, "已锁定", Modifier.size(14.dp))
                        if (post.hidden) Text("已隐藏", style = labelStyle)
                    }
                    Text(post.title, style = MaterialTheme.typography.titleMedium)
                }
                actions?.invoke()
            }
            ForumTagBadges(post.forumTags)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val date = post.updateAt.takeIf { it > 0 } ?: post.createAt
                val byline = if (date > 0) {
                    "${post.author} · ${displayDate(date)}" + if (post.updateAt > post.createAt) " 更新" else ""
                } else post.author
                Text(byline, style = labelStyle, color = colors.onSurfaceVariant)
                if (post.numComments != null && post.numViews != null) {
                    Text("${post.numComments} 评论 · ${post.numViews} 查看", style = labelStyle, color = colors.onSurfaceVariant)
                }
                if (visitLabel != null) Text(visitLabel, style = labelStyle, color = colors.onSurfaceVariant)
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = colors.outlineVariant)
    }
}
