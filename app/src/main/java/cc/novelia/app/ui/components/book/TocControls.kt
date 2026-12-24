package cc.novelia.app.ui.components.book

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.AppText
import cc.novelia.app.ui.components.base.AppTextField
import cc.novelia.app.ui.components.base.searchClearIcon

/** 详情目录和阅读侧栏共用。窄栏省下搜索图标的位置，保留输入和清空操作。 */
@Composable internal fun TocControls(
    query: String, onQuery: (String) -> Unit,
    reversed: Boolean, onReverse: () -> Unit,
    canLocate: Boolean, onLocate: () -> Unit,
    queryTag: String,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 360.dp
        Row(Modifier.fillMaxWidth().padding(start = if(compact) 12.dp else 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AppTextField(query, onQuery, Modifier.weight(1f).testTag(queryTag), singleLine = true,
                label = { AppText("搜索章节", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = if(compact) null else ({ Icon(Icons.Outlined.Search, null) }),
                trailingIcon = searchClearIcon(query, { onQuery("") }, compact = compact))
            ChapterOrderButton(reversed, onReverse, Modifier.heightIn(min = 48.dp))
            AppIconButton(onClick = onLocate, enabled = canLocate) {
                Icon(Icons.Outlined.MyLocation, contentDescription = "定位当前")
            }
        }
    }
}
