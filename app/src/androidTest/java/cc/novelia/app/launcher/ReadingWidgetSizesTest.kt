package cc.novelia.app.launcher

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toBitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import cc.novelia.app.MainActivity
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.R
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.data.model.ThemePresets
import cc.novelia.app.ui.theme.baseAppColors
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

class ReadingWidgetSizesTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as NoveliaApplication
    private fun dp(value: Int) = (value * app.resources.displayMetrics.density).roundToInt()

    private fun options(width: Int, height: Int) = Bundle().apply {
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width)
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width)
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height)
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height)
        if (Build.VERSION.SDK_INT >= 31) putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES,
            arrayListOf(SizeF(width.toFloat(), height.toFloat())))
    }

    private fun await(label: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        while (SystemClock.elapsedRealtime() < deadline) {
            var ready = false
            instrumentation.runOnMainSync { ready = condition() }
            if (ready) return
            SystemClock.sleep(60)
        }
        fail(label)
    }

    @Test fun pickerSizesRenderLiveThemeAndReflowOnResize() {
        runBlocking { app.initialization.await() }
        val before = app.store.state.value
        val coverFile = File.createTempFile("widget-jacket-", ".png", app.cacheDir)
        val title = app.getString(R.string.widget_preview_title)
        val ref = BookRef("local", "widget-size-fixture")
        val manager = app.getSystemService(AppWidgetManager::class.java)
        val host = AppWidgetHost(app, 0x4E57)
        val ids = mutableListOf<Int>()
        val sizes = mapOf(ReadingWidgetFormat.Cover to (144 to 144), ReadingWidgetFormat.Strip to (300 to 56),
            ReadingWidgetFormat.Detail to (300 to 144))
        val views = mutableMapOf<ReadingWidgetFormat, AppWidgetHostView>()
        try {
            coverFile.outputStream().use { app.getDrawable(R.drawable.widget_sample_jacket)!!.toBitmap(400, 520)
                .compress(Bitmap.CompressFormat.PNG, 100, it) }
            app.store.update { it.copy(theme = "light", amoledBlack = false, themePresets = ThemePresets(),
                books = listOf(SavedBook(BookCard(ref, "$title.epub", cover = coverFile.absolutePath))),
                positions = mapOf(ref.key to Position("three", title = app.getString(R.string.widget_preview_chapter),
                    chapterIndex = 8, chapterCount = 25))) }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                instrumentation.uiAutomation.adoptShellPermissionIdentity(android.Manifest.permission.BIND_APPWIDGET)
                try {
                    scenario.onActivity { activity ->
                        val stack = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
                        activity.addContentView(stack, FrameLayout.LayoutParams(-1, -1))
                        stack.setBackgroundColor(0xFFE0E6E1.toInt())
                        host.startListening()
                        for ((format, size) in sizes) {
                            val id = host.allocateAppWidgetId().also(ids::add)
                            // 桌面可以缓存上一次的占位，或只报一个横条尺寸。实际显示区域由宿主独立测量。
                            assertTrue(manager.bindAppWidgetIdIfAllowed(id, ComponentName(app, format.provider), options(300, 56)))
                            val info = manager.getAppWidgetInfo(id)
                            if (format == ReadingWidgetFormat.Strip) {
                                assertEquals(AppWidgetProviderInfo.RESIZE_BOTH, info.resizeMode)
                                assertEquals(dp(40), info.minResizeHeight)
                            }
                            if (Build.VERSION.SDK_INT >= 31) {
                                assertEquals(if (format == ReadingWidgetFormat.Cover) 2 else 4, info.targetCellWidth)
                                assertEquals(if (format == ReadingWidgetFormat.Strip) 1 else 2, info.targetCellHeight)
                            }
                            val view = host.createView(activity, id, info)
                            view.setPadding(0, 0, 0, 0)
                            stack.addView(view, LinearLayout.LayoutParams(dp(size.first), dp(size.second)).apply { topMargin = dp(10) })
                            views[format] = view
                        }
                    }
                } finally { instrumentation.uiAutomation.dropShellPermissionIdentity() }
                val detail = views.getValue(ReadingWidgetFormat.Detail)
                val strip = views.getValue(ReadingWidgetFormat.Strip)
                val square = views.getValue(ReadingWidgetFormat.Cover)
                await("three distinct layouts should display the current book and cover") {
                    views.values.all { it.findViewById<TextView>(R.id.widget_title)?.text?.toString() == title &&
                        it.findViewById<View>(R.id.widget_placeholder)?.visibility == View.GONE } &&
                        detail.findViewById<View>(R.id.widget_meter)?.isShown == true &&
                        strip.findViewById<View>(R.id.widget_meter) == null && square.findViewById<View>(R.id.widget_panel) == null
                }
                capture(views, "light")
                app.store.update { it.copy(theme = "dark") }
                await("theme changes should reach existing instances") {
                    listOf(strip, detail).all {
                        it.findViewById<TextView>(R.id.widget_title)?.currentTextColor == baseAppColors(true, false).onSurface.toArgb()
                    }
                }
                capture(views, "dark")
                instrumentation.runOnMainSync { strip.layoutParams = strip.layoutParams.apply { height = dp(144) } }
                await("one-row cover should keep its proportions even in a two-row host") {
                    val art = strip.findViewById<View>(R.id.widget_cover)
                    strip.height == dp(144) && art.width > 0 && art.height in 1..(art.width * 3 / 2)
                }
                instrumentation.runOnMainSync { strip.layoutParams = strip.layoutParams.apply { height = dp(40) } }
                await("the cover and both text lines should fit at the strip's minimum height") {
                    val card = strip.findViewById<View>(R.id.widget_card)
                    val bounds = Rect()
                    strip.height == dp(40) && card.height in 1..strip.height &&
                        listOf(R.id.widget_cover, R.id.widget_title, R.id.widget_chapter).all { id ->
                            val child = strip.findViewById<View>(id)
                            child.height > 0 && child.getLocalVisibleRect(bounds) && bounds.height() == child.height
                        }
                }
                if (Build.VERSION.SDK_INT >= 31) {
                    instrumentation.runOnMainSync { detail.layoutParams = detail.layoutParams.apply { height = dp(104) } }
                    await("the 4×2 provider should fit a single row even without an options broadcast") {
                        detail.findViewById<View>(R.id.widget_meter) == null && detail.findViewById<View>(R.id.widget_next) != null &&
                            detail.findViewById<TextView>(R.id.widget_title)?.text?.toString() == title
                    }
                    instrumentation.runOnMainSync { detail.layoutParams = detail.layoutParams.apply { height = dp(144) } }
                    await("growing the same instance should restore the chapter and progress bar") {
                        detail.findViewById<View>(R.id.widget_meter)?.isShown == true
                    }
                }
            }
        } finally {
            host.stopListening()
            ids.forEach(host::deleteAppWidgetId)
            app.store.update { before }
            coverFile.delete()
        }
    }

    private fun capture(views: Map<ReadingWidgetFormat, AppWidgetHostView>, theme: String) {
        if (InstrumentationRegistry.getArguments().getString("widgetScreenshots") != "true") return
        instrumentation.waitForIdleSync()
        val bounds = mutableMapOf<ReadingWidgetFormat, Rect>()
        instrumentation.runOnMainSync {
            views.forEach { (format, view) ->
                val card = view.findViewById<View>(R.id.widget_card)
                val location = IntArray(2).also(card::getLocationOnScreen)
                bounds[format] = Rect(location[0], location[1], location[0] + card.width, location[1] + card.height)
            }
        }
        // RemoteViews 的视图树更新后，桌面有时还在合成上一帧。等实拍图的书卡底色也更新后再保存。
        val detail = bounds.getValue(ReadingWidgetFormat.Detail)
        val expected = baseAppColors(theme == "dark", false).surfaceContainerLow.toArgb()
        var screen = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val deadline = SystemClock.elapsedRealtime() + 5_000
        while (screen.getPixel(detail.right - dp(8), detail.centerY()) != expected) {
            check(SystemClock.elapsedRealtime() < deadline) { "Widget screenshot did not reach the $theme frame" }
            screen.recycle()
            SystemClock.sleep(60)
            screen = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        }
        val dir = app.getExternalFilesDir("widget-screenshots")
        for ((format, rect) in bounds) {
            val bitmap = Bitmap.createBitmap(screen, rect.left, rect.top, rect.width(), rect.height())
            File(dir, "${format.name.lowercase()}-$theme.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        screen.recycle()
    }
}
