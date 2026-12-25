@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.shelf

import cc.novelia.app.ui.components.base.AppOutlinedButton
import cc.novelia.app.ui.components.base.AppDropdownMenu
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.FilterPanelExpandIcon
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FormatListNumbered
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.library.siteVolumeIds
import cc.novelia.app.data.library.wenkuSiteOrder
import cc.novelia.app.data.library.withWenkuSiteOrder
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.motionClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SiteOrderHint = "无法匹配的本地卷保留原顺序，排在末尾。新导入卷沿用所选方向。"

@Composable internal fun WenkuSiteOrderActions(c: AppController, parentKey: String, detail: WenkuDetail? = null,
    compact: Boolean = false, overview: Boolean = false) {
    var busy by remember(parentKey) { mutableStateOf(false) }
    var menu by remember(parentKey) { mutableStateOf(false) }
    fun sort(descending: Boolean) {
        menu = false
        if(busy) return
        busy = true
        c.action {
            try {
                val ref = BookRef.fromKey(parentKey)
                val stored = c.store.state.value.books.firstOrNull { it.book.ref == ref }?.book?.volumeIds.orEmpty()
                val ids = detail?.siteVolumeIds().orEmpty().ifEmpty {
                    if(stored.isNotEmpty()) siteVolumeIds(stored) else c.wenkuDetail(ref).siteVolumeIds()
                }
                require(ids.isNotEmpty()) { "网站暂无可用于排序的分卷目录" }
                c.store.update { it.withWenkuSiteOrder(parentKey, ids, descending) }
            } finally { busy = false }
        }
    }
    if(compact || overview) {
        Box(if(overview) Modifier.fillMaxWidth().padding(horizontal = 20.dp) else Modifier) {
            if(overview) {
                val library by c.store.state.collectAsStateWithLifecycle()
                val order by produceState("选择排序", parentKey, library.books, library.downloadLinks) {
                    // 手动移动分卷不会改变新导入卷的排序偏好，应以实际顺序为准。
                    val state = library
                    value = withContext(Dispatchers.Default) {
                        val parent = state.books.firstOrNull { it.book.ref.key == parentKey }
                        when {
                            parent == null || parent.volumeOrder.isEmpty() -> "选择排序"
                            parent.book.volumeIds.isEmpty() || parent.volumeOrder != state.wenkuSiteOrder(parent,
                                siteVolumeIds(parent.book.volumeIds), parent.siteVolumeOrderDescending) -> "自定义"
                            parent.siteVolumeOrderDescending -> "网站倒序"
                            else -> "网站正序"
                        }
                    }
                }
                SiteOrderOverviewRow(order, busy, menu) { menu = true }
            } else AppTextButton({ menu = true }, enabled = !busy) { Text(if(busy) "排序中…" else "排序") }
            AppDropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("网站正序") }, { sort(false) }, modifier = Modifier.testTag("wenku-site-order-ascending"))
                DropdownMenuItem({ Text("网站倒序") }, { sort(true) }, modifier = Modifier.testTag("wenku-site-order-descending"))
                if(overview) {
                    HorizontalDivider()
                    Text(SiteOrderHint, Modifier.widthIn(max = 256.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text("挂载分卷排序", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppOutlinedButton(onClick = { sort(false) }, enabled = !busy, modifier = Modifier.testTag("wenku-site-order-ascending")) { Text("网站正序") }
            AppOutlinedButton(onClick = { sort(true) }, enabled = !busy, modifier = Modifier.testTag("wenku-site-order-descending")) { Text("网站倒序") }
        }
        Text(if(busy) "正在读取网站分卷目录…" else SiteOrderHint,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun SiteOrderOverviewRow(order: String, busy: Boolean, expanded: Boolean, onOpen: () -> Unit) {
    Column {
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().testTag("wenku-site-order-toggle")
            .motionClickable(enabled = !busy, onClick = onOpen).heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.FormatListNumbered, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text("挂载分卷排序", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(if(busy) "排序中…" else order, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FilterPanelExpandIcon(expanded)
        }
    }
}
