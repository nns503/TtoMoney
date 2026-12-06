package com.ttomoney.app.data

import android.net.Uri
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class DraftPhoto(val storedName: String? = null, val uri: Uri? = null)

class LedgerRepository(private val dao: LedgerDao, val photoStore: PhotoStore) {
    fun observeEntries() = dao.observeEntries()

    suspend fun initialize() {
        val existing = dao.getEntries()
        photoStore.cleanExcept(existing.flatMap { it.photos }.toSet())
    }

    suspend fun save(
        input: EntryInput,
        original: LedgerEntry?,
        photos: List<DraftPhoto>,
        commit: suspend (LedgerEntry) -> Boolean = { dao.save(it); true },
    ): Boolean {
        require(EntryValidation.validate(input).isValid)
        require(photos.size <= PhotoStore.MAX_PHOTOS)
        val imported = mutableListOf<String>()
        var committed = false
        try {
            val names = photos.map { photo ->
                photo.storedName ?: photoStore.import(requireNotNull(photo.uri)).also(imported::add)
            }
            val entry = LedgerEntry(
                kind = input.kind,
                amount = input.amount.toLong(),
                date = LocalDate.parse(input.date),
                category = input.category.ifBlank { "미분류" },
                title = input.title.trim(),
                memo = input.memo,
                photos = names,
            ).let { if (original == null) it else it.copy(id = original.id, createdAt = original.createdAt, automatic = original.automatic, updatedAt = System.currentTimeMillis()) }
            // Finish committing and cleaning up together even if the activity leaves during save.
            return withContext(NonCancellable) {
                committed = commit(entry)
                if (!committed) {
                    photoStore.remove(imported)
                    return@withContext false
                }
                // A failed file cleanup must not turn a committed record into an apparent save failure.
                // Unreferenced files are retried on the next launch.
                runCatching { photoStore.remove(original?.photos.orEmpty().filterNot(names::contains)) }
                true
            }
        } catch (error: Exception) {
            if (!committed) withContext(NonCancellable) { photoStore.remove(imported) }
            if (error is CancellationException) throw error
            throw error
        }
    }

    suspend fun delete(entry: LedgerEntry) = dao.delete(entry.id)
    suspend fun deleteEntries(ids: Set<String>): Int = withContext(NonCancellable) {
        val deleted = dao.deleteEntries(ids)
        val photos = deleted.flatMap { it.photos }
        if (photos.isNotEmpty()) runCatching { removeUnusedPhotos(photos) }
        deleted.size
    }

    suspend fun restore(entry: LedgerEntry) { dao.restore(entry) }

    suspend fun finishDelete(entry: LedgerEntry) = removeUnusedPhotos(entry.photos)

    private suspend fun removeUnusedPhotos(photos: List<String>) {
        val used = dao.getEntries().flatMap { it.photos }.toSet()
        photoStore.remove(photos.filterNot(used::contains))
    }
}
