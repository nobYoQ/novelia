package cc.novelia.app.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cc.novelia.app.data.auth.AuthTarget
import cc.novelia.app.data.auth.SessionSlot
import cc.novelia.app.data.network.BookSource
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LoginProtectionPreferenceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun disablingRequiresConsentAndUnreadableSessionsNeedSeparateConfirmation() {
        var enabled by mutableStateOf(true)
        var changes = 0
        val damaged = setOf(SessionSlot(AuthTarget.FORUM, BookSource.ORIGINAL))
        compose.setContent {
            AppInteractionMode(false, false) { NoveliaTheme("light") {
                LoginProtectionPreference(enabled) { protect, discard ->
                    changes++
                    if (protect || discard == damaged) enabled = protect
                    if (protect) emptySet() else damaged
                }
            } }
        }
        val toggle = compose.onNodeWithText("使用 Android Keystore 保护登录凭据")
        toggle.assertIsOn().performClick()
        compose.onNodeWithText("明文", substring = true).assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        toggle.assertIsOn()
        compose.runOnIdle { assertEquals(0, changes) }
        toggle.performClick()
        compose.onNodeWithText("关闭保护").performClick()
        compose.onNodeWithText("原站论坛", substring = true).assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        toggle.assertIsOn().performClick()
        compose.onNodeWithText("关闭保护").performClick()
        compose.onNodeWithText("清除并关闭保护").performClick()
        toggle.assertIsOff().performClick()
        toggle.assertIsOn()
        compose.runOnIdle { assertEquals(4, changes) }
    }
}
