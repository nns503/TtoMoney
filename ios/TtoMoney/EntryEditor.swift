import ImageIO
import PhotosUI
import SwiftData
import SwiftUI

struct EntryEditor: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var context
    @Query(sort: \EntryCategory.name) private var categories: [EntryCategory]
    let original: LedgerEntry?
    @State private var candidate: PaymentCandidate?
    @State private var draft: EntryDraft
    @State private var needsDate: Bool
    @State private var remember = false
    @State private var error: String?
    @State private var picks: [PhotosPickerItem] = []
    @State private var loading = false
    @State private var matches: [LedgerEntry] = []
    @State private var compare = false
    @State private var pastedPaymentText: String?
    @State private var merchantSuggestion: String?
    @State private var merchantSuggestionTask: Task<Void, Never>?
    @State private var merchantSuggestionMessage: String?

    init(original: LedgerEntry?, initialCandidate: PaymentCandidate?) {
        self.original = original
        var initial = original.map(EntryDraft.init) ?? EntryDraft()
        if let initialCandidate {
            initial.amount = initialCandidate.amount.map(String.init) ?? ""
            initial.title = initialCandidate.merchant ?? ""
            initial.day = initialCandidate.transactionDay ?? .now
        }
        _draft = State(initialValue: initial)
        _candidate = State(initialValue: initialCandidate)
        _needsDate = State(initialValue: initialCandidate != nil && initialCandidate?.transactionDay == nil)
    }

    var body: some View {
        NavigationStack {
            Form {
                entryFields
                attachments
                if let error { Text(error).foregroundStyle(.red).accessibilityIdentifier("entry-error") }
            }
            .navigationTitle(original == nil ? "기록하기" : "기록 수정").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("취소") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("저장") { save() }.disabled(loading) }
            }
            .onChange(of: picks) { _, items in loadPhotos(items) }
            .onDisappear { merchantSuggestionTask?.cancel() }
            .confirmationDialog("같은 결제인가요?", isPresented: $compare, titleVisibility: .visible) {
                ForEach(matches) { entry in
                    Button("\(entry.displayTitle) \(money(entry.amount))에 연결") { link(entry) }
                }
                Button("별도 거래 저장") { save(allowDuplicate: true) }
                Button("닫기", role: .cancel) {}
            } message: { Text("같은 날짜와 금액의 지출이 있어요.") }
            .onAppear { if let merchant = candidate?.merchant { draft.category = try? LedgerStore.category(for: merchant, in: context) } }
        }
    }

    private var dateSelection: Binding<Date> {
        Binding(get: { draft.day }, set: { draft.day = $0; needsDate = false })
    }

    private var categorySelection: Binding<UUID?> {
        Binding(get: { draft.category?.id }, set: { id in draft.category = categories.first { $0.id == id } })
    }

    @ViewBuilder private var entryFields: some View {
        if original == nil && candidate == nil {
            PasteButton(payloadType: String.self) { items in
                if let text = items.first { paste(text) }
            }.accessibilityIdentifier("payment-paste")
        }
        if let candidate { Text(candidate.reason).font(.footnote).foregroundStyle(.secondary) }
        if pastedPaymentText != nil && draft.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            if merchantSuggestionTask != nil {
                ProgressView("기기 AI로 가맹점을 찾는 중…")
            } else if let merchantSuggestion {
                Button("AI 제안 사용 · \(merchantSuggestion)") {
                    draft.title = merchantSuggestion
                    pastedPaymentText = nil
                }
            } else {
                Button("기기 AI로 가맹점 찾기", action: suggestMerchant)
            }
            if let merchantSuggestionMessage {
                Text(merchantSuggestionMessage).font(.footnote).foregroundStyle(.secondary)
            }
        }
        Picker("종류", selection: $draft.kind) {
            ForEach(EntryKind.allCases) { kind in Text(kind.rawValue).tag(kind) }
        }.pickerStyle(.segmented)
        TextField("금액", text: $draft.amount).keyboardType(.numberPad).accessibilityIdentifier("entry-amount")
        DatePicker("날짜", selection: dateSelection, displayedComponents: .date)
        if needsDate {
            Button("선택된 날짜로 기록") { needsDate = false }
            Text("결제일이 없어요. 날짜를 확인해 주세요.").font(.footnote).foregroundStyle(.secondary)
        }
        Picker("분류", selection: categorySelection) {
            Text("미분류").tag(nil as UUID?)
            ForEach(categories.filter { !$0.archived || $0.id == draft.category?.id }) { item in
                Text(item.name).tag(item.id as UUID?)
            }
        }
        if candidate?.merchant != nil && draft.category != nil && draft.kind == .expense {
            Toggle("같은 가맹점 분류 기억", isOn: $remember)
        }
        TextField("내용", text: $draft.title).accessibilityIdentifier("entry-title")
    }

    private var attachments: some View {
        Section("메모 · 나만 보기") {
            TextField("메모", text: $draft.memo, axis: .vertical).lineLimit(2...6)
                .accessibilityIdentifier("entry-memo")
            if !draft.photos.isEmpty {
                ScrollView(.horizontal) {
                    HStack {
                        ForEach(draft.photos) { photo in
                            PhotoPreview(data: photo.data, size: 200).frame(width: 68, height: 68)
                                .overlay(alignment: .topTrailing) {
                                    Button {
                                        draft.photos.removeAll { $0.id == photo.id }
                                    } label: {
                                        Image(systemName: "xmark.circle.fill").padding(4)
                                    }.buttonStyle(.borderless).accessibilityLabel("첨부 사진 삭제")
                                }
                        }
                    }
                }
            }
            if loading {
                ProgressView("사진 불러오는 중")
            } else if draft.photos.count < 5 {
                PhotosPicker(selection: $picks, maxSelectionCount: 5 - draft.photos.count, matching: .images) {
                    Label("사진 선택", systemImage: "photo")
                }.accessibilityIdentifier("photo-picker")
            }
        }
    }

    private func loadPhotos(_ items: [PhotosPickerItem]) {
        guard !items.isEmpty else { return }
        loading = true
        Task {
            defer { picks = []; loading = false }
            do {
                var loaded = [DraftPhoto]()
                for item in items {
                    guard let data = try await item.loadTransferable(type: Data.self),
                          data.count <= 10 * 1024 * 1024,
                          let source = CGImageSourceCreateWithData(data as CFData, nil),
                          CGImageSourceGetCount(source) > 0 else { throw LedgerError.invalidImage }
                    loaded.append(DraftPhoto(data: data))
                }
                draft.photos.append(contentsOf: loaded)
                error = nil
            } catch {
                self.error = "사진을 열 수 없어요. 한 장당 10MB 이하의 사진을 선택해 주세요."
            }
        }
    }

    private func paste(_ text: String) {
        guard let payment = PaymentParser.parse(text) else {
            error = "결제 문구를 찾지 못했어요."
            return
        }
        candidate = PaymentCandidate(payment: payment, source: "붙여넣기")
        if payment.approved, payment.amount != nil, payment.merchant == nil, draft.title.isEmpty {
            pastedPaymentText = text
        }
        draft.amount = payment.amount.map(String.init) ?? ""
        if let day = payment.day { draft.day = day }
        needsDate = payment.day == nil
        if let merchant = payment.merchant {
            draft.title = merchant
            draft.category = try? LedgerStore.category(for: merchant, in: context)
        }
        error = nil
    }

    private func suggestMerchant() {
        guard let text = pastedPaymentText, merchantSuggestionTask == nil else { return }
        merchantSuggestionMessage = nil
        merchantSuggestionTask = Task {
            defer { merchantSuggestionTask = nil }
            do {
                let suggestion = try await PaymentParser.suggestMerchant(from: text)
                try Task.checkCancellation()
                merchantSuggestion = suggestion
                if suggestion == nil {
                    merchantSuggestionMessage = "가맹점을 찾지 못했어요. 내용을 직접 입력할 수 있어요."
                }
            } catch {
                if !Task.isCancelled {
                    merchantSuggestionMessage = "지금은 기기 AI를 사용할 수 없어요. 내용을 직접 입력할 수 있어요."
                }
            }
        }
    }

    private func save(allowDuplicate: Bool = false) {
        guard !needsDate else { error = "거래 날짜를 확인해 주세요."; return }
        guard draft.validAmount != nil else { error = LedgerError.invalidAmount.localizedDescription; return }
        do {
            if candidate != nil && !allowDuplicate {
                matches = try LedgerStore.matchingExpenses(draft, in: context)
                if !matches.isEmpty { compare = true; return }
            }
            try LedgerStore.save(draft, existing: original, candidate: candidate, remember: remember, in: context)
            dismiss()
        } catch {
            context.rollback()
            self.error = "저장하지 못했어요. 입력을 확인하고 다시 시도해 주세요."
        }
    }

    private func link(_ entry: LedgerEntry) {
        guard let candidate else { return }
        do {
            try LedgerStore.link(candidate, to: entry, using: draft, in: context)
            dismiss()
        } catch { self.error = "연결할 거래를 다시 확인해 주세요." }
    }
}

