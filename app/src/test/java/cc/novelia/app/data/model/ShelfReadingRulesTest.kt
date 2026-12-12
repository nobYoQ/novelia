package cc.novelia.app.data.model

import cc.novelia.app.data.backup.mergeLibraryBackup
import cc.novelia.app.data.library.*
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.updates.BookUpdateInfo
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class ShelfReadingRulesTest {
    private val book = SavedBook(BookCard(BookRef("local", "one"), "旅人", total = 10))
    private val key = book.book.ref.key
    private val today = LocalDate.of(2026, 12, 12)
    private fun date(daysAgo: Long) = today.minusDays(daysAgo).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    @Test fun defaultsRespectExistingFiltersAndDoNotReturnAfterDeletionOrRestore() {
        val custom = SavedShelfFilter("一直在读", LocalShelfFilter(status = "在读"))
        val other = SavedShelfFilter("快读完了", LocalShelfFilter(status = "读完"))
        var state = LibraryState(savedShelfFilters = listOf(custom, other)).withCommonShelfFilters()
        assertEquals(listOf(custom, other), state.savedShelfFilters.take(2))
        state.savedShelfFilters.requireValidShelfFilters()
        assertEquals(state, state.withCommonShelfFilters())
        for(item in state.savedShelfFilters) state = state.changeShelfFilter(item, null)
        val backup = appJson.decodeFromString<SettingsBackup>(appJson.encodeToString(state.settingsBackup()))
        assertTrue(backup.applyTo(LibraryState()).withCommonShelfFilters().savedShelfFilters.isEmpty())
        val withCloud = state.withCommonShelfFilters("a")
        val empty = withCloud.savedShelfFilters.fold(withCloud) { s, item -> s.changeShelfFilter(item, null) }
        val restored = mergeLibraryBackup(LibraryState(), empty).withCommonShelfFilters().withCommonShelfFilters("a")
        assertTrue(restored.savedShelfFilters.isEmpty())
        assertTrue(restored.withCommonShelfFilters("b").savedShelfFilters.all { (it.conditions as CloudShelfFilter).account == "b" })
    }

    @Test fun boundsAreInclusiveAndInvalidBackupsFail() {
        val rules = ShelfReadingRules(45, 75, period = ShelfReadPeriod.Week, pinned = true, notes = true, updates = true)
        val filter = SavedShelfFilter("进度", LocalShelfFilter(reading = rules))
        val encoded = appJson.encodeToString(LibraryState(savedShelfFilters = listOf(filter)).settingsBackup())
        val decoded = appJson.decodeFromString<SettingsBackup>(encoded)
        decoded.requireValid()
        assertEquals(listOf(filter), decoded.applyTo(LibraryState()).savedShelfFilters)
        for(invalid in listOf(rules.copy(maximum = 30), rules.copy(minimum = -1), rules.copy(maximum = 101), rules.copy(unknownOnly = true))) {
            assertThrows(IllegalArgumentException::class.java) { filter.copy(conditions = LocalShelfFilter(reading = invalid)).requireValid() }
        }
        val position = Position("c", index = 6, chapterIndex = 4, paragraphCount = 10, chapterCount = 10, updatedAt = date(6))
        val state = LibraryState(positions = mapOf(key to position), notes = listOf(Note("n", key, "c", 1, "", "")),
            bookUpdates = mapOf(key to BookUpdateInfo(newChapters = 1)))
        val index = ShelfReadingIndex(state, null, today, ZoneOffset.UTC)
        assertTrue(index.matches(book.copy(pinned = true), rules))
        assertFalse(index.matches(book, rules))
        assertTrue(index.matches(book, ShelfReadingRules(45, 45)))
        assertFalse(index.matches(book, ShelfReadingRules(46, 99)))
        assertFalse(index.matches(book, ShelfReadingRules(0, 44)))
    }

    @Test fun progressSeparatesZeroUnknownAndOtherAccounts() {
        val web = book.copy(book = book.book.copy(ref = BookRef("syosetu", "a"), cloudReading =
            CloudReadingProgress("me", chapterId = "c", chapterIndex = 7, chapterCount = 10, chapterResolved = true)))
        val own = ShelfReadingIndex(LibraryState(), "me")
        assertTrue(own.matches(web, ShelfReadingRules(80, 99)))
        val other = ShelfReadingIndex(LibraryState(), "another")
        assertFalse(other.matches(web, ShelfReadingRules(0, 100)))
        assertTrue(other.matches(web, ShelfReadingRules(unknownOnly = true)))
        assertTrue(other.matches(book, ShelfReadingRules(0, 0)))
        assertTrue(other.matches(book.copy(status = "读完"), ShelfReadingRules(100, 100)))
        val unknown = ShelfReadingIndex(LibraryState(positions = mapOf(key to Position("c"))), null)
        assertFalse(unknown.matches(book, ShelfReadingRules(0, 0)))
        assertTrue(unknown.matches(book, ShelfReadingRules(unknownOnly = true)))
    }

    @Test fun lastReadUsesCalendarDaysAndNeverFallsBackToDateAdded() {
        fun matches(age: Long?, period: ShelfReadPeriod): Boolean {
            val positions = if(age == null) emptyMap() else mapOf(key to Position("c", updatedAt = date(age)))
            return ShelfReadingIndex(LibraryState(positions = positions), null, today, ZoneOffset.UTC)
                .matches(book, ShelfReadingRules(period = period))
        }
        assertTrue(matches(6, ShelfReadPeriod.Week))
        assertFalse(matches(7, ShelfReadPeriod.Week))
        assertTrue(matches(29, ShelfReadPeriod.Month))
        assertFalse(matches(30, ShelfReadPeriod.Month))
        assertTrue(matches(30, ShelfReadPeriod.Earlier))
        assertFalse(matches(null, ShelfReadPeriod.Earlier))
        assertFalse(matches(-1, ShelfReadPeriod.Week))
    }

    @Test fun aMatchingVolumeKeepsItsParentAsContextAndCountsAgree() {
        val parent = SavedBook(BookCard(BookRef("local-series","s"), "旅人总集"))
        val volume = book.copy(parentWenkuKey = parent.book.ref.key)
        val other = volume.copy(book = book.book.copy(ref = BookRef("local", "other")))
        val state = LibraryState(books = listOf(parent, volume, other), positions = mapOf(key to Position("c", chapterIndex = 4)))
        val index = ShelfVolumeIndex(state.books)
        val rules = ShelfReadingRules(50, 50)
        val matches = state.matchingShelfGroups(index, false, "全部", "旅人总集", ShelfBookType.All, "全部", rules).toList()
        val groups = state.shelfGroups(index, false, "全部", "旅人总集", 0, ShelfBookType.All, "全部", rules)
        assertEquals(matches, groups)
        assertFalse(groups.single().matchesFilters)
        assertEquals(listOf(volume), groups.single().volumes)
        assertEquals(volume, state.shelfGroups(index, true, "全部", "", 0, ShelfBookType.All, "全部", rules).single().saved)
    }
}
