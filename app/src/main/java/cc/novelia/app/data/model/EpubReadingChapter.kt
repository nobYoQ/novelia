package cc.novelia.app.data.model

/** 仅用于当前阅读视图。持久化坐标始终相对于原 spine 文件。 */
data class EpubReadingPart(val id: String, val start: Int, val spineIndex: Int, val anchors: Map<String, Int>)

internal fun LocalDocument.readingChapter(id: String, read: (String) -> LocalChapter): Chapter {
    val index = chapters.indexOfFirst { it.id == id }
    require(index >= 0) { "本地章节不存在" }
    val owner = epubContinuations[id] ?: id
    var first = index
    while (first > 0 && chapters[first].id != owner && epubContinuations[chapters[first].id] == owner) first--
    if (chapters[first].id != owner) first = index
    val startId = chapters[first].id
    var end = first + 1
    while (end < chapters.size && epubContinuations[chapters[end].id] == startId) end++
    val previous = chapters.getOrNull(first - 1)?.id?.let { epubContinuations[it] ?: it }
    val next = chapters.getOrNull(end)?.id
    if (end == first + 1) return read(startId).toReaderChapter(name, previous, next).copy(originalDownload = downloadMode == "jp")

    val parts = mutableListOf<EpubReadingPart>()
    val paragraphs = mutableListOf<String>()
    val groups = mutableListOf<LocalBilingualGroup>()
    val secondary = mutableListOf<Int>()
    val inline = mutableMapOf<Int, List<InlineContent>>()
    val links = mutableMapOf<String, EpubLinkTarget>()
    val notes = mutableMapOf<String, String>()
    val languages = mutableMapOf<Int, FontLanguage>()
    val descriptions = mutableMapOf<Int, String>()
    for (i in first until end) {
        val chapter = read(chapters[i].id)
        val content = chapter.readingContent
        val start = paragraphs.size
        parts += EpubReadingPart(chapter.id, start, i, content.anchors)
        paragraphs.addAll(chapter.paragraphs)
        fun shifted(indices: List<Int>) = indices.map { start + it }
        groups += content.groups.map { LocalBilingualGroup(shifted(it.original), it.translations.map(::shifted)) }
        secondary += shifted(content.secondary)
        // href 和脚注键的作用域是源 XHTML，不同文件可能使用相同的相对引用。
        for ((key, target) in content.links) links["$i/$key"] = target
        for ((key, text) in content.notes) notes["$i/$key"] = text
        for ((index, marks) in content.inline) inline[start + index] = marks.map {
            if (it.kind == InlineKind.Link || it.kind == InlineKind.Note) it.copy(value = "$i/${it.value}") else it
        }
        for ((index, lang) in content.languages) languages[start + index] = lang
        for ((index, text) in content.imageDescriptions) descriptions[start + index] = text
    }
    return Chapter(titleJp = chapters[first].title, titleZh = chapters[first].title, novelTitleJp = name, novelTitleZh = name,
        prevId = previous, nextId = next, paragraphs = paragraphs, epubParts = parts, originalDownload = downloadMode == "jp",
        localContent = LocalReadingContent(groups, secondary, inline, notes, links, parts.first().anchors, descriptions, languages))
}
