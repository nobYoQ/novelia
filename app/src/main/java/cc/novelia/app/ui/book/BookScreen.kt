@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.book

import cc.novelia.app.data.model.translatedTitleLanguage
import cc.novelia.app.ui.components.base.AppTextField
import cc.novelia.app.ui.theme.appControlShape
import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.components.base.AppListItem
import cc.novelia.app.ui.components.base.AppPageTabs

import cc.novelia.app.ui.components.base.AppButton
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.documents.DocumentPickerFallback
import cc.novelia.app.ui.components.documents.DocumentPickerTypes
import cc.novelia.app.ui.components.documents.rememberOpenDocumentPicker
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import cc.novelia.app.ui.components.base.AppHorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.SavedStateHandle
import cc.novelia.app.data.catalog.BookLinks
import cc.novelia.app.data.catalog.providers
import cc.novelia.app.data.images.CustomBookCover
import cc.novelia.app.data.library.ReadingDestination
import cc.novelia.app.data.library.glossaryOwner
import cc.novelia.app.data.library.localGlossaryBooks
import cc.novelia.app.data.library.readingDestination
import cc.novelia.app.data.library.resumeDestination
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookMedium
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.formatReadingTime
import cc.novelia.app.data.model.navigationChapterId
import cc.novelia.app.ui.reader.readerTocSnapshot
import cc.novelia.app.data.model.readingTimeKeys
import cc.novelia.app.data.model.reverseTocSiblings
import cc.novelia.app.data.model.shelfMedium
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.ui.community.NovelCommentsPanel
import cc.novelia.app.ui.components.base.AppAlertDialog
import cc.novelia.app.ui.components.base.AppDropdownMenu
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.ui.components.base.AsyncContent
import cc.novelia.app.ui.components.base.CachedAsyncContent
import cc.novelia.app.ui.components.base.ContentShareButton
import cc.novelia.app.sharing.ShareCard
import cc.novelia.app.sharing.shareCard
import cc.novelia.app.ui.components.book.BookCover
import cc.novelia.app.ui.components.base.EmptyState
import cc.novelia.app.ui.components.base.MenuRow
import cc.novelia.app.ui.components.media.MetaParagraph
import cc.novelia.app.ui.components.media.IllustrationViewer
import cc.novelia.app.ui.components.base.Screen
import cc.novelia.app.ui.components.base.SectionTitle
import cc.novelia.app.ui.components.book.TagList
import cc.novelia.app.ui.components.base.displayDate
import cc.novelia.app.ui.components.documents.readDocument
import cc.novelia.app.ui.components.base.rememberDebouncedQuery
import cc.novelia.app.ui.components.book.cachedChapterSnapshot
import cc.novelia.app.ui.components.book.CachedChapterStatus
import cc.novelia.app.ui.components.book.ChapterOrderButton
import cc.novelia.app.ui.components.book.ChapterStatus
import cc.novelia.app.ui.components.book.rememberChapterCacheActions
import cc.novelia.app.ui.downloads.DownloadSheet
import cc.novelia.app.ui.markdown.format
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.navigation.contentsChapterKey
import cc.novelia.app.ui.reader.CachedChapterList
import cc.novelia.app.ui.reader.rememberCachedChapterList
import cc.novelia.app.ui.reader.comic.ComicChapterCover
import cc.novelia.app.ui.shelf.FavoriteSheet
import cc.novelia.app.ui.shelf.ContinueReadingOverlay
import cc.novelia.app.ui.components.book.LocalBookListPresentation
import cc.novelia.app.ui.shelf.bookFavoriteState
import cc.novelia.app.ui.shelf.WenkuSiteOrderActions
import cc.novelia.app.data.library.withCloudReadingMetadata
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.LocalThemePreset
import cc.novelia.app.ui.theme.wallpaperCardColor
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.motionClickable
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext

