package cc.novelia.app.ui.components.keywords

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.catalog.KeywordSelectionState
import cc.novelia.app.ui.components.base.AppSelectionChip
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.isMonochromeTheme

/** 候选、已选条件和全部标签共用三态颜色，切换状态不改变标签的占位。 */
@Composable internal fun KeywordSelectionChip(
    label: String,
    state: KeywordSelectionState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    showState: Boolean = true,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val reducedMotion = appReducedMotion()
    val monochrome = isMonochromeTheme()
    val background = selectionColor(when(state) {
        KeywordSelectionState.Unselected -> scheme.surfaceContainerLow
        KeywordSelectionState.Included -> if(monochrome) scheme.primary else scheme.primaryContainer
        KeywordSelectionState.Excluded -> if(monochrome) scheme.surface else scheme.errorContainer
    }, reducedMotion, "keyword background")
    val foreground = selectionColor(when(state) {
        KeywordSelectionState.Unselected -> scheme.onSurfaceVariant
        KeywordSelectionState.Included -> if(monochrome) scheme.onPrimary else scheme.onPrimaryContainer
        KeywordSelectionState.Excluded -> scheme.onErrorContainer
    }, reducedMotion, "keyword foreground")
    val outline = selectionColor(when(state) {
        KeywordSelectionState.Unselected -> scheme.outlineVariant
        KeywordSelectionState.Included -> scheme.primary
        KeywordSelectionState.Excluded -> scheme.error
    }, reducedMotion, "keyword outline")
    AppSelectionChip(state != KeywordSelectionState.Unselected, onClick,
        label = { KeywordLabel(label, state == KeywordSelectionState.Excluded, maxLines, reducedMotion) },
        modifier = modifier.semantics {
            stateDescription = when(state) {
                KeywordSelectionState.Unselected -> "未选择"
                KeywordSelectionState.Included -> "已包含"
                KeywordSelectionState.Excluded -> "已排除"
            }
        },
        leadingIcon = if(!showState) null else ({
            val icon = when(state) {
                KeywordSelectionState.Included -> Icons.Outlined.Check
                KeywordSelectionState.Excluded -> Icons.Outlined.Remove
                KeywordSelectionState.Unselected -> Icons.Outlined.RadioButtonUnchecked
            }
            Icon(icon, null, Modifier.size(16.dp))
        }),
        trailingIcon = trailingIcon, enabled = enabled,
        colors = FilterChipDefaults.filterChipColors(containerColor = background, selectedContainerColor = background,
            labelColor = foreground, selectedLabelColor = foreground,
            iconColor = foreground, selectedLeadingIconColor = foreground, selectedTrailingIconColor = foreground),
        border = BorderStroke(if(monochrome) 1.dp else 1.5.dp, outline))
}

@Composable private fun KeywordLabel(label: String, excluded: Boolean, maxLines: Int, reducedMotion: Boolean) {
    val target = if (excluded) 1f else 0f
    val progress = if (reducedMotion) null else animateFloatAsState(target, tween(AppMotion.Press), label = "keyword strike")
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val ink = LocalContentColor.current
    Text(label, maxLines = maxLines, overflow = TextOverflow.Ellipsis, onTextLayout = { layout = it },
        modifier = Modifier.drawWithContent {
            drawContent()
            val fraction = progress?.value ?: target
            val lines = layout ?: return@drawWithContent
            if (fraction <= 0f) return@drawWithContent
            for (line in 0 until lines.lineCount) {
                val part = (fraction * lines.lineCount - line).coerceIn(0f, 1f)
                if (part == 0f) break
                val left = lines.getLineLeft(line)
                val right = lines.getLineRight(line)
                if (right <= left) continue
                val rtl = lines.getParagraphDirection(lines.getLineStart(line)) == ResolvedTextDirection.Rtl
                val start = if (rtl) right else left
                val width = if (rtl) left - right else right - left
                val baseline = lines.getLineBaseline(line)
                val ascent = baseline - lines.getLineTop(line)
                val y = baseline - ascent * .33f
                drawLine(ink, Offset(start, y), Offset(start + width * part, y), (ascent / 14f).coerceAtLeast(1f))
            }
        })
}

@Composable private fun selectionColor(target: Color, reducedMotion: Boolean, label: String): Color {
    val animated by animateColorAsState(target, tween(if(reducedMotion) 0 else AppMotion.Quick), label = label)
    return if(reducedMotion) target else animated
}
