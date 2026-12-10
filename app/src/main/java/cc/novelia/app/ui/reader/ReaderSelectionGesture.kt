package cc.novelia.app.ui.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.annotationSource
import kotlinx.coroutines.delay

internal val SelectionHandleRadius = 5.dp
internal const val HANDLE_HIT_SCALE = 4f

internal data class SelectionFragment(val bounds: Rect, val handles: List<Rect>)
internal data class SelectionHandle(val anchor: Offset, val tip: Offset)

internal fun handleTip(p: Offset, start: Boolean, radius: Float, width: Float, height: Float) =
    Offset((p.x + if (start) -radius else radius).coerceIn(0f, width), (p.y - radius).coerceIn(0f, height))

internal class SelectionNode(val paragraph: ReadingParagraph, val starts: Map<Int, Int>, val layout: () -> MarkLayout?) {
    var coordinates: LayoutCoordinates? = null
    var fragment by mutableStateOf<SelectionFragment?>(null)

    fun handle(edge: BodySelection, start: Boolean, radius: Float): SelectionHandle? {
        if (paragraph.index != edge.paragraph.index) return null
        val base = starts[edge.part] ?: return null
        val bounds = bounds() ?: return null
        val c = coordinates ?: return null
        val anchor = layout()?.handle(base + if (start) edge.start else edge.end, start) ?: return null
        val tip = c.localToWindow(handleTip(anchor, start, radius, c.size.width.toFloat(), c.size.height.toFloat()))
        return if (bounds.inflate(radius).contains(tip)) SelectionHandle(c.localToWindow(anchor), tip) else null
    }

    fun bounds() = coordinates?.takeIf { it.isAttached }?.boundsInWindow()?.takeUnless { it.isEmpty }
}

internal class SelectionDrag(val template: BodySelection, val fixed: SelectionEnd, val adjustment: Offset, val start: Boolean)
internal class SelectionGeometry {
    val nodes = mutableStateListOf<SelectionNode>()
    var viewport: LayoutCoordinates? = null
    var textViewport: LayoutCoordinates? = null
    var drag by mutableStateOf<SelectionDrag?>(null)
    var finger by mutableStateOf(Offset.Zero)
    var limit: String? = null

    fun visible(p: BodySelection): Boolean = nodes.any { node ->
        val bounds = node.bounds()
        val base = node.starts[p.part]
        val offset = (base ?: 0) + p.focusOffset
        val layout = node.layout()
        node.paragraph.index == p.paragraph.index && base != null && bounds != null && layout?.handle(offset, true) != null &&
            bounds.contains(node.coordinates!!.localToWindow(layout.path(offset, offset + 1).getBounds().center))
    }

    fun grab(span: BodySpan, point: Offset, radius: Float): SelectionDrag? {
        var nearest = HANDLE_HIT_SCALE * radius
        var found: SelectionDrag? = null
        for (start in listOf(true, false)) {
            val edge = if (start) span.first else span.last
            for (node in nodes) {
                val handle = node.handle(edge, start, radius) ?: continue
                val distance = (point - handle.tip).getDistance()
                if (distance < nearest) {
                    nearest = distance
                    found = SelectionDrag(edge, span.end(!start), handle.anchor - point - Offset(0f, 1f), start)
                }
            }
        }
        return found
    }

