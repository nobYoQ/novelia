package cc.novelia.app.ui.reader

import androidx.compose.runtime.*
import cc.novelia.app.data.model.Chapter
import cc.novelia.app.ui.components.base.NetworkRecoveryEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

/** 返回是否显示手动刷新提示。按章节和译文更新时间去重，切章或关闭开关时取消在途任务。 */
@Composable internal fun translationRefreshPrompt(
    section: ScrollChapter, updatedAt: Long, automatic: Boolean, ready: Boolean,
    freshness: suspend () -> Long, fetch: suspend () -> Chapter, onChanged: () -> Unit,
): Boolean {
    if(updatedAt <= 0L) return false
    LaunchedEffect(section) {
        if(section.fetchedAt == null) section.fetchedAt = freshness()
    }
    if((section.fetchedAt ?: Long.MAX_VALUE) >= updatedAt) return false
    if(!automatic || section.manualRefreshAt == updatedAt) return true

    val canRefresh by rememberUpdatedState(ready)
    val changed by rememberUpdatedState(onChanged)
    var failure by remember(section, updatedAt) { mutableStateOf<Exception?>(null) }
    NetworkRecoveryEffect(failure) { failure = null }
    if(failure != null) return true
    LaunchedEffect(section, updatedAt) {
        // 不打断选文、跳章和定位。网络返回时用户可能已打开面板。
        snapshotFlow { canRefresh }.first { it }
        val fresh = try {
            fetch()
        } catch(e: CancellationException) {
            throw e
        } catch(e: Exception) {
            currentCoroutineContext().ensureActive()
            failure = e
            return@LaunchedEffect
        }
        currentCoroutineContext().ensureActive()
        snapshotFlow { canRefresh }.first { it }
        section.fetchedAt = maxOf(updatedAt, System.currentTimeMillis())
        if(fresh != section.source) {
            section.source = fresh
            changed()
        }
    }
    return false
}
