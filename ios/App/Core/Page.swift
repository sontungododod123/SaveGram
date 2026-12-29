import Foundation

enum ChangeKind: String, Codable, CaseIterable {
    case POST, STORY, HIGHLIGHT, HIGHLIGHT_TITLE, CAPTION, BIO, NAME, PICTURE
    /// "2 bài mới", "tiểu sử mới".
    func words(_ count: Int) -> String {
        switch self {
        case .POST: "\(count) bài mới"
        case .STORY: "\(count) story mới"
        case .HIGHLIGHT: "\(count) highlight mới"
        case .HIGHLIGHT_TITLE: "đổi tên highlight"
        case .CAPTION: "sửa caption"
        case .BIO: "đổi tiểu sử"
        case .NAME: "đổi tên"
        case .PICTURE: "đổi ảnh đại diện"
        }
    }
}

/// Something that is different on a pinned page. `ref` tells the same news apart from other news, so that nothing is told twice.
struct PageChange: Codable, Hashable, Identifiable {
    var platform: Platform
    var username: String
    var kind: ChangeKind
    var ref: String
    /// When the app found it, in milliseconds.
    var at: Int
    var before = ""
    var after = ""
    var picture: String?
    var seen = false
    var id: String { "\(platform.rawValue) \(username.lowercased()) \(kind.rawValue) \(ref)" }

    init(_ page: PinnedPage, _ kind: ChangeKind, _ ref: String, _ at: Int, before: String = "", after: String = "", picture: String? = nil) {
        (platform, username, self.kind, self.ref, self.at, self.before, self.after, self.picture) = (page.platform, page.username, kind, ref, at, before, after, picture)
    }
    private enum CodingKeys: CodingKey { case platform, username, kind, ref, at, before, after, picture, seen }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        platform = try c.decode(Platform.self, forKey: .platform)
        username = try c.decode(String.self, forKey: .username)
        kind = try c.decode(ChangeKind.self, forKey: .kind)
        ref = try c.decode(String.self, forKey: .ref)
        (at, before, after, picture, seen) = (c.get(.at, 0), c.get(.before, ""), c.get(.after, ""), c.get(.picture, nil), c.get(.seen, false))
    }
}

/// A page the person wants to come back to, and what it showed the last time.
struct PinnedPage: Codable, Hashable, Identifiable {
    static let max = 20
    var platform: Platform
    var username: String
    var name: String
    var avatarUrl: String?
    var pinnedAt = Date.now.ms
    /// Ids of the first posts at the last visit, one per line. Nil until the list has been seen.
    var seen: String?
    /// When the latest of them was published, in seconds. 0 where the platform does not tell.
    var newest = 0
    /// Posts the last check found that nobody has looked at yet.
    var fresh = 0
    /// Ids of the stories somebody has looked at. They are gone after a day, so only those of the last look are kept.
    var stories: String?
    var freshStories = 0
    var newestStory = 0
    /// When the page was looked at last without being opened, in milliseconds.
    var checkedAt = 0
    /// What the page said about itself. Nil until it was seen.
    var bio: String?
    /// The highlights, one per line: id, space, title.
    var highlights: String?
    /// Captions of the first posts by their ids, as JSON.
    var captions: String?
    var id: String { "\(platform.rawValue) \(username.lowercased())" }

