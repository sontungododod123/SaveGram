#if DEBUG
import SwiftUI

/// Made-up data for the screenshots of the tests: started with "-demo". No platform is asked for anything then.
@MainActor enum Demo {
    nonisolated static let on = ProcessInfo.processInfo.arguments.contains("-demo")

    static func prepare() {
        guard on else { return }
        let folder = URL.applicationSupportDirectory
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        func write(_ value: some Encodable, _ name: String) { try? JSONEncoder().encode(value).write(to: folder.appending(path: name)) }
        var settings = AppSettings()
        settings.searches = ["https://www.instagram.com/p/C1abcdef/", "https://www.tiktok.com/@nasa", "https://www.facebook.com/nasa", "@vietnam.travel"]
        settings.watchHours = 0
        if ProcessInfo.processInfo.arguments.contains("-dark") { settings.theme = .DARK }
        UserDefaults.standard.set(AppSettings.plain(settings), forKey: "settings")
        var pages = [("nasa", Platform.INSTAGRAM, 3), ("vietnam.travel", .INSTAGRAM, 0), ("natgeo", .TIKTOK, 12), ("saigon.food", .FACEBOOK, 1), ("thecoffee", .INSTAGRAM, 0)].map { name, platform, new in
            var page = PinnedPage(name, Demo.profile(name, platform))
            page.fresh = new
            page.seen = "x"
            return page
        }
        pages[1].highlights = ""
        write(pages, "pages.json")
        let now = Date.now.ms
        write([PageChange(pages[0], .POST, "1", now - 600_000, after: "Bình minh nhìn từ trạm vũ trụ quốc tế", picture: "demo:3"), PageChange(pages[2], .STORY, "2", now - 7_200_000, picture: "demo:9"),
               PageChange(pages[3], .BIO, "3", now - 90_000_000, before: "Ẩm thực Sài Gòn", after: "Ẩm thực Sài Gòn, mở cửa 7h đến 22h", picture: "demo:12")], "changes.json")
        var rows = posts(.INSTAGRAM).prefix(4).enumerated().map { i, post in
            var row = DownloadTask(post.items[0], post.items[0].variants.first)
            (row.id, row.status) = (i + 1, [.PAUSED, .PAUSED, .FAILED, .PAUSED][i])
            if row.status == .FAILED { row.error = .NETWORK }
            return row
        }
        var done = rows[0]
        (done.id, done.status, done.mediaKey, done.outputUri) = (9, .DONE, "INSTAGRAM:102:0:IMAGE", "ph:none")
        rows.append(done)
        write(rows, "downloads.json")
        Pictures.draw = picture
        if ProcessInfo.processInfo.arguments.contains("-photos") { Task { await fill() } }
    }

    /// Asks for Photos and puts some pictures there, the way a download does.
    private static func fill() async {
        guard await Saver.access() == .authorized else { return }
        for (i, post) in posts(.INSTAGRAM).suffix(6).enumerated() {
            let file = URL.temporaryDirectory.appending(path: "demo\(i).jpg")
            guard (try? picture("demo:\(i + 3)")?.jpegData(compressionQuality: 0.9)?.write(to: file)) != nil, let id = try? await Hub.shared.saver.add(file, "demo\(i).jpg", .IMAGE, .now) else { continue }
            var row = DownloadTask(post.items[0], nil)
            (row.type, row.status, row.outputUri, row.finishedAt) = (.IMAGE, .DONE, "ph:" + id, Date.now.ms)
            Hub.shared.downloads.made(row)
        }
    }

