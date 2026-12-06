package com.ttomoney.app.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ttomoney.app.TtoMoneyApplication
import com.ttomoney.app.data.DraftPhoto
import com.ttomoney.app.data.EntryInput
import com.ttomoney.app.data.EntryValidation
import com.ttomoney.app.data.InputErrors
import com.ttomoney.app.data.ImportCandidate
import com.ttomoney.app.data.ImportConfirmation
import com.ttomoney.app.imports.AutomaticImportSettings
import com.ttomoney.app.imports.MerchantSuggestion
import com.ttomoney.app.imports.OnDeviceMerchantAssistant
import java.time.LocalDate
import com.ttomoney.app.data.LedgerEntry
import com.ttomoney.app.data.MoneyManagerBackup
import com.ttomoney.app.data.PhotoStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal sealed interface BackupImportState {
    data object Idle : BackupImportState
    data object Reading : BackupImportState
    data class Review(val preview: MoneyManagerBackup.Preview, val saving: Boolean = false) : BackupImportState
    data class Error(val text: String) : BackupImportState
    data class Done(val added: Int) : BackupImportState
}

data class EditorState(
    val original: LedgerEntry? = null,
    val input: EntryInput = EntryInput(),
    val photos: List<DraftPhoto> = emptyList(),
    val errors: InputErrors = InputErrors(),
    val saving: Boolean = false,
    val saveError: String? = null,
    val candidate: ImportCandidate? = null,
    val rememberCategory: Boolean = false,
    val duplicateEntries: List<LedgerEntry> = emptyList(),
    val canSuggestMerchant: Boolean = false,
    val suggestingMerchant: Boolean = false,
    val merchantSuggestion: String? = null,
    val merchantSuggestionMessage: String? = null,
)

sealed interface LedgerEffect {
    data class Message(val text: String) : LedgerEffect
    data class Deleted(val entry: LedgerEntry) : LedgerEffect
}

