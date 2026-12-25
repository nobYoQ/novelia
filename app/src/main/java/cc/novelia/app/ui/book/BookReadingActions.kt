package cc.novelia.app.ui.book

import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.appControlShape
import cc.novelia.app.ui.theme.monochromeBorder
import cc.novelia.app.ui.theme.wallpaperCardColor
import cc.novelia.app.ui.components.base.AppButton
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import cc.novelia.app.R
import cc.novelia.app.data.library.ReadingDestination
import cc.novelia.app.ui.shelf.BookFavoriteState

@Composable internal fun BookReadingActions(destination: ReadingDestination?, continuing: Boolean,
    favoriteState: BookFavoriteState, onLocalFavorite: () -> Unit, onCloudFavorite: () -> Unit,
    onRead: () -> Unit, onDownload: () -> Unit, feedback: BookFavoriteFeedback? = null,
    updateSummary: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BookFavoriteActions(favoriteState, onLocalFavorite, onCloudFavorite, onDownload = onDownload, feedback = feedback)
        Surface(shape = appControlShape(DefaultShapes.large), border = monochromeBorder(),
            color = wallpaperCardColor(MaterialTheme.colorScheme.surfaceContainer)) {
            Column {
                ReadChapterButton(destination, continuing, onRead)
                updateSummary?.invoke()
            }
        }
    }
}

@Composable private fun ReadChapterButton(destination: ReadingDestination?, continuing: Boolean, onRead: () -> Unit) {
    AppButton(onClick = onRead, enabled = destination != null,
        modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp).testTag("book-read-action"),
        shape = DefaultShapes.large, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Icon(painterResource(R.drawable.ic_desktop_book), null, Modifier.size(26.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if(continuing) "继续阅读" else "开始阅读", style = MaterialTheme.typography.titleMedium)
            destination?.let { chapter ->
                Text(if(chapter.title.isBlank()) "第 ${chapter.number} 章" else chapter.label,
                    Modifier.testTag("book-resume-chapter"), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp))
    }
}
