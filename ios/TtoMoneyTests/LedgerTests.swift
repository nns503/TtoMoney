import SwiftData
import XCTest
@testable import TtoMoney

@MainActor final class LedgerTests: XCTestCase {
    private let approval = "카드 승인 5,800원 · 누적 128,000원\n2026/12/05\n가맹점: 오후커피"

    func testParserUsesApprovalAmountAndValidatesDates() {
        let parsed = PaymentParser.parse(approval)
        XCTAssertEqual(parsed?.amount, 5800)
        XCTAssertEqual(parsed?.merchant, "오후커피")
        XCTAssertEqual(parsed?.day.map { dayText($0, "yyyy-MM-dd") }, "2026-12-05")
        XCTAssertTrue(parsed?.approved == true)
        XCTAssertNil(PaymentParser.parse(approval.replacingOccurrences(of: "2026/12/05", with: "2026/02/29"))?.day)
        XCTAssertNil(PaymentParser.parse("결제 인증번호 123456"))
        XCTAssertFalse(PaymentParser.parse(approval.replacingOccurrences(of: "승인", with: "승인 취소"))?.approved ?? true)
        XCTAssertNil(PaymentParser.parse(approval.replacingOccurrences(of: "5,800원", with: "5,800원 6,000원"))?.amount)
    }

    func testMerchantSuggestionMustBeCopiedFromTheMessage() {
        let text = "결제 완료 5,800원\n구매한 곳은 오후커피"
        XCTAssertEqual(PaymentParser.verifiedMerchant(in: text, output: "\"오후커피\""), "오후커피")
        XCTAssertNil(PaymentParser.verifiedMerchant(in: text, output: "새로운 카페"))
        XCTAssertNil(PaymentParser.verifiedMerchant(in: text, output: "5,800"))
        XCTAssertNil(PaymentParser.verifiedMerchant(in: text, output: "NONE"))
        XCTAssertNil(PaymentParser.verifiedMerchant(in: text, output: "5,800원\n구매한 곳은 오후커피"))
    }

    func testSeoulWeekAndYearBoundary() throws {
        let now = try XCTUnwrap(ISO8601DateFormatter().date(from: "2026-12-31T15:03:00Z"))
        let shorter = approval.replacingOccurrences(of: "2026/12/05", with: "01/01")
        XCTAssertEqual(PaymentParser.parse(shorter, receivedAt: now)?.day.map { dayText($0, "yyyy-MM-dd") }, "2027-01-01")
        XCTAssertNil(PaymentParser.parse(shorter)?.day)
        XCTAssertEqual(dayText(LedgerPeriod.week.interval(containing: now).start, "yyyy-MM-dd"), "2026-12-28")
        XCTAssertEqual(dayText(LedgerPeriod.year.interval(containing: now).start, "yyyy-MM-dd"), "2027-01-01")
    }

    func testAutomaticEntryRequiresOptInAndDeduplicatesNotifications() throws {
        let container = try LedgerStore.container(inMemory: true)
        let db = container.mainContext
        try LedgerStore.seed(db)
        try LedgerStore.seed(db)
        let settings = try XCTUnwrap(db.fetch(FetchDescriptor<LedgerPreferences>()).first)
        let body = approval + "\n결제수단: 신한카드 (1234)\n승인번호: 00012345"
        _ = try LedgerStore.receive(body, source: "카드", eventID: "1", receivedAt: .now, in: db)
        XCTAssertEqual(try db.fetchCount(FetchDescriptor<LedgerEntry>()), 0)
        settings.automatic = true
        try LedgerStore.commit(db)
        _ = try LedgerStore.receive(body, source: "카드", eventID: "1", receivedAt: .now, in: db)
        _ = try LedgerStore.receive(body, source: "카드", eventID: "1", receivedAt: .now, in: db)
        _ = try LedgerStore.receive(body.replacingOccurrences(of: "오후커피", with: "오후커피 주문"), source: "페이", eventID: "2", receivedAt: .now, in: db)
        let entries = try db.fetch(FetchDescriptor<LedgerEntry>())
        XCTAssertEqual(entries.count, 1)
        XCTAssertEqual(entries.first?.amount, 5800)
        XCTAssertEqual(entries.first?.automatic, true)
        let candidates = try db.fetch(FetchDescriptor<PaymentCandidate>())
        XCTAssertEqual(candidates.map(\.status).sorted(), ["linked", "recorded"])
    }

