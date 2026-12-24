@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.components.base

import cc.novelia.app.ui.theme.LocalInterfaceFaces
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.ui.semantics.selected
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.motionClickable

// 只在绑定了设置项的界面通知使用动作，触控、键盘、无障碍操作共用同一个回调。
internal val LocalPreferenceAction = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable internal fun <T> preferenceChange(onChange: (T) -> Unit): (T) -> Unit {
    val action = LocalPreferenceAction.current ?: return onChange
    return { action(); onChange(it) }
}

@Composable internal fun preferenceClick(onClick: () -> Unit): () -> Unit {
    val action = LocalPreferenceAction.current ?: return onClick
    return { action(); onClick() }
}

@Composable fun SectionTitle(title: String, detail: String? = null, onClick: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if(detail != null) AppTextButton(onClick = onClick) { Text(detail) }
    }
}
@Composable fun ChoiceRow(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) =
    ChoiceRow(label, options, selected, null, onSelect)

@Composable fun ChoiceRow(label: String, options: List<String>, selected: Int, defaultSelected: Int?, onSelect: (Int) -> Unit) {
    val select = preferenceChange(onSelect)
    val faces = LocalInterfaceFaces.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val textStyle = MaterialTheme.typography.labelLarge
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if(options.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth()) {
            // 测量实际标签宽度，让较长译名和大字号自动减少列数。
            val widestLabel = options.maxOf { measurer.measure(faces.interfaceText(it), textStyle, softWrap = false).size.width }
            val preferredWidth = (with(density) { widestLabel.toDp() } + 32.dp).coerceAtLeast(88.dp)
            val maxColumns = ((maxWidth + ChipSpacing) / (preferredWidth + ChipSpacing)).toInt().coerceIn(1, minOf(3, options.size))
            val rowCount = (options.size + maxColumns - 1) / maxColumns
            val columns = (options.size + rowCount - 1) / rowCount
            Column(verticalArrangement = Arrangement.spacedBy(ChipSpacing)) {
                options.chunked(columns).forEachIndexed { row, titles ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ChipSpacing)) {
                        titles.forEachIndexed { column, title ->
                            val index = row * columns + column
                            key(index, title) {
                                val scheme = MaterialTheme.colorScheme
                                val isDefault = index == defaultSelected
                                AppSelectionChip(selected == index, { select(index) },
                                    label = { Text(title, Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                                    modifier = Modifier.weight(1f).semantics {
                                        if(defaultSelected != null) stateDescription = if(isDefault) "默认选项" else "非默认选项"
                                    },
                                    colors = if(defaultSelected == null) null else FilterChipDefaults.filterChipColors(
                                        containerColor = if(isDefault) scheme.primary.copy(alpha = .12f) else scheme.surfaceContainerLow,
                                        labelColor = if(isDefault) scheme.primary else scheme.onSurfaceVariant,
                                        selectedContainerColor = scheme.primary, selectedLabelColor = scheme.onPrimary),
                                    border = if(defaultSelected == null) null else BorderStroke(if(selected == index) 1.5.dp else 1.dp,
                                        if(selected == index) scheme.primary else if(isDefault) scheme.primary.copy(alpha = .4f) else scheme.outlineVariant))
                            }
                        }
                        repeat(columns - titles.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
@Composable fun MenuRow(title: String, icon: ImageVector, onClick: () -> Unit, selected: Boolean? = null) {
    MenuRow(title, "", icon, onClick, selected = selected)
}

@Composable fun MenuRow(title: String, description: String, icon: ImageVector, onClick: () -> Unit,
    selected: Boolean? = null, trailing: @Composable (() -> Unit)? = null) {
    val color = MaterialTheme.colorScheme.primary
    val selection = if(selected == null) Modifier else Modifier.semantics { this.selected = selected }
    AppListItem(
        headlineContent = { Text(title) },
        supportingContent = if(description.isBlank()) null else ({ Text(description) }),
        leadingContent = { Icon(icon, null, tint = color) },
        trailingContent = if(selected == true) ({ Icon(Icons.Outlined.Check, null, tint = color) }) else trailing,
        modifier = Modifier.motionClickable(onClick = onClick).then(selection).heightIn(min = if(description.isBlank()) 52.dp else 64.dp),
    )
}

@Composable internal fun HelpButton(title: String, message: String) {
    var visible by remember { mutableStateOf(false) }
    AppIconButton(onClick = { visible = true }) {
        Icon(Icons.AutoMirrored.Outlined.HelpOutline, title)
    }
    if(visible) AppAlertDialog(onDismissRequest = { visible = false },
        title = { Text(title) },
        text = { AppScrollColumn { Text(message) } },
        confirmButton = { AppTextButton(onClick = { visible = false }) { Text("知道了") } })
}

@Composable fun TextPrompt(title: String, label: String, initial: String = "", onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AppAlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { AppTextField(text, { text = it }, label = { Text(label) }, modifier = Modifier.fillMaxWidth(), minLines = 1, maxLines = 6) }, confirmButton = { AppTextButton(onClick = { onSave(text.trim()); onDismiss() }, enabled = text.isNotBlank()) { Text("保存") } }, dismissButton = { AppTextButton(onClick = onDismiss) { Text("取消") } })
}
@Composable fun ConfirmDialog(title: String, message: String, onDismiss: () -> Unit, confirmLabel: String, onConfirm: () -> Unit) {
    AppAlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(message) }, confirmButton = { AppTextButton(onClick = { onConfirm(); onDismiss() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(confirmLabel) } }, dismissButton = { AppTextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") } })
}
