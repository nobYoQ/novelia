package cc.novelia.app.ui.book

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.model.Author
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.ui.components.book.bookUpdateDateTime
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WebDetailInfoTest {
    @get:Rule val compose = createComposeRule()

    @Test fun overviewKeepsReadingStatsTagMenusAndExpandableContent() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val ref = BookRef("kakuyomu", "web-detail-layout-test")
        val updated = System.currentTimeMillis() / 1000 - 7200
        val detail = WebDetail(
            titleZh = "夏日尽头的邮局", titleJp = "夏の終わりの郵便局", type = "连载中",
            authors = listOf(Author("朝雾澪")), lastReadChapterId = "36", wenkuId = "summer",
            introductionZh = "海边的邮局每年只开七天。哥哥失踪后的第三年，我收到了他从十年后寄来的信。\n信里夹着一张泛黄的船票。\n哥哥在背面写道，“在夏天结束前，别让最后一班船靠岸。”",
            attentions = listOf("暴力描写"),
            keywords = listOf("奇幻", "青春", "时间旅行", "治愈", "海边小镇", "亲情", "夏日", "邮局"),
            updateAt = updated, totalCharacters = 326418, visited = 184032, jp = 128, sakura = 128, gpt = 112, youdao = 76,
            toc = (1..128).map { n ->
                val title = when(n) { 36 -> "风捎来的信"; 128 -> "夏天的回信"; else -> "来信 $n" }
                TocItem(titleZh = title, chapterId = "$n", createAt = 1704153600L + n)
            })
        compose.setContent {
            NoveliaTheme("light") { AppInteractionMode(false, true) {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()).also {
                    it.uiResults.webDetails.put(it.detailKey("novel/${ref.key}"), detail)
                } }
                Box(Modifier.width(412.dp)) { BookScreen(c, ref) }
            } }
        }
        compose.onNodeWithTag("book-read-action").assertTextContains("第 36 章 · 风捎来的信")
        compose.onNodeWithTag("book-update-chapter").assertTextContains("第 128 章 · 夏天的回信")
        saveTestScreenshot("web-detail-overview.png")
        compose.onNodeWithTag("book-update-time").assertTextEquals("2 小时前").performClick()
        compose.onNodeWithTag("book-update-time").assertTextEquals(bookUpdateDateTime(updated)!!).performClick()
        val count = compose.onNodeWithTag("book-character-count").performScrollTo()
        val bounds = count.fetchSemanticsNode().boundsInWindow
        count.performClick()
        compose.onNodeWithTag("exact-character-count").assertTextEquals("326,418 字").assert(hasAnyAncestor(isPopup()))
        assertEquals(bounds, count.fetchSemanticsNode().boundsInWindow)
        saveTestScreenshot("web-character-bubble.png")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        compose.onNodeWithTag("exact-character-count").assertDoesNotExist()
        compose.onNodeWithTag("book-visits").performScrollTo().assertTextContains("18.4 万浏览").performClick()
        compose.onNodeWithTag("exact-visits").assertTextEquals("184,032 次浏览").assert(hasAnyAncestor(isPopup()))
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        saveTestScreenshot("web-visits-bubble.png")
        // 通过系统派发气泡外的点击，验证真实窗口的关闭行为。
        val touch = bounds.center
        val time = SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, time, action, touch.x, touch.y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(event, true) }
            finally { event.recycle() }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("exact-visits").assertDoesNotExist()
        compose.onNodeWithTag("book-intro-toggle").performScrollTo().assertTextContains("展开").performClick()
        compose.onNodeWithTag("book-intro-toggle").performScrollTo().assertTextContains("收起").performClick()
        compose.onNodeWithContentDescription("更多标签操作 暴力描写").performScrollTo().assertHasClickAction()
        compose.onNodeWithContentDescription("内容提醒", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("web-tags-toggle").performScrollTo().performClick()
        saveTestScreenshot("web-detail-tags.png")
        compose.onNodeWithContentDescription("更多标签操作 邮局").performScrollTo().performClick()
        compose.onNodeWithText("编辑标签翻译").assertIsDisplayed()
        compose.onNodeWithText("屏蔽标签").assertIsDisplayed()
    }

    @Test fun largeTypeLeavesEachTranslationAnEntireTrackOnNarrowScreens() {
        compose.setContent { NoveliaTheme("dark") {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                Surface(Modifier.width(280.dp).safeDrawingPadding()) {
                    WebDetailTranslations(WebDetail(jp = 10432, sakura = 10432, gpt = 112, youdao = 7))
                }
            }
        } }
        compose.onNodeWithTag("book-translation-toggle").performClick()
        val heading = compose.onNodeWithText("译文进度", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val summary = compose.onNodeWithText("原文 10432 章", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("大字号下说明应移到标题下方", summary.top >= heading.bottom)
        for(engine in listOf("Sakura", "GPT", "有道")) {
            compose.onNodeWithTag("book-translation-$engine").assertWidthIsAtLeast(200.dp)
        }
    }

    @Test fun shortOriginalAndMultipleAuthorsKeepSeparateActions() {
        var searched = ""
        var blocked = ""
        val detail = WebDetail(introductionJp = "潮風と手紙。", authors = listOf(Author("一郎"), Author("花子")))
        compose.setContent { NoveliaTheme("dark") {
            Surface(Modifier.width(320.dp).safeDrawingPadding()) {
                WebDetailIntroduction(detail, { searched = it }, { blocked = it }) {}
            }
        } }
        compose.onNodeWithText("潮風と手紙。").assertIsDisplayed()
        compose.onNodeWithTag("book-intro-toggle").assertDoesNotExist()
        compose.onNodeWithTag("book-authors").performClick()
        compose.onNodeWithText("查看 花子 的作品").performClick()
        compose.runOnIdle { assertEquals("花子", searched); assertEquals("", blocked) }
        compose.onNodeWithTag("book-authors").performClick()
        compose.onNodeWithText("屏蔽作者 一郎").performClick()
        compose.runOnIdle { assertEquals("一郎", blocked) }
    }

    @Test fun translationsAreIndependentAndUnknownDenominatorDoesNotInventProgress() {
        var detail by mutableStateOf(WebDetail(jp = 128, sakura = 128, gpt = 112, youdao = 76))
        compose.setContent { NoveliaTheme("light") { AppInteractionMode(false, true) {
            Surface(Modifier.width(320.dp).safeDrawingPadding()) { WebDetailTranslations(detail) }
        } } }
        compose.onNodeWithTag("book-translation-GPT").assertDoesNotExist()
        compose.onNodeWithTag("book-translation-toggle").assertTextContains("3 个译本").performClick()
        compose.onNodeWithTag("book-translation-toggle").assertTextContains("原文 128 章")
        compose.onNodeWithTag("book-translation-GPT").assertRangeInfoEquals(ProgressBarRangeInfo(.875f, 0f..1f))
        compose.onNodeWithTag("book-translation-toggle").performClick()
        compose.onNodeWithText("有道").assertDoesNotExist()
        compose.onNodeWithTag("book-translation-toggle").performClick()
        compose.onNodeWithText("76 章").assertIsDisplayed()
        compose.runOnIdle { detail = detail.copy(jp = 0) }
        compose.onNodeWithTag("book-translation-GPT").assertDoesNotExist()
        compose.onNodeWithText("112 章").assertIsDisplayed()
        compose.onNodeWithTag("book-translation-toggle").performClick()
        compose.runOnIdle { detail = detail.copy(sakura = 0, youdao = 0) }
        compose.onNodeWithTag("book-translation-toggle").assertTextContains("1 个译本")
        compose.runOnIdle { detail = detail.copy(gpt = 0) }
        compose.onNodeWithTag("book-translation-toggle").assertTextContains("暂无进度")
    }
}
