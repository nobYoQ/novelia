package cc.novelia.app.data.chapters

import cc.novelia.app.data.auth.SessionChangedException
import cc.novelia.app.data.network.ApiException
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

internal const val MAX_CONCURRENT_CHAPTERS = 3
internal const val MAX_CACHE_BATCH = 200

@Serializable
internal enum class ChapterFailure(val label: String) {
    Timeout("请求超时"), Unavailable("章节暂不可用"), Network("请求失败"),
    Invalid("正文格式异常"), Evicted("超出缓存预算，已被清理"),
}

internal enum class CacheStop(val label: String) {
    Network("网络不可用，请联网后继续"), Wifi("已离开 Wi-Fi，请连接 Wi-Fi 或调整限制"),
    Login("登录已失效，请重新登录后继续"), Permission("当前账号暂无权限，请检查账号状态"),
    Session("账号或书源已变化，请重新打开本书"), Storage("写入失败，请检查存储空间"),
    RateLimited("请求过于频繁，请稍后继续"),
}

internal class CachePaused(val reason: CacheStop) : IOException(reason.label)
internal typealias ChapterReport = suspend (String, ChapterFailure?) -> Unit

/** 每次重试重新取得并发名额，并重新执行调用方的网络、账号与缓存代次检查。 */
private suspend fun loadChapter(id: String, slots: Semaphore, load: suspend (String) -> Unit): ChapterFailure? {
    var attempt = 0
    while(true) {
        try {
            slots.withPermit {
                currentCoroutineContext().ensureActive()
                load(id)
            }
            return null
        } catch(e: CachePaused) {
            throw e
        } catch(_: SessionChangedException) {
            throw CachePaused(CacheStop.Session)
        } catch(e: ApiException) {
            when(e.status) {
                401 -> throw CachePaused(CacheStop.Login)
                403 -> throw CachePaused(CacheStop.Permission)
                429 -> throw CachePaused(CacheStop.RateLimited)
                408, 504 -> if(attempt >= 2) return ChapterFailure.Timeout
                502, 503 -> if(attempt >= 2) return ChapterFailure.Unavailable
                else -> return ChapterFailure.Unavailable
            }
        } catch(_: SocketTimeoutException) {
            if(attempt >= 2) return ChapterFailure.Timeout
        } catch(_: SerializationException) {
            return ChapterFailure.Invalid
        } catch(_: IOException) {
            return ChapterFailure.Network
        }
        delay(if(attempt++ == 0) 400L else 1000L)
    }
}

/** 单章错误按 ID 汇报，整批暂停或取消时立即结束其他工作协程。 */
internal suspend fun cacheChapterBatch(
    ids: List<String>,
    slots: Semaphore = Semaphore(MAX_CONCURRENT_CHAPTERS),
    load: suspend (String) -> Unit,
    progress: ChapterReport,
) = coroutineScope {
    val chapters = ids.distinct()
    val lock = Mutex()
    var next = 0
    List(minOf(MAX_CONCURRENT_CHAPTERS, chapters.size)) {
        async {
            while(true) {
                ensureActive()
                val id = lock.withLock { chapters.getOrNull(next)?.also { next++ } } ?: break
                val failure = loadChapter(id, slots, load)
                lock.withLock {
                    ensureActive()
                    progress(id, failure)
                }
            }
        }
    }.awaitAll()
    Unit
}
