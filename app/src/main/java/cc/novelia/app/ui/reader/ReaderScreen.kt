@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.reader

import cc.novelia.app.data.model.headingLanguage
import cc.novelia.app.data.model.FontLanguage
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import cc.novelia.app.sharing.ShareCard
import cc.novelia.app.sharing.ShareCardDialog
import cc.novelia.app.sharing.excerptCard
import cc.novelia.app.sharing.paragraphCard

import cc.novelia.app.ui.components.base.AppButton
import cc.novelia.app.ui.components.base.AppLoadingIndicator
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.AppOutlinedButton
import cc.novelia.app.ui.components.base.AppIconButton
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.Keep
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import cc.novelia.app.data.catalog.providers
import cc.novelia.app.data.chapters.ChapterOffline
import cc.novelia.app.data.chapters.chapterFreshness
import cc.novelia.app.data.library.nextMountedVolume
import cc.novelia.app.data.library.glossaryOwner
import cc.novelia.app.data.library.glossaryTitle
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.ReferenceQuote
import cc.novelia.app.data.model.EpubLinkTarget
import cc.novelia.app.data.model.Note
import cc.novelia.app.data.model.NoteColor
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.library.readingStatusToken
import cc.novelia.app.data.model.ReaderStatusItems
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.model.readingAppearance
import cc.novelia.app.ui.theme.ReaderNightTheme
import cc.novelia.app.ui.theme.LocalThemePreset
import cc.novelia.app.ui.theme.LocalThemeWallpaper
import cc.novelia.app.ui.theme.themePaper
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.webdav.WebDavProjection
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.AppAlertDialog
import cc.novelia.app.ui.components.base.AsyncContent
import cc.novelia.app.ui.components.base.friendlyMessage
import cc.novelia.app.ui.markdown.textOffsetAt
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.reader.comic.LocalComicReader
import cc.novelia.app.ui.reader.comic.loadComicVolume
import cc.novelia.app.ui.settings.LocalRecentSettings
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.LocalReducedMotion
import cc.novelia.app.ui.theme.LocalScreenPageButtons
import cc.novelia.app.ui.theme.ReaderPageTheme
import cc.novelia.app.ui.theme.ReaderAnnotationTheme
import cc.novelia.app.ui.theme.AnnotationPanelTheme
import cc.novelia.app.ui.theme.activityOrNull
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.readerColors
import cc.novelia.app.ui.notes.NoteEditorDialog
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString


/**
 * 阅读器入口：单书偏好优先于全局偏好，再把电子纸/减少动效约束传递到整棵阅读界面。
 * ReaderContent 负责加载和位置生命周期；正文投影、静态分页与搜索算法位于 reader 包。
 */
@Composable fun ReaderScreen(c: AppController, ref: BookRef, chapterId: String) {
    if (ref.isLocal) {
        AsyncContent(ref, load = { c.store.loadComicVolume(ref.id) }) { comic, _ ->
            if (comic != null) LocalComicReader(c, ref, comic, chapterId)
            else NovelReaderScreen(c, ref, chapterId)
        }
    } else NovelReaderScreen(c, ref, chapterId)
}

@Composable private fun NovelReaderScreen(c: AppController, ref: BookRef, chapterId: String) {
    val local by c.store.state.collectAsStateWithLifecycle()
    val settings = local.bookSettings[ref.key] ?: local.reader
    val eInk = settings.eInkMode
    val appColors = MaterialTheme.colorScheme
    val appEInk = LocalEInkMode.current || eInk
    CompositionLocalProvider(LocalScreenPageButtons provides settings.showEInkScreenButtons) {
    ReaderNightTheme(settings.nightReading, eInk = appEInk) {
    AppInteractionMode(appEInk, LocalReducedMotion.current || eInk) {
        val shown = settings.readingAppearance()
        val colors = readerColors(shown, MaterialTheme.colorScheme, LocalThemePreset.current != null)
        val paper = LocalThemeWallpaper.current.takeIf { shown.resolvedTheme == "system" }
        BoxWithConstraints(Modifier.fillMaxSize().themePaper(colors.background, paper)) {
            ReaderContent(c, ref, chapterId, appColors, wide = maxWidth >= 840.dp, availableWidth = maxWidth)
        }
    }
    }
    }
}

/**
 * 当前导航项拥有正文与弹层会话，目录数据跨章复用；跨章先准备正文，再保存位置并交接导航状态。
 * 滚动和静态分页共享段落/字符锚点，恢复、拖动预览或重新测量期间不提交中间位置。
 * 已读状态独立于屏顶位置保存，工具栏、搜索框和键盘以浮层叠加，不参与正文分页。
 */
