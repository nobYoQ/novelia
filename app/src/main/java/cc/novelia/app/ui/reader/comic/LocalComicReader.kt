package cc.novelia.app.ui.reader.comic

import android.graphics.BitmapFactory
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.library.mountedVolumes
import cc.novelia.app.data.model.*
import cc.novelia.app.files.comic.ComicPageCache

import cc.novelia.app.data.storage.LocalStore
import cc.novelia.app.reader.ComicPage
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.reader.readerInteractionModifier
import cc.novelia.app.ui.reader.READER_EPUB_FRAGMENT
import cc.novelia.app.ui.reader.rememberReaderReadingTime
import cc.novelia.app.ui.theme.activityOrNull
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class ComicSection(val id: String, val title: String, val first: Int, val count: Int,
    val anchors: Map<String, Int> = emptyMap()) {
    fun fragmentPage(fragment: String): Int = first + (anchors[fragment] ?: 0).coerceIn(0, count - 1)
}
internal data class LocalComicVolume(val title: String, val pages: List<ComicPage>, val sections: List<ComicSection>,
    val archiveSeries: Boolean = false,
    val directory: List<ComicSection> = sections,
    val revision: String = "",
) {
    val hasChapterCovers get() = archiveSeries || sections.size > 1
}

internal fun List<ComicSection>.sectionIndexAt(page: Int): Int {
    val hit = binarySearchBy(page) { it.first }
    return if (hit >= 0) hit else -hit - 2
}

internal fun ComicSection.startPosition(saved: Position?, fragment: String?, mode: ComicReadingMode, splitWide: Boolean): ComicPosition {
    if (fragment != null) return ComicPosition(fragmentPage(fragment), 0, -1, false)
    if (saved == null || saved.chapterId != id) return ComicPosition(first, 0, -1, false)
    val page = first + (saved.index - 1).coerceIn(0, count - 1)
    val legacySplit = saved.comicHalf == null && mode != ComicReadingMode.Webtoon && splitWide && saved.offset in 0..1
    val half = saved.comicHalf ?: if (legacySplit && mode == ComicReadingMode.RightToLeft) 1 - saved.offset
        else if (legacySplit) saved.offset else -1
    return ComicPosition(page, if (legacySplit) 0 else saved.offset, half, saved.chapterCompleted)
}

/** 纯图片 EPUB 跨 spine 连续翻页，保存位置时仍使用原书的章节 ID 与章内下标。 */
internal suspend fun LocalStore.loadComicVolume(id: String): LocalComicVolume? = withContext(Dispatchers.IO) {
    val doc = documentIndex(id)
    val override = state.value.books.firstOrNull { it.book.ref == BookRef("local", id) }?.epubMediumOverride
    if (doc.format !in comicArchiveFormats && (doc.format != "epub" || override == BookMedium.Novel ||
        override == null && doc.imageOnlyEpub == false)) return@withContext null
    val source = documentSource(id, doc.format)
    val cache = ComicPageCache(File(context.cacheDir, "comic-pages"), source, doc.format, doc.sourceHash)
    val sections = mutableListOf<ComicSection>()
    val hashes = mutableListOf<String>()
    for (entry in doc.chapters) {
        ensureActive()
        val chapter = documentChapter(id, entry.id)
        if (doc.archivePages.isEmpty() && override != BookMedium.Comic && !chapter.hasOnlyImagePages()) {
            if (doc.format == "epub") return@withContext null
            throw IllegalArgumentException("漫画章节中的图片索引无效")
        }
        if (chapter.paragraphs.isEmpty()) continue
        sections += ComicSection(entry.id, entry.title, hashes.size, chapter.paragraphs.size, chapter.readingContent.anchors)
        hashes.addAll(chapter.paragraphs)
    }
    require(hashes.isNotEmpty()) { "这一册没有漫画页" }
    val pages = hashes.map { hash ->
        ensureActive()
        when {
            hash.startsWith("novelia-archive:") && doc.archivePages.isNotEmpty() -> {
                val page = doc.archivePages[hash.substringAfter(':').toInt()]
                ComicPage(source, page.width, page.height, page.orientation, page.regionDecodable,
                    load = { cache.load(page.path) })
            }
            hash.matches(imageToken) -> readComicPage(documentImage(id, hash.substringAfter(':')))
            else -> ComicPage(File(""), 3, 4, text = hash)
        }
    }
    val directory = if (doc.epubNavigation.isEmpty()) sections else doc.comicDirectory(sections, pages.size)
    LocalComicVolume(doc.name, pages, sections, doc.comicSeries, directory, doc.sourceHash)
}

private fun LocalDocument.comicDirectory(sections: List<ComicSection>, pageCount: Int): List<ComicSection> {
    val byId = sections.associateBy { it.id }
    val readingOrder = readingOrderToc()
    val targets = navigationWithUnlisted(readingOrder, navigationToc(readingOrder)).mapNotNull { entry ->
        val section = byId[entry.chapterId] ?: return@mapNotNull null
        val start = section.fragmentPage(entry.epubFragment.orEmpty())
        section.copy(title = entry.title, first = start, count = section.first + section.count - start)
    }
    val starts = java.util.TreeSet(targets.map { it.first })
    return targets.map { it.copy(count = minOf(it.count, (starts.higher(it.first) ?: pageCount) - it.first)) }.ifEmpty { sections }
}

