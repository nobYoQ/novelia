package cc.novelia.app.ui.discover

import android.animation.ValueAnimator
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.ui.book.BookHero
import cc.novelia.app.ui.book.BookScreen
import cc.novelia.app.ui.components.book.BookDetailPane
import cc.novelia.app.ui.components.book.BookListPane
import cc.novelia.app.ui.components.book.BookTransitionLayout
import cc.novelia.app.ui.components.book.LocalBookPreview
import cc.novelia.app.ui.components.book.LocalBookTransitionScope
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.NoveliaTheme
import cc.novelia.app.ui.theme.appPageEnterTransition
import cc.novelia.app.ui.theme.appPageExitTransition
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalSharedTransitionApi::class)
class DiscoverBookTransitionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun webResultOpensAndReturnsToTheSelectedRow() = roundTrip(grid = false)
    @Test fun wenkuResultOpensAndReturnsToTheSelectedGridCover() = roundTrip(grid = true)
    @Test fun eInkDisablesSharedBoundsInTheGrid() = roundTrip(grid = true, eInk = true)

    @Test fun partiallyClippedGridCoverStaysBelowToolbarOnOpenAndReturn() = checkClipping(grid = true)
    @Test fun partiallyClippedListCoverStaysBelowToolbarOnOpenAndReturn() = checkClipping(grid = false)
    @Test fun tappingVisibleRowWhenBothCoverAndTitleAreHiddenKeepsToolbarClear() =
        checkClipping(grid = false, hidden = true)

    private fun checkClipping(grid: Boolean, hidden: Boolean = false) {
        assumeTrue(ValueAnimator.areAnimatorsEnabled())
        val books = List(8) { BookCard(BookRef("wenku", "clipped-$it"), "星灯物语 $it") }
        val book = books.first()
        val toolbarHeight = 88.dp
        lateinit var nav: NavHostController
        var transition: SharedTransitionScope? = null
        compose.setContent {
            MaterialTheme {
                nav = rememberNavController()
                // 网格第一行裁掉 72 dp；列表裁掉 38 dp，此时第一本书的书名已完全不可见。
                val offset = when { grid -> 80.dp; hidden -> 116.dp; else -> 48.dp }
                val scroll = rememberLazyListState(initialFirstVisibleItemScrollOffset = with(LocalDensity.current) { offset.roundToPx() })
                Box(Modifier.statusBarsPadding().size(320.dp, 440.dp)) {
                    Box(Modifier.fillMaxSize().background(Color.Magenta).testTag("cover-stage")) {
                        BookTransitionLayout {
                            val host = LocalBookTransitionScope.current
                            SideEffect { transition = host }
                            Column(Modifier.fillMaxSize()) {
                                Spacer(Modifier.fillMaxWidth().height(toolbarHeight))
                                NavHost(nav, startDestination = "discover", modifier = Modifier.weight(1f),
                                    enterTransition = { appPageEnterTransition(0) },
                                    exitTransition = { appPageExitTransition(0) }) {
                                    composable("discover") { entry ->
                                        BookListPane(entry.id) {
                                            DiscoverWenkuResults(books, grid, onBookClick = { nav.navigate("book") },
                                                gridScroll = scroll, listScroll = scroll)
                                        }
                                    }
                                    composable("book") {
                                        BookDetailPane(book.ref.key) {
                                            BookHero(book, "作品详情", LibraryState(), customCover = null)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val frame = compose.onNodeWithTag("cover-stage")
        val source = if(grid) compose.onNodeWithTag("discover-wenku-cover-${book.ref.key}")
            else compose.onNodeWithContentDescription("${book.title} 默认封面", useUnmergedTree = true)
        val boundary = frame.getUnclippedBoundsInRoot().top + toolbarHeight
        val bounds = source.getUnclippedBoundsInRoot()
        if(hidden) assertTrue(bounds.bottom <= boundary)
        else assertTrue(bounds.top < boundary - 30.dp && bounds.bottom > boundary + 60.dp)

        fun checkFrame(phase: String) {
            val pixels = frame.captureToImage().toPixelMap()
            // 工具栏和内容共用洋红底色，同时检查工具栏干净和可见的封面没有消失。
            fun covered(x: Int, offset: Int): Boolean = with(compose.density) {
                val color = pixels[x.dp.roundToPx(), (toolbarHeight + offset.dp).roundToPx()]
                color.green > .1f || color.red < .9f || color.blue < .9f
            }
            for(x in 36..208 step 6) {
                for(y in -52..-4 step 4) assertFalse("$phase 封面越过工具栏边界 ($x, $y)", covered(x, y))
            }
            if(!hidden) for(x in 36..90 step 9) {
                for(y in 34..58 step 8) assertTrue("$phase 可见部分不应消失 ($x, $y)", covered(x, y))
            }
        }
        checkFrame("静止")
        fun checkTravel(phase: String, times: List<Long>, action: () -> Unit) {
            compose.mainClock.autoAdvance = false
            try {
                action()
                val start = compose.mainClock.currentTime
                for(time in times) {
                    compose.mainClock.advanceTimeBy(start + time - compose.mainClock.currentTime)
                    compose.runOnIdle { assertTrue("$phase 共享转场应在播放", transition?.isTransitionActive == true) }
                    checkFrame("$phase ${time}ms")
                }
            } finally {
                compose.mainClock.autoAdvance = true
            }
            compose.waitForIdle()
        }
        val times = listOf(48L, 80L, 176L)
        checkTravel("进入", times) {
            if(hidden) compose.onNodeWithTag("discover-wenku-list").performTouchInput {
                click(center.copy(y = 4.dp.toPx()))
            } else source.performTouchInput { click() }
        }
        compose.onNodeWithTag("book-detail-title").assertTextEquals(book.title)
        checkTravel("返回", times.asReversed().map { AppMotion.BookTravel - it }) {
            compose.runOnIdle { assertTrue(nav.popBackStack()) }
        }
        assertEquals(bounds, source.getUnclippedBoundsInRoot())
        checkFrame("复位")
    }

    @Test fun wideWenkuColdLoadKeepsStickerAndTitleInTheSummaryPane() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("wenku", "wide-preview-" + System.nanoTime())
        val detail = WenkuDetail(title = "星灯りの物語", titleZh = "星灯物语")
        val book = detail.card(ref)
        val response = CompletableDeferred<WenkuDetail>()
        compose.setContent {
            NoveliaTheme("light") {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember(nav, scope) { AppController(app, nav, scope, SnackbarHostState()) }
                DisposableEffect(c) {
                    val key = c.detailKey(ref.key)
                    // 让详情页加入同键在途请求，由测试决定资料何时可用。
                    val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        c.uiResults.wenkuDetails.load(key) { response.await() }
                    }
                    onDispose { job.cancel(); c.uiResults.wenkuDetails.discard(key) }
                }
                CompositionLocalProvider(LocalBookPreview provides book) {
                    Box(Modifier.requiredWidth(900.dp)) { BookScreen(c, ref) }
                }
            }
        }

        val loading = compose.onNodeWithTag("book-loading-preview")
        val dual = compose.onNodeWithTag("book-detail-dual-pane")
        val sticker = compose.onNodeWithContentDescription("${book.title} 默认封面", useUnmergedTree = true)
        val title = compose.onNodeWithTag("book-detail-title")
        loading.assertExists()
        dual.assertExists()
        // 在窄屏模拟器上，900 dp 的左栏可能落在屏幕外，比较未经裁剪的真实布局坐标。
        val coverBounds = sticker.getUnclippedBoundsInRoot()
        val titleBounds = title.assertTextEquals(book.title).getUnclippedBoundsInRoot()
        response.complete(detail)
        compose.waitUntil(5000) { compose.onAllNodesWithTag("wenku-overview").fetchSemanticsNodes().isNotEmpty() }
        loading.assertDoesNotExist()
        dual.assertExists()
        assertEquals(coverBounds, sticker.getUnclippedBoundsInRoot())
        assertEquals(titleBounds, title.assertTextEquals(book.title).getUnclippedBoundsInRoot())
    }

    private fun roundTrip(grid: Boolean, eInk: Boolean = false) {
        val provider = if(grid) "wenku" else "kakuyomu"
        val first = BookCard(BookRef(provider, "first"), "森林来信")
        val book = BookCard(BookRef(provider, "second"), "星灯物语", originalTitle = "星灯りの物語")
        val library = LibraryState()
        val animated = !eInk && ValueAnimator.areAnimatorsEnabled()
        var transition: SharedTransitionScope? = null
        var preview: BookCard? = null
        lateinit var nav: NavHostController
        compose.setContent {
            AppInteractionMode(eInk = eInk, reducedMotion = false) {
                MaterialTheme {
                    Surface(Modifier.size(380.dp, 540.dp)) {
                        nav = rememberNavController()
                        val travel = with(LocalDensity.current) { 24.dp.roundToPx() }
                        BookTransitionLayout {
                            val host = LocalBookTransitionScope.current
                            SideEffect { transition = host }
                            NavHost(nav, startDestination = "discover",
                                enterTransition = { appPageEnterTransition(travel) },
                                exitTransition = { appPageExitTransition(travel) },
                                popEnterTransition = { appPageEnterTransition(travel, back = true) },
                                popExitTransition = { appPageExitTransition(travel, back = true) }) {
                                composable("discover") { entry ->
                                    BookListPane(entry.id) {
                                        val section = if(grid) 2 else 1
                                        val pager = rememberPagerState(initialPage = section) { 3 }
                                        DiscoverPager(pager, onSelect = {}) { page ->
                                            if(page == section) {
                                                if(grid) DiscoverWenkuResults(listOf(first, book), true, { nav.navigate("book") })
                                                else Column {
                                                    DiscoverBookRow(first, {})
                                                    DiscoverBookRow(book, { nav.navigate("book") }, Modifier.testTag("second-row"))
                                                }
                                            }
                                        }
                                    }
                                }
                                composable("book") {
                                    BookDetailPane(book.ref.key) {
                                        val source = LocalBookPreview.current
                                        SideEffect { preview = source }
                                        BookHero(book, "作品详情", library, customCover = null)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        fun checkMotion(action: () -> Unit) {
            compose.mainClock.autoAdvance = false
            try {
                action()
                compose.mainClock.advanceTimeBy(112)
                // 普通路由淡入淡出不能让共享元素宿主进入活动状态。
                compose.runOnIdle { assertEquals(animated, transition?.isTransitionActive == true) }
            } finally {
                compose.mainClock.autoAdvance = true
            }
            compose.runOnIdle { assertFalse(transition?.isTransitionActive == true) }
        }

        val source = compose.onNodeWithTag(if(grid) "discover-wenku-cover-${book.ref.key}" else "second-row")
        val before = source.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        checkMotion { source.performClick() }
        compose.runOnIdle { assertEquals(if(animated) book else null, preview) }
        compose.onNodeWithTag("book-detail-title").assertTextEquals(book.title)
        compose.onNodeWithTag("book-detail-original-title").assertTextEquals(book.originalTitle)
        compose.onNodeWithContentDescription("${book.title} 默认封面", useUnmergedTree = true).assertIsDisplayed()
        checkMotion { compose.runOnIdle { assertTrue(nav.popBackStack()) } }
        compose.onNodeWithTag("book-detail-title").assertDoesNotExist()
        assertEquals(before, source.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
    }
}
