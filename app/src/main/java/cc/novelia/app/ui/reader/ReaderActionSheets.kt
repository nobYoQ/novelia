@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.reader

import cc.novelia.app.ui.notes.ink
import cc.novelia.app.ui.notes.NoteColorMenu
import cc.novelia.app.ui.notes.NoteColorDot

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.text.coerceIn
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.Note
import cc.novelia.app.data.model.NoteColor
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.appControlShape
import cc.novelia.app.ui.theme.appRoundedCornerShape
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.monochromeBorder

@Composable internal fun ReaderParagraphSheet(
    paragraph: ReadingParagraph, versions: List<ReadingParagraph>?, notes: List<Note>, onDismiss: () -> Unit,
    onCopy: (String) -> Unit, onShare: (String) -> Unit, onLookup: (String) -> Unit,
    onBookmark: () -> Unit, onAnnotate: (BodySpan, Boolean) -> Unit,
    onEditNote: (Note) -> Unit, onDeleteNote: (Note) -> Unit,
    onNotes: () -> Unit,
    onSpeak: ((BodySpan) -> Unit)? = null,
    onReplace: ((String) -> Unit)? = null,
    onShareCard: ((BodySpan) -> Unit)? = null,
    onShareMultiple: ((ParagraphShareStart) -> Unit)? = null,
    onShareNoteCard: ((Note) -> Unit)? = null,
    initialSpan: BodySpan? = null,
    chapterStart: Int = 0,
    document: SelectionDocument? = null, onScopeChange: (BodySpan) -> Unit = {}, onLimit: (String) -> Unit = {},
    onResume: ((BodySpan) -> Unit)? = null,
    markColor: NoteColor = NoteColor.Amber,
    onColor: ((NoteColor, Note?) -> Unit)? = null,
    onGlossary: ((BodySpan) -> Unit)? = null,
    onReferences: ((BodySpan) -> Unit)? = null,
    noteEditorOpen: Boolean = false,
) {
    val paragraphs = versions.orEmpty()
    val multiple = paragraphs.size > 1
    val options = remember(paragraphs) { passageVersions(paragraphs) }
    val initialVersion = initialSpan?.first?.let { PassageVersion.at(it.paragraph, it.part) }
        ?: paragraph.parts.firstOrNull()?.let { PassageVersion.at(paragraph, 0) }
    var versionKey by rememberSaveable(initialSpan, paragraph.index) { mutableStateOf(initialVersion?.key) }
    val version = options.keys.firstOrNull { it.key == versionKey } ?: options.keys.firstOrNull()
    val passage = remember(paragraphs, version, chapterStart) { version?.let { SelectionPassage(paragraphs, it, chapterStart) } }
    val ranges = rememberSaveable(initialSpan, paragraph.index, saver = passageRangesSaver) { mutableStateMapOf<String, TextRange>() }
    val savedRange = version?.let { ranges[it.key] } ?: initialSpan?.let { passage?.rangeOf(it) } ?: TextRange.Zero
    val range = savedRange.coerceIn(0, passage?.text?.length ?: 0)
    var showRecords by rememberSaveable { mutableStateOf(false) }
    val monochrome = cc.novelia.app.ui.theme.LocalEInkMode.current || cc.novelia.app.ui.theme.isMonochromeTheme()
    ResizableReaderSheet(onDismissRequest = onDismiss, minCollapsedHeight = 272.dp,
        scrimAlpha = if (monochrome) 0f else .4f) { expanded, setExpanded ->
        val scrollState = rememberContentScrollState()
        val focus = LocalFocusManager.current
        Column(Modifier.fillMaxSize().testTag("reader-paragraph-sheet").onParagraphBackgroundTap {
            if (!showRecords && !range.collapsed && version != null) {
                focus.clearFocus()
                ranges[version.key] = TextRange(range.end)
            }
        }) {
            val colors = MaterialTheme.colorScheme
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val first = (paragraphs.firstOrNull()?.index ?: paragraph.index) - chapterStart + 1
                val title = if (multiple) "${paragraphs.size} 段对照" else "第 $first 段"
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                AppIconButton({ setExpanded(!expanded) }) { ReaderSheetExpandIcon(expanded) }
                AppIconButton(onDismiss) { Icon(Icons.Outlined.Close, "继续阅读") }
            }
            key(appReducedMotion() && showRecords) {
                PrimaryTabRow(selectedTabIndex = if (showRecords) 1 else 0, modifier = Modifier.fillMaxWidth(),
                    containerColor = Color.Transparent) {
                    Tab(!showRecords, { showRecords = false }, selectedContentColor = colors.primary,
                        unselectedContentColor = colors.onSurfaceVariant, text = { Text("选文与对照") })
                    Tab(showRecords, { showRecords = true }, selectedContentColor = colors.primary,
                        unselectedContentColor = colors.onSurfaceVariant, text = { Text(if (multiple) "选段记录" else "本段记录") })
                }
            }
            if (showRecords) {
                ParagraphRecords(notes, onBookmark, onNotes, onEditNote, onDeleteNote, onShareNoteCard, multiple)
                return@Column
            }
            if (versions == null || version == null || passage == null) {
                Text(if (versions == null) "正在整理原文与译文…" else "没有可选文字", Modifier.padding(16.dp))
                return@Column
            }
            val value = TextFieldValue(passage.text, range)
            val selection = remember(passage, range) { passage.selection(range) }
            val all = remember(passage) { passage.selection(TextRange(0, passage.text.length)) } ?: return@Column
            val hasExcerpt = selection != null || range.collapsed
            val excerpt = selection ?: all
            val quote = remember(excerpt) { excerpt.quote }
            val canAnnotate = selection != null && selection.length <= 100_000
            val notesByRange = remember(notes, passage, chapterStart) {
                buildMap {
                    notes.sortedWith(compareBy({ it.quote.length }, Note::id)).forEach { note ->
                        passage.rangesFor(note, chapterStart).forEach { putIfAbsent(it, note) }
                    }
                }
            }
            val selectedNote = remember(range, notesByRange, selection) {
                notesByRange[TextRange(range.min, range.max)] ?: selection?.takeIf { it.pieces.size > 1 }?.let { span ->
                    val segments = span.segments(chapterStart)
                    notes.firstOrNull { it.segments == segments }
                }
            }
            var choosingReplacement by rememberSaveable { mutableStateOf(false) }
            if (choosingReplacement && selection != null && onReplace != null) {
                AppAlertDialog(onDismissRequest = { choosingReplacement = false }, title = { Text("选择要替换的段内文字") },
                    text = {
                        androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 360.dp)) {
                            items(selection.pieces, key = { it.paragraph.index }) { piece ->
                                ListItem(headlineContent = { Text(piece.quote, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                    overlineContent = { Text("第 ${piece.paragraph.index - chapterStart + 1} 段") },
                                    modifier = Modifier.clickable { choosingReplacement = false; onReplace(piece.quote) })
                            }
                        }
                    }, confirmButton = { AppTextButton({ choosingReplacement = false }) { Text("取消") } })
            }
            val hasNoteText = !selectedNote?.text.isNullOrBlank()
            val shareActions = buildList {
                add(ParagraphAction("分享文本", Icons.Outlined.Share, hasExcerpt) { onShare(quote) })
                if (onShareCard != null) add(ParagraphAction("生成段落卡", Icons.Outlined.Image, hasExcerpt) { onShareCard(excerpt) })
                if (onShareMultiple != null) add(ParagraphAction("选择多段", Icons.Outlined.Layers, hasExcerpt) {
                    onShareMultiple(ParagraphShareStart(excerpt.first.paragraph.index, excerpt.first.quote, version.source,
                        version.occurrence, excerpt.pieces.drop(1).associate { it.paragraph.index to it.quote }))
                })
            }
            ParagraphSelectionLayout(scrollState, excerpt = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ParagraphVersions(options, version, Modifier.weight(1f)) { target ->
                        ranges[version.key] = range
                        if (target.key !in ranges && selection != null) {
                            val other = SelectionPassage(paragraphs, target, chapterStart)
                            ranges[target.key] = other.paragraphRange(selection)
                        }
                        versionKey = target.key
                    }
                    AppTextButton({ ranges[version.key] = TextRange(0, passage.text.length) }) { Text("全选") }
                }
                Surface(Modifier.fillMaxWidth(), shape = appRoundedCornerShape(16.dp),
                    color = colors.surfaceContainer, border = monochromeBorder()) {
                    // 批注编辑器在独立窗口中。返回时按保存的范围重建文字控件，避免复用旧窗口坐标的手柄。
                    key(version.key, passage, noteEditorOpen) {
                        AppTextField(value, { field ->
                            ranges[version.key] = field.selection
                            val saved = notesByRange[TextRange(field.selection.min, field.selection.max)]
                            if (saved != null && saved.segments.isNotEmpty() && document != null) {
                                passage.selection(field.selection)?.let { touched ->
                                    val full = document.reopen(saved, touched.focus)
                                    val visibleRange = passage.rangeOf(full)
                                    if (visibleRange == null) onScopeChange(full)
                                    else ranges[version.key] = visibleRange
                                }
                            }
                        }, readOnly = true,
                            minLines = 1, maxLines = if (expanded) 12 else 5,
                            textStyle = MaterialTheme.typography.bodyLarge,
                            colors = appTextFieldColors().copy(focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent),
                            textOverlay = selectionUnderlines(notesByRange.keys, colors.primary, notesByRange.mapValues { (_, note) ->
                                note.markColor.ink(colors.onSurface, monochrome)
                            }),
                            tapSelectionRanges = remember(notesByRange) { notesByRange.keys.toList() },
                            modifier = Modifier.fillMaxWidth().testTag("reader-selection-text"))
                    }
                }
                if (selection == null) Text("长按并拖动选取文字",
                    Modifier.padding(start = 4.dp, top = 8.dp).testTag("reader-selection-count"),
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            }) {
                if (selection == null) return@ParagraphSelectionLayout
                val editAnnotation = {
                    if (selectedNote != null) onEditNote(selectedNote) else onAnnotate(selection, true)
                }
                if (selectedNote != null && hasNoteText) {
                    Text(selectedNote.text, Modifier.fillMaxWidth().clickable(onClickLabel = "编辑批注", onClick = editAnnotation)
                        .padding(horizontal = 20.dp, vertical = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium)
                }
                ParagraphActionBar(Modifier.padding(horizontal = 16.dp)) { showIcons ->
                    Text("已选择 ${quote.codePointCount(0, quote.length) - (selection.pieces.size - 1) * 2} 字",
                        Modifier.weight(1f).padding(vertical = 6.dp).testTag("reader-selection-count"),
                        style = MaterialTheme.typography.labelMedium, color = colors.primary)
                    if (onColor != null) NoteColorMenu(selectedNote?.markColor ?: markColor, { color -> color?.let { onColor(it, selectedNote) } })
                    if (selectedNote == null) {
                        AppTextButton({ onAnnotate(selection, false) },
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
                    AppFilledTonalButton(editAnnotation, Modifier.weight(1f), enabled = selectedNote != null || canAnnotate,
                        contentPadding = PaddingValues(horizontal = 4.dp)) {
                        ToolLabel(if (hasNoteText) "编辑笔记" else "写批注", Icons.Outlined.EditNote, showIcons)
                    }
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
            ParagraphActionBar(Modifier.padding(horizontal = 12.dp)) { showIcons ->
                AppTextButton({ onCopy(quote) }, Modifier.weight(1f), enabled = hasExcerpt, contentPadding = PaddingValues(4.dp)) {
                    ToolLabel(if (selection == null) "复制段落" else "复制选文", Icons.Outlined.ContentCopy, showIcons)
                }
                ParagraphMenu("分享", Icons.Outlined.Share, shareActions, Modifier.weight(1f), showIcons, enabled = hasExcerpt)
                if (selection != null) {
                    ParagraphMenu("更多", Icons.Outlined.MoreHoriz, buildList {
                        if (document != null) {
                            add(ParagraphAction("延伸到上一段", Icons.Outlined.ExpandLess, document.next(selection, -1) != null) {
                                document.extend(selection, -1, onLimit)?.let(onScopeChange)
                            })
                            add(ParagraphAction("延伸到下一段", Icons.Outlined.ExpandMore, document.next(selection, 1) != null) {
                                document.extend(selection, 1, onLimit)?.let(onScopeChange)
                            })
                        }
                        val lookupLabel = if (quote.length <= 2000) "查词翻译" else "查词翻译（最多 2000 字）"
                        add(ParagraphAction(lookupLabel, Icons.Outlined.Translate, quote.length <= 2000) { onLookup(quote) })
                        if (onSpeak != null) add(ParagraphAction("朗读选文", Icons.AutoMirrored.Outlined.VolumeUp, canAnnotate) { onSpeak(selection) })
                        if (onReplace != null) add(ParagraphAction("替换选文", Icons.Outlined.FindReplace) {
                            if (selection.pieces.size == 1) onReplace(quote) else choosingReplacement = true
                        })
                        if (onReferences != null) add(ParagraphAction("角色与术语速查", Icons.Outlined.Badge) { onReferences(selection) })
                        if (onGlossary != null && selection.pieces.size == 1)
                            add(ParagraphAction("加入本地术语表", Icons.Outlined.LibraryAdd) { onGlossary(selection) })
                        if (onResume != null) add(ParagraphAction("返回正文", Icons.AutoMirrored.Outlined.MenuBook) { onResume(selection) })
                    }, Modifier.weight(1f), showIcons)
                }
            }
        }
    }
}

private val passageRangesSaver = mapSaver(
    save = { ranges: androidx.compose.runtime.snapshots.SnapshotStateMap<String, TextRange> ->
        ranges.mapValues { (_, range) -> intArrayOf(range.start, range.end) }
    },
    restore = { saved -> mutableStateMapOf<String, TextRange>().apply {
        saved.forEach { (key, value) -> (value as IntArray).let { put(key, TextRange(it[0], it[1])) } }
    } })

@Composable private fun ColumnScope.ParagraphSelectionLayout(scroll: ScrollState,
    excerpt: @Composable ColumnScope.() -> Unit, marks: @Composable () -> Unit) {
    val padding = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        if (maxHeight < 160.dp * LocalDensity.current.fontScale) {
            AppScrollColumn(Modifier.fillMaxSize(), state = scroll) {
                Column(padding, content = excerpt)
                marks()
            }
        } else Column(Modifier.fillMaxSize()) {
            AppScrollColumn(Modifier.fillMaxWidth().weight(1f), state = scroll, contentModifier = padding, content = excerpt)
            marks()
        }
    }
}

@Composable private fun ParagraphVersions(options: Map<PassageVersion, String>, selected: PassageVersion,
    modifier: Modifier, onSelect: (PassageVersion) -> Unit) {
    val colors = MaterialTheme.colorScheme
    if (options.size == 1) {
        Text(options.getValue(selected), modifier.padding(start = 4.dp).testTag("reader-version-0"),
            style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        return
    }
    Row(modifier.selectableGroup().appHorizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val static = appReducedMotion()
        options.entries.forEachIndexed { index, (version, label) -> key(static && selected == version) {
            FilterChip(selected == version, { onSelect(version) }, modifier = Modifier.testTag("reader-version-$index"),
                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                leadingIcon = if (selected == version) {
                    { Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) }
                } else null,
                shape = appControlShape(DefaultShapes.large), border = null,
                colors = FilterChipDefaults.filterChipColors(labelColor = colors.onSurfaceVariant,
                    selectedContainerColor = colors.secondaryContainer, selectedLabelColor = colors.onSecondaryContainer))
        } }
    }
}

private data class ParagraphAction(val label: String, val icon: ImageVector, val enabled: Boolean = true, val onClick: () -> Unit)

@Composable private fun ParagraphMenu(label: String, icon: ImageVector, actions: List<ParagraphAction>,
    modifier: Modifier, showIcon: Boolean, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        AppTextButton({ open = true }, Modifier.fillMaxWidth(), enabled = enabled,
            contentPadding = PaddingValues(4.dp)) { ToolLabel(label, icon, showIcon) }
        AppDropdownMenu(open, { open = false }) {
            actions.forEach { action ->
                DropdownMenuItem(text = { Text(action.label) }, leadingIcon = { Icon(action.icon, null) },
                    enabled = action.enabled, onClick = { open = false; action.onClick() })
            }
        }
    }
}

@Composable private fun ParagraphActionBar(modifier: Modifier = Modifier, content: @Composable RowScope.(showIcons: Boolean) -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val showIcons = maxWidth >= 320.dp * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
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
    onEditNote: (Note) -> Unit, onDeleteNote: (Note) -> Unit, onShareNoteCard: ((Note) -> Unit)?, multiple: Boolean) {
    AppLazyColumn(modifier = Modifier.fillMaxSize(), listModifier = Modifier.testTag("reader-paragraph-records"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ParagraphActionBar { showIcons ->
                AppFilledTonalButton(onBookmark, Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                    ToolLabel(if (multiple) "收藏起始段" else "保存书签", Icons.Outlined.BookmarkAdd, showIcons)
                }
                AppTextButton(onNotes, Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) {
                    ToolLabel("本书书签与批注", Icons.Outlined.Bookmarks, showIcons)
                }
            }
        }
        if (notes.isEmpty()) item {
            Text(if (multiple) "这些段落暂无书签与批注" else "本段暂无书签与批注", Modifier.fillMaxWidth().padding(vertical = 16.dp), textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        items(notes, key = { it.id }) { note ->
            var menu by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).clickable(onClickLabel = "编辑笔记") { onEditNote(note) }.padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (note.marked) NoteColorDot(note.markColor)
                        val kind = when {
                            note.text.isNotBlank() -> "批注"
                            note.marked -> "划线"
                            else -> "书签"
                        }
                        Text(if (note.marked) note.markColor.label + kind else kind,
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(note.quote, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    if (note.text.isNotBlank()) Text(note.text, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box {
                    AppIconButton({ menu = true }) { Icon(Icons.Outlined.MoreVert, "记录操作") }
                    AppDropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("编辑笔记") }, onClick = { menu = false; onEditNote(note) })
                        if (onShareNoteCard != null && note.quote.isNotBlank())
                            DropdownMenuItem(text = { Text("分享摘录图片") }, onClick = { menu = false; onShareNoteCard(note) })
                        DropdownMenuItem(text = { Text("删除记录", color = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; onDeleteNote(note) })
                    }
                }
            }
            HorizontalDivider()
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
