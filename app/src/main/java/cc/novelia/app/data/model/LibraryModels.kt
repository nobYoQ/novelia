package cc.novelia.app.data.model

import cc.novelia.app.data.sync.CloudSyncStatus
import cc.novelia.app.data.catalog.SavedSearchPreset
import cc.novelia.app.data.library.GlossaryDraft
import cc.novelia.app.data.library.LocalGlossary
import cc.novelia.app.data.community.ForumHistoryEntry
import cc.novelia.app.data.updates.BookUpdateInfo
import cc.novelia.app.data.updates.BookUpdateSnapshot
import cc.novelia.app.data.webdav.SyncReplica
import java.util.UUID
import kotlinx.serialization.Serializable

/**
 * 本机精确阅读位置。文本的 index 是含章标题的列表下标（正文从 1 开始），offset 为滚动像素偏移；
 * 漫画的 index 从第 1 页开始，条漫的 offset 为该页原图坐标中的纵向偏移。
 * textOffset 是整段显示文本中的 UTF-16 偏移，用于静态分页及模式切换后的定位。
 * chapterIndex 从 0 开始，章节/段落总数可为空，不能为显示进度额外阻塞正文加载。
 * chapterCompleted 独立记录本章已到末屏，不能用修改屏顶锚点的方式表示读完。
 */
@Serializable data class Position(val chapterId: String, val index: Int = 0, val offset: Int = 0, val title: String = "", val updatedAt: Long = System.currentTimeMillis(), val textOffset: Int = 0,
    val chapterIndex: Int? = null, val chapterCount: Int? = null, val paragraphCount: Int? = null,
    val chapterCompleted: Boolean = false,
    // 跨设备使用原始段落编号；字符偏移仅在相同语言/译源投影下可复用。
    val sourceParagraph: Int? = null, val anchorSource: String? = null,
    val anchorTextHash: String? = null,
    /** 漫画拆页的物理侧：左 0、右 1、整页 -1。null 为仍复用 offset 的旧记录。 */
    val comicHalf: Int? = null)

/**
 * 本地书架条目，不代表当前账号的云端收藏关系。parentWenkuKey 保留旧字段名，指向文库或本地总集，
 * volumeOrder 保存父书目的显式分卷顺序，缺失或失效引用由分卷整理逻辑处理。
 */
@Serializable data class SavedBook(val book: BookCard, val folder: String = "默认收藏", val pinned: Boolean = false, val status: String = "在读", val addedAt: Long = System.currentTimeMillis(), val hasUpdates: Boolean = false,
    val parentWenkuKey: String? = null, val volumesExpanded: Boolean = false, val volumeOrder: List<String> = emptyList(),
    val folderId: String? = null,
    val sourceVolumeId: String? = null, val siteVolumeOrderDescending: Boolean = false,
    // 缺失代表旧版本来源不明，按手动保护；新书由 newSavedBook 显式开启自动管理。
    val readingStatusControl: ReadingStatusControl? = null,
    val seriesDescription: String = "",
    val comicPreferences: ComicPreferences = ComicPreferences(), val epubMediumOverride: BookMedium? = null)

/** revision 标识一次用户管理意图；自动阅读只能在同一意图下推进。 */
@Serializable data class ReadingStatusControl(
    val automatic: Boolean, val revision: String, val supersedes: Set<String> = emptySet(),
    val knownChapterCount: Int = 0, val completedChapterCount: Int? = null) {
    val valid: Boolean get() = revision.matches(Regex("[A-Za-z0-9._-]{1,128}")) && supersedes.size <= 10_000 &&
        supersedes.all { it.matches(Regex("[A-Za-z0-9._-]{1,128}")) } && revision !in supersedes &&
        knownChapterCount in 0..10_000_000 && (completedChapterCount == null || completedChapterCount in 1..knownChapterCount)
}

