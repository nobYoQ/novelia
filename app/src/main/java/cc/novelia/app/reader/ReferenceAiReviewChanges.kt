package cc.novelia.app.reader

import cc.novelia.app.data.model.ReaderReference
import cc.novelia.app.data.model.ReferenceKind
import cc.novelia.app.data.model.ReferenceRelation

/** 只记录本轮任务的人工选择。后续提取和汇总仍使用原始事实，不把本地编辑发给模型。 */
internal class AiReviewChanges {
    private val edits = mutableMapOf<String, Edit>()
    private val excluded = mutableSetOf<String>()

    fun isSelected(id: String) = id !in excluded

    fun select(id: String, selected: Boolean) {
        if(selected) excluded.remove(id) else excluded.add(id)
    }

    fun record(from: ReaderReference, to: ReaderReference) {
        require(from.id == to.id)
        if(from == to) return
        val edit = edits.getOrPut(from.id) { Edit() }
        if(from.name != to.name) edit.name = to.name
        if(from.kind != to.kind) edit.kind = to.kind
        if(from.original != to.original) edit.original = to.original
        if(from.description != to.description) edit.description = to.description
        if(from.aliases != to.aliases) {
            edit.removedAliases += (from.aliases - to.aliases.toSet()).map { it.lowercase() }
            edit.aliases = to.aliases
        }
        edit.removedRelations += from.relations - to.relations.toSet()
    }

    fun restore(draft: AiDraft): AiDraft {
        val row = draft.after
        val edit = edits[row.id] ?: return draft
        val aliases = edit.aliases?.let { kept ->
            (kept + row.aliases.filterNot { it.lowercase() in edit.removedAliases })
                .distinctBy { it.lowercase() }.take(24)
        } ?: row.aliases
        return draft.copy(after = row.copy(
            name = edit.name ?: row.name, kind = edit.kind ?: row.kind, original = edit.original ?: row.original,
            description = edit.description ?: row.description, aliases = aliases,
            relations = row.relations.filterNot { it in edit.removedRelations },
        ))
    }

    private class Edit {
        var name: String? = null
        var kind: ReferenceKind? = null
        var original: String? = null
        var description: String? = null
        var aliases: List<String>? = null
        val removedAliases = mutableSetOf<String>()
        val removedRelations = mutableSetOf<ReferenceRelation>()
    }
}
