@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package cc.novelia.app.ui.components.book

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import kotlin.math.abs

/** 来源导航项也属于身份，避免推荐、搜索和排行榜之间误配同名或同一作品。 */
private data class BookPart(val origin: String, val key: String, val title: Boolean)
private data class Launch(val origin: String, val book: BookCard)
private class BookLaunches {
    var pending: Launch? = null
    val overlay = BookOverlay()
}
private data class BookPane(val visibility: AnimatedVisibilityScope, val origin: String, val detailKey: String?)

private class BookAnchor {
    var coordinates: LayoutCoordinates? = null
    val path by lazy(LazyThreadSafetyMode.NONE) { Path() }
    var crop by mutableStateOf<Rect?>(null)
    var transitionCrop: Rect? = null

    // Android 可能先把上一帧缓存的图层提到最上层，随后才回调 getClipPath。
    // 滚动时就将裁切写入图层本身，确保提起的第一帧也只有原来可见的部分。
    fun updateCrop(root: LayoutCoordinates?) {
        val item = coordinates?.takeIf { it.isAttached } ?: return
        if(root == null || !root.isAttached) return
        val visible = root.localBoundingBoxOf(item)
        val full = root.localBoundingBoxOf(item, clipBounds = false)
        crop = if(visible == full) null else visible.translate(-full.topLeft)
    }
}

/** 共享图层会绕过 LazyColumn 的裁切。用两端留在原布局里的占位坐标还原可见范围。 */
private class BookOverlay : SharedTransitionScope.OverlayClip {
    var host: LayoutCoordinates? = null
    val list = mutableMapOf<BookPart, BookAnchor>()
    val detail = mutableMapOf<BookPart, BookAnchor>()

    // 封面和书名可以同时滚出视口，但书目下方仍可点击。此时 Compose 返回 Rect.Zero，
    // 应从最近可见祖先的边缘展开，不能从屏幕原点展开。
    private fun LayoutCoordinates.visibleBounds(coordinates: LayoutCoordinates, full: Rect): Rect {
        val visible = localBoundingBoxOf(coordinates)
        if(!visible.isEmpty) return visible
        var parent = coordinates.parentLayoutCoordinates
        while(parent != null && parent.isAttached) {
            val window = localBoundingBoxOf(parent)
            if(!window.isEmpty) {
                val edge = full.center.y.coerceIn(window.top, window.bottom)
                return Rect(full.left, edge, full.right, edge)
            }
            parent = parent.parentLayoutCoordinates
        }
        return visible
    }

    override fun getClipPath(
        sharedContentState: SharedTransitionScope.SharedContentState, bounds: Rect,
        layoutDirection: LayoutDirection, density: Density,
    ): Path? {
        if(!sharedContentState.isMatchFound) return null
        val root = host?.takeIf { it.isAttached } ?: return null
        val part = sharedContentState.key as BookPart
        val source = list[part] ?: return null
        val a = source.coordinates?.takeIf { it.isAttached } ?: return null
        val target = detail[part] ?: return null
        val b = target.coordinates?.takeIf { it.isAttached } ?: return null
        val start = root.localBoundingBoxOf(a, clipBounds = false)
        val end = root.localBoundingBoxOf(b, clipBounds = false)
        val visibleStart = root.visibleBounds(a, start)
        val visibleEnd = root.visibleBounds(b, end)
        if(start == visibleStart && end == visibleEnd) {
            source.transitionCrop = null
            target.transitionCrop = null
            return null
        }

        // 上下边缘使用相同的缓动曲线，取位移更大的一边，直接跟随真实进度（包括中途返回）。
        val dy = end.top - start.top
        val db = end.bottom - start.bottom
        val fraction = when {
            abs(dy) > abs(db) -> (bounds.top - start.top) / dy
            abs(db) > .5f -> (bounds.bottom - start.bottom) / db
            else -> 0f
        }.coerceIn(0f, 1f)
        val top = lerp(visibleStart.top, visibleEnd.top, fraction)
        val bottom = lerp(visibleStart.bottom, visibleEnd.bottom, fraction)
        // 共享宿主和子图层的绘制顺序可能相反。宿主已经提交本帧时，子图层也须自行裁切。
        val crop = Rect(0f, top - bounds.top, bounds.width, bottom - bounds.top)
        source.transitionCrop = crop
        target.transitionCrop = crop
        return source.path.apply {
            reset()
            if(bottom > top) addRect(Rect(bounds.left, top, bounds.right, bottom))
        }
    }
}

internal val LocalBookTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
private val LocalLaunches = staticCompositionLocalOf<BookLaunches?> { null }
private val LocalPane = compositionLocalOf<BookPane?> { null }
internal val LocalBookPreview = compositionLocalOf<BookCard?> { null }

