package cc.novelia.app.ui.reader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.reader.ChapterSeekIndex
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.prepareReadingParagraphs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

// 小范围前插可由 LazyColumn 就近查找稳定键，长章可能超出查找范围，需要手动定位。
private const val MAX_KEYED_PREPEND = 64

/** 跨章时直接复用后台准备的字符索引。仅调整缩进时无需重新转换整章正文。 */
internal class PreparedScrollChapter(val paragraphs: List<ReadingParagraph>, settings: ReaderSettings) {
    private val indent = settings.resolvedIndentSize
    private val parallel = settings.parallel
    private val index = ChapterSeekIndex(paragraphs, settings)

    fun seekIndex(settings: ReaderSettings) =
        if (indent == settings.resolvedIndentSize && parallel == settings.parallel) index
        else ChapterSeekIndex(paragraphs, settings)
}

internal class ScrollChapter(val id: String, chapter: Chapter, cached: Boolean) {
    // 译文在后台准备好后再一起替换章节和段落，保留连续阅读窗口及当前排版锚点。
    var source by mutableStateOf(chapter)
    var chapter by mutableStateOf(chapter)
    var fetchedAt by mutableStateOf(if(cached) null else System.currentTimeMillis())
    var manualRefreshAt by mutableLongStateOf(0L)
    var prepared by mutableStateOf<PreparedScrollChapter?>(null)
    val paragraphs get() = prepared?.paragraphs
    // 标题独占一项，章末操作只放在整个列表的末端。
    val itemCount get() = 1 + paragraphs.orEmpty().size
}

internal class ReaderChapterWindow(initial: ScrollChapter) {
    var chapters by mutableStateOf(listOf(initial))
        private set
    var current by mutableStateOf(initial)
        private set
    var changedChapter = false
        private set

    var hasEarlier by mutableStateOf(false)
        private set
    var pendingPrevious by mutableStateOf<ScrollChapter?>(null)
        private set

    suspend fun prepend(section: ScrollChapter, scroll: LazyListState) {
        // 拖动时就整理正文。长章只延后提交，避免 requestScrollToItem 取消正在进行的滚动。
        pendingPrevious = section
        try {
            snapshotFlow {
                section.prepared != null && (section.itemCount <= MAX_KEYED_PREPEND || !scroll.isScrollInProgress)
            }.first { it }
            insert(section, previous = true)
        } finally {
            pendingPrevious = null
        }
    }

    fun focus(section: ScrollChapter) {
        if (current !== section) {
            current = section
            changedChapter = true
        }
    }

    fun insert(section: ScrollChapter, previous: Boolean) {
        if (chapters.any { it.id == section.id }) return
        chapters = if (previous) listOf(section) + chapters else chapters + section
    }

    fun trim(visibleIds: Set<String>) {
        val index = chapters.indexOf(current)
        val visible = chapters.indices.filter { chapters[it].id in visibleIds }
        val first = (minOf(index, visible.firstOrNull() ?: index) - 1).coerceAtLeast(0)
        val last = (maxOf(index, visible.lastOrNull() ?: index) + 1).coerceAtMost(chapters.lastIndex)
        if (first > 0) hasEarlier = true
        if (first > 0 || last < chapters.lastIndex) chapters = chapters.subList(first, last + 1).toList()
    }

    fun collapse() {
        chapters = listOf(current)
        hasEarlier = false
    }
}

@Composable internal fun TrackScrollChapter(window: ReaderChapterWindow, scroll: LazyListState, sections: List<ScrollChapter>) {
    LaunchedEffect(window, scroll, sections) {
        snapshotFlow {
            val info = scroll.layoutInfo
            val top = info.visibleItemsInfo.firstOrNull { it.index == scroll.firstVisibleItemIndex }
            val item = if (!scroll.canScrollForward && scroll.canScrollBackward && sections.last().chapter.nextId == null)
                info.visibleItemsInfo.lastOrNull() else top
            val visible = if (scroll.isScrollInProgress) null
                else info.visibleItemsInfo.mapNotNullTo(mutableSetOf()) { scrollChapterId(it.key) }
            scrollChapterId(item?.key) to visible
        }.collect { (id, visible) ->
            sections.find { it.id == id }?.let {
                window.focus(it)
                // 回收列表头部需要重定位，等手势和惯性滚动结束后再做。
                if (visible != null) window.trim(visible)
            }
        }
    }
}

// id 内允许包含分隔符，只有最后一段属于列表项。
internal fun scrollChapterId(key: Any?) = (key as? String)?.substringBeforeLast('|')

