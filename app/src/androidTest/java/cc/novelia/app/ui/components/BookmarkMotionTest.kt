package cc.novelia.app.ui.components

import android.animation.ValueAnimator
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.book.BookFavoriteActions
import cc.novelia.app.ui.book.BookFavoriteFeedback
import cc.novelia.app.ui.components.book.bookmarkMotion
import cc.novelia.app.ui.shelf.BookFavoriteState
import cc.novelia.app.ui.theme.LocalReducedMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BookmarkMotionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun detailFeedbackFollowsCommittedTabOnceInEitherArrivalOrder() {
        val feedback = BookFavoriteFeedback()
        val saved = BookFavoriteState(local = true, cloudFolder = "saved")
        val pending = saved.copy(local = false, pendingMethod = "PUT")
        var state by mutableStateOf(BookFavoriteState(false, null))
        compose.setContent {
            MaterialTheme {
                Surface(Modifier.requiredWidth(320.dp)) {
                    BookFavoriteActions(state, onLocal = {}, onCloud = {}, feedback = feedback)
                }
            }
        }
        val local = compose.onNodeWithTag("book-local-favorite")
        val cloud = compose.onNodeWithTag("book-cloud-favorite")
        fun localFrame() = local.captureToImage().asAndroidBitmap()
        fun cloudFrame() = cloud.captureToImage().asAndroidBitmap()
        fun update(ms: Long, change: () -> Unit) {
            compose.runOnIdle(change)
            compose.mainClock.advanceTimeBy(ms)
        }
        // 原生按压波纹不由 Compose 测试时钟控制，避免把波纹误判为本地副本回弹。
        local.performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.mainClock.autoAdvance = false
        try {
            // 从本地入口打开面板，切换到云端提交。通知先到，详情稍后才结束待同步状态。
            update(500) { state = pending }
            val waiting = cloudFrame()
            update(144) { feedback.added(toCloud = true) }
            assertTrue("等待同步时不播放", waiting.sameAs(cloudFrame()))
            update(272) { state = saved } // 等按钮原有的背景和文字过渡结束
            val localCopy = localFrame()
            val cloudAdding = cloudFrame()
            compose.mainClock.advanceTimeBy(500)
            val cloudStill = cloudFrame()
            assertTrue("自动生成的本地副本不播放", localCopy.sameAs(localFrame()))
            assertEquals(!ValueAnimator.areAnimatorsEnabled(), cloudAdding.sameAs(cloudStill))

            // 再次收到相同收藏状态时，云端不重播。本地提交的成功通知晚于状态更新。
            update(500) { state = pending }
            update(272) { state = saved }
            assertTrue("旧通知不重播", cloudStill.sameAs(cloudFrame()))
            update(144) { feedback.added(toCloud = false) }
            assertEquals(!ValueAnimator.areAnimatorsEnabled(), localCopy.sameAs(localFrame()))
            assertTrue("本地提交不影响云端", cloudStill.sameAs(cloudFrame()))
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun onlyConfirmedManualAddsBounceAndReducedMotionStopsAnActiveBounce() {
        var saved by mutableStateOf(true)
        var pending by mutableStateOf(false)
        var reduced by mutableStateOf(false)
        lateinit var request: () -> Unit
        try {
            compose.setContent {
                MaterialTheme {
                    CompositionLocalProvider(LocalReducedMotion provides reduced) {
                        val motion = bookmarkMotion(saved && !pending, { pending = true }, canAdd = !saved && !pending)
                        SideEffect { request = motion.onClick }
                        // 保持图形不变，单独检查动效，避免按钮波纹和图标互换干扰结果。
                        Box(Modifier.testTag("frame").size(44.dp).background(Color.White), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(20.dp).then(motion.icon).background(Color.Black))
                        }
                    }
                }
            }
            fun frame() = compose.onNodeWithTag("frame").captureToImage().asAndroidBitmap()
            fun update(change: () -> Unit) {
                compose.runOnIdle(change)
                compose.mainClock.advanceTimeBy(144)
            }
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            compose.mainClock.advanceTimeBy(144)
            val still = frame()
            update { saved = false }
            assertTrue("已有收藏不播放", still.sameAs(frame()))
            update { saved = true }
            assertTrue("外部状态更新不播放", still.sameAs(frame()))
            update { saved = false }
            update { request(); saved = true }
            assertTrue("待同步时不播放", still.sameAs(frame()))
            update { pending = false }
            assertEquals(!ValueAnimator.areAnimatorsEnabled(), still.sameAs(frame()))
            update { reduced = true }
            assertTrue("开启减少动效应立即静止", still.sameAs(frame()))
            update { reduced = false }
            assertTrue("恢复动效不重播", still.sameAs(frame()))
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}
