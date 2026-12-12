package cc.novelia.app.ui.shelf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.*
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.novelia.app.data.model.ReadingReport
import cc.novelia.app.data.model.formatReadingTime
import cc.novelia.app.ui.account.ProfileDetailCard
import cc.novelia.app.ui.components.base.AppIconButton
import cc.novelia.app.ui.components.base.AppTextButton
import cc.novelia.app.ui.theme.motionClickable
import cc.novelia.app.ui.theme.AppMotion
import cc.novelia.app.ui.theme.MotionContent
import cc.novelia.app.ui.theme.appReducedMotion
import cc.novelia.app.ui.theme.appRoundedCornerShape
import cc.novelia.app.ui.theme.inkOn
import java.time.LocalDate
import java.time.YearMonth

@Composable internal fun ReadingChoicePill(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = appRoundedCornerShape(50.dp)
    Box {
        Spacer(Modifier.matchParentSize().padding(vertical = 6.dp).background(scheme.surfaceContainerHighest, shape))
        Row(Modifier.selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            labels.forEachIndexed { index, label ->
                val active = index == selected
                Box(
                    Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clip(shape)
                        .selectable(active, role = Role.RadioButton, onClick = { onSelect(index) })
                        .padding(horizontal = 2.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        Modifier.background(if (active) scheme.primaryContainer else scheme.surfaceContainerHighest, shape)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        color = if (active) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

@Composable private fun ReadingTrendTabs(selected: Int, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
        val icons = listOf(Icons.Outlined.BarChart, Icons.AutoMirrored.Outlined.ShowChart, Icons.Outlined.CalendarMonth)
        listOf("柱状图", "折线图", "日历").forEachIndexed { index, label ->
            val active = index == selected
            Box(Modifier.size(48.dp).clip(CircleShape).selectable(active, role = Role.Tab, onClick = { onSelect(index) }),
                contentAlignment = Alignment.Center) {
                if(active) Spacer(Modifier.size(36.dp).background(scheme.primaryContainer, CircleShape))
                Icon(icons[index], label, Modifier.size(22.dp), tint = if(active) scheme.onPrimaryContainer else scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable internal fun rememberReadingChartProgress(): () -> Float {
    val reducedMotion = appReducedMotion()
    val progress = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) progress.snapTo(1f)
        else progress.animateTo(1f, tween(AppMotion.Panel, easing = FastOutSlowInEasing))
    }
    return { if (reducedMotion) 1f else progress.value }
}

@Composable internal fun ReadingTrendChart(report: ReadingReport, today: LocalDate, scopeKey: String?) {
    val onlyFinished = report.totalMillis == 0L && report.finished.isNotEmpty()
    var monthly by rememberSaveable(onlyFinished) { mutableStateOf(onlyFinished) }
    var chart by rememberSaveable(onlyFinished) { mutableIntStateOf(if(onlyFinished) 2 else 0) }
    val thisMonth = YearMonth.from(today)
    val earliest = YearMonth.from(report.earliest ?: today).coerceAtMost(thisMonth)
    var monthStart by rememberSaveable { mutableStateOf<Long?>(null) }
    val month = monthStart?.let { YearMonth.from(LocalDate.ofEpochDay(it)).coerceIn(earliest, thisMonth) } ?: thisMonth
    val first = if(monthly) month.atDay(1) else today.minusDays(6)
    val last = if(monthly) month.atEndOfMonth().coerceAtMost(today) else today
    val days = remember(report, first, last) { report.series(first, last) }
    // 图表默认展示区间最后一天；日历只有用户主动选中的日期才能再次点开明细。
    var selectedDate by rememberSaveable(first.toEpochDay(), last.toEpochDay(), monthly, scopeKey) { mutableStateOf<Long?>(null) }
    val selected = ((selectedDate ?: last.toEpochDay()).coerceIn(first.toEpochDay(), last.toEpochDay()) - first.toEpochDay()).toInt()
    fun select(index: Int) { selectedDate = days[index].first.toEpochDay() }
    val (date, millis) = days[selected]
    var details by rememberSaveable(scopeKey) { mutableStateOf(false) }
    if(details) ReadingDaySheet(report, date, today) { details = false }
    ProfileDetailCard(Modifier.testTag("reading-statistics-week")) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                ReadingChoicePill(listOf("近七天", "按月"), if(monthly) 1 else 0) { monthly = it == 1 }
                ReadingTrendTabs(chart) {
                    if(it == 2 && chart != 2) {
                        monthly = true
                        selectedDate = null
                    }
                    chart = it
                }
            }
            if(monthly) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(onClick = { monthStart = month.minusMonths(1).atDay(1).toEpochDay() }, enabled = month > earliest) { Icon(Icons.Outlined.ChevronLeft, "上个月") }
                Text("${month.year} 年 ${month.monthValue} 月", Modifier.weight(1f, fill = false),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
                AppIconButton(onClick = { monthStart = month.plusMonths(1).takeIf { it < thisMonth }?.atDay(1)?.toEpochDay() }, enabled = month < thisMonth) { Icon(Icons.Outlined.ChevronRight, "下个月") }
            }
            key(chart, monthly, first, last, scopeKey) {
                if(chart == 2) MotionContent(Unit) {
                    ReadingCalendar(days, selected.takeIf { selectedDate != null }, report, today, monthly) { index ->
                        if(selectedDate == days[index].first.toEpochDay()) details = true else select(index)
                    }
                } else ReadingTimePlot(days, selected, line = chart == 1, onSelect = ::select)
            }
            if(chart != 2) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(onClick = { select(selected - 1) }, enabled = selected > 0) { Icon(Icons.Outlined.ChevronLeft, "选中前一天") }
                Row(Modifier.weight(1f).motionClickable { details = true }.heightIn(min = 48.dp).testTag("reading-day-open"),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    val label = if(LocalDensity.current.fontScale > 1.3f)
                        "${date.monthValue}/${date.dayOfMonth}\n${compactTime(millis)}"
                    else "${date.monthValue} 月 ${date.dayOfMonth} 日 · ${formatReadingTime(millis)}"
                    Text(label, Modifier.weight(1f, fill = false),
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
                    Icon(Icons.Outlined.ChevronRight, "阅读明细", Modifier.size(18.dp))
                }
                AppIconButton(onClick = { select(selected + 1) }, enabled = selected < days.lastIndex) { Icon(Icons.Outlined.ChevronRight, "选中后一天") }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically) {
                val summary = buildList {
                    add(compactTime(days.sumOf { it.second }))
                    add("阅读 ${days.count { it.second > 0 }} 天")
                    if(report.goalMinutes > 0) add("达标 ${days.count { report.metGoal(it.second) }} 天")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    summary.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if(date != today) AppTextButton(onClick = {
                    monthStart = null
                    selectedDate = null
                }, contentPadding = PaddingValues(2.dp)) { Text("回到今天") }
                if(monthly && month != thisMonth) {
                    val completed = remember(report, month) { report.completed(month) }
                    if(completed.isNotEmpty()) FinishedBooksButton(completed, "${month.monthValue} 月读完")
                }
            }
        }
    }
}

@Composable private fun ReadingTimePlot(days: List<Pair<LocalDate, Long>>, selected: Int, line: Boolean, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val minutes = ((days.maxOf { it.second } + 59_999) / 60_000).coerceAtLeast(1L)
    val peak = minutes * 60_000f
    val progress = rememberReadingChartProgress()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("$minutes 分钟", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        Canvas(Modifier.fillMaxWidth().height(120.dp).testTag(if(line) "reading-trend-line" else "reading-trend-bars")
            .pointerInput(days) { detectTapGestures { onSelect((it.x / size.width * days.size).toInt().coerceIn(days.indices)) } }) {
            val slot = size.width / days.size
            val radius = 3.dp.toPx()
            val baseline = size.height - radius
            fun point(index: Int) = Offset((index + .5f) * slot, baseline - days[index].second / peak * (baseline - radius))
            for(level in 0..2) {
                val height = radius + (baseline - radius) * level / 2f
                drawLine(scheme.outlineVariant, Offset(0f, height), Offset(size.width, height), 1.dp.toPx())
            }
            val fraction = progress()
            if (line) {
                clipRect(right = size.width * fraction) {
                    for (index in days.indices) {
                        val position = point(index)
                        if (index > 0) drawLine(scheme.primary, point(index - 1), position, 2.dp.toPx(), StrokeCap.Round)
                        drawCircle(scheme.primary, if (index == selected) radius else radius * .6f, position)
                    }
                    drawCircle(scheme.primary, radius * 1.8f, point(selected), style = Stroke(1.dp.toPx()))
                }
            } else if (fraction > 0f) {
                for (index in days.indices) {
                    val position = point(index)
                    val width = (slot * .60f).coerceAtMost(32.dp.toPx())
                    val height = (baseline - position.y).coerceAtLeast(2.dp.toPx()) * fraction
                    val color = if(index == selected) scheme.primary else if(days[index].second > 0) scheme.secondary else scheme.outlineVariant
                    drawRoundRect(color, Offset(position.x - width / 2, baseline - height), Size(width, height), CornerRadius(2.dp.toPx()))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for(date in listOf(days.first().first, days.last().first).distinct()) Text("${date.monthValue}/${date.dayOfMonth}", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable private fun ReadingCalendar(days: List<Pair<LocalDate, Long>>, selected: Int?, report: ReadingReport,
    today: LocalDate, monthly: Boolean, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val peak = days.maxOf { it.second }.coerceAtLeast(1L)
    val leading = days.first().first.dayOfWeek.value - 1
    val cells = if(monthly) days.first().first.lengthOfMonth() else days.size
    val shape = appRoundedCornerShape(10.dp)
    Column(Modifier.testTag("reading-trend-calendar"), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row { "一二三四五六日".forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text(it.toString(), style = MaterialTheme.typography.labelMedium) } } }
        repeat((leading + cells + 6) / 7) { week -> Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(7) { weekday ->
                val index = week * 7 + weekday - leading
                if(index !in 0 until cells) Spacer(Modifier.weight(1f))
                else if(index !in days.indices) Box(Modifier.weight(1f).heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                    Text((index + 1).toString(), color = scheme.onSurface.copy(alpha = .38f), style = MaterialTheme.typography.labelMedium)
                } else {
                    val (date, millis) = days[index]
                    val active = index == selected
                    val fill = if(millis == 0L) scheme.surface else lerp(scheme.primaryContainer, scheme.primary, millis.toFloat() / peak * .55f)
                    val ink = inkOn(fill)
                    Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(shape).background(fill)
                        .then(if(active) Modifier.border(2.dp, ink, shape) else Modifier)
                        .motionClickable { onSelect(index) }
                        .semantics {
                            role = Role.Button
                            this.selected = active
                            onClick(label = if(active) "查看当天明细" else "选中日期", action = null)
                            contentDescription = "${date.monthValue} 月 ${date.dayOfMonth} 日，${formatReadingTime(millis)}"
                            stateDescription = listOfNotNull("今天".takeIf { date == today }, "已达标".takeIf { report.metGoal(millis) },
                                "有读完记录".takeIf { date in report.finishedDays }).joinToString("，")
                        }, contentAlignment = Alignment.Center) {
                        Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.labelMedium, color = ink,
                            fontWeight = if(date == today) androidx.compose.ui.text.font.FontWeight.Bold else null)
                        if(date == today) Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
                            .size(12.dp, 2.dp).background(ink, CircleShape))
                        if(report.metGoal(millis)) Spacer(Modifier.align(Alignment.TopEnd).padding(4.dp)
                            .size(5.dp).background(ink, CircleShape))
                    }
                }
            }
        } }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if(selected != null) {
                val (date, millis) = days[selected]
                Text("${date.monthValue}/${date.dayOfMonth} · ${compactTime(millis)}", Modifier.weight(1f).testTag("reading-calendar-selection"),
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                if(report.goalMinutes > 0) Text("● 达标", style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.weight(1f))
            }
            Text("少", style = MaterialTheme.typography.labelSmall)
            for(level in 0..3) Spacer(Modifier.size(10.dp).background(if(level == 0) scheme.surface
                else lerp(scheme.primaryContainer, scheme.primary, .55f * level / 3), shape))
            Text("多", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable internal fun ReadingBookPie(report: ReadingReport) {
    val slices = remember(report) { report.bookSlices() }
    val scheme = MaterialTheme.colorScheme
    val colors = listOf(scheme.primary, lerp(scheme.primary, scheme.surface, .38f), scheme.tertiary,
        lerp(scheme.tertiary, scheme.surface, .58f), scheme.onSurface, scheme.outlineVariant)
    val progress = rememberReadingChartProgress()
    ProfileDetailCard(Modifier.testTag("reading-book-pie")) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(144.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 22.dp.toPx()
                    val inset = Offset(stroke / 2, stroke / 2)
                    val ring = Size(size.width - stroke, size.height - stroke)
                    val visibleAngle = 360f * progress()
                    var start = 0f
                    for((index, slice) in slices.withIndex()) {
                        if (start >= visibleAngle) break
                        val sweep = (slice.millis.toDouble() / report.totalMillis * 360).toFloat()
                        val revealed = minOf(sweep, visibleAngle - start)
                        drawArc(colors[index], start - 90f, revealed, false, inset, ring, style = Stroke(stroke))
                        if(slices.size > 1) drawArc(scheme.surfaceContainerLow, start - 90f,
                            minOf(1.5f, sweep / 8, revealed), false, inset, ring, style = Stroke(stroke))
                        start += sweep
                    }
                }
                Text("${report.books.size} 本", style = MaterialTheme.typography.titleMedium)
            }
            slices.forEachIndexed { index, slice -> Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.size(12.dp).background(colors[index], CircleShape).border(1.dp, scheme.outlineVariant, CircleShape))
                Text(slice.title.ifBlank { "未命名作品" }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text("${formatReadingTime(slice.millis)} · ${slice.millis * 100 / report.totalMillis}%", style = MaterialTheme.typography.labelMedium)
            } }
        }
    }
}
