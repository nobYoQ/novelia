package cc.novelia.app.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.text.Spannable
import android.text.TextPaint
import android.text.style.LocaleSpan
import android.text.style.MetricAffectingSpan
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import cc.novelia.app.data.model.*
import cc.novelia.app.reader.ReaderFontStore
import cc.novelia.app.reader.containsKana
import cc.novelia.app.reader.fontRuns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class FontFace(val typeface: Typeface, val available: Boolean = true, val loading: Boolean = false) {
    val family = FontFamily(typeface)
}

@Composable internal fun rememberFontFace(choice: FontChoice, context: Context = LocalContext.current.applicationContext): FontFace {
    val revision by ReaderFontStore.revision.collectAsState()
    return key(context, choice, revision) {
        val initial = remember { ReaderFontStore.cached(context, choice)?.let(::FontFace) ?: FontFace(Typeface.DEFAULT, loading = true) }
        val face by produceState(initial, context) {
            if (initial.loading) {
                val loaded = withContext(Dispatchers.IO) { ReaderFontStore.load(context, choice) }
                value = FontFace(loaded ?: Typeface.DEFAULT, available = loaded != null)
            }
        }
        face
    }
}

internal data class LanguageFontFaces(val chinese: FontFace, val japanese: FontFace, val english: FontFace,
    val cjkDisplayLanguage: FontLanguage? = null) {
    operator fun get(language: FontLanguage) = when (language) {
        FontLanguage.Chinese -> chinese
        FontLanguage.Japanese -> japanese
        FontLanguage.English -> english
    }
    val loading get() = chinese.loading || japanese.loading || english.loading
    val systemOnly get() = chinese.typeface == Typeface.DEFAULT && japanese.typeface == Typeface.DEFAULT && english.typeface == Typeface.DEFAULT

    fun spanStyle(language: FontLanguage) = SpanStyle(fontFamily = if (systemOnly) null else this[language].family, localeList = locales.getValue(language))

    fun runs(text: CharSequence, hint: FontLanguage?) = fontRuns(text, hint, cjkDisplayLanguage)

    fun needsInterfaceStyles(text: CharSequence, hint: FontLanguage? = null) = !systemOnly || hint != null || containsKana(text)

    fun interfaceText(text: String, hint: FontLanguage? = null): AnnotatedString {
        val value = AnnotatedString(text)
        return if (needsInterfaceStyles(text, hint)) style(value, hint) else value
    }

    fun style(text: AnnotatedString, hint: FontLanguage? = null): AnnotatedString {
        val result = AnnotatedString.Builder(text)
        for (run in runs(text.text, hint)) {
            result.addStyle(spanStyle(run.language), run.start, run.end)
        }
        // 已有的局部字体（如等宽代码）优先，链接、朗读标记及段落样式留在原区间。
        for (range in text.spanStyles) if (range.item.fontFamily != null) {
            result.addStyle(SpanStyle(fontFamily = range.item.fontFamily), range.start, range.end)
        }
        return result.toAnnotatedString()
    }

    fun applyTo(text: Spannable, start: Int = 0, end: Int = text.length, hint: FontLanguage? = null) {
        val fragment = if (start == 0 && end == text.length) text else text.subSequence(start, end)
        for (run in runs(fragment, hint)) {
            val span = if (systemOnly) LocaleSpan(java.util.Locale.forLanguageTag(run.language.tag))
                else LanguageTypefaceSpan(this[run.language].typeface, run.language)
            text.setSpan(span, start + run.start, start + run.end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    companion object {
        fun uniform(face: Typeface) = FontFace(face).let { LanguageFontFaces(it, it, it) }
    }
}

private val locales = FontLanguage.entries.associateWith { LocaleList(Locale(it.tag)) }
private class LanguageTypefaceSpan(private val face: Typeface, language: FontLanguage) : MetricAffectingSpan() {
    private val locale = java.util.Locale.forLanguageTag(language.tag)
    override fun updateMeasureState(paint: TextPaint) {
        paint.typeface = Typeface.create(face, paint.typeface?.style ?: Typeface.NORMAL)
        paint.textLocale = locale
    }
    override fun updateDrawState(paint: TextPaint) = updateMeasureState(paint)
}

internal val LocalInterfaceFonts = staticCompositionLocalOf { LanguageFonts() }
internal val LocalInterfaceFaces = staticCompositionLocalOf { LanguageFontFaces.uniform(Typeface.DEFAULT) }

@Composable internal fun rememberLanguageFaces(fonts: LanguageFonts, inherited: LanguageFontFaces? = null): LanguageFontFaces {
    @Composable fun face(language: FontLanguage): FontFace =
        fonts[language]?.let { rememberFontFace(it) } ?: inherited?.get(language) ?: remember { FontFace(Typeface.DEFAULT) }
    return LanguageFontFaces(face(FontLanguage.Chinese), face(FontLanguage.Japanese), face(FontLanguage.English))
}
