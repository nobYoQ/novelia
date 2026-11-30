package cc.novelia.app.files.importing

import android.net.Uri
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import cc.novelia.app.files.comic.*
import cc.novelia.app.data.model.comicArchiveFormats
import cc.novelia.app.NoveliaApplication
import cc.novelia.app.data.library.withDownloadedVolume
import cc.novelia.app.data.library.withWenkuSiteOrder
import cc.novelia.app.data.library.siteVolumeIds
import cc.novelia.app.data.library.originBook
import cc.novelia.app.data.library.originVolumeId
import cc.novelia.app.data.library.withDownloadLink
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.bookMedium
import cc.novelia.app.data.storage.restoreBookMedia
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.DownloadEntry
import cc.novelia.app.data.model.LocalDocument
import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.data.model.displayChapterCount
import cc.novelia.app.data.model.localDocumentSubtitle
import cc.novelia.app.data.storage.LocalStore
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.storage.hashName
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import cc.novelia.app.files.DocumentTools
import cc.novelia.app.files.DownloadWorker
import cc.novelia.app.files.downloads.downloadFile
import cc.novelia.app.files.downloads.downloadedBookLock
import cc.novelia.app.files.epub.contentMode

/** imported 仅在本次创建新文档时为 true；命中源文件哈希会返回现有引用。 */
data class DocumentImportResult(val ref: BookRef, val imported: Boolean, val detail: String? = null)
internal val documentImportLock = Mutex()

private fun fileLimit(name: String) = if (name.substringAfterLast('.').lowercase() in comicArchiveFormats) comicInputLimit else DocumentTools.MAX_INPUT.toLong()

private fun copyImport(input: InputStream, target: File, limit: Long = DocumentTools.MAX_INPUT.toLong(), checkCancelled: () -> Unit) {
    target.outputStream().use { output ->
        val buffer = ByteArray(65536)
        var total = 0L
        while (true) {
            checkCancelled()
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= limit) { "文件超过导入限制（${limit / 1048576} MiB）" }
            output.write(buffer, 0, count)
        }
    }
}

/**
 * 将文档提供器的 URI 流暂存到磁盘，再进入统一导入流程。
 * 提供器声明的大小可能缺失或不可信，因此复制时仍逐块检查上限和取消状态；
 * finally 清理本次输入暂存文件，不要求提供器返回可以直接访问的本地文件路径。
 */
suspend fun importDocumentUri(store: LocalStore, uri: Uri,
    chooseChapters: (suspend (String, List<Pair<String, Int>>) -> Boolean)? = null,
    onProgress: (String) -> Unit = {}): DocumentImportResult = withContext(Dispatchers.IO) {
    require(uri.scheme == "content") { "无法读取此文件，请从文件管理器重新分享或使用书架导入" }
    onProgress("正在读取文件")
    val resolver = store.context.contentResolver
    if (DocumentsContract.isTreeUri(uri) && uri.pathSegments.size == 2) {
        val archive = File.createTempFile("comic-folder-", ".cbz", store.context.cacheDir)
        try {
            onProgress("正在整理漫画文件夹")
            val job = coroutineContext
            val title = packComicFolder(resolver, uri, archive) { job.ensureActive() }
            return@withContext importLocalDocument(store, archive, "$title.cbz", chooseChapters = { _, _ -> false }, onProgress = onProgress)
        } finally { archive.delete() }
    }
    val metadata = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) {
                val sizeColumn = it.getColumnIndex(OpenableColumns.SIZE)
                val size = if(sizeColumn >= 0 && !it.isNull(sizeColumn)) it.getLong(sizeColumn) else null
                val nameColumn = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                (if(nameColumn >= 0) it.getString(nameColumn) else null) to size
            } else null
        }
    } catch(cancelled: CancellationException) { throw cancelled }
    catch(_: Exception) { null }

    val mime = runCatching { resolver.getType(uri) }.getOrNull()
    val name = documentImportName(metadata?.first, uri.lastPathSegment, mime)
    val limit = fileLimit(name)
    require((metadata?.second ?: 0) <= limit) { "文件超过导入限制（${limit / 1048576} MiB）" }
    val staged = File.createTempFile("document-input-", ".tmp", store.context.cacheDir)
    try {
        val workContext = coroutineContext
        resolver.openInputStream(uri)?.use { copyImport(it, staged, limit) { workContext.ensureActive() } } ?: error("无法读取文件")
        importLocalDocument(store, staged, name, chooseChapters = chooseChapters, onProgress = onProgress)
    } finally { staged.delete() }
}

