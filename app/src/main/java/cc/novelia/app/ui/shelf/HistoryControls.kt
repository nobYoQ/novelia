@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package cc.novelia.app.ui.shelf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.motionClickable
import cc.novelia.app.ui.theme.wallpaperCardColor

@Composable internal fun HistoryManageButton(paused: Boolean, onClick: () -> Unit) {
    val icon = if (paused) Icons.Outlined.PauseCircle else Icons.Outlined.Tune
    val tint = if (paused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val label = "管理阅读历史"
    val description = Modifier.semantics {
        contentDescription = label
        if (paused) stateDescription = "已暂停"
    }
    if (LocalDensity.current.fontScale >= 1.5f) {
        AppIconButton(onClick, description) { Icon(icon, null, tint = tint) }
    } else {
        AppTextButton(onClick, description,
            colors = ButtonDefaults.textButtonColors(contentColor = tint)) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (paused) "已暂停" else "管理")
        }
    }
}

@Composable internal fun HistorySourceTabs(tab: Int, onSelect: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val withIcons = maxWidth / 2 >= 48.dp + 60.dp * LocalDensity.current.fontScale
        AppPageTabs(tab, 2) { index ->
            val selected = tab == index
            Tab(selected, onClick = { onSelect(index) },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
                Row(Modifier.heightIn(min = 48.dp).padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (withIcons) Icon(if (index == 0) Icons.Outlined.Smartphone else Icons.Outlined.CloudQueue,
                        null, Modifier.size(18.dp))
                    Text(if (index == 0) "此设备" else "原站云端", style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable internal fun HistoryManagementSheet(
    local: Boolean, paused: Boolean, canManage: Boolean, onPause: (Boolean) -> Unit,
    onBatch: () -> Unit, onClear: () -> Unit, onDismiss: () -> Unit,
) {
    AppSheet(onDismiss) {
        AppScrollColumn(Modifier.fillMaxWidth(),
            contentModifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text("管理阅读历史", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.fillMaxWidth().toggleable(paused, role = Role.Switch, onValueChange = preferenceChange(onPause))
                .padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.PauseCircle, null, Modifier.size(20.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("暂停阅读历史", style = MaterialTheme.typography.titleMedium)
                    Text("时长统计同时暂停，续读位置仍会保存", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AppSwitch(paused, onCheckedChange = null)
            }
            HorizontalDivider()
            val action = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            val spacing = Arrangement.spacedBy(12.dp)
            if (local) {
                Row(action.motionClickable(canManage, onClick = onBatch), horizontalArrangement = spacing,
                    verticalAlignment = Alignment.CenterVertically) {
                    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (canManage) 1f else .38f)
                    Icon(Icons.Outlined.Checklist, null, Modifier.size(20.dp), tint = tint)
                    Text("批量管理", color = tint)
                }
            }
            Row(action.motionClickable(canManage, onClick = onClear), horizontalArrangement = spacing,
                verticalAlignment = Alignment.CenterVertically) {
                val tint = MaterialTheme.colorScheme.error.copy(alpha = if (canManage) 1f else .38f)
                Icon(Icons.Outlined.DeleteSweep, null, Modifier.size(20.dp), tint = tint)
                Text(if (local) "清空此设备历史" else "清空原站云端历史", color = tint)
            }
            AppButton(onDismiss) { Text("完成") }
        }
    }
}

@Composable internal fun HistorySelectionBar(count: Int, all: Boolean, onSelectAll: () -> Unit, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(wallpaperCardColor(MaterialTheme.colorScheme.surfaceContainerLow))
        .padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SelectionCountText(count, MaterialTheme.typography.labelLarge) }
        val selectLabel = if (all) "取消全选" else "全选"
        val error = MaterialTheme.colorScheme.error
        if (LocalDensity.current.fontScale >= 1.5f) {
            AppIconButton(onSelectAll) { Icon(if (all) Icons.Outlined.Deselect else Icons.Outlined.SelectAll, selectLabel) }
            AppIconButton(onDelete, enabled = count > 0, colors = IconButtonDefaults.iconButtonColors(contentColor = error)) {
                Icon(Icons.Outlined.DeleteOutline, "删除")
            }
        } else {
            AppTextButton(onSelectAll) { Text(selectLabel) }
            AppTextButton(onDelete, enabled = count > 0, colors = ButtonDefaults.textButtonColors(contentColor = error)) {
                Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("删除")
            }
        }
    }
}

@Composable internal fun CloudHistoryToolbar(page: Int, pages: Int, onRefresh: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(wallpaperCardColor(MaterialTheme.colorScheme.surfaceContainerLow))
        .padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("第 ${page + 1} / ${pages.coerceAtLeast(1)} 页", Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppTextButton(onRefresh) {
            Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("刷新历史")
        }
    }
}
