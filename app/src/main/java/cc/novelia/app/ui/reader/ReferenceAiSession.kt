package cc.novelia.app.ui.reader

import androidx.compose.runtime.*
import cc.novelia.app.data.model.*
import cc.novelia.app.data.referenceai.*
import cc.novelia.app.reader.*
import cc.novelia.app.ui.navigation.AppController
import kotlinx.coroutines.*

internal enum class AiScope(val label: String) { Current("本章"), Through("从头至此"), Book("全书"), Custom("自选范围") }
internal enum class AiPage { Select, Settings, Targets }

/** 从本地扫描开始由应用界面持有。收起面板不取消任务，只有明确点击发送才会访问模型。 */
internal class ReferenceAiSession(
    val c: AppController, val ref: BookRef, val at: ReferenceWindow, val settings: ReaderSettings,
    val catalog: ReferenceCatalog, val single: ReaderReference?, val store: ReferenceAiStore, val client: ReferenceAiClient,
) {
    private val binding = c.session.capture()
    private val generation = c.store.chapterGeneration(ref)
    val people = catalog.entries
    val directory = referenceAiChapters(at, catalog.toc)
    val currentChapter = directory.indexOfFirst { it.id == at.chapterId } + 1
    var page by mutableStateOf(AiPage.Select)
    var rangeMode by mutableStateOf(AiScope.Current)
    var first by mutableStateOf("1")
    var last by mutableStateOf(currentChapter.toString())
    val range: IntRange? get() = when(rangeMode) {
        AiScope.Current -> currentChapter..currentChapter
        AiScope.Through -> 1..currentChapter
        AiScope.Book -> 1..directory.size
        AiScope.Custom -> ((first.toIntOrNull() ?: 0)..(last.toIntOrNull() ?: 0))
            .takeIf { !it.isEmpty() && it.first > 0 && it.last <= directory.size }
    }
    var scan by mutableStateOf<AiScanProgress?>(null)
    var started by mutableStateOf(false)
    var batchStarted by mutableLongStateOf(0L)
    var paused by mutableStateOf(false)
    var pickedQuery by mutableStateOf("")
    var config by mutableStateOf<ReferenceAiConfig?>(null)
    var complete by mutableStateOf(single != null)
    var mainOnly by mutableStateOf(false)
    var sample by mutableStateOf(false)
    var readOnly by mutableStateOf(false)
    var summaryOnly by mutableStateOf(single != null)
    var targets by mutableStateOf(single?.let { setOf(it) } ?: people.filter {
        it.id.isNotEmpty() && it.kind == ReferenceKind.Person
    }.take(100).toSet())
    var pipeline by mutableStateOf<ReferenceAiPipeline?>(null)
        private set
    val plan get() = pipeline?.plan
    var progress by mutableStateOf(AiRunProgress())
        private set
    val finished get() = progress.stage == AiStage.Complete
    val groups get() = pipeline?.groups.orEmpty()
    val partialLabel: String? get() = when {
        finished -> null
        groups.isNotEmpty() -> "部分结果 · 已汇总 ${progress.summarized}/${groups.size} 组，未汇总的简介暂用最近一条事实"
        else -> "部分结果 · 已提取 ${progress.extracted}/${plan?.batches?.size} 批，尚未汇总"
    }
    var preview by mutableStateOf<AiReviewEdits?>(null)
        private set
    private var reviewChanges = AiReviewChanges()
    var showProgress by mutableStateOf(false)
    var status by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
    var runError by mutableStateOf<String?>(null)
        private set
    var job by mutableStateOf<Job?>(null)
    var saving by mutableStateOf(false)
    private var inputTokens = 0L
    private var outputTokens = 0L
    private var incompleteUsage = false
    var tokens by mutableStateOf("")
        private set

    fun belongsToCurrentSession() = binding == c.session.capture() && generation == c.store.chapterGeneration(ref)
    val retained get() = c.referenceAiTasks[ref.key] === this

    fun launch(label: String, generating: Boolean = false, work: suspend () -> Unit) {
        if(job != null) return
        val existing = c.referenceAiTask(ref)
        if(existing != null && existing !== this) {
            error = "本书已有整理任务，请从速查列表打开"
            return
        }
        if(!belongsToCurrentSession()) {
            error = "账号、书源或缓存已变化，请重新打开速查"
            return
        }
        c.referenceAiTasks[ref.key] = this
        if(generating || !started) {
            paused = false
            runError = null
        }
        status = label
        error = null
        job = c.scope.launch(start = CoroutineStart.LAZY) {
            try { work() }
            catch(e: CancellationException) {
                if(generating) paused = true else if(!started) release()
                throw e
            }
            catch(e: Exception) {
                val message = (e as? ReferenceAiError)?.message ?:
                    if(saving) "保存失败，请检查词条和本地存储" else "整理失败，请检查本地资料或重试"
                if(generating) runError = message else error = message
                if(!started && plan == null) release()
            }
            finally { job = null; saving = false }
        }
        job?.start()
    }

    fun release() {
        if(retained) c.referenceAiTasks.remove(ref.key)
    }

    fun discard() {
        if(saving) return
        job?.cancel()
        release()
    }

    fun reset() {
        release()
        scan = null
        started = false
        paused = false
        pipeline = null
        progress = AiRunProgress()
        preview = null
        reviewChanges = AiReviewChanges()
        showProgress = false
        error = null
        runError = null
        inputTokens = 0L
        outputTokens = 0L
        incompleteUsage = false
        tokens = ""
    }

    private fun ensureCurrent() {
        if(!belongsToCurrentSession())
            throw ReferenceAiError("账号、书源或缓存已变化，请重新打开速查")
    }

    suspend fun prepare() {
        ensureCurrent()
        val selected = if(complete) targets.toList() else null
        val checked = checkNotNull(config)
        val leads = !complete && mainOnly
        val sampling = leads && sample
        val chapters = range ?: throw ReferenceAiError("请选择正确的起止章节")
        val truncate = readOnly && chapters.last == currentChapter
        val focused = complete && summaryOnly
        scan = null
        val prepared = withContext(Dispatchers.Default) {
            referenceAiPlan(at, settings, catalog.toc, chapters, selected, checked, leads, sampling,
                progress = { scan = it }, readOnly = truncate, summaryOnly = focused) { id ->
                withContext(Dispatchers.IO) {
                    ensureCurrent()
                    if(ref.isLocal) c.store.documentChapter(ref.id, id).toReaderChapter() else c.store.cachedChapter(ref, id)
                }
            }
        }
        ensureCurrent()
        pipeline = ReferenceAiPipeline(prepared, catalog.entries, checked.contextChars)
    }

    private suspend fun request(checked: ReferenceAiConfig, instruction: String, data: String): String {
        currentCoroutineContext().ensureActive()
        val key = withContext(Dispatchers.IO) {
            if(store.read() != checked) throw ReferenceAiError("接口设置已变化，请结束任务后重新整理")
            store.key(checked)
        }
        ensureCurrent()
        val reply = withContext(Dispatchers.IO) { client.complete(checked, key, instruction, data) }
        ensureCurrent()
        inputTokens += reply.input ?: 0L
        outputTokens += reply.output ?: 0L
        if(reply.input == null || reply.output == null) incompleteUsage = true
        if(reply.input != null || reply.output != null || tokens.isNotBlank()) {
            tokens = "输入 $inputTokens · 输出 $outputTokens tokens" + if(incompleteUsage) "（部分未返回）" else ""
        }
        return reply.content
    }

    fun generate() = launch("连接模型", generating = true) {
        started = true
        showProgress = true
        val checked = checkNotNull(config)
        checkNotNull(pipeline).run(onProgress = { next ->
            if(next.extracted != progress.extracted || next.summarized != progress.summarized) preview = null
            progress = next
            status = when(next.stage) {
                AiStage.Extract -> "提取事实"
                AiStage.Verify -> "核对原文证据"
                AiStage.Merge -> "合并事实和关系"
                AiStage.Summarize -> "整理简介与关系"
                AiStage.Complete -> "生成预览"
            }
        }) { instruction, data ->
            batchStarted = android.os.SystemClock.elapsedRealtime()
            request(checked, instruction, data)
        }
        review()
    }

    /** 部分预览是纯本地操作，不发起新请求，也不改变后续续跑使用的临时档案。 */
    suspend fun review() {
        ensureCurrent()
        if(preview == null) {
            status = "生成预览"
            preview = AiReviewEdits(checkNotNull(pipeline).preview(), reviewChanges)
        }
        showProgress = false
    }

    suspend fun save(drafts: List<AiDraft>): ReaderReference? {
        saving = true
        ensureCurrent()
        if(c.store.recoveryIssue.value != null) throw ReferenceAiError("请先恢复本地资料")
        val focus = withContext(Dispatchers.IO) {
            val library = c.store.state.value
            val current = library.readerReferences[ref.key].orEmpty()
            val selected = rebaseReferenceAi(catalog.timeline, catalog.stored, current, drafts)
            val updated = library.applyReferenceAi(ref, catalog.timeline, current, selected)
                .readerReferences.getValue(ref.key)
            ensureCurrent()
            var committed = false
            c.store.updateAndFlush { state ->
                if(state.readerReferences[ref.key].orEmpty() != current) throw ReferenceAiError("词条刚刚变化，请再点一次保存")
                committed = true
                state.copy(readerReferences = state.readerReferences + (ref.key to updated))
            }
            if(!committed) throw ReferenceAiError("请先恢复本地资料")
            single?.let { target ->
                val id = target.id.ifBlank { selected.firstOrNull { !it.related }?.after?.id.orEmpty() }
                updated.firstOrNull { it.id == id }?.let(catalog.timeline::project)
            }
        }
        release()
        return focus
    }
}