@Composable internal fun BookTransitionLayout(content: @Composable () -> Unit) {
    val reduced = appReducedMotion()
    val launches = remember { BookLaunches() }
    SharedTransitionLayout(Modifier.onPlaced { launches.overlay.host = it }) {
        CompositionLocalProvider(
            LocalBookTransitionScope provides if(reduced) null else this,
            LocalLaunches provides if(reduced) null else launches,
            content = content,
        )
    }
}

@Composable internal fun AnimatedVisibilityScope.BookListPane(origin: String, content: @Composable () -> Unit) {
    val pane = remember(this, origin) { BookPane(this, origin, null) }
    CompositionLocalProvider(LocalPane provides pane, content = content)
}

/** 摘要仅用于首次加载，不写入详情缓存。回到已打开的详情时只需恢复来源标识。 */
@Composable internal fun AnimatedVisibilityScope.BookDetailPane(key: String, content: @Composable () -> Unit) {
    val launches = LocalLaunches.current
    val launch = remember(key, launches) { launches?.pending?.takeIf { it.book.ref.key == key } }
    val origin = rememberSaveable(key) { launch?.origin.orEmpty() }.ifEmpty { null }
    SideEffect { if(launch != null && launches?.pending === launch) launches.pending = null }
    val pane = remember(this, origin, key) { origin?.let { BookPane(this, it, key) } }
    CompositionLocalProvider(LocalPane provides pane, LocalBookPreview provides launch?.book, content = content)
}

/** 预组合的邻页和切换布局时的旧列表不能注册第二个同名起点。 */
@Composable internal fun BookTransitionGroup(active: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPane provides LocalPane.current.takeIf { active }, content = content)
}

@Composable internal fun bookOpenAction(book: BookCard, onOpen: () -> Unit): () -> Unit {
    val pane = LocalPane.current ?: return onOpen
    val launches = LocalLaunches.current ?: return onOpen
    if(pane.detailKey != null || book.ref.isLocal) return onOpen
    return {
        launches.pending = Launch(pane.origin, book)
        onOpen()
    }
}

private val travel = BoundsTransform { _, _ -> tween(AppMotion.BookTravel, easing = FastOutSlowInEasing) }

@Composable internal fun Modifier.bookCoverTransition(book: BookCard, detail: Boolean = false): Modifier =
    bookBounds(book.ref.key, title = false, detail)

@Composable internal fun Modifier.bookTitleTransition(bookKey: String, detail: Boolean = false): Modifier =
    bookBounds(bookKey, title = true, detail)

@Composable private fun Modifier.bookBounds(key: String, title: Boolean, detail: Boolean): Modifier {
    val pane = LocalPane.current ?: return this
    val scope = LocalBookTransitionScope.current ?: return this
    val overlay = LocalLaunches.current?.overlay ?: return this
    // 文库分卷列表也复用 BookRow，不能把不同卷的封面当成同一作品的详情封面。
    if(pane.detailKey != key.takeIf { detail }) return this
    val part = BookPart(pane.origin, key, title)
    val anchor = remember(part, detail) { BookAnchor() }
    val state = scope.rememberSharedContentState(part)
    DisposableEffect(overlay, anchor) {
        val anchors = if(detail) overlay.detail else overlay.list
        anchors[part] = anchor
        onDispose { anchors.remove(part, anchor) }
    }
    return with(scope) {
        // 两端各自保留排版：网格有叠字/完整封面，详情为固定宽度的可展开标题。
        val placed = onPlaced { anchor.coordinates = it }
            .onGloballyPositioned { if(!state.isMatchFound) anchor.updateCrop(overlay.host) }
        placed.sharedBounds(
            sharedContentState = state,
            animatedVisibilityScope = pane.visibility,
            boundsTransform = travel,
            enter = fadeIn(tween(AppMotion.Quick, delayMillis = if(title) 100 else 60)),
            exit = fadeOut(tween(AppMotion.Quick, delayMillis = if(title) 100 else 140)),
            resizeMode = if(title) SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Fit, Alignment.TopStart)
                else SharedTransitionScope.ResizeMode.RemeasureToBounds,
            zIndexInOverlay = if(title) 1f else 0f,
            clipInOverlayDuringTransition = overlay,
        ).drawWithContent {
            val crop = if(state.isMatchFound) anchor.transitionCrop else anchor.crop
            if(crop == null) drawContent()
            else if(!crop.isEmpty) clipRect(top = crop.top, bottom = crop.bottom) { this@drawWithContent.drawContent() }
        }
    }
}
