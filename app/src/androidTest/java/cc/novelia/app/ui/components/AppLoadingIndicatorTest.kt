package cc.novelia.app.ui.components

import android.animation.ValueAnimator
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.AppLoadingIndicator
import cc.novelia.app.ui.components.base.AppLinearProgressIndicator
import cc.novelia.app.ui.components.base.RefreshDroplets
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.LocalReducedMotion
import cc.novelia.app.ui.theme.NoveliaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AppLoadingIndicatorTest {
    @get:Rule val compose = createComposeRule()

    @Test fun indeterminateBarStopsWhenMotionIsDisabledAndResumesWhenEnabled() {
        val reduced = mutableStateOf(false)
        val eInk = mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent {
                NoveliaTheme("light", eInk = eInk.value, reducedMotion = reduced.value) {
                    Box(Modifier.testTag("loading-line")) {
                        AppLinearProgressIndicator(Modifier.width(180.dp).testTag("loading-progress"))
                    }
                }
            }
            val bar = compose.onNodeWithTag("loading-line")
            fun verify(still: Boolean) {
                compose.mainClock.advanceTimeBy(80)
                // Material 会在绘制区域外扩展读屏触摸范围，布局尺寸用外层容器测量。
                bar.assertWidthIsEqualTo(180.dp).assertHeightIsEqualTo(4.dp)
                compose.onNodeWithTag("loading-progress").assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
                val frame = bar.captureToImage().asAndroidBitmap()
                compose.mainClock.advanceTimeBy(320)
                assertEquals(still || !ValueAnimator.areAnimatorsEnabled(), frame.sameAs(bar.captureToImage().asAndroidBitmap()))
            }
            verify(false)
            compose.runOnIdle { reduced.value = true }
            verify(true)
            compose.runOnIdle { reduced.value = false; eInk.value = true }
            verify(true)
            compose.runOnIdle { eInk.value = false }
            verify(false)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun pageAndInlineIndicatorsKeepTheirSizeAndRespectMotionSettings() {
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent {
                MaterialTheme {
                    Row {
                        AppLoadingIndicator(Modifier.testTag("page"))
                        RefreshDroplets(Modifier.testTag("refresh"))
                        CompositionLocalProvider(LocalReducedMotion provides true) {
                            AppLoadingIndicator(Modifier.size(18.dp).testTag("button"))
                        }
                        CompositionLocalProvider(LocalEInkMode provides true) {
                            RefreshDroplets(Modifier.testTag("eink"))
                        }
                    }
                }
            }
            compose.mainClock.advanceTimeByFrame()
            val page = compose.onNodeWithTag("page").assertWidthIsEqualTo(40.dp).assertHeightIsEqualTo(40.dp)
            val button = compose.onNodeWithTag("button").assertWidthIsEqualTo(18.dp).assertHeightIsEqualTo(18.dp)
            val refresh = compose.onNodeWithTag("refresh").assertWidthIsEqualTo(28.dp).assertHeightIsEqualTo(28.dp)
            val eink = compose.onNodeWithTag("eink")
            val indicators = listOf(page, refresh, button, eink)
            val frames = indicators.associateWith {
                it.assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate).captureToImage().asAndroidBitmap()
            }
            compose.mainClock.advanceTimeBy(320)
            for (indicator in indicators) {
                val static = indicator == button || indicator == eink || !ValueAnimator.areAnimatorsEnabled()
                assertEquals(static, frames.getValue(indicator).sameAs(indicator.captureToImage().asAndroidBitmap()))
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}
