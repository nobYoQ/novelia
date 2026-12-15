package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ReaderTranslationRefreshTest {
    @get:Rule val compose = createComposeRule()
    private val original = Chapter(paragraphs = listOf("原文"), sakuraParagraphs = listOf("旧译文"))
    private val updated = original.copy(sakuraParagraphs = listOf("新译文"))

    @Test fun preferenceStartsOnAndCanBeToggledInBothDirections() {
        var settings by mutableStateOf(ReaderSettings())
        compose.setContent { AppInteractionMode(false, true) { NoveliaTheme("light") {
            Surface(Modifier.systemBarsPadding()) { ReaderPreferences(settings) { settings = it } }
        } } }
        val toggle = compose.onNodeWithText("自动刷新译文")
        toggle.performScrollTo().assertIsDisplayed().assertIsOn()
        saveTestScreenshot("translation-preference.png")
        toggle.performClick().assertIsOff()
        compose.runOnIdle { assertFalse(settings.autoRefreshTranslations) }
        toggle.performClick().assertIsOn()
        compose.runOnIdle { assertTrue(settings.autoRefreshTranslations) }
    }

    @Test fun staleCacheWaitsForReaderThenUpdatesInPlaceOnlyOnce() {
        val section = ScrollChapter("first", original, true)
        var automatic by mutableStateOf(false)
        var ready by mutableStateOf(false)
        var prompt = false
        val calls = AtomicInteger()
        val changed = AtomicInteger()
        val response = CompletableDeferred<Chapter>()
        compose.setContent {
            PrepareScrollChapter(section, ReaderSettings())
            val show = translationRefreshPrompt(section, 20, automatic, ready, { 10 },
                { calls.incrementAndGet(); response.await() }, { changed.incrementAndGet() })
            SideEffect { prompt = show }
        }
        compose.waitUntil(5_000) { section.paragraphs != null && section.fetchedAt != null }
        compose.runOnIdle { assertTrue(prompt); automatic = true }
        compose.runOnIdle { assertFalse(prompt); assertEquals(0, calls.get()); ready = true }
        compose.waitUntil(5_000) { calls.get() == 1 }
        compose.runOnIdle { ready = false }
        compose.runOnIdle { response.complete(updated) }
        compose.runOnIdle { assertEquals(original, section.chapter); ready = true }
        compose.waitUntil(5_000) { section.chapter == updated }
        compose.runOnIdle {
            assertEquals("新译文", section.paragraphs!!.single().parts.first().text)
            assertEquals(1, changed.get())
            assertFalse(prompt)
            automatic = false
        }
        compose.runOnIdle { assertFalse(prompt); automatic = true }
        compose.runOnIdle { assertEquals(1, calls.get()) }
    }

    @Test fun failureKeepsOldTextAndManualPromptUntilANewerUpdate() {
        val section = ScrollChapter("first", original, true)
        var update by mutableLongStateOf(10)
        val calls = AtomicInteger()
        var prompt = false
        compose.setContent {
            val show = translationRefreshPrompt(section, update, true, true, { 10 }, {
                if(calls.incrementAndGet() == 1) error("模拟请求失败")
                updated
            }, {})
            SideEffect { prompt = show }
        }
        compose.runOnIdle { assertFalse(prompt); assertEquals(0, calls.get()); update = 20 }
        compose.runOnIdle {
            assertTrue(prompt)
            assertEquals(original, section.source)
            assertEquals(1, calls.get())
            update = 30
        }
        compose.runOnIdle { assertFalse(prompt); assertEquals(updated, section.source); assertEquals(2, calls.get()) }
    }

    @Test fun disablingCancelsRefreshAndReEnablingRetriesTheSameUpdateAfterFailure() {
        val section = ScrollChapter("first", original, true)
        var automatic by mutableStateOf(true)
        val calls = AtomicInteger()
        val response = CompletableDeferred<Chapter>()
        var prompt = false
        compose.setContent {
            val show = translationRefreshPrompt(section, 20, automatic, true, { 10 }, {
                when(calls.incrementAndGet()) {
                    1 -> response.await()
                    2 -> error("模拟请求失败")
                    else -> updated
                }
            }, {})
            SideEffect { prompt = show }
        }
        compose.waitUntil(5_000) { calls.get() == 1 }
        compose.runOnIdle { automatic = false }
        compose.runOnIdle { assertTrue(prompt); response.complete(updated) }
        compose.runOnIdle { assertEquals(original, section.source); automatic = true }
        compose.runOnIdle { assertTrue(prompt); assertEquals(2, calls.get()); automatic = false }
        compose.runOnIdle { assertTrue(prompt); automatic = true }
        compose.runOnIdle { assertFalse(prompt); assertEquals(3, calls.get()); assertEquals(updated, section.source) }
    }

    @Test fun switchingChapterCancelsLateResultAndSkipsFreshContent() {
        val first = ScrollChapter("first", original, true)
        val second = ScrollChapter("second", original, false)
        var current by mutableStateOf(first)
        val started = CompletableDeferred<Unit>()
        val response = CompletableDeferred<Chapter>()
        val cancelled = CompletableDeferred<Unit>()
        compose.setContent {
            translationRefreshPrompt(current, 20, true, true, { 10 }, {
                started.complete(Unit)
                try { response.await() } finally { cancelled.complete(Unit) }
            }, { fail("切章后不应更新正文") })
        }
        compose.waitUntil(5_000) { started.isCompleted }
        compose.runOnIdle { current = second }
        compose.waitUntil(5_000) { cancelled.isCompleted }
        response.complete(updated)
        compose.runOnIdle {
            assertEquals(original, first.source)
            assertEquals(original, second.source)
        }
    }
}
