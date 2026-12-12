package cc.novelia.app.ui.reader

import android.hardware.Sensor
import android.hardware.SensorManager
import android.view.Window
import android.view.WindowManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import cc.novelia.app.MainActivity
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.library.withVolumeOrder
import cc.novelia.app.data.library.withMountedVolumes
import cc.novelia.app.data.library.withReadingStatus
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.LocalChapter
import cc.novelia.app.data.model.LocalDocument
import cc.novelia.app.data.model.ReaderBrightness
import cc.novelia.app.data.model.ReaderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReadingContinuityUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun manualNightBrightnessStaysStableAcrossChapters() = verifyChapterBrightness("manual")

    @Test fun adaptiveNightBrightnessStaysStableAcrossChapters() = verifyChapterBrightness("adaptive")

    private fun verifyChapterBrightness(mode: String) = withLocalBook { app, ref ->
        val window = compose.activity.window
        val brightness = ReaderBrightness(mode = mode, level = .18f, minimum = .07f, maximum = .07f)
        val sensor = compose.activity.getSystemService(SensorManager::class.java).getDefaultSensor(Sensor.TYPE_LIGHT)
        val expected = if (mode == "adaptive" && sensor != null) brightness.minimum else brightness.level
        val writes = mutableListOf<Float>()
        val original = compose.runOnIdle { requireNotNull(window.callback) }
        try {
            compose.runOnIdle {
                window.callback = object : Window.Callback by original {
                    override fun onWindowAttributesChanged(attrs: WindowManager.LayoutParams) {
                        writes += attrs.screenBrightness
                        original.onWindowAttributesChanged(attrs)
                    }
                }
            }
            for (pagination in ReaderSettings.PAGINATION_MODES) {
                compose.runOnIdle {
                    app.store.update { state ->
                        val reader = state.reader.withPaginationMode(pagination).copy(nightReading = true, nightBrightness = brightness)
                        state.copy(reducedMotion = false, bookSettings = state.bookSettings + (ref.key to reader))
                    }
                }
                compose.waitUntil(10_000) { compose.runOnIdle { window.attributes.screenBrightness == expected } }
                compose.runOnIdle { writes.clear() }
                for ((button, chapter) in listOf("下一章" to "second", "上一章" to "first")) {
                    compose.onNodeWithContentDescription(button).performClick()
                    compose.waitUntil(15_000) { app.store.state.value.positions[ref.key]?.chapterId == chapter }
                    compose.runOnIdle {
                        assertEquals(expected, window.attributes.screenBrightness, 0f)
                        for (value in writes) assertEquals("$pagination / $button", expected, value, 0f)
                    }
                }
            }
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("连续阅读测试").assertIsDisplayed()
            compose.runOnIdle { assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, window.attributes.screenBrightness, 0f) }
        } finally { compose.runOnIdle { window.callback = original } }
    }

    @Test fun wholeBookSearchFindsAndNavigatesToParagraphInAnotherLocalChapter() = withLocalBook { app, ref ->
        compose.onNodeWithContentDescription("搜索本章").performClick()
        compose.onNodeWithText("整本搜索（本地 / 已缓存章节）").performClick()
        compose.onNodeWithTag("book-search-query").performTextInput("独特检索词")
        compose.onNodeWithTag("book-search-submit").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("book-search-query").performImeAction()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("第 2 章 · 第二章 归途").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("第 2 章 · 第二章 归途").performClick()
        compose.waitUntil(15_000) { app.store.state.value.positions[ref.key]?.chapterId == "second" }
        compose.onNode(hasText("这里出现独特检索词，可以准确跳转。", substring = true) and
            hasAnyAncestor(hasTestTag("reader-scroll"))).assertIsDisplayed()
    }

    @Test fun browseWholeBookAcrossChaptersReopenResultsAndReturnToOrigin() = withLocalBook { app, ref ->
        fun waitChapter(id: String) {
            compose.waitUntil(15_000) { app.store.state.value.positions[ref.key]?.chapterId == id &&
                compose.onAllNodesWithTag("book-match-navigation").fetchSemanticsNodes().size == 1 }
        }
        compose.onNodeWithContentDescription("搜索本章").performClick()
        compose.onNodeWithText("整本搜索（本地 / 已缓存章节）").performClick()
        compose.onNodeWithTag("book-search-query").performTextInput("旅人")
        compose.onNodeWithTag("book-search-query").performImeAction()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("book-result-0").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("book-result-0").performClick()
        waitChapter("first")
        compose.onNodeWithContentDescription("全书上一处").assertIsNotEnabled()
        compose.onNodeWithContentDescription("全书下一处").performClick()
        waitChapter("second")
        compose.onNodeWithContentDescription("全书上一处").performClick()
        waitChapter("first")
        compose.onNodeWithContentDescription("全书下一处").performClick()
        waitChapter("second")
        compose.onNodeWithContentDescription("返回搜索结果").performClick()
        compose.onNodeWithTag("book-search-query").assertTextContains("旅人")
        compose.onNodeWithTag("book-result-1").assertIsDisplayed().performClick()
        compose.onNodeWithTag("reader-return-to-reading").performClick()
        compose.waitUntil(15_000) { app.store.state.value.positions[ref.key]?.chapterId == "first" }
        compose.onNodeWithTag("book-match-navigation").assertDoesNotExist()
    }

    @Test fun volumeEndTracksMountedCompletionAndOpensTheNextSiblingInOrder() = withLocalBook { app, ref ->
        val next = BookRef("local", "continuity-ui-next")
        val later = BookRef("local", "continuity-ui-later")
        val parent = BookRef("wenku", "continuity-parent")
        compose.runOnIdle {
            app.store.saveDocument(LocalDocument(next.id, "下一卷", "txt", listOf(LocalChapter("opening", "下一卷 开端", listOf("新的故事。")))))
            app.store.saveBook(BookCard(parent, "测试丛书", publishedVolumeCount = 5))
            app.store.saveBook(BookCard(next, "第三卷"))
            app.store.saveBook(BookCard(later, "第二卷"))
            app.store.update { it.withMountedVolumes(parent.key, setOf(ref.key, next.key, later.key)).withVolumeOrder(parent.key, listOf(ref.key, next.key, later.key)) }
        }
        compose.onNodeWithContentDescription("下一章").performClick()
        compose.waitUntil(15_000) { app.store.state.value.positions[ref.key]?.let { it.chapterId == "second" && it.chapterCount == 2 } == true }
        compose.onNodeWithContentDescription("下一分卷").performClick()
        compose.onNodeWithText("切换分卷").assertIsDisplayed()
        assertNotEquals("读完", app.store.state.value.books.single { it.book.ref == ref }.status)
        compose.onNodeWithText("稍后").performClick()
        compose.onNodeWithTag("reader-scroll").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        compose.waitUntil(10_000) { app.store.state.value.positions[ref.key]?.chapterCompleted == true }
        compose.onNodeWithContentDescription("下一分卷").performClick()
        compose.onNodeWithText("按书架中的分卷顺序接续：第三卷").assertIsDisplayed()
        assertEquals("读完", app.store.state.value.books.single { it.book.ref == ref }.status)
        assertEquals("在读", app.store.state.value.books.single { it.book.ref == parent }.status)
        compose.onNode(hasText("阅读下一分卷") and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntil(15_000) { app.store.state.value.positions[next.key]?.chapterId == "opening" }
        compose.waitUntil(2_500) { app.store.state.value.books.single { it.book.ref == next }.status == "读完" }
        assertEquals("在读", app.store.state.value.books.single { it.book.ref == parent }.status)
        compose.runOnIdle { app.store.update { it.withReadingStatus(setOf(later.key), "读完") } }
        assertEquals("读完", app.store.state.value.books.single { it.book.ref == parent }.status)
        assertEquals(null, app.store.state.value.positions[later.key])
    }

    private fun withLocalBook(block: (NoveliaApplication, BookRef) -> Unit) {
        compose.waitUntil(15_000) { compose.onAllNodesWithText("本地文件").fetchSemanticsNodes().isNotEmpty() }
        val app = compose.activity.application as NoveliaApplication
        val previous = app.store.state.value
        val ref = BookRef("local", "continuity-ui-book")
        try {
            compose.runOnIdle {
                app.store.update { it.copy(autoReadingStatus = true, reader = ReaderSettings(paginationMode = "scroll", prefetchChapters = 0), reducedMotion = true, historyPaused = false,
                    positions = it.positions - ref.key - "local/continuity-ui-next", bookSettings = it.bookSettings - ref.key) }
                app.store.saveDocument(LocalDocument(ref.id, "连续阅读测试", "txt", listOf(
                    LocalChapter("first", "第一章 出发", listOf("旅人出发了。")),
                    LocalChapter("second", "第二章 归途", listOf("第一段。".repeat(50), "这里出现独特检索词，可以准确跳转。", "旅人继续前行。".repeat(100)))
                )))
                app.store.saveBook(BookCard(ref, "连续阅读测试"))
            }
            compose.onNodeWithText("本地文件").performClick()
            compose.onNodeWithText("连续阅读测试").performClick()
            // 展开屏在右栏展示详情，窄屏直接进入正文。
            compose.waitUntil(15_000) {
                app.store.state.value.positions[ref.key]?.chapterId == "first" ||
                    compose.onAllNodesWithText("开始阅读").fetchSemanticsNodes().isNotEmpty()
            }
            if(app.store.state.value.positions[ref.key]?.chapterId != "first") compose.onNodeWithText("开始阅读").performClick()
            compose.waitUntil(15_000) { app.store.state.value.positions[ref.key]?.chapterId == "first" }
            block(app, ref)
        } finally { compose.runOnIdle { app.store.update { previous } } }
    }
}
