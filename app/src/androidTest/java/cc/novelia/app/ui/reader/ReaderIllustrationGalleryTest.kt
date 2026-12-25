package cc.novelia.app.ui.reader

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.content.ContentUris
import android.provider.MediaStore
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.data.images.BookCoverStore
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.sharing.*
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

class ReaderIllustrationGalleryTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val files = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
    private val volume = BookRef("local", "volume")
    private val parent = BookRef("wenku", "series")
    private val books = listOf(SavedBook(BookCard(parent, "总集", "")),
        SavedBook(BookCard(volume, "第三卷", ""), parentWenkuKey = parent.key))

    private fun illustration(): File {
        val file = files.newFile()
        val bitmap = Bitmap.createBitmap(360, 180, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.RED)
        Canvas(bitmap).drawRect(180f, 0f, 360f, 180f, Paint().apply { color = Color.BLUE })
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file
    }

    private fun open(eInk: Boolean = false, file: File = illustration(), book: String = "第三卷",
        store: BookCoverStore = BookCoverStore(files.newFolder(), files.newFolder())): BookCoverStore {
        val pages = listOf(4, 9).map { ReadingParagraph(it, emptyList(), localImageId = "image", imageDescription = "原始段号 ${it}") }
        compose.setContent {
            var source by remember { mutableIntStateOf(4) }
            NoveliaTheme("light") { AppInteractionMode(eInk, eInk) {
                ReaderIllustrationGallery(pages, source, { source = it }, { file }, volume, book, "序章", books, store) {}
            } }
        }
        awaitReady()
        return store
    }

    private fun awaitReady() = compose.waitUntil(15_000) {
        compose.onAllNodesWithContentDescription("更多插图操作").fetchSemanticsNodes()
            .any { !it.config.contains(SemanticsProperties.Disabled) }
    }

    @Test fun longPressMenuAndFitSwipeRespectZoomAndDuplicateSources() {
        open()
        val viewport = compose.onNodeWithTag("illustration-viewport")
        viewport.performTouchInput { longClick() }
        compose.onNodeWithText("保存原图").assertIsDisplayed()
        compose.onNodeWithText("分享图片").assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("保存原图").assertDoesNotExist()
        compose.onNodeWithContentDescription("放大插图").performClick()
        viewport.performTouchInput { swipeLeft() }
        compose.onNodeWithText("插图  1 / 2").assertIsDisplayed()
        compose.onNodeWithContentDescription("还原插图").performClick()
        viewport.performTouchInput { swipeLeft() }
        compose.onNodeWithText("插图  2 / 2").assertIsDisplayed()
        compose.onNodeWithContentDescription("下一张插图").assertIsNotEnabled()
        compose.onNodeWithContentDescription("上一张插图").performClick()
        compose.onNodeWithContentDescription("上一张插图").assertIsNotEnabled()
    }

    @Test fun eInkCropCommitsOnlyToTheChosenBook() {
        val store = open(eInk = true)
        compose.onNodeWithContentDescription("下一张插图").performClick()
        fun crop(action: String, position: Float) {
            awaitReady()
            compose.onNodeWithContentDescription("更多插图操作").performClick()
            compose.onNodeWithText(action).performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("使用此封面").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("illustration-cover-position").performSemanticsAction(SemanticsActions.SetProgress) { it(position) }
            compose.onNodeWithText("使用此封面").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("封面取景").fetchSemanticsNodes().isEmpty() }
        }
        fun saved(ref: BookRef) = runBlocking { store.observe(ref).first()?.file }
        fun color(ref: BookRef): Int {
            val bitmap = BitmapFactory.decodeFile(requireNotNull(saved(ref)).path)
            assertEquals(bitmap.width * 3, bitmap.height * 2)
            return bitmap.getPixel(bitmap.width / 2, bitmap.height / 2).also { bitmap.recycle() }
        }
        crop("设为文库总集封面", 1f)
        assertNull(saved(volume))
        assertEquals(Color.BLUE, color(parent))
        crop("设为本卷封面", 0f)
        assertEquals(Color.RED, color(volume))
        assertEquals(Color.BLUE, color(parent))
    }

    @Test fun coverFailureAppearsInCropAndRetryReportsSuccessInViewer() {
        val attempts = AtomicInteger()
        open(store = BookCoverStore(files.newFolder(), files.newFolder()) {
            require(attempts.incrementAndGet() > 1) { "封面校验未通过" }
        })
        compose.onNodeWithContentDescription("更多插图操作").performClick()
        compose.onNodeWithText("设为本卷封面").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("使用此封面").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("使用此封面").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("封面校验未通过").fetchSemanticsNodes().isNotEmpty() }
        val inViewer = hasAnyAncestor(hasTestTag("illustration-viewport"))
        compose.onNode(hasText("封面校验未通过") and !inViewer).assertIsDisplayed()
        compose.onNodeWithText("使用此封面").assertIsEnabled().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("已更换《第三卷》的本机封面").fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("已更换《第三卷》的本机封面") and inViewer).assertIsDisplayed()
        compose.onNodeWithText("封面校验未通过").assertDoesNotExist()
        compose.onNodeWithContentDescription("更多插图操作").assertIsEnabled()
    }

    @Test fun coverTargetsUseOnlyTheActualMount() {
        assertTrue(illustrationCoverTargets(null, "", books).isEmpty())
        val web = BookRef("syosetu", "series")
        assertEquals(listOf(web), illustrationCoverTargets(web, "网文", books).map { it.ref })
        assertEquals(listOf(volume), illustrationCoverTargets(volume, "", books.drop(1)).map { it.ref })
        val series = BookRef("local-series", "series")
        val local = listOf(SavedBook(BookCard(series, "总集", "")), books.last().copy(parentWenkuKey = series.key))
        assertEquals(listOf("设为本卷封面", "设为本地总集封面"), illustrationCoverTargets(volume, "", local).map { it.action })
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun saveFromMenuPublishesTheSelectedChapterImage() {
        val file = illustration()
        val book = "插图测试" + UUID.randomUUID().toString().take(16)
        open(file = file, book = book)
        compose.onNodeWithContentDescription("下一张插图").performClick()
        awaitReady()
        compose.onNodeWithContentDescription("更多插图操作").performClick()
        compose.onNodeWithText("保存原图").performClick()
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val name = illustrationName(book, "序章", 2, illustrationFormat(file))
        val resolver = context.contentResolver
        var id: Long? = null
        try {
            compose.waitUntil(10_000) {
                id = resolver.query(collection, arrayOf("_id"), "_display_name = ? AND is_pending = 0", arrayOf(name), null)
                    ?.use { if (it.moveToFirst()) it.getLong(0) else null }
                id != null
            }
            val saved = ContentUris.withAppendedId(collection, requireNotNull(id))
            assertArrayEquals(file.readBytes(), resolver.openInputStream(saved)!!.use { it.readBytes() })
        } finally { id?.let { resolver.delete(ContentUris.withAppendedId(collection, it), null, null) } }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun albumAndShareKeepTheEncodedImageAndMime() = runBlocking {
        val original = illustration()
        val format = illustrationFormat(original)
        val name = illustrationName("测试/作品", "序章", 2, format)
        assertEquals("测试_作品－序章－插图2.png", name)
        val resolver = context.contentResolver
        val album = saveIllustrationToAlbum(context, original, name, format.mime)
        try {
            assertEquals("image/png", resolver.getType(album))
            assertArrayEquals(original.readBytes(), resolver.openInputStream(album)!!.use { it.readBytes() })
        } finally { resolver.delete(album, null, null) }
        val staged = stageIllustration(context, original, format)
        try {
            val chooser = shareIllustration(context, staged, name, format.mime)
            @Suppress("DEPRECATION")
            val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            assertEquals("image/png", send.type)
            assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            val shared = send.clipData!!.getItemAt(0).uri
            assertArrayEquals(original.readBytes(), resolver.openInputStream(shared)!!.use { it.readBytes() })
        } finally { staged.delete() }
    }

    @Test fun networkExportUsesOriginalBytesFromCacheOrTheConfiguredImageClient() = runBlocking {
        val bytes = illustration().readBytes()
        val requests = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor {
            requests.incrementAndGet()
            Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Cache-Control", "public, max-age=3600").header("Content-Type", "image/png")
                .body(bytes.toResponseBody()).build()
        }.build()
        val previous = context.imageLoader
        val loader = ImageLoader.Builder(context).okHttpClient(client)
            .diskCache(DiskCache.Builder().directory(files.newFolder()).build()).build()
        val url = "https://illustration.invalid/cover"
        try {
            Coil.setImageLoader(loader)
            assertTrue(loader.execute(ImageRequest.Builder(context).data(url).size(16).build()) is SuccessResult)
            withIllustrationFile(context, url) { assertArrayEquals(bytes, it.readBytes()) }
            assertEquals(1, requests.get())
            withIllustrationFile(context, "$url/another") { assertArrayEquals(bytes, it.readBytes()) }
            assertEquals(2, requests.get())
        } finally {
            Coil.setImageLoader(previous)
            loader.shutdown()
        }
    }
}
