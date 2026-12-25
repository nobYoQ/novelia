package cc.novelia.app.ui.components.book

import cc.novelia.app.data.model.displayLanguage
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.novelia.app.data.catalog.providers
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.ui.feedback.StickerIllustration
import cc.novelia.app.ui.feedback.Sticker
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.isMonochromeTheme

private val CoverStickers = listOf(Sticker.Reading, Sticker.Thinking, Sticker.Neutral, Sticker.Welcome)
private val CoverAccents = listOf(Color(0xFF537B57), Color(0xFF566EA0), Color(0xFF947055), Color(0xFF846697), Color(0xFF4D8085), Color(0xFF9E6876))

@Composable
internal fun DefaultBookCover(book: BookCard, modifier: Modifier = Modifier, showTitle: Boolean = true, thumbnail: Boolean = false) {
    // 贴纸沿用稳定变体；网络小说的颜色只由分级和连载状态决定。
    val variant = remember(book.ref.key) { stableCoverVariant(book.ref.key, CoverAccents.size) }
    val colors = MaterialTheme.colorScheme
    val monochrome = isMonochromeTheme()
    val flat = LocalEInkMode.current || monochrome
    val dark = colors.surface.luminance() < .5f
    val accent = when {
        flat -> colors.onSurface
        !book.ref.isWebNovel -> CoverAccents[variant]
        else -> webCoverPalette(book).accent
    }
    val background = if(flat) Modifier.background(colors.surface) else Modifier.background(Brush.verticalGradient(
        listOf(lerp(colors.surface, accent, if(dark) .38f else .18f), lerp(colors.surface, accent, .08f))))
    Box(modifier.then(background)) {
        Box(Modifier.fillMaxHeight().width(3.dp).background(accent.copy(alpha = if(monochrome) 1f else .65f)))
        val insets = if(thumbnail) PaddingValues(start = 5.dp, end = 3.dp)
            else PaddingValues(start = 8.dp, end = 6.dp, top = 7.dp, bottom = 6.dp)
        Column(Modifier.fillMaxSize().padding(insets), horizontalAlignment = Alignment.CenterHorizontally) {
            if(!thumbnail) Text(when {
                book.ref.isLocalSeries -> "总集"
                book.ref.isLocal -> "本地藏书"
                book.ref.isWenku -> "文库"
                else -> providers[book.ref.provider] ?: book.ref.provider
            },
                fontSize = 7.sp, lineHeight = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
            StickerIllustration(CoverStickers[variant % CoverStickers.size], Modifier.weight(1f).fillMaxWidth())
            if(showTitle && !thumbnail) {
                Spacer(Modifier.height(4.dp))
                Text(book.title, language = book.displayLanguage, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = if(variant % 2 == 0) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    color = colors.onSurface)
            }
        }
    }
}
