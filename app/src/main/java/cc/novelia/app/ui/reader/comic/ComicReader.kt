@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.reader.comic

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.ComicPreferences
import cc.novelia.app.data.model.ComicReadingMode
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.readingAppearance
import cc.novelia.app.reader.ComicPage
import cc.novelia.app.reader.ComicStripLayout
import cc.novelia.app.reader.ReaderTapZoneMap
import cc.novelia.app.reader.ReaderTapAction
import cc.novelia.app.reader.ReaderTapKind
import cc.novelia.app.reader.readerKeyDirection
import cc.novelia.app.ui.reader.ReaderTapZoneEditor
import cc.novelia.app.ui.reader.ReaderToolbarVisibility
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.LocalThemePreset
import cc.novelia.app.ui.theme.ReaderNightTheme
import cc.novelia.app.ui.theme.ReaderPageTheme
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.readerColors
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal val ComicReadingMode.label: String get() = when (this) {
    ComicReadingMode.RightToLeft -> "从右向左"
    ComicReadingMode.LeftToRight -> "从左向右"
    ComicReadingMode.Webtoon -> "纵向条漫"
}

@Composable
internal fun ComicReader(
    title: String, pages: List<ComicPage>, mode: ComicReadingMode, initialPage: Int, initialOffset: Int,
    preferences: ComicPreferences, sections: List<ComicSection>, defaultMode: ComicReadingMode,
    onDefaultMode: (ComicReadingMode) -> Unit, onPreferences: (ComicPreferences) -> Unit,
    onPosition: (ComicPosition) -> Unit, onBack: () -> Unit, onDetails: () -> Unit,
    modifier: Modifier = Modifier,
    coverRef: BookRef? = null, onCover: ((Int) -> Unit)? = null,
    previousVolume: (() -> Unit)? = null, nextVolume: (() -> Unit)? = null, onSeriesDetails: (() -> Unit)? = null,
    readerSettings: ReaderSettings = ReaderSettings(), initialHalf: Int = -1, directory: List<ComicSection> = sections,
    bookmarks: List<Int> = emptyList(), onBookmark: ((Int) -> Unit)? = null,
    onExport: ((Int, Boolean) -> Unit)? = null, exportBusy: Boolean = false,
    onKeyInteraction: () -> Unit = {},
) {
    var menu by rememberSaveable { mutableStateOf(false) }
    var chapters by rememberSaveable { mutableStateOf(false) }
    var overview by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var actions by rememberSaveable { mutableStateOf(false) }
    var editingZones by rememberSaveable { mutableStateOf(false) }
    var stripZoom by rememberSaveable { mutableStateOf(false) }
    var anchorPage by rememberSaveable { mutableIntStateOf(initialPage) }
    var anchorOffset by rememberSaveable { mutableIntStateOf(initialOffset.coerceIn(0, pages[initialPage].height - 1)) }
    var anchorHalf by rememberSaveable { mutableIntStateOf(initialHalf) }
    val latestPosition by rememberUpdatedState(onPosition)
    val webtoon = mode == ComicReadingMode.Webtoon
    val rtl = mode == ComicReadingMode.RightToLeft
    val reduced = appReducedMotion()
    val appearance = readerSettings.readingAppearance()
    val layout = remember(pages) { ComicStripLayout(pages) }
    val defaultTapMap = remember(rtl, webtoon, readerSettings.tapPageTurn, readerSettings.tapZoneMap) {
        if (readerSettings.tapPageTurn && readerSettings.tapZoneMap.isNotBlank()) readerSettings.resolvedTapZoneMap
        else comicDefaultTapMap(rtl, webtoon)
    }
    val tapMap = remember(preferences.tapZoneMap, defaultTapMap) { preferences.tapZoneMap?.let(ReaderTapZoneMap::decode) ?: defaultTapMap }
    val view = LocalView.current
    val keepAwake = preferences.keepScreenOn ?: readerSettings.keepScreenOn
    DisposableEffect(view, keepAwake) {
        val previous = view.keepScreenOn
        if (keepAwake) view.keepScreenOn = true
        onDispose { if (keepAwake) view.keepScreenOn = previous }
    }
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)
        .testTag("comic-reader")) {
        val width = constraints.maxWidth.coerceAtLeast(1)
        val height = constraints.maxHeight
        val compactTools = width > height && maxHeight < 250.dp
        val spread = preferences.landscapeSpread && !webtoon && width > height
        key(mode, preferences.splitWide, spread) {
            val frameLayout = remember(pages, sections) { ComicFrames(pages, sections, spread, preferences.splitWide, rtl) }
            val frames = frameLayout.frames
            val pager = rememberPagerState(initialPage = frameLayout.frameFor(anchorPage, anchorHalf)) { frames.size }
            var selected by remember { mutableIntStateOf(anchorPage) }
            val stripWidth = if (webtoon && stripZoom) width * 2 else width
            val first = layout.stripAt(anchorPage, anchorOffset)
            val list = rememberLazyListState(first,
                ((anchorOffset - layout[first].top).coerceAtLeast(0) * stripWidth.toDouble() / pages[anchorPage].width).roundToInt())
            val scope = rememberCoroutineScope()
            val page by remember { derivedStateOf {
                if (webtoon) layout[list.firstVisibleItemIndex].page else frames[pager.currentPage].let {
                    if (selected == it.partner) selected else it.page
                }
            } }
            val sectionIndex = remember(sections, page) { sections.sectionIndexAt(page) }
            val chapter = sections[sectionIndex]
            // 扫图 EPUB 经常每个 spine 只有一页，这时滑杆仍能定位整册。
            val progressRange = if (chapter.count == 1) pages.indices else chapter.first until chapter.first + chapter.count
            fun position(): ComicPosition? {
                val visibleChapter = sections[sections.sectionIndexAt(page)]
                val nextChapter = visibleChapter.first + visibleChapter.count
                if (webtoon) {
                    if (list.layoutInfo.visibleItemsInfo.isEmpty()) return null
                    val strip = layout[list.firstVisibleItemIndex]
                    val offset = (strip.top + list.firstVisibleItemScrollOffset * pages[strip.page].width.toDouble() / stripWidth)
                        .roundToInt().coerceIn(strip.top, strip.bottom - 1)
                    val lastStrip = layout.firstStrip[nextChapter] - 1
                    val lastVisible = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == lastStrip }
                    val reachedEnd = !list.canScrollForward || (lastVisible != null &&
                        lastVisible.offset + lastVisible.size <= list.layoutInfo.viewportEndOffset)
                    return ComicPosition(strip.page, offset, if (strip.page == anchorPage) anchorHalf else -1, reachedEnd)
                }
                val frame = pager.currentPage
                val half = frames[frame].half.takeIf { it >= 0 } ?: if (page == anchorPage) anchorHalf else -1
                return ComicPosition(page, if (page == anchorPage) anchorOffset else 0, half, frame == frameLayout.lastFrame(nextChapter - 1))
            }
            fun save(position: ComicPosition?) {
                if (position == null) return
                anchorPage = position.page
                anchorOffset = position.offset
                anchorHalf = position.half
                latestPosition(position)
            }
            // 只在停稳或主动离开时写入书架，拖动长图不会逐像素写盘。
            LaunchedEffect(stripWidth) {
                snapshotFlow {
                    if (list.isScrollInProgress || pager.isScrollInProgress) null else position()
                }.collect(::save)
            }
            val saveCurrent by rememberUpdatedState { save(position()) }
            DisposableEffect(Unit) { onDispose { saveCurrent() } }

            fun seek(target: Int) {
                scope.launch {
                    if (webtoon) list.scrollToItem(layout.firstStrip[target])
                    else {
                        selected = target
                        pager.scrollToPage(frameLayout.first[target])
                    }
                }
            }
            fun step(delta: Int) {
                val canStep = if (webtoon) {
                    if (delta < 0) list.canScrollBackward else list.canScrollForward
                } else pager.currentPage + delta in frames.indices
                if (!canStep) {
                    if (!pager.isScrollInProgress && !list.isScrollInProgress) {
                        (if (delta < 0) previousVolume else nextVolume)?.invoke()
                    }
                } else if (webtoon) scope.launch { list.scrollBy(delta * list.layoutInfo.viewportSize.height * .9f) }
                else scope.launch {
                    val next = (pager.currentPage + delta).coerceIn(frames.indices)
                    if (reduced) pager.scrollToPage(next) else pager.animateScrollToPage(next)
                }
            }
            val draggingPage by pager.interactionSource.collectIsDraggedAsState()
            val draggingStrip by list.interactionSource.collectIsDraggedAsState()
            LaunchedEffect(draggingPage, draggingStrip) { if (draggingPage || draggingStrip) menu = false }
            val tap by rememberUpdatedState<(Float, Float, Boolean) -> Boolean> { x, y, double ->
                val cell = tapMap.cellAt(x, y, 1, 1) ?: 0
                val kind = if (double) ReaderTapKind.DoubleTap else ReaderTapKind.SingleNotDoubleTap
                val action = tapMap.getActionByZone(cell % tapMap.columns, cell / tapMap.columns, kind)
                when (action) {
                    ReaderTapAction.PreviousPage -> step(-1)
                    ReaderTapAction.NextPage -> step(1)
                    ReaderTapAction.Navigate -> chapters = true
                    ReaderTapAction.Menu -> menu = !menu
                    ReaderTapAction.None -> Unit
                }
                action != ReaderTapAction.None
            }
            val focus = remember { FocusRequester() }
            val reading = !chapters && !overview && !settings && !actions && !editingZones && !menu
            LaunchedEffect(reading) { if (reading) focus.requestFocus() }
            val viewport = Modifier.fillMaxSize().focusRequester(focus).onPreviewKeyEvent { event ->
                val keyEvent = event.nativeKeyEvent
                val delta = readerKeyDirection(keyEvent.keyCode, preferences.volumeKeys ?: readerSettings.volumeKeys, if (rtl) -1 else 1)
                if (!reading || delta == 0) false else {
                    if (keyEvent.action == android.view.KeyEvent.ACTION_DOWN && keyEvent.repeatCount == 0) {
                        onKeyInteraction()
                        step(delta)
                    }
                    true
                }
            }.focusTarget()
            if (webtoon) {
                val pan = rememberScrollState()
                var focusX by remember { mutableStateOf<Int?>(null) }
                LaunchedEffect(stripZoom, focusX) {
                    val x = focusX ?: return@LaunchedEffect
                    if (stripZoom) {
                        val max = snapshotFlow { pan.maxValue }.first { it in 1 until Int.MAX_VALUE }
                        pan.scrollTo(x.coerceIn(0, max))
                    }
                    focusX = null
                }
                // 双击围绕手指位置放大整条漫画，换页和保存进度仍使用原图坐标。
                val last = pages.last()
                val tail = (height - stripWidth * last.height.toDouble() / last.width).coerceAtLeast(0.0)
                val stripWidthDp = with(LocalDensity.current) { stripWidth.toDp() }
                Box(viewport.horizontalScroll(pan, enabled = stripZoom)) {
                    LazyColumn(state = list, modifier = Modifier.width(stripWidthDp).fillMaxHeight().testTag("comic-strip").semantics {
                        stateDescription = if (stripZoom) "200%" else "100%"
                    },
                        contentPadding = PaddingValues(bottom = with(LocalDensity.current) { tail.toFloat().toDp() })) {
                        items(layout.size) { index ->
                            val strip = layout[index]
                            val source = pages[strip.page]
                            val imageModifier = Modifier.fillMaxWidth()
                                .aspectRatio(source.width.toFloat() / (strip.bottom - strip.top))
                                .pointerInput(index, stripZoom, width) {
                                    fun handle(point: androidx.compose.ui.geometry.Offset, double: Boolean): Boolean {
                                        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return false
                                        return tap((point.x - pan.value) / width, (item.offset + point.y) / list.layoutInfo.viewportSize.height.coerceAtLeast(1), double)
                                    }
                                    detectTapGestures(onTap = { handle(it, false) }, onDoubleTap = { tap ->
                                        if (handle(tap, true)) return@detectTapGestures
                                        if (source.text != null) return@detectTapGestures
                                        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return@detectTapGestures
                                        val factor = if (stripZoom) .5f else 2f
                                        val newOffset = (tap.y * factor - (item.offset + tap.y)).roundToInt()
                                        if (!stripZoom) focusX = tap.x.roundToInt()
                                        list.requestScrollToItem(index, newOffset)
                                        stripZoom = !stripZoom
                                    })
                                }
                            if (source.text != null) ComicTextPage(source.text, imageModifier)
                            else ResolvedPage(source, strip.page, imageModifier) { resolved -> ComicStripImage(resolved, strip, stripWidth, Modifier.fillMaxSize()) }
                        }
                    }
                }
            } else {
                HorizontalPager(pager, modifier = viewport,
                    reverseLayout = rtl != (LocalLayoutDirection.current == LayoutDirection.Rtl)) { index ->
                    val frame = frames[index]
                    val pair = listOfNotNull(frame.page, frame.partner).let { if (rtl) it.asReversed() else it }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(Modifier.fillMaxSize()) {
                            pair.forEachIndexed { slot, physical -> key(physical) {
                                val source = pages[physical]
                                val pane = Modifier.weight(1f).fillMaxHeight()
                                val paneTap: (Float, Float, Boolean) -> Boolean = { x, y, double ->
                                    selected = physical
                                    tap((slot + x) / pair.size, y, double)
                                }
                                if (source.text != null) ComicTextPage(source.text, pane.pointerInput(physical, tapMap) {
                                    detectTapGestures(onTap = { paneTap(it.x / size.width, it.y / size.height, false) },
                                        onDoubleTap = if (tapMap.doubleActions.values.any { it != ReaderTapAction.None }) {
                                            { paneTap(it.x / size.width, it.y / size.height, true) }
                                        } else null)
                                }) else ResolvedPage(source, physical, pane) { resolved ->
                                    ComicPagedImage(resolved, physical, preferences, frame.half, paneTap)
                                }
                            } }
                        }
                    }
                }
            }
            val eInk = LocalEInkMode.current || readerSettings.eInkMode
            ReaderNightTheme(readerSettings.nightReading, eInk) {
                ReaderPageTheme(appearance.resolvedTheme == "monochrome", eInk) {
                    val palette = readerColors(appearance, MaterialTheme.colorScheme, LocalThemePreset.current != null)
                    val toolbarColors = palette.copy(toolbar = palette.toolbar.copy(alpha = 1f - appearance.resolvedToolbarTransparency))
                    val toolbarReducedMotion = appReducedMotion()
                    if (!menu) ComicPageIndicator(page - progressRange.first + 1, progressRange.last - progressRange.first + 1,
                        palette, { menu = true }, Modifier.align(Alignment.BottomCenter))
                    ReaderToolbarVisibility(menu, Modifier.align(Alignment.TopCenter), toolbarReducedMotion, fromTop = true) {
                        ComicHeader(title, chapter, toolbarColors, onBack, onDetails,
                            onCover?.takeIf { pages[page].text == null }?.let { setCover -> { setCover(page) } },
                            onBookmark?.let { { actions = true } })
                    }
                    ReaderToolbarVisibility(menu, Modifier.align(Alignment.BottomCenter), toolbarReducedMotion, fromTop = false) {
                        ComicControls(progressRange, page, mode, hasChapters = sections.size > 1 || onSeriesDetails != null, wholeBook = progressRange == pages.indices,
                            previousChapter = sections.getOrNull(sectionIndex - 1)?.let { section -> { seek(section.first) } } ?: previousVolume,
                            nextChapter = sections.getOrNull(sectionIndex + 1)?.let { section -> { seek(section.first) } } ?: nextVolume,
                            canBack = previousVolume != null || if (webtoon) list.canScrollBackward else pager.currentPage > 0,
                            canForward = nextVolume != null || if (webtoon) list.canScrollForward else pager.currentPage < frames.lastIndex,
                            step = ::step, seek = ::seek, onChapters = { chapters = true }, onPages = { overview = true },
                            onSettings = { settings = true }, onMode = { next ->
                                save(position())
                                onPreferences(preferences.copy(mode = next))
                            }, colors = toolbarColors, compact = compactTools)
                    }
                }
            }
            if (chapters) {
                val current = remember(directory, page) {
                    directory.indices.filter { directory[it].first <= page }.maxByOrNull { directory[it].first } ?: 0
                }
                ComicChapterSheet(directory, current, { seek(directory[it].first); chapters = false }, { chapters = false },
                    coverRef, onSeriesDetails?.let { details -> { chapters = false; details() } }, totalPages = pages.size)
            }
            if (overview) ComicOverview(pages, sections, page, { target -> seek(target); overview = false }, { overview = false })
            if (actions && onBookmark != null && onExport != null) {
                val pair = if (webtoon) listOf(page) else frames[pager.currentPage].let { listOfNotNull(it.page, it.partner) }
                ComicPageActions(pages, sections, page, pair, { selected = it }, bookmarks, onBookmark, onExport, exportBusy, ::seek) { actions = false }
            }
            if (editingZones) ReaderTapZoneEditor(tapMap, { map ->
                onPreferences(preferences.copy(tapZoneMap = ReaderTapZoneMap.encode(map)))
                editingZones = false
            }, { editingZones = false }, eInk = eInk, defaultMap = defaultTapMap)
        }
    }
    if (settings) ComicDisplaySettings(preferences, defaultMode, onDefaultMode, onPreferences,
        details = { settings = false; onDetails() }, close = { settings = false }, reader = readerSettings,
        editZones = { settings = false; editingZones = true })

}

internal data class ComicPosition(val page: Int, val offset: Int, val half: Int, val completed: Boolean)
