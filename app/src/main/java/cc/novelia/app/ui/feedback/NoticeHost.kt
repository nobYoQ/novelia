package cc.novelia.app.ui.feedback

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarData
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.appReducedMotion
import kotlin.math.roundToInt
import kotlin.math.sin

private const val PopMillis = 300
private const val DropMillis = 340

@Composable internal fun NoticeHost(
    state: NoticeStack,
    readerSettings: ReaderSettings? = null,
    modifier: Modifier = Modifier,
    bottomBarHeight: Dp = 0.dp,
) {
    val active = state.active
    if (active.isEmpty()) return
    val safeArea = modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
    if (readerSettings != null) {
        // 进入正文后不再补播书架等页面的庆祝，保留撤销、编辑等仍可操作的提示。
        val celebrations = active.mapNotNull { it.currentSnackbarData }.filter { it.visuals is StickerSnackbarVisuals }
        LaunchedEffect(celebrations) { celebrations.forEach { it.dismiss() } }
        val next = active.firstOrNull { it.currentSnackbarData?.visuals !is StickerSnackbarVisuals } ?: return
        Box(safeArea, contentAlignment = Alignment.BottomCenter) {
            ReaderSnackbarHost(next, readerSettings)
        }
        return
    }
    val reduced = appReducedMotion()
    // 以请求为单位保留动画和计时。前一张退出时，后面的卡片只改变位置，不重播入场。
    val previous = remember(state) { mutableMapOf<SnackbarData, NoticeCard>() }
    val messages = active.take(MaxNoticeCards).mapNotNull { it.currentSnackbarData }
    val cards = messages.map { data -> previous[data] ?: NoticeCard(data, reduced) }
    SideEffect {
        previous.clear()
        messages.forEachIndexed { index, data -> previous[data] = cards[index] }
    }
    // 工具栏留在卡片上方。按实际高度安排多行文字和换行的操作按钮，排队时不计时。
    SubcomposeLayout(safeArea.padding(top = 64.dp)) { constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        // 撤销条避开底栏，和顶部消息共享可用高度。普通通知继续使用原来的位置。
        val bottomInset = if(cards.any { it.undo }) bottomBarHeight.roundToPx().coerceIn(0, height) else 0
        val loose = constraints.copy(minWidth = 0, minHeight = 0, maxHeight = height - bottomInset)
        val visible = mutableListOf<Pair<NoticeCard, Placeable>>()
        var remaining = loose.maxHeight
        for (card in cards) {
            if (remaining <= 0) break
            val item = subcompose(card) { card.Content(reduced) }.single().measure(loose)
            if (item.height > remaining) break
            subcompose(card.effectsKey) { card.Effects(reduced) }
            visible.add(card to item)
            remaining -= item.height
        }
        layout(width, height) {
            var top = 0
            var bottom = height - bottomInset
            for ((card, item) in visible) {
                val occupied = (item.height * card.occupiedFraction).roundToInt()
                val z = if (card.closing) 1f else 0f
                if (card.undo) {
                    item.place((width - item.width) / 2, bottom - item.height, zIndex = z)
                    bottom -= occupied
                } else {
                    item.place(width - item.width, top, zIndex = z)
                    top += occupied
                }
            }
        }
    }
}

private enum class Exit { Close, Timeout, Action }

private class NoticeCard(private val data: SnackbarData, reduced: Boolean) {
    val effectsKey = Any()
    val undo = data.visuals is ShelfUndoVisuals
    private val celebrate = data.visuals is StickerSnackbarVisuals
    private val enter = Animatable(if (reduced) 1f else 0f)
    private val exit = Animatable(0f)
    private var reason by mutableStateOf<Exit?>(null)
    private var completed = false
    val closing get() = reason != null
    val occupiedFraction get() = 1f - FastOutSlowInEasing.transform(exit.value)

    private fun close(cause: Exit) {
        if (!closing) reason = cause
    }

    // 切到阅读页或窗口缩小时也要兑现已经点过的操作，避免再次出现已关闭的卡片。
    private fun finish() {
        val cause = reason ?: return
        if (completed) return
        completed = true
        if (cause == Exit.Action) data.performAction() else data.dismiss()
    }

    @Composable fun Effects(reduced: Boolean) {
        SnackbarTimeout(data, hasCloseButton = true) { close(Exit.Timeout) }
        LaunchedEffect(reduced) {
            if (reduced) enter.snapTo(1f)
            else enter.animateTo(1f, tween(if (celebrate || undo) PopMillis else AppMotion.Quick, easing = LinearEasing))
        }
        DisposableEffect(Unit) { onDispose { finish() } }
        LaunchedEffect(reason, reduced) {
            if (!closing) return@LaunchedEffect
            if (!reduced) {
                val duration = when {
                    reason != Exit.Close -> AppMotion.Quick
                    celebrate -> DropMillis
                    else -> AppMotion.Standard
                }
                exit.animateTo(1f, tween(duration, easing = LinearEasing))
            }
            finish()
        }
    }

    @Composable fun Content(reduced: Boolean) {
        val semantics = if (closing) Modifier.clearAndSetSemantics { } else Modifier.semantics {
            liveRegion = LiveRegionMode.Polite
            dismiss { close(Exit.Close); true }
        }
        Box(semantics.graphicsLayer {
            if (reduced) return@graphicsLayer
            val p = enter.value
            val leaving = exit.value
            if (undo) {
                val rise = LinearOutSlowInEasing.transform(p)
                val bounce = sin(p * Math.PI).toFloat()
                transformOrigin = TransformOrigin(.5f, 1f)
                translationY = 24.dp.toPx() * (1f - rise) - 4.dp.toPx() * bounce + 12.dp.toPx() * leaving
                scaleX = 1f - .045f * (1f - rise) + .012f * bounce
                scaleY = scaleX
                alpha = (p * 2f).coerceAtMost(1f) * (1f - leaving)
                return@graphicsLayer
            }
            val drop = reason == Exit.Close
            val arc = if (drop) ((leaving - .15f) / .85f).coerceAtLeast(0f) else 0f
            val lift = if (drop) sin((leaving / .3f).coerceAtMost(1f) * Math.PI).toFloat() else 0f
            val slide = if (celebrate) 1f - LinearOutSlowInEasing.transform((p / .72f).coerceAtMost(1f)) else 0f
            val bounce = if (celebrate) sin(p * Math.PI).toFloat() else 0f
            transformOrigin = TransformOrigin(.8f, .48f)
            translationX = if (celebrate) size.width * slide - 7.dp.toPx() * bounce else 14.dp.toPx() * (1f - p)
            translationY = -14.dp.toPx() * slide - 3.dp.toPx() * lift +
                (if (celebrate) 155.dp else 72.dp).toPx() * arc * arc
            rotationZ = (if (celebrate) 10f else 5f) * arc
            scaleX = 1f - .05f * slide + .012f * bounce - .015f * lift
            scaleY = scaleX
            val fade = if (drop) ((arc - .55f) / .45f).coerceIn(0f, 1f) else leaving
            alpha = (p * 2f).coerceAtMost(1f) * (1f - fade)
        }.verticalScroll(rememberScrollState())) {
            StickerSnackbar(data, stacked = true,
                onAction = { close(Exit.Action) }, onDismiss = { close(Exit.Close) })
        }
    }
}
