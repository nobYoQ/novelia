package cc.novelia.app.data.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.Serializable

// 每六小时一个本地时段。旧记录没有分项，总时长与分项之差保留为未分类。
@Serializable data class ReadingTimeEntry(
    val title: String, val millis: Long,
    val listeningMillis: Long = 0,
    val periods: List<Long> = emptyList(),
) {
    internal val classifiedMillis get() = periods.sum()
    internal val readingMillis get() = classifiedMillis - listeningMillis
    internal val unknownMillis get() = millis - classifiedMillis

    internal fun add(name: String, duration: Long, period: Int, listening: Boolean): ReadingTimeEntry {
        val delta = duration.coerceAtMost(90_000_000L - millis)
        return ReadingTimeEntry(name, millis + delta, listeningMillis + if(listening) delta else 0L,
            List(4) { (periods.getOrNull(it) ?: 0L) + if(it == period) delta else 0L })
    }
}

/** 本机按日期、书目累计；保留最近 730 个有记录的日期，不参与 WebDAV 合并。 */
@Serializable data class ReadingStatistics(
    val enabled: Boolean = true,
    val revision: Long = 0,
    val days: Map<String, Map<String, ReadingTimeEntry>> = emptyMap(),
    val finished: Map<String, Map<String, String>> = emptyMap(),
    val goalMinutes: Int = 0,
) {
    val totalMillis get() = days.values.sumOf { books -> books.values.sumOf { it.millis } }
    internal fun totalMillis(bookKeys: Set<String>): Long = days.values.sumOf { books ->
        bookKeys.sumOf { books[it]?.millis ?: 0L }
    }
    fun dayMillis(date: LocalDate) = days[date.toString()].orEmpty().values.sumOf { it.millis }
    fun streak(today: LocalDate) = readingStreak(today) { dayMillis(it) > 0 }
    internal val nextRevision get() = if(revision == Long.MAX_VALUE) 0 else revision + 1
    fun cleared() = copy(revision = nextRevision, days = emptyMap(), finished = emptyMap())
    fun withGoal(minutes: Int): ReadingStatistics {
        require(minutes in 0..1440)
        return copy(goalMinutes = minutes)
    }
    fun withEnabled(value: Boolean) = if(value == enabled) this else copy(enabled = value, revision = nextRevision)
    fun requireValid() {
        require(revision >= 0 && days.size <= 730 && finished.size <= 730 && goalMinutes in 0..1440) { "阅读统计范围无效" }
        fun validateDate(day: String, books: Map<String, *>) {
            require(day.length == 10 && LocalDate.parse(day).year in 1900..9999 && books.size <= 1000) { "阅读统计日期无效" }
            require(books.keys.all { it.isNotBlank() && it.length <= 512 }) { "阅读统计书目无效" }
        }
        days.forEach { (day, books) ->
            validateDate(day, books)
            require(books.values.all { entry ->
                entry.title.length <= 500 && entry.millis in 1..90_000_000L &&
                    (entry.periods.isEmpty() || entry.periods.size == 4) && entry.periods.all { it in 0..entry.millis } &&
                    entry.listeningMillis in 0..entry.classifiedMillis && entry.classifiedMillis <= entry.millis
            }) { "阅读统计记录无效" }
        }
        finished.forEach { (day, books) ->
            validateDate(day, books)
            require(books.values.all { it.length <= 500 }) { "读完记录无效" }
        }
    }
}

internal fun LibraryState.readingTimeKeys(ref: BookRef): Set<String> = buildSet {
    add(ref.key)
    if(ref.isVolumeParent) books.forEach { saved ->
        if(saved.book.ref.isLocal && saved.parentWenkuKey == ref.key) add(saved.book.ref.key)
    }
}

/** 清空、停用或暂停历史后，旧计时器不能重新写回数据。时长只来自单调时钟。 */
fun LibraryState.withReadingTime(bookKey: String, title: String, startedAt: Long, millis: Long,
    revision: Long, zone: ZoneId = ZoneId.systemDefault(), listening: Boolean = false): LibraryState {
    val stats = readingStatistics
    if(!stats.enabled || historyPaused || stats.revision != revision || millis <= 0 || bookKey.isBlank() || bookKey.length > 512) return this
    var cursor = Instant.ofEpochMilli(startedAt)
    var remaining = millis.coerceAtMost(86_400_000)
    val days = stats.days.toMutableMap()
    while(remaining > 0) {
        val local = cursor.atZone(zone)
        val date = local.toLocalDate()
        val period = local.hour / 6
        if(date.year !in 1900..9999) return this
        val boundary = date.atStartOfDay().plusHours((period + 1) * 6L)
        val next = boundary.atZone(zone).toInstant().toEpochMilli()
        val duration = minOf(remaining, next - cursor.toEpochMilli())
        if(duration <= 0) return this
        val books = days[date.toString()].orEmpty()
        if(bookKey in books || books.size < 1000) {
            val entry = books[bookKey] ?: ReadingTimeEntry("", 0)
            days[date.toString()] = books + (bookKey to entry.add(title.take(500), duration, period, listening))
        }
        remaining -= duration
        cursor = cursor.plusMillis(duration)
    }
    return copy(readingStatistics = stats.copy(days = days.recentDates()))
}

private fun <T> Map<String, T>.recentDates(): Map<String, T> =
    if(size <= 730) this else keys.sorted().takeLast(730).associateWith { getValue(it) }

/** 只从本机明确的读完动作记录日期，恢复历史、同步书架和父卷汇总不补造事件。 */
internal fun LibraryState.recordFinished(books: List<BookCard>, date: LocalDate = LocalDate.now()): LibraryState {
    val stats = readingStatistics
    if(historyPaused || !stats.enabled || books.isEmpty() || date.year !in 1900..9999) return this
    val day = date.toString()
    val entries = stats.finished[day].orEmpty().toMutableMap()
    for(book in books) {
        if(entries.size >= 1000) break
        if(book.ref.key.length <= 512) entries.putIfAbsent(book.ref.key, book.title.take(500))
    }
    if(entries.isEmpty() || entries == stats.finished[day]) return this
    return copy(readingStatistics = stats.copy(finished = (stats.finished + (day to entries)).recentDates()))
}

/** 同一备份反复导入取较大值，避免重复累计；不同设备的时间不做相加。 */
fun ReadingStatistics.mergeDays(other: ReadingStatistics): ReadingStatistics {
    val merged = (days.keys + other.days.keys).sorted().takeLast(730).associateWith { day ->
        val left = days[day].orEmpty(); val right = other.days[day].orEmpty()
        (left.keys + right.keys).take(1000).associateWith { key -> listOfNotNull(left[key], right[key]).maxWith(compareBy({ it.millis }, { it.classifiedMillis })) }
    }
    val completions = (finished.keys + other.finished.keys).sorted().takeLast(730).associateWith { day ->
        val local = finished[day].orEmpty()
        val incoming = other.finished[day].orEmpty()
        (local.keys + incoming.keys).take(1000).associateWith { local[it] ?: incoming.getValue(it) }
    }
    return if(merged == days && completions == finished) this
        else copy(revision = nextRevision, days = merged, finished = completions)
}

fun formatReadingTime(millis: Long): String {
    if(millis <= 0) return "0 分钟"
    if(millis < 60_000) return "不足 1 分钟"
    val minutes = millis / 60_000
    return if(minutes < 60) "$minutes 分钟" else "${minutes / 60} 小时 ${minutes % 60} 分钟"
}
