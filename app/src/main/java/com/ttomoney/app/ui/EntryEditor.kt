package com.ttomoney.app.ui

import android.app.DatePickerDialog
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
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
        Scaffold { insets ->
            Column(Modifier.fillMaxSize().padding(insets)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(onClick = model::closeEditor, enabled = !editor.saving) { Text("취소") }
                    Text(if (editor.original == null) "기록하기" else "기록 수정", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { model.save() }, enabled = !editor.saving) {
                        if (editor.saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("저장")
                    }
                }
                HorizontalDivider()
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (editor.original == null && editor.candidate == null) {
                        TextButton(enabled = !editor.saving, onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            val clip = clipboard?.primaryClip
                            model.pastePayment(if (clip != null && clip.itemCount > 0) {
                                clip.getItemAt(0).text?.toString().orEmpty()
                            } else "")
                        }) { Text("결제 문구 붙여넣기") }
                    }
                    if (editor.candidate != null) {
                        Text(editor.candidate.reason.orEmpty(), style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EntryKind.entries.forEach { kind ->
                            FilterChip(
                                selected = input.kind == kind,
                                onClick = { model.updateInput(input.copy(kind = kind)) },
                                label = { Text(kind.label) }, enabled = !editor.saving,
                            )
                        }
                    }
                    OutlinedTextField(
                        value = input.amount,
                        onValueChange = { model.updateInput(input.copy(amount = it)) },
                        label = { Text("금액") }, suffix = { Text("원") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = editor.errors.amount != null,
                        supportingText = editor.errors.amount?.let { error -> { Text(error) } },
                        singleLine = true, enabled = !editor.saving, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = input.date, onValueChange = {}, readOnly = true,
                        label = { Text("날짜") },
                        trailingIcon = { IconButton(onClick = ::chooseDate, enabled = !editor.saving) { Icon(Icons.Outlined.CalendarMonth, "날짜 선택") } },
                        isError = editor.errors.date != null,
                        supportingText = editor.errors.date?.let { error -> { Text(error) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    var categoryOpen by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { categoryOpen = true }, enabled = !editor.saving, modifier = Modifier.fillMaxWidth()) {
                            Text("분류 : ${input.category}")
                        }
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
                    OutlinedTextField(
                        value = input.title, onValueChange = { model.updateInput(input.copy(title = it)) },
                        label = { Text("내용") }, placeholder = { Text("어디에 썼나요?") },
                        singleLine = true, enabled = !editor.saving, modifier = Modifier.fillMaxWidth(),
                    )
                    HorizontalDivider()
                    Text("메모 · 나만 보기", style = MaterialTheme.typography.labelMedium)
                    OutlinedTextField(
                        value = input.memo, onValueChange = { model.updateInput(input.copy(memo = it)) },
                        label = { Text("메모") }, minLines = 2, maxLines = 5,
                        enabled = !editor.saving, modifier = Modifier.fillMaxWidth(),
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
                        OutlinedButton(
                            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            enabled = !editor.saving && editor.photos.size < PhotoStore.MAX_PHOTOS,
                        ) { Text("사진 선택") }
                    }
                    editor.saveError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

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
