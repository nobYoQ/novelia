package cc.novelia.app.ui.shelf

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.novelia.app.data.model.*
import cc.novelia.app.ui.account.*
import cc.novelia.app.ui.components.base.*
import cc.novelia.app.ui.navigation.AppController
import cc.novelia.app.ui.theme.motionClickable
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable fun ReadingStatisticsScreen(c: AppController, bookKey: String? = null) {
    val state by c.store.state.collectAsStateWithLifecycle()
    ReadingStatisticsView(state.readingStatistics, state.historyPaused, bookKey, c::back,
        onEnabled = { enabled -> c.store.update { it.copy(readingStatistics = it.readingStatistics.withEnabled(enabled)) } },
        onClear = { c.store.update { it.copy(readingStatistics = it.readingStatistics.cleared()) } },
        onGoal = { minutes -> c.store.update { it.copy(readingStatistics = it.readingStatistics.withGoal(minutes)) } },
        inProgress = remember(state.books) { state.books.count { it.status == "在读" } },
        onBook = { key -> c.go("reading-stats?book=${android.net.Uri.encode(key)}") })
}

@Composable internal fun ReadingStatisticsView(stats: ReadingStatistics, historyPaused: Boolean, bookKey: String?,
    onBack: () -> Unit, onEnabled: (Boolean) -> Unit, onClear: () -> Unit,
    onGoal: (Int) -> Unit = {}, inProgress: Int = 0, onBook: ((String) -> Unit)? = null) {
    var onlyBook by rememberSaveable(bookKey) { mutableStateOf(bookKey != null) }
    var clear by remember { mutableStateOf(false) }
    val today by produceState(LocalDate.now()) { while(isActive) { value = LocalDate.now(); delay(60_000) } }
    val scopeKey = bookKey.takeIf { onlyBook }
    val report = remember(stats, scopeKey) { ReadingReport(stats, scopeKey) }
    var editingGoal by rememberSaveable { mutableStateOf(false) }
    var annual by rememberSaveable { mutableStateOf(false) }
    val contentState = rememberSaveableStateHolder()
    if(annual) {
        androidx.activity.compose.BackHandler { annual = false }
        ReadingYearScreen(report, today, scopeKey != null) { annual = false }
        return
    }
    contentState.SaveableStateProvider("statistics") {
        var expanded by rememberSaveable(scopeKey) { mutableStateOf(false) }
        var pie by rememberSaveable { mutableStateOf(false) }
        val books = report.books
        fun openBook(key: String): (() -> Unit)? = if(onlyBook || onBook == null) null else ({ onBook(key) })
        ProfileDetailScreen("阅读统计", onBack, actions = {
            if(LocalDensity.current.fontScale > 1.3f) {
                AppIconButton(onClick = { annual = true }, modifier = Modifier.testTag("reading-year-open")) {
                    Icon(Icons.Outlined.CalendarMonth, "年度报告")
                }
            } else AppTextButton(onClick = { annual = true }, modifier = Modifier.testTag("reading-year-open")) { Text("年度报告") }
            AppIconButton(onClick = { clear = true }, enabled = stats.days.isNotEmpty() || stats.finished.isNotEmpty()) { Icon(Icons.Outlined.DeleteSweep, "清空阅读统计") }
        }) { padding -> ProfileDetailList(Modifier.padding(padding), listModifier = Modifier.testTag("reading-statistics-list")) {
            if(bookKey != null) item { ProfileChoiceRow("统计范围", listOf("本书", "全部书籍"), if(onlyBook) 0 else 1) { onlyBook = it == 0 } }
            item(key = "overview") { ReadingTimeOverview(report, today, if(scopeKey == null) inProgress else null) { editingGoal = true } }
            item(key = "recording") {
                ProfileToggle("记录阅读时长", when {
                    historyPaused -> "阅读历史已暂停，时长统计也已暂停。"
                    !stats.enabled -> "已关闭记录，已有统计仍会保留"
                    else -> "已开启 · 仅统计此设备前台阅读"
                }, stats.enabled, onChange = onEnabled)
            }
            item(key = "week") { ReadingTrendChart(report, today, scopeKey) }
            if(report.totalMillis > 0) item(key = "habits") { ReadingHabits(report) }
            item(key = "books") {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("按书籍统计", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                        Text("${books.size} 本", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (books.isNotEmpty()) {
                        ReadingChoicePill(listOf("排行榜", "饼图"), if (pie) 1 else 0) { pie = it == 1 }
                    }
                }
            }
            if(books.isEmpty()) item { ProfileEmptyState("还没有阅读时长", "开始阅读后会自动累计；已读进度不会换算成阅读时长。") }
            else if(pie) item(key = "pie") { key(scopeKey) { ReadingBookPie(report) } }
            else itemsIndexed(books.take(READING_RANK_LIMIT), key = { _, book -> "book-${book.key}" }) { index, book ->
                ReadingBookTimeRow(book.value, index + 1, report.totalMillis, openBook(book.key))
            }
            if(books.size > READING_RANK_LIMIT) {
                item(key = "more-books") { AppTextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                    Text(if(expanded) "收起其他书籍" else "展开其他 ${books.size - READING_RANK_LIMIT} 本书")
                    Icon(if(expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                } }
                if(expanded) itemsIndexed(books.drop(READING_RANK_LIMIT), key = { _, book -> "book-${book.key}" }) { index, book ->
                    ReadingBookTimeRow(book.value, READING_RANK_LIMIT + index + 1, report.totalMillis, openBook(book.key))
                }
            }
            item(key = "explanation") { ProfileSummary("时长如何计算",
                "切到后台、锁屏或打开阅读面板时暂停。普通阅读连续 5 分钟无操作后暂停。自动翻页计入阅读，前台朗读计入听书，每 15 秒及离开页面时保存。读完日期从本机标记读完或自动读完时开始记录。时长和读完记录各保留最近 730 个有记录的日期，随书库备份保存，不通过 WebDAV 同步。", Icons.Outlined.Info) }
        } }
    }
    if(editingGoal) ReadingGoalDialog(stats.goalMinutes, { editingGoal = false }) { onGoal(it); editingGoal = false }
    if(clear) ConfirmDialog("清空全部阅读统计？", "将清空全部书籍的时长和读完日期。每日目标、书架状态、阅读历史、续读位置和笔记会保留。", { clear = false }, confirmLabel = "清空统计") {
        onClear(); clear = false
    }
}

@Composable private fun ReadingTimeOverview(report: ReadingReport, today: LocalDate, inProgress: Int?, editGoal: () -> Unit) {
    val elapsed = report.daily[today] ?: 0L
    val todayText = formatReadingTime(elapsed)
    val change = remember(report, today) { report.weekChangePercent(today) }
    val metrics = remember(report, today) {
        listOf("本周" to formatReadingTime(report.week(today)),
            "本月" to formatReadingTime(report.between(today.withDayOfMonth(1), today)),
            "今年" to formatReadingTime(report.between(today.withDayOfYear(1), today)),
            "累计时长" to formatReadingTime(report.totalMillis),
            "阅读日均" to formatReadingTime(report.activeDayAverage), "连续阅读" to "${report.streak(today)} 天")
    }
    ProfileDetailCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Schedule, null, Modifier.size(20.dp))
                val title = if(inProgress == null) report.books.firstOrNull()?.value?.title?.ifBlank { null } else null
                Text(title ?: "阅读总览", Modifier.weight(1f).padding(end = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${today.monthValue} 月 ${today.dayOfMonth} 日", style = MaterialTheme.typography.labelMedium)
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically) {
                Text("今日阅读", style = MaterialTheme.typography.labelLarge)
                if(inProgress != null) AppTextButton(onClick = editGoal, modifier = Modifier.testTag("reading-goal-edit"),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
                    Icon(Icons.Outlined.Flag, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if(report.goalMinutes == 0) "设置每日目标" else "目标 ${report.goalMinutes} 分钟")
                }
            }
            Text(todayText, Modifier.testTag("reading-statistics-today").clearAndSetSemantics { contentDescription = "今日 · $todayText" },
                style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
            if(report.goalMinutes > 0) {
                val fraction = (elapsed.toFloat() / report.goalMillis).coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(),
                    color = LocalContentColor.current, trackColor = LocalContentColor.current.copy(alpha = .16f), drawStopIndicator = {})
                val reached = report.daily.count { (day, time) -> YearMonth.from(day) == YearMonth.from(today) && day <= today && report.metGoal(time) }
                val remaining = (report.goalMillis - elapsed + 59_999) / 60_000
                Text((if(report.metGoal(elapsed)) "今日已达标" else "还差 $remaining 分钟") + " · 本月达标 $reached 天",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("reading-goal-progress"))
            }
            HorizontalDivider(color = LocalContentColor.current.copy(alpha = .2f))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = (maxWidth.value / (108 * LocalDensity.current.fontScale.coerceAtLeast(1f))).toInt().coerceIn(1, 3)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    metrics.chunked(columns).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (label, value) -> Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                            Text(label, style = MaterialTheme.typography.labelMedium)
                            Text(value, if(label == "累计时长") Modifier.testTag("reading-statistics-total") else Modifier,
                                style = MaterialTheme.typography.titleSmall)
                        } }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    } }
                }
            }
            Text(when {
                change == null -> "上周同期暂无阅读记录"
                change == 0L -> "本周与上周同期持平"
                change > 0L -> "本周较上周同期增加 $change%"
                else -> "本周较上周同期减少 ${-change}%"
            }, style = MaterialTheme.typography.bodySmall)
            val finished = remember(report, today) { report.completed(YearMonth.from(today)).filter { it.date <= today } }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                itemVerticalAlignment = Alignment.CenterVertically) {
                Text("阅读 ${report.daily.size} 天", style = MaterialTheme.typography.labelLarge)
                if(inProgress != null) Text("在读 $inProgress 本", style = MaterialTheme.typography.labelLarge)
                FinishedBooksButton(finished, "本月读完", LocalContentColor.current)
            }
        }
    }
}

@Composable internal fun ReadingBookTimeRow(entry: ReadingTimeEntry, rank: Int, totalMillis: Long, onOpen: (() -> Unit)? = null) {
    val share = entry.millis.toFloat() / totalMillis.coerceAtLeast(1)
    val progress = rememberReadingChartProgress()
    ProfileDetailCard {
        Row(Modifier.fillMaxWidth().then(if(onOpen != null) Modifier.motionClickable(onClick = onOpen) else Modifier)
            .padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$rank", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(entry.title.ifBlank { "未命名作品" }, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${formatReadingTime(entry.millis)} · 占累计 ${entry.millis * 100 / totalMillis}%", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(progress = { share * progress() }, modifier = Modifier.fillMaxWidth().height(4.dp), drawStopIndicator = {})
            }
            if(onOpen != null) Icon(Icons.Outlined.ChevronRight, "查看本书统计", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
