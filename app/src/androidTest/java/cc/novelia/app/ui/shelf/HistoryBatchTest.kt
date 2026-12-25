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

class HistoryBatchTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun longPressAndManagementSelectOnlyDeviceHistoryAndPreserveAllPositions() {
        val app = compose.activity.application as NoveliaApplication
        runBlocking { app.initialization.await() }
        val store = app.store
        val original = store.state.value
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val titles = listOf("开往海边的夏日列车", "深夜书店的来信", "群山尽头的旅人", "星夜铁道纪行",
            "春日来信", "冬日漫游指南", "雨夜咖啡馆", "遥远的灯塔", "春天坐在窗边", "天亮之前的书店")
        val entries = titles.mapIndexed { index, title ->
            val time = today.minusDays(index / 2L).atTime(if (index % 2 == 0) 21 else 14, 36)
            ReadingHistoryEntry("local/batch-$index", title, "chapter-$index", "第 ${index + 1} 章", time.atZone(zone).toInstant().toEpochMilli())
        }
        val history = entries.associateBy { it.bookKey }
        val positions = original.positions + entries.associate { it.bookKey to Position(it.chapterId, index = 7, title = it.chapterTitle) }
        fun selected(count: Int) = compose.onNodeWithText("已选 $count 本").assertIsDisplayed()
        try {
            compose.runOnIdle { store.update { it.copy(
                readingHistory = history, positions = positions, historyMigrated = true,
                theme = "light", reducedMotion = true,
            ) } }
            compose.onNodeWithText("我的").performClick()
            compose.onNodeWithTag("profile-history").performClick()
            compose.onNodeWithContentDescription("管理阅读历史").performClick()
            compose.onNodeWithText("批量管理").performClick()
            selected(0)
            compose.onNodeWithText("删除").assertIsNotEnabled()
            // 全选应包含屏幕外的记录。
            compose.onNodeWithText("全选").performClick()
            selected(history.size)
            compose.onNodeWithText("取消全选").performClick()
            selected(0)
            compose.onNodeWithText("完成").performClick()
            compose.onNodeWithText("此设备").assertIsDisplayed()

            val first = compose.onNodeWithText(titles.first(), useUnmergedTree = true)
            first.performTouchInput { longClick() }
            selected(1)
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("此设备").assertIsDisplayed()
            compose.runOnIdle { assertEquals(history, store.state.value.readingHistory) }
            first.performTouchInput { longClick() }
            selected(1)
            compose.onNodeWithText("原站云端").assertDoesNotExist()
            first.performTouchInput { click() }
            selected(0)
            first.performTouchInput { click() }
            compose.onNodeWithContentDescription("${titles[1]} 默认封面", useUnmergedTree = true).performTouchInput { click() }
            selected(2)
            saveTestScreenshot("history-batch.png")

            compose.onNodeWithText("删除").assertIsEnabled().performClick()
            compose.onNodeWithText("删除所选阅读历史？").assertIsDisplayed()
            compose.onNodeWithText("取消").performClick()
            selected(2)
            compose.runOnIdle { assertEquals(history, store.state.value.readingHistory) }
            compose.onNodeWithText("删除").performClick()
            compose.onNodeWithText("删除阅读历史").performClick()
            compose.onNodeWithText("此设备").assertIsDisplayed()
            compose.onNodeWithText("今天").assertDoesNotExist()
            compose.onNodeWithText(titles[2]).assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(entries.drop(2).associateBy { it.bookKey }, store.state.value.readingHistory)
                assertEquals(positions, store.state.value.positions)
            }
        } finally {
            compose.runOnIdle { store.update { it.copy(
                readingHistory = original.readingHistory, positions = original.positions, historyMigrated = original.historyMigrated,
                theme = original.theme, reducedMotion = original.reducedMotion,
            ) } }
        }
    }
}
