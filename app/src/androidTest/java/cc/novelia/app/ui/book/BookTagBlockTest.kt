package cc.novelia.app.ui.book

import androidx.compose.material3.SnackbarHostState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.ui.components.book.TagList
import cc.novelia.app.ui.components.book.WebTagFlow
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.NoveliaTheme
import cc.novelia.app.ui.saveTestScreenshot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BookTagBlockTest {
    @get:Rule val compose = createComposeRule()

    @Test fun translatedDetailTagOpensOneMenuAndSearchesWithTheOriginalTag() {
        var searched: String? = null
        val original = "ファンタジー"
        compose.setContent {
            NoveliaTheme("light") {
                Surface(Modifier.safeDrawingPadding()) {
                    WebTagFlow(listOf(original), setOf(original), mapOf(original to "奇幻"), { searched = it }) { _, _ -> }
                }
            }
        }
        compose.onNodeWithText("奇幻").assertContentDescriptionEquals("更多标签操作 $original").performClick()
        compose.runOnIdle { assertNull(searched) }
        compose.onNodeWithText("$original (奇幻)").assertIsDisplayed()
        compose.onNodeWithText("查看相关作品").performClick()
        compose.runOnIdle { assertEquals(original, searched) }
        compose.onNodeWithText("查看相关作品").assertDoesNotExist()
    }

    @Test fun blocksOriginalTagAndCanUndoWithoutOpeningSearch() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val before = app.store.state.value
        val tag = "異世界"
        try {
            app.store.update { it.copy(blockedTags = setOf("已有屏蔽")) }
            compose.setContent {
                NoveliaTheme("light") {
                    val nav = rememberNavController()
                    val scope = rememberCoroutineScope()
                    val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
                    Surface(Modifier.fillMaxSize().safeDrawingPadding()) { TagList(listOf(tag), c) }
                }
            }
            compose.onNodeWithText("屏蔽标签").assertDoesNotExist()
            compose.onNodeWithContentDescription("更多标签操作 $tag").performClick()
            compose.onNodeWithText("编辑标签翻译").assertIsDisplayed()
            saveTestScreenshot("problem-tag-options.png")
            compose.onNodeWithText("屏蔽标签").performClick()
            compose.runOnIdle { assertEquals(setOf("已有屏蔽", tag), app.store.state.value.blockedTags) }
            compose.onNodeWithContentDescription("更多标签操作 $tag").performClick()
            compose.onNodeWithText("取消屏蔽标签").assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals(setOf("已有屏蔽"), app.store.state.value.blockedTags) }
        } finally { app.store.update { before }; runBlocking { app.store.flush() } }
    }
}
