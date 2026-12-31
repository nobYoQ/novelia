package cc.novelia.app.ui.reader

import cc.novelia.app.data.model.translatedTitleLanguage
import cc.novelia.app.ui.components.base.AppLoadingIndicator
import cc.novelia.app.ui.components.base.AppListItem
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.book.TocControls
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.SearchOff
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.model.navigationChapterId
import cc.novelia.app.data.model.reverseTocSiblings
import cc.novelia.app.data.library.offlineRangeLabel
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.ui.components.base.EmptyState
import cc.novelia.app.ui.components.base.friendlyMessage
import cc.novelia.app.ui.components.base.SectionTitle
import cc.novelia.app.ui.components.base.rememberDebouncedQuery
import cc.novelia.app.ui.components.book.rememberCachedChapterIds
import cc.novelia.app.ui.components.book.OfflineChapterIcon
import cc.novelia.app.ui.components.book.chapterSupportingContent
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.motionClickable
import cc.novelia.app.ui.theme.wallpaperCardColor
import kotlin.math.abs
import kotlinx.coroutines.flow.first

/** 目录列表和筛选由 ReaderContent 持有，侧栏与弹层切换时保留状态。 */
@Composable internal fun ReaderTocPane(
    c: AppController,
    ref: BookRef,
    state: ReaderTocState,
    onRetry: () -> Unit,
    current: String,
    scroll: LazyListState,
    query: String,
    onQuery: (String) -> Unit,
    reversed: Boolean,
    onReversed: (Boolean) -> Unit,
    locateRequest: Int,
    onLocated: () -> Unit,
    onRead: (TocItem) -> Unit,
    modifier: Modifier = Modifier,
    includeUnlisted: Boolean = false,
    byReadingOrder: Boolean = false,
    sourceParagraph: Int? = null,
    anchors: Map<String, Int> = emptyMap(),
) {
    val reducedMotion = appReducedMotion()
    val focus = LocalFocusManager.current
    Box(modifier.fillMaxSize().testTag("reader-toc-pane")) {
        val toc = state.visibleNavigation(includeUnlisted, byReadingOrder)
        if(ref.isWebNovel && (toc.isNullOrEmpty() || remember(toc) { toc.none { it.chapterId != null } })) {
            val cached = rememberCachedChapterList(c, ref)
            if(!cached.isNullOrEmpty()) {
                CachedChapterList(c, ref, cached, retry = onRetry.takeUnless { state.loading }) { id ->
                    onRead(TocItem(chapterId = id))
                }
                return@Box
            }
        }
        if(toc == null) {
            if(state.error != null && !state.loading) EmptyState("暂时无法加载目录", state.error.friendlyMessage(), action = "重试", onAction = onRetry)
            else Column(Modifier.align(Alignment.Center).testTag("reader-toc-loading"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if(!reducedMotion) AppLoadingIndicator()
                Text("正在加载目录…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Box
        }
        val cachedIds = rememberCachedChapterIds(c.store, ref, toc)
        val readingOrder = state.toc.orEmpty()
        val selectedChapter = remember(readingOrder, toc, current) { navigationChapterId(readingOrder, toc, current) }
        val selectedEntry = remember(toc, selectedChapter, current, sourceParagraph, anchors) {
            val candidates = toc.indices.filter { selectedChapter != null && toc[it].chapterId == selectedChapter }
            val byAnchor = if (selectedChapter == current && sourceParagraph != null) {
                candidates.mapNotNull { index ->
                    val fragment = toc[index].epubFragment ?: return@mapNotNull null
                    val anchor = if (fragment.isEmpty()) -1 else anchors[fragment] ?: return@mapNotNull null
                    (index to anchor).takeIf { anchor <= sourceParagraph }
                }.maxByOrNull { it.second }?.first
            } else null
            byAnchor ?: candidates.firstOrNull()
        }
        val settledQuery = rememberDebouncedQuery(query)
        val indexed = remember(toc, reversed) { toc.withIndex().toList().let { if(reversed) it.reverseTocSiblings() else it } }
        val entries = remember(indexed, settledQuery) {
            indexed.filter { it.value.title.contains(settledQuery, true) || it.value.titleJp.contains(settledQuery, true) }
        }
        val currentIndex = remember(entries, selectedEntry) { entries.indexOfFirst { it.index == selectedEntry } }
        val estimatedHeight = with(LocalDensity.current) { 72.dp.roundToPx() }
        val titleOffset = with(LocalDensity.current) { 8.dp.toPx() } * if(LocalLayoutDirection.current == LayoutDirection.Ltr) -1f else 1f
        var manualLocate by remember { mutableIntStateOf(0) }
        var reveal by remember { mutableStateOf(Animatable(1f)) }
        LaunchedEffect(reveal, reducedMotion) {
            if(reducedMotion) reveal.snapTo(1f)
            else if(reveal.value < 1f) reveal.animateTo(1f, tween(AppMotion.BookTravel))
        }
        suspend fun locate(opening: Boolean) {
            if(currentIndex < 0) return
            // 初次打开不穿越整本书。等浮层实际测量后居中，再按标题换行后的行高微调。
            snapshotFlow { scroll.layoutInfo }.first {
                it.viewportSize.height > 0 && it.totalItemsCount > currentIndex
            }
            // 电子纸的翻屏控件会在测量中更新 layoutInfo。等该轮布局结束后再滚动，
            // 避免 scrollToItem 在父布局测量时触发同步重测。
            withFrameNanos { }
            val layout = scroll.layoutInfo
            val height = layout.visibleItemsInfo.firstOrNull { it.index == currentIndex }?.size ?: estimatedHeight
            val offset = ((layout.viewportSize.height - height) / 2).coerceAtLeast(0)
            if(opening || reducedMotion || abs(currentIndex - scroll.firstVisibleItemIndex) > 100)
                scroll.scrollToItem(currentIndex, -offset)
            else scroll.animateScrollToItem(currentIndex, -offset)
            val measured = scroll.layoutInfo
            measured.visibleItemsInfo.firstOrNull { it.index == currentIndex }?.let { row ->
                val top = ((measured.viewportSize.height - row.size) / 2).coerceAtLeast(0)
                if(row.offset != top) scroll.scrollBy((row.offset - top).toFloat())
            }
            if(!reducedMotion) reveal = Animatable(0f)
        }
        LaunchedEffect(locateRequest, manualLocate, currentIndex, settledQuery, reducedMotion) {
            if(locateRequest > 0 || manualLocate > 0) {
                // 仅用户主动定位时清除搜索。重新打开目录或切换宽窄屏时仍保留筛选。
                if(manualLocate > 0 && settledQuery.isNotEmpty()) return@LaunchedEffect
                if(currentIndex >= 0) locate(opening = manualLocate == 0) else scroll.requestScrollToItem(0)
                if(locateRequest > 0) onLocated()
                manualLocate = 0
            }
        }
        Column {
            Text("目录", Modifier.padding(start = 20.dp, top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            TocControls(query, { manualLocate = 0; onQuery(it) }, reversed, {
                onReversed(!reversed)
                if(query.isEmpty() && selectedEntry != null) manualLocate++
            },
                canLocate = selectedEntry != null, onLocate = {
                    focus.clearFocus()
                    onQuery("")
                    manualLocate++
                },
                queryTag = "reader-toc-query")
            state.error?.let {
                AppTextButton(onClick = onRetry, enabled = !state.loading, modifier = Modifier.padding(horizontal = 8.dp)) { Text("目录更新失败，点击重试") }
            }
            if(!ref.isLocal) Text(remember(toc, cachedIds) { offlineRangeLabel(toc, cachedIds) },
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp).testTag("reader-toc-cache-summary"),
                style = MaterialTheme.typography.labelMedium)
            HorizontalDivider()
            val surface = wallpaperCardColor(ListItemDefaults.containerColor)
            val tint = MaterialTheme.colorScheme.primary.copy(alpha = .09f)
            AppLazyColumn(state = scroll, modifier = Modifier.weight(1f).testTag("reader-toc-list")) {
                items(entries, key = { if(ref.isLocal) "entry-${it.index}" else it.value.chapterId?.let { id -> "chapter-$id" } ?: "section-${it.index}" }, contentType = { if(it.value.chapterId == null) "section" else "chapter" }) { entry ->
                    val item = entry.value
                    val id = item.chapterId
                    val active = entry.index == selectedEntry
                    val offline = ref.isWebNovel && id != null && id in cachedIds
                    val indent = (item.depth.coerceIn(0, 5) * 14).dp
                    if(id == null) Box(Modifier.padding(start = indent).semantics { heading() }) { SectionTitle(item.title) }
                    else AppListItem(
                        containerColor = if(active) Color.Transparent else surface,
                        headlineContent = { Text(item.title, language = translatedTitleLanguage(item.titleZh).takeIf { ref.isOnline },
                            modifier = if(!active || reducedMotion) Modifier else Modifier.graphicsLayer {
                                val p = reveal.value
                                alpha = .5f + .5f * p
                                translationX = (1f - p) * titleOffset
                            },
                            color = if(active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                        leadingContent = {
                            if(active) Icon(Icons.Outlined.Bookmark, null, tint = MaterialTheme.colorScheme.primary,
                                modifier = if(reducedMotion) Modifier else Modifier.graphicsLayer {
                                    val p = reveal.value
                                    val scale = if(p < .8f) .6f + .65f * p else 1f + .6f * (1f - p)
                                    scaleX = scale
                                    scaleY = scale
                                })
                            else Icon(Icons.Outlined.Article, null)
                        },
                        trailingContent = if(offline) ({ OfflineChapterIcon() }) else null,
                        supportingContent = chapterSupportingContent(c.store, ref, item, offline, reading = active),
                        modifier = Modifier.fillMaxWidth().padding(start = indent).testTag("reader-toc-chapter-$id")
                            .then(if(!active) Modifier else Modifier.drawBehind {
                                drawRect(surface)
                                val width = size.width * if(reducedMotion) 1f else reveal.value
                                val start = if(layoutDirection == LayoutDirection.Ltr) 0f else size.width - width
                                drawRect(tint, Offset(start, 0f), Size(width, size.height))
                            }).semantics { selected = active }.motionClickable { onRead(item) }
                    )
                }
                if(entries.isEmpty()) item { EmptyState("没有匹配的章节", icon = Icons.Outlined.SearchOff) }
            }
        }
    }
}
