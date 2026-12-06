@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.ttomoney.app.ui

import android.app.DatePickerDialog
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ttomoney.app.data.DraftPhoto
import com.ttomoney.app.data.EntryKind
import com.ttomoney.app.data.LedgerEntry
import com.ttomoney.app.data.LedgerShare
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest

internal fun money(value: Long): String = NumberFormat.getIntegerInstance(Locale.KOREA).format(value)
internal fun signed(entry: LedgerEntry) = (if (entry.kind == EntryKind.INCOME) "+" else "−") + money(entry.amount)

@Composable
fun LedgerApp(model: LedgerViewModel) {
    val dark by model.darkMode.collectAsStateWithLifecycle()
    val colors = if (dark) darkColorScheme(
        primary = Color(0xFFBAD1BC), onPrimary = Color(0xFF1B2B20),
        primaryContainer = Color(0xFF334B38), onPrimaryContainer = Color(0xFFD4E8D5),
        secondary = Color(0xFFBAD1BC), onSecondary = Color(0xFF1B2B20),
        secondaryContainer = Color(0xFF334B38), onSecondaryContainer = Color(0xFFD4E8D5),
        background = Color(0xFF191C1A), surface = Color(0xFF191C1A),
        surfaceVariant = Color(0xFF252C27), onSurfaceVariant = Color(0xFFADB8B0),
        onSurface = Color(0xFFE4EAE4), outlineVariant = Color(0xFF3C483F),
    ) else lightColorScheme(
        primary = Color(0xFF47634A), onPrimary = Color.White,
        primaryContainer = Color(0xFFE5EDE4), onPrimaryContainer = Color(0xFF2B4430),
        secondary = Color(0xFF47634A), onSecondary = Color.White,
        secondaryContainer = Color(0xFFE5EDE4), onSecondaryContainer = Color(0xFF2B4430),
        background = Color.White, surface = Color.White,
        surfaceVariant = Color(0xFFF6F8F6), onSurfaceVariant = Color(0xFF667169),
        onSurface = Color(0xFF171B18), outlineVariant = Color(0xFFE8EDE9),
    )
    MaterialTheme(colorScheme = colors) { LedgerContent(model, dark) }
}

