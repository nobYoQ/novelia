package cc.novelia.app.ui.shelf

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.NoveliaTheme
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HistoryLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun largeTextOnNarrowEInkScreenKeepsSelectionControlsAndProgressAccessible() {
        val book = BookCard(BookRef("local", "narrow"), "开往海边的夏日列车")
        val record = HistoryRecord(book, "18", "第 18 章 · 无人车站", null)
        var deleted = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                NoveliaTheme("monochrome", eInk = true) {
                    var checked by remember { mutableStateOf(true) }
                    Column(Modifier.width(320.dp)) {
                        HistorySelectionBar(if (checked) 1 else 0, checked, { checked = !checked }, { deleted = true })
                        HistoryBookRow(record, HistoryTimes("今天", "21:36", null, false), true,
                            {}, {}, {}, true, false, null, avoidEdgeToolbar = true,
                            checked = checked, onSelect = { checked = !checked })
                    }
                }
            }
        }
        val count = compose.onNodeWithText("已选 1 本").assertIsDisplayed().getUnclippedBoundsInRoot()
        val clear = compose.onNodeWithContentDescription("取消全选").assertIsDisplayed()
        assertTrue(count.right <= clear.getUnclippedBoundsInRoot().left)
        val title = compose.onNodeWithText(book.title, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val read = compose.onNodeWithText("读到", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(read.top >= title.bottom && read.left < title.left)
        compose.onNodeWithText("21:36 读过", useUnmergedTree = true).assertIsDisplayed()
        clear.performClick()
        compose.onNodeWithContentDescription("删除").assertIsNotEnabled()
        compose.onNodeWithContentDescription("全选").performClick()
        compose.onNodeWithContentDescription("删除").assertIsEnabled().performClick()
        compose.runOnIdle { assertTrue(deleted) }
    }

    @Test fun cloudPagesKeepRefreshRetryAndNavigationWithoutLocalSelection() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.of(2026, 12, 25)
        val calendar = HistoryCalendar(zone, today)
        val records = List(21) { i ->
            val latest = if (i == 0) null else TocItem(titleZh = "第 3 章 · 山谷", chapterId = "last")
            HistoryRecord(BookCard(BookRef("syosetu", "test-$i"), "山间旅行 · ${i + 1}", latestChapter = latest),
                "current", "第 1 章 · 启程", today.minusDays(i / 3L).atTime(19, 0).atZone(zone).toEpochSecond())
        }
        var refresh = 0
        var retry = 0
        compose.setContent {
            NoveliaTheme("light", reducedMotion = true) {
                var page by remember { mutableIntStateOf(0) }
                val rows = if (page == 0) records.take(20) else records.takeLast(1)
                key(page) {
                    CloudHistoryList(rememberLazyListState(), calendar, rows, page, 2, { page = it }, { refresh++ }) {
                        record, times, first ->
                        HistoryBookRow(record, times, first, {}, {}, {}, true, false, { retry++ })
                    }
                }
            }
        }
        compose.onNodeWithText("刷新历史").performClick()
        compose.onNodeWithText("目录未获取 · 重试").performClick()
        compose.runOnIdle { assertEquals(1, refresh); assertEquals(1, retry) }
        compose.onNodeWithText("今天").assertIsDisplayed()
        compose.onNodeWithText("山间旅行 · 1").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasContentDescription("下一页"))
        compose.onNodeWithContentDescription("下一页").performClick()
        compose.onNodeWithText("山间旅行 · 21").assertIsDisplayed()
        compose.onNodeWithText("12月19日").assertIsDisplayed()
        compose.onNodeWithContentDescription("展开页码跳转").assertIsDisplayed()
        saveTestScreenshot("history-cloud-page.png")
        compose.onNodeWithContentDescription("上一页").performClick()
        compose.onNodeWithText("山间旅行 · 1").assertIsDisplayed()
    }
}
