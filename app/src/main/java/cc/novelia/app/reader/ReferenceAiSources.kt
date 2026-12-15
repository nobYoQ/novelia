package cc.novelia.app.reader

import cc.novelia.app.data.model.*
import cc.novelia.app.data.referenceai.ReferenceAiConfig
import cc.novelia.app.data.referenceai.ReferenceAiError
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*

/** 章节出处只在本地展示。发往模型的编号仅在本批内有效。 */
internal data class AiPassage(val source: String, val text: String, val chapter: Int = 0)

internal data class ReferenceAiBatch(val passages: List<AiPassage>, val targets: List<ReaderReference>, val mainOnly: Boolean = false) {
    val characters = passages.sumOf { it.text.length }
    val rangeLabel = passages.map { it.chapter }.let { numbers ->
        if(numbers.first() == numbers.last()) passages.first().source else "第 ${numbers.first()}–${numbers.last()} 章"
    }

    fun payload(history: List<AiExtraction> = emptyList()) = buildJsonObject {
        val context = relevantFacts(history)
        if(context.isNotEmpty()) put("context", context)
        putJsonArray("targets") {
            for(target in targets) addJsonArray {
                for(name in target.names) if(passages.any { it.text.contains(name, true) }) add(name)
            }
        }
        putJsonArray("passages") {
            passages.forEachIndexed { i, p -> addJsonObject { put("id", i + 1); put("text", p.text) } }
        }
    }.toString()
}

internal data class AiChapter(val id: String, val title: String)

internal fun referenceAiChapters(at: ReferenceWindow, toc: List<TocItem>): List<AiChapter> {
    val seen = hashSetOf<String>()
    val chapters = mutableListOf<AiChapter>()
    for(item in toc) {
        val id = item.chapterId?.takeIf { it.isNotBlank() && seen.add(it) } ?: continue
        chapters.add(AiChapter(id, item.title))
    }
    if(at.chapterId in seen) return chapters
    // 缺少当前章的目录不能用来推断章节顺序，只使用本章。
    return listOf(AiChapter(at.chapterId, at.title))
}

internal data class AiScanProgress(
    val title: String, val processed: Int, val total: Int, val missing: Int, val characters: Int,
    val passages: Int, val matched: Int,
)

internal data class ReferenceAiPlan(
    val batches: List<ReferenceAiBatch>, val missing: List<Int>, val unmatched: Int, val chapters: IntRange,
    val sampledOut: Int = 0,
) {
    val characters = batches.sumOf { it.characters }
    val passageCount = batches.sumOf { it.passages.size }
}

private const val MAX_SCAN_CHARS = 2_000_000
private const val MAX_PASSAGES = 80_000

// 尽量在句末切分长段，避免把一条关系的两端拆到不同片段里。
private fun String.passageEnd(start: Int): Int {
    if(length - start <= 480) return length
    val end = start + 480
    for(i in end - 1 downTo end - 120) if(this[i] in "。！？!?\n") return i + 1
    return if(this[end].isLowSurrogate()) end - 1 else end
}

// 仅在用户选择抽样时启用。按字符位置取三段连续窗口，保留边界处的完整片段。
private fun sampleChapter(pieces: List<AiPassage>): List<AiPassage> {
    val size = pieces.sumOf { it.text.length }
    if(size <= 3000) return pieces
    var offset = 0
    return pieces.filter { part ->
        val start = offset
        offset += part.text.length
        start < 600 || offset > size - 600 || (start < size / 2 + 300 && offset > size / 2 - 300)
    }
}

