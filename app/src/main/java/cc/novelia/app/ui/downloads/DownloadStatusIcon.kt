package cc.novelia.app.ui.downloads

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Downloading
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.util.lerp
import cc.novelia.app.data.model.DownloadEntry
import cc.novelia.app.ui.theme.appReducedMotion
import kotlin.math.PI
import kotlin.math.sin

/** 列表按任务 ID 保留状态。只有刚收到的完成通知需要在首次显示时播放。 */
@Composable
internal fun DownloadStatusIcon(status: String, modifier: Modifier, animateInitialCompletion: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val completed = status == "已完成"
    val reduced = appReducedMotion()
    val progress = remember { Animatable(if(completed && !animateInitialCompletion) 1f else 0f) }
    LaunchedEffect(completed, reduced) {
        when {
            !completed -> progress.snapTo(0f)
            reduced -> progress.snapTo(1f)
            progress.value < 1f -> progress.animateTo(1f, tween(800, easing = LinearEasing))
        }
    }
    if(!completed && status != DownloadEntry.RECEIVING) {
        val icon = when(status) {
            "已暂停" -> Icons.Outlined.PauseCircle
            "失败" -> Icons.Outlined.ErrorOutline
            DownloadEntry.QUEUED -> Icons.Outlined.Schedule
            DownloadEntry.WAITING_FOR_SOURCE -> Icons.Outlined.HourglassEmpty
            "需要登录" -> Icons.Outlined.AccountCircle
            else -> Icons.Outlined.Downloading
        }
        Icon(icon, null, modifier, tint = if(status == "失败") colors.error else colors.primary)
        return
    }

    val path = remember { Path() }
    val stroke = remember { Stroke(2.45f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    Canvas(modifier) {
        val p = when {
            !completed -> 0f
            reduced -> 1f
            else -> progress.value
        }
        fun phase(start: Float, end: Float) = ((p - start) / (end - start)).coerceIn(0f, 1f)
        val fill = phase(.47f, .72f)
        val ink = lerp(colors.primary, colors.onPrimary, fill)
        val bounce = when {
            p < .43f -> 1f
            p < .57f -> lerp(1f, .91f, phase(.43f, .57f))
            p < .72f -> lerp(.91f, 1.08f, phase(.57f, .72f))
            else -> lerp(1.08f, 1f, phase(.72f, 1f))
        }
        // 箭尖触底时收起竖线，原来的两条斜边继续变成对勾。
        val drop = phase(.18f, .43f)
        val dy = -2f * phase(0f, .18f) + 7.9f * drop * drop
        val remaining = 1f - phase(.43f, .78f)
        val morph = 1f - remaining * remaining * remaining
        val unit = size.minDimension / 32f * bounce
        withTransform({
            translate(center.x - 16f * unit, center.y - 16f * unit)
            scale(unit, unit, pivot = Offset.Zero)
        }) {
            drawCircle(lerp(colors.primaryContainer, colors.primary, fill), 14.5f, Offset(16f, 16f))
            val shaft = 1f - phase(.27f, .50f)
            if(shaft > 0f) {
                val tip = Offset(16f, 18.8f + dy)
                drawLine(ink, tip - Offset(0f, 13.3f * shaft), tip, stroke.width, StrokeCap.Round, alpha = shaft)
            }
            path.rewind()
            path.moveTo(lerp(10.2f, 7.5f, morph), lerp(13f + dy, 16f, morph))
            path.lineTo(lerp(16f, 13.4f, morph), lerp(18.8f + dy, 21.9f, morph))
            path.lineTo(lerp(21.8f, 24.8f, morph), lerp(13f + dy, 10.3f, morph))
            drawPath(path, ink, style = stroke)
            if(fill < 1f) {
                val dip = 1.6f * sin(PI * phase(.43f, .66f)).toFloat()
                path.rewind()
                path.moveTo(6.5f, 20f + dip)
                path.lineTo(6.5f, 22.5f + dip)
                path.quadraticTo(6.5f, 25f + dip, 9f, 25f + dip)
                path.lineTo(23f, 25f + dip)
                path.quadraticTo(25.5f, 25f + dip, 25.5f, 22.5f + dip)
                path.lineTo(25.5f, 20f + dip)
                drawPath(path, ink, alpha = 1f - fill, style = stroke)
            }
        }
    }
}
