package cc.novelia.app.data.chapters

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import cc.novelia.app.data.auth.AuthenticationSession
import cc.novelia.app.data.auth.SessionChangedException
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.network.NoveliaApi
import cc.novelia.app.data.storage.LocalStore
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore

fun chapterNetworkAllowed(context: Context, wifiOnly: Boolean): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val network = manager.activeNetwork ?: return false
    val capabilities = manager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        (!wifiOnly || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
}

/**
 * 手动离线缓存最多三章并行，自动预读沿 nextId 顺序执行；整批捕获账号绑定和缓存代次。
 * 每章检查取消与账号状态，新增网络读取前检查网络策略；清理缓存后不能继续用旧代次写入。
 * 手动缓存检查实际落盘结果，自动预读则尽力改善体验，失败由阅读页面处理而不替换当前正文。
 */
class ChapterOffline(
    private val store: LocalStore, private val api: NoveliaApi, private val session: AuthenticationSession,
    private val networkAllowed: (Boolean) -> Boolean = { chapterNetworkAllowed(store.context, it) },
) {
    private val slots = Semaphore(MAX_CONCURRENT_CHAPTERS)
    internal suspend fun cache(request: ChapterCacheRequest, progress: ChapterReport) = withContext(Dispatchers.IO) {
        val (key, generation, plan) = request
        val (ref, binding) = key
        val saveDirectory = AtomicBoolean(true)
        val done = request.cached.toMutableSet()
        val failures = plan.failures.toMutableMap()

        fun checkCurrent() {
            try {
                session.ensureCurrent(binding)
            } catch(_: SessionChangedException) {
                throw CachePaused(CacheStop.Session)
            }
            if(store.chapterGeneration(ref) != generation) throw CancellationException("缓存已清理")
        }
        fun checkNetwork() {
            if(!networkAllowed(plan.wifiOnly)) {
                throw CachePaused(if(plan.wifiOnly && networkAllowed(false)) CacheStop.Wifi else CacheStop.Network)
            }
        }
        fun persist(snapshot: ChapterCheckpoint?) {
            checkCurrent()
            try {
                store.savePendingChapters(key, generation, snapshot)
            } catch(_: IOException) {
                throw CachePaused(CacheStop.Storage)
            }
        }

        // 首次请求前保存范围。已完成的正文就是检查点，无需每下载一章就重写任务文件。
        persist(plan)
        cacheChapterBatch(request.ids, slots, load = { id ->
            checkCurrent()
            if(store.cachedChapter(ref, id) == null) {
                checkNetwork()
                try {
                    store.chapterRequests.load(api, session, binding, generation, ref, id, recoverNetwork = false)
                } catch(e: IOException) {
                    checkCurrent()
                    checkNetwork()
                    throw e
                }
                currentCoroutineContext().ensureActive()
                checkCurrent()
                if(store.cachedChapter(ref, id) == null) throw CachePaused(CacheStop.Storage)
            }
            if(saveDirectory.compareAndSet(true, false)) {
                try {
                    store.withChapterCacheGeneration(ref, generation) {
                        store.retainBookDetail(ref, binding.cacheAccount, request.detail)
                    } ?: throw CancellationException("缓存已清理")
                } catch(_: IOException) {
                    throw CachePaused(CacheStop.Storage)
                }
            }
        }) { id, failure ->
            if(failure == null) {
                done += id
                failures.remove(id)
            } else {
                failures[id] = failure
                persist(plan.copy(failures = failures.toMap()))
            }
            progress(id, failure)
        }
        // 预算淘汰可能发生在同一批的后续写入中，不能把刚被淘汰的章节算作可离线阅读。
        currentCoroutineContext().ensureActive()
        checkCurrent()
        val present = store.cachedIds(done.associateBy { store.chapterFile(ref, it).name })
        for(id in done - present) {
            failures[id] = ChapterFailure.Evicted
            progress(id, ChapterFailure.Evicted)
        }
        persist(if(present.size == plan.ids.size) null else plan.copy(failures = failures.toMap()))
    }

    /** 沿 nextId 最多预读五章，使用 visited 防止服务端章节链接形成环；已有缓存可直接复用。 */
    suspend fun prefetch(ref: BookRef, first: String?, count: Int, wifiOnly: Boolean) = withContext(Dispatchers.IO) {
        if(first == null || count <= 0 || ref.isLocal || ref.isWenku) return@withContext
        val binding = session.capture()
        val generation = store.chapterGeneration(ref)
        val visited = mutableSetOf<String>()
        var next: String? = first
        repeat(count.coerceIn(0, 5)) {
            currentCoroutineContext().ensureActive()
            val id = next ?: return@withContext
            if(!visited.add(id)) return@withContext
            session.ensureCurrent(binding)
            if(generation != store.chapterGeneration(ref) || !networkAllowed(wifiOnly)) return@withContext
            val cached = store.cachedChapter(ref, id)
            val chapter = cached ?: store.chapterRequests.load(api, session, binding, generation, ref, id)
            currentCoroutineContext().ensureActive()
            session.ensureCurrent(binding)
            next = chapter.nextId
        }
    }
}
