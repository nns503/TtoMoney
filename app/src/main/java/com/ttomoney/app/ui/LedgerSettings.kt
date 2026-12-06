package com.ttomoney.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.ttomoney.app.imports.NotificationSource
import com.ttomoney.app.data.EntryKind
import com.ttomoney.app.data.LedgerEntry
import com.ttomoney.imports.ParsedPayment

@Composable
internal fun LedgerSettings(
    model: LedgerViewModel,
    dark: Boolean,
    hasNotificationAccess: Boolean,
    entries: List<LedgerEntry>,
    entriesReady: Boolean,
    onDelete: (LedgerDeletion) -> Unit,
    modifier: Modifier,
) {
    var showImports by rememberSaveable { mutableStateOf(false) }
    var showCategories by rememberSaveable { mutableStateOf(false) }
    var showPrivacy by rememberSaveable { mutableStateOf(false) }
    var privacyLinkError by remember { mutableStateOf(false) }
    var showTheme by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                .padding(horizontal = LedgerSpace.gutter).padding(top = LedgerSpace.related),
        ) {
            SettingsRow("화면 모드", detail = if (dark) "다크 모드 사용 중" else "라이트 모드 사용 중",
                expanded = showTheme, onClick = { showTheme = !showTheme })
            if (showTheme) {
                LedgerChoices(
                    labels = listOf("라이트", "다크"),
                    selectedIndex = if (dark) 1 else 0,
                    onSelect = { model.setDarkMode(it == 1) },
                    modifier = Modifier.fillMaxWidth().padding(bottom = LedgerSpace.related),
                )
            }
            HorizontalDivider()
            SettingsRow("분류 관리", expanded = showCategories, onClick = { showCategories = !showCategories })
            if (showCategories) {
                Column(Modifier.padding(bottom = LedgerSpace.row)) { CategorySettings(model) }
            }
            HorizontalDivider()
            SettingsRow("자동 입력 설정", expanded = showImports, onClick = { showImports = !showImports })
            if (showImports) {
                Column(Modifier.padding(bottom = LedgerSpace.row)) {
                    AutomaticImportSettingsPanel(model, hasNotificationAccess)
                }
            }
            HorizontalDivider()
            BackupImportSettings(model)
            HorizontalDivider()
            SettingsRow("기록 삭제", expanded = showDelete, detail = "날짜, 월 또는 전체 거래", enabled = entriesReady,
                onClick = { showDelete = !showDelete })
            if (showDelete) LedgerDeletionSettings(entries, dark, onDelete)
            HorizontalDivider()
            SettingsRow("개인정보 처리 안내", detail = "기록과 사진은 이 기기에 저장돼요.",
                onClick = { showPrivacy = true })
            HorizontalDivider()
            Spacer(Modifier.weight(1f))
            Column(
                Modifier.fillMaxWidth().padding(top = 32.dp, bottom = LedgerSpace.gutter),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(LedgerSpace.related),
            ) {
                LedgerWordmark()
                Text("Made by nsleep", style = LedgerType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "Copyright © 2026 nsleep. All rights reserved.",
                    style = LedgerType.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
    if (showPrivacy) {
        AlertDialog(
            onDismissRequest = { showPrivacy = false },
            title = { Text("개인정보 처리 안내") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("수입·지출, 분류, 메모와 직접 선택한 사진은 가계부 표시를 위해 기기에 저장해요.")
                    Text(IMPORT_DISCLOSURE)
                    Text("기기 AI로 가맹점을 찾으면 복사한 결제 문구를 기기 안에서 처리해요. Google ML Kit는 앱·기기 정보와 성능·사용량 지표를 Google로 전송할 수 있어요.")
                    Text("설정에서 자동 등록을 끄거나 Android 설정에서 또머니의 알림 접근을 해제할 수 있어요.")
                    Text("기록은 거래 상세, 내역 목록 또는 설정의 기록 삭제에서 삭제할 수 있어요.")
                    TextButton(onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://nns503.github.io/TtoMoney/#privacy"))
                        try {
                            context.startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                            privacyLinkError = true
                        }
                    }) { Text("전체 개인정보 처리방침 및 지원") }
                    if (privacyLinkError) Text("브라우저에서 nns503.github.io/TtoMoney를 열 수 있어요.")
                }
            },
            confirmButton = { TextButton(onClick = { showPrivacy = false }) { Text("닫기") } },
        )
    }
}

