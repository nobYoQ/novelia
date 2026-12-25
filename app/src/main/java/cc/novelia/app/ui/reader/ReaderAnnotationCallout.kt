package cc.novelia.app.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BasicTooltipBox
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberBasicTooltipState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FormatUnderlined
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.Note
import cc.novelia.app.data.model.NoteColor
import cc.novelia.app.ui.components.base.AppDropdownMenu
import cc.novelia.app.ui.components.base.AppHintSurface
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.AppTextField
import cc.novelia.app.ui.components.base.appVerticalScroll
import cc.novelia.app.ui.notes.NoteColorMenu
import kotlin.math.abs
import kotlin.math.roundToInt

private val ActionSize = 48.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun ReaderAnnotationCallout(selection: BodySpan, fragments: List<SelectionFragment>, note: Note?, color: NoteColor,
    onColor: (NoteColor) -> Unit, onUnderline: () -> Unit, onSaveText: (String) -> Unit,
    onDelete: () -> Unit, onCompare: () -> Unit, onLookup: (String) -> Unit, onClose: () -> Unit,
    onGlossary: () -> Unit, onReferences: () -> Unit, modifier: Modifier = Modifier) {
    var draft by rememberSaveable(selection.first.paragraph.index, selection.first.start, selection.last.paragraph.index, selection.last.end) { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    fun finishEditing() { draft = null; keyboard?.hide() }
    BackHandler(draft != null) { finishEditing() }
    Box(modifier) {
        // 编辑期间点卡片外只收起键盘，草稿始终由保存或取消结束。
        if (draft != null) Spacer(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { keyboard?.hide() } })
        var origin by remember { mutableStateOf(Offset.Zero) }
        Layout(modifier = Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }, content = {
            Surface(Modifier.widthIn(max = 344.dp).testTag("reader-annotation-callout"),
                shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = if (cc.novelia.app.ui.theme.LocalEInkMode.current) 0.dp else 3.dp) {
                Column(Modifier.appVerticalScroll(rememberScrollState()).padding(horizontal = 2.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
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
                                .appVerticalScroll(rememberScrollState()).clickable(onClickLabel = "编辑批注") { draft = note.text }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodyMedium)
                            HorizontalDivider()
                        }
                        val length = selection.length
                        val lookupText = remember(selection) {
                            if (length <= READER_LOOKUP_LIMIT) selection.quote else ""
                        }
                        BoxWithConstraints {
                            // 按每个按钮取整后的像素宽度判断，避免临界宽度下排成 6 + 1。
                            val rowWidth = with(LocalDensity.current) { ActionSize.roundToPx() * 7 }
                            FlowRow(maxItemsInEachRow = if (constraints.maxWidth >= rowWidth) 7 else 4,
                                horizontalArrangement = Arrangement.Center) {
                                CalloutHint("划线颜色，${color.label}") {
                                    NoteColorMenu(color, { it?.let(onColor) })
                                }
                                if (note == null) {
                                    CalloutIcon("划线", Icons.Outlined.FormatUnderlined, onUnderline, length <= 100_000)
                                } else {
                                    CalloutIcon(if (note.text.isBlank()) "删除划线" else "删除批注", Icons.Outlined.DeleteOutline, onDelete)
                                }
                                CalloutIcon(if (note?.text.isNullOrBlank()) "写批注" else "编辑批注",
                                    Icons.Outlined.EditNote, { draft = note?.text.orEmpty() }, length <= 100_000)
                                CalloutIcon("对照", Icons.AutoMirrored.Outlined.CompareArrows, onCompare)
                                CalloutIcon(readerLookupLabel(length), Icons.AutoMirrored.Outlined.MenuBook,
                                    { onLookup(lookupText) }, enabled = lookupText.isNotBlank())
                                if (selection.pieces.size == 1) {
                                    BookToolsMenu(onReferences, onGlossary)
                                } else {
                                    CalloutIcon("角色与术语速查", Icons.Outlined.Badge, onReferences)
                                }
                                CalloutIcon("取消选文", Icons.Outlined.Close, onClose)
                            }
                        }
                    }
                }
            }
        }) { items, constraints ->
            val viewport = Rect(origin, Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()))
            val handles = fragments.flatMap { it.handles }
            val spaces = handleFreeAreas(viewport, handles)
            val space = spaces.maxWithOrNull(compareBy<Rect>(
                { it.height >= 48.dp.toPx() && it.width >= minOf(viewport.width, 96.dp.toPx()) },
                { minOf(it.width, 360.dp.toPx()) }, { it.height },
            ))
            val card = items.single().measure(constraints.copy(minWidth = 0, minHeight = 0,
                maxWidth = space?.width?.toInt() ?: 0, maxHeight = space?.height?.toInt() ?: 0))
            layout(constraints.maxWidth, constraints.maxHeight) {
                if (space == null) return@layout
                val selection = (fragments.map { it.bounds } + handles).reduce { a, b ->
                    Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
                }.inflate(8.dp.toPx())
                val bounds = placeCallout(spaces, selection, Size(card.width.toFloat(), card.height.toFloat()))
                card.place((bounds.left - origin.x).roundToInt(), (bounds.top - origin.y).roundToInt())
            }
        }
    }
}

