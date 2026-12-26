package cc.novelia.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Tab
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cc.novelia.app.ui.components.base.AppFilterChip
import cc.novelia.app.ui.components.base.AppPageTabs
import cc.novelia.app.ui.components.base.AppText
import cc.novelia.app.ui.components.base.AppTextField
import cc.novelia.app.ui.theme.NoveliaTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class StaticControlTest {
    @get:Rule val compose = createComposeRule()

    @Test fun tabsAndFiltersSettleInOneFrameAndTextInputKeepsFocus() {
        var eInk by mutableStateOf(false)
        compose.setContent {
            NoveliaTheme("light", reducedMotion = !eInk, eInk = eInk) {
                var selected by remember { mutableIntStateOf(0) }
                var filtered by remember { mutableStateOf(false) }
                var text by remember { mutableStateOf("") }
                Column {
                    AppPageTabs(selected, 2) { index ->
                        Tab(selected == index, { selected = index }, text = { AppText(if(index == 0) "简介" else "目录") })
                    }
                    AppFilterChip(filtered, { filtered = !filtered }, label = { AppText("收藏") },
                        modifier = Modifier.testTag("filter"))
                    AppTextField(text, { text = it }, Modifier.testTag("query"), label = { AppText("书名") })
                }
            }
        }
        val tabs = compose.onNodeWithTag("page-tabs")
        val chip = compose.onNodeWithTag("filter")
        val input = compose.onNodeWithTag("query")
        compose.mainClock.autoAdvance = false
        try {
            for (useInk in listOf(false, true)) {
                compose.runOnIdle { eInk = useInk }
                compose.mainClock.advanceTimeByFrame()
                val target = compose.onNodeWithText(if(useInk) "简介" else "目录")
                target.performClick()
                chip.performClick()
                compose.mainClock.advanceTimeByFrame()
                target.assertIsSelected()
                val row = tabs.captureToImage().asAndroidBitmap()
                val filter = chip.captureToImage().asAndroidBitmap()
                compose.mainClock.advanceTimeBy(120)
                assertTrue(row.sameAs(tabs.captureToImage().asAndroidBitmap()))
                assertTrue(filter.sameAs(chip.captureToImage().asAndroidBitmap()))
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        input.performClick().performTextInput("夏")
        compose.runOnIdle { eInk = false }
        input.assertIsFocused().performTextInput("日")
        input.assertTextContains("夏日")
    }
}