@Composable
private fun LedgerContent(model: LedgerViewModel, dark: Boolean) {
    val entries by model.entries.collectAsStateWithLifecycle()
    val ready by model.ready.collectAsStateWithLifecycle()
    val error by model.loadError.collectAsStateWithLifecycle()
    val editor by model.editor.collectAsStateWithLifecycle()
    val selectedEntry by model.selected.collectAsStateWithLifecycle()
    val pendingImports by model.pendingImports.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf("홈") }
    var periodName by rememberSaveable { mutableStateOf(LedgerPeriod.MONTH.name) }
    val period = LedgerPeriod.valueOf(periodName)
    val today = LocalDate.now(ZoneId.of("Asia/Seoul"))
    var anchorText by rememberSaveable { mutableStateOf(today.toString()) }
    var selectedText by rememberSaveable { mutableStateOf(today.toString()) }
    val anchor = LocalDate.parse(anchorText)
    val selectedDate = LocalDate.parse(selectedText)
    var calendar by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val showCalendarReturn by remember { derivedStateOf { listState.firstVisibleItemIndex >= 4 } }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var jumpTo by remember { mutableStateOf<LocalDate?>(null) }
    var previewPhoto by remember { mutableStateOf<String?>(null) }
    var dismissedImportsAt by rememberSaveable { mutableLongStateOf(Long.MIN_VALUE) }
    var sharePeriod by rememberSaveable { mutableStateOf(false) }
    var preparingShare by remember { mutableStateOf(false) }
    var shareError by remember { mutableStateOf(false) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var hasNotificationAccess by remember(context) {
        mutableStateOf(context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context))
    }
    DisposableEffect(lifecycle, context) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                hasNotificationAccess = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val visible = remember(entries, period, anchor) {
        entries.filter { it.date >= period.start(anchor) && it.date < period.endExclusive(anchor) }
    }
    val groups = remember(visible, calendar, selectedDate, period, anchor) {
        val mapped = visible.groupBy { it.date }.toMutableMap()
        if (calendar && selectedDate >= period.start(anchor) && selectedDate < period.endExclusive(anchor)) {
            mapped.putIfAbsent(selectedDate, emptyList())
        }
        mapped.toSortedMap(compareByDescending { it })
    }
    LaunchedEffect(jumpTo, groups) {
        val target = jumpTo ?: return@LaunchedEffect
        var index = if (calendar) 4 else 3
        for ((date, rows) in groups) {
            if (date == target) { listState.animateScrollToItem(index); break }
            index += 1 + maxOf(1, rows.size)
        }
        jumpTo = null
    }
    LaunchedEffect(model) {
        model.effects.collectLatest { effect ->
            when (effect) {
                is LedgerEffect.Message -> snackbar.showSnackbar(effect.text)
                is LedgerEffect.Deleted -> {
                    var undoRequested = false
                    try {
                        val result = snackbar.showSnackbar("내역을 삭제했어요.", "실행 취소", duration = SnackbarDuration.Long)
                        if (result == SnackbarResult.ActionPerformed) {
                            undoRequested = true
                            model.undoDelete(effect.entry)
                        }
                    } finally {
                        if (!undoRequested) model.finishDelete(effect.entry)
                    }
                }
            }
        }
    }
    fun resetPosition() { scope.launch { listState.scrollToItem(0) } }
    fun chooseDate() {
        DatePickerDialog(context, if (dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert, { _, year, month, day ->
            val chosen = LocalDate.of(year, month + 1, day)
            anchorText = chosen.toString(); selectedText = chosen.toString(); resetPosition()
        }, anchor.year, anchor.monthValue - 1, anchor.dayOfMonth).show()
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                if ((tab == "홈" || tab == "내역") && ready) {
                    HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (tab == "내역" && calendar && showCalendarReturn) {
                            TextButton(onClick = { scope.launch { listState.animateScrollToItem(0) } }) { Text("달력으로", fontSize = 12.sp) }
                        }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = { model.openEditor() },
                            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "기록 추가" },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("기록하기", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    listOf(
                        "홈" to Icons.Outlined.Home,
                        "내역" to Icons.Outlined.AccountBalanceWallet,
                        "확인함" to Icons.Outlined.Inbox,
                        "설정" to Icons.Outlined.Tune,
                    ).forEach { (name, icon) ->
                        NavigationBarItem(selected = tab == name, onClick = { tab = name }, icon = {
                            BadgedBox(badge = {
                                if (name == "확인함" && pendingImports.isNotEmpty()) {
                                    Badge { Text(pendingImports.size.toString()) }
                                }
                            }) { Icon(icon, null) }
                        }, label = { Text(name, fontSize = 11.sp) })
                    }
                }
            }
        },
    ) { insets ->
        when (tab) {
            "설정" -> LedgerSettings(model, dark, hasNotificationAccess, Modifier.padding(insets))
            "확인함" -> ImportInbox(model, pendingImports, Modifier.padding(insets))
            else -> when {
                error != null -> Column(Modifier.padding(insets).padding(24.dp)) {
                    Text(requireNotNull(error)); Button(onClick = model::load) { Text("다시 시도") }
                }
                !ready -> Box(Modifier.padding(insets).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                tab == "홈" -> LedgerHome(
                    entries = entries,
                    today = today,
                    pendingCount = pendingImports.size,
                    onHistory = { tab = "내역" },
                    onToday = {
                        anchorText = today.toString()
                        selectedText = anchorText
                        periodName = LedgerPeriod.DAY.name
                        tab = "내역"
                        resetPosition()
                    },
                    onInbox = { tab = "확인함" },
                    onEntry = model::select,
                    modifier = Modifier.padding(insets),
                )
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.padding(insets).fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
                ) {
                    item(key = "period") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { val next = period.shift(anchor, -1); anchorText = next.toString(); selectedText = next.toString(); resetPosition() }) { Icon(Icons.Outlined.ChevronLeft, "이전 기간") }
                            Text(period.title(anchor), Modifier.weight(1f).clickable(onClick = ::chooseDate).padding(vertical = 12.dp), fontSize = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 1)
                            IconButton(onClick = { val next = period.shift(anchor, 1); anchorText = next.toString(); selectedText = next.toString(); resetPosition() }) { Icon(Icons.Outlined.ChevronRight, "다음 기간") }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            LedgerPeriod.entries.forEach { option ->
                                FilterChip(
                                    selected = period == option,
                                    onClick = { periodName = option.name; anchorText = selectedText; resetPosition() },
                                    label = { Text(option.label, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    item(key = "totals") {
                        Totals(visible)
                        TextButton(enabled = visible.isNotEmpty(), onClick = {
                            sharePeriod = true
                            shareError = false
                        }) { Text("이 기간 공유", fontSize = 12.sp) }
                        val newestPending = pendingImports.maxOfOrNull { it.updatedAt }
                        if (newestPending != null && dismissedImportsAt < newestPending) {
                            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(8.dp)), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { tab = "확인함" }, modifier = Modifier.weight(1f)) {
                                    Text("확인할 내역 ${pendingImports.size}건", fontSize = 12.sp)
                                }
                                TextButton(onClick = { dismissedImportsAt = newestPending }) { Text("닫기", fontSize = 12.sp) }
                            }
                        }
                    }
                    item(key = "view") {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${visible.size}건의 내역", fontSize = 12.sp)
                                TextButton(onClick = { anchorText = today.toString(); selectedText = today.toString(); resetPosition() }) { Text("오늘로", fontSize = 11.sp) }
                            }
                            Row {
                                TextButton(onClick = { calendar = false; resetPosition() }) { Text("목록", fontSize = 12.sp, fontWeight = if (!calendar) FontWeight.Bold else FontWeight.Normal) }
                                TextButton(onClick = { calendar = true; resetPosition() }) { Text("달력", fontSize = 12.sp, fontWeight = if (calendar) FontWeight.Bold else FontWeight.Normal) }
                            }
                        }
                    }
                    if (calendar) item(key = "calendar") {
                        CalendarGrid(period, anchor, selectedDate, entries,
                            onDay = { selectedText = it.toString(); if (period == LedgerPeriod.DAY) anchorText = it.toString(); jumpTo = it },
                            onMonth = { anchorText = it.toString(); selectedText = it.toString(); periodName = LedgerPeriod.MONTH.name; resetPosition() },
                        )
                    }
                    if (groups.isEmpty()) item(key = "empty") {
                        Text("이 기간에는 기록이 없어요.", Modifier.fillMaxWidth().padding(vertical = 36.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    groups.forEach { (date, rows) ->
                        item(key = "day:$date") {
                            Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(date.format(DateTimeFormatter.ofPattern(if (period == LedgerPeriod.MONTH) "d일 E요일" else "M월 d일 E요일", Locale.KOREAN)), fontSize = 12.sp)
                                val expense = rows.filter { it.kind == EntryKind.EXPENSE }.sumOf { it.amount }
                                val income = rows.filter { it.kind == EntryKind.INCOME }.sumOf { it.amount }
                                Text(listOfNotNull(if (income > 0) "수입 ${money(income)}" else null, if (expense > 0) "지출 ${money(expense)}" else null).joinToString(" · "), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider()
                        }
                        if (rows.isEmpty()) item(key = "empty:$date") { Text("이날은 기록이 없어요.", Modifier.padding(vertical = 24.dp), fontSize = 12.sp) }
                        items(rows, key = { it.id }) { entry -> EntryRow(entry, onClick = { model.select(entry) }) }
                    }
                }
            }
        }
    }
    if (sharePeriod && tab == "내역") {
        val start = period.start(anchor)
        val end = period.endExclusive(anchor)
        val dateRange = if (start == end.minusDays(1)) "$start" else "$start ~ ${end.minusDays(1)}"
        AlertDialog(
            onDismissRequest = { if (!preparingShare) sharePeriod = false },
            title = { Text("내역 파일 공유") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("$dateRange · ${visible.size}건")
                    Text("날짜, 수입·지출, 분류, 내용, 금액이 포함돼요. 메모와 사진은 빠져요.")
                    if (shareError) Text("공유 파일을 열지 못했어요. 다시 시도해 주세요.", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = !preparingShare && visible.isNotEmpty(), onClick = {
                    preparingShare = true
                    shareError = false
                    scope.launch {
                        try {
                            val intent = withContext(Dispatchers.IO) { LedgerShare.intent(context, start, end, visible) }
                            context.startActivity(Intent.createChooser(intent, "가계부 공유"))
                            sharePeriod = false
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            shareError = true
                        } finally {
                            preparingShare = false
                        }
                    }
                }) { Text(if (preparingShare) "파일 만드는 중" else "공유하기") }
            },
            dismissButton = { TextButton(enabled = !preparingShare, onClick = { sharePeriod = false }) { Text("취소") } },
        )
    }
    editor?.let {
        EntryEditor(it, model)
        if (it.duplicateEntries.isNotEmpty()) DuplicatePaymentDialog(it.duplicateEntries, model)
    }
    selectedEntry?.let { entry ->
        val merchant by produceState<String?>(null, entry.id, entry.automatic) {
            value = if (entry.automatic) {
                try { model.recordedMerchant(entry.id) }
                catch (error: CancellationException) { throw error }
                catch (_: Exception) { null }
            } else null
        }
        var confirmExclusion by remember(entry.id) { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest = { model.select(null) }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(entry.displayTitle, fontSize = 23.sp, fontWeight = FontWeight.Medium)
                Text(signed(entry), fontSize = 30.sp, fontWeight = FontWeight.Medium)
                Text("${entry.date} · ${entry.category}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (entry.automatic) "자동 입력" else "직접 입력", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                HorizontalDivider()
                Text("메모 · 나만 보기", fontSize = 12.sp)
                Text(entry.memo.ifBlank { "메모가 없어요." })
                if (entry.photos.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(entry.photos) { name -> PhotoThumbnail(DraftPhoto(storedName = name), model.photoStore, onClick = { previewPhoto = name }) }
                }
                if (!merchant.isNullOrBlank()) TextButton(onClick = { confirmExclusion = true }) { Text("이 가맹점 제외") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { model.delete(entry) }) { Text("삭제", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { model.openEditor(entry) }) { Text("수정") }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        val merchantToExclude = merchant
        if (confirmExclusion && merchantToExclude != null) {
            MerchantExclusionDialog(merchantToExclude, fromInbox = false, onDismiss = { confirmExclusion = false }) {
                model.addMerchantExclusion(merchantToExclude)
                confirmExclusion = false
                model.select(null)
            }
        }
    }
    previewPhoto?.let { name ->
        Dialog(onDismissRequest = { previewPhoto = null }) {
            Surface(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    PhotoThumbnail(
                        DraftPhoto(storedName = name), model.photoStore, Modifier.fillMaxWidth().height(420.dp),
                        description = "확대된 첨부 사진", contentScale = ContentScale.Fit,
                    )
                    TextButton(onClick = { previewPhoto = null }, modifier = Modifier.align(Alignment.End)) { Text("닫기") }
                }
            }
        }
    }
}

@Composable
private fun LedgerHome(
    entries: List<LedgerEntry>,
    today: LocalDate,
    pendingCount: Int,
    onHistory: () -> Unit,
    onToday: () -> Unit,
    onInbox: () -> Unit,
    onEntry: (LedgerEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val start = today.withDayOfMonth(1)
    val end = start.plusMonths(1)
    val monthly = remember(entries, start) { entries.filter { it.date >= start && it.date < end } }
    val recent = remember(entries) {
        entries.sortedWith(compareByDescending<LedgerEntry> { it.date }.thenByDescending { it.createdAt }).take(3)
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 20.dp),
    ) {
        item {
            Text("이번 달", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(LedgerPeriod.MONTH.title(today), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Totals(monthly)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onToday) { Text("오늘 내역") }
                if (pendingCount > 0) {
                    FilledTonalButton(onClick = onInbox) { Text("확인할 내역 ${pendingCount}건") }
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("최근 내역", fontSize = 17.sp, fontWeight = FontWeight.Medium)
                TextButton(onClick = onHistory) { Text("전체 보기") }
            }
            if (recent.isEmpty()) {
                Text("아직 기록이 없어요.", Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(recent, key = { it.id }) { entry ->
            Text(entry.date.format(DateTimeFormatter.ofPattern("M월 d일")), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            EntryRow(entry, onClick = { onEntry(entry) })
        }
    }
}

@Composable
private fun Totals(entries: List<LedgerEntry>) {
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
        EntryKind.entries.reversed().forEach { kind ->
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(kind.label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(money(entries.filter { it.kind == kind }.sumOf { it.amount }), Modifier.fillMaxWidth(), textAlign = TextAlign.End, fontSize = 24.sp, fontWeight = FontWeight.Medium, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 24.sp))
            }
        }
    }
}

@Composable
private fun EntryRow(entry: LedgerEntry, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp).semantics(mergeDescendants = true) {
        contentDescription = "${entry.displayTitle}, ${entry.kind.label} ${money(entry.amount)}원, ${entry.category}, ${if (entry.automatic) "자동 입력" else "직접 입력"}"
    }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(entry.category, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOfNotNull(if (entry.automatic) "자동" else "수동", if (entry.memo.isNotBlank()) "메모" else null, if (entry.photos.isNotEmpty()) "사진" else null).forEach {
                    Text(it, Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(3.dp)).padding(horizontal = 3.dp), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(entry.displayTitle, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Text(signed(entry), fontSize = 20.sp, fontWeight = FontWeight.Medium)
        }
        HorizontalDivider(Modifier.padding(top = 9.dp))
    }
}

@Composable
private fun CalendarGrid(
    period: LedgerPeriod, anchor: LocalDate, selected: LocalDate, entries: List<LedgerEntry>,
    onDay: (LocalDate) -> Unit, onMonth: (LocalDate) -> Unit,
) {
    if (period == LedgerPeriod.YEAR) {
        val monthlyExpenses = remember(entries, anchor.year) {
            entries.asSequence().filter { it.date.year == anchor.year && it.kind == EntryKind.EXPENSE }
                .groupBy { it.date.monthValue }.mapValues { (_, rows) -> rows.sumOf { it.amount } }
        }
        (1..12).chunked(4).forEach { months ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                months.forEach { month ->
                    Column(
                        Modifier.weight(1f).heightIn(min = 48.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
                            .clickable { onMonth(LocalDate.of(anchor.year, month, 1)) }.padding(vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("${month}월", fontSize = 12.sp)
                        monthlyExpenses[month]?.let { Text(compactExpense(it), fontSize = 10.sp, maxLines = 1) }
                    }
                }
            }
            if (months.last() < 12) Spacer(Modifier.height(4.dp))
        }
    } else {
        val dailyExpenses = remember(entries) {
            entries.filter { it.kind == EntryKind.EXPENSE }.groupBy { it.date }
                .mapValues { (_, rows) -> rows.sumOf { it.amount } }
        }
        val start = if (period == LedgerPeriod.MONTH) anchor.withDayOfMonth(1) else LedgerPeriod.WEEK.start(anchor)
        val leading = if (period == LedgerPeriod.MONTH) start.dayOfWeek.value - 1 else 0
        val length = if (period == LedgerPeriod.MONTH) start.lengthOfMonth() else 7
        Row(Modifier.fillMaxWidth()) { listOf("월", "화", "수", "목", "금", "토", "일").forEach { Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        val cells = List<LocalDate?>(leading) { null } + List(length) { start.plusDays(it.toLong()) }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                (week + List(7 - week.size) { null }).forEach { date ->
                    if (date == null) Spacer(Modifier.weight(1f)) else Column(
                        Modifier.weight(1f).heightIn(min = 44.dp)
                            .background(if (date == selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent, RoundedCornerShape(8.dp))
                            .clickable { onDay(date) }.padding(vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(date.dayOfMonth.toString(), fontSize = 12.sp)
                        dailyExpenses[date]?.let { Text(compactExpense(it), fontSize = 10.sp, maxLines = 1) }
                    }
                }
            }
        }
    }
}


private fun compactExpense(expense: Long): String = when {
    expense >= 100_000_000 -> "−${String.format(Locale.KOREA, "%.1f", expense / 100_000_000.0)}억"
    expense >= 10_000 -> "−${String.format(Locale.KOREA, "%.1f", expense / 10_000.0)}만"
    else -> "−${money(expense)}"
}
