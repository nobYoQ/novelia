package cc.novelia.app.ui.book

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.motionClickable

@Composable internal fun WenkuPublicationInfo(detail: WenkuDetail, onSearchName: (String) -> Unit,
    onBlockAuthor: (String) -> Unit, blockedAuthors: Set<String> = emptySet()) {
    val authors = remember(detail.authors) { detail.authors.map(String::trim).filter(String::isNotEmpty).distinct() }
    val artists = remember(detail.artists) { detail.artists.map(String::trim).filter(String::isNotEmpty).distinct() }
    val publisher = detail.publisher.orEmpty().trim()
    val imprint = detail.imprint.orEmpty().trim()
    if(authors.isEmpty() && artists.isEmpty() && publisher.isEmpty() && imprint.isEmpty()) return

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        DetailDivider()
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            // 一栏至少留出标签、四字人名和操作箭头的空间，否则将内容移到标签下。
            val scale = LocalDensity.current.fontScale
            val columns = if(maxWidth < 224.dp * scale) 1 else 2
            val gutter = if(maxWidth < 320.dp) 12.dp else 20.dp
            val fieldWidth = if(columns == 1) maxWidth else (maxWidth - gutter) / 2
            val stacked = fieldWidth < 128.dp * scale
            val fields = buildList<@Composable (Modifier) -> Unit> {
                if(authors.isNotEmpty()) add { modifier ->
                    ContributorField("作者", authors, stacked, modifier.testTag("wenku-authors"),
                        onSearchName, onBlockAuthor, blockedAuthors)
                }
                if(artists.isNotEmpty()) add { modifier ->
                    ContributorField("插画", artists, stacked, modifier.testTag("wenku-artists"), onSearchName)
                }
                if(publisher.isNotEmpty()) add { modifier ->
                    SelectionContainer(modifier) { PublicationField("出版社", publisher, stacked) }
                }
                if(imprint.isNotEmpty()) add { modifier ->
                    SelectionContainer(modifier) { PublicationField("文库", imprint, stacked) }
                }
            }
            // 按实际存在的字段分行，避免大字号下流式布局漏排末尾的多行文本。
            Column {
                for(row in fields.chunked(columns)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gutter),
                        verticalAlignment = Alignment.CenterVertically) {
                        for(field in row) field(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable private fun ContributorField(label: String, names: List<String>, stacked: Boolean,
    modifier: Modifier, onSearch: (String) -> Unit, onBlock: ((String) -> Unit)? = null, blocked: Set<String> = emptySet()) {
    var open by remember(names) { mutableStateOf(false) }
    Box(modifier.motionClickable { open = true }) {
        // 菜单关闭后重新开始选择手势，连续打开两次菜单时不触发双击选词。
        key(open) {
            SelectionContainer { PublicationField(label, names.joinToString("、"), stacked, actionable = true) }
        }
        ContributorMenu(open, { open = false }, names, onSearch, onBlock, blocked)
    }
}

@Composable private fun PublicationField(label: String, value: String, stacked: Boolean,
    actionable: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(Modifier.fillMaxWidth().heightIn(min = if(actionable) 48.dp else 36.dp).padding(vertical = 6.dp),
        verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, if(stacked) Modifier.weight(1f) else Modifier.width(42.dp * LocalDensity.current.fontScale),
                style = type.bodyMedium, fontSize = 13.sp, color = colors.onSurfaceVariant)
            if(!stacked) Text(value, Modifier.weight(1f), style = type.bodyMedium)
            if(actionable) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
        }
        if(stacked) Text(value, style = type.bodyMedium)
    }
}
