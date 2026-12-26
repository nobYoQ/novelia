package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.catalog.formatApproximateCharacters
import cc.novelia.app.data.catalog.formatApproximateVisits
import cc.novelia.app.data.catalog.formatExactCharacters
import cc.novelia.app.ui.theme.motionClickable
import java.text.NumberFormat
import java.util.Locale

@Composable internal fun BookStatistics(total: Int, characters: Long?, visited: Long) {
    BookStatsRow { stacked ->
        BookStat(Icons.AutoMirrored.Outlined.List, "$total 章", Modifier.weight(.9f), stacked)
        BookCharacterCount(characters, Modifier.weight(1f), stacked)
        BookStat(Icons.Outlined.Visibility, formatApproximateVisits(visited),
            Modifier.weight(1.1f).testTag("book-visits"), stacked,
            exact = if(visited >= 1000) "${NumberFormat.getIntegerInstance(Locale.CHINA).format(visited)} 次浏览" else null,
            title = "浏览次数", exactTag = "exact-visits")
    }
}

@Composable internal fun BookStatsRow(content: @Composable RowScope.(stacked: Boolean) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        val stacked = maxWidth < 288.dp * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { content(stacked) }
    }
}

@Composable internal fun BookCharacterCount(characters: Long?, modifier: Modifier = Modifier, stacked: Boolean = false) {
    val count = characters?.takeIf { it >= 0 }
    BookStat(Icons.Outlined.TextFields, count?.let(::formatApproximateCharacters) ?: "字数未知",
        modifier.testTag("book-character-count"), stacked, exact = count?.let(::formatExactCharacters),
        title = "作品字数", exactTag = "exact-character-count")
}

@Composable internal fun BookStat(icon: ImageVector, label: String, modifier: Modifier, stacked: Boolean,
    exact: String? = null, title: String = "", exactTag: String = "", onOpen: (() -> Unit)? = null,
    showChevron: Boolean = false) {
    var expanded by remember(exact) { mutableStateOf(false) }
    val area = modifier.then(when {
        onOpen != null -> Modifier.motionClickable(onClick = onOpen)
        exact != null -> Modifier.motionClickable { expanded = !expanded }
        else -> Modifier.semantics(mergeDescendants = true) {}
    })
        .heightIn(min = 48.dp).padding(horizontal = 3.dp)
    val content = @Composable {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        if(!showChevron || stacked) Icon(icon, null, Modifier.size(16.dp), tint = detailIconColor())
        Text(label, style = detailMetaStyle(), textAlign = TextAlign.Center,
            color = if(showChevron) MaterialTheme.colorScheme.primary else color)
        if(showChevron && !stacked) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(15.dp), tint = color)
    }
    Box(area, contentAlignment = Alignment.Center) {
        if(stacked) Column(horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
        else Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) { content() }
        if(expanded && exact != null) BookStatBubble(title, exact, exactTag) { expanded = false }
    }
}
