package cc.novelia.app.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.*
import cc.novelia.app.data.referenceai.*
import cc.novelia.app.reader.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.motionClickable
import kotlinx.coroutines.*

/** 与词条列表共用速查面板，保留外层列表、搜索和阅读位置。 */
@Composable internal fun ReferenceAiPanel(
    c: AppController, ref: BookRef, at: ReferenceWindow, settings: ReaderSettings, catalog: ReferenceCatalog,
    single: ReaderReference?, dismiss: () -> Unit, saved: (ReaderReference?) -> Unit,
    store: ReferenceAiStore = c.app.referenceAiStore, client: ReferenceAiClient = remember { ReferenceAiClient() },
    minimize: () -> Unit = dismiss,
) {
    val state = remember(c, ref, at) {
        c.referenceAiTask(ref) ?: ReferenceAiSession(c, ref, at, settings, catalog, single, store, client)
    }
    LaunchedEffect(state) {
        if(state.config == null) state.config = withContext(Dispatchers.IO) { state.store.read() }
    }
    val config = state.config
    val plan = state.plan
    val review = state.preview.takeUnless { state.showProgress }
    val busy = state.job != null
    val retained = state.retained
    var help by remember { mutableStateOf(false) }
    var confirmEnd by remember { mutableStateOf(false) }
    fun back() {
        when {
            busy -> dismiss()
            state.page != AiPage.Select -> state.page = AiPage.Select
            review != null -> { state.showProgress = true; state.error = null }
            state.started -> dismiss()
            plan != null -> {
                state.reset()
                if(state.at !== at) dismiss()
            }
            else -> { state.release(); dismiss() }
        }
    }
    BackHandler {
        if(retained && state.page == AiPage.Select) minimize() else back()
    }
    if(help) AiGuide { help = false }
    if(confirmEnd) ConfirmDialog("结束整理？",
        "进度和未保存的修改将丢失，已发送的请求仍可能计费。",
        { confirmEnd = false }, "结束任务") {
        state.discard()
        dismiss()
    }
    Column(Modifier.fillMaxSize().imePadding().testTag("reference-ai-panel")) {
        val title = when {
            state.page == AiPage.Settings -> "模型设置"
            state.page == AiPage.Targets -> "选择词条"
            review != null -> "词条预览"
            state.started -> "整理进度"
            busy -> "扫描正文"
            plan != null -> "确认发送"
            state.single != null -> "补全词条"
            else -> "词条助手"
        }
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AppIconButton(::back, enabled = !state.saving) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回上一步")
            }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if(retained && state.page == AiPage.Select) {
                AppTextButton(minimize, Modifier.testTag("ai-minimize")) { Text("收起") }
                AppIconButton({ confirmEnd = true }, Modifier.testTag("ai-end"), enabled = !state.saving) {
                    Icon(Icons.Outlined.StopCircle, "结束整理任务")
                }
            } else if(state.page == AiPage.Select) AppIconButton({ help = true }) {
                Icon(Icons.AutoMirrored.Outlined.HelpOutline, "词条助手说明")
            }
        }
        when {
            config == null -> AppLinearProgressIndicator(Modifier.fillMaxWidth())
            state.page == AiPage.Settings -> ReferenceAiSettings(state.store, state.client, config) {
                state.config = it
                state.error = null
                state.page = AiPage.Select
            }
            state.page == AiPage.Targets -> AiTargetPicker(state, ::back)
            review != null -> {
                ReferenceAiReview(review.preview, state.catalog.entries, state.tokens, state.error, state.saving, review,
                    partial = state.partialLabel, resume = state::generate) { selected ->
                    state.launch("正在保存") { saved(state.save(selected)) }
                }
                if(review.drafts.isEmpty()) AiFooter(state.error) {
                    val finished = state.finished
                    AppButton({
                        if(finished) {
                            state.reset()
                            if(state.at !== at) dismiss()
                        } else back()
                    }, Modifier.fillMaxWidth(), enabled = !busy) {
                        Text(if(!finished) "返回进度" else if(state.at === at) "重新选择" else "返回速查")
                    }
                }
            }
            state.started && plan != null -> AiGenerationProgress(state, plan,
                resume = state::generate,
                review = { state.launch("整理已完成的批次") { state.review() } })
            busy -> AiScanStatus(state)
            plan == null -> {
                AiSelection(state)
                AiFooter(state.error) {
                    val settings = { state.page = AiPage.Settings }
                    if(config.endpoint.isBlank()) {
                        AppButton(settings, Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("ai-settings")) {
                            Text("设置 AI 模型")
                        }
                    } else {
                        AiModelRow(config, settings)
                        AppButton({ state.launch("扫描正文") { state.prepare() } },
                            Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("ai-prepare"),
                            enabled = state.range != null && (!state.complete || state.targets.isNotEmpty())) {
                            Text("预览发送内容")
                        }
                    }
                }
            }
            else -> {
                AiConfirmation(plan, config, state.currentChapter)
                AiFooter(state.error) {
                    AiHint("请确认有权发送原文、称呼和相关事实。提取与额外汇总均可能计费。")
                    AppButton(state::generate,
                        Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("ai-send")) {
                        Text("发送并整理")
                    }
                }
            }
        }
    }
}

@Composable private fun AiModelRow(config: ReferenceAiConfig, settings: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().testTag("ai-settings").motionClickable(onClick = settings)
        .heightIn(min = 48.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(20.dp), tint = scheme.primary)
        Text(config.model, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall)
        Icon(Icons.Outlined.Settings, "模型设置", Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
    }
}

@Composable private fun AiGuide(dismiss: () -> Unit) {
    AppAlertDialog(dismiss, title = { Text("词条助手") }, text = {
        AppScrollColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for((title, body) in listOf(
                "提取角色" to "从所选章节整理人物、简介和关系。只提取主要人物时，最多保留 12 人。",
                "补全词条" to "按已有称呼查找原文，补充别名、简介和直接关系。关联的人物、组织、地点和物品也能单独保存。",
                "章节范围" to "默认读取整章，跳过未缓存章节。范围结束于当前章时，可只读到当前位置或选区开头。长章抽样只取超过 3000 字符章节的首、中、尾，可能遗漏细节。",
                "发送与保存" to "确认发送后才会调用 AI。收起后可从阅读页返回，退出应用会丢失进度。勾选并保存的资料全书可见。",
            )) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Text(body, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }, confirmButton = { AppTextButton(dismiss) { Text("知道了") } })
}

@Composable internal fun AiFooter(error: String? = null, content: @Composable ColumnScope.() -> Unit) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AiError(error)
        content()
    }
}

@Composable internal fun AiError(message: String?) {
    message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}

@Composable internal fun AiHint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