/**
 * 解析和分话预览不占用发布锁；写入前二次查重，防止并发导入同一文件产生两份书籍。
 * 命中源文件哈希时返回原引用且 imported=false，保留已有阅读位置和用户的分卷归属。
 * 新文档使用新 ID；安装失败仅清理这个新文档，图片先流式写入暂存目录以控制内存占用。
 */
suspend fun importLocalDocument(store: LocalStore, file: File, name: String = file.name, title: String? = null,
    downloadMode: String? = null, chooseChapters: (suspend (String, List<Pair<String, Int>>) -> Boolean)? = null,
    onProgress: (String) -> Unit = {}): DocumentImportResult = withContext(Dispatchers.IO) {
    onProgress("正在检查重复文件")
    val limit = fileLimit(name)
    require(file.length() <= limit) { "文件超过导入限制（${limit / 1048576} MiB）" }
    val workContext = coroutineContext
    val hash = file.inputStream().use { DocumentTools.digest(it, limit) { workContext.ensureActive() } }
    suspend fun existing(): DocumentImportResult? = store.findDocumentByHash(hash) { workContext.ensureActive() }?.let {
        if (downloadMode != null) store.recordDocumentDownloadMode(it.id, downloadMode)
        if(store.state.value.books.none { saved -> saved.book.ref == it }) {
            val document = store.documentIndex(it.id)
            val count = store.documentDisplayChapterCount(document) { workContext.ensureActive() }
            store.saveBook(store.importedBookCard(it, document, count))
        } else if (store.state.value.books.firstOrNull { saved -> saved.book.ref == it }?.book?.medium == null) {
            store.restoreBookMedia(setOf(it))
        }
        DocumentImportResult(it, false)
    }
    documentImportLock.withLock { existing() }?.let { return@withContext it }
    val images = java.nio.file.Files.createTempDirectory(store.context.cacheDir.toPath(), "document-images-").toFile()
    try {
        onProgress("正在解析章节")
        val parsed = if (name.substringAfterLast('.').lowercase() in comicArchiveFormats) {
            indexComic(file, name, hash, images) { workContext.ensureActive() }
        } else DocumentTools.parseFile(name, file, { imageHash, input ->
            copyImport(input, File(images, imageHash)) { workContext.ensureActive() }
        }, hash, downloadMode) { workContext.ensureActive() }
        val choices = parsed.archiveChapterChoices()
        val grouped = choices.isNotEmpty() && (chooseChapters?.invoke(name, choices.map { it.title to it.paragraphs.size }) ?: true)
        val imagePages = if (parsed.imageOnlyEpub == true) images.listFiles().orEmpty().map {
            workContext.ensureActive()
            epubImagePage(it)
        } else emptyList()
        val document = parsed.copy(name = title ?: parsed.name, chapters = if (grouped) choices else parsed.chapters,
            epubImagePages = imagePages)
        documentImportLock.withLock {
            existing()?.let { return@withLock it }
            val ref = BookRef("local", document.id)
            try {
                onProgress("正在保存书籍")
                file.inputStream().use { copyImport(it, store.documentSource(document.id, document.format), limit) { workContext.ensureActive() } }
                images.listFiles().orEmpty().forEach { image ->
                    workContext.ensureActive()
                    val destination = store.documentImage(document.id, image.name).apply { parentFile?.mkdirs() }
                    if (!image.renameTo(destination)) image.copyTo(destination, overwrite = true)
                }
                store.saveDocument(document) { workContext.ensureActive() }
                val count = document.displayChapterCount { chapter -> workContext.ensureActive(); chapter }
                store.saveBook(store.importedBookCard(ref, document, count))
                DocumentImportResult(ref, true)
            } catch (error: Exception) {
                // 本次生成的新 ID 不可能对应已有的阅读副本。
                runCatching { store.removeDocument(document.id) }
                throw error
            }
        }
    } finally { images.deleteRecursively() }
}

