package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.motionClickable

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun WenkuPublicationInfo(detail: WenkuDetail, onSearchName: (String) -> Unit,
    onBlockAuthor: (String) -> Unit, blockedAuthors: Set<String> = emptySet()) {
    val authors = remember(detail.authors) { detail.authors.map(String::trim).filter(String::isNotEmpty).distinct() }
    val artists = remember(detail.artists) { detail.artists.map(String::trim).filter(String::isNotEmpty).distinct() }
    val publisher = detail.publisher.orEmpty().trim()
    val imprint = detail.imprint.orEmpty().trim()
    if(authors.isEmpty() && artists.isEmpty() && publisher.isEmpty() && imprint.isEmpty()) return

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        HorizontalDivider()
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            // 窄屏将内容放在标签下方，大字号下改用单栏，保留完整人名和出版资料。
            val scale = LocalDensity.current.fontScale
            val columns = if(maxWidth < 224.dp * scale) 1 else 2
            val stacked = maxWidth / columns < 156.dp * scale
            FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = columns,
                horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if(authors.isNotEmpty()) ContributorField(Icons.Outlined.PersonOutline, "作者", authors, stacked,
                    Modifier.weight(1f).testTag("wenku-authors"), onSearchName, onBlockAuthor, blockedAuthors)
                if(artists.isNotEmpty()) ContributorField(Icons.Outlined.Draw, "插画", artists, stacked,
                    Modifier.weight(1f).testTag("wenku-artists"), onSearchName)
                if(publisher.isNotEmpty()) SelectionContainer(Modifier.weight(1f)) {
                    PublicationField(Icons.Outlined.Apartment, "出版社", publisher, stacked)
                }
                if(imprint.isNotEmpty()) SelectionContainer(Modifier.weight(1f)) {
                    PublicationField(Icons.Outlined.Book, "文库", imprint, stacked)
                }
            }
        }
    }
}

@Composable private fun ContributorField(icon: ImageVector, label: String, names: List<String>, stacked: Boolean,
    modifier: Modifier, onSearch: (String) -> Unit, onBlock: ((String) -> Unit)? = null, blocked: Set<String> = emptySet()) {
    var open by remember(names) { mutableStateOf(false) }
    Box(modifier.motionClickable { open = true }) {
        // 菜单关闭后重新开始选择手势，连续打开两次菜单时不触发双击选词。
        key(open) {
            SelectionContainer { PublicationField(icon, label, names.joinToString("、"), stacked, actionable = true) }
        }
        ContributorMenu(open, { open = false }, names, onSearch, onBlock, blocked)
    }
}

@Composable private fun PublicationField(icon: ImageVector, label: String, value: String, stacked: Boolean,
    actionable: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(Modifier.fillMaxWidth().heightIn(min = if(actionable) 48.dp else 38.dp).padding(vertical = 6.dp),
        verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp), tint = colors.primary)
            Text(label, if(stacked) Modifier.weight(1f) else Modifier.width(40.dp * LocalDensity.current.fontScale),
                style = type.bodySmall, color = colors.onSurfaceVariant)
            if(!stacked) Text(value, Modifier.weight(1f), style = type.bodyMedium)
            if(actionable) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        }
        if(stacked) Text(value, Modifier.padding(start = 24.dp), style = type.bodyMedium)
    }
}
