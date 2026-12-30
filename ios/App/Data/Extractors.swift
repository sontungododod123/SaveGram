import Foundation

/// Turns links into downloadable media. When a platform changes its pages, its implementation is the only file to fix. Problems are `AppError`s.
@MainActor protocol Extractor: AnyObject {
    func extract(_ target: LinkTarget) async throws -> [MediaPost]
    /// `glimpse` gets what is known early, while more is still being asked for.
    func profile(_ username: String, glimpse: @escaping (Profile) -> Void) async throws -> Profile
    func page(_ profile: Profile, _ tab: ProfileTab, _ cursor: String?) async throws -> MediaPage
    func highlights(_ profile: Profile) async throws -> [Highlight]
    /// The highlights if they cost no further request, nil otherwise.
    func highlightsAtHand(_ profile: Profile) async throws -> [Highlight]?
    /// The profile picture in the best size available.
    func avatar(_ profile: Profile) async throws -> MediaItem?
}

extension Profile {
    func avatarItem(_ variants: [Variant]) -> MediaItem {
        let url = platform == .TIKTOK ? "https://www.tiktok.com/@\(username)" : platform.home + username + (platform == .INSTAGRAM ? "/" : "")
        return MediaItem(platform: platform, postId: "avatar_\(id)", index: 0, username: username, type: .IMAGE, variants: variants, sourceURL: url, thumbnail: avatar)
    }
}

// MARK: - TikTok

@MainActor final class TikTok: Extractor {
    private let http: Http, web: WebHost, gate: Gate
    init(_ http: Http, _ web: WebHost, _ gate: Gate) { (self.http, self.web, self.gate) = (http, web, gate) }

    func extract(_ target: LinkTarget) async throws -> [MediaPost] {
        switch target {
        case .post(_, _, _, let url):
            let scope = try await scope(url)
            return [try TikTokParser.videoPage(scope)]
        case .story(_, let username, let id):
            let all = try await stories(username), one = all.filter { $0.id == id }
            if all.isEmpty { throw AppError(.DELETED, "no story") }
            return one.isEmpty ? all : one
        default: throw AppError(.BAD_LINK)
        }
    }

    /// Plain HTTP first because it is fast; the browser engine when TikTok wants to see one.
    private func scope(_ url: String) async throws -> JSON? {
        try await gate.wait(.TIKTOK)
        let answer = try await http.get(url, member: true)
        if answer.code == 429 { throw gate.block(.TIKTOK, .RATE_LIMITED) }
        if let scope = try await off({ TikTokParser.scope(TikTokParser.embedded(answer.text)) }) { return scope }
        AppLog.d("tiktok", "HTTP \(answer.code) without data, opening the page")
        let data = try await web.readData(url)
        return try await off { TikTokParser.scope(data) }
    }

    private func url(_ username: String) -> String { "https://www.tiktok.com/@\(username)" }

    func profile(_ username: String, glimpse: @escaping (Profile) -> Void) async throws -> Profile {
        try await gate.wait(.TIKTOK)
        let data = try await web.openFeed(url(username))
        return try await off { try TikTokParser.profilePage(TikTokParser.scope(data)) }
    }

    func page(_ profile: Profile, _ tab: ProfileTab, _ cursor: String?) async throws -> MediaPage {
        if profile.isPrivate { throw AppError(.PRIVATE) }
        if tab == .story { return MediaPage(posts: try await stories(profile.username)) }
        if tab != .posts || profile.posts == 0 { return MediaPage(posts: []) }
        let url = url(profile.username)
        try await gate.wait(.TIKTOK, Gate.profilePage)
        // Another screen may have replaced the page, or it was closed for lack of use. It then starts with the first list again, which is
        // known already, and the next calls scroll on from there.
        let open = web.isFeedOpen(url)
        if !open { _ = try await web.openFeed(url) }
        let body = try await web.nextList(url, scroll: open && cursor != nil)
        return try await off { try TikTokParser.listPage(JSON.object(body)) }
    }

    func highlights(_ profile: Profile) async throws -> [Highlight] { [] }
    func highlightsAtHand(_ profile: Profile) async throws -> [Highlight]? { nil }
    func avatar(_ profile: Profile) async throws -> MediaItem? { profile.avatar.map { profile.avatarItem([Variant(url: $0)]) } }

