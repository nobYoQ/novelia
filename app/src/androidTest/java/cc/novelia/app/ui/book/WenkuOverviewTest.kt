package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.library.withVolumeOrder
import cc.novelia.app.data.model.*
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.navigation.DISCOVER_ROUTE
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class WenkuOverviewTest {
    @get:Rule val compose = createComposeRule()
    private val ref = BookRef("wenku", UUID.randomUUID().toString())
    private val first = BookRef("local", "volume-1")
    private val second = BookRef("local", "volume-2")
    private val detail = WenkuDetail(titleZh = "夏日尽头的邮局", title = "夏の終わりの郵便局",
        introduction = "海边的邮局每年只开七天。哥哥失踪后的第三年，我收到了他从十年后寄来的信。\n信里夹着一张泛黄的船票。\n背面写着哥哥的名字。",
        webIds = listOf("kakuyomu/123"), authors = listOf("朝雾澪"), artists = listOf("浅野灯"),
        publisher = "青岬社", imprint = "潮音文库", latestPublishAt = 1787184000L,
        keywords = listOf("奇幻", "青春", "时间旅行", "治愈", "海边小镇", "亲情", "夏日"),
        volumes = listOf(WenkuVolume("third", titleZh = "第 3 卷　夏天的回信", publishAt = 1787184000L),
            WenkuVolume("first", title = "第 1 卷", publishAt = 1717200000L),
            WenkuVolume("second", title = "第 2 卷", publishAt = 1748736000L)),
        volumeJp = (1..3).map { JapaneseVolume("第 $it 卷.epub", 12, youdao = 7, gpt = 10, sakura = 12) },
        volumeZh = listOf("a.epub", "b.epub"))
    private val saved = SavedBook(detail.card(ref))
    private val books = listOf(saved, SavedBook(BookCard(first, "第 1 卷"), parentWenkuKey = ref.key),
        SavedBook(BookCard(second, "第 2 卷"), parentWenkuKey = ref.key))
    private val positions = mapOf(first.key to Position("old", updatedAt = 1),
        second.key to Position("chapter-5", title = "第 5 章　灯塔的回声", updatedAt = 2),
        "local/unrelated" to Position("unrelated", updatedAt = 3))

    @Test fun overviewPreservesActionsAndShowsRealPublicationAndTranslationTotals() = withBook {
        for(tag in listOf("book-local-favorite", "book-cloud-favorite", "book-related-web"))
            compose.onNodeWithTag(tag).assertHasClickAction()
        compose.onNodeWithTag("book-read-action").assertTextContains("第 2 卷 · 第 5 章　灯塔的回声")
        val chinese = compose.onNodeWithTag("wenku-count-zh").assertTextContains("中文 2 卷")
        if(it.session.profile.value?.role == "admin") chinese.assertHasClickAction() else chinese.assertHasNoClickAction()
        compose.onNodeWithTag("wenku-count-jp").assertTextContains("日文 3 卷")
        saveTestScreenshot("wenku-overview.png")
        compose.onNodeWithTag("wenku-latest").assertTextContains("第 3 卷　夏天的回信").performClick()
        compose.onNodeWithText("查看出版目录").performClick()
        compose.onNodeWithText("出版目录").assertIsDisplayed()
        compose.onNodeWithText("关闭面板").performClick()
        compose.onNodeWithTag("wenku-count-jp").performClick()
        compose.onNodeWithTag("wenku-volume-第 1 卷.epub").performClick()
        compose.onNodeWithText("下载小说").assertIsDisplayed()
        compose.onAllNodesWithText("关闭面板").onLast().performClick()
        compose.onNodeWithText("关闭面板").performClick()
        compose.onNodeWithTag("book-intro-toggle").performScrollTo().assertTextContains("展开").performClick()
        compose.onNodeWithTag("book-intro-toggle").assertTextContains("收起").performClick()
        compose.onNodeWithTag("web-tags-toggle").performScrollTo().performClick()
        compose.onNodeWithContentDescription("更多标签操作 夏日").performScrollTo().assertHasClickAction()
        compose.onNodeWithTag("web-tags-toggle").performScrollTo().performClick()
        val list = compose.onNodeWithTag("wenku-overview")
        list.performScrollToNode(hasTestTag("wenku-site-order-toggle"))
        saveTestScreenshot("wenku-overview-info.png")
        compose.onNodeWithTag("book-translation-GPT").assertDoesNotExist()
        compose.onNodeWithTag("book-translation-toggle").assertTextContains("3 个译本").performClick()
        compose.onNodeWithTag("book-translation-toggle").assertTextContains("原文 36 章")
        compose.onNodeWithTag("book-translation-GPT").assertRangeInfoEquals(ProgressBarRangeInfo(30f / 36f, 0f..1f))
        compose.onNodeWithTag("book-translation-toggle").performClick()
        compose.onNodeWithTag("book-translation-GPT").assertDoesNotExist()
        compose.onNodeWithTag("wenku-site-order-toggle").performScrollTo().performClick()
        compose.onNodeWithTag("wenku-site-order-descending").performClick()
        fun awaitOrder(label: String) = compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("wenku-site-order-toggle") and hasText(label)).fetchSemanticsNodes().isNotEmpty()
        }
        awaitOrder("网站倒序")
        it.store.update { state -> state.withVolumeOrder(ref.key, listOf(first.key, second.key)) }
        awaitOrder("自定义")
    }

    @Test fun authorSearchOpensWenkuWithTheQuotedName() = checkNameSearch("wenku-authors", "朝雾澪")

    @Test fun artistSearchOpensWenkuWithTheQuotedName() = checkNameSearch("wenku-artists", "浅野灯")

    private fun checkNameSearch(field: String, name: String) = withBook { app ->
        compose.onNodeWithTag("wenku-overview").performScrollToNode(hasTestTag(field))
        compose.onNodeWithTag(field).performClick()
        compose.onNodeWithText("查看 $name 的作品").performClick()
        compose.onNodeWithText("2/\"$name\"").assertIsDisplayed()
        assertEquals("\"$name\"", app.store.state.value.recentSearches.first())
    }

    @Test fun tagSearchStaysInWenkuAndKeepsTheTagSuffix() = withBook {
        compose.onNodeWithContentDescription("更多标签操作 奇幻").performScrollTo().performClick()
        compose.onNodeWithText("查看相关作品").performClick()
        compose.onNodeWithText("2/奇幻$").assertIsDisplayed()
    }

    @Test fun continueOpensTheMostRecentlyReadMountedChapter() = withBook {
        compose.onNodeWithTag("book-read-action").performClick()
        compose.onNodeWithText("local/volume-2/chapter-5").assertIsDisplayed()
    }

    @Test fun longVolumeAndChapterKeepTheSameCompactResumeButton() = withBook(theme = "dark") { app ->
        val button = compose.onNodeWithTag("book-read-action").performScrollTo()
        val shortHeight = button.assertTextContains("第 2 卷 · 第 5 章　灯塔的回声").fetchSemanticsNode().size.height
        val file = "朝霧澪 - 夏の終わりの郵便局Ⅰ　十年後から届いた手紙を頼りに、あの日の海辺で君を待ち続けることにした.epub"
        val chapter = "第 3 話「灯台の明かりが消える前に、君に伝えておきたかったこと」"
        app.store.update { state ->
            val renamed = state.books.map { if(it.book.ref == second) it.copy(book = it.book.copy(title = file)) else it }
            state.copy(books = renamed, positions = state.positions + (second.key to Position("chapter-3", title = chapter, updatedAt = 4)))
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("book-read-action") and hasText("第 3 話", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        button.assertTextContains("继续阅读")
        assertEquals(shortHeight, button.fetchSemanticsNode().size.height)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("book-resume-chapter", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val line = layouts.single()
        assertEquals(1, line.lineCount)
        assertTrue("章号应在可见范围内", line.layoutInput.text.text.take(line.getLineEnd(0, visibleEnd = true)).contains("第 3 話"))
        saveTestScreenshot("wenku-long-resume.png")
        button.performClick()
        compose.onNodeWithText("local/volume-2/chapter-3").assertIsDisplayed()
    }

    @Test fun withoutProgressMainButtonOpensVolumesAndSecondaryActionOpensPublications() = withBook(false) {
        compose.onNodeWithTag("book-read-action").assertTextContains("查看分卷")
        saveTestScreenshot("wenku-unread.png")
        compose.onNodeWithTag("wenku-directory").assertTextContains("出版目录").performClick()
        compose.onNodeWithText("关闭面板").performClick()
        compose.onNodeWithTag("book-read-action").performClick()
        compose.onNodeWithTag("wenku-volume-list").assertIsDisplayed()
    }

    @Test fun offlineOverviewUsesLocalProgressAndNeverInventsPublicationData() {
        val app = application()
        compose.setContent { NoveliaTheme("dark") { AppInteractionMode(false, true) {
            val nav = rememberNavController()
            val scope = rememberCoroutineScope()
            val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
            Box(Modifier.width(300.dp).safeDrawingPadding()) {
                WenkuOverview(c, saved.book, null, LibraryState(books = books, positions = positions), saved, {}) {}
            }
        } } }
        compose.onNodeWithTag("book-read-action").assertTextContains("继续阅读")
        compose.onNodeWithTag("wenku-latest").assertDoesNotExist()
        compose.onNodeWithTag("wenku-count-zh").assertDoesNotExist()
    }

    private fun application(): NoveliaApplication {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        return app
    }

    private fun withBook(started: Boolean = true, theme: String = "light", check: (NoveliaApplication) -> Unit) {
        val app = application()
        val before = app.store.state.value
        try {
            app.store.update { it.copy(books = books, positions = if(started) positions else emptyMap()) }
            compose.setContent { NoveliaTheme(theme) { AppInteractionMode(false, true) {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()).also {
                    it.uiResults.wenkuDetails.put(it.detailKey("wenku/${ref.id}"), detail)
                } }
                NavHost(nav, startDestination = "book", modifier = Modifier.width(412.dp)) {
                    composable("book") { BookScreen(c, ref) }
                    composable(DISCOVER_ROUTE) { entry ->
                        Text(listOf("category", "query").joinToString("/") { entry.arguments?.getString(it).orEmpty() })
                    }
                    composable("reader/{provider}/{id}/{chapter}") { entry ->
                        Text(listOf("provider", "id", "chapter").joinToString("/") { entry.arguments?.getString(it).orEmpty() })
                    }
                }
            } } }
            check(app)
        } finally { app.store.update { before } }
    }
}
