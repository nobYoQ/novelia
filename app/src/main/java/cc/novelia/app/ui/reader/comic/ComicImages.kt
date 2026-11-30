package cc.novelia.app.ui.reader.comic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import cc.novelia.app.reader.ComicPage
import cc.novelia.app.reader.ComicStrip
import cc.novelia.app.reader.IllustrationTransform
import cc.novelia.app.reader.transformIllustration
import cc.novelia.app.files.comic.comicImageOrientation
import cc.novelia.app.ui.components.media.RecoveringAsyncImage
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.theme.appReducedMotion
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.roundToInt

@Composable internal fun ComicPagedImage(page: ComicPage, index: Int, preferences: cc.novelia.app.data.model.ComicPreferences,
    half: Int, onTap: (Float, Float, Boolean) -> Boolean) {
    var viewport by remember { mutableStateOf(Size.Zero) }
    var image by remember(page, half, preferences.cropBorders) {
        mutableStateOf(Size(page.width.toFloat() / if (half < 0) 1 else 2, page.height.toFloat()))
    }
    val initial = remember(viewport, image, preferences.fitWidth) {
        if (!preferences.fitWidth || viewport.isEmpty()) IllustrationTransform() else {
            val fit = minOf(viewport.width / image.width, viewport.height / image.height)
            val scale = maxOf(1f, viewport.width / (fit * image.width))
            IllustrationTransform(scale, androidx.compose.ui.geometry.Offset(0f, ((image.height * fit * scale - viewport.height) / 2f).coerceAtLeast(0f)))
        }
    }
    var transform by remember(page, viewport, initial, half) { mutableStateOf(initial) }
    val regionCapable = page.regionDecodable && maxOf(page.width, page.height) > 3072
    val gestures = rememberTransformableState { zoom, pan, _ ->
        val nativeScale = if (regionCapable && !viewport.isEmpty()) maxOf(image.width / viewport.width, image.height / viewport.height) else 1f
        transform = transformIllustration(transform, viewport, image, zoom = zoom, pan = pan, maxScale = maxOf(5f, initial.scale, nativeScale))
    }
    val latestTap by rememberUpdatedState(onTap)
    Box(Modifier.fillMaxSize().clipToBounds()
        .semantics { stateDescription = "${(transform.scale * 100).roundToInt()}%" }
        .onSizeChanged { viewport = Size(it.width.toFloat(), it.height.toFloat()) }
        .transformable(state = gestures, canPan = { delta ->
            val fit = minOf(viewport.width / image.width, viewport.height / image.height)
            val horizontal = kotlin.math.abs(delta.x) > kotlin.math.abs(delta.y)
            transform.scale > 1f && if (horizontal) image.width * fit * transform.scale > viewport.width + 1f
                else image.height * fit * transform.scale > viewport.height + 1f
        })
        .pointerInput(page, viewport) {
            detectTapGestures(onTap = { latestTap(it.x / size.width.coerceAtLeast(1), it.y / size.height.coerceAtLeast(1), false) }, onDoubleTap = {
                if (latestTap(it.x / size.width.coerceAtLeast(1), it.y / size.height.coerceAtLeast(1), true)) return@detectTapGestures
                transform = if (transform.scale > 1f) IllustrationTransform()
                    else transformIllustration(transform, viewport, image, centroid = it, zoom = 2.5f)
            })
        }) {
        if (regionCapable) {
            ComicRegionImage(page, index, half, preferences.cropBorders, viewport, transform) { image = it }
        } else ComicImage(page, index, Modifier.fillMaxSize().graphicsLayer {
            scaleX = transform.scale
            scaleY = transform.scale
            translationX = transform.offset.x
            translationY = transform.offset.y
        }, crop = preferences.cropBorders, half = half, onDimensions = { image = it })
    }
}

