package cc.novelia.app.ui.components.base

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.pressFeedback
import cc.novelia.app.ui.theme.appControlShape
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.isMonochromeTheme

private val ChipShape = RoundedCornerShape(14.dp)
internal val ChipSpacing = 12.dp

/** 换行标签的纵向间距与同一行中的横向间距一致。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun AppChipFlowRow(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(ChipSpacing),
        verticalArrangement = Arrangement.spacedBy(ChipSpacing), content = content)
}

/** 静态模式直接绘制新状态，跳过 Material 内置的颜色和勾选过渡。 */
@Composable internal fun AppFilterChip(
    selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null,
    shape: Shape = FilterChipDefaults.shape,
    colors: SelectableChipColors = FilterChipDefaults.filterChipColors(),
    border: BorderStroke? = FilterChipDefaults.filterChipBorder(enabled, selected),
    interactionSource: MutableInteractionSource? = null,
) {
    key(if(appReducedMotion()) selected to enabled else null) {
        FilterChip(selected, onClick, label, modifier, enabled, leadingIcon, trailingIcon, shape, colors,
            border = border, interactionSource = interactionSource)
    }
}

@Composable fun AppSelectionChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    shape: Shape = ChipShape,
    colors: SelectableChipColors? = null,
    border: BorderStroke? = null,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val monochrome = isMonochromeTheme()
    val selectedContainer = if(monochrome) scheme.primary else scheme.secondaryContainer
    val selectedContent = if(monochrome) scheme.onPrimary else scheme.onSecondaryContainer
    AppFilterChip(selected = selected, onClick = onClick, enabled = enabled,
        label = { Box(Modifier.padding(vertical = 6.dp)) { label() } },
        modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressFeedback(interaction),
        leadingIcon = leadingIcon, trailingIcon = trailingIcon, shape = appControlShape(shape),
        colors = colors ?: FilterChipDefaults.filterChipColors(containerColor = scheme.surfaceContainerLow,
            labelColor = scheme.onSurfaceVariant, selectedContainerColor = selectedContainer,
            selectedLabelColor = selectedContent,
            selectedLeadingIconColor = if(monochrome) selectedContent else androidx.compose.ui.graphics.Color.Unspecified,
            selectedTrailingIconColor = if(monochrome) selectedContent else androidx.compose.ui.graphics.Color.Unspecified),
        border = border ?: BorderStroke(if(selected && !monochrome) 1.5.dp else 1.dp, if(selected) scheme.primary else scheme.outlineVariant),
        interactionSource = interaction)
}

@Composable fun AppActionChip(
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    AssistChip(onClick = onClick, label = { Box(Modifier.padding(vertical = 6.dp)) { label() } },
        modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressFeedback(interaction),
        leadingIcon = leadingIcon, shape = appControlShape(ChipShape),
        colors = AssistChipDefaults.assistChipColors(containerColor = colors.surfaceContainerLow, labelColor = colors.onSurfaceVariant),
        border = BorderStroke(1.dp, colors.outlineVariant), interactionSource = interaction)
}
