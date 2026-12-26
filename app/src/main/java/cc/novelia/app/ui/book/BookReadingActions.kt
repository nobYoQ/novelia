package cc.novelia.app.ui.book

import cc.novelia.app.ui.theme.DefaultShapes
import cc.novelia.app.ui.theme.LocalInterfaceFaces
import cc.novelia.app.ui.theme.appControlShape
import cc.novelia.app.ui.theme.isMonochromeTheme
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.R
import cc.novelia.app.data.library.ReadingDestination
import cc.novelia.app.ui.shelf.BookFavoriteState

@Composable internal fun BookReadingActions(destination: ReadingDestination?, continuing: Boolean,
    favoriteState: BookFavoriteState, onLocalFavorite: () -> Unit, onCloudFavorite: () -> Unit,
    onRead: () -> Unit, onDownload: () -> Unit, feedback: BookFavoriteFeedback? = null,
    updateSummary: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        BookFavoriteActions(favoriteState, onLocalFavorite, onCloudFavorite, onDownload = onDownload, feedback = feedback)
        BookReadingCard(if(continuing) "继续阅读" else "开始阅读",
            destination?.let { if(it.title.isBlank()) "第 ${it.number} 章" else it.label },
            onRead, enabled = destination != null, summary = updateSummary)
    }
}

@Composable internal fun BookReadingCard(title: String, subtitle: String?, onRead: () -> Unit,
    enabled: Boolean = true, leadingIcon: ImageVector? = null, volumeTitle: String? = null,
    summary: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val surface = if(isMonochromeTheme()) colors.surface else lerp(colors.surface, colors.primary, .06f)
    Surface(shape = appControlShape(DefaultShapes.large), border = monochromeBorder(),
        color = wallpaperCardColor(surface), contentColor = colors.onSurface) {
        Column {
            ReadButton(title, subtitle, volumeTitle, enabled, leadingIcon, onRead)
            summary?.invoke()
        }
    }
}

@Composable private fun ReadButton(title: String, subtitle: String?, volumeTitle: String?, enabled: Boolean,
    leadingIcon: ImageVector?, onRead: () -> Unit) {
    // 按两行字号确定高度，只随系统字号变化，不随书名或章节长度变化。
    val type = MaterialTheme.typography
    val subtitleStyle = detailMetaStyle()
    val height = with(LocalDensity.current) {
        maxOf(68.dp, type.titleMedium.lineHeight.toDp() + subtitleStyle.lineHeight.toDp() + 24.dp)
    }
    AppButton(onClick = onRead, enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(height).testTag("book-read-action"),
        shape = DefaultShapes.large, contentPadding = PaddingValues(horizontal = 16.dp)) {
        if(leadingIcon == null) Icon(painterResource(R.drawable.ic_desktop_book), null, Modifier.size(24.dp))
        else Icon(leadingIcon, null, Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = type.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if(subtitle != null) ReadingPosition(subtitle, volumeTitle, subtitleStyle)
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp))
    }
}

@Composable private fun ReadingPosition(subtitle: String, volumeTitle: String?, style: TextStyle) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val label = if(volumeTitle.isNullOrBlank()) subtitle else {
            val prefix = "$volumeTitle · "
            val faces = LocalInterfaceFaces.current
            val measurer = rememberTextMeasurer()
            fun width(text: String) = measurer.measure(faces.interfaceText(text), style, softWrap = false).size.width
            // 卷名和章名放不下时，至少给章节留半行，避免长文件名挤掉阅读位置。
            if(width(prefix) <= constraints.maxWidth / 2 || width(prefix + subtitle) <= constraints.maxWidth)
                prefix + subtitle else subtitle
        }
        val color = LocalContentColor.current
        Text(label, Modifier.testTag("book-resume-chapter"), style = style,
            color = if(isMonochromeTheme()) color else color.copy(alpha = color.alpha * .9f),
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}
