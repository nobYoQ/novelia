package cc.novelia.app.ui.reader

import cc.novelia.app.data.model.*
import cc.novelia.app.reader.*
import cc.novelia.app.ui.navigation.AppController
import kotlinx.coroutines.*

internal data class ReferenceCatalog(
    val entries: List<ReaderReference>, val stored: List<ReaderReference>, val timeline: ReferenceTimeline,
    val toc: List<TocItem>, val earlier: List<ReferenceVolume>,
) {
    fun stored(item: ReaderReference) = stored.firstOrNull { it.id == item.id }
}

internal fun AppController.referenceToc(ref: BookRef): List<TocItem> = try {
    store.documentIndex(ref.id).readingOrderToc()
} catch(e: CancellationException) { throw e }
catch(_: Exception) { emptyList() }

internal suspend fun AppController.referenceCatalog(state: LibraryState, ref: BookRef, toc: List<TocItem>,
    chapterId: String, paragraph: Int = -1, selection: ReferenceQuote? = null) =
    withContext(Dispatchers.IO) {
        val directory = when {
            toc.any { it.chapterId == chapterId } -> toc
            ref.isLocal -> referenceToc(ref)
            else -> try {
                offlineBookDetail(ref, session.capture(), store.cacheGeneration.value)?.toc.orEmpty()
            } catch(e: CancellationException) { throw e }
            catch(_: Exception) { emptyList() }
        }
        val timeline = ReferenceTimeline(directory, chapterId, paragraph, selection)
        val stored = state.readerReferences[ref.key].orEmpty()
        val personal = stored.mapNotNull(timeline::project)
        val volumes = state.previousReferenceVolumes(ref)
        val local = state.referenceDirectory(ref, personal)
        val inherited = state.inheritedReferences(volumes, local) { earlier ->
            ensureActive()
            referenceToc(earlier)
        }
        ReferenceCatalog(local + inherited, stored, timeline, directory, volumes)
    }
