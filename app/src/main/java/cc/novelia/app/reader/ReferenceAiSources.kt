package cc.novelia.app.reader

import cc.novelia.app.data.model.*
import cc.novelia.app.data.referenceai.ReferenceAiConfig
import cc.novelia.app.data.referenceai.ReferenceAiError
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*
import java.util.IdentityHashMap

/** 原段号与版本位置从 0 开始，仅供本地核对。发往模型的编号仅在本批内有效。 */
internal data class AiPassage(
    val source: String, val text: String, val chapter: Int = 0,
    val chapterId: String = "", val paragraph: Int = -1, val version: String = "", val part: Int = 0, val start: Int = 0,
) {
    val location: String get() = buildString {
        append(source)
        if(paragraph >= 0) append(" · 第 ${paragraph + 1} 段")
        if(version.isNotBlank()) append(" · $version")
    }
}

/** 与正文索引复用词边界。校验证据时只查指定名字，不在每个短片段上重建前缀树。 */
internal fun String.containsAiName(name: String): Boolean {
    if(name.length > length || name.none(Char::isLetterOrDigit)) return false
    val ignoreCase = name.any { it.lowercaseChar() != it.uppercaseChar() }
    var from = 0
    while(from <= length - name.length) {
        val index = indexOf(name, from, ignoreCase)
        if(index < 0) return false
        if(isReferenceBoundary(index) && isReferenceBoundary(index + name.length)) return true
        from = index + 1
    }
    return false
}

