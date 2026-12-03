package cc.novelia.app.data.community

import kotlinx.serialization.Serializable
import cc.novelia.app.data.model.User

interface ForumPostSummary {
    val title: String
    val author: String
    val category: String
    val forumTags: List<ForumTag>
    val pinned: Boolean
    val locked: Boolean
    val hidden: Boolean
    val createAt: Long
    val updateAt: Long
    val numComments: Int?
    val numViews: Int?
}

@Serializable data class Article(
    val id: String = "", override val title: String = "", val content: String = "", override val category: String = "",
    override val locked: Boolean = false, override val pinned: Boolean = false, override val hidden: Boolean = false,
    override val numViews: Int = 0, override val numComments: Int = 0,
    val user: User = User(), override val createAt: Long = 0, override val updateAt: Long = 0,
    val forumCategoryId: Long? = null, override val forumTags: List<ForumTag> = emptyList(),
    val forumAuthorId: Long? = null, val forumFavorited: Boolean = false, val forumAuthorBlocked: Boolean = false
) : ForumPostSummary {
    override val author get() = user.username
}
