package cc.novelia.app.files.comic

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import cc.novelia.app.data.model.*
import cc.novelia.app.data.storage.LocalStore
import cc.novelia.app.data.updates.withSavedBook
import cc.novelia.app.data.storage.hashName
import cc.novelia.app.files.DocumentTools
import cc.novelia.app.files.importing.DocumentImportResult
import cc.novelia.app.files.importing.documentImportLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

private data class TreeEntry(val id: String, val name: String, val folder: Boolean)

private class SeriesTree(val resolver: ContentResolver, val tree: Uri, val check: () -> Unit) {
    val root: String = DocumentsContract.getTreeDocumentId(tree)
    private var visited = 0
    fun uri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
    fun open(id: String) = requireNotNull(resolver.openInputStream(uri(id))) { "无法读取漫画文件" }
    fun list(id: String): List<TreeEntry> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        return requireNotNull(resolver.query(children, columns, null, null, null)) { "无法读取系列文件夹" }.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    check()
                    require(++visited <= 10000) { "目录中的文件过多" }
                    val name = cursor.getString(1) ?: continue
                    if (name.isBlank() || name.startsWith('.') || name == "__MACOSX") continue
                    require('/' !in name && '\\' !in name && name.length <= 255) { "漫画文件名无效" }
                    add(TreeEntry(cursor.getString(0), name, cursor.getString(2) == Document.MIME_TYPE_DIR))
                }
            }
        }
    }
    fun copyFolder(id: String, put: (String, InputStream) -> Unit) {
        val pending = ArrayDeque<Pair<String,String>>().apply { add(id to "") }
        val seen = mutableSetOf<String>()
        while (pending.isNotEmpty()) {
            val (dir, prefix) = pending.removeFirst()
            require(seen.add(dir) && prefix.length < 4096) { "漫画目录循环或层级过深" }
            for (entry in list(dir)) {
                if (entry.folder) pending.add(entry.id to prefix + entry.name + "/")
                else if (isComicImage(entry.name)) open(entry.id).use { put(prefix + entry.name, it) }
            }
        }
    }
}

private fun LocalStore.seriesLinks() = context.getSharedPreferences("comic-series-trees", Context.MODE_PRIVATE)
internal fun LocalStore.seriesTree(id: String): Uri? = seriesLinks().getString(id, null)?.let(Uri::parse)