/** 按本卷阅读顺序扫描并分批，确认页、模型和证据使用同一个顺序。 */
internal suspend fun referenceAiPlan(
    at: ReferenceWindow, settings: ReaderSettings, toc: List<TocItem>, range: IntRange,
    targets: List<ReaderReference>?, config: ReferenceAiConfig,
    mainOnly: Boolean = false, sample: Boolean = false,
    progress: (AiScanProgress) -> Unit = {},
    load: suspend (String) -> Chapter?,
): ReferenceAiPlan {
    config.checked()
    require(targets == null || targets.size in 1..100)
    require(!mainOnly || targets == null)
    require(!sample || mainOnly)
    val directory = referenceAiChapters(at, toc)
    if(at.chapterId.isBlank() || at.boundary.chapterId != at.chapterId) throw ReferenceAiError("无法确定阅读位置")
    if(range.isEmpty() || range.first < 1 || range.last > directory.size) throw ReferenceAiError("请选择有效的章节范围")
    val work = currentCoroutineContext()
    val index = targets?.let { InlineReferenceIndex(it) }
    val matched = mutableSetOf<ReaderReference>()
    val missing = mutableListOf<Int>()
    val batches = mutableListOf<ReferenceAiBatch>()
    val group = linkedSetOf<AiPassage>()
    val people = linkedSetOf<ReaderReference>()
    var length = 0
    var scanned = 0
    var sampledOut = 0
    var count = 0
    fun flush() {
        if(group.isEmpty()) return
        batches.add(ReferenceAiBatch(group.toList(), people.toList(), mainOnly))
        group.clear()
        people.clear()
        length = 0
    }
    fun add(passage: AiPassage, mentions: List<ReaderReference>) {
        if(length + passage.text.length > config.contextChars || group.size >= 160 ||
            people.size + mentions.count { it !in people } > config.batchSize) flush()
        people.addAll(mentions)
        if(group.add(passage)) {
            length += passage.text.length
            count++
            if(count > MAX_PASSAGES) throw ReferenceAiError("片段过多，请缩小章节范围分次整理")
        }
    }

    val total = range.last - range.first + 1
    for(number in range) {
        work.ensureActive()
        val chapter = directory[number - 1]
        val label = if(directory.size == 1) "本章" else "第 $number 章"
        fun report(done: Int) = progress(AiScanProgress(
            "$label  ${chapter.title}".trimEnd(), done, total, missing.size, scanned, count, matched.size))
        report(number - range.first)
        val paragraphs = if(chapter.id == at.chapterId) {
            at.paragraphs
        } else {
            val data = load(chapter.id)
            if(data == null) { missing.add(number); report(number - range.first + 1); continue }
            prepareReadingParagraphs(data, settings) { work.ensureActive() }
        }
        val pieces = if(sample) mutableListOf<AiPassage>() else null
        for(row in paragraphs) {
            work.ensureActive()
            if(row.imageUrl != null || row.localImageId != null) continue
            for(part in row.parts) {
                if(part.source == "插图") continue
                scanned += part.text.length
                if(scanned > MAX_SCAN_CHARS) throw ReferenceAiError("所选正文超过 200 万字符，请缩小范围分次整理。本次尚未发送。")
                // 在完整文本上匹配，防止分片把称呼拆开，或把英文单词的后半截认成名字。
                val hits = index?.matches(ReadingParagraph(row.index, listOf(TextPart(part.text, part.source))),
                    false) { work.ensureActive() }.orEmpty()
                if(index != null && hits.isEmpty()) continue
                var next = 0
                var start = 0
                while(start < part.text.length) {
                    work.ensureActive()
                    var end = part.text.passageEnd(start)
                    val names = linkedSetOf<ReaderReference>()
                    while(next < hits.size && hits[next].start < end) {
                        val hit = hits[next++]
                        end = maxOf(end, hit.end)
                        names.addAll(hit.entries)
                    }
                    val text = part.text.substring(start, end).trim()
                    start = end
                    if(text.isEmpty()) continue
                    val passage = AiPassage(label, text, number)
                    if(pieces != null) pieces.add(passage)
                    else if(index == null) add(passage, emptyList())
                    else {
                        if(names.isEmpty()) continue
                        matched.addAll(names)
                        // 同一段出现的人数超出单批上限时，分组处理，不遗漏任何已选目标。
                        for(chunk in names.chunked(config.batchSize)) add(passage, chunk)
                    }
                }
            }
        }
        if(pieces != null) {
            val chosen = sampleChapter(pieces)
            sampledOut += pieces.sumOf { it.text.length } - chosen.sumOf { it.text.length }
            for(piece in chosen) add(piece, emptyList())
        }
        report(number - range.first + 1)
    }
    flush()
    if(batches.isEmpty()) throw ReferenceAiError(if(targets == null) "所选章节没有可用正文，请检查缓存或调整范围"
        else "没有找到所选词条的名称或别名，请调整范围或检查缓存")
    return ReferenceAiPlan(batches, missing, targets.orEmpty().size - matched.size, range, sampledOut)
}
