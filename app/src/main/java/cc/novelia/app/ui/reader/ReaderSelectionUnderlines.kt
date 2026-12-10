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

internal data class UnderlineStroke(val range: TextRange, val ink: Color,
    val animation: Animatable<Float, AnimationVector1D>? = null) {
    val fraction get() = animation?.value ?: 1f
}

/** 已有记录首次显示为完整线条，仅新增和移除时播放动画。各渲染器在绘制阶段读取进度。 */
@Composable internal fun rememberUnderlineStrokes(inks: Map<TextRange, Color>): List<UnderlineStroke> {
    if (appReducedMotion()) return remember(inks) { inks.map { (range, ink) -> UnderlineStroke(range, ink) } }
    val strokes = remember {
        mutableStateMapOf<TextRange, UnderlineStroke>().apply {
            inks.forEach { (range, ink) -> put(range, UnderlineStroke(range, ink, Animatable(1f))) }
        }
    }
    if (inks.isEmpty() && strokes.isEmpty()) return emptyList()
    LaunchedEffect(inks) {
        inks.forEach { (range, ink) ->
            val prior = strokes[range]
            if (prior == null) strokes[range] = UnderlineStroke(range, ink, Animatable(0f))
            else if (prior.ink != ink) strokes[range] = prior.copy(ink = ink)
        }
        for ((range, stroke) in strokes.toMap()) launch {
            val target = if (range in inks) 1f else 0f
            val animation = requireNotNull(stroke.animation)
            if (animation.value != target) animation.animateTo(target, tween(175))
            if (target == 0f) strokes.remove(range)
        }
    }
    return strokes.values.toList()
}

@Composable internal fun selectionUnderlines(ranges: Set<TextRange>, ink: Color, colors: Map<TextRange, Color> = emptyMap()): DrawScope.(TextLayoutResult) -> Unit {
    val strokes = rememberUnderlineStrokes(ranges.associateWith { colors[it] ?: ink })
    return { layout -> strokes.forEach { underline(layout, it.range, it.fraction, it.ink) } }
}

internal fun DrawScope.underline(layout: TextLayoutResult, range: TextRange, fraction: Float, ink: Color) {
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
