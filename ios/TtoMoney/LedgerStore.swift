import Foundation
import SwiftData

@MainActor enum LedgerStore {
    private static var localContainer: ModelContainer?
    static func container(inMemory: Bool = false) throws -> ModelContainer {
        let schema = Schema([LedgerEntry.self, LedgerPhoto.self, EntryCategory.self, PaymentCandidate.self,
                             MerchantRule.self, LedgerPreferences.self])
        if inMemory {
            return try ModelContainer(for: schema, configurations: ModelConfiguration(schema: schema, isStoredInMemoryOnly: true, cloudKitDatabase: .none))
        }
        if let localContainer { return localContainer }
        let base = try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                               appropriateFor: nil, create: true)
        var folder = base.appending(path: "TtoMoney", directoryHint: .isDirectory)
        #if DEBUG
        if let value = ProcessInfo.processInfo.environment["TTOMONEY_UI_TEST_STORE"], let testID = UUID(uuidString: value) {
            folder = FileManager.default.temporaryDirectory.appending(path: "TtoMoneyUITest-\(testID)")
        }
        #endif
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try folder.setResourceValues(values)
        let file = folder.appending(path: "Ledger.sqlite", directoryHint: .notDirectory)
        let container = try ModelContainer(for: schema, configurations: ModelConfiguration(schema: schema, url: file, cloudKitDatabase: .none))
        localContainer = container
        return container
    }

    static func seed(_ context: ModelContext) throws {
        guard try context.fetchCount(FetchDescriptor<LedgerPreferences>()) == 0 else { return }
        context.insert(LedgerPreferences())
        for name in ["식비", "카페", "교통", "생활", "쇼핑", "문화", "급여", "기타"] {
            context.insert(EntryCategory(name))
        }
        try commit(context)
    }

    static func commit(_ context: ModelContext) throws {
        do { try context.save() }
        catch {
            context.rollback()
            throw error
        }
    }

    static func save(_ draft: EntryDraft, existing: LedgerEntry?, candidate: PaymentCandidate?,
                     remember: Bool, in context: ModelContext) throws {
        guard let amount = draft.validAmount else { throw LedgerError.invalidAmount }
        guard draft.photos.count <= 5, draft.photos.allSatisfy({ $0.data.count <= 10 * 1024 * 1024 })
        else { throw LedgerError.invalidImage }
        let candidate = try reviewable(candidate, in: context)
        let entry = existing ?? LedgerEntry(draft)
        if existing == nil { context.insert(entry) }
        entry.kindValue = draft.kind.rawValue
        entry.amount = amount
        entry.day = koreanCalendar.startOfDay(for: draft.day)
        entry.category = draft.category
        entry.title = draft.title.trimmingCharacters(in: .whitespacesAndNewlines)
        entry.memo = draft.memo
        entry.updatedAt = .now

        let removed = entry.photos.filter { old in !draft.photos.contains(where: { $0.id == old.id }) }
        for photo in removed { context.delete(photo) }
        entry.photos = draft.photos.enumerated().map { index, item in
            if let photo = entry.photos.first(where: { $0.id == item.id }) {
                photo.position = index
                return photo
            }
            let photo = LedgerPhoto(data: item.data, position: index)
            photo.id = item.id
            context.insert(photo)
            return photo
        }

        if let candidate {
            if candidate.modelContext == nil { context.insert(candidate) }
            candidate.state = .recorded
            candidate.entryID = entry.id
            if candidate.amount != amount || candidate.transactionDay != entry.day || entry.kind != .expense {
                candidate.approvalHash = nil
            }
            if remember, entry.kind == .expense, let category = draft.category, !category.archived,
               let merchant = candidate.merchant {
                try rememberCategory(category, merchant: merchant, in: context)
            }
        }
        try commit(context)
    }

    static func matchingExpenses(_ draft: EntryDraft, in context: ModelContext) throws -> [LedgerEntry] {
        guard draft.kind == .expense, let amount = draft.validAmount else { return [] }
        return try matchingExpenses(amount, on: koreanCalendar.startOfDay(for: draft.day), in: context)
    }

    private static func matchingExpenses(_ amount: Int64, on day: Date, in context: ModelContext) throws -> [LedgerEntry] {
        let kind = EntryKind.expense.rawValue
        return try context.fetch(FetchDescriptor<LedgerEntry>(predicate: #Predicate {
            $0.amount == amount && $0.day == day && $0.kindValue == kind
        }))
    }

    static func link(_ candidate: PaymentCandidate, to entry: LedgerEntry,
                     using draft: EntryDraft, in context: ModelContext) throws {
        guard let current = try reviewable(candidate, in: context),
              try matchingExpenses(draft, in: context).contains(where: { $0.id == entry.id }) else { throw LedgerError.stale }
        if current.modelContext == nil { context.insert(current) }
        current.entryID = entry.id
        current.state = .linked
        if current.amount != entry.amount || current.transactionDay != entry.day { current.approvalHash = nil }
        try commit(context)
    }

    static func changeStatus(_ candidate: PaymentCandidate, to state: ImportStatus, in context: ModelContext) throws {
        guard let current = try storedCandidate(candidate.id, in: context), current.state == candidate.state,
              (current.state == .review && state == .excluded) || (current.state == .excluded && state == .review)
        else { throw LedgerError.stale }
        current.state = state
        current.reason = state == .excluded ? "사용자가 제외했어요." : "복원한 결제를 확인해 주세요."
        try commit(context)
    }

    static func receive(_ text: String, source: String, eventID: String?, receivedAt: Date, in context: ModelContext) throws -> String {
        guard let settings = try context.fetch(FetchDescriptor<LedgerPreferences>()).first, settings.automatic else {
            return "또머니 설정에서 자동 등록을 켜 주세요."
        }
        guard let payment = PaymentParser.parse(text, receivedAt: receivedAt) else { return "결제 문구를 찾지 못했어요." }
        let source = String(source.trimmingCharacters(in: .whitespacesAndNewlines).prefix(60))
        let delivery = eventID?.trimmingCharacters(in: .whitespacesAndNewlines)
        let key = delivery.flatMap { $0.isEmpty ? nil : PaymentParser.hash([source, $0]) }
        if let key, try context.fetchCount(FetchDescriptor<PaymentCandidate>(predicate: #Predicate { $0.deliveryHash == key })) > 0 {
            return "이미 처리한 알림이에요."
        }

        let candidate = PaymentCandidate(payment: payment, source: source, deliveryHash: key, now: receivedAt)
        let excluded = settings.excludedKeywords.contains { text.localizedCaseInsensitiveContains($0) }
        if excluded {
            candidate.state = .excluded
            candidate.reason = "제외 키워드에 해당해요."
        } else if payment.approved, let amount = payment.amount, let day = payment.day, let merchant = payment.merchant {
            let matches = try matchingExpenses(amount, on: day, in: context)
            if let hash = payment.approvalHash {
                let previous = try context.fetch(FetchDescriptor<PaymentCandidate>(predicate: #Predicate { $0.approvalHash == hash }))
                if let match = matches.first(where: { entry in previous.contains { $0.entryID == entry.id } }) {
                    candidate.state = .linked
                    candidate.entryID = match.id
                }
            }
            if candidate.state == .review && !matches.isEmpty {
                candidate.reason = "같은 날짜와 금액의 거래가 있어요."
            } else if candidate.state == .review && source.localizedCaseInsensitiveContains("카카오톡") {
                candidate.reason = "카카오톡 결제 알림을 확인해 주세요."
            } else if candidate.state == .review {
                var draft = EntryDraft()
                draft.amount = String(amount)
                draft.day = day
                draft.title = merchant
                draft.category = try category(for: merchant, in: context)
                let entry = LedgerEntry(draft, automatic: true)
                context.insert(entry)
                candidate.state = .recorded
                candidate.entryID = entry.id
            }
        } else {
            candidate.reason = payment.approved ? "날짜·금액·가맹점을 확인해 주세요." : "승인·취소·환불 여부를 확인해 주세요."
        }
        context.insert(candidate)
        try commit(context)
        switch candidate.state {
        case .recorded: return "또머니에 등록했어요."
        case .linked: return "기존 거래에 연결했어요."
        case .review: return "또머니 확인함에 보냈어요."
        case .excluded: return "제외함에 보냈어요."
        }
    }

    static func category(for merchant: String, in context: ModelContext) throws -> EntryCategory? {
        let key = merchantKey(merchant)
        let category = try context.fetch(FetchDescriptor<MerchantRule>(predicate: #Predicate { $0.key == key })).first?.category
        return category?.archived == false ? category : nil
    }

    private static func rememberCategory(_ category: EntryCategory, merchant: String, in context: ModelContext) throws {
        let key = merchantKey(merchant)
        if let rule = try context.fetch(FetchDescriptor<MerchantRule>(predicate: #Predicate { $0.key == key })).first {
            rule.category = category
            rule.updatedAt = .now
        } else {
            context.insert(MerchantRule(merchant: merchant, category: category))
        }
    }

    private static func storedCandidate(_ id: UUID, in context: ModelContext) throws -> PaymentCandidate? {
        try context.fetch(FetchDescriptor<PaymentCandidate>(predicate: #Predicate { $0.id == id })).first
    }

    private static func reviewable(_ candidate: PaymentCandidate?, in context: ModelContext) throws -> PaymentCandidate? {
        guard let candidate else { return nil }
        if let existing = try storedCandidate(candidate.id, in: context), existing.state == .review { return existing }
        if candidate.modelContext == nil, candidate.source == "붙여넣기" { return candidate }
        throw LedgerError.stale
    }

    static func saveCategory(_ name: String, editing: EntryCategory?, in context: ModelContext) throws {
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !name.isEmpty, name.count <= 24, name != "미분류" else { throw LedgerError.duplicateCategory }
        if let other = try context.fetch(FetchDescriptor<EntryCategory>(predicate: #Predicate { $0.name == name })).first,
           other.id != editing?.id {
            guard other.archived && editing == nil else { throw LedgerError.duplicateCategory }
            other.archived = false
            other.updatedAt = .now
        } else if let editing {
            editing.name = name
            editing.updatedAt = .now
        } else {
            context.insert(EntryCategory(name))
        }
        try commit(context)
    }
}
