package com.ttomoney.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ttomoney.app.data.EntryKind
import com.ttomoney.app.data.LedgerEntry
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

internal fun netMoney(value: Long): String = when {
    value < 0 -> "−" + money(-value)
    value > 0 -> "+" + money(value)
    else -> "0"
}

@Composable
internal fun LedgerStatistics(entries: List<LedgerEntry>, today: LocalDate, modifier: Modifier = Modifier) {
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val month = YearMonth.parse(monthText)
    val monthlyGroups = remember(entries) { entries.groupBy { YearMonth.from(it.date) } }
    val monthly = monthlyGroups[month].orEmpty()
    val expenses = monthly.filter { it.kind == EntryKind.EXPENSE }
    val spending = expenses.sumOf { it.amount }
    val net = monthly.filter { it.kind == EntryKind.INCOME }.sumOf { it.amount } - spending
    val categories = remember(monthly) {
        monthly.filter { it.kind == EntryKind.EXPENSE }.groupBy { it.category }
            .map { (name, rows) -> name to rows.sumOf { it.amount } }
            .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
    }
    val trend = (5 downTo 0).map { offset ->
        val target = month.minusMonths(offset.toLong())
        target to monthlyGroups[target].orEmpty().filter { it.kind == EntryKind.EXPENSE }.sumOf { it.amount }
    }
    val peak = trend.maxOf { it.second }.coerceAtLeast(1)
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(LedgerSpace.gutter),
        verticalArrangement = Arrangement.spacedBy(LedgerSpace.row),
    ) {
        item {
            Text("통계", style = LedgerType.section)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(month.format(DateTimeFormatter.ofPattern("yyyy년 M월")), Modifier.weight(1f), style = LedgerType.title)
                IconButton(onClick = { monthText = month.minusMonths(1).toString() }) { Icon(Icons.Outlined.ChevronLeft, "이전 달 통계") }
                IconButton(onClick = { monthText = month.plusMonths(1).toString() }) { Icon(Icons.Outlined.ChevronRight, "다음 달 통계") }
            }
            Text("순금액", style = LedgerType.caption, color = colors.onSurfaceVariant)
            LedgerNumber(netMoney(net), LedgerType.display, Modifier.fillMaxWidth(), minSize = 20)
            Totals(monthly)
            HorizontalDivider()
        }
        item {
            Text("최근 6개월 지출", style = LedgerType.section)
            trend.forEach { (target, amount) ->
                val fraction = (amount.toDouble() / peak).toFloat()
                Column(Modifier.fillMaxWidth().padding(top = LedgerSpace.related),
                    verticalArrangement = Arrangement.spacedBy(LedgerSpace.tight)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${target.year}년 ${target.monthValue}월", Modifier.weight(1f), style = LedgerType.caption)
                        LedgerNumber(money(amount), LedgerType.amount, Modifier.weight(1f), align = TextAlign.End)
                    }
                    Box(Modifier.fillMaxWidth().height(4.dp).clearAndSetSemantics {}
                        .background(colors.surfaceVariant, RoundedCornerShape(2.dp))) {
                        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight()
                            .background(if (target == month) colors.primary else colors.outline, RoundedCornerShape(2.dp)))
                    }
                }
            }
        }
        item {
            HorizontalDivider(Modifier.padding(vertical = LedgerSpace.row))
            Text("분류별 지출", style = LedgerType.section)
            if (categories.isEmpty()) Text("이달의 지출 기록이 없어요.", Modifier.padding(top = LedgerSpace.related),
                style = LedgerType.caption, color = colors.onSurfaceVariant)
        }
        items(categories, key = { it.first }) { (category, amount) ->
            Row(Modifier.fillMaxWidth().padding(vertical = LedgerSpace.tight), verticalAlignment = Alignment.CenterVertically) {
                Text(category, Modifier.weight(1f), style = LedgerType.title)
                val percent = (amount * 100.0 / spending).let { kotlin.math.round(it * 10) / 10 }
                Text("$percent%", style = LedgerType.caption, color = colors.onSurfaceVariant)
                Spacer(Modifier.width(LedgerSpace.related))
                LedgerNumber(money(amount), LedgerType.amount, Modifier.weight(1f), align = TextAlign.End)
            }
            HorizontalDivider()
        }
    }
}
