import Foundation

/// What a pasted link points at.
enum LinkTarget: Hashable {
    case post(Platform, id: String, username: String?, url: String)
    /// `id` is nil for all current stories of this user. On Facebook `username` is the number of the story tray, also for highlights.
    case story(Platform, username: String, id: String?)
    case highlight(String)
    case profile(Platform, String)
    /// Needs one redirect before it can be parsed.
    case shortLink(Platform, url: String)
    /// A bare "@name": the user has to say which platform.
    case handle(String)
}

extension LinkTarget {
    var platform: Platform? {
        switch self {
        case .post(let p, _, _, _), .story(let p, _, _), .profile(let p, _), .shortLink(let p, _): p
        case .highlight: .INSTAGRAM
        case .handle: nil
        }
    }
    /// Said while a link is being typed.
    var words: String {
        switch self {
        case .post(let p, _, let name, _): name.map { "Bài của @\($0)" } ?? "Bài trên \(p.label)"
        case .story(.FACEBOOK, _, _): "Story trên Facebook"
        case .story(_, let name, _): "Story của @\(name)"
        case .highlight: "Highlight trên Instagram"
        case .profile(_, let name): "Trang của @\(name)"
        case .shortLink(let p, _): "Link rút gọn của \(p.label)"
        case .handle(let name): "Tìm trang @\(name)"
        }
    }
}

