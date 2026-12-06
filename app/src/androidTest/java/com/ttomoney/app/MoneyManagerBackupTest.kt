package com.ttomoney.app

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ttomoney.app.data.EntryKind
import com.ttomoney.app.data.LedgerDatabase
import com.ttomoney.app.data.LedgerEntry
import com.ttomoney.app.data.MoneyManagerBackup
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MoneyManagerBackupTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun previewAndMergePreserveExistingDataAndSkipOverlappingTransactions() = runBlocking {
        val source = File.createTempFile("test-backup-", ".sqlite", context.cacheDir)
        val database = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java)
            .addCallback(LedgerDatabase.seed).build()
        try {
            SQLiteDatabase.openOrCreateDatabase(source, null).use { db ->
                db.execSQL("""CREATE TABLE INOUTCOME (AID INTEGER PRIMARY KEY, uid TEXT, DO_TYPE TEXT,
                    toAssetUid TEXT, ZMONEY VARCHAR, WDATE TEXT, ZDATE TEXT, ZCONTENT TEXT, ZDATA TEXT,
                    CATEGORY_NAME TEXT, currencyUid TEXT, ctgUid TEXT, IS_DEL INTEGER)""")
                db.execSQL("CREATE TABLE ZCATEGORY (uid TEXT, NAME TEXT)")
                db.execSQL("CREATE TABLE CURRENCY (uid TEXT, ISO TEXT)")
                db.execSQL("INSERT INTO ZCATEGORY VALUES ('food', '외식')")
                db.execSQL("INSERT INTO CURRENCY VALUES ('krw', 'KRW'), ('usd', 'USD')")
                db.execSQL("""INSERT INTO INOUTCOME VALUES
                    (1,'one','1',NULL,'18000.0','2026-06-01','1780400000000','점심','동료와 식사',NULL,'krw','food',0),
                    (2,'two','0',NULL,'35000','2026-06-02',NULL,'정산',NULL,'환급','krw',NULL,0),
                    (3,'transfer','2','other','5500','2026-06-02',NULL,NULL,NULL,NULL,'krw',NULL,0),
                    (4,'foreign','1',NULL,'35000','2026-06-02',NULL,NULL,NULL,NULL,'usd',NULL,0),
                    (5,'bad-amount','1',NULL,'1.5','2026-06-02',NULL,NULL,NULL,NULL,'krw',NULL,0),
                    (6,'deleted','1',NULL,'2500','2026-06-02',NULL,NULL,NULL,NULL,'krw',NULL,1),
                    (7,'one','1',NULL,'18000','2026-06-01',NULL,'중복',NULL,NULL,'krw','food',0),
                    (8,'bad-date','1',NULL,'5000','2026-02-30',NULL,NULL,NULL,NULL,'krw',NULL,0)""")
            }
            val importer = MoneyManagerBackup(database)
            val ledger = database.ledgerDao()
            val original = LedgerEntry(kind = EntryKind.EXPENSE, amount = 900, date = LocalDate.of(2026, 6, 1), title = "기존 내역")
            ledger.save(original)

            val preview = source.inputStream().use { importer.preview(it, context.cacheDir) }
            assertEquals(listOf(original), ledger.getEntries())
            assertEquals(2, preview.newEntries.size)
            assertEquals(4, preview.skipped)
            assertEquals(1, preview.duplicates)
            assertEquals(2, importer.save(preview))
            assertEquals(0, importer.save(preview))
            val saved = ledger.getEntries()
            val added = saved.single { it.title == "점심" }
            assertEquals("외식", added.category)
            assertEquals("동료와 식사", added.memo)
            assertEquals(LocalDate.of(2026, 6, 1), added.date)
            assertEquals(18000L, added.amount)
            assertEquals(EntryKind.INCOME, saved.single { it.title == "정산" }.kind)
            ledger.save(added.copy(title = "또머니에서 수정"))

            val repeated = source.inputStream().use { importer.preview(it, context.cacheDir) }
            assertTrue(repeated.newEntries.isEmpty())
            assertEquals(3, repeated.duplicates)
            assertEquals("또머니에서 수정", ledger.getEntries().single { it.id == added.id }.title)
        } finally {
            database.close()
            SQLiteDatabase.deleteDatabase(source)
        }
    }

    @Test fun unrelatedFileCannotModifyTheLedger() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java)
            .addCallback(LedgerDatabase.seed).build()
        try {
            val importer = MoneyManagerBackup(database)
            val wrong = "다른 앱의 백업".byteInputStream().use {
                runCatching { importer.preview(it, context.cacheDir) }
            }
            assertTrue(wrong.isFailure)
            assertTrue(database.ledgerDao().getEntries().isEmpty())
        } finally {
            database.close()
        }
    }
}
