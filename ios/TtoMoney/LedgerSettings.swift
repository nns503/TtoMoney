import SwiftData
import SwiftUI

struct ImportInbox: View {
    @Environment(\.modelContext) private var context
    var candidates: [PaymentCandidate]
    var onReview: (PaymentCandidate) -> Void
    @State private var showExcluded = false
    @State private var selection: PaymentCandidate?
    @State private var failed = false
    private var pending: [PaymentCandidate] { candidates.filter { $0.state == .review } }
    private var excluded: [PaymentCandidate] { candidates.filter { $0.state == .excluded } }

    var body: some View {
        List {
            Section {
                Picker("확인함", selection: $showExcluded) {
                    Text("대기 \(pending.count)").tag(false)
                    Text("제외 \(excluded.count)").tag(true)
                }.pickerStyle(.segmented)
                let items = showExcluded ? excluded : pending
                if items.isEmpty {
                    Text(showExcluded ? "제외한 내역이 없어요." : "확인할 내역이 없어요.")
                        .font(.subheadline).foregroundStyle(.secondary)
                }
                ForEach(items) { candidate in
                    Button { selection = candidate } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(candidate.merchant ?? "결제 알림").font(.subheadline.weight(.medium))
                                Text(candidate.reason).font(.caption2).foregroundStyle(.secondary)
                            }
                            Spacer()
                            if let amount = candidate.amount { Text(money(amount)).monospacedDigit() }
                        }
                    }.buttonStyle(.plain)
                }
            } header: { Text("확인함").font(.headline).textCase(nil) }
        }.listStyle(.insetGrouped)
            .confirmationDialog(selection?.merchant ?? "결제 알림", isPresented: Binding(
                get: { selection != nil }, set: { if !$0 { selection = nil } }
            ), titleVisibility: .visible, presenting: selection) { candidate in
                if showExcluded {
                    Button("확인함으로 복원") { update(candidate, to: .review) }
                } else {
                    Button("내역 확인") { selection = nil; onReview(candidate) }
                    Button("제외", role: .destructive) { update(candidate, to: .excluded) }
                }
                Button("닫기", role: .cancel) {}
            } message: { candidate in
                Text([candidate.source, candidate.transactionDay.map { dayText($0, "yyyy-MM-dd") }, candidate.reason]
                    .compactMap { $0 }.joined(separator: " · "))
            }
            .alert("확인함을 변경하지 못했어요", isPresented: $failed) { Button("닫기", role: .cancel) {} }
    }

    private func update(_ candidate: PaymentCandidate, to state: ImportStatus) {
        selection = nil
        do { try LedgerStore.changeStatus(candidate, to: state, in: context) }
        catch { failed = true }
    }
}

struct LedgerSettings: View {
    @Environment(\.modelContext) private var context
    @Environment(\.openURL) private var openURL
    @Query private var preferences: [LedgerPreferences]
    @Query(sort: \EntryCategory.name) private var categories: [EntryCategory]
    @Query(sort: \MerchantRule.merchant) private var rules: [MerchantRule]
    @Binding var dark: Bool
    @State private var categoryName = ""
    @State private var editing: EntryCategory?
    @State private var keyword = ""
    @State private var sample = ""
    @State private var preview: String?
    @State private var failed: String?

