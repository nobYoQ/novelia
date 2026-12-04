package cc.novelia.app.ui.reader

import cc.novelia.app.ui.theme.*
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import android.content.Context
import cc.novelia.app.ui.components.documents.DocumentPickerFallback
import cc.novelia.app.ui.components.documents.DocumentPickerTypes
import cc.novelia.app.ui.components.documents.rememberOpenMultipleDocumentsPicker
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.DeleteOutline
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import cc.novelia.app.data.model.*
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.reader.ReaderFontStore
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.AppButton
import cc.novelia.app.ui.components.base.AppOutlinedButton
import cc.novelia.app.ui.components.base.AppDialog
import cc.novelia.app.ui.components.base.AppScrollColumn
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.AppAlertDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal val READER_FONT_SAMPLE_ZH = FontLanguage.Chinese.sample
internal val READER_FONT_SAMPLE_LATIN = FontLanguage.English.sample

@Composable internal fun rememberReaderFont(settings: ReaderSettings): LanguageFontFaces {
    val faces = rememberLanguageFaces(settings.readingFonts, LocalInterfaceFaces.current)
    // 单语显示由读者指定中日文字形。对照模式按各段的来源及语言标记排版。
    return when (settings.mode) {
        "zh" -> faces.copy(cjkDisplayLanguage = FontLanguage.Chinese)
        "jp" -> faces.copy(cjkDisplayLanguage = FontLanguage.Japanese)
        else -> faces
    }
}

@Composable internal fun ReaderFontPreference(settings: ReaderSettings, defaults: ReaderSettings?, onChange: (ReaderSettings) -> Unit) {
    FontPreferenceEntry("阅读字体", settings.readingFonts, true) { close ->
        ReaderFontDialog(settings, defaults, close, onChange)
    }
}

@Composable internal fun InterfaceFontPreference(fonts: LanguageFonts, onChange: (LanguageFonts) -> Unit) {
    FontPreferenceEntry("界面字体", fonts, false) { close ->
        FontDialog("界面字体", fonts, null, false, close, { lang, choice -> onChange(fonts.with(lang, choice)) }, null)
    }
}

@Composable private fun FontPreferenceEntry(title: String, fonts: LanguageFonts, reader: Boolean,
    dialog: @Composable (() -> Unit) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(onClick = { open = true }, shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerHigh, border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).testTag(if (reader) "reader-font-settings" else "interface-font-settings")) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(color = colors.primaryContainer, contentColor = colors.onPrimaryContainer, shape = MaterialTheme.shapes.small) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.TextFields, null)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(fonts.summary(if (reader) "跟随界面" else "系统默认"), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = colors.onSurfaceVariant)
        }
    }
    if(open) dialog { open = false }
}

@Composable internal fun ReaderFontDialog(settings: ReaderSettings, defaults: ReaderSettings?, onDismiss: () -> Unit,
    onChange: (ReaderSettings) -> Unit) {
    FontDialog("阅读字体", settings.readingFonts, defaults?.readingFonts, true, onDismiss,
        { lang, choice -> onChange(settings.withFonts(settings.readingFonts.with(lang, choice))) },
        defaults?.let { { onChange(settings.copy(fontFamily = it.fontFamily, customFont = it.customFont, languageFonts = it.languageFonts)) } })
}

@Composable private fun FontDialog(title: String, fonts: LanguageFonts, defaults: LanguageFonts?, reader: Boolean,
    onDismiss: () -> Unit, onChange: (FontLanguage, FontChoice?) -> Unit, onReset: (() -> Unit)?) {
    var language by rememberSaveable { mutableStateOf(FontLanguage.Chinese) }
    val context = LocalContext.current.applicationContext
    val colors = MaterialTheme.colorScheme
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * .9f
    AppDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp), contentAlignment = Alignment.Center) {
            // 字体库和预览异步更新时保持窗口高度，避免入场后重新居中造成跳动。
            Surface(Modifier.widthIn(max = 480.dp).fillMaxWidth().height(maxHeight).testTag("reader-font-dialog"),
                shape = appPanelShape(), color = colors.surfaceContainer) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        Text(if(LocalReaderPresetDraft.current) "预设预览" else "即时生效", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                    }
                    AppScrollColumn(Modifier.weight(1f), contentModifier = Modifier.padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ReaderFontOptions(context, fonts, defaults, reader, language, { language = it }, onChange)
                        Spacer(Modifier.height(2.dp))
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if(onReset != null && fonts != defaults) {
                            AppTextButton(onClick = onReset,
                                modifier = Modifier.semantics { contentDescription = "恢复默认阅读字体" }) { Text("恢复默认") }
                        }
                        AppButton(onClick = onDismiss, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("完成") }
                    }
                }
            }
        }
    }
}

