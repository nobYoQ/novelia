package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.base.FilterPanelExpandIcon
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.isMonochromeTheme

@Composable internal fun DetailHeading(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable internal fun DetailRowTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier, style = MaterialTheme.typography.titleSmall, fontSize = 15.sp, lineHeight = 22.sp)
}

@Composable internal fun detailMetaStyle(): TextStyle =
    MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 20.sp)

@Composable internal fun DetailRowValue(value: String, modifier: Modifier = Modifier) {
    Text(value, modifier, style = detailMetaStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun DetailExpandRow(title: String, expanded: Boolean, modifier: Modifier, value: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 54.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        // 窄屏或大字号下把说明整体移到下一行，给标题和展开箭头留出空间。
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically) {
            DetailRowTitle(title, Modifier.padding(end = 8.dp).semantics { heading() })
            value()
        }
        Box(Modifier.size(18.dp)) { FilterPanelExpandIcon(expanded) }
    }
}

@Composable internal fun detailIconColor(): Color {
    val colors = MaterialTheme.colorScheme
    return if(isMonochromeTheme() || LocalEInkMode.current) colors.onSurfaceVariant
    else lerp(colors.onSurfaceVariant, colors.primary, .25f).copy(alpha = .72f)
}

@Composable internal fun DetailDivider() {
    val color = MaterialTheme.colorScheme.outlineVariant
    HorizontalDivider(color = if(isMonochromeTheme() || LocalEInkMode.current) color else color.copy(alpha = .55f))
}
