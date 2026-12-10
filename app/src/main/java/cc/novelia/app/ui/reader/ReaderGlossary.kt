package cc.novelia.app.ui.reader

import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.library.*
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.Chapter
import cc.novelia.app.data.model.FontLanguage
import cc.novelia.app.data.model.WEB_ILLUSTRATION_PREFIX
import cc.novelia.app.data.model.localImageId
import cc.novelia.app.reader.*
import cc.novelia.app.ui.book.GlossaryTermDialog
import cc.novelia.app.ui.book.openLocalGlossary
import cc.novelia.app.ui.navigation.AppController

internal data class GlossaryPassage(val text: String, val identifiedOriginal: Boolean)

internal fun glossaryPassage(chapter: Chapter, index: Int): GlossaryPassage? {
    val group = validLocalGroups(chapter).find { it.startIndex() == index }
    if (group != null) return GlossaryPassage(group.original.joinToString("\n") { chapter.paragraphs[it] }, true)
    val text = chapter.paragraphs.getOrNull(index)?.trim()?.takeIf(String::isNotBlank) ?: return null
    if (text.startsWith(WEB_ILLUSTRATION_PREFIX) || text.localImageId() != null) return null
    val content = chapter.localContent
    return GlossaryPassage(text, content == null || chapter.originalDownload || content.languages[index] == FontLanguage.Japanese)
}

internal fun AppController.addReaderTerm(owner: BookRef, title: String, source: String, target: String?, done: () -> Unit) {
    action {
        require(store.recoveryIssue.value == null) { "请先恢复本地资料再添加词条" }
        var alreadyPresent = false
        store.updateAndFlush { state ->
            val entries = state.localGlossary(owner)
            alreadyPresent = source in entries
            if (alreadyPresent && target == null) state else {
                val prior = state.personalGlossaries[owner.key].takeIf { owner.isOnline }
                val term = stageGlossaryTerm(entries, prior, source, target.orEmpty())
                state.saveLocalGlossary(owner, entries + (source to term), title)
            }
        }
        done()
        message(if (alreadyPresent && target == null) "本地术语表已有「$source」" else "已保存至本地术语表", "查看") {
            openLocalGlossary(owner, title)
        }
    }
}

/** 从译文或经过替换的正文发起时，读者在原始段落中确定词条。 */
@Composable internal fun ReaderGlossaryDialog(c: AppController, owner: BookRef, title: String, passage: GlossaryPassage,
    initialTarget: String, onDismiss: () -> Unit, onAdded: () -> Unit) {
    val state by c.store.state.collectAsStateWithLifecycle()
    GlossaryTermDialog("", initialTarget, state.localGlossary(owner), null, title,
        onDismiss, onSave = { source, target -> c.addReaderTerm(owner, title, source, target, onAdded) },
        originalParagraph = passage.text)
}
