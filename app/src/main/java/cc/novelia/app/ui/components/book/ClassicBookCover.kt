package cc.novelia.app.ui.components.book

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.displayLanguage
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.appBookCoverShape
import cc.novelia.app.ui.theme.isMonochromeTheme

/** 发现网格和书架经典网格共用叠字封面，渐变随封面离场，书名独立移动到详情标题。 */
@Composable internal fun BoxScope.ClassicBookCover(
    book: BookCard, compact: Boolean = false, progress: (@Composable () -> Unit)? = null,
) {
    val solid = LocalEInkMode.current || isMonochromeTheme()
    val backdrop = if(solid) Modifier.background(Color.Black) else Modifier.background(
        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .9f))))
    // 发现页没有进度行，沿用原有的标题边距和三行空间。
    val top = when { compact -> 4.dp; solid -> 8.dp; progress == null -> 36.dp; else -> 32.dp }
    val bottom = when { compact -> 4.dp; progress == null -> 12.dp; else -> 10.dp }
    val shortTitle = compact || (progress != null && LocalDensity.current.fontScale > 1.3f)
    Box(Modifier.matchParentSize().bookCoverTransition(book).clip(appBookCoverShape())) {
        BookCover(book, Modifier.matchParentSize().clearAndSetSemantics {}, showFallbackTitle = false)
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(backdrop)
            .padding(start = if(compact) 6.dp else 10.dp, end = if(compact) 6.dp else 10.dp,
                top = top, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(if(compact) 2.dp else 4.dp)) {
            Text(book.title, Modifier.bookTitleTransition(book.ref.key), language = book.displayLanguage,
                color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = if(shortTitle) 2 else 3, overflow = TextOverflow.Ellipsis)
            progress?.invoke()
        }
    }
}
