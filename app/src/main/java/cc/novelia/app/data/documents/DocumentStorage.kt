package cc.novelia.app.data.documents

import cc.novelia.app.data.model.LocalChapter
import cc.novelia.app.data.model.LocalDocument
import cc.novelia.app.data.model.ArchivePage
import cc.novelia.app.data.model.LocalReadingContent
import cc.novelia.app.data.model.displayChapterCount
import cc.novelia.app.data.model.findIllustrationParagraphs
import cc.novelia.app.data.model.localImageId
import cc.novelia.app.data.model.comicArchiveFormats
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.storage.hashName
import cc.novelia.app.files.epub.EPUB_TITLE_VERSION
import cc.novelia.app.files.epub.EPUB_CONTENT_VERSION
import cc.novelia.app.files.epub.recoverEpubChapter
import cc.novelia.app.files.epub.chapterIds
import cc.novelia.app.files.epub.readEpubAuthors
import cc.novelia.app.files.epub.readEpubDirectory
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString

private val documentIdPattern = Regex("[a-zA-Z0-9-]+")
private val chapterHashPattern = Regex("[a-f0-9]{64}")

/**
 * 将本地文档拆为轻量目录与按内容哈希命名的章节文件，阅读时只加载当前章。
 * 保存顺序是先写完全部章节、最后提交目录；中途失败不会发布指向半成品的新目录。
 * read/write 由外层注入原子文件实现，并由 LocalStore 的文档锁串行保护。
 */
