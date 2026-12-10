package cc.novelia.app.ui.book

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.library.*
import cc.novelia.app.ui.account.ProfileDetailList
import cc.novelia.app.ui.account.ProfileDetailScreen
import cc.novelia.app.ui.account.ProfileEmptyState
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text

@Composable internal fun GlossaryTermDialog(
    initialSource: String, initialTarget: String, drafts: Map<String, GlossaryDraft>, baseline: Map<String, String>?,
    bookLabel: String, onDismiss: () -> Unit, onSave: (String, String) -> Unit,
    originalParagraph: String? = null, dialogTitle: String = "加入本地术语表", confirmLabel: String = "加入",
) {
    var source by rememberSaveable { mutableStateOf(initialSource) }
    val key = source.trim()
    val existing = drafts[key]
    val saved = baseline?.get(key)
    // 切换原词后重新展示该词的译名；联网查到的新值不覆盖正在输入的译名。
    var edited by rememberSaveable { mutableStateOf<String?>(null) }
    val target = edited ?: existing?.translation ?: saved ?: initialTarget
    val valid = key.isNotEmpty() && key.none(Char::isISOControl) &&
        (originalParagraph == null || key in originalParagraph)
    AppAlertDialog(onDismissRequest = onDismiss, title = { Text(dialogTitle) }, text = {
        Column(Modifier.appVerticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(bookLabel, style = MaterialTheme.typography.titleSmall)
            if (originalParagraph != null && initialSource.isEmpty()) {
                var passage by remember(originalParagraph) { mutableStateOf(TextFieldValue(originalParagraph)) }
                AppTextField(passage, { field ->
                    passage = field
                    if (!field.selection.collapsed) source = originalParagraph.substring(field.selection.min, field.selection.max)
                }, Modifier.testTag("glossary-original-passage"), readOnly = true, maxLines = 4,
                    label = { Text("在对应原文中圈选专名") })
            }
            AppTextField(source, { source = it }, label = { Text("原文专名") }, singleLine = true)
            if (existing != null && key != initialSource) Text("已有同名词条")
            if (saved != null) Text("原站译名：$saved")
            AppTextField(target, { edited = it }, label = { Text("译名（可稍后补全）") }, singleLine = true)
            if (originalParagraph != null && key.isNotEmpty() && key !in originalParagraph) Text("请核对原书中的拼写")
        }
    }, confirmButton = { AppTextButton({ onSave(key, target.trim()) }, enabled = valid) { Text(confirmLabel) } },
        dismissButton = { AppTextButton(onDismiss) { Text("取消") } })
}

@Composable internal fun GlossaryReviewScreen(
    bookLabel: String, snapshot: GlossarySnapshot, drafts: Map<String, GlossaryDraft>,
    busy: Boolean, canSubmit: Boolean, notice: String?, onBack: () -> Unit, onGuide: () -> Unit,
    bookKey: String? = null,
    onSubmit: (Map<String, GlossaryDraft>) -> Unit,
) {
    // 勾选仅对应屏幕上逐条展示过的版本，重新获取快照会清除旧授权。
    var selected by remember(snapshot, drafts) { mutableStateOf(emptySet<String>()) }
    BackHandler { if (!busy) onBack() }
    val list = rememberContentLazyListState()
    LaunchedEffect(snapshot) { if (notice != null) list.scrollToItem(0) }
    ProfileDetailScreen("更新原站术语表", { if (!busy) onBack() }, actions = {
        AppIconButton(onGuide, enabled = !busy) { Icon(Icons.Outlined.HelpOutline, "原站术语表使用指南") }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val stacked = maxWidth < 320.dp * LocalDensity.current.fontScale
                ProfileDetailList(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        GlossaryHeading(bookLabel, listOfNotNull(bookKey, "${drafts.size} 个词条可核对").joinToString(" · "), Icons.Outlined.CloudSync)
                    }
                    if (notice != null) item {
                        Surface(shape = cc.novelia.app.ui.theme.appRoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer) {
                            Text(notice, Modifier.fillMaxWidth().padding(14.dp), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                    if (drafts.isEmpty()) item {
                        ProfileEmptyState("无需提交", "本地词条与原站一致。", Icons.Outlined.Done)
                    } else item {
                        Text("仅勾选本书反复出现且已核实译法的专名。导入的词条也须逐条筛选，禁止为匹配词条改写原文。",
                            Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(drafts.entries.toList(), key = { it.key }) { (key, draft) ->
                        GlossaryReviewRow(key, snapshot.terms[key], draft, key in selected, !busy && canSubmit, stacked) { checked ->
                            selected = if (checked) selected + key else selected - key
                        }
                    }
                }
            }
            AppButton({ onSubmit(drafts.filterKeys { it in selected }) }, enabled = !busy && canSubmit && selected.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Icon(Icons.Outlined.CloudUpload, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (busy) "正在保存…" else "提交到原站（${selected.size}）")
            }
        }
    }
}
