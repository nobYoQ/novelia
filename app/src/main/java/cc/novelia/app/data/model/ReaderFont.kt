package cc.novelia.app.data.model

import kotlinx.serialization.Serializable

/** 文件按内容摘要保存在本机，设置和备份中不保存外部 URI 或绝对路径。 */
@Serializable data class ReaderCustomFont(val id: String, val name: String) {
    val valid get() = id.matches(Regex("[0-9a-f]{64}")) && name.isNotBlank() &&
        name.length <= 160 && name.none(Char::isISOControl)
}

val READER_FONT_FAMILIES = listOf("system", "sans-serif", "serif", "monospace", "nunito", "custom")
val READER_FONT_LABELS = listOf("系统默认", "无衬线", "衬线", "等宽", "Nunito", "自定义")

val ReaderSettings.validFont: Boolean
    get() = (languageFonts?.valid != false) && fontFamily in READER_FONT_FAMILIES && (customFont == null || customFont.valid) &&
        (fontFamily != "custom" || customFont != null)

val ReaderSettings.resolvedFontFamily: String
    get() = fontFamily.takeIf { it in READER_FONT_FAMILIES && (it != "custom" || customFont?.valid == true) } ?: "system"

val ReaderSettings.fontLabel: String
    get() = if(resolvedFontFamily == "custom") customFont!!.name else READER_FONT_LABELS[READER_FONT_FAMILIES.indexOf(resolvedFontFamily)]

enum class FontLanguage(val label: String, val tag: String, val sample: String) {
    Chinese("中文", "zh", "中文预览"),
    Japanese("日文", "ja", "日本語プレビュー"),
    English("英文", "en", "English Preview"),
}

@Serializable data class FontChoice(val family: String = "system", val custom: ReaderCustomFont? = null) {
    val valid get() = family in READER_FONT_FAMILIES && (custom == null || custom.valid) && (family != "custom" || custom != null)
    val label get() = if (family == "custom" && custom != null) custom.name
        else READER_FONT_LABELS.getOrElse(READER_FONT_FAMILIES.indexOf(family)) { "系统默认" }
}

enum class FontAppearance(val label: String) {
    Regular("常规"), Bold("粗体"), Italic("斜体"), BoldItalic("粗斜体")
}

/** 字体和字形可独立继承。空字形在阅读器中跟随界面，在界面中保留原有排版。 */
@Serializable data class LanguageFontStyles(val chinese: FontAppearance? = null, val japanese: FontAppearance? = null,
    val english: FontAppearance? = null) {
    operator fun get(language: FontLanguage) = when (language) {
        FontLanguage.Chinese -> chinese
        FontLanguage.Japanese -> japanese
        FontLanguage.English -> english
    }
    fun with(language: FontLanguage, style: FontAppearance?) = when (language) {
        FontLanguage.Chinese -> copy(chinese = style)
        FontLanguage.Japanese -> copy(japanese = style)
        FontLanguage.English -> copy(english = style)
    }
}

@Serializable data class LanguageFonts(val chinese: FontChoice? = null, val japanese: FontChoice? = null,
    val english: FontChoice? = null, val styles: LanguageFontStyles? = null) {
    val valid get() = FontLanguage.entries.all { this[it]?.valid != false }
    operator fun get(language: FontLanguage) = when (language) {
        FontLanguage.Chinese -> chinese
        FontLanguage.Japanese -> japanese
        FontLanguage.English -> english
    }
    fun with(language: FontLanguage, choice: FontChoice?) = when (language) {
        FontLanguage.Chinese -> copy(chinese = choice)
        FontLanguage.Japanese -> copy(japanese = choice)
        FontLanguage.English -> copy(english = choice)
    }
    fun withStyle(language: FontLanguage, style: FontAppearance?) =
        copy(styles = (styles ?: LanguageFontStyles()).with(language, style).takeUnless { it == LanguageFontStyles() })
}

/** 界面未选英文字体时使用内置 Nunito。已有字体或明确选过的字形分别保留。 */
internal fun LanguageFonts.withInterfaceDefaults(): LanguageFonts {
    val resolved = if (english == null) copy(english = FontChoice("nunito")) else this
    return if (resolved.english?.family == "nunito" && styles?.english == null)
        resolved.withStyle(FontLanguage.English, FontAppearance.Bold) else resolved
}

val ReaderSettings.readingFonts: LanguageFonts get() {
    val legacy = FontChoice(resolvedFontFamily, customFont.takeIf { resolvedFontFamily == "custom" }).takeIf { it.family != "system" }
    val fonts = languageFonts ?: LanguageFonts(legacy, legacy, legacy)
    return if (weight && fonts.styles == null) fonts.copy(styles = LanguageFontStyles(
        FontAppearance.Bold, FontAppearance.Bold, FontAppearance.Bold)) else fonts
}

fun ReaderSettings.withFonts(fonts: LanguageFonts): ReaderSettings {
    val primary = fonts.chinese ?: FontChoice()
    return copy(languageFonts = fonts, fontFamily = primary.family, customFont = primary.custom, weight = false)
}

fun LanguageFonts.summary(inherited: String): String {
    val labels = FontLanguage.entries.map { lang ->
        listOfNotNull(this[lang]?.label ?: inherited, styles?.get(lang)?.label).joinToString(" · ")
    }
    return if (labels.distinct().size == 1) labels.first()
        else FontLanguage.entries.joinToString(" · ") { it.label + " " + labels[it.ordinal] }
}
