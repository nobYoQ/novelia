package cc.novelia.app.ui.shelf

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import cc.novelia.app.MainActivity
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.ReadingHistoryEntry
import cc.novelia.app.ui.saveTestScreenshot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class HistoryPagingTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as NoveliaApplication
    private val pagination get() = compose.onNodeWithTag("page-controls")
    private val previous get() = compose.onNodeWithContentDescription("上一页")
    private val next get() = compose.onNodeWithContentDescription("下一页")
    private val list get() = compose.onNodeWithTag("local-history-list")
    private fun title(entry: ReadingHistoryEntry) = compose.onNodeWithText(entry.bookTitle, useUnmergedTree = true)

    private fun assertPage(page: Int, pages: Int) {
        pagination.assertIsDisplayed()
        compose.onNodeWithContentDescription("第 $page 页").assertIsSelected()
        compose.onNodeWithText("第 $page / $pages 页").assertIsDisplayed()
    }

    private fun scrollToPagination(page: Int, pages: Int, records: Int = 20) {
        // 每本书占用一个列表项，分页器紧跟在本页最后一本书之后。
        list.performScrollToIndex(records)
        assertPage(page, pages)
    }

    private fun withHistory(count: Int, check: (List<ReadingHistoryEntry>) -> Unit) {
        val application = app
        runBlocking { application.initialization.await() }
        application.uiResults.history.clear()
        val store = application.store
        val original = store.state.value
        val zone = ZoneId.systemDefault()
        val start = LocalDate.now(zone).atTime(21, 30).atZone(zone)
        val books = listOf("开往海边的夏日列车", "深夜书店的来信", "群山尽头的旅人", "星夜铁道纪行", "春日来信")
        val entries = List(count) { i ->
            val name = "${books[i % books.size]} · 第 ${i / books.size + 1} 卷"
            ReadingHistoryEntry("local/history-page-$i", name, "chapter-$i", "第 ${i + 1} 章",
                start.minusMinutes(i * 12L).toInstant().toEpochMilli())
        }
        val positions = original.positions + entries.associate {
            it.bookKey to Position(it.chapterId, index = 7, title = it.chapterTitle)
        }
        try {
            compose.runOnIdle { store.update { it.copy(
                readingHistory = entries.reversed().associateBy { entry -> entry.bookKey },
                historyMigrated = true, positions = positions, theme = "light", reducedMotion = true,
            ) } }
            compose.onNodeWithText("我的").performClick()
            compose.onNodeWithTag("profile-history").performClick()
            check(entries)
            compose.runOnIdle { assertEquals(positions, store.state.value.positions) }
            compose.onNodeWithContentDescription("返回").performClick()
            compose.waitForIdle()
        } finally {
            compose.runOnIdle { store.update { it.copy(
                readingHistory = original.readingHistory, historyMigrated = original.historyMigrated,
                positions = original.positions, theme = original.theme, reducedMotion = original.reducedMotion,
            ) } }
            // 每次用例生成不同的历史，避免各页位置影响同一进程内的其他用例。
            application.uiResults.history.clear()
        }
    }

    @Test fun pagesKeepTheirOwnScrollPositionAndRepeatTheDateAtPageBoundaries() = withHistory(81) { entries ->
        title(entries.first()).assertIsDisplayed()
        scrollToPagination(1, 5)
        previous.assertIsNotEnabled()
        val firstTop = title(entries[19]).assertIsDisplayed().getUnclippedBoundsInRoot().top
        next.performClick()
        compose.onNodeWithText("今天", useUnmergedTree = true).assertIsDisplayed()
        title(entries[20]).assertIsDisplayed()
        scrollToPagination(2, 5)
        saveTestScreenshot("history-paged.png")

        val secondTop = title(entries[39]).assertIsDisplayed().getUnclippedBoundsInRoot().top
        previous.performClick()
        assertPage(1, 5)
        assertEquals(firstTop, title(entries[19]).assertIsDisplayed().getUnclippedBoundsInRoot().top)
        next.performClick()
        assertPage(2, 5)
        assertEquals(secondTop, title(entries[39]).assertIsDisplayed().getUnclippedBoundsInRoot().top)

        // 游客切换来源不会发起云端请求。
        if (app.session.profile.value == null) {
            list.performScrollToIndex(8)
            val rowTop = title(entries[28]).assertIsDisplayed().getUnclippedBoundsInRoot().top
            compose.onNodeWithText("原站云端").performClick()
            pagination.assertDoesNotExist()
            compose.onNodeWithText("登录以查看云端历史").assertIsDisplayed()
            compose.onNodeWithText("此设备").performClick()
            assertEquals(rowTop, title(entries[28]).assertIsDisplayed().getUnclippedBoundsInRoot().top)
            scrollToPagination(2, 5)
        }
    }

    @Test fun jumpingToLastPageAndDeletingItsOnlyRecordReturnsToPreviousPage() = withHistory(41) { entries ->
        scrollToPagination(1, 3)
        compose.onNodeWithContentDescription("第 3 页").performClick()
        scrollToPagination(3, 3, records = 1)
        next.assertIsNotEnabled()
        list.performScrollToIndex(0)
        title(entries.last()).assertIsDisplayed()
        compose.onNodeWithContentDescription("《${entries.last().bookTitle}》的更多操作").performClick()
        compose.onNode(hasText("删除阅读历史") and hasAnyAncestor(isPopup())).performClick()
        compose.onNodeWithText("删除阅读历史").performClick()
        title(entries[20]).assertIsDisplayed()
        scrollToPagination(2, 2)
        next.assertIsNotEnabled()
        assertEquals(entries.dropLast(1).associateBy { it.bookKey }, app.store.state.value.readingHistory)
    }

    @Test fun selectionSpansPagesAndPaginationDisappearsWhenOnePageRemains() = withHistory(21) { entries ->
        title(entries.first()).performTouchInput { longClick() }
        compose.onNodeWithText("全选").performClick()
        compose.onNodeWithText("已选 21 本").assertIsDisplayed()
        compose.onNodeWithText("取消全选").performClick()
        title(entries.first()).performTouchInput { click() }
        scrollToPagination(1, 2)
        next.performClick()
        compose.onNodeWithText("已选 1 本").assertIsDisplayed()
        title(entries.last()).performTouchInput { click() }
        compose.onNodeWithText("已选 2 本").assertIsDisplayed()
        compose.onNodeWithText("删除").performClick()
        compose.onNodeWithText("删除阅读历史").performClick()
        list.performScrollToIndex(18)
        title(entries[19]).assertIsDisplayed()
        pagination.assertDoesNotExist()
        compose.onNodeWithText("此设备").assertIsDisplayed()
        list.performScrollToIndex(0)
        title(entries[1]).assertIsDisplayed()
        assertEquals(entries.drop(1).dropLast(1).associateBy { it.bookKey }, app.store.state.value.readingHistory)
    }
}
