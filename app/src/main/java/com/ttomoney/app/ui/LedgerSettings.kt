package com.ttomoney.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ttomoney.app.imports.NotificationSource
import com.ttomoney.imports.ParsedPayment

@Composable
internal fun LedgerSettings(model: LedgerViewModel, dark: Boolean, hasNotificationAccess: Boolean, modifier: Modifier) {
    var showImports by rememberSaveable { mutableStateOf(false) }
    var showCategories by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Text("또머니", Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 24.dp), fontSize = 32.sp,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("설정", fontSize = 14.sp)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text("화면 모드", fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(!dark, onClick = { model.setDarkMode(false) }, label = { Text("라이트", fontSize = 11.sp) })
                FilterChip(dark, onClick = { model.setDarkMode(true) }, label = { Text("다크", fontSize = 11.sp) })
            }
        }
        HorizontalDivider()
        TextButton(onClick = { showCategories = !showCategories }) { Text("분류 관리") }
        if (showCategories) CategorySettings(model)
        HorizontalDivider()
        TextButton(onClick = { showImports = !showImports }) { Text("자동 입력 설정") }
        if (showImports) AutomaticImportSettingsPanel(model, hasNotificationAccess)
        HorizontalDivider()
        Text("기록과 사진은 이 기기에 저장돼요.", Modifier.padding(vertical = 16.dp), fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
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

@Composable
private fun AutomaticImportSettingsPanel(model: LedgerViewModel, hasAccess: Boolean) {
    val settings by model.automaticImportSettings.collectAsStateWithLifecycle()
    val failed by model.failedImport.collectAsStateWithLifecycle()
    val rules by model.importRules.collectAsStateWithLifecycle()
    val categories by model.categories.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var keyword by rememberSaveable { mutableStateOf("") }
    var accessError by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
            value = settings.enabled, role = Role.Switch, onValueChange = { model.setImportEnabled(it) },
        ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("결제 알림 자동 등록")
        Switch(settings.enabled, onCheckedChange = null)
    }
    Text(if (hasAccess) "Android 알림 접근이 허용됐어요." else "Android 설정에서 또머니의 알림 접근을 허용해 주세요.",
        fontSize = 12.sp)
    if (!hasAccess) {
        TextButton(onClick = {
            try {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                accessError = true
            }
        }) { Text("알림 접근 설정 열기") }
    }
    if (accessError) Text("기기 설정에서 ‘알림 접근’을 찾아 주세요.", fontSize = 12.sp)
    if (failed) Text("처리하지 못한 알림이 있었어요. 내역을 확인해 주세요.",
        color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
    SettingsHeading("수집할 앱")
    Text("선택한 앱의 결제 문구를 기기에서 처리해요. 아래 앱의 실제 알림 형식은 검증 중이에요.", fontSize = 12.sp)
    Text("카카오톡 결제 알림은 확인함으로 보내요.", fontSize = 12.sp)
    NotificationSource.entries.forEach { source ->
        val selected = source.packageName in settings.selectedPackages
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = selected, role = Role.Checkbox,
                onValueChange = { model.setNotificationSource(source.packageName, it) },
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(selected, onCheckedChange = null)
            Text(source.label, fontSize = 14.sp)
        }
    }
    SettingsHeading("자동 입력 제외")
    settings.excludedKeywords.sorted().forEach { value ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("키워드 : $value", Modifier.weight(1f), fontSize = 13.sp)
            TextButton(onClick = { model.setExcludedKeyword(value, false) }) { Text("삭제") }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(keyword, { keyword = it.take(40) }, Modifier.weight(1f), singleLine = true,
            label = { Text("키워드") }, placeholder = { Text("충전") })
        TextButton(enabled = keyword.isNotBlank(), onClick = {
            model.setExcludedKeyword(keyword, true)
            keyword = ""
        }) { Text("키워드 추가") }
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
private fun PaymentPreview(model: LedgerViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<ParsedPayment?>(null) }
    var tested by remember { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) { Text("알림 처리 미리보기") }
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
    HorizontalDivider(Modifier.padding(vertical = 10.dp))
    Text(title, Modifier.padding(bottom = 5.dp), fontWeight = FontWeight.Medium, fontSize = 14.sp)
}
