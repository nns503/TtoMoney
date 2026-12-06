import SwiftData
import SwiftUI

@main struct TtoMoneyApp: App {
    @State private var container: ModelContainer?
    @State private var loadFailed = false

    var body: some Scene {
        WindowGroup {
            if let container {
                LedgerHome().modelContainer(container)
                    .environment(\.calendar, koreanCalendar)
                    .environment(\.timeZone, koreanTimeZone)
            } else {
                Group {
                    if loadFailed {
                        ContentUnavailableView {
                            Label("가계부를 열지 못했어요", systemImage: "exclamationmark.circle")
                        } actions: {
                            Button("다시 시도", action: load)
                        }
                    } else {
                        ProgressView("기록 불러오는 중")
                    }
                }.task { if !loadFailed { load() } }
            }
        }
    }

    private func load() {
        do {
            let store = try LedgerStore.container()
            try LedgerStore.seed(store.mainContext)
            container = store
            loadFailed = false
        } catch {
            loadFailed = true
        }
    }
}

enum LedgerTab: String, CaseIterable {
    case ledger = "내역", inbox = "확인함", settings = "설정"

    var icon: String {
        switch self {
        case .ledger: "wallet.bifold"
        case .inbox: "tray"
        case .settings: "slider.horizontal.3"
        }
    }
}

struct EditRequest: Identifiable {
    let id = UUID()
    var entry: LedgerEntry?
    var candidate: PaymentCandidate?
}

struct LedgerHome: View {
    @Environment(\.modelContext) private var context
    @AppStorage("darkMode") private var dark = false
    @AppStorage("dismissedImportAt") private var dismissedAt: Double = 0
    @Query(sort: \LedgerEntry.createdAt, order: .reverse) private var entries: [LedgerEntry]
    @Query(sort: \PaymentCandidate.createdAt, order: .reverse) private var candidates: [PaymentCandidate]
    @State private var tab = LedgerTab.ledger
    @State private var period = LedgerPeriod.month
    @State private var anchor = Date.now
    @State private var showCalendar = false
    @State private var showDate = false
    @State private var jump: Date?
    @State private var selected: LedgerEntry?
    @State private var entryToEdit: LedgerEntry?
    @State private var editor: EditRequest?
    @State private var errorMessage: String?

    private var pending: [PaymentCandidate] { candidates.filter { $0.state == .review } }
    private var visible: [LedgerEntry] {
        let bounds = period.interval(containing: anchor)
        return entries.filter { $0.day >= bounds.start && $0.day < bounds.end }
    }

