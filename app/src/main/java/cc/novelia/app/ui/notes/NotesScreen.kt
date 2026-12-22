@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package cc.novelia.app.ui.notes

import cc.novelia.app.ui.components.base.AppTextField
import cc.novelia.app.ui.components.base.searchClearIcon
import androidx.compose.foundation.shape.RoundedCornerShape
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.account.ProfileDetailCard
import cc.novelia.app.ui.components.base.AppSelectionChip
import cc.novelia.app.ui.components.base.AppChipFlowRow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.Note
import cc.novelia.app.sharing.ShareCard
import cc.novelia.app.sharing.ShareCardDialog
import cc.novelia.app.sharing.excerptCard
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.ui.account.ProfileDetailList
import cc.novelia.app.ui.theme.appRoundedCornerShape
import cc.novelia.app.ui.components.base.AppSheet
import cc.novelia.app.ui.account.ProfileEmptyState
import cc.novelia.app.ui.components.base.MenuRow
import cc.novelia.app.ui.account.ProfileDetailScreen
import cc.novelia.app.ui.components.base.rememberDebouncedQuery
import cc.novelia.app.ui.navigation.AppController

@Composable fun NotesScreen(c: AppController) {
    val state by c.store.state.collectAsStateWithLifecycle(); var editing by remember { mutableStateOf<Note?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var bookKey by rememberSaveable { mutableStateOf(c.nav.currentBackStackEntry?.savedStateHandle?.remove<String>("notesBookKey")) }
    var choosingBook by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var sharedExcerpt by remember { mutableStateOf<ShareCard?>(null) }
    val export = rememberNoteExport(c)
    val settledQuery = rememberDebouncedQuery(query)
    val allNotes = remember(state.notes, state.books, state.positions) { presentNotes(state) }
    val bookChoices = remember(allNotes) { allNotes.distinctBy { it.note.key }.sortedBy { it.bookTitle } }
    val bookCounts = remember(allNotes) { allNotes.groupingBy { it.note.key }.eachCount() }
    val notes = remember(state.notes, state.books, state.positions, settledQuery, bookKey) { presentNotes(state, settledQuery, bookKey) }
    ProfileDetailScreen("书签与笔记", c::back) { padding -> ProfileDetailList(Modifier.padding(padding)) {
        item(key = "note-search") {
            AppTextField(query, { query = it }, label = { Text("搜索书名、章节、摘录或笔记") }, singleLine = true,
                trailingIcon = searchClearIcon(query, { query = "" }),
                leadingIcon = { Icon(Icons.Outlined.Search, null) }, shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().testTag("notes-search"))
        }
        item(key = "note-filter") {
            AppChipFlowRow() {
                AppSelectionChip(selected = bookKey != null, onClick = { choosingBook = true }, label = { Text(bookChoices.firstOrNull { it.note.key == bookKey }?.bookTitle ?: "全部书籍", maxLines = 1) }, leadingIcon = { Icon(Icons.Outlined.FilterList, null, Modifier.size(18.dp)) })
                if(bookKey != null || query.isNotBlank()) AppTextButton(onClick = { bookKey = null; query = "" }) { Text("清空筛选") }
                Text("${notes.size} 条", Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.labelMedium)
                AppTextButton(onClick = { exporting = true }, enabled = notes.isNotEmpty() && !export.busy) { Text(if(export.busy) "正在导出…" else "导出筛选结果") }
            }
        }
        if(allNotes.isEmpty()) item { ProfileEmptyState("暂无书签与笔记", "长按正文添加笔记", Icons.Outlined.EditNote) }
        else if(notes.isEmpty()) item { ProfileEmptyState("没有匹配的笔记", icon = Icons.Outlined.SearchOff) }
        items(notes, key = { it.note.id }) { item -> val note = item.note; ProfileDetailCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(item.bookTitle, style = MaterialTheme.typography.titleSmall)
            Text("${item.chapterTitle} · ${note.paragraphLabel}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (note.marked) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NoteColorDot(note.markColor)
                Text(note.markColor.label + "划线", style = MaterialTheme.typography.labelSmall)
            }
            Text(note.quote, maxLines = 5, style = MaterialTheme.typography.bodyMedium); if(note.text.isNotBlank()) Text(note.text, color = MaterialTheme.colorScheme.primary)
            FlowRow {
                AppTextButton(onClick = {
                    val ref = BookRef.fromKey(note.key)
                    c.read(ref, note.chapterId)
                    c.nav.currentBackStackEntry?.savedStateHandle?.set("readerNoteSourceIndex", note.paragraph)
                    c.nav.currentBackStackEntry?.savedStateHandle?.set("readerNoteId", note.id)
                }) { Text("回到原文") }
                AppTextButton(onClick = { editing = note }, modifier = Modifier.heightIn(min = 48.dp)) { Text("编辑笔记") }
                AppTextButton(onClick = { c.share("${item.bookTitle} · ${item.chapterTitle}\n\n${note.quote}" + if(note.text.isNotBlank()) "\n\n${note.text}" else "") }) { Text("分享") }
                if (note.quote.isNotBlank()) AppTextButton(onClick = {
                    val parentKey = state.books.firstOrNull { it.book.ref.key == note.key }?.parentWenkuKey
                    sharedExcerpt = note.excerptCard(item.bookTitle, item.chapterTitle, parentKey)
                }) { Text("分享摘录图片") }
                AppTextButton(onClick = {
                    c.store.update { it.copy(notes = it.notes.filterNot { n -> n.id == note.id }) }
                    c.action {
                        if(c.snackbar.showSnackbar("笔记已删除", actionLabel = "撤销", withDismissAction = true, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                            c.store.update { if(it.notes.any { n -> n.id == note.id }) it else it.copy(notes = it.notes + note) }
                        }
                    }
                }) { Text("删除") }
            }
        } } }
    } }
    sharedExcerpt?.let { card -> ShareCardDialog(card) { sharedExcerpt = null } }
    if(choosingBook) AppSheet(onDismissRequest = { choosingBook = false }) {
        AppLazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Text("按书籍查看", Modifier.padding(20.dp), style = MaterialTheme.typography.titleLarge) }
            item { MenuRow("全部书籍", "${allNotes.size} 条笔记", Icons.Outlined.LibraryBooks, { bookKey = null; choosingBook = false }) }
            items(bookChoices, key = { it.note.key }) { item -> MenuRow(item.bookTitle, "${bookCounts[item.note.key] ?: 0} 条笔记", Icons.Outlined.MenuBook, { bookKey = item.note.key; choosingBook = false }) }
        }
    }
    if(exporting) AppSheet(onDismissRequest = { exporting = false }) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("导出书签与批注", style = MaterialTheme.typography.titleLarge)
            Text("${notes.size} 条 · 摘录、批注与章节位置")
            AppTextButton(onClick = { exporting = false; export.export(notes, NoteExportFormat.Markdown) }, enabled = notes.isNotEmpty()) { Text("Markdown（.md）") }
            AppTextButton(onClick = { exporting = false; export.export(notes, NoteExportFormat.Text) }, enabled = notes.isNotEmpty()) { Text("纯文本（.txt）") }
        }
    }
    editing?.let { note -> NoteEditorDialog(note, { editing = null }) { value -> c.store.update { it.copy(notes = it.notes.map { n -> if(n.id == note.id) n.copy(text = value) else n }.filter { it.bookmarked || it.text.isNotBlank() || it.marked }) } } }
}
