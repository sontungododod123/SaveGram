import XCTest
@testable import SaveGram

final class LinkTests: XCTestCase {
    private func check(_ link: String, _ expected: LinkTarget?, line: UInt = #line) { XCTAssertEqual(LinkParser.parse(link), expected, link, line: line) }
    private func tt(_ id: String, _ user: String?) -> LinkTarget { .post(.TIKTOK, id: id, username: user, url: "https://www.tiktok.com/@\(user ?? "_")/video/\(id)") }
    private func ig(_ code: String, _ kind: String = "p", _ user: String? = nil) -> LinkTarget { .post(.INSTAGRAM, id: code, username: user, url: "https://www.instagram.com/\(kind)/\(code)/") }
    private func fb(_ id: String, _ path: String, _ user: String? = nil) -> LinkTarget { .post(.FACEBOOK, id: id, username: user, url: "https://www.facebook.com/\(path)") }

    func testTikTok() {
        check("https://www.tiktok.com/@some.user_1/video/7301234567890123456", tt("7301234567890123456", "some.user_1"))
        check("https://www.tiktok.com/@user/photo/7301234567890123456?is_from_webapp=1&sender_device=pc", tt("7301234567890123456", "user"))
        check("https://m.tiktok.com/v/7301234567890123456.html", tt("7301234567890123456", nil))
        check("https://www.tiktok.com/embed/v2/7301234567890123456", tt("7301234567890123456", nil))
        check("www.tiktok.com/@user/video/7301234567890123456", tt("7301234567890123456", "user"))
        check("https://www.tiktok.com/@/video/7301234567890123456?_r=1", tt("7301234567890123456", nil))
        check("https://www.tiktok.com/@/", nil)
        check("https://vm.tiktok.com/ZMabc123/", .shortLink(.TIKTOK, url: "https://vm.tiktok.com/ZMabc123/"))
        check("https://vt.tiktok.com/ZSabc123/?k=1", .shortLink(.TIKTOK, url: "https://vt.tiktok.com/ZSabc123/"))
        check("https://www.tiktok.com/t/ZTabc123/", .shortLink(.TIKTOK, url: "https://www.tiktok.com/t/ZTabc123/"))
        check("https://www.tiktok.com/@user?lang=vi-VN", .profile(.TIKTOK, "user"))
        check("https://www.tiktok.com/@user/story/7301234567890123456", .story(.TIKTOK, username: "user", id: "7301234567890123456"))
        check("https://www.tiktok.com/@user/live", nil)
        check("https://www.tiktok.com/foryou", nil)
    }

    func testFacebook() {
        check("https://www.facebook.com/reel/1167305395752889/?s=1", fb("1167305395752889", "reel/1167305395752889/"))
        check("https://m.facebook.com/watch/?v=1167305395752889&ref=sharing", fb("1167305395752889", "watch/?v=1167305395752889"))
        check("https://www.facebook.com/NASA/videos/a-title/1167305395752889/", fb("1167305395752889", "watch/?v=1167305395752889", "NASA"))
        check("https://www.facebook.com/photo.php?fbid=1720325992796103&set=a.41666&type=3", fb("1720325992796103", "photo/?fbid=1720325992796103"))
        check("https://www.facebook.com/NASA/photos/a.416661/1720325992796103", fb("1720325992796103", "photo/?fbid=1720325992796103", "NASA"))
        check("https://www.facebook.com/some.one/posts/pfbid06KXuP67UybqmBGmdSN8n?rdid=x", fb("pfbid06KXuP67UybqmBGmdSN8n", "some.one/posts/pfbid06KXuP67UybqmBGmdSN8n", "some.one"))
        check("https://www.facebook.com/permalink.php?story_fbid=171155583700&id=100044561550831", fb("171155583700", "permalink.php?story_fbid=171155583700&id=100044561550831", "100044561550831"))
        check("https://www.facebook.com/groups/some.group/permalink/171155583700/", fb("171155583700", "groups/some.group/posts/171155583700/"))
        check("https://www.facebook.com/groups/123456/?multi_permalinks=171155583700&hoisted_section_header_type=x", fb("171155583700", "groups/123456/posts/171155583700/"))
        check("https://www.facebook.com/media/set/?set=pcb.171155583700", fb("171155583700", "media/set/?set=pcb.171155583700"))
        check("https://www.facebook.com/share/r/1AbCdEfG/?mibextid=x", .shortLink(.FACEBOOK, url: "https://www.facebook.com/share/r/1AbCdEfG/"))
        check("https://fb.watch/abC-12_x/", .shortLink(.FACEBOOK, url: "https://fb.watch/abC-12_x/"))
        check("https://www.facebook.com/stories/103929181171706/UzpfSVNDOjc1MDkxMTg4MjQ0OTYzMA==/?source=profile_highlight", .story(.FACEBOOK, username: "103929181171706", id: "750911882449630"))
        check("https://www.facebook.com/stories/103929181171706/", .story(.FACEBOOK, username: "103929181171706", id: nil))
        check("https://www.facebook.com/NASA/photos", .profile(.FACEBOOK, "NASA"))
        check("https://www.facebook.com/profile.php?id=100044561550831&sk=photos", .profile(.FACEBOOK, "100044561550831"))
        check("https://www.facebook.com/people/Some-One/100044561550831/", .profile(.FACEBOOK, "100044561550831"))
        check("https://www.facebook.com/marketplace/item/123456/", nil)
        check("https://www.facebook.com/groups/some.group/", nil)
        check("https://notfacebook.com/NASA", nil)
    }

    func testInstagram() {
        check("https://www.instagram.com/p/C1aB2c3D4e5/?igsh=MzRlODBiNWFlZA==&img_index=2", ig("C1aB2c3D4e5"))
        check("https://www.instagram.com/reel/C1aB2c3D4e5/?utm_source=ig_web_copy_link", ig("C1aB2c3D4e5", "reel"))
        check("https://www.instagram.com/reels/C1aB2c3D4e5/", ig("C1aB2c3D4e5", "reel"))
        check("https://www.instagram.com/some.user/reel/C1aB2c3D4e5/", ig("C1aB2c3D4e5", "reel", "some.user"))
        check("https://instagr.am/p/C1aB2c3D4e5", ig("C1aB2c3D4e5"))
        check("https://www.instagram.com/stories/some.user/3301234567890123456/?igsh=x", .story(.INSTAGRAM, username: "some.user", id: "3301234567890123456"))
        check("https://www.instagram.com/stories/highlights/17912345678901234/", .highlight("17912345678901234"))
        check("https://www.instagram.com/s/aGlnaGxpZ2h0OjE3OTEyMzQ1Njc4OTAxMjM0?story_media_id=1_2", .highlight("17912345678901234"))
        check("https://www.instagram.com/share/p/BAabc123", .shortLink(.INSTAGRAM, url: "https://www.instagram.com/share/p/BAabc123"))
        check("https://www.instagram.com/some.user/reels/", .profile(.INSTAGRAM, "some.user"))
        check("https://www.instagram.com/reels/audio/1234567890123456/", nil)
        check("https://www.instagram.com/explore/tags/cat/", nil)
        check("https://www.instagram.com/accounts/login/", nil)
        check("https://www.instagram.com/", nil)
    }

    func testHandlesAndForeignLinks() {
        check("@abc", .handle("abc"))
        check("some.user_1", .handle("some.user_1"))
        for bad in ["https://youtube.com/watch?v=1", "https://eviltiktok.com/@user/video/7301234567890123456", "https://tiktok.com.evil.com/@user", "javascript:alert(1)", ""] { check(bad, nil) }
    }

    func testFindsManyLinksInSharedText() {
        let text = """
        Xem video này https://vm.tiktok.com/ZMabc123/ nhé! và https://www.instagram.com/p/C1aB2c3D4e5/.
        @abc
        https://vm.tiktok.com/ZMabc123/
        một dòng chữ bình thường
        https://eviltiktok.com/@user
        """
        XCTAssertEqual(LinkParser.findAll(text), ["https://vm.tiktok.com/ZMabc123/", "https://www.instagram.com/p/C1aB2c3D4e5/", "@abc"])
        XCTAssertEqual(LinkParser.findLinks(text).count, 2)
        XCTAssertEqual(LinkParser.findLinks("xinchao"), [])
        XCTAssertEqual(LinkParser.findAll("https://vt.tiktok.com/ZSabc/ Bài đăng này được chia sẻ qua TikTok Lite. Tải TikTok Lite: https://www.tiktok.com/tiktoklite"), ["https://vt.tiktok.com/ZSabc/"])
        XCTAssertEqual(LinkParser.findAll("https://www.tiktok.com/tiktoklite"), ["https://www.tiktok.com/tiktoklite"])
    }
}
