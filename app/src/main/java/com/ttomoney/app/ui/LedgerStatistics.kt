package com.ttomoney.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ttomoney.app.data.EntryKind
import com.ttomoney.app.data.LedgerEntry
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

internal fun netMoney(value: Long): String = when {
    value < 0 -> "−" + money(-value)
    value > 0 -> "+" + money(value)
    else -> "0"
}

private enum class StatisticsTab(val label: String) {
    SUMMARY("월간 요약"), CATEGORIES("분류별 지출"), TREND("지출 추이")
}

@Composable
internal fun LedgerStatistics(entries: List<LedgerEntry>, today: LocalDate, modifier: Modifier = Modifier) {
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    var selectedTab by rememberSaveable { mutableStateOf(StatisticsTab.SUMMARY) }
    var monthCount by rememberSaveable { mutableIntStateOf(6) }
    val month = YearMonth.parse(monthText)
    val monthlyGroups = remember(entries) { entries.groupBy { YearMonth.from(it.date) } }
    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = LedgerSpace.gutter).padding(top = LedgerSpace.gutter)) {
            Text("통계", style = LedgerType.section)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${month.year}년 ${month.monthValue}월", Modifier.weight(1f), style = LedgerType.title)
                IconButton(onClick = { monthText = month.minusMonths(1).toString() }) {
                    Icon(Icons.Outlined.ChevronLeft, "이전 달 통계")
                }
                IconButton(onClick = { monthText = month.plusMonths(1).toString() }) {
                    Icon(Icons.Outlined.ChevronRight, "다음 달 통계")
                }
            }
            LedgerChoices(StatisticsTab.entries.map { it.label }, selectedTab.ordinal,
                onSelect = { selectedTab = StatisticsTab.entries[it] })
        }
        key(selectedTab, month) {
            when (selectedTab) {
                StatisticsTab.SUMMARY -> MonthlySummary(monthlyGroups[month].orEmpty())
                StatisticsTab.CATEGORIES -> ExpenseBreakdown(monthlyGroups[month].orEmpty())
                StatisticsTab.TREND -> ExpenseTrend(month, monthCount, monthlyGroups, onMonthCount = { monthCount = it })
            }
        }
    }
}

