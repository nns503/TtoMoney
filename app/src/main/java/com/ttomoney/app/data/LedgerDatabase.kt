package com.ttomoney.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID
import kotlinx.coroutines.flow.Flow

@Dao
interface LedgerStorage {
    @Query(ENTRY_QUERY + " ORDER BY e.date DESC, e.createdAt DESC, e.id DESC")
    fun observeEntries(): Flow<List<StoredEntry>>

    @Query(ENTRY_QUERY + " WHERE e.date = :day AND e.amount = :amount AND e.kind = 'EXPENSE'")
    suspend fun matchingExpenses(day: Long, amount: Long): List<StoredEntry>

    @Query("SELECT EXISTS(SELECT 1 FROM entries WHERE date = :day AND amount = :amount AND kind = 'EXPENSE')")
    suspend fun hasMatchingExpense(day: Long, amount: Long): Boolean

    @Query(ENTRY_QUERY + " ORDER BY e.date DESC, e.createdAt DESC, e.id DESC")
    suspend fun getEntries(): List<StoredEntry>

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun findEntry(id: String): EntryRow?

    @Query(ENTRY_QUERY + " WHERE e.id IN (:ids)")
    suspend fun findEntries(ids: List<String>): List<StoredEntry>

    @Query("SELECT id FROM entries")
    suspend fun getEntryIds(): List<String>

    @Query("SELECT id FROM account_books ORDER BY createdAt, id LIMIT 1")
    suspend fun defaultBookId(): String

    @Query("SELECT * FROM contents WHERE id = :id")
    suspend fun findContent(id: String): ContentRow?

    @Upsert suspend fun save(entry: EntryRow)
    @Upsert suspend fun saveContent(content: ContentRow)
    @Query("DELETE FROM contents WHERE id = :id") suspend fun deleteContent(id: String)
    @Query("DELETE FROM entries WHERE id = :id") suspend fun deleteEntry(id: String)
    @Query("DELETE FROM entries WHERE id IN (:ids)") suspend fun deleteEntries(ids: List<String>)
    @Query("DELETE FROM contents WHERE id IN (:ids)") suspend fun deleteContents(ids: List<String>)

    @Query("SELECT * FROM entry_categories WHERE archived = 0 ORDER BY name, id")
    fun observeCategories(): Flow<List<EntryCategory>>

    @Query("SELECT * FROM entry_categories WHERE name = :name")
    suspend fun findCategory(name: String): EntryCategory?

    @Query("SELECT * FROM entry_categories WHERE id = :id")
    suspend fun categoryById(id: String): EntryCategory?

    @Insert suspend fun insertCategory(category: EntryCategory)
    @Update suspend fun updateCategory(category: EntryCategory)

    @Query("""SELECT r.* FROM import_rules r JOIN entry_categories c ON r.category_id = c.id
        WHERE c.archived = 0 ORDER BY r.merchantKey""")
    fun observeRules(): Flow<List<ImportRule>>

    @Query("""SELECT c.name FROM import_rules r JOIN entry_categories c ON r.category_id = c.id
        WHERE r.merchantKey = :key AND c.archived = 0""")
    suspend fun categoryForMerchant(key: String): String?

    @Query("SELECT * FROM import_rules WHERE merchantKey = :key")
    suspend fun findRule(key: String): ImportRule?
    @Upsert suspend fun saveRule(rule: ImportRule)
    @Query("DELETE FROM import_rules WHERE merchantKey = :key") suspend fun deleteRule(key: String)
}

private const val ENTRY_QUERY = """SELECT e.*, c.name AS categoryName, n.data AS noteData,
    n.type AS noteType, n.schema_version AS noteVersion
    FROM entries e JOIN entry_categories c ON c.id = e.category_id
    LEFT JOIN contents n ON n.id = e.content_id"""

@Database(
    entities = [AccountBook::class, EntryCategory::class, EntryRow::class, ContentRow::class,
        ImportCandidate::class, ImportRule::class],
    version = 4,
    exportSchema = true,
)
@TypeConverters(LedgerConverters::class)
abstract class LedgerDatabase : RoomDatabase() {
    abstract fun ledgerStorage(): LedgerStorage
    abstract fun importDao(): ImportDao
    private val ledger by lazy { LedgerDao(this) }

    fun ledgerDao(): LedgerDao = ledger

    companion object {
        val seed = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                seedLedger(db)
            }
        }
    }
}

val ledgerMigration1To2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE entries ADD COLUMN automatic INTEGER NOT NULL DEFAULT 0")
        db.execSQL("""
            CREATE TABLE import_candidates (
                id TEXT NOT NULL PRIMARY KEY, source TEXT NOT NULL, amount INTEGER, date TEXT,
                merchant TEXT, state TEXT NOT NULL, reason TEXT, entryId TEXT,
                createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL
            )
        """.trimIndent())
    }
}

