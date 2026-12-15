package cc.novelia.app.ui.settings

import cc.novelia.app.data.model.ReaderSettings
import org.junit.Assert.*
import org.junit.Test

class SettingsSearchTest {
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

    @Test fun indexCoversAllSectionsAndOnlyShowsApplicableBookControls() {
        assertEquals(settingsIndex.size, settingsIndex.distinctBy { it.key }.size)
        assertEquals(SettingsSection.entries.toSet(), findSettings("").map { it.section }.toSet())
        assertTrue(findSettings("", readerOnly = true).all { it.tab != null })
        assertTrue(findSettings("文字替换").isEmpty())
        assertEquals("replace", findSettings("文字替换", readerOnly = true, replacements = true).single().key)
        assertEquals("unlisted", findSettings("目录之外", unlisted = true).single().key)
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