@Composable
private fun LedgerWordmark() {
    val color = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LedgerSpace.row, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(30.dp)) {
            val unit = size.width / 42f
            fun mark(left: Float, top: Float, width: Float, height: Float) {
                drawRoundRect(color, Offset(left * unit, top * unit), Size(width * unit, height * unit),
                    CornerRadius(2.5f * unit))
            }
            mark(5f, 16f, 12f, 11f)
            mark(24f, 5f, 12f, 22f)
            mark(5f, 31f, 31f, 5f)
        }
        Text("또머니", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp)
    }
}

@Composable
private fun SettingsRow(
    title: String,
    onClick: () -> Unit,
    detail: String? = null,
    expanded: Boolean? = null,
    enabled: Boolean = true,
) {
    val icon: ImageVector = when (expanded) {
        null -> Icons.Outlined.ChevronRight
        true -> Icons.Outlined.ExpandLess
        false -> Icons.Outlined.ExpandMore
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = LedgerSpace.target).padding(vertical = LedgerSpace.row)
            .semantics {
                if (expanded != null) stateDescription = if (expanded) "펼쳐짐" else "접힘"
            },
        horizontalArrangement = Arrangement.spacedBy(LedgerSpace.row),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LedgerSpace.tight)) {
            Text(title, style = LedgerType.title,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else muted)
            detail?.let { Text(it, style = LedgerType.caption, color = muted) }
        }
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = muted)
    }
}

@Composable
private fun BackupImportSettings(model: LedgerViewModel) {
    val state by model.backupImport.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(model::inspectBackup)
    }
    var pickerError by remember { mutableStateOf(false) }
    var showSources by rememberSaveable { mutableStateOf(false) }
    SettingsRow("백업 가져오기", expanded = showSources, onClick = { showSources = !showSources })
    if (showSources) SettingsRow(
        "편한가계부",
        enabled = state == BackupImportState.Idle,
        detail = "Android에서 내보낸 SQLite 백업을 선택해 주세요.",
        onClick = {
            pickerError = false
            try {
                picker.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                pickerError = true
            }
        },
    )
    if (pickerError) Text("Android 파일 선택기를 열지 못했어요.", style = LedgerType.caption,
        color = MaterialTheme.colorScheme.error)

    when (val current = state) {
        BackupImportState.Idle -> Unit
        BackupImportState.Reading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("백업 확인 중") },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
            confirmButton = {},
        )
        is BackupImportState.Review -> {
            val preview = current.preview
            val income = preview.newEntries.count { it.kind == EntryKind.INCOME }
            val expense = preview.newEntries.size - income
            val first = preview.newEntries.minOfOrNull { it.date }
            val last = preview.newEntries.maxOfOrNull { it.date }
            AlertDialog(
                onDismissRequest = model::dismissBackup,
                title = { Text("가져올 내역 확인") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("새 내역 ${preview.newEntries.size}건 · 수입 ${income}건 · 지출 ${expense}건")
                        if (first != null) Text(if (last == first) "$first" else "$first ~ $last")
                        Text("중복 ${preview.duplicates}건 · 지원하지 않는 거래 ${preview.skipped}건")
                        Text("원화 수입·지출을 기존 가계부에 추가해요. 이체와 사진은 이 백업에서 가져오지 않아요.")
                        if (current.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                },
                confirmButton = {
                    if (preview.newEntries.isNotEmpty()) {
                        TextButton(enabled = !current.saving, onClick = model::confirmBackup) { Text("가져오기") }
                    }
                },
                dismissButton = {
                    TextButton(enabled = !current.saving, onClick = model::dismissBackup) {
                        Text(if (preview.newEntries.isEmpty()) "닫기" else "취소")
                    }
                },
            )
        }
        is BackupImportState.Error -> AlertDialog(
            onDismissRequest = model::dismissBackup,
            title = { Text("백업 가져오기") },
            text = { Text(current.text) },
            confirmButton = { TextButton(onClick = model::dismissBackup) { Text("닫기") } },
        )
        is BackupImportState.Done -> AlertDialog(
            onDismissRequest = model::dismissBackup,
            title = { Text("백업 가져오기 완료") },
            text = { Text("${current.added}건을 내역에 추가했어요.") },
            confirmButton = { TextButton(onClick = model::dismissBackup) { Text("확인") } },
        )
    }
}

