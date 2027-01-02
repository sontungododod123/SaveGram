import XCTest

#if compiler(>=6.4.4) // Xcode 27.3 is the first that moves the hinge

/// Every way an iPhone Duo is held. Skipped on phones without a hinge.
final class DuoTests: XCTestCase {
    private enum Pose: String {
        case closed, tent, open, upright
        var angle: CGFloat { self == .closed || self == .tent ? 0 : .pi }
        /// Open, the phone lies wide while it is held like a closed one.
        var held: UIDeviceOrientation { self == .closed || self == .open ? .portrait : .landscapeLeft }
    }
    private let app = XCUIApplication()

    override func setUp() async throws {
        continueAfterFailure = true
        let hinge = await XCUIDevice.shared.hinge
        try XCTSkipIf(hinge == nil, "only an iPhone Duo has two displays")
    }

    @MainActor private func hold(_ pose: Pose) {
        XCUIDevice.shared.hinge?.angle = pose.angle
        XCUIDevice.shared.orientation = pose.held
        Thread.sleep(forTimeInterval: 4)
    }
    @MainActor private func begin(_ pose: Pose, _ arguments: [String] = ["-demo"]) {
        app.terminate()
        hold(pose)
        app.launchArguments = arguments
        app.launch()
        XCTAssert(app.staticTexts["SaveGram"].waitForExistence(timeout: 60))
        print("DUO \(pose.rawValue) window \(app.windows.firstMatch.frame)")
    }
    @MainActor private func shoot(_ name: String) {
        Thread.sleep(forTimeInterval: 1.5)
        let image = XCUIScreen.main.screenshot().image, format = UIGraphicsImageRendererFormat()
        format.scale = image.scale
        // Drawn again, as the file would only say how it is to be turned.
        let picture = XCTAttachment(image: UIGraphicsImageRenderer(size: image.size, format: format).image { _ in image.draw(at: .zero) })
        (picture.name, picture.lifetime) = (name, .keepAlways)
        add(picture)
    }
    @MainActor private func button(_ name: String) -> XCUIElement {
        let inBar = app.tabBars.buttons[name].firstMatch
        return inBar.exists ? inBar : app.buttons[name].firstMatch
    }
    @MainActor private func starting(_ words: String) -> XCUIElement { app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", words)).firstMatch }
    @MainActor private func walk(_ pose: Pose) {
        begin(pose)
        let tree = XCTAttachment(string: app.debugDescription)
        (tree.name, tree.lifetime) = ("tree-\(pose.rawValue)", .keepAlways)
        add(tree)
        let window = app.windows.firstMatch.frame
        for name in ["Tải", "Instagram", "Thư viện", "Cài đặt"] {
            let place = button(name).frame
            print("DUO \(pose.rawValue) \(name) \(place)")
            // Under the clock in the column at the side, which only an upright open display does not have.
            if pose != .upright { XCTAssert(place.width > 0 && (place.minX >= window.maxX - 84 || place.maxX <= window.minX + 84), "\(name) is not in the column") }
        }
        shoot("\(pose.rawValue)-1-home")
        button("Instagram").tap(); shoot("\(pose.rawValue)-2-instagram")
        button("Thư viện").tap(); shoot("\(pose.rawValue)-3-library")
        button("Cài đặt").tap(); shoot("\(pose.rawValue)-4-settings")
        button("Tải").tap()
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'nasa, Instagram'")).firstMatch.tap()
        XCTAssert(app.staticTexts["NASA Space Center"].waitForExistence(timeout: 10))
        shoot("\(pose.rawValue)-5-profile")
        let post = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Bình minh'")).firstMatch
        if !post.isHittable { app.swipeUp() }
        post.tap()
        XCTAssert(app.buttons["Đóng"].waitForExistence(timeout: 10))
        shoot("\(pose.rawValue)-6-viewer")
    }

    /// Folding in the middle of something must not lose it.
    @MainActor func testFolding() {
        begin(.closed)
        starting("nasa, Instagram").tap()
        XCTAssert(app.staticTexts["NASA Space Center"].waitForExistence(timeout: 10))
        for (i, pose) in [Pose.open, .closed, .upright, .open].enumerated() {
            hold(pose)
            XCTAssert(app.staticTexts["NASA Space Center"].waitForExistence(timeout: 15), "after \(pose.rawValue)")
            shoot("fold-\(i)-\(pose.rawValue)")
        }
        app.buttons["Reels"].tap(); shoot("fold-5-reels")
    }

    /// What the walk does not show: a link, a story, and a download that goes on elsewhere.
    @MainActor func testMore() {
        for pose in [Pose.closed, .open] {
            begin(pose, ["-demo", "-going"])
            button("Cài đặt").tap(); shoot("\(pose.rawValue)-a-going")
            button("Instagram").tap()
            app.buttons["Story của nasa"].tap()
            XCTAssert(app.buttons["Đóng"].waitForExistence(timeout: 10))
            shoot("\(pose.rawValue)-b-story")
            app.buttons["Đóng"].firstMatch.tap()
            button("Tải").tap()
            let field = app.textFields["link"].exists ? app.textFields["link"] : app.textViews["link"]
            field.tap(); field.typeText("https://www.instagram.com/p/C1abcdef/"); shoot("\(pose.rawValue)-c-typing")
            app.buttons["look"].tap()
            XCTAssert(app.buttons["Tải 3 file"].waitForExistence(timeout: 10))
            shoot("\(pose.rawValue)-d-result")
        }
    }

    @MainActor func testLibrary() {
        begin(.closed, ["-demo", "-photos"])
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Allow Full Access"]
        XCTAssert(allow.waitForExistence(timeout: 240))
        allow.tap()
        button("Thư viện").tap()
        XCTAssert(starting("18 file").waitForExistence(timeout: 120))
        for pose in [Pose.closed, .open, .tent] {
            hold(pose)
            shoot("\(pose.rawValue)-l-pages")
            app.buttons.matching(NSPredicate(format: "label CONTAINS '@nasa'")).firstMatch.tap()
            XCTAssert(app.buttons["Video của nasa"].firstMatch.waitForExistence(timeout: 10))
            shoot("\(pose.rawValue)-m-page")
            app.buttons["Video của nasa"].firstMatch.tap()
            XCTAssert(app.buttons["Công cụ"].waitForExistence(timeout: 15))
            shoot("\(pose.rawValue)-n-video")
            app.buttons["Đóng"].firstMatch.tap(); Thread.sleep(forTimeInterval: 1)
            app.buttons["Lướt"].firstMatch.tap()
            XCTAssert(app.buttons["Đăng lại"].waitForExistence(timeout: 10))
            shoot("\(pose.rawValue)-o-feed")
            app.buttons["Đóng"].firstMatch.tap(); Thread.sleep(forTimeInterval: 1)
            app.buttons["Chọn"].firstMatch.tap(); shoot("\(pose.rawValue)-p-choosing")
            app.buttons["Xong"].firstMatch.tap()
            app.buttons["Thư viện"].firstMatch.tap(); Thread.sleep(forTimeInterval: 1)
        }
    }

    @MainActor func testClosed() { walk(.closed) }
    @MainActor func testTent() { walk(.tent) }
    @MainActor func testOpen() { walk(.open) }
    @MainActor func testUpright() { walk(.upright) }
}
#endif