internal data class ReferenceAiBatch(
    val passages: List<AiPassage>, val targets: List<ReaderReference>, val mainOnly: Boolean = false,
    val summaryOnly: Boolean = false, private val matchedNames: Set<String>? = null,
) {
    val characters = passages.sumOf { it.text.length }
    val rangeLabel = if(passages.first().chapter == passages.last().chapter) passages.first().source
        else "第 ${passages.first().chapter}–${passages.last().chapter} 章"

    fun payload(history: List<AiExtraction> = emptyList()) = buildJsonObject {
        val context = relevantFacts(history)
        if(context.isNotEmpty()) put("context", context)
        putJsonArray("targets") {
            for(target in targets) addJsonArray {
                for(name in target.names) {
                    val present = matchedNames?.contains(name.lowercase()) ?: passages.any { it.text.containsAiName(name) }
                    if(present) add(name)
                }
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
    val sampledOut: Int = 0, val unmatchedNames: List<String> = emptyList(), val readOnly: Boolean = false,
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
    readOnly: Boolean = false, summaryOnly: Boolean = false,
    load: suspend (String) -> Chapter?,
): ReferenceAiPlan {
    config.checked()
    require(targets == null || targets.size in 1..100)
    require(!mainOnly || targets == null)
    require(!sample || mainOnly)
    require(!summaryOnly || targets != null)
    val directory = referenceAiChapters(at, toc)
    if(at.chapterId.isBlank() || at.boundary.chapterId != at.chapterId) throw ReferenceAiError("无法确定阅读位置")
    if(range.isEmpty() || range.first < 1 || range.last > directory.size) throw ReferenceAiError("请选择有效的章节范围")
    if(readOnly && range.last > directory.indexOfFirst { it.id == at.chapterId } + 1)
        throw ReferenceAiError("已读范围不能超过当前章节")
    val work = currentCoroutineContext()
    val index = targets?.let { InlineReferenceIndex(it) }
    // 前缀树返回原对象。用序号标记命中，避免每次出现都计算包含摘录和历史的整份资料的哈希。
    val entries = targets.orEmpty()
    val positions = IdentityHashMap<ReaderReference, Int>()
    entries.forEachIndexed { i, entry -> positions[entry] = i }
    val matched = mutableSetOf<Int>()
    val missing = mutableListOf<Int>()
    val batches = mutableListOf<ReferenceAiBatch>()
    val group = mutableListOf<AiPassage>()
    val people = linkedSetOf<Int>()
    val terms = mutableSetOf<String>()
    var length = 0
    var scanned = 0
    var sampledOut = 0
    var count = 0
    fun flush() {
        if(group.isEmpty()) return
        batches.add(ReferenceAiBatch(group.toList(), people.map(entries::get), mainOnly, summaryOnly, terms.toSet()))
        group.clear()
        people.clear()
        terms.clear()
        length = 0
    }
    fun add(passage: AiPassage, mentions: List<Int> = emptyList(), spellings: Set<String> = emptySet()) {
        if(length + passage.text.length > config.contextChars || group.size >= 160 ||
            people.size + mentions.count { it !in people } > config.batchSize) flush()
        people.addAll(mentions)
        terms.addAll(spellings)
        group.add(passage)
        length += passage.text.length
        count++
        if(count > MAX_PASSAGES) throw ReferenceAiError("片段过多，请缩小章节范围分次整理")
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
            if(readOnly) at.before(settings) else at.paragraphs
        } else {
            val data = load(chapter.id)
            if(data == null) { missing.add(number); report(number - range.first + 1); continue }
            prepareReadingParagraphs(data, settings) { work.ensureActive() }
        }
        val pieces = if(sample) mutableListOf<AiPassage>() else null
        for(row in paragraphs) {
            work.ensureActive()
            if(row.imageUrl != null || row.localImageId != null) continue
            val paragraph = row.index - if(chapter.id == at.chapterId) at.chapterStart else 0
            for((partIndex, part) in row.parts.withIndex()) {
                if(part.source == "插图") continue
                scanned += part.text.length
                if(scanned > MAX_SCAN_CHARS) throw ReferenceAiError("所选正文超过 200 万字符，请缩小范围分次整理。本次尚未发送。")
                // 在完整文本上匹配，防止分片把称呼拆开，或把英文单词的后半截认成名字。
                val hits = index?.matchesText(part.text) { work.ensureActive() }.orEmpty()
                if(index != null && hits.isEmpty()) continue
                var next = 0
                var start = 0
                while(start < part.text.length) {
                    work.ensureActive()
                    val offset = start
                    var end = part.text.passageEnd(offset)
                    val first = next
                    while(next < hits.size && hits[next].start < end) {
                        val hit = hits[next++]
                        end = maxOf(end, hit.end)
                    }
                    start = end
                    if(index != null && next == first) continue
                    // 屏首按 UTF-16 偏移截断。若恰好位于代理对中间，宁可少发一个字符也不读取后文。
                    if(readOnly && part.text[end - 1].isHighSurrogate()) end--
                    var from = offset
                    while(from < end && part.text[from].isWhitespace()) from++
                    if(from == end) continue
                    while(part.text[end - 1].isWhitespace()) end--
                    val passage = AiPassage(label, part.text.substring(from, end), number, chapter.id,
                        paragraph, part.source, partIndex, from)
                    if(pieces != null) pieces.add(passage)
                    else if(index == null) add(passage)
                    else {
                        val names = linkedSetOf<Int>()
                        val spellings = mutableSetOf<String>()
                        for(i in first until next) {
                            val hit = hits[i]
                            spellings.add(part.text.substring(hit.start, hit.end).lowercase())
                            for(entry in hit.entries) names.add(positions.getValue(entry))
                        }
                        matched.addAll(names)
                        // 同一段出现的人数超出单批上限时，分组处理，不遗漏任何已选目标。
                        for(chunk in names.chunked(config.batchSize)) add(passage, chunk, spellings)
                    }
                }
            }
        }
        if(pieces != null) {
            val chosen = sampleChapter(pieces)
            sampledOut += pieces.sumOf { it.text.length } - chosen.sumOf { it.text.length }
            for(piece in chosen) add(piece)
        }
        report(number - range.first + 1)
    }
    flush()
    if(batches.isEmpty()) throw ReferenceAiError(when {
        readOnly && targets == null -> "当前位置之前没有可用正文，可选择整章或检查缓存"
        readOnly -> "当前位置之前没有找到所选词条，可选择整章或检查缓存"
        targets == null -> "所选章节没有可用正文，请检查缓存或调整范围"
        else -> "没有找到所选词条的名称或别名，请调整范围或检查缓存"
    })
    val unmatched = entries.mapIndexedNotNull { i, entry -> entry.name.takeUnless { i in matched } }
    return ReferenceAiPlan(batches, missing, unmatched.size, range, sampledOut, unmatched, readOnly)
}
