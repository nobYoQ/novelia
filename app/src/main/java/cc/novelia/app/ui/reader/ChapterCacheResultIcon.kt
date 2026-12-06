package cc.novelia.app.ui.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.appReducedMotion

@Composable internal fun ChapterCacheResultIcon(succeeded: Boolean, modifier: Modifier = Modifier) {
    val target = if (succeeded) 1f else 0f
    val motion = if (appReducedMotion()) null else animateFloatAsState(target,
        if (succeeded) tween(190) else snap(), label = "chapter cache success")
    val ink = LocalContentColor.current
    Canvas(modifier.size(22.dp)) {
        val progress = if (succeeded) motion?.value ?: 1f else 0f
        scale(size.width / 24f, size.height / 24f, Offset.Zero) {
            fun segment(x1: Float, y1: Float, x2: Float, y2: Float, alpha: Float = 1f) {
                drawLine(ink, Offset(x1, y1), Offset(x2, y2), 1.8f, StrokeCap.Round, alpha = alpha)
            }
            segment(3f, 16.5f, 3f, 20f)
            segment(3f, 20f, 21f, 20f)
            segment(21f, 20f, 21f, 16.5f)
            val drop = (progress / .55f).coerceAtMost(1f)
            if (drop < 1f) {
                val dy = 3f * drop
                val alpha = (2f - 2f * drop).coerceAtMost(1f)
                segment(12f, 3f + dy, 12f, 14f + dy, alpha)
                segment(7.5f, 9.5f + dy, 12f, 14f + dy, alpha)
                segment(12f, 14f + dy, 16.5f, 9.5f + dy, alpha)
            }
            val check = ((progress - .45f) / .55f).coerceIn(0f, 1f)
            if (check > 0f) {
                val dy = 2f * (1f - check)
                segment(5.5f, 10f + dy, 10f, 14.5f + dy, check)
                segment(10f, 14.5f + dy, 18.5f, 6f + dy, check)
            }
        }
    }
}
