package cc.novelia.app.ui.shelf

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clock = DateTimeFormatter.ofPattern("HH:mm")
private val monthDay = DateTimeFormatter.ofPattern("M月d日")

internal data class HistoryTimes(val heading: String?, val read: String?, val updated: String?, val newer: Boolean)

/** 按设备当地日期分组。只比较相邻两条，不打乱云端页序，也不为标题增加列表索引。 */
internal class HistoryCalendar(private val zone: ZoneId, private val today: LocalDate = LocalDate.now(zone)) {
    private fun local(seconds: Long?) = seconds?.takeIf { it > 0 }?.let {
        runCatching { Instant.ofEpochSecond(it).atZone(zone) }.getOrNull()
    }

    private fun label(day: LocalDate?) = when {
        day == null -> "时间未知"
        day == today -> "今天"
        day == today.minusDays(1) -> "昨天"
        day.year == today.year -> monthDay.format(day)
        else -> "${day.year}年${monthDay.format(day)}"
    }

    fun times(readSeconds: Long?, updatedSeconds: Long?, previousSeconds: Long?, first: Boolean): HistoryTimes {
        val read = local(readSeconds)
        val day = read?.toLocalDate()
        val update = local(updatedSeconds)
        val updated = update?.let {
            val date = it.toLocalDate()
            when (date) {
                day -> clock.format(it)
                today, today.minusDays(1) -> "${label(date)} ${clock.format(it)}"
                else -> label(date)
            }
        }
        return HistoryTimes(
            heading = if (first || day != local(previousSeconds)?.toLocalDate()) label(day) else null,
            read = read?.let(clock::format), updated = updated,
            newer = read != null && update != null && update.isAfter(read),
        )
    }
}
