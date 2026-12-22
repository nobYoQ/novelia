package cc.novelia.app.ui.components.base

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** 仅在绘制时读取进度，静态模式不启动动画。 */
@Composable
internal fun loadingPhase(durationMillis: Int): State<Float>? {
    if (appReducedMotion()) return null
    return rememberInfiniteTransition(label = "loading").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis, easing = LinearEasing)),
        label = "cycle",
    )
}

/** 跳豆按左、中、右、中往返。小尺寸加粗踏板和球体，省略落地短线。 */
@Composable
internal fun AppLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val phase = loadingPhase(AppMotion.LoadingBounce)
    Spacer(modifier.progressSemantics().size(40.dp).drawWithCache {
        val unit = size.minDimension / 100f
        if (unit == 0f) return@drawWithCache onDrawBehind {}
        val small = size.minDimension < 28.dp.toPx()
        val radius = if (small) 10f else 8.4f
        val ball = Brush.linearGradient(
            listOf(color.copy(alpha = color.alpha * .56f), color),
            start = Offset(-4f, -8f) * unit, end = Offset(4f, 7f) * unit,
        )
        val positions = intArrayOf(-1, 0, 1, 0, -1)
        onDrawBehind {
            val beat = (phase?.value ?: 0f) * 4f + .36f
            val step = beat.toInt() % 4
            val f = beat - beat.toInt()
            val from = positions[step]
            val to = positions[step + 1]
            val height = 4f * f * (1f - f) * if (from == 0) 32f else 26f
            val impact = exp(-13f * f) + exp(-13f * (1f - f))
            val stretch = sin(PI * f).toFloat()
            val squash = 1f + .32f * impact - .09f * stretch * stretch

            for (i in -1..1) {
                val hit = if (i == from) exp(-7f * f) * sin(16f * f) else 0f
                val w = 9.3f + hit * 3.5f
                val h = (if (small) 3.8f else 2.9f) - hit * 1.8f
                drawRoundRect(
                    color, topLeft = center + Offset(i * 27f - w, 19f - h + hit * 2f) * unit,
                    size = Size(w * 2f, h * 2f) * unit, cornerRadius = CornerRadius(h * unit),
                    alpha = if (i == from) .84f else .52f,
                )
            }
            if (!small && f < .48f) {
                for (side in -1..1 step 2) {
                    drawLine(
                        color, center + Offset(from * 27f + side * (9f + 9f * f), 10f - 13f * f) * unit,
                        center + Offset(from * 27f + side * (11f + 13f * f), 8f - 18f * f) * unit,
                        strokeWidth = 2.5f * unit, cap = StrokeCap.Round, alpha = .84f * (1f - f / .48f),
                    )
                }
            }
            val x = 27f * (from + (to - from) * f)
            val y = 16f - radius / squash - height
            val half = Offset(radius * squash, radius / squash) * unit
            translate(center.x + x * unit, center.y + y * unit) {
                drawOval(ball, topLeft = -half, size = Size(half.x * 2f, half.y * 2f))
            }
        }
    })
}
