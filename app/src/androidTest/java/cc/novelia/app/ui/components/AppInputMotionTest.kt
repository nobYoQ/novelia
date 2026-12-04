package cc.novelia.app.ui.components

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.AppTextField
import cc.novelia.app.ui.components.base.LocalTextInputMotion
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class AppInputMotionTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var ime: InputConnection
    private val field get() = compose.onNodeWithTag("field")

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            InterceptPlatformTextInput(interceptor = { request, _ ->
                ime = request.createInputConnection(EditorInfo())
                awaitCancellation()
            }) { MaterialTheme { content() } }
        }
        field.performClick()
        compose.waitUntil(5000) { ::ime.isInitialized }
    }

    @Test fun controlledEditorKeepsCompositionAndRespectsRejectedAndExternalEdits() {
        var value by mutableStateOf(TextFieldValue(""))
        show { AppTextField(value, { if (it.text.length <= 4) value = it }, Modifier.testTag("field")) }
        compose.runOnIdle { ime.setComposingText("shu", 1) }
        compose.runOnIdle { assertEquals(TextRange(0, 3), value.composition); ime.commitText("书", 1) }
        compose.runOnIdle { assertEquals("书", value.text); assertNull(value.composition); ime.commitText("12345", 1) }
        field.assertTextEquals("书")
        compose.runOnIdle { assertEquals("书", value.text); value = TextFieldValue("作者", TextRange(0, 1)) }
        field.performTextInput("译")
        compose.runOnIdle { assertEquals("译者", value.text) }
    }

    @Test fun passwordLayoutAndFallingGlyphsUseOnlyTheMask() {
        var value by mutableStateOf("")
        show { AppTextField(value, { value = it }, Modifier.testTag("field"), singleLine = true, obscurePassword = true,
            textStyle = TextStyle(color = Color.Red),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)) }
        compose.mainClock.autoAdvance = false
        fun inkBounds(): Rect {
            val pixels = field.captureToImage().toPixelMap()
            var left = pixels.width
            var right = -1
            var top = pixels.height
            var bottom = -1
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                val pixel = pixels[x, y]
                if (pixel.red - maxOf(pixel.green, pixel.blue) > .2f) {
                    left = minOf(left, x)
                    right = maxOf(right, x)
                    top = minOf(top, y)
                    bottom = maxOf(bottom, y)
                }
            }
            assertTrue("应绘制密码掩码", left <= right && top <= bottom)
            return Rect(left.toFloat(), top.toFloat(), right + 1f, bottom + 1f)
        }
        fun fallingAfter(text: String): Rect {
            compose.runOnIdle { ime.commitText(text, 1) }
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(260)
            field.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { get ->
                val results = mutableListOf<TextLayoutResult>()
                assertTrue(get(results))
                assertEquals("••", results.single().layoutInput.text.text)
            }
            val initial = inkBounds()
            compose.runOnIdle { ime.deleteSurroundingText(text.length, 0) }
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(96)
            val falling = inkBounds()
            assertTrue("掩码应向下移动", falling.center.y > initial.center.y + 1f)
            assertEquals(initial.width, falling.width, 2f)
            assertEquals(initial.height, falling.height, 2f)
            return falling
        }
        val wide = fallingAfter("山🦊")
        compose.mainClock.advanceTimeBy(240)
        val narrow = fallingAfter("il")
        assertEquals(wide.left, narrow.left, 1f)
        assertEquals(wide.width, narrow.width, 1f)
        assertEquals(wide.height, narrow.height, 2f)
    }

    @Test fun multilineCaretSlidesBetweenRowsAndTheGlobalSwitchSnapsIt() {
        var enabled by mutableStateOf(true)
        var value by mutableStateOf("")
        show { CompositionLocalProvider(LocalTextInputMotion provides enabled) {
            AppTextField(value, { value = it }, Modifier.width(200.dp).testTag("field"), minLines = 3,
                colors = TextFieldDefaults.colors(cursorColor = Color.Red, focusedIndicatorColor = Color.Transparent))
        } }
        compose.mainClock.autoAdvance = false
        fun caretY(): Float {
            val pixels = field.captureToImage().toPixelMap()
            val rows = (0 until pixels.height).filter { y -> (0 until pixels.width).any { x ->
                val p = pixels[x, y]
                p.red > .9f && p.green < .15f && p.blue < .15f
            } }
            assertTrue(rows.isNotEmpty())
            return rows.average().toFloat()
        }
        compose.runOnIdle { ime.commitText("山", 1) }
        compose.mainClock.advanceTimeBy(160)
        val first = caretY()
        compose.runOnIdle { ime.commitText("\n川", 1) }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(32)
        val middle = caretY()
        compose.runOnIdle { enabled = false }
        compose.mainClock.advanceTimeByFrame()
        val end = caretY()
        assertTrue("跨行光标：$first → $middle → $end", first < middle && middle < end)
        compose.runOnIdle { assertEquals("山\n川", value) }
    }
}
