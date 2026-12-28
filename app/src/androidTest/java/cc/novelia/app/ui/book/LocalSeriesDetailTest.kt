package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.library.withMountedVolumes
import cc.novelia.app.data.model.*
import cc.novelia.app.files.importing.importLocalDocument
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LocalSeriesDetailTest {
    @get:Rule val compose = createComposeRule()
    private val ref = BookRef.newLocalSeries()
    private fun volume(n: Int) = BookRef("local", "series-volume-$n")
    private fun row(n: Int) = "shelf-volume-${volume(n).key}"
    private val positions = mapOf(
        volume(1).key to Position("end", chapterCompleted = true, chapterIndex = 9, chapterCount = 10, updatedAt = 1),
        volume(2).key to Position("chapter-5", title = "第 5 章　灯塔的回声", chapterIndex = 4,
            chapterCount = 10, index = 22, paragraphCount = 100, updatedAt = 2),
        "local/unrelated" to Position("unrelated", updatedAt = 3),
    )

    @Test fun overviewAndResumeUseTheLatestVolumeInThisSeries() = withSeries {
        compose.onNodeWithTag("book-read-action").assertTextContains("继续阅读")
            .assertTextContains("第 2 卷 · 第 5 章　灯塔的回声")
        compose.onNodeWithTag("local-series-progress").assertRangeInfoEquals(ProgressBarRangeInfo(.421f, 0f..1f))
        compose.onNodeWithText("约 42%").assertIsDisplayed()
        compose.onNodeWithTag("volume-continue-reading").assertDoesNotExist()
        saveTestScreenshot("local-series-overview.png")
        compose.onNodeWithTag("book-intro-toggle").performScrollTo().assertTextContains("展开").performClick()
        compose.onNodeWithTag("book-intro-toggle").assertTextContains("收起").performClick()
        val list = compose.onNodeWithTag("local-series-detail")
        list.performScrollToNode(hasTestTag(row(3)))
        compose.onNodeWithTag(row(1)).assertTextContains("已读完")
        compose.onNodeWithTag(row(2)).assertTextContains("在读").assertTextContains("EPUB · 本地导入")
        compose.onNodeWithTag(row(3)).assertTextContains("未读")
        list.performScrollToIndex(0)
        compose.onNodeWithTag("book-read-action").performClick()
        compose.onNodeWithText("local/series-volume-2/chapter-5").assertIsDisplayed()
    }

    @Test fun longDirectoryKeepsACompactResumeActionForOlderPositions() = withSeries(
        count = 25, history = mapOf(volume(3).key to Position("legacy", title = "旧位置")), dark = true,
    ) {
        compose.onNodeWithTag("book-read-action").assertTextContains("第 3 卷 · 旧位置")
        compose.onNodeWithTag("local-series-progress").assertDoesNotExist()
        saveTestScreenshot("local-series-dark.png")
        compose.onNodeWithTag("local-series-detail").performScrollToNode(hasTestTag(row(25)))
        compose.onNodeWithTag("volume-continue-reading").assertIsDisplayed().performClick()
        compose.onNodeWithText("local/series-volume-3/legacy").assertIsDisplayed()
    }

    @Test fun unreadSeriesStartsWithTheFirstVolumeInCustomOrderAndSupportsReordering() = withSeries(history = emptyMap()) { app ->
        compose.onNodeWithTag("book-read-action").assertTextContains("开始阅读").assertTextContains("第 1 卷")
        compose.onNodeWithTag("local-series-progress").assertDoesNotExist()
        val list = compose.onNodeWithTag("local-series-detail")
        list.performScrollToNode(hasTestTag(row(1)))
        compose.onNodeWithTag("volume-cover-${volume(1).key}", useUnmergedTree = true)
            .performScrollTo().assertWidthIsEqualTo(80.dp).assertHeightIsEqualTo(112.dp)
        compose.onNodeWithTag(row(1)).performScrollTo().performTouchInput { longClick() }
        compose.onNodeWithText("下移一位").performClick()
        assertEquals(volume(2).key, app.store.state.value.books.first { it.book.ref == ref }.volumeOrder.first())
        list.performScrollToIndex(0)
        compose.onNodeWithTag("book-read-action").assertTextContains("第 2 卷")
        list.performScrollToNode(hasTestTag(row(2)))
        compose.onNodeWithContentDescription("查看 第 2 卷.epub 详情").performScrollTo().performClick()
        compose.onNodeWithText("详情 series-volume-2").assertIsDisplayed()
    }

    @Test fun emptySeriesOpensTheVolumeEditor() = withSeries(count = 0) {
        compose.onNodeWithTag("book-read-action").assertTextContains("添加分卷").performClick()
        compose.onNodeWithTag("local-series-editor").assertIsDisplayed()
        compose.onNodeWithText("分卷 · 0").assertIsDisplayed()
    }

    @Test fun firstReadOpensTheFirstChapterOfTheImportedFile() = withSeries(count = 0, history = emptyMap()) { app ->
        val file = File.createTempFile("series-first-", ".txt", app.cacheDir)
        try {
            file.writeText("第一章 海边的邮局\n\n今天是开门的第一天。 ${file.name}")
            val first = runBlocking { importLocalDocument(app.store, file, title = "第一卷").ref }
            try {
                val chapter = app.store.documentIndex(first.id).chapters.first().id
                app.store.update { it.withMountedVolumes(ref.key, setOf(first.key)) }
                compose.onNodeWithTag("book-read-action").assertTextContains("开始阅读").performClick()
                val destination = "local/${first.id}/$chapter"
                compose.waitUntil(5_000) { compose.onAllNodesWithText(destination).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText(destination).assertIsDisplayed()
            } finally { app.store.removeDocument(first.id) }
        } finally { file.delete() }
    }

    @Test fun eInkOrderButtonsAndVolumeTapRemainIndependent() = withSeries(eInk = true, dark = true) { app ->
        // 电子纸使用翻屏按钮，禁止普通列表的连续滚动。
        val up = compose.onNodeWithTag("volume-up-${volume(2).key}")
        repeat(4) { if(!up.isDisplayed()) compose.onNodeWithText("下一屏").assertIsEnabled().performClick() }
        up.assertIsDisplayed().performClick()
        assertEquals(volume(2).key, app.store.state.value.books.first { it.book.ref == ref }.volumeOrder.first())
        val moved = compose.onNodeWithTag(row(2))
        if(!moved.isDisplayed()) compose.onNodeWithText("上一屏").assertIsEnabled().performClick()
        moved.assertIsDisplayed().performClick()
        compose.onNodeWithText("local/series-volume-2/chapter-5").assertIsDisplayed()
    }

    private fun withSeries(count: Int = 4, history: Map<String, Position> = positions,
        eInk: Boolean = false, dark: Boolean = false, check: (NoveliaApplication) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val before = app.store.state.value
        val volumes = (1..count).map { n ->
            SavedBook(BookCard(volume(n), "第 $n 卷.epub", subtitle = "EPUB · 10 章", total = 10), parentWenkuKey = ref.key)
        }
        val parent = SavedBook(BookCard(ref, "夏日尽头的邮局", authors = listOf("朝雾澪"), originalTitle = "夏の終わりの郵便局",
            tags = listOf("奇幻", "青春", "时间旅行", "治愈", "海边小镇", "亲情", "夏日")), folder = "轻小说",
            seriesDescription = "海边的邮局每年只开七天。哥哥失踪后的第三年，我收到了他从十年后寄来的信。\n信里夹着一张泛黄的船票。\n背面写着哥哥的名字。",
            volumeOrder = volumes.map { it.book.ref.key })
        try {
            app.store.update { it.copy(books = listOf(parent) + volumes.reversed(), positions = history) }
            compose.setContent { AppInteractionMode(eInk, reducedMotion = true) { NoveliaTheme(if(dark) "dark" else "light") {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
                NavHost(nav, startDestination = "series", modifier = Modifier.width(412.dp)) {
                    composable("series") { LocalSeriesScreen(c, ref, c::back) }
                    composable("reader/{provider}/{id}/{chapter}") { entry ->
                        Text(listOf("provider", "id", "chapter").joinToString("/") { entry.arguments?.getString(it).orEmpty() })
                    }
                    composable("book/{provider}/{id}") { entry -> Text("详情 ${entry.arguments?.getString("id")}") }
                    localSeriesEditorDestination(c)
                }
            } } }
            check(app)
        } finally { app.store.update { before } }
    }
}
