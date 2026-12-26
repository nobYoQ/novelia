package cc.novelia.app.ui.shelf

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.MainActivity
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.cache.DetailUiKey
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.LocalChapter
import cc.novelia.app.data.model.LocalDocument
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.ReadingHistoryEntry
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.storage.hashName
import cc.novelia.app.ui.saveTestScreenshot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class HistoryScreenTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now(zone)
    private fun time(daysAgo: Long, hour: Int, minute: Int) =
        today.minusDays(daysAgo).atTime(hour, minute).atZone(zone).toEpochSecond()

    private fun entry(book: BookCard, chapter: String, read: Long) =
        ReadingHistoryEntry(book.ref.key, book.title, "chapter", chapter, read * 1000L)

    private fun openHistory() {
        compose.onNodeWithText("我的").performClick()
        compose.onNodeWithTag("profile-history").performClick()
    }

    @Test fun groupedHistoryPreservesPositionsAcrossManagementAndSourceChanges() {
        val app = compose.activity.application as NoveliaApplication
        runBlocking { app.initialization.await() }
        // 暂停开关会同步至已登录的原站账号，此用例只在游客环境验证本机状态。
        assumeTrue(app.session.profile.value == null)
        val store = app.store
        val original = store.state.value
        val train = BookCard(BookRef("syosetu", "history-summer-train"), "开往海边的夏日列车")
        val shop = BookCard(BookRef("kakuyomu", "history-bookshop"), "深夜书店的来信")
        val lake = BookCard(BookRef("hameln", "history-lake"), "群山尽头的旅人")
        val stars = BookCard(BookRef("local", "history-stars"), "星夜铁道纪行")
        val entries = listOf(
            entry(train, "第 18 章 · 无人车站", time(0, 21, 36)),
            entry(shop, "第 45 话 · 打烊后的来信", time(0, 14, 20)),
            entry(lake, "第 8 章 · 湖畔的清晨", time(1, 22, 8)),
            entry(stars, "第三卷 · 银河渡口", time(1, 19, 12)),
        )
        val positions = entries.associate { it.bookKey to Position(it.chapterId, index = 7, title = it.chapterTitle) }
        val account = app.session.capture().cacheAccount
        fun cacheKey(record: ReadingHistoryEntry) = hashName("$account:novel/${record.bookKey}")
        fun cache(record: ReadingHistoryEntry, updated: Long, next: String? = null) {
            val detail = WebDetail(type = if (next == null) "已完结" else "连载中", updateAt = updated, toc = buildList {
                add(TocItem(titleZh = record.chapterTitle, chapterId = record.chapterId))
                if (next != null) add(TocItem(titleZh = next, chapterId = "next"))
            })
            store.metadataCache.write(cacheKey(record), appJson.encodeToString(detail))
        }
        val manage = compose.onNodeWithContentDescription("管理阅读历史")
        try {
            cache(entries[0], time(0, 22, 10), "第 20 章 · 风从海上来")
            cache(entries[1], time(1, 20, 30))
            cache(entries[2], time(0, 9, 15), "第 12 章 · 回到山谷")
            compose.runOnIdle { store.update { it.copy(
                readingHistory = entries.reversed().associateBy { entry -> entry.bookKey },
                historyMigrated = true, historyPaused = false, positions = original.positions + positions,
                theme = "light", reducedMotion = false,
            ) } }
            openHistory()
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("22:10 更新", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithText("已是最新", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onAllNodesWithText("今天", useUnmergedTree = true).assertCountEquals(1)
            val heading = compose.onNodeWithText("今天", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val first = compose.onNodeWithText(train.title, useUnmergedTree = true).getUnclippedBoundsInRoot()
            val second = compose.onNodeWithText(shop.title, useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue(heading.bottom <= first.top && first.bottom < second.top)
            compose.onNodeWithText("21:36 读过", useUnmergedTree = true).assertIsDisplayed()
            manage.assertIsDisplayed().assertHasClickAction()
            compose.onNodeWithText("管理", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithText("暂停阅读历史").assertDoesNotExist()
            saveTestScreenshot("history-layout-light.png")
            // 默认快捷圆点在右侧时，真实触摸仍能点到同一高度的更多按钮。
            val lakeMenu = hasContentDescription("《${lake.title}》的更多操作")
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(lakeMenu)
            compose.onNode(lakeMenu).performTouchInput { click() }
            compose.onNode(hasText("删除阅读历史") and hasAnyAncestor(isPopup())).performClick()
            compose.onNodeWithText("删除《${lake.title}》在此设备的阅读历史，续读位置会保留。").assertIsDisplayed()
            compose.onNodeWithText("取消").performClick()
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("昨天"))
            compose.onNodeWithText("昨天", useUnmergedTree = true).assertIsDisplayed()
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)

            manage.performClick()
            compose.onNodeWithText("完成").assertDoesNotExist()
            compose.onNodeWithText("暂停阅读历史").performClick()
            compose.runOnIdle { assertTrue(store.state.value.historyPaused) }
            saveTestScreenshot("history-management.png")
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.onNodeWithText("暂停阅读历史").assertDoesNotExist()
            manage.assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已暂停"))
            compose.onNodeWithText("已暂停", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithText("原站云端").performClick()
            compose.onNodeWithText("登录以查看云端历史").assertIsDisplayed()
            compose.onNodeWithText("登录").assertHasClickAction()
            compose.onNodeWithText("此设备").performClick()

            // 删除同组第一本书后，标题应跟随组内的下一本，续读位置不受影响。
            compose.onNodeWithContentDescription("《${train.title}》的更多操作").performClick()
            val remove = compose.onNode(hasText("删除阅读历史") and hasAnyAncestor(isPopup()))
            remove.assertIsDisplayed()
            saveTestScreenshot("history-item-menu.png")
            remove.performClick()
            compose.onNodeWithText("删除阅读历史？").assertIsDisplayed()
            compose.onNodeWithText("删除阅读历史").performClick()
            compose.onNodeWithText(train.title).assertDoesNotExist()
            compose.onNodeWithText("今天", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText(shop.title, useUnmergedTree = true).assertIsDisplayed()
            compose.runOnIdle { assertEquals(positions[train.ref.key], store.state.value.positions[train.ref.key]) }

            fun requestClear() {
                manage.performClick()
                compose.onNodeWithText("清空此设备历史").performClick()
                compose.onNodeWithText("清空阅读历史？").assertIsDisplayed()
            }
            requestClear()
            compose.onNodeWithText("取消").performClick()
            compose.runOnIdle { assertEquals(3, store.state.value.readingHistory.size) }
            requestClear()
            compose.onNodeWithText("清空阅读历史").performClick()
            compose.onNodeWithText("还没有阅读记录").assertIsDisplayed()
            compose.onNodeWithText("今天").assertDoesNotExist()
            compose.runOnIdle {
                assertTrue(store.state.value.readingHistory.isEmpty())
                assertEquals(positions, store.state.value.positions.filterKeys { it in positions })
            }
        } finally {
            compose.runOnIdle { store.update { it.copy(
                readingHistory = original.readingHistory, historyMigrated = original.historyMigrated,
                historyPaused = original.historyPaused, positions = original.positions, theme = original.theme,
                reducedMotion = original.reducedMotion,
            ) } }
            entries.take(3).forEach { store.metadataCache.remove(cacheKey(it)) }
        }
    }

    @Test fun localHistoryShowsBothTimesAndKeepsDeletionBehindTheMenu() {
        val app = compose.activity.application as NoveliaApplication
        val store = app.store
        val original = store.state.value
        val first = BookCard(BookRef("syosetu", "history-preview-rain"), "反派贵族与爱太沉重的英雄们的孤儿院生活",
            updateAt = time(0, 8, 20))
        val second = BookCard(BookRef("kakuyomu", "history-preview-sea"), "为了改变游戏的结局，骑士与魔女踏上了归途",
            updateAt = time(5, 16, 10), novelType = "已完结", attentions = emptyList())
        val third = BookCard(BookRef("local", "history-letter-${System.nanoTime()}"), "見習い魔女のホームステイ、居候先での長い一日")
        val fourth = BookCard(BookRef("hameln", "history-preview-night"), "夜行列车")
        val parent = BookCard(BookRef("wenku", "history-parent"), "给明天的一封信")
        val entries = listOf(
            entry(first, "第 1 话　与未来的英雄们的生活", time(1, 21, 36)),
            entry(second, "第 8 章 · 末班列车", time(2, 18, 10)),
            entry(third, "序章 · 春日来信", time(4, 12, 30)),
            entry(fourth, "第 2 章　沿途的灯火", time(6, 19, 10)),
        )
        val account = app.session.capture().cacheAccount
        val rainCache = hashName("$account:novel/${first.ref.key}")
        val seaCache = hashName("$account:novel/${second.ref.key}")
        val parentCache = hashName("$account:wenku/${parent.ref.id}")
        val nightCache = hashName("$account:novel/${fourth.ref.key}")
        try {
            store.metadataCache.write(rainCache, appJson.encodeToString(WebDetail(type = "连载中", toc = listOf(
                TocItem(titleZh = entries[0].chapterTitle, chapterId = "chapter", createAt = time(5, 0, 0)),
                TocItem(titleZh = "第 45 话 · 打烊后的来信", chapterId = "latest", createAt = time(2, 8, 20)),
                TocItem(titleZh = "下一卷"),
            ))))
            store.metadataCache.write(seaCache, appJson.encodeToString(WebDetail(updateAt = second.updateAt, toc = listOf(
                TocItem(titleZh = entries[1].chapterTitle, chapterId = "chapter"),
            ))))
            store.saveDocument(LocalDocument(third.ref.id, third.title, "epub", listOf(
                LocalChapter("intro", "前言", listOf("前言。")),
                LocalChapter("chapter", entries[2].chapterTitle, listOf("这是一封春日来信。")),
                LocalChapter("credit", "BOOK☆WALKER", listOf("版权页")),
            )))
            store.metadataCache.write(parentCache, appJson.encodeToString(WenkuDetail(title = parent.title, introduction = "春日书信文库简介")))
            store.metadataCache.write(nightCache, appJson.encodeToString(WebDetail(type = "连载中", toc = listOf(
                TocItem(titleZh = entries[3].chapterTitle, chapterId = "chapter"),
                TocItem(titleZh = "第 3 章　终点站", chapterId = "last"),
            ))))
            compose.runOnIdle { store.update { it.copy(
                books = original.books + listOf(SavedBook(first), SavedBook(second), SavedBook(parent),
                    SavedBook(third, parentWenkuKey = parent.ref.key), SavedBook(fourth)),
                readingHistory = entries.associateBy { entry -> entry.bookKey }, historyMigrated = true,
                theme = "dark", reducedMotion = true, readerTapTutorialSeen = true,
            ) } }
            openHistory()
            val list = compose.onNode(hasScrollToIndexAction())
            compose.onNodeWithText("昨天", useUnmergedTree = true).assertIsDisplayed()
            val readLine = compose.onNodeWithText(entries[0].chapterTitle, useUnmergedTree = true).assertIsDisplayed()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("第 45 话 · 打烊后的来信", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            val latestLine = compose.onNodeWithText("第 45 话 · 打烊后的来信", useUnmergedTree = true).assertIsDisplayed()
            val titleBounds = compose.onNodeWithText(first.title, useUnmergedTree = true).getUnclippedBoundsInRoot()
            val readBounds = readLine.getUnclippedBoundsInRoot()
            val latestBounds = latestLine.getUnclippedBoundsInRoot()
            assertTrue(readBounds.top >= titleBounds.bottom)
            assertTrue(latestBounds.left == readBounds.left && latestBounds.top >= readBounds.bottom)
            val readTime = compose.onNodeWithText("21:36 读过", useUnmergedTree = true).assertIsDisplayed()
            assertTrue(readTime.getUnclippedBoundsInRoot().top >= latestBounds.bottom)
            compose.onNodeWithText("今天 08:20 更新", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("删除阅读历史").assertDoesNotExist()
            saveTestScreenshot("history-layout.png")
            list.performScrollToNode(hasText("已是最新"))
            compose.onNodeWithText("已是最新", useUnmergedTree = true).assertIsDisplayed()
            compose.onAllNodesWithText(entries[1].chapterTitle, useUnmergedTree = true).assertCountEquals(1)
            val volumeCover = compose.onNodeWithContentDescription("${third.title} 默认封面", useUnmergedTree = true)
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasContentDescription("${third.title} 默认封面"))
            compose.onNodeWithText("BOOK☆WALKER", useUnmergedTree = true).assertDoesNotExist()
            volumeCover.performClick()
            compose.onNodeWithText("文库详情").assertIsDisplayed()
            // 文库先展示本机资料，缓存加载完成后才有简介。小屏需要先滚动再查找列表项。
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("book-local-favorite").fetchSemanticsNodes().isNotEmpty()
            }
            val detailKey = DetailUiKey("wenku/${parent.ref.id}", app.session.capture(),
                store.cacheGeneration.value, app.session.profile.value?.role)
            assertEquals("春日书信文库简介", app.uiResults.wenkuDetails.snapshot(detailKey)?.value?.introduction)
            compose.onNodeWithTag("wenku-overview").performScrollToNode(hasTestTag("book-introduction"))
            compose.onNodeWithTag("book-introduction", useUnmergedTree = true)
                .assertTextEquals("春日书信文库简介").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
            compose.onNodeWithContentDescription("《${first.title}》的更多操作").performClick()
            compose.onNodeWithText("删除阅读历史").performClick()
            compose.onNodeWithText("删除阅读历史？").assertIsDisplayed()
            assertTrue(first.ref.key in store.state.value.readingHistory)
            compose.onNodeWithText("取消").performClick()
            val readLabel = entries[2].chapterTitle
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(readLabel))
            compose.onNodeWithText(readLabel).performClick()
            compose.waitUntil(15_000) { store.state.value.positions[third.ref.key]?.chapterId == "chapter" }
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("阅读历史").assertIsDisplayed()
        } finally {
            store.removeDocument(third.ref.id)
            store.metadataCache.remove(rainCache)
            store.metadataCache.remove(seaCache)
            store.metadataCache.remove(parentCache)
            store.metadataCache.remove(nightCache)
            compose.runOnIdle { store.update { it.copy(books = original.books,
                readingHistory = original.readingHistory, historyMigrated = original.historyMigrated,
                positions = it.positions - third.ref.key, readingStatistics = original.readingStatistics,
                readerTapTutorialSeen = original.readerTapTutorialSeen, theme = original.theme,
                updateSnapshots = it.updateSnapshots - parent.ref.key, bookUpdates = it.bookUpdates - parent.ref.key,
                reducedMotion = original.reducedMotion) } }
        }
    }
}
