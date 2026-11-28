@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.reader

import cc.novelia.app.ui.components.base.AppTextButton
import androidx.compose.material3.ButtonDefaults
import cc.novelia.app.ui.components.base.AppSlider
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import cc.novelia.app.reader.ChapterSeekIndex
import cc.novelia.app.reader.ParagraphScrollLayout
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.chapterSeekPage
import cc.novelia.app.reader.safeFraction
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.data.model.SquareCornerTarget
import cc.novelia.app.ui.theme.useSquareCorners
import androidx.compose.ui.geometry.Size
import cc.novelia.app.ui.theme.appReducedMotion
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 普通屏幕拖动时实时定位，墨水屏只更新预览并在松手后提交，减少整页刷新。
 * pageCount 非空时按静态页表离散选择，否则使用字符加权进度；取消手势丢弃草稿。
 */
@Composable internal fun ReaderSeekBar(
    progress: Float, pageCount: Int?, enabled: Boolean, foreground: Color,
    onSeek: (Float) -> Unit, modifier: Modifier = Modifier, onUndoSeek: (() -> Unit)? = null,
    originFraction: Float? = null, trackBackground: Color = MaterialTheme.colorScheme.surface,
) {
    val eInk = LocalEInkMode.current
    var draft by remember { mutableStateOf<Float?>(null) }
    val interaction = remember { MutableInteractionSource() }
    val current = draft ?: progress.safeFraction()
    // 电子纸拖动时尚未提交跳转，取消手势即可同时丢弃这个临时标记。
    val origin = originFraction ?: progress.safeFraction().takeIf { eInk && draft != null }
    val latestSeek by rememberUpdatedState(onSeek)
    // 系统取消手势时，不能让墨水屏预览状态残留在进度控件上。
    LaunchedEffect(interaction) {
        interaction.interactions.collect { if(it is DragInteraction.Cancel) draft = null }
    }
    LaunchedEffect(enabled) { if(!enabled) draft = null }
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = ReaderMenuLayout.controlSize), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if(eInk && draft != null) "松手跳转" else "本章进度", style = MaterialTheme.typography.labelSmall, color = foreground)
            if(onUndoSeek != null && draft == null) {
                AppTextButton(onClick = onUndoSeek, enabled = enabled,
                    colors = ButtonDefaults.textButtonColors(contentColor = foreground),
                    modifier = Modifier.testTag("reader-undo-seek")) { Text("回到拖动前") }
            }
            Text(if(pageCount != null) "${chapterSeekPage(current, pageCount) + 1} / ${pageCount.coerceAtLeast(1)} 页"
                else "${(current * 100).roundToInt()}%", Modifier.testTag("reader-seek-preview"), style = MaterialTheme.typography.labelSmall, color = foreground)
        }
        ReaderSeekSlider(value = current, foreground = foreground, onValueChange = { next ->
            draft = next.safeFraction()
            if(!eInk) latestSeek(next.safeFraction())
        }, onValueChangeFinished = {
            draft?.let { latestSeek(it) }
            draft = null
        }, enabled = enabled, interactionSource = interaction,
            originFraction = origin, trackBackground = trackBackground,
            steps = pageCount?.let { (it - 2).coerceAtLeast(0) } ?: 0,
            modifier = Modifier.fillMaxWidth().heightIn(min = ReaderMenuLayout.controlSize).testTag("reader-seek-bar")
                .onPreviewKeyEvent { event ->
                    val direction = when(event.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
                    if(enabled && pageCount != null && pageCount > 1 && direction != 0) {
                        if(event.type == KeyEventType.KeyDown) latestSeek(
                            (chapterSeekPage(current, pageCount) + direction).coerceIn(0, pageCount - 1).toFloat() / (pageCount - 1))
                        true
                    } else false
                }
                .semantics { contentDescription = "本章阅读进度" })
    }
}

