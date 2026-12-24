package cc.novelia.app.ui.discover

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cc.novelia.app.ui.components.base.QuickFilter
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiscoverToolbarTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowingToolbarMovesSelectedStatusToSummaryWithoutLosingSelection() {
        var width by mutableStateOf(360.dp)
        var selected by mutableIntStateOf(0)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    Box(Modifier.requiredWidth(width)) {
                        DiscoverToolbar(
                            filters = listOf(
                                QuickFilter("排序", listOf("更新", "点击", "相关"), 0) {},
                                QuickFilter("状态", listOf("全部状态", "连载中", "已完结", "短篇"), selected) { selected = it },
                            ),
                            summary = emptyList(), filterCount = if(selected == 0) 0 else 1,
                            resultLabel = "浏览全部", isSaved = false, onFilter = {}, onAssistant = {},
                            onRecent = {}, onSaved = {}, onSave = {}, onReset = {},
                        )
                    }
                }
            }
        }

        compose.onNodeWithContentDescription("状态：全部状态").assertIsDisplayed().performClick()
        compose.onNodeWithText("已完结").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("状态：已完结").assertIsDisplayed().assertTextEquals("已完结")
        compose.runOnIdle { assertEquals(2, selected); width = 280.dp }
        compose.onNodeWithContentDescription("排序：更新").assertIsDisplayed()
        compose.onNodeWithContentDescription("状态：已完结").assertDoesNotExist()
        compose.onNodeWithTag("discover-filter-summary").assertIsDisplayed().assertTextEquals("已完结")
        compose.runOnIdle { width = 360.dp }
        compose.onNodeWithContentDescription("状态：已完结").assertIsDisplayed()
        compose.onNodeWithTag("discover-filter-summary").assertDoesNotExist()
    }
}
