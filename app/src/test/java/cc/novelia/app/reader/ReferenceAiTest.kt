package cc.novelia.app.reader

import cc.novelia.app.data.model.*
import cc.novelia.app.data.referenceai.ReferenceAiConfig
import cc.novelia.app.data.referenceai.ReferenceAiError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ReferenceAiTest {
    private val config = ReferenceAiConfig("https://example.org/v1", "test")
    private val settings = ReaderSettings(mode = "jp", indentSize = 0)
    private val toc = listOf("early", "middle", "late").map { TocItem("不要发章节标题", chapterId = it) }
    private val timeline = ReferenceTimeline(toc, "middle", 2)
    private val book = BookRef("local", "test")
    private fun window(vararg text: String) = ReferenceWindow("middle", "不要发送书名", text.mapIndexed { i, s ->
        ReadingParagraph(i, listOf(TextPart(s, "日文")))
    }, BookSearchBoundary("middle", text.size, 0))

    @Test fun selectedChaptersIncludeWholeTextAndNeverLoadUnselectedChapters() = runBlocking {
        val at = window("阿明是邮差。", "那天阿明突然失踪了。", "后文").copy(
            selection = ReferenceQuote("middle", "", 1, "阿明"), selectedPrefix = TextPart("那天", "日文"),
            boundary = BookSearchBoundary("middle", 1, 12))
        val loaded = mutableListOf<String>()
        val plan = referenceAiPlan(at, settings, toc, 1..2, null, config) {
            loaded.add(it)
            Chapter(paragraphs = listOf("早先的故事。"))
        }
        assertEquals(listOf("early"), loaded)
        val data = plan.batches.single().payload()
        assertTrue(data.contains("阿明是邮差。") && data.contains("那天") && data.contains("早先"))
        assertTrue("失踪" in data && "后文" in data)
        assertFalse(listOf("书名", "章节标题", "middle", "late").any { it in data })
        val current = referenceAiPlan(at.copy(selection = null, boundary = BookSearchBoundary("middle", 1, 2)),
            settings, toc.drop(2), 1..1, null, config) { error("未知目录不查他章") }
        assertEquals(listOf("阿明是邮差。", "那天阿明突然失踪了。", "后文"), current.batches.single().passages.map { it.text })
    }

    @Test fun mismatchedChapterIsRejectedBeforeReading() {
        val at = window("未读第一句").copy(boundary = BookSearchBoundary("wrong", -1, 0))
        assertThrows(ReferenceAiError::class.java) {
            runBlocking { referenceAiPlan(at, settings, toc, 2..2, null, config) { error("不应读缓存") } }
        }
    }

    @Test fun arbitraryEarlierRangeScansEveryChapterOnceAndReportsMissingOnes() = runBlocking {
        val directory = listOf(TocItem("标题")) + (1..45).map { TocItem("本地标题$it", chapterId = "ch-$it") } +
            listOf(TocItem("重复", chapterId = "ch-5")) + toc
        val at = window("当前章也不能发")
        val reports = mutableListOf<AiScanProgress>()
        val loaded = mutableListOf<String>()
        val plan = referenceAiPlan(at, settings, directory, 3..38, null, config.copy(contextChars = 3000),
            progress = { reports.add(it) }) { id ->
            loaded.add(id)
            if(id == "ch-9") null else Chapter(paragraphs = (1..6).map { "$id/$it" + "风".repeat(300) })
        }
        assertEquals((3..38).map { "ch-$it" }, loaded)
        assertEquals((3..38).filterNot { it == 9 }, plan.batches.flatMap { it.passages }.map { it.chapter }.distinct())
        assertTrue(plan.batches.flatMap { it.passages }.zipWithNext().all { (a, b) -> a.chapter <= b.chapter })
        assertEquals(listOf(9), plan.missing)
        assertEquals(36, reports.last().processed)
        assertEquals(1, reports.last().missing)
        assertTrue(reports.zipWithNext().all { (before, after) -> before.processed <= after.processed })
        assertTrue(plan.batches.size > 12)
        assertEquals((3..38).toSet() - 9, plan.batches.flatMap { it.passages }.map { it.chapter }.toSet())
        assertTrue(plan.batches.all { "当前章" !in it.payload() && "本地标题" !in it.payload() })
    }

    @Test fun invalidRangesFailBeforeAnyContentIsRead() {
        for(range in listOf(0..1, 2..1, 1..4, 4..4)) {
            assertThrows(ReferenceAiError::class.java) {
                runBlocking { referenceAiPlan(window("本章"), settings, toc, range, null, config) { error("不应加载") } }
            }
        }
    }

    @Test fun firstChapterCanSelectAnyRangeInReadingOrder() = runBlocking {
        val at = window("章首", "本章未读内容").copy(chapterId = "early", boundary = BookSearchBoundary("early", 1, 0))
        assertEquals(listOf("early", "middle", "late"), referenceAiChapters(at, toc + toc).map { it.id })
        assertEquals(listOf("early"), referenceAiChapters(at, toc.drop(1)).map { it.id })
        val plan = referenceAiPlan(at, settings, toc, 1..2, null, config) { id ->
            assertEquals("middle", id)
            Chapter(paragraphs = listOf("第二章正文"))
        }
        assertEquals(listOf("章首", "本章未读内容", "第二章正文"), plan.batches.single().passages.map { it.text })
        val laterOnly = referenceAiPlan(at, settings, toc, 2..3, null, config) { id ->
            if(id == "late") null else Chapter(paragraphs = listOf("第二章正文"))
        }
        assertEquals(listOf(3), laterOnly.missing)
        assertEquals(listOf(2), laterOnly.batches.single().passages.map { it.chapter })
    }

    @Test fun earlierMentionsAreNotLostAfterTheThreeMostRecentHits() = runBlocking {
        val target = ReaderReference(id = "luna", name = "露娜")
        val at = window("露娜一", "露娜二", "露娜三", "露娜四")
        val plan = referenceAiPlan(at, settings, toc, 1..2, listOf(target), config) {
            Chapter(paragraphs = listOf("露娜和哥哥在一起。", "其他人"))
        }
        assertEquals(5, plan.passageCount)
        assertTrue(plan.batches.single().payload().contains("哥哥"))
        assertFalse(plan.batches.single().payload().contains("其他人"))
    }

    @Test fun completionUsesOnePassForAllBatchesAndTransmitsOnlyNamesFoundInText() = runBlocking {
        val names = (1..16).map {
            ReaderReference(id = "private-$it", name = "角色${it}号", aliases = listOf("隐藏称呼$it"), description = "私人笔记")
        }
        val at = window(*names.map { it.name + "说" + "啊".repeat(301) }.toTypedArray())
        var loaded = 0
        val plan = referenceAiPlan(at, settings, toc, 1..2, names + ReaderReference(name = "未知角色"),
            config.copy(contextChars = 3000, batchSize = 15)) { loaded++; null }
        assertEquals(1, loaded)
        assertEquals(listOf(1), plan.missing)
        assertEquals(1, plan.unmatched)
        assertEquals(names.toSet(), plan.batches.flatMap { it.targets }.toSet())
        assertTrue(plan.batches.size > 1)
        for(batch in plan.batches) {
            val json = batch.payload()
            assertFalse(listOf("private", "隐藏称呼", "私人笔记", "未知角色").any { it in json })
            assertTrue(batch.targets.all { it.name in json })
            assertTrue(batch.passages.sumOf { it.text.length } <= 3000)
        }
    }

    @Test fun longParagraphsKeepNamesAndWordBoundariesIntactAcrossPassages() = runBlocking {
        val luna = ReaderReference(id = "p", name = "露娜")
        val ann = ReaderReference(id = "a", name = "Ann")
        val at = window("风".repeat(479) + "露娜" + "雪".repeat(30), "风".repeat(478) + "JoAnn")
        val plan = referenceAiPlan(at, settings, toc, 2..2, listOf(luna, ann), config) { error("只查本章") }
        assertEquals(1, plan.unmatched)
        assertEquals(listOf(luna), plan.batches.single().targets)
        assertTrue(plan.batches.single().passages.single().text.endsWith("露娜"))
    }

    @Test fun boundedDiscoverySplitsWithoutBreakingUnicodeOrSendingPictures() = runBlocking {
        val at = window((1..150).joinToString("") { "🌧".repeat(150) + it }, "插图路径")
        val limited = referenceAiPlan(at.copy(paragraphs = listOf(at.paragraphs.first(), at.paragraphs.last().copy(localImageId = "id"))),
            settings, toc, 2..2, null, config) { error("只查本章") }
        assertTrue(limited.characters > 36000)
        assertTrue(limited.batches.size > 1)
        assertTrue(limited.batches.flatMap { it.passages }.all { it.text.replace("🌧", "").all(Char::isDigit) })
    }

    private fun referenceAiPreview(entries: List<ReaderReference>, results: List<AiExtraction>) =
        mergeReferenceAi(entries, results, mainOnly = false).preview()

    private val scene = ReferenceAiBatch(listOf(AiPassage("本章", "露娜是医师。小露是露娜的别名。艾文是露娜的哥哥。")), emptyList())
    private val response = """
        {"people":[
          {"name":"露娜","evidence":[1],"aliases":["小露","隐藏身份"],"description":"露娜是医师。",
           "relations":[{"target":"艾文","label":"哥哥"},{"target":"艾文","label":"父亲"}]},
          {"name":"艾文","evidence":[1],"original":"Evan","description":"艾文将成为国王。"},
          {"name":"后续人物","evidence":[1]},{"name":"露娜","evidence":[1000]}
        ]}
    """.trimIndent()

    @Test fun rebuildingPreviewKeepsUserEditsButStillAddsEvidenceAliasesAndNewCandidates() {
        val first = scene.extract(response)
        val initial = referenceAiPreview(emptyList(), listOf(first))
        val luna = initial.drafts.single { it.after.name == "露娜" }.after
        val evan = initial.drafts.single { it.after.name == "艾文" }.after
        assertEquals(evan.id, luna.relations.single().targetId)
        val changes = AiReviewChanges()
        changes.record(luna, luna.copy(name = "医师", original = "Luna", description = "",
            aliases = listOf("手写别名"), relations = emptyList(), kind = ReferenceKind.Other))
        changes.select(evan.id, false)
        val later = ReferenceAiBatch(listOf(AiPassage("下章", "露娜又叫小娜。林恩来诊所探望露娜。")), emptyList())
        val next = later.extract("""{"people":[
            {"name":"露娜","aliases":["小娜"],"description":"在诊所工作。","evidence":[1]},
            {"name":"林恩","description":"曾探望露娜。","evidence":[1]}]}""")
        val rows = referenceAiPreview(emptyList(), listOf(first, next)).drafts.map(changes::restore)
        val restored = rows.single { it.after.id == luna.id }
        assertEquals(2, restored.evidence.size)
        assertEquals(luna.copy(name = "医师", original = "Luna", description = "", aliases = listOf("手写别名", "小娜"),
            relations = emptyList(), kind = ReferenceKind.Other), restored.after)
        assertFalse(changes.isSelected(rows.single { it.after.name == "艾文" }.after.id))
        assertTrue(changes.isSelected(rows.single { it.after.name == "林恩" }.after.id))
        assertFalse("手写别名" in later.payload(listOf(first)))
        assertNotEquals(luna.id, referenceAiPreview(emptyList(), listOf(scene.extract(response))).drafts.first().after.id)
    }

    @Test fun summaryRefreshKeepsManualDescriptionAndDropsRelationsTheModelRemoved() {
        val row = ReaderReference("saved", "角色", description = "原简介")
        val link = ReferenceRelation("other", "朋友")
        val previous = row.copy(relations = listOf(link))
        val changes = AiReviewChanges()
        changes.record(previous, previous.copy(description = "我的简介"))
        val next = AiDraft(row, row, emptyList(), suggestedSummary = "新的建议")
        assertEquals(next.copy(after = row.copy(description = "我的简介")), changes.restore(next))
        changes.select(row.id, false)
        changes.select(row.id, true)
        assertTrue(changes.isSelected(row.id))
        assertEquals(next, AiReviewChanges().restore(next))
    }

    @Test fun previewRejectsInventedFieldsAndSavesOnlySelectedRelationships() {
        val extraction = scene.extract("```json\n$response\n```")
        assertEquals(2, extraction.skipped)
        val preview = referenceAiPreview(emptyList(), listOf(extraction, extraction))
        val (luna, evan) = preview.drafts
        assertEquals(2, preview.drafts.size)
        assertEquals(listOf("小露"), luna.after.aliases)
        assertEquals("露娜是医师。", luna.after.description)
        assertEquals(listOf(ReferenceRelation(evan.after.id, "哥哥")), luna.after.relations)
        assertTrue(evan.after.description.isEmpty() && evan.after.original.isEmpty())
        val empty = LibraryState()
        val only = empty.applyReferenceAi(book, timeline, emptyList(), listOf(luna))
        assertTrue(empty.readerReferences.isEmpty())
        val one = only.readerReferences.getValue(book.key).single()
        assertTrue(one.relations.isEmpty())
        assertEquals(one, ReferenceTimeline(toc, "early", 0).project(one))
        val all = empty.applyReferenceAi(book, timeline, emptyList(), preview.drafts)
        all.validateReferences()
        assertEquals(luna.after.relations, all.readerReferences.getValue(book.key).first().relations)
    }

    @Test fun repeatedCompletionUsesExistingIdsEvenWhenReturningToAnEarlierChapter() {
        val person = ReaderReference("p", "露娜", sinceChapter = "middle")
        val sibling = ReaderReference("h", "艾文", sinceChapter = "late", description = "自定义简介")
        val stored = listOf(person, sibling)
        val early = ReferenceTimeline(toc, "early", 0)
        val entries = stored.map(early::project)
        val extraction = scene.copy(targets = listOf(entries.first())).extract(response)
        val preview = referenceAiPreview(entries, listOf(extraction, extraction))
        val draft = preview.drafts.single()
        assertEquals("p", draft.after.id)
        assertEquals(listOf(ReferenceRelation("h", "哥哥")), draft.after.relations)
        val next = LibraryState(readerReferences = mapOf(book.key to stored))
            .applyReferenceAi(book, early, stored, preview.drafts).readerReferences.getValue(book.key)
        assertEquals(listOf("p", "h"), next.map { it.id })
        assertEquals(sibling, next.last())
        assertEquals("露娜是医师。", early.project(next.first()).description)
        assertEquals(next.map(early::project), next.map(timeline::project))
        assertTrue(referenceAiPreview(next.map(early::project), listOf(extraction)).drafts.isEmpty())
    }

    @Test fun editedDuplicateIsRejectedButUnrelatedLegacyDuplicatesDoNotBlockCompletion() {
        val twins = listOf(ReaderReference("a", "同名"), ReaderReference("b", "同名"))
        val draft = referenceAiPreview(twins, listOf(scene.extract(response))).drafts.first()
        val state = LibraryState(readerReferences = mapOf(book.key to twins))
        assertEquals(3, state.applyReferenceAi(book, timeline, twins, listOf(draft)).readerReferences.getValue(book.key).size)
        val renamed = draft.copy(after = draft.after.copy(name = "同名"))
        assertThrows(ReferenceAiError::class.java) { state.applyReferenceAi(book, timeline, twins, listOf(renamed)) }
    }

    @Test fun protectsManualFieldsUnseenQuotesLegacyVersionsAndStaleEdits() {
        val future = ReferenceQuote("late", "", 5, "不可见摘录")
        val old = ReaderReference(id = "one", name = "旅人", quotes = listOf(future))
        val stored = old.copy(revisions = mapOf("early" to old.profile(),
            "late" to old.copy(name = "露娜", description = "我的简介").profile()))
        val library = LibraryState(readerReferences = mapOf(book.key to listOf(stored)))
        val active = timeline.project(stored)
        val extraction = scene.copy(targets = listOf(active)).extract(response)
        val draft = referenceAiPreview(listOf(active), listOf(extraction)).drafts.single { it.before != null }
        assertEquals("我的简介", draft.after.description)
        assertEquals(listOf("小露"), draft.after.aliases)
        assertTrue(draft.after.quotes.isEmpty() && draft.after.revisions.isEmpty())
        val next = library.applyReferenceAi(book, timeline, listOf(stored), listOf(draft)).readerReferences.getValue(book.key).single()
        assertEquals(stored.revisions["early"], next.revisions["early"])
        assertEquals(listOf(future), next.quotes)
        assertEquals(draft.after.copy(relations = emptyList()), ReferenceTimeline(toc, "early", 0).project(next))
        assertEquals(listOf("小露"), timeline.project(next).aliases)
        assertThrows(ReferenceAiError::class.java) { library.applyReferenceAi(book, timeline, listOf(old), listOf(draft)) }
    }

    @Test fun ambiguousNamesAndMalformedRepliesCannotSilentlyMutateEntries() {
        val a = ReaderReference(id = "a", name = "露娜", original = "Luna")
        val b = ReaderReference(id = "b", name = "露娜", original = "Runa")
        val extraction = scene.copy(targets = listOf(a)).extract(response)
        assertTrue(referenceAiPreview(listOf(a,b), listOf(extraction)).drafts.isEmpty())
        val place = a.copy(kind = ReferenceKind.Place)
        assertTrue(referenceAiPreview(listOf(place), listOf(extraction)).drafts.isEmpty())
        assertThrows(ReferenceAiError::class.java) { scene.extract("""{"characters":[]}""") }
        assertThrows(ReferenceAiError::class.java) { scene.extract("不是 JSON") }
        assertTrue(scene.extract("""{"people":[]}""").findings.isEmpty())
    }

    @Test fun summariesCanParaphraseButMustHaveEvidenceAndOnlyKeepOneSentence() {
        val result = scene.extract("""{"people":[
            {"name":"露娜","description":"镇上行医的少女，也是艾文的妹妹。不要第二句话。","evidence":[1]},
            {"name":"艾文","description":"没有出处的简介","evidence":[4]}]}""")
        assertEquals("镇上行医的少女，也是艾文的妹妹。", result.findings.single().description)
        assertEquals(1, result.skipped)
    }

    @Test fun completionExpandsDirectRelationsIncludingOrganizationsButNeverOverwritesTheExistingDescription() {
        val person = ReaderReference(id = "p", name = "露娜", description = "手写资料")
        val text = "露娜加入了白塔。艾文是露娜的哥哥。路人从门口经过。"
        val batch = ReferenceAiBatch(listOf(AiPassage("本章", text)), listOf(person))
        val result = batch.extract("""{"people":[
          {"name":"露娜","description":"白塔的新成员。","evidence":[1],"relations":[
             {"target":"白塔","targetKind":"组织","label":"所属组织","quote":"露娜加入了白塔。"},
             {"target":"艾文","label":"哥哥"},{"target":"路人","label":"导师","quote":"露娜的导师是路人。"}]},
          {"name":"白塔","kind":"组织","description":"露娜加入的组织。","evidence":[1]},
          {"name":"路人","description":"无关人物。","evidence":[1]}]}""")
        val preview = referenceAiPreview(listOf(person), listOf(result))
        val luna = preview.drafts.single { !it.related }
        assertEquals("手写资料", luna.after.description)
        assertEquals("白塔的新成员。", luna.suggestedSummary)
        val neighbors = preview.drafts.filter { it.related }.associateBy { it.after.name }
        assertEquals(setOf("白塔", "艾文"), neighbors.keys)
        assertEquals(ReferenceKind.Group, neighbors.getValue("白塔").after.kind)
        assertEquals("露娜加入的组织。", neighbors.getValue("白塔").after.description)
        val selected = listOf(luna, neighbors.getValue("白塔"))
        val state = LibraryState(readerReferences = mapOf(book.key to listOf(person)))
            .applyReferenceAi(book, timeline, listOf(person), selected)
        state.validateReferences()
        val saved = state.readerReferences.getValue(book.key).single { it.id == "p" }
        assertEquals("所属组织", timeline.project(saved).relations.single().label)
        assertEquals(timeline.project(saved), ReferenceTimeline(toc, "early", 0).project(saved))
    }

    @Test fun existingUnselectedPeopleCanBeLinkedButTheirDetailsAreNotChanged() {
        val luna = ReaderReference(id = "luna", name = "露娜")
        val evan = ReaderReference(id = "evan", name = "艾文")
        val result = scene.copy(targets = listOf(luna)).extract(response.replace("艾文将成为国王。", "露娜的哥哥。"))
        val draft = referenceAiPreview(listOf(luna, evan), listOf(result)).drafts.single()
        assertEquals("luna", draft.after.id)
        assertEquals("evan", draft.after.relations.single().targetId)
    }

    @Test fun orderedFactsAreSynthesizedWithoutLeakingLocalFieldsOrReusingEvidenceIds() {
        val saved = ReaderReference("local-id", "露娜", aliases = listOf("私人别名"), description = "个人备注")
        val first = scene.extract("""{"people":[
          {"name":"露娜","aliases":["小露"],"facts":[{"text":"小镇的医师。","evidence":[1]},
            {"text":"错误出处。","evidence":[99]}],"relations":[{"label":"哥哥","target":"艾文"}]},
          {"name":"艾文","facts":[{"text":"露娜的哥哥。","evidence":[1]}]}]}""")
        val later = ReferenceAiBatch(listOf(AiPassage("私密章节名", "小露被派往港口照顾水手。")), listOf(saved))
        val request = later.payload(listOf(first))
        assertTrue("context" in request && "小镇的医师" in request && "小露" in request)
        assertTrue(listOf("私人别名","个人备注","local-id","私密章节名","错误出处","露娜的哥哥").none { it in request })
        val next = later.copy(targets = emptyList()).extract("""{"people":[
          {"name":"小露","facts":[{"text":"负责给港口的水手看病。","evidence":[1]}]},
          {"name":"艾文","facts":[{"text":"不能借用上一批证据。","evidence":[1]}]}]}""")
        assertEquals(1, next.skipped)
        val collected = mergeReferenceAi(listOf(saved), listOf(first, next), false)
        val group = collected.groups(3000).single()
        assertTrue(group.payload.indexOf("小镇的医师") in 0 until group.payload.indexOf("水手看病"))
        assertTrue(listOf("私人别名","个人备注","local-id","私密章节名","派往港口","错误出处").none { it in group.payload })
        val summary = group.parse("""{"profiles":[{"id":1,"description":"在港口照顾水手的小镇医师。","keep":[1]}]}""")
        val row = collected.preview(summary).drafts.single { it.before != null }
        assertEquals("个人备注", row.after.description)
        assertEquals("在港口照顾水手的小镇医师。", row.suggestedSummary)
        assertEquals("哥哥", row.after.relations.single().label)
        assertEquals(2, row.evidence.size)
        val without = group.parse("""{"profiles":[{"id":1,"description":"小镇的医师。","keep":[]}]}""")
        assertTrue(collected.preview(without).drafts.single { it.before != null }.after.relations.isEmpty())
        for(bad in listOf("""{"profiles":[]}""", """{"profiles":[{"id":1,"description":"新简介","keep":[9]}]}""",
            """{"profiles":[{"id":9,"description":"越界","keep":[]}]}""", "bad response")) {
            assertThrows(ReferenceAiError::class.java) { group.parse(bad) }
        }
    }

    @Test fun mainCharactersFilterBeforeSynthesisAndKeepRecurringCoreRoles() {
        val focus = scene.copy(mainOnly = true)
        assertTrue("只提取推动主线" in focus.instruction())
        val one = focus.extract("""{"people":[
          {"name":"露娜","importance":"主角","facts":[{"text":"在小镇行医。","evidence":[1]}]},
          {"name":"艾文","importance":"核心","evidence":[1]},
          {"name":"小露","importance":"路人","evidence":[1]}]}""")
        val empty = focus.extract("""{"people":[]}""")
        assertEquals(1, one.skipped)
        val filtered = mergeReferenceAi(emptyList(), listOf(one, empty, empty), true)
        assertEquals("露娜", filtered.preview().drafts.single().after.name)
        assertEquals(1, filtered.preview().filtered)
        assertTrue(filtered.groups(3000).isEmpty())
        val recurring = mergeReferenceAi(emptyList(), listOf(one, one, empty), true)
        assertEquals(2, recurring.preview().drafts.size)
        assertTrue(recurring.groups(3000).isEmpty())
        assertThrows(ReferenceAiError::class.java) { focus.extract(response) }
    }

    @Test fun chapterSamplingIsOptInAndKeepsOrderedWindowsAcrossTheWholeChapter() = runBlocking {
        val rows = (0..39).map { "第$it 行" + "文".repeat(250) }
        val at = window(*rows.toTypedArray()).copy(boundary = BookSearchBoundary("middle", 0, 0))
        val full = referenceAiPlan(at, settings, toc, 2..2, null, config, mainOnly = true) { error("只查本章") }
        val sample = referenceAiPlan(at, settings, toc, 2..2, null, config, mainOnly = true, sample = true) { error("只查本章") }
        assertEquals(rows, full.batches.flatMap { it.passages }.map { it.text })
        val sent = sample.batches.flatMap { it.passages }.map { it.text }
        assertEquals(rows.filter { it in sent }, sent)
        assertTrue(sent.containsAll(listOf(rows.first(), rows[20], rows.last())))
        assertTrue(sample.characters < full.characters / 2 && sample.batches.size < full.batches.size)
        assertEquals(full.characters - sample.characters, sample.sampledOut)
    }

    @Test fun summariesAreBoundedDeduplicatedAndKeepBothEndsOfLongHistories() {
        val many = (1..30).map { i -> scene.extract("""{"people":[
            {"name":"露娜","facts":[{"text":"履历第$i 项。","evidence":[1]}]}]}""") }
        val result = mergeReferenceAi(emptyList(), many, false)
        val group = result.groups(3000).single()
        assertTrue("履历第1 项。" in group.payload && "履历第30 项。" in group.payload)
        assertEquals(16, Regex("履历第").findAll(group.payload).count())
        assertEquals("履历第30 项。", result.preview().drafts.single().after.description)
    }
}
