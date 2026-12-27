@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package cc.novelia.app.ui.book

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.net.Uri
import cc.novelia.app.data.library.*
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.files.exporting.PendingExportFiles
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.documents.*
import cc.novelia.app.ui.feedback.Sticker
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.account.ProfileDetailScreen
import cc.novelia.app.ui.account.ProfileDetailList
import cc.novelia.app.ui.account.ProfileMenuRow
import cc.novelia.app.ui.account.ProfileEmptyState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

internal fun AppController.openLocalGlossary(book: BookRef, title: String? = null) {
    go("local-glossary/${book.provider}/${Uri.encode(book.id)}")
    title?.let { nav.currentBackStackEntry?.savedStateHandle?.set("localGlossaryTitle", it) }
}

@Composable fun LocalGlossaryDirectory(c: AppController) {
    val state by c.store.state.collectAsStateWithLifecycle()
    val personal = BookRef("local", "personal")
    val tables = remember(state.localGlossaries, state.personalGlossaries, state.glossaryDrafts, state.books, state.readingHistory, state.downloads) {
        state.localGlossaryBooks().map { ref -> Triple(ref, state.glossaryTitle(ref), state.localGlossary(ref).size) }
            .sortedWith(compareBy({ it.second }, { it.first.key }))
    }
    val repeatedTitles = remember(tables) { tables.groupingBy { it.second }.eachCount().filterValues { it > 1 }.keys }
    ProfileDetailScreen("本地术语表", c::back) { padding ->
        ProfileDetailList(Modifier.fillMaxSize().padding(padding)) {
            if (tables.isEmpty()) item {
                ProfileEmptyState("暂无本地术语表", "可从阅读选文添加", Icons.Outlined.Bookmarks)
            }
            items(tables, key = { it.first.key }) { (book, title, count) ->
                val detail = if (title in repeatedTitles) "$count 个词条 · ${book.key}" else "$count 个词条"
                ProfileMenuRow(title, detail, if (book == personal) Icons.Outlined.Bookmarks else Icons.Outlined.AutoStories,
                    { c.openLocalGlossary(book) })
            }
            if (tables.none { it.first == personal }) item {
                AppOutlinedButton({ c.openLocalGlossary(personal) }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("创建个人术语表")
                }
            }
        }
    }
}

@Composable fun GlossaryScreen(c: AppController, ref: BookRef, local: Boolean = ref.isLocal, bookTitle: String? = null) =
    key(ref.key, local) { BookGlossaryScreen(c, ref, local, bookTitle) }