    func testKeywordExclusionAndManualRecovery() throws {
        let container = try LedgerStore.container(inMemory: true)
        let db = container.mainContext
        try LedgerStore.seed(db)
        let settings = try XCTUnwrap(db.fetch(FetchDescriptor<LedgerPreferences>()).first)
        settings.automatic = true
        settings.excludedKeywords = ["커피"]
        try LedgerStore.commit(db)
        _ = try LedgerStore.receive(approval, source: "카드", eventID: nil, receivedAt: .now, in: db)
        let candidate = try XCTUnwrap(db.fetch(FetchDescriptor<PaymentCandidate>()).first)
        XCTAssertEqual(candidate.state, .excluded)
        XCTAssertEqual(try db.fetchCount(FetchDescriptor<LedgerEntry>()), 0)
        try LedgerStore.changeStatus(candidate, to: .review, in: db)
        XCTAssertEqual(candidate.state, .review)
        var draft = EntryDraft()
        draft.day = try XCTUnwrap(candidate.transactionDay)
        draft.amount = "5800"
        draft.title = "오후커피"
        draft.category = try db.fetch(FetchDescriptor<EntryCategory>()).first { $0.name == "카페" }
        try LedgerStore.save(draft, existing: nil, candidate: candidate, remember: true, in: db)
        XCTAssertEqual(candidate.state, .recorded)
        XCTAssertEqual(try LedgerStore.category(for: "  오후커피 ", in: db)?.name, "카페")
        XCTAssertThrowsError(try LedgerStore.save(draft, existing: nil, candidate: candidate, remember: false, in: db))
        XCTAssertEqual(try db.fetchCount(FetchDescriptor<LedgerEntry>()), 1)
    }

    func testDraftEditKeepsIDAndMissingDatePasteCanLinkToExistingExpense() throws {
        let container = try LedgerStore.container(inMemory: true)
        let db = container.mainContext
        var draft = EntryDraft()
        draft.amount = "5800"
        draft.title = "오후커피"
        draft.memo = "영수증"
        draft.photos = [DraftPhoto(data: Data([1, 2, 3]))]
        try LedgerStore.save(draft, existing: nil, candidate: nil, remember: false, in: db)
        let original = try XCTUnwrap(db.fetch(FetchDescriptor<LedgerEntry>()).first)
        let id = original.id
        let noteID = try XCTUnwrap(original.photos.first?.id)
        var edited = EntryDraft(original)
        edited.title = "점심"
        try LedgerStore.save(edited, existing: original, candidate: nil, remember: false, in: db)
        XCTAssertEqual(original.id, id)
        XCTAssertEqual(original.photos.first?.id, noteID)
        XCTAssertEqual(original.memo, "영수증")
        let parsed = try XCTUnwrap(PaymentParser.parse("오후커피 5,800원 승인"))
        let pasted = PaymentCandidate(payment: parsed, source: "붙여넣기")
        XCTAssertEqual(try LedgerStore.matchingExpenses(edited, in: db).map(\.id), [id])
        try LedgerStore.link(pasted, to: original, using: edited, in: db)
        XCTAssertEqual(pasted.state, .linked)
        XCTAssertEqual(try db.fetchCount(FetchDescriptor<LedgerEntry>()), 1)
        edited.photos = []
        try LedgerStore.save(edited, existing: original, candidate: nil, remember: false, in: db)
        XCTAssertEqual(try db.fetchCount(FetchDescriptor<LedgerPhoto>()), 0)
    }
}
