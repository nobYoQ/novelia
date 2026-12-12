package cc.novelia.app.ui.reader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import cc.novelia.app.data.model.*
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.friendlyMessage
import cc.novelia.app.ui.navigation.AppController
import kotlinx.coroutines.*

/** 与跨章复用的目录同寿命。搜索文本与正文片段不进持久化状态。 */
internal class BookSearchSession {
    var panel by mutableStateOf(false)
    var query by mutableStateOf("")
        private set
    var range by mutableStateOf(BookSearchRange.All)
        private set
    var language by mutableStateOf(BookSearchLanguage.Display)
        private set
    var through by mutableStateOf("")
        private set
    var anchor by mutableStateOf<BookSearchBoundary?>(null)
    var result by mutableStateOf<BookTextSearchResult?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var failure by mutableStateOf<String?>(null)
        private set
    var history by mutableStateOf(emptyList<String>())
    var collapsed by mutableStateOf(emptySet<String>())
    var selected by mutableIntStateOf(-1)
    var navigating by mutableStateOf(false)
    var list by mutableStateOf(LazyListState())
        private set
    var scrollToSelection by mutableStateOf(false)
    val current get() = result?.matches?.getOrNull(selected)
    private var task: Job? = null
    private var version = 0
    private var projection: List<Any>? = null

    fun checkProjection(settings: ReaderSettings, generation: Long) {
        val key = listOf(settings.mode, settings.engines, settings.parallel, settings.traditional,
            settings.activeTextReplacements, generation)
        if(projection != null && projection != key && (busy || result != null)) invalidate()
        projection = key
    }

    fun change(text: String = query, scope: BookSearchRange = range, part: BookSearchLanguage = language, last: String = through) {
        reset()
        query = text.take(200)
        range = scope
        language = part
        through = last
    }

    fun invalidate() {
        reset()
        failure = "正文或显示方式有变化，请重新搜索"
    }

    fun reset() {
        version++
        task?.cancel()
        task = null
        busy = false
        result = null
        failure = null
        selected = -1
        navigating = false
        collapsed = emptySet()
        list = LazyListState()
        scrollToSelection = false
    }

    fun close() {
        reset()
        panel = false
        history = emptyList()
        query = ""
        anchor = null
    }

    fun submit(c: AppController, ref: BookRef, toc: List<TocItem>, cached: Set<String>, settings: ReaderSettings) {
        val term = query.trim()
        if(busy || term.isBlank()) return
        reset()
        val options = BookSearchOptions(range, language, anchor, through.toIntOrNull())
        val request = version
        val binding = c.session.capture()
        val generation = c.store.chapterGeneration(ref)
        history = (listOf(term) + history.filterNot { it.equals(term, ignoreCase = true) }).take(8)
        busy = true
        // 弹层关闭或在首批结果中跨章时，继续扫描同一本书。离开阅读器时显式取消。
        task = c.scope.launch {
            try {
                val found = withContext(Dispatchers.Default) {
                    searchBookText(toc, term, settings, load = { id ->
                        currentCoroutineContext().ensureActive()
                        c.session.ensureCurrent(binding)
                        if(c.store.chapterGeneration(ref) != generation) throw CancellationException()
                        if(ref.isLocal) withContext(Dispatchers.IO) { c.store.documentChapter(ref.id, id).toReaderChapter() }
                        else if(id in cached) withContext(Dispatchers.IO) { c.store.cachedChapter(ref, id) } else null
                    }, options = options, onProgress = { page ->
                        withContext(Dispatchers.Main.immediate) { if(version == request) result = page }
                    })
                }
                if(request == version) result = found
            } catch(e: CancellationException) {
                if(request == version) invalidate()
                throw e
            } catch(e: Exception) {
                if(request == version) { failure = e.friendlyMessage(); result = null; navigating = false }
            } finally {
                if(request == version) { busy = false; task = null }
            }
        }
    }
}