@Composable private fun ReaderFontOptions(context: Context, fonts: LanguageFonts, defaults: LanguageFonts?,
    reader: Boolean, language: FontLanguage, select: (FontLanguage) -> Unit, onChange: (FontLanguage, FontChoice?) -> Unit) {
    val scope = rememberCoroutineScope()
    val choice = fonts[language]
    val current by rememberUpdatedState(fonts)
    val change by rememberUpdatedState(onChange)
    var importing by remember { mutableStateOf(false) }
    var importProgress by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    var importedFonts by remember { mutableStateOf(emptyList<ReaderCustomFont>()) }
    var loadingLibrary by remember { mutableStateOf(true) }
    var pendingDelete by remember { mutableStateOf<ReaderCustomFont?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val revision by ReaderFontStore.revision.collectAsState()
    LaunchedEffect(context, revision) {
        try {
            val state = (context as? NoveliaApplication)?.store?.state?.value
            fun LanguageFonts.customFiles() = FontLanguage.entries.mapNotNull { this[it]?.custom }
            val known = fonts.customFiles() + defaults?.customFiles().orEmpty() + state?.interfaceFonts?.customFiles().orEmpty() +
                (listOfNotNull(state?.reader) + state?.bookSettings?.values.orEmpty()).flatMap { saved ->
                    saved.modeConfigurations().flatMap { it.readingFonts.customFiles() + it.nightPreset.languageFonts?.customFiles().orEmpty() +
                        listOfNotNull(it.customFont, it.nightPreset.customFont) }
                }
            importedFonts = ReaderFontStore.library(context, known)
        } catch(error: CancellationException) { throw error }
        catch(_: Exception) { feedback = "字体列表读取失败，请重新打开面板" }
        finally { loadingLibrary = false }
    }
    val faces = rememberLanguageFaces(fonts, if (reader) LocalInterfaceFaces.current else null)
    val font = faces[language]
    val picker = rememberOpenMultipleDocumentsPicker(DocumentPickerTypes.Fonts) { uris ->
        if(uris.isNotEmpty()) scope.launch {
            importing = true
            feedback = null
            var succeeded = 0
            val failures = mutableListOf<String>()
            try {
                uris.forEachIndexed { index, uri ->
                    importProgress = "${index + 1}/${uris.size}"
                    try {
                        val imported = ReaderFontStore.importFont(context, uri)
                        change(language, FontChoice("custom", imported))
                        succeeded++
                    } catch(e: CancellationException) { throw e }
                    catch(e: Exception) { failures += e.message ?: "字体导入失败，请重试" }
                }
                feedback = if(failures.isEmpty()) "已导入 $succeeded 款字体，已应用最后一款"
                    else "成功 $succeeded 款，失败 ${failures.size} 款。${failures.first()}"
            }
            finally { importing = false }
        }
    }
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainerLow, shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().testTag("reader-font-preview-card")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FontLanguage.entries.forEach { lang ->
                val selected = lang == language
                Surface(onClick = { select(lang) }, enabled = !importing && !deleting, shape = MaterialTheme.shapes.small,
                    color = if (selected) colors.primaryContainer else colors.surface,
                    modifier = Modifier.fillMaxWidth().testTag("font-language-" + lang.tag).semantics { this.selected = selected; role = Role.RadioButton }) {
                    Row(Modifier.heightIn(min = 52.dp).padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(lang.label + "字体", style = MaterialTheme.typography.labelMedium)
                            Text(fonts[lang]?.label ?: if (reader) "跟随界面字体" else "系统默认",
                                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(lang.sample, modifier = Modifier.weight(1f).then(if (lang == FontLanguage.Chinese) Modifier.testTag("reader-font-preview") else Modifier),
                            fontFamily = faces[lang].family, fontWeight = FontWeight.Normal,
                            style = MaterialTheme.typography.bodyLarge.copy(localeList = LocaleList(Locale(lang.tag))))
                    }
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(language.label + "字体", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        Surface(shape = MaterialTheme.shapes.medium, border = BorderStroke(1.dp, colors.outlineVariant), color = colors.surface) {
            Column(Modifier.selectableGroup()) {
                if (reader) ReaderFontOption("跟随界面字体", "inherit", choice == null, false,
                    LocalInterfaceFaces.current[language].family) { onChange(language, null) }
                if (defaults != null && choice != defaults[language]) {
                    AppTextButton(onClick = { onChange(language, defaults[language]) }) { Text("恢复本语言的阅读默认值") }
                }
                READER_FONT_FAMILIES.dropLast(1).forEachIndexed { index, family ->
                    ReaderFontOption(READER_FONT_LABELS[index], family, (choice?.family ?: if (reader) "inherit" else "system") == family,
                        defaults?.get(language)?.family == family, ReaderFontStore.cached(context, FontChoice(family))?.let { FontFamily(it) } ?: FontFamily.Default) {
                        feedback = null
                        onChange(language, FontChoice(family))
                    }
                    if(index < 3) HorizontalDivider(Modifier.padding(start = 64.dp), color = colors.outlineVariant.copy(alpha = .6f))
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 缺失的当前字体仍保留入口和提示，方便重新导入或移除引用。
        val library = (importedFonts + listOfNotNull(choice?.custom?.takeIf { it.valid })).distinctBy { it.id }
        if(library.isNotEmpty()) {
            Text("已导入 · ${library.size}", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            Surface(shape = MaterialTheme.shapes.medium, border = BorderStroke(1.dp, colors.outlineVariant)) {
                Column(Modifier.selectableGroup()) {
                    library.forEachIndexed { index, imported ->
                        key(imported.id) {
                            val preview = rememberFontFace(FontChoice("custom", imported), context)
                            ReaderFontOption(imported.name, "custom-${imported.id}",
                                choice?.family == "custom" && choice.custom?.id == imported.id,
                                defaults?.get(language)?.custom?.id == imported.id,
                                preview.family, preview = preview, onDelete = {
                                    if(!importing && !deleting) { pendingDelete = imported; deleteError = null }
                                }) {
                                feedback = null
                                onChange(language, FontChoice("custom", imported))
                            }
                            if(index < library.lastIndex) HorizontalDivider(Modifier.padding(start = 14.dp), color = colors.outlineVariant.copy(alpha = .6f))
                        }
                    }
                }
            }
        }
        if(loadingLibrary) Text("正在读取已导入字体…", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if(!font.available) Text("字体在本机不可用，暂用系统字体。请重新导入。", color = colors.error, style = MaterialTheme.typography.bodySmall)
        AppOutlinedButton(onClick = { picker.launch() }, enabled = !importing && !deleting,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reader-font-import"), shape = DefaultShapes.medium) {
            Icon(Icons.Outlined.FileUpload, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(if(importing) "正在导入 $importProgress…" else "导入字体文件")
        }
        DocumentPickerFallback(picker, enabled = !importing && !deleting)
        Text("支持多选 · TTF / OTF / TTC · 单个最大 64 MB\n已导入字体保留在本机，可随时切换；不随备份或同步传输。",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        feedback?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
    pendingDelete?.let { removing ->
        AppAlertDialog(onDismissRequest = { if(!deleting) pendingDelete = null }, title = { Text("删除字体？") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("将从本机删除“${removing.name}”。使用此字体的界面和书籍将暂用系统字体，可重新导入恢复。")
                deleteError?.let { Text(it, color = colors.error) }
            } },
            confirmButton = { AppTextButton(enabled = !deleting, modifier = Modifier.testTag("reader-font-confirm-delete"), onClick = {
                scope.launch {
                    deleting = true
                    deleteError = null
                    try {
                        ReaderFontStore.remove(context, removing)
                        if (current[language]?.custom?.id == removing.id) change(language, FontChoice())
                        importedFonts = importedFonts.filterNot { it.id == removing.id }
                        pendingDelete = null
                        feedback = "字体已删除"
                    } catch(error: CancellationException) { throw error }
                    catch(error: Exception) { deleteError = error.message ?: "删除失败，请重试" }
                    finally { deleting = false }
                }
            }) { Text(if(deleting) "正在删除…" else "删除", color = colors.error) } },
            dismissButton = { AppTextButton(enabled = !deleting, onClick = { pendingDelete = null }) { Text("取消") } })
    }
}

@Composable private fun ReaderFontOption(label: String, family: String, isSelected: Boolean, isDefault: Boolean,
    previewFamily: FontFamily, preview: FontFace? = null, onDelete: (() -> Unit)? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = if(isSelected) colors.primaryContainer.copy(alpha = .5f) else colors.surface) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = if(preview == null) Alignment.CenterVertically else Alignment.Top) {
            Surface(onClick = onClick, color = Color.Transparent,
                modifier = Modifier.weight(1f).testTag("reader-font-option-$family").semantics { selected = isSelected; role = Role.RadioButton }) {
                if(preview != null) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if(isDefault) Text("默认", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                            Icon(if(isSelected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
                                Modifier.size(20.dp), tint = if(isSelected) colors.primary else colors.outline)
                        }
                        Box(Modifier.heightIn(min = 48.dp)) {
                            when {
                                preview.loading -> Text("正在加载字形…", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                !preview.available -> Text("字体不可用，请重新导入", style = MaterialTheme.typography.bodySmall, color = colors.error)
                                else -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    // 统一字号和字重，选中状态不改变样张字形。
                                    Text(READER_FONT_SAMPLE_ZH, Modifier.testTag("reader-font-sample-$family"), fontFamily = preview.family,
                                        fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.Normal)
                                    Text(FontLanguage.Japanese.sample, fontFamily = preview.family, fontSize = 16.sp,
                                        fontWeight = FontWeight.Normal, style = MaterialTheme.typography.bodyMedium.copy(localeList = LocaleList(Locale("ja"))))
                                    Text(READER_FONT_SAMPLE_LATIN, Modifier.testTag("reader-font-sample-latin-$family"), fontFamily = preview.family,
                                        fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal, color = colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                } else {
                    Row(Modifier.heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontFamily = previewFamily,
                            fontWeight = if(isSelected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if(isDefault) Text("默认", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        Icon(if(isSelected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
                            Modifier.size(20.dp), tint = if(isSelected) colors.primary else colors.outline)
                    }
                }
            }
            if(onDelete != null) AppIconButton(onClick = onDelete, modifier = Modifier.size(48.dp).testTag("reader-font-delete-$family")) {
                Icon(Icons.Outlined.DeleteOutline, "删除字体：$label", tint = colors.onSurfaceVariant)
            }
        }
    }
}