@Composable internal fun ReaderSeekSlider(
    value: Float, onValueChange: (Float) -> Unit, onValueChangeFinished: () -> Unit,
    foreground: Color, enabled: Boolean, modifier: Modifier, steps: Int = 0,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    originFraction: Float? = null, trackBackground: Color = MaterialTheme.colorScheme.surface,
) {
    val square = useSquareCorners(SquareCornerTarget.Navigation)
    val eInk = LocalEInkMode.current
    val reduced = appReducedMotion()
    var lastOrigin by remember { mutableStateOf<Float?>(null) }
    SideEffect { if (originFraction != null) lastOrigin = originFraction }
    val markerTarget = if (originFraction == null) 0f else 1f
    val marker = if (reduced) null else animateFloatAsState(markerTarget, tween(160), label = "seek origin")
    val dragging by interactionSource.collectIsDraggedAsState()
    val radius by animateDpAsState(if(dragging && !reduced) 9.dp else 6.dp,
        tween(if(reduced) 0 else AppMotion.Press), label = "reading seek thumb")
    val active = foreground.copy(alpha = if(enabled) 1f else .38f)
    AppSlider(value, onValueChange, modifier, enabled = enabled, onValueChangeFinished = onValueChangeFinished,
        steps = steps, valueRange = valueRange, interactionSource = interactionSource,
        thumb = {
            Canvas(Modifier.size(width = 24.dp, height = ReaderMenuLayout.controlSize)) {
                val r = radius.toPx()
                if(square) drawRect(active, center - Offset(r, r), Size(r * 2, r * 2))
                else drawCircle(active, r)
            }
        }, track = { state ->
            Canvas(Modifier.fillMaxWidth().height(20.dp)) {
                val start = if(layoutDirection == LayoutDirection.Rtl) size.width else 0f
                val end = size.width - start
                val fraction = (state.value - valueRange.start) / (valueRange.endInclusive - valueRange.start)
                val from = Offset(start, center.y)
                val cap = if(square) StrokeCap.Butt else StrokeCap.Round
                val rail = 4.dp.toPx()
                drawLine(foreground.copy(alpha = if(eInk) .5f else .2f), from, Offset(end, center.y), rail, cap)
                drawLine(active, from, Offset(start + (end - start) * fraction, center.y), rail, cap)
                val visibility = marker?.value ?: markerTarget
                val mark = originFraction ?: lastOrigin
                if (visibility > 0f && mark != null) {
                    val point = Offset(start + (end - start) * mark, center.y)
                    val r = if (originFraction != null) (3f + 2f * visibility).dp.toPx() else (6f + 3f * visibility).dp.toPx()
                    if (originFraction != null) drawCircle(trackBackground, r, point, alpha = visibility)
                    drawCircle(foreground, r, point, alpha = visibility, style = Stroke(1.5.dp.toPx()))
                }
            }
        })
}

/** 先解析精确文字行，再用至多半个视口的动画接近目标，远距离定位也如此。 */
internal suspend fun LazyListState.seekChapter(
    progress: Float, index: ChapterSeekIndex, paragraphs: List<ReadingParagraph>,
    layouts: Map<Int, ParagraphScrollLayout>, animate: Boolean,
    chapterStart: Int = 0, lastItem: Int = layoutInfo.totalItemsCount - 1,
) {
    if(layoutInfo.totalItemsCount == 0) return
    val fraction = progress.safeFraction()
    val previousItem = firstVisibleItemIndex
    val previousOffset = firstVisibleItemScrollOffset
    val anchor = index.anchorAt(fraction)
    val item = when { fraction <= 0f -> chapterStart; fraction >= 1f -> lastItem; else -> chapterStart + anchor.paragraph + 1 }
    var offset = 0
    if(fraction > 0f && fraction < 1f) {
        val paragraph = paragraphs.getOrNull(anchor.paragraph)
        if(paragraph != null && paragraph.imageUrl == null && paragraph.localImageId == null) {
            if(layouts[paragraph.index] == null) scrollToItem(item)
            val layout = snapshotFlow { layouts[paragraph.index] }.first { it != null && it.parts.size == paragraph.parts.size }!!
            offset = layout.scrollOffsetAt(anchor.textOffset)
        }
    }
    if(!animate) { scrollToItem(item, offset); return }
    val visible = layoutInfo.visibleItemsInfo.firstOrNull { it.index == item }
    val distance = visible?.let { (it.offset + offset).toFloat() }
    val limit = layoutInfo.viewportSize.height * .5f
    if(distance != null && abs(distance) <= limit) animateScrollBy(distance, tween(AppMotion.Page))
    else {
        val direction = if(item < previousItem || (item == previousItem && offset < previousOffset)) -1f else 1f
        scrollToItem(item, offset)
        // 仅滚动实际可用的接近距离，确保两端仍精确对应 0% 和 100%。
        var approach = 0f
        scroll { approach = scrollBy(-direction * limit.coerceAtMost(160f)) }
        animateScrollBy(-approach, tween(AppMotion.Page))
    }
}