internal class DocumentStorage(
    private val directory: File,
    private val read: (File) -> String,
    private val write: (File, String) -> Unit
) {
    fun exists(id: String): Boolean = manifest(id).let { it.isFile || File(it.path + ".bak").isFile }

    /** 仅列出已提交目录，不读取正文；保留副本即使已移出书架也参加重复导入检测。 */
    fun ids(): List<String> = directory.listFiles().orEmpty().asSequence()
        .filter { it.isFile && (it.name.endsWith(".json") || it.name.endsWith(".json.bak")) }
        .map { it.name.removeSuffix(".bak").removeSuffix(".json") }
        .filter { it != "source-index" && it.matches(documentIdPattern) }
        .distinct().sorted().toList()

    /** 读取目录并惰性迁移旧的整本格式；迁移遇到 IO 错误时仍返回可读旧文档。 */
    fun index(id: String): LocalDocument {
        val document = appJson.decodeFromString<LocalDocument>(read(manifest(id)))
        require(document.id == id) { "本地文档标识不一致" }
        if (document.chapterFiles.isNotEmpty()) {
            require(document.chaptersById.size == document.chapters.size && document.chapterFiles.keys == document.chaptersById.keys) { "本地章节索引不完整" }
            return document
        }
        // 旧导入和恢复的可移植备份只迁移一次，不改动原始文件。
        // 存储空间不足时，仍应允许读取原本可用的旧格式文档。
        return try { save(document) } catch (_: IOException) { document }
    }

    /** 输入必须含完整正文，不能把空正文的目录对象当作新文档保存；同内容章节可复用文件。 */
    fun save(document: LocalDocument, checkCancelled: () -> Unit = {}): LocalDocument {
        require(document.chapterFiles.isEmpty()) { "保存文档需要完整章节正文" }
        require(document.chaptersById.size == document.chapters.size) { "本地章节标识重复" }
        val files = saveChapters(document, checkCancelled)
        checkCancelled()
        val fragments = document.splitTocFragments()
        val index = document.copy(chapters = document.chapters.map { checkCancelled(); it.descriptor(document.format, fragments[it.id].orEmpty()) },
            images = emptyMap(), chapterFiles = files)
        checkCancelled()
        write(manifest(document.id), appJson.encodeToString(index))
        return index
    }

    /** 仅对长目录中的独立文件并发写入。批次有数量和大小上限，异常和取消都先收齐写入再释放文档锁。 */
    private fun saveChapters(document: LocalDocument, checkCancelled: () -> Unit): Map<String, String> {
        require(document.id.matches(documentIdPattern))
        val folder = File(directory, "${document.id}-chapters")
        val files = LinkedHashMap<String, String>(document.chapters.size)
        val writers = if(document.chapters.size >= 128) Executors.newFixedThreadPool(3).asCoroutineDispatcher() else null
        writers.use {
            val batch = ArrayList<Pair<File, String>>(12)
            var characters = 0
            fun flush() {
                if(batch.isEmpty()) return
                checkCancelled()
                // save 在文档锁内同步返回。仅分发原子写入，取消检查仍在调用线程执行。
                runBlocking(requireNotNull(writers)) {
                    for((file, text) in batch) launch { write(file, text) }
                }
                batch.clear()
                characters = 0
            }
            var ready = false
            for(chapter in document.chapters) {
                checkCancelled()
                val text = appJson.encodeToString(chapter)
                val hash = hashName(text)
                files[chapter.id] = hash
                val file = File(folder, "$hash.json")
                if(file.isFile) continue
                if(!ready) { folder.mkdirs(); ready = true }
                if(writers == null || text.length >= 256_000) write(file, text)
                else {
                    batch.add(file to text)
                    characters += text.length
                    if(batch.size == 12 || characters >= 256_000) flush()
                }
            }
            flush()
        }
        return files
    }

    /** 外置章节校验哈希和 ID；升级过的 EPUB 以目录中的标题为准。 */
    fun chapter(index: LocalDocument, chapterId: String): LocalChapter {
        val descriptor = index.chaptersById[chapterId] ?: error("本地章节不存在")
        return chapter(index, descriptor)
    }

    fun displayChapterCount(index: LocalDocument, checkCancelled: () -> Unit): Int = index.displayChapterCount { descriptor ->
        checkCancelled()
        chapter(index, descriptor)
    }

    private fun chapter(index: LocalDocument, descriptor: LocalChapter): LocalChapter {
        val hash = index.chapterFiles[descriptor.id] ?: return descriptor
        val text = read(chapterFile(index.id, hash))
        require(hashName(text) == hash) { "本地章节文件校验失败" }
        val chapter = appJson.decodeFromString<LocalChapter>(text)
        val indexHasEpubTitles = index.format == "epub" && index.epubTitleVersion > 0
        require(chapter.id == descriptor.id && (indexHasEpubTitles || chapter.title == descriptor.title)) { "本地章节文件与目录不一致" }
        return if (indexHasEpubTitles && chapter.title != descriptor.title) chapter.copy(title = descriptor.title) else chapter
    }

    /** 从原件恢复整本目录，只提交轻量索引，保留正文文件和所有定位标识。 */
    fun recoverEpubTitles(index: LocalDocument, source: File): LocalDocument {
        if (index.format != "epub" || index.epubTitleVersion >= EPUB_TITLE_VERSION || index.chapterFiles.isEmpty() || !source.isFile) return index
        val directory = readEpubDirectory(source, index.chapterFiles.keys)
        if (directory.titles.keys != index.chapterFiles.keys) return index
        val next = index.copy(chapters = index.chapters.map { it.copy(title = directory.titles.getValue(it.id), tocAnchorsIndexed = false) },
            epubTitleVersion = EPUB_TITLE_VERSION, epubNavigationIds = directory.navigation.chapterIds(), epubNavigation = directory.navigation,
            epubContinuations = directory.continuations)
        write(manifest(index.id), appJson.encodeToString(next))
        return next
    }

    fun full(index: LocalDocument, checkCancelled: () -> Unit = {}): LocalDocument = index.copy(
        chapters = index.chapters.map { checkCancelled(); chapter(index, it) }, chapterFiles = emptyMap())

    fun recoverEpubAuthors(index: LocalDocument, source: File, checkCancelled: () -> Unit): LocalDocument {
        val next = index.copy(authors = readEpubAuthors(source, checkCancelled))
        checkCancelled()
        write(manifest(index.id), appJson.encodeToString(next))
        return next
    }

    /** 只升级当前章；先提交新正文，再原子替换目录，失败时仍可读取旧章。 */
    fun replaceChapter(index: LocalDocument, chapter: LocalChapter): LocalDocument {
        require(index.chapterFiles.isNotEmpty() && index.chapters.any { it.id == chapter.id && it.title == chapter.title })
        val text = appJson.encodeToString(chapter)
        val hash = hashName(text)
        val file = chapterFile(index.id, hash)
        if (!file.isFile) { file.parentFile?.mkdirs(); write(file, text) }
        val fragments = index.splitTocFragments()[chapter.id].orEmpty()
        val next = index.copy(chapters = index.chapters.map { if (it.id == chapter.id) chapter.descriptor(index.format, fragments) else it },
            chapterFiles = index.chapterFiles + (chapter.id to hash))
        write(manifest(index.id), appJson.encodeToString(next))
        return next
    }

    fun recordDownloadMode(index: LocalDocument, mode: String): LocalDocument {
        require(mode in setOf("zh", "jp", "jp-zh", "zh-jp"))
        val next = index.copy(downloadMode = mode)
        write(manifest(index.id), appJson.encodeToString(next))
        return next
    }

    fun recordComicIndex(index: LocalDocument, tokens: Map<String, List<String>>, pages: Collection<ArchivePage>): LocalDocument {
        val next = index.copy(chapters = index.chapters.map { chapter ->
            tokens[chapter.id]?.let { chapter.copy(comicPageTokens = it) } ?: chapter
        }, epubImagePages = pages.toList())
        write(manifest(index.id), appJson.encodeToString(next))
        return next
    }

    private fun LocalDocument.splitTocFragments(): Map<String, Set<String>> =
        epubNavigation.mapNotNull { it.target }.distinct().groupBy { it.chapterId }.filterValues { it.size > 1 }
            .mapValues { (_, targets) -> targets.mapNotNullTo(mutableSetOf()) { it.fragment } }

    private fun LocalChapter.descriptor(format: String, fragments: Set<String>): LocalChapter {
        val images = if (format == "epub") findIllustrationParagraphs() else null
        val anchors = if (images.isNullOrEmpty()) readingContent.anchors.filterKeys { it in fragments } else readingContent.anchors
        val pageTokens = paragraphs.takeIf { it.isNotEmpty() && when {
            format in comicArchiveFormats -> it.all { token -> token.startsWith("novelia-archive:") }
            format == "epub" -> it.all { token -> token.localImageId() != null }
            else -> false
        } }
        return copy(paragraphs = emptyList(), readingContent = LocalReadingContent(anchors = anchors),
            illustrationParagraphs = images, comicPageTokens = pageTokens,
            tocAnchorsIndexed = fragments.isNotEmpty() && (epubContentVersion >= EPUB_CONTENT_VERSION || anchors.keys.containsAll(fragments)))
    }

    /** 旧索引只需从已保存的正文补一次。单章缺失时保留未知状态，其余目录项仍可使用。 */
    fun recoverTocIndex(index: LocalDocument, persist: Boolean, source: File? = null, checkCancelled: () -> Unit): LocalDocument {
        if (index.format != "epub" || index.chapterFiles.isEmpty()) return index
        val splits = index.splitTocFragments()
        var changed = false
        val chapters = index.chapters.map { entry ->
            checkCancelled()
            val fragments = splits[entry.id].orEmpty()
            if (entry.illustrationParagraphs != null && (fragments.isEmpty() || entry.tocAnchorsIndexed)) return@map entry
            val chapter = try { chapter(index, entry) }
            catch (_: IOException) { return@map entry }
            catch (_: IllegalArgumentException) { return@map entry }
            var descriptor = chapter.descriptor(index.format, fragments)
            // 早期正文可能缺少锚点。尽量复用上次从原件恢复的定位。
            if (entry.readingContent.anchors.isNotEmpty()) {
                val anchors = entry.readingContent.anchors + descriptor.readingContent.anchors
                descriptor = descriptor.copy(readingContent = LocalReadingContent(anchors = anchors),
                    tocAnchorsIndexed = descriptor.tocAnchorsIndexed || (fragments.isNotEmpty() && anchors.keys.containsAll(fragments)))
            }
            if (fragments.isNotEmpty() && !descriptor.tocAnchorsIndexed && source?.isFile == true) {
                val recovered = try { recoverEpubChapter(source, chapter, index.downloadMode, checkCancelled) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
                if (recovered != null) descriptor = descriptor.copy(readingContent = LocalReadingContent(anchors = recovered.readingContent.anchors),
                    tocAnchorsIndexed = true)
            }
            if (descriptor != entry) changed = true
            descriptor
        }
        if (!changed) return index
        val next = index.copy(chapters = chapters)
        checkCancelled()
        if (persist) {
            try { write(manifest(index.id), appJson.encodeToString(next)) }
            catch (_: IOException) { /* 空间不足时，本次仍可使用内存中的标记。 */ }
        }
        return next
    }

    /** 只更新目录名称；分卷 ID、源文件哈希和外置章节文件均保持稳定。 */
    fun rename(index: LocalDocument, name: String): LocalDocument {
        val title = name.trim()
        require(title.isNotEmpty()) { "小说名称不能为空" }
        val renamed = index.copy(name = title)
        write(manifest(index.id), appJson.encodeToString(renamed))
        return renamed
    }

    fun remove(id: String) {
        val file = manifest(id)
        listOf(file, File(file.path + ".bak"), File(file.path + ".new")).forEach { it.delete() }
        val chapters = File(directory, "$id-chapters")
        chapters.listFiles()?.filter { it.isFile }?.forEach { it.delete() }
        chapters.delete()
    }

    private fun manifest(id: String): File {
        require(id.matches(documentIdPattern))
        return File(directory, "$id.json")
    }
    private fun chapterFile(id: String, hash: String): File {
        require(id.matches(documentIdPattern) && hash.matches(chapterHashPattern))
        return File(directory, "$id-chapters/$hash.json")
    }
}
