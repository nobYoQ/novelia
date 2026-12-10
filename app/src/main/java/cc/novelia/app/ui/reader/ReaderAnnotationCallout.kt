@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.Note
import cc.novelia.app.data.model.NoteColor
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.AppTextField
import cc.novelia.app.ui.notes.NoteColorMenu
import kotlin.math.roundToInt

@Composable internal fun SpanExtensionButtons(previous: Boolean, next: Boolean, extend: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.Center) {
        AppTextButton({ extend(-1) }, enabled = previous) { Text("延伸到上一段") }
        AppTextButton({ extend(1) }, enabled = next) { Text("延伸到下一段") }
    }
}

@Composable internal fun ReaderAnnotationCallout(selection: BodySpan, anchor: Rect, note: Note?, color: NoteColor,
    onColor: (NoteColor) -> Unit, onUnderline: () -> Unit, onSaveText: (String) -> Unit,
    onDelete: () -> Unit, onCompare: () -> Unit, onClose: () -> Unit, onExtend: (Int) -> Unit,
    previous: Boolean, next: Boolean, modifier: Modifier = Modifier) {
    var draft by rememberSaveable(selection.first.paragraph.index, selection.first.start, selection.last.paragraph.index, selection.last.end) { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    fun finishEditing() { draft = null; keyboard?.hide() }
    BackHandler(draft != null) { finishEditing() }
    Box(modifier) {
        // 编辑期间点卡片外只收起键盘，草稿始终由保存或取消结束。
        if (draft != null) Spacer(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { keyboard?.hide() } })
        var origin by remember { mutableStateOf(Offset.Zero) }
        Layout(modifier = Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }, content = {
            Surface(Modifier.widthIn(max = 360.dp).testTag("reader-annotation-callout"),
                shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shadowElevation = 3.dp) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (draft != null) {
                        val focus = remember { FocusRequester() }
                        AppTextField(draft.orEmpty(), { draft = it }, Modifier.width(292.dp).focusRequester(focus),
                            label = { Text("笔记内容") }, minLines = 2, maxLines = 4)
                        LaunchedEffect(Unit) { focus.requestFocus(); keyboard?.show() }
                        Row(Modifier.align(Alignment.End)) {
                            AppTextButton(::finishEditing) { Text("取消") }
                            AppTextButton({ onSaveText(draft.orEmpty().trim()); finishEditing() }) { Text("保存笔记") }
                        }
                    } else {
                        if ((note?.segments?.size ?: 0) > selection.pieces.size)
                            Text("部分原文已变更", style = MaterialTheme.typography.labelMedium)
                        else if (selection.pieces.size > 1) Text("已选 ${selection.pieces.size} 段", style = MaterialTheme.typography.labelMedium)
                        if (note != null && note.text.isNotBlank()) {
                            Text(note.text, Modifier.widthIn(max = 320.dp).heightIn(max = 120.dp)
                                .verticalScroll(rememberScrollState()).clickable(onClickLabel = "编辑批注") { draft = note.text }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodyMedium)
                            HorizontalDivider(Modifier.width(248.dp))
                        }
                        FlowRow(horizontalArrangement = Arrangement.Center) {
                            NoteColorMenu(color, { it?.let(onColor) })
                            if (note == null) AppTextButton(onUnderline, enabled = selection.length <= 100_000) { Text("划线") }
                            else AppTextButton(onDelete) { Text("删除") }
                            AppTextButton({ draft = note?.text.orEmpty() }, enabled = selection.length <= 100_000) {
                                Text(if (note?.text.isNullOrBlank()) "写批注" else "编辑")
                            }
                            AppTextButton(onCompare) { Text("对照") }
                            AppIconButton(onClose) { Icon(Icons.Outlined.Close, "取消选文") }
                        }
                        if (note == null && (previous || next)) SpanExtensionButtons(previous, next, onExtend)
                    }
                }
            }
        }) { items, constraints ->
            val card = items.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val gap = 12.dp.roundToPx()
                val above = (anchor.top - origin.y).roundToInt() - gap - card.height
                val below = (anchor.bottom - origin.y).roundToInt() + gap
                val maxY = (constraints.maxHeight - card.height).coerceAtLeast(0)
                val y = when {
                    above >= 0 -> above
                    below <= maxY -> below
                    anchor.center.y - origin.y >= constraints.maxHeight / 2 -> 0
                    else -> maxY
                }
                val x = (anchor.center.x - origin.x - card.width / 2).roundToInt()
                card.place(x.coerceIn(0, constraints.maxWidth - card.width), y.coerceIn(0, maxY))
            }
        }
    }
}
