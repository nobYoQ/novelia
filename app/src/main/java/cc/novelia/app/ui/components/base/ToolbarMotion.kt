package cc.novelia.app.ui.components.base

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.novelia.app.data.model.SquareCornerTarget
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.useSquareCorners

private val layoutEasing = CubicBezierEasing(.3f, .05f, .16f, 1.26f)
private val badgeEasing = CubicBezierEasing(.22f, .04f, .22f, 1.46f)

/** 图标始终表示下一次切换的目标。只移动图形，按钮和读屏状态立即响应。 */
@Composable
internal fun LayoutToggleButton(grid: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val target = if (grid) 1f else 0f
    val motion = if (appReducedMotion()) null else animateFloatAsState(
        target, tween(AppMotion.Panel, easing = layoutEasing), label = "list layout icon",
    )
    val square = useSquareCorners(SquareCornerTarget.Controls)
    AppIconButton(onToggle, modifier.semantics { stateDescription = if (grid) "网格布局" else "列表布局" }) {
        val tint = LocalContentColor.current
        Canvas(Modifier.size(24.dp), contentDescription = if (grid) "切换为列表布局" else "切换为网格布局") {
            val t = motion?.value ?: target
            val unit = size.minDimension / 27f
            val corner = CornerRadius(if (square) 0f else 1.5f * unit)
            fun cell(x: Float, y: Float, width: Float, height: Float) {
                val left = if (layoutDirection == LayoutDirection.Rtl) 27f - x - width else x
                drawRoundRect(tint, Offset(left, y) * unit, Size(width, height) * unit, corner)
            }
            fun row(y: Float, height: Float) {
                cell(3f, y, 9f - 4.5f * t, height)
                cell(15f - 5f * t, y, 9f + 5f * t, height)
            }
            val height = 9f - 4.5f * t
            row(3f, height)
            if (t > 0f) row(13.5f - 2.25f * t, 4.5f * t)
            row(24f - height, height)
        }
    }
}

@Composable
internal fun FilterCountIcon(count: Int, description: String) {
    BadgedBox(badge = {
        FilterCount(count) { number, motion ->
            Badge(modifier = motion) { AppText(number.toString()) }
        }
    }) { Icon(Icons.Outlined.Tune, description) }
}

/** 宽屏保留文字入口，预留一位数字的宽度，避免条件变化挤动相邻按钮。 */
@Composable
internal fun FilterCountLabel(count: Int) {
    val label = if (count == 0) "筛选" else "筛选 $count"
    Row(Modifier.clearAndSetSemantics { text = AnnotatedString(label) }, verticalAlignment = Alignment.CenterVertically) {
        AppText("筛选", maxLines = 1)
        Box(Modifier.widthIn(min = with(LocalDensity.current) { 16.sp.toDp() }), contentAlignment = Alignment.Center) {
            FilterCount(count) { number, motion -> AppText(number.toString(), motion, maxLines = 1) }
        }
    }
}

@Composable
private fun FilterCount(count: Int, content: @Composable (Int, Modifier) -> Unit) {
    if (appReducedMotion()) {
        if (count > 0) content(count, Modifier)
        return
    }
    // 初始条件直接显示。清空时只让旧数字完成收起，语义同步移除。
    var shown by remember { mutableIntStateOf(count) }
    val scale = remember { Animatable(if (count == 0) 0f else 1f) }
    LaunchedEffect(count) {
        if (count == 0) {
            if (shown > 0) scale.animateTo(0f, tween(AppMotion.Exit))
            shown = 0
        } else {
            val changed = shown > 0 && shown != count
            shown = count
            if (changed) scale.animateTo(.78f, tween(AppMotion.Press / 2))
            if (scale.value != 1f) scale.animateTo(1f, tween(AppMotion.Panel, easing = badgeEasing))
        }
    }
    val number = if (count == 0) shown else count
    if (number > 0) {
        val motion = Modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
        content(number, if (count == 0) motion.clearAndSetSemantics {} else motion)
    }
}
