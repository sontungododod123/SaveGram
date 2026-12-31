import Foundation

enum Platform: String, Codable, CaseIterable, Identifiable {
    case TIKTOK, INSTAGRAM, FACEBOOK
    var id: Self { self }
    var label: String { switch self { case .TIKTOK: "TikTok"; case .INSTAGRAM: "Instagram"; case .FACEBOOK: "Facebook" } }
    var domain: String { label.lowercased() + ".com" }
    var home: String { "https://www.\(domain)/" }
    var tabs: [ProfileTab] { self == .TIKTOK ? [.posts, .story] : ProfileTab.allCases }

    static func of(host: String?) -> Platform? {
        guard let host = host?.lowercased() else { return nil }
        return allCases.first { host == $0.domain || host.hasSuffix("." + $0.domain) }
    }
    func highlightURL(_ id: String) -> String { self == .FACEBOOK ? "https://www.facebook.com/stories/\(id)/" : "https://www.instagram.com/stories/highlights/\(id)/" }
}

enum MediaType: String, Codable { case IMAGE, VIDEO, AUDIO }
enum Quality: String, Codable, CaseIterable { case BEST, HD720, SMALLEST }
enum ProfileTab: String, CaseIterable, Hashable { case posts, reels, story, highlights }

/// One concrete address of a media item. Sizes are 0 when the platform does not tell.
struct Variant: Hashable, Codable {
    var url: String
    var width = 0
    var height = 0
    var bitrate = 0
    var size = 0
    var watermark = false
    /// Where the sound is, for a video file that comes without it.
    var audioURL: String?

    /// Tells the sizes of a file apart, also after their addresses have changed.
    var name: String? { width > 0 ? "\(width)×\(height)" + (watermark ? " watermark" : "") : nil }
    var area: Int { width * height }
}

/// One downloadable file: a photo, a video, or a soundtrack. `variants` is sorted best first.
struct MediaItem: Hashable, Identifiable {
    /// `index` of a stand-in for all files of a post, for lists that do not tell what is inside.
    static let wholePost = -1
    /// The same, but only the files of `type` are wanted.
    static let wholePostOneType = -2

    var platform: Platform
    var postId: String
    var index: Int
    var username: String
    var type: MediaType
    var variants: [Variant]
    var sourceURL: String
    var thumbnail: String?
    /// The same picture larger, where the platform offers that.
    var poster: String?
    var seconds = 0
    var takenAt = 0
    var caption = ""
    /// More than one only for `wholePost`.
    var files = 1

    var key: String { Self.key(platform, postId, index, type) }
    var id: String { key }
    /// What its files may be saved as: a stand-in does not know their types.
    var keys: [String] { index >= 0 ? [key] : [key] + (0..<files).flatMap { i in [MediaType.IMAGE, .VIDEO].map { Self.key(platform, postId, i, $0) } } }
    static func key(_ platform: Platform, _ post: String, _ index: Int, _ type: MediaType) -> String { "\(platform.rawValue):\(post):\(index):\(type.rawValue)" }

    func pick(_ quality: Quality, watermark: Bool) -> Variant? {
        let fitting = variants.filter { $0.watermark == watermark }
        let wanted = fitting.isEmpty ? variants : fitting
        switch quality {
        case .BEST: return wanted.first
        // The short side is what "720p" means for portrait clips.
        case .HD720: return wanted.first { (1...720).contains(min($0.width, $0.height)) } ?? wanted.last
        case .SMALLEST: return wanted.last
        }
    }

    /// The real size when known, otherwise a rough guess used only for the confirmation.
    func bytes(_ variant: Variant?) -> Int {
        if let size = variant?.size, size > 0 { return size }
        switch type {
        case .IMAGE: return 350_000
        case .AUDIO: return max(seconds, 30) * 16_000
        case .VIDEO:
            if let rate = variant?.bitrate, rate > 0, seconds > 0 { return rate / 8 * seconds }
            return (seconds > 0 ? seconds : 20) * 300_000
        }
    }
}

