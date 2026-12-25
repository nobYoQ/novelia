package cc.novelia.app.ui.components.documents

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

internal class FilteredDocumentPicker(val launch: () -> Unit)

private object AllFilesHint : SnackbarVisuals {
    override val message = "未选择文件"
    override val actionLabel = "显示所有文件"
    override val withDismissAction = true
    override val duration = SnackbarDuration.Long
}

@Composable internal fun rememberOpenDocumentPicker(
    mimeTypes: List<String>, snackbar: SnackbarHostState, fallbackEnabled: Boolean = true, onResult: (Uri?) -> Unit,
): FilteredDocumentPicker =
    rememberFilteredDocumentPicker(ActivityResultContracts.OpenDocument(), mimeTypes, snackbar, fallbackEnabled, { it == null }, onResult)

@Composable internal fun rememberOpenMultipleDocumentsPicker(
    mimeTypes: List<String>, snackbar: SnackbarHostState, fallbackEnabled: Boolean = true, onResult: (List<Uri>) -> Unit,
): FilteredDocumentPicker =
    rememberFilteredDocumentPicker(ActivityResultContracts.OpenMultipleDocuments(), mimeTypes, snackbar, fallbackEnabled, { it.isEmpty() }, onResult)

@Composable private fun <T> rememberFilteredDocumentPicker(
    contract: ActivityResultContract<Array<String>, T>, mimeTypes: List<String>, snackbar: SnackbarHostState,
    fallbackEnabled: Boolean, isEmpty: (T) -> Boolean, onResult: (T) -> Unit,
): FilteredDocumentPicker {
    // 提示属于当前页面和筛选条件，离开页面后不应在返回时重新弹出。
    var showFallback by remember(mimeTypes) { mutableStateOf(false) }
    val filtered = rememberLauncherForActivityResult(contract) { result ->
        showFallback = isEmpty(result)
        onResult(result)
    }
    // 备用选择器只放宽一次筛选，取消时不再弹出相同提示。
    val allFiles = rememberLauncherForActivityResult(contract, onResult)
    if (showFallback) LaunchedEffect(snackbar, fallbackEnabled) {
        val retry = fallbackEnabled && snackbar.showSnackbar(AllFilesHint) == SnackbarResult.ActionPerformed
        showFallback = false
        if (retry) allFiles.launch(arrayOf("*/*"))
    }
    return FilteredDocumentPicker {
        // 同一页面可能有多个导入入口，重选前只清除文件提示，保留其他消息。
        snackbar.currentSnackbarData?.takeIf { it.visuals === AllFilesHint }?.dismiss()
        showFallback = false
        filtered.launch(mimeTypes.toTypedArray())
    }
}
