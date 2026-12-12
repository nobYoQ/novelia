package cc.novelia.app.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.ReaderReference
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.base.appVerticalScroll
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.appReducedMotion
import kotlin.math.roundToInt

/** 和划词浮层一样，以实际点中的字形为锚点，不移动正文或触发翻页。 */
@Composable internal fun ReaderReferenceCallout(peek: ReferencePeek, modifier: Modifier, dismiss: () -> Unit,
    open: (ReaderReference) -> Unit) {
    val instant = appReducedMotion() || LocalEInkMode.current
    val reveal = remember(peek, instant) { Animatable(if(instant) 1f else 0f) }
    LaunchedEffect(reveal) { if(!instant) reveal.animateTo(1f, tween(AppMotion.Quick)) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize()) {
        Spacer(Modifier.matchParentSize().pointerInput(peek) { detectTapGestures { dismiss() } })
        Layout(modifier = modifier.onGloballyPositioned { origin = it.positionInWindow() }, content = {
            Surface(Modifier.width(296.dp).heightIn(max = 264.dp).testTag("reference-peek").graphicsLayer {
                alpha = reveal.value
                scaleX = .97f + .03f * reveal.value
                scaleY = scaleX
            }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = if(LocalEInkMode.current) 0.dp else 4.dp) {
                Column(Modifier.appVerticalScroll(rememberScrollState())) {
                    peek.entries.forEachIndexed { index, item ->
                        if(index > 0) HorizontalDivider()
                        ReferencePreviewRow(item) { open(item) }
                    }
                }
            }
        }) { children, constraints ->
            val card = children.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val viewport = Rect(origin, Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()))
                val bounds = placeCallout(listOf(viewport), peek.anchor.inflate(8.dp.toPx()), Size(card.width.toFloat(), card.height.toFloat()))
                card.place((bounds.left - origin.x).roundToInt(), (bounds.top - origin.y).roundToInt())
            }
        }
    }
}

@Composable private fun ReferencePreviewRow(item: ReaderReference, open: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "查看${item.name}详情", onClick = open)
        .heightIn(min = 48.dp).padding(horizontal = 15.dp, vertical = 12.dp).testTag("reference-peek-details"),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(item.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val kind = if(item.id.isBlank() && item.inheritedFrom == null) "术语" else item.kind.label
                Surface(shape = MaterialTheme.shapes.small, color = scheme.surfaceContainerHigh) {
                    Text(kind, Modifier.padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("详情", style = MaterialTheme.typography.labelMedium, color = scheme.primary)
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(17.dp), tint = scheme.primary)
            }
        }
        val hint = item.names.drop(1).joinToString(" · ")
        if(hint.isNotEmpty()) Text(hint, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant.copy(alpha = .76f),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if(item.description.isNotBlank()) Text(item.description, style = MaterialTheme.typography.bodyMedium,
            maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}
