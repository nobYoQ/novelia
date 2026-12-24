package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.appRoundedCornerShape

/** 阅读页和速查列表共用同一份任务状态。 */
internal val ReferenceAiSession.taskLabel: String get() {
    val total = plan?.batches?.size ?: 0
    return when {
        saving -> "保存中"
        error != null -> "待处理"
        preview != null && !showProgress -> if(preview?.drafts.isNullOrEmpty()) "没有新词条" else "待预览"
        runError != null -> "待处理"
        paused -> "已暂停"
        job == null && !started -> "待发送"
        job == null && finished -> "待预览"
        job == null -> "待继续"
        !started -> scan?.let { "扫描 ${it.processed}/${it.total} 章" } ?: "正在扫描"
        groups.size > progress.summarized -> "汇总中 ${progress.summarized + 1}/${groups.size}"
        progress.extracted < total -> "提取中 ${progress.extracted + 1}/$total"
        else -> "正在合并"
    }
}

@Composable internal fun ReferenceAiTaskEntry(
    task: ReferenceAiSession, modifier: Modifier = Modifier, compact: Boolean = false, open: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val failed = task.error != null || task.runError != null && task.showProgress
    Surface(onClick = open, modifier = modifier.testTag(if(compact) "reader-ai-task" else "reference-ai-task"),
        shape = appRoundedCornerShape(if(compact) 24.dp else 16.dp),
        color = if(failed) colors.errorContainer else colors.secondaryContainer,
        contentColor = if(failed) colors.onErrorContainer else colors.onSecondaryContainer,
        shadowElevation = if(compact) 2.dp else 0.dp) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(if(failed) Icons.Outlined.ErrorOutline else Icons.Outlined.AutoAwesome, null, Modifier.size(18.dp))
            Text("词条助手 · ${task.taskLabel}", Modifier.weight(1f, fill = !compact),
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ChevronRight, "打开整理任务", Modifier.size(18.dp))
        }
    }
}