@Composable
private fun CategorySettings(model: LedgerViewModel) {
    val categories by model.categories.collectAsStateWithLifecycle()
    var editedId by remember { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    categories.filter { it.name != "미분류" }.forEach { category ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(category.name, Modifier.weight(1f), fontSize = 14.sp)
            TextButton(onClick = { editedId = category.id; name = category.name }) { Text("이름 변경") }
            TextButton(onClick = { model.archiveCategory(category.id) }) { Text("숨기기") }
        }
    }
    Text("숨긴 분류의 기존 내역은 유지돼요. 같은 이름을 추가하면 다시 표시돼요.", fontSize = 12.sp)
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it.take(24) }, Modifier.weight(1f), singleLine = true,
            label = { Text("분류 이름") })
        TextButton(enabled = name.isNotBlank(), onClick = {
            val id = editedId
            if (id == null) model.addCategory(name) else model.renameCategory(id, name)
            name = ""
            editedId = null
        }) { Text(if (editedId == null) "분류 추가" else "이름 저장") }
        if (editedId != null) TextButton(onClick = { editedId = null; name = "" }) { Text("취소") }
    }
}

private const val IMPORT_DISCLOSURE = "자동 등록을 켜면 앱이 화면에 없어도, 선택한 금융앱의 알림 제목과 본문을 읽어 날짜·금액·가맹점을 확인해요. 거래와 확인 결과는 기기에만 저장하고 알림 원문은 보관하거나 외부로 보내지 않아요. 자동 등록은 선택 기능이에요."

