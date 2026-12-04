package cc.novelia.app.data.model

import kotlinx.serialization.Serializable

/** 文件按内容摘要保存在本机，设置和备份中不保存外部 URI 或绝对路径。 */
@Serializable data class ReaderCustomFont(val id: String, val name: String) {
    val valid get() = id.matches(Regex("[0-9a-f]{64}")) && name.isNotBlank() &&
        name.length <= 160 && name.none(Char::isISOControl)
}

val READER_FONT_FAMILIES = listOf("system", "sans-serif", "serif", "monospace", "custom")
val READER_FONT_LABELS = listOf("系统默认", "无衬线", "衬线", "等宽", "自定义")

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

/** 空项在阅读器中跟随界面，在界面中跟随系统。 */
@Serializable data class LanguageFonts(val chinese: FontChoice? = null, val japanese: FontChoice? = null, val english: FontChoice? = null) {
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
}

val ReaderSettings.readingFonts: LanguageFonts get() {
    languageFonts?.let { return it }
    val legacy = FontChoice(resolvedFontFamily, customFont.takeIf { resolvedFontFamily == "custom" }).takeIf { it.family != "system" }
    return LanguageFonts(legacy, legacy, legacy)
}

fun ReaderSettings.withFonts(fonts: LanguageFonts): ReaderSettings {
    val primary = fonts.chinese ?: FontChoice()
    return copy(languageFonts = fonts, fontFamily = primary.family, customFont = primary.custom)
}

fun LanguageFonts.summary(inherited: String): String {
    val labels = FontLanguage.entries.map { this[it]?.label ?: inherited }
    return if (labels.distinct().size == 1) labels.first()
        else FontLanguage.entries.joinToString(" · ") { it.label + " " + labels[it.ordinal] }
}
