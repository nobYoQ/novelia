package cc.novelia.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.book.LocalSeriesTags
import cc.novelia.app.ui.theme.NoveliaTheme
import org.junit.Rule
import org.junit.Test

class LocalSeriesTagsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun translatedReadOnlyTagsCanExpandAndRestoreWithoutOnlineActions() {
        val restore = StateRestorationTester(compose)
        val tags = listOf("ファンタジー", "青春", "时间旅行", "治愈", "海边小镇", "书信")
        restore.setContent { NoveliaTheme("light") {
            Box(Modifier.safeDrawingPadding().width(200.dp)) {
                LocalSeriesTags(tags, mapOf("ファンタジー" to "奇幻"))
            }
        } }
        compose.onNodeWithText("奇幻").assertIsDisplayed().assertHasNoClickAction()
        compose.onNodeWithText("ファンタジー").assertDoesNotExist()
        compose.onNodeWithContentDescription("更多标签操作 ファンタジー").assertDoesNotExist()
        compose.onNodeWithText("书信").assertDoesNotExist()
        val toggle = compose.onNodeWithTag("local-series-tags-toggle")
        toggle.assertTextContains("+", substring = true).performClick()
        compose.onNodeWithText("书信").assertIsDisplayed().assertHasNoClickAction()
        restore.emulateSavedInstanceStateRestore()
        toggle.assertTextContains("收起").performClick()
        compose.onNodeWithText("书信").assertDoesNotExist()
    }
}
