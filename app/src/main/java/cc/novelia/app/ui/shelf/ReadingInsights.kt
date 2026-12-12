package cc.novelia.app.ui.shelf

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.*
import cc.novelia.app.ui.account.ProfileDetailCard
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.components.base.AppText as Text
import java.time.LocalDate

@Composable internal fun ReadingGoalDialog(minutes: Int, close: () -> Unit, save: (Int) -> Unit) {
    var value by rememberSaveable { mutableStateOf((minutes.takeIf { it > 0 } ?: 30).toString()) }
    val target = value.toIntOrNull()?.takeIf { it in 1..1440 }
    AppAlertDialog(onDismissRequest = close, title = { Text("每日阅读目标") }, text = {
        AppScrollColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("按全部书籍的阅读与听书总时长计算。调整目标后，日历按新目标重新标记达标日。")
            AppTextField(value, { value = it.filter(Char::isDigit).take(4) },
                label = { Text("每日分钟数") }, singleLine = true, isError = target == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().testTag("reading-goal-input"))
            if(target == null) Text("请输入 1 至 1440 的整数", color = MaterialTheme.colorScheme.error)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for(preset in listOf(15, 30, 60)) AppTextButton(onClick = { value = preset.toString() }) { Text("$preset 分钟") }
            }
            if(minutes > 0) AppTextButton(onClick = { save(0) }) { Text("关闭目标") }
        }
    }, confirmButton = {
        AppTextButton(onClick = { target?.let(save) }, enabled = target != null) { Text("保存目标") }
    }, dismissButton = { AppTextButton(onClick = close) { Text("取消") } })
}

@Composable internal fun FinishedBooksButton(books: List<FinishedBook>, label: String, color: Color = MaterialTheme.colorScheme.primary) {
    var show by rememberSaveable { mutableStateOf(false) }
    if(books.isEmpty()) {
        Text("$label 0 本", style = MaterialTheme.typography.labelLarge)
        return
    }
    AppTextButton(onClick = { show = true }, colors = ButtonDefaults.textButtonColors(contentColor = color),
        contentPadding = PaddingValues(horizontal = 2.dp)) {
        Text("$label ${books.size} 本")
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp))
    }
    if(show) AppAlertDialog(onDismissRequest = { show = false }, title = { Text("$label · ${books.size} 本") }, text = {
        AppLazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp), fillHeight = false,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(books, key = { it.key }) { book ->
                Column {
                    Text(book.title.ifBlank { "未命名作品" }, style = MaterialTheme.typography.titleSmall)
                    Text("${book.date.monthValue} 月 ${book.date.dayOfMonth} 日读完", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }, confirmButton = { AppTextButton(onClick = { show = false }) { Text("关闭") } })
}

@Composable internal fun ReadingDayDialog(report: ReadingReport, date: LocalDate, close: () -> Unit) {
    val day = remember(report, date) { report.day(date) }
    AppAlertDialog(onDismissRequest = close, title = { Text("${date.year} 年 ${date.monthValue} 月 ${date.dayOfMonth} 日") }, text = {
        AppLazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).testTag("reading-day-details"),
            fillHeight = false, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("共 ${formatReadingTime(day.totalMillis)} · ${day.books.size} 本", style = MaterialTheme.typography.titleMedium)
                if(day.goalMinutes > 0) Text(if(day.metGoal(day.totalMillis)) "已达成每日目标" else "未达成每日目标")
            }
            if(day.finished.isNotEmpty()) {
                item { Text("当天读完", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall) }
                items(day.finished) { Text(it.title.ifBlank { "未命名作品" }) }
            }
            if(day.books.isEmpty()) item { Text("这一天没有阅读时长记录") }
            else {
                item { Text("按书籍查看", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall) }
                items(day.books) { (_, entry) ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(entry.title.ifBlank { "未命名作品" }, style = MaterialTheme.typography.titleSmall)
                        val parts = timeBreakdown(entry.readingMillis, entry.listeningMillis, entry.unknownMillis)
                        if(parts.size > 1) Text(formatReadingTime(entry.millis))
                        Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }, confirmButton = { AppTextButton(onClick = close) { Text("关闭") } })
}

private fun timeBreakdown(read: Long, listen: Long, unknown: Long): List<String> = buildList {
    if(read > 0) add("阅读 ${formatReadingTime(read)}")
    if(listen > 0) add("听书 ${formatReadingTime(listen)}")
    if(unknown > 0) add("未分类 ${formatReadingTime(unknown)}")
}

@Composable internal fun ReadingHabits(report: ReadingReport) {
    ProfileDetailCard(Modifier.testTag("reading-habits")) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("阅读与听书", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                timeBreakdown(report.readingMillis, report.listeningMillis, report.unknownMillis).forEach {
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if(report.classifiedMillis > 0) {
                HorizontalDivider()
                Text("阅读时段", style = MaterialTheme.typography.titleSmall)
                val labels = listOf("凌晨 0–6 时", "上午 6–12 时", "下午 12–18 时", "晚上 18–24 时")
                val peak = report.periods.max()
                val animation = rememberReadingChartProgress()
                report.periods.forEachIndexed { i, millis ->
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(labels[i], style = MaterialTheme.typography.bodySmall)
                            Text(formatReadingTime(millis), style = MaterialTheme.typography.labelMedium)
                        }
                        LinearProgressIndicator(progress = { animation() * millis.toFloat() / peak },
                            modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
                    }
                }
            }
            if(report.unknownMillis > 0) Text("旧记录仅有总时长，未计入阅读、听书和时段分布。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
