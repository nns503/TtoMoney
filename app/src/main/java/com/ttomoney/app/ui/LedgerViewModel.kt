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
import com.ttomoney.app.data.ImportState
import com.ttomoney.app.data.LedgerEntry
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

data class EditorState(
    val original: LedgerEntry? = null,
    val input: EntryInput = EntryInput(),
    val photos: List<DraftPhoto> = emptyList(),
    val errors: InputErrors = InputErrors(),
    val saving: Boolean = false,
    val saveError: String? = null,
    val candidateId: String? = null,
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
    val importEnabled = application.importEnabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val excludedKeywords = application.excludedKeywords.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    val pendingImports = application.paymentImporter.observePending().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val failedImport = application.failedImport
    val photoStore get() = repository.photoStore
    private var loadJob: Job? = null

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
        _selected.value = null
        _editor.value = if (entry == null) EditorState() else EditorState(
            original = entry,
            input = EntryInput(entry.kind, entry.amount.toString(), entry.date.toString(), entry.category, entry.title, entry.memo),
            photos = entry.photos.map { DraftPhoto(storedName = it) },
        )
    }

    fun closeEditor() { if (_editor.value?.saving != true) _editor.value = null }

    fun review(candidate: ImportCandidate) {
        _editor.value = EditorState(
            candidateId = candidate.id,
            input = EntryInput(amount = candidate.amount?.toString().orEmpty(),
                date = candidate.date.orEmpty(), title = candidate.merchant.orEmpty()),
        )
    }

    fun pastePayment(text: String) = importAction {
        val initial = _editor.value ?: return@importAction
        if (initial.saving || initial.original != null || initial.candidateId != null || initial.photos.isNotEmpty()) {
            return@importAction
        }
        when (val candidate = application.paymentImporter.paste(text)) {
            null -> events.send(LedgerEffect.Message("결제 문구를 찾지 못했어요."))
            else -> if (candidate.state == ImportState.REVIEW) {
                if (_editor.value === initial) {
                    _editor.value = initial.copy(
                        candidateId = candidate.id,
                        input = initial.input.copy(
                            amount = candidate.amount?.toString().orEmpty(),
                            date = candidate.date.orEmpty(),
                            title = candidate.merchant ?: initial.input.title,
                        ),
                        errors = InputErrors(),
                        saveError = null,
                    )
                }
            }
                else events.send(LedgerEffect.Message("이미 처리한 결제 문구예요."))
        }
    }

    fun exclude(candidate: ImportCandidate) = importAction {
        application.paymentImporter.exclude(candidate.id)
    }

    fun link(candidate: ImportCandidate, entry: LedgerEntry) = importAction {
        val linked = application.paymentImporter.link(candidate.id, entry.id)
        if (linked && _editor.value?.candidateId == candidate.id) _editor.value = null
        events.send(LedgerEffect.Message(if (linked) "기존 거래에 연결했어요." else "연결할 거래를 다시 확인해 주세요."))
    }

    fun setImportEnabled(enabled: Boolean) = importAction { application.setImportEnabled(enabled) }

    fun setExcludedKeyword(value: String, enabled: Boolean) = importAction {
        application.setExcludedKeyword(value, enabled)
    }

    private fun importAction(action: suspend () -> Unit) = viewModelScope.launch {
        try { action() }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) { events.send(LedgerEffect.Message("가져오기를 처리하지 못했어요. 다시 시도해 주세요.")) }
    }

    fun updateInput(input: EntryInput) {
        _editor.value?.takeUnless { it.saving }?.let {
            _editor.value = it.copy(input = input, errors = InputErrors(), saveError = null)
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

    fun save() {
        val editor = _editor.value?.takeUnless { it.saving } ?: return
        val errors = EntryValidation.validate(editor.input)
        if (!errors.isValid) {
            _editor.value = editor.copy(errors = errors)
            return
        }
        _editor.value = editor.copy(saving = true, saveError = null)
        viewModelScope.launch {
            try {
                if (editor.candidateId == null) repository.save(editor.input, editor.original, editor.photos)
                else if (!application.paymentImporter.confirm(editor.candidateId, editor.input)) {
                    _editor.value = null
                    events.send(LedgerEffect.Message("이미 처리한 내역이에요."))
                    return@launch
                }
                _editor.value = null
                events.send(LedgerEffect.Message("저장했어요."))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _editor.value = editor.copy(saveError = "저장하지 못했어요. 사진을 확인하거나 제거한 뒤 다시 시도해 주세요. 입력 내용은 유지돼요.")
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