@Composable
private fun AutomaticImportSettingsPanel(model: LedgerViewModel, hasAccess: Boolean) {
    val settings by model.automaticImportSettings.collectAsStateWithLifecycle()
    val failed by model.failedImport.collectAsStateWithLifecycle()
    val rules by model.importRules.collectAsStateWithLifecycle()
    val categories by model.categories.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var keyword by rememberSaveable { mutableStateOf("") }
    var accessError by remember { mutableStateOf(false) }
    var disclosureAction by rememberSaveable { mutableStateOf<String?>(null) }

    fun openNotificationSettings() {
        try {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            accessError = true
        }
    }

    disclosureAction?.let { action ->
        AlertDialog(
            onDismissRequest = { disclosureAction = null },
            title = { Text("결제 알림 접근 안내") },
            text = { Text(IMPORT_DISCLOSURE) },
            confirmButton = {
                TextButton(onClick = {
                    disclosureAction = null
                    model.acceptImportDisclosure(enableImport = action == "enable") {
                        if (action == "permission") openNotificationSettings()
                    }
                }) { Text("동의하고 계속") }
            },
            dismissButton = { TextButton(onClick = { disclosureAction = null }) { Text("취소") } },
        )
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
            value = settings.enabled && settings.disclosureAccepted,
            role = Role.Switch,
            onValueChange = { enable ->
                if (enable && !settings.disclosureAccepted) disclosureAction = "enable"
                else model.setImportEnabled(enable)
            },
        ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("결제 알림 자동 등록")
        Switch(settings.enabled && settings.disclosureAccepted, onCheckedChange = null)
    }
    Text(if (hasAccess) "Android 알림 접근이 허용됐어요." else "Android 설정에서 또머니의 알림 접근을 허용해 주세요.",
        fontSize = 12.sp)
    if (!hasAccess) {
        TextButton(onClick = {
            if (settings.disclosureAccepted) openNotificationSettings()
            else disclosureAction = "permission"
        }) { Text("알림 접근 설정 열기") }
    }
    if (accessError) Text("기기 설정에서 ‘알림 접근’을 찾아 주세요.", fontSize = 12.sp)
    if (failed) Text("처리하지 못한 알림이 있었어요. 내역을 확인해 주세요.",
        color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
    NotificationAppSettings(settings.selectedPackages, model::setNotificationSource)
    SettingsHeading("자동 입력 제외")
    Text("가맹점", fontWeight = FontWeight.Medium, fontSize = 13.sp)
    Text("확인함이나 자동 입력된 내역에서 같은 가맹점의 결제를 제외할 수 있어요.", fontSize = 12.sp)
    settings.excludedMerchants.sorted().forEach { merchant ->
        ExclusionRow(merchant) { model.removeMerchantExclusion(merchant) }
    }
    var showKeywords by rememberSaveable { mutableStateOf(false) }
    SettingsRow("알림 문구 키워드 ${settings.excludedKeywords.size}개", expanded = showKeywords,
        onClick = { showKeywords = !showKeywords })
    if (showKeywords) {
        Text("키워드가 알림 문구에 포함되면 제외해요.", fontSize = 12.sp)
        settings.excludedKeywords.sorted().forEach { value ->
            ExclusionRow(value) { model.setExcludedKeyword(value, false) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(keyword, { keyword = it.take(40) }, Modifier.weight(1f), singleLine = true,
                label = { Text("키워드") }, placeholder = { Text("충전") })
            TextButton(enabled = keyword.isNotBlank(), onClick = {
                model.setExcludedKeyword(keyword, true)
                keyword = ""
            }) { Text("키워드 추가") }
        }
    }
    SettingsHeading("저장된 분류 규칙")
    if (rules.isEmpty()) {
        Text("확인함이나 붙여넣기에서 가맹점의 분류를 기억할 수 있어요.", fontSize = 12.sp)
    }
    rules.forEach { rule ->
        val category = categories.firstOrNull { it.id == rule.categoryId }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${rule.merchant} → ${category?.name.orEmpty()}", Modifier.weight(1f), fontSize = 13.sp)
            TextButton(onClick = { model.forgetCategory(rule.merchantKey) }) { Text("삭제") }
        }
    }
    PaymentPreview(model)
}

@Composable
private fun NotificationAppSettings(selectedPackages: Set<String>, onSelect: (String, Boolean) -> Unit) {
    val manager = LocalContext.current.packageManager
    var installed by remember(manager) { mutableStateOf(NotificationSource.installedIn(manager)) }
    LifecycleResumeEffect(manager) {
        installed = NotificationSource.installedIn(manager)
        onPauseOrDispose {}
    }
    SettingsHeading("결제 알림을 가져올 앱")
    Text("또머니가 지원하고 이 기기에 설치된 앱을 보여줘요. 이 설정을 열거나 또머니로 돌아오면 갱신돼요.", fontSize = 12.sp)
    if (installed.isEmpty()) {
        Text("설치된 지원 앱이 없어요.", Modifier.padding(top = 8.dp), fontSize = 13.sp)
    }
    installed.forEach { source ->
        val selected = source.packageName in selectedPackages
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = selected, role = Role.Checkbox,
                onValueChange = { onSelect(source.packageName, it) },
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(selected, onCheckedChange = null)
            Column {
                Text(source.label, fontSize = 14.sp)
                if (source == NotificationSource.KAKAO_TALK) {
                    Text("지정한 결제 채널을 확인해요.", fontSize = 12.sp)
                } else if (source.requireReview) {
                    Text("새 결제는 확인함으로 보내요.", fontSize = 12.sp)
                }
            }
        }
    }
    val unavailable = NotificationSource.entries - installed.toSet()
    if (unavailable.isNotEmpty()) {
        Text(
            "설치 또는 사용 설정 필요 · ${unavailable.joinToString(", ") { it.label }}",
            Modifier.padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun ExclusionRow(label: String, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 13.sp)
        TextButton(onClick = onRemove) { Text("삭제") }
    }
}

@Composable
private fun PaymentPreview(model: LedgerViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<ParsedPayment?>(null) }
    var tested by remember { mutableStateOf(false) }
    SettingsRow("알림 처리 미리보기", expanded = open, onClick = { open = !open })
    if (open) {
        OutlinedTextField(text, {
            text = it.take(4096)
            tested = false
        }, Modifier.fillMaxWidth(), label = { Text("결제 문구") }, maxLines = 3)
        TextButton(enabled = text.isNotBlank(), onClick = {
            preview = model.previewPayment(text)
            tested = true
        }) { Text("추출 확인") }
        if (tested) {
            val result = preview
            Text(if (result == null) "결제 문구를 찾지 못했어요." else
                "${result.merchant ?: "가맹점 없음"} · ${result.amount?.let(::money) ?: "금액 없음"} · ${result.date ?: "거래일 없음"}",
                Modifier.padding(bottom = 8.dp), fontSize = 12.sp)
        }
    }
}

@Composable
private fun SettingsHeading(title: String) {
    HorizontalDivider(Modifier.padding(top = LedgerSpace.related, bottom = LedgerSpace.row))
    Text(title, Modifier.padding(bottom = LedgerSpace.tight), style = LedgerType.title)
}
