package cc.novelia.app.ui.components.documents

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.files.comic.ComicSeriesChanges
import cc.novelia.app.ui.components.base.AppAlertDialog
import cc.novelia.app.ui.components.base.AppTextButton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow

internal class ComicImportReview {
    data class Choice(val title: String, val lines: List<String>, val accept: String, val decline: String,
        val answer: CompletableDeferred<Boolean> = CompletableDeferred())
    val pending = MutableStateFlow<Choice?>(null)

    private suspend fun choose(choice: Choice): Boolean {
        check(pending.compareAndSet(null, choice))
        return try { choice.answer.await() } finally { pending.compareAndSet(choice, null) }
    }

    suspend fun chapterLayout(name: String, chapters: List<Pair<String, Int>>) = choose(
        Choice("选择漫画分话方式", listOf("$name · 识别到 ${chapters.size} 话") + chapters.map { (title, count) -> "$title · $count 页" },
            "按目录分话", "整包作为一话"))

    suspend fun seriesUpdate(changes: ComicSeriesChanges) = choose(
        Choice("确认系列更新", buildList {
            changes.added.forEach { add("新增 · $it") }
            changes.revised.forEach { add("替换 · $it") }
            changes.renamed.forEach { (from, to) -> add("改名 · $from → $to") }
            changes.retained.forEach { add("保留本地话 · $it") }
        }, "确认更新", "取消"))
}

@Composable internal fun ComicImportReviewDialog(review: ComicImportReview, onDismiss: () -> Unit) {
    val pending by review.pending.collectAsStateWithLifecycle()
    val choice = pending ?: return
    AppAlertDialog(onDismissRequest = onDismiss, title = { Text(choice.title) }, text = {
        LazyColumn(Modifier.heightIn(max = 360.dp)) { items(choice.lines) { Text(it) } }
    }, confirmButton = {
        AppTextButton({ choice.answer.complete(true) }) { Text(choice.accept) }
    }, dismissButton = {
        AppTextButton({ choice.answer.complete(false) }) { Text(choice.decline) }
    })
}
