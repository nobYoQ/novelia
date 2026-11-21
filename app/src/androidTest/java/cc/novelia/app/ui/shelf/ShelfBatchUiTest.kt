package cc.novelia.app.ui.shelf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.model.*
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import cc.novelia.app.ui.saveTestScreenshot
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ShelfBatchUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun movingBooksCanScrollPastFourteenFolders() = verifyManyFolders(false)

    @Test fun movingBooksCanPagePastFourteenFoldersOnEInk() = verifyManyFolders(true)

    private fun verifyManyFolders(eInk: Boolean) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val previous = app.store.state.value
        val book = BookCard(BookRef("local", "many-folders-${UUID.randomUUID()}"), "收藏夹滚动测试")
        val folders = listOf(DEFAULT_FOLDER) + (1..40).map { "测试收藏夹 $it" }
        try {
            app.store.update { it.copy(lastShelfLocation = cc.novelia.app.data.model.ShelfLocation(), books = listOf(SavedBook(book)), folders = folders) }
            compose.setContent { AppInteractionMode(eInk, true) { NoveliaTheme("light") {
                val controller = AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() })
                ShelfScreen(controller)
            } } }
            compose.onNodeWithTag("shelf-book-${book.ref.key}").performTouchInput { longClick() }
            compose.onNodeWithTag("local-selection-move").performClick()
            compose.onNodeWithText("移入收藏夹").assertIsDisplayed()
            val target = compose.onNode(hasText(folders.last()) and hasAnyAncestor(isDialog()))
            repeat(20) {
                if(!target.isDisplayed()) {
                    if(eInk) compose.onNode(hasText("下一屏") and hasAnyAncestor(isDialog())).performClick()
                    else compose.onNode(hasScrollAction() and hasAnyAncestor(isDialog())).performTouchInput { swipeUp() }
                }
            }
            target.assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals(folders.last(), app.store.state.value.books.single().folder) }
            compose.onNodeWithText("移入收藏夹").assertDoesNotExist()
        } finally { app.store.update { previous }; runBlocking { app.store.flush() } }
    }

    @Test fun selectedShelfBooksCanBeRemovedAndUndoneAndFilesHaveSeparateDeleteConfirmation() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        assumeTrue(app.session.profile.value == null)
        val previous = app.store.state.value
        val local = BookCard(BookRef("local", "batch-ui-${UUID.randomUUID()}"), "批量操作本地书")
        val web = BookCard(BookRef("syosetu", "batch-ui-${UUID.randomUUID()}"), "保留的网络书")
        fun chooseRemoval(label: String) {
            compose.onNodeWithText("已选 1 本").assertIsDisplayed()
            compose.onNodeWithTag("local-selection-more").assertIsEnabled().assertIsDisplayed().performClick()
            compose.onNodeWithTag("local-selection-remove").assertIsDisplayed()
                .assert(hasAnyDescendant(hasText(label)))
            compose.onNodeWithText(label).performClick()
        }
        try {
            app.store.update { it.copy(books = listOf(SavedBook(local), SavedBook(web)),
                lastShelfLocation = ShelfLocation(), deleteLocalCopyOnShelfRemoval = false) }
            compose.setContent { AppInteractionMode(false, true) { NoveliaTheme("light") {
                val snackbar = remember { SnackbarHostState() }
                val controller = AppController(app, rememberNavController(), rememberCoroutineScope(), snackbar)
                Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding -> Box(Modifier.padding(padding)) { ShelfScreen(controller) } }
            } } }
            compose.onNodeWithTag("shelf-tab-0").assertIsSelected()
            compose.onNodeWithTag("shelf-book-${local.ref.key}").performTouchInput { longClick() }
            chooseRemoval("移出书架")
            compose.onNodeWithText("取消").performClick()
            compose.runOnIdle { assertEquals(2, app.store.state.value.books.size) }
            chooseRemoval("移出书架")
            compose.onNodeWithText("移出书架").performClick()
            compose.waitUntil(5_000) { app.store.state.value.books.none { it.book.ref == local.ref } }
            compose.runOnIdle { assertEquals(web.ref, app.store.state.value.books.single().book.ref) }
            compose.onNodeWithText("撤销").performClick()
            compose.waitUntil(5_000) { app.store.state.value.books.size == 2 }
            compose.onNodeWithTag("shelf-tab-1").performClick().assertIsSelected()
            compose.onNodeWithTag("shelf-book-${local.ref.key}").performTouchInput { longClick() }
            compose.onNodeWithText("全选").performClick()
            compose.onNodeWithText("批量移出书架").assertDoesNotExist()
            chooseRemoval("删除本地副本")
            compose.onNodeWithText("删除本地副本").assertIsDisplayed()
            saveTestScreenshot("problem-shelf-batch-delete.png")
            compose.onNodeWithText("删除本地副本").performClick()
            compose.waitUntil(5_000) { app.store.state.value.books.none { it.book.ref == local.ref } }
            compose.runOnIdle { assertEquals(web.ref, app.store.state.value.books.single().book.ref) }
        } finally { app.store.update { previous }; runBlocking { app.store.flush() } }
    }
}
