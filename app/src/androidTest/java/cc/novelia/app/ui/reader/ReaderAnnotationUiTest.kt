package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.Note
import cc.novelia.app.data.model.NoteColor
import cc.novelia.app.data.model.NoteSelection
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.TextPart
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReaderAnnotationUiTest {
    @get:Rule val compose = createComposeRule()

    private fun share(label: String) {
        compose.onNodeWithText("分享").performClick()
        compose.onNodeWithText(label).assertIsDisplayed().performClick()
    }

    private fun more(label: String) {
        compose.onNodeWithText("更多").performClick()
        compose.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
    }

    private fun BodySpan.singleAnchor() = quote to requireNotNull(first.let {
        cc.novelia.app.reader.selectionFor(it.paragraph, it.part, it.start, it.end)
    })

    @Composable private fun TestCallout(selection: BodySpan, modifier: Modifier = Modifier, onLookup: (String) -> Unit = {}) {
        NoveliaTheme("light") {
            ReaderAnnotationCallout(selection, listOf(SelectionFragment(Rect(0f, 0f, 120f, 40f), emptyList())),
                note = null, color = NoteColor.Amber, onColor = {}, onUnderline = {}, onSaveText = {},
                onDelete = {}, onCompare = {}, onLookup = onLookup, onClose = {},
                onGlossary = {}, onReferences = {}, modifier = modifier)
        }
    }

    @Test fun calloutWrapsAfterFourWhenRoundingLeavesOnePixelTooLittle() {
        val selection = BodySpan(BodySelection(ReadingParagraph(0, listOf(TextPart("水車", "日文"))), 0, 0, 2))
        var width by mutableStateOf(340.dp)
        compose.setContent {
            // 48dp 取整为 53px，七个按钮需 371px。扣除内边距后两种宽度分别剩 370px 和 371px。
            CompositionLocalProvider(LocalDensity provides Density(1.1f)) {
                TestCallout(selection, Modifier.requiredWidth(width))
            }
        }
        fun top(label: String) = compose.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot.top
        assertTrue(top("对照") < top("查词翻译"))
        assertEquals(top("查词翻译"), top("取消选文"), 0f)
        compose.runOnIdle { width = 341.dp }
        assertEquals(top("对照"), top("取消选文"), 0f)
    }

    @Test fun calloutLookupUsesTheCurrentSelectionAndEnforcesTheSharedLimit() {
        val first = BodySelection(ReadingParagraph(0, listOf(TextPart("水车", "gpt"), TextPart("この水車", "日文"))), 1, 2, 4)
        val next = ReadingParagraph(1, listOf(TextPart("あ".repeat(2000), "日文")))
        fun extend(end: Int): BodySpan {
            val last = BodySelection(next, 0, 0, end)
            return BodySpan(listOf(first, last), last)
        }
        var selection by mutableStateOf(BodySpan(first))
        val lookups = mutableListOf<String>()
        compose.setContent { TestCallout(selection) { lookups.add(it) } }
        val lookup = compose.onNodeWithContentDescription("查词翻译")
        lookup.assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(listOf("水車"), lookups)
            selection = extend(1996) // 选词和段间的两个换行各占两个字符。
        }
        lookup.assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals("水車\n\n" + "あ".repeat(1996), lookups.last())
            selection = extend(1997)
        }
        compose.onNodeWithContentDescription("查词翻译（最多 2000 字）").assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle {
            selection = BodySpan(BodySelection(ReadingParagraph(0, listOf(TextPart("  ", "日文"))), 0, 0, 2))
        }
        lookup.assertIsNotEnabled()
        compose.runOnIdle { assertEquals(2, lookups.size) }
    }

    @Test fun shortWindowKeepsThePassageAndActionsReachable() {
        val paragraph = ReadingParagraph(0, listOf(TextPart("短屏上也能调整选文", "原文")))
        var copied = ""
        compose.setContent {
            val shortWindow = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current).apply {
                screenHeightDp = 400
            }
            CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides shortWindow) {
                NoveliaTheme("light", reducedMotion = true) {
                    ReaderParagraphSheet(paragraph, listOf(paragraph), emptyList(), {}, { copied = it }, {}, {}, {},
                        { _, _ -> }, {}, {}, {}, onShareCard = {}, onReplace = {})
                }
            }
        }
        val field = compose.onNodeWithTag("reader-selection-text")
        field.performScrollTo().performTextInputSelection(TextRange(1, 3))
        compose.onNodeWithText("复制选文").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("屏上", copied) }
        compose.onNodeWithText("分享").assertIsDisplayed()
        field.performScrollTo().assertIsDisplayed()
    }

    @Test fun backgroundTapClearsSelectionInBottomSheet() = checkBackgroundTap(reducedMotion = false)

    @Test fun backgroundTapClearsSelectionInReducedMotionDialog() = checkBackgroundTap(reducedMotion = true)

    @Test fun eInkExpansionAndTabSelectionReachTheirFinalFrameImmediately() {
        val paragraph = ReadingParagraph(0, listOf(TextPart("段落原文", "日文")))
        compose.setContent {
            NoveliaTheme("light", eInk = true, reducedMotion = false) {
                cc.novelia.app.ui.theme.AnnotationPanelTheme(androidx.compose.material3.MaterialTheme.colorScheme) {
                    ReaderParagraphSheet(paragraph, listOf(paragraph), emptyList(), {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {})
                }
            }
        }
        val panel = compose.onNodeWithTag("reader-paragraph-sheet")
        val before = panel.getUnclippedBoundsInRoot()
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithContentDescription("展开面板").performClick()
            compose.mainClock.advanceTimeByFrame()
            val expanded = panel.getUnclippedBoundsInRoot()
            assertTrue(expanded.bottom - expanded.top > before.bottom - before.top)
            compose.onNodeWithText("本段记录").performClick()
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("本段暂无书签与批注").assertIsDisplayed()
            val first = panel.captureToImage()
            compose.mainClock.advanceTimeBy(320)
            assertEquals(expanded, panel.getUnclippedBoundsInRoot())
            assertTrue("电子纸模式切换标签后应直接显示最终画面",
                first.asAndroidBitmap().sameAs(panel.captureToImage().asAndroidBitmap()))
        } finally { compose.mainClock.autoAdvance = true }
    }

    @Test fun selectionExposesToolsWithoutResizingThePanel() {
        val paragraph = ReadingParagraph(0, listOf(TextPart("在站台读书。", "gpt")))
        compose.setContent {
            NoveliaTheme("light", reducedMotion = false) {
                ReaderParagraphSheet(paragraph, listOf(paragraph), emptyList(), {}, {}, {}, {}, {}, { _, _ -> },
                    {}, {}, {}, onSpeak = {}, onReplace = {}, onShareCard = {}, onShareMultiple = {})
            }
        }
        val panel = compose.onNodeWithTag("reader-paragraph-sheet")
        val bounds = panel.getUnclippedBoundsInRoot()
        compose.onNodeWithText("复制段落").assertIsDisplayed()
        compose.onNodeWithText("更多").assertDoesNotExist()
        compose.onNodeWithText("全选").performClick()
        assertEquals(bounds, panel.getUnclippedBoundsInRoot())
        compose.onNodeWithText("复制选文").assertIsDisplayed()
        compose.onNodeWithText("分享").assertIsDisplayed()
        compose.onNodeWithText("查词翻译").assertDoesNotExist()
        more("查词翻译")
    }

    @Test fun paragraphLengthAndSavingDoNotMoveThePanelOrItsActions() {
        val paragraph = ReadingParagraph(4, listOf(TextPart("短句", "日文")))
        var versions by mutableStateOf<ReadingParagraph?>(null)
        var notes by mutableStateOf(emptyList<Note>())
        compose.setContent {
            NoveliaTheme("light") { AppInteractionMode(false, true) {
                ReaderParagraphSheet(paragraph, versions?.let(::listOf), notes, {}, {}, {}, {}, {},
                    onAnnotate = { span, _ ->
                        val (quote, selection) = span.singleAnchor()
                        notes = listOf(Note("mark", "book", "chapter", 4, quote, "", bookmarked = false, selection = selection))
                    }, onEditNote = {}, onDeleteNote = { notes = emptyList() }, onNotes = {})
            } }
        }
        val panel = compose.onNodeWithTag("reader-paragraph-sheet")
        val half = panel.getUnclippedBoundsInRoot()
        val selectionTab = compose.onNodeWithText("选文与对照").getUnclippedBoundsInRoot()
        val recordsTab = compose.onNodeWithText("本段记录").getUnclippedBoundsInRoot()
        val close = compose.onNodeWithContentDescription("继续阅读").getUnclippedBoundsInRoot()
        assertTrue(close.bottom <= selectionTab.top)
        assertEquals(half.left, selectionTab.left)
        assertEquals(selectionTab.right, recordsTab.left)
        assertTrue(half.right - recordsTab.right <= 1.dp)
        compose.runOnIdle {
            versions = paragraph.copy(parts = paragraph.parts + TextPart("另一种译文，".repeat(100), "gpt"))
        }
        assertEquals(half, panel.getUnclippedBoundsInRoot())
        compose.onNodeWithTag("reader-version-1").performClick()
        assertEquals(half, panel.getUnclippedBoundsInRoot())
        val field = compose.onNodeWithTag("reader-selection-text")
        field.performTextInputSelection(TextRange(0, 3))
        val underline = compose.onNodeWithText("划线")
        val actionBounds = underline.getUnclippedBoundsInRoot()
        val textBounds = field.getUnclippedBoundsInRoot()
        underline.assertIsDisplayed().performClick()
        assertEquals(textBounds, field.getUnclippedBoundsInRoot())
        assertEquals(actionBounds, compose.onNodeWithText("取消划线").getUnclippedBoundsInRoot())
        assertEquals(half, panel.getUnclippedBoundsInRoot())
        compose.onNodeWithText("删除记录").assertDoesNotExist()
        compose.onNodeWithText("本段记录").performClick()
        compose.onNodeWithText("另一种").assertIsDisplayed()
        compose.onNodeWithContentDescription("记录操作").performClick()
        compose.onNodeWithText("删除记录").performClick()
        compose.onNodeWithText("本段暂无书签与批注").assertIsDisplayed()
        compose.onNodeWithText("选文与对照").performClick()
        compose.onNodeWithTag("reader-selection-count").assertTextEquals("已选择 3 字")
        compose.onNodeWithContentDescription("展开面板").performClick()
        val expanded = panel.getUnclippedBoundsInRoot()
        assertTrue(expanded.bottom - expanded.top > half.bottom - half.top)
        compose.onNodeWithContentDescription("收起面板").performClick()
        assertEquals(half, panel.getUnclippedBoundsInRoot())
    }

    @Test fun tappingMarkedTextSelectsTheMatchingRecordAndRemovesOnlyThatRecord() = checkMarkedTextTap(false)

    @Test fun eInkTapsCanSelectAndRemoveMarkedText() = checkMarkedTextTap(true)

    private fun checkMarkedTextTap(eInk: Boolean) {
        val text = "正文开头\n甲乙丙丁戊己"
        val paragraph = ReadingParagraph(4, listOf(TextPart(text, "gpt")))
        val start = text.indexOf('甲')
        // 旧笔记按唯一摘录重定位，与包含它的一条较长划线重叠。
        val underline = Note("line", "book", "chapter", 4, "甲乙丙丁戊", "", bookmarked = false,
            selection = NoteSelection("gpt", start = start, end = start + 5))
        val note = underline.copy(id = "note", quote = "乙丙丁", text = "笔记正文", selection = NoteSelection("gpt", start = 0, end = 3))
        var notes by mutableStateOf(listOf(underline, note))
        var editing: Note? = null
        compose.setContent {
            NoveliaTheme("light") { AppInteractionMode(eInk, eInk) {
                ReaderParagraphSheet(paragraph, listOf(paragraph), notes, {}, {}, {}, {}, {}, { _, _ -> },
                    onEditNote = { editing = it }, onDeleteNote = { removed -> notes = notes.filterNot { it.id == removed.id } },
                    onNotes = {})
            } }
        }
        val field = compose.onNodeWithTag("reader-selection-text")
        fun tapCharacter(offset: Int, hold: Boolean = false) {
            val layouts = mutableListOf<TextLayoutResult>()
            field.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val glyph = layouts.single().getBoundingBox(offset).center
            field.performTouchInput {
                val point = glyph + Offset(16.dp.toPx(), 16.dp.toPx())
                if (hold) longClick(point) else click(point)
            }
        }
        tapCharacter(start + 2, hold = true)
        compose.onNodeWithTag("reader-selection-count").assertTextEquals("已选择 3 字")
        compose.onNodeWithText("笔记正文").assertIsDisplayed()
        compose.onNodeWithText("编辑笔记").performClick()
        compose.runOnIdle { assertEquals(note.id, editing?.id) }
        compose.onNodeWithText("删除笔记").performClick()
        compose.runOnIdle { assertEquals(listOf(underline), notes) }
        tapCharacter(start + 4)
        compose.onNodeWithTag("reader-selection-count").assertTextEquals("已选择 5 字")
        tapCharacter(start + 5)
        compose.onNodeWithText("取消划线").assertDoesNotExist()
        tapCharacter(start)
        compose.onNodeWithText("取消划线").performClick()
        compose.runOnIdle { assertTrue(notes.isEmpty()) }
        compose.onNodeWithText("划线").assertIsEnabled()
    }

    private fun checkBackgroundTap(reducedMotion: Boolean) {
        val text = "前文 喜欢的句子 后文"
        val paragraph = ReadingParagraph(4, listOf(TextPart(text, "gpt")))
        var cardText = ""
        var copied = ""
        compose.setContent {
            NoveliaTheme("light") { AppInteractionMode(false, reducedMotion) {
                ReaderParagraphSheet(paragraph, listOf(paragraph), emptyList(), { fail("点击空白关闭了面板") }, { copied = it }, {}, {}, {},
                    { _, _ -> }, {}, {}, {}, onShareCard = { cardText = it.quote })
            } }
        }

        val sheet = compose.onNodeWithTag("reader-paragraph-sheet")
        val field = compose.onNodeWithTag("reader-selection-text")
        val count = compose.onNodeWithTag("reader-selection-count")
        field.performTextInputSelection(TextRange(3, 8))
        compose.onNodeWithText("复制选文").assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle { assertEquals("喜欢的句子", copied) }
        sheet.performTouchInput { swipe(Offset(4f, centerY), Offset(4f, centerY / 2)) }
        count.assertTextEquals("已选择 5 字")
        sheet.performTouchInput { click(Offset(4f, centerY)) }
        count.assertTextEquals("长按并拖动选取文字")
        compose.onNodeWithText("划线").assertDoesNotExist()
        share("生成段落卡")
        compose.runOnIdle { assertEquals(text, cardText) }

        compose.onNodeWithText("全选").performTouchInput { click() }
        count.assertTextEquals("已选择 ${text.length} 字")
        sheet.performTouchInput { click(Offset(4f, centerY)) }
        count.assertTextEquals("长按并拖动选取文字")
        compose.onNodeWithText("复制选文").assertDoesNotExist()

        compose.onNodeWithText("全选").performTouchInput { click() }
        field.performScrollTo().performTouchInput { click(Offset(width * .8f, height * .8f)) }
        count.assertTextEquals("长按并拖动选取文字")
    }

    @Test fun exactSelectionAndVersionSwitchUseTheChosenText() {
        val passage = "那些喜欢的句子，我总会在页边轻轻画一道线。列车慢下来时，我刚好读完这一页，窗外已经能看见站台了。"
        val selected = TextRange(2, 7)
        val visible = ReadingParagraph(4, listOf(TextPart(passage, "gpt")))
        val all = visible.copy(parts = listOf(TextPart("日本語の原文", "日文")) + visible.parts)
        var shared = ""
        var cardText = ""
        var lookup = ""
        var replacement = ""
        var multiple: ParagraphShareStart? = null
        var spoken: Pair<String, NoteSelection>? = null
        var saved: Pair<String, NoteSelection>? = null
        compose.setContent {
            NoveliaTheme("dark") {
                ReaderParagraphSheet(visible, listOf(all), emptyList(), {}, {}, { shared = it }, { lookup = it }, {},
                    { span, _ -> saved = span.singleAnchor() }, {}, {}, {}, onSpeak = { spoken = it.singleAnchor() },
                    onReplace = { replacement = it }, onShareCard = { cardText = it.quote }, onShareMultiple = { multiple = it })
            }
        }
        compose.onNodeWithText("划线").assertDoesNotExist()
        compose.onNodeWithText("选文工具").assertDoesNotExist()
        val shareOptions = listOf("分享文本", "生成段落卡", "选择多段")
        shareOptions.forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        saveTestScreenshot("paragraph-tools-idle.png")
        shareOptions.forEach(::share)
        compose.runOnIdle {
            assertEquals(passage, shared)
            assertEquals(passage, cardText)
            assertEquals(ParagraphShareStart(4, cardText, "gpt", 0), multiple)
        }
        compose.onNodeWithTag("reader-selection-text").performScrollTo().performTextInputSelection(selected)
        shareOptions.forEach(::share)
        compose.onNodeWithText("复制选文").assertIsDisplayed()
        more("查词翻译")
        compose.onNodeWithText("划线").performClick()
        more("朗读选文")
        more("替换选文")
        compose.runOnIdle {
            assertEquals("喜欢的句子", shared)
            assertEquals(shared, cardText)
            assertEquals(shared, lookup)
            assertEquals(shared, replacement)
            assertEquals(ParagraphShareStart(4, shared, "gpt", 0), multiple)
            assertEquals(shared to NoteSelection("gpt", start = selected.start, end = selected.end), saved)
            assertEquals(saved, spoken)
        }
        saveTestScreenshot("paragraph-tools-selected.png")
        compose.onNodeWithContentDescription("展开面板").performClick()
        compose.onNodeWithTag("reader-version-0").performScrollTo()
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        val screenshot = java.io.File(instrumentation.targetContext.getExternalFilesDir("reader-screenshots"), "selection-panel.png")
        instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
            screenshot.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        compose.onNodeWithTag("reader-version-0").performScrollTo().performClick()
        compose.onNodeWithTag("reader-selection-text").assertTextContains("日本語の原文")
        compose.onNodeWithText("写批注").assertIsEnabled()
        compose.onNodeWithText("更多").assertIsDisplayed()
        shareOptions.forEach(::share)
        compose.runOnIdle {
            assertEquals("日本語の原文", shared)
            assertEquals(shared, cardText)
            assertEquals(ParagraphShareStart(4, shared, "original", 0), multiple)
        }
        compose.onNodeWithTag("reader-selection-text").performTextInputSelection(TextRange(0, 3))
        compose.onNodeWithText("写批注").performClick()
        share("生成段落卡")
        compose.runOnIdle { assertEquals("日本語", cardText) }
        compose.runOnIdle { assertEquals("日本語" to NoteSelection("original", start = 0, end = 3), saved) }
    }
}
