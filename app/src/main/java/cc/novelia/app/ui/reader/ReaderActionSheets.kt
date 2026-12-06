@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.MAX_READER_REPLACEMENT_LENGTH
import cc.novelia.app.data.model.Note
import cc.novelia.app.data.model.NoteSelection
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.appControlShape

@Composable internal fun ReaderParagraphSheet(
    paragraph: ReadingParagraph, versions: ReadingParagraph?, notes: List<Note>, onDismiss: () -> Unit,
    onCopy: (String) -> Unit, onShare: (String) -> Unit, onLookup: (String) -> Unit,
    onBookmark: () -> Unit, onAnnotate: (String, NoteSelection, Boolean) -> Unit,
    onEditNote: (Note) -> Unit, onDeleteNote: (Note) -> Unit,
    onNotes: () -> Unit,
    onSpeak: ((String, NoteSelection) -> Unit)? = null,
    onReplace: ((String) -> Unit)? = null,
    onShareCard: ((String) -> Unit)? = null,
    onShareMultiple: ((ParagraphShareStart) -> Unit)? = null,
    onShareNoteCard: ((Note) -> Unit)? = null,
) {
    val content = versions ?: paragraph
    var selectedPart by remember(content) { mutableIntStateOf(content.parts.indexOfFirst {
        annotationSource(it) == paragraph.parts.firstOrNull()?.let(::annotationSource)
    }.coerceAtLeast(0)) }
    val part = content.parts.getOrNull(selectedPart)
    val partText = part?.text.orEmpty()
    var value by remember(content.index, selectedPart, partText) { mutableStateOf(TextFieldValue(partText)) }
    var showRecords by remember(paragraph.index) { mutableStateOf(false) }
    ResizableReaderSheet(onDismissRequest = onDismiss) { expanded, setExpanded ->
        val scrollState = rememberContentScrollState()
        val focus = LocalFocusManager.current
        Column(Modifier.fillMaxSize().testTag("reader-paragraph-sheet").onParagraphBackgroundTap {
            if (!value.selection.collapsed) {
                focus.clearFocus()
                value = value.copy(selection = TextRange(value.selection.end))
            }
        }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PrimaryTabRow(selectedTabIndex = if (showRecords) 1 else 0, modifier = Modifier.weight(1f)) {
                    Tab(!showRecords, { showRecords = false }, text = { Text("选文与对照") })
                    Tab(showRecords, { showRecords = true }, text = { Text("本段记录") })
                }
                AppIconButton({ setExpanded(!expanded) }) { ReaderSheetExpandIcon(expanded) }
                AppIconButton(onDismiss) { Icon(Icons.Outlined.Close, "继续阅读") }
            }
            if (showRecords) {
                ParagraphRecords(notes, onBookmark, onNotes, onEditNote, onDeleteNote, onShareNoteCard)
                return@Column
            }
            if (versions == null || part == null) {
                Text(if (versions == null) "正在整理本段原文与译文…" else "本段没有可选文字", Modifier.padding(16.dp))
                return@Column
            }
            val start = value.selection.min
            val end = value.selection.max
            val selection = selectionFor(content, selectedPart, start, end)
            val quote = partText.substring(start, end)
            val excerpt = if (selection == null) partText else quote
            val canAnnotate = selection != null && quote.length <= 100_000
            val notesByRange = remember(content, selectedPart, notes) {
                buildMap {
                    notes.forEach { note ->
                        val match = noteMatch(note.copy(paragraph = content.index), content, content.index)
                        if (match != null && match.part == selectedPart) putIfAbsent(TextRange(match.start, match.end), note)
                    }
                }
            }
            val selectedNote = notesByRange[TextRange(start, end)]
            val hasNoteText = !selectedNote?.text.isNullOrBlank()
            AppScrollColumn(Modifier.fillMaxWidth().weight(1f), state = scrollState,
                contentModifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    content.parts.forEachIndexed { index, version ->
                        val occurrence = content.parts.take(index).count { annotationSource(it) == annotationSource(version) }
                        FilterChip(selectedPart == index, { selectedPart = index },
                            label = { Text(annotationLabel(version, occurrence)) },
                            modifier = Modifier.testTag("reader-version-$index").heightIn(min = 48.dp),
                            shape = appControlShape(DefaultShapes.small))
                    }
                }
                key(selectedPart, partText) {
                    AppTextField(value, { value = value.copy(selection = it.selection) }, readOnly = true,
                        minLines = 2, maxLines = if (expanded) 9 else 4, textStyle = MaterialTheme.typography.bodyLarge,
                        textOverlay = selectionUnderlines(notesByRange.keys, MaterialTheme.colorScheme.primary),
                        tapSelectionRanges = notesByRange.keys,
                        modifier = Modifier.fillMaxWidth().testTag("reader-selection-text"))
                }
                Text(if (selection == null) "长按并拖动选取文字" else "已选择 ${quote.codePointCount(0, quote.length)} 字",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("reader-selection-count"))
                ParagraphToolGroup("选文工具") {
                    ParagraphTool("复制选文", Icons.Outlined.ContentCopy, { onCopy(quote) }, selection != null)
                    ParagraphTool("查词 / 翻译", Icons.Outlined.Translate, { onLookup(quote) }, selection != null && quote.length <= 2000)
                    if (onSpeak != null) ParagraphTool("朗读选文", Icons.AutoMirrored.Outlined.VolumeUp,
                        { selection?.let { onSpeak(quote, it) } }, canAnnotate)
                    if (onReplace != null) ParagraphTool("替换选文", Icons.Outlined.FindReplace,
                        { onReplace(quote) }, selection != null && quote.length <= MAX_READER_REPLACEMENT_LENGTH)
                }
                if (quote.length > 2000) Text("查词请选取不超过 2000 字的文字。", style = MaterialTheme.typography.bodySmall)
                ParagraphToolGroup("分享") {
                    ParagraphTool("分享选文", Icons.Outlined.Share, { onShare(quote) }, selection != null)
                    if (onShareCard != null) ParagraphTool("生成段落卡", Icons.Outlined.Image,
                        { onShareCard(excerpt) }, excerpt.isNotBlank())
                    if (onShareMultiple != null) ParagraphTool("选择多段", Icons.Outlined.Layers, {
                        val source = annotationSource(part)
                        val occurrence = content.parts.take(selectedPart).count { annotationSource(it) == source }
                        onShareMultiple(ParagraphShareStart(content.index, excerpt, source, occurrence))
                    }, excerpt.isNotBlank())
                }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppTextButton({ value = value.copy(selection = TextRange(0, partText.length)) },
                    enabled = partText.isNotEmpty()) { ToolLabel("全选", Icons.Outlined.SelectAll) }
                if (selectedNote == null) {
                    AppFilledTonalButton({ selection?.let { onAnnotate(quote, it, false) } },
                        Modifier.weight(1f), enabled = canAnnotate, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        ToolLabel("划线", Icons.Outlined.FormatUnderlined)
                    }
                } else {
                    AppOutlinedButton({ onDeleteNote(selectedNote) }, Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                        ToolLabel(if (hasNoteText) "删除笔记" else "取消划线", Icons.Outlined.DeleteOutline)
                    }
                }
                AppFilledTonalButton({
                    if (selectedNote != null) onEditNote(selectedNote) else selection?.let { onAnnotate(quote, it, true) }
                }, Modifier.weight(1f), enabled = selectedNote != null || canAnnotate, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    ToolLabel(if (hasNoteText) "编辑笔记" else "写批注", Icons.Outlined.EditNote)
                }
            }
        }
    }
}

