package cc.novelia.app.files.comic

import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import cc.novelia.app.data.model.ArchivePage
import java.io.File
import java.io.IOException

internal fun epubImagePage(file: File): ArchivePage {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val orientation = if (bounds.outMimeType == "image/jpeg") {
        try { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } catch (_: IOException) { 1 }
    } else 1
    val swap = orientation in 5..8
    val width = if (swap) bounds.outHeight else bounds.outWidth
    val height = if (swap) bounds.outWidth else bounds.outHeight
    if (width <= 0 || height <= 0 || height.toLong() > width.toLong() * 512) return ArchivePage(file.name, 3, 4, regionDecodable = false)
    return ArchivePage(file.name, width, height, orientation, bounds.outMimeType in setOf("image/jpeg", "image/png", "image/webp"))
}
