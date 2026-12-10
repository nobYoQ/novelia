package cc.novelia.app.ui.book

import cc.novelia.app.data.auth.SessionBinding
import cc.novelia.app.data.library.*
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.WebDetail
import cc.novelia.app.data.model.WenkuDetail
import cc.novelia.app.data.network.NoveliaApi
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.ui.navigation.AppController
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString

internal const val GLOSSARY_GUIDE = "https://forum.novelia.cc/p/66"
internal data class GlossarySnapshot(val title: String, val terms: Map<String, String>, val binding: SessionBinding?)

private fun BookRef.detailPath() = if (isWenku) "wenku/$id" else "novel/$key"

internal suspend fun NoveliaApi.readGlossary(book: BookRef, binding: SessionBinding?): GlossarySnapshot {
    require(book.isOnline)
    return if (book.isWenku) {
        val detail = get<WenkuDetail>(book.detailPath(), binding = binding)
        GlossarySnapshot(detail.titleZh.ifBlank { detail.title }, detail.glossary, binding)
    } else {
        val detail = get<WebDetail>(book.detailPath(), binding = binding)
        GlossarySnapshot(detail.title, detail.glossary, binding)
    }
}

internal suspend fun AppController.loadGlossary(book: BookRef): GlossarySnapshot {
    val state = store.state.value
    val known = state.personalGlossaries[book.key]
    val snapshot = api.readGlossary(book, session.capture())
    store.update { current ->
        if (current.personalGlossaries[book.key] != known) current
        else current.copy(personalGlossaries = current.personalGlossaries + (book.key to snapshot.terms))
    }
    return snapshot
}

// 同一进程的两个校对页面不能交错执行整表的读取和写入。
private val glossaryWrite = Mutex()

internal data class GlossarySubmission(val latest: GlossarySnapshot, val saved: Map<String, String>?)

internal suspend fun NoveliaApi.publishGlossary(book: BookRef, preview: GlossarySnapshot,
    selected: Map<String, GlossaryDraft>, checkSelection: () -> Unit): GlossarySubmission {
    val binding = requireNotNull(preview.binding)
    val latest = readGlossary(book, binding)
    checkSelection()
    val merged = reviewedGlossary(preview.terms, latest.terms, selected)
    if (merged != null && merged != latest.terms) {
        request("PUT", "${book.detailPath()}/glossary", appJson.encodeToString(merged), binding = binding)
    }
    return GlossarySubmission(latest, merged)
}

/** 返回新快照时必须重新校对；网络失败直接传播，保留全部候选。 */
internal suspend fun AppController.submitGlossary(book: BookRef, preview: GlossarySnapshot,
    selected: Map<String, GlossaryDraft>, fromLocal: Boolean): GlossarySnapshot? = glossaryWrite.withLock {
    require(store.recoveryIssue.value == null) { "请先恢复本地资料再保存词条" }
    require(book.isOnline)
    val binding = requireNotNull(preview.binding)
    session.ensureCurrent(binding)
    require(session.profile.value?.canEdit == true) { "当前账号没有原站编辑权限" }
    val result = api.publishGlossary(book, preview, selected) {
        if (fromLocal) {
            val local = store.state.value.localGlossary(book)
            require(selected.all { (key, term) -> local[key] == term }) { "本地术语表已改变，请重新核对" }
        }
        require(session.profile.value?.canEdit == true) { "当前账号没有原站编辑权限" }
    }
    val saved = result.saved ?: return@withLock result.latest
    store.updateAndFlush { state ->
        if (fromLocal) state.finishGlossaryReview(book, saved, selected)
        else {
            val legacy = state.glossaryDrafts[book.key].orEmpty()
            state.withGlossaryDrafts(book, legacy.filterNot { (key, term) -> term.translation == null && key in selected })
                .copy(personalGlossaries = state.personalGlossaries + (book.key to saved))
        }
    }
    null
}
