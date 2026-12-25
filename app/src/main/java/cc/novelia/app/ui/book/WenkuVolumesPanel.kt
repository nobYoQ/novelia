@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.book

import cc.novelia.app.ui.components.base.AppListItem
import cc.novelia.app.ui.components.base.AppCheckbox
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.AppOutlinedButton
import cc.novelia.app.ui.components.base.AppFilledTonalButton
import cc.novelia.app.ui.components.base.AppIconButton
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.data.library.siteVolumeIds
import cc.novelia.app.data.library.wenkuVolumeFiles
import cc.novelia.app.data.library.withMountedVolumes
import cc.novelia.app.data.model.JapaneseVolume
import cc.novelia.app.ui.shelf.WenkuVolumeManager
import cc.novelia.app.ui.shelf.WenkuSiteOrderActions
import cc.novelia.app.files.downloads.downloadedVolumeForReading
import cc.novelia.app.data.network.encodeSegment
import cc.novelia.app.ui.components.book.BookRow
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.ui.components.base.AppSheet
import cc.novelia.app.ui.components.base.EmptyState
import cc.novelia.app.ui.components.base.MenuRow
import cc.novelia.app.ui.components.base.SectionTitle
import cc.novelia.app.ui.components.media.IllustrationViewer
import cc.novelia.app.ui.downloads.DownloadSheet
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion

@Composable internal fun WenkuVolumesPanel(
    c: AppController, book: BookCard, detail: WenkuDetail?, uploadBusy: Boolean,
    onUpload: () -> Unit, onRefresh: () -> Unit,
) {
    val profile by c.session.profile.collectAsStateWithLifecycle()
    val library by c.store.state.collectAsStateWithLifecycle()
    val files = remember(library.books, library.downloadLinks, library.downloads, book.ref) { library.wenkuVolumeFiles(book.ref) }
    val parent = remember(library.books, book.ref) { library.books.firstOrNull { it.book.ref == book.ref } }
    val sources = rememberVolumeSources(library)
    var managing by rememberSaveable(book.ref.key) { mutableStateOf(false) }
    val translated = remember(detail) { detail?.volumeJp.orEmpty().associateBy { it.volumeId } }
    val account = profile?.username
    var selectingMounted by rememberSaveable(book.ref.key) { mutableStateOf(false) }
    var selecting by rememberSaveable(book.ref.key, account) { mutableStateOf(false) }
    var selection by rememberSaveable(book.ref.key, account) { mutableStateOf(emptyList<String>()) }
    var download by remember(book.ref.key, account) { mutableStateOf(emptyList<String>()) }
    var expandedCover by remember(book.ref.key) { mutableStateOf<String?>(null) }
    val available = remember(translated) {
        translated.values.filter { it.complete }.map { it.volumeId }
    }
    val selected = available.filter { it in selection }
    val reducedMotion = appReducedMotion()
    val orderedVolumes = remember(translated) { translated.siteOrder() }
    val volumeRow = wenkuFileRow(c, book.ref, files.downloadedIds, selecting, selected,
        onSelect = { id, checked -> selection = if(checked) selection + id else selection - id },
        onDownload = { download = listOf(it) })
    LaunchedEffect(translated, available) {
        selection = selection.filter { it in available }
        if(translated.isEmpty()) selecting = false
    }
    BackHandler(selecting) { selecting = false; selection = emptyList() }
    val siteVolumes = remember(orderedVolumes, files.downloadedIds, selecting) {
        if(selecting) orderedVolumes else orderedVolumes.filterNot { it.volumeId in files.downloadedIds }
    }
    val localHeading = when {
        files.downloadedIds.isNotEmpty() -> "本书已下载"
        files.other.isNotEmpty() -> "其他挂载分卷"
        else -> null
    }
    val heading = localHeading ?: if(siteVolumes.isNotEmpty()) "原站译文分卷" else "分卷目录"
    if(selectingMounted) {
        MountedVolumeSelection(c, book, library, files, sources) { selectingMounted = false }
        return
    }
    Column {
        if(!selecting) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            if(parent != null) AppTextButton({ managing = true }) { Text("管理挂载") }
            if(files.mounted.isNotEmpty()) {
                WenkuSiteOrderActions(c, book.ref.key, detail, compact = true)
                AppTextButton({ selectingMounted = true }) { Text("多选挂载") }
            }
            if(translated.isNotEmpty()) AppTextButton({ selecting = true }, enabled = available.isNotEmpty()) { Text("批量下载") }
        }
        if(selecting) {
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("已选 ${selected.size} 卷", Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelLarge)
                AppTextButton({ selecting = false; selection = emptyList() }) { Text("取消") }
                val allSelected = available.isNotEmpty() && selected.size == available.size
                AppTextButton(onClick = { selection = if(allSelected) emptyList() else available }, enabled = available.isNotEmpty()) {
                    Text(if(allSelected) "取消全选" else "全选")
                }
                AppFilledTonalButton(onClick = { download = selected }, enabled = selected.isNotEmpty(), modifier = Modifier.testTag("wenku-batch-download")) {
                    Icon(Icons.Outlined.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("下载所选（${selected.size}）")
                }
            }
        }
        VolumeList(c, library, files.mounted, "wenku-volume-list", Modifier.weight(1f), showContinue = !selecting) {
            if(!selecting && (localHeading != null || parent != null || translated.isNotEmpty())) item("volume-heading") {
                SectionTitle(heading)
            }
            if(!selecting) {
                mountedVolumeItems(c, library, files.own, sourceLabel = { volume ->
                    files.sourceIds.getValue(volume.book.ref).filter { it != volume.book.title }.joinToString("、").ifBlank { null }
                }, action = { volume ->
                    val ids = files.sourceIds.getValue(volume.book.ref).filter { it in available }
                    if(ids.isNotEmpty()) AppIconButton({ download = ids }) { Icon(Icons.Outlined.Download, "重新下载分卷") }
                })
                items(files.unmountedDownloadIds.toList(), key = { "download-$it" }) { id -> volumeRow(id, translated[id]) }
                if(files.other.isNotEmpty() && files.downloadedIds.isNotEmpty()) item { SectionTitle("其他挂载分卷") }
                mountedVolumeItems(c, library, files.other, sourceLabel = { sources[it.book.ref] ?: "本地导入" })
            }
            if(siteVolumes.isNotEmpty() && (selecting || localHeading != null)) item { SectionTitle("原站译文分卷") }
            items(siteVolumes, key = { "jp-${it.volumeId}" }, contentType = { "translated-volume" }) { volume ->
                volumeRow(volume.volumeId, volume)
            }
            if(detail == null) {
                if(files.downloadedIds.isEmpty() && files.other.isEmpty()) item {
                    Text("本机暂无分卷", Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
                }
                return@VolumeList
            }
            if(profile == null) item { EmptyState("登录后查看文库文件", action = "登录", onAction = { c.go("login") }) }
            if(detail.volumeZh.isNotEmpty() && profile?.role == "admin") item { SectionTitle("中文文件") }
            if(profile?.role == "admin") chineseVolumeItems(c, book.ref, detail.volumeZh)
            if(detail.volumes.isNotEmpty()) item { SectionTitle("出版卷目") }
            items(detail.volumes, key = { "published-${it.asin}" }, contentType = { "book" }) { volume ->
                BookRow(BookCard(book.ref, volume.titleZh ?: volume.title, volume.title, volume.cover, volume.publisher.orEmpty()), {
                    expandedCover = volume.coverHires?.takeIf(String::isNotBlank) ?: volume.cover?.takeIf(String::isNotBlank)
                },
                    modifier = if(reducedMotion) Modifier else Modifier.animateItem(fadeInSpec = tween(AppMotion.Release), placementSpec = tween(AppMotion.Standard), fadeOutSpec = tween(AppMotion.Exit)),
                    showReadingProgress = false, showBookMetadata = false, useCustomCover = false)
            }
            if(profile?.canEdit == true) item {
                AppOutlinedButton(onClick = onUpload, enabled = !uploadBusy, modifier = Modifier.fillMaxWidth().padding(20.dp)) { Text(if(uploadBusy) "正在上传…" else "上传日文分卷") }
            }
            if(files.downloadedIds.isEmpty() && files.other.isEmpty() && detail.volumes.isEmpty() && detail.volumeZh.isEmpty() && translated.isEmpty() && profile != null) item {
                EmptyState("暂时没有可用分卷", action = "刷新", onAction = onRefresh)
            }
        }
    }
    if(managing && parent != null) WenkuVolumeManager(parent, library.books, { managing = false }) { keys ->
        c.action { c.store.update { it.withMountedVolumes(parent.book.ref.key, keys) }; managing = false }
    }
    if(download.isNotEmpty()) DownloadSheet(c, book, download, onQueued = { selecting = false; selection = emptyList() }) { download = emptyList() }
    expandedCover?.let { IllustrationViewer(it, imageLabel = "封面") { expandedCover = null } }
}