    private func stories(_ username: String) async throws -> [MediaPost] {
        try await gate.wait(.TIKTOK, Gate.profilePage)
        guard let body = try await web.readStories(url(username)) else { return [] }
        return try await off { try TikTokParser.listPage(JSON.object(body)).posts }
    }
}

// MARK: - Instagram

@MainActor final class Instagram: Extractor {
    private let http: Http, web: WebHost, gate: Gate, accounts: Accounts, jar: Jar, settings: Settings
    init(_ http: Http, _ web: WebHost, _ gate: Gate, _ accounts: Accounts, _ jar: Jar, _ settings: Settings) {
        (self.http, self.web, self.gate, self.accounts, self.jar, self.settings) = (http, web, gate, accounts, jar, settings)
    }

    /// What came along with a profile, so that showing it takes no further request. `hidden`: guests see nothing of it.
    private struct Seen { var posts: MediaPage; var highlights: [Highlight]?; var hidden: Bool }
    private struct Kept<T> { var at = Date.now; var value: T; var fresh: Bool { (0...600).contains(-at.timeIntervalSinceNow) } }
    private var seen: [String: Seen] = [:]
    private var lastTray: (whose: String, tray: Kept<[Person]>)?
    /// Stories that came along with those of somebody else.
    private var neighbours: [String: Kept<[MediaPost]>] = [:]
    /// Lists of people by what was asked. Coming back to them costs no request.
    private var lists: [String: Kept<PeoplePage>] = [:]

    private var account: Account? { accounts.active(.INSTAGRAM) }
    private var home: String { Platform.INSTAGRAM.home }

    func extract(_ target: LinkTarget) async throws -> [MediaPost] {
        let found: [MediaPost]
        switch target {
        case .post(_, let code, _, _): found = [try await post(code)]
        case .story(_, let username, let id):
            let profile = try await profile(username) { _ in }
            try requirePublic(profile)
            let all = try await reels("stories/\(profile.username)/") { InstagramParser.reels($0, username: profile.username) }, one = all.filter { $0.id == id }
            found = one.isEmpty ? all : one
        case .highlight(let id): found = try await reels("stories/highlights/\(id)/") { InstagramParser.reels($0, highlight: id) }
        default: throw AppError(.BAD_LINK)
        }
        if found.isEmpty { throw AppError(.DELETED) }
        return found
    }

    /// The public page comes first: it needs no account, so it cannot get one blocked. The address that returns a post as JSON is being shut
    /// down and then answers with the home page, hence the page again, this time as the logged-in person.
    private func post(_ code: String) async throws -> MediaPost {
        let path = "p/\(code)/"
        if let html = try await guestPage(path), let item = try await off({ InstagramParser.embeddedPost(html, code) }), !InstagramParser.isPrivate(item), let post = try read(item) { return post }
        // Guests see the same empty page for deleted and for restricted posts; logging in tells them apart.
        try requireAccount()
        do {
            if let item = try await call("api/v1/media/\(InstagramParser.mediaId(code))/info/").list("items").first, let post = try read(item) { return post }
        } catch let error as AppError where error.kind == .PARSE {}
        let page = try await fetch(path, Http.page).text
        guard let item = try await off({ InstagramParser.embeddedPost(page, code) }), let post = try read(item) else { throw AppError(.PARSE, "no post data") }
        return post
    }

    private func read(_ item: JSON) throws -> MediaPost? {
        let post = InstagramParser.post(item).flatMap { $0.items.allSatisfy { !$0.variants.isEmpty } ? $0 : nil }
        // Instagram hands the files of a private account to its followers only.
        if InstagramParser.isPrivate(item), item.str("user", "pk") != account?.userId, post == nil || InstagramParser.follows(item.at("user")) == false { throw AppError(.PRIVATE) }
        return post
    }

    /// Nil when Instagram does not want to show the page to a guest; that says nothing about the account in use.
    private func guestPage(_ path: String) async throws -> String? {
        try await gate.wait(.INSTAGRAM, guest: true)
        let answer = try await http.get(home + path, member: false)
        return answer.ok ? answer.text : nil
    }