/** key 为 BookRef.key；text 可为空，此时仍是一条保留章节和段落位置的书签。 */
@Serializable data class Note(val id: String, val key: String, val chapterId: String, val paragraph: Int, val quote: String, val text: String, val createdAt: Long = System.currentTimeMillis(), val bookTitle: String = "", val chapterTitle: String = "", val bookmarked: Boolean = true,
    val selection: NoteSelection? = null, val markColor: NoteColor = NoteColor.Amber,
    val segments: List<NoteSegment> = emptyList(), val comicPage: Boolean = false) {
    val marked get() = selection != null || segments.isNotEmpty()
    /** 仅同步笔记时整段记录可能没有书签。清空批注后仍保留原位置或划线。 */
    fun withEditedText(value: String): Note {
        val edited = value.trim()
        return copy(text = edited, bookmarked = bookmarked || (edited.isEmpty() && !marked))
    }
    val firstSelection get() = selection ?: segments.firstOrNull()?.selection
    val paragraphLabel get() = when {
        comicPage -> "第 ${paragraph + 1} 页"
        segments.isEmpty() -> "第 ${paragraph + 1} 段"
        else -> "第 ${paragraph + 1}–${segments.last().paragraph + 1} 段"
    }

    fun validAnchor(): Boolean {
        if (segments.isEmpty()) return selection?.let { it.valid && it.end - it.start == quote.length } != false
        if (selection != null || segments.size < 2 || paragraph != segments.first().paragraph || quote.length > 100_000) return false
        var previous = -1
        var offset = 0
        val first = segments.first()
        for (segment in segments) {
            if (!segment.valid || segment.paragraph <= previous || segment.source != first.source || segment.occurrence != first.occurrence) return false
            if (previous >= 0) {
                if (!quote.startsWith("\n\n", offset)) return false
                offset += 2
            }
            if (!quote.startsWith(segment.quote, offset)) return false
            offset += segment.quote.length
            previous = segment.paragraph
        }
        return offset == quote.length
    }
}

@Serializable data class NoteSegment(val paragraph: Int, val source: String, val occurrence: Int = 0,
    val start: Int, val end: Int, val quote: String) {
    val selection get() = NoteSelection(source, occurrence, start, end)
    val valid get() = paragraph in 0..10_000_000 && selection.valid && end - start == quote.length
}

@Serializable enum class NoteColor(val label: String) {
    Amber("琥珀"), Green("绿色"), Blue("蓝色"), Rose("玫红")
}

/** 字符范围相对于某一份正文，不包含缩进、译源标签；同源译文以 occurrence 区分。 */
@Serializable data class NoteSelection(val source: String, val occurrence: Int = 0, val start: Int, val end: Int) {
    val valid get() = source.isNotBlank() && source.length <= 80 && occurrence in 0..1000 && start >= 0 && end > start && end <= 10_000_000
}

/** 阅读历史是独立的书目摘要；删除历史不会影响续读位置。 */
@Serializable data class ReadingHistoryEntry(val bookKey: String, val bookTitle: String, val chapterId: String,
    val chapterTitle: String, val lastReadAt: Long)

const val DEFAULT_FOLDER = "默认收藏"
const val DEFAULT_FOLDER_ID = "folder-default"

/** 旧设备按名称生成相同 ID，首次同步前无需额外的云端匹配步骤。 */
fun legacyFolderId(name: String): String = if(name == DEFAULT_FOLDER) DEFAULT_FOLDER_ID
    else UUID.nameUUIDFromBytes("novelia:folder:$name".toByteArray(Charsets.UTF_8)).toString()

/**
 * 本机书库和偏好的不可变快照，由 LocalStore 统一发布与保存。
 * positions/bookSettings 等书目映射使用 BookRef.key；syncStatus 以账号名隔离，
 * pending 中的每项也保留所属账号。新增持久字段应提供兼容旧 JSON 的默认值。
 * 会话令牌由 Session 单独管理，章节及文档正文通过专用存储读取。
 */