struct EntryDetail: View {
    @Environment(\.dismiss) private var dismiss
    let entry: LedgerEntry
    let onEdit: () -> Void
    let onDelete: () -> Void
    @State private var photo: LedgerPhoto?
    @State private var confirmDelete = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    Text(entry.displayTitle).font(.title2.weight(.semibold))
                    Text((entry.kind == .income ? "+" : "−") + money(entry.amount)).font(.largeTitle)
                    Text("\(dayText(entry.day, "yyyy-MM-dd")) · \(entry.categoryName)").foregroundStyle(.secondary)
                    Text(entry.automatic ? "자동 입력" : "직접 입력").font(.footnote).foregroundStyle(.secondary)
                    Divider()
                    Text("메모 · 나만 보기").font(.footnote)
                    Text(entry.memo.isEmpty ? "메모가 없어요." : entry.memo)
                    ScrollView(.horizontal) {
                        HStack {
                            ForEach(entry.photos.sorted { $0.position < $1.position }) { item in
                                Button { photo = item } label: {
                                    PhotoPreview(data: item.data, size: 240).frame(width: 92, height: 92)
                                }.buttonStyle(.plain).accessibilityLabel("첨부 사진 열기")
                            }
                        }
                    }
                    Button("삭제", role: .destructive) { confirmDelete = true }.accessibilityIdentifier("delete-entry")
                }.padding(20).frame(maxWidth: .infinity, alignment: .leading)
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("닫기") { dismiss() } }
                ToolbarItem(placement: .primaryAction) { Button("수정", action: onEdit) }
            }
            .alert("이 내역을 삭제할까요?", isPresented: $confirmDelete) {
                Button("취소", role: .cancel) {}
                Button("삭제", role: .destructive, action: onDelete)
            }
            .sheet(item: $photo) { photo in
                NavigationStack {
                    PhotoPreview(data: photo.data, size: 1800, fill: false).padding(14)
                        .toolbar {
                            ToolbarItem(placement: .confirmationAction) { Button("닫기") { self.photo = nil } }
                        }
                }
            }
        }
    }
}

struct PhotoPreview: View {
    let data: Data
    let size: Int
    var fill = true
    @State private var image: UIImage?

    var body: some View {
        GeometryReader { geometry in
            ZStack {
                RoundedRectangle(cornerRadius: 6).fill(.quaternary)
                if let image {
                    Image(uiImage: image)
                        .resizable().aspectRatio(contentMode: fill ? .fill : .fit)
                        .frame(width: geometry.size.width, height: geometry.size.height)
                        .clipped().accessibilityLabel("첨부 사진")
                }
            }
        }.task(id: data) {
            let bytes = data
            let target = size
            let bitmap = await Task.detached(priority: .userInitiated) {
                guard let source = CGImageSourceCreateWithData(bytes as CFData, nil) else { return nil as CGImage? }
                let options = [
                    kCGImageSourceCreateThumbnailFromImageAlways: true,
                    kCGImageSourceCreateThumbnailWithTransform: true,
                    kCGImageSourceThumbnailMaxPixelSize: target,
                ] as CFDictionary
                return CGImageSourceCreateThumbnailAtIndex(source, 0, options)
            }.value
            if !Task.isCancelled { image = bitmap.map { UIImage(cgImage: $0) } }
        }
    }
}