/** 构建候选原件，预览期间只读书库。确认时重新核对原件版本，再原子发布。 */
internal suspend fun importComicSeries(store: LocalStore, tree: Uri, targetId: String? = null,
    confirmChanges: suspend (ComicSeriesChanges) -> Boolean = { true },
    progress: (String) -> Unit = {}): DocumentImportResult = withContext(Dispatchers.IO) {
    val job = coroutineContext
    val check = { job.ensureActive() }
    val links = store.seriesLinks()
    fun linkedId() = targetId ?: links.all.entries.firstOrNull {
        it.value == tree.toString() && store.documentSource(it.key, "cbz").isFile
    }?.key
    val existing = documentImportLock.withLock {
        linkedId()?.let { store.documentIndex(it) }.also {
            require(targetId == null || it?.comicSeries == true && store.documentSource(targetId, "cbz").isFile) { "系列原件不可用" }
        }
    }
    val browser = SeriesTree(store.context.contentResolver, tree, check)
    val items = browser.list(browser.root)
    val title = browser.resolver.query(browser.uri(browser.root), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: "本地系列"
    val incoming = items.filter { it.folder || it.name.substringAfterLast('.').lowercase() in comicArchiveFormats }
    val chapters = incoming.associateBy { if (it.folder) it.name else it.name.substringBeforeLast('.') }
    require(chapters.size == incoming.size) { "存在同名话数，请先区分文件名" }
    require(existing != null || chapters.isNotEmpty()) { "请选择包含分话压缩包或分话图片目录的系列文件夹" }
    val id = existing?.id ?: UUID.randomUUID().toString()
    val ref = BookRef("local", id)
    val source = store.documentSource(id, "cbz")
    val stage = Files.createTempDirectory(store.context.cacheDir.toPath(), "series-").toFile()
    try {
        val packed = File(stage, "series.cbz")
        val oldPages: SeriesContents = mutableMapOf()
        val newPages: SeriesContents = mutableMapOf()
        val oldChapters = existing?.chapters.orEmpty().associateBy { it.title }
        val changes = ZipOutputStream(packed.outputStream().buffered()).use { out ->
            out.setLevel(java.util.zip.Deflater.BEST_SPEED)
            var expanded = 0L
            var count = 0
            fun put(path: String, input: InputStream): ZipEntry {
                require(++count <= 10000 && path.length <= 4096) { "系列页数过多或路径过长" }
                val entry = ZipEntry(path).apply { time = 0 }
                out.putNextEntry(entry)
                expanded += transferComic(input, out, minOf(comicPageLimit.toLong(), comicExpandedLimit - expanded), check)
                out.closeEntry()
                require(packed.length() <= comicInputLimit) { "系列超过 1 GiB" }
                return entry
            }
            put(seriesMarker, "1".byteInputStream())
            if (existing == null) {
                for (entry in items.filter { !it.folder && (it.name.equals("ComicInfo.xml", true) ||
                    it.name.equals("cover.jpg", true) || it.name.equals("cover.png", true)) })
                    browser.open(entry.id).use { put(entry.name, it) }
            }
            for (chapter in chapters.keys.sortedWith(comicOrder())) {
                check()
                progress("正在检查 " + chapter)
                val item = chapters.getValue(chapter)
                fun page(path: String, input: InputStream) { newPages.recordPage(put(chapter + "/" + path, input)) }
                if (item.folder) browser.copyFolder(item.id, ::page)
                else {
                    val part = File(stage, "chapter.tmp")
                    browser.open(item.id).use { input -> part.outputStream().use { transferComic(input, it, comicInputLimit, check) } }
                    visitComicArchive(part, item.name.substringAfterLast('.').lowercase(), check) { path, _, open ->
                        if (isComicImage(path)) open().use { page(path, it) }
                        false
                    }
                    part.delete()
                }
                require(chapter in newPages) { "章节中没有漫画页：" + chapter }
            }
            if (existing == null) seriesChanges(oldPages, newPages)
            else ZipFile(source).use { old ->
                for (entry in old.entries()) {
                    check()
                    if (entry.name == seriesMarker) continue
                    if ('/' in entry.name && entry.name.substringBefore('/') in oldChapters) oldPages.recordPage(entry)
                    else old.getInputStream(entry).use { put(entry.name, it) }
                }
                val diff = seriesChanges(oldPages, newPages)
                val retained = diff.retained.toSet()
                for (entry in old.entries()) {
                    if (entry.name.substringBefore('/') in retained && '/' in entry.name)
                        old.getInputStream(entry).use { put(entry.name, it) }
                }
                diff
            }
        }
        require(packed.length() <= comicInputLimit) { "系列超过 1 GiB" }
        if (existing != null && changes.changed && !confirmChanges(changes))
            return@withContext DocumentImportResult(ref, false, "已取消系列更新")

        documentImportLock.withLock {
            check()
            val current = linkedId()?.let(store::documentIndex)
            require(current?.id == existing?.id && current?.sourceHash == existing?.sourceHash) { "系列已发生变化，请重新刷新目录" }
            val doc = if (existing != null && !changes.changed) existing else {
                val digest = packed.inputStream().use { DocumentTools.digest(it, comicInputLimit, check) }
                val parsed = indexComic(packed, title + ".cbz", digest, stage, check)
                val renames = changes.renamed.entries.associate { (from, to) -> to to from }
                val used = oldChapters.values.mapTo(mutableSetOf()) { it.id }
                val stable = parsed.chapters.map { chapter ->
                    val previous = oldChapters[renames[chapter.title] ?: chapter.title]
                    val chapterId = previous?.id ?: if (used.add(chapter.id)) chapter.id else hashName(UUID.randomUUID().toString())
                    chapter.copy(id = chapterId)
                }
                parsed.copy(id = id, name = existing?.name ?: parsed.name, importedAt = existing?.importedAt ?: parsed.importedAt,
                    chapters = stable).also { next ->
                    val hash = requireNotNull(next.coverImage)
                    val cover = store.documentImage(id, hash)
                    cover.parentFile?.mkdirs()
                    if (!cover.exists()) Files.move(File(stage, hash).toPath(), cover.toPath())
                    check()
                    store.publishComicSeries(next, packed)
                }
            }
            val restored = store.state.value.books.none { it.book.ref == ref }
            if (changes.changed || restored) store.update { state ->
                val saved = state.books.firstOrNull { it.book.ref == ref }
                val card = (saved?.book ?: BookCard(ref, doc.name)).copy(
                    cover = doc.coverImage?.let { store.documentImage(id, it).absolutePath },
                    authors = listOfNotNull(doc.comicMetadata?.writer?.takeIf(String::isNotBlank)), medium = BookMedium.Comic,
                    subtitle = "漫画系列 · " + doc.chapters.size + " 话", total = doc.chapters.size, localChapterCount = doc.chapters.size)
                val updated = state.withSavedBook(card, saved?.folder ?: DEFAULT_FOLDER)
                val position = state.positions[ref.key]
                if (existing == null) updated else updated.copy(
                    positions = if (position == null) updated.positions else updated.positions + (ref.key to position.afterSeriesRefresh(existing, doc)),
                    notes = updated.notes.map { note ->
                        if (note.key != ref.key || !note.comicPage) note else {
                            val target = Position(note.chapterId, note.paragraph + 1, title = note.chapterTitle).afterSeriesRefresh(existing, doc)
                            note.copy(paragraph = target.index - 1, chapterTitle = target.title, quote = "第 ${target.index} 页")
                        }
                    })
            }
            val editor = links.edit()
            links.all.filter { (other, uri) -> other != id && uri == tree.toString() }.keys.forEach { editor.remove(it) }
            editor.putString(id, tree.toString()).apply()
            DocumentImportResult(ref, changes.changed || restored,
                if (existing == null || restored) null else if (changes.changed) "系列目录已更新" else "已经是最新目录")
        }
    } finally { stage.deleteRecursively() }
}
