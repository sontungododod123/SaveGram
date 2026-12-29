import XCTest
@testable import SaveGram

/// The same samples the Android app is tested with, written by hand after the real shapes; they hold no real user's data.
final class ParserTests: XCTestCase {
    static func text(_ name: String) throws -> String {
        let parts = name.split(separator: ".").map(String.init)
        return try String(contentsOf: XCTUnwrap(Bundle(for: ParserTests.self).url(forResource: parts[0], withExtension: parts[1])), encoding: .utf8)
    }
    private func json(_ name: String) throws -> JSON { try XCTUnwrap(JSON.object(Self.text(name))) }
    private func scope(_ json: String) -> JSON? { TikTokParser.scope(#"{"__DEFAULT_SCOPE__":\#(json)}"#) }
    private func kind(_ work: () throws -> Any) -> ErrorKind? { do { _ = try work(); return nil } catch { return (error as? AppError)?.kind } }

    func testJSON() {
        let json = JSON.object(#" {"b":1,"a":[true,null,-2.5e3,"x\n\"\u01a1\ud83d\ude00\/"],"big":3301234567890123456,"e":""} "#)!
        XCTAssertEqual(json.members.map(\.key), ["b", "a", "big", "e"], "the order counts")
        XCTAssertEqual(json.list("a").map { $0.str() }, ["true", nil, "-2.5e3", "x\n\"ơ😀/"])
        XCTAssertEqual(json.list("a")[2].int(), -2500)
        XCTAssertEqual(json.int("big"), 3301234567890123456)
        XCTAssertNil(json.str("e"))
        XCTAssertFalse(json.at("nope", "b").exists)
        for junk in ["", "[]", "{", #"{"a":}"#, #"{"a":1} x"#, #"{"a":"\u12"}"#, "<html>", String(repeating: #"{"a":"#, count: 5000)] { XCTAssertNil(JSON.object(junk), junk.prefix(20).description) }
    }

    func testInstagramMediaId() {
        XCTAssertEqual(InstagramParser.mediaId("A"), "0")
        XCTAssertEqual(InstagramParser.mediaId("BA"), "64")
        XCTAssertEqual(InstagramParser.mediaId("__"), "4095")
        XCTAssertEqual(InstagramParser.mediaId("CarouselAAA" + String(repeating: "x", count: 28)), InstagramParser.mediaId("CarouselAAA"))
    }

    func testInstagramProfile() throws {
        let profile = try XCTUnwrap(InstagramParser.profile(InstagramParser.member(Self.text("ig_profile.json"), "Demo.User")))
        XCTAssertEqual(profile.username, "demo.user")
        XCTAssertEqual(profile.followers, 1_234_567)
        XCTAssertEqual(profile.avatar, "https://cdn.example/hd.jpg")
        XCTAssertFalse(profile.isPrivate)
        let page = #"<script type="application/json">{"a":[{"id":"9","username":"other"},{"v":{"id":"77","username":"me"}}]}</script>"#
        XCTAssertEqual(InstagramParser.viewer(page, "77"), "me")
        XCTAssertNil(InstagramParser.viewer(page, "78"))
    }

    func testInstagramFeed() throws {
        let posts = try json("ig_feed.json").list("items").compactMap { InstagramParser.post($0, "demo.user") }
        XCTAssertEqual(posts.count, 2)
        let album = posts[0]
        XCTAssertEqual(album.items.map(\.index), [0, 1])
        XCTAssertEqual(album.items[0].variants[0].url, "https://cdn.example/a_1440.jpg")
        XCTAssertEqual(album.items[0].thumbnail, "https://cdn.example/a_320.jpg")
        XCTAssertEqual(album.items[1].variants.map(\.url), ["https://cdn.example/b_720.mp4", "https://cdn.example/b_480.mp4"])
        XCTAssertEqual(album.items[1].seconds, 12)
        XCTAssertEqual(posts[1].sourceURL, "https://www.instagram.com/reel/ReelBBBBBBB/")
    }

    /// As embedded in web pages: no sizes, and square crops mixed in.
    func testInstagramImagesWithoutSizes() throws {
        let urls = ["dst-jpg_e35_tt6", "dst-jpg_e35_p1080x1080_tt6", "dst-jpg_e35_p720x720_tt6", "dst-jpg_e35_p320x320_tt6",
                    "dst-jpg_e35_s320x320_tt6", "c0.512.3071.3071a_dst-jpg_e35_s1080x1080_tt6", "c0.5.6.7a_dst-jpg_e35_s150x150_tt6"]
        let list = urls.map { #"{"url":"https://c/1.jpg?stp=\#($0)"}"# }.joined(separator: ",")
        let item = try XCTUnwrap(InstagramParser.post(XCTUnwrap(JSON.object(#"{"code":"A","user":{"username":"u"},"original_width":3000,"original_height":4000,"image_versions2":{"candidates":[\#(list)]}}"#)))?.items.first)
        XCTAssertEqual(item.variants.map { [$0.width, $0.height] }, [[3000, 4000], [1080, 1440], [720, 960], [320, 426]])
        XCTAssertEqual(item.pick(.HD720, watermark: false)?.width, 720)
        XCTAssertTrue(item.thumbnail!.has("_p320x320"))
        XCTAssertTrue(item.poster!.has("_p720x720"))
    }

    /// What the page receives while it is scrolled: several objects, one per line.
    func testInstagramScrolledList() throws {
        func body(_ more: Bool) -> String {
            #"{"label":"first"}"# + "\n" + #"{"data":{"\#(InstagramParser.postLists[0])":{"edges":[{"node":{"code":"A","user":{"username":"u"},"image_versions2":{"candidates":[{"url":"https://c/1.jpg","width":1080,"height":1080}]}}}],"page_info":{"has_next_page":\#(more)}}}}"#
        }
        let page = try XCTUnwrap(InstagramParser.listPage(body(true), InstagramParser.postLists, "u"))
        XCTAssertEqual(page.posts.map(\.id), ["A"])
        XCTAssertEqual(page.next, InstagramParser.scroll)
        XCTAssertNil(InstagramParser.listPage(body(false), InstagramParser.postLists, "u")!.next)
        XCTAssertNil(InstagramParser.listPage("<html>", InstagramParser.postLists, "u"))
        // Reels come with a cover only: still a video, whose address the download looks up.
        let reel = InstagramParser.listPage(#"{"data":{"fetch__XDTUserDict":{"clips_connection":{"edges":[{"node":{"media":{"code":"CXbXbpbrBza","pk":"2727877054286273754","product_type":"clips","image_versions2":{"candidates":[{"url":"https://c/r.jpg","width":640,"height":1136}]}}}}],"page_info":{"has_next_page":true}}}}}"#, InstagramParser.reelLists, "u")!.posts[0]
        XCTAssertEqual(reel.items[0].type, .VIDEO)
        XCTAssertEqual(reel.items[0].thumbnail, "https://c/r.jpg")
        XCTAssertTrue(reel.items[0].variants.isEmpty)
        XCTAssertTrue((1_639_000_000...1_640_000_000).contains(reel.takenAt), "the date comes from the id")
    }

    func testInstagramStoriesAndHighlights() throws {
        let sample = try json("ig_stories.json"), reels = sample.at("reels_media").isArray ? sample.list("reels_media") : sample.at("reels").members.map(\.value)
        let stories = InstagramParser.stories(reels, nil)
        XCTAssertEqual(stories.map(\.id), ["501", "502"])
        XCTAssertEqual(stories[1].sourceURL, "https://www.instagram.com/stories/demo.user/502/")
        XCTAssertEqual(stories[1].items[0].type, .VIDEO)
        XCTAssertEqual(InstagramParser.stories(reels, "77")[0].sourceURL, "https://www.instagram.com/stories/highlights/77/")
        let highlights = try XCTUnwrap(InstagramParser.highlights(Self.text("ig_highlights.json")))
        XCTAssertEqual(highlights.map(\.id), ["17900000000000001", "17900000000000002"])
        XCTAssertEqual(highlights[0].count, 7)
    }

    func testInstagramHome() {
        let post = #"{"code":"P1","user":{"username":"a","profile_pic_url":"https://c/a.jpg"},"image_versions2":{"candidates":[{"url":"https://c/1.jpg","width":9,"height":9}]}}"#
        let ad = post.replacingOccurrences(of: "\"P1\"", with: "\"AD\",\"ad_id\":\"5\"")
        let body = #"{"data":{"x":{"edges":[{"node":{"media":\#(post)}},{"node":{"media":\#(ad)}},{"node":{"suggested_users":{"media":\#(post.replacingOccurrences(of: "P1", with: "S"))}}}]}}}"#
        XCTAssertEqual(InstagramParser.timeline(body).map(\.id), ["P1"])
        XCTAssertEqual(InstagramParser.timeline(body)[0].avatar, "https://c/a.jpg")
        let tray = InstagramParser.tray(#"{"tray":[{"latest_reel_media":9,"seen":3,"media_ids":[1,"2"],"user":{"pk":"1","username":"a"}},{"latest_reel_media":0,"user":{"pk":"2","username":"b"}}]}"#)
        XCTAssertEqual(tray?.map(\.username), ["a"])
        XCTAssertEqual(tray?.first?.storyIds, ["1", "2"])
        XCTAssertNil(InstagramParser.tray("{}"))
        XCTAssertNil(InstagramParser.people(.missing))
        XCTAssertEqual(InstagramParser.people(JSON.object(#"{"users":[{"pk":1,"username":"x"}],"next_max_id":"n"}"#)!)?.next, "n")
    }

    func testTikTokVideo() throws {
        let post = try TikTokParser.videoPage(TikTokParser.scope(TikTokParser.embedded(Self.text("tiktok_video.html"))))
        XCTAssertEqual(post.username, "demo_tt")
        XCTAssertEqual(post.takenAt, 1_700_000_000)
        let variants = post.items[0].variants
        XCTAssertEqual(variants.map(\.url), ["https://cdn.example/720_264.mp4", "https://cdn.example/540.mp4", "https://cdn.example/wm.mp4"])
        XCTAssertEqual(variants.map(\.watermark), [false, false, true])
        XCTAssertEqual(variants[1].size, 1_700_000)
        XCTAssertNil(post.audio, "the video carries its own sound")
    }

    func testTikTokList() throws {
        let page = try TikTokParser.listPage(json("tiktok_list.json"))
        XCTAssertEqual(page.next, TikTokParser.next)
        XCTAssertEqual(page.posts.count, 2)
        XCTAssertEqual(page.posts[0].items.map { $0.variants[0].url }, ["https://cdn.example/p1.jpeg", "https://cdn.example/p2.jpeg"])
        XCTAssertEqual(page.posts[0].audio?.variants[0].url, "https://cdn.example/photo.mp3")
        XCTAssertEqual(page.posts[1].items[0].variants[0].url, "https://cdn.example/v2.mp4")
        XCTAssertEqual(kind { try TikTokParser.listPage(nil) }, .PARSE, "no answer is not an empty list")
    }

    func testTikTokProblemsAndPrivateAccounts() throws {
        XCTAssertNil(TikTokParser.embedded("<html>Please wait...</html>"))
        XCTAssertEqual(kind { try TikTokParser.videoPage(self.scope(#"{"webapp.video-detail":{"statusCode":10204}}"#)) }, .DELETED)
        XCTAssertEqual(kind { try TikTokParser.videoPage(self.scope(#"{"webapp.video-detail":{"statusCode":10216}}"#)) }, .PRIVATE)
        XCTAssertEqual(kind { try TikTokParser.videoPage(self.scope("{}")) }, .PARSE)
        func page(_ viewer: String) -> JSON? {
            scope(#"{"webapp.app-context":{"user":{"uniqueId":"\#(viewer)"}},"webapp.user-detail":{"statusCode":0,"userInfo":{"user":{"id":"9","uniqueId":"me","privateAccount":true}}},"webapp.video-detail":{"itemInfo":{"itemStruct":{"id":"1","author":{"uniqueId":"me","privateAccount":true},"video":{"playAddr":"https://v/1.mp4"}}}}}"#)
        }
        XCTAssertFalse(try TikTokParser.profilePage(page("me")).isPrivate)
        XCTAssertEqual(try TikTokParser.videoPage(page("me")).id, "1")
        for other in ["friend", ""] {
            XCTAssertTrue(try TikTokParser.profilePage(page(other)).isPrivate)
            XCTAssertEqual(kind { try TikTokParser.videoPage(page(other)) }, .PRIVATE)
        }
        let followed = try (0...2).map { try TikTokParser.profilePage(scope(#"{"webapp.user-detail":{"userInfo":{"user":{"id":"9","uniqueId":"a","privateAccount":true,"relation":\#($0)}}}}"#)).isPrivate }
        XCTAssertEqual(followed, [true, false, false])
    }

    func testJunkNeverCrashes() {
        for junk in ["{}", #"{"items":3}"#, #"{"items":[null,1,"x",[]]}"#, #"{"data":{"user":[]}}"#, #"{"itemList":[{"id":1,"author":5}]}"#] {
            let json = JSON.object(junk)!
            _ = InstagramParser.profile(json)
            _ = json.list("items").map { InstagramParser.post($0, "a") }
            _ = InstagramParser.reelsTab(junk, "a")
            _ = InstagramParser.reels(junk, username: "a")
            _ = InstagramParser.highlights(junk)
            _ = InstagramParser.timeline(junk)
            _ = try? TikTokParser.listPage(json)
            _ = FacebookParser.list(junk, "photos", "a")
        }
    }

    func testFileNames() {
        let zone = TimeZone(identifier: "Asia/Ho_Chi_Minh")!
        func name(_ template: String, _ user: String) -> String { FileNamer.name(template, platform: .INSTAGRAM, username: user, takenAt: 1_700_000_000, id: "ID", index: 0, zone: zone) }
        XCTAssertEqual(name(FileNamer.defaultTemplate, "some.user"), "Instagram_some.user_20231115_ID_1")
        XCTAssertEqual(name("{username}", "{id}"), "{id}", "a name is never expanded")
        XCTAssertEqual(name("../../{nope}/x", "u"), "_.._{nope}_x")
        XCTAssertEqual(name("...", "u"), "Instagram_ID_1")
        XCTAssertLessThanOrEqual(name(String(repeating: "a", count: 500), "u").count, 120)
    }
}
