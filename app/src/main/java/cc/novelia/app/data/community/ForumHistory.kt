package cc.novelia.app.data.community

import cc.novelia.app.data.model.LibraryState
import kotlinx.serialization.Serializable

@Serializable
data class ForumHistoryEntry(
    val postId: Long,
    val title: String,
    val author: String,
    val category: String,
    val visitedAt: Long,
)

internal const val FORUM_HISTORY_LIMIT = 200

internal fun LibraryState.withForumVisit(visit: ForumHistoryEntry): LibraryState =
    copy(forumHistory = (listOf(visit) + forumHistory.filterNot { it.postId == visit.postId }).take(FORUM_HISTORY_LIMIT))
