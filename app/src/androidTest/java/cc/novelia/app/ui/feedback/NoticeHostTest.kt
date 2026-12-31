package cc.novelia.app.ui.feedback

import android.animation.ValueAnimator
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.ui.theme.NoveliaTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class NoticeHostTest {
    @get:Rule val compose = createComposeRule()

    private val state = NoticeStack()
    private var reader by mutableStateOf<ReaderSettings?>(null)

    private fun show(reducedMotion: Boolean = true, eInk: Boolean = false, publish: suspend CoroutineScope.() -> Unit) {
        compose.setContent {
            NoveliaTheme("light", reducedMotion = reducedMotion, eInk = eInk) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    // 即使测试设备横屏，也留出至少 420 × 720 dp 的空间供三张卡片排布。
                    val density = minOf(constraints.maxWidth / 420f, constraints.maxHeight / 720f)
                    CompositionLocalProvider(LocalDensity provides Density(density)) {
                        NoticeHost(state, readerSettings = reader, bottomBarHeight = 80.dp)
                    }
                }
                LaunchedEffect(Unit, block = publish)
            }
        }
    }

    @Test fun shelfUndoAppearsAboveNavigationWithoutMovingRegularNotifications() {
        var result: SnackbarResult? = null
        show(reducedMotion = false) {
            launch(start = CoroutineStart.UNDISPATCHED) { state.showSnackbar("普通提示", duration = SnackbarDuration.Indefinite) }
            result = state.showSnackbar(ShelfUndoVisuals("已移出 2 本书"))
        }
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val density = minOf(screen.width / 420f, screen.height / 720f)
        val bottom = compose.onNodeWithText("撤销").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(bottom.top > screen.center.y && bottom.bottom < screen.bottom - 80 * density)
        assertTrue(compose.onNodeWithText("普通提示").fetchSemanticsNode().boundsInRoot.bottom < screen.center.y)
        compose.onNodeWithText("撤销").performClick()
        compose.onNodeWithText("普通提示").assertIsDisplayed()
        compose.runOnIdle { assertEquals(SnackbarResult.ActionPerformed, result) }
    }

    @Test fun eInkShelfUndoStaysActionableAndClosesImmediately() {
        var result: SnackbarResult? = null
        show(reducedMotion = false, eInk = true) { result = state.showSnackbar(ShelfUndoVisuals("已移出 1 本书")) }
        compose.onNodeWithText("撤销").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithText("撤销").performClick()
            repeat(2) { compose.mainClock.advanceTimeByFrame() }
            compose.onNodeWithTag("app-snackbar").assertDoesNotExist()
            compose.runOnIdle { assertEquals(SnackbarResult.ActionPerformed, result) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun closingTheMiddleCardAdmitsTheNextNoticeAndKeepsOtherActionsIndependent() {
        val results = mutableMapOf<Int, SnackbarResult>()
        show(reducedMotion = false) {
            for (id in 1..4) launch(start = CoroutineStart.UNDISPATCHED) {
                results[id] = state.showSnackbar("提示 $id", actionLabel = if (id == 1) "撤销" else null,
                    duration = SnackbarDuration.Indefinite)
            }
        }
        compose.onAllNodesWithTag("app-snackbar").assertCountEquals(3)
        compose.onAllNodesWithContentDescription("关闭提示").assertCountEquals(3)
        compose.onNodeWithText("提示 4").assertDoesNotExist()
        val middle = hasTestTag("app-snackbar") and hasAnyDescendant(hasText("提示 2"))
        compose.onNode(hasContentDescription("关闭提示") and hasAnyAncestor(middle)).performClick()
        compose.onNodeWithText("提示 2").assertDoesNotExist()
        compose.onNodeWithText("提示 4").assertIsDisplayed()
        compose.runOnIdle { assertEquals(mapOf(2 to SnackbarResult.Dismissed), results) }

        compose.onNodeWithText("撤销").performClick()
        compose.onNodeWithText("提示 1").assertDoesNotExist()
        compose.onNodeWithText("提示 3").assertIsDisplayed()
        compose.onNodeWithText("提示 4").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(mapOf(1 to SnackbarResult.ActionPerformed, 2 to SnackbarResult.Dismissed), results)
        }
    }

    @Test fun reducedMotionDismissesWithoutWaitingForAnExitAnimation() {
        var result: SnackbarResult? = null
        show {
            result = state.showSnackbar(StickerSnackbarVisuals("下载完成", Sticker.Celebrate,
                duration = SnackbarDuration.Indefinite, downloadComplete = true))
        }
        compose.onNodeWithText("下载完成").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithContentDescription("关闭提示").performClick()
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithTag("app-snackbar").assertDoesNotExist()
            compose.runOnIdle { assertEquals(SnackbarResult.Dismissed, result) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun secondDownloadStaysVisibleAfterMovingToTheTop() {
        show(reducedMotion = false) {
            for (name in listOf("森林来信", "夏日车站")) launch(start = CoroutineStart.UNDISPATCHED) {
                state.showSnackbar(StickerSnackbarVisuals("「$name」下载完成", Sticker.Celebrate,
                    actionLabel = "查看下载", duration = SnackbarDuration.Indefinite, downloadComplete = true))
            }
        }
        val first = compose.onNodeWithText("「森林来信」下载完成").fetchSemanticsNode().boundsInRoot
        val second = compose.onNodeWithText("「夏日车站」下载完成")
        assertTrue(second.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top > first.bottom)
        compose.mainClock.autoAdvance = false
        try {
            compose.onAllNodesWithContentDescription("关闭提示")[0].performClick()
            compose.mainClock.advanceTimeUntil(1500) { state.active.size == 1 }
            // 刚补位时就应该完整可见。等到所有动画结束才断言，会漏掉重新飞入的问题。
            repeat(2) { compose.mainClock.advanceTimeByFrame() }
            val moved = second.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertEquals(first.center.y, moved.center.y, 1f)
            assertEquals(first.right, moved.right, 1f)
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.onNodeWithContentDescription("关闭提示").assertIsDisplayed().performClick()
        compose.onNodeWithTag("app-snackbar").assertDoesNotExist()
    }

    @Test fun celebrationMovesDownOnlyWhenClosedManually() {
        assumeTrue(ValueAnimator.areAnimatorsEnabled())
        compose.mainClock.autoAdvance = false
        try {
            show(reducedMotion = false) {
                state.showSnackbar(StickerSnackbarVisuals("导入完成", Sticker.Celebrate,
                    duration = SnackbarDuration.Indefinite))
                state.showSnackbar(StickerSnackbarVisuals("同步完成", Sticker.Celebrate))
            }
            fun bounds() = compose.onNodeWithTag("app-snackbar", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            compose.mainClock.advanceTimeBy(600)
            val resting = bounds()
            val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
            assertTrue(resting.center.x > screen.center.x && resting.bottom < screen.center.y)
            compose.onNodeWithContentDescription("关闭提示").performClick()
            compose.mainClock.advanceTimeBy(256)
            assertTrue(bounds().center.y > resting.center.y + resting.height / 3)
            compose.mainClock.advanceTimeBy(720)
            compose.onNodeWithText("同步完成").assertIsDisplayed()
            val second = bounds()
            // 在测试线程查询语义树。允许无障碍服务延长系统建议时长。
            compose.mainClock.advanceTimeBy(3_000)
            val deadline = compose.mainClock.currentTime + 15_000
            while (compose.onAllNodesWithContentDescription("关闭提示").fetchSemanticsNodes().isNotEmpty()) {
                check(compose.mainClock.currentTime < deadline) { "提示没有自动淡出" }
                compose.mainClock.advanceTimeBy(48)
            }
            compose.mainClock.advanceTimeBy(48)
            assertEquals(second.center.y, bounds().center.y, 1f)
            compose.mainClock.advanceTimeBy(300)
            compose.onNodeWithTag("app-snackbar").assertDoesNotExist()
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun switchingToReaderShowsOneBottomCardAndPreservesBothCallbacks() {
        var first: SnackbarResult? = null
        var second: SnackbarResult? = null
        var celebration: SnackbarResult? = null
        show {
            launch(start = CoroutineStart.UNDISPATCHED) {
                celebration = state.showSnackbar(StickerSnackbarVisuals("导入完成", Sticker.Celebrate,
                    duration = SnackbarDuration.Indefinite))
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
                first = state.showSnackbar("笔记已删除", "撤销", true, SnackbarDuration.Indefinite)
            }
            second = state.showSnackbar("已保存书签", "查看", true, SnackbarDuration.Indefinite)
        }
        compose.onAllNodesWithTag("app-snackbar").assertCountEquals(3)
        compose.runOnIdle { reader = ReaderSettings(theme = "paper") }
        val card = compose.onNodeWithTag("app-snackbar").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(card.top > compose.onRoot().fetchSemanticsNode().boundsInRoot.center.y)
        compose.onNodeWithText("已保存书签").assertDoesNotExist()
        compose.onNodeWithText("撤销").performClick()
        compose.onNodeWithText("已保存书签").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(SnackbarResult.Dismissed, celebration)
            assertEquals(SnackbarResult.ActionPerformed, first)
            assertNull(second)
            reader = null
        }
        compose.onNodeWithText("查看").performClick()
        compose.onNodeWithTag("app-snackbar").assertDoesNotExist()
        compose.runOnIdle { assertEquals(SnackbarResult.ActionPerformed, second) }
    }
}
