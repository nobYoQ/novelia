package cc.novelia.app.ui.reader

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.data.model.*
import cc.novelia.app.reader.*
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.NoveliaTheme
import cc.novelia.app.ui.theme.FontFace
import cc.novelia.app.ui.theme.nativeTypeface
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import java.io.File

class VariableFontWeightTest {
    @get:Rule val compose = createComposeRule()

    @Test fun italicBaseAndUserEmphasisKeepBothStyleFlags() {
        val italic = Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)
        val face = FontFace(italic, appearance = FontAppearance.Regular)
        assertEquals(Typeface.BOLD_ITALIC, face.nativeTypeface(Typeface.BOLD).style)
        assertEquals(Typeface.BOLD_ITALIC, FontFace(Typeface.DEFAULT, appearance = FontAppearance.Bold)
            .nativeTypeface(Typeface.ITALIC).style)
    }

    private fun pixels(face: Typeface, sample: String = FontLanguage.English.sample): Bitmap =
        Bitmap.createBitmap(800, 128, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawText(sample, 5f, 96f, Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = 80f })
        }

    @Test fun staticFilesKeepTheirOutlinesAndOnlySynthesizeMissingBold() {
        val args = InstrumentationRegistry.getArguments()
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val files = args.getString("staticFonts")?.split(',')?.map { File(app.getExternalFilesDir(null), it) }
            ?: listOfNotNull(File("/system/fonts").listFiles().orEmpty().sortedBy { !it.name.contains("Roboto") }
                .firstOrNull { it.extension == "ttf" && fontWeightRange(it) == null })
        org.junit.Assume.assumeTrue(files.isNotEmpty())
        val sample = args.getString("staticSample") ?: FontLanguage.English.sample
        fun ink(bitmap: Bitmap): Long {
            val colors = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(colors, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            return colors.sumOf { (it ushr 24).toLong() }
        }
        for (file in files) {
            val source = Typeface.createFromFile(file)
            val loaded = LoadedReaderFont.fromFile(file)
            val face = FontFace(loaded.regular, boldTypeface = loaded.bold)
            val regular = pixels(face.nativeTypeface(), sample)
            val bold = pixels(face.nativeTypeface(Typeface.BOLD), sample)
            assertTrue(file.name, regular.sameAs(pixels(source, sample)))
            if (source.isBold) assertTrue(file.name, regular.sameAs(bold))
            else assertTrue(file.name, ink(bold) > ink(regular))
        }
    }

    @Test fun panelAndEpubEmphasisDrawTheActualWeightOutlines() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val requested = InstrumentationRegistry.getArguments().getString("weightFont")
        val source = if (requested != null) File(app.getExternalFilesDir(null), requested).also { assertTrue(it.isFile) }
            else File("/system/fonts").listFiles().orEmpty().sortedBy { !it.name.startsWith("Roboto") }
                .firstOrNull { it.extension == "ttf" && fontWeightRange(it)?.let { r -> 400f in r && 700f in r } == true }
        assumeNotNull(source)
        val file = requireNotNull(source)
        val root = File(app.cacheDir, "weight-test-" + System.nanoTime()).apply { mkdirs() }
        val context = object : ContextWrapper(app) {
            override fun getFilesDir() = root
            override fun getApplicationContext() = this
        }
        val sample = FontLanguage.English.sample
        fun reference(weight: Int) = pixels(requireNotNull(Typeface.Builder(file)
            .setFontVariationSettings("'wght' " + weight).setWeight(weight).build()))
        val regular = reference(400)
        val bold = reference(700)
        assertFalse("测试字体的两档字形应有可见差异", regular.sameAs(bold))
        var open by mutableStateOf(true)
        try {
            val imported = runBlocking { file.inputStream().use { ReaderFontStore.importStream(context, file.name, it) } }
            val previousInstall = object : ContextWrapper(context) {
                override fun getFilesDir() = File(root, "old-install")
            }
            val existing = File(previousInstall.filesDir, "reader-fonts/" + imported.id + ".font")
            existing.parentFile!!.mkdirs()
            file.copyTo(existing)
            val reloaded = requireNotNull(ReaderFontStore.load(previousInstall, FontChoice("custom", imported)))
            assertTrue(regular.sameAs(pixels(reloaded.regular)))
            assertTrue(bold.sameAs(pixels(requireNotNull(reloaded.bold))))
            var settings by mutableStateOf(ReaderSettings(indent = false).withFonts(
                LanguageFonts(english = FontChoice("custom", imported)).withStyle(FontLanguage.English, FontAppearance.Regular)))
            val part = TextPart(sample, "gpt", inline = listOf(InlineContent(0, 1, InlineKind.Bold)))
            var page: Spanned? = null
            compose.setContent {
                CompositionLocalProvider(LocalContext provides context) {
                    NoveliaTheme("light") {
                        val faces = rememberReaderFont(settings)
                        val measured = remember(faces) { measureEInkChapter(listOf(ReadingParagraph(0, listOf(part))),
                            settings, 900, 500, Density(1f), faces = faces).layouts.getValue(0).text as Spanned }
                        SideEffect { page = measured }
                        if (open) ReaderFontDialog(settings, null, { open = false }) { settings = it }
                    }
                }
            }
            compose.onNodeWithTag("font-language-en").performClick()
            fun preview(): Bitmap {
                val layouts = mutableListOf<TextLayoutResult>()
                compose.onNodeWithTag("reader-font-preview", useUnmergedTree = true).assertTextEquals(sample)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val input = layouts.single().layoutInput
                return pixels(input.fontFamilyResolver.resolve(input.style.fontFamily, FontWeight.Normal,
                    FontStyle.Normal, FontSynthesis.None).value as Typeface)
            }
            compose.onNodeWithText("字体在本机不可用", substring = true).assertDoesNotExist()
            assertTrue("面板常规应绘制 wght=400", regular.sameAs(preview()))
            compose.runOnIdle {
                val text = requireNotNull(page)
                for ((index, expected) in listOf(0 to bold, 1 to regular)) {
                    val paint = TextPaint()
                    text.getSpans(index, index + 1, MetricAffectingSpan::class.java).forEach { it.updateMeasureState(paint) }
                    assertTrue("原书强调必须选择实际字重", expected.sameAs(pixels(paint.typeface)))
                }
            }
            if (requested != null) saveTestScreenshot("variable-font-regular.png")
            compose.onNodeWithTag("font-appearance").performClick()
            compose.onNodeWithText("粗体").performClick()
            assertTrue("面板粗体应绘制 wght=700", bold.sameAs(preview()))
            if (requested != null) saveTestScreenshot("variable-font-bold.png")
        } finally {
            compose.runOnIdle { open = false }
            root.deleteRecursively()
        }
    }
}
