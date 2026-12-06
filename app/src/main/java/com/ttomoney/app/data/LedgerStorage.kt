package com.ttomoney.app.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.withTransaction
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

internal const val ENTRY_NOTE = "ENTRY_NOTE"
internal const val NOTE_SCHEMA_VERSION = 1
internal val DEFAULT_CATEGORIES = listOf("미분류", "식비", "카페", "교통", "생활", "쇼핑", "문화", "급여", "기타")

@Entity(tableName = "account_books")
data class AccountBook(@PrimaryKey val id: String, val createdAt: Long, val updatedAt: Long)

@Entity(tableName = "entry_categories", indices = [Index(value = ["name"], unique = true)])
data class EntryCategory(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val archived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
)

@Entity(tableName = "contents")
data class ContentRow(
    @PrimaryKey val id: String,
    val type: String,
    @ColumnInfo(name = "schema_version") val schemaVersion: Int,
    val data: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "entries",
    foreignKeys = [
        ForeignKey(entity = AccountBook::class, parentColumns = ["id"], childColumns = ["book_id"]),
        ForeignKey(entity = EntryCategory::class, parentColumns = ["id"], childColumns = ["category_id"]),
        ForeignKey(entity = ContentRow::class, parentColumns = ["id"], childColumns = ["content_id"]),
    ],
    indices = [
        Index("book_id"), Index("category_id"), Index(value = ["content_id"], unique = true),
        Index(value = ["date", "amount", "kind"]),
    ],
)
data class EntryRow(
    @PrimaryKey val id: String,
    val kind: EntryKind,
    val amount: Long,
    val date: LocalDate,
    @ColumnInfo(name = "book_id") val bookId: String,
    @ColumnInfo(name = "category_id") val categoryId: String,
    @ColumnInfo(name = "content_id") val contentId: String?,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "0") val automatic: Boolean,
)

data class StoredEntry(
    @Embedded val entry: EntryRow,
    val categoryName: String,
    val noteData: String?,
    val noteType: String?,
    val noteVersion: Int?,
) {
    fun toEntry(): LedgerEntry {
        val note = noteData?.takeIf { noteType == ENTRY_NOTE && noteVersion == NOTE_SCHEMA_VERSION }
            ?.let(::JSONObject)
        return with(entry) {
            LedgerEntry(id, kind, amount, date, categoryName, title, note?.optString("memo").orEmpty(),
                note?.optJSONArray("photos")?.let(::photoNames).orEmpty(), createdAt, automatic, updatedAt)
        }
    }
}

internal fun encodeNote(memo: String, photos: List<String>): String =
    JSONObject().put("memo", memo).put("photos", JSONArray(photos)).toString()

private fun photoNames(array: JSONArray): List<String> =
    List(array.length()) { index -> array.getString(index) }

internal fun decodePhotoNames(value: String): List<String> = photoNames(JSONArray(value))

