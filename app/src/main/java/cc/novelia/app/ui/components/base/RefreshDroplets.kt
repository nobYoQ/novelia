package cc.novelia.app.ui.components.base

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.AppMotion
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** 三滴水各自沿弧线收拢，合成一滴后再分开。每轮转过 120°，首尾恰好互换位置。 */
@Composable
internal fun RefreshDroplets(modifier: Modifier = Modifier) {
    val phase = loadingPhase(AppMotion.RefreshDroplets)
    val color = MaterialTheme.colorScheme.primary
    Spacer(modifier.progressSemantics().size(28.dp).drawWithCache {
        val unit = size.minDimension / 100f
        if (unit == 0f) return@drawWithCache onDrawBehind {}
        val bounds = RectF(0f, 0f, size.minDimension, size.minDimension)
        val mask = DropletMask()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            shader = LinearGradient(20f * unit, 15f * unit, 74f * unit, 81f * unit,
                color.copy(alpha = color.alpha * .58f).toArgb(), color.toArgb(), Shader.TileMode.CLAMP)
        }
        onDrawBehind {
            val angle = (phase?.value ?: 0f) * (2 * PI).toFloat() + .45f
            val pull = .5f - .5f * cos(angle)
            val spread = 1f - pull * pull
            mask.update(angle, spread)
            drawIntoCanvas { it.nativeCanvas.drawBitmap(mask.bitmap, null, bounds, paint) }
            for (drop in mask.centers) {
                drawCircle(Color.White, 2.2f * unit, center + (drop - Offset(3.3f, 4.2f)) * unit,
                    alpha = .55f * spread)
            }
            drawCircle(Color.White, 3.5f * unit, center - Offset(6f, 8f) * unit,
                alpha = .52f * (1f - spread) * (1f - spread))
        }
    })
}

// 将三个高斯分布叠加后取等值线，水滴靠近时自然相连。只更新固定大小的透明度蒙版，
// 横纵两个方向分别计算衰减，每帧复用所有缓冲区，不依赖系统模糊效果。
private class DropletMask {
    private val side = 80
    val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ALPHA_8)
    private val pixels = ByteBuffer.allocate(bitmap.byteCount)
    private val horizontal = Array(3) { FloatArray(side) }
    private val vertical = Array(3) { FloatArray(side) }
    val centers = Array(3) { Offset.Zero }

    fun update(angle: Float, spread: Float) {
        val swing = sin(angle)
        for (i in centers.indices) {
            val direction = angle / 3f + i * (2 * PI / 3).toFloat()
            val rotation = direction - .4f - .25f * swing
            val distance = 5f + 22f * spread + 4f * swing * sin(direction)
            val center = Offset(cos(rotation), sin(rotation)) * distance
            centers[i] = center
            val sigma = 10f + 1.3f * (1f - spread) + .8f * cos(2f * rotation)
            val falloff = -.5f / (sigma * sigma)
            for (k in 0 until side) {
                val pos = (k + .5f) * 100f / side - 50f
                val dx = pos - center.x
                val dy = pos - center.y
                horizontal[i][k] = exp(dx * dx * falloff)
                vertical[i][k] = exp(dy * dy * falloff)
            }
        }
        pixels.rewind()
        for (y in 0 until side) {
            for (x in 0 until side) {
                val density = horizontal[0][x] * vertical[0][y] +
                    horizontal[1][x] * vertical[1][y] + horizontal[2][x] * vertical[2][y]
                val alpha = ((density - .52f) * 13f + .5f).coerceIn(0f, 1f)
                pixels.put((alpha * 255f).toInt().toByte())
            }
        }
        pixels.rewind()
        bitmap.copyPixelsFromBuffer(pixels)
    }
}
