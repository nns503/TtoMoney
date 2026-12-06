package com.ttomoney.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ttomoney.app.data.EntryKind
import com.ttomoney.app.data.LedgerEntry
import java.time.LocalDate
import java.util.Locale

@Composable
internal fun LedgerCalendar(
    anchor: LocalDate,
    entries: List<LedgerEntry>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onMonth: (() -> Unit)?,
    onDay: (LocalDate) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val start = if (expanded) anchor.withDayOfMonth(1) else LedgerPeriod.WEEK.start(anchor)
    val length = if (expanded) start.lengthOfMonth() else 7
    val end = start.plusDays(length.toLong())
    val expenses = remember(entries, start, end) {
        entries.filter { it.kind == EntryKind.EXPENSE && it.date >= start && it.date < end }
            .groupingBy { it.date }.fold(0L) { sum, entry -> sum + entry.amount }
    }
    val dates = List<LocalDate?>(start.dayOfWeek.value - 1) { null } +
        List(length) { start.plusDays(it.toLong()) }

    if (onMonth != null) {
        TextButton(onClick = onMonth, contentPadding = PaddingValues(horizontal = LedgerSpace.related)) {
            Text("${anchor.year}년 ${anchor.monthValue}월", style = LedgerType.caption)
        }
    } else {
        Spacer(Modifier.height(LedgerSpace.row))
    }
    Row(Modifier.fillMaxWidth()) {
        listOf("월", "화", "수", "목", "금", "토", "일").forEach { day ->
            Text(day, Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.sp, color = scheme.onSurfaceVariant)
        }
    }
    dates.chunked(7).forEach { week ->
        Row(Modifier.fillMaxWidth()) {
            (week + List(7 - week.size) { null }).forEach { date ->
                if (date == null) {
                    Spacer(Modifier.weight(1f))
                } else {
                    val selected = date == anchor
                    Column(
                        Modifier.weight(1f).heightIn(min = 44.dp)
                            .background(if (selected) scheme.primaryContainer else Color.Transparent, RoundedCornerShape(8.dp))
                            .selectable(selected = selected, onClick = { onDay(date) })
                            .semantics { contentDescription = date.toString() }
                            .padding(vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val color = if (selected) scheme.onPrimaryContainer else scheme.onSurface
                        Text(date.dayOfMonth.toString(), fontSize = 12.sp, color = color,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        expenses[date]?.let { Text(compactExpense(it), fontSize = 10.sp, color = color, maxLines = 1) }
                    }
                }
            }
        }
    }
    val actionBackground = if (expanded) Modifier else Modifier.background(
        Brush.verticalGradient(
            0f to Color.Transparent,
            0.5f to scheme.primaryContainer.copy(alpha = 0.28f),
            1f to Color.Transparent,
        ),
    )
    Box(Modifier.fillMaxWidth().then(actionBackground), contentAlignment = Alignment.Center) {
        TextButton(onClick = onToggle) {
            Text(if (expanded) "달력 접기" else "달력 펼치기", style = LedgerType.caption)
            Spacer(Modifier.width(LedgerSpace.tight))
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(16.dp))
        }
    }
}

@Composable
internal fun LedgerMonthPicker(
    initialYear: Int,
    title: String,
    onDismiss: () -> Unit,
    onMonth: (LocalDate) -> Unit,
) {
    var year by rememberSaveable { mutableIntStateOf(initialYear) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { year-- }) { Icon(Icons.Outlined.ChevronLeft, "이전 해") }
                    Text("${year}년", Modifier.weight(1f), textAlign = TextAlign.Center)
                    IconButton(onClick = { year++ }) { Icon(Icons.Outlined.ChevronRight, "다음 해") }
                }
                (1..12).chunked(3).forEach { months ->
                    Row(Modifier.fillMaxWidth()) {
                        months.forEach { month ->
                            TextButton(modifier = Modifier.weight(1f), onClick = { onMonth(LocalDate.of(year, month, 1)) }) {
                                Text("${month}월")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

private fun compactExpense(expense: Long): String = when {
    expense >= 100_000_000 -> "−${String.format(Locale.KOREA, "%.1f", expense / 100_000_000.0)}억"
    expense >= 10_000 -> "−${String.format(Locale.KOREA, "%.1f", expense / 10_000.0)}만"
    else -> "−${money(expense)}"
}