@Composable fun BookScreen(c: AppController, ref: BookRef, onBack: () -> Unit = c::back, navigationState: SavedStateHandle? = null,
    startAtContents: Boolean = false) {
    if(ref.isLocalSeries) {
        LocalSeriesScreen(c, ref, onBack)
        return
    }
    val contentsKey = contentsChapterKey(ref)
    val locateChapter = navigationState?.getStateFlow<String?>(contentsKey, null)?.collectAsStateWithLifecycle()?.value
    var tab by rememberSaveable(ref.key) { mutableIntStateOf(if(startAtContents || locateChapter != null) 1 else 0) }
    LaunchedEffect(locateChapter) { if(locateChapter != null) tab = 1 }
    val onLocated: () -> Unit = { navigationState?.set<String?>(contentsKey, null) }
    fun read(chapter: String, fragment: String? = null) = c.read(ref, chapter, fragment, fromBookDetails = true)
    if(ref.isLocal) {
        LocalBookDetailScreen(c, ref, onBack, tab, { tab = it }, locateChapter, onLocated, ::read)
        return
    }
    var menu by remember { mutableStateOf(false) }; var favorite by remember { mutableStateOf<Pair<BookCard, Boolean>?>(null) }; var download by remember { mutableStateOf<BookCard?>(null) }; var version by remember { mutableIntStateOf(0) }
    val state by c.store.state.collectAsStateWithLifecycle(); val profile by c.session.profile.collectAsStateWithLifecycle()
    val localSaved = remember(state.books, ref) { state.books.firstOrNull { it.book.ref == ref } }
    val favoritePresentation = LocalBookListPresentation.current
    val cloudFolders = favoritePresentation.cloudFolders?.takeIf { favoritePresentation.account == profile?.username }
    val cacheGeneration by c.store.cacheGeneration.collectAsStateWithLifecycle()
    val cacheActions = rememberChapterCacheActions(c)
    val detailKey = c.detailKey(if(ref.isWenku) "wenku/${ref.id}" else "novel/${ref.key}").copy(generation = cacheGeneration)
    var showingOfflineDetail by remember(detailKey) { mutableStateOf(false) }
    var missingSavedDetail by remember(detailKey) { mutableStateOf(false) }
    val cachedChapters = if(missingSavedDetail) rememberCachedChapterList(c, ref) else null
    var linkedWenkuId by remember(detailKey) { mutableStateOf<String?>(null) }
    val coverActions = rememberBookCoverActions(c, ref, linkedWenkuId)
    var shareCard by remember(detailKey) { mutableStateOf<ShareCard?>(null) }
    val refreshKey = version
    LaunchedEffect(ref, profile?.username) { favorite = null }
    var progressChoice by remember { mutableStateOf<Pair<ReadingDestination, ReadingDestination>?>(null) }
    var uploadBusy by remember { mutableStateOf(false) }
    val uploader = rememberOpenDocumentPicker(DocumentPickerTypes.Volumes) { uri -> uri?.let { c.action("分卷上传完成") { uploadBusy = true; try { withContext(Dispatchers.IO) { val (name, bytes) = readDocument(c, it); require(name.substringAfterLast('.').lowercase() in listOf("epub", "txt") && bytes.size <= 40 * 1024 * 1024) { "文库上传支持不超过 40 MB 的 EPUB / TXT" }; val file = File(c.app.cacheDir, "upload-${System.nanoTime()}"); try { file.writeBytes(bytes); c.api.uploadVolume(ref, name, file) } finally { file.delete() } }; version++ } finally { uploadBusy = false } } } }
    Screen(if(ref.isWenku) "文库详情" else "作品详情", onBack, actions = {
        ContentShareButton(ref.url, shareCard, "分享作品", c::share)
        Box { AppIconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "更多操作") }; AppDropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text("刷新资料") }, { version++; menu = false }, leadingIcon = { Icon(Icons.Outlined.Refresh, null) })
            if(!ref.isWenku) DropdownMenuItem({ Text("清理本书章节缓存") }, { menu = false; cacheActions.request(ref) },
                enabled = !cacheActions.busy, leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) })
            DropdownMenuItem({ Text("本地术语表") }, { c.openLocalGlossary(ref, shareCard?.title); menu = false }, leadingIcon = { Icon(Icons.Outlined.Bookmarks, null) })
            DropdownMenuItem({ Text("原站术语表") }, { c.go("glossary/${ref.key}"); menu = false }, leadingIcon = { Icon(Icons.Outlined.Translate, null) })
            BookCoverMenuItems(coverActions) { menu = false }
            DropdownMenuItem({ Text("编辑书籍信息") }, { c.requireLogin { c.go("edit/${ref.key}") }; menu = false }, leadingIcon = { Icon(Icons.Outlined.Edit, null) })
            DropdownMenuItem({ Text("在原站打开") }, { c.external(ref.url); menu = false }, leadingIcon = { Icon(Icons.Outlined.OpenInNew, null) })
            BookLinks.source(ref)?.let { url -> DropdownMenuItem({ Text("打开书源") }, { c.external(url); menu = false }) }
            DropdownMenuItem({ Text("屏蔽这本书") }, { c.store.update { it.copy(blockedBooks = it.blockedBooks + ref.key) }; c.message("已从发现列表中屏蔽"); menu = false }, leadingIcon = { Icon(Icons.Outlined.Block, null) })
        } }
    }) { padding ->
        if(ref.isWenku) WenkuDetailContent(c, detailKey, version, localSaved != null, Modifier.padding(padding)) { detail ->
            val book = remember(detail, ref, localSaved?.book) { detail?.card(ref) ?: localSaved?.book } ?: return@WenkuDetailContent
            DisposableEffect(detailKey, book, detail, coverActions.cover) {
                shareCard = book.shareCard(detail?.introduction.orEmpty(), coverActions.cover?.file)
                onDispose { shareCard = null }
            }
            val favoriteState = bookFavoriteState(ref, localSaved != null, detail?.favored, profile?.username, state.pending,
                localFolderName = localSaved?.folder, cloudFolders = cloudFolders)
            val relatedWebRefs = remember(detail?.webIds) {
                detail?.webIds.orEmpty().map { BookRef.fromKey(it.trim()) }
                    .filter { it.provider.isNotBlank() && it.id.isNotBlank() && !it.isWenku && !it.isLocal }
                    .distinct()
            }
            var relatedWeb by rememberSaveable(ref.key) { mutableStateOf(false) }
            val refresh: () -> Unit = { version++ }
            AdaptiveBookDetail(tab, { tab = it }, listOf("简介", "分卷", "讨论"), rememberSaveableStateHolder()) { panel ->
                    when(panel) {
                        0 -> AppLazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                            if(detail == null) {
                                item { BookHero(book, "本机书架资料", state, coverActions.cover) }
                                if(book.tags.isNotEmpty()) item { TagList(book.tags, c) }
                                return@AppLazyColumn
                            }
                            item { BookHero(book, "${detail.level} · ${detail.volumes.size} 卷", state, coverActions.cover) {
                                BookFavoriteActions(favoriteState, { favorite = book to false }, { favorite = book to true },
                                    onRelatedWeb = if(relatedWebRefs.isEmpty()) null else ({ relatedWeb = true }))
                            } }
                            detail.latestPublishAt?.takeIf { it > 0 }?.let { item { MetaParagraph("最近出版", displayDate(it)) } }
                            item { MetaParagraph("简介", detail.introduction) }
                            item { TagList(detail.keywords, c) }
                            if(state.books.any { it.parentWenkuKey == ref.key }) item { WenkuSiteOrderActions(c, ref.key) }
                            item { WenkuPublicationInfo(detail) { name ->
                                c.store.rememberSearch(name)
                                c.go("discover?query=${android.net.Uri.encode(name)}&category=2")
                            } }
                            detail.authors.filter(String::isNotBlank).forEach { author -> item {
                                MenuRow("屏蔽作者：$author", "在发现列表中隐藏这位作者的作品", Icons.Outlined.PersonOff, {
                                    c.store.update { it.copy(blockedAuthors = it.blockedAuthors + author.trim()) }; c.message("已屏蔽作者 $author")
                                })
                            } }
                            if(detail.volumeJp.isNotEmpty() || detail.volumeZh.isNotEmpty()) item { MetaParagraph("译文情况", "中文文件 ${detail.volumeZh.size} 卷 · 日文分卷 ${detail.volumeJp.size} 卷\nSakura ${detail.volumeJp.sumOf { it.sakura }} · GPT ${detail.volumeJp.sumOf { it.gpt }} · 有道 ${detail.volumeJp.sumOf { it.youdao }} / ${detail.volumeJp.sumOf { it.total }}") }
                        }
                        1 -> WenkuVolumesPanel(c, book, detail, uploadBusy,
                            onUpload = uploader.launch, onRefresh = refresh,
                            pickerFallback = { if(detail != null) DocumentPickerFallback(uploader, enabled = !uploadBusy) })
                        2 -> NovelCommentsPanel(c, "wenku-${ref.id}")
                    }
            }
            if(relatedWeb && relatedWebRefs.isNotEmpty()) RelatedWebNovelsSheet(
                refs = relatedWebRefs, requestKey = detailKey,
                loadTitle = { webRef ->
                    c.session.ensureCurrent(detailKey.binding)
                    c.detail<WebDetail>("novel/${webRef.key}").title.also { c.session.ensureCurrent(detailKey.binding) }
                },
                onOpen = { webRef -> relatedWeb = false; c.book(webRef) },
                onDismiss = { relatedWeb = false },
            )
        } else CachedAsyncContent(c.uiResults.webDetails, detailKey, refreshKey = refreshKey,
            loadInitialResult = { c.offlineBookDetail(ref, detailKey.binding, detailKey.generation).also {
                showingOfflineDetail = it != null
                missingSavedDetail = it == null
            } },
            onLoaded = { showingOfflineDetail = false; missingSavedDetail = false },
            unavailableContent = if(cachedChapters.isNullOrEmpty()) null else { loading, retry ->
                CachedChapterList(c, ref, cachedChapters, retry = retry.takeUnless { loading }) { read(it) }
            },
            load = { c.detail<WebDetail>("novel/${ref.key}", forceNetwork = version > 0 || c.uiResults.webDetails.snapshot(detailKey) != null) },
            modifier = Modifier.padding(padding), validate = { c.session.ensureCurrent(detailKey.binding) }, revealContent = true) { detail, _ ->
            val book = remember(detail, ref, profile?.username) { detail.card(ref, profile?.username) }
            DisposableEffect(detailKey, detail.wenkuId) {
                linkedWenkuId = detail.wenkuId?.trim()?.takeIf(String::isNotEmpty)
                onDispose { linkedWenkuId = null }
            }
            DisposableEffect(detailKey, detail, coverActions.cover) {
                shareCard = book.shareCard(detail.introductionZh?.takeIf(String::isNotBlank) ?: detail.introductionJp.orEmpty(), coverActions.cover?.file)
                onDispose { shareCard = null }
            }
            LaunchedEffect(book, detail, showingOfflineDetail) {
                if(showingOfflineDetail) return@LaunchedEffect
                c.store.update { it.withCloudReadingMetadata(listOf(book), c.session.profile.value?.username) }
                withContext(Dispatchers.IO) {
                    c.session.ensureCurrent(detailKey.binding)
                    c.store.withCacheGeneration(detailKey.generation) {
                        runCatching { c.store.registerCachedChapters(ref, detail, detailKey.binding.cacheAccount) }
                    }
                }
            }
            val favoriteState = bookFavoriteState(ref, localSaved != null, detail.favored, profile?.username, state.pending,
                localFolderName = localSaved?.folder, cloudFolders = cloudFolders)
            val chapterCount = remember(detail.toc) { detail.toc.count { it.chapterId != null } }
            val cachedWithoutToc = if(chapterCount == 0) rememberCachedChapterList(c, ref) else null
            val directoryTab = if(cachedWithoutToc.isNullOrEmpty()) "目录 $chapterCount" else "本机已缓存 ${cachedWithoutToc.size}"
            val refresh: () -> Unit = { version++ }
            val tabState = rememberSaveableStateHolder()
            val localDestination = remember(detail.toc, state.positions[ref.key]?.chapterId) { readingDestination(detail.toc, state.positions[ref.key]?.chapterId) }
            val cloudDestination = remember(detail.toc, detail.lastReadChapterId) { readingDestination(detail.toc, detail.lastReadChapterId) }
            val destination = remember(detail.toc, localDestination, cloudDestination) { resumeDestination(detail.toc, localDestination?.chapterId, cloudDestination?.chapterId) }
            val start = destination?.chapterId
            val continuing = localDestination != null || cloudDestination != null
            val continueReading: () -> Unit = { start?.let { if(localDestination != null && cloudDestination != null && localDestination.chapterId != cloudDestination.chapterId) progressChoice = localDestination to cloudDestination else read(it) } }
            AdaptiveBookDetail(tab, { tab = it }, listOf("简介", directoryTab, "讨论"), tabState) { panel ->
                    when(panel) {
                        0 -> AppLazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            item { BookHero(book, listOfNotNull(detail.type.takeIf(String::isNotBlank), providers[ref.provider],
                                "离线资料".takeIf { showingOfflineDetail }).joinToString(" · "), state, coverActions.cover, bottomPadding = 0.dp) }
                            item { BookReadingActions(destination, continuing,
                                favoriteState = favoriteState, onLocalFavorite = { favorite = book to false }, onCloudFavorite = { favorite = book to true },
                                onRead = continueReading,
                                onDownload = { download = book }) }
                            item { BookUpdateSummary(detail) { id -> read(id) } }
                            if(!continuing && (state.positions.containsKey(ref.key) || detail.lastReadChapterId != null)) item { Text("原进度章节已不在目录中，将从第一章开始。", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            item { FlowRow(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("${book.total} 章", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                BookCharacterCount(detail.totalCharacters)
                                Text("${detail.visited} 浏览", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } }
                            item { MetaParagraph("简介", detail.introductionZh?.takeIf(String::isNotBlank) ?: detail.introductionJp, translatedTitleLanguage(detail.introductionZh)) }
                            item { TagList(detail.keywords + detail.attentions, c) }
                            item { SectionTitle("作者"); detail.authors.filter { it.name.isNotBlank() }.forEach { author ->
                                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AppTextButton(onClick = { c.go("discover?query=${android.net.Uri.encode(author.name)}") }, Modifier.weight(1f)) { Text(author.name) }
                                    AppIconButton(onClick = { c.store.update { it.copy(blockedAuthors = it.blockedAuthors + author.name.trim()) }; c.message("已屏蔽作者 ${author.name}") }) {
                                        Icon(Icons.Outlined.PersonOff, "屏蔽作者 ${author.name}")
                                    }
                                }
                            } }
                            item { MetaParagraph("译文进度", "原文 ${detail.jp} · Sakura ${detail.sakura} · GPT ${detail.gpt} · 有道 ${detail.youdao}") }
                            detail.wenkuId?.let { id -> item { MenuRow("关联文库版", "查看分卷与出版信息", Icons.Outlined.LibraryBooks, { c.book(BookRef("wenku", id)) }) } }
                            item { AppTextButton(onClick = refresh, Modifier.fillMaxWidth()) { Text("刷新书籍资料") } }
                        }
                        1 -> {
                            if(!cachedWithoutToc.isNullOrEmpty()) CachedChapterList(c, ref, cachedWithoutToc, retry = refresh) { read(it) }
                            else TocPanel(c, ref, detail.toc, start, onContinue = continueReading, detail = detail, hasReadingProgress = continuing,
                                continueCard = destination?.let { book to it.title.ifBlank { "第 ${it.number} 章" } },
                                locateChapter = locateChapter, onLocated = onLocated) { id -> read(id) }
                        }
                        2 -> NovelCommentsPanel(c, "web-${ref.provider}-${ref.id}")
                    }
            }
        }
    }
    favorite?.let { (book, cloud) -> FavoriteSheet(c, book, initialCloud = cloud) { favorite = null } }
    download?.let { book -> DownloadSheet(c, book, emptyList()) { download = null } }
    progressChoice?.let { (localChapter, cloudChapter) -> AppAlertDialog(onDismissRequest = { progressChoice = null }, title = { Text("选择继续阅读的位置") }, text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("本机与原站记录的章节不同，请选择这次从哪里继续。"); Text("本机：${localChapter.label}"); Text("原站：${cloudChapter.label}") } }, confirmButton = { AppTextButton(onClick = { progressChoice = null; read(cloudChapter.chapterId) }) { Text("原站进度") } }, dismissButton = { AppTextButton(onClick = { progressChoice = null; read(localChapter.chapterId) }) { Text("本机进度") } }) }
}
@Composable private fun LocalBookDetailScreen(c: AppController, ref: BookRef, onBack: () -> Unit, tab: Int, onTab: (Int) -> Unit,
    locateChapter: String?, onLocated: () -> Unit, onRead: (String, String?) -> Unit) {
    val state by c.store.state.collectAsStateWithLifecycle()
    val coverActions = rememberBookCoverActions(c, ref)
    var menu by remember(ref) { mutableStateOf(false) }
    var localCard by remember(ref) { mutableStateOf<ShareCard?>(null) }
    Screen("本地书籍", onBack, actions = {
        ContentShareButton(localCard?.url, localCard, "分享作品", c::share)
        Box {
            AppIconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "更多操作") }
            AppDropdownMenu(menu, { menu = false }) { BookCoverMenuItems(coverActions) { menu = false } }
        }
    }) { padding ->
        AsyncContent(ref, load = { c.store.documentTocIndex(ref.id) }, modifier = Modifier.padding(padding), revealContent = true) { document, reload ->
            val book = state.books.firstOrNull { it.book.ref == ref }?.book ?: BookCard(ref, document.name, cover = document.coverImage, total = document.chapters.size)
            val parentKey = state.books.firstOrNull { it.book.ref == ref }?.parentWenkuKey
            DisposableEffect(book, parentKey, coverActions.cover) {
                localCard = book.shareCard("", coverActions.cover?.file, parentKey)
                onDispose { localCard = null }
            }
            val snapshot = remember(document) { document.readerTocSnapshot() }
            val readingOrder = snapshot.readingOrder
            val navigation = snapshot.navigation
            val chapterCount = book.localChapterCount ?: remember(navigation) { navigation.mapNotNull { it.chapterId }.distinct().size }
            val byReadingOrder = state.epubTocByReadingOrder[ref.key] == true
            val toc = snapshot.visibleNavigation(state.epubTocIncludeUnlisted[ref.key] == true, byReadingOrder)
            val savedPosition = state.positions[ref.key]
            val destination = remember(readingOrder, savedPosition?.chapterId) { resumeDestination(readingOrder, savedPosition?.chapterId, null) }
            val current = remember(readingOrder, toc, destination?.chapterId) { navigationChapterId(readingOrder, toc, destination?.chapterId) }
            AdaptiveBookDetail(tab, onTab, listOf("信息", "目录 ${toc.size}"), rememberSaveableStateHolder()) { panel ->
                if(panel == 0) AppLazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            BookCover(book, Modifier.width(94.dp).height(134.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                BookDetailTitle(book.ref.key, book.title)
                                Text("${document.format.uppercase()} · $chapterCount 章", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                BookReadingTime(state, ref)
                                Text("已保存在此设备，可离线阅读。", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    item {
                        AppButton(onClick = { destination?.let { onRead(it.chapterId, null) } }, enabled = destination != null,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                            Text(when {
                                savedPosition == null -> "开始阅读"
                                navigation === readingOrder -> "继续阅读 · 第 ${destination?.number} 章"
                                else -> "继续阅读"
                            })
                        }
                        destination?.let { Text(it.title, Modifier.padding(horizontal = 24.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium) }
                    }
                    if (document.format == "epub") item { EpubMediumChoice(c, ref, document) }
                    if (document.comicSeries) item { SeriesRefresh(c, ref, reload) }
                    document.comicMetadata?.writer?.takeIf { it.isNotBlank() }?.let { writer -> item {
                        Text("作者 · $writer", Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                    } }
                    val owner = state.glossaryOwner(ref)
                    item { MenuRow("本地术语表", "管理本书的专有名词", Icons.Outlined.Bookmarks, {
                        c.openLocalGlossary(owner, book.title.takeIf { owner == ref })
                    }) }
                    if (owner.isOnline) item {
                        if (ref in state.localGlossaryBooks()) MenuRow("此文件的本地术语表", book.title, Icons.Outlined.Bookmarks, {
                            c.openLocalGlossary(ref, book.title)
                        })
                        MenuRow("原站术语表", "查看来源作品的术语表", Icons.Outlined.Translate, { c.go("glossary/${owner.key}") })
                    }
                } else TocPanel(c, ref, toc, current,
                    locateChapter = navigationChapterId(readingOrder, toc, locateChapter) ?: locateChapter, onLocated = onLocated,
                    showComicChapterCovers = book.shelfMedium == BookMedium.Comic && (document.comicSeries || document.chapters.size > 1),
                    onContinue = { destination?.let { onRead(it.chapterId, null) } },
                    onNavigateToEntry = { item -> item.chapterId?.let {
                        val comicEpub = document.format == "epub" && book.shelfMedium == BookMedium.Comic
                        onRead(it, if (comicEpub) item.epubFragment.orEmpty() else item.epubFragment)
                    } }) { onRead(it, null) }
            }
        }
    }
}

/** 旋转或在单栏、双栏间调整尺寸时，保持相同的面板状态保存键。 */
@Composable internal fun AdaptiveBookDetail(
    selected: Int,
    onSelect: (Int) -> Unit,
    titles: List<String>,
    state: SaveableStateHolder,
    modifier: Modifier = Modifier,
    panel: @Composable (Int) -> Unit,
) {
    val latestPanel by rememberUpdatedState(panel)
    // 若两个调用位置各建普通状态提供器，调整尺寸的同一次组合中，
    // 新注册表会先于旧注册表销毁而创建，导致实时状态丢失；
    // 因此移动面板现有的组合，连同滚动位置和输入字段状态一起保留。
    val panels = remember(state, titles.size) {
        List(titles.size) { index -> movableContentOf { state.SaveableStateProvider(index) { latestPanel(index) } } }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        if(maxWidth >= 840.dp) Row(Modifier.fillMaxSize().testTag("book-detail-dual-pane")) {
            Box(Modifier.weight(.44f).fillMaxHeight().testTag("book-detail-summary")) { panels[0]() }
            VerticalDivider()
            Column(Modifier.weight(.56f).fillMaxHeight()) {
                val rightPanel = selected.coerceIn(1, titles.lastIndex)
                BookDetailPager(rightPanel, onSelect, titles.drop(1), firstPanel = 1) { panels[it]() }
            }
        } else Column(Modifier.fillMaxSize().testTag("book-detail-single-pane")) {
            BookDetailPager(selected, onSelect, titles) { panels[it]() }
        }
    }
}

@Composable private fun BookDetailPager(
    selected: Int, onSelect: (Int) -> Unit, titles: List<String>, firstPanel: Int = 0,
    panel: @Composable (Int) -> Unit,
) {
    val pager = rememberPagerState(initialPage = (selected - firstPanel).coerceIn(titles.indices)) { titles.size }
    val reducedMotion = appReducedMotion()
    val select by rememberUpdatedState(onSelect)
    LaunchedEffect(selected, firstPanel) {
        val target = (selected - firstPanel).coerceIn(titles.indices)
        if(pager.currentPage != target || pager.currentPageOffsetFraction != 0f) {
            if(reducedMotion) pager.scrollToPage(target) else pager.animateScrollToPage(target)
        }
    }
    LaunchedEffect(pager, firstPanel) {
        snapshotFlow { pager.settledPage }.distinctUntilChanged().drop(1).collect { select(it + firstPanel) }
    }
    Column(Modifier.fillMaxSize()) {
        AppPageTabs(pager.currentPage, titles.size) { index ->
            Tab(pager.currentPage == index, onClick = { select(index + firstPanel) }, text = { Text(titles[index]) })
        }
        AppHorizontalPager(pager, Modifier.weight(1f).fillMaxWidth().testTag("book-detail-pager"),
            key = { it + firstPanel }) { index ->
            // 分页已负责横向过渡；currentPage 在拖动中点变化，不能再触发淡入。
            // 首次加载详情的浮现效果由外层 AsyncContent 统一处理。
            Box(Modifier.fillMaxSize()) { panel(index + firstPanel) }
        }
    }
}
@Composable private fun Stat(label: String, value: String) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary); Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
@Composable internal fun BookHero(book: BookCard, subtitle: String, state: LibraryState, customCover: CustomBookCover?,
    bottomPadding: Dp = 20.dp, actions: (@Composable () -> Unit)? = null) {
    val cover: Any? = customCover?.file ?: book.cover?.takeIf { book.ref.isWenku && it.isNotBlank() }
    var expandedCover by remember(book.ref, cover, customCover) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = bottomPadding), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            BookCover(book, Modifier.width(94.dp).height(134.dp).then(
                if(cover != null) Modifier.combinedClickable(onClick = {},
                    onLongClickLabel = "放大查看封面", onLongClick = { expandedCover = true }) else Modifier
            ))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BookDetailTitles(book, subtitle)
                BookReadingTime(state, book.ref)
            }
        }
        actions?.invoke()
    }
    if(expandedCover && cover != null) IllustrationViewer(cover, imageLabel = "封面") { expandedCover = false }
}

