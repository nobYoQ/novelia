package cc.novelia.app.ui.community

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.community.ForumLinks
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.ConfirmDialog
import cc.novelia.app.ui.components.base.EmptyState
import cc.novelia.app.ui.components.base.Screen
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.motionClickable
import java.text.DateFormat
import java.util.Date

@Composable internal fun ForumHistoryScreen(c: AppController) {
    val state by c.store.state.collectAsStateWithLifecycle()
    val history = state.forumHistory
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    Screen("浏览记录", c::back, actions = {
        if (history.isNotEmpty()) AppTextButton(onClick = { confirmClear = true }) { Text("清空") }
    }) { padding ->
        AppLazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (history.isEmpty()) item {
                EmptyState("暂无浏览记录", "打开帖子后，可以在这里找到最近浏览的内容。", Icons.Outlined.History)
            }
            items(history, key = { it.postId }) { entry ->
                Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).motionClickable { c.go("article/${ForumLinks.localId(entry.postId)}") }
                        .padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(entry.title, style = MaterialTheme.typography.titleMedium)
                        Text("${entry.category} · ${entry.author}", style = MaterialTheme.typography.bodyMedium)
                        Text("${dateFormat.format(Date(entry.visitedAt))} 浏览", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    AppIconButton(onClick = {
                        c.store.update { current -> current.copy(forumHistory = current.forumHistory.filterNot { it.postId == entry.postId }) }
                    }) { Icon(Icons.Outlined.Close, "移除《${entry.title}》的浏览记录") }
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp))
            }
        }
    }
    if (confirmClear) ConfirmDialog("清空浏览记录？", "将移除本机保存的全部论坛浏览记录。", { confirmClear = false }, "清空") {
        c.store.update { it.copy(forumHistory = emptyList()) }
    }
}
