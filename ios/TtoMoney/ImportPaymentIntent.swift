import AppIntents
import Foundation

struct ImportPaymentIntent: AppIntent {
    static let title: LocalizedStringResource = "결제 가져오기"
    static let description = IntentDescription("받은 결제 문구를 기기에서 읽고 또머니에 등록해요.")
    static let openAppWhenRun = false

    @Parameter(title: "결제 문구") var text: String
    @Parameter(title: "출처", default: "단축어") var source: String
    @Parameter(title: "알림 식별자") var eventID: String?
    @Parameter(title: "알림 수신 시각") var receivedAt: Date?

    @MainActor
    func perform() async throws -> some IntentResult & ReturnsValue<String> {
        let container = try LedgerStore.container()
        try LedgerStore.seed(container.mainContext)
        let result = try LedgerStore.receive(text, source: source, eventID: eventID, receivedAt: receivedAt ?? .now, in: container.mainContext)
        return .result(value: result)
    }
}
