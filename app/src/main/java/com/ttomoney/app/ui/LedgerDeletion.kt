package com.ttomoney.app.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import com.ttomoney.app.data.LedgerEntry
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

internal data class LedgerDeletion(val label: String, val ids: Set<String>)

@Composable
internal fun ConfirmLedgerDeletion(
    deletion: LedgerDeletion,
    model: LedgerViewModel,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit,
) {
    var deleting by remember(deletion) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        title = { Text("${deletion.ids.size}건을 삭제할까요?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(LedgerSpace.related)) {
                Text(deletion.label, style = LedgerType.title)
                Text("기록과 첨부 사진을 삭제해요. 삭제한 기록은 복구할 수 없어요.")
            }
        },
        confirmButton = {
            Button(
                enabled = !deleting,
                onClick = {
                    deleting = true
                    scope.launch {
                        if (model.deleteEntries(deletion.ids)) onSuccess() else deleting = false
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
            ) { Text(if (deleting) "삭제 중" else "삭제") }
        },
        dismissButton = { TextButton(enabled = !deleting, onClick = onDismiss) { Text("취소") } },
    )
}

private enum class DeletionRange(val label: String) {
    DAY("특정 날짜"), MONTH("특정 월"), ALL("전체"),
}

@Composable
internal fun LedgerDeletionSettings(entries: List<LedgerEntry>, dark: Boolean, onDelete: (LedgerDeletion) -> Unit) {
    val context = LocalContext.current
    val today = LocalDate.now(ZoneId.of("Asia/Seoul"))
    var rangeName by rememberSaveable { mutableStateOf(DeletionRange.DAY.name) }
    var dateText by rememberSaveable { mutableStateOf(today.toString()) }
    var monthPicker by rememberSaveable { mutableStateOf(false) }
    val range = DeletionRange.valueOf(rangeName)
    val anchor = LocalDate.parse(dateText)
    val matches = remember(entries, range, anchor) {
        when (range) {
            DeletionRange.DAY -> entries.filter { it.date == anchor }
            DeletionRange.MONTH -> entries.filter { it.date >= anchor.withDayOfMonth(1) && it.date < anchor.withDayOfMonth(1).plusMonths(1) }
            DeletionRange.ALL -> entries
        }
    }
    val label = when (range) {
        DeletionRange.DAY -> LedgerPeriod.DAY.title(anchor)
        DeletionRange.MONTH -> LedgerPeriod.MONTH.title(anchor)
        DeletionRange.ALL -> "전체 거래"
    }
    Column(Modifier.padding(bottom = LedgerSpace.row), verticalArrangement = Arrangement.spacedBy(LedgerSpace.related)) {
        LedgerChoices(DeletionRange.entries.map { it.label }, range.ordinal,
            onSelect = { rangeName = DeletionRange.entries[it].name })
        if (range == DeletionRange.MONTH) {
            TextButton(onClick = { monthPicker = true }) { Text("월 선택 · $label") }
        } else if (range == DeletionRange.DAY) {
            TextButton(onClick = {
                DatePickerDialog(context,
                    if (dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert,
                    { _, year, month, day -> dateText = LocalDate.of(year, month + 1, day).toString() },
                    anchor.year, anchor.monthValue - 1, anchor.dayOfMonth,
                ).show()
            }) { Text("날짜 선택 · $label") }
        }
        Text(if (matches.isEmpty()) "삭제할 기록이 없어요." else "${matches.size}건의 기록",
            style = LedgerType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(enabled = matches.isNotEmpty(), onClick = {
            onDelete(LedgerDeletion(label, matches.map { it.id }.toSet()))
        }) { Text("삭제 범위 확인") }
    }
    if (monthPicker) {
        var year by rememberSaveable { mutableIntStateOf(anchor.year) }
        AlertDialog(
            onDismissRequest = { monthPicker = false },
            title = { Text("삭제할 월 선택") },
            text = {
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { year-- }) { Icon(Icons.Outlined.ChevronLeft, "이전 해") }
                        Text("${year}년", Modifier.weight(1f))
                        IconButton(onClick = { year++ }) { Icon(Icons.Outlined.ChevronRight, "다음 해") }
                    }
                    (1..12).chunked(3).forEach { months ->
                        Row(Modifier.fillMaxWidth()) {
                            months.forEach { month ->
                                TextButton(modifier = Modifier.weight(1f), onClick = {
                                    dateText = LocalDate.of(year, month, 1).toString()
                                    monthPicker = false
                                }) { Text("${month}월") }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { monthPicker = false }) { Text("취소") } },
        )
    }
}
