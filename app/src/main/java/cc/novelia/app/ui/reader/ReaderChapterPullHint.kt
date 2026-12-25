package cc.novelia.app.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.appReducedMotion

/** 只移动横条，不改变章末高度、按钮位置和滚动边界。短章还要用上正文未占满的空间。 */
internal fun Modifier.chapterPullHintPosition(
    menu: Boolean, clearance: Dp, scroll: LazyListState, rows: RowPagingState?,
) = graphicsLayer {
    val spare = if (rows != null) {
        val layout = rows.layout
        if (layout == null || rows.endContentHeight == 0) 0f
        else layout.height - layout.totalHeight - rows.endContentHeight + rows.viewportTop
    } else {
        val info = scroll.layoutInfo
        val footer = info.visibleItemsInfo.lastOrNull()
        if (footer == null || footer.index != info.totalItemsCount - 1) 0f
        else (info.viewportEndOffset - footer.offset - footer.size).toFloat()
    }
    translationY = spare.coerceAtLeast(0f) + if (menu) 0f else (clearance - 24.dp).toPx()
}

/** 复用已有章末句子作为上拉提示，不额外增加提示面板。 */
@Composable internal fun ReaderChapterPullHint(
    progress: Float, active: Boolean, ready: Boolean, loading: Boolean, foreground: Color,
    modifier: Modifier = Modifier,
) {
    val eInk = LocalEInkMode.current
    val reducedMotion = appReducedMotion()
    val target = when { loading || ready -> 1f; eInk -> 0f; else -> progress.coerceIn(0f, 1f) }
    val returning = if (reducedMotion) null else animateFloatAsState(
        target, tween(if(active) 0 else AppMotion.Release), label = "chapter pull return",
    )
    val fraction = if (active || returning == null) target else returning.value
    // 同一次拖动在阈值附近来回移动，只在首次达到松手位置时轻弹。
    var played by remember(active) { mutableStateOf(false) }
    val pulse = if (active && ready && !loading && !reducedMotion) {
        val scale = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            if (!played) {
                played = true
                scale.animateTo(1f, tween(AppMotion.Press))
                scale.animateTo(0f, tween(AppMotion.Release))
            }
        }
        scale
    } else null
    val color = foreground.copy(alpha = if(eInk) 1f else .55f + .45f * fraction)
    val text = when {
        loading -> "正在加载下一章…"
        ready -> "松手加载下一章"
        progress > 0f -> "继续上拉加载下一章"
        else -> "上拉加载下一章"
    }
    BoxWithConstraints(modifier.fillMaxWidth().heightIn(min = 40.dp).testTag("reader-chapter-pull-hint")) {
        val textWidth = maxWidth * .8f
        Row(Modifier.fillMaxWidth().align(Alignment.Center).drawBehind {
            // 只用原有 40dp 提示区中的上方留白。大字号或换行时让位给文字，不改变分页。
            val room = (40.dp.toPx() - size.height) / 2
            if (!loading && !eInk && room >= 9.dp.toPx()) {
                val lift = if (reducedMotion) 0f else (room - 9.dp.toPx()) * fraction
                val tip = Offset(center.x, -7.dp.toPx() - lift)
                val side = Offset(4.dp.toPx(), 3.5.dp.toPx())
                drawLine(color, tip + side, tip, 1.5.dp.toPx(), StrokeCap.Round)
                drawLine(color, tip + Offset(-side.x, side.y), tip, 1.5.dp.toPx(), StrokeCap.Round)
            }
        }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Canvas(Modifier.weight(1f).height(10.dp)) {
                drawPullLine(color, fraction, pulse?.value ?: 0f, start = true)
            }
            Text(text, Modifier.widthIn(max = textWidth).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.labelMedium, color = color, textAlign = TextAlign.Center)
            Canvas(Modifier.weight(1f).height(10.dp)) {
                drawPullLine(color, fraction, pulse?.value ?: 0f, start = false)
            }
        }
    }
}

private fun DrawScope.drawPullLine(color: Color, fraction: Float, pulse: Float, start: Boolean) {
    val space = minOf(size.width, 60.dp.toPx())
    if (space <= 8.dp.toPx()) return
    val left = start == (layoutDirection == LayoutDirection.Ltr)
    val anchor = Offset(if (left) size.width else 0f, center.y)
    val length = (space - 4.dp.toPx()) * (.16f + .74f * fraction + .1f * pulse)
    val tip = anchor + Offset(if (left) -length else length, 0f)
    drawLine(color, anchor, tip, 1.dp.toPx(), StrokeCap.Round)
    drawCircle(color, (2.6f + 1.3f * pulse).dp.toPx() * fraction * fraction, tip)
}