@Composable private fun ReaderContent(c: AppController, ref: BookRef, routeChapterId: String, appColors: ColorScheme, wide: Boolean, availableWidth: androidx.compose.ui.unit.Dp) {
    val local by c.store.state.collectAsStateWithLifecycle()
    val persistedSettings = local.bookSettings[ref.key] ?: local.reader
    val typographyDensity = LocalDensity.current
    val storedSettings = remember(persistedSettings, typographyDensity) { persistedSettings.inDp(typographyDensity) }
    LaunchedEffect(persistedSettings, storedSettings, ref.key) {
        if(persistedSettings != storedSettings) c.store.update { state ->
            val current = state.bookSettings[ref.key] ?: state.reader
            if(current != persistedSettings) state
            else if(state.bookSettings.containsKey(ref.key)) state.copy(bookSettings = state.bookSettings + (ref.key to storedSettings))
            else state.copy(reader = storedSettings)
        }
    }
    val settings = storedSettings.readingAppearance()
    val readingWidth = readerAvailableWidth(availableWidth)
    val dualPage = readerUsesDualPage(settings, readingWidth.value)
    // 双页使用完整阅读区，目录改用浮层；关闭子模式后恢复原有宽屏目录偏好。
    val wideDirectory = wide && !dualPage
    val inlineToc = wideDirectory && settings.showWideToc
    val readerFont = rememberReaderFont(settings)
    fun setWideToc(show: Boolean) {
        c.store.update { state ->
            val book = state.bookSettings[ref.key]
            if(book != null) state.copy(bookSettings = state.bookSettings + (ref.key to book.copy(showWideToc = show)))
            else state.copy(reader = state.reader.copy(showWideToc = show))
        }
    }
    // 导航过渡期间，离开的阅读器仍可能处于组合中；此时完成的刷新
    // 不得消费新阅读器的搜索定位或章末跳转标记。
    val readerEntry = remember(ref, routeChapterId) { c.nav.currentBackStackEntry }
    var menu by rememberSaveable(ref.key) {
        mutableStateOf(readerEntry?.savedStateHandle?.remove<Boolean>("readerMenuVisible") ?: true)
    }
    var preferenceState by remember { mutableStateOf<ReaderPreferencesState?>(null) }
    var toc by remember { mutableStateOf(false) }; var search by remember { mutableStateOf(false) }; var query by rememberSaveable { mutableStateOf("") }; var version by remember { mutableIntStateOf(0) }
    var speechSheet by remember { mutableStateOf(false) }
    var speechRequestPending by remember { mutableStateOf(false) }
    var autoReadSheet by remember { mutableStateOf(false) }
    var replacementsSheet by rememberSaveable { mutableStateOf(false) }
    var replacementSelection by rememberSaveable { mutableStateOf<String?>(null) }
    var autoReading by remember(ref, routeChapterId) {
        mutableStateOf(readerEntry?.savedStateHandle?.remove<Boolean>("readerAutoReading") ?: false)
    }
    var editingTapZones by remember { mutableStateOf(false) }
    var tocQuery by rememberSaveable(ref.key) { mutableStateOf(readerEntry?.savedStateHandle?.remove<String>("readerTocQuery").orEmpty()) }
    var tocReversed by rememberSaveable(ref.key) { mutableStateOf(readerEntry?.savedStateHandle?.remove<Boolean>("readerTocReversed") ?: false) }
    var tocLocated by rememberSaveable(ref.key) { mutableStateOf(readerEntry?.savedStateHandle?.remove<Boolean>("readerTocLocated") ?: false) }
    var tocLocateRequest by remember { mutableIntStateOf(if(tocLocated) 0 else 1) }
    val tocScroll = rememberLazyListState(
        remember(ref, routeChapterId) { readerEntry?.savedStateHandle?.remove<Int>("readerTocIndex") ?: 0 },
        remember(ref, routeChapterId) { readerEntry?.savedStateHandle?.remove<Int>("readerTocOffset") ?: 0 }
    )
    LaunchedEffect(toc, wideDirectory) {
        if(toc && !wideDirectory) {
            // 由目录在数据就绪后统一定位，避免这里的顶部重置覆盖当前章定位。
            tocLocateRequest++
        }
    }
    var returnPointJson by rememberSaveable(ref.key, routeChapterId) {
        mutableStateOf(readerEntry?.savedStateHandle?.remove<String>("readerReturnPoint"))
    }
    val returnPoint = remember(returnPointJson) { returnPointJson?.let { runCatching { appJson.decodeFromString<ReadingReturnPoint>(it) }.getOrNull() } }
    var seekOriginJson by rememberSaveable(ref.key, routeChapterId) { mutableStateOf<String?>(null) }
    val seekOrigin = remember(seekOriginJson) { seekOriginJson?.let { appJson.decodeFromString<ReadingReturnPoint>(it) } }
    LaunchedEffect(menu) { if(!menu) seekOriginJson = null }
    var refreshAnchor by remember(ref, routeChapterId) { mutableStateOf<ReadingRestoreAnchor?>(null) }
    val cacheGeneration by c.store.cacheGeneration.collectAsStateWithLifecycle()
    val bookCacheGenerations by c.store.bookCacheGenerations.collectAsStateWithLifecycle()
    val bookCacheGeneration = bookCacheGenerations[ref.key] ?: 0L
    val profile by c.session.profile.collectAsStateWithLifecycle()
    val tocState = remember(c, ref, profile, c.session.capture(), cacheGeneration) { c.readerToc(ref) }
    val whole = tocState.bookSearch
    var bookSearch by whole::panel
    LaunchedEffect(whole, settings.mode, settings.engines, settings.parallel, settings.traditional,
        settings.activeTextReplacements, bookCacheGeneration) {
        whole.checkProjection(settings, bookCacheGeneration)
    }
    val epubTocIncludeUnlisted = ref.isLocal && local.epubTocIncludeUnlisted[ref.key] == true
    val epubTocByReadingOrder = local.epubTocByReadingOrder[ref.key] == true
    val enteredCacheGeneration = remember(ref, routeChapterId) { c.store.cacheGeneration.value }
    val enteredBookCacheGeneration = remember(ref, routeChapterId) { bookCacheGeneration }
    val readingLifecycle = LocalLifecycleOwner.current
    val speechStatus by ReadAloudService.status.collectAsStateWithLifecycle()
    val speechPlayback by ReadAloudService.playback.collectAsStateWithLifecycle()
    val bookSpeech = speechPlayback?.takeIf { it.bookKey == ref.key && it.count > 0 }
    LaunchedEffect(speechStatus, bookSpeech) {
        if(bookSpeech?.playing == true) speechRequestPending = false
        else if(bookSpeech == null && speechRequestPending && speechStatus.isNotBlank() && speechStatus != "正在准备朗读…") {
            speechRequestPending = false; speechSheet = true
        }
    }
    val lifecycleState by readingLifecycle.lifecycle.currentStateFlow.collectAsState()
    fun pauseReadingAutomation() {
        autoReading = false
        if(speechPlayback?.bookKey == ref.key) ReadAloudService.follow(false)
    }
    val context = LocalContext.current; val activity = context.activityOrNull()
    val verticalFolds = if(activity != null && settings.horizontalDualPage && settings.paginationMode == "auto") {
        val foldUpdates = remember(activity) {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).map { layout ->
                layout.displayFeatures.filterIsInstance<FoldingFeature>()
                    .filter { it.orientation == FoldingFeature.Orientation.VERTICAL }
                    .map { feature -> feature.bounds.let { IntRect(it.left, it.top, it.right, it.bottom) } }
            }
        }
        foldUpdates.collectAsStateWithLifecycle(initialValue = emptyList()).value
    } else emptyList()
    fun speechAction(action: String) {
        if(action == "stop") speechRequestPending = false
        context.startService(Intent(context, ReadAloudService::class.java).setAction(action))
    }
    fun stepSpeech(action: String) {
        autoReading = false; speechSheet = false; menu = false
        ReadAloudService.follow(true)
        speechAction(action)
    }
    fun updateSpeechSettings(value: cc.novelia.app.data.model.ReaderSettings) {
        c.store.update { state ->
            if(state.bookSettings.containsKey(ref.key)) state.copy(bookSettings = state.bookSettings + (ref.key to value))
            else state.copy(reader = value)
        }
        if(bookSpeech != null && value.resolvedSpeechRate != storedSettings.resolvedSpeechRate) {
            context.startService(Intent(context, ReadAloudService::class.java).setAction("rate")
                .putExtra("rate", value.resolvedSpeechRate))
        }
    }
    val colors = readerColors(settings, MaterialTheme.colorScheme, LocalThemePreset.current != null)
    val reducedMotion = appReducedMotion()
    val focusManager = LocalFocusManager.current
    // 跟随应用的图片由阅读器视口绘制，翻页和滚动只移动正文。
    val background = if (settings.resolvedTheme == "system" && LocalThemeWallpaper.current != null) Color.Transparent else colors.background
    val foreground = colors.foreground
    val toolbarBackground = colors.toolbar.copy(alpha = 1f - settings.resolvedToolbarTransparency)
    val lightSystemBars = if (settings.resolvedTheme == "system" && LocalThemePreset.current != null)
        colors.background.luminance() > foreground.luminance() else colors.background.luminance() > .5f
    SideEffect { activity?.let { WindowCompat.getInsetsController(it.window, it.window.decorView).apply { isAppearanceLightStatusBars = lightSystemBars; isAppearanceLightNavigationBars = lightSystemBars } } }
    DisposableEffect(settings.keepScreenOn, autoReading) {
        if(settings.keepScreenOn || autoReading) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    BackHandler(preferenceState != null || (toc && !wideDirectory) || search || bookSearch) { preferenceState = null; toc = false; search = false; bookSearch = false }
    var loadId by remember(ref, routeChapterId) {
        mutableStateOf(readerEntry?.savedStateHandle?.get<String>("readerScrollChapter") ?: routeChapterId)
    }
    // Preview 225 的 R8 优化使这个大型回调出现寄存器类型冲突，ART 在进入书架前就会
    // 拒绝加载合并后的类。只保留章节内容回调，避免依赖编译器生成的 lambda 名字。
    AsyncContent(listOf(ref, routeChapterId), load = {
        val id = loadId
        id to c.chapter(ref, id, version > 0)
    }, refreshKey = version) @Keep { (initialId, initial), _ ->
        val window = remember(ref, initialId, initial) {
            ReaderChapterWindow(ScrollChapter(initialId, initial.first, initial.second))
        }
        val continuous = settings.continuousChapters && !settings.staticPagination
        val section = window.current
        val chapterId = section.id
        val chapter = section.chapter
        val loadedSections = if (continuous) window.chapters else listOf(section)
        val preparing = if (continuous) window.pendingPrevious?.let { listOf(it) + loadedSections } else null
        for (loaded in preparing ?: loadedSections) key(loaded) { PrepareScrollChapter(loaded, settings) }
        val sections = loadedSections.filter { it.paragraphs != null }
        LaunchedEffect(continuous, window) { if (!continuous) window.collapse() }
        SideEffect { readerEntry?.savedStateHandle?.set("readerScrollChapter", chapterId) }
        val shelfEntry = remember(local.books, ref) { local.books.firstOrNull { it.book.ref == ref } }
        val shelfBook = shelfEntry?.book
        val bookTitle = shelfBook?.title?.takeIf(String::isNotBlank) ?: chapter.novelTitleZh?.takeIf(String::isNotBlank)
            ?: chapter.novelTitleJp?.takeIf(String::isNotBlank) ?: local.readingHistory[ref.key]?.bookTitle.orEmpty()
        val knownChapterCount = maxOf(shelfBook?.total ?: 0,
            local.updateSnapshots[ref.key]?.total ?: 0)
        LaunchedEffect(tocState, chapterId, knownChapterCount) {
            tocState.ensureLoaded(chapterId, knownChapterCount)
        }
        val chapterProgress = remember(tocState.toc, chapterId) {
            tocState.toc?.mapNotNull { it.chapterId }?.let { chapters ->
                chapters.indexOf(chapterId).takeIf { it >= 0 }?.let { it to chapters.size }
            }
        }
        val prepared = section.prepared
        if(prepared == null) {
            Box(Modifier.fillMaxSize().background(background), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if(!reducedMotion) AppLoadingIndicator(color = foreground)
                    Text("正在整理正文…", color = foreground)
                }
            }
            return@AsyncContent
        }
        val paragraphs = prepared.paragraphs
        val coordinates = remember(chapter, chapterId, paragraphs) { ReaderChapterCoordinates(chapter, chapterId, paragraphs) }
        val entryPart = if (coordinates.contains(chapterId)) coordinates.part(chapterId) else coordinates.first
        var illustration by rememberSaveable(ref.key, initialId) { mutableStateOf<Int?>(null) }
        val imageOf: (ReadingParagraph) -> Any? = { c.store.readerImage(ref, it) }
        val paragraphTextHashes = remember(paragraphs) { mutableMapOf<Int, String>() }
        fun paragraphHash(paragraph: ReadingParagraph?): String? = paragraph?.let {
            paragraphTextHashes.getOrPut(it.index) { it.readingTextHash() }
        }
        LaunchedEffect(ref, chapterId, chapter.nextId, settings.prefetchChapters, settings.prefetchWifiOnly, cacheGeneration, bookCacheGeneration, readingLifecycle) {
            if(!ref.isLocal && settings.prefetchChapters > 0 && cacheGeneration == enteredCacheGeneration && bookCacheGeneration == enteredBookCacheGeneration) readingLifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                delay(600)
                try { ChapterOffline(c.store, c.api, c.session).prefetch(ref, chapter.nextId, settings.prefetchChapters, settings.prefetchWifiOnly) }
                catch(e: CancellationException) { throw e }
                catch(_: Exception) { /* 预加载为可选操作，失败不得中断当前章节阅读。 */ }
            }
        }
        val translationUpdatedAt = if(ref.isLocal) 0L else local.bookUpdates[ref.key]?.latestTranslationAt(settings.engines) ?: 0L
        key(ref, initialId, initial) {
        val chapterNotes = remember(local.notes, ref, coordinates) {
            local.notes.filter { it.key == ref.key && coordinates.contains(it.chapterId) }
        }
        val notesBySource = remember(chapterNotes, coordinates) {
            buildMap<Int, MutableList<Note>> {
                for (note in chapterNotes) {
                    val base = coordinates.part(note.chapterId).start
                    if (note.segments.isEmpty()) getOrPut(base + note.paragraph) { mutableListOf() }.add(note)
                    else note.segments.forEach { getOrPut(base + it.paragraph) { mutableListOf() }.add(note) }
                }
            }
        }
        val noteArrival = remember(section) { readerEntry?.savedStateHandle?.remove<String>("readerNoteId")?.let { id -> chapterNotes.firstOrNull { it.id == id } } }
        val noteArrivalMatch = remember(section) { noteArrival?.let { note ->
            paragraphs.withIndex().firstNotNullOfOrNull { (index, paragraph) -> noteMatch(note, paragraph, index, coordinates.part(note.chapterId).start) }
        } }
        val annotationsByChapter = sections.associateWith { displayed ->
            key(displayed) {
                val body = displayed.paragraphs.orEmpty()
                remember(local.notes, displayed, body) {
                    val parts = ReaderChapterCoordinates(displayed.chapter, displayed.id, body)
                    local.notes.filter { it.key == ref.key && parts.contains(it.chapterId) }.flatMap { note ->
                        val base = parts.part(note.chapterId).start
                        val sources = if (note.segments.isEmpty()) listOf(note.paragraph) else note.segments.map { it.paragraph }.distinct()
                        sources.mapNotNull { source ->
                            val index = body.binarySearchBy(base + source) { it.index }
                            body.getOrNull(index)?.let { noteMatch(note, it, index, base) }?.let { ReaderAnnotation(it, note.markColor) }
                        }
                    }
                }
            }
        }
        val annotations = annotationsByChapter[section].orEmpty()
        val spokenMatch = remember(speechPlayback, paragraphs, ref, chapterId) {
            speechPlayback?.takeIf { it.bookKey == ref.key && it.chapterId == coordinates.first.id }?.segment?.match(paragraphs)
        }
        val searchArrival = remember(ref, chapterId) { readerEntry?.savedStateHandle?.remove<Int>("readerSearchParagraph")?.plus(coordinates.displayStart(entryPart.id)) }
        val arrivalMatch = remember(ref, chapterId) {
            val state = readerEntry?.savedStateHandle
            val part = state?.remove<Int>("readerSearchPart") ?: 0
            val start = state?.remove<Int>("readerSearchStart") ?: 0
            val end = state?.remove<Int>("readerSearchEnd") ?: start
            searchArrival?.let { ReadingTextMatch(it, part, start, end) }
        }
        var activeMatch by remember(section) { mutableStateOf(arrivalMatch ?: noteArrivalMatch) }
        var chapterMatches by remember { mutableStateOf<List<ReadingTextMatch>>(emptyList()) }
        var matchedQuery by remember { mutableStateOf("") }
        var searchedParagraphs by remember { mutableStateOf(paragraphs) }
        LaunchedEffect(paragraphs) {
            if(searchedParagraphs !== paragraphs) {
                activeMatch = null; chapterMatches = emptyList(); matchedQuery = ""
                searchedParagraphs = paragraphs
            }
        }
        val position = remember(ref, chapterId) {
            if (window.changedChapter) return@remember null
            val anchor = refreshAnchor
            val savedFile = readerEntry?.savedStateHandle?.get<String>("readerEpubPositionFile") ?: entryPart.id
            val epubFragment = readerEntry?.savedStateHandle?.remove<String>(READER_EPUB_FRAGMENT)
            val noteSource = readerEntry?.savedStateHandle?.remove<Int>("readerNoteSourceIndex")
            val noteAnchor = noteSource?.let { readingSourceAnchor(chapter, entryPart.start + it) }
            val returned = readerEntry?.savedStateHandle?.remove<String>("readerRestorePosition")
                ?.let { runCatching { appJson.decodeFromString<ReadingReturnPoint>(it).resolvedPosition(paragraphs, settings) }.getOrNull() }
            if(epubFragment != null) Position(chapterId, index = entryPart.anchors[epubFragment]?.plus(entryPart.start)?.let { index ->
                val source = readingSourceAnchor(chapter, index)
                paragraphs.indexOfFirst { it.index >= source }.takeIf { it >= 0 }?.plus(1) ?: paragraphs.size
            } ?: coordinates.localToReading(Position(entryPart.id)).index)
            else if(noteArrivalMatch != null) Position(chapterId, noteArrivalMatch.paragraph + 1,
                textOffset = noteArrivalMatch.textOffset(paragraphs[noteArrivalMatch.paragraph], settings))
            else if(noteAnchor != null) Position(chapterId,
                paragraphs.indexOfFirst { it.index >= noteAnchor }
                    .takeIf { it >= 0 }?.plus(1) ?: paragraphs.size)
            else if(returned != null) returned
            else if(searchArrival != null) Position(chapterId, searchArrival.coerceIn(0, paragraphs.lastIndex.coerceAtLeast(0)) + 1,
                textOffset = paragraphs.getOrNull(searchArrival)?.let { arrivalMatch?.textOffset(it, settings) } ?: 0)
            else if(anchor != null) Position(chapterId, (anchor.sourceIndex?.let { source -> paragraphs.indexOfFirst { it.index >= source }.takeIf { it >= 0 } } ?: anchor.paragraph).coerceIn(CHAPTER_HEADING_PARAGRAPH, paragraphs.lastIndex.coerceAtLeast(0)) + 1,
                textOffset = anchor.textOffset, sourceParagraph = anchor.sourceIndex, anchorSource = anchor.anchorSource,
                anchorTextHash = anchor.anchorTextHash).resolvedReadingPosition(paragraphs, settings)
            else if(readerEntry?.savedStateHandle?.remove<Boolean>("readerStartAtEnd") == true) Position(chapterId, Int.MAX_VALUE)
            else local.positions[ref.key]?.takeIf { it.chapterId == savedFile && coordinates.contains(it.chapterId) }
                ?.let(coordinates::localToReading)
                ?.resolvedReadingPosition(paragraphs, settings)
                ?: coordinates.localToReading(Position(entryPart.id)).takeIf { entryPart != coordinates.first }
        }
        val chapterStart = sections.takeWhile { it !== section }.sumOf { it.itemCount }
        val scroll = rememberChapterListState(position?.index ?: 0, position?.offset ?: 0, chapterStart, sections)
        val scope = rememberCoroutineScope()
        val focus = remember { FocusRequester() }
        val previousBoundary = if (continuous) rememberChapterBoundary(window, scroll, true, sections) { c.chapter(ref, it) } else null
        val nextBoundary = if (continuous) rememberChapterBoundary(window, scroll, false, sections) { c.chapter(ref, it) } else null
        val eInkInteraction = LocalEInkMode.current
        val chapterPull = rememberReaderChapterOverscrollGesture()
        val chapterPullOffset = rememberReaderChapterPullOffset(chapterPull, eInkInteraction)
        val fixedPager = remember(section) { EInkPageState(position) }
        val rowPager = remember(section) { RowPagingState(position) }
        val eInk: ReaderPager = if(settings.rowPagination) rowPager else fixedPager
        // 跨章仍是同一个列表。若每章都从宽度 0 开始，首次测量会误触发重排定位并中断惯性。
        var viewportWidth by remember(scroll) { mutableIntStateOf(0) }
        val positionLayout = key(section) {
            rememberReaderPositionLayout(position, paragraphs, settings, scroll, eInk, readerFont, chapterStart, viewportWidth)
        }
        val positionState = positionLayout.state
        val layoutGeneration = positionLayout.layoutGeneration
        val scrollLayouts = positionLayout.scrollLayouts
        val firstParagraphState = remember(settings.staticPagination, eInk, scroll, chapterStart) { derivedStateOf {
            if(settings.staticPagination) eInk.paragraph.coerceAtLeast(0) else (positionLayout.localItemIndex - 1).coerceAtLeast(0)
        } }
        val firstParagraph by firstParagraphState
        // EPUB 可能把多个源文件合并成一章。只有跨文件时才需要更新整页的阅读状态。
        val currentPart by remember(coordinates, firstParagraphState) { derivedStateOf {
            coordinates.at(paragraphs.getOrNull(firstParagraph.coerceAtMost(paragraphs.lastIndex))?.index)
        } }
        val seekIndex = remember(prepared, settings.resolvedIndentSize, settings.parallel) { prepared.seekIndex(settings) }
        var seekJob by remember { mutableStateOf<Job?>(null) }
        var seekGeneration by remember { mutableIntStateOf(0) }
        var seekOriginLayout by remember { mutableStateOf<Any?>(null) }
        var seekTarget by remember { mutableStateOf<Float?>(null) }
        var seekFocused by remember { mutableStateOf(false) }
        val readingProgress by remember(scroll, eInk, settings.staticPagination, seekIndex, scrollLayouts, chapterStart) { derivedStateOf {
            if(settings.staticPagination) eInk.pageIndex.toFloat() / (eInk.pages.lastIndex / eInk.visiblePageCount * eInk.visiblePageCount).coerceAtLeast(1)
            else if(!scroll.canScrollForward && scroll.canScrollBackward) 1f
            else if(positionLayout.localItemIndex == 0) 0f
            else {
                val index = (positionLayout.localItemIndex - 1).coerceIn(0, paragraphs.lastIndex.coerceAtLeast(0))
                val offset = paragraphs.getOrNull(index)?.let { scrollLayouts[it.index]?.textOffsetAt(scroll.firstVisibleItemScrollOffset) } ?: 0
                seekIndex.fractionAt(index, offset)
            }
        } }
        DisposableEffect(layoutGeneration) {
            onDispose { seekGeneration++; seekJob?.cancel(); seekJob = null; seekTarget = null }
        }
        val replacementsSkipped = remember(paragraphs) { paragraphs.any { it.replacementsSkipped } }
        LaunchedEffect(replacementsSkipped) { if(replacementsSkipped) c.message("部分段落替换后过长，已保留替换前的正文") }
        var selectedIndex by rememberSaveable(ref, initialId) { mutableStateOf<Int?>(null) }
        val selected = selectedIndex?.let { index -> paragraphs.getOrNull(paragraphs.binarySearchBy(index) { it.index }) }
        val selectionDocument = remember(paragraphs, coordinates) { SelectionDocument(paragraphs, coordinates) }
        val selectionGeometry = remember(selectionDocument) { SelectionGeometry() }
        val spanSaver = remember(selectionDocument, chapterNotes) {
            androidx.compose.runtime.saveable.Saver<MutableState<BodySpan?>, List<Any>>(
                save = { it.value?.let(selectionDocument::save) }, restore = { saved ->
                    val span = selectionDocument.restore(saved, chapterNotes) ?: SelectionDocument(
                        prepareParagraphVersions(chapter, settings), coordinates).restore(saved, chapterNotes)
                    mutableStateOf(span)
                })
        }
        var bodySelection by rememberSaveable(selectionDocument, saver = spanSaver) { mutableStateOf<BodySpan?>(null) }
        var spanPanel by rememberSaveable(selectionDocument) { mutableStateOf(false) }
        var termIndex by rememberSaveable(ref, chapterId) { mutableStateOf<Int?>(null) }
        var termTarget by rememberSaveable(ref, chapterId) { mutableStateOf("") }
        fun tableOwner(raw: GlossaryPassage) = if (raw.identifiedOriginal) local.glossaryOwner(ref) else ref
        fun tableTitle(owner: BookRef) = if (owner == ref && bookTitle.isNotBlank()) bookTitle else local.glossaryTitle(owner)
        fun endTermSelection() {
            selectedIndex = null
            bodySelection = null
            spanPanel = false
            termIndex = null
        }
        fun collectTerm(span: BodySpan) {
            val pick = span.pieces.singleOrNull() ?: return
            val raw = glossaryPassage(chapter, pick.paragraph.index)
            if (raw == null) { c.message("此段没有可核对的原文"); return }
            val original = annotationSource(pick.paragraph.parts[pick.part]) == "original"
            // 个人替换和原译对照均可能改变字符位置，只有显示文本吻合时才预填原词。
            val source = pick.quote.trim()
            if (original && pick.text == raw.text.trim() && source.isNotEmpty() && source.none(Char::isISOControl)) {
                val owner = tableOwner(raw)
                c.addReaderTerm(owner, tableTitle(owner), source, null, ::endTermSelection)
                return
            }
            termTarget = if (!original && pick.quote.lineSequence().count() == 1) pick.quote else ""
            termIndex = pick.paragraph.index
        }
        val referenceIndexes = rememberReferenceIndexes(c, local, ref, tocState.toc.orEmpty(), sections, settings.showReferenceMarks)
        var referencePeek by remember(selectionDocument, layoutGeneration, settings.showReferenceMarks, bookCacheGeneration) {
            mutableStateOf<ReferencePeek?>(null)
        }
        var references by remember(selectionDocument, tocState, bookCacheGeneration) { mutableStateOf<ReferenceWindow?>(null) }
        var resumeReferenceAi by remember(selectionDocument, tocState, bookCacheGeneration) { mutableStateOf(false) }
        var bookNotesOpen by rememberSaveable { mutableStateOf(false) }
        // 连续阅读换章会重建选区状态，手势、浮层和返回键必须使用当前章的关闭回调。
        val finishSelection: () -> Unit = remember(selectionDocument) {
            {
                bodySelection = null
                spanPanel = false
            }
        }
        BackHandler(bodySelection != null && !spanPanel, onBack = finishSelection)
        var sharedQuote by remember(ref, chapterId) { mutableStateOf<ShareCard?>(null) }
        var multiQuote by remember(ref, chapterId) { mutableStateOf<ParagraphShareStart?>(null) }
        var epubNote by remember(ref, chapterId) { mutableStateOf<String?>(null) }
        var chapterTitleOpen by remember(ref, chapterId) { mutableStateOf(false) }
        LaunchedEffect(settings.epubFootnotePopup) { if (!settings.epubFootnotePopup) epubNote = null }
        val selectingQuote = selected != null || multiQuote != null || (spanPanel && bodySelection != null) || bookNotesOpen
        val allVersions by key(chapter, settings.traditional, settings.textReplacements, settings.textReplacementsEnabled) {
            produceState<List<ReadingParagraph>?>(null, selectingQuote) {
                value = if (selectingQuote) withContext(Dispatchers.Default) {
                    val jobContext = currentCoroutineContext()
                    prepareParagraphVersions(chapter, settings) { jobContext.ensureActive() }
                } else null
            }
        }
        val panelSpan = bodySelection.takeIf { spanPanel }
        val panelParagraph = panelSpan?.first?.paragraph ?: selected
        val panelDocument = remember(allVersions, coordinates) { allVersions?.let { SelectionDocument(it, coordinates) } }
        val versions = remember(allVersions, panelParagraph, panelSpan) {
            allVersions?.let { all ->
                fun position(p: ReadingParagraph): Int {
                    val i = all.binarySearchBy(p.index) { it.index }
                    return if (i >= 0) i else all.binarySearchBy(readingSourceAnchor(chapter, p.index)) { it.index }
                }
                val first = panelParagraph?.let(::position) ?: -1
                val last = panelSpan?.last?.paragraph?.let(::position) ?: first
                if (first >= 0 && last >= first) all.subList(first, last + 1).filter {
                    it.imageUrl == null && it.localImageId == null && it.parts.isNotEmpty()
                } else panelSpan?.pieces?.map { it.paragraph } ?: listOfNotNull(panelParagraph)
            }
        }
        fun previewExcerpt(text: String, span: BodySpan? = null) {
            val index = span?.first?.paragraph?.index ?: multiQuote?.index ?: selected?.index ?: paragraphs.getOrNull(firstParagraph)?.index
            sharedQuote = paragraphCard(ref, shelfEntry?.parentWenkuKey, coordinates.at(index).id,
                bookTitle, chapter.title, text, continuousQuote = multiQuote != null || (span?.pieces?.size ?: 0) > 1)
            finishSelection()
            selectedIndex = null
            multiQuote = null
        }
        fun lookupExcerpt(text: String) = lookupReaderText(context, text, c::message)
        fun copyExcerpt(text: String) {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("选文", text))
            c.message("选文已复制")
        }
        fun replaceExcerpt(text: String) {
            finishSelection()
            selectedIndex = null
            replacementSelection = text
            replacementsSheet = true
            pauseReadingAutomation()
        }
        fun speakExcerpt(text: String, source: String, segments: (() -> Unit) -> List<SpeechSegment>) {
            finishSelection()
            selectedIndex = null
            menu = false
            speechSheet = false
            speechRequestPending = true
            val japanese = source == "original" && (!ref.isLocal || text.any { it in 'ぁ'..'ヿ' })
            scope.launch {
                try {
                    val job = currentCoroutineContext()
                    ReadAloudService.start(context, "选文朗读 · ${chapter.title}", settings.copy(speechContinueChapters = false,
                        speechLanguage = if (japanese) "jp" else "zh"), ref, coordinates.first.id) {
                        segments { job.ensureActive() }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { c.message(e.friendlyMessage()) }
            }
        }
        var note by remember { mutableStateOf<Note?>(null) }
        var bookmarkFeedback by remember { mutableStateOf<Job?>(null) }
        fun saveBookmark(paragraph: ReadingParagraph, showFeedback: Boolean = true) {
            val part = coordinates.at(paragraph.index)
            val candidate = Note(UUID.randomUUID().toString(), ref.key, part.id, paragraph.index - part.start,
                paragraph.parts.firstOrNull()?.text.orEmpty(), "",
                bookTitle = c.store.state.value.books.firstOrNull { it.book.ref == ref }?.book?.title
                    ?: chapter.novelTitleZh?.takeIf(String::isNotBlank) ?: chapter.novelTitleJp.orEmpty(), chapterTitle = chapter.title)
            fun matches(note: Note) = note.key == candidate.key && note.chapterId == part.id && note.paragraph == candidate.paragraph && !note.marked
            c.store.update { state ->
                if(state.notes.any(::matches))
                    state.copy(notes = state.notes.map { if(matches(it)) it.copy(bookmarked = true) else it })
                else state.copy(notes = state.notes + candidate)
            }
            if (showFeedback) {
                val saved = c.store.state.value.notes.firstOrNull(::matches) ?: return
                bookmarkFeedback?.cancel()
                bookmarkFeedback = scope.launch {
                    if (c.snackbar.showSnackbar(if (saved.id == candidate.id) "书签已保存" else "此处已保存书签",
                            actionLabel = "编辑笔记", withDismissAction = true, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed)
                        note = c.store.state.value.notes.firstOrNull { it.id == saved.id }
                }
            }
        }
        fun deleteNote(removed: Note) {
            c.store.update { it.copy(notes = it.notes.filterNot { n -> n.id == removed.id }) }
            scope.launch {
                if (c.snackbar.showSnackbar("记录已删除", actionLabel = "撤销", withDismissAction = true) == SnackbarResult.ActionPerformed)
                    c.store.update { if (it.notes.any { n -> n.id == removed.id }) it else it.copy(notes = it.notes + removed) }
            }
        }
        fun saveAnnotation(candidate: Note, text: String?) {
            c.store.update { state ->
                val current = state.notes.firstOrNull { it.id == candidate.id || (it.key == candidate.key && it.chapterId == candidate.chapterId &&
                    it.paragraph == candidate.paragraph && it.selection == candidate.selection && it.segments == candidate.segments && it.quote == candidate.quote) }
                when {
                    current == null -> state.copy(notes = state.notes + candidate.copy(text = text.orEmpty()))
                    text == null || current.text == text -> state
                    else -> state.copy(notes = state.notes.map { if (it.id == current.id) it.copy(text = text) else it })
                }
            }
        }
        fun matchedBodyNotes(pick: BodySelection) = notesBySource[pick.paragraph.index].orEmpty().mapNotNull { saved ->
            noteMatch(saved, pick.paragraph, pick.paragraph.index, coordinates.part(saved.chapterId).start)
                ?.takeIf { it.part == pick.part }?.let { saved to it }
        }
        fun noteFor(span: BodySpan): Note {
            span.recordId?.let { id -> chapterNotes.firstOrNull { it.id == id } }?.let { return it }
            val first = span.first
            val quote = span.quote
            val part = coordinates.at(first.paragraph.index)
            val pieces = if (span.pieces.size > 1) span.segments(part.start) else emptyList()
            val range = if (pieces.isEmpty()) selectionFor(first.paragraph, first.part, first.start, first.end) else null
            return notesBySource[first.paragraph.index].orEmpty().firstOrNull { it.segments == pieces && it.selection == range && it.quote == quote }
                ?: Note(UUID.randomUUID().toString(), ref.key, part.id, first.paragraph.index - part.start, quote, "",
                    bookTitle = bookTitle, chapterTitle = chapter.title, bookmarked = false, selection = range,
                    markColor = local.lastNoteColor, segments = pieces)
        }
        fun chooseColor(color: NoteColor, existing: Note?) {
            c.store.update { state -> state.copy(lastNoteColor = color, notes = if (existing == null) state.notes
                else state.notes.map { if (it.id == existing.id) it.copy(markColor = color) else it }) }
        }
        var leaving by remember { mutableStateOf(false) }
        var nextVolumePrompt by remember { mutableStateOf(false) }
        var openingVolume by remember { mutableStateOf(false) }
        var volumeError by remember { mutableStateOf<String?>(null) }
        val nextVolume = remember(local.books, ref) { local.nextMountedVolume(ref) }
        var lastSavedPosition by remember { mutableStateOf<Position?>(null) }
        var finding by remember { mutableStateOf(false) }
        var searchJob by remember { mutableStateOf<Job?>(null) }
        var searchGeneration by remember { mutableIntStateOf(0) }
        DisposableEffect(layoutGeneration) {
            onDispose {
                // 语言、模式或字号变化后，搜索不得继续等待已废弃的布局几何。
                searchGeneration++; searchJob?.cancel(); searchJob = null; finding = false
            }
        }
        var topOverlayHeight by remember { mutableIntStateOf(0) }
        var bottomOverlayHeight by remember { mutableIntStateOf(0) }
        var speechControlsHeight by remember { mutableIntStateOf(0) }
        var pageButtonsHeight by remember { mutableIntStateOf(0) }
        val density = LocalDensity.current
        val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val sideSearch = wideDirectory && bookSearch
        val searchWidth = 328.dp
        val sidePanelWidth = when {
            sideSearch -> searchWidth + 1.dp
            inlineToc -> 293.dp
            else -> 0.dp
        }
        val statusWidth = readingWidth - sidePanelWidth
        val chapterEndClearance = ReaderMenuLayout.endClearance(availableWidth - sidePanelWidth, settings.showProgressBar)
        // 限制文字宽度而非手势视口，宽屏两侧留白也交给同一个列表处理拖动。
        val bodyHorizontalPadding = ((statusWidth - settings.width.dp) / 2).coerceAtLeast(0.dp) + settings.resolvedHorizontalMargin.dp
        val statusColumns = ReaderStatusItems.columns(statusWidth.value, density.fontScale)
        val topItems = settings.visibleTopReadingStatusItems
        val bottomItems = settings.visibleReadingStatusItems
        // 预留空间只跟随配置、宽度和系统字体变化；时间与进度更新不会重新分页。
        val topStatusHeight = density.readerBarHeight(ReaderStatusItems.layout(topItems, statusColumns).size)
        val readingStatusBarHeight = density.readerBarHeight(ReaderStatusItems.layout(bottomItems, statusColumns).size)
        val persistentBottomHeight = readingStatusBarHeight + with(density) {
            (if(bookSpeech != null) speechControlsHeight.toDp() else 0.dp) +
                (if(settings.showPageButtons) pageButtonsHeight.toDp() else 0.dp)
        }
        // 隐藏状态栏时正文延伸到顶部，避免屏幕缺口仍留出整条空白；
        // 保留横屏两侧和底部安全区，目录与引导控件仍避让全部系统区域。
        val readingInsets = if(settings.hideStatusBar && topItems.isEmpty()) safeInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom) else safeInsets
        val bodyInsets = remember(readingInsets, topStatusHeight) {
            if(topStatusHeight == 0.dp) readingInsets else readingInsets.add(WindowInsets(top = topStatusHeight))
        }
        val safeTop = readingInsets.getTop(density)
        val persistentTopPx = if(topItems.isEmpty()) 0 else bodyInsets.getTop(density)
        fun atChapterBodyEnd(): Boolean {
            if(paragraphs.isEmpty()) return false
            if(settings.staticPagination) return eInk.ready && eInk.pages.isNotEmpty() && !eInk.canGoForward
            val layout = scroll.layoutInfo
            // 第 0 项是章标题，末段之后是按钮和留白。只检查末段是否已经读到视口内。
            val lastParagraph = chapterStart + paragraphs.size
            val item = layout.visibleItemsInfo.firstOrNull { it.index >= lastParagraph } ?: return false
            return item.index > lastParagraph || item.offset + item.size <= layout.viewportEndOffset
        }
        // 恢复定位或重新分页期间的中间画面不能覆盖真实进度。两种模式统一保存正文下标 + 1，
        // 因为滚动列表的第 0 项是章标题；字符偏移支持重排，像素偏移用于恢复原滚动布局。
        fun savePosition() {
            if(window.current !== section || (continuous && !settings.staticPagination &&
                scrollChapterId(scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == scroll.firstVisibleItemIndex }?.key) != chapterId &&
                (scroll.canScrollForward || section !== sections.lastOrNull()))) return
            if(bodySelection != null || leaving || readingLifecycle.lifecycle.currentState == Lifecycle.State.DESTROYED || seekTarget != null || !positionState.initialAnchorRestored || positionState.restoringAnchor || positionState.pendingScrollRestore != null || positionState.previousLayoutGeneration !== layoutGeneration || positionState.previousPagination != settings.staticPagination ||
                (if(settings.staticPagination) !eInk.ready || eInk.pages.isEmpty() else scroll.layoutInfo.totalItemsCount == 0 || scroll.layoutInfo.visibleItemsInfo.isEmpty())) return
            val visible = if(settings.staticPagination) eInk.anchor.let { Position(chapterId, it.paragraph + 1, 0, chapter.title, textOffset = it.textOffset) }
                else {
                    val paragraph = paragraphs.getOrNull(positionLayout.localItemIndex - 1)
                    // 页面销毁时文字测量可能已经卸载，不能把缺失几何当作字符 0 写回。
                    if(paragraph != null && paragraph.imageUrl == null && paragraph.localImageId == null &&
                        scrollLayouts[paragraph.index]?.parts?.size != paragraph.parts.size) return
                    val textOffset = positionLayout.scrollTextOffset(paragraph?.index)
                    Position(chapterId, positionLayout.localItemIndex, positionLayout.localItemOffset, chapter.title, textOffset = textOffset)
                }
            val source = paragraphs.getOrNull(visible.index - 1)?.index
            val physical = coordinates.toLocal(visible, source, atEnd = visible.index > paragraphs.size)
            val saved = c.store.state.value.positions[ref.key]?.takeIf { it.chapterId == physical.chapterId }
            // 末页可能从最后一段中间开始；应保留精确恢复锚点，
            // 另行记录读完状态，回看后再次到末页也遵循此规则。
            val chapterCompleted = saved?.chapterCompleted == true || atChapterBodyEnd()
            val next = physical.copy(chapterIndex = physical.chapterIndex ?: chapterProgress?.first ?: saved?.chapterIndex,
                chapterCount = chapterProgress?.second ?: saved?.chapterCount,
                chapterCompleted = chapterCompleted,
                anchorSource = WebDavProjection.anchorSource(settings),
                anchorTextHash = paragraphHash(paragraphs.getOrNull(visible.index - 1)))
            val previous = lastSavedPosition
            if(previous == null || previous.chapterId != next.chapterId || previous.index != next.index || previous.offset != next.offset || previous.textOffset != next.textOffset || previous.title != next.title ||
                previous.chapterIndex != next.chapterIndex || previous.chapterCount != next.chapterCount || previous.paragraphCount != next.paragraphCount || previous.chapterCompleted != next.chapterCompleted ||
                previous.sourceParagraph != next.sourceParagraph || previous.anchorSource != next.anchorSource || previous.anchorTextHash != next.anchorTextHash) {
                c.store.savePosition(ref, next, bookTitle = chapter.novelTitleZh?.takeIf(String::isNotBlank) ?: chapter.novelTitleJp.orEmpty())
                readerEntry?.savedStateHandle?.set("readerEpubPositionFile", next.chapterId)
                lastSavedPosition = next
            }
        }
        fun currentReadingPlace(): ReadingReturnPoint? {
            if(leaving || positionState.restoringAnchor || !positionState.initialAnchorRestored || (settings.staticPagination && !eInk.ready)) return null
            val paragraph = if(settings.staticPagination) eInk.anchor.paragraph else (positionLayout.localItemIndex - 1).coerceAtLeast(0)
            val source = if(!settings.staticPagination && positionLayout.localItemIndex == 0) null else paragraphs.getOrNull(paragraph)?.index
            return ReadingReturnPoint(Position(coordinates.first.id,
                index = if(settings.staticPagination) paragraph + 1 else positionLayout.localItemIndex,
                offset = if(settings.staticPagination) 0 else positionLayout.localItemOffset,
                title = chapter.title, textOffset = if(settings.staticPagination) eInk.anchor.textOffset else positionLayout.scrollTextOffset(source),
                sourceParagraph = source, anchorSource = WebDavProjection.anchorSource(settings),
                anchorTextHash = if(source == null) null else paragraphHash(paragraphs.getOrNull(paragraph))), source)
        }
        fun rememberReadingPlace() {
            val current = currentReadingPlace() ?: return
            returnPointJson = appJson.encodeToString(retainReadingReturnPoint(returnPoint, current))
        }
        val onChapterLoaded by rememberUpdatedState<(ReaderChapterTarget, AppController.ReaderHandoff) -> Unit>({ target, loaded ->
            if(!leaving && c.nav.currentBackStackEntry == readerEntry &&
                (!target.automatic || (autoReading && readingLifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)))) {
            val continueAutomatic = target.automatic && autoReading
            savePosition()
            c.readPreparedChapter(loaded)
            leaving = true
            c.nav.currentBackStackEntry?.savedStateHandle?.apply {
                // 切换章节会重建阅读器，需一并交接工具栏可见状态。
                set("readerMenuVisible", menu)
                if(continueAutomatic) set("readerAutoReading", true)
                set("readerTocQuery", tocQuery)
                set("readerTocReversed", tocReversed)
                set("readerTocIndex", tocScroll.firstVisibleItemIndex)
                set("readerTocOffset", tocScroll.firstVisibleItemScrollOffset)
                set("readerTocLocated", tocLocated)
                if(target.returnPoint != null) set("readerRestorePosition", appJson.encodeToString(target.returnPoint))
                else returnPointJson?.let { set("readerReturnPoint", it) }
                target.noteId?.let { set("readerNoteId", it) }
                target.noteParagraph?.let { set("readerNoteSourceIndex", it) }
                if(target.startAtEnd) set("readerStartAtEnd", true)
                target.epubFragment?.let { set(READER_EPUB_FRAGMENT, it) }
                target.searchMatch?.let { match ->
                    set("readerSearchParagraph", match.paragraph)
                    set("readerSearchPart", match.part)
                    set("readerSearchStart", match.start)
                    set("readerSearchEnd", match.end)
                }
            }
            }
        })
        val chapterLoad = remember(ref, chapterId, scope) {
            ReaderChapterLoad(scope, { id -> c.prepareReaderChapter(ref, id) }, { target, loaded -> onChapterLoaded(target, loaded) }, { it.friendlyMessage() })
        }
        cc.novelia.app.ui.components.base.NetworkRecoveryEffect(chapterLoad.failure, chapterLoad::retry)
        val reconnecting = cc.novelia.app.ui.components.base.networkReconnecting()
        var inlineChapterLoad by remember { mutableStateOf(false) }
        DisposableEffect(chapterLoad) { onDispose { chapterLoad.cancel() } }
        DisposableEffect(readingLifecycle, chapterLoad) {
            val observer = LifecycleEventObserver { _, event ->
                if(event == Lifecycle.Event.ON_PAUSE) {
                    autoReading = false
                    if(chapterLoad.target?.automatic == true) chapterLoad.cancel()
                }
            }
            readingLifecycle.lifecycle.addObserver(observer)
            onDispose { readingLifecycle.lifecycle.removeObserver(observer) }
        }
        val contentPanelsClosed = preferenceState == null && !editingTapZones && !search && (!toc || wideDirectory) &&
            !autoReadSheet && !replacementsSheet && (!bookSearch || sideSearch) && !nextVolumePrompt && !chapterTitleOpen &&
            references == null && referencePeek == null && !bookNotesOpen && bodySelection == null && selected == null && multiQuote == null && sharedQuote == null && note == null && illustration == null
        val panelsClosed = contentPanelsClosed && !speechSheet && epubNote == null
        val showTapTutorial = settings.tapPageTurn && !local.readerTapTutorialSeen && panelsClosed && !leaving &&
            !chapterLoad.loading && chapterLoad.error == null && positionState.initialAnchorRestored && !positionState.restoringAnchor && seekTarget == null &&
            (!settings.staticPagination || eInk.ready)
        val tapOverlayVisible = editingTapZones || showTapTutorial
        cc.novelia.app.ui.toolbar.ReportEdgeToolbarReaderState(readerEntry?.id, menu,
            blocked = !panelsClosed || showTapTutorial || leaving || !positionState.initialAnchorRestored,
            top = persistentTopPx + (if(menu) topOverlayHeight else 0), bottom = bottomOverlayHeight)
        val volumeKeysActive = panelsClosed && !showTapTutorial
        val hasScrollItems by remember(scroll) { derivedStateOf { scroll.layoutInfo.totalItemsCount > 0 } }
        val readingActivityEligible = panelsClosed && !showTapTutorial && !leaving && !chapterLoad.loading && chapterLoad.error == null &&
            positionState.initialAnchorRestored && !positionState.restoringAnchor && positionState.pendingScrollRestore == null &&
            positionState.previousLayoutGeneration === layoutGeneration && seekTarget == null &&
            (if(settings.staticPagination) eInk.ready && eInk.pages.isNotEmpty() else hasScrollItems) && c.nav.currentBackStackEntry == readerEntry
        val translationPrompt = translationRefreshPrompt(section, translationUpdatedAt,
            automatic = settings.autoRefreshTranslations && cacheGeneration == enteredCacheGeneration &&
                bookCacheGeneration == enteredBookCacheGeneration,
            ready = translationUpdatedAt > 0 && readingActivityEligible && lifecycleState.isAtLeast(Lifecycle.State.STARTED) &&
                !scroll.isScrollInProgress && !whole.navigating && !bookSearch && !autoReading && bookSpeech?.playing != true,
            freshness = { withContext(Dispatchers.IO) { chapterFreshness(c.store, ref, chapterId) } },
            fetch = { c.chapter(ref, chapterId, forceNetwork = true).first },
            onChanged = { if(whole.result != null || whole.busy) whole.invalidate() })
        val completeStatusCatalog = chapterProgress != null && !tocState.loading && tocState.error == null &&
            chapterProgress.second >= knownChapterCount
        // 读完判定使用整章末端的 spine 序号，精确续读位置仍指向屏顶所在的源文件。
        val statusPart = chapter.epubParts.lastOrNull() ?: currentPart
        val readingStatusPosition = remember(statusPart, coordinates, chapterProgress) {
            Position(statusPart.id, chapterIndex = statusPart.spineIndex.takeIf { it >= 0 } ?: chapterProgress?.first,
                chapterCount = chapterProgress?.second, paragraphCount = paragraphs.size)
        }
        val recordReadingStatus = rememberReaderReadingStatus(c, ref, currentPart.id, local.readingStatusToken(ref),
            readingActivityEligible, completeStatusCatalog,
            position = readingStatusPosition, atChapterEnd = { chapter.nextId == null && atChapterBodyEnd() })
        val recordReadingTimeInteraction = rememberReaderReadingTime(c, ref.key, bookTitle,
            local.readingStatistics.revision,
            eligible = local.readingStatistics.enabled && !local.historyPaused && panelsClosed && !showTapTutorial && !leaving &&
                !chapterLoad.loading && chapterLoad.error == null && positionState.initialAnchorRestored && !positionState.restoringAnchor &&
                seekTarget == null && (!settings.staticPagination || eInk.ready) && c.nav.currentBackStackEntry == readerEntry,
            automatic = autoReading, listening = speechPlayback?.bookKey == ref.key && speechPlayback?.playing == true)
        fun recordReadingInteraction() { recordReadingTimeInteraction(); recordReadingStatus(false) }
        fun leaveReader(destination: () -> Unit) {
            if(leaving) return
            recordReadingStatus(true)
            seekGeneration++; seekJob?.cancel(); seekTarget = null; chapterLoad.cancel()
            whole.close()
            savePosition(); leaving = true
            destination()
        }
        fun promptNextVolume() {
            recordReadingStatus(true)
            nextVolumePrompt = true
        }
        LaunchedEffect(volumeKeysActive) { if(volumeKeysActive) runCatching { focus.requestFocus() } }
        fun openChapter(id: String, startAtEnd: Boolean = false, match: ReadingTextMatch? = null, inline: Boolean = false,
            restore: ReadingReturnPoint? = null, followingSpeech: Boolean = false, automatic: Boolean = false, epubFragment: String? = null, targetNote: Note? = null) {
            if(leaving || id == chapterId) return
            if(!followingSpeech && !automatic) pauseReadingAutomation()
            seekGeneration++; seekJob?.cancel(); seekTarget = null
            inlineChapterLoad = inline
            chapterLoad.request(ReaderChapterTarget(id, startAtEnd, match, restore, automatic, epubFragment, targetNote?.id, targetNote?.paragraph))
        }
        fun openEpubTarget(target: EpubLinkTarget) {
            if(!ref.isLocal || leaving || chapterLoad.loading || positionState.restoringAnchor) return
            if(tocState.toc?.none { it.chapterId == target.chapterId } == true) return
            rememberReadingPlace()
            if(!coordinates.contains(target.chapterId)) {
                openChapter(target.chapterId, epubFragment = target.fragment.orEmpty())
                return
            }
            pauseReadingAutomation()
            val part = coordinates.part(target.chapterId)
            val source = part.anchors[target.fragment]?.let { readingSourceAnchor(chapter, part.start + it) }
                ?: part.start.takeIf { part != coordinates.first }
            val index = source?.let { anchor -> paragraphs.indexOfFirst { it.index >= anchor }.takeIf { it >= 0 } }
            scope.launch {
                if(settings.staticPagination) eInk.find(index ?: 0, 0, source)
                else scroll.scrollToItem(chapterStart + (index?.plus(1) ?: 0))
                savePosition()
            }
        }
        fun openEpubLink(href: String) {
            chapter.localContent?.links?.get(href)?.let(::openEpubTarget)
        }
        fun openTocEntry(item: TocItem) {
            val id = item.chapterId ?: return
            val fragment = item.epubFragment
            if(fragment != null || (chapter.epubParts.isNotEmpty() && coordinates.contains(id))) openEpubTarget(EpubLinkTarget(id, fragment))
            else if(id != chapterId) {
                rememberReadingPlace()
                openChapter(id)
            }
        }
        fun tocSourceParagraph() = if(ref.isLocal) paragraphs.getOrNull(firstParagraph)?.index?.minus(currentPart.start) else null
        fun returnToReadingPlace(target: ReadingReturnPoint?, fromSeek: Boolean = false) {
            if(target == null) return
            pauseReadingAutomation()
            searchGeneration++; searchJob?.cancel(); finding = false; activeMatch = null
            whole.navigating = false
            search = false; bookSearch = false; toc = false; focusManager.clearFocus()
            if(target.position.chapterId != coordinates.first.id) {
                openChapter(target.position.chapterId, restore = target)
                return
            }
            chapterLoad.cancel()
            seekGeneration++; seekJob?.cancel(); seekTarget = null
            searchJob = scope.launch {
                positionState.restoringAnchor = true
                try {
                    val resolved = target.resolvedPosition(paragraphs, settings)
                    val paragraphIndex = (resolved.index - 1).coerceAtLeast(0)
                    if(settings.staticPagination) eInk.find(paragraphIndex, resolved.textOffset, target.sourceIndex)
                    else {
                        val sameSeekLayout = fromSeek && seekOriginLayout === layoutGeneration
                        scroll.scrollToItem(chapterStart + resolved.index, if(sameSeekLayout) target.position.offset else resolved.offset)
                        val paragraph = paragraphs.getOrNull(paragraphIndex)
                        if(!sameSeekLayout && resolved.index > 0 && resolved.textOffset > 0 && paragraph != null && paragraph.imageUrl == null && paragraph.localImageId == null) {
                            val layout = snapshotFlow { scrollLayouts[paragraph.index] }.first { it != null && it.parts.size == paragraph.parts.size }!!
                            scroll.scrollToItem(chapterStart + resolved.index, layout.scrollOffsetAt(resolved.textOffset))
                        }
                        positionState.restoredScrollAnchor = RestoredScrollAnchor(layoutGeneration, resolved.index, scroll.firstVisibleItemScrollOffset, resolved.textOffset)
                    }
                    seekOriginJson = null
                    if(!fromSeek) returnPointJson = null
                } finally { positionState.restoringAnchor = false }
                savePosition()
            }
        }
        fun refreshChapter() {
            section.manualRefreshAt = translationUpdatedAt
            if(whole.result != null || whole.busy) whole.invalidate()
            pauseReadingAutomation()
            seekGeneration++; seekJob?.cancel(); seekTarget = null
            chapterLoad.cancel()
            refreshAnchor = if(settings.staticPagination) eInk.anchor.let { it.copy(
                anchorSource = WebDavProjection.anchorSource(settings), anchorTextHash = paragraphHash(paragraphs.getOrNull(it.paragraph))) }
                else ReadingRestoreAnchor(firstParagraph, paragraphs.getOrNull(firstParagraph)?.index,
                    positionLayout.scrollTextOffset(paragraphs.getOrNull(firstParagraph)?.index), WebDavProjection.anchorSource(settings),
                    paragraphHash(paragraphs.getOrNull(firstParagraph)))
            savePosition()
            loadId = chapterId
            version++
            scope.launch { tocState.ensureLoaded(chapterId, knownChapterCount, refresh = true) }
        }
        fun openNextVolume() {
            val target = nextVolume ?: return
            if(openingVolume || leaving) return
            openingVolume = true
            volumeError = null
            scope.launch(Dispatchers.Main.immediate) {
                try {
                    val id = withContext(Dispatchers.IO) {
                        val chapters = c.store.documentIndex(target.book.ref.id).chapters
                        chapters.firstOrNull { it.id == local.positions[target.book.ref.key]?.chapterId }?.id
                            ?: chapters.firstOrNull()?.id ?: error("下一分卷没有可阅读的章节")
                    }
                    savePosition(); leaving = true
                    c.nav.popBackStack(); c.read(target.book.ref, id)
                    c.nav.currentBackStackEntry?.savedStateHandle?.set("readerMenuVisible", menu)
                } catch(e: CancellationException) { throw e }
                catch(e: Exception) { leaving = false; volumeError = e.friendlyMessage() }
                finally { openingVolume = false }
            }
        }
        fun page(direction: Int) {
            recordReadingInteraction()
            pauseReadingAutomation()
            if(chapterLoad.loading || leaving) return
            seekGeneration++; seekJob?.cancel(); seekTarget = null
            if(settings.staticPagination) {
                if(!eInk.ready) return
                if(direction > 0 && !eInk.canGoForward && eInk.pages.isNotEmpty()) { if(chapter.nextId != null) openChapter(chapter.nextId) else if(nextVolume != null) promptNextVolume() }
                else if(direction < 0 && !eInk.canGoBack && eInk.pages.isNotEmpty()) chapter.prevId?.let { id ->
                    // 从章首向前翻页时，落在上一章末页。
                    openChapter(id, startAtEnd = true)
                }
                else { eInk.move(direction); savePosition() }
                return
            }
            val distance = scroll.layoutInfo.viewportSize.height.coerceAtLeast(1) * .85f
            scope.launch(Dispatchers.Main.immediate) { if(reducedMotion) scroll.scrollBy(distance * direction) else scroll.animateScrollBy(distance * direction, tween(AppMotion.Standard)) }
        }
        fun seekChapter(progress: Float) {
            recordReadingInteraction()
            pauseReadingAutomation()
            if(leaving || chapterLoad.loading || positionState.restoringAnchor || !positionState.initialAnchorRestored ||
                (settings.staticPagination && !eInk.ready)) return
            if(seekOriginJson == null) {
                val origin = currentReadingPlace() ?: return
                seekOriginJson = appJson.encodeToString(origin.copy(seekFraction = readingProgress.safeFraction()))
                seekOriginLayout = layoutGeneration
            }
            val generation = ++seekGeneration
            seekJob?.cancel()
            chapterPull.cancel()
            searchGeneration++; searchJob?.cancel(); finding = false; activeMatch = null
            positionState.restoredScrollAnchor = null
            val target = progress.safeFraction()
            seekTarget = target
            seekJob = scope.launch {
                try {
                    if(settings.staticPagination) eInk.seekPage(chapterSeekPage(target, eInk.pages.size))
                    else scroll.seekChapter(target, seekIndex, paragraphs, scrollLayouts, animate = !reducedMotion,
                        chapterStart = chapterStart, lastItem = if (section === sections.last()) scroll.layoutInfo.totalItemsCount - 1 else chapterStart + paragraphs.size)
                } finally {
                    // 已取消的预览不得覆盖新一轮拖动的待定位目标。
                    if(seekGeneration == generation) { seekTarget = null; savePosition() }
                }
            }
        }
        suspend fun revealMatch(match: ReadingTextMatch, markSearch: Boolean = true) = withContext(Dispatchers.Main.immediate) {
            val paragraph = paragraphs.getOrNull(match.paragraph) ?: return@withContext
            val textOffset = match.textOffset(paragraph, settings)
            if(markSearch) activeMatch = match
            if(settings.staticPagination) { eInk.find(match.paragraph, textOffset); savePosition() }
            else {
                val overlay = if(menu) (topOverlayHeight - (if(topItems.isEmpty()) safeTop else 0)).coerceAtLeast(0) else 0
                scroll.revealReadingLine(chapterStart + match.paragraph + 1, textOffset, paragraph.parts.size,
                    animate = !markSearch && !reducedMotion, overlay = overlay) { scrollLayouts[paragraph.index] }
                savePosition()
            }
        }
        fun openReferences(span: BodySpan? = null) {
            if(span != null && span.length > 4000) { c.message("请选取不超过 4000 字的摘录"); return }
            val pick = span?.first
            val part = if(pick == null) currentPart else coordinates.at(pick.paragraph.index)
            val start = coordinates.displayStart(part.id)
            val place = currentReadingPlace()?.position
            val row = if(pick == null) (place?.index ?: 0) - 1 else {
                val index = paragraphs.binarySearchBy(pick.paragraph.index) { it.index }
                if(index < 0) -index - 1 else index
            }
            val boundary = BookSearchBoundary(part.id, row - start, place?.textOffset ?: 0)
            val title = tocState.toc?.firstOrNull { it.chapterId == part.id }?.title?.ifBlank { null } ?: chapter.title
            val excerpt = if(span == null) null else ReferenceQuote(part.id, title,
                span.first.paragraph.index - part.start, span.quote.trim(),
                if(span.pieces.size > 1) span.last.paragraph.index - part.start else null)
            pauseReadingAutomation()
            focusManager.clearFocus()
            search = false
            menu = false
            endTermSelection()
            references = ReferenceWindow(part.id, title, paragraphs.subList(start, start + coordinates.count(part.id)),
                boundary, excerpt, pick?.let { TextPart(it.text.take(it.start), it.paragraph.parts[it.part].source) },
                excerpt?.paragraph ?: place?.sourceParagraph?.minus(part.start) ?: -1, chapterStart = part.start)
        }

        fun openBookSearch(returning: Boolean = false) {
            pauseReadingAutomation()
            focusManager.clearFocus()
            if(!returning || whole.anchor == null) {
                val place = currentReadingPlace()
                whole.anchor = place?.let {
                    BookSearchBoundary(currentPart.id, it.position.index - 1 - coordinates.displayStart(currentPart.id),
                        it.position.textOffset)
                }
            }
            if(returning) whole.scrollToSelection = true
            bookSearch = true
            if(wideDirectory) search = false
        }
        fun closeMatches() {
            whole.navigating = false
            bookSearch = false
            activeMatch = null
            searchGeneration++
            searchJob?.cancel()
        }
        fun openBookMatch(index: Int) {
            val match = whole.result?.matches?.getOrNull(index) ?: return
            if(leaving || chapterLoad.loading || positionState.restoringAnchor) return
            val here = coordinates.contains(match.chapterId)
            val localMatch = if(here) match.readingMatch.copy(
                paragraph = coordinates.displayStart(match.chapterId) + match.paragraph) else null
            if(localMatch != null && !match.matchesText(paragraphs.getOrNull(localMatch.paragraph), whole.query.trim())) {
                whole.invalidate()
                bookSearch = true
                return
            }
            rememberReadingPlace()
            pauseReadingAutomation()
            searchGeneration++
            searchJob?.cancel()
            finding = false
            whole.selected = index
            whole.collapsed = whole.collapsed - match.chapterId
            whole.navigating = true
            whole.scrollToSelection = true
            bookSearch = wideDirectory
            search = false
            menu = true
            focusManager.clearFocus()
            if(localMatch != null) searchJob = scope.launch {
                withFrameNanos { }
                revealMatch(localMatch)
            } else openChapter(match.chapterId, match = match.readingMatch)
        }
        fun bookmarkResult(match: BookTextMatch) {
            val entry = Note(UUID.randomUUID().toString(), ref.key, match.chapterId, match.sourceParagraph,
                match.snippet, "", bookTitle = bookTitle, chapterTitle = match.chapterLabel)
            c.store.update { state ->
                val existing = state.notes.firstOrNull { it.key == ref.key && it.chapterId == match.chapterId &&
                    it.paragraph == match.sourceParagraph && !it.marked }
                if(existing == null) state.copy(notes = state.notes + entry)
                else state.copy(notes = state.notes.map { if(it.id == existing.id) it.copy(bookmarked = true) else it })
            }
            c.message("已添加段落书签")
        }
        @Composable fun searchPanel(inline: Boolean) {
            BookSearchPanel(c, ref, chapterId, chapter, settings, whole, inline, { bookSearch = false },
                ::bookmarkResult, ::openBookMatch)
        }
        suspend fun revealSelectionFocus(span: BodySpan) {
            val p = span.focus
            val index = paragraphs.binarySearchBy(p.paragraph.index) { it.index }
            if (index >= 0 && paragraphs[index] == p.paragraph && !selectionGeometry.visible(p))
                revealMatch(ReadingTextMatch(index, p.part, p.focusOffset, p.focusOffset + 1), false)
        }
        // 重排或恢复 Activity 时，页首可能已变。恢复选区也要把活动手柄带回视口。
        LaunchedEffect(layoutGeneration) {
            val span = bodySelection ?: return@LaunchedEffect
            if (!spanPanel) {
                snapshotFlow { positionState.initialAnchorRestored && !positionState.restoringAnchor && (!settings.staticPagination || eInk.ready) }.first { it }
                if (span == bodySelection) revealSelectionFocus(span)
            }
        }
        LaunchedEffect(speechPlayback, lifecycleState, contentPanelsClosed, showTapTutorial, chapterLoad.loading, chapterLoad.error, layoutGeneration, seekTarget, reducedMotion) {
            val current = speechPlayback ?: return@LaunchedEffect
            if(!current.canFollow(ref.key, lifecycleState.isAtLeast(Lifecycle.State.RESUMED),
                    !contentPanelsClosed || showTapTutorial || leaving || chapterLoad.loading || chapterLoad.error != null || seekTarget != null) || c.nav.currentBackStackEntry != readerEntry) return@LaunchedEffect
            snapshotFlow { positionState.initialAnchorRestored && !positionState.restoringAnchor && (!settings.staticPagination || eInk.ready) }.first { it }
            if(current.chapterId != coordinates.first.id) openChapter(requireNotNull(current.chapterId), followingSpeech = true)
            else spokenMatch?.let { revealMatch(it, markSearch = false) }
        }
        LaunchedEffect(autoReading, menu, panelsClosed, showTapTutorial, chapterLoad.error) {
            if(menu || !panelsClosed || showTapTutorial || chapterLoad.error != null) autoReading = false
            if(!autoReading && chapterLoad.loading && chapterLoad.target?.automatic == true) chapterLoad.cancel()
        }
        LaunchedEffect(autoReading, lifecycleState, layoutGeneration, chapterLoad.loading, panelsClosed, menu, continuous, nextBoundary) {
            if(!autoReading || menu || !panelsClosed || chapterLoad.loading || leaving ||
                !lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
            snapshotFlow { positionState.initialAnchorRestored && !positionState.restoringAnchor &&
                (!settings.staticPagination || eInk.ready) }.first { it }
            val discrete = settings.staticPagination || eInkInteraction
            var previousFrame = android.os.SystemClock.elapsedRealtime()
            var lastAutoSave = previousFrame
            while(autoReading) {
                val atEnd = if(settings.staticPagination) !eInk.canGoForward else !scroll.canScrollForward
                delay(if(discrete || atEnd) settings.resolvedAutoReadIntervalSeconds * 1000L else 32L)
                if(!autoReading || !readingLifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
                if(atEnd) {
                    if (continuous) {
                        val tail = window.chapters.last()
                        if (nextBoundary?.failure != null) { autoReading = false; return@LaunchedEffect }
                        if (scroll.canScrollForward || tail.chapter.nextId != null ||
                            scrollChapterId(scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.key) != tail.id) continue
                    }
                    if(!continuous && chapter.nextId != null) openChapter(chapter.nextId, automatic = true)
                    else {
                        autoReading = false
                        if(nextVolume != null) promptNextVolume() else c.message("已到末章，自动阅读已暂停")
                    }
                    return@LaunchedEffect
                }
                if(settings.staticPagination) { eInk.move(1); savePosition() }
                else {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val distance = if(discrete) scroll.layoutInfo.viewportSize.height * .85f
                        else autoReadDistance(settings, density.density, now - previousFrame)
                    scroll.scrollBy(distance)
                    previousFrame = now
                    // 持续滚动不会触发原有“停止滚动 500 ms”保存，需要周期性落盘。
                    if(now - lastAutoSave >= 2000) { savePosition(); lastAutoSave = now }
                }
            }
        }
        fun findNext(direction: Int = 1) {
            pauseReadingAutomation()
            if(query.isBlank() || finding) return
            val term = query.trim()
            focusManager.clearFocus()
            finding = true
            val generation = ++searchGeneration
            searchJob = scope.launch(Dispatchers.Main.immediate) {
                try {
                    val matches = if(matchedQuery == term) chapterMatches else withContext(Dispatchers.Default) {
                        val jobContext = currentCoroutineContext()
                        findReadingTextMatches(paragraphs, term) { jobContext.ensureActive() }
                    }
                    if(query.trim() != term) return@launch
                    chapterMatches = matches
                    matchedQuery = term
                    if(matches.isEmpty()) {
                        activeMatch = null
                        c.message("没有找到匹配文字")
                    } else {
                        val offset = if(settings.staticPagination) eInk.textOffset else positionLayout.scrollTextOffset(paragraphs.getOrNull(firstParagraph)?.index)
                        val visibleParagraph = if(settings.staticPagination) eInk.paragraph else firstParagraph
                        val next = nextReadingMatchIndex(matches, activeMatch, direction, visibleParagraph, offset) { match -> match.textOffset(paragraphs[match.paragraph], settings) }
                        rememberReadingPlace()
                        revealMatch(matches[next])
                    }
                } finally { if(generation == searchGeneration) finding = false }
            }
        }
        // 点击词条与按下返回键可能发生在同一帧。复用阅读页的回调，避免切换处理器时退出正文。
        BackHandler(referencePeek != null || panelsClosed && !showTapTutorial) {
            if(referencePeek != null) referencePeek = null
            else if(chapterLoad.loading || chapterLoad.error != null) chapterLoad.cancel()
            else if(bookSearch) bookSearch = false
            else if(whole.navigating) closeMatches()
            else leaveReader(c::back)
        }
        key(section) { ReaderPositionEffects(positionLayout, ref, chapterId, chapterProgress) { savePosition() } }
        if (continuous && !selectingQuote && bodySelection == null && illustration == null && references == null && referencePeek == null &&
            seekTarget == null && !leaving && !chapterLoad.loading && !positionState.restoringAnchor) {
            TrackScrollChapter(window, scroll, sections)
        }
        var arrivalApplied by remember { mutableStateOf(false) }
        LaunchedEffect(arrivalMatch, layoutGeneration) {
            if(arrivalMatch != null && !arrivalApplied) {
                snapshotFlow { positionState.initialAnchorRestored && !positionState.restoringAnchor }.first { it }
                if(menu) snapshotFlow { topOverlayHeight }.first { it > 0 }
                val selectedMatch = whole.current
                if(whole.navigating && selectedMatch != null && !selectedMatch.matchesText(paragraphs.getOrNull(arrivalMatch.paragraph), whole.query.trim())) {
                    activeMatch = null
                    whole.invalidate()
                    bookSearch = true
                } else revealMatch(arrivalMatch)
                arrivalApplied = true
            }
        }
        // 云端历史只记录章节，精确段落/字符位置仍保存在本机；同步失败不阻断当前阅读。
        LaunchedEffect(chapterId) {
            if(c.session.profile.value != null && !ref.isLocal && !local.historyPaused) {
                try { c.cloudMutation("PUT", "user/read-history/${ref.key}", chapterId, "text/plain") }
                catch(e: CancellationException) { throw e }
                catch(_: Exception) { /* 历史同步失败时，本地阅读进度仍然可用。 */ }
            }
        }
        // 阅读器专用颜色仅作用于正文页面，所有设置弹层继承应用主题。
        ReaderPageTheme(settings.resolvedTheme == "monochrome") {
        val browsing = whole.navigating && whole.current != null && !search
        val secondaryHits = remember(browsing, whole.result, coordinates, paragraphs, whole.selected) {
            if(!browsing) emptyList() else whole.result?.matches.orEmpty().mapIndexedNotNull { i, hit ->
                if(i == whole.selected || !coordinates.contains(hit.chapterId)) return@mapIndexedNotNull null
                val offset = coordinates.displayStart(hit.chapterId) + hit.paragraph
                if(!hit.matchesText(paragraphs.getOrNull(offset), whole.query.trim())) return@mapIndexedNotNull null
                ReaderHighlightLayer(hit.readingMatch.copy(paragraph = offset), .38f)
            }
        }
        val primaryHits = rememberReaderHighlightLayers(if(search) activeMatch else spokenMatch ?: activeMatch,
            animate = !reducedMotion && !search && !browsing)
        val highlightLayers = remember(secondaryHits, primaryHits) {
            if(secondaryHits.isEmpty()) primaryHits else secondaryHits + primaryHits
        }
        Row(Modifier.fillMaxSize().background(background).testTag(if(wide) "reader-wide-layout" else "reader-compact-layout")) {
        if(sideSearch) {
            Surface(Modifier.width(searchWidth).fillMaxHeight().windowInsetsPadding(safeInsets).testTag("book-search-side")) {
                searchPanel(true)
            }
            VerticalDivider(Modifier.fillMaxHeight())
        } else if(inlineToc) {
            Surface(Modifier.width(292.dp).fillMaxHeight().windowInsetsPadding(safeInsets),
                color = if (background == Color.Transparent) Color.Transparent else MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface) {
                Column {
                AppTextButton(onClick = { setWideToc(false) }, modifier = Modifier.align(Alignment.End).testTag("reader-hide-wide-toc")) { Text("收起目录") }
                ReaderTocPane(c, ref, tocState, { scope.launch { tocState.ensureLoaded(chapterId, knownChapterCount, refresh = true) } }, currentPart.id, tocScroll, tocQuery, { tocQuery = it }, tocReversed, { tocReversed = it }, tocLocateRequest, { tocLocateRequest = 0; tocLocated = true }, ::openTocEntry,
                    includeUnlisted = epubTocIncludeUnlisted, byReadingOrder = epubTocByReadingOrder,
                    sourceParagraph = tocSourceParagraph(), anchors = currentPart.anchors)
                }
            }
            VerticalDivider(Modifier.fillMaxHeight())
        }
        Box(Modifier.weight(1f).fillMaxHeight().background(background).focusRequester(focus).onPreviewKeyEvent { event ->
            val direction = readerKeyDirection(event.nativeKeyEvent.keyCode, settings.volumeKeys, settings.pageTurnAxis)
            if(volumeKeysActive && !seekFocused && direction != 0) {
                if(event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) page(direction)
                true
            } else false
        }.focusable()) {
            Box(Modifier.matchParentSize().semantics { if(tapOverlayVisible) hideFromAccessibility() }) {
            // 两种模式均使用固定正文视口；工具栏是同级浮层，
            // 不得给正文布局增加内边距或尺寸约束。
            val bodyInputEnabled = volumeKeysActive && !leaving && !chapterLoad.loading && !positionState.restoringAnchor && positionState.initialAnchorRestored && seekTarget == null
            val openToc: () -> Unit = { if(wideDirectory) { setWideToc(true); tocQuery = ""; tocLocateRequest++ } else toc = true }
            val onBodyMenuTap: () -> Unit = { if (bodySelection != null) finishSelection() else menu = !menu }
            val tapNavigation = rememberReaderTapNavigation(settings.tapPageTurn, bodyInputEnabled, onBodyMenuTap, { page(it) },
                settings.resolvedTapZoneMap, openToc, showFeedback = settings.tapPageTurnFeedbackEnabled(eInkInteraction))
            val openImage: (ReadingParagraph) -> Unit = { paragraph ->
                if (bodyInputEnabled) {
                    tapNavigation.cancel()
                    pauseReadingAutomation()
                    illustration = paragraph.index
                }
            }
            val chapterEndSeen = remember(sections.last()) { mutableStateOf(false) }
            val chapterEnd: @Composable (ScrollChapter) -> Unit = { endSection ->
                val endChapter = endSection.chapter
                Column(Modifier.fillMaxWidth().graphicsLayer { alpha = if(tapOverlayVisible) 0f else 1f }, horizontalAlignment = Alignment.CenterHorizontally) {
                    ReaderChapterCompletion(foreground, chapterEndSeen) {
                        if(settings.showScrollPageButtons) {
                            if(!continuous && endChapter.nextId != null) AppButton(onClick = { openChapter(endChapter.nextId, inline = true) }, modifier = Modifier.heightIn(min = 48.dp), enabled = !leaving && !chapterLoad.loading) { Text("阅读下一章") }
                            else if(endChapter.nextId == null && nextVolume != null) {
                                Text("下一分卷：${nextVolume.book.title}", color = foreground, modifier = Modifier.padding(bottom = 12.dp))
                                AppButton(onClick = ::promptNextVolume, modifier = Modifier.heightIn(min = 48.dp), enabled = !leaving) { Text("阅读下一分卷") }
                            } else if(endChapter.nextId == null) AppOutlinedButton(onClick = { leaveReader { c.returnToBookContents(ref, if (endSection === section) currentPart.id else endSection.id) } },
                                modifier = Modifier.heightIn(min = 48.dp), enabled = !leaving) { Text("返回目录") }
                        }
                    }
                    if(!continuous && endChapter.nextId != null && settings.pullToNextChapter) {
                        Spacer(Modifier.height(8.dp))
                        ReaderChapterPullHint(chapterPull.progress, chapterPull.active, chapterPull.ready,
                            inlineChapterLoad && chapterLoad.loading, foreground,
                            Modifier.chapterPullHintPosition(menu, chapterEndClearance, scroll, rowPager.takeIf { settings.rowPagination }))
                    }
                    // 常驻栏由正文视口单独避让，菜单动画不能改变章末的滚动边界。
                    Spacer(Modifier.height(chapterEndClearance))
                }
            }
            val marking = BodyMarking(bodySelection.takeUnless { spanPanel }, selectionGeometry, foreground, { pick, hit ->
                if (bodyInputEnabled || bodySelection != null) {
                    tapNavigation.cancel()
                    pauseReadingAutomation()
                    menu = false
                    val found = matchedBodyNotes(pick).filter { hit in it.second.start until it.second.end }
                        .minWithOrNull(compareBy({ it.first.quote.length }, { it.first.id }))
                    spanPanel = false
                    bodySelection = found?.let { (note, range) ->
                        selectionDocument.reopen(note, pick.copy(start = range.start, end = range.end))
                    } ?: BodySpan(pick)
                }
            }, finishSelection)
            val showPreview by rememberUpdatedState<(ReferencePeek) -> Unit>({ preview ->
                if(bodyInputEnabled) {
                    tapNavigation.cancel()
                    pauseReadingAutomation()
                    menu = false
                    referencePeek = preview
                }
            })
            val actions = if(referenceIndexes.isEmpty()) emptyMap() else sections.associateWith { displayed ->
                key(displayed) {
                    remember(displayed.paragraphs, referenceIndexes, settings.epubFootnotePopup) {
                        ReferenceActions(displayed, referenceIndexes, settings.epubFootnotePopup) { showPreview(it) }
                    }
                }
            }
            CompositionLocalProvider(LocalBodyMarking provides marking, LocalReferenceActions provides actions[section]) {
            Box(Modifier.matchParentSize().selectionHandles(selectionGeometry, marking.selection, selectionDocument,
                settings.staticPagination, settings.horizontalPageTurn, settings.pageTurnAxis, { bodySelection = it }, { c.message(it) }, finishSelection) { direction ->
                if (settings.staticPagination) {
                    if (if (direction > 0) eInk.canGoForward else eInk.canGoBack) eInk.move(direction)
                } else scroll.scrollBy(with(density) { 20.dp.toPx() } * direction)
            }) {
            if(settings.staticPagination) {
                val bodyModifier = Modifier.testTag("reader-page").then(readerInteractionModifier { recordReadingInteraction(); pauseReadingAutomation() })
                    .align(Alignment.TopCenter).fillMaxHeight().windowInsetsPadding(bodyInsets)
                    .padding(bottom = persistentBottomHeight)
                    .fillMaxWidth().onGloballyPositioned { selectionGeometry.textViewport = it }
                if(settings.rowPagination) RowPagedReader(paragraphs, settings, rowPager, bodyModifier,
                    imageModel = imageOf, onOpenImage = openImage,
                    onToggleMenu = onBodyMenuTap, onSelect = { selectedIndex = it.index }, onPage = { page(it) },
                    background = background, foreground = foreground, activeMatch = if(search) activeMatch else spokenMatch ?: activeMatch, annotations = annotations,
                    highlightLayers = highlightLayers,
                    interactionEnabled = bodyInputEnabled, contentPadding = PaddingValues(horizontal = settings.resolvedHorizontalMargin.dp, vertical = settings.resolvedVerticalMargin.dp), onNavigate = openToc,
                    onNote = { pauseReadingAutomation(); epubNote = it }, chapterTitle = chapter.title, titleLanguage = chapter.headingLanguage, onLink = ::openEpubLink,
                    onSavePosition = { savePosition() }, chapterPull = chapterPull,
                    onNextChapter = chapter.nextId?.let { id -> { openChapter(id, inline = true) } }, chapterEnd = { chapterEnd(section) })
                else EInkPage(paragraphs, settings, fixedPager, bodyModifier,
                imageModel = imageOf, onOpenImage = openImage,
                onToggleMenu = onBodyMenuTap, onSelect = { selectedIndex = it.index }, onPage = { page(it) },
                background = background, foreground = foreground, activeMatch = if(search) activeMatch else spokenMatch ?: activeMatch, annotations = annotations,
                highlightLayers = highlightLayers,
                interactionEnabled = bodyInputEnabled, contentPadding = PaddingValues(horizontal = settings.resolvedHorizontalMargin.dp, vertical = settings.resolvedVerticalMargin.dp), onNavigate = openToc,
                onNote = { pauseReadingAutomation(); epubNote = it }, chapterTitle = chapter.title, titleLanguage = chapter.headingLanguage, onLink = ::openEpubLink,
                pageColumns = if(dualPage) 2 else 1, verticalFolds = verticalFolds)
            } else LazyColumn(state = scroll, userScrollEnabled = bodySelection == null, overscrollEffect = null, modifier = Modifier.testTag("reader-scroll")
                .then(readerInteractionModifier { recordReadingInteraction(); pauseReadingAutomation() }).align(Alignment.TopCenter).fillMaxHeight()
                .windowInsetsPadding(bodyInsets).padding(bottom = persistentBottomHeight).fillMaxWidth()
                .onSizeChanged { size ->
                    if(viewportWidth != 0 && viewportWidth != size.width && positionLayout.localItemIndex > 0)
                        positionState.pendingScrollRestore = ReadingRestoreAnchor(positionState.scrollAnchor.first, positionState.scrollAnchor.third, positionState.scrollAnchor.second)
                    viewportWidth = size.width
                }
                .clipToBounds()
                .readerTapFeedback(tapNavigation, foreground, settings.eInkMode || eInkInteraction)
                .readerTapNavigation(tapNavigation)
                .readerChapterOverscroll(scroll, chapterPull, !continuous && settings.pullToNextChapter && chapter.nextId != null && !leaving && !chapterLoad.loading && seekTarget == null && !positionState.restoringAnchor && volumeKeysActive) {
                    chapter.nextId?.let { openChapter(it, inline = true) }
                }
                .graphicsLayer { translationY = -chapterPullOffset }
                // 上下页边距属于视口；放在列表内容里会随章节滚走，章中正文仍会贴住屏幕边缘。
                // 留白保留在手势范围内，只缩小、裁切正文的滚动区域。
                .padding(vertical = settings.resolvedVerticalMargin.dp).clipToBounds().onGloballyPositioned { selectionGeometry.textViewport = it }
                , contentPadding = PaddingValues(horizontal = bodyHorizontalPadding), verticalArrangement = Arrangement.spacedBy(settings.resolvedParagraphSpacing.dp)) {
                for (displayed in sections) {
                    val isCurrent = displayed === section
                    val displayedParagraphs = displayed.paragraphs.orEmpty()
                    val displayedAnnotations = annotationsByChapter[displayed].orEmpty()
                    item("${displayed.id}|title", contentType = "title") {
                        Column(Modifier.fillMaxWidth().clickable(
                            interactionSource = remember { MutableInteractionSource() }, indication = null,
                            onClickLabel = "显示或收起阅读工具栏", onClick = tapNavigation::click)) {
                            if (displayed === sections.first() && previousBoundary?.failure != null) {
                                AppTextButton(onClick = previousBoundary::retry) { Text("重试加载上一章") }
                            }
                            if(chapterHeading(displayed.chapter.title, displayedParagraphs) != null) {
                                Text(remember(readerFont, displayed.chapter.title, displayed.chapter.headingLanguage) { readerFont.style(AnnotatedString(displayed.chapter.title), displayed.chapter.headingLanguage) }, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium.copy(lineHeightStyle = ReaderLineHeightStyle),
                                    fontSize = with(density) { (settings.typographyDp!!.fontSize * 1.25f).dp.toSp() },
                                    lineHeight = (1f + settings.typographyDp!!.lineSpacing / (settings.typographyDp!!.fontSize * 1.25f)).em,
                                    letterSpacing = (settings.typographyDp!!.letterSpacing / (settings.typographyDp!!.fontSize * 1.25f)).em,
                                    color = foreground, fontFamily = readerFont.chinese.family, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(12.dp))
                            }
                            Text(if(ref.isLocal) "本地小说" else (providers[ref.provider].orEmpty() + " · " + if(settings.mode == "jp") "日文原文" else "机翻阅读"), style = MaterialTheme.typography.labelMedium, color = foreground.copy(alpha = .65f))
                            if(remember(displayedParagraphs) { displayedParagraphs.any { it.fallback } }) Text("部分段落暂无所选译文，显示原文。", style = MaterialTheme.typography.labelMedium, color = foreground.copy(alpha = .7f))
                            if(remember(displayedParagraphs) { displayedParagraphs.any { it.replacementsSkipped } }) Text("部分段落替换后过长，已保留替换前的正文。", style = MaterialTheme.typography.labelMedium, color = foreground.copy(alpha = .7f))
                        }
                    }
                    itemsIndexed(displayedParagraphs, key = { _, p -> "${displayed.id}|p${p.index}" }, contentType = { _, p ->
                        when {
                            p.imageUrl != null || p.localImageId != null -> "image"
                            p.parts.any { it.inline.isNotEmpty() } -> "inline"
                            else -> "paragraph"
                        }
                    }) { paragraphIndex, paragraph ->
                        if (isCurrent) DisposableEffect(paragraph.index, scrollLayouts) {
                            onDispose { scrollLayouts.remove(paragraph.index) }
                        }
                        val image = remember(ref, paragraph.imageUrl, paragraph.localImageId) {
                            imageOf(paragraph)
                        }
                        if(image != null) ReaderIllustration(image, foreground, paragraph.imageDescription,
                            onExpand = { if (bodyInputEnabled) { window.focus(displayed); openImage(paragraph) } }, onToggleMenu = tapNavigation::click)
                        else CompositionLocalProvider(LocalBodyMarking provides marking.takeIf { isCurrent },
                            LocalReferenceActions provides actions[displayed]) {
                            ReaderTextParagraph(paragraph, settings, layoutGeneration, foreground, tapNavigation::click,
                                onSelect = { window.focus(displayed); selectedIndex = paragraph.index },
                                activeMatch = (if(search) activeMatch else spokenMatch ?: activeMatch)?.takeIf { isCurrent && it.paragraph == paragraphIndex },
                                fonts = readerFont, annotations = displayedAnnotations.filter { it.match.paragraph == paragraphIndex },
                                onNote = { if (bodyInputEnabled) { tapNavigation.cancel(); pauseReadingAutomation(); epubNote = it } },
                                onLink = { if(bodyInputEnabled) { tapNavigation.cancel(); displayed.chapter.localContent?.links?.get(it)?.let(::openEpubTarget) } },
                                highlightLayers = highlightLayers.filter { isCurrent && it.match.paragraph == paragraphIndex }) { part, lines ->
                                if (isCurrent) {
                                    val parts = scrollLayouts[paragraph.index]?.parts.orEmpty()
                                    if(parts[part] != lines) scrollLayouts[paragraph.index] = ParagraphScrollLayout(parts + (part to lines))
                                }
                            }
                        }
                    }
                }
                val tail = sections.last()
                item("${tail.id}|end", contentType = "footer") {
                    if (continuous && tail.chapter.nextId != null && nextBoundary != null) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            val failure = nextBoundary.failure
                            if (failure == null) Text("正在加载下一章…", color = foreground)
                            else {
                                Text(failure.friendlyMessage(), color = foreground)
                                AppTextButton(onClick = nextBoundary::retry) { Text("重试加载下一章") }
                            }
                        }
                    } else if (!continuous || tail.chapter.nextId == null) chapterEnd(tail)
                }
            }
            }
            }
            // 分区配置和教程只叠在正文上；暂时移除工具栏、翻页、朗读和进度浮层。
            // 保留已测得的高度，避免进出配置时改变正文视口或章末留白。
            if(!tapOverlayVisible) {
            // 进度随行变化，只在进度条和百分比实际显示时读取，避免让正文随每一行重组。
            val barState = ReaderBarState(bookTitle.ifBlank { "未命名作品" }, chapter.title, { seekTarget ?: readingProgress },
                eInk.ready, eInk.pages.size, eInk.pageIndex, eInk.visiblePageCount)
            val devices = rememberReaderBarDevices(topItems + bottomItems)
            val showChapterTitle = { pauseReadingAutomation(); chapterTitleOpen = true }
            Column(Modifier.align(Alignment.TopCenter)) {
            if(topItems.isNotEmpty()) ReaderReadingStatusBar(barState, settings, statusColumns, foreground,
                Modifier.fillMaxWidth().background(toolbarBackground)
                    .windowInsetsPadding(readingInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).height(topStatusHeight),
                top = true, devices = devices, onChapterTitle = showChapterTitle)
            val topModifier = if(topItems.isEmpty()) Modifier else Modifier.consumeWindowInsets(readingInsets.only(WindowInsetsSides.Top))
            val canNavigate = !leaving && !chapterLoad.loading && !positionState.restoringAnchor && positionState.initialAnchorRestored
            // 正文从顶栏下方经过时，保持搜索词和命中计数清晰。
            val topBackground = if(search || browsing) colors.toolbar.copy(alpha = 1f) else toolbarBackground
            if(browsing) {
                BookMatchNavigation(whole, canNavigate, menu, reducedMotion, topBackground, foreground,
                    topModifier, { topOverlayHeight = it }, ::openBookMatch, { openBookSearch(returning = true) },
                    returnPoint?.let { point -> { returnToReadingPlace(point) } }, ::closeMatches)
            } else ReaderTopToolbar(
                state = ReaderTopToolbarState(chapter.title, ref.isLocal, leaving, translationPrompt,
                    returnPoint != null, canNavigate, speechStatus),
                search = ReaderChapterSearchState(search, query, finding, chapterMatches.indexOf(activeMatch), chapterMatches.size),
                menu = menu, reducedMotion = reducedMotion, toolbarBackground = topBackground, foreground = foreground,
                modifier = topModifier,
                onHeightChanged = { topOverlayHeight = it },
                onBack = { leaveReader(c::back) },
                onRefresh = { refreshChapter() }, onToggleSearch = { if(search) focusManager.clearFocus(); search = !search },
                onSpeech = { autoReading = false; speechSheet = true },
                onAutoRead = { autoReading = false; autoReadSheet = true }, onReturnToReading = { returnToReadingPlace(returnPoint) },
                onQueryChange = { searchGeneration++; searchJob?.cancel(); finding = false; query = it; activeMatch = null; chapterMatches = emptyList(); matchedQuery = "" },
                onFind = { findNext(it) }, onBookSearch = { openBookSearch() },
            )
            }
            ReaderBottomToolbar(
                state = ReaderBottomToolbarState(
                    previousPageEnabled = if(settings.staticPagination) eInk.ready && (eInk.canGoBack || (eInk.pages.isNotEmpty() && chapter.prevId != null)) else scroll.canScrollBackward,
                    nextPageEnabled = if(settings.staticPagination) eInk.ready && (eInk.canGoForward || (eInk.pages.isNotEmpty() && (chapter.nextId != null || nextVolume != null))) else scroll.canScrollForward,
                    seekEnabled = !leaving && !chapterLoad.loading && !positionState.restoringAnchor && positionState.initialAnchorRestored &&
                        (if(settings.staticPagination) eInk.ready && eInk.pages.size > 1 else paragraphs.isNotEmpty() && (scroll.canScrollForward || scroll.canScrollBackward)),
                    previousChapterEnabled = chapter.prevId != null && !leaving && !chapterLoad.loading,
                    nextChapterEnabled = (chapter.nextId != null || nextVolume != null) && !leaving && !chapterLoad.loading,
                    nextIsVolume = chapter.nextId == null && nextVolume != null,
                    reading = barState, wide = wideDirectory, seekOrigin = seekOrigin?.seekFraction,
                ),
                settings = settings, menu = menu && !search && !browsing && !sideSearch, reducedMotion = reducedMotion, toolbarBackground = toolbarBackground,
                foreground = foreground, readingStatusBarHeight = readingStatusBarHeight, statusColumns = statusColumns, devices = devices, modifier = Modifier.align(Alignment.BottomCenter),
                onChapterTitle = showChapterTitle,
                onHeightChanged = { bottomOverlayHeight = it }, onPage = { page(it) }, onSeek = { seekChapter(it) },
                seekExcerpt = { target ->
                    val anchor = if(settings.staticPagination) {
                        val pages = eInk.pages
                        val page = spreadStart(chapterSeekPage(target, pages.size), pages.size, eInk.visiblePageCount)
                        pages.getOrNull(page)?.lines?.firstOrNull { it.paragraph >= 0 }?.let { ChapterSeekAnchor(it.paragraph, it.start) }
                    } else seekIndex.anchorAt(target)
                    anchor?.excerpt(paragraphs, settings).orEmpty().ifBlank { chapter.title }
                },
                onUndoSeek = seekOrigin?.let { origin ->
                    { returnToReadingPlace(origin, fromSeek = true) }
                },
                onSeekFocusChanged = { seekFocused = it }, onPreviousChapter = { chapter.prevId?.let { openChapter(it) } },
                onNextChapter = { if(chapter.nextId != null) openChapter(chapter.nextId) else promptNextVolume() },
                onToc = { if(wideDirectory) { setWideToc(!settings.showWideToc); if(!settings.showWideToc) tocLocateRequest++ } else toc = true },
                onReferences = { openReferences() },
                onBookmark = { pauseReadingAutomation(); bookNotesOpen = true }, onPreferences = { preferenceState = ReaderPreferencesState() },
                onSpeechHeightChanged = { speechControlsHeight = it },
                onPageButtonsHeightChanged = { pageButtonsHeight = it },
                speechControls = if(bookSpeech == null) null else { {
                    ReaderSpeechDock(bookSpeech, speechStatus,
                        onPrevious = { stepSpeech("previous") }, onNext = { stepSpeech("next") },
                        onPause = { speechAction("pause") }, onResume = { speechAction("resume") },
                        onStop = { speechAction("stop") }, onFollow = ReadAloudService::follow,
                        onExpand = { speechSheet = true }, containerColor = toolbarBackground.copy(alpha = 1f), contentColor = foreground,
                        modifier = Modifier.windowInsetsPadding(safeInsets.only(WindowInsetsSides.Horizontal)))
                } },
            )
            referencePeek?.let { peek ->
                ReaderAnnotationTheme(colors) {
                    ReaderReferenceCallout(peek, Modifier.matchParentSize().windowInsetsPadding(bodyInsets).imePadding()
                        .padding(bottom = persistentBottomHeight).padding(horizontal = 8.dp, vertical = 8.dp),
                        dismiss = { referencePeek = null }) { entry ->
                        referencePeek = null
                        references = peek.at.copy(direct = entry)
                    }
                }
            }
            bodySelection?.takeIf { !spanPanel && selectionGeometry.drag == null }?.let { span ->
                val candidate = remember(span, chapterNotes, local.lastNoteColor) { noteFor(span) }
                val existing = chapterNotes.firstOrNull { it.id == candidate.id }
                val fragments = selectionGeometry.nodes.mapNotNull { it.fragment }
                if (fragments.isNotEmpty()) {
                    ReaderAnnotationTheme(colors) {
                        ReaderAnnotationCallout(span, fragments, existing, existing?.markColor ?: local.lastNoteColor,
                            onColor = { chooseColor(it, existing) },
                            onUnderline = { saveAnnotation(candidate, null); finishSelection() },
                            onSaveText = { saveAnnotation(candidate, it) },
                            onDelete = { existing?.let(::deleteNote); finishSelection() },
                            onCompare = { spanPanel = true }, onLookup = ::lookupExcerpt, onClose = finishSelection,
                            onGlossary = { collectTerm(span) }, onReferences = { openReferences(span) },
                            modifier = Modifier.matchParentSize().windowInsetsPadding(bodyInsets).imePadding()
                                .padding(bottom = persistentBottomHeight).padding(horizontal = 4.dp, vertical = 8.dp))
                    }
                }
            }
            if(panelsClosed && !leaving && !chapterLoad.loading && chapterLoad.error == null && !browsing && !sideSearch) {
                c.referenceAiTask(ref)?.let { task ->
                    ReferenceAiTaskEntry(task, Modifier.align(Alignment.BottomEnd).windowInsetsPadding(readingInsets)
                        .padding(bottom = with(density) { (bottomOverlayHeight - readingInsets.getBottom(density)).coerceAtLeast(0).toDp() })
                        .padding(12.dp).widthIn(max = 280.dp), compact = true) {
                        openReferences()
                        resumeReferenceAi = true
                    }
                }
            }
            if(autoReading) Surface(Modifier.align(Alignment.TopEnd).windowInsetsPadding(bodyInsets).padding(12.dp)
                .testTag("reader-auto-reading").clickable { autoReading = false },
                color = toolbarBackground.copy(alpha = 1f), contentColor = foreground, shape = MaterialTheme.shapes.small) {
                Text("自动阅读中 · 点按暂停", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelMedium)
            }
            if((chapterLoad.loading && (!inlineChapterLoad || (settings.staticPagination && !settings.rowPagination))) || chapterLoad.error != null) Surface(
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(readingInsets)
                    .padding(bottom = with(density) { (bottomOverlayHeight - readingInsets.getBottom(density)).coerceAtLeast(0).toDp() })
                    .padding(12.dp).widthIn(max = 560.dp).fillMaxWidth().testTag("reader-chapter-load-status"),
                shape = MaterialTheme.shapes.medium, color = toolbarBackground.copy(alpha = 1f), contentColor = foreground,
                tonalElevation = 3.dp
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(if(chapterLoad.loading) { if(reconnecting) "正在重新连接…" else "正在加载章节…" } else "章节加载失败，仍在当前章", style = MaterialTheme.typography.titleSmall)
                    chapterLoad.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if(!chapterLoad.loading) AppTextButton(onClick = chapterLoad::retry) { Text("重试加载章节") }
                        AppTextButton(onClick = chapterLoad::cancel) { Text(if(chapterLoad.loading) "取消加载" else "继续阅读") }
                    }
                }
            }
            }
            }
            if(showTapTutorial) ReaderTapTutorial(settings.staticPagination, settings.eInkMode || eInkInteraction,
                bodyInsets, persistentBottomHeight, Modifier.matchParentSize(), map = settings.resolvedTapZoneMap) {
                c.store.update { it.copy(readerTapTutorialSeen = true) }
            }
            if(editingTapZones) ReaderTapZoneEditor(settings.resolvedTapZoneMap, onSave = { map ->
                c.store.update { current ->
                    val value = (current.bookSettings[ref.key] ?: current.reader).withTapZoneMap(map)
                    if(current.bookSettings.containsKey(ref.key)) current.copy(bookSettings = current.bookSettings + (ref.key to value))
                    else current.copy(reader = value)
                }
                editingTapZones = false
            }, onDismiss = { editingTapZones = false },
                modifier = Modifier.align(Alignment.TopCenter).fillMaxHeight().windowInsetsPadding(bodyInsets)
                    .padding(bottom = persistentBottomHeight).fillMaxWidth(),
                staticPagination = settings.staticPagination, eInk = settings.eInkMode || eInkInteraction,
                defaultMap = settings.defaultTapZoneMap)
        }
        }
        }
        if(chapterTitleOpen) ReaderChapterTitleDialog(chapter.title, onDismiss = { chapterTitleOpen = false }, onToc = {
            chapterTitleOpen = false
            if(wideDirectory) { setWideToc(true); tocLocateRequest++ } else toc = true
        })
        if(nextVolumePrompt && nextVolume != null) AppAlertDialog(onDismissRequest = { nextVolumePrompt = false }, title = { Text("切换分卷") }, text = { Column { Text("按书架中的分卷顺序接续：${nextVolume.book.title}"); volumeError?.let { Text(it, color = MaterialTheme.colorScheme.error) } } }, confirmButton = { AppTextButton(onClick = { openNextVolume() }, enabled = !openingVolume) { Text(if(openingVolume) "正在打开…" else "阅读下一分卷") } }, dismissButton = { AppTextButton(onClick = { nextVolumePrompt = false }) { Text("稍后") } })
        if(bookSearch && !wideDirectory) ReaderSheet(onDismissRequest = { bookSearch = false }) {
            searchPanel(false)
        }
        if(toc && !wideDirectory) ReaderSheet(onDismissRequest = { toc = false }) {
            ReaderTocPane(c, ref, tocState, { scope.launch { tocState.ensureLoaded(chapterId, knownChapterCount, refresh = true) } }, currentPart.id, tocScroll, tocQuery, { tocQuery = it }, tocReversed, { tocReversed = it }, tocLocateRequest, { tocLocateRequest = 0; tocLocated = true },
                { item -> toc = false; openTocEntry(item) }, Modifier.fillMaxHeight(if (reducedMotion) 1f else .8f),
                includeUnlisted = epubTocIncludeUnlisted, byReadingOrder = epubTocByReadingOrder,
                sourceParagraph = tocSourceParagraph(), anchors = currentPart.anchors)
        }
        if(autoReadSheet) ReaderAutoReadSheet(storedSettings, settings.staticPagination || eInkInteraction,
            onDismiss = { autoReadSheet = false }, onSettings = { value ->
                c.store.update { state ->
                    if(state.bookSettings.containsKey(ref.key)) state.copy(bookSettings = state.bookSettings + (ref.key to value))
                    else state.copy(reader = value)
                }
            }, onStart = {
                pauseReadingAutomation()
                ReadAloudService.pauseForAutomaticReading(context)
                autoReadSheet = false; menu = false; autoReading = true
            })
        if(replacementsSheet) {
            val sampleIndex = firstParagraph
            val sample by produceState("", chapter, sampleIndex, settings.mode, settings.traditional) {
                value = withContext(Dispatchers.Default) {
                    val jobContext = currentCoroutineContext()
                    prepareReadingParagraphs(chapter, settings.copy(textReplacementsEnabled = false)) { jobContext.ensureActive() }
                        .getOrNull(sampleIndex)?.parts?.firstOrNull()?.text.orEmpty().take(800)
                }
            }
            ReaderReplacementsSheet(storedSettings, sample = sample, initialSource = replacementSelection,
                onDismiss = { replacementsSheet = false; if(replacementSelection == null) preferenceState = ReaderPreferencesState(); replacementSelection = null }, onChange = { value ->
                    pauseReadingAutomation()
                    ReadAloudService.pauseForAutomaticReading(context)
                    c.store.update { it.copy(bookSettings = it.bookSettings + (ref.key to value)) }
                })
        }
        if(speechSheet) ReaderSpeechSheet(settings, speechStatus, onDismiss = { speechSheet = false },
            onStart = {
                menu = false; speechSheet = false; speechRequestPending = true
                val first = firstParagraph
                val originalIndex = paragraphs.getOrNull(first)?.index ?: 0
                scope.launch {
                    try {
                        val jobContext = currentCoroutineContext()
                        ReadAloudService.start(context, chapter.title, settings, ref, coordinates.first.id, chapter.nextId,
                            statusChapterIds = if(completeStatusCatalog) tocState.toc.orEmpty().mapNotNull { it.chapterId } else emptyList()) {
                            speechSegments(chapter, settings, originalIndex) { jobContext.ensureActive() }
                        }
                    } catch(e: CancellationException) { throw e }
                    catch(e: Exception) { c.message(e.friendlyMessage()) }
                }
            },
            onPause = { speechAction("pause") }, onResume = { speechAction("resume") }, onStop = { speechAction("stop") },
            onSettings = { speechSheet = false; preferenceState = ReaderPreferencesState(openSpeech = true) },
            onEngineSettings = { speechSheet = false; c.go("tts-settings") },
            playback = bookSpeech, sample = paragraphs.getOrNull(firstParagraph)?.parts?.firstOrNull()?.text.orEmpty(),
            onPrevious = { stepSpeech("previous") }, onNext = { stepSpeech("next") },
            onFollow = ReadAloudService::follow,
            onRate = { rate -> updateSpeechSettings(storedSettings.copy(speechRate = rate)) },
            onTimer = { minutes ->
                updateSpeechSettings(storedSettings.copy(speechMinutes = minutes))
                if(bookSpeech != null) context.startService(Intent(context, ReadAloudService::class.java).setAction("timer").putExtra("minutes", minutes))
            },
        )
        epubNote?.let { body -> ReaderFootnoteDialog(body) { epubNote = null } }
        illustration?.let { source ->
            ReaderIllustrationGallery(paragraphs, source, { illustration = it }, imageOf, ref, bookTitle, chapter.title,
                local.books, c.store.bookCovers) { illustration = null }
        }
        sharedQuote?.let { card -> ShareCardDialog(card) { sharedQuote = null } }
        multiQuote?.let { start ->
            val choices by produceState<List<ShareableParagraph>?>(null, start, allVersions, paragraphs) {
                allVersions?.let { versions -> value = withContext(Dispatchers.Default) {
                    val jobContext = currentCoroutineContext()
                    shareableParagraphs(versions, paragraphs, start) { jobContext.ensureActive() }
                } }
            }
            ReaderShareParagraphs(choices, start, onDismiss = { multiQuote = null }, onPreview = { previewExcerpt(it) })
        }
        AnnotationPanelTheme(appColors) {
        if (bookNotesOpen) {
            val here = paragraphs.getOrNull(firstParagraph)
            val partial = remember(chapterNotes, allVersions, coordinates) {
                val available = allVersions.orEmpty().associateBy { it.index }
                if (allVersions == null) emptySet() else chapterNotes.filter { n ->
                    val base = coordinates.part(n.chapterId).start
                    n.segments.any { s -> available[base + s.paragraph]?.let { noteMatch(n, it, it.index, base) } == null }
                }.mapTo(mutableSetOf()) { it.id }
            }
            ReaderBookNotes(remember(local.notes, ref) { local.notes.filter { it.key == ref.key } }, currentPart.id, tocState.toc.orEmpty(),
                bookmarked = notesBySource[here?.index].orEmpty().any { it.bookmarked && !it.marked },
                partial = partial, canBookmark = here != null, onBookmark = { here?.let { saveBookmark(it, showFeedback = false) } }, onOpen = { saved ->
                    bookNotesOpen = false
                    menu = false
                    rememberReadingPlace()
                    if (!coordinates.contains(saved.chapterId)) openChapter(saved.chapterId, targetNote = saved)
                    else {
                        val source = coordinates.part(saved.chapterId).start + saved.paragraph
                        val anchor = readingSourceAnchor(chapter, source)
                        val index = paragraphs.indexOfFirst { it.index >= anchor }.takeIf { it >= 0 } ?: paragraphs.lastIndex
                        if (index >= 0) scope.launch {
                            val match = paragraphs.withIndex().firstNotNullOfOrNull { (i, p) ->
                                noteMatch(saved, p, i, coordinates.part(saved.chapterId).start)
                            }
                            if (match != null) revealMatch(match)
                            else {
                                if (settings.staticPagination) eInk.find(index, 0) else scroll.scrollToItem(chapterStart + index + 1)
                                savePosition()
                            }
                        }
                    }
                }, onEdit = { note = it }, onDelete = { bookNotesOpen = false; deleteNote(it) }, onDismiss = { bookNotesOpen = false })
        }
        references?.let { at ->
            ReaderReferenceSheet(c, ref, at, settings, tocState.toc.orEmpty(), resumeReferenceAi) {
                references = null
                resumeReferenceAi = false
            }
        }
        panelParagraph?.let { paragraph ->
            val panelNotes = remember(versions, notesBySource, paragraph) {
                (versions ?: listOf(paragraph)).flatMap { notesBySource[it.index].orEmpty() }.distinctBy(Note::id)
            }
            fun closePanel() {
                selectedIndex = null
                finishSelection()
            }
            ReaderParagraphSheet(paragraph, versions, panelNotes, onDismiss = ::closePanel,
                onCopy = ::copyExcerpt, onShare = c::share, onLookup = ::lookupExcerpt,
                onGlossary = ::collectTerm, onReferences = ::openReferences, noteEditorOpen = note != null,
                onShareCard = { span ->
                    val text = versions?.let { scope -> paragraphCardText(scope) { span.inParagraph(it.index)?.quote } }
                    previewExcerpt(text ?: span.quote, span)
                },
                onShareMultiple = { start -> closePanel(); multiQuote = start },
                onShareNoteCard = { bookmark ->
                    closePanel()
                    sharedQuote = bookmark.excerptCard(bookTitle, chapter.title, shelfEntry?.parentWenkuKey)
                },
                onSpeak = { span -> speakExcerpt(span.quote, annotationSource(span.first.paragraph.parts[span.first.part]), span::speechSegments) },
                onReplace = ::replaceExcerpt,
                onBookmark = { saveBookmark(paragraph); closePanel() },
                onAnnotate = { span, edit ->
                    val candidate = noteFor(span)
                    if (edit) note = candidate else saveAnnotation(candidate, null)
                },
                onEditNote = { note = it }, onNotes = { closePanel(); bookNotesOpen = true }, onDeleteNote = ::deleteNote,
                initialSpan = panelSpan, chapterStart = coordinates.at(paragraph.index).start,
                markColor = local.lastNoteColor, onColor = ::chooseColor, document = panelDocument,
                onLimit = { c.message(it) }, onScopeChange = { span ->
                    menu = false
                    bodySelection = span
                    spanPanel = true
                    selectedIndex = null
                }, onResume = { span ->
                    val visible = selectionDocument.inDocument(span)
                    menu = false
                    selectedIndex = null
                    spanPanel = false
                    bodySelection = visible
                    if (visible != null) {
                        scope.launch { revealSelectionFocus(visible) }
                    } else {
                        val index = paragraphs.binarySearchBy(span.focus.paragraph.index) { it.index }
                        val part = paragraphs.getOrNull(index)?.parts?.indexOfFirst { it.text.isNotEmpty() } ?: -1
                        if (part >= 0) scope.launch { revealMatch(ReadingTextMatch(index, part, 0, 1), false) }
                    }
                })
        }
        termIndex?.let { index ->
            val raw = remember(chapter, index) { glossaryPassage(chapter, index) }
            if (raw != null) {
                val owner = tableOwner(raw)
                ReaderGlossaryDialog(c, owner, tableTitle(owner), raw, termTarget,
                    onDismiss = { termIndex = null }, onAdded = ::endTermSelection)
            }
        }
        note?.let { bookmark -> NoteEditorDialog(bookmark, { note = null }) { text ->
            c.store.update { state ->
                val updated = if(state.notes.any { it.id == bookmark.id }) state.notes.map { if(it.id == bookmark.id) it.withEditedText(text) else it }
                    else state.notes + bookmark.withEditedText(text)
                state.copy(notes = updated)
            }
            bookmarkFeedback?.cancel()
        } }
        }
        }
    }
    preferenceState?.let { panel ->
        // 短屏横向时为首行搜索框、范围与标签下方的设置内容保留空间。
        ResizableReaderSheet(onDismissRequest = { preferenceState = null }, initiallyExpanded = panel.openSpeech,
            minCollapsedHeight = 320.dp) { expanded, onExpandedChange ->
            val bookOnly = local.bookSettings.containsKey(ref.key)
            // 从阅读器修改默认偏好时也可在设置首页回访，单书设置没有全局跳转目标。
            CompositionLocalProvider(LocalRecentSettings provides if(bookOnly) null else c.recentSettings) {
                ReaderPreferences(storedSettings, bookOnly, { perBook -> c.store.update { it.copy(bookSettings = if(perBook) it.bookSettings + (ref.key to storedSettings) else it.bookSettings - ref.key) } },
                    state = panel, modifier = Modifier.fillMaxSize(), livePreview = true, defaultSettings = local.reader, readingWidth = readingWidth,
                    epubTocIncludeUnlisted = epubTocIncludeUnlisted.takeIf { ref.isLocal && tocState.hasUnlistedEntries },
                    onEpubTocIncludeUnlisted = { visible -> c.store.update { state ->
                        state.copy(epubTocIncludeUnlisted = state.epubTocIncludeUnlisted + (ref.key to visible))
                    } },
                    epubTocByReadingOrder = epubTocByReadingOrder.takeIf { tocState.canSortEpubNavigation },
                    onEpubTocByReadingOrder = { enabled -> c.store.update { state ->
                        state.copy(epubTocByReadingOrder = state.epubTocByReadingOrder + (ref.key to enabled))
                    } },
                    onEditTapZones = { preferenceState = null; editingTapZones = true },
                    onTextReplacements = { preferenceState = null; replacementsSheet = true; pauseReadingAutomation() },
                    onShowTapTutorial = { preferenceState = null; c.store.update { it.copy(readerTapTutorialSeen = false) } }, headerActions = {
                        AppIconButton(onClick = { onExpandedChange(!expanded) }) {
                            ReaderSheetExpandIcon(expanded)
                        }
                        AppTextButton(onClick = { preferenceState = null }) { Text("关闭面板") }
                    }) { value ->
                        updateSpeechSettings(value)
                        if(bookSpeech != null && value.speechMinutes != settings.speechMinutes) {
                            context.startService(Intent(context, ReadAloudService::class.java).setAction("timer").putExtra("minutes", value.speechMinutes))
                        }
                    }
            }
        }
    }
}