enum LinkParser {
    private static let link = Rx(#"(?<![A-Za-z0-9_.@-])(?:https?://)?(?:[A-Za-z0-9_-]+\.)*(?:tiktok\.com|instagram\.com|instagr\.am|facebook\.com|fb\.com|fb\.watch)/[^\s"'<>]+"#, .caseInsensitive)
    private static let handle = Rx("@?[A-Za-z0-9_][A-Za-z0-9._]{1,29}")
    private static let igName = Rx("[A-Za-z0-9._]{1,30}")
    private static let ttName = Rx("@[A-Za-z0-9._]{1,30}")
    private static let igCode = Rx("[A-Za-z0-9_-]{5,60}")
    private static let shortCode = Rx("[A-Za-z0-9_-]{1,80}")
    private static let digits = Rx("[0-9]{5,25}")
    private static let igReserved: Set = [
        "explore", "accounts", "direct", "about", "developer", "legal", "web", "api", "graphql", "static",
        "challenge", "privacy", "directory", "emails", "session", "qr", "ar", "archive", "nametag", "your_activity",
    ]
    private static let fbName = Rx("[A-Za-z0-9_.-]{2,100}")
    private static let fbPost = Rx("pfbid[A-Za-z0-9_]{20,100}|[0-9]{5,25}")
    private static let fbReserved: Set = [
        "groups", "watch", "marketplace", "gaming", "events", "login", "login.php", "help", "policies", "privacy", "settings",
        "hashtag", "search", "messages", "notifications", "friends", "bookmarks", "ads", "business", "recover", "checkpoint", "dialog",
        "plugins", "sharer", "sharer.php", "pages", "photo", "photo.php", "photos", "media", "permalink.php", "story.php", "stories",
        "reel", "reels", "share", "profile.php", "people", "l.php", "home.php", "public", "legal", "about", "careers", "video.php",
    ]
    private static let hosts = ["tiktok.com", "instagram.com", "instagr.am", "facebook.com", "fb.com", "fb.watch"]

    /// Every link or handle in `text`, without duplicates and in order. Links that lead nowhere only count when there is nothing else:
    /// TikTok Lite adds one to its own advertisement to everything that is shared from it.
    static func findAll(_ text: String) -> [String] {
        var all: [String] = []
        for line in text.components(separatedBy: .newlines) {
            var found = link.all(line).map { trim($0[0]) }
            let word = line.trimmingCharacters(in: .whitespaces)
            if found.isEmpty, handle.fits(word) { found = [word] }
            for one in found where !all.contains(one) { all.append(one) }
        }
        let good = all.filter { parse($0) != nil }
        return good.isEmpty ? all : good
    }

    /// Links only, for places where a plain word must not count as a handle.
    static func findLinks(_ text: String) -> [String] {
        findAll(text).filter { if case .handle? = parse($0) { false } else { parse($0) != nil } }
    }

    private static func trim(_ url: String) -> String {
        var url = url
        while let last = url.last, ".,)]!;".contains(last) { url.removeLast() }
        return url
    }

    static func parse(_ input: String) -> LinkTarget? {
        let text = input.trimmingCharacters(in: .whitespacesAndNewlines)
        if handle.fits(text), !hosts.contains(where: { text.lowercased().isIn($0) }) {
            let name = String(text.dropPrefix("@"))
            return safe(name) ? .handle(name) : nil
        }
        let address = text.has("://") ? text : "https://" + text
        // Queries copied from apps sometimes hold raw characters; without them the rest can still be read.
        guard let url = URLComponents(string: address) ?? URLComponents(string: address.before("?")),
              ["http", "https"].contains(url.scheme?.lowercased() ?? ""), let host = url.host?.lowercased() else { return nil }
        let path = url.path.split(separator: "/").map(String.init)
        if host.isIn("tiktok.com") { return tiktok(host, path) }
        if host.isIn("instagram.com") || host.isIn("instagr.am") { return instagram(path, url.path) }
        if host.isIn("fb.watch") { return path.first.flatMap { shortCode.fits($0) ? .shortLink(.FACEBOOK, url: "https://fb.watch/\($0)/") : nil } }
        if host.isIn("facebook.com") || host.isIn("fb.com") {
            var query: [String: String] = [:]
            for part in (url.percentEncodedQuery ?? "").split(separator: "&") { query[part.before("=")] = part.after("=") ?? "" }
            return facebook(path, query, url.path)
        }
        return nil
    }

    private static func safe(_ segment: String) -> Bool { segment.contains { $0 != "." } }
    private static func number(_ text: String?) -> String? { text.flatMap { digits.fits($0) ? $0 : nil } }

    private static func tiktok(_ host: String, _ path: [String]) -> LinkTarget? {
        guard let first = path.first else { return nil }
        if host == "vm.tiktok.com" || host == "vt.tiktok.com" { return shortCode.fits(first) ? .shortLink(.TIKTOK, url: "https://\(host)/\(first)/") : nil }
        if first == "t", path.count > 1 { return shortCode.fits(path[1]) ? .shortLink(.TIKTOK, url: "https://www.tiktok.com/t/\(path[1])/") : nil }
        let second = path.count > 1 ? path[1] : nil, id = number(path.count > 2 ? path[2] : nil)
        if ttName.fits(first) {
            let user = String(first.dropFirst())
            guard safe(user) else { return nil }
            switch second {
            case "video", "photo": return id.map { tiktokPost(user, $0) }
            case "story": return .story(.TIKTOK, username: user, id: id)
            case "live": return nil
            default: return .profile(.TIKTOK, user)
            }
        }
        // Some short links lead to an address without the name.
        if first == "@" { return second == "video" || second == "photo" ? id.map { tiktokPost(nil, $0) } : nil }
        // m.tiktok.com/v/ID.html, /embed/v2/ID, /embed/ID, /player/v1/ID, /share/video/ID
        if ["v", "embed", "player", "share"].contains(first) { return number(path.last?.before(".html")).map { tiktokPost(nil, $0) } }
        return nil
    }

    /// TikTok serves photo posts under /video/ID too and ignores the name, so one canonical form is enough.
    private static func tiktokPost(_ user: String?, _ id: String) -> LinkTarget {
        .post(.TIKTOK, id: id, username: user, url: "https://www.tiktok.com/@\(user ?? "_")/video/\(id)")
    }

    private static func share(_ platform: Platform, _ path: [String], _ raw: String) -> LinkTarget? {
        let rest = path.dropFirst()
        guard (1...2).contains(rest.count), rest.allSatisfy(shortCode.fits) else { return nil }
        return .shortLink(platform, url: platform.home + "share/" + rest.joined(separator: "/") + (raw.hasSuffix("/") ? "/" : ""))
    }

    private static func instagram(_ path: [String], _ raw: String) -> LinkTarget? {
        guard let name = path.first else { return nil }
        let first = name.lowercased(), second = path.count > 1 ? path[1] : nil, third = path.count > 2 ? path[2] : nil
        switch first {
        case "p", "reel", "reels", "tv": return second == "audio" ? nil : second.flatMap { igPost($0, nil, first) } // "/reels/audio/ID" is a sound
        case "share": return share(.INSTAGRAM, path, raw)
        case "stories":
            guard let second else { return nil }
            if second == "highlights" { return number(third).map { .highlight($0) } }
            return igName.fits(second) && safe(second) ? .story(.INSTAGRAM, username: second, id: number(third)) : nil
        case "s": // a shared highlight: base64 of "highlight:<id>"
            return number(second.flatMap(base64)?.after("highlight:")).map { .highlight($0) }
        default: break
        }
        guard !igReserved.contains(first), igName.fits(name), safe(name) else { return nil }
        if let kind = second?.lowercased(), ["p", "reel", "tv"].contains(kind), let third { return igPost(third, name, kind) }
        return .profile(.INSTAGRAM, name)
    }

    private static func igPost(_ code: String, _ user: String?, _ kind: String) -> LinkTarget? {
        igCode.fits(code) ? .post(.INSTAGRAM, id: code, username: user, url: "https://www.instagram.com/\(kind == "reels" ? "reel" : kind)/\(code)/") : nil
    }

    private static func facebook(_ path: [String], _ query: [String: String], _ raw: String) -> LinkTarget? {
        func post(_ text: String?) -> String? { text.flatMap { fbPost.fits($0) ? $0 : nil } }
        func made(_ id: String, _ user: String?, _ path: String) -> LinkTarget { .post(.FACEBOOK, id: id, username: user, url: "https://www.facebook.com/" + path) }
        func video(_ text: String?, _ user: String? = nil) -> LinkTarget? { number(text).map { made($0, user, "watch/?v=\($0)") } }
        func photo(_ text: String?, _ user: String? = nil) -> LinkTarget? { number(text).map { made($0, user, "photo/?fbid=\($0)") } }
        guard let name = path.first else { return nil }
        let first = name.lowercased(), second = path.count > 1 ? path[1] : nil, third = path.count > 2 ? path[2] : nil
        switch first {
        case "share": return share(.FACEBOOK, path, raw)
        case "reel", "reels": return number(second).map { made($0, nil, "reel/\($0)/") }
        case "watch", "video.php": return video(query["v"])
        case "photo", "photo.php": return photo(query["fbid"])
        case "stories": return number(second).map { .story(.FACEBOOK, username: $0, id: third.flatMap(facebookStoryId)) }
        case "permalink.php", "story.php":
            guard let id = post(query["story_fbid"]), let owner = number(query["id"]) else { return nil }
            return made(id, owner, "permalink.php?story_fbid=\(id)&id=\(owner)")
        case "media": return number(query["set"].map { String($0.dropPrefix("pcb.")) }).map { made($0, nil, "media/set/?set=pcb.\($0)") }
        case "groups":
            guard let group = second, fbName.fits(group), safe(group) else { return nil }
            let id = path.count == 2 ? query["multi_permalinks"]?.before(",") : path.count > 3 && (third == "posts" || third == "permalink") ? path[3] : nil
            return post(id).map { made($0, nil, "groups/\(group)/posts/\($0)/") }
        case "profile.php": return number(query["id"]).map { .profile(.FACEBOOK, $0) }
        case "people": return number(third).map { .profile(.FACEBOOK, $0) }
        default: break
        }
        guard !fbReserved.contains(first), fbName.fits(name), safe(name) else { return nil }
        // /name/posts/some-words/ID, /name/videos/some-words/ID and /name/photos/a.SET/ID all end with the id.
        switch path.count > 2 ? second : nil {
        case "posts": return post(path.last).map { made($0, name, "\(name)/posts/\($0)") }
        case "videos": return video(path.last, name)
        case "photos": return photo(path.last, name)
        default: return .profile(.FACEBOOK, name)
        }
    }

    /// Facebook writes a story's id as base64 of "S:_ISC:number"; the number is enough to tell stories apart.
    static func facebookStoryId(_ raw: String) -> String? { number(raw) ?? number(base64(raw)?.components(separatedBy: ":").last) }

    private static func base64(_ raw: String) -> String? {
        var text = raw.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while text.hasSuffix("=") { text.removeLast() }
        text += String(repeating: "=", count: (4 - text.count % 4) % 4)
        return Data(base64Encoded: text).flatMap { String(data: $0, encoding: .utf8) }
    }
}

private extension String { func isIn(_ domain: String) -> Bool { self == domain || hasSuffix("." + domain) } }
