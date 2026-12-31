package cc.novelia.app.ui.shelf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import kotlin.math.PI
import kotlin.math.sin

/** 详情页可能完全替换书架。只在当前控制器内保留上次看到的书库键，不写入 Bundle。 */
internal class ShelfMotionHistory {
    var library: Set<String>? = null
}

internal data class ShelfKeyChange(
    val entering: Set<String>,
    val leaving: Set<String>,
    val added: Set<String>,
    val removed: Set<String>,
)

/** 筛选、分卷挂载和切换收藏夹都能改变可见集合。只有书库本身的差集才是增删。 */
internal fun shelfKeyChange(
    before: List<String>, after: List<String>, previousLibrary: Set<String>?, library: Set<String>?,
    confirmedRemovals: Set<String> = emptySet(),
): ShelfKeyChange {
    val old = before.toSet()
    val new = after.toSet()
    val leaving = old - new
    val added = if(previousLibrary != null && library != null)
        new.filterTo(mutableSetOf()) { it in library && it !in previousLibrary } else emptySet()
    val removed = leaving.filterTo(mutableSetOf()) {
        it in confirmedRemovals || (library != null && previousLibrary != null && it in previousLibrary && it !in library)
    }
    return ShelfKeyChange(new - old, leaving, added, removed)
}

internal fun shelfFolderDirection(from: String?, to: String?, ordered: List<String>): Int {
    if(from == to) return 0
    // 本地的“全部收藏夹”没有 ID，位于其余收藏夹之前。改名、重排不改变当前收藏夹。
    val a = if(from == null) -1 else ordered.indexOf(from).takeIf { it >= 0 } ?: return 0
    val b = if(to == null) -1 else ordered.indexOf(to).takeIf { it >= 0 } ?: return 0
    return b.compareTo(a)
}

private data class ShelfFrame<T>(val items: List<T>, val keys: List<String>, val folder: String?)
internal data class ShelfCell(val column: Int, val top: Int)

