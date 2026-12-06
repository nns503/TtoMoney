import XCTest

final class LedgerUITests: XCTestCase {
    func testRecordValidationPersistenceCalendarEditingAndDeletion() {
        let app = XCUIApplication()
        app.launchEnvironment["TTOMONEY_UI_TEST_STORE"] = UUID().uuidString
        app.launch()
        XCTAssertTrue(app.buttons["add-entry"].waitForExistence(timeout: 12))
        app.buttons["add-entry"].tap()
        let amount = app.textFields["entry-amount"]
        XCTAssertTrue(amount.waitForExistence(timeout: 5))
        amount.tap()
        amount.typeText("0")
        app.buttons["저장"].tap()
        XCTAssertTrue(app.staticTexts["entry-error"].waitForExistence(timeout: 5))

        amount.tap()
        amount.typeText(XCUIKeyboardKey.delete.rawValue + "18600")
        let title = app.textFields["entry-title"]
        title.tap()
        title.typeText("iOS groceries")
        app.buttons["저장"].tap()
        let entry = app.descendants(matching: .any)["entry-iOS groceries"].firstMatch
        XCTAssertTrue(entry.waitForExistence(timeout: 6))
        XCTAssertEqual(app.staticTexts["expense-total"].label, "18,600")
        app.terminate()
        app.launch()
        XCTAssertTrue(entry.waitForExistence(timeout: 10))
        app.buttons["달력"].tap()
        app.buttons["주간"].tap()
        XCTAssertTrue(app.staticTexts["월"].exists)
        app.buttons["월간"].tap()
        app.buttons["목록"].tap()
        entry.tap()
        XCTAssertTrue(app.staticTexts["iOS groceries"].waitForExistence(timeout: 6))
        app.buttons["수정"].tap()
        let editing = app.textFields["entry-title"]
        XCTAssertTrue(editing.waitForExistence(timeout: 6))
        XCTAssertEqual(editing.value as? String, "iOS groceries")
        editing.tap()
        editing.typeText(" updated")
        app.buttons["저장"].tap()
        let updated = app.descendants(matching: .any)["entry-iOS groceries updated"].firstMatch
        XCTAssertTrue(updated.waitForExistence(timeout: 6))
        XCTAssertEqual(app.staticTexts["expense-total"].label, "18,600")
        let evidence = XCTAttachment(screenshot: app.screenshot())
        evidence.name = "iOS monthly ledger"
        evidence.lifetime = .keepAlways
        add(evidence)
        updated.tap()
        app.buttons["delete-entry"].tap()
        let delete = app.alerts.buttons["삭제"]
        XCTAssertTrue(delete.waitForExistence(timeout: 5))
        delete.tap()
        XCTAssertTrue(app.staticTexts["0건의 내역"].waitForExistence(timeout: 6))
    }

    func testAttachmentWithASimulatorLibraryPhoto() throws {
        let app = XCUIApplication()
        app.launchEnvironment["TTOMONEY_UI_TEST_STORE"] = UUID().uuidString
        app.launch()
        XCTAssertTrue(app.buttons["add-entry"].waitForExistence(timeout: 12))
        app.buttons["add-entry"].tap()
        let amount = app.textFields["entry-amount"]
        amount.tap()
        amount.typeText("8600")
        let title = app.textFields["entry-title"]
        title.tap()
        title.typeText("Photo test")
        app.swipeUp()
        let photoPicker = app.buttons["photo-picker"]
        XCTAssertTrue(photoPicker.waitForExistence(timeout: 5))
        photoPicker.tap()

        let indexedImage = app.images.matching(identifier: "PXGGridLayout-Info").firstMatch
        let labeledImage = app.images.matching(NSPredicate(
            format: "label BEGINSWITH[c] %@ OR label BEGINSWITH[c] %@", "Photo,", "사진,"
        )).firstMatch
        let photo: XCUIElement
        if indexedImage.waitForExistence(timeout: 8) {
            photo = indexedImage
        } else if labeledImage.waitForExistence(timeout: 4) {
            photo = labeledImage
        } else {
            throw XCTSkip("No selectable image in the simulator's Photos library.")
        }
        // Picker thumbnails are exposed as images without a hit point in the remote view.
        let frame = photo.frame
        app.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: frame.midX - app.frame.minX, dy: frame.midY - app.frame.minY)).tap()
        let addPhoto = app.buttons.matching(NSPredicate(format: "identifier == %@ OR label == %@ OR label == %@",
                                                       "Add", "완료", "Done")).firstMatch
        XCTAssertTrue(addPhoto.waitForExistence(timeout: 5))
        addPhoto.tap()
        XCTAssertTrue(app.images["첨부 사진"].waitForExistence(timeout: 8))
        app.buttons["저장"].tap()

        app.terminate()
        app.launch()
        let entry = app.descendants(matching: .any)["entry-Photo test"].firstMatch
        XCTAssertTrue(entry.waitForExistence(timeout: 10))
        entry.tap()
        let stored = app.buttons["첨부 사진 열기"]
        XCTAssertTrue(stored.waitForExistence(timeout: 5))
        stored.tap()
        XCTAssertTrue(app.images["첨부 사진"].waitForExistence(timeout: 5))
        let evidence = XCTAttachment(screenshot: app.screenshot())
        evidence.name = "iOS receipt after relaunch"
        evidence.lifetime = .keepAlways
        add(evidence)
    }
}
