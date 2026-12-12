package cc.novelia.app.ui.reader

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.text.StaticLayout
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Rect
import cc.novelia.app.data.library.glossaryOwner
import cc.novelia.app.data.model.*
import cc.novelia.app.reader.*
import cc.novelia.app.ui.navigation.AppController
import kotlinx.coroutines.*

internal const val REFERENCE_ALPHA = .76f

internal data class ReferencePeek(val anchor: Rect, val entries: List<ReaderReference>, val at: ReferenceWindow)

internal class ReferenceActions(
    private val section: ScrollChapter, private val indexes: Map<String, InlineReferenceIndex>,
    val notes: Boolean, private val show: (ReferencePeek) -> Unit,
) {
    private val body = section.paragraphs.orEmpty()
    private val coordinates = ReaderChapterCoordinates(section.chapter, section.id, body)
    fun index(paragraph: ReadingParagraph) = indexes[coordinates.at(paragraph.index).id]

    fun open(paragraph: ReadingParagraph, mark: InlineReference, anchor: Rect) {
        val part = coordinates.at(paragraph.index)
        val start = coordinates.displayStart(part.id)
        val row = body.binarySearchBy(paragraph.index) { it.index }
        if(row < 0 || body[row] != paragraph) return
        val text = paragraph.parts[mark.part]
        val source = paragraph.index - part.start
        val quote = ReferenceQuote(part.id, section.chapter.title, source, text.text.substring(mark.start, mark.end))
        val at = ReferenceWindow(part.id, quote.chapterTitle, body.subList(start, start + coordinates.count(part.id)),
            BookSearchBoundary(part.id, row - start, 0), quote, TextPart(text.text.take(mark.start), text.source))
        show(ReferencePeek(anchor, mark.entries, at))
    }
}

internal val LocalReferenceActions = compositionLocalOf<ReferenceActions?> { null }

@Composable internal fun rememberReferenceIndexes(c: AppController, state: LibraryState, ref: BookRef, toc: List<TocItem>,
    sections: List<ScrollChapter>, enabled: Boolean): Map<String, InlineReferenceIndex> {
    if(!enabled) return emptyMap()
    val owner = remember(ref, state.downloadLinks) { state.glossaryOwner(ref) }
    val hasTable = listOf(ref.key, owner.key).any { key ->
        key in state.localGlossaries || key in state.glossaryDrafts || key in state.personalGlossaries
    }
    val parent = remember(state.books, ref) { state.books.firstOrNull { it.book.ref == ref }?.parentWenkuKey }
    val personal = state.readerReferences[ref.key].orEmpty()
    if(!hasTable && personal.isEmpty() && (parent == null || state.readerReferences.isEmpty())) return emptyMap()
    val ids = remember(sections) {
        sections.flatMap { it.chapter.epubParts.map { part -> part.id }.ifEmpty { listOf(it.id) } }.distinct()
    }
    // 版本、词表或挂载顺序变化时立即撤掉旧标记，避免重读时短暂出现后面的身份。
    return key(ref, ids, toc, state.readerReferences, state.localGlossaries, state.glossaryDrafts, state.personalGlossaries,
        owner, parent, if(parent == null) null else state.books) {
        produceState<Map<String, InlineReferenceIndex>>(emptyMap()) {
            value = withContext(Dispatchers.Default) {
                val scoped = personal.any { it.sinceChapter != null || it.revisions.isNotEmpty() }
                val result = mutableMapOf<String, InlineReferenceIndex>()
                var common: InlineReferenceIndex? = null
                for(id in ids) {
                    ensureActive()
                    if(!scoped && id != ids.first()) {
                        common?.let { result[id] = it }
                        continue
                    }
                    val catalog = c.referenceCatalog(state, ref, toc, id)
                    if(catalog.entries.isEmpty()) continue
                    val index = InlineReferenceIndex(catalog.entries)
                    result[id] = index
                    if(!scoped) common = index
                }
                result
            }
        }.value
    }
}

@Composable internal fun rememberParagraphReferences(paragraph: ReadingParagraph?): List<InlineReference> {
    val actions = LocalReferenceActions.current ?: return emptyList()
    if(paragraph == null) return emptyList()
    val index = actions.index(paragraph) ?: return emptyList()
    val notes = actions.notes
    return key(index, paragraph, notes) {
        if(paragraph.parts.sumOf { it.text.length } <= 4096) remember { index.matches(paragraph, notes) }
        else produceState<List<InlineReference>>(emptyList()) {
            value = withContext(Dispatchers.Default) { index.matches(paragraph, notes) { ensureActive() } }
        }.value
    }
}

/** 直接复用原生布局的选区路径，避免改动分页测量快照。仅对有命中的可见文本层降透明度。 */
internal fun StaticLayout.referencePath(marks: List<InlineReference>, offsets: Map<Int, Int>,
    from: Int = 0, until: Int = text.length): Path? {
    if(marks.isEmpty()) return null
    val mask = Path()
    val segment = Path()
    for(mark in marks) {
        val base = offsets[mark.part] ?: continue
        val start = maxOf(base + mark.start, from)
        val end = minOf(base + mark.end, until)
        if(end <= start) continue
        segment.reset()
        readerSelectionPath(start, end, segment)
        mask.addPath(segment)
    }
    return mask.takeUnless { it.isEmpty }
}

private val referenceFade by lazy {
    Paint().apply {
        alpha = ((1f - REFERENCE_ALPHA) * 255).toInt()
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    }
}

internal fun StaticLayout.drawReferenceText(canvas: Canvas, mask: Path?) {
    if(mask == null) { draw(canvas); return }
    val clip = canvas.clipBounds
    val layer = canvas.saveLayer(clip.left.toFloat(), clip.top.toFloat(), clip.right.toFloat(), clip.bottom.toFloat(), null)
    try {
        draw(canvas)
        canvas.drawPath(mask, referenceFade)
    } finally { canvas.restoreToCount(layer) }
}
