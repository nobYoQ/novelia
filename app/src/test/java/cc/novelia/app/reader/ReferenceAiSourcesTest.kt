package cc.novelia.app.reader

import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.model.ReaderReference
import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.ReferenceQuote
import cc.novelia.app.data.model.TocItem
import cc.novelia.app.data.referenceai.ReferenceAiConfig
import cc.novelia.app.data.referenceai.ReferenceAiError
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ReferenceAiSourcesTest {
    private val config = ReferenceAiConfig("https://example.org/v1", "test")
    private val settings = ReaderSettings(mode = "jp", indentSize = 0)
    private val toc = listOf("past", "now", "future").map { TocItem("标题", chapterId = it) }
    private fun window(vararg lines: String) = ReferenceWindow("now", "标题", lines.mapIndexed { i, text ->
        ReadingParagraph(i, listOf(TextPart(text, "日文")))
    }, BookSearchBoundary("now", lines.size, 0))

    @Test fun readRangeStopsAtTheSavedOffsetAndDoesNotLoadLaterChapters() {
        val at = window("露娜到港。未读部分", "结局").copy(boundary = BookSearchBoundary("now", 0, 5))
        val plan = runBlocking {
            referenceAiPlan(at, settings, toc, 1..2, null, config, readOnly = true) { id ->
                assertEquals("past", id)
                Chapter(paragraphs = listOf("前章"))
            }
        }
        assertTrue(plan.readOnly)
        assertEquals(listOf("前章", "露娜到港。"), plan.batches.single().passages.map { it.text })
        assertFalse("未读" in plan.batches.single().payload())
        val emoji = window("港🌙未读").copy(boundary = BookSearchBoundary("now", 0, 2))
        val clipped = runBlocking {
            referenceAiPlan(emoji, settings, toc, 2..2, null, config, readOnly = true) { error("只查本章") }
        }
        assertEquals("港", clipped.batches.single().passages.single().text)
        assertThrows(ReferenceAiError::class.java) {
            runBlocking {
                referenceAiPlan(at, settings, toc, 1..3, null, config, readOnly = true) { error("不应读取缓存") }
            }
        }
    }

    @Test fun selectedNameAndLaterTextStayOutsideTheReadRange() {
        val at = window("有人看见露娜。后文").copy(
            boundary = BookSearchBoundary("now", 0, 99), selection = ReferenceQuote("now", "", 0, "露娜"),
            selectedPrefix = TextPart("有人看见", "日文"))
        val plan = runBlocking {
            referenceAiPlan(at, settings, toc, 2..2, null, config, readOnly = true) { error("只查本章") }
        }
        assertEquals("有人看见", plan.batches.single().passages.single().text)
        assertThrows(ReferenceAiError::class.java) {
            runBlocking {
                referenceAiPlan(at, settings, toc, 2..2, listOf(ReaderReference(name = "露娜")),
                    config, readOnly = true) { error("只查本章") }
            }
        }
    }

    @Test fun repeatedPassagesKeepTheirSourceCoordinatesLocalToTheChapter() = runBlocking {
        val part = TextPart("  露娜  ", "译文一")
        val at = window().copy(chapterStart = 40, paragraphs = listOf(
            ReadingParagraph(42, listOf(part, part.copy(source = "译文二"))),
            ReadingParagraph(44, listOf(part)),
        ))
        val batch = referenceAiPlan(at, settings, toc, 2..2, null, config) { error("只查本章") }.batches.single()
        assertEquals(listOf(2, 2, 4), batch.passages.map { it.paragraph })
        assertEquals(listOf(0, 1, 0), batch.passages.map { it.part })
        assertTrue(batch.passages.all { it.text == "露娜" && it.start == 2 && it.chapterId == "now" })
        assertEquals("第 2 章 · 第 3 段 · 译文二", batch.passages[1].location)
        assertEquals("本章", AiPassage("本章", "露娜").location)
        val payload = batch.payload()
        assertFalse("译文" in payload || "now" in payload || "标题" in payload)
    }

    @Test fun targetsUseOnlyActualLongestMatchesAndAreIsolatedBetweenBatches() = runBlocking {
        val ann = ReaderReference("a", "Ann", aliases = listOf("小露", "露娜", "未出现的别名"))
        val school = ReaderReference("s", "露娜学院")
        val missing = ReaderReference("m", "文文")
        val at = window("Anna 和小露在露娜学院。", "ANN 回家了。")
        val plan = referenceAiPlan(at, settings, toc, 2..2, listOf(ann, school, missing), config.copy(batchSize = 1),
            summaryOnly = true) { error("只查本章") }
        assertEquals(1, plan.unmatched)
        assertEquals(listOf("文文"), plan.unmatchedNames)
        assertTrue(plan.batches.all { it.summaryOnly })
        val names = plan.batches.map { batch ->
            val request = Json.parseToJsonElement(batch.payload()).jsonObject
            request.getValue("targets").jsonArray.single().jsonArray.map { it.jsonPrimitive.content }
        }
        assertEquals(listOf(listOf("小露"), listOf("露娜学院"), listOf("Ann")), names)
    }

    @Test fun evidenceAndTemporaryContextShareInlineWordBoundaries() {
        val index = InlineReferenceIndex(listOf(ReaderReference("a", "Ann")))
        for(text in listOf("Ann", "Anna", "JoAnn", "ANN_7", "Ann2", "Anna，ANN。", "去找ann吧")) {
            assertEquals(text, index.matchesText(text).isNotEmpty(), text.containsAiName("Ann"))
        }
        assertFalse("露娜。".containsAiName("。"))
        val history = ReferenceAiBatch(listOf(AiPassage("前章", "Ann 是医师。")), emptyList())
            .extract("""{"people":[{"name":"Ann","facts":[{"text":"医师。","evidence":[1]}]}]}""")
        fun context(text: String) = ReferenceAiBatch(listOf(AiPassage("本章", text)), emptyList())
            .relevantFacts(listOf(history, history))
        assertTrue(context("Anna 回家了。").isEmpty())
        assertEquals(1, context("Anna 与 Ann 回家了。").size)
    }
}
