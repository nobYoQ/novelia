package cc.novelia.app.ui.about

import android.content.res.AssetManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.MaterialTheme
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cc.novelia.app.ui.account.ProfileDetailList
import cc.novelia.app.ui.account.ProfileDetailScreen
import cc.novelia.app.ui.account.ProfileMenuRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.DataInputStream

@Serializable
private data class LicenseDocument(val category: String, val title: String, val source: String, val offset: Int, val length: Int) {
    val key get() = "$source\n$title\n$offset"
}

@Composable
fun OpenSourceLicensesScreen(onBack: () -> Unit) {
    val assets = LocalContext.current.assets
    val categories by produceState<Map<String, List<LicenseDocument>>?>(null, assets) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val index = assets.open("open-source/index.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
                Json.decodeFromString<List<LicenseDocument>>(index).groupBy { it.category }
            }.getOrDefault(emptyMap())
        }
    }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val entries = categories?.get(category).orEmpty()
    val document = entries.firstOrNull { it.key == selectedKey }
    val indexScroll = rememberLazyListState()
    val categoryScroll = key(category) { rememberLazyListState() }
    val back = {
        when {
            document != null -> selectedKey = null
            category != null -> {
                selectedKey = null
                category = null
            }
            else -> onBack()
        }
    }
    BackHandler(enabled = category != null, onBack = back)
    ProfileDetailScreen(document?.title ?: category ?: "开源许可证", back) { padding ->
        val modifier = Modifier.padding(padding)
        when {
            categories == null -> Text("正在读取许可证目录…", modifier.padding(20.dp))
            categories.isNullOrEmpty() -> Text("无法读取许可证目录，请从项目源码仓库查看 LICENSE、NOTICE.md 与 licenses 目录。", modifier.padding(20.dp))
            document != null -> key(document) { LicenseText(assets, document, modifier) }
            category != null -> ProfileDetailList(modifier, state = categoryScroll) {
                items(entries, key = { it.key }) { entry ->
                    ProfileMenuRow(entry.title, entry.source, Icons.Outlined.Description, { selectedKey = entry.key })
                }
            }
            else -> ProfileDetailList(modifier, state = indexScroll) {
                categories.orEmpty().forEach { (name, documents) -> item(key = name) {
                    ProfileMenuRow(name, "${documents.size} 份文档", Icons.Outlined.FolderOpen, { category = name })
                } }
            }
        }
    }
}

@Composable
private fun LicenseText(assets: AssetManager, document: LicenseDocument, modifier: Modifier) {
    val paragraphs by produceState<List<String>?>(null, assets, document) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                DataInputStream(assets.open("open-source/NOTICE.txt")).use { input ->
                    check(input.skipBytes(document.offset) == document.offset)
                    val bytes = ByteArray(document.length)
                    input.readFully(bytes)
                    bytes.toString(Charsets.UTF_8).trimEnd().split(Regex("\\n(?:[ \\t]*\\n)+"))
                }
            }.getOrElse { listOf("无法读取这份文档，请从项目源码仓库查看原文。") }
        }
    }
    SelectionContainer {
        ProfileDetailList(modifier) {
            item { Text(document.source, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (paragraphs == null) item { Text("正在读取原文…") }
            items(paragraphs.orEmpty()) { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
