package com.ttomoney.app

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ttomoney.app.data.EntryInput
import com.ttomoney.app.data.EntryKind
import com.ttomoney.app.data.ImportConfirmation
import com.ttomoney.app.data.LedgerEntry
import com.ttomoney.imports.PaymentTextParser
import com.ttomoney.app.imports.OnDeviceMerchantAssistant
import com.ttomoney.app.data.ImportState
import com.ttomoney.app.data.LedgerDatabase
import com.ttomoney.app.data.PaymentImporter
import com.ttomoney.app.data.ledgerMigration1To2
import com.ttomoney.app.data.ledgerMigration2To3
import com.ttomoney.app.data.ledgerMigration3To4
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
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
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LedgerDatabase::class.java).addCallback(LedgerDatabase.seed).build()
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

    @Test fun merchantExclusionUsesTheParsedNameAndDoesNotMatchSimilarNames() = runBlocking {
        val payment = approval.replace("오후커피", "Cafe One")
        val rules = setOf("  CAFE   ONE ")
        val excluded = importer.receive("card", "1", receivedAt, payment, emptySet(), excludedMerchants = rules)
        assertEquals(ImportState.EXCLUDED, excluded?.state)
        assertEquals("제외한 가맹점이에요.", excluded?.reason)
        val allowed = importer.receive("card", "2", receivedAt, payment.replace("Cafe One", "Cafe One 지점"),
            emptySet(), excludedMerchants = rules)
        assertEquals(ImportState.RECORDED, allowed?.state)
        val entry = db.ledgerDao().getEntries().single()
        db.ledgerDao().save(entry.copy(title = "수정한 이름"))
        assertEquals("Cafe One 지점", importer.recordedMerchant(entry.id))
    }

    @Test fun merchantSuggestionsMustComeVerbatimFromTheMessage() {
        val text = "결제 완료 5,800원\n구매한 곳은 오후커피"
        assertEquals("오후커피", OnDeviceMerchantAssistant.verifiedName(text, "\"오후커피\""))
        assertNull(OnDeviceMerchantAssistant.verifiedName(text, "새로운 카페"))
        assertNull(OnDeviceMerchantAssistant.verifiedName(text, "5,800"))
        assertNull(OnDeviceMerchantAssistant.verifiedName(text, "NONE"))
        assertNull(OnDeviceMerchantAssistant.verifiedName(text, "5,800원\n구매한 곳은 오후커피"))
    }

    @Test fun clipboardWaitsForConfirmationWithoutInferringTheTransactionDate() = runBlocking {
        val candidate = importer.paste("오후커피 5,800원 승인 · 누적 128,000원")
        assertEquals(ImportState.REVIEW, candidate?.state)
        assertEquals(5800L, candidate?.amount)
        assertEquals("오후커피", candidate?.merchant)
        assertNull(candidate?.date)
        assertEquals(0, db.ledgerDao().getEntries().size)
    }

    @Test fun multilineSamsungApprovalExtractsMerchantAndDoesNotUseTheCumulativeAmount() {
        val message = "삼성1234승인 김*\n11,901원 일시불\n12/04 19:49 (주)샘플가맹점\n누적269,172원"
        val parsed = PaymentTextParser.parse(message, "2026-12-04")
        assertEquals(11901L, parsed?.amount)
        assertEquals("(주)샘플가맹점", parsed?.merchant)
        assertEquals("2026-12-04", parsed?.date)
        assertEquals(19 * 60 + 49, parsed?.transactionMinute)
        assertEquals(true, parsed?.eligibleForAutomaticEntry)
        val pasted = importer.paste(message.replace("\n", "\r\n"), LocalDate.of(2026, 12, 6))
        assertEquals("(주)샘플가맹점", pasted?.merchant)
        assertEquals("2026-12-04", pasted?.date)
        assertEquals(11901L, pasted?.amount)
        assertEquals(ImportState.REVIEW, pasted?.state)
        assertEquals("(주)샘플가맹점", PaymentTextParser.parse(message.replace("\n누적", " 누적"))?.merchant)
        assertNull(PaymentTextParser.parse(message.replace("11,901원 일시불", ""))?.amount)
        assertNull(PaymentTextParser.parse(message.replace("11,901원 일시불", "11,901원 12,901원 일시불"))?.amount)
    }

    @Test fun clipboardSuggestsPreviousYearAcrossNewYearAndLeavesInvalidOrAmbiguousDatesBlank() {
        val anchor = LocalDate.of(2027, 1, 1)
        fun pasted(day: String) = importer.paste(approval.replace("2026/12/05", day), anchor)?.date
        assertEquals("2026-12-31", pasted("12/31"))
        assertEquals("2027-01-01", pasted("01/01"))
        assertEquals("2025-12-31", pasted("2025/12/31"))
        assertNull(pasted("02/30"))
        assertNull(pasted("12/31\n01/01"))
        assertNull(pasted("2026/02/30\n12/31"))
    }

    @Test fun linkingACandidateDoesNotChangeTheExistingEntryOrTotal() = runBlocking {
        val entry = requireNotNull(importer.receive("card", "1", receivedAt, approval, emptySet()))
        val duplicate = requireNotNull(importer.receive("pay", "2", receivedAt, approval, emptySet()))
        assertEquals(true, importer.link(duplicate.id, requireNotNull(entry.entryId)))
        assertEquals(ImportState.LINKED, db.importDao().find(duplicate.id)?.state)
        assertEquals(5800L, db.ledgerDao().getEntries().single().amount)
    }

    @Test fun approvalReferenceLinksAcrossSourcesEvenWithDifferentMerchantNames() = runBlocking {
        val identified = "$approval\n결제수단: 신한카드 (1234)\n승인번호: 00012345"
        val first = requireNotNull(importer.receive("card", "1", receivedAt, identified, emptySet()))
        val second = importer.receive("pay", "2", receivedAt, identified.replace("오후커피", "오후커피 주문"), emptySet())
        assertEquals(ImportState.LINKED, second?.state)
        assertEquals(first.entryId, second?.entryId)
        val differentApproval = importer.receive("pay", "3", receivedAt, identified.replace("00012345", "00012346"), emptySet())
        assertEquals(ImportState.REVIEW, differentApproval?.state)
        assertEquals(1, db.ledgerDao().getEntries().size)
    }

    @Test fun differentPaymentChannelsConvergeWhenTheCardAlertArrivesLast() = runBlocking {
        val card = approval.replace("2026/12/05", "2026/12/05 12:04")
        val pay = card.replace("오후커피", "(주) 오후 커피")
        importer.receive("chat", "pay", receivedAt, pay, emptySet(), requireReview = true, channel = "카카오페이")
        importer.receive("chat", "card-bot", receivedAt + 500, card, emptySet(), requireReview = true, channel = "신한카드")
        assertEquals(2, importer.observePending().first().size)
        val confirmed = requireNotNull(importer.receive("card", "issuer", receivedAt + 1_000, card, emptySet()))
        assertEquals(ImportState.RECORDED, confirmed.state)
        assertEquals(5800L, db.ledgerDao().getEntries().single().amount)
        assertEquals(0, importer.observePending().first().size)
    }

    @Test fun sameMinuteFromDifferentAppsLinksOnlyOncePerChannel() = runBlocking {
        val card = approval.replace("2026/12/05", "2026/12/05 12:04")
        val issuer = importer.receive("card", "issuer", receivedAt, card, emptySet())
        val first = importer.receive("pay", "pay", receivedAt + 100, card, emptySet())
        val second = importer.receive("pay", "another-pay", receivedAt + 500, card, emptySet())
        assertEquals(ImportState.LINKED, first?.state)
        assertEquals(issuer?.entryId, first?.entryId)
        assertEquals(ImportState.REVIEW, second?.state)
        assertEquals(1, importer.observePending().first().size)
        assertEquals(1, db.ledgerDao().getEntries().size)
    }

    @Test fun approximateTimeAndSimilarMerchantAreReviewEvidence() = runBlocking {
        val card = approval.replace("2026/12/05", "2026/12/05 12:04")
        importer.receive("card", "issuer", receivedAt, card, emptySet())
        val pay = card.replace("12:04", "12:05").replace("오후커피", "오후커피 주문")
        val uncertain = importer.receive("pay", "notice", receivedAt + 100, pay, emptySet())
        assertEquals(ImportState.REVIEW, uncertain?.state)
        assertEquals("같은 결제인지 확인해 주세요. 일치 점수 79/100", uncertain?.reason)
        assertEquals(1, db.ledgerDao().getEntries().size)
    }

    @Test fun conflictingApprovalOnALinkedNotificationPreventsAnotherAutoLink() = runBlocking {
        val card = approval.replace("2026/12/05", "2026/12/05 12:04")
        fun identified(number: String) = "$card\n결제수단: 신한카드 (1234)\n승인번호: $number"
        importer.receive("card", "issuer", receivedAt, card, emptySet())
        val first = importer.receive("pay", "first", receivedAt, identified("00012345"), emptySet())
        val conflicting = importer.receive("chat", "conflict", receivedAt, identified("00012346"), emptySet())
        assertEquals(ImportState.LINKED, first?.state)
        assertEquals(ImportState.REVIEW, conflicting?.state)
        assertEquals(1, db.ledgerDao().getEntries().size)
    }

    @Test fun twoMatchingLedgerEntriesRemainAmbiguous() = runBlocking {
        val card = approval.replace("2026/12/05", "2026/12/05 12:04")
        val first = requireNotNull(importer.receive("card", "first", receivedAt, card, emptySet()))
        val second = requireNotNull(importer.receive("card", "second", receivedAt + 10, card, emptySet()))
        assertEquals(ImportState.REVIEW, second.state)
        val confirm = EntryInput(amount = "5800", date = "2026-12-05", title = "오후커피")
        assertEquals(true, importer.confirm(second.id, confirm))
        val third = importer.receive("pay", "third", receivedAt + 100, card, emptySet())
        assertEquals(ImportState.RECORDED, first.state)
        assertEquals(ImportState.REVIEW, third?.state)
        assertEquals(2, db.ledgerDao().getEntries().size)
    }

    @Test fun editingPastedDateChecksDuplicatesAtCommitAndLeavingPreviewWritesNothing() = runBlocking {
        val original = requireNotNull(importer.receive("card", "1", receivedAt, approval, emptySet()))
        val draft = requireNotNull(importer.paste("다른 이름 5,800원 승인"))
        assertNull(db.importDao().find(draft.id))
        val entry = LedgerEntry(kind = EntryKind.EXPENSE, amount = 5800, date = LocalDate.of(2026, 12, 5))
        val result = importer.saveCandidate(draft, entry, rememberCategory = false, allowSeparate = false)
        assertEquals(original.entryId, (result as ImportConfirmation.Compare).entries.single().id)
        assertEquals(true, importer.link(draft, requireNotNull(original.entryId), entry.date, entry.amount))
        assertEquals(ImportState.LINKED, db.importDao().find(draft.id)?.state)
        assertEquals(1, db.ledgerDao().getEntries().size)
    }

    @Test fun excludedCandidateCanBeReopenedWithoutCreatingATransaction() = runBlocking {
        val candidate = requireNotNull(importer.receive("card", "1", receivedAt, approval, setOf("커피")))
        importer.reopen(candidate.id)
        assertEquals(ImportState.REVIEW, db.importDao().find(candidate.id)?.state)
        assertEquals(0, db.ledgerDao().getEntries().size)
    }

    @Test fun acknowledgedMerchantRuleFollowsCategoryRenameAndStopsWhenArchived() = runBlocking {
        val first = requireNotNull(importer.receive("chat", "1", receivedAt, approval, emptySet(), requireReview = true))
        assertEquals(ImportState.REVIEW, first.state)
        val ledger = db.ledgerDao()
        val entry = LedgerEntry(kind = EntryKind.EXPENSE, amount = 5800, date = LocalDate.of(2026, 12, 5),
            category = "카페", title = "오후커피")
        assertEquals(true, importer.confirm(first, entry, rememberCategory = true))
        val category = requireNotNull(db.ledgerStorage().findCategory("카페"))
        assertEquals(true, ledger.renameCategory(category.id, "커피"))
        importer.receive("card", "2", receivedAt, approval.replace("5,800원", "6,800원"), emptySet())
        assertEquals(setOf("커피"), ledger.getEntries().map { it.category }.toSet())
        ledger.archiveCategory(category.id)
        importer.receive("card", "3", receivedAt, approval.replace("5,800원", "7,800원"), emptySet())
        assertEquals("미분류", ledger.getEntries().single { it.amount == 7800L }.category)
    }

    @Test fun parsesCompactCardAndExplicitPayFields() {
        val compact = PaymentTextParser.parse("[신한카드] 1234 홍*동님 승인 5,800원 일시불 12/05 12:04 오후커피 누적 128,000원", "2026-12-05")
        assertEquals(5800L, compact?.amount)
        assertEquals("오후커피", compact?.merchant)
        assertEquals("2026-12-05", compact?.date)
        val pay = PaymentTextParser.parse("결제 완료\n결제금액: ₩5,800\n결제일: 2026년 12월 5일\n결제처: 오후커피")
        assertEquals(5800L, pay?.amount)
        assertEquals("2026-12-05", pay?.date)
        assertEquals(true, pay?.eligibleForAutomaticEntry)
        assertNull(PaymentTextParser.parse("결제 인증 번호가 아닌 인증코드 123456"))
    }

    @Test fun shortDateUsesSeoulDayAndStaleOrInvalidDatesStayInReview() = runBlocking {
        val justAfterNewYearInSeoul = Instant.parse("2026-12-31T15:03:00Z").toEpochMilli()
        val current = importer.receive("card", "current", justAfterNewYearInSeoul,
            approval.replace("2026/12/05", "01/01"), emptySet())
        val stale = importer.receive("card", "stale", justAfterNewYearInSeoul,
            approval.replace("2026/12/05", "12/31"), emptySet())
        val impossible = importer.receive("card", "impossible", justAfterNewYearInSeoul,
            approval.replace("2026/12/05", "2027/02/29"), emptySet())
        assertEquals(ImportState.RECORDED, current?.state)
        assertEquals("2027-01-01", current?.date)
        assertEquals(ImportState.REVIEW, stale?.state)
        assertEquals(ImportState.REVIEW, impossible?.state)
        assertNull(stale?.date)
        assertNull(impossible?.date)
        assertEquals(LocalDate.of(2027, 1, 1), db.ledgerDao().getEntries().single().date)
    }

    @Test fun removingExclusionAffectsNewDeliveriesButDoesNotReplayHistory() = runBlocking {
        val raw = approval.replace("오후커피", "TRAFFIC 가맹점")
        val old = importer.receive("card", "before-rule", receivedAt, raw, emptySet())
        val excluded = importer.receive("card", "rule-active", receivedAt, raw, setOf("traffic"))
        val replay = importer.receive("card", "rule-active", receivedAt, raw, emptySet())
        val new = importer.receive("card", "after-removal", receivedAt, raw.replace("5,800원", "7,800원"), emptySet())
        assertEquals(ImportState.RECORDED, old?.state)
        assertEquals(ImportState.EXCLUDED, excluded?.state)
        assertEquals(excluded, replay)
        assertEquals(ImportState.RECORDED, new?.state)
        assertEquals(setOf(5800L, 7800L), db.ledgerDao().getEntries().map { it.amount }.toSet())
    }

    @Test fun twoConcurrentConfirmationsCanWriteOnlyOneTransaction() = runBlocking {
        val candidate = requireNotNull(importer.receive("chat", "race", receivedAt, approval, emptySet(), requireReview = true))
        val first = LedgerEntry(kind = EntryKind.EXPENSE, amount = 5800, date = LocalDate.of(2026, 12, 5), title = "첫 저장")
        val second = first.copy(id = "second", title = "두 번째 저장")
        val results = listOf(first, second).map { entry ->
            async { importer.saveCandidate(candidate, entry, rememberCategory = false, allowSeparate = true) }
        }.awaitAll()
        assertEquals(1, results.count { it == ImportConfirmation.Saved })
        assertEquals(1, results.count { it == ImportConfirmation.AlreadyProcessed })
        val saved = db.ledgerDao().getEntries().single()
        assertEquals(saved.id, db.importDao().find(candidate.id)?.entryId)
        assertEquals(5800L, saved.amount)
    }

    @Test fun sameAmountIncomeOrPreviousDayDoesNotBlockNewExpense() = runBlocking {
        val date = LocalDate.of(2026, 12, 5)
        val ledger = db.ledgerDao()
        ledger.save(LedgerEntry(kind = EntryKind.INCOME, amount = 5800, date = date))
        ledger.save(LedgerEntry(kind = EntryKind.EXPENSE, amount = 5800, date = date.minusDays(1)))
        val fresh = importer.receive("card", "new-expense", receivedAt, approval, emptySet())
        assertEquals(ImportState.RECORDED, fresh?.state)
        assertEquals(3, ledger.getEntries().size)
        assertEquals(fresh?.entryId, ledger.matchingExpenses(date.toEpochDay(), 5800).single().id)
    }

    @Test fun linkingRejectsATargetEditedWhileTheComparisonWasOpen() = runBlocking {
        val original = requireNotNull(importer.receive("card", "existing", receivedAt, approval, emptySet()))
        val duplicate = requireNotNull(importer.receive("pay", "duplicate", receivedAt, approval, emptySet()))
        val ledger = db.ledgerDao()
        val entry = ledger.getEntries().single()
        ledger.save(entry.copy(amount = 6800))
        assertFalse(importer.link(duplicate.id, requireNotNull(original.entryId)))
        assertEquals(ImportState.REVIEW, db.importDao().find(duplicate.id)?.state)
        assertEquals(6800L, ledger.getEntries().single().amount)
    }

    @Test fun upgradeFromVersionTwoKeepsCandidateAndAutomaticEntry() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "payment-migration-v2-test.db"
        context.deleteDatabase(name)
        context.openOrCreateDatabase(name, 0, null).use { old ->
            old.execSQL("""CREATE TABLE entries (id TEXT NOT NULL PRIMARY KEY, kind TEXT NOT NULL,
                amount INTEGER NOT NULL, date INTEGER NOT NULL, category TEXT NOT NULL, title TEXT NOT NULL,
                memo TEXT NOT NULL, photos TEXT NOT NULL, createdAt INTEGER NOT NULL, automatic INTEGER NOT NULL)""")
            old.execSQL("""CREATE TABLE import_candidates (
                id TEXT NOT NULL PRIMARY KEY, source TEXT NOT NULL, amount INTEGER, date TEXT,
                merchant TEXT, state TEXT NOT NULL, reason TEXT, entryId TEXT,
                createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)""")
            old.execSQL("INSERT INTO entries VALUES ('old','EXPENSE',7800,20790,'나의 분류','점심','','[]',1,1)")
            old.execSQL("INSERT INTO import_candidates VALUES ('old-candidate','card',7800,'2026-12-02','점심','RECORDED',NULL,'old',1,2)")
            old.version = 2
        }
        val migrated = Room.databaseBuilder(context, LedgerDatabase::class.java, name)
            .addMigrations(ledgerMigration1To2, ledgerMigration2To3, ledgerMigration3To4).addCallback(LedgerDatabase.seed).build()
        try {
            val entry = migrated.ledgerDao().getEntries().single()
            assertEquals("나의 분류", entry.category)
            assertEquals(true, entry.automatic)
            assertEquals(entry.id, migrated.importDao().find("old-candidate")?.entryId)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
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
            .addMigrations(ledgerMigration1To2, ledgerMigration2To3, ledgerMigration3To4).addCallback(LedgerDatabase.seed).build()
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
