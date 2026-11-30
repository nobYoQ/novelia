package cc.novelia.app.sharing

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import cc.novelia.app.files.exporting.safeArchiveName
import coil.fetch.SourceResult
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.Options
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 从本地文件或图片加载器读取原始字节，导出时沿用看图的缓存及网络请求头。 */
@OptIn(coil.annotation.ExperimentalCoilApi::class)
internal suspend fun <T> withIllustrationFile(context: Context, model: Any, action: suspend (File) -> T): T =
    withContext(Dispatchers.IO) {
        if (model is File) return@withContext action(model)
        require(model is String) { "无法读取这张插图的原文件" }
        val loader = context.imageLoader
        loader.diskCache?.openSnapshot(model)?.use { return@withContext action(it.data.toFile()) }
        val options = Options(context, diskCachePolicy = CachePolicy.READ_ONLY)
        val fetcher = loader.components.newFetcher(Uri.parse(model), options, loader)?.first
        val result = fetcher?.fetch() as? SourceResult ?: throw IOException("无法读取插图")
        result.source.use { action(it.file().toFile()) }
    }

internal data class IllustrationFormat(val mime: String, val extension: String)

internal fun illustrationFormat(file: File): IllustrationFormat {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val mime = requireNotNull(bounds.outMimeType?.takeIf { it.startsWith("image/") }) { "无法识别插图格式" }
    val extension = when (mime) {
        "image/jpeg" -> "jpg"
        else -> requireNotNull(MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)) { "无法识别插图扩展名" }
    }
    return IllustrationFormat(mime, extension)
}

internal fun illustrationName(book: String, chapter: String, number: Int, format: IllustrationFormat, pageLabel: String = "插图$number"): String {
    fun label(value: String) = value.take(value.offsetByCodePoints(0, minOf(24, value.codePointCount(0, value.length))))
    val stem = listOf(label(book), label(chapter), pageLabel).filter { it.isNotBlank() }.joinToString("－")
    return "${safeArchiveName(stem, "插图$number")}.${format.extension}"
}

internal suspend fun File.copyIllustrationTo(output: OutputStream) {
    inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
        }
    }
}

@RequiresApi(29)
internal suspend fun saveIllustrationToAlbum(context: Context, file: File, name: String, mime: String): Uri {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, mime)
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Novelia")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)) { "无法创建相册图片" }
    try {
        requireNotNull(resolver.openOutputStream(uri)).use { file.copyIllustrationTo(it) }
        currentCoroutineContext().ensureActive()
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        check(resolver.update(uri, values, null, null) == 1) { "图片未能保存至相册" }
        return uri
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
}

internal fun illustrationExportDirectory(context: Context) = File(context.cacheDir, "illustrations")

internal suspend fun stageIllustration(context: Context, original: File, format: IllustrationFormat): File {
    val directory = illustrationExportDirectory(context).apply { mkdirs() }
    val expiry = System.currentTimeMillis() - 48L * 60 * 60 * 1000
    directory.listFiles()?.filter { it.isFile && it.lastModified() < expiry }?.forEach { it.delete() }
    val file = File.createTempFile("illustration-", ".${format.extension}", directory)
    try {
        file.outputStream().use { original.copyIllustrationTo(it) }
        return file
    } catch (e: Exception) {
        file.delete()
        throw e
    }
}

internal fun shareIllustration(context: Context, staged: File, name: String, mime: String): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", staged, name)
    val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newUri(context.contentResolver, name, uri)
    return Intent.createChooser(send, "分享图片")
}
