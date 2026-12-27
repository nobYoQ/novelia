@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cc.novelia.app.ui.discover

import androidx.compose.foundation.layout.*
import cc.novelia.app.ui.components.base.AppHorizontalPager
import androidx.compose.foundation.pager.PagerState
import cc.novelia.app.ui.components.base.SectionTabs
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import cc.novelia.app.ui.components.book.BookTransitionGroup
import cc.novelia.app.ui.theme.appReducedMotion
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@Composable internal fun rememberDiscoverNavigation(pager: PagerState, onNavigate: () -> Unit): (Int) -> Unit {
    val scope = rememberCoroutineScope()
    val reducedMotion = appReducedMotion()
    val navigate by rememberUpdatedState(onNavigate)
    LaunchedEffect(pager) {
        // 等手势落定再结束编辑；拖出邻页又撤回时保留正在输入的草稿。
        snapshotFlow { pager.settledPage }.distinctUntilChanged().drop(1).collect { navigate() }
    }
    return remember(pager, scope, reducedMotion) {
        { section: Int ->
            navigate()
            scope.launch { if(reducedMotion) pager.scrollToPage(section) else pager.animateScrollToPage(section) }
            Unit
        }
    }
}

/** 分页位置是唯一的分区选择状态，搜索跳转、标签点击和滑动共用它。 */
@Composable internal fun DiscoverPager(
    pager: PagerState, onSelect: (Int) -> Unit, modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit,
) {
    val pages = rememberSaveableStateHolder()
    Column(modifier.fillMaxSize()) {
        val titles = listOf("为你发现", "网络小说", "文库小说")
        SectionTabs(pager.currentPage, titles, listOf("推荐", "网络", "文库"), "discover-tab", onSelect = onSelect)
        AppHorizontalPager(pager, Modifier.weight(1f).fillMaxWidth().testTag("discover-pager"), key = { it }) { section ->
            pages.SaveableStateProvider(section) {
                Box(Modifier.fillMaxSize().testTag("discover-section-$section")) {
                    // 同一本书可能同时出现在推荐和相邻的搜索结果页。
                    BookTransitionGroup(pager.currentPage == section) { content(section) }
                }
            }
        }
    }
}
