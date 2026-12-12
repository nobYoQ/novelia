package cc.novelia.app.ui.shelf

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.library.ShelfBookType
import cc.novelia.app.data.model.*
import cc.novelia.app.data.network.CloudWebFilter
import cc.novelia.app.data.storage.LocalStore
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.AppInteractionMode
import cc.novelia.app.ui.theme.NoveliaTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SavedShelfFilterUiTest {
    @get:Rule val compose = createComposeRule()
    private val books = listOf("群山之后的旅人", "夏日列车驶向海岸", "午夜图书馆的来信", "远星观测手记", "小镇面包店的四季").mapIndexed { i, name ->
        SavedBook(BookCard(BookRef("local", "filter-$i"), name, authors = listOf("林秋"), total = 25 + i),
            addedAt = 20L - i, status = if(i % 2 == 0) "在读" else "想读")
    }
    private val ongoing = SavedShelfFilter("在读小说", LocalShelfFilter(status = "在读"))
    private val waiting = SavedShelfFilter("本地待读", LocalShelfFilter(bookType = ShelfBookType.Local, status = "想读"))
    private fun tag(name: String) = compose.onNodeWithTag(name)
    private fun text(name: String) = compose.onNodeWithText(name)
    private fun click(name: String) = tag(name).assertIsDisplayed().performClick()
    private fun withShelf(filters: List<SavedShelfFilter> = emptyList(), narrow: Boolean = false, motion: Boolean = false, defaults: Boolean = false,
        block: (NoveliaApplication, StateRestorationTester) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        assertNull(app.session.profile.value)
        val before = app.store.state.value
        try {
            app.store.update { it.copy(books = books, positions = emptyMap(), shelfSort = 0, shelfGrid = false,
                shelfControlsExpanded = true, rememberLastShelfFolder = false, savedShelfFilters = filters, localFiltersInitialized = !defaults) }
            val restore = StateRestorationTester(compose)
            restore.setContent {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, if(narrow) 2f else 1f)) {
                    AppInteractionMode(false, !motion) { NoveliaTheme(if(narrow) "dark" else "light") {
                        val nav = rememberNavController()
                        val scope = rememberCoroutineScope()
                        val c = remember(nav, scope) { AppController(app, nav, scope, SnackbarHostState()) }
                        Box(if(narrow) Modifier.requiredWidth(320.dp).fillMaxHeight() else Modifier.fillMaxSize()) {
                            ShelfScreen(c, onOpenBook = {})
                        }
                    } }
                }
            }
            block(app, restore)
        } finally { app.store.update { before } }
    }

    @Test fun saveAppliesOnlyOnConfirmationAndRestoresConditionsFromDisk() {
        withShelf { app, restore ->
            tag("shelf-presets").assertDoesNotExist()
            val height = tag("local-controls").getUnclippedBoundsInRoot().let { it.bottom - it.top }
            click("local-sort-picker")
            text("书名排序").performClick()
            click("local-filter-toggle")
            click("local-reading-status-在读")
            tag("local-reading-status-在读").assertIsSelected()
            saveTestScreenshot("presets-sheet.png")
            click("local-filter-save")
            tag("shelf-preset-confirm").assertIsNotEnabled()
            tag("shelf-preset-name").performTextInput("在读小说")
            tag("shelf-preset-confirm").assertIsEnabled()
            saveTestScreenshot("presets-save.png")
            text("取消").performClick()
            compose.runOnIdle { assertTrue(app.store.state.value.savedShelfFilters.isEmpty()) }
            click("local-filter-save")
            tag("shelf-preset-name").performTextInput("在读小说")
            click("shelf-preset-confirm")
            tag("shelf-presets").assertTextContains("在读小说")
            tag("local-filter-summary").assertDoesNotExist()
            assertEquals(height, tag("local-controls").getUnclippedBoundsInRoot().let { it.bottom - it.top })
            tag("shelf-book-local/filter-1").assertDoesNotExist()
            runBlocking { app.store.flush() }
            assertEquals(ongoing.copy(conditions = LocalShelfFilter(status = "在读", sort = 2)),
                LocalStore(app).state.value.savedShelfFilters.single())
            restore.emulateSavedInstanceStateRestore()
            click("shelf-presets")
            text("全部书籍").performClick()
            click("local-sort-picker")
            text("最近阅读").performClick()
            tag("shelf-book-local/filter-1").assertIsDisplayed()
            click("shelf-presets")
            text("在读小说").performClick()
            tag("local-sort-picker").assertTextContains("书名排序")
            tag("shelf-book-local/filter-1").assertDoesNotExist()
            click("shelf-tab-1")
            tag("shelf-presets").assertDoesNotExist()
        }
    }

    @Test fun countsFollowBookChangesAndManageDoesNotAlterBooks() {
        withShelf(listOf(ongoing, waiting)) { app, _ ->
            saveTestScreenshot("presets-shelf.png")
            click("shelf-presets")
            compose.waitUntil(5_000) { compose.onAllNodesWithText("3 本").fetchSemanticsNodes().isNotEmpty() }
            saveTestScreenshot("presets-menu.png")
            text("本地待读").performClick()
            tag("shelf-presets").assertTextContains("本地待读")
            saveTestScreenshot("presets-applied.png")
            compose.runOnIdle { app.store.update { it.copy(books = it.books.drop(1)) } }
            click("shelf-presets")
            click("manage-shelf-presets")
            text("移到最前").performClick()
            compose.runOnIdle { assertEquals(waiting, app.store.state.value.savedShelfFilters.first()) }
            compose.onNodeWithContentDescription("编辑筛选本地待读").performScrollTo().performClick()
            tag("shelf-preset-name").performTextReplacement("周末待读")
            click("shelf-preset-confirm")
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("shelf-preset-confirm").fetchSemanticsNodes().isEmpty() &&
                    app.store.state.value.savedShelfFilters.first().name == "周末待读"
            }
            runBlocking { app.store.flush() }
            assertEquals("周末待读", LocalStore(app).state.value.savedShelfFilters.first().name)
            saveTestScreenshot("presets-manage.png")
            compose.onNodeWithContentDescription("删除筛选周末待读").performScrollTo().assertIsDisplayed().performClick()
            text("删除筛选？").assertIsDisplayed()
            compose.onNode(hasText("删除") and hasAnyAncestor(hasAnyDescendant(hasText("删除筛选？")))).performClick()
            compose.runOnIdle {
                assertEquals(listOf(ongoing), app.store.state.value.savedShelfFilters)
                assertEquals(books.drop(1).map { it.book }, app.store.state.value.books.map { it.book })
            }
        }
    }

    @Test fun missingFolderIsDisabledAndLargeTextKeepsTheDropdownAndActionsReachable() {
        val stale = SavedShelfFilter("失效的收藏夹", LocalShelfFilter(folderId = "unknown"))
        withShelf(listOf(stale, ongoing), narrow = true) { _, _ ->
            tag("local-sort-picker").assertIsDisplayed()
            tag("local-layout-toggle").assertIsDisplayed()
            saveTestScreenshot("presets-narrow.png")
            click("shelf-presets")
            text(stale.name).assertIsNotEnabled()
            text(ongoing.name).performClick()
            click("local-filter-toggle")
            tag("local-filter-save").assertIsDisplayed()
            tag("local-filter-reset").assertIsDisplayed()
            tag("local-filter-apply").assertIsDisplayed()
        }
    }

    @Test fun localFilesCanSaveAndUpdateAFilterWithTheRegularBottomSheet() {
        withShelf(listOf(ongoing), motion = true) { app, _ ->
            click("shelf-tab-1")
            tag("shelf-presets").assertDoesNotExist()
            click("local-filter-toggle")
            tag("local-reading-status-想读").performScrollTo().performClick().assertIsSelected()
            saveTestScreenshot("presets-standard.png")
            click("local-filter-save")
            tag("shelf-preset-name").performTextInput("在读小说")
            click("shelf-preset-confirm")
            tag("shelf-presets").assertTextContains("在读小说")
            click("local-filter-toggle")
            tag("local-reading-status-读完").performScrollTo().performClick()
            click("local-filter-save")
            tag("shelf-preset-name").performTextInput("在读小说")
            tag("shelf-preset-confirm").assertTextContains("更新并应用").performClick()
            compose.runOnIdle {
                val items = app.store.state.value.savedShelfFilters
                assertEquals(2, items.size)
                assertTrue(ongoing in items)
                assertEquals(LocalShelfFilter(files = true, status = "读完"), items.first().conditions)
            }
        }
    }

    @Test fun defaultsCanBeEditedInPlaceAndDeletedPermanently() {
        withShelf(defaults = true) { app, restore ->
            compose.runOnIdle {
                app.store.update { it.copy(positions = mapOf("local/filter-0" to
                    Position("12", chapterIndex = 12, chapterCount = 25))) }
            }
            click("shelf-presets")
            text("快读完了").assertIsDisplayed()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("3 本").fetchSemanticsNodes().isNotEmpty() }
            saveTestScreenshot("filters-common.png")
            text("快读完了").performScrollTo().performClick()
            tag("shelf-book-local/filter-0").assertDoesNotExist()
            click("shelf-presets")
            tag("manage-shelf-presets").performScrollTo().performClick()
            compose.onNodeWithContentDescription("编辑筛选快读完了").performScrollTo().performClick()
            tag("shelf-preset-name").assertIsDisplayed()
            saveTestScreenshot("filters-form.png")
            tag("shelf-preset-name").performTextReplacement("读到一半")
            tag("preset-query").performTextReplacement("群山")
            tag("preset-sort-书名排序").performScrollTo().performClick()
            tag("local-reading-status-在读").performScrollTo().performClick()
            tag("shelf-progress-自定义").performScrollTo().performClick()
            tag("progress-max").performScrollTo().performTextReplacement("60")
            tag("shelf-preset-confirm").assertIsNotEnabled()
            tag("progress-min").performScrollTo().performTextReplacement("40")
            tag("shelf-preset-confirm").assertIsEnabled()
            saveTestScreenshot("filters-edit.png")
            click("shelf-preset-confirm")
            compose.onNodeWithContentDescription("关闭管理").performClick()
            tag("shelf-presets").assertTextContains("读到一半")
            tag("shelf-book-local/filter-0").assertIsDisplayed()
            tag("shelf-book-local/filter-1").assertDoesNotExist()
            val updated = LocalShelfFilter(query = "群山", sort = 2, status = "在读", reading = ShelfReadingRules(40, 60))
            compose.runOnIdle {
                assertEquals(updated, app.store.state.value.savedShelfFilters.single { it.name == "读到一半" }.conditions)
            }
            restore.emulateSavedInstanceStateRestore()
            click("shelf-presets")
            tag("manage-shelf-presets").performScrollTo().performClick()
            compose.onNodeWithContentDescription("删除筛选读到一半").performScrollTo().performClick()
            compose.onNode(hasText("删除") and hasAnyAncestor(hasAnyDescendant(hasText("删除筛选？")))).performClick()
            compose.onNodeWithContentDescription("关闭管理").performClick()
            tag("shelf-book-local/filter-1").assertIsDisplayed()
            runBlocking { app.store.flush() }
            val saved = LocalStore(app).state.value.withCommonShelfFilters()
            assertTrue(saved.savedShelfFilters.none { it.name == "读到一半" || it.name == "快读完了" && !(it.conditions as LocalShelfFilter).files })
        }
    }

    @Test fun readingRulesResetCancelAndApplyIndependentlyOfSavedDefaults() {
        withShelf(defaults = true, motion = true) { app, _ ->
            compose.runOnIdle { app.store.update { it.copy(books = listOf(books.first().copy(pinned = true)) + books.drop(1)) } }
            click("local-filter-toggle")
            tag("shelf-progress-自定义").performScrollTo().performClick()
            tag("progress-min").performScrollTo().performTextReplacement("101")
            tag("local-filter-save").assertIsNotEnabled()
            tag("local-filter-apply").assertIsNotEnabled()
            click("local-filter-reset")
            tag("progress-min").assertDoesNotExist()
            tag("shelf-flags-已置顶").performScrollTo().performClick()
            click("local-filter-close")
            tag("shelf-book-local/filter-1").assertIsDisplayed()
            click("local-filter-toggle")
            tag("shelf-flags-已置顶").performScrollTo().performClick()
            saveTestScreenshot("filters-rules.png")
            click("local-filter-apply")
            tag("shelf-book-local/filter-1").assertDoesNotExist()
            click("local-clear-reading")
            tag("shelf-book-local/filter-1").assertIsDisplayed()
        }
    }

    @Test fun cloudPresetsAreAccountScopedAndUseTheCurrentDraft() {
        var current by mutableStateOf(CloudShelfFilter("user", web = CloudWebFilter("星", "syosetu")))
        var state by mutableStateOf(LibraryState(savedShelfFilters = listOf(SavedShelfFilter("其他账号", CloudShelfFilter("other")))))
        var expanded by mutableStateOf(false)
        compose.setContent {
            AppInteractionMode(false, true) { NoveliaTheme("light") {
                Column {
                    val presets = ShelfPresets(state.savedShelfFilters, current, CloudShelfFilter("user"), { null },
                        { current = it as CloudShelfFilter }, { old, new, first -> state = state.changeShelfFilter(old, new, first) })
                    CompactCloudControls(emptyList(), null, {}, current.sort, {}, current.kind, current.web, { _, _ -> },
                        current.web.query, {}, {}, {}, expanded, { expanded = it }, "本页 2 本", 560.dp, true, true,
                        presets = presets) { }
                }
            } }
        }
        tag("shelf-presets").assertDoesNotExist()
        click("cloud-filter-toggle")
        tag("cloud-type-已完结").performScrollTo().performClick()
        click("cloud-filter-save")
        tag("shelf-preset-name").performTextInput("云端完结")
        click("shelf-preset-confirm")
        compose.runOnIdle { assertEquals(CloudWebFilter("星", "syosetu", 2), current.web) }
        click("shelf-presets")
        text("其他账号").assertDoesNotExist()
        text("全部书籍").performClick()
        compose.runOnIdle { assertEquals(CloudWebFilter(), current.web) }
        click("shelf-presets")
        click("manage-shelf-presets")
        compose.onNodeWithContentDescription("编辑筛选云端完结").performClick()
        tag("preset-query").performTextReplacement("月")
        tag("cloud-type-短篇").performScrollTo().performClick()
        tag("cloud-translate-GPT").performScrollTo().performClick()
        click("shelf-preset-confirm")
        compose.onNodeWithContentDescription("关闭管理").performClick()
        compose.runOnIdle { assertEquals(CloudWebFilter(), current.web) }
        click("shelf-presets")
        text("云端完结").performClick()
        compose.runOnIdle { assertEquals(CloudWebFilter("月", "syosetu", 3, translate = 1), current.web) }
    }
}
