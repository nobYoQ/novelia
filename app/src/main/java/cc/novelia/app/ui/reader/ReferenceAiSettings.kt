package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.referenceai.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.theme.appRoundedCornerShape
import cc.novelia.app.ui.theme.monochromeBorder
import cc.novelia.app.ui.theme.motionClickable
import kotlinx.coroutines.*

@Composable internal fun ColumnScope.ReferenceAiSettings(
    store: ReferenceAiStore, client: ReferenceAiClient, initial: ReferenceAiConfig, save: (ReferenceAiConfig) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf(initial) }
    var password by remember(config.endpoint) { mutableStateOf("") }
    var clear by remember(config.endpoint) { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var success by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    val hasKey = remember(config.endpoint) { store.hasKey(config) }
    val busy = job != null
    fun change(value: ReferenceAiConfig) { config = value; message = null }
    fun submit(test: Boolean) {
        if(busy) return
        message = null
        success = false
        val update = password.trim().ifEmpty { if(clear) "" else null }
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val checked = config.checked()
                if(test) {
                    val reply = withContext(Dispatchers.IO) {
                        client.complete(checked, update ?: store.key(checked),
                            "请只回复 OK。", "连接测试")
                    }
                    success = true
                    message = "连接成功" + (reply.output?.let { " · 输出 $it tokens" } ?: "")
                } else {
                    withContext(Dispatchers.IO) { store.save(checked, update) }
                    save(checked)
                }
            } catch(e: CancellationException) { throw e }
            catch(e: ReferenceAiError) { message = e.message }
            catch(_: Exception) { message = "无法处理本机模型设置，请重试" }
            finally { job = null }
        }
        job?.start()
    }
    AppScrollColumn(Modifier.fillMaxWidth().weight(1f), contentModifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("OpenAI 兼容接口", style = MaterialTheme.typography.titleMedium)
        AppTextField(config.endpoint, { change(config.copy(endpoint = it)) },
            Modifier.fillMaxWidth().testTag("ai-endpoint"), enabled = !busy, singleLine = true,
            label = { Text("接口地址") }, placeholder = { Text("https://example.com/v1") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        AppTextField(config.model, { change(config.copy(model = it)) }, Modifier.fillMaxWidth().testTag("ai-model"),
            enabled = !busy, singleLine = true, label = { Text("模型名称") })
        key(config.endpoint) {
            AppTextField(password, { password = it; clear = false; message = null },
                Modifier.fillMaxWidth().testTag("ai-key"), enabled = !busy, singleLine = true, obscurePassword = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                label = { Text(if(hasKey && !clear) "API Key（留空保留）" else "API Key（可选）") })
        }
        if(hasKey && password.isEmpty()) AppTextButton({ clear = !clear; message = null }, enabled = !busy) {
            Text(if(clear) "将清除密钥 · 撤销" else "清除已存密钥")
        }
        AiHint("密钥仅在本机加密保存，更换接口需重填。")
        Surface(shape = appRoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = monochromeBorder()) {
            Column {
                Row(Modifier.fillMaxWidth().semantics { stateDescription = if(advanced) "已展开" else "已收起" }
                    .motionClickable { advanced = !advanced }.heightIn(min = 56.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("高级设置", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    FilterPanelExpandIcon(advanced)
                }
                FilterPanelVisibility(advanced) {
                    Column {
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        val limits = listOf(3000, 6000, 12000)
                        val sizes = listOf(5, 10, 15)
                        PanelChoiceRow("每批正文", limits.map { "$it 字符" }, limits.indexOf(config.contextChars), enabled = !busy) {
                            change(config.copy(contextChars = limits[it]))
                        }
                        PanelChoiceRow("每批补全", sizes.map { "$it 个词条" }, sizes.indexOf(config.batchSize), enabled = !busy) {
                            change(config.copy(batchSize = sizes[it]))
                        }
                        AiOption(Icons.Outlined.Psychology, "关闭思考", config.disableThinking, "需接口支持 thinking 参数", enabled = !busy) {
                            change(config.copy(disableThinking = it))
                        }
                    }
                }
            }
        }
    }
    AiFooter {
        if(busy) AppLinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall,
            color = if(success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
        if(message == null) AiHint("测试仅发送一句短文，可能计费。")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppOutlinedButton({ submit(true) }, Modifier.weight(1f).testTag("ai-test"), enabled = !busy) { Text("测试连接") }
            AppButton({ submit(false) }, Modifier.weight(1f).testTag("ai-config-save"), enabled = !busy) { Text("保存设置") }
        }
    }
}
