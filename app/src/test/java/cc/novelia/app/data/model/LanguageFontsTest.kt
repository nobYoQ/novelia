package cc.novelia.app.data.model

import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.webdav.*
import cc.novelia.app.files.epub.parseEpubChapter
import cc.novelia.app.reader.*
import org.junit.Assert.*
import org.junit.Test

class LanguageFontsTest {
    private val zh = FontChoice("serif")
    private val ja = FontChoice("sans-serif")
    private val en = FontChoice("monospace")
    private val fonts = LanguageFonts(zh, ja, en)

    @Test fun interfaceDefaultsAndRecommendationKeepIndependentLanguageStyles() {
        val defaults = appJson.decodeFromString<LanguageFonts>("{}").withInterfaceDefaults()
        assertEquals(FontChoice("nunito"), defaults.english)
        assertEquals(FontAppearance.Bold, defaults.styles?.english)
        assertNull(defaults.chinese)
        assertNull(defaults.japanese)
        assertEquals(fonts, fonts.withInterfaceDefaults())
        val system = LanguageFonts(english = FontChoice())
        assertEquals(system, system.withInterfaceDefaults())
        val regular = LanguageFonts().withStyle(FontLanguage.English, FontAppearance.Regular).withInterfaceDefaults()
        assertEquals(defaults.english, regular.english)
        assertEquals(FontAppearance.Regular, regular.styles?.english)
        val recommended = RecommendedFonts.fonts
        assertEquals(LanguageFontStyles(FontAppearance.Regular, FontAppearance.Regular, FontAppearance.Bold), recommended.styles)
        assertEquals(recommended, appJson.decodeFromString<LanguageFonts>(appJson.encodeToString(recommended)))
        assertTrue(recommended.valid)
        assertEquals("源泉圆体 TW", recommended.chinese?.shortLabel)
        assertEquals("源柔黑体", recommended.japanese?.shortLabel)
        assertEquals("Nunito", recommended.english?.shortLabel)
    }

    @Test fun oldBoldMigratesWithoutFreezingFontFamiliesAndCanBeDisabledPerLanguage() {
        val old = appJson.decodeFromString<ReaderSettings>("""{"weight":true,"languageFonts":{"japanese":{"family":"serif"}}}""")
        val migrated = old.readingFonts
        assertEquals(zh, migrated.japanese)
        assertNull(migrated.chinese)
        for (language in FontLanguage.entries) assertEquals(FontAppearance.Bold, migrated.styles?.get(language))
        val edited = old.withFonts(migrated.withStyle(FontLanguage.Chinese, FontAppearance.Regular)
            .withStyle(FontLanguage.English, FontAppearance.Italic))
        assertFalse(edited.weight)
        assertEquals(FontAppearance.Bold, edited.readingFonts.styles?.japanese)
        assertEquals(edited.readingFonts, appJson.decodeFromString<ReaderSettings>(appJson.encodeToString(edited)).readingFonts)
        assertEquals(edited.readingFonts, edited.withEInkMode(true).withEInkMode(false).readingFonts)
        val night = edited.copy(nightReading = true)
        val changed = night.withReadingAppearance(night.readingAppearance().withFonts(
            edited.readingFonts.withStyle(FontLanguage.English, FontAppearance.BoldItalic)))
        assertEquals(FontAppearance.BoldItalic, changed.readingAppearance().readingFonts.styles?.english)
        assertEquals(FontAppearance.Italic, changed.copy(nightReading = false).readingFonts.styles?.english)
        val oldNight = edited.copy(nightReading = true, nightPreset = ReaderNightPreset(weight = true))
        assertEquals(FontAppearance.Bold, oldNight.readingAppearance().readingFonts.styles?.english)
    }

    @Test fun mixedTextUsesSourceLanguageAndKeepsUtf16Offsets() {
        val text = "京都 Android 12。かな京都。𠮷é"
        fun fragments(hint: FontLanguage?) = fontRuns(text, hint).map { text.substring(it.start, it.end) to it.language }
        assertEquals(listOf("京都 " to FontLanguage.Chinese, "Android 12" to FontLanguage.English,
            "。" to FontLanguage.Chinese, "かな" to FontLanguage.Japanese, "京都。𠮷" to FontLanguage.Chinese,
            "é" to FontLanguage.English), fragments(null))
        assertEquals(FontLanguage.Japanese, fragments(FontLanguage.Japanese).first().second)
        assertEquals(FontLanguage.Chinese, fontRuns("京都", FontLanguage.Chinese).single().language)
    }

    @Test fun pairedBracketsFollowTheirContentsAcrossLanguageBoundaries() {
        val title = "[v0.4.4] Novelia-面向绿站的原生安卓app"
        assertEquals(listOf("[v0.4.4] Novelia-" to FontLanguage.English, "面向绿站的原生安卓" to FontLanguage.Chinese,
            "app" to FontLanguage.English), fontRuns(title).map { title.substring(it.start, it.end) to it.language })

        fun check(text: String, expected: List<FontLanguage>, display: FontLanguage? = null) {
            val runs = fontRuns(text, cjkDisplayLanguage = display)
            val delimiters = text.indices.filter { text[it] in "()[]{}（）" }
            assertEquals(text, expected, delimiters.map { i -> runs.single { i in it.start until it.end }.language })
        }
        val en = FontLanguage.English
        val zh = FontLanguage.Chinese
        val ja = FontLanguage.Japanese
        check("A(𠮷[42]文)", listOf(zh, en, en, zh))
        check("中文[ ({42}) ]", List(6) { en })
        check("中文[ かな ]", listOf(ja, ja))
        check("中文[ かな ]", listOf(zh, zh), display = zh)
        check("A（ABC）", listOf(zh, zh))
        check("A[] 字[！]", listOf(en, en, zh, zh))
        check("中文[v0\n]", listOf(zh, zh))
        check("中[v0)}", listOf(zh, en, en))
    }