struct MediaPost: Hashable, Identifiable {
    var platform: Platform
    var id: String
    var username: String
    var name = ""
    var caption = ""
    var takenAt = 0
    var sourceURL: String
    var items: [MediaItem]
    /// Separate soundtrack, e.g. the music of a TikTok photo post.
    var audio: MediaItem?
    /// How often it was played or liked, whichever the platform tells for all of its posts.
    var popularity = 0
    /// The picture of whoever published it, where a list has posts of many.
    var avatar: String?

    var thumbnail: String? { items.first.flatMap { $0.thumbnail ?? $0.variants.first?.url } }
    var fileCount: Int { items.reduce(0) { $0 + $1.files } }

    /// Whether every file is among the saved `keys`. A stand-in does not know its files' types, so either counts.
    func saved(in keys: Set<String>) -> Bool {
        items.allSatisfy { item in
            item.index >= 0 ? keys.contains(item.key) : (0..<item.files).allSatisfy { i in
                keys.contains(MediaItem.key(platform, id, i, .IMAGE)) || keys.contains(MediaItem.key(platform, id, i, .VIDEO))
            }
        }
    }

    /// What its files may be saved as.
    var keys: [String] {
        items.flatMap { item in
            item.index >= 0 ? [item.key] : (0..<item.files).flatMap { i in [MediaType.IMAGE, .VIDEO].map { MediaItem.key(platform, id, i, $0) } }
        } + [audio?.key].compactMap { $0 }
    }
}

struct Profile: Hashable {
    var platform: Platform
    var id: String
    var username: String
    var name: String
    var bio = ""
    var avatar: String?
    /// -1 when the platform does not tell.
    var posts = -1
    var followers = -1
    var following = -1
    var isPrivate = false
    /// Where Facebook keeps the stories.
    var storyId: String?
}

struct Highlight: Hashable, Identifiable { var id: String; var title: String; var cover: String?; var count = 0 }
struct MediaPage { var posts: [MediaPost]; var next: String? }

/// Somebody on Instagram the way lists name them.
struct Person: Hashable, Identifiable {
    var id: String
    var username: String
    var name: String
    var avatar: String?
    var isPrivate = false
    /// When their latest story was published, and the latest one this account has watched. Epoch seconds, 0 for none.
    var storyAt = 0
    var watchedAt = 0
    var storyIds: [String] = []
}
struct PeoplePage { var people: [Person]; var next: String? }

enum ErrorKind: String, Codable {
    case BAD_LINK, DELETED, PRIVATE, LOGIN_REQUIRED, LOGGED_OUT, ACCOUNT_OFF, RATE_LIMITED, CHECKPOINT, VERIFY, NETWORK, NO_SPACE, STORAGE, NO_AUDIO, PARSE, UNKNOWN

    var text: String {
        switch self {
        case .BAD_LINK: "Link không hợp lệ hoặc chưa được hỗ trợ."
        case .DELETED: "Không tìm thấy nội dung. Có thể bài đã bị xoá, story đã hết hạn hoặc tài khoản không tồn tại."
        case .PRIVATE: "Tài khoản riêng tư, không thể tải. Chỉ xem được khi đăng nhập bằng tài khoản đang theo dõi người này."
        case .LOGIN_REQUIRED: "Nội dung này cần đăng nhập mới xem được."
        case .LOGGED_OUT: "Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại."
        case .ACCOUNT_OFF: "Không xem được phần này nếu không dùng tài khoản. Bạn đang bật “Không dùng tài khoản cho nội dung công khai” trong Cài đặt."
        case .RATE_LIMITED: "Nền tảng đang tạm giới hạn tài khoản này. App ngừng dùng tài khoản một lúc để tránh bị khoá."
        case .CHECKPOINT: "Nền tảng yêu cầu xác minh tài khoản. Hãy mở ứng dụng chính thức để xác minh, rồi đăng nhập lại ở đây."
        case .VERIFY: "Nền tảng chưa cho tải trang này. Hãy thử lại, hoàn tất bước xác minh nếu được hỏi, hoặc đăng nhập."
        case .NETWORK: "Lỗi kết nối. Hãy kiểm tra mạng và thử lại."
        case .NO_SPACE: "iPhone đã hết dung lượng. Hãy giải phóng bộ nhớ rồi thử lại."
        case .STORAGE: "Không lưu được vào app Ảnh. Hãy cho SaveGram quyền truy cập Ảnh trong Cài đặt của iPhone rồi thử lại."
        case .NO_AUDIO: "Video này không có âm thanh."
        case .PARSE: "Không đọc được dữ liệu. Nền tảng có thể vừa thay đổi."
        case .UNKNOWN: "Đã có lỗi xảy ra. Hãy thử lại."
        }
    }
    /// Another account, or the same one once more, may be let in.
    var loginHelps: Bool { [.LOGIN_REQUIRED, .LOGGED_OUT, .CHECKPOINT, .VERIFY, .PRIVATE].contains(self) }
    /// Asking again would give the same answer.
    var hopeless: Bool { [.BAD_LINK, .DELETED, .PRIVATE, .NO_AUDIO].contains(self) }
}

