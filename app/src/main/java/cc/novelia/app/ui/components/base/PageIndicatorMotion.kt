package cc.novelia.app.ui.components.base

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.toSize
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.appControlShape
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private val pageEasing = CubicBezierEasing(.28f, .08f, .24f, 1.22f)

/** 按下就预览，确认点击仍由按钮立即翻页，列表重载或滚回顶部无须等待动画。 */
internal class PageIndicatorMotion {
    private val bounds = mutableStateMapOf<Int, Rect>()
    private var pressed by mutableStateOf<Int?>(null)

    fun target(page: Int, slot: Int? = null): Modifier {
        val placement = if (slot == null) Modifier else Modifier.onPlaced {
            bounds[slot] = Rect(it.positionInParent(), it.size.toSize())
        }
        return placement.pointerInput(this, page) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                pressed = page
                try {
                    waitForUpOrCancellation()
                } finally {
                    if (pressed == page) pressed = null
                }
            }
        }
    }

    @Composable
    fun background(current: Int, items: List<Int?>): Modifier {
        val target = pressed ?: current
        var previous by remember { mutableIntStateOf(current) }
        val from = remember(target) { previous }
        SideEffect { previous = target }
        val progress = remember(target) { Animatable(if (from == target) 1f else 0f) }
        val adjacent = abs(from - target) == 1
        val start = items.indexOf(from)
        val end = items.indexOf(target)
        val color = MaterialTheme.colorScheme.secondaryContainer
        val shape = appControlShape(DefaultShapes.small)
        LaunchedEffect(progress) {
            if (from != target) progress.animateTo(1f, tween(if (adjacent) 350 else AppMotion.Panel, easing = pageEasing))
        }
        // 用 FlowRow 实际排版后的槽位，不假定页码等宽、单行或从左往右排列。
        return Modifier.drawBehind {
            val dest = bounds[end] ?: return@drawBehind
            val source = bounds[start]
            val t = progress.value
            val slide = adjacent && source != null && source.top == dest.top
            val frame = if (slide) lerp(source, dest, t) else dest
            val wave = sin(PI * t).toFloat()
            val sx = if (slide) 1f + .53f * wave else .5f + .5f * t
            val sy = if (slide) 1f - .18f * wave else sx
            scale(sx, sy, frame.center) {
                translate(frame.left, frame.top) {
                    drawOutline(shape.createOutline(frame.size, layoutDirection, this), color,
                        alpha = if (slide) 1f else (.18f + .82f * t).coerceAtMost(1f))
                }
            }
        }
    }
}
