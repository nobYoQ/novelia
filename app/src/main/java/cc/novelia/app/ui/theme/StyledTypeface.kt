package cc.novelia.app.ui.theme

import android.content.Context
import android.graphics.Typeface
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import cc.novelia.app.data.model.FontAppearance

internal fun FontAppearance.androidStyle() = when (this) {
    FontAppearance.Regular -> Typeface.NORMAL
    FontAppearance.Bold -> Typeface.BOLD
    FontAppearance.Italic -> Typeface.ITALIC
    FontAppearance.BoldItalic -> Typeface.BOLD_ITALIC
}

internal fun combinedTypefaceStyle(base: Int, appearance: FontAppearance, emphasis: Int): Int {
    val styles = base or appearance.androidStyle() or emphasis
    val bold = styles and Typeface.BOLD != 0
    val italic = styles and Typeface.ITALIC != 0
    return when {
        bold && italic -> Typeface.BOLD_ITALIC
        bold -> Typeface.BOLD
        italic -> Typeface.ITALIC
        else -> Typeface.NORMAL
    }
}

/** 将排版自身的强调叠加到用户的基础字形，Compose 和 StaticLayout 共用同一原生字体。 */
internal fun FontFace.nativeTypeface(emphasis: Int = Typeface.NORMAL): Typeface {
    val target = combinedTypefaceStyle(typeface.style, appearance, emphasis)
    val base = if (target and Typeface.BOLD != 0) boldTypeface ?: typeface else typeface
    return if (target == base.style) base else Typeface.create(base, target)
}

internal fun FontFace.composeFamily() = FontFamily(FontAppearance.entries.map { emphasis ->
    val style = emphasis.androidStyle()
    ResolvedFont(nativeTypeface(style),
        if (style and Typeface.BOLD != 0) FontWeight.Bold else FontWeight.Normal,
        if (style and Typeface.ITALIC != 0) FontStyle.Italic else FontStyle.Normal)
})

// FontFamily(nativeTypeface) 在选择字重时总是返回同一个 Typeface；显式提供四种组合。
private data class ResolvedFont(val face: Typeface, override val weight: FontWeight, override val style: FontStyle) :
    AndroidFont(FontLoadingStrategy.Blocking, Loader, FontVariation.Settings()) {
    private object Loader : TypefaceLoader {
        override fun loadBlocking(context: Context, font: AndroidFont) = (font as ResolvedFont).face
        override suspend fun awaitLoad(context: Context, font: AndroidFont) = loadBlocking(context, font)
    }
}
