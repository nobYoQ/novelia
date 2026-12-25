@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.data.model.WenkuVolume
import cc.novelia.app.data.model.translatedTitleLanguage
import cc.novelia.app.ui.components.base.AppButton
import cc.novelia.app.ui.components.base.AppLazyColumn
import cc.novelia.app.ui.components.base.AppSheet
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.base.SectionTitle
import cc.novelia.app.ui.components.base.displayDate
import cc.novelia.app.ui.components.book.BookCover
import cc.novelia.app.ui.components.media.IllustrationViewer
import cc.novelia.app.ui.theme.motionClickable

internal val WenkuVolume.displayTitle: String?
    get() = titleZh?.takeIf(String::isNotBlank) ?: title.takeIf(String::isNotBlank)

@Composable internal fun WenkuPublicationSheet(
    ref: BookRef, detail: WenkuDetail, latest: WenkuVolume?, onDirectory: () -> Unit, dismiss: () -> Unit,
) {
    var cover by remember { mutableStateOf<String?>(null) }
    AppSheet(dismiss) {
        SectionTitle(if(latest != null) "出版分卷" else "出版目录")
        AppLazyColumn(fillHeight = false, contentPadding = PaddingValues(bottom = 16.dp)) {
            items(if(latest != null) listOf(latest) else detail.volumes) { volume ->
                val image = volume.coverHires?.takeIf(String::isNotBlank) ?: volume.cover?.takeIf(String::isNotBlank)
                val title = volume.displayTitle ?: volume.asin.ifBlank { detail.titleZh.ifBlank { detail.title } }
                val info = listOfNotNull(volume.publisher ?: detail.publisher, volume.imprint ?: detail.imprint)
                    .filter(String::isNotBlank).joinToString(" · ")
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    BookCover(BookCard(ref, title, cover = volume.cover?.takeIf(String::isNotBlank) ?: image),
                        if(image == null) Modifier else Modifier.motionClickable { cover = image }, useCustomCover = false)
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(title, style = MaterialTheme.typography.titleMedium, language = translatedTitleLanguage(volume.titleZh))
                            if(info.isNotEmpty()) Text(info, style = MaterialTheme.typography.bodyMedium)
                            volume.publishAt?.takeIf { it > 0 }?.let {
                                Text("${displayDate(it)} 出版", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            if(latest != null) item {
                AppButton(onDirectory, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text("查看出版目录")
                }
            }
        }
    }
    cover?.let { IllustrationViewer(it, imageLabel = "封面") { cover = null } }
}