@Serializable data class LibraryState(
    val books: List<SavedBook> = emptyList(), val folders: List<String> = listOf("默认收藏"),
    val folderIds: Map<String, String> = mapOf(DEFAULT_FOLDER to DEFAULT_FOLDER_ID),
    val localFavoriteFolderOrder: FavoriteFolderOrder = FavoriteFolderOrder(),
    val cloudFavoriteFolderOrders: Map<String, CloudFavoriteFolderOrders> = emptyMap(),
    val positions: Map<String, Position> = emptyMap(), val notes: List<Note> = emptyList(),
    val readingHistory: Map<String, ReadingHistoryEntry> = emptyMap(), val historyMigrated: Boolean = false,
    val downloads: List<DownloadEntry> = emptyList(), val blockedBooks: Set<String> = emptySet(), val blockedTags: Set<String> = emptySet(),
    val downloadLinks: List<DownloadedBookLink> = emptyList(),
    val blockedAuthors: Set<String> = emptySet(),
    val recentSearches: List<String> = emptyList(), val savedSearches: List<String> = emptyList(),
    val savedSearchPresets: List<SavedSearchPreset> = emptyList(),
    val savedShelfFilters: List<SavedShelfFilter> = emptyList(),
    val localFiltersInitialized: Boolean = false,
    val cloudFiltersInitialized: Set<String> = emptySet(),
    val drafts: Map<String, String> = emptyMap(), val reader: ReaderSettings = ReaderSettings(), val bookSettings: Map<String, ReaderSettings> = emptyMap(),
    val theme: String = "system", val reducedMotion: Boolean = false, val historyPaused: Boolean = false, val autoCollapseCloudFilters: Boolean = true,
    // A 屏黑是本机显示偏好，普通设置备份保留，WebDAV 不同步。
    val amoledBlack: Boolean = false,
    // 直角彩蛋是本机偏好，普通设置备份保留，WebDAV 不同步。
    val squareCorners: Boolean = false,
    // 应用内贴纸集是本机显示偏好，普通设置备份保留，WebDAV 不同步。
    val stickerPackId: String = DEFAULT_STICKER_PACK_ID,
    // 文库发现页布局是本机显示偏好，普通设置备份保留，WebDAV 不同步。
    val discoverWenkuGrid: Boolean = true,
    // 保存搜索的页码是本机操作偏好，默认关闭；普通设置备份保留，WebDAV 不同步。
    val rememberSavedSearchPage: Boolean = false,
    // 三个书架分区分别记住布局，兼容旧书库时保留列表；不参与 WebDAV 同步。
    val shelfGrid: Boolean = false, val localFilesGrid: Boolean = false, val cloudShelfGrid: Boolean = false,
    val shelfGridDensity: ShelfGridDensity = ShelfGridDensity.Auto,
    val shelfGridStyle: ShelfGridStyle = ShelfGridStyle.Classic,
    val shelfSort: Int = 0, val shelfBookOrder: List<String> = emptyList(),
    val cloudShelfSorts: Map<String, String> = emptyMap(),
    // 列表点击续读是本机操作偏好，默认关闭；普通设置备份保留，WebDAV 不同步。
    val shelfTapToRead: Boolean = false,
    // 书架打开位置仅保存在本机，云端收藏夹按账号隔离；不参与 WebDAV 同步。
    val rememberLastShelfFolder: Boolean = true, val lastShelfLocation: ShelfLocation = ShelfLocation(),
    // 本机开关，普通设置备份保留；切换版本阻止关闭前的迟到阅读事件生效。
    val autoReadingStatus: Boolean = true, val autoReadingStatusRevision: String = "",
    val edgeToolbar: EdgeToolbarSettings = EdgeToolbarSettings(),
    val autoSaveCloudFavoritesLocally: Boolean = true,
    val autoSaveLocalFavoritesToCloud: Boolean = false,
    // 文件清理仅为本机偏好，默认关闭，普通设置备份会保留这两个选项。
    val deleteDownloadAfterImport: Boolean = false, val deleteLocalCopyOnShelfRemoval: Boolean = false,
    val pending: List<PendingAction> = emptyList(), val updateNotifications: Boolean = false,
    // 本机启动检查偏好，普通设置备份保留，WebDAV 不同步。
    val autoCheckAppUpdates: Boolean = true,
    val blockedUsers: Set<String> = emptySet(), val hideNovelComments: Boolean = false, val wifiOnly: Boolean = false,
    val hideUnavailableComments: Boolean = false,
    val hideLocalFavorites: Boolean = false, val hideCloudFavorites: Boolean = false,
    val personalGlossaries: Map<String, Map<String, String>> = emptyMap(),
    val glossaryDrafts: Map<String, Map<String, GlossaryDraft>> = emptyMap(),
    val localGlossaries: Map<String, LocalGlossary> = emptyMap(),
    val readerReferences: Map<String, List<ReaderReference>> = emptyMap(),
    val autoSync: Boolean = true, val syncStatus: Map<String, CloudSyncStatus> = emptyMap(),
    val updateSnapshots: Map<String, BookUpdateSnapshot> = emptyMap(),
    val bookUpdates: Map<String, BookUpdateInfo> = emptyMap(),
    val clipboardLinkHints: Boolean = true,
    val keywordLimit: Int? = null,
    // 本机只提示一次，不随单书设置或翻页模式切换重复展示。
    val readerTapTutorialSeen: Boolean = false,
    val syncReplica: SyncReplica = SyncReplica(),
    val forumRulesReminderDismissed: Boolean = false,
    // 论坛浏览偏好保存在本机和普通设置备份中，不参与 WebDAV 同步。
    val forumDefaultCategory: String? = null, val forumSkipPinned: Boolean = false,
    val forumDefaultSort: String = "active", val forumDefaultTagIds: Map<String, Long> = emptyMap(),
    // 系统 TTS 引擎取决于本机安装情况；普通设置备份保留，WebDAV 不同步。
    val ttsEnginePackage: String? = null,
    val readingStatistics: ReadingStatistics = ReadingStatistics(),
    val themePresets: ThemePresets = ThemePresets(),
    val readerThemePresets: Map<String, ReaderThemePalette> = emptyMap(),
    // 单本 EPUB 的目录范围与默认阅读偏好独立保存。
    val epubTocIncludeUnlisted: Map<String, Boolean> = emptyMap(),
    val epubTocByReadingOrder: Map<String, Boolean> = emptyMap(),
    // 三个书架分区共用本机的工具栏展开状态。
    val shelfControlsExpanded: Boolean = true,
    val squareCornerTargets: Set<SquareCornerTarget> = SquareCornerTarget.defaults,
    val interfaceFonts: LanguageFonts = LanguageFonts(),
    val downloadConcurrency: Int = DEFAULT_DOWNLOAD_CONCURRENCY,
    val forumHistory: List<ForumHistoryEntry> = emptyList(),
    val lastNoteColor: NoteColor = NoteColor.Amber,
    val comicReadingMode: ComicReadingMode = ComicReadingMode.RightToLeft,
    val comicShelfGrid: Boolean = true,
)

