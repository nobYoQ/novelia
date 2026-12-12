package cc.novelia.app.data.chapters

import cc.novelia.app.data.auth.SessionBinding
import cc.novelia.app.data.cache.ChapterCacheGeneration
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.WebDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

internal data class ChapterCacheKey(val book: BookRef, val binding: SessionBinding)

/** 只记录用户选择的章节和失败类别，完成情况始终可以由磁盘重建。 */
@Serializable
internal data class ChapterCheckpoint(
    val ids: List<String>,
    val wifiOnly: Boolean,
    val failures: Map<String, ChapterFailure> = emptyMap(),
) {
    init {
        require(ids.size in 1..MAX_CACHE_BATCH && ids.distinct().size == ids.size)
        require(failures.keys.all { it in ids })
    }

    // 目录可能插章、换序或删章。禁止用旧章号套用新目录。
    fun reconcile(directory: List<String>, cached: Set<String>): ChapterCheckpoint? {
        val chosen = ids.toHashSet()
        val available = directory.filter { it in chosen }
        if(available.isEmpty()) return null
        return copy(ids = available, failures = failures.filterKeys { it in available && it !in cached })
    }
}

internal data class ChapterCacheRequest(
    val key: ChapterCacheKey, val generation: ChapterCacheGeneration,
    val plan: ChapterCheckpoint, val detail: WebDetail? = null,
    val ids: List<String> = plan.ids, val cached: Set<String> = emptySet(),
) {
    init {
        require(key.book.isWebNovel && ids.isNotEmpty() && ids.all { it in plan.ids && it !in cached })
        require(cached.all { it in plan.ids && it !in plan.failures })
    }
}

internal data class ChapterCacheProgress(
    val generation: ChapterCacheGeneration,
    val plan: ChapterCheckpoint,
    val cached: Set<String> = emptySet(),
    val result: String? = null,
    val succeeded: Boolean = false,
    val stop: CacheStop? = null,
) {
    val total get() = plan.ids.size
    val completed get() = cached.size
    val remaining get() = total - completed - plan.failures.size
    val busy get() = result == null

    fun reported(id: String, failure: ChapterFailure?): ChapterCacheProgress {
        require(id in plan.ids)
        return if(failure == null) copy(cached = cached + id,
            plan = if(id in plan.failures) plan.copy(failures = plan.failures - id) else plan)
        else copy(cached = cached - id, plan = plan.copy(failures = plan.failures + (id to failure)))
    }

    fun finished(cause: Throwable?): ChapterCacheProgress {
        val success = cause == null && completed == total
        val label = when {
            success -> "缓存完成，可在目录查看当前离线范围。"
            cause is CancellationException -> "已取消，已完成的缓存会保留。"
            cause is CachePaused -> "已暂停：${cause.reason.label}"
            cause != null -> "缓存中断，请稍后继续。"
            remaining > 0 -> "仍有未处理章节，可继续补齐。"
            else -> "部分章节未能缓存，可单独重试。"
        }
        return copy(result = label, succeeded = success, stop = (cause as? CachePaused)?.reason)
    }
}

/** 仅重试指定的缺章。保留整批范围，单章重试后仍能继续其余未处理章节。 */
internal fun ChapterCheckpoint.resume(
    key: ChapterCacheKey, generation: ChapterCacheGeneration, directory: List<String>,
    cachedIds: Set<String>, wifi: Boolean, detail: WebDetail?, only: Set<String>? = null,
): ChapterCacheRequest? {
    val current = reconcile(directory, cachedIds)?.copy(wifiOnly = wifi) ?: return null
    val work = current.ids.filter { it !in cachedIds && (only == null || it in only) }
    if(work.isEmpty()) return null
    return ChapterCacheRequest(key, generation, current, detail, work, current.ids.filterTo(hashSetOf()) { it in cachedIds })
}

/** 同一本书同一会话只运行一批。进度不保留整本详情或异常原文。 */
internal class ChapterCacheQueue(
    private val scope: CoroutineScope,
    private val cache: suspend (ChapterCacheRequest, ChapterReport) -> Unit,
) {
    private val jobs = mutableMapOf<ChapterCacheKey, Job>()
    private val mutable = MutableStateFlow<Map<ChapterCacheKey, ChapterCacheProgress>>(emptyMap())
    val progress = mutable.asStateFlow()

    @Synchronized fun start(request: ChapterCacheRequest) {
        val key = request.key
        if(key in jobs) {
            if(mutable.value[key]?.generation == request.generation) return
            jobs.remove(key)?.cancel()
        }
        mutable.update { states ->
            val recent = states.entries.filter { !it.value.busy && it.key != key }.takeLast(24)
            states.filterValues { it.busy } + recent.associate { it.toPair() } +
                (key to ChapterCacheProgress(request.generation, request.plan, request.cached))
        }
        val job = scope.async(start = CoroutineStart.LAZY) {
            cache(request) { id, failure ->
                mutable.update { states ->
                    val active = states[key]
                    if(active?.generation != request.generation || !active.busy) states
                    else states + (key to active.reported(id, failure))
                }
            }
        }
        jobs[key] = job
        job.invokeOnCompletion { cause -> synchronized(this) {
            if(jobs[key] === job) {
                jobs.remove(key)
                mutable.update { it + (key to it.getValue(key).finished(cause)) }
            }
        } }
        job.start()
    }

    @Synchronized fun cancel(key: ChapterCacheKey) { jobs[key]?.cancel() }
}
