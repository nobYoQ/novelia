package cc.novelia.app.ui.settings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.NoveliaTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class RecentSettingsTest {
    @get:Rule val compose = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
    private lateinit var previous: List<SettingTarget>

    @Before fun startWithEmptyHistory() {
        runBlocking { app.initialization.await() }
        val history = RecentSettings(app)
        previous = history.items
        history.clear()
    }

    @After fun restoreHistory() {
        val history = RecentSettings(app)
        history.clear()
        previous.asReversed().forEach { history.record(it.key) }
    }

    @Test fun repeatedUsesMoveToFrontAndOnlyThreeItemsSurviveReopening() {
        val history = RecentSettings(app)
        listOf("theme", "motion", "wifi", "motion", "speed", "speed", "replace").forEach(history::record)
        assertEquals(listOf("speed", "motion", "wifi"), savedKeys())
    }

    @Test fun directChangesAndSearchResultsCreateShortcutsThatLocateWithoutChangingValues() {
        val reader = app.store.state.value.reader
        val motion = app.store.state.value.reducedMotion
        try {
            val restoration = showSettings()
            compose.onNodeWithTag("recent-settings").assertDoesNotExist()
            compose.onNodeWithText("阅读与朗读").performClick()
            compose.onNodeWithText("阅读时隐藏状态栏").performClick()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithTag("recent-setting-status").assertIsDisplayed()
            compose.onNodeWithTag("settings-query").performTextInput("动画")
            compose.onNodeWithTag("recent-settings").assertDoesNotExist()
            compose.onNodeWithTag("setting-result-motion").performClick()
            compose.onNodeWithContentDescription("返回").performClick()
            restoration.emulateSavedInstanceStateRestore()
            compose.onNodeWithTag("recent-setting-motion").assertIsDisplayed()
            assertEquals(listOf("motion", "status"), savedKeys())
            compose.onNodeWithTag("recent-setting-status").performClick()
            compose.onNodeWithText("阅读时隐藏状态栏").assertIsDisplayed()
            assertEquals(!reader.hideStatusBar, app.store.state.value.reader.hideStatusBar)
            assertEquals(motion, app.store.state.value.reducedMotion)
            assertEquals(listOf("status", "motion"), savedKeys())
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithTag("recent-setting-status").assertIsDisplayed()
            saveTestScreenshot("recent-settings.png")
            compose.onNodeWithText("清空").performClick()
            compose.onNodeWithTag("recent-settings").assertDoesNotExist()
            assertEquals(emptyList<String>(), savedKeys())
        } finally {
            app.store.update { it.copy(reader = reader, reducedMotion = motion) }
        }
    }

    @Test fun defaultReaderSliderCreatesAShortcutToTheSpecificControl() {
        val reader = app.store.state.value.reader
        try {
            app.store.update { it.copy(reader = reader.copy(nightReading = false)) }
            val restoration = showSettings()
            compose.onNodeWithText("阅读与朗读").performClick()
            compose.onNodeWithText("默认阅读偏好").performClick()
            for(size in listOf(20f, 21f)) {
                compose.onNodeWithTag("reader-font-size").performScrollTo()
                    .performSemanticsAction(SemanticsActions.SetProgress) { it(size) }
            }
            compose.waitForIdle()
            assertEquals("font-size", savedKeys().first())
            restoration.emulateSavedInstanceStateRestore()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithTag("recent-setting-font-size").performClick()
            compose.onNodeWithTag("reader-font-size").assertIsDisplayed()
        } finally {
            app.store.update { it.copy(reader = reader) }
        }
    }

    private fun savedKeys() = RecentSettings(app).items.map { it.key }

    private fun showSettings() = StateRestorationTester(compose).apply {
        setContent { NoveliaTheme("light") {
            SettingsScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() }))
        } }
    }
}