    /// The public page first, as with posts. The addresses that return a profile as JSON answer 429 at once, so they are not used.
    func profile(_ username: String, glimpse: @escaping (Profile) -> Void) async throws -> Profile {
        let html = try await guestPage("\(username)/")
        let page = try await off { InstagramParser.profilePage(html) }
        if let page {
            if seen.count > 20 { seen = [:] }
            seen[page.profile.id] = Seen(posts: page.posts, highlights: page.profile.isPrivate ? nil : page.highlights, hidden: page.profile.isPrivate)
            if page.profile.id == account?.userId { return open(page.profile) }
            if !page.profile.isPrivate || account == nil { return page.profile }
            // Only the logged-in page tells whether this person follows a private account, and it does so once it runs in a browser. It brings
            // the posts along, so it stays open for them.
            glimpse(page.profile)
        } else { try requireAccount() }
        var member: JSON?
        if page == nil { member = try await self.member(username, .account) } else {
            do {
                let body = try await watch("\(username)/", InstagramParser.member, scroll: false, keep: InstagramParser.postLists + InstagramParser.highlightLists)
                member = try await off { InstagramParser.member(body, username) }
            } catch let error as AppError where error.kind == .PARSE {}
        }
        guard let profile = page?.profile ?? InstagramParser.profile(member) else { throw AppError(.DELETED, "no such user") }
        let follows = InstagramParser.follows(member)
        if profile.isPrivate { AppLog.d("instagram", "private account, followed: \(follows.map(String.init) ?? "not told")") }
        // Where the page does not tell, the list of posts will: Instagram leaves it empty for strangers, see `page`.
        if follows != false || profile.id == account?.userId { return open(profile) }
        web.leave()
        return profile
    }

    private func open(_ profile: Profile) -> Profile { var profile = profile; profile.isPrivate = false; return profile }

    /// What the profile page tells the logged-in person about `username`.
    private func member(_ username: String, _ area: Gate.Area) async throws -> JSON? {
        let text = try await fetch("\(username)/", Http.page, Gate.profilePage, area).text
        if let found = try await off({ InstagramParser.member(text, username) }) { return found }
        let body = try await watch("\(username)/", InstagramParser.member, scroll: false, area)
        return try await off { InstagramParser.member(body, username) }
    }

    func page(_ profile: Profile, _ tab: ProfileTab, _ cursor: String?) async throws -> MediaPage {
        try requirePublic(profile)
        let known = seen[profile.id]
        if tab == .posts, cursor == nil, let known, !known.posts.posts.isEmpty { return known.posts }
        let hidden = known?.hidden == true
        if tab == .reels, cursor == nil, !hidden, let html = try await guestPage("\(profile.username)/reels/"),
           let page = try await off({ InstagramParser.reelsTab(html, profile.username) }) { return page }
        if hidden || tab == .story || profile.id == account?.userId { try requireLogin() } else { try requireAccount() }
        switch tab {
        case .posts:
            let page = try await scrolled("\(profile.username)/", InstagramParser.postLists, profile)
            if hidden, cursor == nil, page.posts.isEmpty, profile.posts != 0 { throw AppError(.PRIVATE, "empty list") }
            return page
        case .reels: return try await scrolled("\(profile.username)/reels/", InstagramParser.reelLists, profile)
        case .story: return MediaPage(posts: try await reels("stories/\(profile.username)/") { InstagramParser.reels($0, username: profile.username) })
        case .highlights: return MediaPage(posts: [])
        }
    }

    private func scrolled(_ path: String, _ lists: [String], _ profile: Profile) async throws -> MediaPage {
        let body = try await watch(path, lists, scroll: true, .lists)
        guard let page = try await off({ InstagramParser.listPage(body, lists, profile.username) }) else { throw AppError(.PARSE, "no list") }
        return page
    }

    /// Opens the page in the browser engine, as the logged-in person, and returns what it received under one of `keys`.
    private func watch(_ path: String, _ keys: [String], scroll: Bool, _ area: Gate.Area = .account, keep: [String] = []) async throws -> String {
        let url = home + path
        if !web.holds(url, keys) { try await gate.wait(.INSTAGRAM, Gate.profilePage, area: area) }
        do { return try await web.readPage(url, keys, scroll: scroll, keep: keep) } catch let error as AppError {
            if error.kind == .RATE_LIMITED || error.kind == .CHECKPOINT { throw gate.block(.INSTAGRAM, error.kind, area) }
            throw error.kind == .LOGIN_REQUIRED && account != nil ? loggedOut() : error
        }
    }

