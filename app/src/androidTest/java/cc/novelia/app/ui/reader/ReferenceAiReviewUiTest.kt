package cc.novelia.app.ui.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.ReaderReference
import cc.novelia.app.data.model.ReferenceRelation
import cc.novelia.app.reader.*
import cc.novelia.app.ui.theme.NoveliaTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReferenceAiReviewUiTest {
    @get:Rule val compose = createComposeRule()

    private val person = ReaderReference("p", "露娜", description = "北城出身的医师。")
    private val first = AiPassage("第 1 章", "露娜跟随老师学医。", paragraph = 2, version = "译文")
    private val second = AiPassage("第 2 章", "露娜在港口开了一家诊所。", paragraph = 5, version = "译文")
    private val draft = AiDraft(person, person, listOf(first, second), suggestedSummary = "在港口行医的医生。",
        factEvidence = listOf(AiEvidenceFact("曾跟随老师学医。", listOf(first)), AiEvidenceFact("在港口开设诊所。", listOf(second))))

    private fun review(item: AiDraft, partial: String? = null, resume: () -> Unit = {}, save: (List<AiDraft>) -> Unit) {
        compose.setContent { NoveliaTheme("light", reducedMotion = true) {
            Column(Modifier.width(360.dp).fillMaxHeight()) {
                ReferenceAiReview(AiPreview(listOf(item), 0), listOfNotNull(item.before), "", null, false,
                    partial = partial, resume = resume, save = save)
            }
        } }
    }

    @Test fun appendOneFactUsesOnlyItsOwnEvidenceAndKeepsTheHandwrittenIntroduction() {
        var saved: List<AiDraft>? = null
        review(draft) { saved = it }
        compose.onNodeWithTag("ai-confirm-save").assertIsNotEnabled()
        compose.onNodeWithText("当前保留原简介", substring = true).assertExists()
        compose.onNodeWithText("逐条核对（2）").performScrollTo().performClick()
        compose.onNodeWithText("第 1 章 · 第 3 段 · 译文 · ${first.text}").assertExists()
        compose.onNodeWithText(second.text, substring = true).assertDoesNotExist()
        compose.onNodeWithText("下一条").performScrollTo().performClick()
        compose.onNodeWithText("第 2 章 · 第 6 段 · 译文 · ${second.text}").assertExists()
        compose.onNodeWithText(first.text, substring = true).assertDoesNotExist()
        compose.onNodeWithText("追加这条").performScrollTo().performClick()
        compose.onNodeWithText("简介已包含").assertExists()
        compose.onNodeWithText("新增 0 · 补全 1").assertExists()
        compose.onNodeWithTag("ai-confirm-save").performClick()
        compose.runOnIdle { assertEquals("北城出身的医师。在港口开设诊所。", saved!!.single().after.description) }
    }

    @Test fun inheritedEntryCanAppendRestoreAndEditWithoutReplacingThePreviousVolume() {
        val prior = person.copy(id = "", inheritedFrom = "第一卷")
        var saved: List<AiDraft>? = null
        review(draft.copy(before = null, inherited = prior)) { saved = it }
        compose.onNodeWithText("来自《第一卷》，保存为本卷词条").assertExists()
        compose.onNodeWithText("追加到简介").performScrollTo().performClick()
        compose.onNodeWithText(person.description + draft.suggestedSummary).assertExists()
        compose.onNodeWithText("恢复原简介").performScrollTo().performClick()
        compose.onNodeWithContentDescription("修改露娜").performScrollTo().performClick()
        compose.onNode(hasSetTextAction() and hasText(person.description)).performTextReplacement("我的简介。")
        compose.onNodeWithText("应用修改").performClick()
        compose.onNodeWithTag("ai-confirm-save").performClick()
        compose.runOnIdle {
            val result = saved!!.single()
            assertNull(result.before)
            assertEquals("我的简介。", result.after.description)
            assertEquals(person.description, result.inherited!!.description)
        }
    }

    @Test fun partialReviewDistinguishesResumeFromSavingAndEnding() {
        var resumed = 0
        var saved: List<AiDraft>? = null
        review(draft.copy(before = null), "提取 1 / 3 批 · 尚未汇总", { resumed++ }) { saved = it }
        compose.onNodeWithTag("ai-partial-review").assertTextContains("提取 1 / 3 批 · 尚未汇总")
        compose.onNodeWithText("继续整理").performClick()
        compose.runOnIdle { assertEquals(1, resumed); assertNull(saved) }
        compose.onNodeWithTag("ai-confirm-save").assertTextContains("保存 1 项并结束").performClick()
        compose.runOnIdle { assertEquals(person, saved!!.single().after) }
    }

    @Test fun saveListDropsLinksToUnselectedNewEntriesButKeepsExistingTargets() {
        val known = ReferenceRelation("existing", "导师")
        val added = ReferenceRelation("new", "朋友")
        val edits = AiReviewEdits(AiPreview(listOf(
            draft.copy(after = person.copy(relations = listOf(known, added))),
            AiDraft(null, ReaderReference("new", "艾文"), listOf(first), related = true),
        ), 0))
        edits.select("new", false)
        assertEquals(listOf(known), edits.pending(setOf("existing")).single().after.relations)
        assertTrue(edits.pending(emptySet()).isEmpty())
        edits.select("new", true)
        assertEquals(listOf(known, added), edits.pending(setOf("existing")).first().after.relations)
    }
}
