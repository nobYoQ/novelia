package cc.novelia.app.ui.book

import cc.novelia.app.sharing.shareCard
import cc.novelia.app.ui.components.base.ContentShareButton

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.library.mountedVolumes
import cc.novelia.app.data.model.BookMedium
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.shelfMedium
import cc.novelia.app.files.downloads.deleteBookFiles
import cc.novelia.app.ui.components.base.AppDropdownMenu
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.ConfirmDialog
import cc.novelia.app.ui.components.base.EmptyState
import cc.novelia.app.ui.components.base.Screen
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.book.LocalSeriesTags
import cc.novelia.app.ui.components.book.rememberCustomBookCover
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.shelf.ContinueReadingOverlay

@Composable internal fun LocalSeriesScreen(c: AppController, ref: BookRef, onBack: () -> Unit) {
    val state by c.store.state.collectAsStateWithLifecycle()
    val keywordIndex by c.app.keywords.displayIndex.collectAsStateWithLifecycle()
    val parent = remember(state.books, ref) { state.books.firstOrNull { it.book.ref == ref } }
    val volumes = remember(state.books, parent) { parent?.let { state.mountedVolumes(it) }.orEmpty() }
    val target = rememberVolumeReadingTarget(volumes, state.positions)
    val editVolumes = { c.editLocalSeries(ref, startAtVolumes = true) }
    val read = {
        when {
            target != null -> c.read(target.first.ref, target.second.chapterId)
            volumes.isNotEmpty() -> c.book(volumes.first().book.ref)
            else -> editVolumes()
        }
    }
    val sources = rememberVolumeSources(state)
    val comic = parent?.book?.shelfMedium == BookMedium.Comic
    val volumeLabel = if (comic) "单话" else "分卷"
    var menu by remember(ref) { mutableStateOf(false) }
    var dissolving by rememberSaveable(ref.key) { mutableStateOf(false) }
    val cover = rememberCustomBookCover(ref)
    Screen(if (comic) "漫画总集" else "本地总集", onBack, actions = {
        if(parent != null) {
            ContentShareButton(null, parent.book.shareCard(parent.seriesDescription, cover?.file), "分享作品", c::share)
            AppTextButton({ c.editLocalSeries(ref) }) { Text("编辑总集") }
            Box {
                AppIconButton({ menu = true }) { Icon(Icons.Outlined.MoreVert, "更多操作") }
                AppDropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("解散总集") }, { menu = false; dissolving = true },
                        leadingIcon = { Icon(Icons.Outlined.RemoveCircleOutline, null) })
                }
            }
        }
    }) { padding ->
        val list = rememberLazyListState()
        // 封面和阅读卡片同属首项，只有整项滚出视口后才需要悬浮续读入口。
        val pastHeader by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 } }
        val floating = target?.takeIf { pastHeader }
        BookContentsList(list, floating != null, Modifier.padding(padding),
            listModifier = Modifier.testTag("local-series-detail"), button = { placement, _ ->
                ContinueReadingOverlay(floating, { book, position -> c.read(book.ref, position.chapterId) },
                    placement, expanded = false, tagPrefix = "volume-continue")
            }) {
            if(parent == null) item { EmptyState("总集已不在书架", "可以返回书架查看其他总集。") }
            else {
                item("header-${ref.key}") {
                    val summary = listOf(parent.book.authors.joinToString("、"), "${volumes.size} ${if (comic) "话" else "卷"}", parent.folder)
                        .filter(String::isNotBlank).joinToString(" · ")
                    BookHero(parent.book, summary, state, cover)
                    LocalSeriesReadingCard(volumes, target, volumeLabel, read)
                }
                val hasTags = parent.book.tags.any(String::isNotBlank)
                if(hasTags || parent.seriesDescription.isNotBlank()) item("intro-${ref.key}") {
                    BookIntroduction(parent.seriesDescription, language = null, hasTags = hasTags) {
                        LocalSeriesTags(parent.book.tags, keywordIndex.labels)
                    }
                }
                item("directory") { LocalSeriesDirectoryHeading(volumes.isEmpty(), volumeLabel, editVolumes) }
                mountedVolumeItems(c, state, volumes, sourceLabel = { sources[it.book.ref] ?: "本地导入" },
                    localSeries = true, currentVolume = target?.first?.ref)
            }
        }
    }
    if(parent != null && dissolving) {
        ConfirmDialog("解散总集？", "${volumeLabel}将回到书架，保留文件、封面和阅读进度。", { dissolving = false }, "解散总集") {
            c.action("总集已解散") { deleteBookFiles(c.app, setOf(ref)); onBack() }
        }
    }
}

@Composable private fun LocalSeriesDirectoryHeading(empty: Boolean, volumeLabel: String, onEdit: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        DetailDivider()
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DetailHeading("${volumeLabel}目录", Modifier.weight(1f))
            AppTextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(if(empty) "添加$volumeLabel" else "编辑$volumeLabel", style = MaterialTheme.typography.bodyMedium, fontSize = 13.sp)
            }
        }
        if(empty) Text("暂无$volumeLabel", Modifier.padding(vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