@Composable private fun BookGlossaryScreen(c: AppController, ref: BookRef, local: Boolean, bookTitle: String?) {
    val state by c.store.state.collectAsStateWithLifecycle()
    val profile by c.session.profile.collectAsStateWithLifecycle()
    val canPublish = ref.isOnline && profile?.canEdit == true
    val remote = state.personalGlossaries[ref.key].takeIf { ref.isOnline }
    val localTerms = remember(ref, state.localGlossaries, state.personalGlossaries, state.glossaryDrafts) { state.localGlossary(ref) }
    // 原站编辑只在此页暂存。旧版已标记的删除操作仍可显式确认。
    var remoteEditsJson by rememberSaveable { mutableStateOf(appJson.encodeToString(
        state.glossaryDrafts[ref.key].orEmpty().filterValues { it.translation == null })) }
    val remoteEdits = remember(remoteEditsJson) { appJson.decodeFromString<Map<String, GlossaryDraft>>(remoteEditsJson) }
    val entries = if (local) localTerms else remoteEdits
    val values = remember(entries, remote, local) {
        if (local) entries.mapValues { it.value.translation }
        else remote.orEmpty() + entries.mapValues { it.value.translation }
    }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    val bookLabel = title.ifBlank { bookTitle?.takeIf(String::isNotBlank) ?: state.glossaryTitle(ref) }
    val search = rememberDebouncedQuery(query)
    val visible = remember(values, search) { values.filter { (s, t) -> s.contains(search, true) || t.orEmpty().contains(search, true) }.toList() }
    var review by remember { mutableStateOf<GlossarySnapshot?>(null) }
    var reviewNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(ref, revision) {
        if (local) return@LaunchedEffect
        loading = true
        try { title = c.loadGlossary(ref).title; error = null }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.friendlyMessage() }
        finally { loading = false }
    }
    fun startReview() {
        if (busy || !canPublish) return
        busy = true
        c.action { try { review = c.loadGlossary(ref); reviewNotice = null } finally { busy = false } }
    }
    review?.let { snapshot ->
        val changes = if (local) entries.filter { (key, term) -> term.translation != snapshot.terms[key] } else entries
        GlossaryReviewScreen(snapshot.title.ifBlank { bookLabel }, snapshot, changes, busy, canPublish, reviewNotice,
            bookKey = ref.key,
            onBack = { review = null }, onGuide = { c.openLink(GLOSSARY_GUIDE) }) { selected ->
            if (canPublish && !busy) {
                busy = true
                c.action { try {
                    val conflict = c.submitGlossary(ref, snapshot, selected, fromLocal = local)
                    review = conflict
                    if (conflict != null) reviewNotice = "原站词条有变化，请重新核对。"
                    else {
                        if (!local) remoteEditsJson = appJson.encodeToString(remoteEdits - selected.keys)
                        c.celebrate("所选词条已同步。已译章节需在原站重新生成过期翻译才会生效。", Sticker.Celebrate)
                    }
                } finally { busy = false } }
            }
        }
        return
    }

    suspend fun modifyLocal(transform: (Map<String, GlossaryDraft>) -> Map<String, GlossaryDraft>) {
        require(c.store.recoveryIssue.value == null) { "请先恢复本地资料再修改术语表" }
        c.store.updateAndFlush { current -> current.saveLocalGlossary(ref, transform(current.localGlossary(ref)), bookLabel) }
    }
    val importer = rememberOpenDocumentPicker(DocumentPickerTypes.Json, c.snackbar, fallbackEnabled = local && !busy) { uri ->
        if (local && uri != null) c.action("已导入本地术语表，重名词条保留原值", sticker = Sticker.Celebrate) {
            val parsed = withContext(Dispatchers.IO) {
                val (_, bytes) = readDocument(c, uri)
                appJson.decodeFromString<Map<String, String>>(bytes.toString(Charsets.UTF_8))
            }
            require(parsed.size <= 5000 && parsed.keys.none { it.isBlank() || it.any(Char::isISOControl) }) { "术语表格式无效或条目过多" }
            modifyLocal { current ->
                val added = parsed.mapKeys { it.key.trim() }.mapValues { (key, target) ->
                    stageGlossaryTerm(current, remote, key, target.trim())
                }
                added + current
            }
        }
    }

    val heading = if (local) "本地术语表" else "原站术语表"
    ProfileDetailScreen(heading, c::back, actions = {
        GlossaryExportButton(c, ref, values, local || remote != null, local)
        if (local) AppIconButton({ importer.launch() }) { Icon(Icons.Outlined.FileOpen, "导入本地术语表") }
        if (!local) AppIconButton({ revision++ }, enabled = !loading && !busy) { Icon(Icons.Outlined.Refresh, "刷新原站术语表") }
        if (local || canPublish && remote != null) AppIconButton({ editing = "" }) { Icon(Icons.Outlined.Add, "添加词条") }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val missing = remember(localTerms) { localTerms.values.count { it.translation.isNullOrBlank() } }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val stacked = maxWidth < 320.dp * LocalDensity.current.fontScale
                ProfileDetailList(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        GlossaryHeading(bookLabel, buildList {
                            if (loading) add("正在读取…")
                            if (local || remote != null) add("${values.size} 个词条")
                            if (local && missing > 0) add("$missing 个待补译")
                            if (!local && remoteEdits.isNotEmpty()) add("${remoteEdits.size} 项修改待提交")
                        }.joinToString(" · "), if (local) Icons.Outlined.Bookmarks else Icons.Outlined.CloudQueue)
                    }
                    if (!local) item {
                        AppTextButton({ c.openLink(GLOSSARY_GUIDE) }) { Text("原站术语表使用指南") }
                    }
                    error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
                    item {
                        AppTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                            trailingIcon = searchClearIcon(query, { query = "" }),
                            leadingIcon = { Icon(Icons.Outlined.Search, null) }, label = { Text("查找原文或译名") })
                    }
                    if (visible.isEmpty() && (local || remote != null || !loading && error == null)) item {
                        val empty = search.isBlank()
                        ProfileEmptyState(if (empty) "暂无词条" else "没有匹配的词条",
                            if (empty && local) "可从阅读选文添加" else null, Icons.Outlined.Translate)
                    }
                    if (visible.isNotEmpty() && !stacked) item { GlossaryColumnLabels(local || canPublish) }
                    items(visible, key = { it.first }) { (source, target) ->
                        GlossaryEntryRow(source, target, stacked, local, local || canPublish,
                            pending = !local && source in remoteEdits, onEdit = { editing = source }, onRemove = {
                                if (local) c.action { modifyLocal { it - source } }
                                else {
                                    if (target == null) c.store.update { current ->
                                        val legacy = current.glossaryDrafts[ref.key].orEmpty()
                                        if (legacy[source]?.translation == null) current.withGlossaryDrafts(ref, legacy - source) else current
                                    }
                                    remoteEditsJson = appJson.encodeToString(
                                        if (remote?.containsKey(source) == true && target != null)
                                            remoteEdits + (source to stageGlossaryTerm(remoteEdits, remote, source, null))
                                        else remoteEdits - source)
                                }
                            })
                    }
                }
            }
            if (canPublish && entries.isNotEmpty()) AppButton(::startReview, enabled = !busy,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Icon(Icons.Outlined.CloudSync, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (local) "比较并更新原站术语表" else "核对原站修改")
            }
        }
    }
    editing?.let { old ->
        GlossaryTermDialog(old, values[old].orEmpty(), entries, if (local) null else remote, bookLabel,
            onDismiss = { editing = null }, onSave = { source, target ->
                if (local) c.action {
                    modifyLocal { current ->
                        (if (old == source) current else current - old) + (source to stageGlossaryTerm(current, remote, source, target))
                    }
                    editing = null
                } else {
                    val next = remoteEdits.toMutableMap()
                    if (old.isNotEmpty() && old != source) {
                        if (remote?.containsKey(old) == true) next[old] = stageGlossaryTerm(next, remote, old, null)
                        else next.remove(old)
                    }
                    next[source] = stageGlossaryTerm(next, remote, source, target)
                    remoteEditsJson = appJson.encodeToString(next)
                    editing = null
                }
            }, dialogTitle = if (old.isEmpty()) "添加词条" else "编辑词条",
            confirmLabel = if (local) "保存" else "确认修改")
    }
}

