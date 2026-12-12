package cc.novelia.app.ui.shelf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.*
import cc.novelia.app.ui.account.*
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.AppText as Text
import java.time.LocalDate

@Composable internal fun ReadingYearScreen(report: ReadingReport, today: LocalDate, onlyBook: Boolean, back: () -> Unit) {
    val years = remember(report, today) {
        (report.daily.keys + report.finishedDays + today).filter { it <= today }.map { it.year }.distinct().sorted()
    }
    var selected by rememberSaveable { mutableIntStateOf(today.year) }
    val year = selected.takeIf { it in years } ?: today.year
    val index = years.indexOf(year)
    val data = remember(report, year, today) { report.year(year, today) }
    val completed = remember(data) { data.finished.distinctBy { it.key } }
    ProfileDetailScreen(if(onlyBook) "本书年度报告" else "年度阅读报告", back) { padding ->
        Column(Modifier.padding(padding)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(onClick = { selected = years[index - 1] }, enabled = index > 0) {
                    Icon(Icons.Outlined.ChevronLeft, "上一个有记录的年份")
                }
                Text("$year 年", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge)
                AppIconButton(onClick = { selected = years[index + 1] }, enabled = index < years.lastIndex) {
                    Icon(Icons.Outlined.ChevronRight, "下一个年份")
                }
            }
            key(year) {
                ProfileDetailList(Modifier.weight(1f), state = rememberLazyListState(), listModifier = Modifier.testTag("reading-year-list")) {
                    item {
                        ProfileDetailCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
                            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(if(year == today.year) "截至 ${today.monthValue} 月 ${today.dayOfMonth} 日" else "全年阅读",
                                    style = MaterialTheme.typography.labelLarge)
                                Text(formatReadingTime(data.totalMillis), Modifier.testTag("reading-year-total"),
                                    style = MaterialTheme.typography.headlineMedium)
                                Text("阅读 ${data.daily.size} 天 · 最长连续 ${data.longestStreak()} 天")
                                Text("共读 ${data.books.size} 本 · 阅读日均 ${formatReadingTime(data.activeDayAverage)}")
                                if(data.goalMinutes > 0) Text("按每日 ${data.goalMinutes} 分钟计算，达标 ${data.daily.values.count(data::metGoal)} 天")
                                FinishedBooksButton(completed, "全年读完", LocalContentColor.current)
                            }
                        }
                    }
                    if(data.books.isEmpty()) item { ProfileEmptyState("这一年没有阅读时长记录", "可切换年份查看已有记录。") }
                    else {
                        item { YearMonths(data, if(year == today.year) today.monthValue else 12) }
                        item { ReadingHabits(data) }
                        item { Text("年度阅读排行", Modifier.padding(horizontal = 4.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleMedium) }
                        itemsIndexed(data.books, key = { _, entry -> entry.key }) { rank, book ->
                            ReadingBookTimeRow(book.value, rank + 1, data.totalMillis)
                        }
                    }
                    item { Text("仅汇总本机保留的记录。旧记录没有读完日期时，不计入读完本数。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

@Composable private fun YearMonths(data: ReadingReport, lastMonth: Int) {
    val totals = remember(data) { List(12) { month ->
        data.daily.entries.sumOf { (date, millis) -> if(date.monthValue == month + 1) millis else 0L }
    } }
    val peak = totals.max().coerceAtLeast(1L)
    var selected by rememberSaveable { mutableIntStateOf(totals.indexOf(peak).coerceAtLeast(0)) }
    val progress = rememberReadingChartProgress()
    val scheme = MaterialTheme.colorScheme
    ProfileDetailCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("每月时长", style = MaterialTheme.typography.titleMedium)
            Text("${selected + 1} 月 · ${formatReadingTime(totals[selected])}" +
                if(totals[selected] == peak) " · 全年最高" else "", style = MaterialTheme.typography.titleSmall)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if(maxWidth.value >= 300 * LocalDensity.current.fontScale) 12 else 6
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    (0 until 12).chunked(columns).forEach { months ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            months.forEach { month ->
                                val active = month == selected
                                val available = month < lastMonth
                                Column(Modifier.weight(1f).selectable(active, enabled = available, role = Role.RadioButton,
                                    onClick = { selected = month }).semantics {
                                        contentDescription = "${month + 1} 月，" + if(available) formatReadingTime(totals[month]) else "尚未到来"
                                    }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(Modifier.height(76.dp).fillMaxWidth(.72f), contentAlignment = Alignment.BottomCenter) {
                                        val height = if(totals[month] > 0) (totals[month].toFloat() / peak * progress()).coerceAtLeast(.05f) else .02f
                                        val color = if(active) scheme.primary else if(available) scheme.secondary else scheme.outlineVariant
                                        Box(Modifier.fillMaxWidth().fillMaxHeight(height).background(color, MaterialTheme.shapes.small))
                                    }
                                    Text("${month + 1}", color = if(active) scheme.primary else if(available) scheme.onSurface else scheme.outline,
                                        style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
