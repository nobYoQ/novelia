@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.chapters.*
import cc.novelia.app.data.library.chapterCacheRange
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.book.cachedChapterSnapshot
import cc.novelia.app.ui.components.book.rememberOfflineTask
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.LocalEInkMode

@Composable internal fun ChapterCacheDialog(
    c: AppController, ref: BookRef, toc: List<TocItem>, current: String?,
    queue: ChapterCacheQueue = c.app.chapterCacheQueue, detail: WebDetail? = null,
    fillMissing: Boolean = false, onDismiss: () -> Unit,
) {
    val directory = remember(toc) { toc.chapterIds() }
    val count = directory.size
    val key = ChapterCacheKey(ref, c.session.capture())
    val cached = cachedChapterSnapshot(c.store, ref, toc)
    val (generation, task, checked) = rememberOfflineTask(c.store, key, queue, directory, cached)
    val busy = task?.busy == true
    val firstChapter = remember(directory, current) { (directory.indexOf(current) + 1).coerceAtLeast(1) }
    var first by remember(key) { mutableStateOf(firstChapter.toString()) }
    var last by remember(key) { mutableStateOf((firstChapter + 19).coerceAtMost(count).toString()) }
    var wifiOverride by remember(key) { mutableStateOf<Boolean?>(null) }
    val wifi = wifiOverride ?: task?.plan?.wifiOnly ?: c.store.state.value.wifiOnly
    var error by remember(key, generation) { mutableStateOf<String?>(null) }
    var editing by remember(key, generation) { mutableStateOf(false) }
    var missingMode by remember(key, generation) { mutableStateOf(fillMissing) }
    val showTask = task != null && (busy || !editing && !task.succeeded)
    val coverage = remember(directory, cached, current) { cached?.let { chapterCoverage(directory, it, current) } }
    val effective = if(showTask && !busy && cached != null)
        task.plan.reconcile(directory, cached) else null
    val left = effective?.ids?.count { it !in cached.orEmpty() } ?: 0
    val canStart = !busy && checked && cached != null && count > 0
    val closeOnly = !busy && (if(showTask) left == 0 else missingMode && coverage?.missing == 0)

    fun start(only: Set<String>? = null) {
        if(!canStart) return
        if(key.binding != c.session.capture() || generation != c.store.chapterGeneration(ref)) {
            error = "账号、书源或缓存已变化，请重新打开本书"
            return
        }
        val request = try {
            when {
                showTask -> effective?.resume(key, generation, directory, cached, wifi, detail, only)
                missingMode -> coverage?.nextMissing?.takeIf { it.isNotEmpty() }?.let {
                    ChapterCacheRequest(key, generation, ChapterCheckpoint(it, wifi), detail)
                }
                else -> {
                    val ids = chapterCacheRange(toc, first.toIntOrNull() ?: 0, last.toIntOrNull() ?: 0)
                    ChapterCacheRequest(key, generation, ChapterCheckpoint(ids, wifi), detail)
                }
            }
        } catch(e: IllegalArgumentException) {
            error = e.message
            return
        }
        if(request == null) {
            error = "所选章节已缓存或已不在目录中"
            return
        }
        error = null
        editing = false
        queue.start(request)
    }

    AppAlertDialog(onDismissRequest = onDismiss, title = {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            key(key) { ChapterCacheResultIcon(task?.succeeded == true && !editing && error == null, Modifier.testTag("chapter-cache-icon")) }
            Text(when {
                showTask -> "离线缓存任务"
                missingMode -> "补齐缺失章节"
                else -> "选择离线缓存范围"
            })
        }
    }, text = {
        key(showTask, missingMode, key) {
            AppScrollColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if(showTask) {
                    val plan = effective ?: task.plan
                    val done = if(effective != null) plan.ids.size - left else task.completed
                    val pending = (plan.ids.size - done - plan.failures.size).coerceAtLeast(0)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(remember(plan.ids, directory) { chapterRangeLabel(plan.ids, directory) },
                            Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text("${done * 100 / plan.ids.size}%", style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    if(!LocalEInkMode.current) AppLinearProgressIndicator(
                        progress = { done.toFloat() / plan.ids.size }, modifier = Modifier.fillMaxWidth())
                    if(busy) Text("正在缓存 $done / ${plan.ids.size} 章")
                    Text("已缓存 $done 章 · 失败 ${plan.failures.size} 章 · 待处理 $pending 章",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("cache-task-counts"))
                    if(!busy && cached != null && left == 0) {
                        Text(if(effective == null) "原任务章节已不在当前目录中。" else "任务范围内的章节已全部缓存。")
                    } else task.result?.let { Text(it) }
                    if(task.stop == CacheStop.Storage) AppTextButton(onClick = {
                        onDismiss()
                        c.go("chapter-cache")
                    }) { Text("管理缓存") }
                    if(!busy && effective != null && plan.ids.size != task.total) {
                        Text("目录已更新，已跳过不在目录中的章节。", style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    if(task?.succeeded == true && !editing) Text(task.result.orEmpty())
                    if(missingMode) {
                        if(coverage == null) Text("正在核对本机缓存…")
                        else {
                            Text("共 $count 章，已缓存 ${coverage.cached} 章，缺失 ${coverage.missing} 章。")
                            if(coverage.nextMissing.isNotEmpty()) Text(chapterRangeLabel(coverage.nextMissing, directory))
                            if(coverage.missing > MAX_CACHE_BATCH) Text("本次按目录顺序补齐前 $MAX_CACHE_BATCH 个缺章，完成后可继续下一批。")
                        }
                    } else {
                        Text("共 $count 章，按目录正序编号。每批最多 $MAX_CACHE_BATCH 章，自动跳过已有缓存。")
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            AppTextField(first, { first = it.filter(Char::isDigit).take(7) }, label = { Text("起始章") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f).testTag("cache-first"))
                            AppTextField(last, { last = it.filter(Char::isDigit).take(7) }, label = { Text("结束章") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f).testTag("cache-last"))
                        }
                    }
                    Text("缓存预算 256 MB，超出时会自动清理较旧内容。", style = MaterialTheme.typography.bodySmall)
                }
                if(!busy && !closeOnly) Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(wifi, role = Role.Switch, onValueChange = { wifiOverride = it }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("仅 Wi-Fi 缓存", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    AppSwitch(wifi, onCheckedChange = null)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if(!busy) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if(showTask && effective != null && effective.failures.isNotEmpty()) {
                        AppTextButton(onClick = { start(effective.failures.keys) }, enabled = canStart) { Text("仅重试失败") }
                    }
                    if(showTask || missingMode) AppTextButton(onClick = {
                        editing = true; missingMode = false; error = null
                    }) { Text("重新选范围") }
                    if((!missingMode || showTask) && (coverage?.missing ?: 0) > left) AppTextButton(onClick = {
                        editing = true; missingMode = true; error = null
                    }) { Text("补齐全书缺章") }
                }
                if(showTask) {
                    val failures = (effective ?: task.plan).failures
                    if(failures.isNotEmpty()) FailedChapters(directory, toc, failures, canStart) { start(setOf(it)) }
                }
            }
        }
    }, confirmButton = {
        when {
            busy -> AppTextButton(onClick = onDismiss) { Text("后台继续") }
            closeOnly -> AppTextButton(onClick = onDismiss) { Text("关闭") }
            else -> AppTextButton(enabled = canStart && (!missingMode || showTask || coverage?.nextMissing?.isNotEmpty() == true),
                onClick = { start() }) {
                Text(when {
                    showTask -> "补齐剩余 $left 章"
                    missingMode -> "补齐 ${coverage?.nextMissing?.size ?: 0} 章"
                    else -> "开始缓存"
                })
            }
        }
    }, dismissButton = {
        if(busy) AppTextButton(onClick = { queue.cancel(key) }) { Text("取消缓存") }
        else if(!closeOnly) AppTextButton(onClick = onDismiss) { Text("关闭") }
    })
}

private fun chapterRangeLabel(ids: List<String>, directory: List<String>): String {
    val first = directory.indexOf(ids.first()) + 1
    val last = directory.indexOf(ids.last()) + 1
    return when {
        first <= 0 || last <= 0 -> "本批共 ${ids.size} 章"
        first == last -> "第 $first 章"
        last - first + 1 == ids.size -> "第 $first–$last 章"
        ids.size <= 5 -> {
            val numbers = ids.map { directory.indexOf(it) + 1 }
            if(0 in numbers) "本批共 ${ids.size} 章" else "第 ${numbers.joinToString("、")} 章"
        }
        else -> "第 $first–$last 章 · 选中 ${ids.size} 章"
    }
}

@Composable private fun FailedChapters(
    directory: List<String>, toc: List<TocItem>, failures: Map<String, ChapterFailure>,
    enabled: Boolean, retry: (String) -> Unit,
) {
    var limit by remember { mutableIntStateOf(5) }
    val titles = remember(toc) { toc.associate { it.chapterId to it.title } }
    val indices = remember(directory) { directory.withIndex().associate { it.value to it.index + 1 } }
    HorizontalDivider()
    Text("失败章节", style = MaterialTheme.typography.titleSmall)
    failures.entries.sortedBy { indices[it.key] }.take(limit).forEach { (id, why) ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val title = titles[id]?.takeIf { it.isNotBlank() }
                Text("第 ${indices[id] ?: "?"} 章" + (title?.let { " · $it" } ?: ""), maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(why.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            AppTextButton(onClick = { retry(id) }, enabled = enabled && id in indices,
                modifier = Modifier.testTag("cache-retry-${indices[id]}")) { Text("重试") }
        }
    }
    if(limit < failures.size) AppTextButton(onClick = { limit += 10 }) { Text("查看更多失败章节") }
}