    /// Stories and highlights come inside their own web page. The page is merely read: nothing is played, so nobody is reported as a viewer.
    private func reels(_ path: String, _ read: @escaping (String) -> [MediaPost]?) async throws -> [MediaPost] {
        try requireLogin()
        let page = try await fetch(path, Http.page, Gate.profilePage)
        if let found = try await off({ read(page.text) }) { return found }
        // Whoever has no story is shown with their profile instead.
        if !page.path.hasPrefix("/stories/") { return [] }
        AppLog.d("instagram", "story page without data, opening it")
        let body = try await watch(path, InstagramParser.storyLists, scroll: false)
        guard let found = try await off({ read(body) }) else { throw AppError(.PARSE, "no reels") }
        return found
    }

    func highlights(_ profile: Profile) async throws -> [Highlight] {
        try requirePublic(profile)
        if let known = seen[profile.id]?.highlights { return known }
        try requireLogin()
        let body = try await watch("\(profile.username)/", InstagramParser.highlightLists, scroll: false)
        guard let found = try await off({ InstagramParser.highlights(body) }) else { throw AppError(.PARSE, "no highlights") }
        return found
    }

    func highlightsAtHand(_ profile: Profile) async throws -> [Highlight]? {
        if let known = seen[profile.id]?.highlights { return known }
        guard web.holds("\(home)\(profile.username)/", InstagramParser.highlightLists) else { return nil }
        do { return try await highlights(profile) } catch let error as AppError where error.kind == .PARSE { return nil }
    }

    func avatar(_ profile: Profile) async throws -> MediaItem? {
        var full: String?
        if account != nil, !settings.now.guestOnly {
            do { full = InstagramParser.avatar(try await member(profile.username, .avatar)) } catch let error as AppError where error.kind != .CHECKPOINT {
                AppLog.d("instagram", "only the small avatar: \(error.kind.rawValue)")
            }
        }
        return (full ?? profile.avatar).map { profile.avatarItem([Variant(url: $0)]) }
    }

    // MARK: Browsing

    /// Everybody with a story. One answer names them all, which spares looking at each. It comes with the home page, which stays open for the posts.
    func tray(fresh: Bool) async throws -> [Person] {
        try requireLogin()
        let me = account?.userId ?? ""
        if !fresh, let lastTray, lastTray.whose == me, lastTray.tray.fresh { return lastTray.tray.value }
        let body = try await watch("", InstagramParser.trayLists, scroll: false, keep: InstagramParser.homeLists)
        guard let people = try await off({ InstagramParser.tray(body) }) else { throw AppError(.PARSE, "no tray") }
        lastTray = (me, Kept(value: people))
        return people
    }

    func stories(_ username: String) async throws -> [MediaPost] {
        #if DEBUG
        if Demo.on { return Demo.stories(username) }
        #endif
        if let near = neighbours[username.lowercased()], near.fresh { return near.value }
        let all = try await reels("stories/\(username)/") { InstagramParser.reels($0) }
        neighbours = neighbours.filter { $0.value.fresh }
        for (name, posts) in Dictionary(grouping: all, by: \.username) { neighbours[name.lowercased()] = Kept(value: posts) }
        return all.filter { $0.username.lowercased() == username.lowercased() }
    }

    func feed(more: Bool) async throws -> MediaPage {
        try requireLogin()
        for round in 0..<3 {
            let body = try await watch("", InstagramParser.homeLists, scroll: more || round > 0, keep: InstagramParser.trayLists)
            let posts = try await off { InstagramParser.timeline(body) }
            if !posts.isEmpty { return MediaPage(posts: posts, next: InstagramParser.scroll) } // an answer may hold nothing but advertisements
        }
        return MediaPage(posts: [])
    }

    func people(followers: Bool, query: String, cursor: String?) async throws -> PeoplePage {
        try requireLogin()
        guard let me = account?.userId else { throw AppError(.LOGIN_REQUIRED) }
        let key = "\(me) \(followers) \(cursor ?? "") \(query)"
        if let known = lists[key], known.fresh { return known.value }
        var parts = URLComponents()
        parts.queryItems = [.init(name: "count", value: "50"), cursor.map { .init(name: "max_id", value: $0) }, query.isEmpty ? nil : .init(name: "query", value: query),
                            .init(name: "search_surface", value: "follow_list_page")].compactMap { $0 }
        let answer = try await call("api/v1/friendships/\(me)/\(followers ? "followers" : "following")/?\(parts.percentEncodedQuery ?? "")", Gate.profilePage, .people)
        guard let page = InstagramParser.people(answer) else { throw AppError(.PARSE, "no list of people") }
        lists = lists.filter { $0.value.fresh }
        lists[key] = Kept(value: page)
        return page
    }

