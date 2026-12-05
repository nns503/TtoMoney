package com.ttomoney.app.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface LedgerDao {
    @Query("SELECT * FROM entries ORDER BY date DESC, createdAt DESC, id DESC")
    fun observeEntries(): Flow<List<LedgerEntry>>

    @Query("SELECT * FROM entries WHERE date = :day AND amount = :amount AND kind = 'EXPENSE'")
    suspend fun matchingExpenses(day: Long, amount: Long): List<LedgerEntry>

    @Query("SELECT * FROM entries ORDER BY date DESC, createdAt DESC, id DESC")
    suspend fun getEntries(): List<LedgerEntry>

    @Upsert suspend fun save(entry: LedgerEntry)

    @Query("DELETE FROM entries WHERE id = :id")
    suspend fun delete(id: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun restore(entry: LedgerEntry): Long
}

@Database(entities = [LedgerEntry::class, ImportCandidate::class], version = 2, exportSchema = true)
@TypeConverters(LedgerConverters::class)
abstract class LedgerDatabase : RoomDatabase() {
    abstract fun ledgerDao(): LedgerDao
    abstract fun importDao(): ImportDao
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