@Composable
private fun MonthlySummary(monthly: List<LedgerEntry>) {
    val income = monthly.filter { it.kind == EntryKind.INCOME }.sumOf { it.amount }
    val spending = monthly.filter { it.kind == EntryKind.EXPENSE }.sumOf { it.amount }
    LazyColumn(contentPadding = PaddingValues(LedgerSpace.gutter)) {
        item {
            Text("순금액", style = LedgerType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LedgerNumber(netMoney(income - spending), LedgerType.display, Modifier.fillMaxWidth(), minSize = 20)
            Totals(monthly)
        }
        if (monthly.isEmpty()) item {
            Text("이달의 기록이 없어요.", style = LedgerType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ExpenseBreakdown(monthly: List<LedgerEntry>) {
    val categories = remember(monthly) {
        monthly.filter { it.kind == EntryKind.EXPENSE }
            .groupingBy { it.category }.fold(0L) { sum, entry -> sum + entry.amount }
            .toList()
            .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
    }
    val total = categories.sumOf { it.second }
    val scheme = MaterialTheme.colorScheme
    val palette = if (scheme.surface == LedgerDarkSurface) {
        listOf(scheme.primary, Color(0xFF96B6DC), Color(0xFFDBC28C), Color(0xFFC3ACD3), Color(0xFFDBA599))
    } else {
        listOf(scheme.primary, Color(0xFF5D7DA4), Color(0xFFC19A58), Color(0xFF9578AA), Color(0xFFB97668))
    }
    val chartSegments = categories.take(palette.size).mapIndexed { index, (_, amount) -> palette[index] to amount }
    val rest = categories.drop(palette.size).sumOf { it.second }
    val restColor = scheme.outline
    LazyColumn(
        contentPadding = PaddingValues(LedgerSpace.gutter),
        verticalArrangement = Arrangement.spacedBy(LedgerSpace.related),
    ) {
        if (total == 0L) {
            item {
                Text("이달의 지출 기록이 없어요.", style = LedgerType.caption, color = scheme.onSurfaceVariant)
            }
        } else {
            item {
                ExpenseDonut(
                    total,
                    if (rest == 0L) chartSegments else chartSegments + (restColor to rest),
                    modifier = Modifier.fillMaxWidth().padding(vertical = LedgerSpace.related),
                )
                if (rest > 0) {
                    Text("원형 그래프에서 나머지 분류는 하나로 묶었어요.", style = LedgerType.caption, color = scheme.onSurfaceVariant)
                }
            }
            items(categories.size, key = { index -> categories[index].first }) { index ->
                val (category, amount) = categories[index]
                Row(Modifier.fillMaxWidth().padding(vertical = LedgerSpace.tight), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).background(palette.getOrElse(index) { restColor }, CircleShape).clearAndSetSemantics {})
                    Spacer(Modifier.width(LedgerSpace.related))
                    Text(category, Modifier.weight(1f), style = LedgerType.title)
                    Text(String.format(Locale.KOREA, "%.1f%%", amount * 100.0 / total),
                        style = LedgerType.caption, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.width(LedgerSpace.related))
                    LedgerNumber(money(amount), LedgerType.amount, Modifier.weight(1f), align = TextAlign.End)
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun ExpenseDonut(total: Long, segments: List<Pair<Color, Long>>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(208.dp).clearAndSetSemantics {}) {
            val width = 24.dp.toPx()
            val inset = Offset(width / 2, width / 2)
            val diameter = Size(size.width - width, size.height - width)
            var angle = -90f
            segments.forEach { (color, amount) ->
                val sweep = (360.0 * amount / total).toFloat()
                drawArc(color, angle, sweep, false, inset, diameter, style = Stroke(width))
                angle += sweep
            }
        }
        Column(Modifier.widthIn(max = 140.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("총 지출", style = LedgerType.caption, color = scheme.onSurfaceVariant)
            LedgerNumber(money(total), LedgerType.title, Modifier.fillMaxWidth(), align = TextAlign.Center, minSize = 11)
        }
    }
}

@Composable
private fun ExpenseTrend(
    month: YearMonth,
    monthCount: Int,
    monthlyGroups: Map<YearMonth, List<LedgerEntry>>,
    onMonthCount: (Int) -> Unit,
) {
    val ranges = listOf(3, 6, 12)
    val trend = remember(month, monthCount, monthlyGroups) {
        (monthCount - 1 downTo 0).map { offset ->
            val target = month.minusMonths(offset.toLong())
            target to monthlyGroups[target].orEmpty().filter { it.kind == EntryKind.EXPENSE }.sumOf { it.amount }
        }
    }
    val peak = trend.maxOf { it.second }.coerceAtLeast(1)
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        contentPadding = PaddingValues(LedgerSpace.gutter),
        verticalArrangement = Arrangement.spacedBy(LedgerSpace.row),
    ) {
        item {
            Text("최근 ${monthCount}개월 월간 지출", style = LedgerType.section)
            Row(horizontalArrangement = Arrangement.spacedBy(LedgerSpace.related)) {
                ranges.forEach { count ->
                    FilterChip(selected = monthCount == count, onClick = { onMonthCount(count) },
                        label = { Text("${count}개월") })
                }
            }
        }
        items(trend, key = { it.first.toString() }) { (target, amount) ->
            Column(verticalArrangement = Arrangement.spacedBy(LedgerSpace.tight)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${target.year}년 ${target.monthValue}월", Modifier.weight(1f), style = LedgerType.caption)
                    LedgerNumber(money(amount), LedgerType.amount, Modifier.weight(1f), align = TextAlign.End)
                }
                Box(Modifier.fillMaxWidth().height(4.dp).clearAndSetSemantics {}
                    .background(colors.surfaceVariant, RoundedCornerShape(2.dp))) {
                    Box(Modifier.fillMaxWidth((amount.toDouble() / peak).toFloat()).fillMaxHeight()
                        .background(if (target == month) colors.primary else colors.outline, RoundedCornerShape(2.dp)))
                }
            }
        }
    }
}
