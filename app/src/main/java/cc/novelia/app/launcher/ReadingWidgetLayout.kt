package cc.novelia.app.launcher

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.os.Build
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import cc.novelia.app.R

internal enum class ReadingWidgetFormat(
    val provider: Class<out ContinueReadingWidget>, val layout: Int,
) {
    Strip(ReadingStripWidget::class.java, R.layout.reading_strip_widget),
    Cover(ReadingCoverWidget::class.java, R.layout.reading_cover_widget),
    Detail(ContinueReadingWidget::class.java, R.layout.continue_reading_widget),
}

internal fun readingWidgetViews(preferred: ReadingWidgetFormat, fontScale: Float,
    render: (format: ReadingWidgetFormat, titleLines: Int) -> RemoteViews): RemoteViews {
    if (preferred != ReadingWidgetFormat.Detail || Build.VERSION.SDK_INT < 31) return render(preferred, 2)
    // 由 AppWidgetHostView 按最终测量值选布局。部分桌面给三个组件上报同一尺寸，或者缩放后未更新 options。
    // 面积最小的一项也是未测量或不支持按尺寸选择的宿主显示的默认书卡。
    val tall = maxOf(130f, 130f * fontScale)
    return RemoteViews(mapOf(
        SizeF(1f, 1f) to render(preferred, 2),
        SizeF(96f, 48f) to render(ReadingWidgetFormat.Strip, 1),
        SizeF(96f, 96f) to render(ReadingWidgetFormat.Cover, 2),
        SizeF(216f, 48f) to render(ReadingWidgetFormat.Strip, 1),
        // Pixel 桌面 4×1 的实际内容区可达 104dp 高，仍应显示单行横条。
        SizeF(216f, 112f) to render(preferred, 1),
        SizeF(216f, tall) to render(preferred, 2),
    ))
}

internal fun ReadingWidgetFormat.render(context: Context, card: ReadingWidgetCard?, cover: Bitmap?,
    colors: ColorScheme, titleLines: Int): RemoteViews {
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
            setInt(R.id.widget_title, "setMaxLines", titleLines)
            setTextViewText(R.id.widget_heading, context.getString(R.string.desktop_continue))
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