private fun LazyListScope.chineseVolumeItems(c: AppController, ref: BookRef, volumes: List<String>) {
    items(volumes, key = { "zh-$it" }, contentType = { "chinese-volume" }) { name ->
        MenuRow(name, Icons.AutoMirrored.Outlined.OpenInNew, { c.external("https://n.novelia.cc/files-wenku/${ref.id}/${encodeSegment(name)}") })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun WenkuChineseSheet(c: AppController, ref: BookRef, volumes: List<String>, dismiss: () -> Unit) {
    AppSheet(dismiss) {
        SectionTitle("中文文件")
        AppLazyColumn(fillHeight = false) { chineseVolumeItems(c, ref, volumes) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun WenkuJapaneseSheet(c: AppController, book: BookCard, volumes: List<JapaneseVolume>, dismiss: () -> Unit) {
    val library by c.store.state.collectAsStateWithLifecycle()
    val profile by c.session.profile.collectAsStateWithLifecycle()
    val files = remember(library.books, library.downloadLinks, library.downloads, book.ref) { library.wenkuVolumeFiles(book.ref) }
    val ordered = remember(volumes) { volumes.associateBy { it.volumeId }.siteOrder() }
    var download by remember(book.ref, profile?.username) { mutableStateOf<String?>(null) }
    val row = wenkuFileRow(c, book.ref, files.downloadedIds, onDownload = { download = it })
    AppSheet(dismiss) {
        SectionTitle("日文分卷")
        AppLazyColumn(fillHeight = false) {
            items(ordered, key = { it.volumeId }) { row(it.volumeId, it) }
        }
    }
    download?.let { DownloadSheet(c, book, listOf(it), onQueued = dismiss) { download = null } }
}

private val JapaneseVolume.complete get() = total > 0 && maxOf(sakura, gpt, youdao) >= total

private fun Map<String, JapaneseVolume>.siteOrder(): List<JapaneseVolume> =
    siteVolumeIds(keys.map { "jp:$it" }).map { getValue(it.removePrefix("jp:")) }

// 分卷页和简介里的文件列表共用打开、下载和可用性判断，批量选择只在分卷页开启。
@Composable private fun wenkuFileRow(
    c: AppController, ref: BookRef, downloaded: Set<String>, selecting: Boolean = false,
    selected: List<String> = emptyList(), onSelect: (String, Boolean) -> Unit = { _, _ -> },
    onDownload: (String) -> Unit,
): @Composable LazyItemScope.(String, JapaneseVolume?) -> Unit {
    var opening by remember(ref) { mutableStateOf(false) }
    val reducedMotion = appReducedMotion()
    return { id, volume ->
        WenkuFileRow(id, volume, volume?.complete == true, id in downloaded, selecting, id in selected, opening,
            reducedMotion, onSelect = { onSelect(id, it) }, onRead = {
                if(!opening) {
                    opening = true
                    c.action {
                        try { c.book(downloadedVolumeForReading(c.app, ref, id)) }
                        finally { opening = false }
                    }
                }
            }, onDownload = { onDownload(id) })
    }
}

@Composable private fun LazyItemScope.WenkuFileRow(
    id: String, volume: JapaneseVolume?, complete: Boolean, readable: Boolean,
    selecting: Boolean, checked: Boolean, opening: Boolean, reducedMotion: Boolean,
    onSelect: (Boolean) -> Unit, onRead: () -> Unit, onDownload: () -> Unit,
) {
    val motion = if(reducedMotion) Modifier else Modifier.animateItem(fadeInSpec = tween(AppMotion.Release), placementSpec = tween(AppMotion.Standard), fadeOutSpec = tween(AppMotion.Exit))
    AppListItem(
        headlineContent = { Text(id, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(listOfNotNull(volume?.let { "Sakura ${it.sakura} · GPT ${it.gpt} · 有道 ${it.youdao} / ${it.total}" },
            if(readable) "已下载" else if(!complete) "译文尚未完成" else null).joinToString(" · ")) },
        trailingContent = {
            if(selecting) AppCheckbox(checked, onCheckedChange = null, enabled = complete)
            else Row {
                if(readable) AppIconButton(onClick = onRead, enabled = !opening) {
                    Icon(Icons.AutoMirrored.Outlined.MenuBook, "阅读分卷")
                }
                if(volume != null) AppIconButton(onClick = onDownload, enabled = complete && !opening) { Icon(Icons.Outlined.Download, if(complete) "下载分卷" else "译文尚未完成") }
            }
        },
        modifier = motion.testTag("wenku-volume-$id").then(if(selecting) Modifier.toggleable(checked, enabled = complete, role = Role.Checkbox) { onSelect(it) } else Modifier.clickable(enabled = !opening && (readable || complete), onClickLabel = if(readable) "阅读分卷" else "下载分卷") {
            if(readable) onRead() else onDownload()
        }),
    )
}
