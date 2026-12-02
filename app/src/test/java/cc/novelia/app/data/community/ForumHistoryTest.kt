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

    @Test fun deviceHistoryStaysLocalAcrossSyncAndBackupRestore() {
        val empty = LibraryState()
        val local = empty.withForumVisit(visit(1))
        assertTrue(WebDavProjection.affectedLibraryDomains(empty, local).isEmpty())
        assertTrue(local.forBackup().forumHistory.isEmpty())
        assertEquals(local.forumHistory, mergeLibraryBackup(local, empty.withForumVisit(visit(2))).forumHistory)
    }
}
