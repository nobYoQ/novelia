package cc.novelia.app.data.storage

import android.content.Context
import android.util.AtomicFile
import cc.novelia.app.data.cache.ChapterCacheIndex
import cc.novelia.app.data.cache.ChapterCacheCatalog
import cc.novelia.app.data.cache.ChapterCacheGeneration
import cc.novelia.app.data.cache.ChapterCacheSummary
import cc.novelia.app.data.cache.CachedChapterEntry
import cc.novelia.app.data.cache.MetadataCache
import cc.novelia.app.data.cache.OfflineBookDetails
import cc.novelia.app.data.cache.WeightedMemoryCache
import cc.novelia.app.data.chapters.ChapterRequests
import cc.novelia.app.data.chapters.ChapterCacheKey
import cc.novelia.app.data.chapters.ChapterCheckpoint
import cc.novelia.app.data.chapters.clearChapterFreshness
import cc.novelia.app.data.documents.DocumentHashIndex
import cc.novelia.app.data.documents.DocumentStorage
import cc.novelia.app.data.library.withoutBook
import cc.novelia.app.data.library.LocalSeriesEdits
import cc.novelia.app.data.library.withEditedLocalSeries
import cc.novelia.app.data.library.withMountedVolumeReadingStatuses
import cc.novelia.app.data.library.withoutBooks
import cc.novelia.app.data.library.withDeletedBookRecords
import cc.novelia.app.data.library.withMigratedDownloadLinks
import cc.novelia.app.data.library.withReadingPosition
import cc.novelia.app.data.library.withMigratedReadingHistory
import cc.novelia.app.data.model.withStableFolderIds
import cc.novelia.app.data.webdav.WebDavProjection
import cc.novelia.app.data.updates.withSavedBook
import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.ArchivePage
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.model.hasWebIllustration
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.LocalChapter
import cc.novelia.app.data.model.LocalDocument
import cc.novelia.app.data.model.localDocumentFormats
import cc.novelia.app.data.model.LocalReadingContent
import cc.novelia.app.data.model.localDocumentSubtitle
import cc.novelia.app.data.model.Position
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.files.DocumentTools
import cc.novelia.app.files.downloads.downloadedBookLock
import cc.novelia.app.files.importing.documentImportLock
import cc.novelia.app.files.epub.EPUB_CONTENT_VERSION
import cc.novelia.app.files.epub.contentMode
import cc.novelia.app.files.epub.recoverEpubChapter
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString

/**
 * 本地书库的状态入口：内存中发布不可变 [LibraryState]，磁盘中原子保存小型状态快照。
 * 章节、文档及草稿正文分开存储，避免每次阅读进度变化都重写整本书。
 *
 * 修改状态应调用 [update]，需要等待保存完成的边界调用 [flush]。同步文件方法可能执行
 * 磁盘 IO，调用方应安排在后台线程。主状态损坏时进入保护模式，只有显式恢复可以解除。
 */
