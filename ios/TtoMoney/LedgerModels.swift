import Foundation
import SwiftData

enum EntryKind: String, CaseIterable, Identifiable {
    case expense = "지출"
    case income = "수입"
    var id: Self { self }
}

@Model final class EntryCategory {
    @Attribute(.unique) var id: UUID
    var name: String
    var archived: Bool
    var createdAt: Date
    var updatedAt: Date

    init(_ name: String) {
        id = UUID()
        self.name = name
        archived = false
        let now = Date.now
        createdAt = now
        updatedAt = now
    }
}

@Model final class LedgerEntry {
    @Attribute(.unique) var id: UUID
    var kindValue: String
    var amount: Int64
    var day: Date
    var title: String
    var memo: String
    var automatic: Bool
    var createdAt: Date
    var updatedAt: Date
    var category: EntryCategory?
    @Relationship(deleteRule: .cascade, inverse: \LedgerPhoto.entry)
    var photos: [LedgerPhoto] = []

    init(_ draft: EntryDraft, automatic: Bool = false) {
        id = UUID()
        kindValue = draft.kind.rawValue
        amount = draft.validAmount ?? 0
        day = koreanCalendar.startOfDay(for: draft.day)
        title = draft.title.trimmingCharacters(in: .whitespacesAndNewlines)
        memo = draft.memo
        category = draft.category
        self.automatic = automatic
        let now = Date.now
        createdAt = now
        updatedAt = now
    }

    var kind: EntryKind { EntryKind(rawValue: kindValue) ?? .expense }
    var displayTitle: String { title.isEmpty ? "내용 없음" : title }
    var categoryName: String { category?.name ?? "미분류" }
}

@Model final class LedgerPhoto {
    var id: UUID
    var position: Int
    @Attribute(.externalStorage) var data: Data
    var entry: LedgerEntry?

    init(data: Data, position: Int) {
        id = UUID()
        self.data = data
        self.position = position
    }
}

enum ImportStatus: String { case review, excluded, recorded, linked }

@Model final class PaymentCandidate {
    @Attribute(.unique) var id: UUID
    var source: String
    var amount: Int64?
    var transactionDay: Date?
    var merchant: String?
    var status: String
    var reason: String
    var deliveryHash: String?
    var approvalHash: String?
    var entryID: UUID?
    var createdAt: Date
    var updatedAt: Date

    init(payment: ParsedPayment, source: String, deliveryHash: String? = nil, now: Date = .now) {
        id = UUID()
        self.source = source
        amount = payment.amount
        transactionDay = payment.day
        merchant = payment.merchant
        status = ImportStatus.review.rawValue
        reason = "결제 내용을 확인해 주세요."
        self.deliveryHash = deliveryHash
        approvalHash = payment.approvalHash
        createdAt = now
        updatedAt = now
    }

    var state: ImportStatus {
        get { ImportStatus(rawValue: status) ?? .review }
        set { status = newValue.rawValue; updatedAt = .now }
    }
}

@Model final class MerchantRule {
    @Attribute(.unique) var key: String
    var merchant: String
    var category: EntryCategory?
    var createdAt: Date
    var updatedAt: Date

    init(merchant: String, category: EntryCategory) {
        self.merchant = merchant
        key = merchantKey(merchant)
        self.category = category
        let now = Date.now
        createdAt = now
        updatedAt = now
    }
}

@Model final class LedgerPreferences {
    @Attribute(.unique) var id: String = "local"
    var automatic = false
    var excludedKeywords: [String] = []
    var createdAt: Date = Date.now
    var updatedAt: Date = Date.now
    init() {}
}

struct DraftPhoto: Identifiable {
    let id: UUID
    let data: Data

    init(id: UUID = UUID(), data: Data) {
        self.id = id
        self.data = data
    }
}

struct EntryDraft {
    var kind: EntryKind = .expense
    var amount = ""
    var day: Date = .now
    var category: EntryCategory?
    var title = ""
    var memo = ""
    var photos: [DraftPhoto] = []

    init() {}

    init(_ entry: LedgerEntry) {
        kind = entry.kind
        amount = String(entry.amount)
        day = entry.day
        category = entry.category
        title = entry.title
        memo = entry.memo
        photos = entry.photos.sorted { $0.position < $1.position }.map { DraftPhoto(id: $0.id, data: $0.data) }
    }

    var validAmount: Int64? {
        guard amount.utf8.allSatisfy({ 48...57 ~= $0 }), let value = Int64(amount),
              (1...999_999_999_999).contains(value) else { return nil }
        return value
    }
}

let koreanTimeZone = TimeZone(identifier: "Asia/Seoul")!
let koreanLocale = Locale(identifier: "ko_KR")

var koreanCalendar: Calendar {
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = koreanTimeZone
    calendar.locale = koreanLocale
    calendar.firstWeekday = 2
    return calendar
}

enum LedgerPeriod: String, CaseIterable, Identifiable {
    case day = "일간", week = "주간", month = "월간", year = "연간"
    var id: Self { self }

    var component: Calendar.Component {
        switch self {
        case .day: .day
        case .week: .weekOfYear
        case .month: .month
        case .year: .year
        }
    }

    func interval(containing date: Date) -> DateInterval {
        koreanCalendar.dateInterval(of: component, for: date)!
    }

    func shift(_ date: Date, by count: Int) -> Date {
        koreanCalendar.date(byAdding: component, value: count, to: interval(containing: date).start)!
    }

    func title(_ date: Date) -> String {
        switch self {
        case .day: dayText(date, "yyyy.M.d")
        case .week:
            "\(dayText(interval(containing: date).start, "M.d")) – \(dayText(shift(date, by: 1).addingTimeInterval(-1), "M.d"))"
        case .month: dayText(date, "yyyy년 M월")
        case .year: dayText(date, "yyyy년")
        }
    }
}

func dayText(_ date: Date, _ format: String) -> String {
    let formatter = DateFormatter()
    formatter.locale = koreanLocale
    formatter.calendar = koreanCalendar
    formatter.timeZone = koreanTimeZone
    formatter.dateFormat = format
    return formatter.string(from: date)
}

func money(_ amount: Int64) -> String { amount.formatted(.number.locale(koreanLocale)) }
func merchantKey(_ merchant: String) -> String { merchant.split(whereSeparator: \.isWhitespace).joined(separator: " ").lowercased() }

enum LedgerError: LocalizedError {
    case invalidAmount, invalidImage, duplicateCategory, stale
    var errorDescription: String? {
        switch self {
        case .invalidAmount: "1~999,999,999,999 사이의 정수 금액을 입력해 주세요."
        case .invalidImage: "사진은 최대 5장, 한 장당 10MB까지 첨부할 수 있어요."
        case .duplicateCategory: "다른 분류 이름을 입력해 주세요."
        case .stale: "이미 처리했거나 변경된 내역이에요. 다시 확인해 주세요."
        }
    }
}
