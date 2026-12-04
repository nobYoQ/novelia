package cc.novelia.app.ui.community

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.community.ForumLinks
import cc.novelia.app.ui.components.base.AppDropdownMenu
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.ConfirmDialog
import cc.novelia.app.ui.components.base.EmptyState
import cc.novelia.app.ui.components.base.Screen
import cc.novelia.app.ui.navigation.AppController
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable internal fun ForumHistoryScreen(c: AppController) {
    val state by c.store.state.collectAsStateWithLifecycle()
    val history = state.forumHistory
    val dateFormat = remember { DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm").withZone(ZoneId.systemDefault()) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    Screen("浏览记录", c::back, actions = {
        if (history.isNotEmpty()) AppTextButton(onClick = { confirmClear = true }) { Text("清空") }
    }) { padding ->
        AppLazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (history.isEmpty()) item {
                EmptyState("暂无浏览记录", "打开帖子后，可以在这里找到最近浏览的内容。", Icons.Outlined.History)
            }
            items(history, key = { it.postId }) { entry ->
                ForumPostRow(entry, onOpen = { c.go("article/${ForumLinks.localId(entry.postId)}") },
                    visitLabel = "浏览于 ${dateFormat.format(Instant.ofEpochMilli(entry.visitedAt))}") {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        AppIconButton(onClick = { expanded = true }) {
                            Icon(Icons.Outlined.MoreVert, "《${entry.title}》的更多操作", Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        AppDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                            DropdownMenuItem(text = { Text("移除浏览记录") }, leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) },
                                onClick = {
                                    expanded = false
                                    c.store.update { current -> current.copy(forumHistory = current.forumHistory.filterNot { it.postId == entry.postId }) }
                                })
                        }
                    }
                }
            }
        }
    }
    if (confirmClear) ConfirmDialog("清空浏览记录？", "将移除本机保存的全部论坛浏览记录。", { confirmClear = false }, "清空") {
        c.store.update { it.copy(forumHistory = emptyList()) }
    }
}
