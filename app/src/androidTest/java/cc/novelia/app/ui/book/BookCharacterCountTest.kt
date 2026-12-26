package cc.novelia.app.ui.book

import android.view.KeyEvent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.ui.theme.AppInteractionMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BookCharacterCountTest {
    @get:Rule val compose = createComposeRule()

    @Test fun visibleBubbleFollowsThePrimaryColorWhenTheThemeChanges() {
        var primary by mutableStateOf(Color(0xFF37448D))
        compose.setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = primary)) {
                AppInteractionMode(false, true) { BookCharacterCount(123_456) }
            }
        }
        compose.onNodeWithTag("book-character-count").performClick()
        val bubble = compose.onNodeWithTag("exact-character-count")
        fun checkBackground() {
            val pixels = bubble.captureToImage().toPixelMap()
            assertEquals(primary, pixels[pixels.width / 2, pixels.height / 10])
        }
        checkBackground()
        compose.runOnIdle { primary = Color(0xFF087865) }
        checkBackground()
    }

    @Test fun approximateCountOpensExactCountAndCanBeDismissed() {
        compose.setContent { MaterialTheme { BookCharacterCount(123_456) } }
        compose.onNodeWithTag("book-character-count").assertTextEquals("12.3 万字").performClick()
        compose.onNodeWithTag("exact-character-count").assertTextEquals("123,456 字").assert(hasAnyAncestor(isPopup()))
        compose.onAllNodes(isDialog()).assertCountEquals(0)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        compose.onNodeWithTag("exact-character-count").assertDoesNotExist()
        compose.onNodeWithTag("book-character-count").assertTextEquals("12.3 万字")
    }

    @Test fun unknownCountIsNotClickableAndUpdatedBookDoesNotKeepTheOldBubble() {
        var count by mutableStateOf<Long?>(null)
        compose.setContent { MaterialTheme { BookCharacterCount(count) } }
        compose.onNodeWithTag("book-character-count").assertTextEquals("字数未知").assertHasNoClickAction()
        compose.runOnIdle { count = 123_456 }
        compose.onNodeWithTag("book-character-count").performClick()
        compose.runOnIdle { count = 500_000 }
        compose.onNodeWithTag("exact-character-count").assertDoesNotExist()
        compose.onNodeWithTag("book-character-count").assertTextEquals("50 万字").performClick()
        compose.onNodeWithTag("exact-character-count").assertTextEquals("500,000 字")
    }
}
