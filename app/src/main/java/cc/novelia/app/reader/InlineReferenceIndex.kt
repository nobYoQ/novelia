package cc.novelia.app.reader

import cc.novelia.app.data.model.InlineKind
import cc.novelia.app.data.model.ReaderReference

internal data class InlineReference(val part: Int, val start: Int, val end: Int, val entries: List<ReaderReference>)

// 避免把 Ann 标在 Anna 中，中文和日文不要求以空格分词。
private fun Char.wordCharacter() = this == '_' || isDigit() || (isLetter() && (code <= 0x02af || code in 0x0370..0x052f))

internal fun String.isReferenceBoundary(offset: Int) =
    offset == 0 || offset == length || !this[offset - 1].wordCharacter() || !this[offset].wordCharacter()

/** 每章共用前缀树。只解析可见段落，范围始终对应排版之前的原始 UTF-16 字符位置。 */
internal class InlineReferenceIndex(entries: List<ReaderReference>) {
    private class Node {
        val children = mutableMapOf<Char, Node>()
        val entries = mutableListOf<ReaderReference>()
    }
    private val root = Node()

    init {
        for(entry in entries) for(name in entry.names) {
            if(name.none(Char::isLetterOrDigit)) continue
            var node = root
            for(ch in name) node = node.children.getOrPut(ch.lowercaseChar()) { Node() }
            if(entry !in node.entries) node.entries.add(entry)
        }
    }

    fun matches(paragraph: ReadingParagraph, notes: Boolean, checkCancelled: () -> Unit = {}): List<InlineReference> = buildList {
        paragraph.parts.forEachIndexed { partIndex, part ->
            val text = part.text
            val actions = part.inline.filter {
                (it.kind == InlineKind.Link || notes && it.kind == InlineKind.Note) && it.validFor(text)
            }
            scan(text, partIndex, checkCancelled) { start, end ->
                actions.none { it.start < end && it.end > start }
            }
        }
    }

    /** 纯文本扫描无需构造临时段落，也无需为正文链接和脚注让出点击区域。 */
    fun matchesText(text: String, checkCancelled: () -> Unit = {}): List<InlineReference> = buildList {
        scan(text, 0, checkCancelled) { _, _ -> true }
    }

    private inline fun MutableList<InlineReference>.scan(text: String, part: Int, checkCancelled: () -> Unit,
        allowed: (Int, Int) -> Boolean) {
        var start = 0
        while(start < text.length) {
            if(start % 1024 == 0) checkCancelled()
            val first = root.children[text[start].lowercaseChar()]
            if(first == null || !text.isReferenceBoundary(start)) {
                start++
                continue
            }
            var node: Node = first
            var cursor = start + 1
            var match: InlineReference? = null
            while(true) {
                if(node.entries.isNotEmpty() && text.isReferenceBoundary(cursor) && allowed(start, cursor)) {
                    match = InlineReference(part, start, cursor, node.entries)
                }
                if(cursor >= text.length) break
                node = node.children[text[cursor].lowercaseChar()] ?: break
                cursor++
            }
            if(match == null) start++ else {
                add(match)
                start = match.end
            }
        }
    }
}
