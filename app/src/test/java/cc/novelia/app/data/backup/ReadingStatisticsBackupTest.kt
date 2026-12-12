package cc.novelia.app.data.backup

import cc.novelia.app.data.model.*
import org.junit.Assert.*
import org.junit.Test

class ReadingStatisticsBackupTest {
    @Test fun restoresGoalsAndRemapsCompletionsWithoutAddingDuplicateDurations() {
        val date = "2026-10-30"
        val entry = ReadingTimeEntry("听书", 120_000, 90_000, listOf(0, 120_000, 0, 0))
        val incoming = LibraryState(readingStatistics = ReadingStatistics(
            days = mapOf(date to mapOf("local/old" to entry)), goalMinutes = 45,
            finished = mapOf(date to mapOf("local/other" to "读完的书"))))
        assertEquals(setOf("old", "other"), localDocumentIds(incoming))
        val imported = remapBackupLibrary(incoming, mapOf("old" to "new", "other" to "other2")) { null }
        val first = mergeLibraryBackup(LibraryState(), imported)
        assertEquals(45, first.readingStatistics.goalMinutes)
        assertEquals(mapOf("local/other2" to "读完的书"), first.readingStatistics.finished[date])
        assertEquals(entry, first.readingStatistics.days[date]?.get("local/new"))
        assertEquals(first, mergeLibraryBackup(first, imported))
        val old = ReadingStatistics(days = mapOf(date to mapOf("local/new" to ReadingTimeEntry("旧", entry.millis))))
        assertEquals(entry, old.mergeDays(first.readingStatistics).days[date]?.get("local/new"))
    }

    @Test fun restoresRemappedBooksAndRepeatedImportsKeepTheLargerTime() {
        val stats = ReadingStatistics(days = mapOf("2026-10-30" to mapOf("local/old" to ReadingTimeEntry("测试书籍", 120_000))))
        val incoming = LibraryState(readingStatistics = stats)
        assertEquals(setOf("old"), localDocumentIds(incoming))
        val remapped = remapBackupLibrary(incoming, mapOf("old" to "new")) { null }
        assertTrue("local/new" in remapped.readingStatistics.days.getValue("2026-10-30"))
        val first = mergeLibraryBackup(LibraryState(), remapped)
        val second = mergeLibraryBackup(first, remapped)
        assertEquals(120_000L, second.readingStatistics.totalMillis)
        assertEquals(first, second)
        assertEquals(1L, second.readingStatistics.revision)
    }
}