    var body: some View {
        List {
            Text("또머니").font(.largeTitle.weight(.bold)).frame(maxWidth: .infinity).padding(.vertical, 8)
                .listRowBackground(Color.clear)
            Section("설정") {
                Picker("화면 모드", selection: $dark) {
                    Text("라이트").tag(false)
                    Text("다크").tag(true)
                }
                DisclosureGroup("분류 관리") {
                    ForEach(categories.filter { !$0.archived }) { category in
                        HStack {
                            Text(category.name)
                            Spacer()
                            Menu("편집") {
                                Button("이름 변경") { editing = category; categoryName = category.name }
                                Button("숨기기") { category.archived = true; category.updatedAt = .now; commit() }
                            }
                        }
                    }
                    TextField("분류 이름", text: $categoryName)
                    Button(editing == nil ? "분류 추가" : "이름 저장", action: saveCategory)
                        .disabled(categoryName.trimmingCharacters(in: .whitespaces).isEmpty)
                    if editing != nil { Button("취소") { editing = nil; categoryName = "" } }
                    Text("숨긴 분류의 기존 내역은 유지돼요. 같은 이름을 추가하면 다시 표시돼요.")
                        .font(.footnote).foregroundStyle(.secondary)
                }
            }
            if let settings = preferences.first {
                Section {
                    DisclosureGroup("자동 입력 설정") {
                        Toggle("결제 알림 자동 등록", isOn: Binding(get: { settings.automatic }, set: {
                            settings.automatic = $0
                            settings.updatedAt = .now
                            commit()
                        })).accessibilityIdentifier("automatic-import")
                        Text("단축어에서 결제 문구를 ‘결제 가져오기’ 동작으로 전달해요.")
                            .font(.footnote).foregroundStyle(.secondary)
                        Button("단축어 열기") { if let url = URL(string: "shortcuts://") { openURL(url) } }
                        Text("자동 입력 제외").font(.subheadline.weight(.medium))
                        ForEach(settings.excludedKeywords, id: \.self) { word in
                            HStack {
                                Text("키워드 : \(word)")
                                Spacer()
                                Button("삭제", role: .destructive) {
                                    settings.excludedKeywords.removeAll { $0 == word }
                                    settings.updatedAt = .now
                                    commit()
                                }.buttonStyle(.borderless)
                            }
                        }
                        HStack {
                            TextField("키워드", text: $keyword)
                            Button("추가") { addKeyword(to: settings) }.buttonStyle(.borderless)
                        }
                        Text("저장된 분류 규칙").font(.subheadline.weight(.medium))
                        ForEach(rules.filter { $0.category?.archived == false }) { rule in
                            HStack {
                                Text("\(rule.merchant) → \(rule.category?.name ?? "")")
                                Spacer()
                                Button("삭제", role: .destructive) { context.delete(rule); commit() }
                                    .buttonStyle(.borderless)
                            }
                        }
                        DisclosureGroup("알림 처리 미리보기") {
                            TextField("결제 문구", text: $sample, axis: .vertical)
                            Button("추출 확인") {
                                let result = PaymentParser.parse(sample)
                                preview = result.map { "\($0.merchant ?? "가맹점 없음") · \($0.amount.map(money) ?? "금액 없음") · \($0.day.map { dayText($0, "yyyy-MM-dd") } ?? "날짜 없음")" }
                                    ?? "결제 문구를 찾지 못했어요."
                            }.disabled(sample.isEmpty)
                            if let preview { Text(preview).font(.footnote) }
                        }
                    }
                } footer: {
                    Text("기록과 사진은 이 기기에 저장돼요.")
                }
            }
        }.listStyle(.insetGrouped)
            .alert("설정을 저장하지 못했어요", isPresented: Binding(get: { failed != nil }, set: { if !$0 { failed = nil } })) {
                Button("닫기", role: .cancel) {}
            } message: { Text(failed ?? "") }
    }

    private func saveCategory() {
        do {
            try LedgerStore.saveCategory(categoryName, editing: editing, in: context)
            categoryName = ""
            editing = nil
        } catch { failed = error.localizedDescription }
    }

    private func addKeyword(to settings: LedgerPreferences) {
        let clean = String(keyword.trimmingCharacters(in: .whitespacesAndNewlines).prefix(40))
        guard !clean.isEmpty else { return }
        settings.excludedKeywords = settings.excludedKeywords.filter { $0.caseInsensitiveCompare(clean) != .orderedSame } + [clean]
        settings.updatedAt = .now
        keyword = ""
        commit()
    }

    private func commit() {
        do { try LedgerStore.commit(context) }
        catch { failed = "다시 시도해 주세요." }
    }
}
