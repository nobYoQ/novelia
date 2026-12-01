package cc.novelia.app.launcher

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.os.BundleCompat
import cc.novelia.app.R

internal enum class ReadingWidgetFormat(
    val provider: Class<out ContinueReadingWidget>, val layout: Int, val width: Int, val height: Int,
) {
    Strip(ReadingStripWidget::class.java, R.layout.reading_strip_widget, 250, 52),
    Cover(ReadingCoverWidget::class.java, R.layout.reading_cover_widget, 128, 128),
    Detail(ContinueReadingWidget::class.java, R.layout.continue_reading_widget, 280, 136);

    companion object {
        fun forSize(width: Float, height: Float) = when {
            width >= 216 && height >= 104 -> Detail
            height < 96 || width >= 216 -> Strip
            else -> Cover
        }
    }
}

/** 新桌面给出每个方向的实际尺寸；旧桌面的最小宽高通常来自两个不同方向。 */
internal fun readingWidgetViews(preferred: ReadingWidgetFormat, options: Bundle,
    render: (ReadingWidgetFormat, Int) -> RemoteViews): RemoteViews {
    fun views(width: Float, height: Float) = render(ReadingWidgetFormat.forSize(width, height), height.toInt())
    if (Build.VERSION.SDK_INT >= 31) {
        val sizes = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            .orEmpty().filter { it.width > 0 && it.height > 0 }.distinct()
        if (sizes.size in 1..16) return RemoteViews(sizes.associateWith { views(it.width, it.height) })
    }
    fun dimension(key: String, fallback: Int) = (options.getInt(key).takeIf { it > 0 } ?: fallback).toFloat()
    val portrait = views(dimension(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, preferred.width),
        dimension(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, preferred.height))
    val landscape = views(dimension(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, preferred.width),
        dimension(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, preferred.height))
    return RemoteViews(landscape, portrait)
}

internal fun ReadingWidgetFormat.render(context: Context, card: ReadingWidgetCard?, cover: Bitmap?,
    colors: ColorScheme, height: Int): RemoteViews {
    val title = card?.title?.ifBlank { context.getString(R.string.widget_untitled) } ?: context.getString(R.string.widget_empty_title)
    val chapter = when {
        card == null -> context.getString(R.string.widget_empty_detail)
        card.chapterTitle.isNotBlank() -> card.chapterTitle
        card.chapterNumber != null -> context.getString(R.string.widget_chapter_number, card.chapterNumber)
        else -> context.getString(R.string.widget_known_position)
    }
    val progress = card?.percent?.let { context.getString(R.string.widget_progress, it) }
    return RemoteViews(context.packageName, layout).apply {
        setTextViewText(R.id.widget_title, title.take(200))
        setImageViewBitmap(R.id.widget_cover, cover)
        setViewVisibility(R.id.widget_placeholder, if (cover == null) View.VISIBLE else View.GONE)
        setContentDescription(R.id.widget_card, listOfNotNull(title, chapter, progress).joinToString("，").take(480))
        if (this@render == ReadingWidgetFormat.Cover) {
            setTextViewText(R.id.widget_progress, progress ?: chapter.take(200))
        } else {
            setTextViewText(R.id.widget_chapter, chapter.take(200))
            setInt(R.id.widget_panel, "setBackgroundColor", colors.surfaceContainerLow.toArgb())
            setTextColor(R.id.widget_title, colors.onSurface.toArgb())
            setTextColor(R.id.widget_chapter, colors.onSurfaceVariant.toArgb())
            setInt(R.id.widget_disc, "setColorFilter", colors.primaryContainer.toArgb())
            setInt(R.id.widget_next, "setColorFilter", colors.onPrimaryContainer.toArgb())
        }
        if (this@render == ReadingWidgetFormat.Detail) {
            val fontScale = context.resources.configuration.fontScale
            setInt(R.id.widget_title, "setMaxLines", if (height >= 130 * fontScale) 2 else 1)
            setTextColor(R.id.widget_heading, colors.primary.toArgb())
            setViewVisibility(R.id.widget_meter_row, if (progress == null) View.GONE else View.VISIBLE)
            card?.percent?.let { percent ->
                setTextViewText(R.id.widget_progress, progress)
                setTextColor(R.id.widget_progress, colors.primary.toArgb())
                setProgressBar(R.id.widget_meter, 100, percent, false)
                if (Build.VERSION.SDK_INT >= 31) {
                    setColorStateList(R.id.widget_meter, "setProgressTintList", ColorStateList.valueOf(colors.primary.toArgb()))
                    setColorStateList(R.id.widget_meter, "setProgressBackgroundTintList", ColorStateList.valueOf(colors.outlineVariant.toArgb()))
                }
            }
        }
    }
}
