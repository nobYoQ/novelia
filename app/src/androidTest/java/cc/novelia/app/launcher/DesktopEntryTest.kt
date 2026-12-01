package cc.novelia.app.launcher

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ShortcutManager
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.MainActivity
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.R
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.LocalChapter
import cc.novelia.app.data.model.LocalDocument
import cc.novelia.app.data.model.Position
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class DesktopEntryTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as NoveliaApplication
    private lateinit var activity: MainActivity

    // 桌面入口会通过 onNewIntent 替换 Intent，直接持有这次测试启动的 Activity，便于回收同一个任务。
    @Before fun launch() {
        activity = instrumentation.startActivitySync(Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
    }
    @After fun finish() = instrumentation.runOnMainSync { activity.finishAndRemoveTask() }

    @Test fun manifestShortcutsLaunchTheSearchEditor() {
        val shortcuts = app.getSystemService(ShortcutManager::class.java).manifestShortcuts
        assertEquals(setOf("continue_reading", "search_books"), shortcuts.map { it.id }.toSet())
        val search = requireNotNull(shortcuts.single { it.id == "search_books" }.intent)
        assertEquals(ComponentName(app, LauncherEntryActivity::class.java), search.component)
        activity.startActivity(Intent(search).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        compose.waitUntil(20_000) {
            compose.onAllNodes(hasTestTag("discover-search-input") and isFocused())
                .fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
        }
    }

    @Test fun hostedWidgetUpdatesAndOpensItsDisplayedBook() {
        runBlocking { app.initialization.await() }
        val before = app.store.state.value
        val ref = BookRef("local", UUID.randomUUID().toString())
        val book = BookCard(ref, "桌面续读测试")
        val chapter = LocalChapter("two", "桌面测试第二章", listOf("从桌面打开的正文"))
        val host = AppWidgetHost(app, 0x4E56)
        val id = host.allocateAppWidgetId()
        val manager = app.getSystemService(AppWidgetManager::class.java)
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        try {
            app.store.saveDocument(LocalDocument(ref.id, book.title, "txt", listOf(LocalChapter("one", "第一章", listOf("开始")), chapter)))
            app.store.saveBook(book)
            app.store.update { it.copy(positions = mapOf(ref.key to Position("one", title = "第一章", chapterIndex = 0, chapterCount = 2))) }
            automation.adoptShellPermissionIdentity(android.Manifest.permission.BIND_APPWIDGET)
            try {
                assertTrue(manager.bindAppWidgetIdIfAllowed(id, ComponentName(app, ContinueReadingWidget::class.java),
                    Bundle().apply { putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300) }))
            } finally { automation.dropShellPermissionIdentity() }
            lateinit var view: AppWidgetHostView
            compose.runOnIdle {
                host.startListening()
                view = host.createView(activity, id, manager.getAppWidgetInfo(id))
            }
            fun awaitText(viewId: Int, expected: String) = compose.waitUntil(15_000) {
                var text: CharSequence? = null
                InstrumentationRegistry.getInstrumentation().runOnMainSync { text = view.findViewById<TextView>(viewId)?.text }
                text == expected
            }
            awaitText(R.id.widget_title, book.title)
            awaitText(R.id.widget_progress, "已读 50%")
            app.store.update { it.copy(positions = mapOf(ref.key to Position(chapter.id, title = chapter.title))) }
            awaitText(R.id.widget_chapter, chapter.title)
            compose.runOnIdle { assertTrue(view.findViewById<View>(R.id.widget_card).performClick()) }
            compose.waitUntil(20_000) {
                compose.onAllNodesWithText("从桌面打开的正文", substring = true)
                    .fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
            }
        } finally {
            host.stopListening()
            host.deleteAppWidgetId(id)
            app.store.removeDocument(ref.id)
            app.store.update { before }
        }
    }
}
