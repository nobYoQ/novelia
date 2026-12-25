package cc.novelia.app.ui.reader

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.model.*
import cc.novelia.app.reader.ReaderFontStore
import cc.novelia.app.ui.account.ProfileMenuRow
import cc.novelia.app.ui.components.base.preferenceClick
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import cc.novelia.app.ui.components.documents.DocumentPickerTypes
import cc.novelia.app.ui.components.documents.rememberOpenMultipleDocumentsPicker
import cc.novelia.app.ui.feedback.StickerSnackbarHost
import cc.novelia.app.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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
    var open by rememberSaveable { mutableStateOf(false) }
    val summary = settings.readingFonts.summary("跟随界面")
    Row(Modifier.fillMaxWidth().testTag("reader-font-settings").semantics { role = Role.Button }.motionClickable(onClick = preferenceClick { open = true })
        .heightIn(min = 72.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("阅读字体", style = MaterialTheme.typography.bodyLarge)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) ReaderFontDialog(settings, defaults, { open = false }, onChange)
}

@Composable internal fun InterfaceFontPreference(fonts: LanguageFonts, onChange: (LanguageFonts) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    ProfileMenuRow("界面字体", { InterfaceFontSummary(fonts) }, Icons.Outlined.TextFields, { open = true },
        modifier = Modifier.testTag("interface-font-settings"))
    if (open) FontDialog("界面字体", fonts, null, false, { open = false }, onChange, null)
}

@Composable internal fun ReaderFontDialog(settings: ReaderSettings, defaults: ReaderSettings?, onDismiss: () -> Unit,
    onChange: (ReaderSettings) -> Unit) {
    FontDialog("阅读字体", settings.readingFonts, defaults?.readingFonts, true, onDismiss,
        { onChange(settings.withFonts(it)) },
        defaults?.let { { onChange(settings.copy(fontFamily = it.fontFamily, customFont = it.customFont,
            languageFonts = it.languageFonts, weight = it.weight)) } })
}

@Composable private fun FontDialog(title: String, fonts: LanguageFonts, defaults: LanguageFonts?, reader: Boolean,
    onDismiss: () -> Unit, onChange: (LanguageFonts) -> Unit, onReset: (() -> Unit)?) {
    var language by rememberSaveable { mutableStateOf(FontLanguage.Chinese) }
    val context = LocalContext.current.applicationContext
    AppDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp), contentAlignment = Alignment.Center) {
            // 字体库异步载入时保持窗口稳定，小屏优先为可滚动的选项留出空间。
            Surface(Modifier.widthIn(max = 480.dp).fillMaxWidth().height(minOf(maxHeight, 640.dp)).testTag("reader-font-dialog"),
                shape = appPanelShape(), color = MaterialTheme.colorScheme.surface, border = monochromeBorder()) {
                Column {
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 24.dp, end = 12.dp, top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                            if (LocalReaderPresetDraft.current) Text("夜间预设", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary)
                        }
                        if (onReset != null && fonts != defaults) AppTextButton(onClick = onReset,
                            modifier = Modifier.semantics { contentDescription = "恢复默认阅读字体" }) { Text("全部恢复默认") }
                    }
                    ReaderFontOptions(context, fonts, defaults, reader, language, { language = it }, onChange, onDismiss)
                }
            }
        }
    }
}

// 字体面板使用独立窗口，提示浮在滚动区内，避免挡住底部的导入和完成按钮。
@Composable private fun ColumnScope.FontOptionList(snackbar: SnackbarHostState, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.weight(1f)) {
        AppScrollColumn(Modifier.fillMaxSize(), contentModifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            content = content)
        Box(Modifier.align(Alignment.BottomCenter)) { StickerSnackbarHost(snackbar) }
    }
}

@Composable private fun ColumnScope.ReaderFontOptions(context: Context, fonts: LanguageFonts, defaults: LanguageFonts?,
    reader: Boolean, language: FontLanguage, select: (FontLanguage) -> Unit, onChange: (LanguageFonts) -> Unit,
    onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val choice = fonts[language]
    val default = defaults?.get(language)
    val appearance = fonts.styles?.get(language)
    val defaultAppearance = defaults?.styles?.get(language)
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
    val displayedFonts = if (reader) fonts else fonts.withInterfaceDefaults()
    val faces = rememberLanguageFaces(displayedFonts, if (reader) LocalInterfaceFaces.current else null, context)
    val font = faces[language]
    val enabled = !importing && !deleting
    val snackbar = remember { SnackbarHostState() }
    val picker = rememberOpenMultipleDocumentsPicker(DocumentPickerTypes.Fonts, snackbar, fallbackEnabled = enabled) { uris ->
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
                        change(current.with(language, FontChoice("custom", imported)))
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
    val library = (importedFonts + listOfNotNull(choice?.custom?.takeIf { it.valid })).distinctBy { it.id }
    fun choose(value: FontChoice?) { feedback = null; onChange(fonts.with(language, value)) }

    FontLanguageTabs(language, enabled, select)
    key(language) {
        FontOptionList(snackbar) {
            val label = displayedFonts[language]?.label ?: if (reader) "跟随界面 · ${LocalInterfaceFonts.current[language]?.label ?: "系统默认"}" else "系统默认"
            FontSpecimen(language, font, label)
            if (!font.available) Text("字体在本机不可用，暂用系统字体。请重新导入。", style = MaterialTheme.typography.bodySmall,
                color = colors.error, modifier = Modifier.padding(top = 8.dp))
            val styles = if (reader) listOf(null) + FontAppearance.entries else FontAppearance.entries
            PanelChoiceRow("字形", styles.map { it?.label ?: "跟随界面" },
                styles.indexOf(if (reader) appearance else font.appearance),
                modifier = Modifier.testTag("font-appearance"), enabled = enabled) { index ->
                feedback = null
                onChange(fonts.withStyle(language, styles[index]))
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                FontSectionTitle("内置字体", Modifier.weight(1f))
                if (defaults != null && (choice != default || appearance != defaultAppearance)) AppTextButton(onClick = {
                    feedback = null
                    val restored = fonts.with(language, default)
                    onChange(if (appearance == defaultAppearance) restored else restored.withStyle(language, defaultAppearance))
                }, enabled = enabled) {
                    Text("恢复本语言默认")
                }
            }
            FontFamilyOptions(context, language, reader, displayedFonts[language], default, enabled, ::choose)
            if (loadingLibrary || library.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 16.dp), color = colors.outlineVariant)
                FontSectionTitle("本机字体")
            }
            if (loadingLibrary) Text("正在读取已导入字体…", Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            for (imported in library) key(imported.id) {
                val candidate = FontChoice("custom", imported)
                ImportedFontRow(imported, language, rememberFontFace(candidate, context).withAppearance(font.appearance), choice?.family == "custom" && choice.custom?.id == imported.id,
                    default?.family == "custom" && default.custom?.id == imported.id, enabled, { choose(candidate) },
                    { deleteError = null; pendingDelete = imported })
            }
            Text("可多选 TTF、OTF、TTC 文件，每个最大 64 MB。", Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
    HorizontalDivider(color = colors.outlineVariant)
    feedback?.let { Text(it, Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp), style = MaterialTheme.typography.bodySmall) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        AppTextButton(onClick = { picker.launch() }, enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp).testTag("reader-font-import")) {
            Icon(Icons.Outlined.FileUpload, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (importing) "正在导入 $importProgress" else "导入字体")
        }
        AppButton(onClick = onDismiss) { Text("完成") }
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
                        if (current[language]?.custom?.id == removing.id) change(current.with(language, FontChoice()))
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