    init(_ username: String, _ profile: Profile) { (platform, self.username, name, avatarUrl) = (profile.platform, username, profile.name, profile.avatar) }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        platform = try c.decode(Platform.self, forKey: .platform)
        username = try c.decode(String.self, forKey: .username)
        (name, avatarUrl, pinnedAt, seen, newest) = (c.get(.name, ""), c.get(.avatarUrl, nil), c.get(.pinnedAt, 0), c.get(.seen, nil), c.get(.newest, 0))
        (fresh, stories, freshStories, newestStory) = (c.get(.fresh, 0), c.get(.stories, nil), c.get(.freshStories, 0), c.get(.newestStory, 0))
        (checkedAt, bio, highlights, captions) = (c.get(.checkedAt, 0), c.get(.bio, nil), c.get(.highlights, nil), c.get(.captions, nil))
    }

    func isOf(_ platform: Platform, _ username: String) -> Bool { platform == self.platform && username.lowercased() == self.username.lowercased() }

    /// Those of `posts`, the start of the list, that were not there at the last visit.
    func new(in posts: [MediaPost]) -> [MediaPost] {
        guard let seen else { return [] }
        let known = Set(seen.split(separator: "\n").map(String.init))
        // Dates come first: old posts can be stuck to the top of a page, and deleted ones make older posts move up.
        if posts.contains(where: { $0.takenAt > 0 }) { return posts.filter { $0.takenAt > newest && !known.contains($0.id) } }
        return Array(posts.prefix { !known.contains($0.id) })
    }

    mutating func visited(_ posts: [MediaPost]) {
        // An empty answer is more often a hiccup than an empty page, and would make everything look new the next time.
        if !posts.isEmpty { seen = posts.prefix(50).map(\.id).joined(separator: "\n") }
        newest = Swift.max(newest, posts.map(\.takenAt).max() ?? 0)
        fresh = 0
    }

    private var knownStories: Set<String> { Set((stories ?? "").split(separator: "\n").map(String.init)) }
    func newStories(_ all: [MediaPost]) -> [MediaPost] { let known = knownStories; return all.filter { !known.contains($0.id) } }
    mutating func visitedStories(_ all: [MediaPost]) {
        stories = all.map(\.id).joined(separator: "\n")
        freshStories = 0
        newestStory = Swift.max(newestStory, all.map(\.takenAt).max() ?? 0)
    }

    /// Which stories `person` has that nobody has looked at. Where only the time of the latest is known, that one counts.
    func newStories(of person: Person) -> [String] {
        let known = knownStories
        return person.storyIds.isEmpty ? (person.storyAt > newestStory ? ["\(person.storyAt)"] : []) : person.storyIds.filter { !known.contains($0) }
    }

    /// What the page says differently from the last time. Something that is empty now is not told: an answer without it is more often incomplete
    /// than the truth. The same goes for whatever was not known before.
    func changes(to profile: Profile, _ posts: [MediaPost], _ now: [Highlight]?, at: Int) -> [PageChange] {
        var found: [PageChange] = []
        func words(_ kind: ChangeKind, _ before: String?, _ after: String, _ ref: String = "", _ picture: String? = nil) {
            let old = (before ?? "").trimmingCharacters(in: .whitespacesAndNewlines), new = after.trimmingCharacters(in: .whitespacesAndNewlines)
            // The same step back and forth is told once: two sources of a page may spell something differently.
            if !old.isEmpty, !new.isEmpty, old != new { found.append(PageChange(self, kind, "\(ref)\(Self.hash(old))>\(Self.hash(new))", at, before: old, after: new, picture: picture)) }
        }
        words(.NAME, name, profile.name)
        words(.BIO, bio, profile.bio)
        if let picture = Self.pictureKey(profile.avatar), let old = Self.pictureKey(avatarUrl), old != picture { found.append(PageChange(self, .PICTURE, picture, at, picture: profile.avatar)) }
        let texts = captions.flatMap { try? JSONDecoder().decode([String: String].self, from: Data($0.utf8)) } ?? [:]
        for post in posts { words(.CAPTION, texts[post.id], post.caption, post.id + " ", post.thumbnail) }
        guard let highlights, let now else { return found }
        let known = Dictionary(highlights.split(separator: "\n").map { ($0.before(" "), $0.after(" ") ?? "") }) { $1 }
        // New ones come first. When one is deleted, an old one may move up into the part of the list that is told.
        for one in now.prefix(while: { known[$0.id] == nil }) { found.append(PageChange(self, .HIGHLIGHT, one.id, at, after: one.title, picture: one.cover)) }
        for one in now { words(.HIGHLIGHT_TITLE, known[one.id], Self.oneLine(one.title), one.id + " ", one.cover) }
        return found
    }

    /// Remembers what `changes` compares with.
    mutating func note(_ profile: Profile, _ posts: [MediaPost], _ now: [Highlight]?) {
        if !profile.name.isEmpty { name = profile.name }
        avatarUrl = profile.avatar ?? avatarUrl
        bio = profile.bio.isEmpty ? bio ?? "" : profile.bio
        if let now { highlights = now.isEmpty ? highlights ?? "" : now.map { "\($0.id) \(Self.oneLine($0.title))" }.joined(separator: "\n") }
        if !posts.isEmpty, let data = try? JSONEncoder().encode(Dictionary(posts.prefix(12).map { ($0.id, $0.caption) }) { $1 }) { captions = String(decoding: data, as: UTF8.self) }
    }

    private static func oneLine(_ text: String) -> String { text.replacingOccurrences(of: "\n", with: " ").trimmingCharacters(in: .whitespaces) }
    /// The same on every start, unlike Swift's own.
    private static func hash(_ text: String) -> Int32 { text.utf16.reduce(0) { $0 &* 31 &+ Int32($1) } }
    /// The address of a picture is a new one every time, but the name of the file in it stays.
    private static func pictureKey(_ url: String?) -> String? {
        let name = url?.before("?").components(separatedBy: "/").last?.before("~")
        return name?.isEmpty == false ? name : nil
    }
}
