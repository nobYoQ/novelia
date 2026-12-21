@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package cc.novelia.app.ui.tools

import cc.novelia.app.ui.components.base.HelpButton
import cc.novelia.app.ui.components.base.AppTextField
import cc.novelia.app.ui.components.base.AppLinearProgressIndicator
import cc.novelia.app.ui.components.base.AppButton
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.components.base.AppOutlinedButton
import androidx.activity.compose.rememberLauncherForActivityResult
import cc.novelia.app.ui.components.documents.DocumentPickerFallback
import cc.novelia.app.ui.components.documents.DocumentPickerTypes
import cc.novelia.app.ui.components.documents.rememberOpenDocumentPicker
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.files.*
import cc.novelia.app.ui.components.base.AppScrollColumn
import cc.novelia.app.ui.account.ProfileDetailCard
import cc.novelia.app.ui.account.ProfileChoiceRow
import cc.novelia.app.ui.components.documents.CreateBookDocument
import cc.novelia.app.ui.account.ProfileMenuRow
import cc.novelia.app.ui.account.ProfileDetailScreen
import cc.novelia.app.ui.components.documents.readDocument
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.appReducedMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import cc.novelia.app.files.epub.EpubCompressor
import cc.novelia.app.files.exporting.PendingExportFiles

@Composable fun ToolsScreen(c: AppController) {
    val libraryState by c.store.state.collectAsStateWithLifecycle()
    var tool by remember { mutableIntStateOf(0) }; var input by remember { mutableStateOf("") }; var output by remember { mutableStateOf("") }; var resultBytes by remember { mutableStateOf<ByteArray?>(null) }; var fileName by remember { mutableStateOf("result.txt") }; var busy by remember { mutableStateOf(false) }; var picked by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }; var error by remember { mutableStateOf<String?>(null) }
    val exportFiles = remember(c.store) { PendingExportFiles(c.store.exportsDir) }
    var pendingExportId by rememberSaveable { mutableStateOf<String?>(null) }
    var preparingExport by remember { mutableStateOf(false) }
    val picker = rememberOpenDocumentPicker(if(tool < 2) DocumentPickerTypes.Epub else DocumentPickerTypes.Text) { uri -> uri?.let { c.action { val file = withContext(Dispatchers.IO) { readDocument(c, it) }; picked = file; if(tool >= 2) input = withContext(Dispatchers.Default) { DocumentTools.decodeText(file.second) } } } }
    val exporter = rememberLauncherForActivityResult(CreateBookDocument()) { uri ->
        val id = pendingExportId
        pendingExportId = null
        if(id == null) {
            if(uri != null) c.message("待导出结果已不存在，请重新处理文件后再导出")
        } else c.action(if(uri != null) "结果已导出" else null) {
            withContext(Dispatchers.IO) {
                val workContext = coroutineContext
                val destination: (() -> java.io.OutputStream?)? = uri?.let { target -> { c.app.contentResolver.openOutputStream(target, "wt") } }
                exportFiles.finish(id, destination) { workContext.ensureActive() }
            }
        }
    }
    val tools = listOf("EPUB 转 TXT", "EPUB 图片压缩", "文本换行整理", "片假名统计")
    ProfileDetailScreen("文件工具", c::back, actions = {
        HelpButton("${tools[tool]}说明", when(tool) {
            0 -> "按 EPUB 阅读顺序提取正文，导出为 TXT。"
            1 -> "压缩 EPUB 中的图片，保留卷目与文件结构。"
            2 -> "合并段内换行，按空行、句末和对话标点保留分段。请在导出前核对预览。"
            else -> "统计片假名词组的出现频次，结果不代表人名。"
        })
    }) { padding -> AppScrollColumn(modifier = Modifier.padding(padding).fillMaxSize(),
        contentModifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ProfileMenuRow("个人术语表", "", Icons.Outlined.Translate, { c.go("local-glossaries") })
        val previousText = libraryState.drafts["tool:local-ocr"].orEmpty()
        if (previousText.isNotBlank()) AppTextButton(onClick = {
            tool = 2; input = previousText; output = ""; resultBytes = null; error = null
        }, enabled = !busy, modifier = Modifier.padding(horizontal = 20.dp)) { Text("取回上次校对文本") }
        ProfileChoiceRow("工具", tools, tool) { if (!busy) { tool = it; output = ""; resultBytes = null; error = null } }
        ProfileDetailCard {
        AppOutlinedButton(onClick = { picker.launch() }, Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 20.dp), enabled = !busy) { Icon(Icons.Outlined.FileOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(picked?.first ?: "选择文件") }
        DocumentPickerFallback(picker, enabled = !busy)
        if(tool >= 2) AppTextField(input, { input = it }, enabled = !busy, label = { Text("粘贴或编辑文本") }, minLines = 7, maxLines = 14, modifier = Modifier.fillMaxWidth().padding(20.dp))
        AppButton(onClick = {
            val selectedTool = tool; val selectedFile = picked; val selectedInput = input
            busy = true; error = null
            c.action {
                try {
                    val result = withContext(Dispatchers.Default) {
                        when(selectedTool) {
                            0 -> { val file = requireNotNull(selectedFile) { "请先选择 EPUB" }; val text = DocumentTools.epubToTxt(file.second); Triple(text, text.toByteArray(Charsets.UTF_8), file.first.substringBeforeLast('.') + ".txt") }
                            1 -> { val file = requireNotNull(selectedFile) { "请先选择 EPUB" }; val bytes = EpubCompressor.compress(file.second); Triple("原文件：${file.second.size / 1024} KB\n处理后：${bytes.size / 1024} KB", bytes, file.first.substringBeforeLast('.') + ".compressed.epub") }
                            2 -> { val text = DocumentTools.repairOcr(selectedInput) { coroutineContext.ensureActive() }; Triple(text, text.toByteArray(Charsets.UTF_8), "换行整理.txt") }
                            else -> { val text = DocumentTools.katakana(selectedInput).joinToString("\n") { "${it.first}\t${it.second}" }; Triple(text, ("词语\t频次\n$text").toByteArray(Charsets.UTF_8), "片假名统计.tsv") }
                        }
                    }
                    output = result.first; resultBytes = result.second; fileName = result.third
                } catch(e: CancellationException) { throw e }
                catch(e: Exception) { error = e.message ?: "处理失败" }
                finally { busy = false }
            }
        }, enabled = !busy && (if(tool < 2) picked != null else input.isNotBlank()), modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) { Text(if(busy) "处理中…" else "开始处理") }
        if(busy) { if(appReducedMotion()) Text("正在处理…", Modifier.padding(horizontal = 20.dp)) else AppLinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) }
        error?.let { Text(it, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error) }
        }
        if(resultBytes != null) {
            ProfileDetailCard {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("结果预览", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                AppTextButton(enabled = !preparingExport && pendingExportId == null, onClick = {
                val bytes = resultBytes
                if(bytes != null && !preparingExport && pendingExportId == null) {
                    val name = fileName
                    preparingExport = true
                    c.action {
                        var stagedId: String? = null
                        var launched = false
                        try {
                            withContext(Dispatchers.IO) {
                                val workContext = coroutineContext
                                stagedId = exportFiles.create(bytes) { workContext.ensureActive() }
                            }
                            pendingExportId = stagedId
                            exporter.launch(name)
                            launched = true
                        } finally {
                            preparingExport = false
                            if(!launched) {
                                pendingExportId = null
                                stagedId?.let { id -> withContext(NonCancellable + Dispatchers.IO) { exportFiles.finish(id, null) } }
                            }
                        }
                    }
                }
                }) { Text(if(preparingExport) "准备导出…" else if(pendingExportId != null) "等待选择位置…" else "导出文件") }
            }
            Text(output.take(12000).ifBlank { "没有找到匹配的内容" } + if(output.length > 12000) "\n…预览已截取，导出包含全部内容。" else "", Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    } }
}
