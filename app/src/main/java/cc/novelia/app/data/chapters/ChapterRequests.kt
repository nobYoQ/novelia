package cc.novelia.app.data.chapters

import cc.novelia.app.data.auth.AuthenticationSession
import cc.novelia.app.data.auth.SessionBinding
import cc.novelia.app.data.cache.ChapterCacheGeneration
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.network.NoveliaApi
import cc.novelia.app.data.network.SharedRequest
import cc.novelia.app.data.network.encodeSegment
import cc.novelia.app.data.storage.LocalStore
import cc.novelia.app.data.storage.appJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * 章节网络请求的共享与落盘边界。身份包含 API 实例、账号/登录代次、缓存代次和书章标识，
 * 防止不同账号或清理缓存前后的请求相互复用；强制刷新也可以共享同身份的在途请求。
 * 读取磁盘缓存的优先级由调用方决定，本类负责真正发起网络读取。
 */
class ChapterRequests(private val store: LocalStore) {
    private data class Key(val api: NoveliaApi, val binding: SessionBinding, val generation: ChapterCacheGeneration, val book: BookRef, val chapter: String)
    private val requests = SharedRequest<Key, Chapter>()

    fun invalidateBefore(generation: Long) { requests.cancelWhere { it.generation.all < generation } }
    fun invalidateBook(ref: BookRef) { requests.cancelWhere { it.book == ref } }

    suspend fun load(api: NoveliaApi, session: AuthenticationSession, binding: SessionBinding,
        generation: ChapterCacheGeneration, ref: BookRef, id: String, recoverNetwork: Boolean = true): Chapter {
        session.ensureCurrent(binding)
        if (generation != store.chapterGeneration(ref)) throw CancellationException("缓存已清理")
        val chapter = requests.await(Key(api, binding, generation, ref, id)) {
            session.ensureCurrent(binding)
            if (generation != store.chapterGeneration(ref)) throw CancellationException("缓存已清理")
            val fetched = appJson.decodeFromString<Chapter>(api.request("GET", "novel/${ref.key}/chapter/${encodeSegment(id)}",
                binding = binding, recoverNetwork = recoverNetwork))
            currentCoroutineContext().ensureActive()
            session.ensureCurrent(binding)
            // 缓存写入失败不妨碍前台阅读已成功返回的正文。
            store.withChapterCacheGeneration(ref, generation) {
                runCatching { store.cacheChapter(ref, id, fetched); recordChapterFreshness(store, ref, id) }
                runCatching { store.retainBookDetail(ref, binding.cacheAccount) }
            } ?: throw CancellationException("缓存已清理")
            fetched
        }
        // 共享任务完成后，每个订阅者还需重新检查自己的取消状态和当前环境。
        currentCoroutineContext().ensureActive()
        session.ensureCurrent(binding)
        if (generation != store.chapterGeneration(ref)) throw CancellationException("缓存已清理")
        return chapter
    }
}
