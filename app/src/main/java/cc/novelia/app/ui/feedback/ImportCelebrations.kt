package cc.novelia.app.ui.feedback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cc.novelia.app.files.importing.ImportItem
import cc.novelia.app.files.importing.ImportStatus
import cc.novelia.app.ui.downloads.rememberDownloadImporter
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.shelf.rememberDocumentImporter
import kotlinx.coroutines.flow.StateFlow

/** 在对应的导航项内观察现有导入任务，保留页面中的结果详情和重试入口。 */
@Composable
internal fun ObserveImportCelebrations(c: AppController, route: String?) {
    when(route) {
        "shelf" -> ObserveImportBatch(c, rememberDocumentImporter(c).state, { it.running }) { batch ->
            batch.items.takeIf { batch.error == null }
        }
        "downloads" -> ObserveImportBatch(c, rememberDownloadImporter(c.app).state, { it.running }) { it.items }
    }
}

@Composable
private fun <T> ObserveImportBatch(
    c: AppController, state: StateFlow<T>, running: (T) -> Boolean, results: (T) -> List<ImportItem>?,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(c, lifecycle, state) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // 每次返回前台重新观察，已结束的批次不补播。
            var wasRunning = false
            state.collect { batch ->
                val active = running(batch)
                if(wasRunning && !active) {
                    val items = results(batch)
                    if(!items.isNullOrEmpty() && items.all { it.status == ImportStatus.Success }) {
                        c.celebrate("导入完成 · 共 ${items.size} 项", Sticker.Celebrate)
                    }
                }
                wasRunning = active
            }
        }
    }
}
