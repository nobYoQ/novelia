package cc.novelia.app.ui.reader

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import cc.novelia.app.data.images.BookCoverStore
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.data.storage.LocalStore
import cc.novelia.app.reader.ReadingParagraph
import cc.novelia.app.sharing.*
import cc.novelia.app.ui.components.base.friendlyMessage
import cc.novelia.app.ui.components.media.IllustrationViewer
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun LocalStore.readerImage(ref: BookRef?, paragraph: ReadingParagraph): Any? {
    paragraph.imageUrl?.let { return it }
    val id = paragraph.localImageId ?: return null
    return if (ref != null && ref.isLocal) documentImage(ref.id, id) else null
}

internal data class IllustrationCoverTarget(val ref: BookRef, val action: String, val title: String)

internal fun illustrationCoverTargets(ref: BookRef?, title: String, books: List<SavedBook>): List<IllustrationCoverTarget> {
    if (ref == null) return emptyList()
    val entry = books.firstOrNull { it.book.ref == ref }
    val parent = if (ref.isLocal && entry?.parentWenkuKey != null)
        books.firstOrNull { it.book.ref.key == entry.parentWenkuKey && it.book.ref.isVolumeParent }?.book else null
    val current = IllustrationCoverTarget(ref, if (parent == null) "设为本书封面" else "设为本卷封面",
        entry?.book?.title?.takeIf(String::isNotBlank) ?: title.ifBlank { ref.key })
    return if (parent == null) listOf(current) else listOf(current, IllustrationCoverTarget(parent.ref,
        if (parent.ref.isWenku) "设为文库总集封面" else "设为本地总集封面", parent.title))
}

private class CreateIllustrationDocument : ActivityResultContracts.CreateDocument("image/*") {
    override fun createIntent(context: Context, input: String): Intent = super.createIntent(context, input)
        .setType(MimeTypeMap.getSingleton().getMimeTypeFromExtension(input.substringAfterLast('.')) ?: "image/*")
}

private data class GalleryImage(val paragraph: ReadingParagraph, val model: Any)
private data class CoverPreview(val target: IllustrationCoverTarget, val revision: Long, val bitmap: Bitmap)

@Composable internal fun ReaderIllustrationGallery(paragraphs: List<ReadingParagraph>, source: Int,
    onSource: (Int) -> Unit, imageModel: (ReadingParagraph) -> Any?, ref: BookRef?, book: String, chapter: String,
    books: List<SavedBook>, covers: BookCoverStore, onDismiss: () -> Unit) {
    val images = remember(paragraphs, ref) { paragraphs.mapNotNull { p -> imageModel(p)?.let { GalleryImage(p, it) } } }
    val index = images.indexOfFirst { it.paragraph.index == source }
    if (index < 0) {
        LaunchedEffect(source) { onDismiss() }
        return
    }
    val image = images[index]
    val targets = remember(ref, book, books) { illustrationCoverTargets(ref, book, books) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var preview by remember(source) { mutableStateOf<CoverPreview?>(null) }
    var pendingFile by rememberSaveable { mutableStateOf<String?>(null) }
    // 查看器和取景框各自有独立窗口，只在最上层显示提示，避免被对话框遮住。
    val snackbar = remember { SnackbarHostState() }
    fun message(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }
    fun runAction(work: suspend () -> Unit) {
        if (busy) return
        snackbar.currentSnackbarData?.dismiss()
        busy = true
        scope.launch(Dispatchers.Main.immediate) {
            try { work() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) { message(e.friendlyMessage()) }
            finally { busy = false }
        }
    }
    val exporter = rememberLauncherForActivityResult(remember { CreateIllustrationDocument() }) { uri ->
        val name = pendingFile
        pendingFile = null
        if (name != null) runAction {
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
    fun export(share: Boolean) = runAction {
        withIllustrationFile(context, image.model) { original ->
            val format = illustrationFormat(original)
            val name = illustrationName(book, chapter, index + 1, format)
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
    IllustrationViewer(image.model, description = image.paragraph.imageDescription,
        index = index, count = images.size, busy = busy || pendingFile != null,
        snackbar = snackbar.takeIf { preview == null },
        onNavigate = { next -> images.getOrNull(next)?.let { onSource(it.paragraph.index) } },
        menuContent = { close ->
            DropdownMenuItem({ Text("保存原图") }, { close(); export(false) })
            DropdownMenuItem({ Text("分享图片") }, { close(); export(true) })
            targets.forEach { target ->
                DropdownMenuItem(text = { Column {
                    Text(target.action)
                    Text(target.title, style = MaterialTheme.typography.labelSmall, maxLines = 2)
                } }, onClick = {
                    close()
                    val revision = covers.revision(target.ref)
                    runAction {
                        val bitmap = withIllustrationFile(context, image.model) { loadCoverPreview(context, it) }
                        preview = CoverPreview(target, revision, bitmap)
                    }
                })
            }
        }, onDismiss = onDismiss)
    preview?.let { crop ->
        if (targets.none { it.ref == crop.target.ref }) {
            LaunchedEffect(crop) { preview = null; message("书目挂载已变更，请重新选择封面") }
        } else IllustrationCoverCrop(crop.bitmap, "${crop.target.action} · ${crop.target.title}", busy, snackbar, { preview = null }) { position ->
            runAction {
                try {
                    saveIllustrationCover(context, covers, crop.target.ref, crop.revision, crop.bitmap, position)
                } catch (e: IllegalStateException) {
                    if (e is CancellationException || covers.revision(crop.target.ref) == crop.revision) throw e
                    preview = null
                    message("封面已变更，请重新选择图片")
                    return@runAction
                }
                preview = null
                message("已更换《${crop.target.title}》的本机封面")
            }
        }
    }
}
