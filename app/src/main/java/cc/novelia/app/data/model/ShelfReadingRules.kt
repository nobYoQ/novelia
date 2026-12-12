package cc.novelia.app.data.model

import cc.novelia.app.data.library.bookProgress
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.ZoneId

enum class ShelfReadPeriod(val label: String) {
    Any("不限"), Week("近 7 天"), Month("近 30 天"), Earlier("超过 30 天")
}

@Serializable data class ShelfReadingRules(
    val minimum: Int? = null,
    val maximum: Int? = null,
    val unknownOnly: Boolean = false,
    val period: ShelfReadPeriod = ShelfReadPeriod.Any,
    val pinned: Boolean = false,
    val updates: Boolean = false,
    val notes: Boolean = false,
) {
    val hasRange get() = minimum != null || maximum != null
    val byReading get() = hasRange || unknownOnly || period != ShelfReadPeriod.Any
    val active get() = byReading || pinned || updates || notes
    internal val valid get() = (minimum ?: 0) in 0..100 && (maximum ?: 100) in (minimum ?: 0)..100 && !(unknownOnly && hasRange)
    fun labels() = buildList {
        if(unknownOnly) add("进度未知")
        if(hasRange) add(when {
            minimum == maximum -> "进度 $minimum%"
            minimum == null -> "进度 ≤ $maximum%"
            maximum == null -> "进度 ≥ $minimum%"
            else -> "进度 $minimum%–$maximum%"
        })
        if(period != ShelfReadPeriod.Any) add(period.label + if(period == ShelfReadPeriod.Earlier) "未读" else "读过")
        if(pinned) add("已置顶")
        if(updates) add("有更新")
        if(notes) add("有笔记或书签")
    }
}

/** 计算自然日边界与笔记索引后供同一次书架匹配复用。时间和进度只读本机已有记录。 */
internal class ShelfReadingIndex(
    private val state: LibraryState,
    private val account: String?,
    date: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
) {
    private val week = date.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
    private val month = date.minusDays(29).atStartOfDay(zone).toInstant().toEpochMilli()
    private val tomorrow = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    private val annotated by lazy { state.notes.mapTo(hashSetOf()) { it.key } }

    fun matches(saved: SavedBook, rules: ShelfReadingRules): Boolean {
        val book = saved.book
        val key = book.ref.key
        if(rules.pinned && !saved.pinned || rules.notes && key !in annotated) return false
        val update = state.bookUpdates[key]
        if(rules.updates && !saved.hasUpdates && update?.hasChanges != true) return false
        val position = state.positions[key]
        if(rules.period != ShelfReadPeriod.Any) {
            val cloud = book.cloudReading?.takeIf { it.account == account }?.lastReadAt ?: 0L
            val last = maxOf(position?.updatedAt ?: 0L, state.readingHistory[key]?.lastReadAt ?: 0L, cloud * 1000L)
            if(last <= 0L || last >= tomorrow) return false
            when(rules.period) {
                ShelfReadPeriod.Week -> if(last < week) return false
                ShelfReadPeriod.Month -> if(last < month) return false
                ShelfReadPeriod.Earlier -> if(last >= month) return false
                ShelfReadPeriod.Any -> Unit
            }
        }
        if(!rules.hasRange && !rules.unknownOnly) return true
        val percent = bookProgress(book, saved, position, update, account).percent ?: return rules.unknownOnly
        return !rules.unknownOnly && percent in (rules.minimum ?: 0)..(rules.maximum ?: 100)
    }
}
