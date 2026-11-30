package cc.novelia.app.ui.reader

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import cc.novelia.app.sharing.*
import cc.novelia.app.ui.components.base.friendlyMessage
import java.io.File
import kotlinx.coroutines.*

private class CreateIllustrationDocument : ActivityResultContracts.CreateDocument("image/*") {
    override fun createIntent(context: Context, input: String): Intent = super.createIntent(context, input)
        .setType(MimeTypeMap.getSingleton().getMimeTypeFromExtension(input.substringAfterLast('.')) ?: "image/*")
}

internal class OriginalImageExport(val busy: Boolean,
    val start: (String, String, Int, String, Boolean, suspend () -> Any) -> Unit)

@Composable internal fun rememberOriginalImageExport(snackbar: SnackbarHostState): OriginalImageExport {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var pendingFile by rememberSaveable { mutableStateOf<String?>(null) }
    fun message(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }
    fun runExport(work: suspend () -> Unit) {
        if (busy) return
        snackbar.currentSnackbarData?.dismiss()
        busy = true
        scope.launch(Dispatchers.Main.immediate) {
            try { work() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message(e.friendlyMessage()) }
            finally { busy = false }
        }
    }
    val exporter = rememberLauncherForActivityResult(remember { CreateIllustrationDocument() }) { uri ->
        val name = pendingFile
        pendingFile = null
        if (name != null) runExport {
            withContext(Dispatchers.IO) {
                val staged = File(illustrationExportDirectory(context), name)
                try {
                    if (uri != null) {
                        try {
                            requireNotNull(context.contentResolver.openOutputStream(uri)).use { staged.copyIllustrationTo(it) }
                        } catch (error: Exception) {
                            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                            throw error
                        }
                    }
                } finally { staged.delete() }
            }
            if (uri != null) message("插图已保存")
        }
    }
    fun export(book: String, chapter: String, number: Int, label: String, share: Boolean, model: suspend () -> Any) = runExport {
        withIllustrationFile(context, withContext(Dispatchers.IO) { model() }) { original ->
            val format = illustrationFormat(original)
            val name = illustrationName(book, chapter, number, format, label)
            if (!share && Build.VERSION.SDK_INT >= 29) {
                saveIllustrationToAlbum(context, original, name, format.mime)
                withContext(Dispatchers.Main) { message("已保存到相册 Pictures/Novelia") }
            } else {
                val staged = stageIllustration(context, original, format)
                try {
                    withContext(Dispatchers.Main) {
                        if (share) context.startActivity(shareIllustration(context, staged, name, format.mime))
                        else {
                            pendingFile = staged.name
                            try { exporter.launch(name) } catch (error: Exception) {
                                pendingFile = null
                                throw error
                            }
                        }
                    }
                } catch (e: Exception) {
                    staged.delete()
                    throw e
                }
            }
        }
    }
    return OriginalImageExport(busy || pendingFile != null, ::export)
}
