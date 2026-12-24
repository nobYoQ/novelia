package cc.novelia.app.reader

import cc.novelia.app.data.model.ReaderReference
import cc.novelia.app.data.referenceai.ReferenceAiError

/** 本地审核期间可能在别处编辑词条。只把用户实际采用的改动叠到最新资料上。 */
internal fun rebaseReferenceAi(
    timeline: ReferenceTimeline, snapshot: List<ReaderReference>, current: List<ReaderReference>, drafts: List<AiDraft>,
): List<AiDraft> {
    if(current == snapshot) return drafts
    val old = snapshot.associateBy { it.id }
    val latest = current.associateBy { it.id }
    val addedNames = mutableSetOf<String>()
    for(row in current) {
        val previous = old[row.id]
        if(previous == row) continue
        val known = previous?.let(timeline::latest)?.names.orEmpty().mapTo(hashSetOf()) { it.lowercase() }
        for(name in timeline.latest(row).names) if(name.lowercase() !in known) addedNames.add(name.lowercase())
    }
    return drafts.map { draft ->
        val base = draft.before
        val edit = draft.after
        fun conflict(field: String): Nothing = throw ReferenceAiError(
            "「${edit.name}」的${field}已变化，请取消该项改动后保存其余资料")
        val newRelations = edit.relations - base?.relations.orEmpty().toSet()
        for(link in newRelations) {
            val target = old[link.targetId]?.let(timeline::latest) ?: continue
            val now = latest[link.targetId]?.let(timeline::latest) ?: conflict("关系对象")
            if(target.names != now.names || target.kind != now.kind) conflict("关系对象")
        }
        if((edit.names - base?.names.orEmpty().toSet()).any { it.lowercase() in addedNames }) conflict("名称或别名")
        if(base == null) {
            if(edit.id in latest) conflict("标识")
            return@map draft
        }
        val now = latest[edit.id]?.let(timeline::project) ?: conflict("原词条")
        if(now == base) return@map draft
        if(now.name != base.name || now.kind != base.kind) conflict("名称或分类")
        fun <T> field(label: String, before: T, proposed: T, actual: T): T = when {
            before == proposed -> actual
            before == actual || proposed == actual -> proposed
            else -> conflict(label)
        }
        val row = now.copy(
            original = field("原名", base.original, edit.original, now.original),
            description = field("简介", base.description, edit.description, now.description),
            aliases = field("别名", base.aliases, edit.aliases, now.aliases),
            relations = (now.relations + newRelations).distinct(),
        )
        if(row.relations.size > 50) conflict("关系数量")
        draft.copy(before = now, after = row)
    }
}
