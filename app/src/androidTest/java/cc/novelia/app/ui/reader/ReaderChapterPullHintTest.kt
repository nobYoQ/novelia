package cc.novelia.app.ui.reader

import android.animation.ValueAnimator
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.AppInteractionMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ReaderChapterPullHintTest {
    @get:Rule val compose = createComposeRule()

    @Test fun thresholdPulsesOncePerGestureWithoutResizingTheFooter() {
        var active by mutableStateOf(true)
        var ready by mutableStateOf(false)
        var reduced by mutableStateOf(false)
        var eInk by mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                AppInteractionMode(eInk, reduced) {
                    ReaderChapterPullHint(if (ready) 1f else if (active) .8f else 0f,
                        active, ready, loading = false, foreground = Color.Black,
                        modifier = Modifier.width(260.dp).background(Color.White))
                }
            }
        }
        val hint = compose.onNodeWithTag("reader-chapter-pull-hint")
        fun frame() = hint.assertHeightIsEqualTo(40.dp).captureToImage().asAndroidBitmap()
        fun pull(held: Boolean, atThreshold: Boolean) {
            compose.runOnIdle { active = held; ready = atThreshold }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(112)
        }
        compose.mainClock.autoAdvance = false
        try {
            pull(true, true)
            compose.onNodeWithText("松手加载下一章").assertIsDisplayed()
            val peak = frame()
            compose.mainClock.advanceTimeBy(400)
            val settled = frame()
            if (ValueAnimator.areAnimatorsEnabled()) assertFalse(peak.sameAs(settled))

            pull(true, false)
            compose.onNodeWithText("继续上拉加载下一章").assertIsDisplayed()
            pull(true, true)
            assertTrue("同一次上拉不重复回弹", settled.sameAs(frame()))
            pull(false, false)
            pull(true, true)
            if (ValueAnimator.areAnimatorsEnabled()) assertFalse(settled.sameAs(frame()))

            compose.runOnIdle { reduced = true }
            compose.mainClock.advanceTimeByFrame()
            val still = frame()
            compose.mainClock.advanceTimeBy(400)
            assertTrue("打开减少动效后立即停止", still.sameAs(frame()))
            pull(false, false)
            compose.runOnIdle { reduced = false; eInk = true }
            pull(true, true)
            val paper = frame()
            compose.mainClock.advanceTimeBy(400)
            assertTrue("电子纸仅显示静态反馈", paper.sameAs(frame()))
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}