@Entity(
    tableName = "import_rules",
    foreignKeys = [
        ForeignKey(entity = EntryCategory::class, parentColumns = ["id"], childColumns = ["category_id"],
            onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("category_id")],
)
data class ImportRule(
    @PrimaryKey val merchantKey: String,
    val merchant: String,
    @ColumnInfo(name = "category_id") val categoryId: String,
    val createdAt: Long,
    val updatedAt: Long,
)

class LedgerDao(private val database: LedgerDatabase) {
    private val storage = database.ledgerStorage()

    fun observeEntries() = storage.observeEntries().map { rows -> rows.map(StoredEntry::toEntry) }
    suspend fun getEntries() = storage.getEntries().map(StoredEntry::toEntry)
    suspend fun matchingExpenses(day: Long, amount: Long) =
        storage.matchingExpenses(day, amount).map(StoredEntry::toEntry)
    fun observeCategories() = storage.observeCategories()
    fun observeRules() = storage.observeRules()

    suspend fun save(entry: LedgerEntry) = database.withTransaction {
        val previous = storage.findEntry(entry.id)
        val category = resolveCategory(entry.category)
        val hasContent = entry.memo.isNotEmpty() || entry.photos.isNotEmpty()
        val content = if (hasContent) previous?.contentId ?: UUID.randomUUID().toString() else null
        if (content != null) {
            val oldContent = previous?.contentId?.let { storage.findContent(it) }
            val data = encodeNote(entry.memo, entry.photos)
            if (oldContent?.data != data) {
                storage.saveContent(ContentRow(content, ENTRY_NOTE, NOTE_SCHEMA_VERSION, data,
                    oldContent?.createdAt ?: entry.updatedAt, entry.updatedAt))
            }
        }
        storage.save(EntryRow(entry.id, entry.kind, entry.amount, entry.date, previous?.bookId ?: storage.defaultBookId(),
            category.id, content, entry.title, entry.createdAt, entry.updatedAt, entry.automatic))
        if (content == null) previous?.contentId?.let { storage.deleteContent(it) }
    }

    suspend fun delete(id: String) = database.withTransaction {
        val contentId = storage.findEntry(id)?.contentId
        storage.deleteEntry(id)
        if (contentId != null) storage.deleteContent(contentId)
    }

    suspend fun deleteEntries(ids: Set<String>): List<LedgerEntry> = database.withTransaction {
        ids.chunked(500).flatMap { batch ->
            val matched = storage.findEntries(batch)
            storage.deleteEntries(batch)
            val contents = matched.mapNotNull { it.entry.contentId }
            if (contents.isNotEmpty()) storage.deleteContents(contents)
            matched.map(StoredEntry::toEntry)
        }
    }

    suspend fun restore(entry: LedgerEntry) = database.withTransaction {
        if (storage.findEntry(entry.id) == null) save(entry)
    }

    suspend fun addCategory(name: String): Boolean = database.withTransaction {
        val clean = name.trim()
        if (clean.isEmpty() || clean.length > 24) return@withTransaction false
        val current = storage.findCategory(clean)
        if (current == null) storage.insertCategory(EntryCategory(name = clean))
        else if (current.archived) storage.updateCategory(current.copy(archived = false, updatedAt = System.currentTimeMillis()))
        else return@withTransaction false
        true
    }

    suspend fun archiveCategory(id: String) = database.withTransaction {
        val category = storage.categoryById(id) ?: return@withTransaction
        if (category.name != DEFAULT_CATEGORIES.first()) {
            storage.updateCategory(category.copy(archived = true, updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun renameCategory(id: String, name: String): Boolean = database.withTransaction {
        val category = storage.categoryById(id) ?: return@withTransaction false
        val clean = name.trim()
        if (category.name == DEFAULT_CATEGORIES.first() || clean.isEmpty() || clean.length > 24 ||
            storage.findCategory(clean) != null
        ) return@withTransaction false
        storage.updateCategory(category.copy(name = clean, updatedAt = System.currentTimeMillis()))
        true
    }

    suspend fun rememberCategory(merchant: String, name: String) {
        val key = merchantKey(merchant)
        val category = storage.findCategory(name) ?: return
        if (key.isEmpty() || category.archived || name == DEFAULT_CATEGORIES.first()) return
        val now = System.currentTimeMillis()
        val existing = storage.findRule(key)
        storage.saveRule(ImportRule(key, merchant, category.id, existing?.createdAt ?: now, now))
    }

    suspend fun categoryForMerchant(merchant: String): String? = storage.categoryForMerchant(merchantKey(merchant))
    suspend fun forgetCategory(key: String) = storage.deleteRule(key)

    private suspend fun resolveCategory(name: String): EntryCategory {
        val clean = name.ifBlank { DEFAULT_CATEGORIES.first() }
        storage.findCategory(clean)?.let { return it }
        return EntryCategory(name = clean).also { storage.insertCategory(it) }
    }
}

internal fun merchantKey(name: String): String = name.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
