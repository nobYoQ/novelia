package cc.novelia.app.ui.reader

import android.graphics.Matrix
import android.text.StaticLayout
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import cc.novelia.app.reader.InlineReference
import androidx.compose.ui.text.TextLayoutResult
import cc.novelia.app.data.model.NoteColor
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.reader.ReadingTextMatch
import java.text.BreakIterator

internal data class ReaderAnnotation(val match: ReadingTextMatch, val color: NoteColor)
internal data class BodySelection(val paragraph: ReadingParagraph, val part: Int, val start: Int, val end: Int, val focusOffset: Int = start) {
    val text get() = paragraph.parts[part].text
    val quote get() = text.substring(start, end)
}

internal data class BodyMarking(val selection: BodySpan?, val geometry: SelectionGeometry, val ink: Color, val onBegin: (BodySelection, Int) -> Unit,
    val onDismiss: () -> Unit)
internal val LocalBodyMarking = compositionLocalOf<BodyMarking?> { null }

internal fun selectReaderWord(paragraph: ReadingParagraph, part: Int, offset: Int): BodySelection? {
    val text = paragraph.parts[part].text
    if (text.isEmpty()) return null
    val at = offset.coerceIn(0, text.lastIndex)
    val words = BreakIterator.getWordInstance(java.util.Locale.forLanguageTag(
        if (text.any { it in 'ぁ'..'ヿ' }) "ja" else "zh"))
    words.setText(text)
    val start = words.preceding(at + 1).coerceAtLeast(0)
    val end = words.following(at).takeIf { it > start } ?: text.length
    return BodySelection(paragraph, part, start, end)
}

/** 输入和绘制均使用当前可见文本切片的坐标，分页缩放、缩进与译文标签只转换一次。 */
internal class MarkLayout(val offset: (Offset) -> Int, val handle: (Int, Boolean) -> Offset?,
    val path: (Int, Int) -> androidx.compose.ui.graphics.Path)

internal fun TextLayoutResult.markLayout() = MarkLayout(::getOffsetForPosition, { offset, start ->
    val line = getLineForOffset(if (start) offset else (offset - 1).coerceAtLeast(0))
    val box = getBoundingBox(if (start) offset else offset - 1)
    val rtl = getBidiRunDirection(if (start) offset else offset - 1) == androidx.compose.ui.text.style.ResolvedTextDirection.Rtl
    Offset(if (start != rtl) box.left else box.right, getLineBottom(line))
}, ::getPathForRange)

internal fun StaticLayout.markLayout(top: Int = 0, scale: Float = 1f, from: Int = 0, until: Int = text.length) =
    MarkLayout({ point ->
        val line = getLineForVertical((point.y / scale + top).toInt())
        getOffsetForHorizontal(line, point.x / scale).coerceIn(from, until)
    }, { offset, start ->
        val character = if (start) offset else offset - 1
        if (character !in from until until) null else {
            val line = getLineForOffset(character)
            val x = if (!start && offset == getLineEnd(line)) {
                if (isRtlCharAt(character)) getLineLeft(line) else getLineRight(line)
            } else getPrimaryHorizontal(offset)
            Offset(x * scale, (getLineBottom(line) - top) * scale)
        }
    }, { start, end ->
        android.graphics.Path().also { p ->
            readerSelectionPath(start, end, p)
            p.offset(0f, -top.toFloat())
            if (scale != 1f) p.transform(Matrix().apply { setScale(scale, scale) })
        }.asComposePath()
    })

private fun MarkLayout.characterAt(point: Offset, paragraph: ReadingParagraph, starts: Map<Int, Int>): Pair<Int, Int>? {
    // 排版 API 返回最近的插入点。按在字形右半边时，实际按住的字符通常在插入点之前。
    val cursor = offset(point)
    for (character in listOf(cursor, cursor - 1)) {
        val part = starts.entries.lastOrNull { (part, base) ->
            character in base until base + paragraph.parts[part].text.length
        } ?: continue
        if (path(character, character + 1).getBounds().contains(point)) return part.key to (character - part.value)
    }
    return null
}

