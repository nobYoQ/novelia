package cc.novelia.app.data.community

import cc.novelia.app.data.backup.forBackup
import cc.novelia.app.data.backup.mergeLibraryBackup
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.webdav.WebDavProjection
import org.junit.Assert.*
import org.junit.Test

class ForumHistoryTest {
    private fun visit(id: Long) = ForumHistoryEntry(id, "帖子 $id", "作者", "小说讨论", id)

    @Test fun revisitsReplaceTheSummaryAndMoveThePostToTheFront() {
        val state = LibraryState().withForumVisit(visit(1)).withForumVisit(visit(2))
        val revisited = visit(1).copy(title = "新标题", visitedAt = 3)
        val result = state.withForumVisit(revisited)
        assertEquals(listOf(revisited, visit(2)), result.forumHistory)
        assertEquals(result.forumHistory, appJson.decodeFromString<LibraryState>(
            appJson.encodeToString(LibraryState.serializer(), result)).forumHistory)
        assertTrue(appJson.decodeFromString<LibraryState>("{}").forumHistory.isEmpty())
    }

    @Test fun historyKeepsTheMostRecentDistinctPosts() {
        var state = LibraryState()
        for (id in 1L..FORUM_HISTORY_LIMIT + 1L) state = state.withForumVisit(visit(id))
        assertEquals((FORUM_HISTORY_LIMIT + 1L downTo 2L).toList(), state.forumHistory.map { it.postId })
    }

    @Test fun oldVisitsKeepUnknownCountsAndNewVisitsSaveTagColorsAndStatus() {
        val legacy = appJson.decodeFromString<ForumHistoryEntry>(
            """{"postId":1,"title":"旧标题","author":"作者","category":"小说讨论","visitedAt":1}""")
        assertEquals(visit(1).copy(title = "旧标题"), legacy)
        assertNull(legacy.numComments)
        assertNull(legacy.numViews)
        val tags = listOf(ForumTag(7, "书单", color = 3))
        val article = Article(title = "新标题", content = "不保存的正文", forumTags = tags, locked = true,
            pinned = true, hidden = true, createAt = 10, updateAt = 12, numComments = 0, numViews = 21)
        val entry = article.historyEntry(1, 23)
        val encoded = appJson.encodeToString(ForumHistoryEntry.serializer(), entry)
        assertFalse(encoded.contains(article.content))
        assertEquals(entry, appJson.decodeFromString<ForumHistoryEntry>(encoded))
        assertEquals(tags, entry.forumTags)
        assertTrue(entry.pinned && entry.locked && entry.hidden)
        assertEquals(12L, entry.updateAt)
        assertEquals(0, entry.numComments)
        assertEquals(21, entry.numViews)
    }

    @Test fun refreshOnlyUpdatesTheMatchingVisitInPlace() {
        val visit = visit(1)
        val other = visit(2)
        val history = LibraryState().withForumVisit(visit).withForumVisit(other)
        val refreshed = visit.copy(forumTags = listOf(ForumTag(3, "教程")))
        assertEquals(listOf(other, refreshed), history.refreshForumVisit(refreshed).forumHistory)
        assertEquals(history, history.refreshForumVisit(refreshed.copy(visitedAt = 5)))
        assertTrue(LibraryState().refreshForumVisit(refreshed).forumHistory.isEmpty())
    }

    @Test fun deviceHistoryStaysLocalAcrossSyncAndBackupRestore() {
        val empty = LibraryState()
        val local = empty.withForumVisit(visit(1))
        assertTrue(WebDavProjection.affectedLibraryDomains(empty, local).isEmpty())
        assertTrue(local.forBackup().forumHistory.isEmpty())
        assertEquals(local.forumHistory, mergeLibraryBackup(local, empty.withForumVisit(visit(2))).forumHistory)
    }
}
