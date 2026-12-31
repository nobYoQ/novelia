package cc.novelia.app.ui.components.base

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.SquareCornerTarget
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.useSquareCorners

/** 父行接管点击时不重复添加开关语义。仅重绘滑块，不改变整行的尺寸和点击范围。 */
@Composable fun AppSwitch(
    checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier,
    enabled: Boolean = true, colors: SwitchColors = SwitchDefaults.colors(),
) {
    val square = useSquareCorners(SquareCornerTarget.Controls)
    val target = if(checked) 1f else 0f
    val motion = if(!enabled || appReducedMotion()) null else animateFloatAsState(
        target, tween(330, easing = LinearEasing), label = "switchTravel"
    )
    val input = if(onCheckedChange == null) Modifier else Modifier.minimumInteractiveComponentSize()
        .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
    Canvas(modifier.then(input).wrapContentSize(Alignment.Center).size(52.dp, 32.dp)) {
        val t = motion?.value ?: target
        val track = if(enabled) lerp(colors.uncheckedTrackColor, colors.checkedTrackColor, t)
            else if(checked) colors.disabledCheckedTrackColor else colors.disabledUncheckedTrackColor
        val thumb = if(enabled) lerp(colors.uncheckedThumbColor, colors.checkedThumbColor, t)
            else if(checked) colors.disabledCheckedThumbColor else colors.disabledUncheckedThumbColor
        val border = if(enabled) lerp(colors.uncheckedBorderColor, colors.checkedBorderColor, t)
            else if(checked) colors.disabledCheckedBorderColor else colors.disabledUncheckedBorderColor
        val radius = if(square) CornerRadius.Zero else CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        val inset = 1.dp.toPx()
        if(border.alpha > 0f) drawRoundRect(border, Offset(inset, inset),
            Size(size.width - 2 * inset, size.height - 2 * inset),
            if(square) CornerRadius.Zero else CornerRadius(size.height / 2 - inset), style = Stroke(2 * inset))

        // 在行程中段拉长，两端轻微越过停靠点。反向切换沿同一条曲线返回。
        val stretch = 4f * t * (1f - t)
        val travel = t * t * (3f - 2f * t) + .34f * stretch * (2f * t - 1f)
        val x = size.height / 2 + (size.width - size.height) * travel
        val center = if(layoutDirection == LayoutDirection.Rtl) size.width - x else x
        val height = (16 + 8 * t).dp.toPx()
        val width = height + 12.dp.toPx() * stretch * stretch * stretch
        drawRoundRect(thumb, Offset(center - width / 2, (size.height - height) / 2), Size(width, height),
            if(square) CornerRadius.Zero else CornerRadius(height / 2))
    }
}

@Composable fun AppCheckbox(
    checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier,
    enabled: Boolean = true, colors: CheckboxColors = CheckboxDefaults.colors(),
) {
    if(!useSquareCorners(SquareCornerTarget.Controls)) {
        Checkbox(checked, onCheckedChange, modifier, enabled, colors)
        return
    }
    val background = if(enabled) {
        if(checked) colors.checkedBoxColor else colors.uncheckedBoxColor
    } else if(checked) colors.disabledCheckedBoxColor else colors.disabledUncheckedBoxColor
    val border = if(enabled) {
        if(checked) colors.checkedBorderColor else colors.uncheckedBorderColor
    } else if(checked) colors.disabledBorderColor else colors.disabledUncheckedBorderColor
    val input = if(onCheckedChange == null) Modifier else Modifier.minimumInteractiveComponentSize()
        .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
    Box(modifier.then(input).padding(2.dp).size(20.dp).background(background).border(2.dp, border)) {
        if(checked) Canvas(Modifier.fillMaxSize()) {
            val path = Path().apply {
                moveTo(size.width * .2f, size.height * .5f)
                lineTo(size.width * .4f, size.height * .7f)
                lineTo(size.width * .8f, size.height * .3f)
            }
            drawPath(path, colors.checkedCheckmarkColor, style = Stroke(2.dp.toPx()))
        }
    }
}

@Composable fun AppRadioButton(
    selected: Boolean, onClick: (() -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true,
) {
    if(!useSquareCorners(SquareCornerTarget.Controls)) {
        RadioButton(selected, onClick, modifier, enabled)
        return
    }
    val scheme = MaterialTheme.colorScheme
    val color = (if(selected) scheme.primary else scheme.onSurfaceVariant).let {
        if(enabled) it else scheme.onSurface.copy(alpha = .38f)
    }
    val input = if(onClick == null) Modifier else Modifier.minimumInteractiveComponentSize()
        .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
    Box(modifier.then(input).padding(2.dp).size(20.dp).border(2.dp, color), contentAlignment = Alignment.Center) {
        if(selected) Box(Modifier.size(10.dp).background(color))
    }
}