@Composable internal fun ComicStripImage(page: ComicPage, strip: ComicStrip, width: Int, modifier: Modifier) {
    if (strip.top == 0 && strip.bottom == page.height) {
        ComicImage(page, strip.page, modifier)
        return
    }
    var retry by remember(page, strip) { mutableIntStateOf(0) }
    val bitmap by produceState<Result<Bitmap>?>(null, page, strip, width, retry) {
        value = null
        value = withContext(Dispatchers.IO) {
            try { Result.success(decodeStrip(page, strip, width)) }
            catch (e: IOException) { Result.failure(e) }
            catch (e: IllegalArgumentException) { Result.failure(e) }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val part = bitmap
        when {
            part == null -> PageLoading()
            part.isFailure -> PageError(strip.page) { retry++ }
            else -> Image(part.getOrThrow().asImageBitmap(), "第 ${strip.page + 1} 页",
                Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        }
    }
}

@Suppress("DEPRECATION") // API 26–30 使用带 isShareable 参数的构造方法。
private fun decodeStrip(page: ComicPage, strip: ComicStrip, width: Int): Bitmap {
    val limit = width.coerceIn(1, 2048)
    var sample = 1
    while (page.width / sample > minOf(limit * 1.5f, 2048f)) sample *= 2
    if (!page.regionDecodable) {
        // GIF/BMP 的平台解码器只能读取整帧。先限制位图内存，再取出当前可见区间。
        while ((page.width.toLong() / sample) * (page.height.toLong() / sample) > 4_000_000) sample *= 2
        val frame = BitmapFactory.decodeFile(page.file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("无法解码漫画页")
        val top = (strip.top.toLong() * frame.height / page.height).toInt().coerceAtMost(frame.height - 1)
        val bottom = (strip.bottom.toLong() * frame.height / page.height).toInt().coerceIn(top + 1, frame.height)
        return Bitmap.createBitmap(frame, 0, top, frame.width, bottom - top).also { if (it !== frame) frame.recycle() }
    }
    val decoder = BitmapRegionDecoder.newInstance(page.file.path, false) ?: throw IOException("无法解码漫画页")
    return try {
        // 根据 EXIF 将显示方向上的纵向区间映射回原文件，解码后再校正方向。
        val region = when (page.orientation) {
            3, 4 -> Rect(0, decoder.height - strip.bottom, decoder.width, decoder.height - strip.top)
            5, 6 -> Rect(strip.top, 0, strip.bottom, decoder.height)
            7, 8 -> Rect(decoder.width - strip.bottom, 0, decoder.width - strip.top, decoder.height)
            else -> Rect(0, strip.top, decoder.width, strip.bottom)
        }
        val bitmap = decoder.decodeRegion(region, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("无法解码漫画区域")
        val matrix = comicImageOrientation(page.orientation)
        if (matrix.isIdentity) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    } finally { decoder.recycle() }
}

@Composable private fun ComicImage(page: ComicPage, index: Int, modifier: Modifier, crop: Boolean = false,
    half: Int = -1, onDimensions: (Size) -> Unit = {}) {
    val context = LocalContext.current
    val request = remember(page, context, crop, half) {
        ImageRequest.Builder(context).data(page.file).size(3072, 3072).apply {
            if (crop || half >= 0) transformations(ComicPageTransform(crop, half))
        }.build()
    }
    var retry by remember(page) { mutableIntStateOf(0) }
    key(page, retry) {
        var loading by remember { mutableStateOf(true) }
        var failed by remember { mutableStateOf(false) }
        Box(modifier, contentAlignment = Alignment.Center) {
            RecoveringAsyncImage(request, "第 ${index + 1} 页", Modifier.fillMaxSize(),
                onSuccess = { success ->
                    loading = false
                    val drawable = success.result.drawable
                    if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0)
                        onDimensions(Size(drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat()))
                }, onError = { loading = false; failed = true })
            if (loading) PageLoading()
            if (failed) PageError(index) { retry++ }
        }
    }
}

@Composable internal fun PageLoading(darkBackground: Boolean = true) {
    val color = if (darkBackground) Color.White else MaterialTheme.colorScheme.primary
    if (appReducedMotion()) Text("正在加载…", color = color, style = MaterialTheme.typography.labelMedium)
    else CircularProgressIndicator(Modifier.size(24.dp), color = color)
}

@Composable internal fun PageError(index: Int, darkBackground: Boolean = true, retry: () -> Unit) {
    val color = if (darkBackground) Color.White else MaterialTheme.colorScheme.onSurface
    Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("第 ${index + 1} 页加载失败", color = color, style = MaterialTheme.typography.bodySmall)
        AppTextButton(onClick = retry, colors = ButtonDefaults.textButtonColors(contentColor = color)) { Text("重试") }
    }
}