@Composable
internal fun LocalComicReader(c: AppController, ref: BookRef, book: LocalComicVolume, chapterId: String) {
    val readerEntry = remember(ref, chapterId) { c.nav.currentBackStackEntry }
    key(ref, chapterId, book.revision) {
        val state by c.store.state.collectAsStateWithLifecycle()
        val fragment = remember { readerEntry?.savedStateHandle?.remove<String>(READER_EPUB_FRAGMENT) }
        val chapter = remember(book, chapterId) {
            val resumeId = if (fragment == null) readerEntry?.savedStateHandle?.get<String>("comicCurrentChapter") else null
            book.sections.firstOrNull { it.id == (resumeId ?: chapterId) } ?: book.sections.first()
        }
        val activity = LocalContext.current.activityOrNull()
        DisposableEffect(activity) {
            val bars = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
            val light = bars?.isAppearanceLightStatusBars
            bars?.isAppearanceLightStatusBars = false
            onDispose { if (light != null) bars.isAppearanceLightStatusBars = light }
        }
        val interact = rememberReaderReadingTime(c, ref.key, book.title, state.readingStatistics.revision,
            eligible = state.readingStatistics.enabled && !state.historyPaused, automatic = false, listening = false)
        val savedBook = state.books.firstOrNull { it.book.ref == ref }
        val preferences = savedBook?.comicPreferences ?: ComicPreferences()
        val mode = preferences.mode ?: state.comicReadingMode
        val start = remember(ref, chapterId) { chapter.startPosition(state.positions[ref.key], fragment, mode, preferences.splitWide) }
        val series = remember(state.books, savedBook?.parentWenkuKey) { state.books.firstOrNull {
            it.book.ref.key == savedBook?.parentWenkuKey && it.book.ref.isLocalSeries && it.book.shelfMedium == BookMedium.Comic
        } }
        val volumes = remember(state.books, series) { series?.let { state.mountedVolumes(it) }
            .orEmpty().filter { it.book.shelfMedium == BookMedium.Comic } }
        val volumeIndex = volumes.indexOfFirst { it.book.ref == ref }
        var openingVolume by remember { mutableStateOf(false) }
        fun openVolume(target: BookRef) {
            if (openingVolume) return
            openingVolume = true
            val reader = c.nav.currentBackStackEntry
            c.action {
                try {
                    val id = withContext(Dispatchers.IO) {
                        val entries = c.store.documentIndex(target.id).chapters
                        val savedId = c.store.state.value.positions[target.key]?.chapterId
                        entries.firstOrNull { it.id == savedId }?.id ?: entries.firstOrNull()?.id ?: error("这话没有可阅读的页面")
                    }
                    if (c.nav.currentBackStackEntry === reader) {
                        c.back()
                        c.read(target, id)
                    }
                } finally { openingVolume = false }
            }
        }
        var coverPage by rememberSaveable { mutableStateOf<Int?>(null) }
        ComicReader(
            title = book.title, pages = book.pages, mode = mode, preferences = preferences, sections = book.sections,
            readerSettings = state.bookSettings[ref.key] ?: state.reader,
            defaultMode = state.comicReadingMode, onDefaultMode = { next -> c.store.update { it.copy(comicReadingMode = next) } },
            onDetails = { c.showBookDetails(ref) },
            initialPage = start.page, initialOffset = start.offset, initialHalf = start.half,
            directory = book.directory,
            onPreferences = { next -> c.store.update { library -> library.copy(books = library.books.map {
                if (it.book.ref == ref) it.copy(comicPreferences = next) else it
            }) } },
            onPosition = { (page, sourceY, half, completed) ->
                val ordinal = book.sections.sectionIndexAt(page)
                val section = book.sections[ordinal]
                readerEntry?.savedStateHandle?.set("comicCurrentChapter", section.id)
                val within = page - section.first + 1
                c.store.savePosition(ref, Position(section.id, within, offset = sourceY, title = section.title,
                    chapterIndex = ordinal, chapterCount = book.sections.size, paragraphCount = section.count, sourceParagraph = within - 1,
                    chapterCompleted = completed, comicHalf = half), book.title)
            }, onBack = c::back, modifier = readerInteractionModifier(interact),
            coverRef = ref.takeIf { book.hasChapterCovers }, onCover = { coverPage = it },
            previousVolume = volumes.getOrNull(volumeIndex - 1)?.let { volume -> { openVolume(volume.book.ref) } },
            nextVolume = volumes.getOrNull(volumeIndex + 1)?.takeIf { volumeIndex >= 0 }?.let { volume -> { openVolume(volume.book.ref) } },
            onSeriesDetails = series?.let { parent -> { c.showBookDetails(parent.book.ref) } },
        )
        coverPage?.takeIf { it in book.pages.indices }?.let { page ->
            ComicCoverDialog(c, ref, book, page, series?.book) { coverPage = null }
        }
    }
}

private val imageToken = Regex("novelia-image:[a-f0-9]{64}")

private fun readComicPage(file: File): ComicPage {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val orientation = if (bounds.outMimeType == "image/jpeg") {
        try { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } catch (_: IOException) { 1 }
    } else 1
    val swap = orientation in 5..8
    val width = if (swap) bounds.outHeight else bounds.outWidth
    val height = if (swap) bounds.outWidth else bounds.outHeight
    // 缺失、损坏或尺寸异常的单页保留原页码并显示加载失败状态。
    if (width <= 0 || height <= 0 || height.toLong() > width.toLong() * 512) return ComicPage(file, 3, 4)
    return ComicPage(file, width, height, orientation,
        regionDecodable = bounds.outMimeType in setOf("image/jpeg", "image/png", "image/webp"))
}
