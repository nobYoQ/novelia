package cc.novelia.app.ui.reader

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import cc.novelia.app.ui.saveTestScreenshot
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReaderReplacementsUiTest {
    @get:Rule val compose = createComposeRule()
    @Test fun rulesCanBeAddedPreviewedDisabledEditedAndDeleted() {
        var settings by mutableStateOf(ReaderSettings())
        compose.setContent { NoveliaTheme("light") { AppInteractionMode(false, false) {
            ReaderReplacementsSheet(settings, "爱丽丝来到小镇。", {}, { settings = it })
        } } }
        compose.onNodeWithText("示例").assertIsDisplayed()
        compose.onNodeWithText("添加原词和新词", substring = true).assertDoesNotExist()
        compose.onNodeWithText("长词优先", substring = true).assertDoesNotExist()
        compose.waitForIdle()
        saveTestScreenshot("replacement-empty.png")
        compose.onNodeWithContentDescription("文字替换说明").performClick()
        compose.onNodeWithText("长词优先", substring = true).assertIsDisplayed()
        compose.onNodeWithText("知道了").performClick()
        compose.onNodeWithText("添加规则").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("reader-replacement-preview").assertDoesNotExist()
        compose.onNodeWithText("保存到本书").assertIsNotEnabled()
        saveTestScreenshot("replacement-guide.png")
        compose.onNodeWithTag("reader-replacement-source").performTextInput("爱丽丝")
        compose.onNodeWithTag("reader-replacement-target").performTextInput("艾莉丝")
        compose.onNodeWithTag("reader-replacement-preview").performScrollTo().assertTextContains("显示为：艾莉丝来到小镇。")
        compose.waitForIdle()
        saveTestScreenshot("replacement-editor.png")
        compose.onNodeWithText("保存到本书").performClick()
        compose.runOnIdle { assertEquals(mapOf("爱丽丝" to "艾莉丝"), settings.textReplacements) }
        compose.onNodeWithText("示例").assertDoesNotExist()
        compose.onNodeWithText("预览当前段").performClick()
        compose.onNodeWithTag("reader-replacement-preview").assertTextContains("显示为：艾莉丝来到小镇。")
        compose.waitForIdle()
        saveTestScreenshot("replacement-rules.png")
        compose.onNodeWithText("启用文字替换").performClick()
        compose.onNodeWithTag("reader-replacement-preview").assertTextContains("显示为：爱丽丝来到小镇。")
        compose.onNodeWithContentDescription("编辑 爱丽丝").performScrollTo().performClick()
        compose.onNodeWithTag("reader-replacement-target").performTextReplacement("艾莉西亚")
        compose.onNodeWithText("保存到本书").performClick()
        compose.onNodeWithContentDescription("删除 爱丽丝").performScrollTo().performClick()
        compose.onNodeWithText("删除规则").performClick()
        compose.runOnIdle { assertTrue(settings.textReplacements.isEmpty()) }
        compose.onNodeWithText("示例").assertIsDisplayed()
    }

    @Test fun selectedTextIsPrefilledAndDuplicateRulesAreExplainedBeforeSaving() {
        var settings by mutableStateOf(ReaderSettings(textReplacements = mapOf("爱丽丝" to "艾莉丝")))
        compose.setContent { NoveliaTheme("dark") { AppInteractionMode(false, true) {
            ReaderReplacementsSheet(settings, "爱丽丝和旅人。", {}, { settings = it }, initialSource = "旅人")
        } } }
        compose.onNodeWithTag("reader-replacement-source").assertTextContains("旅人")
        compose.onNodeWithText("长按选词", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("reader-replacement-preview").assertDoesNotExist()
        compose.onNodeWithTag("reader-replacement-target").performTextInput("行者")
        compose.onNodeWithTag("reader-replacement-source").performTextReplacement("爱丽丝")
        compose.onNodeWithText("原词已存在，请编辑已有规则").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("保存到本书").assertIsNotEnabled()
        compose.onNodeWithTag("reader-replacement-source").performScrollTo().performTextReplacement("旅人")
        compose.onNodeWithText("保存到本书").performClick()
        compose.runOnIdle { assertEquals("行者", settings.textReplacements["旅人"]); assertEquals(2, settings.textReplacements.size) }
    }
}