    @Test fun chineseReviewsOnlyUseJapaneseForRecognizableJapaneseWords() {
        val before = "死也永远是好朋友（物理）：超时空辉夜姬同人，"
        val after = "，最新章感觉总算要开始重力展开了（？）"
        fun check(vararg expected: Pair<String, FontLanguage>) {
            val text = expected.joinToString("") { it.first }
            for (hint in listOf(null, FontLanguage.Chinese)) {
                val actual = fontRuns(text, hint).map { text.substring(it.start, it.end) to it.language }
                assertEquals(expected.toList(), actual)
            }
        }
        check(before to FontLanguage.Chinese, "曇らせ" to FontLanguage.Japanese, after to FontLanguage.Chinese)
        check("今天" to FontLanguage.Chinese, "かな" to FontLanguage.Japanese, "明天" to FontLanguage.Chinese)
        check("我喜欢" to FontLanguage.Chinese, "食べる" to FontLanguage.Japanese, "这个词。" to FontLanguage.Chinese)
        check("「" to FontLanguage.Chinese, "そこに彼女はいた" to FontLanguage.Japanese, "」" to FontLanguage.Chinese)
        check("推荐：" to FontLanguage.Chinese, "ゲーム" to FontLanguage.Japanese, "、" to FontLanguage.Chinese,
            "ｶﾞｰﾄﾞ" to FontLanguage.Japanese, "。" to FontLanguage.Chinese)
        check("书名（" to FontLanguage.Chinese, "𠮷らせ" to FontLanguage.Japanese, "），京都。" to FontLanguage.Chinese)
        assertEquals(FontLanguage.Japanese, fontRuns("京都", FontLanguage.Japanese).single().language)
    }

    @Test fun monoLanguageEpubPreservesInheritedLanguageInAnUnpairedParagraph() {
        val chapter = parseEpubChapter("c", """<html lang="ja"><body><p>京都</p><p lang="zh-Hant">京都</p></body></html>""",
            null, image = { null })!!
        assertEquals(mapOf(0 to FontLanguage.Japanese, 1 to FontLanguage.Chinese), chapter.readingContent.languages)
        val parts = projectParagraphs(chapter.toReaderChapter(), ReaderSettings()).flatMap { it.parts }
        assertEquals(listOf(FontLanguage.Japanese, FontLanguage.Chinese), parts.map { it.fontLanguage })
    }

    @Test fun singleLanguageDisplayOverridesBothTheParagraphLanguageAndKana() {
        val text = "二〇一六年，某日。她说「かな」。ABC"
        for (language in listOf(FontLanguage.Chinese, FontLanguage.Japanese)) {
            for (source in listOf(null, FontLanguage.Chinese, FontLanguage.Japanese, FontLanguage.English)) {
                val runs = fontRuns(text, source, cjkDisplayLanguage = language)
                for (index in text.indices) {
                    val expected = if (index >= text.indexOf("ABC")) FontLanguage.English else language
                    assertEquals(expected, runs.single { index in it.start until it.end }.language)
                }
            }
        }
    }

    @Test fun oldSelectionsAndNewOverridesSurviveModeChangesAndBackup() {
        val old = appJson.decodeFromString<ReaderSettings>("""{"fontFamily":"serif"}""")
        assertEquals(LanguageFonts(zh, zh, zh), old.readingFonts)
        val ordinary = old.withFonts(fonts)
        val eink = ordinary.withEInkMode(true).withFonts(fonts.copy(english = null))
        assertEquals(fonts, eink.withEInkMode(false).readingFonts)
        assertNull(eink.withEInkMode(false).withEInkMode(true).readingFonts.english)
        val night = ordinary.copy(nightReading = true)
        val edited = night.withReadingAppearance(night.readingAppearance().withFonts(fonts.copy(japanese = en)))
        assertEquals(en, edited.readingAppearance().readingFonts.japanese)
        assertEquals(ja, edited.copy(nightReading = false).readingFonts.japanese)
        val state = LibraryState(interfaceFonts = fonts, reader = edited)
        val restored = appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(SettingsBackup.serializer(), state.settingsBackup()))
        restored.requireValid()
        assertEquals(fonts, restored.applyTo(LibraryState()).interfaceFonts)
        assertEquals(edited, restored.reader)
    }

    @Test fun webDavKeepsLocalLanguageFontsInAllModes() {
        fun settings(f: LanguageFonts) = ReaderSettings().withFonts(f).copy(
            nightPreset = ReaderNightPreset(fontFamily = "system", languageFonts = f)).withEInkMode(true)
        val local = LibraryState(interfaceFonts = fonts, reader = settings(fonts))
        val other = LanguageFonts(en, zh, ja)
        val remote = LibraryState(interfaceFonts = other, reader = settings(other))
        for (device in listOf(false, true)) {
            val projection = WebDavProjection.library(remote, setOf(SyncDomain.SETTINGS), includeDevicePreferences = device)
            assertFalse(projection.toString().contains("languageFonts"))
            assertFalse(projection.toString().contains("interfaceFonts"))
            val docs = SyncReplica(deviceId = "remote").track(emptyMap(), projection).bind("dataset").documents
            val result = WebDavProjection.applyLibrary(local, docs, setOf(SyncDomain.SETTINGS), includeDevicePreferences = device)
            assertEquals(fonts, result.interfaceFonts)
            for (mode in result.reader.modeConfigurations()) {
                assertEquals(fonts, mode.readingFonts)
                assertEquals(fonts, mode.nightPreset.languageFonts)
            }
        }
    }
}