struct AppError: Error, Equatable {
    var kind: ErrorKind
    var detail = ""
    /// When a pause ends.
    var retryAt: Date?
    init(_ kind: ErrorKind, _ detail: String = "", retryAt: Date? = nil) { self.kind = kind; self.detail = detail; self.retryAt = retryAt }

    /// Single place where stray errors become something the screens can explain. Nil when the work was only cancelled.
    static func of(_ error: Error) -> AppError? {
        switch error {
        case let error as AppError: return error
        case is CancellationError: return nil
        case let error as URLError where error.code == .cancelled: return nil
        case let error as URLError: return AppError(.NETWORK, "\(error.code.rawValue)")
        default:
            let ns = error as NSError
            if ns.domain == NSPOSIXErrorDomain && ns.code == 28 || ns.domain == NSCocoaErrorDomain && ns.code == NSFileWriteOutOfSpaceError { return AppError(.NO_SPACE) }
            return AppError(.UNKNOWN, "\(ns.domain) \(ns.code)")
        }
    }
}

extension String {
    /// Without accents and capitals, for searching.
    var plain: String { folding(options: [.caseInsensitive, .diacriticInsensitive], locale: Locale(identifier: "vi")).replacingOccurrences(of: "đ", with: "d") }
}

enum FileNamer {
    static let defaultTemplate = "{platform}_{username}_{date}_{id}_{index}"
    private static let illegal = Rx(#"[\\/:*?"<>|\p{Cntrl}]+"#)

    /// `index` is zero-based and printed from 1.
    static func name(_ template: String, platform: Platform, username: String, takenAt: Int, id: String, index: Int, now: Date = .now, zone: TimeZone = .current) -> String {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.dateFormat = "yyyyMMdd"
        format.timeZone = zone
        let date = format.string(from: takenAt > 0 ? Date(timeIntervalSince1970: TimeInterval(takenAt)) : now)
        let values = ["platform": platform.label, "username": username, "date": date, "id": id, "index": "\(index + 1)"]
        // One pass, so a username that itself contains "{id}" is never expanded.
        var out = "", rest = template[...]
        while let open = rest.firstIndex(of: "{"), let close = rest[open...].firstIndex(of: "}") {
            let name = String(rest[rest.index(after: open)..<close])
            out += rest[..<open] + (values[name] ?? "{\(name)}")
            rest = rest[rest.index(after: close)...]
        }
        let clean = sanitize(out + rest)
        return clean.isEmpty ? sanitize("\(platform.label)_\(id)_\(index + 1)") : clean
    }

    /// Safe as a single part of a path: no separators, no leading dots, bounded length.
    static func sanitize(_ raw: String) -> String {
        var name = illegal.replace(raw, "_").trimmingCharacters(in: .whitespaces)
        while name.hasPrefix(".") { name.removeFirst() }
        name = String(name.prefix(120)).trimmingCharacters(in: .whitespaces)
        while name.hasSuffix(".") { name.removeLast() }
        return name
    }
}
