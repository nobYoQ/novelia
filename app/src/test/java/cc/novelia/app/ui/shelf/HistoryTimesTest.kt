package cc.novelia.app.ui.shelf

import cc.novelia.app.data.model.BookCard
import cc.novelia.app.data.model.BookRef
import cc.novelia.app.data.model.CloudReadingProgress
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class HistoryTimesTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 1, 1)
    private val dates = HistoryCalendar(zone, today)
    private val midnight = today.atStartOfDay(zone).toEpochSecond()

    @Test fun midnightAndYearBoundaryUseTheDevicesCalendar() {
        assertEquals(HistoryTimes("今天", "00:00", "00:01", true),
            dates.times(midnight, midnight + 60, null, first = true))
        assertEquals(HistoryTimes("昨天", "23:59", "今天 00:00", true),
            dates.times(midnight - 1, midnight, midnight, first = false))
        assertEquals(HistoryTimes(null, "23:58", "23:56", false),
            dates.times(midnight - 120, midnight - 240, midnight - 1, first = false))
        assertEquals("2025年12月30日", dates.times(midnight - 86401, null, midnight - 1, false).heading)
    }

    @Test fun consecutiveUnknownTimesHaveOneHeadingAndNoInventedClock() {
        assertEquals(HistoryTimes("时间未知", null, null, false), dates.times(null, 0, null, true))
        assertEquals(HistoryTimes(null, null, "今天 00:00", false), dates.times(0, midnight, null, false))
        assertEquals("时间未知", dates.times(Long.MAX_VALUE, null, midnight, false).heading)
        assertEquals("今天", dates.times(midnight, null, null, false).heading)
    }

    @Test fun cloudRowsOnlyRecoverChapterAndTimeFromTheSameAccount() {
        val source = BookCard(BookRef("syosetu", "novel"), "云端记录")
        val known = CloudReadingProgress("reader", midnight, "one", chapterResolved = true, chapterTitle = "归途")
        val saved = source.copy(cloudReading = known, updateAt = midnight + 30)
        val recovered = cloudHistoryRecord(source, null, saved, "reader")
        assertEquals("归途", recovered.chapterTitle)
        assertEquals(midnight, recovered.readSeconds)
        assertEquals(midnight + 30, recovered.book.updateAt)
        val other = cloudHistoryRecord(source, null, saved, "other")
        assertNull(other.readSeconds)
        assertNull(other.chapterId)
        val recent = source.copy(cloudReading = CloudReadingProgress("reader", midnight + 60))
        val fresh = cloudHistoryRecord(recent, null, saved, "reader")
        assertEquals(midnight + 60, fresh.readSeconds)
        assertNull(fresh.chapterTitle)
    }
}
