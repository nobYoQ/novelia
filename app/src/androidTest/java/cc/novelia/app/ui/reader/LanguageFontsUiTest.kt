package cc.novelia.app.ui.reader

import android.graphics.Typeface
import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.Density
import cc.novelia.app.data.model.*
import cc.novelia.app.files.epub.parseEpubChapter
import cc.novelia.app.reader.CHAPTER_HEADING_PARAGRAPH
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.TextPart
import cc.novelia.app.reader.prepareReadingParagraphs
import cc.novelia.app.ui.components.base.AppText
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LanguageFontsUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun articleVersionBracketsUseTheSameEnglishFaceInTheTitleAndReader() {
        val title = "[v0.4.4] Novelia-面向绿站的原生安卓app"
        val fonts = LanguageFonts(chinese = FontChoice("serif"), english = FontChoice("monospace"))
            .withStyle(FontLanguage.Chinese, FontAppearance.Bold)
        val settings = ReaderSettings(mode = "zh", indent = false).withFonts(fonts)
        var paged: Spanned? = null
        compose.setContent {
            NoveliaTheme("dark", interfaceFonts = fonts) {
                AppText(title, Modifier.testTag("article-title"), style = MaterialTheme.typography.headlineMedium)
                val faces = rememberReaderFont(settings)
                val page = remember(faces) {
                    val paragraph = ReadingParagraph(0, listOf(TextPart(title, "gpt")))
                    measureEInkChapter(listOf(paragraph), settings, 600, 1000, Density(1f), faces = faces)
                }
                SideEffect { paged = page.layouts.getValue(0).text as Spanned }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("article-title").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val input = layouts.single().layoutInput
        val text = requireNotNull(paged)
        for (char in listOf('[', 'v', ']', '面')) {
            val index = title.indexOf(char)
            val expected = if (char == '面') Typeface.create(Typeface.SERIF, Typeface.BOLD) else Typeface.MONOSPACE
            val span = input.text.spanStyles.last { index in it.start until it.end }.item
            val actual = input.fontFamilyResolver.resolve(span.fontFamily, FontWeight.Normal, FontStyle.Normal, FontSynthesis.None).value
            assertEquals(char.toString(), expected, actual)
            val paint = TextPaint()
            text.getSpans(index, index + 1, MetricAffectingSpan::class.java).forEach { it.updateMeasureState(paint) }
            assertEquals(char.toString(), expected, paint.typeface)
        }
    }

    @Test fun fontPanelStylesReachComposeAndNativeTextAndPreserveInlineEmphasis() {
        var ui by mutableStateOf(LanguageFonts())
        var settings by mutableStateOf(ReaderSettings(mode = "zh", indent = false))
        val content = "正文 ABC"
        val paragraph = ReadingParagraph(0, listOf(TextPart(content, "gpt")))
        var page: MeasuredEInkChapter? = null
        compose.setContent {
            NoveliaTheme("light", interfaceFonts = ui) {
                Column {
                    InterfaceFontPreference(ui) { ui = it }
                    ReaderFontPreference(settings, null) { settings = it }
                    AppText(content, Modifier.testTag("styled-interface"))
                    val faces = rememberReaderFont(settings)
                    ReaderTextParagraph(paragraph, settings, settings.mode, Color.Black, {}, {}, null, faces) { _, _ -> }
                    val measured = remember(faces) {
                        val rich = paragraph.copy(parts = listOf(paragraph.parts.single().copy(
                            inline = listOf(InlineContent(0, 1, InlineKind.Bold)))))
                        measureEInkChapter(listOf(rich), settings, 600, 1000, Density(1f), faces = faces)
                    }
                    SideEffect { page = measured }
                }
            }
        }
        fun chooseStyle(style: String) {
            compose.onNodeWithTag("font-appearance").performClick()
            compose.onNodeWithText(style).performClick()
        }
        compose.onNodeWithTag("interface-font-settings").performClick()
        chooseStyle("斜体")
        compose.onNodeWithText("完成").performClick()
        compose.onNodeWithTag("reader-font-settings").performClick()
        compose.onNodeWithTag("font-language-en").performClick()
        chooseStyle("粗斜体")
        compose.onNodeWithTag("reader-font-option-monospace").performScrollTo().performClick()
        compose.onNodeWithTag("reader-font-preview-card").performScrollTo()
        saveTestScreenshot("font-panel-english-bold-italic.png")
        compose.onNodeWithText("完成").performClick()
        fun checkCompose(node: SemanticsNodeInteraction, expectedEnglish: Int) {
            val results = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            val input = results.single().layoutInput
            fun styleAt(index: Int, weight: FontWeight): Int {
                val run = input.text.spanStyles.last { index in it.start until it.end }.item
                return (input.fontFamilyResolver.resolve(run.fontFamily, weight, FontStyle.Normal, FontSynthesis.None).value as Typeface).style
            }
            assertEquals(Typeface.ITALIC, styleAt(0, FontWeight.Normal))
            assertEquals(Typeface.BOLD_ITALIC, styleAt(0, FontWeight.Bold))
            assertEquals(expectedEnglish, styleAt(3, FontWeight.Normal))
        }
        checkCompose(compose.onNodeWithTag("styled-interface"), Typeface.NORMAL)
        checkCompose(compose.onNode(hasText(content) and !hasTestTag("styled-interface"), useUnmergedTree = true), Typeface.BOLD_ITALIC)
        val text = page!!.layouts.getValue(0).text as Spanned
        for ((i, expected) in listOf(0 to Typeface.BOLD_ITALIC, 1 to Typeface.ITALIC, 3 to Typeface.BOLD_ITALIC)) {
            val paint = TextPaint()
            text.getSpans(i, i + 1, MetricAffectingSpan::class.java).forEach { it.updateMeasureState(paint) }
            assertEquals(expected, paint.typeface.style)
        }
    }

    @Test fun interfaceAndReaderEditOneLanguageAndInheritanceIsLive() {
        var ui by mutableStateOf(LanguageFonts())
        var reader by mutableStateOf(ReaderSettings())
        var active: LanguageFontFaces? = null
        compose.setContent {
            NoveliaTheme("light", interfaceFonts = ui) {
                Column {
                    InterfaceFontPreference(ui) { ui = it }
                    ReaderFontPreference(reader, null) { reader = it }
                    AppText("京都 ABC", Modifier.testTag("mixed-title"), language = FontLanguage.Japanese)
                    val resolved = rememberReaderFont(reader)
                    SideEffect { active = resolved }
                }
            }
        }
        compose.onNodeWithTag("interface-font-settings").performClick()
        for ((tag, family) in listOf("ja" to "serif", "en" to "monospace")) {
            compose.onNodeWithTag("font-language-$tag").performClick()
            compose.onNodeWithTag("reader-font-option-$family").performScrollTo().performClick()
        }
        compose.onNodeWithText("完成").performClick()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("mixed-title").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val input = layouts.single().layoutInput
        fun faceAt(index: Int): Any {
            val span = input.text.spanStyles.last { index in it.start until it.end }
            return input.fontFamilyResolver.resolve(span.item.fontFamily, FontWeight.Normal, FontStyle.Normal, FontSynthesis.None).value
        }
        assertEquals(Typeface.SERIF, faceAt(0))
        assertEquals(Typeface.MONOSPACE, faceAt(3))
        compose.onNodeWithTag("reader-font-settings").performClick()
        compose.onNodeWithTag("font-language-ja").performClick()
        compose.onNodeWithTag("reader-font-option-sans-serif").performScrollTo().performClick()
        compose.onNodeWithText("完成").performClick()
        compose.runOnIdle {
            assertNull(reader.readingFonts.english)
            assertEquals("serif", ui.japanese?.family)
            assertEquals(Typeface.SANS_SERIF, active!!.japanese.typeface)
            assertEquals(Typeface.MONOSPACE, active!!.english.typeface)
        }
    }

    @Test fun pagedTextUsesDifferentFacesForTheSameHanCharactersAndLatinRuns() {
        val faces = LanguageFontFaces(FontFace(Typeface.SERIF), FontFace(Typeface.SANS_SERIF), FontFace(Typeface.MONOSPACE))
        val paragraph = ReadingParagraph(0, listOf(TextPart("京都 ABC", "日文"), TextPart("京都 ABC", "gpt")))
        val chapter = measureEInkChapter(listOf(paragraph), ReaderSettings(mode = "jp-zh", indent = false), 600, 1000, Density(1f), faces = faces)
        val text = chapter.layouts.getValue(0).text as Spanned
        fun faceAt(index: Int): TextPaint = TextPaint().apply {
            text.getSpans(index, index + 1, MetricAffectingSpan::class.java).forEach { it.updateMeasureState(this) }
        }
        val first = text.indexOf("京都")
        val last = text.lastIndexOf("京都")
        assertEquals("ja", faceAt(first).textLocale.language)
        assertEquals(Typeface.SANS_SERIF, faceAt(first).typeface)
        assertEquals("zh", faceAt(last).textLocale.language)
        assertEquals(Typeface.SERIF, faceAt(last).typeface)
        assertEquals(Typeface.MONOSPACE, faceAt(text.lastIndexOf("ABC")).typeface)
    }

    @Test fun localTranslationFollowsDisplayLanguageInScrollAndPagedLayouts() {
        val title = "／１・そこに彼女はいた"
        val body = "二〇一六年，某日。她说「かな」。ABC"
        val book = parseEpubChapter("c", """<html xml:lang="ja"><head><title>$title</title></head>
            <body><p>$body</p></body></html>""", "zh", image = { null })!!.toReaderChapter()
        var settings by mutableStateOf(ReaderSettings(indent = false).withFonts(LanguageFonts(
            FontChoice("serif"), FontChoice("sans-serif"), FontChoice("monospace"))))
        var paged: MeasuredEInkChapter? = null
        compose.setContent {
            val fonts = rememberReaderFont(settings)
            val paragraphs = remember(settings.mode) { prepareReadingParagraphs(book, settings) }
            ReaderTextParagraph(paragraphs.single(), settings, settings.mode, Color.Black, {}, {}, null, fonts) { _, _ -> }
            val layout = remember(paragraphs, fonts) {
                measureEInkChapter(paragraphs, settings, 600, 1000, Density(1f), title = book.title, faces = fonts,
                    titleLanguage = book.headingLanguage)
            }
            SideEffect { paged = layout }
        }
        for (mode in listOf("zh", "jp", "zh-jp", "jp-zh", "zh")) {
            compose.runOnIdle { settings = settings.copy(mode = mode) }
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(body, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val input = layouts.single().layoutInput
            val expectedTag = if (mode == "zh") "zh" else "ja"
            val expectedFace = if (mode == "zh") Typeface.SERIF else Typeface.SANS_SERIF
            fun assertNative(text: Spanned, index: Int, tag: String, face: Typeface) {
                val paint = TextPaint()
                text.getSpans(index, index + 1, MetricAffectingSpan::class.java).forEach { it.updateMeasureState(paint) }
                assertEquals(tag, paint.textLocale.language)
                assertEquals(face, paint.typeface)
            }
            for (sample in listOf("年", "か", "A")) {
                val index = body.indexOf(sample)
                val face = if (sample == "A") Typeface.MONOSPACE else expectedFace
                val tag = if (sample == "A") "en" else expectedTag
                val span = input.text.spanStyles.last { index in it.start until it.end }.item
                assertEquals(tag, span.localeList!![0].language)
                assertEquals(face, input.fontFamilyResolver.resolve(span.fontFamily, FontWeight.Normal, FontStyle.Normal, FontSynthesis.None).value)
                assertNative(paged!!.layouts.getValue(0).text as Spanned, index, tag, face)
            }
            val heading = paged!!.layouts.getValue(CHAPTER_HEADING_PARAGRAPH).text as Spanned
            assertNative(heading, heading.indexOf("彼"), expectedTag, Typeface.create(expectedFace, Typeface.BOLD))
        }
    }
}
