package cc.novelia.app.ui.settings

import android.app.Activity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.ShelfGridStyle
import cc.novelia.app.ui.components.documents.DocumentPickerTypes
import cc.novelia.app.ui.feedback.StickerSnackbarHost
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.reader.ReaderFontDialog
import cc.novelia.app.ui.saveTestScreenshot
import cc.novelia.app.ui.theme.NoveliaTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

class SettingsCategoriesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun searchLocatesAnApplicationSettingWithoutTogglingIt() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val before = app.store.state.value.reducedMotion
        compose.setContent { NoveliaTheme("light") {
            SettingsScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() }))
        } }
        compose.onNodeWithText("搜索设置").assertIsDisplayed()
        compose.onNodeWithTag("settings-query").assertIsDisplayed()
        compose.onNodeWithTag("settings-query").performTextInput("不存在的设置")
        compose.onNodeWithText("未找到相关设置", substring = true).assertIsDisplayed()
        compose.onNodeWithText("外观与操作").assertDoesNotExist()
        compose.onNodeWithContentDescription("清空设置搜索").performClick()
        compose.onNodeWithText("外观与操作").assertIsDisplayed()
        compose.onNodeWithTag("settings-query").performTextInput("动画")
        compose.onNodeWithTag("setting-result-motion").performClick()
        compose.onNodeWithTag("settings-page-APPEARANCE").assertIsDisplayed()
        compose.onNodeWithText("减少动态效果").assertIsDisplayed()
        assertEquals(before, app.store.state.value.reducedMotion)
    }

    @Test fun searchOpensTheExpandedSpeechControlAndCanFindAnotherPreference() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        compose.setContent { NoveliaTheme("light") {
            SettingsScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() }))
        } }
        compose.onNodeWithText("搜索设置").assertIsDisplayed()
        compose.onNodeWithTag("settings-query").assertIsDisplayed()
        compose.onNodeWithTag("settings-query").performTextInput("语速")
        compose.onNodeWithTag("setting-result-speed").performClick()
        compose.onNodeWithText("正在修改默认设置").assertIsDisplayed()
        compose.onNodeWithText("朗读速度", substring = true).assertIsDisplayed()
        compose.onNodeWithText("搜索阅读偏好").assertIsDisplayed()
        compose.onNodeWithTag("settings-query").performTextInput("音量")
        compose.onNodeWithTag("setting-result-volume").performClick()
        compose.onNodeWithText("音量键翻页").assertIsDisplayed()
    }

    private fun cancellingPicker(requestedTypes: MutableList<List<*>>) =
        object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                    requestedTypes.add((input as Array<*>).toList())
                    dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
                }
            }
        }

    @Test fun cancelledKeywordImportCanShowAllFilesOrDismissTheHint() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val requestedTypes = mutableListOf<List<*>>()
        val picker = cancellingPicker(requestedTypes)
        compose.setContent { NoveliaTheme("light", reducedMotion = true) {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                val snackbar = remember { SnackbarHostState() }
                // 与应用根布局相同，由外层 Scaffold 为悬浮提示预留系统导航区。
                Scaffold(snackbarHost = { StickerSnackbarHost(snackbar) }) { _ ->
                    SettingsScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), snackbar), "KEYWORDS")
                }
            }
        } }
        compose.onNodeWithText("未选择文件").assertDoesNotExist()
        val row = option("导入标签库")
        val original = row.getUnclippedBoundsInRoot()
        row.performClick()
        val action = compose.onNode(hasText("显示所有文件") and hasAnyAncestor(hasTestTag("app-snackbar")))
        action.assertIsDisplayed()
        assertEquals(original, row.getUnclippedBoundsInRoot())
        saveTestScreenshot("keyword-settings-import-fallback.png")
        compose.onNodeWithContentDescription("关闭提示").performClick()
        compose.onNodeWithText("显示所有文件").assertDoesNotExist()
        row.performClick()
        action.performClick()
        compose.onNodeWithText("未选择文件").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(DocumentPickerTypes.Json, DocumentPickerTypes.Json, listOf("*/*")), requestedTypes) }
    }

    @Test fun cancelledFontImportUsesTheDialogSnackbarAndOnlyRelaxesTheNextSelection() {
        val requestedTypes = mutableListOf<List<*>>()
        val picker = cancellingPicker(requestedTypes)
        compose.setContent { NoveliaTheme("dark", reducedMotion = true) {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                ReaderFontDialog(ReaderSettings(), null, {}) {}
            }
        } }
        val button = compose.onNodeWithTag("reader-font-import")
        button.performClick()
        val hint = compose.onNodeWithTag("app-snackbar").assertIsDisplayed()
        assertTrue(hint.getUnclippedBoundsInRoot().bottom <= button.getUnclippedBoundsInRoot().top)
        compose.onNodeWithText("显示所有文件").performClick()
        hint.assertDoesNotExist()
        button.performClick()
        hint.assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(DocumentPickerTypes.Fonts, listOf("*/*"), DocumentPickerTypes.Fonts), requestedTypes) }
        compose.mainClock.advanceTimeBy(11_000)
        hint.assertDoesNotExist()
        button.assertIsDisplayed().assertIsEnabled()
    }

    @Test fun bookDownloadSettingUpdatesRunningDispatcherAndSurvivesRecreation() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val original = app.store.state.value.downloadConcurrency
        try {
            app.store.update { it.copy(downloadConcurrency = 1) }
            val dispatcher = app.bookDownloadClient.dispatcher
            val restoration = StateRestorationTester(compose)
            restoration.setContent { NoveliaTheme("light") {
                SettingsScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() }), "LIBRARY")
            } }
            option("4 本").performClick()
            compose.waitUntil(5_000) { dispatcher.maxRequests == 4 && dispatcher.maxRequestsPerHost == 4 }
            runBlocking { app.store.flush() }
            restoration.emulateSavedInstanceStateRestore()
            option("4 本").assertIsSelected()
        } finally {
            app.store.update { it.copy(downloadConcurrency = original) }
            runBlocking { app.store.flush() }
        }
    }

    @Test fun shelfGridStyleCanBeSelectedInLibrarySettings() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val original = app.store.state.value.shelfGridStyle
        try {
            app.store.update { it.copy(shelfGridStyle = ShelfGridStyle.Classic) }
            compose.setContent { NoveliaTheme("light") {
                SettingsScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() }), "LIBRARY")
            } }
            option("完整封面").performClick()
            compose.runOnIdle { assertEquals(ShelfGridStyle.FullCover, app.store.state.value.shelfGridStyle) }
            option("经典").performClick()
            compose.runOnIdle { assertEquals(ShelfGridStyle.Classic, app.store.state.value.shelfGridStyle) }
        } finally { app.store.update { it.copy(shelfGridStyle = original) } }
    }

    @Test fun savedSearchPageSettingCanBeToggledAndRestored() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val original = app.store.state.value.rememberSavedSearchPage
        try {
            app.store.update { it.copy(rememberSavedSearchPage = false) }
            val restoration = StateRestorationTester(compose)
            restoration.setContent { NoveliaTheme("light") {
                SettingsScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() }), "APPEARANCE")
            } }
            option("记住保存搜索的页码").assertIsOff().performClick()
            compose.runOnIdle { assertTrue(app.store.state.value.rememberSavedSearchPage) }
            runBlocking { app.store.flush() }
            restoration.emulateSavedInstanceStateRestore()
            option("记住保存搜索的页码").assertIsOn().performClick()
            compose.runOnIdle { assertFalse(app.store.state.value.rememberSavedSearchPage) }
        } finally {
            app.store.update { it.copy(rememberSavedSearchPage = original) }
            runBlocking { app.store.flush() }
        }
    }

    @Test fun appearanceOffersOneMotionPreference() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val original = app.store.state.value.reducedMotion
        try {
            compose.setContent { NoveliaTheme("light") {
                SettingsScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() }), "APPEARANCE")
            } }
            option("减少动态效果").performClick()
            compose.onNodeWithText("输入框文字动效").assertDoesNotExist()
            compose.runOnIdle { assertEquals(!original, app.store.state.value.reducedMotion) }
        } finally {
            app.store.update { it.copy(reducedMotion = original) }
        }
    }

    @Test fun automaticReadingSettingPreservesLegacyProtectionAndOffersExplicitBatchRestore() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val original = app.store.state.value
        try {
            val book = cc.novelia.app.data.model.BookCard(cc.novelia.app.data.model.BookRef("syosetu", "settings-legacy-status"), "旧状态")
            app.store.update { it.copy(autoReadingStatus = true, books = listOf(cc.novelia.app.data.model.SavedBook(book, status = "读完"))) }
            val restoration = StateRestorationTester(compose)
            restoration.setContent { NoveliaTheme("light") {
                SettingsScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() }), "LIBRARY")
            } }
            option("自动记录阅读状态").assertIsOn().performClick()
            compose.runOnIdle {
                assertFalse(app.store.state.value.autoReadingStatus)
                assertEquals("读完", app.store.state.value.books.single().status)
            }
            option("自动记录阅读状态").assertIsOff().performClick()
            compose.runOnIdle { assertNull(app.store.state.value.books.single().readingStatusControl) }
            runBlocking { app.store.flush() }
            restoration.emulateSavedInstanceStateRestore()
            option("自动记录阅读状态").assertIsOn()
            option("将已有书籍恢复自动管理").performClick()
            compose.runOnIdle {
                assertTrue(app.store.state.value.books.single().readingStatusControl!!.automatic)
                assertEquals("想读", app.store.state.value.books.single().status)
            }
        } finally {
            app.store.update { original }
            runBlocking { app.store.flush() }
        }
    }

    @Test fun categoriesHideUnrelatedOptionsAndRestoreSelectedPage() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val restoration = StateRestorationTester(compose)
        restoration.setContent { NoveliaTheme("light") {
            SettingsScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() }))
        } }
        compose.onNodeWithText("阅读与朗读").assertIsDisplayed()
        compose.onNode(hasText("默认阅读偏好") and !hasAnyAncestor(hasTestTag("recent-settings"))).assertDoesNotExist()
        saveTestScreenshot("problem-settings-categories.png")
        option("网络与同步").performClick()
        option("书源线路").assertIsDisplayed()
        option("启用 ECH").assertIsDisplayed()
        saveTestScreenshot("network-sync-ech-setting.png")
        option("网络诊断与日志").assertIsDisplayed()
        compose.onNodeWithText("仅在 Wi-Fi 下载").assertDoesNotExist()
        restoration.emulateSavedInstanceStateRestore()
        option("启用 ECH").assertIsDisplayed()
        option("书源线路").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        option("书架与下载").performClick()
        option("移出书架时删除本地副本").assertIsDisplayed()
        compose.onNodeWithText("书源线路").assertDoesNotExist()
    }

    @Test fun startupUpdatePreferenceCanBeDisabledAndRestored() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val original = app.store.state.value.autoCheckAppUpdates
        try {
            app.store.update { it.copy(autoCheckAppUpdates = true) }
            val restoration = StateRestorationTester(compose)
            restoration.setContent { NoveliaTheme("light") {
                SettingsScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() }), "NETWORK")
            } }
            option("启动时检查应用更新").assertIsOn().performClick()
            compose.onNodeWithText("启动时检查应用更新").assertIsOff()
            compose.runOnIdle { assertFalse(app.store.state.value.autoCheckAppUpdates) }
            runBlocking { app.store.flush() }
            restoration.emulateSavedInstanceStateRestore()
            compose.runOnIdle { assertFalse(app.store.state.value.autoCheckAppUpdates) }
            option("启动时检查应用更新").assertIsOff().performClick()
            compose.onNodeWithText("启动时检查应用更新").assertIsOn()
            compose.runOnIdle { assertTrue(app.store.state.value.autoCheckAppUpdates) }
        } finally {
            app.store.update { it.copy(autoCheckAppUpdates = original) }
            runBlocking { app.store.flush() }
        }
    }
    @Test fun contentFiltersAreIndependentAndKeywordsHaveTheirOwnCategory() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val original = app.store.state.value
        try {
            app.store.update { it.copy(hideUnavailableComments = false, hideLocalFavorites = false, hideCloudFavorites = false) }
            val restoration = StateRestorationTester(compose)
            restoration.setContent { NoveliaTheme("light") {
                SettingsScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() }), "CONTENT")
            } }
            option("不显示已删除或已隐藏的评论").assertIsOff().performClick()
            saveTestScreenshot("content-comment-visibility-setting.png")
            option("屏蔽本地已收藏书籍").assertIsOff().performClick()
            option("屏蔽云端已收藏书籍").assertIsOff()
            saveTestScreenshot("content-favorite-visibility-settings.png")
            compose.runOnIdle {
                assertTrue(app.store.state.value.hideUnavailableComments)
                assertTrue(app.store.state.value.hideLocalFavorites)
                assertFalse(app.store.state.value.hideCloudFavorites)
            }
            compose.onNodeWithText("标签库与分类").assertDoesNotExist()
            runBlocking { app.store.flush() }
            restoration.emulateSavedInstanceStateRestore()
            option("不显示已删除或已隐藏的评论").assertIsOn()
            option("屏蔽本地已收藏书籍").assertIsOn().performClick()
            option("屏蔽云端已收藏书籍").assertIsOff().performClick()
            compose.runOnIdle {
                assertFalse(app.store.state.value.hideLocalFavorites)
                assertTrue(app.store.state.value.hideCloudFavorites)
            }
            compose.onNodeWithContentDescription("返回").performClick()
            option("标签与词库").performClick()
            option("标签库与分类").assertIsDisplayed()
            compose.onNodeWithText("隐藏小说评论").assertDoesNotExist()
        } finally {
            app.store.update { it.copy(hideUnavailableComments = original.hideUnavailableComments,
                hideLocalFavorites = original.hideLocalFavorites, hideCloudFavorites = original.hideCloudFavorites) }
            runBlocking { app.store.flush() }
        }
    }
    @Test fun shelfTapToReadCanBeEnabledAndDisabledAfterRestoration() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoveliaApplication
        runBlocking { app.initialization.await() }
        val original = app.store.state.value.shelfTapToRead
        try {
            app.store.update { it.copy(shelfTapToRead = false) }
            val restoration = StateRestorationTester(compose)
            restoration.setContent { NoveliaTheme("light") {
                SettingsScreen(AppController(app, rememberNavController(), rememberCoroutineScope(), remember { SnackbarHostState() }), "LIBRARY")
            } }
            option("点击书架列表直接续读").assertIsOff()
            saveTestScreenshot("shelf-tap-to-read-setting.png")
            compose.onNodeWithText("点击书架列表直接续读").performClick()
            compose.runOnIdle { assertTrue(app.store.state.value.shelfTapToRead) }
            runBlocking { app.store.flush() }
            restoration.emulateSavedInstanceStateRestore()
            option("点击书架列表直接续读").assertIsOn().performClick()
            compose.runOnIdle { assertFalse(app.store.state.value.shelfTapToRead) }
        } finally {
            app.store.update { it.copy(shelfTapToRead = original) }
            runBlocking { app.store.flush() }
        }
    }

    private fun option(title: String): SemanticsNodeInteraction {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(title))
        return compose.onNodeWithText(title)
    }
}