@Composable private fun GlossaryExportButton(c: AppController, ref: BookRef, terms: Map<String, String?>, enabled: Boolean, local: Boolean) {
    val exportFiles = remember(c.store) { PendingExportFiles(c.store.exportsDir) }
    var pendingExportId by rememberSaveable { mutableStateOf<String?>(null) }
    var preparingExport by remember { mutableStateOf(false) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val id = pendingExportId
        pendingExportId = null
        if(id == null) {
            if(uri != null) c.message("待导出术语表已不存在，请重新选择导出")
        } else c.action(if(uri != null) "术语表已导出" else null) {
            withContext(Dispatchers.IO) {
                val workContext = coroutineContext
                val destination: (() -> java.io.OutputStream?)? = uri?.let { target -> { c.app.contentResolver.openOutputStream(target) } }
                exportFiles.finish(id, destination) { workContext.ensureActive() }
            }
        }
    }

    AppIconButton(onClick = {
        val submittedData = terms.mapNotNull { (key, value) -> value?.let { key to it } }.toMap()
        if(enabled && !preparingExport && pendingExportId == null) {
            preparingExport = true
            c.action {
                var stagedId: String? = null
                var launched = false
                try {
                    withContext(Dispatchers.IO) {
                        val workContext = coroutineContext
                        val bytes = appJson.encodeToString(submittedData).toByteArray(Charsets.UTF_8)
                        stagedId = exportFiles.create(bytes) { workContext.ensureActive() }
                    }
                    pendingExportId = stagedId
                    exporter.launch("${ref.id}.${if (local) "local-" else ""}glossary.json")
                    launched = true
                } finally {
                    preparingExport = false
                    if(!launched) {
                        pendingExportId = null
                        stagedId?.let { id -> withContext(NonCancellable + Dispatchers.IO) { exportFiles.finish(id, null) } }
                    }
                }
            }
        }
    }, enabled = enabled && !preparingExport && pendingExportId == null) {
        Icon(Icons.Outlined.IosShare, if(preparingExport) "正在准备导出" else if(pendingExportId != null) "等待选择导出位置" else "导出 JSON")
    }

}