val ledgerMigration2To3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE entries RENAME TO entries_v2")
        db.execSQL("""CREATE TABLE account_books (
            id TEXT NOT NULL PRIMARY KEY, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)""")
        db.execSQL("""CREATE TABLE entry_categories (
            id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, archived INTEGER NOT NULL,
            createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)""")
        db.execSQL("CREATE UNIQUE INDEX index_entry_categories_name ON entry_categories (name)")
        db.execSQL("""CREATE TABLE contents (
            id TEXT NOT NULL PRIMARY KEY, type TEXT NOT NULL, schema_version INTEGER NOT NULL,
            data TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)""")
        db.execSQL("""CREATE TABLE entries (
            id TEXT NOT NULL PRIMARY KEY, kind TEXT NOT NULL, amount INTEGER NOT NULL, date INTEGER NOT NULL,
            book_id TEXT NOT NULL, category_id TEXT NOT NULL, content_id TEXT, title TEXT NOT NULL,
            createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, automatic INTEGER NOT NULL DEFAULT 0,
            FOREIGN KEY(book_id) REFERENCES account_books(id),
            FOREIGN KEY(category_id) REFERENCES entry_categories(id),
            FOREIGN KEY(content_id) REFERENCES contents(id))""")
        db.execSQL("CREATE INDEX index_entries_book_id ON entries (book_id)")
        db.execSQL("CREATE INDEX index_entries_category_id ON entries (category_id)")
        db.execSQL("CREATE UNIQUE INDEX index_entries_content_id ON entries (content_id)")
        db.execSQL("""CREATE TABLE import_rules (
            merchantKey TEXT NOT NULL PRIMARY KEY, merchant TEXT NOT NULL, category_id TEXT NOT NULL,
            createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL,
            FOREIGN KEY(category_id) REFERENCES entry_categories(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_import_rules_category_id ON import_rules (category_id)")
        db.execSQL("ALTER TABLE import_candidates ADD COLUMN approvalKey TEXT")
        db.execSQL("CREATE INDEX index_import_candidates_approvalKey ON import_candidates (approvalKey)")
        val bookId = seedLedger(db)
        db.query("""SELECT category, MIN(createdAt) FROM entries_v2
            WHERE category != '' GROUP BY category""").use { rows ->
            while (rows.moveToNext()) {
                categorySeed(db, rows.getString(0), rows.getLong(1))
            }
        }
        db.query("SELECT id, memo, photos, createdAt FROM entries_v2 WHERE memo != '' OR photos != '[]'").use { rows ->
            while (rows.moveToNext()) {
                db.execSQL("INSERT INTO contents VALUES (?, ?, ?, ?, ?, ?)", arrayOf<Any>(
                    rows.getString(0), ENTRY_NOTE, NOTE_SCHEMA_VERSION,
                    encodeNote(rows.getString(1), decodePhotoNames(rows.getString(2))),
                    rows.getLong(3), rows.getLong(3),
                ))
            }
        }
        db.execSQL("""INSERT INTO entries (id, kind, amount, date, book_id, category_id, content_id, title,
            createdAt, updatedAt, automatic)
            SELECT e.id, e.kind, e.amount, e.date, ?, c.id, n.id, e.title, e.createdAt,
                e.createdAt, e.automatic
            FROM entries_v2 e JOIN entry_categories c ON c.name = COALESCE(NULLIF(e.category, ''), '미분류')
            LEFT JOIN contents n ON e.id = n.id""", arrayOf(bookId))
        db.execSQL("DROP TABLE entries_v2")
    }
}

private fun seedLedger(db: SupportSQLiteDatabase): String {
    val now = System.currentTimeMillis()
    val bookId = UUID.randomUUID().toString()
    db.execSQL("INSERT INTO account_books VALUES (?, ?, ?)", arrayOf<Any>(bookId, now, now))
    DEFAULT_CATEGORIES.forEach { name -> categorySeed(db, name, now) }
    return bookId
}

private fun categorySeed(db: SupportSQLiteDatabase, name: String, now: Long) {
    db.execSQL("INSERT OR IGNORE INTO entry_categories VALUES (?, ?, 0, ?, ?)",
        arrayOf<Any>(UUID.randomUUID().toString(), name, now, now))
}

val ledgerMigration3To4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE import_candidates ADD COLUMN transactionMinute INTEGER")
        db.execSQL("ALTER TABLE import_candidates ADD COLUMN channel TEXT")
        db.execSQL("CREATE INDEX index_import_candidates_date_amount_createdAt ON import_candidates (date, amount, createdAt)")
        db.execSQL("CREATE INDEX index_import_candidates_entryId ON import_candidates (entryId)")
        db.execSQL("CREATE INDEX index_entries_date_amount_kind ON entries (date, amount, kind)")
    }
}
