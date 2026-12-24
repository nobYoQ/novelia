package cc.novelia.app.reader

import cc.novelia.app.data.model.*
import cc.novelia.app.data.referenceai.ReferenceAiError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ReferenceAiPipelineTest {
    private val person = ReaderReference("luna", "露娜", description = "手写简介")
    private val other = ReaderReference("other", "艾文")
    private val timeline = ReferenceTimeline(emptyList(), "now", 5)
    private val draft = AiDraft(person, person.copy(description = "采纳建议"), emptyList())

    @Test fun retriesKeepValidatedBatchesAndPartialPreviewDoesNotAdvanceTheRun() = runBlocking {
        val batches = listOf("露娜在镇上行医。", "露娜去了港口。").mapIndexed { i, text ->
            ReferenceAiBatch(listOf(AiPassage("本章", text, paragraph = i)), listOf(person))
        }
        val pipeline = ReferenceAiPipeline(ReferenceAiPlan(batches, emptyList(), 0, 1..1), listOf(person), 3000)
        val sent = mutableListOf<String>()
        suspend fun attempt() = pipeline.run { _, payload ->
            sent.add(payload)
            when(sent.size) {
                1 -> """{"people":[{"name":"露娜","description":"在镇上行医。","evidence":[1]}]}"""
                2 -> "格式错误"
                3 -> """{"people":[{"name":"露娜","description":"去了港口。","evidence":[1]}]}"""
                4 -> """{"profiles":[]}"""
                5 -> """{"profiles":[{"id":1,"description":"从镇上前往港口的医师。","keep":[]}]}"""
                else -> error("已完成的请求不应重放")
            }
        }
        try { attempt(); fail() } catch(_: ReferenceAiError) {}
        val partial = pipeline.progress
        assertEquals(1, partial.extracted)
        val first = pipeline.preview().drafts.single()
        assertEquals("在镇上行医。", first.suggestedSummary)
        assertEquals(partial, pipeline.progress)
        assertEquals(2, sent.size)
        try { attempt(); fail() } catch(_: ReferenceAiError) {}
        assertEquals(2, pipeline.progress.findings)
        assertEquals(0, pipeline.progress.summarized)
        assertEquals("去了港口。", pipeline.preview().drafts.single().suggestedSummary)
        attempt()
        attempt()
        assertEquals(5, sent.size)
        assertEquals(sent[1], sent[2])
        assertEquals(sent[3], sent[4])
        assertTrue(sent.none { "手写简介" in it })
        assertEquals(AiStage.Complete, pipeline.progress.stage)
        assertEquals(1, pipeline.progress.summarized)
        val final = pipeline.preview().drafts.single()
        assertEquals("从镇上前往港口的医师。", final.suggestedSummary)
        assertEquals(first.after, final.after)
        assertEquals(2, final.factEvidence.size)
    }

    @Test fun concurrentManualChangesAndQuotesSurviveSavingAnIndependentField() {
        val before = listOf(person, other)
        val quote = ReferenceQuote("now", "本章", 1, "露娜是医生。")
        val updated = person.copy(quotes = listOf(quote), aliases = listOf("小露"))
        val current = listOf(updated, other.copy(description = "其他手写资料"))
        val edited = rebaseReferenceAi(timeline, before, current, listOf(draft))
        val book = BookRef("local", "a")
        val result = LibraryState(readerReferences = mapOf(book.key to current))
            .applyReferenceAi(book, timeline, current, edited).readerReferences.getValue(book.key)
        assertEquals(updated.copy(description = draft.after.description), result.first())
        assertEquals(current.last(), result.last())
    }

    @Test fun conflictingFieldsAndMissingRelationshipTargetsRequireReview() {
        val before = listOf(person, other)
        val edited = person.copy(description = "另一处修改")
        assertThrows(ReferenceAiError::class.java) {
            rebaseReferenceAi(timeline, before, listOf(edited, other), listOf(draft))
        }
        val linked = draft.copy(after = person.copy(relations = listOf(ReferenceRelation("other", "导师"))))
        assertThrows(ReferenceAiError::class.java) {
            rebaseReferenceAi(timeline, before, listOf(person), listOf(linked))
        }
        val collision = other.copy(aliases = listOf("小露"))
        val renamed = draft.copy(after = person.copy(aliases = listOf("小露")))
        assertThrows(ReferenceAiError::class.java) {
            rebaseReferenceAi(timeline, before, listOf(person, collision), listOf(renamed))
        }
    }
}
