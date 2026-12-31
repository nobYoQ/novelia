package cc.novelia.app.ui.components

import android.animation.ValueAnimator
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.AppDropdownMenu
import cc.novelia.app.ui.components.base.AppSwitch
import cc.novelia.app.ui.theme.AppInteractionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ControlFeedbackTest {
    @get:Rule val compose = createComposeRule()

    @Test fun switchStopsAtCurrentChoiceWhenMotionIsDisabled() {
        var ink by mutableStateOf(false)
        var reduced by mutableStateOf(false)
        var checked by mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                AppInteractionMode(ink, reduced) {
                    Column {
                        AppSwitch(checked, { checked = it }, Modifier.testTag("switch"))
                        AppSwitch(checked, null, Modifier.testTag("disabled"), enabled = false)
                    }
                }
            }
        }
        val control = compose.onNodeWithTag("switch")
        // 单独检查滑块绘制，避免把系统触摸波纹的尾帧计入开关动画。
        fun toggle() = control.performSemanticsAction(SemanticsActions.OnClick) { it() }
        fun frame() = control.captureToImage().asAndroidBitmap()
        val off = frame()
        compose.mainClock.autoAdvance = false
        try {
            toggle()
            compose.mainClock.advanceTimeBy(145)
            val moving = frame()
            compose.runOnIdle { reduced = true }
            compose.mainClock.advanceTimeByFrame()
            control.assertIsOn()
            val on = frame()
            if(ValueAnimator.areAnimatorsEnabled()) {
                assertFalse(moving.sameAs(off))
                assertFalse(moving.sameAs(on))
            }
            compose.mainClock.advanceTimeBy(400)
            assertTrue(on.sameAs(frame()))
            toggle()
            compose.mainClock.advanceTimeByFrame()
            control.assertIsOff()
            assertTrue(off.sameAs(frame()))
            compose.runOnIdle { ink = true; reduced = false }
            compose.mainClock.advanceTimeByFrame()
            toggle()
            compose.mainClock.advanceTimeByFrame()
            control.assertIsOn()
            assertTrue(on.sameAs(frame()))
            compose.onNodeWithTag("disabled").assertHasNoClickAction()
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun preferenceRowOwnsSingleToggleAndCanReverseBeforeSettling() {
        var changes = 0
        var checked by mutableStateOf(false)
        compose.setContent {
            Box(Modifier.toggleable(checked, role = Role.Switch, onValueChange = {
                checked = it
                changes++
            })) { AppSwitch(checked, null) }
        }
        compose.mainClock.autoAdvance = false
        try {
            val row = compose.onNode(isToggleable())
            row.performClick()
            compose.mainClock.advanceTimeBy(90)
            row.assertIsOn().performClick()
            compose.mainClock.advanceTimeBy(450)
            row.assertIsOff()
            compose.runOnIdle { assertEquals(2, changes) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun menuReopensAtFirstRowAndSupportsScrollingDuringUpdates() {
        var open by mutableStateOf(false)
        var chosen by mutableIntStateOf(-1)
        compose.setContent {
            MaterialTheme {
                Box {
                    TextButton(onClick = { open = true }) { Text("排序") }
                    AppDropdownMenu(open, { open = false }, Modifier.width(190.dp).heightIn(max = 180.dp)) {
                        repeat(26) { index ->
                            DropdownMenuItem({ Text("选项 $index") }, {
                                chosen = index
                                open = false
                            })
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("排序").performClick()
        compose.onNodeWithText("选项 25").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(25, chosen) }
        compose.onNodeWithText("排序").performClick()
        compose.onNodeWithText("选项 0").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(0, chosen) }
    }
}
