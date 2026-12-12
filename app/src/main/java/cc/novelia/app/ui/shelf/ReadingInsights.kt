package cc.novelia.app.ui.shelf

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.appRoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ReadingDaySheet(report: ReadingReport, start: LocalDate, today: LocalDate, close: () -> Unit) {
    var epoch by rememberSaveable(start) { mutableLongStateOf(start.toEpochDay()) }
    val date = LocalDate.ofEpochDay(epoch)
    val day = remember(report, date) { report.day(date) }
    val completed = remember(day) { day.finished.associateBy { it.key } }
    val extra = remember(day) { day.finished.filterNot { book -> day.books.any { it.key == book.key } } }
    val scheme = MaterialTheme.colorScheme
    val content: @Composable ColumnScope.() -> Unit = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIconButton({ epoch-- }, enabled = date > minOf(start, report.earliest ?: today)) {
                Icon(Icons.Outlined.ChevronLeft, "前一天")
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val title = if(date == today) "今天" else if(date == today.minusDays(1)) "昨天" else "周" + "一二三四五六日"[date.dayOfWeek.value - 1]
                val label = if(LocalDensity.current.fontScale > 1.3f) "$title\n${date.monthValue}/${date.dayOfMonth}"
                    else "$title · ${date.monthValue} 月 ${date.dayOfMonth} 日"
                Text(label, Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                if(date.year != today.year) Text("${date.year} 年", style = MaterialTheme.typography.labelMedium)
            }
            AppIconButton({ epoch++ }, enabled = date < today) { Icon(Icons.Outlined.ChevronRight, "后一天") }
            AppIconButton(close) { Icon(Icons.Outlined.Close, "关闭明细") }
        }
        key(date) {
            AppLazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).testTag("reading-day-details"),
                fillHeight = false, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if(day.totalMillis > 0) item {
                    ProfileDetailCard(colors = CardDefaults.cardColors(containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer)) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                itemVerticalAlignment = Alignment.CenterVertically) {
                                Text(formatReadingTime(day.totalMillis), style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.SemiBold)
                                if(day.goalMinutes > 0) {
                                    val met = day.metGoal(day.totalMillis)
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(if(met) Icons.Outlined.CheckCircle else Icons.Outlined.Flag, null, Modifier.size(16.dp))
                                        Text(if(met) "已达标" else "目标 ${day.goalMinutes} 分钟", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                            val types = timeBreakdown(day.readingMillis, day.listeningMillis, day.unknownMillis)
                            if(types.size > 1) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    listOf(day.readingMillis, day.listeningMillis, day.unknownMillis).forEachIndexed { i, millis ->
                                        if(millis > 0) Surface(Modifier.weight(millis.toFloat() / day.totalMillis).height(7.dp),
                                            shape = appRoundedCornerShape(4.dp),
                                            color = listOf(scheme.primary, scheme.tertiary, scheme.outline)[i]) {}
                                    }
                                }
                            }
                            if(types.size > 1) Text(types.joinToString("    "), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if(day.books.isNotEmpty()) item {
                    Text("阅读书目 · ${day.books.size} 本", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                }
                items(day.books, key = { "entry-${it.key}" }) { (key, entry) ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(entry.title.ifBlank { "未命名作品" }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text(compactTime(entry.millis), style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                            if(key in completed) Surface(shape = appRoundedCornerShape(6.dp), color = scheme.secondaryContainer) {
                                Text("当天读完", Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
                            }
                            val parts = timeBreakdown(entry.readingMillis, entry.listeningMillis, entry.unknownMillis)
                            Text(if(parts.size > 1) parts.joinToString(" · ") else parts.singleOrNull().orEmpty().substringBefore(' '),
                                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    }
                }
                if(extra.isNotEmpty()) {
                    item { Text("当天读完", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = scheme.primary) }
                    items(extra) { Text(it.title.ifBlank { "未命名作品" }, style = MaterialTheme.typography.titleMedium) }
                }
                if(day.books.isEmpty() && extra.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(42.dp), tint = scheme.primary)
                        Text("这一天没有阅读记录", color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if(appReducedMotion()) AppDialog(close) {
        Surface(shape = appRoundedCornerShape(24.dp), color = scheme.surface) { Column(content = content) }
    } else AppSheet(onDismissRequest = close, content = content)
}

private fun timeBreakdown(read: Long, listen: Long, unknown: Long): List<String> = buildList {
    if(read > 0) add("阅读 ${formatReadingTime(read)}")
    if(listen > 0) add("听书 ${formatReadingTime(listen)}")
    if(unknown > 0) add("未分类 ${formatReadingTime(unknown)}")
}

@Composable internal fun ReadingHabits(report: ReadingReport) {
    ProfileDetailCard(Modifier.testTag("reading-habits")) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            var expanded by rememberSaveable { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("阅读与听书", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                if(report.classifiedMillis > 0) AppTextButton({ expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                    Text("时段分布", style = MaterialTheme.typography.labelLarge)
                    Icon(if(expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                timeBreakdown(report.readingMillis, report.listeningMillis, report.unknownMillis).forEach {
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if(expanded && report.classifiedMillis > 0) {
                HorizontalDivider()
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
            if(expanded && report.unknownMillis > 0) Text("旧记录仅有总时长，未计入时段分布。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
