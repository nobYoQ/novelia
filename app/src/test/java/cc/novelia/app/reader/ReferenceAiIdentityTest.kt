package cc.novelia.app.reader

import cc.novelia.app.data.model.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ReferenceAiIdentityTest {
    private val luna = ReaderReference("luna", "露娜")
    private val tower = ReaderReference("tower", "白塔", kind = ReferenceKind.Group)
    private val scene = ReferenceAiBatch(listOf(AiPassage("本章", "露娜加入了白塔。")), listOf(luna))

    @Test fun namesAliasesAndRelationTargetsUseTheSameWordBoundaries() {
        val batch = ReferenceAiBatch(listOf(AiPassage("本章", "Ann arrived."),
            AiPassage("本章", "Anna is Luna's sister. JoAnn greeted them.")), emptyList())
        val result = batch.extract("""{"people":[
            {"name":"Ann","facts":[{"text":"镇上的医师。","evidence":[2]}]},
            {"name":"Luna","aliases":["Ann","Lu"],"original":"Jo","evidence":[2],
             "relations":[{"target":"Ann","label":"sister"}]},
            {"name":"ANN","evidence":[1]}]}""")
        assertEquals(1, result.skipped)
        val first = result.findings.first()
        assertEquals("Luna", first.name)
        assertTrue(first.aliases.isEmpty() && first.original.isEmpty() && first.relations.isEmpty())
        assertEquals(listOf(batch.passages.first()), result.findings.last().evidence)
    }

    @Test fun aRejectedOrganizationCannotLinkToAnExistingPlaceWithTheSameName() {
        val place = tower.copy(kind = ReferenceKind.Place)
        val result = scene.extract("""{"people":[
            {"name":"露娜","description":"新入会的医师。","evidence":[1],
             "relations":[{"target":"白塔","targetKind":"组织","label":"所属组织","quote":"露娜加入了白塔。"}]},
            {"name":"白塔","kind":"组织","evidence":[1]}]}""")
        val row = mergeReferenceAi(listOf(luna, place), listOf(result), false).preview().drafts.single()
        assertEquals(luna.id, row.after.id)
        assertTrue(row.after.relations.isEmpty())
    }

    @Test fun legacyLinksWithNoKindCanStillReferToExistingOrganizations() {
        val result = scene.extract("""{"people":[{"name":"露娜","evidence":[1],
            "relations":[{"target":"白塔","label":"所属组织","quote":"露娜加入了白塔。"}]}]}""")
        val row = mergeReferenceAi(listOf(luna, tower), listOf(result), false).preview().drafts.single()
        assertEquals(listOf(ReferenceRelation(tower.id, "所属组织")), row.after.relations)
    }

    @Test fun copiedProfilesKeepLocalFieldsWithoutSendingPrivateContentOrReusingVolumeIds() {
        val original = ReaderReference(name = "露娜", original = "Luna", aliases = listOf("小露", "私人别称"),
            description = "手写的前卷简介。", inheritedFrom = "上一卷")
        val batch = ReferenceAiBatch(listOf(AiPassage("第 1 章", "小露又叫阿露，是镇上的医师。"),
            AiPassage("第 2 章", "小露在港口开设诊所。")), listOf(original))
        val result = batch.extract("""{"people":[{"name":"小露","aliases":["阿露"],"facts":[
            {"text":"镇上的医师。","evidence":[1]},{"text":"在港口开设诊所。","evidence":[2]}]}]}""")
        val merged = mergeReferenceAi(listOf(original), listOf(result), false)
        val draft = merged.preview().drafts.single()
        assertNull(draft.before)
        assertEquals(original, draft.inherited)
        assertTrue(draft.after.id.isNotBlank() && draft.after.inheritedFrom == null)
        assertEquals(original.name, draft.after.name)
        assertEquals(original.original, draft.after.original)
        assertEquals(original.aliases + "阿露", draft.after.aliases)
        assertEquals(original.description, draft.after.description)
        assertEquals("在港口开设诊所。", draft.suggestedSummary)
        assertTrue(draft.after.quotes.isEmpty() && draft.after.relations.isEmpty())
        val sent = batch.payload() + merged.groups(3000).single().payload
        for(local in listOf("Luna", "私人别称", "手写的前卷简介", "上一卷", draft.after.id)) assertFalse(local in sent)
        val book = BookRef("local", "volume2")
        val saved = LibraryState().applyReferenceAi(book, ReferenceTimeline(emptyList(), "first", 0), emptyList(), listOf(draft))
        assertEquals(draft.after, saved.readerReferences.getValue(book.key).single())
    }

    @Test fun repeatedFactsKeepTheirOwnEvidenceAndUseTheirLastOccurrenceForOrdering() {
        val first = AiPassage("第 1 章", "露娜是医师。")
        val second = AiPassage("第 1 章", "露娜在港口开设诊所。")
        val third = AiPassage("第 2 章", "露娜仍是医师。")
        val start = ReferenceAiBatch(listOf(first, second), emptyList()).extract("""{"people":[
            {"name":"露娜","facts":[{"text":"镇上的医师。","evidence":[1,1,99]},
             {"text":"在港口开设诊所。","evidence":[2]},{"text":"无效内容。","evidence":[8]}]}]}""")
        val end = ReferenceAiBatch(listOf(third), emptyList()).extract("""{"people":[
            {"name":"露娜","description":"镇上的医师。","evidence":[1]}]}""")
        val draft = mergeReferenceAi(emptyList(), listOf(start, end), false).preview().drafts.single()
        assertEquals(listOf(AiEvidenceFact("在港口开设诊所。", listOf(second)),
            AiEvidenceFact("镇上的医师。", listOf(first, third))), draft.factEvidence)
        assertEquals("镇上的医师。", draft.after.description)
    }

    @Test fun summaryOnlyOmitsNewLinksAndUnselectedPeopleEvenIfTheModelReturnsThem() {
        val saved = luna.copy(relations = listOf(ReferenceRelation("other", "导师")))
        val batch = scene.copy(targets = listOf(saved), summaryOnly = true)
        val example = batch.instruction().lineSequence().single { it.startsWith("{") }
        Json.parseToJsonElement(example)
        assertFalse("relations" in example)
        val result = batch.extract("""{"people":[
            {"name":"露娜","description":"新入会的医师。","evidence":[1],
             "relations":[{"target":"白塔","targetKind":"组织","label":"所属组织","quote":"露娜加入了白塔。"}]},
            {"name":"白塔","kind":"组织","evidence":[1]}]}""")
        assertEquals("露娜", result.findings.single().name)
        val row = mergeReferenceAi(listOf(saved), listOf(result), false).preview().drafts.single().after
        assertEquals("新入会的医师。", row.description)
        assertEquals(saved.relations, row.relations)
    }
}
