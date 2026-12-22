package cc.novelia.app.ui.components

import android.animation.ValueAnimator
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.searchClearIcon
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.LocalReducedMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class SearchClearIconTest {
    @get:Rule val compose = createComposeRule()
    private var query by mutableStateOf("冒险")
    private var clears = 0

    private fun show(reduced: Boolean = false, eInk: Boolean = false) {
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides reduced, LocalEInkMode provides eInk) {
                MaterialTheme {
                    Row(Modifier.testTag("slot")) {
                        Spacer(Modifier.size(8.dp))
                        searchClearIcon(query, { query = ""; clears++ }, Modifier.testTag("clear"))?.invoke()
                    }
                }
            }
        }
        compose.mainClock.autoAdvance = false
    }

    private fun clear() {
        compose.onNodeWithContentDescription("清空搜索").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("clear").assertDoesNotExist()
        compose.onNodeWithContentDescription("清空搜索").assertDoesNotExist()
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
        compose.runOnIdle { assertEquals("", query) }
    }

    @Test fun exitIsDecorativeAndTypingAgainCancelsIt() {
        assumeTrue(ValueAnimator.areAnimatorsEnabled())
        show()
        try {
            val slot = compose.onNodeWithTag("slot")
            val initial = slot.captureToImage().asAndroidBitmap()
            clear()
            compose.mainClock.advanceTimeBy(100)
            slot.assertWidthIsEqualTo(56.dp)
            assertFalse(initial.sameAs(slot.captureToImage().asAndroidBitmap()))
            compose.runOnIdle { query = "旅行" }
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithTag("clear").assertIsDisplayed().assertHasClickAction()
            compose.mainClock.advanceTimeBy(400)
            clear()
            compose.mainClock.advanceTimeBy(400)
            slot.assertWidthIsEqualTo(8.dp)
            compose.runOnIdle { assertEquals(2, clears) }
        } finally { compose.mainClock.autoAdvance = true }
    }

    @Test fun reducedMotionReleasesTheSlotImmediately() = staticExit(reduced = true)
    @Test fun eInkReleasesTheSlotImmediately() = staticExit(eInk = true)

    private fun staticExit(reduced: Boolean = false, eInk: Boolean = false) {
        show(reduced, eInk)
        try {
            clear()
            compose.onNodeWithTag("slot").assertWidthIsEqualTo(8.dp)
        } finally { compose.mainClock.autoAdvance = true }
    }
}
