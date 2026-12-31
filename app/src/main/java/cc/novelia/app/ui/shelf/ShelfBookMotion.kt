package cc.novelia.app.ui.shelf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.sin

private const val SortTravelMillis = 520
private val SortEasing = CubicBezierEasing(.4f, 0f, .4f, 1f)

/** 排序偏好立即保存。菜单关闭动画期间仍在屏幕上，等其内容实际离开后再让书换位。 */
internal class ShelfSortPopup {
    private var visible by mutableStateOf(false)

    @Composable fun TrackVisibility() {
        DisposableEffect(this) {
            visible = true
            onDispose { visible = false }
        }
    }

    suspend fun awaitClosed() {
        if(visible) snapshotFlow { visible }.first { !it }
    }
}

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

private data class ShelfFrame<T>(val items: List<T>, val keys: List<String>, val folder: String?, val sort: String?)
internal data class ShelfCell(val column: Int, val top: Int)

/** 只有同一云端查询切换排序才复用坐标。等待网络时不保留书籍、控件或旧的点击处理程序。 */
internal class CloudSortViewport {
    val popup = ShelfSortPopup()
    var order: String? = null
    var cells: Map<String, ShelfCell> = emptyMap()
    var above: Set<String> = emptySet()
}

private fun keysAbove(state: LazyListState, keys: List<String>, columns: Int): Set<String> =
    keys.subList(0, minOf(state.firstVisibleItemIndex * columns, keys.size)).toHashSet()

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
    private val aboveBeforeSort: Set<String>? = null,
    private val grid: Boolean = false,
) {
    val switchingFolder get() = folderDirection != 0
    val sorting get() = aboveBeforeSort != null

    // 书名和进度所在的列表行本身透明。换位时只清除下层行的内容，保留页面底色和壁纸。
    private val separateRows = sorting && !grid
    val viewport: Modifier
        get() = when {
            separateRows -> Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            !switchingFolder || progress == null -> Modifier
            else -> (if(exiting) Modifier.departing() else Modifier).graphicsLayer {
                val t = progress.value
                val distance = if(exiting) -t else 1f - t
                translationX = size.width * .23f * folderDirection * distance
                alpha = if(exiting) 1f - t else t
            }
        }

    fun item(key: String, rowKey: String = key, column: Int = 0): Modifier {
        val motion = transform(key, rowKey, column)
        return if(separateRows) motion.drawBehind { drawRect(Color.Black, blendMode = BlendMode.Clear) } else motion
    }

    private fun transform(key: String, rowKey: String, column: Int): Modifier {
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
        val cell = cells[key]
        if(cell == null) {
            // 新首屏可能完全来自视口外。按原方向移动一个书位，避免只在终点附近轻微抖动。
            if(aboveBeforeSort == null || cells.isEmpty()) return Modifier
            val sign = if(key in aboveBeforeSort) -1f else 1f
            return Modifier.graphicsLayer {
                if(state?.isScrollInProgress != true)
                    translationY = sign * size.height * (1f - progress.value)
            }
        }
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
    sort: String? = null, cloudViewport: CloudSortViewport? = null, sortPopup: ShelfSortPopup? = cloudViewport?.popup,
): ShelfBookMotion<T> {
    val enabled = active && !appReducedMotion()
    val direction = if(LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val latest by rememberUpdatedState(ShelfFrame(items, keys, folderId, sort))
    val memory = history ?: remember { ShelfMotionHistory() }
    var displayed by remember { mutableStateOf(latest) }
    var animation by remember { mutableStateOf<ShelfBookMotion<T>?>(null) }
    val progress = remember { Animatable(1f) }
    val stride = if(grid) columns else 1
    if(cloudViewport != null) {
        // 排序属于云端请求键。即使中间先显示了加载页，也能在结果到达时对齐两次可见的同一本书。
        DisposableEffect(cloudViewport, sort, listState, stride, enabled) {
            onDispose {
                cloudViewport.order = sort
                cloudViewport.cells = if(enabled && !listState.isScrollInProgress)
                    visibleCells(listState, displayed.keys, stride) else emptyMap()
                cloudViewport.above = if(cloudViewport.cells.isEmpty()) emptySet()
                    else keysAbove(listState, displayed.keys, stride)
            }
        }
    }
    LaunchedEffect(keys, folderId, libraryKeys, enabled, listState, columns, sort) {
        val before = displayed
        val previousLibrary = memory.library
        val folder = direction * shelfFolderDirection(before.folder, folderId, folderOrder)
        val changed = before.keys != keys
        val cloudCells = cloudViewport?.takeIf { it.order != sort }?.cells.orEmpty()
        val cloudAbove = cloudViewport?.above.orEmpty()
        cloudViewport?.cells = emptyMap()
        cloudViewport?.above = emptySet()
        val resort = folder == 0 && (before.sort != sort || cloudCells.isNotEmpty())
        val interruptedExit = animation?.exiting == true
        val newFirst = keys.firstOrNull()?.let { first ->
            previousLibrary != null && libraryKeys != null && first !in previousLibrary && first in libraryKeys
        } == true
        fun resetPositionIfNeeded() {
            if(folder != 0 || (newFirst && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0))
                listState.requestScrollToItem(0)
        }
        if(!enabled || (!changed && cloudCells.isEmpty() && folder == 0 && (previousLibrary == null || previousLibrary == libraryKeys))) {
            resetPositionIfNeeded()
            if(enabled && interruptedExit) progress.animateTo(0f, tween(AppMotion.Exit))
            animation = null
            displayed = latest
            if(active) memory.library = libraryKeys
            return@LaunchedEffect
        }
        if(resort && cloudCells.isEmpty()) sortPopup?.awaitClosed()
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
        val cells = when {
            folder != 0 || listState.isScrollInProgress -> emptyMap()
            cloudCells.isNotEmpty() -> cloudCells
            changed && (grid || resort) -> visibleCells(listState, before.keys, stride)
            else -> emptyMap()
        }
        val above = when {
            !resort || cells.isEmpty() -> null
            cloudCells.isNotEmpty() -> cloudAbove
            else -> keysAbove(listState, before.keys, stride)
        }
        progress.snapTo(0f)
        displayed = latest
        memory.library = libraryKeys
        resetPositionIfNeeded()
        if(folder != 0 || cells.isNotEmpty() || change.entering.isNotEmpty() || change.added.isNotEmpty()) {
            animation = ShelfBookMotion(latest.items, keys, false, change, folder, cells, listState, progress.asState(),
                direction, aboveBeforeSort = above, grid = grid)
            if(above != null) {
                // 云端缓存命中时新列表已经挂载，先应用旧坐标，再等弹窗关闭。
                if(cloudCells.isNotEmpty()) sortPopup?.awaitClosed()
                // 留给 LazyColumn 一帧在旧坐标摆好新行列，不把重测和封面绘制计入换位时长。
                withFrameNanos { }
                progress.animateTo(1f, tween(SortTravelMillis, easing = SortEasing))
            } else {
                progress.animateTo(1f, tween(AppMotion.Panel, easing = LinearOutSlowInEasing))
            }
        }
        animation = null
    }
    // 仅标题、阅读进度等元数据变化时直接更新，不触发条目动画。
    val samePage = displayed.keys == keys && displayed.folder == folderId && displayed.sort == sort
    SideEffect { if(samePage && displayed.items !== items) displayed = latest }
    val shown = if(!enabled || samePage) latest else displayed
    // 与新行列在同一帧提交，不让 LazyColumn 跟随原首项跳到列表中间。云端各请求有独立的位置缓存。
    var renderedSort by remember { mutableStateOf(shown.sort) }
    SideEffect {
        if(renderedSort != shown.sort) {
            renderedSort = shown.sort
            if(cloudViewport == null) listState.requestScrollToItem(0)
        }
    }
    val resting = remember(shown) { ShelfBookMotion(shown.items, shown.keys) }
    // 换位坐标属于采样时的视口。用户一旦主动滚动，不能在松手后套用过期坐标。
    val moving = animation
    if(moving != null && (grid || moving.sorting) && !moving.exiting && !moving.switchingFolder && listState.isScrollInProgress) {
        SideEffect { if(animation === moving) animation = null }
        return resting
    }
    return if(enabled) animation ?: resting else resting
}