@Composable private fun BookToolsMenu(onReferences: () -> Unit, onGlossary: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        CalloutIcon("书内工具", Icons.Outlined.MoreHoriz, { open = true })
        AppDropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text("角色与术语速查") }, leadingIcon = { Icon(Icons.Outlined.Badge, null) },
                onClick = { open = false; onReferences() })
            DropdownMenuItem(text = { Text("加入本地术语表") }, leadingIcon = { Icon(Icons.Outlined.LibraryAdd, null) },
                onClick = { open = false; onGlossary() })
        }
    }
}

@Composable private fun CalloutIcon(label: String, icon: ImageVector, onClick: () -> Unit, enabled: Boolean = true) {
    CalloutHint(label) {
        AppIconButton(onClick, Modifier.size(ActionSize), enabled = enabled) { Icon(icon, label) }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable private fun CalloutHint(label: String, content: @Composable () -> Unit) {
    BasicTooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = {
            AppHintSurface(shape = MaterialTheme.shapes.small) {
                Text(label, Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
            }
        },
        state = rememberBasicTooltipState(), focusable = false, content = content,
    )
}

// 各候选区域都避开两个手柄的触摸范围。跨屏选文仍可利用两端之间的空间。
private fun handleFreeAreas(viewport: Rect, handles: List<Rect>): List<Rect> {
    var areas = listOf(viewport)
    for (handle in handles) {
        areas = areas.flatMap { area ->
            val cut = area.intersect(handle.inflate(1f))
            if (cut.isEmpty) listOf(area) else listOf(
                area.copy(bottom = cut.top), area.copy(top = cut.bottom),
                area.copy(right = cut.left), area.copy(left = cut.right),
            ).filterNot { it.isEmpty }
        }
    }
    return areas
}

internal fun placeCallout(areas: List<Rect>, selection: Rect, size: Size): Rect {
    val center = selection.center
    val candidates = areas.filter { it.width >= size.width && it.height >= size.height }.flatMap { area ->
        val x = (center.x - size.width / 2).coerceIn(area.left, (area.right - size.width).coerceAtLeast(area.left))
        listOf(selection.top - size.height, selection.bottom).map { target ->
            val y = target.coerceIn(area.top, (area.bottom - size.height).coerceAtLeast(area.top))
            Rect(Offset(x, y), size)
        }
    }
    return candidates.minWith(compareBy(
        { val overlap = it.intersect(selection); if (overlap.isEmpty) 0f else overlap.width * overlap.height },
        { abs(it.center.y - center.y) + abs(it.center.x - center.x) },
    ))
}
