package cc.novelia.app.ui.about

import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.ui.theme.NoveliaTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class OpenSourceLicensesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun openOneLicenseRestoreItAndReturnThroughItsCategory() {
        var exited = false
        val restoration = StateRestorationTester(compose)
        restoration.setContent { NoveliaTheme("light") { OpenSourceLicensesScreen { exited = true } } }
        fun waitForText(text: String) = compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        waitForText("第三方许可证")
        compose.onNodeWithText("第三方许可证").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("MIT"))
        compose.onNodeWithText("MIT").performClick()
        waitForText("The MIT License")
        compose.onNodeWithText("The MIT License").assertIsDisplayed()
        compose.onNodeWithText("Apache-2.0").assertDoesNotExist()
        restoration.emulateSavedInstanceStateRestore()
        waitForText("The MIT License")
        compose.onNodeWithText("The MIT License").assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("MIT").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("原生组件许可").performClick()
        compose.onNodeWithText("Jissr Bypass v0.1.1").performClick()
        waitForText("Apache License")
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.runOnIdle { assertTrue(exited) }
    }
}