    /// Nothing of one account may be shown to the next.
    func forget() { (seen, lastTray, neighbours, lists) = ([:], nil, [:], [:]) }

    // MARK: Requests

    private func loggedOut() -> AppError { accounts.expire(.INSTAGRAM); return AppError(.LOGGED_OUT) }
    private func requireLogin() throws { if account == nil { throw AppError(.LOGIN_REQUIRED) } }
    /// For content that is public as a rule: the person may have decided that the account stays out of it.
    private func requireAccount() throws { try requireLogin(); if settings.now.guestOnly { throw AppError(.ACCOUNT_OFF) } }
    private func requirePublic(_ profile: Profile) throws { if profile.isPrivate { throw AppError(.PRIVATE) } }

    private func call(_ path: String, _ gap: ClosedRange<Double> = Gate.normal, _ area: Gate.Area = .account) async throws -> JSON {
        // Without these Instagram takes the request for the opening of a page: it answers 200 with its home page.
        let answer = try await fetch(path, [
            "X-IG-App-ID": "936619743392459", "X-Requested-With": "XMLHttpRequest", "X-CSRFToken": jar.all(.INSTAGRAM)["csrftoken"] ?? "", "Accept": "*/*",
            "X-ASBD-ID": "359341", "X-IG-WWW-Claim": "0", "Sec-Fetch-Site": "same-origin", "Sec-Fetch-Mode": "cors", "Sec-Fetch-Dest": "empty",
        ], gap, area)
        guard let json = answer.json else {
            AppLog.d("instagram", "\(answer.path): a page of \(answer.text.count) characters instead of JSON")
            throw AppError(.PARSE, "not JSON")
        }
        return json
    }

    /// `path` of the answer is where redirects ended.
    private func fetch(_ path: String, _ headers: [String: String], _ gap: ClosedRange<Double> = Gate.normal, _ area: Gate.Area = .account) async throws -> (text: String, json: JSON?, path: String) {
        try await gate.wait(.INSTAGRAM, gap, area: area)
        let answer = try await http.get(home + path, headers: headers, member: true)
        let json = answer.text.first == "{" ? try await off { JSON.object(answer.text) } : nil
        let end = answer.url?.path(percentEncoded: false) ?? ""
        if let problem = problem(answer.code, end, json) {
            let message = json?.str("message") ?? ""
            AppLog.d("instagram", "\(end): HTTP \(answer.code) \(message) -> \(problem.rawValue)")
            if problem == .RATE_LIMITED || problem == .CHECKPOINT { throw gate.block(.INSTAGRAM, problem, area) }
            // With a session that is still good, Instagram neither leads to the login page nor names this reason.
            if account != nil, end.has("/accounts/login") || message.has("login_required") { throw loggedOut() }
            throw AppError(problem, "HTTP \(answer.code)")
        }
        return (answer.text, json, end)
    }

    private func problem(_ code: Int, _ path: String, _ json: JSON?) -> ErrorKind? {
        let message = json?.str("message") ?? ""
        if message.has("checkpoint") || message.has("challenge") || path.has("/challenge/") || path.has("/checkpoint/") { return .CHECKPOINT }
        if json?.bool("require_login") == true || message.has("login_required") || path.has("/accounts/login") { return .LOGIN_REQUIRED }
        // Instagram throttles guests so hard that waiting does not help, while logging in does.
        if code == 429 || message.has("few minutes") || message.has("feedback_required") { return account != nil ? .RATE_LIMITED : .LOGIN_REQUIRED }
        switch code {
        case 401, 403: return .LOGIN_REQUIRED
        case 400, 404: return .DELETED
        case 500...: return .NETWORK
        default: return nil
        }
    }
}

// MARK: - Facebook

/// Reads the pages facebook.com shows in a browser: as a guest first, which cannot get an account blocked, and as the logged-in person only for
/// what guests do not get.
@MainActor final class Facebook: Extractor {
    private let http: Http, web: WebHost, gate: Gate, accounts: Accounts, settings: Settings
    init(_ http: Http, _ web: WebHost, _ gate: Gate, _ accounts: Accounts, _ settings: Settings) {
        (self.http, self.web, self.gate, self.accounts, self.settings) = (http, web, gate, accounts, settings)
    }
    /// What came along with the last few profiles, by their ids.
    private var seen: [String: FacebookParser.ProfilePage] = [:]
    private var home: String { Platform.FACEBOOK.home }
    private struct Link { var id: String; var username: String?; var url: String }