    var body: some View {
        VStack(spacing: 0) {
            Group {
                switch tab {
                case .ledger: ledger
                case .inbox: ImportInbox(candidates: candidates) { editor = EditRequest(candidate: $0) }
                case .settings: LedgerSettings(dark: $dark)
                }
            }.frame(maxHeight: .infinity)
            Divider()
            HStack {
                ForEach(LedgerTab.allCases, id: \.self) { item in
                    Button {
                        tab = item
                    } label: {
                        VStack(spacing: 4) {
                            Image(systemName: item.icon).font(.title3)
                                .overlay(alignment: .topTrailing) {
                                    if item == .inbox && !pending.isEmpty {
                                        Text(String(pending.count)).font(.caption2).padding(3)
                                            .background(.red, in: Circle()).foregroundStyle(.white).offset(x: 10, y: -4)
                                    }
                                }
                            Text(item.rawValue).font(.caption)
                        }
                        .frame(maxWidth: .infinity, minHeight: 51)
                        .foregroundStyle(tab == item ? Color.accentColor : Color.secondary)
                    }.buttonStyle(.plain)
                        .accessibilityAddTraits(tab == item ? .isSelected : [])
                        .accessibilityIdentifier("tab-\(item)")
                }
            }.padding(.horizontal, 16)
        }
        .background(Color(uiColor: .systemBackground))
        .preferredColorScheme(dark ? .dark : .light)
        .tint(Color(red: 0.35, green: 0.48, blue: 0.37))
        .sheet(item: $selected, onDismiss: {
            if let entryToEdit { editor = EditRequest(entry: entryToEdit) }
            entryToEdit = nil
        }) { entry in
            EntryDetail(entry: entry, onEdit: {
                entryToEdit = entry
                selected = nil
            }, onDelete: {
                do {
                    context.delete(entry)
                    try LedgerStore.commit(context)
                    selected = nil
                } catch { errorMessage = "삭제하지 못했어요. 다시 시도해 주세요." }
            })
        }
        .sheet(item: $editor) { request in
            EntryEditor(original: request.entry, initialCandidate: request.candidate)
        }
        .alert("처리하지 못했어요", isPresented: Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })) {
            Button("닫기", role: .cancel) {}
        } message: { Text(errorMessage ?? "") }

    }

    private var ledger: some View {
        ScrollViewReader { scroll in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 8) {
                    header.id("top")
                    if let latest = pending.map(\.updatedAt).max(), latest.timeIntervalSince1970 > dismissedAt {
                        HStack {
                            Button("확인할 내역 \(pending.count)건") { tab = .inbox }
                            Spacer()
                            Button("닫기") { dismissedAt = latest.timeIntervalSince1970 }
                        }.font(.footnote).padding(10)
                            .background(.quaternary, in: RoundedRectangle(cornerRadius: 8))
                    }
                    HStack {
                        Text("\(visible.count)건의 내역").foregroundStyle(.secondary)
                        Button("오늘로") { setAnchor(.now); scroll.scrollTo("top") }
                        Spacer()
                        Button("목록") { showCalendar = false }.fontWeight(showCalendar ? .regular : .bold)
                        Button("달력") { showCalendar = true }.fontWeight(showCalendar ? .bold : .regular)
                    }.font(.footnote)
                    if showCalendar {
                        LedgerCalendar(period: period, anchor: anchor, entries: entries) { date in
                            if period == .year {
                                setAnchor(date)
                                period = .month
                                scroll.scrollTo("top")
                            } else {
                                if period == .day { setAnchor(date) }
                                jump = date
                            }
                        }
                    }
                    let grouped = Dictionary(grouping: visible, by: \.day)
                    let dates = Set(grouped.keys).union(jump.map { [$0] } ?? []).sorted(by: >)
                    if dates.isEmpty {
                        Text("이 기간에는 기록이 없어요.").font(.subheadline).foregroundStyle(.secondary)
                            .frame(maxWidth: .infinity).padding(.vertical, 30)
                    }
                    ForEach(dates, id: \.self) { day in
                        Text(dayText(day, "M월 d일 EEEE")).font(.caption).foregroundStyle(.secondary).padding(.top, 8)
                            .id(day)
                        Divider()
                        if let rows = grouped[day] {
                            ForEach(rows) { entry in
                                Button { selected = entry } label: { EntryRow(entry: entry) }.buttonStyle(.plain)
                                Divider()
                            }
                        } else {
                            Text("이날은 기록이 없어요.").font(.footnote).foregroundStyle(.secondary).padding(.vertical, 8)
                        }
                    }
                }.padding(.horizontal, 16).padding(.bottom, 110)
            }
            .scrollIndicators(.hidden)
            .onChange(of: jump) { _, value in
                if let value { withAnimation { scroll.scrollTo(value, anchor: .top) } }
            }
            .onChange(of: period) { _, _ in scroll.scrollTo("top") }
            .overlay(alignment: .bottomTrailing) {
                VStack(alignment: .trailing, spacing: 10) {
                    if showCalendar && jump != nil {
                        Button("달력으로") { jump = nil; withAnimation { scroll.scrollTo("top") } }
                            .font(.caption).buttonStyle(.bordered).background(.regularMaterial, in: Capsule())
                    }
                    Button { editor = EditRequest() } label: {
                        Image(systemName: "plus").font(.title2.weight(.medium))
                            .frame(width: 54, height: 54)
                            .background(.tint, in: Circle()).foregroundStyle(.white)
                    }.accessibilityLabel("기록 추가").accessibilityIdentifier("add-entry")
                }.padding(16)
            }
        }
    }

    private var header: some View {
        VStack(spacing: 12) {
            HStack {
                Button { setAnchor(period.shift(anchor, by: -1)) } label: {
                    Image(systemName: "chevron.left").frame(width: 38, height: 38)
                }.accessibilityLabel("이전 기간")
                Spacer()
                Button(period.title(anchor)) { showDate = true }.font(.title3.weight(.medium))
                    .foregroundStyle(.primary).lineLimit(1)
                    .accessibilityIdentifier("period-title")
                    .popover(isPresented: $showDate) {
                        DatePicker("날짜 선택", selection: Binding(get: { anchor }, set: { setAnchor($0) }), displayedComponents: .date)
                            .datePickerStyle(.graphical).padding()
                    }
                Spacer()
                Button { setAnchor(period.shift(anchor, by: 1)) } label: {
                    Image(systemName: "chevron.right").frame(width: 38, height: 38)
                }.accessibilityLabel("다음 기간")
            }
            HStack(spacing: 6) {
                ForEach(LedgerPeriod.allCases) { option in
                    Button {
                        if let jump { anchor = jump }
                        jump = nil
                        period = option
                    } label: {
                        Text(option.rawValue).font(.footnote).frame(maxWidth: .infinity, minHeight: 36)
                            .background(period == option ? Color.accentColor.opacity(0.17) : Color.secondary.opacity(0.08),
                                        in: RoundedRectangle(cornerRadius: 9))
                    }.buttonStyle(.plain)
                        .accessibilityAddTraits(period == option ? .isSelected : [])
                }
            }
            HStack(spacing: 16) {
                total(.income, id: "income-total")
                total(.expense, id: "expense-total")
            }.padding(.vertical, 8)
        }
    }

    private func total(_ kind: EntryKind, id: String) -> some View {
        let sum = visible.filter { $0.kind == kind }.reduce(Int64(0)) { $0 + $1.amount }
        return VStack(alignment: .leading, spacing: 4) {
            Text(kind.rawValue).font(.caption).foregroundStyle(.secondary)
            Text(money(sum)).font(.title2.monospacedDigit()).lineLimit(1).minimumScaleFactor(0.5)
                .frame(maxWidth: .infinity, alignment: .trailing)
                .accessibilityIdentifier(id)
        }
    }

    private func setAnchor(_ date: Date) {
        anchor = koreanCalendar.startOfDay(for: date)
        jump = nil
    }
}

