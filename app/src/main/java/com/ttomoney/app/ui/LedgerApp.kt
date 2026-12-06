@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.ttomoney.app.ui

import android.app.DatePickerDialog
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.core.app.NotificationManagerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
        primary = Color(0xFFB5D0BA), onPrimary = Color(0xFF182D20),
        primaryContainer = Color(0xFF263B2D), onPrimaryContainer = Color(0xFFD4E6D6),
        secondary = Color(0xFFC2CCC4), onSecondary = Color(0xFF202A23),
        secondaryContainer = Color(0xFF313B33), onSecondaryContainer = Color(0xFFE1E9E1),
        background = LedgerDarkSurface, surface = LedgerDarkSurface,
        surfaceVariant = Color(0xFF212822), onSurfaceVariant = Color(0xFFABB8AE),
        onSurface = Color(0xFFE7EDE7), outline = Color(0xFF879589), outlineVariant = Color(0xFF384239),
        surfaceContainerLow = Color(0xFF1B211C), surfaceContainer = Color(0xFF212822),
        surfaceContainerHigh = Color(0xFF2A322B), surfaceContainerHighest = Color(0xFF313B33),
    ) else lightColorScheme(
        primary = Color(0xFF315441), onPrimary = Color.White,
        primaryContainer = Color(0xFFE8F0E9), onPrimaryContainer = Color(0xFF233D2D),
        secondary = Color(0xFF56665A), onSecondary = Color.White,
        secondaryContainer = Color(0xFFEDF1ED), onSecondaryContainer = Color(0xFF263B2D),
        background = Color.White, surface = Color.White,
        surfaceVariant = Color(0xFFF4F6F3), onSurfaceVariant = Color(0xFF5C675F),
        onSurface = Color(0xFF171D18), outline = Color(0xFF78847A), outlineVariant = Color(0xFFE1E7E1),
        surfaceContainerLow = Color(0xFFF8FAF7), surfaceContainer = Color(0xFFF4F6F3),
        surfaceContainerHigh = Color(0xFFEDF1ED), surfaceContainerHighest = Color(0xFFE8EDE7),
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
    val showScrollTop by remember { derivedStateOf { listState.firstVisibleItemIndex >= 2 } }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var calendarDay by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeletion by remember { mutableStateOf<LedgerDeletion?>(null) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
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
    val groups = remember(visible) { visible.groupBy { it.date }.toSortedMap(compareByDescending { it }) }
    val selectedVisible = remember(selectedIds, visible) {
        val ids = selectedIds.toHashSet()
        visible.mapNotNull { it.id.takeIf(ids::contains) }.toSet()
    }
    fun clearSelection() { selecting = false; selectedIds = arrayListOf() }
    fun toggleEntry(id: String) {
        selectedIds = ArrayList(if (id in selectedIds) selectedIds - id else selectedIds + id)
    }
    BackHandler(tab == "내역" && selecting && pendingDeletion == null) { clearSelection() }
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
            anchorText = chosen.toString(); selectedText = chosen.toString(); clearSelection(); resetPosition()
        }, anchor.year, anchor.monthValue - 1, anchor.dayOfMonth).show()
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                if ((tab == "홈" || tab == "내역") && ready) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = LedgerSpace.gutter, vertical = LedgerSpace.related),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (tab == "내역" && !calendar && !selecting && showScrollTop) {
                            TextButton(onClick = { scope.launch { listState.animateScrollToItem(0) } }) {
                                Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(LedgerSpace.tight))
                                Text("맨 위로", style = LedgerType.caption)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (tab == "내역" && selecting) {
                            TextButton(onClick = ::clearSelection) { Text("취소") }
                            Button(enabled = selectedVisible.isNotEmpty(),
                                onClick = { pendingDeletion = LedgerDeletion("선택한 기록", selectedVisible) },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError),
                            ) { Text("${selectedVisible.size}건 삭제") }
                        } else Button(
                            onClick = { model.openEditor() },
                            modifier = Modifier.heightIn(min = LedgerSpace.target).semantics { contentDescription = "기록 추가" },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("기록하기", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().navigationBarsPadding().selectableGroup()) {
                    listOf(
                        "통계" to Icons.Outlined.BarChart,
                        "내역" to Icons.Outlined.AccountBalanceWallet,
                        "홈" to Icons.Outlined.Home,
                        "확인함" to Icons.Outlined.Inbox,
                        "설정" to Icons.Outlined.Tune,
                    ).forEach { (name, icon) ->
                        val selected = tab == name
                        val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        Column(
                            Modifier.weight(1f).heightIn(min = 64.dp).selectable(selected, role = Role.Tab) {
                                if (tab != name) clearSelection()
                                tab = name
                            }
                                .padding(vertical = LedgerSpace.related),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(LedgerSpace.tight, Alignment.CenterVertically),
                        ) {
                            BadgedBox(badge = {
                                if (name == "확인함" && pendingImports.isNotEmpty()) {
                                    Badge { Text(pendingImports.size.toString()) }
                                }
                            }) {
                                if (name == "홈") {
                                    Box(Modifier.size(width = 44.dp, height = 28.dp)
                                        .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                            RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                        Icon(icon, null, tint = if (selected) MaterialTheme.colorScheme.onPrimary else tint,
                                            modifier = Modifier.size(19.dp))
                                    }
                                } else Icon(icon, null, tint = tint, modifier = Modifier.size(21.dp))
                            }
                            Text(name, color = tint, style = LedgerType.caption, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
        },
    ) { insets ->
        when (tab) {
            "설정" -> LedgerSettings(model, dark, hasNotificationAccess, entries, ready,
                onDelete = { pendingDeletion = it }, modifier = Modifier.padding(insets))
            "확인함" -> ImportInbox(model, pendingImports, Modifier.padding(insets))
            else -> when {
                error != null -> Column(Modifier.padding(insets).padding(24.dp)) {
                    Text(requireNotNull(error)); Button(onClick = model::load) { Text("다시 시도") }
                }
                !ready -> Box(Modifier.padding(insets).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                tab == "통계" -> LedgerStatistics(entries, today, Modifier.padding(insets))
                tab == "홈" -> LedgerHome(
                    entries = entries,
                    today = today,
                    pendingCount = pendingImports.size,
                    onHistory = { tab = "내역" },
                    onToday = {
                        anchorText = today.toString()
                        selectedText = anchorText
                        periodName = LedgerPeriod.DAY.name
                        calendar = false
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
                    contentPadding = PaddingValues(start = LedgerSpace.gutter, end = LedgerSpace.gutter, bottom = LedgerSpace.gutter),
                ) {
                    item(key = "period") {
                        Row(Modifier.fillMaxWidth().padding(top = LedgerSpace.related), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(period.title(anchor), Modifier.clickable(onClick = ::chooseDate)
                                    .padding(top = LedgerSpace.row, bottom = LedgerSpace.tight), style = LedgerType.section, maxLines = 2)
                                if (period.start(anchor) != period.start(today) || (calendar && selectedDate != today)) {
                                    TextButton(onClick = {
                                        anchorText = today.toString(); selectedText = anchorText; clearSelection(); resetPosition()
                                    }, contentPadding = PaddingValues(0.dp)) { Text("오늘로", style = LedgerType.caption) }
                                }
                            }
                            var menuOpen by remember { mutableStateOf(false) }
                            IconButton(onClick = {
                                val next = period.shift(anchor, -1)
                                anchorText = next.toString(); selectedText = anchorText; clearSelection(); resetPosition()
                            }) { Icon(Icons.Outlined.ChevronLeft, "이전 기간") }
                            IconButton(onClick = {
                                val next = period.shift(anchor, 1)
                                anchorText = next.toString(); selectedText = anchorText; clearSelection(); resetPosition()
                            }) { Icon(Icons.Outlined.ChevronRight, "다음 기간") }
                            Box {
                                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Outlined.MoreVert, "내역 메뉴") }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(text = { Text("이 기간 공유") },
                                        leadingIcon = { Icon(Icons.Outlined.Share, null) }, enabled = visible.isNotEmpty(),
                                        onClick = { menuOpen = false; sharePeriod = true; shareError = false })
                                    if (!calendar) DropdownMenuItem(text = { Text("내역 선택") }, enabled = visible.isNotEmpty(),
                                        leadingIcon = { Icon(Icons.Outlined.Checklist, null) },
                                        onClick = { menuOpen = false; selecting = true })
                                }
                            }
                        }
                        LedgerChoices(LedgerPeriod.entries.map { it.label }, period.ordinal,
                            onSelect = { periodName = LedgerPeriod.entries[it].name; anchorText = selectedText; clearSelection(); resetPosition() })
                    }
                    item(key = "totals") {
                        Totals(visible)
                        val newestPending = pendingImports.maxOfOrNull { it.updatedAt }
                        if (newestPending != null && dismissedImportsAt < newestPending) {
                            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(8.dp)), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { clearSelection(); tab = "확인함" }, modifier = Modifier.weight(1f)) {
                                    Text("확인할 내역 ${pendingImports.size}건", fontSize = 12.sp)
                                }
                                TextButton(onClick = { dismissedImportsAt = newestPending }) { Text("닫기", fontSize = 12.sp) }
                            }
                        }
                    }
                    item(key = "view") {
                        LedgerChoices(listOf("목록", "달력"), if (calendar) 1 else 0,
                            onSelect = { calendar = it == 1; clearSelection(); resetPosition() })
                    }
                    if (calendar) item(key = "calendar") {
                        CalendarGrid(period, anchor, selectedDate, entries,
                            onDay = { selectedText = it.toString(); calendarDay = selectedText },
                            onMonth = { anchorText = it.toString(); selectedText = it.toString(); periodName = LedgerPeriod.MONTH.name; resetPosition() },
                        )
                    }
                    if (!calendar) item(key = "count") {
                        Row(Modifier.fillMaxWidth().padding(vertical = LedgerSpace.related),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(if (selecting) "${selectedVisible.size}건 선택" else "${visible.size}건의 내역",
                                Modifier.weight(1f), style = LedgerType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (selecting) TextButton(onClick = {
                                selectedIds = if (selectedVisible.size == visible.size) arrayListOf()
                                    else ArrayList(visible.map { it.id })
                            }) { Text(if (selectedVisible.size == visible.size) "선택 해제" else "이 기간 전체 선택") }
                        }
                    }
                    if (!calendar && groups.isEmpty()) item(key = "empty") {
                        Text("이 기간에는 기록이 없어요.", Modifier.fillMaxWidth().padding(vertical = 36.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!calendar) groups.forEach { (date, rows) ->
                        item(key = "day:$date") {
                            Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(date.format(DateTimeFormatter.ofPattern(if (period == LedgerPeriod.MONTH) "d일 E요일" else "M월 d일 E요일", Locale.KOREAN)),
                                    style = LedgerType.caption, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                val expense = rows.filter { it.kind == EntryKind.EXPENSE }.sumOf { it.amount }
                                val income = rows.filter { it.kind == EntryKind.INCOME }.sumOf { it.amount }
                                Text(listOfNotNull(if (income > 0) "수입 ${money(income)}" else null, if (expense > 0) "지출 ${money(expense)}" else null).joinToString(" · "), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider()
                        }
                        items(rows, key = { it.id }) { entry ->
                            EntryRow(entry, selecting = selecting, isSelected = entry.id in selectedVisible,
                                onLongClick = { selecting = true; toggleEntry(entry.id) },
                                onClick = { if (selecting) toggleEntry(entry.id) else model.select(entry) })
                        }
                    }
                }
            }
        }
    }
    pendingDeletion?.let { deletion ->
        ConfirmLedgerDeletion(deletion, model, onDismiss = { pendingDeletion = null }, onSuccess = {
            pendingDeletion = null
            clearSelection()
        })
    }
    if (tab == "내역") calendarDay?.let { value ->
        val day = LocalDate.parse(value)
        val dayEntries = remember(entries, day) { entries.filter { it.date == day } }
        ModalBottomSheet(onDismissRequest = { calendarDay = null }) {
            LazyColumn(contentPadding = PaddingValues(horizontal = LedgerSpace.gutter, vertical = LedgerSpace.related)) {
                item {
                    Text(day.format(DateTimeFormatter.ofPattern("M월 d일 E요일", Locale.KOREAN)), style = LedgerType.section)
                    Totals(dayEntries)
                    if (dayEntries.isEmpty()) Text("이날은 기록이 없어요.", Modifier.padding(bottom = LedgerSpace.section))
                }
                items(dayEntries, key = { it.id }) { entry ->
                    EntryRow(entry, onClick = { calendarDay = null; model.select(entry) })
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
                Text("메모", fontSize = 12.sp)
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
            .groupBy { it.date }
    }
    val income = monthly.filter { it.kind == EntryKind.INCOME }.sumOf { it.amount }
    val expense = monthly.filter { it.kind == EntryKind.EXPENSE }.sumOf { it.amount }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = LedgerSpace.gutter, end = LedgerSpace.gutter,
            top = LedgerSpace.section, bottom = LedgerSpace.gutter),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LedgerSpace.related),
                verticalAlignment = Alignment.CenterVertically) {
                Text("이번 달", Modifier.weight(1f), style = LedgerType.section)
                Text(LedgerPeriod.MONTH.title(today), style = LedgerType.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(LedgerSpace.section))
            Text("순금액", style = LedgerType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LedgerNumber(netMoney(income - expense), LedgerType.display, Modifier.fillMaxWidth(), minSize = 22)
            Totals(monthly)
            Row(Modifier.fillMaxWidth().padding(bottom = LedgerSpace.related), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onToday) {
                    Text("오늘 내역")
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp))
                }
            }
            HorizontalDivider()
            if (pendingCount > 0) {
                Row(Modifier.fillMaxWidth().heightIn(min = LedgerSpace.target).clickable(onClick = onInbox),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("확인할 내역 ${pendingCount}건", Modifier.weight(1f), style = LedgerType.title)
                    Icon(Icons.Outlined.ChevronRight, null, modifier = Modifier.size(20.dp))
                }
                HorizontalDivider()
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(top = LedgerSpace.row),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("최근 내역", Modifier.weight(1f), style = LedgerType.section)
                TextButton(onClick = onHistory) { Text("전체 보기") }
            }
            if (recent.isEmpty()) {
                Text("아직 기록이 없어요.", Modifier.padding(vertical = LedgerSpace.row),
                    style = LedgerType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        recent.forEach { (date, rows) ->
            item(key = "recent:$date") {
                Text(date.format(DateTimeFormatter.ofPattern("M월 d일")), Modifier.padding(top = LedgerSpace.related),
                    style = LedgerType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(rows, key = { it.id }) { entry -> EntryRow(entry, onClick = { onEntry(entry) }) }
        }
    }
}

@Composable
internal fun Totals(entries: List<LedgerEntry>) {
    Row(Modifier.fillMaxWidth().padding(top = LedgerSpace.gutter, bottom = LedgerSpace.row),
        horizontalArrangement = Arrangement.spacedBy(LedgerSpace.gutter)) {
        EntryKind.entries.reversed().forEach { kind ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LedgerSpace.tight)) {
                Text(kind.label, style = LedgerType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LedgerNumber(money(entries.filter { it.kind == kind }.sumOf { it.amount }),
                    LedgerType.total, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
internal fun LedgerNumber(
    value: String,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier,
    minSize: Int = 12,
    align: TextAlign = TextAlign.Start,
) {
    Text(value, modifier, style = style, textAlign = align, maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = minSize.sp, maxFontSize = style.fontSize))
}

@Composable
private fun EntryRow(
    entry: LedgerEntry, selecting: Boolean = false, isSelected: Boolean = false,
    onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(if (isSelected) colors.primaryContainer else Color.Transparent)
        .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "내역 선택")
        .semantics(mergeDescendants = true) {
        if (selecting) selected = isSelected
        contentDescription = "${entry.displayTitle}, ${entry.kind.label} ${money(entry.amount)}원, ${entry.category}, ${if (entry.automatic) "자동 입력" else "직접 입력"}"
    }) {
        Column(Modifier.fillMaxWidth().padding(vertical = LedgerSpace.row),
            verticalArrangement = Arrangement.spacedBy(LedgerSpace.tight)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(LedgerSpace.related),
                verticalArrangement = Arrangement.spacedBy(LedgerSpace.tight)) {
                Text(entry.category, style = LedgerType.caption, fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                listOfNotNull(if (entry.automatic) "자동" else null, if (entry.memo.isNotBlank()) "메모" else null,
                    if (entry.photos.isNotEmpty()) "사진" else null).forEach { tag ->
                    Text(tag, fontSize = 10.sp, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false,
                        modifier = Modifier.background(colors.surfaceVariant, RoundedCornerShape(4.dp))
                            .padding(horizontal = LedgerSpace.tight))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LedgerSpace.row)) {
                if (selecting) Icon(if (isSelected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    null, tint = colors.primary, modifier = Modifier.size(20.dp))
                Text(entry.displayTitle, Modifier.weight(1.6f).alignByBaseline(), style = LedgerType.title,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                LedgerNumber(signed(entry), LedgerType.amount, Modifier.weight(1f).alignByBaseline(), minSize = 10, align = TextAlign.End)
            }
        }
        HorizontalDivider()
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