@Composable private fun ParagraphToolGroup(title: String, content: @Composable FlowRowScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable private fun ToolLabel(label: String, icon: ImageVector) {
    Icon(icon, null, Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text(label, style = MaterialTheme.typography.labelLarge)
}

@Composable private fun ParagraphTool(label: String, icon: ImageVector, onClick: () -> Unit, enabled: Boolean = true) {
    AppOutlinedButton(onClick, enabled = enabled, shape = DefaultShapes.small,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) { ToolLabel(label, icon) }
}

@Composable private fun ParagraphRecords(notes: List<Note>, onBookmark: () -> Unit, onNotes: () -> Unit,
    onEditNote: (Note) -> Unit, onDeleteNote: (Note) -> Unit, onShareNoteCard: ((Note) -> Unit)?) {
    AppLazyColumn(modifier = Modifier.fillMaxSize(), listModifier = Modifier.testTag("reader-paragraph-records"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ParagraphTool("保存书签", Icons.Outlined.BookmarkAdd, onBookmark)
                ParagraphTool("本书书签与批注", Icons.Outlined.Bookmarks, onNotes)
            }
        }
        if (notes.isEmpty()) item {
            Text("本段暂无书签与批注", color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium)
        }
        items(notes, key = { it.id }) { note ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HorizontalDivider()
                Text(note.quote, maxLines = 3, style = MaterialTheme.typography.bodyLarge)
                if (note.text.isNotBlank()) Text(note.text, style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ParagraphTool("编辑笔记", Icons.Outlined.EditNote, { onEditNote(note) })
                    if (onShareNoteCard != null && note.quote.isNotBlank())
                        ParagraphTool("分享摘录图片", Icons.Outlined.Image, { onShareNoteCard(note) })
                    ParagraphTool("删除记录", Icons.Outlined.DeleteOutline, { onDeleteNote(note) })
                }
            }
        }
    }
}

private fun Modifier.onParagraphBackgroundTap(onTap: () -> Unit): Modifier = pointerInput(onTap) {
    // 等子控件处理完触摸，只响应未被消费的轻点；滚动和拖动选区时保留选文。
    awaitEachGesture {
        val down = awaitFirstDown(pass = PointerEventPass.Final)
        do {
            val change = awaitPointerEvent(PointerEventPass.Final).changes.singleOrNull() ?: return@awaitEachGesture
            if (change.isConsumed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop ||
                change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) return@awaitEachGesture
        } while (change.pressed)
        onTap()
    }
}
