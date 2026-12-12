package cc.novelia.app.data.model

import cc.novelia.app.data.library.*
import cc.novelia.app.data.storage.appJson
import cc.novelia.app.data.updates.withSavedBook
import cc.novelia.app.reader.ReadingSessionClock
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class ReadingInsightsTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val date = LocalDate.of(2024, 2, 29)
    private val ref = BookRef("local", "one")
    private val book = BookCard(ref, "月光", total = 1)
    private fun stamp(hour: Int) = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun clockAttributesTheElapsedIntervalToThePreviousMode() {
        val clock = ReadingSessionClock()
        clock.update(0, 0, true, automatic = true)
        val read = requireNotNull(clock.update(500_000, 500_000, true, listening = true))
        assertFalse(read.listening)
        assertEquals(500_000L, read.millis)
        val listen = requireNotNull(clock.update(900_000, 900_000, true, interacted = true))
        assertTrue(listen.listening)
        assertEquals(400_000L, listen.millis)
        assertFalse(requireNotNull(clock.update(905_000, 905_000, false)).listening)
        assertNull(clock.update(999_000, 999_000, false, listening = true))
    }

    @Test fun newEntriesSplitAtSixHourBoundariesAndMidnightWithoutClassifyingLegacyTime() {
        val old = appJson.decodeFromString<ReadingStatistics>(
            """{"days":{"2024-02-29":{"local/one":{"title":"月光","millis":60000}}}}""")
        val state = LibraryState(readingStatistics = old.withGoal(2))
            .withReadingTime(ref.key, book.title, stamp(6) - 30_000, 90_000, 0, zone, listening = true)
            .withReadingTime(ref.key, book.title, stamp(0) - 15_000, 30_000, 0, zone)
        val stats = state.readingStatistics
        stats.requireValid()
        assertEquals(stats, appJson.decodeFromString<ReadingStatistics>(appJson.encodeToString(stats)))
        val all = ReadingReport(stats, null)
        assertEquals(listOf(45_000L, 60_000L, 0L, 15_000L), all.periods)
        assertEquals(90_000L, all.listeningMillis)
        assertEquals(30_000L, all.readingMillis)
        assertEquals(60_000L, all.unknownMillis)
        assertEquals(180_000L, all.totalMillis)
        assertEquals(165_000L, all.day(date).totalMillis)
        assertTrue(all.metGoal(120_000L))
        assertFalse(all.metGoal(119_999L))
        assertFalse(ReadingReport(stats, ref.key).metGoal(120_000L))
        assertEquals(2, stats.cleared().goalMinutes)
        assertEquals(0, stats.withGoal(0).goalMinutes)
    }

    @Test fun weekComparisonUsesMondayAndTheSameElapsedWeekdaysAcrossNewYear() {
        val today = LocalDate.parse("2025-01-01")
        val minutes = mapOf("2024-12-23" to 4, "2024-12-25" to 6, "2024-12-26" to 70,
            "2024-12-30" to 5, "2024-12-31" to 5, "2025-01-01" to 5, "2025-01-02" to 99)
        val report = ReadingReport(ReadingStatistics(days = minutes.mapValues {
            mapOf(ref.key to ReadingTimeEntry(book.title, it.value * 60_000L))
        }), null)
        assertEquals(900_000L, report.week(today))
        assertEquals(50L, report.weekChangePercent(today))
        assertNull(report.weekChangePercent(today.minusWeeks(1)))
        assertEquals(300_000L, report.year(2025, today).totalMillis)
        assertEquals(90L * 60_000L, report.year(2024, today).totalMillis)
        assertEquals(2, report.year(2024, today).longestStreak())
        assertEquals(3, report.streak(today))
    }

    @Test fun completionEventsOnlyFollowActualStatusTransitionsAndRespectPrivacy() {
        val initial = LibraryState().withSavedBook(book)
        val position = Position("end", chapterIndex = 0, chapterCount = 1, paragraphCount = 2)
        fun LibraryState.finish() = withReadingActivity(ref, readingStatusToken(ref)!!, position, true, true)
        val auto = initial.finish()
        assertEquals(mapOf(ref.key to book.title), auto.readingStatistics.finished.values.single())
        val manual = initial.withManualReadingStatus(setOf(ref.key), "读完")
        assertEquals(auto.readingStatistics.finished, manual.readingStatistics.finished)
        val cleared = manual.copy(readingStatistics = manual.readingStatistics.cleared())
        assertTrue(cleared.withManualReadingStatus(setOf(ref.key), "读完").readingStatistics.finished.isEmpty())
        assertTrue(initial.copy(historyPaused = true).finish().readingStatistics.finished.isEmpty())
        assertTrue(initial.copy(readingStatistics = ReadingStatistics(enabled = false))
            .withManualReadingStatus(setOf(ref.key), "读完").readingStatistics.finished.isEmpty())
        assertTrue(initial.withReadingActivity(ref, initial.readingStatusToken(ref)!!, position, true, false)
            .readingStatistics.finished.isEmpty())
    }

    @Test fun monthlyAndAnnualFinishesDeduplicateEachBookAndDoNotInventTime() {
        val other = BookCard(BookRef("local", "two"), "星光")
        val stats = LibraryState().recordFinished(listOf(book), date.minusDays(3))
            .recordFinished(listOf(book, other), date).readingStatistics
        val report = ReadingReport(stats, null)
        assertEquals(2, report.completed(YearMonth.from(date)).size)
        assertEquals(1, ReadingReport(stats, ref.key).day(date).finished.size)
        assertEquals(0L, report.totalMillis)
        assertEquals(0, report.streak(date))
        assertEquals(0, report.year(2023, date).finished.size)
        assertTrue(stats.cleared().finished.isEmpty())
        assertEquals(stats, stats.mergeDays(stats))
    }

    @Test fun inconsistentDetailsAndUnsafeGoalsAreRejected() {
        fun invalid(entry: ReadingTimeEntry) {
            assertThrows(IllegalArgumentException::class.java) {
                ReadingStatistics(days = mapOf(date.toString() to mapOf(ref.key to entry))).requireValid()
            }
        }
        invalid(ReadingTimeEntry("x", 100, 1))
        invalid(ReadingTimeEntry("x", 100, 0, listOf(101, 0, 0, 0)))
        invalid(ReadingTimeEntry("x", 100, 0, listOf(60, 60, 0, 0)))
        invalid(ReadingTimeEntry("x", 100, 0, listOf(-5, 0, 0, 0)))
        assertThrows(IllegalArgumentException::class.java) { ReadingStatistics(goalMinutes = 1441).requireValid() }
    }
}