    static func profile(_ name: String, _ platform: Platform) -> Profile {
        Profile(platform: platform, id: name, username: name, name: name == "nasa" ? "NASA Space Center" : name.capitalized, bio: "Khám phá vũ trụ cùng chúng tôi.\nTin mới mỗi ngày.", avatar: "demo:\(name.count * 7)", posts: 4512, followers: 97_000_000, following: 80)
    }
    static func posts(_ platform: Platform) -> [MediaPost] {
        (100..<124).map { i in
            let video = i % 3 == 1, count = i % 4 == 0 ? 3 : 1
            let items = (0..<count).map { n in
                MediaItem(platform: platform, postId: "\(i)", index: n, username: "nasa", type: video ? .VIDEO : .IMAGE, variants: [Variant(url: "demo:\(i + n * 40)", width: 1080, height: 1350, size: 900_000)],
                          sourceURL: "https://www.instagram.com/p/C\(i)/", thumbnail: "demo:\(i + n * 40)", seconds: video ? 75 : 0, takenAt: Int(Date.now.timeIntervalSince1970) - (i - 99) * 5400)
            }
            return MediaPost(platform: platform, id: "\(i)", username: "nasa", caption: i % 2 == 0 ? "Bình minh nhìn từ trạm vũ trụ quốc tế, cách mặt đất 400 km." : "", takenAt: items[0].takenAt, sourceURL: items[0].sourceURL, items: items, avatar: "demo:28")
        }
    }
    static var people: [Person] { ["nasa", "vietnam.travel", "natgeo", "saigon.food", "thecoffee", "hanoi.old"].enumerated().map { i, name in Person(id: name, username: name, name: name, avatar: "demo:\(name.count * 7)", storyAt: 10, watchedAt: i > 3 ? 10 : 0) } }

    nonisolated static func picture(_ address: String) -> UIImage? {
        guard let number = Int(address.after(":") ?? "") else { return nil }
        let size = CGSize(width: 300, height: 400), hue = CGFloat((number * 47) % 360) / 360
        return UIGraphicsImageRenderer(size: size).image { context in
            let colors = [UIColor(hue: hue, saturation: 0.55, brightness: 0.95, alpha: 1).cgColor, UIColor(hue: (hue + 0.12).truncatingRemainder(dividingBy: 1), saturation: 0.8, brightness: 0.45, alpha: 1).cgColor]
            guard let sky = CGGradient(colorsSpace: nil, colors: colors as CFArray, locations: nil) else { return }
            context.cgContext.drawLinearGradient(sky, start: .zero, end: CGPoint(x: 80, y: 400), options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
            UIColor.white.withAlphaComponent(0.85).setFill()
            context.cgContext.fillEllipse(in: CGRect(x: 60 + number * 13 % 140, y: 60 + number * 7 % 70, width: 64, height: 64))
            UIColor.black.withAlphaComponent(0.35).setFill()
            let hills = UIBezierPath()
            hills.move(to: CGPoint(x: 0, y: 400)); hills.addLine(to: CGPoint(x: 0, y: 300))
            hills.addCurve(to: CGPoint(x: 300, y: 270 + number % 5 * 12), controlPoint1: CGPoint(x: 90, y: 210 + number % 7 * 10), controlPoint2: CGPoint(x: 190, y: 360))
            hills.addLine(to: CGPoint(x: 300, y: 400)); hills.close(); hills.fill()
        }
    }

    final class Stand: Extractor {
        let platform: Platform
        init(_ platform: Platform) { self.platform = platform }
        func extract(_ target: LinkTarget) async throws -> [MediaPost] { [Demo.posts(platform)[0]] }
        func profile(_ username: String, glimpse: @escaping (Profile) -> Void) async throws -> Profile { Demo.profile(username, platform) }
        func page(_ profile: Profile, _ tab: ProfileTab, _ cursor: String?) async throws -> MediaPage { MediaPage(posts: Demo.posts(platform)) }
        func highlights(_ profile: Profile) async throws -> [Highlight] { (1...5).map { Highlight(id: "\($0)", title: "Sao Hoả \($0)", cover: "demo:\($0 * 5)") } }
        func highlightsAtHand(_ profile: Profile) async throws -> [Highlight]? { nil }
        func avatar(_ profile: Profile) async throws -> MediaItem? { nil }
    }
}
#endif
