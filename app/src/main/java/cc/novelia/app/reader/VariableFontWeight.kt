package cc.novelia.app.reader

import android.graphics.Typeface
import android.os.Build
import java.io.File
import java.io.RandomAccessFile

internal data class LoadedReaderFont(val regular: Typeface, val bold: Typeface? = null) {
    companion object {
        fun fromFile(file: File): LoadedReaderFont {
            val original = Typeface.createFromFile(file)
            val range = fontWeightRange(file)
            if (range == null) {
                if (original.isBold || (Build.VERSION.SDK_INT >= 28 && original.weight == 400)) return LoadedReaderFont(original)
                // Android 按原字重加 300 来请求粗体，极细静态字体可能仍低于合成加粗阈值。
                // 只给合成用的副本标记常规字重，正常显示保留文件原始笔画。
                val base = Typeface.Builder(file).setWeight(400).setItalic(original.isItalic).build() ?: original
                val boldStyle = if (base.isItalic) Typeface.BOLD_ITALIC else Typeface.BOLD
                return LoadedReaderFont(original, Typeface.create(base, boldStyle))
            }
            fun instance(weight: Int): Typeface? = Typeface.Builder(file)
                .setFontVariationSettings("'wght' " + weight.toFloat().coerceIn(range))
                .setWeight(weight).setItalic(original.isItalic).build()
            return LoadedReaderFont(instance(400) ?: original, instance(700))
        }
    }
}

/** 只读取字体自身的 OpenType wght 轴；系统回退字体也可能带轴，不能用它来判断导入文件。 */
internal fun fontWeightRange(file: File): ClosedFloatingPointRange<Float>? = RandomAccessFile(file, "r").use { input ->
    val end = input.length()
    fun uint32() = input.readInt().toLong() and 0xffffffffL
    if (end < 12) return null
    if (input.readInt() == 0x74746366) { // ttcf，Android 默认使用集合的第一款字体
        input.skipBytes(4)
        if (uint32() == 0L || end < 16) return null
        val first = uint32()
        if (first + 12 > end) return null
        input.seek(first + 4)
    }
    val tables = input.readUnsignedShort()
    input.skipBytes(6)
    if (input.filePointer + 16L * tables > end) return null
    repeat(tables) {
        val tag = input.readInt()
        input.skipBytes(4)
        val offset = uint32()
        val size = uint32()
        if (tag != 0x66766172) return@repeat // fvar
        if (size < 16 || offset + size > end) return null
        input.seek(offset)
        if (input.readInt() != 0x00010000) return null
        val axes = input.readUnsignedShort()
        input.skipBytes(2)
        val count = input.readUnsignedShort()
        val stride = input.readUnsignedShort()
        if (axes < 16 || stride < 20 || axes + count.toLong() * stride > size) return null
        for (i in 0 until count) {
            input.seek(offset + axes + i.toLong() * stride)
            if (input.readInt() != 0x77676874) continue // wght
            val min = input.readInt() / 65536f
            input.skipBytes(4)
            val max = input.readInt() / 65536f
            return (min..max).takeIf { min <= max }
        }
        return null
    }
    null
}
