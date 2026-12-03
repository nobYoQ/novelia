package cc.novelia.app.data.community

import cc.novelia.app.data.model.LibraryState
import kotlinx.serialization.Serializable

@Serializable
data class ForumHistoryEntry(
    val postId: Long,
    override val title: String,
    override val author: String,
    override val category: String,
    val visitedAt: Long,
    override val forumTags: List<ForumTag> = emptyList(),
    override val pinned: Boolean = false,
    override val locked: Boolean = false,
    override val hidden: Boolean = false,
    override val createAt: Long = 0,
    override val updateAt: Long = 0,
    override val numComments: Int? = null,
    override val numViews: Int? = null,
) : ForumPostSummary

internal fun Article.historyEntry(postId: Long, visitedAt: Long) = ForumHistoryEntry(
    postId = postId, title = title, author = author, category = category, visitedAt = visitedAt,
    forumTags = forumTags, pinned = pinned, locked = locked, hidden = hidden,
    createAt = createAt, updateAt = updateAt, numComments = numComments, numViews = numViews,
)

internal const val FORUM_HISTORY_LIMIT = 200

internal fun LibraryState.withForumVisit(visit: ForumHistoryEntry): LibraryState =
    copy(forumHistory = (listOf(visit) + forumHistory.filterNot { it.postId == visit.postId }).take(FORUM_HISTORY_LIMIT))

// 详情可能先显示缓存。新响应只更新本次浏览的摘要，保留列表顺序及用户的删除操作。
internal fun LibraryState.refreshForumVisit(visit: ForumHistoryEntry): LibraryState =
    copy(forumHistory = forumHistory.map { if (it.postId == visit.postId && it.visitedAt == visit.visitedAt) visit else it })
