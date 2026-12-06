@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.MAX_READER_REPLACEMENT_LENGTH
import cc.novelia.app.data.model.Note
import cc.novelia.app.data.model.NoteSelection
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.appControlShape
import cc.novelia.app.ui.theme.appRoundedCornerShape
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.monochromeBorder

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
    // 提前给选文工具和三行正文留出空间，拖动选区时保持面板高度稳定。
    val typography = MaterialTheme.typography
    val minCollapsedHeight = with(LocalDensity.current) {
        328.dp + typography.bodyLarge.lineHeight.toDp() * 3 + typography.labelLarge.lineHeight.toDp() * 2
    }
    ResizableReaderSheet(onDismissRequest = onDismiss, minCollapsedHeight = minCollapsedHeight) { expanded, setExpanded ->
        val scrollState = rememberContentScrollState()
        val focus = LocalFocusManager.current
        Column(Modifier.fillMaxSize().testTag("reader-paragraph-sheet").onParagraphBackgroundTap {
            if (!value.selection.collapsed) {
                focus.clearFocus()
                value = value.copy(selection = TextRange(value.selection.end))
            }
        }) {
            val colors = MaterialTheme.colorScheme
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("第 ${content.index + 1} 段", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                AppIconButton({ setExpanded(!expanded) }) { ReaderSheetExpandIcon(expanded) }
                AppIconButton(onDismiss) { Icon(Icons.Outlined.Close, "继续阅读") }
            }
            PrimaryTabRow(selectedTabIndex = if (showRecords) 1 else 0, modifier = Modifier.fillMaxWidth(),
                containerColor = Color.Transparent) {
                Tab(!showRecords, { showRecords = false }, selectedContentColor = colors.primary,
                    unselectedContentColor = colors.onSurfaceVariant, text = { Text("选文与对照") })
                Tab(showRecords, { showRecords = true }, selectedContentColor = colors.primary,
                    unselectedContentColor = colors.onSurfaceVariant, text = { Text("本段记录") })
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
            val shareActions = buildList {
                add(ParagraphAction("分享文本", Icons.Outlined.Share, excerpt.isNotBlank()) { onShare(excerpt) })
                if (onShareCard != null) add(ParagraphAction("生成段落卡", Icons.Outlined.Image, excerpt.isNotBlank()) {
                    onShareCard(excerpt)
                })
                if (onShareMultiple != null) add(ParagraphAction("选择多段", Icons.Outlined.Layers, excerpt.isNotBlank()) {
                    val source = annotationSource(part)
                    val occurrence = content.parts.take(selectedPart).count { annotationSource(it) == source }
                    onShareMultiple(ParagraphShareStart(content.index, excerpt, source, occurrence))
                })
            }
            Column(Modifier.fillMaxWidth().weight(1f)) {
                AppScrollColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = scrollState,
                    contentModifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                    Surface(shape = appRoundedCornerShape(16.dp), color = colors.surfaceContainerHigh, border = monochromeBorder()) {
                        Column(Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                ParagraphVersions(content, selectedPart, Modifier.weight(1f)) { selectedPart = it }
                                AppTextButton({ value = value.copy(selection = TextRange(0, partText.length)) },
                                    enabled = partText.isNotEmpty()) { Text("全选") }
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
                            key(selectedPart, partText) {
                                AppTextField(value, { value = value.copy(selection = it.selection) }, readOnly = true,
                                    minLines = 1, maxLines = if (expanded) 12 else 4,
                                    textStyle = MaterialTheme.typography.bodyLarge,
                                    colors = appTextFieldColors().copy(focusedContainerColor = Color.Transparent,
                                        unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent,
                                        unfocusedIndicatorColor = Color.Transparent),
                                    textOverlay = selectionUnderlines(notesByRange.keys, colors.primary),
                                    tapSelectionRanges = notesByRange.keys,
                                    modifier = Modifier.fillMaxWidth().testTag("reader-selection-text"))
                            }
                        }
                    }
                    if (quote.length > 2000) Text("查词请选取不超过 2000 字的文字。", style = MaterialTheme.typography.bodySmall)
                }
                ParagraphActionBar { showIcons ->
                    Text(if (selection == null) "长按并拖动选取文字" else "已选择 ${quote.codePointCount(0, quote.length)} 字",
                        Modifier.weight(1f).padding(vertical = 6.dp).testTag("reader-selection-count"),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selection == null) colors.onSurfaceVariant else colors.primary)
                    if (selection == null) return@ParagraphActionBar
                    if (selectedNote == null) {
                        AppTextButton({ onAnnotate(quote, selection, false) },
                            Modifier.weight(1f), enabled = canAnnotate, contentPadding = PaddingValues(horizontal = 4.dp)) {
                            ToolLabel("划线", Icons.Outlined.FormatUnderlined, showIcons)
                        }
                    } else {
                        AppTextButton({ onDeleteNote(selectedNote) }, Modifier.weight(1f),
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                            contentPadding = PaddingValues(horizontal = 4.dp)) {
                            ToolLabel(if (hasNoteText) "删除笔记" else "取消划线", Icons.Outlined.DeleteOutline, showIcons)
                        }
                    }
                    AppFilledTonalButton({
                        if (selectedNote != null) onEditNote(selectedNote) else onAnnotate(quote, selection, true)
                    }, Modifier.weight(1f), enabled = selectedNote != null || canAnnotate, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        ToolLabel(if (hasNoteText) "编辑笔记" else "写批注", Icons.Outlined.EditNote, showIcons)
                    }
                }
                AnimatedVisibility(visible = selection != null, modifier = Modifier.padding(horizontal = 16.dp).testTag("reader-selection-tools"),
                    enter = if (appReducedMotion()) EnterTransition.None else
                        expandVertically(tween(AppMotion.Standard), expandFrom = Alignment.Top) + fadeIn(tween(AppMotion.Quick)),
                    exit = ExitTransition.None) {
                    if (selection == null) return@AnimatedVisibility
                    ParagraphActions("选文工具", buildList {
                        add(ParagraphAction("复制选文", Icons.Outlined.ContentCopy) { onCopy(quote) })
                        add(ParagraphAction("查词翻译", Icons.Outlined.Translate, quote.length <= 2000) { onLookup(quote) })
                        if (onSpeak != null) add(ParagraphAction("朗读选文", Icons.AutoMirrored.Outlined.VolumeUp, canAnnotate) {
                            onSpeak(quote, selection)
                        })
                        if (onReplace != null) add(ParagraphAction("替换选文", Icons.Outlined.FindReplace,
                            quote.length <= MAX_READER_REPLACEMENT_LENGTH) { onReplace(quote) })
                    })
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
            ParagraphActionBar { showIcons ->
                shareActions.forEach { action ->
                    AppTextButton(action.onClick, Modifier.weight(1f), enabled = action.enabled,
                        contentPadding = PaddingValues(0.dp)) { ToolLabel(action.label, action.icon, showIcons) }
                }
            }
        }
    }
}