private fun List<ScrollChapter>.indexOfScrollItem(key: String): Int? {
    val chapterId = scrollChapterId(key)
    var start = 0
    for (section in this) {
        if (section.id == chapterId) {
            val item = key.substringAfterLast('|')
            return when (item) {
                "title" -> start
                "end" -> (start + section.itemCount).takeIf { section === last() }
                else -> {
                    val source = item.removePrefix("p").toIntOrNull() ?: return null
                    val index = section.paragraphs.orEmpty().binarySearchBy(source) { it.index }
                    if (index >= 0) start + index + 1 else null
                }
            }
        }
        start += section.itemCount
    }
    return null
}

@Composable internal fun PrepareScrollChapter(section: ScrollChapter, settings: ReaderSettings) {
    val source = section.source
    LaunchedEffect(section, source, settings.mode, settings.engines, settings.parallel, settings.traditional,
        settings.textReplacements, settings.textReplacementsEnabled) {
        val prepared = withContext(Dispatchers.Default) {
            val context = currentCoroutineContext()
            val paragraphs = prepareReadingParagraphs(source, settings) { context.ensureActive() }
            PreparedScrollChapter(paragraphs, settings)
        }
        section.chapter = source
        section.prepared = prepared
    }
}

// 重建时先打开屏顶章节，保存的列表坐标也必须相对于该章。
@Composable internal fun rememberChapterListState(
    index: Int, offset: Int, chapterStart: Int, sections: List<ScrollChapter>,
): LazyListState {
    val start by rememberUpdatedState(chapterStart)
    val scroll = rememberSaveable(saver = listSaver(
        save = { state: LazyListState -> listOf((state.firstVisibleItemIndex - start).coerceAtLeast(0),
            if (state.firstVisibleItemIndex >= start) state.firstVisibleItemScrollOffset else 0) },
        restore = { LazyListState(it[0], it[1]) },
    )) { LazyListState(index, offset) }
    var previousHead by remember(scroll) { mutableStateOf(sections.first()) }
    SideEffect {
        if (previousHead !== sections.first()) {
            previousHead = sections.first()
            // 整章移入或移出列表头部时，屏顶段落可能超出 LazyColumn 默认的键查找范围。
            val indexBefore = scroll.firstVisibleItemIndex
            val key = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == indexBefore }?.key as? String
            val indexAfter = key?.let(sections::indexOfScrollItem)
            if (indexAfter != null && indexAfter != indexBefore &&
                !(scroll.isScrollInProgress && indexAfter - indexBefore in 1..MAX_KEYED_PREPEND)) {
                scroll.requestScrollToItem(indexAfter, scroll.firstVisibleItemScrollOffset)
            }
        }
    }
    return scroll
}

internal class ChapterBoundary {
    var failure by mutableStateOf<Exception?>(null)
    var attempt by mutableIntStateOf(0)
    fun retry() { failure = null; attempt++ }
}

@Composable internal fun rememberChapterBoundary(
    window: ReaderChapterWindow, scroll: LazyListState, previous: Boolean,
    sections: List<ScrollChapter>, load: suspend (String) -> Pair<Chapter, Boolean>,
): ChapterBoundary? {
    val edge = if (previous) window.chapters.first() else window.chapters.last()
    val target = (if (previous) edge.chapter.prevId.takeIf { window.hasEarlier } else edge.chapter.nextId)
        ?.takeUnless { id -> window.chapters.any { it.id == id } } ?: return null
    val boundary = remember(window, edge, target) { ChapterBoundary() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val edgeReady = edge in sections
    val edgeIndex = if (previous) 0 else sections.sumOf { it.itemCount } - 1
    val latestLoad by rememberUpdatedState(load)
    LaunchedEffect(window, scroll, edge, target, edgeReady, edgeIndex, boundary.attempt, lifecycle) {
        if (!edgeReady || boundary.failure != null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow {
                val visible = scroll.layoutInfo.visibleItemsInfo
                val item = if (previous) visible.firstOrNull() else visible.lastOrNull()
                // 文库本常有成串的短对话。提前约两屏读取并整理下一章，仍只预备相邻一章。
                // 网络章节沿用原阈值，避免提前发起额外请求。
                val ahead = if (edge.chapter.localContent != null) (visible.size * 2).coerceIn(4, 24) else 2
                // 回看已经回收的章节时，屏顶进入窗口首章就准备上一章，不等滑到章首。
                item != null && (previous || item.index >= edgeIndex - ahead) &&
                    scrollChapterId(item.key) == edge.id
            }.first { it }
            try {
                val (chapter, cached) = latestLoad(target)
                currentCoroutineContext().ensureActive()
                val section = ScrollChapter(target, chapter, cached)
                if (previous) window.prepend(section, scroll) else window.insert(section, previous = false)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { boundary.failure = e }
        }
    }
    return boundary
}
