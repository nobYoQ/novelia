package cc.novelia.app.data.library

import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.SavedBook

/** 分卷父书目没有正文。未指定书目时续读书架中最近一本，卡片指定书目时只恢复该书。 */
internal fun LibraryState.continueReadingBook(bookKey: String? = null, candidates: List<SavedBook> = books): SavedBook? =
    candidates.asSequence().filter { saved ->
        val ref = saved.book.ref
        !ref.isVolumeParent && (bookKey == null || ref.key == bookKey) &&
            !positions[ref.key]?.chapterId.isNullOrBlank()
    }.maxByOrNull { positions.getValue(it.book.ref.key).updatedAt }
