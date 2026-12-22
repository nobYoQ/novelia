package cc.novelia.app.ui.downloads

import android.animation.ValueAnimator
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.model.DownloadEntry
import cc.novelia.app.ui.feedback.Sticker
import cc.novelia.app.ui.feedback.StickerSnackbarHost
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.LocalReducedMotion
import cc.novelia.app.ui.theme.NoveliaTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DownloadFeedbackTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var controller: AppController

    @Test fun startFeedbackStaysOnTheCurrentPageUntilItsActionIsClicked() {
        setup()
        compose.runOnIdle {
            controller.message("已开始下载", actionLabel = "查看下载") { controller.go("downloads", replaceTop = true) }
        }
        compose.onNodeWithText("已开始下载").assertIsDisplayed()
        compose.runOnIdle { assertEquals("book", controller.nav.currentDestination?.route) }
        compose.onNodeWithText("查看下载").performClick()
        compose.runOnIdle { assertEquals("downloads", controller.nav.currentDestination?.route) }
    }

    @Test fun completionActionOpensDownloadsWithoutDuplicatingTheCurrentDestination() {
        setup()
        compose.runOnIdle {
            controller.go("downloads")
            controller.celebrate("第1卷下载完成", Sticker.Celebrate, actionLabel = "查看下载", downloadComplete = true) {
                controller.go("downloads", replaceTop = true)
            }
        }
        compose.onNodeWithText("第1卷下载完成").assertIsDisplayed()
        compose.onNodeWithText("查看下载").performClick()
        compose.runOnIdle { controller.back() }
        compose.runOnIdle { assertEquals("book", controller.nav.currentDestination?.route) }
    }

    @Test fun completionMorphsOnceAndNeverReplaysForHistoryOrFailedDownloads() {
        var status by mutableStateOf("已完成")
        var reduced by mutableStateOf(false)
        var id by mutableIntStateOf(1)
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides reduced) {
                key(id) { DownloadStatusIcon(status, Modifier.size(40.dp).testTag("icon")) }
            }
        }
        fun frame() = compose.onNodeWithTag("icon").captureToImage().asAndroidBitmap()
        fun update(ms: Long, change: () -> Unit) {
            compose.runOnIdle(change)
            compose.mainClock.advanceTimeBy(ms)
        }
        val done = frame()
        compose.mainClock.autoAdvance = false
        try {
            update(64) { status = DownloadEntry.RECEIVING }
            val arrow = frame()
            update(64) { status = "失败" }
            val failed = frame()
            compose.mainClock.advanceTimeBy(480)
            assertTrue(failed.sameAs(frame()))
            update(64) { status = DownloadEntry.RECEIVING }
            assertTrue(arrow.sameAs(frame()))
            update(320) { status = "已完成" }
            val landing = frame()
            assertEquals(!ValueAnimator.areAnimatorsEnabled(), done.sameAs(landing))
            assertTrue(!arrow.sameAs(landing))
            compose.mainClock.advanceTimeBy(640)
            assertTrue(done.sameAs(frame()))
            update(240) { id++ }
            assertTrue("滚回历史记录不重播", done.sameAs(frame()))
            update(64) { status = DownloadEntry.QUEUED }
            update(240) { status = "已完成" }
            update(32) { reduced = true }
            assertTrue(done.sameAs(frame()))
            update(240) { reduced = false }
            assertTrue("重新允许动画不补播", done.sameAs(frame()))
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    private fun setup() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        compose.setContent {
            AppInteractionMode(false, true) {
                NoveliaTheme("light") {
                    val nav = rememberNavController()
                    val scope = rememberCoroutineScope()
                    val snackbar = remember { SnackbarHostState() }
                    controller = remember { AppController(app, nav, scope, snackbar) }
                    Scaffold(snackbarHost = { StickerSnackbarHost(snackbar) }) { padding ->
                        Box(Modifier.padding(padding)) {
                            NavHost(nav, startDestination = "book") {
                                composable("book") { Text("文库详情") }
                                composable("downloads") { Text("下载管理") }
                            }
                        }
                    }
                }
            }
        }
    }
}
