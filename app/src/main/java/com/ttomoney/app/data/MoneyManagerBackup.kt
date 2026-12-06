package com.ttomoney.app.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.withTransaction
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

internal class MoneyManagerBackup(private val database: LedgerDatabase) {
    data class Preview(
        val newEntries: List<LedgerEntry>,
        val duplicates: Int,
        val skipped: Int,
    )

    suspend fun preview(context: Context, uri: Uri): Preview = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: throw UnsupportedBackup()
        input.use { preview(it, context.cacheDir) }
    }

    suspend fun preview(input: InputStream, cacheDir: File): Preview = withContext(Dispatchers.IO) {
        val file = File.createTempFile("money-manager-", ".sqlite", cacheDir)
        try {
            val header = ByteArray(SQLITE_HEADER.size)
            DataInputStream(input).readFully(header)
            if (!header.contentEquals(SQLITE_HEADER)) throw UnsupportedBackup()
            file.outputStream().buffered().use { output ->
                val buffer = ByteArray(8192)
                output.write(header)
                var size = header.size.toLong()
                while (true) {
                    coroutineContext.ensureActive()
                    val bytes = input.read(buffer)
                    if (bytes < 0) break
                    size += bytes
                    if (size > MAX_FILE_SIZE) throw UnsupportedBackup()
                    output.write(buffer, 0, bytes)
                }
            }
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
                .use { backup -> readPreview(backup) }
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    suspend fun save(preview: Preview): Int = database.withTransaction {
        val storage = database.ledgerStorage()
        val ledger = database.ledgerDao()
        var added = 0
        for (entry in preview.newEntries) {
            if (storage.findEntry(entry.id) == null) {
                ledger.save(entry)
                added++
            }
        }
        added
    }

    private suspend fun readPreview(backup: SQLiteDatabase): Preview {
        backup.execSQL("PRAGMA trusted_schema=OFF")
        requireTables(backup)
        val existingIds = database.ledgerStorage().getEntryIds().toHashSet()
        val entries = mutableListOf<LedgerEntry>()
        var skipped = 0
        var duplicates = 0
        val importedAt = System.currentTimeMillis()
        backup.rawQuery(TRANSACTIONS_QUERY, null).use { rows ->
            var count = 0
            while (rows.moveToNext()) {
                coroutineContext.ensureActive()
                if (++count > MAX_TRANSACTIONS) throw UnsupportedBackup()
                val entry = rows.toLedgerEntry(importedAt)
                when {
                    entry == null -> skipped++
                    !existingIds.add(entry.id) -> duplicates++
                    else -> entries.add(entry)
                }
            }
        }
        return Preview(entries, duplicates, skipped)
    }

    private fun requireTables(database: SQLiteDatabase) {
        val missing = mutableSetOf("INOUTCOME", "ZCATEGORY", "CURRENCY")
        database.rawQuery(
            "SELECT upper(name), sql FROM sqlite_master WHERE type='table' AND upper(name) IN ('INOUTCOME','ZCATEGORY','CURRENCY')",
            null,
        ).use { tables ->
            while (tables.moveToNext()) {
                if (tables.getString(1)?.trimStart()?.startsWith("CREATE TABLE", ignoreCase = true) == true) {
                    missing.remove(tables.getString(0))
                }
            }
        }
        if (missing.isNotEmpty()) throw UnsupportedBackup()
    }

    private fun Cursor.toLedgerEntry(importedAt: Long): LedgerEntry? {
        val uid = getString(0)?.trim()?.takeIf { it.isNotEmpty() && it.length <= 128 } ?: return null
        val kind = when (getString(1)?.trim()) {
            "0" -> EntryKind.INCOME
            "1" -> EntryKind.EXPENSE
            else -> return null
        }
        if (getString(2) != "KRW" || !getString(3).isNullOrBlank()) return null
        val amount = getString(4)?.trim()?.takeIf(WON_AMOUNT::matches)?.substringBefore('.')?.toLongOrNull()
        if (amount == null || amount !in 1..EntryValidation.MAX_AMOUNT) return null
        val date = transactionDate(getString(5), getString(6)) ?: return null
        return LedgerEntry(
            id = UUID.nameUUIDFromBytes("money-manager-android:$uid".toByteArray(Charsets.UTF_8)).toString(),
            kind = kind,
            amount = amount,
            date = date,
            title = getString(7).orEmpty().trim(),
            memo = getString(8).orEmpty(),
            category = getString(9)?.trim()?.takeIf { it.isNotEmpty() } ?: "미분류",
            createdAt = importedAt,
        )
    }

    private fun transactionDate(displayedDay: String?, timestamp: String?): LocalDate? {
        val date = if (!displayedDay.isNullOrBlank()) {
            try { LocalDate.parse(displayedDay.trim()) } catch (_: DateTimeParseException) { return null }
        } else {
            val millis = timestamp?.trim()?.takeIf { it.length == 13 }?.toLongOrNull() ?: return null
            Instant.ofEpochMilli(millis).atZone(SEOUL).toLocalDate()
        }
        return date.takeIf { it.year in 1900..9999 }
    }

    private class UnsupportedBackup : Exception()

    private companion object {
        val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
        val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        val WON_AMOUNT = Regex("[0-9]{1,12}(?:\\.0+)?")
        const val MAX_FILE_SIZE = 128L * 1024 * 1024
        const val MAX_TRANSACTIONS = 50_000
        // WDATE is the calendar day shown in Money Manager. ZDATE is its epoch-millisecond fallback.
        const val TRANSACTIONS_QUERY = """
            SELECT substr(e.uid, 1, 129), e.DO_TYPE, c.ISO, e.toAssetUid,
                   CASE WHEN length(e.ZMONEY) <= 64 THEN e.ZMONEY END, e.WDATE, e.ZDATE,
                   substr(e.ZCONTENT, 1, 4096), substr(e.ZDATA, 1, 8192),
                   substr(coalesce(nullif(trim(cat.NAME), ''), e.CATEGORY_NAME), 1, 24)
            FROM INOUTCOME e
            LEFT JOIN CURRENCY c ON c.uid = e.currencyUid
            LEFT JOIN ZCATEGORY cat ON cat.uid = e.ctgUid
            WHERE coalesce(e.IS_DEL, 0) = 0
            ORDER BY e.AID
        """
    }
}
