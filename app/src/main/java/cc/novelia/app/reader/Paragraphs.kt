package cc.novelia.app.reader

import cc.novelia.app.data.model.FontLanguage
import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.InlineContent
import cc.novelia.app.data.model.localImageId
import cc.novelia.app.data.model.WEB_ILLUSTRATION_PREFIX
import cc.novelia.app.data.model.webIllustrationUrl
import com.ibm.icu.text.Transliterator

/** 同一原始段落的一种显示文本；source 标明日文或翻译引擎，secondary 控制辅文本样式。 */
data class TextPart(val text: String, val source: String, val secondary: Boolean = false, val inline: List<InlineContent> = emptyList(), val language: FontLanguage? = null)
/** index 保留原始段落编号；过滤空段后，它不一定等于投影结果的列表下标。 */
data class ReadingParagraph(val index: Int, val parts: List<TextPart>, val fallback: Boolean = false, val imageUrl: String? = null, val localImageId: String? = null,
    val replacementsSkipped: Boolean = false, val imageDescription: String? = null)

/**
 * 把原文和多个译文数组按原始下标对齐，生成阅读、搜索和排版共用的段落投影。
 * 非并列模式按 engines 顺序选第一个非空译文；缺译文时回退原文，双语模式避免重复显示。
 * 数组可能长短不一，按最长数组遍历并容忍缺项；插图在文本选择之前识别且保持段落身份。
 * 返回值只包含可显示段落，不修改原章节；耗时调用方可通过 checkCancelled 响应取消。
 */
fun projectParagraphs(chapter: Chapter, settings: ReaderSettings, checkCancelled: () -> Unit = {}): List<ReadingParagraph> {
    if (chapter.localContent != null) return projectLocalParagraphs(chapter, settings, checkCancelled)
    val engines = mapOf("sakura" to chapter.sakuraParagraphs, "gpt" to chapter.gptParagraphs, "youdao" to chapter.youdaoParagraphs)
    val count = maxOf(chapter.paragraphs.size, engines.values.maxOfOrNull { it?.size ?: 0 } ?: 0)
    val selectedEngines = settings.engines.distinct().mapNotNull { engine -> engines[engine]?.let { engine to it } }
    return buildList(count) { for(i in 0 until count) {
        checkCancelled()
        val jp = chapter.paragraphs.getOrNull(i).orEmpty()
        if(jp.startsWith(WEB_ILLUSTRATION_PREFIX)) {
            val url = jp.webIllustrationUrl()
            add(if(url != null) ReadingParagraph(i, emptyList(), imageUrl = url) else ReadingParagraph(i, listOf(TextPart("插图地址不可用", "插图"))))
            continue
        }
        val imageId = jp.localImageId()
        if(imageId != null) {
            add(ReadingParagraph(i, listOf(TextPart(jp, "插图")), localImageId = imageId))
            continue
        }
        val translations = if(settings.mode == "jp") emptyList() else buildList {
            for((engine, texts) in selectedEngines) {
                val text = texts.getOrNull(i)?.takeIf(String::isNotBlank) ?: continue
                add(TextPart(text, engine))
                if(!settings.parallel) break
            }
        }
        val missing = translations.isEmpty() && settings.mode != "jp"
        val translated = translations.ifEmpty { listOf(TextPart(jp, "原文 · 暂无译文")) }
        val parts = when(settings.mode) {
            "jp" -> listOf(TextPart(jp, "日文"))
            "jp-zh" -> listOf(TextPart(jp, "日文", secondary = !missing)) + if(missing) emptyList() else translated
            "zh-jp" -> translated + if(missing) emptyList() else listOf(TextPart(jp, "日文", true))
            else -> translated
        }
        val visibleParts = parts.filter { it.text.isNotBlank() }
        if(visibleParts.isNotEmpty()) add(ReadingParagraph(i, visibleParts, missing))
    } }
}

/**
 * 预处理实际显示的文本，去除首尾空白并按偏好转换中文译文为繁体；原文和插图不转换。
 * 应在章节或语言配置变化时于后台计算，滚动、分页和搜索复用结果，保证字符偏移一致。
 * ICU 转换器每次调用独享；长文本分块转换且不拆开 UTF-16 代理对，兼顾取消响应和字符完整性。
 */
fun prepareReadingParagraphs(chapter: Chapter, settings: ReaderSettings, checkCancelled: () -> Unit = {}): List<ReadingParagraph> {
    // ICU 转换器可变，每轮正文准备独享实例，避免跨线程共享。
    val converter by lazy { Transliterator.getInstance("Simplified-Traditional") }
    val replacer = ReaderTextReplacer(settings.activeTextReplacements)
    return projectParagraphs(chapter, settings, checkCancelled).map { paragraph ->
        checkCancelled()
        if(paragraph.imageUrl != null || paragraph.localImageId != null) paragraph
        else {
        var skipped = false
        val parts = paragraph.parts.map { part ->
            checkCancelled()
            if (part.inline.isNotEmpty()) {
                val preparedPart = prepareInlinePart(part, settings, replacer, { converter }, checkCancelled)
                if (preparedPart.second) skipped = true
                return@map preparedPart.first
            }
            val text = part.text.trim()
            val prepared = if(settings.traditional && part.language != FontLanguage.Japanese && part.language != FontLanguage.English && part.source != "日文" && !part.source.startsWith("原文")) {
                // 限制单次 ICU 转换规模，离开超长章节时也能及时响应取消。
                buildString(text.length) {
                    var start = 0
                    while(start < text.length) {
                        checkCancelled()
                        var end = (start + 4096).coerceAtMost(text.length)
                        if(end < text.length && text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
                        append(converter.transliterate(text.substring(start, end)))
                        start = end
                    }
                }
            } else text
            val replaced = replacer.replace(prepared, checkCancelled = checkCancelled)
            if(replaced == null) skipped = true
            part.copy(text = replaced ?: prepared)
        }
        paragraph.copy(parts = parts, replacementsSkipped = skipped)
        }
    }
}

/** [after] 是投影列表的段落下标，而非原始段落编号；到末尾后最多回绕一次。 */
fun findNextReadingParagraph(paragraphs: List<ReadingParagraph>, query: String, after: Int): Int {
    val term = query.trim()
    if(term.isEmpty() || paragraphs.isEmpty()) return -1
    val start = (after + 1).coerceIn(0, paragraphs.size)
    fun matches(index: Int) = paragraphs[index].let { paragraph ->
        paragraph.imageUrl == null && paragraph.localImageId == null && paragraph.parts.any { it.text.contains(term, ignoreCase = true) }
    }
    for(index in start until paragraphs.size) if(matches(index)) return index
    for(index in 0 until start) if(matches(index)) return index
    return -1
}
