package cc.novelia.app.ui.shelf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfBookChangeTest {
    private val all = listOf("a", "b", "c")

    @Test fun filteringAndClearingOnlyFadeAffectedBooks() {
        val library = all.toSet()
        val narrowed = shelfKeyChange(all, listOf("a", "c"), library, library)
        assertEquals(setOf("b"), narrowed.leaving)
        assertTrue(narrowed.removed.isEmpty())
        val clear = shelfKeyChange(listOf("a", "c"), all, library, library)
        assertEquals(setOf("b"), clear.entering)
        assertTrue(clear.added.isEmpty())
    }

    @Test fun undoAndRemovalRemainDistinctFromOtherFilterChanges() {
        val change = shelfKeyChange(all, listOf("b", "d", "e"), setOf("a", "b", "c", "d"), setOf("b", "c", "d", "e"))
        assertEquals(setOf("a", "c"), change.leaving)
        assertEquals(setOf("a"), change.removed)
        assertEquals(setOf("d", "e"), change.entering)
        assertEquals(setOf("e"), change.added)
        assertEquals(setOf("a"), shelfKeyChange(listOf("b"), all, setOf("b", "c"), all.toSet()).added)
    }

    @Test fun firstDisplayAndReorderingDoNotReplayEntranceButReturningFromDetailsCan() {
        val library = all.toSet()
        assertTrue(shelfKeyChange(all, all, null, library).added.isEmpty())
        val sorted = shelfKeyChange(all, all.reversed(), library, library)
        assertTrue(sorted.entering.isEmpty() && sorted.leaving.isEmpty())
        assertEquals(setOf("b"), shelfKeyChange(all, all, setOf("a", "c"), library).added)
    }

    @Test fun cloudRefreshOnlySlidesOutConfirmedRemovalsMissingFromTheResult() {
        val change = shelfKeyChange(all, listOf("b", "d"), null, null, setOf("a", "b"))
        assertEquals(setOf("a"), change.removed)
        assertTrue(change.added.isEmpty())
    }

    @Test fun folderDirectionFollowsUserOrderIncludingAllAndIgnoresRenames() {
        val order = listOf("default", "b", "a")
        assertEquals(1, shelfFolderDirection(null, "default", order))
        assertEquals(-1, shelfFolderDirection("b", null, order))
        assertEquals(1, shelfFolderDirection("b", "a", order))
        assertEquals(-1, shelfFolderDirection("a", "b", order))
        assertEquals(0, shelfFolderDirection("a", "a", order.reversed()))
        assertEquals(0, shelfFolderDirection("removed", null, order))
    }
}
