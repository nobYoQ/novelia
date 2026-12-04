package cc.novelia.app.ui.reader

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.Operation
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import cc.novelia.app.data.model.*
import cc.novelia.app.reader.ReaderFontStore
import cc.novelia.app.reader.FontDownloadProgress
import cc.novelia.app.reader.RecommendedFontWork
import cc.novelia.app.reader.RecommendedFonts
import cc.novelia.app.reader.shortLabel
import cc.novelia.app.ui.account.ProfileMenuRow
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

@Composable internal fun InterfaceFontSummary(fonts: LanguageFonts) {
    val effective = fonts.withInterfaceDefaults()
    val style = MaterialTheme.typography.bodySmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        for (language in FontLanguage.entries) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(language.label, style = style, color = muted)
                Text(effective[language]?.shortLabel ?: "系统默认", Modifier.weight(1f), style = style,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text((effective.styles?.get(language) ?: FontAppearance.Regular).label, style = style, color = muted)
            }
        }
    }
}

@Composable internal fun RecommendedFontPreference(context: Context, fonts: LanguageFonts,
    enqueue: (LanguageFonts, Boolean) -> Operation = { original, needsNetwork ->
        RecommendedFontWork.enqueue(context, original, needsNetwork)
    }) {
    var open by rememberSaveable { mutableStateOf(false) }
    val work by remember(context) { RecommendedFontWork.observe(context) }.collectAsStateWithLifecycle(null)
    val current = work
    val active = current != null && !current.state.isFinished
    val progress = current?.progress?.let(RecommendedFontWork::progress).takeIf { active }
    val taskMessage = when (current?.state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> when {
            current.runAttemptCount > 0 -> "等待重试"
            current.constraints.requiredNetworkType == NetworkType.UNMETERED -> "已排队，等待非计费网络和系统调度"
            else -> "已排队，等待开始"
        }
        WorkInfo.State.RUNNING -> progress?.let { "正在下载${it.label}" } ?: "正在准备字体…"
        WorkInfo.State.FAILED -> current.outputData.getString(RecommendedFontWork.ERROR) ?: "字体下载失败，请重试"
        WorkInfo.State.CANCELLED -> "下载已取消"
        else -> null
    }
    val effective = fonts.withInterfaceDefaults()
    val selected = FontLanguage.entries.all { language ->
        val choice = effective[language]
        val recommended = RecommendedFonts.fonts[language]
        choice?.family == recommended?.family && choice?.custom?.id == recommended?.custom?.id &&
            (effective.styles?.get(language) ?: FontAppearance.Regular) == RecommendedFonts.fonts.styles?.get(language)
    }
    ProfileMenuRow("推荐字体", {
        FontDownloadStatus(taskMessage ?: "源泉圆体 TW、源柔黑体、Nunito", progress)
    }, Icons.Outlined.Download, { open = true })
    if (!open) return
    val scope = rememberCoroutineScope()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val revision by ReaderFontStore.revision.collectAsState()
    val missingBytes by produceState<Long?>(null, context, revision) { value = RecommendedFonts.missing(context).sumOf { it.bytes } }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val remaining = missingBytes
    val installed = remaining == 0L
    val applied = installed && selected
    AppAlertDialog(onDismissRequest = { open = false }, title = { Text("推荐字体") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            InterfaceFontSummary(RecommendedFonts.fonts)
            val status = when {
                active -> taskMessage.orEmpty()
                applied -> "已应用到界面字体。"
                taskMessage != null -> taskMessage
                remaining == null -> "正在检查本机字体…"
                installed && current?.outputData?.getBoolean(RecommendedFontWork.APPLIED, true) == false -> "字体已下载，已保留你新选的界面字体。"
                installed -> "字体已就绪，可直接应用到界面。"
                else -> {
                    val size = String.format(Locale.ROOT, "%.1f", remaining / 1048576.0)
                    "需下载 $size MiB，完成后应用到界面字体。"
                }
            }
            FontDownloadStatus(status, progress)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        AppTextButton(enabled = active || (!submitting && remaining != null), onClick = {
            if (active || applied) open = false else {
                submitting = true
                error = null
                val operation = enqueue(fonts, !installed)
                if (!installed && Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
                scope.launch {
                    try { operation.await() }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = "下载任务未能加入队列，请重试。" }
                    finally { submitting = false }
                }
            }
        }) { Text(when { active -> "后台下载"; applied -> "完成"; installed -> "应用"; current?.state == WorkInfo.State.FAILED -> "重试下载"; else -> "下载并应用" }) }
    }, dismissButton = {
        if (active) AppTextButton(onClick = { WorkManager.getInstance(context).cancelWorkById(current.id) }) { Text("取消下载") }
        else if (!applied) AppTextButton(onClick = { open = false }) { Text("关闭") }
    })
}

@Composable private fun FontDownloadStatus(message: String, progress: FontDownloadProgress?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (progress != null) {
            AppLinearProgressIndicator(progress = { progress.percent / 100f }, modifier = Modifier.fillMaxWidth())
            Text(progress.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