    fun target(gesture: SelectionDrag): SelectionEnd? {
        val point = finger + gesture.adjustment
        val selected = gesture.template
        val source = annotationSource(selected.paragraph.parts[selected.part])
        val occurrence = selected.paragraph.parts.take(selected.part).count { annotationSource(it) == source }
        var nearest = Float.POSITIVE_INFINITY
        var found: SelectionEnd? = null
        for (node in nodes) {
            val bounds = node.bounds() ?: continue
            val slot = node.paragraph.parts.indices.filter { annotationSource(node.paragraph.parts[it]) == source }.getOrNull(occurrence) ?: continue
            val base = node.starts[slot] ?: continue
            val c = node.coordinates ?: continue
            val g = node.layout() ?: continue
            val x = point.x.coerceIn(bounds.left, bounds.right - .01f)
            val y = point.y.coerceIn(bounds.top, bounds.bottom - .01f)
            val local = c.windowToLocal(Offset(x, y))
            val text = node.paragraph.parts[slot].text
            var offset = (g.offset(local) - base).coerceIn(0, text.length)
            if (offset in 1 until text.length && text[offset].isLowSurrogate() && text[offset - 1].isHighSurrogate())
                offset += if (gesture.start) -1 else 1
            // 双页间隙优先选同一栏内的正文。
            val distance = (x - point.x) * (x - point.x) * 4f + (y - point.y) * (y - point.y)
            if (distance < nearest) { nearest = distance; found = SelectionEnd(node.paragraph.index, offset) }
        }
        return found
    }
}

@Composable internal fun Modifier.selectionHandles(geometry: SelectionGeometry, span: BodySpan?, document: SelectionDocument,
    paged: Boolean, horizontal: Boolean, axis: Int, onMove: (BodySpan) -> Unit, onLimit: (String) -> Unit,
    onDismiss: () -> Unit, onStep: suspend (Int) -> Unit): Modifier {
    val current by rememberUpdatedState(span)
    val change by rememberUpdatedState(onMove)
    val step by rememberUpdatedState(onStep)
    val reportLimit by rememberUpdatedState(onLimit)
    val dismiss by rememberUpdatedState(onDismiss)
    fun update(gesture: SelectionDrag) {
        val end = geometry.target(gesture) ?: return
        geometry.limit = null
        document.between(gesture.template, gesture.fixed, end) { geometry.limit = it }?.let(change)
    }
    val gesture = geometry.drag
    if (gesture != null) {
        val band = with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.toPx() }
        val bounds = (geometry.textViewport ?: geometry.viewport)?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero
        val finger = geometry.finger
        val dir = when {
            paged && horizontal && finger.x < bounds.left + band -> -axis
            paged && horizontal && finger.x > bounds.right - band -> axis
            (!paged || !horizontal) && finger.y < bounds.top + band -> -1
            (!paged || !horizontal) && finger.y > bounds.bottom - band -> 1
            else -> 0
        }
        LaunchedEffect(gesture, dir) {
            if (dir != 0) while (true) {
                delay(if (paged) 500L else 45L)
                val selected = current ?: break
                val edge = if (dir > 0) selected.last else selected.first
                val exhausted = if (dir > 0) edge.end == edge.text.length else edge.start == 0
                if (exhausted && document.next(selected, dir) == null && geometry.visible(edge)) break
                step(dir)
                withFrameNanos { }
                update(gesture)
            }
        }
    }
    return onGloballyPositioned { geometry.viewport = it }.pointerInput(geometry, document) {
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            val selected = current ?: return@awaitEachGesture
            val coords = geometry.viewport?.takeIf { it.isAttached } ?: return@awaitEachGesture
            val point = coords.localToWindow(down.position)
            val held = geometry.grab(selected, point, SelectionHandleRadius.toPx())
            if (held == null) {
                // 短按在子控件分派点击前结束选文，长按、滑动和多指操作仍走原手势。
                while (true) {
                    val pointer = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: return@awaitEachGesture
                    if (pointer.isConsumed || (pointer.position - down.position).getDistance() > viewConfiguration.touchSlop ||
                        pointer.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) return@awaitEachGesture
                    if (!pointer.pressed) {
                        pointer.consume()
                        dismiss()
                        return@awaitEachGesture
                    }
                }
            }
            down.consume()
            geometry.finger = point
            geometry.limit = null
            geometry.drag = held
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                    pointer.consume()
                    if (event.changes.size != 1 || !coords.isAttached) break
                    if (pointer.position != pointer.previousPosition) {
                        geometry.finger = coords.localToWindow(pointer.position)
                        update(held)
                    }
                    if (!pointer.pressed) { geometry.limit?.let(reportLimit); break }
                }
            } finally { geometry.drag = null }
        }
    }
}
