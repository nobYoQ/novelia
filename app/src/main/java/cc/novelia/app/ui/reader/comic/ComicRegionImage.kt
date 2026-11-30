package cc.novelia.app.ui.reader.comic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import cc.novelia.app.files.comic.comicImageOrientation
import cc.novelia.app.reader.ComicPage
import cc.novelia.app.reader.IllustrationTransform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import kotlin.math.*

/** 所有布局坐标均为 EXIF 校正后的原图像素，仅在调用原生解码器时转回文件坐标。 */
internal fun rawComicRegion(rect: Rect, width: Int, height: Int, orientation: Int): Rect = with(rect) {
    when (orientation) {
        2 -> Rect(width - right, top, width - left, bottom)
        3 -> Rect(width - right, height - bottom, width - left, height - top)
        4 -> Rect(left, height - bottom, right, height - top)
        5 -> Rect(top, left, bottom, right)
        6 -> Rect(top, height - right, bottom, height - left)
        7 -> Rect(width - bottom, height - right, width - top, height - left)
        8 -> Rect(width - bottom, left, width - top, right)
        else -> Rect(this)
    }
}

@Suppress("DEPRECATION")
internal fun decodeComicRegion(page: ComicPage, rect: Rect, sample: Int): Bitmap {
    val decoder = BitmapRegionDecoder.newInstance(page.file.path, false) ?: throw IOException("无法读取原图")
    return try {
        val raw = rawComicRegion(rect, decoder.width, decoder.height, page.orientation)
        val bitmap = decoder.decodeRegion(raw, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("无法读取漫画区域")
        val matrix = comicImageOrientation(page.orientation)
        if (matrix.isIdentity) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            .also { if (it !== bitmap) bitmap.recycle() }
    } finally { decoder.recycle() }
}

private data class RegionLayer(val rect: Rect, val bitmap: Bitmap, val sample: Int)
private data class RegionRequest(val rect: Rect, val sample: Int)

private fun preview(page: ComicPage, half: Int, crop: Boolean): RegionLayer {
    val bounds = Rect(if (half == 1) page.width / 2 else 0, 0, if (half == 0) maxOf(1, page.width / 2) else page.width, page.height)
    var sample = 1
    while (maxOf(bounds.width(), bounds.height()) / sample > 1536) sample *= 2
    val image = decodeComicRegion(page, bounds, sample)
    val part = comicContentBounds(image, crop, -1)
    val source = Rect(bounds.left + (part.left.toLong() * bounds.width() / image.width).toInt(),
        (part.top.toLong() * bounds.height() / image.height).toInt(),
        bounds.left + (part.right.toLong() * bounds.width() / image.width).toInt(),
        (part.bottom.toLong() * bounds.height() / image.height).toInt())
    val trimmed = Bitmap.createBitmap(image, part.left, part.top, part.width(), part.height())
    if (trimmed !== image) image.recycle()
    return RegionLayer(source, trimmed, sample)
}

private fun visibleRegion(bounds: Rect, viewport: Size, scale: Float, x: Float, y: Float, previewSample: Int): RegionRequest? {
    if (viewport.isEmpty() || scale <= 0f || scale * previewSample <= 1f) return null
    var sample = 1
    while (sample * 2 * scale <= 1f) sample *= 2
    val grid = 128 * sample
    fun lower(origin: Float, start: Int) = start + floor(-origin / scale / grid).toInt() * grid
    fun upper(origin: Float, length: Float, start: Int) = start + ceil((length - origin) / scale / grid).toInt() * grid
    val visible = Rect(lower(x, bounds.left), lower(y, bounds.top),
        upper(x, viewport.width, bounds.left), upper(y, viewport.height, bounds.top))
    if (!visible.intersect(bounds)) return null
    while (visible.width().toLong() * visible.height() / sample / sample > 4_000_000L) sample *= 2
    return if (sample < previewSample) RegionRequest(visible, sample) else null
}

@Composable internal fun ComicRegionImage(page: ComicPage, index: Int, half: Int, crop: Boolean, viewport: Size,
    transform: IllustrationTransform, dimensions: (Size) -> Unit) {
    var retry by remember(page) { mutableIntStateOf(0) }
    key(page, half, crop, retry) {
        val result by produceState<Result<RegionLayer>?>(null) {
            value = runInterruptible(Dispatchers.IO) {
                try { Result.success(preview(page, half, crop)) }
                catch (e: IOException) { Result.failure(e) }
                catch (e: IllegalArgumentException) { Result.failure(e) }
            }
        }
        val base = result?.getOrNull()
        if (base == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (result == null) PageLoading() else PageError(index) { retry++ }
            }
        } else ComicRegionLayers(page, index, base, viewport, transform, dimensions)
    }
}

@Composable private fun ComicRegionLayers(page: ComicPage, index: Int, base: RegionLayer, viewport: Size,
    transform: IllustrationTransform, dimensions: (Size) -> Unit) {
    val bounds = base.rect
    LaunchedEffect(bounds) { dimensions(Size(bounds.width().toFloat(), bounds.height().toFloat())) }
    val scale = minOf(viewport.width / bounds.width(), viewport.height / bounds.height()) * transform.scale
    val x = (viewport.width - bounds.width() * scale) / 2 + transform.offset.x
    val y = (viewport.height - bounds.height() * scale) / 2 + transform.offset.y
    val request = visibleRegion(bounds, viewport, scale, x, y, base.sample)
    var detail by remember { mutableStateOf<RegionLayer?>(null) }
    LaunchedEffect(request) {
        if (request == null) { detail = null; return@LaunchedEffect }
        delay(65)
        detail = runInterruptible(Dispatchers.IO) {
            try { RegionLayer(request.rect, decodeComicRegion(page, request.rect, request.sample), request.sample) }
            catch (_: IOException) { null }
            catch (_: IllegalArgumentException) { null }
        }
    }
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = "第 ${index + 1} 页" }) {
        fun draw(layer: RegionLayer) {
            val rect = layer.rect
            drawImage(layer.bitmap.asImageBitmap(),
                dstOffset = IntOffset((x + (rect.left - bounds.left) * scale).roundToInt(), (y + (rect.top - bounds.top) * scale).roundToInt()),
                dstSize = IntSize((rect.width() * scale).roundToInt().coerceAtLeast(1), (rect.height() * scale).roundToInt().coerceAtLeast(1)))
        }
        draw(base)
        detail?.let(::draw)
    }
}
