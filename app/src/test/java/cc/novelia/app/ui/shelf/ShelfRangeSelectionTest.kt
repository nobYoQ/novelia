package cc.novelia.app.ui.shelf

import org.junit.Assert.assertEquals
import org.junit.Test

class ShelfRangeSelectionTest {
    private val keys = listOf("a", "b", "c", "d", "e")
    @Test fun backtrackingRestoresTheOriginalChoicesOutsideTheNewRange() {
        val before = setOf("a", "e")
        assertEquals(setOf("a", "b", "c", "d", "e"), shelfRangeSelection(keys, before, "b", "d", true))
        assertEquals(setOf("a", "b", "e"), shelfRangeSelection(keys, before, "b", "b", true))
    }
    @Test fun draggingFromASelectedBookDeselectsAndSupportsReversingDirection() {
        val before = keys.toSet()
        assertEquals(setOf("a", "e"), shelfRangeSelection(keys, before, "b", "d", false))
        assertEquals(setOf("c", "d", "e"), shelfRangeSelection(keys, before, "b", "a", false))
    }
    @Test fun disappearingAnchorDoesNotSelectUnrelatedBooks() {
        assertEquals(setOf("a"), shelfRangeSelection(keys, setOf("a"), "removed", "e", true))
    }
    @Test fun dropGapFollowsTheInsertionSideAndVisibleRowBoundaries() {
        assertEquals(ShelfDropGap("c", "d", true), shelfDropGap(keys, "a", "c", 1))
        assertEquals(ShelfDropGap("b", "c", true), shelfDropGap(keys, "e", "c", 2))
        assertEquals(ShelfDropGap("b", "c", false), shelfDropGap(keys, "e", "c", 3))
        assertEquals(ShelfDropGap(null, "a", false), shelfDropGap(keys, "d", "a", 3))
        assertEquals(ShelfDropGap("e", null, true), shelfDropGap(keys, "b", "e", 1))
    }
    @Test fun dropGapClearsWhenThereIsNoValidMove() {
        assertEquals(null, shelfDropGap(keys, "a", "a", 1))
        assertEquals(null, shelfDropGap(keys, "removed", "c", 2))
        assertEquals(null, shelfDropGap(keys, "a", "removed", 2))
        assertEquals(null, shelfDropGap(keys, "a", null, 1))
    }
}
