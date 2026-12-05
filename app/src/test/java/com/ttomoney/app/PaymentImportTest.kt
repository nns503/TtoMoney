package com.ttomoney.app

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ttomoney.app.data.EntryInput
import com.ttomoney.app.data.ImportState
import com.ttomoney.app.data.LedgerDatabase
import com.ttomoney.app.data.PaymentImporter
import com.ttomoney.app.data.ledgerMigration1To2
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PaymentImportTest {
    private lateinit var db: LedgerDatabase
    private lateinit var importer: PaymentImporter
    private val receivedAt = Instant.parse("2026-12-05T03:04:00Z").toEpochMilli()
    private val approval = "카드 승인 5,800원 · 누적 128,000원\n2026/12/05\n가맹점: 오후커피"

    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LedgerDatabase::class.java).build()
        importer = PaymentImporter(db)
    }

    @After fun cleanup() { db.close() }

    @Test fun automaticEntryUsesApprovalAmountAndProcessesDeliveryOnce() = runBlocking {
        val results = List(2) { async { importer.receive("card", "delivery1", receivedAt, approval, emptySet()) } }.awaitAll()
        assertEquals(ImportState.RECORDED, results[0]?.state)
        assertEquals(results[0]?.entryId, results[1]?.entryId)
        val entry = db.ledgerDao().getEntries().single()
        assertEquals(5800L, entry.amount)
        assertEquals(true, entry.automatic)
    }

    @Test fun similarSeparateDeliveryWaitsForDecisionAndCanBecomeAnotherEntry() = runBlocking {
        importer.receive("card", "delivery1", receivedAt, approval, emptySet())
        val candidate = requireNotNull(importer.receive("pay", "delivery2", receivedAt, approval, emptySet()))
        assertEquals(ImportState.REVIEW, candidate.state)
        assertEquals(1, db.ledgerDao().getEntries().size)
        val confirm = EntryInput(amount = "5800", date = "2026-12-05", title = "오후커피")
        assertEquals(true, importer.confirm(candidate.id, confirm))
        assertFalse(importer.confirm(candidate.id, confirm))
        assertEquals(2, db.ledgerDao().getEntries().size)
    }

    @Test fun adjustmentAndAmbiguousAmountCannotBeAutomaticallyRecorded() = runBlocking {
        val refund = importer.receive("card", "refund", receivedAt, approval.replace("승인", "승인 취소"), emptySet())
        val ambiguous = importer.receive("card", "ambiguous", receivedAt, approval.replace("5,800원", "5,800원 6,000원"), emptySet())
        val negative = importer.receive("card", "negative", receivedAt, approval.replace("5,800원", "-5,800원"), emptySet())
        assertEquals(ImportState.REVIEW, refund?.state)
        assertEquals(ImportState.REVIEW, ambiguous?.state)
        assertEquals(ImportState.REVIEW, negative?.state)
        assertEquals(0, db.ledgerDao().getEntries().size)
    }

    @Test fun exclusionAndNonPaymentDoNotAffectTheLedger() = runBlocking {
        val excluded = importer.receive("card", "excluded", receivedAt, approval, setOf("오후커피"))
        assertEquals(ImportState.EXCLUDED, excluded?.state)
        assertNull(importer.receive("card", "ad", receivedAt, "결제 이벤트 3,000원 혜택", emptySet()))
        assertEquals(0, db.ledgerDao().getEntries().size)
    }

    @Test fun clipboardWaitsForConfirmationWithoutInferringTheTransactionDate() = runBlocking {
        val candidate = importer.paste("오후커피 5,800원 승인 · 누적 128,000원")
        assertEquals(ImportState.REVIEW, candidate?.state)
        assertEquals(5800L, candidate?.amount)
        assertEquals("오후커피", candidate?.merchant)
        assertNull(candidate?.date)
        assertEquals(0, db.ledgerDao().getEntries().size)
    }

    @Test fun linkingACandidateDoesNotChangeTheExistingEntryOrTotal() = runBlocking {
        val entry = requireNotNull(importer.receive("card", "1", receivedAt, approval, emptySet()))
        val duplicate = requireNotNull(importer.receive("pay", "2", receivedAt, approval, emptySet()))
        assertEquals(true, importer.link(duplicate.id, requireNotNull(entry.entryId)))
        assertEquals(ImportState.LINKED, db.importDao().find(duplicate.id)?.state)
        assertEquals(5800L, db.ledgerDao().getEntries().single().amount)
    }

    @Test fun upgradePreservesExistingLedgerAndAddsImportStorage() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "payment-migration-test.db"
        context.deleteDatabase(name)
        context.openOrCreateDatabase(name, 0, null).use { old ->
            old.execSQL("""CREATE TABLE entries (id TEXT NOT NULL PRIMARY KEY, kind TEXT NOT NULL,
                amount INTEGER NOT NULL, date INTEGER NOT NULL, category TEXT NOT NULL, title TEXT NOT NULL,
                memo TEXT NOT NULL, photos TEXT NOT NULL, createdAt INTEGER NOT NULL)""")
            old.execSQL("INSERT INTO entries VALUES ('previous','EXPENSE',7800,20790,'식비','점심','기존 메모','[\"photo.image\"]',1)")
            old.version = 1
        }
        val migrated = Room.databaseBuilder(context, LedgerDatabase::class.java, name)
            .addMigrations(ledgerMigration1To2).build()
        try {
            val existing = migrated.ledgerDao().getEntries().single()
            assertEquals("previous", existing.id)
            assertEquals("기존 메모", existing.memo)
            assertEquals(listOf("photo.image"), existing.photos)
            assertFalse(existing.automatic)
            PaymentImporter(migrated).receive("card", "new", receivedAt, approval, emptySet())
            assertEquals(2, migrated.ledgerDao().getEntries().size)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }
}
