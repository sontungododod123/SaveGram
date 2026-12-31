#if DEBUG
import AVFoundation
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
            // Nobody answers there, so these stay on their way.
            if i < 2, ProcessInfo.processInfo.arguments.contains("-going") { (row.status, row.url) = (.QUEUED, "https://10.255.255.1/\(i).jpg") }
            return row
        }
        var done = rows[0]
        (done.id, done.status, done.mediaKey, done.outputUri) = (9, .DONE, "INSTAGRAM:102:0:IMAGE", "ph:none")
        rows.append(done)
        write(rows, "downloads.json")
        Pictures.draw = picture
        if ProcessInfo.processInfo.arguments.contains("-photos") { Task { await fill() } }
    }

    /// Asks for Photos and puts some pictures and a video there, the way downloads do. Most of them were saved in the time that is looked back at.
    private static func fill() async {
        guard await Saver.access() == .authorized else { return }
        let span = Period.at(.now), people: [(String, Platform)] = [("nasa", .INSTAGRAM), ("natgeo", .TIKTOK), ("nasa", .INSTAGRAM), ("vietnam.travel", .INSTAGRAM), ("saigon.food", .FACEBOOK)]
        let captions = ["Bình minh nhìn từ trạm vũ trụ quốc tế #vutru #binhminh", "Rừng già #thiennhien #vietnam", "", "Phố cổ về đêm #vietnam #dulich", "Bánh mì nóng giòn #saigon #vietnam"]
        for i in 0..<18 {
            let video = i == 17, file = URL.temporaryDirectory.appending(path: "demo\(i)." + (video ? "mp4" : "jpg")), who = people[i % people.count]
            // The last picture is the same as the one before.
            if video { try? await film(file) } else { try? picture("demo:\(min(i, 15) * 2 + 3)")?.jpegData(compressionQuality: 0.9)?.write(to: file) }
            guard let id = try? await Hub.shared.saver.add(file, file.lastPathComponent, video ? .VIDEO : .IMAGE, .now) else { continue }
            var item = posts(who.1)[0].items[0]
            (item.postId, item.username, item.caption, item.type) = ("demo\(i / 2)", video ? "nasa" : who.0, captions[i % captions.count], video ? .VIDEO : .IMAGE)
            item.index = i % 2
            var row = DownloadTask(item, nil)
            (row.status, row.outputUri, row.fileName) = (.DONE, "ph:" + id, file.lastPathComponent)
            row.finishedAt = i < 13 ? span.from.ms + (i * i % 27) * (span.year ? 13 : 1) * 86_400_000 + 40_000_000 : Date.now.ms - (18 - i) * 60_000
            row.totalBytes = (try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
            Hub.shared.downloads.made(row)
        }
    }

    /// Five seconds in which the hills change their colour.
    private static func film(_ url: URL) async throws {
        try? FileManager.default.removeItem(at: url)
        let size = CGSize(width: 480, height: 640), writer = try AVAssetWriter(outputURL: url, fileType: .mp4)
        let input = AVAssetWriterInput(mediaType: .video, outputSettings: [AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: size.width, AVVideoHeightKey: size.height])
        let frames = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: nil)
        writer.add(input)
        writer.startWriting()
        writer.startSession(atSourceTime: .zero)
        for i in 0..<50 {
            var buffer: CVPixelBuffer?
            CVPixelBufferCreate(nil, Int(size.width), Int(size.height), kCVPixelFormatType_32BGRA, nil, &buffer)
            guard let buffer, let image = picture("demo:\(i / 5 + 20)")?.cgImage else { return }
            CVPixelBufferLockBaseAddress(buffer, [])
            CGContext(data: CVPixelBufferGetBaseAddress(buffer), width: Int(size.width), height: Int(size.height), bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(buffer), space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue)?.draw(image, in: CGRect(origin: .zero, size: size))
            CVPixelBufferUnlockBaseAddress(buffer, [])
            while !input.isReadyForMoreMediaData { try await Task.sleep(for: .milliseconds(5)) }
            frames.append(buffer, withPresentationTime: CMTime(value: CMTimeValue(i), timescale: 10))
        }
        writer.endSession(atSourceTime: CMTime(value: 50, timescale: 10))
        input.markAsFinished()
        await writer.finishWriting()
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
    static func stories(_ name: String) -> [MediaPost] {
        posts(.INSTAGRAM).filter { $0.items[0].type == .IMAGE && $0.fileCount == 1 }.prefix(2).enumerated().map { i, post in
            var post = post
            (post.id, post.username, post.caption) = ("\(name)\(i)", name, "")
            (post.items[0].postId, post.items[0].username, post.items[0].thumbnail) = (post.id, name, "demo:\(name.count * 3 + i)")
            post.items[0].variants = [Variant(url: "demo:\(name.count * 3 + i)", width: 1080, height: 1350)]
            return post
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
