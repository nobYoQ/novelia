package cc.novelia.app.ui.feedback

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.ThemePreset
import cc.novelia.app.ui.theme.NoveliaTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SnackbarThemeTest {
    @get:Rule val compose = createComposeRule()

    private fun panel() = compose.onNodeWithTag("app-snackbar", useUnmergedTree = true)
    private fun panelColor(): Color {
        val pixels = panel().captureToImage().toPixelMap()
        return pixels[pixels.width / 2, pixels.height / 8]
    }

    @Test fun activeActionUsesTheCurrentPanelPaletteWithoutLosingItsCallback() {
        var theme by mutableStateOf("light")
        var preset by mutableStateOf<ThemePreset?>(null)
        var amoled by mutableStateOf(false)
        var expected = Color.Unspecified
        val state = SnackbarHostState()
        var result: SnackbarResult? = null
        compose.setContent {
            NoveliaTheme(theme, amoledBlack = amoled, preset = preset, reducedMotion = true) {
                val colors = MaterialTheme.colorScheme
                SideEffect { expected = colors.surfaceContainerHigh }
                Box(Modifier.fillMaxWidth().testTag("preview").background(colors.background).padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center) { StickerSnackbarHost(state) }
                LaunchedEffect(Unit) {
                    result = state.showSnackbar("笔记已删除", "撤销", true, SnackbarDuration.Indefinite)
                }
            }
        }
        fun checkTheme(name: String) {
            compose.onNodeWithText("笔记已删除").assertIsDisplayed()
            assertEquals(name, expected, panelColor())
            val folder = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("screenshots")
            File(folder, "snackbar-$name.png").outputStream().use { stream ->
                compose.onNodeWithTag("preview").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
        }
        checkTheme("light")
        compose.runOnIdle { theme = "dark" }
        checkTheme("dark")
        compose.runOnIdle { amoled = true }
        checkTheme("amoled")
        compose.runOnIdle {
            theme = "light"
            preset = ThemePreset("warm", "暖纸", accent = 0x934623, lightBackground = 0xFFF4E5)
        }
        checkTheme("custom")
        compose.runOnIdle { theme = "monochrome" }
        checkTheme("monochrome")
        compose.onNodeWithText("撤销").performClick()
        compose.runOnIdle { assertEquals(SnackbarResult.ActionPerformed, result) }
    }

    @Test fun shortReaderMessagesStayCompactAndFollowTheBookAtNight() {
        val state = SnackbarHostState()
        var settings by mutableStateOf(ReaderSettings(theme = "paper"))
        compose.setContent {
            NoveliaTheme("light", reducedMotion = true) {
                ReaderSnackbarHost(state, settings)
                LaunchedEffect(Unit) { state.showSnackbar("选文已复制", duration = SnackbarDuration.Indefinite) }
            }
        }
        compose.onNodeWithText("选文已复制").assertIsDisplayed()
        val bounds = panel().getUnclippedBoundsInRoot()
        assertTrue(bounds.right - bounds.left <= 240.dp)
        val paper = panelColor()
        assertTrue(paper.red > paper.blue)
        compose.runOnIdle { settings = settings.copy(nightReading = true) }
        assertTrue(panelColor().luminance() < .2f)
        compose.runOnIdle { settings = ReaderSettings(theme = "monochrome", eInkMode = true) }
        assertEquals(Color.White, panelColor())
    }

    @Test fun narrowLargeTextKeepsTheStickerMessageAndBothActionsAccessible() {
        val state = SnackbarHostState()
        var result: SnackbarResult? = null
        compose.setContent {
            NoveliaTheme("dark", eInk = true) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.65f)) {
                    Box(Modifier.width(290.dp)) { StickerSnackbarHost(state) }
                }
                LaunchedEffect(Unit) {
                    result = state.showSnackbar(StickerSnackbarVisuals("第 1 卷下载完成", Sticker.Celebrate,
                        "查看下载", duration = SnackbarDuration.Indefinite, downloadComplete = true))
                }
            }
        }
        val message = compose.onNodeWithText("第 1 卷下载完成").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val action = compose.onNodeWithText("查看下载").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(action.top >= message.bottom)
        compose.onNodeWithContentDescription("关闭提示").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(SnackbarResult.Dismissed, result) }
    }
}
