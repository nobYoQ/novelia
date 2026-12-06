package cc.novelia.app.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.appReducedMotion
import kotlinx.coroutines.launch

/** 输入控件仍负责文字、选区和手柄，这一层只画已保存的选文下划线。 */
@Composable internal fun selectionUnderlines(ranges: Set<TextRange>, ink: Color): DrawScope.(TextLayoutResult) -> Unit {
    if (appReducedMotion()) return { layout -> ranges.forEach { underline(layout, it, 1f, ink) } }
    val strokes = remember {
        mutableStateMapOf<TextRange, Animatable<Float, AnimationVector1D>>().apply {
            ranges.forEach { put(it, Animatable(1f)) }
        }
    }
    LaunchedEffect(ranges) {
        ranges.forEach { strokes.getOrPut(it) { Animatable(0f) } }
        for ((range, stroke) in strokes.toMap()) launch {
            val target = if (range in ranges) 1f else 0f
            if (stroke.value != target) stroke.animateTo(target, tween(175))
            if (target == 0f) strokes.remove(range)
        }
    }
    return { layout -> strokes.forEach { (range, stroke) -> underline(layout, range, stroke.value, ink) } }
}

private fun DrawScope.underline(layout: TextLayoutResult, range: TextRange, fraction: Float, ink: Color) {
    if (fraction <= 0f || range.collapsed || range.max > layout.layoutInput.text.length) return
    val visible = drawContext.canvas.nativeCanvas.clipBounds
    val first = maxOf(layout.getLineForOffset(range.min), layout.getLineForVerticalPosition(visible.top.toFloat()))
    val last = minOf(layout.getLineForOffset(range.max - 1), layout.getLineForVerticalPosition(visible.bottom.toFloat()))
    val tip = range.min + range.length * fraction
    for (line in first..last) {
        val start = maxOf(range.min, layout.getLineStart(line))
        val end = minOf(range.max, layout.getLineEnd(line, visibleEnd = true))
        if (end <= start || tip <= start) continue
        val path = layout.getPathForRange(start, end)
        val bounds = path.getBounds()
        val left = maxOf(bounds.left, layout.getLineLeft(line))
        val right = minOf(bounds.right, layout.getLineRight(line))
        val rtl = layout.getBidiRunDirection(start) == ResolvedTextDirection.Rtl
        val from = if (rtl) right else left
        val to = if (rtl) left else right
        val part = ((tip - start) / (end - start)).coerceAtMost(1f)
        val thickness = 1.3.dp.toPx()
        val y = minOf(layout.getLineBaseline(line) + thickness, layout.getLineBottom(line) - thickness / 2)
        clipPath(path) { drawLine(ink, Offset(from, y), Offset(from + (to - from) * part, y), thickness) }
    }
}