// 书库操作已经完成；退场中的条目不再接受点击、长按或无障碍操作。
private fun Modifier.departing() = clearAndSetSemantics {}.pointerInput(Unit) {
    awaitPointerEventScope {
        while(true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

/** 网格以整行作为懒列表条目。行首变化时，仍按每本书自己的键从旧行列移动。 */
private fun visibleCells(state: LazyListState, keys: List<String>, columns: Int): Map<String, ShelfCell> = buildMap {
    for(row in state.layoutInfo.visibleItemsInfo) {
        val start = row.index * columns
        if(keys.getOrNull(start) != row.key) continue
        for(column in 0 until columns) {
            val key = keys.getOrNull(start + column) ?: break
            put(key, ShelfCell(column, row.offset))
        }
    }
}

internal class ShelfBookMotion<T>(
    val items: List<T>,
    val keys: List<String>,
    val exiting: Boolean = false,
    private val change: ShelfKeyChange? = null,
    private val folderDirection: Int = 0,
    private val cells: Map<String, ShelfCell> = emptyMap(),
    private val state: LazyListState? = null,
    private val progress: State<Float>? = null,
    private val horizontalSign: Int = 1,
) {
    val switchingFolder get() = folderDirection != 0

    val viewport: Modifier
        get() = if(!switchingFolder || progress == null) Modifier else
            (if(exiting) Modifier.departing() else Modifier).graphicsLayer {
                val t = progress.value
                val distance = if(exiting) -t else 1f - t
                translationX = size.width * .23f * folderDirection * distance
                alpha = if(exiting) 1f - t else t
            }

    fun item(key: String, rowKey: String = key, column: Int = 0): Modifier {
        if(progress == null || change == null || folderDirection != 0) return Modifier
        if(exiting) {
            if(key !in change.leaving) return Modifier
            val removed = key in change.removed
            return Modifier.departing().graphicsLayer {
                val t = progress.value
                alpha = 1f - t
                if(removed) {
                    rotationZ = horizontalSign * 8f * t
                    translationX = horizontalSign * size.width * .52f * t
                    translationY = 14.dp.toPx() * t
                }
            }
        }
        val added = key in change.added
        if(added || key in change.entering) return Modifier.graphicsLayer {
            val t = progress.value
            alpha = (t * 1.45f).coerceAtMost(1f)
            if(added) {
                // 起点略小，越过终点一点后落回原尺寸。
                val scale = .84f + .16f * t + .085f * sin(PI * t).toFloat()
                scaleX = scale
                scaleY = scale
            }
        }
        val cell = cells[key] ?: return Modifier
        return Modifier.graphicsLayer {
            val row = state?.layoutInfo?.visibleItemsInfo?.firstOrNull { it.key == rowKey } ?: return@graphicsLayer
            if(state.isScrollInProgress) return@graphicsLayer
            val remaining = 1f - progress.value
            val stride = size.width + 12.dp.toPx()
            translationX = (cell.column - column) * stride * remaining * horizontalSign
            translationY = (cell.top - row.offset) * remaining
        }
    }
}

/** 一个分区共用一条时间线。先让消失的书退出，再提交新行列，避免为旧书重建可点击的副本。 */
@Composable
internal fun <T> rememberShelfBookMotion(
    items: List<T>, keys: List<String>, listState: LazyListState, grid: Boolean, columns: Int, active: Boolean,
    folderId: String? = null, folderOrder: List<String> = emptyList(), libraryKeys: Set<String>? = null,
    history: ShelfMotionHistory? = null, removedKeys: Set<String> = emptySet(),
): ShelfBookMotion<T> {
    val enabled = active && !appReducedMotion()
    val direction = if(LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val latest by rememberUpdatedState(ShelfFrame(items, keys, folderId))
    val memory = history ?: remember { ShelfMotionHistory() }
    var displayed by remember { mutableStateOf(latest) }
    var animation by remember { mutableStateOf<ShelfBookMotion<T>?>(null) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(keys, folderId, libraryKeys, enabled, listState, columns) {
        val before = displayed
        val previousLibrary = memory.library
        val folder = direction * shelfFolderDirection(before.folder, folderId, folderOrder)
        val changed = before.keys != keys
        val interruptedExit = animation?.exiting == true
        val newFirst = keys.firstOrNull()?.let { first ->
            previousLibrary != null && libraryKeys != null && first !in previousLibrary && first in libraryKeys
        } == true
        fun resetPositionIfNeeded() {
            if(folder != 0 || (newFirst && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0))
                listState.requestScrollToItem(0)
        }
        if(!enabled || (!changed && folder == 0 && (previousLibrary == null || previousLibrary == libraryKeys))) {
            resetPositionIfNeeded()
            if(enabled && interruptedExit) progress.animateTo(0f, tween(AppMotion.Exit))
            animation = null
            displayed = latest
            if(active) memory.library = libraryKeys
            return@LaunchedEffect
        }
        val change = shelfKeyChange(before.keys, keys, previousLibrary, libraryKeys, removedKeys)
        val exit = folder != 0 || change.leaving.isNotEmpty()
        // 连续切换时旧画面已经在退出，直接接入最新结果，避免旧收藏夹闪回再退场。
        if(exit && !interruptedExit && !listState.isScrollInProgress) {
            progress.snapTo(0f)
            animation = ShelfBookMotion(before.items, before.keys, true, change, folder, progress = progress.asState(),
                horizontalSign = direction)
            progress.animateTo(1f, tween(if(change.removed.isNotEmpty()) AppMotion.Release else AppMotion.Exit,
                easing = FastOutLinearInEasing))
        }
        val cells = if(grid && changed && folder == 0 && !listState.isScrollInProgress)
            visibleCells(listState, before.keys, columns) else emptyMap()
        progress.snapTo(0f)
        displayed = latest
        memory.library = libraryKeys
        resetPositionIfNeeded()
        if(folder != 0 || cells.isNotEmpty() || change.entering.isNotEmpty() || change.added.isNotEmpty()) {
            animation = ShelfBookMotion(latest.items, keys, false, change, folder, cells, listState, progress.asState(), direction)
            progress.animateTo(1f, tween(AppMotion.Panel, easing = LinearOutSlowInEasing))
        }
        animation = null
    }
    // 仅标题、阅读进度等元数据变化时直接更新，不触发条目动画。
    val samePage = displayed.keys == keys && displayed.folder == folderId
    SideEffect { if(samePage && displayed.items !== items) displayed = latest }
    val shown = if(!enabled || samePage) latest else displayed
    val resting = remember(shown) { ShelfBookMotion(shown.items, shown.keys) }
    // 网格坐标属于采样时的视口。用户一旦主动滚动，不能在松手后套用过期坐标。
    val moving = animation
    if(grid && moving != null && !moving.exiting && !moving.switchingFolder && listState.isScrollInProgress) {
        SideEffect { if(animation === moving) animation = null }
        return resting
    }
    return if(enabled) animation ?: resting else resting
}
