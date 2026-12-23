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
    var targets by mutableStateOf(single?.let { setOf(it) } ?: people.filter {
        it.id.isNotEmpty() && it.kind == ReferenceKind.Person
    }.take(100).toSet())
    var plan by mutableStateOf<ReferenceAiPlan?>(null)
    var preview by mutableStateOf<AiReviewEdits?>(null)
        private set
    private var reviewChanges = AiReviewChanges()
    var showProgress by mutableStateOf(false)
    var status by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
    var job by mutableStateOf<Job?>(null)
    var saving by mutableStateOf(false)
    val results = mutableStateListOf<AiExtraction>()
    private var merged: AiMerge? = null
    val fullyMerged get() = merged != null
    var groups by mutableStateOf<List<AiSummaryGroup>>(emptyList())
        private set
    val summaries = mutableStateListOf<Map<String, AiSummary>>()
    private val usage = mutableStateListOf<Pair<Long?, Long?>>()
    val tokens: String get() = if(usage.isEmpty()) "" else {
        val label = if(usage.any { it.first == null || it.second == null }) "（部分未返回）" else ""
        if(usage.all { it.first == null && it.second == null }) ""
        else "输入 ${usage.sumOf { it.first ?: 0L }} · 输出 ${usage.sumOf { it.second ?: 0L }} tokens$label"
    }

    fun belongsToCurrentSession() = binding == c.session.capture() && generation == c.store.chapterGeneration(ref)
    val retained get() = c.referenceAiTasks[ref.key] === this

    fun launch(label: String, work: suspend () -> Unit) {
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
        paused = false
        status = label
        error = null
        job = c.scope.launch(start = CoroutineStart.LAZY) {
            try { work() }
            catch(e: CancellationException) { paused = true; throw e }
            catch(e: ReferenceAiError) { error = e.message }
            catch(_: Exception) { error = if(saving) "保存失败，请检查词条和本地存储" else "整理失败，请检查本地资料或重试" }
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
        plan = null
        preview = null
        reviewChanges = AiReviewChanges()
        showProgress = false
        error = null
        results.clear()
        merged = null
        groups = emptyList()
        summaries.clear()
        usage.clear()
    }

    private fun ensureCurrent() {
        if(!belongsToCurrentSession() ||
            catalog.stored != c.store.state.value.readerReferences[ref.key].orEmpty())
            throw ReferenceAiError("账号、书源、缓存或资料已变化，请结束任务后重新整理")
    }

    suspend fun prepare() {
        ensureCurrent()
        val selected = if(complete) targets.toList() else null
        val checked = checkNotNull(config)
        val leads = !complete && mainOnly
        val sampling = leads && sample
        val chapters = range ?: throw ReferenceAiError("请选择正确的起止章节")
        scan = null
        plan = withContext(Dispatchers.Default) {
            referenceAiPlan(at, settings, catalog.toc, chapters, selected, checked, leads, sampling, progress = { scan = it }) { id ->
                withContext(Dispatchers.IO) {
                    ensureCurrent()
                    if(ref.isLocal) c.store.documentChapter(ref.id, id).toReaderChapter() else c.store.cachedChapter(ref, id)
                }
            }
        }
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
        usage.add(reply.input to reply.output)
        return reply.content
    }

    private suspend fun merge(): AiMerge {
        status = "合并事实和关系"
        val accepted = results.toList()
        val leads = checkNotNull(plan).batches.first().mainOnly
        return withContext(Dispatchers.Default) { mergeReferenceAi(catalog.entries, accepted, leads) }
    }

    suspend fun generate() {
        started = true
        val batches = checkNotNull(plan).batches
        val checked = checkNotNull(config)
        for(i in results.size until batches.size) {
            batchStarted = android.os.SystemClock.elapsedRealtime()
            status = "提取人物事实"
            val batch = batches[i]
            val history = results.toList()
            val data = withContext(Dispatchers.Default) { batch.payload(history) }
            val reply = request(checked, batch.instruction(), data)
            status = "核对原文证据"
            results.add(withContext(Dispatchers.Default) { batch.extract(reply) })
            preview = null
        }
        // 仅在所有正文批次完成后固定档案与汇总分组，重试沿用同一份编号和已成功结果。
        if(merged == null) {
            val collected = merge()
            val pending = withContext(Dispatchers.Default) { collected.groups(checked.contextChars) }
            merged = collected
            groups = pending
        }
        for(i in summaries.size until groups.size) {
            batchStarted = android.os.SystemClock.elapsedRealtime()
            status = "整理简介与关系"
            val group = groups[i]
            val reply = request(checked, referenceAiSummaryInstruction, group.payload)
            summaries.add(withContext(Dispatchers.Default) { group.parse(reply) })
            preview = null
        }
        review()
    }

    /** 部分预览是纯本地操作，不发起新请求，也不改变后续续跑使用的临时档案。 */
    suspend fun review() {
        ensureCurrent()
        showProgress = false
        if(preview != null) return
        val collected = merged ?: merge()
        val completed = summaries.toList()
        status = "生成预览"
        preview = AiReviewEdits(withContext(Dispatchers.Default) {
            collected.preview(buildMap { completed.forEach { putAll(it) } })
        }, reviewChanges)
    }

    suspend fun save(drafts: List<AiDraft>) {
        saving = true
        ensureCurrent()
        if(c.store.recoveryIssue.value != null) throw ReferenceAiError("请先恢复本地资料")
        withContext(Dispatchers.IO) {
            val updated = c.store.state.value.applyReferenceAi(ref, catalog.timeline, catalog.stored, drafts)
                .readerReferences.getValue(ref.key)
            ensureCurrent()
            var committed = false
            c.store.updateAndFlush { state ->
                if(state.readerReferences[ref.key].orEmpty() != catalog.stored) throw ReferenceAiError("词条已变化，请重新打开整理")
                committed = true
                state.copy(readerReferences = state.readerReferences + (ref.key to updated))
            }
            if(!committed) throw ReferenceAiError("请先恢复本地资料")
        }
        release()
    }
}
