package cc.novelia.app.ui.feedback

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.mutableStateListOf

internal const val MaxNoticeCards = 3

/** 只有可恢复的书架移出操作使用底部撤销条，其他操作仍由右上角提示承载。 */
internal class ShelfUndoVisuals(override val message: String, val previousOrder: List<String> = emptyList()) : SnackbarVisuals {
    override val actionLabel = "撤销"
    override val withDismissAction = true
    override val duration = SnackbarDuration.Long
}

/** 每个请求独占一个 Material 状态，保留挂起、取消和操作结果的原有语义。 */
internal class NoticeStack(private val single: SnackbarHostState? = null) {
    // 文档选择器等需要按身份撤回提示的组件仍然持有自己的串行通道。
    val primary = single ?: SnackbarHostState()
    private val requests = mutableStateListOf<SnackbarHostState>()

    val active: List<SnackbarHostState>
        get() = buildList {
            if (primary.currentSnackbarData != null) add(primary)
            addAll(requests)
        }

    suspend fun showSnackbar(
        message: String,
        actionLabel: String? = null,
        withDismissAction: Boolean = false,
        duration: SnackbarDuration = SnackbarDuration.Short,
    ) = show(prioritize = actionLabel != null) { it.showSnackbar(message, actionLabel, withDismissAction, duration) }

    suspend fun showSnackbar(visuals: SnackbarVisuals) =
        show(prioritize = visuals is ShelfUndoVisuals) { it.showSnackbar(visuals) }

    private suspend inline fun show(
        prioritize: Boolean = false, block: (SnackbarHostState) -> SnackbarResult,
    ): SnackbarResult {
        // 独立页面可以仅提供一个普通的 SnackbarHost。
        if (single != null) return block(single)
        val host = SnackbarHostState()
        // 不挤走正在显示的卡片。批量下载时，撤销等操作优先于还在排队的庆祝。
        val before = if (prioritize) (MaxNoticeCards until requests.size).firstOrNull {
            requests[it].currentSnackbarData?.visuals is StickerSnackbarVisuals
        } else null
        requests.add(before ?: requests.size, host)
        return try { block(host) } finally { requests.remove(host) }
    }
}
