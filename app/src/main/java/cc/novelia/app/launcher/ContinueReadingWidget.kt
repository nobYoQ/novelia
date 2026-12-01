package cc.novelia.app.launcher

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import androidx.core.graphics.drawable.toBitmap
import cc.novelia.app.MainActivity
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.R
import cc.novelia.app.data.images.CustomBookCover
import cc.novelia.app.data.library.continueReadingBook
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.MONOCHROME_APP_THEME
import cc.novelia.app.startup.StartupAppearance
import cc.novelia.app.ui.theme.appColorScheme
import cc.novelia.app.ui.components.book.bookRowStatus
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// 保留原组件的类名，升级后已放置的实例沿用原来的 appWidgetId。
open class ContinueReadingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = refresh(context)
    override fun onDeleted(context: Context, ids: IntArray) = refresh(context)
    override fun onDisabled(context: Context) = refresh(context)

    private fun refresh(context: Context) {
        val pending = goAsync()
        (context.applicationContext as NoveliaApplication).readingWidgets.refreshHosts {
            pending.finish()
        }
    }
}

class ReadingCoverWidget : ContinueReadingWidget()
class ReadingStripWidget : ContinueReadingWidget()

internal data class ReadingWidgetCard(
    val ref: BookRef, val title: String, val chapterTitle: String, val chapterNumber: Int?,
    val percent: Int?, val cover: String?,
)

internal fun LibraryState.readingWidgetCard(): ReadingWidgetCard? {
    val saved = continueReadingBook() ?: return null
    val book = saved.book
    val position = positions.getValue(book.ref.key)
    val status = bookRowStatus(book, saved, position, bookUpdates[book.ref.key])
    val title = if (book.ref.isLocal && book.title.substringAfterLast('.', "").lowercase() in setOf("epub", "txt", "srt"))
        book.title.substringBeforeLast('.').ifBlank { book.title } else book.title
    return ReadingWidgetCard(book.ref, title, position.title, position.chapterIndex?.takeIf { it >= 0 }?.plus(1),
        status.progress?.let { (it * 100).toInt() }, book.cover)
}

private data class WidgetContent(val card: ReadingWidgetCard?, val cover: CustomBookCover?, val appearance: StartupAppearance)

/** 桌面宿主可在应用进程退出后重建。重新绑定时从书库绘制第一帧，随后只观察卡面变化。 */
internal class ReadingWidgetUpdates(private val app: NoveliaApplication, private val scope: CoroutineScope) {
    private val manager get() = AppWidgetManager.getInstance(app)
    private val binding = Mutex()
    private var observer: Job? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    fun refreshHosts(onFinished: () -> Unit = {}) {
        scope.launch {
            try {
                binding.withLock {
                    observer?.cancelAndJoin()
                    val hosts = ReadingWidgetFormat.entries.associateWith { format ->
                        manager.getAppWidgetIds(ComponentName(app, format.provider))
                    }.filterValues { it.isNotEmpty() }
                    if (hosts.isEmpty()) return@withLock
                    val store = app.store
                    val contents = combine(store.state, store.recoveryIssue) { state, issue ->
                        if (issue == null) state.readingWidgetCard() else null
                    }.distinctUntilChanged().flatMapLatest { card ->
                        if (card == null) flowOf(null to null)
                        else store.bookCovers.observe(card.ref).map { cover -> card to cover }
                    }.combine(app.startupAppearance.state) { (card, cover), appearance -> WidgetContent(card, cover, appearance) }
                    var last = contents.first()
                    render(hosts, last)
                    observer = scope.launch {
                        contents.collect { next ->
                            if (next != last) {
                                render(hosts, next)
                                last = next
                            }
                        }
                    }
                }
            } finally {
                onFinished()
            }
        }
    }

    private suspend fun render(hosts: Map<ReadingWidgetFormat, IntArray>, content: WidgetContent) {
        val (card, custom, appearance) = content
        val image = (custom?.file ?: card?.cover)?.let { source ->
            val pixels = (200 * app.resources.displayMetrics.density).toInt().coerceIn(200, 480)
            val request = ImageRequest.Builder(app).data(source).size(pixels, pixels).scale(Scale.FIT).precision(Precision.EXACT)
                .allowHardware(false).networkCachePolicy(CachePolicy.DISABLED).apply {
                    if (custom != null) memoryCacheKey("widget:${custom.file.absolutePath}:${custom.revision}")
                }.build()
            app.imageLoader.execute(request).drawable?.toBitmap()
        }
        val intent = Intent(app, MainActivity::class.java).apply {
            action = if (card == null) DESKTOP_SHELF else DESKTOP_CONTINUE
            if (card != null) {
                // data 参与 PendingIntent 身份比较；旧卡片被点击时仍能打开当时显示的那本书。
                data = Uri.Builder().scheme("novelia-widget").authority("book").appendPath(card.ref.key).build()
                putExtra(DESKTOP_BOOK_KEY, card.ref.key)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val click = PendingIntent.getActivity(app, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val systemDark = app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val dark = appearance.theme == "dark" || (appearance.theme == "system" && systemDark)
        val colors = appColorScheme(appearance.theme == MONOCHROME_APP_THEME, appearance.palette, dark, dark && appearance.amoledBlack)
        for ((format, ids) in hosts) {
            for (id in ids) {
                val views = readingWidgetViews(format, manager.getAppWidgetOptions(id)) { layout, height ->
                    layout.render(app, card, image, colors, height).apply { setOnClickPendingIntent(R.id.widget_card, click) }
                }
                manager.updateAppWidget(id, views)
            }
        }
    }
}
