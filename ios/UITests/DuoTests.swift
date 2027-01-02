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

    @MainActor private func begin(_ pose: Pose, _ arguments: [String] = ["-demo"]) {
        app.terminate()
        XCUIDevice.shared.hinge?.angle = pose.angle
        XCUIDevice.shared.orientation = pose.held
        Thread.sleep(forTimeInterval: 4)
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
    @MainActor private func walk(_ pose: Pose) {
        begin(pose)
        let tree = XCTAttachment(string: app.debugDescription)
        (tree.name, tree.lifetime) = ("tree-\(pose.rawValue)", .keepAlways)
        add(tree)
        for name in ["Tải", "Instagram", "Thư viện", "Cài đặt"] { print("DUO \(pose.rawValue) \(name) \(button(name).frame)") }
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

    @MainActor func testClosed() { walk(.closed) }
    @MainActor func testTent() { walk(.tent) }
    @MainActor func testOpen() { walk(.open) }
    @MainActor func testUpright() { walk(.upright) }
}
#endif
