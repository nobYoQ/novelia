package cc.novelia.app.ui.shelf

import android.animation.ValueAnimator
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.data.model.ShelfGridDensity
import cc.novelia.app.data.model.ShelfGridStyle
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.ui.components.book.BookTransitionLayout
import cc.novelia.app.ui.components.book.LocalBookTransitionScope
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalSharedTransitionApi::class)
class BookTransitionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun listOpensAndReturnsToStickerCover() = roundTrip(null)
    @Test fun classicGridOpensAndReturnsToStickerCover() = roundTrip(ShelfGridStyle.Classic)
    @Test fun fullCoverGridOpensAndReturnsToStickerCover() = roundTrip(ShelfGridStyle.FullCover)
    @Test fun reducedMotionSkipsBothTransitions() = roundTrip(null, reducedMotion = true)
    @Test fun coldLoadKeepsTheCoverUntilDetailsArrive() = roundTrip(null, delayed = true)

    private fun roundTrip(grid: ShelfGridStyle?, reducedMotion: Boolean = false, delayed: Boolean = false) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        assertNull("请在未登录的测试模拟器上运行", app.session.profile.value)
        val before = app.store.state.value
        val ref = BookRef("kakuyomu", "cover-transition-" + System.nanoTime())
        val detail = WebDetail(titleZh = "森林来信", titleJp = "森から届いた手紙", type = "连载中",
            toc = listOf(TocItem(titleZh = "山脚的邮局", chapterId = "1")))
        var transition: SharedTransitionScope? = null
        val response = CompletableDeferred<WebDetail>()
        fun checkTransition(action: () -> Unit) {
            compose.mainClock.autoAdvance = false
            try {
                action()
                // 读共享元素宿主，避免仅有页面淡入淡出也被判为转场成功。
                compose.mainClock.advanceTimeBy(112)
                compose.runOnIdle {
                    assertEquals(!reducedMotion && ValueAnimator.areAnimatorsEnabled(), transition?.isTransitionActive == true)
                }
            } finally {
                compose.mainClock.autoAdvance = true
            }
            compose.runOnIdle { assertFalse(transition?.isTransitionActive == true) }
        }
        try {
            app.store.update { it.copy(books = listOf(SavedBook(detail.card(ref))), positions = emptyMap(),
                rememberLastShelfFolder = false, shelfControlsExpanded = false, shelfTapToRead = false,
                shelfGrid = grid != null, shelfGridStyle = grid ?: ShelfGridStyle.Classic,
                shelfGridDensity = ShelfGridDensity.Two) }
            compose.setContent {
                AppInteractionMode(eInk = false, reducedMotion = reducedMotion) {
                    NoveliaTheme("light") {
                        val nav = rememberNavController()
                        val scope = rememberCoroutineScope()
                        val c = remember(nav, scope) { AppController(app, nav, scope, SnackbarHostState()) }
                        DisposableEffect(c) {
                            val key = c.detailKey("novel/${ref.key}")
                            // 复用同键的在途请求，让首次加载停在摘要页，无需访问网络。
                            val job = if(delayed) scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                c.uiResults.webDetails.load(key) { response.await() }
                            } else null
                            if(!delayed) c.uiResults.webDetails.put(key, detail)
                            onDispose { job?.cancel(); c.uiResults.webDetails.discard(key) }
                        }
                        Box(Modifier.width(412.dp)) {
                            BookTransitionLayout {
                                val host = LocalBookTransitionScope.current
                                SideEffect { transition = host }
                                AdaptiveLibraryScreen(c, remember { SavedStateHandle() })
                            }
                        }
                    }
                }
            }
            val sticker = compose.onNodeWithContentDescription("${detail.title} 默认封面", useUnmergedTree = true)
            val source = if (grid == null) sticker else compose.onNodeWithTag("shelf-grid-cover-${ref.key}", true)
            val origin = source.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            checkTransition { source.performTouchInput { click() } }
            if(delayed) {
                if(ValueAnimator.areAnimatorsEnabled()) {
                    compose.onNodeWithTag("book-loading-preview").assertIsDisplayed()
                    sticker.assertIsDisplayed()
                }
                response.complete(detail)
                compose.waitUntil(5000) { compose.onAllNodesWithTag("book-read-action").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("book-loading-preview").assertDoesNotExist()
            }
            compose.onNodeWithTag("book-detail-title").assertTextEquals(detail.title)
            compose.onNodeWithTag("book-detail-original-title").assertTextEquals(detail.titleJp)
            compose.onNodeWithTag("book-read-action").assertExists()
            sticker.assertIsDisplayed()
            checkTransition { compose.onNodeWithContentDescription("返回").performClick() }
            compose.onNodeWithTag("book-detail-title").assertDoesNotExist()
            compose.onNodeWithTag("shelf-book-${ref.key}").assertIsDisplayed()
            assertEquals(origin, source.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
        } finally {
            app.store.update { before }
        }
    }
}
