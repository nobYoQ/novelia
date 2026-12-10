package cc.novelia.app.ui.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cc.novelia.app.reader.ReadingTextMatch
import cc.novelia.app.reader.ReadingReturnPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal const val READER_EPUB_FRAGMENT = "readerEpubFragment"

/**
 * 一次跨章意图：普通跳转到章首，向前翻章可到末页，全书搜索可携带精确命中位置。
 * 目标与加载任务一起保存，重试继续使用同一意图。
 */
internal data class ReaderChapterTarget(
    val id: String,
    val startAtEnd: Boolean = false,
    val searchMatch: ReadingTextMatch? = null,
    val returnPoint: ReadingReturnPoint? = null,
    val automatic: Boolean = false,
    val epubFragment: String? = null,
    val noteId: String? = null,
    val noteParagraph: Int? = null,
)

/**
 * 跨章加载状态机：请求期间保留当前章节，只有成功才通过 onLoaded 提交新章节。
 * 失败保留 target 供重试，新请求先取消旧任务；generation 防止旧任务的结果或 finally
 * 修改新请求的加载状态。默认在主线程更新 Compose 状态，load 自行安排耗时 IO。
 */
internal class ReaderChapterLoad<T>(
    private val scope: CoroutineScope,
    private val load: suspend (String) -> T,
    private val onLoaded: (ReaderChapterTarget, T) -> Unit,
    private val errorMessage: (Exception) -> String,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) {
    var target by mutableStateOf<ReaderChapterTarget?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var failure by mutableStateOf<Throwable?>(null)
        private set
    private var job: Job? = null
    private var generation = 0

    /** 相同的在途目标不重复加载；不同目标先使旧代次失效，再启动可取消的新请求。 */
    fun request(next: ReaderChapterTarget) {
        if(loading && target == next) return
        cancel()
        target = next
        loading = true
        val requestGeneration = generation
        job = scope.launch(dispatcher) {
            try {
                val result = load(next.id)
                ensureActive()
                if(generation == requestGeneration) onLoaded(next, result)
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) {
                if(generation == requestGeneration) {
                    failure = e; error = errorMessage(e)
                    // 自动续章失败后重试属于用户的新操作，只打开章节，不恢复自动阅读。
                    target = next.copy(automatic = false)
                }
            } finally {
                if(generation == requestGeneration) {
                    loading = false
                    if(error == null) target = null
                }
            }
        }
    }

    fun retry() { target?.let(::request) }

    fun cancel() {
        generation++
        job?.cancel()
        job = null
        target = null
        loading = false
        error = null
        failure = null
    }
}
