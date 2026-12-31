package cc.novelia.app.ui.theme

import android.animation.ValueAnimator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import cc.novelia.app.data.model.MONOCHROME_APP_THEME
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AppThemeMotionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun eInkAppliesFinalPaletteOnTheFirstFrame() = checkSwitch(eInk = true)

    @Test fun reducedMotionAppliesFinalPaletteOnTheFirstFrame() = checkSwitch(reduced = true)

    @Test fun liveSwitchKeepsContentAndCanBeInterrupted() = checkSwitch()

    private fun checkSwitch(eInk: Boolean = false, reduced: Boolean = false) {
        var theme by mutableStateOf("light")
        var disable by mutableStateOf(reduced)
        lateinit var visible: ColorScheme
        lateinit var contentId: Any
        compose.setContent {
            NoveliaTheme(theme, eInk = eInk, reducedMotion = disable) {
                val id = remember { Any() }
                val colors = MaterialTheme.colorScheme
                SideEffect { visible = colors; contentId = id }
            }
        }
        compose.waitForIdle()
        val original = contentId
        val light = baseAppColors(false, false)
        val dark = baseAppColors(true, false)
        assertEquals(light.surface, visible.surface)
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { theme = "dark" }
            compose.mainClock.advanceTimeByFrame()
            val static = eInk || reduced || !ValueAnimator.areAnimatorsEnabled()
            if(static) compose.runOnIdle { assertEquals(dark.surface, visible.surface) }
            compose.mainClock.advanceTimeBy(96)
            compose.runOnIdle {
                if(static) assertEquals(dark.surface, visible.surface)
                else {
                    assertNotEquals(light.surface, visible.surface)
                    assertNotEquals(dark.surface, visible.surface)
                }
                theme = MONOCHROME_APP_THEME
            }
            compose.mainClock.advanceTimeBy(580)
            compose.runOnIdle {
                assertSame(MonochromeColors, visible)
                assertSame(original, contentId)
                theme = "light"
            }
            compose.mainClock.advanceTimeBy(64)
            compose.runOnIdle { disable = true }
            compose.mainClock.advanceTimeByFrame()
            compose.runOnIdle {
                assertEquals(light.surface, visible.surface)
                assertSame(original, contentId)
            }
        } finally { compose.mainClock.autoAdvance = true }
    }
}
