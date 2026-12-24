package cc.novelia.app.ui.reader

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.referenceai.ReferenceAiConfig
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.LocalEInkMode
import cc.novelia.app.ui.theme.appRoundedCornerShape
import kotlinx.coroutines.delay

private val listPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 14.dp)

@Composable internal fun ColumnScope.AiScanStatus(state: ReferenceAiSession) {
    val scan = state.scan
    AppScrollColumn(Modifier.weight(1f).fillMaxWidth(), contentModifier = Modifier.padding(listPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if(scan == null) AiHint("正在读取目录…")
        else {
            Text("已检查 ${scan.processed} / ${scan.total} 章", style = MaterialTheme.typography.titleMedium)
            AppLinearProgressIndicator({ scan.processed.toFloat() / scan.total }, Modifier.fillMaxWidth())
            Text(scan.title, style = MaterialTheme.typography.bodyMedium)
            AiHint("${scan.characters} 字符 · ${scan.passages} 个片段" + if(scan.missing > 0) " · 缺少 ${scan.missing} 章" else "")
            if(state.complete) AiHint("匹配 ${scan.matched} / ${state.targets.size} 个词条")
        }
        AiHint("本地扫描，尚未发送")
    }
    AiFooter { AppOutlinedButton({ state.job?.cancel() }, Modifier.fillMaxWidth()) { Text("取消扫描") } }
}

@Composable internal fun ColumnScope.AiConfirmation(plan: ReferenceAiPlan, config: ReferenceAiConfig, currentChapter: Int) {
    var open by remember { mutableIntStateOf(-1) }
    AppLazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = listPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(config.model, style = MaterialTheme.typography.titleMedium)
                    AiHint(config.url().toString())
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HorizontalDivider(Modifier.padding(bottom = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(plan.chapters.aiLabel, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text("共 ${plan.batches.size} 批", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                AiHint("${plan.passageCount} 个片段 · ${plan.characters} 字符" +
                    if(plan.batches.first().mainOnly) " · 仅主要人物" else "")
                if(plan.missing.isNotEmpty()) AiHint("跳过 ${plan.missing.size} 章未缓存正文（${plan.missing.joinToString("、", limit = 12)}）")
                val scope = when {
                    plan.readOnly -> "已截到阅读位置"
                    plan.chapters.last >= currentChapter -> "含整章，可能包含未读内容"
                    else -> "仅含前面章节"
                }
                AiHint("$scope · 保存后全书可见")
                if(plan.batches.first().summaryOnly) AiHint("只补简介和别名，不新增关系")
                if(plan.unmatched > 0) AiHint("${plan.unmatched} 个词条未匹配 · ${plan.unmatchedNames.joinToString("、")}")
                if(plan.sampledOut > 0) AiHint("长章抽样 · 省去 ${plan.sampledOut} 字符")
            }
        }
        plan.batches.forEachIndexed { i, batch ->
            item("header-$i") {
                Surface(onClick = { open = if(open == i) -1 else i }, shape = appRoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("第 ${i + 1} 批 · ${batch.rangeLabel}", style = MaterialTheme.typography.titleSmall)
                            AiHint("${batch.passages.size} 个片段 · ${batch.characters} 字符")
                            if(batch.targets.isNotEmpty()) AiHint(batch.targets.joinToString("、") { it.name })
                        }
                        FilterPanelExpandIcon(open == i, if(open == i) "收起本批原文" else "查看本批原文")
                    }
                }
            }
            if(open == i) itemsIndexed(batch.passages) { index, passage ->
                Text("${index + 1} · ${passage.location}    ${passage.text}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable internal fun ColumnScope.AiGenerationProgress(
    state: ReferenceAiSession, plan: ReferenceAiPlan, resume: () -> Unit, review: () -> Unit,
) {
    val summarizing = state.groups.isNotEmpty()
    val progress = state.progress
    val done = if(summarizing) progress.summarized else progress.extracted
    val total = if(summarizing) state.groups.size else plan.batches.size
    val finished = state.finished
    val running = state.job != null
    val list = rememberContentLazyListState()
    val error = state.error ?: state.runError
    LaunchedEffect(summarizing, done) {
        if(done < total && list.layoutInfo.visibleItemsInfo.none { it.index == done }) list.scrollToItem(done)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).testTag("ai-progress"),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if(summarizing) "汇总 $done / $total 组" else "已完成 $done / $total 批", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(when {
                running -> state.status
                error != null -> "未完成"
                state.paused -> "已暂停"
                finished -> "已完成"
                else -> "未完成"
            }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        AppLinearProgressIndicator({ done.toFloat() / total }, Modifier.fillMaxWidth())
        val stats = buildList {
            if(summarizing) add("已提取 ${plan.batches.size} 批")
            add("提取 ${progress.findings} 条")
            if(progress.skipped > 0) add("跳过 ${progress.skipped} 条")
            if(state.tokens.isNotBlank()) add(state.tokens)
        }
        AiHint(stats.joinToString(" · "))
        if(!running && !finished && state.preview != null) {
            AiHint("继续整理会保留已应用的修改和勾选。新词条默认勾选，后续被筛掉的候选不再显示。")
        }
    }
    AppLazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = listPadding,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(total) { i ->
            val group = state.groups.getOrNull(i)
            val batch = if(group == null) plan.batches[i] else null
            val result = if(group == null && i < done) state.pipeline?.result(i) else null
            val complete = i < done
            val active = i == done
            val failed = active && error != null && !running
            val scheme = MaterialTheme.colorScheme
            Surface(shape = appRoundedCornerShape(16.dp),
                color = if(active) scheme.secondaryContainer else scheme.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().padding(14.dp).testTag("ai-batch-$i"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(when {
                            complete -> Icons.Outlined.CheckCircle
                            failed -> Icons.Outlined.ErrorOutline
                            else -> Icons.Outlined.Schedule
                        }, null, Modifier.size(18.dp), tint = if(failed) scheme.error else scheme.primary)
                        Text(if(batch != null) "第 ${i + 1} 批 · ${batch.rangeLabel}" else "第 ${i + 1} 组 · 汇总简介与关系", Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall)
                        if(active && running) AiElapsed(state.batchStarted)
                        else Text(when {
                            complete -> "已完成"
                            failed -> "失败"
                            active && state.paused -> "已暂停"
                            else -> "等待"
                        }, style = MaterialTheme.typography.labelMedium, color = if(failed) scheme.error else scheme.onSurfaceVariant)
                    }
                    if(batch != null && !complete) AiHint("${batch.passages.size} 个片段 · ${batch.characters} 字符")
                    if(result != null && result.findings.isEmpty()) AiHint("无匹配词条")
                    val names = group?.profiles?.map { it.sourceName } ?: result?.findings?.map { it.name }
                        ?: batch?.targets.orEmpty().map { it.name }
                    if(names.isNotEmpty()) Text(names.distinct().joinToString("、"), style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if(active && running) AppLinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
    }
    AiFooter(error) {
        if(running) AppOutlinedButton({ state.job?.cancel() }, Modifier.fillMaxWidth()) { Text("暂停整理") }
        else {
            if(!finished && progress.extracted > 0) AppTextButton(review, Modifier.fillMaxWidth()) {
                Text(if(summarizing || done == total) "预览已有结果" else "预览已完成的 $done 批")
            }
            if(finished) AppButton(review, Modifier.fillMaxWidth()) { Text("查看预览") }
            else AppButton(resume, Modifier.fillMaxWidth().testTag("ai-send")) {
                Text(if(summarizing || done == total) "继续汇总" else "继续提取")
            }
        }
    }
}

@Composable private fun AiElapsed(start: Long) {
    val eink = LocalEInkMode.current
    val seconds by produceState(0L, start, eink) {
        while(start > 0) {
            value = (SystemClock.elapsedRealtime() - start) / 1000
            delay(if(eink) 5000 else 1000)
        }
    }
    Text("等待 $seconds 秒", style = MaterialTheme.typography.labelMedium)
}
