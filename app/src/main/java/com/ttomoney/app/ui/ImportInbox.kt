package com.ttomoney.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ttomoney.app.data.ImportCandidate
import com.ttomoney.app.imports.NotificationSource

@Composable
internal fun ImportInbox(model: LedgerViewModel, pending: List<ImportCandidate>, modifier: Modifier) {
    val excluded by model.excludedImports.collectAsStateWithLifecycle()
    var showExcluded by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<ImportCandidate?>(null) }
    var excludeMerchant by remember { mutableStateOf<ImportCandidate?>(null) }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = LedgerSpace.gutter,
            end = LedgerSpace.gutter,
            top = LedgerSpace.section,
            bottom = LedgerSpace.gutter,
        ),
    ) {
        item {
            Text("확인함", style = LedgerType.section)
            Spacer(Modifier.height(LedgerSpace.related))
            LedgerChoices(
                labels = listOf("대기 ${pending.size}", "제외 ${excluded.size}"),
                selectedIndex = if (showExcluded) 1 else 0,
                onSelect = { showExcluded = it == 1 },
            )
        }
        val displayed = if (showExcluded) excluded else pending
        if (displayed.isEmpty()) item {
            Text(if (showExcluded) "제외한 내역이 없어요." else "확인할 내역이 없어요.",
                Modifier.padding(vertical = LedgerSpace.section),
                style = LedgerType.title, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(displayed, key = { it.id }) { candidate ->
            Row(
                Modifier.fillMaxWidth().clickable { selected = candidate }
                    .heightIn(min = LedgerSpace.target).padding(vertical = LedgerSpace.row),
                horizontalArrangement = Arrangement.spacedBy(LedgerSpace.row),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1.6f), verticalArrangement = Arrangement.spacedBy(LedgerSpace.tight)) {
                    Text(candidate.merchant ?: "결제 알림", style = LedgerType.title)
                    candidate.reason?.let {
                        Text(it, style = LedgerType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                candidate.amount?.let {
                    Text(money(it), Modifier.weight(1f), style = LedgerType.amount, maxLines = 1,
                        textAlign = TextAlign.End,
                        autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = LedgerType.amount.fontSize))
                }
            }
            HorizontalDivider()
        }
    }
    selected?.let { candidate ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(candidate.merchant ?: "결제 알림") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(LedgerSpace.related)) {
                    candidate.amount?.let { Text(money(it), style = LedgerType.total) }
                    val details = listOfNotNull(NotificationSource.find(candidate.source)?.label, candidate.date)
                    if (details.isNotEmpty()) Text(details.joinToString("  "), style = LedgerType.caption)
                    if (details.isEmpty() && candidate.amount == null) Text("거래 정보가 부족해요.", style = LedgerType.caption)
                    candidate.reason?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    if (!showExcluded && !candidate.merchant.isNullOrBlank()) {
                        TextButton(onClick = { selected = null; excludeMerchant = candidate }) { Text("이 가맹점 제외") }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    selected = null
                    if (showExcluded) model.reopen(candidate) else model.review(candidate)
                }) { Text(if (showExcluded) "확인함으로 복원" else "내역 확인") }
            },
            dismissButton = {
                if (showExcluded) TextButton(onClick = { selected = null }) { Text("닫기") }
                else TextButton(onClick = { selected = null; model.exclude(candidate) }) { Text("이번만 제외") }
            },
        )
    }
    excludeMerchant?.let { candidate ->
        MerchantExclusionDialog(
            merchant = requireNotNull(candidate.merchant),
            fromInbox = true,
            onDismiss = { excludeMerchant = null },
            onConfirm = {
                model.addMerchantExclusion(requireNotNull(candidate.merchant), candidate)
                excludeMerchant = null
            },
        )
    }
}

@Composable
internal fun MerchantExclusionDialog(merchant: String, fromInbox: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("이 가맹점을 제외할까요?") },
        text = {
            val timing = if (fromInbox) "이번 결제부터" else "다음 결제부터"
            Text("${timing} ‘${merchant}’ 알림을 제외 내역으로 보내요. 설정에서 해제할 수 있어요.")
        },
        confirmButton = { Button(onClick = onConfirm) { Text("가맹점 제외") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}
