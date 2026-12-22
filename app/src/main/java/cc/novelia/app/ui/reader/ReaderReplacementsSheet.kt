package cc.novelia.app.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.*
import cc.novelia.app.reader.ReaderTextReplacer
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.theme.appRoundedCornerShape
import cc.novelia.app.ui.theme.appReducedMotion

@Composable internal fun ReaderReplacementsSheet(settings: ReaderSettings, sample: String,
    onDismiss: () -> Unit, onChange: (ReaderSettings) -> Unit, initialSource: String? = null) {
    var query by rememberSaveable { mutableStateOf("") }
    var editor by rememberSaveable { mutableStateOf(initialSource != null) }
    var editingKey by rememberSaveable { mutableStateOf(initialSource?.takeIf { it in settings.textReplacements }) }
    var source by rememberSaveable { mutableStateOf(initialSource.orEmpty()) }
    var target by rememberSaveable { mutableStateOf(settings.textReplacements[initialSource].orEmpty()) }
    var preview by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val entries = remember(settings.textReplacements, query) {
        settings.textReplacements.entries.filter { it.key.contains(query, true) || it.value.contains(query, true) }.sortedBy { it.key }
    }
    fun closeEditor() { focus.clearFocus(); editor = false }
    fun edit(key: String? = null) {
        editingKey = key; source = key.orEmpty(); target = settings.textReplacements[key].orEmpty(); editor = true
    }
    ReaderSheet(onDismissRequest = { if(editor) closeEditor() else onDismiss() }) {
        BackHandler(editor) { closeEditor() }
        val fixedPanel = appReducedMotion()
        val height = if(fixedPanel) Modifier.fillMaxHeight()
            else Modifier.heightIn(max = LocalConfiguration.current.screenHeightDp.dp * .9f)
        // 列表随内容收放。编辑时为预览保留空间，输入过程中字段不随匹配结果跳动。
        val editorHeight = if(editor && !fixedPanel) Modifier.heightIn(max = 460.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) else Modifier
        Column(Modifier.fillMaxWidth().then(height).imePadding().then(editorHeight).testTag("reader-replacements-panel")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if(editor) AppIconButton(onClick = ::closeEditor) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回替换规则") }
                else Icon(Icons.Outlined.FindReplace, null, Modifier.padding(horizontal = 12.dp).size(28.dp), tint = MaterialTheme.colorScheme.primary)
                Text(if(editor) if(editingKey == null) "添加替换规则" else "编辑替换规则" else "本书文字替换",
                    Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                HelpButton("文字替换说明", "仅影响本书的显示、搜索和朗读，保留原文件和原站译文。关闭后仍保留规则。\n\n" +
                    "精确匹配，区分大小写。长词优先，替换后的文字不再重复替换。\n\n正文长按选词后，可从“更多”选择“替换选文”。")
                if(!editor && !fixedPanel) AppIconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "关闭文字替换") }
            }
            if(editor) {
                val from = source.trim()
                val to = target.trim()
                val rules = (settings.textReplacements - editingKey.orEmpty()) + (from to to)
                val duplicate = from != editingKey && from in settings.textReplacements
                val identical = from.isNotEmpty() && from == to
                val valid = validReaderTextReplacements(rules) && !duplicate && !identical &&
                    source.length <= MAX_READER_REPLACEMENT_LENGTH && target.length <= MAX_READER_REPLACEMENT_LENGTH &&
                    source.none(Char::isISOControl) && target.none(Char::isISOControl)
                val error = when {
                    duplicate -> "原词已存在，请编辑已有规则"
                    identical -> "新词与原词相同"
                    source.length > MAX_READER_REPLACEMENT_LENGTH || target.length > MAX_READER_REPLACEMENT_LENGTH -> "每项最多 $MAX_READER_REPLACEMENT_LENGTH 个字符"
                    source.any(Char::isISOControl) || target.any(Char::isISOControl) -> "请使用单行文字，不包含换行或控制字符。"
                    rules.size > MAX_READER_REPLACEMENTS -> "已达 $MAX_READER_REPLACEMENTS 条上限，请先删除旧规则"
                    from.isNotBlank() && to.isNotBlank() && !valid -> "规则总长度已达上限，请精简后保存。"
                    else -> null
                }
                AppScrollColumn(Modifier.weight(1f), contentModifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val original: @Composable (Modifier) -> Unit = { modifier ->
                            ReplacementField(source, { source = it }, "原词", duplicate, modifier.testTag("reader-replacement-source"))
                        }
                        val replacement: @Composable (Modifier) -> Unit = { modifier ->
                            ReplacementField(target, { target = it }, "新词", identical, modifier.testTag("reader-replacement-target"))
                        }
                        if(maxWidth / LocalDensity.current.fontScale >= 400.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                original(Modifier.weight(1f))
                                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = MaterialTheme.colorScheme.primary)
                                replacement(Modifier.weight(1f))
                            }
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                original(Modifier.fillMaxWidth())
                                Icon(Icons.Outlined.ArrowDownward, null, tint = MaterialTheme.colorScheme.primary)
                                replacement(Modifier.fillMaxWidth())
                            }
                        }
                    }
                    if(error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    if(valid && from.isNotBlank() && to.isNotBlank()) {
                        val matches = remember(sample, from) { Regex(Regex.escape(from)).findAll(sample).count() }
                        val context = remember(sample, from) {
                            val index = sample.indexOf(from)
                            if(index < 0) from else {
                                val start = (index - 48).coerceAtLeast(0)
                                val end = (index + from.length + 100).coerceAtMost(sample.length)
                                (if(start > 0) "…" else "") + sample.substring(start, end) + if(end < sample.length) "…" else ""
                            }
                        }
                        val result = remember(context, from, to) { ReaderTextReplacer(mapOf(from to to)).replace(context) ?: context }
                        ReplacementPreview(context, result, when {
                            sample.isBlank() -> "词语预览"
                            matches == 0 -> "当前段未匹配 · 词语预览"
                            else -> "当前段 · $matches 处"
                        })
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if(!settings.textReplacementsEnabled) Text("替换已关闭，开启后生效", style = MaterialTheme.typography.bodySmall)
                    AppButton(onClick = { onChange(settings.copy(textReplacements = rules)); query = ""; closeEditor() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = valid) { Text("保存到本书") }
                }
            } else {
                AppLazyColumn(Modifier.weight(1f, fill = fixedPanel).testTag("reader-replacements-list"), fillHeight = fixedPanel,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Surface(shape = appRoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            TogglePreference("启用文字替换", "",
                                settings.textReplacementsEnabled) { onChange(settings.copy(textReplacementsEnabled = it)) }
                        }
                    }
                    if(settings.textReplacements.isEmpty()) item {
                        Surface(shape = appRoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("示例", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("爱丽丝", style = MaterialTheme.typography.titleMedium)
                                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = MaterialTheme.colorScheme.primary)
                                    Text("艾莉丝", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    if(settings.textReplacements.isNotEmpty()) item {
                        AppTextField(query, { query = it }, label = { Text("查找原词或替换词") }, singleLine = true,
                            trailingIcon = searchClearIcon(query, { query = "" }),
                            leadingIcon = { Icon(Icons.Outlined.Search, null) }, modifier = Modifier.fillMaxWidth())
                    }
                    if(sample.isNotBlank() && settings.textReplacements.isNotEmpty()) item {
                        AppTextButton(onClick = { preview = !preview }) {
                            Icon(Icons.AutoMirrored.Outlined.CompareArrows, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                            Text(if(preview) "收起预览" else "预览当前段")
                        }
                        if(preview) ReplacementPreview(sample,
                            remember(sample, settings.activeTextReplacements) { ReaderTextReplacer(settings.activeTextReplacements).replace(sample) ?: sample },
                            if(settings.textReplacementsEnabled) "当前段落效果" else "替换已关闭，显示原文")
                    }
                    if(entries.isEmpty() && settings.textReplacements.isNotEmpty()) item {
                        Text("没有匹配的规则", Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(entries, key = { it.key }) { rule ->
                        Surface(onClick = { edit(rule.key) }, shape = appRoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(rule.key, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.SubdirectoryArrowRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                        Text(rule.value, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                AppIconButton(onClick = { edit(rule.key) }) { Icon(Icons.Outlined.Edit, "编辑 ${rule.key}") }
                                AppIconButton(onClick = { deleting = rule.key }) { Icon(Icons.Outlined.DeleteOutline, "删除 ${rule.key}") }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("${settings.textReplacements.size} / $MAX_READER_REPLACEMENTS 条", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AppButton(onClick = { edit() }, modifier = Modifier.weight(1f).heightIn(min = 52.dp), enabled = settings.textReplacements.size < MAX_READER_REPLACEMENTS) {
                        Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text("添加规则")
                    }
                }
            }
        }
    }
    deleting?.let { key -> ConfirmDialog("删除这条替换规则？", "「$key」将恢复原来的显示文字。", { deleting = null }, "删除规则") {
        onChange(settings.copy(textReplacements = settings.textReplacements - key)); deleting = null
    } }
}

@Composable private fun ReplacementField(value: String, onChange: (String) -> Unit, label: String, error: Boolean, modifier: Modifier) {
    val limit = MAX_READER_REPLACEMENT_LENGTH
    AppTextField(value, onChange, label = { Text(label) }, singleLine = true, modifier = modifier,
        isError = error || value.length > limit,
        supportingText = if(value.length < limit - 20) null else ({ Text("${value.length} / $limit") }))
}

@Composable private fun ReplacementPreview(before: String, after: String, title: String) {
    Surface(shape = appRoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text("替换前：$before", style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("显示为：$after", style = MaterialTheme.typography.bodyMedium, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("reader-replacement-preview"))
        }
    }
}
