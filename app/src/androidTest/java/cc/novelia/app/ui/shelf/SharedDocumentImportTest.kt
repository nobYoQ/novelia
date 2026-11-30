package cc.novelia.app.ui.shelf

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.asAndroidBitmap
import cc.novelia.app.ui.reader.comic.loadComicVolume
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.MainActivity
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.model.ComicReadingMode
import cc.novelia.app.data.model.ShelfLocation
import cc.novelia.app.files.importing.documentImportLock
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** 仅创建、清理本次测试的文件和书籍；分享通过真实 Activity 分发和 ContentResolver 导入。 */
class SharedDocumentImportTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
    private val prefix = "分享测试-${UUID.randomUUID()}"
    private val files = mutableListOf<File>()

    private lateinit var priorLocation: ShelfLocation
    @Before fun ready() = runBlocking { app.initialization.await(); priorLocation = app.store.state.value.lastShelfLocation }

    @After fun cleanup() {
        app.store.state.value.books.filter { it.book.title.startsWith(prefix) }.forEach { app.store.removeDocument(it.book.ref.id) }
        files.forEach { it.delete() }
        app.store.update { it.copy(lastShelfLocation = priorLocation) }
    }

    @Test fun bookPickerAcceptsGenericProviderTypesAndRetainsEverySelectedUri() {
        val contract = cc.novelia.app.ui.components.documents.OpenBookDocuments()
        val intent = contract.createIntent(app, Unit)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertTrue(intent.hasCategory(Intent.CATEGORY_OPENABLE))
        assertEquals("*/*", intent.type)
        assertFalse(intent.hasExtra(Intent.EXTRA_MIME_TYPES))
        assertTrue(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
        val first = Uri.parse("content://files/one.cbz")
        val second = Uri.parse("content://files/two.cb7")
        val result = Intent().apply {
            clipData = ClipData.newRawUri("漫画", first).apply { addItem(ClipData.Item(second)) }
        }
        assertEquals(listOf(first, second), contract.parseResult(android.app.Activity.RESULT_OK, result))
        assertTrue(contract.parseResult(android.app.Activity.RESULT_CANCELED, null).isEmpty())
    }

    @Test fun largeImageEpubOpensOnTheSavedPage() {
        val count = 360
        val file = File(app.store.exportsDir, "$prefix.epub")
        files += file
        ZipOutputStream(file.outputStream()).use { zip ->
            fun text(name: String, value: String) {
                zip.putNextEntry(ZipEntry(name)); zip.write(value.toByteArray()); zip.closeEntry()
            }
            text("META-INF/container.xml", "<container><rootfile full-path='book.opf'/></container>")
            val manifest = (1..count).joinToString("") { "<item id='p$it' href='$it.png' media-type='image/png'/>" }
            val spine = (1..count).joinToString("") { "<itemref idref='p$it'/>" }
            text("book.opf", "<package><manifest>$manifest</manifest><spine>$spine</spine></package>")
            val bitmap = Bitmap.createBitmap(180, 240, Bitmap.Config.ARGB_8888)
            for (i in 1..count) {
                bitmap.eraseColor(android.graphics.Color.rgb(220, i % 128, i / 128))
                zip.putNextEntry(ZipEntry("$i.png")); bitmap.compress(Bitmap.CompressFormat.PNG, 100, zip); zip.closeEntry()
            }
            bitmap.recycle()
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
        ActivityScenario.launch<MainActivity>(share(listOf(uri), "application/epub+zip")).use {
            compose.waitUntil(60_000) { importedCount() == 1 }
            val ref = app.store.state.value.books.single { it.book.title == prefix }.book.ref
            val index = app.store.documentIndex(ref.id)
            assertEquals(count, index.epubImagePages.size)
            assertTrue(index.chapters.all { it.comicPageTokens?.size == 1 })
            app.store.savePosition(ref, cc.novelia.app.data.model.Position("p180", 1))
            val screenTimes = mutableListOf<Long>()
            repeat(3) { attempt ->
                val button = if (attempt == 0) compose.onNodeWithText("阅读") else compose.onNodeWithTag("shelf-continue-reading")
                button.assertExists()
                val start = android.os.SystemClock.elapsedRealtime()
                button.performClick()
                compose.waitUntil(30_000) {
                    if (compose.onAllNodesWithContentDescription("第 180 页").fetchSemanticsNodes().isEmpty()) false else {
                        val screen = compose.onNodeWithTag("comic-reader").captureToImage().asAndroidBitmap()
                        val color = screen.getPixel(screen.width / 2, screen.height / 2)
                        android.graphics.Color.red(color) == 220 && android.graphics.Color.green(color) == 52
                    }
                }
                screenTimes += android.os.SystemClock.elapsedRealtime() - start
                compose.onNodeWithText("180 / 360").performClick()
                compose.onNodeWithContentDescription("返回").performClick()
                compose.waitForIdle()
            }
            val loadTimes = List(5) {
                val start = android.os.SystemClock.elapsedRealtime()
                val volume = runBlocking { requireNotNull(app.store.loadComicVolume(ref.id)) }
                assertEquals(count, volume.pages.size)
                android.os.SystemClock.elapsedRealtime() - start
            }
            android.util.Log.i("ComicOpenTiming", "pages=$count clickToPixelMs=$screenTimes volumeLoadMs=$loadTimes")
        }
    }

    @Test fun coldShareImportsTextAndRecreationDoesNotReplayIt() {
        val uri = fixture("txt", "第一章 开始\n这是系统分享导入的正文。$prefix")
        val intent = share(listOf(uri), "text/plain").putExtra(Intent.EXTRA_TEXT, "不应当搜索此文件说明")
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            awaitBooks(1)
            compose.onNodeWithTag("import-results").performClick()
            compose.onNodeWithText("成功 · 已加入书架").assertExists()
            // 在结果面板打开时重建，导入清单和已完成状态必须继续保留。
            scenario.recreate()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("成功 · 已加入书架").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("成功 · 已加入书架").assertIsDisplayed()
            compose.onNodeWithText("开始阅读").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("这是系统分享导入的正文。$prefix", substring = true).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(1, importedCount())
        }
    }

    @Test fun cbzOpensInComicReaderAndKeepsThePageAcrossModesAndRecreation() {
        val previousMode = app.store.state.value.comicReadingMode
        app.store.update { it.copy(comicReadingMode = ComicReadingMode.RightToLeft) }
        val file = File(app.store.exportsDir, "$prefix.cbz")
        files += file
        ZipOutputStream(file.outputStream()).use { zip ->
            listOf(10, 2, 1).forEach { number ->
                val image = Bitmap.createBitmap(160, if (number == 2) 1500 else 240, Bitmap.Config.ARGB_8888)
                image.eraseColor(android.graphics.Color.rgb(number * 20, 100, 120))
                zip.putNextEntry(ZipEntry("$number.png"))
                image.compress(Bitmap.CompressFormat.PNG, 100, zip)
                zip.closeEntry()
                image.recycle()
            }
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
        try {
            ActivityScenario.launch<MainActivity>(share(listOf(uri), "application/vnd.comicbook+zip")).use { scenario ->
                awaitBooks(1)
                val ref = app.store.state.value.books.single { it.book.title == prefix }.book.ref
                compose.onNodeWithTag("import-results").performClick()
                compose.onNodeWithText("开始阅读").performClick()
                fun awaitText(label: String) = compose.waitUntil(15_000) {
                    compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
                }
                awaitText("1 / 3")
                compose.onNodeWithContentDescription("漫画显示设置").assertDoesNotExist()
                compose.onNodeWithText("1 / 3").performClick()
                compose.onNodeWithContentDescription("页缩略图").performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("跳到第 3 页").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithContentDescription("跳到第 3 页").performClick()
                awaitText("3 / 3")
                compose.onNodeWithContentDescription("漫画页操作").performClick()
                compose.onNodeWithText("添加本页书签").performClick()
                compose.waitUntil { app.store.state.value.notes.any { it.key == ref.key && it.comicPage && it.paragraph == 2 } }
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    val chapter = app.store.documentIndex(ref.id).chapters.single()
                    val name = cc.novelia.app.sharing.illustrationName(prefix, chapter.title, 3,
                        cc.novelia.app.sharing.IllustrationFormat("image/png", "png"), "第3页")
                    val collection = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    val resolver = app.contentResolver
                    var saved: Uri? = null
                    try {
                        compose.onNodeWithText("保存原图").performClick()
                        compose.waitUntil(10_000) {
                            saved = resolver.query(collection, arrayOf("_id"), "_display_name = ? AND is_pending = 0", arrayOf(name), null)
                                ?.use { if (it.moveToFirst()) android.content.ContentUris.withAppendedId(collection, it.getLong(0)) else null }
                            saved != null
                        }
                        val original = java.util.zip.ZipFile(file).use { it.getInputStream(it.getEntry("10.png")).use { input -> input.readBytes() } }
                        assertArrayEquals(original, resolver.openInputStream(requireNotNull(saved))!!.use { it.readBytes() })
                    } finally { saved?.let { resolver.delete(it, null, null) } }
                }
                compose.onNodeWithContentDescription("关闭漫画页操作").performClick()
                compose.onNodeWithContentDescription("上一页").performClick()
                compose.onNodeWithContentDescription("上一页").performClick()
                awaitText("1 / 3")
                compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("第 1 页").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithContentDescription("第 1 页").performTouchInput { doubleClick(center) }
                compose.onNode(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "250%")).assertExists()
                compose.onNodeWithContentDescription("第 1 页").performTouchInput { doubleClick(center) }
                compose.onNodeWithContentDescription("第 1 页").performTouchInput { swipeRight() }
                awaitText("2 / 3")
                compose.onNodeWithText("2 / 3").performClick()
                compose.onNodeWithText("从右向左").performClick()
                compose.onNodeWithText("纵向条漫").performClick()
                assertEquals(ComicReadingMode.RightToLeft, app.store.state.value.comicReadingMode)
                assertEquals(ComicReadingMode.Webtoon, app.store.state.value.books.single { it.book.ref == ref }.comicPreferences.mode)
                val strip = compose.onNodeWithTag("comic-strip")
                strip.performTouchInput { doubleClick(center) }
                strip.assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "200%"))
                strip.performTouchInput { doubleClick(center) }
                strip.assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "100%"))
                compose.onNodeWithContentDescription("下一屏").performClick()
                compose.waitUntil(10_000) { (app.store.state.value.positions[ref.key]?.offset ?: 0) > 0 }
                compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("第 2 页").fetchSemanticsNodes().isNotEmpty() }
                val position = app.store.state.value.positions.getValue(ref.key)
                scenario.recreate()
                awaitText("2 / 3")
                assertEquals(position.offset, app.store.state.value.positions.getValue(ref.key).offset)
                compose.onNodeWithText("纵向条漫").performClick()
                compose.onNodeWithText("从左向右").performClick()
                compose.waitUntil(10_000) { app.store.state.value.books.single { it.book.ref == ref }.comicPreferences.mode == ComicReadingMode.LeftToRight }
                assertEquals(position.offset, app.store.state.value.positions.getValue(ref.key).offset)
                compose.onNodeWithText("从左向右").performClick()
                compose.onNodeWithText("纵向条漫").performClick()
                compose.onNodeWithTag("comic-strip").assertExists()
                assertEquals(position.offset, app.store.state.value.positions.getValue(ref.key).offset)
                compose.onNodeWithText("纵向条漫").performClick()
                compose.onNodeWithText("从左向右").performClick()
                compose.onNodeWithContentDescription("第 2 页").performTouchInput { swipeLeft() }
                awaitText("3 / 3")
                compose.onNodeWithText("3 / 3").performClick()
                compose.onNodeWithContentDescription("返回").performClick()
                compose.onNodeWithTag("shelf-medium").assertTextEquals("漫画")
                compose.onNodeWithTag("shelf-continue-reading").performClick()
                awaitText("3 / 3")
                assertTrue(app.store.state.value.positions.getValue(ref.key).chapterCompleted)
                compose.onNodeWithText("3 / 3").performClick()
                compose.onNodeWithContentDescription("上一页").performClick()
                awaitText("2 / 3")
                compose.onNodeWithContentDescription("漫画页操作").performClick()
                compose.onNodeWithText("本书书签（1）").assertExists()
                compose.onNode(hasText(" · 第 3 页", substring = true) and hasClickAction()).performClick()
                awaitText("3 / 3")
                compose.onNodeWithContentDescription("上一页").performClick()
                awaitText("2 / 3")
                compose.onNodeWithContentDescription("返回").performClick()
                compose.onNodeWithText("我的").performClick()
                compose.onNodeWithText("书签与笔记").performScrollTo().performClick()
                compose.onNodeWithText(prefix).assertExists()
                compose.onAllNodesWithText("回到原文").onFirst().performScrollTo().performClick()
                awaitText("3 / 3")
            }
        } finally { app.store.update { it.copy(comicReadingMode = previousMode) } }
    }

    @Test fun imageEpubTurnsAcrossSpineAndResumesAtOriginalChapterId() {
        val previousMode = app.store.state.value.comicReadingMode
        app.store.update { it.copy(comicReadingMode = ComicReadingMode.LeftToRight) }
        val file = File(app.store.exportsDir, "$prefix.epub")
        files += file
        ZipOutputStream(file.outputStream()).use { zip ->
            fun text(name: String, contents: String) {
                zip.putNextEntry(ZipEntry(name)); zip.write(contents.toByteArray()); zip.closeEntry()
            }
            text("META-INF/container.xml", """<container><rootfile full-path="book.opf"/></container>""")
            text("book.opf", """<package><manifest><item id="first" href="10.png" media-type="image/png"/><item id="second" href="2.png" media-type="image/png"/></manifest><spine><itemref idref="first"/><itemref idref="second"/></spine></package>""")
            for (i in listOf(2, 10)) {
                val bitmap = Bitmap.createBitmap(100, 150, Bitmap.Config.ARGB_8888)
                zip.putNextEntry(ZipEntry("$i.png"))
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, zip)
                bitmap.recycle(); zip.closeEntry()
            }
        }
        try {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
            ActivityScenario.launch<MainActivity>(share(listOf(uri), "application/epub+zip")).use {
                awaitBooks(1)
                val key = app.store.state.value.books.single { it.book.title == prefix }.book.ref.key
                compose.onNodeWithText("阅读").performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithText("1 / 2").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("1 / 2").performClick()
                compose.onNodeWithContentDescription("上一话").assertIsNotEnabled()
                compose.onNodeWithContentDescription("下一话").performClick()
                compose.waitUntil(10_000) { app.store.state.value.positions[key]?.chapterId == "second" }
                compose.onNodeWithContentDescription("上一话").performClick()
                compose.waitUntil(10_000) { app.store.state.value.positions[key]?.chapterId == "first" }
                compose.onNodeWithText("目录").performClick()
                compose.onNodeWithText("章节目录").assertIsDisplayed()
                compose.onAllNodesWithText("1 页").onLast().performClick()
                compose.waitUntil(10_000) { app.store.state.value.positions[key]?.chapterId == "second" }
                assertEquals(1, app.store.state.value.positions.getValue(key).index)
                compose.onNodeWithContentDescription("返回").performClick()
                compose.onNodeWithTag("shelf-medium").assertTextEquals("漫画")
                compose.onNodeWithTag("shelf-continue-reading").performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithText("2 / 2").fetchSemanticsNodes().isNotEmpty() }
                assertEquals("second", app.store.state.value.positions[key]?.chapterId)
            }
        } finally { app.store.update { it.copy(comicReadingMode = previousMode) } }
    }

    @Test fun multiChapterArchiveOffersBothLayoutsBeforePublishing() {
        for (grouped in listOf(true, false)) {
            val file = File(app.store.exportsDir, "$prefix-$grouped.cbz")
            files += file
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.setComment(grouped.toString())
                for (name in listOf("第10话", "第2话")) {
                    zip.putNextEntry(ZipEntry("作品/$name/1.png"))
                    Bitmap.createBitmap(20, 30, Bitmap.Config.ARGB_8888).also {
                        it.compress(Bitmap.CompressFormat.PNG, 100, zip); it.recycle()
                    }
                    zip.closeEntry()
                }
            }
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
            ActivityScenario.launch<MainActivity>(share(listOf(uri), "application/zip")).use { scenario ->
                compose.waitUntil(15_000) { compose.onAllNodesWithText("选择漫画分话方式").fetchSemanticsNodes().isNotEmpty() }
                if (grouped) scenario.recreate()
                compose.onNodeWithText("第2话 · 1 页").assertExists()
                compose.onNodeWithText(if (grouped) "按目录分话" else "整包作为一话").performClick()
                val title = file.nameWithoutExtension
                compose.waitUntil(15_000) { app.store.state.value.books.any { it.book.title == title } }
                val ref = app.store.state.value.books.single { it.book.title == title }.book.ref
                val chapters = app.store.documentIndex(ref.id).chapters
                assertEquals(if (grouped) listOf("第2话", "第10话") else listOf("全册"), chapters.map { it.title })
            }
        }
    }

    @Test fun comicEpubUsesAnchorsFromBookDetailsAndReaderDirectory() {
        val file = File(app.store.exportsDir, "$prefix.epub")
        files += file
        ZipOutputStream(file.outputStream()).use { zip ->
            fun text(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name)); zip.write(content.toByteArray()); zip.closeEntry()
            }
            text("META-INF/container.xml", "<container><rootfile full-path='book.opf'/></container>")
            text("book.opf", "<package><manifest><item id='page' href='pages.xhtml' media-type='application/xhtml+xml'/>" +
                "<item id='nav' href='nav.xhtml' properties='nav' media-type='application/xhtml+xml'/>" +
                "<item id='image' href='i.png' media-type='image/png'/></manifest><spine><itemref idref='page'/></spine></package>")
            text("pages.xhtml", "<html><body><p id='a'><img src='i.png'/></p><p><img src='i.png'/></p><p id='b'><img src='i.png'/></p></body></html>")
            text("nav.xhtml", "<html><body><nav epub:type='toc'><ol><li><a href='pages.xhtml#a'>开场画面</a></li>" +
                "<li><a href='pages.xhtml#b'>终场画面</a></li></ol></nav></body></html>")
            zip.putNextEntry(ZipEntry("i.png"))
            Bitmap.createBitmap(30, 40, Bitmap.Config.ARGB_8888).also { it.compress(Bitmap.CompressFormat.PNG, 100, zip); it.recycle() }
            zip.closeEntry()
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
        ActivityScenario.launch<MainActivity>(share(listOf(uri), "application/epub+zip")).use {
            awaitBooks(1)
            compose.onNodeWithText("阅读").performClick()
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("comic-reader").fetchSemanticsNodes().isNotEmpty() }
            val ref = app.store.state.value.books.single { it.book.title == prefix }.book.ref
            compose.onNodeWithText("1 / 3").performClick()
            compose.onNodeWithContentDescription("书籍详情").performClick()
            compose.onNodeWithText("目录 2").performClick()
            compose.onNodeWithText("终场画面").performClick()
            compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.index == 3 }
            compose.onNodeWithText("3 / 3").performClick()
            compose.onNodeWithText("目录").performClick()
            compose.onNode(hasText("开场画面") and hasAnyAncestor(hasTestTag("comic-chapter-panel")) and hasClickAction()).performClick()
            compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.index == 1 }
        }
    }

    @Test fun mixedEpubCanSwitchShelvesAndKeepTextAndImagePages() {
        val file = File(app.store.exportsDir, "$prefix.epub")
        files += file
        ZipOutputStream(file.outputStream()).use { zip ->
            fun text(name: String, value: String) {
                zip.putNextEntry(ZipEntry(name)); zip.write(value.toByteArray()); zip.closeEntry()
            }
            text("META-INF/container.xml", "<container><rootfile full-path='book.opf'/></container>")
            text("book.opf", "<package><manifest><item id='p' href='p.xhtml'/><item id='i' href='i.png' media-type='image/png'/></manifest><spine><itemref idref='p'/><itemref idref='i'/></spine></package>")
            text("p.xhtml", "<html><body><p>版权说明 $prefix</p></body></html>")
            zip.putNextEntry(ZipEntry("i.png"))
            Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).also { it.compress(Bitmap.CompressFormat.PNG, 100, zip); it.recycle() }
            zip.closeEntry()
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
        ActivityScenario.launch<MainActivity>(share(listOf(uri), "application/epub+zip")).use {
            awaitBooks(1)
            compose.onNodeWithContentDescription("管理 $prefix").performClick()
            compose.onNodeWithText("书籍详情").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("阅读方式 · 自动识别").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("阅读方式 · 自动识别").performClick()
            compose.onNodeWithText("作为漫画阅读").performClick()
            compose.onNodeWithText("开始阅读").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("版权说明 $prefix").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("1 / 2").performClick()
            compose.onNodeWithContentDescription("漫画显示设置").performClick()
            compose.onNodeWithText("拆分横跨页").performScrollTo().performClick()
            compose.onNodeWithText("裁去白边").performClick()
            compose.onNodeWithText("适合宽度").performClick()
            compose.onNodeWithContentDescription("关闭漫画显示设置").performClick()
            compose.onNodeWithContentDescription("下一页").performClick()
            val ref = app.store.state.value.books.single { it.book.title == prefix }.book.ref
            compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.chapterId == "i" }
            compose.onNodeWithContentDescription("下一页").performClick()
            compose.onNodeWithContentDescription("下一页").assertIsNotEnabled()
            val item = app.store.state.value.books.single { it.book.title == prefix }
            assertEquals(cc.novelia.app.data.model.BookMedium.Comic, item.book.medium)
            assertEquals("i", app.store.state.value.positions[item.book.ref.key]?.chapterId)
            assertTrue(item.comicPreferences.splitWide && item.comicPreferences.fitWidth && item.comicPreferences.cropBorders)
        }
    }

    @Test fun dismissedImportStaysClosedAfterRecreationAndNextBatchCanBeShown() {
        val uri = fixture("txt", "关闭提示后仍保留正文 $prefix")
        ActivityScenario.launch<MainActivity>(share(listOf(uri), "text/plain")).use { scenario ->
            awaitBooks(1)
            compose.onNodeWithText("已准备好阅读").assertDoesNotExist()
            compose.onNodeWithContentDescription("关闭导入结果").performClick()
            compose.onNodeWithTag("import-status").assertDoesNotExist()
            scenario.recreate()
            compose.onNodeWithTag("import-status").assertDoesNotExist()
            compose.onNodeWithTag("shelf-tab-0").performClick()
            compose.onNodeWithTag("shelf-tab-1").performClick()
            compose.onNodeWithTag("import-status").assertDoesNotExist()
            assertEquals(1, importedCount())

            // 同一文件的新批次也应显示；关闭提示不会删除书籍或破坏去重。
            lateinit var original: Intent
            scenario.onActivity { original = Intent(it.intent) }
            try {
                scenario.onActivity { it.startActivity(share(listOf(uri), "text/plain")) }
                compose.waitUntil(10_000) { compose.onAllNodesWithText("文件已在书架中").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("阅读").assertIsDisplayed()
                compose.onNodeWithContentDescription("关闭导入结果").performClick()
                compose.onNodeWithTag("import-status").assertDoesNotExist()
                assertEquals(1, importedCount())
            } finally { scenario.onActivity { it.intent = original } }
        }
    }

    @Test fun openWithImportsOnColdAndWarmLaunchAndKeepsDuplicatesOut() {
        val text = fixture("txt", "打开方式正文 $prefix")
        val epub = epubFixture()
        fun open(uri: Uri, type: String) = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).setPackage(app.packageName)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        ActivityScenario.launch<MainActivity>(open(text, "text/plain")).use { scenario ->
            awaitBooks(1)
            scenario.recreate()
            assertEquals(1, importedCount())
            lateinit var original: Intent
            scenario.onActivity { original = Intent(it.intent) }
            try {
                scenario.onActivity { it.startActivity(open(text, "application/octet-stream")) }
                compose.waitForIdle()
                scenario.onActivity { it.startActivity(open(epub, "application/epub+zip")) }
                awaitBooks(2)
                scenario.onActivity { assertEquals(Intent.ACTION_VIEW, it.intent.action) }
                compose.onNodeWithTag("import-results").performClick()
                compose.onAllNodesWithText("开始阅读").onFirst().performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithText(prefix, substring = true).fetchSemanticsNodes().isNotEmpty() }
                assertEquals(2, importedCount())
            } finally { scenario.onActivity { it.intent = original } }
        }
    }

    @Test fun warmClipShareImportsBooksAndReportsUnsupportedFiles() {
        val epub = epubFixture()
        val srt = fixture("srt", "1\n00:00:01,000 --> 00:00:02,000\n字幕正文 $prefix")
        val bad = fixture("pdf", "不支持的文件 $prefix")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var launchIntent: Intent
            scenario.onActivity { launchIntent = Intent(it.intent) }
            try {
                compose.waitUntil(10_000) { compose.onAllNodesWithText("我的", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("我的").performClick()
                val intent = share(listOf(epub, srt, bad), "application/octet-stream", clipOnly = true).apply {
                    // 从现有页面模拟 onNewIntent，不另建一个由分享 Intent 标识的任务。
                    flags = flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv()
                }
                scenario.onActivity { it.startActivity(intent) }
                awaitBooks(2)
                scenario.onActivity { assertEquals(Intent.ACTION_SEND_MULTIPLE, it.intent.action) }
                compose.onNodeWithTag("import-results").performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithText("失败 · " + cc.novelia.app.data.model.supportedBookFiles).fetchSemanticsNodes().isNotEmpty() }
                assertEquals(setOf("epub", "srt"), app.store.state.value.books.filter { it.book.title.startsWith(prefix) }
                    .map { app.store.documentIndex(it.book.ref.id).format }.toSet())
            } finally {
                // ActivityScenario 用初始 Intent 匹配生命周期；setIntent 后需恢复身份才能观测关闭。
                scenario.onActivity { it.intent = launchIntent }
            }
        }
    }

    @Test fun anotherShareWaitsForTheRunningBatchAndDuplicatesKeepOneBook() {
        val first = fixture("txt", "第一本正文 $prefix", "first")
        val second = fixture("txt", "第二本正文 $prefix", "second")
        runBlocking { documentImportLock.lock() }
        var locked = true
        try {
            ActivityScenario.launch<MainActivity>(share(listOf(first), "text/plain")).use { scenario ->
                compose.waitUntil(10_000) { compose.onAllNodesWithText("正在导入 0/1").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithContentDescription("关闭导入结果").assertDoesNotExist()
                scenario.onActivity { it.startActivity(share(listOf(second), "text/plain")) }
                compose.waitForIdle()
                scenario.recreate()
                documentImportLock.unlock()
                locked = false
                awaitBooks(2)
                scenario.onActivity { it.startActivity(share(listOf(first), "text/plain")) }
                compose.onNodeWithTag("import-results").performClick()
                compose.waitUntil(10_000) { compose.onAllNodesWithText("重复 · 书架中已有相同文件").fetchSemanticsNodes().isNotEmpty() }
                assertEquals(2, importedCount())
            }
        } finally { if(locked) documentImportLock.unlock() }
    }

    private fun importedCount() = app.store.state.value.books.count { it.book.title.startsWith(prefix) }
    private fun awaitBooks(count: Int) {
        compose.waitUntil(20_000) { importedCount() == count }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("正在导入", substring = true).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("import-results").assertExists()
    }

    private fun fixture(extension: String, text: String, suffix: String = extension): Uri {
        val file = File(app.store.exportsDir, "$prefix-$suffix.$extension").apply { writeText(text, Charsets.UTF_8) }
        files += file
        return FileProvider.getUriForFile(app, "${app.packageName}.files", file)
    }

    private fun epubFixture(): Uri {
        val file = File(app.store.exportsDir, "$prefix-epub.epub")
        files += file
        ZipOutputStream(file.outputStream()).use { zip ->
            mapOf(
                "META-INF/container.xml" to "<container><rootfile full-path='book.opf'/></container>",
                "book.opf" to "<package><manifest><item id='c' href='chapter.xhtml'/></manifest><spine><itemref idref='c'/></spine></package>",
                "chapter.xhtml" to "<html><body><p>EPUB 正文 $prefix</p></body></html>",
            ).forEach { (name, contents) -> zip.putNextEntry(ZipEntry(name)); zip.write(contents.toByteArray()); zip.closeEntry() }
        }
        return FileProvider.getUriForFile(app, "${app.packageName}.files", file)
    }

    private fun share(uris: List<Uri>, type: String, clipOnly: Boolean = false) = Intent(app, MainActivity::class.java).apply {
        action = if(uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE
        this.type = type
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        clipData = ClipData.newRawUri("书籍", uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        if(!clipOnly) {
            if(uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first())
            else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
    }
}
