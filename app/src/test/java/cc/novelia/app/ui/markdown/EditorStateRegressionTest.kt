package cc.novelia.app.ui.markdown

import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.data.model.LibraryState
import cc.novelia.app.data.model.WenkuVolume
import cc.novelia.app.ui.book.editablePayload
import org.junit.Assert.*
import org.junit.Test

class EditorStateRegressionTest {
    @Test fun oldSubmissionAndDisposalCannotOverwriteAReopenedDraft() {
        for(key in listOf("article:forum-new", "wenku:123")) {
            var state = LibraryState()
            var input = "已提交"
            val old = DraftSlot(key, null)
            val first = DraftPersistence({ input }, { state = old.write(state, it) })
            first.save()
            val next = DraftSlot(key, state.drafts[key])
            state = next.write(state, "新稿")
            first.submittedSuccessfully("已提交")
            first.save()
            assertEquals("新稿", state.drafts[key])
            input = "旧页面的延迟输入"
            state = old.write(state, input)
            assertEquals("新稿", state.drafts[key])
            state = next.write(state, null)
            assertFalse(key in state.drafts)
        }
    }

    @Test fun reopenedEditorCanEditAfterOlderRequestClearsSubmittedVersion() {
        val key = "article:forum-new"
        var state = LibraryState(drafts = mapOf(key to "已提交"))
        val current = DraftSlot(key, "已提交")
        state = DraftSlot(key, "已提交").write(state, null)
        state = current.write(state, "已提交")
        assertFalse(key in state.drafts)
        state = current.write(state, "继续编辑")
        assertEquals("继续编辑", state.drafts[key])
    }

    @Test fun unchangedPostDoesNotBecomeADraftAndRevertingRemovesSavedEdits() {
        var input = "服务器原文"
        var stored: String? = null
        val drafts = DraftPersistence({ input }, { stored = it }, baseline = input)
        drafts.save()
        assertNull(stored)
        input = "本地修改"
        drafts.save()
        assertEquals(input, stored)
        input = "服务器原文"
        drafts.save()
        assertNull(stored)
        drafts.save() // 离开时也不能重新生成原文草稿。
        assertNull(stored)
    }

    @Test fun revertingToOldPostWhileSubmissionIsPendingPreservesTheUnsubmittedRevert() {
        var input = "服务器原文"
        var stored: String? = null
        val drafts = DraftPersistence({ input }, { stored = it }, baseline = input)
        input = "提交的修改"
        val submitted = input
        drafts.save()
        input = "服务器原文"
        drafts.submittedSuccessfully(submitted)
        drafts.save()
        assertEquals("服务器原文", stored)
    }

    @Test fun leavingBeforeDebounceSavesLatestInput() {
        var input = "已保存"
        var stored: String? = input
        val drafts = DraftPersistence({ input }, { stored = it })
        input = "已保存及最后一次输入"
        drafts.save() // 使用与 onDispose 相同的同步回调。
        assertEquals(input, stored)
    }

    @Test fun successfulSubmissionCannotBeResurrectedByDisposeOrPendingSave() {
        val input = "已发送正文"
        var stored: String? = input
        val drafts = DraftPersistence({ input }, { stored = it })
        drafts.submittedSuccessfully(input)
        drafts.save()
        drafts.save()
        assertNull(stored)
    }

    @Test fun editsDuringSubmissionRemainDraftsWhenNavigatingAway() {
        var input = "提交的版本"
        var stored: String? = input
        val drafts = DraftPersistence({ input }, { stored = it })
        val submitted = input
        input += "，以及响应前的新输入"
        drafts.submittedSuccessfully(submitted)
        drafts.save()
        assertEquals(input, stored)
    }

    @Test fun wenkuConflictCheckCoversEverySubmittedField() {
        val original = WenkuDetail(title = "原文", titleZh = "译名", cover = "old-cover", volumes = listOf(WenkuVolume(asin = "volume")))
        val changes = listOf(
            original.copy(title = "另一原文"),
            original.copy(titleZh = "另一译名"),
            original.copy(cover = "https://example.invalid/cover.jpg"),
            original.copy(authors = listOf("作者")),
            original.copy(artists = listOf("画师")),
            original.copy(level = "轻文学"),
            original.copy(introduction = "简介"),
            original.copy(keywords = listOf("标签")),
            original.copy(volumes = listOf(WenkuVolume(asin = "volume", coverHires = "new-cover")))
        )
        changes.forEach { changed -> assertNotEquals(original.editablePayload(), changed.editablePayload()) }
        assertEquals(setOf("title", "titleZh", "cover", "authors", "artists", "level", "introduction", "keywords", "volumes"), original.editablePayload().keys)
    }

    @Test fun wenkuReadCountersAndSeparateGlossaryDoNotCreateFalseConflicts() {
        val original = WenkuDetail(title = "原文")
        val latest = original.copy(visited = 100, glossary = mapOf("語" to "词"), favored = "folder")
        assertEquals(original.editablePayload(), latest.editablePayload())
    }
}
