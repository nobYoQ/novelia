package cc.novelia.app.ui.components.base

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** 页面持有草稿；编辑器持有输入法组合区、选区和撤销历史。 */
@Composable
internal fun rememberBoundInput(value: TextFieldValue, controlledSelection: Boolean, onChange: (TextFieldValue) -> Unit): BoundInput {
    val input = rememberSaveable(saver = listSaver(
        save = { it: BoundInput -> listOf(it.state.selection.start, it.state.selection.end) },
        restore = { BoundInput(value.text, if (controlledSelection) value.selection else TextRange(it[0], it[1])) },
    )) { BoundInput(value.text, value.selection) }
    val notify by rememberUpdatedState(onChange)
    LaunchedEffect(input) {
        snapshotFlow { input.snapshot() }.collect { input.publish(notify) }
    }
    // 即使调用方拒绝或裁剪了编辑，也要在收到回调后重新核对受控值。
    val revision = input.revision
    SideEffect { input.reconcile(value, controlledSelection, revision) }
    return input
}

internal class BoundInput(text: String, selection: TextRange) {
    val state = TextFieldState(text, selection.coerceIn(0, text.length))
    private var reported = snapshot()
    private var external = reported
    var revision by mutableIntStateOf(0)
        private set

    fun snapshot() = TextFieldValue(state.text.toString(), state.selection, state.composition)

    fun publish(notify: (TextFieldValue) -> Unit) {
        val actual = snapshot()
        if (actual == reported) return
        reported = actual
        revision++
        notify(actual)
    }

    fun reconcile(value: TextFieldValue, controlledSelection: Boolean, observedRevision: Int) {
        if (observedRevision != revision) return
        fun matches(other: TextFieldValue) = value.text == other.text && (!controlledSelection || value.selection == other.selection)
        val replacedExternally = !matches(external) && !matches(reported)
        external = value
        // 接受页面主动清空或替换草稿，同时保护尚未来得及通知页面的连续输入。
        if (snapshot() != reported && !replacedExternally) return
        val caret = if (controlledSelection) value.selection else state.selection.coerceIn(0, value.text.length)
        if (state.text.toString() == value.text && state.selection == caret) return
        state.edit {
            if (state.text.toString() != value.text) replace(0, length, value.text)
            selection = caret
        }
        reported = snapshot()
    }
}

private fun TextRange.coerceIn(min: Int, max: Int) = TextRange(start.coerceIn(min, max), end.coerceIn(min, max))
