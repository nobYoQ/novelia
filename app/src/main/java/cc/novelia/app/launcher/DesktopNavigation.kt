package cc.novelia.app.launcher

import cc.novelia.app.data.library.continueReadingBook
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.navigation.DISCOVER_ROUTE
import cc.novelia.app.ui.navigation.switchRootTab

internal const val DESKTOP_CONTINUE = "cc.novelia.app.action.CONTINUE_READING"
internal const val DESKTOP_SEARCH = "cc.novelia.app.action.SEARCH_BOOKS"
internal const val DESKTOP_SHELF = "cc.novelia.app.action.OPEN_SHELF"
internal const val DESKTOP_BOOK_KEY = "desktopBookKey"
internal const val FOCUS_DISCOVER_SEARCH = "focusDiscoverSearch"

internal data class DesktopRequest(val action: String, val bookKey: String? = null)

internal fun AppController.openDesktopRequest(request: DesktopRequest) {
    val entry = nav.currentBackStackEntry
    when (request.action) {
        DESKTOP_SEARCH -> {
            if (entry?.destination?.route != DISCOVER_ROUTE) go("discover")
            nav.currentBackStackEntry?.savedStateHandle?.set(FOCUS_DISCOVER_SEARCH, true)
        }
        DESKTOP_SHELF -> nav.switchRootTab("shelf")
        DESKTOP_CONTINUE -> {
            val state = store.state.value
            val book = state.continueReadingBook(bookKey = request.bookKey)?.book
            if (book == null) {
                nav.switchRootTab("shelf")
                message(if (request.bookKey == null) "书架还没有可继续的阅读进度" else "这本书或它的阅读位置已不在书架中")
                return
            }
            val chapter = state.positions.getValue(book.ref.key).chapterId
            val args = entry?.arguments
            if (entry?.destination?.route == "reader/{provider}/{id}/{chapter}" &&
                args?.getString("provider") == book.ref.provider && args.getString("id") == book.ref.id &&
                args.getString("chapter") == chapter) return
            read(book.ref, chapter)
        }
    }
}