class LocalStore(val context: Context, private val syncDevicePreferences: () -> Boolean = { false }) {
    internal val customThemes = cc.novelia.app.data.theme.CustomThemeStore(this)
    internal val bookCovers = cc.novelia.app.data.images.BookCoverStore(File(context.filesDir, "book-covers"), context.cacheDir)
    private val stateFile = AtomicFile(File(context.filesDir, "library.json"))
    private val lastGoodFile = File(context.filesDir, "library-last-good.json")
    private val stateCodec = LibraryStateCodec(File(context.filesDir, "library-text"),
        { AtomicFile(it).openRead().bufferedReader(Charsets.UTF_8).use { reader -> reader.readText() } }, ::atomicText)
    private val initial = loadLibraryState(
        exists = File(context.filesDir, "library.json").exists() || File(context.filesDir, "library.json.bak").exists() ||
            lastGoodFile.exists() || File(lastGoodFile.path + ".bak").exists(),
        read = { stateFile.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() } },
        readLastGood = { AtomicFile(lastGoodFile).openRead().bufferedReader(Charsets.UTF_8).use { it.readText() } },
        decode = stateCodec::decode
    )
    // 进程重启时原传输已结束，WorkManager 满足约束后才会再次发出请求。
    private val mutable = MutableStateFlow(initial.state.copy(downloads = initial.state.downloads.map {
        if (it.active) it.queued() else it
    }).withMigratedReadingHistory().withStableFolderIds()
        .withMigratedDownloadLinks().withMountedVolumeReadingStatuses())
    private val mutableRecoveryIssue = MutableStateFlow(initial.issue)
    // 损坏快照仍可能包含可恢复的引用，应保留其历史正文载荷。
    private val preserveTextHistory = initial.issue != null || context.filesDir.listFiles().orEmpty().any { it.name.startsWith("library-damaged-") }
    val recoveryIssue = mutableRecoveryIssue.asStateFlow()
    private data class Revision(val number: Long, val state: LibraryState)
    private var revision = 0L
    private val diskLock = Any()
    private val persistence = StatePersistence<Revision>(CoroutineScope(SupervisorJob() + Dispatchers.IO)) { next ->
        synchronized(diskLock) {
            // 恢复提交后，原子提交之前排队的全部旧快照失效。
            val eligible = synchronized(this) { next.number == revision && mutableRecoveryIssue.value == null }
            // 普通界面状态更新无需等待 JSON 编码或文件系统写入。
            if (eligible) writeState(next.state)
        }
    }
    val state = mutable.asStateFlow()
    val persistenceError = persistence.error
    val cacheDir = File(context.filesDir, "chapters").apply { mkdirs() }
    val documentsDir = File(context.filesDir, "documents").apply { mkdirs() }
    val metadataDir = File(context.filesDir, "metadata").apply { mkdirs() }
    val metadataCache = MetadataCache(metadataDir)
    val downloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
    val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
    private val chapterLock = Any()
    private val documentLock = Any()
    private val checkedDocumentModes = mutableSetOf<String>()
    private val chapterMemory = WeightedMemoryCache<String, Chapter>(24, 12L * 1024 * 1024, ::chapterWeight)
    private val chapterIllustrations = mutableMapOf<String, Boolean>()
    private val documentMemory = WeightedMemoryCache<String, LocalDocument>(4, 32L * 1024 * 1024, ::documentWeight)
    private val localChapterMemory = WeightedMemoryCache<String, LocalChapter>(12, 12L * 1024 * 1024) { 64 + paragraphsWeight(it.paragraphs) + localContentWeight(it.readingContent) }
    private val documentStorage = DocumentStorage(documentsDir,
        { AtomicFile(it).openRead().bufferedReader(Charsets.UTF_8).use { reader -> reader.readText() } }, ::atomicText)
    private val sourceIndexDelegate = lazy {
        val file = File(documentsDir, "source-index.json")
        val initial = runCatching { appJson.decodeFromString<Map<String, String>>(AtomicFile(file).openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }) }.getOrDefault(emptyMap())
        DocumentHashIndex(initial, { loadDocumentIndex(safeId(it)).sourceHash }, { atomicText(file, appJson.encodeToString(it)) })
    }
    private val sourceIndex by sourceIndexDelegate
    private var importBatchDepth = 0
    private var importCatalogReady = false
    private val chapterCatalog = ChapterCacheCatalog(cacheDir, File(context.filesDir, "chapter-cache-index.json"))
    private val chapterIndex = ChapterCacheIndex(cacheDir, 256L * 1024 * 1024, chapterCatalog::keepDetailWithChapters)
    private val offlineDetails = OfflineBookDetails(cacheDir, metadataCache)
    private var legacyChapterCacheChecked = false
    private var legacyDirectoryIds: MutableSet<String>? = null
    private val examinedLegacyFiles = mutableSetOf<String>()
    private val mutableBookCacheGenerations = MutableStateFlow<Map<String, Long>>(emptyMap())
    val bookCacheGenerations = mutableBookCacheGenerations.asStateFlow()
    private val mutableCacheGeneration = MutableStateFlow(0L)
    val cacheGeneration = mutableCacheGeneration.asStateFlow()
    // 显示缓存状态用的修订号；不能复用会使在途下载失效的 cacheGeneration。
    private val mutableChapterCacheRevision = MutableStateFlow(0L)
    val chapterCacheRevision = mutableChapterCacheRevision.asStateFlow()
    val chapterRequests = ChapterRequests(this)
    private val chapterTasks by lazy { File(context.noBackupFilesDir, "chapter-tasks") }

    // 账号和书源只参与文件名摘要。重启后用当前登录绑定重新发起请求，绝不复用旧会话。
    private fun taskFile(key: ChapterCacheKey): File {
        val identity = key.binding.source + ":" + (key.binding.account?.let { "account:$it" } ?: "guest")
        return File(chapterTasks, hashName(key.book.key) + "-" + hashName(identity) + ".json")
    }

    internal fun pendingChapters(key: ChapterCacheKey, generation: ChapterCacheGeneration): ChapterCheckpoint? =
        withChapterCacheGeneration(key.book, generation) {
            runCatching {
                val text = AtomicFile(taskFile(key)).openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
                appJson.decodeFromString<ChapterCheckpoint>(text)
            }.getOrNull()
        }

    internal fun savePendingChapters(key: ChapterCacheKey, generation: ChapterCacheGeneration, plan: ChapterCheckpoint?) {
        withChapterCacheGeneration(key.book, generation) {
            val file = taskFile(key)
            if(plan == null) AtomicFile(file).delete()
            else atomicText(file, appJson.encodeToString(plan))
        } ?: throw kotlinx.coroutines.CancellationException("缓存已清理")
    }

    private fun clearChapterTasks(ref: BookRef?) {
        val prefix = ref?.let { hashName(it.key) + "-" }
        chapterTasks.listFiles().orEmpty().filter { prefix == null || it.name.startsWith(prefix) }.forEach {
            check(it.delete() || !it.exists()) { "未能清理离线任务，请重试" }
        }
    }

    /**
     * 在同一把锁内读取、变换并发布状态，防止并发操作基于旧快照覆盖彼此。
     * [transform] 应只计算新状态；编码和文件写入由单写入器异步处理。
     * 相同状态不触发写入，恢复保护期间直接忽略修改，界面可通过 [recoveryIssue] 提示用户。
     */
    fun update(transform: (LibraryState) -> LibraryState) = update(null, transform)

    /** 用户选中排序后立即请求保存书库快照。 */
    internal suspend fun updateAndFlush(transform: (LibraryState) -> LibraryState) {
        update(transform)
        withContext(Dispatchers.IO) { persistence.flush() }
    }

    internal suspend fun saveLocalSeries(
        ref: BookRef, creating: Boolean, edits: LocalSeriesEdits,
        cover: (() -> InputStream)?, restoreDefaultCover: Boolean,
    ) {
        fun save(coverFile: File?) = synchronized(this) {
            check(recoveryIssue.value == null) { "本地资料已保护，请先前往资料备份与恢复" }
            val edited = state.value.withEditedLocalSeries(ref, creating, edits)
            if(coverFile != null) bookCovers.installValidatedCover(ref, coverFile)
            else if(restoreDefaultCover) bookCovers.restoreDefault(ref)
            update { edited }
        }
        if(cover != null) bookCovers.withValidatedCover(cover, ::save)
        else withContext(Dispatchers.IO) { save(null) }
    }

    internal suspend fun saveComicCover(source: BookRef, target: BookRef, chapterId: String?, cover: () -> InputStream) {
        require(source.isLocal && (target == source || target.isLocalSeries && chapterId == null)) { "封面目标无效" }
        bookCovers.withValidatedCover(cover) { temporary ->
            synchronized(documentLock) {
                val document = documentIndex(source.id)
                require(chapterId == null || document.chapters.any { it.id == chapterId }) { "这话已不存在" }
                synchronized(this) {
                    check(recoveryIssue.value == null) { "本地资料已保护，请先前往资料备份与恢复" }
                    if (target != source) {
                        val books = state.value.books
                        require(books.any { it.book.ref == target } &&
                            books.any { it.book.ref == source && it.parentWenkuKey == target.key }) { "这话的总集已变更" }
                    }
                    bookCovers.installValidatedCover(target, temporary, chapterId)
                }
            }
        }
    }

    @Synchronized private fun update(readingKey: String?, transform: (LibraryState) -> LibraryState) {
        // 调用方包括界面回调和阅读器销毁流程；恢复保护期间保持状态只读，
        // 避免在这些回调中抛异常，由持续显示的恢复提示说明原因。
        if (mutableRecoveryIssue.value != null) return
        val before = mutable.value
        val raw = transform(before).withMigratedReadingHistory().withStableFolderIds(before).withMountedVolumeReadingStatuses(before)
        // 启动恢复等调用经常没有实际修改，不为这些调用初始化同步配置或投影整份书库。
        if(raw == before) return
        val domains = WebDavProjection.affectedLibraryDomains(before, raw)
        val next = if(domains.isEmpty()) raw.copy(syncReplica = before.syncReplica) else {
            val includeDevices = syncDevicePreferences()
            raw.copy(syncReplica = WebDavProjection.trackLibrary(before, raw, domains, includeDevices, readingKey))
        }
        if (next == mutable.value) return
        persistence.submit(Revision(++revision, next))
        mutable.value = next
    }

    /** 同步落地保留远端版本，不将它识别为新的用户编辑；变换仍须在最新本机状态上合并。 */
    @Synchronized internal fun updateFromWebDav(transform: (LibraryState) -> LibraryState) {
        check(mutableRecoveryIssue.value == null) { "请先恢复受保护的本地资料" }
        val next = transform(mutable.value).withStableFolderIds(mutable.value)
        if(next == mutable.value) return
        persistence.submit(Revision(++revision, next))
        mutable.value = next
    }

    private fun writeState(next: LibraryState, forcePayloadWrite: Boolean = false) {
        val text = stateCodec.encode(next, forcePayloadWrite)
        val output = stateFile.startWrite()
        try { output.write(text.toByteArray(Charsets.UTF_8)); stateFile.finishWrite(output) }
        catch (error: Exception) { stateFile.failWrite(output); throw error }
        stateCodec.committed(text)
        // 备用副本尽力写入，其失败不能把已成功提交的书库误报为失败。
        runCatching { atomicText(lastGoodFile, text); if (!preserveTextHistory) stateCodec.compact() }
    }

    /**
     * 恢复操作的提交边界：排空旧写入、保存损坏文件副本，再写盘并发布恢复后的状态。
     * NonCancellable 使提交阶段不会因离开页面而中断；调用前应完成耗时的解析和校验。
     * 磁盘锁先于状态锁获取，且递增 revision，使提交前排队的旧快照不能覆盖恢复结果。
     */
    internal suspend fun commitRestore(transform: (LibraryState) -> LibraryState) = withContext(Dispatchers.IO + NonCancellable) {
        persistence.flush()
        synchronized(diskLock) {
            synchronized(this@LocalStore) {
                val before = mutable.value
                val restored = transform(before).withMigratedReadingHistory().withStableFolderIds()
                    .withMigratedDownloadLinks().withMountedVolumeReadingStatuses()
                val domains = WebDavProjection.affectedLibraryDomains(before, restored)
                val includeDevices = syncDevicePreferences()
                val next = restored.copy(syncReplica = before.syncReplica.track(WebDavProjection.library(before, domains, includeDevices),
                    WebDavProjection.library(restored, domains, includeDevices), domains))
                if (mutableRecoveryIssue.value != null) {
                    val damaged = File(context.filesDir, "library.json")
                    if (damaged.exists()) damaged.copyTo(File(context.filesDir, "library-damaged-${java.util.UUID.randomUUID()}.json"))
                }
                // 显式恢复会修复正文载荷，即使解码结果与进程内缓存相同。
                writeState(next, forcePayloadWrite = true)
                revision += 1
                mutable.value = next
                mutableRecoveryIssue.value = null
            }
        }
    }

    suspend fun recoverLastGood() {
        require(recoveryIssue.value?.hasLastGood == true) { "没有可用的最后良好副本，请选择备份文件恢复" }
        commitRestore { it }
    }

    /** 需要可靠落盘的生命周期和后台任务边界应等待此方法完成。 */
    suspend fun flush() = withContext(Dispatchers.IO) {
        persistence.flush()
        synchronized(documentLock) { if(sourceIndexDelegate.isInitialized()) sourceIndex.flush() }
    }

    /** 目录只在批次首次查重时扫描；暂停、失败和完成均提交可重建索引及已完成书目。 */
    internal suspend fun <T> documentImportBatch(block: suspend () -> T): T {
        synchronized(documentLock) { if(importBatchDepth++ == 0) importCatalogReady = false }
        try { return block() }
        finally {
            withContext(NonCancellable + Dispatchers.IO) {
                synchronized(documentLock) { if(--importBatchDepth == 0) importCatalogReady = false }
                flush()
            }
        }
    }

    /** 备份恢复会直接安装文档文件，下次查重必须重新取得清单。 */
    internal fun invalidateDocumentCatalog() = synchronized(documentLock) { importCatalogReady = false }

    fun saveBook(book: BookCard, folder: String = "默认收藏") = update { it.withSavedBook(book, folder) }
    fun removeBook(ref: BookRef) = update { it.withoutBook(ref) }
    /** 仅书架主动移除入口遵循清理偏好，导入回滚和普通关系调整不触发它。 */
    suspend fun removeShelfBook(ref: BookRef): Boolean = withContext(Dispatchers.IO) {
        downloadedBookLock.withLock {
            documentImportLock.withLock {
                check(recoveryIssue.value == null) { "本地资料已保护，请先前往资料备份与恢复" }
                val deleteCopy = ref.isLocal && state.value.deleteLocalCopyOnShelfRemoval
                removeBook(ref)
                if(deleteCopy) {
                    flush()
                    removeDocument(ref.id)
                }
                deleteCopy
            }
        }
    }
    /** 批量书架操作只提交一次关系变更，返回因清理偏好而删除副本的书目。 */
    suspend fun removeShelfBooks(refs: Set<BookRef>): Set<BookRef> = withContext(Dispatchers.IO) {
        downloadedBookLock.withLock {
            documentImportLock.withLock {
                check(recoveryIssue.value == null) { "本地资料已保护，请先前往资料备份与恢复" }
                val selected = state.value.books.filter { it.book.ref in refs }.map { it.book.ref }.toSet()
                val copies = if(state.value.deleteLocalCopyOnShelfRemoval) selected.filter { it.isLocal }.toSet() else emptySet()
                update { it.withoutBooks(selected) }
                if(copies.isNotEmpty()) {
                    flush()
                    copies.forEach { removeDocument(it.id) }
                }
                copies
            }
        }
    }
    fun rememberSearch(query: String) { if (query.isNotBlank()) update { it.copy(recentSearches = (listOf(query) + it.recentSearches.filterNot { old -> old == query }).take(20)) } }
    fun savePosition(ref: BookRef, position: Position, bookTitle: String = "") =
        update(ref.key) { it.withReadingPosition(ref, position, bookTitle) }
    fun chapterFile(ref: BookRef, chapter: String) = File(cacheDir, hashName("${ref.key}/$chapter") + ".json")

    internal fun cachedIds(idsByFile: Map<String, String>): Set<String> = synchronized(chapterLock) {
        chapterIndex.matchingIds(idsByFile)
    }

    internal fun offlineBookDetail(ref: BookRef, account: String): WebDetail? = synchronized(chapterLock) {
        offlineDetails.read(ref, account)
    }

    internal fun retainBookDetail(ref: BookRef, account: String, displayed: WebDetail? = null) {
        synchronized(chapterLock) {
            offlineDetails.retain(ref, account, displayed)?.let { chapterIndex.written(it).forEach(::forgetChapter) }
        }
    }

    internal fun invalidateBookDetail(ref: BookRef, account: String): Unit = synchronized(chapterLock) {
        try {
            if(chapterCatalog.files(ref).isNotEmpty()) retainBookDetail(ref, account)
        } finally {
            metadataCache.remove(hashName("$account:novel/${ref.key}"))
        }
    }

    private fun readChapterFile(file: File): Chapter? = runCatching {
        appJson.decodeFromString<Chapter>(AtomicFile(file).openRead().bufferedReader(Charsets.UTF_8).use { it.readText() })
    }.getOrNull()

    internal fun cachedChapterList(ref: BookRef?): List<CachedChapterEntry> = synchronized(chapterLock) {
        if(ref != null) try {
            recoverChapterCacheCatalog(ref)
        } catch(_: java.io.IOException) {
            // 索引写入失败时，仍可根据已识别的归属读取现有正文。
        }
        val library = state.value
        val hints = if(ref == null) emptyList() else buildList {
            addAll(listOfNotNull(library.positions[ref.key]?.chapterId, library.readingHistory[ref.key]?.chapterId,
                library.books.firstOrNull { it.book.ref == ref }?.book?.cloudReading?.chapterId))
            library.notes.filter { it.key == ref.key }.forEach { add(it.chapterId) }
        }
        chapterCatalog.chapterList(ref, hints, ::readChapterFile)
    }

    internal fun readCachedChapterFile(ref: BookRef?, name: String): Chapter? = synchronized(chapterLock) {
        val file = chapterCatalog.ownedFile(ref, name) ?: return@synchronized null
        readChapterFile(file)?.also { chapterIndex.accessed(file) }
    }

    /** 目录按需识别可见章节，查看标记不刷新正文的最近阅读时间。 */
    internal fun cachedChapterHasIllustration(ref: BookRef, id: String): Boolean = synchronized(chapterLock) {
        val file = chapterFile(ref, id)
        chapterIllustrations[file.name] ?: (chapterMemory[file.name] ?: readChapterFile(file))
            ?.hasWebIllustration?.also { chapterIllustrations[file.name] = it } ?: false
    }

    /** 优先复用已解码章节；缺失或损坏的磁盘缓存按未命中处理，交由上层决定联网或提示。 */
    fun cachedChapter(ref: BookRef, chapter: String): Chapter? = synchronized(chapterLock) {
        val file = chapterFile(ref, chapter)
        chapterMemory[file.name]?.let { chapterIndex.accessed(file); return@synchronized it }
        readChapterFile(file)?.also {
            chapterMemory.put(file.name, it); chapterIndex.accessed(file)
            runCatching { chapterCatalog.register(ref, it.novelTitleZh?.takeIf(String::isNotBlank) ?: it.novelTitleJp.orEmpty(), listOf(chapter)) }
        }
    }

    fun cacheChapter(ref: BookRef, id: String, chapter: Chapter) = synchronized(chapterLock) {
        val file = chapterFile(ref, id)
        atomicText(file, appJson.encodeToString(chapter))
        legacyDirectoryIds?.addAll(listOfNotNull(chapter.prevId, chapter.nextId))
        chapterMemory.put(file.name, chapter)
        chapterIllustrations[file.name] = chapter.hasWebIllustration
        try {
            chapterCatalog.register(ref, chapter.novelTitleZh?.takeIf(String::isNotBlank) ?: chapter.novelTitleJp.orEmpty(), listOf(id))
        } finally {
            chapterIndex.written(file).forEach(::forgetChapter)
            mutableChapterCacheRevision.value += 1
        }
    }

    private fun forgetChapter(name: String) {
        chapterMemory.remove(name)
        chapterIllustrations.remove(name)
    }

    internal fun registerCachedChapters(ref: BookRef, detail: WebDetail, account: String): Unit = synchronized(chapterLock) {
        chapterCatalog.register(ref, detail.title, detail.toc.mapNotNull { it.chapterId })
        if(chapterCatalog.files(ref).isNotEmpty()) retainBookDetail(ref, account, detail)
    }

    /** 只在管理页打开时恢复旧索引；利用目录里的章节 ID 和已知书籍做哈希精确匹配。 */
    fun chapterCacheSummaries(): List<ChapterCacheSummary> = synchronized(chapterLock) {
        if(!legacyChapterCacheChecked) {
            recoverChapterCacheCatalog()
            legacyChapterCacheChecked = true
        }
        chapterCatalog.summaries()
    }

    fun chapterCacheSummary(ref: BookRef): ChapterCacheSummary = synchronized(chapterLock) {
        recoverChapterCacheCatalog(ref)
        chapterCatalog.summaries().firstOrNull { it.ref == ref } ?: ChapterCacheSummary(ref, ref.key, 0, 0)
    }

    private fun recoverChapterCacheCatalog(extraRef: BookRef? = null) {
        val unknown = chapterCatalog.files(null)
        if(unknown.isEmpty()) return
        val snapshot = state.value
        val known = if(extraRef == null) chapterCatalog.knownBooks() + snapshot.books.map { it.book.ref } +
            (snapshot.positions.keys + snapshot.readingHistory.keys + snapshot.notes.map { it.key }).map(BookRef::fromKey) else setOf(extraRef)
        if(known.isEmpty()) return
        val titles = snapshot.readingHistory.mapValues { it.value.bookTitle } + snapshot.books.associate { it.book.ref.key to it.book.title }
        val ids = (snapshot.positions.values.map { it.chapterId } + snapshot.readingHistory.values.map { it.chapterId }).toMutableSet()
        snapshot.notes.mapTo(ids) { it.chapterId }
        snapshot.books.mapNotNullTo(ids) { it.book.cloudReading?.chapterId }
        // 已有归属的正文也可能指向未识别的邻章。首次恢复时扫描一次，后续按哈希验证线索。
        val directoryIds = legacyDirectoryIds ?: mutableSetOf<String>().also { found ->
            chapterCatalog.collectLinkIds(found, ::readChapterFile)
            unknown.mapTo(examinedLegacyFiles) { it.name }
            metadataDir.listFiles().orEmpty().filter { it.isFile && it.extension == "json" }.forEach { file ->
                runCatching { appJson.decodeFromString<WebDetail>(file.readText(Charsets.UTF_8)) }
                    .getOrNull()?.toc?.mapNotNullTo(found) { it.chapterId }
            }
            legacyDirectoryIds = found
        }
        for(file in unknown) if(examinedLegacyFiles.add(file.name)) {
            readChapterFile(file)?.let { directoryIds.addAll(listOfNotNull(it.prevId, it.nextId)) }
        }
        ids += directoryIds
        chapterCatalog.recover(known.associateWith { titles[it.key].orEmpty() }, ids)
    }

    fun chapterGeneration(ref: BookRef): ChapterCacheGeneration = synchronized(chapterLock) {
        ChapterCacheGeneration(mutableCacheGeneration.value, mutableBookCacheGenerations.value[ref.key] ?: 0L)
    }

    fun <T> withChapterCacheGeneration(ref: BookRef, generation: ChapterCacheGeneration, block: () -> T): T? = synchronized(chapterLock) {
        if(generation == chapterGeneration(ref)) block() else null
    }

    /** null 只代表无法识别归属的旧缓存；本地小说和其他书籍不在删除范围内。 */
    fun clearChapterCache(ref: BookRef?) = synchronized(chapterLock) {
        require(ref == null || !ref.isLocal && !ref.isWenku)
        if(ref != null) {
            recoverChapterCacheCatalog(ref)
            mutableBookCacheGenerations.value = mutableBookCacheGenerations.value + (ref.key to ((mutableBookCacheGenerations.value[ref.key] ?: 0L) + 1))
            chapterRequests.invalidateBook(ref)
        } else {
            // 旧缓存没有归属时无法确定对应在途请求，保守地使旧章节请求失效。
            mutableCacheGeneration.value += 1
            chapterRequests.invalidateBefore(mutableCacheGeneration.value)
        }
        if(ref != null) clearChapterTasks(ref)
        val files = chapterCatalog.files(ref) + if(ref != null) offlineDetails.files(ref) else emptyList()
        try {
            for(file in files) {
                AtomicFile(file).delete()
                check(listOf(file, File(file.path + ".bak"), File(file.path + ".new")).none { it.exists() }) { "部分章节缓存未能清理，请重试" }
                forgetChapter(file.name)
                chapterIndex.removed(file)
            }
            clearChapterFreshness(this, files.map { it.name }.toSet())
            chapterCatalog.prune()
        } finally { mutableChapterCacheRevision.value += 1 }
    }

    /**
     * 将导入文档拆为图片文件、章节正文和轻量目录，并更新源文件哈希索引。
     * 保存文档本身不等于加入书架；调用方还需提交对应书目状态。
     * [checkCancelled] 让大文档写入能在分段处理时响应取消。
     */
    fun saveDocument(document: LocalDocument, checkCancelled: () -> Unit = {}) = synchronized(documentLock) {
        check(recoveryIssue.value == null) { "本地资料已保护，请先前往资料备份与恢复" }
        val id = safeId(document.id)
        document.images.forEach { (hash, data) -> documentImage(document.id, hash).apply { parentFile?.mkdirs() }.writeBytes(java.util.Base64.getDecoder().decode(data)) }
        val stored = document.copy(images = emptyMap())
        val index = documentStorage.save(stored, checkCancelled)
        documentMemory.put(id, index)
        localChapterMemory.clear()
        sourceIndex.record(id, stored.sourceHash)
        if(importBatchDepth == 0) sourceIndex.flush()
    }
    fun findDocumentByHash(hash: String, checkCancelled: () -> Unit = {}): BookRef? = synchronized(documentLock) {
        if(hash.isBlank()) return@synchronized null
        checkCancelled()
        if(importBatchDepth == 0 || !importCatalogReady) {
            sourceIndex.reconcile(documentStorage.ids(), checkCancelled)
            importCatalogReady = importBatchDepth > 0
        }
        val found = sourceIndex.find(hash, { checkCancelled(); documentStorage.exists(it) }) {
            state.value.books.asSequence().map { it.book.ref }.filter { it.isLocal }.map { it.id }
        }
        if(importBatchDepth == 0) sourceIndex.flush()
        found?.let { BookRef("local", it) }
    }
    fun documentImage(id: String, hash: String): File { require(hash.matches(documentImageHash)); return File(documentsDir, "${safeId(id)}-images/$hash") }
    fun documentSource(id: String, format: String): File {
        require(format in localDocumentFormats)
        val key = safeId(id)
        val source = File(documentsDir, "$key.$format")
        val revisions = File(documentsDir, "$key-series")
        if (format != "cbz" || !revisions.isDirectory) return source
        return synchronized(documentLock) {
            if (!documentStorage.exists(key)) return@synchronized source
            val digest = documentIndex(key).sourceHash
            if (!digest.matches(Regex("[a-f0-9]{64}"))) return@synchronized source
            val staged = File(revisions, digest)
            if (!staged.isFile) return@synchronized source
            try {
                java.nio.file.Files.move(staged.toPath(), source.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                revisions.delete()
                source
            } catch (_: java.io.IOException) { staged }
        }
    }

    /** 目录是提交点；进程中断后，读者按目录哈希找到相应版本的原件。 */
    internal fun publishComicSeries(document: LocalDocument, packed: File) = synchronized(documentLock) {
        require(document.comicSeries && document.format == "cbz" && document.sourceHash.matches(Regex("[a-f0-9]{64}")))
        val revisions = File(documentsDir, "${safeId(document.id)}-series").apply { mkdirs() }
        val staged = File(revisions, document.sourceHash)
        java.nio.file.Files.move(packed.toPath(), staged.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        saveDocument(document)
        val active = documentSource(document.id, "cbz")
        revisions.listFiles().orEmpty().filter { it != active }.forEach { it.delete() }
        revisions.delete()
        Unit
    }
    /** 轻量章节目录，用于阅读导航、搜索规划和导出元数据。 */
    fun documentIndex(id: String): LocalDocument = synchronized(documentLock) {
        val key = safeId(id)
        val index = loadDocumentIndex(key)
        if (index.format != "epub" || recoveryIssue.value != null) return index
        val updated = try { documentStorage.recoverEpubTitles(index, documentSource(key, "epub")) }
        catch (_: Exception) { return index }
        if (updated !== index) {
            documentMemory.put(key, updated)
            localChapterMemory.clear()
        }
        updated
    }

    private fun loadDocumentIndex(id: String): LocalDocument =
        documentMemory[id] ?: documentStorage.index(id).also { documentMemory.put(id, it) }

    internal fun recordComicIndex(index: LocalDocument, tokens: Map<String, List<String>>, pages: Collection<ArchivePage>) {
        synchronized(documentLock) {
            if (recoveryIssue.value != null || index.chapterFiles.isEmpty() || documentMemory[index.id] !== index) return
            try { documentMemory.put(index.id, documentStorage.recordComicIndex(index, tokens, pages)) }
            catch (_: java.io.IOException) { /* 索引可重建，磁盘空间不足时仍可继续阅读。 */ }
        }
    }

    internal suspend fun documentTocIndex(id: String): LocalDocument = withContext(Dispatchers.IO) {
        val workContext = coroutineContext
        synchronized(documentLock) {
            val index = documentIndex(id)
            if (index.format != "epub") return@synchronized index
            val updated = documentStorage.recoverTocIndex(index, persist = recoveryIssue.value == null,
                source = documentSource(index.id, "epub")) { workContext.ensureActive() }
            if (updated !== index) documentMemory.put(index.id, updated)
            updated
        }
    }

    internal suspend fun restoreLocalShelfMetadata(books: List<BookCard>) = withContext(Dispatchers.IO) {
        if(books.isEmpty() || recoveryIssue.value != null) return@withContext
        val workContext = coroutineContext
        val metadata = buildMap {
            for(book in books) {
                workContext.ensureActive()
                val recovered = try { localShelfMetadata(book) { workContext.ensureActive() } }
                catch(e: CancellationException) { throw e }
                catch(_: Exception) { null }
                if(recovered != null && recovered != book) put(book.ref, recovered)
            }
        }
        if(metadata.isEmpty()) return@withContext
        workContext.ensureActive()
        update { state -> state.copy(books = state.books.map { saved ->
            val book = saved.book
            val recovered = metadata[book.ref] ?: return@map saved
            saved.copy(book = book.copy(
                authors = book.authors.takeIf { it.any(String::isNotBlank) } ?: recovered.authors,
                localChapterCount = book.localChapterCount ?: recovered.localChapterCount,
                subtitle = if(book.localChapterCount == null && recovered.localChapterCount != null) recovered.subtitle else book.subtitle,
            ))
        }) }
    }

    private fun localShelfMetadata(book: BookCard, checkCancelled: () -> Unit): BookCard? = synchronized(documentLock) {
        val key = safeId(book.ref.id)
        val source = documentSource(key, "epub")
        if(book.subtitle.substringBefore(" · ") != "EPUB" && !source.isFile) return@synchronized null
        val index = if(book.localChapterCount == null) documentIndex(key) else loadDocumentIndex(key)
        if(index.format != "epub" || recoveryIssue.value != null) return@synchronized null
        val authors = if(book.authors.any(String::isNotBlank)) book.authors
            else index.authors ?: if(source.isFile) {
                try {
                    val updated = documentStorage.recoverEpubAuthors(index, source, checkCancelled)
                    documentMemory.put(key, updated)
                    updated.authors.orEmpty()
                } catch(e: CancellationException) { throw e }
                catch(_: Exception) { emptyList() }
            } else emptyList()
        val count = book.localChapterCount ?: documentDisplayChapterCount(index, checkCancelled)
        book.copy(authors = authors, localChapterCount = count, subtitle = localDocumentSubtitle(index.format, count))
    }

    internal fun documentDisplayChapterCount(index: LocalDocument, checkCancelled: () -> Unit): Int? = synchronized(documentLock) {
        try { documentStorage.displayChapterCount(index, checkCancelled) }
        catch(e: CancellationException) { throw e }
        catch(_: Exception) { null }
    }

    fun documentChapter(id: String, chapterId: String): LocalChapter = synchronized(documentLock) {
        val index = documentIndex(id)
        val key = "${index.id}/${index.chapterFiles[chapterId] ?: chapterId}"
        localChapterMemory[key] ?: recoverDocumentChapter(index, documentStorage.chapter(index, chapterId)).also {
            val current = loadDocumentIndex(index.id)
            localChapterMemory.put("${current.id}/${current.chapterFiles[chapterId] ?: chapterId}", it)
        }
    }

    internal fun recordDocumentDownloadMode(id: String, mode: String) = synchronized(documentLock) {
        if (recoveryIssue.value != null) return@synchronized
        val index = documentIndex(id)
        if (index.downloadMode == mode) return@synchronized
        documentMemory.put(id, documentStorage.recordDownloadMode(index, mode))
        localChapterMemory.clear()
    }

    /** 只在第一次读旧 EPUB 的当前章时解析原件；损坏或丢失原件不影响缓存正文阅读。 */
    private fun recoverDocumentChapter(document: LocalDocument, chapter: LocalChapter): LocalChapter {
        if (document.format != "epub" || document.chapterFiles.isEmpty() || recoveryIssue.value != null) return chapter
        val source = documentSource(document.id, "epub")
        if (!source.isFile) return chapter
        var index = document
        try {
            if (index.downloadMode == null && checkedDocumentModes.add(index.id) && index.sourceHash.isNotBlank()) {
                // 旧导入没有保存下载模式。只有完整文件哈希匹配，才沿用下载记录的参数。
                val match = state.value.downloads.firstOrNull { entry ->
                    val file = File(downloadsDir, entry.fileName)
                    entry.contentMode() != null && entry.fileName == file.name && file.isFile && file.length() == source.length() &&
                        runCatching { file.inputStream().use { DocumentTools.digest(it) } }.getOrNull() == index.sourceHash
                }
                match?.contentMode()?.let { mode ->
                    index = documentStorage.recordDownloadMode(index, mode)
                    documentMemory.put(index.id, index)
                }
            }
            if (chapter.epubContentVersion >= EPUB_CONTENT_VERSION && chapter.downloadMode == index.downloadMode) return chapter
            val restored = recoverEpubChapter(source, chapter, index.downloadMode)
            val updated = documentStorage.replaceChapter(index, restored)
            documentMemory.put(index.id, updated)
            update { it.withRecoveredEpubChapter(index.id, chapter, restored) }
            return restored
        } catch (_: Exception) {
            return chapter
        }
    }
    /** 可移植的完整文档；仅显式备份或导出时才应分配整本文档内存。 */
    fun document(id: String, checkCancelled: () -> Unit = {}): LocalDocument =
        documentStorage.full(documentIndex(id), checkCancelled)

    /** 名称写入轻量目录并同步书架；不重建正文，也不改变分卷关系和阅读记录。 */
    fun renameDocument(id: String, name: String) = synchronized(documentLock) {
        check(recoveryIssue.value == null) { "本地资料已保护，请先前往资料备份与恢复" }
        val key = safeId(id)
        val renamed = documentStorage.rename(documentIndex(key), name)
        documentMemory.put(key, renamed)
        val ref = BookRef("local", key)
        update { state -> state.copy(
            books = state.books.map { if(it.book.ref == ref) it.copy(book = it.book.copy(title = renamed.name)) else it },
            notes = state.notes.map { if(it.key == ref.key) it.copy(bookTitle = renamed.name) else it }
        ) }
    }

    fun removeDocument(id: String) = synchronized(documentLock) {
        check(recoveryIssue.value == null) { "本地资料已保护，请先前往资料备份与恢复" }
        val key = safeId(id)
        bookCovers.removeDocumentCovers(BookRef("local", key))
        documentMemory.remove(key)
        localChapterMemory.clear()
        sourceIndex.remove(key)
        documentStorage.remove(key)
        val series = File(documentsDir, "$key-series")
        series.listFiles().orEmpty().forEach { it.delete() }
        series.delete()
        if(importBatchDepth == 0) sourceIndex.flush()
        File(documentsDir, "$key-images").listFiles()?.forEach { it.delete() }
        File(documentsDir, "$key-images").delete()
        localDocumentFormats.forEach { documentSource(key, it).delete() }
        update { it.withDeletedBookRecords(setOf(BookRef("local", key)), eraseReadingData = false) }
    }

    fun cacheSize(): Long = synchronized(chapterLock) {
        chapterIndex.size() + metadataCache.size()
    }

    /** 清除可重新获取的网络缓存，并取消旧代次请求；已导入的本地文档独立保存。 */
    fun clearCache() = synchronized(chapterLock) {
        legacyDirectoryIds = null
        examinedLegacyFiles.clear()
        legacyChapterCacheChecked = false
        mutableCacheGeneration.value += 1
        chapterRequests.invalidateBefore(mutableCacheGeneration.value)
        clearChapterTasks(null)
        chapterMemory.clear()
        chapterIllustrations.clear()
        cacheDir.listFiles()?.toList().orEmpty()
            .filter { it.isFile }.forEach { it.delete() }
        metadataCache.clear()
        chapterIndex.reset()
        chapterCatalog.clear()
        mutableChapterCacheRevision.value += 1
        clearChapterFreshness(this)
    }

    /** 在清理缓存所用的同一把锁内检查代次并写入，避免清理前的慢响应重新填回缓存。 */
    fun <T> withCacheGeneration(generation: Long, block: () -> T): T? = synchronized(chapterLock) {
        if (generation == mutableCacheGeneration.value) block() else null
    }

    private fun safeId(id: String): String { require(id.matches(documentIdPattern)); return id }
    private fun atomicText(file: File, text: String) {
        val atomic = AtomicFile(file); val stream = atomic.startWrite()
        try { stream.write(text.toByteArray(Charsets.UTF_8)); atomic.finishWrite(stream) } catch (e: Exception) { atomic.failWrite(stream); throw e }
    }
}

private val documentImageHash = Regex("[a-f0-9]{64}")
private val documentIdPattern = Regex("[a-zA-Z0-9-]+")
private fun textWeight(text: String?): Long = if (text == null) 0 else 40L + text.length * 2L
private fun paragraphsWeight(paragraphs: List<String>?): Long = paragraphs?.sumOf { 8 + textWeight(it) } ?: 0
private fun localContentWeight(content: LocalReadingContent?): Long = if (content == null) 0 else
    64L + content.inline.values.sumOf { marks -> 32L + marks.sumOf { 48L + textWeight(it.value) } } +
    content.notes.entries.sumOf { 48L + textWeight(it.key) + textWeight(it.value) } +
    content.links.entries.sumOf { 72L + textWeight(it.key) + textWeight(it.value.chapterId) + textWeight(it.value.fragment) } +
    content.anchors.keys.sumOf { 48L + textWeight(it) } +
    content.imageDescriptions.values.sumOf { 48L + textWeight(it) } +
    content.secondary.size * 24L + content.groups.sumOf { group ->
        96L + group.original.size * 24L + group.translations.sumOf { 32L + it.size * 24L }
    }
private fun chapterWeight(chapter: Chapter): Long = 128 + textWeight(chapter.titleJp) + textWeight(chapter.titleZh) +
    textWeight(chapter.novelTitleJp) + textWeight(chapter.novelTitleZh) +
    paragraphsWeight(chapter.paragraphs) + paragraphsWeight(chapter.youdaoParagraphs) +
    paragraphsWeight(chapter.gptParagraphs) + paragraphsWeight(chapter.sakuraParagraphs) + localContentWeight(chapter.localContent)
private fun documentWeight(document: LocalDocument): Long = 128 + textWeight(document.name) +
    document.chapters.sumOf { 64 + textWeight(it.id) + textWeight(it.title) + paragraphsWeight(it.paragraphs) +
        paragraphsWeight(it.comicPageTokens.orEmpty()) + localContentWeight(it.readingContent) + 24L * it.illustrationParagraphs.orEmpty().size } +
    document.epubImagePages.sumOf { 64 + textWeight(it.path) } + document.archivePages.sumOf { 64 + textWeight(it.path) } +
    document.chapterFiles.entries.sumOf { 64 + textWeight(it.key) + textWeight(it.value) } +
    document.epubNavigationIds.sumOf { textWeight(it) } +
    document.epubContinuations.entries.sumOf { 64 + textWeight(it.key) + textWeight(it.value) } +
    document.epubNavigation.sumOf { 64 + textWeight(it.title) + textWeight(it.target?.chapterId) + textWeight(it.target?.fragment) }
