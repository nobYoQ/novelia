package cc.novelia.app.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.FilterCountIcon
import cc.novelia.app.ui.components.base.FilterCountLabel
import cc.novelia.app.ui.components.base.LayoutToggleButton
import cc.novelia.app.ui.theme.LocalReducedMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ToolbarMotionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun switchingLayoutsKeepsTheHitAreaAndAnnouncesTheNextAction() {
        var grid by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme { LayoutToggleButton(grid, { grid = !grid }, Modifier.size(48.dp)) }
            }
        }
        repeat(2) {
            compose.onNodeWithContentDescription("切换为网格布局")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "列表布局"))
                .assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp).performClick()
            compose.onNodeWithContentDescription("切换为列表布局")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "网格布局"))
                .performClick()
        }
    }

    @Test fun restoredAndClearedCountsDoNotReplayOrKeepStaleSemantics() {
        var count by mutableIntStateOf(2)
        var reduced by mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent {
                CompositionLocalProvider(LocalReducedMotion provides reduced) {
                    MaterialTheme {
                        Row(Modifier.testTag("controls")) {
                            AppIconButton({}) { FilterCountIcon(count, "筛选书架") }
                            FilterCountLabel(count)
                        }
                    }
                }
            }
            val controls = compose.onNodeWithTag("controls")
            val bounds = controls.getUnclippedBoundsInRoot()
            val initial = controls.captureToImage().asAndroidBitmap()
            compose.mainClock.advanceTimeBy(120)
            assertTrue(initial.sameAs(controls.captureToImage().asAndroidBitmap()))
            compose.runOnIdle { count = 0 }
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("2").assertDoesNotExist()
            compose.onNodeWithText("筛选").assertIsDisplayed()
            compose.runOnIdle { count = 3 }
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("筛选 3").assertIsDisplayed()
            compose.runOnIdle { reduced = true; count = 0 }
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("3").assertDoesNotExist()
            assertEquals(bounds, controls.getUnclippedBoundsInRoot())
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}
