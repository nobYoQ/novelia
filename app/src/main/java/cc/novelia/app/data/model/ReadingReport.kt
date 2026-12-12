package cc.novelia.app.data.model

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToLong

internal const val READING_RANK_LIMIT = 5

internal data class FinishedBook(val date: LocalDate, val key: String, val title: String)

internal class ReadingReport(
    private val stats: ReadingStatistics,
    private val bookKey: String?,
    private val range: ClosedRange<LocalDate>? = null,
) {
    val goalMinutes = if(bookKey == null) stats.goalMinutes else 0
    val goalMillis = goalMinutes * 60_000L
    val finished = stats.finished.flatMap { (stamp, books) ->
        val date = LocalDate.parse(stamp)
        if(range != null && date !in range) emptyList() else books.mapNotNull { (key, title) ->
            if(bookKey == null || key == bookKey) FinishedBook(date, key, title) else null
        }
    }.sortedByDescending { it.date }
    val finishedDays = finished.mapTo(hashSetOf()) { it.date }
    val periods: List<Long>
    val listeningMillis: Long
    val classifiedMillis get() = periods.sum()
    val readingMillis get() = classifiedMillis - listeningMillis
    val unknownMillis get() = totalMillis - classifiedMillis
    val daily: Map<LocalDate, Long>
    val books: List<Map.Entry<String, ReadingTimeEntry>>
    val totalMillis: Long
    val activeDayAverage: Long get() = if(daily.isEmpty()) 0 else totalMillis / daily.size

    init {
        val totals = mutableMapOf<String, ReadingTimeEntry>()
        val buckets = MutableList(4) { 0L }
        var listening = 0L
        daily = buildMap {
            for((day, entries) in stats.days.toSortedMap()) {
                val date = LocalDate.parse(day)
                if(range != null && date !in range) continue
                var duration = 0L
                for((key, entry) in entries) {
                    if(bookKey != null && key != bookKey) continue
                    duration += entry.millis
                    listening += entry.listeningMillis
                    entry.periods.forEachIndexed { index, value -> buckets[index] += value }
                    val prior = totals[key]
                    totals[key] = if(prior == null) entry else ReadingTimeEntry(entry.title, prior.millis + entry.millis,
                        prior.listeningMillis + entry.listeningMillis, if(prior.periods.isEmpty() && entry.periods.isEmpty()) emptyList()
                        else List(4) { (prior.periods.getOrNull(it) ?: 0L) + (entry.periods.getOrNull(it) ?: 0L) })
                }
                if(duration > 0) put(date, duration)
            }
        }
        books = totals.entries.sortedWith(compareByDescending<Map.Entry<String, ReadingTimeEntry>> { it.value.millis }.thenBy { it.key })
        totalMillis = daily.values.sum()
        periods = buckets
        listeningMillis = listening
    }

    fun series(first: LocalDate, last: LocalDate): List<Pair<LocalDate, Long>> =
        (first.toEpochDay()..last.toEpochDay()).map { LocalDate.ofEpochDay(it).let { day -> day to (daily[day] ?: 0L) } }

    fun streak(today: LocalDate) = readingStreak(today) { it in daily }

    val earliest get() = listOfNotNull(daily.keys.firstOrNull(), finished.lastOrNull()?.date).minOrNull()

    fun day(date: LocalDate) = ReadingReport(stats.copy(
        days = stats.days[date.toString()]?.let { mapOf(date.toString() to it) }.orEmpty(),
        finished = stats.finished[date.toString()]?.let { mapOf(date.toString() to it) }.orEmpty()), bookKey)

    fun year(year: Int, today: LocalDate) =
        ReadingReport(stats, bookKey, LocalDate.of(year, 1, 1)..minOf(LocalDate.of(year, 12, 31), today))

    fun completed(month: YearMonth) = finished.filter { YearMonth.from(it.date) == month }.distinctBy { it.key }

    fun between(first: LocalDate, last: LocalDate) = daily.entries.sumOf { (date, millis) ->
        if(date >= first && date <= last) millis else 0L
    }

    fun week(today: LocalDate) = between(today.minusDays(today.dayOfWeek.value - 1L), today)
    fun weekChangePercent(today: LocalDate): Long? {
        val previous = week(today.minusWeeks(1))
        if(previous == 0L) return null
        return ((week(today) - previous) * 100.0 / previous).roundToLong()
    }

    fun metGoal(millis: Long) = goalMinutes > 0 && millis >= goalMillis
    fun longestStreak(): Int {
        var longest = 0
        var run = 0
        var previous: LocalDate? = null
        for(date in daily.keys) {
            run = if(previous?.plusDays(1) == date) run + 1 else 1
            longest = maxOf(run, longest)
            previous = date
        }
        return longest
    }

    fun bookSlices(): List<ReadingTimeEntry> = books.take(READING_RANK_LIMIT).map { it.value } +
        if(books.size > READING_RANK_LIMIT) listOf(ReadingTimeEntry("其他书籍", books.drop(READING_RANK_LIMIT).sumOf { it.value.millis })) else emptyList()
}

internal fun readingStreak(today: LocalDate, hasReading: (LocalDate) -> Boolean): Int {
    var date = if(hasReading(today)) today else today.minusDays(1)
    var count = 0
    while(hasReading(date) && count < 730) { count++; date = date.minusDays(1) }
    return count
}