@Composable internal fun Modifier.bodyTextActions(paragraph: ReadingParagraph, partStarts: Map<Int, Int>,
    layout: () -> MarkLayout?, onClick: (Offset?) -> Unit, onFallback: () -> Unit,
    references: List<InlineReference> = emptyList(), cancelTap: () -> Unit = {},
    inlineActions: (() -> List<CustomAccessibilityAction>)? = null): Modifier {
    val referenceActions = LocalReferenceActions.current
    val host = LocalBodyMarking.current
    val latestLayout by rememberUpdatedState(layout)
    val node = remember(paragraph, partStarts) { SelectionNode(paragraph, partStarts) { latestLayout() } }
    DisposableEffect(node, host?.geometry) {
        host?.geometry?.nodes?.add(node)
        onDispose { host?.geometry?.nodes?.remove(node) }
    }
    val span = host?.selection
    val active = span?.inParagraph(paragraph.index)?.takeIf { it.part in partStarts }
    val base = partStarts[active?.part] ?: 0
    val radius = with(androidx.compose.ui.platform.LocalDensity.current) { SelectionHandleRadius.toPx() }
    fun visibleFragment(): SelectionFragment? {
        if (span == null || active == null) return null
        val visible = node.bounds() ?: return null
        val coords = node.coordinates ?: return null
        val g = layout() ?: return null
        val local = g.path(base + active.start, base + active.end).getBounds()
        val text = Rect(coords.localToWindow(local.topLeft), coords.localToWindow(local.bottomRight)).intersect(visible)
        if (text.isEmpty) return null
        val handles = listOfNotNull(
            if (active == span.first) node.handle(active, true, radius) else null,
            if (active == span.last) node.handle(active, false, radius) else null,
        ).map { Rect(it.tip, radius * HANDLE_HIT_SCALE) }
        return SelectionFragment(text, handles)
    }
    SideEffect { node.fragment = visibleFragment() }
    fun showReference(mark: InlineReference, anchor: Rect): Boolean {
        if(referenceActions == null || anchor.isEmpty) return false
        cancelTap()
        referenceActions.open(paragraph, mark, anchor)
        return true
    }
    fun openAt(point: Offset): Boolean {
        if(references.isEmpty()) return false
        val g = layout() ?: return false
        val (part, character) = g.characterAt(point, paragraph, partStarts) ?: return false
        val mark = references.firstOrNull { it.part == part && character in it.start until it.end } ?: return false
        val visible = node.bounds() ?: return false
        val coords = node.coordinates ?: return false
        val offset = partStarts.getValue(part) + character
        val box = g.path(offset, offset + 1).getBounds()
        return showReference(mark, Rect(coords.localToWindow(box.topLeft), coords.localToWindow(box.bottomRight)).intersect(visible))
    }
    val accessible = if(inlineActions == null && (references.isEmpty() || span != null)) this else semantics {
        val terms = if(span != null) emptyList() else references.asSequence().distinctBy { it.entries }.take(8).map { mark ->
            val name = paragraph.parts[mark.part].text.substring(mark.start, mark.end)
            CustomAccessibilityAction("速查 $name") { node.bounds()?.let { showReference(mark, it) } ?: false }
        }.toList()
        customActions = inlineActions?.invoke().orEmpty() + terms
    }
    return accessible.onGloballyPositioned { node.coordinates = it; node.fragment = visibleFragment() }.then(if (active == null) Modifier else Modifier.drawWithContent {
        drawContent()
        val g = layout() ?: return@drawWithContent
        drawPath(g.path(base + active.start, base + active.end), host.ink.copy(alpha = .23f))
        for (start in listOf(true, false)) {
            if (active != (if (start) span.first else span.last)) continue
            val anchor = g.handle(base + if (start) active.start else active.end, start) ?: continue
            drawCircle(host.ink, radius, handleTip(anchor, start, radius, size.width, size.height))
        }
    }).readerInlineActions({ point ->
        if (host?.selection != null) host.onDismiss() else if(point == null || !openAt(point)) onClick(point)
    }, { point ->
        val hit = point?.let { layout()?.characterAt(it, paragraph, partStarts) }
        if (host != null && hit != null) {
            val (part, character) = hit
            selectReaderWord(paragraph, part, character)?.let { host.onBegin(it.copy(focusOffset = character), character) }
        } else onFallback()
    })
}