@Composable private fun BookReadingTime(state: LibraryState, ref: BookRef) {
    val keys = remember(state.books, ref) { state.readingTimeKeys(ref) }
    val elapsed = remember(state.readingStatistics.days, keys) { state.readingStatistics.totalMillis(keys) }
    val value = if(elapsed > 0) formatReadingTime(elapsed) else "暂无记录"
    Text("累计阅读时长 · $value", Modifier.testTag("book-reading-time"),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
@Composable fun TocPanel(c: AppController, ref: BookRef, toc: List<TocItem>, current: String?,
    onContinue: (() -> Unit)? = null, onNavigateToEntry: ((TocItem) -> Unit)? = null,
    locateChapter: String? = null, onLocated: () -> Unit = {}, detail: WebDetail? = null,
    continueCard: Pair<BookCard, String>? = null, hasReadingProgress: Boolean = current != null,
    showComicChapterCovers: Boolean = false, onRead: (String) -> Unit) {
    var search by rememberSaveable(ref.key) { mutableStateOf("") }; var reversed by rememberSaveable(ref.key) { mutableStateOf(false) }
    val cached = if(ref.isWebNovel) cachedChapterSnapshot(c.store, ref, toc) else null
    val settledSearch = rememberDebouncedQuery(search)
    val indexedToc = remember(toc, reversed) { toc.withIndex().toList().let { if(reversed) it.reverseTocSiblings() else it } }
    val list = remember(indexedToc, settledSearch) {
        indexedToc.filter { it.value.title.contains(settledSearch, true) || it.value.titleJp.contains(settledSearch, true) }
    }
    val selectedEntry = remember(toc, current) { if(current == null) -1 else toc.indexOfFirst { it.chapterId == current } }
    val showOffline = ref.isWebNovel && settledSearch.isEmpty() && remember(toc) { toc.any { it.chapterId != null } }
    // 目录项的原始序号不含卡片。滚动定位需要使用实际列表位置。
    val headerCount = if(showOffline) 1 else 0
    fun listIndex(entry: Int): Int {
        val index = list.indexOfFirst { it.index == entry }
        return if(index < 0) -1 else index + headerCount
    }
    val currentIndex = remember(list, selectedEntry, headerCount) { listIndex(selectedEntry) }
    val reducedMotion = appReducedMotion()
    val contentsScroll = rememberLazyListState()
    // 搜索结果没有离线卡片，清空搜索时回到完整目录原来的位置。
    val scroll = if(ref.isWebNovel && settledSearch.isNotEmpty()) rememberLazyListState() else contentsScroll
    val scope = rememberCoroutineScope()
    LaunchedEffect(locateChapter, list, headerCount, scroll) {
        if (locateChapter == null) return@LaunchedEffect
        val entry = toc.indexOfFirst { it.chapterId == locateChapter }
        val index = listIndex(entry)
        if (entry >= 0 && index < 0) {
            search = ""
            return@LaunchedEffect
        }
        if (index >= 0) scroll.scrollToItem(index)
        onLocated()
    }
    Column(Modifier.fillMaxSize()) {
        AppTextField(search, { search = it }, label = { Text("搜索章节") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), singleLine = true, leadingIcon = { Icon(Icons.Outlined.Search, null) })
        FlowRow(Modifier.padding(horizontal = 12.dp)) {
            ChapterOrderButton(reversed, { reversed = !reversed })
            AppTextButton(onClick = { scope.launch { if(reducedMotion || abs(currentIndex - scroll.firstVisibleItemIndex) > 100) scroll.scrollToItem(currentIndex) else scroll.animateScrollToItem(currentIndex) } }, enabled = currentIndex >= 0) { Text("定位当前") }
        }
        BookContentsList(scroll, current != null, Modifier.weight(1f), listModifier = Modifier.testTag("book-toc-list"), button = { placement, expanded ->
            val resume: () -> Unit = { if(onContinue != null) onContinue() else if(current != null) onRead(current) }
            if(current != null && continueCard == null) TocContinueButton(resume, placement)
            else ContinueReadingOverlay(continueCard, resume, placement, expanded, tagPrefix = "toc-continue")
        }) {
            if(showOffline) item(key = "book-offline-card", contentType = "offline") {
                BookOfflineCard(c, ref, toc, current.takeIf { hasReadingProgress }, cached, detail)
            }
            items(list, key = { if(ref.isLocal) "entry-${it.index}" else it.value.chapterId?.let { id -> "chapter-$id" } ?: "section-${it.index}" }, contentType = { if(it.value.chapterId == null) "section" else "chapter" }) { entry ->
                val item = entry.value
                val itemMotion = if(reducedMotion) Modifier else Modifier.animateItem(fadeInSpec = tween(AppMotion.Release), placementSpec = tween(AppMotion.Standard), fadeOutSpec = tween(AppMotion.Exit))
                val indent = (item.depth.coerceIn(0, 5) * 14).dp
                if(item.chapterId == null) Box(itemMotion.padding(start = indent).semantics { heading() }) { SectionTitle(item.title) }
                else {
                    val isCurrent = entry.index == selectedEntry
                    val scheme = MaterialTheme.colorScheme
                    val highlight = isCurrent && LocalThemePreset.current != null
                    AppListItem(
                        headlineContent = { Text(item.title, language = translatedTitleLanguage(item.titleZh).takeIf { ref.isOnline }, color = if (isCurrent && !highlight) scheme.primary else Color.Unspecified) },
                        supportingContent = when {
                            item.epubHasIllustration -> ({ ChapterStatus(illustrated = true) })
                            cached?.contains(item.chapterId) == true -> ({ CachedChapterStatus(c.store, ref, item.chapterId) })
                            else -> null
                        },
                        leadingContent = {
                            val icon: @Composable () -> Unit = { Icon(if (isCurrent) Icons.Outlined.Bookmark else Icons.Outlined.Article, null) }
                            if (showComicChapterCovers) ComicChapterCover(ref, item.chapterId, item.title, icon) else icon()
                        },
                        trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
                        containerColor = wallpaperCardColor(if (highlight) scheme.primaryContainer else ListItemDefaults.containerColor),
                        contentColor = if (highlight) scheme.onPrimaryContainer else Color.Unspecified,
                        modifier = itemMotion.fillMaxWidth().padding(start = indent).motionClickable {
                            if(onNavigateToEntry != null) onNavigateToEntry(item) else onRead(item.chapterId)
                        },
                    )
                }
            }
            if(list.isEmpty()) item { EmptyState("没有匹配的章节", "可以修改搜索词，或刷新书籍目录。") }
        }
    }
}

@Composable internal fun TocContinueButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    FloatingActionButton(onClick = onClick, shape = appControlShape(DefaultShapes.large),
        modifier = modifier.testTag("toc-continue-reading")) {
        Icon(Icons.Outlined.MenuBook, "继续阅读")
    }
}
