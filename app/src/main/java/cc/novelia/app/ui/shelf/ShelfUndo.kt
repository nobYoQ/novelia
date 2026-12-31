package cc.novelia.app.ui.shelf

import androidx.compose.material3.SnackbarResult
import cc.novelia.app.data.library.withoutBooks
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.SavedBook
import cc.novelia.app.ui.feedback.NoticeStack
import cc.novelia.app.ui.feedback.ShelfUndoVisuals

/** 连续移出时，后一次快照也保留尚可撤销的相邻书位。只有用户确认的书才会写回书库。 */
internal suspend fun NoticeStack.showShelfUndo(message: String, order: List<String>): List<String>? {
    val pending = active.asReversed().firstNotNullOfOrNull {
        (it.currentSnackbarData?.visuals as? ShelfUndoVisuals)?.previousOrder
    }
    val previous = restoreShelfOrder(order, pending.orEmpty())
    return previous.takeIf { showSnackbar(ShelfUndoVisuals(message, previous)) == SnackbarResult.ActionPerformed }
}

/**
 * 将移除前后快照作字段差异比较，只撤销仍与本次移除结果相同的字段，保留期间的新编辑。
 * 不恢复整份书库快照；若父书目已被另行移除，恢复分卷时解绑，并清除失效的顺序引用。
 */
internal fun restoreRemovedShelfBook(
    current: LibraryState, before: List<SavedBook>, ref: BookRef, previousOrder: List<String> = emptyList(),
): LibraryState {
    return restoreRemovedShelfBooks(current, before, setOf(ref), previousOrder)
}

internal fun restoreRemovedShelfBooks(
    current: LibraryState, before: List<SavedBook>, refs: Set<BookRef>, previousOrder: List<String> = emptyList(),
): LibraryState {
    val existing = current.books.map { it.book.ref }.toSet()
    val removed = before.filter { it.book.ref in refs && it.book.ref !in existing }
    if(removed.isEmpty()) return current
    val oldByKey = before.associateBy { it.book.ref.key }
    val afterByKey = LibraryState(books = before).withoutBooks(refs).books.associateBy { it.book.ref.key }
    val books = current.books.map { saved ->
        val old = oldByKey[saved.book.ref.key]
        val after = afterByKey[saved.book.ref.key]
        if(old == null || after == null) saved else {
            val restoreMount = old.parentWenkuKey != after.parentWenkuKey &&
                saved.parentWenkuKey == after.parentWenkuKey && saved.folder == after.folder
            saved.copy(
                parentWenkuKey = if(restoreMount) old.parentWenkuKey else saved.parentWenkuKey,
                folder = if(restoreMount) old.folder else saved.folder,
                volumeOrder = if(old.volumeOrder != after.volumeOrder && saved.volumeOrder == after.volumeOrder) old.volumeOrder else saved.volumeOrder,
            )
        }
    }
    val candidates = books + removed
    val parents = candidates.filter { it.book.ref.isVolumeParent }.map { it.book.ref.key }.toSet()
    val restored = candidates.map { saved ->
        // 等待撤销期间，其他操作可能已经移除了此分卷的父书目。
        saved.copy(parentWenkuKey = saved.parentWenkuKey?.takeIf { it in parents })
    }
    val mounted = restored.groupBy { it.parentWenkuKey }.mapValues { (_, volumes) -> volumes.map { it.book.ref.key }.toSet() }
    val order = restoreShelfOrder(current.shelfBookOrder, previousOrder, removed.map { it.book.ref.key }.toSet())
    return current.copy(shelfBookOrder = order, books = restored.map { saved ->
        saved.copy(volumeOrder = saved.volumeOrder.filter { it in mounted[saved.book.ref.key].orEmpty() })
    })
}

/** 将撤销的书放回原来相邻的下一本之前，不回滚用户在等待期间调整的其他书的顺序。 */
internal fun restoreShelfOrder(current: List<String>, previous: List<String>, restored: Set<String>? = null): List<String> {
    if (previous.isEmpty()) return current
    val existing = current.toHashSet()
    val before = mutableMapOf<String, List<String>>()
    var pending = mutableListOf<String>()
    for (key in previous) {
        if (key in existing) {
            if (pending.isNotEmpty()) {
                before[key] = pending
                pending = mutableListOf()
            }
        } else if (restored == null || key in restored) pending.add(key)
    }
    return buildList {
        for (key in current) {
            addAll(before[key].orEmpty())
            add(key)
        }
        addAll(pending)
    }
}
