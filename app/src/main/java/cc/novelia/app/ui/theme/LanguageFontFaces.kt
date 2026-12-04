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
import cc.novelia.app.reader.containsKanaOrEnglish
import cc.novelia.app.reader.fontRuns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class FontFace(val typeface: Typeface, val available: Boolean = true, val loading: Boolean = false,
    val appearance: FontAppearance = FontAppearance.Regular, val boldTypeface: Typeface? = null) {
    val family by lazy { if (isSystemDefault) FontFamily.Default else composeFamily() }
    val isSystemDefault get() = typeface == Typeface.DEFAULT && appearance == FontAppearance.Regular

    @Composable fun withAppearance(style: FontAppearance): FontFace = remember(this, style) {
        if (appearance == style) this else copy(appearance = style)
    }
}

@Composable internal fun rememberFontFace(choice: FontChoice, context: Context = LocalContext.current.applicationContext): FontFace {
    val revision by ReaderFontStore.revision.collectAsState()
    return key(context, choice, revision) {
        val initial = remember { ReaderFontStore.cached(context, choice)?.let { FontFace(it.regular, boldTypeface = it.bold) }
            ?: FontFace(Typeface.DEFAULT, loading = true) }
        val face by produceState(initial, context) {
            if (initial.loading) {
                val loaded = withContext(Dispatchers.IO) { ReaderFontStore.load(context, choice) }
                value = FontFace(loaded?.regular ?: Typeface.DEFAULT, available = loaded != null, boldTypeface = loaded?.bold)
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
    // 语言 span 会设置各自的固有字形。测量底稿不应把中文文件的粗斜体传给其他语言。
    val baseTypeface get() = if (chinese.typeface.style == Typeface.NORMAL) chinese.typeface else Typeface.DEFAULT
    val systemOnly get() = chinese.isSystemDefault && japanese.isSystemDefault && english.isSystemDefault

    fun spanStyle(language: FontLanguage) = SpanStyle(fontFamily = if (systemOnly) null else this[language].family, localeList = locales.getValue(language))

    fun runs(text: CharSequence, hint: FontLanguage?) = fontRuns(text, hint, cjkDisplayLanguage)

    fun needsInterfaceStyles(text: CharSequence, hint: FontLanguage? = null) = when {
        hint != null || !chinese.isSystemDefault || !japanese.isSystemDefault -> true
        english.isSystemDefault -> containsKana(text)
        else -> containsKanaOrEnglish(text)
    }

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

    fun applyTo(text: Spannable, start: Int = 0, end: Int = text.length, hint: FontLanguage? = null,
        emphasis: Int? = null) {
        val fragment = if (start == 0 && end == text.length) text else text.subSequence(start, end)
        for (run in runs(fragment, hint)) {
            val span = if (systemOnly) LocaleSpan(java.util.Locale.forLanguageTag(run.language.tag))
                else LanguageTypefaceSpan(this[run.language], run.language, emphasis)
            text.setSpan(span, start + run.start, start + run.end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    companion object {
        fun uniform(face: Typeface) = FontFace(face).let { LanguageFontFaces(it, it, it) }
    }
}

private val locales = FontLanguage.entries.associateWith { LocaleList(Locale(it.tag)) }
private class LanguageTypefaceSpan(private val face: FontFace, language: FontLanguage, private val emphasis: Int?) : MetricAffectingSpan() {
    private val locale = java.util.Locale.forLanguageTag(language.tag)
    override fun updateMeasureState(paint: TextPaint) {
        paint.typeface = face.nativeTypeface((emphasis ?: Typeface.NORMAL) or (paint.typeface?.style ?: Typeface.NORMAL))
        paint.textLocale = locale
    }
    override fun updateDrawState(paint: TextPaint) = updateMeasureState(paint)
}

internal val LocalInterfaceFonts = staticCompositionLocalOf { LanguageFonts() }
internal val LocalInterfaceFaces = staticCompositionLocalOf { LanguageFontFaces.uniform(Typeface.DEFAULT) }

@Composable internal fun rememberLanguageFaces(fonts: LanguageFonts, inherited: LanguageFontFaces? = null,
    context: Context = LocalContext.current.applicationContext): LanguageFontFaces {
    @Composable fun face(language: FontLanguage): FontFace {
        val parent = inherited?.get(language)
        val base = fonts[language]?.let { rememberFontFace(it, context) } ?: parent ?: remember { FontFace(Typeface.DEFAULT) }
        val appearance = fonts.styles?.get(language) ?: parent?.appearance ?: FontAppearance.Regular
        return base.withAppearance(appearance)
    }
    return LanguageFontFaces(face(FontLanguage.Chinese), face(FontLanguage.Japanese), face(FontLanguage.English))
}