@Composable private fun ParagraphVersions(content: ReadingParagraph, selected: Int, modifier: Modifier, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    FlowRow(modifier.selectableGroup().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        content.parts.forEachIndexed { index, version ->
            val occurrence = content.parts.take(index).count { annotationSource(it) == annotationSource(version) }
            FilterChip(selected == index, { onSelect(index) }, modifier = Modifier.testTag("reader-version-$index"),
                label = { Text(annotationLabel(version, occurrence), style = MaterialTheme.typography.labelMedium) },
                shape = appControlShape(DefaultShapes.large), border = null,
                colors = FilterChipDefaults.filterChipColors(labelColor = colors.onSurfaceVariant,
                    selectedContainerColor = colors.secondaryContainer, selectedLabelColor = colors.onSecondaryContainer))
        }
    }
}

private data class ParagraphAction(val label: String, val icon: ImageVector, val enabled: Boolean = true, val onClick: () -> Unit)

@Composable private fun ParagraphActions(title: String, actions: List<ParagraphAction>) {
    if (actions.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant)
        Surface(shape = appRoundedCornerShape(16.dp), color = colors.surfaceContainer, border = monochromeBorder()) {
            Row(Modifier.fillMaxWidth().padding(4.dp)) {
                actions.forEach { action ->
                    AppTextButton(action.onClick, Modifier.weight(1f), enabled = action.enabled,
                        shape = DefaultShapes.medium, contentPadding = PaddingValues(vertical = 4.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(action.icon, null, Modifier.size(20.dp))
                            Text(action.label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                                color = if (action.enabled) colors.onSurface else Color.Unspecified)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun ParagraphActionBar(content: @Composable RowScope.(showIcons: Boolean) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val showIcons = maxWidth >= 320.dp * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            content(showIcons)
        }
    }
}

@Composable private fun ToolLabel(label: String, icon: ImageVector, showIcon: Boolean) {
    if (showIcon) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
    }
    Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
}

@Composable private fun ParagraphRecords(notes: List<Note>, onBookmark: () -> Unit, onNotes: () -> Unit,
    onEditNote: (Note) -> Unit, onDeleteNote: (Note) -> Unit, onShareNoteCard: ((Note) -> Unit)?) {
    AppLazyColumn(modifier = Modifier.fillMaxSize(), listModifier = Modifier.testTag("reader-paragraph-records"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ParagraphActions("书签与批注", listOf(
                ParagraphAction("保存书签", Icons.Outlined.BookmarkAdd, onClick = onBookmark),
                ParagraphAction("本书书签与批注", Icons.Outlined.Bookmarks, onClick = onNotes)))
        }
        if (notes.isEmpty()) item {
            Text("本段暂无书签与批注", Modifier.fillMaxWidth().padding(vertical = 16.dp), textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        items(notes, key = { it.id }) { note ->
            Surface(Modifier.fillMaxWidth(), shape = appRoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh, border = monochromeBorder()) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(note.quote, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    if (note.text.isNotBlank()) Text(note.text, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        AppTextButton({ onEditNote(note) }) { Text("编辑笔记") }
                        if (onShareNoteCard != null && note.quote.isNotBlank())
                            AppTextButton({ onShareNoteCard(note) }) { Text("分享摘录图片") }
                        AppTextButton({ onDeleteNote(note) }, colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error)) { Text("删除记录") }
                    }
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