    func extract(_ target: LinkTarget) async throws -> [MediaPost] {
        let found: [MediaPost]
        switch target {
        case .post(_, let id, let username, let url): found = [try await post(Link(id: id, username: username, url: url))]
        case .story(_, let bucket, let id):
            guard let all = try await stories(bucket, nil) else { throw AppError(.PARSE, "no such tray") }
            found = all.filter { id == nil || $0.id == id }
        default: throw AppError(.BAD_LINK)
        }
        if found.isEmpty { throw AppError(.DELETED) }
        return found
    }

    private func post(_ link: Link) async throws -> MediaPost {
        if link.url.has("set=pcb.") { return try await album(link) }
        var found = try await read(guestPage(path(link.url)), link)
        if found == nil { found = try await read(memberPage(path(link.url)), link) }
        guard let found else { throw AppError(.PARSE, "no post data") }
        guard found.count > found.post.items.count, let album = found.album else { return found.post }
        // The page of a large post shows its first few files; the rest is in its album, one page per file.
        var more: [MediaPost] = []
        for link in try await files(album).dropFirst(found.post.items.count) { if let file = try await file(link) { more.append(file) } }
        return FacebookParser.extend(found.post, more)
    }

    private func read(_ html: String?, _ link: Link) async throws -> FacebookParser.Found? {
        try await off { FacebookParser.post(html, id: link.id, username: link.username, url: link.url) }
    }

    private func album(_ link: Link) async throws -> MediaPost {
        var all: [MediaPost] = []
        for one in try await files("pcb." + link.id) { if let file = try await file(one) { all.append(file) } }
        guard var first = all.first else { throw AppError(.PARSE, "empty album") }
        (first.id, first.sourceURL, first.items) = (link.id, link.url, [])
        return FacebookParser.extend(first, all)
    }

    private func files(_ album: String) async throws -> [Link] {
        let path = "media/set/?set=\(album)"
        var links = FacebookParser.album(try await guestPage(path))
        if links.isEmpty { links = FacebookParser.album(try await memberPage(path)) }
        return links.compactMap { if case .post(.FACEBOOK, let id, let username, let url)? = LinkParser.parse($0) { Link(id: id, username: username, url: url) } else { nil } }
    }

    /// One file of an album. A file that has been taken out since must not spoil the others.
    private func file(_ link: Link) async throws -> MediaPost? {
        if let found = try await read(guestPage(path(link.url)), link) { return found.post }
        do { return try await read(memberPage(path(link.url)), link)?.post } catch let error as AppError where error.kind == .DELETED { return nil }
    }

    func profile(_ username: String, glimpse: @escaping (Profile) -> Void) async throws -> Profile {
        let path = "\(username)/photos", guest = try await guestPage(path)
        var page = try await off { FacebookParser.profilePage(guest) }
        if page == nil { let html = try await memberPage(path); page = try await off { FacebookParser.profilePage(html) } }
        guard let page else { throw AppError(.PARSE, "no profile data") }
        if seen.count > 20 { seen = [:] }
        seen[page.profile.id] = page
        return page.profile
    }

    func page(_ profile: Profile, _ tab: ProfileTab, _ cursor: String?) async throws -> MediaPage {
        let user = profile.username
        if tab == .story {
            guard let bucket = profile.storyId else { return MediaPage(posts: []) }
            return MediaPage(posts: try await stories(bucket, user) ?? [])
        }
        if cursor == nil {
            var first = tab == .posts ? seen[profile.id]?.photos : nil
            if tab != .posts, let html = try await guestPage("\(user)/videos") { first = try await off { FacebookParser.list(html, "videos", user) } }
            if let first, !first.posts.isEmpty { return first }
        }
        try requireAccount()
        let path = cursor ?? (tab == .posts ? "photos" : "reels")
        let body = try await limited { try await self.web.readPage("\(self.home)\(user)/\(path)", FacebookParser.lists, scroll: true) }
        guard let page = try await off({ FacebookParser.list(body, path, user) }) else { throw AppError(.PARSE, "no list") }
        return page
    }

