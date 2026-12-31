package cc.novelia.app.ui.shelf

import android.animation.ValueAnimator
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.DEFAULT_FOLDER
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.data.model.ShelfGridDensity
import cc.novelia.app.data.model.ShelfGridStyle
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.NoveliaTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ShelfBookMotionTest {
    @get:Rule val compose = createComposeRule()

    private fun saved(id: String, title: String, folder: String, addedAt: Long) = SavedBook(
        BookCard(BookRef("local", "motion-$id"), title, subtitle = "TXT", localChapterCount = 12),
        folder = folder, addedAt = addedAt,
    )

    private val first = saved("first", "森林来信", "北岸", 300)
    private val middle = saved("middle", "夏日车站", "北岸", 200)
    private val last = saved("last", "星灯物语", "南岸", 100)

    private fun book(saved: SavedBook) = compose.onNode(
        hasTestTag("shelf-book-${saved.book.ref.key}") and hasAnyAncestor(hasTestTag("shelf-page-0"))
    )

    private fun withShelf(grid: Boolean, reduced: Boolean = false, eInk: Boolean = false, block: (NoveliaApplication) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        assertNull("请在未登录的专用测试模拟器上运行", app.session.profile.value)
        val before = app.store.state.value
        try {
            app.store.update {
                it.copy(books = listOf(first, last), folders = listOf(DEFAULT_FOLDER, "北岸", "南岸"),
                    positions = emptyMap(), shelfSort = 0, shelfBookOrder = emptyList(), rememberLastShelfFolder = false,
                    shelfControlsExpanded = true, shelfGrid = grid, shelfGridDensity = ShelfGridDensity.Two,
                    shelfGridStyle = ShelfGridStyle.Classic)
            }
            compose.setContent {
                NoveliaTheme("light", reducedMotion = reduced, eInk = eInk) {
                    val nav = rememberNavController()
                    val scope = rememberCoroutineScope()
                    val controller = remember(nav, scope) { AppController(app, nav, scope, SnackbarHostState()) }
                    ShelfScreen(controller, onOpenBook = {})
                }
            }
            book(first).assertIsDisplayed()
            book(last).assertIsDisplayed()
            block(app)
        } finally {
            compose.mainClock.autoAdvance = true
            app.store.update { before }
        }
    }

    @Test fun listInsertsOneBookAndClosesTheGap() = checkInsertionAndRemoval(grid = false)
    @Test fun gridInsertsOneBookAndClosesTheGapAcrossRows() = checkInsertionAndRemoval(grid = true)
    @Test fun reducedMotionImmediatelyReusesTheVacatedGridCell() = checkInsertionAndRemoval(grid = true, reduced = true)

    @Test fun listSortSwapsRowsWithoutFollowingThePreviousFirstItem() = checkSort(grid = false)
    @Test fun gridSortSwapsColumnsWithoutReplayingEntrance() = checkSort(grid = true)
    @Test fun reducedMotionSortIsImmediate() = checkSort(grid = false, reduced = true)
    @Test fun eInkGridSortIsImmediate() = checkSort(grid = true, eInk = true)

    @Test fun listSortMovesInBothDirectionsAfterTheMenuCloses() = checkMenuSort(grid = false)
    @Test fun gridSortMovesAcrossRowsInBothDirectionsAfterTheMenuCloses() = checkMenuSort(grid = true)

    private fun chooseSort(app: NoveliaApplication, label: String, sort: Int) {
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("local-sort-picker").performClick()
        val item = compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag("local-sort-menu")))
        item.assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        item.performClick()
        // 菜单会保留一段退场动画。以它真正消失的帧为起点，避免只测到浮层下方的换位。
        compose.waitUntil(5_000) {
            compose.mainClock.advanceTimeByFrame()
            app.store.state.value.shelfSort == sort &&
                compose.onAllNodesWithTag("local-sort-menu").fetchSemanticsNodes().isEmpty()
        }
    }

    private fun checkMenuSort(grid: Boolean) = withShelf(grid) { app ->
        // 最早添加的一本刚读过。「最近阅读」排第一，「添加时间」排在下一行。
        val books = if(grid) listOf(first, middle, last) else listOf(first, last)
        compose.runOnIdle {
            app.store.update { state -> state.copy(books = books, positions = books.associate {
                it.book.ref.key to Position("c1", updatedAt = if(it == last) 400L else it.addedAt)
            }) }
        }
        fun top(saved: SavedBook) = book(saved).fetchSemanticsNode().boundsInRoot.top
        val upper = top(last)
        val lower = top(if(grid) middle else first)
        assertTrue(lower > upper)
        fun checkMove(label: String, sort: Int, from: Float, to: Float) {
            chooseSort(app, label, sort)
            fun fraction() = (top(last) - from) / (to - from)
            if(ValueAnimator.areAnimatorsEnabled()) {
                compose.mainClock.advanceTimeBy(144)
                val early = fraction()
                compose.mainClock.advanceTimeBy(192)
                val late = fraction()
                assertTrue("$label 菜单关闭后应能看到前后两段位移，实际进度 $early → $late",
                    early > 0f && early < .5f && late > .5f && late < 1f)
            }
            compose.mainClock.advanceTimeBy(640)
            assertEquals(to, top(last), 1f)
        }
        checkMove("添加时间", 1, upper, lower)
        checkMove("最近阅读", 0, lower, upper)
    }

    @Test fun sortingToAnEntirelyDifferentFirstScreenBringsBooksInFromBelow() = withShelf(grid = false) { app ->
        val tail = (1..30).map { saved("older-$it", it.toString().padStart(2, '0'), "北岸", it.toLong()) }
        compose.runOnIdle { app.store.update { it.copy(books = it.books + tail) } }
        val slot = book(first).fetchSemanticsNode().boundsInRoot.top
        val incoming = book(tail.first())
        incoming.assertDoesNotExist()
        chooseSort(app, "书名排序", 2)
        if(ValueAnimator.areAnimatorsEnabled()) {
            compose.mainClock.advanceTimeBy(224)
            val early = incoming.fetchSemanticsNode().positionInRoot.y
            compose.mainClock.advanceTimeBy(144)
            val late = incoming.fetchSemanticsNode().positionInRoot.y
            assertTrue("新首项应从下方靠近顶端 $slot，实际位置 $early → $late", early > late && late > slot)
        }
        compose.mainClock.advanceTimeBy(640)
        assertEquals(slot, incoming.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    private fun checkSort(grid: Boolean, reduced: Boolean = false, eInk: Boolean = false) =
        withShelf(grid, reduced, eInk) { app ->
            // 「星」排在「森」之前。添加长尾书目，使列表不能依靠末尾回弹回到顶部。
            val older = (1..16).map { saved("tail-$it", "远方 $it", "北岸", 90L - it) }
            compose.runOnIdle { app.store.update { it.copy(books = it.books + older) } }
            fun axis(saved: SavedBook) = book(saved).fetchSemanticsNode().boundsInRoot.let { if(grid) it.left else it.top }
            val start = axis(first)
            val end = axis(last)
            assertTrue(end > start)
            compose.mainClock.autoAdvance = false
            compose.runOnIdle { app.store.update { it.copy(shelfSort = 2) } }
            compose.mainClock.advanceTimeBy(112)
            if(reduced || eInk || !ValueAnimator.areAnimatorsEnabled()) {
                assertEquals(start, axis(last), 1f)
                assertEquals(end, axis(first), 1f)
            } else {
                assertTrue(axis(first) > start && axis(first) < end)
                assertTrue(axis(last) > start && axis(last) < end)
            }
            compose.mainClock.advanceTimeBy(540)
            assertEquals(start, axis(last), 1f)
            assertEquals(end, axis(first), 1f)
        }

    @Test fun addingAtTheTopKeepsTheNewFirstBookInView() = withShelf(grid = false) { app ->
        val older = (1..18).map { saved("old-$it", "书架旧书 $it", "南岸", 80L - it) }
        compose.runOnIdle { app.store.update { it.copy(books = it.books + older) } }
        val slot = book(first).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.topLeft
        val newest = saved("newest", "月下航线", "北岸", 400)
        compose.runOnIdle { app.store.update { it.copy(books = it.books + newest) } }
        assertEquals(slot, book(newest).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.topLeft)
        assertTrue(book(first).fetchSemanticsNode().boundsInRoot.top > slot.y)
    }

    private fun checkInsertionAndRemoval(grid: Boolean, reduced: Boolean = false) = withShelf(grid, reduced) { app ->
        // 在第二个位置插入，首个可见项保持不变。双列网格中的末本会跨行移动。
        val slot = book(last).fetchSemanticsNode().boundsInRoot.topLeft
        val anchor = book(first).fetchSemanticsNode().boundsInRoot.topLeft
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { app.store.update { it.copy(books = it.books + middle) } }
        compose.mainClock.advanceTimeBy(96)
        val entering = book(middle).assertIsDisplayed().captureToImage().asAndroidBitmap()
        val moving = book(last).fetchSemanticsNode().boundsInRoot.topLeft
        compose.mainClock.advanceTimeBy(600)
        val settled = book(middle).captureToImage().asAndroidBitmap()
        val static = reduced || !ValueAnimator.areAnimatorsEnabled()
        assertEquals(static, entering.sameAs(settled))
        val destination = book(last).fetchSemanticsNode().boundsInRoot.topLeft
        if(static) assertEquals(destination, moving)
        else if(grid) {
            assertTrue("跨行时横向位置应处于新旧两列之间", moving.x > destination.x && moving.x < slot.x)
            assertTrue("跨行时纵向位置应处于新旧两行之间", moving.y > slot.y && moving.y < destination.y)
        }
        assertEquals(slot, book(middle).fetchSemanticsNode().boundsInRoot.topLeft)
        assertEquals(anchor, book(first).fetchSemanticsNode().boundsInRoot.topLeft)

        compose.runOnIdle {
            app.store.update { it.copy(books = it.books.filterNot { saved -> saved.book.ref == middle.book.ref }) }
        }
        if(grid && !static) {
            compose.mainClock.advanceTimeBy(272)
            val returning = book(last).fetchSemanticsNode().boundsInRoot.topLeft
            assertTrue("移出后应跨行补位", returning.x > destination.x && returning.x < slot.x &&
                returning.y > slot.y && returning.y < destination.y)
        }
        compose.mainClock.advanceTimeBy(if (static) 48 else 640)
        book(middle).assertDoesNotExist()
        assertEquals(slot, book(last).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.topLeft)
        assertEquals(anchor, book(first).fetchSemanticsNode().boundsInRoot.topLeft)
        if (reduced) {
            val immediate = book(last).captureToImage().asAndroidBitmap()
            compose.mainClock.advanceTimeBy(600)
            assertTrue("静态模式下补位不应延迟", immediate.sameAs(book(last).captureToImage().asAndroidBitmap()))
        }
    }

    @Test fun clearingSearchWhileResultsChangeDoesNotKeepAnOutgoingCopy() = withShelf(grid = false) { app ->
        compose.onNodeWithTag("local-search-toggle").performClick()
        val query = compose.onNodeWithTag("local-search-field")
        query.performTextReplacement("森林")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("1 本").fetchSemanticsNodes().isNotEmpty() }
        book(last).assertDoesNotExist()
        book(first).assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        query.performTextReplacement("星灯")
        // 等待去抖提交，随后在旧结果退场期间立即清空。
        compose.mainClock.advanceTimeBy(240)
        query.performTextClearance()
        compose.mainClock.advanceTimeBy(760)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("local-search-toggle").performClick()
        book(first).assertIsDisplayed()
        book(last).assertIsDisplayed()
        assertEquals(listOf(first.book.ref, last.book.ref), app.store.state.value.books.map { it.book.ref })
    }

    @Test fun switchingFoldersInBothDirectionsOnlyShowsTheCurrentBooks() = withShelf(grid = true) { app ->
        val picker = compose.onNodeWithTag("local-folder-picker")
        fun select(name: String) {
            picker.performClick()
            compose.onNode(hasText(name) and hasAnyAncestor(hasTestTag("local-folder-menu"))).performClick()
            picker.assertTextContains(name)
        }
        select("南岸")
        book(first).assertDoesNotExist()
        book(last).assertIsDisplayed()
        select("北岸")
        book(last).assertDoesNotExist()
        book(first).assertIsDisplayed()
        select("全部收藏夹")
        book(first).assertIsDisplayed()
        book(last).assertIsDisplayed()
        assertEquals(listOf("北岸", "南岸"), app.store.state.value.books.map { it.folder })
    }
}