class LedgerViewModel(private val application: TtoMoneyApplication) : ViewModel() {
    private val repository = application.repository
    private val _entries = MutableStateFlow<List<LedgerEntry>>(emptyList())
    val entries = _entries.asStateFlow()
    private val _ready = MutableStateFlow(false)
    val ready = _ready.asStateFlow()
    private val _loadError = MutableStateFlow<String?>(null)
    val loadError = _loadError.asStateFlow()
    private val _editor = MutableStateFlow<EditorState?>(null)
    val editor = _editor.asStateFlow()
    private val _selected = MutableStateFlow<LedgerEntry?>(null)
    val selected = _selected.asStateFlow()
    private val events = Channel<LedgerEffect>(Channel.BUFFERED)
    val effects = events.receiveAsFlow()
    val darkMode = application.darkMode.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    private val importer = application.paymentImporter
    private val backupImporter = MoneyManagerBackup(application.database)
    private val _backupImport = MutableStateFlow<BackupImportState>(BackupImportState.Idle)
    internal val backupImport = _backupImport.asStateFlow()
    private val ledger = application.database.ledgerDao()
    val automaticImportSettings = application.automaticImportSettings.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), AutomaticImportSettings(),
    )
    val categories = ledger.observeCategories().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val importRules = ledger.observeRules().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val pendingImports = importer.observePending().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val excludedImports = importer.observeExcluded().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val failedImport = application.failedImport
    val photoStore get() = repository.photoStore
    private var loadJob: Job? = null
    private var pastedPaymentText: String? = null
    private var merchantSuggestionJob: Job? = null

    init { load() }

    fun load() {
        loadJob?.cancel()
        _loadError.value = null
        loadJob = viewModelScope.launch {
            try {
                repository.initialize()
                repository.observeEntries().collect { value ->
                    _entries.value = value
                    _ready.value = true
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _loadError.value = "기록을 불러오지 못했어요. 다시 시도해 주세요."
                _ready.value = false
            }
        }
    }

    fun select(entry: LedgerEntry?) { _selected.value = entry }

    fun openEditor(entry: LedgerEntry? = null) {
        clearMerchantSuggestion()
        _selected.value = null
        _editor.value = if (entry == null) EditorState() else EditorState(
            original = entry,
            input = EntryInput(entry.kind, entry.amount.toString(), entry.date.toString(), entry.category, entry.title, entry.memo),
            photos = entry.photos.map { DraftPhoto(storedName = it) },
        )
    }

    fun closeEditor() {
        if (_editor.value?.saving != true) {
            clearMerchantSuggestion()
            _editor.value = null
        }
    }

    private fun clearMerchantSuggestion() {
        merchantSuggestionJob?.cancel()
        pastedPaymentText = null
    }

    fun review(candidate: ImportCandidate) = importAction {
        clearMerchantSuggestion()
        val category = importer.suggestedCategory(candidate.merchant) ?: "미분류"
        _editor.value = EditorState(
            candidate = candidate,
            input = EntryInput(amount = candidate.amount?.toString().orEmpty(),
                date = candidate.date.orEmpty(), title = candidate.merchant.orEmpty(), category = category),
        )
    }

    fun pastePayment(text: String) = importAction {
        val initial = _editor.value ?: return@importAction
        if (initial.saving || initial.original != null || initial.candidate != null) return@importAction
        val parsed = importer.preview(text)
        if (parsed == null) {
            if (_editor.value === initial) _editor.value = initial.copy(saveError = "결제 문구를 찾지 못했어요.")
            return@importAction
        }
        val candidate = importer.paste(parsed)
        val category = importer.suggestedCategory(candidate.merchant) ?: initial.input.category
        if (_editor.value === initial) {
            val canSuggest = parsed.eligibleForAutomaticEntry && candidate.amount != null &&
                candidate.merchant == null && initial.input.title.isBlank()
            pastedPaymentText = text.takeIf { canSuggest }
            _editor.value = initial.copy(
                candidate = candidate,
                canSuggestMerchant = canSuggest,
                input = initial.input.copy(
                    amount = candidate.amount?.toString().orEmpty(),
                    date = candidate.date.orEmpty(),
                    title = candidate.merchant ?: initial.input.title,
                    category = category,
                ),
                errors = InputErrors(),
                saveError = null,
            )
        }
    }

    fun suggestMerchant() {
        val current = _editor.value ?: return
        val text = pastedPaymentText ?: return
        if (!current.canSuggestMerchant || current.saving || current.suggestingMerchant || current.input.title.isNotBlank()) return
        _editor.value = current.copy(suggestingMerchant = true, merchantSuggestion = null, merchantSuggestionMessage = null)
        merchantSuggestionJob = viewModelScope.launch {
            val result = OnDeviceMerchantAssistant.suggest(text)
            val latest = _editor.value?.takeIf { it.candidate?.id == current.candidate?.id } ?: return@launch
            _editor.value = latest.copy(
                suggestingMerchant = false,
                merchantSuggestion = (result as? MerchantSuggestion.Found)?.name,
                merchantSuggestionMessage = when (result) {
                    is MerchantSuggestion.Found -> null
                    MerchantSuggestion.NoMatch -> "가맹점을 찾지 못했어요. 내용을 직접 입력할 수 있어요."
                    MerchantSuggestion.Unavailable -> "지금은 기기 AI를 사용할 수 없어요. 내용을 직접 입력할 수 있어요."
                },
            )
        }
    }

    fun applyMerchantSuggestion() {
        val current = _editor.value ?: return
        val name = current.merchantSuggestion ?: return
        if (current.saving || current.input.title.isNotBlank()) return
        clearMerchantSuggestion()
        _editor.value = current.copy(input = current.input.copy(title = name), canSuggestMerchant = false,
            merchantSuggestion = null, merchantSuggestionMessage = null)
    }

    fun exclude(candidate: ImportCandidate) = importAction { importer.exclude(candidate.id) }
    fun reopen(candidate: ImportCandidate) = importAction { importer.reopen(candidate.id) }

    fun link(entry: LedgerEntry) = importAction {
        val current = _editor.value?.takeUnless { it.saving } ?: return@importAction
        val candidate = current.candidate ?: return@importAction
        _editor.value = current.copy(saving = true, duplicateEntries = emptyList())
        try {
            val success = importer.link(candidate, entry.id, LocalDate.parse(current.input.date), current.input.amount.toLong())
            _editor.value = if (success) null else current.copy(duplicateEntries = emptyList(),
                saveError = "연결할 거래를 다시 확인해 주세요.")
            if (success) events.send(LedgerEffect.Message("기존 거래에 연결했어요."))
        } catch (error: Exception) {
            _editor.value = current.copy(duplicateEntries = emptyList(), saveError = "연결하지 못했어요.")
            throw error
        }
    }

    fun setRememberCategory(enabled: Boolean) {
        _editor.value?.takeUnless { it.saving }?.let { _editor.value = it.copy(rememberCategory = enabled) }
    }

    fun dismissDuplicates() {
        _editor.value?.let { _editor.value = it.copy(duplicateEntries = emptyList()) }
    }

    fun acceptImportDisclosure(enableImport: Boolean, onAccepted: () -> Unit) = importAction {
        application.acceptImportDisclosure()
        if (enableImport) application.setImportEnabled(true)
        onAccepted()
    }

    fun setImportEnabled(enabled: Boolean) = importAction { application.setImportEnabled(enabled) }

    fun setNotificationSource(packageName: String, enabled: Boolean) = importAction {
        application.setNotificationSource(packageName, enabled)
    }

    fun setExcludedKeyword(value: String, enabled: Boolean) = importAction {
        application.setExcludedKeyword(value, enabled)
    }

    suspend fun recordedMerchant(entryId: String): String? = importer.recordedMerchant(entryId)

    fun addMerchantExclusion(merchant: String, candidate: ImportCandidate? = null) = importAction {
        application.setExcludedMerchant(merchant, true)
        if (candidate != null) importer.exclude(candidate.id)
        events.send(LedgerEffect.Message("같은 가맹점의 결제 알림을 제외할게요."))
    }

    fun removeMerchantExclusion(merchant: String) = importAction {
        application.setExcludedMerchant(merchant, false)
    }

    internal fun inspectBackup(uri: Uri) {
        if (_backupImport.value != BackupImportState.Idle) return
        _backupImport.value = BackupImportState.Reading
        viewModelScope.launch {
            try {
                _backupImport.value = BackupImportState.Review(backupImporter.preview(application, uri))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _backupImport.value = BackupImportState.Error(
                    "백업을 열지 못했어요. 128MB 이하의 편한가계부 Android SQLite 백업을 선택해 주세요.",
                )
            }
        }
    }

    internal fun confirmBackup() {
        val review = _backupImport.value as? BackupImportState.Review ?: return
        if (review.saving || review.preview.newEntries.isEmpty()) return
        _backupImport.value = review.copy(saving = true)
        viewModelScope.launch {
            try {
                _backupImport.value = BackupImportState.Done(backupImporter.save(review.preview))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _backupImport.value = BackupImportState.Error("백업을 저장하지 못했어요. 파일을 다시 선택해 주세요.")
            }
        }
    }

    internal fun dismissBackup() {
        val state = _backupImport.value
        if (state == BackupImportState.Reading || (state is BackupImportState.Review && state.saving)) return
        _backupImport.value = BackupImportState.Idle
    }

    fun previewPayment(text: String) = importer.preview(text)

    fun addCategory(name: String) = importAction {
        if (!ledger.addCategory(name)) events.send(LedgerEffect.Message("다른 분류 이름을 입력해 주세요."))
    }

    fun renameCategory(id: String, name: String) = importAction {
        if (!ledger.renameCategory(id, name)) events.send(LedgerEffect.Message("다른 분류 이름을 입력해 주세요."))
    }

    fun archiveCategory(id: String) = importAction { ledger.archiveCategory(id) }

    fun forgetCategory(merchantKey: String) = importAction { ledger.forgetCategory(merchantKey) }

    private fun importAction(action: suspend () -> Unit) = viewModelScope.launch {
        try { action() }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) { events.send(LedgerEffect.Message("가져오기를 처리하지 못했어요. 다시 시도해 주세요.")) }
    }

    fun updateInput(input: EntryInput) {
        _editor.value?.takeUnless { it.saving }?.let {
            _editor.value = it.copy(input = input, errors = InputErrors(), saveError = null, duplicateEntries = emptyList())
        }
    }

    fun attach(uris: List<Uri>) {
        val editor = _editor.value?.takeUnless { it.saving } ?: return
        val existingUris = editor.photos.mapNotNull { it.uri }.toSet()
        val added = uris.distinct().filterNot(existingUris::contains)
        if (editor.photos.size + added.size > PhotoStore.MAX_PHOTOS) {
            _editor.value = editor.copy(saveError = "사진은 최대 5장까지 첨부할 수 있어요.")
        } else {
            _editor.value = editor.copy(photos = editor.photos + added.map { DraftPhoto(uri = it) })
        }
    }

    fun removePhoto(index: Int) {
        _editor.value?.takeUnless { it.saving }?.let {
            _editor.value = it.copy(photos = it.photos.filterIndexed { position, _ -> position != index })
        }
    }

    fun save(separate: Boolean = false) {
        val editor = _editor.value?.takeUnless { it.saving } ?: return
        val errors = EntryValidation.validate(editor.input)
        if (!errors.isValid) {
            _editor.value = editor.copy(errors = errors)
            return
        }
        clearMerchantSuggestion()
        val savingEditor = editor.copy(suggestingMerchant = false, canSuggestMerchant = false, merchantSuggestion = null,
            merchantSuggestionMessage = null)
        _editor.value = savingEditor.copy(saving = true, saveError = null)
        viewModelScope.launch {
            try {
                val candidate = editor.candidate
                var duplicates = emptyList<LedgerEntry>()
                val saved = if (candidate == null) {
                    repository.save(editor.input, editor.original, editor.photos)
                } else {
                    repository.save(editor.input, null, editor.photos) { entry ->
                        when (val result = importer.saveCandidate(candidate, entry, editor.rememberCategory, separate)) {
                            ImportConfirmation.Saved -> true
                            ImportConfirmation.AlreadyProcessed -> false
                            is ImportConfirmation.Compare -> {
                                duplicates = result.entries
                                false
                            }
                        }
                    }
                }
                if (duplicates.isNotEmpty()) {
                    _editor.value = savingEditor.copy(duplicateEntries = duplicates)
                    return@launch
                }
                if (!saved) {
                    _editor.value = null
                    events.send(LedgerEffect.Message("이미 처리한 내역이에요."))
                    return@launch
                }
                _editor.value = null
                events.send(LedgerEffect.Message("저장했어요."))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _editor.value = savingEditor.copy(saveError = "저장하지 못했어요. 사진을 확인하거나 제거한 뒤 다시 시도해 주세요. 입력 내용은 유지돼요.")
            }
        }
    }

    fun delete(entry: LedgerEntry) {
        _selected.value = null
        viewModelScope.launch {
            try {
                repository.delete(entry)
                events.send(LedgerEffect.Deleted(entry))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                events.send(LedgerEffect.Message("삭제하지 못했어요. 다시 시도해 주세요."))
            }
        }
    }

    suspend fun deleteEntries(ids: Set<String>): Boolean {
        return try {
            val removed = repository.deleteEntries(ids)
            events.send(LedgerEffect.Message(if (removed > 0) "${removed}건을 삭제했어요." else "삭제할 기록이 없어요."))
            true
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            events.send(LedgerEffect.Message("삭제하지 못했어요. 다시 시도해 주세요."))
            false
        }
    }

    fun undoDelete(entry: LedgerEntry) = viewModelScope.launch {
        try {
            repository.restore(entry)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            events.send(LedgerEffect.Message("복원하지 못했어요. 다시 시도해 주세요."))
        }
    }

    fun finishDelete(entry: LedgerEntry) = viewModelScope.launch {
        try {
            repository.finishDelete(entry)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            // The row is already deleted. Startup retries orphaned photo cleanup.
        }
    }

    fun setDarkMode(enabled: Boolean) = viewModelScope.launch {
        try {
            application.setDarkMode(enabled)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            events.send(LedgerEffect.Message("화면 설정을 저장하지 못했어요."))
        }
    }

    class Factory(private val application: TtoMoneyApplication) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LedgerViewModel(application) as T
    }
}