    func highlights(_ profile: Profile) async throws -> [Highlight] {
        try requireLogin()
        return FacebookParser.highlights(try await limited { try await self.web.readHighlights(self.home + profile.username) })
    }
    func highlightsAtHand(_ profile: Profile) async throws -> [Highlight]? { nil }

    func avatar(_ profile: Profile) async throws -> MediaItem? {
        if let photo = seen[profile.id]?.photo, let file = try await file(Link(id: photo, username: profile.username, url: "\(home)photo/?fbid=\(photo)")), let variants = file.items.first?.variants {
            return profile.avatarItem(variants)
        }
        return profile.avatar.map { profile.avatarItem([Variant(url: $0)]) }
    }

    /// The page itself mostly brings the trays of friends and loads any other one later, so the browser has to open it. It is closed as soon as
    /// the stories have arrived, before they play.
    private func stories(_ bucket: String, _ username: String?) async throws -> [MediaPost]? {
        try requireLogin()
        let path = "stories/\(bucket)/"
        let read: (String) -> [MediaPost]? = { page in
            let found = FacebookParser.stories(page, bucket, username)
            if found == nil { for line in FacebookParser.describeTrays(page, bucket) { AppLog.d("facebook", line) } }
            return found
        }
        let html = try await page(path)
        if let found = try await off({ read(html) }) { return found }
        return try await limited { try await self.web.readUntil(self.home + path, FacebookParser.storyLists, read) }
    }

    func forget() { seen = [:] }

    private func path(_ url: String) -> String { String(url.dropPrefix(home)) }

    /// Nil when Facebook does not want to show the page to a guest.
    private func guestPage(_ path: String) async throws -> String? {
        try await gate.wait(.FACEBOOK, guest: true)
        let answer = try await http.get(home + path, member: false)
        return answer.ok ? answer.text : nil
    }

    /// A page as the logged-in person sees it, for content that is public as a rule.
    private func memberPage(_ path: String) async throws -> String {
        try requireAccount()
        let html = try await page(path)
        if FacebookParser.isMissing(html) { throw AppError(.DELETED, "not available") }
        return html
    }

    private func page(_ path: String) async throws -> String {
        try await gate.wait(.FACEBOOK, Gate.profilePage)
        let answer = try await http.get(home + path, member: true), end = answer.url?.path(percentEncoded: false) ?? ""
        let problem: ErrorKind
        if end.hasPrefix("/checkpoint") { problem = .CHECKPOINT } else if end.hasPrefix("/login") { problem = .LOGGED_OUT }
        else if answer.code == 429 || answer.text.has("Temporarily Blocked") { problem = .RATE_LIMITED } else if answer.code == 404 { problem = .DELETED }
        else if answer.code >= 500 { problem = .NETWORK } else { return answer.text }
        AppLog.d("facebook", "\(end): HTTP \(answer.code) -> \(problem.rawValue)")
        if problem == .LOGGED_OUT { accounts.expire(.FACEBOOK) }
        throw problem == .RATE_LIMITED || problem == .CHECKPOINT ? gate.block(.FACEBOOK, problem) : AppError(problem, "HTTP \(answer.code)")
    }

    private func limited<T>(_ read: () async throws -> T) async throws -> T {
        try await gate.wait(.FACEBOOK, Gate.profilePage)
        do { return try await read() } catch let error as AppError {
            if error.kind == .RATE_LIMITED || error.kind == .CHECKPOINT { throw gate.block(.FACEBOOK, error.kind) }
            guard error.kind == .LOGIN_REQUIRED else { throw error }
            accounts.expire(.FACEBOOK)
            throw AppError(.LOGGED_OUT)
        }
    }

    private func requireLogin() throws { if accounts.active(.FACEBOOK) == nil { throw AppError(.LOGIN_REQUIRED) } }
    private func requireAccount() throws { try requireLogin(); if settings.now.guestOnly { throw AppError(.ACCOUNT_OFF) } }
}

// MARK: - All of them

@MainActor final class Media {
    private let http: Http, gate: Gate, web: WebHost, accounts: Accounts, jar: Jar
    let instagram: Instagram
    private let tiktok: TikTok, facebook: Facebook

    init(_ http: Http, _ web: WebHost, _ gate: Gate, _ accounts: Accounts, _ jar: Jar, _ settings: Settings) {
        (self.http, self.gate, self.web, self.accounts, self.jar) = (http, gate, web, accounts, jar)
        tiktok = TikTok(http, web, gate)
        instagram = Instagram(http, web, gate, accounts, jar, settings)
        facebook = Facebook(http, web, gate, accounts, settings)
    }