private fun LocalStore.importedBookCard(ref: BookRef, document: LocalDocument, chapterCount: Int?) = BookCard(
    ref, document.name, cover = document.coverImage?.let { documentImage(document.id, it).absolutePath },
    subtitle = localDocumentSubtitle(document.format, chapterCount),
    authors = (document.authors.orEmpty() + listOfNotNull(document.comicMetadata?.writer?.takeIf { it.isNotBlank() })).distinct(),
    localChapterCount = chapterCount,
    medium = document.bookMedium { chapter -> documentChapter(ref.id, chapter) },
)

/** 开始阅读和批量导入共用来源解析、文件去重和文库挂载。 */
suspend fun importDownloadedDocument(app: NoveliaApplication, entry: DownloadEntry, onProgress: (String) -> Unit = {}): DocumentImportResult = downloadedBookLock.withLock {
    require(entry.status == "已完成") { "文件尚未下载完成" }
    val parent = entry.originBook()?.takeIf { it.isWenku }
    val sourceCard = entry.sourceCard ?: parent?.let { source ->
        app.store.state.value.books.firstOrNull { it.book.ref == source }?.book ?: try {
            val binding = app.session.capture()
            val cached = withContext(Dispatchers.IO) {
                val key = hashName("${binding.cacheAccount}:wenku/${source.id}")
                app.metadataCache.read(key)?.let { runCatching { appJson.decodeFromString<WenkuDetail>(it).card(source) }.getOrNull() }
            }
            app.session.ensureCurrent(binding)
            cached ?: withTimeoutOrNull(1_500) {
                app.api.get<WenkuDetail>("wenku/${source.id}").card(source).also { app.session.ensureCurrent(binding) }
            }
        } catch(e: CancellationException) { throw e }
        catch(_: Exception) { null }
    }
    val result = importDownloadedDocumentResult(app.store, entry, sourceCard, onProgress)
    if(app.store.state.value.deleteDownloadAfterImport) {
        // 必须先持久化可独立阅读的书架副本，才删除下载管理中的源文件。
        app.store.flush()
        DownloadWorker.remove(app, entry.id)
    }
    result
}

/** 重复文件复用已有副本和阅读位置，保留已手动指定的本地总集。 */
suspend fun importDownloadedDocument(store: LocalStore, entry: DownloadEntry, sourceCard: BookCard? = entry.sourceCard): BookRef =
    downloadedBookLock.withLock { importDownloadedDocumentResult(store, entry, sourceCard).ref }

private suspend fun importDownloadedDocumentResult(store: LocalStore, entry: DownloadEntry, sourceCard: BookCard?,
    onProgress: (String) -> Unit = {}): DocumentImportResult {
    require(entry.status == "已完成") { "文件尚未下载完成" }
    val result = importLocalDocument(store, store.downloadFile(entry), entry.fileName, entry.title, entry.contentMode(), onProgress = onProgress)
    store.update { it.withDownloadLink(entry, result.ref) }
    entry.originBook()?.takeIf { it.isWenku }?.let { source -> store.update { state ->
        val mountedParent = state.books.firstOrNull { it.book.ref == result.ref }?.parentWenkuKey
        if(state.books.any { it.book.ref.isLocalSeries && it.book.ref.key == mountedParent }) return@update state
        val parent = state.books.firstOrNull { it.book.ref == source }?.book
            ?: sourceCard?.takeIf { it.ref == source }
            ?: BookCard(source, "文库小说 ${source.id}", subtitle = "文库小说")
        val mounted = state.withDownloadedVolume(result.ref, parent).let { library ->
            library.copy(books = library.books.map { saved ->
                if(saved.book.ref == result.ref) saved.copy(sourceVolumeId = entry.originVolumeId()) else saved
            })
        }
        val ids = siteVolumeIds(sourceCard?.volumeIds?.takeIf { it.isNotEmpty() } ?: parent.volumeIds)
        if(ids.isEmpty()) mounted else mounted.withWenkuSiteOrder(source.key, ids,
            mounted.books.first { it.book.ref == source }.siteVolumeOrderDescending)
    }
    }
    return result
}
