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
    var options by rememberSaveable { mutableStateOf(false) }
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
            AppIconButton(onClick = { options = true }) { Icon(Icons.Outlined.MoreVert, "统计设置") }
        }) { padding -> ProfileDetailList(Modifier.padding(padding), listModifier = Modifier.testTag("reading-statistics-list")) {
            if(bookKey != null) item { ProfileChoiceRow("统计范围", listOf("本书", "全部书籍"), if(onlyBook) 0 else 1) { onlyBook = it == 0 } }
            item(key = "overview") { ReadingTimeOverview(report, today, if(scopeKey == null) inProgress else null) { editingGoal = true } }
            if(historyPaused || !stats.enabled) item(key = "recording") {
                AppTextButton(onClick = { options = true }) {
                    Icon(Icons.Outlined.PauseCircle, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if(historyPaused) "阅读历史已暂停" else "时长记录已关闭")
                }
            }
            if(report.totalMillis > 0 || report.finished.isNotEmpty()) item(key = "week") {
                ReadingTrendChart(report, today, scopeKey)
            }
            if(report.totalMillis > 0) item(key = "habits") { ReadingHabits(report) }
            if(scopeKey == null && books.isNotEmpty()) item(key = "books") {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("书籍时长", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    ReadingChoicePill(listOf("排行榜", "饼图"), if (pie) 1 else 0) { pie = it == 1 }
                }
            }
            if(books.isEmpty()) item {
                ProfileEmptyState("还没有阅读时长", when {
                    historyPaused -> "恢复阅读历史后开始记录。"
                    !stats.enabled -> "可在统计设置中开启记录。"
                    else -> "开始阅读后，这里会显示阅读趋势。"
                })
            }
            else if(scopeKey == null && pie) item(key = "pie") { key(scopeKey) { ReadingBookPie(report) } }
            else if(scopeKey == null) itemsIndexed(books.take(READING_RANK_LIMIT), key = { _, book -> "book-${book.key}" }) { index, book ->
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
        } }
    }
    if(options) ReadingStatsOptions(stats, historyPaused, onEnabled, { options = false }) {
        options = false
        clear = true
    }
    if(editingGoal) ReadingGoalDialog(stats.goalMinutes, { editingGoal = false }) { onGoal(it); editingGoal = false }
    if(clear) ConfirmDialog("清空全部阅读统计？", "将清空全部书籍的时长和读完日期。每日目标、书架状态、阅读历史、续读位置和笔记会保留。", { clear = false }, confirmLabel = "清空统计") {
        onClear(); clear = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun ReadingStatsOptions(stats: ReadingStatistics, historyPaused: Boolean, onEnabled: (Boolean) -> Unit,
    close: () -> Unit, clear: () -> Unit) {
    AppSheet(onDismissRequest = close) {
        AppScrollColumn(Modifier.fillMaxWidth(), contentModifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("统计设置", style = MaterialTheme.typography.titleLarge)
            ProfileToggle("记录阅读时长", if(historyPaused) "阅读历史已暂停，时长记录也会暂停" else "只统计这台设备的前台阅读",
                stats.enabled, onChange = onEnabled)
            ProfileSummary("时长如何计算",
                "切到后台、锁屏或打开阅读面板时暂停。普通阅读 5 分钟无操作后暂停。自动翻页计入阅读，前台朗读计入听书。每 15 秒及离开页面时保存。", Icons.Outlined.Schedule)
            ProfileSummary("记录与备份",
                "本机标记或自动读完时记录日期。时长和读完记录各保留最近 730 个有记录的日期，随书库备份保存，不通过 WebDAV 同步。", Icons.Outlined.Info)
            AppTextButton(onClick = clear, enabled = stats.days.isNotEmpty() || stats.finished.isNotEmpty(),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Icon(Icons.Outlined.DeleteSweep, null)
                Spacer(Modifier.width(6.dp))
                Text("清空阅读统计")
            }
        }
    }
}

@Composable internal fun ReadingMetrics(metrics: List<Pair<String, String>>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth.value / (96 * LocalDensity.current.fontScale.coerceAtLeast(1f))).toInt().coerceIn(1, 3)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            metrics.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (label, value) ->
                        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                            Text(label, style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = .78f))
                            Text(value, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

internal fun compactTime(millis: Long) = formatReadingTime(millis).replace(" 小时 0 分钟", "小时").replace(" ", "")

@Composable private fun ReadingTimeOverview(report: ReadingReport, today: LocalDate, inProgress: Int?, editGoal: () -> Unit) {
    val elapsed = report.daily[today] ?: 0L
    val todayText = formatReadingTime(elapsed)
    var more by rememberSaveable { mutableStateOf(false) }
    var showToday by rememberSaveable { mutableStateOf(false) }
    if(showToday) ReadingDaySheet(report, today, today) { showToday = false }
    val metrics = remember(report, today) {
        listOf("本周" to compactTime(report.week(today)), "本月" to compactTime(report.between(today.withDayOfMonth(1), today)),
            "连续阅读" to "${report.streak(today)} 天")
    }
    val finished = remember(report, today) { report.completed(YearMonth.from(today)).filter { it.date <= today } }
    ProfileDetailCard(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 6.dp)) {
            if(inProgress == null) report.books.firstOrNull()?.value?.title?.takeIf { it.isNotBlank() }?.let {
                Text(it, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically) {
                Text("今日阅读", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                if(inProgress != null) AppTextButton(onClick = editGoal, modifier = Modifier.testTag("reading-goal-edit"),
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
                    Icon(Icons.Outlined.Flag, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if(report.goalMinutes == 0) "设置目标" else "目标 ${report.goalMinutes} 分钟", style = MaterialTheme.typography.labelLarge)
                }
            }
            Row(Modifier.motionClickable { showToday = true }.heightIn(min = 48.dp).testTag("reading-statistics-today")
                .semantics { contentDescription = "今日 · $todayText" },
                verticalAlignment = Alignment.CenterVertically) {
                Text(todayText, Modifier.weight(1f, fill = false).clearAndSetSemantics {},
                    style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Outlined.ChevronRight, null, Modifier.padding(start = 4.dp))
            }
            if(report.goalMinutes > 0) {
                val fraction = (elapsed.toFloat() / report.goalMillis).coerceIn(0f, 1f)
                val remaining = (report.goalMillis - elapsed + 59_999) / 60_000
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.weight(1f),
                        color = LocalContentColor.current, trackColor = LocalContentColor.current.copy(alpha = .16f), drawStopIndicator = {})
                    Text(if(report.metGoal(elapsed)) "今日已达标" else "还差 $remaining 分钟",
                        style = MaterialTheme.typography.labelMedium, modifier = Modifier.testTag("reading-goal-progress"))
                }
            }
            Spacer(Modifier.height(20.dp))
            ReadingMetrics(metrics)
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = LocalContentColor.current.copy(alpha = .16f))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                AppTextButton(onClick = { more = !more }, contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
                    Text("累计 ${compactTime(report.totalMillis)}", Modifier.testTag("reading-statistics-total"), style = MaterialTheme.typography.labelLarge)
                    Icon(if(more) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if(more) "收起统计" else "展开统计", Modifier.size(18.dp))
                }
                FinishedBooksButton(finished, "本月读完", LocalContentColor.current)
            }
            if(more) {
                val extra = remember(report, today, inProgress) {
                    buildList {
                        add("今年" to compactTime(report.between(today.withDayOfYear(1), today)))
                        add("阅读日均" to compactTime(report.activeDayAverage))
                        add("阅读天数" to "${report.daily.size} 天")
                        if(inProgress != null) add("在读" to "$inProgress 本")
                        if(report.goalMinutes > 0) add("本月达标" to "${report.daily.count { (day, time) ->
                            day in today.withDayOfMonth(1)..today && report.metGoal(time) }} 天")
                        report.weekChangePercent(today)?.let { add("较上周同期" to (if(it > 0) "+$it%" else "$it%")) }
                    }
                }
                ReadingMetrics(extra)
                Spacer(Modifier.height(12.dp))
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
                Text("${formatReadingTime(entry.millis)} · ${entry.millis * 100 / totalMillis}%", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(progress = { share * progress() }, modifier = Modifier.fillMaxWidth().height(4.dp), drawStopIndicator = {})
            }
            if(onOpen != null) Icon(Icons.Outlined.ChevronRight, "查看本书统计", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