    func of(_ platform: Platform) -> any Extractor {
        #if DEBUG
        if Demo.on { return Demo.Stand(platform) }
        #endif
        return switch platform { case .TIKTOK: tiktok; case .INSTAGRAM: instagram; case .FACEBOOK: facebook }
    }

    /// Follows short links until something is known about the target.
    func resolve(_ input: String) async throws -> LinkTarget {
        guard var target = LinkParser.parse(input) else { throw AppError(.BAD_LINK) }
        for _ in 0..<5 {
            guard case .shortLink(let platform, let url) = target else { return target }
            try await gate.wait(platform)
            let answer = try await http.get(url, member: false, redirects: false)
            guard let raw = answer.headers["Location"] as? String, let place = URL(string: raw, relativeTo: answer.url)?.absoluteString else { throw AppError(.BAD_LINK, "no redirect") }
            if place.has("/accounts/login") || place.has("facebook.com/login") { throw AppError(.LOGIN_REQUIRED) }
            // The parser only knows the hosts of the platforms, so a redirect cannot lead anywhere else.
            guard let next = LinkParser.parse(place) else { throw AppError(.BAD_LINK, "unknown redirect") }
            target = next
        }
        throw AppError(.BAD_LINK, "too many redirects")
    }

    func extract(_ target: LinkTarget) async throws -> [MediaPost] {
        switch target {
        case .post(let platform, _, _, _), .story(let platform, _, _): return try await of(platform).extract(target)
        case .highlight: return try await instagram.extract(target)
        default: throw AppError(.BAD_LINK)
        }
    }

    // MARK: Accounts

    /// Takes the session over once the login page has one. The password never comes by here.
    func capture(_ platform: Platform, _ cookies: [HTTPCookie]) async throws -> Bool {
        let mine = cookies.filter { $0.domain.hasSuffix(platform.domain) && Jar.valid($0.name, $0.value) }
        let values = Dictionary(mine.map { ($0.name, $0.value) }) { $1 }
        let (session, user) = switch platform { case .TIKTOK: ("sessionid", "uid_tt"); case .INSTAGRAM: ("sessionid", "ds_user_id"); case .FACEBOOK: ("xs", "c_user") }
        guard values[session]?.isEmpty == false, let id = values[user] else { return false }
        var account = Account(platform: platform, userId: id, username: "\(platform.label) \(id.suffix(4))", cookie: values.sorted { $0.key < $1.key }.map { "\($0.key)=\($0.value)" }.joined(separator: "; "), active: true)
        try accounts.save(account)
        switched(platform)
        // The name is only a label in the list; a failure must not spoil a login that worked.
        let looking = Task { try await username(platform, id) }
        let timer = Task { try await Task.sleep(for: .seconds(15)); looking.cancel() }
        defer { timer.cancel() }
        if let name = try? await looking.value {
            // TikTok's id changes with every login, so the name tells whether this account was already in the list.
            for old in accounts.all where old.platform == platform && old.username == name && old.userId != id { try accounts.remove(platform, old.userId) }
            account.username = name
            try accounts.save(account)
        }
        return true
    }

    private func username(_ platform: Platform, _ id: String) async throws -> String? {
        try await gate.wait(platform)
        if platform == .TIKTOK {
            let data = try await WebHost.$unasked.withValue(true) { try await web.readData(platform.home) }
            return try await off { TikTokParser.viewer(TikTokParser.scope(data)) }
        }
        let html = try await http.get(platform.home, member: true).text
        return try await off { platform == .INSTAGRAM ? InstagramParser.viewer(html, id) : FacebookParser.viewer(html) }
    }

    func activate(_ account: Account) throws {
        var account = account
        account.active = true
        try accounts.save(account)
        switched(account.platform)
    }

    func logout(_ account: Account) throws {
        try accounts.remove(account.platform, account.userId)
        switched(account.platform)
    }

    /// Leaves nothing of the previous identity behind.
    private func switched(_ platform: Platform) {
        jar.reset(platform)
        gate.reset(platform)
        web.forget(platform)
        if platform == .INSTAGRAM { instagram.forget() } else if platform == .FACEBOOK { facebook.forget() }
    }
}
