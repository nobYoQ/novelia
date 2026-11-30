package cc.novelia.app.ui.reader.comic

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cc.novelia.app.reader.ComicPage
import cc.novelia.app.ui.components.base.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ComicPageActions(pages: List<ComicPage>, sections: List<ComicSection>, page: Int,
    pair: List<Int>, select: (Int) -> Unit, bookmarks: List<Int>, bookmark: (Int) -> Unit,
    export: (Int, Boolean) -> Unit, busy: Boolean, seek: (Int) -> Unit, close: () -> Unit) {
    AppSheet(onDismissRequest = close) {
        Column(Modifier.fillMaxWidth().comicPanelHeight()) {
            val chapter = sections[sections.sectionIndexAt(page)]
            ComicSheetHeader("漫画页操作", "${chapter.title} · 第 ${page - chapter.first + 1} 页", close)
            AppLazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                if (pair.size > 1) item {
                    ChoiceRow("选择原页", pair.map { "第 ${it + 1} 页" }, pair.indexOf(page)) { select(pair[it]) }
                }
                item { AppTextButton({ bookmark(page) }) { Text(if (page in bookmarks) "移除本页书签" else "添加本页书签") } }
                if (pages[page].text == null) item {
                    Row {
                        AppTextButton({ export(page, false) }, enabled = !busy) { Text("保存原图") }
                        AppTextButton({ export(page, true) }, enabled = !busy) { Text("分享原图") }
                    }
                }
                item {
                    HorizontalDivider()
                    Text("本书书签（${bookmarks.size}）", Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.titleSmall)
                }
                items(bookmarks, key = { it }) { target ->
                    val section = sections[sections.sectionIndexAt(target)]
                    AppTextButton({ seek(target); close() }) { Text("${section.title} · 第 ${target - section.first + 1} 页") }
                }
            }
        }
    }
}
