package cc.novelia.app.ui.components.book

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal class BookmarkMotion(val onClick: () -> Unit, val icon: Modifier)

@Composable internal fun BookmarkActionIcon(saved: Boolean, motion: BookmarkMotion, modifier: Modifier = Modifier) {
    val drawIcon: @Composable (Boolean) -> Unit = { added ->
        Icon(if(added) Icons.Outlined.BookmarkAdded else Icons.Outlined.BookmarkAdd, null,
            modifier.then(if(added) motion.icon else Modifier))
    }
    if(appReducedMotion()) drawIcon(saved)
    else Crossfade(saved, animationSpec = tween(AppMotion.Quick), label = "bookmark", content = drawIcon)
}

/** 书签、论坛收藏按钮直接提交，等保存状态确认后才给出反馈。 */
@Composable
internal fun bookmarkMotion(saved: Boolean, onClick: () -> Unit, canAdd: Boolean = !saved): BookmarkMotion {
    var request by remember { mutableIntStateOf(0) }
    return BookmarkMotion({ if (canAdd) request++; onClick() }, bookmarkIconMotion(saved, request))
}

/** 成功通知与收藏状态可能在不同帧到达。每次新增只播一次，挂载前的操作不重播。 */
@Composable
internal fun bookmarkIconMotion(saved: Boolean, request: Int): Modifier {
    if (appReducedMotion()) return Modifier
    var handled by remember { mutableIntStateOf(request) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(saved, request) {
        if (saved && request != handled) {
            handled = request
            progress.snapTo(0f)
            progress.animateTo(1f, tween(360, easing = LinearEasing))
        } else progress.snapTo(1f)
    }
    val ink = MaterialTheme.colorScheme.primary
    return if (!saved) Modifier else Modifier.drawWithContent {
        val t = progress.value
        if (t >= 1f) {
            drawContent()
            return@drawWithContent
        }
        val drop = -cos(t * 2.6 * PI).toFloat() * (1f - t) * 3.dp.toPx()
        translate(top = drop) { this@drawWithContent.drawContent() }
        val burst = ((t - .28f) / .72f).coerceIn(0f, 1f)
        if (burst > 0f) {
            val light = sin(PI * burst).toFloat()
            fun star(at: Offset, radius: Float) {
                val dx = Offset(radius * light * .75f, 0f)
                val dy = Offset(0f, radius * light)
                drawLine(ink, at - dx, at + dx, 1.dp.toPx(), StrokeCap.Round, alpha = light)
                drawLine(ink, at - dy, at + dy, 1.dp.toPx(), StrokeCap.Round, alpha = light)
            }
            val rise = burst * 4.dp.toPx()
            star(Offset(1.dp.toPx(), 3.dp.toPx() - rise), 2.4.dp.toPx())
            star(Offset(size.width - 2.dp.toPx(), -rise), 1.7.dp.toPx())
        }
    }
}
