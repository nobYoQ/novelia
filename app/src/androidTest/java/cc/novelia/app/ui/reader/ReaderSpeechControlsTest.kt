package cc.novelia.app.ui.reader

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.reader.SpeechPlayback
import cc.novelia.app.reader.SpeechSegment
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import cc.novelia.app.ui.saveTestScreenshot
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReaderSpeechControlsTest {
    @get:Rule val compose = createComposeRule()
    @Test fun sentenceControlsAndFollowSwitchReflectPlayback() {
        var playback by mutableStateOf(SpeechPlayback("test", "local/book", "one", SpeechSegment("雨停了，邮差沿着山间的石阶慢慢上行。", 0, "original"), 0, 3, true))
        var settings by mutableStateOf(ReaderSettings())
        var engineSettingsOpened = false
        var restarts = 0
        var stops = 0
        compose.setContent { NoveliaTheme("light") { AppInteractionMode(false, false) {
            ReaderSpeechSheet(settings, "正在朗读：第一章 山间来信", {}, { restarts++ }, {}, {}, { stops++ }, {}, playback,
                onPrevious = { playback = playback.copy(index = playback.index - 1) },
                onNext = { playback = playback.copy(index = playback.index + 1) },
                onFollow = { playback = playback.copy(following = it) },
                onRate = { settings = settings.copy(speechRate = it) }, onTimer = { settings = settings.copy(speechMinutes = it) },
                onEngineSettings = { engineSettingsOpened = true })
        } } }
        compose.onNodeWithTag("reader-speech-sentence").assertTextContains("第 1 / 3 句")
        saveTestScreenshot("speech-options.png")
        compose.onNodeWithContentDescription("上一句").assertIsNotEnabled()
        compose.onNodeWithContentDescription("下一句").performScrollTo().performClick()
        compose.onNodeWithTag("reader-speech-sentence").performScrollTo().assertTextContains("第 2 / 3 句")
        compose.onNodeWithText("跟随朗读位置").performScrollTo().performClick()
        compose.runOnIdle { assertFalse(playback.following) }
        compose.onNodeWithContentDescription("上一句").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(0, playback.index) }
        compose.onNodeWithText("语速").performScrollTo().performClick()
        compose.onNode(hasText("1×") and hasAnyAncestor(isPopup())).assertIsSelected()
        compose.onNodeWithText("1.25×").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1.25f, settings.speechRate) }
        for((rate, label) in listOf(.25f to "0.25×", 4f to "4×")) {
            compose.onNodeWithText("语速").performScrollTo().performClick()
            val option = compose.onNode(hasText(label) and hasAnyAncestor(isPopup())).performScrollTo().assertIsDisplayed()
            if(rate == 4f) saveTestScreenshot("speech-rate-options.png")
            option.performClick()
            compose.runOnIdle { assertEquals(rate, settings.speechRate) }
            compose.onNodeWithText("语速").assertTextContains(label)
        }
        compose.onNodeWithText("定时停止").performScrollTo().performClick()
        compose.onNodeWithText("15 分钟").performClick()
        compose.runOnIdle { assertEquals(4f, settings.speechRate); assertEquals(15, settings.speechMinutes) }
        compose.onNodeWithText("定时停止").performScrollTo().performClick()
        compose.onNodeWithText("不限时").performClick()
        compose.runOnIdle { assertEquals(0, settings.speechMinutes) }
        compose.onNodeWithText("定时停止").assertTextContains("不限时")
        compose.onNodeWithText("系统朗读引擎").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(engineSettingsOpened) }
        compose.onNodeWithContentDescription("从当前段重读").performScrollTo().performClick()
        compose.onNodeWithContentDescription("停止朗读").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, restarts); assertEquals(1, stops) }
    }

    @Test fun speechPreferencesReachBothLimitsAndShowExactRates() {
        var settings by mutableStateOf(ReaderSettings())
        compose.setContent { NoveliaTheme("light") { AppInteractionMode(false, true) {
            ReaderPreferences(settings, modifier = Modifier.safeDrawingPadding()) { settings = it }
        } } }
        compose.onNodeWithText("更多").performClick()
        compose.onNodeWithText("朗读").performScrollTo().performClick()
        for((rate, label) in listOf(.25f to "0.25×", 1.25f to "1.25×", 4f to "4×")) {
            compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(settings.speechRate, .25f..4f)))
                .performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(rate) }
            compose.runOnIdle { assertEquals(rate, settings.speechRate) }
            compose.onNodeWithText("朗读速度 $label").performScrollTo().assertIsDisplayed()
            if(rate == .25f) saveTestScreenshot("speech-speed-min.png")
        }
    }

    @Test fun idlePanelShowsTheExcerptAndKeepsPreparationFeedback() {
        var status by mutableStateOf("")
        compose.setContent { NoveliaTheme("light") { AppInteractionMode(false, false) {
            ReaderSpeechSheet(ReaderSettings(speechRate = .9f), status, {}, { status = "正在准备朗读…" },
                {}, {}, {}, {}, sample = "风翻过一页书。")
        } } }
        compose.onNodeWithText("风翻过一页书。").assertIsDisplayed()
        compose.onNodeWithText("语速").assertTextContains("0.9×")
        compose.onNode(hasContentDescription("关闭朗读面板") or hasText("关闭面板")).assertHasClickAction()
        saveTestScreenshot("speech-start.png")
        compose.onNodeWithText("从这里开始朗读").performClick().assertIsNotEnabled()
        compose.onNodeWithText("正在准备朗读…").assertIsDisplayed()
        compose.runOnIdle { status = "朗读准备失败，请重试" }
        compose.onNodeWithText("朗读准备失败，请重试").assertIsDisplayed()
        compose.onNodeWithText("从这里开始朗读").assertIsEnabled()
    }

    @Test fun dockKeepsSentenceControlsOutsideTheBodyAtLargeFontSizes() {
        var playback by mutableStateOf(SpeechPlayback("test", "local/book", "one", SpeechSegment("山间的旅人走向图书馆。", 0, "original"), 0, 3, true))
        var fontScale by mutableFloatStateOf(1f)
        var theme by mutableStateOf("light")
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                NoveliaTheme(theme) { AppInteractionMode(false, true) {
                    Column(Modifier.width(360.dp).fillMaxHeight()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Text("正文仍然可见") }
                        ReaderSpeechDock(playback, "正在朗读", { playback = playback.copy(index = playback.index - 1) },
                            { playback = playback.copy(index = playback.index + 1) }, { playback = playback.copy(playing = false) },
                            { playback = playback.copy(playing = true) }, {}, { playback = playback.copy(following = it) }, {})
                    }
                } }
            }
        }
        compose.onNodeWithContentDescription("下一句").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("暂停").performClick()
        compose.onNodeWithContentDescription("上一句").performClick()
        compose.runOnIdle { assertEquals(0, playback.index); assertFalse(playback.playing); assertTrue(playback.following) }
        compose.onNodeWithText("正文仍然可见").assertIsDisplayed()
        saveTestScreenshot("speech-dock.png")
        compose.runOnIdle { fontScale = 2f; theme = "dark" }
        compose.onNodeWithContentDescription("下一句").assertIsDisplayed().performClick()
        compose.onNodeWithText("继续").performClick()
        compose.runOnIdle { assertEquals(1, playback.index); assertTrue(playback.playing) }
        saveTestScreenshot("speech-dock-large.png")
    }
}
