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
    private func tab(_ name: String) { app.tabBars.buttons[name].firstMatch.tap() }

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
        let picture = app.buttons["Ảnh của nasa"].firstMatch
        XCTAssert(picture.waitForExistence(timeout: 90))
        Thread.sleep(forTimeInterval: 3)
        shoot("8b-library-full")
        picture.tap()
        XCTAssert(app.buttons["Yêu thích"].waitForExistence(timeout: 10))
        Thread.sleep(forTimeInterval: 1)
        shoot("8c-library-viewer")
        app.buttons["Đóng"].tap()
        XCTAssert(picture.waitForExistence(timeout: 5))
    }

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
        app.buttons["more"].firstMatch.tap()
        app.buttons["Chọn từng bài"].tap()
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Bình minh'")).firstMatch.tap()
        shoot("4-select")
        app.buttons["Tải 1 bài"].tap()
        XCTAssert(app.buttons["Tải xuống"].waitForExistence(timeout: 5))
        shoot("5-plan")
        app.swipeDown(velocity: .fast)
        app.buttons["Xong"].firstMatch.tap()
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
        app.buttons["look"].tap()
        XCTAssert(app.buttons["Tải 3 file"].waitForExistence(timeout: 10))
        shoot("a-result")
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
