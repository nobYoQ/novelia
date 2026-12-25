package cc.novelia.app.ui.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import cc.novelia.app.data.images.BookCoverStore
import cc.novelia.app.data.images.validateRasterImage
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.ui.components.base.AppDialog
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.feedback.StickerSnackbarHost
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val coverAspect = 2f / 3f

internal suspend fun loadCoverPreview(context: Context, file: File): Bitmap {
    require(file.length() <= 16L * 1024 * 1024) { "封面图片不能超过 16 MB，可选择保存原图" }
    validateRasterImage(file, 8192)
    // 同一份已校正方向的采样图用于预览和导出，避免旋转照片取景错位。
    val request = ImageRequest.Builder(context).data(file).size(2048, 2048).scale(Scale.FIT).precision(Precision.INEXACT)
        .allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build()
    val result = context.imageLoader.execute(request) as? SuccessResult ?: error("无法解码封面")
    return result.drawable.toBitmap()
}

internal fun illustrationCoverRect(width: Int, height: Int, position: Float): Rect {
    val unit = minOf(width / 2, height / 3)
    val w = if (unit > 0) 2 * unit else (height * coverAspect).roundToInt().coerceIn(1, width)
    val h = if (unit > 0) 3 * unit else (width / coverAspect).roundToInt().coerceIn(1, height)
    val horizontal = width.toLong() * 3 > height.toLong() * 2
    val fraction = position.coerceIn(0f, 1f)
    val x = ((width - w) * if (horizontal) fraction else .5f).roundToInt()
    val y = ((height - h) * if (horizontal) .5f else fraction).roundToInt()
    return Rect(x, y, x + w, y + h)
}

internal suspend fun saveIllustrationCover(context: Context, store: BookCoverStore, ref: BookRef,
    revision: Long, bitmap: Bitmap, position: Float) = withContext(Dispatchers.IO) {
    val rect = illustrationCoverRect(bitmap.width, bitmap.height, position)
    val file = File.createTempFile("illustration-cover-", ".png", context.cacheDir)
    try {
        val crop = Bitmap.createBitmap(bitmap, rect.left, rect.top, rect.width(), rect.height())
        try {
            file.outputStream().use { check(crop.compress(Bitmap.CompressFormat.PNG, 100, it)) { "无法生成封面" } }
        } finally { if (crop !== bitmap) crop.recycle() }
        store.replace(ref, revision) { file.inputStream() }
    } finally { file.delete() }
}

@Composable internal fun IllustrationCoverCrop(bitmap: Bitmap, title: String, busy: Boolean,
    snackbar: SnackbarHostState, onDismiss: () -> Unit, onConfirm: (Float) -> Unit) {
    var position by rememberSaveable { mutableFloatStateOf(.5f) }
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val rect = illustrationCoverRect(bitmap.width, bitmap.height, position)
    val horizontal = bitmap.width.toLong() * 3 > bitmap.height.toLong() * 2
    val overflow = if (horizontal) bitmap.width - rect.width() else bitmap.height - rect.height()
    AppDialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().heightIn(max = 540.dp).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("封面取景", style = MaterialTheme.typography.titleLarge)
                Text(title, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.aspectRatio(coverAspect).background(Color.Black).testTag("illustration-cover-frame")
                        .pointerInput(bitmap, busy) {
                            if (!busy && overflow > 0) detectDragGestures { change, distance ->
                                change.consume()
                                val delta = if (horizontal) distance.x * rect.width() / size.width
                                    else distance.y * rect.height() / size.height
                                position = (position - delta / overflow).coerceIn(0f, 1f)
                            }
                        }) {
                        drawImage(image, srcOffset = IntOffset(rect.left, rect.top),
                            srcSize = IntSize(rect.width(), rect.height()),
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                    }
                    Box(Modifier.align(Alignment.BottomCenter)) { StickerSnackbarHost(snackbar) }
                }
                if (overflow > 0) {
                    Text(if (horizontal) "左右调整取景" else "上下调整取景", style = MaterialTheme.typography.labelMedium)
                    Slider(value = position, onValueChange = { position = it }, enabled = !busy,
                        modifier = Modifier.testTag("illustration-cover-position").semantics { contentDescription = "封面取景位置" })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    AppTextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
                    AppTextButton(onClick = { onConfirm(position) }, enabled = !busy) { Text(if (busy) "正在保存…" else "使用此封面") }
                }
            }
        }
    }
}
