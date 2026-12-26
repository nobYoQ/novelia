package cc.novelia.app.ui.book

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import cc.novelia.app.ui.components.base.AppOverlayPresence
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.MotionContent
import cc.novelia.app.ui.theme.appPanelShape

@Composable internal fun BookStatBubble(title: String, value: String, tag: String, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val bottomInset = WindowInsets.safeDrawing.getBottom(density)
    val position = remember(bottomInset) { BookStatPosition(bottomInset) }
    val background = MaterialTheme.colorScheme.primary
    val foreground = MaterialTheme.colorScheme.onPrimary
    val tail = 7.dp
    AppOverlayPresence()
    BackHandler(onBack = onDismiss)
    Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        MotionContent(value) {
            Surface(Modifier.semantics { paneTitle = title }.drawBehind {
                // 两端保留相同空间，翻到数字上方时只改变尖角方向，不重新测量气泡。
                val tip = position.tip
                val inset = minOf(28.dp.toPx(), size.width / 2)
                val x = tip.x.toFloat().coerceIn(inset, size.width - inset)
                val base = tip.y + (if(tip.y == 0) 1 else -1) * (tail.toPx() + 1f)
                drawPath(Path().apply {
                    moveTo(x - 8.dp.toPx(), base)
                    lineTo(x, tip.y.toFloat())
                    lineTo(x + 8.dp.toPx(), base)
                    close()
                }, background)
            }.padding(horizontal = 8.dp, vertical = tail).widthIn(max = 280.dp),
                shape = appPanelShape(DefaultShapes.medium),
                color = background, contentColor = foreground) {
                SelectionContainer {
                    Text(value, Modifier.testTag(tag).padding(horizontal = 14.dp, vertical = 8.dp),
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** 气泡优先放在数字下方，靠近屏幕边缘时移动气泡，尖角仍指向原来的数字。 */
internal class BookStatPosition(private val bottomInset: Int) : PopupPositionProvider {
    var tip by mutableStateOf(IntOffset.Zero)
        private set

    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
        popupContentSize: IntSize): IntOffset {
        val (width, height) = popupContentSize
        val center = anchorBounds.center.x
        val left = (center - width / 2).coerceIn(0, (windowSize.width - width).coerceAtLeast(0))
        val above = anchorBounds.bottom + height > windowSize.height - bottomInset && anchorBounds.top >= height
        tip = IntOffset(center - left, if(above) height else 0)
        return IntOffset(left, if(above) anchorBounds.top - height else anchorBounds.bottom)
    }
}
