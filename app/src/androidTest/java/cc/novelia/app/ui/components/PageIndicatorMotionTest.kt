package cc.novelia.app.ui.components

import android.animation.ValueAnimator
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import cc.novelia.app.ui.components.base.PageControls
import cc.novelia.app.ui.theme.LocalReducedMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PageIndicatorMotionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun adjacentPagesSlideAcrossTheGapButJumpsSkipIntermediateNumbersInRtl() {
        var page by mutableIntStateOf(0)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = lightColorScheme(surface = Color.White, secondaryContainer = Color.Blue)) {
                    Surface(Modifier.width(320.dp)) { PageControls(page, 5) { page = it } }
                }
            }
        }
        val controls = compose.onNodeWithTag("page-controls")
        val origin = controls.fetchSemanticsNode().boundsInRoot.topLeft
        fun number(n: Int) = compose.onNodeWithContentDescription("第 $n 页")
        fun gap(n: Int): Color {
            val left = number(n + 1).fetchSemanticsNode().boundsInRoot
            val right = number(n).fetchSemanticsNode().boundsInRoot
            return controls.captureToImage().toPixelMap()[
                ((left.right + right.left) / 2 - origin.x).toInt(), (left.center.y - origin.y).toInt()]
        }
        compose.mainClock.autoAdvance = false
        try {
            assertEquals(Color.White, gap(1))
            number(2).performClick()
            compose.mainClock.advanceTimeBy(128)
            if (ValueAnimator.areAnimatorsEnabled()) assertEquals(Color.Blue, gap(1))
            compose.mainClock.advanceTimeBy(400)
            assertEquals(Color.White, gap(1))
            number(5).performClick()
            compose.mainClock.advanceTimeBy(128)
            assertEquals(Color.White, gap(3))
            number(5).assertIsSelected()
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun pressPreviewsBeforeTheFooterIsRemovedAndCancellationDoesNotTurnThePage() {
        val changes = mutableListOf<Int>()
        var displayed by mutableStateOf(true)
        var reduced by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides reduced) {
                MaterialTheme {
                    Surface(Modifier.width(340.dp)) {
                        if (displayed) PageControls(0, 5) { changes += it; displayed = false }
                    }
                }
            }
        }
        val first = compose.onNodeWithContentDescription("第 1 页")
        val second = compose.onNodeWithContentDescription("第 2 页")
        compose.mainClock.autoAdvance = false
        try {
            val before = first.captureToImage().asAndroidBitmap()
            second.performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(450)
            first.assertIsSelected()
            assertEquals(!ValueAnimator.areAnimatorsEnabled(), before.sameAs(first.captureToImage().asAndroidBitmap()))
            second.performTouchInput { cancel() }
            compose.mainClock.advanceTimeBy(450)
            assertTrue(before.sameAs(first.captureToImage().asAndroidBitmap()))
            compose.runOnIdle { assertTrue(changes.isEmpty()); reduced = true }
            compose.mainClock.advanceTimeByFrame()
            val static = first.captureToImage().asAndroidBitmap()
            second.performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(180)
            assertTrue(static.sameAs(first.captureToImage().asAndroidBitmap()))
            second.performTouchInput { up() }
            compose.mainClock.advanceTimeByFrame()
            first.assertDoesNotExist()
            compose.runOnIdle { assertEquals(listOf(1), changes) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}
