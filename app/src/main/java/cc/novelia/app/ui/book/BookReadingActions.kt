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
import androidx.compose.ui.graphics.vector.ImageVector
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
        BookReadingCard(if(continuing) "继续阅读" else "开始阅读",
            destination?.let { if(it.title.isBlank()) "第 ${it.number} 章" else it.label },
            onRead, enabled = destination != null, summary = updateSummary)
    }
}

@Composable internal fun BookReadingCard(title: String, subtitle: String?, onRead: () -> Unit,
    enabled: Boolean = true, leadingIcon: ImageVector? = null, summary: (@Composable () -> Unit)? = null) {
    Surface(shape = appControlShape(DefaultShapes.large), border = monochromeBorder(),
        color = wallpaperCardColor(MaterialTheme.colorScheme.surfaceContainer)) {
        Column {
            ReadButton(title, subtitle, enabled, leadingIcon, onRead)
            summary?.invoke()
        }
    }
}

@Composable private fun ReadButton(title: String, subtitle: String?, enabled: Boolean, leadingIcon: ImageVector?, onRead: () -> Unit) {
    AppButton(onClick = onRead, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp).testTag("book-read-action"),
        shape = DefaultShapes.large, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        if(leadingIcon == null) Icon(painterResource(R.drawable.ic_desktop_book), null, Modifier.size(26.dp))
        else Icon(leadingIcon, null, Modifier.size(26.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if(subtitle != null) Text(subtitle, Modifier.testTag("book-resume-chapter"),
                style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp))
    }
}
