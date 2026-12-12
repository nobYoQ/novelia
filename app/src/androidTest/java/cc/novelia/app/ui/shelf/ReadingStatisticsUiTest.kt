package cc.novelia.app.ui.shelf

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.material3.SnackbarHostState
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.ui.navigation.AppController
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cc.novelia.app.data.model.*
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import cc.novelia.app.ui.saveTestScreenshot
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReadingStatisticsUiTest {
    @get:Rule val compose = createComposeRule()
    private val today = LocalDate.now()
    private fun records(): ReadingStatistics {
        fun timed(name: String, minutes: Long, listen: Long, slot: Int) = ReadingTimeEntry(
            name, minutes * 60_000, listen * 60_000, List(4) { if(it == slot) minutes * 60_000 else 0L })
        val entries = (0L..minOf(35L, today.dayOfYear - 1L)).associate { n ->
            today.minusDays(n).toString() to mapOf("a" to timed("山间的旅人", 10 + n * 11 % 57, 5, (n % 4).toInt()))
        }.toMutableMap()
        entries[today.toString()] = mapOf("a" to timed("山间的旅人", 25, 10, 2), "b" to timed("星空下的图书馆", 15, 0, 3))
        entries[today.minusYears(1).toString()] = mapOf("old" to ReadingTimeEntry("旧年往事", 3_600_000))
        return ReadingStatistics(days = entries, finished = mapOf(today.toString() to mapOf("b" to "星空下的图书馆")), goalMinutes = 30)
    }

    private fun showRecords() {
        var stats by mutableStateOf(records())
        compose.setContent { NoveliaTheme("light") { AppInteractionMode(false, true) {
            ReadingStatisticsView(stats, false, null, {}, {}, { stats = stats.cleared() },
                onGoal = { stats = stats.withGoal(it) }, inProgress = 4)
        } } }
    }

    private fun reveal(tag: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("reading-statistics-list").performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag).performScrollTo()
    }

    @Test fun goalIsEditableAndTurningItOffKeepsReadingTime() {
        showRecords()
        compose.onNodeWithText("今日已达标", substring = true).assertIsDisplayed()
        saveTestScreenshot("reading-overview-goal.png")
        compose.onNodeWithTag("reading-goal-edit").performClick()
        compose.onNodeWithTag("reading-goal-input").performTextReplacement("1441")
        compose.onNodeWithText("保存目标").assertIsNotEnabled()
        compose.onNodeWithTag("reading-goal-input").performTextReplacement("60")
        compose.onNodeWithText("保存目标").performClick()
        compose.onNodeWithText("还差 20 分钟", substring = true).assertExists()
        compose.onNodeWithTag("reading-goal-edit").performClick()
        compose.onNodeWithText("关闭目标").performScrollTo().performClick()
        compose.onNodeWithTag("reading-goal-progress").assertDoesNotExist()
        compose.onNodeWithTag("reading-statistics-today").assertContentDescriptionEquals("今日 · 40 分钟")
    }

    @Test fun calendarDayShowsBooksModesAndCompletionsAndReturnsToToday() {
        showRecords()
        compose.onNodeWithText("本月读完 1 本", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("星空下的图书馆").assertIsDisplayed()
        compose.onNodeWithText("关闭").performClick()
        val list = compose.onNodeWithTag("reading-statistics-list")
        list.performScrollToNode(hasContentDescription("日历"))
        compose.onNodeWithContentDescription("日历").performScrollTo().performClick()
        compose.onNodeWithText("按月").assertIsSelected()
        reveal("reading-trend-calendar")
        list.performScrollToIndex(1)
        saveTestScreenshot("reading-calendar-month.png")
        compose.onNodeWithTag("reading-day-open").assertDoesNotExist()
        val cell = compose.onNodeWithContentDescription("${today.monthValue} 月 ${today.dayOfMonth} 日，40 分钟")
        cell.performScrollTo().assertIsNotSelected().performClick()
        cell.assertIsSelected()
        compose.onNodeWithTag("reading-day-details").assertDoesNotExist()
        compose.onNodeWithTag("reading-calendar-selection").performScrollTo().assertTextEquals("${today.monthValue}/${today.dayOfMonth} · 40分钟")
        saveTestScreenshot("reading-calendar-selected.png")
        cell.performScrollTo().performClick()
        compose.onNodeWithTag("reading-day-details").assertIsDisplayed()
        compose.onNodeWithText("当天读完").assertExists()
        compose.onNodeWithText("阅读 15 分钟 · 听书 10 分钟").assertExists()
        saveTestScreenshot("reading-calendar-day.png")
        compose.onNodeWithContentDescription("后一天").assertIsNotEnabled()
        compose.onNodeWithContentDescription("前一天").performClick()
        compose.onNodeWithText("昨天", substring = true).assertExists()
        compose.onNodeWithContentDescription("关闭明细").performClick()
        list.performScrollToNode(hasContentDescription("上个月"))
        compose.onNodeWithContentDescription("上个月").performScrollTo().performClick()
        list.performScrollToNode(hasText("回到今天"))
        compose.onNodeWithText("回到今天").performScrollTo().performClick()
        cell.assertIsNotSelected()
        compose.onNodeWithTag("reading-calendar-selection").assertDoesNotExist()
        reveal("reading-habits")
        saveTestScreenshot("reading-habits.png")
    }

    @Test fun weeklyCalendarOpensAnEmptyDayOnlyAfterItIsSelected() {
        val stats = ReadingStatistics(days = mapOf(today.toString() to mapOf("a" to ReadingTimeEntry("旅人", 60_000))),
            finished = mapOf(today.minusDays(2).toString() to mapOf("b" to "旧书")))
        compose.setContent { NoveliaTheme("light") { ReadingStatisticsView(stats, false, null, {}, {}, {}) } }
        compose.onNodeWithTag("reading-statistics-list").performScrollToNode(hasContentDescription("日历"))
        compose.onNodeWithContentDescription("日历").performScrollTo().performClick()
        compose.onNodeWithText("近七天").performScrollTo().performClick()
        val yesterday = today.minusDays(1)
        val cell = compose.onNodeWithContentDescription("${yesterday.monthValue} 月 ${yesterday.dayOfMonth} 日，0 分钟")
        cell.performScrollTo().assertIsNotSelected().performClick()
        cell.assertIsSelected()
        compose.onNodeWithTag("reading-day-details").assertDoesNotExist()
        compose.onNodeWithTag("reading-calendar-selection").assertTextEquals("${yesterday.monthValue}/${yesterday.dayOfMonth} · 0分钟")
        cell.performClick()
        compose.onNodeWithText("这一天没有阅读记录").assertIsDisplayed()
        compose.onNodeWithContentDescription("关闭明细").performClick()
        cell.assertIsSelected()
        compose.onNodeWithText("按月").performScrollTo().performClick()
        compose.onNodeWithTag("reading-calendar-selection").assertDoesNotExist()
    }

    @Test fun todayOpensDetailsDirectlyAndAnEmptyDayHasNoPhantomReadingTime() {
        val current = LocalDate.now()
        val stats = ReadingStatistics(days = mapOf(current.toString() to mapOf("a" to ReadingTimeEntry("旅人", 60_000))),
            finished = mapOf(current.minusDays(2).toString() to mapOf("b" to "昨天之前的书")))
        compose.setContent { NoveliaTheme("light") { ReadingStatisticsView(stats, false, null, {}, {}, {}) } }
        compose.onNodeWithTag("reading-statistics-today").performClick()
        compose.onNodeWithTag("reading-day-details").assertIsDisplayed()
        saveTestScreenshot("reading-today-sheet.png")
        compose.onNodeWithContentDescription("前一天").performClick()
        compose.onNodeWithText("这一天没有阅读记录").assertIsDisplayed()
        compose.onNodeWithContentDescription("前一天").performClick()
        compose.onNodeWithText("昨天之前的书").assertIsDisplayed()
        compose.onNodeWithContentDescription("前一天").assertIsNotEnabled()
    }

    @Test fun annualReportSwitchesYearsAndScopesLegacyBreakdown() {
        showRecords()
        compose.onNodeWithTag("reading-year-open").performClick()
        compose.onNodeWithText("年度阅读报告").assertIsDisplayed()
        saveTestScreenshot("reading-annual.png")
        compose.onNodeWithContentDescription("上一个有记录的年份").performClick()
        compose.onNodeWithText("${today.year - 1} 年").assertIsDisplayed()
        compose.onNodeWithTag("reading-year-total").assertTextEquals("1 小时 0 分钟")
        val list = compose.onNodeWithTag("reading-year-list")
        list.performScrollToNode(hasText("未分类 1 小时 0 分钟"))
        list.performScrollToNode(hasText("旧年往事"))
        compose.onNodeWithContentDescription("下一个年份").performClick()
        compose.onNodeWithText("${today.year} 年").assertIsDisplayed()
    }

    @Test fun rankingNavigationPreservesTheBookKeyAndYearReportScope() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val previous = app.store.state.value.readingStatistics
        val stats = records()
        val key = "local/日记 1"
        val scoped = stats.copy(days = stats.days.mapValues { (_, books) -> books.mapKeys { if(it.key == "a") key else it.key } })
        try {
            app.store.update { it.copy(readingStatistics = scoped) }
            compose.setContent { NoveliaTheme("light") { AppInteractionMode(false, true) {
                val nav = rememberNavController()
                val scope = rememberCoroutineScope()
                val c = remember { AppController(app, nav, scope, SnackbarHostState()) }
                NavHost(nav, startDestination = "reading-stats") {
                    composable("reading-stats?book={book}") { ReadingStatisticsScreen(c, it.arguments?.getString("book")) }
                }
            } } }
            val list = compose.onNodeWithTag("reading-statistics-list")
            list.performScrollToNode(hasText("山间的旅人"))
            compose.onNodeWithText("山间的旅人").performScrollTo().performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("本书").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("reading-statistics-today").assertContentDescriptionEquals("今日 · 25 分钟")
            compose.onNodeWithTag("reading-goal-edit").assertDoesNotExist()
            compose.onNodeWithTag("reading-year-open").performClick()
            compose.onNodeWithText("本书年度报告").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("全部书籍").performClick()
            compose.onNodeWithTag("reading-statistics-today").assertContentDescriptionEquals("今日 · 40 分钟")
        } finally { app.store.update { it.copy(readingStatistics = previous) } }
    }

    @Test fun bookFilterPauseAndClearWorkWithoutChangingOtherLibraryData() {
        var stats by mutableStateOf(ReadingStatistics(days = mapOf(LocalDate.now().toString() to mapOf(
            "local/a" to ReadingTimeEntry("书 A", 60_000), "local/b" to ReadingTimeEntry("书 B", 120_000)))))
        compose.setContent { NoveliaTheme("light") { AppInteractionMode(false, true) {
            ReadingStatisticsView(stats, false, "local/a", {}, { stats = stats.withEnabled(it) }, { stats = stats.cleared() })
        } } }
        compose.onNodeWithTag("reading-statistics-today").assertContentDescriptionEquals("今日 · 1 分钟")
        compose.onNodeWithText("全部书籍").performClick()
        compose.onNodeWithTag("reading-statistics-today").assertContentDescriptionEquals("今日 · 3 分钟")
        compose.onNodeWithContentDescription("统计设置").performClick()
        compose.onNodeWithText("记录阅读时长").performScrollTo().performClick()
        compose.runOnIdle { assertFalse(stats.enabled); assertEquals(180_000L, stats.totalMillis) }
        compose.onNodeWithText("清空阅读统计").performScrollTo().performClick()
        compose.onNodeWithText("清空统计").performClick()
        compose.runOnIdle { assertTrue(stats.days.isEmpty()); assertEquals(2L, stats.revision) }
    }

    @Test fun trendsAndEmptyStateAdaptToDarkThemeAndLargeText() {
        val today = LocalDate.now()
        var stats by mutableStateOf(ReadingStatistics(days = (0L..6).associate { offset ->
            today.minusDays(offset).toString() to mapOf(
                "local/a" to ReadingTimeEntry("山间的旅人", (7 - offset) * 420_000),
                "local/b" to ReadingTimeEntry("星空下的图书馆", (offset + 1) * 120_000))
        }))
        var theme by mutableStateOf("light")
        var fontScale by mutableFloatStateOf(1f)
        var screenWidth by mutableStateOf(390.dp)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                NoveliaTheme(theme) { AppInteractionMode(false, true) {
                    Box(Modifier.width(screenWidth).fillMaxHeight()) {
                        ReadingStatisticsView(stats, false, null, {}, {}, {})
                    }
                } }
            }
        }
        compose.onNodeWithTag("reading-statistics-today").assertContentDescriptionEquals("今日 · 51 分钟")
        saveTestScreenshot("reading-statistics-overview.png")
        compose.onNodeWithTag("reading-statistics-list").performScrollToNode(hasTestTag("reading-statistics-week"))
        saveTestScreenshot("reading-statistics-trend.png")
        compose.runOnIdle { theme = "dark" }
        compose.waitForIdle()
        saveTestScreenshot("reading-statistics-dark.png")
        compose.runOnIdle {
            fontScale = 2f
            screenWidth = 320.dp
        }
        compose.waitForIdle()
        compose.onNodeWithTag("reading-statistics-list").performScrollToNode(hasTestTag("reading-statistics-week"))
        compose.onNodeWithContentDescription("柱状图").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithText("按月").assertIsDisplayed()
        for (label in listOf("柱状图", "折线图", "日历")) {
            compose.onNodeWithContentDescription(label).assertHasClickAction().assertIsDisplayed()
        }
        saveTestScreenshot("reading-statistics-large-text.png")
        compose.runOnIdle { stats = ReadingStatistics(enabled = false); fontScale = 1f; screenWidth = 390.dp }
        compose.onNodeWithTag("reading-statistics-list").performScrollToNode(hasText("还没有阅读时长"))
        compose.onNodeWithText("还没有阅读时长").assertIsDisplayed()
        compose.onNodeWithTag("reading-statistics-week").assertDoesNotExist()
        saveTestScreenshot("reading-statistics-empty.png")
    }

    @Test fun chartChoicesShareThePeriodAndRemainingBooksExpandSeparately() {
        val today = LocalDate.now()
        val previousMonth = today.withDayOfMonth(1).minusDays(1)
        val stats = ReadingStatistics(days = mapOf(today.toString() to (1..7).associate { "local/$it" to ReadingTimeEntry("作品 $it", it * 60_000L) },
            previousMonth.toString() to mapOf("local/7" to ReadingTimeEntry("作品 7", 3_600_000))))
        compose.setContent { NoveliaTheme("light") { ReadingStatisticsView(stats, false, null, {}, {}, {}) } }
        val list = compose.onNodeWithTag("reading-statistics-list")
        fun choose(label: String) { list.performScrollToNode(hasText(label)); compose.onNodeWithText(label).performClick() }
        choose("按月"); compose.onNodeWithContentDescription("折线图").performScrollTo().performClick()
        compose.onNodeWithText("按月").assertIsSelected()
        compose.onNodeWithContentDescription("折线图").assertIsSelected()
        list.performScrollToNode(hasTestTag("reading-trend-line"))
        list.performScrollToNode(hasContentDescription("上个月")); compose.onNodeWithContentDescription("上个月").performClick()
        compose.onNodeWithContentDescription("日历").performScrollTo().performClick()
        list.performScrollToNode(hasTestTag("reading-trend-calendar"))
        val lastDay = "${previousMonth.monthValue} 月 ${previousMonth.dayOfMonth} 日，1 小时 0 分钟"
        val lastCell = compose.onNodeWithContentDescription(lastDay)
        lastCell.performScrollTo().assertIsNotSelected().performClick()
        lastCell.assertIsSelected()
        compose.onNodeWithTag("reading-day-details").assertDoesNotExist()
        val neighbor = previousMonth.minusDays(1)
        val otherCell = compose.onNodeWithContentDescription("${neighbor.monthValue} 月 ${neighbor.dayOfMonth} 日，0 分钟")
        otherCell.performScrollTo().performClick()
        otherCell.assertIsSelected()
        lastCell.assertIsNotSelected()
        compose.onNodeWithTag("reading-day-details").assertDoesNotExist()
        lastCell.performClick()
        lastCell.assertIsSelected()
        otherCell.assertIsNotSelected()
        compose.onNodeWithTag("reading-day-details").assertDoesNotExist()
        lastCell.performClick()
        compose.onNodeWithTag("reading-day-details").assertIsDisplayed()
        compose.onNodeWithContentDescription("关闭明细").performClick()
        list.performScrollToNode(hasText("展开其他 2 本书")); compose.onNodeWithText("作品 1").assertDoesNotExist()
        choose("展开其他 2 本书"); list.performScrollToNode(hasText("作品 1"))
        choose("收起其他书籍"); choose("饼图")
        compose.onNodeWithText("饼图").assertIsSelected()
        list.performScrollToNode(hasTestTag("reading-book-pie"))
        saveTestScreenshot("reading-statistics-books.png")
        list.performScrollToNode(hasText("其他书籍"))
    }
}
