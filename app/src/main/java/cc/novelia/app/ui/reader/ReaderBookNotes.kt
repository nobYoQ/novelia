package cc.novelia.app.ui.reader

import cc.novelia.app.ui.notes.NoteColorDot
import cc.novelia.app.ui.notes.NoteColorMenu
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import cc.novelia.app.ui.components.base.appHorizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.Note
import cc.novelia.app.data.model.NoteColor
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.AppDropdownMenu
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.book.bookmarkMotion
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion

@Composable internal fun ReaderBookNotes(notes: List<Note>, currentChapter: String, toc: List<TocItem>,
    bookmarked: Boolean, canBookmark: Boolean, onBookmark: () -> Unit, onOpen: (Note) -> Unit,
    onEdit: (Note) -> Unit, onDelete: (Note) -> Unit, onDismiss: () -> Unit, partial: Set<String> = emptySet()) {
    var chapterOnly by rememberSaveable { mutableStateOf(false) }
    var bookmarksOnly by rememberSaveable { mutableStateOf(false) }
    var color by rememberSaveable { mutableStateOf<NoteColor?>(null) }
    val chapterOrder = remember(toc) { toc.mapNotNull { it.chapterId }.distinct().withIndex().associate { it.value to it.index } }
    val records = remember(notes, chapterOrder, currentChapter, chapterOnly, bookmarksOnly, color) {
        notes.filter { (!chapterOnly || it.chapterId == currentChapter) && (!bookmarksOnly || it.bookmarked) &&
            (color == null || it.marked && it.markColor == color) }
            .sortedWith(compareBy({ chapterOrder[it.chapterId] ?: Int.MAX_VALUE }, { it.chapterId }, Note::paragraph,
                { it.firstSelection?.start ?: -1 }, Note::createdAt))
    }
    val list = rememberLazyListState()
    LaunchedEffect(currentChapter, chapterOnly, bookmarksOnly, color, chapterOrder) {
        val currentOrder = chapterOrder[currentChapter]
        val first = records.indexOfFirst { it.chapterId == currentChapter ||
            currentOrder != null && (chapterOrder[it.chapterId] ?: Int.MAX_VALUE) >= currentOrder }
        if (records.isNotEmpty()) list.scrollToItem(if (first >= 0) first else if (currentOrder == null) 0 else records.lastIndex)
    }
    ResizableReaderSheet(onDismiss) { expanded, expand ->
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("本书书签与批注", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            AppIconButton({ expand(!expanded) }) { ReaderSheetExpandIcon(expanded) }
            AppIconButton(onDismiss) { Icon(Icons.Outlined.Close, "继续阅读") }
        }
        val static = appReducedMotion()
        val motion = bookmarkMotion(bookmarked, onBookmark)
        AppTextButton(motion.onClick, enabled = canBookmark && !bookmarked, modifier = Modifier.padding(horizontal = 12.dp)) {
            Crossfade(bookmarked, animationSpec = tween(if (static) 0 else AppMotion.Quick), label = "readerBookmark") { saved ->
                Icon(if (saved) Icons.Outlined.BookmarkAdded else Icons.Outlined.BookmarkAdd, null,
                    if (saved) motion.icon else Modifier)
            }
            Text(if (bookmarked) "已保存当前位置" else "添加当前位置书签")
        }
        Row(Modifier.appHorizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            key(static && chapterOnly) { FilterChip(chapterOnly, { chapterOnly = !chapterOnly }, label = { Text("仅本章") }) }
            key(static && bookmarksOnly) { FilterChip(bookmarksOnly, { bookmarksOnly = !bookmarksOnly }, label = { Text("只看书签") }) }
            NoteColorMenu(color, { color = it }, filter = true)
        }
        if (records.isEmpty()) Text(if (notes.isEmpty()) "本书还没有书签或批注" else "当前筛选下没有记录",
            Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
        AppLazyColumn(state = list, modifier = Modifier.fillMaxWidth().weight(1f)) {
            items(records, key = Note::id) { note ->
                var more by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().clickable { onOpen(note) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (note.marked) NoteColorDot(note.markColor)
                            val kind = if (note.marked) note.markColor.label + if (note.text.isBlank()) "划线" else "批注" else "书签"
                            Text("${note.chapterTitle.ifBlank { note.chapterId }} · ${note.paragraphLabel} · $kind",
                                style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (note.id in partial) Text("部分原文已变更", style = MaterialTheme.typography.labelSmall)
                        Text(note.quote, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        if (note.text.isNotBlank()) Text(note.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Box {
                        AppIconButton({ more = true }) { Icon(Icons.Outlined.MoreVert, "记录操作") }
                        AppDropdownMenu(more, { more = false }) {
                            DropdownMenuItem(text = { Text("编辑笔记") }, onClick = { more = false; onEdit(note) })
                            DropdownMenuItem(text = { Text("删除") }, onClick = { more = false; onDelete(note) })
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}
