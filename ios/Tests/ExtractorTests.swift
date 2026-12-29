import XCTest
@testable import SaveGram

/// Plays the platforms. Requests with a session are noted as "me ".
final class Server: URLProtocol {
    nonisolated(unsafe) static var asked: [String] = []
    nonisolated(unsafe) static var answers: [String: (Int, String)] = [:]
    /// What closed addresses answer with.
    static let home = (200, "<!DOCTYPE html><html>home</html>")
    private static let lock = NSLock()

    static func reset() { (asked, answers) = ([], [:]) }
    static func count(_ ending: String) -> Int { asked.filter { $0.hasSuffix(ending) }.count }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}
    override func startLoading() {
        let url = request.url!, me = request.value(forHTTPHeaderField: "Cookie") != nil
        let path = url.path(percentEncoded: false), facebook = url.host()!.hasSuffix("facebook.com")
        let key = (me ? "me " : "") + path + (facebook ? url.query().map { "?" + $0 } ?? "" : "")
        // Instagram takes a request without these for the opening of a page, and answers it with one.
        let fromPage = ["Sec-Fetch-Site": "same-origin", "Sec-Fetch-Mode": "cors", "Sec-Fetch-Dest": "empty", "X-ASBD-ID": "359341", "X-IG-WWW-Claim": "0"].allSatisfy { request.value(forHTTPHeaderField: $0) == $1 }
        Self.lock.lock()
        Self.asked.append(key)
        // "path#2" is what the second request for it gets. A guest is not given what is meant for "me ".
        let plain = key.dropPrefix("me "), times = Self.asked.filter { $0.dropPrefix("me ") == plain }.count
        let (code, body) = path.hasPrefix("/api/v1/") && !fromPage ? Self.home : Self.answers["\(plain)#\(times)"] ?? Self.answers[key] ?? (facebook ? nil : Self.answers[String(plain)]) ?? Self.home
        Self.lock.unlock()
        client?.urlProtocol(self, didReceive: HTTPURLResponse(url: url, statusCode: code, httpVersion: "HTTP/2", headerFields: [:])!, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
}

@MainActor private final class Browser: WebHost {
    /// What a page brings when it runs in the browser engine, by the first key somebody looks for.
    var brought: [String: String] = [:]
    var opened: [String] = []
    private var kept: (url: String, keys: [String])?
    override func holds(_ url: String, _ keys: [String]) -> Bool { kept.map { $0.url == url && keys.allSatisfy($0.keys.contains) } ?? false }
    override func leave() { kept = nil }
    override func readPage(_ url: String, _ keys: [String], scroll: Bool, keep: [String] = []) async throws -> String {
        if !holds(url, keys) { opened.append(url.after("instagram.com") ?? url); kept = (url, keep) }
        guard let body = brought[keys[0]] else { throw AppError(.PARSE, "nothing received") }
        return body
    }
}

@MainActor private struct Stage {
    let accounts: Accounts, settings = Settings(), gate: Gate, web: Browser, media: Media
    init(_ platform: Platform, loggedIn: Bool) {
        accounts = Accounts(loggedIn ? [Account(platform: platform, userId: "1", username: "me", cookie: platform == .FACEBOOK ? "c_user=1; xs=s" : "sessionid=s", active: true)] : [])
        settings.now = AppSettings()
        let jar = Jar(accounts)
        gate = Gate(settings, store: UserDefaults(suiteName: UUID().uuidString)!)
        gate.pace = 0
        web = Browser(accounts, jar)
        media = Media(Http(jar, protocols: [Server.self]), web, gate, accounts, jar, settings)
    }
    var instagram: Instagram { media.instagram }
    var facebook: any Extractor { media.of(.FACEBOOK) }
}

@MainActor private func kind(_ work: () async throws -> Any?, _ line: UInt = #line) async -> ErrorKind? {
    do { let got = try await work(); XCTFail("no error but \(String(describing: got))", line: line); return nil } catch { return (error as? AppError)?.kind }
}

@MainActor final class InstagramTests: XCTestCase {
    override func setUp() async throws { Server.reset() }

    private func item(closed: Bool = false, following: Bool = false) -> String {
        #"{"code":"AbC","taken_at":5,"user":{"pk":"7","username":"demo","is_private":\#(closed),"friendship_status":{"following":\#(following)}},"caption":{"text":"Hi"},"carousel_media":[{"code":"x1","image_versions2":{"candidates":[{"url":"https://c/1.jpg","width":1080,"height":1350}]}},{"code":"x2","image_versions2":{"candidates":[{"url":"https://c/2.jpg"}]},"video_versions":[{"type":101,"url":"https://c/2.mp4"}]}]}"#
    }
    private func page(_ item: String) -> (Int, String) { (200, #"<html><script type="application/json">{"other":1}</script><script type="application/json" data-sjs>{"require":[["x",[{"__bbox":{"anything":{"media":\#(item)}}}]]]}</script></html>"#) }
    private func profilePage(closed: Bool = false) -> (Int, String) {
        let listed = #"{"node":{"code":"Dg-eE9FGJgF","media_type":8,"carousel_media_count":9,"display_uri":"https://c/t1.jpg","caption":{"text":"Hi"}}},{"node":{"code":"AbC","media_type":2,"product_type":"clips","display_uri":"https://c/t2.jpg","caption":null}}"#
        return (200, #"""
        <html><meta property="og:description" content="966 Followers, 219 Following, 1,055 Posts - See" />
        <script type="application/json">{"a":{"xig_user_by_username":{"pk":"7","id":"1784","username":"demo","full_name":"Demo","is_private":\#(closed),"follower_count":966,"profile_pic_url":"https://c/a.jpg","lox_highlights_connection":{"edges":[{"node":{"id":"55","title":"Trip","cover_media_cropped_thumbnail_url":"https://c/h.jpg"}}],"page_info":{"has_next_page":false}}}}}</script>
        <script type="application/json">{"b":[{"xig_user_by_username":{"pk":"7","id":"1784","polaris_ordered_timeline_connection":{"edges":[\#(closed ? "" : listed)],"page_info":{"has_next_page":\#(!closed),"end_cursor":"x"}}}}]}</script></html>
        """#)
    }
    private func story(_ id: String) -> String { #"{"pk":"\#(id)","media_type":2,"taken_at":5,"image_versions2":{"candidates":[{"url":"https://c/\#(id).jpg","width":640,"height":1136}]},"video_versions":[{"url":"https://c/\#(id).mp4","width":720,"height":1280}]}"# }
    private func member(_ name: String, _ following: Bool? = nil) -> String { #"{"data":{"user":{"pk":"42","username":"\#(name)","media_count":9,"friendship_status":{"following":\#(following.map(String.init) ?? "null")},"hd_profile_pic_url_info":{"url":"https://c/hd.jpg"}}}}"# }
    private func post(_ stage: Stage) async throws -> MediaPost { try await stage.instagram.extract(.post(.INSTAGRAM, id: "AbC", username: nil, url: "https://www.instagram.com/p/AbC/"))[0] }

    func testPublicPostsNeedOnlyTheirPage() async throws {
        Server.answers["/p/AbC/"] = page(item())
        let found = try await post(Stage(.INSTAGRAM, loggedIn: true))
        XCTAssertEqual(Server.asked, ["/p/AbC/"], "a guest was enough")
        XCTAssertEqual([found.username, found.caption], ["demo", "Hi"])
        XCTAssertEqual(found.items.map(\.type), [.IMAGE, .VIDEO])
        XCTAssertEqual(found.items[1].variants.map(\.url), ["https://c/2.mp4"])
    }

    func testTheSessionHelpsWhenGuestsSeeNothing() async throws {
        Server.answers["/api/v1/media/1730/info/"] = (200, #"{"items":[\#(item())]}"#)
        let first = try await post(Stage(.INSTAGRAM, loggedIn: true))
        XCTAssertEqual(first.items.count, 2)
        Server.reset()
        Server.answers["/p/AbC/#2"] = page(item())
        let second = try await post(Stage(.INSTAGRAM, loggedIn: true))
        XCTAssertEqual(second.items.count, 2)
        XCTAssertEqual(Server.asked, ["/p/AbC/", "me /api/v1/media/1730/info/", "me /p/AbC/"])
    }

    func testFailuresAreNamed() async throws {
        var found = await kind { try await post(Stage(.INSTAGRAM, loggedIn: false)) }
        XCTAssertEqual(found, .LOGIN_REQUIRED)
        found = await kind { try await post(Stage(.INSTAGRAM, loggedIn: true)) }
        XCTAssertEqual(found, .PARSE)
        Server.reset()
        Server.answers["/p/AbC/#2"] = page(item(closed: true))
        found = await kind { try await post(Stage(.INSTAGRAM, loggedIn: true)) }
        XCTAssertEqual(found, .PRIVATE)
        Server.reset()
        Server.answers["/p/AbC/#2"] = page(item(closed: true, following: true))
        let open = try await post(Stage(.INSTAGRAM, loggedIn: true))
        XCTAssertEqual(open.items.count, 2, "followers may see it")
    }

    func testASessionThatIsOverIsNoticed() async {
        Server.answers["/api/v1/media/1730/info/"] = (401, #"{"message":"Please wait a few minutes before you try again.","require_login":true}"#)
        let stage = Stage(.INSTAGRAM, loggedIn: true)
        var found = await kind { try await post(stage) }
        XCTAssertEqual(found, .LOGIN_REQUIRED, "a limit for visitors, not the end of the session")
        XCTAssertEqual(stage.accounts.active(.INSTAGRAM)?.expired, false)
        Server.answers["/api/v1/media/1730/info/"] = (403, #"{"message":"login_required"}"#)
        found = await kind { try await post(stage) }
        XCTAssertEqual(found, .LOGGED_OUT)
        XCTAssertEqual(stage.accounts.active(.INSTAGRAM)?.expired, true)
    }

    func testProfilesAreShownWithoutTheAccount() async throws {
        Server.answers["/demo/"] = profilePage()
        let stage = Stage(.INSTAGRAM, loggedIn: true)
        _ = stage.gate.block(.INSTAGRAM, .RATE_LIMITED) // even while the account has to rest
        let profile = try await stage.instagram.profile("demo") { _ in }
        XCTAssertEqual([profile.id, "\(profile.posts)", "\(profile.followers)"], ["7", "1055", "966"])
        let page = try await stage.instagram.page(profile, .posts, nil), highlights = try await stage.instagram.highlights(profile)
        XCTAssertEqual(highlights.map(\.id), ["55"])
        XCTAssertEqual(Server.asked, ["/demo/"])
        let album = page.posts[0].items[0], reel = page.posts[1].items[0]
        XCTAssertEqual([album.index, album.files], [MediaItem.wholePost, 9])
        XCTAssertEqual(album.takenAt, Int(ISO8601DateFormatter().date(from: "2026-12-15T16:35:02Z")!.timeIntervalSince1970))
        XCTAssertEqual(reel.sourceURL, "https://www.instagram.com/reel/AbC/")
        XCTAssertEqual(page.next, InstagramParser.scroll)
        let found = await kind { try await stage.instagram.page(profile, .posts, page.next) }
        XCTAssertEqual(found, .RATE_LIMITED, "the pause still protects the account")
        XCTAssertEqual(Server.asked, ["/demo/"])
    }

    func testAPauseGoesOnAfterARestart() async throws {
        let settings = Settings(), store = UserDefaults(suiteName: UUID().uuidString)!, first = Gate(settings, store: store)
        settings.now = AppSettings()
        _ = first.block(.INSTAGRAM, .CHECKPOINT)
        let again = Gate(settings, store: store)
        do { try await again.wait(.INSTAGRAM); XCTFail("no rest") } catch let error as AppError {
            XCTAssertEqual(error.kind, .CHECKPOINT)
            XCTAssertEqual(try XCTUnwrap(error.retryAt).timeIntervalSinceNow, 600, accuracy: 10)
        }
        try await again.wait(.FACEBOOK)
        try await again.wait(.INSTAGRAM, guest: true)
        again.reset(.INSTAGRAM)
        try await Gate(settings, store: store).wait(.INSTAGRAM)
    }

    func testALimitedListLeavesStoriesAlone() async throws {
        Server.answers["/demo/"] = profilePage()
        Server.answers["/api/v1/friendships/1/following/"] = (429, "")
        Server.answers["/stories/highlights/55/"] = (200, #"<script type="application/json">{"d":{"xdt_api__v1__feed__reels_media__connection":{"edges":[{"node":{"id":"highlight:55","user":{"username":"demo"},"items":[\#(story("2"))]}}]}}}</script>"#)
        let stage = Stage(.INSTAGRAM, loggedIn: true)
        for _ in 0..<2 { let found = await kind { try await stage.instagram.people(followers: false, query: "", cursor: nil) }; XCTAssertEqual(found, .RATE_LIMITED) }
        XCTAssertEqual(Server.count("/following/"), 1, "the second try was not sent")
        let posts = try await stage.instagram.extract(.highlight("55"))
        XCTAssertEqual(posts.map(\.id), ["2"])
        _ = stage.gate.block(.INSTAGRAM, .CHECKPOINT, .lists)
        let found = await kind { try await stage.instagram.extract(.highlight("55")) }
        XCTAssertEqual(found, .CHECKPOINT)
    }

    func testFollowersComePageByPage() async throws {
        Server.answers["/api/v1/friendships/1/followers/"] = (200, #"{"users":[{"pk":"7","username":"demo","full_name":"Demo","is_private":true},{"broken":1}],"next_max_id":"50"}"#)
        let stage = Stage(.INSTAGRAM, loggedIn: true)
        for _ in 0..<2 {
            let page = try await stage.instagram.people(followers: true, query: "", cursor: nil)
            XCTAssertEqual(page.people.map(\.username), ["demo"])
            XCTAssertEqual(page.next, "50")
        }
        XCTAssertEqual(Server.count("followers/"), 1, "known for a while")
    }

    func testStories() async throws {
        Server.answers["/demo/"] = profilePage()
        Server.answers["/stories/demo/"] = (200, #"<script type="application/json" data-sjs>{"r":{"data":{"xdt_api__v1__feed__reels_media":{"reels_media":[{"id":"7","user":{"username":"demo"},"items":[\#(story("501")),\#(story("502"))]},{"id":"8","user":{"username":"Other"},"items":[\#(story("601"))]}]}}}}</script>"#)
        let stage = Stage(.INSTAGRAM, loggedIn: true), profile = try await stage.instagram.profile("demo") { _ in }
        let page = try await stage.instagram.page(profile, .story, nil)
        XCTAssertEqual(page.posts.map(\.id), ["501", "502"])
        XCTAssertEqual(page.posts[0].items[0].variants.map(\.url), ["https://c/501.mp4"])
        let one = try await stage.instagram.extract(.story(.INSTAGRAM, username: "demo", id: "502"))
        XCTAssertEqual(one.map(\.id), ["502"])
        let mine = try await stage.instagram.stories("demo"), before = Server.asked.count, near = try await stage.instagram.stories("other")
        XCTAssertEqual(mine.map(\.id), ["501", "502"])
        XCTAssertEqual(near.map(\.id), ["601"])
        XCTAssertEqual(Server.asked.count, before, "those of the neighbours came along")
    }

    func testTheHomePageTellsWhoHasAStoryAndWhatIsNew() async throws {
        func post(_ code: String, _ more: String = "") -> String { #"{"code":"\#(code)","taken_at":5,"user":{"pk":"7","username":"demo","profile_pic_url":"https://c/a.jpg"},"image_versions2":{"candidates":[{"url":"https://c/\#(code).jpg","width":1080,"height":1350}]}\#(more)}"# }
        let stage = Stage(.INSTAGRAM, loggedIn: true)
        stage.web.brought[InstagramParser.trayLists[0]] = #"{"tray":[{"id":"7","latest_reel_media":50,"seen":10,"media_ids":["501",502],"user":{"pk":"7","username":"demo","profile_pic_url":"https://c/a.jpg"}},{"id":"8","latest_reel_media":0,"user":{"pk":"8","username":"nothing"}}]}"#
        stage.web.brought[InstagramParser.homeLists[0]] = #"{"data":{"feed":{"edges":[{"node":{"media":\#(post("AbC")),"ad":null}},{"node":{"ad":{"items":[\#(post("AdA"))]}}},{"node":{"media":\#(post("AdB", #","ad_id":"3""#))}},{"node":{"suggested_users":{"x":[\#(post("Sug"))]}}},{"node":{"media":\#(item().replacingOccurrences(of: "AbC", with: "AbD"))}}]}}}"#
        let people = try await stage.instagram.tray(fresh: false), again = try await stage.instagram.tray(fresh: false)
        XCTAssertEqual(people, again)
        XCTAssertEqual(people.map(\.username), ["demo"])
        XCTAssertEqual([people[0].storyAt, people[0].watchedAt], [50, 10])
        XCTAssertEqual(people[0].storyIds, ["501", "502"])
        let page = try await stage.instagram.feed(more: false)
        XCTAssertEqual(page.posts.map(\.id), ["AbC", "AbD"], "neither advertisements nor suggestions")
        XCTAssertEqual(stage.web.opened, ["/"], "one page for both")
        XCTAssertEqual(Server.asked, [])
    }

    func testPrivateAccountsAreOpenToTheirFollowersOnly() async throws {
        Server.answers["/demo/"] = profilePage(closed: true)
        let stage = Stage(.INSTAGRAM, loggedIn: true)
        stage.web.brought[InstagramParser.member[0]] = member("demo", true)
        stage.web.brought[InstagramParser.postLists[0]] = #"{"xdt_api__v1__feed__user_timeline_graphql_connection":{"edges":[{"node":\#(item(closed: true, following: true))}],"page_info":{"has_next_page":true}}}"#
        var glimpses: [Profile] = []
        let profile = try await stage.instagram.profile("demo") { glimpses.append($0) }
        XCTAssertFalse(profile.isPrivate)
        XCTAssertEqual(glimpses.map(\.username), ["demo"], "the name is there before the answer")
        let page = try await stage.instagram.page(profile, .posts, nil)
        XCTAssertEqual(page.posts.map(\.items.count), [2])
        XCTAssertEqual(stage.web.opened, ["/demo/"])
        XCTAssertEqual(Server.asked, ["/demo/"], "no request in vain")

        let other = Stage(.INSTAGRAM, loggedIn: true)
        other.web.brought[InstagramParser.member[0]] = member("demo", false)
        let closed = try await other.instagram.profile("demo") { _ in }
        XCTAssertTrue(closed.isPrivate)
        // Where the page does not tell, an empty list does.
        other.web.brought[InstagramParser.member[0]] = member("demo")
        other.web.brought[InstagramParser.postLists[0]] = #"{"xdt_api__v1__feed__user_timeline_graphql_connection":{"edges":[]}}"#
        let unknown = try await other.instagram.profile("demo") { _ in }
        let found = await kind { try await other.instagram.page(unknown, .posts, nil) }
        XCTAssertEqual(found, .PRIVATE)
    }

    func testAvatarsComeFromTheProfilePage() async throws {
        Server.answers["/demo/"] = profilePage()
        Server.answers["/demo/#2"] = (200, #"<script type="application/json">\#(member("demo"))</script>"#)
        Server.answers["/demo/#3"] = (429, "")
        let stage = Stage(.INSTAGRAM, loggedIn: true), profile = try await stage.instagram.profile("demo") { _ in }
        let large = try await stage.instagram.avatar(profile), small = try await stage.instagram.avatar(profile)
        XCTAssertEqual(large?.variants.map(\.url), ["https://c/hd.jpg"])
        XCTAssertEqual(small?.variants.map(\.url), ["https://c/a.jpg"], "the small one is better than none")
        try await stage.gate.wait(.INSTAGRAM) // would throw if the account were paused
    }

    func testTheAccountStaysOutOfPublicContentIfThePersonWants() async throws {
        Server.answers["/demo/"] = profilePage()
        Server.answers["/stories/demo/"] = (200, #"<script type="application/json">{"xdt_api__v1__feed__reels_media":{"reels_media":[{"user":{"username":"demo"},"items":[\#(story("501"))]}]}}</script>"#)
        let stage = Stage(.INSTAGRAM, loggedIn: true)
        stage.settings.now.guestOnly = true
        let profile = try await stage.instagram.profile("demo") { _ in }
        var found = await kind { try await stage.instagram.page(profile, .posts, "1730_7") }
        XCTAssertEqual(found, .ACCOUNT_OFF)
        found = await kind { try await post(stage) }
        XCTAssertEqual(found, .ACCOUNT_OFF)
        found = await kind { try await stage.instagram.profile("nobody") { _ in } }
        XCTAssertEqual(found, .ACCOUNT_OFF)
        XCTAssertFalse(Server.asked.contains { $0.hasPrefix("me ") })
        let page = try await stage.instagram.page(profile, .story, nil)
        XCTAssertEqual(page.posts.map(\.id), ["501"])
        XCTAssertEqual(Server.asked.filter { $0.hasPrefix("me ") }, ["me /stories/demo/"])
    }
}

@MainActor final class FacebookTests: XCTestCase {
    override func setUp() async throws { Server.reset() }

    private func html(_ json: String) -> (Int, String) { (200, #"<html><script>["CometErrorRoot.react"]</script><script type="application/json" data-sjs>{"x":[\#(json)]}</script></html>"#) }
    private var missing: (Int, String) { html(#"{"rootView":{"resource":{"__dr":"CometErrorRoot.react"}}}"#) }
    private let actor = #"{"name":"Demo Page","id":"77777","url":"https://www.facebook.com/demo"}"#
    private func photo(_ id: String) -> String { #"{"__typename":"Photo","id":"\#(id)","image":{"uri":"https://c/\#(id)-s.jpg","width":590,"height":393},"viewer_image":{"uri":"https://c/\#(id).jpg","width":1920,"height":1280}}"# }
    private func video(_ id: String) -> String { #"{"__typename":"Video","id":"\#(id)","width":1080,"height":1920,"playable_duration_in_ms":33770,"owner":{"id":"77777"},"thumbnailImage":{"uri":"https://c/\#(id).jpg"},"videoDeliveryLegacyFields":{"browser_native_sd_url":"https://v/\#(id)-sd.mp4","browser_native_hd_url":"https://v/\#(id)-hd.mp4"}}"# }
    private func photoPage(_ id: String) -> (Int, String) { html(#"{"currMedia":\#(photo(id))},{"creation_story":{"id":"UzpfS","actors":[\#(actor)]}}"#) }
    private func open(_ stage: Stage, _ url: String) async throws -> [MediaPost] { try await stage.facebook.extract(XCTUnwrap(LinkParser.parse(url))) }

    func testReelsNeedNoAccount() async throws {
        Server.answers["/reel/555555/"] = html(#"{"section_header":{"message":{"text":"Related"}}},{"video":{"creation_story":{"id":"UzpfS","creation_time":99,"message":{"text":"Hi #x"},"short_form_video_context":{"playback_video":\#(video("555555")),"video_owner":\#(actor)}}}}"#)
        let post = try await open(Stage(.FACEBOOK, loggedIn: true), "https://www.facebook.com/reel/555555")[0]
        XCTAssertEqual([post.id, post.username, post.name, post.caption, "\(post.takenAt)"], ["555555", "demo", "Demo Page", "Hi #x", "99"])
        XCTAssertEqual(post.items[0].variants.map(\.url), ["https://v/555555-hd.mp4", "https://v/555555-sd.mp4"])
        XCTAssertEqual([post.items[0].variants[0].width, post.items[0].variants[0].height, post.items[0].seconds], [720, 1280, 33])
        XCTAssertEqual(Server.asked, ["/reel/555555/"])
    }

    func testLargePostsAreCompletedFromTheirAlbum() async throws {
        Server.answers["/demo/posts/900001"] = html(#"{"node":{"post_id":"900001","comet_sections":{"feedback":{"attachments":[{"styles":{"attachment":{"media":\#(photo("999999"))}}}]},"content":{"story":{"id":"UzpfS","actors":[\#(actor)],"message":{"text":"Trip"},"attachments":[{"styles":{"attachment":{"mediaset_token":"pcb.900001","all_subattachments":{"count":4,"nodes":[{"media":\#(photo("100001"))},{"media":\#(video("100002"))}]}}}}]}}}}}"#)
        Server.answers["/media/set/?set=pcb.900001"] = html(#"{"album":{"media":{"edges":[{"node":\#(photo("100001"))},{"node":{"__typename":"Video","id":"100002"}},{"node":\#(photo("100003"))},{"node":\#(photo("100004"))}]}}}"#)
        Server.answers["/photo/?fbid=100003"] = photoPage("100003")
        Server.answers["me /photo/?fbid=100004"] = missing
        let post = try await open(Stage(.FACEBOOK, loggedIn: true), "https://www.facebook.com/demo/posts/900001")[0]
        XCTAssertEqual(post.items.map { $0.variants[0].url }, ["https://c/100001.jpg", "https://v/100002-hd.mp4", "https://c/100003.jpg"])
        XCTAssertEqual(post.items.map(\.index), [0, 1, 2])
    }

    func testTheAccountIsOnlyAskedWhenGuestsSeeNothing() async throws {
        let link = "https://www.facebook.com/photo/?fbid=100003"
        var found = await kind { try await open(Stage(.FACEBOOK, loggedIn: false), link) }
        XCTAssertEqual(found, .LOGIN_REQUIRED)
        Server.answers["me /photo/?fbid=100003"] = photoPage("100003")
        let post = try await open(Stage(.FACEBOOK, loggedIn: true), link)[0]
        XCTAssertEqual(post.items[0].variants[0].url, "https://c/100003.jpg")
        Server.answers["me /photo/?fbid=100003"] = missing
        found = await kind { try await open(Stage(.FACEBOOK, loggedIn: true), link) }
        XCTAssertEqual(found, .DELETED)
        let guest = Stage(.FACEBOOK, loggedIn: true)
        guest.settings.now.guestOnly = true
        Server.asked = []
        found = await kind { try await open(guest, link) }
        XCTAssertEqual(found, .ACCOUNT_OFF)
        XCTAssertEqual(Server.asked, ["/photo/?fbid=100003"])
    }

    func testProfiles() async throws {
        Server.answers["/demo/photos"] = html(#"{"profile_header_renderer":{"user":{"id":"77777","name":"Demo Page","url":"https://www.facebook.com/demo","profilePicLarge":{"uri":"https://c/a.jpg"},"profilePhoto":{"id":"100009"},"story_bucket":{"nodes":[{"id":"444444"}]},"profile_social_context":{"content":[{"text":{"text":"1.2K followers"},"uri":"https://www.facebook.com/demo/followers/"},{"text":{"text":"1,052 following"},"uri":"https://www.facebook.com/demo/following/"}]}}}},{"pageItems":{"edges":[{"node":{"node":\#(photo("100001")),"image":{"uri":"https://c/t.jpg"},"url":"https://www.facebook.com/photo.php?fbid=100001"}}],"page_info":{"has_next_page":true}}}"#)
        Server.answers["/demo/videos"] = html(#"{"all_videos":{"edges":[{"node":{"id":"200001","image":{"uri":"https://c/v.jpg"},"u":"https://www.facebook.com/demo/videos/200001/"}},{"node":{"id":"200002","u":"https://www.facebook.com/reel/200002/"}}],"page_info":{"has_next_page":false}}}"#)
        Server.answers["/photo/?fbid=100009"] = photoPage("100009")
        let facebook = Stage(.FACEBOOK, loggedIn: false).facebook, profile = try await facebook.profile("demo") { _ in }
        XCTAssertEqual([profile.id, profile.username, "\(profile.followers)", "\(profile.following)", profile.storyId], ["77777", "demo", "1200", "1052", "444444"])
        let photos = try await facebook.page(profile, .posts, nil), videos = try await facebook.page(profile, .reels, nil), avatar = try await facebook.avatar(profile)
        XCTAssertNotNil(photos.next)
        XCTAssertEqual(photos.posts[0].items[0].thumbnail, "https://c/t.jpg")
        XCTAssertNil(videos.next)
        XCTAssertEqual(videos.posts.map(\.sourceURL), ["https://www.facebook.com/watch/?v=200001", "https://www.facebook.com/reel/200002/"])
        XCTAssertEqual(avatar?.variants[0].url, "https://c/100009.jpg")
        let found = await kind { try await facebook.page(profile, .posts, photos.next) }
        XCTAssertEqual(found, .LOGIN_REQUIRED)
    }

    func testStories() async throws {
        func story(_ id: String, _ media: String) -> String { #"{"node":{"id":"\#(id)","creation_time":88,"attachments":[{"media":\#(media)}]}}"# }
        Server.answers["me /stories/444444/"] = html(#"{"bucket":{"id":"333333","unified_stories":{"edges":[\#(story("UzpfSVNDOjE=", photo("300001")))]}}},{"bucket":{"id":"444444","story_bucket_owner":\#(actor),"unified_stories_with_notes":{"edges":[\#(story("UzpfSVNDOjc1MDkxMTg4MjQ0OTYzMA==", photo("100001"))),\#(story("UzpfSVNDOjc1MDkxMTg4MjQ0OTYzMQ==", video("100002")))]}}}"#)
        let found = await kind { try await open(Stage(.FACEBOOK, loggedIn: false), "https://www.facebook.com/stories/444444/") }
        XCTAssertEqual(found, .LOGIN_REQUIRED)
        let stage = Stage(.FACEBOOK, loggedIn: true), all = try await open(stage, "https://www.facebook.com/stories/444444/")
        XCTAssertEqual(all.map(\.id), ["750911882449630", "750911882449631"], "nothing of other people")
        XCTAssertEqual(all[1].items[0].type, .VIDEO)
        let one = try await open(stage, all[1].sourceURL)
        XCTAssertEqual(one, [all[1]])
    }
}
