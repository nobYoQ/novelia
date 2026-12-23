package cc.novelia.app.ui.book

import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.data.model.WenkuVolume
import cc.novelia.app.data.storage.appJson
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

private const val EDIT_BASE = "_editBase"
private data class EditField(val key: String, val label: String, val display: (WenkuDetail) -> String)
private val fields = listOf(
    EditField("title", "原文标题") { it.title },
    EditField("titleZh", "中文标题") { it.titleZh },
    EditField("cover", "封面") { it.cover.orEmpty() },
    EditField("authors", "作者") { it.authors.joinToString("、") },
    EditField("artists", "插画师") { it.artists.joinToString("、") },
    EditField("keywords", "标签") { it.keywords.joinToString("、") },
    EditField("level", "作品分类") { it.level },
    EditField("introduction", "简介") { it.introduction },
    EditField("volumes", "出版分卷") { it.volumes.joinToString("\n", transform = WenkuVolume::summaryForEdit) },
)

private fun WenkuVolume.summaryForEdit(): String {
    val date = publishAt?.let { seconds ->
        runCatching { java.time.Instant.ofEpochSecond(seconds).atOffset(java.time.ZoneOffset.UTC).toLocalDate().toString() }
            .getOrDefault(seconds.toString())
    }
    return listOfNotNull(asin, title, titleZh, publisher, imprint, date, cover, coverHires)
        .filter(String::isNotBlank).joinToString(" · ")
}

/** 与编辑控件使用相同的空白处理，访问量、收藏等只读字段不参与草稿比较。 */
internal fun WenkuDetail.editorValues(): WenkuDetail {
    fun List<String>.clean() = flatMap { it.lines() }.map(String::trim).filter(String::isNotBlank)
    return WenkuDetail(title = title.trim(), titleZh = titleZh.trim(), cover = cover?.trim()?.ifBlank { null },
        authors = authors.clean(), artists = artists.clean(), keywords = keywords.clean(), level = level,
        introduction = introduction.trim(), volumes = volumes)
}

// 保留原有顶层字段，旧客户端仍能读取正文。基线只存入本地草稿，不进入请求。
internal fun WenkuDetail.draftSnapshot(base: WenkuDetail?): String =
    if(base == null) appJson.encodeToString(this)
    else JsonObject(editablePayload() + (EDIT_BASE to base.editablePayload())).toString()

internal data class WenkuConflict(val label: String, val local: String, val remote: String)
internal data class WenkuDraft(val form: WenkuDetail, val conflicts: List<WenkuConflict> = emptyList(), val legacy: Boolean = false)

internal fun restoreWenkuDraft(saved: String?, server: WenkuDetail, creating: Boolean): WenkuDraft {
    if(saved == null) return WenkuDraft(server)
    val raw = runCatching { appJson.parseToJsonElement(saved) as JsonObject }.getOrNull() ?: return WenkuDraft(server)
    val form = runCatching { appJson.decodeFromJsonElement<WenkuDetail>(raw).editorValues() }.getOrNull()
        ?: return WenkuDraft(server)
    if(creating || form == server) return WenkuDraft(form)
    val base = raw[EDIT_BASE] as? JsonObject
    val local = form.editablePayload()
    val remote = server.editablePayload()
    val conflicts = mutableListOf<WenkuConflict>()
    val merged = remote.toMutableMap()
    for((field, label, display) in fields) {
        if(local[field] == remote[field] || (base != null && local[field] == base[field])) continue
        if(base == null || remote[field] != base[field]) conflicts += WenkuConflict(label, display(form), display(server))
        val value = local[field]
        if(value == null) merged.remove(field) else merged[field] = value
    }
    return WenkuDraft(appJson.decodeFromJsonElement<WenkuDetail>(JsonObject(merged)), conflicts, legacy = base == null)
}
