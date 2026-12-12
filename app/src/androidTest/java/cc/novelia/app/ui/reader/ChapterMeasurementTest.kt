package cc.novelia.app.ui.reader

import android.graphics.Typeface
import androidx.compose.ui.unit.Density
import cc.novelia.app.data.model.FontLanguage
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.TextPart
import cc.novelia.app.ui.theme.LanguageFontFaces
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** 为同步断言提供与阅读器相同的排版入口。 */
internal fun measureEInkChapter(paragraphs: List<ReadingParagraph>, settings: ReaderSettings, width: Int, height: Int, density: Density,
    readerTypeface: Typeface = Typeface.SANS_SERIF, title: String = "", faces: LanguageFontFaces = LanguageFontFaces.uniform(readerTypeface),
    titleLanguage: FontLanguage? = null, checkCancelled: () -> Unit = {}): MeasuredEInkChapter = runBlocking {
    measurePagedChapter(paragraphs, settings, width, height, density, readerTypeface, title, faces, titleLanguage, checkCancelled)
}

class ChapterMeasurementTest {
    @Test fun longChapterKeepsHeadingLineBreaksAndParagraphAnchorsAcrossWorkers() = runBlocking {
        val paragraphs = List(211) { index ->
            ReadingParagraph(index, listOf(TextPart("第 $index 段" + "中日文对照。".repeat(80), "gpt"),
                TextPart("日本語の原文です。", "日文", secondary = true)))
        }
        suspend fun measure(workers: Int) = measureChapterLines(paragraphs, ReaderSettings(parallel = true), 320, 640,
            Density(1f), LanguageFontFaces.uniform(Typeface.SANS_SERIF), "长章标题", null, {}, workers)
        val expected = measure(1)
        val actual = measure(3)
        assertEquals(expected.lines, actual.lines)
        assertEquals(expected.layouts.keys.toList(), actual.layouts.keys.toList())
        assertEquals(expected.layouts.mapValues { it.value.text.toString() }, actual.layouts.mapValues { it.value.text.toString() })
    }
}
