package cc.novelia.app.ui.book

import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.data.model.WenkuVolume
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.ui.markdown.DraftPersistence
import org.junit.Assert.*
import org.junit.Test

class WenkuDraftTest {
    private val base = WenkuDetail(title = "原名", titleZh = "中文名", introduction = "原简介",
        cover = "https://example.org/a.png", authors = listOf("作者"))

    @Test fun untouchedFormAndRevertedChangesLeaveNoDraft() {
        var form = base.copy(title = " 原名 ", visited = 123, authors = listOf(" 作者 ", ""))
        var saved: String? = null
        val draft = DraftPersistence({ form.editorValues().draftSnapshot(base) }, { saved = it }, base.draftSnapshot(base))
        draft.save()
        assertNull(saved)
        form = form.copy(title = "改名")
        draft.save()
        assertNotNull(saved)
        form = base
        draft.save()
        assertNull(saved)
    }

    @Test fun disjointChangesAreMergedAndBaselineNeverEntersRequest() {
        val local = base.copy(title = "已改名")
        val remote = base.copy(introduction = "新简介", volumes = listOf(WenkuVolume(asin = "v1")))
        val saved = local.draftSnapshot(base)
        assertEquals(local, appJson.decodeFromString<WenkuDetail>(saved))
        val restored = restoreWenkuDraft(saved, remote, creating = false)
        assertTrue(restored.conflicts.isEmpty())
        assertEquals(remote.copy(title = local.title), restored.form)
        assertFalse("_editBase" in restored.form.editablePayload())
        assertEquals(remote, restoreWenkuDraft(base.draftSnapshot(base), remote, false).form)
    }

    @Test fun conflictingFieldsNeedAnExplicitChoiceAndMissingCoverIsNotRestored() {
        val local = base.copy(title = "本机", cover = null, titleZh = "一致")
        val remote = base.copy(title = "原站", introduction = "新版", titleZh = "一致")
        val restored = restoreWenkuDraft(local.draftSnapshot(base), remote, false)
        assertEquals(listOf(WenkuConflict("原文标题", "本机", "原站")), restored.conflicts)
        assertEquals(local.copy(introduction = "新版"), restored.form)
        assertFalse(restored.legacy)
    }

    @Test fun previewShowsBothValuesForClearedTextAndDifferentVolumeDetails() {
        val local = base.copy(introduction = "", volumes = listOf(WenkuVolume(title = "第一卷", publisher = "甲社")))
        val remote = base.copy(introduction = "原站补充", volumes = listOf(WenkuVolume(title = "第一卷", publisher = "乙社")))
        val restored = restoreWenkuDraft(local.draftSnapshot(base), remote, false)
        assertEquals(listOf(
            WenkuConflict("简介", "", "原站补充"),
            WenkuConflict("出版分卷", "第一卷 · 甲社", "第一卷 · 乙社"),
        ), restored.conflicts)
    }

    @Test fun legacyDraftRequiresChoiceOnlyWhenEditingAnExistingDifferentEntry() {
        val saved = base.draftSnapshot(null)
        val restored = restoreWenkuDraft(saved, base.copy(introduction = "新版"), false)
        assertTrue(restored.legacy)
        assertEquals(listOf(WenkuConflict("简介", "原简介", "新版")), restored.conflicts)
        assertTrue(restoreWenkuDraft(saved, base, false).conflicts.isEmpty())
        assertEquals(WenkuDraft(base), restoreWenkuDraft(saved, WenkuDetail(), true))
    }
}
