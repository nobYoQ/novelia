@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.shelf

import cc.novelia.app.ui.theme.DefaultShapes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.ui.platform.LocalDensity
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.*

/** 三个书架分区共用紧凑面板，草稿由调用方保存，底部确认区始终可达。 */
@Composable internal fun ShelfFilterSheet(title: String, prefix: String, maxHeight: Dp, valid: Boolean = true,
    onDismiss: () -> Unit, onReset: () -> Unit, onApply: () -> Unit, onSave: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    AppSheet(onDismissRequest = onDismiss) {
        Column(Modifier.heightIn(max = maxHeight).imePadding().testTag("$prefix-filter-sheet")) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                AppIconButton(onDismiss, Modifier.testTag("$prefix-filter-close"), shape = DefaultShapes.medium) {
                    Icon(Icons.Outlined.Close, "关闭筛选", Modifier.size(20.dp))
                }
            }
            AppScrollColumn(Modifier.weight(1f, fill = false),
                contentModifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 16.dp), content = content)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                val compact = onSave != null && maxWidth.value / LocalDensity.current.fontScale < 260
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if(compact) AppIconButton(onReset, Modifier.testTag("$prefix-filter-reset")) {
                        Icon(Icons.Outlined.RestartAlt, "重置")
                    } else AppOutlinedButton(onReset, Modifier.weight(1f).heightIn(min = 48.dp).testTag("$prefix-filter-reset"),
                        shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(4.dp)) { Text("重置") }
                    if(onSave != null) AppTextButton(onSave, Modifier.weight(if(compact) 2f else 1.4f)
                        .heightIn(min = 48.dp).testTag("$prefix-filter-save"), enabled = valid,
                        contentPadding = PaddingValues(2.dp)) { Text("保存筛选") }
                    AppButton(onApply, Modifier.weight(if(onSave == null) 2f else if(compact) 1.25f else 1.5f)
                        .heightIn(min = 48.dp).testTag("$prefix-filter-apply"), enabled = valid,
                        shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(2.dp)) {
                        Text(if(compact) "应用" else "应用筛选")
                    }
                }
            }
        }
    }
}
