package cc.novelia.app.sharing

import java.io.DataOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 各绘制块的 RGB 扫描行共用一个 PNG 压缩流，导出时只需保留一块位图。 */
internal suspend fun CardArtwork.writeLongPng(page: Int, qr: Boolean, output: OutputStream) {
    val png = DataOutputStream(output)
    png.writeLong(0x89504e470d0a1a0aUL.toLong())
    val header = ByteBuffer.allocate(13).putInt(width).putInt(height).put(8).put(2).array()
    png.writeChunk("IHDR", header)

    val pixels = IntArray(width)
    val row = ByteArray(1 + width * 3) // 首字节 0 表示该行不使用 PNG 滤波器。
    val compressed = ByteArray(32 * 1024)
    val deflater = Deflater(Deflater.BEST_SPEED)
    fun writeCompressedData() {
        val count = deflater.deflate(compressed)
        if (count > 0) png.writeChunk("IDAT", compressed, count)
    }
    try {
        for (section in 0 until sectionCount) {
            currentCoroutineContext().ensureActive()
            val bitmap = renderSection(page, qr, section)
            try {
                for (y in 0 until bitmap.height) {
                    bitmap.getPixels(pixels, 0, width, 0, y, width, 1)
                    var offset = 1
                    for (pixel in pixels) {
                        row[offset++] = (pixel ushr 16).toByte()
                        row[offset++] = (pixel ushr 8).toByte()
                        row[offset++] = pixel.toByte()
                    }
                    deflater.setInput(row)
                    while (!deflater.needsInput()) writeCompressedData()
                }
            } finally { bitmap.recycle() }
        }
        deflater.finish()
        while (!deflater.finished()) writeCompressedData()
    } finally { deflater.end() }
    png.writeChunk("IEND", byteArrayOf())
}

private fun DataOutputStream.writeChunk(name: String, bytes: ByteArray, length: Int = bytes.size) {
    val type = name.toByteArray(Charsets.US_ASCII)
    writeInt(length)
    write(type)
    write(bytes, 0, length)
    val crc = CRC32().apply { update(type); update(bytes, 0, length) }
    writeInt(crc.value.toInt())
}
