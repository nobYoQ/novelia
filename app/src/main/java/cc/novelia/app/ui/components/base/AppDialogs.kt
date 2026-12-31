package cc.novelia.app.ui.components.base

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appPanelShape
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.monochromeBorder

/** 窗口动画不受 Compose 动画缩放控制，需要单独关闭。 */
@Composable private fun ApplyDialogMotion() {
    cc.novelia.app.ui.theme.ApplyReaderDialogBrightness()
    val reduced = appReducedMotion()
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    val defaultAnimations = remember(window) { window?.attributes?.windowAnimations ?: 0 }
    SideEffect { window?.setWindowAnimations(if(reduced) 0 else defaultAnimations) }
}

@Composable internal fun AppDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    AppOverlayPresence()
    Dialog(onDismissRequest, properties) {
        ApplyDialogMotion()
        content()
    }
}

@Composable internal fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    AppOverlayPresence()
    val shape = appPanelShape()
    val border = monochromeBorder()
    AlertDialog(onDismissRequest, confirmButton = {
        ApplyDialogMotion()
        confirmButton()
    }, modifier = if(border != null) modifier.border(border, shape) else modifier,
        dismissButton = dismissButton, icon = icon, title = title, text = text,
        shape = shape, properties = properties)
}

/** 减少动画模式使用静态锚定弹窗，避开 Material 菜单固定的淡入和缩放动画。 */
@Composable internal fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberPanelScrollState(expanded),
    content: @Composable ColumnScope.() -> Unit,
) {
    AppOverlayPresence(expanded)
    val shape = appPanelShape(DefaultShapes.extraSmall)
    if(!appReducedMotion()) {
        DropdownMenu(expanded, onDismissRequest, modifier, scrollState = scrollState, shape = shape) {
            MenuEntrance { content() }
        }
    } else if(expanded) {
        val margin = with(LocalDensity.current) { 8.dp.roundToPx() }
        val position = remember(margin) { StaticMenuPosition(margin) }
        Popup(popupPositionProvider = position, onDismissRequest = onDismissRequest,
            properties = PopupProperties(focusable = true)) {
            val border = monochromeBorder()
            Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainer,
                shadowElevation = if(border != null) 0.dp else 3.dp, border = border) {
                Column(modifier.width(IntrinsicSize.Max).widthIn(min = 112.dp, max = 280.dp)
                    .appVerticalScroll(scrollState).padding(vertical = 8.dp), content = content)
            }
        }
    }
}

/** 外层菜单负责锚点、滚动和收起。弹窗内只启动一次计时，更新勾选或增删行时不重播。 */
@Composable private fun MenuEntrance(content: @Composable () -> Unit) {
    val step = 28
    val lead = 36
    val duration = lead + 4 * step + AppMotion.Standard
    val elapsed = remember { Animatable(0f) }
    val settled = remember { derivedStateOf { elapsed.value >= duration } }
    LaunchedEffect(Unit) {
        elapsed.animateTo(duration.toFloat(), tween(duration, easing = LinearEasing))
    }
    Layout(content = content) { items, constraints ->
        val rowConstraints = constraints.copy(minHeight = 0)
        val rows = items.map { it.measure(rowConstraints) }
        val width = constraints.constrainWidth(rows.maxOfOrNull { it.width } ?: 0)
        val height = constraints.constrainHeight(rows.sumOf { it.height })
        val shift = 6.dp.toPx()
        layout(width, height) {
            var y = 0
            // 长收藏夹只为首屏创建临时图层，入场结束后恢复普通放置。
            val animate = !settled.value
            rows.forEachIndexed { index, row ->
                if(animate && index < 20) {
                    val start = lead + index.coerceAtMost(4) * step
                    row.placeRelativeWithLayer(0, y) {
                        val t = ((elapsed.value - start) / AppMotion.Standard).coerceIn(0f, 1f)
                        alpha = FastOutSlowInEasing.transform(t)
                        translationY = -shift * (1f - alpha)
                    }
                } else row.placeRelative(0, y)
                y += row.height
            }
        }
    }
}

internal class StaticMenuPosition(private val margin: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
        layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val left = if(layoutDirection == LayoutDirection.Ltr) anchorBounds.left
            else anchorBounds.right - popupContentSize.width
        val below = anchorBounds.bottom
        val top = if(below + popupContentSize.height <= windowSize.height - margin) below
            else anchorBounds.top - popupContentSize.height
        return IntOffset(
            left.coerceIn(margin, (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)),
            top.coerceIn(margin, (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin)),
        )
    }
}
