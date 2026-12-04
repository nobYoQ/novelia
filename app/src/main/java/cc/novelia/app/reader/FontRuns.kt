package cc.novelia.app.reader

import cc.novelia.app.data.model.FontLanguage
import cc.novelia.app.data.model.FontLanguage.*
import com.ibm.icu.text.BreakIterator
import com.ibm.icu.text.UnicodeSet
import com.ibm.icu.text.UnicodeSet.SpanCondition.CONTAINED
import com.ibm.icu.text.UnicodeSet.SpanCondition.NOT_CONTAINED
import com.ibm.icu.util.ULocale
import java.util.BitSet

/** UTF-16 区间与 Compose、StaticLayout、搜索和阅读锚点共用坐标。 */
internal data class FontRun(val start: Int, val end: Int, val language: FontLanguage)

internal fun fontRuns(text: CharSequence, hint: FontLanguage? = null, cjkDisplayLanguage: FontLanguage? = null): List<FontRun> = buildList {
    val base = cjkDisplayLanguage ?: hint ?: Chinese
    val japaneseWords = if (cjkDisplayLanguage == null && base == Chinese) japaneseWordOffsets(text) else null
    var start = 0
    var current = base
    var index = 0
    while (index < text.length) {
        val cp = Character.codePointAt(text, index)
        val language = when {
            kana.contains(cp) -> cjkDisplayLanguage ?: Japanese
            japaneseWords?.get(index) == true -> Japanese
            cp in 48..57 || Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN -> English
            Character.getType(cp) in combiningTypes || cp == 0x200d -> current
            cp in 32..126 && current == English -> English
            else -> base
        }
        if (language != current) {
            if (index > start) add(FontRun(start, index, current))
            start = index
            current = language
        }
        index += Character.charCount(cp)
    }
    if (start < index) add(FontRun(start, index, current))
}

private val combiningTypes = setOf(Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt())
private val kana = UnicodeSet("[[:Hiragana:][:Katakana:]ーｰﾞﾟ]").freeze()
private val han = UnicodeSet("[:Han:]").freeze()
private val kanaAndMarks = UnicodeSet("[:M:]").addAll(kana).freeze()
private val cjkLettersAndMarks = UnicodeSet(kanaAndMarks).addAll(han).freeze()

internal fun containsKana(text: CharSequence) = kana.containsSome(text)

/** 仅对含汉字和假名的连续片段分词，标点、空格、拉丁文字都是边界。 */
private fun japaneseWordOffsets(text: CharSequence): BitSet {
    val offsets = BitSet()
    var words: BreakIterator? = null
    var index = 0
    while (index < text.length) {
        val firstKana = kana.span(text, index, NOT_CONTAINED)
        if (firstKana == text.length) break
        val start = cjkLettersAndMarks.spanBack(text, firstKana, CONTAINED)
        index = cjkLettersAndMarks.span(text, firstKana, CONTAINED)
        val segment = text.subSequence(start, index).toString()
        if (!han.containsSome(segment)) continue
        // 独立的单汉字词干加假名词尾，如「曇らせ」，词典可能将其拆开。
        val first = segment.codePointAt(0)
        if (han.contains(first) && kanaAndMarks.span(segment, Character.charCount(first), CONTAINED) == segment.length) {
            offsets.set(start, index)
            continue
        }

        val iterator = words ?: BreakIterator.getWordInstance(ULocale.JAPANESE).also { words = it }
        iterator.setText(segment)
        var nextKana = firstKana - start
        val kanaPhrase = nextKana == 0 && kana.contains(segment.codePointBefore(segment.length))
        var left = iterator.first()
        var right = iterator.next()
        while (right != BreakIterator.DONE) {
            // 两端均为假名的短语中，保留被假名夹住的完整词，如「そこに彼女はいた」中的「彼女」。
            val betweenKana = kanaPhrase && left > 0 && right < segment.length &&
                kana.contains(segment.codePointBefore(left)) && kana.contains(segment.codePointAt(right))
            if (nextKana < right || betweenKana) offsets.set(start + left, start + right)
            if (nextKana < right) nextKana = kana.span(segment, right, NOT_CONTAINED)
            left = right
            right = iterator.next()
        }
    }
    return offsets
}

internal val TextPart.fontLanguage get() = language ?: when (source) {
    "日文", "原文 · 暂无译文" -> Japanese
    "译文", "sakura", "gpt", "youdao" -> Chinese
    else -> null
}
