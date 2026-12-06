package com.ttomoney.app.ui

import android.app.DatePickerDialog
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ttomoney.app.data.EntryKind
import com.ttomoney.app.data.LedgerEntry
import com.ttomoney.app.data.PhotoStore
import java.time.LocalDate

@Composable
fun EntryEditor(editor: EditorState, model: LedgerViewModel) {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val input = editor.input
    val formScroll = rememberScrollState()
    LaunchedEffect(editor.errors) {
        if (editor.errors.amount != null || editor.errors.date != null) formScroll.animateScrollTo(0)
    }
    val categories by model.categories.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PhotoStore.MAX_PHOTOS)) {
        model.attach(it)
    }
    fun chooseDate() {
        val current = runCatching { LocalDate.parse(input.date) }.getOrElse { LocalDate.now(java.time.ZoneId.of("Asia/Seoul")) }
        DatePickerDialog(context, if (dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert, { _, year, month, day ->
            model.updateInput(input.copy(date = LocalDate.of(year, month + 1, day).toString()))
        }, current.year, current.monthValue - 1, current.dayOfMonth).show()
    }
    Dialog(
        onDismissRequest = model::closeEditor,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Scaffold(
            bottomBar = {
                Surface {
                    Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()) {
                        HorizontalDivider()
                        editor.saveError?.let {
                            Text(
                                it, Modifier.padding(horizontal = LedgerSpace.gutter),
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Button(
                            onClick = { model.save() },
                            enabled = !editor.saving,
                            modifier = Modifier.fillMaxWidth()
                                .padding(horizontal = LedgerSpace.gutter, vertical = LedgerSpace.related)
                                .heightIn(min = 52.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            if (editor.saving) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else Text("저장", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
        ) { insets ->
            Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = LedgerSpace.gutter, vertical = LedgerSpace.related),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        if (editor.original == null) "새 기록" else "기록 수정",
                        modifier = Modifier.weight(1f),
                        style = LedgerType.section,
                    )
                    TextButton(onClick = model::closeEditor, enabled = !editor.saving) { Text("취소") }
                }
                HorizontalDivider()
                Column(
                    Modifier.weight(1f).verticalScroll(formScroll).padding(horizontal = LedgerSpace.gutter),
                    verticalArrangement = Arrangement.spacedBy(LedgerSpace.row),
                ) {
                    if (editor.original == null && editor.candidate == null) {
                        TextButton(enabled = !editor.saving, onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            val clip = clipboard?.primaryClip
                            model.pastePayment(if (clip != null && clip.itemCount > 0) {
                                clip.getItemAt(0).text?.toString().orEmpty()
                            } else "")
                        }, contentPadding = PaddingValues(end = LedgerSpace.related)) {
                            Icon(Icons.Outlined.ContentPaste, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("결제 문구 붙여넣기", fontWeight = FontWeight.Medium)
                        }
                    }
                    if (editor.candidate != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(editor.candidate.reason.orEmpty(), Modifier.fillMaxWidth().padding(12.dp),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (editor.canSuggestMerchant && input.title.isBlank()) {
                        val suggestion = editor.merchantSuggestion
                        when {
                            editor.suggestingMerchant -> Text("기기 AI로 가맹점을 찾는 중…", style = LedgerType.caption)
                            suggestion != null -> TextButton(onClick = model::applyMerchantSuggestion) {
                                Text("AI 제안 사용 · $suggestion")
                            }
                            else -> TextButton(onClick = model::suggestMerchant) { Text("기기 AI로 가맹점 찾기") }
                        }
                        editor.merchantSuggestionMessage?.let {
                            Text(it, style = LedgerType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    LedgerChoices(EntryKind.entries.map { it.label }, input.kind.ordinal,
                        onSelect = { model.updateInput(input.copy(kind = EntryKind.entries[it])) },
                        enabled = !editor.saving)
                    EntryAmount(
                        amount = input.amount,
                        error = editor.errors.amount,
                        enabled = !editor.saving,
                        onChange = { model.updateInput(input.copy(amount = it)) },
                    )
                    Column {
                        EntryOption("날짜", input.date.ifBlank { "날짜 선택" }, !editor.saving, ::chooseDate, isDate = true)
                        editor.errors.date?.let { error ->
                            Text(error, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        HorizontalDivider()
                        var categoryOpen by remember { mutableStateOf(false) }
                        Box {
                            EntryOption("분류", input.category, !editor.saving, { categoryOpen = true })
                            DropdownMenu(expanded = categoryOpen, onDismissRequest = { categoryOpen = false }) {
                                (listOf("미분류") + categories.map { it.name } + input.category).distinct().forEach { category ->
                                    DropdownMenuItem(text = { Text(category) }, onClick = {
                                        model.updateInput(input.copy(category = category)); categoryOpen = false
                                    })
                                }
                            }
                        }
                        if (editor.candidate?.merchant != null && input.category != "미분류" && input.kind == EntryKind.EXPENSE) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(editor.rememberCategory, model::setRememberCategory,
                                    enabled = !editor.saving,
                                    modifier = Modifier.semantics { contentDescription = "같은 가맹점 분류 기억" })
                                Text("같은 가맹점의 분류 기억", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        HorizontalDivider()
                        EntryTitle(input.title, !editor.saving) { model.updateInput(input.copy(title = it)) }
                        HorizontalDivider()
                    }
                    TextField(
                        value = input.memo, onValueChange = { model.updateInput(input.copy(memo = it)) },
                        label = { Text("메모") }, minLines = 2, maxLines = 5,
                        enabled = !editor.saving, modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp), colors = entryFieldColors(),
                    )
                    Column {
                        Text("사진 ${editor.photos.size}/${PhotoStore.MAX_PHOTOS}", style = MaterialTheme.typography.labelMedium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(editor.photos) { index, photo ->
                                Box {
                                    PhotoThumbnail(photo, model.photoStore)
                                    IconButton(
                                        onClick = { model.removePhoto(index) }, enabled = !editor.saving,
                                        modifier = Modifier.align(Alignment.TopEnd),
                                    ) { Icon(Icons.Outlined.Close, "사진 ${index + 1} 삭제") }
                                }
                            }
                        }
                        TextButton(
                            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            enabled = !editor.saving && editor.photos.size < PhotoStore.MAX_PHOTOS,
                        ) {
                            Icon(Icons.Outlined.PhotoLibrary, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("사진 선택")
                        }
                    }
                    Spacer(Modifier.size(LedgerSpace.section))
                }
            }
        }
    }
}

@Composable
private fun EntryAmount(amount: String, error: String?, enabled: Boolean, onChange: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(LedgerSpace.tight)) {
        BasicTextField(
            value = amount,
            onValueChange = onChange,
            enabled = enabled,
            singleLine = true,
            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
            textStyle = LedgerType.display.copy(fontSize = 32.sp, lineHeight = 40.sp, color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            decorationBox = { input ->
                Column {
                    Text("금액", style = LedgerType.caption, color = scheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth().heightIn(min = LedgerSpace.target), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            if (amount.isEmpty()) Text("0", style = LedgerType.display.copy(fontSize = 32.sp, lineHeight = 40.sp),
                                color = scheme.onSurfaceVariant)
                            input()
                        }
                        Text("원", modifier = Modifier.padding(start = LedgerSpace.related), color = scheme.onSurfaceVariant)
                    }
                }
            },
        )
        HorizontalDivider(color = if (error == null) scheme.outlineVariant else scheme.error)
        if (error != null) Text(error, style = LedgerType.caption, color = scheme.error)
    }
}

@Composable
private fun EntryOption(label: String, value: String, enabled: Boolean, onClick: () -> Unit, isDate: Boolean = false) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = LedgerSpace.target),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(vertical = LedgerSpace.related),
    ) {
        Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(2f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End)
        Spacer(Modifier.size(8.dp))
        Icon(if (isDate) Icons.Outlined.CalendarMonth else Icons.Outlined.ChevronRight, null, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun EntryTitle(value: String, enabled: Boolean, onChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        cursorBrush = SolidColor(colors.primary),
        textStyle = MaterialTheme.typography.bodyMedium.copy(
            color = colors.onSurface,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        ),
        decorationBox = { input ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = LedgerSpace.target).padding(vertical = LedgerSpace.related),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LedgerSpace.row),
            ) {
                Text("내용", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Box(Modifier.weight(2f), contentAlignment = Alignment.CenterEnd) {
                    if (value.isEmpty()) {
                        Text("예: 점심 식사", style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.clearAndSetSemantics {})
                    }
                    input()
                }
            }
        },
    )
}

@Composable
private fun entryFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
    errorContainerColor = MaterialTheme.colorScheme.surfaceVariant,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
)

@Composable
internal fun DuplicatePaymentDialog(entries: List<LedgerEntry>, model: LedgerViewModel) {
    AlertDialog(
        onDismissRequest = model::dismissDuplicates,
        title = { Text("같은 결제인가요?") },
        text = {
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                Text("같은 날짜와 금액의 지출이 있어요.")
                entries.forEach { entry ->
                    TextButton(onClick = { model.link(entry) }) {
                        Text("${entry.displayTitle} ${money(entry.amount)}에 연결")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { model.save(separate = true) }) { Text("별도 거래 저장") } },
        dismissButton = { TextButton(onClick = model::dismissDuplicates) { Text("닫기") } },
    )
}
