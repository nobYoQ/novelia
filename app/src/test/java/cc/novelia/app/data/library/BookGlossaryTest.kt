package cc.novelia.app.data.library

import cc.novelia.app.data.model.*
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.ui.reader.glossaryPassage
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class BookGlossaryTest {
    private val book = BookRef("wenku", "example")
    private val term = "アルテ"
    private val edit = GlossaryDraft("阿尔蒂", true, "旧译")

    @Test fun offlineDraftsKeepUnknownBaseThroughEditingAndRestart() {
        val unknown = stageGlossaryTerm(emptyMap(), null, term, "")
        val edited = stageGlossaryTerm(mapOf(term to unknown), mapOf(term to "其他译名"), term, edit.translation)
        assertFalse(edited.baseKnown)
        assertEquals(GlossaryChange.Verify, edited.change("其他译名"))
        val state = LibraryState().withGlossaryDrafts(book, mapOf(term to edited))
        assertEquals(state, appJson.decodeFromString<LibraryState>(appJson.encodeToString(state)))
        assertTrue(appJson.decodeFromString<LibraryState>("{}").glossaryDrafts.isEmpty())
        val absent = stageGlossaryTerm(emptyMap(), emptyMap(), term, "阿尔蒂")
        assertTrue(absent.baseKnown)
        assertEquals(GlossaryChange.Add, absent.change(null))
        assertEquals(GlossaryChange.Conflict, absent.change("其他译名"))
    }

    @Test fun reviewMergesOnlyChosenEntriesAndCatchesConcurrentEditsAndDeletion() {
        val shown = mapOf(term to "旧译")
        val selected = mapOf(term to edit)
        assertEquals(GlossaryChange.Modify, edit.change("旧译"))
        val latest = shown + ("別名" to "他人新增")
        assertEquals(latest + (term to "阿尔蒂"), reviewedGlossary(shown, latest, selected))
        assertNull(reviewedGlossary(shown, latest + (term to "他人修改"), selected))
        assertNull(reviewedGlossary(shown, emptyMap(), selected))
        val conflict = latest + (term to "他人修改")
        assertEquals(latest + (term to "阿尔蒂"), reviewedGlossary(conflict, conflict, selected))
        val alreadySaved = latest + (term to "阿尔蒂")
        assertEquals(GlossaryChange.Same, edit.change("阿尔蒂"))
        assertEquals(alreadySaved, reviewedGlossary(shown, alreadySaved, selected))
        val deletion = edit.copy(translation = null)
        assertEquals(GlossaryChange.Delete, deletion.change("旧译"))
        assertEquals(mapOf("別名" to "他人新增"), reviewedGlossary(shown, latest, mapOf(term to deletion)))
    }

    @Test fun changesWhileSavingAndUnselectedCandidatesSurvive() {
        val queued = mapOf(term to edit, "後" to GlossaryDraft("", false, null))
        val state = LibraryState().withGlossaryDrafts(book, queued)
        val selected = mapOf(term to edit)
        val saved = mapOf(term to "阿尔蒂")
        val synced = state.finishGlossaryReview(book, saved, selected)
        val updated = edit.copy(base = saved.getValue(term))
        assertEquals(queued + (term to updated), synced.localGlossary(book))
        assertEquals(saved, synced.personalGlossaries[book.key])
        val newer = queued + (term to edit.copy(translation = "另一译名"))
        assertEquals(newer + (term to updated.copy(translation = "另一译名")),
            state.withGlossaryDrafts(book, newer).finishGlossaryReview(book, saved, selected).localGlossary(book))
    }

    @Test fun directoryIncludesEmptyTablesAndPrivateLegacyBooksButExcludesPublicSnapshotsAndDeletions() {
        val personal = BookRef("local", "personal")
        val other = BookRef("local", "empty")
        val cache = BookRef("wenku", "cached")
        val state = LibraryState(personalGlossaries = mapOf(personal.key to mapOf(term to "旧译"), cache.key to mapOf(term to "公共译名")),
            glossaryDrafts = mapOf(book.key to mapOf(term to edit), cache.key to mapOf(term to edit.copy(translation = null))))
            .saveLocalGlossary(other, emptyMap(), "空表")
        assertEquals(setOf(personal, other, book), state.localGlossaryBooks().toSet())
        assertEquals("空表", state.glossaryTitle(other))
        assertEquals("旧译", state.localGlossary(personal)[term]?.translation)
        val removed = state.saveLocalGlossary(book, emptyMap(), "本书")
        assertTrue(book in removed.localGlossaryBooks())
        assertTrue(removed.localGlossary(book).isEmpty())
        assertNull(removed.glossaryDrafts[book.key])
    }

    @Test fun publicEntriesRequireASingleTermAndRealTranslationWhileHonorificsOnlyWarn() {
        for (value in listOf("", "#女性", "阿尔蒂\n附注", "译名\u2028附注")) {
            assertNotNull(glossaryEntryError(term, edit.copy(translation = value)))
        }
        assertNotNull(glossaryEntryError("二\n行", edit))
        assertNull(glossaryEntryError(term, edit.copy(translation = "阿尔蒂 #女性")))
        assertNotNull(glossaryReviewHint("アルテさん"))
        assertNotNull(glossaryReviewHint("春"))
        assertNull(glossaryEntryError("春", edit))
        assertThrows(IllegalArgumentException::class.java) { reviewedGlossary(emptyMap(), emptyMap(), mapOf(term to edit.copy(translation = ""))) }
    }

    @Test fun volumesShareOnlyAnUnambiguousSourceAndTranslationsUseOriginalPassage() {
        val file = BookRef("local", "file")
        val volume = DownloadedBookLink("1", file, book)
        val state = LibraryState(downloadLinks = listOf(volume))
        assertEquals(book, state.glossaryOwner(file))
        assertEquals(file, LibraryState().glossaryOwner(file))
        assertEquals(file, state.copy(downloadLinks = listOf(volume, volume.copy(sourceBook = BookRef("wenku", "other")))).glossaryOwner(file))
        val content = LocalReadingContent(groups = listOf(LocalBilingualGroup(listOf(1), listOf(listOf(0)))))
        val chapter = Chapter(paragraphs = listOf("译文", "原詞"), localContent = content)
        assertEquals("原詞", glossaryPassage(chapter, 0)?.text)
        assertEquals(true, glossaryPassage(chapter, 0)?.identifiedOriginal)
        val mono = chapter.copy(localContent = LocalReadingContent())
        assertEquals(false, glossaryPassage(mono, 0)?.identifiedOriginal)
        assertEquals(true, glossaryPassage(mono.copy(originalDownload = true), 0)?.identifiedOriginal)
    }
}
