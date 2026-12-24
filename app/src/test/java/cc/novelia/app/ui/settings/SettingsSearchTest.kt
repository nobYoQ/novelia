package cc.novelia.app.ui.settings

import cc.novelia.app.data.model.ReaderSettings
import org.junit.Assert.*
import org.junit.Test

class SettingsSearchTest {
    @Test fun recentSettingsKeepThreeDistinctGlobalControlsInMostRecentOrder() {
        val keys = listOf("retired-key", "speed", "speed", BOOK_SCOPE_KEY, "replace", "unlisted", "reading-order",
            "reader-status", "status", "theme", "volume")
        val recent = recentSettingTargets(keys)
        assertEquals(listOf("speed", "reader-status", "theme"), recent.map { it.key })
        assertEquals("speech", recent.first().group)
        assertTrue(recentSettingTargets(emptyList()).isEmpty())
        assertEquals("night", recentSettingTargets(listOf("font-size")).single().destination(ReaderSettings(nightReading = true)))
    }

    @Test fun aliasesAndFuzzySearchRankSpecificControlsFirst() {
        for((query, key) in mapOf("墨水屏" to "eink", "语速" to "speed", "坚果云" to "webdav",
            "wEb DaV" to "webdav", "字体大小" to "font-size", "动画" to "motion", "记搜页" to "saved-page")) {
            assertEquals(query, key, findSettings(query).first().key)
        }
        assertEquals("speed", findSettings("TTS 速度").single().key)
        assertEquals("auto-refresh-translations", findSettings("原站译文更新").single().key)
        assertEquals(0, findSettings("自动刷新译文", readerOnly = true).single().tab)
        assertTrue(findSettings("!").isEmpty())
    }

    @Test fun applicationSearchUnderstandsVisibleOptionsAndCommonNamesAcrossSections() {
        for((query, key) in mapOf(
            "文字转语音" to "engine", "通知权限" to "notifications", "贴纸集" to "sticker",
            "黑白" to "theme", "毛玻璃" to "custom", "悬浮球" to "edge", "剪切板" to "clipboard",
            "完整封面" to "grid", "书架 3 列" to "columns", "追更" to "updates", "下载并发" to "concurrent",
            "切换线路" to "book-source", "导出日志" to "network-diagnostics", "检查更新" to "app-updates",
            "keystore" to "login-protection", "登录失败" to "login-protection",
            "拉黑" to "blocked", "关闭评论" to "comments", "标签数量上限" to "limit", "导出标签库" to "transfer",
            "清缓存" to "cache", "按书清理" to "chapters", "换机" to "backup", "备份设置" to "export",
        )) assertEquals(query, key, findSettings(query).firstOrNull()?.key)
    }

    @Test fun bothSearchEntriesFindReaderControlsByTheirOptionsAndAliases() {
        for((query, key) in mapOf(
            "日中对照" to "language", "翻译引擎" to "translation", "多译文" to "parallel",
            "简转繁" to "traditional", "正文字体" to "font", "字体颜色" to "reader-theme",
            "段落间距" to "paragraph", "夜间阅读" to "night", "上下滑动" to "pagination",
            "从右到左" to "direction", "双页" to "dual", "半行" to "partial", "九宫格" to "tap", "实体键翻页" to "volume",
            "横屏" to "orientation", "不熄屏" to "awake", "自动亮度" to "brightness",
            "最低亮度" to "brightness", "本章页码" to "bars", "进度滑条" to "progress",
            "振假名" to "ruby", "EPUB 脚注" to "note", "删除线" to "styles", "人物简介" to "reference-marks",
            "预加载" to "prefetch", "左右留白" to "margin-x", "空两格" to "indent",
            "听书倍速" to "speed", "不限时" to "sleep", "自动续章" to "continue",
        )) {
            assertEquals(query, key, findSettings(query).firstOrNull()?.key)
            assertEquals(query, key, findSettings(query, readerOnly = true).firstOrNull()?.key)
        }
    }

    @Test fun fuzzyAliasesKeepWordBoundariesAndCombineWithCategories() {
        assertEquals("speed", findSettings("ＴＴＳ　倍速").single().key)
        assertEquals("font-size", findSettings("字大小").first().key)
        assertEquals("prefetch-wifi", findSettings("wi-fi\t离线").single().key)
        assertEquals("margin-y", findSettings("排版 上下留白").single().key)
        assertEquals("reader-eink", findSettings("e-ink", readerOnly = true).first().key)
        assertTrue(findSettings("悬浮球", readerOnly = true).isEmpty())
        assertTrue(findSettings("毛玻璃 语速").isEmpty())
        // “墨水屏”和“水墨屏”是两个独立别名。
        assertTrue(findSettings("屏水").isEmpty())
        assertTrue(findSettings("墨水墨").isEmpty())
    }

    @Test fun indexCoversAllSectionsAndOnlyShowsApplicableBookControls() {
        assertEquals(settingsIndex.size, settingsIndex.distinctBy { it.key }.size)
        assertEquals(SettingsSection.entries.toSet(), findSettings("").map { it.section }.toSet())
        assertTrue(findSettings("", readerOnly = true).all { it.tab != null })
        assertTrue(findSettings("单书设置").isEmpty())
        assertTrue(findSettings("单书设置", readerOnly = true).isEmpty())
        assertEquals(BOOK_SCOPE_KEY, findSettings("单书设置", readerOnly = true, bookOpen = true).single().key)
        assertTrue(findSettings("文字替换").isEmpty())
        assertEquals("replace", findSettings("文字替换", readerOnly = true, replacements = true).single().key)
        assertEquals("unlisted", findSettings("目录之外", unlisted = true).single().key)
        assertTrue(findSettings("替换规则", readerOnly = true).isEmpty())
        assertEquals("replace", findSettings("替换规则", readerOnly = true, replacements = true).single().key)
        assertTrue(findSettings("EPUB 目录").isEmpty())
        assertEquals("unlisted", findSettings("正文续页", unlisted = true).single().key)
        assertEquals("reading-order", findSettings("目录排序", readingOrder = true).single().key)
    }

    @Test fun unavailableOptionsExplainWhichControlToUseWithoutChangingModes() {
        val reader = ReaderSettings(paginationMode = "scroll", nightReading = true, prefetchChapters = 0)
        fun target(key: String) = settingsIndex.single { it.key == key }.destination(reader)
        assertEquals("night", target("font-size"))
        assertEquals("pagination", target("dual-width"))
        assertEquals("prefetch", target("prefetch-wifi"))
        assertEquals("speed", target("speed"))
        for(item in settingsIndex) {
            val destination = settingsIndex.single { it.key == item.destination(reader) }
            assertEquals(item.tab, destination.tab)
            assertEquals(item.group, destination.group)
        }
    }
}
