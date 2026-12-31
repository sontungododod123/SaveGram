import XCTest

/// Opens every screen with made-up data and keeps a picture of each.
final class ScreenTests: XCTestCase {
    private let app = XCUIApplication()

    override func setUp() {
        continueAfterFailure = true
        app.launchArguments = ["-demo"]
        app.launch()
    }

    private func shoot(_ name: String) {
        Thread.sleep(forTimeInterval: 0.8)
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        (picture.name, picture.lifetime) = (name, .keepAlways)
        add(picture)
    }
    /// The bar makes itself small while somebody scrolls down.
    private func tab(_ name: String) {
        let button = app.tabBars.buttons[name].firstMatch
        if !button.waitForExistence(timeout: 2) || !button.isHittable {
            app.swipeDown()
            // What is left of the bar opens it again.
            if !button.waitForExistence(timeout: 2) { app.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 1)).withOffset(CGVector(dx: 49, dy: app.frame.height < 700 ? -52 : -48)).tap() }
            XCTAssert(button.waitForExistence(timeout: 5))
        }
        button.tap()
        // The first tap on a phone that was just made gets lost at times.
        if !button.isSelected { Thread.sleep(forTimeInterval: 2); if !button.isSelected { button.tap() } }
    }
    private func drag(_ from: (Double, Double), _ to: (Double, Double)) {
        app.coordinate(withNormalizedOffset: CGVector(dx: from.0, dy: from.1)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: to.0, dy: to.1)))
        Thread.sleep(forTimeInterval: 0.9)
    }

    @MainActor func testSwipes() {
        // A row that was searched for goes away with one long swipe.
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH '@vietnam.travel'")).firstMatch
        XCTAssert(row.waitForExistence(timeout: 20))
        for _ in 0..<3 where !row.isHittable { app.swipeUp() }
        app.swipeUp()
        shoot("d-home-bottom")
        row.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)).press(forDuration: 0.05, thenDragTo: row.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.5)))
        XCTAssert(row.waitForNonExistence(timeout: 5))
        XCTAssertFalse(app.buttons["TikTok"].exists) // it was not taken for a tap
        app.swipeDown(); app.swipeDown()

        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'nasa, Instagram'")).firstMatch.tap()
        XCTAssert(app.staticTexts["NASA Space Center"].waitForExistence(timeout: 10))
        // Only what can be seen is there, or a long page would be asked for as a whole.
        XCTAssertLessThan(app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Ảnh' OR label BEGINSWITH 'Video'")).count, 23)
        drag((0.8, 0.8), (0.2, 0.8))
        XCTAssert(app.buttons["Reels"].isSelected)
        XCTAssertFalse(app.buttons["Đóng"].exists) // no picture was opened
        shoot("d-profile-reels")
        drag((0.3, 0.8), (0.9, 0.8))
        XCTAssert(app.buttons["Bài viết"].isSelected)
        app.swipeUp()
        shoot("d-profile-scrolled")
        drag((0.8, 0.5), (0.2, 0.5))
        XCTAssert(app.buttons["Reels"].isSelected)
        shoot("d-profile-turned")
        drag((0.3, 0.5), (0.9, 0.5))
        // While choosing, a stroke to the right takes posts and does not go back.
        app.buttons["more"].firstMatch.tap()
        app.buttons["Chọn từng bài"].tap()
        drag((0.15, 0.5), (0.85, 0.5))
        XCTAssert(starting("Tải 3 bài").exists)
        app.buttons["Xong"].firstMatch.tap()
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssert(app.staticTexts["SaveGram"].waitForExistence(timeout: 5))

        // Pulled up, a picture is downloaded. What the tests have to offer cannot be, so it ends with those that failed.
        XCTAssert(app.staticTexts["1 file bị lỗi"].exists)
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'nasa, Instagram'")).firstMatch.tap()
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Bình minh'")).element(boundBy: 2).tap() // the first two are in the queue already
        XCTAssert(app.buttons["Đóng"].waitForExistence(timeout: 10))
        Thread.sleep(forTimeInterval: 1)
        drag((0.5, 0.6), (0.5, 0.25))
        XCTAssert(app.buttons["Đóng"].exists)
        shoot("d-viewer-pulled")
        // And pulled down it closes.
        drag((0.5, 0.3), (0.5, 0.85))
        XCTAssert(app.buttons["Đóng"].waitForNonExistence(timeout: 5))
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssert(app.staticTexts["2 file bị lỗi"].waitForExistence(timeout: 20))
        starting("3 file đang chờ").tap()
        XCTAssert(app.navigationBars["Hàng đợi"].waitForExistence(timeout: 5))
        shoot("d-queue")
    }

    /// The bar tells on the other screens what is being downloaded.
    @MainActor func testGoing() {
        app.terminate()
        app.launchArguments = ["-demo", "-going"]
        app.launch()
        XCTAssert(starting("3 file đang chờ").waitForExistence(timeout: 20))
        tab("Cài đặt")
        XCTAssert(app.navigationBars["Cài đặt"].waitForExistence(timeout: 5))
        shoot("e-going")
        for _ in 0..<4 { app.swipeUp() }
        shoot("e-settings-bottom")
        app.buttons["Thao tác vuốt và chạm"].tap()
        XCTAssert(app.navigationBars["Thao tác"].waitForExistence(timeout: 5))
        shoot("e-help")
    }

    @MainActor func testLargeText() {
        app.terminate()
        app.launchArguments = ["-demo", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"]
        app.launch()
        XCTAssert(app.staticTexts["SaveGram"].waitForExistence(timeout: 20))
        shoot("f-home-large")
        starting("3 file đang chờ").tap()
        XCTAssert(app.navigationBars["Hàng đợi"].waitForExistence(timeout: 5))
        shoot("f-queue-large")
        app.navigationBars.buttons.firstMatch.tap()
        tab("Instagram")
        shoot("f-instagram-large")
        tab("Cài đặt")
        shoot("f-settings-large")
    }

    /// Comes first by its name. The other tests need the access it is given here.
    @MainActor func testAccessAndLibrary() {
        app.terminate()
        app.launchArguments = ["-demo", "-photos"]
        app.launch()
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Allow Full Access"]
        // A phone that was just made may take minutes to get its Photos ready, and asks only then.
        XCTAssert(allow.waitForExistence(timeout: 240))
        allow.tap()
        tab("Thư viện")
        XCTAssert(starting("18 file", in: app.staticTexts).waitForExistence(timeout: 120))
        Thread.sleep(forTimeInterval: 3)
        shoot("8b-library-pages")

        app.buttons.matching(NSPredicate(format: "label CONTAINS '@nasa'")).firstMatch.tap()
        let picture = app.buttons["Ảnh của nasa"].firstMatch
        XCTAssert(picture.waitForExistence(timeout: 10))
        shoot("8c-library-page")
        picture.tap()
        XCTAssert(app.buttons["Công cụ"].waitForExistence(timeout: 10))
        shoot("8d-library-viewer")
        tapPicture(hides: app.buttons["Công cụ"])
        app.buttons["Thông tin"].tap()
        XCTAssert(app.navigationBars["Thông tin"].waitForExistence(timeout: 5))
        shoot("8e-library-info")
        app.swipeDown(velocity: .fast)
        Thread.sleep(forTimeInterval: 1)
        drag((0.5, 0.3), (0.5, 0.85))
        XCTAssert(app.buttons["Công cụ"].waitForNonExistence(timeout: 5))
        XCTAssert(picture.waitForExistence(timeout: 5))

        app.buttons["Video của nasa"].firstMatch.tap()
        XCTAssert(app.buttons["Dừng"].waitForExistence(timeout: 15))
        shoot("8f-library-video")
        tapPicture(hides: app.buttons["Công cụ"])
        app.buttons["Công cụ"].tap()
        app.buttons["Cắt video"].tap()
        let end = app.otherElements["Kết thúc"].exists ? app.otherElements["Kết thúc"] : app.descendants(matching: .any)["Kết thúc"]
        XCTAssert(end.waitForExistence(timeout: 10))
        Thread.sleep(forTimeInterval: 2)
        end.press(forDuration: 0.1, thenDragTo: app.staticTexts["Cắt video"].firstMatch.exists ? app.descendants(matching: .any)["Bắt đầu"] : end)
        shoot("8g-cut")
        starting("Lưu đoạn").tap()
        XCTAssert(app.buttons["Công cụ"].waitForExistence(timeout: 30))
        close()
        app.navigationBars.buttons.firstMatch.tap()

        XCTAssert(starting("19 file", in: app.staticTexts).waitForExistence(timeout: 20)) // the part that was cut out
        app.buttons["Theo trang"].tap()
        app.buttons["Theo tháng"].tap()
        XCTAssert(picture.waitForExistence(timeout: 10))
        shoot("8h-library-months")
        app.buttons["Chọn"].tap()
        // One stroke takes the whole row.
        let row = app.buttons.matching(NSPredicate(format: "label CONTAINS ' của '"))
        row.element(boundBy: 0).press(forDuration: 0.05, thenDragTo: row.element(boundBy: 2))
        XCTAssert(starting("Chia sẻ 3 file").waitForExistence(timeout: 5))
        shoot("8i-library-stroke")
        app.buttons["Xong"].tap()

        app.buttons["Lướt"].tap()
        XCTAssert(app.buttons["Đăng lại"].waitForExistence(timeout: 10))
        shoot("8j-feed")
        close()

        app.buttons["Dọn nhanh"].tap()
        let twins = app.buttons.matching(NSPredicate(format: "label CONTAINS 'File trùng nhau' AND label CONTAINS '1 file'")).firstMatch
        XCTAssert(twins.waitForExistence(timeout: 30))
        shoot("8k-clean")
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'File nặng nhất'")).firstMatch.tap()
        XCTAssert(app.staticTexts["Còn 19 file"].waitForExistence(timeout: 5))
        app.buttons["Xoá"].tap()
        XCTAssert(app.staticTexts["Còn 18 file"].waitForExistence(timeout: 5))
        shoot("8l-clean-cards")
        app.buttons["Giữ"].tap()
        XCTAssert(app.staticTexts["Còn 17 file"].waitForExistence(timeout: 5))
        app.buttons["Xong"].tap()
        XCTAssert(app.staticTexts["Xoá 1 file này?"].waitForExistence(timeout: 5))
        shoot("8m-clean-review")
        app.navigationBars.buttons.firstMatch.tap()

        starting("Nhìn lại").tap()
        XCTAssert(app.buttons["Đóng"].waitForExistence(timeout: 10))
        let right = app.coordinate(withNormalizedOffset: CGVector(dx: 0.85, dy: 0.5))
        for name in ["8n-recap-cover", "8o-recap-amount", "8p-recap-page", "8q-recap-time", "8r-recap-tags"] { Thread.sleep(forTimeInterval: 1); shoot(name); right.tap() }
        XCTAssert(app.buttons["Chia sẻ"].waitForExistence(timeout: 5))
        shoot("8s-recap-sum")
        close()

        app.buttons["Lịch sử"].tap()
        XCTAssert(app.navigationBars["Lịch sử tải"].waitForExistence(timeout: 5))
        shoot("8t-history")
        tab("Tải")
        app.buttons["Đã hiểu"].tap()
        app.swipeUp()
        XCTAssert(starting("Ảnh vừa tải của").waitForExistence(timeout: 5))
        shoot("8u-home-recent")
    }

    /// One tap takes the buttons away, the next brings them back.
    private func tapPicture(hides button: XCUIElement) {
        let middle = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        middle.tap()
        XCTAssert(button.waitForNonExistence(timeout: 5))
        middle.tap()
        XCTAssert(button.waitForExistence(timeout: 5))
    }

    /// Stories go on with the next person by themselves.
    @MainActor func testStories() {
        tab("Instagram")
        app.buttons["Story của nasa"].tap()
        XCTAssert(app.staticTexts["@nasa"].waitForExistence(timeout: 10))
        shoot("7c-story")
        let right = app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5))
        right.tap()
        Thread.sleep(forTimeInterval: 0.6)
        right.tap()
        XCTAssert(app.staticTexts["@vietnam.travel"].waitForExistence(timeout: 6))
        shoot("7d-story-next")
        close()
        XCTAssert(app.buttons["Đang theo dõi"].waitForExistence(timeout: 5))
    }

    @MainActor func testOpening() {
        app.terminate()
        app.launchArguments = ["-demo", "-curtain"]
        app.launch()
        shoot("0-opening")
        app.buttons["Cài đặt"].firstMatch.tap()
        XCTAssert(app.navigationBars["Cài đặt"].waitForExistence(timeout: 15))
    }

    private func starting(_ words: String, in kind: XCUIElementQuery? = nil) -> XCUIElement { (kind ?? app.buttons).matching(NSPredicate(format: "label BEGINSWITH %@", words)).firstMatch }
    private func close() { app.buttons["Đóng"].firstMatch.tap(); Thread.sleep(forTimeInterval: 0.6) }

    @MainActor func testScreens() {
        XCTAssert(app.staticTexts["SaveGram"].waitForExistence(timeout: 20))
        shoot("1-home")

        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'nasa, Instagram'")).firstMatch.tap()
        XCTAssert(app.staticTexts["NASA Space Center"].waitForExistence(timeout: 10))
        shoot("2-profile")
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Bình minh'")).firstMatch.tap()
        XCTAssert(app.buttons["Đóng"].waitForExistence(timeout: 10))
        shoot("3-viewer")
        app.buttons["Đóng"].tap()
        // The second post is a picture.
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Bình minh'")).element(boundBy: 1).tap()
        XCTAssert(app.buttons["Đóng"].waitForExistence(timeout: 10))
        Thread.sleep(forTimeInterval: 1)
        tapPicture(hides: app.buttons["Đóng"])
        app.buttons["Đóng"].tap()
        app.buttons["more"].firstMatch.tap()
        app.buttons["Chọn từng bài"].tap()
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Bình minh'")).firstMatch.tap()
        shoot("4-select")
        app.buttons["Tải 1 bài"].tap()
        XCTAssert(app.buttons["Tải xuống"].waitForExistence(timeout: 5))
        shoot("5-plan")
        // Next to the sheet, which closes it.
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25)).tap()
        XCTAssert(app.buttons["Tải xuống"].waitForNonExistence(timeout: 5))
        Thread.sleep(forTimeInterval: 0.6)
        app.buttons["Xong"].firstMatch.tap()
        XCTAssert(app.buttons["Xong"].waitForNonExistence(timeout: 5))
        app.navigationBars.buttons.firstMatch.tap()

        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Thông báo'")).firstMatch.tap()
        XCTAssert(app.navigationBars["Thông báo"].waitForExistence(timeout: 5))
        shoot("6-changes")
        app.navigationBars.buttons.firstMatch.tap()

        tab("Instagram")
        shoot("7-instagram")
        app.swipeUp()
        shoot("7b-instagram-scrolled")
        tab("Thư viện")
        shoot("8-library")
        tab("Cài đặt")
        XCTAssert(app.navigationBars["Cài đặt"].waitForExistence(timeout: 5))
        shoot("9-settings")
    }

    @MainActor func testLinkOpens() {
        let field = app.textFields["link"].exists ? app.textFields["link"] : app.textViews["link"]
        XCTAssert(field.waitForExistence(timeout: 20))
        field.tap()
        field.typeText("https://www.instagram.com/p/C1abcdef/")
        shoot("a-link-typed")
        app.buttons["look"].tap()
        XCTAssert(app.buttons["Tải 3 file"].waitForExistence(timeout: 10))
        shoot("a-result")
        app.buttons["Thêm"].firstMatch.tap()
        app.buttons["Chọn từng file"].tap()
        app.buttons["Chọn file 2"].tap()
        XCTAssert(app.buttons["Tải 1 file"].waitForExistence(timeout: 5))
        shoot("a-result-choose")
    }

    @MainActor func testLoginPageOpens() {
        tab("Cài đặt")
        app.buttons["Thêm tài khoản"].tap()
        app.collectionViews.buttons["Instagram"].firstMatch.tap()
        XCTAssert(app.navigationBars.staticTexts["Đăng nhập Instagram"].waitForExistence(timeout: 10))
        app.buttons["Huỷ"].tap()
        XCTAssertFalse(app.navigationBars.staticTexts["Đăng nhập Instagram"].waitForExistence(timeout: 2))
    }

    @MainActor func testDark() {
        app.terminate()
        app.launchArguments = ["-demo", "-dark"]
        app.launch()
        XCTAssert(app.staticTexts["SaveGram"].waitForExistence(timeout: 20))
        shoot("b-home-dark")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'natgeo, TikTok'")).firstMatch.tap()
        XCTAssert(app.staticTexts["Natgeo"].waitForExistence(timeout: 10))
        shoot("c-profile-dark")
    }
}