struct EntryRow: View {
    let entry: LedgerEntry

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack {
                Text(entry.categoryName).foregroundStyle(.tint).lineLimit(1)
                Spacer()
                tag(entry.automatic ? "자동" : "수동")
                if !entry.memo.isEmpty { tag("메모") }
                if !entry.photos.isEmpty { tag("사진") }
            }.font(.caption2)
            HStack {
                Text(entry.displayTitle).font(.headline).lineLimit(2)
                Spacer()
                Text((entry.kind == .income ? "+" : "−") + money(entry.amount))
                    .font(.title3.monospacedDigit()).lineLimit(1).minimumScaleFactor(0.55).layoutPriority(1)
            }
        }.padding(.vertical, 4).contentShape(Rectangle())
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("entry-\(entry.title)")
    }

    private func tag(_ label: String) -> some View {
        Text(label).padding(.horizontal, 4).padding(.vertical, 2).background(.quaternary, in: RoundedRectangle(cornerRadius: 3))
    }
}

struct LedgerCalendar: View {
    var period: LedgerPeriod
    var anchor: Date
    var entries: [LedgerEntry]
    var onSelect: (Date) -> Void

    private var columns: [GridItem] { Array(repeating: GridItem(.flexible(), spacing: 4), count: period == .year ? 4 : 7) }

    var body: some View {
        LazyVGrid(columns: columns, spacing: 4) {
            if period == .year {
                let start = period.interval(containing: anchor).start
                ForEach(0..<12) { offset in
                    let day = koreanCalendar.date(byAdding: .month, value: offset, to: start)!
                    cell(day, title: "\(offset + 1)월", kind: .month)
                }
            } else {
                ForEach(["월", "화", "수", "목", "금", "토", "일"], id: \.self) { day in
                    Text(day).font(.caption2).foregroundStyle(.secondary)
                }
                let span = period == .month ? LedgerPeriod.month.interval(containing: anchor) : LedgerPeriod.week.interval(containing: anchor)
                let blank = (koreanCalendar.component(.weekday, from: span.start) + 5) % 7
                let length = koreanCalendar.dateComponents([.day], from: span.start, to: span.end).day ?? 7
                ForEach(0..<(blank + length), id: \.self) { offset in
                    if offset < blank {
                        Color.clear
                    } else {
                        let date = koreanCalendar.date(byAdding: .day, value: offset - blank, to: span.start)!
                        cell(date, title: dayText(date, "d"), kind: .day)
                    }
                }
            }
        }
    }

    private func cell(_ day: Date, title: String, kind: LedgerPeriod) -> some View {
        let span = kind.interval(containing: day)
        let expenses = entries.filter { $0.kind == .expense && $0.day >= span.start && $0.day < span.end }
            .reduce(Int64(0)) { $0 + $1.amount }
        return Button { onSelect(day) } label: {
            VStack(spacing: 2) {
                Text(title).font(.caption)
                if expenses > 0 {
                    Text(expenses >= 10000 ? String(format: "−%.1f만", locale: koreanLocale, Double(expenses) / 10000) : "−" + money(expenses))
                        .font(.caption2).lineLimit(1).minimumScaleFactor(0.5)
                }
            }.frame(maxWidth: .infinity, minHeight: kind == .month ? 40 : 38)
                .background(koreanCalendar.isDate(day, inSameDayAs: anchor) || kind == .month ? Color.secondary.opacity(0.09) : .clear,
                            in: RoundedRectangle(cornerRadius: 7))
        }.buttonStyle(.plain)
    }
}