/** 收藏夹名称仅用于显示；改名时 ID 及所有本地分卷仍保持原关系。 */
fun LibraryState.withStableFolderIds(previous: LibraryState? = null): LibraryState {
    // previous 必须是已经整理过的不可变快照；仅阅读进度变化时无需扫描书架。
    if(previous != null && books === previous.books && folders === previous.folders && folderIds === previous.folderIds) return this
    val names = (listOf(DEFAULT_FOLDER) + folders + books.map { it.folder }).distinct()
    val ids = names.associateWith { if(it == DEFAULT_FOLDER) DEFAULT_FOLDER_ID else folderIds[it] ?: legacyFolderId(it) }
    var changed: MutableList<SavedBook>? = null
    books.forEachIndexed { index, saved ->
        val id = ids.getValue(saved.folder)
        if(saved.folderId != id) {
            val target = changed ?: books.toMutableList().also { changed = it }
            target[index] = saved.copy(folderId = id)
        }
    }
    if(changed == null && names == folders && ids == folderIds) return this
    return copy(folders = if(names == folders) folders else names,
        folderIds = if(ids == folderIds) folderIds else ids, books = changed ?: books)
}

fun LibraryState.createShelfFolder(name: String): LibraryState {
    require(name.isNotBlank() && name == name.trim() && name != "全部" && name.none(Char::isISOControl)) { "收藏夹名称无效" }
    require(name !in folders) { "收藏夹名称已存在" }
    return withStableFolderIds().let { it.copy(folders = it.folders + name, folderIds = it.folderIds + (name to UUID.randomUUID().toString())) }
}

fun LibraryState.renameShelfFolder(old: String, name: String): LibraryState {
    require(old in folders && old != DEFAULT_FOLDER) { "不能修改默认收藏夹" }
    require(name.isNotBlank() && name == name.trim() && name != "全部" && name.none(Char::isISOControl)) { "收藏夹名称无效" }
    if(old == name) return this
    require(name !in folders) { "收藏夹名称已存在" }
    val state = withStableFolderIds()
    return state.copy(folders = state.folders.map { if(it == old) name else it },
        folderIds = (state.folderIds - old) + (name to state.folderIds.getValue(old)),
        books = state.books.map { if(it.folder == old) it.copy(folder = name) else it })
}

fun LibraryState.deleteShelfFolder(name: String): LibraryState {
    require(name in folders && name != DEFAULT_FOLDER) { "不能删除默认收藏夹" }
    val state = withStableFolderIds()
    return state.copy(folders = state.folders - name, folderIds = state.folderIds - name,
        localFavoriteFolderOrder = state.localFavoriteFolderOrder.copy(manualIds = state.localFavoriteFolderOrder.manualIds - state.folderIds.getValue(name)),
        books = state.books.map { if(it.folder == name) it.copy(folder = DEFAULT_FOLDER, folderId = DEFAULT_FOLDER_ID) else it })
}
