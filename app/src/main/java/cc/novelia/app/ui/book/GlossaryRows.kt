package cc.novelia.app.ui.book

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.library.*
import cc.novelia.app.ui.account.ProfileDetailCard
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.appRoundedCornerShape

@Composable internal fun GlossaryHeading(title: String, detail: String, icon: ImageVector) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(shape = appRoundedCornerShape(16.dp), color = colors.secondaryContainer) {
            Icon(icon, null, Modifier.padding(12.dp).size(24.dp), tint = colors.onSecondaryContainer)
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable internal fun GlossaryColumnLabels(editable: Boolean) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp)) {
        val style = MaterialTheme.typography.labelMedium
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Text("原词", Modifier.weight(1f), style = style, color = color)
        Spacer(Modifier.width(32.dp))
        Text("译名", Modifier.weight(1f), style = style, color = color)
        if (editable) Spacer(Modifier.width(48.dp))
    }
}

@Composable internal fun GlossaryEntryRow(source: String, target: String?, stacked: Boolean, local: Boolean,
    editable: Boolean, pending: Boolean, onEdit: () -> Unit, onRemove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val translation = target?.ifBlank { "未填写译名" } ?: "将从原站删除"
    val targetInk = when {
        target == null -> colors.error
        target.isBlank() -> colors.onSurfaceVariant
        else -> colors.onSurface
    }
    ProfileDetailCard {
        Row(Modifier.fillMaxWidth().then(if (editable) Modifier.clickable(onClickLabel = "编辑词条", onClick = onEdit) else Modifier)
            .heightIn(min = 64.dp).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val translated: @Composable () -> Unit = {
                Text(translation, style = MaterialTheme.typography.bodyMedium, color = targetInk)
                if (pending && target != null) Text("待提交", style = MaterialTheme.typography.labelSmall, color = colors.primary)
            }
            if (stacked) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(source, style = MaterialTheme.typography.titleSmall)
                translated()
            } else {
                Text(source, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.width(32.dp).size(16.dp), tint = colors.outline)
                Column(Modifier.weight(1f)) { translated() }
            }
            if (editable) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    AppIconButton({ menu = true }) { Icon(Icons.Outlined.MoreVert, "词条操作") }
                    AppDropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("编辑词条") }, { menu = false; onEdit() }, leadingIcon = { Icon(Icons.Outlined.Edit, null) })
                        val label = if (local) "从本地术语表移除" else if (target == null) "撤销删除" else "标记删除"
                        DropdownMenuItem({ Text(label) }, { menu = false; onRemove() },
                            leadingIcon = { Icon(if (target == null) Icons.Outlined.Restore else Icons.Outlined.DeleteOutline, null) })
                    }
                }
            }
        }
    }
}

@Composable internal fun GlossaryReviewRow(source: String, current: String?, draft: GlossaryDraft,
    checked: Boolean, editable: Boolean, stacked: Boolean, onChecked: (Boolean) -> Unit) {
    val change = draft.change(current)
    val error = glossaryEntryError(source, draft)
    val conflict = change == GlossaryChange.Conflict || change == GlossaryChange.Verify
    val colors = MaterialTheme.colorScheme
    val label = if (error == null) change.label else if (draft.translation.isNullOrBlank()) "待补译" else "需修改"
    val (fill, ink) = when {
        conflict || change == GlossaryChange.Delete -> colors.errorContainer to colors.onErrorContainer
        error != null || change == GlossaryChange.Same -> colors.surfaceContainerHighest to colors.onSurfaceVariant
        change == GlossaryChange.Add -> colors.primaryContainer to colors.onPrimaryContainer
        else -> colors.tertiaryContainer to colors.onTertiaryContainer
    }
    val enabled = editable && error == null
    ProfileDetailCard {
        Column(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChecked)
            .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(source, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Surface(shape = appRoundedCornerShape(8.dp), color = fill) {
                    Text(label, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium, color = ink)
                }
                key(appReducedMotion() && checked) { AppCheckbox(checked, null, enabled = enabled) }
            }
            val target = draft.translation?.ifBlank { "未填写译名" } ?: "删除此词条"
            if (stacked) {
                ReviewTranslation("原站现值", current ?: "无此词", false)
                ReviewTranslation("拟提交", target, true)
            } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { ReviewTranslation("原站现值", current ?: "无此词", false) }
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.padding(horizontal = 12.dp).size(16.dp), tint = colors.outline)
                Column(Modifier.weight(1f)) { ReviewTranslation("拟提交", target, true) }
            }
            if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = colors.error)
            else if (conflict) {
                if (change == GlossaryChange.Conflict) Text("上次核对：${draft.base ?: "无此词"}",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(when {
                    draft.translation == null -> "确认删除现值"
                    current == null -> "确认重新添加"
                    else -> "确认覆盖现值"
                }, style = MaterialTheme.typography.labelMedium, color = colors.error)
            }
            if (draft.translation != null && change != GlossaryChange.Same)
                glossaryReviewHint(source)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
        }
    }
}

@Composable private fun ReviewTranslation(label: String, value: String, proposed: Boolean) {
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = if (proposed) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
}
